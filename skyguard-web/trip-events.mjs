// Local multimodal trip events (Hotels, Trains, Buses, Transfers, Car Rental, Activity, Insurance)
// + Zero-cloud local parser for HTML/EML booking confirmation emails (schema.org JSON-LD + heuristics) and PDFs
// + Local IndexedDB offline attachment storage (skyobs_trip_docs_v1) + safe sandboxed offline viewer.
// 100% wire-compatible with Android TripEvents.kt and .skyobs-wallet backups.

import { getWebLang, tr, uiFormat, calendarDate, intlLocale } from './i18n.mjs'
import {
  STORAGE_KEYS,
  isNativeIos,
  writeLocalItem,
  storageErrorMessage,
  mirrorIosTripDoc,
  restoreIosTripDoc,
  deleteIosTripDoc,
  downloadOrShareFile,
} from './storage-io.mjs'
import { readStored, canSafelyOverwriteStored } from './model.mjs'

export const TRIP_EVENTS_STORAGE_KEY = STORAGE_KEYS.TRIP_EVENTS
const TRIP_DOCS_DB = 'skyobs_trip_docs_v1'
const TRIP_DOCS_STORE = 'docs'
const MAX_DOC_BYTES = 12 * 1024 * 1024

export const TRIP_EVENT_KINDS = [
  ['hotel', '🏨', () => tr('Отель', 'Hotel')],
  ['train', '🚄', () => tr('Поезд', 'Train')],
  ['bus', '🚌', () => tr('Автобус', 'Bus')],
  ['transfer', '🚐', () => tr('Трансфер', 'Transfer')],
  ['car', '🚗', () => tr('Аренда авто', 'Car rental')],
  ['activity', '🎫', () => tr('Активность', 'Activity')],
  ['insurance', '🛡️', () => tr('Страховка', 'Insurance')],
]

export const TRIP_BOOKING_STATUSES = [
  ['confirmed', () => tr('Подтверждено', 'Confirmed')],
  ['pay_later', () => tr('Оплата на месте', 'Pay at property')],
  ['paid', () => tr('Оплачено', 'Paid')],
  ['cancelled', () => tr('Отменено', 'Cancelled')],
  ['refunded', () => tr('Возврат', 'Refunded')],
]

export function tripBookingStatusMeta(status) {
  const s = String(status || 'confirmed').trim().toLowerCase()
  const hit = TRIP_BOOKING_STATUSES.find(([id]) => id === s) || TRIP_BOOKING_STATUSES[0]
  return { id: hit[0], label: hit[1](), inactive: hit[0] === 'cancelled' || hit[0] === 'refunded' }
}

export function isInactiveTripEvent(ev) {
  return tripBookingStatusMeta(ev?.bookingStatus).inactive
}

export function sanitizeTripCardLabel(raw) {
  const trimmed = String(raw || '').trim()
  if (!trimmed) return null
  // Count all Unicode decimal digits (ASCII + fullwidth + astral decimal blocks) BEFORE truncating.
  const digits = (trimmed.match(/\p{Nd}/gu) || []).length
  if (digits >= 8) return null
  const clean = Array.from(trimmed).slice(0, 24).join('').trim()
  return clean || null
}

export function sanitizeTripExternalUrl(raw) {
  const clean = String(raw || '').trim().slice(0, 500)
  if (!clean || /[\u0000-\u0020\s]/.test(clean)) return null
  try {
    const u = new URL(clean)
    if (u.protocol !== 'https:' || u.username || u.password || !u.hostname || !u.hostname.includes('.')) return null
    return u.href
  } catch {
    return null
  }
}

export function parseShareFraction(raw) {
  const s = String(raw || '').trim().replace(',', '.')
  if (!s) return null
  const slash = /^(\d+(?:\.\d+)?)\s*\/\s*(\d+(?:\.\d+)?)$/.exec(s)
  if (slash) {
    const num = Number(slash[1]), den = Number(slash[2])
    if (!(den > 0)) return null
    const v = num / den
    return v >= 0.01 && v <= 1 ? v : null
  }
  const pct = Number(s.replace(/%$/, '').trim())
  if (!Number.isFinite(pct)) return null
  const v = s.endsWith('%') || pct > 1 ? pct / 100 : pct
  return v >= 0.01 && v <= 1 ? v : null
}

