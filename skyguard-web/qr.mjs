// Zero-dependency QR Code SVG generator (ISO/IEC 18004, Byte mode, ECC level M, Versions 1..40).
// Supports up to 2,331 bytes — covers M1/M2/M3/M4 IATA BCBP boarding passes without truncation.
// Runs 100% locally in the browser; never contacts any CDN or server.

// [version, dataCodewords, ecPerBlock, numBlocksGroup1, dataPerBlock1, numBlocksGroup2, dataPerBlock2, alignmentCoords]
const VERSION_SPEC_M = [
  null,
  [1, 16, 10, 1, 16, 0, 0, []],
  [2, 28, 16, 1, 28, 0, 0, [6, 18]],
  [3, 44, 26, 1, 44, 0, 0, [6, 22]],
  [4, 64, 18, 2, 32, 0, 0, [6, 26]],
  [5, 86, 24, 2, 43, 0, 0, [6, 30]],
  [6, 108, 16, 4, 27, 0, 0, [6, 34]],
  [7, 124, 18, 4, 31, 0, 0, [6, 22, 38]],
  [8, 154, 22, 2, 38, 2, 39, [6, 24, 42]],
  [9, 182, 22, 3, 36, 2, 37, [6, 26, 46]],
  [10, 216, 26, 4, 43, 1, 44, [6, 28, 50]],
  [11, 254, 30, 1, 50, 4, 51, [6, 30, 54]],
  [12, 290, 22, 6, 36, 2, 37, [6, 32, 58]],
  [13, 334, 22, 8, 37, 1, 38, [6, 34, 62]],
  [14, 365, 24, 4, 40, 5, 41, [6, 26, 46, 66]],
  [15, 415, 24, 5, 41, 5, 42, [6, 26, 48, 70]],
  [16, 453, 28, 7, 45, 3, 46, [6, 26, 50, 74]],
  [17, 507, 28, 10, 46, 1, 47, [6, 30, 54, 78]],
  [18, 563, 26, 9, 43, 4, 44, [6, 30, 56, 82]],
  [19, 627, 26, 3, 44, 11, 45, [6, 30, 58, 86]],
  [20, 669, 26, 3, 41, 13, 42, [6, 34, 62, 90]],
  [21, 714, 26, 17, 42, 0, 0, [6, 28, 50, 72, 94]],
  [22, 782, 28, 17, 46, 0, 0, [6, 26, 50, 74, 98]],
  [23, 860, 28, 4, 47, 14, 48, [6, 30, 54, 78, 102]],
  [24, 914, 28, 6, 45, 14, 46, [6, 28, 54, 80, 106]],
  [25, 1000, 28, 8, 47, 13, 48, [6, 32, 58, 84, 110]],
  [26, 1062, 28, 19, 46, 4, 47, [6, 30, 58, 86, 114]],
  [27, 1128, 28, 22, 45, 3, 46, [6, 34, 62, 90, 118]],
  [28, 1193, 28, 3, 45, 23, 46, [6, 26, 50, 74, 98, 122]],
  [29, 1267, 28, 21, 45, 7, 46, [6, 30, 54, 78, 102, 126]],
  [30, 1373, 28, 19, 47, 10, 48, [6, 26, 52, 78, 104, 130]],
  [31, 1455, 28, 2, 46, 29, 47, [6, 30, 56, 82, 108, 134]],
  [32, 1541, 28, 10, 46, 23, 47, [6, 34, 60, 86, 112, 138]],
  [33, 1631, 28, 14, 46, 21, 47, [6, 30, 58, 86, 114, 142]],
  [34, 1725, 28, 14, 46, 23, 47, [6, 34, 62, 90, 118, 146]],
  [35, 1812, 28, 12, 47, 26, 48, [6, 30, 54, 78, 102, 126, 150]],
  [36, 1914, 28, 6, 47, 34, 48, [6, 24, 50, 76, 102, 128, 154]],
  [37, 1992, 28, 29, 46, 14, 47, [6, 28, 54, 80, 106, 132, 158]],
  [38, 2102, 28, 13, 46, 32, 47, [6, 32, 58, 84, 110, 136, 162]],
  [39, 2216, 28, 40, 47, 7, 48, [6, 26, 54, 82, 110, 138, 166]],
  [40, 2334, 28, 18, 47, 31, 48, [6, 30, 58, 86, 114, 142, 170]],
]

