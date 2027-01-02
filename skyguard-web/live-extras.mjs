import {feedOn,trackRequest} from './feed-settings.mjs'
import { km } from './routes.mjs'
import { tr } from './i18n.mjs'
import {
  flightStage,
  hasConfirmedDeparture,
  hasConfirmedLanding,
  hasDivertedFlightCompleted,
  IATA_TO_ICAO_SHARED,
  parseFlightDesignator,
  radarCallsignsCompatible,
  rossiyaSeriesDigits,
} from './normalize.mjs'

// Direct browser helpers for SkyObs Web/Telegram:
// - adsb.lol live aircraft lookup (hex / reg / callsign, no API key, ODbL 1.0)
// - Planespotters aircraft photo lookup
// - Aircraft age formatting (Russian plurals + curated fleet table synced with Android)
// - Open-Meteo 5-day airport forecast

const CURATED_AIRCRAFT = {
  TCJJZ: { model: 'Boeing 777-3F2ER', year: 2015, firstFlight: '2015-03-23' },
  RA89015: { model: 'Sukhoi Superjet 100-95B', year: 2013, firstFlight: '2013-07-02' },
  RA73700: { model: 'Airbus A330-343X', year: 2011, firstFlight: '2011-09-28' },
  RA73241: { model: 'Boeing 737-8LJ', year: 2018, firstFlight: '2018-06-05' },
  TCLNC: { model: 'Airbus A330-303', year: 2016, firstFlight: '2016-01-22' },
  TCJOD: { model: 'Airbus A330-303', year: 2014, firstFlight: '2014-05-01' },
}

const IATA_TO_ICAO = {
  SU: 'AFL', TK: 'THY', LH: 'DLH', AF: 'AFR', KL: 'KLM', BA: 'BAW', LX: 'SWR', OS: 'AUA',
  AZ: 'ITY', IB: 'IBE', AY: 'FIN', SK: 'SAS', LO: 'LOT', EK: 'UAE', QR: 'QTR', EY: 'ETD',
  FZ: 'FDB', PC: 'PGT', DP: 'PBD', S7: 'SBI', U6: 'SVR', FV: 'SDM', UT: 'UTA', W6: 'WZZ',
  FR: 'RYR', U2: 'EZY', UA: 'UAL', DL: 'DAL', AA: 'AAL', AS: 'ASA', B6: 'JBU', VS: 'VIR',
  FJ: 'FJI', SQ: 'SIA', CX: 'CPA', NH: 'ANA', JL: 'JAL', KE: 'KAL', OZ: 'AAR', TG: 'THA',
  QF: 'QFA', NZ: 'ANZ', AC: 'ACA', AI: 'AIC', JU: 'ASL', A3: 'AEE', J2: 'AHY', KC: 'KZR',
  RK: 'RUK', W9: 'WUK', W4: 'WMT', HY: 'UZB', B2: 'BRU', '2S': 'STW',
}

export function normalizeHex(raw) {
  const s = String(raw || '').trim().toLowerCase().replace(/^0x/, '').replace(/[^0-9a-f]/g, '')
  return s.length === 6 ? s : ''
}

export function normalizeReg(raw) {
  return String(raw || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '')
}

export function normalizeCallsign(raw) {
  return String(raw || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 8)
}

export function candidateCallsigns(flightNumber, operatingCarrier, manualCallsign) {
  const out = []
  const add = cs => {
    const c = normalizeCallsign(cs)
    if (c && !out.includes(c)) out.push(c)
  }
  if (manualCallsign) add(manualCallsign)
  const parsed = parseFlightDesignator(flightNumber)
  const rossiya = rossiyaSeriesDigits(flightNumber)
  const op = String(operatingCarrier || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '')
  if (parsed) {
    const num = parsed.digits + parsed.suffix
    const prefixes = []
    if (op) prefixes.push(op)
    // A-06: Rossiya SU6xxx series prioritizes SDM over AFL when no other operating carrier is explicit.
    if (rossiya && (!op || op === 'SU' || op === 'AFL' || op === 'FV' || op === 'SDM')) {
      if (!prefixes.includes('FV')) prefixes.push('FV')
      if (!prefixes.includes('SU')) prefixes.push('SU')
    }
    if (parsed.carrier && !prefixes.includes(parsed.carrier)) prefixes.push(parsed.carrier)
    for (const p of prefixes) {
      const icao = p.length === 3 ? p : (IATA_TO_ICAO_SHARED[p] || null)
      if (icao) add(icao + num)
    }
    for (const p of prefixes) {
      if (p.length === 2) add(p + num)
    }
  } else if (rossiya) {
    add('SDM' + rossiya)
    add('AFL' + rossiya)
  }
  return out
}

export function russianYearPlural(n) {
  const abs = Math.abs(Math.floor(n)) % 100
  const last = abs % 10
  if (abs >= 11 && abs <= 14) return `${n} лет`
  if (last === 1) return `${n} год`
  if (last >= 2 && last <= 4) return `${n} года`
  return `${n} лет`
}

export function formatAircraftAge(rawYearOrDate, today = new Date()) {
  if (!rawYearOrDate) return ''
  const s = String(rawYearOrDate).trim()
  const iso = /^(\d{4})-(\d{2})-(\d{2})/.exec(s)
  if (iso) {
    const y = Number(iso[1]), m = Number(iso[2]) - 1, d = Number(iso[3])
    if (y >= 1950 && y <= today.getFullYear()) {
      let age = today.getFullYear() - y
      if (today.getMonth() < m || (today.getMonth() === m && today.getDate() < d)) age--
      age = Math.max(0, age)
      return `${russianYearPlural(age)} (первый полёт в ${y} г.)`
    }
  }
  const ym = /^(\d{4})$/.exec(s)
  if (ym) {
    const y = Number(ym[1])
    if (y >= 1950 && y <= today.getFullYear()) {
      return `${russianYearPlural(today.getFullYear() - y)} (выпущен в ${y} г.)`
    }
  }
  return ''
}

export function curatedAircraftInfo(registration) {
  const reg = normalizeReg(registration)
  if (!reg) return null
  return CURATED_AIRCRAFT[reg] || null
}

