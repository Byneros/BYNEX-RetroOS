package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Regresiones del Sprint 1 (biblioteca): detección de .nes, profundidad 0,
 * clasificación, filtros restaurados, root inválido o ilegible, `listFiles()`
 * nulo, rutas canónicas y nombres con espacios o caracteres especiales.
 */
class LibraryScanTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun file(path: String, content: String = "x"): File =
        temp.root.resolve(path).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    private fun dir(path: String): File =
        temp.root.resolve(path).apply { mkdirs() }

    /** Escáner con un listado de directorios simulado para bloquear rutas. */
    private fun scanner(blocked: Set<File>, inject: Map<File, Array<File>> = emptyMap()) =
        DirectoryLister { target ->
            if (target in blocked) null
            else inject[target] ?: target.listFiles()
        }

    // -------------------------------------------------------- detección básica

    @Test
    fun `una unica ROM nes se detecta en profundidad 0 y se clasifica como NES`() {
        val rom = file("nes/Spacegulls-1.1.nes", "ROM")

        val result = RomScanner.scanDetailed(temp.root, maxDepth = 0)

        assertEquals(1, result.roms.size)
        assertEquals("Spacegulls-1.1.nes", result.roms.single().file.name)
        assertEquals(RetroSystem.NES, result.roms.single().system)
        assertEquals(ScanStatus.READY, result.diagnostics.status)
        assertEquals(listOf(RetroSystem.NES), result.diagnostics.systemsFound)
        assertEquals(1, result.diagnostics.accepted)
        assertEquals(0, result.diagnostics.filesSeen - result.diagnostics.accepted)
        assertEquals("ROM", rom.readText())
    }

    @Test
    fun `profundidad 0 ignora subcarpetas y profundidad 1 las incluye`() {
        file("nes/plano.nes")
        file("nes/Sub Carpeta/anidado.nes")

        assertEquals(
            listOf("plano.nes"),
            RomScanner.scanDetailed(temp.root, 0).roms.map { it.file.name }
        )
        assertEquals(
            listOf("anidado.nes", "plano.nes"),
            RomScanner.scanDetailed(temp.root, 1).roms.map { it.file.name }.sorted()
        )
    }

    // -------------------------------------------------------------- filtros

    @Test
    fun `un filtro NES restaurado sigue mostrando Spacegulls`() {
        file("nes/Spacegulls-1.1.nes")
        file("snes/otro.sfc")
        val roms = RomScanner.scanDetailed(temp.root).roms

        // Mismos valores que Settings.systemFilter/favoritesOnly devuelven al
        // arrancar: sistema NES, sin solo favoritos y sin texto de búsqueda.
        val restored = RomScanner.query(
            roms = roms,
            text = "",
            system = RetroSystem.NES,
            favoritesOnly = false,
            favorites = emptySet(),
            sort = SortOrder.NAME
        )

        assertEquals(listOf("Spacegulls-1.1.nes"), restored.map { it.file.name })
        assertEquals(listOf(RetroSystem.NES), restored.map { it.system })

        val allSystems = RomScanner.query(roms, system = null)
        assertEquals(2, allSystems.size)
    }

    @Test
    fun `restablecer filtros vuelve a mostrar todo sin perder favoritos`() {
        file("nes/Spacegulls-1.1.nes")
        val roms = RomScanner.scanDetailed(temp.root).roms
        val favorites = setOf(roms.single().file.absolutePath)

        // Filtros activos que ocultan el juego.
        assertEquals(
            0,
            RomScanner.query(roms, system = RetroSystem.SNES, favoritesOnly = true, favorites = favorites).size
        )
        // Tras restablecer: sin sistema, sin solo favoritos y sin búsqueda.
        val reset = RomScanner.query(roms, text = "", system = null, favoritesOnly = false, favorites = favorites)
        assertEquals(1, reset.size)
        assertEquals(favorites, setOf(reset.single().file.absolutePath))
    }

    @Test
    fun `la busqueda que no coincide explica los resultados ocultos`() {
        file("nes/Spacegulls-1.1.nes")
        val roms = RomScanner.scanDetailed(temp.root).roms

        val hidden = RomScanner.query(roms, text = "zelda")

        assertTrue(hidden.isEmpty())
        assertTrue(roms.isNotEmpty())
    }

    // ---------------------------------------------------- fallos de almacenamiento

    @Test
    fun `directorio inexistente informa ROOT_MISSING sin excepcion`() {
        val result = RomScanner.scanDetailed(File(temp.root, "no_existe"))

        assertEquals(ScanStatus.ROOT_MISSING, result.diagnostics.status)
        assertFalse(result.diagnostics.rootExists)
        assertTrue(result.roms.isEmpty())
        assertTrue(result.diagnostics.rejected.isEmpty())
    }

    @Test
    fun `una ruta que es archivo informa ROOT_NOT_DIRECTORY`() {
        val result = RomScanner.scanDetailed(file("archivo.txt"))

        assertEquals(ScanStatus.ROOT_NOT_DIRECTORY, result.diagnostics.status)
        assertTrue(result.diagnostics.rootExists)
        assertFalse(result.diagnostics.rootIsDirectory)
    }

    @Test
    fun `listFiles nulo en la raiz informa ROOT_UNREADABLE`() {
        dir("nes")
        val result = RomScanner.scanDetailed(temp.root, lister = scanner(setOf(temp.root)))

        assertEquals(ScanStatus.ROOT_UNREADABLE, result.diagnostics.status)
        assertTrue(result.diagnostics.rootExists)
        assertFalse(result.diagnostics.rootReadable)
        assertTrue(result.diagnostics.isPermissionProblem)
        assertTrue(result.roms.isEmpty())
        assertTrue(result.diagnostics.error != null)
    }

    @Test
    fun `una carpeta de sistema ilegible no aborta el resto del escaneo`() {
        file("nes/bueno.nes")
        File(temp.root, "snes").mkdirs()
        val snes = temp.root.resolve("snes")

        val result = RomScanner.scanDetailed(temp.root, lister = scanner(setOf(snes)))

        assertEquals(1, result.roms.size)
        assertTrue(result.inaccessible.any { it.name == "snes" })
        assertTrue(result.diagnostics.inaccessible.any { it.endsWith("snes") })
        assertEquals(listOf(RetroSystem.NES, RetroSystem.SNES), result.diagnostics.systemsFound)
    }

    @Test
    fun `sin carpetas de sistema el estado es NO_SYSTEM_FOLDERS`() {
        file("Spacegulls-1.1.nes")

        val result = RomScanner.scanDetailed(temp.root)

        assertEquals(ScanStatus.NO_SYSTEM_FOLDERS, result.diagnostics.status)
        assertTrue(result.roms.isEmpty())
        assertTrue(result.diagnostics.systemsFound.isEmpty())
    }

    @Test
    fun `carpeta de sistema vacia da EMPTY_LIBRARY`() {
        dir("nes")

        val result = RomScanner.scanDetailed(temp.root)

        assertEquals(ScanStatus.EMPTY_LIBRARY, result.diagnostics.status)
    }

    // ------------------------------------------------------------ rechazos

    @Test
    fun `se registran los motivos de rechazo de los archivos descartados`() {
        file("nes/bueno.nes")
        file("nes/notas.txt")
        file("nes/.oculto.nes")
        file("nes/juego.zip")

        val result = RomScanner.scanDetailed(temp.root)
        val byReason = result.diagnostics.rejectedByReason

        assertEquals(1, byReason[RejectReason.HIDDEN])
        assertEquals(2, byReason[RejectReason.EXTENSION])
        assertEquals(4, result.diagnostics.filesSeen)
        assertEquals(1, result.diagnostics.accepted)
        assertTrue(result.diagnostics.rejected.all { !it.name.contains(File.separator) })
    }

    @Test
    fun `un archivo fuera de la raiz se rechaza aunque aparezca en el listado`() {
        val root = temp.newFolder("roms")
        val nesDir = File(root, "nes").apply { mkdirs() }
        nesDir.resolve("bueno.nes").writeText("x")
        // Archivo hermano de la raíz, no dentro de ella.
        val outside = temp.root.resolve("intruso.nes").apply { writeText("x") }

        val result = RomScanner.scanDetailed(
            root,
            lister = scanner(emptySet(), mapOf(nesDir to arrayOf(nesDir.resolve("bueno.nes"), outside)))
        )

        assertEquals(listOf("bueno.nes"), result.roms.map { it.file.name })
        assertEquals(1, result.diagnostics.rejectedByReason[RejectReason.OUTSIDE_ROOT])
    }

    // -------------------------------------------------- nombres y rutas

    @Test
    fun `acepta extension en mayusculas espacios parentesis y acentos`() {
        file("nes/Spacegulls-1.1.NES")
        file("nes/Super Mario Bros. (USA) [h1].nes")
        file("nes/Juego ñandú_2024.nes")

        val result = RomScanner.scanDetailed(temp.root)

        assertEquals(3, result.roms.size)
        assertTrue(result.roms.all { it.system == RetroSystem.NES })
        assertTrue(result.roms.any { it.title == "Super Mario Bros (USA) [h1]" })
        assertTrue(result.roms.any { it.title == "Juego ñandú 2024" })
    }

    @Test
    fun `la ruta canonica de la raiz se informa y no cambia la clasificacion`() {
        file("nes/Spacegulls-1.1.nes")

        val result = RomScanner.scanDetailed(temp.root)

        assertEquals(temp.root.canonicalFile.path, result.diagnostics.rootCanonicalPath)
        assertEquals(1, result.roms.size)
    }

    @Test
    fun `el escaneo no modifica ni elimina las ROMs`() {
        val rom = file("nes/Spacegulls-1.1.nes", "contenido-original")

        RomScanner.scanDetailed(temp.root)
        RomScanner.scanDetailed(temp.root)

        assertTrue(rom.exists())
        assertEquals("contenido-original", rom.readText())
    }

    // ------------------------------------------------ actualización asíncrona

    @Test
    fun `solo el escaneo mas reciente puede publicar resultados`() {
        val generation = ScanGeneration()

        val first = generation.next()
        val second = generation.next()

        assertFalse(generation.isCurrent(first))
        assertTrue(generation.isCurrent(second))

        generation.invalidate()
        assertFalse(generation.isCurrent(second))
    }
}
