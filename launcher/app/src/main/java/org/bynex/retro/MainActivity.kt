package org.bynex.retro

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var status: TextView
    private lateinit var search: EditText
    private lateinit var systemSpinner: Spinner
    private lateinit var sortSpinner: Spinner
    private lateinit var favoritesButton: Button
    private lateinit var batteryView: TextView
    private lateinit var storageView: TextView
    private lateinit var progress: android.widget.ProgressBar
    private lateinit var filtersView: TextView
    private lateinit var emptyAction: Button
    private lateinit var adapter: RomAdapter
    private lateinit var store: LibraryStore
    private lateinit var installedGames: InstalledGamesStore

    private var scan: ScanResult = ScanResult(emptyList())
    private var visibleRoms: List<Rom> = emptyList()
    private var selectedSystem: RetroSystem? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scanGeneration = ScanGeneration()
    private var scanning = false
    private var lastScanError: String? = null
    private var lastScanSignature: String? = null

    private val covers = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            intent ?: return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                val percent = level * 100 / scale
                val charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0) in setOf(
                    BatteryManager.BATTERY_STATUS_CHARGING,
                    BatteryManager.BATTERY_STATUS_FULL
                )
                batteryView.text = if (charging) "$percent% ⚡" else "$percent%"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        list = findViewById(R.id.rom_list)
        empty = findViewById(R.id.empty_view)
        status = findViewById(R.id.status_view)
        search = findViewById(R.id.search_view)
        systemSpinner = findViewById(R.id.system_filter)
        sortSpinner = findViewById(R.id.sort_filter)
        favoritesButton = findViewById(R.id.favorites_button)
        batteryView = findViewById(R.id.battery_view)
        storageView = findViewById(R.id.storage_view)
        progress = findViewById(R.id.scan_progress)
        filtersView = findViewById(R.id.filters_view)
        emptyAction = findViewById(R.id.empty_action_button)
        store = LibraryStore(this)
        installedGames = InstalledGamesStore(this)
        adapter = RomAdapter()
        list.adapter = adapter

        list.setOnItemClickListener { _, _, position, _ ->
            visibleRoms.getOrNull(position)?.let { play(it) }
        }
        list.setOnItemLongClickListener { _, _, position, _ ->
            visibleRoms.getOrNull(position)?.let { showRomMenu(it) }
            true
        }
        list.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val rom = list.selectedItem as? Rom
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_Y -> if (rom != null) toggleFavorite(rom)
                KeyEvent.KEYCODE_BUTTON_X -> if (rom != null) EmulatorLauncher.openWith(this, rom)
                else -> return@setOnKeyListener false
            }
            true
        }

        setupSystemSpinner()
        setupSortSpinner()
        setupFavoritesButton()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) = applyQuery()
        })

        findViewById<Button>(R.id.settings_button).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.game_center_button).setOnClickListener {
            startActivity(Intent(this, GameCenterActivity::class.java))
        }
        findViewById<Button>(R.id.downloads_button).setOnClickListener {
            startActivity(Intent(this, DownloadsActivity::class.java))
        }
        findViewById<Button>(R.id.exit_button).setOnClickListener { showExitDialog() }
        findViewById<Button>(R.id.refresh_button).setOnClickListener { refreshLibrary() }
        findViewById<Button>(R.id.reset_filters_button).setOnClickListener { resetFilters() }
        emptyAction.setOnClickListener {
            when {
                visibleRoms.isEmpty() && scan.roms.isNotEmpty() -> resetFilters()
                scan.diagnostics.isPermissionProblem -> ensureStorageAccess()
                else -> refreshLibrary()
            }
        }

        ensureStorageAccess()
        list.requestFocus()
        refreshLibrary()
    }

    override fun onResume() {
        super.onResume()
        LaunchLog.onHostResumed(this)
        applyImmersiveMode()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        // Al volver de Ajustes solo se reescanea si cambió la raíz o la
        // profundidad, o si el último intento no llegó a leer la biblioteca.
        // Para releer el disco (ROMs nuevas) existe «Actualizar biblioteca».
        refreshIfNeeded()
    }

    private fun refreshIfNeeded() {
        if (scanning) return
        val changed = Settings.scanSignature(this) != lastScanSignature
        val retry = scan.roms.isEmpty() &&
            scan.diagnostics.status != ScanStatus.ROOT_NOT_CONFIGURED
        if (changed || retry) {
            refreshLibrary()
        } else {
            LibraryScanLog.scanSkipped("sin cambios de ajustes")
        }
    }

    override fun onPause() {
        LaunchLog.onHostPaused(this)
        runCatching { unregisterReceiver(batteryReceiver) }
        super.onPause()
    }

    override fun onDestroy() {
        scanGeneration.invalidate()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_MENU -> {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
        KeyEvent.KEYCODE_BACK -> {
            showExitDialog()
            true
        }
        else -> super.onKeyDown(keyCode, event)
    }

    // ---------------------------------------------------------------- escaneo

    private fun refreshLibrary() {
        val rootPath = Settings.effectiveRomRoot(this)
        val generation = scanGeneration.next()
        val depth = Settings.scanDepth(this)
        lastScanSignature = Settings.scanSignature(this)
        lastScanError = null

        if (rootPath.isBlank()) {
            scanning = false
            scan = ScanResult(
                emptyList(),
                diagnostics = ScanDiagnostics(status = ScanStatus.ROOT_NOT_CONFIGURED)
            )
            LibraryScanLog.scanSkipped("sin raíz configurada")
            renderScanning(false)
            applyQuery()
            storageView.text = getString(R.string.indicator_placeholder)
            return
        }

        val root = File(rootPath)
        scanning = true
        renderScanning(true)
        LibraryScanLog.scanStarted(rootPath, depth)

        executor.execute {
            val result = try {
                RomScanner.scanDetailed(root, depth)
            } catch (e: Exception) {
                LibraryScanLog.scanFailed(e)
                mainHandler.post {
                    if (!scanGeneration.isCurrent(generation) || isFinishing || isDestroyed) return@post
                    scanning = false
                    lastScanError = e.message ?: e.javaClass.simpleName
                    scan = ScanResult(emptyList())
                    renderScanning(false)
                    applyQuery()
                }
                return@execute
            }
            LibraryScanLog.scanFinished(result)
            mainHandler.post {
                if (!scanGeneration.isCurrent(generation) || isFinishing || isDestroyed) return@post
                scanning = false
                scan = result
                renderScanning(false)
                applyQuery()
                updateStorage(root)
            }
        }
    }

    private fun renderScanning(active: Boolean) {
        progress.visibility = if (active) View.VISIBLE else View.GONE
        if (active) {
            status.text = getString(R.string.scanning)
            empty.visibility = View.GONE
            emptyAction.visibility = View.GONE
        }
    }

    /** Aplica búsqueda, filtros y orden y vuelve a pintar estado y mensajes. */
    private fun applyQuery() {
        val favorites = store.favorites()
        visibleRoms = LibraryCatalog.query(
            roms = scan.roms,
            text = search.text.toString(),
            system = selectedSystem,
            favoritesOnly = favoritesButton.isSelected,
            favorites = favorites,
            sort = currentSort(),
            recentPaths = store.recentPaths()
        )
        adapter.roms = visibleRoms
        adapter.notifyDataSetChanged()

        val rootPath = Settings.effectiveRomRoot(this)
        LibraryScanLog.filterApplied(
            total = scan.roms.size,
            visible = visibleRoms.size,
            system = selectedSystem,
            favoritesOnly = favoritesButton.isSelected,
            text = search.text.toString()
        )
        renderFilters()
        renderStatus(rootPath)
        renderEmpty(rootPath)
    }

    private fun renderStatus(rootPath: String) {
        if (scanning) return
        status.text = when {
            lastScanError != null -> getString(R.string.empty_scan_error, lastScanError)
            rootPath.isBlank() -> ""
            scan.roms.isEmpty() -> ""
            else -> buildSummary()
        }
    }

    private fun renderFilters() {
        val chips = activeFilters()
        if (chips.isEmpty()) {
            filtersView.visibility = View.GONE
        } else {
            filtersView.visibility = View.VISIBLE
            filtersView.text = getString(R.string.filters_active, chips.joinToString(" · "))
        }
    }

    private fun activeFilters(): List<String> = buildList {
        selectedSystem?.let { add(getString(R.string.filter_system_chip, it.label)) }
        if (favoritesButton.isSelected) add(getString(R.string.filter_favorites_chip))
        val text = search.text.toString().trim()
        if (text.isNotEmpty()) add(getString(R.string.filter_search_chip, text))
    }

    private fun renderEmpty(rootPath: String) {
        val diagnostics = scan.diagnostics
        val hiddenByFilters = scan.roms.isNotEmpty() && visibleRoms.isEmpty()
        val show = visibleRoms.isEmpty() && !scanning
        empty.visibility = if (show) View.VISIBLE else View.GONE
        emptyAction.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) return

        empty.text = when {
            lastScanError != null -> getString(R.string.empty_scan_error, lastScanError)
            rootPath.isBlank() -> getString(R.string.no_folder)
            diagnostics.status == ScanStatus.ROOT_MISSING ->
                getString(R.string.empty_root_missing, rootPath)
            diagnostics.status == ScanStatus.ROOT_NOT_DIRECTORY ->
                getString(R.string.empty_root_not_directory, rootPath)
            diagnostics.status == ScanStatus.ROOT_UNREADABLE ->
                getString(R.string.empty_root_unreadable, rootPath)
            diagnostics.status == ScanStatus.NO_SYSTEM_FOLDERS ->
                getString(R.string.empty_no_system_folders, rootPath)
            hiddenByFilters -> getString(R.string.no_results)
            else -> getString(R.string.no_roms, rootPath)
        }
        emptyAction.text = when {
            lastScanError != null -> getString(R.string.refresh_library)
            hiddenByFilters -> getString(R.string.reset_filters)
            diagnostics.isPermissionProblem -> getString(R.string.grant_all_files)
            else -> getString(R.string.refresh_library)
        }
    }

    private fun buildSummary(): String = getString(
        R.string.summary_totals,
        visibleRoms.size,
        scan.roms.size,
        store.favorites().count { favorite ->
            scan.roms.any { it.file.absolutePath == favorite }
        },
        scan.duplicates.size
    ) + if (scan.inaccessible.isNotEmpty()) {
        getString(R.string.summary_inaccessible, scan.inaccessible.size)
    } else {
        ""
    } + if (scan.truncated) getString(R.string.summary_truncated) else ""

    /** Limpia búsqueda, sistema y favoritos sin tocar favoritos guardados ni orden. */
    private fun resetFilters() {
        if (search.text.isNotEmpty()) search.setText("")
        selectedSystem = null
        Settings.setSystemFilter(this, null)
        if (systemSpinner.selectedItemPosition != 0) systemSpinner.setSelection(0)
        favoritesButton.isSelected = false
        Settings.setFavoritesOnly(this, false)
        renderFavoritesButton()
        applyQuery()
    }

    private fun updateStorage(root: File) {
        val stats = StorageInfo.of(root)
        storageView.text = if (stats == null) {
            getString(R.string.storage_unavailable)
        } else {
            StorageInfo.describeFree(stats.first, stats.second)
        }
    }

    // ------------------------------------------------------------- preferencias

    private fun setupSystemSpinner() {
        val labels = listOf(getString(R.string.all_systems)) + RetroSystem.entries.map { it.label }
        systemSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
        selectedSystem = Settings.systemFilter(this)
        if (selectedSystem != null) {
            systemSpinner.setSelection(RetroSystem.entries.indexOf(selectedSystem) + 1)
        }
        systemSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedSystem = if (position == 0) null else RetroSystem.entries[position - 1]
                Settings.setSystemFilter(this@MainActivity, selectedSystem)
                applyQuery()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupSortSpinner() {
        val labels = listOf(
            getString(R.string.sort_name),
            getString(R.string.sort_system),
            getString(R.string.sort_recent)
        )
        sortSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            labels
        )
        sortSpinner.setSelection(Settings.sortOrder(this).ordinal)
        sortSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                Settings.setSortOrder(this@MainActivity, SortOrder.entries[position])
                applyQuery()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun currentSort(): SortOrder =
        SortOrder.entries.getOrElse(sortSpinner.selectedItemPosition) { SortOrder.NAME }

    private fun setupFavoritesButton() {
        favoritesButton.isSelected = Settings.favoritesOnly(this)
        renderFavoritesButton()
        favoritesButton.setOnClickListener {
            favoritesButton.isSelected = !favoritesButton.isSelected
            Settings.setFavoritesOnly(this, favoritesButton.isSelected)
            renderFavoritesButton()
            applyQuery()
        }
    }

    private fun renderFavoritesButton() {
        favoritesButton.setText(
            if (favoritesButton.isSelected) R.string.favorites_button_on
            else R.string.favorites_button
        )
        favoritesButton.alpha = if (favoritesButton.isSelected) 1f else 0.75f
    }

    // ------------------------------------------------------------ interacción

    private fun play(rom: Rom) {
        val coreName = Settings.coreFor(this, rom)
        // Antes de enviar nada: si la carpeta privada de RetroArch impide saber
        // si el núcleo existe, se avisa. Lanzar a ciegas produce la pantalla
        // negra documentada en diagnostics/sprint1-acceptance-2026-11-25.md.
        val unverified = EmulatorLauncher.unverifiedCore(this, coreName)
        if (unverified != null && !Settings.isCoreWarningAcknowledged(this, coreName)) {
            showUnverifiedCoreDialog(rom, coreName, unverified)
            return
        }
        launchRom(rom, coreName)
    }

    /** Diálogo previo con la salida real: instalar el núcleo en RetroArch. */
    private fun showUnverifiedCoreDialog(
        rom: Rom,
        coreName: String,
        core: CoreResolution
    ) {
        AlertDialog.Builder(this)
            .setTitle(R.string.core_unverified_title)
            .setMessage(getString(R.string.core_unverified_message, core.fileName, core.coreDir))
            .setPositiveButton(R.string.launch_anyway) { _, _ ->
                Settings.acknowledgeCoreWarning(this, coreName)
                launchRom(rom, coreName)
            }
            .setNeutralButton(R.string.open_emulator) { _, _ ->
                EmulatorLauncher.openEmulator(this)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun launchRom(rom: Rom, coreName: String) {
        val report = EmulatorLauncher.launch(this, rom, coreName)
        when {
            report == null -> showMissingEmulatorDialog(rom)
            report.coreProblem == CoreProblem.INVALID_NAME -> showCoreProblemDialog(rom, report)
            report.coreProblem == CoreProblem.CORE_MISSING -> showCoreProblemDialog(rom, report)
            !report.intentSent -> showLaunchFailedDialog(rom, report)
            else -> {
                // El historial se escribe solo cuando el Intent salió: es un
                // intento de lanzamiento, no una ejecución confirmada.
                store.recordPlayed(rom.file.absolutePath)
                val attempt = report.toAttempt(rom)
                LaunchLog.onIntentSent(this, attempt)
                if (report.emulatorId == RetroArchAdapter.id && !report.romSaf) {
                    // Sin concesión SAF, RetroArch 1.22.2 no puede abrir la ruta
                    // y deja la ventana en negro; se explica cómo habilitarla.
                    Toast.makeText(this, R.string.saf_access_missing, Toast.LENGTH_LONG).show()
                }
                if (!report.direct) {
                    Toast.makeText(
                        this,
                        getString(R.string.manual_open, report.emulatorLabel, rom.file.name),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        applyQuery()
    }

    /**
     * Núcleo ausente o no válido: no se envía el Intent (evita la ventana negra
     * de RetroArch) y se ofrecen las salidas manuales.
     */
    private fun showCoreProblemDialog(rom: Rom, report: LaunchReport) {
        val invalid = report.coreProblem == CoreProblem.INVALID_NAME
        val core = report.core
        AlertDialog.Builder(this)
            .setTitle(
                if (invalid) R.string.core_invalid_title else R.string.core_missing_title
            )
            .setMessage(
                if (invalid) {
                    getString(R.string.core_invalid_message, rom.system.label)
                } else {
                    getString(
                        R.string.core_missing_message,
                        core?.fileName ?: rom.system.core,
                        core?.coreDir ?: ""
                    )
                }
            )
            .setPositiveButton(R.string.open_emulator) { _, _ -> openRetroArchManually() }
            .setNeutralButton(R.string.settings) { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showLaunchFailedDialog(rom: Rom, report: LaunchReport) {
        AlertDialog.Builder(this)
            .setTitle(R.string.launch_failed_title)
            .setMessage(getString(R.string.launch_failed_message, report.emulatorLabel))
            .setPositiveButton(R.string.open_emulator) { _, _ -> openRetroArchManually() }
            .setNeutralButton(R.string.open_with) { _, _ -> EmulatorLauncher.openWith(this, rom) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openRetroArchManually() {
        if (!EmulatorLauncher.openEmulator(this)) {
            Toast.makeText(this, R.string.missing_emulator_title, Toast.LENGTH_LONG).show()
        }
    }

    private fun showMissingEmulatorDialog(rom: Rom) {
        AlertDialog.Builder(this)
            .setTitle(R.string.missing_emulator_title)
            .setMessage(R.string.missing_emulator_message)
            .setPositiveButton(R.string.open_with) { _, _ -> EmulatorLauncher.openWith(this, rom) }
            .setNeutralButton(R.string.open_android_settings) { _, _ ->
                openAndroidAppSettings()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showRomMenu(rom: Rom) {
        val favorite = rom.file.absolutePath in store.favorites()
        val options = arrayOf(
            getString(R.string.play),
            getString(R.string.rom_core_menu),
            getString(R.string.open_with),
            getString(if (favorite) R.string.unfavorite else R.string.favorite),
            getString(R.string.details)
        )
        AlertDialog.Builder(this)
            .setTitle(rom.title)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> play(rom)
                    1 -> editRomCore(rom)
                    2 -> EmulatorLauncher.openWith(this, rom)
                    3 -> toggleFavorite(rom)
                    4 -> showDetails(rom)
                }
            }
            .show()
    }

    /**
     * Núcleo alternativo solo para este archivo. Vacío = usar el del sistema.
     * Se guarda normalizado, igual que en Ajustes.
     */
    private fun editRomCore(rom: Rom) {
        val systemCore = Settings.coreFor(this, rom.system)
        val override = Settings.coreOverride(this, rom.file.absolutePath)

        val input = EditText(this).apply {
            setText(override.orEmpty())
            hint = systemCore
            setSelection(text.length)
        }
        val info = TextView(this).apply {
            text = getString(R.string.rom_core_message, systemCore)
            setTextColor(getColor(R.color.text_secondary))
            textSize = 13f
        }
        val horizontal = (16 * resources.displayMetrics.density).toInt()
        val container = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(horizontal, horizontal, horizontal, 0)
            addView(info)
            addView(input)
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.rom_core_title, rom.title))
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isEmpty()) {
                    Settings.clearCoreOverride(this, rom.file.absolutePath)
                    Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val normalized = RetroArchContract.normalizeCoreFileName(raw)
                if (normalized == null) {
                    Toast.makeText(this, R.string.core_invalid_saved, Toast.LENGTH_LONG).show()
                } else {
                    Settings.setCoreOverride(this, rom.file.absolutePath, normalized)
                    Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton(R.string.reset_core) { _, _ ->
                Settings.clearCoreOverride(this, rom.file.absolutePath)
                Toast.makeText(this, R.string.core_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDetails(rom: Rom) {
        val overridden = Settings.coreOverride(this, rom.file.absolutePath) != null
        AlertDialog.Builder(this)
            .setTitle(rom.title)
            .setMessage(
                getString(
                    R.string.details_message,
                    rom.system.label,
                    rom.file.name,
                    rom.file.absolutePath,
                    StorageInfo.formatBytes(rom.file.length()),
                    rom.cover?.absolutePath ?: getString(R.string.details_no_cover),
                    detailsExtra(rom, overridden)
                )
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Núcleo efectivo y, si el juego se instaló desde una descarga, los
     * metadatos guardados por GC-3 (título, licencia, proveedor, hash y fecha).
     */
    private fun detailsExtra(rom: Rom, overridden: Boolean): String {
        val coreLine = getString(
            R.string.details_core,
            Settings.coreFor(this, rom),
            getString(
                if (overridden) R.string.core_source_game else R.string.core_source_system
            )
        )
        val game = installedGames.get(rom.file.absolutePath) ?: return coreLine
        val date = if (game.installedAt > 0) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(game.installedAt))
        } else {
            "—"
        }
        return coreLine + "\n\n" + getString(
            R.string.details_installed,
            game.title.ifBlank { rom.title },
            game.license.label,
            game.providerId.ifBlank { "—" },
            game.sourceUrl.ifBlank { "—" },
            game.sha256.ifBlank { "—" },
            date
        )
    }

    private fun toggleFavorite(rom: Rom) {
        val added = store.toggleFavorite(rom.file.absolutePath)
        Toast.makeText(
            this,
            if (added) R.string.favorite_added else R.string.favorite_removed,
            Toast.LENGTH_SHORT
        ).show()
        applyQuery()
    }

    // ---------------------------------------------------------------- salida

    private fun showExitDialog() {
        val homes = otherHomeActivities()
        when {
            homes.isEmpty() -> AlertDialog.Builder(this)
                .setTitle(R.string.exit_title)
                .setMessage(R.string.no_other_launcher)
                .setPositiveButton(android.R.string.ok, null)
                .show()

            homes.size == 1 -> openHome(homes.first())
            else -> {
                val labels = homes.map {
                    runCatching {
                        it.loadLabel(packageManager).toString()
                    }.getOrDefault(it.activityInfo.packageName)
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle(R.string.exit_title)
                    .setMessage(R.string.exit_message)
                    .setItems(labels) { _, which -> openHome(homes[which]) }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
    }

    private fun otherHomeActivities() =
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            0
        ).filter { it.activityInfo.packageName != packageName }

    private fun openHome(info: android.content.pm.ResolveInfo) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(
                ComponentName(info.activityInfo.packageName, info.activityInfo.name)
            )
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_other_launcher, Toast.LENGTH_LONG).show()
        }
    }

    private fun openAndroidAppSettings() {
        val intent = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:$packageName"))
        runCatching { startActivity(intent) }
    }

    // ------------------------------------------------------------ sistema/UI

    private fun applyImmersiveMode() {
        if (!Settings.immersive(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.show(WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.systemBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    private fun ensureStorageAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (Environment.isExternalStorageManager()) return
        val intent = Intent(AndroidSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData(Uri.parse("package:$packageName"))
        try {
            startActivity(intent)
        } catch (e: Exception) {
            try {
                startActivity(Intent(AndroidSettings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (ignored: Exception) {
                // Sin acceso, el usuario aún puede apuntar a una ruta legible por la app.
            }
        }
    }

    private fun loadCover(file: File?): Bitmap? {
        if (file == null) return null
        covers.get(file.absolutePath)?.let { return it }
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 192 || bounds.outHeight / sample > 192) {
                sample *= 2
            }
            val bitmap = BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
            if (bitmap != null) covers.put(file.absolutePath, bitmap)
            bitmap
        }.getOrNull()
    }

    private inner class RomAdapter : BaseAdapter() {
        var roms: List<Rom> = emptyList()

        override fun getCount(): Int = roms.size

        override fun getItem(position: Int): Rom = roms[position]

        override fun getItemId(position: Int): Long =
            roms[position].file.absolutePath.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_rom, parent, false)
            val rom = roms[position]

            view.findViewById<TextView>(R.id.rom_name).text = rom.title
            val systemLabel = buildString {
                append(rom.system.label)
                if (rom.system.experimental) append(" · ").append(getString(R.string.experimental_suffix))
                if (rom.duplicate) append(" · ").append(getString(R.string.duplicate_suffix))
            }
            view.findViewById<TextView>(R.id.rom_system).text = systemLabel

            val coverView = view.findViewById<ImageView>(R.id.rom_cover)
            val bitmap = loadCover(rom.cover)
            if (bitmap != null) {
                coverView.setImageBitmap(bitmap)
                coverView.visibility = View.VISIBLE
            } else {
                coverView.setImageDrawable(null)
                coverView.visibility = View.INVISIBLE
            }

            val favorite = rom.file.absolutePath in store.favorites()
            view.findViewById<Button>(R.id.rom_favorite).apply {
                text = if (favorite) "★" else "☆"
                contentDescription = getString(
                    if (favorite) R.string.unfavorite else R.string.favorite
                )
                setOnClickListener { toggleFavorite(rom) }
            }
            view.findViewById<Button>(R.id.rom_open_with).apply {
                setOnClickListener { EmulatorLauncher.openWith(this@MainActivity, rom) }
            }
            return view
        }
    }
}
