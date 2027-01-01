// Local-only passenger documents profile & Option A conservative RU-first visa evaluator.
// Never stores passport number, full name, or photos. Never sends profile data to any server.

import { tr, getWebLang } from './i18n.mjs'
import { STORAGE_KEYS, writeLocalItem } from './storage-io.mjs'

const visaLabels = {
  'ru': ["Визы и документы", "Только для граждан России", "Доступно только на русском и английском языках.", "Сведения справочные. Перед поездкой проверьте правила в консульстве."],
  'en': ["Visas and documents", "For Russian citizens only", "Available only in Russian and English.", "For reference only. Check the rules with the consulate before travelling."],
  'de': ["Visa und Dokumente", "Nur für russische Staatsangehörige", "Nur auf Russisch und Englisch verfügbar.", "Die Angaben dienen der Orientierung. Bitte vor der Reise die Regeln beim Konsulat prüfen."],
  'es': ["Visados y documentos", "Solo para ciudadanos de Rusia", "Disponible solo en ruso e inglés.", "Información orientativa. Consulta las normas con el consulado antes de viajar."],
  'hr': ["Vize i dokumenti", "Samo za državljane Rusije", "Dostupno samo na ruskom i engleskom jeziku.", "Podaci su informativni. Prije putovanja provjerite pravila u konzulatu."],
  'sr-Latn': ["Vize i dokumenti", "Samo za državljane Rusije", "Dostupno samo na ruskom i engleskom jeziku.", "Podaci su informativni. Pre putovanja proverite pravila u konzulatu."],
  'sr': ["Визе и документи", "Само за држављане Русије", "Доступно само на руском и енглеском језику.", "Подаци су информативни. Пре путовања проверите правила у конзулату."],
  'cnr-Latn': ["Vize i dokumenti", "Samo za državljane Rusije", "Dostupno samo na ruskom i engleskom jeziku.", "Podaci su informativni. Prije putovanja provjerite pravila u konzulatu."],
  'bs': ["Vize i dokumenti", "Samo za državljane Rusije", "Dostupno samo na ruskom i engleskom jeziku.", "Podaci su informativni. Prije putovanja provjerite pravila u konzulatu."],
  'cnr-Cyrl': ["Визе и документи", "Само за држављане Русије", "Доступно само на руском и енглеском језику.", "Подаци су информативни. Прије путовања провјерите правила у конзулату."],
}
export const visaAvailable = (lang = getWebLang()) => lang === 'ru' || lang === 'en'
export function visaScope(lang = getWebLang()) {
  const [title, citizens, languages, notice] = visaLabels[lang] || visaLabels.en
  return {title, citizens, languages, notice}
}

export const DOCS_PROFILE_KEY = STORAGE_KEYS.DOCS_PROFILE
export const IATA_TIMATIC_URL = 'https://www.iatatravelcentre.com/'
export const VISA_OPTIONS = [
  ['SCHENGEN', 'Шенген'],
  ['US', 'США (US)'],
  ['GB', 'Великобритания (GB)'],
  ['CA', 'Канада (CA)'],
  ['JP', 'Япония (JP)'],
  ['AU', 'Австралия (AU)'],
  ['NZ', 'Новая Зеландия (NZ)'],
]

