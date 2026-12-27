package com.premiumnews.dashboard.feed

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.LAUNCHER_SEEN
import com.premiumnews.dashboard.data.NewsCategories
import com.premiumnews.dashboard.data.NewsDatabase
import com.premiumnews.dashboard.network.Articles
import com.premiumnews.dashboard.network.Budget
import com.premiumnews.dashboard.network.ThumbnailCache
import com.premiumnews.dashboard.worker.RefreshScheduler
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking

/**
 * Лента для своего лаунчера. Доступ только приложениям с той же подписью.
 * Сеть не используется: отдаются сохранённые новости и уже скачанные фото.
 */
class FeedProvider : ContentProvider() {
    override fun onCreate() = true

    private fun checkCaller() {
        val app = requireNotNull(context)
        val uid = Binder.getCallingUid()
        if (uid != Process.myUid() &&
            app.packageManager.checkSignatures(uid, Process.myUid()) != PackageManager.SIGNATURE_MATCH
        ) throw SecurityException("Лента доступна только приложениям с той же подписью")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        checkCaller()
        val app = requireNotNull(context)
        val identity = Binder.clearCallingIdentity()
        try {
            return when (method) {
                "feed" -> Bundle().apply {
                    val prefs = app.getSharedPreferences("premium_ui", 0)
                    val settings = AppSettings.load(prefs)
                    prefs.edit().putLong(LAUNCHER_SEEN, System.currentTimeMillis()).apply()
                    val items = runBlocking { LauncherDigest.page(app, settings) }
                    val queued = LauncherDigest.prepare(app, items, settings)
                    putString("json", feedJson(items, LauncherDigest.state(app, items, settings, queued)) { if (LauncherDigest.on(settings)) LauncherDigest.find(app, it.id) else null })
                }
                // Обновление только по кнопке и с учётом лимита трафика и «только Wi-Fi».
                "refresh" -> Bundle().apply {
                    val allowed = RefreshScheduler.allowed(app)
                    if (allowed) { LauncherDigest.reset(); RefreshScheduler.now(app) }
                    putBoolean("started", allowed)
                }
                // Одна новость целиком для окна в лаунчере. Текст берётся по настройке «Предзагрузка новостей», с теми же
                // ограничениями сети, что и при чтении в самой программе.
                "article" -> Bundle().apply {
                    val dao = NewsDatabase.get(app).newsDao()
                    runBlocking {
                        val item = arg?.let { dao.find(it) } ?: return@runBlocking
                        dao.markRead(item.id)
                        Budget.init(app)
                        // С Worker для лаунчера: один пересказ вместо резюме и строки RSS.
                        if (LauncherDigest.on(AppSettings.load(app.getSharedPreferences("premium_ui", 0)))) {
                            val digest = LauncherDigest.make(app, item) ?: Digest(item.description.ifBlank { item.title }, "rss")
                            putString("text", digest.text)
                            putString("status", digest.label)
                            putString("summary", "")
                            putString("digestType", digest.type)
                            return@runBlocking
                        }
                        val read = Articles.read(app, item)
                        putString("text", read.text.take(100_000))
                        putString("status", read.status)
                        putString("summary", item.aiSummary)
                    }
                }
                // Полный текст по кнопке «Читать статью».
                "text" -> Bundle().apply {
                    runBlocking {
                        val item = arg?.let { NewsDatabase.get(app).newsDao().find(it) } ?: return@runBlocking
                        Budget.init(app)
                        val read = Articles.forLauncher(app, item)
                        putString("text", read.text.take(100_000))
                        putString("status", read.status)
                        putBoolean("full", read.status == "Текст статьи")
                    }
                }
                // Подключение к AI для «Умных папок» лаунчера; только той же подписи (checkCaller).
                "ai" -> Bundle().apply {
                    val settings = AppSettings.load(app.getSharedPreferences("premium_ui", 0))
                    putString("endpoint", settings.aiEndpoint)
                    putString("token", settings.token)
                    putString("header", settings.extraName)
                    putString("value", settings.extraValue)
                    putString("model", settings.aiModel)
                }
                else -> Bundle()
            }
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    /** content://…feed/image?id=… : скачанное фото новости, иначе обложка категории из приложения. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        if (mode != "r" || uri.path != "/image") throw FileNotFoundException(uri.toString())
        val app = requireNotNull(context)
        val id = uri.getQueryParameter("id") ?: throw FileNotFoundException("id")
        val identity = Binder.clearCallingIdentity()
        try {
            val item = runBlocking { NewsDatabase.get(app).newsDao().find(id) } ?: throw FileNotFoundException(id)
            val dir = File(app.cacheDir, "feed-share").apply { mkdirs() }
            // «Без фото» в приложении действует и на лаунчер: только обложки категорий.
            val mode = AppSettings.load(app.getSharedPreferences("premium_ui", 0)).imageTraffic
            val photo = if (mode.allowsImages) ThumbnailCache(app).read(item.imageUrl, 640) else null
            val file = if (photo != null) {
                File.createTempFile("photo", ".jpg", dir).also { out ->
                    out.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    photo.recycle()
                }
            } else {
                val index = NewsCategories.indexOf(item.category).let { if (it < 0) 10 else it }
                File(dir, "cover-$index.webp").also { out ->
                    if (!out.isFile) {
                        val tmp = File.createTempFile("cover", ".tmp", dir)
                        app.assets.open("categories/$index.webp").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                        tmp.renameTo(out)
                    }
                }
            }
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            // Временный файл живёт, пока открыт дескриптор.
            if (photo != null) file.delete()
            return descriptor
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
