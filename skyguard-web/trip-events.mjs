// Local multimodal trip events (Hotels, Trains, Buses, Transfers, Car Rental, Activity, Insurance)
// + Zero-cloud local parser for HTML/EML booking confirmation emails (schema.org JSON-LD + heuristics) and PDFs
// + Local IndexedDB offline attachment storage (skyobs_trip_docs_v1) + safe sandboxed offline viewer.
// 100% wire-compatible with Android TripEvents.kt and .skyobs-wallet backups.

import { getWebLang, tr, uiFormat, calendarDate } from './i18n.mjs'

export const TRIP_EVENTS_STORAGE_KEY = 'skyobs.tripEvents.v1'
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

export function loadTripEvents() {
  try {
    const raw = localStorage.getItem(TRIP_EVENTS_STORAGE_KEY)
    const list = raw ? JSON.parse(raw) : []
    return Array.isArray(list) ? list.filter(x => x && x.title && x.startDate).sort((a, b) => sortKey(a).localeCompare(sortKey(b))) : []
  } catch {
    return []
  }
}

export function saveTripEvents(items) {
  const clean = (Array.isArray(items) ? items : [])
    .filter(x => x && x.title && x.startDate)
    .sort((a, b) => sortKey(a).localeCompare(sortKey(b)))
  try { localStorage.setItem(TRIP_EVENTS_STORAGE_KEY, JSON.stringify(clean)) } catch {}
  return clean
}

export function upsertTripEvent(ev) {
  const item = { id: ev.id || makeId(), addedAt: ev.addedAt || Date.now(), ...ev }
  const next = loadTripEvents().filter(x => x.id !== item.id)
  next.push(item)
  return saveTripEvents(next)
}

export function removeTripEvent(id) {
  deleteTripDoc(id).catch(() => {})
  return saveTripEvents(loadTripEvents().filter(x => x.id !== id))
}

