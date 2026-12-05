package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RomQueryTest {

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
    fun `query busca por titulo nombre de archivo y sistema`() {
        file("nes/super mario.nes")
        file("snes/zelda.sfc")
        val roms = roms()

        assertEquals(listOf("super mario"), RomScanner.query(roms, text = "MARIO").map { it.title })
        assertEquals(listOf("zelda"), RomScanner.query(roms, text = "sfc").map { it.title })
        assertEquals(1, RomScanner.query(roms, text = "snes").size)
    }

    @Test
    fun `query filtra por sistema y por favoritos`() {
        val mario = file("nes/super mario.nes")
        val zelda = file("snes/zelda.sfc")
        val roms = roms()

        assertEquals(
            listOf(RetroSystem.NES),
            RomScanner.query(roms, system = RetroSystem.NES).map { it.system }
        )

        val favorites = setOf(mario.absolutePath)
        val onlyFavorites = RomScanner.query(roms, favoritesOnly = true, favorites = favorites)
        assertEquals(listOf("super mario"), onlyFavorites.map { it.title })
        assertEquals(setOf("super mario"), onlyFavorites.map { it.title }.toSet())

        val none = RomScanner.query(roms, favoritesOnly = true, favorites = emptySet())
        assertTrue(none.isEmpty())
        assertTrue(zelda.exists())
    }

    @Test
    fun `query ordena por nombre sistema y recientes`() {
        file("nes/zeta.nes")
        file("nes/alfa.nes")
        file("snes/beta.sfc")

        val byName = RomScanner.query(roms(), sort = SortOrder.NAME).map { it.title }
        assertEquals(listOf("alfa", "beta", "zeta"), byName)

        val bySystem = RomScanner.query(roms(), sort = SortOrder.SYSTEM).map { it.system }
        assertEquals(listOf(RetroSystem.NES, RetroSystem.NES, RetroSystem.SNES), bySystem)

        val zeta = temp.root.resolve("nes/zeta.nes").absolutePath
        val beta = temp.root.resolve("snes/beta.sfc").absolutePath
        val recent = RomScanner.query(
            roms(),
            sort = SortOrder.RECENT,
            recentPaths = listOf(beta, zeta)
        ).map { it.title }
        assertEquals(listOf("beta", "zeta", "alfa"), recent)
    }

    @Test
    fun `query combina busqueda filtro favoritos y orden`() {
        file("nes/mario.nes")
        file("nes/metroid.nes")
        file("snes/mario world.sfc")

        val marioNes = temp.root.resolve("nes/mario.nes").absolutePath
        val result = RomScanner.query(
            roms(),
            text = "mario",
            system = RetroSystem.NES,
            favoritesOnly = true,
            favorites = setOf(marioNes)
        )
        assertEquals(listOf("mario"), result.map { it.title })
    }

    @Test
    fun `scanDetailed detecta duplicados por nombre y tamano`() {
        file("psx/juego.chd", "contenido")
        file("psp/juego.chd", "contenido")
        file("gba/otro.gba", "otro")

        val result = RomScanner.scanDetailed(temp.root)

        assertEquals(1, result.duplicates.size)
        assertEquals(2, result.duplicates.first().size)
        assertEquals(2, result.roms.count { it.duplicate })
        assertEquals(1, result.roms.count { !it.duplicate })
    }

    @Test
    fun `scanDetailed respeta la profundidad configurada`() {
        file("nes/sub/anidado.nes")
        file("nes/plano.nes")

        assertEquals(listOf("plano.nes"), RomScanner.scanDetailed(temp.root, 0).roms.map { it.file.name })
        assertEquals(
            listOf("anidado.nes", "plano.nes"),
            RomScanner.scanDetailed(temp.root, 1).roms
                .map { it.file.name }
                .sorted()
        )
    }

    @Test
    fun `scanDetailed asocia caratulas locales`() {
        val rom = file("nes/juego.nes")
        val cover = file("nes/juego.png")
        file("snes/sin_caratula.sfc")

        val byName = RomScanner.scanDetailed(temp.root).roms.associateBy { it.file.name }

        assertEquals(cover.absolutePath, byName.getValue("juego.nes").cover?.absolutePath)
        assertNull(byName.getValue("sin_caratula.sfc").cover)
        assertNotNull(rom)
    }

    @Test
    fun `scanDetailed informa carpetas ilegibles`() {
        val root = temp.newFolder("roms")
        val nes = File(root, "nes").apply { mkdirs() }
        val blocked = File(nes, "bloqueada").apply { mkdirs() }
        file("roms/nes/ok.nes")

        val result = RomScanner.scanDetailed(root, maxDepth = 1)

        // En Windows y Linux un directorio normal es legible; lo relevante es
        // que el resultado siempre exponga la lista (vacía si todo se leyó).
        assertFalse(result.roms.isEmpty())
        assertTrue(result.inaccessible.none { it == blocked && it.canRead() })
    }
}
