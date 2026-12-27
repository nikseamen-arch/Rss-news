package com.premiumnews.dashboard.network

import android.content.Context
import androidx.work.*
import com.premiumnews.dashboard.data.*
import com.premiumnews.dashboard.widget.WidgetUpdater

class PhotoWorker(context:Context, params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result {
        val c=applicationContext
        val cfg=AppSettings.load(c.getSharedPreferences("premium_ui",0))
        val ids=inputData.getStringArray("ids")?.toSet()
        if(!cfg.prepareImages || cfg.imageTraffic.key!=inputData.getString("mode") || (if(ids==null) !cfg.feedPhotos else !cfg.widgetPhotos && !inputData.getBoolean("launcher",false))) return Result.success()
        val news=NewsDatabase.get(c).newsDao().latestEnabled(500)
        val items=if(ids==null) news.forFeed("Все",cfg) else news.filter{it.id in ids}
        val cache=ThumbnailCache(c)
        val missing= kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){items.filter{it.imageUrl.startsWith("https://") && !cache.has(it.imageUrl)}}
        missing.chunked(6).forEach {
            if(isStopped || Budget.left()==0L)return Result.success()
            cache.prefetch(it,cfg.imageTraffic)
        }
        if(missing.any{cache.has(it.imageUrl)}) WidgetUpdater.updateAll(c)
        return Result.success()
    }
    companion object {
        fun enqueue(c:Context,mode:ImageTraffic,items:List<NewsItem>?=null,launcher:Boolean=false){
            if(!mode.allowsImages)return
            val data=Data.Builder().putString("mode",mode.key).putBoolean("launcher",launcher)
            if(items!=null)data.putStringArray("ids",items.take(40).map{it.id}.toTypedArray())
            val task=OneTimeWorkRequestBuilder<PhotoWorker>().setInputData(data.build()).build()
            WorkManager.getInstance(c).enqueueUniqueWork("photos-"+mode.key+"-"+(items?.hashCode()?:0),ExistingWorkPolicy.KEEP,task)
        }
    }
}
