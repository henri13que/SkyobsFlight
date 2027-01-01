import test from 'node:test'
import assert from 'node:assert/strict'
import {DatabaseSync} from 'node:sqlite'
import {agentGateway,agentDigest,clientBot,formatFavtDepartureAlert,filterChangesForTelegram,checkAndNotifyFavtDepartures,runAutoPoll} from './agent-api.mjs'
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
  assert(ruFields.some(v=>v.endsWith(' · Turkish Airlines')))
  assert(ruFields.includes('↳ Выполняется Rossiya'))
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
 const catalog={brands:{W9:['#C6007E','#312782','wizzair'],U2:['#FF6600','#FFFFFF','easyjet'],LH:['#05164D','#FFAD00','lufthansa'],TK:['#C70A0C','#FFFFFF','turkishairlines']}}
 const w9=airlineBrand('W95800','Wizz Air UK',catalog)
 assert.deepEqual(w9,{
   primary:'#C6007E',
   gradient:'linear-gradient(135deg,#C6007E 0%,#85128C 52%,#1E196E 100%)',
   background:'linear-gradient(135deg,#C6007E 0%,#85128C 52%,#1E196E 100%)',
   accent:'#FF70C0',
   mark:'wizzair',
   foreground:'#ffffff',
   light:false,
   knockout:true,
   wordmark:true
 })
 const tk=airlineBrand('TK415','Turkish Airlines',catalog)
 assert.match(tk.gradient,/^linear-gradient\(135deg,/)
 assert.equal(tk.primary,'#E61923')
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

test('3-hour TG window suppresses early/mid-flight alerts and sends arrival exactly once',()=>{
 const base=Date.UTC(2026,11,23,12,0,0)
 const leg={number:'TK414',from:'VKO',to:'IST',departure:base,arrival:base+4*3600000}
 // T-4h: gate change must be suppressed
 assert.equal(filterChangesForTelegram([{i:0,field:'gate',from:'A1',to:'A2'}],[leg],[{...leg,gate:'A2'}],[],base-4*3600000).length,0)
 // T-2h: gate/checkIn/depEstimate/depActual allowed; arrivalTerminal/baggage suppressed
 const pre=filterChangesForTelegram([
  {i:0,field:'gate',from:'A1',to:'A2'},
  {i:0,field:'checkIn',from:null,to:'12'},
  {i:0,field:'arrivalTerminal',from:'1',to:'2'},
  {i:0,field:'baggage',from:null,to:'5'},
 ],[leg],[{...leg,gate:'A2',checkIn:'12'}],[],base-2*3600000)
 assert.deepEqual(pre.map(x=>x.field),['gate','checkIn'])
 // Mid-flight after depActual: suppress arrEstimate/status, allow single arrActual
 const airborne={...leg,depActual:base+600000}
 const mid=filterChangesForTelegram([
  {i:0,field:'arrEstimate',from:leg.arrival,to:leg.arrival+600000},
  {i:0,field:'status',from:'В полёте',to:'Задержан'},
  {i:0,field:'arrActual',from:null,to:leg.arrival+300000},
 ],[airborne],[{...airborne,arrActual:leg.arrival+300000}],[],base+3*3600000)
 assert.deepEqual(mid.map(x=>x.field),['arrActual'])
 // After arrActual already recorded: suppress duplicate arrActual and subsequent baggage changes (first belt appearance is allowed once)
 const landed={...airborne,arrActual:leg.arrival+300000,baggage:'7'}
 assert.equal(filterChangesForTelegram([
  {i:0,field:'arrActual',from:null,to:leg.arrival+300000},
  {i:0,field:'baggage',from:'7',to:'8'},
 ],[landed],[{...landed,baggage:'8'}],[],base+4.5*3600000).length,0)
})

test('Rosaviatsia long closure fires immediately when T-3h window opens',async()=>{
 const t0=Date.UTC(2026,11,23,12,0,0)
 const dep=t0+5*3600000
 const {call,env,db}=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
 await call({op:'create',owner,token,code,card:{number:'SU100',from:'SVO',to:'IST',departure:dep,arrival:dep+4*3600000,updated:t0}},t0)
 db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'999')
 const sent=[]
 const fakeSend=async(_env,chat,text)=>{sent.push({chat,text});return true}
 const favt={ok:true,byAirport:{SVO:{state:'restricted',text:'Ограничения введены 3 часа назад.',at:t0-10800000}}}
 // At T-5h: must NOT fire yet, and must NOT mark as sent
 assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB,env,favt,t0,fakeSend),0)
 assert.equal(sent.length,0)
 // At T-2h55m: airport is STILL restricted -> MUST fire immediately!
 assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB,env,favt,dep-175*60000,fakeSend),1)
 assert.equal(sent.length,1)
 assert.match(sent[0].text,/Росавиация · SVO/)
 // Next tick: deduplicated
 assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB,env,favt,dep-170*60000,fakeSend),0)
})

test('runAutoPoll polls OAG autonomously only for subscribed flights in T-3h..takeoff and landing',async()=>{
 const dep=Date.UTC(2026,11,23,15,0,0)
 const arr=dep+4*3600000
 const {call,env,db}=await fixture({OAG_KEY:'secret-oag-key',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot',AUTO_POLL_MAX_PER_TICK:'5',AUTO_POLL_DAILY_CAP:'20'})
 await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000,gate:'A1'}},dep-6*3600000)
 // No TG subscribers yet -> 0 OAG calls
 let oagCalls=0
 const makeOag=payload=>async(url,init)=>{
  oagCalls++
  assert.equal(init.headers['Subscription-Key'],'secret-oag-key')
  assert.match(String(url),/^https:\/\/api\.oag\.com\/flight-instances\/\?/)
  return Response.json(payload)
 }
 const r0=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,makeOag({data:[]}),async()=>true)
 assert.equal(r0.polled,0)
 assert.equal(oagCalls,0)
 // Add TG subscriber
 db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
 // More than a day before departure -> 0 calls
 const rEarly=await runAutoPoll(env.AGENT_DB,env,dep-25*3600000,makeOag({data:[]}),async()=>true)
 assert.equal(rEarly.polled,0)
 // Inside T-3h..T-1h: gate changes A1 -> A7, TG alert sent!
 const sent=[]
 const fakeSend=async(_env,chat,text)=>{sent.push({chat,text});return true}
 const oagPayload=extra=>({data:[{
  carrier:{iata:'TK'},flightNumber:414,
  departure:{airport:{iata:'VKO'},scheduledTime:{utc:'2026-12-23T15:00:00Z',local:'2026-12-23T18:00:00'}},
  arrival:{airport:{iata:'IST'},scheduledTime:{utc:'2026-12-23T19:00:00Z',local:'2026-12-23T22:00:00'}},
  statusDetails:[{state:'Scheduled',departure:{gate:'A7',checkInCounter:'12',...(extra.dep||{})},arrival:{...(extra.arr||{})}}],
 }]})
 const r1=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,makeOag(oagPayload({})),fakeSend)
 assert.equal(r1.polled,1)
 assert.equal(r1.notified,1)
 assert.match(sent[0].text,/Выход: A1 → A7/)
 assert.match(sent[0].text,/Стойки: 12/)
 // Immediate re-tick respects 15m cooldown -> 0 calls
 const rCool=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000+60000,makeOag(oagPayload({})),fakeSend)
 assert.equal(rCool.polled,0)
 // T-30m: takeoff actual arrives -> TG takeoff alert sent!
 const rDep=await runAutoPoll(env.AGENT_DB,env,dep-30*60000,makeOag(oagPayload({dep:{actualTime:{offGround:{utc:'2026-12-23T15:05:00Z'}}}})),fakeSend)
 assert.equal(rDep.polled,1)
 assert.equal(rDep.notified,1)
 assert.match(sent[1].text,/вылетел в/)
 // Cruise (2h before ETA): 0 calls!
 const rCruise=await runAutoPoll(env.AGENT_DB,env,arr-2*3600000,makeOag(oagPayload({})),fakeSend)
 assert.equal(rCruise.polled,0)
 // Landing window (5m before ETA): arrActual arrives -> TG arrival alert sent ONCE!
 const rArr=await runAutoPoll(env.AGENT_DB,env,arr-5*60000,makeOag(oagPayload({arr:{actualTime:{onGround:{utc:'2026-12-23T18:54:00Z'}}}})),fakeSend)
 assert.equal(rArr.polled,1)
 assert.equal(rArr.notified,1)
 assert.match(sent[2].text,/прибыл в/)
 // After arrival: 0 further calls ever!
 const rDone=await runAutoPoll(env.AGENT_DB,env,arr+10*60000,makeOag(oagPayload({})),fakeSend)
 assert.equal(rDone.polled,0)
})

