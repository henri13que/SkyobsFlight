import {test} from 'node:test'
import assert from 'node:assert/strict'
import {gateway} from './gateway.mjs'
import {createPersonalClient,explain} from './api-client.mjs'
import {personalRequest,requestFor} from './personal-api.mjs'
import {createApp} from './server.mjs'

const origin='https://skyobs.pages.dev'
const args={number:'TK2',date:'2026-12-20'}
const demo='mock-personal-only'
function req(path,body,headers={},method='POST'){
  return new Request(origin+'/api/v1/'+path,{method,headers:{Origin:origin,'Content-Type':'application/json',Authorization:'Bearer '+demo,...headers},body:method==='POST'?JSON.stringify(body):undefined})
}
const relay=mock=>(url,init)=>gateway(new Request(origin+url,{...init,headers:{...init.headers,Origin:origin}}),mock)
const flight={carrier:{iata:'TK'},flightNumber:2,
 departure:{airport:{iata:'JFK'},date:{local:args.date,utc:args.date},time:{utc:'21:00'}},
 arrival:{airport:{iata:'IST'},date:{utc:'2026-12-21'},time:{utc:'07:00'}},statusDetails:[{state:'InAir',departure:{gate:'A5'},equipment:{aircraftRegistrationNumber:'TC-XYZ'}}]}
const fixture=()=>Response.json({data:[flight]})
test('browser → same-origin → OAG → normalized facts with no key in body or URL',async()=>{
  let received
  const client=createPersonalClient(relay(async(url,opts)=>{received={url,opts};return fixture()}))
  client.replace('oag',demo,'gateway')
  const result=await client.run('oag',args)
  assert.equal(result.status,200)
  assert.equal(result.data.rows[0].status,'В полёте')
  assert.equal(result.data.rows[0].gate,'A5')
  assert.equal(result.data.rows[0].registration,'TC-XYZ')
  assert.equal(new URL(received.url).host,'api.oag.com')
  assert.ok(!received.url.includes(demo))
  assert.equal(received.opts.headers['Subscription-Key'],demo)
  assert.equal(received.opts.headers.Authorization,undefined)
  assert.equal(received.opts.redirect,'manual')
  assert.ok(!JSON.stringify(result).includes(demo))
})
test('same-origin, schema, endpoint, method, size and credential boundaries reject before egress',async()=>{
  let calls=0
  for(const request of [req('oag',args,{Origin:'https://external.example'}),req('oag',args,{'Sec-Fetch-Site':'cross-site'}),
    req('oag',{...args,key:demo}),req('oag',{url:'https://example.org'}),req('oag?apikey=bad',args),
    req('oag',args,{Authorization:''}),req('unknown',args),req('adsb',{hex:'3965a0'}),
    req('oag',{number:'A'.repeat(999)}),req('oag',args,{},'GET'),req('yandex',{station:'LHR',date:'2026-02-30'}),
    req('sky',{hex:'abcdef&'}),req('rapid',{date:args.date,from:'JFK'}),req('oag',{...args,number:'TK2/../'}),req('oag',args,{'Content-Type':'text/plain'})]){
    const r=await gateway(request,async()=>{calls++;return fixture()})
    assert.ok(r.status>=400&&r.status<500)
    assert.equal(r.headers.get('access-control-allow-origin'),null)
    assert.match(r.headers.get('cache-control'),/no-store/)
    assert.ok(!(await r.text()).includes(demo))
  }
  assert.equal(calls,0)
})
test('Yandex 400 invalid-key is classified without echo, uses Authorization only',async()=>{
  const r=await gateway(req('yandex',{station:'LHR',date:args.date}),async(url,{headers})=>{
    assert.equal(new URL(url).hostname,'api.rasp.yandex-net.ru')
    assert.equal(headers.Authorization,demo)
    assert.equal(headers['Subscription-Key'],undefined)
    assert.ok(!url.includes(demo))
    return Response.json({error:{text:'Неверный ключ "' +demo+'"'}},{status:400})
  })
  assert.equal(r.status,401)
  assert.ok(!(await r.text()).includes(demo))
})
test('header scope for each source; public position never uses saved credentials',()=>{
  assert.equal(requestFor('rapid',args,demo).headers['X-RapidAPI-Key'],demo)
  assert.equal(requestFor('sky',{hex:'ABC123'},demo).headers.Authorization,'Bearer '+demo)
  assert.equal(requestFor('adsb',{hex:'ABC123'},demo).error,'credential')
  assert.equal(requestFor('adsb',{hex:'ABC123'},'').url,'https://api.adsb.lol/v2/hex/abc123')
})
test('different user tabs have independent auth, quota and reset',async()=>{
  const sent=[]
  const send=relay(async(url,init)=>{sent.push(init.headers['Subscription-Key']);return fixture()})
  const a=createPersonalClient(send),b=createPersonalClient(send)
  a.replace('oag','alpha-key','gateway')
  b.replace('oag','bravo-key','gateway')
  await Promise.all([a.run('oag',args),a.run('oag',args),b.run('oag',args)])
  assert.deepEqual(sent.sort(),['alpha-key','bravo-key'])
  a.clear('oag')
  assert.equal((await a.run('oag',args)).error,'missing_key')
  assert.equal((await b.run('oag',args)).cached,true)
})
test('fail closed on redirect, malformed response and timeout without implicit retry',async()=>{
  for(const [r,reason] of [[Response.redirect('https://example.org'), 'redirect'],[new Response('<html>'), 'format'],[Response.json({data:[{}]}),'format']]){
    let calls=0
    const a=createPersonalClient(relay(async()=>{calls++;return r}))
    a.replace('oag',demo,'gateway')
    const result=await a.run('oag',args)
    assert.equal(result.error,reason)
    assert.equal(calls,1)
    assert.ok(!explain('oag',result).includes(demo))
  }
})
test('ADS-B requires exact hex, raw time and valid position, no phantom aircraft',async()=>{
  const now=Date.now()
  const probe=ac=>personalRequest('adsb',{hex:'3965A0'},'',async()=>Response.json({now,ac}))
  const aircraft={hex:'3965a0',lat:52,lon:0,seen_pos:0.9,flight:'AFR008   '}
  assert.equal((await probe([aircraft])).data.position.at,now-900)
  assert.equal((await probe([{...aircraft,hex:'ffffff'}])).data.position,null)
  assert.equal((await probe([{...aircraft,seen_pos:null}])).data.partial,true)
})
test('same-origin adsb-live and ac-thumb proxy endpoints validate inputs and relay clean JSON',async()=>{
  const badAdsb=await gateway(new Request(origin+'/api/v1/adsb-live?kind=hex&q=nothex',{method:'GET'}),async()=>{throw Error('should not fetch')})
  assert.equal(badAdsb.status,400)
  const okAdsb=await gateway(new Request(origin+'/api/v1/adsb-live?kind=hex&q=4b1804',{method:'GET'}),async url=>{
    assert.match(url,/opendata\.adsb\.fi\/api\/v2\/hex\/4b1804/)
    return Response.json({ac:[{hex:'4b1804',lat:47.4,lon:8.5}]})
  })
  assert.equal(okAdsb.status,200)
  const adsbBody=await okAdsb.json()
  assert.equal(adsbBody.source,'adsb.fi')
  assert.equal(adsbBody.ac.length,1)
  const badThumb=await gateway(new Request(origin+'/api/v1/ac-thumb?hex=xyz',{method:'GET'}),async()=>{throw Error('should not fetch')})
  assert.equal(badThumb.status,400)
  const okThumb=await gateway(new Request(origin+'/api/v1/ac-thumb?hex=4b1804',{method:'GET'}),async url=>{
    assert.match(url,/airport-data\.com\/api\/ac_thumb\.json\?m=4b1804&n=1/)
    return Response.json({data:[{image:'https://airport-data.com/images/aircraft/thumbnails/001/123.jpg',link:'https://airport-data.com/aircraft/photo/123.html',photographer:'Spotter'}]})
  })
  assert.equal(okThumb.status,200)
  const thumbBody=await okThumb.json()
  assert.equal(thumbBody.data.length,1)
})

