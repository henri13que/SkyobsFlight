// One entry point for pass and card codes: QR, PDF417 and Aztec. Everything is drawn in the browser.
import { qrSvgElement } from './qr.mjs'
import { loadPdf417Tables, pdf417SvgElement } from './pdf417.mjs'
import { loadScriptOnce } from './barcode-scan.mjs'

/** Reads any spelling: PKBarcodeFormatAztec, AZTEC, qr_code, PDF_417. */
export function codeFormat(value) {
  const name = String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '')
  return name.includes('pdf417') ? 'pdf417' : name.includes('aztec') ? 'aztec' : 'qr'
}

/** Square matrix of 0 and 1 rows, or null when the text does not fit one code. */
export function encodeAztecMatrix(text, ZXing = globalThis.ZXing) {
  const value = String(text || '')
  if (!value || value.length > 600 || !ZXing?.AztecCodeWriter) return null
  // The encoder reads the text as Latin-1.
  if ([...value].some(ch => ch.codePointAt(0) > 255)) return null
  try {
    const bits = new ZXing.AztecCodeWriter().encode(value, ZXing.BarcodeFormat.AZTEC, 0, 0, new Map())
    const size = bits.getWidth()
    return Array.from({ length: size }, (_, y) => Array.from({ length: size }, (_, x) => bits.get(x, y) ? 1 : 0))
  } catch { return null }
}

function aztecSvgElement(text, pxSize) {
  const matrix = encodeAztecMatrix(text)
  if (!matrix) return null
  const quiet = 2
  const total = matrix.length + quiet * 2
  const NS = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(NS, 'svg')
  for (const [name, value] of Object.entries({ viewBox: `0 0 ${total} ${total}`, width: pxSize, height: pxSize, role: 'img', 'aria-label': 'Aztec', 'shape-rendering': 'crispEdges' })) svg.setAttribute(name, String(value))
  svg.classList.add('passQrSvg')
  const back = document.createElementNS(NS, 'rect')
  back.setAttribute('width', String(total))
  back.setAttribute('height', String(total))
  back.setAttribute('fill', '#ffffff')
  const path = document.createElementNS(NS, 'path')
  path.setAttribute('fill', '#000000')
  path.setAttribute('d', matrix.flatMap((row, y) => row.map((dark, x) => dark ? `M${x + quiet},${y + quiet}h1v1h-1z` : '')).join(''))
  svg.append(back, path)
  return svg
}

/** The code in the wanted format. QR is the fallback when another format cannot be drawn. */
export async function codeSvg(text, format, pxSize) {
  const kind = codeFormat(format)
  try {
    if (kind === 'pdf417') {
      const svg = pdf417SvgElement(text, pxSize, await loadPdf417Tables())
      if (svg) return svg
    } else if (kind === 'aztec') {
      if (typeof globalThis.ZXing === 'undefined') await loadScriptOnce('/zxing.js')
      const svg = aztecSvgElement(text, pxSize)
      if (svg) return svg
    }
  } catch {}
  return qrSvgElement(text, pxSize)
}

/** Adds the code to a box at once for QR and after loading the encoder for the other formats. */
export function placeCode(box, text, format, pxSize) {
  if (codeFormat(format) === 'qr') {
    const svg = qrSvgElement(text, pxSize)
    if (svg) box.prepend(svg)
    return Boolean(svg)
  }
  codeSvg(text, format, codeFormat(format) === 'pdf417' ? Math.round(pxSize * 1.7) : pxSize).then(svg => { if (svg) box.prepend(svg) })
  return true
}
