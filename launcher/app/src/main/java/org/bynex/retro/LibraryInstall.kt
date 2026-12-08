package org.bynex.retro

import java.io.File
import java.util.Locale

/** Motivo por el que una descarga no se pudo instalar en la biblioteca (GC-3). */
enum class InstallProblem {
    SOURCE_MISSING,
    NOT_A_FILE,
    HASH_MISMATCH,
    VALIDATION_FAILED,
    UNKNOWN_SYSTEM,
    LIBRARY_UNAVAILABLE,
    INVALID_FILE_NAME,
    DESTINATION_CONFLICT,
    COPY_FAILED,
    ALREADY_INSTALLED
}

/**
 * Resultado de instalar una descarga. `target` es la ROM principal ya colocada
 * en `<raíz>/<sistema>/`; `copied` incluye pistas y discos de un CUE/BIN o de
 * una playlist, y `cover` la carátula local copiada a `covers/`.
 */
data class LibraryInstallResult(
    val problem: InstallProblem?,
    val target: File? = null,
    val copied: List<File> = emptyList(),
    val cover: File? = null,
    val validation: MediaValidation? = null,
    val details: List<String> = emptyList()
) {
    val ok: Boolean get() = problem == null
}

/**
 * Instalación de una descarga en la biblioteca (GC-3): flujo
 * buscar → descargar → clasificar → instalar, sin PC.
 *
 * Reglas:
 * - El archivo debe seguir teniendo el SHA-256 declarado; si no, no se instala.
 * - Se valida con [MediaValidator] antes de copiar: un `.zip`, un ejecutable o
 *   un CUE con pistas ausentes nunca entran en la biblioteca.
 * - Nunca se sobrescribe contenido distinto: si el destino existe con otro
 *   hash, se informa [InstallProblem.DESTINATION_CONFLICT].
 * - La copia se hace a un temporal en la carpeta de destino y se renombra al
 *   final, así una interrupción no deja un archivo a medias en la biblioteca.
 * - La carátula local (junto a la descarga o en `covers/`) se copia a
 *   `<sistema>/covers/<juego>.<ext>`, que es la convención de [RomScanner].
 *   No hay scraping: sin imagen local el juego queda sin carátula.
 */
object LibraryInstaller {

    private val COVER_EXTENSIONS = listOf("png", "jpg", "jpeg", "webp")

    /**
     * Destino esperado de la ROM principal, sin tocar el disco. Null si la
     * petición no declara sistema o el nombre de archivo no es seguro.
     */
    fun destination(request: DownloadRequest, libraryRoot: File): File? {
        val system = request.system ?: return null
        val name = DownloadLayout.safeFileName(request.fileName) ?: return null
        return File(File(libraryRoot, system.folder), name)
    }

    /** true si la ROM principal de la petición ya está en la biblioteca. */
    fun isInstalled(request: DownloadRequest, libraryRoot: File): Boolean =
        destination(request, libraryRoot)?.isFile == true

