package org.bynex.retro

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Control externo de una descarga en curso (GC-2).
 *
 * La pausa es cooperativa: el hilo que descarga comprueba la bandera entre
 * bloques y deja el `.part` en disco, que es lo que permite reanudar después sin
 * volver a bajar lo ya recibido.
 */
class DownloadControl {

    @Volatile
    private var pauseRequested: Boolean = false

    @Volatile
    private var cancelRequested: Boolean = false

    val paused: Boolean get() = pauseRequested
    val canceled: Boolean get() = cancelRequested

    fun pause() {
        pauseRequested = true
    }

    fun cancel() {
        cancelRequested = true
    }

    /** Deja el control listo para una reanudación. */
    fun clear() {
        pauseRequested = false
        cancelRequested = false
    }
}

/** Desenlace de un intento de descarga. */
sealed class DownloadOutcome {
    data class Completed(val file: File, val bytes: Long, val sha256: String) : DownloadOutcome()

    /** Se detuvo por pausa; el archivo parcial queda en disco para reanudar. */
    data class Paused(val partFile: File, val bytes: Long) : DownloadOutcome()

    data class Canceled(val bytes: Long) : DownloadOutcome()

    data class Failed(val message: String, val hashMismatch: Boolean = false) : DownloadOutcome()
}

/** Transporte de bytes; se inyecta en [AndroidDownloads] para poder probarlo. */
interface DownloadTransport {
    fun fetch(
        url: String,
        target: File,
        expectedSha256: String?,
        control: DownloadControl,
        onProgress: (Long, Long?) -> Unit
    ): DownloadOutcome
}

/**
 * Descarga HTTP(S) reanudable, sin dependencias ni Android.
 *
 * Usa `Range: bytes=N-` sobre un archivo `.part` junto al destino, acepta un
 * servidor que ignore el rango (200 → reinicia), y solo mueve el `.part` al
 * destino final cuando el SHA-256 coincide con el declarado. Nada se instala
 * sin hash válido.
 */