// ISO/IEC 18004 BCH(18, 6) version information bits for versions 7..40 (generator 0x1F25).
function versionInfoBits(ver) {
  let d = ver << 12
  for (let i = 17; i >= 12; i--) {
    if ((d >>> i) & 1) d ^= 0x1f25 << (i - 12)
  }
  return (ver << 12) | d
}

const RS_GEN_CACHE = new Map()

// Precomputed GF(256) log/exp tables with primitive polynomial 0x11d.
const GF_EXP = new Uint8Array(512)
const GF_LOG = new Uint8Array(256)
{
  let x = 1
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x
    GF_LOG[x] = i
    x <<= 1
    if (x & 0x100) x ^= 0x11d
  }
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255]
}

function gfMul(a, b) {
  return a === 0 || b === 0 ? 0 : GF_EXP[GF_LOG[a] + GF_LOG[b]]
}

function rsGenerator(degree) {
  if (RS_GEN_CACHE.has(degree)) return RS_GEN_CACHE.get(degree)
  let poly = [1]
  for (let i = 0; i < degree; i++) {
    const next = new Array(poly.length + 1).fill(0)
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j]
      next[j + 1] ^= gfMul(poly[j], GF_EXP[i])
    }
    poly = next
  }
  RS_GEN_CACHE.set(degree, poly)
  return poly
}

function rsRemainder(data, ecLen) {
  const gen = rsGenerator(ecLen)
  const rem = new Uint8Array(ecLen)
  for (const byte of data) {
    const factor = byte ^ rem[0]
    rem.copyWithin(0, 1)
    rem[ecLen - 1] = 0
    if (factor !== 0) {
      for (let i = 0; i < ecLen; i++) rem[i] ^= gfMul(gen[i + 1], factor)
    }
  }
  return rem
}

function pushBits(bits, value, len) {
  for (let i = len - 1; i >= 0; i--) bits.push((value >>> i) & 1)
}

const ALNUM_CHARS = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:'
const ALNUM_MAP = new Map([...ALNUM_CHARS].map((c, i) => [c, i]))

function isAlphanumeric(str) {
  for (let i = 0; i < str.length; i++) {
    if (!ALNUM_MAP.has(str[i])) return false
  }
  return str.length > 0
}

function alnumCountBits(ver) {
  return ver <= 9 ? 9 : ver <= 26 ? 11 : 13
}

function alnumPayloadBitLen(strLen) {
  return Math.floor(strLen / 2) * 11 + (strLen % 2) * 6
}

function encodeCodewords(bytes, spec, alnumText = null) {
  const [ver, totalData] = spec
  const bits = []
  if (alnumText !== null) {
    pushBits(bits, 0b0010, 4) // Alphanumeric mode
    pushBits(bits, alnumText.length, alnumCountBits(ver))
    for (let i = 0; i < alnumText.length; i += 2) {
      if (i + 1 < alnumText.length) {
        pushBits(bits, ALNUM_MAP.get(alnumText[i]) * 45 + ALNUM_MAP.get(alnumText[i + 1]), 11)
      } else {
        pushBits(bits, ALNUM_MAP.get(alnumText[i]), 6)
      }
    }
  } else {
    const countBits = ver <= 9 ? 8 : 16
    pushBits(bits, 0b0100, 4) // Byte mode
    pushBits(bits, bytes.length, countBits)
    for (const b of bytes) pushBits(bits, b, 8)
  }
  const maxBits = totalData * 8
  const terminator = Math.min(4, maxBits - bits.length)
  for (let i = 0; i < terminator; i++) bits.push(0)
  while (bits.length % 8 !== 0) bits.push(0)
  const codewords = []
  for (let i = 0; i < bits.length; i += 8) {
    let val = 0
    for (let j = 0; j < 8; j++) val = (val << 1) | bits[i + j]
    codewords.push(val)
  }
  const pads = [0xEC, 0x11]
  for (let p = 0; codewords.length < totalData; p++) codewords.push(pads[p & 1])
  return codewords
}

