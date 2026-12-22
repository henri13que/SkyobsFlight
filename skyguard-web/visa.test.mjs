import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { evaluateDestination, evaluateTransit, normalizeDocsProfile } from './visa.mjs'

const rulesData = JSON.parse(readFileSync(new URL('./visa-rules.json', import.meta.url), 'utf8'))

test('visa-rules.json covers 47 countries and carries required Option A metadata', () => {
  const keys = Object.keys(rulesData.rules)
  assert.ok(keys.length >= 47)
  for (const [k, r] of Object.entries(rulesData.rules)) {
    assert.match(k, /^RU->[A-Z]{2}$/)
    assert.ok(r.verifiedAt)
    assert.ok(r.sourceUrl.startsWith('https://'))
    assert.ok(['high', 'caution'].includes(r.confidence))
  }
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
})
