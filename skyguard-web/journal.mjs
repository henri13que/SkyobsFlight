import {uiFormat} from './i18n.mjs'
import {calendarDate,intlLocale} from './i18n.mjs'
import {drawProfile} from './stats.mjs'
import {encodeSkyobs,decodeSkyobs,decodeSkyobsDetailed,normalizeSkyobsRow,safeFlightMinutes} from './skyobs-backup.mjs'
export {world} from './stats.mjs'
import {wall,instant,km,connectionDuration} from './routes.mjs'
import {flight,readStored} from './model.mjs'
import {getWebLang,tr} from './i18n.mjs'
import {mirrorIosStorage,downloadOrShareFile} from './storage-io.mjs'
import {canNativeShare,iosShare} from './ios-bridge.mjs'
const route=r=>[r.day,r.from,r.to].join('/')
const num=n=>String(n||'').replace(/^([A-Z0-9]{2})0+(?=\d)/,'$1')
function indexJournalByRoute(rows){
  const map=new Map()
  if(!Array.isArray(rows))return map
  for(const r of rows){
    if(!r)continue
    const k=route(r)
    let bucket=map.get(k)
    if(!bucket){bucket=[];map.set(k,bucket)}
    bucket.push(r)
  }
  return map
}
function isDisputedJournalMatch(a,b){
  const numConflict=Boolean(a?.number&&b?.number&&num(a.number)!==num(b.number))
  const clockConflict=Boolean(a?.clock&&b?.clock&&a.clock!==b.clock)
  return numConflict||clockConflict
}
export const isPlannedJournalRow=r=>Boolean(typeof r?.future==='boolean'?r.future:r?.planned===true)
export const journalArrivalClock=r=>String(r?.landing||r?.arrivalClock||'').trim()
export function same(a,b){
  if(route(a)!==route(b))return false
  if(a.clock&&a.clock===b.clock)return true
  if(a.number&&b.number)return num(a.number)===num(b.number)
  return !a.clock||!b.clock
}
function parseRows(raw){
  const s=raw.replace(/^\uFEFF/,'').replace(/\r\n?/g,'\n')+'\n'
  const sep=s.split('\n',1)[0].includes(';')?';':','
  const rows=[]
  let quoted=false,value='',cols=[]
  for(let i=0;i<s.length;i++){
    const c=s[i]
    if(c==='"'){
      if(quoted&&s[i+1]==='"'){value+='"';i++}
      else quoted=!quoted
    }else if(!quoted&&(c===sep||c==='\n')){
      cols.push(value.trim());value=''
      if(c==='\n'){
        if(cols.length>1||cols[0])rows.push(cols)
        if(rows.length>10001)throw Error('limit')
        cols=[]
      }
    }else value+=c
  }
  if(quoted||!rows.length)throw Error('csv')
  return rows
}
const time=s=>{
  const m=/(?:^|[T\s])([01]?\d|2[0-3]):([0-5]\d)(?::[0-5]\d)?(?:Z|[+-]\d{2}:?\d{2})?$/.exec((s||'').trim())
  return m?m[1].padStart(2,'0')+':'+m[2]:''
}
function validIsoDate(y,mo,d){
  const iso=`${String(y).padStart(4,'0')}-${String(mo).padStart(2,'0')}-${String(d).padStart(2,'0')}`
  const ms=Date.parse(iso+'T00:00:00Z')
  return Number.isFinite(ms)&&new Date(ms).toISOString().slice(0,10)===iso?iso:''
}
function parseFlexibleDate(raw){
  const s=(raw||'').trim()
  if(!s)return ''
  let m=/^(\d{4})-(\d{2})-(\d{2})(?:[T\s].*)?$/.exec(s)
  if(m)return validIsoDate(+m[1],+m[2],+m[3])
  m=/^(\d{1,2})\.(\d{1,2})\.(\d{4})(?:\s.*)?$/.exec(s)
  if(m)return validIsoDate(+m[3],+m[2],+m[1])
  m=/^(\d{1,2})\/(\d{1,2})\/(\d{4})(?:\s.*)?$/.exec(s)
  if(m){const a=+m[1],b=+m[2];return a>12?validIsoDate(+m[3],b,a):validIsoDate(+m[3],a,b)}
  return ''
}
function parseLocalIso(raw){
  const m=/^(\d{4}-\d{2}-\d{2})[T\s]([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?/.exec((raw||'').trim())
  return m?`${m[1]}T${m[2].padStart(2,'0')}:${m[3]}`:''
}
function computeZoneMinutes(depRaw,arrRaw,depZone,arrZone){
  const depIso=parseLocalIso(depRaw),arrIso=parseLocalIso(arrRaw)
  if(!depIso||!arrIso||!depZone||!arrZone)return 0
  try{
    const mins=Math.round((instant(arrIso,arrZone)-instant(depIso,depZone))/60000)
    return mins>=1&&mins<=1440?mins:0
  }catch{return 0}
}
function cleanOpt(raw){
  const s=(raw||'').trim().slice(0,96)
  return s&&s!=='0'&&!/^(?:none|null)$/i.test(s)?s:''
}
function normalizeCabin(raw,source){
  const s=cleanOpt(raw).slice(0,24)
  if(!s||source==='myFlightradar24')return s
  const k=s.toUpperCase().replace(/[\s_-]+/g,'')
  return ({Y:'Economy',ECONOMY:'Economy',ECOLIGHT:'Economy',COACH:'Economy',
    P:'Premium Economy',W:'Premium Economy',PLUS:'Premium Economy','ECONOMY+':'Premium Economy',PREMIUMECONOMY:'Premium Economy',ECONOMYPLUS:'Premium Economy',
    C:'Business',J:'Business',BUSINESS:'Business',F:'First',FIRST:'First'})[k]||s
}
function normalizeSeatType(raw,source){
  const s=cleanOpt(raw).slice(0,24)
  if(!s||source==='myFlightradar24')return s
  return ({W:'Window',WINDOW:'Window',A:'Aisle',AISLE:'Aisle',M:'Middle',MIDDLE:'Middle'})[s.toUpperCase()]||s
}
function normalizeReason(raw,source){
  const s=cleanOpt(raw).slice(0,24)
  if(!s||source==='myFlightradar24')return s
  return ({B:'Business',BUSINESS:'Business',WORK:'Business',L:'Leisure',LEISURE:'Leisure',PERSONAL:'Leisure',VACATION:'Leisure',C:'Crew',CREW:'Crew',O:'Other',OTHER:'Other'})[s.toUpperCase()]||s
}
function detectCsvSource(keys){
  if(keys.some(k=>k==='gate departure (scheduled)'||k==='tail number'||k==='aircraft type name'||k==='flight flighty id'))return 'Flighty'
  if(keys.some(k=>k==='departure_airport_code'||k==='byair_flight_id'))return 'byAir'
  if(keys.some(k=>k==='from_oid'||k==='to_oid')||(keys.includes('flight_number')&&keys.includes('plane')))return 'OpenFlights'
  return 'myFlightradar24'
}
const AITA_ISO=/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:Z|[+-]\d{2}:?\d{2})?$/
const IATA3=/^[A-Z]{3}$/
function parseAppInTheAir(clean,ports,today,now){
  const hasSection=/(?:^|\n)\s*flights:\s*\n/i.test(clean)
  const rawLines=[]
  if(hasSection){
    const tripRe=/(?:^|\n)Ownership\.(\w+);[^\n]*\n[\s\S]*?flights:\s*\n([\s\S]*?)(?=\n(?:hotels:|Ownership\.|trips:|user:|devices:|accounts:)|$)/gi
    const tripMatches=[...clean.matchAll(tripRe)]
    if(tripMatches.length){
      const hasMine=tripMatches.some(m=>/^mine$/i.test(m[1]))
      for(const m of tripMatches){
        if(hasMine&&!/^mine$/i.test(m[1]))continue
        for(const line of m[2].split('\n')){const t=line.trim();if(t&&t.includes(';'))rawLines.push(t)}
      }
    }else{
      const blockRe=/(?:^|\n)\s*flights:\s*\n([\s\S]*?)(?=\n(?:hotels:|Ownership\.|trips:|user:|devices:|accounts:)|$)/gi
      for(const m of clean.matchAll(blockRe)){
        for(const line of m[1].split('\n')){const t=line.trim();if(t&&t.includes(';'))rawLines.push(t)}
      }
    }
  }else{
    for(const line of clean.split('\n')){
      const t=line.trim()
      if((t.match(/;/g)||[]).length<10)continue
      const cols=t.split(';').map(v=>v.trim())
      if(cols.some((_,i)=>i<=cols.length-4&&IATA3.test(cols[i].toUpperCase())&&IATA3.test(cols[i+1].toUpperCase())&&AITA_ISO.test(cols[i+2]))){
        rawLines.push(t)
      }
    }
    if(!rawLines.length)return null
  }
  if(!rawLines.length)return null
  if(rawLines.length>10000)throw Error('limit')
  let skipped=0,repeats=0
  const reasons={},rows=[],seen=new Map()
  for(const line of rawLines)try{
    const cols=line.split(';').map(v=>v.trim())
    const idx=cols.findIndex((_,i)=>i<=cols.length-4&&IATA3.test(cols[i].toUpperCase())&&IATA3.test(cols[i+1].toUpperCase())&&AITA_ISO.test(cols[i+2]))
    if(idx<0)throw Error('row')
    const a=cols[idx].toUpperCase(),b=cols[idx+1].toUpperCase()
    if(a===b)throw Error('route')
    const depRaw=(cols[idx+4]&&AITA_ISO.test(cols[idx+4]))?cols[idx+4]:cols[idx+2]
    const arrRaw=(cols[idx+5]&&AITA_ISO.test(cols[idx+5]))?cols[idx+5]:((cols[idx+3]&&AITA_ISO.test(cols[idx+3]))?cols[idx+3]:'')
    const depLocal=parseLocalIso(depRaw)
    if(!depLocal)throw Error('date')
    const depMs=Date.parse(depLocal+':00Z')
    const arrLocal=parseLocalIso(arrRaw)
    const arrMs=arrLocal?Date.parse(arrLocal+':00Z'):NaN
    const depZone=ports[a]?.[2],arrZone=ports[b]?.[2]
    const depWall=depZone?wall(depMs,depZone):depLocal
    const arrWall=Number.isFinite(arrMs)?(arrZone?wall(arrMs,arrZone):arrLocal):''
    const day=depWall.slice(0,10)
    const d=depWall.slice(11,16),e=arrWall?arrWall.slice(11,16):''
    const unknown=d==='00:00'&&e==='00:00'
    const mins=Number.isFinite(arrMs)?Math.round((arrMs-depMs)/60000):0
    const flightPart=(cols[idx-2]||'').toUpperCase().replaceAll(' ','')
    const carrierPart=(cols[idx-3]||'').toUpperCase().replaceAll(' ','')
    const number=/^[A-Z0-9]{2,3}$/.test(carrierPart)&&/^\d{1,4}[A-Z]?$/.test(flightPart)?carrierPart+flightPart:(/^[A-Z0-9-]{2,12}$/.test(flightPart)?flightPart:'')
    const row={day,from:a,to:b,number,clock:unknown?'':d,landing:unknown?'':e,
      minutes:mins>=1&&mins<=1440?mins:0,future:futureAt(day,unknown?'':d,depZone,today,now),imported:true,importSource:'App in the Air',
      airline:'',model:cleanOpt(cols[idx-1]),registration:'',
      cabin:normalizeCabin((cols[0]||'').split('(')[0],'App in the Air'),seat:''}
    const seatNum=cleanOpt(cols[1])
    if(seatNum)row.seatNumber=seatNum
    const group=seen.get(route(row))||[]
    if(group.some(r=>same(r,row))){repeats++;continue}
    group.push(row);seen.set(route(row),group);rows.push(row)
  }catch(e){
    skipped++
    const reason=({route:tr('одинаковые аэропорты','same airports'),date:tr('неверная дата','invalid date')})[e.message]||tr('неполная строка','incomplete row')
    reasons[reason]=(reasons[reason]||0)+1
  }
  return {rows,skipped,repeats,reasons,source:'App in the Air'}
}
export function futureAt(day,clock,zone,today,now){
  if(now==null||!zone)return day>today
  const local=wall(now,zone)
  return clock?day+'T'+clock>local:day>local.slice(0,10)
}
export function tail(raw){
  const id=(raw||'').toUpperCase().replace(/[- ]/g,'')
  return /^[A-Z0-9]{3,10}$/.test(id)&&/[A-Z]/.test(id)&&!['UNKNOWN','NONE','NULL','TBD','UNK','NIL'].includes(id)?id:''
}
export function monthly(rows){
  const result=Array(12).fill(0)
  for(const r of rows)result[Number(r.day.slice(5,7))-1]++
  return result
}
export function restorePeriod(current,before,plans){
  const keep=current.filter(r=>!!r.future!==plans)
  const routes=new Map()
  for(const r of keep){if(!routes.has(route(r)))routes.set(route(r),[]);routes.get(route(r)).push(r)}
  return keep.concat(before.filter(r=>!!r.future===plans&&!routes.get(route(r))?.some(x=>same(x,r))))
}
export function confirmed(rows,flights,ports,now){
  return rows.map(r=>{
    if(!r.future)return r
    const card=scheduled(r,ports)
    if(!card)return r
    const candidates=flights.filter(f=>f.from===r.from&&f.to===r.to&&
      wall(f.departure,ports[r.from][2]).slice(0,10)===r.day&&
      (num(f.number)===num(r.number)||f.departure===card.departure))
    const exact=candidates.filter(f=>num(f.number)===num(r.number))
    const byTail=candidates.filter(f=>tail(r.registration)&&tail(r.registration)===tail(f.registration))
    const found=exact.length===1?exact[0]:!exact.length&&byTail.length===1?byTail[0]:null
    return found?.arr?.actual&&found.arr.time<=now&&found.arr.time>found.departure&&
      !['Отменён','Изменён маршрут'].includes(found.status)?{...r,future:false}:r
  })
}
export function profile(rows,stats){
  if(!rows.length)return []
  const months=new Map(),tails=new Map(),routes=new Set()
  for(const r of rows){
    const m=r.day.slice(0,7),id=tail(r.registration)
    months.set(m,(months.get(m)||0)+1)
    if(id)tails.set(id,(tails.get(id)||0)+1)
    routes.add(r.from+'/'+r.to)
  }
  const dates=[...months.keys()].sort()
  const [month,n]=[...months].sort(([a,x],[b,y])=>y-x||a.localeCompare(b))[0]
  return ['SkyObs · '+dates[0]+' — '+dates.at(-1),tr('Перелёты · ','Flights · ')+rows.length+tr('   Направления · ','   Routes · ')+routes.size,
    tr('Аэропорты · ','Airports · ')+stats.codes.length+tr('   Страны с пересадками · ','   Countries including connections · ')+stats.countries.length,
    stats.routes?'≈ '+stats.km+tr(' км по дуге · учтено ',' km great circle · counted ')+stats.routes+tr(' из ',' of ')+rows.length:'',
    stats.timed?tr('В пути · ','Travel time · ')+Math.floor(stats.minutes/60)+tr(' ч ','h ')+stats.minutes%60+tr(' мин · учтено ','m · counted ')+stats.timed+tr(' из ',' of ')+rows.length:'',
    tr('Самый активный месяц · ','Busiest month · ')+month+' · '+n,
    tails.size?tr('Разных бортов · ','Different aircraft · ')+tails.size+tr('   Повторных бортов · ','   Repeat aircraft · ')+[...tails.values()].filter(n=>n>1).length:''].filter(Boolean)
}
export function readJournal(raw,ports,today,now){
  const clean=raw.replace(/^\uFEFF/,'').replace(/\r\n?/g,'\n')
  const aita=parseAppInTheAir(clean,ports,today,now)
  if(aita)return aita
  const [head,...data]=parseRows(raw)
  const keys=head.map(s=>s.toLowerCase().trim())
  const source=detectCsvSource(keys)
  const col=(...names)=>keys.findIndex(s=>names.includes(s))
  const date=col('date','flight_date','scheduled_departure','actual_departure','gate departure (scheduled)','gate departure (actual)')
  const from=col('from','origin','departure_airport_code','departure airport','departure')
  const to=col('to','destination','arrival_airport_code','arrival airport','arrival')
  if(Math.min(date,from,to)<0)throw Error('header')
  const depCols=['dep time','departure time','departure_time','gate departure (actual)','gate departure (scheduled)','actual_departure','scheduled_departure','take off (actual)','take off (scheduled)'].map(n=>col(n)).filter(i=>i>=0)
  const arrCols=['arr time','arrival time','arrival_time','gate arrival (actual)','gate arrival (scheduled)','actual_arrival','scheduled_arrival','landing (actual)','landing (scheduled)'].map(n=>col(n)).filter(i=>i>=0)
  const actualDepCol=col('gate departure (actual)','actual_departure')
  const actualArrCol=col('gate arrival (actual)','actual_arrival')
  const schedDepCol=col('gate departure (scheduled)','scheduled_departure')
  const schedArrCol=col('gate arrival (scheduled)','scheduled_arrival')
  const canceledCol=col('canceled','cancelled')
  const divertedCol=col('diverted to','divertedto')
  const plannedToCol=col('plannedto','planned to')
  const icao=new Map(Object.entries(ports).filter(([,p])=>p[5]).map(([k,p])=>[p[5],k]))
  function code(s){
    const codes=s.toUpperCase().split('(').at(-1).replace(/\)$/,'').split('/').map(v=>v.trim())
    if(codes.length>2||codes.some(c=>!/^([A-Z]{3,4})$/.test(c)))throw Error('airport')
    const known=new Set(codes.map(c=>ports[c]?c:icao.get(c)).filter(Boolean))
    if(known.size>1)throw Error('conflict')
    return [...known][0]||codes.sort((a,b)=>a.length-b.length)[0]
  }
  let skipped=0,repeats=0
  const reasons={}
  const rows=[],seen=new Map()
  for(const fields of data)try{
    if(canceledCol>=0&&/^(?:true|1|yes|y)$/i.test((fields[canceledCol]||'').trim())){skipped++;reasons[tr('отменён','canceled')]=(reasons[tr('отменён','canceled')]||0)+1;continue}
    const value=(...names)=>{const i=col(...names);return i>=0?(fields[i]||'').slice(0,96):''}
    const rawDateCell=(fields[date]||'').trim()||depCols.map(i=>(fields[i]||'').trim()).find(Boolean)||''
    const day=parseFlexibleDate(rawDateCell)
    if(!day)throw Error('date')
    const a=code(fields[from]),b=code(fields[to])
    if(a===b)throw Error("route")
    const depRaw=depCols.map(i=>(fields[i]||'').trim()).find(Boolean)||(time(rawDateCell)?rawDateCell:'')
    const arrRaw=arrCols.map(i=>(fields[i]||'').trim()).find(Boolean)||''
    const d=time(depRaw),e=time(arrRaw)
    const unknown=d==='00:00'&&e==='00:00'
    const match=/^(\d{1,2}):([0-5]\d)(?::[0-5]\d)?$/.exec(value('duration'))
    let mins=match?Number(match[1])*60+Number(match[2]):0
    if(!mins){
      const depZone=ports[a]?.[2],arrZone=ports[b]?.[2]
      const actDep=actualDepCol>=0?(fields[actualDepCol]||'').trim():''
      const actArr=actualArrCol>=0?(fields[actualArrCol]||'').trim():''
      const schDep=schedDepCol>=0?(fields[schedDepCol]||'').trim():''
      const schArr=schedArrCol>=0?(fields[schedArrCol]||'').trim():''
      if(actDep&&actArr)mins=computeZoneMinutes(actDep,actArr,depZone,arrZone)
      else if(schDep&&schArr)mins=computeZoneMinutes(schDep,schArr,depZone,arrZone)
      else mins=computeZoneMinutes(depRaw,arrRaw,depZone,arrZone)
    }
    const rawAirline=cleanOpt(value('airline'))
    const rawFlight=value('flight number','flight_number','flight_code','flight').replaceAll(' ','').toUpperCase()
    const combined=/^\d{1,4}[A-Z]?$/.test(rawFlight)&&/^[A-Z0-9]{2,3}$/.test(rawAirline.toUpperCase())?rawAirline.toUpperCase()+rawFlight:rawFlight
    const rawModel=cleanOpt(value('aircraft','aircraft type name','plane'))
    const row={day,from:a,to:b,number:/^[A-Z0-9-]{1,12}$/.test(combined)?combined:'',clock:unknown?'':d,landing:unknown?'':e,
      minutes:mins<=1440?mins:0,future:futureAt(day,unknown?"":d,ports[a]?.[2],today,now),imported:true,
      airline:rawAirline.split(' (')[0].replace(/^\(\/\)$/,''),model:rawModel.split(' (')[0].replace(/^\(\)$/,''),registration:cleanOpt(value('registration','tail number','tail_number')).toUpperCase(),
      cabin:normalizeCabin(value('flight class','cabin class','seat_class','class'),source),seat:normalizeSeatType(value('seat type','seat_type'),source)}
    if(source!=='myFlightradar24')row.importSource=source
    const rawVal=(...names)=>{const i=col(...names);return i>=0?(fields[i]||'').trim():''}
    for(const [key,columns] of Object.entries({seatNumber:['seat number','seat_number','seat'],reason:['flight reason','purpose','reason'],note:['note','notes'],depId:['dep_id','from_oid'],arrId:['arr_id','to_oid'],airlineId:['airline_id','airline_oid'],aircraftId:['aircraft_id','plane_oid']})){
      const s=rawVal(...columns)
      const extra=s&&s!=='0'&&!/^(?:none|null)$/i.test(s)?s:''
      if(extra)row[key]=key==='reason'?normalizeReason(extra,source):extra
    }
    if(divertedCol>=0){
      const rawDiv=(fields[divertedCol]||'').trim()
      if(rawDiv){
        let div=''
        try{div=code(rawDiv)}catch{
          const cleanDiv=cleanOpt(rawDiv).toUpperCase()
          if(/^[A-Z]{3,4}$/.test(cleanDiv))div=cleanDiv
        }
        if(div&&div!==a)row.divertedTo=div
      }
    }
    if(plannedToCol>=0){
      const rawPlan=(fields[plannedToCol]||'').trim()
      if(rawPlan){
        let plan=''
        try{plan=code(rawPlan)}catch{
          const cleanPlan=cleanOpt(rawPlan).toUpperCase()
          if(/^[A-Z]{3,4}$/.test(cleanPlan))plan=cleanPlan
        }
        if(plan&&plan!==a)row.plannedTo=plan
      }
    }
    for(const [key,columns,name] of [['equipmentCode',['aircraft','aircraft type name','plane'],'model'],['airlineCodes',['airline'],'airline']]){
      const m=/^(.+) \(([^()]+)\)$/.exec(value(...columns))
      if(m){row[name]=m[1];row[key]=m[2]}
    }
    for(const key of ['sourceFrom','sourceTo']){
      const origin=value(key.toLowerCase())
      if(/^[A-Z]{3,4}$/.test(origin))row[key]=origin
    }
    const original=Number(value('csvminutes'))
    if(Number.isInteger(original)&&original>0&&original<=1440)row.csvMinutes=original
    const group=seen.get(route(row))||[]
    if(group.some(r=>same(r,row))){repeats++;continue}
    group.push(row);seen.set(route(row),group);rows.push(row)
  }catch(e){
    skipped++
    const reason=({route:tr('одинаковые аэропорты','same airports'),airport:tr('ошибка кода','invalid code'),conflict:tr('коды противоречат друг другу','conflicting codes'),date:tr('неверная дата','invalid date')})[e.message]||
      (e instanceof RangeError?tr('неверная дата','invalid date'):tr('неполная строка','incomplete row'))
    reasons[reason]=(reasons[reason]||0)+1
  }
  return {rows,skipped,repeats,reasons,source}
}
export function scheduled(row,ports){
  try{
    if(!isPlannedJournalRow(row)||!row.clock)return null
    const departure=instant(row.day+'T'+row.clock,ports[row.from][2])
    const mins=typeof row.minutes==='number'&&Number.isFinite(row.minutes)&&row.minutes>0&&row.minutes<=1440?row.minutes:0
    const end=departure+mins*60000
    const arrClock=journalArrivalClock(row)
    const options=[]
    if(arrClock)for(const diff of [-1,0,1,2]){
      const day=new Date(Date.parse(row.day)+diff*86400000).toISOString().slice(0,10)
      try{
        const t=instant(day+'T'+arrClock,ports[row.to][2])
        if(t>departure&&t<=departure+86400000)options.push(t)
      }catch{}
    }
    const arrival=options.sort((a,b)=>Math.abs(a-end)-Math.abs(b-end))[0]||end
    const result=flight({...row,departure,arrival})
    return {...result,journalOwner:route(row)+'/'+num(row.number)}
  }catch{return null}
}
export function reconcile(old,rows,future,mode,choices=new Map()){
  const conflicts=[]
  let models=0,tails=0,unmatched=0
  const part=old.filter(r=>r.future===future)
  if(mode==='skip')return {list:part,added:0,removed:0,updated:0}
  const replace=mode==='replace'
  const kept=part.filter(r=>!replace||!r.imported)
  const indexed=new Map()
  for(const r of part){const k=route(r);if(!indexed.has(k))indexed.set(k,[]);indexed.get(k).push(r)}
  let added=0,updated=0
  const seen=new Set()
  for(const row of rows.filter(r=>r.future===future)){
    let match=(indexed.get(route(row))||[]).find(r=>same(r,row))
    if(match){
      if(!replace){
        const candidates=indexed.get(route(row)).filter(r=>same(r,row))
        if(candidates.length!==1||(match.number&&row.number&&num(row.number)!==num(match.number))){
          conflicts.push({row,candidates})
          match=choices.get(row)
          if(!candidates.includes(match))continue
        }
        if(kept.includes(match)){
          const merged={...match}
          for(const field of ['number','clock','landing','minutes','model','airline','registration','seat','cabin','seatNumber','reason','note','depId','arrId','airlineId','aircraftId','equipmentCode','airlineCodes','sourceFrom','sourceTo','csvMinutes','divertedTo','plannedTo']){
            if(['airlineId','airlineCodes'].includes(field)&&merged.airline!==row.airline)continue
            if(['aircraftId','equipmentCode'].includes(field)&&merged.model!==row.model)continue
            if(!merged[field]&&row[field])merged[field]=row[field]
          }
          if(merged.model&&!match.model)models++
          if(merged.registration&&!match.registration)tails++
          if(JSON.stringify(merged)!==JSON.stringify(match)){kept[kept.indexOf(match)]=merged;updated++}
        }
        continue
      }
      if(!match.imported)continue
      seen.add(match)
      if(JSON.stringify(match)!==JSON.stringify(row))updated++
    }else if(mode==="fill"){unmatched++;continue}
    else added++
    kept.push(row)
  }
  return {list:kept,models,tails,unmatched,conflicts,added,updated,removed:replace?part.filter(r=>r.imported&&!seen.has(r)).length:0}
}
export function tracking(flights,old,next,ports,now){
  const ids=arr=>arr.filter(isPlannedJournalRow).map(r=>scheduled(r,ports)).filter(Boolean)
  const previously=new Set(ids(old).map(r=>r.journalOwner))
  const targets=ids(next)
  const current=new Map(targets.map(r=>[r.journalOwner,r]))
  const result=flights.flatMap(f=>{
    if(!f.journalOwner||!previously.has(f.journalOwner)||f.trip||f.grant||f.updated||f.departure<=now)return [f]
    return current.has(f.journalOwner)?[current.get(f.journalOwner)]:[]
  })
  for(const f of targets)if(f.departure>now&&!result.some(r=>r.from===f.from&&r.to===f.to&&(r.departure===f.departure||
    num(r.number)===num(f.number)&&wall(r.departure,ports[r.from][2]).slice(0,10)===wall(f.departure,ports[r.from][2]).slice(0,10))))result.push(f)
  return result
}
export function totals(rows,ports){
  const codes=[...new Set(rows.flatMap(r=>[r.from,r.to]))]
  const pairs=rows.filter(r=>ports[r.from]&&ports[r.to])
  const countries=new Set(codes.map(c=>ports[c]?.[6]).filter(Boolean))
  let minutes=0,timed=0
  for(const r of rows){
    const m=safeFlightMinutes(r.minutes)
    if(m>0){minutes+=m;timed++}
  }
  return {codes,countries:[...countries].sort(),km:pairs.reduce((sum,r)=>sum+km(ports[r.from],ports[r.to]),0),
    routes:pairs.length,minutes,timed}
}
export function repairRows(rows,ports,code,chosen){
  const linked=rows.some(r=>r.sourceFrom===code||r.sourceTo===code)
  if((!Object.hasOwn(ports,chosen)&&!(linked&&chosen===code))||(Object.hasOwn(ports,code)&&!linked))throw Error('code')
  const index=new Map()
  let changed=0
  const next=rows.map(row=>{
    if((row.sourceFrom||row.from)!==code&&(row.sourceTo||row.to)!==code)return row
    const r={...row}
    if((row.sourceFrom||row.from)===code){r.sourceFrom=chosen===code?undefined:code;r.from=chosen}
    if((row.sourceTo||row.to)===code){r.sourceTo=chosen===code?undefined:code;r.to=chosen}
    if(chosen===code&&r.csvMinutes)r.minutes=r.csvMinutes
    if(r.from===r.to)throw Error('same')
    if(r.clock&&r.landing&&(r.imported||!r.minutes)&&ports[r.from]&&ports[r.to]){
      try{
        const t=instant(r.day+'T'+r.clock,ports[r.from][2])
        const values=[]
        for(const offset of [-1,0,1,2]){
          const date=new Date(Date.parse(r.day)+offset*86400000).toISOString().slice(0,10)
          try{
            const m=(instant(date+'T'+r.landing,ports[r.to][2])-t)/60000
            if(m>0&&m<=1440)values.push(m)
          }catch{}
        }
        if(values.length===1&&r.minutes!==values[0]){r.csvMinutes??=r.minutes;r.minutes=values[0];changed++}
      }catch{}
    }
    return r
  })
  for(let i=0;i<next.length;i++){
    const row=next[i],group=index.get(route(row))||[]
    if(group.some(j=>(next[j]!==rows[j]||row!==rows[i])&&same(next[j],row)))throw Error('duplicate')
    group.push(i);index.set(route(row),group)
  }
  return {next,changed}
}
// Rows without a date or route break sorting and statistics.
export const journalRow=row=>row&&typeof row.day==='string'&&typeof row.from==='string'&&typeof row.to==='string'?row:null

