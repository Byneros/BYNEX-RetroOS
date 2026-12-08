package org.bynex.retro

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Comprueba en el dispositivo la lógica que evita lanzar a ciegas cuando
 * RetroArch guarda los núcleos en su almacenamiento privado (caso real que
 * produjo la pantalla negra documentada en
 * `diagnostics/sprint1-acceptance-2026-11-25.md`).
 *
 * No abre ningún juego ni actividad: prueba únicamente la resolución previa y
 * la marca de aviso, que es lo que MIUI no deja verificar con toques.
 */
@RunWith(AndroidJUnit4::class)
class CoreWarningInstrumentedTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val coreName = "fceumm_libretro_android.so"

    private val otherCore = "snes9x_libretro_android.so"

    private fun retroArchInstalled(): Boolean =
        runCatching { context.packageManager.getPackageInfo("com.retroarch", 0) }.isSuccess

    @Test
    fun unNucleoNoVerificableSeDetectaAntesDeLanzar() {
        assumeTrue("RetroArch no está instalado en el dispositivo", retroArchInstalled())

        val core = EmulatorLauncher.unverifiedCore(context, coreName)
        assumeTrue("la carpeta de núcleos es legible; no aplica UNVERIFIED", core != null)

        assertNotNull("el preflight debe devolver el núcleo sin verificar", core)
        assertEquals(coreName, core!!.fileName)
        assertTrue("la ruta debe ser absoluta", core.coreDir.startsWith("/"))
    }

    @Test
    fun elAvisoSeRecuerdaPorNucleoYSePuedeOlvidar() {
        // La preferencia persiste entre ejecuciones: sin borrar la del otro
        // núcleo, la comprobación de aislamiento hereda estado de una sesión
        // anterior y falla sin que haya defecto.
        Settings.clearCoreWarning(context, coreName)
        Settings.clearCoreWarning(context, otherCore)
        assertTrue(
            "el aviso no debe estar marcado tras borrarlo",
            !Settings.isCoreWarningAcknowledged(context, coreName)
        )

        Settings.acknowledgeCoreWarning(context, coreName)
        assertTrue(
            "el aviso debe recordarse para no interrumpir en cada juego",
            Settings.isCoreWarningAcknowledged(context, coreName)
        )
        assertTrue(
            "la marca es por núcleo: no debe afectar a otro",
            !Settings.isCoreWarningAcknowledged(context, otherCore)
        )

        Settings.clearCoreWarning(context, coreName)
        assertTrue(
            "borrar la marca debe permitir volver a avisar",
            !Settings.isCoreWarningAcknowledged(context, coreName)
        )
    }
}
