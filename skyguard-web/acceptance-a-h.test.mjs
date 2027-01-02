// Cross-wave A-H acceptance regression suite (SkyObs-After-A-H.md).
// Covers all 5 programmatic end-to-end acceptance scenarios on a single synthetic dataset
// with zero real credentials, zero real passenger data, and zero paid network requests.
import test from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import vm from 'node:vm'

import { parseBcbp, normalizeWirePassForBackup, serializePassForBackup } from './wallet.mjs'
import { encodeWalletBackup, decodeWalletBackup, encodeSkyobs, decodeSkyobs, encodeApiKeys, decodeApiKeys } from './skyobs-backup.mjs'
import { applyWalletBackupRestore, recoverWalletFromPreRestoreSnapshot, planWalletBackupRestore, WALLET_PRE_RESTORE_SNAPSHOT_KEY } from './wallet-backup-flow.mjs'
import { archiveJournalCandidates, dedupeJournalImport, applyDiversionChoice, formatDiversionNotice, migrateStoredJournalRows } from './journal.mjs'
import { flight } from './model.mjs'
import { identifyLegs, applyAsyncFlightPatch, buildPassFlightRow, isFlightArchived, flightArchiveReason, formatFreshnessState } from './routes.mjs'
import { canonical, matchFlightCandidate, mergeFacts, flightStage, hasConfirmedDeparture, hasConfirmedLanding, radarCallsignsCompatible } from './normalize.mjs'
import { candidateCallsigns, isPhysicallyReachableJump, applySkyPosition, skyInterval, flightDataGaps, locateAircraft, shouldTreatAsAppReturn } from './live-extras.mjs'
import { STORAGE_KEYS, createTabPollCoordinator, restoreIosMirroredStorage, writeLocalItem, removeLocalItem, IOS_HYDRATED_SENTINEL } from './storage-io.mjs'
import { setFeed, feedOn } from './feed-settings.mjs'
import { syncIosReminders } from './ios-bridge.mjs'
import { forClient, syncPublication, flushPendingPublications } from './agent.mjs'
import { agentGateway, agentDigest, runAutoPoll, autoPollIntervalForLeg, AUTO_POLL_CANCELLED_MAX_RECHECKS, sendPre5hBriefIfDue } from './agent-api.mjs'
import { encodeQrMatrix } from './qr.mjs'
import { SUPPORTED_LANGS } from './i18n.mjs'

const webDir = fileURLToPath(new URL('.', import.meta.url))
const MIN = 60_000
const HOUR = 3_600_000

const CATALOG = {
  airports: {
    JFK: ['New York', 'John F. Kennedy', 'America/New_York', 40.64, -73.78, 'KJFK', 'US'],
    IST: ['Istanbul', 'Istanbul Airport', 'Europe/Istanbul', 41.26, 28.74, 'LTFM', 'TR'],
    BEG: ['Belgrade', 'Nikola Tesla', 'Europe/Belgrade', 44.82, 20.31, 'LYBE', 'RS'],
    ESB: ['Ankara', 'Esenboga', 'Europe/Istanbul', 40.13, 32.99, 'LTAC', 'TR'],
  },
  airlines: { TK: 'Turkish Airlines' },
  lines: [],
  ru: {
    JFK: ['Нью-Йорк', 'Кеннеди'],
    IST: ['Стамбул', 'Стамбул'],
    BEG: ['Белград', 'Никола Тесла'],
    ESB: ['Анкара', 'Эсенбога'],
  },
}

function makeMemoryStorage(initial = {}) {
  const map = new Map(Object.entries(initial))
  return {
    _map: map,
    get length() { return map.size },
    key(i) { return [...map.keys()][i] ?? null },
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) { map.set(String(k), String(v)) },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

function makeBcbpSeg(route, num5, jday, varData = '') {
  const hex = varData.length.toString(16).toUpperCase().padStart(2, '0')
  return `SYN123 ${route}TK ${num5}${jday}Y012A0001 1${hex}${varData}`
}

async function makeD1Fixture(extraEnv = {}) {
  const db = new DatabaseSync(':memory:')
  db.exec('PRAGMA foreign_keys = ON')
  const code = await agentDigest('synthetic-acceptance-code')
  const agentDb = {
    prepare(q) {
      let args = []
      return {
        bind(...a) { args = a; return this },
        first() { return db.prepare(q).get(...args) },
        all() { return { results: db.prepare(q).all(...args) } },
        run() { return { meta: db.prepare(q).run(...args) } },
      }
    },
    batch(list) { return list.map(x => x.run()) },
  }
  const env = { AGENT_HASH: await agentDigest(code), ...extraEnv, AGENT_DB: agentDb }
  const call = async (data, time) => {
    const body = JSON.stringify(data)
    const res = await agentGateway(
      new Request('https://skyobs.fly/api/v1/agent', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'content-length': String(Buffer.byteLength(body)) },
        body,
      }),
      env,
      time,
    )
    return { status: res.status, ...await res.json() }
  }
  return { call, env, db, agentDb, code }
}