export function localTodayIso(now = new Date()) {
  const d = now instanceof Date ? now : new Date(now)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function round2(v) {
  return Math.floor(v * 100 + 0.5 + 1e-9) / 100
}

function isoDayToMs(iso) {
  const s = String(iso || '')
  if (!/^\d{4}-\d{2}-\d{2}$/.test(s)) return null
  const ms = Date.parse(s + 'T00:00:00Z')
  if (!Number.isFinite(ms)) return null
  return new Date(ms).toISOString().slice(0, 10) === s ? ms : null
}

/**
 * Parse canonical `freeCancelUntil` value (either date-only `YYYY-MM-DD`, local wall
 * datetime `YYYY-MM-DD[T ]HH:MM(:SS)?`, or ISO datetime with explicit `Z` / `±HH:MM` offset).
 * Returns `{ kind, dateIso, timeHm, hasOffset, deadlineMs, reminderAt }` or `null` if invalid.
 */
export function parseTripCancelDeadline(raw) {
  const s = String(raw || '').trim()
  if (!s) return null
  const m = /^(\d{4}-\d{2}-\d{2})(?:[T\s](\d{2}):(\d{2})(?::(\d{2}))?(?:\.\d+)?(Z|[+-]\d{2}:?\d{2})?)?$/.exec(s)
  if (!m) return null
  const dateIso = m[1]
  if (isoDayToMs(dateIso) == null) return null
  const [y, mo, d] = dateIso.split('-').map(Number)
  if (m[2] == null) {
    // Date-only deadline: remind at 09:00 local time on the day BEFORE the deadline date.
    const reminderAt = new Date(y, mo - 1, d - 1, 9, 0, 0, 0).getTime()
    const deadlineMs = new Date(y, mo - 1, d, 9, 0, 0, 0).getTime()
    if (!Number.isFinite(reminderAt) || !Number.isFinite(deadlineMs)) return null
    return { kind: 'date', dateIso, timeHm: null, hasOffset: false, deadlineMs, reminderAt }
  }
  const hh = Number(m[2]), mm = Number(m[3]), ss = Number(m[4] || 0)
  if (hh > 23 || mm > 59 || ss > 59) return null
  const timeHm = `${String(hh).padStart(2, '0')}:${String(mm).padStart(2, '0')}`
  const offset = m[5] || ''
  if (offset) {
    if (offset !== 'Z') {
      const om = /^([+-])(\d{2}):?(\d{2})$/.exec(offset)
      if (!om || Number(om[2]) > 23 || Number(om[3]) > 59) return null
    }
    const normOffset = offset === 'Z' ? 'Z' : (offset.includes(':') ? offset : `${offset.slice(0, 3)}:${offset.slice(3)}`)
    const deadlineMs = Date.parse(`${dateIso}T${timeHm}:${String(ss).padStart(2, '0')}${normOffset}`)
    if (!Number.isFinite(deadlineMs)) return null
    return { kind: 'datetime', dateIso, timeHm, hasOffset: true, deadlineMs, reminderAt: deadlineMs - 86400000 }
  }
  const deadlineMs = new Date(y, mo - 1, d, hh, mm, ss, 0).getTime()
  if (!Number.isFinite(deadlineMs)) return null
  return { kind: 'datetime', dateIso, timeHm, hasOffset: false, deadlineMs, reminderAt: deadlineMs - 86400000 }
}

export function formatTripCancelDeadline(raw, lang = getWebLang()) {
  const parsed = parseTripCancelDeadline(raw)
  if (!parsed) return calendarDate(String(raw || '').slice(0, 10), lang)
  const dayText = calendarDate(parsed.dateIso, lang)
  if (parsed.kind === 'date') return dayText
  if (parsed.hasOffset) {
    const dt = new Date(parsed.deadlineMs)
    const fmt = new Intl.DateTimeFormat(intlLocale(lang), { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
    return fmt.format(dt)
  }
  return `${dayText} ${parsed.timeHm}`
}

export function validateTripEventDates({ startDate, endDate, freeCancelUntil } = {}, lang = getWebLang()) {
  const s = String(startDate || '').trim()
  const e = String(endDate || '').trim()
  const c = String(freeCancelUntil || '').trim()
  const sMs = isoDayToMs(s)
  const startError = sMs == null ? tr('Укажите существующую дату (ГГГГ-ММ-ДД).', 'Enter a valid date (YYYY-MM-DD).', lang) : null
  let endError = null
  if (e) {
    const eMs = isoDayToMs(e)
    if (eMs == null) {
      endError = tr('Укажите существующую дату (ГГГГ-ММ-ДД).', 'Enter a valid date (YYYY-MM-DD).', lang)
    } else if (sMs != null && eMs < sMs) {
      endError = tr('Дата выезда не может быть раньше даты заезда.', 'Check-out date cannot be earlier than check-in.', lang)
    }
  }
  let cancelError = null
  if (c && !parseTripCancelDeadline(c)) {
    cancelError = tr('Укажите корректную дату отмены (ГГГГ-ММ-ДД).', 'Enter a valid cancellation deadline (YYYY-MM-DD).', lang)
  }
  return { ok: !startError && !endError && !cancelError, startError, endError, cancelError }
}

export function sanitizeTripEvent(ev) {
  if (!ev || typeof ev !== 'object') return null
  const title = String(ev.title || '').trim().slice(0, 120)
  const startDate = String(ev.startDate || '').trim().slice(0, 10)
  const startMs = isoDayToMs(startDate)
  if (!title || startMs == null) return null
  const endRaw = String(ev.endDate || '').trim().slice(0, 10)
  const endMs = endRaw ? isoDayToMs(endRaw) : null
  const endDate = endMs != null && endMs >= startMs ? endRaw : null
  const cancelRaw = String(ev.freeCancelUntil || '').trim().slice(0, 32)
  const freeCancelUntil = cancelRaw && parseTripCancelDeadline(cancelRaw) ? cancelRaw : null
  const ccyRaw = String(ev.currency || '').trim().toUpperCase()
  const currency = /^[A-Z]{3}$/.test(ccyRaw) ? ccyRaw : null
  const numPos = v => (Number.isFinite(Number(v)) && Number(v) > 0 ? Number(v) : null)
  const shareVal = Number(ev.personalShare)
  const personalShare = Number.isFinite(shareVal) && shareVal >= 0.01 && shareVal <= 1 ? shareVal : null
  const statusNorm = ev.bookingStatus != null && String(ev.bookingStatus).trim()
    ? tripBookingStatusMeta(String(ev.bookingStatus).trim()).id
    : null
  return {
    ...ev,
    title,
    startDate,
    endDate,
    currency,
    priceAmount: numPos(ev.priceAmount),
    mandatoryFee: numPos(ev.mandatoryFee),
    depositHold: numPos(ev.depositHold),
    personalShare,
    bookingStatus: statusNorm,
    freeCancelUntil,
    cardLabel: sanitizeTripCardLabel(ev.cardLabel),
    externalUrl: sanitizeTripExternalUrl(ev.externalUrl),
  }
}

export function tripEventEffectiveCost(ev) {
  if (!ev) return 0
  const base = Number(ev.priceAmount) > 0 ? Number(ev.priceAmount) : 0
  const fee = Number(ev.mandatoryFee) > 0 ? Number(ev.mandatoryFee) : 0
  const share = Number(ev.personalShare) >= 0.01 && Number(ev.personalShare) <= 1 ? Number(ev.personalShare) : 1
  return (base + fee) * share
}

export function summarizeTripLedger(events, todayIso = localTodayIso(), fxBufferPct = 3) {
  const list = Array.isArray(events) ? events : []
  const active = list.filter(ev => !isInactiveTripEvent(ev))
  const inactiveCount = list.length - active.length
  const paidByCurrency = {}
  const dueByCurrency = {}
  const depositSumByCurrency = {}
  const depIntervals = {}
  const deadlines = []
  const todayMs = isoDayToMs(String(todayIso || '').slice(0, 10)) ?? isoDayToMs(localTodayIso())

  for (const ev of active) {
    const ccy = /^[A-Z]{3}$/.test(String(ev.currency || '').trim().toUpperCase()) ? String(ev.currency).trim().toUpperCase() : null
    const cost = tripEventEffectiveCost(ev)
    if (ccy && cost > 0) {
      if (String(ev.bookingStatus || '').trim().toLowerCase() === 'paid') {
        paidByCurrency[ccy] = (paidByCurrency[ccy] || 0) + cost
      } else {
        dueByCurrency[ccy] = (dueByCurrency[ccy] || 0) + cost
      }
    }
    const hold = Number(ev.depositHold) > 0 ? Number(ev.depositHold) : 0
    if (ccy && hold > 0) {
      depositSumByCurrency[ccy] = (depositSumByCurrency[ccy] || 0) + hold
      const sMs = isoDayToMs(String(ev.startDate || '').slice(0, 10))
      const eMs = isoDayToMs(String(ev.endDate || '').slice(0, 10)) ?? sMs
      if (sMs != null && eMs != null) {
        if (!depIntervals[ccy]) depIntervals[ccy] = []
        depIntervals[ccy].push([sMs, eMs < sMs ? sMs : eMs, hold])
      }
    }
    const until = String(ev.freeCancelUntil || '').trim()
    const untilMs = isoDayToMs(until.slice(0, 10))
    if (untilMs != null) {
      const daysLeft = Math.round((untilMs - todayMs) / 86400000)
      if (daysLeft >= 0) {
        deadlines.push({ eventId: ev.id, title: ev.title, untilDate: until, daysLeft, urgent: daysLeft <= 7 })
      }
    }
  }

  const depositPeakByCurrency = {}
  for (const [ccy, spans] of Object.entries(depIntervals)) {
    const pts = []
    for (const [sMs, eMs, amt] of spans) {
      pts.push([sMs, amt])
      pts.push([eMs + 86400000, -amt])
    }
    pts.sort((a, b) => a[0] - b[0] || a[1] - b[1])
    let cur = 0, peak = 0
    for (const [, delta] of pts) {
      cur += delta
      if (cur > peak) peak = cur
    }
    if (peak > 0) depositPeakByCurrency[ccy] = round2(peak)
  }

  const mult = 1 + Math.max(0, Math.min(25, Number(fxBufferPct) || 0)) / 100
  const dueWithBufferByCurrency = {}
  for (const k of Object.keys(paidByCurrency)) paidByCurrency[k] = round2(paidByCurrency[k])
  for (const k of Object.keys(dueByCurrency)) {
    const rawDue = dueByCurrency[k]
    dueWithBufferByCurrency[k] = round2(rawDue * mult)
    dueByCurrency[k] = round2(rawDue)
  }
  for (const k of Object.keys(depositSumByCurrency)) depositSumByCurrency[k] = round2(depositSumByCurrency[k])
  deadlines.sort((a, b) => a.daysLeft - b.daysLeft)

  const hasFinancials = Object.keys(paidByCurrency).length > 0 ||
    Object.keys(dueByCurrency).length > 0 ||
    Object.keys(depositSumByCurrency).length > 0 ||
    deadlines.length > 0 ||
    inactiveCount > 0

  return {
    activeCount: active.length,
    inactiveCount,
    paidByCurrency,
    dueByCurrency,
    dueWithBufferByCurrency,
    depositSumByCurrency,
    depositPeakByCurrency,
    deadlines,
    hasFinancials,
  }
}

export function tripEventKindMeta(kind) {
  const k = String(kind || 'hotel').trim().toLowerCase()
  const hit = TRIP_EVENT_KINDS.find(([id]) => id === k) || TRIP_EVENT_KINDS[0]
  return { id: hit[0], glyph: hit[1], label: hit[2]() }
}

export function tripEventNights(ev) {
  if (!ev || String(ev.kind || '').toLowerCase() !== 'hotel') return null
  if (!ev.startDate || !ev.endDate) return null
  const a = Date.parse(String(ev.startDate).slice(0, 10) + 'T00:00:00Z')
  const b = Date.parse(String(ev.endDate).slice(0, 10) + 'T00:00:00Z')
  if (!Number.isFinite(a) || !Number.isFinite(b)) return null
  const diff = Math.round((b - a) / 86400000)
  return diff > 0 ? diff : null
}

function makeId() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  return 'te_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 9)
}

export function loadTripEvents(storage = globalThis.localStorage) {
  return readStored(TRIP_EVENTS_STORAGE_KEY, sanitizeTripEvent, storage).rows
    .sort((a, b) => sortKey(a).localeCompare(sortKey(b)))
}

export function saveTripEventsResult(items, storage = globalThis.localStorage, win = globalThis.window) {
  const guard = canSafelyOverwriteStored(TRIP_EVENTS_STORAGE_KEY, sanitizeTripEvent, storage)
  if (!guard.ok) {
    return { ok: false, items: loadTripEvents(storage), reason: guard.reason, error: Error(guard.reason) }
  }
  const clean = (Array.isArray(items) ? items : [])
    .map(sanitizeTripEvent)
    .filter(Boolean)
    .sort((a, b) => sortKey(a).localeCompare(sortKey(b)))
  const res = writeLocalItem(TRIP_EVENTS_STORAGE_KEY, JSON.stringify(clean), storage, win)
  if (!res.ok) {
    return { ok: false, items: loadTripEvents(storage), reason: res.reason, error: res.error }
  }
  try { win?.dispatchEvent?.(new CustomEvent('skyobs-trip-events-changed', { detail: { count: clean.length } })) } catch {}
  return { ok: true, items: clean, reason: null, error: null }
}

export function saveTripEvents(items) {
  return saveTripEventsResult(items).items
}

export function upsertTripEventResult(ev) {
  const clean = sanitizeTripEvent({ id: ev.id || makeId(), addedAt: ev.addedAt || Date.now(), ...ev })
  if (!clean) return { ok: false, items: loadTripEvents(), reason: 'invalid', error: Error('invalid') }
  const next = loadTripEvents().filter(x => x.id !== clean.id)
  next.push(clean)
  return saveTripEventsResult(next)
}

export function upsertTripEvent(ev) {
  return upsertTripEventResult(ev).items
}

export function removeTripEventResult(id) {
  const next = loadTripEvents().filter(x => x.id !== id)
  const res = saveTripEventsResult(next)
  if (!res.ok) return res
  // Only delete linked offline attachment AFTER persisted booking list removal succeeds.
  deleteTripDoc(id).catch(() => {})
  return res
}

export function removeTripEvent(id) {
  return removeTripEventResult(id).items
}

export function mergeTripEventsFromBackupResult(incoming) {
  if (!Array.isArray(incoming) || !incoming.length) return { ok: true, added: 0, reason: null, error: null }
  const existing = loadTripEvents()
  const keys = new Set(existing.map(x => `${x.kind}|${x.startDate}|${String(x.title).toLowerCase()}|${x.confirmationCode || ''}`))
  let added = 0
  const next = [...existing]
  for (const rawEv of incoming) {
    const ev = sanitizeTripEvent(rawEv)
    if (!ev) continue
    const k = `${ev.kind || 'hotel'}|${ev.startDate}|${String(ev.title).toLowerCase()}|${ev.confirmationCode || ''}`
    if (!existing.some(x => x.id === ev.id) && !keys.has(k)) {
      keys.add(k)
      next.push({ id: ev.id || makeId(), addedAt: ev.addedAt || Date.now(), ...ev })
      added++
    }
  }
  if (!added) return { ok: true, added: 0, reason: null, error: null }
  const res = saveTripEventsResult(next)
  return res.ok
    ? { ok: true, added, reason: null, error: null }
    : { ok: false, added: 0, reason: res.reason, error: res.error }
}

export function mergeTripEventsFromBackup(incoming) {
  return mergeTripEventsFromBackupResult(incoming).added
}

function sortKey(ev) {
  return String(ev.startDate || '').slice(0, 10) + 'T' + String(ev.startTime || '00:00').slice(0, 5)
}

// --- Offline IndexedDB document storage (PDF / HTML / EML attachments) ---
function openDocsDb() {
  if (typeof indexedDB === 'undefined') return Promise.resolve(null)
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(TRIP_DOCS_DB, 1)
    req.onupgradeneeded = () => {
      const db = req.result
      if (!db.objectStoreNames.contains(TRIP_DOCS_STORE)) db.createObjectStore(TRIP_DOCS_STORE, { keyPath: 'id' })
    }
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => reject(req.error)
  })
}

