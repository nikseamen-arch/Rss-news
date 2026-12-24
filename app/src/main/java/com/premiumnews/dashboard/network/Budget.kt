package com.premiumnews.dashboard.network

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import okhttp3.*
import okio.*
import java.io.IOException
import java.time.LocalDate

internal fun remaining(mb:Int, enabled:Boolean, used:Long):Long =
    if(enabled) (mb.coerceIn(1,10000)*1000000L-used).coerceAtLeast(0) else Long.MAX_VALUE

object Budget : Interceptor {
    @Volatile private var app:Context?=null
    fun init(c:Context){ app=c.applicationContext }
    private var last=0L
    private var uidBytes=0L
    private var http=0L
    private var date=""
    private var saved=0L
    private fun systemBytes():Long {
        val id=Process.myUid()
        return (TrafficStats.getUidRxBytes(id)+TrafficStats.getUidTxBytes(id)).coerceAtLeast(0)
    }
    @Synchronized fun usage(add:Long=0,flush:Boolean=false):Long {
        val c=app?:return 0
        val p=c.getSharedPreferences("meter",0)
        val day=LocalDate.now().toString()
        val now=systemBytes()
        if(date!=day) {
            date=day
            val same=p.getString("day","")==day
            saved=if(same)p.getLong("used",0) else 0
            http=saved
            uidBytes=saved
            last=if(same)p.getLong("uid",now) else now
        }
        uidBytes+=if(now>=last) now-last else now
        last=now
        http+=add
        val used=maxOf(uidBytes,http)
        if(flush || used-saved>=32768 || p.getString("day","")!=day) {
            saved=used
            p.edit().putString("day",day).putLong("uid",now).putLong("used",used).apply()
        }
        return used
    }
    fun left():Long {
        val p=app?.getSharedPreferences("premium_ui",0)?:return Long.MAX_VALUE
        if(p.getBoolean("localOnly",false)) return 0
        return remaining(p.getInt("dailyMb",100),p.getBoolean("limitOn",true),usage())
    }
    @Synchronized fun photoUsed(add:Long=0):Long {
        val p=app?.getSharedPreferences("meter",0)?:return 0L
        val day=LocalDate.now().toString()
        val used=if(p.getString("photoDay","")==day)p.getLong("photoUsed",0) else 0L
        if(add>0)p.edit().putString("photoDay",day).putLong("photoUsed",used+add).apply()
        return used+add
    }
    private val kinds=LongArray(TrafficKind.entries.size)
    private var kindDay=""
    @Synchronized fun byKind(kind:TrafficKind?=null,add:Long=0,flush:Boolean=false):Map<TrafficKind,Long> {
        val p=app?.getSharedPreferences("meter",0)?:return emptyMap()
        val day=LocalDate.now().toString()
        if(kindDay!=day){
            val same=p.getString("kindDay","")==day
            TrafficKind.entries.forEach{kinds[it.ordinal]=if(same)p.getLong("kind_"+it.name,0) else 0L}
            kindDay=day
        }
        if(kind!=null) kinds[kind.ordinal]+=add
        if(flush){
            val e=p.edit().putString("kindDay",day)
            TrafficKind.entries.forEach{e.putLong("kind_"+it.name,kinds[it.ordinal])}
            e.apply()
        }
        return TrafficKind.entries.associateWith{kinds[it.ordinal]}
    }
    fun photoLimit():Long {
        val p=app?.getSharedPreferences("premium_ui",0)
        return saverLimit(p?.getInt("dailyMb",100)?:100,p?.getBoolean("limitOn",true)?:true)
    }
    fun photoLeft()=(photoLimit()-photoUsed()).coerceAtLeast(0L)
    override fun intercept(chain:Interceptor.Chain):Response {
        val r=chain.request()
        val saver=r.tag(com.premiumnews.dashboard.data.ImageTraffic::class.java)==com.premiumnews.dashboard.data.ImageTraffic.SAVER
        val kind=r.tag(TrafficKind::class.java)
        val cost=(r.body?.contentLength()?:0).coerceAtLeast(0)+r.headers.byteCount()+r.url.toString().length+512
        synchronized(this) {
            if(left()<=cost) throw IOException("Лимит или офлайн")
            if(saver){
                if(photoLeft()<cost+8192)throw IOException("Лимит фото")
                photoUsed(cost)
            }
            usage(cost,true)
            byKind(kind,cost)
        }
        val response=chain.proceed(r)
        val body=response.body?:return response
        val src=object:ForwardingSource(body.source()){
            override fun read(sink:Buffer,byteCount:Long):Long {
                val n=minOf(byteCount,left(),if(saver) minOf(8192L,photoLeft()) else 8192L)
                if(n<=0) throw IOException("Лимит исчерпан")
                val actual=super.read(sink,n)
                if(actual>0) {usage(actual);byKind(kind,actual);if(saver)photoUsed(actual)}
                return actual
            }
            override fun close(){try{super.close()}finally{usage(flush=true);byKind(flush=true)}}
        }.buffer()
        return response.newBuilder().body(object:ResponseBody(){
            override fun contentType()=body.contentType()
            override fun contentLength()=body.contentLength()
            override fun source()=src
        }).build()
    }
}

internal fun saverLimit(mb:Int,enabled:Boolean):Long =
    if(enabled) minOf(10_000_000L,mb.coerceIn(1,10000)*100_000L) else 10_000_000L
