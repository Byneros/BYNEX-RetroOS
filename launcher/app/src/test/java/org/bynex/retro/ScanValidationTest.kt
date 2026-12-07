package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ScanValidationTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun file(path: String, bytes: ByteArray = "x".toByteArray()): File =
        temp.root.resolve(path).apply {
            parentFile?.mkdirs()
            writeBytes(bytes)
        }

    private fun scan() = RomScanner.scanDetailed(temp.root)

    @Test
    fun `rechaza un ejecutable disfrazado de ROM`() {
        file("nes/juego.nes", byteArrayOf(0x4D, 0x5A, 0x00, 0x00))
        file("nes/valido.nes")

        val result = scan()

        assertEquals(listOf("valido.nes"), result.roms.map { it.file.name })
        assertEquals(1, result.diagnostics.rejectedByReason[RejectReason.EXECUTABLE])
    }

    @Test
    fun `rechaza archivos vacios y firmas que no corresponden`() {
        file("nes/vacio.nes", ByteArray(0))
        file("nes/comprimido.nes", byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        file("nes/bueno.nes")

        val result = scan()
        val reasons = result.diagnostics.rejectedByReason

        assertEquals(listOf("bueno.nes"), result.roms.map { it.file.name })
        assertEquals(1, reasons[RejectReason.EMPTY_FILE])
        assertEquals(1, reasons[RejectReason.SIGNATURE])
    }

    @Test
    fun `acepta un CUE con su BIN y la lista como una sola ROM`() {
        file("psx/juego (Track 1).bin", byteArrayOf(1, 2, 3))
        file(
            "psx/juego.cue",
            """
            FILE "juego (Track 1).bin" BINARY
              TRACK 01 MODE2/2352
                INDEX 01 00:00:00
            """.trimIndent().toByteArray()
        )

        val result = scan()

        assertEquals(1, result.roms.size)
        assertTrue(result.roms.single().file.name.endsWith(".cue"))
        // El BIN no es una ROM de PSX por sí mismo: solo se rechaza por extensión.
        assertEquals(setOf(RejectReason.EXTENSION), result.diagnostics.rejectedByReason.keys)
    }

    @Test
    fun `rechaza un CUE sin su pista`() {
        file(
            "psx/roto.cue",
            "FILE \"no-existe.bin\" BINARY\n  TRACK 01 MODE2/2352".toByteArray()
        )

        val result = scan()

        assertTrue(result.roms.isEmpty())
        assertEquals(1, result.diagnostics.rejectedByReason[RejectReason.MISSING_REFERENCE])
    }

    @Test
    fun `rechaza referencias que salen de la carpeta`() {
        file("otro.bin")
        file(
            "psx/escape.cue",
            "FILE \"../otro.bin\" BINARY\n  TRACK 01 MODE2/2352".toByteArray()
        )

        val result = scan()

        assertTrue(result.roms.isEmpty())
        assertEquals(1, result.diagnostics.rejectedByReason[RejectReason.UNSAFE_REFERENCE])
    }

    @Test
    fun `acepta una playlist m3u cuyos discos existen`() {
        for (disc in 1..2) {
            file("psx/juego (Disco $disc).bin", byteArrayOf(disc.toByte()))
            file(
                "psx/juego (Disco $disc).cue",
                "FILE \"juego (Disco $disc).bin\" BINARY\n  TRACK 01 MODE2/2352".toByteArray()
            )
        }
        file("psx/juego.m3u", "juego (Disco 1).cue\njuego (Disco 2).cue".toByteArray())

        val result = scan()

        assertTrue(result.roms.any { it.file.extension == "m3u" })
        assertTrue(result.roms.any { it.file.extension == "cue" })
        assertEquals(setOf(RejectReason.EXTENSION), result.diagnostics.rejectedByReason.keys)
    }

    @Test
    fun `las ROMs sin firma conocida siguen entrando`() {
        file("snes/juego.sfc", "contenido-cualquiera".toByteArray())
        file("gba/juego.gba", "contenido-cualquiera".toByteArray())

        val result = scan()

        assertEquals(2, result.roms.size)
        assertTrue(result.diagnostics.rejected.isEmpty())
    }
}