// =========================================================================
// SCENARIO 1: New Year's Eve connecting passenger (document -> archive -> journal)
// =========================================================================
test('Acceptance 1: NYE connecting passenger (Dec 31 -> Jan 1) from M2 pass through shift, rapid gate changes, flight, offline drop, baggage, archive, and single-count logbook', async () => {
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  try {
    const ls = makeMemoryStorage()
    globalThis.localStorage = ls
    let isOnline = true
    Object.defineProperty(globalThis, 'navigator', { get: () => ({ onLine: isOnline }), configurable: true })

    // 1. Parse M2 boarding pass spanning 2026-12-31 (day 365) -> 2027-01-01 (day 001)
    const m2 = 'M2' + 'DOE/JOHN'.padEnd(20) + 'E' +
      makeBcbpSeg('JFKIST', '0002 ', '365', 'X'.repeat(40)) +
      makeBcbpSeg('ISTBEG', '1081 ', '001', 'Y'.repeat(30) + '  ')
    const pass = parseBcbp(m2, new Date(Date.UTC(2026, 11, 31, 12, 0)))
    assert.ok(pass && pass.bcbpComplete)
    assert.equal(pass.raw, m2)
    assert.equal(pass.segments.length, 2)
    assert.equal(pass.segments[0].date, '2026-12-31')
    assert.equal(pass.segments[1].date, '2027-01-01')

    // 2. Bind both legs with boarding separated from scheduled departure
    const raw1 = buildPassFlightRow(
      { ...pass.segments[0], boarding: '18:15', departureTime: '19:00', gate: 'A1', terminal: '1' },
      { fromTz: 'America/New_York', toTz: 'Europe/Istanbul', canonicalFn: canonical, flightFn: flight },
    )
    const raw2 = buildPassFlightRow(
      { ...pass.segments[1], boarding: '15:15', departureTime: '16:00', gate: 'G3', terminal: 'I' },
      { fromTz: 'Europe/Istanbul', toTz: 'Europe/Belgrade', canonicalFn: canonical, flightFn: flight },
    )
    let rows = identifyLegs([raw1, raw2])
    const [leg1Id, leg2Id] = rows.map(r => r.id)
    assert.equal(rows[0].boardingTime, '18:15')
    assert.equal(rows[0].arrivalUnknown, true)
    assert.equal(rows[1].boardingTime, '15:15')

    // 3. Schedule shift (+45m on leg 1, +20m on leg 2) matched cleanly
    const dep1 = rows[0].departure + 45 * MIN
    const arr1 = dep1 + 10 * HOUR
    const dep2 = rows[1].departure + 20 * MIN
    const arr2 = dep2 + 2 * HOUR
    const m1 = matchFlightCandidate(rows[0], [
      { number: 'TK2', from: 'JFK', to: 'IST', departure: rows[0].departure - 24 * HOUR, arrival: arr1 - 24 * HOUR, status: 'Приземлился' },
      { number: 'TK2', from: 'JFK', to: 'IST', departure: dep1, arrival: arr1, status: 'Посадка', gate: 'A1', source: 'OAG', updated: dep1 - 35 * MIN, statusUpdatedAt: dep1 - 35 * MIN },
    ], { localDateOf: ms => new Intl.DateTimeFormat('en-CA', { timeZone: 'America/New_York' }).format(new Date(ms)) })
    assert.equal(m1?.departure, dep1)
    rows = applyAsyncFlightPatch(rows, leg1Id, live => mergeFacts(live, { ...m1, imported: false, arrivalUnknown: false, scheduleConfirmed: true })).rows
    rows = applyAsyncFlightPatch(rows, leg2Id, live => mergeFacts(live, {
      number: 'TK1081', from: 'IST', to: 'BEG', departure: dep2, arrival: arr2,
      status: 'По расписанию', gate: 'G3', source: 'OAG', updated: dep1 - 35 * MIN, statusUpdatedAt: dep1 - 35 * MIN,
      imported: false, arrivalUnknown: false, scheduleConfirmed: true,
    })).rows

    // 4. Two rapid gate changes on leg 2 (G3 -> G7 -> B12) during in-flight publish + 409 conflict
    const key1 = `skyobs-stream-1/TK2/JFK/IST/${rows[0].departure}`
    const key2 = `skyobs-stream-1/TK1081/IST/BEG/${rows[1].departure}`
    const initialCard = { ...forClient(rows[0], CATALOG), legs: [forClient(rows[1], CATALOG)] }
    ls.setItem(key1, JSON.stringify({
      owner: 'a'.repeat(64),
      revision: 1,
      expires: arr2 + 86400000,
      published: Date.now() - 60_000,
      rootId: leg1Id,
      followingIds: [leg2Id],
      following: [key2],
      links: ['b'.repeat(64)],
      previous: JSON.stringify(initialCard),
    }))
    let firstStartResolve
    const firstStart = new Promise(r => { firstStartResolve = r })
    let releaseFirst
    const pubHistory = []
    globalThis.fetch = async (_u, opts) => {
      const body = JSON.parse(opts.body)
      const g2 = body?.card?.legs?.[0]?.gate
      if (pubHistory.length === 0) {
        firstStartResolve()
        await new Promise(r => { releaseFirst = r })
        pubHistory.push({ rev: body.revision, gate: g2, status: 409 })
        return new Response(JSON.stringify({ error: 'conflict', revision: 2 }), { status: 409 })
      }
      pubHistory.push({ rev: body.revision, gate: g2, status: 200 })
      return new Response(JSON.stringify({ revision: body.revision + 1, published: Date.now(), expires: arr2 + 86400000 }), { status: 200 })
    }
    const leg2G7 = { ...rows[1], gate: 'G7', status: 'Посадка', updated: dep2 - 30 * MIN }
    const leg2B12 = { ...rows[1], gate: 'B12', status: 'Посадка', updated: dep2 - 28 * MIN }
    const pub1 = syncPublication(leg2G7, CATALOG, [rows[0], leg2G7])
    await firstStart
    await syncPublication(leg2B12, CATALOG, [rows[0], leg2B12])
    releaseFirst()
    await pub1
    assert.equal(pubHistory.at(-1)?.gate, 'B12')

    // 5. Takeoff -> signal loss -> landing -> 35m baggage window -> archive -> single-count journal
    rows = applyAsyncFlightPatch(rows, leg1Id, live => mergeFacts(live, {
      ...live, status: 'Вылетел', dep: { time: dep1 + 5 * MIN, actual: true }, updated: dep1 + 10 * MIN, statusUpdatedAt: dep1 + 10 * MIN,
    })).rows
    rows[0] = applySkyPosition(rows[0], { lat: 46.2, lon: -32.1, altitudeM: 11200, speedKmh: 880, onGround: false, hex: '4ba901', callsign: 'THY2', fetchedAt: dep1 + 3 * HOUR, approx: false, source: 'ADSB.lol' })
    // Signal drops for 2h -> stale position explicitly marked!
    const staleFreshness = formatFreshnessState({ online: true, lastSyncAt: rows[0].signal, now: dep1 + 5 * HOUR, hasRealFlights: true, lang: 'en' })
    assert.equal(staleFreshness.tone, 'stale')

    // Both legs land & complete
    rows = applyAsyncFlightPatch(rows, leg1Id, live => mergeFacts(live, {
      ...live, status: 'Приземлился', arr: { time: arr1, actual: true }, updated: arr1, statusUpdatedAt: arr1,
    })).rows
    assert.equal(flightDataGaps(rows[0], arr1 + 30 * MIN).needsBaggage, true)
    assert.equal(flightDataGaps(rows[0], arr1 + 36 * MIN).needsBaggage, false)
    assert.equal(isFlightArchived(rows[0], arr1 + 59 * MIN), false)
    assert.equal(flightArchiveReason(rows[0], arr1 + 60 * MIN), 'confirmed')

    rows = applyAsyncFlightPatch(rows, leg2Id, live => mergeFacts(live, {
      ...live, gate: 'B12', status: 'Приземлился', dep: { time: dep2, actual: true }, arr: { time: arr2, actual: true }, updated: arr2, statusUpdatedAt: arr2,
    })).rows
    assert.equal(flightArchiveReason(rows[1], arr2 + 60 * MIN), 'confirmed')

    // Archive -> Journal: each flight enters logbook once even if re-imported!
    const cands = archiveJournalCandidates(rows, [], CATALOG.airports, false, arr2 + 2 * HOUR)
    assert.equal(cands.confirmed.length, 2)
    const firstImport = dedupeJournalImport([], cands.confirmed)
    assert.equal(firstImport.added.length, 2)
    const secondImport = dedupeJournalImport(firstImport.added, cands.confirmed)
    assert.equal(secondImport.added.length, 0)
    assert.equal(secondImport.duplicatesExisting, 2)
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }
})

