package org.bynex.retro

/**
 * Puente entre la biblioteca de ROMs ya escaneada y el catálogo unificado GC-0.
 *
 * La UI sigue trabajando con [Rom] porque necesita la ruta para lanzar y para
 * favoritos; el catálogo aporta la normalización (acentos, etiquetas, versión),
 * los filtros y las etiquetas dinámicas. No se deduplica aquí a propósito: dos
 * archivos distintos deben seguir siendo lanzables por separado.
 */
object LibraryCatalog {

    /** Registro de catálogo de una ROM local; solo declara lo que existe en disco. */
    fun toEntry(rom: Rom): GameEntry = GameEntry(
        id = rom.file.absolutePath,
        name = rom.file.name,
        system = rom.system,
        category = rom.system.label,
        format = rom.file.extension.lowercase(),
        license = GameLicense.UNKNOWN,
        providerId = LocalRomProvider.defaultInfo().id,
        recommendedCore = rom.system.core,
        compatibility = CompatibilityStatus.UNTESTED,
        installState = InstallState.INSTALLED,
        localPath = rom.file.absolutePath
    )

    /**
     * Aplica búsqueda, sistema y favoritos con [GameCatalog] y después ordena
     * con [RomScanner.query], que es el orden que ya usa la pantalla
     * (nombre, sistema o recientes).
     */
    fun query(
        roms: List<Rom>,
        text: String = "",
        system: RetroSystem? = null,
        favoritesOnly: Boolean = false,
        favorites: Set<String> = emptySet(),
        sort: SortOrder = SortOrder.NAME,
        recentPaths: List<String> = emptyList()
    ): List<Rom> {
        if (roms.isEmpty()) return emptyList()
        val entries = roms.map(::toEntry)
        val matched = GameCatalog.queryAll(
            entries,
            GameQuery(
                text = text,
                system = system,
                tags = if (favoritesOnly) setOf(GameTag.FAVORITE) else emptySet(),
                favorites = favorites
            )
        ).mapTo(HashSet()) { it.id }
        val filtered = roms.filter { it.file.absolutePath in matched }
        return RomScanner.query(
            roms = filtered,
            text = "",
            sort = sort,
            recentPaths = recentPaths
        )
    }
}
