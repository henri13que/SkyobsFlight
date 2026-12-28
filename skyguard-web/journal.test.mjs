import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {restorePeriod,monthly,profile,totals,confirmed,futureAt,tail,report,exportCsv,readJournal,tracking,reconcile,scheduled} from './journal.mjs'
const ports=JSON.parse(readFileSync(new URL('./catalog.json',import.meta.url))).airports
const today='2026-12-19'
const data=readJournal(readFileSync(new URL('../docs/myfr24-example.csv',import.meta.url),'utf8'),ports,today)
test('same fixture as Android',()=>{
  assert.equal(data.rows.length,2)
  assert.equal(data.repeats,1)
  assert.equal(data.skipped,1)
  assert.equal(reconcile(data.rows,data.rows,false,'add').added,0)
})
const plan=readJournal('Date,From,To,Flight number,Dep time,Duration\n2027-01-01,ABC / XYZ (CDG/LFPG),VHHH/HKG,AF0188,10:10,11:30',ports,today).rows[0]
test('separate choices preserve manual and skipped records',()=>{
  const manual={...data.rows[0],imported:false},before=[manual,...data.rows.slice(1),plan]
  assert.deepEqual(reconcile(before,[],true,'skip').list,[plan])
  assert.deepEqual(reconcile(before,[manual],false,'replace').list,[manual])
  assert.equal(plan.from,'CDG')
  assert.equal(scheduled(plan,ports).arrival-scheduled(plan,ports).departure,690*60000)
})
test('idempotent scheduling, no deletion of independent flights',()=>{
  const now=Date.parse(today)
  const first=tracking([],[],[plan],ports,now)
  assert.equal(first.length,1)
  assert.deepEqual(tracking(first,[plan],[plan],ports,now),first)
  assert.deepEqual(tracking(first,[plan],[],ports,now),[])
  const manual={...first[0],journalOwner:undefined}
  assert.deepEqual(tracking([manual],[plan],[],ports,now),[manual])
})

test('year grouping, directional rankings and unknown duration',()=>{
  const reverse={...plan,day:'2025-02-03',from:plan.to,to:plan.from,minutes:0}
  const summary=report([plan,reverse,plan],ports)
  assert.deepEqual(summary.years.map(y=>[y.year,y.count,y.timed]),[['2027',2,2],['2025',1,0]])
  assert.equal(summary.rankings[0][1].get('CDG → HKG'),2)
  assert.equal(summary.shortest,plan)
  assert.equal(summary.longest,plan)
})
test('export reimports selected rows and omits private notes',()=>{
  const csv=exportCsv([{...plan,airline:'=1+2',notes:'private-note'}])
  assert.ok(csv.includes("'=1+2"))
  assert.ok(!csv.includes('private-note'))
  const [row]=readJournal(csv,ports,today).rows
  for(const key of ['number','from','to','minutes','day'])assert.equal(row[key],plan[key])
})

test('profile shares totals only, counts distinct airframes and months',()=>{
  const rows=[{...plan,registration:'F-ABCD'},{...plan,day:'2027-02-01',registration:'fabcd'}]
  const summary=profile(rows,totals(rows,ports)).join()
  assert.match(summary,/Повторных бортов · 1/)
  assert.doesNotMatch(summary,/ABCD|CDG|HKG|AF0188/)
  assert.deepEqual(monthly(rows),[1,1,0,0,0,0,0,0,0,0,0,0])
  assert.equal(tail('UNKNOWN'),'')
})
test('midnight is evaluated in airport zone',()=>{
  const now=Date.parse('2026-01-01T23:00:00Z')
  assert.ok(futureAt('2026-01-01','20:00','America/New_York','2026-01-01',now))
  assert.ok(!futureAt('2026-01-02','05:00','Asia/Tokyo','2026-01-01',now))
})
test('partial rollback preserves the other section',()=>{
  const past={...plan,future:false,day:'2020-01-01'}
  assert.deepEqual(restorePeriod([plan],[past],false),[plan,past])
  assert.deepEqual(restorePeriod([past],[plan],true),[past,plan])
  assert.deepEqual(restorePeriod([plan],[{...plan,future:false}],false),[plan])
})
test('alternate number requires the same registration and unique leg',()=>{
  const card=scheduled(plan,ports),actual={...card,number:'ZZ123',registration:'FGABC',arr:{time:card.arrival,actual:true}}
  const check=rows=>confirmed([{...plan,registration:'F-GABC'}],rows,ports,card.arrival+1)[0].future
  assert.equal(check([actual]),false)
  assert.equal(check([actual,{...actual,number:'ZZ222'}]),true)
  assert.equal(check([{...actual,registration:'GABCD'}]),true)
  assert.equal(check([{...actual,number:plan.number,departure:card.departure+60000}]),false)
})
test('only matching actual arrival closes plan',()=>{
  const card=scheduled(plan,ports),now=card.arrival+10000
  const lookup=overrides=>confirmed([plan],[{...card,arr:{time:card.arrival,actual:true},...overrides}],ports,now)[0].future
  assert.equal(lookup({}),false)
  assert.equal(lookup({number:'ZZ123'}),true)
  assert.equal(lookup({arr:{time:card.arrival,actual:false}}),true)
  assert.equal(lookup({status:'Изменён маршрут'}),true)
})

