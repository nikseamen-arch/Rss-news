package com.premiumnews.dashboard.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Нет связи или сеть оборвалась: это не ошибка сайта и не повод ставить паузу. */
fun noConnection(e: Throwable): Boolean = e is java.net.UnknownHostException || e is java.net.SocketException ||
    e is java.io.InterruptedIOException || e is javax.net.ssl.SSLHandshakeException

/** Помнит недавние попытки, чтобы не тратить трафик на повторы. */
class Attempts(context: android.content.Context, name: String, private val ttl: Long) {
    private val prefs = context.getSharedPreferences(name, 0)
    fun recent(id: String): Boolean = System.currentTimeMillis() - prefs.getLong(id, 0L) in 0L until ttl
    fun add(id: String) {
        val now = System.currentTimeMillis()
        val edit = prefs.edit()
        prefs.all.forEach { (key, value) -> if (value !is Long || now - value !in 0L until ttl) edit.remove(key) }
        edit.putLong(id, now).apply()
    }
}

enum class TrafficKind(val label: String) { PHOTO("Фото"), RSS("RSS"), ARTICLE("Статьи"), AI("AI") }

object SafeNetwork {
    @Volatile private var cachedClient: OkHttpClient? = null
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addNetworkInterceptor(Budget).addInterceptor { chain -> if (Budget.left() == 0L) throw java.io.IOException("Офлайн или лимит") else chain.proceed(chain.request()) }
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }
    fun enableCache(cacheDir: File): OkHttpClient = cachedClient ?: synchronized(this) {
        cachedClient ?: client.newBuilder().cache(Cache(File(cacheDir, "http-news"), 20L * 1024 * 1024))
            .build().also { cachedClient = it }
    }
    fun request(url: String): Request.Builder {
        require(url.startsWith("https://", true)) { "Требуется HTTPS" }
        return Request.Builder().url(url).header("User-Agent", "PremiumNewsDashboard/1.7 (Android RSS reader)")
    }
    fun boundedBytes(response: Response, max: Int): ByteArray {
        val body = response.body ?: throw IOException("Пустой ответ")
        if (body.contentLength() > max) throw IOException("Ответ слишком большой")
        body.byteStream().use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer, 0, minOf(buffer.size, max - out.size() + 1))
                if (n < 0) break
                if (out.size() + n > max) throw IOException("Ответ слишком большой")
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }
    }
    suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}
