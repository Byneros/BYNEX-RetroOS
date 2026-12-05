package org.bynex.retro

import android.content.Context
import android.net.Uri
import java.net.URLDecoder
import java.net.URLEncoder

/** Entrada del historial: ruta absoluta y marca de tiempo (epoch millis). */
data class HistoryEntry(val path: String, val playedAt: Long)

/**
 * Serialización de favoritos e historial en texto plano, sin JSON ni
 * dependencias: se puede probar en la JVM.
 *
 * Las rutas se codifican con URLEncoder para que contengan separadores,
 * espacios o acentos sin romper el formato.
 */
object LibraryCodec {
    private const val ITEM_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"

    fun encodePaths(paths: Collection<String>): String =
        paths.distinct().joinToString(ITEM_SEPARATOR) { encode(it) }

    fun decodePaths(raw: String?): LinkedHashSet<String> {
        if (raw.isNullOrBlank()) return LinkedHashSet()
        return raw.split(ITEM_SEPARATOR)
            .mapNotNull { decode(it) }
            .filter { it.isNotBlank() }
            .toCollection(LinkedHashSet())
    }

    fun encodeHistory(entries: List<HistoryEntry>): String =
        entries.joinToString(ITEM_SEPARATOR) { encode(it.path) + FIELD_SEPARATOR + it.playedAt }

    fun decodeHistory(raw: String?): List<HistoryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(ITEM_SEPARATOR).mapNotNull { line ->
            val index = line.lastIndexOf(FIELD_SEPARATOR)
            if (index <= 0) return@mapNotNull null
            val path = decode(line.substring(0, index)) ?: return@mapNotNull null
            val time = line.substring(index + 1).toLongOrNull() ?: return@mapNotNull null
            HistoryEntry(path, time)
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String? =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
}

/** Persistencia local de la biblioteca. Nunca sale del dispositivo. */
class LibraryStore(context: Context) {
    private val prefs = context.getSharedPreferences("bynex_library", Context.MODE_PRIVATE)

    fun favorites(): Set<String> =
        LibraryCodec.decodePaths(prefs.getString(KEY_FAVORITES, null))

    fun isFavorite(path: String): Boolean = path in favorites()

    fun toggleFavorite(path: String): Boolean {
        val set = favorites().toMutableSet()
        val nowFavorite = if (!set.remove(path)) {
            set.add(path)
            true
        } else {
            false
        }
        prefs.edit().putString(KEY_FAVORITES, LibraryCodec.encodePaths(set)).apply()
        return nowFavorite
    }

    fun history(): List<HistoryEntry> =
        LibraryCodec.decodeHistory(prefs.getString(KEY_HISTORY, null))

    fun recentPaths(limit: Int = MAX_HISTORY): List<String> =
        history().take(limit).map { it.path }

    fun recordPlayed(path: String, whenMillis: Long = System.currentTimeMillis()) {
        val entries = history().filter { it.path != path }
        val updated = (listOf(HistoryEntry(path, whenMillis)) + entries).take(MAX_HISTORY)
        prefs.edit().putString(KEY_HISTORY, LibraryCodec.encodeHistory(updated)).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun exportPayload(): Map<String, String> = mapOf(
        "favorites" to LibraryCodec.encodePaths(favorites()),
        "history" to LibraryCodec.encodeHistory(history())
    )

    fun importPayload(favoritesRaw: String?, historyRaw: String?) {
        prefs.edit().apply {
            if (favoritesRaw != null) putString(KEY_FAVORITES, favoritesRaw)
            if (historyRaw != null) putString(KEY_HISTORY, historyRaw)
        }.apply()
    }

    fun importFromFile(uri: Uri, resolver: android.content.ContentResolver) {
        val text = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
        var favoritesRaw: String? = null
        var historyRaw: String? = null
        for (line in text.lineSequence()) {
            when {
                line.startsWith("FAVORITES=") -> favoritesRaw = line.removePrefix("FAVORITES=")
                line.startsWith("HISTORY=") -> historyRaw = line.removePrefix("HISTORY=")
            }
        }
        importPayload(favoritesRaw, historyRaw)
    }

    fun writeExport(uri: Uri, resolver: android.content.ContentResolver, extra: Map<String, String>) {
        val payload = buildString {
            appendLine("# BYNEX Retro — configuración local (sin datos personales)")
            for ((key, value) in exportPayload() + extra) {
                appendLine(key.uppercase() + "=" + value)
            }
        }
        resolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(payload) }
    }

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_HISTORY = "history"
        const val MAX_HISTORY = 50
    }
}
