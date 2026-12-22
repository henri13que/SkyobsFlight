import test from 'node:test'
import assert from 'node:assert/strict'
import {createHmac} from 'node:crypto'
import {calendar,flight,timeline,shareText} from './model.mjs'
import {createApp,checkTelegram} from './server.mjs'

const row={number:'ZZ123',from:'CDG',to:'HKG',departure:100000,arrival:220000,terminal:'1'}
test('calendar exports only flight data with absolute UTC times',()=>{
  const a={...row,departure:Date.parse('2026-12-31T22:00Z'),arrival:Date.parse('2027-01-01T04:00Z'),trip:'secret',grant:{key:'private'}}
  const text=calendar([a,{...a,number:'AF188'}],a.departure)
  assert.equal(text.match(/BEGIN:VEVENT/g).length,2)
  assert.match(text,/DTSTART:20261231T220000Z\r\nDTEND:20270101T040000Z/)
  assert.doesNotMatch(text,/secret|private/)
  assert.ok(text.endsWith('END:VCALENDAR\r\n'))
  assert.throws(()=>calendar([{...a,terminal:'A\nB'}]))
})
test('share includes both dates and timezone, never secrets',()=>{
  const text=shareText({...row,departure:Date.parse('2026-12-31T22:00Z'),arrival:Date.parse('2027-01-01T04:00Z'),
    grant:{owner:'secret'},passenger:'private',demo:true},'UTC')
  for(const part of ['ZZ123','CDG → HKG','31.12.2026','01.01.2027','UTC','Учебный пример','Терминал прилёта · 1'])assert.ok(text.includes(part))
  assert.doesNotMatch(text,/secret|private/)
  assert.doesNotMatch(shareText({...row,terminal:''},'UTC'),/Терминал/)
})
test('validate flight and countdown boundaries',()=>{
  assert.throws(()=>flight({...row,to:row.from}))
  assert.throws(()=>flight({...row,arrival:row.departure}))
  assert.equal(timeline(row,99999).minutes,1)
  assert.equal(timeline(row,160000).progress,0.5)
  assert.equal(timeline(row,220000).minutes,0)
})
test('signed Telegram data, changed user and stale launch',()=>{
  const secret=createHmac('sha256','WebAppData').update('test').digest()
  const hash=createHmac('sha256',secret).update('auth_date=1000\nuser={"id":3}').digest('hex')
  const data='user={"id":3}&auth_date=1000&hash='+hash
  assert.ok(checkTelegram(data,'test',1000000))
  assert.ok(!checkTelegram(data.replace(':3',':4'),'test',1000000))
  assert.ok(!checkTelegram(data,'test',1301000))
  assert.ok(!checkTelegram(data+'&auth_date=1000','test',1000000))
})
test('only selected fields shared, revoke, expiration, other origin',async t=>{
  let now=100000
  const server=createApp({clock:()=>now})
  await new Promise(ok=>server.listen(0,'127.0.0.1',ok))
  t.after(()=>server.close())
  const base='http://127.0.0.1:'+server.address().port
  const post=(path,data,origin=base)=>fetch(base+'/'+path,{method:'POST',headers:{origin,'content-type':'application/json'},body:JSON.stringify(data)})
  assert.equal((await post('issue',row,'https://example.org')).status,403)
  const a=await (await post('issue',{...row,passenger:'hidden'})).json()
  assert.deepEqual(await (await post('view',{key:a.key})).json(),{...row,updated:now,expires:now+86400000})
  assert.equal((await post('revoke',{key:a.key,owner:'wrong'})).status,404)
  assert.equal((await post('revoke',a)).status,200)
  assert.equal((await post('view',a)).status,404)
  const b=await (await post('issue',row)).json()
  now+=86400000
  assert.equal((await post('view',b)).status,404)
})
