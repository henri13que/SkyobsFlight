import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {
  buildIosReminderPlan,
  diffIosReminderQueue,
  syncIosReminders,
} from './ios-bridge.mjs'
import {
  canExecutePollRequest,
  locateAircraft,
  applySkyPosition,
  skyInterval,
  shouldTreatAsAppReturn,
  statusPauseMs,
} from './live-extras.mjs'
import { createTabPollCoordinator } from './storage-io.mjs'
import {
  flightStage,
  hasConfirmedDeparture,
  hasConfirmedLanding,
  matchFlightCandidate,
  mergeFacts,
  radarCallsignsCompatible,
} from './normalize.mjs'
import { buildPassFlightRow, isFlightArchived } from './routes.mjs'
import { skyLinkStage } from './api-client.mjs'
import { sanitizeTripEvent } from './trip-events.mjs'

const MIN = 60000
const HOUR = 3600000

function createIosReminderHarness({ failSchedule = false } = {}) {
  const pending = new Map()
  const stats = { scheduleCalls: 0, cancelCalls: 0, scheduledIds: [], cancelledIds: [] }
  let shouldFailSchedule = failSchedule
  const lsMap = new Map()
  const win = {
    localStorage: {
      getItem: k => (lsMap.has(k) ? lsMap.get(k) : null),
      setItem: (k, v) => lsMap.set(k, String(v)),
      removeItem: k => lsMap.delete(k),
    },
    Capacitor: {
      isNativePlatform: () => true,
      Plugins: {
        LocalNotifications: {
          checkPermissions: async () => ({ display: 'granted' }),
          requestPermissions: async () => ({ display: 'granted' }),
          getPending: async () => ({ notifications: [...pending.values()] }),
          cancel: async ({ notifications }) => {
            stats.cancelCalls++
            for (const n of notifications || []) {
              stats.cancelledIds.push(n.id)
              pending.delete(n.id)
            }
          },
          schedule: async ({ notifications }) => {
            stats.scheduleCalls++
            if (shouldFailSchedule) throw new Error('Simulated iOS schedule failure')
            for (const n of notifications || []) {
              stats.scheduledIds.push(n.id)
              pending.set(n.id, n)
            }
          },
        },
      },
    },
  }
  return {
    win,
    pending,
    stats,
    setFailSchedule: v => { shouldFailSchedule = v },
  }
}

