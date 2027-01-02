// Single canonical .skyobs-wallet backup export, safe merge-by-default restore,
// preview planning, atomic rollback on partial write failure, and attachment honesty.
// Used identically by BOTH Wallet tab (wallet.mjs) and Settings -> Data & backups (app.mjs #dataHub).
import { tr, uiFormat, getWebLang } from './i18n.mjs'
import { STORAGE_KEYS, writeLocalItem, removeLocalItem, mirrorIosIfHydrated, storageErrorMessage } from './storage-io.mjs'
import { canSafelyOverwriteStored } from './model.mjs'
import { encodeWalletBackup, decodeWalletBackup } from './skyobs-backup.mjs'
import { loadBaggageItems, normalizeBaggageItem } from './baggage.mjs'
import { loadTripEvents, sanitizeTripEvent, getTripDoc } from './trip-events.mjs'
import { loadPasses, normalizeWirePassForBackup, serializePassForBackup, samePass, canonicalBarcodeFormat } from './wallet.mjs'

function readJsonArray(key, storage = globalThis.localStorage) {
  try {
    const raw = storage?.getItem?.(key)
    const parsed = raw ? JSON.parse(raw) : []
    return Array.isArray(parsed) ? parsed : []
  } catch {
    return []
  }
}

function normStr(v) {
  return String(v || '').trim().toLowerCase()
}

function normalizeLoungeCard(raw) {
  if (!raw || typeof raw !== 'object') return null
  const service = String(raw.service || '').trim().slice(0, 80)
  const payload = typeof raw.rawValue === 'string' && raw.rawValue.length
    ? raw.rawValue
    : (typeof raw.payload === 'string' ? raw.payload : '')
  if (!service || !payload.trim()) return null
  return {
    id: String(raw.id || ('lg-' + service.toLowerCase().replace(/[^a-z0-9]/g, '') + '-' + payload.trim().slice(0, 12))),
    service,
    payload,
    rawValue: payload,
    format: canonicalBarcodeFormat(raw.format).toLowerCase(),
    updatedAt: Number.isFinite(Number(raw.updatedAt)) ? Number(raw.updatedAt) : (Number.isFinite(Number(raw.addedAt)) ? Number(raw.addedAt) : 0),
  }
}

function normalizeTravelCard(raw) {
  if (!raw || typeof raw !== 'object') return null
  const title = String(raw.title || '').trim().slice(0, 80)
  if (!title) return null
  const rawKind = normStr(raw.kind)
  const kind = rawKind === 'entry_doc' ? 'entry' : (['loyalty', 'transit', 'insurance', 'stay', 'entry', 'esim'].includes(rawKind) ? rawKind : 'loyalty')
  return {
    id: String(raw.id || ('tw-' + kind + '-' + title.toLowerCase().slice(0, 20))),
    kind,
    title,
    subtitle: String(raw.subtitle || '').trim().slice(0, 120),
    code: String(raw.code || '').trim().slice(0, 64),
    validUntil: String(raw.validUntil || '').trim().slice(0, 48),
    phone: String(raw.phone || '').trim().slice(0, 32),
    notes: String(raw.notes || '').trim().slice(0, 300),
    qrPayload: typeof raw.qrPayload === 'string' ? raw.qrPayload : '',
    addedAt: Number.isFinite(Number(raw.addedAt)) ? Number(raw.addedAt) : 0,
    updatedAt: Number.isFinite(Number(raw.updatedAt)) ? Number(raw.updatedAt) : (Number.isFinite(Number(raw.addedAt)) ? Number(raw.addedAt) : 0),
  }
}

function normalizeTicket(raw) {
  if (!raw || typeof raw !== 'object') return null
  const id = String(raw.id || '').trim()
  const pnr = String(raw.pnr || '').trim().toUpperCase().slice(0, 16)
  const ticketNumber = String(raw.ticketNumber || '').trim().slice(0, 32)
  const route = String(raw.route || '').trim().slice(0, 80)
  const flightNumber = String(raw.flightNumber || '').trim().toUpperCase().slice(0, 16)
  const date = String(raw.date || raw.flightDate || '').trim().slice(0, 16)
  if (!id && !pnr && !ticketNumber && !route && !flightNumber) return null
  return {
    ...raw,
    id: id || ('tk-' + (ticketNumber || pnr || flightNumber || Date.now().toString(36))),
    pnr,
    ticketNumber,
    route,
    flightNumber,
    date,
    vendor: String(raw.vendor || '').trim().slice(0, 80),
    baggageFare: String(raw.baggageFare || '').trim().slice(0, 120),
    price: String(raw.price || '').trim().slice(0, 48),
    addedAt: Number.isFinite(Number(raw.addedAt)) ? Number(raw.addedAt) : 0,
    updatedAt: Number.isFinite(Number(raw.updatedAt)) ? Number(raw.updatedAt) : (Number.isFinite(Number(raw.addedAt)) ? Number(raw.addedAt) : 0),
  }
}

function itemTimestamp(x) {
  const candidates = [x?.updatedAt, x?.addedAt, x?.createdAt].map(Number).filter(Number.isFinite)
  return candidates.length ? Math.max(...candidates) : 0
}

function canonicalContentEqual(a, b, fields) {
  for (const f of fields) {
    const va = a?.[f] ?? ''
    const vb = b?.[f] ?? ''
    if (f === 'raw' || f === 'payload' || f === 'qrPayload' || f === 'fastTrackCode' || f === 'loungeAccessCode') {
      if (String(va) !== String(vb)) return false
    } else if (String(va).trim() !== String(vb).trim()) {
      return false
    }
  }
  return true
}

