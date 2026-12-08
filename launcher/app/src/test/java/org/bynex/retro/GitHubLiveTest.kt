package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Verificación manual contra `api.github.com` (GC-5).
 *
 * No se ejecuta en la suite normal ni en CI: sin `BYNEX_LIVE_GITHUB=1` la prueba
 * se omite, para que las pruebas no dependan de la red ni del límite de 60
 * peticiones por hora. Los repositorios elegidos son reales, con licencia que
 * autoriza distribuir:
 *
 * - `ChaoticSPARTAN1/LightGunFrameworkCollection_Public` (MIT): publica
 *   `zapper_demo.nes` y también instaladores `.exe`; el proveedor debe publicar
 *   solo la ROM y con descarga porque el asset trae digest.
 * - `afska/piugba` (MIT): ROMs `.gba` con digest junto a ZIP de parches; solo
 *   las ROMs entran al catálogo.
 * - `pinobatch/240p-test-mini` (GPL-2.0): release antiguo sin `digest`; sus ROMs
 *   deben aparecer como referencia, sin descarga.
 *
 * Ejecutar con:
 *
 *     BYNEX_LIVE_GITHUB=1 ./gradlew testDebugUnitTest \
 *         --tests org.bynex.retro.GitHubLiveTest
 */
class GitHubLiveTest {

    private val specs = listOf(
        GitHubRepoSpec("ChaoticSPARTAN1", "LightGunFrameworkCollection_Public"),
        GitHubRepoSpec("afska", "piugba"),
        GitHubRepoSpec("pinobatch", "240p-test-mini")
    )

    @Test
    fun `api github real publica solo roms con licencia y digest`() {
        assumeTrue(
            "define BYNEX_LIVE_GITHUB=1 para consultar api.github.com",
            System.getenv("BYNEX_LIVE_GITHUB") == "1"
        )

        val provider = GitHubCatalogProvider(HttpCatalogTransport(), specs)
        val result = provider.search()

        assertNull(result.error)
        assertTrue("fallos: ${result.failures}", result.failures.isEmpty())
        assertTrue("sin juegos", result.games.isNotEmpty())

        val lightgun = result.games.filter { it.providerId == GitHubCatalogProvider.PROVIDER_ID }
        lightgun.sortedBy { it.id }.forEach {
            println(
                "BYNEX_LIVE_GH game=${it.id} name='${it.name}' system=${it.system?.folder} " +
                    "license=${it.license} download=${it.downloadAuthorized} sha256=${it.sha256.take(12)}"
            )
        }
        val zapper = lightgun.single { it.name == "zapper demo" }
        assertEquals(RetroSystem.NES, zapper.system)
        assertEquals("1.0", zapper.version)
        assertEquals(GameLicense.OPEN_SOURCE, zapper.license)
        assertEquals("495c84ea68748598f95f76225b80914560ce5c45de5c54bbfa2298c958bf5a53", zapper.sha256)
        assertTrue(zapper.downloadAuthorized)
        assertTrue(zapper.officialUrl.startsWith("https://github.com/"))

        val gba = lightgun.filter { it.system == RetroSystem.GBA }
        val piugba = gba.filter { it.name.startsWith("piugba") }
        assertTrue(piugba.any { it.name.startsWith("piugba.full.prod") && it.downloadAuthorized })
        assertTrue(piugba.all { it.downloadUrl.startsWith("https://") })

        // El release antiguo no declara digest: se publica, pero sin descarga.
        val reference = lightgun.filter { it.name.startsWith("240pee") }
        assertTrue(reference.isNotEmpty())
        assertTrue(reference.all { it.downloadUrl.isEmpty() && !it.downloadAuthorized })

        // Ningún instalador ni ZIP puede llegar al catálogo como juego.
        assertFalse(result.games.any { it.name.contains("installer", true) })
        assertFalse(result.games.any { it.format in setOf("exe", "zip", "7z", "txt") })

        println("BYNEX_LIVE_GH provider=${provider.info.name} rate=${provider.info.rateLimit?.maxRequests}/${provider.info.rateLimit?.windowSeconds}s")
        result.games.sortedBy { it.id }.forEach {
            println(
                "BYNEX_LIVE_GH game=${it.id} name='${it.name}' system=${it.system?.folder} " +
                    "license=${it.license} download=${it.downloadAuthorized} sha256=${it.sha256.take(12)}…"
            )
        }
    }
}
