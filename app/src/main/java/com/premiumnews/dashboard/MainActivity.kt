package com.premiumnews.dashboard

import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import android.os.Bundle
import com.premiumnews.dashboard.data.ImageTraffic
import com.premiumnews.dashboard.ui.components.LocalImageTraffic
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import com.premiumnews.dashboard.data.clock
import com.premiumnews.dashboard.data.urgent
import com.premiumnews.dashboard.ui.ReaderActions
import com.premiumnews.dashboard.ui.ReaderPane
import com.premiumnews.dashboard.ui.ReaderScreen
import com.premiumnews.dashboard.ui.ReaderState
import com.premiumnews.dashboard.ui.readerFaces
import com.premiumnews.dashboard.ui.components.LeadCard
import com.premiumnews.dashboard.ui.components.NewsRow
import com.premiumnews.dashboard.ui.components.SideNavigation
import com.premiumnews.dashboard.ui.components.categoryCover
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkInfo
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.domain.readUpTo
import com.premiumnews.dashboard.data.LAUNCHER_SEEN
import com.premiumnews.dashboard.feed.LauncherDigest
import com.premiumnews.dashboard.data.Backup
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.NewsRepository
import com.premiumnews.dashboard.data.RssSource
import com.premiumnews.dashboard.data.NewsCategories
import com.premiumnews.dashboard.data.forFeed
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.Opml
import com.premiumnews.dashboard.ui.components.AISummaryCard
import com.premiumnews.dashboard.ui.components.BottomNavigationBar
import com.premiumnews.dashboard.ui.components.EmptyState
import com.premiumnews.dashboard.ui.components.PremiumButton
import com.premiumnews.dashboard.ui.components.PremiumSwitch
import com.premiumnews.dashboard.ui.components.PremiumTopBar
import com.premiumnews.dashboard.ui.components.SourceCard
import com.premiumnews.dashboard.ui.theme.PremiumTheme
import com.premiumnews.dashboard.ui.theme.PremiumThemeId
import com.premiumnews.dashboard.widget.WidgetUpdater
import com.premiumnews.dashboard.worker.NewsRefreshWorker
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.premiumnews.dashboard.network.Articles
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.premiumnews.dashboard.network.Budget
import com.premiumnews.dashboard.network.Cloud
import com.premiumnews.dashboard.network.ProxyState
import android.widget.Toast
import com.premiumnews.dashboard.worker.RefreshScheduler
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private lateinit var repository: NewsRepository
    private var pendingOpml = ""
    private var afterRestore: () -> Unit = {}
    private var opmlMessage by mutableStateOf("")
    private var openNewsId by mutableStateOf<String?>(null)
    private var returnId: String? = null
    private var closeOnStop: (() -> Unit)? = null

    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val exportOpml = registerForActivityResult(ActivityResultContracts.CreateDocument("application/xml")) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri)?.use { it.write(pendingOpml.toByteArray()) } ?: error("Не удалось открыть файл") }
                opmlMessage = "OPML сохранён"
            } catch (e: CancellationException) { throw e } catch (_: Exception) { opmlMessage = "Ошибка записи OPML" }
        }
    }
    private val importOpml = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val feeds = withContext(Dispatchers.IO) {
                    val stream = contentResolver.openInputStream(uri) ?: error("Файл недоступен")
                    val bytes = stream.use { it.readUpTo(2 * 1024 * 1024 + 1) }
                    if (bytes.size > 2 * 1024 * 1024) throw FeedFailure("OPML слишком большой")
                    Opml.parse(bytes.toString(Charsets.UTF_8))
                }
                repository.importFeeds(feeds)
                opmlMessage = "OPML импортирован, существующие ленты сохранены"
            } catch (error: FeedFailure) {
                opmlMessage = error.message ?: "Ошибка XML"
            } catch (e: CancellationException) { throw e } catch (_: Exception) { opmlMessage = "Ошибка импорта OPML" }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private val exportBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val body = repository.backup()
                // Такую копию приложение само не примет обратно.
                if (body.size > Backup.MAX_BYTES) throw FeedFailure("Копия больше 20 МБ. Уберите часть избранного и повторите")
                withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri, "wt")?.use { it.write(body) } ?: error("Файл недоступен") }
                toast("Копия сохранена")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                toast((e as? FeedFailure)?.message ?: "Не удалось сохранить копию")
            }
        }
    }
    private val importBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val raw = withContext(Dispatchers.IO) {
                    val stream = contentResolver.openInputStream(uri) ?: error("Файл недоступен")
                    val bytes = stream.use { it.readUpTo(Backup.MAX_BYTES + 1) }
                    if (bytes.size > Backup.MAX_BYTES) throw FeedFailure("Файл слишком большой")
                    bytes.toString(Charsets.UTF_8)
                }
                val data = repository.restore(raw)
                afterRestore()
                toast("Восстановлено: источников ${data.sources.size}, новостей ${data.news.size}")
            } catch (e: FeedFailure) { toast(e.message ?: "Файл копии повреждён")
            } catch (e: CancellationException) { throw e } catch (_: Exception) { toast("Не удалось прочитать копию") }
        }
    }

    override fun onStop() {
        super.onStop()
        closeOnStop?.invoke()
        closeOnStop = null
        WidgetUpdater.updateAll(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        com.premiumnews.dashboard.network.Budget.init(this)
        repository = NewsRepository(this)
        // Новость из виджета открываем один раз, а не после каждого пересоздания экрана.
        if (savedInstanceState == null) openNewsId = intent?.getStringExtra(WidgetUpdater.EXTRA_ID)
        returnId = if (savedInstanceState == null) launcherStory(intent) else savedInstanceState.getString(FROM_LAUNCHER)
        lifecycleScope.launch { repository.seedBuiltIns(); if (repository.latest(1).isEmpty()) RefreshScheduler.now(this@MainActivity) }
        RefreshScheduler.periodic(this)
        val prefs = getSharedPreferences("premium_ui", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(PremiumThemeId.from(prefs.getString("theme", null))) }
            var settings by remember { mutableStateOf(AppSettings.load(prefs)) }
            val density = LocalDensity.current
            val scale = when (settings.font) {
                14 -> 0.9f
                18 -> 1.15f
                else -> 1f
            }
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale), LocalImageTraffic provides settings.imageTraffic) {
            PremiumTheme(theme) {
                PremiumNewsApp(
                    repository = repository,
                    theme = theme,
                    settings = settings,
                    onTheme = { next ->
                        theme = next
                        prefs.edit().putString("theme", next.storageKey).apply()
                        WidgetUpdater.updateAll(this)
                    },
                    onSettings = { next ->
                        val reschedule = next.refreshMinutes != settings.refreshMinutes || next.wifiOnly != settings.wifiOnly
                        val changed = next.localOnly!=settings.localOnly || next.aiEndpoint!=settings.aiEndpoint || next.token!=settings.token || next.depth != settings.depth || next.fullWifi != settings.fullWifi || next.offline != settings.offline || next.wifiOnly != settings.wifiOnly
                        val clearArticles = settings.offline && !next.offline
                        val startAi=next.aiEnabled && (!settings.aiEnabled || next.aiModel!=settings.aiModel)
                        val photoChanged=next.imageTraffic!=settings.imageTraffic || next.feedPhotos!=settings.feedPhotos || next.wifiOnly!=settings.wifiOnly || next.localOnly!=settings.localOnly
                        val worker = next.launcherUrl != settings.launcherUrl || next.launcherToken != settings.launcherToken
                        settings = next
                        next.save(prefs)
                        if (worker) { LauncherDigest.reset(); lifecycleScope.launch { LauncherDigest.afterRefresh(this@MainActivity) } }
                        if(photoChanged && next.feedPhotos && next.imageTraffic==ImageTraffic.NORMAL)
                            com.premiumnews.dashboard.network.PhotoWorker.enqueue(this,next.imageTraffic)
                        if(startAi) RefreshScheduler.ai(this)
                        if (changed) lifecycleScope.launch {
                            if (clearArticles) Articles.clear(this@MainActivity)
                            Articles.schedule(this@MainActivity)
                        }
                        if (reschedule) RefreshScheduler.periodic(this)
                        WidgetUpdater.updateAll(this)
                    },
                    onRefresh = {
                        if (Budget.left()==0L) Toast.makeText(this,"Офлайн или исчерпан лимит",Toast.LENGTH_SHORT).show() else RefreshScheduler.now(this)
                    },
                    opmlMessage = opmlMessage,
                    onExport = { xml ->
                        pendingOpml = xml
                        exportOpml.launch("premium-news.opml")
                    },
                    onImport = { importOpml.launch(arrayOf("*/*")) },
                    onNotice = { opmlMessage = it },
                    onBackup = { exportBackup.launch("premium-news-backup.json") },
                    onRestore = {
                        afterRestore = {
                            theme = PremiumThemeId.from(prefs.getString("theme", null))
                            settings = AppSettings.load(prefs)
                            RefreshScheduler.periodic(this@MainActivity)
                            WidgetUpdater.updateAll(this@MainActivity)
                        }
                        importBackup.launch(arrayOf("*/*"))
                    },
                    onAskNotify = { askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                    onClear = { lifecycleScope.launch { repository.clearCache(); Articles.clear(this@MainActivity, keepSaved = true); WidgetUpdater.updateAll(this@MainActivity) } },
                    openNewsId = openNewsId,
                    onNewsOpened = { openNewsId = null },
                    onReaderClosing = { id, close ->
                        // Новость открыта из лаунчера: уходим вместе с ней, не показывая список программы.
                        // Читалка закрывается уже в фоне (onStop).
                        if (id == returnId && moveTaskToBack(true)) {
                            returnId = null
                            closeOnStop = close
                        } else close()
                    },
                )
            }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNewsId = intent.getStringExtra(WidgetUpdater.EXTRA_ID)
        returnId = launcherStory(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(FROM_LAUNCHER, returnId)
    }

    private fun launcherStory(intent: android.content.Intent?) =
        intent?.takeIf { it.getBooleanExtra(FROM_LAUNCHER, false) }?.getStringExtra(WidgetUpdater.EXTRA_ID)
}

private const val FROM_LAUNCHER = "from_launcher"

@Composable
private fun PremiumNewsApp(
    repository: NewsRepository,
    theme: PremiumThemeId,
    settings: AppSettings,
    onTheme: (PremiumThemeId) -> Unit,
    onSettings: (AppSettings) -> Unit,
    onRefresh: () -> Unit,
    opmlMessage: String,
    onExport: (String) -> Unit,
    onImport: () -> Unit,
    onNotice: (String) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onAskNotify: () -> Unit,
    onClear: () -> Unit,
    openNewsId: String?,
    onReaderClosing: (String, () -> Unit) -> Unit,
    onNewsOpened: () -> Unit,
) {
    val news by repository.news.collectAsState(initial = emptyList())
    val saved by repository.saved.collectAsState(initial = emptyList())
    val summaries by repository.savedSummaries.collectAsState(initial = emptyList())
    val sources by repository.sources.collectAsState(initial = emptyList())
    var tab by rememberSaveable { mutableStateOf("Главная") }
    var filter by rememberSaveable { mutableStateOf("Все") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<NewsItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RssSource?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val open: (NewsItem) -> Unit = { selected = it; selectedId = it.id }
    LaunchedEffect(openNewsId) {
        val id = openNewsId ?: return@LaunchedEffect
        repository.find(id)?.let { tab = "Главная"; open(it) }
        onNewsOpened()
    }
    LaunchedEffect(selectedId) {
        val id = selectedId ?: return@LaunchedEffect
        if (selected?.id != id) selected = repository.find(id)
        if (selected == null) selectedId = null else repository.markRead(id)
    }
    val current = selected?.takeIf { it.id == selectedId }?.let { item ->
        news.find { it.id == item.id } ?: saved.find { it.id == item.id } ?: summaries.find { it.id == item.id } ?: item
    }
    val reader = remember(selectedId) { ReaderState() }
    val readerScroll = rememberSaveable(selectedId, saver = ScrollState.Saver) { ScrollState(0) }
    if (current != null) LaunchedEffect(current.id, reader.request) {
        reader.loading = true
        try { reader.article = Articles.read(context.applicationContext, current, manual = reader.request > 0) }
        finally { reader.loading = false }
    }
    val actions = ReaderActions(
        close = {
            val clear = { selectedId = null; selected = null }
            selectedId?.let { onReaderClosing(it, clear) } ?: clear()
        },
        save = { value -> current?.let { scope.launch { repository.save(it.id, value) } } },
        summary = { value -> current?.let { scope.launch { repository.saveSummary(it.id, value) } } },
        settings = onSettings,
    )
    val homeList = rememberLazyListState()
    val colors = PremiumTheme.colors
    BackHandler(enabled = tab != "Главная") { tab = "Главная" }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
    val wide = maxWidth >= 600.dp
    val panes = wide && (tab == "Главная" || tab == "Избранное")
    val listWidth = (maxWidth * 0.4f).coerceIn(250.dp, 380.dp)
    Scaffold(
        modifier = if (current != null && !panes && settings.fullReader) Modifier.clearAndSetSemantics {} else Modifier,
        containerColor = colors.background,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        bottomBar = { if (!wide) BottomNavigationBar(selected = tab, onSelect = { tab = it }) },
    ) { padding ->
        Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
        if (wide) SideNavigation(selected = tab, onSelect = { tab = it })
        Column(
            (if (panes) Modifier.width(listWidth) else Modifier.weight(1f)).fillMaxHeight().padding(horizontal = if (panes) PremiumTheme.space.md else PremiumTheme.space.lg)
                .then(if (settings.animations) Modifier.animateContentSize() else Modifier),
            verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm),
        ) {
            when (tab) {
                "Главная" -> HomeScreen(news, filter, settings, homeList, selectedId.takeIf { panes }, { filter = it }, onRefresh, open) { item, value ->
                    scope.launch { repository.save(item.id, value) }
                }
                "Категории" -> CategoryScreen(news, filter, settings, onSettings) { next ->
                    filter = next
                    tab = "Главная"
                }
                "Избранное" -> FavoriteScreen(saved, summaries, settings, selectedId.takeIf { panes }, open, { item, value ->
                    scope.launch { repository.save(item.id, value) }
                }) { item, value ->
                    scope.launch { repository.saveSummary(item.id, value) }
                }
                "Источники" -> SourceScreen(
                    sources = sources,
                    notice = opmlMessage,
                    onAdd = { showAdd = true },
                    onEnabled = { source, enabled -> scope.launch { repository.setEnabled(source.url, enabled); WidgetUpdater.updateAll(context) } },
                    onAll = { enabled -> scope.launch { repository.setAllEnabled(enabled); WidgetUpdater.updateAll(context) } },
                    onDelete = { source -> scope.launch { repository.removeSource(source); WidgetUpdater.updateAll(context) } },
                    onFavorite = { source, favorite -> scope.launch { repository.setFavorite(source.url, favorite) } },
                    onMove = { source, delta -> scope.launch { repository.move(source, delta, sources) } },
                    onEdit = { editing = it },
                    onRefresh = onRefresh,
                    onExport = { onExport(Opml.export(sources)) },
                    onImport = onImport,
                )
                else -> SettingsScreen(theme, settings, sources.size, onTheme, onSettings, onAskNotify, onClear, onBackup, onRestore)
            }
        }
        if (panes) Box(Modifier.weight(1f).fillMaxHeight().background(colors.surface), contentAlignment = Alignment.Center) {
            if (current != null) ReaderPane(current, settings, reader, readerScroll, actions)
            else Text("Выберите новость в списке", color = colors.muted, style = PremiumTheme.type.body)
        }
        }
    }
    if (!panes && current != null) ReaderScreen(current, settings, reader, readerScroll, actions)
    if (showAdd) {
        val categories = categoryOptions(settings, sources)
        AddSourceDialog(categories, onDismiss = { showAdd = false }, onCheck = { url, title, category ->
            repository.check(url, title, category)
        }) { url, title, category ->
            scope.launch {
                try {
                    if (!repository.addSource(url, title, category)) {
                        Toast.makeText(context, "Такой источник уже есть", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    rememberCategory(settings, category, onSettings)
                    showAdd = false
                    onNotice("Загружаю «$title»…")
                    val count = repository.refreshOne(url)
                    onNotice(if (count != null) "«$title»: загружено $count" else "«$title» добавлен. Загрузится при следующем обновлении")
                    WidgetUpdater.updateAll(context)
                } catch (error: FeedFailure) {
                    onNotice(error.message ?: "Неверный URL")
                }
            }
        }
    }
    editing?.let { source ->
        EditSourceDialog(source, categoryOptions(settings, sources), onDismiss = { editing = null }) { title, category ->
            scope.launch { repository.edit(source, title, category) }
            rememberCategory(settings, category, onSettings)
            editing = null
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.HomeScreen(
    news: List<NewsItem>,
    filter: String,
    settings: AppSettings,
    list: LazyListState,
    selectedId: String?,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (NewsItem) -> Unit,
    onSave: (NewsItem, Boolean) -> Unit,
) {
    val colors = PremiumTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.homeSearch) { if (!settings.homeSearch) { query = ""; searching = false } }
    val feed = remember(news, settings) { news.forFeed("Все", settings) }
    val visible = remember(news, settings, filter, query) {
        (if (filter == "Все") feed else news.forFeed(filter, settings))
            .filter { query.isBlank() || (it.title + " " + it.description + " " + it.source).contains(query.trim(), true) }
    }
    // Счётчики показывают непрочитанное.
    val fresh = remember(feed) { feed.filter { !it.read }.groupingBy { it.category }.eachCount() }
    val categories = remember(feed, filter, settings) {
        listOf("Все") + ((Catalog + settings.customCategories).filter { name -> feed.any { it.category == name } } +
            feed.map { it.category } + listOf(filter).filter { it != "Все" }).distinct()
    }
    val count: (String) -> Int = { name -> if (name == "Все") fresh.values.sum() else fresh[name] ?: 0 }
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("premium_ui", android.content.Context.MODE_PRIVATE)
    var refreshedAt by remember { mutableLongStateOf(prefs.getLong("last_refresh_at", 0L)) }
    var used by remember { mutableLongStateOf(Budget.usage()) }
    val manager = remember { WorkManager.getInstance(context) }
    val work by remember { manager.getWorkInfosForUniqueWorkFlow("rss-now") }.collectAsState(initial = emptyList())
    val periodic by remember { manager.getWorkInfosForUniqueWorkFlow("rss-refresh") }.collectAsState(initial = emptyList())
    val refreshing = work.any { it.state == WorkInfo.State.RUNNING } || periodic.any { it.state == WorkInfo.State.RUNNING }
    LaunchedEffect(refreshing) {
        if (!refreshing) refreshedAt = prefs.getLong("last_refresh_at", 0L)
        while (true) { used = Budget.usage(); kotlinx.coroutines.delay(5000) }
    }
    val textOnly = settings.homeText
    // Новый режим или категория начинаются с начала ленты.
    val position = "$textOnly/$filter"
    var shownPosition by rememberSaveable { mutableStateOf(position) }
    LaunchedEffect(position) { if (position != shownPosition) { shownPosition = position; list.scrollToItem(0) } }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (textOnly) "Лента" else "Premium News", color = colors.text, style = PremiumTheme.type.title)
                Text(
                    when {
                        refreshing -> "Обновляется…"
                        settings.localOnly -> "Офлайн-режим"
                        refreshedAt > 0L -> "Обновлено " + clock(refreshedAt)
                        else -> "Ещё не обновлялось"
                    } + (if (count("Все") > 0) "  ·  новых " + count("Все") else ""),
                    color = colors.muted, style = PremiumTheme.type.caption,
                )
            }
            if (settings.homeSearch) IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(if (searching) Icons.Filled.Close else Icons.Filled.Search, if (searching) "Закрыть поиск" else "Поиск", tint = colors.text)
            }
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, "Обновить", tint = colors.text) }
        }
        if (searching) OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Поиск новостей") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        TrafficStrip(used, settings)
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = PremiumTheme.space.xl)) {
                if (settings.homeCategories) item(key = "categories") {
                    if (textOnly) CategoryPicker(categories, filter, count, onFilter)
                    else Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        categories.forEach { name -> CategoryChip(name, count(name), filter == name) { onFilter(name) } }
                    }
                } else if (filter != "Все") item(key = "reset") {
                    Box(Modifier.padding(vertical = 8.dp)) { PremiumButton(text = "Все новости · сбросить фильтр «$filter»", onClick = { onFilter("Все") }) }
                }
                if (visible.isEmpty()) item(key = "empty") {
                    EmptyState(when {
                        query.isNotBlank() -> "По запросу «$query» ничего не найдено."
                        filter != "Все" -> "В категории «$filter» пока пусто. Возможно, она выключена или к ней нет источников."
                        else -> "Новостей пока нет. Потяните список вниз, чтобы обновить."
                    })
                } else if (textOnly) {
                    visible.groupBy { dayPart(it.publishedAt) }.forEach { (part, rows) ->
                        item(key = "part-$part") { Text(part, color = colors.accentBright, style = PremiumTheme.type.body, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)) }
                        items(rows, key = { it.id }) { item ->
                            HorizontalDivider(color = colors.divider)
                            NewsRow(item, photos = false, selected = item.id == selectedId, large = true, onClick = { onOpen(item) }, onSave = { onSave(item, !item.saved) })
                        }
                    }
                } else {
                    val lead = visible.first()
                    item(key = "lead") {
                        Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            LeadCard(lead, settings.feedPhotos, lead.urgent(settings), onOpen = { onOpen(lead) }, onSave = { onSave(lead, !lead.saved) })
                            val summary = if (settings.aiEnabled) lead.aiSummary.ifBlank { lead.description } else lead.description
                            if (settings.homeSummary && summary.isNotBlank()) AISummaryCard(summary = summary, fromFeed = !settings.aiEnabled || lead.aiSummary.isBlank())
                        }
                    }
                    items(visible.drop(1), key = { it.id }) { item ->
                        NewsRow(item, photos = settings.feedPhotos, selected = item.id == selectedId, onClick = { onOpen(item) }, onSave = { onSave(item, !item.saved) })
                        HorizontalDivider(color = colors.divider)
                    }
                }
            }
        }
    }
}

