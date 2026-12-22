// Pure local ICAO 9303 MRZ parser & boarding-pass document verifier.
// Ported from PassportTap/src/main/java/local/passporttap/Mrz.java.
// Runs 100% locally in the browser; passport data is never uploaded anywhere.

import { RU_CONSERVATIVE_CAUTION, evaluateDestination, getVisaRules } from './visa.mjs'
export { RU_CONSERVATIVE_CAUTION }

const ISO3_TO_ISO2 = {
  RUS: 'RU', TUR: 'TR', ARE: 'AE', QAT: 'QA', GBR: 'GB', FRA: 'FR', DEU: 'DE',
  NLD: 'NL', ESP: 'ES', ITA: 'IT', GRC: 'GR', AUT: 'AT', CHE: 'CH', PRT: 'PT',
  CYP: 'CY', SRB: 'RS', MNE: 'ME', GEO: 'GE', ARM: 'AM', AZE: 'AZ', KAZ: 'KZ',
  UZB: 'UZ', BLR: 'BY', EGY: 'EG', ISR: 'IL', USA: 'US', CAN: 'CA', THA: 'TH',
  SGP: 'SG', HKG: 'HK', JPN: 'JP', KOR: 'KR', CHN: 'CN', VNM: 'VN', IDN: 'ID',
  MDV: 'MV', LKA: 'LK', IND: 'IN', AUS: 'AU', NZL: 'NZ', FJI: 'FJ', BRA: 'BR',
  MEX: 'MX', FIN: 'FI', NOR: 'NO', SWE: 'SE', ISL: 'IS', POL: 'PL', CZE: 'CZ',
  HUN: 'HU', HRV: 'HR', BGR: 'BG', ROU: 'RO', UKR: 'UA', KGZ: 'KG', TJK: 'TJ',
  TKM: 'TM', MDA: 'MD', MYS: 'MY', PHL: 'PH',
}

const SCHENGEN = new Set(['FR', 'DE', 'NL', 'ES', 'IT', 'GR', 'AT', 'CH', 'PT', 'FI', 'NO', 'SE', 'IS', 'PL', 'CZ', 'HU', 'HR', 'BG', 'RO'])

// Zero-network baseline entry guidance for common passports (always verify in IATA Timatic).
const RU_RULES = {
  TR: ['ok', 'Без визы до 60 дн. (суммарно до 90 дн. за 180 дн.)'],
  AE: ['ok', 'Без визы до 90 дн.'],
  QA: ['ok', 'Без визы до 90 дн.'],
  RS: ['ok', 'Без визы до 30 дн.'],
  ME: ['ok', 'Без визы до 30 дн.'],
  GE: ['ok', 'Без визы до 365 дн.'],
  AM: ['ok', 'Без визы до 180 дн.'],
  AZ: ['ok', 'Без визы до 90 дн.'],
  KZ: ['ok', 'Без визы до 90 дн.'],
  UZ: ['ok', 'Без визы (регистрация в течение 15 дн.)'],
  BY: ['ok', 'Без визы'],
  IL: ['ok', 'Без визы до 90 дн. (может требоваться ETA-IL)'],
  TH: ['ok', 'Без визы до 60 дн.'],
  VN: ['ok', 'Без визы до 45 дн.'],
  HK: ['ok', 'Без визы до 14 дн.'],
  MV: ['ok', 'Виза по прилёту до 30 дн.'],
  KR: ['evisa', 'Требуется электронное разрешение K-ETA / виза'],
  EG: ['evisa', 'Виза по прилёту / e-Visa (Синайский штамп 15 дн. без визы)'],
  IN: ['evisa', 'Требуется e-Visa или виза заранее'],
  LK: ['evisa', 'Требуется ETA / электронная виза'],
  ID: ['evisa', 'Виза по прилёту (VOA) или e-VOA на 30 дн.'],
  CN: ['evisa', 'Безвизовый транзит 24/240 ч при соблюдении условий; для въезда проверьте правила'],
  SG: ['warn', 'Нужна виза (безвизовый транзит VFTF до 96 ч с билетом в третью страну)'],
  GB: ['warn', 'Нужна виза Великобритании (включая транзит; возможна DATV / исключения)'],
  US: ['warn', 'Нужна виза США (безвизового транзита нет)'],
  CA: ['warn', 'Нужна виза Канады (включая транзит)'],
  JP: ['warn', 'Нужна виза Японии заранее'],
  AU: ['warn', 'Нужна виза Австралии (включая транзит)'],
  NZ: ['warn', 'Нужна виза Новой Зеландии (включая транзит)'],
  CY: ['warn', 'Нужна национальная виза Кипра или действующая многократная Шенген'],
  RU: ['ok', 'Внутренний рейс / гражданин РФ'],
}

