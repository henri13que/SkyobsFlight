// Zero-network open reference facts about destination countries and airports.
// Used in Telegram notifications and airport info cards without extra API calls.

export const COUNTRIES = {
  RU: { flag: '🇷🇺', name: 'Россия', currency: 'RUB', plug: 'C/F', emergency: '112' },
  TR: { flag: '🇹🇷', name: 'Турция', currency: 'TRY', plug: 'C/F', emergency: '112' },
  AE: { flag: '🇦🇪', name: 'ОАЭ', currency: 'AED', plug: 'G', emergency: '999' },
  QA: { flag: '🇶🇦', name: 'Катар', currency: 'QAR', plug: 'G', emergency: '999' },
  GB: { flag: '🇬🇧', name: 'Великобритания', currency: 'GBP', plug: 'G', emergency: '999' },
  FR: { flag: '🇫🇷', name: 'Франция', currency: 'EUR', plug: 'C/E', emergency: '112' },
  DE: { flag: '🇩🇪', name: 'Германия', currency: 'EUR', plug: 'C/F', emergency: '112' },
  NL: { flag: '🇳🇱', name: 'Нидерланды', currency: 'EUR', plug: 'C/F', emergency: '112' },
  ES: { flag: '🇪🇸', name: 'Испания', currency: 'EUR', plug: 'C/F', emergency: '112' },
  IT: { flag: '🇮🇹', name: 'Италия', currency: 'EUR', plug: 'C/F/L', emergency: '112' },
  GR: { flag: '🇬🇷', name: 'Греция', currency: 'EUR', plug: 'C/F', emergency: '112' },
  AT: { flag: '🇦🇹', name: 'Австрия', currency: 'EUR', plug: 'C/F', emergency: '112' },
  CH: { flag: '🇨🇭', name: 'Швейцария', currency: 'CHF', plug: 'C/J', emergency: '112' },
  PT: { flag: '🇵🇹', name: 'Португалия', currency: 'EUR', plug: 'C/F', emergency: '112' },
  CY: { flag: '🇨🇾', name: 'Кипр', currency: 'EUR', plug: 'G', emergency: '112' },
  RS: { flag: '🇷🇸', name: 'Сербия', currency: 'RSD', plug: 'C/F', emergency: '112' },
  ME: { flag: '🇲🇪', name: 'Черногория', currency: 'EUR', plug: 'C/F', emergency: '112' },
  GE: { flag: '🇬🇪', name: 'Грузия', currency: 'GEL', plug: 'C/F', emergency: '112' },
  AM: { flag: '🇦🇲', name: 'Армения', currency: 'AMD', plug: 'C/F', emergency: '112' },
  AZ: { flag: '🇦🇿', name: 'Азербайджан', currency: 'AZN', plug: 'C/F', emergency: '112' },
  KZ: { flag: '🇰🇿', name: 'Казахстан', currency: 'KZT', plug: 'C/F', emergency: '112' },
  UZ: { flag: '🇺🇿', name: 'Узбекистан', currency: 'UZS', plug: 'C/F', emergency: '112' },
  BY: { flag: '🇧🇾', name: 'Беларусь', currency: 'BYN', plug: 'C/F', emergency: '112' },
  EG: { flag: '🇪🇬', name: 'Египет', currency: 'EGP', plug: 'C/F', emergency: '122' },
  IL: { flag: '🇮🇱', name: 'Израиль', currency: 'ILS', plug: 'C/H', emergency: '100' },
  US: { flag: '🇺🇸', name: 'США', currency: 'USD', plug: 'A/B', emergency: '911' },
  CA: { flag: '🇨🇦', name: 'Канада', currency: 'CAD', plug: 'A/B', emergency: '911' },
  TH: { flag: '🇹🇭', name: 'Таиланд', currency: 'THB', plug: 'A/B/C', emergency: '191' },
  SG: { flag: '🇸🇬', name: 'Сингапур', currency: 'SGD', plug: 'G', emergency: '999' },
  HK: { flag: '🇭🇰', name: 'Гонконг', currency: 'HKD', plug: 'G', emergency: '999' },
  JP: { flag: '🇯🇵', name: 'Япония', currency: 'JPY', plug: 'A/B', emergency: '110' },
  KR: { flag: '🇰🇷', name: 'Южная Корея', currency: 'KRW', plug: 'C/F', emergency: '112' },
  CN: { flag: '🇨🇳', name: 'Китай', currency: 'CNY', plug: 'A/C/I', emergency: '110' },
  VN: { flag: '🇻🇳', name: 'Вьетнам', currency: 'VND', plug: 'A/C/F', emergency: '113' },
  ID: { flag: '🇮🇩', name: 'Индонезия', currency: 'IDR', plug: 'C/F', emergency: '112' },
  MV: { flag: '🇲🇻', name: 'Мальдивы', currency: 'MVR', plug: 'G', emergency: '119' },
  LK: { flag: '🇱🇰', name: 'Шри-Ланка', currency: 'LKR', plug: 'D/G', emergency: '119' },
  IN: { flag: '🇮🇳', name: 'Индия', currency: 'INR', plug: 'C/D/M', emergency: '112' },
  AU: { flag: '🇦🇺', name: 'Австралия', currency: 'AUD', plug: 'I', emergency: '000' },
  NZ: { flag: '🇳🇿', name: 'Новая Зеландия', currency: 'NZD', plug: 'I', emergency: '111' },
  FJ: { flag: '🇫🇯', name: 'Фиджи', currency: 'FJD', plug: 'I', emergency: '911' },
  BR: { flag: '🇧🇷', name: 'Бразилия', currency: 'BRL', plug: 'C/N', emergency: '190' },
  MX: { flag: '🇲🇽', name: 'Мексика', currency: 'MXN', plug: 'A/B', emergency: '911' },
  FI: { flag: '🇫🇮', name: 'Финляндия', currency: 'EUR', plug: 'C/F', emergency: '112' },
  NO: { flag: '🇳🇴', name: 'Норвегия', currency: 'NOK', plug: 'C/F', emergency: '112' },
  SE: { flag: '🇸🇪', name: 'Швеция', currency: 'SEK', plug: 'C/F', emergency: '112' },
  IS: { flag: '🇮🇸', name: 'Исландия', currency: 'ISK', plug: 'C/F', emergency: '112' },
}

