import test from 'node:test'
import assert from 'node:assert/strict'
import {
  candidateCallsigns,
  curatedAircraftInfo,
  detectLandingTrigger,
  fetchAircraftPhoto,
  fetchAirportForecast,
  formatAircraftAge,
  landingSkyIntervalMs,
  locateAircraft,
  russianYearPlural,
} from './live-extras.mjs'

test('russianYearPlural and formatAircraftAge format Russian ages accurately', () => {
  assert.equal(russianYearPlural(1), '1 год')
  assert.equal(russianYearPlural(2), '2 года')
  assert.equal(russianYearPlural(5), '5 лет')
  assert.equal(russianYearPlural(11), '11 лет')
  assert.equal(russianYearPlural(21), '21 год')
  const today = new Date('2026-12-22T12:00:00Z')
  assert.equal(formatAircraftAge('2014-05-01', today), '12 лет (первый полёт в 2014 г.)')
  assert.equal(formatAircraftAge('2018', today), '8 лет (выпущен в 2018 г.)')
  assert.equal(curatedAircraftInfo('TC-JOD')?.year, 2014)
})

test('candidateCallsigns maps IATA to ICAO without leading zeros', () => {
  const list = candidateCallsigns('TK0414', null, null)
  assert.ok(list.includes('THY414'))
  assert.ok(list.includes('TK414'))
  assert.equal(candidateCallsigns('TK0414', null, 'THY7AB')[0], 'THY7AB')
})

test('locateAircraft trusts single manual ICAO24 or callsign and converts telemetry', async () => {
  const seen = []
  const mockFetch = async url => {
    seen.push(url)
    return {
      ok: true,
      json: async () => ({
        ac: [{ hex: '4ba9c4', flight: 'THY9XY ', r: 'TC-JOD', desc: 'AIRBUS A-330-300', year: '2014', lat: 46.5, lon: 31.2, track: 185, alt_baro: 35000, gs: 460, seen_pos: 12 }],
      }),
    }
  }
  const now = 1800000000000
  const res = await locateAircraft({ number: 'TK414', manualModeS: '0x4BA9C4' }, mockFetch, now)
  assert.equal(seen[0], 'https://api.adsb.lol/v2/hex/4ba9c4')
  assert.equal(res.foundBy, 'hex')
  assert.equal(res.position.altitudeM, 10668)
  assert.equal(res.position.speedKmh, 852)
  assert.equal(res.position.heading, 185)
  assert.equal(res.position.year, '2014')
  assert.equal(res.position.fetchedAt, now - 12000)
})

test('locateAircraft falls back to Mode-S rr_lat/rr_lon when GPS lat/lon is absent and skips landing trigger', async () => {
  const now = 1800000000000
  const mockFetch = async () => ({
    ok: true,
    json: async () => ({
      ac: [{ hex: '151ee9', flight: 'SBI3045 ', r: 'RA-73449', t: 'A20N', alt_baro: 18875, gs: 344, track: 27, baro_rate: 1600, rr_lat: 54.9, rr_lon: 39.8, seen: 0.2 }],
    }),
  })
  const res = await locateAircraft({ number: 'S73045' }, mockFetch, now)
  assert.equal(res.foundBy, 'callsign')
  assert.equal(res.position.approx, true)
  assert.equal(res.position.lat, 54.9)
  assert.equal(res.position.lon, 39.8)
  assert.equal(res.position.registration, 'RA-73449')
  assert.equal(res.position.altitudeM, 5753)
  assert.equal(res.position.speedKmh, 637)
  assert.equal(res.position.source, 'adsb.lol · район приёмника')
  assert.equal(detectLandingTrigger({ ...res.position, onGround: true }, ['Moscow', 'DME', 'Europe/Moscow', 55.4, 37.9], now), false)
})

test('locateAircraft falls back to opendata.adsb.fi when adsb.lol returns empty', async () => {
  const now = 1800000000000
  const calls = []
  const mockFetch = async url => {
    calls.push(url)
    if (url.includes('adsb.lol')) return { ok: true, json: async () => ({ ac: [] }) }
    return {
      ok: true,
      json: async () => ({
        ac: [{ hex: '151ee9', flight: 'SBI3045', r: 'RA-73449', t: 'A20N', lat: 55.5, lon: 38.2, alt_baro: 24000, gs: 410, seen_pos: 1 }],
      }),
    }
  }
  const res = await locateAircraft({ number: 'S73045' }, mockFetch, now)
  assert.ok(calls.some(u => u.includes('api.adsb.lol')))
  assert.ok(calls.some(u => u.includes('opendata.adsb.fi')))
  assert.equal(res.position.source, 'adsb.fi')
  assert.equal(res.position.approx, false)
  assert.equal(res.position.lat, 55.5)
})