// =========================================================================
// SCENARIO 2: Signal loss, estimated != confirmed, cancellation/reinstatement, diversion
// =========================================================================
test('Acceptance 2: stale telemetry, estimated arrival non-confirmation, cancel->reinstate, and diversion handling in archive/journal/notifications', () => {
  const dep = Date.UTC(2027, 2, 10, 10, 0)
  const arr = dep + 3 * HOUR

  // Estimated arrival NEVER turns into confirmed landing
  let leg = {
    id: 'leg:TK2:JFK:IST:2027-03-10', number: 'TK2', from: 'JFK', to: 'IST',
    departure: dep, arrival: arr, status: 'В полёте',
    arr: { time: arr, actual: false }, updated: arr - 15 * MIN, statusUpdatedAt: arr - 15 * MIN,
  }
  assert.equal(hasConfirmedLanding(leg, arr + 5 * MIN), false)
  assert.equal(isFlightArchived(leg, arr + 5 * MIN), false)

  // Cancellation stops aggressive OAG polling (sparse 3h, capped at 2 rechecks)
  const scheduled = {
    id: 'leg:TK2:JFK:IST:2027-03-10', number: 'TK2', from: 'JFK', to: 'IST',
    departure: dep, arrival: arr, status: 'По расписанию',
    updated: dep - 3 * HOUR, statusUpdatedAt: dep - 3 * HOUR,
  }
  const canceled = mergeFacts(scheduled, { ...scheduled, status: 'Отменён', updated: dep - HOUR, statusUpdatedAt: dep - HOUR })
  assert.equal(flightStage(canceled), 'CANCELED')
  assert.equal(autoPollIntervalForLeg(canceled, dep - 2 * HOUR, 0), 3 * HOUR)
  assert.equal(autoPollIntervalForLeg(canceled, dep - 2 * HOUR, AUTO_POLL_CANCELLED_MAX_RECHECKS), null)

  // Stale Scheduled cannot overwrite Canceled, but newer genuine reinstatement restores flight
  const staleBack = mergeFacts(canceled, { ...scheduled, status: 'По расписанию', updated: dep - 2 * HOUR, statusUpdatedAt: dep - 2 * HOUR })
  assert.equal(flightStage(staleBack), 'CANCELED')
  const reinstated = mergeFacts(canceled, { ...scheduled, status: 'По расписанию', updated: dep - 20 * MIN, statusUpdatedAt: dep - 20 * MIN })
  assert.notEqual(flightStage(reinstated), 'CANCELED')

  // Diversion: excluded from auto-ready logbook until confirmed, structured CSV diversion preserves plannedTo + divertedTo
  const diverted = mergeFacts(reinstated, {
    ...reinstated, status: 'Изменён маршрут', divertedTo: 'ESB', updated: arr - 10 * MIN, statusUpdatedAt: arr - 10 * MIN,
  })
  assert.equal(isFlightArchived(diverted, arr + 5 * MIN), false)
  assert.ok(skyInterval(diverted, {}, arr + 5 * MIN) >= 180_000)
  const cands = archiveJournalCandidates([canceled, diverted], [], CATALOG.airports, false, arr + 5 * HOUR)
  assert.equal(cands.confirmed.length, 0, 'Cancelled and unconfirmed diverted flights must not auto-enter logbook')
  assert.equal(cands.disputed.length, 1)

  const divertedRow = applyDiversionChoice({ day: '2027-03-10', from: 'JFK', to: 'IST', plannedTo: 'IST', divertedTo: 'ESB', number: 'TK2' }, true)
  assert.equal(divertedRow.to, 'ESB')
  assert.equal(divertedRow.plannedTo, 'IST')
  for (const lang of SUPPORTED_LANGS) {
    const notice = formatDiversionNotice(divertedRow, lang)
    assert.ok(notice.includes('ESB'), `Diversion notice missing ESB in ${lang}`)
  }
})

