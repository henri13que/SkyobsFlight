import { formatBaggageI18n, SUPPORTED_LANGS } from './i18n.mjs'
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
  localizedBcbpLabel,
  bcbpDocCheckStatusRu,
  bcbpDocTypeRu,
  bcbpPassengerDescriptionRu,
  bcbpPassengerStatusRu,
  bcbpSourceRu,
} from './pass-enrich.mjs'
import { decodeWalletBackup, encodeWalletBackup } from './skyobs-backup.mjs'
import { loadPasses, PASS_STORE, restorePassesFromBackup } from './wallet.mjs'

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

test('encodeWalletBackup / decodeWalletBackup round-trips v2 wallet (passes, tickets, guests)', async () => {
  const bundle = {
    baggageItems: [{ id: 'b1', passId: 'p1', kind: 'checked', status: 'dropped', tagNumber: '0235123456', weightKg: 19.5 }],
    loungeCards: [{ id: 'l1', service: 'LoungeKey', rawValue: 'LK123456' }],
    travelWalletItems: [{ id: 't1', kind: 'insurance', title: 'Полис VZR' }],
    boardingPasses: [{
      id: 'bp-android-1',
      rawValue: 'M1IVANOV/IVAN         EABC123 SVOFCO SU 2404 363Y012A0045 100',
      passengerName: 'IVANOV/IVAN',
      pnr: 'ABC123',
      fromIata: 'SVO',
      toIata: 'FCO',
      flightNumber: 'SU2404',
      flightDateIso: '2026-12-29',
      seat: '12A',
      displayFormat: 'PDF_417',
    }],
    tickets: [{ id: 'tk-1', pnr: 'ABC123', ticketNumber: '555-2109876543', route: 'SVO → FCO' }],
    guestPassIds: ['bp-android-1'],
  }
  const bytes = await encodeWalletBackup(bundle, 'сильный-пароль-2026')
  const restored = await decodeWalletBackup(bytes, 'сильный-пароль-2026')
  assert.equal(restored.schemaVersion, 2)
  assert.deepEqual(restored.baggageItems, bundle.baggageItems)
  assert.deepEqual(restored.loungeCards, bundle.loungeCards)
  assert.deepEqual(restored.travelWalletItems, bundle.travelWalletItems)
  assert.deepEqual(restored.boardingPasses, bundle.boardingPasses)
  assert.deepEqual(restored.tickets, bundle.tickets)
  assert.deepEqual(restored.guestPassIds, bundle.guestPassIds)
  await assert.rejects(() => decodeWalletBackup(bytes, 'wrong-password-123'))

  const mem = new Map()
  const prevStorage = globalThis.localStorage
  globalThis.localStorage = {
    getItem: k => (mem.has(k) ? mem.get(k) : null),
    setItem: (k, v) => { mem.set(k, String(v)) },
    removeItem: k => { mem.delete(k) },
  }
  try {
    const count = restorePassesFromBackup(restored.boardingPasses)
    assert.equal(count, 1)
    const saved = loadPasses()
    assert.equal(saved.length, 1)
    assert.equal(saved[0].id, 'bp-android-1')
    assert.equal(saved[0].number, 'SU2404')
    assert.equal(saved[0].from, 'SVO')
    assert.equal(saved[0].to, 'FCO')
    assert.equal(saved[0].date, '2026-12-29')
    assert.equal(saved[0].seat, '12A')
    assert.equal(saved[0].displayFormat, 'pdf417')
    assert.ok(mem.has(PASS_STORE))
  } finally {
    if (prevStorage === undefined) delete globalThis.localStorage
    else globalThis.localStorage = prevStorage
  }
})

test('allowances and boarding pass codes are localized in every app language', () => {
  const allowances = ['NIL', '', '1PC', '2PC', '2X23KG', '50LB']
  const fields = [
    [bcbpPassengerDescriptionRu, '7'], [bcbpPassengerStatusRu, '7'],
    [bcbpDocCheckStatusRu, '1'], [bcbpSourceRu, 'K'], [bcbpDocTypeRu, 'I'],
  ]
  const expected = {
    "ru": ["Без багажа", "Не указан в талоне", "1 место", "2 места", "2 × 23 кг (46 кг)", "50 фунтов (≈ 23 кг)", "Ребёнок без сопровождения", "Переоформлен на другой рейс", "Требуется проверка на стойке", "Киоск саморегистрации", "Маршрутная квитанция"],
    "en": ["No checked bag", "Not listed on pass", "1 piece", "2 pieces", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Unaccompanied minor", "Rebooked on another flight", "Check at the desk required", "Self-service kiosk", "Itinerary receipt"],
    "hr": ["Nema predane prtljage", "Nije navedeno na propusnici", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samoposlužni kiosk", "Potvrda itinerera"],
    "bs": ["Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"],
    "cnr-Latn": ["Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Maloljetnik bez pratnje", "Prebačeno na drugi let", "Potrebna provjera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"],
    "cnr-Cyrl": ["Нема предатог пртљага", "Није наведено на карти", "1 ком.", "2 ком.", "2 × 23 кг (46 кг)", "50 фунт. (≈ 23 кг)", "Малољетник без пратње", "Пребачено на други лет", "Потребна провјера на шалтеру", "Самоуслужни киоск", "Потврда итинерера"],
    "sr-Latn": ["Nema predatog prtljaga", "Nije navedeno na karti", "1 kom.", "2 kom.", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Maloletnik bez pratnje", "Prebačeno na drugi let", "Potrebna provera na šalteru", "Samouslužni kiosk", "Potvrda itinerera"],
    "sr": ["Нема предатог пртљага", "Није наведено на карти", "1 ком.", "2 ком.", "2 × 23 кг (46 кг)", "50 фунт. (≈ 23 кг)", "Малолетник без пратње", "Пребачено на други лет", "Потребна провера на шалтеру", "Самоуслужни киоск", "Потврда итинерера"],
    "de": ["Kein Aufgabegepäck", "Nicht auf der Bordkarte", "1 Gepäckstück", "2 Gepäckstücke", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Alleinreisendes Kind", "Auf anderen Flug umgebucht", "Prüfung am Schalter erforderlich", "Check-in-Automat", "Reiseplanbeleg"],
    "es": ["Sin equipaje facturado", "No figura en la tarjeta", "1 pieza", "2 piezas", "2 × 23 kg (46 kg)", "50 lb (≈ 23 kg)", "Menor no acompañado", "Reubicado en otro vuelo", "Revisión en mostrador requerida", "Quiosco de autoservicio", "Recibo de itinerario"],
  }
  assert.deepEqual(Object.keys(expected), SUPPORTED_LANGS)
  for (const lang of SUPPORTED_LANGS) {
    assert.deepEqual([
      ...allowances.map(raw => formatBaggageI18n(raw, lang)),
      ...fields.map(([decode, code]) => localizedBcbpLabel(decode, code, lang)),
    ], expected[lang], lang)
    assert.equal(formatBaggageI18n('  Airline-specific  ', lang), 'Airline-specific', lang)
    for (const [decode] of fields) assert.equal(localizedBcbpLabel(decode, 'ZZ', lang), 'ZZ', lang)
  }
})
