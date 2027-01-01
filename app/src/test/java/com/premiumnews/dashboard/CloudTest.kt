package com.premiumnews.dashboard
import com.premiumnews.dashboard.network.Cloud
import org.junit.Test
import org.junit.Assert.*
import org.json.JSONObject
import okio.Buffer

class CloudTest {
    val endpoint="https://gateway.ai.cloudflare.com/v1/account/news-proxy/compat"
    @Test fun paths() {
        val full=endpoint+"/chat/completions"
        for(url in listOf(endpoint,endpoint+"/",full,full+"/")) assertEquals(full,Cloud.target(url))
        assertTrue(runCatching{Cloud.target("http://example.org")}.isFailure)
        assertTrue(runCatching{Cloud.target(endpoint+"/wrong")}.isFailure)
    }
    @Test fun headers(){
        val req=Cloud.request(endpoint,"Bearer test","ping",header="cf-aig-authorization",value="abc")
        assertEquals("Bearer test",req.header("Authorization"))
        assertEquals("Bearer abc",req.header("cf-aig-authorization"))
        assertFalse(Cloud.validHeader("Host","test"))
        assertFalse(Cloud.validHeader("X-test","bad\nvalue"))
        assertFalse(Cloud.validHeader("X-test",""))
    }
    @Test fun schema(){
        val req=Cloud.request(endpoint,"test","summary",article="Тест")
        val buf=Buffer()
        req.body!!.writeTo(buf)
        val data=JSONObject(buf.readUtf8())
        assertEquals(Cloud.modelDefault,data.getString("model"))
        assertEquals("Тест",data.getJSONArray("messages").getJSONObject(1).getString("content"))
        assertFalse(data.has("kind"))
        assertEquals("OK",Cloud.parse("""{"choices":[{"message":{"content":"OK"}}]}""",true))
    }
    @Test fun worker(){
        val req=Cloud.request("https://test.workers.dev","test","ping",header="X-Client",value="test")
        val buf=Buffer()
        req.body!!.writeTo(buf)
        assertEquals("ping",JSONObject(buf.readUtf8()).getString("kind"))
        assertEquals("test",req.header("X-Client"))
        assertEquals("OK",Cloud.parse("""{"text":"OK"}""",false))
    }
    val rest="https://api.cloudflare.com/client/v4/accounts/"+"a".repeat(32)+"/ai/v1/chat/completions"
    @Test fun restRoute(){
        assertTrue(Cloud.gateway(rest))
        assertEquals(rest,Cloud.target(rest.removeSuffix("/chat/completions")))
        assertEquals(rest,Cloud.target(rest+"/"))
        assertTrue(runCatching{Cloud.target(rest+"/ping")}.isFailure)
        assertTrue(runCatching{Cloud.request(rest,"test","ping")}.isFailure)
        assertFalse(Cloud.validHeader(Cloud.idHeader,"invalid id"))
    }
    @Test fun restBody(){
        val r=Cloud.request(rest,"test","ping",header=Cloud.idHeader,value="news-proxy")
        assertEquals("news-proxy",r.header(Cloud.idHeader))
        val b=Buffer()
        r.body!!.writeTo(b)
        val j=JSONObject(b.readUtf8())
        assertTrue(j.getString("model").startsWith("@cf/"))
        assertTrue(j.has("messages"))
        assertFalse(j.has("kind"))
        assertEquals("OK",Cloud.parse("""{"result":{"choices":[{"message":{"content":"OK"}}]}}""",true))
    }
    private fun sent(url:String,model:String):JSONObject {
        val b=Buffer()
        Cloud.request(url,"test","summary",header=Cloud.idHeader,value="news-proxy",model=model,article="Тест").body!!.writeTo(b)
        return JSONObject(b.readUtf8())
    }
    @Test fun gemmaDoesNotThink(){
        val j=sent(rest,Cloud.gemma)
        assertEquals("@cf/google/gemma-4-26b-a4b-it",j.getString("model"))
        assertFalse(j.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"))
        assertEquals(Cloud.gemma,sent(endpoint,"@cf/google/gemma-4-26b-a4b-it").getString("model"))
        assertFalse(sent(endpoint,"google/gemma-4").has("chat_template_kwargs"))
        assertFalse(sent(rest,Cloud.modelDefault).has("chat_template_kwargs"))
        assertTrue(runCatching{Cloud.parse("""{"choices":[{"message":{"content":null}}]}""",true)}.isFailure)
    }
    @Test fun modelChoice(){
        assertEquals("Llama 3.3",Cloud.modelName("@cf/meta/llama-3.3-70b-instruct-fp8-fast"))
        assertEquals("Llama 3.3",Cloud.modelName(Cloud.modelDefault))
        assertEquals("gpt-oss-20b",Cloud.modelName("@cf/openai/gpt-oss-20b"))
        assertEquals(-1,Cloud.modelIndex("@cf/openai/gpt-oss-20b"))
        for(m in Cloud.models) for(u in listOf(rest,endpoint)) assertEquals(m.name,Cloud.modelName(Cloud.modelFor(u,m.id)))
        assertTrue(Cloud.modelReady(rest,Cloud.gemma,Cloud.idHeader))
        assertFalse(Cloud.modelReady(rest,Cloud.gemma,""))
        assertTrue(Cloud.modelReady(rest,"openai/gpt-4.1",""))
        assertFalse(Cloud.modelReady(rest,"",Cloud.idHeader))
        assertFalse(Cloud.modelReady(rest,"две модели",Cloud.idHeader))
        for(m in listOf("workers-ai/","workers-ai/@cf/"," ","openai/")) assertFalse(Cloud.modelReady(endpoint,m,""))
    }
    @Test fun restErrors(){
        val text=Cloud.details("""{"errors":[{"code":10000,"message":"invalid privateToken"}]}""","Bearer privateToken","")
        assertTrue(text.contains("10000"))
        assertFalse(text.contains("privateToken"))
        assertEquals("invalid model",Cloud.details("""{"error":{"message":"invalid model"}}""","test",""))
    }
}