private fun mb(bytes: Long): String = String.format(java.util.Locale("ru"), "%.1f", bytes / 1_000_000.0)

@Composable
private fun TrafficStrip(used: Long, settings: AppSettings) {
    val colors = PremiumTheme.colors
    val ratio = (used / (settings.dailyMb * 1_000_000f)).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row {
            Text("Трафик сегодня", Modifier.weight(1f), color = colors.muted, style = PremiumTheme.type.caption)
            Text(mb(used) + (if (settings.limitOn) " из ${settings.dailyMb}" else "") + " МБ", color = colors.text, style = PremiumTheme.type.caption)
        }
        if (settings.limitOn) TrafficBar(ratio, 4.dp)
    }
}

@Composable
private fun TrafficBar(ratio: Float, height: androidx.compose.ui.unit.Dp) {
    val colors = PremiumTheme.colors
    Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(height)).background(colors.divider)) {
        Box(Modifier.fillMaxWidth(ratio).height(height).background(if (ratio >= 0.9f) colors.warning else colors.accentBright))
    }
}

@Composable
private fun CategoryChip(name: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val colors = PremiumTheme.colors
    Box(
        Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (selected) colors.fill else colors.card)
            .selectable(selected, role = Role.Tab, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (count > 0) "$name · $count" else name, color = if (selected) colors.onAccent else colors.text, style = PremiumTheme.type.body) }
}