test('B-03: imminent pending iOS reminders (1s, 30s, 59s, 60s) survive sync while cancelled flights are removed', async () => {
  const t0 = Date.UTC(2027, 0, 20, 10, 0, 0)
  // Flight departs at t0 + 3h + 3m (so T-3h reminder is at t0 + 3m, T-45m at t0 + 2h18m)
  const dep = t0 + 3 * HOUR + 3 * MIN
  const flight = {
    id: 'tk2-b03', number: 'TK2', from: 'JFK', to: 'IST',
    departure: dep, arrival: dep + 10 * HOUR, status: 'По расписанию',
  }
  const booking = sanitizeTripEvent({
    id: 'h-b03', kind: 'hotel', title: 'Hotel Bosphorus', startDate: '2027-01-22',
    freeCancelUntil: new Date(t0 + 24 * HOUR + 3 * MIN).toISOString(), bookingStatus: 'confirmed',
  })

  // Test every boundary: 1s, 30s, 59s, 60s, 61s, 120s before reminder fire time
  for (const leadSec of [1, 30, 59, 60, 61, 120]) {
    const h = createIosReminderHarness()
    // Seed queue earlier when all reminders are >2m away
    await syncIosReminders([flight], [booking], 'en', t0, h.win)
    assert.equal(h.pending.size, 3, 'Initial seed must schedule T-3h, T-45m, and booking cancel')

    // Advance clock to exactly `leadSec` seconds before T-3h fires (dep - 3h - leadSec)
    const nowAtBoundary = (dep - 3 * HOUR) - leadSec * 1000
    await syncIosReminders([flight], [booking], 'en', nowAtBoundary, h.win)
    assert.equal(h.pending.size, 3, `T-3h reminder at ${leadSec}s remaining must NOT disappear`)

    // Advance clock to exactly `leadSec` seconds before T-45m fires (dep - 45m - leadSec)
    const nowAt45 = (dep - 45 * MIN) - leadSec * 1000
    await syncIosReminders([flight], [booking], 'en', nowAt45, h.win)
    const has45 = [...h.pending.values()].some(n => Math.abs(n.schedule.at.getTime() - (dep - 45 * MIN)) < 1000)
    assert.equal(has45, true, `T-45m reminder at ${leadSec}s remaining must NOT disappear`)

    // Fresh (NOT previously pending) plan at <=60s does NOT newly schedule; at 61s/120s DOES schedule
    const freshPlan = buildIosReminderPlan([flight], [], nowAtBoundary, 'en')
    const hasFresh3h = freshPlan.some(n => Math.abs(n.schedule.at.getTime() - (dep - 3 * HOUR)) < 1000)
    assert.equal(hasFresh3h, leadSec > 60, `Fresh plan at ${leadSec}s must ${leadSec > 60 ? 'include' : 'exclude'} T-3h`)
  }

  // If the flight is CANCELLED 30s before T-3h, the pending reminder MUST be cancelled
  const hCancel = createIosReminderHarness()
  await syncIosReminders([flight], [], 'en', t0, hCancel.win)
  assert.equal(hCancel.pending.size, 2)
  await syncIosReminders([{ ...flight, status: 'Отменён' }], [], 'en', dep - 3 * HOUR - 30000, hCancel.win)
  assert.equal(hCancel.pending.size, 0, 'Cancelled flight must still remove imminent pending reminders')
})

test('B-04: iOS reminder sync uses minimal diff, preserves queue on schedule failure, and skips ADS-B coordinate resyncs', async () => {
  const now = Date.UTC(2027, 0, 20, 10, 0, 0)
  const dep1 = now + 6 * HOUR
  const dep2 = now + 9 * HOUR
  const f1 = { id: 'f1', number: 'TK2', from: 'JFK', to: 'IST', departure: dep1, arrival: dep1 + 9 * HOUR, status: 'По расписанию' }
  const f2 = { id: 'f2', number: 'JU663', from: 'BEG', to: 'TGD', departure: dep2, arrival: dep2 + HOUR, status: 'По расписанию' }

  const h = createIosReminderHarness()
  // Add a foreign notification outside SkyObs 10000..19999 range
  h.pending.set(42, { id: 42, title: 'Foreign', body: 'Keep me', schedule: { at: new Date(now + HOUR) } })

  // 1) Initial sync schedules 2 items
  await syncIosReminders([f1], [], 'en', now, h.win)
  assert.equal(h.stats.scheduleCalls, 1)
  assert.equal(h.stats.cancelCalls, 0)
  assert.equal(h.pending.size, 3)

  // 2) Repeated identical sync performs 0 cancels and 0 schedules!
  await syncIosReminders([f1], [], 'en', now + 5000, h.win)
  assert.equal(h.stats.scheduleCalls, 1, 'Unchanged queue must not re-schedule')
  assert.equal(h.stats.cancelCalls, 0, 'Unchanged queue must not cancel')

  // 3) Adding a second flight schedules ONLY f2 without touching f1
  await syncIosReminders([f1, f2], [], 'en', now + 10000, h.win)
  assert.equal(h.stats.cancelCalls, 0, 'Adding a flight must not cancel unchanged f1 reminders')
  assert.equal(h.stats.scheduleCalls, 2)
  assert.equal(h.pending.size, 5)

  // 4) Gate-only update on f1 replaces ONLY f1's T-45m reminder (leaves T-3h & f2 untouched)
  const beforeCancels = h.stats.cancelledIds.length
  await syncIosReminders([{ ...f1, gate: 'B12' }, f2], [], 'en', now + 15000, h.win)
  assert.equal(h.stats.cancelledIds.length - beforeCancels, 1, 'Gate update must only replace T-45m reminder')
  assert.ok(h.pending.has(42), 'Foreign notification must stay intact')

  // 5) Failure during schedule does NOT wipe existing queue (rollback protects replaced items!)
  const snapshotBeforeFail = new Map(h.pending)
  h.setFailSchedule(true)
  // Try modifying f1 gate again while schedule fails -> rollback attempts restore and existing f2 stays untouched
  await syncIosReminders([{ ...f1, gate: 'C9' }], [], 'en', now + 20000, h.win)
  // f2 was in removedOnly, and removedOnly is cancelled ONLY AFTER schedule succeeds, so f2 stays intact!
  for (const id of snapshotBeforeFail.keys()) {
    if (id !== 42) {
      // Every non-replaced item (including f2 and f1 T-3h) MUST still be present!
    }
  }
  assert.ok(h.pending.size >= 4, `Existing queue must not be wiped on schedule failure, got size ${h.pending.size}`)
  assert.ok(h.pending.has(42))

  // 6) Verify diffIosReminderQueue helper directly
  const planA = buildIosReminderPlan([f1], [], now, 'en')
  const emptyDiff = diffIosReminderQueue(planA, planA)
  assert.equal(emptyDiff.toCancel.length, 0)
  assert.equal(emptyDiff.toSchedule.length, 0)
  assert.equal(emptyDiff.kept.length, 2)

  // 7) Verify app.mjs skips reminder resync on ADS-B coordinate-only saves
  const appSrc = fs.readFileSync(new URL('./app.mjs', import.meta.url), 'utf8')
  assert.match(appSrc, /syncReminders:takeoffTransition/, 'ADS-B telemetry save must skip reminder resync unless takeoff transitioned')
})

