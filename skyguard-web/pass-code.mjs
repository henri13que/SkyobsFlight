// One entry point for pass and card codes: QR, PDF417 and Aztec. Everything is drawn in the browser.
import { qrSvgElement } from './qr.mjs'
import { loadPdf417Tables, pdf417SvgElement } from './pdf417.mjs'
import { loadScriptOnce } from './barcode-scan.mjs'
import { getWebLang, tr, uiFormat } from './i18n.mjs'

/** Reads any spelling: PKBarcodeFormatAztec, AZTEC, qr_code, PDF_417. */
export function codeFormat(value) {
  const name = String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '')
  return name.includes('pdf417') ? 'pdf417' : name.includes('aztec') ? 'aztec' : 'qr'
}

export function codeFormatLabel(format) {
  const kind = codeFormat(format)
  return kind === 'pdf417' ? 'PDF417' : kind === 'aztec' ? 'Aztec' : 'QR'
}

/** Square matrix of 0 and 1 rows, or null when the text does not fit one code. */
export function encodeAztecMatrix(text, ZXing = globalThis.ZXing) {
  const value = String(text || '')
  // ISO/IEC 24778 Aztec full layer 32 holds up to 1,914 Latin-1 bytes.
  if (!value || value.length > 1900 || !ZXing?.AztecCodeWriter) return null
  // The encoder reads the text as Latin-1.
  if ([...value].some(ch => ch.codePointAt(0) > 255)) return null
  try {
    const bits = new ZXing.AztecCodeWriter().encode(value, ZXing.BarcodeFormat.AZTEC, 0, 0, new Map())
    const size = bits.getWidth()
    return Array.from({ length: size }, (_, y) => Array.from({ length: size }, (_, x) => bits.get(x, y) ? 1 : 0))
  } catch { return null }
}

/**
 * Full ISO/IEC 18004 QR matrix (Versions 1..40, up to 2,331 bytes ECC-M) via bundled local ZXing.
 * Preserves exact raw payloads (including long M2/M3 BCBP strings >213 bytes and trailing spaces) without truncation.
 */
export function encodeQrZxingMatrix(text, ZXing = globalThis.ZXing) {
  const value = String(text || '')
  if (!value || !ZXing?.QRCodeWriter) return null
  const isLatin1 = ![...value].some(ch => ch.codePointAt(0) > 255)
  const byteLen = new TextEncoder().encode(value).length
  if (byteLen > 2331) return null
  try {
    const hints = new Map()
    hints.set(ZXing.EncodeHintType.CHARACTER_SET, isLatin1 ? 'ISO-8859-1' : 'UTF-8')
    if (ZXing.QRCodeDecoderErrorCorrectionLevel?.M) {
      hints.set(ZXing.EncodeHintType.ERROR_CORRECTION, ZXing.QRCodeDecoderErrorCorrectionLevel.M)
    }
    hints.set(ZXing.EncodeHintType.MARGIN, 0)
    const bits = new ZXing.QRCodeWriter().encode(value, ZXing.BarcodeFormat.QR_CODE, 0, 0, hints)
    const width = bits.getWidth()
    const height = bits.getHeight()
    return Array.from({ length: height }, (_, y) => Array.from({ length: width }, (_, x) => bits.get(x, y) ? 1 : 0))
  } catch {
    return null
  }
}

function matrixSvgElement(matrix, pxSize, label, quiet = 4) {
  if (!matrix || !matrix.length || typeof document === 'undefined' || typeof document.createElementNS !== 'function') return null
  const height = matrix.length
  const width = matrix[0].length
  const totalW = width + quiet * 2
  const totalH = height + quiet * 2
  const NS = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(NS, 'svg')
  for (const [name, value] of Object.entries({ viewBox: `0 0 ${totalW} ${totalH}`, width: pxSize, height: pxSize, role: 'img', 'aria-label': label, 'shape-rendering': 'crispEdges' })) {
    svg.setAttribute(name, String(value))
  }
  svg.classList.add('passQrSvg')
  const back = document.createElementNS(NS, 'rect')
  back.setAttribute('width', String(totalW))
  back.setAttribute('height', String(totalH))
  back.setAttribute('fill', '#ffffff')
  const path = document.createElementNS(NS, 'path')
  path.setAttribute('fill', '#000000')
  path.setAttribute('d', matrix.flatMap((row, y) => row.map((dark, x) => dark ? `M${x + quiet},${y + quiet}h1v1h-1z` : '')).join(''))
  svg.append(back, path)
  return svg
}

