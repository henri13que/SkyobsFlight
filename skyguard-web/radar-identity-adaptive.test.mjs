import test from 'node:test'
import assert from 'node:assert/strict'
import {
  hasConfirmedAirborneRadar,
  parseFlightDesignator,
  radarCallsignsCompatible,
  rossiyaSeriesDigits,
} from './normalize.mjs'
import {
  applySkyPosition,
  candidateCallsigns,
  isPhysicallyReachableJump,
  locateAircraft,
  skyInterval,
  skyQueries,
} from './live-extras.mjs'

const MIN = 60000
const HOUR = 3600000

test('A-05: unified flight designator parser handles digits in carrier codes and checks operating carrier', () => {
  assert.deepEqual(parseFlightDesignator('S71234')?.digits, '1234')
  assert.deepEqual(parseFlightDesignator('S71234')?.iata, 'S7')
  assert.deepEqual(parseFlightDesignator('W61234')?.digits, '1234')
  assert.deepEqual(parseFlightDesignator('W95800')?.digits, '5800')
  assert.deepEqual(parseFlightDesignator('TK2')?.digits, '2')
  assert.deepEqual(parseFlightDesignator('SU6428')?.digits, '6428')

  // Required positive pairs
  for (const [fn, cs] of [
    ['S71234', 'SBI1234'],
    ['W61234', 'WZZ1234'],
    ['W95800', 'WUK5800'],
    ['TK2', 'THY2'],
    ['SU6428', 'SDM6428'],
    ['SU6428', 'AFL6428'],
  ]) {
    assert.equal(radarCallsignsCompatible(cs, fn), true, `${fn} <-> ${cs} must match`)
    const now = Date.UTC(2027, 0, 15, 12, 0)
    assert.equal(
      hasConfirmedAirborneRadar({
        number: fn, callsign: cs, onGround: false, altitudeM: 8000,
        departure: now - 30 * MIN, signal: now - MIN,
      }, now),
      true,
      `Airborne radar must accept ${cs} for ${fn}`,
    )
  }

  // Must reject unrelated airlines even with identical flight digits, and mismatched digits
  for (const [fn, cs] of [
    ['S71234', 'UAL1234'],
    ['W61234', 'BAW1234'],
    ['W95800', 'DLH5800'],
    ['TK2', 'AFR2'],
    ['S71234', 'SBI9999'],
    ['SU6428', 'SDM6429'],
  ]) {
    assert.equal(radarCallsignsCompatible(cs, fn), false, `${fn} <-> ${cs} must NOT match`)
    const now = Date.UTC(2027, 0, 15, 12, 0)
    assert.equal(
      hasConfirmedAirborneRadar({
        number: fn, callsign: cs, onGround: false, altitudeM: 8000,
        departure: now - 30 * MIN, signal: now - MIN,
      }, now),
      false,
      `Airborne radar must reject ${cs} for ${fn}`,
    )
  }
})

test('A-06: Rossiya SU6xxx prioritizes SDM over AFL and follows radar candidate priority without unconfirmed binding', async () => {
  assert.equal(rossiyaSeriesDigits('SU6428'), '6428')
  assert.equal(rossiyaSeriesDigits('FV6428'), '6428')
  assert.equal(rossiyaSeriesDigits('SU1428'), null)

  const cs = candidateCallsigns('SU6428')
  assert.equal(cs[0], 'SDM6428', 'SDM6428 must precede AFL6428 for SU6428')
  assert.equal(cs[1], 'AFL6428', 'AFL6428 must remain secondary fallback')

  // Full priority check: operationalCallsign -> known HEX -> registration -> SDM -> AFL
  const q1 = skyQueries({ number: 'SU6428', operationalCallsign: 'SDM6428', hex: '151f01', registration: 'RA-89015' })
  assert.deepEqual(q1.slice(0, 4), [
    ['callsign', 'SDM6428'],
    ['hex', '151f01'],
    ['reg', 'RA89015'],
    ['callsign', 'AFL6428'],
  ])

  // Locked trackedHex takes top priority during live tracking
  const qLocked = skyQueries({ number: 'SU6428', trackedHex: '151f01', operationalCallsign: 'SDM6428', registration: 'RA-89015' })
  assert.deepEqual(qLocked[0], ['hex', '151f01'])

  // Ambiguous match (two distinct hexes for SDM6428) must NOT bind aircraft
  const now = Date.UTC(2027, 0, 15, 12, 0)
  const ambigRes = await locateAircraft(
    { number: 'SU6428', departure: now - 30 * MIN },
    async () => Response.json({
      ac: [
        { hex: '151f01', flight: 'SDM6428', lat: 55.9, lon: 37.4, seen_pos: 2, alt_baro: 25000, gs: 420 },
        { hex: '151f02', flight: 'SDM6428', lat: 55.8, lon: 37.5, seen_pos: 2, alt_baro: 25000, gs: 420 },
      ],
    }),
    now,
  )
  assert.equal(ambigRes.position, null)
})

