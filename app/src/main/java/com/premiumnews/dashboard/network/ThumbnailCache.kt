package com.premiumnews.dashboard.network

import android.content.Context
import android.content.SharedPreferences
import com.premiumnews.dashboard.data.ImageTraffic
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.worker.RefreshScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.asStateFlow
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.premiumnews.dashboard.data.NewsItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.io.File
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/** Widget rendering reads local thumbnails only. Network work happens in WorkManager. */
class ThumbnailCache(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
    companion object {
        private val locks=Array(3){kotlinx.coroutines.sync.Mutex()}
        private val revisions = MutableStateFlow(0L)
        val updates = revisions.asStateFlow()
    }
    private val dir = File(context.cacheDir, "widget-thumbnails").apply { mkdirs() }
    // У фото свой кэш. В общий сетевой кэш их не кладём, чтобы не вытеснять RSS.
    private val client = SafeNetwork.client
    private fun file(url: String): File = File(dir, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")
    fun has(url:String)=file(url).isFile
    fun read(url: String, target: Int = 480): Bitmap? = if (url.isBlank()) null else runCatching {
        val path = file(url)
        if (!path.isFile) null else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path.absolutePath, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > target.coerceIn(80, 640)) sample *= 2
            BitmapFactory.decodeFile(path.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.also { path.setLastModified(System.currentTimeMillis()) }
        }
    }.getOrNull()
    suspend fun prefetch(items: List<NewsItem>, mode: ImageTraffic) = fetch(items.map{it.imageUrl},mode)
    suspend fun fetch(urls:List<String>,mode:ImageTraffic) = withContext(Dispatchers.IO) {
        mode.candidates(urls).forEach { url ->
            locks[if(mode==ImageTraffic.SAVER) 0 else (url.hashCode() and Int.MAX_VALUE)%locks.size].withLock {
            val current = AppSettings.load(prefs)
            if (current.imageTraffic != mode || !current.prepareImages || !RefreshScheduler.allowed(app)) return@withContext
            currentCoroutineContext().ensureActive()
            val path = file(url)
            if (path.isFile) return@forEach
            val rejected = File(dir, path.name + if (mode == ImageTraffic.SAVER) ".v2.skip" else ".n1.skip")
            val pause = if (mode == ImageTraffic.SAVER) 21_600_000L else 86_400_000L
            if (rejected.isFile && System.currentTimeMillis() - rejected.lastModified() in 0L..pause) return@forEach
            if(mode==ImageTraffic.SAVER && Budget.photoLeft()<10000L)return@withContext
            val call = client.newCall(mode.request(url) ?: return@withContext)
            val observer = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == "image_traffic" || key == "keep_images" || key == "widget_images" || key == "wifi_only") {
                    val updated = AppSettings.load(prefs)
                    if (updated.imageTraffic != mode || !updated.prepareImages || !RefreshScheduler.allowed(app)) call.cancel()
                }
            }
            prefs.registerOnSharedPreferenceChangeListener(observer)
            try {
                if (AppSettings.load(prefs).imageTraffic != mode) return@withContext
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        if(response.code in listOf(401,403,404,410,416)) rejected.writeText("skip")
                        return@use
                    }
                    val bytes = try { mode.readImage(response) } catch (e: java.io.IOException) {
                        if (!call.isCanceled()) {
                            call.cancel()
                            if(e.message in listOf("Ответ слишком большой","Неполное фото","Не изображение")) rejected.writeText("skip")
                        }
                        throw e
                    }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        rejected.writeText("skip")
                        return@use
                    }
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > mode.maxEdge) sample *= 2
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    if (bmp == null) { rejected.writeText("skip"); return@use }
                    val tmp = File(dir, path.name + ".tmp")
                    try {
                        val ok = tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, if (mode == ImageTraffic.SAVER) 65 else 86, it) }
                        if (ok && tmp.renameTo(path)) revisions.update { it + 1 }
                    } finally { bmp.recycle(); tmp.delete() }
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { }
            finally { prefs.unregisterOnSharedPreferenceChangeListener(observer) }
            }
        }
        trim()
    }
    fun clear() { dir.listFiles()?.forEach { it.delete() }; revisions.update { it + 1 } }
    private fun trim() {
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.sortedBy { it.lastModified() }.orEmpty()
        files.filter { it.name.endsWith(".skip") && System.currentTimeMillis() - it.lastModified() > 86_400_000L }.forEach { it.delete() }
        var total = files.sumOf { it.length() }
        files.forEach { if (total > 40L * 1024 * 1024) { val len = it.length(); if (it.delete()) total -= len } }
    }
}
