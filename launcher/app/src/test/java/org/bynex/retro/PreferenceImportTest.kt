package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GC-4: conversión de las preferencias 0.2.x al contenido de la base de datos.
 * Se prueba en la JVM porque [PreferenceImport] no toca Android; el SQLite real
 * lo cubre `DatabaseMigrationInstrumentedTest` en el dispositivo.
 */
class PreferenceImportTest {

    private val request = DownloadRequest(
        id = "gc3-game",
        gameId = "catalog:nes:spacegulls",
        title = "Spacegulls",
        url = "https://example.invalid/spacegulls.nes",
        sha256 = "a".repeat(64),
        fileName = "spacegulls.nes",
        license = GameLicense.HOMEBREW,
        system = RetroSystem.NES,
        providerId = "bynex-catalog"
    )

    // ------------------------------------------------------------ ajustes

    @Test
    fun cadaTipoDePreferenciaConservaSuTipo() {
        val rows = SettingsCodec.rows(
            mapOf(
                "rom_root" to "/storage/emulated/0/roms",
                "scan_depth" to 2,
                "library_revision" to 7L,
                "immersive" to false,
                "progreso" to 0.5f,
                "ignorado" to setOf("x", "y")
            )
        ).associateBy { it.key }

        assertEquals(SettingType.STRING, rows["rom_root"]?.type)
        assertEquals("/storage/emulated/0/roms", rows["rom_root"]?.value)
        assertEquals(SettingType.INT, rows["scan_depth"]?.type)
        assertEquals(2, rows["scan_depth"]?.int())
        assertEquals(SettingType.LONG, rows["library_revision"]?.type)
        assertEquals(7L, rows["library_revision"]?.long())
        assertEquals(SettingType.BOOLEAN, rows["immersive"]?.type)
        assertFalse(rows["immersive"]?.boolean() ?: true)
        assertEquals(0.5f, rows["progreso"]?.float())
        assertNull("un tipo no admitido no se migra", rows["ignorado"])
    }

    @Test
    fun lasFilasSalenOrdenadasYNullSeDescarta() {
        val keys = SettingsCodec.rows(mapOf("zeta" to "1", "alfa" to "2", "nada" to null))
            .map { it.key }
        assertEquals(listOf("alfa", "zeta"), keys)
    }

    @Test
    fun unBooleanoGuardadoComoTextoSeSigueLeyendo() {
        // La migración de prefs antiguas puede dejar "true" como STRING.
        val row = SettingRow("immersive", "true", SettingType.STRING)
        assertTrue(row.boolean())
        assertFalse(SettingRow("immersive", "false", SettingType.STRING).boolean())
    }

    // ------------------------------------------------------------ plan

    @Test
    fun elPlanImportaLosCuatroArchivosAntiguos() {
        val installed = InstalledGame(
            path = "/storage/emulated/0/roms/nes/spacegulls.nes",
            title = "Spacegulls",
            systemFolder = "nes",
            license = GameLicense.HOMEBREW,
            providerId = "bynex-catalog",
            sourceUrl = request.url,
            sha256 = request.sha256,
            installedAt = 1_700_000_000_000
        )
        val entry = DownloadEntry(
            request = request,
            status = DownloadStatus.PAUSED,
            bytesDownloaded = 1024,
            totalBytes = 8192,
            updatedAt = 42
        )

        val plan = PreferenceImport.plan(
            settings = mapOf("rom_root" to "/roms", "scan_depth" to 1),
            installedRaw = InstalledGameCodec.encode(listOf(installed)),
            queueRaw = DownloadCodec.encode(listOf(entry)),
            favoritesRaw = "favorito.nes",
            historyRaw = "historico.nes|1700000000000"
        )

        assertFalse(plan.empty)
        assertEquals(2, plan.settings.size)
        assertEquals(installed, plan.installed.single())
        assertEquals(entry.request.id, plan.downloads.single().request.id)
        assertEquals(DownloadStatus.PAUSED, plan.downloads.single().status)
        assertEquals(1024, plan.downloads.single().bytesDownloaded)
        assertEquals("favorito.nes", plan.library[LegacyPreferences.FAVORITES])
        assertEquals("historico.nes|1700000000000", plan.library[LegacyPreferences.HISTORY])
    }

    @Test
    fun unaInstalacionVaciaNoInventaDatos() {
        val plan = PreferenceImport.plan(
            settings = emptyMap(),
            installedRaw = null,
            queueRaw = null,
            favoritesRaw = "",
            historyRaw = ""
        )
        assertTrue(plan.empty)
        assertTrue(plan.library.isEmpty())
    }

    @Test
    fun unaColaCorruptaSeDescartaSinRomperLaMigracion() {
        val plan = PreferenceImport.plan(
            settings = mapOf("rom_root" to "/roms"),
            installedRaw = "basura|sin|campos",
            queueRaw = "linea incompleta",
            favoritesRaw = null,
            historyRaw = null
        )
        assertTrue(plan.installed.isEmpty())
        assertTrue(plan.downloads.isEmpty())
        assertEquals(1, plan.settings.size)
    }
}