/**
 * Migrates previously stored skyobs-history-1 rows (e.g. Android .skyobs imports that had
 * `planned`/`arrivalClock` instead of `future`/`landing`, making them invisible to strict filters).
 * Deduplicates against existing visible rows without creating duplicates.
 */
export function migrateStoredJournalRows(rawRows){
  const input=Array.isArray(rawRows)?rawRows:[]
  let recoveredInvisible=0
  let normalizedCount=0
  let duplicatesRemoved=0
  const visible=[]
  const needsRecovery=[]
  for(const r of input){
    if(!journalRow(r))continue
    if(typeof r.future!=='boolean'){
      recoveredInvisible++
      needsRecovery.push(normalizeSkyobsRow(r))
    }else{
      const norm=normalizeSkyobsRow(r)
      if(norm.planned!==r.planned||norm.landing!==r.landing||norm.arrivalClock!==r.arrivalClock||norm.number!==r.number){
        normalizedCount++
      }
      visible.push(norm)
    }
  }
  const byRoute=new Map()
  for(const r of visible){
    const k=route(r)
    if(!byRoute.has(k))byRoute.set(k,[])
    byRoute.get(k).push(r)
  }
  const out=[...visible]
  let recoveredAdded=0
  for(const r of needsRecovery){
    const k=route(r)
    const group=byRoute.get(k)||[]
    if(group.some(ex=>same(ex,r))){
      duplicatesRemoved++
      continue
    }
    group.push(r)
    byRoute.set(k,group)
    out.push(r)
    recoveredAdded++
  }
  const changed=recoveredInvisible>0||normalizedCount>0||duplicatesRemoved>0
  return {rows:out,recoveredInvisible:recoveredAdded,normalizedCount,duplicatesRemoved,changed}
}

