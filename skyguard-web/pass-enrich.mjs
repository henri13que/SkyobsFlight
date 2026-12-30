import { tr, translateText, uiFormat } from './i18n.mjs'

// Zero-network boarding pass enrichment:
// 1) IATA 3-digit airline numeric ticket prefix lookup (validating carrier vs operating carrier)
// 2) Email / PDF / OCR confirmation text extraction (boarding time, zone, baggage, carry-on, e-ticket, self-transfer)
// 3) Offline seat & approximate sun-side heuristic
// 4) Best-effort client-side PDF text extraction (no server uploads)

export const AIRLINE_TICKET_PREFIXES = {
  '001': 'American Airlines',
  '006': 'Delta Air Lines',
  '014': 'Air Canada',
  '016': 'United Airlines',
  '020': 'Lufthansa (Cargo)',
  '045': 'LATAM',
  '055': 'ITA Airways',
  '057': 'Air France',
  '064': 'Czech Airlines',
  '074': 'KLM',
  '075': 'Iberia',
  '079': 'Philippine Airlines',
  '080': 'LOT Polish Airlines',
  '081': 'Qantas',
  '086': 'Air New Zealand',
  '098': 'Air India',
  '105': 'Finnair',
  '112': 'China Eastern',
  '115': 'Air Serbia',
  '117': 'SAS',
  '125': 'British Airways',
  '131': 'Japan Airlines',
  '157': 'Qatar Airways',
  '160': 'Cathay Pacific',
  '176': 'Emirates',
  '180': 'Korean Air',
  '199': 'El Al',
  '205': 'ANA',
  '216': 'UTair',
  '217': 'Thai Airways',
  '220': 'Lufthansa',
  '232': 'Malaysia Airlines',
  '235': 'Turkish Airlines',
  '250': 'Uzbekistan Airways',
  '257': 'Austrian Airlines',
  '262': 'Ural Airlines',
  '265': 'flydubai',
  '297': 'China Airlines',
  '312': 'IndiGo',
  '421': 'S7 Airlines',
  '462': 'Air Astana',
  '469': 'Pobeda',
  '485': 'Pegasus Airlines',
  '512': 'Royal Jordanian',
  '514': 'Air Arabia',
  '555': 'Аэрофлот',
  '607': 'Etihad Airways',
  '618': 'Singapore Airlines',
  '624': 'Pegasus',
  '628': 'Belavia',
  '695': 'EVA Air',
  '724': 'SWISS',
  '738': 'Vietnam Airlines',
  '774': 'EgyptAir',
  '781': 'China Eastern',
  '784': 'China Southern',
  '825': 'AZAL',
  '876': 'Sichuan Airlines',
  '932': 'Virgin Atlantic',
  '988': 'Asiana Airlines',
  '999': 'Air China',
}

export function airlineByNumericCode(code) {
  const clean = String(code || '').replace(/\D/g, '').padStart(3, '0').slice(-3)
  if (!/^\d{3}$/.test(clean) || clean === '000') return ''
  return AIRLINE_TICKET_PREFIXES[clean] || ''
}

// Official IATA Resolution 792 human-readable BCBP field decoders (parity with Android BcbpCodes).
export function bcbpPassengerStatusRu(code) {
  const c = String(code || '').trim().toUpperCase()
  if (!c) return ''
  const map = {
    '0': 'Не зарегистрирован',
    '1': 'Зарегистрирован',
    '2': 'Багаж сдан (без регистрации)',
    '3': 'Зарегистрирован, талон выдан',
    '4': 'Багаж сдан, досмотр пройден',
    '5': 'Не прошёл досмотр',
    '6': 'Ожидание / резерв',
    '7': 'Переоформлен на другой рейс',
    '8': 'Пересадка',
    '9': 'Особый статус',
  }
  return map[c] || c
}

