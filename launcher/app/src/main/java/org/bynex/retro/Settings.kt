package org.bynex.retro

import android.content.Context
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Preferencias del launcher. Sin dependencias de AndroidX.
 *
 * La raíz de ROMs es configurable porque RetroArch recibe rutas absolutas; por
 * defecto se intentan rutas habituales de almacenamiento interno y microSD.
 */
object Settings {
    private const val PREFS = "bynex_retro"
    private const val KEY_ROM_ROOT = "rom_root"
    private const val KEY_DEPTH = "scan_depth"
    private const val KEY_IMMERSIVE = "immersive"
    private const val KEY_SORT = "sort_order"
    private const val KEY_LIBRARY_REVISION = "library_revision"
    private const val KEY_SYSTEM_FILTER = "system_filter"
    private const val KEY_FAVORITES_ONLY = "favorites_only"
    private const val KEY_CORE_PREFIX = "core_"
    private const val KEY_CORES_DIR = "retroarch_cores_dir"
    private const val KEY_CORE_ACK_PREFIX = "core_ack_unverified_"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun romRoot(context: Context): String =
        prefs(context).getString(KEY_ROM_ROOT, "")?.trim().orEmpty()

    fun setRomRoot(context: Context, path: String) {
        prefs(context).edit().putString(KEY_ROM_ROOT, path.trim()).apply()
    }

    /**
     * Raíz efectiva: la configurada o, si está vacía, la primera carpeta de
     * ROMs habitual que exista. Devuelve cadena vacía si no hay ninguna.
     */
    fun effectiveRomRoot(context: Context): String {
        val configured = romRoot(context)
        if (configured.isNotBlank()) return configured
        return DEFAULT_ROOTS.map { File(it) }.firstOrNull { it.isDirectory }?.absolutePath.orEmpty()
    }

    val DEFAULT_ROOTS = listOf(
        "/storage/emulated/0/roms",
        "/sdcard/roms",
        "/storage/emulated/0/ROMs"
    )

    /**
     * Firma de los ajustes que afectan al escaneo (raíz + profundidad + versión
     * de la biblioteca). La pantalla principal la compara al volver para decidir
     * si debe volver a escanear sin hacerlo en cada reanudación.
     */
    fun scanSignature(context: Context): String =
        effectiveRomRoot(context) + "|" + scanDepth(context) + "|" + libraryRevision(context)

    /**
     * Cambia cuando GC-3 instala un juego: la pantalla principal vuelve a
     * escanear sin que el usuario tenga que pulsar «Actualizar».
     */
    fun libraryRevision(context: Context): Long =
        prefs(context).getLong(KEY_LIBRARY_REVISION, 0L)

    fun bumpLibraryRevision(context: Context) {
        prefs(context).edit()
            .putLong(KEY_LIBRARY_REVISION, libraryRevision(context) + 1)
            .apply()
    }

    /** 0 = solo carpeta de sistema; 1-2 = subcarpetas adicionales. */
    fun scanDepth(context: Context): Int =
        prefs(context).getInt(KEY_DEPTH, 0).coerceIn(0, 2)

    fun setScanDepth(context: Context, depth: Int) {
        prefs(context).edit().putInt(KEY_DEPTH, depth.coerceIn(0, 2)).apply()
    }

