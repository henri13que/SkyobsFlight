import test from 'node:test'
import assert from 'node:assert/strict'
import {createPersonalClient,insightText,formatMcpCatalogReport,vfMcpBudget,setVfMcpBudget} from './api-client.mjs'
import {readFileSync} from 'node:fs'

const provider='variflight_mcp',sample={number:'TK2',date:'2026-12-31',from:'JFK',to:'IST'}
const tool=(name,key)=>({name,inputSchema:{type:'object',properties:{[key]:{type:'string'}},required:[key]}})
const tools=[tool('getFlightServiceProfile','fnum'),tool('flightAnalyze','flightNumber'),tool('getAirportOperationOverview','local'),tool('getAirportWeatherBriefing','airportCode')]
const key='x'.repeat(20)
test('MCP only runs explicit allowlisted actions, coalesces and expires by target',async()=>{
 let now=0
 const calls=[]
 const c=createPersonalClient(async(url,init)=>{
   const body=JSON.parse(init.body)
   calls.push(body)
   return Response.json({result:body.method==='tools/list'?{tools}:{structuredContent:{hasWifi:true,onTimeRate:0.84,visibilityMeters:1000,cancelCount:0,secret:'ignore'}}})
 },()=>now)
 c.replace(provider,key,'direct')
 const run=()=>c.insight('service',sample)
 const [a,b]=await Promise.all([run(),run()])
 assert.deepEqual(a.data?.facts,{wifi:true})
 assert.equal(b.cached,true)
 assert.equal(calls.length,2)
 assert.deepEqual(calls[1].params.arguments,{fnum:'TK2'})
 assert.deepEqual((await c.insight('punctual',sample)).data.facts,{rate:84})
 assert.deepEqual((await c.insight('operations',{station:'IST'})).data.facts,{cancel:0,rate:84})
 assert.deepEqual((await c.insight('brief',{station:'IST'})).data.facts,{visibility:1000})
 now+=1800000
 await c.insight('operations',{station:'IST'})
 assert.equal(calls.length,6)
 assert.equal((await run()).cached,true)
 now=86400000
 await run()
 assert.equal(calls.length,8)
 c.replace(provider,key+'z','direct')
 await run()
 assert.equal(calls.length,10)
})
test('MCP rejects missing permissions and unknown arguments without paid fallback',async()=>{
 for(const status of [401,403,429,200]){
   let n=0
   const payload=status===200?{result:{tools:[tool('getFlightServiceProfile','passenger')]}}:{error:{message:'invalid session'}}
   const c=createPersonalClient(async()=>{n++;return Response.json(payload,{status})})
   c.replace(provider,key,'direct')
   await c.insight('service',sample)
   await c.insight('service',sample)
   assert.equal(n,1)
 }
})
test('MCP insight completes cold Streamable HTTP Mcp-Session-Id handshake once',async()=>{
 const methods=[]
 let sid=''
 const c=createPersonalClient(async(url,init)=>{
   const body=JSON.parse(init.body)
   methods.push(body.method)
   if(body.method==='initialize'){
     sid='sess-cold-1'
     return new Response(JSON.stringify({jsonrpc:'2.0',id:1,result:{protocolVersion:'2025-03-26'}}),{status:200,headers:{'Content-Type':'application/json','Mcp-Session-Id':sid}})
   }
   if(init.headers['Mcp-Session-Id']!==sid){
     return Response.json({jsonrpc:'2.0',id:1,error:{code:-32000,message:'Missing session — initialize first'}},{status:400})
   }
   return Response.json({jsonrpc:'2.0',id:1,result:body.method==='tools/list'?{tools}:{structuredContent:{hasWifi:true}}})
 })
 c.replace(provider,key+'cold','direct')
 const res=await c.insight('service',sample)
 assert.deepEqual(res.data?.facts,{wifi:true})
 assert.ok(methods.includes('initialize'))
 assert.equal(methods.filter(m=>m==='initialize').length,1)
})
test('10 locales match Android and Web labels',()=>{
 const en=insightText('en')
 for(const lang of ['de','es','bs','hr','cnr-Latn','cnr-Cyrl','sr','sr-Latn']){
   const dict=JSON.parse(readFileSync(new URL('../app/src/main/resources/i18n/tr-'+lang+'.json',import.meta.url)))
   for(const [id,label] of Object.entries(insightText(lang)))if(id!=='wifi')assert.equal(label,dict[en[id]],lang+' '+id)
 }
 assert.equal(insightText('ru').service,'Услуги на борту')
 assert.equal(en.service,'Onboard services')
})

