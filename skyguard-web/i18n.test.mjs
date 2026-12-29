import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { ageLabel, applyWebLang, formatBaggageI18n, staticEn, statusLabel, SUPPORTED_LANGS, tKey, tr, translateText, UNTRANSLATED_DIALOGS, weatherLabel } from './i18n.mjs'
import { decodeMetarWx, weatherEn, wmoWeatherPair } from './terms.mjs'
import { formatAircraftAge } from './live-extras.mjs'
import { connection, duration, estimateMct, localPort } from './routes.mjs'
import { shareText, timeline } from './model.mjs'
import { formatCountryTip } from './country-info.mjs'
import { evaluateDestination, evaluateTransit, getVisaBenefits, visaOptionLabel, VISA_OPTIONS } from './visa.mjs'
import { explain } from './api-client.mjs'
import { transportHelp } from './sources.mjs'
import { describeSeat } from './pass-enrich.mjs'

const cyrillic = /[А-Яа-яЁё]/
// Runs fn with English selected, the way the browser stores it.
function inEnglish(fn) {
  const before = Object.getOwnPropertyDescriptor(globalThis, 'localStorage')
  Object.defineProperty(globalThis, 'localStorage', { configurable: true, value: { getItem: k => k === 'skyobs.lang.v1' ? 'en' : null } })
  try { return fn() } finally {
    if (before) Object.defineProperty(globalThis, 'localStorage', before)
    else delete globalThis.localStorage
  }
}

test('tr switches cleanly between RU, EN, BCSM, DE and ES locales', () => {
  assert.equal(tr('Кошелёк', 'Wallet', 'ru'), 'Кошелёк')
  assert.equal(tr('Кошелёк', 'Wallet', 'en'), 'Wallet')
  for (const lang of ['hr', 'bs', 'cnr-Latn', 'cnr-Cyrl', 'sr-Latn', 'sr', 'de', 'es']) {
    const nav = tKey('nav.flights', lang)
    assert.ok(nav && nav !== 'Flights' && nav !== 'Рейсы', `${lang} nav.flights should be localized: ${nav}`)
  }
  assert.match(tKey('nav.flights', 'sr'), /[А-Яа-яЉЊЏЂЋЧЖШ]/)
  assert.match(tKey('nav.flights', 'cnr-Cyrl'), /[А-Яа-яЉЊЏЂЋЧЖШ]/)
  assert.equal(tKey('hdr.modules', 'cnr-Latn').includes('Podešavanja'), true)
})

test('tKey and applyWebLang translate navigation and hub controls cleanly', () => {
  assert.equal(tKey('nav.flights', 'en'), 'Flights')
  assert.equal(tKey('nav.wallet', 'ru'), 'Кошелёк')
  assert.equal(tKey('hub.data', 'en'), 'Data & backups')
  const nodes = new Map()
  const makeNode = () => ({
    textContent: '',
    attrs: {},
    setAttribute(k, v) { this.attrs[k] = v },
  })
  for (const sel of ['#flightPage span', '#walletTab span', '#dataHubBtn', '#langToggleBtn', '#dataHubTitle']) {
    nodes.set(sel, makeNode())
  }
  const fakeDoc = {
    documentElement: { attrs: {}, setAttribute(k, v) { this.attrs[k] = v } },
    querySelector(sel) { return nodes.get(sel) || null },
    querySelectorAll() { return [] },
  }
  applyWebLang(fakeDoc, 'en')
  assert.equal(fakeDoc.documentElement.attrs.lang, 'en')
  assert.equal(nodes.get('#flightPage span').textContent, 'Flights')
  assert.equal(nodes.get('#walletTab span').textContent, 'Wallet')
  assert.equal(nodes.get('#dataHubBtn').attrs.title, 'Data & backups')
  assert.equal(nodes.get('#langToggleBtn').textContent, 'RU')
  assert.equal(nodes.get('#dataHubTitle').textContent, 'Data & backups')
})

