package com.premiumnews.dashboard.domain

import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.data.ImageTraffic
import com.premiumnews.dashboard.data.RssSource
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

/** Android XML; в JVM-тестах подменяется. */
internal object Xml { @Volatile var create: () -> XmlPullParser = { android.util.Xml.newPullParser() } }

class FeedFailure(message: String) : Exception(message)

class RssParser(private val client: okhttp3.OkHttpClient = SafeNetwork.client) {
    suspend fun fetch(source: RssSource, mode: ImageTraffic = ImageTraffic.NORMAL, depth:Int = 0): List<NewsItem> = withContext(Dispatchers.IO) {
        val url = source.url.trim()
        if (!url.startsWith("https://")) throw FeedFailure("Неверный URL")
        try {
            client.newCall(SafeNetwork.request(url).tag(com.premiumnews.dashboard.network.TrafficKind::class.java, com.premiumnews.dashboard.network.TrafficKind.RSS).build()).execute().use { response ->
                if (!response.isSuccessful) throw FeedFailure("HTTP " + response.code)
                parse(source, SafeNetwork.boundedBytes(response, 4 * 1024 * 1024).inputStream(), mode, depth)
            }
        } catch (error: CancellationException) { throw error
        } catch (error: IllegalArgumentException) { throw FeedFailure("Неверный URL")
        } catch (error: FeedFailure) {
            throw error
        } catch (_: java.io.InterruptedIOException) {
            throw FeedFailure("Тайм-аут подключения")
        } catch (_: org.xmlpull.v1.XmlPullParserException) {
            throw FeedFailure("Ошибка XML")
        } catch (_: java.io.IOException) {
            throw FeedFailure("Сервер недоступен")
        }
    }

    fun parse(source: RssSource, xml: String): List<NewsItem> = parse(source, xml.byteInputStream())

    fun parse(source: RssSource, input: InputStream, mode: ImageTraffic = ImageTraffic.NORMAL, depth:Int = 0): List<NewsItem> {
        val parser = Xml.create()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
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
                            "title" -> if (parser.depth == itemDepth + 1 && (title.isBlank() || parser.prefix.isNullOrEmpty())) title = readText(parser)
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
                            "pubdate", "published" -> if (parser.depth == itemDepth + 1) date = readText(parser)
                            "updated", "date" -> if (parser.depth == itemDepth + 1 && date.isBlank()) date = readText(parser)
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
                            id = newsId(link),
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
            client.newCall(SafeNetwork.request(page).header("Accept", "text/html").tag(com.premiumnews.dashboard.network.TrafficKind::class.java, com.premiumnews.dashboard.network.TrafficKind.PHOTO).build()).execute().use { response ->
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
        } catch (error: java.io.IOException) {
            // Обрыв связи не считается проверкой страницы.
            if (com.premiumnews.dashboard.network.noConnection(error)) throw error
            null
        } catch (_: Exception) { null }
    }

    private fun resolveHttps(base: String, raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching { URI(base).resolve(raw.trim()).toString() }.getOrDefault("")
            .let { if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it }.takeIf { it.startsWith("https://") }.orEmpty()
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

    internal fun parseDate(raw: String): Long {
        val value = raw.trim().replace(Regex("^[A-Za-z]{3,9}\\.?,?\\s+(?=\\d)"), "")
            .replace(Regex("^(\\d{1,2}\\s+[A-Za-z]{3,9})\\s+(\\d{2})\\s"), "$1 20$2 ")
            .replace(Regex("(:\\d{2})\\.\\d+"), "$1")
        if (value.isBlank()) return 0L
        val patterns = listOf(
            "dd MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm Z", "dd MMM yyyy HH:mm:ss", "dd MMM yyyy",
            "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ssZ", "yyyy-MM-dd'T'HH:mmXXX", "yyyy-MM-dd HH:mm:ssXXX",
            "yyyy-MM-dd HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
                return format.parse(value)?.time ?: continue
            } catch (_: Exception) { }
        }
        return 0L
    }

    private fun String.withoutTags() = replace(Regex("</?[a-zA-Z][^>]*>|<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ")

    private fun String.stripHtml(): String {
        val plain = withoutTags()
        val decoded = if ('&' in plain) org.jsoup.parser.Parser.unescapeEntities(plain, false).withoutTags() else plain
        return decoded.replace('\u00a0', ' ').replace(Regex("\\s+"), " ")
    }

}

/** Идентификатор новости. Он же имя файла со статьёй, поэтому всегда считается от ссылки. */
internal fun newsId(link: String): String = MessageDigest.getInstance("SHA-256")
    .digest(link.toByteArray())
    .joinToString("") { "%02x".format(it) }
