import test from 'node:test'
import assert from 'node:assert/strict'
import * as sky from './live-extras.mjs'
import {gateway} from './gateway.mjs'
import {personalRequest} from './personal-api.mjs'
import {encodeApiKeys,decodeApiKeys} from './skyobs-backup.mjs'
import {SUPPORTED_LANGS} from './i18n.mjs'
const t=1800000000000, row={number:'TK414',hex:'abc123'}, point={hex:row.hex,lat:42,lon:19,flight:'THY414',seen_pos:1}
const reply=ac=>Response.json({ac})
async function throughProxy(f,answer) {
  const calls=[]
  const upstream=async target=>{calls.push(target);return answer(target)}
  const base='https://example.test'
  globalThis.location=new URL(base)
  try {
    const result=await sky.locateAircraft(f,path=>gateway(new Request(new URL(path,base)),upstream),t)
    return {...result,calls}
  } finally { delete globalThis.location }
}
test('registration uses the provider contract and keeps the real source',async()=>{
  const r=await throughProxy({number:'TK414',registration:'TC-JOD'},u=>reply(u.includes('adsb.fi')?[]:[{...point,r:'TC-JOD'}]))
  assert.ok(r.calls.some(u=>u.includes('adsb.fi/api/v2/registration/')))
  assert.equal(r.position.source,'adsb.lol')
})
test('receiver, stale reading, missing age and invalid coordinate all try the reserve',async()=>{
  for(const poor of [{...point,lat:null,rr_lat:41,rr_lon:20,seen:1},{...point,seen_pos:1200},{...point,seen_pos:null},{...point,lat:99},{...point,flight:'THY999'}]){
    const r=await throughProxy(row,u=>reply(u.includes('adsb.fi')?[poor]:[point]))
    assert.equal(r.position.fetchedAt,t-1000)
    assert.equal(r.position.source,'adsb.lol')
    assert.equal(r.calls.length,2)
  }
})
test('429 and 503 are not an empty sky, no callsign cascade',async()=>{
  const r=await throughProxy(row,u=>new Response('',{status:u.includes('adsb.fi')?429:503,headers:{'Retry-After':'90'}}))
  assert.equal(r.calls.length,2)
  assert.equal(r.error,'quota')
  assert.ok(r.retryAt>=t+90000)
})
test('never switch a manual target, follow a conflicting flight or choose an ambiguous callsign', async()=>{
  for(const [f,ac] of [[{...row,manualModeS:'abcdef'},[point]],[row,[{...point,flight:'THY999'}]],[{number:'TK414'},[point,{...point,hex:'aaaaaa'}]],[row,[{...point,seen_pos:null,seen:1}]]]){
    assert.equal((await sky.locateAircraft(f,async()=>reply(ac),t)).position,null)
  }
})
test('operating identity, missing callsign during continuous flight and physically impossible jumps',async()=>{
  assert.ok(sky.candidateCallsigns('RK1367').includes('RUK1367'))
  assert.ok(sky.candidateCallsigns('W95800').includes('WUK5800'))
  const op=await sky.locateAircraft({number:'TK414',operationalCallsign:'THY8XZ'},async url=>reply(url.endsWith('THY8XZ')?[{...point,flight:'THY8XZ'}]:[]),t)
  assert.equal(op.position.callsign,'THY8XZ')
  const live={...row,signal:t-60000,lat:42,lon:19,trackedHex:row.hex}
  assert.ok((await sky.locateAircraft(live,async()=>reply([{...point,flight:''}]),t)).position)
  assert.equal((await sky.locateAircraft(live,async()=>reply([{...point,lat:10}]),t)).position,null)
})
test('stale, future, approximate and undated observations never trigger a landing check',()=>{
  for(const signal of [t-3600000,t+1,null,undefined])
    assert.equal(sky.detectLandingTrigger({...point,onGround:true,signal},[0,0,0,42,19],t),false)
  assert.equal(sky.landingSkyIntervalMs(t-86400000,t),600000)
})
test('adaptive timing, recovery cap and automatic stop',()=>{
  const flight={...row,departure:t-60000,arrival:t+7200000}
  assert.equal(sky.skyInterval(flight,{},t),30000)
  assert.equal(sky.skyInterval({...flight,signal:t-1000},{},t),180000)
  assert.deepEqual([1,2,3,4].map(misses=>sky.skyInterval({...flight,departure:t-600000,signal:t-240000},{misses},t)),[30000,60000,120000,180000])
  assert.equal(sky.skyInterval({...flight,arrival:t-7*3600000},{},t),null)
  assert.equal(sky.skyInterval({...flight,arr:{actual:true}},{},t),null)
})

