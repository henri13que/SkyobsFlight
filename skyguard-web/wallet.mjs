// Local boarding pass wallet (never uploaded to server).
// Supports manual entry, IATA BCBP (M1...) parsing, and uploaded pass images.

import { airlineBrand } from './agent.mjs'
import { wall } from './routes.mjs'
import { parseMrz, verifyDocumentAgainstPass } from './mrz.mjs'

const PASS_STORE = 'skyobs_passes_v1'
const MAX_IMAGE_CHARS = 1200000
const MAX_PKPASS_BYTES = 8 * 1024 * 1024
const MAX_PASS_JSON_BYTES = 256 * 1024

function readU16(view, off) { return view.getUint16(off, true) }
function readU32(view, off) { return view.getUint32(off, true) }

async function inflateRawBytes(chunk) {
  if (typeof DecompressionStream === 'undefined') throw Error('DecompressionStream unavailable')
  const stream = new Blob([chunk]).stream().pipeThrough(new DecompressionStream('deflate-raw'))
  const buf = await new Response(stream).arrayBuffer()
  if (buf.byteLength > MAX_PASS_JSON_BYTES) throw Error('size')
  return new Uint8Array(buf)
}

export async function extractPkPassJson(input) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (!bytes.byteLength || bytes.byteLength > MAX_PKPASS_BYTES) throw Error('size')
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength)
  // Locate End of Central Directory (0x06054b50)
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
    if (name.toLowerCase() === 'pass.json') {
      if (uncompSize > MAX_PASS_JSON_BYTES || localOffset + 30 > bytes.byteLength) throw Error('size')
      if (readU32(view, localOffset) !== 0x04034b50) throw Error('zip')
      const lNameLen = readU16(view, localOffset + 26)
      const lExtraLen = readU16(view, localOffset + 28)
      const dataStart = localOffset + 30 + lNameLen + lExtraLen
      const safeEnd = compSize > 0 ? Math.min(bytes.byteLength, dataStart + compSize) : bytes.byteLength
      const chunk = bytes.subarray(dataStart, safeEnd)
      let plain
      if (method === 0) plain = chunk
      else if (method === 8) plain = await inflateRawBytes(chunk)
      else throw Error('compression')
      if (plain.byteLength > MAX_PASS_JSON_BYTES) throw Error('size')
      const text = new TextDecoder('utf-8', { fatal: false }).decode(plain).replace(/^\uFEFF/, '')
      return JSON.parse(text)
    }
  }
  throw Error('missing_pass_json')
}

export function parsePkPassObject(json) {
  if (!json || typeof json !== 'object') throw Error('format')
  const barcodes = Array.isArray(json.barcodes) ? json.barcodes : []
  if (json.barcode && typeof json.barcode === 'object') barcodes.push(json.barcode)
  const firstBarcode = barcodes.find(b => b && typeof b.message === 'string' && b.message.trim())
  const message = firstBarcode ? firstBarcode.message.trim().slice(0, 4096) : ''
  const format = firstBarcode?.format || ''
  const bcbp = message ? parseBcbp(message) : null
  const sem = json.semantics && typeof json.semantics === 'object' ? json.semantics : {}
  const bp = json.boardingPass && typeof json.boardingPass === 'object' ? json.boardingPass : {}
  const allFields = [...(bp.headerFields || []), ...(bp.primaryFields || []), ...(bp.secondaryFields || []), ...(bp.auxiliaryFields || [])]
    .filter(f => f && typeof f === 'object' && f.value != null)
  const findField = re => {
    const hit = allFields.find(f => re.test(String(f.key || '') + ' ' + String(f.label || '')))
    return hit ? String(hit.value).trim() : ''
  }
  const isoClock = s => {
    const m = /T(\d{2}:\d{2})/.exec(String(s || ''))
    return m ? m[1] : ''
  }
  const isoDate = s => {
    const m = /^(\d{4}-\d{2}-\d{2})/.exec(String(s || ''))
    return m ? m[1] : ''
  }
  const flightCode = sem.flightCode || ((sem.airlineCode && sem.flightNumber) ? String(sem.airlineCode) + String(sem.flightNumber) : '')
  const paxName = sem.passengerName && typeof sem.passengerName === 'object'
    ? [sem.passengerName.givenName, sem.passengerName.familyName].filter(Boolean).join(' ').trim()
    : findField(/passenger|name|пассажир/i)
  const seatFromSem = Array.isArray(sem.seats) && sem.seats.length === 1 ? sem.seats[0]?.seatNumber : ''
  const pass = normalizePass({
    number: bcbp?.number || flightCode || findField(/flight|рейс/i),
    from: bcbp?.from || sem.departureAirportCode || '',
    to: bcbp?.to || sem.destinationAirportCode || '',
    date: bcbp?.date || isoDate(sem.currentDepartureDate || sem.originalDepartureDate || json.relevantDate),
    boarding: isoClock(sem.currentBoardingDate || sem.originalBoardingDate) || (/^\d{2}:\d{2}$/.test(findField(/board|посадк/i)) ? findField(/board|посадк/i) : ''),
    passenger: bcbp?.passenger || paxName,
    pnr: bcbp?.pnr || sem.confirmationNumber || findField(/pnr|confirm|бронь/i),
    seat: bcbp?.seat || seatFromSem || findField(/seat|место/i),
    gate: sem.departureGate || findField(/gate|выход|гейт/i),
    terminal: sem.departureTerminal || findField(/terminal|терминал/i),
    cabin: bcbp?.cabin || sem.ticketFareClass || sem.boardingGroup || '',
    raw: message,
    source: 'PKPass',
    barcodeFormat: format,
  })
  if (!pass) throw Error('empty_pass')
  return pass
}