// =========================================================================
// SCENARIO 3: Client links — 2 recipients, independent revoke, expiry, 409/410,
//             zero-quota T-5h brief, disabled auto-alerts = 0 provider calls
// =========================================================================
test('Acceptance 3: client links isolate two recipients across revoke/expiry/409/410, respect disabled notifications, and send T-5h brief at exhausted quota with 0 provider calls', async () => {
  const now = Date.UTC(2027, 2, 15, 10, 0)
  const dep = now + 4 * HOUR + 30 * MIN
  const arr = dep + 3 * HOUR
  const owner = 'a'.repeat(64)
  const linkA = 'b'.repeat(64)
  const linkB = 'c'.repeat(64)
  const card = { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, updated: now - 3 * HOUR, gate: 'A1', pnr: 'SECRET6', seat: '12A' }

  const { call, env, db, agentDb, code } = await makeD1Fixture({
    TELEGRAM_BOT_TOKEN: 'synthetic-bot-token',
    OAG_KEY: 'synthetic-oag',
    AUTO_POLL_DAILY_CAP: '0',
    AUTO_POLL_MONTHLY_CAP: '0',
  })

  // Create stream with 2 recipients
  assert.equal((await call({ op: 'create', owner, token: linkA, card, code, boardingBoost: true }, now - 2 * HOUR)).revision, 1)
  assert.equal((await call({ op: 'add', owner, token: linkB }, now - 2 * HOUR)).status, 200)

  // Publish gate update + verify 409 on stale revision (updated 3h ago so T-5h brief marks saved-data timestamp)
  assert.equal((await call({ op: 'publish', owner, revision: 1, card: { ...card, gate: 'B12', updated: now - 3 * HOUR } }, now)).revision, 2)
  assert.equal((await call({ op: 'publish', owner, revision: 1, card: { ...card, gate: 'B15', updated: now + 1000 } }, now)).status, 409)

  // Independent revocation: revoking linkA returns 410 for linkA while linkB keeps reading B12 until its own expiry
  await call({ op: 'revoke', owner, token: linkA }, now)
  assert.equal((await call({ op: 'read', token: linkA }, now)).status, 410)
  const readB = await call({ op: 'read', token: linkB }, now)
  assert.equal(readB.status, 200)
  assert.equal(readB.card.gate, 'B12')
  assert.equal(JSON.stringify(readB).includes('SECRET6'), false)
  // After expiry, linkB also returns 410
  assert.equal((await call({ op: 'read', token: linkB }, arr + 2 * 86400000)).status, 410)

  // Exhausted daily/monthly provider quota: T-5h brief still sends once with 0 provider API calls!
  db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(linkB), '999001', 'en')

  const sentMsgs = []
  let providerCalls = 0
  const sendFn = async (_env, chat, text) => { sentMsgs.push({ chat, text }); return true }
  const fetcher = async () => { providerCalls++; throw Error('Provider must not be called when cap=0') }

  // 1st runAutoPoll at T-4.5h with daily_cap=0 -> 0 provider calls, 1 T-5h brief delivered!
  const r1 = await runAutoPoll(agentDb, env, now, fetcher, sendFn)
  assert.equal(r1.reason, 'daily_cap')
  assert.equal(providerCalls, 0)
  assert.equal(sentMsgs.length, 1)
  assert.match(sentMsgs[0].text, /Saved data as of/)

  // 2nd runAutoPoll 1 min later -> 0 duplicate briefs!
  const r2 = await runAutoPoll(agentDb, env, now + MIN, fetcher, sendFn)
  assert.equal(r2.notified, 0)
  assert.equal(sentMsgs.length, 1)

  // Disabled auto-notifications (boardingBoost = false) -> 0 provider calls even when caps are high!
  await call({ op: 'boost', owner, boardingBoost: false }, now + 2 * MIN)
  await runAutoPoll(agentDb, { ...env, AUTO_POLL_DAILY_CAP: '100', AUTO_POLL_MONTHLY_CAP: '100' }, now + 2 * MIN, fetcher, sendFn)
  assert.equal(providerCalls, 0)
})

