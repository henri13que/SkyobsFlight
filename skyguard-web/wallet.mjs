// Local boarding pass wallet (never uploaded to server).
// Supports IATA BCBP (M1..M9 + unique/repeated fields), Apple Wallet .pkpass parity
// (semantics, backFields, colors, logo.png, relevantDate), PDF/email text enrichment,
// validating carrier lookup (airlineNumericCode), offline seat/sun hint, live binding,
// and local ICAO 9303 MRZ + visa/self-transfer verification.

import { airlineBrand } from './agent.mjs'
import { wall } from './routes.mjs'
import { parseMrz, verifyDocumentAgainstPass } from './mrz.mjs'
import { loadDocsProfile, IATA_TIMATIC_URL } from './visa.mjs'
import { isRuAirportCode } from './country-info.mjs'
import { airlineByNumericCode, parsePassText, describeSeat, extractPdfTextBestEffort } from './pass-enrich.mjs'

const PASS_STORE = 'skyobs_passes_v1'
const MAX_IMAGE_CHARS = 1200000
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
  const s = String(raw || '').replace(/[\r\n]+/g, ' ').trim()
  if (s.length < 58 || !/^M[1-9]/.test(s)) return null
  const count = Number(s[1])
  const passenger = s.slice(2, 22).trim()
  let cursor = 23
  let unique = ''
  let dateHint = refDate
  const segments = []
  for (let i = 0; i < count; i++) {
    if (cursor + 35 > s.length) break
    const mandatory = s.slice(cursor, cursor + 35)
    const varSize = hexLen(s, cursor + 35)
    const varStart = cursor + 37
    const varEnd = varSize !== null ? varStart + varSize : varStart
    const variable = varEnd <= s.length ? s.slice(varStart, varEnd) : ''
    cursor = varEnd <= s.length ? varEnd : s.length
    let repOffset = 0
    if (i === 0 && variable.startsWith('>') && variable.length >= 4) {
      const uSize = hexLen(variable, 2)
      if (uSize !== null && 4 + uSize <= variable.length) {
        repOffset = 4 + uSize
        unique = variable.slice(4, repOffset)
      } else {
        repOffset = variable.length
      }
    }
    let repeated = ''
    if (repOffset + 2 <= variable.length) {
      const rLen = hexLen(variable, repOffset) ?? 0
      const bStart = repOffset + 2
      if (bStart + rLen <= variable.length) repeated = variable.slice(bStart, bStart + rLen)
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
    if (!/^[A-Z]{3}$/.test(from) || !/^[A-Z]{3}$/.test(to)) continue
    const date = resolveJulianDate(julian, dateHint)
    if (date) dateHint = new Date(date + 'T00:00:00Z')
    const airlineNumericCode = /^\d{3}$/.test(field(repeated, 0, 3)) ? field(repeated, 0, 3) : ''
    const docCheckStatus = field(repeated, 14, 1)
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
      docCheckStatus,
      airlineNumericCode,
      validatingCarrier: airlineByNumericCode(airlineNumericCode),
      baggageInfo,
    })
  }
  if (!segments.length) return null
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
    raw: s.slice(0, 520),
  }
}

export function parsePkPassObject(json, extras = {}) {
  if (!json || typeof json !== 'object') throw Error('format')
  const barcodes = Array.isArray(json.barcodes) ? [...json.barcodes] : []
  if (json.barcode && typeof json.barcode === 'object') barcodes.push(json.barcode)
  const firstBarcode = barcodes.find(b => b && typeof b.message === 'string' && b.message.trim())
  const message = firstBarcode ? firstBarcode.message.trim().slice(0, 4096) : ''
  const format = firstBarcode?.format || ''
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
  if (!number && !(from && to)) return null
  const img = typeof input.image === 'string' && input.image.startsWith('data:image/') && input.image.length <= MAX_IMAGE_CHARS
    ? input.image
    : undefined
  const pdf = typeof input.pdf === 'string' && input.pdf.startsWith('data:application/pdf') && input.pdf.length <= MAX_IMAGE_CHARS
    ? input.pdf
    : undefined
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
    docCheckStatus: String(input.docCheckStatus || '').trim().slice(0, 4),
    ticketLinkType: input.ticketLinkType === 'self_transfer' || input.ticketLinkType === 'single' ? input.ticketLinkType : '',
    relevantDate: String(input.relevantDate || '').trim().slice(0, 32),
    backFields: backFields?.length ? backFields : undefined,
    passBg: safeCssColor(input.passBg) || undefined,
    passFg: safeCssColor(input.passFg) || undefined,
    passLogo,
    segments,
    source: String(input.source || '').trim().slice(0, 16),
    barcodeFormat: String(input.barcodeFormat || '').trim().slice(0, 24),
    raw: String(input.raw || '').trim().slice(0, 520),
    image: img,
    pdf,
    createdAt: Number.isFinite(input.createdAt) ? input.createdAt : Date.now(),
  }
}

