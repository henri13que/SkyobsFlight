import test from 'node:test'
import assert from 'node:assert/strict'
import {createHmac} from 'node:crypto'
import {query,departures,searchFlights,searchYandex} from './flight.js'
import {telegramUser} from './telegram.js'
import {snapshot} from './changes.js'
const q={number:'AF0188',date:'2026-12-31',from:'CDG',to:'HKG'}
const d={airport:{iata:'CDG'},scheduledTime:{utc:'2026-12-31 20:00Z'}}
const a={airport:{iata:'HKG'},scheduledTime:{utc:'2027-01-01 06:00Z'}}
const aero={departure:d,arrival:a,number:'AF 188',status:'EnRoute'}
const oag={departure:d,arrival:a,carrier:{iata:'AF'},flightNumber:188}
test('fallback only if needed, distinct credentials and no redirects',async()=>{
  for(const fail of [false,true]){
    const calls:string[]=[]
    const rows=await searchFlights(q,{rapid:'rapid-only',oag:'oag-only'},async(url,opt)=>{
      const host=new URL(String(url)).hostname
      calls.push(host)
      assert.equal(opt?.redirect,'error')
      if(host==='api.oag.com'){
        assert.deepEqual(opt.headers,{'Subscription-Key':'oag-only'})
        return Response.json({data:[oag,oag]})
      }
      assert.equal(new Headers(opt.headers).get('X-RapidAPI-Key'),'rapid-only')
      return fail?new Response(null,{status:429}):Response.json([aero,aero])
    })
    assert.equal(calls.length,fail?2:1)
    assert.equal(rows.length,1)
    assert.equal(rows[0].source,fail?'OAG':'AeroDataBox')
  }
})
test('personal OAG and airport board never call RapidAPI',async()=>{
  for(const input of [q,{date:q.date,from:'CDG'}]){
    const rows=await searchFlights(input,{oag:'personal'},async(url)=>{
      assert.equal(new URL(String(url)).hostname,'api.oag.com')
      return Response.json({data:[oag]})
    })
    assert.equal(rows.length,1)
  }
  assert.throws(()=>query({...q,date:'2026-02-31'}))
  await assert.rejects(searchFlights(q,{}),{status:503})
  await assert.rejects(searchFlights(q,{oag:'test'},async()=>new Response(null,{status:429})),{status:429})
})
test('Yandex key stays out of URL',async()=>{
  await searchYandex({...q,number:''},'yandex-test',async(url,opt)=>{
    assert.ok(!String(url).includes('yandex-test'))
    assert.equal(new Headers(opt?.headers).get('Authorization'),'yandex-test')
    return Response.json({segments:[]})
  })
})
test('signed Telegram identity, malformed, duplicate, future and stale data',()=>{
  const p=new URLSearchParams({auth_date:'1800000000',user:'{"id":5}'})
  const hash=createHmac('sha256',createHmac('sha256','WebAppData').update('fixture').digest())
    .update('auth_date=1800000000\nuser={"id":5}').digest('hex')
  const raw=p+'&hash='+hash
  const now=1800000000000
  assert.equal(telegramUser(raw,'fixture',now),'5')
  for(const s of ['',raw+'a',raw+'&user=x',raw.replace(hash,'ff'),raw.replace('5','6')])assert.equal(telegramUser(s,'fixture',now),null)
  for(const t of [now-1000,now+301000])assert.equal(telegramUser(raw,'fixture',t),null)
})
test('only meaningful changes notify, actual time preserved',()=>{
  const row={...q,status:'В полёте',dep:{actual:true,time:42}}
  const before=snapshot(row,null)
  assert.equal(snapshot({...row,dep:{actual:false,time:24}},before),before)
  assert.notEqual(snapshot({...row,gate:'D4'},before),before)
})

test('station relay uses Yandex only and never forwards key in URL',async()=>{
  const data=await departures('LHR','2026-12-20','example-key',async(url,options)=>{
    assert.equal(new URL(String(url)).hostname,'api.rasp.yandex-net.ru')
    assert.equal(String(url).includes('example-key'),false)
    assert.deepEqual(options?.headers,{Authorization:'example-key'})
    return Response.json({schedule:[{thread:{number:'ZZ 123'}}]})
  })
  assert.equal(data.schedule[0].thread.number,'ZZ 123')
  await assert.rejects(departures('LHR&','2026-12-20','example-key'))
})