function mapAdsbItem(item, now) {
  if (!item) return null
  const hasExact = Number.isFinite(item.lat) && Number.isFinite(item.lon) && Math.abs(item.lat)<=90 && Math.abs(item.lon)<=180
  const hasApprox = !hasExact && Number.isFinite(item.rr_lat) && Number.isFinite(item.rr_lon) && Math.abs(item.rr_lat)<=90 && Math.abs(item.rr_lon)<=180
  if (!hasExact && !hasApprox) return null
  const lat = hasExact ? item.lat : item.rr_lat
  const lon = hasExact ? item.lon : item.rr_lon
  const hex = normalizeHex(item.hex)
  const seen = hasExact ? item.seen_pos : item.seen
  if (!Number.isFinite(seen) || seen<0) return null
  const fetchedAt = Math.max(0, now - Math.max(0, seen) * 1000)
  const altBaro = item.alt_baro
  const altM = Number.isFinite(altBaro) ? Math.round(altBaro * 0.3048) : null
  const speedKmh = Number.isFinite(item.gs) ? Math.round(item.gs * 1.852) : null
  const heading = Number.isFinite(item.track) ? Math.round(item.track) : null
  const verticalRateMs = Number.isFinite(item.baro_rate) ? Number((item.baro_rate * 0.00508).toFixed(1)) : null
  const reg = item.r ? String(item.r).trim().toUpperCase() : undefined
  const model = (item.desc || item.t) ? String(item.desc || item.t).trim() : undefined
  const year = item.year && /^\d{4}$/.test(String(item.year)) ? String(item.year) : undefined
  return {
    hex,
    lat,
    lon,
    approx: hasApprox,
    heading,
    altitudeM: altM,
    speedKmh,
    verticalRateMs,
    onGround: altBaro === 'ground' ? true : altM==null ? null : false,
    callsign: item.flight ? String(item.flight).trim().toUpperCase() : undefined,
    registration: reg,
    model,
    year,
    fetchedAt,
    source: hasExact ? 'adsb.lol' : 'adsb.lol · район приёмника',
  }
}

// The gateway accepts one explicit provider per attempt. Only the client knows
// whether a row belongs to this leg and whether the reserve is needed.
const skyPauses=new WeakMap()
function pauseTable(fetcher) {
  if(!skyPauses.has(fetcher)) skyPauses.set(fetcher,new Map())
  return skyPauses.get(fetcher)
}

export function skyIdentity(row) {
  return JSON.stringify([row.id,row.number,row.from,row.to,row.departure,row.manualModeS,row.manualCallsign,
    normalizeReg(row.registration),row.hex,row.aircraftModeS,row.operationalCallsign,row.callsign,row.operatingCarrier])
}

export function skyQueries(f) {
  const manual=normalizeHex(f.manualModeS), cs=normalizeCallsign(f.manualCallsign)
  if(manual) return [['hex',manual]]
  if(cs) return [['callsign',cs]]
  const trackedHex=normalizeHex(f.trackedHex)
  const hex=normalizeHex(f.hex||f.aircraftModeS||trackedHex), reg=normalizeReg(f.registration)
  const opCs=normalizeCallsign(f.operationalCallsign)
  const calls=[opCs,f.callsign,...candidateCallsigns(f.operatingNumber,f.operatingCarrier),
    ...candidateCallsigns(f.number,f.operatingCarrier||f.operatingCarrierIata)].map(normalizeCallsign).filter(c=>c.length>=2)
  const queries=[]
  const pushQ=(k,v)=>{if(v&&!queries.some(([qk,qv])=>qk===k&&qv===v))queries.push([k,v])}
  // A-06 & B-01 priority: locked trackedHex -> confirmed operationalCallsign -> known hex -> registration -> SDM/ICAO callsigns (capped).
  if(trackedHex) pushQ('hex',trackedHex)
  if(opCs) pushQ('callsign',opCs)
  if(hex) pushQ('hex',hex)
  if(reg.length>=3&&reg.length<=10) pushQ('reg',reg)
  for(const c of [...new Set(calls)].slice(0,4)) pushQ('callsign',c)
  return queries
}

export function isPhysicallyReachableJump(prevLat,prevLon,prevAt,nextLat,nextLon,nextAt){
  if(!Number.isFinite(prevLat)||!Number.isFinite(prevLon)||!Number.isFinite(prevAt))return true
  if(!Number.isFinite(nextLat)||!Number.isFinite(nextLon)||!Number.isFinite(nextAt))return false
  const elapsed=nextAt-prevAt
  if(elapsed<=0)return false
  const distKm=km([0,0,0,prevLat,prevLon],[0,0,0,nextLat,nextLon])
  // A-07: Never disable physical reachability after 12 minutes.
  // <=12m: 5km + 1440km/h margin; >12m: 25km + 1260km/h (0.00035 km/ms) hard commercial envelope.
  const limitKm=elapsed<=720000?(5+elapsed*0.0004):(25+elapsed*0.00035)
  return distKm<=limitKm
}

function compatiblePosition(f,p,kind,value,queries,departurePort,arrivalPort=null) {
  if(!p?.hex) return false
  if(kind==='hex' && p.hex!==value || kind==='reg' && normalizeReg(p.registration)!==value ||
      kind==='callsign' && normalizeCallsign(p.callsign)!==value) return false
  const prior=f.trackedHex===p.hex && !f.approx && f.signal>0
  const elapsedSincePrior=prior?(p.fetchedAt-f.signal):0
  if(prior && Number.isFinite(f.lat) && Number.isFinite(f.lon) && !p.approx) {
    if(!isPhysicallyReachableJump(f.lat,f.lon,f.signal,p.lat,p.lon,p.fetchedAt)) return false
  }
  if(f.manualModeS||f.manualCallsign) return true
  const dep=f.dep?.time??f.departure
  if(!p.approx && departurePort && Number.isFinite(dep)) {
    const elapsed=Math.max(0,p.fetchedAt-dep)
    if(km([0,0,0,p.lat,p.lon],departurePort)>150+elapsed*0.0004) return false
    if(arrivalPort && elapsedSincePrior>720000 && flightStage(f,p.fetchedAt)!=='DIVERTED'){
      const routeKm=km(departurePort,arrivalPort)
      const viaKm=km(departurePort,[0,0,0,p.lat,p.lon])+km([0,0,0,p.lat,p.lon],arrivalPort)
      if(viaKm>Math.max(routeKm*2.5+800,2500)) return false
    }
  }
  if(!p.callsign) return prior && p.fetchedAt-f.signal<=720000
  const cs=normalizeCallsign(p.callsign)
  const listed=queries.some(([k,v])=>k==='callsign'&&v===cs)
  if(!listed && !radarCallsignsCompatible(cs,f.number,{
    operatingCarrier:f.operatingCarrier||f.operatingCarrierIata,
    operationalCallsign:f.operationalCallsign,
  })) return false
  if(f.registration && p.registration && normalizeReg(f.registration)!==normalizeReg(p.registration)) return false
  return !f.trackedHex || f.trackedHex===p.hex || kind==='reg' && Boolean(p.registration)
}

