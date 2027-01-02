// Unified localStorage reliability, error classification, and iOS Capacitor storage mirroring.
// Zero circular imports with app/wallet/trip-events/ios-bridge.
// Binary attachments NEVER go into Preferences (UserDefaults); they mirror via Capacitor Filesystem Directory.Data.
import { tr, getWebLang } from './i18n.mjs'

export const STORAGE_KEYS = Object.freeze({
  FLIGHTS: 'skyguard-web-v1',
  HISTORY: 'skyobs-history-1',
  PASSES: 'skyobs_passes_v1',
  TRIP_EVENTS: 'skyobs.tripEvents.v1',
  BAGGAGE: 'skyobs.baggage.v1',
  TICKETS: 'skyobs.tickets.v1',
  TRAVEL_WALLET: 'skyobs.travelWallet.v1',
  LOUNGE_CARDS: 'skyobs.loungeCards.v1',
  GUEST_PASSES: 'skyobs.guestPasses.v1',
  TRIP_GROUPS: 'skyobs.tripGroups.v1',
  FAV_AIRPORTS: 'skyobs_fav_airports_v1',
  DOCS_PROFILE: 'skyobs_docs_profile_v1',
  LANG: 'skyobs.lang.v1',
  THEME: 'skyobs-theme',
  SHAPE: 'skyobs-shape',
  MODULES: 'skyobs-modules-v1',
  DISABLED_SOURCES: 'skyobs.disabledSources.v1',
  SKYLINK_BUDGET: 'skyobs.skylink.budget.v1',
  VFMCP_BUDGET: 'skyobs.vfmcp.budget.v1',
  IOS_REMINDERS: 'skyobs.ios.reminders.v1',
  // API keys are stored in Apple Keychain on iOS (never mirrored in plaintext Preferences).
  API_KEYS: 'skyobs_keys_v1',
})

// API_KEYS is intentionally excluded: secrets NEVER mirror into plaintext Capacitor Preferences.
export const IOS_MIRROR_KEYS = Object.freeze(
  Object.values(STORAGE_KEYS).filter(k => k !== STORAGE_KEYS.API_KEYS),
)
export const IOS_LEGACY_KEY_MAP = Object.freeze({
  skyobs_trip_events_v1: STORAGE_KEYS.TRIP_EVENTS,
})
export const IOS_HYDRATED_SENTINEL = 'skyobs.ios.hydrated.v1'
export const IOS_HYDRATED_CATEGORIES_KEY = 'skyobs.ios.hydrated.categories.v1'
export const IOS_RECOVERY_SNAPSHOT_PREFIX = 'skyobs.ios.recovery.'
export const IOS_UI_SETTING_KEYS = Object.freeze(new Set([
  STORAGE_KEYS.LANG,
  STORAGE_KEYS.THEME,
  STORAGE_KEYS.SHAPE,
  STORAGE_KEYS.MODULES,
  STORAGE_KEYS.DISABLED_SOURCES,
  STORAGE_KEYS.SKYLINK_BUDGET,
  STORAGE_KEYS.VFMCP_BUDGET,
  STORAGE_KEYS.IOS_REMINDERS,
]))
export const MAX_PREF_MIRROR_BYTES = 512 * 1024
const IOS_DOCS_DIR = 'skyobs-trip-docs'

function isIosFullyHydrated(ls) {
  try {
    return ls?.getItem?.(IOS_HYDRATED_SENTINEL) === '1'
  } catch {
    return false
  }
}

export function readHydratedIosCategories(ls) {
  try {
    const raw = ls?.getItem?.(IOS_HYDRATED_CATEGORIES_KEY)
    if (!raw) return new Set()
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed)) return new Set(parsed.filter(k => typeof k === 'string'))
    if (parsed && typeof parsed === 'object') return new Set(Object.keys(parsed).filter(k => parsed[k]))
    return new Set()
  } catch {
    return new Set()
  }
}

function writeHydratedIosCategories(ls, set) {
  try {
    const serialized = JSON.stringify([...set])
    ls?.setItem?.(IOS_HYDRATED_CATEGORIES_KEY, serialized)
    return ls?.getItem?.(IOS_HYDRATED_CATEGORIES_KEY) === serialized
  } catch {
    return false
  }
}

