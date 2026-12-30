import test from 'node:test'
import assert from 'node:assert/strict'
import { airlineByNumericCode, parsePassText, describeSeat, isConfirmedWindowSeat } from './pass-enrich.mjs'
import { SUPPORTED_LANGS } from './i18n.mjs'

test('airlineByNumericCode resolves major ticket prefixes', () => {
  assert.equal(airlineByNumericCode('421'), 'S7 Airlines')
  assert.equal(airlineByNumericCode('555'), 'Аэрофлот')
  assert.equal(airlineByNumericCode('235'), 'Turkish Airlines')
  assert.equal(airlineByNumericCode('000'), '')
})

test('parsePassText extracts e-ticket, baggage, boarding group, fare and self-transfer hint', () => {
  const sample = `
    Электронный билет: 421-2412345678
    Посадка до 18:20 · Группа посадки: B · Выход: A12 · Терминал: C
    Багаж: 23 кг · Ручная кладь: 10 кг · Тариф: QFLEX · Бронь: ABC123
    Внимание: самостоятельная пересадка (self-transfer), потребуется получить и сдать багаж.
  `
  const res = parsePassText(sample)
  assert.equal(res.eTicket, '421-2412345678')
  assert.equal(res.airlineNumericCode, '421')
  assert.equal(res.validatingCarrier, 'S7 Airlines')
  assert.equal(res.boarding, '18:20')
  assert.equal(res.boardingGroup, 'B')
  assert.equal(res.baggage, '23 КГ')
  assert.equal(res.carryOn, '10 КГ')
  assert.equal(res.fareCode, 'QFLEX')
  assert.equal(res.gate, 'A12')
  assert.equal(res.terminal, 'C')
  assert.equal(res.pnr, 'ABC123')
  assert.equal(res.ticketLinkType, 'self_transfer')
})

test('describeSeat gives offline side, position and approximate sun hint', () => {
  const svo = ['Moscow', '', 'Europe/Moscow', 55.97, 37.41, 'UUEE', 'RU']
  const ist = ['Istanbul', '', 'Europe/Istanbul', 41.27, 28.75, 'LTFM', 'TR']
  const day = Date.parse('2026-06-21T09:00:00Z')
  const hint = describeSeat('14A', svo, ist, day)
  assert.equal(hint.position, 'окно')
  assert.equal(hint.side, 'left')
  assert.match(hint.label, /левый борт/)
  assert.match(hint.label, /приблизительно/)

  const sched = describeSeat('12D', svo, ist, day, 'Airbus A321', '')
  assert.equal(sched.position, 'проход')
  assert.equal(sched.confirmed, false)
  assert.match(sched.label, /предполагаемый борт: Airbus A321/)

  const conf = describeSeat('12D', svo, ist, day, 'Embraer E195', 'VP-BZZ')
  assert.equal(conf.position, 'окно')
  assert.equal(conf.confirmed, true)
  assert.match(conf.label, /подтверждено: VP-BZZ \(Embraer E195\)/)
})

test('parsePassText rejects column headers like TERMINAL GATE and never steals passenger seat as gate', () => {
  const tkOcr = 'TURKISH AIRLINES\nTERMINAL GATE SEAT\nA 20 14C\nBOARDING TIME 04:10\nBAGGAGE 20KG'
  const res = parsePassText(tkOcr, '14C')
  assert.equal(res.terminal, undefined)
  assert.equal(res.gate, undefined)
  assert.equal(res.boarding, '04:10')
  assert.equal(res.baggage, '20KG')

  const valid = parsePassText('Terminal: A\nGate: 20\nSeat: 14C', '14C')
  assert.equal(valid.terminal, 'A')
  assert.equal(valid.gate, '20')
})

test('isConfirmedWindowSeat returns true only when aircraft layout confirms a window seat', () => {
  assert.equal(isConfirmedWindowSeat('14A', ''), false)
  assert.equal(isConfirmedWindowSeat('14A', 'Airbus A321'), true)
  assert.equal(isConfirmedWindowSeat('14F', 'Boeing 737-800'), true)
  assert.equal(isConfirmedWindowSeat('14C', 'Boeing 737-800'), false)
  assert.equal(isConfirmedWindowSeat('12D', 'Embraer E195'), true)
  assert.equal(isConfirmedWindowSeat('12D', 'Airbus A320'), false)
  assert.equal(isConfirmedWindowSeat('24K', 'Boeing 777-300ER'), true)
})

test('describeSeat localizes position, side, sun and aircraft across all 10 languages', () => {
  const svo = ['Moscow', '', 'Europe/Moscow', 55.97, 37.41, 'UUEE', 'RU']
  const ist = ['Istanbul', '', 'Europe/Istanbul', 41.27, 28.75, 'LTFM', 'TR']
  const day = Date.parse('2026-06-21T09:00:00Z')
  const expectedWindow = {
    ru: 'окно', en: 'window', de: 'Fenster', es: 'ventanilla',
    hr: 'prozor', bs: 'prozor', 'cnr-Latn': 'prozor', 'cnr-Cyrl': 'прозор', 'sr-Latn': 'prozor', sr: 'прозор',
  }
  for (const lang of SUPPORTED_LANGS) {
    const out = describeSeat('14A', svo, ist, day, 'Airbus A321', 'VP-BZZ', lang)
    assert.ok(out && out.label.includes(expectedWindow[lang]), `${lang} expected ${expectedWindow[lang]} in ${out?.label}`)
    if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
      assert.equal(/[А-Яа-яЁё]/.test(out.label), false, `${lang} leaked Cyrillic: ${out.label}`)
    }
    if (lang !== 'en') {
      assert.equal(out.label.includes('left side'), false, `${lang} leaked English left side: ${out.label}`)
      assert.equal(out.label.includes('confirmed:'), false, `${lang} leaked English confirmed: ${out.label}`)
    }
  }
})
