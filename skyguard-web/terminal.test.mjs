import test from 'node:test'
import assert from 'node:assert/strict'
import {parseFlights} from './normalize.mjs'

const flight = (departure, arrival) => ({
  carrier:{iata:'IB'}, flightNumber:3166,
  departure:{airport:{iata:'LHR'}, terminal:departure, scheduledTime:{utc:'2026-12-24T10:00Z'}},
  arrival:{airport:{iata:'MAD'}, terminal:arrival, scheduledTime:{utc:'2026-12-24T12:30Z'}},
})

test('terminal 0 from the source means the terminal is unknown', () => {
  const [row] = parseFlights([flight('0', '0')])
  assert.equal(row.departureTerminal, '')
  assert.equal(row.terminal, '')
})

test('real terminals are kept', () => {
  const [row] = parseFlights([flight('5', '4S')])
  assert.equal(row.departureTerminal, '5')
  assert.equal(row.terminal, '4S')
})
