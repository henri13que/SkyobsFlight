import test from 'node:test'
import assert from 'node:assert/strict'
import {
  flightStage,
  hasConfirmedDeparture,
  hasConfirmedLanding,
  hasDivertedFlightCompleted,
  mergeFacts,
  parseFlights,
} from './normalize.mjs'
import { flightArchiveReason, isFlightArchived } from './routes.mjs'
import { skyLinkStage } from './api-client.mjs'
import { flightDataGaps, skyInterval, statusPauseMs } from './live-extras.mjs'

const MIN = 60000
const HOUR = 3600000

test('A-04: Web archive classifier protects active, approaching, delayed, diverted and fresh-radar flights past ETA', () => {
  const dep = Date.UTC(2027, 0, 10, 10, 0)
  const arr = Date.UTC(2027, 0, 10, 12, 0)
  const oneMinPastEta = arr + MIN
  const fourHoursPastEta = arr + 4 * HOUR

  for (const status of ['В полёте', 'Заход на посадку', 'Задержан', 'Изменён маршрут']) {
    const leg = {
      number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
      status, updated: oneMinPastEta - 30000, statusUpdatedAt: oneMinPastEta - 30000,
    }
    assert.equal(isFlightArchived(leg, oneMinPastEta), false, `${status} must NOT archive 1 min past ETA`)
    assert.equal(flightArchiveReason(leg, oneMinPastEta), null)
  }

  // Fresh airborne ADS-B keeps flight active even 4h past ETA
  const airborneLate = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
    status: 'В полёте', onGround: false, altitudeM: 9200, approx: false,
    signal: fourHoursPastEta - 2 * MIN, updated: arr,
  }
  assert.equal(isFlightArchived(airborneLate, fourHoursPastEta), false)

  // Confirmed landing stays active for 59m, archives at 60m
  const landed = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
    status: 'Приземлился', arr: { time: arr, actual: true }, updated: arr,
  }
  assert.equal(isFlightArchived(landed, arr + 59 * MIN), false)
  assert.equal(flightArchiveReason(landed, arr + 60 * MIN), 'confirmed')

  // Unconfirmed stale flight archives after 3h past ETA without fresh ongoing evidence
  const unconfirmedOld = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
    status: 'По расписанию', updated: dep - HOUR,
  }
  assert.equal(isFlightArchived(unconfirmedOld, arr + 2 * HOUR + 59 * MIN), false)
  assert.equal(flightArchiveReason(unconfirmedOld, arr + 3 * HOUR), 'estimated')

  // Unknown arrival (e.g. boarding pass) does not archive 3h after departure
  const unknownArr = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: dep + 2 * HOUR,
    arrivalUnknown: true, status: 'Из посадочного · статус не проверялся', updated: dep,
  }
  assert.equal(isFlightArchived(unknownArr, dep + 6 * HOUR), false)
  assert.equal(flightArchiveReason(unknownArr, dep + 24 * HOUR), 'estimated')

  // Cancelled archives immediately
  const cancelled = { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'Отменён', updated: dep }
  assert.equal(flightArchiveReason(cancelled, dep - 5 * HOUR), 'confirmed')
})

