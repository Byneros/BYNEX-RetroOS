package org.bynex.retro

import java.io.File

/** Estado declarado de un proveedor; nunca se deduce de que la URL responda. */
enum class ProviderStatus { AVAILABLE, UNAVAILABLE, UNVERIFIED, DISABLED }

/** Límite de peticiones que el proveedor declara respetar. */
data class RateLimit(val maxRequests: Int, val windowSeconds: Int) {
    init {
        require(maxRequests > 0) { "maxRequests debe ser positivo" }
        require(windowSeconds > 0) { "windowSeconds debe ser positivo" }
    }
}

/**
 * Ficha de un proveedor (ampliación §30). `officialUrl` puede estar vacía solo
 * cuando el proveedor no publica catálogo en Internet (por ejemplo, archivos
 * locales del usuario); en ese caso el estado no puede ser AVAILABLE en línea.
 */
data class ProviderInfo(
    val id: String,
    val name: String,
    val officialUrl: String,
    val status: ProviderStatus,
    val systems: Set<RetroSystem>,
    val license: String,
    val rateLimit: RateLimit? = null,
    val requiresNetwork: Boolean = false
)

enum class ProviderErrorCode {
    /** El proveedor existe pero no está configurado en este dispositivo. */
    NOT_CONFIGURED,

    /** Fallo de conexión o tiempo de espera. */
    NETWORK,

    /** Se alcanzó el límite de peticiones declarado. */
    RATE_LIMITED,

    /** La respuesta no tiene el formato esperado. */
    INVALID_RESPONSE,

    /** Falta permiso, licencia o acceso al origen. */
    UNAUTHORIZED,

    /** El proveedor está deshabilitado por el usuario. */
    DISABLED
}

data class ProviderError(val code: ProviderErrorCode, val message: String)

/**
 * Resultado de una búsqueda o consulta de detalles.
 *
 * `error` significa que no hay nada que usar. `failures` son fallos por fuente
 * (un repositorio caído, una licencia que no autoriza) mientras otros sí
 * respondieron: se informan sin ocultar los resultados que sí llegaron.
 */
data class ProviderResult(
    val games: List<GameEntry> = emptyList(),
    val error: ProviderError? = null,
    val failures: List<ProviderError> = emptyList()
)

/**
 * Contrato de un proveedor de videojuegos (ampliación §30).
 *
 * Un proveedor solo puede devolver registros cuya licencia y URL de descarga
 * autorizada conozca. No inventa metadatos ni sirve contenido sin permiso.
 */
interface GameProvider {
    val info: ProviderInfo

    /** Juegos que cumplen la consulta, sin paginar; el catálogo pagina. */
    fun search(query: GameQuery = GameQuery()): ProviderResult

    /** Detalle de un identificador propio del proveedor. */
    fun details(gameId: String): ProviderResult
}

/**
 * Proveedor local: los archivos que el usuario ya tiene en `BYNEX/ROMs`.
 *
 * No declara licencia (no puede conocerla) ni URL de descarga; solo describe lo
 * que existe en disco. La compatibilidad queda en `UNTESTED` a propósito.
 */