const AIRPORT_TO_COUNTRY = {
  // Russia
  SVO: 'RU', DME: 'RU', VKO: 'RU', ZIA: 'RU', LED: 'RU', AER: 'RU', KZN: 'RU', SVX: 'RU', OVB: 'RU',
  KRR: 'RU', ROV: 'RU', UFA: 'RU', KUF: 'RU', MRV: 'RU', GOJ: 'RU', KGD: 'RU', VOG: 'RU', RTW: 'RU',
  GRV: 'RU', MCX: 'RU', OGZ: 'RU', NAL: 'RU', STW: 'RU', ASF: 'RU', CEK: 'RU', PEE: 'RU', TJM: 'RU',
  OMS: 'RU', KJA: 'RU', IKT: 'RU', KHV: 'RU', VVO: 'RU', YKS: 'RU', MMK: 'RU', ARH: 'RU', SCW: 'RU',
  IJK: 'RU', NBC: 'RU', ULV: 'RU', CSY: 'RU', SKX: 'RU', KLF: 'RU', IAR: 'RU', VOZ: 'RU', EGO: 'RU',
  PKV: 'RU', PES: 'RU', SGC: 'RU', NJC: 'RU', NUX: 'RU', TOF: 'RU', KEJ: 'RU', BAX: 'RU', REN: 'RU',
  OSW: 'RU', ESL: 'RU', GDZ: 'RU', AAQ: 'RU', TBW: 'RU', PEZ: 'RU',
  HTA: 'RU', TOX: 'RU', KRO: 'RU', OVS: 'RU', URJ: 'RU', KVX: 'RU', MQF: 'RU', UUD: 'RU', BQS: 'RU',
  GDX: 'RU', UUS: 'RU', HMA: 'RU', NSK: 'RU', CEE: 'RU',
  GSV: 'RU', ULY: 'RU', UCT: 'RU', UUA: 'RU', IWA: 'RU', KVK: 'RU', ABA: 'RU', ACS: 'RU', ADH: 'RU',
  AMV: 'RU', BCX: 'RU', BGN: 'RU', BTK: 'RU', BVJ: 'RU', BVV: 'RU', BWO: 'RU', BZK: 'RU', CKH: 'RU',
  CSH: 'RU', CYX: 'RU', DEE: 'RU', DKS: 'RU', DYR: 'RU', EIE: 'RU', EIK: 'RU', EKS: 'RU', ERG: 'RU',
  GDG: 'RU', GVN: 'RU', GYG: 'RU', HTG: 'RU', IAA: 'RU', IGT: 'RU', IKS: 'RU', INA: 'RU', IRM: 'RU',
  KCK: 'RU', KGP: 'RU', KKQ: 'RU', KMW: 'RU', KPW: 'RU', KSZ: 'RU', KXD: 'RU', KXK: 'RU', KYZ: 'RU',
  LDG: 'RU', LNX: 'RU', LPK: 'RU', MJZ: 'RU', NEF: 'RU', NER: 'RU', NFG: 'RU', NLI: 'RU', NNM: 'RU',
  NOJ: 'RU', NOZ: 'RU', NYA: 'RU', NYM: 'RU', NYR: 'RU', ODO: 'RU', OEL: 'RU', OHH: 'RU', OHO: 'RU',
  OKT: 'RU', OLZ: 'RU', PEX: 'RU', PKC: 'RU', PVS: 'RU', PWE: 'RU', PYJ: 'RU', RGK: 'RU', RYB: 'RU',
  RZN: 'RU', SBT: 'RU', SLY: 'RU', SUY: 'RU', SWT: 'RU', TGK: 'RU', TGP: 'RU', THX: 'RU', TLK: 'RU',
  TQL: 'RU', TYD: 'RU', UEN: 'RU', UIK: 'RU', UKX: 'RU', ULK: 'RU', UMS: 'RU', URS: 'RU', USK: 'RU',
  USR: 'RU', UTS: 'RU', VGD: 'RU', VKT: 'RU', VLU: 'RU', VUS: 'RU', VYI: 'RU', YMK: 'RU', ZKP: 'RU',
  ZZO: 'RU',
  // Turkey, UAE, Qatar
  IST: 'TR', SAW: 'TR', AYT: 'TR', DLM: 'TR', BJV: 'TR', ADB: 'TR', ESB: 'TR',
  DXB: 'AE', DWC: 'AE', AUH: 'AE', SHJ: 'AE', DOH: 'QA',
  // Europe
  LHR: 'GB', LGW: 'GB', STN: 'GB', MAN: 'GB', EDI: 'GB',
  CDG: 'FR', ORY: 'FR', NCE: 'FR', LYS: 'FR',
  FRA: 'DE', MUC: 'DE', BER: 'DE', DUS: 'DE', HAM: 'DE',
  AMS: 'NL', MAD: 'ES', BCN: 'ES', PMI: 'ES', AGP: 'ES',
  FCO: 'IT', MXP: 'IT', VCE: 'IT', NAP: 'IT',
  ATH: 'GR', SKG: 'GR', HER: 'GR', VIE: 'AT', ZRH: 'CH', GVA: 'CH',
  LIS: 'PT', OPO: 'PT', LCA: 'CY', PFO: 'CY',
  BEG: 'RS', TGD: 'ME', TIV: 'ME',
  HEL: 'FI', OSL: 'NO', TOS: 'NO', ARN: 'SE', KEF: 'IS',
  // CIS / Caucasus / Central Asia
  TBS: 'GE', BUS: 'GE', KUT: 'GE', EVN: 'AM', GYD: 'AZ',
  NQZ: 'KZ', ALA: 'KZ', SCO: 'KZ', CIT: 'KZ', TAS: 'UZ', SKD: 'UZ', MSQ: 'BY',
  // MENA
  CAI: 'EG', SSH: 'EG', HRG: 'EG', TLV: 'IL',
  // Americas
  JFK: 'US', EWR: 'US', LGA: 'US', LAX: 'US', SFO: 'US', ORD: 'US', MIA: 'US',
  IAD: 'US', DCA: 'US', SEA: 'US', HNL: 'US', OGG: 'US', ANC: 'US', BOS: 'US', ATL: 'US',
  YYZ: 'CA', YVR: 'CA', GRU: 'BR', GIG: 'BR', MEX: 'MX', CUN: 'MX',
  // Asia & Oceania
  BKK: 'TH', HKT: 'TH', SIN: 'SG', HKG: 'HK', HND: 'JP', NRT: 'JP', KIX: 'JP',
  ICN: 'KR', GMP: 'KR', PEK: 'CN', PKX: 'CN', PVG: 'CN', CAN: 'CN', SZX: 'CN',
  SGN: 'VN', HAN: 'VN', CXR: 'VN', DPS: 'ID', CGK: 'ID',
  MLE: 'MV', CMB: 'LK', DEL: 'IN', BOM: 'IN',
  SYD: 'AU', MEL: 'AU', AKL: 'NZ', NAN: 'FJ',
}

