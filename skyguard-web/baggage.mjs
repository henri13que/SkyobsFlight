// Shared baggage decoding, carrier policy lookup and local baggage tag storage for Web Wallet.
import { airlineByNumericCode } from './pass-enrich.mjs'

export const BAGGAGE_STORAGE_KEY = 'skyobs.baggage.v1'

export const BAGGAGE_KINDS = [
  ['checked', 'Сдаваемый'],
  ['cabin', 'Ручная кладь'],
  ['special', 'Спецбагаж'],
]

export const BAGGAGE_STATUSES = [
  ['home', 'Дома'],
  ['dropped', 'Сдан'],
  ['transit', 'В пути'],
  ['received', 'Получен'],
  ['delayed', 'Задержан'],
]

export const BAGGAGE_RULES = {
  SU: 'https://www.aeroflot.ru/info/baggage/',
  S7: 'https://www.s7.ru/info/baggage/',
  DP: 'https://www.pobeda.aero/information/transport_rules/baggage',
  U6: 'https://www.uralairlines.ru/passengers-info/about/baggage/',
  B2: 'https://belavia.by/baggage/',
  LH: 'https://www.lufthansa.com/us/en/baggage',
  TK: 'https://www.turkishairlines.com/en-int/any-questions/?faqKey=Turkish+Airlines+baggage+policy',
  EK: 'https://www.emirates.com/english/before-you-fly/baggage/',
  QR: 'https://www.qatarairways.com/en/baggage/allowance.html',
  EY: 'https://www.etihad.com/en/fly-etihad/baggage',
  AF: 'https://wwws.airfrance.com/information/bagages',
  KL: 'https://www.klm.com/information/baggage',
  BA: 'https://www.britishairways.com/content/information/baggage-essentials',
  W6: 'https://wizzair.com/en-gb/help-centre/booking-information-and-services/baggage',
  W9: 'https://wizzair.com/en-gb/help-centre/booking-information-and-services/baggage',
  FR: 'https://help.ryanair.com/hc/en-gb/categories/12489112419089-Bag-Rules',
  RK: 'https://help.ryanair.com/hc/en-gb/categories/12489112419089-Bag-Rules',
  U2: 'https://www.easyjet.com/en/help/baggage/cabin-bags',
  FZ: 'https://www.flydubai.com/en/flying-with-us/baggage/',
  G9: 'https://www.airarabia.com/en/baggage-allowance',
  JU: 'https://www.airserbia.com/en/information/baggage',
  VJ: 'https://www.vietjetair.com/en/pages/baggage-service-1600049642029',
}

export function baggageRulesFor(flightNumber) {
  const code = String(flightNumber || '').trim().toUpperCase().slice(0, 2)
  return BAGGAGE_RULES[code] || ''
}

function ruUnit(n, one, few, many) {
  const mod100 = n % 100
  const mod10 = n % 10
  if (mod100 >= 11 && mod100 <= 14) return many
  if (mod10 === 1) return one
  if (mod10 >= 2 && mod10 <= 4) return few
  return many
}

