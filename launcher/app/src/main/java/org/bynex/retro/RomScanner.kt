package org.bynex.retro

import java.io.File

/**
 * Una ROM encontrada. `cover` es una carátula local opcional; `duplicate`
 * indica que otra ROM de la biblioteca tiene el mismo nombre y tamaño.
 */
data class Rom(
    val file: File,
    val system: RetroSystem,
    val cover: File? = null,
    val duplicate: Boolean = false
) {
    /** Título legible: nombre de archivo sin extensión, con separadores limpios. */
    val title: String
        get() = file.nameWithoutExtension
            .replace('_', ' ')
            .replace('.', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { file.name }
}

/**
 * Estado final de un escaneo. Existe para que la interfaz pueda decir *por qué*
 * la biblioteca está vacía en vez de mostrar un único mensaje genérico.
 */
enum class ScanStatus {
    /** No hay raíz configurada ni carpeta por defecto. */
    ROOT_NOT_CONFIGURED,

    /** La ruta configurada no existe. */
    ROOT_MISSING,

    /** La ruta existe pero es un archivo, no una carpeta. */
    ROOT_NOT_DIRECTORY,

    /** La carpeta existe pero el proceso no puede listarla (permisos). */
    ROOT_UNREADABLE,

    /** La raíz es legible pero no contiene carpetas de sistema conocidas. */
    NO_SYSTEM_FOLDERS,

    /** Hay carpetas de sistema pero ningún archivo admitido dentro. */
    EMPTY_LIBRARY,

    /** Se encontraron ROMs. */
    READY
}

/** Motivo por el que un archivo de la carpeta de ROMs no entró en la biblioteca. */
enum class RejectReason(val label: String) {
    HIDDEN("oculto"),
    NOT_A_FILE("no_es_archivo"),
    EXTENSION("extension_no_admitida"),
    OUTSIDE_ROOT("fuera_de_la_raiz"),
    CANONICAL_FAILED("ruta_no_resoluble"),
    LIMIT("limite_de_escaneo"),
    EMPTY_FILE("archivo_vacio"),
    EXECUTABLE("ejecutable_disfrazado"),
    SIGNATURE("firma_no_admitida"),
    MISSING_REFERENCE("referencia_ausente"),
    UNSAFE_REFERENCE("referencia_insegura"),
    VALIDATION("no_valido")
}

/** Archivo descartado. Solo se guardan nombres dentro de la carpeta de ROMs. */
data class RejectedFile(
    val name: String,
    val system: RetroSystem,
    val reason: RejectReason
)

/**
 * Diagnóstico de un escaneo. No contiene datos personales: solo la ruta raíz
 * configurada por el usuario, los sistemas encontrados y los nombres de los
 * archivos que están dentro de esas carpetas.
 */
data class ScanDiagnostics(
    val status: ScanStatus = ScanStatus.ROOT_NOT_CONFIGURED,
    val rootPath: String = "",
    val rootCanonicalPath: String = "",
    val rootExists: Boolean = false,
    val rootIsDirectory: Boolean = false,
    val rootReadable: Boolean = false,
    val systemsFound: List<RetroSystem> = emptyList(),
    val filesSeen: Int = 0,
    val accepted: Int = 0,
    val rejected: List<RejectedFile> = emptyList(),
    val inaccessible: List<String> = emptyList(),
    val truncated: Boolean = false,
    val durationMs: Long = 0,
    val error: String? = null
) {
    val rejectedByReason: Map<RejectReason, Int>
        get() = rejected.groupingBy { it.reason }.eachCount()

    /** true si el fallo es de acceso y el usuario puede corregirlo en Android. */
    val isPermissionProblem: Boolean
        get() = status == ScanStatus.ROOT_UNREADABLE
}

/** Resultado de un escaneo, con los problemas que el usuario debe conocer. */
data class ScanResult(
    val roms: List<Rom>,
    val inaccessible: List<File> = emptyList(),
    val duplicates: List<List<Rom>> = emptyList(),
    val truncated: Boolean = false,
    val diagnostics: ScanDiagnostics = ScanDiagnostics()
)

enum class SortOrder { NAME, SYSTEM, RECENT }

/**
 * Listado de directorios inyectable. El escáner real usa [File.listFiles]; las
 * pruebas JVM lo sustituyen para simular carpetas ilegibles y `listFiles()`
 * nulo, que no se pueden provocar de forma fiable en Windows o Linux.
 */
fun interface DirectoryLister {
    fun list(dir: File): Array<File>?
}

/**
 * Escaneo de la biblioteca: raíz/<carpeta de sistema>/[subcarpetas]/archivo.ext.
 *
 * Reglas de seguridad y previsibilidad:
 * - No sigue enlaces simbólicos fuera de la raíz (compara rutas canónicas).
 * - Ignora archivos y carpetas ocultos.
 * - `maxDepth` 0 = solo el primer nivel; 1 o 2 permiten subcarpetas.
 * - Limita el número de entradas para no bloquear el hilo de escaneo.
 * - Nunca falla en silencio: cada motivo se expone en [ScanDiagnostics].
 */
object RomScanner {
    private const val MAX_FILES = 5000
    private const val MAX_DIRS = 500

    /** Compatibilidad con el escaneo del esqueleto: un nivel, orden por nombre. */
    fun scan(root: File): List<Rom> = scanDetailed(root).roms

    fun scanDetailed(
        root: File,
        maxDepth: Int = 0,
        lister: DirectoryLister = DirectoryLister { it.listFiles() }
    ): ScanResult {
        val startedNs = System.nanoTime()
        val depth = maxDepth.coerceIn(0, 2)

        val found = mutableListOf<Rom>()
        val inaccessible = mutableListOf<File>()
        val rejected = mutableListOf<RejectedFile>()
        val systemsFound = mutableListOf<RetroSystem>()
        var filesSeen = 0
        var truncated = false
        var dirCount = 0

        fun diagnostics(
            status: ScanStatus,
            rootExists: Boolean,
            rootIsDirectory: Boolean,
            rootReadable: Boolean,
            canonical: String,
            error: String? = null
        ) = ScanDiagnostics(
            status = status,
            rootPath = root.path,
            rootCanonicalPath = canonical,
            rootExists = rootExists,
            rootIsDirectory = rootIsDirectory,
            rootReadable = rootReadable,
            systemsFound = systemsFound.toList(),
            filesSeen = filesSeen,
            accepted = found.size,
            rejected = rejected.toList(),
            inaccessible = inaccessible.distinct().map { it.path },
            truncated = truncated,
            durationMs = (System.nanoTime() - startedNs) / 1_000_000,
            error = error
        )

        fun empty(
            status: ScanStatus,
            rootExists: Boolean,
            rootIsDirectory: Boolean,
            rootReadable: Boolean,
            canonical: String,
            error: String? = null
        ) = ScanResult(
            roms = emptyList(),
            inaccessible = inaccessible.distinct(),
            diagnostics = diagnostics(status, rootExists, rootIsDirectory, rootReadable, canonical, error)
        )

        val absolute = root.absolutePath
        val exists = runCatching { root.exists() }.getOrDefault(false)
        val isDirectory = exists && runCatching { root.isDirectory }.getOrDefault(false)
        if (!exists) {
            return empty(ScanStatus.ROOT_MISSING, false, false, false, absolute)
        }
        if (!isDirectory) {
            return empty(ScanStatus.ROOT_NOT_DIRECTORY, true, false, false, absolute)
        }

        val canonicalFile = runCatching { root.canonicalFile }.getOrElse { root.absoluteFile }
        val canonicalPath = runCatching { canonicalFile.path }.getOrDefault(absolute)

        // Listar la raíz es la comprobación real de acceso: en Android `canRead()`
        // puede devolver true y `listFiles()` null cuando la política de
        // almacenamiento bloquea el directorio.
        val rootEntries = runCatching { lister.list(root) }.getOrNull()
        if (rootEntries == null) {
            return empty(
                ScanStatus.ROOT_UNREADABLE,
                true,
                true,
                false,
                canonicalPath,
                error = "listFiles() devolvió null en la raíz"
            )
        }

        fun isInside(file: File): Boolean {
            val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return false
            val path = canonical.path
            return path == canonicalPath || path.startsWith(canonicalPath + File.separator)
        }

        fun canonicalOf(file: File): String? =
            runCatching { file.canonicalFile.path }.getOrNull()

        fun collectFile(file: File, system: RetroSystem) {
            filesSeen++
            if (file.name.startsWith(".")) {
                rejected += RejectedFile(file.name, system, RejectReason.HIDDEN)
                return
            }
            if (found.size >= MAX_FILES) {
                truncated = true
                rejected += RejectedFile(file.name, system, RejectReason.LIMIT)
                return
            }
            if (!runCatching { file.isFile }.getOrDefault(false)) {
                rejected += RejectedFile(file.name, system, RejectReason.NOT_A_FILE)
                return
            }
            if (!system.accepts(file)) {
                rejected += RejectedFile(file.name, system, RejectReason.EXTENSION)
                return
            }
            if (canonicalOf(file) == null) {
                rejected += RejectedFile(file.name, system, RejectReason.CANONICAL_FAILED)
                return
            }
            if (!isInside(file)) {
                rejected += RejectedFile(file.name, system, RejectReason.OUTSIDE_ROOT)
                return
            }
            // La validación GC-1 se aplica antes de instalar la ROM en la
            // biblioteca: un ejecutable disfrazado o un CUE/M3U sin sus pistas
            // no llega a la pantalla. Solo se leen cabeceras y referencias.
            val validation = runCatching {
                MediaValidator.validate(file, system)
            }.getOrElse {
                rejected += RejectedFile(file.name, system, RejectReason.VALIDATION)
                return
            }
            if (!validation.valid) {
                rejected += RejectedFile(file.name, system, rejectReasonFor(validation.problems))
                return
            }
            found += Rom(file, system, coverFor(file))
        }

        fun walk(dir: File, system: RetroSystem, depthLeft: Int) {
            dirCount++
            if (dirCount > MAX_DIRS) {
                truncated = true
                return
            }
            val entries = runCatching { lister.list(dir) }.getOrNull()
            if (entries == null) {
                inaccessible += dir
                return
            }
            for (entry in entries.sortedBy { it.name.lowercase() }) {
                if (runCatching { entry.isDirectory }.getOrDefault(false)) {
                    // Las carpetas ocultas no se recorren; los archivos ocultos
                    // se cuentan como rechazados para que el diagnóstico lo diga.
                    if (entry.name.startsWith(".")) continue
                    if (depthLeft > 0 && isInside(entry)) walk(entry, system, depthLeft - 1)
                } else {
                    collectFile(entry, system)
                }
            }
        }

        for (system in RetroSystem.entries) {
            val dir = File(root, system.folder)
            if (!runCatching { dir.isDirectory }.getOrDefault(false)) continue
            // La carpeta de sistema debe estar dentro de la raíz configurada.
            if (!isInside(dir)) continue
            systemsFound += system
            walk(dir, system, depth)
        }

        val sorted = found.sortedWith(
            compareBy({ it.system.label.lowercase() }, { it.file.name.lowercase() })
        )
        val groups = sorted
            .groupBy { it.file.name.lowercase() + "|" + it.file.length() }
            .values
            .filter { it.size > 1 }
            .map { group -> group.sortedBy { it.file.absolutePath } }

        val duplicatePaths = groups.flatten().map { it.file.absolutePath }.toSet()
        val roms = sorted.map {
            if (it.file.absolutePath in duplicatePaths) it.copy(duplicate = true) else it
        }

        val status = when {
            systemsFound.isEmpty() -> ScanStatus.NO_SYSTEM_FOLDERS
            roms.isEmpty() -> ScanStatus.EMPTY_LIBRARY
            else -> ScanStatus.READY
        }

        return ScanResult(
            roms = roms,
            inaccessible = inaccessible.distinct(),
            duplicates = groups,
            truncated = truncated,
            diagnostics = diagnostics(
                status = status,
                rootExists = true,
                rootIsDirectory = true,
                rootReadable = true,
                canonical = canonicalPath
            )
        )
    }

    /**
     * Búsqueda, filtro, favoritos y orden, sin tocar disco: se puede probar en
     * la JVM y se reutiliza desde la UI.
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
        val needle = text.trim().lowercase()
        val recentIndex = recentPaths.withIndex().associate { (i, p) -> p to i }

        val filtered = roms.filter { rom ->
            (system == null || rom.system == system) &&
                (!favoritesOnly || rom.file.absolutePath in favorites) &&
                (needle.isEmpty() ||
                    rom.title.lowercase().contains(needle) ||
                    rom.file.name.lowercase().contains(needle) ||
                    rom.system.label.lowercase().contains(needle))
        }

        return when (sort) {
            SortOrder.NAME -> filtered.sortedBy { it.title.lowercase() }
            SortOrder.SYSTEM -> filtered.sortedWith(
                compareBy({ it.system.label.lowercase() }, { it.title.lowercase() })
            )
            SortOrder.RECENT -> filtered.sortedWith(
                compareBy(
                    { recentIndex[it.file.absolutePath] ?: Int.MAX_VALUE },
                    { it.title.lowercase() }
                )
            )
        }
    }

    /** Traduce el primer problema de validación a una razón del diagnóstico. */
    private fun rejectReasonFor(problems: List<ValidationProblem>): RejectReason = when {
        ValidationProblem.EXECUTABLE_SIGNATURE in problems -> RejectReason.EXECUTABLE
        ValidationProblem.CUE_PATH_OUTSIDE in problems ||
            ValidationProblem.M3U_ENTRY_OUTSIDE in problems -> RejectReason.UNSAFE_REFERENCE
        ValidationProblem.CUE_FILE_MISSING in problems ||
            ValidationProblem.M3U_ENTRY_MISSING in problems -> RejectReason.MISSING_REFERENCE
        ValidationProblem.EMPTY in problems -> RejectReason.EMPTY_FILE
        ValidationProblem.SIGNATURE_MISMATCH in problems -> RejectReason.SIGNATURE
        else -> RejectReason.VALIDATION
    }

    private val COVER_EXTENSIONS = listOf("png", "jpg", "jpeg", "webp")

    /** Convención de carátula: junto a la ROM o en covers/ dentro de la carpeta. */
    private fun coverFor(rom: File): File? {
        val base = rom.nameWithoutExtension
        val parent = rom.parentFile ?: return null
        val candidates = mutableListOf<File>()
        for (ext in COVER_EXTENSIONS) {
            candidates += File(parent, "$base.$ext")
        }
        val coversDir = File(parent, "covers")
        for (ext in COVER_EXTENSIONS) {
            candidates += File(coversDir, "$base.$ext")
        }
        for (ext in COVER_EXTENSIONS) {
            candidates += File(parent, "folder.$ext")
        }
        return candidates.firstOrNull { it.isFile && it.name != rom.name }
    }
}
