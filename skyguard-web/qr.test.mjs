import test from 'node:test'
import assert from 'node:assert/strict'
import { createRequire } from 'node:module'
import { encodeQrMatrix } from './qr.mjs'

const ZXing = createRequire(import.meta.url)('./zxing.js')

function decodeQrPure(qr) {
  const scale = 3
  const pad = 4 * scale
  const n = qr.size
  const W = n * scale + pad * 2
  const lum = new Uint8ClampedArray(W * W).fill(255)
  for (let y = 0; y < n; y++) {
    for (let x = 0; x < n; x++) {
      if (qr.modules[y][x] === 1) {
        for (let dy = 0; dy < scale; dy++) {
          const yy = pad + y * scale + dy
          for (let dx = 0; dx < scale; dx++) lum[yy * W + pad + x * scale + dx] = 0
        }
      }
    }
  }
  const bmp = new ZXing.BinaryBitmap(new ZXing.HybridBinarizer(new ZXing.RGBLuminanceSource(lum, W, W)))
  const hints = new Map([[ZXing.DecodeHintType.PURE_BARCODE, true]])
  return new ZXing.QRCodeReader().decode(bmp, hints).getText()
}

function samplePayload(len) {
  const alpha = 'ABCDEFGHJKLMNPQRSTUVWXYZ0123456789/ '
  let s = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0042 100'
  if (len <= s.length) return s.slice(0, len)
  let x = (len * 2654435761) >>> 0
  while (s.length < len - 2) {
    x = (Math.imul(x, 1664525) + 1013904223) >>> 0
    s += alpha[(x >>> 16) % alpha.length]
  }
  return (s + '  ').slice(0, len)
}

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
  assert.equal(decodeQrPure(qr), bcbp)
})

test('D04: encodeQrMatrix supports ISO/IEC 18004 Versions 1..40 in both Alphanumeric (up to 3,391) and Byte (up to 2,331) modes with exact ZXing round-trip decode', () => {
  // Cover every version jump including D04 critical sizes 213, 214, 519, 520, 521, 577, 614, 1000, 1500, 2331
  const sizes = [14, 213, 214, 252, 330, 519, 520, 521, 577, 614, 811, 1000, 1500, 2000, 2331]
  for (const len of sizes) {
    const payload = samplePayload(len)
    const qr = encodeQrMatrix(payload)
    assert.ok(qr, `Expected QR matrix for ${len} chars`)
    assert.equal(qr.size, qr.version * 4 + 17)
    assert.equal(decodeQrPure(qr), payload, `ZXing decode mismatch for ${len} chars (V${qr.version})`)
  }
  // Max Byte-mode V40 (2,331 bytes with lowercase chars) and max Alphanumeric-mode V40 (3,391 chars)
  const byte2331 = samplePayload(2331).toLowerCase()
  const qrByte40 = encodeQrMatrix(byte2331)
  assert.equal(qrByte40.version, 40)
  assert.equal(decodeQrPure(qrByte40), byte2331)

  const alnum3391 = samplePayload(3391)
  const qrAlnum40 = encodeQrMatrix(alnum3391)
  assert.equal(qrAlnum40.version, 40)
  assert.equal(decodeQrPure(qrAlnum40), alnum3391)
})

test('encodeQrMatrix rejects empty or oversized (>2331 byte-mode / >3391 alphanumeric) input cleanly', () => {
  assert.equal(encodeQrMatrix(''), null)
  assert.equal(encodeQrMatrix('x'.repeat(2332)), null)
  assert.equal(encodeQrMatrix('X'.repeat(3392)), null)
})
