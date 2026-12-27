package com.premiumnews.dashboard

import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.feed.Digest
import com.premiumnews.dashboard.feed.FEED_LIMIT
import com.premiumnews.dashboard.feed.feedJson
import com.premiumnews.dashboard.network.Cloud
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedJsonTest {
    private fun item(i: Int) = NewsItem("id$i", "Заголовок $i", "x".repeat(900), "https://a/$i", "Источник", "Мир", publishedAt = i.toLong(), aiSummary = "Резюме")

    @Test fun limitsSizeAndKeepsFields() {
        val items = JSONObject(feedJson((1..50).map(::item))).getJSONArray("items")
        assertEquals(FEED_LIMIT, items.length())
        val first = items.getJSONObject(0)
        assertEquals("id1", first.getString("id"))
        assertEquals(false, first.getBoolean("read"))
        assertEquals("Резюме", first.getString("summary"))
        assertEquals(400, first.getString("description").length)
        assertEquals(false, first.has("digest"))
        assertEquals(false, JSONObject(feedJson(emptyList())).has("state"))
    }
    @Test fun digestGoesNextToSummary() {
        val json = JSONObject(feedJson((1..2).map(::item), JSONObject().put("ready", 1)) { if (it.id == "id1") Digest("Пересказ", "ai") else null })
        val items = json.getJSONArray("items")
        assertEquals("Пересказ", items.getJSONObject(0).getString("digest"))
        assertEquals("ai", items.getJSONObject(0).getString("digestType"))
        assertEquals("Резюме", items.getJSONObject(0).getString("summary"))
        assertEquals(false, items.getJSONObject(1).has("digest"))
        assertEquals(1, json.getJSONObject("state").getInt("ready"))
    }
    @Test fun workerAnswer() {
        assertEquals(Digest("Суть", "short"), Cloud.parseDigest("""{"text":" Суть ","type":"short"}"""))
        assertEquals("В Worker старый код", runCatching { Cloud.parseDigest("""{"text":"Суть"}""") }.exceptionOrNull()?.message)
        val body = okio.Buffer().also { Cloud.request("https://x.workers.dev", "t", "digest", "https://a/1", "ru").body!!.writeTo(it) }.readUtf8()
        assertEquals("digest", JSONObject(body).getString("kind"))
    }
}
