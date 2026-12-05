package org.bynex.retro

import java.io.File

/** Utilidades de presentación de almacenamiento, sin acceso a Android. */
object StorageInfo {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) {
            "${value.toLong()} ${units[unit]}"
        } else {
            String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
        }
    }

    fun describeFree(freeBytes: Long, totalBytes: Long): String {
        if (freeBytes <= 0 || totalBytes <= 0) return "—"
        return formatBytes(freeBytes) + " libres de " + formatBytes(totalBytes)
    }

    /** Libre/total de la unidad que contiene [file]; null si no se puede leer. */
    fun of(file: File): Pair<Long, Long>? = runCatching {
        val stat = android.os.StatFs(file.absolutePath)
        stat.availableBytes to stat.totalBytes
    }.getOrNull()
}
