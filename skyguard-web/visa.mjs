// Local-only passenger documents profile & Option A conservative RU-first visa evaluator.
// Never stores passport number, full name, or photos. Never sends profile data to any server.

export const DOCS_PROFILE_KEY = 'skyobs_docs_profile_v1'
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

export function getVisaBenefits(code) {
  return VISA_BENEFITS_RU[String(code || '').trim().toUpperCase()] || null
}

export const RU_CONSERVATIVE_CAUTION = 'Важно для граждан РФ: приведённое правило относится исключительно к прямому въезду по биометрическому заграничному паспорту сроком действия 10 лет. Ряд государств не принимает небиометрические паспорта сроком действия 5 лет. При транзите через государства Шенгенской зоны и ЕС, Великобританию, США, Канаду, Австралию или Новую Зеландию, а также при самостоятельной стыковке, смене терминала или повторной регистрации багажа может потребоваться транзитная либо въездная виза даже при следовании в безвизовую страну. Рекомендуется заранее уточнить требования по всему маршруту в системе IATA Travel Centre (Timatic).'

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

export function saveDocsProfile(profile) {
  const clean = normalizeDocsProfile(profile)
  try {
    localStorage.setItem(DOCS_PROFILE_KEY, JSON.stringify(clean))
    return clean
  } catch {
    return clean
  }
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
  if (monthsLeft < 0) return { level: 'error', text: `Паспорт истекает до даты рейса (${expiryMonth}).` }
  if (minMonths > 0 && monthsLeft < minMonths) {
    return { level: 'error', text: `Запас срока паспорта меньше требуемых ${minMonths} мес. (до ${expiryMonth}).` }
  }
  if (monthsLeft < 6) {
    return { level: 'warn', text: `До окончания паспорта менее 6 мес. (${expiryMonth}) — проверьте требования страны.` }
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
    return { level: 'ok', badge: 'Внутр. / гражданин', detail: 'Гражданин страны назначения.', caution: '', stale: false, sourceUrl: '', iataUrl }
  }
  if (p.citizenships.some(c => schengen.has(c)) && schengen.has(dst)) {
    return { level: 'ok', badge: 'Шенген · свободно', detail: 'Свободный въезд внутри Шенгена.', caution: '', stale: false, sourceUrl: '', iataUrl }
  }

  const isRu = p.citizenships.includes('RU')
  const rule = isRu ? rulesData?.rules?.[`RU->${dst}`] : null
  if (!rule) {
    return {
      level: 'warn',
      badge: 'Проверьте визу',
      detail: `Нет офлайн-правила для ${p.citizenships.join('/')} → ${dst}. Сверьте в IATA Travel Centre.`,
      caution: isRu ? RU_CONSERVATIVE_CAUTION : '',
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
    extra.push(`Обязательные электронные формы: ${rule.electronicForms.join(', ')}.`)
  }
  if (stale) extra.push(`Правило проверено ${rule.verifiedAt || 'давно'} (> 6 мес. назад) — сверьте в IATA.`)
  if (rule.passportTypeNote) extra.push(rule.passportTypeNote)
  if (expiryWarn) extra.push(expiryWarn.text)

  const fiveYrBlocked = Boolean((rule.schengen || rule.acceptsNonBiometric5yEntry === false) && p.ruPassportType === 'non_biometric')
  const fiveYrSchengenRisk = fiveYrBlocked
  if (fiveYrBlocked) {
    extra.unshift(rule.acceptsNonBiometric5yEntry === false
      ? 'Внимание: указан 5-летний небиометрический паспорт РФ — эта страна НЕ ПРИНИМАЕТ его для въезда и транзита!'
      : 'Внимание: указан 5-летний небиометрический паспорт РФ — ряд стран ЕС/Шенгена не принимает его для въезда и транзита!')
  }

  if (rule.entry === 'domestic') {
    return { level: 'ok', badge: 'Внутренний рейс', detail: rule.notesRu || 'Внутренний рейс.', caution: '', stale: false, sourceUrl: rule.sourceUrl || iataUrl, iataUrl }
  }

  let level = 'warn'
  let badge = 'Проверьте визу'
  if (rule.entry === 'visa_free') {
    if (rule.confidence === 'high' && !stale && !fiveYrSchengenRisk) {
      level = 'ok'
      badge = rule.maxStayDays ? `Без визы до ${rule.maxStayDays} дн.` : 'Без визы'
    } else {
      level = 'warn'
      badge = rule.maxStayDays ? `Без визы до ${rule.maxStayDays} дн.*` : 'Без визы · проверьте'
    }
  } else if (rule.entry === 'voa') {
    level = 'warn'
    badge = 'Виза по прилёту'
  } else if (rule.entry === 'evisa') {
    if (hasMatchingVisa && !fiveYrSchengenRisk) {
      level = 'warn'
      badge = 'По вашей визе*'
      extra.unshift('В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и условие предварительного использования.')
    } else {
      level = 'warn'
      badge = 'Нужна e-Visa / ETA'
    }
  } else if (rule.entry === 'caution') {
    level = 'warn'
    badge = 'Условия · Timatic'
  } else if (rule.entry === 'visa_required') {
    if (hasMatchingVisa && !fiveYrSchengenRisk) {
      level = 'warn'
      badge = 'По вашей визе*'
      extra.unshift('В профиле отмечена подходящая виза — перепроверьте срок, кратность (мульти) и тип паспорта.')
    } else {
      level = 'error'
      badge = rule.schengen ? 'Нужна виза Шенген' : 'Нужна виза'
    }
  }

  if (expiryWarn?.level === 'error' || fiveYrSchengenRisk) level = 'error'
  else if (expiryWarn?.level === 'warn' && level === 'ok') level = 'warn'

  return {
    level,
    badge,
    detail: [rule.notesRu, ...extra].filter(Boolean).join(' '),
    caution: isRu ? RU_CONSERVATIVE_CAUTION : '',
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
      warnings.push('Две остановки в Шенгене = внутренний шенгенский рейс. Без действующей визы Шенген посадка невозможна.')
    }
  }

  // Single Schengen/EU transit without Schengen visa.
  if (hub === 'ES' && !visas.has('SCHENGEN')) {
    level = 'error'
    warnings.push('Испания (ES): с 12 июля 2025 года для обычных паспортов РФ обязательна аэропортовая транзитная виза (ATV/TAP) даже по единому билету без выхода из транзитной зоны (MAD/BCN).')
  }
  if (hub === 'FR' && !visas.has('SCHENGEN') && ['AM', 'AZ', 'GE', 'BY', 'MD', 'UA', 'TR', 'EG'].includes(fromA)) {
    level = 'error'
    warnings.push(`Франция (FR): при вылете из ${fromA} для граждан РФ обязательна французская ATV даже для airside-транзита.`)
  }
  if (schengen.has(hub) && !visas.has('SCHENGEN')) {
    level = 'error'
    warnings.push(`Транзит через Шенген (${hub}): высок риск отказа в посадке без визы / ATV — обязательно проверьте правила аэропорта ${prevLeg.to}.`)
    const hubInfo = rulesData?.transitHubs?.[String(prevLeg.to || '').toUpperCase()]
    if (hubInfo) {
      const riskLbl = hubInfo.risk === 'blocked' ? 'Отказ гарантирован без ATV/визы' : hubInfo.risk === 'high' ? 'Высокий риск отказа на стойке' : 'Средний риск перестраховки'
      const extraParts = [riskLbl]
      if (hubInfo.nightClosure) extraParts.push(`ночное закрытие: ${hubInfo.nightClosure}`)
      if (hubInfo.problemCarriers?.length) extraParts.push(`риск а/к: ${hubInfo.problemCarriers.join(', ')}`)
      warnings.push(`${prevLeg.to}: ${extraParts.join(' · ')}. ${hubInfo.noteRu || ''}`.trim())
      if (p.ruPassportType === 'non_biometric' && hubInfo.rejects5y) {
        warnings.push(`Аэропорт ${prevLeg.to} НЕ принимает 5-летний небиометрический паспорт РФ даже для транзита!`)
      }
    } else if (p.ruPassportType === 'non_biometric') {
      warnings.push('Указан 5-летний паспорт РФ — многие страны ЕС не принимают его даже для транзита.')
    }
  }

  // Strict non-TWOV hubs.
  if (['US', 'CA', 'AU', 'NZ'].includes(hub) && !visas.has(hub)) {
    level = 'error'
    warnings.push(`Транзит через ${hub}: безвизового airside-транзита для РФ нет — нужна виза.`)
  }

  if (hub === 'GB' && !visas.has('GB') && !['US', 'CA', 'AU', 'NZ'].some(v => visas.has(v))) {
    level = 'error'
    warnings.push('Транзит через Великобританию (GB): может требоваться DATV или полная виза.')
  }

  if (hub === 'CN') {
    warnings.push(`Транзит через Китай (CN): безвизовый режим 24/240 ч только в третью страну (${fromA || '?'} → CN → ${toB || '?'}) и в разрешённых портах.`)
  }

  if (hub === 'SG') {
    warnings.push('Транзит через Сингапур (SG): VFTF до 96 ч работает только по строгому списку виз и единому вылету дальше.')
  }

  if (airportChange) {
    warnings.push(`Смена аэропорта (${prevLeg.to} → ${nextLeg.from}): потребуется выход через границу и виза страны пересадки (${hub}), если нет безвизового въезда.`)
  }

  const rule = rulesData?.rules?.[`RU->${hub}`]
  if (warnings.length === 0 && (rule?.entry === 'visa_free' || rule?.entry === 'voa')) {
    // Even for visa-free hubs, remind about self-transfer / baggage collection.
    if (rule.landsideNotes) warnings.push(rule.landsideNotes)
    return warnings.length
      ? { level: 'warn', text: `Проверка стыковки (${hub}): ${warnings.join(' ')}`, iataUrl: rulesData?.iataUrl || IATA_TIMATIC_URL }
      : null
  }

  if (!warnings.length) return null
  warnings.push('При самостоятельной пересадке (self-transfer / повторная сдача багажа) потребуется выход через границу.')
  return {
    level,
    text: `⚠️ Виза на пересадке (${hub}): ${warnings.join(' ')}`,
    iataUrl: rulesData?.iataUrl || IATA_TIMATIC_URL,
  }
}
