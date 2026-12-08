package org.bynex.retro

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryInstallTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun nesBytes(payload: String = "rom"): ByteArray =
        byteArrayOf(0x4E, 0x45, 0x53, 0x1A) + payload.toByteArray()

    private fun rom(bytes: ByteArray = nesBytes(), name: String = "spacegulls.nes"): File {
        val dir = temp.newFolder()
        return File(dir, name).apply { writeBytes(bytes) }
    }

    private fun requestFor(
        file: File,
        system: RetroSystem = RetroSystem.NES,
        sha256: String = Sha256.of(file)
    ) = DownloadRequest(
        id = "manual-" + sha256.take(8),
        gameId = "catalog:nes:spacegulls",
        title = "Spacegulls",
        url = "https://example.invalid/${file.name}",
        sha256 = sha256,
        fileName = file.name,
        license = GameLicense.HOMEBREW,
        system = system,
        providerId = "bynex-catalog"
    )

    private fun library(): File = temp.newFolder("roms")

    @Test
    fun `instala la rom verificada en su carpeta de sistema`() {
        val source = rom()
        val root = library()
        val expectedHash = Sha256.of(source)
        val result = LibraryInstaller.install(source, requestFor(source), root)

        assertNull(result.problem?.name, result.problem)
        val target = File(root, "nes/spacegulls.nes")
        assertTrue(target.isFile)
        assertEquals(target.absolutePath, result.target?.absolutePath)
        assertEquals(expectedHash, Sha256.of(target))
        assertFalse("con move el original no se duplica", source.exists())
        assertEquals(listOf(target.absolutePath), result.copied.map { it.absolutePath })
        assertTrue(LibraryInstaller.isInstalled(requestFor(target), root))
    }

    @Test
    fun `copia la caratula local a covers`() {
        val source = rom()
        val cover = File(source.parentFile, "spacegulls.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val root = library()
        val result = LibraryInstaller.install(source, requestFor(source), root, coverSource = cover)

        assertNull(result.problem?.name, result.problem)
        val installedCover = File(root, "nes/covers/spacegulls.png")
        assertTrue(installedCover.isFile)
        assertEquals(installedCover.absolutePath, result.cover?.absolutePath)
        assertTrue("la carátula de origen no se borra", cover.exists())
    }

    @Test
    fun `encuentra la caratula junto al archivo cuando no se indica`() {
        val source = rom()
        File(source.parentFile, "spacegulls.jpg").apply { writeBytes(byteArrayOf(9)) }
        val root = library()
        val result = LibraryInstaller.install(source, requestFor(source), root)
        assertTrue(File(root, "nes/covers/spacegulls.jpg").isFile)
        assertNull(result.problem?.name, result.problem)
    }

    @Test
    fun `no instala si el hash no coincide`() {
        val source = rom()
        val root = library()
        val result = LibraryInstaller.install(
            source,
            requestFor(source, sha256 = "b".repeat(64)),
            root
        )
        assertEquals(InstallProblem.HASH_MISMATCH, result.problem)
        assertFalse(File(root, "nes").exists())
        assertTrue("no se borra el origen ante un fallo", source.exists())
    }

    @Test
    fun `rechaza un ejecutable aunque se llame rom`() {
        val source = rom(bytes = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x02, 0x01, 0x01))
        val root = library()
        val result = LibraryInstaller.install(source, requestFor(source), root)

        assertEquals(InstallProblem.VALIDATION_FAILED, result.problem)
        assertTrue(result.details.any { it == ValidationProblem.EXECUTABLE_SIGNATURE.name })
        assertFalse(File(root, "nes/spacegulls.nes").exists())
        assertTrue(source.exists())
    }

    @Test
    fun `no sobrescribe un archivo distinto`() {
        val source = rom()
        val root = library()
        val existing = File(root, "nes").apply { mkdirs() }.let { File(it, "spacegulls.nes") }
        existing.writeBytes(nesBytes("otro contenido"))

        val result = LibraryInstaller.install(source, requestFor(source), root)

        assertEquals(InstallProblem.DESTINATION_CONFLICT, result.problem)
        assertTrue(String(existing.readBytes()).contains("otro contenido"))
        assertTrue(source.exists())
    }

    @Test
    fun `informa cuando ya estaba instalado`() {
        val first = rom()
        val root = library()
        assertNull(LibraryInstaller.install(first, requestFor(first), root).problem)

        // Mismo contenido y mismo nombre: el destino ya es idéntico.
        val again = rom()
        val result = LibraryInstaller.install(again, requestFor(again), root)
        assertEquals(InstallProblem.ALREADY_INSTALLED, result.problem)
        assertTrue(result.target?.isFile == true)
        assertTrue("no se borra el origen si no hubo instalación", again.exists())
    }

    @Test
    fun `instala la hoja cue junto a su pista`() {
        val dir = temp.newFolder()
        File(dir, "disc.bin").writeBytes(ByteArray(64) { 7 })
        val cue = File(dir, "disc.cue").apply {
            writeText("FILE \"disc.bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n")
        }
        val request = requestFor(cue, system = RetroSystem.PSX)
        val root = library()
        val result = LibraryInstaller.install(cue, request, root)

        assertNull(result.problem?.name, result.problem)
        assertTrue(File(root, "psx/disc.cue").isFile)
        assertTrue(File(root, "psx/disc.bin").isFile)
        assertFalse(cue.exists())
        assertFalse(File(dir, "disc.bin").exists())
        assertEquals(2, result.copied.size)
    }

    @Test
    fun `destino esperado respeta el nombre seguro`() {
        val root = library()
        val source = rom()
        val request = requestFor(source)
        assertEquals(
            File(root, "nes/spacegulls.nes").absolutePath,
            LibraryInstaller.destination(request, root)?.absolutePath
        )
        assertNull(
            LibraryInstaller.destination(request.copy(system = null), root)
        )
    }

    @Test
    fun `los metadatos sobreviven al codec`() {
        val installed = InstalledGame(
            path = "/storage/emulated/0/roms/nes/spacegulls.nes",
            title = "Spacegulls",
            systemFolder = "nes",
            license = GameLicense.HOMEBREW,
            providerId = "bynex-catalog",
            sourceUrl = "https://example.invalid/spacegulls.nes",
            sha256 = "a".repeat(64),
            installedAt = 1234
        )
        val decoded = InstalledGameCodec.decode(InstalledGameCodec.encode(listOf(installed)))
        assertEquals(installed, decoded[installed.path])

        assertTrue(InstalledGameCodec.decode("basura").isEmpty())
        assertTrue(InstalledGameCodec.decode(null).isEmpty())
    }

    @Test
    fun `los metadatos de la instalacion describen el juego`() {
        val source = rom()
        val target = File(library(), "nes/spacegulls.nes")
        val game = LibraryInstaller.metadataOf(requestFor(source), target, installedAt = 99)
        assertEquals(target.absolutePath, game.path)
        assertEquals("Spacegulls", game.title)
        assertEquals("nes", game.systemFolder)
        assertEquals(GameLicense.HOMEBREW, game.license)
        assertEquals(99L, game.installedAt)
    }
}
