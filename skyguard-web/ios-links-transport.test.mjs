import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import {
  PUBLIC_APP_ORIGIN,
  publicAppOrigin,
  publicAppUrl,
  resolveTransportMode,
  canNativeShare,
} from './ios-bridge.mjs'
import { createPersonalClient, explain } from './api-client.mjs'
import { readLocalKeys, saveLocalKey, removeLocalKey, transportHelp } from './sources.mjs'
import { encodeApiKeys, decodeApiKeys } from './skyobs-backup.mjs'

const ALL_10_LOCALES = ['ru', 'en', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn', 'cnr-Latn', 'cnr-Cyrl']

function makeStore(initial = {}) {
  const map = new Map(Object.entries(initial))
  return {
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) { map.set(String(k), String(v)) },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

test('publicAppOrigin and publicAppUrl never emit capacitor:// schemes and preserve localhost/custom origins', () => {
  const iosDoc = { documentElement: { dataset: { platform: 'ios' } } }
  const iosWin = { Capacitor: { isNativePlatform: () => true, Plugins: { Share: { share: async () => {} } } } }
  const webDoc = { documentElement: { dataset: {} } }
  const webWin = {}

  // Native iOS under capacitor://skyobs.local ALWAYS produces https://skyobs.fly
  const capLoc = { protocol: 'capacitor:', origin: 'capacitor://skyobs.local' }
  assert.equal(publicAppOrigin(capLoc, iosDoc, iosWin), PUBLIC_APP_ORIGIN)
  assert.equal(publicAppUrl('/#snapshot=abc', capLoc, iosDoc, iosWin), 'https://skyobs.fly/#snapshot=abc')
  assert.equal(publicAppUrl('/track#tok123', capLoc, iosDoc, iosWin), 'https://skyobs.fly/track#tok123')
  assert.equal(publicAppUrl('/#flight=grant1', capLoc, iosDoc, iosWin), 'https://skyobs.fly/#flight=grant1')
  assert.equal(publicAppUrl('/', capLoc, iosDoc, iosWin), 'https://skyobs.fly/')
  assert.equal(canNativeShare(iosDoc, iosWin), true)

  // Non-http schemes (ionic://, file://) also fall back to https://skyobs.fly
  assert.equal(publicAppOrigin({ protocol: 'ionic:', origin: 'ionic://localhost' }, webDoc, webWin), PUBLIC_APP_ORIGIN)
  assert.equal(publicAppOrigin({ protocol: 'file:', origin: 'null' }, webDoc, webWin), PUBLIC_APP_ORIGIN)

  // Cloudflare Pages preview normalizes to https://skyobs.fly
  assert.equal(publicAppOrigin({ protocol: 'https:', origin: 'https://skyobs.pages.dev' }, webDoc, webWin), PUBLIC_APP_ORIGIN)
  assert.equal(publicAppOrigin({ protocol: 'https:', origin: 'https://skyobs.fly' }, webDoc, webWin), PUBLIC_APP_ORIGIN)

  // Local dev and self-hosted origins are preserved on Web
  assert.equal(publicAppOrigin({ protocol: 'http:', origin: 'http://127.0.0.1:4173' }, webDoc, webWin), 'http://127.0.0.1:4173')
  assert.equal(publicAppOrigin({ protocol: 'http:', origin: 'http://localhost:8080' }, webDoc, webWin), 'http://localhost:8080')
  assert.equal(publicAppOrigin({ protocol: 'https:', origin: 'https://flights.example.com' }, webDoc, webWin), 'https://flights.example.com')

  // Guard against regressions in app.mjs / agent.mjs / prepare-web.py
  const appSrc = readFileSync(new URL('./app.mjs', import.meta.url), 'utf8')
  const agentSrc = readFileSync(new URL('./agent.mjs', import.meta.url), 'utf8')
  assert.equal(appSrc.includes("location.origin+'/#snapshot="), false)
  assert.equal(appSrc.includes("location.origin+'/#flight="), false)
  assert.equal(agentSrc.includes("['https://skyobs.fly','https://skyobs.pages.dev'].includes(location.origin)"), false)
})

test('native iOS enforces direct transport across all 8 providers, key save/replace/delete, and Web .skyobs-keys import without restart', async () => {
  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  const prevLs = globalThis.localStorage
  try {
    const ls = makeStore()
    const iosDoc = { documentElement: { dataset: { platform: 'ios' } } }
    const iosWin = {
      localStorage: ls,
      dispatchEvent() {},
      Capacitor: { isNativePlatform: () => true, Plugins: {} },
    }
    globalThis.document = iosDoc
    globalThis.window = iosWin
    globalThis.localStorage = ls

    assert.equal(resolveTransportMode('gateway', iosDoc, iosWin), 'direct')
    assert.equal(resolveTransportMode('direct', iosDoc, iosWin), 'direct')

    // 1. Simulate importing a Web .skyobs-keys backup where every key had mode='gateway'
    const webKeys = {
      skylink: { key: 'sk_live_1234567890abcdef', mode: 'gateway' },
      oag: { key: 'oag_sub_key_1234567890', mode: 'gateway' },
      rapid: { key: 'rapid_key_1234567890abcd', mode: 'gateway' },
      variflight_mcp: { key: 'vf_usr_1234567890abcdef', mode: 'gateway' },
      variflight: { key: 'vf_api_key_1234567890ab', mode: 'gateway' },
      yandex: { key: 'ya_rasp_key_1234567890ab', mode: 'gateway' },
      sky: { key: 'opensky_token_1234567890', mode: 'gateway' },
    }
    const enc = await encodeApiKeys(webKeys, 'skyobs-ios-keys-2027')
    const decoded = await decodeApiKeys(enc, 'skyobs-ios-keys-2027')

    const seenUrls = []
    const mockFetch = async (url) => {
      const u = String(url)
      seenUrls.push(u)
      assert.equal(u.startsWith('/api/v1/'), false, `iOS must NEVER hit relative gateway URL: ${u}`)
      assert.ok(u.startsWith('https://'), `iOS direct request must be HTTPS: ${u}`)
      return new Response(JSON.stringify({}), { status: 404, headers: { 'Content-Type': 'application/json' } })
    }
    const budgetLs = makeStore()
    const client = createPersonalClient(mockFetch, () => 1798848000000, budgetLs)

    for (const [src, entry] of Object.entries(decoded)) {
      // Even when caller passes 'gateway', native iOS immediately forces 'direct' with zero restart!
      client.replace(src, entry.key, entry.mode)
      assert.equal(client.mode(src), 'direct', `${src} must run in direct mode on iOS`)
      assert.equal(saveLocalKey(src, entry.key, entry.mode, ls), true)
    }

    // Stored keys read back as direct
    const reloaded = readLocalKeys(ls)
    for (const src of Object.keys(webKeys)) {
      assert.equal(reloaded[src]?.mode, 'direct', `Reloaded ${src} must stay direct on iOS`)
    }

    // Exercise ALL 8 providers (7 keyed + public adsb) through mock fetcher
    const probes = [
      ['skylink', { number: 'TK410', date: '2027-01-02' }],
      ['oag', { number: 'TK410', date: '2027-01-02' }],
      ['rapid', { number: 'TK410', date: '2027-01-02' }],
      ['variflight_mcp', { number: 'TK410', date: '2027-01-02' }],
      ['variflight', { number: 'TK410', date: '2027-01-02' }],
      ['yandex', { station: 'SVO', date: '2027-01-02', event: 'departure' }],
      ['sky', { hex: '406531' }],
      ['adsb', { hex: '406531' }],
    ]
    for (const [provider, args] of probes) {
      const before = seenUrls.length
      await client.run(provider, args)
      assert.ok(seenUrls.length > before, `Expected direct HTTPS request for ${provider}`)
    }
    assert.equal(seenUrls.some(u => u.includes('/api/v1/')), false)

    // Replace & remove key lifecycle
    assert.equal(saveLocalKey('oag', 'oag_new_key_0987654321', 'gateway', ls), true)
    assert.equal(readLocalKeys(ls).oag.key, 'oag_new_key_0987654321')
    assert.equal(readLocalKeys(ls).oag.mode, 'direct')
    assert.equal(removeLocalKey('oag', ls), true)
    assert.equal(readLocalKeys(ls).oag, undefined)
  } finally {
    globalThis.document = prevDoc
    globalThis.window = prevWin
    globalThis.localStorage = prevLs
  }
})

test('iOS transport help and network error hints avoid CORS/gateway advice across all 10 languages', () => {
  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  try {
    globalThis.document = { documentElement: { dataset: { platform: 'ios' } } }
    globalThis.window = { Capacitor: { isNativePlatform: () => true } }

    const enHelp = transportHelp('oag', true, 'skyobs.local', true, 'en')
    const enNet = explain('oag', { status: 503, error: 'network' }, 'direct', 'en')
    const enDirOnly = explain('oag', { status: 503, error: 'ios_direct_only' }, 'direct', 'en')
    assert.equal(enHelp.blocked, false)
    assert.equal(/via SkyObs|Через SkyObs/i.test(enNet), false)

    for (const lang of ALL_10_LOCALES) {
      const h = transportHelp('oag', true, 'skyobs.local', true, lang)
      const net = explain('oag', { status: 503, error: 'network' }, 'direct', lang)
      const dirOnly = explain('oag', { status: 503, error: 'ios_direct_only' }, 'direct', lang)
      assert.ok(h.label && h.text, `Missing iOS transportHelp for ${lang}`)
      assert.equal(h.blocked, false)
      assert.ok(net.includes('OAG'), `Provider name missing in iOS network error for ${lang}: ${net}`)
      assert.equal(/via SkyObs|Через SkyObs/i.test(net), false, `Misleading gateway hint on iOS for ${lang}: ${net}`)
      assert.ok(dirOnly && dirOnly.length > 10)
      if (lang !== 'en') {
        assert.notEqual(h.text, enHelp.text, `Untranslated iOS transportHelp for ${lang}`)
        assert.notEqual(net, enNet, `Untranslated iOS network hint for ${lang}`)
        assert.notEqual(dirOnly, enDirOnly, `Untranslated ios_direct_only for ${lang}`)
      }
    }
  } finally {
    globalThis.document = prevDoc
    globalThis.window = prevWin
  }
})
