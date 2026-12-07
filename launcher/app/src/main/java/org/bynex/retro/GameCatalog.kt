package org.bynex.retro

import java.text.Normalizer
import java.util.Locale

/**
 * Licencia declarada de un videojuego. Solo las licencias libres/abiertas o las
 * demos oficiales permiten descarga directa autorizada; el resto debe enlazar a
 * su tienda oficial y nunca descargarse desde BYNEX.
 */
enum class GameLicense(val label: String, val freeAuthorized: Boolean) {
    FREE_AUTHORIZED("gratuito autorizado", true),
    HOMEBREW("homebrew", true),
    OPEN_SOURCE("código abierto", true),
    PUBLIC_DOMAIN("dominio público", true),
    OFFICIAL_DEMO("demo oficial", true),
    COMMERCIAL("comercial", false),
    UNKNOWN("desconocida", false);

    companion object {
        /** Acepta las claves habituales de un catálogo; null si no se reconoce. */
        fun from(raw: String?): GameLicense? {
            val key = raw?.trim()?.lowercase(Locale.ROOT)?.replace('-', '_')?.replace(' ', '_')
                ?: return null
            return when (key) {
                "free", "free_authorized", "gratuito", "gratuito_autorizado" -> FREE_AUTHORIZED
                "homebrew" -> HOMEBREW
                "open_source", "opensource", "codigo_abierto" -> OPEN_SOURCE
                "public_domain", "dominio_publico" -> PUBLIC_DOMAIN
                "demo", "official_demo", "demo_oficial" -> OFFICIAL_DEMO
                "commercial", "comercial" -> COMMERCIAL
                "unknown", "desconocida", "" -> UNKNOWN
                else -> null
            }
        }
    }
}

/** Compatibilidad observada, nunca deducida de la ficha del proveedor. */
enum class CompatibilityStatus {
    COMPATIBLE, PARTIAL, INCOMPATIBLE, UNTESTED, UNKNOWN;

    companion object {
        fun from(raw: String?): CompatibilityStatus = when (
            raw?.trim()?.lowercase(Locale.ROOT)
        ) {
            "compatible" -> COMPATIBLE
            "partial", "parcial", "playable_with_limits" -> PARTIAL
            "incompatible", "no_compatible" -> INCOMPATIBLE
            "untested", "sin_probar", "pending" -> UNTESTED
            else -> UNKNOWN
        }
    }
}

enum class DownloadState { NOT_DOWNLOADED, PENDING, IN_PROGRESS, COMPLETED, FAILED }

enum class InstallState { NOT_INSTALLED, INSTALLED, FAILED }

/** Etiquetas de filtro del catálogo (ampliación §29). */
enum class GameTag {
    FREE_AUTHORIZED,
    HOMEBREW,
    OPEN_SOURCE,
    PUBLIC_DOMAIN,
    OFFICIAL_DEMO,
    COMMERCIAL_STORE,
    DOWNLOADED,
    COMPATIBLE,
    FAVORITE
}

enum class GameSort { RELEVANCE, NAME, YEAR, SIZE, POPULARITY }

/**
 * Registro normalizado del catálogo unificado (ampliación §31).
 *
 * Solo se rellenan los campos que el proveedor declara; el resto queda vacío o
 * en `UNKNOWN`. `downloadUrl` solo se considera autorizada si la licencia es
 * libre y la URL es HTTPS: BYNEX no distribuye contenido sin permiso.
 */
