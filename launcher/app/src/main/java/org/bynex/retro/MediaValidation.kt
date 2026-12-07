package org.bynex.retro

import java.io.File
import java.util.Locale

/**
 * Tipo de contenido multimedia validado (GC-1). No confundir con
 * [RetroSystem]: aquí interesa *qué forma* tiene el archivo, no qué consola lo
 * ejecuta; una playlist `.m3u` es de PSX, pero su forma es PLAYLIST.
 */
enum class MediaKind { ROM, DISC_IMAGE, PLAYLIST, ZIP, UNKNOWN }

/** Motivo por el que un archivo no se puede instalar en la biblioteca. */
enum class ValidationProblem {
    MISSING,
    NOT_A_FILE,
    EMPTY,
    EXTENSION_NOT_ALLOWED,
    EXECUTABLE_SIGNATURE,
    SIGNATURE_MISMATCH,
    CUE_NO_FILES,
    CUE_TRACK_MISSING,
    CUE_PATH_OUTSIDE,
    CUE_FILE_MISSING,
    M3U_EMPTY,
    M3U_ENTRY_OUTSIDE,
    M3U_ENTRY_MISSING,
    ZIP_SLIP,
    ZIP_BOMB,
    ZIP_TOO_MANY_ENTRIES,
    ZIP_EMPTY,
    ZIP_UNREADABLE,
    IO_ERROR
}

/**
 * Resultado de validar un archivo. `problems` vacío significa apto para
 * instalar; `referencedFiles` son los archivos que debe acompañar (pistas de un
 * CUE o discos de una playlist) y que se comprobaron dentro de la carpeta.
 */
data class MediaValidation(
    val system: RetroSystem?,
    val kind: MediaKind,
    val problems: List<ValidationProblem> = emptyList(),
    val details: List<String> = emptyList(),
    val referencedFiles: List<File> = emptyList()
) {
    val valid: Boolean get() = problems.isEmpty()
}

/** Firma de los primeros bytes de un archivo. */
object FileSignatures {

    enum class Kind { NES, ZIP, GZIP, ELF, PE, MACH_O, DEX, JAVA_CLASS, UNKNOWN }

    private val EXECUTABLE = setOf(Kind.ELF, Kind.PE, Kind.MACH_O, Kind.DEX, Kind.JAVA_CLASS)

    fun isExecutable(kind: Kind): Boolean = kind in EXECUTABLE

    /** Firma a partir de la cabecera leída; nunca lanza. */
    fun detect(header: ByteArray): Kind {
        fun byte(index: Int): Int = header.getOrElse(index) { -1 }.toInt() and 0xFF

        return when {
            byte(0) == 0x4E && byte(1) == 0x45 && byte(2) == 0x53 && byte(3) == 0x1A -> Kind.NES
            byte(0) == 0x50 && byte(1) == 0x4B && byte(2) in listOf(0x03, 0x05, 0x07) -> Kind.ZIP
            byte(0) == 0x1F && byte(1) == 0x8B -> Kind.GZIP
            byte(0) == 0x7F && byte(1) == 0x45 && byte(2) == 0x4C && byte(3) == 0x46 -> Kind.ELF
            byte(0) == 0x4D && byte(1) == 0x5A -> Kind.PE
            byte(0) == 0xFE && byte(1) == 0xED && byte(2) == 0xFA &&
                byte(3) in listOf(0xCE, 0xCF) -> Kind.MACH_O
            byte(0) == 0xCE && byte(1) == 0xFA && byte(2) == 0xED && byte(3) == 0xFE -> Kind.MACH_O
            byte(0) == 0xCF && byte(1) == 0xFA && byte(2) == 0xED && byte(3) == 0xFE -> Kind.MACH_O
            byte(0) == 0xCA && byte(1) == 0xFE && byte(2) == 0xBA && byte(3) == 0xBE -> Kind.JAVA_CLASS
            byte(0) == 0x64 && byte(1) == 0x65 && byte(2) == 0x78 && byte(3) == 0x0A -> Kind.DEX
            else -> Kind.UNKNOWN
        }
    }

    /** Firma de un archivo; null si no se pudo leer la cabecera. */
    fun detect(file: File): Kind? = runCatching {
        file.inputStream().use { stream ->
            val header = ByteArray(8)
            val read = stream.read(header)
            detect(if (read <= 0) ByteArray(0) else header.copyOf(read))
        }
    }.getOrNull()
}

