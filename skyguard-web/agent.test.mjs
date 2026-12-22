import test from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {agentGateway,agentDigest,clientBot} from './agent-api.mjs'
const now=Date.now(),owner='a'.repeat(64),token='b'.repeat(64),second='c'.repeat(64)
const card={number:'ZZ123',from:'CDG',to:'IST',departure:now,arrival:now+7200000,updated:now-50000,gate:'B8',note:'private',pnr:'private',apiKey:'private',seat:'2B'}
const code=await agentDigest('synthetic')
async function fixture(extraEnv={}){
 const db=new DatabaseSync(':memory:')
 db.exec('PRAGMA foreign_keys = ON')
 const env={AGENT_HASH:await agentDigest(code),...extraEnv,AGENT_DB:{
   prepare(q){let args=[]
     return {bind(...a){args=a;return this},first(){return db.prepare(q).get(...args)},all(){return {results:db.prepare(q).all(...args)}},run(){return {meta:db.prepare(q).run(...args)}}}},
   batch(list){return list.map(x=>x.run())}}}
 const call=async (data,time=now)=>{
  const body=JSON.stringify(data)
  const res=await agentGateway(new Request('https://example.org/api/v1/agent',{method:'POST',headers:{'content-type':'application/json','content-length':String(Buffer.byteLength(body))},body}),env,time)
  return {status:res.status,...await res.json()}
 }
 return {call,env,db}
}
test('agent publishes once, multiple readers, protected updates and independent revocation',async()=>{
 const {call}=await fixture()
 const first={op:'create',owner,token,card,code}
 assert.equal((await call({...first,code:'invalid'})).status,403)
 assert.equal((await call(first)).revision,1)
 assert.equal((await call({op:'add',owner,token:second})).status,200)
 const publish={op:'publish',revision:1,card:{...card,updated:now,gate:'B12'},owner}
 assert.notEqual((await call({...publish,owner:token})).status,200)
 assert.equal((await call({...publish,card:{...card,from:'FRA'}})).status,409)
 assert.equal((await call(publish)).revision,2)
 assert.equal((await call(publish)).revision,2)
 assert.equal((await call({...publish,card:{...publish.card,gate:'B15'}})).status,409)
 for(let i=0;i<10;i++){
  const view=await call({op:'read',token:i%2?token:second})
  assert.equal(view.card.gate,'B12')
  assert.equal(JSON.stringify(view).includes('private'),false)
  assert.equal(view.owner,undefined)
 }
 assert.equal((await call({op:'read',token,revision:2})).same,true)
 await call({op:'revoke',owner,token})
 assert.equal((await call({op:'read',token})).status,410)
 assert.equal((await call({op:'read',token:second})).status,200)
 assert.equal((await call({op:'read',token:second},now+2*86400000)).status,410)
})
test('unconfigured storage fails closed',async()=>{
 assert.equal((await agentGateway(new Request('https://example.org'),{})).status,503)
})

test('read and subscribe on empty D1 return 410 instead of 503',async()=>{
 const {call}=await fixture()
 assert.equal((await call({op:'read',token})).status,410)
 assert.equal((await call({op:'subscribe',token})).status,410)
})

test('change history ignores first appearance, temporary nulls and duplicate retries',async()=>{
 const {call}=await fixture()
 const base={...card,gate:undefined}
 assert.equal((await call({op:'create',owner,token,card:base,code})).status,200)
 let view=await call({op:'read',token})
 assert.equal(view.card.history,undefined)
 const r2=await call({op:'publish',owner,revision:1,card:{...base,gate:'B8',updated:now-40000}})
 assert.equal(r2.revision,2)
 view=await call({op:'read',token})
 assert.equal(view.card.history.length,0)
 const p3={op:'publish',owner,revision:2,card:{...base,gate:'B12',updated:now-30000}}
 assert.equal((await call(p3)).revision,3)
 assert.equal((await call(p3)).revision,3)
 view=await call({op:'read',token})
 assert.equal(view.card.history.length,1)
 assert.deepEqual({from:view.card.history[0].from,to:view.card.history[0].to,field:view.card.history[0].field,i:view.card.history[0].i},{from:'B8',to:'B12',field:'gate',i:0})
 assert.equal((await call({op:'publish',owner,revision:3,card:{...base,gate:undefined,updated:now-20000}})).revision,4)
 view=await call({op:'read',token})
 assert.equal(view.card.history.length,1)
 assert.equal((await call({op:'publish',owner,revision:4,card:{...base,gate:'B15',updated:now-10000}})).revision,5)
 view=await call({op:'read',token})
 assert.equal(view.card.history.length,2)
 assert.equal(view.card.history[0].from,'B12')
 assert.equal(view.card.history[0].to,'B15')
})

