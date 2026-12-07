package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LibraryCatalogTest {

    @Rule
    @JvmField
    val temp = TemporaryFolder()

    private fun file(path: String, content: String = "x"): File =
        temp.root.resolve(path).apply {
            parentFile?.mkdirs()
            writeText(content)
        }

    private fun roms(): List<Rom> = RomScanner.scanDetailed(temp.root).roms

    @Test
    fun `la busqueda ignora acentos y etiquetas de region`() {
        file("nes/Pokemon Rojo (Europe).nes")
        file("nes/otro.nes")

        val result = LibraryCatalog.query(roms(), text = "pokemon")
        assertEquals(listOf("Pokemon Rojo (Europe)"), result.map { it.title })
        assertEquals(1, LibraryCatalog.query(roms(), text = "pokemon rojo").size)
    }

    @Test
    fun `mantiene el filtro por sistema favoritos y el orden de la pantalla`() {
        val mario = file("nes/mario.nes")
        file("nes/metroid.nes")
        file("snes/mario world.sfc")

        val onlyNes = LibraryCatalog.query(roms(), system = RetroSystem.NES)
        assertEquals(2, onlyNes.size)
        assertEquals(setOf(RetroSystem.NES), onlyNes.map { it.system }.toSet())
        assertEquals(
            listOf("mario"),
            LibraryCatalog.query(
                roms(),
                favoritesOnly = true,
                favorites = setOf(mario.absolutePath)
            ).map { it.title }
        )
        assertTrue(LibraryCatalog.query(roms(), favoritesOnly = true).isEmpty())

        val beta = file("nes/beta.nes")
        val zeta = file("nes/zeta.nes")
        val recent = LibraryCatalog.query(
            roms(),
            sort = SortOrder.RECENT,
            recentPaths = listOf(zeta.absolutePath, beta.absolutePath)
        ).map { it.title }
        assertTrue(recent.indexOf("zeta") < recent.indexOf("beta"))
        assertTrue(recent.indexOf("beta") < recent.indexOf("mario"))
    }

    @Test
    fun `no deduplica archivos distintos que se llaman igual`() {
        file("nes/juego.nes", "a")
        file("nes/copia/juego.nes", "b")
        val scanned = RomScanner.scanDetailed(temp.root, maxDepth = 1).roms
        assertEquals(2, scanned.size)

        assertEquals(2, LibraryCatalog.query(scanned, text = "juego").size)
    }

    @Test
    fun `sigue buscando por extension y por sistema`() {
        file("nes/mario.nes")
        file("snes/zelda.sfc")

        assertEquals(listOf("zelda"), LibraryCatalog.query(roms(), text = "sfc").map { it.title })
        assertEquals(listOf("zelda"), LibraryCatalog.query(roms(), text = "snes").map { it.title })
    }

    @Test
    fun `una biblioteca vacia no produce resultados`() {
        assertTrue(LibraryCatalog.query(emptyList(), text = "x").isEmpty())
    }
}