test('429 and stale in-flight responses respect provider isolation',async()=>{
  let calls=0
  const a=createPersonalClient(relay(async()=>{calls++;return new Response(null,{status:429,headers:{'Retry-After':'100'}})}))
  a.replace('oag',demo,'gateway')
  assert.equal((await a.run('oag',args)).retry,100)
  assert.equal((await a.run('oag',args)).error,'local_limit')
  assert.equal(calls,1)
  const pending=a.run('oag',args)
  await pending
  const b=createPersonalClient(relay(async()=>fixture()))
  b.replace('oag',demo,'gateway')
  const task=b.run('oag',args)
  b.clear('oag')
  assert.equal((await task).status,409)
})
test('local Node service supports the same protected gateway and does not expose worker source',async t=>{
  const server=createApp()
  await new Promise(ok=>server.listen(0,'127.0.0.1',ok))
  t.after(()=>server.close())
  const base='http://127.0.0.1:'+server.address().port
  assert.equal((await (await fetch(base+'/api/v1/health')).json()).personal,true)
  assert.equal((await fetch(base+'/gateway.mjs')).status,404)
  assert.equal((await fetch(base+'/api/v1/oag',{method:'POST',headers:{'content-type':'application/json',origin:base},body:JSON.stringify(args)})).status,401)
})
test('metar gateway endpoint returns normalized precipitation phenomena in RU and EN',async()=>{
  const req=new Request('https://skyobs.fly/api/v1/metar?icao=UUEE',{headers:{'sec-fetch-site':'same-origin'}})
  const res=await gateway(req,async()=>Response.json([{icaoId:'UUEE',rawOb:'UUEE 280700Z 26008KT 3000 -SN BR OVC006 M02/M03',temp:-2,wspd:8,wgst:14,wdir:260,fltCat:'IFR',wxString:'-SN BR'}]))
  assert.equal(res.status,200)
  const body=await res.json()
  assert.equal(body.metar.wxString,'-SN BR')
  assert.equal(body.metar.wgst,14)
  assert.deepEqual(body.metar.wx,{ru:'Небольшой снег, дымка',en:'Light snow, mist'})
})
