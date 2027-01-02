import test from 'node:test'
import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import vm from 'node:vm'

const webDir = fileURLToPath(new URL('.', import.meta.url))

function collectStaticModuleGraph(entries) {
  const visited = new Set()
  const stack = [...entries]
  while (stack.length) {
    const file = stack.pop()
    if (visited.has(file)) continue
    visited.add(file)
    const full = join(webDir, file)
    assert.ok(existsSync(full), `Missing static module ${file}`)
    const src = readFileSync(full, 'utf8')
    for (const match of src.matchAll(/(?:from|import)\s+['"]\.\/([^'"]+)['"]/g)) {
      stack.push(match[1])
    }
  }
  return visited
}

function parseCoreAssets(swSrc) {
  const m = /const CORE_ASSETS = \[([\s\S]*?)\]/.exec(swSrc)
  assert.ok(m, 'CORE_ASSETS must be defined in sw.js')
  return [...m[1].matchAll(/'([^']+)'/g)].map(x => x[1])
}

function runSwSandbox({ fetchImpl, initialCaches = {} }) {
  const swSrc = readFileSync(join(webDir, 'sw.js'), 'utf8')
  const store = new Map()
  for (const [name, entries] of Object.entries(initialCaches)) {
    store.set(name, new Map(Object.entries(entries)))
  }

  const normalizeKey = req => {
    const raw = typeof req === 'string' ? req : req.url
    const u = new URL(raw, 'https://skyobs.fly')
    return u.pathname
  }

  const cachesApi = {
    async open(name) {
      if (!store.has(name)) store.set(name, new Map())
      const bucket = store.get(name)
      return {
        async put(req, res) { bucket.set(normalizeKey(req), res) },
        async add(req) {
          const res = await fetchImpl(req)
          if (!res?.ok) throw new Error(`HTTP ${res?.status}`)
          bucket.set(normalizeKey(req), res)
        },
        async match(req, opts = {}) {
          const key = opts.ignoreSearch ? normalizeKey(req) : (typeof req === 'string' ? req : req.url)
          return bucket.get(key)
        },
      }
    },
    async keys() { return [...store.keys()] },
    async delete(name) { return store.delete(name) },
    async match(req, opts = {}) {
      const key = opts.ignoreSearch ? normalizeKey(req) : (typeof req === 'string' ? req : req.url)
      for (const bucket of store.values()) {
        if (bucket.has(key)) return bucket.get(key)
      }
      return undefined
    },
  }

  const listeners = new Map()
  let skipWaitingCalled = false
  let clientsClaimCalled = false

  const selfObj = {
    location: { origin: 'https://skyobs.fly' },
    addEventListener(type, fn) { listeners.set(type, fn) },
    async skipWaiting() { skipWaitingCalled = true },
    clients: { async claim() { clientsClaimCalled = true } },
  }

  const ctx = vm.createContext({
    self: selfObj,
    caches: cachesApi,
    fetch: fetchImpl,
    URL,
    Promise,
    Error,
  })
  vm.runInContext(swSrc, ctx)

  const dispatchLifecycle = async type => {
    const fn = listeners.get(type)
    assert.ok(fn, `Missing ${type} listener`)
    let promise = Promise.resolve()
    fn({ waitUntil(p) { promise = p } })
    await promise
  }

  const dispatchFetch = async (url, { method = 'GET', mode = 'cors' } = {}) => {
    const fn = listeners.get('fetch')
    let responded = false
    let result = null
    fn({
      request: { url, method, mode },
      respondWith(p) { responded = true; result = p },
    })
    return { responded, response: responded ? await result : null }
  }

  return {
    store,
    dispatchLifecycle,
    dispatchFetch,
    get skipWaitingCalled() { return skipWaitingCalled },
    get clientsClaimCalled() { return clientsClaimCalled },
  }
}