    /**
     * Instala la descarga en `libraryRoot`. Con `move = true` (por defecto) el
     * archivo descargado se borra tras copiarlo, para no duplicar el espacio.
     */
    fun install(
        source: File,
        request: DownloadRequest,
        libraryRoot: File,
        coverSource: File? = null,
        move: Boolean = true
    ): LibraryInstallResult {
        if (!source.exists()) {
            return LibraryInstallResult(
                InstallProblem.SOURCE_MISSING,
                details = listOf("no existe: ${source.name}")
            )
        }
        if (!source.isFile) {
            return LibraryInstallResult(
                InstallProblem.NOT_A_FILE,
                details = listOf("no es un archivo: ${source.name}")
            )
        }
        if (!Sha256.isValid(request.sha256) || !Sha256.matches(source, request.sha256)) {
            return LibraryInstallResult(
                InstallProblem.HASH_MISMATCH,
                details = listOf("el SHA-256 del archivo no coincide con el declarado")
            )
        }

        val validation = MediaValidator.validate(source, request.system)
        if (!validation.valid) {
            return LibraryInstallResult(
                InstallProblem.VALIDATION_FAILED,
                validation = validation,
                details = validation.problems.map { it.name } + validation.details
            )
        }

        val system = validation.system ?: request.system
        if (system == null) {
            return LibraryInstallResult(
                InstallProblem.UNKNOWN_SYSTEM,
                validation = validation,
                details = listOf("no se pudo determinar el sistema del archivo")
            )
        }

        if (!libraryRoot.isDirectory && !libraryRoot.mkdirs()) {
            return LibraryInstallResult(
                InstallProblem.LIBRARY_UNAVAILABLE,
                validation = validation,
                details = listOf("no se pudo crear la raíz ${libraryRoot.absolutePath}")
            )
        }
        val targetDir = File(libraryRoot, system.folder)
        if (!targetDir.isDirectory && !targetDir.mkdirs()) {
            return LibraryInstallResult(
                InstallProblem.LIBRARY_UNAVAILABLE,
                validation = validation,
                details = listOf("no se pudo crear ${targetDir.absolutePath}")
            )
        }

        val mainName = DownloadLayout.safeFileName(source.name)
        if (mainName == null) {
            return LibraryInstallResult(
                InstallProblem.INVALID_FILE_NAME,
                validation = validation,
                details = listOf("nombre de archivo no válido: ${source.name}")
            )
        }

        // Se planifican todas las copias antes de escribir nada: un conflicto en
        // una pista del CUE no debe dejar media instalación en la biblioteca.
        val planned = mutableListOf<Pair<File, File>>()
        for (file in (listOf(source) + validation.referencedFiles).distinct()) {
            val name = DownloadLayout.safeFileName(file.name)
                ?: return LibraryInstallResult(
                    InstallProblem.INVALID_FILE_NAME,
                    validation = validation,
                    details = listOf("nombre de archivo no válido: ${file.name}")
                )
            val dest = File(targetDir, name)
            if (dest.exists()) {
                if (dest.isFile && Sha256.matches(dest, Sha256.of(file))) {
                    // Ya presente e idéntico: no hay nada que copiar.
                    if (file == source) {
                        return LibraryInstallResult(
                            InstallProblem.ALREADY_INSTALLED,
                            target = dest,
                            validation = validation,
                            details = listOf("ya estaba en la biblioteca: ${dest.absolutePath}")
                        )
                    }
                    continue
                }
                return LibraryInstallResult(
                    InstallProblem.DESTINATION_CONFLICT,
                    target = dest,
                    validation = validation,
                    details = listOf("ya existe otro archivo distinto: ${dest.absolutePath}")
                )
            }
            planned += file to dest
        }

        val written = mutableListOf<File>()
        for ((file, dest) in planned) {
            if (!copyAtomically(file, dest)) {
                written.forEach { it.delete() }
                return LibraryInstallResult(
                    InstallProblem.COPY_FAILED,
                    validation = validation,
                    details = listOf("no se pudo copiar ${file.name} a ${dest.absolutePath}")
                )
            }
            written += dest
        }

        val cover = installCover(source, coverSource, targetDir)

        if (move) {
            (listOf(source) + validation.referencedFiles).distinct().forEach { file ->
                // Solo después de que todas las copias estén completas.
                runCatching { file.delete() }
            }
        }

        return LibraryInstallResult(
            problem = null,
            target = File(targetDir, mainName),
            copied = written,
            cover = cover,
            validation = validation
        )
    }

    /**
     * Carátula local de una descarga: `<juego>.<ext>` junto al archivo o en
     * `covers/`. `folder.<ext>` no se considera porque suele ser de otro juego.
     */
    fun findCover(source: File): File? {
        val parent = source.parentFile ?: return null
        val base = source.nameWithoutExtension
        val candidates = COVER_EXTENSIONS.map { File(parent, "$base.$it") } +
            COVER_EXTENSIONS.map { File(File(parent, "covers"), "$base.$it") }
        return candidates.firstOrNull { it.isFile && it.length() > 0 && it.name != source.name }
    }

    private fun installCover(source: File, coverSource: File?, targetDir: File): File? {
        val cover = coverSource?.takeIf { it.isFile && it.length() > 0 } ?: findCover(source)
            ?: return null
        val extension = cover.extension.lowercase(Locale.ROOT)
        if (extension !in COVER_EXTENSIONS) return null
        val base = source.nameWithoutExtension
        if (base.isBlank()) return null
        val coversDir = File(targetDir, "covers")
        if (!coversDir.isDirectory && !coversDir.mkdirs()) return null
        val dest = File(coversDir, "$base.$extension")
        return if (copyAtomically(cover, dest)) dest else null
    }

    /** Copia a un temporal en la misma carpeta y renombra; nunca deja un parcial. */
    private fun copyAtomically(source: File, dest: File): Boolean {
        val temporary = File(dest.parentFile, dest.name + ".bynex-tmp")
        return runCatching {
            if (temporary.exists()) temporary.delete()
            source.inputStream().use { input ->
                temporary.outputStream().use { output -> input.copyTo(output) }
            }
            if (!temporary.renameTo(dest)) {
                temporary.delete()
                false
            } else {
                true
            }
        }.getOrDefault(false)
    }

    /** Metadatos de un juego recién instalado, para guardarlos aparte del archivo. */
    fun metadataOf(
        request: DownloadRequest,
        target: File,
        installedAt: Long = System.currentTimeMillis()
    ): InstalledGame = InstalledGame(
        path = target.absolutePath,
        title = request.title,
        systemFolder = request.system?.folder.orEmpty(),
        license = request.license,
        providerId = request.providerId,
        sourceUrl = request.url,
        sha256 = request.sha256,
        installedAt = installedAt
    )
}

