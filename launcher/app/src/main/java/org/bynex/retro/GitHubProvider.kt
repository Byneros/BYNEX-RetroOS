package org.bynex.retro

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Error HTTP con su código, para distinguir 404 de 403/429 sin adivinar. */
class HttpStatusException(val code: Int, message: String) : IOException(message)

/**
 * Transporte de solo lectura para catálogos JSON públicos.
 *
 * Es una interfaz aparte de [DownloadTransport] a propósito: aquí se pide texto
 * corto (una ficha, una lista de versiones), no un archivo grande con reanudación.
 * Se inyecta para poder probar el proveedor en la JVM sin red.
 */
fun interface CatalogTransport {
    /** Cuerpo de la URL; lanza `IOException` si no se puede leer. */
    fun get(url: String): String
}

/**
 * Implementación con `HttpURLConnection`: solo HTTPS, tiempo de espera acotado y
 * un tope de bytes por respuesta. Sin tope, un servidor hostil podría agotar la
 * memoria del teléfono con una respuesta "JSON" enorme.
 */
class HttpCatalogTransport(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
    private val maxBytes: Int = 512 * 1024
) : CatalogTransport {

    override fun get(url: String): String {
        if (!url.startsWith("https://")) throw IOException("solo se acepta HTTPS: $url")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("X-GitHub-Api-Version", API_VERSION)
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
        }
        try {
            val status = connection.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                connection.errorStream?.close()
                throw HttpStatusException(status, "HTTP $status en $url")
            }
            val out = ByteArrayOutputStream()
            connection.inputStream.use { stream ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > maxBytes) {
                        throw IOException("respuesta mayor de $maxBytes bytes en $url")
                    }
                }
            }
            return out.toByteArray().toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val USER_AGENT = "BYNEX-Retro/1.0 (+https://github.com/)"
        const val API_VERSION = "2022-11-28"
    }
}

/**
 * Presupuesto de peticiones por ventana deslizante.
 *
 * GitHub sin autenticar permite 60 peticiones por hora y por IP; con dos
 * peticiones por repositorio, un catálogo de 30 repositorios agota la ventana.
 * Agotarla aquí evita que el proveedor reciba 403 y pierda también lo que ya
 * tenía. El reloj se inyecta para probarlo sin esperar una hora.
 */
class RequestBudget(
    val maxRequests: Int,
    val windowSeconds: Int,
    private val clock: () -> Long = System::currentTimeMillis
) {
    init {
        require(maxRequests > 0) { "maxRequests debe ser positivo" }
        require(windowSeconds > 0) { "windowSeconds debe ser positivo" }
    }

    private var windowStart = 0L
    private var used = 0

    fun tryAcquire(): Boolean {
        val now = clock()
        val windowMs = windowSeconds * 1000L
        if (windowStart == 0L || now - windowStart >= windowMs) {
            windowStart = now
            used = 0
        }
        if (used >= maxRequests) return false
        used++
        return true
    }

    fun remaining(): Int {
        val now = clock()
        if (windowStart == 0L || now - windowStart >= windowSeconds * 1000L) return maxRequests
        return (maxRequests - used).coerceAtLeast(0)
    }
}

/** Repositorio declarado por el operador; `system` solo hace falta si la extensión es ambigua. */
data class GitHubRepoSpec(val owner: String, val name: String, val system: RetroSystem? = null) {

    val slug: String get() = "$owner/$name"

    override fun toString(): String = slug

    companion object {
        private val OWNER = Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$")
        private val REPO = Regex("^[A-Za-z0-9._-]{1,100}$")

        /** Acepta `owner/repo` o una URL de `github.com`; null si no es válido. */
        fun parse(raw: String, system: RetroSystem? = null): GitHubRepoSpec? {
            val cleaned = raw.trim()
                .removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removeSuffix("/")
            val parts = cleaned.split('/')
            if (parts.size != 2) return null
            val owner = parts[0]
            val name = parts[1]
            if (!OWNER.matches(owner) || !REPO.matches(name)) return null
            if (name == "." || name == "..") return null
            return GitHubRepoSpec(owner, name, system)
        }
    }
}