test('multi-leg itinerary validates sequence, tracks per-leg history and expires after last leg',async()=>{
 const {call}=await fixture()
 const leg2={number:'ZZ456',from:'IST',to:'DXB',departure:now+10800000,arrival:now+18000000,updated:now-50000,gate:'C1'}
 const badOverlap={...card,legs:[{...leg2,departure:now+3600000}]}
 assert.equal((await call({op:'create',owner,token,card:badOverlap,code})).status,400)
 const tooMany={...card,legs:[leg2,leg2,leg2,leg2]}
 assert.equal((await call({op:'create',owner,token,card:tooMany,code})).status,400)
 const created=await call({op:'create',owner,token,card:{...card,legs:[leg2]},code})
 assert.equal(created.status,200)
 assert.equal(created.expires,leg2.arrival+86400000)
 assert.equal((await call({op:'add',owner,token:second})).status,200)
 const updated=await call({op:'publish',owner,revision:1,card:{...card,updated:now-10000,legs:[{...leg2,gate:'C7',updated:now-10000}]}})
 assert.equal(updated.revision,2)
 const view=await call({op:'read',token:second})
 assert.equal(view.card.legs[0].gate,'C7')
 assert.equal(view.card.history.length,1)
 assert.equal(view.card.history[0].i,1)
 assert.equal(view.card.history[0].from,'C1')
 assert.equal(view.card.history[0].to,'C7')
})

test('per-link message, contact and opens stay isolated per viewer',async()=>{
 const {call}=await fixture()
 await call({op:'create',owner,token,card,code})
 await call({op:'add',owner,token:second})
 assert.equal((await call({op:'edit',owner:second,token,message:'nope'})).status,410)
 const otherOwner='f'.repeat(64),otherToken='1'.repeat(64)
 await call({op:'create',owner:otherOwner,token:otherToken,card,code})
 assert.equal((await call({op:'edit',owner:otherOwner,token,message:'nope'})).status,403)
 assert.equal((await call({op:'edit',owner,token,contact:'http://evil.example'})).status,400)
 assert.equal((await call({op:'edit',owner,token,message:'x'.repeat(481)})).status,400)
 assert.equal((await call({op:'edit',owner,token,message:'Meet at gate B8',contact:'https://t.me/skyobs_help'})).status,200)
 const firstView=await call({op:'read',token,open:true})
 await call({op:'read',token,revision:firstView.revision,edited:firstView.edited,open:false})
 const secondView=await call({op:'read',token:second,open:true})
 assert.equal(firstView.message,'Meet at gate B8')
 assert.equal(firstView.contact,'https://t.me/skyobs_help')
 assert.equal(secondView.message,null)
 assert.equal(secondView.contact,null)
 const stats=await call({op:'inspect',owner,token})
 assert.equal(stats.opens,1)
 assert.equal(stats.message,'Meet at gate B8')
 assert.equal((await call({op:'edit',owner,token,message:'',contact:''})).status,200)
 assert.equal((await call({op:'read',token})).message,'')
})

