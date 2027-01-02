import test from 'node:test'
import assert from 'node:assert/strict'
import {
  STORAGE_KEYS,
  IOS_MIRROR_KEYS,
  IOS_HYDRATED_SENTINEL,
  IOS_HYDRATED_CATEGORIES_KEY,
  IOS_MIRROR_STATUS_KEY,
  IOS_RECOVERY_SNAPSHOT_PREFIX,
  IOS_LARGE_MIRROR_DIR,
  MAX_PREF_MIRROR_BYTES,
  utf8ByteLength,
  getIosMirrorProtectionStatus,
  formatIosMirrorStatus,
  classifyStorageError,
  storageErrorMessage,
  readLocalJson,
  writeLocalItem,
  removeLocalItem,
  mirrorIosStorage,
  restoreIosMirroredStorage,
  syncAllIosStorageToPreferences,
} from './storage-io.mjs'
import {
  TRIP_EVENTS_STORAGE_KEY,
  loadTripEvents,
  upsertTripEvent,
  upsertTripEventResult,
  removeTripEventResult,
  mergeTripEventsFromBackup,
  mergeTripEventsFromBackupResult,
  saveTripDoc,
  getTripDoc,
  deleteTripDoc,
} from './trip-events.mjs'
import {
  PASS_STORE,
  loadPasses,
  savePasses,
  restorePassesFromBackup,
  restorePassesFromBackupResult,
} from './wallet.mjs'
import {
  BAGGAGE_STORAGE_KEY,
  loadBaggageItems,
  saveBaggageItems,
  saveBaggageItemsResult,
} from './baggage.mjs'
import { initIosNative } from './ios-bridge.mjs'
import { readStored, damagedRecords, damagedRawSnapshots, canSafelyOverwriteStored } from './model.mjs'
import { applyWalletBackupRestore } from './wallet-backup-flow.mjs'
import { tr } from './i18n.mjs'