/**
 * Lectura de la API REST de GitHub (ampliación §30).
 *
 * Solo mapea lo que la respuesta declara: la licencia SPDX del repositorio, la
 * última versión publicada y sus assets. No deduce el sistema de una ROM por su
 * nombre comercial ni inventa hashes: si el asset no trae `digest`, se publica
 * como referencia sin descarga.
 */
object GitHubApi {

    const val API = "https://api.github.com"

    /** Licencias SPDX que permiten redistribuir los archivos del repositorio. */
    private val PUBLIC_DOMAIN_LICENSES = setOf("cc0-1.0", "unlicense", "wtfpl")
    private val OPEN_SOURCE_LICENSES = setOf(
        "mit", "apache-2.0", "gpl-2.0", "gpl-3.0", "lgpl-2.1", "lgpl-3.0",
        "agpl-3.0", "mpl-2.0", "bsd-2-clause", "bsd-3-clause", "isc", "zlib",
        "bsl-1.0", "cc-by-4.0", "cc-by-sa-4.0", "artistic-2.0", "epl-2.0"
    )

    private val SHA256_DIGEST = Regex("^sha256:([0-9a-fA-F]{64})$")

    data class Repo(
        val fullName: String,
        val htmlUrl: String,
        val description: String,
        val spdx: String,
        val topics: List<String>
    )

    data class Asset(
        val name: String,
        val url: String,
        val size: Long,
        val sha256: String
    )

    data class Release(
        val tag: String,
        val name: String,
        val url: String,
        val year: Int?,
        val draft: Boolean,
        val prerelease: Boolean,
        val assets: List<Asset>
    )

    fun repoUrl(spec: GitHubRepoSpec): String = "$API/repos/${spec.owner}/${spec.name}"

    fun releasesUrl(spec: GitHubRepoSpec): String = "${repoUrl(spec)}/releases?per_page=20"

    /** Ficha del repositorio; null si la respuesta no tiene el formato esperado. */
    fun parseRepo(json: String): Repo? {
        val map = parseObject(json) ?: return null
        val fullName = text(map["full_name"]).trim()
        if (fullName.isEmpty()) return null
        val license = map["license"] as? Map<*, *>
        return Repo(
            fullName = fullName,
            htmlUrl = text(map["html_url"]),
            description = text(map["description"]).trim(),
            spdx = text(license?.get("spdx_id")).trim(),
            topics = (map["topics"] as? List<*>)
                ?.mapNotNull { (it as? String)?.takeIf { topic -> topic.isNotBlank() } }
                .orEmpty()
        )
    }

    /** Lista de versiones; null si la respuesta no es un array de objetos. */
    fun parseReleases(json: String): List<Release>? {
        val items = runCatching { MiniJson.parse(json) }.getOrNull() as? List<*> ?: return null
        return items.mapNotNull { raw ->
            val map = raw as? Map<*, *> ?: return@mapNotNull null
            val tag = text(map["tag_name"]).trim()
            if (tag.isEmpty()) return@mapNotNull null
            Release(
                tag = tag,
                name = text(map["name"]).trim(),
                url = text(map["html_url"]),
                year = text(map["published_at"]).take(4).toIntOrNull()?.takeIf { it in 1970..2100 },
                draft = map["draft"] == true,
                prerelease = map["prerelease"] == true,
                assets = (map["assets"] as? List<*>).orEmpty().mapNotNull { it.asset() }
            )
        }
    }

    private fun Any?.asset(): Asset? {
        val map = this as? Map<*, *> ?: return null
        val name = text(map["name"]).trim()
        if (name.isEmpty()) return null
        val digest = text(map["digest"]).trim()
        val sha = SHA256_DIGEST.find(digest)?.groupValues?.get(1)?.lowercase(Locale.ROOT).orEmpty()
        return Asset(
            name = name,
            url = text(map["browser_download_url"]).trim(),
            size = (map["size"] as? Number)?.toLong() ?: 0L,
            sha256 = sha
        )
    }

