package com.premiumnews.dashboard
import com.premiumnews.dashboard.network.ProxyState

import android.content.SharedPreferences
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.RssSource
import com.premiumnews.dashboard.data.forFeed
import com.premiumnews.dashboard.data.premiumLead
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.Opml
import com.premiumnews.dashboard.domain.RssParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.premiumnews.dashboard.data.ImageTraffic
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.MediaType.Companion.toMediaType

class DashboardLogicTest {
    init { com.premiumnews.dashboard.domain.Xml.create = { org.kxml2.io.KXmlParser() } }
    @Test fun saverPhotoBudget(){
        assertEquals(10000000L,com.premiumnews.dashboard.network.saverLimit(100,true))
        assertEquals(2000000L,com.premiumnews.dashboard.network.saverLimit(20,true))
        assertEquals(10000000L,com.premiumnews.dashboard.network.saverLimit(500,true))
        assertEquals(10000000L,com.premiumnews.dashboard.network.saverLimit(100,false))
        assertEquals(ImageTraffic.SAVER,ImageTraffic.SAVER.request("https://example.org/a")!!.tag(ImageTraffic::class.java))
    }
    @Test fun saverSmallSrcset(){
        val src = RssSource("https://example.org/rss", "Photo")
        val xml="""<rss><channel><item><title>A</title><link>https://example.org/a</link><description><![CDATA[<img src="https://example.org/big.jpg" srcset="https://example.org/s.jpg 240w, https://example.org/big.jpg 900w">]]></description></item></channel></rss>"""
        assertEquals("https://example.org/s.jpg",parser.parse(src,xml.byteInputStream(),ImageTraffic.SAVER).single().imageUrl)
    }
    @Test fun savingAllowsVisibleItemsPastInitialBatch(){
        val urls=(1..50).map{"https://example.org/$it.jpg"}
        assertEquals(urls.take(6),ImageTraffic.SAVER.candidates(urls))
        assertEquals(urls.drop(6).take(6),ImageTraffic.SAVER.candidates(urls.drop(6)))
        assertTrue(ImageTraffic.SAVER.request(urls.last())!=null)
        assertTrue(AppSettings(keepImages=true,widgetImages=false).prepareImages)
        assertFalse(AppSettings(keepImages=false,widgetImages=false).prepareImages)
    }
    @org.junit.Test fun homeSettingsAreIndependent(){
        val prefs=MemoryPrefs()
        val defaults=AppSettings.load(prefs)
        assertTrue(defaults.homeSearch && defaults.homeCategories && defaults.homeSummary)
        for(mask in 0..7){
            val next=defaults.copy(homeSearch=mask and 1!=0,homeCategories=mask and 2!=0,
                homeSummary=mask and 4!=0,aiEnabled=true,aiEndpoint="https://test.workers.dev",token="demo")
            next.save(prefs)
            assertEquals(next,AppSettings.load(prefs))
        }
    }
    @org.junit.Test fun proxyClearAndLateReply(){
        val prefs=MemoryPrefs()
        val cfg=AppSettings.load(prefs).copy(aiEnabled=true,aiEndpoint="https://test.workers.dev",token="demo",extraName="X-Test",extraValue="abc")
        cfg.save(prefs)
        ProxyState.mark(prefs,cfg,false)
        assertFalse(ProxyState.allowed(prefs))
        ProxyState.mark(prefs,cfg,true)
        assertTrue(ProxyState.allowed(prefs))
        cfg.copy(aiEndpoint="",token="",aiEnabled=false,extraName="",extraValue="").save(prefs)
        ProxyState.reset(prefs)
        ProxyState.mark(prefs,cfg,true)
        for(k in listOf("ai_endpoint","token","extraName","extraValue","proxyResult","proxyTime")) assertFalse(prefs.contains(k))
        assertFalse(AppSettings.load(prefs).aiEnabled)
        assertEquals(100,AppSettings.load(prefs).dailyMb)
    }
    @org.junit.Test fun proxyExpiry(){
        assertFalse(ProxyState.retry(-1,899999L))
        assertTrue(ProxyState.retry(-1,900000L))
        assertEquals(0,ProxyState.state(1,1L,false))
        assertEquals(0,ProxyState.state(1,7200001L,true))
        assertEquals(-1,ProxyState.state(-1,1L,true))
        assertEquals(1,ProxyState.state(1,1L,true))
    }
    @Test fun readerModeRoundTrip(){
        val prefs=MemoryPrefs()
        val old=AppSettings.load(prefs)
        assertTrue(old.fullReader)
        val full=old.copy(fullReader=true,readerSize=22,face=1)
        full.save(prefs)
        assertEquals(full,AppSettings.load(prefs))
        full.copy(fullReader=false).save(prefs)
        assertFalse(AppSettings.load(prefs).fullReader)
    }
    @Test fun budgetCutoff(){
        assertEquals(100000000L,com.premiumnews.dashboard.network.remaining(100,true,0))
        assertEquals(0L,com.premiumnews.dashboard.network.remaining(100,true,100000000))
        assertEquals(0L,com.premiumnews.dashboard.network.remaining(15,true,50000000))
        assertEquals(Long.MAX_VALUE,com.premiumnews.dashboard.network.remaining(15,false,50000000))
    }
    @Test fun newPreferences(){
        val prefs=MemoryPrefs()
        assertTrue(AppSettings.load(prefs).limitOn)
        assertEquals(100,AppSettings.load(prefs).dailyMb)
        val a=AppSettings(dailyMb=25,limitOn=false,localOnly=true,readerSize=22,face=1,keywords="news",token="demo",aiEndpoint="https://example.org",depth=2,fullWifi=false,offline=false,notifyMuted=true,notifyTop=true,widgetCount=8,widgetOpacity=40)
        a.save(prefs)
        assertEquals(a,AppSettings.load(prefs))
    }
    private val parser = RssParser()