export function mergeTripEventsFromBackup(incoming) {
  if (!Array.isArray(incoming) || !incoming.length) return 0
  const existing = loadTripEvents()
  const keys = new Set(existing.map(x => `${x.kind}|${x.startDate}|${String(x.title).toLowerCase()}|${x.confirmationCode || ''}`))
  let added = 0
  const next = [...existing]
  for (const ev of incoming) {
    if (!ev || !ev.title || !ev.startDate) continue
    const k = `${ev.kind || 'hotel'}|${ev.startDate}|${String(ev.title).toLowerCase()}|${ev.confirmationCode || ''}`
    if (!existing.some(x => x.id === ev.id) && !keys.has(k)) {
      keys.add(k)
      next.push({ id: ev.id || makeId(), addedAt: ev.addedAt || Date.now(), ...ev })
      added++
    }
  }
  if (added) saveTripEvents(next)
  return added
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

export async function saveTripDoc(id, blobOrBytes, name, mime) {
  const db = await openDocsDb().catch(() => null)
  if (!db) return false
  const blob = blobOrBytes instanceof Blob ? blobOrBytes : new Blob([blobOrBytes], { type: mime || 'application/octet-stream' })
  if (!blob.size || blob.size > MAX_DOC_BYTES) return false
  return new Promise(resolve => {
    const tx = db.transaction(TRIP_DOCS_STORE, 'readwrite')
    tx.objectStore(TRIP_DOCS_STORE).put({ id, blob, name: name || 'document', mime: mime || blob.type || 'application/octet-stream', savedAt: Date.now() })
    tx.oncomplete = () => resolve(true)
    tx.onerror = () => resolve(false)
  })
}

export async function getTripDoc(id) {
  const db = await openDocsDb().catch(() => null)
  if (!db) return null
  return new Promise(resolve => {
    const tx = db.transaction(TRIP_DOCS_STORE, 'readonly')
    const req = tx.objectStore(TRIP_DOCS_STORE).get(id)
    req.onsuccess = () => resolve(req.result || null)
    req.onerror = () => resolve(null)
  })
}

export async function deleteTripDoc(id) {
  const db = await openDocsDb().catch(() => null)
  if (!db) return
  return new Promise(resolve => {
    const tx = db.transaction(TRIP_DOCS_STORE, 'readwrite')
    tx.objectStore(TRIP_DOCS_STORE).delete(id)
    tx.oncomplete = () => resolve()
    tx.onerror = () => resolve()
  })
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
  return [{
    id: makeId(), kind, title, startDate, endDate, address, coach, seat,
    confirmationCode: conf, addedAt: Date.now(),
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
  const isPdf = /pdf/i.test(doc.mime || '') || /\.pdf$/i.test(doc.name || '')
  if (isPdf) {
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

export function renderTripEventCard(ev, { onChanged, onNotice } = {}) {
  const meta = tripEventKindMeta(ev.kind)
  const card = document.createElement('article')
  card.className = 'tripEventCard'
  card.dataset.kind = meta.id

  const head = el(card, 'div', '', 'tripEvHead')
  const badge = el(head, 'span', `${meta.glyph} ${meta.label}`, 'tripEvKind')
  if (ev.confirmationCode) {
    const pnr = el(head, 'button', `PNR · ${ev.confirmationCode}`, 'tripEvPnr')
    pnr.type = 'button'
    pnr.onclick = () => {
      navigator.clipboard?.writeText?.(ev.confirmationCode).catch(() => {})
      onNotice?.(tr('Код скопирован', 'Code copied'))
    }
  }
  const del = el(head, 'button', '×', 'quiet miniBtn tripEvDel')
  del.type = 'button'; del.title = tr('Удалить бронь', 'Delete booking')
  del.setAttribute('aria-label', tr('Удалить бронь', 'Delete booking'))
  del.onclick = () => { removeTripEvent(ev.id); onChanged?.() }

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
  const chips = []
  if (ev.trainNumber) chips.push(ev.trainNumber)
  if (ev.coach) chips.push(`${tr('Вагон', 'Coach')} ${ev.coach}`)
  if (ev.seat) chips.push(`${tr('Место', 'Seat')} ${ev.seat}`)
  if (ev.direct) chips.push(tr('Прямой', 'Direct'))
  if (ev.roomOrDetails) chips.push(ev.roomOrDetails)
  if (ev.provider) chips.push(ev.provider)
  if (chips.length) {
    const row = el(card, 'div', '', 'tripEvChips')
    chips.forEach(c => el(row, 'span', c, 'tripEvChip'))
  }
  if (ev.address) el(card, 'small', ev.address, 'muted tripEvAddr')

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
  if (ev.docFileName) {
    const docBtn = el(acts, 'button', `📄 ${meta.id === 'hotel' ? tr('Ваучер', 'Voucher') : tr('Билет', 'Ticket')}`, 'quiet miniBtn')
    docBtn.type = 'button'
    docBtn.onclick = async () => {
      const ok = await openOfflineTripDoc(ev)
      if (!ok) onNotice?.(tr('Файл не найден локально', 'File not found locally'))
    }
  }
  if (!acts.children.length) acts.remove()
  return card
}

export function openTripEventDialog({ onSaved, onNotice } = {}) {
  const dlg = document.createElement('dialog')
  dlg.className = 'inlinePromptDlg tripAddDlg'
  const form = document.createElement('form')
  form.method = 'dialog'
  el(form, 'h3', tr('Отель / Поезд / Бронь', 'Hotel / Train / Booking'))
  el(form, 'small', tr('Разбирается локально на устройстве · никуда не отправляется', 'Parsed locally on device · never uploaded'), 'muted')

  let pendingFile = null
  const importBar = el(form, 'div', '', 'actions')
  const fileLbl = el(importBar, 'label', `📥 ${tr('Импорт HTML / EML / PDF', 'Import HTML / EML / PDF')}`, 'fileBtn')
  const fileIn = document.createElement('input')
  fileIn.type = 'file'; fileIn.accept = '.html,.htm,.eml,.pdf,text/html,message/rfc822,application/pdf'; fileIn.hidden = true
  fileLbl.append(fileIn)
  const importStatus = el(form, 'small', '', 'muted')

  const kindLbl = el(form, 'label', tr('Тип', 'Type'))
  const kindSel = document.createElement('select')
  for (const [id, glyph, lbl] of TRIP_EVENT_KINDS) {
    const opt = document.createElement('option'); opt.value = id; opt.textContent = `${glyph} ${lbl()}`; kindSel.append(opt)
  }
  kindLbl.append(kindSel)

  const titleLbl = el(form, 'label', tr('Название или отель', 'Title or hotel name'))
  const titleIn = document.createElement('input'); titleIn.required = true; titleIn.maxLength = 120
  titleLbl.append(titleIn)

  const datesRow = el(form, 'div', '', 'tripDlgRow')
  const sLbl = el(datesRow, 'label', tr('Дата заезда', 'Check-in date'))
  const sDateIn = document.createElement('input'); sDateIn.type = 'date'; sDateIn.required = true; sDateIn.value = new Date().toISOString().slice(0, 10)
  sLbl.append(sDateIn)
  const eLbl = el(datesRow, 'label', tr('Дата выезда', 'Check-out date'))
  const eDateIn = document.createElement('input'); eDateIn.type = 'date'
  eLbl.append(eDateIn)

  const pnrLbl = el(form, 'label', tr('Код брони / PIN', 'Confirmation / PIN'))
  const pnrIn = document.createElement('input'); pnrIn.maxLength = 40
  pnrLbl.append(pnrIn)

  const addrLbl = el(form, 'label', tr('Адрес', 'Address'))
  const addrIn = document.createElement('input'); addrIn.maxLength = 180
  addrLbl.append(addrIn)

  const localLbl = el(form, 'label', tr('Название или адрес на местном языке (для такси)', 'Local name or address (for taxi)'))
  const localIn = document.createElement('input'); localIn.maxLength = 180
  localLbl.append(localIn)

  const roomLbl = el(form, 'label', tr('Номер / детали', 'Room / details'))
  const roomIn = document.createElement('input'); roomIn.maxLength = 140
  roomLbl.append(roomIn)

  fileIn.onchange = async () => {
    const file = fileIn.files?.[0]
    if (!file) return
    pendingFile = file
    const buf = new Uint8Array(await file.arrayBuffer())
    const found = parseTripDocument(buf, file.name, file.type)
    if (found.length > 1) {
      for (const ev of found) {
        upsertTripEvent(ev)
        await saveTripDoc(ev.id, file, file.name, file.type)
      }
      onNotice?.(uiFormat(tr('Добавлено броней: %1$d', 'Imported bookings: %1$d'), found.length))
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
      importStatus.textContent = uiFormat(tr('Прикреплено локально: %1$s', 'Attached locally: %1$s'), file.name)
    } else {
      importStatus.textContent = tr('Бронирования в файле не распознаны. Поля можно заполнить вручную.', 'No bookings recognized in this file. You can fill in the fields manually.')
    }
  }

  const acts = el(form, 'div', '', 'actions')
  const cancel = el(acts, 'button', tr('Отмена', 'Cancel'), 'quiet')
  cancel.type = 'button'; cancel.onclick = () => dlg.close()
  const saveBtn = el(acts, 'button', tr('Сохранить', 'Save'))
  saveBtn.type = 'submit'

  form.onsubmit = async e => {
    e.preventDefault()
    const id = makeId()
    if (pendingFile) await saveTripDoc(id, pendingFile, pendingFile.name, pendingFile.type)
    upsertTripEvent({
      id,
      kind: kindSel.value,
      title: titleIn.value.trim(),
      startDate: sDateIn.value,
      endDate: eDateIn.value || null,
      confirmationCode: pnrIn.value.trim() || null,
      address: addrIn.value.trim() || null,
      localAddress: localIn.value.trim() || null,
      roomOrDetails: roomIn.value.trim() || null,
      docFileName: pendingFile?.name || null,
      docMime: pendingFile?.type || null,
    })
    onNotice?.(tr('Бронь сохранена', 'Booking saved'))
    onSaved?.()
    dlg.close()
  }

  dlg.append(form)
  dlg.addEventListener('close', () => dlg.remove())
  document.body.append(dlg)
  dlg.showModal()
}