@Composable
private fun CategoryPicker(categories: List<String>, selected: String, count: (String) -> Int, onSelect: (String) -> Unit) {
    val colors = PremiumTheme.colors
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(colors.surface).clickable { open = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected == "Все") "Все категории" else selected, Modifier.weight(1f), color = colors.text, style = PremiumTheme.type.body)
        Text("новых ${count(selected)}   ›", color = colors.accentBright, style = PremiumTheme.type.body)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false }, containerColor = colors.card,
        title = { Text("Категория", color = colors.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                categories.forEach { name ->
                    Row(Modifier.fillMaxWidth().selectable(name == selected, role = Role.RadioButton, onClick = { onSelect(name); open = false }).padding(vertical = 14.dp)) {
                        Text(name, Modifier.weight(1f), color = if (name == selected) colors.accentBright else colors.text)
                        if (count(name) > 0) Text(count(name).toString(), color = colors.muted)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Закрыть") } },
    )
}

private fun dayPart(time: Long): String {
    val moment = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
    if (moment.toLocalDate() != java.time.LocalDate.now()) return moment.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale("ru")))
    return when (moment.hour) { in 0..5 -> "Ночью"; in 6..11 -> "Утром"; in 12..17 -> "Днём"; else -> "Вечером" }
}

private val Catalog = NewsCategories

