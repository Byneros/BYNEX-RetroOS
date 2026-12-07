package org.bynex.retro

import java.util.Locale

/**
 * Lector JSON mínimo (objetos, arrays, cadenas, números, booleanos y null).
 *
 * Existe para no añadir una dependencia al APK solo por leer el catálogo
 * administrado por BYNEX. Las pruebas JVM lo ejercitan a través del proveedor.
 */
internal object MiniJson {

    class JsonException(message: String) : Exception(message)

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.value()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw JsonException("contenido extra tras el valor JSON")
        return value
    }

    private class Parser(private val source: String) {
        private var index = 0

        fun atEnd(): Boolean = index >= source.length

        fun skipWhitespace() {
            while (!atEnd() && source[index].isWhitespace()) index++
        }

        fun value(): Any? {
            skipWhitespace()
            if (atEnd()) throw JsonException("JSON vacío o incompleto")
            return when (val c = source[index]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else
                    throw JsonException("carácter inesperado '$c' en la posición $index")
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!source.startsWith(word, index)) throw JsonException("se esperaba '$word'")
            index += word.length
            return result
        }

        private fun obj(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                index++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = string()
                skipWhitespace()
                expect(':')
                map[key] = value()
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw JsonException("se esperaba ',' o '}' y llegó '$c'")
                }
            }
        }

        private fun array(): List<Any?> {
            expect('[')
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                index++
                return list
            }
            while (true) {
                list += value()
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    ']' -> return list
                    else -> throw JsonException("se esperaba ',' o ']' y llegó '$c'")
                }
            }
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonException("cadena sin cerrar")
                when (val c = source[index++]) {
                    '"' -> return out.toString()
                    '\\' -> out.append(escape())
                    else -> out.append(c)
                }
            }
        }

        private fun escape(): Char {
            if (atEnd()) throw JsonException("escape incompleto")
            return when (val c = source[index++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    if (index + 4 > source.length) throw JsonException("escape unicode incompleto")
                    val hex = source.substring(index, index + 4)
                    val code = hex.toIntOrNull(16)
                        ?: throw JsonException("escape unicode inválido '$hex'")
                    index += 4
                    code.toChar()
                }
                else -> throw JsonException("escape desconocido '\\$c'")
            }
        }

        private fun number(): Double {
            val start = index
            if (peek() == '-') index++
            while (!atEnd() && source[index].isDigit()) index++
            if (!atEnd() && source[index] == '.') {
                index++
                while (!atEnd() && source[index].isDigit()) index++
            }
            if (!atEnd() && (source[index] == 'e' || source[index] == 'E')) {
                index++
                if (!atEnd() && (source[index] == '+' || source[index] == '-')) index++
                while (!atEnd() && source[index].isDigit()) index++
            }
            return source.substring(start, index).toDoubleOrNull()
                ?: throw JsonException("número inválido '${source.substring(start, index)}'")
        }

        private fun peek(): Char? = if (atEnd()) null else source[index]

        private fun next(): Char {
            if (atEnd()) throw JsonException("JSON incompleto")
            return source[index++]
        }

        private fun expect(c: Char) {
            skipWhitespace()
            if (atEnd() || source[index] != c) {
                throw JsonException("se esperaba '$c' en la posición $index")
            }
            index++
        }
    }
}

/** Resultado de leer un catálogo JSON: juegos válidos y motivos de descarte. */
data class CatalogParseResult(
    val games: List<GameEntry>,
    val errors: List<String>,
    val fatalError: String? = null
)

/**
 * Catálogo JSON administrado por BYNEX (ampliación §30).
 *
 * Formato mínimo:
 *
 *     {
 *       "provider": { "id": "...", "name": "...", "url": "https://..." },
 *       "games": [
 *         { "id": "...", "name": "...", "system": "nes",
 *           "license": "homebrew", "url": "https://...", "sha256": "…" }
 *       ]
 *     }
 *
 * Reglas de seguridad: se descarta todo registro sin identificador, nombre,
 * sistema reconocible y licencia declarada. Un juego comercial debe declarar su
 * tienda oficial y nunca se marca como descargable. Solo las URL HTTPS se
 * aceptan como descarga autorizada.
 */
object BynexCatalog {

    private val SHA256 = Regex("^[0-9a-f]{64}$")

    fun parse(json: String, info: ProviderInfo): CatalogParseResult {
        val root = try {
            MiniJson.parse(json)
        } catch (e: MiniJson.JsonException) {
            return CatalogParseResult(
                emptyList(),
                listOf("JSON inválido: ${e.message}"),
                fatalError = "JSON inválido: ${e.message}"
            )
        }
        val obj = root as? Map<*, *>
            ?: return CatalogParseResult(
                emptyList(),
                listOf("el catálogo debe ser un objeto JSON"),
                fatalError = "el catálogo debe ser un objeto JSON"
            )
        val items = obj["games"] as? List<*>
            ?: return CatalogParseResult(
                emptyList(),
                listOf("falta el array 'games'"),
                fatalError = "falta el array 'games'"
            )

        val games = mutableListOf<GameEntry>()
        val errors = mutableListOf<String>()
        items.forEachIndexed { position, raw ->
            val map = raw as? Map<*, *>
            if (map == null) {
                errors += "games[$position]: no es un objeto"
                return@forEachIndexed
            }
            try {
                games += entry(map, info, position)
            } catch (e: InvalidEntry) {
                errors += e.message ?: "games[$position]: registro inválido"
            }
        }
        return CatalogParseResult(games, errors)
    }

