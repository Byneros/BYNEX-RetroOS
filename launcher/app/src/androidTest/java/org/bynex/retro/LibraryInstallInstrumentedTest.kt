package org.bynex.retro

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * GC-3 en el dispositivo: instala descargas reales en el almacenamiento de la
 * app, no en un directorio temporal de la JVM.
 *
 * Cubre lo que las pruebas JVM no pueden: copia atómica sobre `ext4`, borrado
 * del origen tras mover, carátula junto a la descarga y conflictos con contenido
 * distinto. El servidor HTTP no participa: aquí se prueba la instalación, que es
 * el paso posterior a una descarga ya verificada.
 */
@RunWith(AndroidJUnit4::class)
class LibraryInstallInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** Zona de trabajo dentro de `filesDir`: almacenamiento interno real. */
    private lateinit var sandbox: File
    private lateinit var downloads: File
    private lateinit var library: File

    /** Cabecera iNES válida para que [MediaValidator] no la rechace. */
    private fun nesBody(seed: Int): ByteArray =
        byteArrayOf(0x4E, 0x45, 0x53, 0x1A, 0x02, 0x01, 0x00, 0x00) +
            ByteArray(4096) { ((it * seed) % 251).toByte() }

    private fun cleanDir(dir: File) {
        dir.deleteRecursively()
        assertTrue("no se pudo crear ${dir.absolutePath}", dir.mkdirs())
    }

    private fun request(fileName: String, sha256: String) = DownloadRequest(
        id = "gc3-instrumentado-$fileName",
        gameId = "manual:$fileName",
        title = fileName.substringBeforeLast('.'),
        url = "https://example.invalid/$fileName",
        sha256 = sha256,
        fileName = fileName,
        license = GameLicense.HOMEBREW,
        system = RetroSystem.NES,
        providerId = "manual"
    )

    @Before
    fun setUp() {
        sandbox = File(context.filesDir, "gc3-install-test")
        downloads = File(sandbox, "downloads")
        library = File(sandbox, "library")
        cleanDir(sandbox)
        cleanDir(downloads)
    }

    @After
    fun tearDown() {
        sandbox.deleteRecursively()
    }

    @Test
    fun instalaLaRomRealYDejaCaratulaYMetadatos() {
        val body = nesBody(7)
        val source = File(downloads, "spacegulls.nes").apply { writeBytes(body) }
        val cover = File(downloads, "spacegulls.png").apply { writeBytes(nesBody(3)) }
        val detail = request("spacegulls.nes", Sha256.of(source))

        val result = LibraryInstaller.install(source, detail, library)

        assertNull("motivo: ${result.problem} ${result.details}", result.problem)
        val target = File(library, "nes/spacegulls.nes")
        assertEquals(target, result.target)
        assertTrue("la ROM debe estar en ${target.absolutePath}", target.isFile)
        assertArrayEquals(body, target.readBytes())
        assertEquals(Sha256.of(target), detail.sha256)

        // Carátula con la convención de RomScanner: <sistema>/covers/<juego>.png
        assertEquals(File(library, "nes/covers/spacegulls.png"), result.cover)
        assertArrayEquals(cover.readBytes(), result.cover?.readBytes())

        // move = true por defecto: el origen no se duplica.
        assertFalse("el origen debe borrarse tras mover", source.exists())
        assertFalse(cover.exists())

        // No quedan temporales de la copia atómica en la biblioteca.
        assertTrue(
            "quedaron temporales: ${File(library, "nes").list()?.toList()}",
            File(library, "nes").listFiles().orEmpty().none { it.name.endsWith(".bynex-tmp") }
        )

        assertTrue(LibraryInstaller.isInstalled(detail, library))
        val meta = LibraryInstaller.metadataOf(detail, target, installedAt = 1_700_000_000_000)
        assertEquals(target.absolutePath, meta.path)
        assertEquals("nes", meta.systemFolder)
        assertEquals(detail.sha256, meta.sha256)
        assertEquals(1_700_000_000_000, meta.installedAt)
    }

    @Test
    fun sinMoverConservaElOrigenYNoDuplicaElDestino() {
        val source = File(downloads, "copy.nes").apply { writeBytes(nesBody(11)) }
        val detail = request("copy.nes", Sha256.of(source))

        val result = LibraryInstaller.install(source, detail, library, move = false)

        assertNull("motivo: ${result.problem}", result.problem)
        assertTrue("el origen debe seguir con move = false", source.isFile)
        assertTrue(File(library, "nes/copy.nes").isFile)

        // Repetir sin mover no duplica: el mismo hash ya está instalado.
        val again = LibraryInstaller.install(source, detail, library, move = false)
        assertEquals(InstallProblem.ALREADY_INSTALLED, again.problem)
        assertTrue(File(library, "nes/copy.nes").isFile)
    }

    @Test
    fun unHashQueNoCoincideNoEscribeNada() {
        val source = File(downloads, "tampered.nes").apply { writeBytes(nesBody(5)) }
        val declared = Sha256.of(nesBody(9))
        // Se altera el archivo después de declarar el hash, como un proveedor que
        // sirve otro contenido.
        source.writeBytes(nesBody(13))

        val result = LibraryInstaller.install(source, request("tampered.nes", declared), library)

        assertEquals(InstallProblem.HASH_MISMATCH, result.problem)
        assertFalse(File(library, "nes/tampered.nes").exists())
        assertTrue("el origen no se borra si falla", source.isFile)
    }

    @Test
    fun unCueConSuPistaSeInstalaCompletoYSeLimpiaElOrigen() {
        val bin = File(downloads, "disc.bin").apply { writeBytes(nesBody(17)) }
        val cue = File(downloads, "disc.cue").apply {
            writeText("FILE \"disc.bin\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n")
        }
        val detail = request("disc.cue", Sha256.of(cue)).copy(system = RetroSystem.PSX)

        val result = LibraryInstaller.install(cue, detail, library)

        assertNull("motivo: ${result.problem} ${result.details}", result.problem)
        assertTrue(File(library, "psx/disc.cue").isFile)
        assertTrue("la pista debe viajar con el CUE", File(library, "psx/disc.bin").isFile)
        assertArrayEquals(nesBody(17), File(library, "psx/disc.bin").readBytes())
        assertEquals(2, result.copied.size)
        assertFalse(cue.exists())
        assertFalse("la pista también se borra al mover", bin.exists())
    }

    @Test
    fun noSobrescribeUnaRomDistintaYaInstalada() {
        val first = File(downloads, "classic.nes").apply { writeBytes(nesBody(2)) }
        assertNull(
            LibraryInstaller.install(first, request("classic.nes", Sha256.of(first)), library).problem
        )
        val installed = File(library, "nes/classic.nes")
        val original = installed.readBytes()

        val second = File(downloads, "classic.nes").apply { writeBytes(nesBody(19)) }
        val conflict = LibraryInstaller.install(
            second,
            request("classic.nes", Sha256.of(second)),
            library,
            move = false
        )

        assertEquals(InstallProblem.DESTINATION_CONFLICT, conflict.problem)
        assertArrayEquals("la ROM instalada no debe cambiar", original, installed.readBytes())
        assertTrue("el origen se conserva ante un conflicto", second.isFile)
    }

    @Test
    fun unEjecutableConExtensionDeRomSeRechazaAntesDeCopiar() {
        // ELF: 0x7F 'E' 'L' 'F'
        val elf = byteArrayOf(0x7F, 0x45, 0x4C, 0x46.toByte()) + ByteArray(512) { 1 }
        val source = File(downloads, "payload.nes").apply { writeBytes(elf) }

        val result = LibraryInstaller.install(source, request("payload.nes", Sha256.of(source)), library)

        assertEquals(InstallProblem.VALIDATION_FAILED, result.problem)
        assertTrue(result.validation?.problems.orEmpty().contains(ValidationProblem.EXECUTABLE_SIGNATURE))
        assertFalse(File(library, "nes/payload.nes").exists())
        assertTrue(source.isFile)
    }
}