function selectAdaptiveSkyPlan(flight,queries,providers,misses=0){
  if(!queries.length||!providers.length)return []
  const m=Math.max(0,Math.floor(Number(misses)||0))
  const manual=Boolean(normalizeHex(flight.manualModeS)||normalizeCallsign(flight.manualCallsign))
  if(manual) return queries.map(q=>({q,providers}))
  const hasLockedHex=Boolean(normalizeHex(flight.trackedHex))
  const hasHex=Boolean(normalizeHex(flight.hex||flight.aircraftModeS||flight.trackedHex))
  const hexQ=queries.find(([k])=>k==='hex')
  const regQ=queries.find(([k])=>k==='reg')
  const csQs=queries.filter(([k])=>k==='callsign')

  // Initial / fresh acquisition (misses === 0):
  // Primary query checks primary + reserve provider; secondary candidates check primary only (avoids N*2 burst).
  if(m===0){
    const plan=[]
    const capped=[]
    if(queries[0])capped.push(queries[0])
    for(const q of queries.slice(1)){
      if(q[0]==='callsign'&&capped.filter(([k])=>k==='callsign').length>=2)continue
      capped.push(q)
      if(capped.length>=4)break
    }
    capped.forEach((q,idx)=>{
      plan.push({q,providers:idx===0?providers:[providers[0]],fallbackIfBlocked:idx>0})
    })
    return plan
  }

  // Confirmed HEX or known HEX dropout: prioritize HEX only; probe primary callsign every 4th miss for airframe swap.
  if((hasLockedHex||hasHex)&&hexQ){
    if(m===1) return [{q:hexQ,providers}]
    const pick=[providers[m%providers.length]]
    const out=[{q:hexQ,providers:pick,fallbackIfBlocked:true}]
    if(m%4===0&&csQs[0]) out.push({q:csQs[0],providers:pick,fallbackIfBlocked:true})
    return out
  }

  // Registration known without HEX: try reg on miss 1, then alternate provider on subsequent misses.
  if(regQ){
    if(m===1) return [{q:regQ,providers}]
    const pick=[providers[m%providers.length]]
    return [{q:(m%3===0&&csQs[0])?csQs[0]:regQ,providers:pick,fallbackIfBlocked:true}]
  }

  // Unknown airframe (callsign-only): avoid scanning all callsigns x all providers on every miss.
  const pick=[providers[m%providers.length]]
  const out=[]
  if(csQs[0]) out.push({q:csQs[0],providers:pick,fallbackIfBlocked:true})
  if(m%3===0&&csQs[1]) out.push({q:csQs[1],providers:pick,fallbackIfBlocked:true})
  return out
}

export async function locateAircraft(flight, fetcher=fetch, now=Date.now(), departurePort=null, opts={}) {
  const proxy=typeof location!=='undefined' && /^https?:/.test(location.protocol)
  const providers=(proxy?['adsb.fi','adsb.lol']:['adsb.lol','adsb.fi']).filter(p=>feedOn(p==='adsb.fi'?'fi':'adsb'))
  const pauses=pauseTable(fetcher), queries=skyQueries(flight)
  const misses=Number(opts?.misses)||0
  const arrivalPort=opts?.arrivalPort||null
  const plan=selectAdaptiveSkyPlan(flight,queries,providers,misses)
  let approx, success=false, quota=false, failed=false, retryAt=0
  const blocked=new Set()
  for(const step of plan) {
    const [kind,val]=step.q
    const stepProviders=step.fallbackIfBlocked
      ?[...step.providers,...providers.filter(p=>!step.providers.includes(p))]
      :step.providers
    let attemptedSuccess=false
    for(const provider of stepProviders) {
      if(step.fallbackIfBlocked&&attemptedSuccess) break
      const pause=pauses.get(provider)
      if(pause?.until>now) {
        quota ||= pause.quota
        failed=true
        retryAt=Math.max(retryAt,pause.until)
        continue
      }
      if(blocked.has(provider)) continue
      const fi=provider==='adsb.fi'
      const path=fi&&kind==='reg'?'registration':kind
      const url=proxy?'/api/v1/adsb-live?kind='+kind+'&q='+val+'&provider='+provider:
        (fi?'https://opendata.adsb.fi/api':'https://api.adsb.lol')+'/v2/'+path+'/'+val
      try {
        if(!trackRequest(fi?'fi':'adsb'))continue
        const res=await fetcher(url,{signal:AbortSignal.timeout(10000),cache:'no-store'})
        if(!res.ok) {
          failed=true
          blocked.add(provider)
          const rate=res.status===429
          quota ||= rate
          const raw=res.headers?.get('Retry-After')
          const wait=raw && /^\d+$/.test(raw)?Number(raw)*1000:Date.parse(raw)-now
          const until=now+Math.max(rate?60000:30000,Number.isFinite(wait)?wait:0)
          retryAt=Math.max(retryAt,until)
          pauses.set(provider,{until,quota:rate})
          continue
        }
        const data=await res.json()
        const rows=data?.ac??data?.aircraft
        if(!Array.isArray(rows)) throw Error('adsb')
        success=true
        attemptedSuccess=true
        const stamp=Number(data.now)
        const snapshot=stamp>0?(stamp<1e12?stamp*1000:stamp):now
        if(snapshot>now+15000) continue
        const candidates=rows.map(raw=>mapAdsbItem(raw,Math.min(now,snapshot)))
          .filter(p=>p && now-p.fetchedAt<=120000 && compatiblePosition(flight,p,kind,val,queries,departurePort,arrivalPort))
        if(new Set(candidates.map(p=>p.hex)).size!==1) continue
        const p=candidates.sort((a,b)=>Number(a.approx)-Number(b.approx)||b.fetchedAt-a.fetchedAt)[0]
        p.source=(data.source||provider)+(p.approx?' · район приёмника':'')
        if(!p.approx) return {position:p,foundBy:kind}
        if(!approx || p.fetchedAt>approx.position.fetchedAt) approx={position:p,foundBy:kind}
      } catch {
        failed=true
        blocked.add(provider)
      }
    }
  }
  if(approx) return approx
  return {position:null,error:success?'empty':quota?'quota':failed?'network':'empty',retryAt,partial:success&&failed}
}

