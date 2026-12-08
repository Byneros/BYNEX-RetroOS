package org.bynex.retro

import android.app.Activity
import android.graphics.Bitmap
import android.os.SystemClock
import android.widget.EditText
import android.widget.ListView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifica en el dispositivo la búsqueda de la biblioteca con el catálogo GC-0.
 *
 * MIUI bloquea `adb shell input`, así que el test escribe en el campo real y
 * deja una captura en el almacenamiento externo de la app:
 * `/sdcard/Android/data/org.bynex.retro/files/busqueda-catalogo.png`.
 *
 * La actividad se arranca por shell porque un inicio desde la instrumentación
 * se considera segundo plano y queda bloqueado.
 */
@RunWith(AndroidJUnit4::class)
class LibrarySearchInstrumentedTest {

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(200)
        }
        return condition()
    }

    private fun resumedMain(): MainActivity? {
        var found: MainActivity? = null
        instrumentation.runOnMainSync {
            found = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<MainActivity>()
                .firstOrNull()
        }
        return found
    }

    @Test
    fun laBusquedaFiltraYDejaCaptura() {
        instrumentation.uiAutomation
            .executeShellCommand("am start -n org.bynex.retro/.MainActivity")
            .close()

        assumeTrue(
            "MainActivity no llegó a RESUMED",
            waitFor(20_000) { resumedMain() != null }
        )
        val activity: Activity = resumedMain() ?: return
        instrumentation.waitForIdleSync()

        val list = activity.findViewById<ListView>(R.id.rom_list)
        val search = activity.findViewById<EditText>(R.id.search_view)

        fun count(): Int {
            var value = -1
            instrumentation.runOnMainSync { value = list.adapter?.count ?: 0 }
            return value
        }

        assumeTrue(
            "la biblioteca no tiene ROMs en este dispositivo",
            waitFor(15_000) { count() > 0 }
        )

        instrumentation.runOnMainSync { search.setText("zzz-sin-resultados") }
        instrumentation.waitForIdleSync()
        assertTrue(
            "una búsqueda sin coincidencias debe ocultar la lista",
            waitFor(3_000) { count() == 0 }
        )

        instrumentation.runOnMainSync { search.setText("space") }
        instrumentation.waitForIdleSync()
        assertTrue("«space» debe encontrar Spacegulls", waitFor(3_000) { count() == 1 })

        var title = ""
        instrumentation.runOnMainSync {
            title = (list.adapter.getItem(0) as Rom).title
        }
        assertTrue("título inesperado: $title", title.startsWith("Spacegulls"))

        val shot = instrumentation.uiAutomation.takeScreenshot()
        val target = File(activity.getExternalFilesDir(null), "busqueda-catalogo.png")
        target.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("no se escribió la captura", target.length() > 0)

        assertEquals(1, count())
    }
}
