import assert from 'node:assert/strict'
import test from 'node:test'
import {readFileSync} from 'node:fs'
import {classifier,equipment,atlas,frame,romanMonths,world} from './stats.mjs'
import {readJournal,monthly,report,totals} from './journal.mjs'
import {transportHelp} from './sources.mjs'

const read=path=>readFileSync(new URL(path,import.meta.url),'utf8')
const catalog=JSON.parse(read('catalog.json'))
const {airports,aircraft}=catalog
test('Web reads the same aircraft and region definitions as Android',()=>{
  const rules=read('../app/src/main/assets/journal-aircraft.tsv').trim().split(/\r?\n/).filter(line=>!line.startsWith('#')).map(line=>line.split('\t'))
  assert.deepEqual(aircraft,rules)
  const mapping=new Map(read('../app/src/main/assets/journal-continents.txt').trim().split(/\r?\n/).map(row=>row.split(' ')))
  for(const [k,p] of Object.entries(airports)){
    assert.match(p[7],/^(EU|AS|SA|NA|AF|OC|AN)$/)
    assert.equal(p[7],mapping.get(k))
  }
})
test('Families collapse cabin and equipment aliases, types preserve the model',()=>{
  const group=classifier(aircraft)
  const rows=['Airbus A319-100','A319ceo','Airbus A320','A320-214','A20N','A321LR','A321-251NX','Airbus A321neo (A21N)','B738','Boeing 737-8AS','B38M','Boeing 777','B77W','FutureJet 777',' ()'].map(model=>({model}))
  const data=equipment(rows,aircraft)
  assert.deepEqual(data.families,[['Airbus A320',8],['Boeing 737',3],['Boeing 777',2]])
  assert.deepEqual(Object.fromEntries(data.byFamily('Airbus A320')),{A319ceo:2,A320ceo:2,A320neo:1,A321neo:3})
  assert.equal(data.unmapped,1);assert.equal(data.recognized,14)
  assert.equal(group('Boeing 737 MAX 8').type,'737 MAX 8')
  assert.equal(group('Boeing 777-300ER').type,'777-300ER')
  assert.equal(group('Boeing 777').type,'Boeing 777 · серия не указана')
  assert.equal(group('E75L').type,group('Embraer ERJ-175').type)
  assert.equal(group('Airbus A220-300').type,group('BCS3').type)
  assert.equal(group('UNKNOWN'),null)
  assert.equal(group('Airbus A321XLR').type,'A321neo')
})
test('Historic imported and newly entered aircraft feed the same statistics; future stays separate',()=>{
  const data=readJournal('Date,From,To,Aircraft\n2026-09-12,CDG,HKG,Airbus A320 (A320)\n2026-01-01,HKG,CDG,A320-200\n2027-01-01,HKG,TPE,A319',airports,'2026-12-21')
  const rows=data.rows.filter(r=>!r.future)
  assert.deepEqual(romanMonths,'I II III IV V VI VII VIII IX X XI XII'.split(' '))
  assert.deepEqual(monthly(rows),[1,0,0,0,0,0,0,0,1,0,0,0])
  assert.deepEqual(equipment(rows,aircraft).types,[['A320ceo',2]])
  assert.equal(report(rows,airports).years[0].count,2)
})
test('Atlas keeps unique routes, missing airports and both sides of the dateline',()=>{
  const rows=[{from:'APW',to:'NAN'},{from:'APW',to:'NAN'},{from:'NAN',to:'HKG'},{from:'KONG',to:'CDG'}]
  const before=totals(rows.map(r=>({...r,minutes:10})),airports)
  const pacific=atlas(rows,airports,'OC')
  assert.equal(pacific.airports.length,2)
  assert.equal(pacific.routes.length,1)
  assert.equal(atlas(rows,airports,'AF').region,null)
  assert.deepEqual(pacific.missing,['KONG'])
  const box=frame(pacific.airports,true)
  assert.ok(box.width<40)
  for(const p of pacific.airports)assert.ok(Math.abs(((p[4]-box.lon+540)%360)-180)<box.width/2)
  const ops=[],ctx=new Proxy({},{get:(obj,name)=>(...args)=>ops.push([name,...args])})
  const canvas={getContext:()=>ctx,setAttribute:()=>{}}
  world(canvas,rows,catalog,'OC')
  assert.equal(ops.filter(([name])=>name==='arc').length,2)
  assert.ok(ops.every(([, ...coords])=>coords.every(Number.isFinite)))
  assert.deepEqual(before,totals(rows.map(r=>({...r,minutes:10})),airports))
})
test('Connection hint explains CORS without blaming a key or promising direct access',()=>{
  for(const k of ['oag','yandex','sky']){
    const note=transportHelp(k,true,'skyobs.pages.dev')
    assert.ok(note.blocked)
    assert.match(note.text,/CORS/);assert.match(note.text,/Через SkyObs/)
  }
  assert.equal(transportHelp('rapid',true,'skyobs.pages.dev').blocked,false)
  assert.equal(transportHelp('adsb',true,'skyobs.pages.dev').blocked,false)
  assert.match(transportHelp('oag',false,'127.0.0.1').text,/Локальный/)
})