test('A-07: impossible coordinate teleport (JFK -> IST) is rejected at 11m, 13m, and 30m while valid cruise moves succeed', async () => {
  const t0 = Date.UTC(2027, 0, 15, 12, 0)
  const jfk = [0, 0, 0, 40.6413, -73.7781]
  const ist = [0, 0, 0, 41.2753, 28.7519]
  const flightAtJfk = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: t0 - 20 * MIN, arrival: t0 + 9 * HOUR,
    hex: '4ba9c4', trackedHex: '4ba9c4', lat: jfk[3], lon: jfk[4], signal: t0, approx: false,
  }

  for (const mins of [11, 13, 30]) {
    const tNext = t0 + mins * MIN
    assert.equal(isPhysicallyReachableJump(jfk[3], jfk[4], t0, ist[3], ist[4], tNext), false, `JFK->IST in ${mins}m must fail`)
    const res = await locateAircraft(
      flightAtJfk,
      async () => Response.json({
        ac: [{ hex: '4ba9c4', flight: 'THY2', lat: ist[3], lon: ist[4], seen_pos: 1, alt_baro: 35000, gs: 480 }],
      }),
      tNext,
      jfk,
      { arrivalPort: ist },
    )
    assert.equal(res.position, null, `locateAircraft must reject JFK->IST teleport after ${mins}m`)

    // Direct applySkyPosition guard also preserves last confirmed position
    const unchanged = applySkyPosition(flightAtJfk, {
      hex: '4ba9c4', lat: ist[3], lon: ist[4], approx: false, fetchedAt: tNext, onGround: false, altitudeM: 10500, speedKmh: 880,
    })
    assert.equal(unchanged.lat, jfk[3])
    assert.equal(unchanged.lon, jfk[4])
  }

  // Realistic 13m cruise advance (~180 km northeast from JFK, ~830 km/h) succeeds with matching callsign
  const t13 = t0 + 13 * MIN
  const realisticRes = await locateAircraft(
    flightAtJfk,
    async () => Response.json({
      ac: [{ hex: '4ba9c4', flight: 'THY2', lat: 41.75, lon: -72.1, seen_pos: 1, alt_baro: 34000, gs: 460 }],
    }),
    t13,
    jfk,
    { arrivalPort: ist },
  )
  assert.ok(realisticRes.position, 'Realistic 13m move must be accepted')
  assert.equal(realisticRes.position.lat, 41.75)

  // Missing callsign after >12m gap must still be rejected
  const noCallsign13 = await locateAircraft(
    flightAtJfk,
    async () => Response.json({
      ac: [{ hex: '4ba9c4', flight: '', lat: 41.75, lon: -72.1, seen_pos: 1, alt_baro: 34000, gs: 460 }],
    }),
    t13,
    jfk,
    { arrivalPort: ist },
  )
  assert.equal(noCallsign13.position, null)
})