    fun immersive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_IMMERSIVE, true)

    fun setImmersive(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_IMMERSIVE, enabled).apply()
    }

    fun sortOrder(context: Context): SortOrder =
        runCatching {
            SortOrder.valueOf(prefs(context).getString(KEY_SORT, SortOrder.NAME.name)!!)
        }.getOrDefault(SortOrder.NAME)

    fun setSortOrder(context: Context, order: SortOrder) {
        prefs(context).edit().putString(KEY_SORT, order.name).apply()
    }

    fun systemFilter(context: Context): RetroSystem? =
        prefs(context).getString(KEY_SYSTEM_FILTER, null)?.let {
            runCatching { RetroSystem.valueOf(it) }.getOrNull()
        }

    fun setSystemFilter(context: Context, system: RetroSystem?) {
        prefs(context).edit().apply {
            if (system == null) remove(KEY_SYSTEM_FILTER)
            else putString(KEY_SYSTEM_FILTER, system.name)
        }.apply()
    }

    fun favoritesOnly(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FAVORITES_ONLY, false)

    fun setFavoritesOnly(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FAVORITES_ONLY, enabled).apply()
    }

    /**
     * Núcleo de RetroArch configurable por sistema; por defecto el recomendado
     * del enum (NES → FCEUmm). Se guarda ya normalizado a nombre de archivo
     * Android (`*_libretro_android.so`).
     */
    fun coreFor(context: Context, system: RetroSystem): String =
        prefs(context).getString(KEY_CORE_PREFIX + system.name, null)
            ?.takeIf { it.isNotBlank() }
            ?: system.core

    fun setCoreFor(context: Context, system: RetroSystem, core: String) {
        prefs(context).edit().apply {
            if (core.isBlank()) remove(KEY_CORE_PREFIX + system.name)
            else putString(KEY_CORE_PREFIX + system.name, core.trim())
        }.apply()
    }

    fun resetCore(context: Context, system: RetroSystem) {
        prefs(context).edit().remove(KEY_CORE_PREFIX + system.name).apply()
    }

    /**
     * Núcleo efectivo de un juego: el del archivo concreto si lo hay, si no el
     * del sistema. La ruta se codifica para no romper la clave de preferencias.
     */
    fun coreFor(context: Context, rom: Rom): String =
        coreOverride(context, rom.file.absolutePath) ?: coreFor(context, rom.system)

    fun coreOverride(context: Context, romPath: String): String? =
        prefs(context).getString(CoreOverrideKeys.key(romPath), null)
            ?.takeIf { it.isNotBlank() }

    fun setCoreOverride(context: Context, romPath: String, core: String) {
        prefs(context).edit().apply {
            if (core.isBlank()) remove(CoreOverrideKeys.key(romPath))
            else putString(CoreOverrideKeys.key(romPath), core.trim())
        }.apply()
    }

    fun clearCoreOverride(context: Context, romPath: String) {
        prefs(context).edit().remove(CoreOverrideKeys.key(romPath)).apply()
    }

    /**
     * El aviso de «núcleo sin verificar» se muestra una vez por núcleo: si el
     * usuario decide abrir igualmente, no se le vuelve a interrumpir en cada
     * juego. La marca es por nombre de núcleo, no global.
     */
    fun isCoreWarningAcknowledged(context: Context, coreName: String): Boolean =
        prefs(context).getBoolean(KEY_CORE_ACK_PREFIX + coreName, false)

    fun acknowledgeCoreWarning(context: Context, coreName: String) {
        prefs(context).edit().putBoolean(KEY_CORE_ACK_PREFIX + coreName, true).apply()
    }

    fun clearCoreWarning(context: Context, coreName: String) {
        prefs(context).edit().remove(KEY_CORE_ACK_PREFIX + coreName).apply()
    }

    /** Overrides por juego: ruta absoluta → núcleo. */
    fun romOverrides(context: Context): Map<String, String> = buildMap {
        for ((key, value) in prefs(context).all) {
            if (value !is String || value.isBlank()) continue
            val path = CoreOverrideKeys.pathOf(key) ?: continue
            put(path, value)
        }
    }

    /**
     * Carpeta de núcleos de RetroArch indicada por el usuario. Vacía = usar la
     * que declare RetroArch o la predeterminada del paquete.
     */
    fun retroarchCoresDir(context: Context): String =
        prefs(context).getString(KEY_CORES_DIR, "")?.trim().orEmpty()

    fun setRetroarchCoresDir(context: Context, path: String) {
        prefs(context).edit().apply {
            if (path.isBlank()) remove(KEY_CORES_DIR) else putString(KEY_CORES_DIR, path.trim())
        }.apply()
    }

    fun exportPayload(context: Context): Map<String, String> = buildMap {
        put("rom_root", romRoot(context).replace("\n", " "))
        put("retroarch_cores_dir", retroarchCoresDir(context).replace("\n", " "))
        put("scan_depth", scanDepth(context).toString())
        put("immersive", immersive(context).toString())
        put("sort", sortOrder(context).name)
        put("favorites_only", favoritesOnly(context).toString())
        systemFilter(context)?.let { put("system_filter", it.name) }
        for (system in RetroSystem.entries) {
            val core = prefs(context).getString(KEY_CORE_PREFIX + system.name, null)
            if (core != null) put("core_" + system.name.lowercase(), core)
        }
        romOverrides(context).toSortedMap().entries.forEachIndexed { index, (path, core) ->
            put(
                "core_rom_$index",
                CoreOverrideKeys.encode(path) + CoreOverrideKeys.EXPORT_SEPARATOR + core
            )
        }
    }
}

/**
 * Claves de los overrides por juego. Se codifica la ruta para que no choque con
 * las claves por sistema (`core_nes`) ni contenga separadores.
 */
object CoreOverrideKeys {
    private const val PREFIX = "core_rom_"
    const val EXPORT_SEPARATOR = "|"

    fun key(romPath: String): String = PREFIX + encode(romPath)

    fun pathOf(preferenceKey: String): String? {
        if (!preferenceKey.startsWith(PREFIX)) return null
        return decode(preferenceKey.removePrefix(PREFIX))
    }

    /**
     * El exportador escribe `CLAVE=valor` en mayúsculas, así que la ruta no
     * puede ir en la clave: se codifica dentro del valor y se recupera aquí.
     */
    fun pathFromExportValue(value: String): String? =
        decode(value.substringBefore(EXPORT_SEPARATOR))

    fun coreFromExportValue(value: String): String =
        value.substringAfter(EXPORT_SEPARATOR, "").trim()

    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String? =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
}
