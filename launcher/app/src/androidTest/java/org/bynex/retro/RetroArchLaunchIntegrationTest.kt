package org.bynex.retro

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Prueba de integración del contrato contra el RetroArch realmente instalado en
 * el dispositivo. No lanza el juego: construye el Intent y comprueba que
 * resuelve al componente oficial y que las rutas son absolutas. Si RetroArch no
 * está instalado, la prueba se omite (no se simula un resultado).
 *
 * Ejecutar en el Redmi 10 `selene` con:
 *   ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class RetroArchLaunchIntegrationTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun installedPackage(): String? =
        RetroArchContract.PACKAGES.firstOrNull { pkg ->
            runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
        }

    @Test
    fun intentCumpleElContratoDeRetroArch() {
        val pkg = installedPackage()
        assumeNotNull(pkg)
        assumeTrue("RetroArch no está instalado en este dispositivo", pkg != null)

        val rom = File(context.cacheDir, "contract-test.nes").apply { writeText("NES") }
        val core = RetroArchCores.resolve(context, pkg!!, RetroSystem.NES.core, "")
        assumeNotNull(core)
        assumeTrue("no se pudo resolver el núcleo NES", core != null)

        val built = RetroArchAdapter.launchIntent(
            context,
            Rom(rom, RetroSystem.NES),
            core!!.path,
            pkg
        )
        val intent = built.intent

        assertEquals(pkg, intent.component?.packageName)
        assertEquals(RetroArchContract.ACTIVITY, intent.component?.className)
        assertEquals(rom.absolutePath, intent.getStringExtra(RetroArchContract.EXTRA_ROM))
        assertEquals(core.path, intent.getStringExtra(RetroArchContract.EXTRA_CORE))

        // El núcleo debe ser una ruta absoluta de archivo .so, nunca un nombre suelto.
        assertTrue(core.path.startsWith("/"))
        assertTrue(core.path.endsWith(RetroArchContract.CORE_SUFFIX))
        assertTrue(core.path.contains("_libretro_android.so"))

        // Y el componente debe existir en el paquete instalado.
        assertNotNull(
            "el Intent no resuelve a ninguna actividad instalada",
            context.packageManager.resolveActivity(intent, 0)
        )
        assertTrue(built.carriesContent)
    }

    @Test
    fun nesUsaFceummPorDefecto() {
        assertEquals("fceumm_libretro_android.so", RetroSystem.NES.core)
    }
}
