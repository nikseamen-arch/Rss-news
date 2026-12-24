package com.premiumnews.dashboard.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsRepository
import com.premiumnews.dashboard.data.forFeed
import com.premiumnews.dashboard.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import com.premiumnews.dashboard.network.ThumbnailCache
import android.app.PendingIntent
import android.content.Intent
import com.premiumnews.dashboard.MainActivity
import kotlinx.coroutines.withContext

class NewsRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!RefreshScheduler.allowed(applicationContext)) {
            WidgetUpdater.updateAll(applicationContext)
            return Result.success()
        }
        val repository = NewsRepository(applicationContext)
        val prefs = applicationContext.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
        try {
            repository.refresh(prefs.getInt("keep_news", 200))
            com.premiumnews.dashboard.network.Articles.schedule(applicationContext)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            WidgetUpdater.updateAll(applicationContext)
            return Result.retry()
        }
        try {
            if (prefs.getBoolean("ai_enabled", false)) {
                RefreshScheduler.ai(applicationContext)
            }
            WidgetUpdater.updateAll(applicationContext)
            if (prefs.getBoolean("notify_top", false) || prefs.getBoolean("notify_breaking", false)) {
                notifyLatest(repository, prefs)
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return Result.success()
    }

    private suspend fun notifyLatest(repository: NewsRepository, prefs: android.content.SharedPreferences) {
        val settings = AppSettings.load(prefs)
        val keys=settings.keywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val candidates = repository.latest(200).forFeed("Все", settings.copy(newestFirst = true)).filter { n -> keys.isEmpty() || keys.any { n.title.contains(it,true) } }
        val breaking = candidates.firstOrNull { keys.isNotEmpty() || it.title.contains("срочно", true) || it.title.contains("breaking", true) }
        val item = (if (settings.notifyBreaking) breaking else null) ?: (if (settings.notifyTop) candidates.firstOrNull() else null) ?: return
        if (prefs.getString("last_notified_id", null) == item.id) return
        if (ContextCompat.checkSelfPermission(applicationContext, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val muted = prefs.getBoolean("notify_muted", false)
        val bitmap = if (settings.widgetPhotos || settings.feedPhotos) withContext(Dispatchers.IO) { ThumbnailCache(applicationContext).read(item.imageUrl) } else null
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        val channelId = if (muted) "news_quiet_v2" else "news_sound_v2"
        val channel = NotificationChannel(channelId, if (muted) "Новости без звука" else "Новости", if (muted) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
        if(muted) { channel.setSound(null,null); channel.enableVibration(false) }
        manager.createNotificationChannel(channel)
        val builder = Notification.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(item.source)
            .setContentText(item.title)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(applicationContext, item.id.hashCode(), Intent(applicationContext, MainActivity::class.java).putExtra(WidgetUpdater.EXTRA_ID, item.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
            builder.setStyle(
                Notification.BigPictureStyle()
                    .bigPicture(bitmap)
                    .setSummaryText(item.title)
                    .bigLargeIcon(null as Bitmap?),
            )
        }
        prefs.edit().putString("last_notified_id", item.id).apply()
        manager.notify(item.id.hashCode(), builder.build())
    }

}