test('formatBaggageI18n handles EN and RU allowances symmetrically', () => {
  assert.equal(formatBaggageI18n('', 'en'), 'Not listed on pass')
  assert.equal(formatBaggageI18n('NIL', 'en'), 'No checked bag')
  assert.equal(formatBaggageI18n('2x23KG', 'en'), '2 × 23 kg (46 kg)')
  assert.equal(formatBaggageI18n('1PC', 'en'), '1 piece')
  assert.equal(formatBaggageI18n('2PC', 'en'), '2 pieces')
  assert.equal(formatBaggageI18n('50LB', 'en'), '50 lb (≈ 23 kg)')
  assert.equal(formatBaggageI18n('2x23KG', 'ru'), '2 × 23 кг (46 кг)')
})

test('translateText converts UI phrases, units, and parameterized flight strings to EN', () => {
  assert.equal(translateText('Табло и аэропорты', 'en'), 'Boards & airports')
  assert.equal(translateText('Терм. 2B', 'en'), 'Term. 2B')
  assert.equal(translateText('Регистрация до ≈ 23.12 19:00 · Посадка до ≈ 23.12 19:15', 'en'), 'Check-in until ≈ 23.12 19:00 · Boarding until ≈ 23.12 19:15')
  assert.equal(translateText('2 ч 10 мин · 1250 км · схема', 'en'), '2 h 10 m · 1250 km · map')
  assert.equal(translateText('До вылета · 1 ч 15 мин', 'en'), 'Until departure · 1 h 15 m')
  assert.equal(translateText('Билет: 297 Wizz Air · кодшер', 'en'), 'Ticket: 297 Wizz Air · codeshare')
  assert.equal(translateText('Терм. 2B', 'ru'), 'Терм. 2B')
})

test('every static Russian text in index.html has an English version', () => {
  let html = readFileSync(new URL('./index.html', import.meta.url), 'utf8')
  html = html.slice(html.indexOf('<body'))
  for (const id of UNTRANSLATED_DIALOGS) {
    const from = html.indexOf(`<dialog id="${id}"`)
    assert.ok(from > 0, id)
    html = html.slice(0, from) + html.slice(html.indexOf('</dialog>', from))
  }
  const texts = html.replace(/<[^>]*>/g, '\u0000').split('\u0000')
  for (const m of html.matchAll(/ (?:title|placeholder|aria-label)="([^"]*)"/g)) texts.push(m[1])
  const missing = [...new Set(texts.map(x => x.replace(/\s+/g, ' ').trim()))].filter(x => cyrillic.test(x) && !staticEn(x))
  assert.deepEqual(missing, [])
  assert.ok(texts.filter(x => cyrillic.test(x)).length > 100)
  assert.ok(!cyrillic.test(staticEn('Рейсы хранятся только в этом браузере.'))) // added by pages.py
})

test('stored Russian statuses, weather and ages are translated only for display', () => {
  for (const s of ['Прибыл', 'В полёте', 'Отход от гейта', 'У гейта', 'Задержан', 'Отменён', 'Изменён маршрут', 'Посадка', 'Статус не получен']) {
    assert.ok(!cyrillic.test(statusLabel(s, true)), s)
    assert.equal(statusLabel(s, false), s)
  }
  assert.equal(statusLabel('Custom', true), 'Custom')
  assert.equal(weatherLabel('SVO 🌧 5 °C Дождь 3 м/с', true), 'SVO 🌧 5 °C Rain 3 m/s')
  assert.equal(weatherLabel('🌧 5 °C Дождь 3 м/с', false), '🌧 5 °C Дождь 3 м/с')
  const today = new Date('2026-12-24T12:00:00Z')
  assert.equal(ageLabel(formatAircraftAge('2014-05-01', today), true), '12 years (first flight in 2014)')
  assert.equal(ageLabel(formatAircraftAge('2025', today), true), '1 year (built in 2025)')
  assert.equal(ageLabel(formatAircraftAge('2018', today), false), '8 лет (выпущен в 2018 г.)')
})

