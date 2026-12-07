package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCatalogTest {

    private fun game(
        id: String,
        name: String,
        system: RetroSystem? = RetroSystem.NES,
        license: GameLicense = GameLicense.UNKNOWN,
        downloadUrl: String = "",
        officialUrl: String = "",
        sha256: String = "",
        year: Int? = null,
        sizeBytes: Long? = null,
        popularity: Int? = null,
        developer: String = "",
        genre: String = "",
        compatibility: CompatibilityStatus = CompatibilityStatus.UNTESTED,
        downloadState: DownloadState = DownloadState.NOT_DOWNLOADED,
        localPath: String = ""
    ) = GameEntry(
        id = id,
        name = name,
        system = system,
        license = license,
        downloadUrl = downloadUrl,
        officialUrl = officialUrl,
        sha256 = sha256,
        year = year,
        sizeBytes = sizeBytes,
        popularity = popularity,
        developer = developer,
        genre = genre,
        compatibility = compatibility,
        downloadState = downloadState,
        localPath = localPath
    )

    @Test
    fun `normaliza acentos, etiquetas de region y separadores`() {
        assertEquals("donkey kong country", GameCatalog.normalizeName("Donkey Kong Country (USA) (Rev 1)"))
        assertEquals("pokemon rojo", GameCatalog.normalizeName("Pokémon Rojo [Europe]"))
        assertEquals("super mario bros", GameCatalog.normalizeName("  Super_Mario-Bros  "))
    }

    @Test
    fun `deduplica por identificador, hash y nombre normalizado`() {
        val hash = "a".repeat(64)
        val entries = listOf(
            game("1", "Spacegulls", sha256 = hash),
            game("1", "Spacegulls v1.1"),
            game("2", "Otra copia", sha256 = hash),
            game("3", "Spacegulls (USA)")
        )
        val merged = GameCatalog.mergeAll(entries)
        assertEquals(1, merged.size)
        assertEquals(hash, merged[0].sha256)
        // El nombre del primer registro se conserva; el resto solo completa campos.
        assertEquals("Spacegulls", merged[0].name)
    }

    @Test
    fun `no fusiona juegos de sistemas distintos con el mismo nombre`() {
        val merged = GameCatalog.mergeAll(
            listOf(
                game("nes", "Test Game", system = RetroSystem.NES),
                game("snes", "Test Game", system = RetroSystem.SNES)
            )
        )
        assertEquals(2, merged.size)
    }

    @Test
    fun `busca por nombre, desarrollador y genero`() {
        val entries = listOf(
            game("1", "Spacegulls", developer = "Byneros", genre = "Platformer"),
            game("2", "Other", developer = "Someone", genre = "Puzzle")
        )
        assertEquals(1, GameCatalog.queryAll(entries, GameQuery(text = "space")).size)
        assertEquals(1, GameCatalog.queryAll(entries, GameQuery(text = "byneros")).size)
        assertEquals(1, GameCatalog.queryAll(entries, GameQuery(text = "puzzle")).size)
        assertEquals(0, GameCatalog.queryAll(entries, GameQuery(text = "zelda")).size)
    }

    @Test
    fun `filtra por sistema, licencia y compatibilidad`() {
        val entries = listOf(
            game("1", "A", system = RetroSystem.NES, license = GameLicense.HOMEBREW),
            game("2", "B", system = RetroSystem.SNES, license = GameLicense.OPEN_SOURCE),
            game("3", "C", system = RetroSystem.NES, compatibility = CompatibilityStatus.COMPATIBLE)
        )
        assertEquals(
            1,
            GameCatalog.queryAll(entries, GameQuery(system = RetroSystem.SNES)).size
        )
        assertEquals(
            1,
            GameCatalog.queryAll(entries, GameQuery(license = GameLicense.HOMEBREW)).size
        )
        assertEquals(
            1,
            GameCatalog.queryAll(entries, GameQuery(compatibility = CompatibilityStatus.COMPATIBLE)).size
        )
    }

    @Test
    fun `solo autoriza descarga con licencia libre y HTTPS`() {
        val httpsFree = game(
            "1", "A", license = GameLicense.HOMEBREW, downloadUrl = "https://example.invalid/a.nes"
        )
        val httpFree = game(
            "2", "B", license = GameLicense.HOMEBREW, downloadUrl = "http://example.invalid/b.nes"
        )
        val httpsCommercial = game(
            "3", "C", license = GameLicense.COMMERCIAL, downloadUrl = "https://shop.invalid/c"
        )
        assertTrue(httpsFree.downloadAuthorized)
        assertFalse(httpFree.downloadAuthorized)
        assertFalse(httpsCommercial.downloadAuthorized)
    }

    @Test
    fun `etiqueta solo lo que puede comprobar`() {
        val entries = listOf(
            game(
                "1", "Free", license = GameLicense.HOMEBREW,
                downloadUrl = "https://example.invalid/a.nes"
            ),
            game(
                "2", "Store", license = GameLicense.COMMERCIAL,
                officialUrl = "https://shop.invalid/b"
            ),
            game("3", "Downloaded", downloadState = DownloadState.COMPLETED),
            game("4", "Compatible", compatibility = CompatibilityStatus.COMPATIBLE),
            game("5", "Unknown")
        )
        assertEquals(
            setOf(GameTag.HOMEBREW, GameTag.FREE_AUTHORIZED),
            GameCatalog.tagsOf(entries[0])
        )
        assertEquals(setOf(GameTag.COMMERCIAL_STORE), GameCatalog.tagsOf(entries[1]))
        assertEquals(setOf(GameTag.DOWNLOADED), GameCatalog.tagsOf(entries[2]))
        assertEquals(setOf(GameTag.COMPATIBLE), GameCatalog.tagsOf(entries[3]))
        assertTrue(GameCatalog.tagsOf(entries[4]).isEmpty())
    }

    @Test
    fun `filtra por etiquetas y favoritos`() {
        val entries = listOf(
            game("1", "A", license = GameLicense.OPEN_SOURCE, downloadUrl = "https://e.invalid/a"),
            game("2", "B", localPath = "/storage/emulated/0/BYNEX/ROMs/nes/b.nes")
        )
        assertEquals(
            1,
            GameCatalog.queryAll(
                entries, GameQuery(tags = setOf(GameTag.OPEN_SOURCE, GameTag.FREE_AUTHORIZED))
            ).size
        )
        assertEquals(
            1,
            GameCatalog.queryAll(
                entries,
                GameQuery(
                    tags = setOf(GameTag.FAVORITE),
                    favorites = setOf("/storage/emulated/0/BYNEX/ROMs/nes/b.nes")
                )
            ).size
        )
    }

    @Test
    fun `excluye desconocidos al filtrar por ano o tamano`() {
        val entries = listOf(
            game("1", "A", year = 1995, sizeBytes = 1024),
            game("2", "B")
        )
        assertEquals(1, GameCatalog.queryAll(entries, GameQuery(yearFrom = 1990)).size)
        assertEquals(1, GameCatalog.queryAll(entries, GameQuery(maxSizeBytes = 2048)).size)
        assertEquals(0, GameCatalog.queryAll(entries, GameQuery(yearTo = 1990)).size)
    }

    @Test
    fun `pagina sin perder el total`() {
        val entries = (1..25).map { game("$it", "Game $it") }
        val first = GameCatalog.query(entries, GameQuery(sort = GameSort.NAME), PageRequest(1, 10))
        val last = GameCatalog.query(entries, GameQuery(sort = GameSort.NAME), PageRequest(3, 10))
        assertEquals(10, first.items.size)
        assertEquals(25, first.total)
        assertEquals(3, first.pages)
        assertTrue(first.hasNext)
        assertEquals(5, last.items.size)
        assertFalse(last.hasNext)
    }

    @Test
    fun `ordena por nombre, ano y popularidad`() {
        val entries = listOf(
            game("1", "Zeta", year = 1995, popularity = 5),
            game("2", "alfa", year = 2000, popularity = 50),
            game("3", "Beta")
        )
        assertEquals(
            listOf("alfa", "Beta", "Zeta"),
            GameCatalog.queryAll(entries, GameQuery(sort = GameSort.NAME)).map { it.name }
        )
        assertEquals(
            listOf("Zeta", "alfa", "Beta"),
            GameCatalog.queryAll(entries, GameQuery(sort = GameSort.YEAR)).map { it.name }
        )
        assertEquals(
            listOf("alfa", "Zeta", "Beta"),
            GameCatalog.queryAll(entries, GameQuery(sort = GameSort.POPULARITY)).map { it.name }
        )
    }

    @Test
    fun `la fusion conserva la licencia y la compatibilidad mas especificas`() {
        val unknown = game("1", "Same")
        val known = game(
            "1", "Same", license = GameLicense.PUBLIC_DOMAIN,
            compatibility = CompatibilityStatus.COMPATIBLE
        )
        val merged = GameCatalog.mergeAll(listOf(unknown, known))[0]
        assertEquals(GameLicense.PUBLIC_DOMAIN, merged.license)
        assertEquals(CompatibilityStatus.COMPATIBLE, merged.compatibility)
    }
}