    @Test
    fun parsesLocalRssWithImageAndTitle() {
        val xml = "<rss><channel><item><title>Главная " + "\u0026amp; новость" + "</title><link>https://example.com/story</link><description>Текст ленты</description><pubDate>Wed, 02 Oct 2002 13:00:00 GMT</pubDate><enclosure url=\"https://example.com/photo.jpg\" type=\"image/jpeg\"/></item></channel></rss>"
        val items = parser.parse(RssSource("https://example.com/rss", "Example", "Мир"), xml)
        assertEquals(1, items.size)
        assertEquals("Главная & новость", items[0].title)
        assertEquals("Example", items[0].source)
        assertEquals("https://example.com/photo.jpg", items[0].imageUrl)
        assertTrue(items[0].description.contains("Текст ленты"))
    }

    @Test
    fun readsImageFromHtmlAndMediaContent() {
        val xml = """
            <rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item>
            <title>Без обложки в ленте</title>
            <link>https://example.com/story</link>
            <description><![CDATA[<img src="https://example.com/a.jpg?x=1&y=2"> текст]]></description>
            <media:content url="https://cdn.example.com/video.mp4" medium="video" type="video/mp4"/>
            </item></channel></rss>
        """.trimIndent()
        val first = parser.parse(RssSource("https://example.com/rss", "Example", "Мир"), xml)
        assertEquals("https://example.com/a.jpg?x=1&y=2", first[0].imageUrl)
        val media = """
            <rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item>
            <title>Медиа</title>
            <link>https://example.com/media</link>
            <description>Текст</description>
            <media:content url="https://cdn.example.com/pic.jpg" medium="image" type="image/jpeg"/>
            </item></channel></rss>
        """.trimIndent()
        val second = parser.parse(RssSource("https://example.com/rss", "Example", "Мир"), media)
        assertEquals("https://cdn.example.com/pic.jpg", second[0].imageUrl)
    }