class LocalRomProvider(
    private val root: File,
    override val info: ProviderInfo = defaultInfo(),
    private val scan: (File) -> ScanResult = { RomScanner.scanDetailed(it) }
) : GameProvider {

    override fun search(query: GameQuery): ProviderResult {
        val result = runCatching { scan(root) }.getOrElse { failure ->
            return ProviderResult(
                error = ProviderError(
                    ProviderErrorCode.INVALID_RESPONSE,
                    "no se pudo escanear la biblioteca: ${failure.message ?: failure.javaClass.simpleName}"
                )
            )
        }
        if (result.diagnostics.status == ScanStatus.ROOT_UNREADABLE) {
            return ProviderResult(
                error = ProviderError(
                    ProviderErrorCode.UNAUTHORIZED,
                    "sin acceso a la raíz configurada"
                )
            )
        }
        val games = result.roms.map { toEntry(it) }
        return ProviderResult(games = GameCatalog.queryAll(games, query))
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

    private fun toEntry(rom: Rom): GameEntry {
        val relative = runCatching {
            rom.file.absolutePath.removePrefix(root.absolutePath).trimStart(File.separatorChar, '/')
        }.getOrDefault(rom.file.name)
        // `Rom.title` sustituye los puntos por espacios, así que «Spacegulls-1.1»
        // llega como «Spacegulls 1 1». La versión se separa del nombre del archivo
        // original para no impedir la deduplicación con el catálogo.
        val stem = rom.file.nameWithoutExtension
        val versionMatch = VERSION_SUFFIX.find(stem)
        val name = versionMatch?.let {
            stem.removeRange(it.range)
                .replace('_', ' ')
                .replace('.', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
        }?.takeIf { it.isNotEmpty() } ?: rom.title
        return GameEntry(
            id = "local:${rom.system.folder}:$relative",
            name = name,
            system = rom.system,
            version = versionMatch?.groupValues?.get(1).orEmpty(),
            format = rom.file.extension.lowercase(),
            sizeBytes = runCatching { rom.file.length() }.getOrNull(),
            license = GameLicense.UNKNOWN,
            providerId = info.id,
            recommendedCore = rom.system.core,
            compatibility = CompatibilityStatus.UNTESTED,
            downloadState = DownloadState.NOT_DOWNLOADED,
            installState = InstallState.INSTALLED,
            localPath = rom.file.absolutePath
        )
    }

    companion object {
        /** Versión al final del nombre de archivo: `-1.1`, `_1.2.3` o ` v1.1`. */
        private val VERSION_SUFFIX = Regex("(?i)[-_ ]v?(\\d+(?:\\.\\d+)+)$")

        fun defaultInfo(): ProviderInfo = ProviderInfo(
            id = "local",
            name = "Archivos locales",
            officialUrl = "",
            status = ProviderStatus.AVAILABLE,
            systems = RetroSystem.entries.toSet(),
            license = "archivos aportados por el usuario; licencia no verificada",
            rateLimit = null,
            requiresNetwork = false
        )
    }
}

/** Resultado por proveedor, para que la UI muestre qué falló y por qué. */
data class ProviderSearch(val provider: ProviderInfo, val result: ProviderResult)

/** Resultado agregado de buscar en varios proveedores. */
data class CatalogSearchReport(
    val games: List<GameEntry>,
    val providers: List<ProviderSearch>
) {
    val errors: List<ProviderError>
        get() = providers.mapNotNull { it.result.error }
}

/**
 * Búsqueda agregada local + en línea (ampliación §29). Un proveedor caído no
 * oculta los resultados de los demás: el error viaja en el informe.
 */
object GameProviderRegistry {

    fun searchAll(
        providers: List<GameProvider>,
        query: GameQuery = GameQuery()
    ): CatalogSearchReport {
        val searches = mutableListOf<ProviderSearch>()
        val games = mutableListOf<GameEntry>()

        for (provider in providers) {
            if (provider.info.status == ProviderStatus.DISABLED) {
                searches += ProviderSearch(
                    provider.info,
                    ProviderResult(
                        error = ProviderError(ProviderErrorCode.DISABLED, "proveedor deshabilitado")
                    )
                )
                continue
            }
            val result = runCatching { provider.search(query) }.getOrElse { failure ->
                ProviderResult(
                    error = ProviderError(
                        ProviderErrorCode.INVALID_RESPONSE,
                        "fallo inesperado: ${failure.message ?: failure.javaClass.simpleName}"
                    )
                )
            }
            searches += ProviderSearch(provider.info, result)
            if (result.error == null) games += result.games
        }

        return CatalogSearchReport(GameCatalog.mergeAll(games), searches)
    }
}
