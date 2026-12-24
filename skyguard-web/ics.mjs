// Parse VEVENT calendar entries (ICS) exported by airlines, TripIt, Google Calendar or SkyObs.
import { flight } from './model.mjs'
import { instant } from './routes.mjs'

function unfold(text) {
  return String(text || '').replace(/\r\n[ \t]/g, '').replace(/\n[ \t]/g, '')
}

const knownZone = zone => { try { new Intl.DateTimeFormat('en', { timeZone: zone }); return zone } catch { return null } }

/** A time with Z is UTC. Otherwise it is local: in the zone named by TZID, or else at the airport. */
function parseIcsInstant(field, airportZone) {
  const m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})?(Z)?$/.exec((field?.value || '').trim())
  if (!m) return null
  const [, y, mo, d, h, mi, sec, utc] = m
  const text = `${y}-${mo}-${d}T${h}:${mi}`
  const named = /;TZID="?([^";]+)"?/i.exec(field.params)?.[1]
  const zone = utc ? 'UTC' : named && knownZone(named) || airportZone || 'UTC'
  try {
    const ms = instant(text, zone) + Number(sec || 0) * 1000
    return Number.isSafeInteger(ms) ? ms : null
  } catch { return null }
}

function unescapeIcs(value) {
  return String(value || '')
    .replace(/\\n/gi, ' ')
    .replace(/\\,/g, ',')
    .replace(/\\;/g, ';')
    .replace(/\\\\/g, '\\')
    .trim()
}

export function parseIcsFlights(text, zoneOf = () => null) {
  const lines = unfold(text).split(/\r?\n/)
  const flights = []
  let skipped = 0
  let current = null
  let nested = 0
  for (const line of lines) {
    if (line === 'BEGIN:VEVENT') { current = {}; nested = 0; continue }
    if (line === 'END:VEVENT') {
      if (!current) continue
      const summary = unescapeIcs(current.SUMMARY?.value)
      const desc = unescapeIcs(current.DESCRIPTION?.value)
      const combined = summary + ' ' + unescapeIcs(current.LOCATION?.value) + ' ' + desc
      const numberMatch = /\b([A-Z0-9]{2,3})\s?(\d{1,4}[A-Z]?)\b/.exec(summary.toUpperCase())
        || /\b([A-Z0-9]{2,3})\s?(\d{1,4}[A-Z]?)\b/.exec(desc.toUpperCase())
      const routeMatch = /\b([A-Z]{3})\s*(?:->|→|—|–|-|to)\s*([A-Z]{3})\b/i.exec(combined)
      const termMatch = /(?:terminal|терминал)\s*[:#]?\s*([A-Z0-9-]{1,6})/i.exec(desc)
      const dep = routeMatch && parseIcsInstant(current.DTSTART, zoneOf(routeMatch[1].toUpperCase()))
      const arr = routeMatch && parseIcsInstant(current.DTEND, zoneOf(routeMatch[2].toUpperCase()))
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
    // A reminder inside the event has its own description and must not replace the event's one.
    if (/^BEGIN:/i.test(line)) { nested++; continue }
    if (/^END:/i.test(line)) { nested = Math.max(0, nested - 1); continue }
    if (nested) continue
    const idx = line.indexOf(':')
    if (idx <= 0) continue
    const name = line.slice(0, idx)
    current[name.split(';')[0].toUpperCase()] = { params: name, value: line.slice(idx + 1) }
  }
  return { flights, skipped }
}