    @Test
    fun readsOpenGraphImage() {
        val html = """<meta property="og:image" content="https://www.aljazeera.com/wp-content/uploads/pic.jpg?resize=1920%2C1080&quality=80">"""
        assertEquals(
            "https://www.aljazeera.com/wp-content/uploads/pic.jpg?resize=1920%2C1080&quality=80",
            parser.ogImage(html),
        )
    }

    @org.junit.Ignore("Live network integration test; run manually with network")
    @Test
    fun liveArticlePageHasPreview() {
        val image = parser.previewImage("https://www.aljazeera.com/video/newsfeed/2026/12/20/heavy-rain-triggers-powerful-mudslide-in-ecuador")
        assertTrue(image?.startsWith("https://") == true)
    }

    @Test
    fun rejectsBadUrlAndEmptyFeed() {
        val error = runCatching { runBlocking { parser.fetch(RssSource("http://insecure.example/rss", "X", "Мир")) } }.exceptionOrNull()
        assertTrue(error is FeedFailure)
        val empty = runCatching { parser.parse(RssSource("https://example.com/rss", "X", "Мир"), "<rss><channel></channel></rss>") }.exceptionOrNull()
        assertEquals("Нет новых публикаций", empty?.message)
    }

    @Test
    fun opmlRoundTripKeepsCustomFeed() {
        val source = RssSource("https://example.com/custom.xml", "Своя лента", "Экономика")
        val parsed = Opml.parse(Opml.export(listOf(source)))
        assertEquals(1, parsed.size)
        assertEquals(source.url, parsed[0].url)
        assertEquals(source.title, parsed[0].title)
        assertEquals("Экономика", parsed[0].category)
    }

    @Test
    fun opmlRejectsBrokenXmlAndHttpLinks() {
        val broken = runCatching { Opml.parse("not xml") }.exceptionOrNull()
        assertTrue(broken is FeedFailure)
        val httpOnly = runCatching {
            Opml.parse("""<opml><body><outline text="Bad" xmlUrl="http://example.com/a.xml"/></body></opml>""")
        }.exceptionOrNull()
        assertTrue(httpOnly is FeedFailure)
    }

    @Test
    fun settingsSurviveReloadAndFiltersUseRealWords() {
        val prefs = MemoryPrefs()
        val saved = AppSettings(
            font = 18,
            refreshMinutes = 15,
            wifiOnly = true,
            includeWords = "economy",
            excludeWords = "ad",
            dedupe = true,
            aiEnabled = false,
            keepNews = 50,
            widgetOpacity = 40,
            timeFilter = "day",
            customCategories = setOf("Космос"),
            unsubscribed = setOf("Спорт"),
        )
        saved.save(prefs)
        val loaded = AppSettings.load(prefs)
        assertEquals(18, loaded.font)
        assertEquals(15, loaded.refreshMinutes)
        assertTrue(loaded.wifiOnly)
        assertFalse(loaded.aiEnabled)
        assertEquals(50, loaded.keepNews)
        assertEquals(40, loaded.widgetOpacity)
        assertEquals(setOf("Космос"), loaded.customCategories)
        val now = System.currentTimeMillis()
        val news = listOf(
            item("1", "Economy grows", now),
            item("2", "Economy grows", now - 1000),
            item("3", "Ad economy", now),
            item("4", "Old economy", now - 3L * 24 * 60 * 60 * 1000),
        )
        val visible = news.forFeed("Все", loaded)
        assertEquals(listOf("1"), visible.map { it.id })
    }

    @Test
    fun premiumStoryFollowsEnabledCategory() {
        val now = System.currentTimeMillis()
        val news = listOf(
            item("east", "Mudslide", now, "Ближний Восток"),
            item("world", "Summit", now - 60_000, "Мир"),
            item("tech", "Chip", now - 30_000, "техно"),
        )
        val allOn = AppSettings()
        assertEquals("world", news.premiumLead(allOn)?.id)
        val onlyTech = AppSettings(unsubscribed = setOf("Мир", "Ближний Восток", "Политика", "Экономика", "Технологии", "Военные события", "Наука", "Спорт", "Космос", "Бизнес"), customCategories = setOf("техно"))
        assertEquals("tech", news.premiumLead(onlyTech)?.id)
        assertEquals("east", news.premiumLead(allOn, "Ближний Восток")?.id)
    }

