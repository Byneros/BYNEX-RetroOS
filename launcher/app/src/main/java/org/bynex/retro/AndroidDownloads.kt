package org.bynex.retro

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Persistencia de la cola GC-2. Igual que [LibraryStore] usa preferencias
 * locales: nada sale del dispositivo.
 */
class DownloadStore(context: Context) {
    private val prefs = context.getSharedPreferences("bynex_downloads", Context.MODE_PRIVATE)

    fun load(): DownloadQueue = DownloadQueue(DownloadCodec.decode(prefs.getString(KEY_QUEUE, null)))

    fun save(queue: DownloadQueue) {
        prefs.edit().putString(KEY_QUEUE, DownloadCodec.encode(queue.all())).apply()
    }

    companion object {
        private const val KEY_QUEUE = "queue"
    }
}

/**
 * Adaptador Android de la cola de descargas (GC-2).
 *
 * No usa `DownloadManager`: sus métodos de pausa y reanudación son API de
 * sistema y no están en el SDK público. En su lugar [HttpTransport] descarga con
 * `Range` sobre un `.part`, de modo que pausar y reanudar no vuelve a bajar lo
 * ya recibido, y el archivo solo aparece en `BYNEX/Downloads` cuando su SHA-256
 * coincide con el declarado.
 */
class AndroidDownloads(
    context: Context,
    private val transport: DownloadTransport = HttpTransport()
) {

    private val context = context.applicationContext
    private val store = DownloadStore(this.context)

    /** Archivo final de la petición dentro de `Download/BYNEX/Downloads/…`. */
    fun targetFile(request: DownloadRequest): File {
        val relative = DownloadLayout.relativePath(request)
            ?: throw IllegalArgumentException("nombre de archivo no válido")
        return File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            relative
        )
    }

    /** Encola y persiste; rechaza lo que no esté autorizado (ver [DownloadQueue]). */
    fun enqueue(request: DownloadRequest): DownloadResult {
        val queue = store.load()
        val result = queue.enqueue(request)
        if (result.ok) store.save(queue)
        return result
    }

    fun queue(): DownloadQueue = store.load()

    /**
     * Descarga una entrada ya encolada. Bloquea: se llama desde un hilo propio.
     * El estado de la cola se persiste en cada paso, así que un corte deja la
     * entrada en PAUSED (o RUNNING con su `.part`) y la siguiente llamada
     * reanuda desde el byte recibido.
     */
    fun run(
        request: DownloadRequest,
        queue: DownloadQueue = store.load(),
        control: DownloadControl = DownloadControl(),
        onProgress: (DownloadEntry) -> Unit = {}
    ): DownloadResult {
        val id = request.id
        val entry = queue.get(id) ?: return DownloadResult(null, DownloadError.NOT_FOUND)
        if (!request.authorized) return DownloadResult(entry, DownloadError.NOT_AUTHORIZED)

        val target = try {
            targetFile(entry.request)
        } catch (failure: IllegalArgumentException) {
            return finish(queue, queue.fail(id, failure.message ?: "ruta no válida"))
        }

        when (entry.status) {
            DownloadStatus.QUEUED -> queue.markRunning(id)
            DownloadStatus.PAUSED -> queue.resume(id)
            DownloadStatus.RUNNING -> Unit
            else -> return DownloadResult(entry, DownloadError.INVALID_TRANSITION)
        }
        store.save(queue)

        val outcome = transport.fetch(
            url = entry.request.url,
            target = target,
            expectedSha256 = entry.request.sha256,
            control = control
        ) { bytes, total ->
            queue.updateProgress(id, bytes, total)
            queue.get(id)?.let(onProgress)
            store.save(queue)
        }

        val result = when (outcome) {
            is DownloadOutcome.Completed -> queue.complete(id, outcome.sha256)
            is DownloadOutcome.Paused -> queue.pause(id)
            is DownloadOutcome.Canceled -> queue.cancel(id)
            is DownloadOutcome.Failed -> queue.fail(id, outcome.message)
        }
        return finish(queue, result)
    }

    private fun finish(queue: DownloadQueue, result: DownloadResult): DownloadResult {
        store.save(queue)
        return result
    }
}
