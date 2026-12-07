package org.bynex.retro

import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Inspección y extracción segura de ZIP (GC-1).
 *
 * Se rechazan tres clases de archivo antes de tocar el disco:
 * - **Zip Slip**: entradas absolutas o con `..` que escribirían fuera del destino.
 * - **Bombas**: límite de entradas, bytes descomprimidos y ratio por entrada.
 * - **ZIP vacío o ilegible**: no hay nada que instalar.
 */
object ZipSafety {

    data class Limits(
        val maxEntries: Int = 512,
        val maxUncompressedBytes: Long = 2L * 1024 * 1024 * 1024,
        val maxCompressionRatio: Long = 200,
        /** Ignora el ratio en entradas pequeñas (cabeceras, textos). */
        val ratioCheckFloorBytes: Long = 1024 * 1024
    )

    data class Report(
        val problems: List<ValidationProblem>,
        val details: List<String>,
        val entries: List<String>,
        val totalUncompressed: Long
    ) {
        val safe: Boolean get() = problems.isEmpty()
    }

    data class Extraction(
        val extracted: List<File>,
        val problems: List<ValidationProblem>,
        val details: List<String>
    ) {
        val safe: Boolean get() = problems.isEmpty()
    }

    fun inspect(file: File, limits: Limits = Limits()): Report {
        val entries = mutableListOf<String>()
        val problems = mutableListOf<ValidationProblem>()
        val details = mutableListOf<String>()
        var total = 0L
        var files = 0

        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            return Report(
                listOf(ValidationProblem.ZIP_UNREADABLE),
                listOf("ZIP ilegible: ${e.message ?: e.javaClass.simpleName}"),
                emptyList(),
                0
            )
        }

        zip.use {
            for (entry in it.entries()) {
                val name = entry.name.replace('\\', '/')
                entries += name
                if (entry.isDirectory) continue
                files++

                if (isUnsafeEntry(name)) {
                    problems += ValidationProblem.ZIP_SLIP
                    details += "ruta fuera del destino: $name"
                }
                if (files > limits.maxEntries) {
                    problems += ValidationProblem.ZIP_TOO_MANY_ENTRIES
                    details += "más de ${limits.maxEntries} entradas"
                    break
                }

                val size = entry.size
                if (size < 0) {
                    problems += ValidationProblem.ZIP_BOMB
                    details += "tamaño desconocido: $name"
                } else {
                    total += size
                    if (total > limits.maxUncompressedBytes) {
                        problems += ValidationProblem.ZIP_BOMB
                        details += "descomprimido supera ${limits.maxUncompressedBytes} bytes"
                        break
                    }
                    val compressed = entry.compressedSize
                    if (size >= limits.ratioCheckFloorBytes && compressed > 0 &&
                        size / compressed > limits.maxCompressionRatio
                    ) {
                        problems += ValidationProblem.ZIP_BOMB
                        details += "ratio de compresión sospechoso: $name"
                    }
                }
            }
        }

        if (files == 0 && ValidationProblem.ZIP_UNREADABLE !in problems) {
            problems += ValidationProblem.ZIP_EMPTY
            details += "el ZIP no contiene archivos"
        }
        return Report(problems.distinct(), details, entries, total)
    }

    /**
     * Extrae solo si [inspect] no encontró problemas. Aun así vuelve a comprobar
     * cada ruta y limita los bytes escritos: la inspección no sustituye la
     * defensa en profundidad.
     */
    fun extract(
        file: File,
        destination: File,
        limits: Limits = Limits()
    ): Extraction {
        val report = inspect(file, limits)
        if (!report.safe) return Extraction(emptyList(), report.problems, report.details)

        val extracted = mutableListOf<File>()
        val problems = mutableListOf<ValidationProblem>()
        val details = mutableListOf<String>()
        var written = 0L

        destination.mkdirs()
        val zip = try {
            ZipFile(file)
        } catch (e: Exception) {
            return Extraction(
                emptyList(),
                listOf(ValidationProblem.ZIP_UNREADABLE),
                listOf("ZIP ilegible: ${e.message ?: e.javaClass.simpleName}")
            )
        }

        zip.use {
            for (entry in it.entries()) {
                if (entry.isDirectory) continue
                val target = PathSafety.safeChild(destination, entry.name)
                if (target == null) {
                    problems += ValidationProblem.ZIP_SLIP
                    details += "ruta fuera del destino: ${entry.name}"
                    continue
                }
                target.parentFile?.mkdirs()
                val remaining = limits.maxUncompressedBytes - written
                val copied = runCatching {
                    it.getInputStream(entry).use { source ->
                        target.outputStream().use { output -> copyLimited(source, output, remaining) }
                    }
                }.getOrNull()
                if (copied == null) {
                    problems += ValidationProblem.IO_ERROR
                    details += "fallo al extraer ${entry.name}"
                    target.delete()
                    continue
                }
                if (copied < 0) {
                    problems += ValidationProblem.ZIP_BOMB
                    details += "límite de extracción alcanzado en ${entry.name}"
                    target.delete()
                    break
                }
                written += copied
                extracted += target
            }
        }
        if (problems.isNotEmpty()) {
            extracted.forEach { runCatching { it.delete() } }
            return Extraction(emptyList(), problems, details)
        }
        return Extraction(extracted, emptyList(), emptyList())
    }

    /** Copia como máximo `limit` bytes; devuelve lo copiado o -1 si se excede. */
    private fun copyLimited(input: InputStream, output: java.io.OutputStream, limit: Long): Long {
        if (limit <= 0) return -1
        val buffer = ByteArray(8 * 1024)
        var copied = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return copied
            copied += read
            if (copied > limit) return -1
            output.write(buffer, 0, read)
        }
    }

    internal fun isUnsafeEntry(rawName: String): Boolean {
        val name = rawName.replace('\\', '/')
        if (name.isEmpty() || name.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(name)) {
            return true
        }
        return name.split('/').any { it == ".." }
    }
}
