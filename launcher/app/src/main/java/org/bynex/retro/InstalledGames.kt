package org.bynex.retro

import android.content.Context
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Metadatos de un juego instalado desde una descarga (GC-3). Se guardan en la
 * app, no como archivo junto a la ROM: la biblioteca del usuario queda limpia y
 * el escaneo sigue viendo solo ROMs y carátulas.
 */
data class InstalledGame(
    val path: String,
    val title: String = "",
    val systemFolder: String = "",
    val license: GameLicense = GameLicense.UNKNOWN,
    val providerId: String = "",
    val sourceUrl: String = "",
    val sha256: String = "",
    val installedAt: Long = 0
)

/** Serialización en texto plano, tolerante a líneas corruptas. */
object InstalledGameCodec {
    private const val ITEM_SEPARATOR = "\n"
    private const val FIELD_SEPARATOR = "|"
    private const val FIELDS = 8

    fun encode(games: Collection<InstalledGame>): String =
        games.filter { it.path.isNotBlank() }
            .joinToString(ITEM_SEPARATOR) { game ->
                listOf(
                    game.path,
                    game.title,
                    game.systemFolder,
                    game.license.name,
                    game.providerId,
                    game.sourceUrl,
                    game.sha256,
                    game.installedAt.toString()
                ).joinToString(FIELD_SEPARATOR) { encode(it) }
            }

    fun decode(raw: String?): Map<String, InstalledGame> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, InstalledGame>()
        for (line in raw.split(ITEM_SEPARATOR)) {
            val parts = line.split(FIELD_SEPARATOR)
            if (parts.size != FIELDS) continue
            val values = runCatching { parts.map { decodePart(it) } }.getOrNull() ?: continue
            val path = values[0]
            if (path.isBlank()) continue
            val license = GameLicense.entries.firstOrNull { it.name == values[3] }
                ?: GameLicense.UNKNOWN
            result[path] = InstalledGame(
                path = path,
                title = values[1],
                systemFolder = values[2],
                license = license,
                providerId = values[4],
                sourceUrl = values[5],
                sha256 = values[6],
                installedAt = values[7].toLongOrNull() ?: 0
            )
        }
        return result
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun decodePart(value: String): String = URLDecoder.decode(value, "UTF-8")
}

/** Persistencia local de esos metadatos; nunca sale del dispositivo. */
class InstalledGamesStore(context: Context) {
    private val prefs = context.getSharedPreferences("bynex_installed", Context.MODE_PRIVATE)

    fun all(): Map<String, InstalledGame> = InstalledGameCodec.decode(prefs.getString(KEY, null))

    fun get(path: String): InstalledGame? = all()[path]

    fun record(game: InstalledGame) {
        if (game.path.isBlank()) return
        val games = all().toMutableMap()
        games[game.path] = game
        prefs.edit().putString(KEY, InstalledGameCodec.encode(games.values)).apply()
    }

    fun forget(path: String) {
        val games = all().toMutableMap()
        if (games.remove(path) != null) {
            prefs.edit().putString(KEY, InstalledGameCodec.encode(games.values)).apply()
        }
    }

    companion object {
        private const val KEY = "games"
    }
}