export function setupJournal(catalog,flights,save,zone){
  const $=s=>document.getElementById(s),key='skyobs-history-1'
  const dialog=$('journal'),ports=()=>catalog().airports,today=()=>wall(Date.now(),zone).slice(0,10)
  let saved=[],undo=null,future=false,preview,step,excluded,choices
  const diversionConfirmed=new Set()
  const text=(id,s)=>$(id).textContent=s
  const msg=s=>text('journalMessage',s)
  function line(parent,kind,s){
    const e=document.createElement(kind);e.textContent=s;parent.append(e);return e
  }
  function label(r){
    return [calendarDate(r.day),r.clock,r.number,r.from+' → '+r.to].filter(Boolean).join(' · ')
  }
  function check(parent,title,active,fn){
    const row=line(parent,'label',title),c=document.createElement('input')
    c.type='checkbox';c.checked=active;c.onchange=()=>fn(c.checked)
    row.prepend(c)
  }
  // Do not build a form with thousands of controls just to display the profile.
  function foldRows(parent,name,rows,render,selected){
    if(!rows.length)return
    const section=line(parent,'details','')
    section.className='journalFold'
    const heading=line(section,'summary','')
    function updateLabel(){
      heading.textContent=name+' · '+(selected?selected()+' / ':'')+rows.length
    }
    updateLabel()
    section.ontoggle=()=>{
      if(!section.open||section.children.length>1)return
      const filter=line(section,'label',tr('Поиск в списке','Search the list'))
      const search=line(filter,'input','')
      search.type='search';search.placeholder=tr('Номер, дата, аэропорт, борт','Number, date, airport, aircraft')
      const note=line(section,'p','')
      const entries=line(section,'div','')
      const more=line(section,'button',tr('Показать ещё','Show more'))
      more.className='quiet'
      let matches=rows,index=0
      function append(){
        const end=Math.min(index+40,matches.length)
        while(index<end)render(entries,matches[index++],updateLabel)
        note.textContent=tr('Показано ','Shown ')+index+tr(' из ',' of ')+matches.length
        more.hidden=index>=matches.length
      }
      more.onclick=append
      search.oninput=()=>{
        const q=search.value.toUpperCase().trim()
        matches=q?rows.filter(r=>[label(r),r.model,r.registration,r.airline].some(part=>part?.toUpperCase().includes(q))):rows
        entries.replaceChildren();index=0;append()
      }
      append()
    }
    return section
  }
  function commit(next,batch=false,sync=true){
    const res=commitJournalRows({
      storage:localStorage,
      key,
      saved,
      next,
      batch,
      cards:sync?tracking(flights(),saved,next,ports(),Date.now()):null,
      saveCards:save,
      onMirror:mirrorIosStorage,
    })
    if(!res.ok){
      msg(res.reason==='conflict'
        ? tr('Журнал изменился. Закройте и откройте его снова.','The logbook has changed. Close it and open it again.')
        : tr('Не удалось сохранить. Проверьте свободное место в браузере.','Could not save. Check the free space in your browser.'))
      return false
    }
    undo=batch?saved:null
    saved=next
    if(batch)$('fixAirports').open=true
    preview=null;$('choose').replaceChildren()
    showTools(!saved.length)
    $('editLeg').hidden=true
    $('review').hidden=true;$('resultsPanel').hidden=false
    $('period').value='';$('statsSearch').value='';refresh();window.scrollTo(0,0)
    msg(tr('Сохранено в журнале · ','Saved in the logbook · ')+saved.length)
    return true
  }
  function showTools(on){
    $('journalTools').hidden=!on
    $('dataToggle').setAttribute('aria-expanded',String(on))
    text('dataToggle',on?tr('Ввод и импорт ▴','Entry and import ▴'):tr('Ввод и импорт ▾','Entry and import ▾'))
  }
  $('dataToggle').onclick=()=>{
    if(!$('review').hidden||!form.hidden)return
    showTools($('journalTools').hidden)
  }
  function airportLinks(){
    const box=$('fixAirports'),body=$('fixFields')
    const unknown=[...new Set(saved.flatMap(r=>[r.from,r.to]).filter(c=>!ports()[c]))]
    const linked=new Map()
    for(const r of saved){
      if(r.sourceFrom)linked.set(r.sourceFrom,r.from)
      if(r.sourceTo)linked.set(r.sourceTo,r.to)
    }
    body.replaceChildren();box.hidden=!unknown.length&&!linked.size
    box.querySelector('summary').textContent=tr('Аэропорты без координат · ','Airports without coordinates · ')+unknown.length+tr(' · Привязки · ',' · Links · ')+linked.size
    if(box.hidden)return
    const code=line(body,'select','')
    code.setAttribute('aria-label',tr('Неизвестный код','Unknown code'))
    for(const c of unknown)code.append(new Option(c,c))
    for(const [src,id] of linked)code.append(new Option(src+' → '+id,src))
    const unlink=line(body,'button',tr('Снять привязку','Remove link'))
    unlink.hidden=!linked.has(code.value)
    unlink.onclick=()=>{
      if(!confirm(uiFormat(tr('Вернуть исходный код %1$s во всех связанных записях?','Restore the original code %1$s in all linked entries?'),code.value)))return
      try{commit(repairRows(saved,ports(),code.value,code.value).next,true)}
      catch{msg(tr('Изменение создаёт дубль или совпадающие аэропорты.','This change creates a duplicate or identical airports.'))}
    }
    const search=line(body,'input','')
    search.placeholder=tr('Город, IATA или ICAO','City, IATA or ICAO')
    search.setAttribute('aria-label',search.placeholder)
    const results=line(body,'div','')
    code.onchange=()=>{unlink.hidden=!linked.has(code.value);search.value='';results.replaceChildren()}
    search.oninput=()=>{
      const q=search.value.trim().toUpperCase()
      results.replaceChildren()
      if(q.length<2)return
      const matches=Object.entries(ports()).filter(([id,p])=>[id,p[0],p[1],p[5]].some(v=>v?.toUpperCase().includes(q)))
      matches.sort(([a],[b])=>Number(b===q)-Number(a===q))
      if(!matches.length)line(results,'p',tr('Введите IATA или название латиницей.','Enter an IATA code or a name in Latin letters.'))
      for(const [id,p] of matches.slice(0,8)){
        const pick=line(results,'button',id+' · '+p[1]);pick.className='quiet'
        pick.onclick=()=>{
          let change
          try{change=repairRows(saved,ports(),code.value,id)}
          catch{return msg(tr('Проверьте привязку. Она создаст дубль или одинаковые аэропорты.','Check the link. It would create a duplicate or identical airports.'))}
          if(confirm(uiFormat(tr('Заменить %1$s на %2$s во всём журнале? Пересчитаются расстояния. Изменится длительность · %3$s.','Replace %1$s with %2$s throughout the logbook? Distances will be recalculated. Durations changed · %3$s.'),code.value,id,change.changed)))commit(change.next,true)
        }
      }
    }
  }
  function refresh(){
    airportLinks()
    $('past').setAttribute('aria-pressed',String(!future))
    $('future').setAttribute('aria-pressed',String(future))
    $('past').className=future?'quiet':''
    $('future').className=future?'':'quiet'
    $('rollback').hidden=!undo
    $('restorePart').hidden=!undo
    $('restorePart').textContent=future?tr('Вернуть только планы','Restore plans only'):tr('Вернуть только историю','Restore history only')
    const group=saved.filter(r=>isPlannedJournalRow(r)===future)
    const {confirmed:candidates,disputed:disputedCandidates}=archiveJournalCandidates(flights(),saved,ports(),future,Date.now())
    const period=$('period'),previous=period.value
    period.replaceChildren(new Option(tr('Все годы','All years'),''))
    for(const year of [...new Set(group.concat(candidates,disputedCandidates).map(r=>r.day.slice(0,4)))].sort().reverse())period.append(new Option(year,year))
    period.value=previous
    if(!period.value)period.value=''
    const q=$('statsSearch').value.trim().toUpperCase()
    const selected=group.filter(r=>r.day.startsWith(period.value)&&(!q||[label(r),r.registration,r.model,r.airline].some(s=>s?.toUpperCase().includes(q)))).sort((a,b)=>a.day.localeCompare(b.day)*(future?1:-1))
    const panel=$('statsData'),list=$('personalList')
    panel.replaceChildren();list.replaceChildren()
    if(q){
      const pill=line(panel,'button',tr('Фильтр: ','Filter: ')+q+' ×')
      pill.type='button';pill.className='statsFilterPill'
      pill.onclick=()=>{$('statsSearch').value='';refresh()}
    }
    const data=totals(selected,ports())
    if(!selected.length)line(panel,'p',q?tr('Совпадений нет. Измените запрос или год.','No matches. Change the search or the year.'):future?tr('Будущие рейсы появятся после подтверждения планов.','Upcoming flights will appear once you confirm your plans.'):tr('Загрузите CSV или добавьте свой первый перелёт через «Данные».','Load a CSV file or add your first flight under Data.'))
    if(selected.length){
      const analytics=report(selected,ports())
      drawProfile(panel,{rows:selected,future,catalog:catalog(),totals:data,analytics,months:monthly(selected)})
      if(!future){
        const share=line(panel,'button',tr('Поделиться сводкой','Share summary'))
        const status=line(panel,'p',tr('Без маршрутов, номеров рейсов и регистраций','Without routes, flight numbers or registrations'))
        share.onclick=async()=>{
          const text=profile(selected,data).join('\n')
          try{
            if(canNativeShare()){const shared=await iosShare({title:'SkyObs',text});if(!shared){await navigator.clipboard.writeText(text);status.textContent=tr('Сводка скопирована','Summary copied')}}
            else {await navigator.clipboard.writeText(text);status.textContent=tr('Сводка скопирована','Summary copied')}
          }catch(e){if(e.name!=='AbortError'){status.style.whiteSpace='pre-line';status.textContent=text}}
        }
      }
      const yearStats=report(group,ports()).years
      if(yearStats.length>1){
        const d=line(panel,'details','');line(d,'summary',tr('Сравнить годы · ','Compare years · ')+yearStats.length)
        const max=Math.max(...yearStats.map(y=>y.count))
        for(const y of yearStats){
          const button=line(d,'button',y.year+' · '+y.count+tr(' рейс. · ',' flights · ')+(y.routes?y.km.toLocaleString(intlLocale())+tr(' км',' km'):'—')+' · '+(y.timed?connectionDuration(y.minutes*60000,getWebLang()):'—'))
          button.className='yearLink';button.onclick=()=>{period.value=y.year;refresh();window.scrollTo(0,0)}
          const bar=line(d,'progress','');bar.max=max;bar.value=y.count;bar.setAttribute('aria-label',y.year)
        }
      }
      const download=line(panel,'button',tr('Экспорт выбранного периода · CSV','Export the selected period · CSV'))
      download.className='quiet'
      download.onclick=async()=>{
        if(selected.some(r=>r.note||r.seatNumber)&&!confirm(tr('CSV содержит личные заметки или номера мест. Сохранить без шифрования?','The CSV contains personal notes or seat numbers. Save it without encryption?')))return
        await downloadOrShareFile(exportCsv(selected),'SkyObs-'+(future?'plans':'history')+'-'+(period.value||'all')+'.csv','text/csv;charset=utf-8')
      }
    }
    const available=candidates.filter(r=>r.day.startsWith(period.value))
    const disputedAvailable=disputedCandidates.filter(r=>r.day.startsWith(period.value))
    if(selected.length||available.length||disputedAvailable.length)line(list,'h3',tr('Записи журнала','Logbook entries'))
    const entryRow=(section,r)=>{
      const entry=line(section,'div','');entry.className='entry'
      const divNotice=formatDiversionNotice(r)
      check(entry,[label(r),r.registration,r.model,divNotice].filter(Boolean).join(' · '),true,()=>{
        if(!confirm(tr('Убрать из статистики?','Remove from the stats?')+(r.future?tr(' Связанные с импортом планы могут быть сняты с отслеживания.',' Plans linked to the import may be removed from tracking.'):''))||!commit(saved.filter(x=>x!==r),false,r.future))
          entry.querySelector('input').checked=true
      })
      const change=line(entry,'button',tr('Изменить','Edit'));change.className='quiet';change.onclick=()=>edit(r)
    }
    foldRows(list,tr('Из файла','From file'),selected.filter(r=>r.imported),entryRow)
    foldRows(list,tr('Мои отметки и ручные записи','My entries'),selected.filter(r=>!r.imported),entryRow)
    const picked=new Set()
    let apply
    const fold=foldRows(list,future?tr('Добавить из отслеживания','Add from tracking'):tr('Добавить из архива','Add from archive'),available,(parent,r,refreshCount)=>{
      check(parent,label(r),picked.has(r),on=>{
        if(on)picked.add(r);else picked.delete(r)
        refreshCount()
        if(!apply){
          apply=line(fold,'button','')
          apply.type='button'
          apply.onclick=()=>commit(appendSelectedLegs(saved,picked),true,false)
        }
        apply.disabled=!picked.size
        apply.textContent=tr('Добавить выбранные','Add selected')+' ('+picked.size+')'
      })
    },()=>picked.size)
    if(!future&&disputedAvailable.length){
      const pickedDisputed=new Set()
      let applyDisputed
      const disputedFold=foldRows(list,tr('Требуют подтверждения маршрута','Needs route confirmation'),disputedAvailable,(parent,r,refreshCount)=>{
        const reasonTag=r.confirmationReason==='diverted'
          ?tr('Уход на запасной','Diverted')
          :tr('Посадка не подтверждена','Landing not confirmed')
        check(parent,[label(r),reasonTag,formatDiversionNotice(r)].filter(Boolean).join(' · '),pickedDisputed.has(r),on=>{
          if(on)pickedDisputed.add(r);else pickedDisputed.delete(r)
          refreshCount()
          if(!applyDisputed){
            applyDisputed=line(disputedFold,'button','')
            applyDisputed.type='button'
            applyDisputed.onclick=()=>{
              if(!confirm(tr('Выбранные рейсы не имеют подтверждённой посадки в аэропорту назначения (или был уход на запасной). Подтвердить маршрут и добавить в статистику?','The selected flights do not have a confirmed landing at the destination (or were diverted). Confirm the route and add them to statistics?')))return
              const clean=[...pickedDisputed].map(({confirmationReason,...rest})=>rest)
              commit(appendSelectedLegs(saved,clean),true,false)
            }
          }
          applyDisputed.disabled=!pickedDisputed.size
          applyDisputed.textContent=tr('Подтвердить и добавить','Confirm and add')+' ('+pickedDisputed.size+')'
        })
      },()=>pickedDisputed.size)
    }
  }
  const form=$('editLeg')
  let target=null
  function edit(row){
    target=row
    for(const input of form.querySelectorAll('input'))input.value=row?.[input.name]||''
    text('legError','')
    $('resultsPanel').hidden=true;form.hidden=false;window.scrollTo(0,0)
  }
  $('addLeg').onclick=()=>edit(null)
  $('dismissLeg').onclick=()=>{form.hidden=true;$('resultsPanel').hidden=false}
  form.onsubmit=e=>{
    e.preventDefault()
    const row={...target,imported:false}
    for(const input of form.querySelectorAll('input'))row[input.name]=input.value.trim()
    for(const k of ['from','to','registration','number'])row[k]=row[k].toUpperCase().replaceAll(' ','')
    const rawMin=String(row.minutes??'').trim()
    if(rawMin===''){
      row.minutes=0
    }else{
      const parsedMin=Number(rawMin)
      if(!Number.isInteger(parsedMin)||parsedMin<1||parsedMin>1440)
        return text('legError',tr('Длительность должна быть от 1 до 1440 минут (или оставьте поле пустым).','Duration must be between 1 and 1440 minutes (or leave blank).'))
      row.minutes=parsedMin
    }
    if(row.from===row.to||row.registration&&!tail(row.registration)||!/^[A-Z0-9-]{0,12}$/.test(row.number))
      return text('legError',tr('Проверьте аэропорты, номер и регистрацию.','Check the airports, number and registration.'))
    if(saved.some(x=>x!==target&&same(x,row)))return text('legError',tr('Перелёт уже есть в журнале.','This flight is already in the logbook.'))
    if(target){
      if(target.from!==row.from){delete row.sourceFrom;delete row.depId}
      if(target.to!==row.to){delete row.sourceTo;delete row.arrId}
      if(target.model!==row.model){delete row.equipmentCode;delete row.aircraftId}
      if(target.airline!==row.airline){delete row.airlineCodes;delete row.airlineId}
    }
    if(!target||route(target)!==route(row)||target.clock!==row.clock||target.minutes!==row.minutes)row.landing=''
    row.future=futureAt(row.day,row.clock,ports()[row.from]?.[2],today(),Date.now())
    if(row.future&&!confirm(scheduled(row,ports())?tr('Добавить в планы и отслеживание?','Add to plans and tracking?'):tr('Сохранить только в планах? Для отслеживания нужны номер, аэропорты, время и длительность.','Save to plans only? Tracking needs a number, airports, times and duration.')))return
    const prevFuture=future
    future=row.future
    if(!commit([...saved.filter(x=>x!==target),row],false,row.future||!!target?.future))future=prevFuture
  }
  $('stats').onclick=()=>{
    if(!dialog.hidden)return
    let recoveredCount=0
    try{
      const text=localStorage.getItem(key)
      const stored=readStored(key,journalRow)
      // The text as a whole is unreadable: leave it alone rather than start an empty logbook over it.
      if(!stored.kept||stored.damaged[0]===text&&text!==null)throw Error('journal')
      const migrated=migrateStoredJournalRows(stored.rows)
      if(stored.damaged.length||migrated.changed){
        localStorage.setItem(key,JSON.stringify(migrated.rows))
        mirrorIosStorage(key,JSON.stringify(migrated.rows))
      }
      saved=migrated.rows
      recoveredCount=migrated.recoveredInvisible
    }catch{return msg(tr('Не удалось прочитать журнал.','Could not read the logbook.'))}
    if(!Object.keys(ports()).length){msg(tr('Дождитесь загрузки справочника аэропортов.','Wait for the airport directory to load.'));return}
    undo=null
    try{
      const last=JSON.parse(localStorage.getItem(key+'-undo'))
      if(last&&Array.isArray(last.before)&&JSON.stringify(last.after)===JSON.stringify(saved))undo=last.before
    }catch{}
    $('editLeg').hidden=true
    const arrived=confirmed(saved,flights(),ports(),Date.now())
    if(arrived.some((r,i)=>r!==saved[i]))commit(arrived,false,false)
    showTools(!saved.length)
    msg(recoveredCount>0?uiFormat(tr('Восстановлено ранее невидимых записей из копии: %1$d.','Recovered previously invisible entries from backup: %1$d.'),recoveredCount):'')
    refresh();page(true)
  }
  $('past').onclick=()=>{future=false;$('period').value='';refresh()}
  $('future').onclick=()=>{future=true;$('period').value='';refresh()}
  $('period').onchange=refresh
  $('statsSearch').oninput=refresh
  function page(open){
    dialog.hidden=!open
    document.body.classList.toggle('statsOpen',open)
    if(typeof window.skyobsTabSync==='function')window.skyobsTabSync(open?'stats':'flights')
    else{
      $('flightPage').setAttribute('aria-pressed',String(!open))
      $('stats').setAttribute('aria-pressed',String(open))
      document.title='SkyObs · '+(open?tr('Статистика','Stats'):tr('Рейсы','Flights'))
    }
    window.scrollTo(0,0)
  }
  $('flightPage').onclick=()=>{
    if(!dialog.hidden){
      preview=null;$('review').hidden=true;$('resultsPanel').hidden=false;$('choose').replaceChildren()
      page(false)
    }else if(typeof window.skyobsTabSync==='function')window.skyobsTabSync('flights')
  }
  $('restorePart').onclick=()=>{
    if(!undo)return
    const next=restorePeriod(saved,undo,future)
    if(confirm(uiFormat(tr('Восстановить %1$s до импорта? Другой раздел сохранится. Повторная отмена будет недоступна.','Restore %1$s to the state before the import? The other section stays as it is. You cannot undo this again.'),future?tr('планы и связанные карточки','plans and linked cards'):tr('историю','history'))))commit(next)
  }
  $('rollback').onclick=()=>{if(undo&&confirm(tr('Вернуть журнал и планы к состоянию до импорта?','Return the logbook and plans to the state before the import?')))commit(undo)}
  const askSecret=(title,confirmTwice=false)=>new Promise(resolve=>{
    const dlg=document.createElement('dialog')
    dlg.className='inlinePromptDlg'
    const form=document.createElement('form')
    const h=document.createElement('h3');h.textContent=title
    const p1=document.createElement('input');p1.type='password';p1.autocomplete='off';p1.placeholder=tr('Пароль (от 12 символов)','Password (12+ chars)')
    form.append(h,p1)
    let p2=null
    if(confirmTwice){p2=document.createElement('input');p2.type='password';p2.autocomplete='off';p2.placeholder=tr('Повторите пароль','Repeat password');form.append(p2)}
    const err=document.createElement('small');err.className='muted';err.style.color='var(--err)';err.hidden=true
    form.append(err)
    const acts=document.createElement('div');acts.className='actions'
    const ok=document.createElement('button');ok.type='submit';ok.textContent=tr('Продолжить','Continue')
    const cancel=document.createElement('button');cancel.type='button';cancel.className='quiet';cancel.textContent=tr('Отмена','Cancel')
    acts.append(ok,cancel);form.append(acts);dlg.append(form)
    let done=false
    const finish=v=>{if(done)return;done=true;dlg.close();dlg.remove();resolve(v)}
    cancel.onclick=()=>finish(null)
    dlg.oncancel=e=>{e.preventDefault();finish(null)}
    form.onsubmit=e=>{
      e.preventDefault()
      if(confirmTwice&&p1.value.length<12){err.textContent=tr('Пароль должен быть не короче 12 символов.','The password must be at least 12 characters long.');err.hidden=false;return}
      if(confirmTwice&&p1.value!==p2.value){err.textContent=tr('Пароли не совпадают.','The passwords do not match.');err.hidden=false;return}
      if(!p1.value){err.textContent=tr('Введите пароль.','Enter password.');err.hidden=false;return}
      finish(p1.value)
    }
    document.body.append(dlg);dlg.showModal();p1.focus()
  })
  if($('exportSkyobs'))$('exportSkyobs').onclick=async()=>{
    if(!saved.length)return msg(tr('Журнал пуст — нечего экспортировать.','The logbook is empty, so there is nothing to export.'))
    const pass=await askSecret(tr('Пароль для шифрования .skyobs','Password to encrypt .skyobs'),true)
    if(pass===null)return
    try{
      msg(tr('Шифрование журнала…','Encrypting the logbook…'))
      const bytes=await encodeSkyobs(saved,pass)
      await downloadOrShareFile(bytes,'SkyObs-journal-'+today()+'.skyobs','application/octet-stream')
      msg(tr('✓ Зашифрованная копия .skyobs сохранена (','✓ Encrypted .skyobs copy saved (flights: ')+saved.length+tr(' перелётов).',').'))
    }catch{msg(tr('Не удалось зашифровать файл .skyobs.','Could not encrypt the .skyobs file.'))}
  }
  if($('skyobsFile'))$('skyobsFile').onchange=async()=>{
    const file=$('skyobsFile').files?.[0];$('skyobsFile').value=''
    if(!file)return
    const pass=await askSecret(tr('Пароль от резервной копии .skyobs','Password for .skyobs backup'),false)
    if(!pass)return
    try{
      msg(tr('Расшифровка .skyobs…','Decrypting .skyobs…'))
      const decoded=await decodeSkyobsDetailed(new Uint8Array(await file.arrayBuffer()),pass)
      if(decoded.invalid.length){
        const badLines=decoded.invalid.slice(0,8).map(item=>'#'+item.line).join(', ')+(decoded.invalid.length>8?'…':'')
        if(!decoded.rows.length){
          return msg(uiFormat(tr('В файле .skyobs найдены некорректные строки (%1$s). Импорт отменён, исходный файл не изменён.','Invalid rows were found in the .skyobs file (%1$s). Import cancelled; the original file was not modified.'),badLines))
        }
        if(!confirm(uiFormat(tr('В файле .skyobs найдены некорректные строки (%1$s) с неверной датой, временем или маршрутом.\n\nПропустить их и продолжить с остальными (%2$d)? Исходный файл не изменится.','Invalid rows (%1$s) with a bad date, time, or route were found in the .skyobs file.\n\nSkip them and continue with the remaining %2$d rows? The original file will not be modified.'),badLines,decoded.rows.length))){
          return msg(tr('Импорт .skyobs отменён.','The .skyobs import was cancelled.'))
        }
      }
      const imported=decoded.rows
      const {added,duplicatesTotal:dups,disputed}=dedupeJournalImport(saved,imported)
      if(!added.length){
        if(disputed.length)return msg(uiFormat(tr('Новых однозначных перелётов не найдено. Спорных совпадений (разные номера или время): %1$d — проверьте их вручную.','No unambiguous new flights found. Disputed matches (different flight numbers or times): %1$d — review them manually.'),disputed.length))
        return msg(tr('Новых перелётов в копии не найдено (всего строк: ','No new flights found in the backup (total rows: ')+imported.length+').')
      }
      const pastCount=added.filter(r=>!isPlannedJournalRow(r)).length
      const futureCount=added.filter(r=>isPlannedJournalRow(r)).length
      const conflictNote=decoded.fieldConflicts?.length
        ?'\n'+uiFormat(tr('Смешанных записей со спором полей: %1$d (приоритет у planned/arrivalClock).','Mixed records with conflicting fields: %1$d (planned/arrivalClock kept).'),decoded.fieldConflicts.length)
        :''
      const disputedNote=disputed.length
        ?'\n'+uiFormat(tr('Пропущено спорных совпадений (разные номера или время): %1$d.','Disputed matches skipped (different flight numbers or times): %1$d.'),disputed.length)
        :''
      if(!confirm(uiFormat(tr('Импорт из .skyobs\nНайдено перелётов: %1$s\nНовых: %2$s (прошлых: %3$s, будущих планов: %4$s)\nПропущено дублей: %5$s\n\nДобавить новые записи в журнал?','Import from .skyobs\nFlights found: %1$s\nNew: %2$s (past: %3$s, upcoming plans: %4$s)\nDuplicates skipped: %5$s\n\nAdd the new entries to the logbook?'),imported.length,added.length,pastCount,futureCount,dups)+conflictNote+disputedNote))return msg(tr('Импорт .skyobs отменён.','The .skyobs import was cancelled.'))
      const syncPlans=futureCount>0&&confirm(uiFormat(tr('Добавить будущие планы (%1$d) в локальный список отслеживания? Внешние и платные запросы при импорте не выполняются.','Add upcoming plans (%1$d) to local tracking? No external or paid API requests are made during import.'),futureCount))
      if(!commit([...saved,...added],true,syncPlans))return
      msg(uiFormat(tr('✓ Импортировано из .skyobs: +%1$s (прошлых: %2$s, будущих: %3$s, дублей: %4$s).','✓ Imported from .skyobs: +%1$s (past: %2$s, upcoming: %3$s, duplicates: %4$s).'),added.length,pastCount,futureCount,dups))
    }catch(e){
      msg(e?.message==='format'
        ?tr('Файл не похож на резервную копию SkyObs (.skyobs).','This file does not look like a SkyObs backup (.skyobs).')
        :e?.message==='data'||e?.message==='empty'
          ?tr('Файл .skyobs расшифрован, но содержит повреждённые или пустые данные журнала.','The .skyobs file was decrypted, but its logbook data is corrupted or empty.')
          :tr('Неверный пароль или повреждённый зашифрованный файл .skyobs.','Wrong password or corrupted encrypted .skyobs file.'))
    }
  }
  const decisions=new Map()
  const inOtherSection=(savedByRoute,r)=>(savedByRoute.get(route(r))||[]).some(x=>isPlannedJournalRow(x)!==isPlannedJournalRow(r)&&same(x,r))
  function calculate(){
    const savedByRoute=indexJournalByRoute(saved)
    const selected=preview.rows.filter(r=>!excluded.has(r)&&!inOtherSection(savedByRoute,r))
      .map(r=>r.divertedTo?applyDiversionChoice(r,diversionConfirmed.has(r)):r)
    return choices.map((mode,i)=>reconcile(saved,selected,!!i,mode,decisions))
  }
  function summary(change){
    return tr('Добавится ','To add ')+change.added+tr(' · изменится ',' · to change ')+change.updated+tr(' · удалится ',' · to remove ')+change.removed+
      (change.unmatched?tr(' · без пары в журнале ',' · without a match in the logbook ')+change.unmatched:'')+
      (change.models?tr(' · моделей +',' · models +')+change.models:'')+(change.tails?tr(' · регистраций +',' · registrations +')+change.tails:'')+(change.conflicts?.length?tr(' · спорных ',' · disputed ')+change.conflicts.length:'')
  }
  function update(){
    const valid=$('valid').value
    const mode=step===1&&valid!=='yes'?'skip':$('operation').value
    if(step<2)choices[step]=mode
    $('operation').hidden=step===2||step===1&&valid!=='yes'
    $('choose').hidden=step===2||mode==='skip'
    const c=calculate()
    const savedByRoute=indexJournalByRoute(saved)
    const blank=mode==='replace'&&!preview.rows.some(r=>r.future===!!step&&!excluded.has(r)&&!inOtherSection(savedByRoute,r))
    if(step===2){
      $('choose').replaceChildren()
      const disputed=c.flatMap(x=>x.conflicts||[])
      $('choose').hidden=!disputed.length
      for(const {row,candidates} of disputed){
        const field=line($('choose'),'label',(candidates.length>1?tr('Несколько совпадений','Several matches'):tr('Номера различаются','The numbers differ'))+' · CSV · '+label(row)+' · '+[row.model,row.registration].filter(Boolean).join(' · '))
        const select=line(field,'select','')
        select.append(new Option(tr('Пропустить спорное совпадение','Skip the disputed match'),''))
        candidates.forEach((candidate,i)=>select.append(new Option(tr('Дополнить · ','Fill in · ')+label(candidate)+' · '+[candidate.model,candidate.registration].filter(Boolean).join(' · '),String(i),false,decisions.get(row)===candidate)))
        select.onchange=()=>{
          const dest=candidates[select.value]
          for(const [k,v] of decisions)if(k===row||v===dest)decisions.delete(k)
          if(dest)decisions.set(row,dest)
          update()
        }
      }
    }
    const modified=c.some(x=>x.added+x.updated+x.removed>0)
    $('next').disabled=step===2?!modified:blank||step===1&&!valid
    text('delta',step===2?tr('Прошлые · ','Past · ')+summary(c[0])+tr('\nБудущие · ','\nUpcoming · ')+summary(c[1])+
      tr('\nПланы с полными данными попадут в отслеживание. Удалённые из импорта будущие рейсы будут сняты с отслеживания, кроме самостоятельных записей и рейсов поездок.','\nPlans with complete data will be tracked. Upcoming flights removed from the import will no longer be tracked, except for your own entries and flights that belong to trips.')+(modified?'':tr('\nИзменений нет.','\nNo changes.')):
      summary(c[step])+(mode==='fill'?tr('\nЗаполняются только пустые поля совпавших записей.','\nOnly empty fields of matching entries are filled in.'):'')+(mode==='replace'?tr('\nБудут заменены только импортированные записи этого раздела. Ручные отметки сохранятся.','\nOnly the imported entries of this section will be replaced. Your own entries stay.'):'')+(blank?tr('\nДля замены выберите строки.','\nSelect the rows to replace.'):''))
  }
  function showStep(){
    const rows=preview.rows.filter(r=>r.future===!!step)
    const savedByRoute=indexJournalByRoute(saved)
    text('step',step===2?tr('Подтверждение','Confirmation'):(step?tr('Будущие · ','Upcoming · '):tr('Прошлые · ','Past · '))+rows.length)
    const other=preview.rows.filter(r=>inOtherSection(savedByRoute,r)).length
    const scope=step===2?preview.rows:rows
    const missing=[...new Set(scope.flatMap(r=>[r.from,r.to]).filter(k=>!ports()[k]))]
    const problems=Object.entries(preview.reasons).map(([k,v])=>k+' · '+v)
    text('counts',(preview.source?tr('Источник · ','Source · ')+preview.source+'\n':'')+
      tr('Модель указана · ','Model known · ')+scope.filter(r=>r.model).length+'/'+scope.length+
      tr(' · регистрация · ',' · registration · ')+scope.filter(r=>r.registration).length+'/'+scope.length+
      tr(' · без координат · ',' · without coordinates · ')+missing.length+(missing.length?' ('+missing.slice(0,6).join(', ')+(missing.length>6?'…':'')+')':'')+
      tr('\nПовторов в CSV · ','\nDuplicates in the CSV · ')+preview.repeats+tr(' · пропущено · ',' · skipped · ')+preview.skipped+
      (problems.length?' ('+problems.join(', ')+')':'')+
      (other?tr(' · Уже есть в другом разделе · ',' · Already in the other section · ')+other+tr('. Проверьте дату в журнале. Эти строки пропущены.','. Check the date in the logbook. These rows are skipped.'):''))
    $('actual').hidden=step!==1
    $('operation').value='add';$('valid').value=''
    $('choose').replaceChildren()
    const eligible=new Set(rows.filter(r=>!inOtherSection(savedByRoute,r)))
    const divertedRows=step<2?rows.filter(r=>eligible.has(r)&&r.divertedTo):[]
    if(divertedRows.length){
      const box=line($('choose'),'div','')
      line(box,'p',tr('Требуют подтверждения маршрута','Needs route confirmation'))
      for(const r of divertedRows){
        const prompt=uiFormat(tr('Засчитать посадку на запасном %1$s вместо %2$s','Count landing at diversion airport %1$s instead of %2$s'),r.divertedTo,r.plannedTo||r.to)
        check(box,label(r)+' · '+prompt,diversionConfirmed.has(r),on=>{
          if(on)diversionConfirmed.add(r);else diversionConfirmed.delete(r)
          update()
        })
      }
    }
    if(step<2)foldRows($('choose'),tr('Рейсы из файла','Flights from the file'),rows,(parent,r,updateLabel)=>{
      if(!eligible.has(r)){
        line(parent,'p',label(r)+tr(' · уже в другом разделе',' · already in the other section'))
        return
      }
      const plan=scheduled(r,ports())
      const divNote=formatDiversionNotice(r)
      const hint=(divNote?' · '+divNote:'')+(!r.future?'':!plan?tr(' · не хватает данных для отслеживания',' · not enough data for tracking'):
        r.minutes&&plan.arrival-plan.departure!==r.minutes*60000?tr(' · проверьте длительность, используются местные часы',' · check the duration, local times are used'):'')
      check(parent,label(r)+hint,!excluded.has(r),on=>{if(on)excluded.delete(r);else excluded.add(r);updateLabel();update()})
    },()=>rows.filter(r=>eligible.has(r)&&!excluded.has(r)).length)
    text('next',step===2?tr('Применить','Apply'):tr('Далее','Next'))
    update();window.scrollTo(0,0)
  }
  $('next').onclick=()=>{
    if(step===2){
      const [a,b]=calculate()
      commit([...a.list,...b.list],true,choices[1]!=='skip')
    }else{step=step===0&&preview.rows.some(r=>r.future)?1:2;showStep()}
  }
  $('valid').onchange=$('operation').onchange=update
  $('abort').onclick=()=>{$('review').hidden=true;$('resultsPanel').hidden=false;preview=null;$('choose').replaceChildren()}
  $('readText').onclick=()=>{
    const file=new Blob([$('csvText').value],{type:'text/csv'})
    loadFile(file)
  }
  $('csv').onchange=()=>{
    const file=$('csv').files[0];$('csv').value=''
    if(file)loadFile(file)
  }
  async function loadFile(file){
    try{
      if(!file.size||file.size>4194304)throw Error()
      const raw=new TextDecoder('utf-8',{fatal:true}).decode(await file.arrayBuffer())
      if(raw.includes('\0'))throw Error()
      preview=readJournal(raw,ports(),today(),Date.now())
      const aliases=new Map()
      for(const r of saved)for(const [code,target] of [[r.sourceFrom,r.from],[r.sourceTo,r.to]]){
        if(code)aliases.set(code,aliases.has(code)&&aliases.get(code)!==target?null:target)
      }
      for(const row of preview.rows){
        for(const [key,src] of [['from','sourceFrom'],['to','sourceTo']]){
          const target=aliases.get(row[src]||row[key])
          if(target){row[src]??=row[key];row[key]=target}
        }
        if(row.from===row.to)throw Error('alias')
        row.future=futureAt(row.day,row.clock,ports()[row.from]?.[2],today(),Date.now())
      }
      if(dialog.hidden)return
      if(!preview.rows.length||!Object.keys(ports()).length)throw Error()
      $('csvText').value=''
      step=preview.rows.some(r=>!r.future)?0:1
      decisions.clear();diversionConfirmed.clear();excluded=new Set();choices=['skip','skip']
      $('review').hidden=false;$('resultsPanel').hidden=true;msg('')
      showStep()
    }catch{msg(tr('Проверьте файл CSV/TXT (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air), дату и аэропорты.','Check the CSV/TXT file (myFlightradar24, Flighty, byAir, OpenFlights, App in the Air), date, and airports.'))}
  }
  // Repaints the open profile after the interface language changes.
  return function relabel(){
    msg('');text('legError','')
    showTools(!$('journalTools').hidden)
    if(dialog.hidden)return
    refresh()
    if(preview&&!$('review').hidden)showStep()
  }
}

