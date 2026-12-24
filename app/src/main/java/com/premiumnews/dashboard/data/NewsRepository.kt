package com.premiumnews.dashboard.data

import android.content.Context
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.OpmlFeed
import com.premiumnews.dashboard.domain.RssParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.room.withTransaction
import com.premiumnews.dashboard.network.ThumbnailCache
import com.premiumnews.dashboard.network.SafeNetwork
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class NewsRepository(context: Context) {
    private val appContext=context.applicationContext
    private val db = NewsDatabase.get(context)
    private val dao = db.newsDao()
    private val thumbs = ThumbnailCache(context.applicationContext)
    companion object { private val refreshLock = Mutex() }
    private val parser = RssParser(SafeNetwork.enableCache(context.cacheDir))
    private val prefs = context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
    val news: Flow<List<NewsItem>> = dao.observeEnabled()
    val saved: Flow<List<NewsItem>> = dao.observeSaved()
    val savedSummaries: Flow<List<NewsItem>> = dao.observeSavedSummaries()
    val sources: Flow<List<RssSource>> = dao.observeSources()

    suspend fun seedBuiltIns() {
        if (prefs.getBoolean("sources_seeded", false) || dao.sourceCount() > 0) {
            prefs.edit().putBoolean("sources_seeded", true).apply()
            return
        }
        listOf(
            RssSource("https://feeds.bbci.co.uk/news/world/rss.xml", "BBC World", "Мир", builtIn = true),
            RssSource("https://www.theguardian.com/world/rss", "The Guardian World", "Мир", builtIn = true),
            RssSource("https://www.aljazeera.com/xml/rss/all.xml", "Al Jazeera", "Ближний Восток", builtIn = true),
            RssSource("https://www.reuters.com/world/rss", "Reuters World", "Мир", builtIn = true)
        ).let { list ->
            // Одной транзакцией: иначе фоновое обновление видит только часть источников.
            db.withTransaction { list.forEach { dao.upsertSource(it) } }
        }
        prefs.edit().putBoolean("sources_seeded", true).apply()
    }
    /** false: такой адрес уже есть. */
    suspend fun addSource(url: String, title: String, category: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("https://")) throw FeedFailure("Неверный URL")
        val existing = dao.findSource(clean)
        if (existing != null) return false
        dao.upsertSource(RssSource(clean, title.trim(), category.trim().ifBlank { "Общее" }, sortOrder = dao.sourceCount()))
        return true
    }
    suspend fun check(url: String, title: String, category: String): Int {
        return withContext(Dispatchers.IO) { parser.fetch(RssSource(url.trim(), title.ifBlank { "Проверка" }, category.ifBlank { "Общее" })).size }
    }
    suspend fun setEnabled(url: String, enabled: Boolean) = dao.setEnabled(url, enabled)
    suspend fun setAllEnabled(enabled: Boolean) = dao.setAllEnabled(enabled)
    suspend fun setFavorite(url: String, favorite: Boolean) = dao.setSourceFavorite(url, favorite)
    suspend fun move(source: RssSource, delta: Int, ordered: List<RssSource>) {
        val index = ordered.indexOfFirst { it.url == source.url }
        val target = index + delta
        if (index < 0 || target !in ordered.indices) return
        val next = ordered.toMutableList()
        val item = next.removeAt(index)
        next.add(target, item)
        next.forEachIndexed { order, row -> dao.setSourceOrder(row.url, order) }
    }
    suspend fun edit(source: RssSource, title: String, category: String) {
        val nextTitle = title.trim()
        val nextCategory = category.trim().ifBlank { "Общее" }
        if (nextTitle.isEmpty()) return
        db.withTransaction {
            if (nextCategory != source.category) dao.setNewsCategory(source.url, source.title, nextCategory)
            if (nextTitle != source.title) dao.renameNewsSource(source.url, source.title, nextTitle)
            dao.updateSourceMeta(source.url, nextTitle, nextCategory)
        }
    }
    suspend fun removeSource(source: RssSource) {
        dao.deleteSource(source)
        dao.deleteUnsavedBySource(source.url, source.title)
    }
    suspend fun importFeeds(feeds: List<OpmlFeed>) {
        feeds.forEach { feed ->
            val existing = dao.findSource(feed.url)
            if (existing?.builtIn == true) return@forEach
            if (existing == null) addSource(feed.url, feed.title, feed.category)
            else dao.updateSourceMeta(feed.url, feed.title, feed.category)
        }
    }
    suspend fun refresh(keepNews: Int = 200): Int = refreshLock.withLock {
        seedBuiltIns()
        if (System.currentTimeMillis() - prefs.getLong("last_refresh_at", 0L) < 30_000) return@withLock 0
        var total = 0
        var successes = 0
        prefs.edit().putLong("last_attempt_at", System.currentTimeMillis()).apply()
        val needImage = mutableListOf<Pair<String, String>>()
        dao.enabledSources().forEach { source ->
            load(source, needImage)?.let { successes++; total += it }
        }
        if (successes > 0) prefs.edit().putLong("last_refresh_at", System.currentTimeMillis()).apply()
        else if (dao.enabledSources().isNotEmpty()) throw FeedFailure("Все источники недоступны")
        if (AppSettings.load(prefs).lookUpCovers && AppSettings.load(prefs).aiEndpoint.isBlank()) fillPreviews(needImage)
        dao.prune(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
        dao.trimTo(keepNews.coerceIn(20, 500))
        val settings = AppSettings.load(prefs)
        if (settings.prepareImages && settings.imageTraffic == ImageTraffic.NORMAL)
            com.premiumnews.dashboard.network.PhotoWorker.enqueue(appContext, settings.imageTraffic)
        total
    }

    /** Загружает одну ленту сразу после добавления, не трогая остальные. */
    suspend fun refreshOne(url: String): Int? = refreshLock.withLock {
        if (!com.premiumnews.dashboard.worker.RefreshScheduler.allowed(appContext)) return@withLock null
        dao.findSource(url.trim())?.let { load(it, mutableListOf()) }
    }

    /** Число записей ленты или null при ошибке. */
    private suspend fun load(source: RssSource, needImage: MutableList<Pair<String, String>>): Int? {
            val now = System.currentTimeMillis()
            try {
                val items = withContext(Dispatchers.IO) { parser.fetch(source, AppSettings.load(prefs).imageTraffic, AppSettings.load(prefs).depth) }
                db.withTransaction { items.forEach { incoming ->
                    val old = dao.find(incoming.id)
                    val published = publishedOr(incoming.publishedAt, old?.publishedAt, now)
                    val image = incoming.imageUrl.ifBlank { old?.imageUrl.orEmpty() }
                    dao.upsertOne(
                        if (old == null) incoming.copy(imageUrl = image, publishedAt = published) else incoming.copy(
                            publishedAt = published,
                            imageUrl = image,
                            saved = old.saved,
                            read = old.read,
                            aiSummary = old.aiSummary.ifBlank { incoming.aiSummary },
                            summarySaved = old.summarySaved,
                        )
                    )
                    if (image.isBlank()) needImage += incoming.id to incoming.link
                }
                }
                dao.markFetch(source.url, now, "ok", "")
                return items.size
            } catch (error: CancellationException) { throw error
            } catch (error: FeedFailure) {
                dao.markFetch(source.url, now, "error", error.message ?: "Ошибка")
            } catch (_: Exception) {
                dao.markFetch(source.url, now, "error", "Сервер недоступен")
            }
            return null
    }

    private suspend fun fillPreviews(missing: List<Pair<String, String>>) {
        // Страницу каждой статьи проверяем один раз, даже если обложки там нет.
        val checked = com.premiumnews.dashboard.network.Attempts(appContext, "cover_checked", 14L * 24 * 60 * 60 * 1000)
        val picks = missing.filterNot { checked.recent(it.first) }.take(4)
        if (picks.isEmpty()) return
        withTimeoutOrNull(60_000) {
            coroutineScope {
                picks.map { (id, link) ->
                    async(Dispatchers.IO) {
                        if (!AppSettings.load(prefs).lookUpCovers) return@async
                        val url = try { parser.previewImage(link).orEmpty() } catch (_: java.io.IOException) { return@async }
                        checked.add(id)
                        if (url.isNotBlank()) dao.setImage(id, url)
                    }
                }.awaitAll()
            }
        }
    }

    suspend fun backup(): String = Backup.export(prefs, dao.allSources(), dao.keptNews())
    suspend fun restore(raw: String): Backup.Content {
        val data = Backup.parse(raw)
        db.withTransaction {
            data.sources.forEach { dao.upsertSource(it) }
            data.news.forEach { incoming ->
                val old = dao.find(incoming.id)
                dao.upsertOne(incoming.copy(saved = incoming.saved || old?.saved == true, summarySaved = incoming.summarySaved || old?.summarySaved == true))
            }
        }
        Backup.applySettings(prefs, data.settings)
        prefs.edit().putBoolean("sources_seeded", true).apply()
        return data
    }

    suspend fun clearCache() { dao.clearCache(); withContext(Dispatchers.IO) { thumbs.clear() } }
    suspend fun latest(limit: Int = 20) = dao.latestEnabled(limit)
    suspend fun find(id: String) = dao.find(id)
    suspend fun save(id: String, saved: Boolean) = dao.setSaved(id, saved)
    suspend fun saveSummary(id: String, saved: Boolean) = dao.setSummarySaved(id, saved)
    suspend fun markRead(id: String) = dao.markRead(id)
    suspend fun unreadCount() = dao.unreadCount()
}

/** Дата ленты; если её нет или она из будущего, берётся прежняя либо текущая. */
internal fun publishedOr(incoming: Long, old: Long?, now: Long): Long =
    if (incoming in 1L..(now + 600_000L)) minOf(incoming, now) else old?.coerceAtMost(now) ?: now