const ALL_10_LOCALES = ['ru', 'en', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn', 'cnr-Latn', 'cnr-Cyrl']

function makeMemoryStorage({ failSet = null, failGet = null } = {}) {
  const map = new Map()
  return {
    _map: map,
    getItem(k) {
      if (failGet) failGet(k)
      return map.has(k) ? map.get(k) : null
    },
    setItem(k, v) {
      if (failSet) failSet(k, v)
      map.set(String(k), String(v))
    },
    removeItem(k) {
      map.delete(String(k))
    },
    clear() {
      map.clear()
    },
  }
}

function makeIosEnv({ localStorage, prefsMap = new Map(), fsMap = new Map() } = {}) {
  const ls = localStorage || makeMemoryStorage()
  const listeners = new Map()
  const doc = { documentElement: { dataset: { platform: 'ios', theme: 'light', shape: 'soft' } } }
  const win = {
    localStorage: ls,
    dispatchEvent() {},
    Capacitor: {
      isNativePlatform: () => true,
      Plugins: {
        Preferences: {
          async get({ key }) {
            return { value: prefsMap.has(key) ? prefsMap.get(key) : null }
          },
          async set({ key, value }) {
            prefsMap.set(key, String(value))
          },
          async remove({ key }) {
            prefsMap.delete(key)
          },
        },
        Filesystem: {
          async writeFile({ path, data }) {
            fsMap.set(path, String(data))
          },
          async rename({ from, to }) {
            if (!fsMap.has(from)) throw Error('ENOENT')
            fsMap.set(to, fsMap.get(from))
            fsMap.delete(from)
          },
          async readFile({ path }) {
            if (!fsMap.has(path)) throw Error('ENOENT')
            return { data: fsMap.get(path) }
          },
          async deleteFile({ path }) {
            fsMap.delete(path)
          },
        },
        App: {
          addListener(evt, cb) {
            listeners.set(evt, cb)
          },
        },
        StatusBar: { async setStyle() {} },
        SplashScreen: { async hide() {} },
      },
    },
  }
  return { doc, win, ls, prefsMap, fsMap, listeners }
}

test('iOS storage mirror uses canonical keys, restores after WebView wipe, migrates legacy key, and never resurrects deleted items', async () => {
  assert.equal(TRIP_EVENTS_STORAGE_KEY, 'skyobs.tripEvents.v1')
  assert.equal(TRIP_EVENTS_STORAGE_KEY, STORAGE_KEYS.TRIP_EVENTS)
  assert.equal(PASS_STORE, STORAGE_KEYS.PASSES)
  assert.equal(BAGGAGE_STORAGE_KEY, STORAGE_KEYS.BAGGAGE)
  for (const key of [
    'skyguard-web-v1',
    'skyobs-history-1',
    'skyobs_passes_v1',
    'skyobs.tripEvents.v1',
    'skyobs.baggage.v1',
    'skyobs.tickets.v1',
    'skyobs.travelWallet.v1',
    'skyobs.loungeCards.v1',
    'skyobs.guestPasses.v1',
    'skyobs.tripGroups.v1',
    'skyobs_fav_airports_v1',
    'skyobs_docs_profile_v1',
    'skyobs.lang.v1',
    'skyobs-theme',
    'skyobs-shape',
    'skyobs-modules-v1',
    'skyobs.disabledSources.v1',
    'skyobs.skylink.budget.v1',
    'skyobs.vfmcp.budget.v1',
    'skyobs.ios.reminders.v1',
  ]) {
    assert.ok(IOS_MIRROR_KEYS.includes(key), `Missing mirror key: ${key}`)
  }

  const prevWin = globalThis.window
  const prevDoc = globalThis.document
  const prevLs = globalThis.localStorage
  try {
    // 1. Cold start after WebView wipe with legacy skyobs_trip_events_v1 + full user datasets in Preferences
    const prefsMap = new Map([
      ['skyguard-web-v1', JSON.stringify([{ number: 'TK410', from: 'VKO', to: 'IST' }])],
      ['skyobs_trip_events_v1', JSON.stringify([{ id: 'h1', kind: 'hotel', title: 'Legacy Hotel', startDate: '2027-06-01' }])],
      ['skyobs_passes_v1', JSON.stringify([{ id: 'p1', number: 'TK410' }])],
      ['skyobs.baggage.v1', JSON.stringify([{ id: 'b1', passId: 'p1', label: 'Red Case' }])],
      ['skyobs.tickets.v1', JSON.stringify([{ id: 't1', flightNumber: 'TK410' }])],
      ['skyobs.loungeCards.v1', JSON.stringify([{ id: 'l1', service: 'Priority Pass' }])],
      ['skyobs.travelWallet.v1', JSON.stringify([{ id: 'tw1', title: 'Insurance' }])],
      ['skyobs.lang.v1', 'sr-Latn'],
    ])
    const env = makeIosEnv({ prefsMap })
    globalThis.window = env.win
    globalThis.document = env.doc
    globalThis.localStorage = env.ls

    let restoredCbCalled = false
    await initIosNative({ onRestored: () => { restoredCbCalled = true } }, env.doc, env.win)
    assert.equal(restoredCbCalled, true)
    assert.equal(env.ls.getItem(IOS_HYDRATED_SENTINEL), '1')
    assert.ok(env.ls.getItem(TRIP_EVENTS_STORAGE_KEY)?.includes('Legacy Hotel'))
    assert.equal(prefsMap.has('skyobs_trip_events_v1'), false, 'Legacy key should be cleaned up after migration')
    assert.ok(prefsMap.get(TRIP_EVENTS_STORAGE_KEY)?.includes('Legacy Hotel'))
    assert.equal(env.ls.getItem('skyobs.lang.v1'), 'sr-Latn')

    // 2. Delete booking & verify it NEVER resurrects on next launch OR after a subsequent WebView wipe
    const rmRes = removeTripEventResult('h1')
    assert.equal(rmRes.ok, true)
    assert.equal(loadTripEvents().length, 0)
    await new Promise(r => setTimeout(r, 10))
    assert.equal(prefsMap.get(TRIP_EVENTS_STORAGE_KEY), '[]')

    // Also delete a key explicitly via removeLocalItem and verify Preferences removes it
    removeLocalItem(STORAGE_KEYS.LOUNGE_CARDS, env.ls, env.win)
    await new Promise(r => setTimeout(r, 10))
    assert.equal(prefsMap.has(STORAGE_KEYS.LOUNGE_CARDS), false)

    // Simulate intact relaunch with stale Preferences entry trying to resurrect deleted key
    prefsMap.set(STORAGE_KEYS.LOUNGE_CARDS, JSON.stringify([{ id: 'ghost', service: 'Ghost Lounge' }]))
    const recIntact = await restoreIosMirroredStorage(env.doc, env.win)
    assert.equal(recIntact.restored, false)
    assert.equal(env.ls.getItem(STORAGE_KEYS.LOUNGE_CARDS), null, 'Intact WebView must NEVER resurrect deleted key')

    // Sync to Preferences on backgrounding clears stale Preferences copy
    await syncAllIosStorageToPreferences(env.win, env.doc)
    assert.equal(prefsMap.has(STORAGE_KEYS.LOUNGE_CARDS), false)

    // Simulate full WebView eviction AFTER deletion: h1 and lounge card stay deleted, baggage & passes recover
    env.ls.clear()
    const recAfterWipe = await restoreIosMirroredStorage(env.doc, env.win)
    assert.equal(recAfterWipe.restored, true)
    assert.equal(loadTripEvents().length, 0, 'Deleted booking must NOT resurrect after WebView wipe')
    assert.equal(env.ls.getItem(STORAGE_KEYS.LOUNGE_CARDS), null, 'Deleted lounge cards must NOT resurrect')
    assert.ok(env.ls.getItem(BAGGAGE_STORAGE_KEY)?.includes('Red Case'))

    // 3. Oversized payload (>512 KB) is rejected from Preferences
    const huge = 'x'.repeat(MAX_PREF_MIRROR_BYTES + 10)
    assert.equal(mirrorIosStorage(STORAGE_KEYS.FLIGHTS, huge, env.win), false)

    // 4. Binary PDF attachment mirrors to Capacitor Filesystem Directory.Data, NEVER Preferences!
    const pdfBytes = new Uint8Array([0x25, 0x50, 0x44, 0x46, 0x2d, 0x31, 0x2e, 0x37, 0x0a, 0x25, 0x45, 0x4f, 0x46])
    const savedDoc = await saveTripDoc('ev-pdf-1', pdfBytes, 'voucher.pdf', 'application/pdf')
    assert.equal(savedDoc, true)
    assert.equal([...prefsMap.keys()].some(k => k.includes('ev-pdf-1') || k.includes('doc')), false)
    assert.ok(env.fsMap.has('skyobs-trip-docs/ev-pdf-1.bin'))
    const restoredDoc = await getTripDoc('ev-pdf-1')
    assert.ok(restoredDoc)
    assert.equal(restoredDoc.name, 'voucher.pdf')
    assert.equal(restoredDoc.mime, 'application/pdf')
    await deleteTripDoc('ev-pdf-1')
    assert.equal(env.fsMap.has('skyobs-trip-docs/ev-pdf-1.bin'), false)
  } finally {
    globalThis.window = prevWin
    globalThis.document = prevDoc
    globalThis.localStorage = prevLs
  }
})

test('Web persistence never reports false success on QuotaExceededError, SecurityError, unavailable storage, or corrupt JSON', async () => {
  const prevLs = globalThis.localStorage
  const prevWin = globalThis.window
  const prevDoc = globalThis.document
  try {
    globalThis.window = undefined
    globalThis.document = undefined

    const quotaErr = () => {
      const e = new Error('Storage quota exceeded')
      e.name = 'QuotaExceededError'
      return e
    }
    const secErr = () => {
      const e = new Error('Access denied')
      e.name = 'SecurityError'
      return e
    }

    assert.equal(classifyStorageError(quotaErr()), 'quota')
    assert.equal(classifyStorageError(secErr()), 'security')
    assert.equal(classifyStorageError(new SyntaxError('Unexpected token')), 'corrupt')

    // 1. QuotaExceededError on upsertTripEvent, mergeTripEventsFromBackup, restorePassesFromBackup, saveBaggageItems
    let shouldFail = true
    const ls = makeMemoryStorage({
      failSet: () => { if (shouldFail) throw quotaErr() },
    })
    globalThis.localStorage = ls

    const upRes = upsertTripEventResult({ id: 'h-q1', kind: 'hotel', title: 'Grand Hotel', startDate: '2027-07-01' })
    assert.equal(upRes.ok, false)
    assert.equal(upRes.reason, 'quota')
    assert.equal(upRes.items.length, 0)
    assert.equal(upsertTripEvent({ id: 'h-q1', kind: 'hotel', title: 'Grand Hotel', startDate: '2027-07-01' }).length, 0)
    assert.equal(loadTripEvents().length, 0)

    const impRes = mergeTripEventsFromBackupResult([{ id: 'h-q2', kind: 'hotel', title: 'Backup Hotel', startDate: '2027-07-02' }])
    assert.equal(impRes.ok, false)
    assert.equal(impRes.added, 0)
    assert.equal(impRes.reason, 'quota')
    assert.equal(mergeTripEventsFromBackup([{ id: 'h-q2', kind: 'hotel', title: 'Backup Hotel', startDate: '2027-07-02' }]), 0)

    const passWire = [{ id: 'p-q1', raw: 'M1DOE/JOHN            EABC123 SVOISTTK 0410 182Y012A0001 100', number: 'TK410', from: 'SVO', to: 'IST', date: '2027-07-01' }]
    const pRes = restorePassesFromBackupResult(passWire)
    assert.equal(pRes.ok, false)
    assert.equal(pRes.count, 0)
    assert.equal(pRes.reason, 'quota')
    assert.equal(restorePassesFromBackup(passWire), 0)
    assert.equal(loadPasses().length, 0)

    const bagRes = saveBaggageItemsResult([{ id: 'b-q1', passId: 'p-q1', label: 'Carry-on' }])
    assert.equal(bagRes.ok, false)
    assert.equal(bagRes.reason, 'quota')
    assert.equal(saveBaggageItems([{ id: 'b-q1', passId: 'p-q1', label: 'Carry-on' }]).length, 0)
    assert.equal(loadBaggageItems().length, 0)

    // 2. Retry after quota clears succeeds cleanly
    shouldFail = false
    const retryUp = upsertTripEventResult({ id: 'h-q1', kind: 'hotel', title: 'Grand Hotel', startDate: '2027-07-01' })
    assert.equal(retryUp.ok, true)
    assert.equal(loadTripEvents().length, 1)
    assert.equal(restorePassesFromBackup(passWire), 1)
    assert.equal(loadPasses().length, 1)

    // 3. Failed delete preserves existing booking
    shouldFail = true
    const rmFail = removeTripEventResult('h-q1')
    assert.equal(rmFail.ok, false)
    assert.equal(rmFail.reason, 'quota')
    assert.equal(loadTripEvents().length, 1)

    // 4. Corrupt JSON read is explicitly distinguished
    ls._map.set('corrupt-key', '{not valid json')
    const badRead = readLocalJson('corrupt-key', [], ls)
    assert.equal(badRead.ok, false)
    assert.equal(badRead.reason, 'corrupt')
    assert.deepEqual(badRead.value, [])

    // 5. SecurityError & unavailable localStorage
    const secLs = makeMemoryStorage({ failSet: () => { throw secErr() }, failGet: () => { throw secErr() } })
    const wSec = writeLocalItem('k', 'v', secLs)
    assert.equal(wSec.ok, false)
    assert.equal(wSec.reason, 'security')
    const rSec = readLocalJson('k', [], secLs)
    assert.equal(rSec.ok, false)
    assert.equal(rSec.reason, 'security')

    globalThis.localStorage = null
    assert.equal(savePasses([{ id: 'p-null' }]), false)
    assert.equal(writeLocalItem('k', 'v', null).reason, 'unavailable')
  } finally {
    globalThis.localStorage = prevLs
    globalThis.window = prevWin
    globalThis.document = prevDoc
  }
})

test('storage error messages and retry/backup actions are localized across all 10 languages', () => {
  const reasons = ['quota', 'security', 'corrupt', 'idb', 'write']
  for (const reason of reasons) {
    const en = storageErrorMessage(reason, 'en')
    const ru = storageErrorMessage(reason, 'ru')
    assert.notEqual(en, ru)
    for (const lang of ALL_10_LOCALES) {
      const rendered = storageErrorMessage(reason, lang)
      assert.ok(rendered && rendered.length > 8, `Empty storage error for ${reason}/${lang}`)
      if (lang !== 'en') {
        assert.notEqual(rendered, en, `Untranslated English fallback for ${reason}/${lang}: ${rendered}`)
      }
    }
  }
  const retryEn = tr('Повторить', 'Retry', 'en')
  const backupEn = tr('Создать резервную копию', 'Create backup', 'en')
  for (const lang of ALL_10_LOCALES) {
    const r = tr('Повторить', 'Retry', lang)
    const b = tr('Создать резервную копию', 'Create backup', lang)
    assert.ok(r && b)
    if (lang !== 'en') {
      assert.notEqual(r, retryEn, `Untranslated Retry for ${lang}`)
      assert.notEqual(b, backupEn, `Untranslated Create backup for ${lang}`)
    }
  }
})

// =========================================================================
// Wave F — F04 + F05 + F06 + F11: Non-destructive per-category iOS restore,
// safe early writes, partial-failure retry & verify-before-delete legacy keys
// =========================================================================

test('Wave F (F04 + F05 + F06 + F11): iOS restore protects native backups across theme-only state, early writes, partial quota failure, background sync, and legacy migration failure', async () => {
  const { HISTORY: H, PASSES: P, THEME: T, TRIP_EVENTS: E } = STORAGE_KEYS
  const legacyKey = 'skyobs_trip_events_v1'
  const sampleHistory = JSON.stringify([{ day: '2026-12-31', from: 'JFK', to: 'IST', number: 'TK2' }])
  const samplePasses = JSON.stringify([{ id: 'p1', number: 'TK2', from: 'JFK', to: 'IST' }])
  const sampleEvents = JSON.stringify([{ id: 'ev1', kind: 'hotel', title: 'Grand', startDate: '2027-01-01' }])
  const doc = { documentElement: { dataset: { platform: 'ios' } } }

  function makeFailingIosFixture(local = {}, native = {}) {
    const lsMap = new Map(Object.entries(local))
    const prefsMap = new Map(Object.entries(native))
    const state = { lsMap, prefsMap, failLocal: null, failNative: null }
    const ls = {
      getItem: k => lsMap.has(k) ? lsMap.get(k) : null,
      setItem: (k, v) => {
        if (state.failLocal === k) {
          const err = new Error('Storage quota exceeded')
          err.name = 'QuotaExceededError'
          throw err
        }
        lsMap.set(String(k), String(v))
      },
      removeItem: k => lsMap.delete(String(k)),
      clear: () => lsMap.clear(),
    }
    const Preferences = {
      get: async ({ key }) => ({ value: prefsMap.has(key) ? prefsMap.get(key) : null }),
      set: async ({ key, value }) => {
        if (state.failNative === key) throw new Error('native write error')
        prefsMap.set(String(key), String(value))
      },
      remove: async ({ key }) => {
        prefsMap.delete(String(key))
      },
    }
    const win = {
      localStorage: ls,
      Capacitor: { isNativePlatform: () => true, Plugins: { Preferences } },
    }
    return {
      state,
      ls,
      lsMap,
      prefsMap,
      win,
      restore: () => restoreIosMirroredStorage(doc, win),
      sync: () => syncAllIosStorageToPreferences(win, doc),
    }
  }

  const prevDoc = globalThis.document
  try {
    globalThis.document = doc

    // 1. F04: Theme-only WebView MUST restore native History & Passes and NEVER delete them from Preferences
    const f04 = makeFailingIosFixture({ [T]: 'dark' }, { [H]: sampleHistory, [P]: samplePasses })
    const r04 = await f04.restore()
    assert.equal(r04.completed, true)
    assert.equal(r04.restored, true)
    assert.equal(f04.lsMap.get(T), 'dark')
    assert.equal(f04.lsMap.get(H), sampleHistory)
    assert.equal(f04.lsMap.get(P), samplePasses)
    assert.equal(f04.prefsMap.get(H), sampleHistory)
    assert.equal(f04.prefsMap.get(P), samplePasses)
    assert.equal(f04.lsMap.get(IOS_HYDRATED_SENTINEL), '1')

    // 1b. F04 ambiguous upgrade (local history differs from native history before sentinel): preserves native snapshot separately!
    const localNewer = JSON.stringify([{ day: '2027-01-02', from: 'IST', to: 'BEG', number: 'TK1081' }])
    const f04Amb = makeFailingIosFixture({ [H]: localNewer }, { [H]: sampleHistory, [P]: samplePasses })
    const r04Amb = await f04Amb.restore()
    assert.equal(r04Amb.completed, true)
    assert.equal(f04Amb.lsMap.get(H), localNewer, 'Must keep local history intact')
    assert.equal(f04Amb.lsMap.get(P), samplePasses, 'Must still restore missing passes')
    assert.equal(f04Amb.prefsMap.get(IOS_RECOVERY_SNAPSHOT_PREFIX + H), sampleHistory, 'Must preserve differing native backup separately')
    assert.deepEqual(r04Amb.preservedBackups, [H])

    // 2. F05a: Early writeLocalItem on unrelated key (or UI setting) BEFORE restore MUST NOT set sentinel or block restore
    const f05Early = makeFailingIosFixture({}, { [H]: sampleHistory })
    const wEarly = writeLocalItem('unrelated-temp-key', '1', f05Early.ls, f05Early.win)
    assert.equal(wEarly.ok, true)
    assert.equal(f05Early.lsMap.has(IOS_HYDRATED_SENTINEL), false, 'Early write must NEVER set hydration sentinel')
    const r05Early = await f05Early.restore()
    assert.equal(r05Early.completed, true)
    assert.equal(f05Early.lsMap.get(H), sampleHistory, 'History must still restore after early unrelated write')
    assert.equal(f05Early.lsMap.get(IOS_HYDRATED_SENTINEL), '1')

    // 3. F05b: Partial restore failure (PASSES fails quota) -> sentinel NOT set, background sync preserves PASSES in Preferences, retry completes!
    const f05Partial = makeFailingIosFixture({}, { [H]: sampleHistory, [P]: samplePasses })
    f05Partial.state.failLocal = P
    const r05First = await f05Partial.restore()
    assert.equal(r05First.completed, false)
    assert.deepEqual(r05First.failedKeys, [P])
    assert.equal(f05Partial.lsMap.has(IOS_HYDRATED_SENTINEL), false, 'Incomplete restore must NOT set sentinel')
    assert.equal(f05Partial.lsMap.get(H), sampleHistory)
    assert.equal(f05Partial.lsMap.has(P), false)

    // Background sync while incomplete MUST NOT delete unhydrated PASSES from Preferences!
    await f05Partial.sync()
    assert.equal(f05Partial.prefsMap.get(P), samplePasses, 'Background sync must NOT delete unhydrated category from Preferences')

    // User intentionally empties already-hydrated HISTORY before retry -> retry must NOT overwrite HISTORY, only recover PASSES!
    f05Partial.lsMap.set(H, '[]')
    f05Partial.state.failLocal = null
    const r05Retry = await f05Partial.restore()
    assert.equal(r05Retry.completed, true)
    assert.deepEqual(r05Retry.failedKeys, [])
    assert.equal(f05Partial.lsMap.get(P), samplePasses, 'Retry must recover previously failed PASSES')
    assert.equal(f05Partial.lsMap.get(H), '[]', 'Retry must NOT overwrite already-hydrated category')
    assert.equal(f05Partial.lsMap.get(IOS_HYDRATED_SENTINEL), '1')

    await f05Partial.sync()
    assert.equal(f05Partial.prefsMap.get(P), samplePasses)
    assert.equal(f05Partial.prefsMap.get(H), '[]')

    // 4. F06: Legacy skyobs_trip_events_v1 MUST NOT be deleted when canonical native OR local write fails
    const f06Both = makeFailingIosFixture({}, { [legacyKey]: sampleEvents })
    f06Both.state.failNative = E
    f06Both.state.failLocal = E
    const r06Both = await f06Both.restore()
    assert.equal(r06Both.migratedLegacy, false, 'Must NOT report migratedLegacy when canonical write fails')
    assert.equal(r06Both.completed, false)
    assert.equal(f06Both.prefsMap.get(legacyKey), sampleEvents, 'Legacy key must stay intact after write failure')
    assert.equal(f06Both.lsMap.has(IOS_HYDRATED_SENTINEL), false)

    // Native succeeds, local fails -> STILL must keep legacyKey until local is also verified!
    f06Both.state.failNative = null
    const r06LocalFail = await f06Both.restore()
    assert.equal(r06LocalFail.migratedLegacy, false)
    assert.equal(f06Both.prefsMap.get(legacyKey), sampleEvents, 'Legacy key must stay intact when local write fails')

    // Both succeed -> verified read-back completes migration and cleans legacy key
    f06Both.state.failLocal = null
    const r06Ok = await f06Both.restore()
    assert.equal(r06Ok.completed, true)
    assert.equal(r06Ok.migratedLegacy, true)
    assert.equal(f06Both.prefsMap.has(legacyKey), false)
    assert.equal(f06Both.prefsMap.get(E), sampleEvents)
    assert.equal(f06Both.lsMap.get(E), sampleEvents)

    // 5. F11 positive controls & two restarts: healthy cold start + intentional empty preserved across 2 restarts
    const f11Healthy = makeFailingIosFixture({}, { [legacyKey]: sampleEvents, [H]: sampleHistory })
    const r11a = await f11Healthy.restore()
    assert.equal(r11a.completed, true)
    assert.equal(f11Healthy.lsMap.get(E), sampleEvents)
    assert.equal(f11Healthy.lsMap.get(H), sampleHistory)
    // Two restarts with intentional empty history stay empty
    f11Healthy.lsMap.set(H, '[]')
    for (let restart = 1; restart <= 2; restart++) {
      const rr = await f11Healthy.restore()
      assert.equal(rr.restored, false)
      assert.equal(f11Healthy.lsMap.get(H), '[]', `Intentional empty must stay empty on restart #${restart}`)
    }
    assert.equal(typeof IOS_HYDRATED_CATEGORIES_KEY, 'string')
  } finally {
    globalThis.document = prevDoc
  }
})

// =========================================================================
// Wave F — F08 + F09: Block destructive overwrite when damaged records fail
// to persist or overflow 50-item UI cap; preserve full raw snapshot locally
// =========================================================================

test('Wave F (F08 + F09): blocks destructive writes for passes, baggage, tripEvents & wallet restore when -damaged fails or overflows >50 while keeping readable rows accessible', () => {
  const prevLs = globalThis.localStorage
  const prevWin = globalThis.window
  const prevDoc = globalThis.document
  try {
    globalThis.window = undefined
    globalThis.document = undefined

    // 1. F08: Baggage — -damaged write fails, main key is writable -> read succeeds, save REFUSES overwrite and keeps original intact!
    const bagLs = makeMemoryStorage({
      failSet: k => { if (k === BAGGAGE_STORAGE_KEY + '-damaged') throw new Error('quota') },
    })
    bagLs._map.set(BAGGAGE_STORAGE_KEY, JSON.stringify([{ id: 'b-ok', passId: 'p1', label: 'Good' }, { invalid: true }]))
    globalThis.localStorage = bagLs
    assert.equal(loadBaggageItems().length, 1, 'Readable baggage record must remain accessible')
    const bagSave = saveBaggageItemsResult([{ id: 'b-ok', passId: 'p1', label: 'Good' }, { id: 'b2', passId: 'p1', label: 'New' }])
    assert.equal(bagSave.ok, false)
    assert.equal(bagSave.reason, 'damaged_unprotected')
    assert.ok(bagLs._map.get(BAGGAGE_STORAGE_KEY).includes('invalid'), 'Original baggage JSON must stay intact')
    assert.equal(bagLs._map.has(BAGGAGE_STORAGE_KEY + '-damaged'), false)

    // 2. F08: Boarding passes — -damaged write fails -> loadPasses returns readable pass, savePasses REFUSES overwrite!
    const passLs = makeMemoryStorage({
      failSet: k => { if (k === PASS_STORE + '-damaged') throw new Error('quota') },
    })
    passLs._map.set(PASS_STORE, JSON.stringify([{ id: 'p-ok', number: 'TK2', from: 'JFK', to: 'IST' }, { invalid: true }]))
    globalThis.localStorage = passLs
    assert.equal(loadPasses().length, 1, 'Readable pass must remain accessible')
    assert.equal(savePasses([{ id: 'p-ok', number: 'TK2', from: 'JFK', to: 'IST' }, { number: 'TK4', from: 'JFK', to: 'IST' }]), false)
    assert.ok(passLs._map.get(PASS_STORE).includes('invalid'), 'Original passes JSON must stay intact')
    assert.equal(passLs._map.has(PASS_STORE + '-damaged'), false)

    // 3. F08: Wallet backup merge AND replace BOTH refuse overwrite when any category has unprotected damaged records
    for (const mode of ['merge', 'replace']) {
      const wRes = applyWalletBackupRestore({
        baggageItems: [{ id: 'b-new', passId: 'p-ok', label: 'Restored' }],
        boardingPasses: [{ id: 'p-new', number: 'TK6', from: 'JFK', to: 'IST', raw: 'M1DOE/JOHN            EABC123 JFKISTTK 0006 001Y010A0001 100' }],
      }, { mode, storage: passLs })
      assert.equal(wRes.ok, false, `Wallet ${mode} must refuse overwrite when PASSES damaged copy failed`)
      assert.equal(wRes.reason, 'damaged_unprotected')
      assert.equal(wRes.blockedKey, PASS_STORE)
      assert.ok(passLs._map.get(PASS_STORE).includes('invalid'))
      assert.equal(passLs._map.has(BAGGAGE_STORAGE_KEY), false, 'Must abort BEFORE touching any other category')
    }

    // 4. F08: Trip events — -damaged write fails -> upsertTripEventResult refuses overwrite!
    const evLs = makeMemoryStorage({
      failSet: k => { if (k === TRIP_EVENTS_STORAGE_KEY + '-damaged') throw new Error('quota') },
    })
    evLs._map.set(TRIP_EVENTS_STORAGE_KEY, JSON.stringify([{ id: 'e-ok', kind: 'hotel', title: 'Stay', startDate: '2027-02-01' }, { bad: true }]))
    globalThis.localStorage = evLs
    assert.equal(loadTripEvents().length, 1)
    const evSave = upsertTripEventResult({ id: 'e2', kind: 'hotel', title: 'New', startDate: '2027-02-05' })
    assert.equal(evSave.ok, false)
    assert.equal(evSave.reason, 'damaged_unprotected')
    assert.ok(evLs._map.get(TRIP_EVENTS_STORAGE_KEY).includes('"bad":true'))

    // 5. F09: 51 unique damaged records -> UI preview capped at 50, full raw snapshot preserved, kept === false (blocks destructive overwrite!)
    const fKey = STORAGE_KEYS.FLIGHTS
    const fiftyOne = Array.from({ length: 51 }, (_, i) => ({ badIdx: i }))
    const ovLs = makeMemoryStorage()
    ovLs._map.set(fKey, JSON.stringify(fiftyOne))
    const r51 = readStored(fKey, () => null, ovLs)
    assert.equal(r51.damaged.length, 51)
    assert.equal(damagedRecords(fKey, ovLs).length, 50, 'UI damaged preview stays capped at 50')
    assert.equal(r51.overflow, true)
    assert.equal(r51.kept, false, 'Overflow beyond 50 MUST set kept=false to halt destructive overwrite')
    assert.equal(r51.rawPreserved, true)
    assert.equal(damagedRawSnapshots(fKey, ovLs).length, 1)
    assert.equal(JSON.parse(damagedRawSnapshots(fKey, ovLs)[0]).length, 51, 'Full raw snapshot retains all 51 damaged items')
    assert.equal(canSafelyOverwriteStored(fKey, () => null, ovLs).reason, 'damaged_overflow')

    // 6. F09: Pre-filled 50 damaged items + 1 NEW damaged item triggers overflow, whereas repeating an already-saved subset does NOT!
    const preLs = makeMemoryStorage()
    const fifty = Array.from({ length: 50 }, (_, i) => JSON.stringify({ pre: i }))
    preLs._map.set(fKey + '-damaged', JSON.stringify(fifty))
    // Repeat of already-saved item #0 -> NOT overflow, kept === true
    preLs._map.set(fKey, JSON.stringify([{ pre: 0 }]))
    const rRepeat = readStored(fKey, () => null, preLs)
    assert.equal(rRepeat.overflow, false)
    assert.equal(rRepeat.kept, true)
    // Add 1 brand-new item #50 -> total unique = 51 -> overflow === true, kept === false!
    preLs._map.set(fKey, JSON.stringify([{ pre: 50 }]))
    const rPlusOne = readStored(fKey, () => null, preLs)
    assert.equal(rPlusOne.overflow, true)
    assert.equal(rPlusOne.kept, false)
    assert.equal(rPlusOne.totalDamaged, 51)
    assert.equal(damagedRawSnapshots(fKey, preLs).length, 1)

    // 7. Localized messages for damaged_unprotected & damaged_overflow across all 10 locales
    for (const reason of ['damaged_unprotected', 'damaged_overflow']) {
      const en = storageErrorMessage(reason, 'en')
      const ru = storageErrorMessage(reason, 'ru')
      assert.notEqual(en, ru)
      for (const lang of ALL_10_LOCALES) {
        const val = storageErrorMessage(reason, lang)
        assert.ok(val && val.length > 15, `Empty message for ${reason}/${lang}`)
        if (lang !== 'en') assert.notEqual(val, en, `Untranslated English fallback for ${reason}/${lang}`)
        if (lang !== 'ru') assert.notEqual(val, ru, `Untranslated Russian fallback for ${reason}/${lang}`)
      }
    }
  } finally {
    globalThis.localStorage = prevLs
    globalThis.window = prevWin
    globalThis.document = prevDoc
  }
})

// =========================================================================
// Wave F — F07: UTF-8 byte enforcement (512 KiB), Filesystem large-mirror
// fallback with read-back verification, honest per-category status & warning
// =========================================================================

test('Wave F (F07): enforces UTF-8 bytes for 512 KiB Preferences cap, backs up large journals to Filesystem without stale restore, and reports incomplete protection across 10 languages', async () => {
  const { HISTORY: H } = STORAGE_KEYS
  const oldData = JSON.stringify([{ day: '2025-01-01', from: 'JFK', to: 'IST', number: 'TK2' }])
  const bigAscii = JSON.stringify([{ note: 'x'.repeat(MAX_PREF_MIRROR_BYTES) }])
  const bigCyrillic = 'я'.repeat(300000) // 300,000 chars, 600,000 UTF-8 bytes > 524,288!
  assert.equal(utf8ByteLength(bigCyrillic), 600000)
  assert.ok(utf8ByteLength(bigCyrillic) > MAX_PREF_MIRROR_BYTES)

  const doc = { documentElement: { dataset: { platform: 'ios' } } }
  const prevDoc = globalThis.document
  try {
    globalThis.document = doc

    // 1. Without Filesystem plugin: sync returns ok=false (NEVER false true!), keeps Preferences clean (0 bytes for 600KB Cyrillic), records incomplete status!
    const lsNoFs = makeMemoryStorage()
    lsNoFs.setItem(IOS_HYDRATED_SENTINEL, '1')
    lsNoFs.setItem(H, bigCyrillic)
    const prefsNoFs = new Map([[H, oldData]])
    const winNoFs = {
      localStorage: lsNoFs,
      Capacitor: {
        isNativePlatform: () => true,
        Plugins: {
          Preferences: {
            async get({ key }) { return { value: prefsNoFs.has(key) ? prefsNoFs.get(key) : null } },
            async set({ key, value }) { prefsNoFs.set(key, String(value)) },
            async remove({ key }) { prefsNoFs.delete(key) },
          },
        },
      },
    }
    const syncNoFs = await syncAllIosStorageToPreferences(winNoFs, doc)
    assert.equal(syncNoFs.ok, false, 'Oversize backup without Filesystem MUST report ok=false')
    assert.ok(syncNoFs.incompleteKeys.includes(H))
    assert.equal(syncNoFs.categories[H].reason, 'oversize_unbacked')
    assert.equal(syncNoFs.categories[H].bytes, 600000)
    assert.equal(prefsNoFs.get(H), oldData, 'Must NOT write 600,000 UTF-8 bytes into Preferences and must preserve last confirmed copy')
    assert.ok(lsNoFs.getItem(IOS_MIRROR_STATUS_KEY), 'Mirror protection status must be saved')

    // Also test mirrorIosStorage rejects 300,000 Cyrillic chars (600,000 UTF-8 bytes)
    assert.equal(mirrorIosStorage(H, bigCyrillic, winNoFs), false)

    // 2. With Filesystem plugin: oversize journal (>512 KiB) saves to Directory.Data with read-back verification, removes stale Preferences copy, and restores FRESH version after WebView wipe!
    const prefsWithFs = new Map([[H, oldData]])
    const fsMap = new Map()
    const envWithFs = makeIosEnv({ prefsMap: prefsWithFs, fsMap })
    envWithFs.ls.setItem(IOS_HYDRATED_SENTINEL, '1')
    envWithFs.ls.setItem(H, bigAscii)

    const syncFs = await syncAllIosStorageToPreferences(envWithFs.win, envWithFs.doc)
    assert.equal(syncFs.ok, true)
    assert.equal(syncFs.categories[H].backend, 'filesystem')
    assert.equal(prefsWithFs.has(H), false, 'Stale smaller copy in Preferences must be removed once Filesystem copy is verified')
    assert.ok([...fsMap.keys()].some(k => k.startsWith(IOS_LARGE_MIRROR_DIR + '/')), 'Large payload must live in Filesystem Directory.Data')

    // Wipe WebView localStorage -> restore recovers FRESH bigAscii (NOT stale oldData!)
    envWithFs.ls.clear()
    const recFresh = await restoreIosMirroredStorage(envWithFs.doc, envWithFs.win)
    assert.equal(recFresh.completed, true)
    assert.equal(envWithFs.ls.getItem(H), bigAscii, 'Must restore fresh large journal from Filesystem, NOT stale version')

    // 3. Mirror protection status formatting across all 10 languages (incomplete with date, incomplete without date, confirmed)
    const stIncompleteWithDate = { ok: false, lastConfirmedAt: Date.UTC(2027, 0, 2, 10, 0), incompleteKeys: [H] }
    const stIncompleteNoDate = { ok: false, lastConfirmedAt: null, incompleteKeys: [H] }
    const stComplete = { ok: true, lastConfirmedAt: Date.UTC(2027, 0, 2, 10, 0), incompleteKeys: [] }
    for (const st of [stIncompleteWithDate, stIncompleteNoDate, stComplete]) {
      const en = formatIosMirrorStatus(st, 'en')
      const ru = formatIosMirrorStatus(st, 'ru')
      assert.notEqual(en, ru)
      for (const lang of ALL_10_LOCALES) {
        const val = formatIosMirrorStatus(st, lang)
        assert.ok(val && val.length > 10 && !val.includes('%1$'), `Broken mirror status in ${lang}`)
        if (lang !== 'en') assert.notEqual(val, en, `Untranslated EN fallback in ${lang}`)
        if (lang !== 'ru') assert.notEqual(val, ru, `Untranslated RU fallback in ${lang}`)
      }
    }
    assert.ok(getIosMirrorProtectionStatus(lsNoFs))
  } finally {
    globalThis.document = prevDoc
  }
})