function legacyKeyForCanonical(canonicalKey) {
  for (const [legacyKey, target] of Object.entries(IOS_LEGACY_KEY_MAP)) {
    if (target === canonicalKey) return legacyKey
  }
  return null
}

async function verifiedPrefSet(prefs, key, value) {
  if (!prefs?.set || !prefs?.get) return false
  try {
    await prefs.set({ key, value })
    const back = await prefs.get({ key })
    return back?.value === value
  } catch {
    return false
  }
}

export function isNativeIos(doc = globalThis.document, win = globalThis.window) {
  return Boolean(doc?.documentElement?.dataset?.platform === 'ios' || win?.Capacitor?.isNativePlatform?.())
}

function capPlugins(win = globalThis.window) {
  return win?.Capacitor?.Plugins || null
}

export function classifyStorageError(err) {
  if (!err) return 'write'
  const name = String(err.name || '')
  const msg = String(err.message || '')
  const code = Number(err.code)
  if (
    name === 'QuotaExceededError' ||
    name === 'NS_ERROR_DOM_QUOTA_REACHED' ||
    code === 22 ||
    code === 1014 ||
    /quota|storage.*full|disk.*full|exceeded/i.test(msg)
  ) {
    return 'quota'
  }
  if (name === 'SecurityError' || /security|denied|blocked|access.*localStorage/i.test(msg)) {
    return 'security'
  }
  if (name === 'SyntaxError' || /json|unexpected token|corrupt/i.test(msg)) {
    return 'corrupt'
  }
  if (/unavailable|not available/i.test(msg)) {
    return 'unavailable'
  }
  return 'write'
}

export function storageErrorMessage(reason, lang = getWebLang()) {
  switch (reason) {
    case 'quota':
      return tr(
        'Недостаточно места на устройстве. Данные не изменены.',
        'Not enough storage space on this device. Data was not changed.',
        lang,
      )
    case 'security':
    case 'unavailable':
      return tr(
        'Хранилище недоступно. Данные не изменены.',
        'Storage is unavailable. Data was not changed.',
        lang,
      )
    case 'corrupt':
      return tr(
        'Сохранённые данные повреждены. Данные не изменены.',
        'Saved data is corrupted. Data was not changed.',
        lang,
      )
    case 'idb':
      return tr(
        'Не удалось сохранить вложение на устройстве.',
        'Could not save the attachment on this device.',
        lang,
      )
    case 'damaged_unprotected':
      return tr(
        'Не удалось сохранить резервную копию повреждённых записей. Сохранение остановлено, чтобы не потерять данные — сделайте локальный экспорт в Настройках.',
        'Could not save a backup copy of unreadable records. Saving was paused to prevent data loss — export a local backup in Settings.',
        lang,
      )
    case 'damaged_overflow':
      return tr(
        'Накопилось больше 50 повреждённых записей. Перезапись остановлена, чтобы не потерять остаток — сохраните локальную копию в Настройках.',
        'More than 50 unreadable records were found. Overwriting was paused to keep the rest safe — export a local backup in Settings.',
        lang,
      )
    default:
      return tr(
        'Не удалось сохранить изменения. Данные не изменены.',
        'Could not save changes. Data was not changed.',
        lang,
      )
  }
}

export function mirrorIosStorage(key, value, win = globalThis.window) {
  if (!isNativeIos(globalThis.document, win) || !IOS_MIRROR_KEYS.includes(key)) return false
  const prefs = capPlugins(win)?.Preferences
  if (!prefs?.set) return false
  try {
    if (value == null) {
      prefs.remove?.({ key })?.catch?.(() => {})
      return true
    }
    const text = String(value)
    // Never write oversized payloads or binary attachments into Preferences (UserDefaults).
    if (text.length > MAX_PREF_MIRROR_BYTES) return false
    prefs.set({ key, value: text })?.catch?.(() => {})
    return true
  } catch {
    return false
  }
}