private fun categoryOptions(settings: AppSettings, sources: List<RssSource>): List<String> =
    (Catalog + settings.customCategories + sources.map { it.category }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun rememberCategory(settings: AppSettings, category: String, onSettings: (AppSettings) -> Unit) {
    val name = category.trim()
    if (name.isNotEmpty() && name !in settings.customCategories && name !in Catalog) {
        onSettings(settings.copy(customCategories = settings.customCategories + name))
    }
}

@Composable
private fun CategoryScreen(
    news: List<NewsItem>,
    selected: String,
    settings: AppSettings,
    onSettings: (AppSettings) -> Unit,
    onSelect: (String) -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    val names = (Catalog + settings.customCategories + news.map { it.category }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    PremiumTopBar("Категории", "Подписка, срок и сортировка сохраняются")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        listOf("all" to "Всё время", "day" to "24 часа", "week" to "7 дней").forEach { (id, label) ->
            PremiumButton(text = label, selected = settings.timeFilter == id, onClick = { onSettings(settings.copy(timeFilter = id)) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        PremiumButton(text = "Сначала новые", selected = settings.newestFirst, onClick = { onSettings(settings.copy(newestFirst = true)) })
        PremiumButton(text = "Сначала старые", selected = !settings.newestFirst, onClick = { onSettings(settings.copy(newestFirst = false)) })
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        OutlinedTextField(value = draft, onValueChange = { draft = it.take(40) }, label = { Text("Своя категория") }, singleLine = true, modifier = Modifier.weight(1f))
        PremiumButton(text = "Создать", enabled = draft.isNotBlank(), onClick = {
            onSettings(settings.copy(customCategories = settings.customCategories + draft.trim()))
            draft = ""
        })
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm),
        verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm),
        contentPadding = PaddingValues(bottom = PremiumTheme.space.xl),
    ) {
        items(names,key={it}) { name ->
            val count = news.forFeed(name, settings).count { !it.read }
            val active=name !in settings.unsubscribed
            val shape=RoundedCornerShape(18.dp)
            val image=categoryCover(name)
            val bg=Color(0xFF07111F)
            Box(Modifier.fillMaxWidth().clip(shape).background(bg).border(1.dp,if(selected==name) PremiumTheme.colors.accent else Color(0xFF182336),shape)){
                Box(Modifier.fillMaxWidth().height(100.dp)){
                    image?.let { photo->
                        androidx.compose.foundation.Image(bitmap=photo,contentDescription=null,modifier=Modifier.fillMaxSize(),
                            contentScale=androidx.compose.ui.layout.ContentScale.Crop,
                            alpha=if(active)1f else 0.62f,
                            colorFilter=if(active)null else androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply{setToSaturation(0.1f)}))
                    }
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to Color.Transparent,0.42f to Color.Transparent,0.75f to bg.copy(alpha=0.78f),1f to bg)))
                }
                Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.fillMaxWidth()){
                    Column(Modifier.fillMaxWidth().clickable{onSelect(name)}.padding(start=4.dp,end=4.dp,top=66.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        Text(name,color=Color.White,style=PremiumTheme.type.body,fontWeight=androidx.compose.ui.text.font.FontWeight.Bold,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        Text("($count)",color=Color(0xFFDBE4F0),style=PremiumTheme.type.body)
                    }
                    Box(Modifier.semantics(mergeDescendants=true){contentDescription="В ленте · $name"}){
                        PremiumSwitch(checked=active,onCheckedChange={on->
                            val next=if(on) settings.unsubscribed-name else settings.unsubscribed+name
                            onSettings(settings.copy(unsubscribed=next))
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteScreen(
    items: List<NewsItem>,
    summaries: List<NewsItem>,
    settings: AppSettings,
    selectedId: String?,
    onOpen: (NewsItem) -> Unit,
    onSave: (NewsItem, Boolean) -> Unit,
    onSummary: (NewsItem, Boolean) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Все") }
    val categories = listOf("Все") + items.map { it.category }.filter { it.isNotBlank() }.distinct()
    val shown = items.forFeed(category, settings.copy(timeFilter = "all", unsubscribed = emptySet(), includeWords = "", excludeWords = "")).filter {
        query.isBlank() || it.title.contains(query, true) || it.description.contains(query, true)
    }
    PremiumTopBar("Избранное", "Хранится на устройстве")
    OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Поиск") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        categories.forEach { name -> PremiumButton(text = name, selected = category == name, onClick = { category = name }) }
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.md), contentPadding = PaddingValues(bottom = PremiumTheme.space.xl)) {
        if (shown.isEmpty() && summaries.isEmpty()) item { EmptyState("Сохранённых новостей пока нет. Отметьте материал закладкой в ленте.") }
        if (shown.isNotEmpty()) item { Text("Сохранённые новости", color = PremiumTheme.colors.muted, style = PremiumTheme.type.caption) }
        items(shown, key = { it.id }) { item ->
            NewsRow(item, photos = settings.feedPhotos, selected = item.id == selectedId, onClick = { onOpen(item) }, onSave = { onSave(item, false) })
        }
        val summaryRows = summaries.filter { query.isBlank() || it.title.contains(query, true) || it.aiSummary.contains(query, true) }
        if (summaryRows.isNotEmpty()) item { Text("Сохранённые резюме", color = PremiumTheme.colors.muted, style = PremiumTheme.type.caption) }
        items(summaryRows, key = { "sum-${it.id}" }) { item ->
            Column(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
                AISummaryCard(summary = item.aiSummary.ifBlank { item.description }, fromFeed = item.aiSummary.isBlank())
                PremiumButton(text = "Убрать резюме", onClick = { onSummary(item, false) })
            }
        }
    }
}

@Composable
private fun SourceScreen(
    sources: List<RssSource>,
    notice: String,
    onAdd: () -> Unit,
    onEnabled: (RssSource, Boolean) -> Unit,
    onAll: (Boolean) -> Unit,
    onDelete: (RssSource) -> Unit,
    onFavorite: (RssSource, Boolean) -> Unit,
    onMove: (RssSource, Int) -> Unit,
    onEdit: (RssSource) -> Unit,
    onRefresh: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Все") }
    val categories = listOf("Все") + sources.map { it.category }.distinct()
    val shown = sources.filter {
        (category == "Все" || it.category == category) &&
            (query.isBlank() || it.title.contains(query, true) || it.url.contains(query, true))
    }
    var pendingDelete by remember { mutableStateOf<RssSource?>(null) }
    PremiumTopBar("Источники", "${sources.size} лент. Любую можно удалить")
    OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Поиск") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        categories.forEach { name -> PremiumButton(text = name, selected = category == name, onClick = { category = name }) }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        PremiumButton(text = "Добавить RSS", onClick = onAdd)
        PremiumButton(text = "Обновить", onClick = onRefresh)
        PremiumButton(text = "Включить все", onClick = { onAll(true) })
        PremiumButton(text = "Выключить все", onClick = { onAll(false) })
        PremiumButton(text = "Импорт OPML", onClick = onImport)
        PremiumButton(text = "Экспорт OPML", enabled = sources.isNotEmpty(), onClick = onExport)
    }
    if (notice.isNotBlank()) Text(notice, color = PremiumTheme.colors.accent, style = PremiumTheme.type.caption)
    LazyColumn(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm), contentPadding = PaddingValues(bottom = PremiumTheme.space.xl)) {
        items(shown, key = { it.url }) { source ->
            val status = when {
                source.lastError.isNotBlank() -> source.lastError
                source.lastFetched > 0 -> "Обновлено ${clock(source.lastFetched)}"
                else -> "Ещё не обновлялся"
            }
            SourceCard(
                title = source.title,
                url = source.url,
                category = source.category,
                enabled = source.enabled,
                builtIn = source.builtIn,
                favorite = source.favorite,
                status = status,
                onEnabled = { onEnabled(source, it) },
                onFavorite = { onFavorite(source, it) },
                onDelete = { pendingDelete = source },
                onEdit = { onEdit(source) },
                onUp = { onMove(source, -1) },
                onDown = { onMove(source, 1) },
            )
        }
    }
    pendingDelete?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = PremiumTheme.colors.card,
            titleContentColor = PremiumTheme.colors.text,
            textContentColor = PremiumTheme.colors.text,
            title = { Text("Удалить источник", style = PremiumTheme.type.headline) },
            text = { Text("«${source.title}» пропадёт из списка. Избранные новости этой ленты останутся.", color = PremiumTheme.colors.text) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(source)
                    pendingDelete = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Отмена") } },
        )
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun SettingsScreen(
    theme: PremiumThemeId,
    settings: AppSettings,
    sourceCount: Int,
    onTheme: (PremiumThemeId) -> Unit,
    onSettings: (AppSettings) -> Unit,
    onAskNotify: () -> Unit,
    onClear: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
) {
    val c=PremiumTheme.colors
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val a=settings
    val proxyPrefs=ctx.getSharedPreferences("premium_ui",0)
    var dialog by remember { mutableStateOf("") }
    var used by remember { mutableLongStateOf(Budget.usage()) }
    LaunchedEffect(Unit){while(true){used=Budget.usage(); kotlinx.coroutines.delay(1500)}}
    var section by rememberSaveable { mutableStateOf("") }
    var find by rememberSaveable { mutableStateOf("") }
    var finding by rememberSaveable { mutableStateOf(false) }
    val sections=listOf(
        Triple("Трафик и загрузка","Лимит, фото, интервал, полные тексты","лимит мб фото картинки экономия интервал обновление предзагрузка статьи офлайн wi-fi"),
        Triple("Внешний вид",(if(a.homeText)"Только текст" else "Сводка")+", шрифт ${a.font}","тема amoled светлая neon шрифт размер чтение окно анимации главный экран поиск категории"),
        Triple("Лента","Фильтр слов, дубликаты, очистка","слова исключить дубликаты хранить кэш очистить"),
        Triple("Виджеты","Фон, фото, число новостей","непрозрачность время фото страница"),
        Triple("Уведомления",if(a.notifyTop)"Все новые" else if(a.notifyBreaking)"Только срочные" else "Выключены","звук срочно слова"),
        Triple("AI-резюме",if(a.aiEndpoint.isBlank())"Прокси не настроен" else if(a.aiEnabled)"Включены" else "Выключены","прокси cloudflare worker gateway токен язык ai"),
        Triple("Резервная копия","Источники, избранное, настройки","сохранить восстановить перенос"),
    )
    BackHandler(enabled=section.isNotEmpty()){section=""}
    Row(Modifier.fillMaxWidth().padding(top=8.dp).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
        if(section.isNotEmpty()) IconButton(onClick={section=""}){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Назад",tint=c.text)}
        Text(section.ifEmpty{"Настройки"},Modifier.weight(1f),color=c.text,style=PremiumTheme.type.title)
        if(section.isEmpty()) IconButton(onClick={finding=!finding;find=""}){Icon(if(finding)Icons.Filled.Close else Icons.Filled.Search,"Найти настройку",tint=c.text)}
    }
    if(section.isEmpty() && finding) WordField("Найти настройку",find){find=it}
    key(section){ LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=32.dp)){
        when(section){
        "" -> {
            if(find.isBlank()) item { Panel(""){
                Row(verticalAlignment=Alignment.Bottom){
                    Text(mb(used),color=c.text,style=PremiumTheme.type.display)
                    Text(if(a.limitOn)"  из ${a.dailyMb} МБ сегодня" else "  МБ сегодня, без лимита",color=c.muted,style=PremiumTheme.type.body,modifier=Modifier.padding(bottom=4.dp))
                }
                Spacer(Modifier.height(10.dp))
                if(a.limitOn) TrafficBar((used/(a.dailyMb*1000000f)).coerceIn(0f,1f),8.dp)
                val kinds=remember(used){Budget.byKind()}
                FlowRow(Modifier.fillMaxWidth().padding(top=10.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)){
                    kinds.forEach { (kind,bytes)->Text(kind.label+" "+mb(bytes),color=c.muted,style=PremiumTheme.type.caption) }
                    val other=used-kinds.values.sum()
                    if(other>50_000) Text("Прочее "+mb(other),color=c.muted,style=PremiumTheme.type.caption)
                }
            }}
            if(find.isBlank()) item { Panel(""){
                SwitchRow("Офлайн-режим",a.localOnly){onSettings(a.copy(localOnly=it))}
                Hint("Ничего не загружать")
                HorizontalDivider(color=c.divider)
                SwitchRow("Только по Wi-Fi",a.wifiOnly){onSettings(a.copy(wifiOnly=it))}
                Hint("Судовой Wi-Fi тоже подходит, даже если он помечен как лимитный")
            }}
            item { Panel(""){
                val shown=sections.filter{find.isBlank()||(it.first+" "+it.second+" "+it.third).contains(find.trim(),true)}
                if(shown.isEmpty()) Hint("Ничего не найдено")
                shown.forEachIndexed { index,(name,info,_)->
                    if(index>0) HorizontalDivider(color=c.divider)
                    Row(Modifier.fillMaxWidth().clickable{section=name}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text(name,color=c.text,style=PremiumTheme.type.headline)
                            Text(info,color=c.muted,style=PremiumTheme.type.caption)
                        }
                        Text("›",color=c.muted,style=PremiumTheme.type.title)
                    }
                }
            }}
        }
        "Трафик и загрузка" -> {
        item { Panel("Лимит и фото"){
            SwitchRow("Суточный лимит",a.limitOn){onSettings(a.copy(limitOn=it))}
            Choice("Лимит в сутки","${a.dailyMb} МБ"){dialog="Лимит в сутки"}
            val ratio=(used/(a.dailyMb*1000000f)).coerceIn(0f,1f)
            if(a.limitOn) Box(Modifier.fillMaxWidth().height(5.dp).background(c.divider)){
                Box(Modifier.fillMaxWidth(ratio).height(5.dp).background(if(ratio>=0.9f) Color(0xFFFF934A) else c.accent))
            }
            Hint("Сегодня ≈ %.2f МБ · ".format(used/1000000.0)+when{!a.limitOn->"без ограничения"; ratio>=1f->"загрузки остановлены";else->"сброс в 00:00"})
            ImageTraffic.entries.forEach { m->
                Row(Modifier.fillMaxWidth().selectable(a.imageTraffic==m,role=Role.RadioButton,onClick={onSettings(a.copy(imageTraffic=m))}).padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(m.label,color=c.text,modifier=Modifier.weight(1f))
                    RadioButton(a.imageTraffic==m,null)
                }
            }
            Hint(a.imageTraffic.detail)
            if(a.imageTraffic==ImageTraffic.SAVER){
                val cap=com.premiumnews.dashboard.network.saverLimit(a.dailyMb,a.limitOn)
                val spent=remember(used,cap){Budget.photoUsed()}
                Hint("Фото за сегодня ≈ %.2f из %.2f МБ · далее только из кэша".format(spent/1000000.0,cap/1000000.0))
            }
            if(a.imageTraffic.allowsImages){
                SwitchRow("Фото в приложении",a.keepImages){onSettings(a.copy(keepImages=it))}
            }
            Text("Интервал обновления",color=c.text,modifier=Modifier.padding(vertical=8.dp))
            val times=listOf(15,30,60)
            Seg(times.map{"$it мин"},times.indexOf(a.refreshMinutes)){onSettings(a.copy(refreshMinutes=times[it]))}
        }}
        item { Panel("Предзагрузка новостей"){
            Seg(listOf("Анонс","Средняя","Полная"),a.depth){onSettings(a.copy(depth=it))}
            Hint(listOf("Только RSS. Статью можно загрузить вручную.","До 5000 знаков. Без прокси загружается HTML.","Весь доступный текст статей.")[a.depth])
            SwitchRow("Полный текст только по Wi-Fi",a.fullWifi){onSettings(a.copy(fullWifi=it))}
            SwitchRow("Сохранять статьи офлайн",a.offline){onSettings(a.copy(offline=it))}
            Hint("Отключение удалит скачанные статьи. Анонсы сохранятся.")
        }}
        }
        "Внешний вид" -> {
        item { Panel("Тема и шрифт"){
            FlowRow(Modifier.fillMaxWidth().padding(top=4.dp,bottom=14.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Тема",color=c.text,modifier=Modifier.align(Alignment.CenterVertically))
                PremiumThemeId.entries.forEachIndexed { i,t ->
                    val active=t==theme
                    Text(listOf("AMOLED","Samsung Blue","Светлая","Neon")[i],color=if(active)c.accentBright else c.text,style=PremiumTheme.type.caption,
                        modifier=Modifier.align(Alignment.CenterVertically).background(if(active)c.background else c.divider,RoundedCornerShape(24.dp)).border(1.dp,if(active)c.accent else c.divider,RoundedCornerShape(24.dp)).clickable{onTheme(t)}.padding(10.dp))
                }
            }
            Text("Главный экран",color=c.text,modifier=Modifier.padding(bottom=8.dp))
            Seg(listOf("Сводка","Только текст"),if(a.homeText)1 else 0){onSettings(a.copy(homeText=it==1))}
            Hint(if(a.homeText)"Лента без фото: на экране больше новостей." else "Главная новость с фото и список. Если фото нет, видна обложка категории.")
            Choice("Размер интерфейса",a.font.toString()){dialog="Размер интерфейса"}
            Choice("Шрифт статьи",readerFaces[a.face]){dialog="Шрифт статьи"}
            Choice("Размер текста статьи",a.readerSize.toString()){dialog="Размер текста статьи"}
            SwitchRow("Анимации интерфейса",a.animations){onSettings(a.copy(animations=it))}
        }}
        item { Panel("Элементы главного экрана"){
            SwitchRow("Кнопка поиска",a.homeSearch){onSettings(a.copy(homeSearch=it))}
            Hint("Поиск по новостям")
            HorizontalDivider(color=c.divider)
            SwitchRow("Панель категорий",a.homeCategories){onSettings(a.copy(homeCategories=it))}
            Hint("Быстрый выбор категории в ленте")
            HorizontalDivider(color=c.divider)
            SwitchRow("AI-резюме главной новости",a.homeSummary){onSettings(a.copy(homeSummary=it))}
            Hint("Краткий текст под главной новостью")
        }}
        item { Panel("Чтение на внешнем экране"){
            listOf("В окне","На весь экран").forEachIndexed { index,label ->
                val full=index==1
                val active=a.fullReader==full
                if(full) HorizontalDivider(color=c.divider)
                Row(Modifier.fillMaxWidth().selectable(active,role=Role.RadioButton,onClick={onSettings(a.copy(fullReader=full))}).padding(vertical=10.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
                    val ink=if(active)c.accentBright else c.muted
                    Box(Modifier.size(34.dp,54.dp).border(1.dp,ink,RoundedCornerShape(6.dp)).padding(if(full)3.dp else 7.dp)){
                        Column(Modifier.fillMaxSize().background(c.divider,RoundedCornerShape(3.dp)).padding(3.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                            repeat(if(full)6 else 4){Box(Modifier.fillMaxWidth(if(it==0)0.7f else 1f).height(2.dp).background(ink))}
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.fillMaxWidth().height(4.dp).background(ink,RoundedCornerShape(2.dp)))
                        }
                    }
                    Text(label,modifier=Modifier.weight(1f),color=c.text)
                    RadioButton(active,null)
                }
            }
            Hint("На раскрытом экране статья открывается рядом со списком.")
        }}
        }
        "Лента" -> {
        item { Panel("Фильтр ленты"){
            SlowField("Показывать только со словами (через запятую)",a.includeWords){onSettings(a.copy(includeWords=it))}
            SlowField("Скрывать со словами",a.excludeWords){onSettings(a.copy(excludeWords=it))}
            SwitchRow("Убирать дубликаты",a.dedupe){onSettings(a.copy(dedupe=it))}
            Hint("Хранить новостей · источников: $sourceCount")
            val sizes=listOf(50,200,500)
            Seg(sizes.map{it.toString()},sizes.indexOf(a.keepNews)){onSettings(a.copy(keepNews=sizes[it]))}
            Choice("Очистить кэш",""){dialog="Очистить кэш"}
        }}
        }
        "Виджеты" -> {
        item { Panel(""){
            SwitchRow("Фото в виджетах",a.widgetImages){onSettings(a.copy(widgetImages=it))}
            SwitchRow("Время на виджете",a.widgetTime){onSettings(a.copy(widgetTime=it))}
            Choice("Непрозрачность виджета","${a.widgetOpacity}%"){dialog="Непрозрачность виджета"}
            Hint("Лента: новостей на странице")
            val counts=listOf(0,3,5,8)
            Seg(listOf("Авто","До 3","До 5","До 8"),counts.indexOf(a.widgetCount)){onSettings(a.copy(widgetCount=counts[it]))}
            Hint("Источник и категорию отдельного виджета можно сменить нажатием на его название.")
        }}
        }
        "Уведомления" -> {
        item { Panel(""){
            SwitchRow("Включить уведомления",a.notifyTop||a.notifyBreaking){if(it) onAskNotify();onSettings(a.copy(notifyTop=it,notifyBreaking=false))}
            if(a.notifyTop||a.notifyBreaking){
                SwitchRow("Все новые публикации",a.notifyTop){onSettings(a.copy(notifyTop=it,notifyBreaking=!it))}
                Hint(if(a.notifyTop)"Одна свежая новость за обновление." else "Только срочные новости или совпадения по словам.")
                Choice("Фильтр уведомлений",if(a.keywords.isBlank()) "Настроить" else "По словам"){dialog="Фильтр уведомлений"}
                SwitchRow("Без звука",a.notifyMuted){onSettings(a.copy(notifyMuted=it))}
            }
        }}
        }
        "AI-резюме" -> {
        item { Panel(""){
            var status by remember(a){mutableStateOf(0)}
            LaunchedEffect(a){
                while(true){
                    status=ProxyState.state(proxyPrefs.getInt("proxyResult",0),ProxyState.age(proxyPrefs),a.aiEndpoint.isNotBlank() && !a.localOnly && Budget.left()>0)
                    kotlinx.coroutines.delay(1500)
                }
            }
            val lamp=when(status){1->Color(0xFF22CF65);-1->Color(0xFFFF5353);else->c.text.copy(alpha=0.55f)}
            Row(Modifier.fillMaxWidth().clickable{dialog="Прокси Cloudflare"}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically){
                    Text("Прокси Cloudflare",style=PremiumTheme.type.body,color=c.text,modifier=Modifier.weight(1f,fill=false))
                    androidx.compose.foundation.Canvas(Modifier.size(24.dp)){
                        drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(lamp.copy(alpha=0.45f),Color.Transparent)))
                        drawCircle(lamp,radius=4.dp.toPx())
                    }
                }
                Text(if(a.aiEndpoint.isBlank())"Подключить ›" else "Настроить ›",color=c.accentBright,style=PremiumTheme.type.body)
            }
            Text(when(status){1->"Доступен";-1->"Ошибка подключения";else->when{a.aiEndpoint.isBlank()->"Не настроен";a.localOnly->"Офлайн";Budget.left()==0L->"Лимит исчерпан";else->"Нет свежей проверки"}},color=lamp,style=PremiumTheme.type.caption)
            Hint(when{status<0->"Новости загружаются напрямую, без AI"; !a.aiEnabled->"AI-резюме выключены";status==1->"AI-резюме включены";else->"Статус обновится при следующем запросе"})
            SwitchRow("Создавать резюме",a.aiEnabled){if(it && (a.token.isBlank()||a.aiEndpoint.isBlank()))dialog="Прокси Cloudflare" else onSettings(a.copy(aiEnabled=it))}
            // У своего Worker модель задаётся на сервере.
            if(Cloud.gateway(a.aiEndpoint)){
                Choice("Модель",Cloud.modelName(a.aiModel)){dialog="Модель"}
                Hint("Чем экономнее модель, тем больше новостей в день.")
            }
            if(a.aiEnabled){
                SwitchRow("Расширенное резюме",a.aiLong){onSettings(a.copy(aiLong=it))}
                Seg(listOf("Русский","English"),if(a.aiLanguage=="ru")0 else 1){onSettings(a.copy(aiLanguage=if(it==0)"ru" else "en"))}
                PremiumButton(text="Создать недостающие резюме",enabled=status>=0 && !a.localOnly && Budget.left()>0,onClick={RefreshScheduler.ai(ctx); Toast.makeText(ctx,"Задание добавлено",Toast.LENGTH_SHORT).show()})
            }
            // Без лаунчера этой настройки нет.
            if(a.launcherUrl.isNotBlank() || proxyPrefs.getLong(LAUNCHER_SEEN,0L)>0L){
                Choice("Worker для лаунчера",if(LauncherDigest.on(a))"Включён" else "Подключить"){dialog="Worker для лаунчера"}
                Hint("Готовит пересказы статей для страницы новостей лаунчера. На ленту и резюме здесь не влияет.")
            }
        }}
        }
        else -> {
        item { Panel(""){
            Hint("Источники, избранное и настройки одним файлом. Адрес и токен прокси в копию не попадают.")
            Row(Modifier.padding(vertical=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                PremiumButton(text="Сохранить копию",selected=true,onClick=onBackup)
                PremiumButton(text="Восстановить",onClick=onRestore)
            }
            Hint("Восстановление добавляет источники и избранное к имеющимся, а настройки заменяет.")
        }}
        }
        }
    }}
    if(dialog=="Worker для лаунчера") LauncherWorkerDialog(a,onSettings){dialog=""}
    else if(dialog=="Модель") ModelDialog(a,{next->if(!ProxyState.same(a,next))ProxyState.reset(proxyPrefs);onSettings(next)}){dialog=""}
    else if(dialog.isNotEmpty()){
        var entry by remember(dialog){mutableStateOf(when(dialog){"Лимит в сутки"->a.dailyMb.toString();"Фильтр уведомлений"->a.keywords;else->a.aiEndpoint})}
        var header by remember(dialog){mutableStateOf(a.extraName)}
        var headerValue by remember(dialog){mutableStateOf(a.extraValue)}
        var model by remember(dialog){mutableStateOf(a.aiModel)}
        var clearing by remember(dialog){mutableStateOf(false)}
        var busy by remember(dialog){mutableStateOf(false)}
        var secret by remember(dialog){mutableStateOf(a.token)}
        var msg by remember(dialog){mutableStateOf("")}
        val opts=when(dialog){
            "Размер интерфейса"->listOf(14,16,18)
            "Размер текста статьи"->listOf(14,16,18,20,22,24)
            "Шрифт статьи"->readerFaces.indices.toList()
            "Непрозрачность виджета"->listOf(40,70,100)
            else->emptyList()
        }
        AlertDialog(onDismissRequest={dialog=""},title={Text(dialog)},text={
            Column(Modifier.verticalScroll(rememberScrollState())){
                opts.forEach { n->Choice(if(dialog=="Шрифт статьи")readerFaces[n] else n.toString(),""){
                    onSettings(when(dialog){"Размер интерфейса"->a.copy(font=n);"Размер текста статьи"->a.copy(readerSize=n);"Шрифт статьи"->a.copy(face=n);else->a.copy(widgetOpacity=n)})
                    dialog=""
                }}
                when(dialog){
                    "Лимит в сутки"->WordField("От 1 до 10 000 МБ",entry){entry=it.filter(Char::isDigit).take(5)}
                    "Фильтр уведомлений"->WordField("Слова через запятую",entry){entry=it}
                    "Очистить кэш"->Text("Удалить несохранённые новости, их тексты и миниатюры? Избранное останется.")
                    "Прокси Cloudflare"->{
                        val gw=Cloud.gateway(entry)
                        val rest=Cloud.rest(entry)
                        Seg(listOf("Worker","AI Gateway"),if(gw)1 else 0){choice->
                            if((choice==1)!=gw){
                                entry=if(choice==1)"https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1/chat/completions" else ""
                                secret="";header="";headerValue="";msg="";clearing=false
                                if(choice==1){header=Cloud.idHeader;headerValue="news-proxy";model=Cloud.modelFor(entry,model.ifBlank{Cloud.modelDefault})}
                            }
                        }
                        if(rest) Hint("REST API · замените ACCOUNT_ID своим ID. При смене адреса токен очищается.")
                        WordField("HTTPS-адрес Worker или AI Gateway",entry){
                            if(it.trim()!=entry){secret="";headerValue="";header=""}
                            entry=it.trim();msg="";clearing=false
                            if(Cloud.rest(entry)){
                                header=Cloud.idHeader;headerValue="news-proxy";model=model.removePrefix("workers-ai/")
                            }
                        }
                        Hint(if(gw)"AI Gateway · /chat/completions добавится автоматически. Проверка вызывает модель. Полные статьи открываются напрямую по запросу." else "Worker · личный сервер для извлечения статей и резюме.")
                        OutlinedTextField(value=secret,onValueChange={secret=it.trim();msg=""},label={Text(if(rest)"API Token Cloudflare" else if(gw)"Токен провайдера" else "Личный токен Worker")},singleLine=true,visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
                        if(gw){
                            Seg(Cloud.models.map{it.name}+"Своя",Cloud.modelIndex(model).let{if(it<0)Cloud.models.size else it}){i->model=Cloud.models.getOrNull(i)?.let{Cloud.modelFor(entry,it.id)}.orEmpty();msg=""}
                            WordField("Модель AI",model){model=it.trim();msg=""}
                            if(model.isNotBlank() && !Cloud.modelNamed(model)) Hint("Введите название модели целиком, без пробелов.")
                            Hint("Проверка вызывает модель и расходует квоту. GPT-4.1 может потребовать оплаты.")
                        }
                        Hint("Authorization: Bearer добавляется автоматически. Дополнительный заголовок заполняйте, если его требует сервер.")
                        WordField("Имя дополнительного заголовка",header){header=it.substringBefore(':').trim();msg=""
                            if(it.contains(':')) headerValue=it.substringAfter(':').trim() else headerValue=""}
                        if(rest) TextButton(onClick={header=Cloud.idHeader;headerValue="news-proxy";msg=""}){Text("Подставить news-proxy")}
                        else if(gw) TextButton(onClick={header="cf-aig-authorization";headerValue="";msg=""}){Text("Подставить cf-aig-authorization")}
                        OutlinedTextField(value=headerValue,onValueChange={headerValue=it.trim();msg=""},label={Text("Значение заголовка")},singleLine=true,visualTransformation=if(header.equals(Cloud.idHeader,true)) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation())
                        if(header.equals("cf-aig-authorization",true)) Hint("Введите токен Gateway. Bearer добавится автоматически.")
                        if(rest && model.removePrefix("workers-ai/").startsWith("@cf/") && !header.equals(Cloud.idHeader,true)) Hint("Для Workers AI укажите cf-aig-gateway-id")
                        if(!Cloud.validHeader(header,headerValue)) Hint("Заполните оба поля или оставьте оба пустыми.")
                        if(entry.isNotBlank()) runCatching{Cloud.target(entry)}.exceptionOrNull()?.let { Hint(it.message.orEmpty()) }
                        TextButton(enabled=!busy && entry.isNotBlank()&&secret.isNotBlank()&&!a.localOnly,onClick={
                            val url=entry;val token=secret;val name=header;val v=headerValue;val m=model
                            busy=true;msg="Проверка…"
                            scope.launch {
                                val answer=withContext(Dispatchers.IO){runCatching{Cloud.call(url,token,"ping",header=name,value=v,model=m)}.getOrElse{
                                    when(it){
                                        is java.net.UnknownHostException -> "Домен не найден. Проверьте адрес и сеть"
                                        is java.net.SocketTimeoutException -> "Истекло время ожидания"
                                        is javax.net.ssl.SSLException -> "Ошибка сертификата HTTPS"
                                        else -> it.message?.takeIf { t-> t.startsWith("HTTP ") || it is IllegalArgumentException || t.startsWith("Нет ") || t.contains("лимит",true) } ?: "Проверьте адрес, сеть и настройки"
                                    }
                                }}
                                busy=false
                                if(url==entry && token==secret && name==header && v==headerValue && m==model) {
                                    msg=answer
                                    if(Budget.left()>0) ProxyState.mark(proxyPrefs,a.copy(aiEndpoint=url,token=token,extraName=name,extraValue=v,aiModel=m),answer.startsWith("HTTP 2"))
                                }
                            }
                        }){Text("Проверить подключение")}
                        TextButton(enabled=!busy,onClick={
                            entry="";secret="";header="";headerValue="";msg="";model=Cloud.modelDefault
                            onSettings(a.copy(aiEndpoint="",token="",extraName="",extraValue="",aiModel=Cloud.modelDefault,aiEnabled=false,depth=0))
                            ProxyState.reset(proxyPrefs)
                            dialog=""
                            Toast.makeText(ctx,"Адрес и токен удалены. AI отключён",Toast.LENGTH_SHORT).show()
                        }){Text("Очистить",color=Color(0xFFFF5353))}
                        Text(msg)
                    }
                }
            }
        },confirmButton={if(opts.isEmpty())TextButton(enabled=when(dialog){
            "Лимит в сутки"->(entry.toIntOrNull()?:0) in 1..10000
            "Прокси Cloudflare"->!busy && !clearing && secret.isNotBlank() && (!Cloud.rest(entry)||!model.removePrefix("workers-ai/").startsWith("@cf/")||header.equals(Cloud.idHeader,true)) && Cloud.validHeader(header,headerValue) && runCatching{Cloud.target(entry)}.isSuccess && (!Cloud.gateway(entry)||Cloud.modelNamed(model))
            else->true
        },onClick={
            when(dialog){
                "Лимит в сутки"->onSettings(a.copy(dailyMb=entry.toInt()))
                "Фильтр уведомлений"->onSettings(a.copy(keywords=entry.trim()))
                "Прокси Cloudflare"->{
                    val next=a.copy(aiEndpoint=entry,token=secret,extraName=header,extraValue=headerValue,aiModel=model,aiEnabled=a.aiEnabled&&entry.isNotBlank())
                    onSettings(next)
                    if(!ProxyState.same(a,next)) ProxyState.reset(proxyPrefs)
                    if(msg.isNotBlank() && !busy && Budget.left()>0) ProxyState.mark(proxyPrefs,next,msg.startsWith("HTTP 2"))
                }
                "Очистить кэш"->onClear()
            };dialog=""
        }){Text(if(dialog=="Очистить кэш")"Удалить" else "Сохранить")}},dismissButton={TextButton(onClick={dialog=""}){Text("Отмена")}})
    }
}
@Composable private fun ModelDialog(a:AppSettings,save:(AppSettings)->Unit,close:()->Unit){
    val c=PremiumTheme.colors
    val own=Cloud.models.size
    var pick by remember{mutableStateOf(Cloud.modelIndex(a.aiModel).let{if(it<0)own else it})}
    var name by remember{mutableStateOf(if(pick==own)a.aiModel else "")}
    val model=Cloud.modelFor(a.aiEndpoint,if(pick==own)name else Cloud.models[pick].id)
    AlertDialog(onDismissRequest=close,title={Text("Модель")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            (Cloud.models.map{it.name to it.note}+("Своя модель" to "ввести название вручную")).forEachIndexed{i,(title,note)->
                Row(Modifier.fillMaxWidth().selectable(i==pick,role=androidx.compose.ui.semantics.Role.RadioButton,onClick={pick=i}).padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(title,color=c.text,style=PremiumTheme.type.body)
                        Text(note,color=c.muted,style=PremiumTheme.type.caption)
                    }
                    androidx.compose.material3.RadioButton(selected=i==pick,onClick=null)
                }
            }
            if(pick==own) WordField("Название модели",name){name=it.trim()}
            if(model.isNotBlank() && !Cloud.modelNamed(model)) Hint("Введите название модели целиком, без пробелов.")
            else if(model.isNotBlank() && !Cloud.modelReady(a.aiEndpoint,model,a.extraName)) Hint("Для этой модели укажите заголовок cf-aig-gateway-id в «Прокси Cloudflare».")
            Hint("Готовые резюме не меняются, новая модель работает для следующих новостей.")
        }
    },confirmButton={TextButton(enabled=Cloud.modelReady(a.aiEndpoint,model,a.extraName),onClick={save(a.copy(aiModel=model));close()}){Text("Сохранить")}},
    dismissButton={TextButton(onClick=close){Text("Отмена")}})
}
@Composable private fun LauncherWorkerDialog(a:AppSettings,onSettings:(AppSettings)->Unit,close:()->Unit){
    var url by remember{mutableStateOf(a.launcherUrl)}
    var token by remember{mutableStateOf(a.launcherToken)}
    var msg by remember{mutableStateOf("")}
    var busy by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val wrong=if(url.isBlank())"" else if(Cloud.gateway(url))"Нужен адрес Worker, а не AI Gateway" else runCatching{Cloud.target(url)}.exceptionOrNull()?.message.orEmpty()
    val filled=url.isNotBlank() && token.isNotBlank() && wrong.isEmpty()
    AlertDialog(onDismissRequest=close,title={Text("Worker для лаунчера")},text={
        Column(Modifier.verticalScroll(rememberScrollState())){
            WordField("HTTPS-адрес Worker",url){url=it.trim();msg=""}
            OutlinedTextField(value=token,onValueChange={token=it.trim();msg=""},label={Text("TOKEN из Cloudflare")},singleLine=true,visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
            if(wrong.isNotEmpty()) Hint(wrong)
            Hint("Прокси для самой программы настраивается отдельно и не меняется.")
            TextButton(enabled=!busy && filled && !a.localOnly,onClick={
                busy=true;msg="Проверка…"
                scope.launch {
                    val answer=withContext(Dispatchers.IO){runCatching{Cloud.call(url,token,"ping")}.getOrElse{e->
                        e.message?.takeIf{it.startsWith("HTTP ")} ?: "Нет ответа. Проверьте адрес и сеть"}}
                    busy=false
                    msg=if(answer.startsWith("HTTP 2") && !answer.contains("для лаунчера")) "Worker отвечает, но в нём старый код. Вставьте новый." else answer
                }
            }){Text("Проверить")}
            if(a.launcherUrl.isNotBlank()) TextButton(onClick={onSettings(a.copy(launcherUrl="",launcherToken=""));close()}){Text("Отключить",color=Color(0xFFFF5353))}
            if(msg.isNotEmpty()) Text(msg)
        }
    },confirmButton={TextButton(enabled=filled && !busy,onClick={onSettings(a.copy(launcherUrl=url,launcherToken=token));close()}){Text("Сохранить")}},
        dismissButton={TextButton(onClick=close){Text("Отмена")}})
}
@Composable private fun Panel(title:String,content:@Composable ColumnScope.()->Unit){
    val c=PremiumTheme.colors
    val shape=RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().background(if(c.background==Color.Black)Color(0xFF0D0E10) else c.surface,shape).border(1.dp,c.divider,shape).padding(horizontal=16.dp,vertical=12.dp)){
        if(title.isNotEmpty()) Text(title,style=PremiumTheme.type.headline,color=c.text,modifier=Modifier.padding(bottom=9.dp))
        content()
    }
}
@Composable private fun Hint(text:String){Text(text,color=PremiumTheme.colors.muted,style=PremiumTheme.type.caption,modifier=Modifier.padding(vertical=5.dp))}
@Composable private fun Choice(name:String,value:String,click:()->Unit){
    val c=PremiumTheme.colors
    HorizontalDivider(color=c.divider)
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(vertical=13.dp),verticalAlignment=Alignment.CenterVertically){
        Text(name,color=c.text,modifier=Modifier.weight(1f),style=PremiumTheme.type.body)
        Text(value+"   ›",color=c.accentBright,style=PremiumTheme.type.body)
    }
}
@Composable private fun Seg(labels:List<String>,selected:Int,choose:(Int)->Unit){
    val c=PremiumTheme.colors
    Row(Modifier.fillMaxWidth().background(c.divider,RoundedCornerShape(8.dp))){
        labels.forEachIndexed{i,label->Text(label,color=if(i==selected)c.onAccent else c.text,textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=PremiumTheme.type.caption,modifier=Modifier.weight(1f).background(if(i==selected)c.fill else Color.Transparent,RoundedCornerShape(8.dp)).selectable(i==selected,onClick={choose(i)}).padding(vertical=12.dp))}
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = PremiumTheme.colors.text, style = PremiumTheme.type.body, modifier = Modifier.weight(1f))
        PremiumSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/** Сохраняет значение после паузы в наборе, а не на каждую букву. */
@Composable
private fun SlowField(label: String, value: String, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    val stored by rememberUpdatedState(value)
    val commit by rememberUpdatedState(onChange)
    LaunchedEffect(text) { kotlinx.coroutines.delay(900); if (text != stored) commit(text) }
    DisposableEffect(Unit) { onDispose { if (text != stored) commit(text) } }
    WordField(label, text) { text = it }
}

@Composable
private fun WordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun AddSourceDialog(
    categories: List<String>,
    onDismiss: () -> Unit,
    onCheck: suspend (String, String, String) -> Int,
    onAdd: (String, String, String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(categories.firstOrNull() ?: "Мир") }
    var checkText by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val colors = PremiumTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        titleContentColor = colors.text,
        textContentColor = colors.text,
        title = { Text("Новый RSS-источник", style = PremiumTheme.type.headline) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("https://…") }, singleLine = true)
                Text("Категория", color = colors.muted, style = PremiumTheme.type.caption)
                CategoryChoice(categories, category) { category = it }
                PremiumButton(text = "Проверить RSS", enabled = url.startsWith("https://"), onClick = {
                    scope.launch {
                        checkText = try {
                            "Найдено записей: ${onCheck(url, title, category)}"
                        } catch (error: FeedFailure) {
                            error.message ?: "Ошибка"
                        }
                    }
                })
                if (checkText.isNotBlank()) Text(checkText, color = colors.muted, style = PremiumTheme.type.caption)
            }
        },
        confirmButton = {
            TextButton(enabled = url.startsWith("https://") && title.isNotBlank() && category.isNotBlank(), onClick = { onAdd(url, title, category) }) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun CategoryChoice(categories: List<String>, selected: String, onSelect: (String) -> Unit) {
    var custom by remember { mutableStateOf(if (selected in categories) "" else selected) }
    Column(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
            categories.forEach { name ->
                PremiumButton(text = name, selected = selected == name, onClick = { custom = ""; onSelect(name) })
            }
        }
        OutlinedTextField(
            value = custom,
            onValueChange = {
                custom = it.take(40)
                onSelect(it.trim())
            },
            label = { Text("Или своя категория") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EditSourceDialog(source: RssSource, categories: List<String>, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(source.title) }
    var category by remember { mutableStateOf(source.category) }
    val colors = PremiumTheme.colors
    val options = (categories + source.category).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        titleContentColor = colors.text,
        textContentColor = colors.text,
        title = { Text("Источник", style = PremiumTheme.type.headline) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Название") }, singleLine = true)
                Text("Категория", color = colors.muted, style = PremiumTheme.type.caption)
                CategoryChoice(options, category) { category = it }
                Text(source.url, color = colors.muted, style = PremiumTheme.type.label)
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank() && category.isNotBlank(), onClick = { onSave(title, category) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