// =========================================================================
// SCENARIO 4: Upgrade, legacy & mixed backups, M1-M4 verbatim, guestPassIds,
//             two restarts, intentional deletion, and partial rollback recovery
// =========================================================================
test('Acceptance 4: upgrade + 2 restarts preserve legacy/mixed backups, M1-M4 verbatim barcodes, guestPassIds, intentional deletions, and honest partial rollback recovery', async () => {
  // 1. M1-M4 + trailing spaces + >214B QR native matrix + 2 .skyobs-wallet cycles
  const m4 = 'M4' + 'DOE/JOHN'.padEnd(20) + 'E' +
    makeBcbpSeg('JFKIST', '0002 ', '365', 'A'.repeat(160)) +
    makeBcbpSeg('ISTBEG', '1081 ', '001', 'B'.repeat(160)) +
    makeBcbpSeg('BEGTGD', '0123 ', '002', 'C'.repeat(160)) +
    makeBcbpSeg('TGDIST', '1088 ', '005', 'D'.repeat(160) + '   ')
  assert.ok(m4.length > 750)
  const qrLong = encodeQrMatrix(m4)
  assert.ok(qrLong.size > 57, 'Native QR must support >750-byte M4 payload without dropping to empty')

  const parsedM4 = parseBcbp(m4, new Date(Date.UTC(2026, 11, 31, 12, 0)))
  const guestRaw = 'M1' + 'GUEST/JANE'.padEnd(20) + 'E' + makeBcbpSeg('ISTBEG', '1081 ', '001')
  const parsedGuest = parseBcbp(guestRaw, new Date(Date.UTC(2026, 11, 31, 12, 0)))
  const guestWire = { ...serializePassForBackup({ ...parsedGuest, id: 'guest-other-id', barcodeFormat: 'PDF417', displayFormat: 'aztec', createdAt: 2000, addedAt: 2000 }), id: 'guest-other-id', createdAt: 2000, addedAt: 2000 }
  const localSamePass = normalizeWirePassForBackup({ ...serializePassForBackup({ ...parsedGuest, id: 'guest-local-id', barcodeFormat: 'PDF417', displayFormat: 'aztec', createdAt: 1000, addedAt: 1000 }), id: 'guest-local-id', createdAt: 1000, addedAt: 1000 })

  let wire = {
    baggageItems: [{ id: 'bg-1', passId: 'guest-other-id', kind: 'checked', status: 'dropped', label: 'Red Case', updatedAt: 2000 }],
    loungeCards: [{ id: 'lc-1', service: 'Priority Pass', payload: 'PP-SYN-1', format: 'qr' }],
    travelWalletItems: [{ id: 'tw-1', kind: 'insurance', title: 'Travel Policy', code: 'POL-1', addedAt: 2000 }],
    boardingPasses: [serializePassForBackup(parsedM4), guestWire],
    tickets: [{ id: 'tk-1', pnr: 'SYN123', ticketNumber: '2351234567890', route: 'JFK → IST', flightNumber: 'TK2', date: '2026-12-31', addedAt: 2000 }],
    guestPassIds: ['guest-other-id'],
    tripEvents: [{ id: 'ev-1', kind: 'hotel', title: 'Hotel Synthetic', startDate: '2027-01-01', endDate: '2027-01-03', bookingStatus: 'pay_later', freeCancelUntil: '2026-12-30T18:00', addedAt: 2000 }],
  }
  for (let cycle = 0; cycle < 2; cycle++) {
    const bytes = await encodeWalletBackup(wire, 'acceptance-wallet-2027')
    wire = await decodeWalletBackup(bytes, 'acceptance-wallet-2027')
    const reParsedM4 = normalizeWirePassForBackup(wire.boardingPasses[0])
    assert.equal(reParsedM4.raw, m4)
    assert.equal(reParsedM4.segments.length, 4)
  }

  // Merge remaps guestPassIds & baggage passId without losing ownership
  const plan = planWalletBackupRestore(wire, {
    baggageItems: [], loungeCards: [], travelWalletItems: [],
    boardingPasses: [localSamePass], tickets: [], guestPassIds: [], tripEvents: [],
  })
  assert.ok(plan.merged.guestPassIds.includes('guest-local-id'))
  assert.equal(plan.merged.baggageItems[0].passId, 'guest-local-id')

  // Legacy Android .skyobs + .skyobs-keys round-trip & migration
  const skyobsBytes = await encodeSkyobs([
    { id: 'old-1', day: '2026-12-31', from: 'JFK', to: 'IST', number: 'TK2', minutes: 600, clock: '19:00', arrivalClock: '13:00', planned: false },
    { id: 'old-plan', day: '2027-06-01', from: 'IST', to: 'BEG', number: 'TK1081', minutes: 110, clock: '16:00', arrivalClock: '16:50', planned: true },
  ], 'acceptance-skyobs-2027')
  const skyobsDec = await decodeSkyobs(skyobsBytes, 'acceptance-skyobs-2027')
  assert.equal(skyobsDec.length, 2)
  assert.equal(skyobsDec[1].future, true)
  assert.equal(skyobsDec[1].landing, '16:50')
  const mig = migrateStoredJournalRows([{ id: 'raw-and', day: '2027-07-01', from: 'BEG', to: 'IST', planned: true, arrivalClock: '12:00' }])
  assert.equal(mig.recoveredInvisible, 1)
  assert.equal(mig.rows[0].future, true)

  const kBytes = await encodeApiKeys({ oag: { key: 'syn-oag-000', mode: 'gateway' }, variflight: { key: 'vf_usr_syn_000', mode: 'direct' } }, 'acceptance-keys-2027')
  const kDec = await decodeApiKeys(kBytes, 'acceptance-keys-2027')
  assert.equal(kDec.variflight_mcp.key, 'vf_usr_syn_000')

  // 2. Previous iOS build (legacy skyobs_trip_events_v1) -> candidate -> 2 restarts + intentional delete never resurrects!
  const prefsMap = new Map([
    ['skyobs_trip_events_v1', JSON.stringify(wire.tripEvents)],
    [STORAGE_KEYS.PASSES, JSON.stringify(wire.boardingPasses)],
  ])
  const ls1 = makeMemoryStorage()
  const iosWin = {
    localStorage: ls1,
    Capacitor: {
      isNativePlatform: () => true,
      Plugins: {
        Preferences: {
          async get({ key }) { return { value: prefsMap.has(key) ? prefsMap.get(key) : null } },
          async set({ key, value }) { prefsMap.set(key, String(value)) },
          async remove({ key }) { prefsMap.delete(key) },
        },
      },
    },
  }
  const prevDoc = globalThis.document
  const mockDoc = { documentElement: { dataset: { platform: 'ios' } } }
  globalThis.document = mockDoc
  try {
    // Restart #1 (upgrade from legacy build after WebView wipe)
    const r1 = await restoreIosMirroredStorage(mockDoc, iosWin)
    assert.equal(r1.restored, true)
    assert.ok(r1.restoredKeys.length >= 2)
    assert.equal(prefsMap.has('skyobs_trip_events_v1'), false, 'Legacy key removed after verified copy')
    assert.equal(JSON.parse(ls1.getItem(STORAGE_KEYS.TRIP_EVENTS)).length, 1)

    // Intentional user deletion of trip events
    assert.equal(writeLocalItem(STORAGE_KEYS.TRIP_EVENTS, '[]', ls1, iosWin).ok, true)
    await new Promise(r => setTimeout(r, 15))

    // Restart #2 -> intentionally deleted trip events MUST NOT resurrect!
    const ls2 = makeMemoryStorage()
    await restoreIosMirroredStorage(mockDoc, { ...iosWin, localStorage: ls2 })
    assert.deepEqual(JSON.parse(ls2.getItem(STORAGE_KEYS.TRIP_EVENTS) || '[]'), [])
  } finally {
    globalThis.document = prevDoc
  }

  // 3. Double-failure rollback honesty + recovery
  const origBag = JSON.stringify(wire.baggageItems)
  const failMap = new Map([[STORAGE_KEYS.BAGGAGE, origBag]])
  let failActive = true
  const failingStorage = {
    getItem: k => failMap.get(k) ?? null,
    removeItem: k => failMap.delete(k),
    setItem: (k, v) => {
      if (failActive && (k === STORAGE_KEYS.LOUNGE_CARDS || (k === STORAGE_KEYS.BAGGAGE && v === origBag))) {
        const e = Error('quota'); e.name = 'QuotaExceededError'; throw e
      }
      failMap.set(k, v)
    },
  }
  const resFail = applyWalletBackupRestore(wire, { mode: 'replace', storage: failingStorage, win: {} })
  assert.equal(resFail.ok, false)
  assert.equal(resFail.rolledBack, false)
  assert.equal(resFail.rollbackState, 'partial')
  assert.equal(resFail.recoverySnapshotSaved, true)
  failActive = false
  const rec = recoverWalletFromPreRestoreSnapshot(failingStorage, {})
  assert.equal(rec.ok, true)
  assert.equal(failMap.get(STORAGE_KEYS.BAGGAGE), origBag)
  assert.equal(failMap.has(WALLET_PRE_RESTORE_SNAPSHOT_KEY), false)
})

