import test from 'node:test'
import assert from 'node:assert/strict'
import {
  baggageRulesFor,
  formatBaggageRu,
  nextBaggageStatus,
  parseBagTag,
  totalBaggageWeightKg,
} from './baggage.mjs'
import {
  bcbpDocCheckStatusRu,
  bcbpDocTypeRu,
  bcbpPassengerDescriptionRu,
  bcbpPassengerStatusRu,
  bcbpSourceRu,
} from './pass-enrich.mjs'
import { decodeWalletBackup, encodeWalletBackup } from './skyobs-backup.mjs'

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

test('BCBP human-readable decoders match Android BcbpCodes', () => {
  assert.equal(bcbpPassengerStatusRu('1'), 'Зарегистрирован')
  assert.equal(bcbpPassengerDescriptionRu('2'), 'Женщина')
  assert.equal(bcbpDocCheckStatusRu('1'), 'Требуется проверка на стойке')
  assert.equal(bcbpSourceRu('W'), 'Веб-сайт')
  assert.equal(bcbpSourceRu('M'), 'Мобильное приложение')
  assert.equal(bcbpDocTypeRu('B'), 'Посадочный талон')
})

test('encodeWalletBackup / decodeWalletBackup round-trips baggage, lounge and travel wallet', async () => {
  const bundle = {
    baggageItems: [{ id: 'b1', passId: 'p1', kind: 'checked', status: 'dropped', tagNumber: '0235123456', weightKg: 19.5 }],
    loungeCards: [{ id: 'l1', service: 'LoungeKey', rawValue: 'LK123456' }],
    travelWalletItems: [{ id: 't1', kind: 'insurance', title: 'Полис VZR' }],
  }
  const bytes = await encodeWalletBackup(bundle, 'сильный-пароль-2026')
  const restored = await decodeWalletBackup(bytes, 'сильный-пароль-2026')
  assert.deepEqual(restored.baggageItems, bundle.baggageItems)
  assert.deepEqual(restored.loungeCards, bundle.loungeCards)
  assert.deepEqual(restored.travelWalletItems, bundle.travelWalletItems)
  await assert.rejects(() => decodeWalletBackup(bytes, 'wrong-password-123'))
})