    /** Versión publicada más reciente: primero estable, luego cualquier no borrador. */
    fun latestRelease(releases: List<Release>): Release? =
        releases.firstOrNull { !it.draft && !it.prerelease }
            ?: releases.firstOrNull { !it.draft }

    /** Licencia declarada → licencia del catálogo; null si no autoriza distribuir. */
    fun licenseOf(spdx: String?): GameLicense? = when (val key = spdx?.trim()?.lowercase(Locale.ROOT)) {
        null, "", "noassertion", "other", "proprietary" -> null
        in PUBLIC_DOMAIN_LICENSES -> GameLicense.PUBLIC_DOMAIN
        in OPEN_SOURCE_LICENSES -> GameLicense.OPEN_SOURCE
        else -> null
    }

    /**
     * Juegos de una versión. Solo assets con extensión de ROM y URL HTTPS; si el
     * repositorio no declara una licencia libre, no se publica nada.
     */
    fun entries(
        repo: Repo,
        release: Release?,
        spec: GitHubRepoSpec,
        providerId: String
    ): List<GameEntry> {
        val license = licenseOf(repo.spdx) ?: return emptyList()
        val target = release ?: return emptyList()
        return target.assets.mapNotNull { asset ->
            val extension = asset.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
            if (extension.isEmpty()) return@mapNotNull null
            val system = resolveSystem(extension, spec.system) ?: return@mapNotNull null
            if (!asset.url.startsWith("https://")) return@mapNotNull null
            val stem = asset.name.substringBeforeLast('.').replace('_', ' ').trim()
            if (stem.isEmpty()) return@mapNotNull null
            GameEntry(
                id = "gh:${repo.fullName.lowercase(Locale.ROOT)}/${target.tag}/${asset.name}",
                name = stem,
                system = system,
                description = repo.description,
                genre = repo.topics.firstOrNull().orEmpty(),
                developer = repo.fullName.substringBefore('/'),
                year = target.year,
                version = target.tag.removePrefix("v").removePrefix("V"),
                format = extension,
                sizeBytes = asset.size.takeIf { it > 0 },
                license = license,
                providerId = providerId,
                officialUrl = target.url.ifBlank { repo.htmlUrl },
                // Sin digest publicado el archivo no se puede verificar, así que
                // se ofrece como referencia y no como descarga.
                downloadUrl = if (asset.sha256.isNotBlank()) asset.url else "",
                sha256 = asset.sha256,
                recommendedCore = system.core,
                compatibility = CompatibilityStatus.UNTESTED
            )
        }
    }

    /**
     * Sistema del asset. `chd`, `iso` y `bin` pertenecen a varios sistemas, así
     * que sin declaración explícita se descartan en lugar de adivinar.
     */
    fun resolveSystem(extension: String, declared: RetroSystem?): RetroSystem? {
        if (declared != null) return declared.takeIf { extension in it.extensions }
        val matches = RetroSystem.entries.filter { extension in it.extensions }
        return matches.singleOrNull()
    }

    private fun parseObject(json: String): Map<*, *>? =
        runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *>

    private fun text(value: Any?): String = when (value) {
        is String -> value
        is Number -> value.toString()
        is Boolean -> value.toString()
        else -> ""
    }
}

/**
 * Proveedor en línea de GitHub Releases (GC-5).
 *
 * Un repositorio solo se consulta si el operador lo declaró en
 * `assets/providers.json` tras comprobar que su licencia cubre los ROM. El
 * proveedor no busca repositorios por su cuenta ni sigue enlaces de terceros:
 * hace dos peticiones por repositorio (ficha y versiones) y solo publica
 * assets con extensión de ROM, URL HTTPS y, para descarga, digest SHA-256.
 */
