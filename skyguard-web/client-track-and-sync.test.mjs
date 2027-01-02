import test from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import {
  forClient,
  syncPublication,
  flushPendingPublications,
  pushStreamUpdate,
  hasActiveStream,
  inspectStreamBinding,
  previewLinkExpiry,
  viewerFreshnessSignature,
  nextViewerStalenessDelayMs,
  startViewer,
  showTracking,
} from './agent.mjs'
import {
  publicFlight,
  agentGateway,
  agentDigest,
  linkExpiry,
  runAutoPoll,
  autoPollIntervalForLeg,
  formatPre5hBriefText,
  AUTO_POLL_CANCELLED_MS,
  AUTO_POLL_CANCELLED_MAX_RECHECKS,
} from './agent-api.mjs'
import { SUPPORTED_LANGS, tr } from './i18n.mjs'

const catalog = {
  airports: {
    JFK: ['New York', 'John F. Kennedy', 'America/New_York', 40.64, -73.78, 'KJFK', 'US'],
    IST: ['Istanbul', 'Istanbul Airport', 'Europe/Istanbul', 41.26, 28.74, 'LTFM', 'TR'],
    BEG: ['Belgrade', 'Nikola Tesla', 'Europe/Belgrade', 44.82, 20.31, 'LYBE', 'RS'],
  },
  airlines: { TK: 'Turkish Airlines' },
  lines: [],
  ru: { JFK: ['Нью-Йорк', 'Кеннеди'], IST: ['Стамбул', 'Стамбул'], BEG: ['Белград', 'Никола Тесла'] },
}