export function writeLocalItem(key, value, storage = globalThis.localStorage, win = globalThis.window) {
  if (!storage || typeof storage.setItem !== 'function') {
    return { ok: false, reason: 'unavailable', error: Error('Storage unavailable') }
  }
  const text = String(value)
  try {
    storage.setItem(key, text)
  } catch (err) {
    return { ok: false, reason: classifyStorageError(err), error: err }
  }
  try {
    // F05: Never mark hydration complete from an ordinary or early writeLocalItem call.
    // Only mirror back to Preferences once the app (or this specific category) is hydrated.
    if (isNativeIos(globalThis.document, win) && key !== IOS_HYDRATED_SENTINEL && key !== IOS_HYDRATED_CATEGORIES_KEY) {
      if (isIosFullyHydrated(storage) || readHydratedIosCategories(storage).has(key)) {
        mirrorIosStorage(key, text, win)
      }
    }
  } catch {}
  return { ok: true, reason: null, error: null }
}

export function removeLocalItem(key, storage = globalThis.localStorage, win = globalThis.window) {
  if (!storage || typeof storage.removeItem !== 'function') {
    return { ok: false, reason: 'unavailable', error: Error('Storage unavailable') }
  }
  try {
    storage.removeItem(key)
  } catch (err) {
    return { ok: false, reason: classifyStorageError(err), error: err }
  }
  try {
    // F05: Never mark hydration complete and never remove unhydrated native Preferences copies.
    if (isNativeIos(globalThis.document, win) && key !== IOS_HYDRATED_SENTINEL && key !== IOS_HYDRATED_CATEGORIES_KEY) {
      if (isIosFullyHydrated(storage) || readHydratedIosCategories(storage).has(key)) {
        mirrorIosStorage(key, null, win)
      }
    }
  } catch {}
  return { ok: true, reason: null, error: null }
}

export function readLocalJson(key, fallback, storage = globalThis.localStorage) {
  if (!storage || typeof storage.getItem !== 'function') {
    return { ok: false, exists: false, value: fallback, reason: 'unavailable', error: Error('Storage unavailable') }
  }
  let raw
  try {
    raw = storage.getItem(key)
  } catch (err) {
    return { ok: false, exists: false, value: fallback, reason: classifyStorageError(err), error: err }
  }
  if (raw == null || raw === '') {
    return { ok: true, exists: false, value: fallback, reason: null, error: null }
  }
  try {
    return { ok: true, exists: true, value: JSON.parse(raw), reason: null, error: null }
  } catch (err) {
    return { ok: false, exists: true, value: fallback, reason: 'corrupt', error: err }
  }
}

export async function syncAllIosStorageToPreferences(win = globalThis.window, doc = globalThis.document) {
  if (!isNativeIos(doc, win)) return false
  const prefs = capPlugins(win)?.Preferences
  const ls = win?.localStorage
  if (!prefs?.set || !ls) return false
  const fullyHydrated = isIosFullyHydrated(ls)
  const hydratedCats = readHydratedIosCategories(ls)
  for (const key of IOS_MIRROR_KEYS) {
    const keyHydrated = fullyHydrated || hydratedCats.has(key)
    try {
      const val = ls.getItem(key)
      if (val == null) {
        // F04/F05: Never delete an unhydrated category from Preferences on background sync.
        if (keyHydrated) {
          await prefs.remove?.({ key })?.catch?.(() => {})
        }
      } else if (keyHydrated && val.length <= MAX_PREF_MIRROR_BYTES) {
        await prefs.set({ key, value: val })?.catch?.(() => {})
      }
    } catch {}
  }
  return true
}

/**
 * Restore mirrored iOS Preferences back to WebView localStorage safely per category.
 * Guarantees (F04, F05, F06, F11):
 * - A single UI setting (e.g. theme) in WebView NEVER counts as full hydration and NEVER deletes native user data.
 * - Partial write failures leave IOS_HYDRATED_SENTINEL unset so only failed/pending categories retry on next launch,
 *   and background sync NEVER deletes unhydrated categories from Preferences.
 * - Legacy keys (skyobs_trip_events_v1) are deleted ONLY after verified read-back of both canonical Preferences and localStorage.
 * - Ambiguous pre-sentinel local+native conflicts preserve the native copy under IOS_RECOVERY_SNAPSHOT_PREFIX + key before touching anything.
 * - Intact hydrated WebView storage is NEVER overwritten and intentional deletions/empty lists are NEVER resurrected.
 */