class GitHubCatalogProvider(
    private val transport: CatalogTransport,
    val specs: List<GitHubRepoSpec>,
    override val info: ProviderInfo = defaultInfo(specs.size),
    private val budget: RequestBudget = RequestBudget(RATE_LIMIT.maxRequests, RATE_LIMIT.windowSeconds)
) : GameProvider {

    override fun search(query: GameQuery): ProviderResult {
        val games = mutableListOf<GameEntry>()
        val failures = mutableListOf<ProviderError>()

        for (spec in specs) {
            if (!budget.tryAcquire()) {
                failures += ProviderError(
                    ProviderErrorCode.RATE_LIMITED,
                    "límite de peticiones agotado antes de ${spec.slug}"
                )
                break
            }
            val repo = try {
                val json = transport.get(GitHubApi.repoUrl(spec))
                GitHubApi.parseRepo(json)
                    ?: throw IOException("respuesta sin 'full_name' para ${spec.slug}")
            } catch (e: Exception) {
                failures += failureFor(spec, e)
                continue
            }

            if (GitHubApi.licenseOf(repo.spdx) == null) {
                val declared = repo.spdx.ifBlank { "sin declarar" }
                failures += ProviderError(
                    ProviderErrorCode.UNAUTHORIZED,
                    "${spec.slug}: licencia '$declared' no autoriza distribuir"
                )
                continue
            }

            if (!budget.tryAcquire()) {
                failures += ProviderError(
                    ProviderErrorCode.RATE_LIMITED,
                    "límite de peticiones agotado antes de las versiones de ${spec.slug}"
                )
                break
            }
            val releases = try {
                transport.get(GitHubApi.releasesUrl(spec))
                    .let { GitHubApi.parseReleases(it) }
                    ?: throw IOException("respuesta de versiones inválida para ${spec.slug}")
            } catch (e: Exception) {
                failures += failureFor(spec, e)
                continue
            }

            games += GitHubApi.entries(repo, GitHubApi.latestRelease(releases), spec, info.id)
        }

        val usable = GameCatalog.queryAll(games, query)
        // Un repositorio caído no oculta los demás: el error solo ocupa el
        // primer plano cuando no quedó ningún juego del que servir.
        return if (games.isEmpty() && failures.isNotEmpty()) {
            ProviderResult(error = failures.first(), failures = failures.drop(1))
        } else {
            ProviderResult(games = usable, failures = failures)
        }
    }

    override fun details(gameId: String): ProviderResult {
        val result = search(GameQuery())
        if (result.error != null) return result
        val game = result.games.firstOrNull { it.id == gameId }
        return if (game == null) {
            ProviderResult(
                error = ProviderError(ProviderErrorCode.INVALID_RESPONSE, "juego no encontrado"),
                failures = result.failures
            )
        } else {
            ProviderResult(games = listOf(game), failures = result.failures)
        }
    }

    private fun failureFor(spec: GitHubRepoSpec, error: Exception): ProviderError {
        val message = error.message ?: error.javaClass.simpleName
        return when {
            error is HttpStatusException && (error.code == 403 || error.code == 429) ->
                ProviderError(ProviderErrorCode.RATE_LIMITED, "${spec.slug}: $message")
            error is HttpStatusException && error.code == 404 ->
                ProviderError(ProviderErrorCode.INVALID_RESPONSE, "${spec.slug}: no existe")
            error is HttpStatusException ->
                ProviderError(ProviderErrorCode.INVALID_RESPONSE, "${spec.slug}: $message")
            else -> ProviderError(ProviderErrorCode.NETWORK, "${spec.slug}: $message")
        }
    }

    companion object {
        const val PROVIDER_ID = "github-homebrew"

        val RATE_LIMIT = RateLimit(maxRequests = 60, windowSeconds = 3600)

        fun defaultInfo(repoCount: Int): ProviderInfo = ProviderInfo(
            id = PROVIDER_ID,
            name = "Homebrew en GitHub",
            officialUrl = "https://docs.github.com/en/rest/releases/releases",
            status = if (repoCount > 0) ProviderStatus.AVAILABLE else ProviderStatus.UNVERIFIED,
            systems = RetroSystem.entries.toSet(),
            license = "licencia SPDX de cada repositorio; el operador confirma que cubre los ROM",
            rateLimit = RATE_LIMIT,
            requiresNetwork = true
        )
    }
}

/**
 * Lista de repositorios que el operador declara en `assets/providers.json`:
 *
 *     {
 *       "github": [
 *         { "repo": "propietario/nombre", "system": "nes" }
 *       ]
 *     }
 *
 * Cada entrada puede ser también la cadena `"propietario/nombre"`.
 */