function interleaveWithEcc(data, spec) {
  const [, , ecLen, n1, d1, n2, d2] = spec
  const blocks = []
  const eccs = []
  let offset = 0
  for (let i = 0; i < n1; i++) {
    const slice = data.slice(offset, offset + d1)
    offset += d1
    blocks.push(slice)
    eccs.push(rsRemainder(slice, ecLen))
  }
  for (let i = 0; i < n2; i++) {
    const slice = data.slice(offset, offset + d2)
    offset += d2
    blocks.push(slice)
    eccs.push(rsRemainder(slice, ecLen))
  }
  const out = []
  const maxData = Math.max(d1, d2)
  for (let i = 0; i < maxData; i++) {
    for (const blk of blocks) if (i < blk.length) out.push(blk[i])
  }
  for (let i = 0; i < ecLen; i++) {
    for (const ec of eccs) out.push(ec[i])
  }
  return out
}

function formatBitsM(mask) {
  const data = (0b00 << 3) | mask // ECC M = 00
  let rem = data << 10
  for (let i = 14; i >= 10; i--) {
    if ((rem >>> i) & 1) rem ^= 0x537 << (i - 10)
  }
  return ((data << 10) | rem) ^ 0x5412
}

function createMatrix(size) {
  return Array.from({ length: size }, () => new Int8Array(size).fill(-1))
}

function setFunc(m, func, r, c, val) {
  m[r][c] = val ? 1 : 0
  func[r][c] = 1
}

function drawFinder(m, func, row, col) {
  const size = m.length
  for (let dr = -1; dr <= 7; dr++) {
    for (let dc = -1; dc <= 7; dc++) {
      const r = row + dr, c = col + dc
      if (r < 0 || r >= size || c < 0 || c >= size) continue
      const onBorder = dr === -1 || dr === 7 || dc === -1 || dc === 7
      const dark = !onBorder && (
        dr === 0 || dr === 6 || dc === 0 || dc === 6 ||
        (dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4)
      )
      setFunc(m, func, r, c, dark)
    }
  }
}

function drawAlignment(m, func, row, col) {
  for (let dr = -2; dr <= 2; dr++) {
    for (let dc = -2; dc <= 2; dc++) {
      const dark = Math.max(Math.abs(dr), Math.abs(dc)) !== 1
      setFunc(m, func, row + dr, col + dc, dark)
    }
  }
}

function reserveFormatAndVersion(m, func, ver, mask) {
  const size = m.length
  const fmt = formatBitsM(mask)
  // ISO/IEC 18004 Figure 25: top-left copy places bit 14 (MSB) at (8,0) .. bit 0 (LSB) at (0,8).
  for (let i = 0; i <= 5; i++) setFunc(m, func, 8, i, (fmt >>> (14 - i)) & 1)
  setFunc(m, func, 8, 7, (fmt >>> 8) & 1)
  setFunc(m, func, 8, 8, (fmt >>> 7) & 1)
  setFunc(m, func, 7, 8, (fmt >>> 6) & 1)
  for (let i = 0; i <= 5; i++) setFunc(m, func, 5 - i, 8, (fmt >>> (5 - i)) & 1)

  // Second copy: bits 0..7 at (8, size-1..size-8), bits 8..14 at (size-7..size-1, 8).
  for (let i = 0; i < 8; i++) setFunc(m, func, 8, size - 1 - i, (fmt >>> i) & 1)
  for (let i = 8; i < 15; i++) setFunc(m, func, size - 15 + i, 8, (fmt >>> i) & 1)
  setFunc(m, func, size - 8, 8, 1) // dark module

  if (ver >= 7) {
    const vBits = versionInfoBits(ver)
    for (let i = 0; i < 18; i++) {
      const bit = (vBits >>> i) & 1
      const a = size - 11 + (i % 3)
      const b = Math.floor(i / 3)
      setFunc(m, func, a, b, bit)
      setFunc(m, func, b, a, bit)
    }
  }
}

