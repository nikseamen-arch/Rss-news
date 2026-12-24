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
    private fun constraints(context: Context): Constraints {
        val settings = AppSettings.load(context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE))
        return Constraints.Builder()
            .setRequiredNetworkType(if (settings.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
    }
    fun now(context: Context) {
        val request = OneTimeWorkRequestBuilder<NewsRefreshWorker>().setConstraints(constraints(context)).build()
        WorkManager.getInstance(context).enqueueUniqueWork("rss-now", ExistingWorkPolicy.KEEP, request)
    }
    fun periodic(context: Context) {
        val settings = AppSettings.load(context.getSharedPreferences("premium_ui", Context.MODE_PRIVATE))
        val request = PeriodicWorkRequestBuilder<NewsRefreshWorker>(settings.refreshMinutes.toLong(), TimeUnit.MINUTES)
            .setConstraints(constraints(context)).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("rss-refresh", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
    fun ai(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork("rss-ai", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AiSummaryWorker>().setConstraints(constraints(context)).build())
    }
}
