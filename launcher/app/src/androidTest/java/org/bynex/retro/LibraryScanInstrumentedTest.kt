package org.bynex.retro

import android.widget.ListView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Prueba instrumentada de la biblioteca en el dispositivo real.
 *
 * Abre [MainActivity] con el filtro NES aplicado y espera a que el escaneo
 * asíncrono pinte la lista. Comprueba que la ROM NES aparece realmente en el
 * `ListView`, no solo que el escáner la encuentre.
 *
 * Si no hay raíz configurada o Spacegulls no está en el teléfono, la prueba se
 * omite con `assumeTrue`: nunca se simula un resultado.
 *
 * Restaura los filtros que encontró antes de terminar, para no alterar la
 * configuración del usuario.
 *
 * Ejecutar en el Redmi 10 `selene` con:
 *   ./gradlew connectedDebugAndroidTest
 */
@RunWith(AndroidJUnit4::class)
class LibraryScanInstrumentedTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun spacegullsApareceEnLaListaConFiltroNes() {
        val rootPath = Settings.effectiveRomRoot(context)
        assumeTrue("no hay carpeta de ROMs configurada", rootPath.isNotBlank())

        val rom = File(rootPath, "nes/Spacegulls-1.1.nes")
        assumeTrue("Spacegulls-1.1.nes no está en ${rom.parent}", rom.isFile)

        val originalSystem = Settings.systemFilter(context)
        val originalFavoritesOnly = Settings.favoritesOnly(context)

        try {
            Settings.setSystemFilter(context, RetroSystem.NES)
            Settings.setFavoritesOnly(context, false)

            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val visible = awaitRomList(scenario, timeoutMs = 20_000)

                assertTrue(
                    "la lista está vacía con el filtro NES aplicado",
                    visible.isNotEmpty()
                )
                assertTrue(
                    "Spacegulls no aparece en la biblioteca: $visible",
                    visible.contains("Spacegulls-1.1.nes")
                )
                assertTrue(
                    "la lista contiene juegos de otros sistemas: $visible",
                    visible.none { it.endsWith(".sfc") || it.endsWith(".chd") }
                )
            }
        } finally {
            Settings.setSystemFilter(context, originalSystem)
            Settings.setFavoritesOnly(context, originalFavoritesOnly)
        }
    }

    @Test
    fun todosLosSistemasMuestranSpacegulls() {
        val rootPath = Settings.effectiveRomRoot(context)
        assumeTrue("no hay carpeta de ROMs configurada", rootPath.isNotBlank())
        assumeTrue(
            "Spacegulls-1.1.nes no está en el dispositivo",
            File(rootPath, "nes/Spacegulls-1.1.nes").isFile
        )

        val originalSystem = Settings.systemFilter(context)
        val originalFavoritesOnly = Settings.favoritesOnly(context)

        try {
            Settings.setSystemFilter(context, null)
            Settings.setFavoritesOnly(context, false)

            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                val visible = awaitRomList(scenario, timeoutMs = 20_000)
                assertTrue(
                    "Spacegulls no aparece con «Todos los sistemas»: $visible",
                    visible.contains("Spacegulls-1.1.nes")
                )
            }
        } finally {
            Settings.setSystemFilter(context, originalSystem)
            Settings.setFavoritesOnly(context, originalFavoritesOnly)
        }
    }

    /**
     * Sondea el adaptador de la lista desde el hilo de instrumentación hasta que
     * el escaneo publica resultados o vence el plazo. Devuelve nombres de
     * archivo, que es lo que el usuario ve en la fila (título + sistema).
     */
    private fun awaitRomList(
        scenario: ActivityScenario<MainActivity>,
        timeoutMs: Long
    ): List<String> {
        val deadline = System.currentTimeMillis() + timeoutMs
        var names: List<String> = emptyList()

        while (System.currentTimeMillis() < deadline) {
            scenario.onActivity { activity ->
                val list = activity.findViewById<ListView>(R.id.rom_list)
                val adapter = list.adapter ?: return@onActivity
                names = (0 until adapter.count).mapNotNull { index ->
                    (adapter.getItem(index) as? Rom)?.file?.name
                }
            }
            if (names.isNotEmpty()) return names
            Thread.sleep(250)
        }
        return names
    }
}