import {repairRows,reconcile} from './journal.mjs'
import {buildYearReviewStats,carrierName,compareYears,timeBreakdown} from './stats.mjs'
import {buildTripGroups,createManualTripGroup,detachAutoTrip,formatFreshnessState,ungroupManualTrip} from './routes.mjs'
test('compareYears and timeBreakdown separate block time and airborne time with denominators',()=>{
  const rows=[
    {day:'2025-01-10',from:'VKO',to:'IST',minutes:240,airborne:210},
    {day:'2025-06-15',from:'IST',to:'JFK',minutes:660},
    {day:'2026-02-01',from:'CDG',to:'LHR',minutes:0},
  ]
  const yrs=compareYears(rows)
  assert.deepEqual(yrs.map(y=>y.year),['2026','2025'])
  assert.equal(yrs[1].count,2)
  assert.equal(yrs[1].minutes,900)
  assert.equal(yrs[1].timed,2)
  assert.equal(yrs[1].airborne,210)
  assert.equal(yrs[1].airborneCount,1)
  assert.deepEqual(timeBreakdown(rows),{blockMinutes:900,blockCount:2,airMinutes:210,airCount:1,total:3})
})
test('atlas and world return airportCodes and hitPoints for click drilldown',()=>{
  const rows=[{from:'CDG',to:'IST'}]
  const data=atlas(rows,airports)
  assert.deepEqual(data.airportCodes.sort(),['CDG','IST'])
  const ctx=new Proxy({},{get:()=>()=>{}})
  const rendered=world({getContext:()=>ctx,setAttribute:()=>{}},rows,catalog)
  assert.equal(rendered.hitPoints.length,2)
  assert(rendered.hitPoints.every(p=>p.code&&Number.isFinite(p.x)&&Number.isFinite(p.y)))
})
test('Same IATA in different eras cannot override the named airline',()=>{
  const group=(airline,number)=>carrierName({airline,number},catalog.airlines,true)
  assert.equal(group('Ryanair UK','RK44'),'Ryanair Group')
  assert.equal(group('Air Afrique','RK44'),'Air Afrique')
  assert.equal(group('Pulkovo Aviation','FV101'),'Aeroflot Group')
  assert.equal(group('First Choice Airways','DP101'),'First Choice Airways')
  assert.equal(group('Transaero Airlines','UN101'),'Transaero Airlines')
})
test('New CSV can fill gaps without overwriting saved models',()=>{
  const base={day:'2024-01-01',from:'CDG',to:'JFK',number:'AF1',clock:'15:00',future:false,imported:true,model:'A320'}
  const updated=reconcile([base],[{...base,model:'B777',registration:'F-TEST'}],false,'add')
  assert.equal(updated.updated,1)
  assert.equal(updated.list[0].model,'A320')
  assert.equal(updated.list[0].registration,'F-TEST')
  assert.equal(reconcile(updated.list,[base],false,'add').updated,0)
})
test('Airport links correct the local duration and disallow duplicate segments',()=>{
  const row={day:'2024-01-01',from:'PARX',to:'JFK',number:'AF1',clock:'15:00',landing:'17:00',minutes:420,imported:true}
  const {next,changed}=repairRows([row],catalog.airports,'PARX','CDG')
  assert.equal(next[0].minutes,480)
  assert.equal(changed,1)
  assert.equal(row.minutes,420)
  assert.throws(()=>repairRows([row,...next],catalog.airports,'PARX','CDG'))
})
test('Manual trip grouping merges distant flights and split breaks both manual and auto groups',()=>{
  const now=Date.UTC(2026,11,28,10,0)
  const h=n=>now+n*3600000
  const f1={id:'f1',number:'SU2404',from:'SVO',to:'FCO',departure:h(24),arrival:h(27)}
  const f2={id:'f2',number:'AZ100',from:'FCO',to:'MXP',departure:h(29),arrival:h(30)}
  const f3={id:'f3',number:'SU2405',from:'FCO',to:'SVO',departure:h(240),arrival:h(244)}
  // Auto groups f1 + f2
  const auto=buildTripGroups([f1,f2,f3],now)
  assert.equal(auto.length,2)
  assert.deepEqual(auto[0].legs.map(r=>r.id),['f1','f2'])
  // Manual groups f1 + f3 with custom title
  const manualState=createManualTripGroup({groups:[],detachedIds:[]},'Rome trip',['f1','f3'])
  const manual=buildTripGroups([f1,f2,f3],now,manualState)
  assert.equal(manual.length,2)
  assert.equal(manual[0].title,'Rome trip')
  assert.deepEqual(manual[0].legs.map(r=>r.id),['f1','f3'])
  // Ungroup splits manual group and detaches underlying auto link
  const ungrouped=ungroupManualTrip(manualState,manual[0].manualGroupId)
  assert.equal(buildTripGroups([f1,f2,f3],now,ungrouped).length,3)
  // Detaching auto chain splits f1 + f2
  const splitAuto=buildTripGroups([f1,f2],now,detachAutoTrip({groups:[],detachedIds:[]},['f1','f2']))
  assert.equal(splitAuto.length,2)
})
test('buildYearReviewStats and formatFreshnessState produce accurate summaries',()=>{
  const rows=[
    {day:'2026-03-10',from:'SVO',to:'FCO',number:'SU2404',airline:'Aeroflot',minutes:230,model:'Airbus A321'},
    {day:'2026-06-15',from:'SVO',to:'HND',number:'SU260',airline:'Aeroflot',minutes:580,model:'Airbus A350'},
  ]
  const rev=buildYearReviewStats(rows,catalog,'2026')
  assert.equal(rev.periodLabel,'2026')
  assert.equal(rev.flightsCount,2)
  assert.equal(rev.airportsCount,3)
  assert.equal(rev.countriesCount,3)
  assert.equal(rev.totalMinutes,810)
  assert.ok(rev.totalKm>9000)
  assert.ok(rev.earthLaps>0.2)
  assert.equal(rev.longestRoute,'SVO → HND')
  assert.match(rev.topAirline,/Aeroflot/)

  const now=Date.UTC(2026,11,28,12,0)
  assert.equal(formatFreshnessState({online:false,lastSyncAt:now-60000,now,hasRealFlights:true,en:true}).tone,'offline')
  assert.equal(formatFreshnessState({online:true,lastSyncAt:now-300000,now,hasRealFlights:true,en:false}).tone,'fresh')
  assert.equal(formatFreshnessState({online:true,lastSyncAt:now-7200000,now,hasRealFlights:true,en:true}).tone,'stale')
})
