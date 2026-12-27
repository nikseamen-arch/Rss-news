package com.premiumnews.dashboard.data

import android.content.SharedPreferences
import com.premiumnews.dashboard.domain.FeedFailure
import com.premiumnews.dashboard.domain.newsId
import org.json.JSONArray
import org.json.JSONObject

/** Источники, избранное и настройки одним файлом. Адрес и токен прокси в копию не попадают. */
object Backup {
    const val MAX_BYTES = 20 * 1024 * 1024
    class Content(val sources: List<RssSource>, val news: List<NewsItem>, val settings: Map<String, Any>)

    private val flags = listOf("limitOn", "localOnly", "homeSearch", "homeCategories", "homeSummary", "home_text", "fullReader", "animations",
        "wifi_only", "notify_breaking", "notify_top", "notify_muted", "dedupe", "ai_long", "keep_images", "full_wifi", "offline",
        "widget_images", "widget_time", "newest_first")
    private val numbers = listOf("dailyMb", "readerSize", "face", "font", "widget_opacity", "refresh_minutes", "keep_news", "depth", "widget_count")
    private val words = listOf("keywords", "include_words", "exclude_words", "ai_language", "image_traffic", "time_filter", "theme")
    private val sets = listOf("custom_categories", "unsubscribed")

    fun export(prefs: SharedPreferences, sources: List<RssSource>, news: List<NewsItem>): String {
        val all = prefs.all
        val settings = JSONObject()
        (flags + numbers + words).forEach { key -> all[key]?.let { settings.put(key, it) } }
        sets.forEach { key -> (all[key] as? Set<*>)?.let { settings.put(key, JSONArray(it.map(Any?::toString))) } }
        return JSONObject().put("app", "Premium News").put("format", 1).put("settings", settings)
            .put("sources", JSONArray(sources.map {
                JSONObject().put("url", it.url).put("title", it.title).put("category", it.category).put("enabled", it.enabled)
                    .put("builtIn", it.builtIn).put("favorite", it.favorite).put("sortOrder", it.sortOrder)
            }))
            .put("news", JSONArray(news.map {
                JSONObject().put("id", it.id).put("title", it.title).put("description", it.description).put("link", it.link)
                    .put("source", it.source).put("sourceUrl", it.sourceUrl).put("category", it.category).put("imageUrl", it.imageUrl)
                    .put("publishedAt", it.publishedAt).put("saved", it.saved).put("read", it.read)
                    .put("aiSummary", it.aiSummary).put("summarySaved", it.summarySaved)
            })).toString()
    }

    fun parse(raw: String): Content = try {
        val root = JSONObject(raw)
        if (root.optString("app") != "Premium News" || root.optInt("format") != 1) throw FeedFailure("Это не копия Premium News")
        Content(
            sources = root.getJSONArray("sources").objects().filter { it.getString("url").startsWith("https://") }.map {
                RssSource(it.getString("url"), it.getString("title"), it.getString("category"), it.optBoolean("enabled", true),
                    it.optBoolean("builtIn"), it.optBoolean("favorite"), it.optInt("sortOrder"))
            },
            news = root.getJSONArray("news").objects().filter { it.getString("link").startsWith("https://") }.map {
                NewsItem(id = newsId(it.getString("link")), title = it.getString("title"), description = it.optString("description"), link = it.getString("link"),
                    source = it.optString("source"), category = it.optString("category"), imageUrl = it.optString("imageUrl"),
                    publishedAt = it.getLong("publishedAt"), saved = it.optBoolean("saved"), read = it.optBoolean("read"),
                    aiSummary = it.optString("aiSummary"), summarySaved = it.optBoolean("summarySaved"), sourceUrl = it.optString("sourceUrl"))
            },
            settings = root.getJSONObject("settings").let { from ->
                buildMap {
                    flags.filter { from.has(it) }.forEach { put(it, from.getBoolean(it)) }
                    numbers.filter { from.has(it) }.forEach { put(it, from.getInt(it)) }
                    words.filter { from.has(it) }.forEach { put(it, from.getString(it)) }
                    sets.filter { from.has(it) }.forEach { key ->
                        val list = from.getJSONArray(key)
                        put(key, (0 until list.length()).map(list::getString).toSet())
                    }
                }
            },
        )
    } catch (error: FeedFailure) { throw error
    } catch (_: org.json.JSONException) { throw FeedFailure("Файл копии повреждён") }

    fun applySettings(prefs: SharedPreferences, values: Map<String, Any>) {
        val edit = prefs.edit()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.map(Any?::toString).toSet())
            }
        }
        edit.apply()
    }

    private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
}
