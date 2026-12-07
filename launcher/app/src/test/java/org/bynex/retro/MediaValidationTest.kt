package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaValidationTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun file(path: String, bytes: ByteArray = "rom".toByteArray()): File =
        temp.root.resolve(path).apply {
            parentFile?.mkdirs()
            writeBytes(bytes)
        }

    private fun text(path: String, content: String): File = file(path, content.toByteArray())

    @Test
    fun `acepta una ROM NES con su firma`() {
        val rom = file("nes/juego.nes", byteArrayOf(0x4E, 0x45, 0x53, 0x1A, 0x01, 0x02))
        val result = MediaValidator.validate(rom)

        assertTrue(result.valid)
        assertEquals(RetroSystem.NES, result.system)
        assertEquals(MediaKind.ROM, result.kind)
    }

    @Test
    fun `rechaza ejecutables aunque la extension sea de ROM`() {
        val pe = file("nes/juego.nes", byteArrayOf(0x4D, 0x5A, 0x00, 0x00))
        val elf = file("gba/juego.gba", byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x01))
        val dex = file("snes/juego.sfc", "dex\n035\u0000".toByteArray())

        for (candidate in listOf(pe, elf, dex)) {
            val result = MediaValidator.validate(candidate)
            assertFalse(result.valid)
            assertTrue(ValidationProblem.EXECUTABLE_SIGNATURE in result.problems)
        }
    }

    @Test
    fun `rechaza un contenedor comprimido disfrazado de ROM`() {
        val zip = file("nes/juego.nes", byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00))
        val result = MediaValidator.validate(zip)
        assertTrue(ValidationProblem.SIGNATURE_MISMATCH in result.problems)
    }

    @Test
    fun `rechaza extensiones no admitidas, vacios y sistemas que no corresponden`() {
        assertEquals(
            listOf(ValidationProblem.EXTENSION_NOT_ALLOWED),
            MediaValidator.validate(text("nes/notas.txt", "hola")).problems
        )
        assertEquals(
            listOf(ValidationProblem.EMPTY),
            MediaValidator.validate(file("nes/vacio.nes", ByteArray(0))).problems
        )
        assertEquals(
            listOf(ValidationProblem.EXTENSION_NOT_ALLOWED),
            MediaValidator.validate(text("snes/juego.sfc", "rom"), system = RetroSystem.NES).problems
        )
        assertEquals(
            listOf(ValidationProblem.MISSING),
            MediaValidator.validate(File(temp.root, "nes/no-existe.nes")).problems
        )
    }

    private fun cue(path: String, content: String): File = text(path, content)

    private fun validCue(path: String, binName: String): File {
        file("psx/$binName", byteArrayOf(1, 2, 3, 4))
        return cue(
            path,
            """
            FILE "$binName" BINARY
              TRACK 01 MODE2/2352
                INDEX 01 00:00:00
            """.trimIndent()
        )
    }

    @Test
    fun `un CUE con su pista valida y referencia el BIN`() {
        val cue = validCue("psx/juego.cue", "juego (Track 1).bin")
        val result = MediaValidator.validate(cue)

        assertTrue(result.valid)
        assertEquals(MediaKind.DISC_IMAGE, result.kind)
        assertEquals(RetroSystem.PSX, result.system)
        assertEquals(
            listOf(temp.root.resolve("psx/juego (Track 1).bin").canonicalFile),
            result.referencedFiles
        )
    }

    @Test
    fun `un CUE sin su BIN, sin TRACK o sin FILE no es valido`() {
        val missing = cue(
            "psx/falta.cue",
            "FILE \"no-existe.bin\" BINARY\n  TRACK 01 MODE2/2352"
        )
        assertTrue(ValidationProblem.CUE_FILE_MISSING in MediaValidator.validate(missing).problems)

        val noTrack = text("psx/sin-track.cue", "FILE \"a.bin\" BINARY")
        file("psx/a.bin")
        assertEquals(
            listOf(ValidationProblem.CUE_TRACK_MISSING),
            MediaValidator.validate(noTrack).problems
        )

        val noFiles = text("psx/sin-file.cue", "  TRACK 01 MODE2/2352")
        assertEquals(
            listOf(ValidationProblem.CUE_NO_FILES),
            MediaValidator.validate(noFiles).problems
        )
    }

    @Test
    fun `un CUE no puede referenciar archivos fuera de su carpeta`() {
        file("otro.bin")
        val escapeCue = cue(
            "psx/escape.cue",
            "FILE \"../otro.bin\" BINARY\n  TRACK 01 MODE2/2352"
        )
        val result = MediaValidator.validate(escapeCue)

        assertTrue(ValidationProblem.CUE_PATH_OUTSIDE in result.problems)
        assertTrue(result.referencedFiles.isEmpty())
    }

    @Test
    fun `una playlist m3u multidisco valida cada CUE y sus pistas`() {
        validCue("psx/juego (Disco 1).cue", "juego (Disco 1).bin")
        validCue("psx/juego (Disco 2).cue", "juego (Disco 2).bin")
        val m3u = text(
            "psx/juego.m3u",
            """
            # dos discos
            juego (Disco 1).cue

            juego (Disco 2).cue
            """.trimIndent()
        )
        val result = MediaValidator.validate(m3u)

        assertTrue(result.details.toString(), result.valid)
        assertEquals(MediaKind.PLAYLIST, result.kind)
        // 2 CUE + 2 BIN
        assertEquals(4, result.referencedFiles.size)
    }

    @Test
    fun `una playlist m3u rechaza entradas fuera, inexistentes o vacias`() {
        text("psx/escape.m3u", "../disco.cue")
        assertTrue(
            ValidationProblem.M3U_ENTRY_OUTSIDE in
                MediaValidator.validate(File(temp.root, "psx/escape.m3u")).problems
        )

        text("psx/falta.m3u", "no-existe.cue")
        assertTrue(
            ValidationProblem.M3U_ENTRY_MISSING in
                MediaValidator.validate(File(temp.root, "psx/falta.m3u")).problems
        )

        text("psx/vacia.m3u", "# solo comentarios\n\n")
        assertEquals(
            listOf(ValidationProblem.M3U_EMPTY),
            MediaValidator.validate(File(temp.root, "psx/vacia.m3u")).problems
        )
    }

    @Test
    fun `un zip se clasifica y se inspecciona sin sistema`() {
        val zip = file("descargas/juego.zip", byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        val result = MediaValidator.validate(zip)

        assertEquals(MediaKind.ZIP, result.kind)
        assertNull(result.system)
        assertTrue(ValidationProblem.ZIP_UNREADABLE in result.problems)
    }
}