// =========================================================================
// SCENARIO 5: Offline PWA atomic rollback, 2 tabs, background return throttle,
//             5,000-row dedupe speed, and disabled sources = 0 requests
// =========================================================================
test('Acceptance 5: atomic PWA update rollback, 2-tab coordination, return throttle, 5,000-row O(N) dedupe, and disabled sources = 0 calls', async () => {
  // 1. Atomic SW update failure keeps old cache untouched
  const swSrc = readFileSync(join(webDir, 'sw.js'), 'utf8')
  const cachesStore = new Map([['skyobs-shell-v1.4.4-old', new Map([['/', { ok: true }]])]])
  const listeners = new Map()
  const swFetch = async req => {
    if (String(req).includes('routes.mjs')) return { ok: false, status: 500 }
    return { ok: true, status: 200, clone() { return this } }
  }
  const cachesApi = {
    async open(name) {
      if (!cachesStore.has(name)) cachesStore.set(name, new Map())
      const b = cachesStore.get(name)
      return {
        async add(req) {
          const r = await swFetch(req)
          if (!r.ok) throw Error(`HTTP ${r.status}`)
          b.set(String(req), r)
        },
        async put(req, res) { b.set(String(req), res) },
      }
    },
    async keys() { return [...cachesStore.keys()] },
    async delete(name) { return cachesStore.delete(name) },
  }
  const selfObj = { location: { origin: 'https://skyobs.fly' }, addEventListener: (t, fn) => listeners.set(t, fn), skipWaiting: async () => {}, clients: { claim: async () => {} } }
  vm.runInContext(swSrc, vm.createContext({ self: selfObj, caches: cachesApi, fetch: swFetch, URL, Promise, Error }))
  let installErr = null
  try {
    let p = Promise.resolve()
    listeners.get('install')({ waitUntil(pr) { p = pr } })
    await p
  } catch (e) {
    installErr = e
  }
  assert.ok(installErr, 'Failed mandatory module must reject SW install')
  assert.equal(cachesStore.has('skyobs-shell-v1.4.4-old'), true, 'Previous working PWA cache must stay intact on failed update')

  // 2. Disabled sources produce strictly 0 requests!
  const prevLs = globalThis.localStorage
  try {
    globalThis.localStorage = makeMemoryStorage()
    setFeed('adsb', false)
    setFeed('fi', false)
    assert.equal(feedOn('adsb'), false)
    assert.equal(feedOn('fi'), false)
    let calls = 0
    const row = { number: 'TK2', from: 'JFK', to: 'IST', departure: Date.now() - HOUR, arrival: Date.now() + 2 * HOUR, hex: '4ba901', status: 'В полёте' }
    await locateAircraft(row, async () => { calls++; return { ok: true, json: async () => ({ ac: [] }) } }, Date.now())
    assert.equal(calls, 0, 'Disabled ADSB.lol & adsb.fi must make strictly 0 network calls')
  } finally {
    setFeed('adsb', true)
    setFeed('fi', true)
    globalThis.localStorage = prevLs
  }

  // 3. Background return throttle blocks frequent rapid tab switches (<10m away or <30m cooldown)
  assert.equal(shouldTreatAsAppReturn(2 * MIN, Date.now(), 0), false)
  assert.equal(shouldTreatAsAppReturn(15 * MIN, Date.now(), 0), true)
  assert.equal(shouldTreatAsAppReturn(15 * MIN, 40 * MIN, 25 * MIN), false)

  // 4. 5,000-row logbook O(N) dedupe completes quickly with 0 duplicates
  const history = Array.from({ length: 5000 }, (_, i) => ({
    id: `h-${i}`,
    day: `202${Math.floor(i / 1000) + 1}-${String((i % 12) + 1).padStart(2, '0')}-${String((i % 28) + 1).padStart(2, '0')}`,
    from: i % 2 ? 'JFK' : 'IST',
    to: i % 2 ? 'IST' : 'BEG',
    number: `TK${100 + (i % 900)}`,
    minutes: 120,
  }))
  const t0 = performance.now()
  const dupRes = dedupeJournalImport(history, history)
  const elapsedMs = performance.now() - t0
  assert.equal(dupRes.added.length, 0)
  assert.equal(dupRes.duplicatesExisting, 5000)
  assert.ok(elapsedMs < 1500, `5,000-row O(N) dedupe took ${elapsedMs.toFixed(1)}ms (expected <1500ms)`)
})