test('B-01: 1-hour TK2 adaptive ADS-B simulation cuts no-coverage requests by >75% without slowing takeoff or approach', async () => {
  const dep = Date.UTC(2027, 0, 15, 10, 0)
  const arr = dep + 10 * HOUR

  async function simulateHour(baseFlight, respondFn) {
    let f = { ...baseFlight }
    const state = { misses: 0, started: dep, at: dep - HOUR }
    let httpCalls = 0
    const fetcher = async url => {
      httpCalls++
      return respondFn(url, currentNow)
    }
    let currentNow = dep
    for (let sec = 0; sec < 3600; sec += 30) {
      currentNow = dep + sec * 1000
      const interval = skyInterval(f, state, currentNow)
      if (interval === null || currentNow - state.at < interval) continue
      state.at = currentNow
      const res = await locateAircraft(f, fetcher, currentNow, null, { misses: state.misses })
      if (res.position && !res.position.approx) {
        state.misses = 0
        f = applySkyPosition(f, res.position)
      } else {
        state.misses += 1
      }
    }
    return httpCalls
  }

  // 1) Steady signal: ~20 requests/hour (baseline preserved)
  const steadyCalls = await simulateHour(
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true }, hex: '4ba9c4' },
    (_url, now) => {
      const elapsedH = (now - dep) / HOUR
      return Response.json({
        ac: [{ hex: '4ba9c4', flight: 'THY2', lat: 40.6 + elapsedH * 0.5, lon: -73.7 + elapsedH * 5.0, seen_pos: 1, alt_baro: 35000, gs: 480 }],
      })
    },
  )
  assert.ok(steadyCalls >= 18 && steadyCalls <= 22, `Steady signal expected ~20 req/h, got ${steadyCalls}`)

  // 2) Unknown airframe, no ADS-B data (was 112 req/h -> now <= 25 req/h)
  const unknownEmptyCalls = await simulateHour(
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true } },
    () => Response.json({ ac: [] }),
  )
  assert.ok(unknownEmptyCalls <= 25, `Unknown empty expected <=25 req/h (was 112), got ${unknownEmptyCalls}`)

  // 3) Known HEX + registration, no ADS-B data (was 176 req/h -> now <= 25 req/h)
  const knownEmptyCalls = await simulateHour(
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true }, hex: '4ba9c4', registration: 'TC-JJZ' },
    () => Response.json({ ac: [] }),
  )
  assert.ok(knownEmptyCalls <= 25, `Known HEX+reg empty expected <=25 req/h (was 176), got ${knownEmptyCalls}`)

  // 4) Signal lost after 5 minutes (was 122 req/h -> now <= 25 req/h)
  const lostAfter5mCalls = await simulateHour(
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true }, hex: '4ba9c4' },
    (_url, now) => {
      if (now - dep <= 5 * MIN) {
        const elapsedH = (now - dep) / HOUR
        return Response.json({
          ac: [{ hex: '4ba9c4', flight: 'THY2', lat: 40.6 + elapsedH * 0.5, lon: -73.7 + elapsedH * 5.0, seen_pos: 1, alt_baro: 25000, gs: 440 }],
        })
      }
      return Response.json({ ac: [] })
    },
  )
  assert.ok(lostAfter5mCalls <= 25, `Signal lost at 5m expected <=25 req/h (was 122), got ${lostAfter5mCalls}`)

  // 5) Fast post-takeoff acquisition stays 30s; pre-landing restores cadence after prolonged cruise outage
  const tk2 = { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true } }
  assert.equal(skyInterval(tk2, { misses: 0, started: dep }, dep + 30000), 30000, 'Fast 30s acquisition after takeoff')
  const oceanicOutageInterval = skyInterval({ ...tk2, trackedHex: '4ba9c4', signal: dep + 5 * MIN }, { misses: 8 }, dep + 4 * HOUR)
  assert.equal(oceanicOutageInterval, 900000, 'Long mid-ocean dropout backs off to 15m')
  const approachRestored = skyInterval({ ...tk2, trackedHex: '4ba9c4', signal: dep + 5 * MIN }, { misses: 8 }, arr - 30 * MIN)
  assert.ok(approachRestored <= 180000, `Pre-landing must restore cadence <=3m, got ${approachRestored}`)
})
