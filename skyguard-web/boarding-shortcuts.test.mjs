import {test} from 'node:test'
import assert from 'node:assert/strict'
import {passesForFlight} from './wallet.mjs'

const row = {number:'AF188', from:'CDG', to:'HKG'}
const date = '2030-02-16'
const leg = {...row, number:'AF 0188', date}
const pass = {...leg, raw:'test-only', seat:'12A'}

test('boarding shortcut requires matching local date, route and a usable pass', () => {
  for (const patch of [{archivedAt:1},{raw:''},{date:''},{date:'2030-02-17'},{to:'SIN'},{from:'ORY'},{number:'AF18'}]) {
    assert.deepEqual(passesForFlight([{...pass,...patch}],row,date),[])
  }
  assert.deepEqual(passesForFlight([pass],row,date),[pass])
})

test('boarding shortcut keeps every passenger and the matching connection', () => {
  const connection = {...pass, segments:[{...leg,from:'LHR',to:'CDG'}, {...leg,seat:'14C'}]}
  const matches = passesForFlight([pass,connection],row,date)
  assert.deepEqual(matches.map(p=>p.seat),['12A','14C'])
  assert.equal(connection.seat,'12A')
})

test('Rossiya SU/FV pass aliases preserve the actual leg and original barcode', () => {
  const su = {...pass,number:'SU 06123'}
  const fv = {...row,number:'FV6123'}
  assert.deepEqual(passesForFlight([su],fv,date),[su])
  assert.deepEqual(passesForFlight([{...pass,number:'SDM6123'}],su,date).map(p=>p.raw),[pass.raw])
  for(const changes of [{number:'SU6124'},{number:'SU6123A'},{date:'2030-02-17'},{from:'ORY'},{to:'SIN'},{archivedAt:1}])
    assert.deepEqual(passesForFlight([{...su,...changes}],fv,date),[])
  assert.deepEqual(passesForFlight([{...pass,number:'SU5999'}],{...row,number:'FV5999'},date),[])
})