data class GameEntry(
    val id: String,
    val name: String,
    val system: RetroSystem? = null,
    val description: String = "",
    val genre: String = "",
    val developer: String = "",
    val year: Int? = null,
    val version: String = "",
    val language: String = "",
    val region: String = "",
    val category: String = "",
    val coverUrl: String = "",
    val screenshots: List<String> = emptyList(),
    val sizeBytes: Long? = null,
    val format: String = "",
    val license: GameLicense = GameLicense.UNKNOWN,
    val providerId: String = "",
    val officialUrl: String = "",
    val downloadUrl: String = "",
    val sha256: String = "",
    val recommendedCore: String = system?.core ?: "",
    val emulatorId: String = "",
    val compatibility: CompatibilityStatus = CompatibilityStatus.UNTESTED,
    val downloadState: DownloadState = DownloadState.NOT_DOWNLOADED,
    val installState: InstallState = InstallState.NOT_INSTALLED,
    val localPath: String = "",
    val popularity: Int? = null
) {
    val normalizedName: String get() = GameCatalog.normalizeName(name)

    /** true solo con licencia libre y URL HTTPS declarada. */
    val downloadAuthorized: Boolean
        get() = license.freeAuthorized && downloadUrl.startsWith("https://")

    /** Fusión de dos registros del mismo juego: conserva lo verificable. */
    fun mergeWith(other: GameEntry): GameEntry = copy(
        name = name.ifBlank { other.name },
        system = system ?: other.system,
        description = longer(description, other.description),
        genre = genre.ifBlank { other.genre },
        developer = developer.ifBlank { other.developer },
        year = year ?: other.year,
        version = version.ifBlank { other.version },
        language = language.ifBlank { other.language },
        region = region.ifBlank { other.region },
        category = category.ifBlank { other.category },
        coverUrl = coverUrl.ifBlank { other.coverUrl },
        screenshots = (screenshots + other.screenshots).distinct(),
        sizeBytes = sizeBytes ?: other.sizeBytes,
        format = format.ifBlank { other.format },
        license = if (license == GameLicense.UNKNOWN) other.license else license,
        officialUrl = officialUrl.ifBlank { other.officialUrl },
        downloadUrl = if (downloadAuthorized) downloadUrl else other.downloadUrl,
        sha256 = sha256.ifBlank { other.sha256 },
        recommendedCore = recommendedCore.ifBlank { other.recommendedCore },
        emulatorId = emulatorId.ifBlank { other.emulatorId },
        compatibility = mergeCompatibility(compatibility, other.compatibility),
        downloadState = if (downloadState == DownloadState.NOT_DOWNLOADED) other.downloadState else downloadState,
        installState = if (installState == InstallState.NOT_INSTALLED) other.installState else installState,
        localPath = localPath.ifBlank { other.localPath },
        popularity = popularity ?: other.popularity
    )

    private fun longer(a: String, b: String): String = if (b.length > a.length) b else a

    private fun mergeCompatibility(a: CompatibilityStatus, b: CompatibilityStatus): CompatibilityStatus {
        val ranked = listOf(
            CompatibilityStatus.COMPATIBLE,
            CompatibilityStatus.PARTIAL,
            CompatibilityStatus.INCOMPATIBLE,
            CompatibilityStatus.UNTESTED,
            CompatibilityStatus.UNKNOWN
        )
        return if (ranked.indexOf(a) <= ranked.indexOf(b)) a else b
    }
}

/** Consulta del buscador centralizado (ampliación §29). */
data class GameQuery(
    val text: String = "",
    val system: RetroSystem? = null,
    val genre: String = "",
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val developer: String = "",
    val category: String = "",
    val language: String = "",
    val region: String = "",
    val maxSizeBytes: Long? = null,
    val license: GameLicense? = null,
    val compatibility: CompatibilityStatus? = null,
    val tags: Set<GameTag> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val sort: GameSort = GameSort.RELEVANCE
)

/** Página de resultados; `page` empieza en 1. */
data class PageRequest(val page: Int = 1, val pageSize: Int = 20) {
    init {
        require(page >= 1) { "la página empieza en 1" }
    }

    val size: Int get() = pageSize.coerceIn(1, MAX_PAGE_SIZE)

    companion object {
        const val MAX_PAGE_SIZE = 200
    }
}

data class GamePage(
    val items: List<GameEntry>,
    val page: Int,
    val pageSize: Int,
    val total: Int
) {
    val pages: Int get() = if (total == 0) 0 else (total + pageSize - 1) / pageSize
    val hasNext: Boolean get() = page < pages
}

/**
 * Catálogo unificado: normalización, deduplicación, consulta y paginación.
 * Todo es lógica pura sobre memoria para poder probarse en la JVM.
 */
object GameCatalog {