export async function restoreIosMirroredStorage(doc = globalThis.document, win = globalThis.window) {
  const emptyResult = {
    restored: false,
    completed: false,
    restoredKeys: [],
    failedKeys: [],
    migratedLegacy: false,
    preservedBackups: [],
  }
  if (!isNativeIos(doc, win)) return emptyResult
  const prefs = capPlugins(win)?.Preferences
  const ls = win?.localStorage
  if (!prefs?.get || !ls) return emptyResult

  let hydrated = false
  let hydratedCats
  try {
    hydrated = isIosFullyHydrated(ls)
    hydratedCats = readHydratedIosCategories(ls)
  } catch {
    return emptyResult
  }

  const restoredKeys = []
  const failedKeys = []
  const preservedBackups = []
  let migratedLegacy = false

  // Case 1 (F11): WebView storage is already completely hydrated and intact — never overwrite or resurrect deleted items.
  if (hydrated) {
    for (const [legacyKey, canonicalKey] of Object.entries(IOS_LEGACY_KEY_MAP)) {
      try {
        const legacyVal = (await prefs.get({ key: legacyKey }))?.value ?? null
        if (legacyVal == null) continue
        // Only remove stray legacy key if canonical destination is already confirmed present.
        const canonLocal = ls.getItem(canonicalKey)
        const canonNative = (await prefs.get({ key: canonicalKey }))?.value ?? null
        if (canonLocal != null || canonNative != null) {
          await prefs.remove?.({ key: legacyKey })?.catch?.(() => {})
        }
      } catch {}
    }
    return { restored: false, completed: true, restoredKeys, failedKeys, migratedLegacy: false, preservedBackups }
  }

  // Case 2 (F04/F05/F06/F11): Reconcile every category individually without destructive reverse-sync.
  for (const key of IOS_MIRROR_KEYS) {
    if (hydratedCats.has(key)) continue
    let localVal
    try {
      localVal = ls.getItem(key)
    } catch {
      failedKeys.push(key)
      continue
    }

    let nativeVal = null
    try {
      nativeVal = (await prefs.get({ key }))?.value ?? null
    } catch {
      failedKeys.push(key)
      continue
    }

    const legacyKey = legacyKeyForCanonical(key)
    let legacyVal = null
    if (legacyKey) {
      try {
        legacyVal = (await prefs.get({ key: legacyKey }))?.value ?? null
      } catch {
        failedKeys.push(key)
        continue
      }
    }

    // Subcase 2A: Missing locally -> restore from native Preferences (or legacy alias).
    if (localVal == null) {
      const fromLegacy = nativeVal == null && legacyVal != null
      const recovered = nativeVal != null ? nativeVal : legacyVal
      if (recovered == null) {
        hydratedCats.add(key)
        writeHydratedIosCategories(ls, hydratedCats)
        continue
      }

      // F06: When migrating a legacy key, write AND verify read-back of canonical Preferences BEFORE local/cleanup.
      if (fromLegacy) {
        const nativeVerified = await verifiedPrefSet(prefs, key, recovered)
        if (!nativeVerified) {
          failedKeys.push(key)
          continue
        }
      }

      // F05: Write AND verify read-back of localStorage before marking category complete or cleaning legacy.
      let localVerified = false
      try {
        ls.setItem(key, recovered)
        localVerified = ls.getItem(key) === recovered
      } catch {
        localVerified = false
      }
      if (!localVerified) {
        failedKeys.push(key)
        continue
      }

      if (legacyKey && legacyVal != null) {
        try {
          await prefs.remove?.({ key: legacyKey })
        } catch {}
        migratedLegacy = true
      }

      restoredKeys.push(key)
      hydratedCats.add(key)
      writeHydratedIosCategories(ls, hydratedCats)
      continue
    }

    // Subcase 2B: Present locally before hydration completed (e.g., theme-only or pre-sentinel upgrade).
    // Never overwrite local data and never delete other categories from Preferences!
    const existingBackup = nativeVal != null ? nativeVal : legacyVal
    if (existingBackup != null && existingBackup !== localVal && !IOS_UI_SETTING_KEYS.has(key)) {
      // Preserve last good native backup separately before ever modifying canonical Preferences.
      const snapKey = IOS_RECOVERY_SNAPSHOT_PREFIX + key
      const snapOk = await verifiedPrefSet(prefs, snapKey, existingBackup)
      if (!snapOk) {
        failedKeys.push(key)
        continue
      }
      preservedBackups.push(key)
    }

    if (legacyKey && legacyVal != null) {
      if (nativeVal == null) {
        const canonOk = await verifiedPrefSet(prefs, key, localVal)
        if (!canonOk) {
          failedKeys.push(key)
          continue
        }
      }
      try {
        await prefs.remove?.({ key: legacyKey })
      } catch {}
      migratedLegacy = true
    }

    hydratedCats.add(key)
    writeHydratedIosCategories(ls, hydratedCats)
  }

  let completed = failedKeys.length === 0
  if (completed) {
    try {
      ls.setItem(IOS_HYDRATED_SENTINEL, '1')
      if (ls.getItem(IOS_HYDRATED_SENTINEL) !== '1') completed = false
    } catch {
      completed = false
    }
  }

  return {
    restored: restoredKeys.length > 0,
    completed,
    restoredKeys,
    failedKeys,
    migratedLegacy,
    preservedBackups,
  }
}

