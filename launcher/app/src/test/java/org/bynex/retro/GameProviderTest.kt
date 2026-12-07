package org.bynex.retro

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GameProviderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val info = ProviderInfo(
        id = "bynex-json",
        name = "Catálogo BYNEX",
        officialUrl = "https://example.invalid/catalogo.json",
        status = ProviderStatus.AVAILABLE,
        systems = setOf(RetroSystem.NES, RetroSystem.SNES),
        license = "catálogo propio; licencias por juego",
        rateLimit = RateLimit(maxRequests = 60, windowSeconds = 60),
        requiresNetwork = true
    )

    private fun localProvider(): LocalRomProvider {
        val root = tmp.newFolder("BYNEX", "ROMs")
        val nes = File(root, "nes").apply { mkdirs() }
        File(nes, "Spacegulls-1.1.nes").writeText("NES")
        File(nes, "readme.txt").writeText("no es una rom")
        val snes = File(root, "snes").apply { mkdirs() }
        File(snes, "Donkey Kong Country (USA) (Rev 1).sfc").writeText("SNES")
        return LocalRomProvider(root)
    }

    @Test
    fun `el proveedor local describe solo archivos existentes`() {
        val result = localProvider().search()
        assertNull(result.error)
        assertEquals(2, result.games.size)
        val spacegulls = result.games.first { it.name.startsWith("Spacegulls") }
        assertEquals(RetroSystem.NES, spacegulls.system)
        assertEquals(GameLicense.UNKNOWN, spacegulls.license)
        assertEquals(InstallState.INSTALLED, spacegulls.installState)
        assertEquals(CompatibilityStatus.UNTESTED, spacegulls.compatibility)
        assertTrue(spacegulls.downloadUrl.isEmpty())
        assertTrue(!spacegulls.downloadAuthorized)
        assertTrue(spacegulls.id.startsWith("local:nes:"))
    }

    @Test
    fun `el proveedor local no inventa caratulas ni metadatos`() {
        val game = localProvider().search().games.first()
        assertEquals("", game.coverUrl)
        assertEquals("", game.developer)
        assertNull(game.year)
    }

    @Test
    fun `busca en el proveedor local y consulta detalles`() {
        val provider = localProvider()
        assertEquals(1, provider.search(GameQuery(text = "donkey")).games.size)
        val all = provider.search().games
        val details = provider.details(all.first().id)
        assertEquals(1, details.games.size)
        assertEquals(all.first().id, details.games[0].id)
        assertNotNull(provider.details("no-existe").error)
    }

    @Test
    fun `una raiz ilegible no rompe el proveedor`() {
        val root = tmp.newFolder("vacia")
        val provider = LocalRomProvider(root)
        val result = provider.search()
        assertNull(result.error)
        assertTrue(result.games.isEmpty())
    }

    @Test
    fun `una raiz inexistente informa estado, no excepcion`() {
        val provider = LocalRomProvider(File(tmp.root, "no-existe"))
        assertNull(provider.search().error)
    }

    @Test
    fun `el proveedor local declara su ficha`() {
        val local = LocalRomProvider.defaultInfo()
        assertEquals("local", local.id)
        assertEquals(ProviderStatus.AVAILABLE, local.status)
        assertNull(local.rateLimit)
        assertEquals(false, local.requiresNetwork)
    }

    @Test
    fun `busca en el catalogo JSON administrado`() {
        val json = """
            {
              "provider": { "id": "bynex-json", "name": "Catálogo BYNEX" },
              "games": [
                {
                  "id": "spacegulls",
                  "name": "Spacegulls",
                  "system": "nes",
                  "license": "homebrew",
                  "url": "https://example.invalid/spacegulls.zip",
                  "sha256": "${"a".repeat(64)}",
                  "sizeBytes": 65552,
                  "genre": "Platformer",
                  "year": 2021
                },
                {
                  "id": "commercial",
                  "name": "Commercial Game",
                  "system": "snes",
                  "license": "commercial",
                  "storeUrl": "https://shop.invalid/commercial"
                }
              ]
            }
        """.trimIndent()

        val provider = BynexCatalogProvider(json, info)
        val result = provider.search()
        assertNull(result.error)
        assertEquals(2, result.games.size)
        assertTrue(provider.parseErrors.isEmpty())

        val spacegulls = result.games.first { it.id == "spacegulls" }
        assertTrue(spacegulls.downloadAuthorized)
        assertEquals(RetroSystem.NES, spacegulls.system)
        assertEquals(RetroSystem.NES.core, spacegulls.recommendedCore)

        val commercial = result.games.first { it.id == "commercial" }
        assertTrue(commercial.downloadUrl.isEmpty())
        assertTrue(!commercial.downloadAuthorized)
        assertEquals("https://shop.invalid/commercial", commercial.officialUrl)
    }

    @Test
    fun `descarta registros sin datos verificables`() {
        val json = """
            {
              "games": [
                { "name": "sin id", "system": "nes", "license": "homebrew" },
                { "id": "b", "system": "nes", "license": "homebrew" },
                { "id": "c", "name": "C", "system": "consola-rara", "license": "homebrew" },
                { "id": "d", "name": "D", "system": "nes", "license": "inventada" },
                { "id": "e", "name": "E", "system": "nes", "license": "commercial" }
              ]
            }
        """.trimIndent()
        val parsed = BynexCatalog.parse(json, info)
        assertTrue(parsed.games.isEmpty())
        assertEquals(5, parsed.errors.size)
        assertNull(parsed.fatalError)
    }

    @Test
    fun `un catalogo invalido devuelve error fatal, no juegos`() {
        val result = BynexCatalogProvider("{ no es json", info).search()
        assertNotNull(result.error)
        assertEquals(ProviderErrorCode.INVALID_RESPONSE, result.error?.code)
        assertTrue(result.games.isEmpty())
    }

    @Test
    fun `no acepta descargas por http ni hashes invalidos`() {
        val json = """
            {
              "games": [
                {
                  "id": "x", "name": "X", "system": "nes", "license": "homebrew",
                  "url": "http://insecure.invalid/x.nes", "sha256": "abc"
                }
              ]
            }
        """.trimIndent()
        val game = BynexCatalog.parse(json, info).games.single()
        assertTrue(game.downloadUrl.isEmpty())
        assertEquals("", game.sha256)
    }

    @Test
    fun `la busqueda agregada une proveedores y conserva los errores`() {
        val local = localProvider()
        val broken = object : GameProvider {
            override val info = ProviderInfo(
                id = "caido",
                name = "Proveedor caído",
                officialUrl = "https://down.invalid",
                status = ProviderStatus.AVAILABLE,
                systems = setOf(RetroSystem.NES),
                license = "desconocida",
                requiresNetwork = true
            )

            override fun search(query: GameQuery): ProviderResult =
                ProviderResult(error = ProviderError(ProviderErrorCode.NETWORK, "sin conexión"))

            override fun details(gameId: String): ProviderResult = search()
        }

        val report = GameProviderRegistry.searchAll(listOf(local, broken))
        assertEquals(2, report.games.size)
        assertEquals(1, report.errors.size)
        assertEquals(ProviderErrorCode.NETWORK, report.errors.single().code)
        assertEquals(2, report.providers.size)
    }

    @Test
    fun `un proveedor deshabilitado no se consulta`() {
        var called = false
        val disabled = object : GameProvider {
            override val info = ProviderInfo(
                id = "off",
                name = "Apagado",
                officialUrl = "https://off.invalid",
                status = ProviderStatus.DISABLED,
                systems = emptySet(),
                license = "n/a"
            )

            override fun search(query: GameQuery): ProviderResult {
                called = true
                return ProviderResult()
            }

            override fun details(gameId: String): ProviderResult = search()
        }
        val report = GameProviderRegistry.searchAll(listOf(disabled))
        assertTrue(!called)
        assertEquals(ProviderErrorCode.DISABLED, report.errors.single().code)
    }

    @Test
    fun `un proveedor que lanza no tumba la busqueda`() {
        val explosive = object : GameProvider {
            override val info = ProviderInfo(
                id = "boom",
                name = "Explota",
                officialUrl = "",
                status = ProviderStatus.AVAILABLE,
                systems = emptySet(),
                license = "n/a"
            )

            override fun search(query: GameQuery): ProviderResult = error("fallo simulado")

            override fun details(gameId: String): ProviderResult = search()
        }
        val report = GameProviderRegistry.searchAll(listOf(localProvider(), explosive))
        assertEquals(2, report.games.size)
        assertEquals(ProviderErrorCode.INVALID_RESPONSE, report.errors.single().code)
    }

    @Test
    fun `la busqueda agregada deduplica entre proveedores`() {
        val local = localProvider()
        val duplicate = object : GameProvider {
            override val info = ProviderInfo(
                id = "dup",
                name = "Duplicado",
                officialUrl = "https://dup.invalid",
                status = ProviderStatus.AVAILABLE,
                systems = setOf(RetroSystem.NES),
                license = "homebrew"
            )

            override fun search(query: GameQuery): ProviderResult = ProviderResult(
                listOf(
                    GameEntry(
                        id = "dup:spacegulls",
                        name = "Spacegulls (USA)",
                        system = RetroSystem.NES,
                        license = GameLicense.HOMEBREW,
                        downloadUrl = "https://example.invalid/spacegulls.zip"
                    )
                )
            )

            override fun details(gameId: String): ProviderResult = search()
        }
        val report = GameProviderRegistry.searchAll(listOf(local, duplicate))
        assertEquals(2, report.games.size)
        val spacegulls = report.games.first { it.name.startsWith("Spacegulls") }
        assertEquals(GameLicense.HOMEBREW, spacegulls.license)
        assertTrue(spacegulls.downloadAuthorized)
        assertEquals(InstallState.INSTALLED, spacegulls.installState)
    }
}
