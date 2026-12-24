package com.premiumnews.dashboard.data

import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import com.premiumnews.dashboard.network.SafeNetwork

enum class ImageTraffic(val key: String, val label: String, val detail: String) {
    NORMAL("normal", "Обычный", "Все доступные фото ленты до 4 МБ каждое. Учитывается суточный лимит."),
    SAVER("saver", "Экономия", "Фото при просмотре и на текущей странице виджета. До 192 КБ на файл. Для фото действует отдельный дневной предел."),
    OFF("off", "Без картинок", "Только текст в ленте, виджетах и новых уведомлениях. RSS продолжает обновляться.");

    val allowsImages get() = this != OFF
    val fetchPages get() = this == NORMAL
    val maxBytes get() = when (this) { NORMAL -> 4 * 1024 * 1024; SAVER -> 192 * 1024; OFF -> 0 }
    val maxEdge get() = if (this == SAVER) 240 else 640

    fun candidates(urls: List<String>): List<String> {
        val limit = when (this) { NORMAL -> urls.size; SAVER -> 6; OFF -> 0 }
        return urls.asSequence().filter { it.startsWith("https://") }.distinct().take(limit).toList()
    }
    fun request(url: String): Request? {
        if (!allowsImages) return null
        val builder = SafeNetwork.request(url).tag(com.premiumnews.dashboard.network.TrafficKind::class.java, com.premiumnews.dashboard.network.TrafficKind.PHOTO)
        if (this == SAVER) {
            builder.tag(ImageTraffic::class.java,SAVER)
                .header("Range","bytes=0-"+(maxBytes-1))
                .header("Accept","image/avif,image/webp,image/*")
                .header("Save-Data", "on").header("Accept-Encoding", "identity")

        }
        return builder.build()
    }
    fun readImage(response: Response): ByteArray {
        if (!allowsImages || !response.isSuccessful) throw IOException("Загрузка недоступна")
        val mime = response.body?.contentType()?.type
        if (mime != null && mime != "image" && mime != "application") throw IOException("Не изображение")
        val expected = if (response.code == 206) {
            val match = Regex("bytes 0-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)
                .matchEntire(response.header("Content-Range").orEmpty()) ?: throw IOException("Неполное фото")
            val total = match.groupValues[2].toIntOrNull() ?: throw IOException("Неизвестный размер")
            if (total !in 1..maxBytes || match.groupValues[1].toIntOrNull() != total - 1)
                throw IOException("Неполное фото")
            total
        } else null
        val bytes = SafeNetwork.boundedBytes(response, maxBytes)
        if (expected != null && bytes.size != expected) throw IOException("Неполное фото")
        return bytes
    }
    companion object {
        fun from(key: String?) = entries.firstOrNull { it.key == key } ?: NORMAL
    }
}
