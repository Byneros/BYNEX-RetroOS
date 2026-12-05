package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El registro de diagnóstico debe ser técnico, de una sola línea y sin rutas
 * completas ni datos personales.
 */
class LaunchDiagnosticsTest {

    private val timestamp = 1_700_000_000_000L

    private fun attempt(
        stage: LaunchStage = LaunchStage.INTENT_SENT,
        romName: String = "Spacegulls-1.1.nes",
        note: String = ""
    ) = LaunchAttempt(
        emulatorId = "retroarch",
        packageName = "com.retroarch",
        system = "NES",
        romName = romName,
        coreFile = "fceumm_libretro_android.so",
        coreDirSource = "DEFAULT_APP_DIR",
        coreAvailability = "UNVERIFIED",
        stage = stage,
        note = note
    )

    @Test
    fun `cada estado se escribe con su nombre propio`() {
        for (stage in LaunchStage.entries) {
            val line = LaunchDiagnostics.line(attempt(stage = stage), timestamp)
            assertTrue("falta $stage en: $line", line.contains("stage=${stage.name}"))
        }
    }

    @Test
    fun `nunca registra rutas completas`() {
        val line = LaunchDiagnostics.line(
            attempt(romName = "/storage/emulated/0/BYNEX/ROMs/nes/Spacegulls-1.1.nes"),
            timestamp
        )
        assertTrue(line.contains("rom=Spacegulls-1.1.nes"))
        assertFalse(line.contains("/storage/"))
        assertFalse(line.contains("emulated"))
    }

    @Test
    fun `una nota no puede romper el formato clave valor`() {
        val line = LaunchDiagnostics.line(
            attempt(note = "linea1\nlinea2=valor"),
            timestamp
        )
        assertEquals(1, line.lines().size)
        assertFalse(line.contains("\n"))
        // El '=' de la nota se neutraliza: queda un único par clave=valor por campo.
        assertTrue(line.endsWith("note=linea1 linea2-valor"))
    }

    @Test
    fun `un intento sin confirmar no se registra como ejecucion`() {
        val line = LaunchDiagnostics.line(attempt(stage = LaunchStage.RUN_UNCONFIRMED), timestamp)
        assertTrue(line.contains("stage=RUN_UNCONFIRMED"))
        assertFalse(line.contains("RUN_CONFIRMED"))
    }
}
