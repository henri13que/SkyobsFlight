import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { encodePdf417Matrix, setPdf417TablesFromSource } from './pdf417.mjs'

const require = createRequire(import.meta.url)
const zxingSrc = readFileSync(new URL('./zxing.js', import.meta.url), 'utf8')
const ZXing = require('./zxing.js')

test('encodePdf417Matrix produces a valid IATA BCBP barcode decodable by ZXing PDF417Reader', () => {
  const tables = setPdf417TablesFromSource(zxingSrc)
  const bcbp = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0023 100'
  const mat = encodePdf417Matrix(bcbp, tables)
  assert.ok(mat && mat.rows >= 3 && mat.width > 80)

  // Rasterize into an RGBA image with quiet zone and run real ZXing PDF417Reader
  const scaleX = 2
  const scaleY = 6
  const padX = 12
  const padY = 12
  const w = mat.width * scaleX + padX * 2
  const h = mat.rows * scaleY + padY * 2
  const lum = new Uint8ClampedArray(w * h)
  lum.fill(255)
  for (let r = 0; r < mat.rows; r++) {
    for (let c = 0; c < mat.width; c++) {
      if (mat.modules[r][c] === 1) {
        for (let dy = 0; dy < scaleY; dy++) {
          const yy = padY + r * scaleY + dy
          for (let dx = 0; dx < scaleX; dx++) {
            lum[yy * w + padX + c * scaleX + dx] = 0
          }
        }
      }
    }
  }
  const source = new ZXing.RGBLuminanceSource(lum, w, h)
  const bitmap = new ZXing.BinaryBitmap(new ZXing.HybridBinarizer(source))
  const reader = new ZXing.MultiFormatReader()
  const hints = new Map()
  hints.set(ZXing.DecodeHintType.POSSIBLE_FORMATS, [ZXing.BarcodeFormat.PDF_417])
  hints.set(ZXing.DecodeHintType.TRY_HARDER, true)
  const result = reader.decode(bitmap, hints)
  assert.equal(result.getText(), bcbp)
})

test('encodePdf417Matrix rejects empty or oversized input cleanly', () => {
  const tables = setPdf417TablesFromSource(zxingSrc)
  assert.equal(encodePdf417Matrix('', tables), null)
  assert.equal(encodePdf417Matrix('A'.repeat(1200), tables), null)
})
