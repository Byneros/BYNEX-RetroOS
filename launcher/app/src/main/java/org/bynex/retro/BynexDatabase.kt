package org.bynex.retro

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Nombres de los archivos de preferencias de las versiones 0.2.x. */
object LegacyPreferences {
    const val SETTINGS = "bynex_retro"
    const val INSTALLED = "bynex_installed"
    const val DOWNLOADS = "bynex_downloads"
    const val LIBRARY = "bynex_library"

    /** Claves dentro de esos archivos que guardaban datos serializados. */
    const val INSTALLED_GAMES = "games"
    const val DOWNLOAD_QUEUE = "queue"
    const val FAVORITES = "favorites"
    const val HISTORY = "history"
}

/** Tipo de un ajuste, necesario para devolverlo con su tipo original. */
enum class SettingType { STRING, INT, LONG, BOOLEAN, FLOAT }

/** Ajuste tal como vive en la tabla `settings`. */
data class SettingRow(val key: String, val value: String, val type: SettingType) {
    fun int(): Int? = value.toIntOrNull()
    fun long(): Long? = value.toLongOrNull()
    fun float(): Float? = value.toFloatOrNull()

    /** `SharedPreferences` acepta `true`/`false` en texto; se respeta. */
    fun boolean(): Boolean = value.equals("true", ignoreCase = true)
}

/**
 * Conversión entre valores de `SharedPreferences` y filas de la tabla
 * `settings`. Es pura: la migración se prueba en la JVM sin Android.
 */
object SettingsCodec {

    fun row(key: String, value: Any?): SettingRow? = when (value) {
        null -> null
        is String -> SettingRow(key, value, SettingType.STRING)
        is Int -> SettingRow(key, value.toString(), SettingType.INT)
        is Long -> SettingRow(key, value.toString(), SettingType.LONG)
        is Boolean -> SettingRow(key, value.toString(), SettingType.BOOLEAN)
        is Float -> SettingRow(key, value.toString(), SettingType.FLOAT)
        // Conjuntos de cadenas u otros tipos no se usaban; se ignoran.
        else -> null
    }

    /** Filas de un `SharedPreferences.all`, ordenadas para una migración estable. */
    fun rows(values: Map<String, Any?>): List<SettingRow> =
        values.entries
            .sortedBy { it.key }
            .mapNotNull { (key, value) -> row(key, value) }
}

/** Qué se copia de las preferencias 0.2.x a la base de datos. */
data class ImportPlan(
    val settings: List<SettingRow>,
    val installed: List<InstalledGame>,
    val downloads: List<DownloadEntry>,
    val library: Map<String, String>
) {
    val empty: Boolean
        get() = settings.isEmpty() && installed.isEmpty() && downloads.isEmpty() && library.isEmpty()
}

/** Traducción de los cuatro archivos de preferencias al contenido de la BD. */
object PreferenceImport {

    fun plan(
        settings: Map<String, Any?>,
        installedRaw: String?,
        queueRaw: String?,
        favoritesRaw: String?,
        historyRaw: String?
    ): ImportPlan = ImportPlan(
        settings = SettingsCodec.rows(settings),
        installed = InstalledGameCodec.decode(installedRaw).values.toList(),
        downloads = DownloadCodec.decode(queueRaw),
        library = buildMap {
            if (!favoritesRaw.isNullOrBlank()) put(LegacyPreferences.FAVORITES, favoritesRaw)
            if (!historyRaw.isNullOrBlank()) put(LegacyPreferences.HISTORY, historyRaw)
        }
    )
}

/**
 * Base de datos local del launcher (GC-4). Sustituye a los cuatro
 * `SharedPreferences` de 0.2.x por SQLite del framework: sin dependencias nuevas
 * y con las mismas garantías de que nada sale del dispositivo.
 *
 * La migración corre una sola vez, al abrir la base de datos: importa ajustes,
 * favoritos, historial, cola de descargas y metadatos de juegos instalados, y
 * deja una marca (`db.migrated_prefs`) para no repetirla. Los archivos de
 * preferencias **no se borran**: sirven de copia de seguridad y de vuelta atrás
 * si hubiera que reinstalar una 0.2.x.
 */
class BynexDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    /** Se guarda aparte porque el helper no expone su contexto. */
    private val appContext = context.applicationContext

    // ------------------------------------------------------------- ajustes

    fun setting(key: String): SettingRow? = readable().let { db ->
        db.query(T_SETTINGS, arrayOf(C_VALUE, C_TYPE), "$C_KEY = ?", arrayOf(key), null, null, null)
            .use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    SettingRow(key, cursor.getString(0), typeOf(cursor.getString(1)))
                }
            }
    }

    fun settings(): Map<String, SettingRow> = readable().let { db ->
        db.query(T_SETTINGS, null, null, null, null, null, "$C_KEY ASC").use { cursor ->
            val result = LinkedHashMap<String, SettingRow>(cursor.count)
            while (cursor.moveToNext()) {
                val key = cursor.getString(cursor.getColumnIndexOrThrow(C_KEY))
                result[key] = SettingRow(
                    key = key,
                    value = cursor.getString(cursor.getColumnIndexOrThrow(C_VALUE)),
                    type = typeOf(cursor.getString(cursor.getColumnIndexOrThrow(C_TYPE)))
                )
            }
            result
        }
    }

    /** Guarda un ajuste con su tipo; un valor null o no admitido lo elimina. */
    fun putSetting(key: String, value: Any?) {
        val row = SettingsCodec.row(key, value)
        if (row == null) {
            removeSetting(key)
            return
        }
        writable().insertWithOnConflict(T_SETTINGS, null, row.toValues(), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun removeSetting(key: String) {
        writable().delete(T_SETTINGS, "$C_KEY = ?", arrayOf(key))
    }

    // --------------------------------------------------- juegos instalados

    fun installedGames(): Map<String, InstalledGame> = readable().let { db ->
        db.query(T_INSTALLED, null, null, null, null, null, "$C_PATH ASC").use { cursor ->
            val result = LinkedHashMap<String, InstalledGame>(cursor.count)
            while (cursor.moveToNext()) {
                val game = InstalledGame(
                    path = cursor.getString(cursor.getColumnIndexOrThrow(C_PATH)),
                    title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                    systemFolder = cursor.getString(cursor.getColumnIndexOrThrow("system_folder")),
                    license = GameLicense.entries.firstOrNull {
                        it.name == cursor.getString(cursor.getColumnIndexOrThrow("license"))
                    } ?: GameLicense.UNKNOWN,
                    providerId = cursor.getString(cursor.getColumnIndexOrThrow("provider_id")),
                    sourceUrl = cursor.getString(cursor.getColumnIndexOrThrow("source_url")),
                    sha256 = cursor.getString(cursor.getColumnIndexOrThrow("sha256")),
                    installedAt = cursor.getLong(cursor.getColumnIndexOrThrow("installed_at"))
                )
                if (game.path.isNotBlank()) result[game.path] = game
            }
            result
        }
    }

    fun recordInstalled(game: InstalledGame) {
        if (game.path.isBlank()) return
        writable().insertWithOnConflict(T_INSTALLED, null, game.toValues(), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun forgetInstalled(path: String) {
        writable().delete(T_INSTALLED, "$C_PATH = ?", arrayOf(path))
    }

    // ------------------------------------------------------ favoritos/historial

    fun libraryValue(key: String): String? = readable().let { db ->
        db.query(T_LIBRARY, arrayOf(C_VALUE), "$C_KEY = ?", arrayOf(key), null, null, null)
            .use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }

    fun putLibraryValue(key: String, value: String) {
        writable().insertWithOnConflict(
            T_LIBRARY,
            null,
            ContentValues().apply {
                put(C_KEY, key)
                put(C_VALUE, value)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun removeLibraryValue(key: String) {
        writable().delete(T_LIBRARY, "$C_KEY = ?", arrayOf(key))
    }

    // ------------------------------------------------------ cola de descargas

    fun downloadEntries(): List<DownloadEntry> = readable().let { db ->
        db.query(T_DOWNLOADS, arrayOf("payload"), null, null, null, null, "$C_ID ASC")
            .use { cursor ->
                val entries = mutableListOf<DownloadEntry>()
                while (cursor.moveToNext()) {
                    entries += DownloadCodec.decode(cursor.getString(0))
                }
                entries
            }
    }

    /**
     * Deja la tabla de descargas igual a la cola en una sola transacción: una
     * interrupción no puede dejar media cola escrita.
     */
    fun saveDownloads(queue: DownloadQueue) {
        val db = writable()
        db.beginTransaction()
        try {
            val keep = queue.all().map { it.request.id }
            if (keep.isEmpty()) {
                db.delete(T_DOWNLOADS, null, null)
            } else {
                val placeholders = keep.joinToString(",") { "?" }
                db.delete(T_DOWNLOADS, "$C_ID NOT IN ($placeholders)", keep.toTypedArray())
            }
            for (entry in queue.all()) {
                if (entry.request.id.isBlank()) continue
                db.insertWithOnConflict(
                    T_DOWNLOADS,
                    null,
                    ContentValues().apply {
                        put(C_ID, entry.request.id)
                        put("payload", DownloadCodec.encode(listOf(entry)))
                        put("updated_at", entry.updatedAt)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ------------------------------------------------------------ esquema

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $T_SETTINGS (
                $C_KEY TEXT PRIMARY KEY NOT NULL,
                $C_VALUE TEXT NOT NULL,
                $C_TYPE TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $T_INSTALLED (
                $C_PATH TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL DEFAULT '',
                system_folder TEXT NOT NULL DEFAULT '',
                license TEXT NOT NULL DEFAULT '',
                provider_id TEXT NOT NULL DEFAULT '',
                source_url TEXT NOT NULL DEFAULT '',
                sha256 TEXT NOT NULL DEFAULT '',
                installed_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_installed_system ON $T_INSTALLED(system_folder)")
        db.execSQL("CREATE INDEX idx_installed_at ON $T_INSTALLED(installed_at DESC)")
        db.execSQL(
            """
            CREATE TABLE $T_DOWNLOADS (
                $C_ID TEXT PRIMARY KEY NOT NULL,
                payload TEXT NOT NULL,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_downloads_updated ON $T_DOWNLOADS(updated_at)")
        db.execSQL(
            """
            CREATE TABLE $T_LIBRARY (
                $C_KEY TEXT PRIMARY KEY NOT NULL,
                $C_VALUE TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    /**
     * Versión 1 es la primera base de datos: no hay esquema anterior que
     * actualizar. Las próximas migraciones se añadirán aquí por `oldVersion`.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /**
     * Importa las preferencias de 0.2.x la primera vez. Es idempotente: la marca
     * `db.migrated_prefs` evita repetir la copia y conservar datos ya borrados.
     */
    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (hasMigrated()) return

        val plan = PreferenceImport.plan(
            settings = appContext.getSharedPreferences(LegacyPreferences.SETTINGS, Context.MODE_PRIVATE)
                .all,
            installedRaw = appContext
                .getSharedPreferences(LegacyPreferences.INSTALLED, Context.MODE_PRIVATE)
                .getString(LegacyPreferences.INSTALLED_GAMES, null),
            queueRaw = appContext
                .getSharedPreferences(LegacyPreferences.DOWNLOADS, Context.MODE_PRIVATE)
                .getString(LegacyPreferences.DOWNLOAD_QUEUE, null),
            favoritesRaw = appContext
                .getSharedPreferences(LegacyPreferences.LIBRARY, Context.MODE_PRIVATE)
                .getString(LegacyPreferences.FAVORITES, null),
            historyRaw = appContext
                .getSharedPreferences(LegacyPreferences.LIBRARY, Context.MODE_PRIVATE)
                .getString(LegacyPreferences.HISTORY, null)
        )

        db.beginTransaction()
        try {
            for (row in plan.settings) {
                db.insertWithOnConflict(T_SETTINGS, null, row.toValues(), SQLiteDatabase.CONFLICT_IGNORE)
            }
            for (game in plan.installed) {
                db.insertWithOnConflict(T_INSTALLED, null, game.toValues(), SQLiteDatabase.CONFLICT_IGNORE)
            }
            for (entry in plan.downloads) {
                val payload = DownloadCodec.encode(listOf(entry))
                db.insertWithOnConflict(
                    T_DOWNLOADS,
                    null,
                    ContentValues().apply {
                        put(C_ID, entry.request.id)
                        put("payload", payload)
                        put("updated_at", entry.updatedAt)
                    },
                    SQLiteDatabase.CONFLICT_IGNORE
                )
            }
            for ((key, value) in plan.library) {
                db.insertWithOnConflict(
                    T_LIBRARY,
                    null,
                    ContentValues().apply {
                        put(C_KEY, key)
                        put(C_VALUE, value)
                    },
                    SQLiteDatabase.CONFLICT_IGNORE
                )
            }
            db.insertWithOnConflict(
                T_SETTINGS,
                null,
                SettingRow(MIGRATED_KEY, "true", SettingType.BOOLEAN).toValues(),
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun hasMigrated(): Boolean = setting(MIGRATED_KEY)?.boolean() == true

    private fun readable(): SQLiteDatabase = readableDatabase

    private fun writable(): SQLiteDatabase = writableDatabase

    companion object {
        private const val NAME = "bynex.db"
        private const val VERSION = 1
        private const val MIGRATED_KEY = "db.migrated_prefs"

        private const val T_SETTINGS = "settings"
        private const val T_INSTALLED = "installed_games"
        private const val T_DOWNLOADS = "downloads"
        private const val T_LIBRARY = "library"

        private const val C_KEY = "key"
        private const val C_ID = "id"
        private const val C_PATH = "path"
        private const val C_VALUE = "value"
        private const val C_TYPE = "type"

        @Volatile
        private var instance: BynexDatabase? = null

        /** Instancia única por proceso; `SQLiteOpenHelper` ya es seguro entre hilos. */
        fun get(context: Context): BynexDatabase =
            instance ?: synchronized(this) {
                instance ?: BynexDatabase(context).also { instance = it }
            }

        /** Cierra la instancia abierta; la próxima lectura crea otra. */
        fun closeInstance() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        /**
         * Cierra y borra la base de datos. Solo para pruebas: al reabrir se
         * vuelve a migrar desde las preferencias que queden en disco.
         */
        fun reset(context: Context) {
            closeInstance()
            context.deleteDatabase(NAME)
        }

        private fun typeOf(raw: String?): SettingType =
            SettingType.entries.firstOrNull { it.name == raw } ?: SettingType.STRING
    }
}

private fun SettingRow.toValues(): ContentValues = ContentValues().apply {
    put("key", key)
    put("value", value)
    put("type", type.name)
}

private fun InstalledGame.toValues(): ContentValues = ContentValues().apply {
    put("path", path)
    put("title", title)
    put("system_folder", systemFolder)
    put("license", license.name)
    put("provider_id", providerId)
    put("source_url", sourceUrl)
    put("sha256", sha256)
    put("installed_at", installedAt)
}