test('routes, sharing and airport facts have an English form', () => {
  const a = { number: 'SU1', from: 'LED', to: 'SVO', departure: 1000, arrival: 3600000 }
  const b = { number: 'SU2', from: 'SVO', to: 'IST', departure: 3600000 + 1800000, arrival: 3600000 * 5 }
  assert.equal(duration(90060000, true), '1d 1h 1m')
  assert.equal(connection(a, b, {}, true), 'Short connection · 30m (Minimum connection time ≈ 45 min)')
  assert.match(connection(a, { ...b, from: 'DME', departure: 36000000, arrival: 40000000 }, {}, true), /^Airport change · SVO → DME · 9h$/)
  assert.ok(!cyrillic.test(JSON.stringify(estimateMct(a, b, {}, true))))
  assert.ok(!cyrillic.test(shareText({ ...a, terminal: 'B' }, 'UTC', true)))
  for (const now of [0, 2000, 9e9]) assert.ok(!cyrillic.test(timeline(a, now, true).label))
  assert.equal(formatCountryTip('IST', '', true), '🇹🇷 ' + new Intl.DisplayNames('en', { type: 'region' }).of('TR') + ' · Turkish Lira')
})

test('provider messages and visa hints follow the selected language', () => {
  const errors = ['credential', 'missing_key', 'input', 'flight', 'date', 'station', 'number', 'hex', 'changed', 'gateway_network', 'gateway_response', 'gateway_timeout', 'network', 'timeout', 'origin', 'redirect', 'format', 'endpoint', 'local_limit', 'provider']
  inEnglish(() => {
    for (const provider of ['oag', 'rapid', 'yandex', 'sky', 'adsb']) for (const mode of ['gateway', 'direct']) for (const error of errors) for (const status of [400, 401, 403, 404, 429, 502]) {
      const text = explain(provider, { status, error, retry: 5 }, mode)
      assert.ok(text && !cyrillic.test(text), text)
    }
    for (const [code] of VISA_OPTIONS) assert.ok(!cyrillic.test(visaOptionLabel(code) + JSON.stringify(getVisaBenefits(code))))
  })
  const rules = JSON.parse(readFileSync(new URL('./visa-rules.json', import.meta.url), 'utf8'))
  const profile = { citizenships: ['RU'], ruPassportType: 'non_biometric', expiryMonth: '2027-01', visas: [] }
  inEnglish(() => {
    for (const key of Object.keys(rules.rules)) {
      const ev = evaluateDestination({ profile, destCountry: key.slice(4), flightDateIso: '2026-12-25', rulesData: rules })
      assert.ok(!cyrillic.test(ev.badge + ev.caution), key + ' ' + ev.badge)
      assert.ok(!cyrillic.test(ev.detail), key + ' ' + ev.detail)
    }
    const airports = { SVO: [, , , , , , 'RU'], MAD: [, , , , , , 'ES'], JFK: [, , , , , , 'US'] }
    const transit = evaluateTransit({ profile, prevLeg: { from: 'SVO', to: 'MAD' }, nextLeg: { from: 'MAD', to: 'JFK' }, airports, rulesData: rules })
    assert.match(transit.text, /^⚠️ Transfer visa \(ES\): /)
  })
  assert.match(getVisaBenefits('US').title, /США/)
})

const source = name => readFileSync(new URL('./' + name, import.meta.url), 'utf8')
// The Yandex account has only a Russian interface, so its button names are quoted.
const withoutQuotes = text => text.replace(/«(?:Все продукты|Ещё|API Яндекс Расписаний)»/g, '')
const untranslated = texts => [...new Set(texts.map(x => x.trim()))].filter(x => cyrillic.test(x) && cyrillic.test(withoutQuotes(translateText(x, 'en'))))