const CURRENCY_NAMES = {
  RUB: 'российский рубль',
  TRY: 'турецкая лира',
  AED: 'дирхам ОАЭ',
  QAR: 'катарский риал',
  GBP: 'фунт стерлингов',
  EUR: 'евро',
  CHF: 'швейцарский франк',
  RSD: 'сербский динар',
  GEL: 'грузинский лари',
  AMD: 'армянский драм',
  AZN: 'азербайджанский манат',
  KZT: 'казахстанский тенге',
  UZS: 'узбекский сум',
  BYN: 'белорусский рубль',
  EGP: 'египетский фунт',
  ILS: 'израильский шекель',
  USD: 'доллар США',
  CAD: 'канадский доллар',
  THB: 'тайский бат',
  SGD: 'сингапурский доллар',
  HKD: 'гонконгский доллар',
  JPY: 'японская иена',
  KRW: 'южнокорейская вона',
  CNY: 'китайский юань',
  VND: 'вьетнамский донг',
  IDR: 'индонезийская рупия',
  MVR: 'мальдивская руфия',
  LKR: 'шри-ланкийская рупия',
  INR: 'индийская рупия',
  AUD: 'австралийский доллар',
  NZD: 'новозеландский доллар',
  FJD: 'доллар Фиджи',
  BRL: 'бразильский реал',
  MXN: 'мексиканское песо',
  NOK: 'норвежская крона',
  SEK: 'шведская крона',
  ISK: 'исландская крона',
}