function mergeCategory(existingList, incomingList, { keyFn, matchFn, contentFields }) {
  const result = existingList.slice()
  const idRemap = new Map()
  const matchedPairs = []
  let newCount = 0
  let matchingCount = 0
  let conflictingCount = 0
  let updatedCount = 0

  for (const inc of incomingList) {
    const idx = result.findIndex(ex => (inc.id && ex.id && ex.id === inc.id) || (matchFn ? matchFn(ex, inc) : keyFn(ex) === keyFn(inc)))
    if (idx === -1) {
      result.push(inc)
      newCount++
      continue
    }
    const ex = result[idx]
    const finalId = ex.id || inc.id
    if (inc.id && finalId && inc.id !== finalId) {
      idRemap.set(inc.id, finalId)
    }
    matchedPairs.push({ ex, inc, finalId })
    if (canonicalContentEqual(ex, inc, contentFields)) {
      matchingCount++
      continue
    }
    conflictingCount++
    // Preserve newer user edits: incoming replaces existing ONLY when strictly newer (keeping local ID stable).
    if (itemTimestamp(inc) > itemTimestamp(ex)) {
      result[idx] = { ...ex, ...inc, id: finalId }
      updatedCount++
    }
  }
  return { merged: result, newCount, matchingCount, conflictingCount, updatedCount, idRemap, matchedPairs }
}

/**
 * Single production builder for .skyobs-wallet across ALL Web and iOS entry points.
 * Always includes all 7 categories (matching Android WalletBackup.kt 1:1).
 */
export function buildWalletBackupBundle(storage = globalThis.localStorage) {
  const passes = storage === globalThis.localStorage
    ? loadPasses()
    : readJsonArray(STORAGE_KEYS.PASSES, storage).map(normalizeWirePassForBackup).filter(Boolean)
  const baggageItems = storage === globalThis.localStorage
    ? loadBaggageItems()
    : readJsonArray(STORAGE_KEYS.BAGGAGE, storage).map(normalizeBaggageItem).filter(Boolean)
  const loungeCards = readJsonArray(STORAGE_KEYS.LOUNGE_CARDS, storage).map(normalizeLoungeCard).filter(Boolean)
  const travelWalletItems = readJsonArray(STORAGE_KEYS.TRAVEL_WALLET, storage).map(normalizeTravelCard).filter(Boolean)
  const tickets = readJsonArray(STORAGE_KEYS.TICKETS, storage).map(normalizeTicket).filter(Boolean)
  const guestPassIds = [...new Set(readJsonArray(STORAGE_KEYS.GUEST_PASSES, storage).map(x => String(x || '').trim()).filter(Boolean))]
  const tripEvents = storage === globalThis.localStorage
    ? loadTripEvents()
    : readJsonArray(STORAGE_KEYS.TRIP_EVENTS, storage).map(sanitizeTripEvent).filter(Boolean)

  const excludedAttachmentsCount = tripEvents.filter(ev => Boolean(String(ev?.docFileName || '').trim())).length

  return {
    schemaVersion: 2,
    baggageItems,
    loungeCards,
    travelWalletItems,
    boardingPasses: passes.map(serializePassForBackup),
    tickets,
    guestPassIds,
    tripEvents,
    excludedAttachmentsCount,
  }
}

export function loadCurrentWalletSnapshot(storage = globalThis.localStorage) {
  const passes = storage === globalThis.localStorage
    ? loadPasses()
    : readJsonArray(STORAGE_KEYS.PASSES, storage).map(normalizeWirePassForBackup).filter(Boolean)
  const baggageItems = storage === globalThis.localStorage
    ? loadBaggageItems()
    : readJsonArray(STORAGE_KEYS.BAGGAGE, storage).map(normalizeBaggageItem).filter(Boolean)
  const loungeCards = readJsonArray(STORAGE_KEYS.LOUNGE_CARDS, storage).map(normalizeLoungeCard).filter(Boolean)
  const travelWalletItems = readJsonArray(STORAGE_KEYS.TRAVEL_WALLET, storage).map(normalizeTravelCard).filter(Boolean)
  const tickets = readJsonArray(STORAGE_KEYS.TICKETS, storage).map(normalizeTicket).filter(Boolean)
  const guestPassIds = [...new Set(readJsonArray(STORAGE_KEYS.GUEST_PASSES, storage).map(x => String(x || '').trim()).filter(Boolean))]
  const tripEvents = storage === globalThis.localStorage
    ? loadTripEvents()
    : readJsonArray(STORAGE_KEYS.TRIP_EVENTS, storage).map(sanitizeTripEvent).filter(Boolean)
  return { baggageItems, loungeCards, travelWalletItems, boardingPasses: passes, tickets, guestPassIds, tripEvents }
}

