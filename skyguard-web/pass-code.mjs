// One entry point for pass and card codes: QR, PDF417 and Aztec. Everything is drawn in the browser.
import { encodeQrMatrix, encodeQrPayloadBytes, qrSvgElement } from './qr.mjs'
import { encodePdf417Matrix, loadPdf417Tables, pdf417SvgElement } from './pdf417.mjs'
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
 * Preserves exact raw payloads (including long M2/M3/M4 BCBP strings and trailing spaces) without truncation.
 */
export function encodeQrZxingMatrix(text, ZXing = globalThis.ZXing, { encoding = '' } = {}) {
  const value = String(text ?? '')
  if (!value || !ZXing?.QRCodeWriter) return null
  const isLatin1 = ![...value].some(ch => ch.codePointAt(0) > 255)
  const enc = String(encoding || '').trim().toLowerCase()
  const useLatin1 = /^(iso-?8859-?1|latin-?1|windows-?1252|us-?ascii|ascii)$/.test(enc)
    ? isLatin1
    : (enc === 'utf-8' || enc === 'utf8' ? false : isLatin1)
  const byteLen = encodeQrPayloadBytes(value, useLatin1 ? 'ISO-8859-1' : 'UTF-8').length
  if (byteLen > 2331) return null
  try {
    const hints = new Map()
    hints.set(ZXing.EncodeHintType.CHARACTER_SET, useLatin1 ? 'ISO-8859-1' : 'UTF-8')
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

function qrZxingSvgElement(text, pxSize, opts = {}) {
  return matrixSvgElement(encodeQrZxingMatrix(text, globalThis.ZXing, opts), pxSize, 'QR', 4)
}

export function codeRenderNotice(status, lang = getWebLang()) {
  if (!status) return ''
  if (status.unsupported) {
    if (status.requestedFormat && Array.isArray(status.availableAlternatives) && status.availableAlternatives.length) {
      return uiFormat(
        tr(
          'Формат %1$s не поддерживает длину или символы этого кода. Оригинальные данные сохранены без изменений. Можно открыть оригинал или вручную выбрать другой формат (учтите, что не каждый сканер в аэропорту принимает другой формат).',
          'Format %1$s does not support the length or characters of this code. The original payload is preserved intact. You can inspect the original or manually switch format (note that not every airport scanner accepts another format).',
          lang,
        ),
        codeFormatLabel(status.requestedFormat),
      )
    }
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

export function formatMismatchNotice(actualFormat, originalFormat, lang = getWebLang()) {
  if (!actualFormat || !originalFormat) return ''
  const actual = codeFormat(actualFormat)
  const original = codeFormat(originalFormat)
  if (actual === original) return ''
  return uiFormat(
    tr(
      'Показан формат %1$s (оригинал: %2$s). Не каждый сканер в аэропорту принимает другой формат.',
      'Showing %1$s (original: %2$s). Not every airport gate scanner accepts another format.',
      lang,
    ),
    codeFormatLabel(actual),
    codeFormatLabel(original),
  )
}

export function appendOriginalPayloadControl(box, payload, lang = getWebLang()) {
  if (!box || !payload || typeof document === 'undefined' || typeof document.createElement !== 'function') return null
  box.querySelector?.('.passRawPayloadBox')?.remove?.()
  const wrap = document.createElement('div')
  wrap.className = 'passRawPayloadBox'
  wrap.addEventListener('click', ev => ev.stopPropagation())
  wrap.addEventListener('dblclick', ev => ev.stopPropagation())

  const row = document.createElement('div')
  row.className = 'passRawPayloadActs'
  const showBtn = document.createElement('button')
  showBtn.type = 'button'
  showBtn.className = 'quiet miniBtn'
  showBtn.textContent = tr('Показать оригинал кода', 'Show original payload', lang)

  const copyBtn = document.createElement('button')
  copyBtn.type = 'button'
  copyBtn.className = 'quiet miniBtn'
  copyBtn.textContent = tr('Скопировать оригинал', 'Copy original', lang)

  const pre = document.createElement('pre')
  pre.className = 'passRawPayload'
  pre.hidden = true
  pre.textContent = String(payload)

  showBtn.onclick = ev => {
    ev.stopPropagation()
    pre.hidden = !pre.hidden
    showBtn.textContent = pre.hidden
      ? tr('Показать оригинал кода', 'Show original payload', lang)
      : tr('Скрыть оригинал кода', 'Hide original payload', lang)
  }
  copyBtn.onclick = async ev => {
    ev.stopPropagation()
    try {
      await navigator?.clipboard?.writeText?.(String(payload))
      copyBtn.textContent = tr('Скопировано', 'Copied', lang)
      setTimeout(() => { copyBtn.textContent = tr('Скопировать оригинал', 'Copy original', lang) }, 1800)
    } catch {
      pre.hidden = false
    }
  }
  row.append(showBtn, copyBtn)
  wrap.append(row, pre)
  box.append(wrap)
  return wrap
}

async function ensureZxingLoaded() {
  if (typeof globalThis.ZXing !== 'undefined') return globalThis.ZXing
  try {
    await loadScriptOnce('/zxing.js')
  } catch {}
  return globalThis.ZXing
}

function canEncodeInFormat(payload, kind, { encoding = '', pdfTables = null } = {}) {
  if (!payload) return false
  if (kind === 'qr') return Boolean(encodeQrMatrix(payload, { encoding }))
  if (kind === 'aztec') return Boolean(encodeAztecMatrix(payload, globalThis.ZXing))
  if (kind === 'pdf417') {
    const bytes = new TextEncoder().encode(payload)
    if (bytes.length > 1108) return false
    if (pdfTables) return Boolean(encodePdf417Matrix(payload, pdfTables))
    return true
  }
  return false
}

/**
 * Renders the exact payload without ever truncating it or silently substituting another format.
 * By default (`allowFallback = false`), returns `{ svg: null, actualFormat: null, unsupported: true, availableAlternatives }`
 * when the requested format cannot hold the payload, so the UI never shows a different format under the old label.
 */
export async function renderCodeWithStatus(text, format, pxSize, { encoding = '', allowFallback = false } = {}) {
  const payload = String(text ?? '')
  const requestedFormat = codeFormat(format)
  if (!payload) {
    return { svg: null, actualFormat: null, requestedFormat, fallbackUsed: false, unsupported: true, availableAlternatives: [] }
  }
  let pdfTables = null
  try {
    if (requestedFormat === 'qr') {
      const fastQr = qrSvgElement(payload, pxSize, { encoding })
      if (fastQr) {
        return { svg: fastQr, actualFormat: 'qr', requestedFormat, fallbackUsed: false, unsupported: false, availableAlternatives: [] }
      }
      await ensureZxingLoaded()
      const fullQr = qrZxingSvgElement(payload, pxSize, { encoding })
      if (fullQr) {
        return { svg: fullQr, actualFormat: 'qr', requestedFormat, fallbackUsed: false, unsupported: false, availableAlternatives: [] }
      }
    } else if (requestedFormat === 'pdf417') {
      pdfTables = await loadPdf417Tables()
      const svg = pdf417SvgElement(payload, pxSize, pdfTables)
      if (svg) return { svg, actualFormat: 'pdf417', requestedFormat, fallbackUsed: false, unsupported: false, availableAlternatives: [] }
    } else if (requestedFormat === 'aztec') {
      await ensureZxingLoaded()
      const svg = aztecSvgElement(payload, pxSize)
      if (svg) return { svg, actualFormat: 'aztec', requestedFormat, fallbackUsed: false, unsupported: false, availableAlternatives: [] }
    }
  } catch {}

  // Never silently substitute another barcode format unless explicitly requested (`allowFallback: true`).
  const availableAlternatives = []
  for (const candidate of ['qr', 'pdf417', 'aztec']) {
    if (candidate === requestedFormat) continue
    if (candidate === 'aztec') await ensureZxingLoaded()
    if (candidate === 'pdf417' && !pdfTables) {
      try { pdfTables = await loadPdf417Tables() } catch {}
    }
    if (canEncodeInFormat(payload, candidate, { encoding, pdfTables })) availableAlternatives.push(candidate)
  }

  if (allowFallback && requestedFormat !== 'qr') {
    const fallbackQr = qrSvgElement(payload, pxSize, { encoding }) || (await ensureZxingLoaded(), qrZxingSvgElement(payload, pxSize, { encoding }))
    if (fallbackQr) {
      return {
        svg: fallbackQr,
        actualFormat: 'qr',
        requestedFormat,
        fallbackUsed: true,
        unsupported: false,
        availableAlternatives,
      }
    }
  }

  return { svg: null, actualFormat: null, requestedFormat, fallbackUsed: false, unsupported: true, availableAlternatives }
}

/** The code in the wanted format (never silently substitutes another format). */
export async function codeSvg(text, format, pxSize, opts = {}) {
  const res = await renderCodeWithStatus(text, format, pxSize, opts)
  return res.svg
}

/** Adds the code to a box synchronously for QR (V1..V40) and via local encoders for PDF417/Aztec, with honest unavailable UI + original payload access. */
export function placeCode(box, text, format, pxSize, { onStatus, onSwitchFormat, lang = getWebLang(), encoding = '' } = {}) {
  const payload = String(text ?? '')
  if (!payload) return false
  const kind = codeFormat(format)
  if (kind === 'qr') {
    const svg = qrSvgElement(payload, pxSize, { encoding })
    if (svg) {
      box.prepend(svg)
      onStatus?.({ svg, actualFormat: 'qr', requestedFormat: 'qr', fallbackUsed: false, unsupported: false, availableAlternatives: [] })
      return true
    }
  }
  const targetPx = kind === 'pdf417' ? Math.round(pxSize * 1.7) : pxSize
  renderCodeWithStatus(payload, format, targetPx, { encoding }).then(res => {
    box.querySelector?.('.passCodeStatusNote')?.remove?.()
    box.querySelector?.('.passRawPayloadBox')?.remove?.()
    box.querySelector?.('.passAltFormatRow')?.remove?.()
    if (res.svg) box.prepend(res.svg)
    const noteText = codeRenderNotice(res, lang)
    if (noteText && typeof document !== 'undefined' && typeof document.createElement === 'function') {
      const note = document.createElement('small')
      note.className = 'passCodeStatusNote muted'
      note.setAttribute('role', 'status')
      note.textContent = noteText
      box.append(note)
    }
    if (res.unsupported && typeof document !== 'undefined' && typeof document.createElement === 'function') {
      if (onSwitchFormat && res.availableAlternatives?.length) {
        const altRow = document.createElement('div')
        altRow.className = 'passAltFormatRow'
        for (const alt of res.availableAlternatives) {
          const btn = document.createElement('button')
          btn.type = 'button'
          btn.className = 'segChip'
          btn.textContent = uiFormat(tr('Попробовать %1$s', 'Try %1$s', lang), codeFormatLabel(alt))
          btn.onclick = ev => { ev.stopPropagation(); onSwitchFormat(alt) }
          altRow.append(btn)
        }
        box.append(altRow)
      }
      appendOriginalPayloadControl(box, payload, lang)
    }
    onStatus?.(res)
  })
  return true
}