test('publicFlight accepts Wikimedia Commons photo with license and drops untrusted hosts',async()=>{
 const {call}=await fixture()
 const commons={...card,registration:'F-HTYD',photo:'https://upload.wikimedia.org/wikipedia/commons/thumb/1/12/F-HTYD_(1).jpg/640px-F-HTYD_(1).jpg',photoPage:'https://commons.wikimedia.org/wiki/File:F-HTYD_(1).jpg',credit:'Charles',license:'CC BY 2.0'}
 await call({op:'create',owner,token,card:commons,code})
 const view=await call({op:'read',token})
 assert.equal(view.card.photo,commons.photo)
 assert.equal(view.card.photoPage,commons.photoPage)
 assert.equal(view.card.credit,'Charles')
 assert.equal(view.card.license,'CC BY 2.0')
 const untrustedOwner='d'.repeat(64),untrustedToken='e'.repeat(64)
 await call({op:'create',owner:untrustedOwner,token:untrustedToken,card:{...card,registration:'F-HTYD',photo:'https://evil.example/x.jpg',photoPage:'https://evil.example/p',credit:'Evil',license:'CC0'},code})
 const badView=await call({op:'read',token:untrustedToken})
 assert.equal(badView.card.photo,undefined)
 assert.equal(badView.card.license,undefined)
})

