package com.premiumnews.dashboard.worker

import android.content.Context
import com.premiumnews.dashboard.network.AiBusy
import com.premiumnews.dashboard.network.ArticleRefused
import com.premiumnews.dashboard.network.Attempts
import com.premiumnews.dashboard.network.ProxyState
import com.premiumnews.dashboard.network.noConnection
import com.premiumnews.dashboard.data.forFeed
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.premiumnews.dashboard.BuildConfig
import com.premiumnews.dashboard.data.NewsDatabase
import kotlinx.coroutines.CancellationException
import com.premiumnews.dashboard.widget.WidgetUpdater

class AiSummaryWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!RefreshScheduler.allowed(applicationContext)) return Result.success()
        return try {
            val dao = NewsDatabase.get(applicationContext).newsDao()
            val prefs = applicationContext.getSharedPreferences("premium_ui", Context.MODE_PRIVATE)
            if (!prefs.getBoolean("ai_enabled", false)) return Result.success()
            val endpoint = prefs.getString("ai_endpoint", "").orEmpty().trim().ifBlank { BuildConfig.AI_PROXY_ENDPOINT }
            if (!endpoint.startsWith("https://")) return Result.failure()
            val opt=com.premiumnews.dashboard.data.AppSettings.load(prefs)
            val token=prefs.getString("token","").orEmpty()
            if(token.isBlank()) return Result.failure()
            if(!ProxyState.allowed(prefs)) return Result.success()
            val refused=Attempts(applicationContext,"ai_refused",86_400_000L)
            val busy=Attempts(applicationContext,"ai_busy",3_600_000L)
            var failures=0
            // Резюме нужны только новостям, которые видны в ленте.
            // Новость из уведомления идёт первой, пока уведомление не смахнули.
            val pending=prefs.getString(NewsNotification.PENDING,null)?.takeIf { NewsNotification.visible(applicationContext,it) }?.let { dao.find(it) }
            val queue=(listOfNotNull(pending)+dao.latestEnabled(200).forFeed("Все",opt.copy(newestFirst=true)))
                .distinctBy { it.id }.filter { it.aiSummary.isBlank() && !refused.recent(it.id) && !busy.recent(it.id) }.take(8)
            // Подключение или модель сменили во время работы.
            fun changed()=!ProxyState.same(opt,com.premiumnews.dashboard.data.AppSettings.load(prefs))
            for(item in queue) {
                try {
                    if(changed()) break
                    if(prefs.getString("ai_endpoint","")!=endpoint || !prefs.getBoolean("ai_enabled",false) || !RefreshScheduler.allowed(applicationContext)) break
                    val summary = ProxyState.track(prefs,opt){com.premiumnews.dashboard.network.Cloud.call(endpoint,token,"summary",item.link,prefs.getString("ai_language","ru").orEmpty(),prefs.getBoolean("ai_long",false),opt.extraName,opt.extraValue,opt.aiModel,item.title+"\n"+item.description)}
                    failures = 0
                    if (summary.isNotBlank()) {
                        dao.updateSummary(item.id, summary)
                        if (item.id == pending?.id && NewsNotification.visible(applicationContext, item.id))
                            NewsNotification.show(applicationContext, item.copy(aiSummary = summary), prefs)
                    }
                } catch (e: CancellationException) { throw e } catch (e: AiBusy) {
                    // Модель не ответила: эту новость повторим через час. Два сбоя подряд — остальные не трогаем.
                    busy.add(item.id)
                    if (++failures == 2) break
                } catch (e: ArticleRefused) {
                    refused.add(item.id)
                } catch (e: Exception) {
                    if (noConnection(e)) return Result.retry()
                    break
                }
            }
            // Остальные новости берёт новое задание с новыми настройками.
            if(changed()) RefreshScheduler.ai(applicationContext,forNotification=true)
            WidgetUpdater.updateAll(applicationContext)
            Result.success()
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