test('E03: sw.js CORE_ASSETS covers 100% of static ES modules reachable from app.mjs and track.mjs plus shell assets', () => {
  const swSrc = readFileSync(join(webDir, 'sw.js'), 'utf8')
  const coreAssets = parseCoreAssets(swSrc)
  const coreSet = new Set(coreAssets)

  // Every static ES module reachable from app.mjs and track.mjs must be in CORE_ASSETS
  const graph = collectStaticModuleGraph(['app.mjs', 'track.mjs'])
  assert.ok(graph.size >= 38, `Expected full app+track ES graph, got ${graph.size}`)
  for (const mod of graph) {
    assert.ok(coreSet.has('/' + mod), `Missing static ES module in sw.js CORE_ASSETS: /${mod}`)
  }

  // Explicitly assert critical audit-listed modules are present
  for (const critical of ['/ios-bridge.mjs', '/agent.mjs', '/trip-events.mjs', '/normalize.mjs', '/i18n-bcsm.mjs', '/i18n-de-es.mjs', '/catalog.json', '/visa-rules.json', '/index.html', '/track.html', '/style.css', '/theme.js']) {
    assert.ok(coreSet.has(critical), `Critical offline asset missing: ${critical}`)
  }

  // Every listed asset (except '/') must exist on disk
  for (const entry of coreAssets) {
    if (entry === '/') continue
    assert.ok(existsSync(join(webDir, entry.slice(1))), `Non-existent asset in sw.js CORE_ASSETS: ${entry}`)
  }
  assert.ok(!swSrc.includes('Promise.allSettled'), 'Install must be atomic (no Promise.allSettled)')
})

test('E03: first visit -> airplane mode -> cold offline start serves full shell & versioned modules; /api/v1/* stays uncached', async () => {
  let online = true
  const makeResp = body => ({ ok: true, status: 200, type: 'basic', body, clone() { return makeResp(body) } })
  const sw = runSwSandbox({
    fetchImpl: async req => {
      if (!online) throw new Error('NetworkError: offline')
      const url = typeof req === 'string' ? req : req.url
      return makeResp(`asset:${url}`)
    },
    initialCaches: {
      'skyobs-shell-v1.4.4': { '/index.html': makeResp('old-index') },
      'other-origin-app-v1': { '/notes': makeResp('keep-me') },
    },
  })

  await sw.dispatchLifecycle('install')
  assert.equal(sw.skipWaitingCalled, true)
  await sw.dispatchLifecycle('activate')
  assert.equal(sw.clientsClaimCalled, true)

  // Old SkyObs cache deleted; unrelated origin cache preserved!
  assert.equal(sw.store.has('skyobs-shell-v1.4.4'), false, 'Old SkyObs cache must be removed')
  assert.equal(sw.store.has('other-origin-app-v1'), true, 'Unrelated origin caches must NEVER be deleted')

  // Switch to airplane mode (offline cold start)
  online = false
  for (const reqUrl of [
    'https://skyobs.fly/',
    'https://skyobs.fly/index.html',
    'https://skyobs.fly/app.mjs?v=1234abcd',
    'https://skyobs.fly/style.css?v=1234abcd',
    'https://skyobs.fly/theme.js?v=1234abcd',
    'https://skyobs.fly/ios-bridge.mjs',
    'https://skyobs.fly/agent.mjs',
    'https://skyobs.fly/trip-events.mjs',
    'https://skyobs.fly/normalize.mjs',
    'https://skyobs.fly/i18n-bcsm.mjs',
    'https://skyobs.fly/i18n-de-es.mjs',
    'https://skyobs.fly/catalog.json',
  ]) {
    const { responded, response } = await sw.dispatchFetch(reqUrl)
    assert.equal(responded, true, `SW must handle ${reqUrl}`)
    assert.ok(response && response.ok, `Cold offline start must serve ${reqUrl} from cache`)
  }

  // Navigation fallback to /index.html in airplane mode
  const nav = await sw.dispatchFetch('https://skyobs.fly/unknown-spa-path', { mode: 'navigate' })
  assert.ok(nav.response && nav.response.body === 'asset:/index.html')

  // /api/v1/* must NEVER be intercepted or cached
  const api = await sw.dispatchFetch('https://skyobs.fly/api/v1/health')
  assert.equal(api.responded, false, '/api/v1/* must bypass SW cache')
})