// Reference benefits ONLY for visas & residence permits (NOT passports).
// Conservative RU-first wording: always remind to confirm entry rules in IATA Timatic.
export const VISA_BENEFITS_RU = {
  SCHENGEN: {
    title: 'Что даёт виза / ВНЖ Шенгена',
    points: [
      'Свободный въезд и транзит внутри стран Шенгена (учитывайте мульти-въезд, срок 90/180 и тип паспорта РФ 10 л. био / 5 л.).',
      'Часто упрощает въезд (для действующей многократной визы / ВНЖ): Кипр, Черногория (до 30 дн.), Албания, Мексика, Босния и Герцеговина, Северная Македония.',
      'ВНЖ страны Шенгена также даёт право возвращаться и транзитить без отдельной ATV; по краткосрочной визе проверяйте срок действия и первый въезд.',
    ],
  },
  US: {
    title: 'Что даёт виза / ВНЖ США',
    points: [
      'Въезд и любой транзит через США (без визы транзита в США нет).',
      'По действующей многократной визе / грин-карте часто доступен безвизовый въезд: Черногория (до 30 дн. — критично после отмены безвиза с 01.11.2026!), Албания (до 90 дн., если виза уже использована), Мексика (до 180 дн.), Коста-Рика, Панама, Колумбия, Филиппины (до 14 дн.), Северная Македония.',
      'Транзит: освобождает от британской DATV при едином airside-билете через UK и подходит для VFTF в Сингапуре (до 96 ч).',
      'Примечание по Аланье (Турция): для граждан РФ въезд в Турцию до 60 дн. уже безвизовый по паспорту; виза США полезна на сложных стыковках.',
    ],
  },
  GB: {
    title: 'Что даёт виза / ВНЖ Великобритании',
    points: [
      'Въезд и транзит через Великобританию (включая смену аэропорта LHR ↔ LGW ↔ STN).',
      'Часто упрощает въезд (для действующей мульти-визы / ВНЖ): Албания, Черногория (до 30 дн.), Мексика, Северная Македония, Босния и Герцеговина, Ирландия (только при соблюдении условий UK-программы).',
      'Подходит для транзита VFTF в Сингапуре (до 96 ч).',
    ],
  },
  CA: {
    title: 'Что даёт виза / ВНЖ Канады',
    points: [
      'Въезд и любой транзит через Канаду.',
      'Часто упрощает въезд: Мексика, Коста-Рика, Панама, Албания, Черногория (до 30 дн.), Филиппины (до 14 дн.), Северная Македония, Южная Корея (транзит при соблюдении условий).',
      'Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).',
    ],
  },
  JP: {
    title: 'Что даёт виза / ВНЖ Японии',
    points: [
      'Въезд и транзит через Японию (включая смену аэропорта HND ↔ NRT).',
      'Часто упрощает въезд (проверяйте актуальность для однократной/мульти): Мексика, Филиппины (до 14 дн.), Албания, Черногория.',
      'Подходит для транзита VFTF в Сингапуре (до 96 ч).',
    ],
  },
  AU: {
    title: 'Что даёт виза / ВНЖ Австралии',
    points: [
      'Въезд и любой транзит через Австралию (без визы airside-транзита нет).',
      'Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).',
    ],
  },
  NZ: {
    title: 'Что даёт виза / ВНЖ Новой Зеландии',
    points: [
      'Въезд и любой транзит через Новую Зеландию (без визы airside-транзита нет).',
      'Транзит: освобождает от британской DATV (airside UK) и подходит для VFTF в Сингапуре (до 96 ч).',
    ],
  },
}

