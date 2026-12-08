package org.bynex.retro

import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubProviderTest {

    private val sha = "a".repeat(64)

    private class FakeTransport(private val handler: (String) -> String) : CatalogTransport {
        val requested = mutableListOf<String>()
        override fun get(url: String): String {
            requested += url
            return handler(url)
        }
    }

    private fun repoJson(
        owner: String = "morphcat",
        name: String = "spacegulls",
        license: String = "MIT",
        description: String = "Homebrew NES game",
        topics: String = "\"platformer\""
    ) = """
        {
          "full_name": "$owner/$name",
          "html_url": "https://github.com/$owner/$name",
          "description": "$description",
          "license": { "spdx_id": "$license" },
          "topics": [$topics]
        }
    """.trimIndent()

    private fun asset(name: String, digest: String? = "sha256:$sha", url: String = "https://example.invalid/$name") = """
        {
          "name": "$name",
          "browser_download_url": "$url",
          "size": 65552,
          ${if (digest == null) "" else "\"digest\": \"$digest\","}
          "content_type": "application/octet-stream"
        }
    """.trimIndent()

    private fun releasesJson(
        tag: String = "v1.1",
        draft: Boolean = false,
        prerelease: Boolean = false,
        vararg assets: String
    ) = """
        [
          {
            "tag_name": "$tag",
            "name": "Release $tag",
            "html_url": "https://github.com/morphcat/spacegulls/releases/tag/$tag",
            "published_at": "2021-08-14T10:00:00Z",
            "draft": $draft,
            "prerelease": $prerelease,
            "assets": [${assets.joinToString(",")}]
          }
        ]
    """.trimIndent()

    private fun happyTransport() = FakeTransport { url ->
        when {
            url.endsWith("/repos/morphcat/spacegulls") -> repoJson()
            url.contains("/releases") -> releasesJson(assets = arrayOf(asset("Spacegulls_1.1.nes")))
            else -> throw HttpStatusException(404, "HTTP 404 en $url")
        }
    }

    @Test
    fun `el repositorio se acepta como slug o como URL de github`() {
        assertEquals("morphcat/spacegulls", GitHubRepoSpec.parse("morphcat/spacegulls")?.slug)
        assertEquals(
            "morphcat/spacegulls",
            GitHubRepoSpec.parse("https://github.com/morphcat/spacegulls/")?.slug
        )
        assertNull(GitHubRepoSpec.parse("morphcat"))
        assertNull(GitHubRepoSpec.parse("a/b/c"))
        assertNull(GitHubRepoSpec.parse("morph cat/spacegulls"))
        assertNull(GitHubRepoSpec.parse("-malo/spacegulls"))
    }

    @Test
    fun `providers json acepta cadenas y objetos y descarta entradas invalidas`() {
        val parsed = GitHubProviderConfig.parse(
            """
            {
              "github": [
                "morphcat/spacegulls",
                { "repo": "https://github.com/owner/snes-game", "system": "snes" },
                { "repo": "owner/desconocido", "system": "atari" },
                { "repo": "morphcat/spacegulls" },
                { "repo": "no valido" },
                42
              ]
            }
            """
        )

        assertEquals(2, parsed.specs.size)
        assertEquals(RetroSystem.SNES, parsed.specs[1].system)
        assertEquals(4, parsed.errors.size)
        assertTrue(parsed.errors[0].contains("sistema desconocido"))
        assertTrue(parsed.errors[1].contains("repetido"))
        assertTrue(parsed.errors[2].contains("repositorio inválido"))
        assertTrue(parsed.errors[3].contains("no es cadena ni objeto"))
    }

    @Test
    fun `la plantilla providers example es valida`() {
        val file = java.io.File("src/main/assets/providers.example.json")
        assertTrue("falta ${file.absolutePath}", file.isFile)

        val parsed = GitHubProviderConfig.parse(file.readText())

        assertTrue(parsed.errors.toString(), parsed.errors.isEmpty())
        assertEquals(2, parsed.specs.size)
    }

    @Test
    fun `el resumen del validador explica que falta el archivo`() {
        val summary = GitHubProviderConfig.summarize(null)
        val text = summary.text()

        assertFalse(summary.isValid)
        assertTrue(text.contains("No hay assets/providers.json"))
        assertTrue(text.contains("no consulta Internet"))
        assertTrue(text.contains("providers.example.json"))
    }

    @Test
    fun `el resumen del validador lista repositorios y sistemas`() {
        val summary = GitHubProviderConfig.summarize(
            """
            {
              "github": [
                "afska/piugba",
                { "repo": "owner/snes-game", "system": "snes" }
              ]
            }
            """
        )
        val text = summary.text()

        assertTrue(summary.isValid)
        assertTrue(text.contains("Repositorios de GitHub declarados: 2"))
        assertTrue(text.contains("• afska/piugba — sistema según la extensión"))
        assertTrue(text.contains("• owner/snes-game — sistema SNES"))
        assertTrue(text.contains("providers.json es válido."))
    }

    @Test
    fun `el resumen del validador muestra los errores`() {
        val summary = GitHubProviderConfig.summarize(
            """
            {
              "github": [
                { "repo": "owner/repo", "system": "atari" },
                "owner/repo"
              ]
            }
            """
        )
        val text = summary.text()

        assertFalse(summary.isValid)
        assertTrue(text.contains("Errores en providers.json: 2"))
        assertTrue(text.contains("sistema desconocido 'atari'"))
        assertTrue(text.contains("repositorio repetido 'owner/repo'"))
    }

    @Test
    fun `providers json sin la clave github no declara error ni repos`() {
        val parsed = GitHubProviderConfig.parse("""{ "otro": [] }""")
        assertTrue(parsed.specs.isEmpty())
        assertTrue(parsed.errors.isEmpty())
        assertEquals(1, GitHubProviderConfig.parse("[]").errors.size)
    }

    @Test
    fun `la ficha del repositorio solo se construye con full_name`() {
        val repo = GitHubApi.parseRepo(repoJson())!!
        assertEquals("morphcat/spacegulls", repo.fullName)
        assertEquals("MIT", repo.spdx)
        assertEquals(listOf("platformer"), repo.topics)

        assertNull(GitHubApi.parseRepo("""{ "description": "sin nombre" }"""))
        assertNull(GitHubApi.parseRepo("no es json"))
        assertEquals("", GitHubApi.parseRepo("""{ "full_name": "a/b" }""")!!.spdx)
    }

    @Test
    fun `las versiones se leen con su digest y se descarta la que no tiene tag`() {
        val releases = GitHubApi.parseReleases(
            """
            [
              {
                "tag_name": "v2.0",
                "name": "Dos",
                "html_url": "https://example.invalid/r",
                "published_at": "2024-02-29T00:00:00Z",
                "draft": false,
                "prerelease": false,
                "assets": [ ${asset("Game.nes")} ]
              },
              { "name": "sin tag" }
            ]
            """
        )!!

        assertEquals(1, releases.size)
        assertEquals("v2.0", releases[0].tag)
        assertEquals(2024, releases[0].year)
        assertEquals(65552L, releases[0].assets[0].size)
        assertEquals(sha, releases[0].assets[0].sha256)
        assertEquals("", GitHubApi.parseReleases("""{ "no": "array" }""")?.firstOrNull()?.tag ?: "")

        val withoutDigest = GitHubApi.parseReleases(releasesJson(assets = arrayOf(asset("Game.nes", digest = null))))!!
        assertEquals("", withoutDigest[0].assets[0].sha256)
        assertEquals(null, GitHubApi.parseReleases("null"))
    }

    @Test
    fun `se prefiere la ultima version estable sobre la preliminar`() {
        val stable = GitHubApi.parseReleases(releasesJson(tag = "v1.0"))!!
        val prerelease = GitHubApi.parseReleases(releasesJson(tag = "v2.0", prerelease = true))!!
        val draft = GitHubApi.parseReleases(releasesJson(tag = "v3.0", draft = true))!!

        val latest = GitHubApi.latestRelease(stable + prerelease + draft)!!
        assertEquals("v1.0", latest.tag)
        assertEquals("v2.0", GitHubApi.latestRelease(prerelease + draft)!!.tag)
        assertNull(GitHubApi.latestRelease(draft))
        assertNull(GitHubApi.latestRelease(emptyList()))
    }

    @Test
    fun `solo las licencias que autorizan distribuir producen juegos`() {
        assertEquals(GameLicense.PUBLIC_DOMAIN, GitHubApi.licenseOf("CC0-1.0"))
        assertEquals(GameLicense.OPEN_SOURCE, GitHubApi.licenseOf("MIT"))
        assertNull(GitHubApi.licenseOf("proprietary"))
        assertNull(GitHubApi.licenseOf("NOASSERTION"))
        assertNull(GitHubApi.licenseOf(null))
    }

    @Test
    fun `los assets se publican segun extension, https y digest`() {
        val repo = GitHubApi.parseRepo(repoJson())!!
        val release = GitHubApi.latestRelease(
            GitHubApi.parseReleases(
                releasesJson(
                    assets = arrayOf(
                        asset("Spacegulls_1.1.nes"),
                        asset("Manual.pdf"),
                        asset("Sin_digest.nes", digest = null),
                        asset("Inseguro.nes", url = "http://example.invalid/Inseguro.nes")
                    )
                )
            )!!
        )

        val games = GitHubApi.entries(repo, release, GitHubRepoSpec("morphcat", "spacegulls"), "github-homebrew")

        assertEquals(2, games.size)
        val game = games.first { it.name == "Spacegulls 1.1" }
        assertEquals(RetroSystem.NES, game.system)
        assertEquals("1.1", game.version)
        assertEquals(GameLicense.OPEN_SOURCE, game.license)
        assertEquals("morphcat", game.developer)
        assertEquals(2021, game.year)
        assertEquals(sha, game.sha256)
        assertTrue(game.downloadUrl.startsWith("https://"))
        assertTrue(game.downloadAuthorized)
        assertEquals("gh:morphcat/spacegulls/v1.1/Spacegulls_1.1.nes", game.id)

        val referenceOnly = games.first { it.name == "Sin digest" }
        assertEquals("", referenceOnly.downloadUrl)
        assertFalse(referenceOnly.downloadAuthorized)
    }

    @Test
    fun `una extension ambigua sin sistema declarado no se adivina`() {
        val repo = GitHubApi.parseRepo(repoJson(license = "CC0-1.0"))!!
        val release = GitHubApi.latestRelease(
            GitHubApi.parseReleases(releasesJson(assets = arrayOf(asset("Disco.chd"))))!!
        )

        assertTrue(GitHubApi.entries(repo, release, GitHubRepoSpec("morphcat", "spacegulls"), "p").isEmpty())
        assertEquals(
            RetroSystem.PSX,
            GitHubApi.resolveSystem("chd", RetroSystem.PSX)
        )
        assertNull(GitHubApi.resolveSystem("chd", RetroSystem.NES))
        assertNull(GitHubApi.resolveSystem("chd", null))
    }

    @Test
    fun `sin licencia o sin version no se publica nada`() {
        val repo = GitHubApi.parseRepo(repoJson(license = "proprietary"))!!
        val release = GitHubApi.latestRelease(
            GitHubApi.parseReleases(releasesJson(assets = arrayOf(asset("Game.nes"))))!!
        )

        assertTrue(GitHubApi.entries(repo, release, GitHubRepoSpec("a", "b"), "p").isEmpty())
        assertTrue(
            GitHubApi.entries(
                GitHubApi.parseRepo(repoJson())!!,
                null,
                GitHubRepoSpec("a", "b"),
                "p"
            ).isEmpty()
        )
    }

    @Test
    fun `el proveedor busca en la ficha y en las versiones y filtra la consulta`() {
        val transport = happyTransport()
        val provider = GitHubCatalogProvider(transport, listOf(GitHubRepoSpec("morphcat", "spacegulls")))

        val result = provider.search(GameQuery(text = "spacegulls"))

        assertNull(result.error)
        assertTrue(result.failures.isEmpty())
        assertEquals(1, result.games.size)
        assertEquals(GitHubCatalogProvider.PROVIDER_ID, result.games[0].providerId)
        assertEquals(2, transport.requested.size)
        assertTrue(transport.requested[0].endsWith("/repos/morphcat/spacegulls"))
        assertTrue(transport.requested[1].endsWith("/releases?per_page=20"))

        assertTrue(provider.search(GameQuery(text = "otro")).games.isEmpty())
    }

    @Test
    fun `un repositorio caido no oculta los juegos de otro`() {
        val transport = FakeTransport { url ->
            when {
                url.contains("/bad/missing") -> throw HttpStatusException(404, "HTTP 404")
                url.contains("/releases") -> releasesJson(assets = arrayOf(asset("Spacegulls.nes")))
                else -> repoJson()
            }
        }
        val provider = GitHubCatalogProvider(
            transport,
            listOf(GitHubRepoSpec("bad", "missing"), GitHubRepoSpec("morphcat", "spacegulls"))
        )

        val result = provider.search()

        assertNull(result.error)
        assertEquals(1, result.games.size)
        assertEquals(1, result.failures.size)
        assertEquals(ProviderErrorCode.INVALID_RESPONSE, result.failures[0].code)
        assertTrue(result.failures[0].message.contains("bad/missing"))
    }

    @Test
    fun `una licencia que no autoriza se informa sin publicar el repositorio`() {
        val transport = FakeTransport { url ->
            if (url.contains("/releases")) {
                releasesJson(assets = arrayOf(asset("Game.nes")))
            } else {
                repoJson(license = "GPL-3.0-only")
            }
        }
        val provider = GitHubCatalogProvider(transport, listOf(GitHubRepoSpec("morphcat", "spacegulls")))

        val result = provider.search()

        assertEquals(ProviderErrorCode.UNAUTHORIZED, result.error?.code)
        assertTrue(result.games.isEmpty())
        assertTrue(result.failures.isEmpty())
        assertTrue(result.error!!.message.contains("GPL-3.0-only"))
        assertEquals(1, transport.requested.size)
    }

    @Test
    fun `sin presupuesto se corta la consulta y se informa`() {
        val transport = happyTransport()
        val counter = AtomicLong(1_000_000)
        val budget = RequestBudget(2, 3600, counter::get)
        val provider = GitHubCatalogProvider(
            transport,
            listOf(GitHubRepoSpec("morphcat", "spacegulls"), GitHubRepoSpec("morphcat", "spacegulls2")),
            budget = budget
        )

        val result = provider.search()

        assertEquals(1, result.games.size)
        assertEquals(ProviderErrorCode.RATE_LIMITED, result.failures.single().code)
        assertEquals(2, transport.requested.size)
    }

    @Test
    fun `un fallo de red se clasifica como red`() {
        val transport = FakeTransport { throw IOException("sin conexión") }
        val provider = GitHubCatalogProvider(transport, listOf(GitHubRepoSpec("morphcat", "spacegulls")))

        val result = provider.search()

        assertEquals(ProviderErrorCode.NETWORK, result.error?.code)
        assertTrue(result.failures.isEmpty())
        assertTrue(result.error!!.message.contains("sin conexión"))
    }

    @Test
    fun `los detalles devuelven solo el juego pedido`() {
        val provider = GitHubCatalogProvider(
            happyTransport(),
            listOf(GitHubRepoSpec("morphcat", "spacegulls"))
        )
        val id = provider.search().games.single().id

        val found = provider.details(id)
        assertEquals(id, found.games.single().id)

        val missing = provider.details("gh:no/existe")
        assertEquals(ProviderErrorCode.INVALID_RESPONSE, missing.error?.code)
    }

    @Test
    fun `el presupuesto se reinicia al cumplir la ventana`() {
        val now = AtomicLong(1_000_000)
        val budget = RequestBudget(2, 10, now::get)

        assertTrue(budget.tryAcquire())
        assertTrue(budget.tryAcquire())
        assertFalse(budget.tryAcquire())
        assertEquals(0, budget.remaining())

        now.addAndGet(10_000)
        assertEquals(2, budget.remaining())
        assertTrue(budget.tryAcquire())
        assertEquals(1, budget.remaining())
    }

    @Test
    fun `el transporte rechaza lo que no sea https`() {
        var failed = false
        try {
            HttpCatalogTransport().get("http://example.invalid/catalogo.json")
        } catch (e: IOException) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun `la ficha del proveedor declara red y limite`() {
        val info = GitHubCatalogProvider.defaultInfo(2)

        assertEquals(GitHubCatalogProvider.PROVIDER_ID, info.id)
        assertEquals(ProviderStatus.AVAILABLE, info.status)
        assertTrue(info.requiresNetwork)
        assertNotNull(info.rateLimit)
        assertEquals(60, info.rateLimit!!.maxRequests)
        assertEquals(ProviderStatus.UNVERIFIED, GitHubCatalogProvider.defaultInfo(0).status)
    }
}
