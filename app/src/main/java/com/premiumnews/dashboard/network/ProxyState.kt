package com.premiumnews.dashboard.network
import android.content.SharedPreferences
import com.premiumnews.dashboard.data.AppSettings

object ProxyState {
    fun state(result:Int,age:Long,active:Boolean):Int =
        if(!active || age<0 || age>7200000L) 0 else result
    fun retry(result:Int,age:Long)=result!=-1 || age<0 || age>=900000L
    fun age(p:SharedPreferences)=System.currentTimeMillis()-p.getLong("proxyTime",0)
    fun allowed(p:SharedPreferences)=retry(p.getInt("proxyResult",0),age(p))
    fun same(a:AppSettings,b:AppSettings)=a.aiEndpoint==b.aiEndpoint && a.token==b.token && a.extraName==b.extraName && a.extraValue==b.extraValue && a.aiModel==b.aiModel
    @Synchronized fun reset(p:SharedPreferences){
        p.edit().remove("cloudPaused").remove("proxyResult").remove("proxyTime").apply()
    }
    @Synchronized fun mark(p:SharedPreferences,a:AppSettings,ok:Boolean){
        if(a.aiEndpoint.isBlank() || !same(a,AppSettings.load(p))) return
        p.edit().putInt("proxyResult",if(ok)1 else -1).putLong("proxyTime",System.currentTimeMillis()).apply()
    }
    fun <T> track(p:SharedPreferences,a:AppSettings,block:()->T):T {
        return try {block().also{mark(p,a,true)}} catch(e:ArticleRefused){
            mark(p,a,true)
            throw e
        } catch(e:Exception){
            if(!noConnection(e) && Budget.left()>0) mark(p,a,false)
            throw e
        }
    }
}
