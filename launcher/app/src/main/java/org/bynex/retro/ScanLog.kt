package org.bynex.retro

import android.os.Environment
import android.util.Log

/**
 * Registro de diagnóstico del escaneo de biblioteca, con la etiqueta
 * `BYNEX_SCAN`.
 *
 * Solo se registran datos de la biblioteca que el usuario ya configuró: ruta
 * raíz, sistemas encontrados, recuentos, motivos de rechazo y nombres de
 * archivos dentro de las carpetas de sistema. Nunca se registra contenido de
 * las ROMs, rutas ajenas a la raíz ni información personal.
 */
object LibraryScanLog {
    const val TAG = "BYNEX_SCAN"

    /** Máximo de nombres de archivo por motivo para no inundar logcat. */
    private const val MAX_NAMES_PER_REASON = 10

    fun scanStarted(rootPath: String, depth: Int) {
        Log.i(TAG, "stage=SCAN_START depth=$depth root=$rootPath")
        Log.i(
            TAG,
            "stage=STORAGE isExternalStorageManager=${runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)}"
        )
    }

    fun scanSkipped(reason: String) {
        Log.w(TAG, "stage=SCAN_SKIPPED reason=$reason")
    }

    fun scanFailed(error: Throwable) {
        Log.e(TAG, "stage=SCAN_ERROR ${error.javaClass.simpleName}: ${error.message}")
    }

    fun scanFinished(result: ScanResult) {
        val diagnostics = result.diagnostics
        Log.i(
            TAG,
            "stage=SCAN_END status=${diagnostics.status} exists=${diagnostics.rootExists} " +
                "isDirectory=${diagnostics.rootIsDirectory} readable=${diagnostics.rootReadable} " +
                "root=${diagnostics.rootPath} canonical=${diagnostics.rootCanonicalPath}"
        )
        Log.i(
            TAG,
            "stage=SYSTEMS found=${diagnostics.systemsFound.joinToString(",") { it.name }.ifEmpty { "none" }} " +
                "filesSeen=${diagnostics.filesSeen} accepted=${diagnostics.accepted} " +
                "inaccessible=${diagnostics.inaccessible.size} truncated=${diagnostics.truncated}"
        )
        logRejected(diagnostics)
        logInaccessible(diagnostics)
        Log.i(TAG, "stage=DURATION ms=${diagnostics.durationMs}")
        diagnostics.error?.let { Log.w(TAG, "stage=DETAIL $it") }
    }

    /** Resultado antes y después de aplicar filtros de interfaz. */
    fun filterApplied(total: Int, visible: Int, system: RetroSystem?, favoritesOnly: Boolean, text: String) {
        val filters = buildString {
            append(if (system == null) "system=ALL" else "system=${system.name}")
            append(" favoritesOnly=$favoritesOnly")
            append(" search=").append(if (text.isBlank()) "none" else "\"$text\"")
        }
        Log.i(
            TAG,
            "stage=FILTER before=$total after=$visible $filters"
        )
    }

    private fun logRejected(diagnostics: ScanDiagnostics) {
        val byReason = diagnostics.rejectedByReason
        if (byReason.isEmpty()) {
            Log.i(TAG, "stage=REJECTED none")
            return
        }
        for ((reason, count) in byReason) {
            val names = diagnostics.rejected
                .filter { it.reason == reason }
                .take(MAX_NAMES_PER_REASON)
                .joinToString(",") { it.name }
            Log.i(TAG, "stage=REJECTED reason=${reason.label} count=$count files=$names")
        }
    }

    private fun logInaccessible(diagnostics: ScanDiagnostics) {
        if (diagnostics.inaccessible.isEmpty()) return
        val names = diagnostics.inaccessible.take(MAX_NAMES_PER_REASON).joinToString(",")
        Log.w(
            TAG,
            "stage=INACCESSIBLE count=${diagnostics.inaccessible.size} dirs=$names"
        )
    }
}