    @org.junit.Ignore("Live network integration test; run manually with network")
    @Test
    fun liveBbcFeedReturnsRealHeadlines() = runBlocking {
        val items = parser.fetch(RssSource("https://feeds.bbci.co.uk/news/world/rss.xml", "BBC World", "Мир"))
        assertTrue(items.size > 3)
        assertTrue(items.all { it.title.isNotBlank() && it.link.startsWith("https://") })
        assertTrue(items.all { it.source == "BBC World" && it.category == "Мир" })
    }

    @Test
    fun atomAlternateLinkAndRelativeImage() {
        val xml = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>Новость</title><link rel="alternate" href="/article"/><link rel="self" href="/entry"/><summary>Описание</summary><updated>2026-12-20T12:00:00Z</updated><link rel="enclosure" href="/audio.mp3" type="audio/mpeg"/></entry></feed>"""
        val result = parser.parse(RssSource("https://example.com/feed", "Test"), xml).single()
        assertEquals("https://example.com/article", result.link)
        assertEquals("", result.imageUrl)
    }

    @Test
    fun audioEnclosureIgnoredAndRelativeThumbnailResolved() {
        val xml = """<rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item><title>Test</title><link>https://example.com/article</link><enclosure url="https://example.com/a.mp3" type="audio/mpeg"/><media:thumbnail url="/img.jpg"/></item></channel></rss>"""
        val result = parser.parse(RssSource("https://example.com/feed","Test"), xml).single()
        assertEquals("https://example.com/img.jpg", result.imageUrl)
    }

    @Test
    fun disabledCategoryExcludedFromExplicitFilter() {
        val item = item("a", "News", System.currentTimeMillis(), "Мир")
        assertTrue(listOf(item).forFeed("Мир", AppSettings(unsubscribed = setOf("Мир"))).isEmpty())
    }

    @Test
    fun doctypeRejectedAndOgAttributeOrderFlexible() {
        val xml = """<!DOCTYPE rss [<!ENTITY secret "unsafe">]><rss><channel><item><title>&secret;</title><link>https://example.com/a</link></item></channel></rss>"""
        val err = runCatching { parser.parse(RssSource("https://example.com/feed", "Test"), xml) }.exceptionOrNull()
        assertTrue(err is FeedFailure)
        assertEquals("/preview.jpg", parser.ogImage("""<meta name="og:image" data-test="abc" content="/preview.jpg">"""))
    }

    @Test fun imagePolicySurvivesRestartAndPreservesOldToggles() {
        val prefs = MemoryPrefs()
        assertEquals(ImageTraffic.NORMAL, AppSettings.load(prefs).imageTraffic)
        val original = AppSettings(keepImages = true, widgetImages = false)
        original.copy(imageTraffic = ImageTraffic.OFF).save(prefs)
        val off = AppSettings.load(prefs)
        assertEquals(ImageTraffic.OFF, off.imageTraffic)
        assertFalse(off.feedPhotos || off.widgetPhotos || off.prepareImages || off.lookUpCovers)
        val saver = off.copy(imageTraffic = ImageTraffic.SAVER)
        assertTrue(saver.prepareImages && saver.feedPhotos)
        assertFalse(saver.widgetPhotos || saver.lookUpCovers)
        assertEquals(original, saver.copy(imageTraffic = ImageTraffic.NORMAL))
    }

    @Test fun textOnlyNeverCreatesPhotoRequests() {
        val urls = (1..30).map { "https://example.org/$it.jpg" }
        assertTrue(ImageTraffic.OFF.candidates(urls).isEmpty())
        assertEquals(null, ImageTraffic.OFF.request(urls.first()))
        assertFalse(AppSettings(imageTraffic = ImageTraffic.OFF).lookUpCovers)
        assertFalse(AppSettings(keepImages = false, widgetImages = false).lookUpCovers)
    }

