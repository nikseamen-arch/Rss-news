package com.premiumnews.dashboard

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.premiumnews.dashboard.data.*
import com.premiumnews.dashboard.domain.newsId
import com.premiumnews.dashboard.network.Articles
import java.io.File
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Всё, чем пользуется свой лаунчер (My-launcher): методы и поля канала, фото, окна статей. И хранение новостей. */
@RunWith(AndroidJUnit4::class)
class LauncherContract {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val ctx = ins.targetContext
    private val feed = Uri.parse("content://com.premiumnews.reader.feed")
    private val prefs = ctx.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
    private val dao = NewsDatabase.get(ctx).newsDao()
    private val on = RssSource("https://example.org/on", "Включена", "Мир")
    private val off = RssSource("https://example.org/off", "Отключена", "Мир", enabled = false)

    private fun story(n: Int, source: RssSource = on) = "https://example.org/${source.title}/$n".let {
        NewsItem(newsId(it), "Проверочная ${source.title} $n", "Описание $n", it, source.title, "Мир",
            publishedAt = System.currentTimeMillis() - n * 60_000L, sourceUrl = source.url)
    }

    @Before fun fill() = runBlocking {
        prefs.edit().putBoolean("sources_seeded", true).putInt("depth", 0).putBoolean("full_wifi", false).commit()
        dao.allSources().forEach { dao.deleteSource(it) }
        dao.clearCache()
        dao.upsertSource(on); dao.upsertSource(off)
        dao.upsertNews((1..3).map { story(it) })
    }

    /** База общая с WidgetShots: свои новости, в том числе избранные, убираем. */
    @After fun clean() = runBlocking {
        dao.latest(500).forEach { dao.setSaved(it.id, false); dao.setSummarySaved(it.id, false) }
        dao.clearCache()
        dao.allSources().forEach { dao.deleteSource(it) }
    }

    @Test fun feedHasEveryFieldTheLauncherReads() {
        val json = ctx.contentResolver.call(feed, "feed", null, null)!!.getString("json")!!
        val items = JSONObject(json).getJSONArray("items")
        assertEquals(3, items.length())
        val first = items.getJSONObject(0)
        assertEquals(story(1).id, first.getString("id"))
        for (key in listOf("title", "source", "category", "published", "summary", "description", "read")) assertTrue(key, first.has(key))
    }

    @Test fun articleSummaryAndPicture() = runBlocking {
        val item = story(1)
        dao.updateSummary(item.id, "Суть")
        val answer = ctx.contentResolver.call(feed, "article", item.id, null)!!
        assertEquals("Описание 1", answer.getString("text"))
        assertEquals("Суть", answer.getString("summary"))
        assertNotNull(answer.getString("status"))
        assertTrue(dao.find(item.id)!!.read)
        File(ctx.filesDir, "articles").apply { mkdirs() }.resolve(item.id).writeText("Полный текст")
        assertEquals("Полный текст", ctx.contentResolver.call(feed, "article", item.id, null)!!.getString("text"))
        val uri = feed.buildUpon().path("image").appendQueryParameter("id", item.id).build()
        ctx.contentResolver.openFileDescriptor(uri, "r")!!.use { assertNotNull(BitmapFactory.decodeFileDescriptor(it.fileDescriptor)) }
    }

    @Test fun aiSettingsAndRefreshAnswer() {
        prefs.edit().putString("ai_endpoint", "https://test.workers.dev").putString("token", "demo").commit()
        val ai = ctx.contentResolver.call(feed, "ai", null, null)!!
        assertEquals("https://test.workers.dev", ai.getString("endpoint"))
        assertEquals("demo", ai.getString("token"))
        for (key in listOf("header", "value", "model")) assertTrue(key, ai.containsKey(key))
        prefs.edit().remove("ai_endpoint").remove("token").putBoolean("localOnly", true).commit()
        assertFalse(ctx.contentResolver.call(feed, "refresh", null, null)!!.getBoolean("started"))
        prefs.edit().putBoolean("localOnly", false).commit()
    }