export function report(rows,ports){
  const byYear=new Map(),routes=new Map(),airlines=new Map(),planes=new Map(),registrations=new Map(),airports=new Map(),countries=new Map()
  const count=(map,k)=>{if(k)map.set(k,(map.get(k)||0)+1)}
  const timed=rows.filter(r=>safeFlightMinutes(r.minutes)>0).sort((a,b)=>safeFlightMinutes(a.minutes)-safeFlightMinutes(b.minutes))
  for(const row of rows){
    const year=row.day.slice(0,4)
    if(!byYear.has(year))byYear.set(year,[])
    byYear.get(year).push(row)
    count(routes,row.from+' → '+row.to)
    count(airlines,row.airline||/^([A-Z0-9]{2})[0-9]+[A-Z]?$/.exec(row.number)?.[1])
    count(planes,row.model)
    count(registrations,tail(row.registration))
    for(const code of [row.from,row.to]){
      count(airports,code)
      count(countries,ports[code]?.[6])
    }
  }
  return {years:[...byYear].sort(([a],[b])=>b.localeCompare(a)).map(([year,group])=>({year,count:group.length,...totals(group,ports)})),
    rankings:[['Маршруты',routes],['Аэропорты',airports],['Страны · вылеты и прилёты',countries],['Авиакомпании',airlines],['Модели самолётов',planes],['Регистрации',registrations],['Повторные борта',new Map([...registrations].filter(([,v])=>v>1))]],
    longest:timed.at(-1),shortest:timed[0]}
}
export function exportCsv(rows){
  const field=value=>{
    const s=String(value??'')
    return '"'+(/^[=+@\-\t\r]/.test(s)?"'":'')+s.replaceAll('"','""')+'"'
  }
  const header='Date,Flight number,From,To,Dep time,Arr time,Duration,Airline,Aircraft,Registration,Seat type,Flight class,Seat number,Flight reason,Note,Dep_id,Arr_id,Airline_id,Aircraft_id,SourceFrom,SourceTo,CsvMinutes,Diverted to,PlannedTo'
  const named=(s,code)=>s&&code?s+' ('+code+')':s
  return '\uFEFF'+[header,...rows.map(r=>{const m=safeFlightMinutes(r.minutes);return [r.day,r.number,r.from,r.to,r.clock,journalArrivalClock(r),
    m?Math.floor(m/60)+':'+String(m%60).padStart(2,'0'):'',named(r.airline,r.airlineCodes),named(r.model,r.equipmentCode),r.registration,r.seat,r.cabin,r.seatNumber,r.reason,r.note,r.depId,r.arrId,r.airlineId,r.aircraftId,r.sourceFrom,r.sourceTo,r.csvMinutes,r.divertedTo,r.plannedTo].map(field).join(',')})].join('\r\n')+'\r\n'
}

