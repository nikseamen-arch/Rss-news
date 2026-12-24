const {Miniflare}=require("miniflare"),fs=require("fs"),assert=require("node:assert")
const token="a".repeat(32)
const mf=new Miniflare({modules:true,script:fs.readFileSync(process.argv[2],"utf8").replace("async fetch(req,env){",'async fetch(req,env){env.AI={run:async (m,d)=>({response:d.messages[1].content.includes("Пример")?"OK":"BAD"})};'),compatibilityDate:"2025-06-01",bindings:{TOKEN:token},outboundService:()=>new Response('<body><article><p>'+('Пример '.repeat(970))+'</p><aside><p>Реклама</p></aside><p>Финальный текст</p></article></body>',{headers:{"Content-Type":"text/html; charset=utf-8"}})})
async function send(kind,t=token,url="https://habr.com/news"){
 const r=await mf.dispatchFetch("https://worker.local/",{method:"POST",headers:{Authorization:"Bearer "+t},body:JSON.stringify({kind,url})})
 const v=(await r.json()).text; console.log(kind,r.status,v.length,v.slice(0,20));return [r.status,v]
}
;(async()=>{
 assert.equal((await send("ping","bad"))[0],401)
 assert.equal((await send("ping"))[0],200)
 assert.equal((await send("full",token,"https://other.invalid"))[0],403)
 assert.equal((await send("medium"))[1].length,5000)
 let text=(await send("full"))[1];assert(text.includes('Финальный')&&!text.includes('Реклама'))
 assert.equal((await send("summary"))[1],"OK")
})().finally(()=>mf.dispose())
