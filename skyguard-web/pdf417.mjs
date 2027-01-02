// Spec-compliant PDF417 SVG generator (ISO/IEC 15438, Byte Compaction mode, ECC level 2).
// Reuses the canonical 2787-entry symbol/codeword lookup table already bundled in ./zxing.js
// so there is zero external CDN traffic and zero table duplication.
// Runs 100% locally in the browser and is round-trip verified against ZXing's PDF417Reader.

const START_PATTERN = 0x1FEA8 // 17 bits: 8-1-1-1-1-1-1-3
const STOP_PATTERN = 0x3FA29  // 18 bits: 7-1-1-3-1-1-1-2-1
const GF_MOD = 929
const EC_LEVEL = 2
const EC_LEN = 1 << (EC_LEVEL + 1) // 8 EC codewords

let cachedTables = null

function parseTablesFromZxingSource(src) {
  const anchor = src.indexOf('120256')
  if (anchor < 0) throw Error('PDF417 table anchor not found in zxing.js')
  const sStart = src.lastIndexOf('[', anchor)
  const sEnd = src.indexOf(']', sStart)
  const sym = src.slice(sStart + 1, sEnd).split(',').map(Number)
  const cStart = src.indexOf('[', sEnd)
  const cEnd = src.indexOf(']', cStart)
  const cw = src.slice(cStart + 1, cEnd).split(',').map(Number)
  if (sym.length !== 2787 || cw.length !== 2787) {
    throw Error('Unexpected PDF417 table size')
  }
  const tables = [new Int32Array(929), new Int32Array(929), new Int32Array(929)]
  for (let i = 0; i < 2787; i++) {
    const pattern = sym[i]
    const raw = cw[i] - 1 // 1-indexed in ZXing (1..2787)
    const cluster = Math.floor(raw / 929)
    const code = raw % 929
    if (cluster >= 0 && cluster < 3) tables[cluster][code] = pattern
  }
  cachedTables = tables
  return tables
}

export async function loadPdf417Tables(zxingSourceOverride = null) {
  if (cachedTables) return cachedTables
  if (typeof zxingSourceOverride === 'string') {
    return parseTablesFromZxingSource(zxingSourceOverride)
  }
  if (typeof fetch === 'function' && typeof globalThis.location !== 'undefined') {
    const res = await fetch('/zxing.js', { cache: 'force-cache' })
    if (!res.ok) throw Error('Cannot load zxing.js for PDF417 tables')
    return parseTablesFromZxingSource(await res.text())
  }
  throw Error('PDF417 tables not initialized')
}

export function setPdf417TablesFromSource(src) {
  return parseTablesFromZxingSource(src)
}

function gfExpTables() {
  const exp = new Int32Array(GF_MOD)
  exp[0] = 1
  for (let i = 1; i < GF_MOD; i++) exp[i] = (exp[i - 1] * 3) % GF_MOD
  return exp
}

const EXP3 = gfExpTables()

function computeEcc(dataCodewords, ecLen = EC_LEN) {
  // Polynomial division over GF(929) with generator prod_{i=1..ecLen}(x - 3^i)
  const poly = new Int32Array(ecLen + 1)
  poly[0] = 1
  for (let i = 1; i <= ecLen; i++) {
    const root = EXP3[i]
    for (let j = i; j >= 1; j--) {
      poly[j] = (poly[j] - (poly[j - 1] * root) % GF_MOD + GF_MOD) % GF_MOD
    }
  }
  // poly is descending degree [1, c1, c2, ..., c_ecLen]
  const rem = new Int32Array(ecLen)
  for (let i = 0; i < dataCodewords.length; i++) {
    const t = (dataCodewords[i] + rem[0]) % GF_MOD
    for (let j = 0; j < ecLen - 1; j++) {
      rem[j] = (rem[j + 1] + (t * (GF_MOD - poly[j + 1])) % GF_MOD) % GF_MOD
    }
    rem[ecLen - 1] = (t * (GF_MOD - poly[ecLen])) % GF_MOD
  }
  // Negate remainder mod 929
  const ecc = new Int32Array(ecLen)
  for (let i = 0; i < ecLen; i++) ecc[i] = rem[i] ? (GF_MOD - rem[i]) : 0
  return ecc
}

function encodeByteCompaction(bytes) {
  const out = []
  if (!bytes.length) return out
  out.push(bytes.length % 6 === 0 ? 924 : 901)
  let i = 0
  while (bytes.length - i >= 6) {
    let val = 0n
    for (let k = 0; k < 6; k++) val = (val << 8n) | BigInt(bytes[i + k])
    const chunk = new Array(5)
    for (let k = 4; k >= 0; k--) {
      chunk[k] = Number(val % 900n)
      val /= 900n
    }
    out.push(...chunk)
    i += 6
  }
  while (i < bytes.length) out.push(bytes[i++])
  return out
}

