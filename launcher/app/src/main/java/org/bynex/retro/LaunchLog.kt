package org.bynex.retro

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Estados de un lanzamiento, deliberadamente separados:
 *
 * - [INTENT_SENT]: BYNEX entregó el Intent a Android. No prueba nada más.
 * - [EMULATOR_OPENED]: la actividad de BYNEX pasó a segundo plano justo
 *   después, señal de que el emulador abrió su ventana (heurística local).
 * - [RUN_CONFIRMED]: una persona confirmó que el juego se ejecutó. Nunca se
 *   deduce solo: una ventana negra también cuenta como "emulador abierto".
 * - [RUN_UNCONFIRMED]: se volvió al launcher y la ejecución no está confirmada.
 */
enum class LaunchStage { INTENT_SENT, EMULATOR_OPENED, RUN_CONFIRMED, RUN_UNCONFIRMED }

/**
 * Datos técnicos de un lanzamiento, sin datos personales: ni cuentas, ni rutas
 * completas, ni identificadores del dispositivo. Solo nombre de archivo de la
 * ROM, sistema, paquete y núcleo.
 */
data class LaunchAttempt(
    val emulatorId: String,
    val packageName: String?,
    val system: String,
    val romName: String,
    val coreFile: String? = null,
    val coreDirSource: String? = null,
    val coreAvailability: String? = null,
    val stage: LaunchStage = LaunchStage.INTENT_SENT,
    val note: String = ""
)

/** Formato de una línea de diagnóstico; separado de Android para poder probarlo. */
object LaunchDiagnostics {

    fun line(attempt: LaunchAttempt, timestampMillis: Long): String {
        val time = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            .format(Date(timestampMillis))
        return buildString {
            append("time=").append(time)
            append(" stage=").append(attempt.stage.name)
            append(" emulator=").append(attempt.emulatorId)
            attempt.packageName?.let { append(" pkg=").append(it) }
            append(" system=").append(attempt.system)
            append(" rom=").append(sanitize(attempt.romName))
            attempt.coreFile?.let { append(" core_file=").append(sanitize(it)) }
            attempt.coreDirSource?.let { append(" core_dir_source=").append(it) }
            attempt.coreAvailability?.let { append(" core_available=").append(it) }
            if (attempt.note.isNotBlank()) append(" note=").append(sanitize(attempt.note))
        }
    }

    /**
     * Una sola línea, solo el nombre de archivo (nunca la ruta) y sin campos
     * que rompan el formato clave=valor.
     */
    private fun sanitize(value: String): String = value
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace('\\', '/')
        .substringAfterLast('/')
        .replace('=', '-')
        .trim()
}

/**
 * Registro local de lanzamientos + seguimiento del ciclo de vida del launcher.
 * El archivo vive en el almacenamiento privado de BYNEX y solo lo lee la propia
 * app (Ajustes → Diagnóstico de RetroArch).
 */
object LaunchLog {
    private const val FILE_NAME = "launch-diagnostics.log"
    private const val MAX_BYTES = 64 * 1024
    private const val MAX_LINES = 200

    private data class Pending(
        val attempt: LaunchAttempt,
        val startedAt: Long,
        var openedLogged: Boolean = false
    )

    private var pending: Pending? = null

    /** Último intento, aunque ya se haya vuelto al launcher, para confirmarlo. */
    private var lastAttempt: LaunchAttempt? = null

    fun append(context: Context, attempt: LaunchAttempt) {
        val file = File(context.filesDir, FILE_NAME)
        runCatching {
            rotateIfNeeded(file)
            file.appendText(LaunchDiagnostics.line(attempt, System.currentTimeMillis()) + "\n")
        }
    }

    fun recent(context: Context, maxLines: Int = 25): List<String> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.isFile) return emptyList()
        return runCatching {
            file.readLines().filter { it.isNotBlank() }.takeLast(maxLines)
        }.getOrDefault(emptyList())
    }

    /** El Intent salió: se registra el intento y se vigila si BYNEX pierde foco. */
    fun onIntentSent(context: Context, attempt: LaunchAttempt) {
        val sent = attempt.copy(stage = LaunchStage.INTENT_SENT)
        append(context, sent)
        lastAttempt = sent
        pending = Pending(sent, SystemClock.elapsedRealtime())
    }

    /**
     * BYNEX pasa a segundo plano tras enviar el Intent: el emulador abrió su
     * ventana. Solo se considera si ocurre en los primeros segundos; si el
     * usuario abre Ajustes u otra pantalla más tarde no cuenta.
     */
    fun onHostPaused(context: Context) {
        val current = pending ?: return
        if (current.openedLogged) return
        val elapsed = SystemClock.elapsedRealtime() - current.startedAt
        if (elapsed > OPEN_WINDOW_MS) return
        current.openedLogged = true
        append(
            context,
            current.attempt.copy(
                stage = LaunchStage.EMULATOR_OPENED,
                note = "bynex_en_segundo_plano_tras_${elapsed}ms"
            )
        )
    }

    /**
     * BYNEX vuelve a primer plano. Se cierra el intento como no confirmado: la
     * app no puede demostrar que el juego llegó a ejecutarse.
     */
    fun onHostResumed(context: Context) {
        val current = pending ?: return
        val elapsed = SystemClock.elapsedRealtime() - current.startedAt
        val closed = current.attempt.copy(
            stage = LaunchStage.RUN_UNCONFIRMED,
            note = (if (current.openedLogged) "emulador_abierto" else "sin_senal_de_apertura") +
                "_vuelta_tras_${elapsed}ms"
        )
        append(context, closed)
        lastAttempt = closed
        pending = null
    }

    /** Confirmación humana (botón en Ajustes → Diagnóstico). */
    fun confirmRun(context: Context): LaunchAttempt? {
        val attempt = lastAttempt ?: return null
        val confirmed = attempt.copy(
            stage = LaunchStage.RUN_CONFIRMED,
            note = "confirmado_por_usuario"
        )
        append(context, confirmed)
        lastAttempt = confirmed
        return confirmed
    }

    /** Último intento registrado, para ofrecer la confirmación manual. */
    fun lastAttempt(): LaunchAttempt? = lastAttempt

    private fun rotateIfNeeded(file: File) {
        if (!file.isFile || file.length() < MAX_BYTES) return
        val kept = file.readLines().takeLast(MAX_LINES)
        file.writeText(kept.joinToString("\n", postfix = "\n"))
    }

    private const val OPEN_WINDOW_MS = 10_000L
}