test('A-08: Stale observations cannot overwrite Cancel, Divert, or newer gate/terminal/ETA; genuine newer reinstatement works', () => {
  const dep = Date.UTC(2027, 0, 10, 14, 0)
  const arr = Date.UTC(2027, 0, 10, 16, 0)
  const tFresh = dep - 30 * MIN
  const tStale = dep - 90 * MIN
  const tNewer = dep - 10 * MIN

  // 1) Stale Scheduled must NOT overwrite Canceled
  const canceled = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Отменён', source: 'OAG', updated: tFresh, statusUpdatedAt: tFresh,
  }
  const staleScheduled = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'По расписанию', source: 'AeroDataBox', updated: tStale, statusUpdatedAt: tStale,
  }
  const afterStaleCancel = mergeFacts(canceled, staleScheduled)
  assert.equal(afterStaleCancel.status, 'Отменён')

  // Equal-age or unreliable (Yandex / BoardingPass) Scheduled must NOT reinstate Canceled
  const equalScheduled = { ...staleScheduled, updated: tFresh, statusUpdatedAt: tFresh }
  assert.equal(mergeFacts(canceled, equalScheduled).status, 'Отменён')
  const yandexLater = { ...staleScheduled, source: 'Yandex', updated: tNewer, statusUpdatedAt: tNewer }
  assert.equal(mergeFacts(canceled, yandexLater).status, 'Отменён')

  // Strictly newer reliable live observation DOES reinstate Canceled
  const genuineReinstated = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'По расписанию', source: 'OAG', updated: tNewer, statusUpdatedAt: tNewer,
  }
  assert.equal(mergeFacts(canceled, genuineReinstated).status, 'По расписанию')

  // 2) Stale Scheduled must NOT overwrite Diverted
  const diverted = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Изменён маршрут', source: 'OAG', updated: tFresh, statusUpdatedAt: tFresh,
  }
  assert.equal(mergeFacts(diverted, staleScheduled).status, 'Изменён маршрут')
  assert.equal(mergeFacts(diverted, genuineReinstated).status, 'Изменён маршрут')

  // 3) Stale gate A1 must NOT overwrite fresher gate B12 (even on same Boarding status)
  const freshGate = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Посадка', gate: 'B12', departureTerminal: '2', checkIn: '41-44',
    dep: { time: dep + 25 * MIN, actual: false }, source: 'OAG',
    updated: tFresh, statusUpdatedAt: tFresh,
  }
  const staleGate = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Посадка', gate: 'A1', departureTerminal: '1', checkIn: '10-12',
    dep: { time: dep, actual: false }, source: 'AeroDataBox',
    updated: tStale, statusUpdatedAt: tStale,
  }
  const keptFresh = mergeFacts(freshGate, staleGate)
  assert.equal(keptFresh.gate, 'B12')
  assert.equal(keptFresh.departureTerminal, '2')
  assert.equal(keptFresh.checkIn, '41-44')
  assert.equal(keptFresh.dep.time, dep + 25 * MIN)

  // Newer gate update DOES overwrite B12 -> C3
  const newerGate = { ...staleGate, gate: 'C3', updated: tNewer, statusUpdatedAt: tNewer }
  assert.equal(mergeFacts(freshGate, newerGate).gate, 'C3')
})

test('A-09: Approaching status ("Заход на посадку") is uniformly treated as departed across all Web stages', () => {
  const dep = Date.UTC(2027, 0, 10, 10, 0)
  const arr = Date.UTC(2027, 0, 10, 12, 0)
  const now = arr - 15 * MIN
  const approaching = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
    status: 'Заход на посадку', updated: now - 60000,
  }
  assert.equal(flightStage(approaching, now), 'APPROACHING')
  assert.equal(hasConfirmedDeparture(approaching, now), true)
  assert.equal(skyLinkStage(approaching, now), 'arrival')
  const gaps = flightDataGaps(approaching, now)
  assert.equal(gaps.needsGate, false, 'Approaching flight must NOT re-request departure gate')
  assert.equal(gaps.needsLive, true, 'Approaching flight must keep ADS-B live tracking')
  assert.notEqual(statusPauseMs(approaching, now), null, 'Approaching flight must continue status monitoring')
  assert.notEqual(skyInterval(approaching, {}, now), null, 'Approaching flight must continue radar polling')
  // Even 45m past ETA (holding pattern), approaching does not terminate at 30m non-departed cutoff
  assert.notEqual(statusPauseMs(approaching, arr + 45 * MIN), null)
})

test('A-10: Baggage follow-up window is unified to 35 minutes and works after confirmed landing without arrActual', () => {
  const dep = Date.UTC(2027, 0, 10, 10, 0)
  const arr = Date.UTC(2027, 0, 10, 12, 0)
  const landedNoActual = {
    number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr,
    status: 'Приземлился', statusUpdatedAt: arr, updated: arr,
  }
  assert.equal(hasConfirmedLanding(landedNoActual, arr + 32 * MIN), true)
  assert.equal(skyLinkStage(landedNoActual, arr + 35 * MIN), 'belt')
  assert.equal(flightDataGaps(landedNoActual, arr + 35 * MIN).needsBaggage, true)
  assert.equal(skyLinkStage(landedNoActual, arr + 35 * MIN + 1), null)
  assert.equal(flightDataGaps(landedNoActual, arr + 35 * MIN + 1).needsBaggage, false)

  // Once baggage belt is known, both stop immediately
  const withBelt = { ...landedNoActual, baggage: '5B' }
  assert.equal(skyLinkStage(withBelt, arr + 10 * MIN), null)
  assert.equal(flightDataGaps(withBelt, arr + 10 * MIN).needsBaggage, false)
})

