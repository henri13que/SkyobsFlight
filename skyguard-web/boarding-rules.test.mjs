import test from 'node:test'
import assert from 'node:assert/strict'
import {
  computeBoardingDeadlines,
  extractEmbeddedJpegsFromPdf,
  groupPassesByFlight,
} from './boarding-rules.mjs'

test('computeBoardingDeadlines matches official carrier and hub rules', () => {
  assert.equal(computeBoardingDeadlines({ flightNumber: 'B2975', depCode: 'MSQ' }).gateCloseMin, 40)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'W61336', depCode: 'AGP' }).gateCloseMin, 30)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'FR1234', depCode: 'STN' }).gateCloseMin, 30)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'DP403', depCode: 'VKO' }).gateCloseMin, 20)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'DP404', depCode: 'LED' }).gateCloseMin, 25)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'JU500', depCode: 'BEG', distKm: 7000 }).gateCloseMin, 40)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'TK1', depCode: 'IST', distKm: 8025 }).boardingStartMin, 60)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'SU100', depCode: 'SVO', model: 'A359' }).boardingStartMin, 60)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'SQ30', depCode: 'SIN', distKm: 15000 }).gateCloseMin, 30)
  assert.equal(computeBoardingDeadlines({ flightNumber: 'SU20', depCode: 'SVO', isDomestic: true }).boardingStartMin, 40)
})

test('groupPassesByFlight merges family tickets on same leg', () => {
  const groups = groupPassesByFlight([
    { id: '1', number: 'TK1', from: 'IST', to: 'JFK', date: '2026-12-23' },
    { id: '2', number: 'tk 1', from: 'IST', to: 'JFK', date: '2026-12-23' },
    { id: '3', number: 'W61336', from: 'AGP', to: 'WAW', date: '2026-12-25' },
  ])
  assert.equal(groups.length, 2)
  assert.equal(groups[0].items.length, 2)
  assert.equal(groups[1].items.length, 1)
})

test('extractEmbeddedJpegsFromPdf locates embedded JPEG byte streams cleanly', () => {
  const fakeJpeg = new Uint8Array([0xff, 0xd8, 0xff, ...new Array(1500).fill(0x42), 0xff, 0xd9])
  const pdf = new Uint8Array([0x25, 0x50, 0x44, 0x46, ...fakeJpeg, 0x25, 0x25, 0x45, 0x4f, 0x46])
  const hits = extractEmbeddedJpegsFromPdf(pdf)
  assert.equal(hits.length, 1)
  assert.equal(hits[0].length, fakeJpeg.length)
  assert.equal(hits[0][0], 0xff)
  assert.equal(hits[0][hits[0].length - 1], 0xd9)
})