import {windowEvent,underYear,profileSamples,flightDataGaps} from './live-extras.mjs'
test('estimated sunrise, unknown coordinates and exact first flight',()=>{
  const start=Date.parse('2026-03-21T02:00Z'),end=start+28800000
  assert.equal(windowEvent(start,end,[,,,0,0],[,,,0,10]).rising,true)
  assert.equal(windowEvent(start,end,null,null),null)
  assert.equal(underYear('2026',start),false)
  assert.equal(underYear('2025-03-21',start),false)
  assert.equal(underYear('2025-03-22',start),true)
})
test('ADS-B measurements: no estimate, descent, gap, reassignment, bounded history',()=>{
  const fix={hex:'abc123',fetchedAt:1000,altitudeM:9300,speedKmh:700,lat:10,lon:12}
  assert.deepEqual(profileSamples({},{...fix,approx:true}),[])
  let skyPath=profileSamples({},fix)
  assert.equal(skyPath.length,1)
  skyPath=profileSamples({skyPath},{...fix,fetchedAt:2000,altitudeM:9200})
  assert.deepEqual(skyPath.map(p=>p.altitudeM),[9300,9200])
  assert.equal(profileSamples({skyPath},{...fix,fetchedAt:900000}).at(-1).gap,true)
  assert.equal(profileSamples({skyPath},{...fix,fetchedAt:3000,lat:60}).at(-1).gap,true)
  assert.equal(profileSamples({skyPath},{...fix,fetchedAt:3000,hex:'aaaaaa'}).length,1)
  for(let i=3;i<300;i++)skyPath=profileSamples({skyPath},{...fix,fetchedAt:i*1000})
  assert.equal(skyPath.length,256)
})

import {fetchAuroraChance,northernNight} from './live-extras.mjs'
test('NOAA: dark northern segment, bounded refresh and stale report',async()=>{
  assert.equal(northernNight(Date.parse('2026-12-20T00:00Z'),66,0),true)
  assert.equal(northernNight(Date.parse('2026-06-20T12:00Z'),66,0),false)
  let calls=0
  const fetcher=async()=>{calls++;return Response.json({'Forecast Time':new Date().toISOString(),coordinates:[[0,66,35]]})}
  assert.deepEqual(await Promise.all([fetchAuroraChance(66,0,fetcher),fetchAuroraChance(66,0,fetcher)]),[35,35])
  assert.equal(calls,1)
  assert.equal(await fetchAuroraChance(66,0,async()=>Response.json({coordinates:[[0,66,35]]})),null)
})

