import test from 'node:test'
import assert from 'node:assert/strict'
import {createPersonalClient,insightText,insightStatusLabel,formatPlanBClientMessage,formatMcpCatalogReport,vfMcpBudget,setVfMcpBudget} from './api-client.mjs'
import {sanitizeHttpsGuideUrl} from './personal-api.mjs'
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

test('4.0.48 Phase 3: MCP Power Pack (track fallback, Plan B recovery, rotation fallback, airport strategy, security & 10 locales)',async()=>{
  let now=10000
  const called=[]
  const trackPoints=Array.from({length:200},(_,i)=>({lat:40.6+i*0.01,lon:-73.7+i*0.5,altFt:30000+i*20,speedKt:480,time:`2027-03-10 12:${String(i%60).padStart(2,'0')}`}))
  const phase3Tools=[
    {name:'getFlightTrackLine',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'}},required:['fnum']}},
    {name:'getFlightList',inputSchema:{type:'object',properties:{dep:{type:'string'},arr:{type:'string'},date:{type:'string'}},required:['dep','arr']}},
    {name:'getFlightByAircraftNumber',inputSchema:{type:'object',properties:{aircraftNumber:{type:'string'},date:{type:'string'}},required:['aircraftNumber']}},
    {name:'getAirportStrategy',inputSchema:{type:'object',properties:{airportCode:{type:'string'}},required:['airportCode']}},
    {name:'flight_order_pay',inputSchema:{type:'object',properties:{}}},
  ]
  const c=createPersonalClient(async(url,init)=>{
    const body=JSON.parse(init.body)
    if(body.method==='tools/list')return Response.json({result:{tools:phase3Tools}})
    const name=body.params.name
    called.push({name,args:body.params.arguments})
    if(name==='getFlightTrackLine')return Response.json({result:{structuredContent:{points:[{lat:0,lon:0},{lat:999,lon:10},...trackPoints]}}})
    if(name==='getFlightList')return Response.json({result:{structuredContent:{list:[
      {FlightNo:'TK2',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 18:00',FlightState:'Cancel'},
      {FlightNo:'TK12',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 20:15',FlightArrtimePlanDate:'2027-03-11 13:05',FlightState:'Schedule'},
      {FlightNo:'DL72',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 19:00',FlightArrtimePlanDate:'2027-03-11 11:45',FlightState:'Delay'},
      {FlightNo:'UA99',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 21:00',FlightState:'Cancel'},
    ]}}})
    if(name==='getFlightByAircraftNumber')return Response.json({result:{structuredContent:{list:[
      {FlightNo:'TK1',FlightDepcode:'IST',FlightArrcode:'JFK',FlightDeptimePlanDate:'2027-03-10 08:30',FlightArrtimePlanDate:'2027-03-10 12:15',FlightState:'Arrival',AircraftNumber:'TC-LGA'},
      {FlightNo:'TK2',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 18:00',FlightArrtimePlanDate:'2027-03-11 10:45',FlightState:'Schedule',AircraftNumber:'TC-LGA'},
    ]}}})
    if(name==='getAirportStrategy')return Response.json({result:{structuredContent:{summary:'<b>Terminal 1</b> metro M11 runs every 20 min.\n<script>alert(1)</script>',url:'javascript:alert(1)',guideUrl:'https://www.istairport.com/en/airport/airport-transportation'}}})
    return Response.json({result:{structuredContent:{}}})
  },()=>now)
  c.replace(provider,key+'p3','direct')
  const params={number:'TK2',from:'JFK',to:'IST',date:'2027-03-10',reg:'TC-LGA',disrupted:true}

  // Track fallback + downsampling + 5m cache
  const trk=await c.insight('track',params)
  assert.equal(called.at(-1).name,'getFlightTrackLine')
  assert.equal(trk.data.track.points.length,120)
  assert.equal(trk.data.track.totalPoints,200)
  assert.ok(trk.data.track.maxAltitudeM>10000)
  assert.ok(trk.data.track.maxSpeedKmh>=880&&trk.data.track.maxSpeedKmh<=900)
  assert.equal((await c.insight('track',params)).cached,true)
  now+=300000
  await c.insight('track',params)
  assert.equal(called.filter(x=>x.name==='getFlightTrackLine').length,2)

  // Plan B recovery (excludes TK2 & cancelled UA99, sorted)
  const pb=await c.insight('plan_b',params)
  assert.equal(called.at(-1).name,'getFlightList')
  assert.deepEqual(pb.data.flights.map(f=>f.number),['DL72','TK12'])
  assert.deepEqual(pb.data.flights.map(f=>f.statusKey),['delayed','scheduled'])

  // Rotation fallback via registration
  const rot=await c.insight('rotation',params)
  assert.equal(called.at(-1).name,'getFlightByAircraftNumber')
  assert.deepEqual(rot.data.flights.map(f=>f.number),['TK1','TK2'])
  assert.equal(rot.data.flights[0].registration,'TC-LGA')

  // Airport strategy HTML strip + https:// validation + 24h cache
  const strat=await c.insight('strategy',{station:'IST'})
  assert.equal(strat.data.strategy.guideUrl,'https://www.istairport.com/en/airport/airport-transportation')
  assert.ok(strat.data.strategy.highlights.some(l=>l.includes('Terminal 1')&&!l.includes('<')))
  assert.equal(sanitizeHttpsGuideUrl('http://example.com/a'),'')
  assert.equal(sanitizeHttpsGuideUrl('javascript:alert(1)'),'')
  now+=3600000
  assert.equal((await c.insight('strategy',{station:'IST'})).cached,true)

  // 10-locale Plan B formatter & status labels
  for(const lang of ['ru','en','de','es','hr','bs','sr-Latn','sr','cnr-Latn','cnr-Cyrl']){
    const msg=formatPlanBClientMessage(params,pb.data.flights,lang)
    assert.ok(msg.includes('JFK → IST')&&msg.includes('DL72')&&msg.includes('TK12'),lang)
    for(const st of ['scheduled','delayed','cancelled','departed','landed','diverted','boarding']){
      const lbl=insightStatusLabel(st,lang)
      assert.ok(lbl,lang+' '+st)
      if(!['ru','sr','cnr-Cyrl'].includes(lang))assert.ok(!/[а-яА-ЯёЁ]/.test(lbl),`${lang} leaked Cyrillic: ${lbl}`)
    }
    if(!['ru','sr','cnr-Cyrl'].includes(lang))assert.ok(!/[а-яА-ЯёЁ]/.test(msg),`${lang} leaked Cyrillic in Plan B: ${msg}`)
  }
})

test('4.0.49 Codex audit fixes: MCP budget pre-check, Plan B canonical/route/date/status filtering, no duplicate track, script body stripped',async()=>{
  const now=Date.parse('2027-03-10T10:00:00Z')
  // P1-01: exhausted vfMcpBudget blocks direct & gateway before network call
  const mem=new Map()
  const store={getItem:k=>mem.get(k)??null,setItem:(k,v)=>mem.set(k,String(v))}
  setVfMcpBudget(5000,5000,now,store)
  for(const mode of ['direct','gateway']){
    let netCalls=0
    const c=createPersonalClient(async()=>{netCalls++;return Response.json({})},()=>now,store)
    c.replace(provider,key+mode,mode)
    const r=await c.insight('service',sample)
    assert.equal(r.status,429)
    assert.equal(r.error,'vfmcp_budget')
    assert.equal(netCalls,0)
    assert.equal(vfMcpBudget(now,store).used,5000)
  }

  // P1-07, P1-08, P2-04: Plan B canonical TK-0002 / wrong route / Russian cancelled / already departed; no double track; GeoJSON null; <script> body stripped
  const tools49=[
    {name:'getFlightTrackLine',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'}},required:['fnum']}},
    {name:'getFlightList',inputSchema:{type:'object',properties:{dep:{type:'string'},arr:{type:'string'},date:{type:'string'}},required:['dep','arr']}},
    {name:'getAirportStrategy',inputSchema:{type:'object',properties:{airportCode:{type:'string'}},required:['airportCode']}},
  ]
  const c2=createPersonalClient(async(_u,init)=>{
    const body=JSON.parse(init.body)
    if(body.method==='tools/list')return Response.json({result:{tools:tools49}})
    const name=body.params.name
    if(name==='getFlightTrackLine'){
      const line={type:'LineString',coordinates:[[null,50],[-73.7,40.6,1000],[28.7,41.2,500]]}
      return Response.json({result:{structuredContent:line,content:[{type:'text',text:JSON.stringify(line)}]}})
    }
    if(name==='getFlightList')return Response.json({result:{structuredContent:{list:[
      {FlightNo:'TK-0002',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 18:00',FlightState:'Schedule'},
      {FlightNo:'TK3',FlightDepcode:'FRA',FlightArrcode:'MAD',FlightDeptimePlanDate:'2027-03-10 19:00',FlightState:'Schedule'},
      {FlightNo:'TK4',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 19:30',FlightState:'Отменён'},
      {FlightNo:'TK5',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-11 19:30',FlightState:'Schedule'},
      {FlightNo:'TK6',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 10:00',FlightState:'Departed'},
      {FlightNo:'TK12',FlightDepcode:'JFK',FlightArrcode:'IST',FlightDeptimePlanDate:'2027-03-10 20:15',FlightState:'Schedule'},
    ]}}})
    if(name==='getAirportStrategy')return Response.json({result:{structuredContent:{summary:'<script>alert(1)</script><style>.x{color:red}</style>Terminal 1 metro M11'}}})
    return Response.json({result:{structuredContent:{}}})
  },()=>now)
  c2.replace(provider,key+'49','direct')
  const trk=await c2.insight('track',{number:'TK2',from:'JFK',to:'IST',date:'2027-03-10'})
  assert.equal(trk.data.track.points.length,2)
  assert.equal(trk.data.track.totalPoints,2)
  const pb=await c2.insight('plan_b',{number:'TK2',from:'JFK',to:'IST',date:'2027-03-10'})
  assert.deepEqual(pb.data.flights.map(f=>f.number),['TK12'])
  const st=await c2.insight('strategy',{station:'IST'})
  assert.equal(st.data.strategy.highlights.length,1)
  assert.equal(st.data.strategy.highlights[0],'Terminal 1 metro M11')
})

test('4.0.50: VariFlight Universal MCP entity/item envelopes, track fallback, risk, comfort and country strategy across all 10 locales',async()=>{
  const {createPersonalClient,insightText}=await import('./api-client.mjs')
  const {SUPPORTED_LANGS}=await import('./i18n.mjs')
  const calls=[]
  let now=5000000
  const c=createPersonalClient(async(_url,init)=>{
    const body=JSON.parse(init.body)
    if(body.method==='tools/list')return Response.json({result:{tools:[
      {name:'getAirportOperationOverview',inputSchema:{type:'object',properties:{local:{type:'string'},out:{type:'string'}},required:['local']}},
      {name:'getAirportWeatherBriefing',inputSchema:{type:'object',properties:{airportCode:{type:'string'}},required:['airportCode']}},
      {name:'getAirportStrategy',inputSchema:{type:'object',properties:{country:{type:'string'}},required:['country']}},
      {name:'getFlightServiceProfile',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'},dep:{type:'string'},arr:{type:'string'}},required:['fnum','date','dep','arr']}},
      {name:'flightAnalyze',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'},dep:{type:'string'},arr:{type:'string'}},required:['fnum','date','dep','arr']}},
      {name:'getFlightTrackDetail',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'},dep:{type:'string'},arr:{type:'string'},isFull:{type:'integer'}},required:['fnum','date','dep','arr']}},
      {name:'getFlightTrackLine',inputSchema:{type:'object',properties:{flightStr:{type:'string'}},required:['flightStr']}},
      {name:'getFlightList',inputSchema:{type:'object',properties:{dep:{type:'string'},arr:{type:'string'},date:{type:'string'}},required:['dep','arr','date']}},
      {name:'getAircraftRotation',inputSchema:{type:'object',properties:{fnum:{type:'string'},date:{type:'string'},dep:{type:'string'},arr:{type:'string'}},required:['fnum','date','dep','arr']}},
    ]}})
    const {name,arguments:a}=body.params
    calls.push([name,a])
    if(name==='getAirportOperationOverview')return Response.json({result:{structuredContent:{kind:'entity',item:{statusInfo:{onTimeRate:'87',cancelNum:3}}}}})
    if(name==='getAirportWeatherBriefing')return Response.json({result:{structuredContent:{kind:'entity',item:{genericWeather:{temper:'9°',seefar:'10km',wind:'NW 18 km/h'}}}}})
    if(name==='getAirportStrategy')return Response.json({result:{content:[{text:'Airport entry-card strategy: no data\n结果数据（JSON）：{"kind":"entity","item":null}'}]}})
    if(name==='getFlightServiceProfile')return Response.json({result:{structuredContent:{kind:'entity',item:{comfortScore:86,arrivalRemoteStandRate:0.25}}}})
    if(name==='flightAnalyze')return Response.json({result:{structuredContent:{kind:'entity',item:{analysis:{risk:{cancelRisk:'low',advisoryRisk:'high'}}}}}})
    if(name==='getFlightTrackDetail')return Response.json({result:{structuredContent:{kind:'entity',item:{lines:[]}}}})
    if(name==='getFlightTrackLine')return Response.json({result:{structuredContent:{kind:'list',items:[{coordinates:'30.26,59.80;37.41,55.97'}]}}})
    if(name==='getFlightList')return Response.json({result:{structuredContent:{kind:'list',items:[{fnum:'FV6518',dep:'LED',arr:'SVO',departurePlanTime:'2027-01-01 18:10:00',arrivalEstimateTime:'2027-01-01 19:45:00',flightStatus:'Schedule'}]}}})
    if(name==='getAircraftRotation')return Response.json({result:{structuredContent:{kind:'entity',item:{fnum:'SU6428',aircraftNumber:'RA89113',predecessorFlights:[{fnum:'SU6427',departureCode:'SVO',arrivalCode:'LED',aircraftNumber:'RA89113',departurePlanTimestamp:1767261600,arrivalActualTimestamp:1767266400,flightStatus:'Arrived'}],currentFlight:{fnum:'SU6428',departureCode:'LED',arrivalCode:'SVO',aircraftNumber:'RA89113',departurePlanTimestamp:1767272400,arrivalEstimateTimestamp:1767277800,flightStatus:'Delay'}}}}})
    return Response.json({result:{structuredContent:{}}})
  },()=>(now+=20000))
  c.replace('variflight_mcp','vf_usr_testkey_4050_ok','direct')
  const ops=await c.insight('operations',{station:'BEG'})
  assert.deepEqual(ops.data.facts,{rate:87,cancel:3})
  const br=await c.insight('brief',{station:'BEG'})
  assert.deepEqual(br.data.facts,{temp:9,visibility:10000,wind:5})
  const st=await c.insight('strategy',{station:'BEG',country:'RS'})
  assert.equal(st.data.strategy,undefined)
  assert.ok(calls.some(([n,a])=>n==='getAirportStrategy'&&a.country==='RS'))
  const svc=await c.insight('service',{number:'SU6428',from:'LED',to:'SVO',date:'2027-01-01'})
  assert.deepEqual(svc.data.facts,{comfort:86,remoteStand:25})
  const pun=await c.insight('punctual',{number:'SU6428',from:'LED',to:'SVO',date:'2027-01-01'})
  assert.deepEqual(pun.data.facts,{cancelRisk:0,advisoryRisk:2})
  const trk=await c.insight('track',{number:'SU6428',from:'LED',to:'SVO',date:'2027-01-01'})
  assert.equal(trk.data.track.totalPoints,2)
  assert.ok(calls.some(([n,a])=>n==='getFlightTrackLine'&&a.flightStr==='SU6428_LED_SVO_2027-01-01_0'))
  const pb=await c.insight('plan_b',{number:'SU6428',from:'LED',to:'SVO',date:'2027-01-01'})
  assert.equal(pb.data.flights[0].depTime,'18:10')
  assert.equal(pb.data.flights[0].arrTime,'19:45')
  const rot=await c.insight('rotation',{number:'SU6428',from:'LED',to:'SVO',date:'2027-01-01'})
  assert.deepEqual(rot.data.flights.map(f=>f.number),['SU6427','SU6428'])
  assert.ok(rot.data.flights.every(f=>f.depTime&&f.arrTime))
  for(const lang of SUPPORTED_LANGS){
    const lbl=insightText(lang)
    for(const k of ['comfort','remoteStand','cancelRisk','advisoryRisk','riskLow','riskMid','riskHigh']){
      assert.ok(typeof lbl[k]==='string'&&lbl[k].length>0,`missing ${k} in ${lang}`)
    }
  }
})
