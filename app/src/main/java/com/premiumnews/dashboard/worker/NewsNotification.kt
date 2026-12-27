package com.premiumnews.dashboard.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.core.content.ContextCompat
import com.premiumnews.dashboard.MainActivity
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsItem
import com.premiumnews.dashboard.network.ThumbnailCache
import com.premiumnews.dashboard.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Текст раскрытого уведомления: резюме AI, а без него заголовок и описание из ленты. */
fun notificationText(title: String, summary: String, description: String): String {
    val ai = summary.trim()
    val feed = description.trim()
    // Резюме пересказывает заголовок, поэтому показывается одно, без подписи.
    if (ai.isNotEmpty()) return ai
    val body = when {
        feed.isNotEmpty() && feed != title.trim() -> if (feed.length > 600) feed.take(600).trimEnd() + "…" else feed
        else -> ""
    }
    return if (body.isEmpty()) title else "$title\n\n$body"
}

object NewsNotification {
    /** Новость, уведомление о которой ждёт резюме. */
    const val PENDING = "notify_summary_id"

    fun visible(context: Context, id: String): Boolean =
        context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == id.hashCode() }

    /** false: показать нельзя (нет разрешения или канал выключен). */
    suspend fun show(context: Context, item: NewsItem, prefs: SharedPreferences): Boolean {
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val settings = AppSettings.load(prefs)
        val muted = prefs.getBoolean("notify_muted", false)
        val manager = context.getSystemService(NotificationManager::class.java)
        val channelId = if (muted) "news_quiet_v2" else "news_sound_v2"
        val channel = NotificationChannel(channelId, if (muted) "Новости без звука" else "Новости", if (muted) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_DEFAULT)
        if (muted) { channel.setSound(null, null); channel.enableVibration(false) }
        manager.createNotificationChannel(channel)
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val bitmap = if (settings.widgetPhotos || settings.feedPhotos) withContext(Dispatchers.IO) { ThumbnailCache(context).read(item.imageUrl) } else null
        val open = Intent(context, MainActivity::class.java).putExtra(WidgetUpdater.EXTRA_ID, item.id)
        val summary = if (settings.aiEnabled) item.aiSummary.trim() else ""
        val builder = Notification.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(item.source)
            .setContentText(summary.ifEmpty { item.title })
            .setStyle(Notification.BigTextStyle().bigText(notificationText(item.title, summary, item.description)))
            // Дополнение резюме не должно звучать повторно.
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, item.id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (bitmap != null) builder.setLargeIcon(bitmap)
        manager.notify(item.id.hashCode(), builder.build())
        return true
    }
}
