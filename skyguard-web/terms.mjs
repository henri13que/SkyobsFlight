// Flight statuses and weather stay Russian in stored and published data. Pages and the
// Telegram bot translate them only when they are shown.
const STATUS_EN = {
  'Прибыл': 'Arrived', 'В полёте': 'In flight', 'Вылетел': 'Departed', 'По расписанию': 'Scheduled', 'Задержан': 'Delayed',
  'Отменён': 'Cancelled', 'Приземлился': 'Landed', 'Ожидается': 'Expected', 'Регистрация': 'Check-in', 'У гейта': 'At gate',
  'Отход от гейта': 'Off gate', 'Посадка': 'Boarding', 'Изменён маршрут': 'Diverted', 'Статус не получен': 'Status unavailable',
  'На подлёте': 'Approaching', 'Приближается': 'Approaching', 'Заход на посадку': 'Approaching', 'Выход закрыт': 'Gate closed',
  'Ушёл на запасной': 'Diverted', 'Инцидент': 'Incident', 'Статус не передан': 'Status unavailable',
}
const STATUS_LOOKUP = new Map()
for (const [ru, en] of Object.entries(STATUS_EN)) {
  STATUS_LOOKUP.set(ru.toLowerCase(), ru)
  if (!STATUS_LOOKUP.has(en.toLowerCase())) STATUS_LOOKUP.set(en.toLowerCase(), ru)
}
STATUS_LOOKUP.set('canceled', 'Отменён')
STATUS_LOOKUP.set('on schedule', 'По расписанию')
STATUS_LOOKUP.set('on time', 'По расписанию')
STATUS_LOOKUP.set('en route', 'В полёте')
STATUS_LOOKUP.set('airborne', 'В полёте')
STATUS_LOOKUP.set('unknown', 'Статус не получен')

/** Normalizes any flight status string to a canonical Russian key in STATUS_EN, or returns '' for unknown raw provider text. */
export function normalizePublicStatus(raw) {
  const s = String(raw || '').trim()
  if (!s) return ''
  return STATUS_LOOKUP.get(s.toLowerCase()) || ''
}

// Single source of truth for WMO weather codes (matches Android WuWeatherUtils.weatherCodeLabel).
export function wmoWeatherPair(code) {
  if (code === 0) return ['☀️', 'Ясно', 'Clear']
  if (code === 1) return ['🌤', 'Преимущественно ясно', 'Mainly clear']
  if (code === 2) return ['⛅', 'Переменная облачность', 'Partly cloudy']
  if (code === 3) return ['☁️', 'Пасмурно', 'Overcast']
  if (code === 45 || code === 48) return ['🌫', 'Туман', 'Fog']
  if (code === 51 || code === 53 || code === 55) return ['🌦', 'Морось', 'Drizzle']
  if (code === 56 || code === 57) return ['🌧', 'Замерзающая морось', 'Freezing drizzle']
  if (code === 61) return ['🌧', 'Небольшой дождь', 'Light rain']
  if (code === 63) return ['🌧', 'Умеренный дождь', 'Moderate rain']
  if (code === 65) return ['🌧', 'Сильный дождь', 'Heavy rain']
  if (code === 66 || code === 67) return ['🌧', 'Ледяной дождь', 'Freezing rain']
  if (code === 71) return ['🌨', 'Небольшой снег', 'Light snow']
  if (code === 73) return ['🌨', 'Умеренный снег', 'Moderate snow']
  if (code === 75) return ['🌨', 'Сильный снегопад', 'Heavy snowfall']
  if (code === 77) return ['🌨', 'Снежные зёрна', 'Snow grains']
  if (code === 80 || code === 81 || code === 82) return ['🌦', 'Ливень', 'Rain showers']
  if (code === 85 || code === 86) return ['🌨', 'Снегопад', 'Snow showers']
  if (code === 95) return ['⛈', 'Гроза', 'Thunderstorm']
  if (code === 96 || code === 99) return ['⛈', 'Гроза с градом', 'Thunderstorm with hail']
  return ['', '', '']
}