object GitHubProviderConfig {

    /** Nombre del asset que activa el proveedor; el APK no lo incluye. */
    const val ASSET_NAME = "providers.json"

    private const val MISSING = "No hay assets/providers.json en este APK. Sin ese archivo " +
        "el Game Center solo usa las ROMs del dispositivo y, si existe, " +
        "assets/catalog.json; no consulta Internet.\n\nPara habilitar el proveedor de " +
        "GitHub, copia app/src/main/assets/providers.example.json como providers.json y " +
        "declara solo repositorios cuya licencia cubra sus ROM."

    private const val HOWTO = "El archivo se cambia al compilar: el APK no incluye " +
        "providers.json a propósito y el teléfono no lo puede editar. Cada repositorio se " +
        "consulta por HTTPS con 60 peticiones por hora como máximo; la ficha y las " +
        "versiones deben declarar una licencia SPDX que autorice distribuir y solo se " +
        "ofrecen descargas con digest SHA-256."

    data class Parsed(val specs: List<GitHubRepoSpec>, val errors: List<String>)

    /** Resumen que muestra Ajustes; el texto vive aquí para probarlo en JVM. */
    data class Summary(
        val present: Boolean,
        val specs: List<GitHubRepoSpec>,
        val errors: List<String>
    ) {
        val isValid: Boolean get() = present && errors.isEmpty()

        fun text(): String = buildString {
            if (!present) {
                append(MISSING)
                return@buildString
            }
            appendLine("Repositorios de GitHub declarados: ${specs.size}")
            specs.forEach { spec ->
                val system = spec.system
                    ?.let { " — sistema ${it.label}" }
                    ?: " — sistema según la extensión"
                appendLine("• ${spec.slug}$system")
            }
            appendLine()
            if (errors.isEmpty()) {
                appendLine("providers.json es válido.")
            } else {
                appendLine("Errores en providers.json: ${errors.size}")
                errors.forEach { appendLine("• $it") }
            }
            appendLine()
            append(HOWTO)
        }
    }

    fun summarize(json: String?): Summary {
        if (json.isNullOrBlank()) return Summary(false, emptyList(), emptyList())
        val parsed = parse(json)
        return Summary(true, parsed.specs, parsed.errors)
    }

    fun parse(json: String): Parsed {
        val root = runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *>
            ?: return Parsed(emptyList(), listOf("providers.json debe ser un objeto JSON"))
        val raw = root["github"] as? List<*>
            ?: return Parsed(emptyList(), emptyList())
        val specs = mutableListOf<GitHubRepoSpec>()
        // Se registra todo repositorio legible, aunque su sistema sea inválido: así un
        // duplicado se informa junto al otro defecto y no se pierde la pista.
        val seen = mutableListOf<GitHubRepoSpec>()
        val errors = mutableListOf<String>()

        raw.forEachIndexed { position, item ->
            val slug: String
            var system: RetroSystem? = null
            var systemValid = true
            when (item) {
                is String -> slug = item
                is Map<*, *> -> {
                    slug = item["repo"] as? String ?: ""
                    val systemRaw = (item["system"] as? String).orEmpty()
                    if (systemRaw.isNotBlank()) {
                        system = RetroSystem.entries.firstOrNull { it.folder == systemRaw.trim().lowercase(Locale.ROOT) }
                        if (system == null) {
                            errors += "github[$position]: sistema desconocido '$systemRaw'"
                            systemValid = false
                        }
                    }
                }
                else -> {
                    errors += "github[$position]: no es cadena ni objeto"
                    return@forEachIndexed
                }
            }
            val spec = GitHubRepoSpec.parse(slug, system)
            if (spec == null) {
                errors += "github[$position]: repositorio inválido '$slug'"
            } else if (seen.any { it.owner.equals(spec.owner, true) && it.name.equals(spec.name, true) }) {
                errors += "github[$position]: repositorio repetido '${spec.slug}'"
            } else {
                seen += spec
                if (systemValid) specs += spec
            }
        }
        return Parsed(specs, errors)
    }
}
