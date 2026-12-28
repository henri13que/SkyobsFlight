import test from 'node:test'
import assert from 'node:assert/strict'
import {identifyLegs,createManualTripGroup} from './routes.mjs'
test('legacy legs can be grouped and keep their identity across reloads',()=>{
  const old=[{number:'AA1'},{number:'AA2'},{id:'saved'},{id:'saved'}]
  const legs=identifyLegs(old)
  const ids=legs.map(r=>r.id)
  assert.equal(new Set(ids).size,4)
  assert.equal(ids[2],'saved')
  assert.deepEqual(identifyLegs(old),legs)
  assert.equal(identifyLegs(legs)[0],legs[0])
  assert.deepEqual(createManualTripGroup({},'',ids).groups[0].flightIds,ids)
})
