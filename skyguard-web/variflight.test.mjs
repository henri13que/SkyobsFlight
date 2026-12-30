import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {personalRequest,airportLocalTime,variFlightStatus} from './personal-api.mjs'
import {airportZone} from './airport-zones.mjs'
import {shareText,flight} from './model.mjs'

const key='demo-variflight-key'
const ask=(args,result)=>personalRequest('variflight',args,key,async()=>Response.json({jsonrpc:'2.0',id:1,result}))
const row=extra=>({FlightNo:'SU2136',FlightDepcode:'SVO',FlightArrcode:'IST',FlightDeptimePlanDate:'2026-12-24 09:00:00',FlightArrtimePlanDate:'2026-12-24 14:05:00',FlightState:'计划',...extra})
const one=async extra=>(await ask({number:'SU2136',date:'2026-12-24'},{structuredContent:{data:[row(extra)]}})).data.rows[0]

test('VariFlight times are read as local time of each airport',async()=>{
  const r=await one()
  assert.equal(r.departure,Date.UTC(2026,11,24,6,0))
  assert.equal(r.arrival,Date.UTC(2026,11,24,11,5))
  assert.equal(r.status,'По расписанию')
  assert.equal(flight(r).number,'SU2136')
  assert.match(shareText(r,'Europe/Moscow'),/VariFlight/)
  // Lands earlier by the local clock than it took off.
  const jfk=await ask({number:'SU100',date:'2026-07-01'},{structuredContent:{data:[row({FlightNo:'SU100',FlightArrcode:'JFK',FlightDeptimePlanDate:'2026-07-01 14:20:00',FlightArrtimePlanDate:'2026-07-01 14:10:00'})]}})
  assert.equal(jfk.data.rows.length,1)
  assert.equal(jfk.data.rows[0].arrival-jfk.data.rows[0].departure,(6*60+50)*60000)
})

test('clock changes, unknown airports and unusable values',()=>{
  const at=(...a)=>new Date(airportLocalTime(...a)).toISOString().slice(0,16)
  assert.equal(at('2026-10-25 02:30','CDG',7200),'2026-10-25T00:30')
  assert.equal(at('2026-10-25 02:30','CDG',3600),'2026-10-25T01:30')
  assert.equal(at('2026-10-25 12:00','CDG'),'2026-10-25T11:00')
  assert.equal(at('2026-03-29 02:30','CDG'),'2026-03-29T01:30')
  assert.equal(at('2026-12-24 09:00:00','QQQ','28800'),'2026-12-24T01:00')
  assert.equal(at('2026-12-24T09:00:00+0300','JFK'),'2026-12-24T06:00')
  for(const bad of ['','0000-00-00 00:00:00',null,'2026-12-24'])assert.equal(airportLocalTime(bad,'SVO'),undefined)
  // Without a zone the time is unknown. It must not be shown as UTC.
  assert.equal(airportLocalTime('2026-12-24 09:00','QQQ'),undefined)
  assert.equal(airportLocalTime('2026-12-24 09:00','QQQ',''),undefined)
})