export function bcbpPassengerDescriptionRu(code) {
  const c = String(code || '').trim().toUpperCase()
  if (!c) return ''
  const map = {
    '0': 'Взрослый',
    '1': 'Мужчина',
    '2': 'Женщина',
    '3': 'Ребёнок',
    '4': 'Младенец',
    '5': 'Без места',
    '6': 'Взрослый с младенцем',
    '7': 'Ребёнок без сопровождения',
  }
  return map[c] || c
}

export function bcbpDocCheckStatusRu(code) {
  const c = String(code || '').trim().toUpperCase()
  if (!c) return ''
  const map = {
    '0': 'Не требуется',
    '1': 'Требуется проверка на стойке',
    '2': 'Документы уже проверены',
  }
  return map[c] || c
}

export function bcbpSourceRu(code) {
  const c = String(code || '').trim().toUpperCase()
  if (!c) return ''
  const map = {
    W: 'Веб-сайт',
    M: 'Мобильное приложение',
    K: 'Киоск саморегистрации',
    O: 'Стойка в аэропорту',
    R: 'Удалённая регистрация',
    T: 'Трансферная стойка',
    V: 'По телефону / агентство',
  }
  return map[c] || c
}

export function bcbpDocTypeRu(code) {
  const c = String(code || '').trim().toUpperCase()
  if (!c) return ''
  const map = { B: 'Посадочный талон', I: 'Маршрутная квитанция' }
  return map[c] || c
}

export function localizedBcbpLabel(decode, code, lang) {
  const label = decode(code)
  return label === String(code ?? '').trim().toUpperCase() ? label : translateText(label, lang)
}

const PASS_FIELD_STOP_WORDS = new Set([
  'GATE', 'SEAT', 'TERM', 'TERMINAL', 'BOARD', 'BOARDING', 'TIME', 'GROUP', 'ZONE',
  'FLIGHT', 'DATE', 'SEQ', 'CLASS', 'CABIN', 'FROM', 'TO', 'PNR', 'PASS', 'NAME',
  'BAG', 'BAGGAGE', 'DESK', 'CHECK', 'OPEN', 'CLOSE', 'CLOSES', 'INFO', 'TBD', 'TBA',
  'NONE', 'NULL', 'ВЫХОД', 'ГЕЙТ', 'МЕСТО', 'ТЕРМ', 'ПОСАДКА', 'РЕЙС', 'ЗОНА', 'ГРУППА',
])

export function sanitizePassTerminal(raw) {
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean || PASS_FIELD_STOP_WORDS.has(clean)) return ''
  return /^(?:T?[0-9]{1,2}[A-Z]?|[A-Z]{1,2}|INTL|DOM)$/.test(clean) ? clean : ''
}

export function sanitizePassGate(raw, seat = '') {
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean || PASS_FIELD_STOP_WORDS.has(clean)) return ''
  if (!/^[A-Z]?\d{1,3}[A-Z]?$/.test(clean)) return ''
  const normSeat = String(seat || '').trim().toUpperCase().replace(/^0+/, '')
  if (normSeat && clean.replace(/^0+/, '') === normSeat) return ''
  return clean
}