test('multi-leg stream remains accessible from second leg after first leg finishes',async()=>{
 const {hasActiveStream,pushStreamUpdate}=await import('./agent.mjs')
 const prevStore=globalThis.localStorage,prevFetch=globalThis.fetch
 const map=new Map()
 globalThis.localStorage={
  get length(){return map.size},
  key(i){return [...map.keys()][i]??null},
  getItem(k){return map.has(k)?map.get(k):null},
  setItem(k,v){map.set(k,String(v))},
  removeItem(k){map.delete(k)},
 }
 try{
  const leg1={number:'SU100',from:'SVO',to:'IST',departure:now-6*3600000,arrival:now-2*3600000,updated:now-2*3600000}
  const leg2={number:'TK1',from:'IST',to:'JFK',departure:now+2*3600000,arrival:now+12*3600000,updated:now,gate:'B9'}
  const k1='skyobs-stream-1/'+[leg1.number,leg1.from,leg1.to,leg1.departure].join('/')
  const k2='skyobs-stream-1/'+[leg2.number,leg2.from,leg2.to,leg2.departure].join('/')
  const catalog={airlines:{SU:'Aeroflot',TK:'Turkish Airlines'},airports:{SVO:['','','Europe/Moscow'],IST:['','','Europe/Istanbul'],JFK:['','','America/New_York']}}
  const prevCard={number:'SU100',from:'SVO',to:'IST',departure:leg1.departure,arrival:leg1.arrival,updated:leg1.updated,legs:[{number:'TK1',from:'IST',to:'JFK',departure:leg2.departure,arrival:leg2.arrival,updated:now-60000,gate:'B1'}]}
  map.set(k1,JSON.stringify({owner,revision:1,expires:now+86400000,published:now-60000,links:[token],signature:'Demo',following:[k2],previous:JSON.stringify(prevCard)}))
  // Even though only leg2 is present in rows (leg1 already archived), leg2 sees the shared link!
  assert.equal(hasActiveStream(leg2),true)
  let pushed=null
  globalThis.fetch=async(_url,init)=>{pushed=JSON.parse(init.body);return Response.json({revision:2,expires:now+86400000,published:now})}
  assert.equal(await pushStreamUpdate(leg2,catalog,[leg2]),'sent')
  assert.equal(pushed.card.number,'SU100')
  assert.equal(pushed.card.legs[0].gate,'B9')
 }finally{globalThis.localStorage=prevStore;globalThis.fetch=prevFetch}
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

const subscribed=async(t0,flightCard,extraEnv={})=>{
 const f=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot',...extraEnv})
 await f.call({op:'create',owner,token,code,card:flightCard},t0)
 f.db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'777')
 let revision=1
 const sent=[]
 f.publish=async(changes,at)=>{
  const prev=globalThis.fetch
  globalThis.fetch=async(_url,opts)=>{sent.push(JSON.parse(opts.body).text);return Response.json({ok:true})}
  try{const r=await f.call({op:'publish',owner,revision,card:{...flightCard,...changes,updated:at}},at);if(r.status===200)revision=r.revision;return r}
  finally{globalThis.fetch=prev}
 }
 return {...f,sent}
}
const longCard=dep=>({number:'SU2136',from:'SVO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:dep+4*3600000,updated:dep-6*86400000})

test('early cancellation goes out at once and once, and its withdrawal too',async()=>{
 const dep=Date.UTC(2026,11,24,6,0),t0=dep-5*86400000
 const {publish,sent,call}=await subscribed(t0,longCard(dep))
 // No status before, two days ahead.
 await publish({status:'Отменён'},t0+60000)
 assert.equal(sent.length,1)
 assert.match(sent[0],/Рейс SU2136 отменён/)
 assert.match(sent[0],/24 дек\.?, 09:00/)
 // The same event in other words, a lost status and other fields of a cancelled flight are silent.
 await publish({status:'Cancelled',gate:'A1'},t0+120000)
 await publish({},t0+180000)
 await publish({status:'Статус не передан'},t0+240000)
 assert.equal((await call({op:'read',token},t0+240000)).card.status,'Cancelled')
 await publish({status:'Отменён',gate:'A2'},dep-3600000)
 assert.equal(sent.length,1)
 await publish({status:'По расписанию'},dep-3000000)
 assert.equal(sent.length,2)
 assert.match(sent[1],/снова выполняется/)
})

test('sources that disagree about a cancellation do not send messages endlessly',async()=>{
 const dep=Date.UTC(2026,11,24,6,0),t0=dep-86400000
 const {publish,sent}=await subscribed(t0,{...longCard(dep),status:'По расписанию'})
 for(let i=1;i<=10;i++)await publish({status:i%2?'Отменён':'По расписанию'},t0+i*60000)
 assert.equal(sent.length,3)
 assert.match(sent.at(-1),/отменён/)
})

test('diversion in flight is reported once and is not an arrival',async()=>{
 const dep=Date.UTC(2026,11,24,6,0),t0=dep-3600000
 const {publish,sent}=await subscribed(t0,longCard(dep))
 const flying={status:'В полёте',depActual:dep}
 await publish(flying,dep+60000)
 await publish({...flying,status:'Ушёл на запасной'},dep+2*3600000)
 await publish({...flying,status:'Изменён маршрут',arrActual:dep+3*3600000},dep+3*3600000+60000)
 assert.equal(sent.length,2)
 assert.match(sent[1],/изменён маршрут/)
 assert.match(sent[1],/не следует в IST/)
})

test('the link follows a delay and closes a day after arrival',async()=>{
 const dep=Date.UTC(2026,11,24,6,0),hour=3600000,t0=dep-hour
 const {publish,call}=await subscribed(t0,longCard(dep))
 const planned=dep+4*hour+24*hour
 assert.equal((await publish({status:'Задержан',depEstimate:dep+30*hour},dep)).expires,planned+30*hour)
 assert.equal((await call({op:'read',token},planned+hour)).status,200)
 assert.equal((await publish({arrEstimate:dep+300*24*hour},dep+hour)).expires,dep+4*hour+7*24*hour)
 assert.equal((await publish({status:'Прибыл',arrActual:dep+33*hour},dep+34*hour)).expires,dep+57*hour)
 assert.equal((await call({op:'read',token},dep+58*hour)).status,410)
})

test('OAG checks the last day before departure sparsely and reports a cancellation',async()=>{
 const dep=Date.UTC(2026,11,23,15,0),hour=3600000
 const card={...longCard(dep),number:'TK414',from:'VKO'}
 const {env,db}=await subscribed(dep-3*24*hour,card,{OAG_KEY:'secret-oag-key',AUTO_POLL_DAILY_CAP:'4'})
 const reply=state=>async()=>Response.json({data:[{carrier:{iata:'TK'},flightNumber:414,
  departure:{airport:{iata:'VKO'},scheduledTime:{utc:'2026-12-23T15:00:00Z',local:'2026-12-23T18:00:00'}},
  arrival:{airport:{iata:'IST'},scheduledTime:{utc:'2026-12-23T19:00:00Z',local:'2026-12-23T22:00:00'}},statusDetails:[{state}]}]})
 const sent=[]
 const poll=(at,state)=>runAutoPoll(env.AGENT_DB,env,at,reply(state),async(_e,_c,text)=>{sent.push(text);return true})
 assert.equal((await poll(dep-14*hour,'Scheduled')).polled,1)
 assert.equal((await poll(dep-12*hour,'Scheduled')).polled,0)
 assert.equal((await poll(dep-10*hour,'Cancelled')).notified,1)
 assert.match(sent[0],/TK414 отменён/)
 // Half of the daily limit is kept for flights that are about to depart or land.
 assert.equal((await poll(dep-6*hour,'Scheduled')).polled,0)
 assert.equal((await poll(dep-2*hour,'Cancelled')).polled,1)
 assert.equal(sent.length,1)
 assert.equal(db.prepare('SELECT count FROM auto_poll_quota').get().count,3)
})

test('Rosaviatsia alerts: one per state, no stale lifting, no duplicates from parallel checks',async()=>{
 const dep=Date.UTC(2026,11,24,12,0),min=60000,t0=dep-120*min
 const {env}=await subscribed(t0-86400000,longCard(dep))
 const sent=[]
 let ok=true
 const check=(notice,at)=>checkAndNotifyFavtDepartures(env.AGENT_DB,env,{ok:true,byAirport:{SVO:notice}},at,async(_e,_c,text)=>{sent.push(text);await null;return ok})
 const closed=(at,extra={})=>({state:'restricted',text:'ВВЕДЕНЫ временные ограничения',at,...extra}),lifted=at=>({state:'lifted',text:'СНЯТЫ ограничения',at})
 // Nobody was told about a restriction, so its lifting is not news.
 assert.equal(await check(lifted(t0-60*min),t0),0)
 // Not delivered: tried again later.
 ok=false
 assert.equal(await check(closed(t0),t0+min),0)
 ok=true;sent.length=0
 assert.deepEqual((await Promise.all([1,2,3].map(()=>check(closed(t0),t0+2*min)))).sort(),[0,0,1])
 assert.match(sent[0],/Сообщение от 24 дек\.?, 13:00 МСК/)
 assert.equal(await check(closed(t0+5*min),t0+6*min),0)
 assert.equal(await check(closed(t0+7*min,{partial:true}),t0+8*min),1)
 assert.match(sent[1],/вылеты разрешены/)
 assert.equal(await check(lifted(t0+10*min),t0+11*min),1)
 // An older copy of the channel, then a new closure with the same words.
 assert.equal(await check(closed(t0),t0+12*min),0)
 assert.equal(await check(closed(t0+20*min),t0+21*min),1)
 assert.equal(sent.length,4)
})

test('the bot writes in the language of the page where the client subscribed',async()=>{
 const {call,env}=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
 const sent=[],prevFetch=globalThis.fetch,cyrillic=/[а-яё]/i
 globalThis.fetch=async(url,opts)=>{sent.push(JSON.parse(opts.body));return new Response('{"ok":true}')}
 const say=(id,text,language_code)=>clientBot(new Request('https://example.org/api/v1/client-bot',{method:'POST',headers:{'X-Telegram-Bot-Api-Secret-Token':'hook-secret'},body:JSON.stringify({message:{chat:{id,type:'private'},from:{id,language_code},text}})}),env)
 const subscribe=async(id,tok,lang,code)=>say(id,(await call({op:'subscribe',token:tok,lang})).command,code)
 try{
  await call({op:'create',owner,token,card,code});await call({op:'add',owner,token:second})
  await say(1,'/start','en');await say(1,'/start','ru');await say(1,'/start');await say(1,'/start','de-DE')
  assert.deepEqual(sent.map(m=>cyrillic.test(m.text)),[false,true,true,false])
  sent.length=0
  // The page decides, not the language of the Telegram app.
  await subscribe(10,token,'en','ru');await subscribe(20,second,'ru','en')
  assert.deepEqual(sent.map(m=>cyrillic.test(m.text)),[false,true])
  let revision=1
  const publish=async change=>{sent.length=0;await call({op:'publish',owner,revision:revision++,card:{...card,updated:now+revision,...change}});return Object.fromEntries(sent.map(m=>[m.chat_id,m]))}
  for(const change of [{gate:'B12',checkIn:'1-9',departureTerminal:'C',originWeather:'❄️ -5 °C Снег 3 м/с',depEstimate:card.departure+1800000},
    {gate:'B12',status:'Отменён'},{gate:'B12',status:'По расписанию'},
    {gate:'B12',status:'В полёте',depActual:now-3600000,arrEstimate:now+3600000,destinationWeather:'🌧 9 °C Дождь 4 м/с'},
    {gate:'B12',status:'Изменён маршрут',depActual:now-3600000},
    {gate:'B12',status:'Прибыл',depActual:now-3600000,arrActual:now-60000,baggage:'24',destinationWeather:'🌧 9 °C Дождь 4 м/с'}]){
   const got=await publish(change)
   if(!Object.keys(got).length)continue
   assert.ok(got[10]&&!cyrillic.test(JSON.stringify(got[10])),JSON.stringify(got[10]))
   assert.ok(cyrillic.test(got[20].text))
  }
  sent.length=0;await say(10,'/stop','ru')
  assert.equal(cyrillic.test(sent[0].text),false)
 }finally{globalThis.fetch=prevFetch}
 for(const notice of [{state:'lifted'},{state:'restricted',partial:true},{state:'approval'},{state:'restricted',at:now}])assert.ok(!cyrillic.test(formatFavtDepartureAlert('SU1','KRR',notice,true)))
 assert.match(formatFavtDepartureAlert('SU1','KRR',{state:'restricted',text:'ВВЕДЕНЫ'},true),/Original message in Russian: ВВЕДЕНЫ$/)
})

test('an old link is closed with the link itself and the agent code, without the owner key',async()=>{
 const {call,db}=await fixture()
 await call({op:'create',owner,token,card,code})
 await call({op:'add',owner,token:second})
 assert.equal((await call({op:'revoke',token})).status,403)
 assert.equal((await call({op:'revoke',token,code:'0'.repeat(64)})).status,403)
 assert.equal((await call({op:'revoke',token,owner:'bad',code})).status,403)
 assert.equal((await call({op:'read',token})).status,200)
 assert.equal((await call({op:'revoke',token,code})).status,200)
 assert.equal((await call({op:'read',token})).status,410)
 assert.equal((await call({op:'read',token:second})).status,200)
 assert.equal((await call({op:'revoke',token,code})).status,410)
 assert.equal((await call({op:'revoke',token:second,code})).status,200)
 assert.equal(db.prepare('SELECT count(*) n FROM streams').get().n,0)
})
test('the link is found in pasted text',async()=>{
 const {linkToken}=await import('./agent.mjs')
 assert.equal(linkToken(' https://skyobs.pages.dev/track#'+token+' '),token)
 assert.equal(linkToken(token),token)
 for(const text of ['','https://skyobs.pages.dev/track','#abc',null])assert.equal(linkToken(text),null)
})

test('boarding pass brand CSS never nests gradients (prevents IACVT transparent passes)',async()=>{
 const {airlineBrand,resolveBrandCssVars}=await import('./agent.mjs')
 const fs=await import('node:fs')
 const catalog={
  brands:{
   SU:['#013570','#E41E26','aeroflot'],
   LH:['#05164D','#FFAD00','lufthansa'],
   BA:['#0F2B57','#EF3340','britishairways'],
   QR:['#5C0632','#FFFFFF','qatarairways'],
   W6:['#C6007E','#312782','wizzair'],
   S7:['#A8D941','#0C1B2C','s7'],
   TK:['#C70A0C','#FFFFFF','turkishairlines'],
   KL:['#00A1DE','#FFFFFF','klm'],
  }
 }
 for(const num of ['SU2404','LH112','BA235','QR230','W64211','S71005','TK414','KL861']){
  const brand=airlineBrand(num,'',catalog)
  const vars=resolveBrandCssVars(brand)
  assert.ok(vars&&vars.bg,num)
  assert.equal((vars.bg.match(/linear-gradient\(/g)||[]).length,1,'single gradient only for '+num)
  assert.ok(!/color-mix\([^)]*linear-gradient/i.test(vars.bg),'no gradient inside color-mix for '+num)
  assert.match(vars.primary,/^#[0-9a-f]{6}$/i,'solid hex primary for '+num)
  assert.match(vars.badgeFg,/^#[0-9a-f]{6}$/i,'solid hex badgeFg for '+num)
 }
 // Light .pkpass rgb background without explicit foreground gets dark readable text
 const lightPk=resolveBrandCssVars(null,'rgb(245, 245, 245)','')
 assert.equal(lightPk.fg,'#0c1b2c')
 assert.equal(lightPk.badgeFg,'#ffffff')
 // Lufthansa high-contrast yellow accent becomes heading color (matching Android WalletTab)
 const lh=resolveBrandCssVars(airlineBrand('LH112','',catalog))
 assert.equal(lh.heading,'#FFAD00')
 assert.equal(lh.leftBar,false)
 // style.css must never pass var(--brand-bg) into color-mix() or linear-gradient()
 const css=fs.readFileSync(new URL('./style.css',import.meta.url),'utf8')
 assert.ok(!/color-mix\([^)]*var\(--brand-bg/i.test(css),'style.css must not nest var(--brand-bg) inside color-mix()')
 assert.ok(!/linear-gradient\([^;\n]*var\(--brand-bg/i.test(css),'style.css must not nest var(--brand-bg) inside linear-gradient()')
 assert.match(css,/article\.passFace\{[^}]*padding:0!important[^}]*border-radius:18px!important[^}]*border:0!important/s)
 assert.match(css,/article\.passFace\.hasNotch\{[^}]*mask-image:/s)
 assert.match(css,/article\.passFace \.passTearLine::before[\s\S]*content:none!important/)
 assert.match(css,/article\.passDetailsCard\{[^}]*border-radius:(?:18px|var\(--form-panel\))!important/s)
})

test('every Russian airport in catalog has Cyrillic city names on both Web and Android',async()=>{
 const fs=await import('node:fs')
 const catalog=JSON.parse(fs.readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
 const registry=fs.readFileSync(new URL('../app/src/main/java/com/skyguard/flight/AviationRegistry.kt',import.meta.url),'utf8')
 const ruCodes=Object.entries(catalog.airports).filter(([,v])=>v[6]==='RU').map(([k])=>k)
 assert.ok(ruCodes.length>=190)
 const missingWeb=[]
 const missingApp=[]
 for(const code of ruCodes){
  const webRu=catalog.ru?.[code]?.[0]||''
  if(!/[А-ЯЁа-яё]/.test(webRu))missingWeb.push(code)
  const inExtra=new RegExp(`"${code}"\\s+to\\s+\\("[^"]*[А-ЯЁа-яё]`).test(registry)
  const inBundled=new RegExp(`AirportEntry\\("${code}",\\s*"[A-Z]{4}",\\s*"[^"]*[А-ЯЁа-яё]`).test(registry)
  if(!inExtra&&!inBundled)missingApp.push(code)
 }
 assert.deepEqual(missingWeb,[],'Web catalog.ru missing Cyrillic for RU airports')
 assert.deepEqual(missingApp,[],'Android AviationRegistry.kt missing Cyrillic for RU airports')
 assert.equal(catalog.ru.GRV[0],'Грозный')
 assert.equal(catalog.ru.IJK[0],'Ижевск')
})

test('interface shape parity: Stats/Journal and Settings surfaces follow clean/soft tokens on Android and Web',async()=>{
 const fs=await import('node:fs')
 const css=fs.readFileSync(new URL('./style.css',import.meta.url),'utf8')
 assert.match(css,/--form-bar:6px/)
 assert.match(css,/:root\[data-shape=clean\]\s*\{[^}]*--form-bar:2px/)
 assert.match(css,/#journal :is\(\.profile,\.statPanel,#journalTools,\.journalFold\)\s*\{[^}]*border-radius:var\(--form-panel\)/)
 assert.match(css,/#journal #statsData \.rankBar,#journal #statsData \.rankBar i\s*\{[^}]*border-radius:var\(--form-bar\)/)
 assert.match(css,/#journal \.monthChart i\s*\{[^}]*border-radius:var\(--form-bar\)/)
 assert.match(css,/#statsData \.statPanel canvas,#statsData \.mapWindow\s*\{[^}]*border-radius:var\(--form-item\)/)
 assert.match(css,/#cards article\s*\{[^}]*border-radius:var\(--form-panel\);overflow:hidden/)
 assert.match(css,/\.walletSpine\{[^}]*border-radius:18px 18px 0 0!important/s)
 const readApp=p=>fs.readFileSync(new URL('../app/src/main/java/com/skyguard/flight/'+p,import.meta.url),'utf8')
 const profileCards=readApp('ProfileCards.kt')
 assert.match(profileCards,/fun StatChip[\s\S]*?\.clip\(shape\)/)
 assert.match(profileCards,/fun JournalFold[\s\S]*?\.clip\(shape\)/)
 assert.match(profileCards,/fun StatPanel[\s\S]*?shape = MaterialTheme\.shapes\.large/)
 assert.match(profileCards,/fun ProfileHeader[\s\S]*?shape = MaterialTheme\.shapes\.large/)
 const settingsHub=readApp('ui/SettingsHub.kt')
 assert.match(settingsHub,/fun HubTab[\s\S]*?\.clip\(shape\)/)
 assert.match(settingsHub,/fun HubCard[\s\S]*?shape = MaterialTheme\.shapes\.large/)
 const themeKt=readApp('ui/theme/Theme.kt')
 assert.match(themeKt,/SkyShapes = Shapes\(\s*extraSmall = RoundedCornerShape\(8\.dp\)/)
})

test('large-font layout parity: statuses wrap cleanly and chrome labels stay intact on Android and Web',async()=>{
 const fs=await import('node:fs')
 const css=fs.readFileSync(new URL('./style.css',import.meta.url),'utf8')
 assert.match(css,/\.boardBadge,#cards \.clientHead strong\{[^}]*white-space:normal/)
 assert.match(css,/#mainTabs button\{[^}]*white-space:nowrap/)
 assert.match(css,/\.statGrid:not\(\.three\)\{[^}]*repeat\(auto-fit,minmax\(min\(100%,10\.5rem\),1fr\)\)/)
 assert.match(css,/\.passKvRow\{[^}]*flex-wrap:wrap/)
 const readApp=p=>fs.readFileSync(new URL('../app/src/main/java/com/skyguard/flight/'+p,import.meta.url),'utf8')
 const airports=readApp('ui/AirportsTab.kt')
 assert.ok((airports.match(/FlowRow\(/g)||[]).length>=2,'AirportsTab status badges must use FlowRow')
 const uikit=readApp('ui/UiKit.kt')
 const pill=uikit.slice(uikit.indexOf('fun StatusPill'),uikit.indexOf('fun AirportCodeText'))
 assert.match(pill,/Text\(\s*text,/)
 assert.doesNotMatch(pill,/maxLines\s*=|TextOverflow\.Ellipsis/)
 assert.match(uikit,/fun InfoTile\([^\n]*lineLimit: Int = Int\.MAX_VALUE/)
 assert.match(css,/#mainTabs button span\{[^}]*white-space:normal[^}]*overflow-wrap:anywhere/)
 assert.doesNotMatch(css,/#mainTabs button(?: span)?\{[^}]*text-overflow:ellipsis/)
 for(const selector of ['.passCarrierName','.passPortCol small','.boardRow .bTitle','.fidsRow .fTitle','.apSunHead strong']){
   const rule=css.split(selector+'{')[1]?.split('}')[0]
   assert.match(rule,/overflow-wrap:anywhere/,selector)
   assert.doesNotMatch(rule,/ellipsis|line-clamp|nowrap/,selector)
 }
 assert.match(airports,/ui_open_flight_board\)\)/)
 assert.match(readApp('ui/WalletTab.kt'),/wallet_import_actions[\s\S]*?maxItemsInEachRow = if \([^\n]*fontScale >= 1\.3f\) 1 else 2/)
 assert.match(uikit,/fun KeyValueRow[\s\S]*?fontScale >= 1\.3f/)
 const dash=readApp('DashboardScreen.kt')
 assert.match(dash,/fontScale\.coerceAtMost\(1\.15f\)/)
 const settings=readApp('ui/SettingsHub.kt')
 assert.match(settings,/fun <T> ChoiceRow[\s\S]*?fontScale >= 1\.35f/)
})

test('honest unknown time, persistent Manage fold, and no false same-route/distant airport grouping',async()=>{
 const {connection,buildTripGroups}=await import('./routes.mjs')
 const airports={
  OSL:['Oslo','Gardermoen','Europe/Oslo',60.1939,11.1004,'ENGM','NO'],
  FCO:['Rome','Fiumicino','Europe/Rome',41.8003,12.2389,'LIRF','IT'],
  SVO:['Moscow','Sheremetyevo','Europe/Moscow',55.9726,37.4146,'UUEE','RU'],
  DME:['Moscow','Domodedovo','Europe/Moscow',55.4088,37.9063,'UUDD','RU'],
  LED:['Saint Petersburg','Pulkovo','Europe/Moscow',59.8003,30.2625,'ULLI','RU'],
  AER:['Sochi','Sochi','Europe/Moscow',43.4499,39.9566,'URSS','RU'],
 }
 const t0=Date.parse('2026-12-29T10:00:00Z')
 const osl1={id:'a',number:'DY1872',from:'OSL',to:'FCO',departure:t0,arrival:t0+3*3600000}
 const osl2={id:'b',number:'DY1872',from:'OSL',to:'FCO',departure:t0+20*3600000,arrival:t0+23*3600000}
 assert.equal(connection(osl1,osl2,airports,false),'')
 assert.equal(buildTripGroups([osl1,osl2],t0-3600000,{groups:[],detachedIds:[]},airports).length,2)
 const m1={id:'m1',number:'SU100',from:'LED',to:'SVO',departure:t0,arrival:t0+2*3600000}
 const m2={id:'m2',number:'S7200',from:'DME',to:'AER',departure:t0+6*3600000,arrival:t0+9*3600000}
 assert.match(connection(m1,m2,airports,false),/Смена аэропорта · SVO → DME/)
 const unk={id:'u1',number:'SU2404',from:'SVO',to:'FCO',departure:t0,arrival:t0+2*3600000,timeUnknown:true}
 assert.equal(connection(unk,m2,airports,false),'')
 const {forClient,showTracking}=await import('./agent.mjs')
 const clientCard=forClient(unk,{airports,airlines:{SU:'Aeroflot'}})
 assert.equal(clientCard.timeUnknown,true)
 const texts=[]
 const mkNode=()=>({append(...a){for(const x of a)if(typeof x==='string')texts.push(x)},prepend(){},replaceChildren(){},set textContent(v){if(v!=null)texts.push(String(v))},style:{setProperty(){}}})
 const prevDoc=globalThis.document
 globalThis.document={createElement:mkNode}
 try{
  showTracking(mkNode(),clientCard,{airports,airlines:{SU:'Aeroflot'}},'',false,{en:false,map:false,logos:false})
 }finally{globalThis.document=prevDoc}
 const text=texts.join(' ')
 assert.match(text,/Время не указано/)
 assert.doesNotMatch(text,/До вылета|12:00|14:00|2 ч/)
 const fs=await import('node:fs')
 const appSrc=fs.readFileSync(new URL('./app.mjs',import.meta.url),'utf8')
 assert.match(appSrc,/fold\.dataset\.foldKey=foldKey[\s\S]*?if\(openCardFolds\.has\(foldKey\)\)fold\.open=true/)
})

test('booking parser handles Russian cities with (IATA), 13-digit tickets, baggage, and updated privacy policy',async()=>{
 const {parseBookingConfirmation}=await import('./wallet.mjs')
 const sample=`Подтверждение бронирования: KLM789
Маршрут: Москва (SVO) — Рим (FCO)
Дата: 29.12.2026
Билет 5551234567890
Багаж: 1 место до 23 кг + ручная кладь 10 кг
Итого: 31 200 руб.`
 const p=parseBookingConfirmation(sample)
 assert.equal(p.hasAny,true)
 assert.equal(p.pnr,'KLM789')
 assert.equal(p.ticketNumber,'5551234567890')
 assert.equal(p.route,'SVO → FCO')
 assert.equal(p.date,'2026-12-29')
 assert.match(p.baggageFare,/23 кг/)
 assert.match(p.price,/31 200/)
 const fs=await import('node:fs')
 const privacy=fs.readFileSync(new URL('../docs/play/privacy.html',import.meta.url),'utf8')
 assert.match(privacy,/28 декабря 2026/)
 assert.match(privacy,/PDF-квитанции/)
 assert.match(privacy,/December 28, 2026/)
})

test('round-trip auto-grouping handles multi-airport cities (Chengdu/London/Moscow/Paris), <=30d auto, >30d prompt',async()=>{
 const {buildTripGroups,findLongRoundTripPrompts}=await import('./routes.mjs')
 const t0=Date.parse('2026-12-29T10:00:00Z')
 const day=86400000
 const out={id:'rt1',number:'CA423',from:'CTU',to:'LHR',departure:t0,arrival:t0+11*3600000}
 const back={id:'rt2',number:'CA424',from:'LGW',to:'TFU',departure:t0+10*day,arrival:t0+10*day+11*3600000}
 const grouped=buildTripGroups([out,back],t0-3600000,{groups:[],detachedIds:[]},{})
 assert.equal(grouped.length,1)
 assert.equal(grouped[0].isRoundTrip,true)
 assert.deepEqual(grouped[0].legs.map(r=>r.id),['rt1','rt2'])
 const mid={id:'mid',number:'BA304',from:'LHR',to:'CDG',departure:t0+5*day,arrival:t0+5*day+2*3600000}
 assert.equal(buildTripGroups([out,mid,back],t0-3600000,{groups:[],detachedIds:[]},{}).length,3)
 const mOut={id:'lp1',number:'SU2450',from:'SVO',to:'CDG',departure:t0,arrival:t0+4*3600000}
 const mBack={id:'lp2',number:'AF1144',from:'ORY',to:'DME',departure:t0+45*day,arrival:t0+45*day+4*3600000}
 assert.equal(buildTripGroups([mOut,mBack],t0-3600000,{groups:[],detachedIds:[]},{}).length,2)
 const prompts=findLongRoundTripPrompts([mOut,mBack],{groups:[],detachedIds:[]},{})
 assert.equal(prompts.length,1)
 assert.ok(prompts[0].gapDays>=44)
 assert.equal(findLongRoundTripPrompts([mOut,mBack],{groups:[],detachedIds:['lp1','lp2']},{}).length,0)
})

test('client tracking cards and Telegram bot localize cleanly across all 10 languages',async()=>{
 const {BOT_LANGS,botTr,normalizeBotLang}=await import('./bot-i18n.mjs')
 const {buildAlertReplyMarkup,formatFavtDepartureAlert}=await import('./agent-api.mjs')
 const {showTracking}=await import('./agent.mjs')
 assert.equal(BOT_LANGS.length,10)
 assert.equal(normalizeBotLang('cnr'),'cnr-Latn')
 assert.equal(normalizeBotLang('de-AT'),'de')
 assert.equal(normalizeBotLang('es-MX'),'es')
 assert.equal(normalizeBotLang('hr-HR'),'hr')
 assert.equal(botTr('Выход: ','Gate: ','es'),'Puerta: ')
 assert.equal(botTr('Выход: ','Gate: ','hr'),'Izlaz: ')
 const tok='a'.repeat(64)
 const deBtns=buildAlertReplyMarkup('LH123',['FRA','SVO'],tok,'https://skyobs.fly','de')
 assert.equal(deBtns.inline_keyboard[0][0].text,'✈️ Flug öffnen LH123')
 assert.equal(deBtns.inline_keyboard[1][0].text,'ⓘ Flughafen FRA')
 const esBtns=buildAlertReplyMarkup('IB3100',['MAD'],tok,'https://skyobs.fly','es')
 assert.equal(esBtns.inline_keyboard[0][0].text,'✈️ Abrir vuelo IB3100')
 assert.equal(esBtns.inline_keyboard[1][0].text,'ⓘ Aeropuerto MAD')
 const favtDe=formatFavtDepartureAlert('SU100','SVO',{state:'restricted',at:Date.parse('2026-12-28T10:00:00Z'),text:'Ограничения'},'de')
 assert.match(favtDe,/Abfliegender Flug: SU100/)
 assert.match(favtDe,/Ankünfte und Abflüge sind eingeschränkt/)
 const airports={SVO:['Moscow','Sheremetyevo','Europe/Moscow',55.97,37.41],FRA:['Frankfurt','Frankfurt','Europe/Berlin',50.03,8.57]}
 const texts=[]
 const mkNode=()=>({append(...a){for(const x of a)if(typeof x==='string')texts.push(x)},prepend(){},replaceChildren(){},set textContent(v){if(v!=null)texts.push(String(v))},style:{setProperty(){}}})
 const prevDoc=globalThis.document
 globalThis.document={createElement:mkNode}
 try{
  const t0=Date.parse('2026-12-29T10:00:00Z')
  showTracking(mkNode(),{number:'LH1445',from:'SVO',to:'FRA',departure:t0,arrival:t0+3*3600000,status:'По расписанию',gate:'C12',departureTerminal:'C',arrivalTerminal:'1'},{airports,airlines:{LH:'Lufthansa'}},'',false,{lang:'de',map:false,logos:false})
 }finally{globalThis.document=prevDoc}
 const rendered=texts.join(' ')
 assert.match(rendered,/Abflugterminal/)
 assert.match(rendered,/Ankunftsterminal/)
})

test('user stories: linked booking matches flight by number or route, and Details fold persists across re-renders',async()=>{
 const {matchTicketForFlight}=await import('./wallet.mjs')
 const tickets=[
  {id:'1',pnr:'KLM789',ticketNumber:'5551234567890',route:'SVO → FCO',flightNumber:'SU02404',date:'2026-12-29',baggageFare:'23 kg'},
  {id:'2',pnr:'WZZ111',ticketNumber:'',route:'TGD → LTN',flightNumber:'',date:'2027-01-08',baggageFare:'10 kg'},
 ]
 assert.equal(matchTicketForFlight(tickets,{number:'SU2404',from:'SVO',to:'FCO'},'2026-12-29')?.pnr,'KLM789')
 assert.equal(matchTicketForFlight(tickets,{number:'SU2404',from:'SVO',to:'FCO'},'2027-02-01'),null)
 assert.equal(matchTicketForFlight(tickets,{number:'W95800',from:'TGD',to:'LTN'},'2027-01-08')?.pnr,'WZZ111')
 const fs=await import('node:fs')
 const appSrc=fs.readFileSync(new URL('./app.mjs',import.meta.url),'utf8')
 assert.match(appSrc,/const extraKey='extra:'\+/)
 assert.match(appSrc,/if\(openCardFolds\.has\(extraKey\)\)\{detail\.open=true;renderFlightExtras\(detail,row\)\}/)
 assert.match(appSrc,/const RECENT_SEARCH_KEY='skyobs\.recent_search\.v1'/)
})

test('UX v2: trip city headers (parens only for multi-airport cities), delay preservation on unknown status, and rich TG subscribe summary',async()=>{
 const {tripRouteHeaderLabel,isMultiAirportCity}=await import('./routes.mjs')
 const {mergeFacts}=await import('./normalize.mjs')
 const {formatSubscriptionSummary}=await import('./agent-api.mjs')
 const catalog={
  airports:{DME:['Moscow','Domodedovo','Europe/Moscow',55.4,37.9,'UUDD','RU'],GRV:['Grozny','Grozny','Europe/Moscow',43.3,45.7,'URMG','RU'],TGD:['Podgorica','Podgorica','Europe/Podgorica',42.3,19.2,'LYPG','ME'],LTN:['London','Luton','Europe/London',51.8,-0.3,'EGGW','GB']},
  ru:{DME:['Москва','Домодедово'],GRV:['Грозный','Грозный'],TGD:['Подгорица','Подгорица'],LTN:['Лондон','Лутон']},
 }
 assert.equal(isMultiAirportCity('DME',catalog.airports),true)
 assert.equal(isMultiAirportCity('GRV',catalog.airports),false)
 assert.equal(tripRouteHeaderLabel([{from:'DME',to:'GRV'}],catalog,false,false),'Москва (DME) → Грозный')
 assert.equal(tripRouteHeaderLabel([{from:'TGD',to:'LTN'}],catalog,false,true),'Подгорица ⇄ Лондон (LTN)')
 assert.equal(tripRouteHeaderLabel([{from:'TGD',to:'LTN'}],catalog,true,true),'Podgorica ⇄ London (LTN)')
 const t0=Date.parse('2026-12-29T10:00:00Z')
 const delayed={number:'SU2404',from:'SVO',to:'FCO',departure:t0,arrival:t0+3*3600000,status:'Задержан',dep:{time:t0+45*60000,actual:false}}
 const unknownEnrich={number:'SU2404',from:'SVO',to:'FCO',departure:t0,arrival:t0+3*3600000,status:'Статус не получен'}
 const merged=mergeFacts(delayed,unknownEnrich)
 assert.equal(merged.dep?.time,t0+45*60000)
 assert.equal(merged.status,'Задержан')
 const subRu=formatSubscriptionSummary({number:'SU2404',from:'SVO',to:'FCO',departure:t0,arrival:t0+3*3600000,zone:'Europe/Moscow',destinationZone:'Europe/Rome',departureTerminal:'C',gate:'D9'},'ru')
 assert.match(subRu,/Уведомления включены · SU2404 \(SVO → FCO\)/)
 assert.match(subRu,/По расписанию/)
 assert.match(subRu,/Терминал вылета: C · Выход: D9/)
 const subDe=formatSubscriptionSummary({number:'LH1445',from:'SVO',to:'FRA',departure:t0,arrival:t0+3*3600000,zone:'Europe/Moscow',destinationZone:'Europe/Berlin',model:'Airbus A320neo',registration:'D-AINZ',age:'4 года'},'de')
 assert.match(subDe,/Benachrichtigungen aktiv · LH1445 \(SVO → FRA\)/)
 assert.match(subDe,/Planmäßig/)
 assert.match(subDe,/4 Jahre/)
 assert.doesNotMatch(subDe,/4 года/)
 const subOld=formatSubscriptionSummary({number:'SU100',from:'SVO',to:'LED',departure:t0,arrival:t0+2*3600000,model:'Boeing 737-800',registration:'RA-73100',age:'14 лет'},'ru')
 assert.match(subOld,/Boeing 737-800 · RA-73100/)
 assert.doesNotMatch(subOld,/14 лет/)
})

test('4.0.36 Wave 1: duplicate PNR and 13-digit ticket numbers are deduplicated',async()=>{
 const {isDuplicateTicket}=await import('./wallet.mjs')
 const base={pnr:'ABC123',ticketNumber:'555-2100012345',flightNumber:'SU2404',route:'SVO → FCO'}
 assert.equal(isDuplicateTicket(base,{pnr:'abc123',ticketNumber:''}),true)
 assert.equal(isDuplicateTicket(base,{pnr:'',ticketNumber:'5552100012345'}),true)
 assert.equal(isDuplicateTicket(base,{pnr:'XYZ999',ticketNumber:'5559999999999'}),false)
})

test('4.0.37: Telegram live pinned card formats all 10 languages with progress bar and VariFlight boarding boost obeys 75–15m window & 3-call cap',async()=>{
 const {formatLiveCardText,shouldPollVariFlightBoarding}=await import('./agent-api.mjs')
 const {BOT_LANGS}=await import('./bot-i18n.mjs')
 const t0=Date.parse('2026-12-29T10:00:00Z')
 const inFlight={number:'TK410',from:'VKO',to:'IST',departure:t0,arrival:t0+4*3600000,depActual:t0,status:'В полёте',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',model:'Airbus A321neo',registration:'TC-LTA',age:'3 года',destinationWeather:'+14 °C Ясно'}
 for(const lang of BOT_LANGS){
  const card=formatLiveCardText(inFlight,lang,t0+2*3600000)
  assert.match(card,/📌 TK410 · VKO → IST/,lang)
  assert.match(card,/✈️ ▓▓▓▓▓░░░░░ 50%/,lang)
  assert.match(card,/🔄 .*\/stop/,lang)
 }
 const preDep={number:'TK410',from:'VKO',to:'IST',departure:t0,arrival:t0+4*3600000,status:'По расписанию'}
 assert.equal(shouldPollVariFlightBoarding(preDep,0,t0-90*60000),false)
 assert.equal(shouldPollVariFlightBoarding(preDep,0,t0-60*60000),true)
 assert.equal(shouldPollVariFlightBoarding(preDep,2,t0-20*60000),true)
 assert.equal(shouldPollVariFlightBoarding(preDep,3,t0-20*60000),false)
 assert.equal(shouldPollVariFlightBoarding(preDep,0,t0-10*60000),false)
 assert.equal(shouldPollVariFlightBoarding({...preDep,status:'Посадка'},0,t0-30*60000),false)
 assert.equal(shouldPollVariFlightBoarding({...preDep,depActual:t0-5*60000},0,t0-30*60000),false)
})

test('4.0.37: 205 airline liveries parity between Web LIVERIES_205 and Android AirlineLiveryRegistry.kt',async()=>{
 const fs=await import('node:fs')
 const {airlineBrand}=await import('./agent.mjs')
 const {LIVERIES_205}=await import('./liveries-205.mjs')
 const codes=Object.keys(LIVERIES_205)
 assert.equal(codes.length,205)
 const kt=fs.readFileSync(new URL('../app/src/main/java/com/skyguard/flight/AirlineLiveryRegistry.kt',import.meta.url),'utf8')
 const ktCodes=[...kt.matchAll(/"([A-Z0-9]{2})" to AirlineLiverySpec\(/g)].map(m=>m[1])
 assert.deepEqual([...codes].sort(),[...ktCodes].sort(),'Android and Web 205-livery code sets must match 1:1')
 const cat=JSON.parse(fs.readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
 for(const [num,expectKo] of [['W62041',true],['SU123',true],['LH1444',true],['QR338',true],['BA117',false],['AA100',false],['S7101',false],['U6205',false]]){
  const b=airlineBrand(num,'',cat)
  assert.ok(b&&b.gradient&&b.gradient.startsWith('linear-gradient(135deg,'),num)
  assert.equal(b.knockout,expectKo,num)
 }
})

test('4.0.37: detectTakeoffTrigger fires on airborne climb near departure airport',async()=>{
 const {detectTakeoffTrigger}=await import('./live-extras.mjs')
 const depPort=['VKO','Vnukovo','Europe/Moscow',55.5915,37.2615]
 const t0=Date.UTC(2026,11,30,10,0,0)
 // ~22 km south-west of VKO, climbing at 900 m and 360 km/h
 const climbing={departure:t0,lat:55.45,lon:37.05,altitudeM:900,speedKmh:360,onGround:false,signal:t0+10*60000}
 assert.equal(detectTakeoffTrigger(climbing,depPort,t0+11*60000),true)
 // On ground at airport -> false
 assert.equal(detectTakeoffTrigger({...climbing,onGround:true,altitudeM:0,speedKmh:25},depPort,t0+11*60000),false)
 // Already has depActual -> false
 assert.equal(detectTakeoffTrigger({...climbing,depActual:t0+5*60000},depPort,t0+11*60000),false)
})

test('4.0.37: Telegram Inline widget (@SkyObsBot TK410) filters active subscriptions & localizes across all 10 languages',async()=>{
 const {buildInlineFlightResults}=await import('./agent-api.mjs')
 const t0=Date.UTC(2026,11,30,10,0,0)
 const sub={viewer:'v1',rawTok:'a'.repeat(64),card:{number:'TK0410',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:t0,arrival:t0+4*3600000,status:'Посадка',gate:'20'}}
 const matched=buildInlineFlightResults('tk410',[sub],'ru','https://skyobs.fly',t0-30*60000)
 assert.equal(matched.length,1)
 assert.equal(matched[0].title,'✈️ TK410 · VKO → IST')
 assert.doesNotMatch(matched[0].input_message_content.message_text,/\/stop/)
 assert.ok(matched[0].reply_markup.inline_keyboard[0][0].url.includes('/track#'))
 for(const lang of ['ru','en','de','es','hr','bs','sr-Latn','sr','cnr-Latn','cnr-Cyrl']){
  const fb=buildInlineFlightResults('SU123',[],lang,'https://skyobs.fly',t0)
  assert.equal(fb.length,1)
  assert.equal(fb[0].title,'✈️ SU123 · SkyObs')
  assert.ok(fb[0].description.length>5,lang)
 }
})

test('4.0.37: T-5h pre-departure summary fires once & T-3h sends first gate + aircraft assignment',async()=>{
 const {isInPre5hBriefWindow,formatPre5hBriefText,filterChangesForTelegram}=await import('./agent-api.mjs')
 const t0=Date.UTC(2026,11,30,10,0,0)
 const leg={number:'TK0410',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:t0,arrival:t0+4*3600000,status:'По расписанию',departureTerminal:'A',gate:'20',model:'A321',registration:'TC-JSK'}
 assert.equal(isInPre5hBriefWindow(leg,t0-6*3600000),false)
 assert.equal(isInPre5hBriefWindow(leg,t0-4.5*3600000),true)
 assert.equal(isInPre5hBriefWindow(leg,t0-2*3600000),false)
 assert.equal(isInPre5hBriefWindow({...leg,depActual:t0-1000},t0-4*3600000),false)
 for(const lang of ['ru','en','de','es','hr','bs','sr-Latn','sr','cnr-Latn','cnr-Cyrl']){
  const msg=formatPre5hBriefText(leg,lang)
  assert.match(msg,/TK410 \(VKO → IST\)/,lang)
  assert.match(msg,/TC-JSK/,lang)
  assert.match(msg,/20/,lang)
 }
 // First gate & aircraft assignment pass filterChangesForTelegram inside T-3h window and are suppressed at T-4h
 const ch=[{i:0,field:'gate',from:null,to:'20',at:t0-2*3600000},{i:0,field:'registration',from:null,to:'TC-JSK',at:t0-2*3600000}]
 assert.equal(filterChangesForTelegram(ch,[{...leg,gate:undefined,registration:undefined}],[leg],[],t0-4*3600000).length,0)
 assert.equal(filterChangesForTelegram(ch,[{...leg,gate:undefined,registration:undefined}],[leg],[],t0-2*3600000).length,2)
 // Calm alerts: silent vs loud, >=15m delay threshold, and post-arrival baggage belt once
 const {isSilentAlert}=await import('./agent-api.mjs')
 assert.equal(isSilentAlert(ch),true)
 assert.equal(isSilentAlert([{i:0,field:'gate',from:'20',to:'24'}]),false)
 assert.equal(isSilentAlert([{i:0,field:'status',from:'По расписанию',to:'Посадка'}]),false)
 // Jitter < 15m suppressed, >= 15m sent loudly
 assert.equal(filterChangesForTelegram([{i:0,field:'depEstimate',from:t0,to:t0+10*60000}],[leg],[leg],[],t0-2*3600000).length,0)
 assert.equal(filterChangesForTelegram([{i:0,field:'depEstimate',from:t0,to:t0+20*60000}],[leg],[leg],[],t0-2*3600000).length,1)
 // Post-arrival first baggage belt passes once silently
 const landedOld={...leg,arrActual:t0+4*3600000,baggage:undefined}
 const landedNew={...landedOld,baggage:'7'}
 assert.equal(filterChangesForTelegram([{i:0,field:'baggage',from:null,to:'7'}],[landedOld],[landedNew],[],t0+4*3600000+300000).length,1)
 assert.equal(isSilentAlert([{i:0,field:'baggage',from:null,to:'7'}]),true)
 // Rosaviatsia closure during flight for Russian arrival airport fires LOUDLY (silent=false), lifting fires silently (silent=true)
 const {checkAndNotifyFavtDepartures,agentDigest}=await import('./agent-api.mjs')
 const fx=await fixture()
 const airborneToRu={number:'TK0409',from:'IST',to:'VKO',departure:now-2*3600000,arrival:now+2*3600000,depActual:now-2*3600000,updated:now-300000}
 await fx.call({op:'create',owner,token,card:airborneToRu,code})
 await fx.env.AGENT_DB.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').bind(await agentDigest(token),'999','ru').run()
 const sentLog=[]
 const sendMock=async(_e,chat,text,_m,silent)=>{sentLog.push({chat,text,silent});return true}
 const c1=await checkAndNotifyFavtDepartures(fx.env.AGENT_DB,{}, {ok:true,byAirport:{VKO:{state:'restricted',at:now,text:'Временные ограничения в VKO'}}}, now, sendMock)
 assert.equal(c1,1)
 assert.equal(sentLog[0].silent,false)
 assert.match(sentLog[0].text,/Рейс прилёта: TK409/)
 const c2=await checkAndNotifyFavtDepartures(fx.env.AGENT_DB,{}, {ok:true,byAirport:{VKO:{state:'lifted',at:now+600000,text:'Ограничения сняты'}}}, now+600000, sendMock)
 assert.equal(c2,1)
 assert.equal(sentLog[1].silent,true)
})

test('4.0.38: incomplete source never regresses lifecycle, delayed flight honors expectedArrival in autoPoll, and WhatsApp webhook subscribes/notifies/unsubscribes',async()=>{
 const {mergeFacts}=await import('./normalize.mjs')
 const {autoPollIntervalForLeg,whatsappBot,whatsappReady}=await import('./agent-api.mjs')
 const dep=Date.UTC(2027,1,10,10,0),arr=Date.UTC(2027,1,10,13,0)
 // 1) Anti-regression in mergeFacts
 const base={number:'SU2404',from:'SVO',to:'FCO',departure:dep,arrival:arr,status:'В полёте',dep:{time:dep+60000,actual:true}}
 const lagging={number:'SU2404',from:'SVO',to:'FCO',departure:dep,arrival:arr,status:'По расписанию'}
 assert.equal(mergeFacts(base,lagging).status,'В полёте')
 const landed={...base,status:'Приземлился',arr:{time:arr,actual:true}}
 assert.equal(mergeFacts(landed,{...lagging,status:'В полёте'}).status,'Приземлился')
 const boarding={number:'SU2404',from:'SVO',to:'FCO',departure:dep,arrival:arr,status:'Посадка'}
 assert.equal(mergeFacts(boarding,{...lagging,status:'Статус не передан'}).status,'Посадка')
 assert.equal(mergeFacts(boarding,lagging).status,'Посадка')

 // 2) Boundary polling: 30m before ETA polls for early landing; delayed departure shifts landing poll window via expectedArrival
 const airborne={number:'SU2404',from:'SVO',to:'FCO',departure:dep,arrival:arr,depActual:dep}
 assert.ok(autoPollIntervalForLeg(airborne,arr-30*60000)>0,'polls 30m before ETA for early landing')
 const delayedAirborne={number:'SU2404',from:'SVO',to:'FCO',departure:dep,arrival:arr,depActual:dep+2*3600000}
 assert.equal(autoPollIntervalForLeg(delayedAirborne,arr-10*60000),null,'does not waste polls at old planned arrival when delayed +2h')
 assert.ok(autoPollIntervalForLeg(delayedAirborne,arr+2*3600000-30*60000)>0,'polls 30m before real delayed ETA')

 // 3) WhatsApp Business Cloud API webhook lifecycle (GET verify + subscribe + START + alert + STOP)
 const fx=await fixture()
 assert.equal(whatsappReady(fx.env),false)
 Object.assign(fx.env,{WA_PHONE_NUMBER_ID:'123456789',WA_ACCESS_TOKEN:'wa-token',WA_VERIFY_TOKEN:'wa-verify',WA_BOT_PHONE:'15551234567'})
 const waEnv=fx.env
 assert.equal(whatsappReady(waEnv),true)
 const verifyRes=await whatsappBot(new Request('https://skyobs.fly/api/v1/whatsapp?hub.mode=subscribe&hub.verify_token=wa-verify&hub.challenge=CHAL42'),waEnv)
 assert.equal(verifyRes.status,200)
 assert.equal(await verifyRes.text(),'CHAL42')
 const badVerify=await whatsappBot(new Request('https://skyobs.fly/api/v1/whatsapp?hub.mode=subscribe&hub.verify_token=wrong&hub.challenge=X'),waEnv)
 assert.equal(badVerify.status,403)

 const waCard={number:'TK410',from:'VKO',to:'IST',departure:now+2*3600000,arrival:now+5*3600000,updated:now-60000,status:'По расписанию'}
 await fx.call({op:'create',owner,token,card:waCard,code})
 const readRes=await fx.call({op:'read',token})
 assert.equal(readRes.whatsapp,true)
 const subRes=await fx.call({op:'subscribe',token,lang:'ru',channel:'whatsapp'})
 assert.match(subRes.url,/^https:\/\/wa\.me\/15551234567\?text=START%20[a-f0-9]{32}$/)
 const waSent=[]
 const waFetch=async(url,init)=>{waSent.push({url,body:JSON.parse(init.body)});return new Response(JSON.stringify({messages:[{id:'wamid.1'}]}),{status:200})}
 const startPayload={entry:[{changes:[{value:{messages:[{from:'79991112233',text:{body:subRes.command}}]}}]}]}
 const startRes=await whatsappBot(new Request('https://skyobs.fly/api/v1/whatsapp',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(startPayload)}),waEnv,waFetch,now)
 assert.equal(startRes.status,200)
 assert.equal(waSent.length,1)
 assert.equal(waSent[0].body.to,'79991112233')
 assert.match(waSent[0].body.text.body,/TK410/)
 assert.match(waSent[0].body.text.body,/STOP/)
 const stopPayload={entry:[{changes:[{value:{messages:[{from:'79991112233',text:{body:'STOP'}}]}}]}]}
 await whatsappBot(new Request('https://skyobs.fly/api/v1/whatsapp',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(stopPayload)}),waEnv,waFetch,now+60000)
 assert.equal(waSent.length,2)
 assert.match(waSent[1].body.text.body,/отключены|are off/i)
})

test('4.0.39 Wave 1A: multicolor tail logos stay original with clash badge and dark-red headers keep white text',async()=>{
 const {airlineBrand,analyzeCarrierLogoPixels,carrierMarkNeedsLightBadge}=await import('./agent.mjs')
 const fs=await import('node:fs')
 const cat=JSON.parse(fs.readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
 // QF408 red header & AA graphite header get crisp white foreground; VS is no longer knockout
 const qf=airlineBrand('QF408','Qantas',cat)
 assert.equal(qf.light,false)
 assert.equal(qf.foreground,'#ffffff')
 assert.equal(qf.knockout,false)
 const vs=airlineBrand('VS22','Virgin Atlantic',cat)
 assert.equal(vs.light,false)
 assert.equal(vs.foreground,'#ffffff')
 assert.equal(vs.knockout,false)
 // UA, AS, FJ use clean monochrome knockout (no white pill); QF/VS keep multicolor tail with white pill
 assert.equal(airlineBrand('UA10','United Airlines',cat).knockout,true)
 assert.equal(airlineBrand('AS22','Alaska Airlines',cat).knockout,true)
 assert.equal(airlineBrand('FJ810','Fiji Airways',cat).knockout,true)
 const aa=airlineBrand('AA100','American Airlines',cat)
 assert.equal(aa.light,false)
 assert.equal(aa.foreground,'#ffffff')
 // White kangaroo inside red Qantas tail -> not tintable, needs light badge on red header
 const qfPx=analyzeCarrierLogoPixels(64,64,(x,y)=>{
  if(x<14||x>50||y<12||y>52)return [0,0,0,0]
  if(x>=24&&x<=36&&y>=24&&y<=36)return [255,255,255,255]
  return [212,19,34,255]
 })
 assert.equal(qfPx.tintable,false)
 assert.equal(carrierMarkNeedsLightBadge(qfPx,qf.primary),true)
 assert.equal(carrierMarkNeedsLightBadge(qfPx,'#06245E'),false)
 // Monochrome navy logo on transparent canvas stays tintable
 const lhPx=analyzeCarrierLogoPixels(64,64,(x,y)=>x>=12&&x<=52&&y>=24&&y<=40?[5,22,77,255]:[0,0,0,0])
 assert.equal(lhPx.tintable,true)
 assert.equal(carrierMarkNeedsLightBadge(lhPx,'#05164D'),false)
})

test('auto poll persists the shared budget across providers, ticks and failed attempts',async()=>{
 const dep=Date.UTC(2026,11,23,15)
 for(const mode of ['oag','vf','both','both-two']){
  const both=mode.startsWith('both'),cap=mode==='both-two'?2:1
  const {call,env,db}=await fixture({OAG_KEY:mode==='vf'?'':'fixture',VARIFLIGHT_MCP_KEY:mode==='oag'?'':'fixture-offline',AUTO_POLL_DAILY_CAP:String(cap)})
  await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',departure:dep,arrival:dep+14400000,updated:dep-21600000}},dep-21600000)
  db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
  db.exec('UPDATE streams SET boarding_boost=1')
  const calls=[]
  for(const min of [60,40,20]){
   await runAutoPoll(env.AGENT_DB,env,dep-min*60000,async(url,init)=>{
    calls.push(init.body?JSON.parse(init.body).method:'oag')
    return new Response(null,{status:503})
   },async()=>true)
  }
  assert.deepEqual(calls,both&&cap===2?['oag','tools/call']:[mode==='vf'?'tools/call':'oag'])
  assert.equal(db.prepare('SELECT count FROM auto_poll_quota').get().count,cap)
  assert.equal(db.prepare('SELECT vf_polls FROM auto_poll').get().vf_polls,Number(calls.includes('tools/call')))
 }
})

test('boarding, departure, arrival and offline labels on all ten locales',async()=>{
 const {preFlightCountdown,liveWeatherWords,carrierMarkNeedsLightBadge}=await import('./agent.mjs')
 const {tr,SUPPORTED_LANGS}=await import('./i18n.mjs')
 const expected={"ru": ["До начала посадки", "До вылета", "До прилёта", "Без сети", "Сохранённый статус", "Нет ответа от источника", "Время расчётное", "Место"], "en": ["Until boarding starts", "Until departure", "Until arrival", "Offline", "Saved status", "No response from source", "Estimated time", "Seat"], "de": ["Bis zum Boardingbeginn", "Bis Abflug", "Bis Ankunft", "Offline", "Gespeicherter Status", "Keine Antwort der Datenquelle", "Geschätzte Zeit", "Sitzplatz"], "es": ["Hasta el inicio del embarque", "Hasta la salida", "Hasta la llegada", "Sin conexión", "Estado guardado", "La fuente no responde", "Hora estimada", "Asiento"], "hr": ["Do početka ukrcaja", "Do polijetanja", "Do dolaska", "Bez mreže", "Spremljeni status", "Izvor ne odgovara", "Procijenjeno vrijeme", "Sjedalo"], "bs": ["Do početka ukrcavanja", "Do polijetanja", "Do dolaska", "Bez mreže", "Sačuvani status", "Izvor ne odgovara", "Procijenjeno vrijeme", "Sjedište"], "sr-Latn": ["Do početka ukrcavanja", "Do poletanja", "Do dolaska", "Bez mreže", "Sačuvani status", "Izvor ne odgovara", "Procenjeno vreme", "Sedište"], "sr": ["До почетка укрцавања", "До полетања", "До доласка", "Без мреже", "Сачувани статус", "Извор не одговара", "Процењено време", "Седиште"], "cnr-Latn": ["Do početka ukrcavanja", "Do polijetanja", "Do dolaska", "Bez mreže", "Sačuvani status", "Izvor ne odgovara", "Procijenjeno vrijeme", "Sjedište"], "cnr-Cyrl": ["До почетка укрцавања", "До полијетања", "До доласка", "Без мреже", "Сачувани статус", "Извор не одговара", "Процијењено вријеме", "Сједиште"]}
 for(const lang of SUPPORTED_LANGS){
  const labels=expected[lang]
  assert.ok(preFlightCountdown(3600000,0,'',lang).startsWith('≈ '+labels[0]+' · '),lang)
  assert.ok(preFlightCountdown(3600000,0,'Boarding',lang).startsWith(labels[1]+' · '),lang)
  assert.equal(preFlightCountdown(0,1,'',lang),'')
  for(const i of [2,3,4])assert.equal(tr(expected.ru[i],expected.en[i],lang),labels[i])
  assert.match(liveWeatherWords('🌨️ Небольшой снег · -2°C',lang),/^[\p{L}].*-2°C/u)
 }
 assert.equal(carrierMarkNeedsLightBadge({hasOpaqueCorners:true},'#005DAA'),false)
})

test('previously shared SU 6xxx links display Rossiya and keep the marketing number',async()=>{
 const {forClient,showTracking,flightBrandCode,airlineBrand}=await import('./agent.mjs')
 const {SUPPORTED_LANGS}=await import('./i18n.mjs')
 const catalog={airports:{},airlines:{SU:'Aeroflot',FV:'Rossiya'}}
 for(const n of ['SU6000','su 06123','SU6999','SU-6999A','FV6123','AFL6123','SDM6123']){
  assert.equal(flightBrandCode(n),'FV')
  assert.deepEqual(airlineBrand(n,'Aeroflot',catalog),airlineBrand('FV6123','Rossiya',catalog))
 }
 for(const n of ['SU5999','SU7000','SU600','SU61234','SU60'])assert.equal(flightBrandCode(n),'SU')
 const shared=forClient({...card,number:'SU6123'},catalog)
 assert.equal(shared.airline,'Rossiya')
 assert.equal(shared.number,'SU6123')
 const prev=globalThis.document
 try{
  for(const lang of SUPPORTED_LANGS){
   const fields=[]
   const node=()=>({append(el){fields.push(el)},prepend(el){fields.push(el)},style:{setProperty(){}}})
   globalThis.document={createElement:node}
   showTracking(node(),{...shared,airline:'Aeroflot',operatingCarrier:'FV'},catalog,'',false,{lang,logos:false,map:false})
   const text=fields.map(e=>e.textContent).join(' ')
   assert.match(text,/SU6123/)
   assert.equal(text.split(lang==='ru'?'Россия':'Rossiya Airlines').length,2,lang)
   assert.doesNotMatch(text,/Aeroflot/)
  }
 }finally{globalThis.document=prev}
})

test('4.0.46: inspect exposes non-PII subscription flags and op=boost toggles autonomous alerts',async()=>{
 const {call,db}=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
 assert.equal((await call({op:'create',owner,token,code,card,boardingBoost:true})).status,200)
 const before=await call({op:'inspect',owner,token})
 assert.equal(before.status,200)
 assert.equal(before.subscribed,false)
 assert.equal(before.telegramSubscribed,false)
 assert.equal(before.whatsappSubscribed,false)
 assert.equal(before.autoNotify,true)
 assert.equal(before.chat,undefined)
 assert.equal(before.wa_phone,undefined)
 db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'999888')
 const after=await call({op:'inspect',owner,token})
 assert.equal(after.subscribed,true)
 assert.equal(after.telegramSubscribed,true)
 assert.equal(after.whatsappSubscribed,false)
 assert.equal(after.chat,undefined)
 const toggledOff=await call({op:'boost',owner,boardingBoost:false})
 assert.equal(toggledOff.status,200)
 assert.equal(toggledOff.boardingBoost,false)
 assert.equal((await call({op:'inspect',owner,token})).autoNotify,false)
 const toggledOn=await call({op:'boost',owner,boardingBoost:true})
 assert.equal(toggledOn.status,200)
 assert.equal(toggledOn.boardingBoost,true)
})

test('4.0.46: runAutoPoll drives subscribed flights autonomously via VariFlight MCP including +35m baggage belt, with 0 spend when unsubscribed',async()=>{
 const dep=Date.UTC(2026,11,23,15,0),arr=Date.UTC(2026,11,23,19,0)
 const {call,env,db}=await fixture({VARIFLIGHT_MCP_KEY:'vf_usr_test_autonomous_key_123456',AUTO_POLL_DAILY_CAP:'20'})
 const legCard={number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-5*3600000,status:'По расписанию'}
 assert.equal((await call({op:'create',owner,token,code,card:legCard,boardingBoost:true},dep-5*3600000)).status,200)
 let vfCalls=0
 const makeVf=(row)=>async(_url,init)=>{
  const body=JSON.parse(init.body)
  if(body.method==='initialize')return new Response(JSON.stringify({jsonrpc:'2.0',id:1,result:{}}),{status:200,headers:{'mcp-session-id':'sid-1','content-type':'application/json'}})
  vfCalls++
  return Response.json({jsonrpc:'2.0',id:1,result:{content:[{type:'text',text:JSON.stringify({data:[{
   FlightNo:'TK414',FlightDepcode:'VKO',FlightArrcode:'IST',
   FlightDeptimePlanDate:'2026-12-23 18:00:00',FlightArrtimePlanDate:'2026-12-23 22:00:00',
   ...row
  }]})}]}})
 }
 // 0 subscribers -> 0 VariFlight MCP queries!
 const rUnsub=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,makeVf({FlightState:'Schedule',BoardGate:'C9'}),async()=>true)
 assert.equal(rUnsub.polled,0)
 assert.equal(vfCalls,0)

 // Subscribe client -> full autonomous lifecycle via VariFlight MCP (no OAG_KEY!)
 db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(token),'777','ru')
 const sent=[]
 const fakeSend=async(_e,chat,text)=>{sent.push({chat,text});return true}

 // 1) T-2h: gate C9 appears -> alert sent
 const rGate=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,makeVf({FlightState:'Schedule',BoardGate:'C9'}),fakeSend)
 assert.equal(rGate.vfPolled,1)
 assert.equal(rGate.notified,1)
 assert.match(sent[0].text,/Выход: C9/)

 // 2) T-10m: actual departure -> takeoff alert sent
 const rDep=await runAutoPoll(env.AGENT_DB,env,dep-10*60000,makeVf({FlightState:'Take off',BoardGate:'C9',FlightDeptimeDate:'2026-12-23 18:02:00'}),fakeSend)
 assert.equal(rDep.vfPolled,1)
 assert.equal(rDep.notified,1)
 assert.match(sent[1].text,/вылетел в/)

 // 3) ETA-5m: landed without baggage yet -> arrival alert sent
 const rArr=await runAutoPoll(env.AGENT_DB,env,arr-5*60000,makeVf({FlightState:'Arrival',FlightDeptimeDate:'2026-12-23 18:02:00',FlightArrtimeDate:'2026-12-23 21:54:00'}),fakeSend)
 assert.equal(rArr.vfPolled,1)
 assert.equal(rArr.notified,1)
 assert.match(sent[2].text,/прибыл в/)

 // 4) arrActual + 15m: baggage belt appears -> baggage belt alert sent ONCE
 const rBelt=await runAutoPoll(env.AGENT_DB,env,arr+10*60000,makeVf({FlightState:'Arrival',FlightDeptimeDate:'2026-12-23 18:02:00',FlightArrtimeDate:'2026-12-23 21:54:00',BaggageID:'14'}),fakeSend)
 assert.equal(rBelt.vfPolled,1)
 assert.equal(rBelt.notified,1)
 assert.match(sent[3].text,/Багаж: лента 14/)

 // 5) arrActual + 25m: baggage belt already known -> 0 further queries
 const rDone=await runAutoPoll(env.AGENT_DB,env,arr+20*60000,makeVf({FlightState:'Arrival',BaggageID:'14'}),fakeSend)
 assert.equal(rDone.polled,0)
})

test('4.0.46: Pro concierge snapshot sanitizes PII and localizes cleanly in /track and Telegram T-5h brief across all 10 locales',async()=>{
 const {publicFlight,formatPre5hBriefText}=await import('./agent-api.mjs')
 const {showTracking,listActiveStreams}=await import('./agent.mjs')
 const {SUPPORTED_LANGS}=await import('./i18n.mjs')
 const {createPersonalClient}=await import('./api-client.mjs')

 const clean=publicFlight({
  ...card,
  concierge:{
   wifi:true,meal:true,onTimePct:87.6,avgDelayMin:14.2,
   airportOnTimePct:82,airportCancelled:3,
   inboundNumber:'tk 413',inboundFrom:'ist',inboundDelayMin:25,
   arrivalTip:'rain',tzShiftMin:180,
   pnr:'SECRET_PNR',evil:'<script>',
  }
 },now)
 assert.deepEqual(clean.concierge,{
  wifi:true,meal:true,onTimePct:88,avgDelayMin:14,
  airportOnTimePct:82,airportCancelled:3,
  inboundNumber:'TK413',inboundFrom:'IST',inboundDelayMin:25,
  arrivalTip:'rain',tzShiftMin:180,
 })

 const cat={airports:{CDG:['Paris','CDG','Europe/Paris'],IST:['Istanbul','IST','Europe/Istanbul']},airlines:{}}
 const prevDoc=globalThis.document
 try{
  for(const lang of SUPPORTED_LANGS){
   const fields=[]
   const node=()=>({append(el){fields.push(el)},prepend(el){fields.push(el)},style:{setProperty(){}}})
   globalThis.document={createElement:node}
   showTracking(node(),clean,cat,'Pro Agent',true,{lang,logos:false,map:false})
   const txt=fields.map(e=>e.textContent).join(' | ')
   assert.match(txt,/Wi-Fi/,lang)
   assert.match(txt,/88%/,lang)
   assert.match(txt,/TK413 \(IST\)/,lang)
   assert.match(txt,/\+3:00/,lang)
   if(!['ru','sr','cnr-Cyrl'].includes(lang)){
    assert.doesNotMatch(txt,/[А-Яа-яЁё]/,`no stray Cyrillic in ${lang}: ${txt}`)
   }
   const brief=formatPre5hBriefText(clean,lang)
   assert.match(brief,/Wi-Fi/,lang)
   assert.match(brief,/88%/,lang)
   assert.match(brief,/TK413 \(IST\)/,lang)
   assert.match(brief,/\+3:00/,lang)
   if(!['ru','sr','cnr-Cyrl'].includes(lang)){
    assert.doesNotMatch(brief,/[А-Яа-яЁё]/,`no stray Cyrillic in bot brief ${lang}: ${brief}`)
   }
  }
 }finally{globalThis.document=prevDoc}

 // listActiveStreams filters expired entries and sorts newest first
 const prevStore=globalThis.localStorage
 const storeMap=new Map([
  ['skyobs-stream-1/OLD/A/B/1',JSON.stringify({owner,links:[token],expires:now-1000,published:now-5000,previous:'{}'})],
  ['skyobs-stream-1/A1/CDG/IST/1',JSON.stringify({owner,links:[token],expires:now+86400000,published:now-2000,previous:'{"number":"A1"}'})],
  ['skyobs-stream-1/B2/VKO/IST/2',JSON.stringify({owner,links:[token,second],expires:now+86400000,published:now-500,previous:'{"number":"B2"}'})],
 ])
 globalThis.localStorage={
  get length(){return storeMap.size},
  key(i){return [...storeMap.keys()][i]??null},
  getItem(k){return storeMap.get(k)??null},
 }
 try{
  const list=listActiveStreams(now)
  assert.equal(list.length,2)
  assert.equal(list[0].card.number,'B2')
  assert.equal(list[1].card.number,'A1')
 }finally{globalThis.localStorage=prevStore}

 // createPersonalClient.peekInsight reads cached facts at 0 network calls
 let hits=0
 const c=createPersonalClient(async(_u,init)=>{
  hits++
  const b=JSON.parse(init.body)
  return Response.json({result:b.method==='tools/list'?{tools:[{name:'getFlightServiceProfile',inputSchema:{type:'object',properties:{fnum:{type:'string'}},required:['fnum']}}]}:{structuredContent:{hasWifi:true,hasMeal:false}}})
 },()=>now)
 c.replace('variflight_mcp','vf_usr_test_key_1234567890','direct')
 assert.equal(c.peekInsight('service',{number:'TK414',from:'VKO',to:'IST',date:'2026-12-23'}),null)
 await c.insight('service',{number:'TK414',from:'VKO',to:'IST',date:'2026-12-23'})
 const callsBeforePeek=hits
 assert.deepEqual(c.peekInsight('service',{number:'TK414',from:'VKO',to:'IST',date:'2026-12-23'}),{wifi:true,meal:false})
 assert.equal(hits,callsBeforePeek)
})

test('4.0.49 Codex audit fixes: raw status sanitization, boost off stops OAG+VF, expired WA 0 polls, OAG empty fallback, T-5h retry, leg/monthly caps',async()=>{
 const {publicFlight,formatPre5hBriefText,formatLiveCardText,sendPre5hBriefIfDue}=await import('./agent-api.mjs')
 const {showTracking}=await import('./agent.mjs')
 const {SUPPORTED_LANGS}=await import('./i18n.mjs')
 const now=Date.UTC(2026,11,23,12,0,0)
 const dep=Date.UTC(2026,11,23,15,0,0)
 const arr=dep+4*3600000

 // P0-02: unknown/foreign raw provider status never passes through publicFlight, /track showTracking, or Telegram
 const pub=publicFlight({number:'TK414',from:'VKO',to:'IST',departure:dep,arrival:arr,status:'示例状态'},now)
 assert.equal(pub.status,'Статус не получен')
 const prevDoc=globalThis.document
 try{
  for(const lang of SUPPORTED_LANGS){
   const fields=[]
   const node=()=>({append(el){fields.push(el)},prepend(el){fields.push(el)},style:{setProperty(){}}})
   globalThis.document={createElement:node}
   showTracking(node(),{...pub,status:'示例状态'},{airports:{},airlines:{}},'',false,{lang,logos:false,map:false})
   const cardText=fields.map(e=>e.textContent||'').join(' ')
   assert.doesNotMatch(cardText,/示例状态/,lang)
   assert.doesNotMatch(formatPre5hBriefText({...pub,status:'示例状态'},lang),/示例状态/,lang)
   assert.doesNotMatch(formatLiveCardText({...pub,status:'示例状态'},lang,now),/示例状态/,lang)
  }
 }finally{globalThis.document=prevDoc}

 // P1-03: turning off auto alerts stops BOTH OAG and VariFlight
 {
  const {call,env,db}=await fixture({OAG_KEY:'oag-secret',VARIFLIGHT_MCP_KEY:'vf_usr_1234567890123456',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000},boardingBoost:true},dep-6*3600000)
  db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
  const offRes=await call({op:'boost',owner,boardingBoost:false},dep-5*3600000)
  assert.equal(offRes.status,200)
  assert.equal(offRes.boardingBoost,false)
  let calls=0
  const r=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,async()=>{calls++;return Response.json({data:[]})},async()=>true)
  assert.equal(r.polled,0)
  assert.equal(calls,0)
 }

 // P1-04: expired WhatsApp window with no TG subscriber causes 0 polls & inspect reports false
 {
  const {call,env,db}=await fixture({VARIFLIGHT_MCP_KEY:'vf_usr_1234567890123456',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000},boardingBoost:true},dep-6*3600000)
  db.prepare('INSERT INTO notes(viewer,wa_phone,wa_window_until) VALUES(?,?,?)').run(await agentDigest(token),'38267111222',dep-3*3600000)
  const ins=await call({op:'inspect',owner,token,brief:true},dep-2*3600000)
  assert.equal(ins.whatsappSubscribed,false)
  assert.equal(ins.subscribed,false)
  assert.equal(ins.message,undefined)
  let calls=0
  const r=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,async()=>{calls++;return Response.json({result:{structuredContent:[]}})},async()=>true)
  assert.equal(r.polled,0)
  assert.equal(calls,0)
 }

 // P1-05: OAG HTTP 200 with empty data:[] falls back to VariFlight MCP
 {
  const {call,env,db}=await fixture({OAG_KEY:'oag-secret',VARIFLIGHT_MCP_KEY:'vf_usr_1234567890123456',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000},boardingBoost:true},dep-6*3600000)
  db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
  let oagHits=0,vfHits=0
  const r=await runAutoPoll(env.AGENT_DB,env,dep-2*3600000,async(url,init)=>{
   if(String(url).includes('api.oag.com')){oagHits++;return Response.json({data:[]})}
   vfHits++
   return Response.json({result:{structuredContent:[{FlightNo:'TK414',FlightDepcode:'VKO',FlightArrcode:'IST',FlightDeptimePlanDate:'2026-12-23 18:00:00',FlightArrtimePlanDate:'2026-12-23 22:00:00',FlightState:'Schedule',BoardGate:'B7'}]}})
  },async()=>true)
  assert.equal(oagHits,1)
  assert.ok(vfHits>=1)
  assert.equal(r.vfPolled,1)
 }

 // P1-02: AUTO_POLL_VF_LEG_CAP=1 caps at 1 (not 3), 0 disables VF, monthly cap respected
 {
  const {call,env,db}=await fixture({VARIFLIGHT_MCP_KEY:'vf_usr_1234567890123456',AUTO_POLL_VF_LEG_CAP:'1',AUTO_POLL_MONTHLY_CAP:'1',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  await call({op:'create',owner,token,code,card:{number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000},boardingBoost:true},dep-6*3600000)
  db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
  let vfHits=0
  const fakeVf=async()=>{vfHits++;return Response.json({result:{structuredContent:[{FlightNo:'TK414',FlightDepcode:'VKO',FlightArrcode:'IST',FlightDeptimePlanDate:'2026-12-23 18:00:00',FlightArrtimePlanDate:'2026-12-23 22:00:00',FlightState:'Schedule'}]}})}
  await runAutoPoll(env.AGENT_DB,env,dep-120*60000,fakeVf,async()=>true)
  await runAutoPoll(env.AGENT_DB,env,dep-60*60000,fakeVf,async()=>true)
  await runAutoPoll(env.AGENT_DB,env,dep-30*60000,fakeVf,async()=>true)
  assert.equal(vfHits,1)
 }

 // P1-06: failed T-5h brief retries after 60s backoff and succeeds
 {
  const {call,env,db}=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  const legCard={number:'TK414',from:'VKO',to:'IST',zone:'Europe/Moscow',destinationZone:'Europe/Istanbul',departure:dep,arrival:arr,updated:dep-6*3600000}
  await call({op:'create',owner,token,code,card:legCard,boardingBoost:true},dep-6*3600000)
  db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'555')
  const ownerHash=await agentDigest(owner)
  const sentFail=await sendPre5hBriefIfDue(env.AGENT_DB,ownerHash,[legCard],env,dep-4*3600000,async()=>false)
  assert.equal(sentFail,0)
  // Retry after 65s succeeds!
  const sentOk=await sendPre5hBriefIfDue(env.AGENT_DB,ownerHash,[legCard],env,dep-4*3600000+65000,async()=>true)
  assert.equal(sentOk,1)
  // Subsequent run does not duplicate
  const sentAgain=await sendPre5hBriefIfDue(env.AGENT_DB,ownerHash,[legCard],env,dep-4*3600000+130000,async()=>true)
  assert.equal(sentAgain,0)
 }
})

test('4.0.51: strict monotonic flight-flow stage lock across Web mergeFacts, server autoPoll cross-check, and all 10 locales',async()=>{
 const {mergeFacts,flightStageRank}=await import('./normalize.mjs')
 const {SUPPORTED_LANGS,tr,translateText}=await import('./i18n.mjs')
 const dep=Date.UTC(2027,0,1,16,30),arr=Date.UTC(2027,0,1,17,25)

 // 1) Stage rank monotonicity in mergeFacts (intermediate + airborne + arrived + radar)
 assert.ok(flightStageRank('По расписанию')<flightStageRank('Регистрация'))
 assert.ok(flightStageRank('Регистрация')<flightStageRank('Посадка'))
 assert.ok(flightStageRank('Посадка')<flightStageRank('Выход закрыт'))
 assert.ok(flightStageRank('Выход закрыт')<flightStageRank('Отход от гейта'))
 assert.ok(flightStageRank('Отход от гейта')<flightStageRank('В полёте'))
 assert.ok(flightStageRank('В полёте')<flightStageRank('Заход на посадку'))
 assert.ok(flightStageRank('Заход на посадку')<flightStageRank('Приземлился'))
 assert.ok(flightStageRank('Приземлился')<flightStageRank('У гейта'))

 const gateClosed={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Выход закрыт',source:'OAG',updated:dep-10*60000}
 const regressBoarding=mergeFacts(gateClosed,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Посадка',source:'AeroDataBox',updated:dep-5*60000})
 assert.equal(regressBoarding.status,'Выход закрыт')
 assert.equal(regressBoarding.statusConflict?.rejectedSource,'AeroDataBox')
 assert.equal(regressBoarding.statusConflict?.kept,'Выход закрыт')

 // >=20m pre-departure reschedule clears conflict and allows Delayed
 const rescheduled=mergeFacts(regressBoarding,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Задержан',dep:{time:dep+30*60000,actual:false},source:'OAG',updated:dep-4*60000})
 assert.equal(rescheduled.status,'Задержан')
 assert.equal(rescheduled.statusConflict,undefined)

 // Confirmed airborne (even without dep.actual, e.g. from ADS-B radar) cannot roll back to Boarding/Scheduled
 const radarAirborne={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'В полёте',airborne:true,onGround:false,altitudeM:4500,source:'VariFlight MCP',updated:dep+10*60000}
 const regressPre=mergeFacts(radarAirborne,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Посадка',source:'VariFlight MCP',updated:dep+12*60000})
 assert.equal(regressPre.status,'В полёте')
 assert.equal(regressPre.statusConflict?.rejected,'Посадка')

 // Confirmed landed cannot be rolled back even by lagging Cancelled/Diverted
 const landed={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Приземлился',arr:{time:arr,actual:true},baggage:'2',source:'OAG',updated:arr+60000}
 const staleCancel=mergeFacts(landed,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Отменён',source:'AeroDataBox',updated:arr+120000})
 assert.equal(staleCancel.status,'Приземлился')
 assert.equal(staleCancel.baggage,'2')

 // 2) Server autoPoll blocks OAG rollback (even without depActual) and triggers bounded VariFlight MCP cross-check
 const {call,env,db}=await fixture({OAG_KEY:'oag-key',VARIFLIGHT_MCP_KEY:'vf_usr_1234567890123456',AUTO_POLL_VF_LEG_CAP:'6',BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
 const inFlightCard={number:'JU664',from:'BEG',to:'TGD',zone:'Europe/Belgrade',destinationZone:'Europe/Podgorica',departure:dep,arrival:arr,status:'В полёте',updated:dep+5*60000}
 await call({op:'create',owner,token,code,card:inFlightCard,boardingBoost:true},dep+5*60000)
 db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest(token),'777')
 let oagHits=0,vfHits=0
 const fakeFetch=async(url)=>{
  if(String(url).includes('api.oag.com')){
   oagHits++
   return Response.json({data:[{carrier:{iata:'JU'},flightNumber:'664',departure:{airport:{iata:'BEG'},date:{local:'2027-01-01'},scheduledTime:{utc:'2027-01-01T16:30:00Z'}},arrival:{airport:{iata:'TGD'},scheduledTime:{utc:'2027-01-01T17:25:00Z'}},statusDetails:[{state:'Scheduled'}]}]})
  }
  vfHits++
  return Response.json({result:{structuredContent:{kind:'list',items:[{FlightNo:'JU664',FlightDepcode:'BEG',FlightArrcode:'TGD',FlightDeptimePlanDate:'2027-01-01 17:30:00',FlightArrtimePlanDate:'2027-01-01 18:25:00',FlightState:'Arrival',FlightArrtimeDate:'2027-01-01 18:22:00'}]}}})
 }
 // Poll inside pre-dep/fallback window? Wait: leg has no depActual so autoPollIntervalForLeg runs pre-dep poll up to +6h past dep!
 await runAutoPoll(env.AGENT_DB,env,dep+30*60000,fakeFetch,async()=>true)
 assert.equal(oagHits,1)
 assert.equal(vfHits,1,'OAG stage rollback conflict triggers 1 bounded VariFlight MCP cross-check')
 const stored=JSON.parse(db.prepare('SELECT card FROM streams').get().card)
 assert.notEqual(stored.status,'По расписанию','OAG cannot roll back confirmed In Flight status')
 assert.ok(/Приземлился|Прибыл|В полёте/.test(stored.status))

 // 3) All 10 locales translate the 2 new conflict strings cleanly via both tr() and translateText()
 const samples=[
  ['Подтверждённый этап рейса сохранён — более ранний статус другого источника не откатывает рейс и запускает перепроверку.','Confirmed flight stage kept — an earlier status from another source won’t roll the flight back and triggers a cross-check.'],
  ['Конфликт источников — сохранён подтверждённый этап, выполнена перепроверка.','Source conflict — confirmed stage kept, cross-check completed.'],
 ]
 for(const lang of SUPPORTED_LANGS){
  for(const [ru,en] of samples){
   const out=tr(ru,en,lang)
   const domOut=translateText(ru,lang)
   assert.equal(out,domOut,`tr/translateText mismatch in ${lang}`)
   assert.ok(out&&out.length>10,`missing translation in ${lang}`)
   if(lang!=='ru')assert.notEqual(out,ru,`untranslated Russian in ${lang}`)
   if(lang!=='ru'&&lang!=='en')assert.notEqual(out,en,`fell back to English in ${lang}`)
  }
 }
})

test('4.0.52: stabilization fixes P1-01..P1-06, P2-01..P2-05, P3-02 across all 10 locales',async()=>{
 const {mergeFacts,confirmedStageRank}=await import('./normalize.mjs')
 const {applySkyPosition}=await import('./live-extras.mjs')
 const {publicFlight,formatPre5hBriefText,formatLiveCardText,sendPre5hBriefIfDue}=await import('./agent-api.mjs')
 const {sanitizePublicWeather}=await import('./terms.mjs')
 const {sanitizeTripCardLabel,hasValidTripDocSignature}=await import('./trip-events.mjs')
 const {skyLinkTitle}=await import('./airport-zones.mjs')
 const {vfAllFields}=await import('./personal-api.mjs')
 const {default:workerApp}=await import('./gateway.mjs')
 const {SUPPORTED_LANGS}=await import('./i18n.mjs')
 const dep=Date.UTC(2027,0,1,16,30),arr=Date.UTC(2027,0,1,17,25)

 // P1-01: Diversion clears stale terminal & baggage even when incoming omits those fields
 const inFlight={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'В полёте',terminal:'T',baggage:'4',source:'OAG',updated:dep+10*60000}
 const diverted=mergeFacts(inFlight,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Изменён маршрут',source:'OAG',updated:dep+20*60000})
 assert.equal(diverted.status,'Изменён маршрут')
 assert.equal(diverted.terminal,'')
 assert.equal(diverted.baggage,'')
 assert.equal(diverted.arr,undefined)

 // P1-01 reverse: Rejected post-arrival cancel with X/7 must NOT overwrite confirmed terminal/baggage
 const arrived={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Приземлился',arr:{time:arr,actual:true},terminal:'T',baggage:'4',source:'OAG',updated:arr+60000}
 const badCancel=mergeFacts(arrived,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Отменён',terminal:'X',baggage:'7',source:'AeroDataBox',updated:arr+120000})
 assert.equal(badCancel.status,'Приземлился')
 assert.equal(badCancel.terminal,'T')
 assert.equal(badCancel.baggage,'4')
 assert.equal(badCancel.statusConflict?.rejected,'Отменён')

 // P1-02: onGround=false + altitudeM=500 without explicit airborne flag blocks Boarding regression; applySkyPosition sets airborne=true
 const radarAltOnly={number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'По расписанию',onGround:false,altitudeM:500,signal:dep+10*60000,source:'OAG',updated:dep+10*60000}
 assert.ok(confirmedStageRank(radarAltOnly,dep+12*60000)>=5)
 const blockedBoarding=mergeFacts(radarAltOnly,{number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,status:'Посадка',source:'AeroDataBox',updated:dep+12*60000})
 assert.equal(blockedBoarding.status,'В полёте')
 assert.equal(blockedBoarding.statusConflict?.rejected,'Посадка')
 const positioned=applySkyPosition({number:'JU664'},{hex:'4ca123',lat:44.8,lon:20.3,onGround:false,altitudeM:500,speedKmh:140,fetchedAt:dep+10*60000,approx:false,source:'ADSB'})
 assert.equal(positioned.airborne,true)

 // P1-03: Concurrent sendPre5hBriefIfDue sends exactly 1 brief per subscriber (2 total, not 4)
 {
  const {call,env,db}=await fixture({BOT_TOKEN:'123456:fake',HOOK_SECRET:'hook-secret',BOT_USERNAME:'SkyObsTestBot'})
  const tNow=dep-4*3600000
  const tok2='d'.repeat(64)
  const preCard={number:'JU664',from:'BEG',to:'TGD',zone:'Europe/Belgrade',destinationZone:'Europe/Podgorica',departure:dep,arrival:arr,status:'По расписанию',updated:tNow}
  await call({op:'create',owner,token,code,card:preCard},tNow)
  await call({op:'add',owner,token:tok2},tNow)
  db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(token),'101','ru')
  db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(tok2),'202','en')
  const sentChats=[]
  const slowSend=async(_e,chat)=>{await new Promise(r=>setTimeout(r,25));sentChats.push(String(chat));return true}
  const ownerHash=await agentDigest(owner)
  const [n1,n2]=await Promise.all([
   sendPre5hBriefIfDue(env.AGENT_DB,ownerHash,[preCard],env,tNow,slowSend),
   sendPre5hBriefIfDue(env.AGENT_DB,ownerHash,[preCard],env,tNow,slowSend),
  ])
  assert.equal(n1+n2,2,'concurrent T-5h runs must not duplicate messages')
  assert.deepEqual(sentChats.sort(),['101','202'])
 }

 // P1-05: When CRON_SECRET is configured, HOOK_SECRET is rejected with 403 on /api/v1/auto-poll
 {
  const envSplit={CRON_SECRET:'cron-only-secret',HOOK_SECRET:'hook-only-secret'}
  const noHdr=await workerApp.fetch(new Request('https://skyobs.fly/api/v1/auto-poll',{method:'POST'}),envSplit)
  assert.equal(noHdr.status,403)
  const withHook=await workerApp.fetch(new Request('https://skyobs.fly/api/v1/auto-poll',{method:'POST',headers:{'X-SkyObs-Cron-Secret':'hook-only-secret'}}),envSplit)
  assert.equal(withHook.status,403,'HOOK_SECRET must be rejected when CRON_SECRET is set')
  const withCron=await workerApp.fetch(new Request('https://skyobs.fly/api/v1/auto-poll',{method:'POST',headers:{'X-SkyObs-Cron-Secret':'cron-only-secret'}}),envSplit)
  assert.equal(withCron.status,503,'CRON_SECRET authenticates and reaches storage check')
 }

 // P1-06: Astral Unicode digits (U+1D7D8..U+1D7DF) and digits beyond char 24 are rejected
 const astralPan='\u{1D7D8}\u{1D7D9}\u{1D7DA}\u{1D7DB}\u{1D7DC}\u{1D7DD}\u{1D7DE}\u{1D7DF}'
 assert.equal(sanitizeTripCardLabel(astralPan),null)
 assert.equal(sanitizeTripCardLabel('My Travel Corporate Card 12345678'),null)
 assert.equal(sanitizeTripCardLabel('Visa ••1234'), 'Visa ••1234')

 // P2-01: Raw provider weather text never leaks into publicFlight or Telegram on any of 10 locales
 assert.equal(sanitizePublicWeather('示例天气'),'')
 assert.equal(sanitizePublicWeather('⛅ 18 °C Переменная облачность 4 м/с'),'⛅ 18 °C Переменная облачность 4 м/с')
 assert.equal(sanitizePublicWeather('15 °C 示例天气 3 м/с'),'15 °C 3 м/с')
 const cleanedLeg=publicFlight({number:'JU664',from:'BEG',to:'TGD',departure:dep,arrival:arr,updated:dep-3600000,status:'По расписанию',originWeather:'示例天气',destinationWeather:'🌧 12 °C Умеренный дождь 5 м/с'},dep-3600000)
 assert.equal(cleanedLeg.originWeather,undefined)
 assert.equal(cleanedLeg.destinationWeather,'🌧 12 °C Умеренный дождь 5 м/с')
 const poisonedLegacy={...cleanedLeg,originWeather:'示例天气'}
 for(const lang of SUPPORTED_LANGS){
  assert.ok(!formatPre5hBriefText(poisonedLegacy,lang).includes('示例天气'),`raw weather leaked in pre5h (${lang})`)
  assert.ok(!formatLiveCardText(poisonedLegacy,lang,dep-3600000).includes('示例天气'),`raw weather leaked in live card (${lang})`)
 }

 // P2-02: SkyLink Belgrade Airport parity + multi-airport rejection
 assert.equal(skyLinkTitle('Belgrade Airport'),'BEG')
 assert.equal(skyLinkTitle('Saint Petersburg Pulkovo Airport'),'LED')
 assert.equal(skyLinkTitle('Moscow Sheremetyevo International Airport'),'SVO')
 assert.equal(skyLinkTitle('Yuzhno-Sakhalinsk Khomutovo Airport'),'UUS')
 for(const amb of ['Moscow','Moscow Airport','Saint Petersburg','Saint Petersburg Airport','London','London Airport','New York','New York Airport','Paris','Paris Airport']){
  assert.equal(skyLinkTitle(amb),null,`expected ambiguous ${amb} to return null`)
 }

 // P2-04: Full 8-byte PNG signature + IHDR bounds validation
 assert.equal(hasValidTripDocSignature(new Uint8Array([0x89,0x50,0x4e,0x47,0,0,0,0]),'a.png','image/png'),false)
 const validPng24=new Uint8Array([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a, 0,0,0,13, 0x49,0x48,0x44,0x52, 0,0,0,100, 0,0,0,80])
 assert.equal(hasValidTripDocSignature(validPng24,'a.png','image/png'),true)
 const zeroDimPng=new Uint8Array([0x89,0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a, 0,0,0,13, 0x49,0x48,0x44,0x52, 0,0,0,0, 0,0,0,80])
 assert.equal(hasValidTripDocSignature(zeroDimPng,'a.png','image/png'),false)

 // P3-02: MCP compact base-36 field encoding uniqueness & headroom guard
 assert.equal(new Set(vfAllFields).size,vfAllFields.length,'vfAllFields entries must be unique')
 assert.ok(vfAllFields.length<=36,`vfAllFields (${vfAllFields.length}) exceeds single base-36 digit limit (36)`)
})
