import test from 'node:test'
import assert from 'node:assert/strict'
import { formatBaggageI18n, tr } from './i18n.mjs'

test('tr switches cleanly between RU and EN', () => {
  assert.equal(tr('Кошелёк', 'Wallet', 'ru'), 'Кошелёк')
  assert.equal(tr('Кошелёк', 'Wallet', 'en'), 'Wallet')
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
