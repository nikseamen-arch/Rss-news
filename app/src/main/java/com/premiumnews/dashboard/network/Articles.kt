package com.premiumnews.dashboard.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.*
import com.premiumnews.dashboard.data.*
import com.premiumnews.dashboard.worker.RefreshScheduler
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*
import org.jsoup.Jsoup
import java.io.File
import java.util.concurrent.TimeUnit

object Articles {
    private val lock = Mutex()
    private val memory by lazy { android.util.LruCache<String,String>(40) }
    private fun dir(c: Context) = File(c.filesDir,"articles")
    fun extract(html: String, title: String): String {
        val doc = Jsoup.parse(html)
        doc.select("script,style,nav,aside,footer,header,form,figure,noscript,.related,.comments,.share,.advertisement,.social,.recommendations").remove()
        val selectors = listOf("[itemprop=articleBody],.article-body,.article__body,.article__text,.post-content,.entry-content,.tm-article-body,.article-text,.article-content", "article", "main, [role=main]", "body")
        for (selector in selectors) {
            val text = doc.select(selector).map { node ->
                node.select("p,h2,h3,li").filter { it.parents().none { p -> p != node && p.tagName() in listOf("li","p") } }
                    .filter { it.select("a").text().length * 2 < it.text().length }
                    .map { it.text().trim() }.filter { it.isNotBlank() && it != title }
                    .distinct().joinToString("\n\n")
            }.maxByOrNull { it.length }.orEmpty()
            if (text.length >= 100) return text
        }
        return ""
    }
    fun display(text:String, mode:Int):String {
        if (mode != 1 || text.length <= 5000) return text
        val part = text.take(4999)
        return part.take(part.lastIndexOf(' ').takeIf { it > 4700 } ?: part.length).trimEnd() + "…"
    }
    fun settings(c:Context) = AppSettings.load(c.getSharedPreferences("premium_ui",0))
    private fun wifi(c:Context):Boolean {
        val m = c.getSystemService(ConnectivityManager::class.java) ?: return false
        return m.getNetworkCapabilities(m.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true
    }
    suspend fun clear(c:Context) = withContext(Dispatchers.IO) {
        lock.withLock { memory.evictAll(); dir(c).deleteRecursively(); Unit }
    }
    data class ResultText(val text:String, val status:String)
    suspend fun read(c:Context,item:NewsItem,manual:Boolean=false,background:Boolean=false):ResultText = withContext(Dispatchers.IO) {
        lock.withLock {
            val opt=settings(c)
            val mode=if(manual) 2 else opt.depth
            fun fallback(message:String)=ResultText(display(item.description,mode),message)
            if(mode==0) return@withLock fallback("Текст из RSS")
            val gateway=Cloud.gateway(opt.aiEndpoint)
            val key=item.id + if(mode==1 && opt.aiEndpoint.isNotBlank()) "-medium" else ""
            val file=File(dir(c),key)
            fun result(text:String)=ResultText(display(text,mode),if(mode==1 && text.length>=5000) "Расширенный текст · до 5000 знаков" else "Текст статьи")
            val cached=memory.get(key) ?: runCatching { if(opt.offline && file.isFile) file.readText() else null }.getOrNull()
            if(cached!=null) return@withLock result(cached)
            if(!manual && mode==1 && item.description.length>=5000) return@withLock fallback("Расширенный текст RSS")
            Budget.init(c)
            if(opt.localOnly || Budget.left()==0L) return@withLock fallback("Офлайн или лимит исчерпан")
            if(!RefreshScheduler.allowed(c) || (mode==2 && opt.fullWifi && !wifi(c))) return@withLock fallback("Загрузка ожидает Wi-Fi")
            if(gateway && !manual) return@withLock fallback("Gateway · доступен текст RSS")
            val prefs=c.getSharedPreferences("article_retry",0)
            if(background && System.currentTimeMillis()-prefs.getLong(item.id,0)<21600000L) return@withLock fallback("Текст из RSS")
            try {
                val text=if(!gateway && opt.aiEndpoint.isNotBlank()) {
                    val cfg=c.getSharedPreferences("premium_ui",0)
                    if(!ProxyState.allowed(cfg) || !ProxyState.same(opt,settings(c))) return@withLock fallback("Текст из RSS")
                    ProxyState.track(cfg,opt){Cloud.call(opt.aiEndpoint,opt.token,if(mode==1) "medium" else "full",item.link,header=opt.extraName,value=opt.extraValue)}
                } else {
                val req=SafeNetwork.request(item.link).header("Accept","text/html").build()
                val call=SafeNetwork.client.newCall(req)
                call.timeout().timeout(12,TimeUnit.SECONDS)
                call.execute().use { r ->
                    require(r.isSuccessful)
                    val charset=r.body?.contentType()?.charset() ?: Charsets.UTF_8
                    val bytes=SafeNetwork.boundedBytes(r, 3*1024*1024)
                    extract(String(bytes,charset),item.title)
                }
                }
                ensureActive()
                val best=if(text.length>item.description.length) text else item.description
                if(text.isBlank()) throw java.io.IOException()
                memory.put(key,best)
                if(opt.offline && settings(c).offline) {
                    dir(c).mkdirs()
                    val tmp=File(dir(c),"pending")
                    tmp.writeText(best)
                    tmp.renameTo(file)
                    dir(c).listFiles()?.sortedByDescending { it.lastModified() }?.drop(opt.keepNews)?.forEach { it.delete() }
                }
                result(best)
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                if(background) prefs.edit().putLong(item.id,System.currentTimeMillis()).apply()
                fallback("Доступен только текст RSS")
            }
        }
    }
    fun schedule(c:Context) {
        val wm=WorkManager.getInstance(c)
        val opt=settings(c)
        if(opt.depth==0 || opt.localOnly || Cloud.gateway(opt.aiEndpoint)){ wm.cancelUniqueWork("article-text"); return }
        val req=OneTimeWorkRequestBuilder<ArticleWorker>().setConstraints(Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniqueWork("article-text",ExistingWorkPolicy.KEEP,req)
    }
}
class ArticleWorker(c:Context, params:WorkerParameters): CoroutineWorker(c,params) {
    override suspend fun doWork():Result {
        val c=applicationContext
        val opt=Articles.settings(c)
        val items=NewsDatabase.get(c).newsDao().latestEnabled(if(opt.offline) opt.keepNews else 40).forFeed("Все",opt)
        val start=android.os.SystemClock.elapsedRealtime()
        for(item in items) {
            currentCoroutineContext().ensureActive()
            if(Cloud.gateway(Articles.settings(c).aiEndpoint) || Articles.settings(c).depth==0 || Budget.left()==0L) break
            if(android.os.SystemClock.elapsedRealtime()-start>420000) return Result.retry()
            if(Articles.read(c,item,background=true).status=="Загрузка ожидает Wi-Fi") return Result.retry()
        }
        return Result.success()
    }
}
