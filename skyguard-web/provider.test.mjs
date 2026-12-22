import test from 'node:test'
import assert from 'node:assert/strict'
import {lookup,parseFlights,mergeFacts,resetCache,available} from './provider.mjs'
const q={number:'AF0188',from:'CDG',to:'HKG',date:'2026-12-01'}
const row={...q,number:'AF188',departure:1800000000000,arrival:1800030000000,status:'В полёте',source:'OAG'}
test('personal proxy sends only OAG header and query, never session',async()=>{
  resetCache()
  let sent
  const [code,list]=await lookup({...q,key:'mock-only',initData:'private',proxy:true,other:1},async(url,options)=>{
    sent={url,...options}
    return Response.json({data:[row,{...row,to:'NRT'}]})
  })
  assert.equal(code,200)
  assert.equal(list.length,1)
  assert.equal(sent.headers['X-SkyObs-OAG'],'mock-only')
  assert.deepEqual(JSON.parse(sent.body),q)
  assert.equal(sent.redirect,'error')
  assert.equal(sent.url,'https://staging-skyobs-backend-9g2i.encr.app/flight/search')
})
test('no anonymous quota and no retry on access failure',async()=>{
  resetCache()
  let calls=0
  const mock=async()=>{calls++;return new Response(null,{status:403})}
  assert.equal((await lookup(q,mock))[0],401)
  assert.equal((await lookup({...q,initData:'signed-fixture'},mock))[0],403)
  assert.equal(calls,1)
  assert.equal(await available(mock),false)
})
test('missing times rejected and actual arrival preserved',()=>{
  assert.deepEqual(parseFlights([{number:'AF188',departure:{airport:{iata:'CDG'}},arrival:{airport:{iata:'HKG'}}}]),[])
  const actual={time:row.arrival,actual:true}
  assert.deepEqual(mergeFacts({...row,arr:actual},{...row,arr:{time:row.arrival+120000,actual:false}}).arr,actual)
})
test('reset invalidates both callers of pending request',async()=>{
  resetCache()
  const mock=async()=>Response.json({data:[]})
  const ask=()=>lookup({...q,key:'mock'},mock)
  const pair=[ask(),ask()]
  resetCache()
  for(const result of await Promise.all(pair))assert.equal(result[0],409)
})

test('TK2 rejection has no flight rows and keeps provider error code',async()=>{
  resetCache()
  const result=await lookup({number:'TK2',date:'2026-12-20',proxy:true,key:'demo-invalid'},async()=>Response.json({error:'provider_401'},{status:403}))
  assert.deepEqual(result,[403,undefined,'provider_401'])
})

test('OAG recovery excluded, outGate is not takeoff, diversion suppresses arrival',()=>{
  const x={carrier:{iata:'TK'},flightNumber:2,departure:{airport:{iata:'JFK'},date:{utc:'2026-12-20'},time:{utc:'12:00'}},arrival:{airport:{iata:'IST'},date:{utc:'2026-12-21'},time:{utc:'01:00'}}}
  const s={state:'Scheduled',equipment:{aircraftRegistrationNumber:'TC-ABC'},departure:{estimatedTime:{outGateTimeliness:'Delayed'},actualTime:{outGate:{utc:'2026-12-20T12:15Z'}}},arrival:{baggage:'4',actualTime:{onGround:{utc:'2026-12-21T01:15Z'}}}}
  x.statusDetails=[{irregularOperationType:'Recovery'},s]
  const [row]=parseFlights([x])
  assert.equal(row.status,'Задержан')
  assert.equal(row.registration,'TC-ABC')
  assert.equal(row.dep,undefined)
  assert.equal(row.baggage,'4')
  s.irregularOperationType='Diversion'
  const [diverted]=parseFlights([x])
  assert.equal(diverted.arr,undefined)
  assert.equal(diverted.baggage,'')
})