    @Test fun digestForLauncherOnly() = runBlocking {
        val ready = story(1); val refused = story(2)
        dao.updateSummary(ready.id, "Резюме программы")
        // Офлайн: в сеть тест не ходит.
        prefs.edit().putString("launcher_url", "https://test.workers.dev").putString("launcher_token", "demo").putBoolean("localOnly", true).commit()
        try {
            File(ctx.filesDir, "launcher").apply { mkdirs() }.resolve(ready.id).writeText("ai\nПересказ\nв две строки")
            com.premiumnews.dashboard.network.Attempts(ctx, "launcher_refused", 86_400_000L).add(refused.id)
            val root = JSONObject(ctx.contentResolver.call(feed, "feed", null, null)!!.getString("json")!!)
            val state = root.getJSONObject("state")
            assertTrue(state.getBoolean("digest"))
            assertEquals(3, state.getInt("total")); assertEquals(2, state.getInt("ready"))
            assertEquals("offline", state.getString("problem")); assertFalse(state.getBoolean("busy"))
            assertEquals("Пересказ\nв две строки", root.getJSONArray("items").getJSONObject(0).getString("digest"))
            assertFalse(root.getJSONArray("items").getJSONObject(1).has("digest"))
            val answer = ctx.contentResolver.call(feed, "article", ready.id, null)!!
            assertEquals("Пересказ\nв две строки", answer.getString("text"))
            assertEquals("", answer.getString("summary")); assertEquals("ai", answer.getString("digestType"))
            assertEquals("rss", ctx.contentResolver.call(feed, "article", refused.id, null)!!.getString("digestType"))
            assertFalse(ctx.contentResolver.call(feed, "text", ready.id, null)!!.getBoolean("full"))
            File(ctx.filesDir, "articles").apply { mkdirs() }.resolve(ready.id).writeText("Вся статья")
            val full = ctx.contentResolver.call(feed, "text", ready.id, null)!!
            assertTrue(full.getBoolean("full")); assertEquals("Вся статья", full.getString("text"))
            // Сама программа видит своё резюме и описание из ленты.
            assertEquals("Резюме программы", dao.find(ready.id)!!.aiSummary)
            assertEquals("Описание 1", dao.find(ready.id)!!.description)
        } finally {
            prefs.edit().remove("launcher_url").remove("launcher_token").putBoolean("localOnly", false).commit()
            File(ctx.filesDir, "launcher").deleteRecursively(); File(ctx.filesDir, "articles").deleteRecursively()
        }
    }

    @Test fun bothStoryWindowsOpen() {
        for (name in listOf("LauncherReaderActivity", "MainActivity")) {
            val intent = Intent().setClassName(ctx.packageName, "com.premiumnews.dashboard.$name")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("news_id", story(2).id).putExtra("from_launcher", true)
                .putExtra("window_left", 40).putExtra("window_top", 200).putExtra("window_right", 900).putExtra("window_bottom", 1600)
            val screen = ins.startActivitySync(intent)
            Thread.sleep(3000)
            assertFalse("$name закрылось", screen.isFinishing)
            assertTrue(name, runBlocking { dao.find(story(2).id)!!.read })
            ins.runOnMainSync { screen.finish() }
        }
    }

    @Test fun notificationIsShown() = runBlocking {
        if (android.os.Build.VERSION.SDK_INT >= 33)
            ins.uiAutomation.grantRuntimePermission(ctx.packageName, "android.permission.POST_NOTIFICATIONS")
        val item = story(3)
        assertTrue(com.premiumnews.dashboard.worker.NewsNotification.show(ctx, item, prefs))
        delay(1500)
        assertTrue(com.premiumnews.dashboard.worker.NewsNotification.visible(ctx, item.id))
        ctx.getSystemService(android.app.NotificationManager::class.java).cancelAll()
    }

    @Test fun rssIsParsedOnDevice() {
        val xml = "<rss><channel><item><title>Заголовок</title><link>https://example.org/a</link><description>Текст</description></item></channel></rss>"
        assertEquals("Заголовок", com.premiumnews.dashboard.domain.RssParser().parse(on, xml).single().title)
    }

    @Test fun storedArticleDoesNotWaitForSlowSite() = runBlocking {
        val slow = story(1).copy(link = "https://10.255.255.1/slow")
        val ready = story(2)
        File(ctx.filesDir, "articles").apply { mkdirs() }.resolve(ready.id).writeText("Готовый текст")
        val loading = async(Dispatchers.IO) { Articles.read(ctx, slow, manual = true) }
        delay(1500)
        assertTrue("медленная загрузка не идёт", loading.isActive)
        assertEquals("Готовый текст", withTimeout(2000) { Articles.read(ctx, ready, manual = true) }.text)
        assertTrue(loading.isActive)
        loading.cancel()
    }

    @Test fun disabledFeedDoesNotPushOutActive() = runBlocking {
        dao.upsertNews((1..30).map { story(it, off).copy(publishedAt = System.currentTimeMillis()) } + (1..25).map { story(it) })
        dao.trimTo(20)
        assertEquals(20, dao.latestEnabled(100).size)
        assertEquals(40, dao.latest(100).size)
    }

    @Test fun restoreOldCopyAndRemoveSource() = runBlocking {
        val repository = NewsRepository(ctx)
        val item = story(1)
        dao.setSaved(item.id, true)
        val copy = repository.backup().toString(Charsets.UTF_8)
        dao.updateSummary(item.id, "Резюме"); dao.setSummarySaved(item.id, true); dao.markRead(item.id)
        repository.restore(copy)
        val now = dao.find(item.id)!!
        assertEquals("Резюме", now.aiSummary)
        assertTrue(now.saved && now.summarySaved && now.read)
        repository.removeSource(dao.findSource(on.url)!!)
        assertEquals(listOf(item.id), dao.latest(100).map { it.id })
    }
}