// --- iOS Filesystem mirror for IndexedDB offline booking attachments (Directory.Data, NEVER Preferences) ---
function safeDocId(id) {
  return String(id || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 64) || 'doc'
}

function bytesToBase64(bytes) {
  let bin = ''
  const chunk = 0x8000
  for (let i = 0; i < bytes.length; i += chunk) {
    bin += String.fromCharCode(...bytes.subarray(i, i + chunk))
  }
  return btoa(bin)
}

function base64ToBytes(b64) {
  const bin = atob(String(b64 || ''))
  const out = new Uint8Array(bin.length)
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i)
  return out
}

export async function mirrorIosTripDoc(id, bytesOrBlob, name, mime, win = globalThis.window) {
  if (!isNativeIos(globalThis.document, win)) return false
  const fs = capPlugins(win)?.Filesystem
  if (!fs?.writeFile) return false
  try {
    const sid = safeDocId(id)
    const bytes = bytesOrBlob instanceof Uint8Array
      ? bytesOrBlob
      : new Uint8Array(await (bytesOrBlob instanceof Blob ? bytesOrBlob.arrayBuffer() : new Blob([bytesOrBlob]).arrayBuffer()))
    const b64 = bytesToBase64(bytes)
    const finalPath = `${IOS_DOCS_DIR}/${sid}.bin`
    const tmpPath = `${IOS_DOCS_DIR}/${sid}.bin.tmp.${Date.now().toString(36)}`
    const metaPath = `${IOS_DOCS_DIR}/${sid}.meta.json`
    const directory = 'DATA'
    try {
      await fs.writeFile({ path: tmpPath, data: b64, directory, recursive: true })
      if (typeof fs.rename === 'function') {
        await fs.rename({ from: tmpPath, to: finalPath, directory, toDirectory: directory })
      } else {
        await fs.writeFile({ path: finalPath, data: b64, directory, recursive: true })
        await fs.deleteFile?.({ path: tmpPath, directory })?.catch?.(() => {})
      }
      const meta = JSON.stringify({ id: String(id), name: name || 'document', mime: mime || 'application/octet-stream', size: bytes.length, savedAt: Date.now() })
      await fs.writeFile({ path: metaPath, data: meta, directory, encoding: 'utf8', recursive: true })
      return true
    } catch {
      await fs.deleteFile?.({ path: tmpPath, directory })?.catch?.(() => {})
      return false
    }
  } catch {
    return false
  }
}

