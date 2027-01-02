import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { flight } from './model.mjs'
import { identifyLegs, applyAsyncFlightPatch, buildPassFlightRow, wall, instant, connection } from './routes.mjs'
import { canonical, matchFlightCandidate, mergeFacts } from './normalize.mjs'
import { showTracking, forClient } from './agent.mjs'
import { SUPPORTED_LANGS, tr } from './i18n.mjs'

function fakeDom(tag = 'div') {
  const node = {
    tagName: tag.toUpperCase(),
    className: '',
    textContent: '',
    children: [],
    dataset: {},
    style: { setProperty() {} },
    setAttribute(k, v) { this[k] = v },
    append(...kids) { this.children.push(...kids) },
    prepend(...kids) { this.children.unshift(...kids) },
    replaceChildren(...kids) { this.children = [...kids] },
  }
  return node
}

function collectText(node, out = []) {
  if (!node) return out
  if (typeof node.textContent === 'string' && node.textContent) out.push(node.textContent)
  for (const c of node.children || []) collectText(c, out)
  return out
}

test('A-01: boarding pass row gets stable id immediately, async patch preserves concurrent telemetry and never resurrects deleted rows', () => {
  // Simulate ensureFlightsForPass() -> identifyLegs() -> save() -> async update()
  const rawPassRow = buildPassFlightRow(
    { number: 'TK2', from: 'JFK', to: 'IST', date: '2027-03-10', departureTime: '00:55', boarding: '00:10', gate: 'B14', terminal: '1' },
    { fromTz: 'America/New_York', toTz: 'Europe/Istanbul', canonicalFn: canonical, flightFn: flight },
  )
  assert.ok(rawPassRow)
  let rows = identifyLegs([rawPassRow])
  const targetId = rows[0].id
  assert.ok(targetId && targetId.startsWith('leg:TK2:JFK:IST:'))

  // Concurrent ADS-B telemetry arrives while API status request is in flight -> creates a new object reference in rows!
  rows = rows.map(r => r.id === targetId ? { ...r, lat: 41.2, lon: 28.7, signal: 1800000100000, hex: '4ba901' } : r)

  // First API response returns real TK2 flight with matching time
  const apiItem = {
    number: 'TK2', from: 'JFK', to: 'IST',
    departure: rawPassRow.departure,
    arrival: rawPassRow.departure + 10 * 3600000,
    status: 'Посадка',
    gate: 'B16',
    source: 'OAG',
    updated: 1800000050000,
  }
  const patched = applyAsyncFlightPatch(rows, targetId, live => {
    const merged = mergeFacts(live, { ...apiItem, imported: false, timeUnknown: false, arrivalUnknown: false, scheduleConfirmed: true })
    if (Number(live.signal || 0) > Number(merged.signal || 0)) {
      merged.signal = live.signal; merged.lat = live.lat; merged.lon = live.lon; merged.hex = live.hex
    }
    return merged
  })
  assert.equal(patched.found, true, 'must find row by stable id even after identifyLegs/concurrent update replaced object reference')
  assert.equal(patched.row.id, targetId)
  assert.equal(patched.row.status, 'Посадка')
  assert.equal(patched.row.gate, 'B16')
  assert.equal(patched.row.lat, 41.2, 'concurrent ADS-B latitude must be preserved')
  assert.equal(patched.row.hex, '4ba901', 'concurrent ADS-B hex must be preserved')
  assert.equal(patched.row.arrivalUnknown, false)
  assert.equal(patched.row.scheduleConfirmed, true)

  // User deletes the flight while an async request is in flight -> MUST NOT resurrect it!
  const afterDelete = []
  const deletedPatch = applyAsyncFlightPatch(afterDelete, targetId, live => ({ ...live, status: 'В полёте' }))
  assert.equal(deletedPatch.found, false)
  assert.equal(deletedPatch.rows.length, 0)

  // Regression guard: update() in app.mjs must never check object-identity rows.includes(row)
  const appSrc = readFileSync(new URL('./app.mjs', import.meta.url), 'utf8')
  assert.equal(appSrc.includes('!rows.includes(row)'), false)
})

