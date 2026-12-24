package com.premiumnews.dashboard.domain

import com.premiumnews.dashboard.data.RssSource
import org.xmlpull.v1.XmlPullParser

data class OpmlFeed(val title: String, val url: String, val category: String)

object Opml {
    fun export(sources: List<RssSource>): String {
        val body = sources.joinToString("\n") { source ->
            """    <outline text="${xml(source.title)}" title="${xml(source.title)}" type="rss" xmlUrl="${xml(source.url)}" category="${xml(source.category)}"/>"""
        }
        return """<?xml version="1.0" encoding="UTF-8"?>
<opml version="2.0">
  <head><title>Premium News</title></head>
  <body>
$body
  </body>
</opml>
"""
    }

    fun parse(raw: String): List<OpmlFeed> {
        if (!raw.contains("<opml", ignoreCase = true) && !raw.contains("<outline", ignoreCase = true)) {
            throw FeedFailure("Ошибка XML")
        }
        if (raw.length > 2 * 1024 * 1024 || raw.contains("<!DOCTYPE", true)) throw FeedFailure("Небезопасный OPML")
        val parser = Xml.create()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(raw.reader())
        } catch (_: Exception) {
            throw FeedFailure("Ошибка XML")
        }
        val result = mutableListOf<OpmlFeed>()
        try {
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name.equals("outline", true)) {
                    val url = parser.getAttributeValue(null, "xmlUrl").orEmpty().trim()
                    val title = parser.getAttributeValue(null, "title")
                        ?: parser.getAttributeValue(null, "text")
                        ?: url
                    val category = parser.getAttributeValue(null, "category").orEmpty().ifBlank { "Общее" }
                    if (url.startsWith("https://")) result += OpmlFeed(title, url, category)
                }
                event = parser.next()
            }
        } catch (error: FeedFailure) {
            throw error
        } catch (_: Exception) {
            throw FeedFailure("Ошибка XML")
        }
        if (result.isEmpty()) throw FeedFailure("В OPML нет корректных https-лент")
        return result
    }

    private fun xml(value: String): String {
        return value
            .replace("&", "\u0026amp;")
            .replace("\"", "\u0026quot;")
            .replace("<", "\u0026lt;")
    }
}