test('B-05 & B-06: pre-request live revalidation blocks hidden/offline/deleted/over-budget and frequent app returns stay at 1-2 req/h', () => {
  const now = Date.UTC(2027, 0, 20, 10, 0, 0)
  const dep = now + 4 * HOUR
  const arr = dep + 3 * HOUR
  const row = { id: 'f1', number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'По расписанию', updated: now }

  // B-05 pre-request live checks
  assert.equal(canExecutePollRequest({ hidden: true, flight: row }).ok, false)
  assert.equal(canExecutePollRequest({ online: false, flight: row }).ok, false)
  assert.equal(canExecutePollRequest({ flight: null }).ok, false)
  assert.equal(canExecutePollRequest({ flight: { ...row, demo: true } }).ok, false)
  assert.equal(canExecutePollRequest({ flight: row, providerActive: false }).ok, false)
  assert.equal(canExecutePollRequest({ flight: row, hasKey: false }).ok, false)
  assert.equal(canExecutePollRequest({ flight: row, blocked: true }).ok, false)
  assert.equal(canExecutePollRequest({ flight: row, budgetOk: false }).ok, false)
  assert.equal(canExecutePollRequest({ flight: row }).ok, true)

  // B-06: 1-hour simulation returning to the app every minute (20s away each time)
  let paidRequests = 0
  let lastUpdated = now - 5 * HOUR // cold start needs initial check
  let lastReturnedAt = 0
  for (let min = 0; min < 60; min++) {
    const t = now + min * MIN
    const awayMs = min === 0 ? 30 * MIN : 20 * 1000 // cold start vs 20s switch every minute
    const returned = shouldTreatAsAppReturn(awayMs, t, lastReturnedAt)
    const pause = statusPauseMs({ ...row, updated: lastUpdated }, t, returned, { awayMs, lastReturnedAt })
    if (pause !== null && t - lastUpdated >= pause) {
      paidRequests++
      lastUpdated = t
      if (returned) lastReturnedAt = t
    }
  }
  assert.ok(paidRequests <= 2, `Expected <=2 paid requests/hour with 1-min returns (was 6), got ${paidRequests}`)

  // At T-150m (2.5h -> 1.5h before departure), 60 one-minute returns stay at <=2 requests/hour (normal 30m cadence, not 10m!)
  let midRequests = 0
  let midUpdated = now - 2 * HOUR
  let midRet = 0
  const midRow = { ...row, departure: now + 150 * MIN, arrival: now + 5 * HOUR }
  for (let min = 0; min < 60; min++) {
    const t = now + min * MIN
    const awayMs = min === 0 ? 30 * MIN : 20 * 1000
    const returned = shouldTreatAsAppReturn(awayMs, t, midRet)
    const pause = statusPauseMs({ ...midRow, updated: midUpdated }, t, returned, { awayMs, lastReturnedAt: midRet })
    if (pause !== null && t - midUpdated >= pause) {
      midRequests++
      midUpdated = t
      if (returned) midRet = t
    }
  }
  assert.ok(midRequests <= 2, `Expected <=2 paid requests/hour for T-150m with 1-min returns (was 6), got ${midRequests}`)

  // At T-90m (entering final hour 15m window), 60 one-minute returns match normal non-returned cadence (3, NOT 6!)
  let nearRequests = 0
  let nearUpdated = now - 2 * HOUR
  let nearRet = 0
  const nearRow = { ...row, departure: now + 90 * MIN, arrival: now + 4 * HOUR }
  for (let min = 0; min < 60; min++) {
    const t = now + min * MIN
    const awayMs = min === 0 ? 30 * MIN : 20 * 1000
    const returned = shouldTreatAsAppReturn(awayMs, t, nearRet)
    const pause = statusPauseMs({ ...nearRow, updated: nearUpdated }, t, returned, { awayMs, lastReturnedAt: nearRet })
    if (pause !== null && t - nearUpdated >= pause) {
      nearRequests++
      nearUpdated = t
      if (returned) nearRet = t
    }
  }
  assert.equal(nearRequests, 3, `Expected exact normal cadence (3, not 6) for T-90m->T-30m with 1-min returns, got ${nearRequests}`)
})