    private class InvalidEntry(message: String) : Exception(message)

    private fun entry(map: Map<*, *>, info: ProviderInfo, position: Int): GameEntry {
        val id = text(map["id"])
        if (id.isEmpty()) throw InvalidEntry("games[$position]: falta 'id'")
        val name = text(map["name"]).trim()
        if (name.isEmpty()) throw InvalidEntry("games[$position]: falta 'name'")

        val systemRaw = text(map["system"])
        val system = RetroSystem.entries.firstOrNull { system ->
            system.folder.equals(systemRaw, true) ||
                system.label.equals(systemRaw, true) ||
                system.name.equals(systemRaw, true)
        } ?: throw InvalidEntry("games[$position]: sistema no reconocido '$systemRaw'")

        val licenseRaw = text(map["license"])
        val license = GameLicense.from(licenseRaw)
            ?: throw InvalidEntry("games[$position]: licencia no reconocida '$licenseRaw'")

        val storeUrl = firstText(map, "storeUrl", "officialUrl", "source")
        val rawDownload = firstText(map, "downloadUrl", "url")
        val officialUrl: String
        val downloadUrl: String
        if (license == GameLicense.COMMERCIAL) {
            if (storeUrl.isEmpty()) {
                throw InvalidEntry("games[$position]: comercial sin tienda oficial")
            }
            officialUrl = storeUrl
            downloadUrl = ""
        } else {
            officialUrl = storeUrl.ifEmpty { info.officialUrl }
            downloadUrl = if (rawDownload.startsWith("https://")) rawDownload else ""
        }

        val sha = text(map["sha256"]).trim().lowercase(Locale.ROOT)
        val hash = if (SHA256.matches(sha)) sha else ""

        return GameEntry(
            id = "$id",
            name = name,
            system = system,
            description = text(map["description"]),
            genre = text(map["genre"]),
            developer = text(map["developer"]),
            year = number(map["year"])?.toInt()?.takeIf { it in 1950..2100 },
            version = text(map["version"]),
            language = text(map["language"]),
            region = text(map["region"]),
            category = text(map["category"]),
            coverUrl = text(map["coverUrl"]).takeIf { it.startsWith("https://") } ?: "",
            screenshots = (map["screenshots"] as? List<*>)
                ?.mapNotNull { (it as? String)?.takeIf { url -> url.startsWith("https://") } }
                .orEmpty(),
            sizeBytes = number(map["sizeBytes"])?.toLong()?.takeIf { it > 0 },
            format = text(map["format"]).ifEmpty { system.extensionsHint() },
            license = license,
            providerId = info.id,
            officialUrl = officialUrl,
            downloadUrl = downloadUrl,
            sha256 = hash,
            recommendedCore = text(map["core"]).ifEmpty { system.core },
            emulatorId = text(map["emulatorId"]),
            compatibility = CompatibilityStatus.from(text(map["compatibility"]))
        )
    }

    private fun RetroSystem.extensionsHint(): String = name.lowercase(Locale.ROOT)

    private fun text(value: Any?): String = when (value) {
        is String -> value
        is Number -> value.toString()
        is Boolean -> value.toString()
        else -> ""
    }

    private fun firstText(map: Map<*, *>, vararg keys: String): String =
        keys.firstNotNullOfOrNull { key -> text(map[key]).takeIf { it.isNotBlank() } } ?: ""

    private fun number(value: Any?): Double? = (value as? Number)?.toDouble()
}

/**
 * Proveedor que sirve un catálogo JSON administrado por BYNEX. El catálogo se
 * entrega ya descargado (la descarga y su caché pertenecen a GC-2), de modo que
 * esta clase no hace red y puede probarse en la JVM.
 */
class BynexCatalogProvider(
    private val json: String,
    override val info: ProviderInfo
) : GameProvider {

    private val parsed: CatalogParseResult by lazy { BynexCatalog.parse(json, info) }

    val parseErrors: List<String> get() = parsed.errors

    override fun search(query: GameQuery): ProviderResult {
        parsed.fatalError?.let {
            return ProviderResult(
                error = ProviderError(ProviderErrorCode.INVALID_RESPONSE, it)
            )
        }
        return ProviderResult(games = GameCatalog.queryAll(parsed.games, query))
    }

    override fun details(gameId: String): ProviderResult {
        val result = search(GameQuery())
        if (result.error != null) return result
        val game = result.games.firstOrNull { it.id == gameId }
        return if (game == null) {
            ProviderResult(error = ProviderError(ProviderErrorCode.INVALID_RESPONSE, "juego no encontrado"))
        } else {
            ProviderResult(games = listOf(game))
        }
    }
}
