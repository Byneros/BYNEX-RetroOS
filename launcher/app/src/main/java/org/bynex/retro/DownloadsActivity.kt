package org.bynex.retro

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Pantalla de descargas (GC-2/GC-3): cola persistente, pausa y reanudación,
 * alta manual de enlaces autorizados e instalación en la biblioteca al
 * completarse.
 *
 * No hay proveedor en línea: el usuario aporta la URL HTTPS, el SHA-256 y la
 * licencia, y BYNEX solo acepta lo que [DownloadRequest] autoriza. Cuando GC-5
 * añada proveedores, esta pantalla ya recibe el mismo contrato.
 */
class DownloadsActivity : Activity() {

    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var adapter: DownloadAdapter
    private lateinit var downloads: AndroidDownloads
    private lateinit var installedGames: InstalledGamesStore

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val controls = HashMap<String, DownloadControl>()
    private val installErrors = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var entries: List<DownloadEntry> = emptyList()
    private var runningId: String? = null
    private var lastProgressPost = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloads)

        downloads = AndroidDownloads(this)
        installedGames = InstalledGamesStore(this)
        list = findViewById(R.id.download_list)
        empty = findViewById(R.id.downloads_empty)
        adapter = DownloadAdapter()
        list.adapter = adapter

        findViewById<Button>(R.id.add_download_button).setOnClickListener { showAddDialog() }
        findViewById<Button>(R.id.refresh_downloads_button).setOnClickListener { refresh() }
        findViewById<Button>(R.id.close_downloads_button).setOnClickListener { finish() }

        refresh()
        // El Game Center puede abrir esta pantalla con una descarga autorizada
        // ya elegida; el formulario se muestra relleno y el usuario confirma.
        DownloadPrefill.from(intent)?.let { showAddDialog(it) }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        // Las descargas activas se pausan: el `.part` queda en disco y la cola se
        // persiste, así que se puede reanudar desde esta pantalla.
        controls.values.forEach { it.pause() }
        executor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------- cola y vista

    private fun refresh() {
        entries = downloads.queue().all().sortedByDescending { it.updatedAt }
        adapter.notifyDataSetChanged()
        empty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
    }

    /** El progreso se guarda en cada bloque; la UI se refresca como mucho 5/s. */
    private fun postProgress() {
        val now = System.currentTimeMillis()
        if (now - lastProgressPost < 200) return
        lastProgressPost = now
        mainHandler.post { refresh() }
    }

    private fun libraryRoot(): File? {
        val path = Settings.effectiveRomRoot(this)
        return if (path.isBlank()) null else File(path)
    }

    private fun isInstalled(entry: DownloadEntry): Boolean {
        val root = libraryRoot() ?: return false
        return LibraryInstaller.isInstalled(entry.request, root)
    }

    private fun start(entry: DownloadEntry) {
        if (runningId != null) {
            Toast.makeText(this, R.string.download_busy, Toast.LENGTH_SHORT).show()
            return
        }
        runningId = entry.request.id
        val control = controls.getOrPut(entry.request.id) { DownloadControl() }
        control.clear()

        executor.execute {
            var installResult: LibraryInstallResult? = null
            val outcome = runCatching {
                downloads.run(entry.request, downloads.queue(), control) { postProgress() }
            }.getOrElse { failure ->
                // Un fallo inesperado no debe dejar la entrada en RUNNING.
                val queue = downloads.queue()
                queue.fail(entry.request.id, failure.message ?: failure.javaClass.simpleName)
                DownloadStore(applicationContext).save(queue)
                null
            }

            if (outcome?.entry?.status == DownloadStatus.COMPLETED) {
                installResult = installIntoLibrary(outcome.entry)
            }

            mainHandler.post {
                runningId = null
                refresh()
                installResult?.let { showInstallToast(it) }
            }
        }
    }

    /**
     * Instala en la biblioteca con [LibraryInstaller] y guarda los metadatos del
     * juego. La carátula local se detecta junto al archivo descargado.
     */
    private fun installIntoLibrary(entry: DownloadEntry): LibraryInstallResult {
        val root = libraryRoot()
            ?: return LibraryInstallResult(InstallProblem.LIBRARY_UNAVAILABLE).also {
                installErrors[entry.request.id] = getString(R.string.download_install_no_root)
            }
        val source = downloads.targetFile(entry.request)
        val result = LibraryInstaller.install(source, entry.request, root)
        when {
            result.ok -> {
                result.target?.let { target ->
                    installedGames.record(LibraryInstaller.metadataOf(entry.request, target))
                }
                // La pantalla principal reescanea al volver, sin «Actualizar».
                Settings.bumpLibraryRevision(this)
                installErrors.remove(entry.request.id)
            }
            result.problem == InstallProblem.ALREADY_INSTALLED ->
                installErrors.remove(entry.request.id)
            else -> installErrors[entry.request.id] =
                describeProblem(result.problem)
        }
        return result
    }

    private fun describeProblem(problem: InstallProblem?): String = when (problem) {
        InstallProblem.SOURCE_MISSING, InstallProblem.NOT_A_FILE ->
            getString(R.string.download_install_source_missing)
        InstallProblem.HASH_MISMATCH -> getString(R.string.download_install_hash)
        InstallProblem.VALIDATION_FAILED -> getString(R.string.download_install_validation)
        InstallProblem.UNKNOWN_SYSTEM -> getString(R.string.download_install_no_system)
        InstallProblem.LIBRARY_UNAVAILABLE -> getString(R.string.download_install_library)
        InstallProblem.INVALID_FILE_NAME -> getString(R.string.download_install_name)
        InstallProblem.DESTINATION_CONFLICT -> getString(R.string.download_install_conflict)
        InstallProblem.COPY_FAILED -> getString(R.string.download_install_copy)
        InstallProblem.ALREADY_INSTALLED -> getString(R.string.download_already_installed_short)
        null -> getString(R.string.download_install_unavailable)
    }

    private fun showInstallToast(result: LibraryInstallResult) {
        val target = result.target?.absolutePath
        val message = when {
            result.ok -> getString(R.string.download_install_ok, target ?: "")
            result.problem == InstallProblem.ALREADY_INSTALLED ->
                getString(R.string.download_install_already, target ?: "")
            target != null -> getString(
                R.string.download_install_failed_status,
                getString(R.string.download_status_completed),
                describeProblem(result.problem)
            )
            else -> describeProblem(result.problem)
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun remove(entry: DownloadEntry) {
        val queue = downloads.queue()
        if (!queue.remove(entry.request.id)) return
        DownloadStore(this).save(queue)
        controls.remove(entry.request.id)
        installErrors.remove(entry.request.id)
        refresh()
    }

    // -------------------------------------------------------------- alta manual

    private fun showAddDialog(prefill: DownloadPrefill = DownloadPrefill()) {
        val density = resources.displayMetrics.density
        val padding = (16 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding, padding, 0)
        }

        val title = EditText(this).apply {
            hint = getString(R.string.download_field_title)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setText(prefill.title)
        }
        val url = EditText(this).apply {
            hint = getString(R.string.download_field_url)
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
            val initial = prefill.url.ifBlank { "https://" }
            setText(initial)
            setSelection(initial.length)
        }
        val sha = EditText(this).apply {
            hint = getString(R.string.download_field_sha)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setText(prefill.sha)
        }
        val fileName = EditText(this).apply {
            hint = getString(R.string.download_field_file)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setText(prefill.fileName)
        }
        val system = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@DownloadsActivity,
                android.R.layout.simple_spinner_dropdown_item,
                RetroSystem.entries.map { it.label }
            )
            prefill.system?.let { setSelection(RetroSystem.entries.indexOf(it)) }
        }
        val confirm = CheckBox(this).apply {
            text = getString(R.string.download_confirm_license)
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.download_field_system)
            setTextColor(getColor(R.color.text_secondary))
        })
        container.addView(system)
        container.addView(title)
        container.addView(url)
        container.addView(sha)
        container.addView(fileName)
        container.addView(confirm)

        val scroll = ScrollView(this).apply { addView(container) }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.download_add_title)
            .setView(scroll)
            .setPositiveButton(R.string.download_add, null)
            .setNegativeButton(R.string.cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val request = buildRequest(
                    title.text.toString(),
                    url.text.toString(),
                    sha.text.toString(),
                    fileName.text.toString(),
                    RetroSystem.entries[system.selectedItemPosition],
                    confirm.isChecked
                )
                if (request == null) return@setOnClickListener
                dialog.dismiss()
                enqueueAndStart(request)
            }
        }
        dialog.show()
    }

    /** Valida el formulario; null si falta algo o no está autorizado. */
    private fun buildRequest(
        title: String,
        url: String,
        sha: String,
        fileName: String,
        system: RetroSystem,
        licenseConfirmed: Boolean
    ): DownloadRequest? {
        val cleanTitle = title.trim()
        val cleanUrl = url.trim()
        val cleanSha = sha.trim().lowercase(Locale.ROOT)
        val cleanName = fileName.trim()

        if (cleanTitle.isEmpty() || !cleanUrl.startsWith("https://") ||
            cleanName.isEmpty() || !Sha256.isValid(cleanSha)
        ) {
            Toast.makeText(this, R.string.download_invalid_fields, Toast.LENGTH_LONG).show()
            return null
        }
        if (DownloadLayout.safeFileName(cleanName) == null) {
            Toast.makeText(this, R.string.download_invalid_fields, Toast.LENGTH_LONG).show()
            return null
        }
        if (!licenseConfirmed) {
            Toast.makeText(this, R.string.download_license_required, Toast.LENGTH_LONG).show()
            return null
        }
        return DownloadRequest(
            id = "manual-" + cleanSha.take(16),
            gameId = "manual:" + cleanSha,
            title = cleanTitle,
            url = cleanUrl,
            sha256 = cleanSha,
            fileName = cleanName,
            license = GameLicense.FREE_AUTHORIZED,
            system = system,
            providerId = "manual"
        )
    }

    private fun enqueueAndStart(request: DownloadRequest) {
        val result = downloads.enqueue(request)
        when {
            result.error == DownloadError.DUPLICATE -> {
                Toast.makeText(this, R.string.download_duplicate, Toast.LENGTH_SHORT).show()
                refresh()
            }
            !result.ok -> {
                Toast.makeText(this, R.string.download_not_authorized, Toast.LENGTH_LONG).show()
            }
            else -> {
                Toast.makeText(this, R.string.download_added, Toast.LENGTH_SHORT).show()
                refresh()
                result.entry?.let { start(it) }
            }
        }
    }

    // ------------------------------------------------------------------ fila

    private inner class DownloadAdapter : BaseAdapter() {
        override fun getCount(): Int = entries.size

        override fun getItem(position: Int): DownloadEntry = entries[position]

        override fun getItemId(position: Int): Long =
            entries[position].request.id.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_download, parent, false)
            val entry = entries[position]

            view.findViewById<TextView>(R.id.download_name).text = entry.request.title
            view.findViewById<TextView>(R.id.download_status).text = statusText(entry)

            val progress = view.findViewById<ProgressBar>(R.id.download_progress)
            val total = entry.totalBytes
            if (entry.status in setOf(DownloadStatus.RUNNING, DownloadStatus.PAUSED) &&
                total != null && total > 0
            ) {
                progress.visibility = View.VISIBLE
                progress.progress = (entry.bytesDownloaded * 100 / total).toInt().coerceIn(0, 100)
            } else {
                progress.visibility = View.GONE
            }

            val action = view.findViewById<Button>(R.id.download_action)
            when (entry.status) {
                DownloadStatus.RUNNING -> {
                    action.visibility = View.VISIBLE
                    action.setText(R.string.download_pause)
                    action.setOnClickListener { controls[entry.request.id]?.pause() }
                }
                DownloadStatus.QUEUED, DownloadStatus.PAUSED -> {
                    action.visibility = View.VISIBLE
                    action.setText(
                        if (entry.status == DownloadStatus.PAUSED) R.string.download_resume
                        else R.string.download_start
                    )
                    action.setOnClickListener { start(entry) }
                }
                else -> action.visibility = View.GONE
            }

            val source = runCatching { downloads.targetFile(entry.request) }.getOrNull()
            view.findViewById<Button>(R.id.download_install).apply {
                visibility = if (entry.status == DownloadStatus.COMPLETED &&
                    !isInstalled(entry) && source?.isFile == true
                ) View.VISIBLE else View.GONE
                setOnClickListener {
                    if (runningId != null) {
                        Toast.makeText(
                            this@DownloadsActivity,
                            R.string.download_busy,
                            Toast.LENGTH_SHORT
                        ).show()
                        return@setOnClickListener
                    }
                    executor.execute {
                        val result = installIntoLibrary(entry)
                        mainHandler.post {
                            refresh()
                            showInstallToast(result)
                        }
                    }
                }
            }

            view.findViewById<Button>(R.id.download_remove).apply {
                visibility = if (entry.status.terminal) View.VISIBLE else View.GONE
                setOnClickListener { remove(entry) }
            }
            return view
        }

        private fun statusText(entry: DownloadEntry): String {
            val label = getString(
                when (entry.status) {
                    DownloadStatus.QUEUED -> R.string.download_status_queued
                    DownloadStatus.RUNNING -> R.string.download_status_running
                    DownloadStatus.PAUSED -> R.string.download_status_paused
                    DownloadStatus.COMPLETED -> R.string.download_status_completed
                    DownloadStatus.FAILED -> R.string.download_status_failed
                    DownloadStatus.CANCELED -> R.string.download_status_canceled
                }
            )
            val total = entry.totalBytes
            val bytes = StorageInfo.formatBytes(entry.bytesDownloaded)
            return when (entry.status) {
                DownloadStatus.RUNNING, DownloadStatus.PAUSED, DownloadStatus.QUEUED ->
                    if (total != null && total > 0) {
                        getString(
                            R.string.download_progress_percent,
                            label,
                            (entry.bytesDownloaded * 100 / total).toInt().coerceIn(0, 100),
                            StorageInfo.formatBytes(total)
                        )
                    } else {
                        getString(R.string.download_progress_bytes, label, bytes)
                    }
                DownloadStatus.COMPLETED -> when {
                    isInstalled(entry) ->
                        getString(R.string.download_installed_status, label)
                    installErrors[entry.request.id]?.isNotBlank() == true ->
                        getString(
                            R.string.download_install_failed_status,
                            label,
                            installErrors[entry.request.id]
                        )
                    else -> label
                }
                DownloadStatus.FAILED ->
                    getString(
                        R.string.download_status_error,
                        label,
                        entry.error ?: getString(R.string.download_install_unavailable)
                    )
                DownloadStatus.CANCELED -> label
            }
        }
    }

    companion object {
        const val EXTRA_TITLE = "org.bynex.retro.extra.DOWNLOAD_TITLE"
        const val EXTRA_URL = "org.bynex.retro.extra.DOWNLOAD_URL"
        const val EXTRA_SHA256 = "org.bynex.retro.extra.DOWNLOAD_SHA256"
        const val EXTRA_SYSTEM = "org.bynex.retro.extra.DOWNLOAD_SYSTEM"
    }
}

/**
 * Datos con los que el Game Center abre el alta manual de una descarga. Solo se
 * aceptan URL HTTPS; el usuario sigue confirmando la licencia en el formulario.
 */
private data class DownloadPrefill(
    val title: String = "",
    val url: String = "",
    val sha: String = "",
    val system: RetroSystem? = null
) {
    val fileName: String
        get() = runCatching {
            url.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() && it.contains('.') }
        }.getOrNull().orEmpty()

    companion object {
        fun from(intent: Intent): DownloadPrefill? {
            val url = intent.getStringExtra(DownloadsActivity.EXTRA_URL).orEmpty().trim()
            if (!url.startsWith("https://")) return null
            val system = intent.getStringExtra(DownloadsActivity.EXTRA_SYSTEM).orEmpty()
            return DownloadPrefill(
                title = intent.getStringExtra(DownloadsActivity.EXTRA_TITLE).orEmpty(),
                url = url,
                sha = intent.getStringExtra(DownloadsActivity.EXTRA_SHA256).orEmpty(),
                system = RetroSystem.entries.firstOrNull { it.name == system }
            )
        }
    }
}