export function iso3ToIso2(code) {
  const c = String(code || '').trim().toUpperCase()
  return ISO3_TO_ISO2[c] || (c.length === 2 ? c : '')
}

function cleanMrz(s) {
  return String(s || '').replace(/<+/g, ' ').trim()
}

function numericMrz(s) {
  return String(s || '')
    .replaceAll('O', '0')
    .replaceAll('I', '1')
    .replaceAll('B', '8')
    .replaceAll('S', '5')
    .replaceAll('Z', '2')
}

function mrzCheckValid(str, checkChar) {
  const weights = [7, 3, 1]
  let sum = 0
  for (let i = 0; i < str.length; i++) {
    const ch = str[i]
    let val = 0
    if (ch >= '0' && ch <= '9') val = ch.charCodeAt(0) - 48
    else if (ch >= 'A' && ch <= 'Z') val = ch.charCodeAt(0) - 55
    else if (ch !== '<') return false
    sum += val * weights[i % 3]
  }
  return numericMrz(checkChar) === String(sum % 10)
}

function parseMrzDate(yyMMdd, isBirth, today = new Date()) {
  if (!/^\d{6}$/.test(yyMMdd)) return null
  let y = 2000 + Number(yyMMdd.slice(0, 2))
  const m = Number(yyMMdd.slice(2, 4))
  const d = Number(yyMMdd.slice(4, 6))
  if (m < 1 || m > 12 || d < 1 || d > 31) return null
  const dt = new Date(Date.UTC(y, m - 1, d))
  if (dt.getUTCMonth() !== m - 1 || dt.getUTCDate() !== d) return null
  if (isBirth ? dt.getTime() > today.getTime() : y > today.getUTCFullYear() + 30) {
    y -= 100
  }
  const iso = `${String(y).padStart(4, '0')}-${String(m).padStart(2, '0')}-${String(d).padStart(2, '0')}`
  const display = `${String(d).padStart(2, '0')}.${String(m).padStart(2, '0')}.${y}`
  return { iso, display, ms: Date.UTC(y, m - 1, d) }
}

function readMrzFields(names, doc, line, dobOff, expOff, format, issuer, nationality, today) {
  const parts = names.split('<<')
  if (parts.length < 2) return null
  const family = cleanMrz(parts[0])
  const given = cleanMrz(parts[1])
  if (!/^[A-Z ]+$/.test(family) || !/^[A-Z ]+$/.test(given)) return null
  const number = doc.slice(0, 9)
  if (!/^[A-Z0-9]+<*$/.test(number)) return null
  const birthRaw = numericMrz(line.slice(dobOff, dobOff + 6))
  const expiryRaw = numericMrz(line.slice(expOff, expOff + 6))
  if (!mrzCheckValid(number, doc[9]) || !mrzCheckValid(birthRaw, line[dobOff + 6]) || !mrzCheckValid(expiryRaw, line[expOff + 6])) {
    return null
  }
  const birth = parseMrzDate(birthRaw, true, today)
  const expiry = parseMrzDate(expiryRaw, false, today)
  if (!birth || !expiry) return null
  const natClean = cleanMrz(nationality)
  const issClean = cleanMrz(issuer)
  return {
    given,
    family,
    fullName: `${family} ${given}`.trim(),
    birthDate: birth.iso,
    birthDisplay: birth.display,
    number: number.replaceAll('<', ''),
    expiryDate: expiry.iso,
    expiryDisplay: expiry.display,
    expiryMs: expiry.ms,
    format,
    issuer: issClean,
    nationality: natClean,
    nationalityIso2: iso3ToIso2(natClean),
  }
}

export function parseMrz(raw, today = new Date()) {
  const lines = String(raw || '')
    .toUpperCase()
    .split(/\r?\n/)
    .map(l => l.replaceAll('«', '<<').replaceAll('‹', '<').replace(/[^A-Z0-9<]/g, ''))
    .filter(l => l.length >= 4 && !/^<+$/.test(l))
  for (let i = 0; i + 1 < lines.length; i++) {
    const a = lines[i], b = lines[i + 1]
    const type = a[0]
    const isCard = 'IAC'.includes(type)
    if (!isCard && type !== 'P' && type !== 'V') continue
    if (isCard && a.length >= 15 && b.length >= 15 && i + 2 < lines.length) {
      const res = readMrzFields(lines[i + 2], a.slice(5, 15), b, 0, 8, 'TD1', a.slice(2, 5), b.length >= 18 ? b.slice(15, 18) : '', today)
      if (res) return res
    }
    if (a.length < 8 || b.length < 28) continue
    const fmt = isCard ? 'TD2' : type === 'P' ? 'TD3' : Math.max(a.length, b.length) > 36 ? 'MRV-A' : Math.max(a.length, b.length) === 36 ? 'MRV-B' : 'MRV'
    const res = readMrzFields(a.slice(5), b.slice(0, 10), b, 13, 21, fmt, a.slice(2, 5), b.slice(10, 13), today)
    if (res) return res
  }
  return null
}

