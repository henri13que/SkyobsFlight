import test from 'node:test'
import assert from 'node:assert/strict'
import { encodeQrMatrix } from './qr.mjs'

test('encodeQrMatrix encodes IATA BCBP string into valid QR matrix with finder patterns', () => {
  const bcbp = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0042 100'
  const qr = encodeQrMatrix(bcbp)
  assert.ok(qr)
  assert.equal(qr.size, qr.version * 4 + 17)
  // Top-left 7x7 finder outer corners are dark (1) and center 3x3 is dark
  assert.equal(qr.modules[0][0], 1)
  assert.equal(qr.modules[0][6], 1)
  assert.equal(qr.modules[6][0], 1)
  assert.equal(qr.modules[3][3], 1)
  assert.equal(qr.modules[1][1], 0)
  // Top-right & bottom-left finder corners
  assert.equal(qr.modules[0][qr.size - 1], 1)
  assert.equal(qr.modules[qr.size - 1][0], 1)
  // Dark module
  assert.equal(qr.modules[qr.size - 8][8], 1)
})

test('encodeQrMatrix rejects empty or oversized input cleanly', () => {
  assert.equal(encodeQrMatrix(''), null)
  assert.equal(encodeQrMatrix('X'.repeat(500)), null)
})