/** Evita que una ruta declarada dentro de CUE/M3U/ZIP escape de su carpeta. */
internal object PathSafety {

    /** Ruta hija resuelta y contenida en `parent`, o null si es insegura. */
    fun safeChild(parent: File, raw: String): File? {
        val name = raw.trim()
        if (name.isEmpty()) return null
        if (name.startsWith("/") || name.startsWith("\\")) return null
        if (Regex("^[A-Za-z]:").containsMatchIn(name)) return null
        if (name.replace('\\', '/').split('/').any { it == ".." }) return null
        val resolved = runCatching { File(parent, name).canonicalFile }.getOrNull() ?: return null
        val base = runCatching { parent.canonicalFile.path }.getOrNull() ?: return null
        return if (resolved.path == base || resolved.path.startsWith(base + File.separator)) resolved else null
    }
}

/** Hoja `.cue`: pistas y archivos referenciados, validada sin leer la pista. */
internal object CueSheet {
    private val FILE_LINE =
        Regex("^\\s*FILE\\s+(?:\"([^\"]+)\"|(\\S+))", RegexOption.IGNORE_CASE)
    private val TRACK_LINE = Regex("^\\s*TRACK\\s+\\d+", RegexOption.IGNORE_CASE)

    data class Parsed(
        val tracks: Int,
        val files: List<File>,
        val problems: List<ValidationProblem>,
        val details: List<String>
    )

    fun parse(cue: File): Parsed {
        val text = runCatching { cue.readText() }.getOrNull()
            ?: return Parsed(0, emptyList(), listOf(ValidationProblem.IO_ERROR), listOf("cue ilegible"))
        val parent = cue.parentFile ?: File(".")
        var tracks = 0
        val files = mutableListOf<File>()
        val problems = mutableListOf<ValidationProblem>()
        val details = mutableListOf<String>()

        for (line in text.lineSequence()) {
            if (TRACK_LINE.containsMatchIn(line)) tracks++
            val match = FILE_LINE.find(line) ?: continue
            val raw = match.groupValues[1].ifEmpty { match.groupValues[2] }
            val child = PathSafety.safeChild(parent, raw)
            if (child == null) {
                problems += ValidationProblem.CUE_PATH_OUTSIDE
                details += "FILE fuera de la carpeta: $raw"
                continue
            }
            if (!child.isFile) {
                problems += ValidationProblem.CUE_FILE_MISSING
                details += "FILE no existe: $raw"
                continue
            }
            files += child
        }

        if (files.isEmpty() && ValidationProblem.CUE_PATH_OUTSIDE !in problems &&
            ValidationProblem.CUE_FILE_MISSING !in problems &&
            ValidationProblem.IO_ERROR !in problems
        ) {
            problems += ValidationProblem.CUE_NO_FILES
            details += "la hoja .cue no declara ningún FILE"
        }
        if (tracks == 0) {
            problems += ValidationProblem.CUE_TRACK_MISSING
            details += "la hoja .cue no declara TRACK"
        }
        return Parsed(tracks, files, problems, details)
    }
}

/** Playlist `.m3u` de varios discos; cada entrada debe vivir en la misma carpeta. */
internal object M3uPlaylist {

    data class Parsed(
        val entries: List<File>,
        val problems: List<ValidationProblem>,
        val details: List<String>
    )

    fun parse(playlist: File): Parsed {
        val text = runCatching { playlist.readText() }.getOrNull()
            ?: return Parsed(emptyList(), listOf(ValidationProblem.IO_ERROR), listOf("m3u ilegible"))
        val parent = playlist.parentFile ?: File(".")
        val entries = mutableListOf<File>()
        val problems = mutableListOf<ValidationProblem>()
        val details = mutableListOf<String>()

        for (line in text.lineSequence()) {
            val value = line.trim()
            if (value.isEmpty() || value.startsWith("#")) continue
            val child = PathSafety.safeChild(parent, value)
            if (child == null) {
                problems += ValidationProblem.M3U_ENTRY_OUTSIDE
                details += "entrada fuera de la carpeta: $value"
                continue
            }
            if (!child.isFile) {
                problems += ValidationProblem.M3U_ENTRY_MISSING
                details += "entrada no existe: $value"
                continue
            }
            entries += child
        }

        if (entries.isEmpty() && problems.isEmpty()) {
            problems += ValidationProblem.M3U_EMPTY
            details += "la playlist .m3u no tiene entradas válidas"
        }
        return Parsed(entries, problems, details)
    }
}

