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
    const op=clean(x.operatingCarrier?.iata??x.operatingAirline?.iata,3)
    if(/^[A-Z0-9]{2}$/.test(op))row.operatingCarrier=op
    const opNumber=clean(x.operatingFlightNumber,8)
    if(opNumber)row.operatingNumber=op&&/^\d/.test(opNumber)?op+opNumber:opNumber
    const key=[number,from,to,departure].join('/')
    result.set(key,mergeFacts(result.get(key),row))
  }
  return [...result.values()].slice(0,15)
}
export function mergeFacts(old,row){
  if(!old||old.from!==row.from||old.to!==row.to||old.departure!==row.departure||canonical(old.number)!==canonical(row.number))return row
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
