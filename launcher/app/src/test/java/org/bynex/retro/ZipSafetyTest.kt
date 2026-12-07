package org.bynex.retro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipSafetyTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun zip(path: String, entries: Map<String, ByteArray>): File {
        val file = temp.root.resolve(path)
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream()).use { out ->
            for ((name, content) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(content)
                out.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `un zip normal es seguro y se extrae dentro del destino`() {
        val source = zip(
            "roms/juego.zip",
            mapOf(
                "juego.nes" to "contenido".toByteArray(),
                "docs/leeme.txt" to "hola".toByteArray()
            )
        )
        val report = ZipSafety.inspect(source)
        assertTrue(report.details.toString(), report.safe)
        assertEquals(2, report.entries.size)

        val destination = temp.newFolder("destino")
        val extraction = ZipSafety.extract(source, destination)
        assertTrue(extraction.details.toString(), extraction.safe)
        assertEquals(2, extraction.extracted.size)
        assertArrayEquals(
            "contenido".toByteArray(),
            destination.resolve("juego.nes").readBytes()
        )
        assertTrue(destination.resolve("docs/leeme.txt").isFile)
    }

    @Test
    fun `detecta Zip Slip y no extrae nada`() {
        val source = zip(
            "malicioso.zip",
            mapOf(
                "../fuera.nes" to "malo".toByteArray(),
                "a/../../tambien-fuera.nes" to "malo".toByteArray()
            )
        )
        val report = ZipSafety.inspect(source)
        assertFalse(report.safe)
        assertTrue(ValidationProblem.ZIP_SLIP in report.problems)

        val destination = temp.newFolder("caja")
        val extraction = ZipSafety.extract(source, destination)
        assertFalse(extraction.safe)
        assertTrue(extraction.extracted.isEmpty())
        assertFalse(temp.root.resolve("fuera.nes").exists())
        assertFalse(destination.listFiles()?.any { it.name.contains("fuera") } ?: false)
    }

    @Test
    fun `rechaza rutas absolutas dentro del zip`() {
        val source = zip("absoluto.zip", mapOf("/data/local/tmp/x.nes" to "x".toByteArray()))
        val report = ZipSafety.inspect(source)
        assertTrue(ValidationProblem.ZIP_SLIP in report.problems)
    }

    @Test
    fun `rechaza una bomba por tamano descomprimido`() {
        val zeros = ByteArray(5 * 1024 * 1024)
        val source = zip("bomba.zip", mapOf("relleno.bin" to zeros))
        val report = ZipSafety.inspect(
            source,
            ZipSafety.Limits(maxUncompressedBytes = 1024 * 1024)
        )

        assertFalse(report.safe)
        assertTrue(ValidationProblem.ZIP_BOMB in report.problems)
        assertTrue(ZipSafety.extract(source, temp.newFolder("destino")).extracted.isEmpty())
    }

    @Test
    fun `respeta el limite de entradas`() {
        val source = zip(
            "muchos.zip",
            mapOf("a.nes" to "a".toByteArray(), "b.nes" to "b".toByteArray(), "c.nes" to "c".toByteArray())
        )
        val report = ZipSafety.inspect(source, ZipSafety.Limits(maxEntries = 2))
        assertTrue(ValidationProblem.ZIP_TOO_MANY_ENTRIES in report.problems)
    }

    @Test
    fun `un zip vacio no es instalable`() {
        val source = zip("vacio.zip", emptyMap())
        val report = ZipSafety.inspect(source)
        assertEquals(listOf(ValidationProblem.ZIP_EMPTY), report.problems)
    }

    @Test
    fun `un archivo que no es zip informa que es ilegible`() {
        val fake = temp.root.resolve("falso.zip").apply { writeText("no soy un zip") }
        val report = ZipSafety.inspect(fake)
        assertEquals(listOf(ValidationProblem.ZIP_UNREADABLE), report.problems)
    }

    @Test
    fun `no confunde nombres normales con rutas peligrosas`() {
        assertFalse(ZipSafety.isUnsafeEntry("carpeta/juego.nes"))
        assertFalse(ZipSafety.isUnsafeEntry("juego..nes"))
        assertTrue(ZipSafety.isUnsafeEntry("../juego.nes"))
        assertTrue(ZipSafety.isUnsafeEntry("carpeta/../../juego.nes"))
        assertTrue(ZipSafety.isUnsafeEntry("C:/juego.nes"))
    }
}
