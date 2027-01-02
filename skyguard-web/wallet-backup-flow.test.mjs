import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { STORAGE_KEYS } from './storage-io.mjs'
import {
  WALLET_PRE_RESTORE_SNAPSHOT_KEY,
  buildWalletBackupBundle,
  exportEncryptedWalletBackup,
  decodeAndPlanWalletBackup,
  planWalletBackupRestore,
  applyWalletBackupRestore,
  loadWalletPreRestoreSnapshot,
  recoverWalletFromPreRestoreSnapshot,
  formatWalletExportSummary,
  formatWalletRestoreSummary,
  formatWalletRestoreFailureMessage,
  formatWalletRollbackRetryMessage,
  walletCategoryLabel,
} from './wallet-backup-flow.mjs'
import { IOS_HYDRATED_SENTINEL } from './storage-io.mjs'

const ALL_10_LOCALES = ['ru', 'en', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn', 'cnr-Latn', 'cnr-Cyrl']

function makeStore(initial = {}, { failOnKey = null } = {}) {
  const map = new Map(Object.entries(initial))
  return {
    _map: map,
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) {
      if (failOnKey && failOnKey(k, v)) {
        const e = new Error('QuotaExceededError')
        e.name = 'QuotaExceededError'
        throw e
      }
      map.set(String(k), String(v))
    },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

test('both Wallet tab and Settings Data Hub use the single canonical wallet-backup-flow contract', () => {
  const walletSrc = readFileSync(new URL('./wallet.mjs', import.meta.url), 'utf8')
  const appSrc = readFileSync(new URL('./app.mjs', import.meta.url), 'utf8')
  for (const [name, src] of [['wallet.mjs', walletSrc], ['app.mjs', appSrc]]) {
    assert.ok(src.includes('exportEncryptedWalletBackup'), `${name} must use exportEncryptedWalletBackup`)
    assert.ok(src.includes('decodeAndPlanWalletBackup'), `${name} must use decodeAndPlanWalletBackup`)
    assert.ok(src.includes('openWalletRestorePreviewDialog'), `${name} must use openWalletRestorePreviewDialog`)
    assert.ok(src.includes('applyWalletBackupRestore'), `${name} must use applyWalletBackupRestore`)
    assert.ok(src.includes('formatWalletRestoreFailureMessage'), `${name} must use honest formatWalletRestoreFailureMessage`)
    assert.ok(src.includes('recoverWalletFromPreRestoreSnapshot'), `${name} must support retrying rollback from pre-restore snapshot`)
  }
})

test('unified .skyobs-wallet round-trips all 7 categories (Android <-> Web <-> iOS), preserves pass & booking details, and reports excluded attachments', async () => {
  const prevLs = globalThis.localStorage
  try {
    const ls = makeStore()
    globalThis.localStorage = ls
    const pass = {
      id: 'bp-1',
      raw: 'M1DOE/JOHN            EABC123 SVOISTTK 0410 182Y012A0001 100',
      number: 'TK410',
      from: 'SVO',
      to: 'IST',
      date: '2027-07-01',
      passenger: 'DOE/JOHN',
      pnr: 'ABC123',
      seat: '12A',
      barcodeFormat: 'AZTEC',
      displayFormat: 'aztec',
      archivedAt: 1798000000000,
      createdAt: 1797000000000,
      addedAt: 1797000000000,
      fastTrackCode: 'FT-999',
      loungeAccessCode: 'LG-888',
      loungeProvider: 'Turkish Lounge',
      baggageInfo: '2x23KG',
    }
    ls.setItem(STORAGE_KEYS.PASSES, JSON.stringify([pass]))
    ls.setItem(STORAGE_KEYS.BAGGAGE, JSON.stringify([{ id: 'bg-1', passId: 'bp-1', kind: 'checked', status: 'dropped', label: 'Blue Suitcase', tagNumber: '0235123456', weightKg: 18.5, updatedAt: 1000 }]))
    ls.setItem(STORAGE_KEYS.LOUNGE_CARDS, JSON.stringify([{ id: 'lc-1', service: 'Priority Pass', payload: 'PP-CODE-1', format: 'qr' }]))
    ls.setItem(STORAGE_KEYS.TRAVEL_WALLET, JSON.stringify([{ id: 'tw-1', kind: 'insurance', title: 'Travel Policy', code: 'POL-77', addedAt: 1000 }]))
    ls.setItem(STORAGE_KEYS.TICKETS, JSON.stringify([{ id: 'tk-1', pnr: 'ABC123', ticketNumber: '2351234567890', route: 'SVO → IST', flightNumber: 'TK410', date: '2027-07-01', addedAt: 1000 }]))
    ls.setItem(STORAGE_KEYS.GUEST_PASSES, JSON.stringify(['bp-1']))
    ls.setItem(STORAGE_KEYS.TRIP_EVENTS, JSON.stringify([{
      id: 'ev-1',
      kind: 'hotel',
      title: 'Hilton Bosphorus',
      startDate: '2027-07-01',
      endDate: '2027-07-04',
      bookingStatus: 'pay_later',
      priceAmount: 420.5,
      mandatoryFee: 25,
      depositHold: 100,
      currency: 'EUR',
      personalShare: 0.5,
      shareLabel: '1/2',
      freeCancelUntil: '2027-06-29T18:00',
      docFileName: 'hilton-voucher.pdf',
      docMime: 'application/pdf',
      addedAt: 2000,
    }]))

    const bundle = buildWalletBackupBundle(ls)
    assert.equal(bundle.baggageItems.length, 1)
    assert.equal(bundle.loungeCards.length, 1)
    assert.equal(bundle.travelWalletItems.length, 1)
    assert.equal(bundle.boardingPasses.length, 1)
    assert.equal(bundle.tickets.length, 1)
    assert.equal(bundle.guestPassIds.length, 1)
    assert.equal(bundle.tripEvents.length, 1)
    assert.equal(bundle.excludedAttachmentsCount, 1)
    assert.equal(bundle.boardingPasses[0].displayFormat, 'aztec')
    assert.equal(bundle.boardingPasses[0].fastTrackCode, 'FT-999')
    assert.equal(bundle.boardingPasses[0].archivedAt, 1798000000000)

    const { bytes } = await exportEncryptedWalletBackup('skyobs-wallet-pass-2027', ls)

    // Restore onto a clean target device
    const targetLs = makeStore()
    globalThis.localStorage = targetLs
    const { decoded, plan, missingAttachments } = await decodeAndPlanWalletBackup(bytes, 'skyobs-wallet-pass-2027', targetLs)
    assert.equal(plan.incomingTotal, 7)
    assert.equal(plan.newCount, 7)
    assert.equal(plan.matchingCount, 0)
    assert.equal(plan.conflictingCount, 0)
    assert.equal(missingAttachments, 1)

    const applyRes = applyWalletBackupRestore(decoded, { mode: 'merge', storage: targetLs })
    assert.equal(applyRes.ok, true)
    assert.equal(JSON.parse(targetLs.getItem(STORAGE_KEYS.TRIP_EVENTS)).length, 1)
    assert.equal(JSON.parse(targetLs.getItem(STORAGE_KEYS.TRIP_EVENTS))[0].freeCancelUntil, '2027-06-29T18:00')
    assert.equal(JSON.parse(targetLs.getItem(STORAGE_KEYS.PASSES))[0].displayFormat, 'aztec')
    assert.equal(JSON.parse(targetLs.getItem(STORAGE_KEYS.PASSES))[0].fastTrackCode, 'FT-999')

    // Re-importing the exact same backup yields 0 new, 0 conflicts, 7 matching, zero duplicates
    const repeatPlan = planWalletBackupRestore(decoded, {
      baggageItems: JSON.parse(targetLs.getItem(STORAGE_KEYS.BAGGAGE)),
      loungeCards: JSON.parse(targetLs.getItem(STORAGE_KEYS.LOUNGE_CARDS)),
      travelWalletItems: JSON.parse(targetLs.getItem(STORAGE_KEYS.TRAVEL_WALLET)),
      boardingPasses: JSON.parse(targetLs.getItem(STORAGE_KEYS.PASSES)),
      tickets: JSON.parse(targetLs.getItem(STORAGE_KEYS.TICKETS)),
      guestPassIds: JSON.parse(targetLs.getItem(STORAGE_KEYS.GUEST_PASSES)),
      tripEvents: JSON.parse(targetLs.getItem(STORAGE_KEYS.TRIP_EVENTS)),
    })
    assert.equal(repeatPlan.newCount, 0)
    assert.equal(repeatPlan.conflictingCount, 0)
    assert.equal(repeatPlan.matchingCount, 7)
  } finally {
    globalThis.localStorage = prevLs
  }
})

test('safe merge protects empty categories, resolves conflicts by newer timestamp, supports explicit replace, and rolls back on partial failure', () => {
  const prevLs = globalThis.localStorage
  try {
    const ls = makeStore({
      [STORAGE_KEYS.BAGGAGE]: JSON.stringify([
        { id: 'bg-local', passId: 'p1', kind: 'checked', status: 'received', label: 'Newer Local Bag', updatedAt: 5000 },
        { id: 'bg-only-local', passId: 'p1', kind: 'cabin', status: 'home', label: 'Untouched Cabin', updatedAt: 1000 },
      ]),
      [STORAGE_KEYS.LOUNGE_CARDS]: JSON.stringify([
        { id: 'lc-local', service: 'LoungeKey', payload: 'LK-1', format: 'qr' },
      ]),
      [STORAGE_KEYS.TRAVEL_WALLET]: JSON.stringify([
        { id: 'tw-local', kind: 'esim', title: 'Airalo EU', code: 'ESIM-1', addedAt: 1000 },
      ]),
      [STORAGE_KEYS.TRIP_EVENTS]: JSON.stringify([
        { id: 'ev-local', kind: 'hotel', title: 'Local Newer Edit', startDate: '2027-08-01', bookingStatus: 'paid', addedAt: 9000 },
      ]),
    })
    globalThis.localStorage = ls

    // Incoming backup has: empty loungeCards & empty travelWalletItems, older conflict for bg-local & ev-local, plus a brand-new booking
    const incoming = {
      baggageItems: [
        { id: 'bg-local', passId: 'p1', kind: 'checked', status: 'dropped', label: 'Older Stale Bag', updatedAt: 2000 },
      ],
      loungeCards: [],
      travelWalletItems: [],
      boardingPasses: [],
      tickets: [],
      guestPassIds: [],
      tripEvents: [
        { id: 'ev-local', kind: 'hotel', title: 'Local Newer Edit', startDate: '2027-08-01', bookingStatus: 'pay_later', addedAt: 3000 },
        { id: 'ev-new', kind: 'train', title: 'Eurostar', startDate: '2027-08-05', addedAt: 4000 },
      ],
    }

    const resMerge = applyWalletBackupRestore(incoming, { mode: 'merge', storage: ls })
    assert.equal(resMerge.ok, true)
    assert.equal(resMerge.plan.newCount, 1)
    assert.equal(resMerge.plan.conflictingCount, 2)
    assert.ok(resMerge.plan.missingCategories.includes('loungeCards'))
    assert.ok(resMerge.plan.missingCategories.includes('travelWalletItems'))

    // Empty categories MUST NOT wipe existing loungeCards or travelWalletItems!
    assert.equal(JSON.parse(ls.getItem(STORAGE_KEYS.LOUNGE_CARDS)).length, 1)
    assert.equal(JSON.parse(ls.getItem(STORAGE_KEYS.TRAVEL_WALLET)).length, 1)
    // Existing bg-only-local preserved, and newer local edit on bg-local & ev-local NOT clobbered by older backup!
    const bags = JSON.parse(ls.getItem(STORAGE_KEYS.BAGGAGE))
    assert.equal(bags.length, 2)
    assert.equal(bags.find(b => b.id === 'bg-local').label, 'Newer Local Bag')
    const evs = JSON.parse(ls.getItem(STORAGE_KEYS.TRIP_EVENTS))
    assert.equal(evs.length, 2)
    assert.equal(evs.find(e => e.id === 'ev-local').bookingStatus, 'paid')

    // Strictly newer incoming edit DOES win in merge mode
    const newerIncoming = {
      baggageItems: [{ id: 'bg-local', passId: 'p1', kind: 'checked', status: 'received', label: 'Even Newer Bag', updatedAt: 9999 }],
    }
    const resNewer = applyWalletBackupRestore(newerIncoming, { mode: 'merge', storage: ls })
    assert.equal(resNewer.ok, true)
    assert.equal(JSON.parse(ls.getItem(STORAGE_KEYS.BAGGAGE)).find(b => b.id === 'bg-local').label, 'Even Newer Bag')

    // Partial write failure (QuotaExceededError on 4th key skyobs_passes_v1) rolls back ALL prior writes cleanly!
    const beforeBaggage = ls.getItem(STORAGE_KEYS.BAGGAGE)
    const beforeLounge = ls.getItem(STORAGE_KEYS.LOUNGE_CARDS)
    const beforeEvents = ls.getItem(STORAGE_KEYS.TRIP_EVENTS)
    const failingLs = makeStore(Object.fromEntries(ls._map.entries()), {
      failOnKey: k => k === STORAGE_KEYS.PASSES,
    })
    const resFail = applyWalletBackupRestore(incoming, { mode: 'replace', storage: failingLs })
    assert.equal(resFail.ok, false)
    assert.equal(resFail.reason, 'quota')
    assert.equal(resFail.rolledBack, true)
    assert.equal(failingLs.getItem(STORAGE_KEYS.BAGGAGE), beforeBaggage, 'Baggage must roll back on mid-import failure')
    assert.equal(failingLs.getItem(STORAGE_KEYS.LOUNGE_CARDS), beforeLounge, 'Lounge must roll back on mid-import failure')
    assert.equal(failingLs.getItem(STORAGE_KEYS.TRIP_EVENTS), beforeEvents, 'Trip events must roll back on mid-import failure')

    // Explicit replace mode replaces all categories cleanly when storage succeeds
    const resReplace = applyWalletBackupRestore(incoming, { mode: 'replace', storage: ls })
    assert.equal(resReplace.ok, true)
    assert.equal(JSON.parse(ls.getItem(STORAGE_KEYS.LOUNGE_CARDS)).length, 0)
    assert.equal(JSON.parse(ls.getItem(STORAGE_KEYS.BAGGAGE)).length, 1)
  } finally {
    globalThis.localStorage = prevLs
  }
})

test('wallet backup export/restore summaries and category labels localize cleanly across all 10 languages', () => {
  const samplePlan = {
    counts: { baggageItems: 2, loungeCards: 1, travelWalletItems: 3, boardingPasses: 4, tickets: 2, guestPassIds: 1, tripEvents: 5 },
  }
  const enRestore = formatWalletRestoreSummary(samplePlan, 2, 'en')
  const enExport = formatWalletExportSummary({ excludedAttachmentsCount: 2 }, 'en')
  for (const lang of ALL_10_LOCALES) {
    const r = formatWalletRestoreSummary(samplePlan, 2, lang)
    const e = formatWalletExportSummary({ excludedAttachmentsCount: 2 }, lang)
    assert.ok(r.includes('2') && r.includes('4') && r.includes('5'), `Missing interpolated counts in ${lang}: ${r}`)
    assert.ok(!/%[0-9]\$[ds]/.test(r), `Unresolved placeholder in restore summary for ${lang}: ${r}`)
    assert.ok(!/%[0-9]\$[ds]/.test(e), `Unresolved placeholder in export summary for ${lang}: ${e}`)
    if (lang !== 'en') {
      assert.notEqual(r, enRestore, `Restore summary fell back to English in ${lang}`)
      assert.notEqual(e, enExport, `Export summary fell back to English in ${lang}`)
    }
    for (const cat of ['baggageItems', 'loungeCards', 'travelWalletItems', 'boardingPasses', 'tickets', 'guestPassIds', 'tripEvents']) {
      const lbl = walletCategoryLabel(cat, lang)
      assert.ok(lbl && lbl !== cat, `Missing category label ${cat} in ${lang}`)
    }
  }
})

test('H02: honest wallet restore rollback distinguishes pre-write abort, verified full rollback, and partial double-failure rollback with recovery snapshot & iOS Preferences integrity', () => {
  const incoming = {
    boardingPasses: [{ id: 'p-new', number: 'TK2', from: 'JFK', to: 'IST', raw: 'M1DOE/JOHN            EABC123 JFKISTTK 0002 365Y012A0001 100' }],
    loungeCards: [{ id: 'lc-new', service: 'Priority Pass', payload: 'PP-NEW', format: 'qr' }],
  }
  const beforeBag = JSON.stringify([{ id: 'bag-orig', passId: 'p-orig', kind: 'checked', status: 'dropped', label: 'Original Bag' }])

  // 1. Pre-write abort (first key fails): rollbackState === 'none', rolledBack === false, original untouched, temp snapshot cleaned up
  {
    const data = new Map([[STORAGE_KEYS.BAGGAGE, beforeBag]])
    const storage = {
      getItem: k => data.get(k) ?? null,
      removeItem: k => data.delete(k),
      setItem: (k, v) => {
        if (k === STORAGE_KEYS.BAGGAGE) {
          const e = Error('quota'); e.name = 'QuotaExceededError'; throw e
        }
        data.set(k, v)
      },
    }
    const res = applyWalletBackupRestore(incoming, { mode: 'replace', storage, win: {} })
    assert.equal(res.ok, false)
    assert.equal(res.rolledBack, false)
    assert.equal(res.rollbackState, 'none')
    assert.deepEqual(res.failedRollbackKeys, [])
    assert.equal(data.get(STORAGE_KEYS.BAGGAGE), beforeBag)
    assert.equal(data.has(WALLET_PRE_RESTORE_SNAPSHOT_KEY), false)
  }

  // 2. Single mid-batch failure (write #2 fails, rollback of #1 succeeds & verifies): rollbackState === 'complete', rolledBack === true
  {
    const data = new Map([[STORAGE_KEYS.BAGGAGE, beforeBag]])
    const storage = {
      getItem: k => data.get(k) ?? null,
      removeItem: k => data.delete(k),
      setItem: (k, v) => {
        if (k === STORAGE_KEYS.LOUNGE_CARDS) {
          const e = Error('quota'); e.name = 'QuotaExceededError'; throw e
        }
        data.set(k, v)
      },
    }
    const res = applyWalletBackupRestore(incoming, { mode: 'replace', storage, win: {} })
    assert.equal(res.ok, false)
    assert.equal(res.rolledBack, true)
    assert.equal(res.rollbackState, 'complete')
    assert.deepEqual(res.failedRollbackKeys, [])
    assert.equal(data.get(STORAGE_KEYS.BAGGAGE), beforeBag)
    assert.equal(data.has(WALLET_PRE_RESTORE_SNAPSHOT_KEY), false)
  }

  // 3. Double failure (write #2 fails AND rollback of #1 fails) in BOTH replace and merge modes + iOS Preferences untouched!
  for (const mode of ['replace', 'merge']) {
    const data = new Map([
      [STORAGE_KEYS.BAGGAGE, beforeBag],
      [IOS_HYDRATED_SENTINEL, '1'],
    ])
    const iosPrefs = new Map([[STORAGE_KEYS.BAGGAGE, beforeBag]])
    const iosWin = {
      Capacitor: {
        isNativePlatform: () => true,
        Plugins: {
          Preferences: {
            async set({ key, value }) { iosPrefs.set(key, String(value)) },
            async remove({ key }) { iosPrefs.delete(key) },
            async get({ key }) { return { value: iosPrefs.get(key) ?? null } },
          },
        },
      },
    }
    let failWrites = true
    const storage = {
      getItem: k => data.get(k) ?? null,
      removeItem: k => data.delete(k),
      setItem: (k, v) => {
        if (failWrites && (k === STORAGE_KEYS.LOUNGE_CARDS || (k === STORAGE_KEYS.BAGGAGE && v === beforeBag))) {
          const e = Error('quota'); e.name = 'QuotaExceededError'; throw e
        }
        data.set(k, v)
      },
    }
    const res = applyWalletBackupRestore(
      {
        ...incoming,
        baggageItems: mode === 'merge' ? [{ id: 'bag-new', passId: 'p-new', kind: 'cabin', status: 'home', label: 'New Bag' }] : [],
      },
      { mode, storage, win: iosWin },
    )
    assert.equal(res.ok, false, `mode=${mode}`)
    assert.equal(res.rolledBack, false, `double failure MUST NOT claim rolledBack=true (mode=${mode})`)
    assert.equal(res.rollbackState, 'partial', `mode=${mode}`)
    assert.deepEqual(res.failedRollbackKeys, [STORAGE_KEYS.BAGGAGE])
    assert.deepEqual(res.failedRollbackCategories, ['baggageItems'])
    assert.equal(res.recoverySnapshotSaved, true)
    assert.notEqual(data.get(STORAGE_KEYS.BAGGAGE), beforeBag)
    // Native iOS Preferences MUST NOT have been overwritten mid-transaction!
    assert.equal(iosPrefs.get(STORAGE_KEYS.BAGGAGE), beforeBag)

    // A second failing restore MUST NOT overwrite the original last-good pre-restore snapshot!
    const snapBeforeSecond = loadWalletPreRestoreSnapshot(storage)
    assert.equal(snapBeforeSecond.entries[STORAGE_KEYS.BAGGAGE], beforeBag)
    const secondFail = applyWalletBackupRestore(incoming, { mode, storage, win: iosWin })
    assert.equal(secondFail.ok, false)
    assert.equal(loadWalletPreRestoreSnapshot(storage).entries[STORAGE_KEYS.BAGGAGE], beforeBag)

    // Free space and retry rollback from pre-restore snapshot -> full verified recovery!
    failWrites = false
    const recovered = recoverWalletFromPreRestoreSnapshot(storage, iosWin)
    assert.equal(recovered.ok, true)
    assert.equal(recovered.rollbackState, 'complete')
    assert.equal(data.get(STORAGE_KEYS.BAGGAGE), beforeBag)
    assert.equal(data.has(WALLET_PRE_RESTORE_SNAPSHOT_KEY), false)
  }

  // 4. Originally-empty category whose removeItem fails during rollback -> partial rollback + recovery removes it
  {
    const data = new Map() // BAGGAGE originally absent!
    let failRemove = true
    const storage = {
      getItem: k => data.get(k) ?? null,
      setItem: (k, v) => {
        if (k === STORAGE_KEYS.LOUNGE_CARDS) {
          const e = Error('quota'); e.name = 'QuotaExceededError'; throw e
        }
        data.set(k, v)
      },
      removeItem: k => {
        if (failRemove && k === STORAGE_KEYS.BAGGAGE) {
          const e = Error('io'); e.name = 'SecurityError'; throw e
        }
        data.delete(k)
      },
    }
    const res = applyWalletBackupRestore(incoming, { mode: 'replace', storage, win: {} })
    assert.equal(res.ok, false)
    assert.equal(res.rolledBack, false)
    assert.equal(res.rollbackState, 'partial')
    assert.deepEqual(res.failedRollbackKeys, [STORAGE_KEYS.BAGGAGE])
    assert.equal(res.recoverySnapshotSaved, true)

    failRemove = false
    const rec = recoverWalletFromPreRestoreSnapshot(storage, {})
    assert.equal(rec.ok, true)
    assert.equal(data.get(STORAGE_KEYS.BAGGAGE), undefined)
    assert.equal(data.has(WALLET_PRE_RESTORE_SNAPSHOT_KEY), false)
  }

  // 5. All 10 languages produce distinct, honest, placeholder-free failure & recovery messages (never claiming data preserved on partial rollback)
  const enNone = formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'none' }, 'en')
  const enComplete = formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'complete' }, 'en')
  const enPartialSnap = formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'partial', failedRollbackCategories: ['baggageItems'], recoverySnapshotSaved: true }, 'en')
  const enPartialNoSnap = formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'partial', failedRollbackCategories: ['baggageItems'], recoverySnapshotSaved: false }, 'en')
  const enRetryOk = formatWalletRollbackRetryMessage({ ok: true }, 'en')
  const enRetryPartial = formatWalletRollbackRetryMessage({ ok: false, failedCategories: ['baggageItems'] }, 'en')

  for (const lang of ALL_10_LOCALES) {
    const msgs = [
      [formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'none' }, lang), enNone],
      [formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'complete' }, lang), enComplete],
      [formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'partial', failedRollbackCategories: ['baggageItems'], recoverySnapshotSaved: true }, lang), enPartialSnap],
      [formatWalletRestoreFailureMessage({ reason: 'quota', rollbackState: 'partial', failedRollbackCategories: ['baggageItems'], recoverySnapshotSaved: false }, lang), enPartialNoSnap],
      [formatWalletRollbackRetryMessage({ ok: true }, lang), enRetryOk],
      [formatWalletRollbackRetryMessage({ ok: false, failedCategories: ['baggageItems'] }, lang), enRetryPartial],
    ]
    for (const [m, enRef] of msgs) {
      assert.ok(m && !/%[0-9]\$[ds]/.test(m), `Unresolved placeholder in ${lang}: ${m}`)
      if (lang !== 'en') assert.notEqual(m, enRef, `Fell back to English in ${lang}: ${m}`)
    }
    assert.notEqual(msgs[1][0], msgs[2][0], `Partial rollback message must differ from complete rollback in ${lang}`)
    assert.ok(msgs[2][0].includes(walletCategoryLabel('baggageItems', lang)), `Partial message must name affected category in ${lang}: ${msgs[2][0]}`)
  }
})
