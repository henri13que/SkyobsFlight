import test from 'node:test'
import assert from 'node:assert/strict'
import {probeExample} from './sources.mjs'
test('probe examples match each provider input type',()=>{
  assert.equal(probeExample('oag'),'TK2')
  assert.equal(probeExample('yandex'),'LED')
  assert.equal(probeExample('sky'),'406531')
})