export function applyDiversionChoice(row,useDivertedDestination){
  if(!row||!row.divertedTo)return {...row}
  const origTo=row.plannedTo||row.to
  if(useDivertedDestination&&row.divertedTo!==row.from){
    return {...row,to:row.divertedTo,plannedTo:origTo}
  }
  const next={...row,to:origTo}
  delete next.plannedTo
  return next
}

export function formatDiversionNotice(row,lang){
  if(!row?.divertedTo)return ''
  if(row.plannedTo&&row.to===row.divertedTo&&row.plannedTo!==row.divertedTo){
    return uiFormat(tr('Уход на запасной: %1$s (по плану: %2$s)','Diverted to %1$s (scheduled: %2$s)',lang),row.divertedTo,row.plannedTo)
  }
  return uiFormat(tr('Уход на запасной: %1$s (оставлен плановый прилёт: %2$s)','Diverted to %1$s (scheduled destination kept: %2$s)',lang),row.divertedTo,row.to)
}

function isCancelledFlight(f){
  const st=String(f?.status||'').trim()
  return st==='Отменён'||st.toUpperCase()==='CANCELED'||st.toUpperCase()==='CANCELLED'||f?.stage==='cancelled'||f?.cancelled===true
}

function isDivertedFlight(f){
  const st=String(f?.status||'').trim()
  return st==='Изменён маршрут'||st.toUpperCase()==='DIVERTED'||f?.stage==='diverted'
}