test('zones cover the airport catalog',()=>{
  const {airports}=JSON.parse(readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
  assert.deepEqual(Object.keys(airports).filter(c=>(airports[c][2]||undefined)!==airportZone(c)),[])
})

test('every documented V3 status and the Chinese ones are translated',()=>{
  const expected={
    'По расписанию':['schedule','scheduled','计划'],'Задержан':['delay','delayed','延误'],
    'Отменён':['cancel','cancelled','cancel in advance','取消','提前取消'],
    'Изменён маршрут':['diversion','return','diverted flight departure','diverted flight cancel','diverted flight arrival','returned flight departure','returned flight cancel','returned flight arrival','备降','返航','备降到达'],
    'В полёте':['departure','circling','circled','climbing','cruising','descending','landing','起飞'],
    'Приземлился':['arrival','arrived','landed','到达'],'Посадка':['boarding','正在登机'],'Посадка окончена':['登机结束'],'Регистрация':['值机'],
    'Статус не получен':['',null,'something new'],
  }
  for(const [label,words] of Object.entries(expected))for(const word of words)assert.equal(variFlightStatus(word),label,String(word))
})

test('actual and estimated times, desk, belt and diversion',async()=>{
  const late=await one({FlightState:'delay',FlightDeptimeReadyDate:'2026-12-24 10:30:00',CheckinTable:'12-16',BaggageID:'7'})
  assert.deepEqual(late.dep,{time:Date.UTC(2026,11,24,7,30),actual:false})
  assert.equal(late.status,'Задержан')
  assert.equal(late.checkIn,'12-16')
  assert.equal(late.baggage,'7')
  const landed=await one({FlightState:'arrival',FlightDeptimeDate:'2026-12-24 09:12:00',FlightDeptimeReadyDate:'2026-12-24 09:05:00',FlightArrtimeDate:'2026-12-24 14:01:00'})
  assert.deepEqual([landed.dep.actual,landed.arr],[true,{time:Date.UTC(2026,11,24,11,1),actual:true}])
  const diverted=await ask({number:'SU2136',date:'2026-12-24'},{structuredContent:{data:[
    row({FlightState:'diversion',LegFlag:0,FlightArrtimeDate:'2026-12-24 14:01:00'}),
    row({LegFlag:1,FlightArrcode:'ESB'}),row({LegFlag:2,FlightDepcode:'ESB'})]}})
  assert.equal(diverted.data.rows.length,1)
  assert.equal(diverted.data.rows[0].status,'Изменён маршрут')
  assert.equal(diverted.data.rows[0].arr,undefined)
})

test('text answers in Python notation are understood',async()=>{
  const text="Flight details: {'code': 200, 'data': [{'FlightNo': 'SU2136', 'FlightDepcode': 'SVO', 'FlightArrcode': 'IST', 'FlightDeptimePlanDate': '2026-12-24 09:00:00', 'FlightArrtimePlanDate': '2026-12-24 14:05:00', 'FlightDepAirport': \"O'Hare\", 'FlightState': 'cancel', 'BoardGate': None, 'x': True}]}"
  const r=await ask({number:'SU2136',date:'2026-12-24'},{content:[{type:'text',text}]})
  assert.equal(r.data.rows[0].status,'Отменён')
  assert.equal(r.data.rows[0].gate,'')
})

test('vf_usr_ and sk-user- keys route to Chinese VariFlight MCP with Bearer auth and getFlightStatus',async()=>{
  const seen=[]
  const fetcher=async(url,init)=>{
    seen.push({url,headers:init.headers,body:JSON.parse(init.body)})
    return new Response(JSON.stringify({jsonrpc:'2.0',id:1,result:{structuredContent:{data:[{FlightNo:'TK410',FlightDepcode:'VKO',FlightArrcode:'IST',FlightDeptimePlanDate:'2026-12-29 00:35:00',FlightArrtimePlanDate:'2026-12-29 04:50:00',FlightState:'Boarding',BoardGate:'A12'}]}}}),{status:200})
  }
  for(const k of ['Bearer vf_usr_7K9M0000000000004Q2A','sk-user-demo0000000000001234']){
    const res=await personalRequest('variflight',{number:'TK410',date:'2026-12-29',from:'VKO',to:'IST'},k,fetcher)
    assert.equal(res.data.rows[0].status,'Посадка')
    assert.equal(res.data.rows[0].gate,'A12')
  }
  assert.equal(seen[0].url,'https://c-gw.variflight.com/chat_message/mcp/api')
  assert.equal(seen[0].headers.Authorization,'Bearer vf_usr_7K9M0000000000004Q2A')
  assert.equal(seen[0].body.params.name,'getFlightStatus')
  assert.equal(seen[1].url,'https://c-gw.variflight.com/chat_message/mcp/api')
  assert.equal(seen[1].headers.Authorization,'Bearer sk-user-demo0000000000001234')
  assert.equal(seen[1].body.params.name,'getFlightStatus')
})

test('VariFlight aircraft rotation query calls getFlightByAircraftNumber with aircraftNumber on Universal MCP',async()=>{
  const seen=[]
  const fetcher=async(url,init)=>{
    seen.push({url,headers:init.headers,body:JSON.parse(init.body)})
    return new Response(JSON.stringify({jsonrpc:'2.0',id:1,result:{structuredContent:{data:[{FlightNo:'TK409',FlightDepcode:'IST',FlightArrcode:'VKO',FlightDeptimePlanDate:'2026-12-28 20:00:00',FlightArrtimePlanDate:'2026-12-28 23:30:00',FlightState:'Arrived',AircraftNumber:'TC-JSK'}]}}}),{status:200})
  }
  const res=await personalRequest('variflight_mcp',{reg:'TC-JSK',date:'2026-12-28'},'vf_usr_7K9M0000000000004Q2A',fetcher)
  assert.equal(res.status,200)
  assert.equal(res.data.rows[0].number,'TK409')
  assert.equal(seen[0].url,'https://c-gw.variflight.com/chat_message/mcp/api')
  assert.equal(seen[0].body.params.name,'getFlightByAircraftNumber')
  assert.equal(seen[0].body.params.arguments.aircraftNumber,'TC-JSK')
})