// Decode AviationWeather METAR wxString tokens into Russian & English (matches Android decodeMetarPhenomenaRu).
export function decodeMetarWx(wx) {
  const raw = String(wx || '').trim()
  if (!raw) return null
  const ruList = [], enList = []
  const add = (ru, en) => {
    if (!ruList.includes(ru)) ruList.push(ru)
    if (!enList.includes(en)) enList.push(en)
  }
  for (const token of raw.split(/\s+/)) {
    const code = token.toUpperCase()
    if (code.includes('FC')) add('смерч / воронка', 'tornado / funnel cloud')
    else if (code.includes('VA')) add('вулканический пепел', 'volcanic ash')
    else if (code.includes('DS') || code.includes('SS')) add('пыльная / песчаная буря', 'dust storm / sandstorm')
    else if (code.includes('SQ')) add('шквал', 'squall')
    else if (code.includes('TS') && code.includes('GR')) add('гроза с градом', 'thunderstorm with hail')
    else if (code.includes('TS') && code.includes('SN')) add('гроза со снегом', 'thunderstorm with snow')
    else if (code.includes('TS') && code.includes('RA')) add('гроза с дождём', 'thunderstorm with rain')
    else if (code.includes('TS')) add('гроза', 'thunderstorm')
    else if (code.includes('FZRA')) add('замерзающий дождь / гололёд', 'freezing rain / ice')
    else if (code.includes('FZDZ')) add('замерзающая морось / гололёд', 'freezing drizzle / ice')
    else if (code.includes('FZFG')) add('ледяной туман', 'freezing fog')
    else if (code.includes('FZ')) add('замерзающие осадки', 'freezing precipitation')
    else if (code.includes('BLSN')) add('метель', 'blowing snow')
    else if (code.includes('DRSN')) add('поземок', 'drifting snow')
    else if (code.includes('PL') || code.includes('PE')) add('ледяной дождь', 'ice pellets')
    else if (code.includes('+SN') || code.includes('+SHSN')) add('сильный снег', 'heavy snow')
    else if (code.includes('-SN') || code.includes('-SHSN')) add('небольшой снег', 'light snow')
    else if (code.includes('SHSN')) add('снегопад (ливневый снег)', 'snow showers')
    else if (code.includes('SN') || code.includes('SG')) add('снег', 'snow')
    else if (code.includes('+RA') || code.includes('+SHRA')) add('сильный дождь / ливень', 'heavy rain')
    else if (code.includes('-RA') || code.includes('-SHRA')) add('небольшой дождь', 'light rain')
    else if (code.includes('SHRA')) add('ливневый дождь', 'rain showers')
    else if (code.includes('RA')) add('дождь', 'rain')
    else if (code.includes('GR') || code.includes('GS')) add('град', 'hail')
    else if (code.includes('FG')) add('туман', 'fog')
    else if (code.includes('BR')) add('дымка', 'mist')
    else if (code.includes('HZ')) add('мгла', 'haze')
    else if (code.includes('DZ')) add('морось', 'drizzle')
  }
  if (!ruList.length) return null
  const cap = s => s.charAt(0).toUpperCase() + s.slice(1)
  return { ru: cap(ruList.join(', ')), en: cap(enList.join(', ')) }
}

