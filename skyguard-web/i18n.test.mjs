import test from 'node:test'
import assert from 'node:assert/strict'
import { applyWebLang, formatBaggageI18n, tKey, tr, translateText } from './i18n.mjs'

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
