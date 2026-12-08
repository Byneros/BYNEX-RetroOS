package org.bynex.retro

import java.io.File
import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/** Estado de una descarga; solo los tres últimos son terminales. */
enum class DownloadStatus {
    QUEUED, RUNNING, PAUSED, COMPLETED, FAILED, CANCELED;

    val terminal: Boolean get() = this == COMPLETED || this == FAILED || this == CANCELED
}

enum class DownloadError {
    NOT_AUTHORIZED,
    INVALID_HASH,
    INVALID_FILE_NAME,
    DUPLICATE,
    NOT_FOUND,
    INVALID_TRANSITION,
    HASH_MISMATCH
}

/**
 * Petición de descarga (GC-2). Solo se autoriza lo que el catálogo declara
 * libre y sirve por HTTPS, con un SHA-256 conocido: sin hash no hay verificación
 * posible y el archivo no se instala.
 */
data class DownloadRequest(
    val id: String,
    val gameId: String,
    val title: String,
    val url: String,
    val sha256: String,
    val fileName: String,
    val license: GameLicense,
    val system: RetroSystem? = null,
    val providerId: String = "",
    val expectedBytes: Long? = null
) {
    /** true solo con licencia libre, URL HTTPS y hash SHA-256 válido. */
    val authorized: Boolean
        get() = license.freeAuthorized &&
            url.startsWith("https://") &&
            Sha256.isValid(sha256)
}

data class DownloadEntry(
    val request: DownloadRequest,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long? = null,
    val error: String? = null,
    val updatedAt: Long = 0
)

data class DownloadResult(val entry: DownloadEntry?, val error: DownloadError?) {
    val ok: Boolean get() = error == null
}

/**
 * Cola de descargas con transiciones explícitas. No hace red ni toca Android:
 * la UI y [AndroidDownloads] la usan como fuente de verdad y [DownloadCodec] la
 * persiste entre reinicios.
 */
class DownloadQueue(initial: List<DownloadEntry> = emptyList()) {

    private val entries = LinkedHashMap<String, DownloadEntry>()

    init {
        for (entry in initial) {
            if (entry.request.id.isNotBlank()) entries[entry.request.id] = entry
        }
    }

    fun all(): List<DownloadEntry> = entries.values.toList()

    fun get(id: String): DownloadEntry? = entries[id]

    fun pending(): List<DownloadEntry> = entries.values.filter { it.status == DownloadStatus.QUEUED }

    fun enqueue(request: DownloadRequest, now: Long = System.currentTimeMillis()): DownloadResult {
        if (request.id.isBlank()) return DownloadResult(null, DownloadError.NOT_FOUND)
        if (!request.authorized) return DownloadResult(null, DownloadError.NOT_AUTHORIZED)
        if (DownloadLayout.relativePath(request) == null) {
            return DownloadResult(null, DownloadError.INVALID_FILE_NAME)
        }
        val existing = entries[request.id]
        if (existing != null) return DownloadResult(existing, DownloadError.DUPLICATE)

        val entry = DownloadEntry(
            request = request.copy(sha256 = request.sha256.trim().lowercase(Locale.ROOT)),
            status = DownloadStatus.QUEUED,
            totalBytes = request.expectedBytes,
            updatedAt = now
        )
        entries[request.id] = entry
        return DownloadResult(entry, null)
    }

    fun markRunning(id: String, now: Long = System.currentTimeMillis()): DownloadResult =
        transition(id, setOf(DownloadStatus.QUEUED), DownloadStatus.RUNNING, now)

    fun pause(id: String, now: Long = System.currentTimeMillis()): DownloadResult =
        transition(
            id,
            setOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING),
            DownloadStatus.PAUSED,
            now
        )

    fun resume(id: String, now: Long = System.currentTimeMillis()): DownloadResult =
        transition(id, setOf(DownloadStatus.PAUSED), DownloadStatus.RUNNING, now)

    fun cancel(id: String, now: Long = System.currentTimeMillis()): DownloadResult =
        transition(
            id,
            setOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.PAUSED),
            DownloadStatus.CANCELED,
            now
        )

    /** Quita de la cola una entrada terminada; las activas no se pueden borrar. */
    fun remove(id: String): Boolean {
        val current = entries[id] ?: return false
        if (!current.status.terminal) return false
        entries.remove(id)
        return true
    }

    fun updateProgress(
        id: String,
        bytesDownloaded: Long,
        totalBytes: Long? = null,
        now: Long = System.currentTimeMillis()
    ): DownloadResult {
        val current = entries[id] ?: return DownloadResult(null, DownloadError.NOT_FOUND)
        if (current.status != DownloadStatus.RUNNING) {
            return DownloadResult(current, DownloadError.INVALID_TRANSITION)
        }
        val updated = current.copy(
            bytesDownloaded = bytesDownloaded.coerceAtLeast(0),
            totalBytes = totalBytes?.takeIf { it > 0 } ?: current.totalBytes,
            updatedAt = now
        )
        entries[id] = updated
        return DownloadResult(updated, null)
    }

    /**
     * Cierra una descarga solo si el SHA-256 real coincide con el declarado.
     * Un hash distinto deja la entrada en FAILED y nunca en COMPLETED.
     */
    fun complete(
        id: String,
        actualSha256: String,
        now: Long = System.currentTimeMillis()
    ): DownloadResult {
        val current = entries[id] ?: return DownloadResult(null, DownloadError.NOT_FOUND)
        if (current.status != DownloadStatus.RUNNING) {
            return DownloadResult(current, DownloadError.INVALID_TRANSITION)
        }
        val expected = current.request.sha256
        val actual = actualSha256.trim().lowercase(Locale.ROOT)
        if (!Sha256.isValid(actual) || actual != expected) {
            val failed = current.copy(
                status = DownloadStatus.FAILED,
                error = "SHA-256 no coincide",
                updatedAt = now
            )
            entries[id] = failed
            return DownloadResult(failed, DownloadError.HASH_MISMATCH)
        }
        val done = current.copy(
            status = DownloadStatus.COMPLETED,
            bytesDownloaded = current.totalBytes ?: current.bytesDownloaded,
            error = null,
            updatedAt = now
        )
        entries[id] = done
        return DownloadResult(done, null)
    }

    fun fail(
        id: String,
        message: String,
        now: Long = System.currentTimeMillis()
    ): DownloadResult {
        val current = entries[id] ?: return DownloadResult(null, DownloadError.NOT_FOUND)
        if (current.status.terminal) return DownloadResult(current, DownloadError.INVALID_TRANSITION)
        val failed = current.copy(
            status = DownloadStatus.FAILED,
            error = message,
            updatedAt = now
        )
        entries[id] = failed
        return DownloadResult(failed, null)
    }

    private fun transition(
        id: String,
        allowedFrom: Set<DownloadStatus>,
        target: DownloadStatus,
        now: Long
    ): DownloadResult {
        val current = entries[id] ?: return DownloadResult(null, DownloadError.NOT_FOUND)
        if (current.status !in allowedFrom) {
            return DownloadResult(current, DownloadError.INVALID_TRANSITION)
        }
        val updated = current.copy(status = target, updatedAt = now)
        entries[id] = updated
        return DownloadResult(updated, null)
    }
}