const VISA_BENEFITS_EN = {
  SCHENGEN: {
    title: 'What a Schengen visa or residence permit gives you',
    points: [
      'Free entry and transit within the Schengen countries (mind multiple entry, the 90/180 rule and the Russian passport type: 10-year biometric or 5-year).',
      'Often eases entry (with a valid multiple-entry visa or residence permit): Cyprus, Montenegro (up to 30 days), Albania, Mexico, Bosnia and Herzegovina, North Macedonia.',
      'A Schengen residence permit also lets you return and transit without a separate ATV. With a short-stay visa, check its validity and the first entry.',
    ],
  },
  US: {
    title: 'What a US visa or residence permit gives you',
    points: [
      'Entry to and any transit through the US (the US has no visa-free transit).',
      'A valid multiple-entry visa or green card often allows visa-free entry: Montenegro (up to 30 days, critical after visa-free entry ends on 1 November 2026!), Albania (up to 90 days if the visa has already been used), Mexico (up to 180 days), Costa Rica, Panama, Colombia, the Philippines (up to 14 days), North Macedonia.',
      'Transit: exempts you from the British DATV on a single airside ticket through the UK and qualifies for VFTF in Singapore (up to 96 h).',
      'Note on Alanya (Turkey): Russian citizens can already enter Turkey visa-free for up to 60 days on a passport. A US visa helps with complex connections.',
    ],
  },
  GB: {
    title: 'What a UK visa or residence permit gives you',
    points: [
      'Entry to and transit through the UK (including a change of airport LHR ↔ LGW ↔ STN).',
      'Often eases entry (with a valid multiple-entry visa or residence permit): Albania, Montenegro (up to 30 days), Mexico, North Macedonia, Bosnia and Herzegovina, Ireland (only under the terms of the UK programme).',
      'Qualifies for VFTF transit in Singapore (up to 96 h).',
    ],
  },
  CA: {
    title: 'What a Canadian visa or residence permit gives you',
    points: [
      'Entry to and any transit through Canada.',
      'Often eases entry: Mexico, Costa Rica, Panama, Albania, Montenegro (up to 30 days), the Philippines (up to 14 days), North Macedonia, South Korea (transit, subject to conditions).',
      'Transit: exempts you from the British DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h).',
    ],
  },
  JP: {
    title: 'What a Japanese visa or residence permit gives you',
    points: [
      'Entry to and transit through Japan (including a change of airport HND ↔ NRT).',
      'Often eases entry (check whether single or multiple entry is accepted): Mexico, the Philippines (up to 14 days), Albania, Montenegro.',
      'Qualifies for VFTF transit in Singapore (up to 96 h).',
    ],
  },
  AU: {
    title: 'What an Australian visa or residence permit gives you',
    points: [
      'Entry to and any transit through Australia (there is no visa-free airside transit).',
      'Transit: exempts you from the British DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h).',
    ],
  },
  NZ: {
    title: 'What a New Zealand visa or residence permit gives you',
    points: [
      'Entry to and any transit through New Zealand (there is no visa-free airside transit).',
      'Transit: exempts you from the British DATV (airside UK) and qualifies for VFTF in Singapore (up to 96 h).',
    ],
  },
}

export function getVisaBenefits(code) {
  return tr(VISA_BENEFITS_RU, VISA_BENEFITS_EN)[String(code || '').trim().toUpperCase()] || null
}

const VISA_OPTIONS_EN = { SCHENGEN: 'Schengen', US: 'United States (US)', GB: 'United Kingdom (GB)', CA: 'Canada (CA)', JP: 'Japan (JP)', AU: 'Australia (AU)', NZ: 'New Zealand (NZ)' }
export function visaOptionLabel(code) {
  return tr(VISA_OPTIONS.find(x => x[0] === code)?.[1] || code, VISA_OPTIONS_EN[code] || code)
}

// visa-rules.json keeps the English notes under `en`, keyed by the Russian text. A note without a
// translation is marked instead of hidden, because it can carry entry conditions.
const ruleNote = (text, rulesData) => text ? tr(text, rulesData?.en?.[text] || 'Note in Russian: ' + text) : ''

export const RU_CONSERVATIVE_CAUTION = 'Важно для граждан РФ: приведённое правило относится исключительно к прямому въезду по биометрическому заграничному паспорту сроком действия 10 лет. Ряд государств не принимает небиометрические паспорта сроком действия 5 лет. При транзите через государства Шенгенской зоны и ЕС, Великобританию, США, Канаду, Австралию или Новую Зеландию, а также при самостоятельной стыковке, смене терминала или повторной регистрации багажа может потребоваться транзитная либо въездная виза даже при следовании в безвизовую страну. Рекомендуется заранее уточнить требования по всему маршруту в системе IATA Travel Centre (Timatic).'
const CONSERVATIVE_CAUTION_EN = 'Important for Russian citizens: this rule covers only direct entry on a biometric passport valid for 10 years. Some countries do not accept non-biometric passports valid for 5 years. Transit through the Schengen area and the EU, the UK, the US, Canada, Australia or New Zealand, as well as self-transfer, a change of terminal or checking bags in again, may require a transit or entry visa even on the way to a visa-free country. Check the requirements for the whole route in advance in the IATA Travel Centre (Timatic).'
const conservativeCaution = () => tr(RU_CONSERVATIVE_CAUTION, CONSERVATIVE_CAUTION_EN)

