import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { ageLabel, applyWebLang, formatBaggageI18n, staticEn, statusLabel, tKey, tr, translateText, UNTRANSLATED_DIALOGS, weatherLabel } from './i18n.mjs'
import { formatAircraftAge } from './live-extras.mjs'
import { connection, duration, estimateMct } from './routes.mjs'
import { shareText, timeline } from './model.mjs'
import { formatCountryTip } from './country-info.mjs'
import { evaluateDestination, evaluateTransit, getVisaBenefits, visaOptionLabel, VISA_OPTIONS } from './visa.mjs'
import { explain } from './api-client.mjs'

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

test('tr switches cleanly between RU and EN', () => {
  assert.equal(tr('Кошелёк', 'Wallet', 'ru'), 'Кошелёк')
  assert.equal(tr('Кошелёк', 'Wallet', 'en'), 'Wallet')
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
  assert.equal(connection(a, b, {}, true), 'Below MCT · 30m (MCT ≈ 45 min)')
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
      // Rule notes exist only in Russian, so they must be marked as such.
      if (cyrillic.test(ev.detail)) assert.match(ev.detail, /Note in Russian: /)
    }
    const airports = { SVO: [, , , , , , 'RU'], MAD: [, , , , , , 'ES'], JFK: [, , , , , , 'US'] }
    const transit = evaluateTransit({ profile, prevLeg: { from: 'SVO', to: 'MAD' }, nextLeg: { from: 'MAD', to: 'JFK' }, airports, rulesData: rules })
    assert.match(transit.text, /^⚠️ Transfer visa \(ES\): /)
  })
  assert.match(getVisaBenefits('US').title, /США/)
})
