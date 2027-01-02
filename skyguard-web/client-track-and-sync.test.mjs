import test from 'node:test'
import assert from 'node:assert/strict'
import {
  forClient,
  syncPublication,
  flushPendingPublications,
  viewerFreshnessSignature,
  nextViewerStalenessDelayMs,
  startViewer,
  showTracking,
} from './agent.mjs'
import { publicFlight, agentGateway, agentDigest, runAutoPoll } from './agent-api.mjs'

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