export function profileSamples(f,p){
  if(!p.hex||p.approx||!Number.isFinite(p.fetchedAt)||!Number.isFinite(p.lat)||!Number.isFinite(p.lon))return []
  const old=Array.isArray(f.skyPath)?f.skyPath.filter(s=>s?.hex===p.hex&&s.at<p.fetchedAt&&Number.isFinite(s.lat)&&Number.isFinite(s.lon)):[]
  const prev=old.at(-1),dt=p.fetchedAt-prev?.at
  const distance=prev?km([,,,prev.lat,prev.lon],[,,,p.lat,p.lon]):0
  return [...old.slice(-255),{hex:p.hex,at:p.fetchedAt,lat:p.lat,lon:p.lon,
    altitudeM:p.altitudeM,speedKmh:p.speedKmh,gap:!prev||dt>720000||distance>5+dt*0.0004}]
}
export function applySkyPosition(f,p) {
  if(!p) return f
  if(p.approx && f.signal && !f.approx || f.signal>=p.fetchedAt && !f.approx) return f
  if(!p.approx && !f.approx && f.trackedHex && p.hex && f.trackedHex===p.hex && f.signal>0 && Number.isFinite(f.lat) && Number.isFinite(f.lon)) {
    if(!isPhysicallyReachableJump(f.lat,f.lon,f.signal,p.lat,p.lon,p.fetchedAt)) return f
  }
  const next={...f,lat:p.lat,lon:p.lon,approx:p.approx,signal:p.fetchedAt,skySource:p.source,
    heading:p.heading,altitudeM:p.altitudeM,speedKmh:p.speedKmh,onGround:p.onGround}
  if(p.approx) return next
  return {...next,skyPath:profileSamples(f,p),hex:p.hex,trackedHex:p.hex,registration:p.registration||f.registration,
    airborne:p.onGround===true?false:(p.onGround===false&&(Number(p.altitudeM||0)>=150||Number(p.speedKmh||0)>=180))?true:f.airborne}
}

export async function fetchAircraftPhoto({ registration, hex }, fetcher = fetch) {
  const reg = normalizeReg(registration)
  const modeS = normalizeHex(hex)
  const urls = []
  if (reg) urls.push(`https://api.planespotters.net/pub/photos/reg/${encodeURIComponent(reg)}`)
  if (modeS) urls.push(`https://api.planespotters.net/pub/photos/hex/${encodeURIComponent(modeS)}`)
  for (const url of urls) {
    try {
      const res = await fetcher(url, { signal: AbortSignal.timeout(9000) })
      if (!res.ok) continue
      const data = await res.json().catch(() => null)
      const p = data?.photos?.[0]
      const src = p?.thumbnail_large?.src || p?.thumbnail?.src
      if (src && /^https:\/\/(?:cdn|t)\.planespotters\.net\//.test(src) && p?.link?.startsWith('https://www.planespotters.net/')) {
        return {
          photo: src,
          photoPage: p.link,
          credit: p.photographer ? String(p.photographer).trim() : 'Planespotters.net',
          license: 'Planespotters.net',
        }
      }
    } catch {}
  }
  if (modeS) {
    try {
      const thumbUrl = typeof location !== 'undefined' && /^https?:/.test(location.protocol)
        ? `/api/v1/ac-thumb?hex=${encodeURIComponent(modeS)}`
        : `https://airport-data.com/api/ac_thumb.json?m=${encodeURIComponent(modeS)}&n=1`
      const res = await fetcher(thumbUrl, { signal: AbortSignal.timeout(8000) })
      if (res.ok) {
        const data = await res.json().catch(() => null)
        const item = data?.data?.[0]
        if (item?.image?.startsWith('https://airport-data.com/images/aircraft/thumbnails/') &&
            item?.link?.startsWith('https://airport-data.com/aircraft/photo/')) {
          return {
            photo: item.image,
            photoPage: item.link,
            credit: item.photographer ? String(item.photographer).trim() : 'Airport-Data',
            license: 'Airport-Data',
          }
        }
      }
    } catch {}
  }
  return null
}

export async function fetchMetar(icao, fetcher = fetch) {
  const code = String(icao || '').trim().toUpperCase()
  if (!/^[A-Z0-9]{4}$/.test(code)) return null
  try {
    if(!trackRequest('metar'))return null
    const r = await fetcher(`/api/v1/metar?icao=${code}`, { signal: AbortSignal.timeout(8000), cache: 'no-store' })
    if (r.ok) {
      const data = await r.json().catch(() => null)
      if (data?.metar?.rawOb) return data.metar
    }
  } catch {}
  return null
}

export function landingSkyIntervalMs(arrivalMs, now = Date.now()) {
  if (!Number.isFinite(arrivalMs)) return 180000
  const rem = arrivalMs - now
  if (rem < -45 * 60000) return 600000
  if (rem <= 15 * 60000) return 45000
  if (rem <= 60 * 60000) return 90000
  return 180000
}

const MIN = 60000
/**
 * Pause between automatic status requests for one flight, or null when it needs none.
 * Every request spends the owner's key, so an open page asks rarely until the flight is close.
 * `returned`: the person has just opened the page or come back to it, so fresher data is worth a request.
 */
