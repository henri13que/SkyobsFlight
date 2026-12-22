import test from 'node:test'
import assert from 'node:assert/strict'
import {lookup,parseOag,resetCache} from './provider.mjs'
import {instant,wall,connection} from './routes.mjs'
import {subscriptions} from './bot.mjs'
const input={key:'mock-key',number:'AF0188',from:'CDG',to:'HKG',date:'2026-12-31'}
const endpoint=(iata,utc,time)=>({airport:{iata},date:{utc,local:utc},time:{utc:time}})
const fixture={carrier:{iata:'AF'},flightNumber:188,departure:endpoint('CDG',input.date,'22:00'),arrival:endpoint('HKG','2027-01-01','04:00'),statusDetails:[{state:'InAir',arrival:{estimatedTime:{inGate:{utc:'2027-01-01T04:15:00Z'}}}}]}
const [row]=parseOag([fixture],input,1)
test('DST gaps and overlaps, arrival in next year, transfers',()=>{
  assert.throws(()=>instant('2026-03-29T02:30','Europe/Paris'))
  assert.throws(()=>instant('2026-10-25T02:30','Europe/Paris'))
  assert.equal(wall(row.arrival,'Asia/Hong_Kong'),'2027-01-01T12:00')
  const outbound={from:'HKG',departure:row.arrival+7200000}
  assert.match(connection({...row,arr:undefined},outbound),/2 ч/)
  assert.match(connection(row,outbound),/1 ч 45 мин/)
})
test('provider matches leading zeros, plan and estimate remain separate',()=>{
  assert.equal(row.arr.time-row.arrival,900000)
  assert.equal(row.status,'В полёте')
  assert.deepEqual(parseOag([fixture],{...input,to:'ABC'},1),[])
})
test('key not in URL, deduplicates, limits, reports CORS',async()=>{
  let calls=0
  const mock=async(url,options)=>{
    assert.ok(!url.includes(input.key))
    assert.equal(options.headers['Subscription-Key'],input.key)
    calls++
    return Response.json({data:[fixture]})
  }
  for(let i=0;i<2;i++)assert.equal((await lookup(input,mock))[0],200)
  assert.equal(calls,1)
  for(let i=0;i<4;i++)await lookup({...input,number:'AF'+i},mock)
  assert.equal((await lookup(input,mock))[0],429)
  resetCache()
  assert.equal((await lookup(input,async()=>{throw Error()}))[0],503)
})
test('private bot commands, changes only, unsubscribe and isolation',async()=>{
  const bot=subscriptions({clock:()=>row.departure,allowed:new Set([1,2]),airports:{CDG:['','','Europe/Paris'],HKG:['','','Asia/Hong_Kong']}})
  assert.equal(bot.add(3,row),false)
  assert.match(bot.command(1,'/start'),/Mini App/)
  assert.ok(bot.add(1,row))
  assert.match(bot.command(1,'/list'),/AF188/)
  assert.doesNotMatch(bot.command(2,'/list'),/AF188/)
  const sent=[]
  const tick=gate=>bot.tick('',async(id,text)=>sent.push([id,text]),async()=>[200,[{...row,gate}]])
  await tick('A');await tick('A');await tick('B')
  assert.equal(sent.length,2)
  bot.command(1,'/stop_1');await tick('C')
  assert.equal(sent.length,2)
})
