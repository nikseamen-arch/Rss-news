package com.premiumnews.dashboard.domain

import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.ImageTraffic
import com.premiumnews.dashboard.data.RssSource
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import com.premiumnews.dashboard.network.SafeNetwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class FeedFailure(message: String) : Exception(message)

class RssParser(private val client: okhttp3.OkHttpClient = SafeNetwork.client) {
    suspend fun fetch(source: RssSource, mode: ImageTraffic = ImageTraffic.NORMAL, depth:Int = 0): List<NewsItem> = withContext(Dispatchers.IO) {
        val url = source.url.trim()
        if (!url.startsWith("https://")) throw FeedFailure("Неверный URL")
        try {
            client.newCall(SafeNetwork.request(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw FeedFailure("HTTP " + response.code)
                parse(source, SafeNetwork.boundedBytes(response, 4 * 1024 * 1024).inputStream(), mode, depth)
            }
        } catch (error: CancellationException) { throw error
        } catch (error: IllegalArgumentException) { throw FeedFailure("Неверный URL")
        } catch (error: FeedFailure) {
            throw error
        } catch (_: java.net.SocketTimeoutException) {
            throw FeedFailure("Тайм-аут подключения")
        } catch (_: org.xmlpull.v1.XmlPullParserException) {
            throw FeedFailure("Ошибка XML")
        } catch (_: java.io.IOException) {
            throw FeedFailure("Сервер недоступен")
        }
    }

    fun parse(source: RssSource, xml: String): List<NewsItem> = parse(source, xml.byteInputStream())

    fun parse(source: RssSource, input: InputStream, mode: ImageTraffic = ImageTraffic.NORMAL, depth:Int = 0): List<NewsItem> {
        val parser = KXmlParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        // KXmlParser 2.3 does not support the process-docdecl feature. Reject DOCTYPE explicitly.
        val bytes = input.readNBytes(4 * 1024 * 1024 + 1)
        if (bytes.size > 4 * 1024 * 1024) throw FeedFailure("RSS слишком большой")
        if (bytes.toString(Charsets.ISO_8859_1).replace("\u0000", "").contains("<!DOCTYPE", true)) throw FeedFailure("Небезопасный XML")
        parser.setInput(bytes.inputStream(), null)
        val result = mutableListOf<NewsItem>()
        var insideItem = false
        var itemDepth = -1
        var title = ""
        var link = ""
        var description = ""
        var date = ""
        var thumbnail = ""
        var image = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (tag == "item" || tag == "entry") {
                        insideItem = true
                        itemDepth = parser.depth
                        title = ""
                        link = ""
                        description = ""
                        date = ""
                        thumbnail = ""
                        image = ""
                    } else if (insideItem) {
                        when (tag) {
                            "link" -> {
                                val href = parser.getAttributeValue(null, "href")
                                val rel = parser.getAttributeValue(null, "rel").orEmpty()
                                if (parser.depth == itemDepth + 1 && (rel.isBlank() || rel == "alternate")) link = href ?: readText(parser)
                            }
                            "title" -> title = readText(parser)
                            "description", "summary", "encoded" -> {
                                val raw = readText(parser)
                                if (description.isBlank() || (depth > 0 && raw.stripHtml().length > description.stripHtml().length)) description = raw
                                image = image.ifBlank { raw.imageFromHtml(mode) }
                            }
                            "content" -> {
                                val url = parser.getAttributeValue(null, "url").orEmpty()
                                val type = parser.getAttributeValue(null, "type").orEmpty()
                                val medium = parser.getAttributeValue(null, "medium").orEmpty()
                                val raw = readText(parser)
                                if (url.startsWith("http") && (type.startsWith("image") || medium == "image" || looksLikeImage(url))) {
                                    image = image.ifBlank { url }
                                }
                                if (raw.isNotBlank()) {
                                    if (description.isBlank() || (depth > 0 && raw.stripHtml().length > description.stripHtml().length)) description = raw
                                    image = image.ifBlank { raw.imageFromHtml(mode) }
                                }
                            }
                            "pubdate", "published", "updated" -> date = readText(parser)
                            "enclosure", "thumbnail" -> {
                                val candidate = parser.getAttributeValue(null, "url").orEmpty()
                                val type = parser.getAttributeValue(null, "type").orEmpty()
                                if (tag == "thumbnail" && thumbnail.isBlank()) thumbnail = candidate
                                if (tag == "thumbnail" || type.startsWith("image/") || (type.isBlank() && looksLikeImage(candidate))) image = image.ifBlank { candidate }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (insideItem && parser.depth == itemDepth && (tag == "item" || tag == "entry")) {
                        insideItem = false
                        link = resolveHttps(source.url, link)
                        if (title.isBlank() || link.isBlank()) { event = parser.next(); continue }
                        result += NewsItem(
                            id = sha256(link),
                            title = title.stripHtml().trim(),
                            description = description.stripHtml().take(if(depth==0) 1800 else 100000),
                            link = link,
                            source = source.title,
                            sourceUrl = source.url,
                            category = source.category,
                            imageUrl = if (mode == ImageTraffic.SAVER) resolveHttps(link, thumbnail).ifBlank { resolveHttps(link, image) } else resolveHttps(link, image),
                            publishedAt = parseDate(date),
                        )
                        insideItem = false
                    }
                }
            }
            event = parser.next()
        }
        if (result.isEmpty()) throw FeedFailure("Нет новых публикаций")
        return result
    }

    private fun readText(parser: XmlPullParser): String {
        val depth = parser.depth
        val text = StringBuilder()
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT && !(event == XmlPullParser.END_TAG && parser.depth == depth)) {
            if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
                if (text.length < 100_000) text.append(parser.text)
            }
            event = parser.next()
        }
        return text.toString()
    }

    fun previewImage(page: String): String? {
        if (!page.startsWith("https://")) return null
        return try {
            client.newCall(SafeNetwork.request(page).header("Accept", "text/html").build()).execute().use { response ->
                if (!response.isSuccessful) return null
                val stream = response.body?.byteStream() ?: return null
                val html = stream.bufferedReader().use { reader ->
                    val buffer = CharArray(4096)
                    val out = StringBuilder()
                    while (out.length < 48_000) {
                        val n = reader.read(buffer, 0, minOf(buffer.size, 48_000 - out.length))
                        if (n < 0) break
                        out.append(buffer, 0, n)
                    }
                    out.toString()
                }
                ogImage(html)?.let { resolveHttps(page, it) }?.ifBlank { null }
            }
        } catch (_: Exception) { null }
    }

    private fun resolveHttps(base: String, raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching { URI(base).resolve(raw.trim()).toString() }.getOrDefault("").takeIf { it.startsWith("https://") }.orEmpty()
    }

    fun ogImage(html: String): String? {
        val meta = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
        val attr = Regex("""([\w:-]+)\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        return meta.findAll(html).mapNotNull { match ->
            val values = attr.findAll(match.value).associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2] }
            val key = (values["property"] ?: values["name"]).orEmpty().lowercase(Locale.ROOT)
            if (key in setOf("og:image", "og:image:url", "og:image:secure_url", "twitter:image"))
                values["content"]?.replace("&amp;", "&")?.trim()?.takeIf { it.isNotBlank() }
            else null
        }.firstOrNull()
    }

    private fun String.imageFromHtml(mode:ImageTraffic): String {
        if(mode==ImageTraffic.SAVER && contains("srcset",true)){
            val img=org.jsoup.Jsoup.parseBodyFragment(this).selectFirst("img[srcset]")
            val small=img?.attr("srcset")?.split(",")?.mapNotNull{ part->
                val pair=part.trim().split(Regex("""\s+"""))
                val w=pair.getOrNull(1)?.removeSuffix("w")?.toIntOrNull() ?: return@mapNotNull null
                if(w in 120..640 && pair[0].startsWith("https://")) w to pair[0] else null
            }?.minByOrNull{kotlin.math.abs(it.first-240)}
            if(small!=null)return small.second
        }
        val found = Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(this)?.groupValues?.get(1).orEmpty()
        return found.replace("\u0026amp;", "\u0026")
    }

    private fun looksLikeImage(url: String): Boolean {
        val path = url.substringBefore('?').lowercase(Locale.ROOT)
        return path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp") || path.endsWith(".gif")
    }

    private fun parseDate(raw: String): Long {
        if (raw.isBlank()) return 0L
        val patterns = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
                return format.parse(raw)?.time ?: continue
            } catch (_: Exception) { }
        }
        return 0L
    }

    private fun String.stripHtml(): String = replace(Regex("<[^>]*>"), " ")
        .replace("\u0026nbsp;", " ")
        .replace("\u0026amp;", "\u0026")
        .replace("\u0026quot;", "\"")
        .replace(Regex("\\s+"), " ")

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