function hasConfirmedFlightArrival(f,now){
  if(!f||isCancelledFlight(f)||isDivertedFlight(f)||f.archivedByEstimate)return false
  const st=String(f.status||'').trim()
  if(st==='Приземлился'||st==='У гейта'||st.toUpperCase()==='ARRIVED')return true
  if(f.arr?.actual&&Number(f.arr.time??f.arrival??0)<=now)return true
  if(f.touchdownUtc&&Date.parse(f.touchdownUtc)<=now)return true
  if(f.atGateUtc&&Date.parse(f.atGateUtc)<=now)return true
  return false
}

export function archiveJournalCandidates(flights,saved,ports,future,now=Date.now()){
  const list=Array.isArray(flights)?flights:[]
  const savedByRoute=indexJournalByRoute(saved)
  const confirmed=[]
  const disputed=[]
  for(const f of list){
    if(!f||f.demo||isCancelledFlight(f)||!f.from||!f.to||f.from===f.to||!Number.isFinite(f.departure))continue
    const [day,clock]=wall(f.departure,ports?.[f.from]?.[2]||'UTC').split('T')
    const mins=Number.isFinite(f.arrival)?safeFlightMinutes(Math.round((f.arrival-f.departure)/60000)):0
    const row={
      day,clock,from:f.from,to:f.to,number:f.number||'',minutes:mins,future:!!future,imported:false,
      model:f.model||f.aircraftModel||'',registration:f.registration||'',airline:f.airline||'',
    }
    if((savedByRoute.get(route(row))||[]).some(ex=>same(ex,row)))continue
    if(future){
      if(isDivertedFlight(f)||f.archivedByEstimate)continue
      if(f.departure>now)confirmed.push(row)
      continue
    }
    if(hasConfirmedFlightArrival(f,now)){
      confirmed.push(row)
    }else if(isDivertedFlight(f)){
      const div=typeof f.divertedTo==='string'&&/^[A-Z]{3,4}$/i.test(f.divertedTo.trim())&&f.divertedTo.trim().toUpperCase()!==f.from
        ?f.divertedTo.trim().toUpperCase():''
      disputed.push(div?{...row,divertedTo:div,confirmationReason:'diverted'}:{...row,confirmationReason:'diverted'})
    }else if(f.archivedByEstimate||(Number.isFinite(f.arrival)&&f.arrival<=now)){
      disputed.push({...row,confirmationReason:'unconfirmed'})
    }
  }
  return {confirmed,disputed}
}