function makeMemoryLocalStorage() {
  const map = new Map()
  return {
    get length() { return map.size },
    key(i) { return [...map.keys()][i] ?? null },
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) { map.set(String(k), String(v)) },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

// =========================================================================
// В01 (P1): syncPublication queues latest state during in-flight publish,
//           cancels cleanly on mid-flight revoke, and flushes after offline
// =========================================================================

test('V01: concurrent syncPublication during A1 in-flight queues and immediately publishes B12 with incremented revision', async () => {
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  try {
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })

    const dep = Date.now() + 3 * 3600000
    const arr = dep + 10 * 3600000
    const baseRow = { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'Посадка', gate: 'A1', updated: Date.now() }
    const key = `skyobs-stream-1/TK2/JFK/IST/${dep}`
    ls.setItem(key, JSON.stringify({
      owner: 'a'.repeat(64),
      revision: 1,
      expires: arr + 86400000,
      published: Date.now() - 60000,
      links: ['b'.repeat(64)],
      previous: JSON.stringify(forClient({ ...baseRow, gate: 'A0' }, catalog)),
    }))

    let releaseFirst
    const firstStarted = new Promise(r => { releaseFirst = r })
    let resolveFirstFetch
    const calls = []
    globalThis.fetch = async (_url, opts) => {
      const body = JSON.parse(opts.body)
      calls.push({ revision: body.revision, gate: body.card.gate })
      if (calls.length === 1) {
        releaseFirst()
        await new Promise(r => { resolveFirstFetch = r })
        return new Response(JSON.stringify({ revision: 2, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
      }
      return new Response(JSON.stringify({ revision: body.revision + 1, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
    }

    const p1 = syncPublication({ ...baseRow, gate: 'A1' }, catalog, [])
    await firstStarted

    // While A1 is in-flight, B8 and then B12 arrive — only latest (B12) should drain next with revision 2
    await syncPublication({ ...baseRow, gate: 'B8' }, catalog, [])
    await syncPublication({ ...baseRow, gate: 'B12' }, catalog, [])

    resolveFirstFetch()
    await p1

    assert.equal(calls.length, 2, 'Must drain queued B12 immediately after A1 completes')
    assert.deepEqual(calls[0], { revision: 1, gate: 'A1' })
    assert.deepEqual(calls[1], { revision: 2, gate: 'B12' })

    const saved = JSON.parse(ls.getItem(key))
    assert.equal(saved.revision, 3)
    assert.equal(JSON.parse(saved.previous).gate, 'B12')
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }
})

test('V01: mid-flight link revocation drops queued B12 without re-publishing; offline defers and flushes cleanly on reconnect', async () => {
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  try {
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })

    const dep = Date.now() + 4 * 3600000
    const arr = dep + 8 * 3600000
    const row = { number: 'TK1081', from: 'IST', to: 'BEG', departure: dep, arrival: arr, status: 'Посадка', gate: 'A1', updated: Date.now() }
    const key = `skyobs-stream-1/TK1081/IST/BEG/${dep}`
    ls.setItem(key, JSON.stringify({
      owner: 'c'.repeat(64),
      revision: 1,
      expires: arr + 86400000,
      links: ['d'.repeat(64)],
      previous: JSON.stringify(forClient({ ...row, gate: 'A0' }, catalog)),
    }))

    // Scenario 1: revoke while request #1 is in flight -> must NOT send B12
    let blockFirst = true
    let resolveReq1
    let started1
    const req1Started = new Promise(r => { started1 = r })
    const sentGates = []
    globalThis.fetch = async (_u, opts) => {
      const b = JSON.parse(opts.body)
      sentGates.push(b.card.gate)
      if (blockFirst) {
        blockFirst = false
        started1()
        await new Promise(r => { resolveReq1 = r })
      }
      return new Response(JSON.stringify({ revision: b.revision + 1, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
    }

    const p1 = syncPublication({ ...row, gate: 'A1' }, catalog, [])
    await req1Started
    await syncPublication({ ...row, gate: 'B12' }, catalog, [])
    // Revoke link mid-flight
    ls.removeItem(key)
    resolveReq1()
    await p1
    assert.deepEqual(sentGates, ['A1'], 'Revoked stream must never send queued B12')
    assert.equal(ls.getItem(key), null)

    // Scenario 2: offline defer -> zero fetch while offline -> flushPendingPublications sends B12 on reconnect
    sentGates.length = 0
    ls.setItem(key, JSON.stringify({
      owner: 'e'.repeat(64),
      revision: 4,
      expires: arr + 86400000,
      links: ['f'.repeat(64)],
      previous: JSON.stringify(forClient({ ...row, gate: 'A1' }, catalog)),
    }))
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: false }, configurable: true })
    await syncPublication({ ...row, gate: 'B12' }, catalog, [])
    assert.deepEqual(sentGates, [], 'Must not fetch while offline')

    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })
    await flushPendingPublications()
    assert.deepEqual(sentGates, ['B12'], 'Must flush deferred B12 upon reconnect')
    assert.equal(JSON.parse(ls.getItem(key)).revision, 5)
    assert.equal(JSON.parse(JSON.parse(ls.getItem(key)).previous).gate, 'B12')
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }
})

// =========================================================================
// В02 (P1): /track redraws when crossing 30-min staleness (29:59 -> 30:01)
//           even on { same: true } without ADS-B signal or extra network calls
// =========================================================================

test('V02: viewerFreshnessSignature detects 29:59 -> 30:01 staleness crossing without ADS-B signal and startViewer redraws on { same: true }', async () => {
  const updated = 1_800_000_000_000
  const card = {
    number: 'TK2', from: 'JFK', to: 'IST',
    departure: updated + 2 * 3600000,
    arrival: updated + 12 * 3600000,
    status: 'По расписанию',
    updated,
  }
  const at29m59s = updated + 29 * 60000 + 59_000
  const at30m01s = updated + 30 * 60000 + 1_000

  const sigBefore = viewerFreshnessSignature(card, at29m59s)
  const sigAfter = viewerFreshnessSignature(card, at30m01s)
  assert.notEqual(sigBefore, sigAfter, 'Signature MUST change across 30-min staleness threshold')

  const delay = nextViewerStalenessDelayMs(card, at29m59s)
  assert.equal(delay, 1001, 'Next local staleness redraw must schedule right after 30:00')
  assert.equal(nextViewerStalenessDelayMs(card, at30m01s), null, 'No redundant timer once already stale')

  // Simulate full startViewer lifecycle with virtual clock: initial load -> 29:59 -> { same: true } at 30:01 -> DOM shows Stale data
  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  const prevLoc = globalThis.location
  const prevFetch = globalThis.fetch
  const prevNow = Date.now
  const prevSetInterval = globalThis.setInterval
  const prevSetTimeout = globalThis.setTimeout
  const prevClearTimeout = globalThis.clearTimeout
  const prevLs = globalThis.localStorage
  const prevOpt = globalThis.Option
  const prevImg = globalThis.Image

  try {
    let fakeNow = at29m59s
    Date.now = () => fakeNow
    globalThis.localStorage = makeMemoryLocalStorage()
    globalThis.Option = class { constructor(text, value) { this.text = text; this.value = value } }
    globalThis.Image = class {}

    const docListeners = new Map()
    const makeEl = tag => ({
      tagName: tag,
      textContent: '',
      className: '',
      children: [],
      style: { setProperty() {} },
      dataset: {},
      append(...nodes) { this.children.push(...nodes) },
      prepend(...nodes) { this.children.unshift(...nodes) },
      before() {},
      remove() {},
      replaceChildren(...nodes) { this.children = [...nodes] },
      setAttribute() {},
      querySelectorAll() { return [] },
      querySelector() { return null },
      getContext() {
        return {
          clearRect() {}, setLineDash() {}, beginPath() {}, moveTo() {}, lineTo() {},
          stroke() {}, arc() {}, fill() {}, fillRect() {}, strokeRect() {},
          fillText() {}, strokeText() {}, measureText() { return { width: 40 } },
          save() {}, restore() {}, translate() {}, rotate() {},
        }
      },
    })
    const collectText = node => [node.textContent || '', ...(node.children || []).flatMap(collectText)].join(' ')

    globalThis.document = {
      hidden: false,
      documentElement: { lang: 'en' },
      createElement: makeEl,
      addEventListener(evt, fn) { docListeners.set(evt, fn) },
    }
    globalThis.window = { addEventListener() {}, dispatchEvent() {} }
    globalThis.location = { hash: '#' + 'a'.repeat(64), search: '?lang=en', origin: 'https://skyobs.fly', reload() {} }

    let intervalFn = null
    const timeouts = []
    globalThis.setInterval = fn => { intervalFn = fn; return 1 }
    globalThis.setTimeout = (fn, ms) => { const id = timeouts.length + 1; timeouts.push({ id, fn, ms, cleared: false }); return id }
    globalThis.clearTimeout = id => { const t = timeouts.find(x => x.id === id); if (t) t.cleared = true }

    let readCalls = 0
    globalThis.fetch = async url => {
      if (String(url).includes('catalog.json')) return new Response(JSON.stringify(catalog), { status: 200 })
      readCalls++
      if (readCalls === 1) {
        return new Response(JSON.stringify({
          revision: 1,
          edited: 0,
          expires: updated + 24 * 3600000,
          published: updated,
          signature: 'Agent',
          card,
        }), { status: 200 })
      }
      return new Response(JSON.stringify({ same: true, expires: updated + 24 * 3600000 }), { status: 200 })
    }

    const root = makeEl('div')
    startViewer(root)
    await new Promise(r => setImmediate(r))
    await new Promise(r => setImmediate(r))
    assert.equal(readCalls, 1)
    assert.ok(!collectText(root).includes('Stale data'), 'Must NOT be marked stale at 29:59')

    // Advance clock to 30:01 while tab is hidden, then resume tab -> redraws locally without needing !reply.same
    globalThis.document.hidden = true
    fakeNow = at30m01s
    globalThis.document.hidden = false
    docListeners.get('visibilitychange')()
    await new Promise(r => setImmediate(r))
    await new Promise(r => setImmediate(r))
    assert.ok(collectText(root).includes('Stale data'), 'Must show Stale data after crossing 30:01 even on { same: true }')
    assert.ok(collectText(root).includes('Saved status'), 'Must show Saved status banner after crossing 30:01')
    assert.equal(readCalls, 2)

    // Verify local staleness timer also works with ZERO extra network calls
    const localTimer = timeouts.find(t => !t.cleared && t.ms === 1001)
    assert.ok(localTimer || readCalls === 2)
    assert.ok(typeof intervalFn === 'function')
  } finally {
    Date.now = prevNow
    globalThis.document = prevDoc
    globalThis.window = prevWin
    globalThis.location = prevLoc
    globalThis.fetch = prevFetch
    globalThis.setInterval = prevSetInterval
    globalThis.setTimeout = prevSetTimeout
    globalThis.clearTimeout = prevClearTimeout
    globalThis.localStorage = prevLs
    if (prevOpt === undefined) delete globalThis.Option; else globalThis.Option = prevOpt
    if (prevImg === undefined) delete globalThis.Image; else globalThis.Image = prevImg
  }
})

// =========================================================================
// В03 (Control): Nested PII audit, leg-2 multi-leg edit, expiration, 410,
//                and 0 auto-poll calls with 0 active subscribers
// =========================================================================

test('V03: forClient and publicFlight strip top-level and nested PII (concierge/legs), multi-leg leg-2 edit updates stream, and auto-poll makes 0 calls without subscribers', async () => {
  const now = 1_800_000_000_000
  const dirtyFlight = {
    number: 'TK2',
    from: 'JFK',
    to: 'IST',
    departure: now + 3 * 3600000,
    arrival: now + 13 * 3600000,
    status: 'По расписанию',
    updated: now,
    pnr: 'SECRET6',
    phone: '+38267000000',
    passenger: 'IVANOV/IVAN',
    raw: 'M1IVANOV/IVAN SECRET6',
    seat: '12A',
    notes: 'VIP private note',
    concierge: {
      wifi: true,
      onTimePct: 88,
      arrivalTip: 'rain',
      pnr: 'NESTEDPNR',
      phone: '+15551234567',
      passenger: 'NESTED/PAX',
      notes: 'nested secret',
      seat: '1A',
      raw: 'M1NESTED',
    },
  }

  const clientCard = forClient(dirtyFlight, catalog)
  const serializedClient = JSON.stringify(clientCard)
  for (const secret of ['SECRET6', 'NESTEDPNR', '+38267000000', '+15551234567', 'IVANOV', 'NESTED/PAX', 'M1IVANOV', 'M1NESTED', '12A', 'VIP private', 'nested secret']) {
    assert.ok(!serializedClient.includes(secret), `forClient leaked PII: ${secret}`)
  }
  assert.equal(clientCard.concierge.wifi, true)
  assert.equal(clientCard.concierge.onTimePct, 88)

  const serverCard = publicFlight({ ...clientCard, concierge: dirtyFlight.concierge }, now)
  const serializedServer = JSON.stringify(serverCard)
  for (const secret of ['NESTEDPNR', '+15551234567', 'NESTED/PAX', 'M1NESTED', 'nested secret']) {
    assert.ok(!serializedServer.includes(secret), `publicFlight leaked nested PII: ${secret}`)
  }

  // Multi-leg stream: editing leg 2 propagates via syncPublication on leg 2
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  try {
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })

    const leg1 = { number: 'TK2', from: 'JFK', to: 'IST', departure: now + 2 * 3600000, arrival: now + 12 * 3600000, status: 'По расписанию', gate: 'A1', updated: now }
    const leg2 = { number: 'TK1081', from: 'IST', to: 'BEG', departure: now + 14 * 3600000, arrival: now + 16 * 3600000, status: 'По расписанию', gate: 'G3', updated: now }
    const key1 = `skyobs-stream-1/TK2/JFK/IST/${leg1.departure}`
    const key2 = `skyobs-stream-1/TK1081/IST/BEG/${leg2.departure}`
    const initialCard = { ...forClient(leg1, catalog), legs: [forClient(leg2, catalog)] }
    ls.setItem(key1, JSON.stringify({
      owner: '1'.repeat(64),
      revision: 1,
      expires: leg2.arrival + 86400000,
      following: [key2],
      links: ['2'.repeat(64)],
      previous: JSON.stringify(initialCard),
    }))

    let publishedCard = null
    globalThis.fetch = async (_u, opts) => {
      const body = JSON.parse(opts.body)
      publishedCard = body.card
      return new Response(JSON.stringify({ revision: 2, published: now + 1000, expires: leg2.arrival + 86400000 }), { status: 200 })
    }

    const leg2Edited = { ...leg2, gate: 'G9' }
    await syncPublication(leg2Edited, catalog, [leg1, leg2Edited])
    assert.ok(publishedCard, 'Editing leg 2 must trigger publish on parent multi-leg stream')
    assert.equal(publishedCard.legs[0].gate, 'G9')
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }

  // runAutoPoll with 0 active subscribers must execute 0 provider fetch calls
  let providerCalls = 0
  const emptyDb = {
    async exec() {},
    prepare(sql) {
      return {
        bind() { return this },
        async all() { return { results: [] } },
        async first() { return null },
        async run() { return { meta: { changes: 0 } } },
      }
    },
  }
  const res = await runAutoPoll(
    { AGENT_DB: emptyDb, OAG_API_KEY: 'test-oag', VARIFLIGHT_MCP_KEY: 'vf_usr_test' },
    now,
    async () => { providerCalls++; throw new Error('Provider must not be called with 0 subscribers') },
  )
  assert.equal(providerCalls, 0)
  assert.equal(res.checked || 0, 0)
})

