package org.bynex.retro

import android.content.Context
import java.io.File

/**
 * Preferencias del launcher. Desde GC-4 viven en la base de datos local
 * ([BynexDatabase]); las claves son las mismas que en 0.2.x, así la migración
 * conserva los ajustes del usuario.
 *
 * La raíz de ROMs es configurable porque RetroArch recibe rutas absolutas; por
 * defecto se intentan rutas habituales de almacenamiento interno y microSD.
 */
object Settings {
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

    private fun db(context: Context): BynexDatabase = BynexDatabase.get(context)

    fun romRoot(context: Context): String =
        db(context).setting(KEY_ROM_ROOT)?.value?.trim().orEmpty()

    fun setRomRoot(context: Context, path: String) {
        db(context).putSetting(KEY_ROM_ROOT, path.trim())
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
        db(context).setting(KEY_LIBRARY_REVISION)?.long() ?: 0L

    fun bumpLibraryRevision(context: Context) {
        db(context).putSetting(KEY_LIBRARY_REVISION, libraryRevision(context) + 1)
    }

    /** 0 = solo carpeta de sistema; 1-2 = subcarpetas adicionales. */
    fun scanDepth(context: Context): Int =
        (db(context).setting(KEY_DEPTH)?.int() ?: 0).coerceIn(0, 2)

    fun setScanDepth(context: Context, depth: Int) {
        db(context).putSetting(KEY_DEPTH, depth.coerceIn(0, 2))
    }

    fun immersive(context: Context): Boolean =
        db(context).setting(KEY_IMMERSIVE)?.boolean() ?: true

    fun setImmersive(context: Context, enabled: Boolean) {
        db(context).putSetting(KEY_IMMERSIVE, enabled)
    }

    fun sortOrder(context: Context): SortOrder =
        db(context).setting(KEY_SORT)?.value?.let {
            runCatching { SortOrder.valueOf(it) }.getOrNull()
        } ?: SortOrder.NAME

    fun setSortOrder(context: Context, order: SortOrder) {
        db(context).putSetting(KEY_SORT, order.name)
    }

    fun systemFilter(context: Context): RetroSystem? =
        db(context).setting(KEY_SYSTEM_FILTER)?.value?.let {
            runCatching { RetroSystem.valueOf(it) }.getOrNull()
        }

    fun setSystemFilter(context: Context, system: RetroSystem?) {
        if (system == null) db(context).removeSetting(KEY_SYSTEM_FILTER)
        else db(context).putSetting(KEY_SYSTEM_FILTER, system.name)
    }

    fun favoritesOnly(context: Context): Boolean =
        db(context).setting(KEY_FAVORITES_ONLY)?.boolean() ?: false

    fun setFavoritesOnly(context: Context, enabled: Boolean) {
        db(context).putSetting(KEY_FAVORITES_ONLY, enabled)
    }

    /**
     * Núcleo de RetroArch configurable por sistema; por defecto el recomendado
     * del enum (NES → FCEUmm). Se guarda ya normalizado a nombre de archivo
     * Android (`*_libretro_android.so`).
     */
    fun coreFor(context: Context, system: RetroSystem): String =
        db(context).setting(KEY_CORE_PREFIX + system.name)?.value?.takeIf { it.isNotBlank() }
            ?: system.core

    fun setCoreFor(context: Context, system: RetroSystem, core: String) {
        val key = KEY_CORE_PREFIX + system.name
        if (core.isBlank()) db(context).removeSetting(key)
        else db(context).putSetting(key, core.trim())
    }

    fun resetCore(context: Context, system: RetroSystem) {
        db(context).removeSetting(KEY_CORE_PREFIX + system.name)
    }

    /**
     * Núcleo efectivo de un juego: el del archivo concreto si lo hay, si no el
     * del sistema. La ruta se codifica para no romper la clave del ajuste.
     */
    fun coreFor(context: Context, rom: Rom): String =
        coreOverride(context, rom.file.absolutePath) ?: coreFor(context, rom.system)

    fun coreOverride(context: Context, romPath: String): String? =
        db(context).setting(CoreOverrideKeys.key(romPath))?.value?.takeIf { it.isNotBlank() }

    fun setCoreOverride(context: Context, romPath: String, core: String) {
        val key = CoreOverrideKeys.key(romPath)
        if (core.isBlank()) db(context).removeSetting(key)
        else db(context).putSetting(key, core.trim())
    }

    fun clearCoreOverride(context: Context, romPath: String) {
        db(context).removeSetting(CoreOverrideKeys.key(romPath))
    }

    /**
     * El aviso de «núcleo sin verificar» se muestra una vez por núcleo: si el
     * usuario decide abrir igualmente, no se le vuelve a interrumpir en cada
     * juego. La marca es por nombre de núcleo, no global.
     */
    fun isCoreWarningAcknowledged(context: Context, coreName: String): Boolean =
        db(context).setting(KEY_CORE_ACK_PREFIX + coreName)?.boolean() ?: false

    fun acknowledgeCoreWarning(context: Context, coreName: String) {
        db(context).putSetting(KEY_CORE_ACK_PREFIX + coreName, true)
    }

    fun clearCoreWarning(context: Context, coreName: String) {
        db(context).removeSetting(KEY_CORE_ACK_PREFIX + coreName)
    }

    /** Overrides por juego: ruta absoluta → núcleo. */
    fun romOverrides(context: Context): Map<String, String> = buildMap {
        for ((key, row) in db(context).settings()) {
            val value = row.value
            if (value.isBlank()) continue
            val path = CoreOverrideKeys.pathOf(key) ?: continue
            put(path, value)
        }
    }

    /**
     * Carpeta de núcleos de RetroArch indicada por el usuario. Vacía = usar la
     * que declare RetroArch o la predeterminada del paquete.
     */
    fun retroarchCoresDir(context: Context): String =
        db(context).setting(KEY_CORES_DIR)?.value?.trim().orEmpty()

    fun setRetroarchCoresDir(context: Context, path: String) {
        if (path.isBlank()) db(context).removeSetting(KEY_CORES_DIR)
        else db(context).putSetting(KEY_CORES_DIR, path.trim())
    }

    fun exportPayload(context: Context): Map<String, String> = buildMap {
        put("rom_root", romRoot(context).replace("\n", " "))
        put("retroarch_cores_dir", retroarchCoresDir(context).replace("\n", " "))
        put("scan_depth", scanDepth(context).toString())
        put("immersive", immersive(context).toString())
        put("sort", sortOrder(context).name)
        put("favorites_only", favoritesOnly(context).toString())
        systemFilter(context)?.let { put("system_filter", it.name) }
        val rows = db(context).settings()
        for (system in RetroSystem.entries) {
            val core = rows[KEY_CORE_PREFIX + system.name]?.value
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

    fun encode(value: String): String = java.net.URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String? =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrNull()
}