import {tr} from './i18n.mjs'
test('travel hints, units and aircraft captions match Android for every locale',()=>{
  const ru=["Возьмите дождевик","Возьмите тёплую одежду","Выберите одежду полегче","Возьмите ветровку","Прогноз к прилёту","Порывы (м/с)","Восход","Закат","Слева","Справа","Разница во времени к прилёту","Высота (м)","Скорость (км/ч)","Прибывающий борт","Самолёту меньше года","Снег","Дождь","Возможно северное сияние","Профиль полёта","Вид из иллюминатора","Расчётный маршрут","Статус и поиск рейсов","Сервис и пунктуальность","Ротация борта и спецливреи","Табло, сводки и памятки аэропортов","Траектория и маршруты","План Б: замены, цены и поезда","Проверить доступные инструменты MCP","Не удалось получить каталог инструментов MCP. Проверьте ключ и лимит."]
  const en=["Bring a raincoat","Pack a warm layer","Dress for warmer weather","Bring a windbreaker","Arrival forecast","Gusts (m/s)","Sunrise","Sunset","Left side","Right side","Time difference at arrival","Altitude (m)","Speed (km/h)","Inbound aircraft","Aircraft under one year old","Snow","Rain","Possible aurora","Flight profile","From the window","Estimated route","Flight status & search","Service & punctuality","Aircraft rotation & special liveries","Airport boards, ops & guides","Flight tracks & routes","Plan B: alternatives, fares & trains","Check available MCP tools","Could not load MCP tool catalog. Check your key and quota."]
  for(const lang of ['ru','en','de','es','hr','bs','sr-Latn','sr','cnr-Latn','cnr-Cyrl']){
    const dict=['ru','en'].includes(lang)?null:JSON.parse(readFileSync(new URL('../app/src/main/resources/i18n/tr-'+lang+'.json',import.meta.url)))
    en.forEach((key,i)=>{
      const expected=lang==='ru'?ru[i]:lang==='en'?key:dict[key]
      assert.ok(expected,lang+' '+key)
      assert.equal(tr(ru[i],key,lang),expected,lang+' '+key)
    })
  }
})

test('4.0.45 Phase 0: field time windows, MCP catalog allowlist, shared 24h cache and 5000 budget',async()=>{
  const now=Date.parse('2026-12-23T10:00:00Z')
  const distant=flightDataGaps({status:'По расписанию',updated:now-7200000,departure:now+96*3600000,arrival:now+100*3600000},now)
  assert.equal(distant.any,false)
  const knownHex=flightDataGaps({status:'По расписанию',updated:now-60000,hex:'4ba9c1',departure:now+6*3600000,arrival:now+10*3600000},now)
  assert.equal(knownHex.needsGate,false)
  assert.equal(knownHex.needsAircraft,false)
  assert.equal(knownHex.needsLive,false)
  const landed=flightDataGaps({status:'Приземлился',arr:{actual:true,time:now-600000},departure:now-18000000,arrival:now-600000},now)
  assert.equal(landed.needsBaggage,true)
  assert.equal(flightDataGaps({status:'Приземлился',arr:{actual:true,time:now-2400000},departure:now-18000000,arrival:now-2400000},now).needsBaggage,false)

  const mem=new Map()
  const store={getItem:k=>mem.get(k)??null,setItem:(k,v)=>mem.set(k,String(v))}
  setVfMcpBudget(5000,12,now,store)
  assert.equal(vfMcpBudget(now,store).limit,5000)
  let listCalls=0
  const c=createPersonalClient(async(url,init)=>{
    const body=JSON.parse(init.body)
    if(body.method==='tools/list'){
      listCalls++
      return Response.json({result:{tools:[...tools,tool('getAircraftRotation','fnum'),tool('flight_order_pay','id'),tool('queryUserFutureTrip','id')]}})
    }
    return Response.json({result:{structuredContent:{hasWifi:true}}})
  },()=>now,store)
  c.replace(provider,key+'cat','direct')
  const cat=await c.mcpCatalog()
  assert.equal(cat.data.catalog.total,7)
  assert.ok(!cat.data.catalog.tools.includes('flight_order_pay'))
  assert.ok(cat.data.catalog.tools.includes('getAircraftRotation'))
  const ins=await c.insight('service',sample)
  assert.deepEqual(ins.data.facts,{wifi:true})
  assert.equal(listCalls,1)
  assert.equal(vfMcpBudget(now,store).used,14)
  for(const lang of ['ru','en','de','es','hr','bs','sr-Latn','sr','cnr-Latn','cnr-Cyrl']){
    const txt=formatMcpCatalogReport(cat.data.catalog,lang)
    assert.ok(txt.includes('5')&&txt.includes('7'),lang)
  }
})
