package com.premiumnews.dashboard.worker

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.*
import com.premiumnews.dashboard.data.AppSettings
import java.util.concurrent.TimeUnit

object RefreshScheduler {
    fun allowed(context: Context): Boolean {
        com.premiumnews.dashboard.network.Budget.init(context)
        if(com.premiumnews.dashboard.network.Budget.left()==0L) return false
        val settings = AppSettings.load(context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE))
        if (!settings.wifiOnly) return true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.activeNetwork?.let { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } == true
    }
    private fun constraints(): Constraints {
        return Constraints.Builder()
            // Wi-Fi проверяет allowed(): судовая сеть может быть помечена как лимитная.
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }
    fun now(context: Context) {
        val request = OneTimeWorkRequestBuilder<NewsRefreshWorker>().setConstraints(constraints()).build()
        val manager = WorkManager.getInstance(context)
        val existing = manager.getWorkInfosForUniqueWork("rss-now")
        // Идущее обновление не прерываем, а ожидающее повтора заменяем новым.
        existing.addListener({
            val running = runCatching { existing.get().any { it.state == WorkInfo.State.RUNNING } }.getOrDefault(false)
            manager.enqueueUniqueWork("rss-now", if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE, request)
        }, java.util.concurrent.Executor { it.run() })
    }
    fun periodic(context: Context) {
        val settings = AppSettings.load(context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE))
        val request = PeriodicWorkRequestBuilder<NewsRefreshWorker>(settings.refreshMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("rss-refresh", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
    /** forNotification: идущее задание не знает о новом уведомлении, поэтому новое встаёт в очередь. */
    fun ai(context: Context, forNotification: Boolean = false) {
        val policy = if (forNotification) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
        WorkManager.getInstance(context).enqueueUniqueWork("rss-ai", policy,
            OneTimeWorkRequestBuilder<AiSummaryWorker>().setConstraints(constraints()).build())
    }
}
