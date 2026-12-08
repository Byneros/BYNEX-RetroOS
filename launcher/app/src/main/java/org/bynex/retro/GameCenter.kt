package org.bynex.retro

import java.util.Locale

/** Acción principal que la interfaz puede ofrecer para un juego. */
enum class GameAction { PLAY, DOWNLOAD, OPEN_STORE }

/** Motivo por el que un juego no ofrece ninguna acción. */
enum class GameBlocker {
    /** No existe el archivo en el dispositivo y el proveedor no ofrece descarga. */
    NO_LOCAL_FILE,

    /** Declara licencia libre pero sin URL HTTPS con hash, así que no se descarga. */
    NO_AUTHORIZED_DOWNLOAD,

    /** Es comercial y no declara tienda oficial. */
    NO_OFFICIAL_STORE,

    /** El proveedor no publica ni archivo ni origen: solo se puede consultar. */
    NO_SOURCE
}

/** Campos del detalle; la pantalla decide el texto de cada etiqueta. */
enum class DetailKey {
    SYSTEM, LICENSE, DEVELOPER, YEAR, GENRE, VERSION, FORMAT, SIZE, PROVIDER, CORE, COMPATIBILITY, LOCAL_PATH, SOURCE_URL
}

data class DetailField(val key: DetailKey, val value: String)

/**
 * Fila del Game Center: el registro del catálogo más lo que la interfaz necesita
 * para decidir qué ofrecer. Es lógica pura para probarse en la JVM.
 */
data class GameCenterItem(
    val game: GameEntry,
    val action: GameAction?,
    val blocker: GameBlocker?,
    val favorite: Boolean
) {
    val installed: Boolean
        get() = game.localPath.isNotBlank() || game.installState == InstallState.INSTALLED
}

/** Error de un proveedor, ya asociado a su ficha. */
data class GameCenterNotice(
    val providerId: String,
    val providerName: String,
    val code: ProviderErrorCode
)

data class GameCenterPage(
    val items: List<GameCenterItem>,
    val page: Int,
    val pages: Int,
    val total: Int,
    val notices: List<GameCenterNotice>,
    val providerCount: Int,
    val filtered: Boolean
) {
    val hasPrevious: Boolean get() = page > 1
    val hasNext: Boolean get() = page < pages
    val isEmpty: Boolean get() = items.isEmpty()
}

/**
 * Modelo del Game Center (GC-6) sobre los proveedores ya existentes.
 *
 * No hace red ni toca Android: recibe el informe agregado de
 * [GameProviderRegistry], aplica la consulta de [GameCatalog] y devuelve filas,
 * paginación, avisos por proveedor y las acciones que la pantalla puede ofrecer.
 * Un juego comercial nunca es descargable; solo enlaza a su tienda oficial.
 */
object GameCenter {

    const val PAGE_SIZE = 20

    /** Acción disponible, o null si el juego solo se puede consultar. */
    fun actionFor(game: GameEntry): GameAction? = when {
        game.localPath.isNotBlank() || game.installState == InstallState.INSTALLED -> GameAction.PLAY
        game.downloadAuthorized -> GameAction.DOWNLOAD
        game.officialUrl.startsWith("https://") -> GameAction.OPEN_STORE
        else -> null
    }

    /** Por qué no hay acción; null cuando sí la hay. */
    fun blockerFor(game: GameEntry): GameBlocker? {
        if (actionFor(game) != null) return null
        return when {
            game.license == GameLicense.COMMERCIAL -> GameBlocker.NO_OFFICIAL_STORE
            game.license == GameLicense.UNKNOWN && game.downloadUrl.isBlank() -> GameBlocker.NO_SOURCE
            else -> GameBlocker.NO_AUTHORIZED_DOWNLOAD
        }
    }

    fun item(game: GameEntry, favorites: Set<String> = emptySet()): GameCenterItem = GameCenterItem(
        game = game,
        action = actionFor(game),
        blocker = blockerFor(game),
        favorite = game.id in favorites || (game.localPath.isNotBlank() && game.localPath in favorites)
    )

    /**
     * Página de resultados de un informe ya agregado. `query` se aplica en
     * memoria, así que escribir en el buscador no vuelve a escanear el disco.
     */
    fun page(
        report: CatalogSearchReport,
        query: GameQuery = GameQuery(),
        request: PageRequest = PageRequest(page = 1, pageSize = PAGE_SIZE),
        favorites: Set<String> = emptySet()
    ): GameCenterPage {
        val result = GameCatalog.query(report.games, query, request)
        return GameCenterPage(
            items = result.items.map { item(it, favorites) },
            page = result.page,
            pages = result.pages,
            total = result.total,
            notices = report.providers.flatMap { search ->
                val errors = listOfNotNull(search.result.error) + search.result.failures
                errors.map {
                    GameCenterNotice(search.provider.id, search.provider.name, it.code)
                }
            },
            providerCount = report.providers.size,
            filtered = query.text.isNotBlank() || query.system != null ||
                query.tags.isNotEmpty() || query.license != null
        )
    }

    /** Campos del detalle, solo con lo que el proveedor declaró. */
    fun detailFields(game: GameEntry): List<DetailField> = buildList {
        game.system?.let { add(DetailField(DetailKey.SYSTEM, it.label)) }
        add(DetailField(DetailKey.LICENSE, game.license.label))
        game.developer.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.DEVELOPER, it)) }
        game.year?.let { add(DetailField(DetailKey.YEAR, it.toString())) }
        game.genre.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.GENRE, it)) }
        game.version.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.VERSION, it)) }
        game.format.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.FORMAT, it)) }
        game.sizeBytes?.let { add(DetailField(DetailKey.SIZE, formatSize(it))) }
        game.providerId.takeIf { it.isNotBlank() }?.let {
            add(DetailField(DetailKey.PROVIDER, providerLabel(game)))
        }
        game.recommendedCore.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.CORE, it)) }
        // «sin probar» es el valor por defecto: no aporta nada al detalle.
        game.compatibility
            .takeIf { it != CompatibilityStatus.UNKNOWN && it != CompatibilityStatus.UNTESTED }
            ?.let {
            add(DetailField(DetailKey.COMPATIBILITY, compatibilityLabel(it)))
        }
        game.localPath.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.LOCAL_PATH, it)) }
        game.officialUrl.takeIf { it.isNotBlank() }?.let { add(DetailField(DetailKey.SOURCE_URL, it)) }
    }

    /** Texto legible del tamaño, con coma decimal como el resto de la app. */
    fun formatSize(bytes: Long): String {
        if (bytes < 0) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 0.1) {
            String.format(Locale.ROOT, "%.1f MB", mb).replace('.', ',')
        } else {
            "${bytes.coerceAtLeast(1)} B"
        }
    }

    private fun providerLabel(game: GameEntry): String = when (game.providerId) {
        LocalRomProvider.defaultInfo().id -> LocalRomProvider.defaultInfo().name
        else -> game.providerId
    }

    private fun compatibilityLabel(status: CompatibilityStatus): String = when (status) {
        CompatibilityStatus.COMPATIBLE -> "compatible"
        CompatibilityStatus.PARTIAL -> "parcial"
        CompatibilityStatus.INCOMPATIBLE -> "no compatible"
        CompatibilityStatus.UNTESTED -> "sin probar"
        CompatibilityStatus.UNKNOWN -> "desconocida"
    }
}
