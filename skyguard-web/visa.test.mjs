import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { evaluateDestination, evaluateTransit, normalizeDocsProfile } from './visa.mjs'

const rulesData = JSON.parse(readFileSync(new URL('./visa-rules.json', import.meta.url), 'utf8'))

test('visa-rules.json covers 88 verified 2026 rules and carries required metadata', () => {
  const keys = Object.keys(rulesData.rules)
  assert.ok(keys.length >= 88)
  for (const [k, r] of Object.entries(rulesData.rules)) {
    assert.match(k, /^RU->[A-Z]{2}$/)
    assert.ok(r.verifiedAt)
    assert.ok(r.sourceUrl.startsWith('https://'))
    assert.ok(['high', 'caution'].includes(r.confidence))
  }
})

test('new Balkan, Caribbean and Oceania rules handle 5y RO/SI, XK caution, PF no auto-exempt, PG PNGDAC', () => {
  const ruBio = normalizeDocsProfile({ citizenships: ['RU'], ruPassportType: 'biometric', expiryMonth: '2030-05', visas: [] })
  const nowMs = Date.parse('2026-12-22T00:00:00Z')

  const ro5y = evaluateDestination({ profile: { ...ruBio, ruPassportType: 'non_biometric', visas: ['SCHENGEN'] }, destCountry: 'RO', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(ro5y.level, 'error')
  assert.match(ro5y.detail, /5-летний/i)

  const xk = evaluateDestination({ profile: ruBio, destCountry: 'XK', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(xk.level, 'warn')

  const pfWithSchengen = evaluateDestination({ profile: { ...ruBio, visas: ['SCHENGEN'] }, destCountry: 'PF', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(pfWithSchengen.level, 'error')

  const pg = evaluateDestination({ profile: ruBio, destCountry: 'PG', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(pg.level, 'warn')
  assert.match(pg.detail, /PNGDAC/)

  const cu = evaluateDestination({ profile: ruBio, destCountry: 'CU', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(cu.level, 'ok')
  assert.match(cu.detail, /D'Viajeros/)

  // Conservative Caribbean & Oceania territory checks
  const awWithUs = evaluateDestination({ profile: { ...ruBio, visas: ['US'] }, destCountry: 'AW', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(awWithUs.level, 'error')
  const awWithSchengen = evaluateDestination({ profile: { ...ruBio, visas: ['SCHENGEN'] }, destCountry: 'AW', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(awWithSchengen.level, 'warn')
  const kyWithUs = evaluateDestination({ profile: { ...ruBio, visas: ['US'] }, destCountry: 'KY', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(kyWithUs.level, 'error')
  const kn = evaluateDestination({ profile: ruBio, destCountry: 'KN', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(kn.level, 'warn')
  assert.match(kn.detail, /KN-eTA/)
  const ncWithSchengen = evaluateDestination({ profile: { ...ruBio, visas: ['SCHENGEN'] }, destCountry: 'NC', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(ncWithSchengen.level, 'error')
})

test('2026 verified border updates: ME visa required, TH 30d + TDAC, CN visa-free, AL e-Visa, DE rejects 5y', () => {
  const ruBio = normalizeDocsProfile({ citizenships: ['RU'], ruPassportType: 'biometric', expiryMonth: '2030-05', visas: [] })
  const nowMs = Date.parse('2026-12-22T00:00:00Z')

  const meNoVisa = evaluateDestination({ profile: ruBio, destCountry: 'ME', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(meNoVisa.level, 'error')
  const meWithUs = evaluateDestination({ profile: { ...ruBio, visas: ['US'] }, destCountry: 'ME', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(meWithUs.level, 'warn')
  assert.equal(meWithUs.badge, 'По вашей визе*')

  const th = evaluateDestination({ profile: ruBio, destCountry: 'TH', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(th.level, 'ok')
  assert.match(th.badge, /30 дн\./)
  assert.match(th.detail, /TDAC/)

  const cn = evaluateDestination({ profile: ruBio, destCountry: 'CN', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(cn.level, 'ok')
  assert.match(cn.badge, /30 дн\./)

  const alNoVisa = evaluateDestination({ profile: ruBio, destCountry: 'AL', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(alNoVisa.level, 'warn')
  assert.equal(alNoVisa.badge, 'Нужна e-Visa / ETA')
  const alWithSchengen = evaluateDestination({ profile: { ...ruBio, visas: ['SCHENGEN'] }, destCountry: 'AL', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(alWithSchengen.level, 'warn')
  assert.equal(alWithSchengen.badge, 'По вашей визе*')

  const de5y = evaluateDestination({ profile: { ...ruBio, ruPassportType: 'non_biometric', visas: ['SCHENGEN'] }, destCountry: 'DE', flightDateIso: '2026-12-25', rulesData, nowMs })
  assert.equal(de5y.level, 'error')
  assert.match(de5y.detail, /5-летний/i)
})

test('evaluateDestination applies RU conservative policy, 5-yr passport warning, and expiry check', () => {
  const ruBio = normalizeDocsProfile({ citizenships: ['RU'], ruPassportType: 'biometric', expiryMonth: '2030-05', visas: [] })
  const tr = evaluateDestination({ profile: ruBio, destCountry: 'TR', flightDateIso: '2026-12-25', rulesData, nowMs: Date.parse('2026-12-22T00:00:00Z') })
  assert.equal(tr.level, 'ok')
  assert.match(tr.caution, /исключительно к прямому въезду/i)

  const fr5y = evaluateDestination({
    profile: { citizenships: ['RU'], ruPassportType: 'non_biometric', expiryMonth: '2028-01', visas: ['SCHENGEN'] },
    destCountry: 'FR',
    flightDateIso: '2026-12-25',
    rulesData,
    nowMs: Date.parse('2026-12-22T00:00:00Z'),
  })
  assert.equal(fr5y.level, 'error')
  assert.match(fr5y.detail, /5-летний/i)

  const staleTr = evaluateDestination({ profile: ruBio, destCountry: 'TR', flightDateIso: '2027-10-01', rulesData, nowMs: Date.parse('2027-10-01T00:00:00Z') })
  assert.equal(staleTr.stale, true)
  assert.equal(staleTr.level, 'warn')

  const shortExp = evaluateDestination({
    profile: { citizenships: ['RU'], ruPassportType: 'biometric', expiryMonth: '2027-02', visas: [] },
    destCountry: 'AE',
    flightDateIso: '2026-12-25',
    rulesData,
    nowMs: Date.parse('2026-12-22T00:00:00Z'),
  })
  assert.equal(shortExp.level, 'error')
  assert.match(shortExp.detail, /6 мес/i)
})

test('evaluateTransit flags Schengen transit, 2-stop Schengen, US/GB, and airport changes', () => {
  const airports = {
    IST: [0, 0, 'UTC', 0, 0, '', 'TR'],
    FRA: [0, 0, 'UTC', 0, 0, '', 'DE'],
    CDG: [0, 0, 'UTC', 0, 0, '', 'FR'],
    ORY: [0, 0, 'UTC', 0, 0, '', 'FR'],
    CUN: [0, 0, 'UTC', 0, 0, '', 'MX'],
    JFK: [0, 0, 'UTC', 0, 0, '', 'US'],
    LHR: [0, 0, 'UTC', 0, 0, '', 'GB'],
    LGW: [0, 0, 'UTC', 0, 0, '', 'GB'],
    PEK: [0, 0, 'UTC', 0, 0, '', 'CN'],
  }
  const noVisas = { citizenships: ['RU'], ruPassportType: 'biometric', visas: [] }

  const schengen = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'FRA' }, nextLeg: { from: 'FRA', to: 'CUN' }, airports, rulesData })
  assert.equal(schengen.level, 'error')
  assert.match(schengen.text, /Шенген/i)

  const twoStops = evaluateTransit({ profile: noVisas, prevLeg: { from: 'FRA', to: 'CDG' }, nextLeg: { from: 'ORY', to: 'CUN' }, airports, rulesData })
  assert.equal(twoStops.level, 'error')
  assert.match(twoStops.text, /Две остановки в Шенгене/i)
  assert.match(twoStops.text, /Смена аэропорта/i)

  const usTransit = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'JFK' }, nextLeg: { from: 'JFK', to: 'CUN' }, airports, rulesData })
  assert.equal(usTransit.level, 'error')

  const gbWithUs = evaluateTransit({ profile: { ...noVisas, visas: ['US'] }, prevLeg: { from: 'IST', to: 'LHR' }, nextLeg: { from: 'LHR', to: 'CUN' }, airports, rulesData })
  assert.equal(gbWithUs, null)

  const gbChange = evaluateTransit({ profile: { ...noVisas, visas: ['US'] }, prevLeg: { from: 'IST', to: 'LHR' }, nextLeg: { from: 'LGW', to: 'CUN' }, airports, rulesData })
  assert.equal(gbChange.level, 'warn')
  assert.match(gbChange.text, /Смена аэропорта/i)

  const cnTransit = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'PEK' }, nextLeg: { from: 'PEK', to: 'CUN' }, airports, rulesData })
  assert.equal(cnTransit.level, 'warn')
  assert.match(cnTransit.text, /24\/240 ч/i)

  const esAirports = { ...airports, MAD: [0, 0, 'UTC', 0, 0, '', 'ES'] }
  const esAtv = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'MAD' }, nextLeg: { from: 'MAD', to: 'CUN' }, airports: esAirports, rulesData })
  assert.equal(esAtv.level, 'error')
  assert.match(esAtv.text, /12 июля 2025/i)

  const frFromTr = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'CDG' }, nextLeg: { from: 'CDG', to: 'CUN' }, airports, rulesData })
  assert.equal(frFromTr.level, 'error')
  assert.match(frFromTr.text, /французская ATV/i)

  const hubAirports = { ...airports, MUC: [0, 0, 'UTC', 0, 0, '', 'DE'], PRG: [0, 0, 'UTC', 0, 0, '', 'CZ'] }
  const muc = evaluateTransit({ profile: { ...noVisas, ruPassportType: 'non_biometric' }, prevLeg: { from: 'IST', to: 'MUC' }, nextLeg: { from: 'MUC', to: 'CUN' }, airports: hubAirports, rulesData })
  assert.equal(muc.level, 'error')
  assert.match(muc.text, /23:30–04:30/)
  assert.match(muc.text, /НЕ принимает 5-летний/)
  const prg = evaluateTransit({ profile: noVisas, prevLeg: { from: 'IST', to: 'PRG' }, nextLeg: { from: 'PRG', to: 'CUN' }, airports: hubAirports, rulesData })
  assert.equal(prg.level, 'error')
  assert.match(prg.text, /Отказ гарантирован/)
})

test('visa language availability and citizenship notices match Android', async () => {
  const {visaAvailable, visaScope} = await import('./visa.mjs')
  for (const [lang, suffix] of Object.entries({"ru":"","en":"-en","sr":"-sr","cnr-Cyrl":"-sr-rME","sr-Latn":"-b+sr+Latn","cnr-Latn":"-bs-rME","hr":"-hr","bs":"-bs","de":"-de","es":"-es"})) {
    assert.equal(visaAvailable(lang), ['ru','en'].includes(lang))
    const xml = readFileSync(new URL(`../app/src/main/res/values${suffix}/strings_visa_scope.xml`, import.meta.url), 'utf8')
    for (const [key,value] of Object.entries(visaScope(lang))) {
      assert.ok(value && xml.includes(`name="visa_scope_${key}">${value}</string>`), lang+' '+key)
    }
  }
  assert.equal(visaAvailable('fr'), false)
})
