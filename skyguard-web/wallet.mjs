import {uiFormat} from './i18n.mjs'
import {calendarDate,cityLabel,intlLocale} from './i18n.mjs'
// Local boarding pass wallet (never uploaded to server).
// Supports IATA BCBP (M1..M9 + unique/repeated fields), Apple Wallet .pkpass parity
// (semantics, backFields, colors, logo.png, relevantDate), PDF/email text enrichment,
// validating carrier lookup (airlineNumericCode), offline seat/sun hint, live binding,
// and local ICAO 9303 MRZ + visa/self-transfer verification.

import { rossiyaLeg, flightBrandName, flightBrandCode, airlineBrand, createCarrierLogo, resolveBrandCssVars } from './agent.mjs'
import { openRichAirportDialog, renderPassArrivalWeather } from './airport-card.mjs'
import { wall } from './routes.mjs'
import { parseMrz, verifyDocumentAgainstPass } from './mrz.mjs'
import { visaScope, visaAvailable, loadDocsProfile, IATA_TIMATIC_URL } from './visa.mjs'
import { isRuAirportCode } from './country-info.mjs'
import {
  airlineByNumericCode,
  localizedBcbpLabel,
  bcbpDocCheckStatusRu,
  bcbpDocTypeRu,
  bcbpPassengerDescriptionRu,
  bcbpPassengerStatusRu,
  bcbpSourceRu,
  parsePassText,
  describeSeat,
  isConfirmedWindowSeat,

} from './pass-enrich.mjs'
import { decodeWalletBackup, encodeWalletBackup } from './skyobs-backup.mjs'
import { computeBoardingDeadlines, extractEmbeddedJpegsFromPdf, groupPassesByFlight, haversineKm } from './boarding-rules.mjs'
import { formatBaggageI18n, getWebLang, tr, translateText } from './i18n.mjs'
import { codeFormat, codeFormatLabel, formatMismatchNotice, placeCode } from './pass-code.mjs'
import { readStored, canSafelyOverwriteStored } from './model.mjs'
import { decodeBarcodeFromFile } from './barcode-scan.mjs'
import {
  BAGGAGE_KINDS,
  BAGGAGE_STATUSES,
  baggageRulesFor,
  formatBaggageRu,
  loadBaggageItems,
  nextBaggageStatus,
  parseBagTag,
  saveBaggageItems,
  saveBaggageItemsResult,
  totalBaggageWeightKg,
} from './baggage.mjs'
import { STORAGE_KEYS, writeLocalItem, storageErrorMessage, downloadOrShareFile } from './storage-io.mjs'
import {
  exportEncryptedWalletBackup,
  decodeAndPlanWalletBackup,
  openWalletRestorePreviewDialog,
  applyWalletBackupRestore,
  loadWalletPreRestoreSnapshot,
  recoverWalletFromPreRestoreSnapshot,
  formatWalletExportSummary,
  formatWalletRestoreSummary,
  formatWalletRestoreFailureMessage,
  formatWalletRollbackRetryMessage,
} from './wallet-backup-flow.mjs'
export { formatBaggageRu }

export const PASS_STORE = STORAGE_KEYS.PASSES
const MAX_LOGO_BYTES = 140 * 1024
const MAX_PKPASS_BYTES = 8 * 1024 * 1024
const MAX_PASS_JSON_BYTES = 256 * 1024

function readU16(view, off) { return view.getUint16(off, true) }
function readU32(view, off) { return view.getUint32(off, true) }

async function inflateRawBytes(chunk, maxBytes = MAX_PASS_JSON_BYTES) {
  if (typeof DecompressionStream === 'undefined') throw Error('DecompressionStream unavailable')
  const stream = new Blob([chunk]).stream().pipeThrough(new DecompressionStream('deflate-raw'))
  const buf = await new Response(stream).arrayBuffer()
  if (buf.byteLength > maxBytes) throw Error('size')
  return new Uint8Array(buf)
}

function bytesToBase64(bytes) {
  let bin = ''
  const step = 0x8000
  for (let i = 0; i < bytes.length; i += step) {
    bin += String.fromCharCode(...bytes.subarray(i, i + step))
  }
  return btoa(bin)
}

function safeCssColor(value) {
  const s = String(value || '').trim()
  if (/^rgb\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}\s*\)$/i.test(s)) return s
  if (/^#[0-9a-f]{3,8}$/i.test(s)) return s
  return ''
}

export async function extractPkPassPackage(input) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (!bytes.byteLength || bytes.byteLength > MAX_PKPASS_BYTES) throw Error('size')
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  let eocd = -1
  const start = Math.max(0, bytes.byteLength - 65557)
  for (let i = bytes.byteLength - 22; i >= start; i--) {
    if (readU32(view, i) === 0x06054b50) { eocd = i; break }
  }
  if (eocd < 0) throw Error('zip')
  const entryCount = readU16(view, eocd + 10)
  const cdOffset = readU32(view, eocd + 16)
  if (entryCount > 128 || cdOffset >= bytes.byteLength) throw Error('zip')
  const dec = new TextDecoder('utf-8', { fatal: false })
  let pos = cdOffset
  let json = null
  let logo = ''
  let logoRank = 99
  for (let n = 0; n < entryCount; n++) {
    if (pos + 46 > bytes.byteLength || readU32(view, pos) !== 0x02014b50) throw Error('zip')
    const method = readU16(view, pos + 10)
    const compSize = readU32(view, pos + 20)
    const uncompSize = readU32(view, pos + 24)
    const nameLen = readU16(view, pos + 28)
    const extraLen = readU16(view, pos + 30)
    const commentLen = readU16(view, pos + 32)
    const localOffset = readU32(view, pos + 42)
    const name = dec.decode(bytes.subarray(pos + 46, pos + 46 + nameLen))
    pos += 46 + nameLen + extraLen + commentLen
    if (name.includes('..') || name.includes('\\') || name.includes(':')) throw Error('zip')
    const lower = name.toLowerCase()
    const isJson = lower === 'pass.json'
    const rank = lower === 'logo@2x.png' ? 1 : lower === 'logo.png' ? 2 : lower === 'logo@3x.png' ? 3 : 99
    if (!isJson && !(rank < logoRank && uncompSize <= MAX_LOGO_BYTES)) continue
    if (localOffset + 30 > bytes.byteLength || readU32(view, localOffset) !== 0x04034b50) {
      if (isJson) throw Error('zip')
      continue
    }
    const lNameLen = readU16(view, localOffset + 26)
    const lExtraLen = readU16(view, localOffset + 28)
    const dataStart = localOffset + 30 + lNameLen + lExtraLen
    const safeEnd = compSize > 0 ? Math.min(bytes.byteLength, dataStart + compSize) : bytes.byteLength
    const chunk = bytes.subarray(dataStart, safeEnd)
    const maxBytes = isJson ? MAX_PASS_JSON_BYTES : MAX_LOGO_BYTES
    if (uncompSize > maxBytes) {
      if (isJson) throw Error('size')
      continue
    }
    let plain
    if (method === 0) plain = chunk
    else if (method === 8) plain = await inflateRawBytes(chunk, maxBytes)
    else {
      if (isJson) throw Error('compression')
      continue
    }
    if (isJson) {
      const text = new TextDecoder('utf-8', { fatal: false }).decode(plain).replace(/^\uFEFF/, '')
      json = JSON.parse(text)
    } else if (plain.byteLength <= MAX_LOGO_BYTES && plain.length > 8 && plain[0] === 0x89 && plain[1] === 0x50) {
      logo = 'data:image/png;base64,' + bytesToBase64(plain)
      logoRank = rank
    }
  }
  if (!json) throw Error('missing_pass_json')
  return { json, logo }
}

export async function extractPkPassJson(input) {
  return (await extractPkPassPackage(input)).json
}

const normNum = n => String(n || '').replace(/\s+/g, '').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/, '$1')

function hexLen(str, start) {
  if (start + 2 > str.length) return null
  const slice = str.slice(start, start + 2)
  return /^[0-9A-Fa-f]{2}$/.test(slice) ? parseInt(slice, 16) : null
}

function field(str, start, len) {
  if (start + len > str.length) return ''
  return str.slice(start, start + len).trim()
}

function resolveJulianDate(julian, refDate = new Date()) {
  if (!Number.isInteger(julian) || julian < 1 || julian > 366) return ''
  const y = refDate.getUTCFullYear()
  let best = null
  let bestDiff = Infinity
  for (const cand of [y - 1, y, y + 1]) {
    const dt = new Date(Date.UTC(cand, 0, julian))
    if (dt.getUTCFullYear() !== cand) continue
    const diff = Math.abs(dt.getTime() - refDate.getTime())
    if (diff < bestDiff) { bestDiff = diff; best = dt }
  }
  return best ? best.toISOString().slice(0, 10) : ''
}

export function parseBcbp(raw, refDate = new Date()) {
  const originalRaw = String(raw ?? '')
  // Parsing ignores trailing CR/LF separators (matching Android IataBcbpParser.kt),
  // while the returned `raw` payload always stays verbatim without trimming or slicing.
  const s = originalRaw.replace(/[\r\n]+$/, '').replace(/[\r\n]+/g, ' ').trimStart()
  if (s.length < 58 || !/^M[1-9]/.test(s)) return null
  const count = Number(s[1])
  const passenger = s.slice(2, 22).trim()
  let cursor = 23
  let unique = ''
  let dateHint = refDate
  let hasConditional = false
  let structurallyComplete = true
  const segments = []
  for (let i = 0; i < count; i++) {
    if (cursor + 35 > s.length) {
      structurallyComplete = false
      break
    }
    const mandatory = s.slice(cursor, cursor + 35)
    const hasVarLenField = cursor + 37 <= s.length
    const varSize = hasVarLenField ? hexLen(s, cursor + 35) : null
    const varStart = cursor + 37
    const varEnd = varSize !== null ? varStart + varSize : varStart
    if (!hasVarLenField || varSize === null || varEnd > s.length) {
      structurallyComplete = false
    }
    const variable = varSize !== null && varEnd <= s.length ? s.slice(varStart, varEnd) : ''
    cursor = varSize !== null && varEnd <= s.length ? varEnd : s.length
    let repOffset = 0
    if (i === 0 && variable.startsWith('>')) {
      hasConditional = true
      const uSize = variable.length >= 4 ? hexLen(variable, 2) : null
      if (uSize !== null && 4 + uSize <= variable.length) {
        repOffset = 4 + uSize
        unique = variable.slice(4, repOffset)
      } else {
        structurallyComplete = false
        repOffset = variable.length
      }
    }
    let repeated = ''
    if (repOffset < variable.length) {
      const rLen = repOffset + 2 <= variable.length ? hexLen(variable, repOffset) : null
      const bStart = repOffset + 2
      if (rLen !== null && bStart + rLen <= variable.length) {
        repeated = variable.slice(bStart, bStart + rLen)
      } else if (hasConditional) {
        structurallyComplete = false
      }
    }
    const pnr = field(mandatory, 0, 7).toUpperCase()
    const from = field(mandatory, 7, 3).toUpperCase()
    const to = field(mandatory, 10, 3).toUpperCase()
    const carrier = field(mandatory, 13, 3).toUpperCase()
    const flightPart = field(mandatory, 16, 5).toUpperCase()
    const julian = Number(field(mandatory, 21, 3))
    const cabin = field(mandatory, 24, 1).toUpperCase()
    const seatRaw = field(mandatory, 25, 4).toUpperCase()
    const sequence = field(mandatory, 29, 5).replace(/^0+/, '') || field(mandatory, 29, 5)
    const passengerStatus = field(mandatory, 34, 1)
    if (!/^[A-Z]{3}$/.test(from) || !/^[A-Z]{3}$/.test(to)) {
      structurallyComplete = false
      continue
    }
    const date = resolveJulianDate(julian, dateHint)
    if (date) dateHint = new Date(date + 'T00:00:00Z')
    const airlineNumericCode = /^\d{3}$/.test(field(repeated, 0, 3)) ? field(repeated, 0, 3) : ''
    const docCheckStatus = field(repeated, 14, 1)
    const passengerDescription = i === 0 ? field(unique, 0, 1) : ''
    const checkInSource = i === 0 ? field(unique, 1, 1) : ''
    const issueSource = i === 0 ? field(unique, 2, 1) : ''
    const docType = i === 0 ? field(unique, 7, 1) : ''
    const bagRaw = field(repeated, 38, 3).toUpperCase()
    const baggageInfo = /^(\d{2}[KL]|\dPC)$/.test(bagRaw) ? bagRaw : ''
    segments.push({
      from,
      to,
      carrier,
      number: normNum(carrier + flightPart),
      date,
      pnr,
      cabin,
      seat: seatRaw.replace(/^0+/, '') || seatRaw,
      sequence,
      passengerStatus,
      passengerDescription,
      checkInSource,
      issueSource,
      docType,
      docCheckStatus,
      airlineNumericCode,
      validatingCarrier: airlineByNumericCode(airlineNumericCode),
      baggageInfo,
    })
  }
  if (!segments.length) return null
  if (cursor < s.length && s[cursor] === '^') {
    const secLen = cursor + 4 <= s.length ? hexLen(s, cursor + 2) : null
    if (secLen === null || cursor + 4 + secLen > s.length) structurallyComplete = false
  }
  const first = segments[0]
  return {
    passenger,
    pnr: first.pnr,
    from: first.from,
    to: first.to,
    carrier: first.carrier,
    number: first.number,
    date: first.date,
    seat: first.seat,
    cabin: first.cabin,
    sequence: first.sequence,
    airlineNumericCode: first.airlineNumericCode,
    validatingCarrier: first.validatingCarrier,
    baggageInfo: first.baggageInfo,
    docCheckStatus: first.docCheckStatus,
    passengerStatus: first.passengerStatus,
    passengerDescription: field(unique, 0, 1),
    checkInSource: field(unique, 1, 1),
    issueSource: field(unique, 2, 1),
    docType: field(unique, 7, 1),
    segments,
    encodedSegmentCount: count,
    bcbpComplete: structurallyComplete && segments.length === count,
    raw: originalRaw,
  }
}

export function isCompleteBcbp(raw, refDate = new Date()) {
  const parsed = parseBcbp(raw, refDate)
  return Boolean(parsed?.bcbpComplete)
}

/**
 * Extracts non-scannable flight/booking prefill hints from raw PDF text.
 * NEVER produces a scannable boarding-pass `raw` barcode from unverified PDF text or OCR.
 */
export function extractPdfFlightHints(pdfText, refDate = new Date()) {
  const text = String(pdfText || '')
  const extra = parsePassText(text) || {}
  const hints = { ...extra }
  // Capture non-whitespace BCBP-like line ONLY to prefill flight metadata, never as a scannable barcode.
  const bcbpLine = /(M[1-9][A-Z /]{20}[^\r\n]{35,})/i.exec(text)
  if (bcbpLine) {
    const parsed = parseBcbp(bcbpLine[1], refDate)
    if (parsed) {
      if (!hints.number && parsed.number) hints.number = parsed.number
      if (!hints.from && parsed.from) hints.from = parsed.from
      if (!hints.to && parsed.to) hints.to = parsed.to
      if (!hints.date && parsed.date) hints.date = parsed.date
      if (!hints.pnr && parsed.pnr) hints.pnr = parsed.pnr
      if (!hints.seat && parsed.seat) hints.seat = parsed.seat
      if (!hints.passenger && parsed.passenger) hints.passenger = parsed.passenger
    }
  }
  const hasHints = Boolean(hints.number || (hints.from && hints.to) || hints.pnr || hints.eTicket || hints.seat)
  return { hints, hasHints, scannableRaw: '' }
}

export function canonicalBarcodeFormat(value) {
  const s = String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '')
  if (s.includes('pdf417')) return 'PDF417'
  if (s.includes('aztec')) return 'AZTEC'
  return 'QR'
}

export function normalizeDisplayFormat(value) {
  const s = String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '')
  if (s === 'qr' || s === 'qrcode' || s === 'pkbarcodeformatqr') return 'qr'
  if (s === 'pdf417' || s === 'pkbarcodeformatpdf417') return 'pdf417'
  if (s === 'aztec' || s === 'pkbarcodeformataztec') return 'aztec'
  return undefined
}

export function normalizeBarcodeEncoding(value) {
  const raw = String(value || '').trim()
  if (!raw) return ''
  const low = raw.toLowerCase().replace(/[_\s]+/g, '-')
  if (low === 'utf-8' || low === 'utf8') return 'UTF-8'
  if (low === 'iso-8859-1' || low === 'iso8859-1' || low === 'iso88591' || low === 'latin1' || low === 'latin-1') return 'ISO-8859-1'
  if (low === 'windows-1252' || low === 'cp1252') return 'windows-1252'
  if (low === 'us-ascii' || low === 'ascii') return 'US-ASCII'
  return raw.slice(0, 32)
}