import {connection,chains} from './routes.mjs'
test('automatic transfer under 24h, cancellation, revised overlap and airport change',()=>{
  const a={from:'LHR',to:'CDG',departure:1,arrival:1000}
  const b={from:'ORY',departure:86400999,arrival:99999999}
  assert.match(connection(a,b),/Смена аэропорта/)
  assert.equal(chains([b,a],5000).length,1)
  assert.equal(connection(a,{...b,departure:86401000}),'')
  assert.equal(connection(a,{...b,status:'Отменён'}),'')
  assert.match(connection({...a,arr:{time:86401000}},b),/Риск/)
  assert.equal(connection(a,{...b,departure:900}),'')
})

test('Android journal transfer preserves 19 columns, airport aliases and long notes',()=>{
  const input='Date,Flight number,From,To,Dep time,Arr time,Duration,Airline,Aircraft,Registration,Seat type,Flight class,Seat number,Flight reason,Note,Dep_id,Arr_id,Airline_id,Aircraft_id,SourceFrom,SourceTo,CsvMinutes\n2024-01-01,AF123,CDG,JFK,15:00,17:00,08:00,Air France (AF/AFR),Airbus A320 (A320),F-TEST,2,1,14B,3,"a,b\n'+ 'x'.repeat(150)+'",11,22,33,44,PARX,,420'
  const [leg]=readJournal(input,ports,today).rows
  assert.equal(leg.note.length,154)
  assert.equal(leg.sourceFrom,'PARX')
  assert.equal(leg.equipmentCode,'A320')
  assert.equal(leg.airlineCodes,'AF/AFR')
  assert.equal(leg.aircraftId,'44')
  assert.deepEqual(readJournal(exportCsv([leg]),ports,today).rows,[leg])
  const old={...leg,seatNumber:'15B',registration:'',note:''}
  const fill=reconcile([old],[leg,{...leg,day:'2024-02-01'}],false,'fill')
  assert.equal(fill.list.length,1)
  assert.equal(fill.list[0].seatNumber,'15B')
  assert.equal(fill.list[0].note,leg.note)
  assert.equal(fill.list[0].registration,'F-TEST')
  assert.equal(reconcile(fill.list,[leg],false,'fill').updated,0)
})
test('undo a link without touching unrelated departures',async()=>{
  const {repairRows}=await import('./journal.mjs')
  const row={day:'2024-01-01',from:'CDG',to:'JFK',sourceFrom:'PARX',minutes:480,csvMinutes:420}
  const other={...row,sourceFrom:undefined,day:'2024-02-01'}
  const change=repairRows([row,other],ports,'PARX','PARX')
  assert.equal(change.next[0].minutes,420)
  assert.equal(change.next[0].from,'PARX')
  assert.equal(change.next[1],other)
})

test('conflicting flight numbers need explicit assignment',()=>{
  const saved={day:'2026-01-01',from:'CDG',to:'IST',clock:'13:00',number:'AF123',future:false}
  const row={...saved,number:'TK111',model:'A320',registration:'F-TEST'}
  const initial=reconcile([saved],[row],false,'fill')
  assert.equal(initial.conflicts.length,1)
  assert.equal(initial.updated,0)
  const chosen=reconcile([saved],[row],false,'fill',new Map([[row,saved]]))
  assert.equal(chosen.list[0].number,'AF123')
  assert.equal(chosen.models,1)
  assert.equal(chosen.tails,1)
})