class HttpTransport(
    private val bufferSize: Int = 64 * 1024,
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000
) : DownloadTransport {

    override fun fetch(
        url: String,
        target: File,
        expectedSha256: String?,
        control: DownloadControl,
        onProgress: (Long, Long?) -> Unit
    ): DownloadOutcome {
        val parent = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            return DownloadOutcome.Failed("no se pudo crear la carpeta de destino")
        }
        var restarts = 0
        while (true) {
            val part = partFile(target)
            val offset = if (part.isFile) part.length() else 0L
            val attempt = attempt(url, part, offset, control, onProgress)
            when (attempt) {
                is Attempt.Retry -> {
                    // El `.part` ya no sirve: se descarta y se empieza de cero.
                    if (restarts >= MAX_RESTARTS) {
                        part.delete()
                        return DownloadOutcome.Failed(attempt.message)
                    }
                    restarts++
                    part.delete()
                    control.clear()
                    continue
                }
                is Attempt.Paused -> return DownloadOutcome.Paused(part, attempt.bytes)
                is Attempt.Canceled -> {
                    part.delete()
                    return DownloadOutcome.Canceled(attempt.bytes)
                }
                is Attempt.Failed -> {
                    part.delete()
                    return DownloadOutcome.Failed(attempt.message)
                }
                is Attempt.Received -> return finish(part, target, expectedSha256)
            }
        }
    }

    private sealed class Attempt {
        data class Received(val bytes: Long) : Attempt()
        data class Paused(val bytes: Long) : Attempt()
        data class Canceled(val bytes: Long) : Attempt()
        data class Failed(val message: String) : Attempt()

        /** Rango inservible: hay que volver a empezar. */
        data class Retry(val message: String) : Attempt()
    }

    private fun attempt(
        url: String,
        part: File,
        offset: Long,
        control: DownloadControl,
        onProgress: (Long, Long?) -> Unit
    ): Attempt {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (failure: Exception) {
            return Attempt.Failed("URL no válida: ${failure.message ?: failure.javaClass.simpleName}")
        }
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = "GET"
            // Sin compresión: los bytes deben ser los del archivo, no los de la
            // codificación de transporte, para que el hash cuadre.
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")

            val code = try {
                connection.responseCode
            } catch (failure: Exception) {
                return Attempt.Failed("sin conexión: ${failure.message ?: failure.javaClass.simpleName}")
            }

            val start: Long
            val total: Long?
            when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    start = offset
                    total = contentRangeTotal(connection.getHeaderField("Content-Range"))
                        ?: connection.contentLengthLong.takeIf { it > 0 }?.let { offset + it }
                }
                HttpURLConnection.HTTP_OK -> {
                    // El servidor ignora el rango: se reescribe el `.part`.
                    start = 0
                    total = connection.contentLengthLong.takeIf { it > 0 }
                }
                HttpURLConnection.HTTP_NOT_FOUND ->
                    return Attempt.Failed("el archivo ya no existe en el servidor")
                // 416: el `.part` no encaja con el recurso; hay que reiniciar.
                416 -> return Attempt.Retry("el rango pedido no es válido")
                else -> {
                    if (code in 500..599) {
                        return Attempt.Failed("el servidor falló (HTTP $code)")
                    }
                    return Attempt.Failed("HTTP $code")
                }
            }

            var written = start
            try {
                FileOutputStream(part, start > 0).use { output ->
                    val input = connection.inputStream
                    val buffer = ByteArray(bufferSize)
                    input.use {
                        while (true) {
                            if (control.canceled) return Attempt.Canceled(written)
                            if (control.paused) return Attempt.Paused(written)
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            written += read
                            onProgress(written, total)
                        }
                    }
                }
            } catch (failure: Exception) {
                if (control.paused) return Attempt.Paused(written)
                if (control.canceled) return Attempt.Canceled(written)
                return Attempt.Failed("se cortó la descarga: ${failure.message ?: failure.javaClass.simpleName}")
            }

            if (total != null && written != total) {
                return Attempt.Failed("descarga incompleta: $written de $total bytes")
            }
            return Attempt.Received(written)
        } finally {
            connection.disconnect()
        }
    }

    private fun finish(part: File, target: File, expectedSha256: String?): DownloadOutcome {
        val bytes = part.length()
        if (expectedSha256 != null && !Sha256.isValid(expectedSha256)) {
            part.delete()
            return DownloadOutcome.Failed("hash SHA-256 no válido", hashMismatch = true)
        }
        // Un solo recorrido del archivo: el hash verificado es el que se informa.
        val actual = try {
            Sha256.of(part)
        } catch (failure: Exception) {
            part.delete()
            return DownloadOutcome.Failed(
                "no se pudo leer el archivo descargado: ${failure.message ?: failure.javaClass.simpleName}"
            )
        }
        if (expectedSha256 != null && actual != expectedSha256.trim().lowercase(Locale.ROOT)) {
            part.delete()
            return DownloadOutcome.Failed("SHA-256 no coincide", hashMismatch = true)
        }
        if (target.isFile && !target.delete()) {
            return DownloadOutcome.Failed("no se pudo reemplazar el archivo existente")
        }
        if (!part.renameTo(target)) {
            val copied = runCatching {
                part.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }.isSuccess
            if (!copied) {
                part.delete()
                target.delete()
                return DownloadOutcome.Failed("no se pudo mover el archivo a su destino")
            }
            part.delete()
        }
        return DownloadOutcome.Completed(target, bytes, actual)
    }

    companion object {
        private const val MAX_RESTARTS = 1

        private val CONTENT_RANGE = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|[^/]+)$")

        fun partFile(target: File): File = File(target.parentFile, target.name + ".part")

        /** Total de bytes declarado en `Content-Range`, o null si no lo hay. */
        fun contentRangeTotal(header: String?): Long? {
            val match = CONTENT_RANGE.find(header?.trim() ?: return null) ?: return null
            return match.groupValues[3].toLongOrNull()
        }
    }
}
