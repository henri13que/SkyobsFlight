// Shared boarding start, gate close, and check-in close rules (parity with Android PassengerDeadlines).
// Sources: official airline/hub rules for B2, W6/W9, FR/RK, U2, G9, JU, FZ, DP, U6, SIN, TK/EK/QR/EY/LH/SU/S7.

const WIDEBODY_RE = /\b(A33[02389]|33[02389]|A34[0-9]|A35[09K]|35[09K]|A38[08]|B74[0-9]|74[48]|B76[0-9]|76[234]|B77[0-9W]|77[23W]|B78[0-9X]|78[89X])\b/i

export function haversineKm(lat1, lon1, lat2, lon2) {
  if (![lat1, lon1, lat2, lon2].every(Number.isFinite)) return 0
  const r = Math.PI / 180
  const dLat = (lat2 - lat1) * r
  const dLon = (lon2 - lon1) * r
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(lat1 * r) * Math.cos(lat2 * r) * Math.sin(dLon / 2) ** 2
  return 2 * 6371 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)))
}

export function computeBoardingDeadlines({
  flightNumber = '',
  depCode = '',
  distKm = 0,
  model = '',
  isDomestic = false,
} = {}) {
  const num = String(flightNumber || '').trim().toUpperCase()
  const c = num.match(/^[A-Z0-9]{2}(?=\d)/)?.[0] || num.slice(0, 2)
  const dep = String(depCode || '').trim().toUpperCase()

  let gateCloseMin = 20
  if (c === 'B2') gateCloseMin = 40
  else if (/^(W6|W9|W4|5W|FR|RK|RR|AL|LW|U2|EC|DS|G9|3L|E5)$/.test(c)) gateCloseMin = 30
  else if (c === 'JU' && distKm >= 4000) gateCloseMin = 40
  else if (c === 'FZ' || c === 'U6') gateCloseMin = 25
  else if (c === 'DP') gateCloseMin = /^(VKO|SVO|AER)$/.test(dep) ? 20 : 25
  if (dep === 'SIN') gateCloseMin = Math.max(gateCloseMin, 30)

  let baseStart = 45
  if (WIDEBODY_RE.test(model || '')) baseStart = 60
  else if (distKm >= 4000) baseStart = 60
  else if (isDomestic) baseStart = 40

  const boardingStartMin = Math.max(baseStart, gateCloseMin + 15)
  const checkInCloseMin = isDomestic ? 40 : (distKm >= 4000 ? 60 : 50)
  return { gateCloseMin, boardingStartMin, checkInCloseMin }
}

export function groupPassesByFlight(activePasses) {
  const map = new Map()
  for (const pass of activePasses || []) {
    const key = [
      String(pass.number || '').replace(/\s+/g, '').toUpperCase(),
      String(pass.from || '').toUpperCase(),
      String(pass.to || '').toUpperCase(),
      String(pass.date || ''),
    ].join('|')
    if (!map.has(key)) map.set(key, [])
    map.get(key).push(pass)
  }
  return [...map.entries()].map(([key, items]) => ({ key, items }))
}

export function extractEmbeddedJpegsFromPdf(bytes, maxImages = 8, minBytes = 1200) {
  if (!bytes || !bytes.length) return []
  const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes)
  const results = []
  let i = 0
  while (i < u8.length - 4 && results.length < maxImages) {
    if (u8[i] === 0xff && u8[i + 1] === 0xd8 && u8[i + 2] === 0xff) {
      let end = -1
      for (let j = i + 3; j < u8.length - 1; j++) {
        if (u8[j] === 0xff && u8[j + 1] === 0xd9) {
          end = j + 2
          break
        }
      }
      if (end > i) {
        const len = end - i
        if (len >= minBytes && len <= 4 * 1024 * 1024) {
          results.push(u8.subarray(i, end))
        }
        i = end
        continue
      }
    }
    i++
  }
  return results
}
