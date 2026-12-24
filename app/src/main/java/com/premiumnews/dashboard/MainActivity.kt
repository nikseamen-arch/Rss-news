package com.premiumnews.dashboard

import androidx.compose.ui.graphics.asImageBitmap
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
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.NewsRepository
import com.premiumnews.dashboard.data.RssSource
import com.premiumnews.dashboard.data.NewsCategories
import com.premiumnews.dashboard.data.forFeed
import com.premiumnews.dashboard.data.premiumLead
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.Opml
import com.premiumnews.dashboard.ui.components.AISummaryCard
import com.premiumnews.dashboard.ui.components.BottomNavigationBar
import com.premiumnews.dashboard.ui.components.BreakingNewsCard
import com.premiumnews.dashboard.ui.components.CategoryCard
import com.premiumnews.dashboard.ui.components.EmptyState
import com.premiumnews.dashboard.ui.components.PremiumButton
import com.premiumnews.dashboard.ui.components.PremiumNewsCard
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
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import com.premiumnews.dashboard.network.Budget
import com.premiumnews.dashboard.network.Cloud
import com.premiumnews.dashboard.network.ProxyState
import android.net.Uri
import android.widget.Toast
import com.premiumnews.dashboard.worker.RefreshScheduler
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private lateinit var repository: NewsRepository
    private var pendingOpml = ""
    private var opmlMessage by mutableStateOf("")
    private var openNewsId by mutableStateOf<String?>(null)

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
                    val bytes = stream.use { it.readNBytes(2 * 1024 * 1024 + 1) }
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.premiumnews.dashboard.network.Budget.init(this)
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(this).okHttpClient(com.premiumnews.dashboard.network.SafeNetwork.client).build())
        repository = NewsRepository(this)
        openNewsId = intent?.getStringExtra(WidgetUpdater.EXTRA_ID)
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
                        val startAi=next.aiEnabled && !settings.aiEnabled
                        val photoChanged=next.imageTraffic!=settings.imageTraffic || next.prepareImages!=settings.prepareImages || next.wifiOnly!=settings.wifiOnly || next.localOnly!=settings.localOnly
                        settings = next
                        next.save(prefs)
                        if(photoChanged && next.prepareImages && next.imageTraffic==ImageTraffic.NORMAL)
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
                    onAskNotify = { askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                    onClear = { lifecycleScope.launch { repository.clearCache(); Articles.clear(this@MainActivity); WidgetUpdater.updateAll(this@MainActivity) } },
                    openNewsId = openNewsId,
                    onNewsOpened = { openNewsId = null },
                )
            }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openNewsId = intent.getStringExtra(WidgetUpdater.EXTRA_ID)
    }
}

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
    onAskNotify: () -> Unit,
    onClear: () -> Unit,
    openNewsId: String?,
    onNewsOpened: () -> Unit,
) {
    val news by repository.news.collectAsState(initial = emptyList())
    val saved by repository.saved.collectAsState(initial = emptyList())
    val summaries by repository.savedSummaries.collectAsState(initial = emptyList())
    val sources by repository.sources.collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf("Главная") }
    var filter by remember { mutableStateOf("Все") }
    var selected by remember { mutableStateOf<NewsItem?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RssSource?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    LaunchedEffect(openNewsId, news) {
        val id = openNewsId ?: return@LaunchedEffect
        val found = repository.find(id) ?: run { onNewsOpened(); return@LaunchedEffect }
        selected = found
        onNewsOpened()
    }
    val colors = PremiumTheme.colors

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        modifier = if (selected != null && settings.fullReader) Modifier.clearAndSetSemantics {} else Modifier,
        containerColor = colors.background,
        bottomBar = { BottomNavigationBar(selected = tab, onSelect = { tab = it }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = PremiumTheme.space.lg).then(if (settings.animations) Modifier.animateContentSize() else Modifier),
            verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm),
        ) {
            when (tab) {
                "Главная" -> HomeScreen(news, filter, settings, { filter = it }, onRefresh, { selected = it }) { item, value ->
                    scope.launch { repository.save(item.id, value) }
                }
                "Категории" -> CategoryScreen(news, filter, settings, onSettings) { next ->
                    filter = next
                    tab = "Главная"
                }
                "Избранное" -> FavoriteScreen(saved, summaries, settings, { selected = it }, { item, value ->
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
                else -> SettingsScreen(theme, settings, sources.size, onTheme, onSettings, onAskNotify, onClear)
            }
        }
    }
    if (showAdd) {
        val categories = categoryOptions(settings, sources)
        AddSourceDialog(categories, onDismiss = { showAdd = false }, onCheck = { url, title, category ->
            repository.check(url, title, category)
        }) { url, title, category ->
            scope.launch {
                try {
                    repository.addSource(url, title, category)
                    rememberCategory(settings, category, onSettings)
                    showAdd = false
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
    selected?.let { item ->
        LaunchedEffect(item.id) { repository.markRead(item.id) }
        val current = news.find { it.id == item.id } ?: saved.find { it.id == item.id } ?: summaries.find { it.id == item.id } ?: item
        ArticleDialog(
            current, settings,
            onDismiss = { selected = null },
            onSave = { value -> scope.launch { repository.save(current.id, value) } },
            onSummary = { value -> scope.launch { repository.saveSummary(current.id, value) } },
        )
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.HomeScreen(
    news: List<NewsItem>,
    filter: String,
    settings: AppSettings,
    onFilter: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (NewsItem) -> Unit,
    onSave: (NewsItem, Boolean) -> Unit,
) {
    val colors = PremiumTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(settings.homeSearch) { if(!settings.homeSearch) query="" }
    val visible = news.forFeed(filter, settings).filter { !settings.homeSearch || query.isBlank() || (it.title + " " + it.description + " " + it.source).contains(query.trim(), true) }
    val lead = visible.firstOrNull()
    val today = java.text.SimpleDateFormat("d MMMM, EEEE", java.util.Locale("ru")).format(java.util.Date())
    val named = (Catalog + settings.customCategories + news.map { it.category })
        .map { it.trim() }
        .filter { name -> name.isNotEmpty() && name !in settings.unsubscribed && news.any { it.category.equals(name, true) } }
        .distinct()
    val categories = listOf("Все") + named
    androidx.compose.runtime.LaunchedEffect(categories, filter) {
        if (filter != "Все" && categories.none { it.equals(filter, true) }) onFilter("Все")
    }
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("premium_ui", android.content.Context.MODE_PRIVATE)
    var refreshedAt by remember { mutableLongStateOf(prefs.getLong("last_refresh_at", 0L)) }
    val manager = remember { WorkManager.getInstance(context) }
    val work by manager.getWorkInfosForUniqueWorkFlow("rss-now").collectAsState(initial = emptyList())
    val periodic by manager.getWorkInfosForUniqueWorkFlow("rss-refresh").collectAsState(initial = emptyList())
    val refreshing = work.any { it.state == WorkInfo.State.RUNNING } || periodic.any { it.state == WorkInfo.State.RUNNING }
    LaunchedEffect(refreshing) {
        if (!refreshing) refreshedAt = prefs.getLong("last_refresh_at", 0L)
    }
    val subtitle = if (refreshedAt > 0L) {
        "$today  ·  обновлено " + DateUtils.getRelativeTimeSpanString(refreshedAt)
    } else {
        today
    }
    Column(Modifier.fillMaxSize()) {
        PremiumTopBar("Premium News", subtitle, onRefresh)
        if(settings.homeSearch) OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Поиск новостей") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = PremiumTheme.space.xl), verticalArrangement = Arrangement.spacedBy(PremiumTheme.space.md)) {
                if (lead != null) {
                    item {
                        BreakingNewsCard(
                            category = lead.category,
                            title = lead.title,
                            source = lead.source,
                            time = DateUtils.getRelativeTimeSpanString(lead.publishedAt).toString(),
                            imageUrl = if (settings.feedPhotos) lead.imageUrl else "",
                            saved = lead.saved,
                            onOpen = { onOpen(lead) },
                            onSave = { onSave(lead, !lead.saved) },
                        )
                    }
                    if(settings.homeSummary) item { AISummaryCard(summary = if (settings.aiEnabled) lead.aiSummary.ifBlank { lead.description } else lead.description, fromFeed = !settings.aiEnabled || lead.aiSummary.isBlank()) }
                }
                if(settings.homeCategories) {
                    item { Text("Категории", color = colors.muted, style = PremiumTheme.type.caption) }
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(PremiumTheme.space.sm)) {
                            categories.forEach { name ->
                                val count = if (name == "Все") news.size else news.count { it.category.equals(name, true) }
                                Box(Modifier.width(PremiumTheme.space.tile)) {
                                    CategoryCard(title = name, count = count, selected = filter == name, onClick = { onFilter(name) })
                                }
                            }
                        }
                    }
                } else if(filter!="Все") {
                    item { PremiumButton(text="Все новости · сбросить фильтр «$filter»",onClick={onFilter("Все")}) }
                }
                if (lead == null) {
                    item { EmptyState("Нет новостей по текущему фильтру. Потяните список вниз, чтобы обновить.") }
                } else {
                    item { Text("Последние новости", color = colors.muted, style = PremiumTheme.type.caption) }
                    items(visible.filter { it.id != lead.id }, key = { it.id }) { item ->
                        PremiumNewsCard(
                            category = item.category,
                            title = item.title,
                            source = item.source,
                            time = DateUtils.getRelativeTimeSpanString(item.publishedAt).toString(),
                            imageUrl = if (settings.feedPhotos) item.imageUrl else "",
                            compact = true,
                            unread = !item.read,
                            saved = item.saved,
                            onClick = { onOpen(item) },
                            onSave = { onSave(item, !item.saved) },
                        )
                    }
                }
            }
        }
    }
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
            val index=Catalog.indexOf(name).let { if(it<0) 10 else it }
            val assets=LocalContext.current.assets
            var image by remember(index){mutableStateOf(tileCache.get(index))}
            LaunchedEffect(index){
                if(image==null) image=withContext(Dispatchers.IO){
                    tileCache.get(index) ?: assets.open("categories/$index.webp").use {
                        android.graphics.BitmapFactory.decodeStream(it)?.asImageBitmap()?.also { bitmap-> tileCache.put(index,bitmap) }
                    }
                }
            }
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

private val tileCache=android.util.LruCache<Int,androidx.compose.ui.graphics.ImageBitmap>(11)

@Composable
private fun FavoriteScreen(
    items: List<NewsItem>,
    summaries: List<NewsItem>,
    settings: AppSettings,
    onOpen: (NewsItem) -> Unit,
    onSave: (NewsItem, Boolean) -> Unit,
    onSummary: (NewsItem, Boolean) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Все") }
    val categories = listOf("Все") + items.map { it.category }.filter { it.isNotBlank() }.distinct()
    val shown = items.forFeed(category, settings.copy(timeFilter = "all")).filter {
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
            PremiumNewsCard(
                category = item.category,
                title = item.title,
                source = item.source,
                time = DateUtils.getRelativeTimeSpanString(item.publishedAt).toString(),
                excerpt = item.description,
                imageUrl = if (settings.feedPhotos) item.imageUrl else "",
                compact = true,
                unread = !item.read,
                saved = true,
                onClick = { onOpen(item) },
                onSave = { onSave(item, false) },
            )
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
                source.lastFetched > 0 -> "Обновлено ${DateUtils.getRelativeTimeSpanString(source.lastFetched)}"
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
) {
    val c=PremiumTheme.colors
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val a=settings
    val proxyPrefs=ctx.getSharedPreferences("premium_ui",0)
    var dialog by remember { mutableStateOf("") }
    var used by remember { mutableLongStateOf(Budget.usage()) }
    LaunchedEffect(Unit){while(true){used=Budget.usage(); kotlinx.coroutines.delay(1500)}}
    PremiumTopBar("Настройки", "Сохраняются на устройстве")
    LazyColumn(verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=32.dp)){
        item { Panel("Внешний вид"){
            FlowRow(Modifier.fillMaxWidth().padding(top=4.dp,bottom=14.dp),
                horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Тема",color=c.text,modifier=Modifier.align(Alignment.CenterVertically))
                PremiumThemeId.entries.forEachIndexed { i,t ->
                    val active=t==theme
                    Text(listOf("AMOLED","Samsung Blue","Светлая","Neon")[i],color=if(active)c.accentBright else c.text,style=PremiumTheme.type.caption,
                        modifier=Modifier.align(Alignment.CenterVertically).background(if(active)c.background else c.divider,RoundedCornerShape(24.dp)).border(1.dp,if(active)c.accent else c.divider,RoundedCornerShape(24.dp)).clickable{onTheme(t)}.padding(10.dp))
                }
            }
            Choice("Размер интерфейса",a.font.toString()){dialog="Размер интерфейса"}
            Choice("Шрифт статьи",faces[a.face]){dialog="Шрифт статьи"}
            Choice("Размер текста статьи",a.readerSize.toString()){dialog="Размер текста статьи"}
        }}
        item { Panel("Предпросмотр новостей"){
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
            Hint("Текст прокручивается, кнопка «Закрыть» остаётся внизу.")
        }}
        item { Panel("Главный экран"){
            SwitchRow("Строка поиска",a.homeSearch){onSettings(a.copy(homeSearch=it))}
            Hint("Поиск по новостям")
            HorizontalDivider(color=c.divider)
            SwitchRow("Панель категорий",a.homeCategories){onSettings(a.copy(homeCategories=it))}
            Hint("Быстрый выбор категории в ленте")
            HorizontalDivider(color=c.divider)
            SwitchRow("AI-резюме главной новости",a.homeSummary){onSettings(a.copy(homeSummary=it))}
            Hint("Краткий текст под главной новостью")
        }}
        item { Panel("Предзагрузка новостей"){
            Seg(listOf("Анонс","Средняя","Полная"),a.depth){onSettings(a.copy(depth=it))}
            Hint(listOf("Только RSS. Статью можно загрузить вручную.","До 5000 знаков. Без прокси загружается HTML.","Весь доступный текст статей.")[a.depth])
            SwitchRow("Полный текст только по Wi-Fi",a.fullWifi){onSettings(a.copy(fullWifi=it))}
            SwitchRow("Сохранять статьи офлайн",a.offline){onSettings(a.copy(offline=it))}
            Hint("Отключение удалит скачанные статьи. Анонсы сохранятся.")
            SwitchRow("Анимации интерфейса",a.animations){onSettings(a.copy(animations=it))}
        }}
        item { Panel("Экономия трафика"){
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
                SwitchRow("Фото в виджетах",a.widgetImages){onSettings(a.copy(widgetImages=it))}
            }
            Text("Интервал обновления",color=c.text,modifier=Modifier.padding(vertical=8.dp))
            val times=listOf(15,30,60)
            Seg(times.map{"$it мин"},times.indexOf(a.refreshMinutes)){onSettings(a.copy(refreshMinutes=times[it]))}
            SwitchRow("Обновлять только по Wi-Fi",a.wifiOnly){onSettings(a.copy(wifiOnly=it))}
        }}
        item { Panel("Уведомления"){
            SwitchRow("Включить уведомления",a.notifyTop||a.notifyBreaking){if(it) onAskNotify();onSettings(a.copy(notifyTop=it,notifyBreaking=false))}
            if(a.notifyTop||a.notifyBreaking){
                SwitchRow("Все новые публикации",a.notifyTop){onSettings(a.copy(notifyTop=it,notifyBreaking=!it))}
                Hint(if(a.notifyTop)"Одна свежая новость за обновление." else "Только срочные новости или совпадения по словам.")
                Choice("Фильтр уведомлений",if(a.keywords.isBlank()) "Настроить" else "По словам"){dialog="Фильтр уведомлений"}
                SwitchRow("Без звука",a.notifyMuted){onSettings(a.copy(notifyMuted=it))}
            }
        }}
        item { Panel("AI и смарт-функции"){
            var status by remember(a){mutableStateOf(0)}
            LaunchedEffect(a){
                while(true){
                    status=ProxyState.state(proxyPrefs.getInt("proxyResult",0),ProxyState.age(proxyPrefs),a.aiEndpoint.isNotBlank() && !a.localOnly && Budget.left()>0)
                    kotlinx.coroutines.delay(1500)
                }
            }
            val lamp=when(status){1->Color(0xFF22CF65);-1->Color(0xFFFF5353);else->c.text.copy(alpha=0.55f)}
            HorizontalDivider(color=c.divider)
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
            SwitchRow("AI Summary",a.aiEnabled){if(it && (a.token.isBlank()||a.aiEndpoint.isBlank()))dialog="Прокси Cloudflare" else onSettings(a.copy(aiEnabled=it))}
            if(a.aiEnabled){
                SwitchRow("Расширенное резюме",a.aiLong){onSettings(a.copy(aiLong=it))}
                Seg(listOf("Русский","English"),if(a.aiLanguage=="ru")0 else 1){onSettings(a.copy(aiLanguage=if(it==0)"ru" else "en"))}
                PremiumButton(text="Создать недостающие резюме",enabled=status>=0 && !a.localOnly && Budget.left()>0,onClick={RefreshScheduler.ai(ctx); Toast.makeText(ctx,"Задание добавлено",Toast.LENGTH_SHORT).show()})
            }
            SwitchRow("Офлайн-режим",a.localOnly){onSettings(a.copy(localOnly=it))}
            Hint("Приостанавливает сетевые загрузки приложения.")
            Choice("Непрозрачность виджета","${a.widgetOpacity}%"){dialog="Непрозрачность виджета"}
        }}
        item { Panel("Лента и виджеты"){
            WordField("Искать слова через запятую",a.includeWords){onSettings(a.copy(includeWords=it))}
            WordField("Исключить слова",a.excludeWords){onSettings(a.copy(excludeWords=it))}
            SwitchRow("Убирать дубликаты",a.dedupe){onSettings(a.copy(dedupe=it))}
            Hint("NEWS FEED · новостей на странице")
            val counts=listOf(0,3,5,8)
            Seg(listOf("Авто","До 3","До 5","До 8"),counts.indexOf(a.widgetCount)){onSettings(a.copy(widgetCount=counts[it]))}
            SwitchRow("Время на виджете",a.widgetTime){onSettings(a.copy(widgetTime=it))}
            Hint("Хранить новостей · источников: $sourceCount")
            val sizes=listOf(50,200,500)
            Seg(sizes.map{it.toString()},sizes.indexOf(a.keepNews)){onSettings(a.copy(keepNews=sizes[it]))}
            Choice("Очистить кэш",""){dialog="Очистить кэш"}
        }}
    }
    if(dialog.isNotEmpty()){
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
            "Шрифт статьи"->faces.indices.toList()
            "Непрозрачность виджета"->listOf(40,70,100)
            else->emptyList()
        }
        AlertDialog(onDismissRequest={dialog=""},title={Text(dialog)},text={
            Column(Modifier.verticalScroll(rememberScrollState())){
                opts.forEach { n->Choice(if(dialog=="Шрифт статьи")faces[n] else n.toString(),""){
                    onSettings(when(dialog){"Размер интерфейса"->a.copy(font=n);"Размер текста статьи"->a.copy(readerSize=n);"Шрифт статьи"->a.copy(face=n);else->a.copy(widgetOpacity=n)})
                    dialog=""
                }}
                when(dialog){
                    "Лимит в сутки"->WordField("От 1 до 10 000 МБ",entry){entry=it.filter(Char::isDigit).take(5)}
                    "Фильтр уведомлений"->WordField("Слова через запятую",entry){entry=it}
                    "Очистить кэш"->Text("Удалить несохранённые новости, тексты статей и миниатюры?")
                    "Прокси Cloudflare"->{
                        val gw=Cloud.gateway(entry)
                        val rest=Cloud.rest(entry)
                        Seg(listOf("Worker","AI Gateway"),if(gw)1 else 0){choice->
                            if((choice==1)!=gw){
                                entry=if(choice==1)"https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1/chat/completions" else ""
                                secret="";header="";headerValue="";msg="";clearing=false
                                if(choice==1){header=Cloud.idHeader;headerValue="news-proxy";model=Cloud.modelDefault.removePrefix("workers-ai/")}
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
                            val llama=if(rest)Cloud.modelDefault.removePrefix("workers-ai/") else Cloud.modelDefault
                            Seg(listOf("Llama 3.3","GPT-4.1","Своя"),when(model){llama->0;"openai/gpt-4.1"->1;else->2}){model=when(it){0->llama;1->"openai/gpt-4.1";else->""};msg=""}
                            WordField("Модель AI",model){model=it.trim();msg=""}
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
            "Прокси Cloudflare"->!busy && !clearing && secret.isNotBlank() && (!Cloud.rest(entry)||!model.removePrefix("workers-ai/").startsWith("@cf/")||header.equals(Cloud.idHeader,true)) && Cloud.validHeader(header,headerValue) && runCatching{Cloud.target(entry)}.isSuccess && (!Cloud.gateway(entry)||model.isNotBlank())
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
private val faces=listOf("Системный","С засечками","Моноширинный")
@Composable private fun Panel(title:String,content:@Composable ColumnScope.()->Unit){
    val c=PremiumTheme.colors
    val shape=RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().background(if(c.background==Color.Black)Color(0xFF0D0E10) else c.surface,shape).border(1.dp,c.divider,shape).padding(12.dp)){
        Text(title,style=PremiumTheme.type.headline,color=c.text,modifier=Modifier.padding(bottom=9.dp))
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
        labels.forEachIndexed{i,label->Text(label,color=if(i==selected)c.onAccent else c.text,textAlign=androidx.compose.ui.text.style.TextAlign.Center,style=PremiumTheme.type.caption,modifier=Modifier.weight(1f).background(if(i==selected)c.accent else Color.Transparent,RoundedCornerShape(8.dp)).selectable(i==selected,onClick={choose(i)}).padding(vertical=12.dp))}
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = PremiumTheme.colors.text, style = PremiumTheme.type.body, modifier = Modifier.weight(1f))
        PremiumSwitch(checked = checked, onCheckedChange = onChange)
    }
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

@Composable
private fun ArticleDialog(
    item: NewsItem,
    opt: AppSettings,
    onDismiss: () -> Unit,
    onSave: (Boolean) -> Unit,
    onSummary: (Boolean) -> Unit,
) {
    val colors = PremiumTheme.colors
    val context = LocalContext.current
    var request by remember(item.id) { mutableStateOf(0) }
    var article by remember(item.id) { mutableStateOf(Articles.ResultText(item.description.take(1800), "Текст из RSS")) }
    var loading by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(item.id, request) {
        loading = true
        try { article = Articles.read(context.applicationContext,item,manual=request>0) }
        finally { loading = false }
    }
    val share: () -> Unit = {
        val intent=Intent(Intent.ACTION_SEND).apply {
            type="text/plain"
            putExtra(Intent.EXTRA_TEXT,item.title+"\n"+item.link)
        }
        context.startActivity(Intent.createChooser(intent,"Поделиться"))
    }
    val content: @Composable ColumnScope.() -> Unit = {
        if(opt.fullReader) Text(item.title,color=colors.text,style=PremiumTheme.type.title)
        else Text(item.source+"  ·  "+item.category,color=colors.accent,style=PremiumTheme.type.caption)
                Text(if(loading) "Загрузка текста…" else article.status, color=colors.muted, style=PremiumTheme.type.caption)

                Text(article.text, color=colors.text,style=PremiumTheme.type.body.copy(fontSize=opt.readerSize.sp,lineHeight=(opt.readerSize+7).sp,fontFamily=listOf(FontFamily.Default,FontFamily.Serif,FontFamily.Monospace)[opt.face]))
                if (opt.aiEnabled && item.aiSummary.isNotBlank() && item.aiSummary.trim() != article.text.trim())
                    AISummaryCard(summary = item.aiSummary, fromFeed = false)
                if (article.status != "Текст статьи" || (opt.depth==1 && request==0)) PremiumButton(text = if(Cloud.gateway(opt.aiEndpoint)) "Загрузить с сайта" else "Загрузить полностью", enabled = !loading, onClick = { request++ })
                PremiumButton(text = "Открыть на сайте", enabled = item.link.startsWith("https://"), onClick = {
                    try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link))) }
                    catch (_: Exception) { Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show() }
                })
        if(!opt.fullReader) {
            PremiumButton(text="Поделиться",onClick=share)
            PremiumButton(text=if(item.saved) "Убрать из избранного" else "В избранное",onClick={onSave(!item.saved)})
        }
        if(opt.aiEnabled && item.aiSummary.isNotBlank())
            PremiumButton(text=if(item.summarySaved)"Убрать резюме" else "Сохранить резюме",onClick={onSummary(!item.summarySaved)})
    }
    if(!opt.fullReader){
        AlertDialog(onDismissRequest=onDismiss,containerColor=colors.card,titleContentColor=colors.text,textContentColor=colors.text,
            title={Text(item.title,style=PremiumTheme.type.headline,maxLines=5,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)},
            text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)},
            confirmButton={TextButton(onClick=onDismiss){Text("Закрыть")}})
        return
    }
    // Keep the reader bounded by the Activity window, including on foldable displays.
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while(true) awaitPointerEvent() } }) {
        Column(Modifier.fillMaxSize().background(if(colors.background==Color.Black) Color(0xFF10151E) else colors.background).windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures)),
            horizontalAlignment=Alignment.CenterHorizontally){
            Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick=onDismiss){Icon(Icons.AutoMirrored.Filled.ArrowBack,"Назад",tint=colors.text)}
                Text(item.source+" · "+item.category,Modifier.weight(1f),color=colors.accentBright,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                IconButton(onClick={onSave(!item.saved)}){
                    Icon(painterResource(if(item.saved)R.drawable.nav_bookmark else R.drawable.nav_bookmark_border),
                        if(item.saved)"Убрать из избранного" else "В избранное",tint=if(item.saved)colors.accentBright else colors.text)
                }
                IconButton(onClick=share){Icon(Icons.Filled.Share,"Поделиться",tint=colors.text)}
            }
            Column(Modifier.weight(1f).widthIn(max=720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=14.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
            HorizontalDivider(color=colors.divider)
            TextButton(onClick=onDismiss,modifier=Modifier.padding(start=16.dp,end=16.dp,top=8.dp,bottom=12.dp).widthIn(max=720.dp).fillMaxWidth().heightIn(min=48.dp)
                .background(colors.accent.copy(alpha=0.14f),RoundedCornerShape(26.dp))){
                Text("Закрыть",style=PremiumTheme.type.headline,color=colors.accentBright)
            }
        }
    }
}