export function flightDataGaps(row, now = Date.now()) {
  if (!row || row.demo) {
    return { needsStatus: false, needsGate: false, needsAircraft: false, needsLive: false, needsBaggage: false, needsScheduleOrStatus: false, any: false }
  }
  const stage = flightStage(row, now)
  if (stage === 'CANCELED') {
    return { needsStatus: false, needsGate: false, needsAircraft: false, needsLive: false, needsBaggage: false, needsScheduleOrStatus: false, any: false }
  }
  if (stage === 'DIVERTED') {
    if (hasDivertedFlightCompleted(row, now)) {
      return { needsStatus: false, needsGate: false, needsAircraft: false, needsLive: false, needsBaggage: false, needsScheduleOrStatus: false, any: false }
    }
    const statusFresh = Number.isFinite(row.updated) && now >= row.updated && now - row.updated <= 5 * MIN
    const liveFresh = !row.approx && Number.isFinite(row.signal) && now >= row.signal && now - row.signal <= 2 * MIN
    const needsStatus = !statusFresh
    const needsLive = !liveFresh
    return { needsStatus, needsGate: false, needsAircraft: false, needsLive, needsBaggage: false, needsScheduleOrStatus: needsStatus, any: needsStatus || needsLive }
  }
  const landed = stage === 'ARRIVED' || hasConfirmedLanding(row, now)
  if (landed) {
    const arrAnchor = row.arr?.actual && Number.isFinite(row.arr.time) ? row.arr.time
      : (Number.isFinite(row.arrActual) ? row.arrActual
      : (Number.isFinite(row.statusUpdatedAt) ? row.statusUpdatedAt
      : (Number.isFinite(row.updated) ? row.updated : (row.arr?.time ?? row.arrival))))
    const needsBaggage = !row.baggage && Number.isFinite(arrAnchor) && now >= arrAnchor && now - arrAnchor <= 35 * MIN
    return { needsStatus: false, needsGate: false, needsAircraft: false, needsLive: false, needsBaggage, needsScheduleOrStatus: needsBaggage, any: needsBaggage }
  }
  const dep = row.dep?.time ?? row.departure
  const hasDep = Number.isFinite(dep)
  const distant = hasDep && dep - now > 48 * 60 * MIN
  const statusFreshMs = distant ? 360 * MIN : 5 * MIN
  const recognized = stage !== 'UNKNOWN' && Boolean(row.status && !/^статус не|unknown|неизвест/i.test(String(row.status)))
  const statusFresh = recognized && Number.isFinite(row.updated) && now >= row.updated && now - row.updated <= statusFreshMs
  const departed = hasConfirmedDeparture(row, now)
  const inGateWindow = !departed && (!hasDep || dep - now <= 240 * MIN)
  const inAircraftWindow = departed || !hasDep || dep - now <= 1440 * MIN
  const inLiveWindow = departed || !hasDep || dep - now <= 120 * MIN
  const needsGate = inGateWindow && !row.gate
  const hasHex = Boolean(normalizeHex(row.hex || row.aircraftModeS || row.trackedHex))
  const needsAircraft = inAircraftWindow && !row.registration && !hasHex
  const liveFresh = !row.approx && Number.isFinite(row.signal) && now >= row.signal && now - row.signal <= 2 * MIN
  const needsStatus = !statusFresh
  const needsLive = inLiveWindow && !liveFresh
  const needsScheduleOrStatus = needsStatus || needsGate || needsAircraft
  return { needsStatus, needsGate, needsAircraft, needsLive, needsBaggage: false, needsScheduleOrStatus, any: needsScheduleOrStatus || needsLive }
}

export const APP_RETURN_MIN_AWAY_MS = 10 * MIN
export const APP_RETURN_COOLDOWN_MS = 30 * MIN

export function shouldTreatAsAppReturn(awayMs, now = Date.now(), lastReturnAt = 0) {
  if (!Number.isFinite(awayMs) || awayMs < APP_RETURN_MIN_AWAY_MS) return false
  if (Number.isFinite(lastReturnAt) && lastReturnAt > 0 && now >= lastReturnAt && now - lastReturnAt < APP_RETURN_COOLDOWN_MS) {
    return false
  }
  return true
}

export function canExecutePollRequest({
  hidden = false,
  online = true,
  flight = null,
  providerActive = true,
  providerEnabled = true,
  hasKey = true,
  blocked = false,
  budgetOk = true,
} = {}) {
  if (hidden) return { ok: false, reason: 'hidden' }
  if (online === false) return { ok: false, reason: 'offline' }
  if (!flight || flight.demo) return { ok: false, reason: 'missing_flight' }
  if (!providerActive || !providerEnabled) return { ok: false, reason: 'disabled' }
  if (!hasKey) return { ok: false, reason: 'no_key' }
  if (blocked) return { ok: false, reason: 'blocked' }
  if (!budgetOk) return { ok: false, reason: 'budget' }
  return { ok: true, reason: null }
}

export function statusPauseMs(row, now = Date.now(), returned = false, opts = null) {
  if (!row || row.demo) return null
  const stage = flightStage(row, now)
  if (stage === 'CANCELED' || stage === 'ARRIVED' || hasConfirmedLanding(row, now)) return null
  if (stage === 'DIVERTED') {
    if (hasDivertedFlightCompleted(row, now)) return null
    const allowReturn = returned && (!opts || opts.awayMs == null || shouldTreatAsAppReturn(opts.awayMs, now, opts.lastReturnedAt || 0))
    return allowReturn ? 15 * MIN : 30 * MIN
  }
  const dep = row.dep?.time ?? row.departure
  const arr = row.arr?.time ?? row.arrival
  if (!dep || !arr || dep - now > 1440 * MIN) return null
  const departed = hasConfirmedDeparture(row, now)
  if (now - arr > (departed ? 180 : 30) * MIN) return null
  // B-06: Brief app/tab switches (<10m away) or repeated returns inside cooldown never shrink paid polling intervals.
  const effectiveReturn = Boolean(returned) && (
    !opts || (
      (opts.awayMs == null || opts.awayMs >= APP_RETURN_MIN_AWAY_MS) &&
      (!opts.lastReturnedAt || now - opts.lastReturnedAt >= APP_RETURN_COOLDOWN_MS)
    )
  )
  if (effectiveReturn) {
    if (departed && arr - now > 60 * MIN) return 45 * MIN
    return dep - now <= 120 * MIN ? 10 * MIN : 30 * MIN
  }
  if (row.dep?.actual || departed) return arr - now > 30 * MIN ? 90 * MIN : 15 * MIN
  if (dep - now > 180 * MIN) return 240 * MIN
  return dep - now > 60 * MIN ? 30 * MIN : 15 * MIN
}