export function hasValidTripDocSignature(bytes, name, mime) {
  if (!(bytes instanceof Uint8Array) || !bytes.length) return false
  const lowName = String(name || '').toLowerCase()
  const lowMime = String(mime || '').toLowerCase()
  const isPng = lowName.endsWith('.png') || lowMime === 'image/png'
  const isJpg = lowName.endsWith('.jpg') || lowName.endsWith('.jpeg') || lowMime === 'image/jpeg'
  const isWebp = lowName.endsWith('.webp') || lowMime === 'image/webp'
  const isPdf = lowName.endsWith('.pdf') || lowMime.includes('pdf')
  if (isPng) {
    const fullSig = bytes.length >= 8 &&
      bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 &&
      bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a
    if (!fullSig) return false
    if (bytes.length >= 24) {
      const isIhdr = bytes[12] === 0x49 && bytes[13] === 0x48 && bytes[14] === 0x44 && bytes[15] === 0x52
      if (!isIhdr) return false
      const w = ((bytes[16] << 24) | (bytes[17] << 16) | (bytes[18] << 8) | bytes[19]) >>> 0
      const h = ((bytes[20] << 24) | (bytes[21] << 16) | (bytes[22] << 8) | bytes[23]) >>> 0
      if (w < 1 || w > 16384 || h < 1 || h > 16384) return false
    }
    return true
  }
  if (isJpg) return bytes.length >= 4 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff && bytes[3] >= 0xc0 && bytes[3] <= 0xfe
  if (isWebp) return bytes.length >= 16 && bytes[0] === 0x52 && bytes[1] === 0x49 && bytes[2] === 0x46 && bytes[3] === 0x46 && bytes[8] === 0x57 && bytes[9] === 0x45 && bytes[10] === 0x42 && bytes[11] === 0x50
  if (isPdf) return bytes.length >= 5 && bytes[0] === 0x25 && bytes[1] === 0x50 && bytes[2] === 0x44 && bytes[3] === 0x46 && bytes[4] === 0x2d
  return true
}

export async function saveTripDoc(id, blobOrBytes, name, mime) {
  const blob = blobOrBytes instanceof Blob ? blobOrBytes : new Blob([blobOrBytes], { type: mime || 'application/octet-stream' })
  if (!blob.size || blob.size > MAX_DOC_BYTES) return false
  const head = new Uint8Array(await blob.slice(0, 32).arrayBuffer())
  if (!hasValidTripDocSignature(head, name, mime || blob.type)) return false
  const db = await openDocsDb().catch(() => null)
  let idbOk = false
  if (db) {
    idbOk = await new Promise(resolve => {
      try {
        const tx = db.transaction(TRIP_DOCS_STORE, 'readwrite')
        tx.objectStore(TRIP_DOCS_STORE).put({ id, blob, name: name || 'document', mime: mime || blob.type || 'application/octet-stream', savedAt: Date.now() })
        tx.oncomplete = () => resolve(true)
        tx.onerror = () => resolve(false)
        tx.onabort = () => resolve(false)
      } catch {
        resolve(false)
      }
    })
  }
  const iosOk = await mirrorIosTripDoc(id, blob, name, mime || blob.type).catch(() => false)
  return idbOk || iosOk
}

export async function getTripDoc(id) {
  const db = await openDocsDb().catch(() => null)
  if (db) {
    const hit = await new Promise(resolve => {
      try {
        const tx = db.transaction(TRIP_DOCS_STORE, 'readonly')
        const req = tx.objectStore(TRIP_DOCS_STORE).get(id)
        req.onsuccess = () => resolve(req.result || null)
        req.onerror = () => resolve(null)
      } catch {
        resolve(null)
      }
    })
    if (hit) return hit
  }
  // Fallback for iOS when WebKit cleared IndexedDB but Filesystem Directory.Data still has the attachment.
  const restored = await restoreIosTripDoc(id).catch(() => null)
  if (restored && db) {
    try {
      const tx = db.transaction(TRIP_DOCS_STORE, 'readwrite')
      tx.objectStore(TRIP_DOCS_STORE).put(restored)
    } catch {}
  }
  return restored
}

export async function deleteTripDoc(id) {
  const db = await openDocsDb().catch(() => null)
  if (db) {
    await new Promise(resolve => {
      try {
        const tx = db.transaction(TRIP_DOCS_STORE, 'readwrite')
        tx.objectStore(TRIP_DOCS_STORE).delete(id)
        tx.oncomplete = () => resolve()
        tx.onerror = () => resolve()
        tx.onabort = () => resolve()
      } catch {
        resolve()
      }
    })
  }
  await deleteIosTripDoc(id).catch(() => {})
}

// --- Zero-cloud local EML / HTML / PDF parser (matches Android TripDocumentParser.kt) ---
export function decodeQuotedPrintable(input) {
  const unwrapped = String(input || '').replace(/=\r?\n/g, '')
  const bytes = []
  for (let i = 0; i < unwrapped.length; i++) {
    if (unwrapped[i] === '=' && i + 2 < unwrapped.length && /^[0-9A-Fa-f]{2}$/.test(unwrapped.slice(i + 1, i + 3))) {
      bytes.push(parseInt(unwrapped.slice(i + 1, i + 3), 16))
      i += 2
    } else {
      bytes.push(unwrapped.charCodeAt(i) & 0xff)
    }
  }
  return new TextDecoder('utf-8', { fatal: false }).decode(new Uint8Array(bytes))
}

function decodeBase64Utf8(b64) {
  try {
    const clean = String(b64 || '').replace(/\s+/g, '')
    if (typeof Buffer !== 'undefined') return Buffer.from(clean, 'base64').toString('utf8')
    const bin = atob(clean)
    const arr = new Uint8Array(bin.length)
    for (let i = 0; i < bin.length; i++) arr[i] = bin.charCodeAt(i)
    return new TextDecoder('utf-8', { fatal: false }).decode(arr)
  } catch {
    return b64
  }
}

function decodeMimeBody(headers, body) {
  if (/quoted-printable/i.test(headers)) return decodeQuotedPrintable(body)
  if (/base64/i.test(headers)) return decodeBase64Utf8(body)
  return body
}

export function decodeEmlToHtmlOrText(raw) {
  const norm = String(raw || '').replace(/\r\n/g, '\n')
  const split = norm.indexOf('\n\n')
  if (split < 0) return norm
  const head = norm.slice(0, split)
  const body = norm.slice(split + 2)
  const bm = /boundary\s*=\s*"?([^";\s]+)"?/i.exec(head)
  if (bm) {
    const parts = body.split('--' + bm[1]).slice(1).filter(p => !p.startsWith('--'))
    let htmlCandidate = null, textCandidate = null
    for (const part of parts) {
      const trimmed = part.replace(/^\n+/, '')
      const ps = trimmed.indexOf('\n\n')
      if (ps < 0) continue
      const ph = trimmed.slice(0, ps), pb = trimmed.slice(ps + 2).trim()
      if (/multipart\//i.test(ph)) {
        const nested = decodeEmlToHtmlOrText(trimmed)
        if (/<script|<html/i.test(nested)) htmlCandidate = nested
        else if (!textCandidate) textCandidate = nested
      } else if (/text\/html/i.test(ph)) {
        htmlCandidate = decodeMimeBody(ph, pb)
      } else if (/text\/plain/i.test(ph) && !textCandidate) {
        textCandidate = decodeMimeBody(ph, pb)
      }
    }
    return htmlCandidate || textCandidate || norm
  }
  return decodeMimeBody(head, body)
}

