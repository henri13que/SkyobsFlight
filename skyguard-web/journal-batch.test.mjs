import test from 'node:test'
import assert from 'node:assert/strict'
import {appendSelectedLegs} from './journal.mjs'
test('batch keeps original entries and ignores exact repeats',()=>{
  const a={day:'2026-01-01',from:'BEG',to:'TIV',number:'JU1',clock:'15:00'}
  const b={...a,day:'2026-01-02'}
  assert.deepEqual(appendSelectedLegs([a],[a,b]),[a,b])
})