test('Telegram subscribe and webhook handle secret validation, binding, alerts and /stop',async()=>{
 const botEnv={BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'}
 const {call,env}=await fixture(botEnv)
 await call({op:'create',owner,token,card,code})
 const noBot=await fixture()
 await noBot.call({op:'create',owner,token,card,code})
 assert.equal((await noBot.call({op:'subscribe',token})).status,503)
 const sub=await call({op:'subscribe',token})
 assert.equal(sub.status,200)
 const ticket=sub.url.match(/\?start=([a-f0-9]{32})$/)?.[1]
 assert(ticket)
 const denied=await clientBot(new Request('https://example.org/api/v1/client-bot',{method:'POST',headers:{'X-Telegram-Bot-Api-Secret-Token':'wrong'},body:'{}'}),env)
 assert.equal(denied.status,403)
 const sent=[]
 const prevFetch=globalThis.fetch
 globalThis.fetch=async(url,opts)=>{assert.equal(opts.redirect,'manual');sent.push({url,body:JSON.parse(opts.body)});return new Response('{"ok":true}',{status:200})}
 try{
  const sendUpdate=async(chatId,text)=>clientBot(new Request('https://example.org/api/v1/client-bot',{method:'POST',headers:{'X-Telegram-Bot-Api-Secret-Token':'hook-secret','content-type':'application/json'},body:JSON.stringify({message:{chat:{id:chatId,type:'private'},from:{id:chatId},text}})}),env)
  assert.equal((await sendUpdate(777,'/start')).status,200)
  assert.equal(sent.length,1)
  assert.match(sent[0].body.text,/Включить уведомления Telegram/)
  assert.equal((await sendUpdate(777,'/start '+ticket)).status,200)
  assert.equal(sent.length,2)
  assert.match(sent[1].body.text,/включены/)
  assert.equal((await sendUpdate(888,'/start '+ticket)).status,200)
  assert.match(sent[2].body.text,/недействительна/)
  await call({op:'publish',owner,revision:1,card:{...card,gate:'B12',updated:now}})
  assert.equal(sent.length,4)
  assert.equal(sent[3].body.chat_id,'777')
  assert.match(sent[3].body.text,/Выход: B8 → B12/)
  await call({op:'publish',owner,revision:2,card:{...card,gate:'B12',status:'В полёте',depActual:now-3600000,arrEstimate:now+3600000,updated:now+1000}})
  assert.equal(sent.length,5)
  assert.match(sent[4].body.text,/вылетел в/)
  assert.match(sent[4].body.text,/в пути ~/)
  await call({op:'publish',owner,revision:3,card:{...card,gate:'B12',status:'Прибыл',depActual:now-7200000,arrActual:now-60000,baggage:'24',updated:now+2000}})
  assert.equal(sent.length,6)
  assert.match(sent[5].body.text,/прибыл в/)
  assert.match(sent[5].body.text,/багаж 24/)
  await sendUpdate(777,'/stop')
  await call({op:'publish',owner,revision:4,card:{...card,gate:'B15',updated:now+3000}})
  assert.equal(sent.length,7)
  const sub2=await call({op:'subscribe',token})
  const ticket2=sub2.url.match(/\?start=([a-f0-9]{32})$/)?.[1]
  await sendUpdate(777,'/start '+ticket2)
  assert.equal(sent.length,8)
  await call({op:'add',owner,token:second})
  await call({op:'revoke',owner,token:second})
  assert.equal(sent.length,8)
  const otherOwner='9'.repeat(64),otherToken='8'.repeat(64)
  await call({op:'create',owner:otherOwner,token:otherToken,card,code})
  await call({op:'revoke',owner:otherOwner,token})
  assert.equal(sent.length,8)
  await call({op:'revoke',owner,token})
  assert.equal(sent.length,9)
  assert.equal(sent[8].body.chat_id,'777')
  assert.match(sent[8].body.text,/отозвана/)
  await call({op:'revoke',owner,token})
  assert.equal(sent.length,9)
 }finally{globalThis.fetch=prevFetch}
})

test('client preview uses departure zone across midnight and shows local arrival without private fields',async()=>{
 const {forClient,showTracking}=await import('./agent.mjs')
 const catalog={airports:{CDG:['Paris','CDG','Europe/Paris'],IST:['Istanbul','IST','Europe/Istanbul']},airlines:{}}
 const flight=forClient({...card,departure:Date.UTC(2026,0,10,21,30),arrival:Date.UTC(2026,0,11,0,15)},catalog)
 assert(!JSON.stringify(flight).includes('private'))
 const nodes=[]
 function node(){return {append(el){nodes.push(el)}}}
 const prev=globalThis.document
 try{
  globalThis.document={createElement:node}
  showTracking(node(),flight,catalog,'Demo',true,{en:true,history:[{i:0,field:'gate',from:'B5',to:'B8',at:Date.UTC(2026,0,10,20,0)}]})
  const fields=nodes.map(el=>el.textContent)
  assert(fields.includes('22:30'))
  assert(fields.some(v=>v.startsWith('10 Jan')))
  assert(fields.some(v=>v.startsWith('01:15 · 11')))
  assert(fields.some(v=>v.includes('03:15 · 11')))
  assert(fields.includes('B8'))
  assert(fields.some(v=>v.includes('Gate change')&&v.includes('B5 → B8')))
  const ruNodes=[]
  const ruNode=()=>({append(el){ruNodes.push(el)},prepend(el){ruNodes.push(el)},style:{setProperty(){}}})
  globalThis.document={createElement:ruNode}
  showTracking(ruNode(),{...card,from:'VKO',to:'IST',number:'TK0414',airline:'Turkish Airlines',operatingCarrier:'FV'},{
   airports:{VKO:['Moscow','Vnukovo','Europe/Moscow'],IST:['Istanbul','Istanbul Airport','Europe/Istanbul']},
   airlines:{FV:'Rossiya'},
   ru:{VKO:['Москва','Внуково'],IST:['Стамбул','Стамбул Новый']},
   brands:{TK:['#C70A0C','#FFFFFF','turkishairlines']},
   marks:{turkishairlines:'M0 0h10v10H0z'}
  },'Demo',true)
  const ruFields=ruNodes.map(el=>el.textContent)
  assert(ruFields.includes('TK414 · Москва → Стамбул'))
  assert(ruFields.includes('Внуково'))
  assert(ruFields.includes('Стамбул Новый'))
  assert(ruFields.some(v=>v.endsWith(' · Turkish Airlines · Факт. перевозчик: Rossiya')))
  assert(ruFields.includes('Стойки регистрации'))
  assert(ruFields.includes('Выход на посадку'))
  assert(ruFields.includes('—'))
  const flyNodes=[]
  const flyNode=()=>({append(el){flyNodes.push(el)},prepend(el){flyNodes.push(el)},style:{setProperty(){}}})
  globalThis.document={createElement:flyNode}
  showTracking(flyNode(),{...card,from:'VKO',to:'IST',number:'TK414',status:'В полёте',depActual:Date.now()-3600000,departure:Date.now()-3600000,arrival:Date.now()+1800000,departureTerminal:'A',checkIn:'12-16',gate:'22',baggage:'24',originWeather:'☁ 3 °C Дымка 5 м/с',destinationWeather:'🌤 14 °C Преимущественно ясно 5 м/с'},{
   airports:{VKO:['Moscow','Vnukovo','Europe/Moscow'],IST:['Istanbul','Istanbul Airport','Europe/Istanbul']},
   airlines:{},
   ru:{VKO:['Москва','Внуково'],IST:['Стамбул','Стамбул Новый']}
  },'Demo',true)
  const flyFields=flyNodes.map(el=>el.textContent)
  assert(!flyFields.includes('Стойки регистрации'))
  assert(!flyFields.includes('Выход на посадку'))
  assert(!flyFields.includes('Терминал вылета'))
  assert(flyFields.includes('Багаж'))
  assert(flyFields.includes('24'))
  assert(flyFields.includes('До прилёта'))
  assert(flyFields.some(v=>v.includes('Дымка')))
  assert(flyFields.includes('🌤 +14°C'))
  const sameEstNodes=[]
  const sameNode=()=>({append(el){sameEstNodes.push(el)},prepend(el){sameEstNodes.push(el)},style:{setProperty(){}}})
  globalThis.document={createElement:sameNode}
  const dep0=Date.UTC(2026,0,10,11,0),arr0=Date.UTC(2026,0,10,15,0)
  showTracking(sameNode(),{number:'TK0414',from:'VKO',to:'IST',departure:dep0,arrival:arr0,depEstimate:dep0,arrEstimate:arr0},{
   airports:{VKO:['Moscow','Vnukovo','Europe/Moscow'],IST:['Istanbul','Istanbul Airport','Europe/Istanbul']},
   ru:{VKO:['Москва','Внуково'],IST:['Стамбул','Стамбул Новый']}
  },'Demo',true)
  const sameFields=sameEstNodes.map(el=>el.textContent)
  assert(!sameFields.some(v=>v?.includes('Прогноз')))
  assert(!sameFields.some(v=>v?.includes('По плану ')))
 }finally{if(prev===undefined)delete globalThis.document;else globalThis.document=prev}
})

test('airlineBrand resolves boarding-pass colors, contrast and skips ambiguous 4O',async()=>{
 const {airlineBrand}=await import('./agent.mjs')
 const catalog={brands:{W9:['#C6007E','#312782','wizzair'],U2:['#FF6600','#FFFFFF','easyjet'],LH:['#05164D','#FFAD00','lufthansa']}}
 const w9=airlineBrand('W95800','Wizz Air UK',catalog)
 assert.deepEqual(w9,{primary:'#C6007E',accent:'#312782',mark:'wizzair',foreground:'#ffffff',light:false})
 const u2=airlineBrand('U28501','easyJet',catalog)
 assert.equal(u2.light,true)
 assert.equal(u2.foreground,'#0c1b2c')
 assert.equal(airlineBrand('4O100','Interjet',catalog),null)
 assert.equal(airlineBrand('4O100','Air Montenegro',catalog)?.primary,'#25265E')
 const fs=await import('node:fs')
 const real=JSON.parse(fs.readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
 assert.deepEqual(real.ru.JFK,['Нью-Йорк','Джон Кеннеди'])
 assert.deepEqual(real.ru.LHR,['Лондон','Хитроу'])
 assert.deepEqual(real.ru.CDG,['Париж','Шарль-де-Голль'])
 assert.deepEqual(real.ru.IST,['Стамбул','Стамбул Новый'])
})

test('route canvas labels render non-zero width and text even when measureText returns 0',async()=>{
 const {draw}=await import('./routes.mjs')
 const rects=[],texts=[]
 const ctx={
  clearRect(){},setLineDash(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},arc(){},fill(){},
  fillRect(x,y,w,h){rects.push({x,y,w,h})},
  strokeRect(){},
  fillText(text,x,y,maxWidth){texts.push({text,x,y,maxWidth})},
  strokeText(){},measureText(){return {width:0}},save(){},restore(){},translate(){},rotate(){}
 }
 const canvas={width:660,height:206,getContext(){return ctx}}
 draw(canvas,['Podgorica','Podgorica Airport','Europe/Podgorica',42.36,19.25],['London','Gatwick','Europe/London',51.15,-0.19],[])
 assert.equal(texts.length,2)
 assert.equal(texts[0].text,'Вылет · Podgorica')
 assert.equal(texts[1].text,'Прилёт · London')
 assert(rects.every(r=>r.w>100))
 assert(texts.every(t=>t.maxWidth===undefined||t.maxWidth>0))
})

test('startViewer formats multi-leg connection gap in hours and minutes',async()=>{
 const {startViewer}=await import('./agent.mjs')
 const makeEl=(tag)=>({tag,textContent:'',className:'',children:[],style:{},open:false,
  append(...items){for(const it of items)this.children.push(typeof it==='string'?{textContent:it}:it)},
  replaceChildren(){this.children=[]},prepend(it){this.children.unshift(it)},
  getContext(){return {clearRect(){},setLineDash(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},arc(){},fill(){},fillRect(){},strokeRect(){},fillText(){},strokeText(){},measureText(){return {width:40}},save(){},restore(){},translate(){},rotate(){}}},
  querySelectorAll(){return []},querySelector(){return null}})
 const target=makeEl('div')
 const prevDoc=globalThis.document,prevWin=globalThis.window,prevLoc=globalThis.location,prevFetch=globalThis.fetch,prevInt=globalThis.setInterval,prevTimer=globalThis.setTimeout,prevClear=globalThis.clearTimeout,prevStore=globalThis.localStorage,prevOpt=globalThis.Option,prevImg=globalThis.Image
 const collect=el=>[el.textContent,...(el.children||[]).flatMap(collect)].join('\n')
 try{
  globalThis.Option=class{constructor(text,value){this.text=text;this.value=value}}
  globalThis.Image=class{}
  globalThis.location={hash:'#'+token,reload(){}}
  globalThis.localStorage={getItem(){return null},setItem(){}}
  globalThis.document={hidden:false,documentElement:{lang:'ru'},createElement:makeEl,addEventListener(){}}
  globalThis.window={addEventListener(){}}
  globalThis.setInterval=()=>1;globalThis.setTimeout=()=>1;globalThis.clearTimeout=()=>{}
  const leg2={number:'TK1',from:'IST',to:'JFK',departure:card.arrival+1280*60000,arrival:card.arrival+1280*60000+36000000,updated:now}
  globalThis.fetch=async(url)=>{
   if(String(url).endsWith('/catalog.json'))return {ok:true,json:async()=>({airports:{CDG:['Paris','CDG','Europe/Paris',49,2.5],IST:['Istanbul','IST','Europe/Istanbul',41,28.8],JFK:['New York','JFK','America/New_York',40.6,-73.7]},lines:[]})}
   return {ok:true,status:200,json:async()=>({card:{...card,legs:[leg2]},revision:1,expires:now+3*86400000,signature:'Agent',published:now,message:'',contact:'',edited:0,telegram:false})}
  }
  startViewer(target)
  await new Promise(r=>prevTimer(r,25))
  assert(collect(target).includes('Пересадка · IST · 21 ч 20 мин'))
 }finally{
  globalThis.document=prevDoc;globalThis.window=prevWin;globalThis.location=prevLoc;globalThis.fetch=prevFetch
  globalThis.setInterval=prevInt;globalThis.setTimeout=prevTimer;globalThis.clearTimeout=prevClear;globalThis.localStorage=prevStore
  if(prevOpt===undefined)delete globalThis.Option;else globalThis.Option=prevOpt
  if(prevImg===undefined)delete globalThis.Image;else globalThis.Image=prevImg
 }
})

test('startViewer keeps last valid card on transient network error and clears on 410',async()=>{
 const {startViewer}=await import('./agent.mjs')
 const makeEl=(tag)=>{
  const ctx={clearRect(){},setLineDash(){},beginPath(){},moveTo(){},lineTo(){},stroke(){},arc(){},fill(){},fillRect(){},strokeRect(){},fillText(){},strokeText(){},measureText(){return {width:40}},save(){},restore(){},translate(){},rotate(){}}
  const el={tag,textContent:'',className:'',children:[],style:{},open:false,
   append(...items){for(const it of items)this.children.push(typeof it==='string'?{textContent:it}:it)},
   replaceChildren(){this.children=[]},
   prepend(it){this.children.unshift(it)},
   getContext(){return ctx},
   querySelectorAll(){return []},
   querySelector(){return null},
   set text(v){this.textContent=v}}
  return el
 }
 const target=makeEl('div')
 const prevDoc=globalThis.document,prevWin=globalThis.window,prevLoc=globalThis.location,prevFetch=globalThis.fetch,prevInt=globalThis.setInterval,prevTimer=globalThis.setTimeout,prevClear=globalThis.clearTimeout,prevStore=globalThis.localStorage,prevOpt=globalThis.Option,prevImg=globalThis.Image
 let onVisibility,mode='ok'
 const collect=el=>[el.textContent,...(el.children||[]).flatMap(collect)].join('\n')
 const flush=()=>new Promise(r=>prevTimer(r,25))
 try{
  globalThis.Option=class{constructor(text,value){this.text=text;this.value=value}}
  globalThis.Image=class{constructor(w,h){this.width=w;this.height=h}}
  globalThis.location={hash:'#'+token,reload(){}}
  globalThis.localStorage={getItem(){return null},setItem(){}}
  globalThis.document={hidden:false,documentElement:{lang:'ru'},createElement:makeEl,addEventListener(name,fn){if(name==='visibilitychange')onVisibility=fn}}
  globalThis.window={addEventListener(){}}
  globalThis.setInterval=()=>1
  globalThis.setTimeout=()=>1
  globalThis.clearTimeout=()=>{}
  globalThis.fetch=async(url)=>{
   if(String(url).endsWith('/catalog.json'))return {ok:true,json:async()=>({airports:{CDG:['Paris','CDG','Europe/Paris',49,2.5],IST:['Istanbul','IST','Europe/Istanbul',41,28.8]},lines:[]})}
   if(mode==='network')throw Error('offline')
   if(mode==='revoked')return {ok:false,status:410,json:async()=>({})}
   return {ok:true,status:200,json:async()=>({card,revision:1,expires:now+86400000,signature:'Agent',published:now,message:'',contact:'',edited:0,telegram:false})}
  }
  startViewer(target)
  await flush()
  assert(collect(target).includes('ZZ123'))
  mode='network'
  await onVisibility()
  await flush()
  assert(collect(target).includes('ZZ123'))
  assert(collect(target).includes('Нет связи'))
  mode='revoked'
  await onVisibility()
  await flush()
  assert(collect(target).includes('Доступ завершён'))
 }finally{
  globalThis.document=prevDoc;globalThis.window=prevWin;globalThis.location=prevLoc;globalThis.fetch=prevFetch
  globalThis.setInterval=prevInt;globalThis.setTimeout=prevTimer;globalThis.clearTimeout=prevClear;globalThis.localStorage=prevStore
  if(prevOpt===undefined)delete globalThis.Option;else globalThis.Option=prevOpt
  if(prevImg===undefined)delete globalThis.Image;else globalThis.Image=prevImg
 }
})