// Multi-word Russian weather & precipitation phrases (matched longest-first before single words).
const WEATHER_PHRASES_EN = [
  ['замерзающий дождь / гололёд', 'Freezing rain / ice'],
  ['замерзающая морось / гололёд', 'Freezing drizzle / ice'],
  ['снегопад (ливневый снег)', 'Snow showers'],
  ['пыльная / песчаная буря', 'Dust storm / sandstorm'],
  ['сильный дождь / ливень', 'Heavy rain'],
  ['переменная облачность', 'Partly cloudy'],
  ['преимущественно ясно', 'Mainly clear'],
  ['замерзающие осадки', 'Freezing precipitation'],
  ['замерзающая морось', 'Freezing drizzle'],
  ['вулканический пепел', 'Volcanic ash'],
  ['вероятность осадков', 'Precipitation chance'],
  ['гроза с градом', 'Thunderstorm with hail'],
  ['гроза со снегом', 'Thunderstorm with snow'],
  ['гроза с дождём', 'Thunderstorm with rain'],
  ['гроза с дождем', 'Thunderstorm with rain'],
  ['сильный снегопад', 'Heavy snowfall'],
  ['небольшой дождь', 'Light rain'],
  ['умеренный дождь', 'Moderate rain'],
  ['сильный дождь', 'Heavy rain'],
  ['ледяной дождь', 'Freezing rain'],
  ['ливневый дождь', 'Rain showers'],
  ['небольшой снег', 'Light snow'],
  ['умеренный снег', 'Moderate snow'],
  ['сильный снег', 'Heavy snow'],
  ['снежные зёрна', 'Snow grains'],
  ['снежные зерна', 'Snow grains'],
  ['ледяной туман', 'Freezing fog'],
  ['смерч / воронка', 'Tornado / funnel cloud'],
  ['осадки сейчас', 'Precipitation'],
  ['без осадков', 'No precipitation'],
  ['преим. ясно', 'Mostly clear'],
  ['мм рт. ст.', 'mmHg'],
  ['малооблачно', 'Partly cloudy'],
  ['снегопад', 'Snow showers'],
  ['пасмурно', 'Overcast'],
  ['позёмок', 'Drifting snow'],
  ['поземок', 'Drifting snow'],
  ['ливень', 'Rain showers'],
  ['метель', 'Blowing snow'],
  ['морось', 'Drizzle'],
  ['осадки', 'Precipitation'],
  ['дымка', 'Mist'],
  ['туман', 'Fog'],
  ['дождь', 'Rain'],
  ['гроза', 'Thunderstorm'],
  ['шквал', 'Squall'],
  ['мгла', 'Haze'],
  ['снег', 'Snow'],
  ['град', 'Hail'],
  ['ясно', 'Clear'],
  ['м/с', 'm/s'],
]

export const WEATHER_EN_TERMS = [...new Set(WEATHER_PHRASES_EN.map(([, en]) => en))]
  .sort((a, b) => b.length - a.length)

const PUBLIC_WEATHER_GLYPHS = ['☀️', '☀', '🌤️', '🌤', '⛅', '☁️', '☁', '🌫️', '🌫', '🌦️', '🌦', '🌧️', '🌧', '🌨️', '🌨', '⛈️', '⛈']
const PUBLIC_WEATHER_PHRASES = WEATHER_PHRASES_EN
  .filter(([ru]) => ru !== 'м/с' && ru !== 'мм рт. ст.')
  .flatMap(([ru, en]) => [[ru, ru], [en, ru]])
  .sort((a, b) => b[0].length - a[0].length)

/**
 * Sanitizes weather text for public client cards & Telegram alerts:
 * retains ONLY allowlisted weather glyph, numeric temperature/wind/rain%, and known dictionary phenomena.
 * Arbitrary raw provider text is dropped cleanly so untranslated strings never reach clients.
 */