export function normalizeIncomingWalletBundle(rawBundle) {
  if (!rawBundle || typeof rawBundle !== 'object' || Array.isArray(rawBundle)) {
    throw Error('format')
  }
  const normalizeList = (rawArr, fn) => {
    const src = Array.isArray(rawArr) ? rawArr : []
    const items = []
    let rejected = 0
    for (const entry of src) {
      const parsed = fn(entry)
      if (parsed) items.push(parsed)
      else rejected++
    }
    return { items, rejected }
  }
  const bag = normalizeList(rawBundle.baggageItems, normalizeBaggageItem)
  const lounge = normalizeList(rawBundle.loungeCards, normalizeLoungeCard)
  const travel = normalizeList(rawBundle.travelWalletItems, normalizeTravelCard)
  const passes = normalizeList(rawBundle.boardingPasses, normalizeWirePassForBackup)
  const tickets = normalizeList(rawBundle.tickets, normalizeTicket)
  const events = normalizeList(rawBundle.tripEvents, sanitizeTripEvent)
  const rawGuests = Array.isArray(rawBundle.guestPassIds) ? rawBundle.guestPassIds : []
  const guestPassIds = [...new Set(rawGuests.map(x => String(x || '').trim()).filter(Boolean))]
  const rejectedCounts = {
    baggageItems: bag.rejected,
    loungeCards: lounge.rejected,
    travelWalletItems: travel.rejected,
    boardingPasses: passes.rejected,
    tickets: tickets.rejected,
    tripEvents: events.rejected,
  }
  const rejectedTotal = Object.values(rejectedCounts).reduce((a, b) => a + b, 0)
  return {
    baggageItems: bag.items,
    loungeCards: lounge.items,
    travelWalletItems: travel.items,
    boardingPasses: passes.items,
    tickets: tickets.items,
    guestPassIds,
    tripEvents: events.items,
    rejectedCounts,
    rejectedTotal,
  }
}

export function planWalletBackupRestore(rawIncoming, current = loadCurrentWalletSnapshot()) {
  const incoming = normalizeIncomingWalletBundle(rawIncoming)

  // D08: Merge boardingPasses FIRST so passIdRemap keeps baggageItems and guestPassIds aligned with final pass IDs.
  const passPlan = mergeCategory(current.boardingPasses, incoming.boardingPasses, {
    matchFn: (a, b) => samePass(a, b),
    contentFields: [
      'raw', 'number', 'from', 'to', 'date', 'passenger', 'pnr', 'seat',
      'barcodeFormat', 'displayFormat', 'messageEncoding', 'archivedAt',
      'fastTrackCode', 'fastTrackFormat', 'loungeAccessCode', 'loungeFormat', 'loungeProvider', 'baggageInfo',
    ],
  })
  const remappedIncomingBaggage = incoming.baggageItems.map(b =>
    b.passId && passPlan.idRemap.has(b.passId) ? { ...b, passId: passPlan.idRemap.get(b.passId) } : b,
  )
  const bagPlan = mergeCategory(current.baggageItems, remappedIncomingBaggage, {
    keyFn: x => `${x.passId}|${normStr(x.tagNumber || x.label)}`,
    contentFields: ['passId', 'kind', 'status', 'label', 'tagNumber', 'weightKg', 'notes'],
  })
  const loungePlan = mergeCategory(current.loungeCards, incoming.loungeCards, {
    keyFn: x => `${normStr(x.service)}|${String(x.rawValue || x.payload || '').trim()}`,
    contentFields: ['service', 'payload', 'format'],
  })
  const travelPlan = mergeCategory(current.travelWalletItems, incoming.travelWalletItems, {
    keyFn: x => `${normStr(x.kind)}|${normStr(x.title)}|${normStr(x.code)}|${String(x.qrPayload || '').trim()}`,
    contentFields: ['kind', 'title', 'subtitle', 'code', 'validUntil', 'phone', 'notes', 'qrPayload'],
  })
  const ticketPlan = mergeCategory(current.tickets, incoming.tickets, {
    keyFn: x => {
      const digits = String(x.ticketNumber || '').replace(/\D/g, '')
      if (digits.length >= 10) return 'tn:' + digits
      return `${normStr(x.pnr)}|${normStr(x.flightNumber)}|${normStr(x.route)}|${normStr(x.date)}`
    },
    contentFields: ['pnr', 'ticketNumber', 'route', 'flightNumber', 'date', 'vendor', 'baggageFare', 'price'],
  })
  const eventPlan = mergeCategory(current.tripEvents, incoming.tripEvents, {
    keyFn: x => `${normStr(x.kind || 'hotel')}|${String(x.startDate || '').slice(0, 10)}|${normStr(x.title)}|${normStr(x.confirmationCode)}`,
    contentFields: ['kind', 'title', 'startDate', 'endDate', 'confirmationCode', 'address', 'localAddress', 'roomOrDetails', 'externalUrl', 'notes', 'bookingStatus', 'priceAmount', 'currency', 'mandatoryFee', 'depositHold', 'personalShare', 'shareLabel', 'cardLabel', 'freeCancelUntil', 'docFileName'],
  })

  // D08: Resolve guestPassIds ownership through passIdRemap without leaving dangling IDs or silently flipping ownership.
  const curGuestSet = new Set(current.guestPassIds)
  const incGuestSet = new Set(incoming.guestPassIds)
  const mergedGuestSet = new Set(curGuestSet)
  const handledIncomingGuestIds = new Set()
  let guestNew = 0
  let guestMatching = 0
  let guestOwnershipConflicts = 0

  for (const { ex, inc, finalId } of passPlan.matchedPairs) {
    const localGuest = curGuestSet.has(ex.id)
    const incGuest = incGuestSet.has(inc.id) || incGuestSet.has(finalId)
    if (inc.id) handledIncomingGuestIds.add(inc.id)
    if (finalId) handledIncomingGuestIds.add(finalId)
    if (localGuest && incGuest) {
      mergedGuestSet.add(finalId)
      guestMatching++
    } else if (!localGuest && incGuest) {
      guestOwnershipConflicts++
      // Protect personal stats when incoming guest mark is equally fresh or newer; if local is strictly newer, keep personal.
      if (itemTimestamp(inc) >= itemTimestamp(ex)) {
        mergedGuestSet.add(finalId)
      }
    } else if (localGuest && !incGuest) {
      guestOwnershipConflicts++
      // Protect personal stats: keep guest mark unless incoming personal edit is strictly newer.
      if (itemTimestamp(inc) > itemTimestamp(ex)) {
        mergedGuestSet.delete(finalId)
      }
    }
  }
  for (const rawGid of incGuestSet) {
    if (handledIncomingGuestIds.has(rawGid)) continue
    const gid = passPlan.idRemap.get(rawGid) || rawGid
    if (curGuestSet.has(gid)) {
      guestMatching++
    } else {
      mergedGuestSet.add(gid)
      guestNew++
    }
  }
  for (const [oldId, newId] of passPlan.idRemap.entries()) {
    if (oldId !== newId) mergedGuestSet.delete(oldId)
  }
  const mergedGuestIds = [...mergedGuestSet]

  const categories = [
    ['baggageItems', incoming.baggageItems.length, current.baggageItems.length],
    ['loungeCards', incoming.loungeCards.length, current.loungeCards.length],
    ['travelWalletItems', incoming.travelWalletItems.length, current.travelWalletItems.length],
    ['boardingPasses', incoming.boardingPasses.length, current.boardingPasses.length],
    ['tickets', incoming.tickets.length, current.tickets.length],
    ['guestPassIds', incoming.guestPassIds.length, current.guestPassIds.length],
    ['tripEvents', incoming.tripEvents.length, current.tripEvents.length],
  ]

  const missingCategories = categories.filter(([, incCount]) => incCount === 0).map(([name]) => name)
  const incomingTotal = categories.reduce((s, [, c]) => s + c, 0)
  const existingTotal = categories.reduce((s, [, , c]) => s + c, 0)
  const newCount = bagPlan.newCount + loungePlan.newCount + travelPlan.newCount + passPlan.newCount + ticketPlan.newCount + eventPlan.newCount + guestNew
  const matchingCount = bagPlan.matchingCount + loungePlan.matchingCount + travelPlan.matchingCount + passPlan.matchingCount + ticketPlan.matchingCount + eventPlan.matchingCount + guestMatching
  const conflictingCount = bagPlan.conflictingCount + loungePlan.conflictingCount + travelPlan.conflictingCount + passPlan.conflictingCount + ticketPlan.conflictingCount + eventPlan.conflictingCount + guestOwnershipConflicts
  const replaceRemovedCount = Math.max(0, existingTotal - matchingCount - conflictingCount)
  const referencedAttachmentsCount = incoming.tripEvents.filter(ev => Boolean(String(ev?.docFileName || '').trim())).length

  return {
    incoming,
    merged: {
      baggageItems: bagPlan.merged,
      loungeCards: loungePlan.merged,
      travelWalletItems: travelPlan.merged,
      boardingPasses: passPlan.merged,
      tickets: ticketPlan.merged,
      guestPassIds: mergedGuestIds,
      tripEvents: eventPlan.merged,
    },
    counts: {
      baggageItems: incoming.baggageItems.length,
      loungeCards: incoming.loungeCards.length,
      travelWalletItems: incoming.travelWalletItems.length,
      boardingPasses: incoming.boardingPasses.length,
      tickets: incoming.tickets.length,
      guestPassIds: incoming.guestPassIds.length,
      tripEvents: incoming.tripEvents.length,
    },
    rejectedCounts: incoming.rejectedCounts,
    rejectedTotal: incoming.rejectedTotal,
    guestOwnershipConflicts,
    passIdRemap: Object.fromEntries(passPlan.idRemap),
    incomingTotal,
    existingTotal,
    newCount,
    matchingCount,
    conflictingCount,
    missingCategories,
    replaceRemovedCount,
    referencedAttachmentsCount,
  }
}