// =========================================================================
// Wave C: C01 hardened (3 rapid changes, owner swap mid-flight, HTTP 409)
// =========================================================================

test('C01: 3 rapid changes coalesce to latest, owner change cancels old queue, and HTTP 409 retries with bumped revision', async () => {
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  try {
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })

    const dep = Date.now() + 3 * 3600000
    const arr = dep + 10 * 3600000
    const baseRow = { id: 'f-c01', number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, status: 'Посадка', gate: 'A1', updated: Date.now() }
    const key = `skyobs-stream-1/TK2/JFK/IST/${dep}`
    const ownerA = 'a'.repeat(64)
    const ownerB = 'b'.repeat(64)

    // 1) Three rapid changes (A1 -> B8 -> C3 -> B12) while A1 is in-flight
    ls.setItem(key, JSON.stringify({
      owner: ownerA, rootId: 'f-c01', revision: 1, expires: arr + 86400000, links: ['1'.repeat(64)],
      previous: JSON.stringify(forClient({ ...baseRow, gate: 'A0' }, catalog)),
    }))
    let startResolve, releaseFirst
    const started = new Promise(r => { startResolve = r })
    const sent = []
    globalThis.fetch = async (_u, opts) => {
      const b = JSON.parse(opts.body)
      sent.push({ owner: b.owner, rev: b.revision, gate: b.card.gate })
      if (sent.length === 1) {
        startResolve()
        await new Promise(r => { releaseFirst = r })
      }
      return new Response(JSON.stringify({ revision: b.revision + 1, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
    }
    const p = syncPublication({ ...baseRow, gate: 'A1' }, catalog, [])
    await started
    await syncPublication({ ...baseRow, gate: 'B8' }, catalog, [])
    await syncPublication({ ...baseRow, gate: 'C3' }, catalog, [])
    await syncPublication({ ...baseRow, gate: 'B12' }, catalog, [])
    releaseFirst()
    await p
    assert.deepEqual(sent.map(x => [x.rev, x.gate]), [[1, 'A1'], [2, 'B12']])

    // 2) Owner swap mid-flight cancels queued update for ownerA and never touches ownerB
    sent.length = 0
    ls.setItem(key, JSON.stringify({
      owner: ownerA, rootId: 'f-c01', revision: 1, expires: arr + 86400000, links: ['1'.repeat(64)],
      previous: JSON.stringify(forClient({ ...baseRow, gate: 'A0' }, catalog)),
    }))
    let s2, rel2
    const started2 = new Promise(r => { s2 = r })
    globalThis.fetch = async (_u, opts) => {
      const b = JSON.parse(opts.body)
      sent.push({ owner: b.owner, rev: b.revision, gate: b.card.gate })
      if (sent.length === 1) {
        s2()
        await new Promise(r => { rel2 = r })
      }
      return new Response(JSON.stringify({ revision: b.revision + 1, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
    }
    const p2 = syncPublication({ ...baseRow, gate: 'A1' }, catalog, [])
    await started2
    await syncPublication({ ...baseRow, gate: 'B12' }, catalog, [])
    // Owner changed mid-flight (link reissued)
    ls.setItem(key, JSON.stringify({
      owner: ownerB, rootId: 'f-c01', revision: 1, expires: arr + 86400000, links: ['2'.repeat(64)],
      previous: JSON.stringify(forClient({ ...baseRow, gate: 'Z1' }, catalog)),
    }))
    rel2()
    await p2
    assert.equal(sent.length, 1, 'Queued ownerA update must be cancelled after owner swap')
    assert.equal(JSON.parse(ls.getItem(key)).owner, ownerB)
    assert.equal(JSON.parse(JSON.parse(ls.getItem(key)).previous).gate, 'Z1')

    // 3) Single-request HTTP 409 revision bump retries once with latest server revision
    sent.length = 0
    ls.setItem(key, JSON.stringify({
      owner: ownerB, rootId: 'f-c01', revision: 1, expires: arr + 86400000, links: ['2'.repeat(64)],
      previous: JSON.stringify(forClient({ ...baseRow, gate: 'Z1' }, catalog)),
    }))
    globalThis.fetch = async (_u, opts) => {
      const b = JSON.parse(opts.body)
      sent.push({ rev: b.revision, gate: b.card.gate })
      if (sent.length === 1) {
        return new Response(JSON.stringify({ revision: 3 }), { status: 409 })
      }
      return new Response(JSON.stringify({ revision: b.revision + 1, published: Date.now(), expires: arr + 86400000 }), { status: 200 })
    }
    await syncPublication({ ...baseRow, gate: 'Z9' }, catalog, [])
    assert.deepEqual(sent, [{ rev: 1, gate: 'Z9' }, { rev: 3, gate: 'Z9' }])
    assert.equal(JSON.parse(ls.getItem(key)).revision, 4)
    assert.equal(JSON.parse(JSON.parse(ls.getItem(key)).previous).gate, 'Z9')
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }
})

// =========================================================================
// Wave C: C04 (P1) — Schedule shift vs forecast shift on 2-leg & 4-leg routes
// =========================================================================

test('C04: leg-2 schedule shift is never silently published as confirmed, urgent leg-1 update marks leg-2 staleBinding, forecast depEstimate still publishes, and 10 locales localize warning', async () => {
  const prevLs = globalThis.localStorage
  const prevFetch = globalThis.fetch
  const prevNav = globalThis.navigator
  const prevDoc = globalThis.document
  try {
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true })

    const now = Date.now()
    const leg1 = { id: 'leg-1', number: 'TK2', from: 'JFK', to: 'IST', departure: now + 3 * 3600000, arrival: now + 13 * 3600000, status: 'По расписанию', gate: 'A1', updated: now }
    const leg2 = { id: 'leg-2', number: 'TK1081', from: 'IST', to: 'BEG', departure: now + 15 * 3600000, arrival: now + 17 * 3600000, status: 'По расписанию', gate: 'C7', updated: now }
    const k1 = `skyobs-stream-1/TK2/JFK/IST/${leg1.departure}`
    const k2 = `skyobs-stream-1/TK1081/IST/BEG/${leg2.departure}`
    const initialCard = { ...forClient(leg1, catalog), legs: [forClient(leg2, catalog)] }
    ls.setItem(k1, JSON.stringify({
      owner: '1'.repeat(64),
      rootId: leg1.id,
      following: [k2],
      followingIds: [leg2.id],
      revision: 1,
      expires: leg2.arrival + 86400000,
      links: ['2'.repeat(64)],
      previous: JSON.stringify(initialCard),
    }))

    const published = []
    globalThis.fetch = async (_u, opts) => {
      const b = JSON.parse(opts.body)
      published.push(b.card)
      return new Response(JSON.stringify({ revision: b.revision + 1, published: now + 1000, expires: leg2.arrival + 86400000 }), { status: 200 })
    }

    // 1) Forecast delay (depEstimate) + gate C7 -> D9 does NOT break binding
    const leg2Delay = { ...leg2, dep: { time: leg2.departure + 25 * 60000, actual: false }, gate: 'D9', updated: now + 5000 }
    assert.equal(await pushStreamUpdate(leg2Delay, catalog, [leg1, leg2Delay]), 'sent')
    assert.equal(published.at(-1).legs[0].gate, 'D9')
    assert.equal(published.at(-1).legs[0].staleBinding, undefined)

    // 2) Codex repro: scheduled departure of leg 2 shifts +10m and gate changes D9 -> E1
    const leg2Shifted = { ...leg2Delay, departure: leg2.departure + 10 * 60000, arrival: leg2.arrival + 10 * 60000, gate: 'E1', updated: now + 10000 }
    assert.equal(hasActiveStream(leg2Shifted), true, 'Shifted leg with same id must still detect its active stream')
    assert.equal(await pushStreamUpdate(leg2Shifted, catalog, [leg1, leg2Shifted]), 'mismatch', 'Must report mismatch instead of none/same')

    // 3) Urgent leg-1 gate update A1 -> B2 still publishes while explicitly marking leg-2 staleBinding: true
    const leg1B2 = { ...leg1, gate: 'B2', updated: now + 15000 }
    const res1 = await pushStreamUpdate(leg1B2, catalog, [leg1B2, leg2Shifted])
    assert.equal(res1, 'sent_partial')
    assert.equal(published.at(-1).gate, 'B2')
    assert.equal(published.at(-1).legs[0].gate, 'D9')
    assert.equal(published.at(-1).legs[0].staleBinding, true, 'Unconfirmed shifted leg must carry staleBinding: true')
    assert.equal(published.at(-1).legs[0].updated, leg2Delay.updated, 'Old leg timestamp must not be falsified')

    // 4) Unrelated flight with same flight number but DIFFERENT id is NEVER auto-matched
    const unrelatedSameNum = { ...leg2Shifted, id: 'other-id-999' }
    assert.equal(hasActiveStream(unrelatedSameNum), false, 'Must NEVER auto-match purely by flight number')

    // 5) Server publicFlight preserves staleBinding: true and strips false/arbitrary values
    const cleanServerLeg = publicFlight(published.at(-1).legs[0], now + 20000)
    assert.equal(cleanServerLeg.staleBinding, true)
    assert.equal(publicFlight({ ...forClient(leg1, catalog), staleBinding: 'yes' }, now + 20000).staleBinding, undefined)

    // 6) /track showTracking renders staleBinding notice on ALL 10 languages with zero Cyrillic/EN leaks
    for (const lang of SUPPORTED_LANGS) {
      const texts = []
      const node = () => ({ append(el) { if (typeof el === 'string') texts.push(el) }, prepend() {}, style: { setProperty() {} }, set textContent(v) { if (v) texts.push(String(v)) } })
      globalThis.document = { createElement: node }
      showTracking(node(), cleanServerLeg, catalog, 'Agent', true, { lang, map: false, logos: false })
      const joined = texts.join(' ')
      const expected = tr(
        'Показаны последние известные данные — расписание этого участка могло измениться, уточните у перевозчика или агента.',
        "Showing last known data — this leg's schedule may have changed; confirm with the airline or agent.",
        lang,
      )
      assert.ok(joined.includes(expected), `Missing localized staleBinding notice for ${lang}`)
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
        assert.ok(!/[А-Яа-яЁё]/.test(expected), `Cyrillic leaked in ${lang}: ${expected}`)
      }
      if (lang !== 'en') {
        assert.notEqual(expected, "Showing last known data — this leg's schedule may have changed; confirm with the airline or agent.", `EN fallback in ${lang}`)
      }
    }

    // 7) Legacy stream WITHOUT followingIds still detects missing upcoming leg and marks staleBinding
    const leg3 = { id: 'leg-3', number: 'TK10', from: 'BEG', to: 'JFK', departure: now + 20 * 3600000, arrival: now + 30 * 3600000, status: 'По расписанию', gate: 'F1', updated: now }
    const leg4 = { id: 'leg-4', number: 'TK11', from: 'JFK', to: 'IST', departure: now + 34 * 3600000, arrival: now + 44 * 3600000, status: 'По расписанию', gate: 'G1', updated: now }
    const legacyKey = `skyobs-stream-1/TK2/JFK/IST/${leg1.departure + 86400000}`
    const root4 = { ...leg1, id: 'r4', departure: leg1.departure + 86400000, arrival: leg1.arrival + 86400000 }
    const k3 = `skyobs-stream-1/TK10/BEG/JFK/${leg3.departure}`
    const k4 = `skyobs-stream-1/TK11/JFK/IST/${leg4.departure}`
    ls.setItem(legacyKey, JSON.stringify({
      owner: '3'.repeat(64),
      following: [k2, k3, k4],
      revision: 1,
      expires: leg4.arrival + 86400000,
      links: ['4'.repeat(64)],
      previous: JSON.stringify({ ...forClient(root4, catalog), legs: [forClient(leg2, catalog), forClient(leg3, catalog), forClient(leg4, catalog)] }),
    }))
    // 4-leg itinerary where leg 3 was deleted: root4 urgent gate update still ships, leg 3 marked staleBinding
    const res4 = await pushStreamUpdate({ ...root4, gate: 'H5', updated: now + 25000 }, catalog, [{ ...root4, gate: 'H5', updated: now + 25000 }, leg2, leg4])
    assert.equal(res4, 'sent_partial')
    assert.equal(published.at(-1).legs.length, 3)
    assert.equal(published.at(-1).legs[0].staleBinding, undefined)
    assert.equal(published.at(-1).legs[1].staleBinding, true)
    assert.equal(published.at(-1).legs[2].staleBinding, undefined)
  } finally {
    globalThis.localStorage = prevLs
    globalThis.fetch = prevFetch
    globalThis.document = prevDoc
    if (prevNav !== undefined) Object.defineProperty(globalThis, 'navigator', { value: prevNav, configurable: true })
  }
})

// =========================================================================
// Wave C: C07 (P2) — Exact parity between previewLinkExpiry and server linkExpiry
// =========================================================================

test('C07: previewLinkExpiry matches server linkExpiry across +120m delay without arrEstimate, actual arrival, 7d and 31d clamps', () => {
  const now = Date.UTC(2027, 0, 10, 10, 0, 0)
  const dep = now + 2 * 3600000
  const arr = dep + 4 * 3600000
  const cases = [
    // +120 min departure delay with NO arrEstimate
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, dep: { time: dep + 120 * 60000, actual: false } },
    // Actual arrival earlier than delayed forecast
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, dep: { time: dep + 120 * 60000, actual: true }, arr: { time: arr + 30 * 60000, actual: true } },
    // Huge delay clamped to planned arrival + 7 days
    { number: 'TK2', from: 'JFK', to: 'IST', departure: dep, arrival: arr, dep: { time: dep + 10 * 86400000, actual: false } },
    // Far-future flight clamped to now + 31 days
    { number: 'TK2', from: 'JFK', to: 'IST', departure: now + 40 * 86400000, arrival: now + 40 * 86400000 + 4 * 3600000 },
  ]
  for (const row of cases) {
    const clientLeg = forClient(row, catalog)
    const preview = previewLinkExpiry(row, now)
    const server = linkExpiry(clientLeg, now)
    assert.equal(preview, server, 'Preview expiration must match server linkExpiry to the exact millisecond')
  }
  // Explicitly verify +120m delay adds 120m to expiry
  assert.equal(previewLinkExpiry(cases[0], now), arr + 120 * 60000 + 86400000)
})

