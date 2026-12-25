package com.premiumnews.dashboard

import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.feed.FEED_LIMIT
import com.premiumnews.dashboard.feed.feedJson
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
    }
}
