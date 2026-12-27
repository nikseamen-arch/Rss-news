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
    /** Только файлы на диске; во время загрузки не держится. */
    private val disk = Mutex()
    /** Одна и та же статья не загружается дважды, а разные друг друга не ждут. */
    private val perArticle = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    private val safeName = Regex("[0-9a-f]{64}(-medium)?")
    /** null: имя не похоже на идентификатор новости, с диском не работаем. */
    internal fun file(dir: File, key: String): File? = if (safeName.matches(key)) File(dir, key) else null
    private fun stored(c: Context, key: String): String? = memory.get(key) ?: runCatching { file(dir(c), key)?.takeIf { it.isFile }?.readText() }.getOrNull()
    private val memory by lazy { android.util.LruCache<String,String>(40) }
    private fun dir(c: Context) = File(c.filesDir,"articles")
    fun extract(html: String, title: String): String = extract(Jsoup.parse(html), title)
    /** Кодировка: заголовок ответа, затем meta страницы, иначе UTF-8. */
    fun extract(bytes: ByteArray, charset: String?, url: String, title: String): String =
        extract(Jsoup.parse(bytes.inputStream(), charset, url), title)
    private fun extract(doc: org.jsoup.nodes.Document, title: String): String {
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
    private suspend fun pinned(c:Context):Set<String> =
        NewsDatabase.get(c).newsDao().savedIds().flatMap { listOf(it, "$it-medium") }.toSet()
    suspend fun clear(c:Context, keepSaved:Boolean=false) = withContext(Dispatchers.IO) {
        disk.withLock {
            memory.evictAll()
            if(keepSaved) { val keep=pinned(c); dir(c).listFiles()?.filter { it.name !in keep }?.forEach { it.delete() } }
            else dir(c).deleteRecursively()
            Unit
        }
    }
    private fun download(item:NewsItem):String {
        val req=SafeNetwork.request(item.link).header("Accept","text/html").tag(TrafficKind::class.java,TrafficKind.ARTICLE).build()
        val call=SafeNetwork.client.newCall(req)
        call.timeout().timeout(90,TimeUnit.SECONDS)
        return call.execute().use { r ->
            require(r.isSuccessful) { "HTTP ${r.code}" }
            val bytes=SafeNetwork.boundedBytes(r, 3*1024*1024)
            extract(bytes,r.body?.contentType()?.charset()?.name(),item.link,item.title)
        }
    }
    data class ResultText(val text:String, val status:String, val noNetwork:Boolean=false)
    suspend fun read(c:Context,item:NewsItem,manual:Boolean=false,background:Boolean=false):ResultText = withContext(Dispatchers.IO) {
        // Уже скачанное показываем сразу, даже если в фоне идёт другая загрузка.
        local(c,item,manual) ?: perArticle.computeIfAbsent(item.id) { Mutex() }.withLock {
            // Пока ждали, эту статью могла загрузить другая задача.
            local(c,item,manual) ?: load(c,item,manual,background)
        }
    }
    private fun key(item:NewsItem,mode:Int,opt:AppSettings)=item.id + if(mode==1 && opt.aiEndpoint.isNotBlank()) "-medium" else ""
    private fun result(text:String,mode:Int)=ResultText(display(text,mode),if(mode==1 && text.length>=5000) "Расширенный текст · до 5000 знаков" else "Текст статьи")
    /** Текст без сети или null, если его надо загружать. */
    private fun local(c:Context,item:NewsItem,manual:Boolean):ResultText? {
        val opt=settings(c)
        val mode=if(manual) 2 else opt.depth
        val key=if(mode==0) item.id else key(item,mode,opt)
        val text=if(opt.offline) stored(c,key) else memory.get(key)
        if(mode==0) {
            // Уже загруженный вручную текст показываем сразу, без сети.
            return if(text!=null) ResultText(text,"Текст статьи") else ResultText(item.description,"Текст из RSS")
        }
        return text?.let { result(it,mode) }
    }
    private suspend fun load(c:Context,item:NewsItem,manual:Boolean,background:Boolean):ResultText {
        val opt=settings(c)
        val mode=if(manual) 2 else opt.depth
        fun fallback(message:String)=ResultText(display(item.description,mode),message)
        val gateway=Cloud.gateway(opt.aiEndpoint)
        val key=key(item,mode,opt)
        if(!manual && mode==1 && item.description.length>=5000) return fallback("Расширенный текст RSS")
        Budget.init(c)
        if(opt.localOnly || Budget.left()==0L) return fallback("Офлайн или лимит исчерпан")
        if(!RefreshScheduler.allowed(c) || (mode==2 && opt.fullWifi && !wifi(c))) return fallback("Загрузка ожидает Wi-Fi")
        if(gateway && !manual) return fallback("Gateway · доступен текст RSS")
        val attempts=Attempts(c,"article_retry",21600000L)
        if(background && attempts.recent(item.id)) return fallback("Текст из RSS")
        try {
            val text=if(!gateway && opt.aiEndpoint.isNotBlank()) {
                val cfg=c.getSharedPreferences("premium_ui",0)
                if(!ProxyState.same(opt,settings(c)) || (!ProxyState.allowed(cfg) && !manual)) return fallback("Текст из RSS")
                if(!ProxyState.allowed(cfg)) download(item) else try { ProxyState.track(cfg,opt){Cloud.call(opt.aiEndpoint,opt.token,if(mode==1) "medium" else "full",item.link,header=opt.extraName,value=opt.extraValue)} }
                catch(e:Exception) { if(manual && !noConnection(e)) download(item) else throw e }
            } else download(item)
            currentCoroutineContext().ensureActive()
            val best=if(text.length>item.description.length) text else item.description
            if(text.isBlank()) throw java.io.IOException()
            memory.put(key,best)
            save(c,key,best)
            return result(best,mode)
        } catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(background && e is java.io.InterruptedIOException) attempts.add(item.id)
            if(noConnection(e)) return ResultText(display(item.description,mode),"Нет связи · текст из RSS",true)
            if(background) attempts.add(item.id)
            return fallback("Доступен только текст RSS")
        }
    }
    /** Полный текст по кнопке в лаунчере: через его Worker, а если тот не смог — как обычная ручная загрузка. */
    suspend fun forLauncher(c:Context,item:NewsItem):ResultText = withContext(Dispatchers.IO) {
        perArticle.computeIfAbsent(item.id) { Mutex() }.withLock {
            stored(c,item.id)?.let { return@withLock ResultText(it,"Текст статьи") }
            val opt=settings(c)
            if(opt.launcherUrl.isBlank() || opt.launcherToken.isBlank() || !RefreshScheduler.allowed(c)) return@withLock null
            try {
                val text=Cloud.call(opt.launcherUrl,opt.launcherToken,"full",item.link)
                memory.put(item.id,text)
                save(c,item.id,text)
                ResultText(text,"Текст статьи")
            } catch(e:CancellationException){throw e} catch(e:Exception){
                if(noConnection(e)) ResultText(item.description,"Нет связи · текст из RSS",true) else null
            }
        } ?: read(c,item,manual=true)
    }
    private suspend fun save(c:Context,key:String,text:String) = disk.withLock {
        // Настройку читаем под замком: её могли выключить, пока шла загрузка.
        val opt=settings(c)
        val target=file(dir(c),key)
        if(opt.offline && target!=null) {
            dir(c).mkdirs()
            val tmp=File(dir(c),"pending")
            tmp.writeText(text)
            tmp.renameTo(target)
            val keep=pinned(c)
            dir(c).listFiles()?.filter { it.name !in keep }?.sortedByDescending { it.lastModified() }?.drop(opt.keepNews)?.forEach { it.delete() }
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
        var outages=0
        for(item in items) {
            currentCoroutineContext().ensureActive()
            if(Cloud.gateway(Articles.settings(c).aiEndpoint) || Articles.settings(c).depth==0 || Budget.left()==0L) break
            if(android.os.SystemClock.elapsedRealtime()-start>420000) return Result.retry()
            val result=Articles.read(c,item,background=true)
            if(result.status=="Загрузка ожидает Wi-Fi") return Result.retry()
            outages=if(result.noNetwork) outages+1 else 0
            if(outages==3) return Result.retry()
        }
        return Result.success()
    }
}
