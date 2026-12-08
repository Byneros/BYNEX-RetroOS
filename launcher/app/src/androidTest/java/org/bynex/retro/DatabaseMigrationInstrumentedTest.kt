package org.bynex.retro

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * GC-4 en el dispositivo: la base de datos SQLite real y la migración de los
 * cuatro archivos de preferencias de 0.2.x.
 *
 * No usa Robolectric ni una base en memoria: abre `bynex.db` en el directorio de
 * la app, escribe las preferencias como las dejaba 0.2.6 y comprueba que los
 * ajustes, favoritos, historial, cola de descargas y metadatos de juegos
 * instalados aparecen una sola vez en la base de datos.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationInstrumentedTest {

    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    private val request = DownloadRequest(
        id = "migrado-1",
        gameId = "catalog:nes:spacegulls",
        title = "Spacegulls",
        url = "https://example.invalid/spacegulls.nes",
        sha256 = "c".repeat(64),
        fileName = "spacegulls.nes",
        license = GameLicense.HOMEBREW,
        system = RetroSystem.NES,
        providerId = "bynex-catalog"
    )

    private fun legacyPrefs() = listOf(
        LegacyPreferences.SETTINGS,
        LegacyPreferences.INSTALLED,
        LegacyPreferences.DOWNLOADS,
        LegacyPreferences.LIBRARY
    )

    private fun clearLegacyPrefs() {
        for (name in legacyPrefs()) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Before
    fun startClean() {
        // Deja solo lo que una instalación 0.2.6 tendría en preferencias.
        BynexDatabase.reset(context)
        clearLegacyPrefs()
    }

    @After
    fun cleanUp() {
        BynexDatabase.reset(context)
        clearLegacyPrefs()
    }

    private fun writeLegacyData() {
        context.getSharedPreferences(LegacyPreferences.SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putString("rom_root", "/storage/emulated/0/roms")
            .putInt("scan_depth", 2)
            .putBoolean("immersive", false)
            .putBoolean("favorites_only", true)
            .putString("sort_order", SortOrder.RECENT.name)
            .putString("core_NES", "fceumm_libretro_android.so")
            .putString(CoreOverrideKeys.key("/storage/emulated/0/roms/nes/game.nes"), "mesen_libretro_android.so")
            .putLong("library_revision", 4L)
            .commit()

        context.getSharedPreferences(LegacyPreferences.INSTALLED, Context.MODE_PRIVATE)
            .edit()
            .putString(
                LegacyPreferences.INSTALLED_GAMES,
                InstalledGameCodec.encode(
                    listOf(
                        InstalledGame(
                            path = "/storage/emulated/0/roms/nes/spacegulls.nes",
                            title = "Spacegulls",
                            systemFolder = "nes",
                            license = GameLicense.HOMEBREW,
                            providerId = "bynex-catalog",
                            sourceUrl = request.url,
                            sha256 = request.sha256,
                            installedAt = 1_700_000_000_000
                        )
                    )
                )
            )
            .commit()

        context.getSharedPreferences(LegacyPreferences.DOWNLOADS, Context.MODE_PRIVATE)
            .edit()
            .putString(
                LegacyPreferences.DOWNLOAD_QUEUE,
                DownloadCodec.encode(
                    listOf(
                        DownloadEntry(
                            request = request,
                            status = DownloadStatus.PAUSED,
                            bytesDownloaded = 65536,
                            totalBytes = 131072,
                            updatedAt = 99
                        )
                    )
                )
            )
            .commit()

        context.getSharedPreferences(LegacyPreferences.LIBRARY, Context.MODE_PRIVATE)
            .edit()
            .putString("favorites", "/roms/nes/favorito.nes")
            .putString("history", "/roms/nes/jugado.nes|1700000000000")
            .commit()
    }

    @Test
    fun losAjustesDe0xLleganALaBaseDeDatos() {
        writeLegacyData()

        // Cualquier lectura abre la base de datos y dispara la migración.
        val db = BynexDatabase.get(context)

        assertEquals("/storage/emulated/0/roms", Settings.romRoot(context))
        assertEquals(2, Settings.scanDepth(context))
        assertFalse(Settings.immersive(context))
        assertTrue(Settings.favoritesOnly(context))
        assertEquals(SortOrder.RECENT, Settings.sortOrder(context))
        assertEquals("fceumm_libretro_android.so", Settings.coreFor(context, RetroSystem.NES))
        assertEquals(
            "mesen_libretro_android.so",
            Settings.coreOverride(context, "/storage/emulated/0/roms/nes/game.nes")
        )
        assertEquals(4L, Settings.libraryRevision(context))
        assertEquals(SettingType.INT, db.setting("scan_depth")?.type)
        assertEquals(SettingType.BOOLEAN, db.setting("immersive")?.type)
        // La raíz efectiva y la firma de escaneo se calculan sobre la BD.
        assertTrue(Settings.scanSignature(context).startsWith("/storage/emulated/0/roms|2|4"))
    }

    @Test
    fun losJuegosInstaladosSeMigranAUnaFilaPorJuego() {
        writeLegacyData()

        val store = InstalledGamesStore(context)
        val game = store.get("/storage/emulated/0/roms/nes/spacegulls.nes")

        assertEquals("Spacegulls", game?.title)
        assertEquals("nes", game?.systemFolder)
        assertEquals(GameLicense.HOMEBREW, game?.license)
        assertEquals(request.sha256, game?.sha256)
        assertEquals(1_700_000_000_000, game?.installedAt)
        assertEquals(1, store.all().size)
    }

    @Test
    fun laColaYLosFavoritosSobrevivenALaMigracion() {
        writeLegacyData()

        val queue = DownloadStore(context).load()
        val entry = queue.get("migrado-1")
        assertEquals(DownloadStatus.PAUSED, entry?.status)
        assertEquals(65536, entry?.bytesDownloaded)
        assertEquals(RetroSystem.NES, entry?.request?.system)

        val library = LibraryStore(context)
        assertTrue(library.isFavorite("/roms/nes/favorito.nes"))
        assertEquals(listOf("/roms/nes/jugado.nes"), library.recentPaths())
    }

    @Test
    fun escribirEnLaBaseDeDatosNoVuelveAActivarLaMigracion() {
        writeLegacyData()
        assertEquals("/storage/emulated/0/roms", Settings.romRoot(context))

        // El usuario cambia la raíz y la cola; las preferencias antiguas siguen
        // en disco con el valor anterior.
        Settings.setRomRoot(context, "/storage/emulated/0/ROMs/nueva")
        val store = DownloadStore(context)
        // `remove` solo acepta estados terminales: primero se cancela.
        val queue = store.load().also {
            it.cancel("migrado-1")
            it.remove("migrado-1")
        }
        store.save(queue)
        InstalledGamesStore(context).forget("/storage/emulated/0/roms/nes/spacegulls.nes")

        // Cerrar y reabrir equivale a reiniciar la app.
        BynexDatabase.closeInstance()
        BynexDatabase.get(context)

        assertEquals(
            "una migración repetida pisaría datos del usuario",
            "/storage/emulated/0/ROMs/nueva",
            Settings.romRoot(context)
        )
        assertNull(DownloadStore(context).load().get("migrado-1"))
        assertTrue(InstalledGamesStore(context).all().isEmpty())
    }

    @Test
    fun unaBaseNuevaSinPreferenciasQuedaVaciaYNoRompeNada() {
        BynexDatabase.reset(context)

        val db = BynexDatabase.get(context)

        assertTrue(db.settings().containsKey("db.migrated_prefs"))
        assertEquals("", Settings.romRoot(context))
        assertEquals(0, Settings.scanDepth(context))
        assertTrue(Settings.immersive(context))
        assertTrue(InstalledGamesStore(context).all().isEmpty())
        assertTrue(DownloadStore(context).load().all().isEmpty())
        assertTrue(LibraryStore(context).favorites().isEmpty())
    }
}