test('shared 22-column exchange, duplicate codeshare and explicit conflict resolution',()=>{
  const sample=readJournal(readFileSync(new URL('../docs/myfr24-exchange.csv',import.meta.url),'utf8'),ports,today)
  assert.equal(sample.rows.length,4)
  assert.equal(sample.repeats,1)
  assert.equal(sample.rows.filter(r=>r.future).length,1)
  assert.deepEqual(readJournal(exportCsv(sample.rows),ports,today).rows,sample.rows)
  const row=sample.rows[0],one={...row,model:'',registration:''},two={...one,number:'XY21'}
  const pending=reconcile([one,two],[row],false,'fill')
  assert.equal(pending.updated,0)
  assert.equal(pending.conflicts.length,1)
  const selected=reconcile([one,two],[row],false,'fill',new Map([[row,two]]))
  assert.equal(selected.updated,1)
  assert.equal(selected.list[0].model,'')
  assert.equal(selected.list[1].model,row.model)
  assert.equal(reconcile([],sample.rows,false,'fill').unmatched,3)
  assert.equal(data.reasons['неверная дата'],1)
})

test('auto-detects and parses Flighty, byAir, OpenFlights and App in the Air exports',()=>{
  const flightyCsv=[
    'Date,Airline,Flight,From,To,Dep Terminal,Dep Gate,Arr Terminal,Arr Gate,Canceled,Diverted To,Gate Departure (Scheduled),Gate Departure (Actual),Take off (Scheduled),Take off (Actual),Landing (Scheduled),Landing (Actual),Gate Arrival (Scheduled),Gate Arrival (Actual),Aircraft Type Name,Tail Number,PNR,Seat,Seat Type,Cabin Class,Flight Reason,Notes,Flight Flighty ID',
    '2026-01-15,LH,400,FRA,JFK,1,Z15,1,4,false,,2026-01-15T11:00,2026-01-15T11:05,2026-01-15T11:20,2026-01-15T11:22,2026-01-15T13:45,2026-01-15T13:50,2026-01-15T13:55,2026-01-15T14:00,Boeing 747-8,D-ABYT,ABC123,12A,WINDOW,BUSINESS,WORK,Upper deck,fl-1',
    '2026-01-16,LH,401,JFK,FRA,1,,1,,true,,2026-01-16T16:00,,,,,,,Boeing 747-8,D-ABYT,,12A,WINDOW,BUSINESS,WORK,,fl-2',
  ].join('\n')
  const f=readJournal(flightyCsv,ports,today)
  assert.equal(f.source,'Flighty')
  assert.equal(f.rows.length,1)
  assert.equal(f.skipped,1)
  assert.equal(f.rows[0].number,'LH400')
  assert.equal(f.rows[0].from,'FRA')
  assert.equal(f.rows[0].to,'JFK')
  assert.equal(f.rows[0].clock,'11:05')
  assert.equal(f.rows[0].landing,'14:00')
  assert.equal(f.rows[0].minutes,535)
  assert.equal(f.rows[0].model,'Boeing 747-8')
  assert.equal(f.rows[0].registration,'D-ABYT')
  assert.equal(f.rows[0].seatNumber,'12A')
  assert.equal(f.rows[0].seat,'Window')
  assert.equal(f.rows[0].cabin,'Business')
  assert.equal(f.rows[0].reason,'Business')
  assert.equal(f.rows[0].note,'Upper deck')
  assert.equal(f.rows[0].importSource,'Flighty')

  const byAirCurrent=[
    'flight_code,departure_airport_code,arrival_airport_code,scheduled_departure,scheduled_arrival,actual_departure,actual_arrival,booking_code,seat_number,seat_type,seat_class,purpose,notes,ownership,byair_flight_id,byair_codeshare_id',
    'SU 100,SVO,LED,2026-02-10 08:00,2026-02-10 09:25,2026-02-10 08:05,2026-02-10 09:30,XYZ789,4F,window,economy,leisure,Morning hop,MINE,ba-1,',
  ].join('\n')
  const ba=readJournal(byAirCurrent,ports,today)
  assert.equal(ba.source,'byAir')
  assert.equal(ba.rows.length,1)
  assert.equal(ba.rows[0].day,'2026-02-10')
  assert.equal(ba.rows[0].number,'SU100')
  assert.equal(ba.rows[0].clock,'08:05')
  assert.equal(ba.rows[0].landing,'09:30')
  assert.equal(ba.rows[0].minutes,85)
  assert.equal(ba.rows[0].seatNumber,'4F')
  assert.equal(ba.rows[0].seat,'Window')
  assert.equal(ba.rows[0].cabin,'Economy')
  assert.equal(ba.rows[0].reason,'Leisure')
  assert.equal(ba.rows[0].importSource,'byAir')

  const byAirLegacy=[
    'flight_date,departure_time,arrival_time,flight_code,departure_airport_code,arrival_airport_code,seat_number,seat_type,seat_class,purpose,notes,byair_flight_id',
    '2025-11-05,14:10,16:40,TK414,SVO,IST,18A,aisle,business,business,,ba-legacy-1',
  ].join('\n')
  const bal=readJournal(byAirLegacy,ports,today)
  assert.equal(bal.source,'byAir')
  assert.equal(bal.rows[0].day,'2025-11-05')
  assert.equal(bal.rows[0].number,'TK414')
  assert.equal(bal.rows[0].clock,'14:10')
  assert.equal(bal.rows[0].landing,'16:40')

  const openFlightsCsv=[
    'Date,From,To,Flight_Number,Airline,Distance,Duration,Seat,Seat_Type,Class,Reason,Plane,Registration,Trip,Note,From_OID,To_OID,Airline_OID,Plane_OID',
    '2024-06-15 14:30,JFK,LHR,BA177,British Airways,3451,07:25,11A,W,C,B,Boeing 777-200,G-YMMB,,Overnight,3797,507,1355,100',
    '20.07.2024,CDG,IST,AF1390,Air France,1400,03:30,22C,A,Y,L,Airbus A320,F-GKXM,,Summer,1382,1701,137,200',
  ].join('\n')
  const ofl=readJournal(openFlightsCsv,ports,today)
  assert.equal(ofl.source,'OpenFlights')
  assert.equal(ofl.rows.length,2)
  assert.equal(ofl.rows[0].day,'2024-06-15')
  assert.equal(ofl.rows[0].clock,'14:30')
  assert.equal(ofl.rows[0].minutes,445)
  assert.equal(ofl.rows[0].model,'Boeing 777-200')
  assert.equal(ofl.rows[0].registration,'G-YMMB')
  assert.equal(ofl.rows[0].seatNumber,'11A')
  assert.equal(ofl.rows[0].seat,'Window')
  assert.equal(ofl.rows[0].cabin,'Business')
  assert.equal(ofl.rows[0].reason,'Business')
  assert.equal(ofl.rows[0].depId,'3797')
  assert.equal(ofl.rows[1].day,'2024-07-20')
  assert.equal(ofl.rows[1].cabin,'Economy')
  assert.equal(ofl.rows[1].seat,'Aisle')
  assert.equal(ofl.rows[1].importSource,'OpenFlights')

  const aitaTxt=[
    'user:',
    'uuid-1',
    'trips:',
    'Ownership.MINE;trip-1',
    'flights:',
    'BUSINESS;14C;None;None;None;None;search;EY;1261;A321;SVO;IST;2025-05-10T09:00:00;2025-05-10T13:30:00;2025-05-10T09:00:00;2025-05-10T13:30:00;2025-05-01T10:00:00',
    'hotels:',
    'Hotel One',
    'Ownership.OTHER;trip-2',
    'flights:',
    'ECONOMY;20A;None;None;None;None;search;LH;100;A320;FRA;MUC;2025-06-01T08:00:00;2025-06-01T09:00:00;2025-06-01T08:00:00;2025-06-01T09:00:00;2025-05-01T10:00:00',
    'hotels:',
  ].join('\n')
  const aita=readJournal(aitaTxt,ports,today)
  assert.equal(aita.source,'App in the Air')
  assert.equal(aita.rows.length,1)
  assert.equal(aita.rows[0].day,'2025-05-10')
  assert.equal(aita.rows[0].from,'SVO')
  assert.equal(aita.rows[0].to,'IST')
  assert.equal(aita.rows[0].number,'EY1261')
  assert.equal(aita.rows[0].clock,'12:00')
  assert.equal(aita.rows[0].landing,'16:30')
  assert.equal(aita.rows[0].minutes,270)
  assert.equal(aita.rows[0].model,'A321')
  assert.equal(aita.rows[0].seatNumber,'14C')
  assert.equal(aita.rows[0].cabin,'Business')
  assert.equal(aita.rows[0].importSource,'App in the Air')
})