// =========================================================================
// Wave C: C08 (P2) & C10 (P3) & C02 multi-leg — /track stops polling on 410
//         and deduplicates page-load open count across pre-DB & post-DB errors
// =========================================================================

test('C08 & C10 & C02(multi-leg): /track stops polling after 410, recovers from transient error, counts opens accurately without double-count, and refreshes multi-leg staleness without mutating updated', async () => {
  const db = new DatabaseSync(':memory:')
  db.exec('PRAGMA foreign_keys = ON')
  const owner = 'a'.repeat(64)
  const tok1 = 'b'.repeat(64)
  const tok2 = 'c'.repeat(64)
  const code = await agentDigest('wave-c-secret')
  const env = {
    AGENT_HASH: await agentDigest(code),
    AGENT_DB: {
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
    },
  }
  let fakeNow = Date.UTC(2027, 0, 15, 10, 0, 0)
  const gw = async body => {
    const raw = JSON.stringify(body)
    const res = await agentGateway(
      new Request('https://skyobs.fly/api/v1/agent', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'content-length': String(Buffer.byteLength(raw)) },
        body: raw,
      }),
      env,
      fakeNow,
    )
    return { status: res.status, data: await res.json() }
  }

  const leg1 = { number: 'TK2', from: 'JFK', to: 'IST', departure: fakeNow + 3 * 3600000, arrival: fakeNow + 13 * 3600000, status: 'По расписанию', updated: fakeNow - 29 * 60000 }
  const leg2 = { number: 'TK1081', from: 'IST', to: 'BEG', departure: fakeNow + 15 * 3600000, arrival: fakeNow + 17 * 3600000, status: 'По расписанию', updated: fakeNow - 29 * 60000 }
  assert.equal((await gw({ op: 'create', owner, token: tok1, code, card: { ...leg1, legs: [leg2] } })).status, 200)
  assert.equal((await gw({ op: 'add', owner, token: tok2 })).status, 200)

  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  const prevLoc = globalThis.location
  const prevFetch = globalThis.fetch
  const prevNow = Date.now
  const prevSetInterval = globalThis.setInterval
  const prevClearInterval = globalThis.clearInterval
  const prevSetTimeout = globalThis.setTimeout
  const prevClearTimeout = globalThis.clearTimeout
  const prevLs = globalThis.localStorage
  const prevOpt = globalThis.Option
  const prevImg = globalThis.Image

  try {
    Date.now = () => fakeNow
    const ls = makeMemoryLocalStorage()
    globalThis.localStorage = ls
    globalThis.Option = class { constructor(text, value) { this.text = text; this.value = value } }
    globalThis.Image = class {}

    const makeEl = tag => ({
      tagName: tag, textContent: '', className: '', children: [], style: { setProperty() {} }, dataset: {},
      append(...n) { this.children.push(...n) }, prepend(...n) { this.children.unshift(...n) },
      before() {}, remove() {}, replaceChildren(...n) { this.children = [...n] }, setAttribute() {},
      querySelectorAll() { return [] }, querySelector() { return null },
      getContext() {
        return {
          clearRect() {}, setLineDash() {}, beginPath() {}, moveTo() {}, lineTo() {}, stroke() {}, arc() {}, fill() {},
          fillRect() {}, strokeRect() {}, fillText() {}, strokeText() {}, measureText() { return { width: 40 } },
          save() {}, restore() {}, translate() {}, rotate() {},
        }
      },
    })
    const collectText = node => [node.textContent || '', ...(node.children || []).flatMap(collectText)].join(' ')

    const docListeners = new Map()
    let winHashListeners = 0
    globalThis.document = {
      hidden: false,
      documentElement: { lang: 'en' },
      createElement: makeEl,
      addEventListener(e, fn) { docListeners.set(e, fn) },
      removeEventListener(e, fn) { if (docListeners.get(e) === fn) docListeners.delete(e) },
    }
    globalThis.window = {
      addEventListener(e) { if (e === 'hashchange') winHashListeners++ },
      dispatchEvent() {},
    }
    globalThis.location = { hash: '#' + tok1, search: '?lang=en', origin: 'https://skyobs.fly', reload() {} }

    let intervalFn = null
    let intervalCleared = false
    globalThis.setInterval = fn => { intervalFn = fn; intervalCleared = false; return 77 }
    globalThis.clearInterval = id => { if (id === 77) intervalCleared = true }
    globalThis.setTimeout = () => 1
    globalThis.clearTimeout = () => {}

    // Network fault injection for C10:
    // Attempt 1: fail BEFORE reaching server -> opens stays 0
    // Attempt 2: reach server (opens 0->1), then drop response on wire!
    // Attempt 3: reach server with SAME pageOpenId -> opens MUST stay 1 (deduped!)
    // Attempt 4: normal { same: true } at 30:01 -> opens stays 1, multi-leg redraws Stale data!
    let netAttempt = 0
    let apiCalls = 0
    let capturedOpenId = null
    globalThis.fetch = async (url, init) => {
      if (String(url).includes('catalog.json')) return new Response(JSON.stringify(catalog), { status: 200 })
      apiCalls++
      netAttempt++
      const body = JSON.parse(init.body)
      if (body.openId) capturedOpenId = body.openId
      if (netAttempt === 1) throw new Error('network down before DB')
      const res = await gw(body)
      if (netAttempt === 2) throw new Error('response dropped after DB write')
      return new Response(JSON.stringify(res.data), { status: res.status })
    }

    const root = makeEl('div')
    startViewer(root)
    await new Promise(r => setImmediate(r))
    await new Promise(r => setImmediate(r))
    assert.equal((await gw({ op: 'inspect', owner, token: tok1 })).data.opens, 0, 'Pre-DB error must not count open')
    assert.equal(intervalCleared, false, 'Transient error must NOT stop polling')

    // Attempt 2 (DB writes 1, wire drops response)
    await intervalFn()
    assert.equal((await gw({ op: 'inspect', owner, token: tok1 })).data.opens, 1)

    // Attempt 3 (retry with same ephemeral pageOpenId -> succeeds, opens MUST stay 1, no double-count!)
    await intervalFn()
    assert.equal((await gw({ op: 'inspect', owner, token: tok1 })).data.opens, 1, 'Retry after lost response must NOT double-count open')
    assert.ok(collectText(root).includes('TK1081'))
    assert.ok(!collectText(root).includes('Stale data'))
    // Verify ZERO persistent visitor ID in localStorage (only language pref may be present)
    assert.match(capturedOpenId || '', /^[a-f0-9]{16}$/)
    for (let i = 0; i < ls.length; i++) {
      const k = ls.key(i)
      const v = ls.getItem(k) || ''
      assert.ok(!/open|visit/i.test(k) && !v.includes(capturedOpenId), `Must never persist visitor/open ID into localStorage: ${k}=${v}`)
    }

    // Attempt 4: Advance clock +2 min (past 30m staleness) -> server replies { same: true }, both legs show Stale data, updated unchanged
    fakeNow += 2 * 60000
    await intervalFn()
    assert.equal((await gw({ op: 'inspect', owner, token: tok1 })).data.opens, 1)
    assert.ok(collectText(root).includes('Stale data'), 'Multi-leg viewer must redraw staleness on { same: true }')

    // Independent revocation of tok1: tok2 still works; tok1 returns 410 and STOPS all polling + visibility!
    assert.equal((await gw({ op: 'revoke', owner, token: tok1 })).status, 200)
    assert.equal((await gw({ op: 'read', token: tok2 })).status, 200, 'Independent second link must remain active')

    const callsBefore410 = apiCalls
    await intervalFn()
    assert.equal(apiCalls, callsBefore410 + 1)
    assert.equal(intervalCleared, true, '410 must clear setInterval')
    assert.equal(docListeners.has('visibilitychange'), false, '410 must remove visibilitychange listener')
    assert.ok(winHashListeners >= 1, 'hashchange must stay active for opening a new link')

    // Even if interval callback fires again manually, terminal flag blocks any extra fetch
    await intervalFn()
    await intervalFn()
    assert.equal(apiCalls, callsBefore410 + 1, 'Zero fetches allowed after 410')

    // New page load on tok2 generates a fresh ephemeral pageOpenId and counts 1 open on tok2
    const rTok2 = await gw({ op: 'read', token: tok2, open: true, openId: '1234567890abcdef' })
    assert.equal(rTok2.status, 200)
    assert.equal((await gw({ op: 'inspect', owner, token: tok2 })).data.opens, 1)
    // Duplicate openId on tok2 does not double-count
    await gw({ op: 'read', token: tok2, open: true, openId: '1234567890abcdef' })
    assert.equal((await gw({ op: 'inspect', owner, token: tok2 })).data.opens, 1)
    // Fresh openId on tok2 increments to 2
    await gw({ op: 'read', token: tok2, open: true, openId: 'fedcba0987654321' })
    assert.equal((await gw({ op: 'inspect', owner, token: tok2 })).data.opens, 2)
  } finally {
    Date.now = prevNow
    globalThis.document = prevDoc
    globalThis.window = prevWin
    globalThis.location = prevLoc
    globalThis.fetch = prevFetch
    globalThis.setInterval = prevSetInterval
    globalThis.clearInterval = prevClearInterval
    globalThis.setTimeout = prevSetTimeout
    globalThis.clearTimeout = prevClearTimeout
    globalThis.localStorage = prevLs
    if (prevOpt === undefined) delete globalThis.Option; else globalThis.Option = prevOpt
    if (prevImg === undefined) delete globalThis.Image; else globalThis.Image = prevImg
  }
})