export function skyInterval(row,state={},now=Date.now()) {
  if(!row||row.demo) return null
  const stage=flightStage(row,now)
  if(stage==='CANCELED'||stage==='ARRIVED'||hasConfirmedLanding(row,now)) return null
  const dep=row.dep?.time??row.departure, arr=row.arr?.time??row.arrival
  if(stage==='DIVERTED') {
    if(hasDivertedFlightCompleted(row,now)) return null
    // Limited free ADS-B observation while diverted aircraft may still be airborne.
    return Math.max(180000, landingSkyIntervalMs(arr,now))
  }
  const departed=hasConfirmedDeparture(row,now)
  if(!departed && !(now>=dep-15*MIN)) return null
  if(!departed && Number.isFinite(arr) && now>arr+35*MIN) return null
  if(now>(Number.isFinite(arr)?arr+360*MIN:dep+1800*MIN)) return null
  const normal=landingSkyIntervalMs(arr,now)
  if(normal===600000) return normal
  const misses=Math.max(0,Math.floor(Number(state.misses)||0))
  const approaching=Number.isFinite(arr)&&arr-now<=60*MIN&&arr-now>=-15*MIN
  if(!row.approx && row.signal>0 && now-row.signal>=0 && now-row.signal<=120000 && !misses) return normal
  const start=state.started??dep
  // Fast post-takeoff acquisition window (first 5 min): keep rapid detection for initial attempts, then ease off if dark.
  if(now>=start && now-start<5*MIN && !row.trackedHex){
    if(misses<=2) return 30000
    if(misses===3) return 60000
    return 180000
  }
  if(row.trackedHex||row.signal){
    // Restore higher cadence during approach/pre-landing window even after long cruise dropout.
    if(approaching) return misses<=3?Math.min(normal,[normal,30000,60000,120000][misses]??normal):Math.min(180000,Math.max(normal,90000))
    if(misses<=4) return Math.min(normal,[normal,30000,60000,120000,180000][misses]??normal)
    if(misses===5) return 300000
    if(misses===6) return 600000
    return 900000
  }
  // Never acquired after takeoff window: back off progressively in dark zones, restore on approach.
  if(approaching) return misses<=2?normal:Math.min(180000,normal*2)
  if(misses<=1) return normal
  if(misses<=3) return 300000
  if(misses<=5) return 600000
  return 900000
}

export function isUniversalVariFlightKey(rawKey) {
  return /(?:^|,)\s*(?:Bearer\s+)?(?:vf_usr_|sk-user-)/i.test(String(rawKey || ''))
}

/**
 * Automatic airport board provider priority without manual switching:
 * - Outside Russia: prefer VariFlight Universal MCP live board (gates, delays, cancellations), then OAG, then Yandex.
 * - Inside Russia: prefer Yandex Schedules, then VariFlight Universal MCP, then OAG.
 */
export function chooseBoardProvider(_code, { isRu = false, hasVariFlightUniversal = false, hasYandex = false, hasOag = false, isToday = true } = {}) {
  const vfLive = hasVariFlightUniversal && isToday
  const order = [['yandex', hasYandex], ['variflight_mcp', vfLive], ['oag', hasOag]]
  const hit = order.find(([, ok]) => ok)
  return hit ? hit[0] : null
}

/**
 * Localized observation state for Web flight cards (parity with Android SkyTracking.kt & Section 5).
 */
export function trackingStatusBadge(row, state = null, arrPort = null, now = Date.now(), lang = 'ru') {
  if (!row || row.demo || /отмен|cancel/i.test(row.status || '')) return null
  const landed = Boolean(row.arrActual || row.arr?.actual || /прибыл|приземлился|у гейта|arrived|landed/i.test(row.status || ''))
  if (landed) {
    const text = tr('Посадка подтверждена', 'Arrival confirmed', lang)
    return { glyph: '✅', text, full: '✅ ' + text }
  }
  if (state?.error === 'quota') {
    const text = tr('Лимит запросов исчерпан. Повторим позже.', 'Request limit reached. We’ll retry later.', lang)
    return { glyph: '⚠️', text, full: '⚠️ ' + text }
  }
  const hasPoint = Boolean(row.signal && Number.isFinite(row.lat) && Number.isFinite(row.lon))
  if (hasPoint && row.approx) {
    const text = tr('Район приёмника (без GPS)', 'Receiver area (no GPS)', lang)
    return { glyph: '📡', text, full: '📡 ' + text }
  }
  const ageMs = hasPoint ? now - row.signal : Infinity
  if (hasPoint && ageMs >= 0 && ageMs <= 120000) {
    if (arrPort && detectLandingTrigger(row, arrPort, now)) {
      const text = tr('Уточняем посадку', 'Checking for touchdown', lang)
      return { glyph: '🛬', text, full: '🛬 ' + text }
    }
    if (state?.recovered) {
      const text = tr('Сигнал восстановлен', 'Signal restored', lang)
      return { glyph: '🟢', text, full: '🟢 ' + text }
    }
    const text = tr('Самолёт найден', 'Aircraft located', lang)
    return { glyph: '✈️', text, full: '✈️ ' + text }
  }
  if (hasPoint && (ageMs > 120000 || (state?.misses || 0) > 0)) {
    const text = tr('Последняя позиция', 'Last known position', lang)
    return { glyph: '🟠', text, full: '🟠 ' + text }
  }
  const dep = row.dep?.time ?? row.departure
  const arr = row.arr?.time ?? row.arrival
  if (Number.isFinite(arr) && now > arr + 35 * MIN) return null
  const departed = Boolean(row.depActual || row.dep?.actual || row.airborne || /в полёте|вылетел|на подлёте|in flight|departed|approaching/i.test(row.status || ''))
  if (departed || (Number.isFinite(dep) && now >= dep - 15 * MIN && now <= dep + 6 * 3600000)) {
    const text = tr('Ищем самолёт', 'Looking for the aircraft', lang)
    return { glyph: '🔍', text, full: '🔍 ' + text }
  }
  return null
}

