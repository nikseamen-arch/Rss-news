package com.premiumnews.dashboard.feed

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.premiumnews.dashboard.data.*
import com.premiumnews.dashboard.network.*
import com.premiumnews.dashboard.worker.RefreshScheduler
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Пересказ статьи с Worker. type: ai — пересказ, excerpt — начало статьи (AI не ответил), short — короткая новость целиком. */
data class Digest(val text: String, val type: String) {
    val label get() = when (type) { "ai" -> "Пересказ AI"; "excerpt" -> "Начало статьи"; "short" -> "Новость целиком"; "wait" -> "Пересказ ещё не готов"; else -> "Кратко · сайт не отдал статью" }
}

/**
 * Готовит пересказы новостей для страницы лаунчера через отдельный Worker. Включается адресом в настройках.
 * Лента, читалка и AI-резюме самой программы этим не пользуются и не меняются.
 */
object LauncherDigest {
    /** Готовим всю страницу лаунчера. Готовое хранится, поэтому при обновлении запрашиваются только новые новости. */
    const val COUNT = FEED_LIMIT
    /** Фото в режиме «Экономия» заранее — только для верха страницы. */
    private const val SAVER_PHOTOS = 10
    private const val PARALLEL = 6
    private const val ROUNDS = 3
    /** Лаунчером не пользовались дольше — заранее не готовим: экономия трафика и квоты AI. */
    private const val ACTIVE = 6L * 60 * 60 * 1000

    @Volatile var refreshing = false
    @Volatile private var working = false
    /** До этого времени не повторяем: Worker ответил ошибкой или нет связи. */
    @Volatile private var pausedUntil = 0L
    @Volatile private var problem = ""
    /** Не ответили вовремя: до этого времени заранее не повторяем, только при открытии. */
    private val later = ConcurrentHashMap<String, Long>()
    private val slow = ConcurrentHashMap.newKeySet<String>()
    private val lost = AtomicInteger()
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun on(cfg: AppSettings) = cfg.launcherUrl.isNotBlank() && cfg.launcherToken.isNotBlank()
    private fun settings(c: Context) = AppSettings.load(c.getSharedPreferences("premium_ui", 0))
    private fun dir(c: Context) = File(c.filesDir, "launcher")
    private fun refused(c: Context) = Attempts(c, "launcher_refused", 86_400_000L)

    fun find(c: Context, id: String): Digest? = runCatching {
        Articles.file(dir(c), id)?.takeIf { it.isFile }?.readText()?.let { Digest(it.substringAfter('\n'), it.substringBefore('\n')) }
    }.getOrNull()

    internal fun store(c: Context, id: String, digest: Digest) {
        val target = Articles.file(dir(c), id) ?: return
        dir(c).mkdirs()
        val tmp = File(dir(c), "$id.tmp")
        tmp.writeText(digest.type + "\n" + digest.text)
        tmp.renameTo(target)
    }

    /** Новости страницы лаунчера в том же порядке, что он получает. */
    suspend fun page(c: Context, cfg: AppSettings = settings(c)) =
        NewsDatabase.get(c).newsDao().latestEnabled(200).forFeed("Все", cfg).take(FEED_LIMIT)

    private fun waiting(c: Context, items: List<NewsItem>): List<NewsItem> {
        val refused = refused(c)
        val now = System.currentTimeMillis()
        return items.take(COUNT).filter { find(c, it.id) == null && !refused.recent(it.id) && (later[it.id] ?: 0L) < now }
    }

    /** Ставит задание, если есть что готовить и это сейчас возможно. true: задание есть. */
    fun prepare(c: Context, items: List<NewsItem>, cfg: AppSettings = settings(c)): Boolean {
        if (!on(cfg)) return false
        if (working) return true
        if (System.currentTimeMillis() < pausedUntil || !RefreshScheduler.allowed(c) || waiting(c, items).isEmpty()) return false
        WorkManager.getInstance(c).enqueueUniqueWork("launcher-digest", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<LauncherDigestWorker>().build())
        return true
    }

    suspend fun afterRefresh(c: Context) {
        val prefs = c.getSharedPreferences("premium_ui", 0)
        if (System.currentTimeMillis() - prefs.getLong(LAUNCHER_SEEN, 0L) in 0L until ACTIVE) prepare(c, page(c))
    }

