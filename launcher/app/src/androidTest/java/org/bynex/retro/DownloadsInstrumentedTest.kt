package org.bynex.retro

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * GC-2 en el dispositivo: descarga autorizada, pausa, reanudación con `Range` y
 * SHA-256 verificado, terminando en `Download/BYNEX/Downloads/…`.
 *
 * El servidor es local (un [ServerSocket] en el propio teléfono) para no depender
 * de una URL de proveedor: lo que se prueba aquí es el transporte, la estructura
 * de carpetas y la persistencia de la cola, no la disponibilidad de un catálogo.
 */
@RunWith(AndroidJUnit4::class)
class DownloadsInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val body = ByteArray(300_000) { (it % 241).toByte() }

    @Before
    fun clearQueue() {
        context.getSharedPreferences("bynex_downloads", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun request(sha256: String) = DownloadRequest(
        id = "gull-instrumentado",
        gameId = "catalog:nes:spacegulls",
        title = "Spacegulls",
        url = "https://example.invalid/spacegulls.nes",
        sha256 = sha256,
        fileName = "spacegulls.nes",
        license = GameLicense.HOMEBREW,
        system = RetroSystem.NES,
        providerId = "bynex-catalog",
        expectedBytes = body.size.toLong()
    )

    @Test
    fun descargaPausaReanudaYVerificaHash() {
        val sha = Sha256.of(body)
        LocalServer(body).use { server ->
            val downloads = AndroidDownloads(context, LocalUrlTransport(server.url))
            val detail = request(sha)
            val target = downloads.targetFile(detail)
            target.delete()
            HttpTransport.partFile(target).delete()

            assertTrue(downloads.enqueue(detail).ok)

            val control = DownloadControl()
            var seen = 0L
            downloads.run(detail, downloads.queue(), control) { entry ->
                seen = entry.bytesDownloaded
                if (entry.bytesDownloaded >= 128 * 1024) control.pause()
            }

            val paused = downloads.queue().get(detail.id)
            assertEquals(paused?.error ?: "sin error", DownloadStatus.PAUSED, paused?.status)
            assertTrue("la pausa debe dejar bytes en el .part", seen >= 128 * 1024)
            val part = HttpTransport.partFile(target)
            assertTrue("el .part debe existir tras la pausa", part.isFile)
            val partial = part.length()
            assertFalse("nada se instala antes de verificar", target.exists())

            downloads.run(detail, downloads.queue(), DownloadControl())

            val done = downloads.queue().get(detail.id)
            assertEquals(done?.error ?: "sin error", DownloadStatus.COMPLETED, done?.status)
            assertEquals("la reanudación pide el byte recibido", "bytes=$partial-", server.ranges.last())
            assertTrue(server.ranges.size >= 2)
            assertTrue("el archivo final existe en Download/BYNEX/Downloads", target.isFile)
            assertTrue(
                target.path.replace('\\', '/'),
                target.path.replace('\\', '/').endsWith("BYNEX/Downloads/bynex-catalog/nes/spacegulls.nes")
            )
            assertArrayEquals(body, target.readBytes())
            assertEquals(sha, Sha256.of(target))
            assertFalse("el .part se limpia al completar", part.exists())
        }
    }

    @Test
    fun unHashDistintoNoInstala() {
        LocalServer(body).use { server ->
            val downloads = AndroidDownloads(context, LocalUrlTransport(server.url))
            val detail = request("b".repeat(64))
            val target = downloads.targetFile(detail)
            target.delete()
            HttpTransport.partFile(target).delete()

            assertTrue(downloads.enqueue(detail).ok)
            downloads.run(detail, downloads.queue(), DownloadControl())

            val failed = downloads.queue().get(detail.id)
            assertEquals(DownloadStatus.FAILED, failed?.status)
            assertEquals("SHA-256 no coincide", failed?.error)
            assertFalse(target.exists())
            assertFalse(HttpTransport.partFile(target).exists())
        }
    }

    /** Sustituye la URL del catálogo por el servidor local del propio test. */
    private class LocalUrlTransport(private val localUrl: String) : DownloadTransport {
        override fun fetch(
            url: String,
            target: File,
            expectedSha256: String?,
            control: DownloadControl,
            onProgress: (Long, Long?) -> Unit
        ): DownloadOutcome =
            HttpTransport().fetch(localUrl, target, expectedSha256, control, onProgress)
    }

    /** Servidor HTTP mínimo con `Range`, sobre un [ServerSocket] local. */
    private class LocalServer(private val body: ByteArray) : AutoCloseable {

        val ranges = CopyOnWriteArrayList<String>()
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

        val url: String
            get() = "http://127.0.0.1:${server.localPort}/spacegulls.nes"

        init {
            Thread({ acceptLoop() }, "local-rom-server").apply {
                isDaemon = true
                start()
            }
        }

        private fun acceptLoop() {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    return
                }
                Thread({ handle(client) }, "local-rom-client").apply {
                    isDaemon = true
                    start()
                }
            }
        }

        private fun handle(client: Socket) {
            try {
                client.use { socket ->
                    val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val requestLine = reader.readLine() ?: return
                    val headers = generateSequence { reader.readLine() }
                        .takeWhile { it.isNotEmpty() }
                        .toList()
                    val rangeHeader = headers
                        .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()
                    ranges += rangeHeader ?: "-"
                    val output = socket.getOutputStream()
                    if (!requestLine.contains("/spacegulls.nes")) {
                        output.write(
                            "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray()
                        )
                        output.flush()
                        return
                    }
                    val start = RANGE.find(rangeHeader ?: "")
                        ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                    if (start >= body.size) {
                        output.write(
                            "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray()
                        )
                        output.flush()
                        return
                    }
                    val slice = body.copyOfRange(start.toInt(), body.size)
                    val head = buildString {
                        if (start > 0) {
                            append("HTTP/1.1 206 Partial Content\r\n")
                            append("Content-Range: bytes $start-${body.size - 1}/${body.size}\r\n")
                        } else {
                            append("HTTP/1.1 200 OK\r\n")
                        }
                        append("Content-Length: ${slice.size}\r\n")
                        append("Accept-Ranges: bytes\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    output.write(head.toByteArray(Charsets.ISO_8859_1))
                    output.write(slice)
                    output.flush()
                }
            } catch (_: Exception) {
                // El cliente cerró al pausar: es lo esperado.
            }
        }

        override fun close() {
            server.close()
        }

        companion object {
            private val RANGE = Regex("bytes=(\\d+)-")
        }
    }
}
