package com.premiumnews.dashboard

import com.premiumnews.dashboard.data.*
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.RssParser
import com.premiumnews.dashboard.domain.Xml
import com.premiumnews.dashboard.domain.newsId
import com.premiumnews.dashboard.widget.forWidget
import com.premiumnews.dashboard.network.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Проверки исправлений 1.7.0. */
class FixesTest {
    init { Xml.create = { org.kxml2.io.KXmlParser() } }
    private val parser = RssParser()
    private val source = RssSource("https://example.com/rss", "Лента", "Мир")
    private fun one(item: String) = parser.parse(source, """<rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:dc="http://purl.org/dc/elements/1.1/"><channel><item>$item</item></channel></rss>""").single()

    @Test fun dates() {
        val utc = 1798095600000L // 24.12.2026 07:00 UTC
        val local = utc - 3 * 3600_000L
        for (raw in listOf("Thu, 24 Dec 2026 07:00:00 GMT", "2026-12-24T07:00:00Z", "2026-12-24T07:00:00.123Z", "Thu, 24 Dec 2026 07:00 GMT",
            "24 Dec 2026 07:00:00 GMT", "\n Thu, 24 Dec 2026 07:00:00 GMT\n", "Thu, 24 Dec 26 07:00:00 GMT", "2026-12-24 07:00:00")) assertEquals(raw, utc, parser.parseDate(raw))
        for (raw in listOf("Thu, 24 Dec 2026 07:00:00 +0300", "Thu, 24 Dec 2026 07:00 +0300", "2026-12-24T07:00:00.5+03:00", "2026-12-24T07:00:00+0300", "2026-12-24T07:00+03:00"))
            assertEquals(raw, local, parser.parseDate(raw))
        assertEquals(0L, parser.parseDate("вчера"))
    }
    @Test fun futureAndMissingDates() {
        val now = 1_000_000_000L
        assertEquals(5L, publishedOr(5L, null, now))
        assertEquals(now, publishedOr(0L, null, now))
        assertEquals(7L, publishedOr(0L, 7L, now))
        assertEquals(7L, publishedOr(now * 2, 7L, now))
        assertEquals(now, publishedOr(now * 2, null, now))
    }
    @Test fun httpLinksBecomeHttps() = assertEquals("https://example.com/a", one("<title>A</title><link>http://example.com/a</link>").link)
    @Test fun nestedTitlesIgnored() {
        assertEquals("Новость", one("<title>Новость</title><media:title>Подпись</media:title><link>https://example.com/a</link>").title)
        assertEquals("Новость", one("<title>Новость</title><source><title>Сайт</title></source><link>https://example.com/a</link>").title)
    }
    @Test fun entitiesDecoded() {
        val item = one("<title><![CDATA[Moscow&#8217;s &laquo;план&raquo; &mdash; 5 < 7]]></title><link>https://example.com/a</link><description><![CDATA[<p>Да&nbsp;и&hellip;</p>]]></description>")
        assertEquals("Moscow\u2019s «план» — 5 < 7", item.title)
        assertEquals("Да и…", item.description.trim())
    }
    @Test fun dublinCoreDate() = assertTrue(one("<title>A</title><link>https://example.com/a</link><dc:date>2026-12-24T07:00:00Z</dc:date>").publishedAt > 0)
    @Test fun oldEncoding() {
        val body = "Очень длинный русский абзац для проверки кодировки. ".repeat(5).trim()
        val bytes = """<html><head><meta http-equiv="Content-Type" content="text/html; charset=windows-1251"></head><body><article><p>$body</p></article></body></html>""".toByteArray(charset("windows-1251"))
        assertEquals(body, Articles.extract(bytes, null, "https://example.com", ""))
    }
    @Test fun refusedArticleIsNotProxyFailure() {
        assertTrue(Cloud.refused(403, """{"text":"Domain"}""", false))
        assertTrue(Cloud.refused(502, """{"text":"Unavailable"}""", false))
        assertTrue(Cloud.refused(422, "", false))
        assertFalse(Cloud.refused(401, """{"text":"Unauthorized"}""", false))
        assertFalse(Cloud.refused(502, "<html>", false))
        assertFalse(Cloud.refused(403, "", true))
        val prefs = MemoryPrefs()
        val cfg = AppSettings(aiEndpoint = "https://test.workers.dev", token = "demo").also { it.save(prefs) }
        runCatching { ProxyState.track(prefs, cfg) { throw ArticleRefused("x") } }
        assertEquals(1, prefs.getInt("proxyResult", 0))
        ProxyState.reset(prefs)
        runCatching { ProxyState.track(prefs, cfg) { throw java.net.UnknownHostException() } }
        assertEquals(0, prefs.getInt("proxyResult", 0))
        runCatching { ProxyState.track(prefs, cfg) { throw java.io.IOException("HTTP 401") } }
        assertEquals(-1, prefs.getInt("proxyResult", 0))
    }
    @Test fun clockIsExact() {
        val time = 1798095600000L
        assertEquals("07:00", clock(time, ZoneOffset.UTC, LocalDate.of(2026, 12, 24)))
        assertTrue(clock(time, ZoneOffset.UTC, LocalDate.of(2026, 12, 25)).startsWith("24 "))
    }
    @Test fun backupIdNeverComesFromFile() {
        val raw = """{"app":"Premium News","format":1,"settings":{},"sources":[],"news":[{"id":"../shared_prefs/premium_ui.xml","title":"A","link":"https://example.com/a","publishedAt":1}]}"""
        assertEquals(newsId("https://example.com/a"), Backup.parse(raw).news.single().id)
        assertEquals(newsId("https://example.com/a"), one("<title>A</title><link>https://example.com/a</link>").id)
        val dir = java.io.File("articles")
        assertNull(Articles.file(dir, "../shared_prefs/premium_ui.xml"))
        assertNull(Articles.file(dir, "pending"))
        assertEquals(newsId("x"), Articles.file(dir, newsId("x"))?.name)
        assertNotNull(Articles.file(dir, newsId("x") + "-medium"))
    }
    @Test fun restoreKeepsLocalSummary() {
        val old = NewsItem("1", "A", "", "https://example.com/a", "S", "Мир", publishedAt = 1, read = true, aiSummary = "Местное", summarySaved = true)
        val copy = old.copy(read = false, aiSummary = "", summarySaved = false, saved = true)
        assertEquals(old.copy(saved = true), mergeRestored(copy, old))
        assertEquals("Местное", mergeRestored(copy.copy(aiSummary = "Из копии"), old).aiSummary)
        assertEquals("Из копии", mergeRestored(copy.copy(aiSummary = "Из копии"), old.copy(summarySaved = false)).aiSummary)
        assertEquals("Местное", mergeRestored(copy, old.copy(summarySaved = false)).aiSummary)
        assertEquals(copy, mergeRestored(copy, null))
    }
    @Test fun widgetFiltersSourceBeforeDuplicates() {
        val a = NewsItem("1", "Один заголовок", "", "https://a.com/1", "A", "Мир", publishedAt = 2, sourceUrl = "https://a.com/rss")
        val b = a.copy(id = "2", link = "https://b.com/1", source = "B", publishedAt = 1, sourceUrl = "https://b.com/rss")
        for (list in listOf(listOf(a, b), listOf(b, a))) {
            assertEquals(listOf(b), list.forWidget("Все", b.sourceUrl, AppSettings()))
            assertEquals(1, list.forWidget("Все", "", AppSettings()).size)
        }
    }
    @Test fun launcherPhotosOnlyWhileItIsUsed() {
        val now = 1_798_095_600_000L
        assertFalse(launcherActive(0L, now))
        assertTrue(launcherActive(now - 86_400_000L, now))
        assertFalse(launcherActive(now - 4 * 86_400_000L, now))
    }
    @Test fun busyModelDoesNotPauseProxy() {
        val prefs = MemoryPrefs()
        val cfg = AppSettings(aiEndpoint = "https://test.workers.dev", token = "demo").also { it.save(prefs) }
        runCatching { ProxyState.track(prefs, cfg) { throw AiBusy() } }
        assertEquals(1, prefs.getInt("proxyResult", 0))
    }
    @Test fun urgentOnlyByWords() {
        val item = NewsItem("1", "Срочно: порт закрыт", "", "https://example.com", "S", "Мир", publishedAt = 1)
        assertTrue(item.urgent(AppSettings()))
        assertFalse(item.copy(title = "Порт открыт").urgent(AppSettings()))
        assertTrue(item.copy(title = "Порт открыт").urgent(AppSettings(keywords = "порт")))
    }
    @Test fun backupRoundTripWithoutSecrets() {
        val prefs = MemoryPrefs()
        val settings = AppSettings(dailyMb = 40, homeText = true, readerSize = 22, unsubscribed = setOf("Спорт"), aiEnabled = true,
            aiEndpoint = "https://secret-host.workers.dev", token = "secret-token", extraName = "X-Key", extraValue = "secret-value")
        settings.save(prefs)
        val news = NewsItem(newsId("https://example.com/1"), "Заголовок", "Текст", "https://example.com/1", "S", "Мир", publishedAt = 5, saved = true, aiSummary = "Суть")
        val raw = Backup.export(prefs, listOf(source.copy(enabled = false)), listOf(news))
        assertFalse(raw.contains("secret"))
        val data = Backup.parse(raw)
        assertEquals(listOf(source.copy(enabled = false)), data.sources)
        assertEquals(listOf(news), data.news)
        val target = MemoryPrefs()
        Backup.applySettings(target, data.settings)
        assertEquals(settings.copy(aiEnabled = false, aiEndpoint = "", token = "", extraName = "", extraValue = ""), AppSettings.load(target))
        assertTrue(runCatching { Backup.parse("{}") }.exceptionOrNull() is FeedFailure)
        assertTrue(runCatching { Backup.parse("текст") }.exceptionOrNull() is FeedFailure)
    }
}
