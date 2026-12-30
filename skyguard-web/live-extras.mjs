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
  HY: 'UZB', B2: 'BRU', '2S': 'STW',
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
  if (!item) return null
  const hasExact = Number.isFinite(item.lat) && Number.isFinite(item.lon)
  const hasApprox = !hasExact && Number.isFinite(item.rr_lat) && Number.isFinite(item.rr_lon)
  if (!hasExact && !hasApprox) return null
  const lat = hasExact ? item.lat : item.rr_lat
  const lon = hasExact ? item.lon : item.rr_lon
  const hex = normalizeHex(item.hex)
  const seen = hasExact
    ? (Number.isFinite(item.seen_pos) ? item.seen_pos : Number.isFinite(item.seen) ? item.seen : 0)
    : (Number.isFinite(item.seen) ? item.seen : 0)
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
    onGround: altBaro === 'ground',
    callsign: item.flight ? String(item.flight).trim().toUpperCase() : undefined,
    registration: reg,
    model,
    year,
    fetchedAt,
    source: hasExact ? 'adsb.lol' : 'adsb.lol · район приёмника',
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
  let anySuccess = false
  let networkError = false
  let adsbFiBlocked = false

  const useProxy = typeof location !== 'undefined' && /^https?:/.test(location.protocol)
  const queries = []
  const addProviders = (kind, path, manual, val) => {
    if (useProxy) {
      queries.push({ kind, url: `/api/v1/adsb-live?kind=${kind}&q=${encodeURIComponent(val)}`, source: 'adsb.fi', manual, proxied: true })
    } else {
      queries.push({ kind, url: `https://api.adsb.lol${path}`, source: 'adsb.lol', manual })
      queries.push({ kind, url: `https://opendata.adsb.fi/api${path}`, source: 'adsb.fi', manual })
    }
  }
  if (manualHex) addProviders('hex', `/v2/hex/${manualHex}`, true, manualHex)
  if (manualCs) addProviders('callsign', `/v2/callsign/${manualCs}`, true, manualCs)
  if (!manualHex && knownHex) addProviders('hex', `/v2/hex/${knownHex}`, false, knownHex)
  if (reg && !manualHex) addProviders('reg', `/v2/reg/${reg}`, false, reg)
  const autoCs = candidateCallsigns(flight.number, flight.operatingCarrier, null)
  for (const cs of autoCs.slice(0, 2)) {
    if (cs !== manualCs) addProviders('callsign', `/v2/callsign/${cs}`, false, cs)
  }

  const csSet = new Set([...autoCs, manualCs].filter(Boolean))
  let fallbackApprox = null
  for (const q of queries) {
    if (q.source === 'adsb.fi' && adsbFiBlocked) continue
    try {
      const { ac, error } = await fetchAdsbJson(q.url, fetcher)
      if (error) {
        networkError = true
        if (q.source === 'adsb.fi') adsbFiBlocked = true
        continue
      }
      anySuccess = true
      for (const item of ac) {
        const mapped = mapAdsbItem(item, now)
        if (!mapped) continue
        if (q.source && q.source !== 'adsb.lol') {
          mapped.source = mapped.approx ? `${q.source} · район приёмника` : q.source
        }
        const accepted = hasManual || q.manual ||
          (q.kind === 'callsign' && mapped.callsign && csSet.has(mapped.callsign)) ||
          (q.kind === 'reg' && (!reg || normalizeReg(mapped.registration) === reg)) ||
          (q.kind === 'hex' && mapped.hex === knownHex)
        if (!accepted) continue
        if (!mapped.approx) return { position: mapped, foundBy: q.kind }
        if (!fallbackApprox) fallbackApprox = { position: mapped, foundBy: q.kind }
      }
    } catch {
      networkError = true
      if (q.source === 'adsb.fi') adsbFiBlocked = true
    }
  }
  if (fallbackApprox) return fallbackApprox
  return { position: null, error: (!anySuccess && networkError) ? 'network' : 'empty' }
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
  if (rem <= 15 * 60000) return 45000
  if (rem <= 60 * 60000) return 90000
  return 180000
}

const MIN = 60000
const FLIGHT_OVER = /отмен|прибыл|приземлился|у гейта|cancel|arrived|landed/i
/**
 * Pause between automatic status requests for one flight, or null when it needs none.
 * Every request spends the owner's key, so an open page asks rarely until the flight is close.
 * `returned`: the person has just opened the page or come back to it, so fresher data is worth a request.
 */
export function statusPauseMs(row, now = Date.now(), returned = false) {
  if (!row || row.demo || FLIGHT_OVER.test(row.status || '') || row.arr?.actual) return null
  const dep = row.dep?.time ?? row.departure
  const arr = row.arr?.time ?? row.arrival
  if (!dep || !arr || dep - now > 1440 * MIN || now - arr > 180 * MIN) return null
  if (returned) return dep - now <= 120 * MIN ? 10 * MIN : 30 * MIN
  if (row.dep?.actual) return arr - now > 30 * MIN ? 90 * MIN : 15 * MIN
  if (dep - now > 180 * MIN) return 240 * MIN
  return dep - now > 60 * MIN ? 30 * MIN : 15 * MIN
}

export function detectTakeoffTrigger(flight, departurePort, now = Date.now()) {
  if (!flight || flight.depActual || flight.arrActual || flight.approx || /район приёмника/i.test(flight.source || '') || !departurePort) return false
  const depMs = flight.dep?.time ?? flight.departure
  if (!Number.isFinite(depMs) || now < depMs - 30 * MIN || now > depMs + 180 * MIN) return false
  if (!Number.isFinite(flight.lat) || !Number.isFinite(flight.lon)) return false
  if (!Number.isFinite(departurePort[3]) || !Number.isFinite(departurePort[4])) return false
  if (Number.isFinite(flight.signal) && now - flight.signal > 300000) return false
  if (flight.onGround === true) return false
  const distKm = km([null, null, null, flight.lat, flight.lon], departurePort)
  if (distKm < 4 || distKm > 140) return false
  return Number.isFinite(flight.altitudeM) && flight.altitudeM >= 150 && Number.isFinite(flight.speedKmh) && flight.speedKmh >= 180
}

export function detectLandingTrigger(flight, arrivalPort, now = Date.now()) {
  if (!flight || flight.arrActual || flight.approx || /район приёмника/i.test(flight.source || '') || !arrivalPort) return false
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

export async function fetchAuroraChance(lat, lon, fetcher = fetch) {
  if (!Number.isFinite(lat) || !Number.isFinite(lon) || Math.abs(lat) < 55) return null
  try {
    const res = await fetcher('https://services.swpc.noaa.gov/json/ovation_aurora_latest.json', { signal: AbortSignal.timeout(7000) })
    if (!res.ok) return null
    const coords = (await res.json())?.coordinates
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