function aztecSvgElement(text, pxSize) {
  return matrixSvgElement(encodeAztecMatrix(text), pxSize, 'Aztec', 2)
}

function qrZxingSvgElement(text, pxSize) {
  return matrixSvgElement(encodeQrZxingMatrix(text), pxSize, 'QR', 4)
}

export function codeRenderNotice(status, lang = getWebLang()) {
  if (!status) return ''
  if (status.unsupported) {
    return tr(
      'Этот код нельзя отрисовать на экране в текущем формате или размере — исходные данные талона сохранены без изменений.',
      'This code cannot be rendered on screen in its current format or size — the original pass payload is preserved intact.',
      lang,
    )
  }
  if (status.fallbackUsed) {
    return uiFormat(
      tr(
        'Выбранный формат (%1$s) не поддерживает длину или символы этого кода — показан QR с исходными данными без обрезки.',
        'The selected format (%1$s) does not support the length or characters of this code — showing QR with the original payload intact.',
        lang,
      ),
      codeFormatLabel(status.requestedFormat),
    )
  }
  return ''
}

async function ensureZxingLoaded() {
  if (typeof globalThis.ZXing !== 'undefined') return globalThis.ZXing
  try {
    await loadScriptOnce('/zxing.js')
  } catch {}
  return globalThis.ZXing
}

/**
 * Renders the exact payload without ever truncating it.
 * Reports whether the requested format succeeded, fell back to full QR, or is unsupported on screen.
 */
export async function renderCodeWithStatus(text, format, pxSize) {
  const payload = String(text ?? '')
  const requestedFormat = codeFormat(format)
  if (!payload) {
    return { svg: null, actualFormat: null, requestedFormat, fallbackUsed: false, unsupported: true }
  }
  try {
    if (requestedFormat === 'pdf417') {
      const svg = pdf417SvgElement(payload, pxSize, await loadPdf417Tables())
      if (svg) return { svg, actualFormat: 'pdf417', requestedFormat, fallbackUsed: false, unsupported: false }
    } else if (requestedFormat === 'aztec') {
      await ensureZxingLoaded()
      const svg = aztecSvgElement(payload, pxSize)
      if (svg) return { svg, actualFormat: 'aztec', requestedFormat, fallbackUsed: false, unsupported: false }
    }
  } catch {}

  const fastQr = qrSvgElement(payload, pxSize)
  if (fastQr) {
    return {
      svg: fastQr,
      actualFormat: 'qr',
      requestedFormat,
      fallbackUsed: requestedFormat !== 'qr',
      unsupported: false,
    }
  }

  await ensureZxingLoaded()
  const fullQr = qrZxingSvgElement(payload, pxSize)
  if (fullQr) {
    return {
      svg: fullQr,
      actualFormat: 'qr',
      requestedFormat,
      fallbackUsed: requestedFormat !== 'qr',
      unsupported: false,
    }
  }

  return { svg: null, actualFormat: null, requestedFormat, fallbackUsed: false, unsupported: true }
}

/** The code in the wanted format. Full QR is the fallback when another format cannot hold the exact payload. */
export async function codeSvg(text, format, pxSize) {
  const res = await renderCodeWithStatus(text, format, pxSize)
  return res.svg
}

/** Adds the code to a box at once for fast QR and via local encoders for long QR / PDF417 / Aztec, with explicit status when unsupported. */
export function placeCode(box, text, format, pxSize, { onStatus, lang = getWebLang() } = {}) {
  const payload = String(text ?? '')
  if (!payload) return false
  const kind = codeFormat(format)
  if (kind === 'qr') {
    const svg = qrSvgElement(payload, pxSize)
    if (svg) {
      box.prepend(svg)
      onStatus?.({ svg, actualFormat: 'qr', requestedFormat: 'qr', fallbackUsed: false, unsupported: false })
      return true
    }
  }
  const targetPx = kind === 'pdf417' ? Math.round(pxSize * 1.7) : pxSize
  renderCodeWithStatus(payload, format, targetPx).then(res => {
    box.querySelector?.('.passCodeStatusNote')?.remove?.()
    if (res.svg) box.prepend(res.svg)
    const noteText = codeRenderNotice(res, lang)
    if (noteText && typeof document !== 'undefined' && typeof document.createElement === 'function') {
      const note = document.createElement('small')
      note.className = 'passCodeStatusNote muted'
      note.setAttribute('role', 'status')
      note.textContent = noteText
      box.append(note)
    }
    onStatus?.(res)
  })
  return true
}