/**
 * Validación y clasificación de archivos antes de instalarlos en la biblioteca
 * (GC-1). Todo es lectura local y determinista: se puede probar en la JVM.
 *
 * Reglas:
 * - Se rechaza cualquier ejecutable (ELF, PE, Mach-O, DEX o clase Java) aunque
 *   su extensión sea de ROM.
 * - Un `.cue` o `.m3u` solo vale si sus referencias existen y no escapan de la
 *   carpeta donde viven.
 * - Un `.zip` se inspecciona con [ZipSafety] (Zip Slip, bombas, número de
 *   entradas); la extracción no forma parte de esta validación.
 */
object MediaValidator {

    fun validate(file: File, system: RetroSystem? = null): MediaValidation {
        if (!file.exists()) {
            return MediaValidation(system, MediaKind.UNKNOWN, listOf(ValidationProblem.MISSING),
                listOf("no existe: ${file.name}"))
        }
        if (!file.isFile) {
            return MediaValidation(system, MediaKind.UNKNOWN, listOf(ValidationProblem.NOT_A_FILE),
                listOf("no es un archivo: ${file.name}"))
        }

        val extension = file.extension.lowercase(Locale.ROOT)
        if (extension == "zip") {
            val report = ZipSafety.inspect(file)
            return MediaValidation(
                system = null,
                kind = MediaKind.ZIP,
                problems = report.problems,
                details = report.details,
                referencedFiles = emptyList()
            )
        }

        val target = system ?: RetroSystem.entries.firstOrNull { extension in it.extensions }
        if (target == null) {
            return MediaValidation(null, MediaKind.UNKNOWN, listOf(ValidationProblem.EXTENSION_NOT_ALLOWED),
                listOf("extensión no admitida: .$extension"))
        }
        if (extension !in target.extensions) {
            return MediaValidation(target, MediaKind.UNKNOWN, listOf(ValidationProblem.EXTENSION_NOT_ALLOWED),
                listOf(".$extension no corresponde a ${target.label}"))
        }
        if (file.length() == 0L) {
            return MediaValidation(target, MediaKind.ROM, listOf(ValidationProblem.EMPTY),
                listOf("archivo vacío"))
        }

        val problems = mutableListOf<ValidationProblem>()
        val details = mutableListOf<String>()

        val signature = FileSignatures.detect(file)
        when {
            signature == null -> problems += ValidationProblem.IO_ERROR
            FileSignatures.isExecutable(signature) ->
                problems += ValidationProblem.EXECUTABLE_SIGNATURE
            signature == FileSignatures.Kind.NES && target != RetroSystem.NES ->
                problems += ValidationProblem.SIGNATURE_MISMATCH
            signature == FileSignatures.Kind.ZIP || signature == FileSignatures.Kind.GZIP ->
                problems += ValidationProblem.SIGNATURE_MISMATCH
        }
        signature?.let {
            if (FileSignatures.isExecutable(it)) details += "ejecutable ${it.name} con extensión .$extension"
        }

        return when (extension) {
            "cue" -> {
                val cue = CueSheet.parse(file)
                problems += cue.problems
                details += cue.details
                MediaValidation(target, MediaKind.DISC_IMAGE, problems, details, cue.files)
            }
            "m3u" -> {
                val playlist = M3uPlaylist.parse(file)
                problems += playlist.problems
                details += playlist.details
                val references = mutableListOf<File>()
                val seen = HashSet<String>(playlist.entries.size)
                for (entry in playlist.entries) {
                    references += entry
                    if (entry.extension.equals("cue", ignoreCase = true) &&
                        seen.add(entry.absolutePath)
                    ) {
                        val cue = CueSheet.parse(entry)
                        problems += cue.problems
                        details += cue.details.map { "${entry.name}: $it" }
                        references += cue.files
                    }
                }
                MediaValidation(target, MediaKind.PLAYLIST, problems, details, references.distinct())
            }
            else -> MediaValidation(target, MediaKind.ROM, problems, details)
        }
    }
}