    /**
     * Normaliza un nombre para comparar y deduplicar: sin acentos, sin
     * mayúsculas, sin etiquetas de región/revisión entre paréntesis o corchetes
     * y con separadores colapsados.
     */
    fun normalizeName(raw: String): String {
        val withoutMarks = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        val withoutTags = withoutMarks
            .replace(Regex("\\([^)]*\\)"), " ")
            .replace(Regex("\\[[^]]*]"), " ")
        return withoutTags.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    /**
     * Sufijo de versión al final del nombre: `-1.1`, `_1.2.3` o ` v1.1`.
     * Se aplica sobre el nombre crudo, antes de normalizar, para no confundir
     * un título como «Final Fantasy 7» con una versión.
     */
    private val TRAILING_VERSION = Regex(
        "(?i)\\s*(?:[-_ ]v\\d+(?:\\.\\d+)*|[-_ ]\\d+(?:\\.\\d+)+)$"
    )

    /** Clave de deduplicación: sistema + nombre sin etiquetas ni versión. */
    private fun nameKey(game: GameEntry): String =
        "${game.system?.folder ?: "?"}|${normalizeName(TRAILING_VERSION.replace(game.name, ""))}"

    /**
     * Une resultados de varios proveedores evitando duplicados por
     * identificador, hash SHA-256 o sistema + nombre normalizado.
     */
    fun mergeAll(entries: List<GameEntry>): List<GameEntry> {
        val merged = mutableListOf<GameEntry>()
        val byId = HashMap<String, Int>()
        val byHash = HashMap<String, Int>()
        val byName = HashMap<String, Int>()

        for (game in entries) {
            val index = byId[game.id]
                ?: game.sha256.takeIf { it.isNotBlank() }?.let { byHash[it] }
                ?: byName[nameKey(game)]
            if (index == null) {
                merged += game
                val i = merged.lastIndex
                byId[game.id] = i
                if (game.sha256.isNotBlank()) byHash[game.sha256] = i
                byName[nameKey(game)] = i
            } else {
                val union = merged[index].mergeWith(game)
                merged[index] = union
                byId[union.id] = index
                byId[game.id] = index
                if (union.sha256.isNotBlank()) byHash[union.sha256] = index
                byName[nameKey(union)] = index
                byName[nameKey(game)] = index
            }
        }
        return merged
    }

    /** Etiquetas efectivas de un registro, incluidas las dinámicas. */
    fun tagsOf(game: GameEntry, favorites: Set<String> = emptySet()): Set<GameTag> = buildSet {
        when (game.license) {
            GameLicense.HOMEBREW -> add(GameTag.HOMEBREW)
            GameLicense.OPEN_SOURCE -> add(GameTag.OPEN_SOURCE)
            GameLicense.PUBLIC_DOMAIN -> add(GameTag.PUBLIC_DOMAIN)
            GameLicense.OFFICIAL_DEMO -> add(GameTag.OFFICIAL_DEMO)
            else -> Unit
        }
        if (game.downloadAuthorized) add(GameTag.FREE_AUTHORIZED)
        if (game.license == GameLicense.COMMERCIAL && game.officialUrl.isNotBlank()) {
            add(GameTag.COMMERCIAL_STORE)
        }
        if (game.downloadState == DownloadState.COMPLETED) add(GameTag.DOWNLOADED)
        if (game.compatibility == CompatibilityStatus.COMPATIBLE) add(GameTag.COMPATIBLE)
        if (game.id in favorites || (game.localPath.isNotBlank() && game.localPath in favorites)) {
            add(GameTag.FAVORITE)
        }
    }

    fun matches(game: GameEntry, query: GameQuery): Boolean {
        val needle = query.text.trim()
        if (needle.isNotEmpty()) {
            val n = normalizeName(needle)
            val haystacks = listOf(
                game.normalizedName,
                normalizeName(game.developer),
                normalizeName(game.genre),
                normalizeName(game.category),
                normalizeName(game.description)
            )
            if (n.isNotEmpty() && haystacks.none { it.contains(n) }) return false
        }
        if (query.system != null && game.system != query.system) return false
        if (query.genre.isNotBlank() && !game.genre.contains(query.genre.trim(), ignoreCase = true)) return false
        if (query.developer.isNotBlank() &&
            !game.developer.contains(query.developer.trim(), ignoreCase = true)
        ) return false
        if (query.category.isNotBlank() &&
            !game.category.contains(query.category.trim(), ignoreCase = true)
        ) return false
        if (query.language.isNotBlank() &&
            !game.language.contains(query.language.trim(), ignoreCase = true)
        ) return false
        if (query.region.isNotBlank() && !game.region.contains(query.region.trim(), ignoreCase = true)) return false
        if (query.yearFrom != null && (game.year ?: return false) < query.yearFrom) return false
        if (query.yearTo != null && (game.year ?: return false) > query.yearTo) return false
        if (query.maxSizeBytes != null && (game.sizeBytes ?: return false) > query.maxSizeBytes) return false
        if (query.license != null && game.license != query.license) return false
        if (query.compatibility != null && game.compatibility != query.compatibility) return false
        val tags = tagsOf(game, query.favorites)
        return query.tags.all { it in tags }
    }

    /** Todos los resultados que cumplen la consulta, ya ordenados. */
    fun queryAll(entries: List<GameEntry>, query: GameQuery): List<GameEntry> {
        val filtered = entries.filter { matches(it, query) }
        return sort(filtered, query)
    }

    /** Búsqueda paginada (ampliación §29). */
    fun query(
        entries: List<GameEntry>,
        query: GameQuery,
        page: PageRequest = PageRequest()
    ): GamePage {
        val all = queryAll(entries, query)
        val from = (page.page - 1) * page.size
        val items = if (from >= all.size) emptyList() else all.subList(from, minOf(from + page.size, all.size))
        return GamePage(items = items.toList(), page = page.page, pageSize = page.size, total = all.size)
    }

    private fun sort(entries: List<GameEntry>, query: GameQuery): List<GameEntry> {
        val needle = normalizeName(query.text)
        val comparator: Comparator<GameEntry> = when (query.sort) {
            GameSort.NAME -> compareBy { it.normalizedName }
            GameSort.YEAR -> compareBy<GameEntry> { it.year ?: Int.MAX_VALUE }.thenBy { it.normalizedName }
            GameSort.SIZE -> compareBy<GameEntry> { it.sizeBytes ?: Long.MAX_VALUE }.thenBy { it.normalizedName }
            GameSort.POPULARITY ->
                compareByDescending<GameEntry> { it.popularity ?: Int.MIN_VALUE }.thenBy { it.normalizedName }
            GameSort.RELEVANCE -> compareBy<GameEntry> { relevance(it, needle) }
                .thenBy { it.normalizedName }
        }
        return entries.sortedWith(comparator)
    }

    private fun relevance(game: GameEntry, needle: String): Int {
        if (needle.isEmpty()) return 0
        return when {
            game.normalizedName == needle -> 0
            game.normalizedName.startsWith(needle) -> 1
            game.normalizedName.contains(needle) -> 2
            else -> 3
        }
    }
}