export async function restoreIosTripDoc(id, win = globalThis.window) {
  if (!isNativeIos(globalThis.document, win)) return null
  const fs = capPlugins(win)?.Filesystem
  if (!fs?.readFile) return null
  try {
    const sid = safeDocId(id)
    const directory = 'DATA'
    const metaRes = await fs.readFile({ path: `${IOS_DOCS_DIR}/${sid}.meta.json`, directory, encoding: 'utf8' })
    const meta = JSON.parse(String(metaRes?.data || '{}'))
    const binRes = await fs.readFile({ path: `${IOS_DOCS_DIR}/${sid}.bin`, directory })
    if (!binRes?.data) return null
    const bytes = base64ToBytes(binRes.data)
    const mime = meta.mime || 'application/octet-stream'
    return {
      id: String(id),
      blob: new Blob([bytes], { type: mime }),
      name: meta.name || 'document',
      mime,
      savedAt: Number(meta.savedAt) || Date.now(),
    }
  } catch {
    return null
  }
}

export async function deleteIosTripDoc(id, win = globalThis.window) {
  if (!isNativeIos(globalThis.document, win)) return false
  const fs = capPlugins(win)?.Filesystem
  if (!fs?.deleteFile) return false
  const sid = safeDocId(id)
  const directory = 'DATA'
  try { await fs.deleteFile({ path: `${IOS_DOCS_DIR}/${sid}.bin`, directory }) } catch {}
  try { await fs.deleteFile({ path: `${IOS_DOCS_DIR}/${sid}.meta.json`, directory }) } catch {}
  return true
}

/**
 * Cross-platform file export & offline PDF viewer helper.
 * On native iOS WKWebView (where <a download> and window.open(blob:) fail),
 * writes to Capacitor Filesystem Directory.Cache and opens the native iOS Share / QuickLook sheet.
 */
export async function downloadOrShareFile(data, filename, mime = 'application/octet-stream', win = globalThis.window, doc = globalThis.document) {
  const safeName = String(filename || 'skyobs-file').replace(/[^a-zA-Z0-9._-]/g, '_').slice(0, 80) || 'skyobs-file'
  const blob = data instanceof Blob
    ? data
    : new Blob([data instanceof Uint8Array || data instanceof ArrayBuffer ? data : String(data ?? '')], { type: mime })
  if (isNativeIos(doc, win)) {
    const fs = capPlugins(win)?.Filesystem
    const share = capPlugins(win)?.Share
    if (fs?.writeFile && fs?.getUri && share?.share) {
      try {
        const bytes = data instanceof Uint8Array ? data : new Uint8Array(await blob.arrayBuffer())
        const path = `skyobs-export/${safeName}`
        await fs.writeFile({ path, data: bytesToBase64(bytes), directory: 'CACHE', recursive: true })
        const uriRes = await fs.getUri({ path, directory: 'CACHE' })
        if (uriRes?.uri) {
          await share.share({ title: safeName, url: uriRes.uri })
          return true
        }
      } catch {}
    }
  }
  if (typeof URL?.createObjectURL === 'function' && doc?.createElement) {
    const url = URL.createObjectURL(blob)
    const link = doc.createElement('a')
    link.href = url
    link.download = safeName
    doc.body?.append?.(link)
    link.click()
    link.remove?.()
    setTimeout(() => { try { URL.revokeObjectURL(url) } catch {} }, 30000)
    return true
  }
  return false
}

const TAB_LEADER_KEY = 'skyobs.tabLeader.v1'
const TAB_SLOTS_KEY = 'skyobs.tabPollSlots.v1'

/**
 * Cross-tab Web background polling coordinator (B-07).
 * - Deduplicates identical flight+provider status and ADS-B polls across open tabs.
 * - Elects a leader with automatic lease failover on tab close or crash.
 * - Shares updates via BroadcastChannel with localStorage + storage-event fallback (iOS Safari / Telegram WebView).
 */
