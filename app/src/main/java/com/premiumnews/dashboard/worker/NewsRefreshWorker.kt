package com.premiumnews.dashboard.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.premiumnews.dashboard.data.AppSettings
import com.premiumnews.dashboard.data.NewsRepository
import com.premiumnews.dashboard.data.forFeed
import com.premiumnews.dashboard.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException

class NewsRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!RefreshScheduler.allowed(applicationContext)) {
            WidgetUpdater.updateAll(applicationContext)
            return Result.success()
        }
        val repository = NewsRepository(applicationContext)
        val prefs = applicationContext.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
        com.premiumnews.dashboard.feed.LauncherDigest.refreshing = true
        try {
            repository.refresh(prefs.getInt("keep_news", 200))
            com.premiumnews.dashboard.network.Articles.schedule(applicationContext)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            WidgetUpdater.updateAll(applicationContext)
            return Result.retry()
        } finally { com.premiumnews.dashboard.feed.LauncherDigest.refreshing = false }
        try { com.premiumnews.dashboard.feed.LauncherDigest.afterRefresh(applicationContext) }
        catch (e: CancellationException) { throw e } catch (_: Exception) { }
        try {
            WidgetUpdater.updateAll(applicationContext)
            var notified = false
            if (prefs.getBoolean("notify_top", false) || prefs.getBoolean("notify_breaking", false)) {
                notified = notifyLatest(repository, prefs)
            }
            // Задание AI ставится после уведомления, чтобы дописать в него резюме.
            if (prefs.getBoolean("ai_enabled", false)) {
                RefreshScheduler.ai(applicationContext, notified)
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        return Result.success()
    }

    private suspend fun notifyLatest(repository: NewsRepository, prefs: android.content.SharedPreferences): Boolean {
        val settings = AppSettings.load(prefs)
        val keys=settings.keywords.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val candidates = repository.latest(200).forFeed("Все", settings.copy(newestFirst = true)).filter { n -> keys.isEmpty() || keys.any { n.title.contains(it,true) } }
        val breaking = candidates.firstOrNull { keys.isNotEmpty() || it.title.contains("срочно", true) || it.title.contains("breaking", true) }
        val item = (if (settings.notifyBreaking) breaking else null) ?: (if (settings.notifyTop) candidates.firstOrNull() else null) ?: return false
        if (prefs.getString("last_notified_id", null) == item.id) return false
        if (!NewsNotification.show(applicationContext, item, prefs)) return false
        prefs.edit().putString("last_notified_id", item.id).putString(NewsNotification.PENDING, item.id).apply()
        return true
    }

}