export function appendSelectedLegs(saved,picked){
  const result=[...saved]
  const byRoute=indexJournalByRoute(result)
  for(const r of picked){
    if(!r)continue
    const k=route(r)
    let bucket=byRoute.get(k)
    if(bucket&&bucket.some(x=>same(x,r)))continue
    result.push(r)
    if(bucket)bucket.push(r)
    else byRoute.set(k,[r])
  }
  return result
}

export function dedupeJournalImport(saved,imported,options={}){
  const existing=Array.isArray(saved)?saved:[]
  const incoming=Array.isArray(imported)?imported:[]
  const sameFn=typeof options?.sameFn==='function'?options.sameFn:same
  const existingByRoute=indexJournalByRoute(existing)
  const added=[]
  const addedByRoute=new Map()
  const disputed=[]
  let duplicatesExisting=0
  let duplicatesInBatch=0
  for(const row of incoming){
    if(!row)continue
    const k=route(row)
    const exBucket=existingByRoute.get(k)
    if(exBucket){
      const exMatches=exBucket.filter(ex=>sameFn(ex,row))
      if(exMatches.length){
        if(exMatches.length>1||exMatches.some(ex=>isDisputedJournalMatch(ex,row))){
          disputed.push({row,candidates:exMatches,source:'existing'})
        }else{
          duplicatesExisting++
        }
        continue
      }
    }
    const addBucket=addedByRoute.get(k)
    if(addBucket){
      const batchMatches=addBucket.filter(seen=>sameFn(seen,row))
      if(batchMatches.length){
        if(batchMatches.length>1||batchMatches.some(seen=>isDisputedJournalMatch(seen,row))){
          disputed.push({row,candidates:batchMatches,source:'batch'})
        }else{
          duplicatesInBatch++
        }
        continue
      }
    }
    added.push(row)
    if(addBucket)addBucket.push(row)
    else addedByRoute.set(k,[row])
  }
  return {
    added,
    duplicatesExisting,
    duplicatesInBatch,
    duplicatesTotal:duplicatesExisting+duplicatesInBatch,
    disputed,
  }
}

