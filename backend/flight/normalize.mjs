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
const RAW_STAGE_MAP={
  'отменён':'CANCELED','отменен':'CANCELED','canceled':'CANCELED','cancelled':'CANCELED',
  'изменён маршрут':'DIVERTED','изменен маршрут':'DIVERTED','ушёл на запасной':'DIVERTED','ушел на запасной':'DIVERTED','уход на запасной':'DIVERTED','diverted':'DIVERTED','diversion':'DIVERTED',
  'приземлился':'ARRIVED','прибыл':'ARRIVED','у гейта':'ARRIVED','arrived':'ARRIVED','landed':'ARRIVED','ingate':'ARRIVED','at gate':'ARRIVED',
  'заход на посадку':'APPROACHING','на подлёте':'APPROACHING','на подлете':'APPROACHING','приближается':'APPROACHING','approaching':'APPROACHING','approach':'APPROACHING',
  'в полёте':'EN_ROUTE','в полете':'EN_ROUTE','inair':'EN_ROUTE','in air':'EN_ROUTE','in flight':'EN_ROUTE','enroute':'EN_ROUTE','en route':'EN_ROUTE',
  'отход от гейта':'DEPARTED','вылетел':'DEPARTED','departed':'DEPARTED','outgate':'DEPARTED','off gate':'DEPARTED',
  'выход закрыт':'GATE_CLOSED','посадка окончена':'GATE_CLOSED','gateclosed':'GATE_CLOSED','gate closed':'GATE_CLOSED',
  'посадка':'BOARDING','boarding':'BOARDING',
  'регистрация':'CHECK_IN','checkin':'CHECK_IN','check-in':'CHECK_IN',
  'задержан':'DELAYED','delayed':'DELAYED',
  'по расписанию':'SCHEDULED','ожидается':'SCHEDULED','scheduled':'SCHEDULED','expected':'SCHEDULED',
}
export function statusToStage(status){
  const key=String(status||'').trim().toLowerCase()
  return Object.prototype.hasOwnProperty.call(RAW_STAGE_MAP,key)?RAW_STAGE_MAP[key]:'UNKNOWN'
}
const RADAR_FRESHNESS_MS=30*60000
export const IATA_TO_ICAO_SHARED=Object.freeze({
  SU:'AFL',TK:'THY',LH:'DLH',AF:'AFR',KL:'KLM',BA:'BAW',LX:'SWR',OS:'AUA',
  AZ:'ITY',IB:'IBE',AY:'FIN',SK:'SAS',LO:'LOT',EK:'UAE',QR:'QTR',EY:'ETD',
  FZ:'FDB',PC:'PGT',DP:'PBD',S7:'SBI',U6:'SVR',FV:'SDM',UT:'UTA',W6:'WZZ',
  FR:'RYR',U2:'EZY',UA:'UAL',DL:'DAL',AA:'AAL',AS:'ASA',B6:'JBU',VS:'VIR',
  FJ:'FJI',SQ:'SIA',CX:'CPA',NH:'ANA',JL:'JAL',KE:'KAL',OZ:'AAR',TG:'THA',
  QF:'QFA',NZ:'ANZ',AC:'ACA',AI:'AIC',JU:'ASL',A3:'AEE',J2:'AHY',KC:'KZR',
  RK:'RUK',W9:'WUK',W4:'WMT',HY:'UZB',B2:'BRU','2S':'STW',N4:'NWS',WZ:'RWZ',
  YC:'LLM',A4:'AZO','5N':'AUL','7R':'RLU',I8:'IZA',R3:'SYL','6R':'DRU',
})
const ICAO_TO_IATA_SHARED=Object.freeze(Object.fromEntries(Object.entries(IATA_TO_ICAO_SHARED).map(([k,v])=>[v,k])))

export function rossiyaSeriesDigits(raw){
  const s=String(raw||'').trim().toUpperCase().replace(/[\s\p{Pd}\u2212]+/gu,'')
  const m=/^(?:SU|AFL|FV|SDM)0?(6\d{3}[A-Z]?)$/.exec(s)
  return m?m[1]:null
}

