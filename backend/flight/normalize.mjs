// Shared contract. No network, credentials or UI dependencies.
export const canonical=n=>String(n||'').replace(/[\s\p{Pd}\u2212]/gu,'').toUpperCase().replace(/^([A-Z0-9]{2})0+(?=\d)/,'$1')
const utc=v=>{
  if(typeof v!=='string')return
  const s=v.trim().replace(/^(\d{4}-\d\d-\d\d) /,'$1T')
  if(!/^\d{4}-\d\d-\d\dT\d\d:\d\d(?::\d\d(?:\.\d+)?)?(?:Z|[+-]\d\d:\d\d)?$/.test(s))return
  const ms=Date.parse(/(?:Z|[+-]\d\d:\d\d)$/.test(s)?s:s+'Z')
  if(Number.isFinite(ms))return ms
}
const planned=e=>utc(e.scheduledTime?.utc??(e.date?.utc&&e.time?.utc?e.date.utc+'T'+e.time.utc:undefined))
const clean=(v,length=12)=>String(v??'').trim().toUpperCase().replace(/[^A-Z0-9-]/g,'').slice(0,length)
// «0» приходит, когда терминал неизвестен, см. knownTerminal в приложении.
const terminalOf=v=>{const t=clean(v,6);return t==='0'?'':t}
function event(e,arr){
  for(const actual of [true,false]){
    const stamps=e?.[actual?'actualTime':'estimatedTime']
    for(const name of arr?['onGround','inGate']:actual?['offGround']:['outGate','offGround']){
      const time=utc(stamps?.[name]?.utc)
      if(time)return {time,actual}
    }
    const time=utc(stamps?.utc??(!actual?e?.revisedTime?.utc:undefined))
    if(time)return {time,actual}
  }
}
const states={inair:'В полёте',enroute:'В полёте',departed:'В полёте',outgate:'Отход от гейта',approaching:'Заход на посадку',landed:'Приземлился',arrived:'Приземлился',ingate:'У гейта',canceled:'Отменён',cancelled:'Отменён',scheduled:'По расписанию',expected:'Ожидается',delayed:'Задержан',diverted:'Изменён маршрут',checkin:'Регистрация',boarding:'Посадка',gateclosed:'Выход закрыт'}
const stageRanks={
  'По расписанию':0,'Ожидается':0,'Задержан':0,
  'Регистрация':1,
  'Посадка':2,
  'Выход закрыт':3,'Посадка окончена':3,
  'Отход от гейта':4,'Вылетел':4,
  'В полёте':5,
  'Заход на посадку':6,'На подлёте':6,'Приближается':6,
  'Приземлился':7,'Прибыл':7,
  'У гейта':8,
}
export const flightStageRank=s=>Object.prototype.hasOwnProperty.call(stageRanks,s)?stageRanks[s]:-1
const RADAR_FRESHNESS_MS=30*60000
function radarCallsignConflicts(callsign,number){
  const cs=String(callsign||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  const fn=String(number||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  const csD=cs.match(/(\d+)/)?.[1]?.replace(/^0+/,'')||''
  const fnD=fn.match(/(\d+)/)?.[1]?.replace(/^0+/,'')||''
  return Boolean(csD&&fnD&&csD!==fnD)
}
export function hasConfirmedAirborneRadar(f,refNow=Date.now()){
  if(!f||f.status==='Отменён'||f.approx)return false
  if(f.onGround!==false)return false
  if(!(f.airborne===true||Number(f.altitudeM||0)>=150))return false
  if(radarCallsignConflicts(f.callsign||f.liveCallsign,f.number))return false
  if(Number.isFinite(f.signal)){
    if(Number.isFinite(refNow)&&refNow-f.signal>RADAR_FRESHNESS_MS)return false
    if(Number.isFinite(f.departure)&&f.signal<f.departure-60*60000)return false
  }
  return true
}
export function hasConfirmedLanding(f,refNow=Date.now()){
  if(!f||f.status==='Отменён'||f.status==='Изменён маршрут')return false
  if(flightStageRank(f.status)>=7)return true
  return Boolean(f.arr?.actual&&(!Number.isFinite(f.arr.time)||!Number.isFinite(refNow)||f.arr.time<=refNow))
}
export function hasConfirmedDeparture(f,refNow=Date.now()){
  if(!f||f.status==='Отменён')return false
  if(hasConfirmedLanding(f,refNow))return true
  if(flightStageRank(f.status)>=4)return true
  if(f.dep?.actual&&(!Number.isFinite(f.dep.time)||!Number.isFinite(refNow)||f.dep.time<=refNow))return true
  return hasConfirmedAirborneRadar(f,refNow)
}
export function confirmedStageRank(f,refNow=Date.now()){
  if(!f)return -1
  return Math.max(
    flightStageRank(f.status),
    hasConfirmedLanding(f,refNow)?7:-1,
    hasConfirmedAirborneRadar(f,refNow)?5:-1,
    hasConfirmedDeparture(f,refNow)?4:-1,
  )
}
export function parseFlights(raw,filter={},updated=Date.now()){
  const data=Array.isArray(raw)?raw:raw?.data
  if(!Array.isArray(data))return []
  const result=new Map()
  for(const x of data.slice(0,100)){
    const d=x?.departure,a=x?.arrival
    if(!d||!a)continue
    const aero=x.sourceProvider==='AeroDataBox'||(!x.carrier&&!!x.number)
    const number=canonical(aero?x.number:(x.carrier?.iata??'')+(x.flightNumber??'')+(x.serviceSuffix??''))
    const from=d.airport?.iata,to=a.airport?.iata
    if(!/^[A-Z0-9]{2}\d{1,4}[A-Z]?$/.test(number)||![from,to].every(c=>/^[A-Z]{3}$/.test(c))||from===to)continue
    if(filter.number&&canonical(filter.number)!==number||filter.from&&from!==filter.from||filter.to&&to!==filter.to)continue
    const date=d.date?.local||d.scheduledTime?.local?.slice(0,10)
    if(date&&filter.date&&date!==filter.date)continue
    const departure=planned(d),arrival=planned(a)
    if(!departure||!arrival||departure>=arrival||arrival-departure>86400000||arrival>=4102444800000)continue
    const details=Array.isArray(x.statusDetails)?x.statusDetails.filter(t=>t&&String(t.irregularOperationType).toLowerCase()!=='recovery'):[]
    const s=details.length===1?details[0]:undefined
    const state=String(s?.state??x.status??'').toLowerCase()
    const status=String(s?.irregularOperationType).toLowerCase()==='diversion'?'Изменён маршрут':
      state==='scheduled'&&String(s?.departure?.estimatedTime?.outGateTimeliness).toLowerCase()==='delayed'?'Задержан':states[state]||'Статус не получен'
    const diverted=status==='Изменён маршрут'
    const type=x.aircraft?.model??x.aircraft?.type??s?.equipment?.aircraftType??x.aircraftType
    const model=typeof type==='string'?type.trim().slice(0,48):''
    const row={model,registration:clean(s?.equipment?.aircraftRegistrationNumber??x.aircraft?.reg??x.aircraft?.registration??s?.aircraft?.registration),number,from,to,departure,arrival,updated,status,source:aero?'AeroDataBox':'OAG',
      checkIn:clean(s?.departure?.checkInCounter),baggage:diverted?'':clean(s?.arrival?.baggage),
      departureTerminal:terminalOf(s?.departure?.actualTerminal??d.terminal),gate:clean(s?.departure?.gate??d.gate),terminal:diverted?'':terminalOf(s?.arrival?.actualTerminal??a.terminal),
      dep:event(s?.departure??d,false),arr:diverted?undefined:event(s?.arrival??a,true)}
    const cs=clean(s?.callSign??x.callSign??x.callsign,9)
    if(/^[A-Z0-9]{2,8}$/.test(cs))row.operationalCallsign=cs
    const rawMoveId=String(x.movementId??x.flightId??x.oagId??x.id??'').trim()
    if(/^[A-Za-z0-9._:-]{4,64}$/.test(rawMoveId))row.movementId=rawMoveId
    const op=clean(x.operatingCarrier?.iata??x.operatingAirline?.iata,3)
    if(/^[A-Z0-9]{2}$/.test(op))row.operatingCarrier=op
    const opNumber=clean(x.operatingFlightNumber,8)
    if(opNumber)row.operatingNumber=op&&/^\d/.test(opNumber)?op+opNumber:opNumber
    const key=[number,from,to,departure].join('/')
    result.set(key,mergeFacts(result.get(key),row))
  }
  return [...result.values()].slice(0,15)
}
function sameFlightNumberIdentity(a,b){
  const ca=canonical(a),cb=canonical(b)
  if(!ca||!cb)return false
  if(ca===cb)return true
  const ma=/^(SU|FV)(6\d{3})$/.exec(ca),mb=/^(SU|FV)(6\d{3})$/.exec(cb)
  return Boolean(ma&&mb&&ma[2]===mb[2])
}

function isoDateDiffDays(a,b){
  if(!/^\d{4}-\d{2}-\d{2}$/.test(a||'')||!/^\d{4}-\d{2}-\d{2}$/.test(b||''))return NaN
  return Math.round((Date.parse(a+'T00:00:00Z')-Date.parse(b+'T00:00:00Z'))/86400000)
}

/**
 * Multi-step matcher for provider flight responses against a tracked flight.
 * Order:
 *  1) Provider movementId match
 *  2) Exact scheduled departure timestamp on same route
 *  3) Unknown scheduled time -> unique candidate on the same local departure date
 *  4) Same local departure date with schedule shift (<=12h unique, or unique within 3h with >=3h margin)
 *  5) Cross-midnight schedule shift (+-1 local day, <=6h absolute difference, unique)
 *  6) Confirmed diversion (origin matches, destination changed with DIVERTED status, <=6h or same date when unknown)
 * Never mixes yesterday's and today's flights (24h apart) and never auto-binds ambiguous duplicates.
 */
export function matchFlightCandidate(saved,candidates,{localDateOf}={}){
  if(!saved||!Array.isArray(candidates)||!candidates.length)return null
  const from=String(saved.from||'').toUpperCase()
  const to=String(saved.to||'').toUpperCase()
  if(!from||!to)return null
  const dateOf=(row,code)=>{
    if(row?.localDate&&/^\d{4}-\d{2}-\d{2}$/.test(row.localDate))return row.localDate
    if(Number.isFinite(row?.departure)){
      if(typeof localDateOf==='function'){
        try{const d=localDateOf(row.departure,code);if(d&&/^\d{4}-\d{2}-\d{2}$/.test(d))return d}catch{}
      }
      return new Date(row.departure).toISOString().slice(0,10)
    }
    return ''
  }
  const savedDate=dateOf(saved,from)
  const savedDep=Number(saved.departure)
  const timeUnknown=saved.timeUnknown===true||!Number.isFinite(savedDep)
  const isDiverted=c=>c?.status==='Изменён маршрут'||c?.diverted===true

  // Deduplicate identical movement snapshots from one provider payload
  const seen=new Set()
  const pool=[]
  for(const c of candidates){
    if(!c||String(c.from||'').toUpperCase()!==from)continue
    if(!sameFlightNumberIdentity(c.number,saved.number))continue
    const cTo=String(c.to||'').toUpperCase()
    if(cTo!==to&&!(isDiverted(c)||(c.originalTo&&String(c.originalTo).toUpperCase()===to)))continue
    const k=c.movementId?('m:'+c.movementId):[canonical(c.number),from,cTo,c.departure||0,c.arrival||0].join('/')
    if(seen.has(k))continue
    seen.add(k)
    pool.push(c)
  }
  if(!pool.length)return null

  // 1. Provider movement ID
  if(saved.movementId){
    const byId=pool.filter(c=>c.movementId&&c.movementId===saved.movementId)
    if(byId.length===1)return byId[0]
    if(byId.length>1)return null
  }

  const sameRoute=pool.filter(c=>String(c.to||'').toUpperCase()===to)

  // 2. Exact scheduled departure match on same route
  if(!timeUnknown){
    const exact=sameRoute.filter(c=>c.departure===savedDep)
    if(exact.length===1)return exact[0]
    if(exact.length>1)return null
  }

  // 3. Unknown departure time -> unique candidate on the same local departure date
  if(timeUnknown){
    const onDay=sameRoute.filter(c=>!savedDate||dateOf(c,from)===savedDate)
    if(onDay.length===1)return onDay[0]
    if(onDay.length>1)return null
  }else{
    // 4. Same local departure date, schedule shift (up to 12h)
    const onDay=sameRoute.filter(c=>savedDate&&dateOf(c,from)===savedDate&&Number.isFinite(c.departure)&&Math.abs(c.departure-savedDep)<=12*3600000)
    if(onDay.length===1)return onDay[0]
    if(onDay.length>1){
      const sorted=onDay.map(c=>({c,d:Math.abs(c.departure-savedDep)})).sort((a,b)=>a.d-b.d)
      if(sorted[0].d<=3*3600000&&sorted[1].d-sorted[0].d>=3*3600000)return sorted[0].c
      return null
    }

    // 5. Cross-midnight reschedule (+-1 operating day, <=6h absolute shift so 24h-apart daily flights NEVER collide)
    const crossMidnight=sameRoute.filter(c=>{
      if(!Number.isFinite(c.departure))return false
      const dayDelta=Math.abs(isoDateDiffDays(dateOf(c,from),savedDate))
      return dayDelta===1&&Math.abs(c.departure-savedDep)<=6*3600000
    })
    if(crossMidnight.length===1)return crossMidnight[0]
    if(crossMidnight.length>1)return null
  }

  // 6. Confirmed diversion (different destination airport with DIVERTED status)
  const diverted=pool.filter(c=>{
    if(String(c.to||'').toUpperCase()===to||!isDiverted(c))return false
    if(timeUnknown)return !savedDate||dateOf(c,from)===savedDate
    return Number.isFinite(c.departure)&&Math.abs(c.departure-savedDep)<=6*3600000
  })
  return diverted.length===1?diverted[0]:null
}

export function mergeFacts(old,row){
  if(!old)return row
  const sameNum=sameFlightNumberIdentity(old.number,row.number)
  const sameOrigin=old.from===row.from
  const sameDest=old.to===row.to
  const divertedDest=!sameDest&&row.status==='Изменён маршрут'
  const depCompatible=old.timeUnknown===true||old.departure===row.departure||(Number.isFinite(old.departure)&&Number.isFinite(row.departure)&&Math.abs(row.departure-old.departure)<=12*3600000)
  if(!sameNum||!sameOrigin||(!sameDest&&!divertedDest)||!depCompatible)return row
  const refNow=Math.max(Number(old.updated)||0,Number(row.updated)||0,Number(old.signal)||0)||Date.now()
  const unknownIncoming=!row.status||row.status==='Статус не получен'||row.status==='Статус не передан'
  const oldConfirmedRank=confirmedStageRank(old,refNow)
  const incomingIsCrit=row.status==='Отменён'||row.status==='Изменён маршрут'
  const incomingRank=flightStageRank(row.status)
  const incomingEffectiveRank=Math.max(
    incomingRank,
    !incomingIsCrit&&row.arr?.actual?7:-1,
    !incomingIsCrit&&row.dep?.actual?4:-1,
  )
  const oldDep=old.dep?.time||old.departure||0
  const newDep=row.dep?.time||row.departure||0
  const pushedLater=Boolean(oldDep&&newDep&&newDep-oldDep>=20*60000)
  const allowedPreDepReschedule=oldConfirmedRank>=1&&oldConfirmedRank<=3&&(row.status==='По расписанию'||row.status==='Ожидается'||row.status==='Задержан')&&pushedLater
  const regressionBlocked=!unknownIncoming&&(
    (oldConfirmedRank>=7&&incomingEffectiveRank<7)||
    (!incomingIsCrit&&!allowedPreDepReschedule&&oldConfirmedRank>=1&&incomingEffectiveRank>=0&&incomingEffectiveRank<oldConfirmedRank)
  )
  if(regressionBlocked){
    // Preserve confirmed airport/time fields when rejecting a regressive or post-arrival status packet.
    const kept={...old}
    kept.updated=Math.max(Number(old.updated)||0,Number(row.updated)||0)||Date.now()
    if(!kept.model&&row.model)kept.model=row.model
    if(!kept.registration&&row.registration)kept.registration=row.registration
    kept.status=flightStageRank(old.status)>=oldConfirmedRank?old.status:(oldConfirmedRank>=7?'Прибыл':'В полёте')
    kept.statusSource=old.statusSource||old.source||''
    kept.statusConflict={
      at:row.updated||Date.now(),
      kept:kept.status,
      keptSource:kept.statusSource,
      rejected:row.status,
      rejectedSource:row.source||'',
    }
    return kept
  }
  const next={...old,...row}
  if(old.id)next.id=old.id
  if(old.boardingTime&&!row.boardingTime)next.boardingTime=old.boardingTime
  if(old.documentSource&&!row.documentSource)next.documentSource=old.documentSource
  if(old.movementId&&!row.movementId)next.movementId=old.movementId
  if(row.timeUnknown!==true&&Number.isFinite(row.departure)&&Number.isFinite(row.arrival)&&row.arrival>row.departure&&row.arrivalUnknown!==true){
    next.timeUnknown=false
    next.arrivalUnknown=false
    next.scheduleConfirmed=true
  }
  if(divertedDest){
    next.originalTo=old.originalTo||old.to
    next.divertedTo=row.to
  }
  const regKey=v=>clean(v).replace(/-/g,'')
  if(row.registration&&old.registration&&regKey(row.registration)!==regKey(old.registration)){
    for(const k of ['hex','trackedHex','signal','lat','lon','skySource','airborne','heading','altitudeM','speedKmh','onGround','approx','operationalCallsign','callsign','aircraftModeS']){
      if(row[k]==null)delete next[k]
    }
  }
  const allowDivertClear=row.status==='Изменён маршрут'&&oldConfirmedRank<7
  for(const k of ['arr','dep']){
    if(k==='arr'&&allowDivertClear){delete next.arr;delete next.arrSource;continue}
    const planned=k==='dep'?old.departure:old.arrival
    const oldDelayed=Boolean(old[k]?.time&&planned&&old[k].time>planned)
    const keepOldDelay=oldDelayed&&!row[k]?.actual&&(unknownIncoming||!row[k]?.time||row[k].time<=planned&&unknownIncoming)
    if(!row[k]||old[k]?.actual&&!row[k]?.actual||keepOldDelay)next[k]=old[k]
    const owner=next[k]===old[k]?old:row
    if(next[k])next[k+'Source']=owner[k+'Source']||owner.source
  }
  if(allowDivertClear){
    next.terminal=''
    next.baggage=''
  }else{
    if(!row.terminal)next.terminal=old.terminal||''
  }
  if(!row.model&&(!row.registration||row.registration===old.registration))next.model=old.model||''
  if(row.model&&old.model&&row.model!==old.model&&!row.registration)next.registration=''
  for(const k of ['gate','departureTerminal','checkIn','registration','baggage']){
    if(k==='baggage'&&allowDivertClear)continue
    if(!row[k]&&!(k==='registration'&&row.model&&old.model&&row.model!==old.model))next[k]=old[k]||''
  }
  if(unknownIncoming&&old.status)next.status=old.status
  else if(!incomingIsCrit&&!allowedPreDepReschedule&&incomingRank>=0&&incomingRank<oldConfirmedRank){
    next.status=flightStageRank(old.status)>=oldConfirmedRank?old.status:(oldConfirmedRank>=7?'Прибыл':'В полёте')
  }
  if(!unknownIncoming){
    next.statusSource=row.statusSource||row.source||old.statusSource||old.source||''
    delete next.statusConflict
  }else{
    next.statusSource=old.statusSource||old.source||''
  }
  const isCrit=s=>s==='Отменён'||s==='Изменён маршрут'
  if(next.arr?.actual&&flightStageRank(next.status)<7&&!isCrit(next.status))next.status='Прибыл'
  else if(next.dep?.actual&&flightStageRank(next.status)<4&&!isCrit(next.status))next.status='В полёте'
  return next
}
export function oagQuery(input){
  const m=/^([A-Z0-9]{2})(\d{1,4})([A-Z]?)$/.exec(canonical(input.number))
  if(input.number&&!m||!m&&!input.from&&!input.to||![input.from,input.to].every(c=>!c||/^[A-Z]{3}$/.test(c))||
    !/^\d{4}-\d\d-\d\d$/.test(input.date)||!Number.isFinite(Date.parse(input.date))||new Date(input.date).toISOString().slice(0,10)!==input.date)return
  const q=new URLSearchParams({version:'v2',Content:'Status',CodeType:'IATA',Limit:'15',DepartureDateTime:input.date})
  if(m){q.set('CarrierCode',m[1]);q.set('FlightNumber',String(Number(m[2])))}
  if(input.from)q.set('DepartureAirport',input.from)
  if(input.to)q.set('ArrivalAirport',input.to)
  return q
}