export function createTabPollCoordinator({
  channelName = 'skyobs-tab-sync-v1',
  storage = globalThis.localStorage,
  lockManager = globalThis.navigator?.locks,
  BroadcastChannelCtor = globalThis.BroadcastChannel,
  win = globalThis.window,
  tabId = `tab_${Math.random().toString(36).slice(2, 10)}_${Date.now().toString(36)}`,
  nowFn = Date.now,
  leaseTtlMs = 25000,
  onSync = null,
} = {}) {
  let closed = false
  let channel = null
  const inMemorySlots = new Map()

  const withLock = (name, fn) => {
    if (lockManager && typeof lockManager.request === 'function') {
      try {
        return lockManager.request(name, () => fn())
      } catch {}
    }
    return Promise.resolve().then(fn)
  }

  const readJson = key => {
    try {
      const raw = storage?.getItem?.(key)
      return raw ? JSON.parse(raw) : null
    } catch {
      return null
    }
  }
  const writeJson = (key, val) => {
    try {
      storage?.setItem?.(key, JSON.stringify(val))
      return true
    } catch {
      return false
    }
  }

  const readLeader = () => {
    const obj = readJson(TAB_LEADER_KEY)
    return obj && typeof obj.tabId === 'string' && Number.isFinite(obj.expiresAt) ? obj : null
  }

  const claimLeadership = (now = nowFn()) => {
    if (closed) return false
    const cur = readLeader()
    if (!cur || cur.tabId === tabId || cur.expiresAt <= now) {
      const next = { tabId, expiresAt: now + leaseTtlMs }
      writeJson(TAB_LEADER_KEY, next)
      const verify = readLeader()
      return !verify || verify.tabId === tabId
    }
    return false
  }

  const isLeader = (now = nowFn()) => {
    if (closed) return false
    const cur = readLeader()
    if (!cur || cur.expiresAt <= now) return claimLeadership(now)
    if (cur.tabId === tabId) {
      writeJson(TAB_LEADER_KEY, { tabId, expiresAt: now + leaseTtlMs })
      return true
    }
    return false
  }

  const tryAcquirePollSlot = (scopeKey, cooldownMs = 30000, now = nowFn()) => {
    if (closed || !scopeKey) return Promise.resolve(false)
    const minWait = Math.max(1000, Number(cooldownMs) || 30000)
    return withLock(`skyobs-slot:${scopeKey}`, () => {
      if (closed) return false
      const slots = readJson(TAB_SLOTS_KEY)
      const map = slots && typeof slots === 'object' && !Array.isArray(slots) ? { ...slots } : {}
      // Prune stale slot records older than 1 hour
      for (const [k, rec] of Object.entries(map)) {
        if (!rec || !Number.isFinite(rec.at) || now - rec.at > 3600000) delete map[k]
      }
      const prev = map[scopeKey] || inMemorySlots.get(scopeKey)
      if (prev && Number.isFinite(prev.at) && now >= prev.at && now - prev.at < minWait) {
        return false
      }
      const entry = { tabId, at: now }
      map[scopeKey] = entry
      inMemorySlots.set(scopeKey, entry)
      writeJson(TAB_SLOTS_KEY, map)
      return true
    })
  }

  const broadcastSync = (kind = 'flights', extra = {}) => {
    if (closed) return
    const msg = { tabId, kind, at: nowFn(), ...extra }
    try { channel?.postMessage?.(msg) } catch {}
  }

  const handleExternal = msg => {
    if (closed || !msg || msg.tabId === tabId) return
    if (typeof onSync === 'function') {
      try { onSync(msg) } catch {}
    }
  }

  if (typeof BroadcastChannelCtor === 'function') {
    try {
      channel = new BroadcastChannelCtor(channelName)
      channel.onmessage = ev => handleExternal(ev?.data)
    } catch {
      channel = null
    }
  }

  const onStorage = ev => {
    if (closed || !ev) return
    if (ev.key === STORAGE_KEYS.FLIGHTS) {
      handleExternal({ tabId: 'storage', kind: 'flights', at: nowFn() })
    }
  }
  if (win && typeof win.addEventListener === 'function') {
    try { win.addEventListener('storage', onStorage) } catch {}
  }

  const release = () => {
    if (closed) return
    closed = true
    try {
      const cur = readLeader()
      if (cur?.tabId === tabId) storage?.removeItem?.(TAB_LEADER_KEY)
    } catch {}
    try { channel?.postMessage?.({ tabId, kind: 'leader-released', at: nowFn() }) } catch {}
    try { channel?.close?.() } catch {}
    if (win && typeof win.removeEventListener === 'function') {
      try { win.removeEventListener('storage', onStorage) } catch {}
    }
  }

  return {
    tabId,
    claimLeadership,
    isLeader,
    tryAcquirePollSlot,
    broadcastSync,
    release,
  }
}