export function countryForAirport(iata, fallbackIso) {
  const code = String(iata || '').trim().toUpperCase()
  const iso = AIRPORT_TO_COUNTRY[code] || String(fallbackIso || '').trim().toUpperCase()
  return COUNTRIES[iso] ? { iso, ...COUNTRIES[iso] } : null
}

function englishName(type, code) {
  try { return new Intl.DisplayNames('en', { type }).of(code) || code } catch { return code }
}

export function formatCountryTip(iata, fallbackIso, english = false) {
  const c = countryForAirport(iata, fallbackIso)
  if (!c) return ''
  if (typeof english === 'string') {
    if (!/^(ru|en)(-|$)/.test(english)) {
      try {
        const name = (type,code) => new Intl.DisplayNames(english,{type}).of(code)
        return `${c.flag} ${name('region',c.iso)} · ${name('currency',c.currency)}`
      } catch { return `${c.flag} ${c.iso} · ${c.currency}` }
    }
    english = /^en(-|$)/.test(english)
  }
  if (english) return `${c.flag} ${englishName('region', c.iso)} · ${englishName('currency', c.currency)}`
  const cur = CURRENCY_NAMES[c.currency] || c.currency
  return `${c.flag} ${c.name} · ${cur}`
}

export function formatCountryShortTip(iata, fallbackIso, english = false) {
  const c = countryForAirport(iata, fallbackIso)
  if (!c) return ''
  if (typeof english === 'string' && !/^(ru|en)(-|$)/.test(english)) {
    try { return c.flag+' '+new Intl.DisplayNames(english,{type:'currency'}).of(c.currency) }
    catch { return c.flag+' '+c.currency }
  }
  if (english && !/^ru(-|$)/.test(english)) return `${c.flag} ${englishName('currency', c.currency)}`
  const cur = CURRENCY_NAMES[c.currency] || c.currency
  return `${c.flag} ${cur}`
}

export function isRuAirportCode(iata) {
  const code = String(iata || '').trim().toUpperCase()
  return AIRPORT_TO_COUNTRY[code] === 'RU'
}
