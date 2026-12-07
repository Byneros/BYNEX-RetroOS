package org.bynex.retro

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Comprueba en el dispositivo que BYNEX descubre la concesión SAF de RetroArch
 * y envía la ROM con `saf://`, que es la única forma en que RetroArch 1.22.2
 * puede abrirla (ver [RetroArchSaf]). Requiere RetroArch instalado y al menos
 * un juego abierto una vez desde su propio navegador.
 */
@RunWith(AndroidJUnit4::class)
class SafLaunchInstrumentedTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val spacegulls = File("/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes")

    @Test
    fun descubreLaRaizSafConcedida() {
        val roots = RetroArchSaf.roots()
        assumeTrue("RetroArch no tiene raíces SAF registradas", roots.isNotEmpty())
        val root = RetroArchSaf.bestRoot(roots, spacegulls)
        assertNotNull("ninguna raíz SAF cubre $spacegulls", root)
        val path = RetroArchSaf.toSafRomPath(root!!, spacegulls)
        assertNotNull(path)
        assertTrue(path!!.startsWith("saf://"))
    }

    @Test
    fun lanzaSpacegullsConRutaSaf() {
        assumeTrue("falta $spacegulls", spacegulls.isFile)
        val pkg = RetroArchContract.PACKAGES.firstOrNull {
            runCatching { context.packageManager.getPackageInfo(it, 0) }.isSuccess
        }
        assumeTrue("RetroArch no está instalado", pkg != null)
        assumeTrue("sin raíz SAF no se puede validar", RetroArchSaf.roots().isNotEmpty())

        val rom = Rom(spacegulls, RetroSystem.NES)
        val report = EmulatorLauncher.launch(context, rom, Settings.coreFor(context, rom))

        assertNotNull(report)
        assertTrue("el Intent no se entregó", report!!.intentSent)
        assertTrue("la ROM se envió como ruta de archivo, no como SAF", report.romSaf)
    }
}