export async function countMissingImportedAttachments(tripEvents = []) {
  let missing = 0
  for (const ev of Array.isArray(tripEvents) ? tripEvents : []) {
    if (!ev?.docFileName) continue
    const localDoc = await getTripDoc(ev.id).catch(() => null)
    if (!localDoc) missing++
  }
  return missing
}

export const WALLET_PRE_RESTORE_SNAPSHOT_KEY = 'skyobs.wallet.preRestore.v1'

const WALLET_STORAGE_KEY_TO_CATEGORY = Object.freeze({
  [STORAGE_KEYS.BAGGAGE]: 'baggageItems',
  [STORAGE_KEYS.LOUNGE_CARDS]: 'loungeCards',
  [STORAGE_KEYS.TRAVEL_WALLET]: 'travelWalletItems',
  [STORAGE_KEYS.PASSES]: 'boardingPasses',
  [STORAGE_KEYS.TICKETS]: 'tickets',
  [STORAGE_KEYS.GUEST_PASSES]: 'guestPassIds',
  [STORAGE_KEYS.TRIP_EVENTS]: 'tripEvents',
})

function readBackMatches(storage, key, expectedVal) {
  try {
    const actual = storage?.getItem?.(key) ?? null
    return expectedVal == null ? actual === null : actual === expectedVal
  } catch {
    return false
  }
}

