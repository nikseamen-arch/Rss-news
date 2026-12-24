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

object SafeNetwork {
    @Volatile private var cachedClient: OkHttpClient? = null
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addNetworkInterceptor(Budget).addInterceptor { chain -> if (Budget.left() == 0L) throw java.io.IOException("Офлайн или лимит") else chain.proceed(chain.request()) }
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }
    fun enableCache(cacheDir: File): OkHttpClient = cachedClient ?: synchronized(this) {
        cachedClient ?: client.newBuilder().cache(Cache(File(cacheDir, "http-news"), 20L * 1024 * 1024))
            .build().also { cachedClient = it }
    }
    fun request(url: String): Request.Builder {
        require(url.startsWith("https://", true)) { "Требуется HTTPS" }
        return Request.Builder().url(url).header("User-Agent", "PremiumNewsDashboard/1.2 (Android RSS reader)")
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