export function sanitizePublicWeather(raw, structured = null) {
  if (structured && typeof structured === 'object') {
    const code = Number.isInteger(structured.code) ? structured.code : null
    const [wGlyph, wRu] = code !== null ? wmoWeatherPair(code) : ['', '']
    const temp = Number.isFinite(structured.tempC) ? `${Math.round(structured.tempC)} °C` : ''
    const wind = Number.isFinite(structured.windMs) && structured.windMs >= 0 ? `${Math.round(structured.windMs)} м/с` : ''
    const joined = [wGlyph, temp, wRu, wind].filter(Boolean).join(' ')
    if (joined) return joined
  }
  const s = String(raw || '').trim()
  if (!s) return ''
  const glyph = PUBLIC_WEATHER_GLYPHS.find(g => s.startsWith(g)) || ''
  const tempM = s.match(/([+-]?\d+(?:\.\d+)?)(\s*°)([Cc])?/)
  const temp = tempM ? `${tempM[1]}${tempM[2]}C` : ''
  const windM = s.match(/(\d+(?:\.\d+)?)\s*(?:м\/с|m\/s)/i)
  const wind = windM ? `${windM[1]} м/с` : ''
  const pctM = s.match(/\b(\d{1,3})\s*%/)
  const pct = pctM && Number(pctM[1]) <= 100 ? `${pctM[1]}%` : ''
  const low = s.toLowerCase()
  const matched = []
  let masked = low
  for (const [needle, canonicalRu] of PUBLIC_WEATHER_PHRASES) {
    const nLow = needle.toLowerCase()
    const idx = masked.indexOf(nLow)
    if (idx === -1) continue
    const before = idx > 0 ? masked[idx - 1] : ''
    const after = idx + nLow.length < masked.length ? masked[idx + nLow.length] : ''
    if (/[a-zа-яё]/i.test(before) || /[a-zа-яё]/i.test(after)) continue
    if (!matched.includes(canonicalRu)) matched.push(canonicalRu)
    masked = masked.slice(0, idx) + ' '.repeat(nLow.length) + masked.slice(idx + nLow.length)
    if (matched.length >= 2) break
  }
  const desc = matched.length ? matched.map((m, i) => (i === 0 ? m.charAt(0).toUpperCase() + m.slice(1) : m)).join(', ') : ''
  if (!temp && !desc && !wind && !pct) return ''
  return [glyph, temp, desc, pct, wind].filter(Boolean).join(' ')
}

export function statusEn(status) {
  return STATUS_EN[status] || status || ''
}

export function weatherEn(text) {
  let out = String(text || '')
  if (!out || !/[а-яё]/i.test(out)) return out
  for (const [ru, en] of WEATHER_PHRASES_EN) {
    const escaped = ru.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
    const re = new RegExp(`(?<![а-яё])${escaped}(?![а-яё])`, 'gi')
    out = out.replace(re, en)
  }
  return out
}

export function aircraftAgeText(age,lang) {
  const s = String(age || '')
  const simple=/^(\d+) (?:год|года|лет|years?)$/.exec(s)
  if(simple&&lang!=='ru'){
    const one=simple[1]==='1'
    const unit={en:one?'year':'years',de:one?'Jahr':'Jahre',es:one?'año':'años',sr:'год.','cnr-Cyrl':'год.'}[lang]||'god.'
    return simple[1]+' '+unit
  }
  const m = lang !== 'ru' && /^(\d+) (?:год|года|лет) \((первый полёт|выпущен) в (\d{4}) г\.\)$/.exec(s)
  if (!m) return s
  if(lang!=='en'){
    const [age,unit,built,first]={
      de:['Alter','J.','Baujahr','Erstflug'],es:['Edad',m[1]==='1'?'año':'años','Fabricación','Primer vuelo'],
      hr:['Starost','god.','Proizvodnja','Prvi let'],bs:['Starost','god.','Proizvodnja','Prvi let'],
      'sr-Latn':['Starost','god.','Proizvodnja','Prvi let'],'cnr-Latn':['Starost','god.','Proizvodnja','Prvi let'],
      sr:['Старост','год.','Производња','Први лет'],'cnr-Cyrl':['Старост','год.','Производња','Први лет'],
    }[lang]
    return `${age} ${m[1]} ${unit} · ${m[2]==='выпущен'?built:first} ${m[3]}`
  }
  return `${m[1]} ${m[1] === '1' ? 'year' : 'years'} (${m[2] === 'выпущен' ? 'built' : 'first flight'} in ${m[3]})`
}
