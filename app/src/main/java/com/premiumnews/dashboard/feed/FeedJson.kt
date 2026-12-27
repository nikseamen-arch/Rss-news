package com.premiumnews.dashboard.feed

import com.premiumnews.dashboard.data.NewsItem
import org.json.JSONArray
import org.json.JSONObject

/** Сколько новостей получает лаунчер: страница показывает одну крупную и список. */
internal const val FEED_LIMIT = 30

internal fun feedJson(items: List<NewsItem>, state: JSONObject? = null, digest: (NewsItem) -> Digest? = { null }): String {
    val array = JSONArray()
    items.take(FEED_LIMIT).forEach {
        array.put(
            JSONObject()
                .put("id", it.id)
                .put("title", it.title)
                .put("source", it.source)
                .put("category", it.category)
                .put("published", it.publishedAt)
                .put("read", it.read)
                .put("summary", it.aiSummary.take(600))
                .put("description", it.description.take(400))
                .apply { digest(it)?.let { d -> put("digest", d.text).put("digestType", d.type) } }
        )
    }
    return JSONObject().put("items", array).apply { if (state != null) put("state", state) }.toString()
}