function normNameTokens(str) {
  return String(str || '')
    .toUpperCase()
    .replace(/\b(MR|MRS|MS|MISS|MSTR|DR|PROF)\b/g, '')
    .replace(/[^A-Z ]/g, ' ')
    .split(/\s+/)
    .filter(Boolean)
}

export function matchPassengerName(mrz, passengerName) {
  if (!mrz || !passengerName) return { status: 'unknown', label: 'Имя на посадочном не указано' }
  const paxTokens = normNameTokens(passengerName)
  if (!paxTokens.length) return { status: 'unknown', label: 'Имя на посадочном не указано' }
  const famTokens = normNameTokens(mrz.family)
  const givTokens = normNameTokens(mrz.given)
  const famHit = famTokens.some(t => paxTokens.some(p => p === t || p.startsWith(t) || t.startsWith(p)))
  const givHit = givTokens.some(t => paxTokens.some(p => p === t || p.startsWith(t) || t.startsWith(p)))
  if (famHit && givHit) return { status: 'ok', label: 'Имя и фамилия совпадают с посадочным' }
  if (famHit) return { status: 'warn', label: 'Совпадает фамилия, проверьте имя (возможно усечено)' }
  return { status: 'error', label: `Несовпадение имени: в документе ${mrz.fullName}, в талоне ${passengerName}` }
}

export function checkVisaRequirement(passportIso2, destIso2, profile = null) {
  const nat = String(passportIso2 || '').toUpperCase()
  const dst = String(destIso2 || '').toUpperCase()
  if (!nat || !dst) return { level: 'unknown', text: 'Проверьте правила въезда в IATA Travel Centre', caution: nat === 'RU' ? RU_CONSERVATIVE_CAUTION : '' }
  if (nat === dst) return { level: 'ok', text: 'Гражданин страны назначения (внутренний въезд)', caution: '' }
  if (SCHENGEN.has(nat) && SCHENGEN.has(dst)) return { level: 'ok', text: 'Свободный въезд внутри Шенгена', caution: '' }
  if (nat === 'RU') {
    const rules = getVisaRules()
    if (rules && profile) {
      const ev = evaluateDestination({ profile: { ...profile, citizenships: [nat] }, destCountry: dst, rulesData: rules })
      if (ev) {
        const mappedLevel = ev.level === 'error' ? 'warn' : ev.level === 'ok' ? 'ok' : ev.badge.includes('e-Visa') || ev.badge.includes('прилёту') ? 'evisa' : 'warn'
        return { level: mappedLevel, text: ev.detail, caution: ev.caution }
      }
    }
    if (SCHENGEN.has(dst)) {
      return {
        level: 'warn',
        text: 'Нужна шенгенская виза заранее (проверьте тип паспорта 10/5 лет, срок и мульти-въезд; при транзите часто отказывают в посадке без визы)',
        caution: RU_CONSERVATIVE_CAUTION,
      }
    }
    const hit = RU_RULES[dst]
    if (hit) return { level: hit[0], text: hit[1], caution: dst === 'RU' ? '' : RU_CONSERVATIVE_CAUTION }
    return { level: 'unknown', text: `Справочных правил для ${nat} → ${dst} нет — проверьте в IATA Travel Centre`, caution: RU_CONSERVATIVE_CAUTION }
  }
  return { level: 'unknown', text: `Справочных правил для ${nat} → ${dst} нет — проверьте в IATA Travel Centre`, caution: '' }
}

export function verifyDocumentAgainstPass(mrz, pass, destCountryIso2 = '', profile = null) {
  if (!mrz) return null
  const refDateMs = pass?.date && /^\d{4}-\d{2}-\d{2}$/.test(pass.date)
    ? Date.parse(pass.date + 'T00:00:00Z')
    : Date.now()
  const daysLeft = Math.floor((mrz.expiryMs - refDateMs) / 86400000)
  const expiry = daysLeft < 0
    ? { status: 'error', label: `Документ просрочен на дату рейса (${mrz.expiryDisplay})` }
    : daysLeft < 183
      ? { status: 'warn', label: `До окончания менее 6 мес. (${daysLeft} дн., до ${mrz.expiryDisplay}) — проверьте требования страны` }
      : { status: 'ok', label: `Действителен до ${mrz.expiryDisplay} (запас ${daysLeft} дн.)` }
  const name = matchPassengerName(mrz, pass?.passenger)
  const visa = checkVisaRequirement(mrz.nationalityIso2, destCountryIso2, profile)
  return { mrz, expiry, name, visa, iataUrl: 'https://www.iatatravelcentre.com/' }
}