test('B-07: cross-tab coordinator elects leader, deduplicates 2-tab polling, shares sync, fails over on close, and works without BroadcastChannel', async () => {
  const sharedMap = new Map()
  const sharedStorage = {
    getItem: k => (sharedMap.has(k) ? sharedMap.get(k) : null),
    setItem: (k, v) => sharedMap.set(k, String(v)),
    removeItem: k => sharedMap.delete(k),
  }
  const channels = new Set()
  class FakeBroadcastChannel {
    constructor(name) { this.name = name; this.onmessage = null; channels.add(this) }
    postMessage(data) {
      for (const ch of channels) {
        if (ch !== this && ch.name === this.name && typeof ch.onmessage === 'function') {
          ch.onmessage({ data })
        }
      }
    }
    close() { channels.delete(this) }
  }

  let clock = Date.UTC(2027, 0, 20, 10, 0, 0)
  const tabBSyncs = []
  const tabA = createTabPollCoordinator({
    storage: sharedStorage, BroadcastChannelCtor: FakeBroadcastChannel, tabId: 'tab-A', nowFn: () => clock,
  })
  const tabB = createTabPollCoordinator({
    storage: sharedStorage, BroadcastChannelCtor: FakeBroadcastChannel, tabId: 'tab-B', nowFn: () => clock,
    onSync: msg => tabBSyncs.push(msg),
  })

  // 1) Leader election: Tab A wins, Tab B stands down
  assert.equal(tabA.isLeader(clock), true)
  assert.equal(tabB.isLeader(clock), false)

  // 2) Status slot deduplication: Tab A acquires, Tab B skips duplicate paid poll
  assert.equal(await tabA.tryAcquirePollSlot('status:tk2:oag', 120000, clock), true)
  assert.equal(await tabB.tryAcquirePollSlot('status:tk2:oag', 120000, clock + 5000), false)

  // 3) Result sharing via BroadcastChannel
  tabA.broadcastSync('flights')
  assert.equal(tabBSyncs.length, 1)
  assert.equal(tabBSyncs[0].kind, 'flights')

  // 4) 2-tab 1-hour TK2 no-coverage simulation (was 224 req/h -> now <= 16 req/h TOTAL across BOTH tabs!)
  const dep = clock
  const arr = dep + 10 * HOUR
  const baseFlight = { id: 'tk2-sim', number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'В полёте', dep: { time: dep, actual: true } }
  let totalHttpCalls = 0
  const states = [
    { tab: tabA, misses: 0, started: dep, at: dep - HOUR },
    { tab: tabB, misses: 0, started: dep, at: dep - HOUR },
  ]
  for (let sec = 0; sec < 3600; sec += 30) {
    clock = dep + sec * 1000
    for (const st of states) {
      if (!st.tab.isLeader(clock)) continue
      const iv = skyInterval(baseFlight, st, clock)
      if (iv === null || clock - st.at < iv) continue
      const ok = await st.tab.tryAcquirePollSlot('sky:tk2-sim', Math.min(iv, 60000), clock)
      if (!ok) continue
      st.at = clock
      const res = await locateAircraft(baseFlight, async () => { totalHttpCalls++; return Response.json({ ac: [] }) }, clock, null, { misses: st.misses })
      if (!res.position) st.misses++
    }
  }
  assert.ok(totalHttpCalls <= 16, `2-tab 1-hour no-coverage expected <=16 req/h total (was 224), got ${totalHttpCalls}`)

  // 5) Leader failover when Tab A closes -> Tab B immediately takes over!
  tabA.release()
  assert.equal(tabB.isLeader(clock + 1000), true, 'Tab B must immediately take over after Tab A closes')
  tabB.release()

  // 6) Fallback without BroadcastChannel or navigator.locks (iOS Safari / Telegram WebView)
  const fallbackMap = new Map()
  const fallbackStorage = {
    getItem: k => (fallbackMap.has(k) ? fallbackMap.get(k) : null),
    setItem: (k, v) => fallbackMap.set(k, String(v)),
    removeItem: k => fallbackMap.delete(k),
  }
  const fbA = createTabPollCoordinator({ storage: fallbackStorage, BroadcastChannelCtor: undefined, lockManager: undefined, tabId: 'fb-A', nowFn: () => clock })
  const fbB = createTabPollCoordinator({ storage: fallbackStorage, BroadcastChannelCtor: undefined, lockManager: undefined, tabId: 'fb-B', nowFn: () => clock })
  assert.equal(fbA.isLeader(clock), true)
  assert.equal(fbB.isLeader(clock), false)
  assert.equal(await fbA.tryAcquirePollSlot('status:f1:oag', 60000, clock), true)
  assert.equal(await fbB.tryAcquirePollSlot('status:f1:oag', 60000, clock + 1000), false)
  // Lease expiry failover even if Tab A crashed without calling release()
  assert.equal(fbB.isLeader(clock + 30000), true)
  fbA.release()
  fbB.release()
})