let cachedRules = null

export function setVisaRules(data) {
  if (data && typeof data === 'object' && data.rules && typeof data.rules === 'object') {
    cachedRules = data
  }
  return cachedRules
}

export function getVisaRules() {
  return cachedRules
}

export function defaultDocsProfile() {
  return {
    citizenships: ['RU'],
    ruPassportType: 'unknown', // 'biometric' | 'non_biometric' | 'unknown'
    expiryMonth: '', // 'YYYY-MM' (no day, no number)
    visas: [], // e.g. ['SCHENGEN', 'US']
  }
}

export function normalizeDocsProfile(raw) {
  if (!raw || typeof raw !== 'object') return defaultDocsProfile()
  const cits = Array.isArray(raw.citizenships)
    ? [...new Set(raw.citizenships.map(c => String(c || '').trim().toUpperCase()).filter(c => /^[A-Z]{2}$/.test(c)))].slice(0, 4)
    : []
  const allowedVisas = new Set(VISA_OPTIONS.map(x => x[0]))
  const visas = Array.isArray(raw.visas)
    ? [...new Set(raw.visas.map(v => String(v || '').trim().toUpperCase()).filter(v => allowedVisas.has(v)))]
    : []
  const pt = raw.ruPassportType === 'biometric' || raw.ruPassportType === 'non_biometric' ? raw.ruPassportType : 'unknown'
  const exp = /^\d{4}-\d{2}$/.test(String(raw.expiryMonth || '')) ? String(raw.expiryMonth) : ''
  return {
    citizenships: cits.length ? cits : ['RU'],
    ruPassportType: pt,
    expiryMonth: exp,
    visas,
  }
}

export function loadDocsProfile() {
  try {
    const raw = JSON.parse(localStorage.getItem(DOCS_PROFILE_KEY) || 'null')
    return normalizeDocsProfile(raw)
  } catch {
    return defaultDocsProfile()
  }
}

export function saveDocsProfileResult(profile) {
  const clean = normalizeDocsProfile(profile)
  const res = writeLocalItem(DOCS_PROFILE_KEY, JSON.stringify(clean))
  return { ok: res.ok, profile: res.ok ? clean : loadDocsProfile(), reason: res.reason, error: res.error }
}

export function saveDocsProfile(profile) {
  return saveDocsProfileResult(profile).profile
}

function isRuleStale(verifiedAt, nowMs = Date.now()) {
  if (!verifiedAt || !/^\d{4}-\d{2}-\d{2}$/.test(verifiedAt)) return true
  const ts = Date.parse(verifiedAt + 'T00:00:00Z')
  if (!Number.isFinite(ts)) return true
  return (nowMs - ts) > 180 * 86400000
}

function checkExpiryMonth(expiryMonth, flightDateIso, minMonths) {
  if (!expiryMonth || !/^\d{4}-\d{2}$/.test(expiryMonth)) return null
  const [ey, em] = expiryMonth.split('-').map(Number)
  const expMs = Date.UTC(ey, em, 0) // last day of expiry month
  const refMs = flightDateIso && /^\d{4}-\d{2}-\d{2}$/.test(flightDateIso)
    ? Date.parse(flightDateIso + 'T00:00:00Z')
    : Date.now()
  const monthsLeft = (expMs - refMs) / (30.4375 * 86400000)
  if (monthsLeft < 0) return { level: 'error', text: tr(`Паспорт истекает до даты рейса (${expiryMonth}).`, `The passport expires before the flight date (${expiryMonth}).`) }
  if (minMonths > 0 && monthsLeft < minMonths) {
    return { level: 'error', text: tr(`Запас срока паспорта меньше требуемых ${minMonths} мес. (до ${expiryMonth}).`, `The passport has less than the required ${minMonths} months left (valid until ${expiryMonth}).`) }
  }
  if (monthsLeft < 6) {
    return { level: 'warn', text: tr(`До окончания паспорта менее 6 мес. (${expiryMonth}) — проверьте требования страны.`, `The passport expires in less than 6 months (${expiryMonth}). Check the country requirements.`) }
  }
  return null
}