test('automatic board routing prioritizes Yandex Schedules and falls back to VariFlight Universal MCP on today',()=>{
  assert.equal(sky.isUniversalVariFlightKey('vf_usr_abc1234567890'),true)
  assert.equal(sky.isUniversalVariFlightKey('legacy_key_1234567890'),false)
  assert.equal(sky.chooseBoardProvider('IST',{isRu:false,hasVariFlightUniversal:true,hasYandex:true,hasOag:true,isToday:true}),'yandex')
  assert.equal(sky.chooseBoardProvider('IST',{isRu:false,hasVariFlightUniversal:true,hasYandex:false,hasOag:true,isToday:true}),'variflight_mcp')
  assert.equal(sky.chooseBoardProvider('IST',{isRu:false,hasVariFlightUniversal:true,hasYandex:false,hasOag:true,isToday:false}),'oag')
  assert.equal(sky.chooseBoardProvider('SVO',{isRu:true,hasVariFlightUniversal:true,hasYandex:true,hasOag:true,isToday:true}),'yandex')
  assert.equal(sky.chooseBoardProvider('SVO',{isRu:true,hasVariFlightUniversal:true,hasYandex:false,hasOag:true,isToday:true}),'variflight_mcp')
})

test('VariFlight Universal MCP getAirportFlightBoard sends local/out and supports MCP initialize session handshake',async()=>{
  const seen=[]
  const fetcher=async(url,init)=>{
    const body=JSON.parse(init.body)
    seen.push({url,method:body.method,tool:body.params?.name,args:body.params?.arguments,auth:init.headers.Authorization,sid:init.headers['Mcp-Session-Id']})
    if(body.method==='tools/call'&&!init.headers['Mcp-Session-Id']){
      return new Response('Missing Mcp-Session-Id: initialize required',{status:400})
    }
    if(body.method==='initialize'){
      return new Response(JSON.stringify({jsonrpc:'2.0',id:0,result:{protocolVersion:'2025-03-26'}}),{status:200,headers:{'Mcp-Session-Id':'sess-vf-42'}})
    }
    if(body.method==='notifications/initialized')return new Response('',{status:202})
    return Response.json({jsonrpc:'2.0',id:1,result:{structuredContent:{data:[{
      FlightNo:'TK1825',FlightDepcode:'IST',FlightArrcode:'CDG',
      FlightDeptimePlanDate:'2026-12-30 10:00:00',FlightDeptimeReadyDate:'2026-12-30 10:25:00',
      FlightArrtimePlanDate:'2026-12-30 13:30:00',FlightState:'Boarding',
      FlightHTerminal:'I',BoardGate:'F4',AircraftNumber:'TC-LNC',Icao24:'4bb1c3',FlightCompany:'Turkish Airlines'
    }]}}})
  }
  const res=await personalRequest('variflight_mcp',{station:'IST',date:'2026-12-30',event:'departure'},'vf_usr_testkey_1234567890',fetcher)
  assert.equal(res.status,200)
  assert.equal(res.data.rows.length,1)
  assert.equal(res.data.rows[0].number,'TK1825')
  assert.equal(res.data.rows[0].gate,'F4')
  assert.equal(res.data.rows[0].registration,'TC-LNC')
  assert.equal(res.data.rows[0].hex,'4bb1c3')
  assert.equal(res.data.rows[0].source,'VariFlight MCP')
  assert.ok(seen.some(s=>s.method==='initialize'&&s.url.includes('c-gw.variflight.com')))
  const boardCall=seen.find(s=>s.tool==='getAirportFlightBoard'&&s.sid==='sess-vf-42')
  assert.ok(boardCall)
  assert.equal(boardCall.args.local,'IST')
  assert.equal(boardCall.args.out,'0')
})

