package com.premiumnews.dashboard.domain

import com.premiumnews.dashboard.data.NewsItem
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.premiumnews.dashboard.network.SafeNetwork

interface AiSummarizer { suspend fun summarize(item: NewsItem): String }

/** Uses your own OpenAI-compatible proxy. Never place a provider secret in the APK. */
class ProxyAiSummarizer(
    private val endpoint: String,
    private val language: String,
    private val longForm: Boolean,
) : AiSummarizer {
    private val client = OkHttpClient.Builder().callTimeout(35, TimeUnit.SECONDS).build()
    override suspend fun summarize(item: NewsItem): String = withContext(Dispatchers.IO) {
        require(endpoint.startsWith("https://")) { "Set a secure HTTPS AI proxy endpoint" }
        val payload = JSONObject()
            .put("title", item.title)
            .put("text", item.description)
            .put("language", language)
            .put("length", if (longForm) "long" else "short")
            .toString()
        val request = Request.Builder().url(endpoint).post(payload.toRequestBody("application/json".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "AI proxy HTTP ${response.code}" }
            val body = SafeNetwork.boundedBytes(response, 128 * 1024).toString(Charsets.UTF_8)
            JSONObject(body).optString("summary")
        }
    }
}

class NoAiSummarizer : AiSummarizer {
    override suspend fun summarize(item: NewsItem): String = item.description.take(260).ifBlank { item.title }
}