/** Serialización de la cola en texto plano, tolerante a líneas corruptas. */
object DownloadCodec {
    private const val ITEM_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"
    private const val FIELDS = 14

    fun encode(entries: List<DownloadEntry>): String =
        entries.joinToString(ITEM_SEPARATOR) { entry ->
            listOf(
                entry.request.id,
                entry.request.gameId,
                entry.request.title,
                entry.request.url,
                entry.request.sha256,
                entry.request.system?.folder ?: "",
                entry.request.fileName,
                entry.request.license.name,
                entry.request.providerId,
                entry.status.name,
                entry.bytesDownloaded.toString(),
                entry.totalBytes?.toString() ?: "",
                entry.error ?: "",
                entry.updatedAt.toString()
            ).joinToString(FIELD_SEPARATOR) { encode(it) }
        }

    fun decode(raw: String?): List<DownloadEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ITEM_SEPARATOR).mapNotNull { line ->
            val parts = line.split(FIELD_SEPARATOR)
            if (parts.size != FIELDS) return@mapNotNull null
            val values = runCatching { parts.map { decodePart(it) } }.getOrNull() ?: return@mapNotNull null
            val system = RetroSystem.entries.firstOrNull { it.folder == values[5] }
            val license = GameLicense.entries.firstOrNull { it.name == values[7] } ?: GameLicense.UNKNOWN
            val status = DownloadStatus.entries.firstOrNull { it.name == values[9] } ?: return@mapNotNull null
            if (values[0].isBlank()) return@mapNotNull null
            DownloadEntry(
                request = DownloadRequest(
                    id = values[0],
                    gameId = values[1],
                    title = values[2],
                    url = values[3],
                    sha256 = values[4],
                    fileName = values[6],
                    license = license,
                    system = system,
                    providerId = values[8]
                ),
                status = status,
                bytesDownloaded = values[10].toLongOrNull() ?: 0,
                totalBytes = values[11].toLongOrNull(),
                error = values[12].ifBlank { null },
                updatedAt = values[13].toLongOrNull() ?: 0
            )
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun decodePart(value: String): String = URLDecoder.decode(value, "UTF-8")
}

/** Estructura `Downloads/` de BYNEX, sin rutas elegidas por el proveedor. */
object DownloadLayout {
    const val ROOT = "BYNEX/Downloads"

    fun safeFileName(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value == "." || value == "..") return null
        if (value.any { it == '/' || it == '\\' }) return null
        if (value.any { it.isISOControl() }) return null
        return value
    }

    /**
     * Solo se acepta un identificador de proveedor ya limpio (`slug`); cualquier
     * otra cosa cae en `otros` en lugar de intentar arreglarla. Así una ruta del
     * proveedor nunca influye en la estructura de `Downloads/`.
     */
    fun providerFolder(providerId: String): String {
        val slug = providerId.trim().lowercase(Locale.ROOT)
        return if (SLUG.matches(slug)) slug else "otros"
    }

    fun relativePath(request: DownloadRequest): String? {
        val fileName = safeFileName(request.fileName) ?: return null
        val system = request.system?.folder ?: "otros"
        return "$ROOT/${providerFolder(request.providerId)}/$system/$fileName"
    }

    private val SLUG = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
}

/** SHA-256 de archivos y bytes, sin dependencias. */
object Sha256 {
    private val HEX = Regex("^[0-9a-f]{64}$")

    fun isValid(value: String?): Boolean =
        value != null && HEX.matches(value.trim().lowercase(Locale.ROOT))

    fun of(bytes: ByteArray): String = digest(bytes.inputStream())

    fun of(file: File): String = file.inputStream().use { digest(it) }

    fun matches(file: File, expected: String?): Boolean =
        isValid(expected) && of(file) == expected!!.trim().lowercase(Locale.ROOT)

    private fun digest(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        val result = digest.digest()
        val out = StringBuilder(result.size * 2)
        for (byte in result) {
            out.append(String.format(Locale.ROOT, "%02x", byte.toInt() and 0xFF))
        }
        return out.toString()
    }
}