export function detectTakeoffTrigger(flight, departurePort, now = Date.now()) {
  if (!flight || flight.depActual || flight.arrActual || flight.approx || /район приёмника/i.test(flight.source || '') || !departurePort) return false
  const depMs = flight.dep?.time ?? flight.departure
  if (!Number.isFinite(depMs) || now < depMs - 30 * MIN || now > depMs + 180 * MIN) return false
  if (!Number.isFinite(flight.signal) || now<flight.signal || now-flight.signal>120000) return false
  if (!Number.isFinite(flight.lat) || !Number.isFinite(flight.lon)) return false
  if (!Number.isFinite(departurePort[3]) || !Number.isFinite(departurePort[4])) return false
  if (flight.onGround === true) return false
  const distKm = km([null, null, null, flight.lat, flight.lon], departurePort)
  if (distKm < 4 || distKm > 140) return false
  return Number.isFinite(flight.altitudeM) && flight.altitudeM >= 150 && Number.isFinite(flight.speedKmh) && flight.speedKmh >= 180
}

export function detectLandingTrigger(flight, arrivalPort, now = Date.now()) {
  if (!flight || flight.arrActual || flight.approx || /район приёмника/i.test(flight.source || '') || !arrivalPort) return false
  if (!Number.isFinite(flight.signal) || now<flight.signal || now-flight.signal>120000) return false
  if (!Number.isFinite(flight.lat) || !Number.isFinite(flight.lon)) return false
  if (!Number.isFinite(arrivalPort[3]) || !Number.isFinite(arrivalPort[4])) return false
  const distKm = km([null, null, null, flight.lat, flight.lon], arrivalPort)
  if (flight.onGround === true && distKm <= 25) return true
  if (Number.isFinite(flight.altitudeM) && flight.altitudeM <= 300 && Number.isFinite(flight.speedKmh) && flight.speedKmh <= 120 && distKm <= 25) return true
  if (Number.isFinite(flight.signal) && now - flight.signal > 45000 && Number.isFinite(flight.altitudeM) && flight.altitudeM <= 1000 && distKm <= 15) return true
  return false
}

export function windCompassRu(deg) {
  if (!Number.isFinite(deg)) return ''
  const dirs = ['С', 'СВ', 'В', 'ЮВ', 'Ю', 'ЮЗ', 'З', 'СЗ']
  const idx = Math.round(((deg % 360) + 360) % 360 / 45) % 8
  return dirs[idx]
}

export function hpaToMmHg(hpa) {
  if (!Number.isFinite(hpa)) return null
  return Math.round(hpa * 0.75006)
}

export function aqiLabelRu(aqi) {
  if (!Number.isFinite(aqi)) return ''
  if (aqi <= 20) return 'Хороший'
  if (aqi <= 40) return 'Удовлетв.'
  if (aqi <= 60) return 'Средний'
  if (aqi <= 80) return 'Плохой'
  return 'Очень плохой'
}

export function daylightSummary(sunriseIso, sunsetIso) {
  const timeOf = iso => {
    const s = String(iso || '')
    const i = s.indexOf('T')
    return i >= 0 && s.length >= i + 6 ? s.slice(i + 1, i + 6) : ''
  }
  const sr = timeOf(sunriseIso), ss = timeOf(sunsetIso)
  if (!sr || !ss) return null
  const toMin = t => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5))
  const diff = toMin(ss) - toMin(sr)
  if (!Number.isFinite(diff) || diff <= 0) return { sunrise: sr, sunset: ss, length: '' }
  return { sunrise: sr, sunset: ss, length: `${Math.floor(diff / 60)} ч ${diff % 60} мин` }
}

export async function fetchAirportForecast(lat, lon, fetcher = fetch) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null
  const params = new URLSearchParams({
    latitude: String(lat),
    longitude: String(lon),
    current: 'temperature_2m,apparent_temperature,relative_humidity_2m,surface_pressure,cloud_cover,wind_speed_10m,wind_gusts_10m,wind_direction_10m,weather_code,precipitation',
    daily: 'temperature_2m_max,temperature_2m_min,precipitation_probability_max,rain_sum,snowfall_sum,wind_gusts_10m_max,uv_index_max,sunrise,sunset,weather_code',
    wind_speed_unit: 'ms',
    timezone: 'auto',
    forecast_days: '5',
  })
  try {
    if(!trackRequest('meteo'))return null
    const res = await fetcher('https://api.open-meteo.com/v1/forecast?' + params, { signal: AbortSignal.timeout(9000) })
    if (!res.ok) return null
    const data = await res.json()
    const d = data?.daily
    if (!Array.isArray(d?.time)) return null
    const days = d.time.map((date, i) => ({
      date,
      max: Number.isFinite(d.temperature_2m_max?.[i]) ? Math.round(d.temperature_2m_max[i]) : null,
      min: Number.isFinite(d.temperature_2m_min?.[i]) ? Math.round(d.temperature_2m_min[i]) : null,
      precip: Number.isFinite(d.precipitation_probability_max?.[i]) ? Math.round(d.precipitation_probability_max[i]) : null,
      rainMm: Number.isFinite(d.rain_sum?.[i]) ? Math.round(d.rain_sum[i] * 10) / 10 : null,
      snowCm: Number.isFinite(d.snowfall_sum?.[i]) ? Math.round(d.snowfall_sum[i] * 10) / 10 : null,
      gustMs: Number.isFinite(d.wind_gusts_10m_max?.[i]) ? Math.round(d.wind_gusts_10m_max[i]) : null,
      uvMax: Number.isFinite(d.uv_index_max?.[i]) ? Math.round(d.uv_index_max[i] * 10) / 10 : null,
      sunrise: d.sunrise?.[i] || null,
      sunset: d.sunset?.[i] || null,
      code: d.weather_code?.[i],
    }))
    const c = data?.current
    if (c) {
      days.current = {
        temp: Number.isFinite(c.temperature_2m) ? Math.round(c.temperature_2m) : null,
        feelsLike: Number.isFinite(c.apparent_temperature) ? Math.round(c.apparent_temperature) : null,
        humidity: Number.isFinite(c.relative_humidity_2m) ? Math.round(c.relative_humidity_2m) : null,
        pressureMmHg: hpaToMmHg(c.surface_pressure),
        cloudCover: Number.isFinite(c.cloud_cover) ? Math.round(c.cloud_cover) : null,
        windMs: Number.isFinite(c.wind_speed_10m) ? Math.round(c.wind_speed_10m) : null,
        gustMs: Number.isFinite(c.wind_gusts_10m) ? Math.round(c.wind_gusts_10m) : null,
        windDir: windCompassRu(c.wind_direction_10m),
        precipMm: Number.isFinite(c.precipitation) ? Math.round(c.precipitation * 10) / 10 : null,
        code: c.weather_code ?? null,
      }
    }
    days.daylight = daylightSummary(days[0]?.sunrise, days[0]?.sunset)
    return days
  } catch {
    return null
  }
}