export function loadWalletPreRestoreSnapshot(storage = globalThis.localStorage) {
  try {
    const raw = storage?.getItem?.(WALLET_PRE_RESTORE_SNAPSHOT_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (!parsed || typeof parsed !== 'object' || !parsed.entries || typeof parsed.entries !== 'object') return null
    const validEntries = {}
    let count = 0
    for (const k of Object.keys(WALLET_STORAGE_KEY_TO_CATEGORY)) {
      if (Object.prototype.hasOwnProperty.call(parsed.entries, k)) {
        const v = parsed.entries[k]
        validEntries[k] = v == null ? null : String(v)
        count++
      }
    }
    if (!count) return null
    return {
      savedAt: Number(parsed.savedAt) || 0,
      mode: parsed.mode === 'replace' ? 'replace' : 'merge',
      entries: validEntries,
    }
  } catch {
    return null
  }
}

function saveWalletPreRestoreSnapshot(entries, mode, storage) {
  // Never overwrite an already-saved unresolved pre-restore snapshot from an earlier partial rollback.
  if (loadWalletPreRestoreSnapshot(storage)) {
    return { saved: true, createdNew: false, preservedExisting: true }
  }
  const payload = JSON.stringify({ savedAt: Date.now(), mode, entries })
  const res = writeLocalItem(WALLET_PRE_RESTORE_SNAPSHOT_KEY, payload, storage, null)
  const verified = res.ok && readBackMatches(storage, WALLET_PRE_RESTORE_SNAPSHOT_KEY, payload)
  return { saved: verified, createdNew: verified, preservedExisting: false }
}

export function clearWalletPreRestoreSnapshot(storage = globalThis.localStorage) {
  const res = removeLocalItem(WALLET_PRE_RESTORE_SNAPSHOT_KEY, storage, null)
  return res.ok && readBackMatches(storage, WALLET_PRE_RESTORE_SNAPSHOT_KEY, null)
}

/**
 * Retries restoring all wallet categories from a saved (or in-memory) pre-restore snapshot.
 * Verifies every write/delete with read-back; clears the snapshot ONLY when every key is verified restored.
 */
export function recoverWalletFromPreRestoreSnapshot(
  storage = globalThis.localStorage,
  win = globalThis.window,
  snapshotOverride = null,
) {
  const snap = snapshotOverride?.entries ? snapshotOverride : loadWalletPreRestoreSnapshot(storage)
  if (!snap?.entries) {
    return {
      ok: false,
      reason: 'missing',
      rollbackState: 'none',
      restoredKeys: [],
      failedKeys: [],
      failedCategories: [],
      recoverySnapshotSaved: false,
    }
  }
  const restoredKeys = []
  const failedKeys = []
  for (const [k, prevVal] of Object.entries(snap.entries)) {
    if (!Object.prototype.hasOwnProperty.call(WALLET_STORAGE_KEY_TO_CATEGORY, k)) continue
    const rb = prevVal == null
      ? removeLocalItem(k, storage, null)
      : writeLocalItem(k, prevVal, storage, null)
    const verified = rb.ok && readBackMatches(storage, k, prevVal)
    if (verified) restoredKeys.push(k)
    else failedKeys.push(k)
  }
  if (failedKeys.length === 0) {
    clearWalletPreRestoreSnapshot(storage)
    for (const [k, prevVal] of Object.entries(snap.entries)) {
      if (!Object.prototype.hasOwnProperty.call(WALLET_STORAGE_KEY_TO_CATEGORY, k)) continue
      mirrorIosIfHydrated(k, prevVal, storage, win)
    }
    try {
      const evs = readJsonArray(STORAGE_KEYS.TRIP_EVENTS, storage)
      win?.dispatchEvent?.(new CustomEvent('skyobs-trip-events-changed', { detail: { count: evs.length } }))
    } catch {}
    return {
      ok: true,
      reason: null,
      rollbackState: 'complete',
      restoredKeys,
      failedKeys: [],
      failedCategories: [],
      recoverySnapshotSaved: false,
    }
  }
  return {
    ok: false,
    reason: 'partial',
    rollbackState: 'partial',
    restoredKeys,
    failedKeys,
    failedCategories: failedKeys.map(k => WALLET_STORAGE_KEY_TO_CATEGORY[k] || k),
    recoverySnapshotSaved: Boolean(loadWalletPreRestoreSnapshot(storage)),
  }
}

/**
 * Atomic restore of all 7 wallet categories with verified rollback & pre-restore recovery snapshot.
 * Default mode is `'merge'` (empty categories NEVER delete existing records).
 * Full replacement requires explicit `mode: 'replace'`.
 * iOS native Preferences mirroring is deferred until ALL 7 local writes succeed and verify.
 */
export function applyWalletBackupRestore(
  rawIncoming,
  { mode = 'merge', storage = globalThis.localStorage, win = globalThis.window } = {},
) {
  const safeMode = mode === 'replace' ? 'replace' : 'merge'
  const current = loadCurrentWalletSnapshot(storage)
  const plan = planWalletBackupRestore(rawIncoming, current)
  const target = safeMode === 'replace' ? plan.incoming : plan.merged

  // F08/F09: Never overwrite any wallet category whose existing damaged records could not be safely backed up.
  const guardedCategories = [
    [STORAGE_KEYS.BAGGAGE, normalizeBaggageItem],
    [STORAGE_KEYS.LOUNGE_CARDS, normalizeLoungeCard],
    [STORAGE_KEYS.TRAVEL_WALLET, normalizeTravelCard],
    [STORAGE_KEYS.PASSES, normalizeWirePassForBackup],
    [STORAGE_KEYS.TICKETS, normalizeTicket],
    [STORAGE_KEYS.TRIP_EVENTS, sanitizeTripEvent],
  ]
  for (const [k, acceptFn] of guardedCategories) {
    const guard = canSafelyOverwriteStored(k, acceptFn, storage)
    if (!guard.ok) {
      return {
        ok: false,
        mode: safeMode,
        reason: guard.reason,
        blockedKey: k,
        error: Error(guard.reason),
        rolledBack: false,
        rollbackState: 'none',
        failedRollbackKeys: [],
        failedRollbackCategories: [],
        recoverySnapshotSaved: Boolean(loadWalletPreRestoreSnapshot(storage)),
        plan,
      }
    }
  }

  const writes = [
    [STORAGE_KEYS.BAGGAGE, JSON.stringify(target.baggageItems)],
    [STORAGE_KEYS.LOUNGE_CARDS, JSON.stringify(target.loungeCards)],
    [STORAGE_KEYS.TRAVEL_WALLET, JSON.stringify(target.travelWalletItems)],
    [STORAGE_KEYS.PASSES, JSON.stringify(target.boardingPasses)],
    [STORAGE_KEYS.TICKETS, JSON.stringify(target.tickets)],
    [STORAGE_KEYS.GUEST_PASSES, JSON.stringify(target.guestPassIds)],
    [STORAGE_KEYS.TRIP_EVENTS, JSON.stringify(target.tripEvents)],
  ]

  // Capture exact pre-restore raw values so partial failure rolls back cleanly and can be retried.
  const snapshot = new Map()
  for (const [k] of writes) {
    try {
      snapshot.set(k, storage?.getItem?.(k) ?? null)
    } catch (err) {
      return {
        ok: false,
        mode: safeMode,
        reason: 'security',
        error: err,
        rolledBack: false,
        rollbackState: 'none',
        failedRollbackKeys: [],
        failedRollbackCategories: [],
        recoverySnapshotSaved: false,
        plan,
      }
    }
  }

  const snapshotEntries = Object.fromEntries(snapshot.entries())
  const snapRecord = { savedAt: Date.now(), mode: safeMode, entries: snapshotEntries }
  const snapSave = saveWalletPreRestoreSnapshot(snapshotEntries, safeMode, storage)

  const writtenKeys = []
  for (const [k, val] of writes) {
    // Write locally first (win=null) so iOS Preferences is NOT mutated before all 7 keys succeed.
    const res = writeLocalItem(k, val, storage, null)
    const verified = res.ok && readBackMatches(storage, k, val)
    if (!verified) {
      if (writtenKeys.length === 0) {
        if (snapSave.createdNew) clearWalletPreRestoreSnapshot(storage)
        return {
          ok: false,
          mode: safeMode,
          reason: res.ok ? 'write' : res.reason,
          failedKey: k,
          error: res.error || Error('write_verification_failed'),
          rolledBack: false,
          rollbackState: 'none',
          failedRollbackKeys: [],
          failedRollbackCategories: [],
          recoverySnapshotSaved: Boolean(loadWalletPreRestoreSnapshot(storage)),
          preRestoreSnapshot: snapRecord,
          plan,
        }
      }
      // Roll back every key already modified in this batch and verify each key via read-back.
      const failedRollbackKeys = []
      for (const prevKey of [...writtenKeys].reverse()) {
        const prevVal = snapshot.get(prevKey)
        const rb = prevVal == null
          ? removeLocalItem(prevKey, storage, null)
          : writeLocalItem(prevKey, prevVal, storage, null)
        const rbVerified = rb.ok && readBackMatches(storage, prevKey, prevVal)
        if (!rbVerified) failedRollbackKeys.push(prevKey)
      }
      if (failedRollbackKeys.length === 0) {
        if (snapSave.createdNew) clearWalletPreRestoreSnapshot(storage)
        return {
          ok: false,
          mode: safeMode,
          reason: res.ok ? 'write' : res.reason,
          failedKey: k,
          error: res.error || Error('write_verification_failed'),
          rolledBack: true,
          rollbackState: 'complete',
          failedRollbackKeys: [],
          failedRollbackCategories: [],
          recoverySnapshotSaved: Boolean(loadWalletPreRestoreSnapshot(storage)),
          preRestoreSnapshot: snapRecord,
          plan,
        }
      }
      // Partial rollback: NEVER claim rolledBack=true and NEVER delete the pre-restore snapshot.
      const failedRollbackCategories = failedRollbackKeys.map(fk => WALLET_STORAGE_KEY_TO_CATEGORY[fk] || fk)
      return {
        ok: false,
        mode: safeMode,
        reason: res.ok ? 'write' : res.reason,
        failedKey: k,
        error: res.error || Error('write_verification_failed'),
        rolledBack: false,
        rollbackState: 'partial',
        failedRollbackKeys,
        failedRollbackCategories,
        recoverySnapshotSaved: Boolean(loadWalletPreRestoreSnapshot(storage)),
        preRestoreSnapshot: snapRecord,
        plan,
      }
    }
    writtenKeys.push(k)
  }

  // All 7 writes succeeded and verified: clear temporary recovery snapshot and mirror atomically to iOS.
  clearWalletPreRestoreSnapshot(storage)
  for (const [k, val] of writes) {
    mirrorIosIfHydrated(k, val, storage, win)
  }

  try {
    win?.dispatchEvent?.(new CustomEvent('skyobs-trip-events-changed', { detail: { count: target.tripEvents.length } }))
  } catch {}

  return {
    ok: true,
    mode: safeMode,
    reason: null,
    error: null,
    rolledBack: false,
    rollbackState: 'none',
    failedRollbackKeys: [],
    failedRollbackCategories: [],
    recoverySnapshotSaved: false,
    plan,
    counts: plan.counts,
  }
}

export function formatWalletRestoreFailureMessage(result, lang = getWebLang()) {
  if (result?.reason === 'damaged_unprotected' || result?.reason === 'damaged_overflow') {
    return storageErrorMessage(result.reason, lang)
  }
  const base = storageErrorMessage(result?.reason, lang)
  if (result?.rollbackState === 'partial') {
    const cats = (result.failedRollbackCategories || []).map(c => walletCategoryLabel(c, lang)).join(', ')
    if (result.recoverySnapshotSaved) {
      return base + ' ' + uiFormat(
        tr(
          'Восстановление прервано, откат завершён не полностью. Требуют проверки разделы: %1$s. Исходная копия до импорта сохранена — повторите откат после освобождения места.',
          'Restore was interrupted and rollback was incomplete. Categories needing recovery: %1$s. Your pre-import copy was kept — retry rollback after freeing space.',
          lang,
        ),
        cats,
      )
    }
    return base + ' ' + uiFormat(
      tr(
        'Восстановление прервано, откат завершён не полностью. Требуют проверки разделы: %1$s. Свободного места не хватило даже для снимка отката — экспортируйте текущие данные вручную.',
        'Restore was interrupted and rollback was incomplete. Categories needing recovery: %1$s. Not enough space remained to save a rollback snapshot — export your data manually.',
        lang,
      ),
      cats,
    )
  }
  if (result?.rollbackState === 'none') {
    return base + ' ' + tr(
      'Восстановление отменено до записи. Предыдущие данные не затронуты.',
      'Restore stopped before writing. Previous data was not modified.',
      lang,
    )
  }
  return base + ' ' + tr(
    'Не удалось восстановить копию. Предыдущие данные возвращены и проверены.',
    'Restore failed. Previous data was rolled back and verified.',
    lang,
  )
}

export function formatWalletRollbackRetryMessage(result, lang = getWebLang()) {
  if (result?.ok) {
    return tr(
      'Предыдущие данные кошелька полностью восстановлены из снимка отката.',
      'Previous wallet data was fully recovered from the rollback snapshot.',
      lang,
    )
  }
  const cats = (result?.failedCategories || []).map(c => walletCategoryLabel(c, lang)).join(', ')
  return uiFormat(
    tr(
      'Откат снова выполнен не полностью. Требуют проверки разделы: %1$s. Снимок до импорта сохранён.',
      'Rollback was still incomplete. Categories needing recovery: %1$s. The pre-import snapshot was kept.',
      lang,
    ),
    cats,
  )
}

export function walletCategoryLabel(key, lang = getWebLang()) {
  switch (key) {
    case 'baggageItems': return tr('Багаж', 'Baggage', lang)
    case 'loungeCards': return tr('Карты бизнес-залов', 'Lounge cards', lang)
    case 'travelWalletItems': return tr('Другие карточки', 'Travel cards', lang)
    case 'boardingPasses': return tr('Посадочные талоны', 'Boarding passes', lang)
    case 'tickets': return tr('Билеты', 'Tickets', lang)
    case 'guestPassIds': return tr('Чужие талоны', 'Guest passes', lang)
    case 'tripEvents': return tr('Бронирования', 'Bookings', lang)
    default: return key
  }
}

export function formatWalletRestoreSummary(plan, missingAttachments = 0, lang = getWebLang()) {
  const c = plan.counts
  const parts = [
    uiFormat(
      tr('Восстановлено: багаж %1$d, лаунж %2$d, карточки %3$d', 'Restored: bags %1$d, lounge %2$d, cards %3$d', lang),
      c.baggageItems,
      c.loungeCards,
      c.travelWalletItems,
    ),
  ]
  if (c.boardingPasses) parts.push(uiFormat(tr('талоны %1$d', 'passes %1$d', lang), c.boardingPasses))
  if (c.tickets) parts.push(uiFormat(tr('билеты %1$d', 'tickets %1$d', lang), c.tickets))
  if (c.tripEvents) parts.push(uiFormat(tr('брони %1$d', 'bookings %1$d', lang), c.tripEvents))
  let msg = parts.join(', ')
  if (missingAttachments > 0) {
    msg += ' · ' + uiFormat(
      tr('Файлы вложений (%1$d) отсутствуют на этом устройстве и не перенесены из копии.', 'Attachment files (%1$d) are not on this device and were not transferred from the backup.', lang),
      missingAttachments,
    )
  }
  return msg
}

export function formatWalletExportSummary(bundle, lang = getWebLang()) {
  const base = tr('Копия кошелька (.skyobs-wallet) зашифрована и сохранена.', 'Wallet backup (.skyobs-wallet) encrypted and saved.', lang)
  const excluded = Number(bundle?.excludedAttachmentsCount) || 0
  if (excluded > 0) {
    return base + ' ' + uiFormat(
      tr('Вложения броней (%1$d) не входят в .skyobs-wallet — экспортируются только данные броней.', 'Booking attachments (%1$d) are not included in .skyobs-wallet — only booking details are exported.', lang),
      excluded,
    )
  }
  return base
}

export async function exportEncryptedWalletBackup(password, storage = globalThis.localStorage) {
  const bundle = buildWalletBackupBundle(storage)
  const bytes = await encodeWalletBackup(bundle, password)
  return { bundle, bytes }
}

export async function decodeAndPlanWalletBackup(inputBytes, password, storage = globalThis.localStorage) {
  const decoded = await decodeWalletBackup(inputBytes, password)
  const plan = planWalletBackupRestore(decoded, loadCurrentWalletSnapshot(storage))
  const missingAttachments = await countMissingImportedAttachments(plan.incoming.tripEvents)
  return { decoded, plan, missingAttachments }
}

/**
 * Interactive preview dialog used by BOTH Wallet section and Settings -> Data & backups.
 * Default action is safe Merge; Full Replace requires explicit second confirmation.
 */
export function openWalletRestorePreviewDialog(plan, missingAttachments = 0, lang = getWebLang()) {
  return new Promise(resolve => {
    const dlg = document.createElement('dialog')
    dlg.className = 'walletRestoreDlg'
    const form = document.createElement('div')
    form.className = 'tripDlgForm'

    const add = (tag, text = '', cls = '') => {
      const n = document.createElement(tag)
      if (text) n.textContent = text
      if (cls) n.className = cls
      form.append(n)
      return n
    }

    add('h3', tr('Импорт копии кошелька', 'Import wallet backup', lang))
    add('p', uiFormat(tr('Записей в копии: %1$d', 'Records in backup: %1$d', lang), plan.incomingTotal))
    add('p', uiFormat(
      tr('Новых: %1$d · Совпадающих: %2$d · Конфликтов: %3$d', 'New: %1$d · Matching: %2$d · Conflicts: %3$d', lang),
      plan.newCount,
      plan.matchingCount,
      plan.conflictingCount,
    ))
    if (plan.conflictingCount > 0) {
      add('small', tr('При конфликтах сохраняются более свежие изменения.', 'Conflict resolution: newer edits are kept.', lang), 'muted')
    }
    if (plan.missingCategories.length) {
      const names = plan.missingCategories.map(k => walletCategoryLabel(k, lang)).join(', ')
      add('small', uiFormat(tr('Отсутствуют в копии (при объединении сохранятся): %1$s', 'Empty categories in backup (kept in merge): %1$s', lang), names), 'muted')
    }
    if (plan.existingTotal > 0) {
      add('small', uiFormat(
        tr('Сейчас на устройстве: %1$d записей. Полная замена удалит существующих записей: %2$d.', 'Current data on device: %1$d records. Full replace will remove %2$d existing records.', lang),
        plan.existingTotal,
        plan.replaceRemovedCount,
      ), 'muted')
    }
    if (plan.rejectedTotal > 0) {
      add('small', uiFormat(
        tr('Невозможно импортировать повреждённых или пустых записей: %1$d.', 'Records that cannot be imported (invalid or empty): %1$d.', lang),
        plan.rejectedTotal,
      ), 'warn')
    }
    if (missingAttachments > 0) {
      add('small', uiFormat(
        tr('Файлы вложений (%1$d) отсутствуют на этом устройстве и не перенесены из копии.', 'Attachment files (%1$d) are not on this device and were not transferred from the backup.', lang),
        missingAttachments,
      ), 'warn')
    }

    const replaceConfirmBox = document.createElement('div')
    replaceConfirmBox.hidden = true
    replaceConfirmBox.className = 'tripSaveErr'
    const warnTxt = document.createElement('div')
    warnTxt.textContent = tr('Существующие данные кошелька будут полностью заменены данными из копии. Продолжить?', 'Existing wallet data will be replaced with the backup snapshot. Continue?', lang)
    const confirmReplaceBtn = document.createElement('button')
    confirmReplaceBtn.type = 'button'
    confirmReplaceBtn.className = 'danger miniBtn'
    confirmReplaceBtn.textContent = tr('Подтвердить полную замену', 'Confirm full replacement', lang)
    replaceConfirmBox.append(warnTxt, confirmReplaceBtn)
    form.append(replaceConfirmBox)

    const acts = document.createElement('div')
    acts.className = 'actions'
    const mergeBtn = document.createElement('button')
    mergeBtn.type = 'button'
    mergeBtn.textContent = tr('Объединить данные', 'Merge data', lang)
    const replaceBtn = document.createElement('button')
    replaceBtn.type = 'button'
    replaceBtn.className = 'quiet danger'
    replaceBtn.textContent = tr('Полностью заменить', 'Replace all', lang)
    const cancelBtn = document.createElement('button')
    cancelBtn.type = 'button'
    cancelBtn.className = 'quiet'
    cancelBtn.textContent = tr('Отмена', 'Cancel', lang)
    acts.append(mergeBtn, replaceBtn, cancelBtn)
    form.append(acts)

    let settled = false
    const finish = choice => {
      if (settled) return
      settled = true
      dlg.close()
      resolve(choice)
    }
    mergeBtn.onclick = () => finish('merge')
    replaceBtn.onclick = () => {
      replaceConfirmBox.hidden = false
      replaceBtn.disabled = true
    }
    confirmReplaceBtn.onclick = () => finish('replace')
    cancelBtn.onclick = () => finish(null)
    dlg.addEventListener('cancel', e => { e.preventDefault(); finish(null) })
    dlg.addEventListener('close', () => { dlg.remove(); if (!settled) { settled = true; resolve(null) } })

    dlg.append(form)
    document.body.append(dlg)
    dlg.showModal()
  })
}
