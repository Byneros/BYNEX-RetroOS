package org.bynex.retro

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Pruebas del transporte GC-2 contra un servidor HTTP real en localhost.
 *
 * El servidor responde `206` con `Content-Range` cuando recibe `Range`, y puede
 * ignorarlo a propósito para comprobar el reinicio.
 */
class DownloadEngineTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private val body = ByteArray(400_000) { (it % 251).toByte() }

    @Test
    fun `descarga completa verifica el hash y deja el archivo`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            val outcome = HttpTransport().fetch(server.url, target, Sha256.of(body), DownloadControl()) { _, _ -> }

            assertTrue(outcome is DownloadOutcome.Completed)
            val done = outcome as DownloadOutcome.Completed
            assertEquals(body.size.toLong(), done.bytes)
            assertEquals(Sha256.of(body), done.sha256)
            assertArrayEquals(body, target.readBytes())
            assertFalse(HttpTransport.partFile(target).exists())
        }
    }

    @Test
    fun `pausa deja el part y la reanudacion pide rango`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            val control = DownloadControl()
            val first = HttpTransport().fetch(server.url, target, Sha256.of(body), control) { done, _ ->
                if (done >= 64 * 1024) control.pause()
            }

            assertTrue(first is DownloadOutcome.Paused)
            val part = HttpTransport.partFile(target)
            assertTrue(part.isFile)
            val partial = part.length()
            assertTrue(partial in 1 until body.size)
            assertFalse(target.exists())
            assertEquals("-", server.ranges.first())

            val second = HttpTransport().fetch(server.url, target, Sha256.of(body), DownloadControl()) { _, _ -> }

            assertTrue(second is DownloadOutcome.Completed)
            assertEquals("bytes=$partial-", server.ranges.last())
            assertArrayEquals(body, target.readBytes())
            assertFalse(part.exists())
        }
    }

    @Test
    fun `un hash distinto borra el part y no instala nada`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            val outcome = HttpTransport().fetch(
                server.url,
                target,
                expectedSha256 = "b".repeat(64),
                control = DownloadControl()
            ) { _, _ -> }

            assertTrue(outcome is DownloadOutcome.Failed)
            assertTrue((outcome as DownloadOutcome.Failed).hashMismatch)
            assertFalse(target.exists())
            assertFalse(HttpTransport.partFile(target).exists())
        }
    }

    @Test
    fun `un servidor que ignora el rango reinicia la descarga`() {
        RangeServer(body, ignoreRange = true).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            HttpTransport.partFile(target).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(1_000) { 7 })
            }

            val outcome = HttpTransport().fetch(server.url, target, Sha256.of(body), DownloadControl()) { _, _ -> }

            assertTrue(outcome is DownloadOutcome.Completed)
            assertArrayEquals(body, target.readBytes())
        }
    }

    @Test
    fun `un part mayor que el recurso se descarta y se reintenta una vez`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            HttpTransport.partFile(target).apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(body.size + 10) { 3 })
            }

            val outcome = HttpTransport().fetch(server.url, target, Sha256.of(body), DownloadControl()) { _, _ -> }

            assertTrue(outcome is DownloadOutcome.Completed)
            assertArrayEquals(body, target.readBytes())
        }
    }

    @Test
    fun `cancelar no deja restos`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            val control = DownloadControl()
            val outcome = HttpTransport().fetch(server.url, target, Sha256.of(body), control) { done, _ ->
                if (done >= 64 * 1024) control.cancel()
            }

            assertTrue(outcome is DownloadOutcome.Canceled)
            assertFalse(target.exists())
            assertFalse(HttpTransport.partFile(target).exists())
        }
    }

    @Test
    fun `404 y url invalida fallan con motivo`() {
        RangeServer(body).use { server ->
            val target = File(temp.root, "nes/juego.nes")
            val missing = server.url.replace("/juego.nes", "/no-existe.nes")
            val notFound = HttpTransport().fetch(missing, target, Sha256.of(body), DownloadControl()) { _, _ -> }
            assertTrue(notFound is DownloadOutcome.Failed)
            assertTrue((notFound as DownloadOutcome.Failed).message.contains("no existe"))

            val invalid = HttpTransport().fetch("sin-esquema", target, null, DownloadControl()) { _, _ -> }
            assertTrue(invalid is DownloadOutcome.Failed)
        }
    }

    @Test
    fun `content-range declara el total`() {
        assertEquals(3000L, HttpTransport.contentRangeTotal("bytes 1000-2999/3000"))
        assertEquals(null, HttpTransport.contentRangeTotal("bytes 0-9/*"))
        assertEquals(null, HttpTransport.contentRangeTotal(null))
    }

    /**
     * Servidor HTTP de un solo recurso con soporte de `Range`, sobre un
     * [ServerSocket] porque el classpath de pruebas no incluye
     * `com.sun.net.httpserver`.
     */
    private class RangeServer(
        private val body: ByteArray,
        private val ignoreRange: Boolean = false
    ) : AutoCloseable {

        val ranges = CopyOnWriteArrayList<String>()
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

        val url: String
            get() = "http://127.0.0.1:${server.localPort}/juego.nes"

        init {
            Thread({ acceptLoop() }, "range-server").apply {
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
                Thread({ handle(client) }, "range-client").apply {
                    isDaemon = true
                    start()
                }
            }
        }

        private fun handle(client: Socket) {
            try {
                client.use { socket -> serve(socket) }
            } catch (_: Exception) {
                // El cliente cerró al pausar o cancelar: es lo esperado.
            }
        }

        private fun serve(socket: Socket) {
            val reader = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = reader.readLine() ?: return
            val headers = generateSequence { reader.readLine() }
                .takeWhile { it.isNotEmpty() }
                .toList()
            val path = requestLine.split(' ').getOrNull(1) ?: "/"
            val rangeHeader = headers
                .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter(':')?.trim()
            ranges += rangeHeader ?: "-"

            val output = socket.getOutputStream()
            if (path != "/juego.nes") {
                output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            val start = if (!ignoreRange && rangeHeader != null) {
                RANGE.find(rangeHeader)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            } else {
                0L
            }
            if (start >= body.size) {
                output.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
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

        override fun close() {
            server.close()
        }

        companion object {
            private val RANGE = Regex("bytes=(\\d+)-")
        }
    }
}