test('A-11: Diverted flights keep bounded free ADS-B, block original arrival, and handle return-to-origin / go-around / alternate landing', () => {
  const dep = Date.UTC(2027, 0, 10, 10, 0)
  const arr = Date.UTC(2027, 0, 10, 12, 0)
  const divAt = dep + 70 * MIN
  const airborneDiverted = {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Изменён маршрут', divertedAt: divAt, updated: divAt, statusUpdatedAt: divAt,
    onGround: false, altitudeM: 6500, signal: divAt + 2 * MIN,
  }

  // Active diversion: not landed at original airport, keeps bounded ADS-B, not archived
  assert.equal(hasConfirmedLanding(airborneDiverted, divAt + 5 * MIN), false)
  assert.equal(hasDivertedFlightCompleted(airborneDiverted, divAt + 5 * MIN), false)
  assert.ok(skyInterval(airborneDiverted, {}, divAt + 5 * MIN) >= 180000)
  assert.equal(isFlightArchived(airborneDiverted, divAt + 5 * MIN), false)

  // False arrival at original airport is blocked
  const falseOrigArr = mergeFacts(airborneDiverted, {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Приземлился', arr: { time: arr, actual: true }, source: 'AeroDataBox',
    updated: divAt + 10 * MIN, statusUpdatedAt: divAt + 10 * MIN,
  })
  assert.equal(falseOrigArr.status, 'Изменён маршрут')
  assert.equal(hasConfirmedLanding(falseOrigArr, arr + 10 * MIN), false)

  // Return to origin (BEG -> BEG) is parsed and tracked properly
  const rtoParsed = parseFlights([{
    carrier: { iata: 'JU' }, flightNumber: 663,
    departure: { airport: { iata: 'BEG' }, scheduledTime: { utc: new Date(dep).toISOString() } },
    arrival: { airport: { iata: 'BEG' }, scheduledTime: { utc: new Date(arr).toISOString() } },
    statusDetails: [{ irregularOperationType: 'Diversion', state: 'Diverted' }],
  }], {}, divAt + 15 * MIN)
  assert.equal(rtoParsed.length, 1)
  assert.equal(rtoParsed[0].status, 'Изменён маршрут')
  const rtoMerged = mergeFacts(airborneDiverted, rtoParsed[0])
  assert.equal(rtoMerged.to, 'BEG')
  assert.equal(rtoMerged.originalTo, 'TGD')
  assert.equal(rtoMerged.returnedToOrigin, true)

  // Re-approach (go-around -> approaching again) allowed on strictly newer observation
  const reApproach = mergeFacts(airborneDiverted, {
    number: 'JU663', from: 'BEG', to: 'TGD', departure: dep, arrival: arr,
    status: 'Заход на посадку', source: 'OAG', updated: divAt + 20 * MIN, statusUpdatedAt: divAt + 20 * MIN,
  })
  assert.equal(reApproach.status, 'Заход на посадку')

  // Alternate airport landing completes diversion and stops ADS-B
  const divertedToSof = mergeFacts(airborneDiverted, {
    number: 'JU663', from: 'BEG', to: 'SOF', departure: dep, arrival: arr,
    status: 'Изменён маршрут', source: 'OAG', updated: divAt + 12 * MIN, statusUpdatedAt: divAt + 12 * MIN,
  })
  assert.equal(divertedToSof.originalTo, 'TGD')
  assert.equal(divertedToSof.divertedTo, 'SOF')
  const landedAtSof = mergeFacts(divertedToSof, {
    number: 'JU663', from: 'BEG', to: 'SOF', departure: dep, arrival: arr,
    status: 'Приземлился', arr: { time: divAt + 40 * MIN, actual: true }, source: 'OAG',
    updated: divAt + 40 * MIN, statusUpdatedAt: divAt + 40 * MIN,
  })
  assert.equal(landedAtSof.status, 'Приземлился')
  assert.equal(landedAtSof.diversionCompleted, true)
  assert.equal(skyInterval(landedAtSof, {}, divAt + 45 * MIN), null)

  // Ground ADS-B after diversion completes diversion and stops ADS-B
  const groundedDiverted = {
    ...airborneDiverted,
    onGround: true, altitudeM: 0, signal: divAt + 35 * MIN,
  }
  assert.equal(hasDivertedFlightCompleted(groundedDiverted, divAt + 40 * MIN), true)
  assert.equal(skyInterval(groundedDiverted, {}, divAt + 40 * MIN), null)
})