    /** Адрес или токен сменили: прошлая ошибка больше ничего не значит. */
    fun reset() { pausedUntil = 0L; problem = ""; later.clear() }

    /** Что показать вместо пересказа, которого нет. */
    fun missing(c: Context, item: NewsItem) = Digest(item.description.ifBlank { item.title }, if (refused(c).recent(item.id)) "rss" else "wait")

    /** Для лампочки в лаунчере. */
    fun state(c: Context, items: List<NewsItem>, cfg: AppSettings, queued: Boolean): JSONObject {
        val prefs = c.getSharedPreferences("premium_ui", 0)
        val updated = prefs.getLong("last_refresh_at", 0L)
        val first = items.take(COUNT)
        return JSONObject()
            .put("digest", on(cfg)).put("ready", if (on(cfg)) first.size - waiting(c, first).size else 0).put("total", first.size)
            .put("busy", refreshing || working || queued)
            .put("updated", updated).put("interval", cfg.refreshMinutes)
            .put("problem", when {
                cfg.localOnly -> "offline"
                Budget.left() == 0L -> "limit"
                !RefreshScheduler.allowed(c) -> "wifi"
                problem.isNotEmpty() -> problem
                prefs.getLong("last_attempt_at", 0L) > updated && !refreshing -> "sources"
                else -> ""
            })
    }

    internal suspend fun run(c: Context) {
        working = true
        try {
            val cfg = settings(c)
            if (!on(cfg)) return
            val items = page(c, cfg)
            // Одна медленная новость не держит остальные: шесть запросов идут независимо. Что не ответило — ещё два круга.
            for (round in 0 until ROUNDS) {
                val left = waiting(c, items)
                if (left.isEmpty()) break
                if (round > 0) delay(10_000)
                lost.set(0); slow.clear()
                val gate = Semaphore(PARALLEL)
                coroutineScope {
                    left.map { item ->
                        async(Dispatchers.IO) {
                            gate.withPermit { if (lost.get() < PARALLEL && System.currentTimeMillis() >= pausedUntil && RefreshScheduler.allowed(c)) make(c, item) }
                        }
                    }.awaitAll()
                }
                if (System.currentTimeMillis() < pausedUntil || !RefreshScheduler.allowed(c)) break
            }
            val now = System.currentTimeMillis()
            slow.forEach { later[it] = now + 600_000L }
            if (now >= pausedUntil && lost.get() > 0 && waiting(c, items).isNotEmpty()) { problem = "connection"; pausedUntil = now + 60_000L }
            if (cfg.prepareImages) {
                val cache = ThumbnailCache(c)
                val missing = withContext(Dispatchers.IO) { items.take(if (cfg.imageTraffic == ImageTraffic.SAVER) SAVER_PHOTOS else COUNT).filter { it.imageUrl.startsWith("https://") && !cache.has(it.imageUrl) } }
                if (missing.isNotEmpty()) PhotoWorker.enqueue(c, cfg.imageTraffic, missing, launcher = true)
            }
            dir(c).listFiles()?.sortedByDescending { it.lastModified() }?.drop(200)?.forEach { it.delete() }
        } finally { working = false }
    }

    /** Готовый пересказ или новый с Worker; null, если сейчас его не получить. */
    suspend fun make(c: Context, item: NewsItem): Digest? = withContext(Dispatchers.IO) {
        find(c, item.id) ?: locks.computeIfAbsent(item.id) { Mutex() }.withLock {
            find(c, item.id)?.let { return@withLock it }
            val cfg = settings(c)
            if (!on(cfg) || refused(c).recent(item.id) || !RefreshScheduler.allowed(c)) return@withLock null
            try {
                Cloud.digest(cfg.launcherUrl, cfg.launcherToken, item.link, cfg.aiLanguage).also { store(c, item.id, it); lost.set(0); pausedUntil = 0L; problem = "" }
            } catch (e: CancellationException) { throw e
            } catch (_: ArticleRefused) { refused(c).add(item.id); null
            } catch (_: InterruptedIOException) { slow.add(item.id); null // Долгий ответ — не обрыв связи.
            } catch (e: Exception) {
                if (noConnection(e)) lost.incrementAndGet()
                else { problem = "worker"; pausedUntil = System.currentTimeMillis() + 900_000L }
                null
            }
        }
    }
}

class LauncherDigestWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try { LauncherDigest.run(applicationContext) } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return Result.success()
    }
}