export async function fetchAirportAirQuality(lat, lon, fetcher = fetch) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null
  const params = new URLSearchParams({
    latitude: String(lat),
    longitude: String(lon),
    current: 'european_aqi,pm2_5,pm10,birch_pollen,grass_pollen,ragweed_pollen',
    timezone: 'auto',
  })
  try {
    if(!trackRequest('air'))return null
    const res = await fetcher('https://air-quality-api.open-meteo.com/v1/air-quality?' + params, { signal: AbortSignal.timeout(7000) })
    if (!res.ok) return null
    const c = (await res.json())?.current
    if (!c) return null
    const aqi = Number.isFinite(c.european_aqi) ? Math.round(c.european_aqi) : null
    const pm25 = Number.isFinite(c.pm2_5) ? Math.round(c.pm2_5 * 10) / 10 : null
    const pm10 = Number.isFinite(c.pm10) ? Math.round(c.pm10 * 10) / 10 : null
    const pollenPeak = Math.max(
      Number.isFinite(c.birch_pollen) ? c.birch_pollen : 0,
      Number.isFinite(c.grass_pollen) ? c.grass_pollen : 0,
      Number.isFinite(c.ragweed_pollen) ? c.ragweed_pollen : 0,
    )
    if (aqi == null && pm25 == null && pm10 == null) return null
    return { aqi, label: aqiLabelRu(aqi), pm25, pm10, pollenPeak: pollenPeak >= 10 ? Math.round(pollenPeak) : null }
  } catch {
    return null
  }
}

let ovation
export function northernNight(at,lat,lon){
  if(!Number.isFinite(lat)||!Number.isFinite(lon)||lat<55||lat>90||Math.abs(lon)>180)return false
  const r=Math.PI/180,day=Math.floor((at-Date.UTC(new Date(at).getUTCFullYear(),0,1))/86400000)+1
  const d=23.44*r*Math.sin(2*Math.PI*(day-81)/365.25)
  const angle=2*Math.PI*(at%86400000/86400000-.5)+lon*r
  return Math.sin(lat*r)*Math.sin(d)+Math.cos(lat*r)*Math.cos(d)*Math.cos(angle)<Math.sin(-12*r)
}
export async function fetchAuroraChance(lat, lon, fetcher = fetch) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon) || Math.abs(lat) < 55) return null
  try {
    if(!feedOn('aurora'))return null
    if(!ovation||ovation.until<=Date.now()||ovation.fetcher!==fetcher){
      if(!trackRequest('aurora'))return null
      const entry={fetcher,until:Date.now()+1800000,task:null}
      entry.task=fetcher('https://services.swpc.noaa.gov/json/ovation_aurora_latest.json',
        {signal:AbortSignal.timeout(7000)}).then(r=>r.ok?r.json():null).catch(()=>null).then(data=>{
          if(!data)entry.until=Date.now()+120000
          return data
        })
      ovation=entry
    }
    const report=await ovation.task
    if(!(Math.abs(Date.parse(report?.['Forecast Time'])-Date.now())<=3600000))return null
    const coords=report?.coordinates
    if (!Array.isArray(coords)) return null
    const targetLon = ((Math.round(lon) % 360) + 360) % 360
    const targetLat = Math.round(lat)
    let best = 0
    for (const entry of coords) {
      if (!Array.isArray(entry) || entry.length < 3) continue
      const [cLon, cLat, prob] = entry
      if (Math.abs(cLat - targetLat) <= 1 && Math.abs(((cLon - targetLon + 540) % 360) - 180) <= 2) {
        if (prob > best) best = prob
      }
    }
    return best >= 15 ? Math.round(best) : null
  } catch {
    return null
  }
}

export function windowEvent(start,end,a,b){
  const r=Math.PI/180,{sin,cos,tan,asin,acos,atan2,abs}=Math
  if(!(end-start>=60000&&end-start<=86400000)||![a?.[3],a?.[4],b?.[3],b?.[4]].every(Number.isFinite))return null
  const x=a[3]*r,y=b[3]*r,dl=(b[4]-a[4])*r
  const arc=acos(sin(x)*sin(y)+cos(x)*cos(y)*cos(dl))
  if(!Number.isFinite(arc)||sin(arc)<0.00001)return null
  let previous
  for(let i=0;i<=120;i++){
    const f=i/120,t=start+Math.floor((end-start)*f),p=sin((1-f)*arc)/sin(arc),q=sin(f*arc)/sin(arc)
    const lat=asin(Math.min(1,Math.max(-1,p*sin(x)+q*sin(y))))
    const lon=a[4]*r+atan2(q*cos(y)*sin(dl),p*cos(x)+q*cos(y)*cos(dl))
    const days=t/86400000-10957.5,g=(357.529+0.98560028*days)*r
    const e=(280.459+0.98564736*days+1.915*sin(g)+0.020*sin(2*g))*r,tilt=(23.439-0.00000036*days)*r
    const dec=asin(sin(tilt)*sin(e))
    const h=(280.46061837+360.98564736629*days)*r+lon-atan2(cos(tilt)*sin(e),cos(e))
    const up=sin(lat)*sin(dec)+cos(lat)*cos(dec)*cos(h)>sin(-0.833*r)
    if(i&&up!==previous){
      const bearing=atan2(sin(b[4]*r-lon)*cos(y),cos(lat)*sin(y)-sin(lat)*cos(y)*cos(b[4]*r-lon))
      const side=sin(atan2(-sin(h),tan(dec)*cos(lat)-sin(lat)*cos(h))-bearing)
      return {at:t,rising:up,right:i<120&&abs(side)>0.2?side>0:null}
    }
    previous=up
  }
  return null
}

export function underYear(raw,now=Date.now()){
  if(!/^\d{4}-\d\d-\d\d$/.test(raw))return false
  const date=new Date(raw)
  if(!(date<=now)||date.toISOString().slice(0,10)!==raw)return false
  date.setUTCFullYear(date.getUTCFullYear()+1)
  if(date.getUTCDate()===1&&raw.endsWith('-02-29'))date.setUTCDate(0)
  return now<date.getTime()
}