export function parsePkPassObject(json, extras = {}) {
  if (!json || typeof json !== 'object') throw Error('format')
  const barcodes = Array.isArray(json.barcodes) ? [...json.barcodes] : []
  if (json.barcode && typeof json.barcode === 'object') barcodes.push(json.barcode)
  const firstBarcode = barcodes.find(b => b && typeof b.message === 'string' && b.message.trim())
  const message = firstBarcode ? String(firstBarcode.message) : ''
  const format = firstBarcode?.format ? canonicalBarcodeFormat(firstBarcode.format) : 'QR'
  const messageEncoding = normalizeBarcodeEncoding(firstBarcode?.messageEncoding)
  const sem = json.semantics && typeof json.semantics === 'object' ? json.semantics : {}
  const isoDate = s => {
    const m = /^(\d{4}-\d{2}-\d{2})/.exec(String(s || ''))
    return m ? m[1] : ''
  }
  const refDateStr = isoDate(sem.originalDepartureDate || sem.currentDepartureDate || json.relevantDate)
  const bcbp = message ? parseBcbp(message, refDateStr ? new Date(refDateStr + 'T00:00:00Z') : new Date()) : null
  const bp = json.boardingPass && typeof json.boardingPass === 'object' ? json.boardingPass : {}
  const frontFields = [...(bp.headerFields || []), ...(bp.primaryFields || []), ...(bp.secondaryFields || []), ...(bp.auxiliaryFields || [])]
    .filter(f => f && typeof f === 'object' && f.value != null)
  const backRaw = [...(bp.backFields || []), ...(bp.additionalInfoFields || [])]
    .filter(f => f && typeof f === 'object' && f.value != null)
  const backFields = backRaw
    .map(f => ({ label: String(f.label || f.key || '').trim().slice(0, 80), value: String(f.value).trim().slice(0, 400) }))
    .filter(f => f.value)
    .slice(0, 24)
  const findField = re => {
    const hit = frontFields.find(f => re.test(String(f.key || '') + ' ' + String(f.label || '')))
    return hit ? String(hit.value).trim() : ''
  }
  const isoClock = s => {
    const m = /T(\d{2}:\d{2})/.exec(String(s || ''))
    return m ? m[1] : ''
  }
  const allText = [...frontFields, ...backRaw].map(f => `${f.label || ''} ${f.value || ''}`).join('\n')
  const textExtra = parsePassText(allText) || {}

  const flightCode = sem.flightCode || ((sem.airlineCode && sem.flightNumber) ? String(sem.airlineCode) + String(sem.flightNumber) : '')
  const paxName = sem.passengerName && typeof sem.passengerName === 'object'
    ? [sem.passengerName.givenName, sem.passengerName.familyName].filter(Boolean).join(' ').trim()
    : findField(/passenger|name|пассажир/i)
  const seatFromSem = Array.isArray(sem.seats) && sem.seats.length === 1 ? sem.seats[0]?.seatNumber : ''
  const pass = normalizePass({
    number: bcbp?.number || flightCode || findField(/flight|рейс/i),
    from: bcbp?.from || sem.departureAirportCode || '',
    to: bcbp?.to || sem.destinationAirportCode || '',
    date: bcbp?.date || refDateStr,
    departureTime: isoClock(sem.currentDepartureDate || sem.originalDepartureDate || json.relevantDate) || textExtra.departureTime || '',
    arrivalTime: isoClock(sem.currentArrivalDate || sem.originalArrivalDate) || textExtra.arrivalTime || '',
    boarding: isoClock(sem.currentBoardingDate || sem.originalBoardingDate) || textExtra.boarding || (/^\d{2}:\d{2}$/.test(findField(/board|посадк/i)) ? findField(/board|посадк/i) : ''),
    boardingGroup: sem.boardingGroup || sem.boardingZone || findField(/group|zone|группа|зона/i) || textExtra.boardingGroup || '',
    passenger: bcbp?.passenger || paxName,
    pnr: bcbp?.pnr || sem.confirmationNumber || findField(/pnr|confirm|бронь/i) || textExtra.pnr || '',
    seat: bcbp?.seat || seatFromSem || findField(/seat|место/i),
    gate: sem.departureGate || findField(/gate|выход|гейт/i) || textExtra.gate || '',
    terminal: sem.departureTerminal || findField(/terminal|терминал/i) || textExtra.terminal || '',
    arrivalTerminal: sem.destinationTerminal || '',
    arrivalGate: sem.destinationGate || '',
    cabin: bcbp?.cabin || sem.ticketFareClass || '',
    fareClass: sem.ticketFareClass || textExtra.fareCode || '',
    membershipStatus: sem.membershipProgramStatus || '',
    priorityStatus: sem.priorityStatus || '',
    securityScreening: sem.securityScreening || textExtra.securityScreening || '',
    baggageInfo: bcbp?.baggageInfo || textExtra.baggage || '',
    carryOn: textExtra.carryOn || '',
    eTicket: textExtra.eTicket || '',
    airlineNumericCode: bcbp?.airlineNumericCode || textExtra.airlineNumericCode || '',
    validatingCarrier: bcbp?.validatingCarrier || textExtra.validatingCarrier || '',
    passengerStatus: bcbp?.segments?.[0]?.passengerStatus || '',
    passengerDescription: bcbp?.segments?.[0]?.passengerDescription || '',
    checkInSource: bcbp?.segments?.[0]?.checkInSource || '',
    issueSource: bcbp?.segments?.[0]?.issueSource || '',
    docType: bcbp?.segments?.[0]?.docType || '',
    docCheckStatus: bcbp?.docCheckStatus || '',
    ticketLinkType: textExtra.ticketLinkType || '',
    relevantDate: String(json.relevantDate || '').slice(0, 32),
    backFields,
    passBg: safeCssColor(json.backgroundColor),
    passFg: safeCssColor(json.foregroundColor),
    passLogo: typeof extras.logo === 'string' && extras.logo.startsWith('data:image/png;base64,') ? extras.logo : '',
    segments: bcbp?.segments || undefined,
    raw: message,
    source: 'PKPass',
    barcodeFormat: format,
    messageEncoding,
    pkPassEncoding: messageEncoding,
  })
  if (!pass) throw Error('empty_pass')
  return pass
}

export async function parsePkPassFile(input) {
  const pkg = await extractPkPassPackage(input)
  return parsePkPassObject(pkg.json, { logo: pkg.logo })
}

export function normalizePass(input) {
  if (!input || typeof input !== 'object') return null
  const number = normNum(input.number)
  const from = String(input.from || '').trim().toUpperCase().slice(0, 3)
  const to = String(input.to || '').trim().toUpperCase().slice(0, 3)
  const raw = typeof input.raw === 'string' ? input.raw : (typeof input.rawValue === 'string' ? input.rawValue : '')
  // D06: Preserve non-IATA custom passes that carry a raw barcode payload even without flight number or route.
  if (!number && !(from && to) && !raw.trim()) return null
  const passLogo = typeof input.passLogo === 'string' && input.passLogo.startsWith('data:image/png;base64,') && input.passLogo.length <= 200000
    ? input.passLogo
    : undefined
  const backFields = Array.isArray(input.backFields)
    ? input.backFields
      .filter(f => f && typeof f === 'object' && f.value)
      .map(f => ({ label: String(f.label || '').slice(0, 80), value: String(f.value).slice(0, 400) }))
      .slice(0, 24)
    : undefined
  const segments = Array.isArray(input.segments) && input.segments.length > 1
    ? input.segments.slice(0, 9).map(seg => ({
      from: String(seg.from || '').toUpperCase().slice(0, 3),
      to: String(seg.to || '').toUpperCase().slice(0, 3),
      number: normNum(seg.number),
      date: /^\d{4}-\d{2}-\d{2}$/.test(String(seg.date || '')) ? seg.date : '',
      seat: String(seg.seat || '').toUpperCase().slice(0, 8),
      pnr: String(seg.pnr || '').toUpperCase().slice(0, 12),
      cabin: String(seg.cabin || '').toUpperCase().slice(0, 12),
      baggageInfo: String(seg.baggageInfo || '').slice(0, 24),
      airlineNumericCode: String(seg.airlineNumericCode || '').slice(0, 3),
      validatingCarrier: String(seg.validatingCarrier || '').slice(0, 64),
      docCheckStatus: String(seg.docCheckStatus || '').slice(0, 4),
    }))
    : undefined
  const numCode = String(input.airlineNumericCode || '').replace(/\D/g, '').slice(0, 3)
  return {
    id: typeof input.id === 'string' && input.id ? input.id : 'bp-' + Date.now() + '-' + Math.random().toString(36).slice(2, 7),
    number: number || '—',
    from,
    to,
    date: /^\d{4}-\d{2}-\d{2}$/.test(String(input.date || '')) ? input.date : '',
    departureTime: /^\d{2}:\d{2}$/.test(String(input.departureTime || '')) ? input.departureTime : '',
    arrivalTime: /^\d{2}:\d{2}$/.test(String(input.arrivalTime || '')) ? input.arrivalTime : '',
    boarding: /^\d{2}:\d{2}$/.test(String(input.boarding || '')) ? input.boarding : '',
    boardingGroup: String(input.boardingGroup || '').trim().toUpperCase().slice(0, 12),
    passenger: String(input.passenger || '').trim().slice(0, 64),
    pnr: String(input.pnr || '').trim().toUpperCase().slice(0, 12),
    seat: String(input.seat || '').trim().toUpperCase().slice(0, 8),
    gate: String(input.gate || '').trim().toUpperCase().slice(0, 8),
    terminal: String(input.terminal || '').trim().toUpperCase().slice(0, 8),
    arrivalTerminal: String(input.arrivalTerminal || '').trim().toUpperCase().slice(0, 8),
    arrivalGate: String(input.arrivalGate || '').trim().toUpperCase().slice(0, 8),
    cabin: String(input.cabin || '').trim().toUpperCase().slice(0, 16),
    fareClass: String(input.fareClass || '').trim().slice(0, 32),
    membershipStatus: String(input.membershipStatus || '').trim().slice(0, 40),
    priorityStatus: String(input.priorityStatus || '').trim().slice(0, 40),
    securityScreening: String(input.securityScreening || '').trim().slice(0, 40),
    baggageInfo: String(input.baggageInfo || '').trim().slice(0, 32),
    carryOn: String(input.carryOn || '').trim().slice(0, 24),
    eTicket: String(input.eTicket || '').trim().slice(0, 20),
    airlineNumericCode: numCode,
    validatingCarrier: String(input.validatingCarrier || airlineByNumericCode(numCode) || '').trim().slice(0, 64),
    passengerStatus: String(input.passengerStatus || '').trim().slice(0, 4),
    passengerDescription: String(input.passengerDescription || '').trim().slice(0, 4),
    checkInSource: String(input.checkInSource || '').trim().slice(0, 4),
    issueSource: String(input.issueSource || '').trim().slice(0, 4),
    docType: String(input.docType || '').trim().slice(0, 4),
    docCheckStatus: String(input.docCheckStatus || '').trim().slice(0, 4),
    ticketLinkType: input.ticketLinkType === 'self_transfer' || input.ticketLinkType === 'single' ? input.ticketLinkType : '',
    relevantDate: String(input.relevantDate || '').trim().slice(0, 32),
    backFields: backFields?.length ? backFields : undefined,
    passBg: safeCssColor(input.passBg) || undefined,
    passFg: safeCssColor(input.passFg) || undefined,
    passLogo,
    segments,
    source: String(input.source || '').trim().slice(0, 16),
    barcodeFormat: (input.barcodeFormat || input.format) ? canonicalBarcodeFormat(input.barcodeFormat || input.format) : (raw ? 'QR' : ''),
    displayFormat: normalizeDisplayFormat(input.displayFormat),
    messageEncoding: normalizeBarcodeEncoding(input.messageEncoding || input.pkPassEncoding) || undefined,
    pkPassEncoding: normalizeBarcodeEncoding(input.pkPassEncoding || input.messageEncoding) || undefined,
    raw,
    fastTrackCode: typeof input.fastTrackCode === 'string' ? input.fastTrackCode.slice(0, 2048) : '',
    fastTrackFormat: input.fastTrackFormat ? canonicalBarcodeFormat(input.fastTrackFormat) : (typeof input.fastTrackCode === 'string' && input.fastTrackCode ? 'QR' : undefined),
    loungeAccessCode: typeof input.loungeAccessCode === 'string' ? input.loungeAccessCode.slice(0, 2048) : '',
    loungeFormat: (input.loungeFormat || input.loungeAccessFormat)
      ? canonicalBarcodeFormat(input.loungeFormat || input.loungeAccessFormat)
      : (typeof input.loungeAccessCode === 'string' && input.loungeAccessCode ? 'QR' : undefined),
    loungeProvider: String(input.loungeProvider || '').trim().slice(0, 48),
    archivedAt: Number.isFinite(input.archivedAt) ? input.archivedAt : 0,
    createdAt: Number.isFinite(input.createdAt) ? input.createdAt : Date.now(),
  }
}

export function passengerLabel(name){
  const [surname,...given]=String(name||'').split(/[\\/]+/)
  return [...given,surname].join(' ').trim().replace(/\s+/g,' ')
}

export function samePass(a,b){
  return Boolean(a.raw&&a.raw===b.raw&&a.from===b.from&&a.to===b.to&&a.date===b.date&&
    a.number===b.number&&passengerLabel(a.passenger)===passengerLabel(b.passenger)&&a.seat===b.seat)
}
export function sameAttachment(a,b){
  const keys=new Set([...Object.keys(a),...Object.keys(b)])
  for(const k of keys)if(!['id','addedAt','createdAt'].includes(k)&&a[k]!==b[k])return false
  return true
}

export function isDuplicateTicket(a, b) {
  if (!a || !b) return false
  if (sameAttachment(a, b)) return true
  const t1 = String(a.ticketNumber || '').replace(/\D/g, '')
  const t2 = String(b.ticketNumber || '').replace(/\D/g, '')
  if (t1.length >= 10 && t1 === t2) return true
  const p1 = String(a.pnr || '').toUpperCase().replace(/[^A-Z0-9]/g, '')
  const p2 = String(b.pnr || '').toUpperCase().replace(/[^A-Z0-9]/g, '')
  if (p1.length >= 5 && p1 === p2) {
    const f1 = normFlightCode(a.flightNumber)
    const f2 = normFlightCode(b.flightNumber)
    if (!f1 || !f2 || f1 === f2) return true
  }
  return false
}

function expandableCode(parent,payload,format,title){
  const button=el(parent,'button','','passQrFrame expandCode')
  button.type='button'
  button.ariaLabel=tr('Открыть код на весь экран','Open code full screen')+' · '+title
  placeCode(button,payload,format,112)
  button.onclick=()=>{
    const dialog=el(document.body,'dialog','','walletCodeDialog')
    el(dialog,'h2',title)
    const holder=el(dialog,'div','','passQrFrame')
    placeCode(holder,payload,format,480)
    const close=el(dialog,'button',tr('Закрыть','Close'))
    close.onclick=()=>dialog.close()
    dialog.onclose=()=>{dialog.remove();button.focus()}
    dialog.showModal()
  }
}

export function loadStoredTickets() {
  try {
    const r = JSON.parse(localStorage.getItem('skyobs.tickets.v1') || '[]')
    return Array.isArray(r) ? r : []
  } catch {
    return []
  }
}

function normFlightCode(raw) {
  return String(raw || '').toUpperCase().replace(/[^A-Z0-9]/g, '')
    .replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/, '$1')
}

export function matchTicketForFlight(tickets, row, depDateIso = '') {
  if (!Array.isArray(tickets) || !tickets.length || !row) return null
  const flNum = normFlightCode(row.number)
  const from = String(row.from || '').trim().toUpperCase()
  const to = String(row.to || '').trim().toUpperCase()
  const flDate = String(depDateIso || '').slice(0, 10)
  const dateOk = tkDate => {
    const d = String(tkDate || '').trim().slice(0, 10)
    if (!d || !flDate) return true
    if (d === flDate) return true
    const a = Date.parse(d + 'T12:00:00Z'), b = Date.parse(flDate + 'T12:00:00Z')
    return Number.isFinite(a) && Number.isFinite(b) ? Math.abs(a - b) <= 86400000 : true
  }
  const useful = tickets.filter(t => t && (t.pnr || t.ticketNumber || t.baggageFare))
  if (flNum) {
    const hit = useful.find(t => normFlightCode(t.flightNumber) === flNum && dateOk(t.date || t.flightDate))
    if (hit) return hit
  }
  if (/^[A-Z]{3}$/.test(from) && /^[A-Z]{3}$/.test(to) && from !== to) {
    const re = new RegExp(`\\b${from}\\s*(?:→|->|–|—|-)\\s*${to}\\b`)
    const hit = useful.find(t => re.test(String(t.route || '').toUpperCase()) && dateOk(t.date || t.flightDate))
    if (hit) return hit
  }
  return null
}
export function loadPasses(storage = globalThis.localStorage) {
  return readStored(PASS_STORE, normalizePass, storage).rows
}

export function savePassesResult(list, storage = globalThis.localStorage, win = globalThis.window) {
  const guard = canSafelyOverwriteStored(PASS_STORE, normalizePass, storage)
  if (!guard.ok) {
    return { ok: false, reason: guard.reason, error: Error(guard.reason) }
  }
  return writeLocalItem(PASS_STORE, JSON.stringify(list), storage, win)
}

export function savePasses(list, storage = globalThis.localStorage, win = globalThis.window) {
  return savePassesResult(list, storage, win).ok
}

export function serializePassForBackup(p) {
  const canonicalFormat = canonicalBarcodeFormat(p.barcodeFormat || p.format)
  const displayFmt = normalizeDisplayFormat(p.displayFormat)
  const enc = normalizeBarcodeEncoding(p.messageEncoding || p.pkPassEncoding)
  const ftFmt = p.fastTrackCode ? canonicalBarcodeFormat(p.fastTrackFormat) : undefined
  const lgFmt = p.loungeAccessCode ? canonicalBarcodeFormat(p.loungeFormat || p.loungeAccessFormat) : undefined
  return {
    id: p.id,
    rawValue: p.raw || '',
    raw: p.raw || '',
    format: canonicalFormat,
    barcodeFormat: canonicalFormat,
    displayFormat: displayFmt,
    messageEncoding: enc || undefined,
    pkPassEncoding: enc || undefined,
    source: p.source || 'BCBP',
    addedAt: Number.isFinite(p.addedAt) ? p.addedAt : (Number.isFinite(p.createdAt) ? p.createdAt : Date.now()),
    createdAt: Number.isFinite(p.createdAt) ? p.createdAt : (Number.isFinite(p.addedAt) ? p.addedAt : Date.now()),
    archivedAt: Number.isFinite(p.archivedAt) ? p.archivedAt : 0,
    passengerName: p.passenger || '',
    passenger: p.passenger || '',
    pnr: p.pnr || '',
    fromIata: p.from || '',
    from: p.from || '',
    toIata: p.to || '',
    to: p.to || '',
    flightNumber: p.number && p.number !== '—' ? p.number : '',
    number: p.number && p.number !== '—' ? p.number : '',
    flightDateIso: p.date || '',
    date: p.date || '',
    seat: p.seat || '',
    fastTrackCode: p.fastTrackCode || '',
    fastTrackFormat: ftFmt,
    loungeAccessCode: p.loungeAccessCode || '',
    loungeFormat: lgFmt,
    loungeAccessFormat: lgFmt,
    loungeProvider: p.loungeProvider || '',
    baggageInfo: p.baggageInfo || '',
  }
}

export function normalizeWirePassForBackup(w) {
  if (!w || typeof w !== 'object') return null
  const raw = typeof w.raw === 'string' && w.raw.length ? w.raw : (typeof w.rawValue === 'string' ? w.rawValue : '')
  const dateStr = w.date || w.flightDateIso || ''
  const refDate = /^\d{4}-\d{2}-\d{2}$/.test(dateStr) ? new Date(dateStr + 'T12:00:00Z') : new Date()
  const parsed = raw ? parseBcbp(raw, refDate) : null
  const ts = Number.isFinite(w.createdAt) ? w.createdAt : (Number.isFinite(w.addedAt) ? w.addedAt : Date.now())
  const canonicalFormat = canonicalBarcodeFormat(w.barcodeFormat || w.format)
  const enc = normalizeBarcodeEncoding(w.messageEncoding || w.pkPassEncoding)
  return normalizePass({
    ...(parsed || {}),
    ...w,
    id: w.id || undefined,
    raw,
    number: (w.number && w.number !== '—' ? w.number : '') || (w.flightNumber && w.flightNumber !== '—' ? w.flightNumber : '') || parsed?.number || '',
    from: w.from || w.fromIata || parsed?.from || '',
    to: w.to || w.toIata || parsed?.to || '',
    date: dateStr || parsed?.date || '',
    passenger: w.passenger || w.passengerName || parsed?.passenger || '',
    pnr: w.pnr || parsed?.pnr || '',
    seat: w.seat || parsed?.seat || '',
    source: w.source || 'Backup',
    barcodeFormat: canonicalFormat,
    displayFormat: normalizeDisplayFormat(w.displayFormat),
    messageEncoding: enc,
    pkPassEncoding: enc,
    archivedAt: Number.isFinite(w.archivedAt) ? w.archivedAt : 0,
    createdAt: ts,
    addedAt: ts,
    fastTrackCode: w.fastTrackCode || '',
    fastTrackFormat: w.fastTrackFormat ? canonicalBarcodeFormat(w.fastTrackFormat) : undefined,
    loungeAccessCode: w.loungeAccessCode || '',
    loungeFormat: (w.loungeFormat || w.loungeAccessFormat) ? canonicalBarcodeFormat(w.loungeFormat || w.loungeAccessFormat) : undefined,
    loungeProvider: w.loungeProvider || '',
    baggageInfo: w.baggageInfo || parsed?.baggageInfo || '',
  })
}