export function loadPasses() {
  try {
    const raw = JSON.parse(localStorage.getItem(PASS_STORE) || '[]')
    return Array.isArray(raw) ? raw.map(normalizePass).filter(Boolean) : []
  } catch {
    return []
  }
}

export function savePasses(list) {
  try {
    localStorage.setItem(PASS_STORE, JSON.stringify(list))
    return true
  } catch {
    return false
  }
}

function el(parent, tag, text = '', cls = '') {
  const node = document.createElement(tag)
  if (text) node.textContent = text
  if (cls) node.className = cls
  parent.append(node)
  return node
}

export function renderWalletView(container, { getCatalog, getRows, getFavtState, getWeatherText, onNotice, onOpenPassViewer }) {
  if (!container) return
  const catalog = getCatalog()
  const rows = getRows()
  const favtState = getFavtState?.() || {}
  let passes = loadPasses()
  const activeSegByPass = new Map()

  let statusMessage = ''
  let statusKind = 'info'

  const paint = () => {
    container.replaceChildren()
    const head = el(container, 'div', '', 'bar walletHead')
    el(head, 'h1', 'Талоны')
    const addBtn = el(head, 'button', '＋ Добавить', '')
    addBtn.type = 'button'
    el(container, 'p', 'Хранятся только в этом браузере. На сервер не отправляются.', 'statsNote')
    const statusBox = el(container, 'p', statusMessage, 'walletStatus ' + statusKind)
    statusBox.hidden = !statusMessage
    const report = (msg, kind = 'info') => {
      statusMessage = msg
      statusKind = kind
      statusBox.textContent = msg
      statusBox.className = 'walletStatus ' + kind
      statusBox.hidden = !msg
      onNotice?.(msg)
    }

    const formWrap = el(container, 'details', '', 'walletFormFold')
    const formSum = el(formWrap, 'summary', 'Добавить посадочный талон')
    addBtn.onclick = () => {
      formWrap.open = true
      formWrap.scrollIntoView({ behavior: 'smooth', block: 'start' })
    }

    const bcbpRow = el(formWrap, 'div', '', 'walletBcbp')
    const bcbpLabel = el(bcbpRow, 'label', 'Вставьте строку IATA BCBP (M1… / M2…) или выберите файл .pkpass, .pdf, фото/скриншот')
    const bcbpInput = document.createElement('input')
    bcbpInput.type = 'text'
    bcbpInput.placeholder = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 ...'
    bcbpInput.autocomplete = 'off'
    bcbpLabel.append(bcbpInput)

    const toolsRow = el(bcbpRow, 'div', '', 'actions')
    const parseBtn = el(toolsRow, 'button', 'Распознать BCBP', 'quiet')
    parseBtn.type = 'button'

    const pkLabel = el(toolsRow, 'label', 'Импорт .pkpass', 'quiet fileBtn')
    const pkInput = document.createElement('input')
    pkInput.type = 'file'
    pkInput.accept = '.pkpass,application/vnd.apple.pkpass,application/zip'
    pkInput.hidden = true
    pkLabel.append(pkInput)

    const fileLabel = el(toolsRow, 'label', 'Фото / PDF талона', 'quiet fileBtn')
    const fileInput = document.createElement('input')
    fileInput.type = 'file'
    fileInput.accept = 'image/*,application/pdf,.pdf'
    fileInput.hidden = true
    fileLabel.append(fileInput)

    // Collapsible email/PDF text extractor
    const txtFold = el(bcbpRow, 'details', '', 'walletTextFold')
    el(txtFold, 'summary', 'Обогатить из текста PDF / письма (багаж, e-ticket, self-transfer)')
    const txtArea = document.createElement('textarea')
    txtArea.rows = 3
    txtArea.className = 'mrzInput'
    txtArea.placeholder = 'Вставьте текст маршрутной квитанции / письма авиакомпании или PDF...'
    txtFold.append(txtArea)
    const parseTxtBtn = el(txtFold, 'button', 'Извлечь детали', 'quiet')
    parseTxtBtn.type = 'button'

    let pendingImage = undefined
    let pendingPdf = undefined
    let pendingSource = ''
    let pendingFormat = ''
    let pendingMeta = {}
    const imgStatus = el(bcbpRow, 'small', '', 'muted')

    pkInput.onchange = async () => {
      const file = pkInput.files?.[0]
      pkInput.value = ''
      if (!file) return
      try {
        const parsed = await parsePkPassFile(new Uint8Array(await file.arrayBuffer()))
        const next = [parsed, ...passes]
        if (!savePasses(next)) {
          report('Недостаточно места в памяти браузера.', 'error')
          return
        }
        passes = next
        formWrap.open = false
        report('PKPass импортирован: ' + parsed.number + (parsed.from && parsed.to ? ' · ' + parsed.from + ' → ' + parsed.to : '') + (parsed.segments?.length > 1 ? ` (${parsed.segments.length} сегм.)` : ''), 'ok')
        paint()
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

    const form = el(formWrap, 'form', '', 'walletForm')
    const mkField = (label, name, placeholder = '', required = false, type = 'text') => {
      const l = el(form, 'label', label)
      const inp = document.createElement('input')
      inp.name = name
      inp.type = type
      inp.placeholder = placeholder
      inp.required = required
      inp.autocomplete = 'off'
      l.append(inp)
      return inp
    }
    const g1 = el(form, 'div', '', 'fields')
    const fNum = mkField('Рейс', 'number', 'TK414', true)
    const fDate = mkField('Дата', 'date', '', false, 'date')
    g1.append(fNum.parentElement, fDate.parentElement)

    const g2 = el(form, 'div', '', 'fields')
    const fFrom = mkField('Откуда', 'from', 'VKO')
    const fTo = mkField('Куда', 'to', 'IST')
    g2.append(fFrom.parentElement, fTo.parentElement)

    const g3 = el(form, 'div', '', 'fields')
    const fSeat = mkField('Место', 'seat', '14A')
    const fGate = mkField('Выход', 'gate', 'A5')
    g3.append(fSeat.parentElement, fGate.parentElement)

    const g4 = el(form, 'div', '', 'fields')
    const fBoard = mkField('Посадка', 'boarding', '', false, 'time')
    const fPnr = mkField('Бронь (PNR)', 'pnr', 'ABC123')
    g4.append(fBoard.parentElement, fPnr.parentElement)

    const g5 = el(form, 'div', '', 'fields')
    const fPax = mkField('Пассажир', 'passenger', 'IVANOV IVAN')
    const fTerm = mkField('Терминал', 'terminal', 'A')
    g5.append(fPax.parentElement, fTerm.parentElement)

    const g6 = el(form, 'div', '', 'fields')
    const fGroup = mkField('Группа / зона', 'boardingGroup', 'B')
    const fBag = mkField('Багаж', 'baggageInfo', '23 кг / 1PC')
    g6.append(fGroup.parentElement, fBag.parentElement)

    const applyParsedText = (raw, label) => {
      const extra = parsePassText(raw)
      if (!extra) {
        report(`В ${label} не найдены поля билета или багажа.`, 'info')
        return
      }
      if (extra.boarding && !fBoard.value) fBoard.value = extra.boarding
      if (extra.boardingGroup && !fGroup.value) fGroup.value = extra.boardingGroup
      if (extra.baggage && !fBag.value) fBag.value = extra.baggage
      if (extra.gate && !fGate.value) fGate.value = extra.gate
      if (extra.terminal && !fTerm.value) fTerm.value = extra.terminal
      if (extra.pnr && !fPnr.value) fPnr.value = extra.pnr
      pendingMeta = {
        ...pendingMeta,
        eTicket: extra.eTicket || pendingMeta.eTicket,
        carryOn: extra.carryOn || pendingMeta.carryOn,
        fareClass: extra.fareCode || pendingMeta.fareClass,
        airlineNumericCode: extra.airlineNumericCode || pendingMeta.airlineNumericCode,
        validatingCarrier: extra.validatingCarrier || pendingMeta.validatingCarrier,
        ticketLinkType: extra.ticketLinkType || pendingMeta.ticketLinkType,
        securityScreening: extra.securityScreening || pendingMeta.securityScreening,
      }
      const found = [
        extra.eTicket ? 'e-ticket ' + extra.eTicket : '',
        extra.baggage ? 'багаж ' + extra.baggage : '',
        extra.carryOn ? 'ручная кладь ' + extra.carryOn : '',
        extra.ticketLinkType === 'self_transfer' ? 'SELF-TRANSFER' : extra.ticketLinkType === 'single' ? 'единый билет' : '',
      ].filter(Boolean)
      imgStatus.textContent = `Из ${label}: ${found.join(' · ') || 'поля обновлены'}`
      report(`Детали извлечены из ${label}.`, 'ok')
    }

    parseTxtBtn.onclick = () => applyParsedText(txtArea.value, 'текста')

    parseBtn.onclick = () => {
      const parsed = parseBcbp(bcbpInput.value)
      if (!parsed) {
        imgStatus.textContent = 'Строка не похожа на IATA BCBP (начинается с M1...).'
        report('Строка не похожа на IATA BCBP (начинается с M1...).', 'error')
        return
      }
      fNum.value = parsed.number
      fFrom.value = parsed.from
      fTo.value = parsed.to
      if (parsed.date) fDate.value = parsed.date
      fSeat.value = parsed.seat
      fPnr.value = parsed.pnr
      fPax.value = parsed.passenger
      if (parsed.baggageInfo) fBag.value = parsed.baggageInfo
      pendingMeta = {
        ...pendingMeta,
        cabin: parsed.cabin,
        airlineNumericCode: parsed.airlineNumericCode,
        validatingCarrier: parsed.validatingCarrier,
        docCheckStatus: parsed.docCheckStatus,
        segments: parsed.segments,
      }
      const extraInfo = [
        parsed.validatingCarrier ? `билет: ${parsed.validatingCarrier}` : '',
        parsed.segments?.length > 1 ? `${parsed.segments.length} сегмента` : '',
      ].filter(Boolean).join(' · ')
      imgStatus.textContent = 'BCBP распознан: ' + parsed.number + ' · ' + parsed.from + ' → ' + parsed.to + (extraInfo ? ' · ' + extraInfo : '')
      report('BCBP распознан: ' + parsed.number + ' · ' + parsed.from + ' → ' + parsed.to, 'ok')
    }

    fileInput.onchange = async () => {
      const file = fileInput.files?.[0]
      fileInput.value = ''
      if (!file) return
      if (/\.pkpass$/i.test(file.name)) {
        try {
          const parsed = await parsePkPassFile(new Uint8Array(await file.arrayBuffer()))
          const next = [parsed, ...passes]
          if (!savePasses(next)) { report('Недостаточно места в памяти браузера.', 'error'); return }
          passes = next
          formWrap.open = false
          report('PKPass импортирован: ' + parsed.number, 'ok')
          paint()
        } catch {
          report('Не удалось прочитать .pkpass.', 'error')
        }
        return
      }
      if (file.size > 900 * 1024) {
        imgStatus.textContent = 'Файл больше 900 КБ — сожмите скриншот или PDF.'
        report('Файл больше 900 КБ — сожмите скриншот или PDF.', 'error')
        return
      }
      const isPdf = file.type === 'application/pdf' || /\.pdf$/i.test(file.name)
      if (isPdf) {
        try {
          const pdfText = await extractPdfTextBestEffort(new Uint8Array(await file.arrayBuffer()))
          if (pdfText) applyParsedText(pdfText, 'PDF')
        } catch {}
      }
      const reader = new FileReader()
      reader.onload = async () => {
        if (isPdf) {
          pendingPdf = String(reader.result || '')
          pendingImage = undefined
          pendingSource = 'PDF'
          if (!imgStatus.textContent) imgStatus.textContent = 'PDF прикреплён: ' + file.name
          return
        }
        pendingImage = String(reader.result || '')
        pendingPdf = undefined
        pendingSource = 'Image'
        imgStatus.textContent = 'Изображение прикреплено: ' + file.name
        if ('BarcodeDetector' in window) {
          try {
            const det = new window.BarcodeDetector()
            const bmp = await createImageBitmap(file)
            const codes = await det.detect(bmp)
            bmp.close?.()
            const val = codes?.[0]?.rawValue
            if (val) {
              bcbpInput.value = val
              pendingFormat = codes?.[0]?.format || ''
              const parsed = parseBcbp(val)
              if (parsed) {
                fNum.value = parsed.number
                fFrom.value = parsed.from
                fTo.value = parsed.to
                if (parsed.date) fDate.value = parsed.date
                fSeat.value = parsed.seat
                fPnr.value = parsed.pnr
                fPax.value = parsed.passenger
                if (parsed.baggageInfo) fBag.value = parsed.baggageInfo
                pendingMeta = {
                  ...pendingMeta,
                  cabin: parsed.cabin,
                  airlineNumericCode: parsed.airlineNumericCode,
                  validatingCarrier: parsed.validatingCarrier,
                  docCheckStatus: parsed.docCheckStatus,
                  segments: parsed.segments,
                }
                imgStatus.textContent += ' · QR/PDF417 распознан автоматически!'
              }
            }
          } catch {}
        }
      }
      reader.readAsDataURL(file)
    }

    const submitRow = el(form, 'div', '', 'actions')
    const saveBtn = el(submitRow, 'button', 'Сохранить талон', '')
    saveBtn.type = 'submit'

    form.onsubmit = e => {
      e.preventDefault()
      const pass = normalizePass({
        ...pendingMeta,
        number: fNum.value,
        from: fFrom.value,
        to: fTo.value,
        date: fDate.value,
        seat: fSeat.value,
        gate: fGate.value,
        boarding: fBoard.value,
        boardingGroup: fGroup.value,
        baggageInfo: fBag.value,
        pnr: fPnr.value,
        passenger: fPax.value,
        terminal: fTerm.value,
        source: pendingSource || undefined,
        barcodeFormat: pendingFormat || undefined,
        raw: bcbpInput.value,
        image: pendingImage,
        pdf: pendingPdf,
      })
      if (!pass) {
        report('Укажите номер рейса или маршрут (Откуда → Куда).', 'error')
        return
      }
      const next = [pass, ...passes]
      if (!savePasses(next)) {
        report('Недостаточно места в памяти браузера. Попробуйте без фото или удалите старые талоны.', 'error')
        return
      }
      passes = next
      formWrap.open = false
      report('Талон сохранён локально: ' + pass.number, 'ok')
      paint()
    }

    if (!passes.length) {
      const empty = el(container, 'div', '', 'emptyTab')
      el(empty, 'h3', 'Пока нет посадочных талонов')
      el(empty, 'p', 'Добавьте талон вручную, вставьте строку IATA BCBP (M1/M2), загрузите .pkpass, PDF или скриншот QR/PDF417.')
      formSum.textContent = 'Добавить первый талон'
      return
    }

    const list = el(container, 'div', '', 'passList')
    for (const pass of passes) {
      const segIdx = activeSegByPass.get(pass.id) || 0
      const seg = pass.segments?.[segIdx] || null
      const view = seg ? { ...pass, ...seg } : pass
      const matched = rows.find(r => normNum(r.number) === normNum(view.number) && (!view.from || r.from === view.from) && (!view.to || r.to === view.to))
      const opCode = view.number.match(/^[A-Z]{3}(?=\d)/)?.[0] || view.number.slice(0, 2)
      const airlineName = catalog?.airlines?.[opCode] || ''
      const brand = airlineBrand(view.number, airlineName, catalog)
      const card = el(list, 'article', '', 'passCard')

      const top = el(card, 'div', '', 'passTop' + (brand || pass.passBg ? ' branded' : ''))
      if (pass.passBg) {
        top.style.setProperty('--brand-bg', pass.passBg)
        top.style.setProperty('--brand-fg', pass.passFg || '#ffffff')
      } else if (brand) {
        top.style.setProperty('--brand-bg', brand.primary)
        top.style.setProperty('--brand-fg', brand.foreground)
      }
      const left = el(top, 'div', '', 'passBrandLeft')
      if (pass.passLogo) {
        const img = document.createElement('img')
        img.src = pass.passLogo
        img.alt = ''
        img.className = 'passPkLogo'
        left.append(img)
      }
      const leftText = el(left, 'div', '')
      el(leftText, 'strong', view.number)
      if (airlineName) el(leftText, 'small', airlineName)
      const right = el(top, 'div', '', 'passDate')
      el(right, 'strong', view.date ? view.date.split('-').reverse().join('.') : (matched ? wall(matched.departure, catalog?.airports?.[matched.from]?.[2] || 'UTC').slice(0, 10).split('-').reverse().join('.') : '—'))
      if (matched?.status) el(right, 'small', matched.status)

      // Multi-segment switcher (M2/M3...)
      if (pass.segments?.length > 1) {
        const segBar = el(card, 'div', '', 'passSegBar')
        pass.segments.forEach((s, i) => {
          const btn = el(segBar, 'button', `${i + 1}: ${s.from}→${s.to}`, i === segIdx ? 'segChip active' : 'segChip')
          btn.type = 'button'
          btn.onclick = () => { activeSegByPass.set(pass.id, i); paint() }
        })
      }

      const route = el(card, 'div', '', 'passRoute')
      el(route, 'b', view.from || matched?.from || '—')
      el(route, 'span', '✈︎')
      el(route, 'b', view.to || matched?.to || '—')

      const tiles = el(card, 'div', '', 'passTiles')
      const baseTiles = [
        ['Место', view.seat || '—'],
        ['Выход', matched?.gate || view.gate || '—'],
        ['Терминал', matched?.departureTerminal || view.terminal || '—'],
        ['Посадка', view.boarding || '—'],
        ['PNR', view.pnr || '—'],
      ]
      if (view.boardingGroup) baseTiles.push(['Зона/группа', view.boardingGroup])
      if (view.baggageInfo) baseTiles.push(['Багаж', view.baggageInfo])
      if (view.carryOn) baseTiles.push(['Ручн. кладь', view.carryOn])
      if (view.fareClass) baseTiles.push(['Тариф', view.fareClass])
      if (view.arrivalTerminal || view.arrivalGate) {
        baseTiles.push(['Прилёт', [view.arrivalTerminal ? 'Т.' + view.arrivalTerminal : '', view.arrivalGate ? 'Г.' + view.arrivalGate : ''].filter(Boolean).join(' ')])
      }
      if (matched?.baggage) baseTiles.push(['Лента', matched.baggage])
      for (const [lbl, val] of baseTiles) {
        const t = el(tiles, 'div', '')
        el(t, 'small', lbl)
        el(t, 'strong', val)
      }

      // Badges: validating carrier (codeshare!), priority, membership, security, ticket link type
      const badges = []
      if (view.validatingCarrier || view.airlineNumericCode) {
        const codeshare = airlineName && view.validatingCarrier && !airlineName.toLowerCase().includes(view.validatingCarrier.toLowerCase().slice(0, 4))
        badges.push(['info', `Билет: ${view.airlineNumericCode || '—'} ${view.validatingCarrier || ''}${codeshare ? ' · кодшер' : ''}`.trim()])
      }
      if (view.eTicket) badges.push(['info', 'e-ticket ' + view.eTicket])
      if (view.membershipStatus) badges.push(['info', view.membershipStatus])
      if (view.priorityStatus) badges.push(['ok', '★ ' + view.priorityStatus])
      if (view.securityScreening) badges.push([/SSSS/i.test(view.securityScreening) ? 'error' : 'warn', view.securityScreening])
      if (view.docCheckStatus) badges.push(['info', 'DOC ' + view.docCheckStatus])
      if (view.ticketLinkType === 'self_transfer') badges.push(['error', '⚠️ Самостоятельная пересадка (self-transfer)'])
      else if (view.ticketLinkType === 'single') badges.push(['ok', '✓ Единый билет'])
      if (badges.length) {
        const bRow = el(card, 'div', '', 'passBadgeRow')
        for (const [kind, label] of badges) el(bRow, 'span', label, 'passMiniBadge ' + kind)
      }

      // Seat & approximate sun-side heuristic
      const fromPort = catalog?.airports?.[view.from || matched?.from]
      const toPort = catalog?.airports?.[view.to || matched?.to]
      const seatInfo = describeSeat(view.seat, fromPort, toPort, matched?.dep?.time ?? matched?.departure ?? 0)
      if (seatInfo) el(card, 'small', `Место ${view.seat}: ${seatInfo.label}`, 'passHintLine')

      // Live bindings: BeforeBoarding, Rosaviatsia (RU departures only), weather
      if (matched) {
        const depDone = Boolean(matched.dep?.actual || matched.airborne || /в полёте|вылетел|прибыл|приземлился|in flight|departed|arrived|landed/i.test(matched.status || ''))
        const depMs = matched.dep?.time ?? matched.departure
        if (!depDone && Number.isFinite(depMs) && depMs > Date.now() && depMs - Date.now() <= 86400000) {
          const dom = isRuAirportCode(matched.from) && isRuAirportCode(matched.to)
          const fmt = t => wall(t, fromPort?.[2] || 'UTC').replace(/^(\d+)-(\d+)-(\d+)T/, '$3.$2 ')
          el(card, 'small', `Регистрация до ≈ ${fmt(depMs - (dom ? 40 : 60) * 60000)} · Посадка до ≈ ${fmt(depMs - 20 * 60000)}`, 'passHintLine live')
        }
        if (!depDone && isRuAirportCode(matched.from)) {
          const favt = favtState?.byAirport?.[matched.from]
          if (favt?.state === 'restricted') {
            el(card, 'small', `⚠️ Росавиация · ${matched.from}: действуют ограничения${favt.text ? ' — ' + String(favt.text).slice(0, 120) : ''}`, 'docLine error')
          }
        }
        const wt = getWeatherText?.(matched)
        if (wt) el(card, 'small', wt, 'passHintLine')
      }

      if (pass.passenger) el(card, 'small', 'Пассажир: ' + pass.passenger, 'passPax')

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

      // Documents & MRZ verification + self-transfer warning right on card
      const destCode = view.to || matched?.to || ''
      const destCountry = catalog?.airports?.[destCode]?.[6] || ''
      const docFold = el(card, 'details', '', 'walletDocCheck')
      el(docFold, 'summary', 'Проверить паспорт / визу (MRZ)')
      if (view.ticketLinkType === 'self_transfer') {
        el(docFold, 'p', '⚠️ Указана самостоятельная пересадка (self-transfer): на стыковке почти всегда нужен выход через границу и виза транзитной страны!', 'docLine error')
      }
      el(docFold, 'small', 'Локальная проверка по стандарту ICAO 9303 (PassportTap). Данные не сохраняются и не отправляются на сервер.', 'muted')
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
        const check = verifyDocumentAgainstPass(mrz, view, destCountry, loadDocsProfile())
        el(docOut, 'strong', `${mrz.format} · ${mrz.fullName} · ${mrz.nationality} · №${mrz.number}`)
        el(docOut, 'p', check.name.label, 'docLine ' + check.name.status)
        el(docOut, 'p', check.expiry.label, 'docLine ' + check.expiry.status)
        const visaCls = check.visa.level === 'ok' ? 'ok' : check.visa.level === 'evisa' ? 'warn' : check.visa.level === 'warn' ? 'error' : 'unknown'
        el(docOut, 'p', `Въезд (${mrz.nationalityIso2 || mrz.nationality} → ${destCountry || '—'}): ${check.visa.text}`, 'docLine ' + visaCls)
        if (check.visa.caution) el(docOut, 'p', check.visa.caution, 'docLine warn')
        const iata = el(docOut, 'a', 'Официальная проверка IATA Travel Centre ↗', 'fidsOfficial')
        iata.href = check.iataUrl || IATA_TIMATIC_URL; iata.target = '_blank'; iata.rel = 'noreferrer'
      }

      el(card, 'div', '', 'passPerf')
      const foot = el(card, 'div', '', 'actions passActions')
      if (pass.image || pass.pdf) {
        const showBtn = el(foot, 'button', pass.pdf ? 'Открыть PDF' : 'Показать для сканера', '')
        showBtn.type = 'button'
        showBtn.onclick = () => onOpenPassViewer?.(pass)
      } else {
        el(foot, 'small', (pass.source === 'PKPass' ? 'PKPass · ' : '') + 'Для сканера прикрепите скриншот QR/PDF417.', 'muted')
      }
      const delBtn = el(foot, 'button', 'Удалить', 'quiet danger')
      delBtn.type = 'button'
      delBtn.onclick = () => {
        if (!confirm('Удалить талон ' + view.number + '?')) return
        const next = passes.filter(p => p.id !== pass.id)
        if (savePasses(next)) {
          passes = next
          paint()
        }
      }
    }
  }

  paint()
}