export async function parsePkPassFile(input) {
  return parsePkPassObject(await extractPkPassJson(input))
}

const normNum = n => String(n || '').replace(/\s+/g, '').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/, '$1')

export function parseBcbp(raw) {
  const s = String(raw || '').replace(/[\r\n]+/g, ' ').trim()
  // IATA Resolution 792 format starts with M<legs><name(20)><E><PNR(7)><from(3)><to(3)><carrier(3)><flight(5)><julian(3)><cabin(1)><seat(4)><seq(5)>
  if (s.length < 58 || !/^M[1-9]/.test(s)) return null
  const passenger = s.slice(2, 22).trim()
  const pnr = s.slice(23, 30).trim().toUpperCase()
  const from = s.slice(30, 33).trim().toUpperCase()
  const to = s.slice(33, 36).trim().toUpperCase()
  const carrier = s.slice(36, 39).trim().toUpperCase()
  const flightPart = s.slice(39, 44).trim().toUpperCase()
  const julian = Number(s.slice(44, 47))
  const cabin = s.slice(47, 48).trim().toUpperCase()
  const seatRaw = s.slice(48, 52).trim().toUpperCase()
  const sequence = s.slice(52, 57).trim()
  if (!/^[A-Z]{3}$/.test(from) || !/^[A-Z]{3}$/.test(to)) return null
  const number = normNum(carrier + flightPart)
  const seat = seatRaw.replace(/^0+/, '') || seatRaw
  let date = ''
  if (Number.isInteger(julian) && julian >= 1 && julian <= 366) {
    const year = new Date().getUTCFullYear()
    const dt = new Date(Date.UTC(year, 0, julian))
    date = dt.toISOString().slice(0, 10)
  }
  return {
    passenger,
    pnr,
    from,
    to,
    carrier,
    number,
    date,
    seat,
    cabin,
    sequence,
    raw: s.slice(0, 260),
  }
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
  return {
    id: typeof input.id === 'string' && input.id ? input.id : 'bp-' + Date.now() + '-' + Math.random().toString(36).slice(2, 7),
    number: number || '—',
    from,
    to,
    date: /^\d{4}-\d{2}-\d{2}$/.test(String(input.date || '')) ? input.date : '',
    boarding: /^\d{2}:\d{2}$/.test(String(input.boarding || '')) ? input.boarding : '',
    passenger: String(input.passenger || '').trim().slice(0, 64),
    pnr: String(input.pnr || '').trim().toUpperCase().slice(0, 12),
    seat: String(input.seat || '').trim().toUpperCase().slice(0, 8),
    gate: String(input.gate || '').trim().toUpperCase().slice(0, 8),
    terminal: String(input.terminal || '').trim().toUpperCase().slice(0, 8),
    cabin: String(input.cabin || '').trim().toUpperCase().slice(0, 12),
    source: String(input.source || '').trim().slice(0, 16),
    barcodeFormat: String(input.barcodeFormat || '').trim().slice(0, 24),
    raw: String(input.raw || '').trim().slice(0, 260),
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

export function renderWalletView(container, { getCatalog, getRows, onNotice, onOpenPassViewer }) {
  if (!container) return
  const catalog = getCatalog()
  const rows = getRows()
  let passes = loadPasses()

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
    const bcbpLabel = el(bcbpRow, 'label', 'Вставьте строку IATA BCBP (M1...) или выберите файл .pkpass, .pdf, фото/скриншот')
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

    let pendingImage = undefined
    let pendingPdf = undefined
    let pendingSource = ''
    let pendingFormat = ''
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
        report('PKPass импортирован: ' + parsed.number + (parsed.from && parsed.to ? ' · ' + parsed.from + ' → ' + parsed.to : ''), 'ok')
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

    const fPax = mkField('Пассажир', 'passenger', 'IVANOV IVAN')
    const fTerm = mkField('Терминал', 'terminal', 'A')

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
      imgStatus.textContent = 'BCBP распознан: ' + parsed.number + ' · ' + parsed.from + ' → ' + parsed.to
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
      const reader = new FileReader()
      reader.onload = async () => {
        if (isPdf) {
          pendingPdf = String(reader.result || '')
          pendingImage = undefined
          pendingSource = 'PDF'
          imgStatus.textContent = 'PDF прикреплён: ' + file.name
          return
        }
        pendingImage = String(reader.result || '')
        pendingPdf = undefined
        pendingSource = 'Image'
        imgStatus.textContent = 'Изображение прикреплено: ' + file.name
        // Try native BarcodeDetector when available (Chrome/Android)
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
        number: fNum.value,
        from: fFrom.value,
        to: fTo.value,
        date: fDate.value,
        seat: fSeat.value,
        gate: fGate.value,
        boarding: fBoard.value,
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
      el(empty, 'p', 'Добавьте талон вручную, вставьте строку IATA BCBP или загрузите скриншот QR/PDF417 — он откроется в ярком режиме для сканера.')
      formSum.textContent = 'Добавить первый талон'
      return
    }

    const list = el(container, 'div', '', 'passList')
    for (const pass of passes) {
      const matched = rows.find(r => normNum(r.number) === normNum(pass.number) && (!pass.from || r.from === pass.from) && (!pass.to || r.to === pass.to))
      const airlineName = catalog?.airlines?.[pass.number.slice(0, 2)] || ''
      const brand = airlineBrand(pass.number, airlineName, catalog)
      const card = el(list, 'article', '', 'passCard')
      const top = el(card, 'div', '', 'passTop' + (brand ? ' branded' : ''))
      if (brand) {
        top.style.setProperty('--brand-bg', brand.primary)
        top.style.setProperty('--brand-fg', brand.foreground)
      }
      const left = el(top, 'div', '')
      el(left, 'strong', pass.number)
      if (airlineName) el(left, 'small', airlineName)
      const right = el(top, 'div', '', 'passDate')
      el(right, 'strong', pass.date ? pass.date.split('-').reverse().join('.') : (matched ? wall(matched.departure, catalog?.airports?.[matched.from]?.[2] || 'UTC').slice(0, 10).split('-').reverse().join('.') : '—'))
      if (matched?.status) el(right, 'small', matched.status)

      const route = el(card, 'div', '', 'passRoute')
      el(route, 'b', pass.from || matched?.from || '—')
      el(route, 'span', '✈︎')
      el(route, 'b', pass.to || matched?.to || '—')

      const tiles = el(card, 'div', '', 'passTiles')
      for (const [lbl, val] of [
        ['Место', pass.seat || '—'],
        ['Выход', matched?.gate || pass.gate || '—'],
        ['Терминал', matched?.departureTerminal || pass.terminal || '—'],
        ['Посадка', pass.boarding || '—'],
        ['PNR', pass.pnr || '—'],
      ]) {
        const t = el(tiles, 'div', '')
        el(t, 'small', lbl)
        el(t, 'strong', val)
      }
      if (pass.passenger) el(card, 'small', 'Пассажир: ' + pass.passenger, 'passPax')
      const destCode = pass.to || matched?.to || ''
      const destCountry = catalog?.airports?.[destCode]?.[6] || ''
      const docFold = el(card, 'details', '', 'walletDocCheck')
      el(docFold, 'summary', 'Проверить паспорт / визу (MRZ)')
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
        const check = verifyDocumentAgainstPass(mrz, pass, destCountry)
        el(docOut, 'strong', `${mrz.format} · ${mrz.fullName} · ${mrz.nationality} · №${mrz.number}`)
        el(docOut, 'p', check.name.label, 'docLine ' + check.name.status)
        el(docOut, 'p', check.expiry.label, 'docLine ' + check.expiry.status)
        const visaCls = check.visa.level === 'ok' ? 'ok' : check.visa.level === 'evisa' ? 'warn' : check.visa.level === 'warn' ? 'error' : 'unknown'
        el(docOut, 'p', `Въезд (${mrz.nationalityIso2 || mrz.nationality} → ${destCountry || '—'}): ${check.visa.text}`, 'docLine ' + visaCls)
        if (check.visa.caution) {
          el(docOut, 'p', check.visa.caution, 'docLine warn')
        }
        const iata = el(docOut, 'a', 'Официальная проверка IATA Travel Centre ↗', 'fidsOfficial')
        iata.href = check.iataUrl; iata.target = '_blank'; iata.rel = 'noreferrer'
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
        if (!confirm('Удалить талон ' + pass.number + '?')) return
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