    @Test fun economyLimitsCountAndRange() {
        val urls = (1..30).map { "https://example.org/$it.jpg" }
        val mode = ImageTraffic.SAVER
        assertEquals(urls.take(6), mode.candidates(listOf("http://untrusted", urls.first()) + urls))
        assertEquals(urls, ImageTraffic.NORMAL.candidates(urls))
        val request = mode.request(urls.first())!!
        assertEquals("on", request.header("Save-Data"))
        assertEquals("bytes=0-196607", request.header("Range"))
        assertEquals(null, ImageTraffic.NORMAL.request(urls.first())!!.header("Range"))
    }

    private fun photoResponse(size: Int, range: String? = null): Response {
        val builder = Response.Builder().request(ImageTraffic.SAVER.request("https://example.org/cover")!!)
            .protocol(Protocol.HTTP_1_1).code(if (range == null) 200 else 206).message("ok")
            .body(ByteArray(size).toResponseBody("image/jpeg".toMediaType()))
        if (range != null) builder.header("Content-Range", range)
        return builder.build()
    }

    @Test fun economyRejectsOversizedAndPartialFiles() {
        val mode = ImageTraffic.SAVER
        assertEquals(192 * 1024, mode.readImage(photoResponse(192 * 1024)).size)
        assertTrue(runCatching { mode.readImage(photoResponse(192 * 1024 + 1)) }.isFailure)
        assertTrue(runCatching { mode.readImage(photoResponse(50, "bytes 0-49/10000")) }.isFailure)
        assertTrue(runCatching { mode.readImage(photoResponse(50, "bytes 0-49/*")) }.isFailure)
        assertEquals(50, mode.readImage(photoResponse(50, "bytes 0-49/50")).size)
    }

    @Test fun economyPrefersThumbnailProvidedByFeed() {
        val xml = """<rss xmlns:media="http://search.yahoo.com/mrss/"><channel><item><title>Photo</title><link>https://example.org/a</link><enclosure type="image/jpeg" url="/large.jpg"/><media:thumbnail url="/small.jpg"/></item></channel></rss>"""
        val src = RssSource("https://example.org/rss", "Photo")
        assertEquals("https://example.org/large.jpg", parser.parse(src, xml).single().imageUrl)
        assertEquals("https://example.org/small.jpg", parser.parse(src, xml.byteInputStream(), ImageTraffic.SAVER).single().imageUrl)
    }

    private fun item(id: String, title: String, time: Long, category: String = "Экономика") = NewsItem(
        id = id, title = title, description = title, link = "https://example.com/$id",
        source = "Test", category = category, publishedAt = time,
    )
}

internal class MemoryPrefs : SharedPreferences {
    private val data = mutableMapOf<String, Any>()
    override fun getAll(): MutableMap<String, *> = HashMap(data)
    override fun getString(key: String?, defValue: String?) = data[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?) =
        (data[key] as? Set<*>)?.map { it.toString() }?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int) = data[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long) = data[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float) = data[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean) = data[key] as? Boolean ?: defValue
    override fun contains(key: String?) = data.containsKey(key)
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        override fun putString(key: String?, value: String?) = store(key, value)
        override fun putStringSet(key: String?, values: MutableSet<String>?) = store(key, values?.toSet())
        override fun putInt(key: String?, value: Int) = store(key, value)
        override fun putLong(key: String?, value: Long) = store(key, value)
        override fun putFloat(key: String?, value: Float) = store(key, value)
        override fun putBoolean(key: String?, value: Boolean) = store(key, value)
        override fun remove(key: String?) = store(key, null)
        override fun clear() = apply { data.clear() }
        override fun commit() = true.also { apply() }
        override fun apply() {
            pending.forEach { (key, value) -> if (value == null) data.remove(key) else data[key] = value }
        }
        private fun store(key: String?, value: Any?): SharedPreferences.Editor {
            pending[key!!] = value
            return this
        }
    }
}