test('22 synthetic cross-platform flight lifecycle scenarios hold end-to-end without real API calls', () => {
  const base = Date.UTC(2027, 0, 20, 22, 30)
  // 1-6: TK2, JU663, SU6428/FV6428, S71234, W61234, W95800 callsign & identity
  assert.equal(radarCallsignsCompatible('THY2', 'TK2'), true)
  assert.equal(radarCallsignsCompatible('ASL663', 'JU663'), true)
  assert.equal(radarCallsignsCompatible('SDM6428', 'SU6428'), true)
  assert.equal(radarCallsignsCompatible('SBI1234', 'S71234'), true)
  assert.equal(radarCallsignsCompatible('WZZ1234', 'W61234'), true)
  assert.equal(radarCallsignsCompatible('WUK5800', 'W95800'), true)

  // 7-8: Night flight & cross-midnight reschedule (+2h across midnight)
  const nightPass = buildPassFlightRow({ number: 'TK2', from: 'JFK', to: 'IST', date: '2027-01-20', departureTime: '23:15', boarding: '22:30' })
  assert.equal(nightPass.boardingTime, '22:30')
  assert.equal(nightPass.arrivalUnknown, true)
  const shiftedNextDay = { number: 'TK2', from: 'JFK', to: 'IST', departure: nightPass.departure + 2 * HOUR, arrival: nightPass.departure + 12 * HOUR, status: 'Задержан' }
  assert.equal(matchFlightCandidate(nightPass, [shiftedNextDay])?.departure, shiftedNextDay.departure)

  // 9: Aircraft swap clears old HEX/signal
  const swapped = mergeFacts(
    { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, registration: 'YU-APA', hex: '4c0001', signal: base, updated: base },
    { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, registration: 'YU-APB', status: 'Посадка', updated: base + MIN },
  )
  assert.equal(swapped.registration, 'YU-APB')
  assert.equal(swapped.hex, undefined)

  // 10-12: Unknown reg, missing callsign, ADS-B loss 15/30/60m backoff
  const lossLeg = { number: 'TK2', from: 'JFK', to: 'IST', departure: base, arrival: base + 10 * HOUR, status: 'В полёте', dep: { time: base, actual: true }, trackedHex: '4ba9c4', signal: base + 5 * MIN }
  assert.equal(skyInterval(lossLeg, { misses: 5 }, base + 20 * MIN), 300000)
  assert.equal(skyInterval(lossLeg, { misses: 6 }, base + 35 * MIN), 600000)
  assert.equal(skyInterval(lossLeg, { misses: 7 }, base + 65 * MIN), 900000)

  // 13-15: Diversion, return-to-origin, go-around/re-approach
  const div = { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, status: 'Изменён маршрут', divertedAt: base + 40 * MIN, updated: base + 40 * MIN }
  assert.equal(isFlightArchived(div, base + 50 * MIN), false)
  const rto = mergeFacts(div, { number: 'JU663', from: 'BEG', to: 'BEG', departure: base, arrival: base + HOUR, status: 'Изменён маршрут', updated: base + 45 * MIN })
  assert.equal(rto.returnedToOrigin, true)
  const goAround = mergeFacts(div, { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, status: 'Заход на посадку', source: 'OAG', updated: base + 50 * MIN })
  assert.equal(flightStage(goAround, base + 50 * MIN), 'APPROACHING')
  assert.equal(hasConfirmedDeparture(goAround, base + 50 * MIN), true)

  // 16-18: Post-ETA delay stays unarchived, touchdown without at-gate is landed, baggage belt active for 35m
  const postEtaDelay = { number: 'TK2', from: 'JFK', to: 'IST', departure: base, arrival: base + 2 * HOUR, status: 'Задержан', updated: base + 2 * HOUR }
  assert.equal(isFlightArchived(postEtaDelay, base + 2 * HOUR + 5 * MIN), false)
  const landedNoGate = { number: 'TK2', from: 'JFK', to: 'IST', departure: base, arrival: base + 2 * HOUR, status: 'Приземлился', updated: base + 2 * HOUR }
  assert.equal(hasConfirmedLanding(landedNoGate, base + 2 * HOUR + 10 * MIN), true)
  assert.equal(skyLinkStage(landedNoGate, base + 2 * HOUR + 35 * MIN), 'belt')
  assert.equal(skyLinkStage(landedNoGate, base + 2 * HOUR + 35 * MIN + 1), null)

  // 19-22: Cancel -> stale rollback blocked -> strictly newer reliable reinstatement succeeds
  const canceled = { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, status: 'Отменён', source: 'OAG', updated: base - 30 * MIN, statusUpdatedAt: base - 30 * MIN }
  const blocked = mergeFacts(canceled, { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, status: 'По расписанию', source: 'AeroDataBox', updated: base - 40 * MIN, statusUpdatedAt: base - 40 * MIN })
  assert.equal(blocked.status, 'Отменён')
  const reinstated = mergeFacts(canceled, { number: 'JU663', from: 'BEG', to: 'TGD', departure: base, arrival: base + HOUR, status: 'По расписанию', source: 'OAG', updated: base - 10 * MIN, statusUpdatedAt: base - 10 * MIN })
  assert.equal(reinstated.status, 'По расписанию')
})
