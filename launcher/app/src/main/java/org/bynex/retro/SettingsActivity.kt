package org.bynex.retro

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.graphics.Typeface
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pantalla de configuración. Todo se guarda localmente; no hay cuentas,
 * telemetría ni red. Exportar/importar usa el selector de documentos de
 * Android, así que el usuario decide dónde queda el archivo.
 */
class SettingsActivity : Activity() {

    private lateinit var romRootInput: EditText
    private lateinit var depthSpinner: Spinner
    private lateinit var immersiveSwitch: Switch
    private lateinit var store: LibraryStore
    private var pendingDiagnosticReport: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        store = LibraryStore(this)

        romRootInput = findViewById(R.id.rom_root_input)
        depthSpinner = findViewById(R.id.depth_spinner)
        immersiveSwitch = findViewById(R.id.immersive_switch)

        romRootInput.setText(Settings.romRoot(this))
        depthSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(
                getString(R.string.depth_system_only),
                getString(R.string.depth_one),
                getString(R.string.depth_two)
            )
        )
        depthSpinner.setSelection(Settings.scanDepth(this))
        immersiveSwitch.isChecked = Settings.immersive(this)

        findViewById<Button>(R.id.cores_button).setOnClickListener { showCores() }
        findViewById<Button>(R.id.core_check_button).setOnClickListener { showCoreCheck() }
        findViewById<Button>(R.id.providers_button).setOnClickListener { showProviders() }
        findViewById<Button>(R.id.retroarch_diag_button).setOnClickListener {
            showRetroArchDiagnostics()
        }
        findViewById<Button>(R.id.library_diag_button).setOnClickListener {
            showLibraryDiagnostics()
        }
        findViewById<Button>(R.id.library_export_button).setOnClickListener {
            exportLibraryDiagnostics()
        }
        findViewById<Button>(R.id.history_button).setOnClickListener { showHistory() }
        findViewById<Button>(R.id.storage_settings_button).setOnClickListener {
            openAndroidSettings(AndroidSettings.ACTION_INTERNAL_STORAGE_SETTINGS)
        }
        findViewById<Button>(R.id.app_settings_button).setOnClickListener {
            openAndroidSettings(
                AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
        }
        findViewById<Button>(R.id.home_settings_button).setOnClickListener {
            openAndroidSettings(AndroidSettings.ACTION_HOME_SETTINGS)
        }
        findViewById<Button>(R.id.export_button).setOnClickListener { exportConfig() }
        findViewById<Button>(R.id.import_button).setOnClickListener { importConfig() }
        findViewById<Button>(R.id.save_button).setOnClickListener { saveAndFinish() }
        findViewById<Button>(R.id.cancel_button).setOnClickListener { finish() }

        renderEmulators()
        renderVersion()
    }

    override fun onResume() {
        super.onResume()
        LaunchLog.onHostResumed(this)
    }

    override fun onPause() {
        LaunchLog.onHostPaused(this)
        super.onPause()
    }

    private fun saveAndFinish() {
        val path = romRootInput.text.toString().trim()
        Settings.setRomRoot(this, path)
        Settings.setScanDepth(this, depthSpinner.selectedItemPosition)
        Settings.setImmersive(this, immersiveSwitch.isChecked)
        if (path.isNotBlank() && !File(path).isDirectory) {
            Toast.makeText(this, R.string.storage_unavailable, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    // ------------------------------------------------------------- emuladores

    private fun renderEmulators() {
        val installed = EmulatorRegistry.detect(packageManager)
        val text = buildString {
            appendLine(getString(R.string.emulators_header))
            if (installed.isEmpty()) {
                append(getString(R.string.no_emulators))
            } else {
                installed.forEach { emulator ->
                    append("• ")
                    append(emulator.label)
                    append(" ")
                    append(emulator.versionName ?: "—")
                    append(" (")
                    append(
                        getString(
                            if (emulator.directRomLaunch) R.string.emulator_direct
                            else R.string.emulator_manual
                        )
                    )
                    append(")")
                    appendLine()
                }
            }
        }.trim()
        findViewById<TextView>(R.id.emulators_view).text = text
    }

    private fun renderVersion() {
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "—"
        findViewById<TextView>(R.id.version_view).text =
            getString(R.string.version_label, version, Build.VERSION.RELEASE)
    }

    // ------------------------------------------------------------------ cores

    private fun showCores() {
        val labels = RetroSystem.entries
            .map { it.label + " — " + Settings.coreFor(this, it) }
            .toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.cores_button)
            .setItems(labels) { _, which -> editCore(RetroSystem.entries[which]) }
            .setNeutralButton(R.string.cores_dir_short) { _, _ -> editCoresDir() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun editCore(system: RetroSystem) {
        val input = EditText(this).apply {
            setText(Settings.coreFor(this@SettingsActivity, system))
            hint = getString(R.string.core_hint)
            setSelection(text.length)
        }
        val recommended = getString(R.string.core_recommended, system.core)
        val message = TextView(this).apply {
            text = recommended + "\n" + getString(R.string.core_normalization)
            setTextColor(this@SettingsActivity.getColor(R.color.text_secondary))
            textSize = 13f
        }
        val horizontal = (16 * resources.displayMetrics.density).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(horizontal, horizontal, horizontal, 0)
            addView(message)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cores_title, system.label))
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ -> saveCore(system, input.text.toString()) }
            .setNeutralButton(R.string.reset_core) { _, _ ->
                Settings.resetCore(this, system)
                Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Guarda el núcleo ya normalizado; nunca deja una ruta o nombre inválido. */
    private fun saveCore(system: RetroSystem, raw: String) {
        val normalized = RetroArchContract.normalizeCoreFileName(raw)
        if (normalized == null) {
            Toast.makeText(this, R.string.core_invalid_saved, Toast.LENGTH_LONG).show()
            return
        }
        Settings.setCoreFor(this, system, normalized)
        Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------- diagnóstico cores

    private fun showRetroArchDiagnostics() {
        val installed = EmulatorRegistry.detect(packageManager)
            .firstOrNull { it.id == RetroArchAdapter.id }
        val report = buildString {
            if (installed == null) {
                appendLine(getString(R.string.diag_not_installed))
            } else {
                appendLine(
                    getString(
                        R.string.diag_installed,
                        installed.label,
                        installed.versionName ?: "—",
                        installed.packageName
                    )
                )
                appendLine()
                for (system in RetroSystem.entries) {
                    val coreName = Settings.coreFor(this@SettingsActivity, system)
                    val core = RetroArchCores.resolve(
                        this@SettingsActivity,
                        installed.packageName,
                        coreName
                    )
                    appendLine(
                        getString(R.string.diag_core_line, system.label, coreName, describeCore(core))
                    )
                }
                appendLine()
                val overrides = Settings.romOverrides(this@SettingsActivity)
                if (overrides.isNotEmpty()) {
                    appendLine(getString(R.string.diag_game_cores, overrides.size))
                    overrides.toSortedMap().forEach { (path, core) ->
                        appendLine("  " + File(path).name + ": " + core)
                    }
                    appendLine()
                }
            }
            appendLine(getString(R.string.diag_contract))
            appendLine()
            appendLine(getString(R.string.diag_launches))
            val lines = LaunchLog.recent(this@SettingsActivity)
            append(if (lines.isEmpty()) getString(R.string.diag_no_launches) else lines.joinToString("\n"))
        }

        val horizontal = (14 * resources.displayMetrics.density).toInt()
        val body = TextView(this).apply {
            text = report
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(this@SettingsActivity.getColor(R.color.text_secondary))
            setPadding(horizontal, horizontal, horizontal, 0)
        }
        val scroll = ScrollView(this).apply { addView(body) }

        AlertDialog.Builder(this)
            .setTitle(R.string.diag_title)
            .setView(scroll)
            .setPositiveButton(R.string.cores_dir_short) { _, _ -> editCoresDir() }
            .setNeutralButton(R.string.confirm_run) { _, _ -> confirmLastRun() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun describeCore(core: CoreResolution?): String = when {
        core == null -> getString(R.string.diag_core_invalid)
        core.availability == CoreAvailability.PRESENT ->
            getString(R.string.diag_core_present, core.path)
        core.availability == CoreAvailability.MISSING ->
            getString(R.string.diag_core_missing, core.path)
        else -> getString(
            R.string.diag_core_unverified,
            core.coreDir,
            describeSource(core.coreDirSource)
        )
    }

    private fun describeSource(source: CoreDirSource): String = when (source) {
        CoreDirSource.CONFIGURED -> getString(R.string.diag_source_configured)
        CoreDirSource.RETROARCH_CONFIG -> getString(R.string.diag_source_config)
        CoreDirSource.DEFAULT_APP_DIR -> getString(R.string.diag_source_default)
    }

    private fun editCoresDir() {
        val installed = EmulatorRegistry.detect(packageManager)
            .firstOrNull { it.id == RetroArchAdapter.id }
        val input = EditText(this).apply {
            setText(Settings.retroarchCoresDir(this@SettingsActivity))
            hint = installed?.packageName
                ?.let { RetroArchContract.defaultCoreDir(it) }
                ?: getString(R.string.cores_dir_hint)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.cores_dir_title)
            .setView(input)
            .setMessage(R.string.cores_dir_message)
            .setPositiveButton(R.string.save) { _, _ ->
                Settings.setRetroarchCoresDir(this, input.text.toString())
                Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.reset_core) { _, _ ->
                Settings.setRetroarchCoresDir(this, "")
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmLastRun() {
        val attempt = LaunchLog.confirmRun(this)
        // Un juego confirmado por el usuario demuestra que ese núcleo funciona:
        // no tiene sentido volver a preguntar «núcleo sin verificar» por él.
        attempt?.coreFile?.let { Settings.acknowledgeCoreWarning(this, it) }
        Toast.makeText(
            this,
            if (attempt == null) R.string.run_none_pending else R.string.run_confirmed,
            Toast.LENGTH_LONG
        ).show()
    }

    /**
     * Comprobación directa del núcleo NES (FCEUmm): estado real según lo que
     * BYNEX puede leer y pasos para instalarlo desde RetroArch.
     */
    private fun showCoreCheck() {
        val system = RetroSystem.NES
        val coreName = Settings.coreFor(this, system)
        val installed = EmulatorRegistry.detect(packageManager)
            .firstOrNull { it.id == RetroArchAdapter.id }

        val body = buildString {
            if (installed == null) {
                appendLine(getString(R.string.core_check_file, coreName))
                appendLine(getString(R.string.core_check_no_retroarch))
            } else {
                val core = RetroArchCores.resolve(
                    this@SettingsActivity,
                    installed.packageName,
                    coreName
                )
                appendLine(getString(R.string.core_check_file, coreName))
                appendLine(describeCore(core))
                appendLine()
                appendLine(getString(R.string.core_check_howto))
            }
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(getString(R.string.core_check_title, system.label))
            .setMessage(body)
            .setNegativeButton(R.string.close, null)
        if (installed != null) {
            builder.setNeutralButton(R.string.open_emulator) { _, _ ->
                EmulatorLauncher.openEmulator(this, RetroArchAdapter.id)
            }
        }
        builder.show()
    }

    /**
     * Valida el `assets/providers.json` incluido en este APK y explica sus
     * errores. Es de solo lectura: el archivo se cambia al compilar, no en el
     * teléfono. Sin ese asset el Game Center no consulta ninguna red.
     */
    private fun showProviders() {
        val json = runCatching {
            assets.open(GitHubProviderConfig.ASSET_NAME).bufferedReader().use { it.readText() }
        }.getOrNull()

        AlertDialog.Builder(this)
            .setTitle(R.string.providers_title)
            .setMessage(GitHubProviderConfig.summarize(json).text())
            .setPositiveButton(R.string.close, null)
            .show()
    }

    // --------------------------------------------------- diagnóstico biblioteca

    /**
     * Escaneo de solo lectura que explica por qué la biblioteca está vacía:
     * existencia, legibilidad, ruta canónica, permiso de almacenamiento,
     * carpetas de sistema y motivos de rechazo. Se ejecuta fuera del hilo de UI.
     */
    private fun showLibraryDiagnostics() {
        scanForDiagnostics { rootPath, depth, result ->
            showLibraryDiagnosticsDialog(rootPath, depth, result)
        }
    }

    /**
     * Exporta el mismo diagnóstico a un archivo elegido por el usuario con el
     * selector de documentos. El contenido no sale del dispositivo salvo que el
     * usuario lo comparta; no incluye datos personales ni contenido de ROMs.
     */
    private fun exportLibraryDiagnostics() {
        scanForDiagnostics { rootPath, depth, result ->
            pendingDiagnosticReport = buildLibraryReport(rootPath, depth, result)
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/plain"
                putExtra(Intent.EXTRA_TITLE, "bynex-library-diagnostic.txt")
            }
            runCatching { startActivityForResult(intent, REQUEST_EXPORT_DIAGNOSTIC) }
                .onFailure {
                    pendingDiagnosticReport = null
                    showConfigError()
                }
        }
    }

    /** Escaneo de solo lectura fuera del hilo de UI, compartido por ver y exportar. */
    private fun scanForDiagnostics(onReady: (String, Int, ScanResult?) -> Unit) {
        val rootPath = Settings.effectiveRomRoot(this)
        val depth = Settings.scanDepth(this)
        Toast.makeText(this, R.string.scanning, Toast.LENGTH_SHORT).show()

        Thread {
            val result = runCatching {
                RomScanner.scanDetailed(File(rootPath), depth)
            }.getOrElse { error ->
                LibraryScanLog.scanFailed(error)
                null
            }
            if (result != null) LibraryScanLog.scanFinished(result)
            runOnUiThread { onReady(rootPath, depth, result) }
        }.start()
    }

    /** Texto del diagnóstico: cabecera con versión y estado completo de la biblioteca. */
    private fun buildLibraryReport(rootPath: String, depth: Int, result: ScanResult?): String {
        val yes = getString(R.string.library_diag_yes)
        val no = getString(R.string.library_diag_no)
        val diagnostics = result?.diagnostics
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "—"
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())

        return buildString {
            appendLine(
                getString(R.string.library_diag_export_header, version, Build.VERSION.RELEASE, stamp)
            )
            appendLine()
            if (diagnostics == null) {
                appendLine(getString(R.string.storage_unavailable))
            } else {
                appendLine(getString(R.string.library_diag_root, diagnostics.rootPath))
                appendLine(
                    getString(
                        R.string.library_diag_exists,
                        if (diagnostics.rootExists) yes else no,
                        if (diagnostics.rootIsDirectory) yes else no,
                        if (diagnostics.rootReadable) yes else no
                    )
                )
                appendLine(getString(R.string.library_diag_canonical, diagnostics.rootCanonicalPath))
                appendLine(getString(R.string.library_diag_status, diagnostics.status.name))
                appendLine(
                    getString(
                        R.string.library_diag_storage_manager,
                        if (runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)) yes else no
                    )
                )
                appendLine(
                    getString(
                        R.string.library_diag_systems,
                        diagnostics.systemsFound.joinToString(", ") { it.label }
                            .ifEmpty { getString(R.string.library_diag_none) }
                    )
                )
                appendLine(
                    getString(
                        R.string.library_diag_counts,
                        diagnostics.filesSeen,
                        diagnostics.accepted,
                        diagnostics.rejected.size,
                        diagnostics.inaccessible.size
                    )
                )
                appendLine(getString(R.string.library_diag_depth, depth))
                appendLine(getString(R.string.library_diag_duration, diagnostics.durationMs))
                appendLine(
                    getString(
                        R.string.library_diag_filters,
                        Settings.systemFilter(this@SettingsActivity)?.name
                            ?: getString(R.string.all_systems),
                        if (Settings.favoritesOnly(this@SettingsActivity)) yes else no
                    )
                )
                for ((reason, count) in diagnostics.rejectedByReason) {
                    appendLine("  motivo ${reason.label}: $count")
                }
                if (diagnostics.inaccessible.isNotEmpty()) {
                    appendLine("  inaccesibles: " + diagnostics.inaccessible.joinToString(", "))
                }
                diagnostics.error?.let { appendLine("  error: $it") }
                appendLine()
                if (result.roms.isEmpty()) {
                    appendLine(getString(R.string.library_diag_no_items))
                } else {
                    result.roms.take(50).forEach { rom ->
                        appendLine("• ${rom.system.label}: ${rom.file.name}")
                    }
                    if (result.roms.size > 50) {
                        appendLine("…  +${result.roms.size - 50}")
                    }
                }
            }
        }.trim()
    }

    private fun showLibraryDiagnosticsDialog(rootPath: String, depth: Int, result: ScanResult?) {
        val report = buildLibraryReport(rootPath, depth, result)

        val horizontal = (14 * resources.displayMetrics.density).toInt()
        val body = TextView(this).apply {
            text = report
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(getColor(R.color.text_secondary))
            setPadding(horizontal, horizontal, horizontal, 0)
        }
        val scroll = ScrollView(this).apply { addView(body) }

        AlertDialog.Builder(this)
            .setTitle(R.string.library_diag_title)
            .setView(scroll)
            .setPositiveButton(R.string.grant_all_files) { _, _ -> openAllFilesAccess() }
            .setNeutralButton(R.string.refresh_library) { _, _ -> showLibraryDiagnostics() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    /** Abre la pantalla de «Acceso a todos los archivos» de esta app. */
    private fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            openAndroidSettings(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            return
        }
        openAndroidSettings(
            AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:$packageName")
        )
    }

    // --------------------------------------------------------------- historial

    private fun showHistory() {
        val entries = store.history()
        if (entries.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(R.string.history_title)
                .setMessage(R.string.no_history)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val labels = entries.map {
            File(it.path).name + "  ·  " + format.format(Date(it.playedAt))
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.history_title)
            .setItems(labels) { _, which -> playFromHistory(entries[which]) }
            .setNeutralButton(R.string.clear_history) { _, _ ->
                store.clearHistory()
                Toast.makeText(this, R.string.no_history, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun playFromHistory(entry: HistoryEntry) {
        val file = File(entry.path)
        if (!file.isFile) {
            Toast.makeText(this, R.string.storage_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        val system = RetroSystem.entries.firstOrNull { system ->
            entry.path.contains(File.separator + system.folder + File.separator)
        }
        if (system == null) {
            EmulatorLauncher.openWith(this, Rom(file, RetroSystem.NES))
            return
        }
        val rom = Rom(file, system)
        val report = EmulatorLauncher.launch(this, rom, Settings.coreFor(this, rom))
        when {
            report == null ->
                Toast.makeText(this, R.string.emulator_missing, Toast.LENGTH_LONG).show()
            report.coreProblem == CoreProblem.CORE_MISSING ->
                Toast.makeText(this, R.string.core_missing_toast, Toast.LENGTH_LONG).show()
            !report.intentSent ->
                Toast.makeText(this, R.string.launch_failed_title, Toast.LENGTH_LONG).show()
            else -> {
                LaunchLog.onIntentSent(this, report.toAttempt(rom))
                if (!report.direct) {
                    Toast.makeText(
                        this,
                        getString(R.string.manual_open, report.emulatorLabel, rom.file.name),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    // ------------------------------------------------------- importar/exportar

    private fun exportConfig() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "bynex-retro-config.txt")
        }
        runCatching { startActivityForResult(intent, REQUEST_EXPORT) }
            .onFailure { showConfigError() }
    }

    private fun importConfig() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
        }
        runCatching { startActivityForResult(intent, REQUEST_IMPORT) }
            .onFailure { showConfigError() }
    }

    @Deprecated("Compatibilidad con API 26 sin dependencia de androidx.activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_EXPORT -> runCatching {
                store.writeExport(uri, contentResolver, Settings.exportPayload(this))
                Toast.makeText(this, R.string.config_exported, Toast.LENGTH_LONG).show()
            }.onFailure { showConfigError() }

            REQUEST_EXPORT_DIAGNOSTIC -> runCatching {
                val report = pendingDiagnosticReport
                    ?: throw IllegalStateException("sin diagnóstico")
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(report) }
                    ?: throw IllegalStateException("sin salida")
                Toast.makeText(this, R.string.diagnostic_exported, Toast.LENGTH_LONG).show()
            }.onFailure { showConfigError() }.also { pendingDiagnosticReport = null }

            REQUEST_IMPORT -> runCatching {
                val text = contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() }
                    ?: throw IllegalStateException("sin contenido")
                val values = parseConfig(text)
                applyImported(values)
                store.importFromFile(uri, contentResolver)
                Toast.makeText(this, R.string.config_imported, Toast.LENGTH_LONG).show()
                refreshFieldsFromSettings()
            }.onFailure { showConfigError() }
        }
    }

    private fun parseConfig(text: String): Map<String, String> = buildMap {
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val index = line.indexOf('=')
            if (index <= 0) continue
            put(line.substring(0, index).lowercase(), line.substring(index + 1))
        }
    }

    private fun applyImported(values: Map<String, String>) {
        values["rom_root"]?.let { Settings.setRomRoot(this, it) }
        values["retroarch_cores_dir"]?.let { Settings.setRetroarchCoresDir(this, it) }
        values["scan_depth"]?.toIntOrNull()?.let { Settings.setScanDepth(this, it) }
        values["immersive"]?.toBooleanStrictOrNull()?.let { Settings.setImmersive(this, it) }
        values["favorites_only"]?.toBooleanStrictOrNull()
            ?.let { Settings.setFavoritesOnly(this, it) }
        values["sort"]?.let { name ->
            runCatching { SortOrder.valueOf(name) }
                .onSuccess { Settings.setSortOrder(this, it) }
        }
        values["system_filter"]?.let { name ->
            runCatching { RetroSystem.valueOf(name) }
                .onSuccess { Settings.setSystemFilter(this, it) }
                .onFailure { Settings.setSystemFilter(this, null) }
        }
        for (system in RetroSystem.entries) {
            val core = values["core_" + system.name.lowercase()] ?: continue
            Settings.setCoreFor(this, system, core)
        }
        for ((key, value) in values) {
            if (!key.startsWith("core_rom_")) continue
            val path = CoreOverrideKeys.pathFromExportValue(value) ?: continue
            val core = CoreOverrideKeys.coreFromExportValue(value)
            if (core.isNotBlank()) Settings.setCoreOverride(this, path, core)
        }
    }

    private fun refreshFieldsFromSettings() {
        romRootInput.setText(Settings.romRoot(this))
        depthSpinner.setSelection(Settings.scanDepth(this))
        immersiveSwitch.isChecked = Settings.immersive(this)
    }

    private fun showConfigError() {
        Toast.makeText(this, R.string.config_error, Toast.LENGTH_LONG).show()
    }

    private fun openAndroidSettings(action: String, data: Uri? = null) {
        val intent = Intent(action).apply {
            if (data != null) setData(data)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(intent) }
            .onFailure {
                runCatching { startActivity(Intent(AndroidSettings.ACTION_SETTINGS)) }
            }
    }

    companion object {
        private const val REQUEST_EXPORT = 1001
        private const val REQUEST_IMPORT = 1002
        private const val REQUEST_EXPORT_DIAGNOSTIC = 1003
    }
}