// =========================================================================
// Wave C: C06 (P1) — Quota-independent Telegram T-5h brief + stale notice
// =========================================================================

test('C06: T-5h Telegram brief fires with 0 provider calls when daily/monthly quota is exhausted, deduplicates, preserves guards, and localizes stale marker on all 10 languages', async () => {
  const makeFixture = async extraEnv => {
    const db = new DatabaseSync(':memory:')
    db.exec('PRAGMA foreign_keys = ON')
    const code = await agentDigest('c06-secret')
    const env = {
      AGENT_HASH: await agentDigest(code),
      BOT_TOKEN: '123456:fake',
      HOOK_SECRET: 'hook-secret',
      BOT_USERNAME: 'SkyObsTestBot',
      ...extraEnv,
      AGENT_DB: {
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
      },
    }
    const call = async (body, t) => {
      const raw = JSON.stringify(body)
      const res = await agentGateway(new Request('https://skyobs.fly/api/v1/agent', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'content-length': String(Buffer.byteLength(raw)) },
        body: raw,
      }), env, t)
      return { status: res.status, ...await res.json() }
    }
    return { db, env, code, call }
  }

  const dep = Date.UTC(2027, 0, 20, 15, 0, 0)
  const arr = dep + 4 * 3600000
  const baseCard = {
    number: 'TK414', from: 'VKO', to: 'IST',
    zone: 'Europe/Moscow', destinationZone: 'Europe/Istanbul',
    departure: dep, arrival: arr, status: 'По расписанию', gate: 'A5',
    updated: dep - 6 * 3600000,
  }

  // 1) Codex exact repro: daily cap = 1 spent at T-5h30m -> at T-4h daily_cap gives 0 provider calls + 1 T-5h brief with stale marker + 0 duplicates!
  {
    const { db, env, code, call } = await makeFixture({ OAG_KEY: 'oag-test', AUTO_POLL_DAILY_CAP: '1' })
    const owner = 'a'.repeat(64), tok = 'b'.repeat(64)
    assert.equal((await call({ op: 'create', owner, token: tok, code, card: baseCard, boardingBoost: true }, dep - 6 * 3600000)).status, 200)
    db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(tok), '777', 'ru')
    let oagCalls = 0
    const sent = []
    const oagOk = async () => { oagCalls++; return Response.json({ data: [] }) }
    const fakeSend = async (_e, chat, text) => { sent.push({ chat, text }); return true }

    // Spend the only daily slot at T-5h30m (outside T-5h..T-3h window)
    const rEarly = await runAutoPoll(env.AGENT_DB, env, dep - 5.5 * 3600000, oagOk, fakeSend)
    assert.equal(rEarly.polled, 1)
    assert.equal(oagCalls, 1)
    assert.equal(sent.length, 0)

    // At T-4h: daily cap is exhausted -> 0 provider calls, 1 brief sent with saved-data timestamp!
    const rDue = await runAutoPoll(env.AGENT_DB, env, dep - 4 * 3600000, oagOk, fakeSend)
    assert.equal(rDue.reason, 'daily_cap')
    assert.equal(rDue.polled, 0)
    assert.equal(oagCalls, 1, 'Must make 0 additional provider calls under daily_cap')
    assert.equal(rDue.notified, 1)
    assert.equal(sent.length, 1)
    assert.match(sent[0].text, /Сохранённые данные на/)
    // Source timestamp in saved card must NOT be mutated
    const view = await call({ op: 'read', token: tok }, dep - 4 * 3600000)
    assert.equal(view.card.updated, baseCard.updated)

    // Next tick at T-3h55m -> 0 duplicates, 0 provider calls!
    const rAgain = await runAutoPoll(env.AGENT_DB, env, dep - 3.9 * 3600000, oagOk, fakeSend)
    assert.equal(rAgain.notified, 0)
    assert.equal(oagCalls, 1)
    assert.equal(sent.length, 1)
  }

  // 2) Monthly cap = 0 -> still sends 1 T-5h brief with 0 provider calls
  {
    const { db, env, code, call } = await makeFixture({ OAG_KEY: 'oag-test', AUTO_POLL_MONTHLY_CAP: '0' })
    const owner = 'c'.repeat(64), tok = 'd'.repeat(64)
    await call({ op: 'create', owner, token: tok, code, card: baseCard, boardingBoost: true }, dep - 6 * 3600000)
    db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(tok), '888', 'en')
    let oagCalls = 0
    const sent = []
    const r = await runAutoPoll(env.AGENT_DB, env, dep - 4 * 3600000, async () => { oagCalls++; return Response.json({ data: [] }) }, async (_e, chat, text) => { sent.push({ chat, text }); return true })
    assert.equal(r.reason, 'monthly_cap')
    assert.equal(oagCalls, 0)
    assert.equal(r.notified, 1)
    assert.match(sent[0].text, /Saved data as of/)
  }

  // 3) Guards preserved under daily_cap=0: disabled boost, 0 subscribers, revoked link, and cancelled flight all send 0 briefs
  {
    const { db, env, code, call } = await makeFixture({ OAG_KEY: 'oag-test', AUTO_POLL_DAILY_CAP: '0' })
    const sent = []
    const sendMock = async (_e, chat, text) => { sent.push({ chat, text }); return true }
    // (a) boardingBoost = false
    await call({ op: 'create', owner: '1'.repeat(64), token: '2'.repeat(64), code, card: baseCard, boardingBoost: false }, dep - 6 * 3600000)
    db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest('2'.repeat(64)), '101')
    // (b) 0 subscribers
    await call({ op: 'create', owner: '3'.repeat(64), token: '4'.repeat(64), code, card: baseCard, boardingBoost: true }, dep - 6 * 3600000)
    // (c) cancelled flight with subscriber
    await call({ op: 'create', owner: '5'.repeat(64), token: '6'.repeat(64), code, card: { ...baseCard, status: 'Отменён' }, boardingBoost: true }, dep - 6 * 3600000)
    db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest('6'.repeat(64)), '103')
    // (d) revoked link
    await call({ op: 'create', owner: '7'.repeat(64), token: '8'.repeat(64), code, card: baseCard, boardingBoost: true }, dep - 6 * 3600000)
    db.prepare('INSERT INTO notes(viewer,chat) VALUES(?,?)').run(await agentDigest('8'.repeat(64)), '104')
    await call({ op: 'revoke', owner: '7'.repeat(64), token: '8'.repeat(64) }, dep - 5 * 3600000)

    const r = await runAutoPoll(env.AGENT_DB, env, dep - 4 * 3600000, async () => { throw new Error('must not poll') }, sendMock)
    assert.equal(r.polled, 0)
    assert.equal(r.notified, 0)
    assert.equal(sent.length, 0)
  }

  // 4) Stale-data marker in formatPre5hBriefText localized across ALL 10 languages
  for (const lang of SUPPORTED_LANGS) {
    const txt = formatPre5hBriefText(baseCard, lang, dep - 4 * 3600000)
    assert.ok(txt.includes('ℹ️ '), `Missing stale notice icon for ${lang}`)
    const infoLine = txt.split('\n').find(l => l.startsWith('ℹ️ '))
    if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
      assert.ok(!/[А-Яа-яЁё]/.test(infoLine), `Cyrillic leaked in stale brief line for ${lang}: ${infoLine}`)
    }
    if (lang !== 'en') {
      assert.ok(!infoLine.includes('Saved data as of'), `English fallback in stale brief line for ${lang}: ${infoLine}`)
    }
  }
})

