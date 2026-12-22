import { km } from './routes.mjs'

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
  HY: 'UZB', B2: 'BRU',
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
  const raw = String(flightNumber || '').trim().toUpperCase().replace(/\s+/g, '')
  const m = /^([A-Z0-9]{2,3}?)(\d+[A-Z]?)$/.exec(raw)
  if (m) {
    const [, prefix, numRaw] = m
    const num = numRaw.replace(/^0+(?=\d)/, '')
    const op = String(operatingCarrier || '').trim().toUpperCase()
    const prefixes = [op, prefix].filter(Boolean)
    for (const p of prefixes) {
      const icao = p.length === 3 ? p : IATA_TO_ICAO[p]
      if (icao) {
        add(icao + num)
        if (numRaw !== num) add(icao + numRaw)
      }
      add(p + num)
    }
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
  if (!item || !Number.isFinite(item.lat) || !Number.isFinite(item.lon)) return null
  const hex = normalizeHex(item.hex)
  const seen = Number.isFinite(item.seen_pos) ? item.seen_pos : Number.isFinite(item.seen) ? item.seen : 0
  const fetchedAt = Math.max(0, now - Math.max(0, seen) * 1000)
  const altBaro = item.alt_baro
  const altM = Number.isFinite(altBaro) ? Math.round(altBaro * 0.3048) : null
  const speedKmh = Number.isFinite(item.gs) ? Math.round(item.gs * 1.852) : null
  const heading = Number.isFinite(item.track) ? Math.round(item.track) : null
  const reg = item.r ? String(item.r).trim().toUpperCase() : undefined
  const model = (item.desc || item.t) ? String(item.desc || item.t).trim() : undefined
  const year = item.year && /^\d{4}$/.test(String(item.year)) ? String(item.year) : undefined
  return {
    hex,
    lat: item.lat,
    lon: item.lon,
    heading,
    altitudeM: altM,
    speedKmh,
    onGround: altBaro === 'ground',
    callsign: item.flight ? String(item.flight).trim().toUpperCase() : undefined,
    registration: reg,
    model,
    year,
    fetchedAt,
    source: 'adsb.lol',
  }
}

async function fetchAdsbJson(url, fetcher = fetch) {
  const res = await fetcher(url, { signal: AbortSignal.timeout(10000), cache: 'no-store' })
  if (!res.ok) return { error: res.status === 429 ? 'rate' : 'http', ac: [] }
  const data = await res.json().catch(() => null)
  return { ac: Array.isArray(data?.ac) ? data.ac : [] }
}

/**
 * Поиск позиции борта через публичный adsb.lol (без ключа, ODbL 1.0).
 * Если пользователь ввёл manualModeS или manualCallsign — принимается одно совпадение без двойной проверки.
 */
export async function locateAircraft(flight, fetcher = fetch, now = Date.now()) {
  const manualHex = normalizeHex(flight.manualModeS)
  const manualCs = normalizeCallsign(flight.manualCallsign)
  const knownHex = normalizeHex(flight.hex || flight.aircraftModeS)
  const reg = normalizeReg(flight.registration)
  const hasManual = Boolean(manualHex || manualCs)
  let networkError = false

  const queries = []
  if (manualHex) queries.push({ kind: 'hex', url: `https://api.adsb.lol/v2/hex/${manualHex}`, manual: true })
  if (manualCs) queries.push({ kind: 'callsign', url: `https://api.adsb.lol/v2/callsign/${manualCs}`, manual: true })
  if (!manualHex && knownHex) queries.push({ kind: 'hex', url: `https://api.adsb.lol/v2/hex/${knownHex}`, manual: false })
  if (reg && !manualHex) queries.push({ kind: 'reg', url: `https://api.adsb.lol/v2/reg/${reg}`, manual: false })
  const autoCs = candidateCallsigns(flight.number, flight.operatingCarrier, null)
  for (const cs of autoCs.slice(0, 2)) {
    if (cs !== manualCs) queries.push({ kind: 'callsign', url: `https://api.adsb.lol/v2/callsign/${cs}`, manual: false })
  }

  const csSet = new Set([...autoCs, manualCs].filter(Boolean))
  for (const q of queries) {
    try {
      const { ac, error } = await fetchAdsbJson(q.url, fetcher)
      if (error) { networkError = true; continue }
      for (const item of ac) {
        const mapped = mapAdsbItem(item, now)
        if (!mapped) continue
        if (hasManual || q.manual) return { position: mapped, foundBy: q.kind }
        if (q.kind === 'callsign' && mapped.callsign && csSet.has(mapped.callsign)) return { position: mapped, foundBy: q.kind }
        if (q.kind === 'reg' && (!reg || normalizeReg(mapped.registration) === reg)) return { position: mapped, foundBy: q.kind }
        if (q.kind === 'hex' && mapped.hex === knownHex) return { position: mapped, foundBy: q.kind }
      }
    } catch {
      networkError = true
    }
  }
  return { position: null, error: networkError ? 'network' : 'empty' }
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
  return null
}

export function landingSkyIntervalMs(arrivalMs, now = Date.now()) {
  if (!Number.isFinite(arrivalMs)) return 180000
  const rem = arrivalMs - now
  if (rem <= 15 * 60000) return 45000
  if (rem <= 60 * 60000) return 90000
  return 180000
}

export function detectLandingTrigger(flight, arrivalPort, now = Date.now()) {
  if (!flight || flight.arrActual || !arrivalPort) return false
  if (!Number.isFinite(flight.lat) || !Number.isFinite(flight.lon)) return false
  if (!Number.isFinite(arrivalPort[3]) || !Number.isFinite(arrivalPort[4])) return false
  const distKm = km([null, null, null, flight.lat, flight.lon], arrivalPort)
  if (flight.onGround === true && distKm <= 25) return true
  if (Number.isFinite(flight.altitudeM) && flight.altitudeM <= 300 && Number.isFinite(flight.speedKmh) && flight.speedKmh <= 120 && distKm <= 25) return true
  if (Number.isFinite(flight.signal) && now - flight.signal > 45000 && Number.isFinite(flight.altitudeM) && flight.altitudeM <= 1000 && distKm <= 15) return true
  return false
}

export async function fetchAirportForecast(lat, lon, fetcher = fetch) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null
  const params = new URLSearchParams({
    latitude: String(lat),
    longitude: String(lon),
    daily: 'temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code',
    timezone: 'auto',
    forecast_days: '5',
  })
  try {
    const res = await fetcher('https://api.open-meteo.com/v1/forecast?' + params, { signal: AbortSignal.timeout(9000) })
    if (!res.ok) return null
    const d = (await res.json())?.daily
    if (!Array.isArray(d?.time)) return null
    return d.time.map((date, i) => ({
      date,
      max: Number.isFinite(d.temperature_2m_max?.[i]) ? Math.round(d.temperature_2m_max[i]) : null,
      min: Number.isFinite(d.temperature_2m_min?.[i]) ? Math.round(d.temperature_2m_min[i]) : null,
      precip: Number.isFinite(d.precipitation_probability_max?.[i]) ? Math.round(d.precipitation_probability_max[i]) : null,
      code: d.weather_code?.[i],
    }))
  } catch {
    return null
  }
}