function schengenSet(rulesData) {
  const list = rulesData?.schengenCountries
  if (Array.isArray(list) && list.length) return new Set(list.map(s => String(s).toUpperCase()))
  return new Set(['FR', 'DE', 'NL', 'ES', 'IT', 'GR', 'AT', 'CH', 'PT', 'FI', 'NO', 'SE', 'IS', 'PL', 'CZ', 'HU', 'HR', 'BG', 'RO'])
}

export function evaluateDestination({ profile, destCountry, flightDateIso = '', rulesData = cachedRules, nowMs = Date.now() } = {}) {
  const p = normalizeDocsProfile(profile)
  const dst = String(destCountry || '').trim().toUpperCase()
  if (!dst) return null
  const schengen = schengenSet(rulesData)
  const iataUrl = rulesData?.iataUrl || IATA_TIMATIC_URL

  if (p.citizenships.includes(dst)) {
    return { level: 'ok', badge: tr('Внутр. / гражданин', 'Domestic / citizen'), detail: tr('Гражданин страны назначения.', 'Citizen of the destination country.'), caution: '', stale: false, sourceUrl: '', iataUrl }
  }
  if (p.citizenships.some(c => schengen.has(c)) && schengen.has(dst)) {
    return { level: 'ok', badge: tr('Шенген · свободно', 'Schengen · free entry'), detail: tr('Свободный въезд внутри Шенгена.', 'Free entry within Schengen.'), caution: '', stale: false, sourceUrl: '', iataUrl }
  }

  const isRu = p.citizenships.includes('RU')
  const rule = isRu ? rulesData?.rules?.[`RU->${dst}`] : null
  if (!rule) {
    return {
      level: 'warn',
      badge: tr('Проверьте визу', 'Check visa'),
      detail: tr(`Нет офлайн-правила для ${p.citizenships.join('/')} → ${dst}. Сверьте в IATA Travel Centre.`, `No offline rule for ${p.citizenships.join('/')} → ${dst}. Check the IATA Travel Centre.`),
      caution: isRu ? conservativeCaution() : '',
      stale: false,
      sourceUrl: iataUrl,
      iataUrl,
    }
  }

  const stale = isRuleStale(rule.verifiedAt, nowMs)
  const expiryWarn = checkExpiryMonth(p.expiryMonth, flightDateIso, Number(rule.passportMonthsMin || 0))
  const visas = new Set(p.visas)
  const hasMatchingVisa = Array.isArray(rule.exemptByVisas) && rule.exemptByVisas.some(v => visas.has(v))
    || (dst === 'US' && visas.has('US'))
    || (dst === 'GB' && visas.has('GB'))
    || (dst === 'CA' && visas.has('CA'))
    || (dst === 'JP' && visas.has('JP'))
    || (dst === 'AU' && visas.has('AU'))
    || (dst === 'NZ' && visas.has('NZ'))

  const extra = []
  if (Array.isArray(rule.electronicForms) && rule.electronicForms.length) {
    extra.push(tr(`Обязательные электронные формы: ${rule.electronicForms.join(', ')}.`, `Required electronic forms: ${rule.electronicForms.join(', ')}.`))
  }
  if (stale) extra.push(tr(`Правило проверено ${rule.verifiedAt || 'давно'} (> 6 мес. назад) — сверьте в IATA.`, `The rule was verified ${rule.verifiedAt || 'long ago'} (over 6 months ago). Check with IATA.`))
  if (rule.passportTypeNote) extra.push(ruleNote(rule.passportTypeNote, rulesData))
  if (expiryWarn) extra.push(expiryWarn.text)

  const fiveYrBlocked = Boolean((rule.schengen || rule.acceptsNonBiometric5yEntry === false) && p.ruPassportType === 'non_biometric')
  const fiveYrSchengenRisk = fiveYrBlocked
  if (fiveYrBlocked) {
    extra.unshift(rule.acceptsNonBiometric5yEntry === false
      ? tr('Внимание: указан 5-летний небиометрический паспорт РФ — эта страна НЕ ПРИНИМАЕТ его для въезда и транзита!', 'Warning: your profile has a 5-year non-biometric Russian passport. This country DOES NOT ACCEPT it for entry or transit!')
      : tr('Внимание: указан 5-летний небиометрический паспорт РФ — ряд стран ЕС/Шенгена не принимает его для въезда и транзита!', 'Warning: your profile has a 5-year non-biometric Russian passport. Some EU/Schengen countries do not accept it for entry or transit!'))
  }

  if (rule.entry === 'domestic') {
    return { level: 'ok', badge: tr('Внутренний рейс', 'Domestic flight'), detail: ruleNote(rule.notesRu, rulesData) || tr('Внутренний рейс.', 'Domestic flight.'), caution: '', stale: false, sourceUrl: rule.sourceUrl || iataUrl, iataUrl }
  }

  let level = 'warn'
  let badge = tr('Проверьте визу', 'Check visa')
  if (rule.entry === 'visa_free') {
    if (rule.confidence === 'high' && !stale && !fiveYrSchengenRisk) {
      level = 'ok'
      badge = rule.maxStayDays ? tr(`Без визы до ${rule.maxStayDays} дн.`, `Visa-free up to ${rule.maxStayDays} days`) : tr('Без визы', 'Visa-free')
    } else {
      level = 'warn'
      badge = rule.maxStayDays ? tr(`Без визы до ${rule.maxStayDays} дн.*`, `Visa-free up to ${rule.maxStayDays} days*`) : tr('Без визы · проверьте', 'Visa-free · check')
    }
  } else if (rule.entry === 'voa') {
    level = 'warn'
    badge = tr('Виза по прилёту', 'Visa on arrival')
  } else if (rule.entry === 'evisa') {
    if (hasMatchingVisa && !fiveYrSchengenRisk) {
      level = 'warn'
      badge = tr('По вашей визе*', 'With your visa*')
      extra.unshift(tr('В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и условие предварительного использования.', 'Your profile has a suitable visa. Check its validity, number of entries and whether it must have been used before.'))
    } else {
      level = 'warn'
      badge = tr('Нужна e-Visa / ETA', 'e-Visa / ETA required')
    }
  } else if (rule.entry === 'caution') {
    level = 'warn'
    badge = tr('Условия · Timatic', 'Conditions · Timatic')
  } else if (rule.entry === 'visa_required') {
    if (hasMatchingVisa && !fiveYrSchengenRisk) {
      level = 'warn'
      badge = tr('По вашей визе*', 'With your visa*')
      extra.unshift(tr('В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и тип паспорта.', 'Your profile has a suitable visa. Check its validity, number of entries and your passport type.'))
    } else {
      level = 'error'
      badge = rule.schengen ? tr('Нужна виза Шенген', 'Schengen visa required') : tr('Нужна виза', 'Visa required')
    }
  }

  if (expiryWarn?.level === 'error' || fiveYrSchengenRisk) level = 'error'
  else if (expiryWarn?.level === 'warn' && level === 'ok') level = 'warn'

  return {
    level,
    badge,
    detail: [ruleNote(rule.notesRu, rulesData), ...extra].filter(Boolean).join(' '),
    caution: isRu ? conservativeCaution() : '',
    stale,
    sourceUrl: rule.sourceUrl || iataUrl,
    iataUrl,
  }
}