export function parsePassText(rawText, knownSeat = '') {
  const text = String(rawText || '')
  if (!text.trim()) return null
  const out = {}

  // 13-digit e-ticket (e.g. 555-1234567890 or 421 2412345678)
  const etkt = /\b(\d{3})[\s-]?(\d{10})\b/.exec(text)
  if (etkt) {
    out.eTicket = `${etkt[1]}-${etkt[2]}`
    out.airlineNumericCode = etkt[1]
    out.validatingCarrier = airlineByNumericCode(etkt[1])
  }

  // Boarding time / ends
  const board = /(?:посадк[аи]\s*(?:до|в|с)?|boarding(?:\s*(?:time|ends|at|starts))?)[:\s]*(\d{1,2}:\d{2})/i.exec(text)
  if (board) out.boarding = board[1].padStart(5, '0')

  // Boarding group / zone
  const grp = /(?:групп[аы]\s*посадки|зон[аы]\s*посадки|boarding\s*(?:group|zone)|group|zone)[ \t:#-]*([A-Z0-9]{1,4})/i.exec(text)
  if (grp && !PASS_FIELD_STOP_WORDS.has(grp[1].toUpperCase())) out.boardingGroup = grp[1].toUpperCase()

  // Checked baggage (e.g. 23 кг, 23kg, 1PC, 2x23kg)
  const bag = /(?:багаж|checked\s*bag(?:gage)?|baggage)[:\s]*([0-9]+\s*(?:x\s*[0-9]+\s*)?(?:кг|kg|pc|шт|мест[ао]?))/i.exec(text)
    || /\b([1-3]PC|[1-3]\s*[x×]\s*\d{2}\s*(?:кг|kg))\b/i.exec(text)
  if (bag) out.baggage = bag[1].replace(/\s+/g, ' ').trim().toUpperCase()

  // Carry-on / cabin bag
  const carry = /(?:ручная\s*кладь|carry[\s-]*on|cabin\s*bag)[:\s]*(\d{1,2}\s*(?:кг|kg|pc))/i.exec(text)
  if (carry) out.carryOn = carry[1].replace(/\s+/g, ' ').trim().toUpperCase()

  // Fare code / family (e.g. Тариф: YFLEX, Fare basis: SOWRU)
  const fare = /(?:тариф|fare(?:\s*basis|\s*code|\s*class)?)[ \t:]*([A-Z0-9]{2,10})/i.exec(text)
  if (fare && !PASS_FIELD_STOP_WORDS.has(fare[1].toUpperCase())) out.fareCode = fare[1].toUpperCase()

  // Gate & Terminal (ignore column headers like "TERMINAL GATE" and never steal seat as gate)
  const seatMatch = /(?:место|seat)[ \t:#-]*(\d{1,2}[A-K])\b/i.exec(text)
  const detectedSeat = knownSeat || (seatMatch ? seatMatch[1] : '')
  const gate = /(?:выход|гейт|gate)[ \t:#-]*([A-Z]?\d{1,3}[A-Z]?)\b/i.exec(text)
  const cleanGate = gate ? sanitizePassGate(gate[1], detectedSeat) : ''
  if (cleanGate) out.gate = cleanGate
  const term = /(?:терминал|terminal)[ \t:#-]*([A-Z0-9]{1,4})\b/i.exec(text)
  const cleanTerm = term ? sanitizePassTerminal(term[1]) : ''
  if (cleanTerm) out.terminal = cleanTerm

  // PNR / Booking reference
  const pnr = /(?:pnr|код\s*брони(?:рования)?|бронь|booking\s*(?:ref|code)|confirmation)[:\s#-]*([A-Z0-9]{5,8})\b/i.exec(text)
  if (pnr) out.pnr = pnr[1].toUpperCase()

  // Ticket continuity hint (crucial for transit visas!)
  if (/(self[\s-]*transfer|самостоятельн\w*\s*пересадк|отдельн\w*\s*билет|separate\s*tickets?|не\s*единый\s*билет|kiwi\.com|re-check\s*baggage|забрать\s*и\s*сдать\s*багаж)/i.test(text)) {
    out.ticketLinkType = 'self_transfer'
  } else if (/(единый\s*билет|single\s*ticket|through[\s-]*check|сквозн\w*\s*регистрац|interline)/i.test(text)) {
    out.ticketLinkType = 'single'
  }

  // SSSS / security screening hint
  if (/\bSSSS\b/i.test(text)) out.securityScreening = 'SSSS (допконтроль)'

  return Object.keys(out).length ? out : null
}

function toRad(d) { return d * Math.PI / 180 }
function toDeg(r) { return r * 180 / Math.PI }

function initialBearing(lat1, lon1, lat2, lon2) {
  const p1 = toRad(lat1), p2 = toRad(lat2), dl = toRad(lon2 - lon1)
  const y = Math.sin(dl) * Math.cos(p2)
  const x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl)
  return (toDeg(Math.atan2(y, x)) + 360) % 360
}

// Lightweight solar azimuth estimate for midpoint of the flight.
function approxSolarAzimuth(lat, lon, tsMs) {
  const d = new Date(tsMs)
  const start = Date.UTC(d.getUTCFullYear(), 0, 1)
  const doy = Math.floor((tsMs - start) / 86400000) + 1
  const utcHours = d.getUTCHours() + d.getUTCMinutes() / 60
  const decl = toRad(-23.44 * Math.cos(2 * Math.PI * (doy + 10) / 365))
  const solarTime = (utcHours + lon / 15 + 24) % 24
  const hourAngle = toRad((solarTime - 12) * 15)
  const latR = toRad(lat)
  const elev = Math.asin(Math.max(-1, Math.min(1, Math.sin(latR) * Math.sin(decl) + Math.cos(latR) * Math.cos(decl) * Math.cos(hourAngle))))
  if (elev < toRad(-2)) return { night: true, azimuth: 0 }
  const y = -Math.sin(hourAngle)
  const x = Math.tan(decl) * Math.cos(latR) - Math.sin(latR) * Math.cos(hourAngle)
  return { night: false, azimuth: (toDeg(Math.atan2(y, x)) + 360) % 360 }
}

function detectCabinLayout(model) {
  const m = String(model || '').trim().toUpperCase()
  if (!m) return 'unknown'
  if (/\b(E170|E175|E190|E195|E290|E295|E75|E90|E95|ERJ|CRJ|ATR|DH8|Q400|DHC)\b/.test(m) || m.includes('EMBRAER')) return 'regional_2_2'
  if (/\b(A220|BCS|RRJ|SSJ|B717|MD-?8|MD-?9)\b/.test(m) || m.includes('SUPERJET')) return 'regional_2_3'
  if (/\b(A318|A319|A320|A321|318|319|320|321|A19N|A20N|A21N|B73[0-9]|73[3-9]|B3[789]M|737|738|739|B75[237]|75[237]|MC-?21|MS-?21|TU-?204|TU-?214)\b/.test(m)) return 'narrow_3_3'
  if (/\b(A33[02389]|33[02389]|A34[0-9]|34[0-9]|A35[09K]|35[09K]|A38[08]|38[08]|B74[0-9]|74[478]|B76[0-9]|76[2347]|B77[0-9W]|77[237W]|B78[0-9X]|78[789X])\b/.test(m)) return 'wide'
  return 'unknown'
}

export function isConfirmedWindowSeat(seat, aircraftModel = '') {
  const s = String(seat || '').trim().toUpperCase().replace(/^0+/, '')
  const m = /^(\d{1,2})([A-K])$/.exec(s)
  if (!m) return false
  const col = m[2]
  const layout = detectCabinLayout(aircraftModel)
  if (layout === 'regional_2_2') return col === 'A' || col === 'D'
  if (layout === 'regional_2_3' || layout === 'narrow_3_3') return col === 'A' || col === 'F'
  if (layout === 'wide') return col === 'A' || col === 'K'
  return false
}

export function describeSeat(seat, fromPort = null, toPort = null, depMs = 0, aircraftModel = '', aircraftReg = '', lang = 'ru') {
  const s = String(seat || '').trim().toUpperCase().replace(/^0+/, '')
  const m = /^(\d{1,2})([A-K])$/.exec(s)
  if (!m) return null
  const col = m[2]
  const layout = detectCabinLayout(aircraftModel)
  const loc = (ru, en) => tr(ru, en, lang)
  let position
  if (layout === 'regional_2_2') {
    position = (col === 'A' || col === 'D') ? loc('окно', 'window')
      : (col === 'B' || col === 'C') ? loc('проход', 'aisle')
        : uiFormat(loc('место %1$s', 'seat %1$s'), col)
  } else if (layout === 'regional_2_3') {
    position = (col === 'A' || col === 'F') ? loc('окно', 'window')
      : col === 'E' ? loc('у окна / середина', 'window / middle')
        : (col === 'C' || col === 'D') ? loc('проход', 'aisle')
          : loc('середина / проход', 'middle / aisle')
  } else if (layout === 'narrow_3_3') {
    position = (col === 'A' || col === 'F') ? loc('окно', 'window')
      : (col === 'B' || col === 'E') ? loc('середина', 'middle')
        : (col === 'C' || col === 'D') ? loc('проход', 'aisle')
          : uiFormat(loc('место %1$s', 'seat %1$s'), col)
  } else if (layout === 'wide') {
    position = (col === 'A' || col === 'K') ? loc('окно', 'window')
      : (col === 'C' || col === 'D' || col === 'G' || col === 'H') ? loc('проход', 'aisle')
        : (col === 'E' || col === 'F') ? loc('середина', 'middle')
          : loc('середина / окно (зависит от компоновки)', 'middle / window (layout varies)')
  } else {
    position = (col === 'A' || col === 'F' || col === 'K') ? loc('окно', 'window')
      : (col === 'C' || col === 'D' || col === 'G' || col === 'H') ? loc('проход (или у окна на малых бортах)', 'aisle (or window on small jets)')
        : loc('середина', 'middle')
  }
  const side = layout === 'regional_2_2'
    ? (col <= 'B' ? 'left' : 'right')
    : layout === 'wide'
      ? (col <= 'C' ? 'left' : col >= 'H' ? 'right' : 'center')
      : (col <= 'C' ? 'left' : 'right')
  const sideLabel = side === 'left'
    ? loc('левый борт', 'left side')
    : side === 'right'
      ? loc('правый борт', 'right side')
      : loc('центральный блок', 'center block')

  let sunNote = ''
  if (side !== 'center' && fromPort && toPort && Number.isFinite(fromPort[3]) && Number.isFinite(toPort[3]) && Number.isFinite(depMs) && depMs > 0) {
    const brg = initialBearing(fromPort[3], fromPort[4], toPort[3], toPort[4])
    const midLat = (fromPort[3] + toPort[3]) / 2
    const midLon = (fromPort[4] + toPort[4]) / 2
    const sun = approxSolarAzimuth(midLat, midLon, depMs + 3600000)
    if (sun.night) {
      sunNote = loc('в полёте темно', 'night flight')
    } else {
      const rel = ((sun.azimuth - brg) + 360) % 360
      if (rel > 20 && rel < 160) {
        sunNote = side === 'right' ? loc('солнце справа (в окно)', 'sun on right (window)') : loc('тень (солнце с другого борта)', 'shade (sun on opposite side)')
      } else if (rel > 200 && rel < 340) {
        sunNote = side === 'left' ? loc('солнце слева (в окно)', 'sun on left (window)') : loc('тень (солнце с другого борта)', 'shade (sun on opposite side)')
      } else {
        sunNote = loc('солнце по курсу / сзади', 'sun ahead / behind')
      }
    }
  }

  const modelTrim = String(aircraftModel || '').trim()
  const regTrim = String(aircraftReg || '').trim()
  const sourceTag = regTrim && modelTrim
    ? uiFormat(loc('подтверждено: %1$s (%2$s)', 'confirmed: %1$s (%2$s)'), regTrim, modelTrim)
    : regTrim
      ? uiFormat(loc('подтверждено по борту %1$s', 'confirmed tail %1$s'), regTrim)
      : modelTrim
        ? uiFormat(loc('предполагаемый борт: %1$s', 'estimated aircraft: %1$s'), modelTrim)
        : loc('приблизительно, тип борта пока неизвестен', 'approx., aircraft type unknown')

  return {
    position,
    side,
    sunNote,
    layout,
    confirmed: Boolean(regTrim),
    label: [position, sideLabel, sunNote].filter(Boolean).join(' · ') + ' · ' + sourceTag,
  }
}

export async function extractPdfTextBestEffort(input) {
  const {readDocument}=await import('./document-reader.mjs')
  try{return (await readDocument(input)).text}catch{return ''}
}