test('.skyobs-keys backup round-trips separate variflight API and variflight_mcp keys plus legacy migration',async()=>{
  const bytes=await encodeApiKeys({
    variflight:{key:'sk_api_testkey_1234567890',mode:'gateway'},
    variflight_mcp:{key:'vf_usr_testkey_1234567890',mode:'gateway'},
  },'skyobs-key-backup-test-2027')
  const back=await decodeApiKeys(bytes,'skyobs-key-backup-test-2027')
  assert.equal(back.variflight.key,'sk_api_testkey_1234567890')
  assert.equal(back.variflight_mcp.key,'vf_usr_testkey_1234567890')
  // Legacy backup storing vf_usr_ under variflight auto-migrates to variflight_mcp
  const legacyBytes=await encodeApiKeys({variflight:{key:'vf_usr_legacy_1234567890',mode:'gateway'}},'skyobs-key-backup-test-2027')
  const legacyBack=await decodeApiKeys(legacyBytes,'skyobs-key-backup-test-2027')
  assert.equal(legacyBack.variflight_mcp.key,'vf_usr_legacy_1234567890')
})

test('overdue schedule-only and unconfirmed past-arrival flights stop badge and polling after grace window',()=>{
  const eta=t-45*60000
  const schedOnly={number:'SU1586',departure:t-180*60000,arrival:eta,status:'По расписанию'}
  assert.equal(sky.statusPauseMs(schedOnly,t),null)
  assert.equal(sky.skyInterval(schedOnly,{},t),null)
  assert.equal(sky.trackingStatusBadge(schedOnly,{misses:0},null,t,'ru'),null)
})

test('trackingStatusBadge localizes all tracking states across all 10 languages',()=>{
  const arrPort=['Paris','CDG','Europe/Paris',49.01,2.55]
  for(const lang of SUPPORTED_LANGS){
    const seeking=sky.trackingStatusBadge({number:'TK414',departure:t-60000,arrival:t+7200000},{misses:0},arrPort,t,lang)
    const live=sky.trackingStatusBadge({number:'TK414',lat:42,lon:19,signal:t-5000},{misses:0},arrPort,t,lang)
    const rec=sky.trackingStatusBadge({number:'TK414',lat:42,lon:19,signal:t-5000},{misses:0,recovered:true},arrPort,t,lang)
    const lost=sky.trackingStatusBadge({number:'TK414',lat:42,lon:19,signal:t-240000},{misses:2},arrPort,t,lang)
    const touch=sky.trackingStatusBadge({number:'TK414',lat:49.01,lon:2.55,onGround:true,signal:t-5000,depActual:t-3600000},{misses:0},arrPort,t,lang)
    const landed=sky.trackingStatusBadge({number:'TK414',arrActual:t-60000},{misses:0},arrPort,t,lang)
    const quota=sky.trackingStatusBadge({number:'TK414',departure:t-60000},{error:'quota'},arrPort,t,lang)
    for(const b of [seeking,live,rec,lost,touch,landed,quota]){
      assert.ok(b&&b.glyph&&b.text&&b.full.startsWith(b.glyph+' '),`${lang} missing badge`)
      if(!['ru','sr','cnr-Cyrl'].includes(lang))assert.equal(/[А-Яа-яЁё]/.test(b.text),false,`${lang} leaked Cyrillic: ${b.text}`)
      if(lang!=='en')assert.equal(/Looking for|Aircraft located|Signal restored|Last known|Checking for touchdown|Arrival confirmed|Request limit/.test(b.text),false,`${lang} leaked EN: ${b.text}`)
    }
  }
})