function maskBit(mask, r, c) {
  switch (mask) {
    case 0: return (r + c) % 2 === 0
    case 1: return r % 2 === 0
    case 2: return c % 3 === 0
    case 3: return (r + c) % 3 === 0
    case 4: return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0
    case 5: return ((r * c) % 2) + ((r * c) % 3) === 0
    case 6: return (((r * c) % 2) + ((r * c) % 3)) % 2 === 0
    case 7: return (((r + c) % 2) + ((r * c) % 3)) % 2 === 0
    default: return false
  }
}

function penaltyScore(m) {
  const n = m.length
  let score = 0
  // Rule 1: runs of 5+
  for (let r = 0; r < n; r++) {
    let run = 1
    for (let c = 1; c < n; c++) {
      if (m[r][c] === m[r][c - 1]) run++
      else { if (run >= 5) score += 3 + (run - 5); run = 1 }
    }
    if (run >= 5) score += 3 + (run - 5)
  }
  for (let c = 0; c < n; c++) {
    let run = 1
    for (let r = 1; r < n; r++) {
      if (m[r][c] === m[r - 1][c]) run++
      else { if (run >= 5) score += 3 + (run - 5); run = 1 }
    }
    if (run >= 5) score += 3 + (run - 5)
  }
  // Rule 2: 2x2 blocks
  for (let r = 0; r < n - 1; r++) {
    for (let c = 0; c < n - 1; c++) {
      const v = m[r][c]
      if (v === m[r][c + 1] && v === m[r + 1][c] && v === m[r + 1][c + 1]) score += 3
    }
  }
  // Rule 3: finder-like patterns (1:1:3:1:1 with 4 light modules on either side, treating quiet zone as light)
  const isLightH = (r, start, end) => {
    for (let c = start; c < end; c++) if (c >= 0 && c < n && m[r][c] === 1) return false
    return true
  }
  const isLightV = (c, start, end) => {
    for (let r = start; r < end; r++) if (r >= 0 && r < n && m[r][c] === 1) return false
    return true
  }
  for (let r = 0; r < n; r++) {
    for (let c = 0; c <= n - 7; c++) {
      if (m[r][c] === 1 && m[r][c + 1] === 0 && m[r][c + 2] === 1 && m[r][c + 3] === 1 && m[r][c + 4] === 1 && m[r][c + 5] === 0 && m[r][c + 6] === 1) {
        if (isLightH(r, c - 4, c) || isLightH(r, c + 7, c + 11)) score += 40
      }
    }
  }
  for (let c = 0; c < n; c++) {
    for (let r = 0; r <= n - 7; r++) {
      if (m[r][c] === 1 && m[r + 1][c] === 0 && m[r + 2][c] === 1 && m[r + 3][c] === 1 && m[r + 4][c] === 1 && m[r + 5][c] === 0 && m[r + 6][c] === 1) {
        if (isLightV(c, r - 4, r) || isLightV(c, r + 7, r + 11)) score += 40
      }
    }
  }
  // Rule 3b: penalize 5-module alternating (10101) runs in data regions that create false alignment-pattern locks in camera scanners
  for (let r = 0; r < n; r++) {
    for (let c = 0; c <= n - 5; c++) {
      if (m[r][c] === 1 && m[r][c + 1] === 0 && m[r][c + 2] === 1 && m[r][c + 3] === 0 && m[r][c + 4] === 1) score += 3
    }
  }
  for (let c = 0; c < n; c++) {
    for (let r = 0; r <= n - 5; r++) {
      if (m[r][c] === 1 && m[r + 1][c] === 0 && m[r + 2][c] === 1 && m[r + 3][c] === 0 && m[r + 4][c] === 1) score += 3
    }
  }
  // Rule 4: dark/light balance
  let dark = 0
  for (let r = 0; r < n; r++) for (let c = 0; c < n; c++) if (m[r][c] === 1) dark++
  const ratio = (dark * 100) / (n * n)
  score += Math.floor(Math.abs(ratio - 50) / 5) * 10
  return score
}

export function encodeQrPayloadBytes(text, encoding = '') {
  const str = String(text ?? '')
  if (!str) return new Uint8Array(0)
  const enc = String(encoding || '').trim().toLowerCase()
  if (/^(iso-?8859-?1|latin-?1|windows-?1252|us-?ascii|ascii)$/.test(enc)) {
    let allLatin1 = true
    for (let i = 0; i < str.length; i++) {
      if (str.charCodeAt(i) > 255) { allLatin1 = false; break }
    }
    if (allLatin1) {
      const out = new Uint8Array(str.length)
      for (let i = 0; i < str.length; i++) out[i] = str.charCodeAt(i) & 0xff
      return out
    }
  }
  return new TextEncoder().encode(str)
}