test('the settings dialogs have an English version', () => {
  const html = source('index.html').replace(/<!--[^]*?-->/g, '')
  const texts = []
  for (const id of UNTRANSLATED_DIALOGS) {
    const from = html.indexOf(`<dialog id="${id}"`), dialog = html.slice(from, html.indexOf('</dialog>', from))
    assert.ok(from > 0, id)
    texts.push(...dialog.replace(/<[^>]*>/g, '\u0000').split('\u0000'))
    for (const m of dialog.matchAll(/ (?:title|placeholder|aria-label)="([^"]*)"/g)) texts.push(m[1])
  }
  for (const m of source('builder.mjs').matchAll(/'([^']*[а-яё][^']*)'/gi)) if (m[1] !== ' из ') texts.push(m[1])
  assert.ok(texts.filter(x => cyrillic.test(x)).length > 150)
  assert.deepEqual(untranslated(texts), [])
  for (const k of ['oag', 'rapid', 'variflight', 'yandex', 'sky', 'adsb']) for (const direct of [true, false]) for (const host of ['localhost', 'skyobs.pages.dev', 'example.org']) {
    const help = transportHelp(k, direct, host)
    assert.deepEqual(untranslated([help.label, help.text]), [])
  }
})

test('the Wallet has an English version, values included', () => {
  // Whole texts only: parts of longer lines are checked with values below.
  const texts = [...source('wallet.mjs').matchAll(/(?:\bel\([\w.]+, '\w+', |\w+\.placeholder = |\binp\(|\breport\(|\bbagText\(|textContent = )'([^']*)'(?! \+)/g)].map(m => m[1])
  const explicitPairs = [...source('wallet.mjs').matchAll(/\bt\('([^']+)', '([^']+)'\)/g)]
  assert.ok(texts.filter(x => cyrillic.test(x)).length + explicitPairs.length > 60)
  assert.deepEqual(untranslated(texts), [])
  for (const [, ru, en] of explicitPairs) assert.equal(tr(ru, en, 'en'), en)
  const port = (lat, lon) => [, , , lat, lon]
  for (const model of ['', 'A320', 'A350', 'E190', 'ATR 72', 'SU95']) for (const letter of 'ABCDEFGHK') for (const reg of ['', 'RA-1']) for (const hour of [0, 6, 12, 18]) {
    const seat = describeSeat('12' + letter, port(55, 37), port(41, 28), Date.UTC(2026, 5, 1, hour), model, reg)
    assert.deepEqual(untranslated([`Место 12${letter}: ${seat.label}`]), [])
  }
  assert.deepEqual(untranslated([
    'Статус: Багаж сдан, досмотр пройден · Пассажир: Взрослый с младенцем · Регистрация: Киоск саморегистрации · Документ: Маршрутная квитанция',
    '⚠️ Смена выхода: было B8 → стало B12', 'Багаж и бирки · 2 шт. · 31.5 кг', 'Чемодан · Сдаваемый · 23 кг', 'Билет: 555 Аэрофлот · кодшер', 'Бирка 0555 123456 · Аэрофлот', 'Бирка 0555 123456 · код 555',
    'PKPass добавлен: SU2130 · SVO → IST (2 сегм.)', 'QR распознан внутри PDF (jsQR): SU2130', 'Т.1 Г.B12', 'Лояльность · 2', 'Архив талонов (3)',
    'Въезд (RU → TR): Без визы до 90 дн.', 'Действителен до 01.01.2030 (запас 900 дн.)', 'Проверяю Яндекс Расписания…', 'Багаж: 1 · Лаунж-карты: 2 · Карточки: 3',
    '⚠️ Росавиация · KRR: действуют ограничения — ВВЕДЕНЫ временные ограничения',
  ]), [])
  assert.equal(translateText('Место 12A: окно · левый борт · подтверждено по борту RA-1', 'en'), 'Seat 12A: window · left side · confirmed by aircraft RA-1')
})

test('every visa note has an English version, equal in all copies', () => {
  const rules = JSON.parse(source('visa-rules.json'))
  const { en, ...rest } = rules
  const notes = new Set()
  JSON.stringify(rest, (_, v) => { if (typeof v === 'string' && cyrillic.test(v)) notes.add(v); return v })
  assert.ok(notes.size > 250)
  assert.deepEqual([...notes].filter(x => !en[x] || cyrillic.test(en[x])), [])
  assert.deepEqual(Object.keys(en).filter(x => !notes.has(x)), [])
  for (const copy of ['../data/visa-rules.json', '../app/src/main/assets/visa-rules.json']) assert.equal(source(copy), source('visa-rules.json'), copy)
})

test('the route diagram names cities in the language of the page', () => {
  const catalog = JSON.parse(source('catalog.json'))
  assert.equal(localPort(catalog, 'IST')[0], 'Стамбул')
  assert.equal(localPort(catalog, 'SVO')[0], 'Москва')
  assert.equal(localPort(catalog, 'SVO', true)[0], 'Moscow')
  assert.deepEqual(localPort(catalog, 'IST').slice(1), catalog.airports.IST.slice(1))
  assert.equal(localPort(catalog, 'XXX'), undefined)
})

test('weather and precipitation descriptions localize cleanly across all 10 languages', () => {
  const samples = [
    '🌨 -1 °C Снежные зёрна 4 м/с',
    '🌧 +6 °C Небольшой дождь 5 м/с',
    '🌧 +2 °C Ледяной дождь 7 м/с',
    '🌦 +14 °C Ливень 8 м/с',
    '⛈ +21 °C Гроза с градом 11 м/с',
    '🌨 -8 °C Сильный снегопад 6 м/с',
    '🌤 +18 °C Преимущественно ясно 3 м/с',
  ]
  for (const s of samples) {
    const en = weatherEn(s)
    assert.equal(cyrillic.test(en), false, `weatherEn leaked Cyrillic: ${en}`)
    for (const lang of SUPPORTED_LANGS) {
      if (lang === 'ru' || lang === 'sr' || lang === 'cnr-Cyrl') continue
      const out = weatherLabel(s, lang)
      assert.equal(cyrillic.test(out), false, `weatherLabel(${lang}) leaked Cyrillic: ${out}`)
    }
  }
  assert.equal(weatherLabel('🌨 -1 °C Снежные зёрна 4 м/с', 'en'), '🌨 -1 °C Snow grains 4 m/s')
  assert.equal(weatherLabel('🌨 -1 °C Снежные зёрна 4 м/с', 'de'), '🌨 -1 °C Schneegriesel 4 m/s')
  assert.equal(weatherLabel('🌨 -1 °C Снежные зёрна 4 м/с', 'es'), '🌨 -1 °C Granos de nieve 4 m/s')
  assert.equal(weatherLabel('🌨 -1 °C Снежные зёрна 4 м/с', 'hr'), '🌨 -1 °C Snježna zrna 4 m/s')
  assert.deepEqual(wmoWeatherPair(77), ['🌨', 'Снежные зёрна', 'Snow grains'])
  assert.deepEqual(decodeMetarWx('-SN BR'), { ru: 'Небольшой снег, дымка', en: 'Light snow, mist' })
})

test('route map and stored airport weather follow the app language',async()=>{
  const {routeMapLabel,weatherLabel}=await import('./i18n.mjs')
  for(const lang of ["ru","en","sr","cnr-Cyrl","sr-Latn","cnr-Latn","hr","bs","de","es"]){
    const labels=lang==='ru'||lang==='en'?null:JSON.parse(source('../app/src/main/resources/i18n/tr-'+lang+'.json'))
    const row=weatherLabel('К прилёту · 29.12 15:00 · -11 °C · осадки 0% · ветер 1 м/с',lang)
    assert.equal(row,weatherLabel('On arrival · 29.12 15:00 · -11 °C · rain 0% · wind 1 m/s',lang))
    assert.match(row,/15:00 · -11 °C/)
    if(labels){
      assert.equal(routeMapLabel(lang),labels['Route map · not live track'])
      assert.ok(row.startsWith(labels['On arrival'])&&row.includes(labels.Wind),lang)
      assert.equal(weatherLabel('Небольшой снег',lang),labels['Light snow'])
      assert.equal(weatherLabel('Переменная облачность',lang),labels['Partly cloudy'])
    }
  }
})

test('airport badges, low cloud, gusts and visibility use the same ten locales as Android',async()=>{
  const {weatherLabel,airportWarningLabel}=await import('./i18n.mjs')
  const keys=["Normal weather","Difficult weather","Hazardous weather","wind","Strong wind","Storm-force wind","gusts up to","Wind gusts up to","visibility","Very low visibility","low cloud","Low cloud","m","m/s"]
  const ru=["Погода в норме","Сложные метеоусловия","Опасные явления","ветер","Сильный ветер","Штормовой ветер","порывы до","Порывы ветра до","видимость","Очень низкая видимость","низкая облачность","Низкая облачность","м","м/с"]
  for(const lang of ["ru","en","sr","cnr-Cyrl","sr-Latn","cnr-Latn","hr","bs","de","es"]){
    const pack=lang==='ru'||lang==='en'?null:JSON.parse(source('../app/src/main/resources/i18n/tr-'+lang+'.json'))
    const t=pack?keys.map(key=>pack[key]):lang==='ru'?ru:keys
    for(const [i,key] of keys.entries()){
      if(key==='m'){
        assert.equal(airportWarningLabel('m · м · 183 m · 183 м',lang),`m · м · 183 ${t[i]} · 183 ${t[i]}`,lang)
        continue
      }
      assert.equal(airportWarningLabel(key,lang),t[i],lang+' '+key)
      assert.equal(airportWarningLabel(ru[i],lang),t[i],lang+' '+ru[i])
    }
    for(const line of ['wind 4 m/s · low cloud (~183 m) · -2 °C','ветер 4 м/с · низкая облачность (~183 м) · -2 °C']){
      assert.equal(weatherLabel(line,lang),`${t[3]} 4 ${t[13]} · ${t[10]} (~183 ${t[12]}) · -2 °C`,lang)
    }
    assert.equal(weatherLabel('Strong wind 9 m/s, gusts up to 22 m/s · Very low visibility (800 m)',lang),
      `${t[4]} 9 ${t[13]}, ${t[6]} 22 ${t[13]} · ${t[9]} (800 ${t[12]})`,lang)
  }
})

test('airport measurements use the selected locale for all ten languages',async()=>{
  const {airportDecimal}=await import('./airport-card.mjs')
  for(const lang of ["ru","en","sr","cnr-Cyrl","sr-Latn","cnr-Latn","hr","bs","de","es"]){
    assert.equal(airportDecimal(2.9,lang),lang==='en'?'2.9':'2,9',lang)
    assert.equal(airportDecimal(0.4,lang),lang==='en'?'0.4':'0,4',lang)
  }
})

test('saved Moscow route and interactive map labels follow each app language',async()=>{
  const {mapText,localPort}=await import('./routes.mjs')
  const data=JSON.parse(source('catalog.json'))
  const names={ru:'Москва',en:'Moscow',de:'Moskau',es:'Moscú',hr:'Moskva',bs:'Moskva','sr-Latn':'Moskva','cnr-Latn':'Moskva',sr:'Москва','cnr-Cyrl':'Москва'}
  for(const [lang,city] of Object.entries(names)){
    assert.equal(localPort(data,'VKO',lang)[0],city,lang)
    const labels=mapText(lang)
    if(lang!=='en') assert.doesNotMatch([labels.title,labels.departure,labels.arrival].join(' '),/Interactive map|Departure|Arrival/)
  }
})

test('tracking text uses the explicit locale and preserves standalone letters',async()=>{
  const {ageLabel,airportWarningLabel,weatherLabel,statusLabel}=await import('./i18n.mjs')
  const {connectionDuration}=await import('./routes.mjs')
  for(const lang of ["ru","en","sr","cnr-Cyrl","sr-Latn","cnr-Latn","hr","bs","de","es"]){
    assert.equal(airportWarningLabel('m · м',lang),'m · м')
    assert.match(connectionDuration(65*60000,lang),/1.*5/)
    assert.ok(statusLabel('По расписанию',lang))
    assert.equal(weatherLabel('wind 4 m/s',lang),airportWarningLabel('wind 4 m/s',lang))
    if(lang!=='en')assert.doesNotMatch(ageLabel('12 лет (первый полёт в 2014 г.)',lang),/years|first flight/)
  }
})
