// Cross-browser, 100% local barcode decoder for boarding passes (QR, PDF417, Aztec).
// Strategy:
// 1) Native BarcodeDetector (when available & returns a code)
// 2) Lazy-loaded self-hosted ZXing (QR, PDF417, Aztec) with multiple scales & bottom-half crop
// 3) Lazy-loaded self-hosted jsQR (QR with inverted fallback)
// Never uploads images anywhere; strictly same-origin scripts (CSP script-src 'self').

const scriptPromises = new Map()

export function loadScriptOnce(src) {
  if (scriptPromises.has(src)) return scriptPromises.get(src)
  const p = new Promise((resolve, reject) => {
    const s = document.createElement('script')
    s.src = src
    s.async = true
    s.onload = () => resolve(true)
    s.onerror = () => {
      scriptPromises.delete(src)
      reject(new Error('load_failed:' + src))
    }
    document.head.append(s)
  })
  scriptPromises.set(src, p)
  return p
}

function drawCanvas(bmp, maxEdge, cropTopFrac = 0, cropHeightFrac = 1) {
  const sw = bmp.width
  const sh = Math.max(1, Math.floor(bmp.height * cropHeightFrac))
  const sy = Math.floor(bmp.height * cropTopFrac)
  const scale = Math.min(1, maxEdge / Math.max(sw, sh))
  const dw = Math.max(1, Math.round(sw * scale))
  const dh = Math.max(1, Math.round(sh * scale))
  const canvas = document.createElement('canvas')
  canvas.width = dw
  canvas.height = dh
  const ctx = canvas.getContext('2d', { willReadFrequently: true })
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, dw, dh)
  ctx.drawImage(bmp, 0, sy, sw, sh, 0, 0, dw, dh)
  return { canvas, ctx, width: dw, height: dh }
}

function tryJsQr(imageData) {
  if (typeof window.jsQR !== 'function') return null
  const hit = window.jsQR(imageData.data, imageData.width, imageData.height, { inversionAttempts: 'attemptBoth' })
  if (hit?.data) return { rawValue: hit.data.trim(), format: 'qr_code', engine: 'jsQR' }
  return null
}

function tryZxing(canvas) {
  const Z = window.ZXing
  if (!Z?.MultiFormatReader || !Z?.HTMLCanvasElementLuminanceSource || !Z?.BinaryBitmap || !Z?.HybridBinarizer) return null
  const hints = new Map()
  if (Z.DecodeHintType?.POSSIBLE_FORMATS && Z.BarcodeFormat) {
    hints.set(Z.DecodeHintType.POSSIBLE_FORMATS, [
      Z.BarcodeFormat.QR_CODE,
      Z.BarcodeFormat.PDF_417,
      Z.BarcodeFormat.AZTEC,
    ])
  }
  if (Z.DecodeHintType?.TRY_HARDER) hints.set(Z.DecodeHintType.TRY_HARDER, true)
  const reader = new Z.MultiFormatReader()
  if (reader.setHints) reader.setHints(hints)
  const src = new Z.HTMLCanvasElementLuminanceSource(canvas)
  for (const useInverted of [false, true]) {
    try {
      const lum = useInverted && src.invert ? src.invert() : src
      const res = reader.decode(new Z.BinaryBitmap(new Z.HybridBinarizer(lum)))
      const text = res?.getText?.()?.trim()
      if (text) {
        const fmt = res.getBarcodeFormat?.()
        const name = fmt === Z.BarcodeFormat?.PDF_417 ? 'pdf417'
          : fmt === Z.BarcodeFormat?.AZTEC ? 'aztec' : 'qr_code'
        return { rawValue: text, format: name, engine: 'ZXing' }
      }
    } catch {}
  }
  return null
}

export async function decodeBarcodeFromFile(file) {
  const bmp = await createImageBitmap(file)
  try {
    // 1) Native BarcodeDetector (if available and actually works on this OS/browser)
    if ('BarcodeDetector' in window) {
      try {
        const det = new window.BarcodeDetector()
        const codes = await det.detect(bmp)
        const hit = codes?.find(c => c?.rawValue?.trim())
        if (hit) return { rawValue: hit.rawValue.trim(), format: hit.format || 'qr_code', engine: 'native' }
      } catch {}
    }

    // 2) Load self-hosted offline decoders lazily (both zero-CDN)
    await Promise.allSettled([
      typeof window.ZXing === 'undefined' ? loadScriptOnce('/zxing.js') : Promise.resolve(),
      typeof window.jsQR === 'undefined' ? loadScriptOnce('/jsqr.js') : Promise.resolve(),
    ])

    // 3) Try full image (high & medium resolution) + lower half & middle crops (typical boarding pass layout)
    const passes = [
      [1800, 0, 1],
      [1000, 0, 1],
      [1400, 0.35, 0.65],
      [1400, 0.15, 0.7],
      [1400, 0, 0.55],
    ]
    for (const [maxEdge, top, hFrac] of passes) {
      const { canvas, ctx, width, height } = drawCanvas(bmp, maxEdge, top, hFrac)
      const z = tryZxing(canvas)
      if (z) return z
      const imgData = ctx.getImageData(0, 0, width, height)
      const j = tryJsQr(imgData)
      if (j) return j
    }
    return null
  } finally {
    bmp.close?.()
  }
}