function extractDateAndTime(raw) {
  if (!raw) return [null, null]
  const s = String(raw).trim()
  const iso = /\b(20\d{2}-\d{2}-\d{2})(?:[T\s](\d{2}:\d{2}))?/.exec(s)
  if (iso) return [iso[1], iso[2] || null]
  const dmy = /\b(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b/.exec(s)
  if (dmy) return [`${dmy[3]}-${dmy[2].padStart(2, '0')}-${dmy[1].padStart(2, '0')}`, null]
  return [null, null]
}

function formatPostalAddress(addr) {
  if (!addr) return [null, null]
  if (typeof addr === 'string') return [addr.trim() || null, null]
  if (typeof addr !== 'object') return [null, null]
  const city = typeof addr.addressLocality === 'string' ? addr.addressLocality.trim() : null
  const full = [...new Set([addr.streetAddress, city, addr.addressRegion, addr.postalCode, addr.addressCountry]
    .filter(x => typeof x === 'string' && x.trim()).map(x => x.trim()))].join(', ') || null
  return [full, city]
}

function collectJsonLdObjects(node, out = []) {
  if (!node) return out
  if (Array.isArray(node)) { node.forEach(x => collectJsonLdObjects(x, out)); return out }
  if (typeof node === 'object') {
    out.push(node)
    if (node['@graph']) collectJsonLdObjects(node['@graph'], out)
  }
  return out
}

function parseReservationObject(o) {
  const rawT = Array.isArray(o['@type']) ? o['@type'][0] : o['@type']
  const type = String(rawT || '').split('/').pop().toLowerCase()
  const rf = o.reservationFor && typeof o.reservationFor === 'object' ? o.reservationFor : null
  const confirmation = o.reservationNumber || o.reservationId || null
  const provider = o.provider?.name || o.broker?.name || rf?.provider?.name || null
  const rawPrice = o.totalPrice != null ? Number(String(o.totalPrice).replace(',', '.')) : NaN
  const priceAmount = Number.isFinite(rawPrice) && rawPrice > 0 ? rawPrice : null
  const currency = /^[A-Z]{3}$/.test(String(o.priceCurrency || '').trim().toUpperCase()) ? String(o.priceCurrency).trim().toUpperCase() : null
  const rawStatus = String(o.reservationStatus || '').split('/').pop().toLowerCase()
  const bookingStatus = rawStatus.includes('cancel') ? 'cancelled' : null
  if (type === 'lodgingreservation') {
    const [inDate, inTime] = extractDateAndTime(o.checkinTime || o.checkinDate)
    const [outDate, outTime] = extractDateAndTime(o.checkoutTime || o.checkoutDate)
    const title = rf?.name?.trim()
    if (!title || !inDate) return null
    const [address, city] = formatPostalAddress(rf?.address)
    const lat = rf?.geo?.latitude != null ? Number(rf.geo.latitude) : null
    const lon = rf?.geo?.longitude != null ? Number(rf.geo.longitude) : null
    const room = o.lodgingUnitDescription || o.lodgingUnitType?.name || null
    return {
      id: makeId(), kind: 'hotel', title, startDate: inDate, startTime: inTime,
      endDate: outDate, endTime: outTime, city, address,
      lat: Number.isFinite(lat) ? lat : null, lon: Number.isFinite(lon) ? lon : null,
      confirmationCode: confirmation ? String(confirmation) : null,
      provider: provider ? String(provider) : null,
      roomOrDetails: room ? String(room) : null,
      bookingStatus, priceAmount, currency,
      addedAt: Date.now(),
    }
  }
  if (type === 'trainreservation' || type === 'busreservation') {
    const isTrain = type === 'trainreservation'
    const [depDate, depTime] = extractDateAndTime(rf?.departureTime || o.departureTime)
    const [arrDate, arrTime] = extractDateAndTime(rf?.arrivalTime || o.arrivalTime)
    const from = isTrain ? (rf?.departureStation?.name || rf?.departureStation || null) : (rf?.departureBusStop?.name || rf?.departureBusStop || null)
    const to = isTrain ? (rf?.arrivalStation?.name || rf?.arrivalStation || null) : (rf?.arrivalBusStop?.name || rf?.arrivalBusStop || null)
    const num = isTrain ? (rf?.trainNumber || rf?.trainName || null) : (rf?.busNumber || rf?.busName || null)
    const seatObj = o.reservedTicket?.ticketedSeat || null
    const title = [num, from && to ? `${from} → ${to}` : null].filter(Boolean).join(' · ') || from || to
    if (!title || !depDate) return null
    return {
      id: makeId(), kind: isTrain ? 'train' : 'bus', title,
      startDate: depDate, startTime: depTime, endDate: arrDate, endTime: arrTime,
      fromStation: from ? String(from) : null, toStation: to ? String(to) : null,
      trainNumber: num ? String(num) : null,
      coach: seatObj?.seatSection ? String(seatObj.seatSection) : null,
      seat: seatObj?.seatNumber ? String(seatObj.seatNumber) : null,
      confirmationCode: confirmation ? String(confirmation) : null,
      provider: provider ? String(provider) : null,
      addedAt: Date.now(),
    }
  }
  if (type === 'rentalcarreservation' || type === 'taxireservation') {
    const [pDate, pTime] = extractDateAndTime(o.pickupTime)
    const [dDate, dTime] = extractDateAndTime(o.dropoffTime)
    if (!pDate) return null
    const [address, city] = formatPostalAddress(o.pickupLocation?.address)
    return {
      id: makeId(), kind: type === 'rentalcarreservation' ? 'car' : 'transfer',
      title: rf?.name || rf?.model || (type === 'rentalcarreservation' ? tr('Аренда авто', 'Car rental') : tr('Трансфер', 'Transfer')),
      startDate: pDate, startTime: pTime, endDate: dDate, endTime: dTime,
      city, address: address || o.pickupLocation?.name || null,
      confirmationCode: confirmation ? String(confirmation) : null,
      provider: provider ? String(provider) : null,
      addedAt: Date.now(),
    }
  }
  if (type === 'eventreservation' || type === 'foodestablishmentreservation') {
    const [sDate, sTime] = extractDateAndTime(rf?.startDate || o.startTime)
    const title = rf?.name?.trim()
    if (!title || !sDate) return null
    const [address, city] = formatPostalAddress((rf?.location || rf)?.address)
    return {
      id: makeId(), kind: 'activity', title, startDate: sDate, startTime: sTime,
      city, address: address || rf?.location?.name || null,
      confirmationCode: confirmation ? String(confirmation) : null,
      provider: provider ? String(provider) : null,
      addedAt: Date.now(),
    }
  }
  return null
}

export function parseJsonLdReservations(html) {
  const out = []
  const re = /<script\b[^>]*type\s*=\s*["']application\/ld\+json["'][^>]*>([\s\S]*?)<\/script>/gi
  let m
  while ((m = re.exec(String(html || '')))) {
    const raw = m[1].trim()
    if (!raw) continue
    try {
      const parsed = JSON.parse(raw)
      for (const obj of collectJsonLdObjects(parsed)) {
        const ev = parseReservationObject(obj)
        if (ev) out.push(ev)
      }
    } catch {}
  }
  const seen = new Set()
  return out.filter(ev => {
    const k = `${ev.kind}|${ev.startDate}|${ev.title}|${ev.confirmationCode || ''}`
    if (seen.has(k)) return false
    seen.add(k); return true
  })
}

export function parseHeuristicText(rawInput, fileName = null) {
  const cleaned = String(rawInput || '')
    .replace(/<(?:script|style)\b[^>]*>[\s\S]*?<\/(?:script|style)>/gi, ' ')
    .replace(/<[^>]+>/g, ' ')
    .replace(/&nbsp;/g, ' ').replace(/&amp;/g, '&')
    .replace(/[ \t]+/g, ' ').replace(/\n{2,}/g, '\n').trim()
  if (cleaned.length < 12) return []
  const lower = cleaned.toLowerCase()
  const isTrain = /\b(train|eurostar|frecciarossa|italo|tgv|ice\s+\d|поезд|вагон|ржд|sapsan|сапсан|rail|trainline)\b/.test(lower)
  const isBus = /\b(flixbus|autobus|bus ticket|автобус|coach station)\b/.test(lower)
  const isTransfer = /\b(transfer|трансфер|shuttle|аэроэкспресс|aeroexpress|taxi)\b/.test(lower)
  const isHotel = /\b(check-?in|check-?out|hotel|resort|hostel|apartment|заезд|выезд|отель|гостиница|booking\.com|agoda|airbnb|trip\.com)\b/.test(lower)
  const kind = isHotel && !isTrain ? 'hotel' : isTrain ? 'train' : isBus ? 'bus' : isTransfer ? 'transfer' : null
  if (!kind) return []
  const isoDates = [...new Set([...cleaned.matchAll(/\b(20\d{2}-\d{2}-\d{2})\b/g)].map(x => x[1]))]
  const dmyDates = isoDates.length ? isoDates : [...new Set([...cleaned.matchAll(/\b(\d{1,2})[./-](\d{1,2})[./-](20\d{2})\b/g)].map(x => `${x[3]}-${x[2].padStart(2, '0')}-${x[1].padStart(2, '0')}`))]
  const startDate = dmyDates[0]
  if (!startDate) return []
  const endDate = dmyDates[1] && dmyDates[1] !== startDate ? dmyDates[1] : null
  const conf = /(?:confirmation|booking\s*(?:no|number|id|#)|pin|pnr|номер\s*брони|код\s*брони)[:\s#]*([A-Z0-9-]{4,18})/i.exec(cleaned)?.[1] || null
  const coach = /(?:coach|car|вагон)[:\s#]*([A-Z0-9]{1,4})/i.exec(cleaned)?.[1] || null
  const seat = /(?:seat|место)[:\s#]*([0-9]{1,3}[A-Z]?)/i.exec(cleaned)?.[1] || null
  const title = /(?:hotel|property|отель|гостиница)[:\s]+([^\n]{3,70})/i.exec(cleaned)?.[1]?.trim()
    || (fileName ? fileName.replace(/\.[^.]+$/, '').replace(/_/g, ' ').trim() : '')
    || tripEventKindMeta(kind).label
  const address = /(?:address|адрес)[:\s]+([^\n]{5,110})/i.exec(cleaned)?.[1]?.trim() || null
  const pm = /(?:total|price|amount|итого|сумма|стоимость)[:\s]*([0-9]+(?:[.,][0-9]{1,2})?)\s*(USD|EUR|GBP|CNY|AUD|FJD|RUB)\b/i.exec(cleaned)
  const priceAmount = pm ? Number(pm[1].replace(',', '.')) || null : null
  const currency = pm ? pm[2].toUpperCase() : null
  const freeCancelUntil = /(?:free\s+cancellation\s+(?:until|before)|бесплатная\s+отмена\s+до)[:\s]*(\d{4}-\d{2}-\d{2})/i.exec(cleaned)?.[1] || null
  return [{
    id: makeId(), kind, title, startDate, endDate, address, coach, seat,
    confirmationCode: conf, priceAmount, currency, freeCancelUntil, addedAt: Date.now(),
  }]
}

function extractPrintablePdfStrings(bytes) {
  let s = ''
  for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i])
  const out = []
  const re = /\(([^()\\]{2,120})\)/g
  let m
  while ((m = re.exec(s))) {
    const chunk = m[1]
    if (/^[\x20-\x7e\xa0-\xff]+$/.test(chunk)) out.push(chunk)
  }
  return out.join(' ')
}

export function parseTripDocument(input, fileName = null, mime = null) {
  const lowerName = String(fileName || '').toLowerCase()
  const lowerMime = String(mime || '').toLowerCase()
  const bytes = input instanceof Uint8Array ? input : new TextEncoder().encode(String(input || ''))
  if (!bytes.length) return []
  if (lowerMime.startsWith('image/') || /\.(?:png|jpe?g|webp)$/i.test(lowerName)) return []
  const isPdf = lowerName.endsWith('.pdf') || lowerMime.includes('pdf') ||
    (bytes.length >= 4 && bytes[0] === 0x25 && bytes[1] === 0x50 && bytes[2] === 0x44 && bytes[3] === 0x46)
  if (isPdf) {
    return parseHeuristicText(extractPrintablePdfStrings(bytes), fileName)
      .map(ev => ({ ...ev, docFileName: fileName, docMime: 'application/pdf' }))
  }
  const rawStr = typeof input === 'string' ? input : new TextDecoder('utf-8', { fatal: false }).decode(bytes)
  const isEml = lowerName.endsWith('.eml') || lowerMime.includes('rfc822') ||
    (/MIME-Version:/i.test(rawStr) && /Content-Type:/i.test(rawStr))
  const htmlOrText = isEml ? decodeEmlToHtmlOrText(rawStr) : rawStr
  const jsonLd = parseJsonLdReservations(htmlOrText)
  const found = jsonLd.length ? jsonLd : parseHeuristicText(htmlOrText, fileName)
  const storedMime = isEml ? 'message/rfc822' : (lowerName.endsWith('.html') || lowerName.endsWith('.htm') || lowerMime.includes('html') || /<html/i.test(htmlOrText) ? 'text/html' : (mime || 'text/plain'))
  return found.map(ev => ({ ...ev, docFileName: fileName, docMime: storedMime }))
}

// --- UI helpers (Chronological Multimodal Card, Taxi Mode, Safe Offline Document Viewer, Add/Import Dialog) ---
function el(parent, tag, text = '', cls = '') {
  const n = document.createElement(tag)
  if (text) n.textContent = text
  if (cls) n.className = cls
  if (parent) parent.append(n)
  return n
}

export function openTaxiDialog(ev) {
  const dlg = document.createElement('dialog')
  dlg.className = 'inlinePromptDlg taxiDlg'
  el(dlg, 'small', tr('Покажите этот экран водителю', 'Show this screen to the driver'), 'muted')
  el(dlg, 'h2', ev.localTitle || ev.title, 'taxiHeadline')
  if (ev.localTitle && ev.localTitle !== ev.title) el(dlg, 'div', ev.title, 'muted')
  const addr = ev.localAddress || ev.address
  if (addr) el(dlg, 'p', addr, 'taxiAddress')
  if (ev.localAddress && ev.address && ev.localAddress !== ev.address) el(dlg, 'small', ev.address, 'muted')
  const acts = el(dlg, 'div', '', 'actions')
  if (addr) {
    const cp = el(acts, 'button', tr('Скопировать адрес', 'Copy address'), 'quiet')
    cp.type = 'button'
    cp.onclick = () => navigator.clipboard?.writeText?.([ev.localTitle || ev.title, addr].filter(Boolean).join(', ')).catch(() => {})
  }
  const close = el(acts, 'button', tr('Закрыть', 'Close'))
  close.type = 'button'
  close.onclick = () => dlg.close()
  dlg.addEventListener('close', () => dlg.remove())
  document.body.append(dlg)
  dlg.showModal()
}

export async function openOfflineTripDoc(ev) {
  const doc = await getTripDoc(ev.id)
  if (!doc?.blob) return false
  const isImg = /^image\//i.test(doc.mime || '') || /\.(?:png|jpe?g|webp)$/i.test(doc.name || '')
  if (isImg) {
    const url = URL.createObjectURL(doc.blob)
    const dlg = document.createElement('dialog')
    dlg.className = 'inlinePromptDlg offlineDocDlg'
    const bar = el(dlg, 'div', '', 'bar')
    el(bar, 'h3', doc.name || tr('Скриншот', 'Screenshot'))
    const close = el(bar, 'button', tr('Закрыть', 'Close'), 'quiet miniBtn')
    close.type = 'button'; close.onclick = () => dlg.close()
    const box = el(dlg, 'div', '', 'offlineImgBox')
    const img = document.createElement('img')
    img.src = url; img.alt = doc.name || tr('Скриншот', 'Screenshot')
    box.append(img)
    dlg.addEventListener('close', () => { URL.revokeObjectURL(url); dlg.remove() })
    document.body.append(dlg)
    dlg.showModal()
    return true
  }
  const isPdf = /pdf/i.test(doc.mime || '') || /\.pdf$/i.test(doc.name || '')
  if (isPdf) {
    if (isNativeIos()) {
      return downloadOrShareFile(doc.blob, doc.name || 'document.pdf', 'application/pdf')
    }
    const url = URL.createObjectURL(doc.blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    setTimeout(() => URL.revokeObjectURL(url), 60000)
    return true
  }
  const text = await doc.blob.text()
  const html = /rfc822/i.test(doc.mime || '') || /\.eml$/i.test(doc.name || '') ? decodeEmlToHtmlOrText(text) : text
  const dlg = document.createElement('dialog')
  dlg.className = 'inlinePromptDlg offlineDocDlg'
  const bar = el(dlg, 'div', '', 'bar')
  el(bar, 'h3', doc.name || tr('Офлайн-документ', 'Offline document'))
  const close = el(bar, 'button', tr('Закрыть', 'Close'), 'quiet miniBtn')
  close.type = 'button'; close.onclick = () => dlg.close()
  // Strict zero-script sandbox for untrusted booking confirmation HTML
  const frame = document.createElement('iframe')
  frame.setAttribute('sandbox', '')
  frame.className = 'offlineDocFrame'
  frame.srcdoc = /<html|<body|<div|<table/i.test(html) ? html : `<pre style="white-space:pre-wrap;font-family:system-ui,sans-serif;padding:12px">${html.replace(/[<>&]/g, c => ({ '<': '&lt;', '>': '&gt;', '&': '&amp;' }[c]))}</pre>`
  dlg.append(frame)
  dlg.addEventListener('close', () => dlg.remove())
  document.body.append(dlg)
  dlg.showModal()
  return true
}

function formatMoney(amount, ccy) {
  const nf = new Intl.NumberFormat(intlLocale(), { maximumFractionDigits: amount % 1 === 0 ? 0 : 2, minimumFractionDigits: 0 })
  return `${nf.format(amount)} ${ccy}`
}

function formatCurrencyMap(map) {
  return Object.entries(map || {}).map(([ccy, val]) => formatMoney(val, ccy)).join(' · ')
}

export function renderTripLedgerSummary(events, { showInactive = false, onToggleShowInactive } = {}) {
  const summary = summarizeTripLedger(events)
  if (!summary.hasFinancials) return null
  let useFxBuffer = true
  const fold = document.createElement('details')
  fold.className = 'tripLedgerCard'
  const sum = el(fold, 'summary', '', 'tripLedgerSummary')
  const titleWrap = el(sum, 'div')
  el(titleWrap, 'strong', tr('Бюджет, депозиты и отмены', 'Budget, deposits & cancellations'))
  const previewEl = el(titleWrap, 'small', '', 'muted')
  const body = el(fold, 'div', '', 'tripLedgerBody')

  const paint = () => {
    const dueMap = useFxBuffer ? summary.dueWithBufferByCurrency : summary.dueByCurrency
    const dueLine = formatCurrencyMap(dueMap)
    const paidLine = formatCurrencyMap(summary.paidByCurrency)
    const depPeakLine = formatCurrencyMap(summary.depositPeakByCurrency)
    const depSumLine = formatCurrencyMap(summary.depositSumByCurrency)
    const nextDl = summary.deadlines[0]
    previewEl.textContent = [
      dueLine ? tr('К оплате: ', 'Due: ') + dueLine : '',
      depPeakLine ? tr('Депозит (пик): ', 'Deposit peak: ') + depPeakLine : '',
      nextDl ? tr('Отмена до ', 'Cancel by ') + calendarDate(nextDl.untilDate.slice(0, 10)) : '',
    ].filter(Boolean).join(' · ')

    body.replaceChildren()
    if (paidLine) el(body, 'div', tr('Оплачено: ', 'Paid: ') + paidLine, 'tripLedgerLine ok')
    if (dueLine) {
      const row = el(body, 'div', '', 'tripLedgerRow')
      el(row, 'span', (useFxBuffer ? tr('К оплате (+3% FX): ', 'Due (+3% FX): ') : tr('К оплате на месте: ', 'Due at property: ')) + dueLine, 'tripLedgerLine')
      const fxBtn = el(row, 'button', '+3% FX', 'quiet miniBtn' + (useFxBuffer ? ' activeChip' : ''))
      fxBtn.type = 'button'
      fxBtn.setAttribute('aria-pressed', String(useFxBuffer))
      fxBtn.onclick = () => { useFxBuffer = !useFxBuffer; paint() }
    }
    if (depSumLine) {
      el(body, 'div', tr('Депозиты (холд): пик ', 'Deposit holds: peak ') + depPeakLine +
        (depSumLine !== depPeakLine ? tr(' · всего ', ' · total ') + depSumLine : ''), 'tripLedgerLine warn')
    }
    for (const dl of summary.deadlines.slice(0, 3)) {
      el(body, 'div', `⏳ ${dl.title} · ${tr('бесплатная отмена до ', 'free cancel until ')}${calendarDate(dl.untilDate.slice(0, 10))}`, 'tripLedgerLine' + (dl.urgent ? ' warn' : ' muted'))
    }
    if (summary.inactiveCount > 0 && onToggleShowInactive) {
      const fRow = el(body, 'div', '', 'actions')
      const bAct = el(fRow, 'button', `${tr('Активные', 'Active')} (${summary.activeCount})`, 'quiet miniBtn' + (!showInactive ? ' activeChip' : ''))
      bAct.type = 'button'; bAct.onclick = () => onToggleShowInactive(false)
      const bAll = el(fRow, 'button', `${tr('С отменёнными', 'With cancelled')} (${summary.activeCount + summary.inactiveCount})`, 'quiet miniBtn' + (showInactive ? ' activeChip' : ''))
      bAll.type = 'button'; bAll.onclick = () => onToggleShowInactive(true)
    }
  }
  paint()
  return fold
}

export function renderTripEventCard(ev, { onChanged, onNotice, onEdit } = {}) {
  const meta = tripEventKindMeta(ev.kind)
  const st = tripBookingStatusMeta(ev.bookingStatus)
  const card = document.createElement('article')
  card.className = 'tripEventCard' + (st.inactive ? ' tripEvInactive' : '')
  card.dataset.kind = meta.id

  const head = el(card, 'div', '', 'tripEvHead')
  el(head, 'span', `${meta.glyph} ${meta.label}`, 'tripEvKind')
  if (ev.bookingStatus) {
    el(head, 'span', st.label, 'tripEvStatus ' + st.id)
  }
  if (ev.confirmationCode) {
    const pnr = el(head, 'button', `PNR · ${ev.confirmationCode}`, 'tripEvPnr')
    pnr.type = 'button'
    pnr.onclick = () => {
      navigator.clipboard?.writeText?.(ev.confirmationCode).catch(() => {})
      onNotice?.(tr('Код скопирован', 'Code copied'))
    }
  }
  if (onEdit) {
    const ed = el(head, 'button', '✎', 'quiet miniBtn tripEvDel')
    ed.type = 'button'; ed.title = tr('Изменить бронь', 'Edit booking')
    ed.setAttribute('aria-label', tr('Изменить бронь', 'Edit booking'))
    ed.onclick = () => onEdit(ev)
  }
  const del = el(head, 'button', '×', 'quiet miniBtn tripEvDel')
  del.type = 'button'; del.title = tr('Удалить бронь', 'Delete booking')
  del.setAttribute('aria-label', tr('Удалить бронь', 'Delete booking'))
  del.onclick = () => {
    const res = removeTripEventResult(ev.id)
    if (!res.ok) {
      onNotice?.(storageErrorMessage(res.reason))
      return
    }
    onChanged?.()
  }

  el(card, 'h3', ev.title, 'tripEvTitle')

  const dateLine = []
  const d1 = calendarDate(ev.startDate)
  const d2 = ev.endDate ? calendarDate(ev.endDate) : ''
  dateLine.push([d1, ev.startTime].filter(Boolean).join(' '))
  if (d2 || ev.endTime) dateLine.push('→ ' + [d2 && d2 !== d1 ? d2 : '', ev.endTime].filter(Boolean).join(' '))
  const nights = tripEventNights(ev)
  if (nights) dateLine.push('· ' + uiFormat(tr('Ночей: %1$d', 'Nights: %1$d'), nights))
  el(card, 'div', dateLine.join(' '), 'tripEvDates')

  if (ev.fromStation && ev.toStation) {
    el(card, 'div', `${ev.fromStation} → ${ev.toStation}`, 'tripEvRoute')
  }
  const ccy = /^[A-Z]{3}$/.test(String(ev.currency || '').trim().toUpperCase()) ? String(ev.currency).trim().toUpperCase() : null
  const cost = tripEventEffectiveCost(ev)
  const chips = []
  if (ev.trainNumber) chips.push(ev.trainNumber)
  if (ev.coach) chips.push(`${tr('Вагон', 'Coach')} ${ev.coach}`)
  if (ev.seat) chips.push(`${tr('Место', 'Seat')} ${ev.seat}`)
  if (ev.direct) chips.push(tr('Прямой', 'Direct'))
  if (ccy && cost > 0) chips.push(formatMoney(cost, ccy) + (ev.shareLabel ? ` (${ev.shareLabel})` : ''))
  if (ccy && Number(ev.mandatoryFee) > 0) chips.push(tr('Сбор ', 'Fee ') + formatMoney(Number(ev.mandatoryFee), ccy))
  if (ccy && Number(ev.depositHold) > 0) chips.push(tr('Депозит ', 'Deposit ') + formatMoney(Number(ev.depositHold), ccy))
  if (ev.cardLabel) chips.push(tr('Карта: ', 'Card: ') + ev.cardLabel)
  if (ev.roomOrDetails) chips.push(ev.roomOrDetails)
  if (ev.provider) chips.push(ev.provider)
  if (chips.length) {
    const row = el(card, 'div', '', 'tripEvChips')
    chips.forEach(c => el(row, 'span', c, 'tripEvChip'))
  }
  if (ev.freeCancelUntil && !st.inactive) {
    const ms = isoDayToMs(String(ev.freeCancelUntil).slice(0, 10))
    const todayMs = isoDayToMs(localTodayIso())
    const daysLeft = ms != null && todayMs != null ? Math.round((ms - todayMs) / 86400000) : null
    const urgent = daysLeft != null && daysLeft >= 0 && daysLeft <= 7
    el(card, 'small', '⏳ ' + tr('Бесплатная отмена до ', 'Free cancellation until ') + calendarDate(String(ev.freeCancelUntil).slice(0, 10)), 'tripEvCancel' + (urgent ? ' urgent' : ' muted'))
  }
  if (ev.address) el(card, 'small', ev.address, 'muted tripEvAddr')
  if (ev.notes) el(card, 'p', ev.notes, 'tripEvNotes')

  const acts = el(card, 'div', '', 'tripEvActions')
  if (meta.id === 'hotel' && (ev.address || ev.localAddress || ev.localTitle)) {
    const taxi = el(acts, 'button', `🚕 ${tr('Таксисту', 'Show to taxi')}`, 'quiet miniBtn')
    taxi.type = 'button'; taxi.onclick = () => openTaxiDialog(ev)
  }
  if ((ev.lat != null && ev.lon != null) || ev.address) {
    const map = el(acts, 'a', `📍 ${tr('Карта', 'Map')}`, 'quiet miniBtn tripMapLink')
    map.target = '_blank'; map.rel = 'noreferrer'
    map.href = (ev.lat != null && ev.lon != null)
      ? `https://www.openstreetmap.org/?mlat=${encodeURIComponent(ev.lat)}&mlon=${encodeURIComponent(ev.lon)}#map=16/${ev.lat}/${ev.lon}`
      : `https://www.openstreetmap.org/search?query=${encodeURIComponent([ev.title, ev.address].filter(Boolean).join(', '))}`
  }
  const safeUrl = sanitizeTripExternalUrl(ev.externalUrl)
  if (safeUrl) {
    const ext = el(acts, 'a', `🔗 ${tr('Ссылка', 'Link')}`, 'quiet miniBtn tripMapLink')
    ext.target = '_blank'; ext.rel = 'noreferrer'; ext.href = safeUrl
  }
  if (ev.docFileName) {
    const isImg = /^image\//i.test(ev.docMime || '') || /\.(?:png|jpe?g|webp)$/i.test(ev.docFileName)
    const docLabel = isImg ? tr('Скриншот', 'Screenshot') : meta.id === 'hotel' ? tr('Ваучер', 'Voucher') : tr('Билет', 'Ticket')
    const docBtn = el(acts, 'button', `📄 ${docLabel}`, 'quiet miniBtn')
    docBtn.type = 'button'
    docBtn.onclick = async () => {
      const ok = await openOfflineTripDoc(ev)
      if (!ok) onNotice?.(tr('Файл вложения отсутствует на устройстве', 'Attachment not on this device'))
    }
    getTripDoc(ev.id).then(found => {
      if (!found && docBtn.isConnected) {
        docBtn.textContent = `⚠ ${tr('Файл вложения отсутствует на устройстве', 'Attachment not on this device')}`
        docBtn.title = ev.docFileName
      }
    }).catch(() => {})
  }
  if (!acts.children.length) acts.remove()
  return card
}

export function openTripEventDialog({ initial = null, onSaved, onNotice } = {}) {
  const dlg = document.createElement('dialog')
  dlg.className = 'inlinePromptDlg tripAddDlg'
  const form = document.createElement('form')
  form.method = 'dialog'
  el(form, 'h3', initial ? tr('Изменить бронь', 'Edit booking') : tr('Отель / Поезд / Бронь', 'Hotel / Train / Booking'))
  el(form, 'small', tr('Разбирается локально на устройстве · никуда не отправляется', 'Parsed locally on device · never uploaded'), 'muted')

  let pendingFile = null
  const importBar = el(form, 'div', '', 'actions')
  const fileBtn = el(importBar, 'button', `📥 ${tr('Импорт HTML / EML / PDF / Фото', 'Import HTML / EML / PDF / Photo')}`, 'fileBtn')
  fileBtn.type = 'button'
  const fileIn = document.createElement('input')
  fileIn.type = 'file'; fileIn.accept = '.html,.htm,.eml,.pdf,.png,.jpg,.jpeg,.webp,text/html,message/rfc822,application/pdf,image/png,image/jpeg,image/webp'; fileIn.hidden = true; fileIn.tabIndex = -1; fileIn.setAttribute('aria-hidden', 'true')
  fileBtn.onclick = () => {
    fileIn.addEventListener('cancel', () => { if (fileBtn.isConnected) fileBtn.focus() }, { once: true })
    fileIn.click()
  }
  importBar.append(fileIn)
  const importStatus = el(form, 'small', '', 'muted')

  const kindLbl = el(form, 'label', tr('Тип', 'Type'))
  const kindSel = document.createElement('select')
  for (const [id, glyph, lbl] of TRIP_EVENT_KINDS) {
    const opt = document.createElement('option'); opt.value = id; opt.textContent = `${glyph} ${lbl()}`; kindSel.append(opt)
  }
  if (initial?.kind) kindSel.value = initial.kind
  kindLbl.append(kindSel)

  const titleLbl = el(form, 'label', tr('Название или отель', 'Title or hotel name'))
  const titleIn = document.createElement('input'); titleIn.required = true; titleIn.maxLength = 120; titleIn.value = initial?.title || ''
  titleLbl.append(titleIn)

  const datesRow = el(form, 'div', '', 'tripDlgRow')
  const sLbl = el(datesRow, 'label', tr('Дата заезда', 'Check-in date'))
  const sDateIn = document.createElement('input'); sDateIn.type = 'date'; sDateIn.required = true; sDateIn.value = initial?.startDate?.slice(0, 10) || localTodayIso()
  const sErrEl = el(sLbl, 'small', '', 'fieldErr'); sErrEl.hidden = true
  sLbl.append(sDateIn, sErrEl)
  const eLbl = el(datesRow, 'label', tr('Дата выезда', 'Check-out date'))
  const eDateIn = document.createElement('input'); eDateIn.type = 'date'; eDateIn.value = initial?.endDate?.slice(0, 10) || ''
  const eErrEl = el(eLbl, 'small', '', 'fieldErr'); eErrEl.hidden = true
  eLbl.append(eDateIn, eErrEl)

  const pnrLbl = el(form, 'label', tr('Код брони / PIN', 'Confirmation / PIN'))
  const pnrIn = document.createElement('input'); pnrIn.maxLength = 40; pnrIn.value = initial?.confirmationCode || ''
  pnrLbl.append(pnrIn)

  const addrLbl = el(form, 'label', tr('Адрес', 'Address'))
  const addrIn = document.createElement('input'); addrIn.maxLength = 180; addrIn.value = initial?.address || ''
  addrLbl.append(addrIn)

  const localLbl = el(form, 'label', tr('Название или адрес на местном языке (для такси)', 'Local name or address (for taxi)'))
  const localIn = document.createElement('input'); localIn.maxLength = 180; localIn.value = initial?.localAddress || ''
  localLbl.append(localIn)

  const roomLbl = el(form, 'label', tr('Номер / детали', 'Room / details'))
  const roomIn = document.createElement('input'); roomIn.maxLength = 140; roomIn.value = initial?.roomOrDetails || ''
  roomLbl.append(roomIn)

  const urlLbl = el(form, 'label', tr('Ссылка на бронь или карту (https://…)', 'Booking or map link (https://…)'))
  const urlIn = document.createElement('input'); urlIn.type = 'url'; urlIn.maxLength = 500; urlIn.value = initial?.externalUrl || ''
  urlLbl.append(urlIn)

  const notesLbl = el(form, 'label', tr('Заметки', 'Notes'))
  const notesIn = document.createElement('textarea'); notesIn.rows = 2; notesIn.maxLength = 600; notesIn.value = initial?.notes || ''
  notesLbl.append(notesIn)

  const finFold = el(form, 'details', '', 'agentFold')
  finFold.open = Boolean(initial?.priceAmount || initial?.depositHold || initial?.freeCancelUntil || initial?.bookingStatus)
  el(finFold, 'summary', tr('Оплата, депозит и отмена', 'Payment, deposit & cancellation'))

  const stLbl = el(finFold, 'label', tr('Статус', 'Status'))
  const stSel = document.createElement('select')
  for (const [id, lbl] of TRIP_BOOKING_STATUSES) {
    const opt = document.createElement('option'); opt.value = id; opt.textContent = lbl(); stSel.append(opt)
  }
  stSel.value = initial?.bookingStatus || 'confirmed'
  stLbl.append(stSel)

  const priceRow = el(finFold, 'div', '', 'tripDlgRow')
  const prLbl = el(priceRow, 'label', tr('Сумма', 'Price'))
  const prIn = document.createElement('input'); prIn.type = 'number'; prIn.step = '0.01'; prIn.min = '0'; prIn.value = initial?.priceAmount ?? ''
  prLbl.append(prIn)
  const ccyLbl = el(priceRow, 'label', tr('Валюта', 'Currency'))
  const ccyIn = document.createElement('input'); ccyIn.maxLength = 3; ccyIn.placeholder = 'USD'; ccyIn.value = initial?.currency || 'USD'
  ccyLbl.append(ccyIn)

  const feeRow = el(finFold, 'div', '', 'tripDlgRow')
  const feeLbl = el(feeRow, 'label', tr('Обязат. сбор', 'Mandatory fee'))
  const feeIn = document.createElement('input'); feeIn.type = 'number'; feeIn.step = '0.01'; feeIn.min = '0'; feeIn.value = initial?.mandatoryFee ?? ''
  feeLbl.append(feeIn)
  const depLbl = el(feeRow, 'label', tr('Депозит (холд)', 'Deposit hold'))
  const depIn = document.createElement('input'); depIn.type = 'number'; depIn.step = '0.01'; depIn.min = '0'; depIn.value = initial?.depositHold ?? ''
  depLbl.append(depIn)

  const shareRow = el(finFold, 'div', '', 'tripDlgRow')
  const shLbl = el(shareRow, 'label', tr('Доля (напр. 1/4)', 'Share (e.g. 1/4)'))
  const shIn = document.createElement('input'); shIn.maxLength = 24; shIn.value = initial?.shareLabel || (initial?.personalShare && initial.personalShare < 0.999 ? String(initial.personalShare) : '')
  shLbl.append(shIn)
  const cardLbl = el(shareRow, 'label', tr('Ярлык карты', 'Card label'))
  const cardIn = document.createElement('input'); cardIn.maxLength = 24; cardIn.value = initial?.cardLabel || ''
  cardLbl.append(cardIn)

  const cancelLbl = el(finFold, 'label', tr('Бесплатная отмена до', 'Free cancellation until'))
  const cancelIn = document.createElement('input'); cancelIn.type = 'date'; cancelIn.value = initial?.freeCancelUntil?.slice(0, 10) || ''
  const cErrEl = el(cancelLbl, 'small', '', 'fieldErr'); cErrEl.hidden = true
  cancelLbl.append(cancelIn, cErrEl)

  fileIn.onchange = async () => {
    const file = fileIn.files?.[0]
    if (!file) return
    if (!file.size || file.size > MAX_DOC_BYTES) {
      pendingFile = null
      importStatus.textContent = tr('Файл слишком большой (макс. 12 МБ).', 'File is too large (max 12 MB).')
      return
    }
    const head = new Uint8Array(await file.slice(0, 32).arrayBuffer())
    if (!hasValidTripDocSignature(head, file.name, file.type)) {
      pendingFile = null
      importStatus.textContent = tr('Файл не распознан или повреждён.', 'File is invalid or unsupported.')
      return
    }
    pendingFile = file
    const buf = new Uint8Array(await file.arrayBuffer())
    const found = parseTripDocument(buf, file.name, file.type)
    const isImg = /^image\//i.test(file.type || '') || /\.(?:png|jpe?g|webp)$/i.test(file.name)
    if (found.length > 1 && !initial) {
      let savedCount = 0
      let lastErrReason = null
      for (const ev of found) {
        const res = upsertTripEventResult({ ...ev, docFileName: file.name, docMime: file.type })
        if (!res.ok) {
          lastErrReason = res.reason
          break
        }
        savedCount++
        const docOk = await saveTripDoc(ev.id, file, file.name, file.type)
        if (!docOk) {
          upsertTripEventResult({ ...ev, docFileName: null, docMime: null })
        }
      }
      if (savedCount === 0) {
        showSaveError(lastErrReason || 'write', () => fileIn.onchange?.())
        return
      }
      if (lastErrReason) {
        onNotice?.(storageErrorMessage(lastErrReason))
      } else {
        onNotice?.(uiFormat(tr('Добавлено броней: %1$d', 'Imported bookings: %1$d'), savedCount))
      }
      onSaved?.()
      dlg.close()
      return
    }
    if (found.length === 1) {
      const ev = found[0]
      kindSel.value = ev.kind || 'hotel'
      titleIn.value = ev.title || ''
      if (ev.startDate) sDateIn.value = ev.startDate.slice(0, 10)
      if (ev.endDate) eDateIn.value = ev.endDate.slice(0, 10)
      if (ev.confirmationCode) pnrIn.value = ev.confirmationCode
      if (ev.address) addrIn.value = ev.address
      if (ev.roomOrDetails) roomIn.value = ev.roomOrDetails
      if (ev.priceAmount) { prIn.value = String(ev.priceAmount); finFold.open = true }
      if (ev.currency) ccyIn.value = ev.currency
      if (ev.freeCancelUntil) { cancelIn.value = ev.freeCancelUntil.slice(0, 10); finFold.open = true }
      importStatus.textContent = uiFormat(tr('Прикреплено локально: %1$s', 'Attached locally: %1$s'), file.name)
    } else if (isImg) {
      importStatus.textContent = uiFormat(tr('Скриншот прикреплён локально: %1$s', 'Screenshot attached locally: %1$s'), file.name)
    } else {
      importStatus.textContent = tr('Бронирования в файле не распознаны. Поля можно заполнить вручную.', 'No bookings recognized in this file. You can fill in the fields manually.')
    }
  }

  const saveErrWrap = el(form, 'div', '', 'tripSaveErr')
  saveErrWrap.hidden = true
  const showSaveError = (reason, onRetry) => {
    saveErrWrap.replaceChildren()
    saveErrWrap.hidden = false
    el(saveErrWrap, 'div', storageErrorMessage(reason), 'errLine')
    const errActs = el(saveErrWrap, 'div', '', 'actions')
    const retryBtn = el(errActs, 'button', tr('Повторить', 'Retry'), 'quiet miniBtn')
    retryBtn.type = 'button'
    retryBtn.onclick = () => { saveErrWrap.hidden = true; onRetry?.() }
    const backupBtn = el(errActs, 'button', tr('Создать резервную копию', 'Create backup'), 'quiet miniBtn')
    backupBtn.type = 'button'
    backupBtn.onclick = () => {
      try { globalThis.window?.dispatchEvent?.(new CustomEvent('skyobs-open-backup')) } catch {}
    }
    onNotice?.(storageErrorMessage(reason))
  }

  const acts = el(form, 'div', '', 'actions')
  const cancel = el(acts, 'button', tr('Отмена', 'Cancel'), 'quiet')
  cancel.type = 'button'; cancel.onclick = () => dlg.close()
  const saveBtn = el(acts, 'button', tr('Сохранить', 'Save'))
  saveBtn.type = 'submit'

  const performSubmit = async () => {
    saveErrWrap.hidden = true
    const nextCancel = !cancelIn.value
      ? null
      : (initial?.freeCancelUntil && initial.freeCancelUntil.slice(0, 10) === cancelIn.value ? initial.freeCancelUntil : cancelIn.value)
    const dv = validateTripEventDates({ startDate: sDateIn.value, endDate: eDateIn.value, freeCancelUntil: nextCancel })
    sErrEl.textContent = dv.startError || ''; sErrEl.hidden = !dv.startError
    eErrEl.textContent = dv.endError || ''; eErrEl.hidden = !dv.endError
    cErrEl.textContent = dv.cancelError || ''; cErrEl.hidden = !dv.cancelError
    if (!dv.ok) {
      if (dv.cancelError) finFold.open = true
      return
    }
    const id = initial?.id || makeId()
    const priceAmount = Number(prIn.value) > 0 ? Number(prIn.value) : null
    const mandatoryFee = Number(feeIn.value) > 0 ? Number(feeIn.value) : null
    const depositHold = Number(depIn.value) > 0 ? Number(depIn.value) : null
    const ccyClean = ccyIn.value.trim().toUpperCase()
    const currency = /^[A-Z]{3}$/.test(ccyClean) && (priceAmount || mandatoryFee || depositHold) ? ccyClean : null
    const shareTxt = shIn.value.trim()
    const nextEvent = {
      ...(initial || {}),
      id,
      kind: kindSel.value,
      title: titleIn.value.trim(),
      startDate: sDateIn.value,
      endDate: eDateIn.value || null,
      confirmationCode: pnrIn.value.trim() || null,
      address: addrIn.value.trim() || null,
      localAddress: localIn.value.trim() || null,
      roomOrDetails: roomIn.value.trim() || null,
      externalUrl: sanitizeTripExternalUrl(urlIn.value),
      notes: notesIn.value.trim() || null,
      bookingStatus: stSel.value,
      priceAmount,
      currency,
      mandatoryFee,
      depositHold,
      personalShare: parseShareFraction(shareTxt),
      shareLabel: shareTxt || null,
      cardLabel: sanitizeTripCardLabel(cardIn.value),
      freeCancelUntil: nextCancel,
      docFileName: pendingFile ? pendingFile.name : (initial?.docFileName || null),
      docMime: pendingFile ? pendingFile.type : (initial?.docMime || null),
    }
    const saveRes = upsertTripEventResult(nextEvent)
    if (!saveRes.ok) {
      // Keep dialog open and user input intact; never touch existing IndexedDB doc on failed save.
      showSaveError(saveRes.reason, performSubmit)
      return
    }
    let docSaved = true
    if (pendingFile) {
      docSaved = await saveTripDoc(id, pendingFile, pendingFile.name, pendingFile.type)
      if (!docSaved) {
        upsertTripEventResult({
          ...nextEvent,
          docFileName: initial?.docFileName || null,
          docMime: initial?.docMime || null,
        })
      }
    }
    onNotice?.(docSaved ? tr('Бронь сохранена', 'Booking saved') : tr('Бронь сохранена, но файл не удалось прикрепить (макс. 12 МБ).', 'Booking saved, but the file could not be attached (max 12 MB).'))
    onSaved?.()
    dlg.close()
  }

  form.onsubmit = async e => {
    e.preventDefault()
    await performSubmit()
  }

  dlg.append(form)
  dlg.addEventListener('close', () => dlg.remove())
  document.body.append(dlg)
  dlg.showModal()
}