export function parseFlightDesignator(raw){
  const clean=String(raw||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  if(!clean)return null
  const icaoMatch=/^([A-Z]{3})(\d{1,4})([A-Z]?)$/.exec(clean)
  if(icaoMatch){
    const icao=icaoMatch[1]
    const digits=icaoMatch[2].replace(/^0+(?=\d)/,'')||'0'
    return {carrier:icao,kind:'icao',iata:ICAO_TO_IATA_SHARED[icao]||null,icao,digits,suffix:icaoMatch[3]}
  }
  const iataMatch=/^([A-Z][A-Z0-9]|[0-9][A-Z])(\d{1,4})([A-Z]?)$/.exec(clean)
  if(iataMatch){
    const iata=iataMatch[1]
    const digits=iataMatch[2].replace(/^0+(?=\d)/,'')||'0'
    return {carrier:iata,kind:'iata',iata,icao:IATA_TO_ICAO_SHARED[iata]||null,digits,suffix:iataMatch[3]}
  }
  return null
}

export function parseOperationalCallsign(raw){
  const clean=String(raw||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  const m=/^([A-Z]{3})([A-Z0-9]{1,5})$/.exec(clean)
  if(!m||!/\d/.test(m[2]))return null
  return {icao:m[1],iata:ICAO_TO_IATA_SHARED[m[1]]||null,tail:m[2],clean}
}

export function radarCallsignsCompatible(callsign,number,{operatingCarrier,operationalCallsign}={}){
  const csClean=String(callsign||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  const fnClean=String(number||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  if(!csClean||!fnClean)return true
  const opClean=String(operationalCallsign||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
  if(opClean&&csClean===opClean)return true
  const cs=parseFlightDesignator(csClean)
  const fn=parseFlightDesignator(fnClean)
  const allowedIata=new Set()
  const allowedIcao=new Set()
  const addCarrier=code=>{
    const c=String(code||'').trim().toUpperCase().replace(/[^A-Z0-9]/g,'')
    if(!c)return
    if(c.length===2){allowedIata.add(c);if(IATA_TO_ICAO_SHARED[c])allowedIcao.add(IATA_TO_ICAO_SHARED[c])}
    else if(c.length===3){allowedIcao.add(c);if(ICAO_TO_IATA_SHARED[c])allowedIata.add(ICAO_TO_IATA_SHARED[c])}
  }
  if(fn){addCarrier(fn.iata);addCarrier(fn.icao)}
  if(operatingCarrier)addCarrier(operatingCarrier)
  if(rossiyaSeriesDigits(fnClean)){addCarrier('FV');addCarrier('SDM');addCarrier('SU');addCarrier('AFL')}
  if(cs&&fn){
    if(cs.digits!==fn.digits)return false
    if(fn.suffix&&cs.suffix&&cs.suffix!==fn.suffix)return false
    if(cs.icao&&allowedIcao.has(cs.icao))return true
    if(cs.iata&&allowedIata.has(cs.iata))return true
    if(cs.carrier===fn.carrier)return true
    // If callsign uses an unknown 3-letter ICAO not in our map, only reject when flight's ICAO IS known and differs.
    if(cs.kind==='icao'&&!cs.iata&&allowedIcao.size>0)return false
    if(cs.kind==='iata'&&allowedIata.size>0)return false
    return !cs.icao&&!cs.iata
  }
  const csOp=parseOperationalCallsign(csClean)
  if(csOp&&fn){
    if(allowedIcao.size>0)return allowedIcao.has(csOp.icao)
    return false
  }
  return csClean===fnClean
}

function radarCallsignConflicts(callsign,number,opts){
  const cs=String(callsign||'').trim()
  const fn=String(number||'').trim()
  if(!cs||!fn)return false
  return !radarCallsignsCompatible(cs,fn,opts)
}
export function hasConfirmedAirborneRadar(f,refNow=Date.now()){
  if(!f||statusToStage(f.status)==='CANCELED'||f.approx)return false
  if(f.onGround!==false)return false
  if(!(f.airborne===true||Number(f.altitudeM||0)>=150))return false
  if(radarCallsignConflicts(f.callsign||f.liveCallsign,f.number,{
    operatingCarrier:f.operatingCarrier||f.operatingCarrierIata,
    operationalCallsign:f.operationalCallsign,
  }))return false
  if(Number.isFinite(f.signal)){
    if(Number.isFinite(refNow)&&refNow-f.signal>RADAR_FRESHNESS_MS)return false
    if(Number.isFinite(f.departure)&&f.signal<f.departure-60*60000)return false
  }
  return true
}
export function hasConfirmedLanding(f,refNow=Date.now()){
  if(!f)return false
  const st=statusToStage(f.status)
  if(st==='CANCELED'||st==='DIVERTED')return false
  if(st==='ARRIVED'||flightStageRank(f.status)>=7)return true
  const arrAct=f.arr?.actual?(Number.isFinite(f.arr.time)?f.arr.time:true):f.arrActual
  if(arrAct===true)return true
  return Boolean(Number.isFinite(arrAct)&&(!Number.isFinite(refNow)||arrAct<=refNow))
}
export function hasConfirmedDeparture(f,refNow=Date.now()){
  if(!f)return false
  const st=statusToStage(f.status)
  if(st==='CANCELED')return false
  if(hasConfirmedLanding(f,refNow))return true
  if(st==='DEPARTED'||st==='EN_ROUTE'||st==='APPROACHING'||flightStageRank(f.status)>=4)return true
  const depAct=f.dep?.actual?(Number.isFinite(f.dep.time)?f.dep.time:true):f.depActual
  if(depAct===true)return true
  if(Number.isFinite(depAct)&&(!Number.isFinite(refNow)||depAct<=refNow))return true
  if(f.airborne===true&&f.onGround!==true&&!f.approx)return true
  return hasConfirmedAirborneRadar(f,refNow)
}
export function flightStage(f,refNow=Date.now()){
  if(!f)return 'UNKNOWN'
  const raw=statusToStage(f.status)
  if(raw==='CANCELED')return 'CANCELED'
  if(raw==='DIVERTED')return 'DIVERTED'
  if(hasConfirmedLanding(f,refNow))return 'ARRIVED'
  if(raw==='APPROACHING')return 'APPROACHING'
  if(raw==='EN_ROUTE'||hasConfirmedAirborneRadar(f,refNow))return 'EN_ROUTE'
  if(raw==='DEPARTED'||hasConfirmedDeparture(f,refNow))return 'DEPARTED'
  return raw
}
export function isDivertedFlight(f){
  return statusToStage(f?.status)==='DIVERTED'
}
export function hasDivertedFlightCompleted(f,now=Date.now()){
  if(!isDivertedFlight(f))return false
  if(f.diversionCompleted===true)return true
  if(Number.isFinite(f.diversionLandedAt)&&f.diversionLandedAt<=now)return true
  const depFloor=Number(f.dep?.time||f.depActual||f.departure)||0
  const divAt=Number(f.divertedAt||0)
  if(f.onGround===true&&Number.isFinite(f.signal)&&f.signal<=now&&(!divAt||f.signal>=divAt)&&(!depFloor||f.signal>=depFloor+15*60000)){
    return true
  }
  const anchor=Math.max(divAt,Number(f.arrival)||0,depFloor)
  if(anchor>0&&now-anchor>=4*3600000&&!hasConfirmedAirborneRadar(f,now))return true
  return false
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
    const details=Array.isArray(x.statusDetails)?x.statusDetails.filter(t=>t&&String(t.irregularOperationType).toLowerCase()!=='recovery'):[]
    const s=details.length===1?details[0]:undefined
    const state=String(s?.state??x.status??'').toLowerCase()
    const status=String(s?.irregularOperationType).toLowerCase()==='diversion'?'Изменён маршрут':
      state==='scheduled'&&String(s?.departure?.estimatedTime?.outGateTimeliness).toLowerCase()==='delayed'?'Задержан':states[state]||'Статус не получен'
    const diverted=status==='Изменён маршрут'
    if(!/^[A-Z0-9]{2}\d{1,4}[A-Z]?$/.test(number)||![from,to].every(c=>/^[A-Z]{3}$/.test(c))||(from===to&&!diverted))continue
    if(filter.number&&canonical(filter.number)!==number||filter.from&&from!==filter.from||filter.to&&to!==filter.to)continue
    const date=d.date?.local||d.scheduledTime?.local?.slice(0,10)
    if(date&&filter.date&&date!==filter.date)continue
    const departure=planned(d),arrival=planned(a)
    if(!departure||!arrival||departure>=arrival||arrival-departure>86400000||arrival>=4102444800000)continue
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
  const divertedDest=!sameDest&&statusToStage(row.status)==='DIVERTED'
  const depCompatible=old.timeUnknown===true||old.departure===row.departure||(Number.isFinite(old.departure)&&Number.isFinite(row.departure)&&Math.abs(row.departure-old.departure)<=12*3600000)
  if(!sameNum||!sameOrigin||(!sameDest&&!divertedDest)||!depCompatible)return row
  const oldObsAt=Number(old.statusUpdatedAt??old.updated)||0
  const rowObsAt=Number(row.statusUpdatedAt??row.updated)||0
  const incomingIsOlder=Boolean(oldObsAt>0&&rowObsAt>0&&rowObsAt<oldObsAt)
  const refNow=Math.max(oldObsAt,rowObsAt,Number(old.signal)||0)||Date.now()
  const unknownIncoming=!row.status||row.status==='Статус не получен'||row.status==='Статус не передан'
  const oldStage=statusToStage(old.status)
  const rowStage=statusToStage(row.status)
  const oldConfirmedRank=confirmedStageRank(old,refNow)
  const incomingIsCrit=rowStage==='CANCELED'||rowStage==='DIVERTED'
  const incomingRank=flightStageRank(row.status)
  const incomingEffectiveRank=Math.max(
    incomingRank,
    !incomingIsCrit&&row.arr?.actual?7:-1,
    !incomingIsCrit&&row.dep?.actual?4:-1,
  )
  const oldFields={...(old.fieldUpdatedAt&&typeof old.fieldUpdatedAt==='object'?old.fieldUpdatedAt:{})}
  const fieldStale=k=>{
    const incAt=Number(row.fieldUpdatedAt?.[k]??rowObsAt)||0
    const prevAt=Number(oldFields[k]||oldObsAt)||0
    return Boolean(incAt>0&&prevAt>0&&incAt<prevAt)
  }

  // Stale observation protection (A-08): an older snapshot NEVER overwrites fresher status, gate, terminal, check-in, ETA or baggage.
  if(incomingIsOlder){
    const kept={...old}
    kept.updated=Math.max(Number(old.updated)||0,rowObsAt)||refNow
    kept.statusUpdatedAt=oldObsAt
    kept.fieldUpdatedAt={...oldFields}
    if(!kept.model&&row.model)kept.model=row.model
    if(!kept.registration&&row.registration){kept.registration=row.registration;kept.fieldUpdatedAt.registration=rowObsAt}
    for(const k of ['gate','departureTerminal','terminal','checkIn','baggage']){
      if(!kept[k]&&row[k]&&!(oldStage==='DIVERTED'&&(k==='terminal'||k==='baggage'))){
        kept[k]=row[k]
        kept.fieldUpdatedAt[k]=rowObsAt
      }
    }
    if(!kept.dep&&row.dep){kept.dep=row.dep;kept.depSource=row.depSource||row.source;kept.fieldUpdatedAt.dep=rowObsAt}
    if(!kept.arr&&row.arr&&oldStage!=='DIVERTED'){kept.arr=row.arr;kept.arrSource=row.arrSource||row.source;kept.fieldUpdatedAt.arr=rowObsAt}
    return kept
  }

  // Protection for active CANCELED or DIVERTED against equal-age, unreliable or lagging non-disruption statuses:
  // Genuine reinstatement of a cancelled flight is allowed ONLY on a strictly newer reliable live observation.
  const unreliableReinstatement=/boardingpass|booking|yandex|яндекс|opensky|demo|manual/i.test(String(row.statusSource||row.source||''))||row.scheduleConfirmed===false
  const cancelRollbackBlocked=oldStage==='CANCELED'&&!unknownIncoming&&rowStage!=='CANCELED'&&(!(rowObsAt>oldObsAt)||unreliableReinstatement)
  const divertedAltArrival=divertedDest||Boolean(old.originalTo&&row.to&&row.to!==old.originalTo)
  const divertRollbackBlocked=oldStage==='DIVERTED'&&!unknownIncoming&&rowStage!=='DIVERTED'&&!(rowObsAt>oldObsAt&&(rowStage==='APPROACHING'||rowStage==='EN_ROUTE'||rowStage==='DEPARTED'||(rowStage==='ARRIVED'&&divertedAltArrival)))

  const oldDep=old.dep?.time||old.departure||0
  const newDep=row.dep?.time||row.departure||0
  const pushedLater=Boolean(oldDep&&newDep&&newDep-oldDep>=20*60000)
  const allowedPreDepReschedule=oldConfirmedRank>=1&&oldConfirmedRank<=3&&(row.status==='По расписанию'||row.status==='Ожидается'||row.status==='Задержан')&&pushedLater
  const regressionBlocked=cancelRollbackBlocked||divertRollbackBlocked||(!unknownIncoming&&(
    (oldConfirmedRank>=7&&incomingEffectiveRank<7)||
    (!incomingIsCrit&&!allowedPreDepReschedule&&oldConfirmedRank>=1&&incomingEffectiveRank>=0&&incomingEffectiveRank<oldConfirmedRank)
  ))
  if(regressionBlocked){
    // Preserve confirmed airport/time fields when rejecting a regressive or post-arrival status packet.
    const kept={...old}
    kept.updated=Math.max(Number(old.updated)||0,Number(row.updated)||0)||Date.now()
    if(oldObsAt>0)kept.statusUpdatedAt=oldObsAt
    if(!kept.model&&row.model)kept.model=row.model
    if(!kept.registration&&row.registration)kept.registration=row.registration
    if(oldStage==='CANCELED'||oldStage==='DIVERTED'){
      kept.status=old.status
    }else{
      kept.status=flightStageRank(old.status)>=oldConfirmedRank?old.status:(oldConfirmedRank>=7?'Прибыл':'В полёте')
    }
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
  const nextFields={...oldFields}
  if(old.id)next.id=old.id
  if(old.boardingTime&&!row.boardingTime)next.boardingTime=old.boardingTime
  if(old.documentSource&&!row.documentSource)next.documentSource=old.documentSource
  if(old.movementId&&!row.movementId)next.movementId=old.movementId
  if(row.timeUnknown!==true&&Number.isFinite(row.departure)&&Number.isFinite(row.arrival)&&row.arrival>row.departure&&row.arrivalUnknown!==true){
    next.timeUnknown=false
    next.arrivalUnknown=false
    next.scheduleConfirmed=true
  }
  const allowDivertClear=rowStage==='DIVERTED'&&oldConfirmedRank<7
  if(allowDivertClear){
    next.divertedAt=old.divertedAt||rowObsAt||refNow
    if(divertedDest){
      next.originalTo=old.originalTo||old.to
      next.divertedTo=row.to
      if(row.to===old.from)next.returnedToOrigin=true
    }
  }else if(oldStage==='DIVERTED'&&rowStage==='ARRIVED'&&divertedAltArrival){
    next.diversionCompleted=true
    next.diversionLandedAt=row.arr?.time||rowObsAt||refNow
    if(old.originalTo)next.originalTo=old.originalTo
    next.divertedTo=row.to
    if(row.to===old.from)next.returnedToOrigin=true
  }
  const regKey=v=>clean(v).replace(/-/g,'')
  if(row.registration&&old.registration&&regKey(row.registration)!==regKey(old.registration)){
    if(fieldStale('registration')){
      next.registration=old.registration
    }else{
      nextFields.registration=rowObsAt||refNow
      for(const k of ['hex','trackedHex','signal','lat','lon','skySource','airborne','heading','altitudeM','speedKmh','onGround','approx','operationalCallsign','callsign','aircraftModeS']){
        if(row[k]==null)delete next[k]
      }
    }
  }else if(row.registration&&!fieldStale('registration')){
    nextFields.registration=rowObsAt||refNow
  }
  for(const k of ['arr','dep']){
    if(k==='arr'&&allowDivertClear){delete next.arr;delete next.arrSource;continue}
    const planned=k==='dep'?old.departure:old.arrival
    const oldDelayed=Boolean(old[k]?.time&&planned&&old[k].time>planned)
    const keepOldDelay=oldDelayed&&!row[k]?.actual&&(unknownIncoming||!row[k]?.time||row[k].time<=planned&&unknownIncoming)
    if(!row[k]||old[k]?.actual&&!row[k]?.actual||keepOldDelay||(old[k]&&fieldStale(k))){
      next[k]=old[k]
    }else if(row[k]){
      nextFields[k]=rowObsAt||refNow
    }
    const owner=next[k]===old[k]?old:row
    if(next[k])next[k+'Source']=owner[k+'Source']||owner.source
  }
  if(allowDivertClear){
    next.terminal=''
    next.baggage=''
  }else{
    if(!row.terminal||(old.terminal&&fieldStale('terminal')))next.terminal=old.terminal||''
    else if(row.terminal)nextFields.terminal=rowObsAt||refNow
  }
  if(!row.model&&(!row.registration||row.registration===old.registration))next.model=old.model||''
  if(row.model&&old.model&&row.model!==old.model&&!row.registration)next.registration=''
  for(const k of ['gate','departureTerminal','checkIn','registration','baggage']){
    if(k==='baggage'&&allowDivertClear)continue
    if(k==='registration')continue
    if(!row[k]||(old[k]&&fieldStale(k)))next[k]=old[k]||''
    else if(row[k])nextFields[k]=rowObsAt||refNow
  }
  if(!next.registration&&old.registration&&!(row.model&&old.model&&row.model!==old.model))next.registration=old.registration
  if(unknownIncoming&&old.status)next.status=old.status
  else if(!incomingIsCrit&&!allowedPreDepReschedule&&incomingRank>=0&&incomingRank<oldConfirmedRank){
    next.status=flightStageRank(old.status)>=oldConfirmedRank?old.status:(oldConfirmedRank>=7?'Прибыл':'В полёте')
  }
  if(!unknownIncoming){
    next.statusSource=row.statusSource||row.source||old.statusSource||old.source||''
    next.statusUpdatedAt=rowObsAt||refNow
    delete next.statusConflict
  }else{
    next.statusSource=old.statusSource||old.source||''
    if(oldObsAt>0)next.statusUpdatedAt=oldObsAt
  }
  const isCrit=s=>statusToStage(s)==='CANCELED'||statusToStage(s)==='DIVERTED'
  if(next.arr?.actual&&flightStageRank(next.status)<7&&!isCrit(next.status))next.status='Прибыл'
  else if(next.dep?.actual&&flightStageRank(next.status)<4&&!isCrit(next.status))next.status='В полёте'
  next.fieldUpdatedAt=nextFields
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
