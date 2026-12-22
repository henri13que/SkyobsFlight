import {test} from 'node:test'
import assert from 'node:assert/strict'
import {createPersonalClient,explain,positionText} from './api-client.mjs'
import {gateway} from './gateway.mjs'
import {siteOptions} from './server.mjs'
import {boardText} from './sources.mjs'
import {requestFor} from './personal-api.mjs'
import {shareText} from './model.mjs'

const host='https://skyobs.pages.dev'
const demo='user-fixture'
const date='2026-12-20'
const flight={number:'TK2',date}
const clientWith=upstream=>createPersonalClient((path,init)=>{
  assert.equal(init.mode,'same-origin')
  assert.equal(init.credentials,'omit')
  assert.equal(init.redirect,'error')
  assert.equal(init.referrerPolicy,'strict-origin')
  assert.equal(init.body.includes(demo),false)
  return gateway(new Request(host+path,{...init,headers:{...init.headers,Origin:host,'Sec-Fetch-Site':'same-origin'}}),upstream)
})

test('Yandex arrival board uses local time, sanitized banner and exactly one additional attribution call',async()=>{
  let requests=0
  const client=clientWith(async(url,{headers})=>{
    requests++
    assert.equal(headers.Authorization,demo)
    assert.equal(url.includes(demo),false)
    const u=new URL(url)
    if(u.pathname.endsWith('/copyright/'))return Response.json({copyright:{logo_hy:'<iframe src="//yastatic.net/rasp/example.html" onload="no()"></iframe>'}})
    assert.equal(u.searchParams.get('event'),'arrival')
    assert.equal(u.searchParams.get('system'),'iata')
    assert.equal(u.searchParams.get('station'),'LED')
    assert.equal(u.searchParams.get('date'),date)
    return Response.json({schedule:[{arrival:date+'T22:10:00+03:00',departure:null,thread:{number:'SU 100',title:'Москва — Санкт-Петербург'}}],pagination:{total:1}})
  })
  client.replace('yandex',demo,'gateway')
  const params={date,station:'led',event:'arrival'}
  const r=await client.run('yandex',params)
  assert.equal(r.status,200)
  assert.match(boardText(r.data,'LED'),/22:10 · SU 100/)
  assert.equal(r.data.banner,'https://yastatic.net/rasp/example.html')
  assert.equal((await client.run('yandex',params)).cached,true)
  assert.equal(requests,2)
  assert.equal(client.access('yandex'),'verified')
  assert.equal(client.access('rapid'),'missing')
})
test('AeroDataBox keeps the origin, local departure date and revised time across midnight',async()=>{
  const client=clientWith(async(url,{headers})=>{
    assert.equal(url,'https://aerodatabox.p.rapidapi.com/flights/number/TK2/'+date)
    assert.equal(headers['X-RapidAPI-Key'],demo)
    assert.equal(headers['X-RapidAPI-Host'],'aerodatabox.p.rapidapi.com')
    assert.equal(headers.Authorization,undefined)
    return Response.json([{number:'TK 002',status:'EnRoute',aircraft:{reg:'TC-XYZ'},
     departure:{airport:{iata:'JFK'},scheduledTime:{local:'2026-12-20 21:00-05:00',utc:'2026-12-21 02:00Z'},gate:'A3'},
     arrival:{airport:{iata:'IST'},scheduledTime:{utc:'2026-12-21 12:00Z'},revisedTime:{utc:'2026-12-21 12:05Z'}}}])
  })
  client.replace('rapid',demo,'gateway')
  const r=await client.run('rapid',flight)
  assert.equal(r.status,200)
  const row=r.data.rows[0]
  assert.equal(row.number,'TK2')
  assert.equal(row.registration,'TC-XYZ')
  assert.equal(row.status,'В полёте')
  assert.equal(row.arr.actual,false)
  assert.equal(row.arr.time,Date.UTC(2026,11,21,12,5))
  assert.match(shareText(row,'UTC'),/AeroDataBox/)
})
test('access badge distinguishes application, HTTP denial, replacement and successful empty results',async()=>{
  const client=clientWith(async(_,init)=>init.headers['Subscription-Key']===demo?new Response(null,{status:401}):Response.json({data:[]}))
  assert.equal(client.access('oag'),'missing')
  client.replace('oag',demo,'gateway')
  assert.equal(client.access('oag'),'unchecked')
  await client.run('oag',flight)
  assert.equal(client.access('oag'),'rejected')
  assert.match(client.info('oag'),/отклонён.*401/)
  client.replace('oag','another-fixture','gateway')
  assert.equal(client.access('oag'),'unchecked')
  const ok=await client.run('oag',flight)
  assert.equal(ok.data.rows.length,0)
  assert.equal(client.access('oag'),'verified')
  client.clear('oag')
  assert.equal(client.access('oag'),'missing')
})
test('OpenSky null, wrong HEX and out-of-date sighting are not presented as live positions',async()=>{
  const now=Date.UTC(2026,11,20,20,30)
  const run=async states=>{
    const client=clientWith(async(url,opts)=>{
      assert.equal(new URL(url).searchParams.get('icao24'),'4bb21a')
      assert.equal(opts.headers.Authorization,'Bearer '+demo)
      return Response.json({states})
    })
    client.replace('sky',demo,'gateway')
    return positionText('sky',(await client.run('sky',{hex:'4BB21A'})).data,now)
  }
  assert.match(await run(null),/наблюдения.*нет/)
  assert.match(await run([['abcdef']]),/наблюдения.*нет/)
  const pos=['4bb21a','THY6894','',now/1000-310,now/1000,2.061,51.01]
  assert.match(await run([pos]),/вне окна/)
  pos[3]=now/1000
  assert.match(await run([pos]),/51.0100, 2.0610/)
})
test('origin isolation for browser and an optional container without common credentials',()=>{
  assert.deepEqual(siteOptions({}),{port:4173,host:'127.0.0.1',origin:'http://127.0.0.1:4173'})
  assert.throws(()=>siteOptions({SKYGUARD_CONTAINER:'1'}))
  assert.throws(()=>siteOptions({WEB_ORIGIN:'https://invalid.example/path'}))
  assert.throws(()=>siteOptions({PORT:'65536'}))
  assert.deepEqual(siteOptions({SKYGUARD_CONTAINER:'1',WEB_ORIGIN:host,OAG_KEY:demo}),{port:4173,host:'0.0.0.0',origin:host})
})
test('arrival-only OAG board uses local arrival date, and a denied direct request never spends a second call',async()=>{
  const url=new URL(requestFor('oag',{date,to:'IST'},demo).url)
  assert.equal(url.searchParams.get('ArrivalDateTime'),date)
  assert.equal(url.searchParams.has('DepartureDateTime'),false)
  assert.equal(url.searchParams.get('Content'),'Status')
  assert.equal(url.searchParams.get('Limit'),'10')
  let calls=0
  const client=createPersonalClient(async()=>{calls++;throw Error('offline')})
  client.replace('oag',demo,'direct')
  const value=await client.run('oag',flight)
  assert.match(explain('oag',value,'direct'),/Через SkyObs/)
  assert.equal(calls,1)
})
