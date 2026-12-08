package org.bynex.retro

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadQueueTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private val hash = "a".repeat(64)

    private fun request(
        id: String = "spacegulls",
        license: GameLicense = GameLicense.HOMEBREW,
        url: String = "https://example.invalid/spacegulls.zip",
        sha256: String = hash,
        fileName: String = "spacegulls.zip",
        providerId: String = "bynex-catalog"
    ) = DownloadRequest(
        id = id,
        gameId = "game-$id",
        title = "Spacegulls",
        url = url,
        sha256 = sha256,
        fileName = fileName,
        license = license,
        system = RetroSystem.NES,
        providerId = providerId,
        expectedBytes = 65_552
    )

    @Test
    fun `encola solo lo autorizado y verificado`() {
        val queue = DownloadQueue()
        val accepted = queue.enqueue(request())
        assertTrue(accepted.ok)
        assertEquals(DownloadStatus.QUEUED, accepted.entry?.status)

        assertEquals(
            DownloadError.NOT_AUTHORIZED,
            queue.enqueue(request(id = "comercial", license = GameLicense.COMMERCIAL)).error
        )
        assertEquals(
            DownloadError.NOT_AUTHORIZED,
            queue.enqueue(request(id = "http", url = "http://example.invalid/a.zip")).error
        )
        assertEquals(
            DownloadError.NOT_AUTHORIZED,
            queue.enqueue(request(id = "sin-hash", sha256 = "abc")).error
        )
        assertEquals(
            DownloadError.INVALID_FILE_NAME,
            queue.enqueue(request(id = "ruta", fileName = "../fuera.zip")).error
        )
        assertEquals(DownloadError.DUPLICATE, queue.enqueue(request()).error)
        assertEquals(1, queue.all().size)
    }

    @Test
    fun `quita solo entradas terminadas`() {
        val queue = DownloadQueue()
        queue.enqueue(request())

        assertFalse("una entrada en cola no se borra a mano", queue.remove("spacegulls"))
        queue.markRunning("spacegulls")
        queue.complete("spacegulls", hash)

        assertTrue(queue.remove("spacegulls"))
        assertNull(queue.get("spacegulls"))
        assertFalse(queue.remove("spacegulls"))
    }

    @Test
    fun `recorre cola, pausa, reanudacion y verificacion`() {
        val queue = DownloadQueue()
        queue.enqueue(request())

        assertEquals(DownloadStatus.RUNNING, queue.markRunning("spacegulls").entry?.status)
        val half = queue.updateProgress("spacegulls", 30_000, 65_552)
        assertEquals(30_000L, half.entry?.bytesDownloaded)

        assertEquals(DownloadStatus.PAUSED, queue.pause("spacegulls").entry?.status)
        assertEquals(DownloadStatus.RUNNING, queue.resume("spacegulls").entry?.status)

        val wrong = queue.complete("spacegulls", "b".repeat(64))
        assertEquals(DownloadError.HASH_MISMATCH, wrong.error)
        assertEquals(DownloadStatus.FAILED, queue.get("spacegulls")?.status)
    }

    @Test
    fun `solo completa cuando el hash coincide`() {
        val queue = DownloadQueue()
        queue.enqueue(request())
        queue.markRunning("spacegulls")

        val done = queue.complete("spacegulls", hash.uppercase())

        assertTrue(done.ok)
        assertEquals(DownloadStatus.COMPLETED, done.entry?.status)
        assertNull(done.entry?.error)
    }

    @Test
    fun `rechaza transiciones invalidas`() {
        val queue = DownloadQueue()
        queue.enqueue(request())

        assertEquals(DownloadError.INVALID_TRANSITION, queue.resume("spacegulls").error)
        assertEquals(DownloadError.INVALID_TRANSITION, queue.complete("spacegulls", hash).error)
        assertEquals(DownloadError.NOT_FOUND, queue.pause("no-existe").error)

        queue.markRunning("spacegulls")
        queue.complete("spacegulls", hash)
        assertEquals(DownloadError.INVALID_TRANSITION, queue.pause("spacegulls").error)
        assertEquals(DownloadError.INVALID_TRANSITION, queue.cancel("spacegulls").error)
    }

    @Test
    fun `fallo y cancelacion conservan el motivo`() {
        val queue = DownloadQueue()
        queue.enqueue(request(id = "a"))
        queue.enqueue(request(id = "b"))

        val failed = queue.fail("a", "sin conexión")
        assertEquals(DownloadStatus.FAILED, failed.entry?.status)
        assertEquals("sin conexión", failed.entry?.error)

        queue.markRunning("b")
        assertEquals(DownloadStatus.CANCELED, queue.cancel("b").entry?.status)
        assertTrue(queue.pending().isEmpty())
    }

    @Test
    fun `la cola se persiste y se recupera`() {
        val queue = DownloadQueue()
        queue.enqueue(request())
        queue.markRunning("spacegulls")
        queue.updateProgress("spacegulls", 12_345)
        queue.pause("spacegulls")

        val restored = DownloadQueue(DownloadCodec.decode(DownloadCodec.encode(queue.all())))
        val entry = restored.get("spacegulls")

        assertNotNull(entry)
        assertEquals(DownloadStatus.PAUSED, entry?.status)
        assertEquals(12_345L, entry?.bytesDownloaded)
        assertEquals(65_552L, entry?.totalBytes)
        assertEquals(RetroSystem.NES, entry?.request?.system)
        assertEquals(GameLicense.HOMEBREW, entry?.request?.license)
        assertEquals(hash, entry?.request?.sha256)
        assertEquals("bynex-catalog", entry?.request?.providerId)
    }

    @Test
    fun `el codec ignora lineas corruptas`() {
        val raw = "basura\n" + DownloadCodec.encode(kotlin.run {
            val queue = DownloadQueue()
            queue.enqueue(request())
            queue.all()
        })

        assertEquals(1, DownloadCodec.decode(raw).size)
        assertTrue(DownloadCodec.decode(null).isEmpty())
    }

    @Test
    fun `la estructura de descargas no acepta rutas del proveedor`() {
        assertEquals(
            "BYNEX/Downloads/bynex-catalog/nes/spacegulls.zip",
            DownloadLayout.relativePath(request())
        )
        assertEquals(
            "BYNEX/Downloads/otros/nes/juego.sfc",
            DownloadLayout.relativePath(
                request(fileName = "juego.sfc", providerId = "../../fuera")
            )
        )
        assertNull(DownloadLayout.relativePath(request(fileName = "..\\fuera.zip")))
        assertNull(DownloadLayout.safeFileName("carpeta/juego.zip"))
        assertNull(DownloadLayout.safeFileName(""))
    }

    @Test
    fun `el sha256 coincide con el vector conocido`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Sha256.of("abc".toByteArray())
        )
        assertTrue(Sha256.isValid(hash))
        assertFalse(Sha256.isValid("G".repeat(64)))
        assertFalse(Sha256.isValid(null))

        val file = File(temp.root, "juego.bin").apply { writeText("abc") }
        assertTrue(Sha256.matches(file, Sha256.of(file)))
        assertFalse(Sha256.matches(file, hash))
    }
}