test('A-02: boarding time 09:15 is never used as departure 10:00, fake +2h arrival is never displayed, and extra document fields survive', () => {
  // Case 1: Boarding 09:15 + Departure 10:00 (no arrivalTime)
  const withDep = buildPassFlightRow(
    { number: 'JU663', from: 'TGD', to: 'BEG', date: '2027-04-15', boarding: '09:15', departureTime: '10:00', gate: 'A3', terminal: 'T1', source: 'BoardingPass' },
    { fromTz: 'Europe/Podgorica', toTz: 'Europe/Belgrade', canonicalFn: canonical, flightFn: flight },
  )
  assert.equal(wall(withDep.departure, 'Europe/Podgorica'), '2027-04-15T10:00', 'departure must be 10:00, NOT boarding 09:15')
  assert.equal(withDep.boardingTime, '09:15')
  assert.equal(withDep.gate, 'A3')
  assert.equal(withDep.departureTerminal, 'T1')
  assert.equal(withDep.source, 'BoardingPass')
  assert.equal(withDep.documentSource, 'BoardingPass')
  assert.equal(withDep.timeUnknown, false)
  assert.equal(withDep.arrivalUnknown, true, 'missing arrivalTime must stay marked unknown instead of confirmed +2h')
  assert.equal(withDep.scheduleConfirmed, false)

  // Case 2: Only boarding 09:15 (no departureTime) -> timeUnknown MUST be true, boardingTime kept separately
  const boardingOnly = buildPassFlightRow(
    { number: 'JU663', from: 'TGD', to: 'BEG', date: '2027-04-15', boarding: '09:15', gate: 'A3' },
    { fromTz: 'Europe/Podgorica', toTz: 'Europe/Belgrade', canonicalFn: canonical, flightFn: flight },
  )
  assert.equal(boardingOnly.timeUnknown, true, 'boarding time alone must NOT be treated as scheduled departure')
  assert.equal(boardingOnly.arrivalUnknown, true)
  assert.equal(boardingOnly.boardingTime, '09:15')
  assert.equal(boardingOnly.gate, 'A3')

  // Case 3: Fake +2h arrival must NOT produce false connection warning
  const nextLeg = { number: 'JU100', from: 'BEG', to: 'CDG', departure: withDep.departure + 130 * 60000, arrival: withDep.departure + 280 * 60000 }
  assert.equal(connection(withDep, nextLeg, {}, true), '', 'arrivalUnknown flight must not fabricate connection intervals')

  // Case 4: Rendering showTracking hides fake +2h arrival (12:00) and displays boardingTime separately + "From document"
  const origDoc = globalThis.document
  globalThis.document = { createElement: fakeDom }
  try {
    const catalog = {
      airports: {
        TGD: ['Podgorica', 'Podgorica', 'Europe/Podgorica', 42.3594, 19.2519, 'ME'],
        BEG: ['Belgrade', 'Nikola Tesla', 'Europe/Belgrade', 44.8184, 20.3091, 'RS'],
      },
      airlines: { JU: 'Air Serbia' },
      lines: [],
    }
    const card = fakeDom('div')
    showTracking(card, forClient(withDep, catalog), catalog, '', false, { lang: 'en', map: false, logos: false, zone: 'local' })
    const texts = collectText(card)
    assert.ok(texts.includes('10:00'), 'departure 10:00 should be displayed')
    assert.ok(texts.includes('09:15'), 'boarding time 09:15 should be displayed as separate Boarding field')
    assert.ok(texts.includes('A3'), 'gate A3 from boarding pass must be preserved and shown')
    assert.ok(texts.includes('T1'), 'departure terminal T1 from boarding pass must be preserved and shown')
    assert.ok(texts.includes('From document'), 'unconfirmed document departure must not masquerade as confirmed Scheduled')
    assert.equal(texts.includes('12:00'), false, 'fabricated +2h arrival time 12:00 must NEVER be shown to the user')
    assert.ok(texts.includes('Time not specified'), 'missing arrival time must be labeled honestly')
  } finally {
    globalThis.document = origDoc
  }

  // Case 5: "From document" translates cleanly across all 10 languages with exact expected strings
  const expectedDocLabel = {
    ru: 'Из документа',
    en: 'From document',
    de: 'Aus Dokument',
    es: 'Del documento',
    hr: 'Iz dokumenta',
    bs: 'Iz dokumenta',
    'sr-Latn': 'Iz dokumenta',
    sr: 'Из документа',
    'cnr-Latn': 'Iz dokumenta',
    'cnr-Cyrl': 'Из документа',
  }
  for (const lang of SUPPORTED_LANGS) {
    assert.equal(tr('Из документа', 'From document', lang), expectedDocLabel[lang], `unexpected label for ${lang}`)
  }
})