export function formatBaggageRu(raw) {
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean) return 'Не указан в талоне'
  if (clean === 'NIL' || clean === 'NO' || clean === 'NON' || clean === 'NONE' || clean === '0' || clean === '00') {
    return 'Без багажа'
  }
  const mult = /^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$/.exec(clean)
  if (mult) {
    const count = Number(mult[1])
    const amount = Number(mult[2])
    const unit = mult[3]
    if (count === 0 || amount === 0) return 'Без багажа'
    if (unit === 'K' || unit === 'KG' || unit === 'КГ') {
      return `${count} × ${amount} кг (${count * amount} кг)`
    }
    if (unit === 'L' || unit === 'LB' || unit === 'LBS') {
      const approxKg = Math.round(amount * 0.453592)
      return `${count} × ${amount} фунтов (≈ ${approxKg} кг)`
    }
    const total = count * amount
    return `${total} ${ruUnit(total, 'место', 'места', 'мест')}`
  }
  const kg = /^(\d{1,2})\s*(?:K|KG|КГ)$/.exec(clean)
  if (kg) {
    const n = Number(kg[1])
    return n === 0 ? 'Без багажа' : `${n} кг`
  }
  const lb = /^(\d{1,2})\s*(?:L|LB|LBS)$/.exec(clean)
  if (lb) {
    const n = Number(lb[1])
    if (n === 0) return 'Без багажа'
    const approxKg = Math.round(n * 0.453592)
    return `${n} ${ruUnit(n, 'фунт', 'фунта', 'фунтов')} (≈ ${approxKg} кг)`
  }
  const pc = /^(\d{1,2})\s*(?:PC|P)$/.exec(clean)
  if (pc) {
    const n = Number(pc[1])
    if (n === 0) return 'Без багажа'
    return `${n} ${ruUnit(n, 'место', 'места', 'мест')}`
  }
  return String(raw).trim()
}

export function parseBagTag(raw) {
  const digits = String(raw || '').replace(/\D/g, '')
  const plate = digits.length === 10 ? digits : digits.length === 9 ? '0' + digits : ''
  if (!plate) return null
  const airlineCode = plate.slice(1, 4)
  if (airlineCode === '000') return null
  const serial = plate.slice(4, 10)
  const airlineName = airlineByNumericCode(airlineCode)
  return {
    plate,
    leadingDigit: plate[0],
    airlineCode,
    serial,
    airlineName,
    formattedPlate: `${plate.slice(0, 4)} ${plate.slice(4)}`,
  }
}

export function nextBaggageStatus(status) {
  if (status === 'home') return 'dropped'
  if (status === 'dropped') return 'transit'
  if (status === 'transit') return 'received'
  if (status === 'received') return 'home'
  return 'received'
}

export function totalBaggageWeightKg(items) {
  let sum = 0
  for (const item of items || []) {
    const w = Number(item?.weightKg)
    if (Number.isFinite(w) && w > 0 && w <= 200) sum += w
  }
  return Math.round(sum * 10) / 10
}

export function normalizeBaggageItem(raw) {
  if (!raw || typeof raw !== 'object' || !raw.id || !raw.passId) return null
  const kind = BAGGAGE_KINDS.some(([k]) => k === raw.kind) ? raw.kind : 'checked'
  const status = BAGGAGE_STATUSES.some(([k]) => k === raw.status) ? raw.status : 'dropped'
  const parsed = parseBagTag(raw.tagNumber)
  const weight = Number(raw.weightKg)
  return {
    id: String(raw.id).slice(0, 80),
    passId: String(raw.passId).slice(0, 128),
    kind,
    status,
    label: String(raw.label || '').trim().slice(0, 80),
    tagNumber: parsed ? parsed.plate : (String(raw.tagNumber || '').trim().slice(0, 24) || ''),
    weightKg: Number.isFinite(weight) && weight > 0 && weight <= 200 ? Math.round(weight * 10) / 10 : null,
    notes: String(raw.notes || '').trim().slice(0, 180),
    updatedAt: Number.isFinite(Number(raw.updatedAt)) && Number(raw.updatedAt) > 0 ? Number(raw.updatedAt) : Date.now(),
  }
}

export function loadBaggageItems() {
  try {
    const parsed = JSON.parse(localStorage.getItem(BAGGAGE_STORAGE_KEY) || '[]')
    return Array.isArray(parsed) ? parsed.map(normalizeBaggageItem).filter(Boolean) : []
  } catch {
    return []
  }
}

export function saveBaggageItems(items) {
  const clean = (Array.isArray(items) ? items : []).map(normalizeBaggageItem).filter(Boolean)
  try { localStorage.setItem(BAGGAGE_STORAGE_KEY, JSON.stringify(clean)) } catch {}
  return clean
}