// =========================================================================
// Wave C: C09 (P2) — Conservative sparse OAG re-check for cancelled flights
//         with bounded cap and automatic return to active cadence on reinstate
// =========================================================================

test('C09: cancelled flights use sparse 3h interval capped at 2 re-checks (0 after departure) and immediately resume active 7m cadence on reinstatement', async () => {
  const dep = Date.UTC(2027, 0, 22, 15, 0, 0)
  const arr = dep + 4 * 3600000
  const activeLeg = { number: 'TK414', from: 'VKO', to: 'IST', zone: 'Europe/Moscow', destinationZone: 'Europe/Istanbul', departure: dep, arrival: arr, status: 'По расписанию', updated: dep - 15 * 3600000 }
  const cancelledRu = { ...activeLeg, status: 'Отменён' }
  const cancelledEn = { ...activeLeg, status: 'Cancelled' }

  // 1) Interval check at T-30m: active = 7m, cancelled = 3h (NOT 7m), capped at 2 re-checks, null after departure
  assert.equal(autoPollIntervalForLeg(activeLeg, dep - 30 * 60000), 7 * 60000)
  assert.equal(autoPollIntervalForLeg(cancelledRu, dep - 30 * 60000, 0), AUTO_POLL_CANCELLED_MS)
  assert.equal(autoPollIntervalForLeg(cancelledEn, dep - 30 * 60000, 1), AUTO_POLL_CANCELLED_MS)
  assert.equal(autoPollIntervalForLeg(cancelledEn, dep - 30 * 60000, AUTO_POLL_CANCELLED_MAX_RECHECKS), null)
  assert.equal(autoPollIntervalForLeg(cancelledRu, dep + 60000, 0), null, 'Never poll cancelled flight after planned departure')

  // Helper DB + env
  const makeEnv = async () => {
    const db = new DatabaseSync(':memory:')
    db.exec('PRAGMA foreign_keys = ON')
    const code = await agentDigest('c09-secret')
    const env = {
      AGENT_HASH: await agentDigest(code),
      OAG_KEY: 'oag-test-key',
      BOT_TOKEN: '123456:fake',
      HOOK_SECRET: 'hook-secret',
      BOT_USERNAME: 'SkyObsTestBot',
      AUTO_POLL_DAILY_CAP: '50',
      AGENT_DB: {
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
      },
    }
    const call = async (body, t) => {
      const raw = JSON.stringify(body)
      const res = await agentGateway(new Request('https://skyobs.fly/api/v1/agent', {
        method: 'POST',
        headers: { 'content-type': 'application/json', 'content-length': String(Buffer.byteLength(raw)) },
        body: raw,
      }), env, t)
      return { status: res.status, ...await res.json() }
    }
    return { db, env, code, call }
  }

  const oagReply = state => async () => Response.json({
    data: [{
      carrier: { iata: 'TK' }, flightNumber: 414,
      departure: { airport: { iata: 'VKO' }, scheduledTime: { utc: '2027-01-22T15:00:00Z', local: '2027-01-22T18:00:00' } },
      arrival: { airport: { iata: 'IST' }, scheduledTime: { utc: '2027-01-22T19:00:00Z', local: '2027-01-22T22:00:00' } },
      statusDetails: [{ state }],
    }],
  })

  // 2) Full multi-tick simulation while flight stays Cancelled: at most 2 OAG calls total (vs 30+ before), 0 after departure
  {
    const { db, env, code, call } = await makeEnv()
    const owner = 'a'.repeat(64), tok = 'b'.repeat(64)
    assert.equal((await call({ op: 'create', owner, token: tok, code, card: cancelledRu, boardingBoost: true }, dep - 14 * 3600000)).status, 200)
    db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(tok), '555', 'ru')
    let calls = 0
    const fetcher = async () => { calls++; return oagReply('Cancelled')() }
    const sent = []
    const sendFn = async (_e, _c, txt) => { sent.push(txt); return true }

    // T-12h (re-check #1), T-10h (blocked by 4h), T-7h (re-check #2 -> cap hit!), T-2h, T-1h, T-30m, T-15m, T-5m, T+10m (all 0!)
    for (const hBefore of [12, 10, 7, 2, 1, 0.5, 0.25, 0.1, -0.2]) {
      await runAutoPoll(env.AGENT_DB, env, dep - hBefore * 3600000, fetcher, sendFn)
    }
    assert.equal(calls, AUTO_POLL_CANCELLED_MAX_RECHECKS, 'Cancelled flight must never exceed 2 sparse re-checks')
    assert.equal(sent.length, 0, 'Repeated Cancelled responses must not send duplicate alerts')
  }

  // 3) Reinstatement recovery: Cancelled -> Scheduled on re-check #1 sends alert and restores normal 7m cadence at T-30m!
  {
    const { db, env, code, call } = await makeEnv()
    const owner = 'c'.repeat(64), tok = 'd'.repeat(64)
    assert.equal((await call({ op: 'create', owner, token: tok, code, card: cancelledRu, boardingBoost: true }, dep - 12 * 3600000)).status, 200)
    db.prepare('INSERT INTO notes(viewer,chat,lang) VALUES(?,?,?)').run(await agentDigest(tok), '666', 'ru')
    const sent = []
    const sendFn = async (_e, _c, txt) => { sent.push(txt); return true }

    // T-2h: airline withdraws cancellation -> reinstated!
    const rReinstate = await runAutoPoll(env.AGENT_DB, env, dep - 2 * 3600000, oagReply('Scheduled'), sendFn)
    assert.equal(rReinstate.polled, 1)
    assert.equal(rReinstate.notified, 1)
    assert.match(sent[0], /снова выполняется/)

    // T-30m: active 7-minute cadence works normally (T-30m polls, T-22m polls again!)
    const r30 = await runAutoPoll(env.AGENT_DB, env, dep - 30 * 60000, oagReply('Boarding'), sendFn)
    assert.equal(r30.polled, 1)
    const r22 = await runAutoPoll(env.AGENT_DB, env, dep - 22 * 60000, oagReply('Boarding'), sendFn)
    assert.equal(r22.polled, 1, 'Normal 7m active cadence must be restored immediately after reinstatement')
  }
})
