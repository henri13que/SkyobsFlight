import test from 'node:test'
import assert from 'node:assert/strict'
import { validateTripEventDates, sanitizeTripEvent } from './trip-events.mjs'

const ALL_10_LOCALES = ['ru', 'en', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn', 'cnr-Latn', 'cnr-Cyrl']

test('validateTripEventDates rejects nonexistent calendar dates & inverted ranges and accepts leap day, single-day, and year crossover', () => {
  for (const bad of ['2027-02-29', '2027-02-31', '2027-04-31', '2027-13-01', '2027-00-10', '2027-01-00', '2027/05/01', '']) {
    const res = validateTripEventDates({ startDate: bad }, 'en')
    assert.equal(res.ok, false, `Expected invalid startDate: ${bad}`)
    assert.ok(res.startError, `Expected startError for: ${bad}`)
    assert.equal(sanitizeTripEvent({ title: 'Hotel', startDate: bad }), null)
  }

  // Valid leap day 2028-02-29
  assert.equal(validateTripEventDates({ startDate: '2028-02-29', endDate: '2028-03-02', freeCancelUntil: '2028-02-28' }, 'en').ok, true)
  assert.ok(sanitizeTripEvent({ title: 'Leap Hotel', startDate: '2028-02-29', endDate: '2028-03-02' }))

  // New Year crossover with timezone offset
  assert.equal(validateTripEventDates({ startDate: '2027-12-31', endDate: '2028-01-02', freeCancelUntil: '2027-12-30T18:00+02:00' }, 'en').ok, true)

  // Single-day booking
  assert.equal(validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-15' }, 'en').ok, true)
  assert.equal(validateTripEventDates({ startDate: '2027-06-15', endDate: '' }, 'en').ok, true)

  // Check-out before check-in rejected
  const inverted = validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-14' }, 'en')
  assert.equal(inverted.ok, false)
  assert.equal(inverted.startError, null)
  assert.ok(inverted.endError)
  assert.equal(sanitizeTripEvent({ title: 'Hotel', startDate: '2027-06-15', endDate: '2027-06-14' }).endDate, null)

  // Nonexistent endDate and freeCancelUntil rejected
  assert.ok(validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-04-31' }, 'en').endError)
  assert.ok(validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-18', freeCancelUntil: '2027-02-29' }, 'en').cancelError)
  assert.ok(validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-18', freeCancelUntil: '2027-06-14T25:00' }, 'en').cancelError)
})

test('date validation error messages localize across all 10 languages', () => {
  const enStart = validateTripEventDates({ startDate: '2027-02-29' }, 'en').startError
  const enRange = validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-14' }, 'en').endError
  const enCancel = validateTripEventDates({ startDate: '2027-06-15', freeCancelUntil: '2027-04-31' }, 'en').cancelError

  for (const lang of ALL_10_LOCALES) {
    const s = validateTripEventDates({ startDate: '2027-02-29' }, lang).startError
    const r = validateTripEventDates({ startDate: '2027-06-15', endDate: '2027-06-14' }, lang).endError
    const c = validateTripEventDates({ startDate: '2027-06-15', freeCancelUntil: '2027-04-31' }, lang).cancelError
    assert.ok(s && r && c, `Missing error strings in ${lang}`)
    if (lang !== 'en') {
      assert.notEqual(s, enStart, `Untranslated startError in ${lang}`)
      assert.notEqual(r, enRange, `Untranslated endError in ${lang}`)
      assert.notEqual(c, enCancel, `Untranslated cancelError in ${lang}`)
    }
  }
})