test('A-03: multi-step matcher handles movementId, schedule shifts, midnight rollover, diversion, SU6xxx/FV6xxx, and rejects yesterday/today or ambiguous legs', () => {
  const tzMap = { IST: 'Europe/Istanbul', JFK: 'America/New_York', SVO: 'Europe/Moscow', AER: 'Europe/Moscow', ESB: 'Europe/Istanbul' }
  const localDateOf = (ms, code) => wall(ms, tzMap[code] || 'UTC').slice(0, 10)

  const baseDep = instant('2027-05-10T23:30', 'Europe/Istanbul')
  const saved = {
    id: 'leg:TK2:IST:JFK:' + baseDep,
    number: 'TK2', from: 'IST', to: 'JFK',
    departure: baseDep, arrival: baseDep + 10 * 3600000,
    localDate: '2027-05-10',
  }

  // 1. Provider movementId match wins even with big shift
  const withId = { ...saved, movementId: 'oag:TK2:9981' }
  const shiftedWithId = { number: 'TK2', from: 'IST', to: 'JFK', departure: baseDep + 5 * 3600000, arrival: baseDep + 15 * 3600000, movementId: 'oag:TK2:9981' }
  const decoy = { number: 'TK2', from: 'IST', to: 'JFK', departure: baseDep, arrival: baseDep + 10 * 3600000, movementId: 'oag:TK2:other' }
  assert.equal(matchFlightCandidate(withId, [decoy, shiftedWithId], { localDateOf }), shiftedWithId)

  // 2. Same-day schedule shift (+35 min)
  const shifted35 = { number: 'TK2', from: 'IST', to: 'JFK', departure: baseDep + 35 * 60000, arrival: baseDep + 10 * 3600000 + 35 * 60000 }
  // Wait: 23:30 + 35m = 00:05 next local day -> also exercises step 5 cross-midnight!
  assert.equal(matchFlightCandidate(saved, [shifted35], { localDateOf }), shifted35)

  // 3. Same-day schedule shift (+45 min within same day: 10:00 -> 10:45)
  const dayDep = instant('2027-05-10T10:00', 'Europe/Istanbul')
  const daySaved = { id: 'leg:TK2:day', number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep, arrival: dayDep + 10 * 3600000 }
  const dayShifted = { number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep + 45 * 60000, arrival: dayDep + 10 * 3600000 + 45 * 60000 }
  assert.equal(matchFlightCandidate(daySaved, [dayShifted], { localDateOf }), dayShifted)

  // 4. Yesterday vs Today (24h apart) MUST NEVER mix!
  const yesterday = { number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep - 24 * 3600000, arrival: dayDep - 14 * 3600000 }
  const tomorrow = { number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep + 24 * 3600000, arrival: dayDep + 34 * 3600000 }
  assert.equal(matchFlightCandidate(daySaved, [yesterday, tomorrow], { localDateOf }), null, 'yesterday/tomorrow flights 24h apart must never match')

  // 5. Ambiguous close candidates on same day MUST NOT auto-bind
  const ambigA = { number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep + 20 * 60000, arrival: dayDep + 10 * 3600000 }
  const ambigB = { number: 'TK2', from: 'IST', to: 'JFK', departure: dayDep + 50 * 60000, arrival: dayDep + 10 * 3600000 }
  assert.equal(matchFlightCandidate(daySaved, [ambigA, ambigB], { localDateOf }), null)

  // 6. Unknown departure time matches unique candidate on same local date, rejects 2 on same day
  const unknownSaved = { ...daySaved, timeUnknown: true, localDate: '2027-05-10' }
  assert.equal(matchFlightCandidate(unknownSaved, [dayShifted], { localDateOf }), dayShifted)
  assert.equal(matchFlightCandidate(unknownSaved, [ambigA, ambigB], { localDateOf }), null)

  // 7. Confirmed diversion changes destination airport -> matched ONLY when status === 'Изменён маршрут'
  const diverted = { number: 'TK2', from: 'IST', to: 'ESB', departure: dayDep, arrival: dayDep + 2 * 3600000, status: 'Изменён маршрут' }
  const wrongDest = { number: 'TK2', from: 'IST', to: 'ESB', departure: dayDep, arrival: dayDep + 2 * 3600000, status: 'По расписанию' }
  assert.equal(matchFlightCandidate(daySaved, [wrongDest], { localDateOf }), null)
  assert.equal(matchFlightCandidate(daySaved, [diverted], { localDateOf }), diverted)

  // 8. Rossiya SU6428 <-> FV6428 match & mergeFacts preserves stable id & boardingTime after schedule shift
  const suSaved = {
    id: 'leg:SU6428:SVO:AER:1',
    number: 'SU6428', from: 'SVO', to: 'AER',
    departure: instant('2027-05-10T10:00', 'Europe/Moscow'),
    arrival: instant('2027-05-10T13:30', 'Europe/Moscow'),
    boardingTime: '09:20',
    timeUnknown: false,
  }
  const fvShifted = {
    number: 'FV6428', from: 'SVO', to: 'AER',
    departure: instant('2027-05-10T10:30', 'Europe/Moscow'),
    arrival: instant('2027-05-10T14:00', 'Europe/Moscow'),
    status: 'Задержан',
    source: 'OAG',
    updated: Date.now(),
  }
  const matchedFv = matchFlightCandidate(suSaved, [fvShifted], { localDateOf })
  assert.equal(matchedFv, fvShifted)
  const merged = mergeFacts(suSaved, matchedFv)
  assert.equal(merged.id, suSaved.id, 'mergeFacts must keep stable leg id after schedule shift')
  assert.equal(merged.boardingTime, '09:20', 'mergeFacts must keep pass boardingTime')
  assert.equal(merged.departure, fvShifted.departure)
})
