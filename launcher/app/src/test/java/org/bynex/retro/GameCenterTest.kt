package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameCenterTest {

    private fun game(
        id: String,
        name: String,
        system: RetroSystem? = RetroSystem.NES,
        license: GameLicense = GameLicense.UNKNOWN,
        downloadUrl: String = "",
        sha256: String = "",
        officialUrl: String = "",
        localPath: String = "",
        installState: InstallState = InstallState.NOT_INSTALLED,
        year: Int? = null,
        developer: String = "",
        sizeBytes: Long? = null,
        providerId: String = "local"
    ) = GameEntry(
        id = id,
        name = name,
        system = system,
        license = license,
        downloadUrl = downloadUrl,
        sha256 = sha256,
        officialUrl = officialUrl,
        localPath = localPath,
        installState = installState,
        year = year,
        developer = developer,
        sizeBytes = sizeBytes,
        providerId = providerId
    )

    private fun report(vararg games: GameEntry, providers: List<ProviderSearch> = emptyList()) =
        CatalogSearchReport(games.toList(), providers)

    private fun provider(
        id: String,
        error: ProviderError? = null,
        failures: List<ProviderError> = emptyList()
    ) = ProviderSearch(
        ProviderInfo(
            id = id,
            name = "Proveedor $id",
            officialUrl = "",
            status = ProviderStatus.AVAILABLE,
            systems = RetroSystem.entries.toSet(),
            license = "prueba"
        ),
        ProviderResult(emptyList(), error, failures)
    )

    @Test
    fun `un archivo local ofrece jugar`() {
        val item = GameCenter.item(
            game("local:nes:a.nes", "A", localPath = "/roms/nes/a.nes")
        )

        assertEquals(GameAction.PLAY, item.action)
        assertNull(item.blocker)
        assertTrue(item.installed)
    }

    @Test
    fun `un juego instalado sin ruta local sigue ofreciendo jugar`() {
        val item = GameCenter.item(
            game("x", "X", installState = InstallState.INSTALLED, localPath = "/roms/nes/x.nes")
        )

        assertEquals(GameAction.PLAY, item.action)
        assertTrue(item.installed)
    }

    @Test
    fun `una descarga libre por https ofrece descargar`() {
        val entry = game(
            "b",
            "B",
            license = GameLicense.HOMEBREW,
            downloadUrl = "https://example.invalid/b.nes",
            sha256 = "a".repeat(64)
        )

        assertEquals(GameAction.DOWNLOAD, GameCenter.actionFor(entry))
        assertNull(GameCenter.blockerFor(entry))
        assertFalse(GameCenter.item(entry).installed)
    }

    @Test
    fun `una descarga por http no se autoriza`() {
        val entry = game(
            "c",
            "C",
            license = GameLicense.HOMEBREW,
            downloadUrl = "http://example.invalid/c.nes"
        )

        assertNull(GameCenter.actionFor(entry))
        assertEquals(GameBlocker.NO_AUTHORIZED_DOWNLOAD, GameCenter.blockerFor(entry))
    }

    @Test
    fun `un comercial con tienda solo enlaza a la tienda`() {
        val entry = game(
            "d",
            "D",
            license = GameLicense.COMMERCIAL,
            officialUrl = "https://shop.invalid/d"
        )

        assertEquals(GameAction.OPEN_STORE, GameCenter.actionFor(entry))
        assertNull(GameCenter.blockerFor(entry))
    }

    @Test
    fun `un comercial sin tienda no ofrece nada`() {
        val entry = game("e", "E", license = GameLicense.COMMERCIAL)

        assertNull(GameCenter.actionFor(entry))
        assertEquals(GameBlocker.NO_OFFICIAL_STORE, GameCenter.blockerFor(entry))
    }

    @Test
    fun `un juego sin licencia ni origen solo se consulta`() {
        val entry = game("f", "F", license = GameLicense.UNKNOWN)

        assertNull(GameCenter.actionFor(entry))
        assertEquals(GameBlocker.NO_SOURCE, GameCenter.blockerFor(entry))
    }

    @Test
    fun `la pagina recorta el catalogo y expone la paginacion`() {
        val games = (1..25).map { game("id$it", "Juego %02d".format(it)) }
        val first = GameCenter.page(report(*games.toTypedArray()), request = PageRequest(1, 20))

        assertEquals(20, first.items.size)
        assertEquals(25, first.total)
        assertEquals(2, first.pages)
        assertFalse(first.hasPrevious)
        assertTrue(first.hasNext)

        val second = GameCenter.page(report(*games.toTypedArray()), request = PageRequest(2, 20))

        assertEquals(5, second.items.size)
        assertEquals(2, second.page)
        assertTrue(second.hasPrevious)
        assertFalse(second.hasNext)
    }

    @Test
    fun `la busqueda se aplica en memoria y marca el filtro`() {
        val games = arrayOf(
            game("a", "Spacegulls", system = RetroSystem.NES),
            game("b", "Chrono Trigger", system = RetroSystem.SNES)
        )
        val page = GameCenter.page(report(*games), GameQuery(text = "chrono"))

        assertEquals(1, page.items.size)
        assertEquals("Chrono Trigger", page.items.first().game.name)
        assertTrue(page.filtered)
    }

    @Test
    fun `el filtro por sistema deja solo ese sistema`() {
        val games = arrayOf(
            game("a", "Uno", system = RetroSystem.NES),
            game("b", "Dos", system = RetroSystem.GB)
        )
        val page = GameCenter.page(report(*games), GameQuery(system = RetroSystem.GB))

        assertEquals(listOf("Dos"), page.items.map { it.game.name })
    }

    @Test
    fun `una consulta sin resultados no marca filtros si no los hay`() {
        val page = GameCenter.page(report())

        assertTrue(page.isEmpty)
        assertFalse(page.filtered)
        assertEquals(0, page.pages)
    }

    @Test
    fun `los favores se reconocen por id y por ruta local`() {
        val byId = GameCenter.item(game("id1", "A"), favorites = setOf("id1"))
        val byPath = GameCenter.item(
            game("id2", "B", localPath = "/roms/nes/b.nes"),
            favorites = setOf("/roms/nes/b.nes")
        )
        val none = GameCenter.item(game("id3", "C"), favorites = setOf("otro"))

        assertTrue(byId.favorite)
        assertTrue(byPath.favorite)
        assertFalse(none.favorite)
    }

    @Test
    fun `los errores de proveedor viajan como avisos`() {
        val page = GameCenter.page(
            report(
                game("a", "A", localPath = "/roms/nes/a.nes"),
                providers = listOf(
                    provider("local"),
                    provider("caido", ProviderError(ProviderErrorCode.NETWORK, "sin red"))
                )
            )
        )

        assertEquals(2, page.providerCount)
        assertEquals(1, page.notices.size)
        assertEquals(ProviderErrorCode.NETWORK, page.notices.first().code)
        assertEquals("Proveedor caido", page.notices.first().providerName)
    }

    @Test
    fun `los fallos por fuente se avisan aunque el proveedor responda`() {
        val page = GameCenter.page(
            report(
                game("a", "A", localPath = "/roms/nes/a.nes"),
                providers = listOf(
                    provider(
                        "github",
                        failures = listOf(
                            ProviderError(ProviderErrorCode.UNAUTHORIZED, "licencia no autoriza"),
                            ProviderError(ProviderErrorCode.NETWORK, "repo caido")
                        )
                    )
                )
            )
        )

        assertEquals(2, page.notices.size)
        assertEquals(ProviderErrorCode.UNAUTHORIZED, page.notices[0].code)
        assertEquals(ProviderErrorCode.NETWORK, page.notices[1].code)
        assertTrue(page.notices.all { it.providerId == "github" })
        assertEquals(1, page.items.size)
    }

    @Test
    fun `el detalle omite los campos que el proveedor no declaro`() {
        val entry = game(
            "a",
            "Spacegulls",
            license = GameLicense.HOMEBREW,
            localPath = "/roms/nes/spacegulls.nes",
            year = 2021,
            developer = "Morphcat",
            sizeBytes = 2L * 1024 * 1024
        )
        val fields = GameCenter.detailFields(entry)

        val keys = fields.map { it.key }
        assertTrue(DetailKey.SYSTEM in keys)
        assertTrue(DetailKey.LICENSE in keys)
        assertTrue(DetailKey.DEVELOPER in keys)
        assertEquals("Morphcat", fields.first { it.key == DetailKey.DEVELOPER }.value)
        assertEquals("2,0 MB", fields.first { it.key == DetailKey.SIZE }.value)
        assertFalse(DetailKey.SOURCE_URL in keys)
        assertFalse(DetailKey.COMPATIBILITY in keys)
    }

    @Test
    fun `el tamano se presenta con coma decimal`() {
        assertEquals("1,5 MB", GameCenter.formatSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("512 B", GameCenter.formatSize(512))
    }

    @Test
    fun `la pagina del game center coincide con la consulta del catalogo`() {
        val games = arrayOf(
            game("a", "Zelda", system = RetroSystem.NES, localPath = "/roms/nes/zelda.nes"),
            game("b", "Metroid", system = RetroSystem.NES, localPath = "/roms/nes/metroid.nes"),
            game("c", "Mario", system = RetroSystem.GB, localPath = "/roms/gb/mario.gb")
        )
        val query = GameQuery(system = RetroSystem.NES, sort = GameSort.NAME)
        val page = GameCenter.page(report(*games), query)

        assertEquals(listOf("Metroid", "Zelda"), page.items.map { it.game.name })
        assertEquals(2, page.total)
    }
}