export function restorePassesFromBackupResult(wirePasses) {
  if (!Array.isArray(wirePasses) || !wirePasses.length) return { ok: true, count: 0, reason: null, error: null }
  const restored = wirePasses.map(normalizeWirePassForBackup).filter(Boolean)
  if (!restored.length) return { ok: true, count: 0, reason: null, error: null }
  const byId = new Map(loadPasses().map(p => [p.id, p]))
  for (const rp of restored) if (byId.has(rp.id) || ![...byId.values()].some(p=>samePass(p,rp))) byId.set(rp.id, rp)
  const saved = savePassesResult([...byId.values()])
  return saved.ok
    ? { ok: true, count: restored.length, reason: null, error: null }
    : { ok: false, count: 0, reason: saved.reason, error: saved.error }
}

export function restorePassesFromBackup(wirePasses) {
  return restorePassesFromBackupResult(wirePasses).count
}

function el(parent, tag, text = '', cls = '') {
  const node = document.createElement(tag)
  if (text) node.textContent = text
  if (cls) node.className = cls
  parent.append(node)
  return node
}

function makeFileTriggerButton(parent, labelText, accept, cls, attrs = {}) {
  const btn = el(parent, 'button', labelText, cls)
  btn.type = 'button'
  for (const [k, v] of Object.entries(attrs)) btn.setAttribute(k, v)
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = accept
  input.hidden = true
  input.tabIndex = -1
  input.setAttribute('aria-hidden', 'true')
  btn.onclick = () => {
    input.addEventListener('cancel', () => {
      if (btn.isConnected) btn.focus()
    }, { once: true })
    input.click()
  }
  parent.append(input)
  return { btn, input }
}

// formatBaggageRu re-exported from ./baggage.mjs (supports 2x23KG, NIL, LB, PC, etc.)

// A shortcut must identify a particular leg, even for a multi-segment pass.
// Never guess from just the flight number or show an archived barcode.
function samePassNumber(leg, row) {
  if (normNum(leg.number) === normNum(row.number)) return true
  const key = rossiyaLeg(leg.number)
  return Boolean(key && leg.from && leg.to && leg.date && key === rossiyaLeg(row.number))
}
export function passesForFlight(passes, row, localDay) {
  if (!row.from || !row.to || !row.number || !localDay) return []
  return passes.flatMap(pass => {
    if (pass.archivedAt || !pass.raw) return []
    const legs = pass.segments?.length ? pass.segments : [pass]
    return legs.filter(leg => samePassNumber(leg, row) &&
      leg.from === row.from && leg.to === row.to && leg.date === localDay)
      .map(leg => ({ ...pass, ...leg }))
  })
}

let pendingFocusPassId = ''
export function focusWalletPass(passId) {
  pendingFocusPassId = String(passId || '')
}

