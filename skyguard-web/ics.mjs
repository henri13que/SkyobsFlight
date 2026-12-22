// Parse VEVENT calendar entries (ICS) exported by airlines, TripIt, Google Calendar or SkyObs.
import { flight } from './model.mjs'

function unfold(text) {
  return String(text || '').replace(/\r\n[ \t]/g, '').replace(/\n[ \t]/g, '')
}

function parseIcsInstant(raw) {
  if (!raw) return null
  const clean = raw.trim()
  const utc = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})Z$/.exec(clean)
  if (utc) {
    const [, y, m, d, H, M, S] = utc
    const ms = Date.UTC(+y, +m - 1, +d, +H, +M, +S)
    return Number.isSafeInteger(ms) ? ms : null
  }
  const local = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})$/.exec(clean)
  if (local) {
    const [, y, m, d, H, M, S] = local
    const ms = Date.UTC(+y, +m - 1, +d, +H, +M, +S)
    return Number.isSafeInteger(ms) ? ms : null
  }
  return null
}

function unescapeIcs(value) {
  return String(value || '')
    .replace(/\\n/gi, ' ')
    .replace(/\\,/g, ',')
    .replace(/\\;/g, ';')
    .replace(/\\\\/g, '\\')
    .trim()
}

export function parseIcsFlights(text) {
  const lines = unfold(text).split(/\r?\n/)
  const flights = []
  let skipped = 0
  let current = null
  for (const line of lines) {
    if (line === 'BEGIN:VEVENT') { current = {}; continue }
    if (line === 'END:VEVENT') {
      if (!current) continue
      const summary = unescapeIcs(current.SUMMARY)
      const desc = unescapeIcs(current.DESCRIPTION)
      const combined = summary + ' ' + desc
      const numberMatch = /\b([A-Z0-9]{2,3})\s?(\d{1,4}[A-Z]?)\b/.exec(summary.toUpperCase())
        || /\b([A-Z0-9]{2,3})\s?(\d{1,4}[A-Z]?)\b/.exec(desc.toUpperCase())
      const routeMatch = /\b([A-Z]{3})\s*(?:->|→|—|–|-|to)\s*([A-Z]{3})\b/i.exec(combined)
      const termMatch = /(?:terminal|терминал)\s*[:#]?\s*([A-Z0-9-]{1,6})/i.exec(desc)
      const dep = parseIcsInstant(current.DTSTART)
      const arr = parseIcsInstant(current.DTEND)
      const candidate = numberMatch && routeMatch && dep && arr ? {
        number: (numberMatch[1] + numberMatch[2]).toUpperCase(),
        from: routeMatch[1].toUpperCase(),
        to: routeMatch[2].toUpperCase(),
        departure: dep,
        arrival: arr,
        terminal: termMatch ? termMatch[1].toUpperCase() : '',
      } : null
      if (candidate) {
        try { flights.push(flight(candidate)) } catch { skipped++ }
      } else {
        skipped++
      }
      current = null
      continue
    }
    if (!current) continue
    const idx = line.indexOf(':')
    if (idx <= 0) continue
    const key = line.slice(0, idx).split(';')[0].toUpperCase()
    current[key] = line.slice(idx + 1)
  }
  return { flights, skipped }
}