export function evaluateTransit({ profile, prevLeg, nextLeg, airports = {}, rulesData = cachedRules } = {}) {
  if (!prevLeg || !nextLeg) return null
  const p = normalizeDocsProfile(profile)
  if (!p.citizenships.includes('RU')) return null

  const schengen = schengenSet(rulesData)
  const visas = new Set(p.visas)
  const countryOf = code => String(airports?.[code]?.[6] || '').trim().toUpperCase()
  const fromA = countryOf(prevLeg.from)
  const toA = countryOf(prevLeg.to)
  const fromB = countryOf(nextLeg.from)
  const toB = countryOf(nextLeg.to)
  const hub = toA || fromB
  if (!hub || hub === 'RU' || p.citizenships.includes(hub)) return null

  const airportChange = prevLeg.to && nextLeg.from && prevLeg.to !== nextLeg.from
  const warnings = []
  let level = 'warn'

  // Two consecutive Schengen stops = domestic Schengen leg (visa ALWAYS required).
  if ((schengen.has(fromA) && schengen.has(toA)) || (schengen.has(fromB) && schengen.has(toB))) {
    if (!visas.has('SCHENGEN')) {
      level = 'error'
      warnings.push(tr('Две остановки в Шенгене = внутренний шенгенский рейс. Без действующей визы Шенген посадка невозможна.', 'Two stops in Schengen count as an internal Schengen flight. You cannot board without a valid Schengen visa.'))
    }
  }

  // Single Schengen/EU transit without Schengen visa.
  if (hub === 'ES' && !visas.has('SCHENGEN')) {
    level = 'error'
    warnings.push(tr('Испания (ES): с 12 июля 2025 года для обычных паспортов РФ обязательна аэропортовая транзитная виза (ATV/TAP) даже по единому билету без выхода из транзитной зоны (MAD/BCN).', 'Spain (ES): since 12 July 2025, holders of ordinary Russian passports need an airport transit visa (ATV/TAP) even on a single ticket without leaving the transit area (MAD/BCN).'))
  }
  if (hub === 'FR' && !visas.has('SCHENGEN') && ['AM', 'AZ', 'GE', 'BY', 'MD', 'UA', 'TR', 'EG'].includes(fromA)) {
    level = 'error'
    warnings.push(tr(`Франция (FR): при вылете из ${fromA} для граждан РФ обязательна французская ATV даже для airside-транзита.`, `France (FR): when departing from ${fromA}, Russian citizens need a French ATV even for airside transit.`))
  }
  if (schengen.has(hub) && !visas.has('SCHENGEN')) {
    level = 'error'
    warnings.push(tr(`Транзит через Шенген (${hub}): высок риск отказа в посадке без визы / ATV — обязательно проверьте правила аэропорта ${prevLeg.to}.`, `Transit through Schengen (${hub}): there is a high risk of being denied boarding without a visa or ATV. Be sure to check the rules of ${prevLeg.to} airport.`))
    const hubInfo = rulesData?.transitHubs?.[String(prevLeg.to || '').toUpperCase()]
    if (hubInfo) {
      const riskLbl = hubInfo.risk === 'blocked' ? tr('Отказ гарантирован без ATV/визы', 'Refusal is certain without an ATV or visa') : hubInfo.risk === 'high' ? tr('Высокий риск отказа на стойке', 'High risk of refusal at check-in') : tr('Средний риск перестраховки', 'Medium risk of an overcautious refusal')
      const extraParts = [riskLbl]
      if (hubInfo.nightClosure) extraParts.push(tr(`ночное закрытие: ${hubInfo.nightClosure}`, `closed at night: ${rulesData.en?.[hubInfo.nightClosure] || hubInfo.nightClosure}`))
      if (hubInfo.problemCarriers?.length) extraParts.push(tr(`риск а/к: ${hubInfo.problemCarriers.join(', ')}`, `risky airlines: ${hubInfo.problemCarriers.join(', ')}`))
      warnings.push(`${prevLeg.to}: ${extraParts.join(' · ')}. ${ruleNote(hubInfo.noteRu, rulesData)}`.trim())
      if (p.ruPassportType === 'non_biometric' && hubInfo.rejects5y) {
        warnings.push(tr(`Аэропорт ${prevLeg.to} НЕ принимает 5-летний небиометрический паспорт РФ даже для транзита!`, `${prevLeg.to} airport DOES NOT accept a 5-year non-biometric Russian passport, even for transit!`))
      }
    } else if (p.ruPassportType === 'non_biometric') {
      warnings.push(tr('Указан 5-летний паспорт РФ — многие страны ЕС не принимают его даже для транзита.', 'Your profile has a 5-year Russian passport. Many EU countries do not accept it, even for transit.'))
    }
  }

  // Strict non-TWOV hubs.
  if (['US', 'CA', 'AU', 'NZ'].includes(hub) && !visas.has(hub)) {
    level = 'error'
    warnings.push(tr(`Транзит через ${hub}: безвизового airside-транзита для РФ нет — нужна виза.`, `Transit through ${hub}: there is no visa-free airside transit for Russian citizens. A visa is required.`))
  }

  if (hub === 'GB' && !visas.has('GB') && !['US', 'CA', 'AU', 'NZ'].some(v => visas.has(v))) {
    level = 'error'
    warnings.push(tr('Транзит через Великобританию (GB): может требоваться DATV или полная виза.', 'Transit through the UK (GB): a DATV or a full visa may be required.'))
  }

  if (hub === 'CN') {
    warnings.push(tr(`Транзит через Китай (CN): безвизовый режим 24/240 ч только в третью страну (${fromA || '?'} → CN → ${toB || '?'}) и в разрешённых портах.`, `Transit through China (CN): the 24/240 h visa-free rule applies only to a third country (${fromA || '?'} → CN → ${toB || '?'}) and at approved ports.`))
  }

  if (hub === 'SG') {
    warnings.push(tr('Транзит через Сингапур (SG): VFTF до 96 ч работает только по строгому списку виз и единому вылету дальше.', 'Transit through Singapore (SG): VFTF for up to 96 h works only with specific visas and a confirmed onward flight.'))
  }

  if (airportChange) {
    warnings.push(tr(`Смена аэропорта (${prevLeg.to} → ${nextLeg.from}): потребуется выход через границу и виза страны пересадки (${hub}), если нет безвизового въезда.`, `Airport change (${prevLeg.to} → ${nextLeg.from}): you must cross the border and need a visa for the transfer country (${hub}) unless entry is visa-free.`))
  }

  const rule = rulesData?.rules?.[`RU->${hub}`]
  if (warnings.length === 0 && (rule?.entry === 'visa_free' || rule?.entry === 'voa')) {
    // Even for visa-free hubs, remind about self-transfer / baggage collection.
    if (rule.landsideNotes) warnings.push(ruleNote(rule.landsideNotes, rulesData))
    return warnings.length
      ? { level: 'warn', text: tr(`Проверка стыковки (${hub}): ${warnings.join(' ')}`, `Connection check (${hub}): ${warnings.join(' ')}`), iataUrl: rulesData?.iataUrl || IATA_TIMATIC_URL }
      : null
  }

  if (!warnings.length) return null
  warnings.push(tr('При самостоятельной пересадке (self-transfer / повторная сдача багажа) потребуется выход через границу.', 'With a self-transfer (or if you must check bags in again) you will have to cross the border.'))
  return {
    level,
    text: tr(`⚠️ Виза на пересадке (${hub}): ${warnings.join(' ')}`, `⚠️ Transfer visa (${hub}): ${warnings.join(' ')}`),
    iataUrl: rulesData?.iataUrl || IATA_TIMATIC_URL,
  }
}