export function renderWalletView(container, { getCatalog, getRows, getFavtState, getWeatherText, visaEnabled = false, onNotice, onOpenPassViewer, onPassAdded, onTrackPass, onOpenFlight }) {
  if (!container) return
  const catalog = getCatalog()
  const rows = getRows()
  const favtState = getFavtState?.() || {}
  let passes = loadPasses()
  const activeSegByPass = new Map()
  let activeGroupKey = ''
  const activePaxByGroup = new Map()
  const revealedAccessByPass = new Map()

  let statusMessage = ''
  let statusKind = 'info'

  const paint = () => {
    const lang = getWebLang()
    const t = (ru, en) => tr(ru, en, lang)
    container.replaceChildren()
    const head = el(container, 'div', '', 'bar walletHead')
    el(head, 'h1', t('Кошелёк', 'Wallet'))
    const headActs = el(head, 'div', '', 'actions')
    const addBtn = el(headActs, 'button', t('＋ Добавить', '＋ Add'), '')
    addBtn.type = 'button'
    el(container, 'p', t('Талоны, карты и проходы · хранятся только в этом браузере.', 'Passes, cards, and access codes · stored locally in this browser.'), 'statsNote')
    const switcher = el(container, 'div', '', 'subTabs walletSwitch')
    const selectPanel = panel => {
      container.dataset.panel = panel
      addBtn.textContent = panel === 'cards' ? t('Добавить посадочный талон', 'Add a boarding pass') : t('＋ Добавить', '＋ Add')
      for (const btn of switcher.children) btn.setAttribute('aria-pressed', String(btn.dataset.panel === panel))
    }
    for (const [key, label] of [['passes', t('Талоны', 'Passes')], ['cards', t('Карты и брони', 'Cards & bookings')]]) {
      const btn = el(switcher, 'button', label)
      btn.type = 'button'
      btn.dataset.panel = key
      btn.addEventListener('click', () => selectPanel(key))
    }
    selectPanel(container.dataset.panel || 'passes')
    const statusBox = el(container, 'p', statusMessage, 'walletStatus ' + statusKind)
    statusBox.hidden = !statusMessage
    const report = (msg, kind = 'info') => {
      const display = msg && kind === 'ok' && !String(msg).startsWith('✓') ? `✓ ${msg}` : msg
      statusMessage = display
      statusKind = kind
      statusBox.textContent = display
      statusBox.className = 'walletStatus ' + kind
      statusBox.hidden = !display
      onNotice?.(display)
    }

    const askInlineInput = (title, placeholder = '', secret = false) => new Promise(resolve => {
      const dlg = document.createElement('dialog')
      dlg.className = 'inlinePromptDlg'
      const form = el(dlg, 'form')
      el(form, 'h3', title)
      const inp = el(form, 'input')
      inp.type = secret ? 'password' : 'text'
      inp.placeholder = placeholder
      inp.autocomplete = 'off'
      const row = el(form, 'div', '', 'actions')
      const okBtn = el(row, 'button', t('Готово', 'Done'), '')
      okBtn.type = 'submit'
      const cancelBtn = el(row, 'button', t('Отмена', 'Cancel'), 'quiet')
      cancelBtn.type = 'button'
      let settled = false
      const finish = val => {
        if (settled) return
        settled = true
        dlg.close()
        dlg.remove()
        resolve(val)
      }
      form.onsubmit = ev => { ev.preventDefault(); finish(inp.value) }
      cancelBtn.onclick = () => finish(null)
      dlg.oncancel = () => finish(null)
      document.body.append(dlg)
      dlg.showModal()
      inp.focus()
    })

    const formWrap = el(container, 'details', '', 'walletFormFold walletImportCard')
    const formSum = el(formWrap, 'summary', 'Добавить посадочный талон')
    addBtn.onclick = () => {
      selectPanel('passes')
      switcher.after(formWrap)
      formWrap.open = true
      formWrap.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }

    const bcbpRow = el(formWrap, 'div', '', 'walletBcbp')
    el(bcbpRow, 'small', 'По возможности загружайте полный файл (.pkpass или PDF) — так автоматически подтянутся посадка, зона, багаж и детали билета. Скриншоты и строка кода — запасной вариант.', 'muted')
    el(bcbpRow, 'small', 'Сырые фото и PDF не сохраняются и не открываются: код автоматически преобразуется в карточку талона SkyObs с чистым QR-кодом (как в APK).', 'muted')

    const toolsRow = el(bcbpRow, 'div', '', 'actions')
    const { btn: pkBtn, input: pkInput } = makeFileTriggerButton(
      toolsRow,
      t('Импорт .pkpass', 'Import .pkpass'),
      '.pkpass,application/vnd.apple.pkpass,application/zip',
      'fileBtn',
      { 'data-pkpass-import-btn': '1' },
    )
    const { btn: fileBtn, input: fileInput } = makeFileTriggerButton(
      toolsRow,
      t('Фото / PDF с QR', 'Photo / PDF with QR'),
      'image/*,application/pdf,.pdf',
      'quiet fileBtn',
      { 'data-qr-import-btn': '1' },
    )

    const bcbpLabel = el(bcbpRow, 'label', 'Или вставьте строку IATA BCBP (M1… / M2…)')
    const bcbpInput = document.createElement('input')
    bcbpInput.type = 'text'
    bcbpInput.placeholder = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 ...'
    bcbpInput.autocomplete = 'off'
    bcbpLabel.append(bcbpInput)

    const bcbpPreview = el(bcbpRow, 'small', '', 'bcbpLiveCheck')
    bcbpPreview.hidden = true
    const updateBcbpPreview = () => {
      const val = bcbpInput.value.replace(/[\r\n]+$/, '').trimStart()
      if (!val) { bcbpPreview.hidden = true; bcbpPreview.textContent = ''; return }
      const p = parseBcbp(val)
      if (!p) {
        bcbpPreview.hidden = false
        bcbpPreview.textContent = t('Строка не распознана как IATA BCBP (должна начинаться с M1… / M2…)', 'Not recognized as IATA BCBP (must start with M1… / M2…)')
        bcbpPreview.style.color = 'var(--err)'
        return
      }
      if (!p.bcbpComplete) {
        bcbpPreview.hidden = false
        bcbpPreview.textContent = t('Строка BCBP неполная или обрезана (не совпадает число сегментов или длина полей). Вставьте оригинал целиком или импортируйте .pkpass.', 'This BCBP string is incomplete or truncated (segment count or field lengths do not match). Paste the full original or import .pkpass.')
        bcbpPreview.style.color = 'var(--err)'
        return
      }
      const route = p.from && p.to ? ` · ${p.from} → ${p.to}` : ''
      const dt = p.date ? ` · ${p.date}` : ''
      const segs = p.segments?.length > 1 ? ` (${p.segments.length} ${t('сегм.', 'seg.')})` : ''
      const pastNote = p.date && p.date < new Date().toISOString().slice(0, 10) ? t(' · попадёт в Архив', ' · goes to Archive') : ''
      bcbpPreview.hidden = false
      bcbpPreview.textContent = `✓ ${t('Готово к добавлению', 'Ready to add')}: ${p.number}${route}${dt}${segs}${pastNote}`
      bcbpPreview.style.color = 'var(--ok)'
    }
    bcbpInput.addEventListener('input', updateBcbpPreview)
    bcbpInput.addEventListener('paste', () => setTimeout(updateBcbpPreview, 0))

    const addBcbpRow = el(bcbpRow, 'div', '', 'actions')
    const parseBtn = el(addBcbpRow, 'button', 'Добавить из BCBP', '')
    parseBtn.type = 'button'

    const txtFold = el(bcbpRow, 'details', '', 'walletTextFold')
    el(txtFold, 'summary', 'Дополнить из текста письма / PDF (багаж, e-ticket, self-transfer)')
    const txtArea = document.createElement('textarea')
    txtArea.rows = 3
    txtArea.className = 'mrzInput'
    txtArea.placeholder = 'Вставьте текст маршрутной квитанции или письма авиакомпании...'
    txtFold.append(txtArea)
    const parseTxtBtn = el(txtFold, 'button', 'Применить к следующему импорту', 'quiet')
    parseTxtBtn.type = 'button'

    let pendingMeta = {}
    const imgStatus = el(bcbpRow, 'small', '', 'muted')

    const commitPass = (pass, label) => {
      if (!pass) {
        report('Не удалось распознать посадочный талон.', 'error')
        return false
      }
      if (loadPasses().some(p=>samePass(p,pass))) {
        report(tr('Такой талон уже есть в кошельке.', 'This pass is already in the wallet.'),'info')
        return false
      }
      const next = [pass, ...passes]
      const saved = savePassesResult(next)
      if (!saved.ok) {
        report(storageErrorMessage(saved.reason, lang), 'error')
        return false
      }
      passes = next
      pendingMeta = {}
      formWrap.open = false
      const isPast = pass.date && pass.date < new Date().toISOString().slice(0, 10)
      const archiveNote = isPast ? ' · в разделе «Архив»' : ''
      report(`✓ ${label}: ${pass.number}${pass.from && pass.to ? ' · ' + pass.from + ' → ' + pass.to : ''}${pass.segments?.length > 1 ? ` (${pass.segments.length} сегм.)` : ''}${archiveNote}`, 'ok')
      onPassAdded?.(pass)
      paint()
      return true
    }

    parseTxtBtn.onclick = () => {
      const extra = parsePassText(txtArea.value)
      if (!extra) {
        report('В тексте не найдены поля билета, багажа или посадки.', 'info')
        return
      }
      pendingMeta = {
        boarding: extra.boarding || pendingMeta.boarding,
        boardingGroup: extra.boardingGroup || pendingMeta.boardingGroup,
        baggageInfo: extra.baggage || pendingMeta.baggageInfo,
        carryOn: extra.carryOn || pendingMeta.carryOn,
        fareClass: extra.fareCode || pendingMeta.fareClass,
        gate: extra.gate || pendingMeta.gate,
        terminal: extra.terminal || pendingMeta.terminal,
        pnr: extra.pnr || pendingMeta.pnr,
        eTicket: extra.eTicket || pendingMeta.eTicket,
        airlineNumericCode: extra.airlineNumericCode || pendingMeta.airlineNumericCode,
        validatingCarrier: extra.validatingCarrier || pendingMeta.validatingCarrier,
        ticketLinkType: extra.ticketLinkType || pendingMeta.ticketLinkType,
        securityScreening: extra.securityScreening || pendingMeta.securityScreening,
      }
      imgStatus.textContent = 'Детали из текста готовы — теперь импортируйте .pkpass, фото/PDF или BCBP.'
      report('Детали из текста сохранены для следующего импорта.', 'ok')
    }

    pkInput.onchange = async () => {
      const file = pkInput.files?.[0]
      pkInput.value = ''
      if (!file) return
      try {
        const parsed = await parsePkPassFile(new Uint8Array(await file.arrayBuffer()))
        const merged = normalizePass({ ...pendingMeta, ...parsed })
        commitPass(merged, 'PKPass добавлен')
      } catch (err) {
        const detail = err?.message === 'size' ? ' (файл слишком большой)'
          : err?.message === 'missing_pass_json' ? ' (в архиве нет pass.json)'
            : err?.message === 'compression' ? ' (неподдерживаемое сжатие ZIP)'
              : err?.message === 'empty_pass' ? ' (не найден номер рейса или маршрут)' : ''
        const msg = 'Не удалось прочитать .pkpass' + detail + '.'
        imgStatus.textContent = msg
        report(msg, 'error')
      }
    }

    parseBtn.onclick = () => {
      const parsed = parseBcbp(bcbpInput.value)
      if (!parsed) {
        const msg = tr('Строка не похожа на IATA BCBP (начинается с M1… / M2…).', 'Not a valid IATA BCBP string (starts with M1… / M2…).')
        imgStatus.textContent = msg
        report(msg, 'error')
        return
      }
      if (!parsed.bcbpComplete) {
        const msg = tr('Строка BCBP неполная или обрезана (не совпадает число сегментов или длина полей). Вставьте оригинал целиком или импортируйте .pkpass.', 'This BCBP string is incomplete or truncated (segment count or field lengths do not match). Paste the full original or import .pkpass.')
        imgStatus.textContent = msg
        report(msg, 'error')
        return
      }
      const pass = normalizePass({ ...pendingMeta, ...parsed, source: 'BCBP', barcodeFormat: 'QR' })
      commitPass(pass, tr('Талон добавлен из BCBP', 'Pass added from BCBP'))
    }

    fileInput.onchange = async () => {
      const file = fileInput.files?.[0]
      fileInput.value = ''
      if (!file) return
      if (/\.pkpass$/i.test(file.name)) {
        try {
          const parsed = await parsePkPassFile(new Uint8Array(await file.arrayBuffer()))
          commitPass(normalizePass({ ...pendingMeta, ...parsed }), 'PKPass добавлен')
        } catch {
          report('Не удалось прочитать .pkpass.', 'error')
        }
        return
      }
      const isPdf = file.type === 'application/pdf' || /\.pdf$/i.test(file.name)
      if (isPdf) {
        try {
          if(file.size>16*1024*1024)throw Error('size')
          const pdfBytes = new Uint8Array(await file.arrayBuffer())
          const {readDocument}=await import('./document-reader.mjs')
          const {text:pdfText,hit:code}=await readDocument(pdfBytes,{scan:async blob=>{
            const result=await decodeBarcodeFromFile(blob).catch(()=>null)
            return result?.rawValue&&parseBcbp(result.rawValue)?result:null
          }}).catch(()=>({text:'',hit:null}))
          const { hints: extra, hasHints } = extractPdfFlightHints(pdfText)
          if(code){
            commitPass(normalizePass({...extra,...pendingMeta,...parseBcbp(code.rawValue),source:'PDF',barcodeFormat:code.format}),tr('Талон распознан из PDF','Pass recognized from PDF'))
            return
          }
          // Fallback: scan embedded JPEG images inside the PDF (zero-dependency, CSP-safe)
          const jpegs = extractEmbeddedJpegsFromPdf(pdfBytes)
          for (const jpeg of jpegs) {
            try {
              const hit = await decodeBarcodeFromFile(new Blob([jpeg], { type: 'image/jpeg' }))
              if (hit?.rawValue) {
                const parsed = parseBcbp(hit.rawValue)
                if (parsed) {
                  commitPass(normalizePass({ ...extra, ...pendingMeta, ...parsed, source: 'PDF', barcodeFormat: hit.format }), `QR распознан внутри PDF (${hit.engine})`)
                  return
                }
              }
            } catch {}
          }
          // Never fabricate a scannable barcode from PDF text extraction — only prefill flight hints.
          if (hasHints) {
            pendingMeta = { ...pendingMeta, ...extra }
            formWrap.open = true
          }
          const msg = hasHints
            ? tr('Графический штрихкод в PDF не найден — данные рейса можно использовать как подсказку, но штрихкод для посадки не создан. Для сканера загрузите .pkpass или скриншот кода.', 'No graphical barcode was found in the PDF — flight details can be used as a hint, but no scannable boarding barcode was created. Upload .pkpass or a barcode screenshot for the gate scanner.')
            : tr('Не удалось распознать QR/BCBP внутри PDF. Загрузите скриншот QR-кода, .pkpass или строку M1….', 'Could not recognize a QR/BCBP barcode in the PDF. Upload a barcode screenshot, .pkpass, or full M1… string.')
          imgStatus.textContent = msg
          report(msg, 'error')
        } catch {
          report('Не удалось прочитать PDF.', 'error')
        }
        return
      }
      imgStatus.textContent = 'Распознаю QR / PDF417 / Aztec…'
      try {
        const hit = await decodeBarcodeFromFile(file)
        if (!hit?.rawValue) {
          const msg = 'На фото не найден QR / PDF417 / Aztec код. Попробуйте более чёткий скриншот, обрезку вокруг кода или .pkpass.'
          imgStatus.textContent = msg
          report(msg, 'error')
          return
        }
        const parsed = parseBcbp(hit.rawValue)
        if (!parsed) {
          const msg = 'Код считан, но это не стандартный IATA BCBP (M1…). Для нестандартного QR используйте .pkpass.'
          imgStatus.textContent = msg
          report(msg, 'error')
          return
        }
        commitPass(normalizePass({ ...pendingMeta, ...parsed, source: 'QR', barcodeFormat: hit.format }), `Талон создан из кода (${hit.engine})`)
      } catch {
        const msg = 'Не удалось распознать код на изображении. Попробуйте .pkpass или вставьте строку BCBP.'
        imgStatus.textContent = msg
        report(msg, 'error')
      }
    }

    if (!passes.length) {
      const empty = el(container, 'div', '', 'emptyTab')
      el(empty, 'h3', 'Пока нет посадочных талонов')
      el(empty, 'p', 'Добавьте талон вручную, вставьте строку IATA BCBP (M1/M2), загрузите .pkpass, PDF или скриншот QR/PDF417.')
      formSum.textContent = 'Добавить первый талон'
    }

    const isLegPast = leg => {
      const m = rows.find(r => samePassNumber(leg, r) && (!leg.from || r.from === leg.from) && (!leg.to || r.to === leg.to) && (!leg.date || wall(r.departure, catalog?.airports?.[r.from]?.[2] || 'UTC').slice(0, 10) === leg.date))
      if (m) {
        const arrMs = m.arr?.actual ? m.arr.time : (m.arr?.time ?? m.arrival)
        const finished = Boolean(m.arr?.actual || /прибыл|приземлился|отмен|arrived|landed|cancel/i.test(m.status || ''))
        if (finished && Number.isFinite(arrMs) && Date.now() - arrMs >= 3600000) return true
        return false
      }
      if (!leg.date) return false
      const depTz = catalog?.airports?.[leg.from]?.[2] || 'UTC'
      const localToday = wall(Date.now(), depTz).slice(0, 10)
      return leg.date < localToday
    }
    const isCompletedPass = p => {
      if (p.archivedAt) return true
      const legs = Array.isArray(p.segments) && p.segments.length ? p.segments : [p]
      return legs.every(isLegPast)
    }
    const activePasses = passes.filter(p => !isCompletedPass(p))
    const archivedPasses = passes.filter(p => isCompletedPass(p))
    const groups = groupPassesByFlight(activePasses).sort((a, b) => String(a.items[0]?.date || '9999').localeCompare(String(b.items[0]?.date || '9999')))
    if (pendingFocusPassId) {
      const targetId = pendingFocusPassId
      pendingFocusPassId = ''
      for (const grp of groups) {
        const idx = grp.items.findIndex(item => item.id === targetId)
        if (idx >= 0) {
          activeGroupKey = grp.key
          activePaxByGroup.set(grp.key, idx)
          selectPanel('passes')
          break
        }
      }
    }
    if (!activeGroupKey || !groups.some(g => g.key === activeGroupKey)) activeGroupKey = groups[0]?.key || ''
    const selectedGroup = groups.find(g => g.key === activeGroupKey) || null
    const rearGroups = groups.filter(g => g.key !== activeGroupKey)
    if (rearGroups.length) {
      const spineBox = el(container, 'div', '', 'walletDeckSpines')
      for (const grp of rearGroups) {
        const rep = grp.items[0]
        const repCode = flightBrandCode(rep.number)
        const repBrand = airlineBrand(rep.number, catalog?.airlines?.[repCode] || '', catalog)
        const btn = el(spineBox, 'button', '', 'walletSpine')
        btn.type = 'button'
        const spineVars = rossiyaLeg(rep.number) ? resolveBrandCssVars(repBrand) : resolveBrandCssVars(repBrand, rep.passBg, rep.passFg)
        if (spineVars) {
          btn.style.setProperty('--brand-bg', spineVars.bg)
          btn.style.setProperty('--brand-primary', spineVars.primary)
          btn.style.setProperty('--brand-fg', spineVars.fg)
          if (spineVars.accent) btn.style.setProperty('--brand-accent', spineVars.accent)
        }
        const spineLeft = el(btn, 'span', '', 'walletSpineLeft')
        const repLogoCode = rossiyaLeg(rep.number) ? 'FV' : String(rep.carrier || repCode || '').trim().toUpperCase()
        const sLogo = createCarrierLogo(repLogoCode, repBrand, catalog, 'walletSpineLogo', spineVars ? spineVars.fg : '')
        if (sLogo) spineLeft.append(sLogo)
        el(spineLeft, 'span', [rep.number, rep.from && rep.to ? `${rep.from} → ${rep.to}` : ''].filter(Boolean).join(' · '))
        if (grp.items.length > 1) el(btn, 'span', `×${grp.items.length}`, 'walletSpineCount')
        else if (rep.date) el(btn, 'small', calendarDate(rep.date))
        btn.onclick = () => {
          activeGroupKey = grp.key
          paint()
          container.querySelector('article.passFace')?.scrollIntoView?.({ behavior: 'smooth', block: 'nearest' })
        }
      }
    }
    const list = el(container, 'div', '', 'passList')
    const displayPasses = selectedGroup ? [selectedGroup.items[Math.min(activePaxByGroup.get(selectedGroup.key) || 0, selectedGroup.items.length - 1)]] : []
    for (const pass of displayPasses) {
      const segIdx = activeSegByPass.get(pass.id) || 0
      const seg = pass.segments?.[segIdx] || null
      const view = seg ? { ...pass, ...seg } : pass
      const matched = rows.find(r => {
        if (!samePassNumber(view, r)) return false
        if (view.from && r.from !== view.from) return false
        if (view.to && r.to !== view.to) return false
        if (view.date) {
          const rDate = wall(r.departure, catalog?.airports?.[r.from]?.[2] || 'UTC').slice(0, 10)
          if (rDate !== view.date) return false
        }
        return true
      })
      const opCode = flightBrandCode(view.number)
      const isRossiya = Boolean(rossiyaLeg(view.number))
      const passLogoCode = isRossiya ? 'FV' : String(view.carrier || opCode || '').trim().toUpperCase()
      const airlineName = flightBrandName(view.number, catalog?.airlines?.[opCode] || catalog?.airlines?.[passLogoCode] || '', lang)
      const brand = airlineBrand(view.number, airlineName, catalog)
      const fromCode = view.from || matched?.from || ''
      const toCode = view.to || matched?.to || ''
      const fromPort = catalog?.airports?.[fromCode]
      const toPort = catalog?.airports?.[toCode]
      const fromCity = cityLabel(catalog,fromCode,lang)
      const toCity = cityLabel(catalog,toCode,lang)
      const depDone = Boolean(matched && (matched.dep?.actual || matched.airborne || /в полёте|вылетел|прибыл|приземлился|in flight|departed|arrived|landed/i.test(matched.status || '')))
      const depMs = matched ? (matched.dep?.time ?? matched.departure) : NaN
      const arrMs = matched ? (matched.arr?.time ?? matched.arrival) : NaN
      const depWallStr = (matched && Number.isFinite(depMs)) ? wall(depMs, fromPort?.[2] || 'UTC') : ''
      const arrWallStr = (matched && Number.isFinite(arrMs)) ? wall(arrMs, toPort?.[2] || 'UTC') : ''
      const depClock = depWallStr ? depWallStr.slice(11, 16) : (view.departureTime || '')
      const arrClock = arrWallStr ? arrWallStr.slice(11, 16) : (view.arrivalTime || '')
      let arrDayMark = ''
      if (depWallStr && arrWallStr) {
        const d0 = Date.parse(depWallStr.slice(0, 10) + 'T00:00:00Z')
        const d1 = Date.parse(arrWallStr.slice(0, 10) + 'T00:00:00Z')
        const diffDays = Math.round((d1 - d0) / 86400000)
        if (diffDays > 0) arrDayMark = `+${diffDays}`
        else if (diffDays < 0) arrDayMark = `${diffDays}`
      }
      const distKm = fromPort && toPort ? haversineKm(fromPort[3], fromPort[4], toPort[3], toPort[4]) : 0
      const isDomestic = Boolean(fromPort?.[6] && toPort?.[6] && fromPort[6] === toPort[6])
      const deadlines = computeBoardingDeadlines({
        flightNumber: view.number || matched?.number || '',
        depCode: fromCode,
        distKm,
        model: matched?.model || '',
        isDomestic,
      })
      const boardingLeadMin = deadlines.boardingStartMin
      const boardingTile = view.boarding || (matched && !depDone && Number.isFinite(depMs)
        ? '≈' + wall(depMs - boardingLeadMin * 60000, fromPort?.[2] || 'UTC').slice(11, 16)
        : '')

      // --- 1. BoardingPassFace (full-bleed brand gradient ticket, 1:1 with Android TicketShape) ---
      const faceVars = isRossiya ? resolveBrandCssVars(brand) : resolveBrandCssVars(brand, pass.passBg, pass.passFg)
      const faceWrap = el(list, 'div', '', 'passFaceShadow')
      const face = el(faceWrap, 'article', '', 'passFace' + (faceVars ? ' branded' : ''))
      const isWizz = /^(W6|W4|W9|5W|WZZ|WMT|WUK|WAZ)$/.test(passLogoCode)
      if (faceVars) {
        face.style.setProperty('--brand-bg', faceVars.bg)
        face.style.setProperty('--brand-primary', faceVars.primary)
        face.style.setProperty('--brand-fg', faceVars.fg)
        face.style.setProperty('--brand-heading', faceVars.heading)
        face.style.setProperty('--brand-badge-fg', faceVars.badgeFg)
        if (faceVars.accent && faceVars.accent.toLowerCase() !== (faceVars.fg || '').toLowerCase()) {
          face.style.setProperty('--brand-accent', faceVars.accent)
          if (!isWizz) {
            face.classList.add('hasAccent')
            const stripeEl = el(face, 'span', '', 'passAccentStripe')
            stripeEl.setAttribute('aria-hidden', 'true')
          }
        }
      }
      // Flagship livery vector patterns (Penpot renders_205 fidelity: BA, AA, EY, AF + aerodynamic speedlines for wordmark carriers)
      const isWordmarkCarrier = Boolean(brand?.wordmark)
      if (faceVars && typeof document !== 'undefined' && typeof document.createElementNS === 'function') {
        const patCode = passLogoCode.slice(0, 2)
        const patMarkup =
          patCode === 'BA'
            ? '<g opacity=".12"><line x1="200" y1="150" x2="380" y2="270" stroke="#fff" stroke-width="18"/><line x1="200" y1="270" x2="380" y2="150" stroke="#fff" stroke-width="18"/><line x1="200" y1="150" x2="380" y2="270" stroke="#EF3340" stroke-width="6"/><line x1="200" y1="270" x2="380" y2="150" stroke="#EF3340" stroke-width="6"/><line x1="200" y1="210" x2="380" y2="210" stroke="#fff" stroke-width="20"/><line x1="290" y1="120" x2="290" y2="300" stroke="#fff" stroke-width="20"/><line x1="200" y1="210" x2="380" y2="210" stroke="#EF3340" stroke-width="8"/><line x1="290" y1="120" x2="290" y2="300" stroke="#EF3340" stroke-width="8"/></g>'
            : patCode === 'AA'
              ? '<g opacity=".18"><line x1="215" y1="300" x2="365" y2="155" stroke="#0078D2" stroke-width="12"/><line x1="236" y1="300" x2="386" y2="155" stroke="#E2E8F0" stroke-width="12"/><line x1="257" y1="300" x2="407" y2="155" stroke="#C8102E" stroke-width="12"/></g>'
              : patCode === 'EY'
                ? '<g opacity=".13"><polygon points="260,175 305,195 275,230" fill="#fff"/><polygon points="305,195 350,175 325,235" fill="#7A4B06"/><polygon points="220,215 265,235 235,275" fill="#7A4B06"/><polygon points="275,230 325,235 295,280" fill="#fff"/></g>'
                : patCode === 'AF'
                  ? '<g opacity=".16"><line x1="235" y1="300" x2="365" y2="165" stroke="#1D52B3" stroke-width="10"/><line x1="253" y1="300" x2="383" y2="165" stroke="#fff" stroke-width="10"/><line x1="271" y1="300" x2="401" y2="165" stroke="#ED1B24" stroke-width="10"/></g>'
                  : isWordmarkCarrier
                    ? '<g opacity=".14" stroke="currentColor" stroke-linecap="round"><line x1="210" y1="278" x2="352" y2="242" stroke-width="3.5"/><line x1="226" y1="260" x2="352" y2="226" stroke-width="2.6"/><line x1="244" y1="242" x2="352" y2="210" stroke-width="1.8"/></g>'
                    : ''
        if (patMarkup) {
          const patSvg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
          patSvg.setAttribute('viewBox', '0 0 360 300')
          patSvg.setAttribute('preserveAspectRatio', 'xMaxYMax slice')
          patSvg.setAttribute('class', 'passLiveryPattern')
          patSvg.setAttribute('aria-hidden', 'true')
          patSvg.innerHTML = patMarkup
          face.append(patSvg)
        }
      }
      // Authentic halftone watermark: real airline logo, large, upright (no rotation), varied placement per airline (skipped for wordmark carriers using speedlines)
      if (faceVars && typeof document !== 'undefined' && !isWordmarkCarrier) {
        const wmEl = !isRossiya && pass.passLogo
          ? Object.assign(document.createElement('img'), { src: pass.passLogo, alt: '', className: 'passWatermarkLogo' })
          : createCarrierLogo(passLogoCode, brand, catalog, 'passWatermarkLogo', faceVars.heading)
        if (wmEl) {
          wmEl.setAttribute('aria-hidden', 'true')
          if (brand?.light) wmEl.classList.add('isLightPass')
          const codeKey = passLogoCode || airlineName || 'XX'
          let hash = 0
          for (let i = 0; i < codeKey.length; i++) hash = (hash * 31 + codeKey.charCodeAt(i)) >>> 0
          wmEl.classList.add('wmPos' + (hash % 4))
          face.append(wmEl)
        }
      }

      const top = el(face, 'div', '', 'passFaceTop')
      const left = el(top, 'div', '', 'passBrandLeft')
      if (!isRossiya && pass.passLogo) {
        const img = document.createElement('img')
        img.src = pass.passLogo
        img.alt = ''
        img.className = 'passPkLogo'
        left.append(img)
      } else {
        const logo = createCarrierLogo(passLogoCode, brand, catalog, 'passPkLogo', faceVars ? faceVars.heading : '')
        if (logo) left.append(logo)
      }
      left.ondblclick = () => {
        const img = left.querySelector('img.passPkLogo')
        if (img) {
          const isTinted = img.classList.contains('logoTintLight') || img.classList.contains('logoTintDark')
          img.classList.remove('logoTintLight', 'logoTintDark', 'logoFramed', 'logoOriginal')
          if (isTinted) {
            img.classList.add('logoOriginal')
          } else {
            const fgHex = faceVars?.heading || faceVars?.fg || '#ffffff'
            img.classList.add(/^#(?:f|e|d|c|b|a|9|8)/i.test(fgHex) ? 'logoTintLight' : 'logoTintDark')
          }
          return
        }
        const svg = left.querySelector('svg.passPkLogo.carrierMark')
        if (svg) svg.classList.toggle('logoInverted')
      }
      el(left, 'strong', airlineName || passLogoCode || t('Посадочный талон', 'Boarding pass'), 'passCarrierName')
      const right = el(top, 'div', '', 'passDate')
      el(right, 'strong', view.number, 'passFlightNum' + (isWizz && faceVars?.accent ? ' isAccentPill' : ''))
      const flightDay = view.date || (matched ? wall(matched.departure, fromPort?.[2] || 'UTC').slice(0, 10) : '')
      const fullDate = calendarDate(flightDay, lang)
      const dateLabel = el(right, 'small', calendarDate(flightDay, lang, { compact: true }) || '—')
      if (fullDate) {
        dateLabel.title = fullDate
        dateLabel.setAttribute('aria-label', fullDate)
      }

      const route = el(face, 'div', '', 'passFaceRoute')
      const depCol = el(route, 'div', '', 'passPortCol')
      if (fromCity) el(depCol, 'small', fromCity)
      el(depCol, 'b', fromCode || '—')
      if (depClock) el(depCol, 'span', depClock, 'passTimeMain')
      if (typeof document.createElementNS === 'function') {
        const ns = 'http://www.w3.org/2000/svg'
        const plane = document.createElementNS(ns, 'svg')
        plane.setAttribute('viewBox', '0 0 24 24')
        plane.setAttribute('width', '22')
        plane.setAttribute('height', '22')
        plane.setAttribute('aria-hidden', 'true')
        plane.setAttribute('class', 'passRouteIcon')
        const p = document.createElementNS(ns, 'path')
        p.setAttribute('fill', 'currentColor')
        p.setAttribute('d', 'M2.5 19h19v2h-19v-2zm19.57-9.36c-.21-.8-1.04-1.28-1.84-1.06L14.92 10l-6.9-6.43-1.93.51 4.14 7.17-4.97 1.33-1.97-1.54-1.45.39 1.82 3.16.77 1.33 1.6-.43 5.31-1.42 4.35-1.16L21 11.49c.81-.23 1.28-1.05 1.07-1.85z')
        plane.append(p)
        route.append(plane)
      } else {
        el(route, 'span', '✈', 'passRouteIcon')
      }
      const arrCol = el(route, 'div', '', 'passPortCol arr')
      if (toCity) el(arrCol, 'small', toCity)
      el(arrCol, 'b', toCode || '—')
      if (arrClock) {
        const arrTimeEl = el(arrCol, 'span', arrClock, 'passTimeSub')
        if (arrDayMark) el(arrTimeEl, 'sup', arrDayMark, 'passDayMark')
      }

      // Geometric ticket cutout spacer (measured dynamically to punch real CSS mask notches)
      let tearNode = null
      if (fromCode || toCode) {
        tearNode = el(face, 'div', '', 'passTearLine')
        const syncNotch = () => {
          if (!tearNode || !face.isConnected) return
          const y = tearNode.offsetTop + tearNode.offsetHeight / 2
          if (y > 0) {
            face.style.setProperty('--notch-y', `${Math.round(y * 2) / 2}px`)
            face.classList.add('hasNotch')
          }
        }
        if (typeof requestAnimationFrame === 'function') requestAnimationFrame(syncNotch)
        else syncNotch()
        if (typeof ResizeObserver === 'function') {
          const ro = new ResizeObserver(syncNotch)
          ro.observe(face)
        }
      }

      const body = el(face, 'div', '', 'passFaceBody')
      // Family ticket switcher (×N passengers on the same flight)
      if (selectedGroup && selectedGroup.items.length > 1) {
        const paxBar = el(body, 'div', '', 'passSegBar passFacePaxBar')
        selectedGroup.items.forEach((fp, i) => {
          const curIdx = Math.min(activePaxByGroup.get(selectedGroup.key) || 0, selectedGroup.items.length - 1)
          const label = fp.passenger ? `${i + 1}: ${passengerLabel(fp.passenger)}` : `${t('Пассажир', 'Passenger')} ${i + 1}`
          const pBtn = el(paxBar, 'button', label, i === curIdx ? 'passFaceChip active' : 'passFaceChip')
          pBtn.type = 'button'
          pBtn.onclick = () => { activePaxByGroup.set(selectedGroup.key, i); paint() }
        })
      } else if (pass.passenger) {
        el(body, 'div', passengerLabel(pass.passenger), 'passFacePax')
      }

      // Contrast badges right under passenger (status, priority, cabin, baggage)
      const faceBadges = [
        view.membershipStatus,
        view.priorityStatus,
        view.fareClass || (view.cabin ? String(view.cabin) : ''),
        view.baggageInfo ? formatBaggageI18n(view.baggageInfo, lang) : '',
      ].filter(Boolean)
      if (faceBadges.length) {
        const fbRow = el(body, 'div', '', 'passFaceBadges')
        for (const lbl of [...new Set(faceBadges)]) el(fbRow, 'span', lbl, 'passFaceBadge')
      }

      // Exactly 5 clean key boarding fields inside the pass (APK parity)
      const confirmedWinSeat = Boolean(view.seat && isConfirmedWindowSeat(view.seat, matched?.model || ''))
      const keyFields = [
        [t('Посадка', 'Boarding'), boardingTile, false],
        [t('Терминал', 'Terminal'), matched?.departureTerminal || view.terminal, false],
        [t('Выход', 'Gate'), matched?.gate || view.gate, false],
        [t('Группа', 'Group'), view.boardingGroup, false],
        [t('Место', 'Seat'), view.seat || '', confirmedWinSeat],
      ].filter(([, v]) => Boolean(v))
      if (keyFields.length) {
        const kfRow = el(body, 'div', '', 'passFaceFields')
        for (const [lbl, val, isWin] of keyFields) {
          const f = el(kfRow, 'div', '', 'passFaceField')
          el(f, 'small', lbl)
          const st = el(f, 'strong', val)
          if (isWin && typeof document.createElementNS === 'function') {
            const ns = 'http://www.w3.org/2000/svg'
            const svg = document.createElementNS(ns, 'svg')
            svg.setAttribute('viewBox', '0 0 24 24')
            svg.setAttribute('class', 'portholeIcon')
            svg.setAttribute('aria-label', t('Иллюминатор', 'Window seat'))
            const p1 = document.createElementNS(ns, 'path')
            p1.setAttribute('d', 'M12 2.5C15.8 2.5 18.5 5.2 18.5 9V15C18.5 18.8 15.8 21.5 12 21.5C8.2 21.5 5.5 18.8 5.5 15V9C5.5 5.2 8.2 2.5 12 2.5Z')
            p1.setAttribute('fill', 'none'); p1.setAttribute('stroke', 'currentColor'); p1.setAttribute('stroke-width', '1.8'); p1.setAttribute('stroke-linecap', 'round'); p1.setAttribute('stroke-linejoin', 'round')
            const p2 = document.createElementNS(ns, 'path')
            p2.setAttribute('d', 'M9.6 6.8H14.4'); p2.setAttribute('fill', 'none'); p2.setAttribute('stroke', 'currentColor'); p2.setAttribute('stroke-width', '1.4'); p2.setAttribute('stroke-linecap', 'round')
            const p3 = document.createElementNS(ns, 'path')
            p3.setAttribute('d', 'M6.8 14.8Q12 12.8 17.2 14.8'); p3.setAttribute('fill', 'none'); p3.setAttribute('stroke', 'currentColor'); p3.setAttribute('stroke-width', '1.4'); p3.setAttribute('stroke-linecap', 'round')
            svg.append(p1, p2, p3)
            st.append(' ', svg)
            el(f, 'span', t('иллюминатор', 'window'), 'seatWindowSub')
          }
        }
      }
      if (view.securityScreening) el(body, 'small', view.securityScreening, 'passFaceSec')

      // Crisp regenerated QR/PDF417/Aztec code INSIDE the colored pass
      if (pass.raw) {
        const qrWrap = el(body, 'div', '', 'passQrFrame')
        qrWrap.title = t('Нажмите, чтобы открыть талон для сканера на весь экран', 'Tap to open full-screen pass for scanner')
        const activeFormat = codeFormat(pass.displayFormat || pass.barcodeFormat)
        const origFormat = codeFormat(pass.barcodeFormat || pass.displayFormat)
        const switchPassFormat = nextFmt => {
          const next = passes.map(p => p.id === pass.id ? { ...p, displayFormat: nextFmt } : p)
          if (savePasses(next)) { passes = next; paint() }
        }
        el(body, 'small', t('Открыть код на весь экран', 'Open code full screen'), 'passQrHint')
        const subHintEl = el(
          body,
          'small',
          `${codeFormatLabel(activeFormat)} · ${t('Дважды нажмите на код для смены формата (QR / PDF417 / Aztec)', 'Double-tap code to switch format (QR / PDF417 / Aztec)')}`,
          'passQrSubHint',
        )
        const mismatchEl = el(body, 'small', '', 'passQrSubHint')
        mismatchEl.hidden = true
        qrWrap.onclick = () => onOpenPassViewer?.(view)
        qrWrap.ondblclick = (ev) => {
          ev.stopPropagation()
          const order = ['qr', 'pdf417', 'aztec']
          const nextFmt = order[(order.indexOf(activeFormat) + 1) % order.length]
          switchPassFormat(nextFmt)
        }
        placeCode(qrWrap, pass.raw, activeFormat, 160, {
          lang,
          encoding: pass.messageEncoding || pass.pkPassEncoding || '',
          onSwitchFormat: switchPassFormat,
          onStatus: (res) => {
            if (res?.actualFormat) {
              subHintEl.textContent = `${codeFormatLabel(res.actualFormat)} · ${t('Дважды нажмите на код для смены формата (QR / PDF417 / Aztec)', 'Double-tap code to switch format (QR / PDF417 / Aztec)')}`
              const mismatch = formatMismatchNotice(res.actualFormat, origFormat, lang)
              mismatchEl.textContent = mismatch
              mismatchEl.hidden = !mismatch
            } else {
              subHintEl.textContent = `${codeFormatLabel(activeFormat)} · ${t('Формат недоступен для этого кода', 'Format unavailable for this payload')}`
              mismatchEl.hidden = true
            }
          },
        })
      }

      // --- 2. Separate clean details card below the pass (1:1 with Android WalletTab) ---
      const card = el(list, 'article', '', 'passDetailsCard')

      // Multi-segment switcher (M2/M3...)
      if (pass.segments?.length > 1) {
        const segBar = el(card, 'div', '', 'passSegBar')
        pass.segments.forEach((s, i) => {
          const btn = el(segBar, 'button', `${i + 1}: ${s.from}→${s.to}`, i === segIdx ? 'segChip active' : 'segChip')
          btn.type = 'button'
          btn.onclick = () => { activeSegByPass.set(pass.id, i); paint() }
        })
      }

      // Top action row: Full-screen + Delete (APK parity)
      const topActs = el(card, 'div', '', 'passDetailsTopActs')
      if (pass.raw) {
        const showBtn = el(topActs, 'button', t('Открыть на весь экран', 'Open full screen'), 'passFullBtn')
        showBtn.type = 'button'
        showBtn.onclick = () => onOpenPassViewer?.(view)
      } else {
        el(topActs, 'small', t('Для показа на сканере импортируйте .pkpass или QR/BCBP.', 'Import .pkpass or QR/BCBP to show on scanner.'), 'muted')
      }
      const delBtn = el(card, 'button', t('Удалить', 'Delete'), 'quiet danger miniBtn')
      delBtn.type = 'button'
      delBtn.onclick = () => {
        if (!confirm(uiFormat(tr('Удалить талон %1$s?','Delete the pass %1$s?'),view.number))) return
        const next = passes.filter(p => p.id !== pass.id)
        if (savePasses(next)) { passes = next; paint() }
      }

      // Clean key-value flight info rows (PassInfoRows parity)
      if (view.gate && matched?.gate && view.gate.toUpperCase() !== matched.gate.toUpperCase()) {
        el(card, 'small', '⚠️ ' + uiFormat(tr('Смена выхода: было %1$s → стало %2$s', 'Gate change: was %1$s → now %2$s', lang), view.gate, matched.gate), 'docLine error')
      }
      const kvRows = []
      if (matched?.status) kvRows.push([t('Статус', 'Status'), matched.status])
      if (matched?.dep?.time && Math.abs(matched.dep.time - matched.departure) >= 60000) {
        kvRows.push([matched.dep.actual ? t('Фактический вылет', 'Actual departure') : t('Новое время вылета', 'Revised departure'), depClock])
      }
      if (matched?.checkIn) kvRows.push([t('Стойки регистрации', 'Check-in desks'), matched.checkIn])
      if (matched?.baggage) kvRows.push([t('Лента багажа', 'Baggage belt'), matched.baggage])
      if (view.arrivalTerminal || matched?.terminal) kvRows.push([t('Терминал прилёта', 'Arrival terminal'), view.arrivalTerminal || matched.terminal])
      if (view.arrivalGate) kvRows.push([t('Выход прилёта', 'Arrival gate'), view.arrivalGate])
      const infoList = el(card, 'div', '', 'passKvList')
      for (const [k, v] of kvRows) {
        const r = el(infoList, 'div', '', 'passKvRow')
        el(r, 'span', k); el(r, 'strong', v)
      }
      if (kvRows.length) el(card, 'hr', '', 'passDivider')
      const bookingKv = el(card, 'div', '', 'passKvList')
      if (view.pnr) { const r = el(bookingKv, 'div', '', 'passKvRow'); el(r, 'span', 'PNR'); el(r, 'strong', view.pnr) }
      if (view.sequence) { const r = el(bookingKv, 'div', '', 'passKvRow'); el(r, 'span', 'SEQ'); el(r, 'strong', view.sequence) }
      { const r = el(bookingKv, 'div', '', 'passKvRow'); el(r, 'span', t('Багаж', 'Baggage')); el(r, 'strong', formatBaggageI18n(view.baggageInfo, lang)) }

      // Fold 1: Weather & Route (MetroFold parity)
      const routeFold = el(card, 'details', '', 'walletDocCheck')
      el(routeFold, 'summary', t('Погода и маршрут', 'Weather & route'))
      const routeSummary = [fromCity && toCity ? `${fromCity} (${fromCode}) → ${toCity} (${toCode})` : `${fromCode} → ${toCode}`, distKm ? `${distKm} ${t('км', 'km')}` : ''].filter(Boolean).join(' · ')
      if (routeSummary) el(routeFold, 'small', routeSummary, 'passHintLine')
      if (matched) {
        if (!depDone && Number.isFinite(depMs) && depMs > Date.now() && depMs - Date.now() <= 86400000) {
          const fmt = tm => wall(tm, fromPort?.[2] || 'UTC').replace(/^(\d+)-(\d+)-(\d+)T/, '$3.$2 ')
          el(routeFold, 'small', `Регистрация до ≈ ${fmt(depMs - deadlines.checkInCloseMin * 60000)} · Начало посадки ≈ ${fmt(depMs - deadlines.boardingStartMin * 60000)} · Выход до ≈ ${fmt(depMs - deadlines.gateCloseMin * 60000)}`, 'passHintLine live')
        }
        if (!depDone && isRuAirportCode(matched.from)) {
          const favt = favtState?.byAirport?.[matched.from]
          if (favt?.state === 'restricted' || favt?.state === 'approval') {
            el(routeFold, 'small', `⚠️ Росавиация · ${matched.from}: ${favt.state === 'approval' ? 'рейсы по согласованию' : 'действуют ограничения'}${favt.text ? ' — ' + String(favt.text).slice(0, 120) : ''}`, 'docLine error')
          }
        }
        const wxSlot = el(routeFold, 'div', '', 'passWxSlot')
        let wxMounted = false
        const mountPassWx = () => {
          if (wxMounted) return
          wxMounted = true
          if (toCode && toPort && typeof document !== 'undefined') {
            renderPassArrivalWeather(wxSlot, {
              fromCode, fromCity, fromPort,
              toCode, toCity, toPort,
              lang,
              onOpenAirport: code => {
                const port = catalog?.airports?.[code]
                if (port) openRichAirportDialog(code, port, favtState, catalog)
              },
            })
          } else {
            const wt = getWeatherText?.(matched)
            if (wt) el(wxSlot, 'small', wt, 'passHintLine')
          }
        }
        routeFold.addEventListener('toggle', () => { if (routeFold.open) mountPassWx() })
      } else if (toCode && toPort && typeof document !== 'undefined') {
        const wxSlot = el(routeFold, 'div', '', 'passWxSlot')
        let wxMounted = false
        routeFold.addEventListener('toggle', () => {
          if (!routeFold.open || wxMounted) return
          wxMounted = true
          renderPassArrivalWeather(wxSlot, {
            fromCode, fromCity, fromPort,
            toCode, toCity, toPort,
            lang,
            onOpenAirport: code => {
              const port = catalog?.airports?.[code]
              if (port) openRichAirportDialog(code, port, favtState, catalog)
            },
          })
        })
      }

      // Fold 2: Fast Track & Lounge access (MetroFold parity)
      const accessFold = el(card, 'details', '', 'walletDocCheck')
      const accSumParts = [pass.fastTrackCode ? 'Fast Track' : '', pass.loungeAccessCode ? (pass.loungeProvider || 'Lounge') : ''].filter(Boolean)
      el(accessFold, 'summary', t('Проходы', 'Access') + (accSumParts.length ? ` · ${accSumParts.join(' · ')}` : ''))
      {
        const accRow = el(accessFold, 'div', '', 'accessBtnRow')
        const revKey = revealedAccessByPass.get(pass.id) || ''
        const ftBtn = el(accRow, 'button', pass.fastTrackCode ? '✓ Fast Track' : '+ Fast Track', 'accessBtn' + (pass.fastTrackCode ? ' active' : ''))
        ftBtn.type = 'button'
        ftBtn.onclick = async () => {
          if (pass.fastTrackCode) {
            revealedAccessByPass.set(pass.id, revKey === 'ft' ? '' : 'ft')
            paint()
          } else {
            const val = await askInlineInput(tr('Код Fast Track (QR)', 'Fast Track code (QR)'), tr('Вставьте строку кода', 'Paste code payload'))
            if (val && val.trim()) {
              const cleaned = val.replace(/[\r\n]+$/, '').slice(0, 2048)
              const nextPasses = passes.map(p => p.id === pass.id ? { ...p, fastTrackCode: cleaned, fastTrackFormat: p.fastTrackFormat || 'QR' } : p)
              const res = savePassesResult(nextPasses)
              if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
              passes = nextPasses; report(tr('Код Fast Track сохранён.', 'Fast Track code saved.'), 'ok'); paint()
            }
          }
        }
        const lgBtn = el(accRow, 'button', pass.loungeAccessCode ? '✓ ' + (pass.loungeProvider || 'Lounge') : '+ Lounge', 'accessBtn' + (pass.loungeAccessCode ? ' active' : ''))
        lgBtn.type = 'button'
        lgBtn.onclick = async () => {
          if (pass.loungeAccessCode) {
            revealedAccessByPass.set(pass.id, revKey === 'lg' ? '' : 'lg')
            paint()
          } else {
            const val = await askInlineInput(tr('Код доступа в бизнес-зал (QR)', 'Lounge access code (QR)'), tr('Вставьте строку кода', 'Paste code payload'))
            if (val && val.trim()) {
              const cleaned = val.replace(/[\r\n]+$/, '').slice(0, 2048)
              const nextPasses = passes.map(p => p.id === pass.id ? { ...p, loungeAccessCode: cleaned, loungeFormat: p.loungeFormat || 'QR', loungeProvider: 'Lounge' } : p)
              const res = savePassesResult(nextPasses)
              if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
              passes = nextPasses; report(tr('Код бизнес-зала сохранён.', 'Lounge code saved.'), 'ok'); paint()
            }
          }
        }
        const activeCode = revKey === 'ft' ? pass.fastTrackCode : revKey === 'lg' ? pass.loungeAccessCode : (pass.fastTrackCode || pass.loungeAccessCode)
        const activeCodeFmt = revKey === 'ft'
          ? (pass.fastTrackFormat || 'QR')
          : revKey === 'lg'
            ? (pass.loungeFormat || 'QR')
            : (pass.fastTrackCode ? (pass.fastTrackFormat || 'QR') : (pass.loungeFormat || 'QR'))
        if (activeCode) {
          const isRevealed = Boolean(revKey)
          const wrap = el(accessFold, 'div', '', 'accessQrBlur' + (isRevealed ? ' revealed' : ''))
          placeCode(wrap, activeCode, activeCodeFmt, 118, { lang })
          el(wrap, 'small', isRevealed ? 'Нажмите, чтобы скрыть' : 'Коснитесь кода, чтобы открыть')
          wrap.onclick = () => {
            revealedAccessByPass.set(pass.id, isRevealed ? '' : (pass.fastTrackCode ? 'ft' : 'lg'))
            paint()
          }
        }
        let savedLounges = []
        try { savedLounges = JSON.parse(localStorage.getItem('skyobs.loungeCards.v1') || '[]') } catch {}
        if (Array.isArray(savedLounges) && savedLounges.length) {
          const lChips = el(accessFold, 'div', '', 'passSegBar')
          for (const lc of savedLounges.slice(0, 4)) {
            const val = lc?.rawValue || lc?.payload
            if (!val) continue
            const active = pass.loungeAccessCode === val
            const ch = el(lChips, 'button', (active ? '✓ ' : '') + (lc.service || 'Lounge'), active ? 'segChip active' : 'segChip')
            ch.type = 'button'
            ch.onclick = () => {
              const nextPasses = passes.map(p => p.id === pass.id ? { ...p, loungeAccessCode: val, loungeFormat: canonicalBarcodeFormat(lc.format), loungeProvider: lc.service || 'Lounge' } : p)
              const res = savePassesResult(nextPasses)
              if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
              passes = nextPasses; paint()
            }
          }
        }
      }

      // Fold 3: Extra details (BCBP / ticket / codeshare / sun side / backFields)
      const extraFold = el(card, 'details', '', 'walletDocCheck')
      el(extraFold, 'summary', t('Доп. детали', 'Extra details'))
      const badges = []
      if (view.validatingCarrier || view.airlineNumericCode) {
        const codeshare = airlineName && view.validatingCarrier && !airlineName.toLowerCase().includes(view.validatingCarrier.toLowerCase().slice(0, 4))
        badges.push(['info', `Билет: ${view.airlineNumericCode || '—'} ${view.validatingCarrier || ''}${codeshare ? ' · кодшер' : ''}`.trim()])
      }
      if (view.eTicket) badges.push(['info', 'e-ticket ' + view.eTicket])
      if (view.carryOn) badges.push(['info', `${t('Ручн. кладь', 'Carry-on')}: ${view.carryOn}`])
      if (view.docCheckStatus) badges.push(['info', 'DOC ' + view.docCheckStatus])
      if (view.ticketLinkType === 'self_transfer') badges.push(['error', '⚠️ Самостоятельная пересадка (self-transfer)'])
      else if (view.ticketLinkType === 'single') badges.push(['ok', '✓ Единый билет'])
      if (badges.length) {
        const bRow = el(extraFold, 'div', '', 'passBadgeRow')
        for (const [kind, label] of badges) el(bRow, 'span', label, 'passMiniBadge ' + kind)
      }
      const seatInfo = describeSeat(view.seat, fromPort, toPort, matched?.dep?.time ?? matched?.departure ?? 0, matched?.model || '', matched?.registration || '', lang)
      if (seatInfo) el(extraFold, 'small', `${t('Место', 'Seat')} ${view.seat}: ${seatInfo.label}`, 'passHintLine')
      if (view.docCheckStatus) {
        el(extraFold, 'small', t('Документы', 'Documents') + ': ' + localizedBcbpLabel(bcbpDocCheckStatusRu, view.docCheckStatus, lang), view.docCheckStatus === '1' ? 'docLine warn' : 'passHintLine')
      }
      const bcbpMeta = [
        view.passengerStatus && (t('Статус', 'Status') + ': ' + localizedBcbpLabel(bcbpPassengerStatusRu, view.passengerStatus, lang)),
        view.passengerDescription && (t('Пассажир', 'Passenger') + ': ' + localizedBcbpLabel(bcbpPassengerDescriptionRu, view.passengerDescription, lang)),
        view.checkInSource && (t('Регистрация', 'Check-in') + ': ' + localizedBcbpLabel(bcbpSourceRu, view.checkInSource, lang)),
        view.issueSource && (t('Оформлен', 'Issued') + ': ' + localizedBcbpLabel(bcbpSourceRu, view.issueSource, lang)),
        view.docType && (t('Документ', 'Document') + ': ' + localizedBcbpLabel(bcbpDocTypeRu, view.docType, lang)),
      ].filter(Boolean)
      for (const m of bcbpMeta) el(extraFold, 'small', m, 'passHintLine')
      if (pass.backFields?.length) {
        for (const f of pass.backFields) {
          const row = el(extraFold, 'p', '', 'backFieldLine')
          if (f.label) el(row, 'strong', f.label + ': ')
          row.append(document.createTextNode(f.value))
        }
      }

      // Baggage & LP10 tags fold (local-only, auto-decodes IATA 10-digit tag numbers)
      {
        const allBags = loadBaggageItems()
        const passBags = allBags.filter(b => b.passId === pass.id)
        const totalKg = totalBaggageWeightKg(passBags)
        const bagFold = el(card, 'details', '', 'walletDocCheck')
        const bagText = value => translateText(value, lang)
        const weightText = value => value.toLocaleString(intlLocale(lang), { maximumFractionDigits: 1 }) + ' ' + t('кг', 'kg')
        const tagText = value => t('Бирка', 'Tag') + ' ' + value
        const carrierText = decoded => decoded.airlineName || t('код', 'code') + ' ' + decoded.airlineCode
        const bagSumParts = [t('Багаж и бирки', 'Baggage & tags')]
        if (passBags.length) bagSumParts.push(passBags.length + ' ' + t('шт.', 'pcs'))
        if (totalKg > 0) bagSumParts.push(weightText(totalKg))
        el(bagFold, 'summary', bagSumParts.join(' · '))
        el(bagFold, 'small', t('Норма по талону:', 'Pass allowance:') + ' ' + formatBaggageI18n(view.baggageInfo, lang), 'passHintLine')
        if (matched?.baggage) el(bagFold, 'small', t('Лента выдачи', 'Baggage belt') + ': ' + matched.baggage, 'passHintLine live')
        const rulesUrl = baggageRulesFor(view.number || matched?.number || '')
        if (rulesUrl) {
          const a = el(bagFold, 'a', `${t('Правила багажа', 'Baggage rules')} · ${(view.number || matched?.number || '').slice(0, 2).toUpperCase()}`, 'miniBtn')
          a.href = rulesUrl; a.target = '_blank'; a.rel = 'noopener noreferrer'
        }
        const statusLabels = Object.fromEntries(BAGGAGE_STATUSES)
        const kindLabels = Object.fromEntries(BAGGAGE_KINDS)
        for (const bag of passBags) {
          const row = el(bagFold, 'div', '', 'docRow')
          const decoded = parseBagTag(bag.tagNumber)
          const title = bag.label || bagText(bag.kind === 'cabin' ? 'Ручная кладь' : bag.kind === 'special' ? 'Спецбагаж' : 'Чемодан')
          const details = [title, bagText(kindLabels[bag.kind] || '')]
          if (bag.weightKg) details.push(weightText(bag.weightKg))
          el(row, 'strong', details.filter(Boolean).join(' · '))
          if (decoded) {
            el(row, 'small', [tagText(decoded.formattedPlate), carrierText(decoded)].join(' · '), 'passHintLine')
          } else if (bag.tagNumber) {
            el(row, 'small', tagText(bag.tagNumber), 'passHintLine')
          }
          if (bag.notes) el(row, 'small', bag.notes, 'passHintLine')
          const acts = el(row, 'div', '', 'walletActions')
          const stBtn = el(acts, 'button', bagText(statusLabels[bag.status] || bag.status), 'docChip' + (bag.status === 'received' ? ' active' : ''))
          stBtn.type = 'button'
          stBtn.onclick = () => {
            const nextList = loadBaggageItems().map(x => x.id === bag.id ? { ...x, status: nextBaggageStatus(x.status), updatedAt: Date.now() } : x)
            const res = saveBaggageItemsResult(nextList)
            if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
            renderWalletView(container, { getCatalog, getRows, getFavtState, getWeatherText, visaEnabled, onNotice, onOpenPassViewer, onPassAdded, onTrackPass })
          }
          const delBtn = el(acts, 'button', t('Удалить', 'Delete'), 'quiet miniBtn')
          delBtn.type = 'button'
          delBtn.onclick = () => {
            const res = saveBaggageItemsResult(loadBaggageItems().filter(x => x.id !== bag.id))
            if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
            renderWalletView(container, { getCatalog, getRows, getFavtState, getWeatherText, visaEnabled, onNotice, onOpenPassViewer, onPassAdded, onTrackPass })
          }
        }
        const addForm = el(bagFold, 'details', '', 'walletTextFold')
        el(addForm, 'summary', bagText('+ Добавить чемодан / бирку'))
        const lblIn = el(addForm, 'input'); lblIn.placeholder = bagText('Описание (например, чёрный Samsonite)'); lblIn.maxLength = 80
        const tagIn = el(addForm, 'input'); tagIn.placeholder = bagText('Номер бирки (10 цифр, напр. 0235123456)'); tagIn.maxLength = 24
        const wtIn = el(addForm, 'input'); wtIn.placeholder = bagText('Вес, кг'); wtIn.type = 'number'; wtIn.step = '0.1'; wtIn.min = '0'; wtIn.max = '200'
        const noteIn = el(addForm, 'input'); noteIn.placeholder = bagText('Заметка (хрупкое, self-transfer...)'); noteIn.maxLength = 180
        const tagHint = el(addForm, 'small', '', 'passHintLine')
        tagIn.oninput = () => {
          const p = parseBagTag(tagIn.value)
          tagHint.textContent = p
            ? t('Распознано', 'Recognised') + ': ' + [p.formattedPlate, carrierText(p)].join(' · ')
            : (tagIn.value.trim() ? bagText('Ожидается 9–10 цифр IATA') : '')
        }
        const kindSel = el(addForm, 'select')
        for (const [k, v] of BAGGAGE_KINDS) { const o = el(kindSel, 'option', bagText(v)); o.value = k }
        const saveBagBtn = el(addForm, 'button', bagText('Сохранить багаж'), 'primary miniBtn')
        saveBagBtn.type = 'button'
        saveBagBtn.onclick = () => {
          const id = 'b_' + Date.now().toString(36) + '_' + Math.random().toString(36).slice(2, 6)
          const list = loadBaggageItems()
          list.unshift({
            id, passId: pass.id, kind: kindSel.value, status: 'dropped',
            label: lblIn.value, tagNumber: tagIn.value,
            weightKg: wtIn.value ? Number(wtIn.value) : null,
            notes: noteIn.value, updatedAt: Date.now(),
          })
          const res = saveBaggageItemsResult(list)
          if (!res.ok) { report(storageErrorMessage(res.reason, lang), 'error'); return }
          onNotice?.('Багаж сохранён локально')
          renderWalletView(container, { getCatalog, getRows, getFavtState, getWeatherText, visaEnabled, onNotice, onOpenPassViewer, onPassAdded, onTrackPass })
        }
      }

      // PKPass backFields fold
      if (pass.backFields?.length) {
        const bf = el(card, 'details', '', 'walletDocCheck')
        el(bf, 'summary', `Данные билета (${pass.backFields.length})`)
        for (const f of pass.backFields) {
          const row = el(bf, 'p', '', 'backFieldLine')
          if (f.label) el(row, 'strong', f.label + ': ')
          row.append(document.createTextNode(f.value))
        }
      }

      // Documents & MRZ verification + self-transfer warning right on card (hidden when visa module is OFF)
      if (visaEnabled && visaAvailable()) {
        const destCode = view.to || matched?.to || ''
        const destCountry = catalog?.airports?.[destCode]?.[6] || ''
        const docFold = el(card, 'details', '', 'walletDocCheck')
        el(docFold, 'summary', 'Проверить паспорт / визу (MRZ)')
        if (view.ticketLinkType === 'self_transfer') {
          el(docFold, 'p', '⚠️ Указана самостоятельная пересадка (self-transfer): на стыковке почти всегда нужен выход через границу и виза транзитной страны!', 'docLine error')
        }
        el(docFold, 'p', '🔒 Считывание нужно только для удобства ввода: оно просто смотрит цифры в нижней строчке для сверки с талоном. Данные не сохраняются и никуда не отправляются.', 'privacyNote')
        const mrzArea = document.createElement('textarea')
        mrzArea.rows = 3
        mrzArea.placeholder = 'P<RUSIVANOV<<IVAN<<<<<<<<<<<<<<<<<<<<<<<<<<<\n5123456789RUS8501015M3201019<<<<<<<<<<<<<<04'
        mrzArea.className = 'mrzInput'
        docFold.append(mrzArea)
        const docRow = el(docFold, 'div', '', 'actions')
        const checkBtn = el(docRow, 'button', 'Проверить документ', 'quiet')
        checkBtn.type = 'button'
        const docOut = el(docFold, 'div', '', 'docResult')
        checkBtn.onclick = () => {
          docOut.replaceChildren()
          const mrz = parseMrz(mrzArea.value)
          if (!mrz) {
            el(docOut, 'p', 'MRZ не распознана или не сошлась контрольная сумма (7-3-1). Вставьте 2–3 строки из нижней части паспорта/визы.', 'docLine error')
            return
          }
          if (mrz.nationalityIso2 !== 'RU') {
            el(docOut, 'p', visaScope().citizens+'. '+visaScope().notice, 'docLine warn')
            return
          }
          const check = verifyDocumentAgainstPass(mrz, view, destCountry, loadDocsProfile())
          el(docOut, 'strong', `${mrz.format} · ${mrz.fullName} · ${mrz.nationality} · №${mrz.number}`)
          el(docOut, 'p', check.name.label, 'docLine ' + check.name.status)
          el(docOut, 'p', check.expiry.label, 'docLine ' + check.expiry.status)
          const visaCls = check.visa.level === 'ok' ? 'ok' : check.visa.level === 'evisa' ? 'warn' : check.visa.level === 'warn' ? 'error' : 'unknown'
          el(docOut, 'p', visaScope().citizens+' · '+`Въезд (${mrz.nationalityIso2 || mrz.nationality} → ${destCountry || '—'}): ${check.visa.text}`, 'docLine ' + visaCls)
          if (check.visa.caution) el(docOut, 'p', check.visa.caution, 'docLine warn')
          const iata = el(docOut, 'a', 'Официальная проверка IATA Travel Centre ↗', 'fidsOfficial')
          iata.href = check.iataUrl || IATA_TIMATIC_URL; iata.target = '_blank'; iata.rel = 'noreferrer'
        }
      }

      // Compact source / format footer line + track button (APK parity)
      const fmtRow = el(card, 'div', '', 'passFmtRow')
      const origFmt = String(pass.barcodeFormat || 'qr').toUpperCase()
      const curFmt = String(pass.displayFormat || pass.barcodeFormat || 'qr').toUpperCase()
      el(fmtRow, 'small', `${pass.source || 'BCBP'} · ${origFmt}`, 'muted')
      el(fmtRow, 'strong', curFmt)

      const foot = el(card, 'div', '', 'actions passActions')
      if (!matched && view.from && view.to && view.date && view.number !== '—' && onTrackPass) {
        const trBtn = el(foot, 'button', t('Отслеживать рейс', 'Track flight'), '')
        trBtn.type = 'button'
        trBtn.onclick = () => { onTrackPass(view); paint() }
      }
      const archBtn = el(foot, 'button', t('В архив', 'Archive'), 'quiet')
      foot.append(delBtn)
      archBtn.type = 'button'
      archBtn.onclick = () => {
        const next = passes.map(p => p.id === pass.id ? { ...p, archivedAt: Date.now() } : p)
        if (savePasses(next)) { passes = next; paint() }
      }
    }

    if (archivedPasses.length) {
      const archFold = el(container, 'details', '', 'walletTextFold')
      el(archFold, 'summary', tr(`Архив талонов (${archivedPasses.length})`, `Boarding pass archive (${archivedPasses.length})`))
      const visaBtn = el(archFold, 'button', tr('Собрать PDF для визы', 'Export Visa PDF'), 'quiet miniBtn')
      visaBtn.type = 'button'
      visaBtn.style.margin = '6px 0'
      visaBtn.onclick = () => openVisaPdfDialog(archivedPasses)

      const GUEST_KEY = STORAGE_KEYS.GUEST_PASSES
      const loadGuests = () => { try { const r = JSON.parse(localStorage.getItem(GUEST_KEY) || '[]'); return new Set(Array.isArray(r) ? r : []) } catch { return new Set() } }
      const saveGuests = (set) => {
        const res = writeLocalItem(GUEST_KEY, JSON.stringify([...set]))
        if (!res.ok) report(storageErrorMessage(res.reason, lang), 'error')
        return res.ok
      }
      const guestSet = loadGuests()
      const sortedArch = [...archivedPasses].sort((a, b) => String(b.date || '').localeCompare(String(a.date || '')))
      const byYear = new Map()
      for (const ap of sortedArch) {
        const y = /^\d{4}/.test(String(ap.date || '')) ? String(ap.date).slice(0, 4) : ''
        if (!byYear.has(y)) byYear.set(y, [])
        byYear.get(y).push(ap)
      }
      for (const [year, list] of byYear.entries()) {
        el(archFold, 'div', year || tr('Без даты', 'No date'), 'archiveYearHeading')
        const archList = el(archFold, 'div', '', 'passList')
        for (const ap of list) {
          const ac = el(archList, 'article', '', 'passCard archivePassCard')
          const fp = catalog?.airports?.[ap.from]
          const tp = catalog?.airports?.[ap.to]
          const fCity = cityLabel(catalog,ap.from,lang)
          const tCity = cityLabel(catalog,ap.to,lang)
          const routeCities = [ap.from ? (fCity ? `${fCity} (${ap.from})` : ap.from) : '', ap.to ? (tCity ? `${tCity} (${ap.to})` : ap.to) : ''].filter(Boolean).join(' → ')
          el(ac, 'strong', [ap.number, ap.date ? calendarDate(ap.date) : ''].filter(Boolean).join(' · '))
          if (routeCities) el(ac, 'div', routeCities, 'archiveRouteLine')
          if (ap.passenger) el(ac, 'small', passengerLabel(ap.passenger), 'muted')
          const aFoot = el(ac, 'div', '', 'actions')
          const isG = guestSet.has(ap.id)
          const gBtn = el(aFoot, 'button', isG ? tr('Чужой талон ✓', 'Guest pass ✓') : tr('Пометить как чужой', 'Mark as guest'), 'quiet')
          gBtn.type = 'button'
          gBtn.onclick = () => {
            const next = loadGuests()
            if (next.has(ap.id)) next.delete(ap.id)
            else next.add(ap.id)
            if (saveGuests(next)) paint()
          }
          const restBtn = el(aFoot, 'button', 'Вернуть в кошелёк', 'quiet')
          restBtn.type = 'button'
          restBtn.onclick = () => {
            const next = passes.map(p => p.id === ap.id ? { ...p, archivedAt: 0 } : p)
            if (savePasses(next)) { passes = next; paint() }
          }
          const rmBtn = el(aFoot, 'button', 'Удалить', 'quiet danger')
          rmBtn.type = 'button'
          rmBtn.onclick = () => {
            const next = passes.filter(p => p.id !== ap.id)
            if (savePasses(next)) { passes = next; paint() }
          }
        }
      }
    }

    function openVisaPdfDialog(list) {
      const sorted = [...list].sort((a, b) => String(b.date || '').localeCompare(String(a.date || '')))
      const years = [...new Set(sorted.map(p => /^\d{4}/.test(String(p.date || '')) ? String(p.date).slice(0, 4) : '').filter(Boolean))].sort().reverse()
      let selectedYear = ''
      const excluded = new Set()
      try {
        const g = JSON.parse(localStorage.getItem('skyobs.guestPasses.v1') || '[]')
        if (Array.isArray(g)) for (const id of g) excluded.add(id)
      } catch {}

      const dlg = document.createElement('dialog')
      dlg.className = 'visaPdfDialog'
      const bar = el(dlg, 'div', '', 'bar keyTitle')
      el(bar, 'h3', tr('PDF для визы', 'Visa PDF export'))
      const xBtn = el(bar, 'button', '×', 'quiet')
      xBtn.type = 'button'
      xBtn.setAttribute('aria-label', tr('Закрыть', 'Close'))
      xBtn.onclick = () => dlg.close()
      el(dlg, 'p', tr('Выберите период и талоны. PDF формируется локально через печать браузера и никуда не отправляется.', 'Choose a period and passes. The PDF is created locally via browser print and never uploaded.'), 'muted')

      const chipsHost = el(dlg, 'div', '', 'visaPdfChips')
      const listHost = el(dlg, 'div', '', 'visaPdfList')
      const saveBtn = el(dlg, 'button', '', '')
      saveBtn.type = 'button'

      const getVisible = () => selectedYear ? sorted.filter(p => String(p.date || '').startsWith(selectedYear)) : sorted
      const paintDlg = () => {
        chipsHost.replaceChildren()
        const mkChip = (val, label) => {
          const b = el(chipsHost, 'button', label, 'sourceChip' + (selectedYear === val ? ' is-active' : ''))
          b.type = 'button'
          b.onclick = () => { selectedYear = val; paintDlg() }
        }
        mkChip('', tr(`Все (${sorted.length})`, `All (${sorted.length})`))
        for (const y of years) mkChip(y, `${y} (${sorted.filter(p => String(p.date || '').startsWith(y)).length})`)

        listHost.replaceChildren()
        const vis = getVisible()
        for (const p of vis) {
          const row = el(listHost, 'label', '', 'visaPdfItem')
          const cb = document.createElement('input')
          cb.type = 'checkbox'
          cb.checked = !excluded.has(p.id)
          cb.onchange = () => {
            if (cb.checked) excluded.delete(p.id)
            else excluded.add(p.id)
            const n = getVisible().filter(x => !excluded.has(x.id)).length
            saveBtn.disabled = n === 0
            saveBtn.textContent = tr(`Печать / PDF (${n})`, `Print / PDF (${n})`)
          }
          row.append(cb)
          const txt = el(row, 'span', [p.from && p.to ? `${p.from} → ${p.to}` : '—', p.number, calendarDate(p.date)].filter(Boolean).join(' · '))
          void txt
        }
        const n = vis.filter(x => !excluded.has(x.id)).length
        saveBtn.disabled = n === 0
        saveBtn.textContent = tr(`Печать / PDF (${n})`, `Print / PDF (${n})`)
      }

      saveBtn.onclick = () => {
        const chosen = getVisible().filter(x => !excluded.has(x.id)).sort((a, b) => String(a.date || '').localeCompare(String(b.date || '')))
        if (!chosen.length) return
        dlg.close()
        let printHost = document.getElementById('visaPrintArea')
        if (!printHost) {
          printHost = document.createElement('div')
          printHost.id = 'visaPrintArea'
          document.body.append(printHost)
        }
        printHost.replaceChildren()
        const head = el(printHost, 'div', '', 'vpHead')
        el(head, 'h1', tr('SkyObs · Архив посадочных талонов', 'SkyObs · Boarding Pass Archive'))
        el(head, 'p', tr(`Перелётов: ${chosen.length} · Сформировано: ${new Date().toLocaleDateString('ru-RU')} · Локальный экспорт`, `Flights: ${chosen.length} · Generated: ${new Date().toLocaleDateString(intlLocale())} · Local offline export`))
        for (const p of chosen) {
          const card = el(printHost, 'div', '', 'vpCard')
          const left = el(card, 'div', '')
          el(left, 'div', p.from && p.to ? `${p.from} → ${p.to}` : '—', 'vpRoute')
          const grid = el(left, 'div', '', 'vpGrid')
          const addCell = (lbl, val) => {
            const c = el(grid, 'div', '')
            el(c, 'small', lbl)
            el(c, 'strong', String(val || '—'))
          }
          addCell(tr('Рейс', 'Flight'), p.number)
          addCell(tr('Дата', 'Date'), p.date)
          addCell(tr('Пассажир', 'Passenger'), passengerLabel(p.passenger))
          addCell('PNR', p.pnr)
          addCell(tr('Место', 'Seat'), p.seat)
          addCell(tr('Рег.', 'Seq'), p.seq)
          const right = el(card, 'div', '', 'vpBarcode')
          const pFmt = p.displayFormat || p.barcodeFormat || 'QR'
          if (p.raw) {
            try { placeCode(right, p.raw, pFmt, 110, { lang, encoding: p.messageEncoding || p.pkPassEncoding || '' }) } catch {}
          }
          el(right, 'small', codeFormatLabel(pFmt))
        }
        window.print()
      }

      const actions = el(dlg, 'div', '', 'actions')
      const cancelBtn = el(actions, 'button', tr('Отмена', 'Cancel'), 'quiet')
      cancelBtn.type = 'button'
      cancelBtn.onclick = () => dlg.close()
      actions.prepend(saveBtn)
      dlg.onclose = () => dlg.remove()
      document.body.append(dlg)
      paintDlg()
      dlg.showModal()
    }

    // Persistent local tickets & bookings (PNR, e-ticket number, baggage/fare, optional price)
    const TICKETS_KEY = STORAGE_KEYS.TICKETS
    const loadTickets = () => { try { const r = JSON.parse(localStorage.getItem(TICKETS_KEY) || '[]'); return Array.isArray(r) ? r : [] } catch { return [] } }
    const saveTickets = arr => {
      const res = writeLocalItem(TICKETS_KEY, JSON.stringify(arr))
      if (!res.ok) report(storageErrorMessage(res.reason, lang), 'error')
      return res.ok
    }
    const tickets = loadTickets()
    // Keep the next pass above the fold. The header action opens the same import form.
    if (selectedGroup && !formWrap.open) list.after(formWrap)
    formWrap.addEventListener('toggle',()=>{
      if(!formWrap.open && selectedGroup)list.after(formWrap)
    })
    const tkWrap = el(container, 'section', '', 'walletTravelSection')
    tkWrap.id = 'ticketsSection'
    el(tkWrap, 'h2', t('Авиабилеты', 'Flight tickets'))
    el(tkWrap, 'small', tr('PNR, номер электронного билета, багаж и цена · хранятся локально.', 'PNR, e-ticket number, baggage and price · stored locally.'), 'muted')
    const tkFold = el(tkWrap, 'details', '', 'walletTextFold')
    tkFold.id = 'ticketsAddFold'
    const alternatives=el(formWrap,'div','','actions walletImportChoices')
    const jump=(label,getFold)=>{
      const button=el(alternatives,'button',label,'quiet')
      button.type='button'
      button.onclick=()=>{
        selectPanel('cards')
        const fold=getFold()
        fold.open=true
        fold.scrollIntoView({block:'start'})
        fold.querySelector('textarea,input,select')?.focus({preventScroll:true})
      }
    }
    jump(t('Авиабилеты', 'Flight tickets'), () => tkFold)
    jump(tr('Бизнес-зал','Lounge'),()=>lgFold)
    jump(t('Другие билеты и брони', 'Other tickets and bookings'), () => openTravelForm('transit'))
    jump(t('Карта или полис', 'Card or policy'), () => openTravelForm('loyalty'))
    el(tkFold, 'summary', t('Добавить авиабилет', 'Add flight ticket'))
    const tkForm = el(tkFold, 'div', '', 'walletBcbp')
    const mkInput = (ph) => { const i = document.createElement('input'); i.type = 'text'; i.placeholder = ph; return i }
    const tkRaw = document.createElement('textarea')
    tkRaw.rows = 6
    tkRaw.style.cssText='width:100%;min-height:9rem;resize:vertical;box-sizing:border-box;font:inherit;padding:12px'
    tkRaw.placeholder = tr('Вставьте текст подтверждения брони (PNR, билет, маршрут, цена)…', 'Paste booking confirmation text (PNR, e-ticket, route, price)…')
    const tkPdfRow = el(tkForm, 'div', '', 'actions')
    const { input: tkPdfIn } = makeFileTriggerButton(
      tkPdfRow,
      tr('Фото или PDF брони', 'Booking photo or PDF'),
      'application/pdf,.pdf,image/*',
      'quiet fileBtn',
    )
    const tkParseBtn = el(tkPdfRow, 'button', tr('Распознать текст брони', 'Parse booking text'), 'quiet')
    tkParseBtn.type = 'button'
    const tkPnr = mkInput(tr('PNR / код брони · ABC123', 'PNR / booking code · ABC123'))
    const tkNo = mkInput(tr('Номер эл. билета (13 цифр)', 'E-ticket number (13 digits)'))
    const tkRoute = mkInput(tr('Маршрут или поездка · SVO → FCO', 'Route or trip · SVO → FCO'))
    const tkFlight = mkInput(tr('Номер рейса · SU2404 (необязательно)', 'Flight number · SU2404 (optional)'))
    const tkDate = document.createElement('input'); tkDate.type = 'date'; tkDate.setAttribute('aria-label', tr('Дата вылета', 'Departure date'))
    const tkTime = document.createElement('input'); tkTime.type = 'time'; tkTime.setAttribute('aria-label', tr('Время вылета', 'Departure time'))
    const tkVendor = mkInput(tr('Авиакомпания или агентство', 'Airline or agency'))
    const tkBag = mkInput(tr('Тариф и багаж', 'Fare & baggage'))
    const tkPrice = mkInput(tr('Цена и валюта (необязательно)', 'Price & currency (optional)'))
    const tkTrackLbl = document.createElement('label')
    tkTrackLbl.className = 'tkTrackCheck'
    const tkTrackBox = document.createElement('input'); tkTrackBox.type = 'checkbox'; tkTrackBox.checked = true
    tkTrackLbl.append(tkTrackBox, ' ', tr('Также добавить рейс в «Рейсы» (если указаны номер, маршрут и дата)', 'Also add flight to Flights (when flight, route and date are set)'))
    const tkTrackHint = el(tkForm, 'small', tr('Без номера рейса, маршрута (IATA) и даты сохранится только билет в Кошельке.', 'Without flight number, IATA route and date, only the ticket will be saved to Wallet.'), 'muted')
    const keyInputs = [
      [tkPnr, tr('PNR', 'PNR')],
      [tkNo, tr('билет', 'e-ticket')],
      [tkRoute, tr('маршрут', 'route')],
      [tkFlight, tr('рейс', 'flight')],
      [tkDate, tr('дата', 'date')],
      [tkBag, tr('багаж', 'baggage')],
    ]
    for (const [inp] of keyInputs) {
      inp.addEventListener('input', () => inp.classList.remove('fieldUnparsed'))
    }
    const parseTicketText = txt => {
      const p = parseBookingConfirmation(txt)
      if (p.pnr) tkPnr.value = p.pnr
      if (p.ticketNumber) tkNo.value = p.ticketNumber
      if (p.route) tkRoute.value = p.route
      if (p.flightNumber) tkFlight.value = p.flightNumber
      if (p.date && !tkDate.value) tkDate.value = p.date
      if (p.time && !tkTime.value) tkTime.value = p.time
      if (p.baggageFare) tkBag.value = p.baggageFare
      if (p.price) tkPrice.value = p.price
      const missing = []
      for (const [inp, label] of keyInputs) {
        const empty = !inp.value.trim()
        inp.classList.toggle('fieldUnparsed', empty)
        if (empty) missing.push(label)
      }
      if (p.hasAny) {
        report(
          missing.length
            ? tr('Часть полей заполнена. Не найдены: ', 'Partially filled. Not found: ') + missing.join(', ')
            : tr('Все основные поля заполнены. Проверьте перед сохранением.', 'All key fields filled. Review before saving.'),
          missing.length ? 'warn' : 'ok',
        )
      } else {
        report(tr('Не удалось распознать PNR, билет или маршрут — заполните подсвеченные поля вручную.', 'Could not detect PNR, ticket or route — fill highlighted fields manually.'), 'warn')
      }
    }
    tkParseBtn.onclick = () => { const txt = tkRaw.value.trim(); if (txt) parseTicketText(txt) }
    tkPdfIn.onchange = async () => {
      const f = tkPdfIn.files?.[0]; tkPdfIn.value = ''
      if (!f) return
      try {
        tkPdfIn.disabled=true
        tkParseBtn.disabled=true
        tkBtn.disabled=true
        tkRaw.readOnly=true
        tkParseBtn.textContent=tr('Распознаю на устройстве…','Reading on device…')
        const {readBooking}=await import('./document-reader.mjs')
        const pdfText=await readBooking(f)
        if (!pdfText || !pdfText.trim()) {
          report(tr('Текст в файле не найден — попробуйте скопировать текст письма вручную.', 'No text found in file — try pasting confirmation text manually.'), 'warn')
          return
        }
        tkRaw.value = pdfText.slice(0, 4000)
        parseTicketText(pdfText)
      } catch {
        report(tr('Не удалось прочитать файл. Попробуйте фото или PDF до 16 МБ.', 'Could not read the file. Try a photo or PDF up to 16 MB.'), 'error')
      } finally {
        tkPdfIn.disabled=false
        tkParseBtn.disabled=false
        tkBtn.disabled=false
        tkRaw.readOnly=false
        tkParseBtn.textContent=tr('Распознать текст брони','Parse booking text')
      }
    }
    const tkBtn = el(tkForm, 'button', t('Сохранить авиабилет', 'Save flight ticket'), ''); tkBtn.type = 'button'
    tkBtn.onclick = () => {
      if (!tkPnr.value.trim() && !tkNo.value.trim() && !tkRoute.value.trim() && !tkFlight.value.trim()) return
      const flNum = tkFlight.value.trim().toUpperCase().slice(0, 12)
      const flDate = tkDate.value || ''
      const candidate = {
        id: 'tk-' + Date.now(),
        pnr: tkPnr.value.trim().toUpperCase().slice(0, 12),
        ticketNumber: tkNo.value.trim().slice(0, 24),
        route: tkRoute.value.trim().slice(0, 64),
        date: flDate,
        flightNumber: flNum,
        vendor: tkVendor.value.trim().slice(0, 64),
        baggageFare: tkBag.value.trim().slice(0, 120),
        price: tkPrice.value.trim().slice(0, 32),
        addedAt: Date.now(),
      }
      const existingTickets = loadTickets()
      const dupIdx = existingTickets.findIndex(x => isDuplicateTicket(x, candidate))
      if (dupIdx >= 0) {
        const prev = existingTickets[dupIdx]
        const merged = {
          ...prev,
          pnr: prev.pnr || candidate.pnr,
          ticketNumber: prev.ticketNumber || candidate.ticketNumber,
          route: prev.route || candidate.route,
          date: prev.date || candidate.date,
          flightNumber: prev.flightNumber || candidate.flightNumber,
          vendor: prev.vendor || candidate.vendor,
          baggageFare: prev.baggageFare || candidate.baggageFare,
          price: prev.price || candidate.price,
        }
        const changed = JSON.stringify(merged) !== JSON.stringify(prev)
        if (!changed) {
          report(tr('Такая запись уже есть в кошельке.', 'This item is already in the wallet.'), 'info')
          return
        }
        const updatedList = existingTickets.slice()
        updatedList[dupIdx] = merged
        if (saveTickets(updatedList)) {
          report(tr('Запись в кошельке обновлена без дублирования.', 'Wallet entry updated without duplicating.'), 'ok')
          paint()
        }
        return
      }
      const next = [candidate, ...existingTickets]
      if (saveTickets(next)) {
        const rtM = tkRoute.value.toUpperCase().match(/\b([A-Z]{3})\s*(?:→|->|–|—|-)\s*([A-Z]{3})\b/)
        const canTrack = Boolean(tkTrackBox.checked && onTrackPass && flNum && rtM && rtM[1] !== rtM[2] && flDate)
        if (canTrack) {
          onTrackPass({
            number: normNum(flNum),
            from: rtM[1],
            to: rtM[2],
            date: flDate,
            boarding: tkTime.value || '',
            source: 'Booking',
          })
          report(
            tkTime.value
              ? tr(`Билет сохранён в Кошелёк, рейс ${normNum(flNum)} добавлен в «Рейсы».`, `Ticket saved to Wallet, flight ${normNum(flNum)} added to Flights.`)
              : tr(`Билет сохранён в Кошелёк, рейс ${normNum(flNum)} добавлен в «Рейсы» (время не указано).`, `Ticket saved to Wallet, flight ${normNum(flNum)} added to Flights (time not specified).`),
            'ok',
          )
        } else if (tkTrackBox.checked) {
          report(tr('Билет сохранён в Кошелёк. Рейс не добавлен в «Рейсы» — укажите номер рейса, маршрут и дату.', 'Ticket saved to Wallet. Flight not added to Flights — specify flight number, route and date.'), 'warn')
        } else {
          report(tr('Билет сохранён в Кошелёк.', 'Ticket saved to Wallet.'), 'ok')
        }
        paint()
      }
    }
    tkForm.append(tkRaw, tkPdfRow, tkPnr, tkNo, tkRoute, tkFlight, tkDate, tkTime, tkVendor, tkBag, tkPrice, tkTrackLbl, tkTrackHint, tkBtn)
    if (tickets.length) {
      const tkList = el(tkWrap, 'div', '', 'passList')
      for (const tk of tickets) {
        const tc = el(tkList, 'article', '', 'passCard')
        el(tc, 'strong', [tk.route, calendarDate(tk.date), tk.flightNumber, tk.pnr].filter(Boolean).join(' · ') || tr('Билет', 'Ticket'))
        const meta = [tk.ticketNumber ? '№ ' + tk.ticketNumber : '', tk.vendor, tk.price].filter(Boolean).join(' · ')
        if (meta) el(tc, 'small', meta, 'muted')
        if (tk.baggageFare) el(tc, 'small', tk.baggageFare, 'muted')
        const tFoot = el(tc, 'div', '', 'actions')
        const matchedRow = onOpenFlight ? rows.find(r => {
          const z = catalog?.airports?.[r.from]?.[2] || 'UTC'
          const depIso = Number.isFinite(r.departure) ? wall(r.departure, z).slice(0, 10) : ''
          return Boolean(matchTicketForFlight([tk], r, depIso))
        }) : null
        if (matchedRow) {
          const openBtn = el(tFoot, 'button', `${tr('Открыть', 'Open')} · ${matchedRow.number}`, 'tonal')
          openBtn.type = 'button'
          openBtn.onclick = () => onOpenFlight(matchedRow)
        }
        if (tk.pnr) {
          const cpBtn = el(tFoot, 'button', tr('Скопировать PNR', 'Copy PNR'), 'quiet')
          cpBtn.type = 'button'
          cpBtn.onclick = async () => { try { await navigator.clipboard?.writeText(tk.pnr); report(tr('PNR скопирован.', 'PNR copied.'), 'ok') } catch {} }
        }
        if (tk.ticketNumber) {
          const cpNo = el(tFoot, 'button', `${tr('Копировать', 'Copy')} №`, 'quiet')
          cpNo.type = 'button'
          cpNo.onclick = async () => { try { await navigator.clipboard?.writeText(tk.ticketNumber); report(tr('Скопировано', 'Copied'), 'ok') } catch {} }
        }
        const rmTk = el(tFoot, 'button', tr('Удалить', 'Delete'), 'quiet danger')
        rmTk.type = 'button'
        rmTk.onclick = () => {
          const next = loadTickets().filter(x => x.id !== tk.id)
          if (next.slice(1).some(x=>sameAttachment(x,next[0]))) {
        report(tr('Такая запись уже есть в кошельке.', 'This item is already in the wallet.'),'info')
        return
      }
      if (saveTickets(next)) paint()
        }
      }
    }

    // Persistent lounge cards (LoungeKey / Visa Airport Companion / Priority Pass)
    const LOUNGE_KEY = STORAGE_KEYS.LOUNGE_CARDS
    const loadLounges = () => { try { const r = JSON.parse(localStorage.getItem(LOUNGE_KEY) || '[]'); return Array.isArray(r) ? r : [] } catch { return [] } }
    const saveLounges = arr => {
      const res = writeLocalItem(LOUNGE_KEY, JSON.stringify(arr))
      if (!res.ok) report(storageErrorMessage(res.reason, lang), 'error')
      return res.ok
    }
    const loungeCards = loadLounges()
    const lgWrap = el(container, 'section', '', 'walletTravelSection')
    el(lgWrap, 'h2', 'Карты бизнес-залов')
    el(lgWrap, 'small', 'LoungeKey, Visa Airport Companion, Priority Pass · хранятся локально.', 'muted')
    const lgFold = el(lgWrap, 'details', '', 'walletTextFold')
    el(lgFold, 'summary', translateText('＋ Добавить карту бизнес-зала', lang).replace(/^＋\s*/, ''))
    const lgForm = el(lgFold, 'div', '', 'walletBcbp')
    const lgSel = document.createElement('select')
    for (const s of ['LoungeKey', 'Visa Airport Companion', 'Priority Pass']) {
      const o = document.createElement('option'); o.value = s; o.textContent = s; lgSel.append(o)
    }
    const lgCode = document.createElement('input'); lgCode.type = 'text'; lgCode.placeholder = 'Данные QR-кода или номер карты'
    const lgBtn = el(lgForm, 'button', 'Сохранить карту', ''); lgBtn.type = 'button'
    lgBtn.onclick = () => {
      const val = lgCode.value.trim()
      if (!val) return
      const next = [{ id: 'lg-' + Date.now(), service: lgSel.value, payload: val.slice(0, 512) }, ...loadLounges()]
      if (next.slice(1).some(x=>sameAttachment(x,next[0]))) {
        report(tr('Такая запись уже есть в кошельке.', 'This item is already in the wallet.'),'info')
        return
      }
      if (saveLounges(next)) { report('Карта бизнес-зала сохранена.', 'ok'); paint() }
    }
    lgForm.append(lgSel, lgCode, lgBtn)
    if (loungeCards.length) {
      const lgList = el(lgWrap, 'div', '', 'passList')
      for (const cardItem of loungeCards) {
        const lc = el(lgList, 'article', '', 'passCard')
        el(lc, 'strong', cardItem.service)
        const lounge = cardItem.payload || cardItem.rawValue
        if (lounge) expandableCode(lc,lounge,cardItem.format||'qr',cardItem.service)
        const rm = el(lc, 'button', 'Удалить', 'quiet danger'); rm.type = 'button'
        rm.onclick = () => { if (saveLounges(loadLounges().filter(x => x.id !== cardItem.id))) paint() }
      }
    }

    // 6-category local Travel Wallet cards (no payment/bank cards, no passport numbers)
    const TW_KEY = STORAGE_KEYS.TRAVEL_WALLET
    const TW_KINDS = [
      ['loyalty', 'Лояльность', 'Аэрофлот Бонус, S7 Priority, Miles&Smiles'],
      ['transit', 'Транспорт', 'Аэроэкспресс, поезда, трансферы'],
      ['insurance', 'Страховка', 'Полис, даты и телефон ассистанса 24/7'],
      ['stay', 'Отель и авто', 'Бронь отеля, аренда авто, парковка'],
      ['entry', 'e-Visa / ETA', 'TDAC, ETA-IL, KN-eTA и QR въезда (без номера паспорта)'],
      ['esim', 'eSIM / карты', 'Тариф, APN, проездные и ваучеры'],
    ].map(([key, label, hint]) => [key, translateText(label, lang), translateText(hint, lang)])
    const loadTw = () => { try { const r = JSON.parse(localStorage.getItem(TW_KEY) || '[]'); return Array.isArray(r) ? r : [] } catch { return [] } }
    const saveTw = arr => {
      const res = writeLocalItem(TW_KEY, JSON.stringify(arr))
      if (!res.ok) report(storageErrorMessage(res.reason, lang), 'error')
      return res.ok
    }
    const twItems = loadTw()
    const twWrap = el(container, 'section', '', 'walletTravelSection')
    twWrap.id = 'otherTicketsSection'
    el(twWrap, 'h2', t('Другие билеты и брони', 'Other tickets and bookings'))
    el(twWrap, 'small', 'Только в этом браузере · без банковских карт и номеров паспортов.', 'muted')
    let twFilter = ''
    let twEditingId = ''
    const filterBar = el(twWrap, 'div', '', 'passSegBar')
    const twListHost = el(twWrap, 'div', '')
    const twFold = el(twWrap, 'details', '', 'walletTextFold')
    const twSum = el(twFold, 'summary', '')
    const twForm = el(twFold, 'div', '', 'walletBcbp')
    const kindSel = document.createElement('select')
    for (const [val, lbl] of TW_KINDS) {
      const o = document.createElement('option'); o.value = val; o.textContent = lbl; kindSel.append(o)
    }
    const kindHint = el(twForm, 'small', '', 'muted')
    const inp = (ph) => { const i = document.createElement('input'); i.type = 'text'; i.placeholder = ph; return i }
    const tTitle = inp('Название')
    const tSub = inp('Программа, страна, маршрут или адрес')
    const tCode = inp('Номер / код брони / полис')
    const tValid = inp('Срок действия / даты')
    const tPhone = inp('Телефон ассистанса / контакты')
    const tQr = inp(t('Данные QR-кода (необязательно)', 'QR payload (optional)'))
    const { btn: tQrScanBtn, input: tQrFile } = makeFileTriggerButton(
      twForm,
      t('Сканировать QR из фото / PDF', 'Scan QR from photo / PDF'),
      'image/*,application/pdf,.pdf',
      'quiet fileBtn miniBtn',
    )
    tQrFile.onchange = async () => {
      const file = tQrFile.files?.[0]; tQrFile.value = ''
      if (!file) return
      try {
        let hit = null
        if (file.type === 'application/pdf' || /\.pdf$/i.test(file.name)) {
          if(file.size>16*1024*1024)throw Error('size')
          const bytes=new Uint8Array(await file.arrayBuffer())
          const {readDocument}=await import('./document-reader.mjs')
          hit=(await readDocument(bytes,{scan:async b=>decodeBarcodeFromFile(b).catch(()=>null)}).catch(()=>({hit:null}))).hit
          const jpegs = hit?[]:extractEmbeddedJpegsFromPdf(bytes)
          for (const jpeg of jpegs) {
            try {
              const cand = await decodeBarcodeFromFile(new Blob([jpeg], { type: 'image/jpeg' }))
              if (cand?.rawValue) { hit = cand; break }
            } catch {}
          }
        } else {
          hit = await decodeBarcodeFromFile(file)
        }
        if (hit?.rawValue) {
          tQr.value = hit.rawValue.slice(0, 512)
          report(t('QR-код считан в форму карточки.', 'QR code scanned into card form.'), 'ok')
        } else {
          report(t('Не удалось найти QR-код в файле.', 'Could not find a QR code in the file.'), 'error')
        }
      } catch {
        report(t('Не удалось прочитать файл.', 'Could not read the file.'), 'error')
      }
    }
    twForm.append(kindSel, kindHint, tTitle, tSub, tCode, tValid, tPhone, tQr, tQrScanBtn, tQrFile)
    const twSaveBtn = el(twForm, 'button', '')
    function hasTravelDraft() {
      return twEditingId || [tTitle, tSub, tCode, tValid, tPhone, tQr].some(field => field.value)
    }
    function openTravelForm(kind) {
      if (!hasTravelDraft()) {
        kindSel.value = kind
        syncTravelForm()
      }
      return twFold
    }
    function syncTravelForm() {
      const transit = kindSel.value === 'transit'
      const kind = TW_KINDS.find(([value]) => value === kindSel.value)
      kindHint.textContent = kind?.[2] || ''
      if (!twEditingId) {
        twSum.textContent = transit ? t('Добавить билет', 'Add ticket') : t('Добавить карточку', 'Add a card')
      }
      twSaveBtn.textContent = transit ? t('Сохранить билет', 'Save ticket') : translateText('Сохранить карточку', lang)
    }
    kindSel.onchange = syncTravelForm
    twSaveBtn.type = 'button'
    twSaveBtn.onclick = () => {
      const title = tTitle.value.trim()
      if (!title) return
      const entry = {
        id: twEditingId || ('tw-' + Date.now() + '-' + Math.random().toString(36).slice(2, 6)),
        kind: kindSel.value,
        title: title.slice(0, 80),
        subtitle: tSub.value.trim().slice(0, 120),
        code: tCode.value.trim().slice(0, 64),
        validUntil: tValid.value.trim().slice(0, 48),
        phone: tPhone.value.trim().slice(0, 32),
        qrPayload: tQr.value.trim().slice(0, 512),
      }
      const next = [entry, ...loadTw().filter(x => x.id !== entry.id)]
      if (next.slice(1).some(x=>sameAttachment(x,next[0]))) {
        report(tr('Такая запись уже есть в кошельке.', 'This item is already in the wallet.'),'info')
        return
      }
      if (saveTw(next)) { twEditingId = ''; report('Карточка сохранена в кошелёк.', 'ok'); paint() }
    }
    const drawTwList = () => {
      if (!twFold.open) openTravelForm(twFilter || 'transit')
      filterBar.replaceChildren()
      const allBtn = el(filterBar, 'button', t('Все', 'All') + ' (' + twItems.length + ')', twFilter === '' ? 'segChip active' : 'segChip')
      allBtn.type = 'button'
      allBtn.setAttribute('aria-pressed', String(!twFilter))
      allBtn.onclick = () => { twFilter = ''; drawTwList() }
      for (const [val, lbl] of TW_KINDS) {
        const cnt = twItems.filter(x => x.kind === val).length
        const b = el(filterBar, 'button', cnt ? `${lbl} · ${cnt}` : lbl, twFilter === val ? 'segChip active' : 'segChip')
        b.type = 'button'
        b.setAttribute('aria-pressed', String(twFilter === val))
        b.onclick = () => { twFilter = twFilter === val ? '' : val; drawTwList() }
      }
      twListHost.replaceChildren()
      const visible = twFilter ? twItems.filter(x => x.kind === twFilter) : twItems
      if (!visible.length) {
        const empty = el(twListHost, 'button', '', 'emptyTab')
        empty.type = 'button'
        el(empty, 'strong', t('Пока пусто — нажмите, чтобы добавить', 'Nothing here yet — tap to add'))
        el(empty, 'small', TW_KINDS.find(([value]) => value === (twFilter || 'transit'))?.[2] || '', 'muted')
        empty.onclick = () => {
          openTravelForm(twFilter || 'transit')
          twFold.open = true
          tTitle.focus()
        }
        return
      }
      const twList = el(twListHost, 'div', '', 'passList')
      for (const item of visible) {
        const card = el(twList, 'article', '', 'passCard twCard')
        const kLbl = (TW_KINDS.find(x => x[0] === item.kind) || ['', item.kind])[1]
        el(card, 'small', kLbl, 'muted')
        el(card, 'strong', item.title)
        const meta = [item.subtitle, item.code, item.validUntil].filter(Boolean).join(' · ')
        if (meta) el(card, 'small', meta)
        if (item.phone) {
          const tel = el(card, 'a', translateText('Позвонить: ' + item.phone, lang), 'fidsOfficial')
          tel.href = 'tel:' + item.phone.replace(/[^\d+]/g, '')
        }
        if (item.qrPayload) {
          expandableCode(card,item.qrPayload,'qr',item.title||item.kind)
        }
        const acts = el(card, 'div', '', 'actions')
        const ed = el(acts, 'button', translateText('Изменить', lang), 'quiet'); ed.type = 'button'
        ed.onclick = () => {
          twEditingId = item.id
          kindSel.value = item.kind
          syncTravelForm()
          tTitle.value = item.title || ''
          tSub.value = item.subtitle || ''
          tCode.value = item.code || ''
          tValid.value = item.validUntil || ''
          tPhone.value = item.phone || ''
          tQr.value = item.qrPayload || ''
          twSum.textContent = translateText('Редактирование карточки', lang)
          twFold.open = true
          twFold.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
        }
        const rm = el(acts, 'button', translateText('Удалить', lang), 'quiet danger')
        rm.type = 'button'
        rm.onclick = () => {
          if (saveTw(loadTw().filter(x => x.id !== item.id))) paint()
        }
      }
    }
    drawTwList()

    // Encrypted backup of Web Wallet extras (baggage tags, lounge cards, 6-category travel wallet, passes, tickets, bookings)
    const wbFold = el(container, 'details', '', 'walletTextFold walletBackup')
    wbFold.open = true
    el(wbFold, 'summary', tr('Экспорт и импорт кошелька (skyobs-wallet.skyobs-wallet)', 'Export & import wallet (skyobs-wallet.skyobs-wallet)', lang))
    const wbHint = el(wbFold, 'small', tr('Ожидаемый файл: skyobs-wallet.skyobs-wallet (или любой *.skyobs-wallet). Шифруется AES-256-GCM прямо в браузере (талоны, багаж, лаунж-карты, билеты, брони и 6 категорий). Пароль от 12 символов.', 'Expected file: skyobs-wallet.skyobs-wallet (or any *.skyobs-wallet). Encrypted locally with AES-256-GCM (passes, baggage, lounge cards, tickets, bookings and 6 categories). Password of 12+ characters.', lang), 'passHintLine')
    wbHint.id = 'walletBackupPassHint'
    const wbPwdLabel = el(wbFold, 'label', tr('Пароль шифрования (от 12 символов)', 'Encryption password (12+ chars)', lang), 'walletFieldLabel')
    wbPwdLabel.htmlFor = 'walletBackupPass'
    const wbPwd = el(wbFold, 'input')
    wbPwd.id = 'walletBackupPass'
    wbPwd.type = 'password'
    wbPwd.autocomplete = 'new-password'
    wbPwd.placeholder = tr('Пароль (от 12 символов)', 'Password (12+ chars)', lang)
    wbPwd.setAttribute('aria-describedby', 'walletBackupPassHint')
    const wbRow = el(wbFold, 'div', '', 'actions')
    const wbExp = el(wbRow, 'button', tr('Экспортировать кошелёк', 'Export wallet', lang), 'quiet miniBtn'); wbExp.type = 'button'
    const { btn: wbImpBtn, input: wbImp } = makeFileTriggerButton(
      wbRow,
      tr('Импортировать кошелёк', 'Import wallet', lang),
      '.skyobs-wallet,application/octet-stream,*/*',
      'quiet fileBtn miniBtn',
      { 'data-wallet-import-btn': '1' },
    )
    const wbRetry = el(wbRow, 'button', tr('Повторить откат кошелька', 'Retry wallet rollback', lang), 'quiet miniBtn'); wbRetry.type = 'button'
    let pendingPreRestoreSnap = loadWalletPreRestoreSnapshot()
    wbRetry.hidden = !pendingPreRestoreSnap
    const wbStatus = el(wbFold, 'p', '', 'passHintLine'); wbStatus.setAttribute('role', 'status')
    const showWb = (msg, kind) => {
      const display = msg && kind === 'ok' && !String(msg).startsWith('✓') ? `✓ ${msg}` : msg
      wbStatus.textContent = display
      wbStatus.style.color = kind === 'error' ? 'var(--err)' : kind === 'ok' ? 'var(--ok)' : ''
      report(display, kind)
    }
    wbRetry.onclick = () => {
      const rec = recoverWalletFromPreRestoreSnapshot(globalThis.localStorage, globalThis.window, pendingPreRestoreSnap)
      if (rec.ok) {
        pendingPreRestoreSnap = null
        wbRetry.hidden = true
        passes = loadPasses()
        showWb(formatWalletRollbackRetryMessage(rec, lang), 'ok')
        paint()
      } else {
        pendingPreRestoreSnap = loadWalletPreRestoreSnapshot() || pendingPreRestoreSnap
        wbRetry.hidden = !pendingPreRestoreSnap
        showWb(formatWalletRollbackRetryMessage(rec, lang), 'error')
      }
    }
    wbExp.onclick = async () => {
      try {
        const { bundle, bytes } = await exportEncryptedWalletBackup(wbPwd.value)
        await downloadOrShareFile(bytes, 'skyobs-wallet.skyobs-wallet', 'application/octet-stream')
        showWb(formatWalletExportSummary(bundle, lang), 'ok')
      } catch (e) {
        showWb(
          e?.message === 'password'
            ? tr('Пароль должен быть не короче 12 символов.', 'Password must be at least 12 characters.', lang)
            : tr('Не удалось создать копию кошелька.', 'Could not create wallet backup.', lang),
          'error',
        )
      }
    }
    wbImp.onchange = async () => {
      const file = wbImp.files?.[0]; wbImp.value = ''
      if (!file) return
      let pwd = wbPwd.value
      if (!pwd) {
        pwd = (await askInlineInput(t('Пароль от копии (.skyobs-wallet)', 'Backup password (.skyobs-wallet)'), t('Введите пароль', 'Enter password'), true)) || ''
        if (!pwd) {
          showWb(tr('Импорт отменён: пароль не введён.', 'Import cancelled: password not entered.', lang), 'error')
          return
        }
      }
      try {
        const { decoded, plan, missingAttachments } = await decodeAndPlanWalletBackup(new Uint8Array(await file.arrayBuffer()), pwd)
        const mode = await openWalletRestorePreviewDialog(plan, missingAttachments, lang)
        if (!mode) return
        const res = applyWalletBackupRestore(decoded, { mode })
        if (!res.ok) {
          pendingPreRestoreSnap = loadWalletPreRestoreSnapshot() || (res.rollbackState === 'partial' ? res.preRestoreSnapshot : null)
          wbRetry.hidden = !pendingPreRestoreSnap
          showWb(formatWalletRestoreFailureMessage(res, lang), 'error')
          return
        }
        pendingPreRestoreSnap = null
        wbRetry.hidden = true
        passes = loadPasses()
        showWb(formatWalletRestoreSummary(res.plan, missingAttachments, lang), 'ok')
        paint()
      } catch {
        showWb(tr('Неверный пароль или повреждённый файл .skyobs-wallet.', 'Wrong password or damaged .skyobs-wallet file.', lang), 'error')
      }
    }
  }

  paint()
}

export function parseBookingConfirmation(raw) {
  const txt = String(raw || '').trim()
  if (!txt) return { hasAny: false }
  const pnrM = txt.match(/(?:pnr|booking\s*(?:ref(?:erence)?|code)|record\s*locator|confirmation(?:\s*code)?|код\s*брони(?:рования)?|номер\s*брони(?:рования)?|бронировани[ея]|бронь)\s*[:#\-]?\s*([A-Z0-9]{6})\b/i)
  const tkM = txt.match(/(?:e-?ticket|ticket\s*(?:no|number|#)|электронн\w*\s*билет|номер\s*билета|билет)\s*[:#№\-]?\s*(\d{3}[-\s]?\d{10})\b/i)
    || txt.match(/(?<!\d)(\d{3}-\d{10}|\d{13})(?!\d)/)
  const upper = txt.toUpperCase()
  const rtM = upper.match(/\b([A-Z]{3})\s*(?:→|->|–|—|-)\s*([A-Z]{3})\b/)
    || upper.match(/\(\s*([A-Z]{3})\s*\)[^()\r\n]{0,48}?(?:→|->|–|—|-|\bTO\b|ДО)\s*[^()\r\n]{0,48}?\(\s*([A-Z]{3})\s*\)/)
  let route = rtM && rtM[1] !== rtM[2] ? `${rtM[1]} → ${rtM[2]}` : ''
  if (!route) {
    const codes = [...new Set([...upper.matchAll(/\(\s*([A-Z]{3})\s*\)/g)].map(m => m[1]))]
    if (codes.length >= 2) route = `${codes[0]} → ${codes[1]}`
  }
  const flAll = [...upper.matchAll(/\b([A-Z]{2}|[A-Z]\d|\d[A-Z])\s?(\d{1,4})\b/g)]
  const flM = flAll.find(m => !['PN', 'NO', 'ID', 'KM', 'KG', 'PC'].includes(m[1]))
  const isoM = txt.match(/\b(20\d{2}-\d{2}-\d{2})\b/)
  const dotM = txt.match(/\b(\d{2})\.(\d{2})\.(20\d{2})\b/)
  const clkM = txt.match(/\b([01]\d|2[0-3]):([0-5]\d)\b/)
  const bagM = txt.match(/(?:(?:багаж|ручная\s+кладь|без\s+багажа|baggage|luggage|hand\s+bag(?:gage)?|cabin\s+bag(?:gage)?|checked\s+bag(?:gage)?|no\s+baggage|carry-?on)[^\r\n;]{0,90}|\b[12]\s?PC\b[^\r\n;]{0,40}|\b\d{1,2}\s?(?:кг|kg)\b[^\r\n;]{0,40})/i)
  const prM = txt.match(/(?:€|₽|\$|£)\s?\d[\d\s.,]{0,12}|\d[\d\s.,]{0,12}\s?(?:₽|€|\$|£|RUB|EUR|USD|GBP|руб\.?)/i)
  const res = {
    pnr: pnrM ? pnrM[1].toUpperCase() : '',
    ticketNumber: tkM ? tkM[1].replace(/\s+/g, '') : '',
    route,
    flightNumber: flM ? flM[1] + flM[2] : '',
    date: isoM ? isoM[1] : (dotM ? `${dotM[3]}-${dotM[2]}-${dotM[1]}` : ''),
    time: clkM ? clkM[0] : '',
    baggageFare: bagM ? bagM[0].trim().replace(/[.,;\s]+$/, '').replace(/\s+/g, ' ').slice(0, 120) : '',
    price: prM ? prM[0].trim().replace(/\s+/g, ' ') : '',
  }
  res.hasAny = Boolean(res.pnr || res.ticketNumber || res.route || res.flightNumber || res.date || res.baggageFare || res.price)
  return res
}