test('fetchAircraftPhoto accepts Planespotters HTTPS and drops untrusted URLs', async () => {
  const okPic = await fetchAircraftPhoto({ registration: 'TC-JOD' }, async () => ({
    ok: true,
    json: async () => ({
      photos: [{
        thumbnail_large: { src: 'https://t.planespotters.net/photo/123.jpg' },
        link: 'https://www.planespotters.net/photo/123',
        photographer: 'Spotter',
      }],
    }),
  }))
  assert.equal(okPic?.credit, 'Spotter')
  const badPic = await fetchAircraftPhoto({ registration: 'TC-JOD' }, async () => ({
    ok: true,
    json: async () => ({
      photos: [{ thumbnail_large: { src: 'https://evil.example/a.jpg' }, link: 'https://evil.example/p' }],
    }),
  }))
  assert.equal(badPic, null)
})

test('fetchAirportForecast parses 5-day Open-Meteo summary', async () => {
  const days = await fetchAirportForecast(55.59, 37.26, async () => ({
    ok: true,
    json: async () => ({
      daily: {
        time: ['2026-12-22', '2026-12-23'],
        temperature_2m_max: [2.4, 1.1],
        temperature_2m_min: [-3.2, -4.8],
        precipitation_probability_max: [20, 65],
        weather_code: [3, 71],
      },
    }),
  }))
  assert.equal(days?.length, 2)
  assert.deepEqual(days[0], { date: '2026-12-22', max: 2, min: -3, precip: 20, rainMm: null, snowCm: null, gustMs: null, uvMax: null, sunrise: null, sunset: null, code: 3 })
})

test('landingSkyIntervalMs and detectLandingTrigger escalate free ADS-B near touchdown', () => {
  const now = 1800000000000
  assert.equal(landingSkyIntervalMs(now + 90 * 60000, now), 180000)
  assert.equal(landingSkyIntervalMs(now + 40 * 60000, now), 90000)
  assert.equal(landingSkyIntervalMs(now + 10 * 60000, now), 45000)
  const ist = ['Istanbul', 'IST', 'Europe/Istanbul', 41.275, 28.752]
  assert.equal(detectLandingTrigger({ lat: 41.28, lon: 28.76, onGround: true, signal: now }, ist, now), true)
  assert.equal(detectLandingTrigger({ lat: 41.28, lon: 28.76, onGround: false, altitudeM: 220, speedKmh: 95, signal: now }, ist, now), true)
  assert.equal(detectLandingTrigger({ lat: 41.28, lon: 28.76, onGround: false, altitudeM: 9000, speedKmh: 820, signal: now }, ist, now), false)
  assert.equal(detectLandingTrigger({ lat: 45.0, lon: 31.0, onGround: true, signal: now }, ist, now), false)
})

test('locateAircraft reports empty when adsb.lol returns 200 empty and adsb.fi rate-limits', async () => {
  const now = 1800000000000
  const calls = []
  const mockFetch = async (url) => {
    calls.push(url)
    if (url.includes('adsb.fi')) return { ok: false, status: 429 }
    return { ok: true, json: async () => ({ ac: [] }) }
  }
  const res = await locateAircraft({ number: 'VJ775', manualModeS: '88822E' }, mockFetch, now)
  assert.equal(res.position, null)
  assert.equal(res.error, 'empty')
  assert.equal(calls.filter(u => u.includes('adsb.fi')).length, 1)
})

test('an open page asks for flight status rarely until the flight is close',async()=>{
  const {statusPauseMs}=await import('./live-extras.mjs')
  const now=Date.UTC(2027,0,10,12),min=60000,h=60*min
  const row=(dep,arr,more={})=>({status:'По расписанию',departure:now+dep,arrival:now+arr,...more})
  assert.equal(statusPauseMs(row(30*h,34*h),now),null)
  assert.equal(statusPauseMs(row(10*h,14*h),now),4*h)
  assert.equal(statusPauseMs(row(2*h,6*h),now),30*min)
  assert.equal(statusPauseMs(row(40*min,5*h),now),15*min)
  const flying={dep:{time:now-h,actual:true}}
  assert.equal(statusPauseMs(row(-h,3*h,flying),now),90*min)
  assert.equal(statusPauseMs(row(-3*h,20*min,flying),now),15*min)
  assert.equal(statusPauseMs(row(10*h,14*h),now,true),30*min)
  assert.equal(statusPauseMs(row(h,5*h),now,true),10*min)
  for(const status of ['Отменён','Прибыл','У гейта'])assert.equal(statusPauseMs(row(h,5*h,{status}),now),null)
  assert.equal(statusPauseMs(row(-9*h,-4*h),now),null)
  assert.equal(statusPauseMs(row(h,5*h,{demo:true}),now),null)
})