export function commitJournalRows({storage=globalThis.localStorage,key='skyobs.journal.v1',saved=[],next=[],batch=false,cards=null,saveCards=null,onMirror=null}){
  const backup=key+'-undo'
  let before=null
  let prevBackup=null
  let wroteMain=false
  let wroteBackup=false
  const restoreBackup=()=>{
    try{
      if(prevBackup===null)storage.removeItem(backup)
      else storage.setItem(backup,prevBackup)
    }catch{}
  }
  const restoreMain=()=>{
    try{
      if(before===null)storage.removeItem(key)
      else storage.setItem(key,before)
    }catch{}
  }
  try{
    before=storage.getItem(key)
    if(JSON.stringify(saved)!==(before||'[]'))return {ok:false,reason:'conflict'}
    prevBackup=storage.getItem(backup)
    const serializedNext=JSON.stringify(next)
    if(batch){
      storage.setItem(backup,JSON.stringify({before:saved,after:next}))
      wroteBackup=true
    }else{
      storage.removeItem(backup)
      wroteBackup=true
    }
    storage.setItem(key,serializedNext)
    wroteMain=true
    if(cards&&typeof saveCards==='function'){
      let synced=false
      let syncErr=null
      try{synced=Boolean(saveCards(cards))}catch(err){syncErr=err}
      if(!synced){
        restoreMain()
        restoreBackup()
        return {ok:false,reason:'sync',error:syncErr}
      }
    }
    if(typeof onMirror==='function')onMirror(key,serializedNext)
    return {ok:true,reason:null,undo:batch?saved:null}
  }catch(error){
    if(wroteMain)restoreMain()
    if(wroteBackup)restoreBackup()
    return {ok:false,reason:'storage',error}
  }
}
