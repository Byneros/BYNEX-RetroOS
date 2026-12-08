package org.bynex.retro

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

/**
 * Game Center (GC-6): catálogo, búsqueda, filtros, paginación y ficha de juego
 * sobre los proveedores locales.
 *
 * La pantalla es delgada a propósito: toda la decisión (qué fila se muestra, qué
 * acción se ofrece y por qué no hay acción) vive en [GameCenter], que se prueba
 * en la JVM. Aquí solo se dibuja y se abren las apps correspondientes.
 *
 * Proveedores: las ROMs del dispositivo, el JSON administrado por BYNEX en
 * `assets/catalog.json` y los repositorios de GitHub que el operador declare en
 * `assets/providers.json` (GC-5). Sin esos archivos solo aparece la biblioteca.
 */
class GameCenterActivity : Activity() {

    private lateinit var list: ListView
    private lateinit var adapter: GameAdapter
    private lateinit var empty: TextView
    private lateinit var status: TextView
    private lateinit var notices: TextView
    private lateinit var pageView: TextView
    private lateinit var search: EditText
    private lateinit var systemSpinner: Spinner
    private lateinit var sortSpinner: Spinner
    private lateinit var prev: Button
    private lateinit var next: Button
    private lateinit var store: LibraryStore

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var report: CatalogSearchReport? = null
    private var loading = false
    private var currentPage = 1
    private var selectedSystem: RetroSystem? = null
    private var sort: GameSort = GameSort.NAME

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_game_center)

        store = LibraryStore(this)
        list = findViewById(R.id.game_list)
        empty = findViewById(R.id.games_empty)
        status = findViewById(R.id.game_status)
        notices = findViewById(R.id.game_notices)
        pageView = findViewById(R.id.game_page_label)
        search = findViewById(R.id.game_search)
        systemSpinner = findViewById(R.id.game_system_filter)
        sortSpinner = findViewById(R.id.game_sort_filter)
        prev = findViewById(R.id.game_prev)
        next = findViewById(R.id.game_next)

        adapter = GameAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            adapter.items.getOrNull(position)?.let { showDetail(it) }
        }
        list.setOnKeyListener { _, keyCode, event ->
            if (event?.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val item = list.selectedItem as? GameCenterItem ?: return@setOnKeyListener false
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_BUTTON_A -> showDetail(item)
                android.view.KeyEvent.KEYCODE_BUTTON_X -> primaryAction(item)
                else -> return@setOnKeyListener false
            }
            true
        }

        setupSystemSpinner()
        setupSortSpinner()
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentPage = 1
                render()
            }
        })
        prev.setOnClickListener { if (currentPage > 1) { currentPage--; render() } }
        next.setOnClickListener {
            val page = GameCenter.page(
                report ?: emptyReport(),
                query(),
                PageRequest(currentPage, GameCenter.PAGE_SIZE),
                store.favorites()
            )
            if (page.hasNext) { currentPage++; render() }
        }
        findViewById<Button>(R.id.game_refresh_button).setOnClickListener { loadCatalog() }
        findViewById<Button>(R.id.close_game_center_button).setOnClickListener { finish() }

        loadCatalog()
    }

    override fun onResume() {
        super.onResume()
        // Los favoritos y las instalaciones cambian desde otras pantallas.
        if (report != null) render()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    // --------------------------------------------------------------- carga

    private fun loadCatalog() {
        if (loading) return
        loading = true
        render()
        val providers = buildProviders()
        executor.execute {
            val result = GameProviderRegistry.searchAll(providers, GameQuery())
            mainHandler.post {
                loading = false
                report = result
                currentPage = 1
                render()
            }
        }
    }

    /** Proveedores locales y, si el operador los declara, los de GitHub. */
    private fun buildProviders(): List<GameProvider> = buildList {
        val root = Settings.effectiveRomRoot(this@GameCenterActivity)
        if (root.isNotBlank()) add(LocalRomProvider(File(root)))
        loadAssetCatalog()?.let { add(it) }
        githubProvider()?.let { add(it) }
    }

    /**
     * Proveedor de GitHub con los repositorios de `assets/providers.json`. Sin
     * ese archivo, o sin entradas válidas, no se consulta la red en absoluto.
     */
    private fun githubProvider(): GameProvider? = runCatching {
        assets.open(GitHubProviderConfig.ASSET_NAME).bufferedReader().use { it.readText() }
    }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?.let { json ->
            GitHubProviderConfig.parse(json).specs.takeIf { it.isNotEmpty() }?.let { specs ->
                GitHubCatalogProvider(HttpCatalogTransport(), specs)
            }
        }

    private fun loadAssetCatalog(): GameProvider? = runCatching {
        assets.open(CATALOG_ASSET).bufferedReader().use { it.readText() }
    }.getOrNull()?.takeIf { it.isNotBlank() }?.let { json ->
        BynexCatalogProvider(
            json,
            ProviderInfo(
                id = "bynex-catalog",
                name = "Catálogo BYNEX",
                officialUrl = "",
                status = ProviderStatus.AVAILABLE,
                systems = RetroSystem.entries.toSet(),
                license = "catálogo propio; licencias por juego",
                rateLimit = null,
                requiresNetwork = false
            )
        )
    }

    private fun emptyReport(): CatalogSearchReport = CatalogSearchReport(emptyList(), emptyList())

    // --------------------------------------------------------------- vista

    private fun query(): GameQuery = GameQuery(
        text = search.text.toString(),
        system = selectedSystem,
        sort = sort
    )

    private fun render() {
        val page = GameCenter.page(
            report ?: emptyReport(),
            query(),
            PageRequest(currentPage.coerceAtLeast(1), GameCenter.PAGE_SIZE),
            store.favorites()
        )
        if (page.pages in 1 until currentPage) {
            currentPage = page.pages
            render()
            return
        }

        adapter.items = page.items
        adapter.notifyDataSetChanged()
        list.visibility = if (page.isEmpty) View.INVISIBLE else View.VISIBLE

        empty.visibility = if (page.isEmpty && !loading) View.VISIBLE else View.GONE
        empty.text = emptyMessage(page)

        status.visibility = if (loading || page.total > 0) View.VISIBLE else View.GONE
        status.text = if (loading) {
            getString(R.string.game_center_loading)
        } else {
            getString(R.string.game_center_status, page.total, page.page, page.pages)
        }

        notices.visibility = if (page.notices.isEmpty()) View.GONE else View.VISIBLE
        notices.text = page.notices.joinToString("\n") {
            getString(R.string.game_center_notice, it.providerName, providerErrorText(it.code))
        }

        pageView.visibility = if (page.pages > 1) View.VISIBLE else View.GONE
        pageView.text = getString(R.string.game_center_page, page.page, page.pages)
        prev.isEnabled = page.hasPrevious
        next.isEnabled = page.hasNext
    }

    private fun emptyMessage(page: GameCenterPage): String = when {
        report == null -> getString(R.string.game_center_loading)
        page.filtered -> getString(R.string.no_results)
        page.providerCount == 0 ->
            getString(R.string.game_center_empty_providers)
        Settings.effectiveRomRoot(this).isBlank() -> getString(R.string.no_folder)
        else -> getString(R.string.game_center_empty)
    }

    private fun providerErrorText(code: ProviderErrorCode): String = getString(
        when (code) {
            ProviderErrorCode.NOT_CONFIGURED -> R.string.provider_error_not_configured
            ProviderErrorCode.NETWORK -> R.string.provider_error_network
            ProviderErrorCode.RATE_LIMITED -> R.string.provider_error_rate_limited
            ProviderErrorCode.INVALID_RESPONSE -> R.string.provider_error_invalid_response
            ProviderErrorCode.UNAUTHORIZED -> R.string.provider_error_unauthorized
            ProviderErrorCode.DISABLED -> R.string.provider_error_disabled
        }
    )

    // --------------------------------------------------------------- detalle y acciones

    private fun showDetail(item: GameCenterItem) {
        val game = item.game
        val text = buildString {
            item.blocker?.let { append(blockerText(it)).append("\n\n") }
            game.description.takeIf { it.isNotBlank() }?.let { append(it).append("\n\n") }
            append(GameCenter.detailFields(game).joinToString("\n") { field ->
                "${fieldLabel(field.key)}: ${field.value}"
            })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(game.name)
            .setMessage(text)
            .setNegativeButton(R.string.close, null)

        when (item.action) {
            GameAction.PLAY -> dialog.setPositiveButton(R.string.game_center_action_play) { _, _ -> play(game) }
            GameAction.DOWNLOAD -> dialog.setPositiveButton(R.string.game_center_action_download) { _, _ -> download(game) }
            GameAction.OPEN_STORE -> dialog.setPositiveButton(R.string.game_center_action_store) { _, _ -> openStore(game) }
            null -> Unit
        }
        dialog.show()
    }

    private fun primaryAction(item: GameCenterItem) {
        when (item.action) {
            GameAction.PLAY -> play(item.game)
            GameAction.DOWNLOAD -> download(item.game)
            GameAction.OPEN_STORE -> openStore(item.game)
            null -> showDetail(item)
        }
    }

    private fun play(game: GameEntry) {
        val system = game.system
        if (game.localPath.isBlank() || system == null) {
            toast(R.string.game_center_blocked_no_local)
            return
        }
        val rom = Rom(File(game.localPath), system)
        val core = Settings.coreFor(this, system)
        if (EmulatorLauncher.launch(this, rom, core) == null) {
            toast(R.string.emulator_missing)
        }
    }

    private fun download(game: GameEntry) {
        if (!game.downloadAuthorized) {
            toast(R.string.game_center_blocked_no_download)
            return
        }
        startActivity(
            Intent(this, DownloadsActivity::class.java)
                .putExtra(DownloadsActivity.EXTRA_TITLE, game.name)
                .putExtra(DownloadsActivity.EXTRA_URL, game.downloadUrl)
                .putExtra(DownloadsActivity.EXTRA_SHA256, game.sha256)
                .putExtra(DownloadsActivity.EXTRA_SYSTEM, game.system?.name.orEmpty())
        )
    }

    private fun openStore(game: GameEntry) {
        val opened = runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(game.officialUrl)))
        }.isSuccess
        if (!opened) toast(R.string.game_center_store_unavailable)
    }

    private fun blockerText(blocker: GameBlocker): String = getString(
        when (blocker) {
            GameBlocker.NO_LOCAL_FILE -> R.string.game_center_blocked_no_local
            GameBlocker.NO_AUTHORIZED_DOWNLOAD -> R.string.game_center_blocked_no_download
            GameBlocker.NO_OFFICIAL_STORE -> R.string.game_center_blocked_no_store
            GameBlocker.NO_SOURCE -> R.string.game_center_blocked_no_source
        }
    )

    private fun fieldLabel(key: DetailKey): String = getString(
        when (key) {
            DetailKey.SYSTEM -> R.string.detail_system
            DetailKey.LICENSE -> R.string.detail_license
            DetailKey.DEVELOPER -> R.string.detail_developer
            DetailKey.YEAR -> R.string.detail_year
            DetailKey.GENRE -> R.string.detail_genre
            DetailKey.VERSION -> R.string.detail_version
            DetailKey.FORMAT -> R.string.detail_format
            DetailKey.SIZE -> R.string.detail_size
            DetailKey.PROVIDER -> R.string.detail_provider
            DetailKey.CORE -> R.string.detail_core
            DetailKey.COMPATIBILITY -> R.string.detail_compatibility
            DetailKey.LOCAL_PATH -> R.string.detail_local_path
            DetailKey.SOURCE_URL -> R.string.detail_source_url
        }
    )

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_LONG).show()

    // --------------------------------------------------------------- spinners

    private fun setupSystemSpinner() {
        val labels = listOf(getString(R.string.all_systems)) + RetroSystem.entries.map { it.label }
        systemSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
        systemSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                selectedSystem = if (position == 0) null else RetroSystem.entries[position - 1]
                currentPage = 1
                render()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupSortSpinner() {
        val options = listOf(
            GameSort.RELEVANCE to getString(R.string.game_sort_relevance),
            GameSort.NAME to getString(R.string.sort_name),
            GameSort.YEAR to getString(R.string.game_sort_year),
            GameSort.SIZE to getString(R.string.game_sort_size),
            GameSort.POPULARITY to getString(R.string.game_sort_popularity)
        )
        sortSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            options.map { it.second }
        )
        sort = Settings.sortOrder(this).toGameSort()
        sortSpinner.setSelection(options.indexOfFirst { it.first == sort }.coerceAtLeast(0))
        sortSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                sort = options[position].first
                currentPage = 1
                render()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun SortOrder.toGameSort(): GameSort = when (this) {
        SortOrder.NAME -> GameSort.NAME
        SortOrder.SYSTEM -> GameSort.NAME
        SortOrder.RECENT -> GameSort.POPULARITY
    }

    // --------------------------------------------------------------- adaptador

    private inner class GameAdapter : BaseAdapter() {
        var items: List<GameCenterItem> = emptyList()

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): GameCenterItem = items[position]

        override fun getItemId(position: Int): Long = items[position].game.id.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView ?: layoutInflater.inflate(R.layout.item_game, parent, false)
            val item = items[position]
            val game = item.game

            view.findViewById<TextView>(R.id.game_name).text = game.name
            view.findViewById<TextView>(R.id.game_meta).text = buildString {
                append(game.system?.label ?: getString(R.string.game_center_unknown_system))
                append(" · ")
                append(game.license.label)
                if (game.version.isNotBlank()) append(" · v").append(game.version)
            }
            view.findViewById<TextView>(R.id.game_state).text = stateText(item)

            val star = view.findViewById<Button>(R.id.game_favorite)
            star.visibility = if (item.favorite) View.VISIBLE else View.INVISIBLE
            star.contentDescription = getString(R.string.favorite)
            return view
        }
    }

    private fun stateText(item: GameCenterItem): String = when {
        item.installed -> getString(R.string.game_center_state_installed)
        item.action == GameAction.DOWNLOAD -> getString(R.string.game_center_state_downloadable)
        item.action == GameAction.OPEN_STORE -> getString(R.string.game_center_state_store)
        else -> getString(R.string.game_center_state_reference)
    }

    companion object {
        private const val CATALOG_ASSET = "catalog.json"
    }
}
