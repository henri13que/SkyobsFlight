import test from 'node:test'
import assert from 'node:assert/strict'
import {pilot} from './server.mjs'
test('Only public fields are returned until expiry or revocation', async t => {
  let now = 100
  const {server,issue} = pilot(() => now)
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve))
  t.after(() => server.close())
  const read = token => fetch('http://127.0.0.1:' + server.address().port + '/snapshot',
    {method:'POST',headers:{'X-Flight-Link':token}})
  const flight = {number:'ZZ101',airport:'HKG',terminal:'1',eta:'2026-12-19T18:19+08:00',updated:now}
  const a = issue({...flight,passenger:'private'},20)
  const b = issue(flight,10)
  assert.deepEqual(await (await read(a.token)).json(), {...flight,expires:120})
  a.revoke()
  assert.equal((await read(a.token)).status,404)
  now += 10
  assert.equal((await read(b.token)).status,404)
})