test('E03: single-module fetch failure aborts SW install cleanly, does not skipWaiting, and preserves previous working cache', async () => {
  const makeResp = body => ({ ok: true, status: 200, type: 'basic', body, clone() { return makeResp(body) } })
  const sw = runSwSandbox({
    fetchImpl: async url => {
      if (String(url).includes('/agent.mjs')) return { ok: false, status: 503, type: 'basic' }
      return makeResp(`asset:${url}`)
    },
    initialCaches: {
      'skyobs-shell-v1.4.4': { '/index.html': makeResp('working-prev-index') },
      'unrelated-cache': { '/x': makeResp('unrelated') },
    },
  })

  await assert.rejects(() => sw.dispatchLifecycle('install'), /Failed to precache \/agent\.mjs/)
  assert.equal(sw.skipWaitingCalled, false, 'Failed install must NOT call skipWaiting()')
  assert.equal(sw.store.has('skyobs-shell-v1.4.5-full'), false, 'Incomplete new cache must be deleted on failure')
  assert.equal(sw.store.has('skyobs-shell-v1.4.4'), true, 'Previous working SkyObs cache must remain intact')
  assert.equal(sw.store.has('unrelated-cache'), true, 'Unrelated cache must remain intact')
})

test('Wave F (F03): sw.js covers HTML + local static assets, rejects failed /app.mjs install without deleting caches, and app.mjs skips Capacitor & Telegram Mini App', async () => {
  const swSrc = readFileSync(join(webDir, 'sw.js'), 'utf8')
  const coreSet = new Set(parseCoreAssets(swSrc))

  // Verify every local static asset referenced by index.html & track.html is precached
  for (const htmlFile of ['index.html', 'track.html']) {
    assert.ok(coreSet.has('/' + htmlFile), `Missing /${htmlFile} in CORE_ASSETS`)
    const html = readFileSync(join(webDir, htmlFile), 'utf8')
    for (const m of html.matchAll(/(?:src|href)=["'](\/[^"'?#]+)/g)) {
      const ref = m[1]
      if (ref.startsWith('/api/')) continue
      if (existsSync(join(webDir, ref.slice(1)))) {
        assert.ok(coreSet.has(ref), `Static asset ${ref} referenced by ${htmlFile} missing from sw.js CORE_ASSETS`)
      }
    }
  }

  // Registration guard in app.mjs excludes Capacitor and active Telegram Mini App
  const appSrc = readFileSync(join(webDir, 'app.mjs'), 'utf8')
  assert.match(appSrc, /!window\.Telegram\?\.WebApp\?\.initData&&!window\.Capacitor&&\/\^https\?:\$\/\.test\(location\.protocol\)/)

  // Failing /app.mjs precache aborts install cleanly: no skipWaiting, no /app.mjs cached, old & foreign caches intact
  const makeResp = body => ({ ok: true, status: 200, type: 'basic', body, clone() { return makeResp(body) } })
  const sw = runSwSandbox({
    fetchImpl: async url => {
      if (String(url).includes('/app.mjs')) throw new Error('offline')
      return makeResp(`asset:${url}`)
    },
    initialCaches: {
      'skyobs-shell-old': { '/index.html': makeResp('prev-ok') },
      'unrelated-cache': { '/other': makeResp('foreign') },
    },
  })
  await assert.rejects(() => sw.dispatchLifecycle('install'), /offline/)
  assert.equal(sw.skipWaitingCalled, false)
  assert.equal(sw.store.has('skyobs-shell-v1.4.5-full'), false)
  assert.equal(sw.store.has('skyobs-shell-old'), true)
  assert.equal(sw.store.has('unrelated-cache'), true)
})