function rowIndicatorLeft(row, rows, cols, ecLevel = EC_LEVEL) {
  const r3 = Math.floor(row / 3) * 30
  switch (row % 3) {
    case 0: return r3 + Math.floor((rows - 1) / 3)
    case 1: return r3 + ecLevel * 3 + ((rows - 1) % 3)
    default: return r3 + (cols - 1)
  }
}

function rowIndicatorRight(row, rows, cols, ecLevel = EC_LEVEL) {
  const r3 = Math.floor(row / 3) * 30
  switch (row % 3) {
    case 0: return r3 + (cols - 1)
    case 1: return r3 + Math.floor((rows - 1) / 3)
    default: return r3 + ecLevel * 3 + ((rows - 1) % 3)
  }
}

export function encodePdf417Matrix(text, tables = cachedTables, opts = {}) {
  const s = String(text || '')
  if (!s.length || s.length > 1108) return null
  if (!tables) return null
  const bytes = new TextEncoder().encode(s)
  if (bytes.length > 1108) return null
  const payload = encodeByteCompaction(bytes)
  const minCodewords = 1 + payload.length + EC_LEN
  // ISO/IEC 15438 hard maximum is 928 total codewords per symbol.
  if (minCodewords > 928) return null
  const preferredCols = Math.max(2, Math.min(30, opts.cols || (bytes.length > 450 ? 10 : bytes.length > 100 ? 6 : 4)))
  let cols = preferredCols
  let rows = Math.max(3, Math.ceil(minCodewords / cols))
  if (rows > 90 || rows * cols > 928) {
    let found = false
    for (let c = preferredCols; c <= 30; c++) {
      const r = Math.max(3, Math.ceil(minCodewords / c))
      if (r <= 90 && r * c <= 928) {
        cols = c
        rows = r
        found = true
        break
      }
    }
    if (!found) return null
  }
  const totalData = rows * cols - EC_LEN
  const data = new Int32Array(totalData)
  data[0] = totalData
  for (let i = 0; i < payload.length; i++) data[i + 1] = payload[i]
  for (let i = payload.length + 1; i < totalData; i++) data[i] = 900
  const ecc = computeEcc(data, EC_LEN)
  const stream = new Int32Array(rows * cols)
  stream.set(data, 0)
  stream.set(ecc, totalData)

  // Width in modules: 17 (start) + 17 (left) + cols*17 + 17 (right) + 18 (stop)
  const width = (cols + 3) * 17 + 18
  const matrix = new Array(rows)
  const writeBits = (rowArr, offset, value, bitCount) => {
    for (let i = bitCount - 1; i >= 0; i--) {
      rowArr[offset++] = (value >>> i) & 1
    }
    return offset
  }
  for (let r = 0; r < rows; r++) {
    const cluster = r % 3
    const rowArr = new Uint8Array(width)
    let x = 0
    x = writeBits(rowArr, x, START_PATTERN, 17)
    x = writeBits(rowArr, x, tables[cluster][rowIndicatorLeft(r, rows, cols)], 17)
    for (let c = 0; c < cols; c++) {
      x = writeBits(rowArr, x, tables[cluster][stream[r * cols + c]], 17)
    }
    x = writeBits(rowArr, x, tables[cluster][rowIndicatorRight(r, rows, cols)], 17)
    writeBits(rowArr, x, STOP_PATTERN, 18)
    matrix[r] = rowArr
  }
  return { rows, cols, width, modules: matrix }
}

export function pdf417SvgElement(text, pxWidth = 300, tables = cachedTables) {
  const res = encodePdf417Matrix(text, tables)
  if (!res) return null
  const quietX = 2
  const quietY = 2
  const rowScale = 3 // ISO/IEC 15438 recommended aspect ratio >= 3:1
  const totalW = res.width + quietX * 2
  const totalH = res.rows * rowScale + quietY * 2
  const pxHeight = Math.max(76, Math.round((pxWidth * totalH) / totalW))
  const NS = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(NS, 'svg')
  svg.setAttribute('viewBox', `0 0 ${totalW} ${totalH}`)
  svg.setAttribute('width', String(pxWidth))
  svg.setAttribute('height', String(pxHeight))
  svg.setAttribute('role', 'img')
  svg.setAttribute('aria-label', 'PDF417')
  svg.setAttribute('shape-rendering', 'crispEdges')
  svg.classList.add('passQrSvg', 'passPdf417Svg')

  const bg = document.createElementNS(NS, 'rect')
  bg.setAttribute('width', String(totalW))
  bg.setAttribute('height', String(totalH))
  bg.setAttribute('fill', '#ffffff')
  svg.append(bg)

  let d = ''
  for (let r = 0; r < res.rows; r++) {
    const row = res.modules[r]
    const y = quietY + r * rowScale
    let c = 0
    while (c < res.width) {
      if (row[c] === 1) {
        const start = c
        while (c < res.width && row[c] === 1) c++
        d += `M${start + quietX},${y}h${c - start}v${rowScale}h-${c - start}z`
      } else {
        c++
      }
    }
  }
  const path = document.createElementNS(NS, 'path')
  path.setAttribute('d', d)
  path.setAttribute('fill', '#000000')
  svg.append(path)
  return svg
}
