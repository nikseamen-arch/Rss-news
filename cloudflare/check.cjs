const {Miniflare}=require("miniflare"),fs=require("fs"),assert=require("node:assert")
const token="a".repeat(32),code=fs.readFileSync(process.argv[2],"utf8")
const page=(p)=>new Response('<body><article><p>'+p+'</p><aside><p>Реклама</p></aside><p>Финальный текст</p></article></body>',{headers:{"Content-Type":"text/html; charset=utf-8"}})
const make=(ai,vars={})=>new Miniflare({modules:true,script:code.replace("async fetch(req,env){","async fetch(req,env){"+ai),compatibilityDate:"2025-06-01",bindings:{TOKEN:token,...vars},
 outboundService:r=>r.url.includes("/ria")?new Response('<body><header><div class="article__body"><div class="article__text">'+"Текст &laquo;РИА&raquo; &#8212; абзац. ".repeat(20)+"</div></div><p>Меню сайта</p></body>",{headers:{"Content-Type":"text/html; charset=utf-8"}}):r.url.includes("/short")?page("Об этом сообщила Росавиация. ".repeat(6)):r.url.includes("/empty")?page("Нет"):page("Пример предложения. ".repeat(400))})
async function send(mf,kind,url="https://habr.com/news",t=token){
 const r=await mf.dispatchFetch("https://worker.local/",{method:"POST",headers:{Authorization:"Bearer "+t},body:JSON.stringify({kind,url})})
 const v=await r.json(); console.log(kind,url,r.status,v.type||"",v.text.length);return {status:r.status,...v}
}
const long="Пересказ. ".repeat(20)
;(async()=>{
 const ok=make('env.AI={run:async(m,d)=>({choices:[{message:{content:d.messages[1].content.includes("Пример")?'+JSON.stringify(long)+':"BAD"}}]})};')
 const broken=make('env.AI={run:async()=>{throw Error("quota")}};'),strict=make("",{HOSTS:"habr.com"}),slow=make('env.AI={run:()=>new Promise(()=>{})};',{AI_MS:"300"}),old=make('env.AI={run:async(m,d)=>{if(d.chat_template_kwargs)throw Error("unknown");return {response:'+JSON.stringify(long)+'}}};')
 try{
  assert.equal((await send(ok,"ping",undefined,"bad")).status,401)
  assert((await send(ok,"ping")).text.includes("для лаунчера"))
  assert.equal((await send(ok,"medium")).text.length,5000)
  const full=(await send(ok,"full")).text;assert(full.includes("Финальный")&&!full.includes("Реклама"))
  assert.equal((await send(ok,"summary")).text,long)
  const d=await send(ok,"digest");assert.equal(d.type,"ai");assert.equal(d.text,long.trim())
  const s=await send(ok,"digest","https://news.example.com/short");assert.equal(s.type,"short");assert(s.text.includes("Росавиация"))
  const ria=await send(ok,"digest","https://news.example.com/ria");assert.equal(ria.type,"short");assert(ria.text.includes("«РИА» — абзац")&&!ria.text.includes("Меню"))
  const e=await send(broken,"digest");assert.equal(e.type,"excerpt");assert(e.text.length>300&&e.text.length<=900&&e.text.endsWith("."))
  assert.equal((await send(slow,"digest")).type,"excerpt");assert.equal((await send(old,"digest")).type,"ai")
  assert.equal((await send(ok,"digest","https://news.example.com/empty")).status,422)
  for(const bad of ["https://127.0.0.1/","http://habr.com/","https://localhost/","https://a.internal/","https://[::1]/"])assert.equal((await send(ok,"digest",bad)).status,422)
  assert.equal((await send(strict,"full","https://ria.ru/1")).status,422)
  assert.equal((await send(strict,"full")).status,200)
 }finally{await Promise.all([ok,broken,strict,slow,old].map(m=>m.dispose()))}
 console.log("ALL OK")
})().catch(e=>{console.error(e);process.exit(1)})
