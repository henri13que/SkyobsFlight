import test from 'node:test'
import assert from 'node:assert/strict'
import {
  baggageRulesFor,
  formatBaggageRu,
  nextBaggageStatus,
  parseBagTag,
  totalBaggageWeightKg,
} from './baggage.mjs'

test('formatBaggageRu decodes multipliers, NIL, pounds and pieces', () => {
  assert.equal(formatBaggageRu('2x23KG'), '2 × 23 кг (46 кг)')
  assert.equal(formatBaggageRu('2×20k'), '2 × 20 кг (40 кг)')
  assert.equal(formatBaggageRu('2x1PC'), '2 места')
  assert.equal(formatBaggageRu('NIL'), 'Без багажа')
  assert.equal(formatBaggageRu('NONE'), 'Без багажа')
  assert.equal(formatBaggageRu('0P'), 'Без багажа')
  assert.equal(formatBaggageRu('1P'), '1 место')
  assert.equal(formatBaggageRu('50LB'), '50 фунтов (≈ 23 кг)')
  assert.equal(formatBaggageRu('0x23KG'), 'Без багажа')
})

test('parseBagTag decodes 10-digit and 9-digit IATA license plate numbers', () => {
  const tk = parseBagTag('0235 123456')
  assert.ok(tk)
  assert.equal(tk.plate, '0235123456')
  assert.equal(tk.airlineCode, '235')
  assert.equal(tk.serial, '123456')
  assert.equal(tk.airlineName, 'Turkish Airlines')
  assert.equal(tk.formattedPlate, '0235 123456')

  const su = parseBagTag('555-987654')
  assert.ok(su)
  assert.equal(su.plate, '0555987654')
  assert.equal(su.airlineName, 'Аэрофлот')

  assert.equal(parseBagTag('12345'), null)
  assert.equal(parseBagTag('0000123456'), null)
})

test('baggageRulesFor, nextBaggageStatus and totalBaggageWeightKg work cleanly', () => {
  assert.match(baggageRulesFor('VJ775'), /vietjetair/)
  assert.match(baggageRulesFor('W61336'), /wizzair/)
  assert.equal(baggageRulesFor('ZZ999'), '')
  assert.equal(nextBaggageStatus('home'), 'dropped')
  assert.equal(nextBaggageStatus('dropped'), 'transit')
  assert.equal(nextBaggageStatus('transit'), 'received')
  assert.equal(nextBaggageStatus('received'), 'home')
  assert.equal(nextBaggageStatus('delayed'), 'received')
  assert.equal(totalBaggageWeightKg([{ weightKg: 18.4 }, { weightKg: 12.1 }, { weightKg: null }]), 30.5)
})