export function encodeQrMatrix(text, opts = {}) {
  const str = String(text ?? '')
  const bytes = encodeQrPayloadBytes(str, opts?.encoding)
  if (!bytes.length) return null
  const useAlnum = !opts?.encoding && isAlphanumeric(str)
  const spec = VERSION_SPEC_M.find((s, i) => {
    if (!s) return false
    if (useAlnum) {
      return 4 + alnumCountBits(i) + alnumPayloadBitLen(str.length) <= s[1] * 8
    }
    const countBits = i <= 9 ? 8 : 16
    const capBytes = Math.floor((s[1] * 8 - 4 - countBits) / 8)
    return bytes.length <= capBytes
  })
  if (!spec) return null
  const [ver, , , , , , , align] = spec
  const size = ver * 4 + 17
  const data = interleaveWithEcc(encodeCodewords(bytes, spec, useAlnum ? str : null), spec)

  let best = null
  let bestScore = Infinity
  for (let mask = 0; mask < 8; mask++) {
    const m = createMatrix(size)
    const func = createMatrix(size)
    drawFinder(m, func, 0, 0)
    drawFinder(m, func, 0, size - 7)
    drawFinder(m, func, size - 7, 0)
    for (let i = 8; i < size - 8; i++) {
      if (func[6][i] !== 1) setFunc(m, func, 6, i, i % 2 === 0)
      if (func[i][6] !== 1) setFunc(m, func, i, 6, i % 2 === 0)
    }
    for (const r of align) {
      for (const c of align) {
        if ((r === 6 && c === 6) || (r === 6 && c === align[align.length - 1]) || (c === 6 && r === align[align.length - 1])) continue
        drawAlignment(m, func, r, c)
      }
    }
    reserveFormatAndVersion(m, func, ver, mask)

    let bitIdx = 0
    const totalBits = data.length * 8
    let up = true
    for (let right = size - 1; right >= 1; right -= 2) {
      if (right === 6) right = 5
      for (let i = 0; i < size; i++) {
        const r = up ? size - 1 - i : i
        for (let j = 0; j < 2; j++) {
          const c = right - j
          if (func[r][c] === 1) continue
          let bit = 0
          if (bitIdx < totalBits) {
            bit = (data[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1
            bitIdx++
          }
          m[r][c] = maskBit(mask, r, c) ? (bit ^ 1) : bit
        }
      }
      up = !up
    }
    const sc = penaltyScore(m)
    if (sc < bestScore) { bestScore = sc; best = m }
  }
  return { version: ver, size, modules: best }
}

export function qrSvgElement(text, pxSize = 220, opts = {}) {
  const qr = encodeQrMatrix(text, opts)
  if (!qr) return null
  const quiet = 4
  const total = qr.size + quiet * 2
  const NS = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(NS, 'svg')
  svg.setAttribute('viewBox', `0 0 ${total} ${total}`)
  svg.setAttribute('width', String(pxSize))
  svg.setAttribute('height', String(pxSize))
  svg.setAttribute('role', 'img')
  svg.setAttribute('aria-label', 'QR-код посадочного талона')
  svg.setAttribute('shape-rendering', 'crispEdges')
  svg.classList.add('passQrSvg')

  const bg = document.createElementNS(NS, 'rect')
  bg.setAttribute('width', String(total))
  bg.setAttribute('height', String(total))
  bg.setAttribute('fill', '#ffffff')
  svg.append(bg)

  let d = ''
  for (let r = 0; r < qr.size; r++) {
    for (let c = 0; c < qr.size; c++) {
      if (qr.modules[r][c] === 1) d += `M${c + quiet},${r + quiet}h1v1h-1z`
    }
  }
  const path = document.createElementNS(NS, 'path')
  path.setAttribute('d', d)
  path.setAttribute('fill', '#000000')
  svg.append(path)
  return svg
}
