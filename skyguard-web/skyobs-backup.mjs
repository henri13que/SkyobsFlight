// WebCrypto implementation of Android's JournalBackup.kt (.skyobs format):
// "SkyObs01" (8B header + AAD) + 16B salt + 12B IV + AES-256-GCM ciphertext (128-bit tag),
// PBKDF2-HMAC-SHA256 with 600,000 iterations.
import { sanitizeTripEvent } from './trip-events.mjs'
const HEADER = new Uint8Array([0x53, 0x6b, 0x79, 0x4f, 0x62, 0x73, 0x30, 0x31]) // "SkyObs01"
const KEY_HEADER = new Uint8Array([0x53, 0x6b, 0x79, 0x4b, 0x65, 0x79, 0x30, 0x31]) // "SkyKey01"
const ALLOWED_KEY_SOURCES = ['oag', 'rapid', 'yandex', 'sky', 'variflight', 'variflight_mcp', 'skylink']
const LIMIT = 16777216
const ITERATIONS = 600000

function subtle() {
  const api = globalThis.crypto?.subtle
  if (!api) throw Error('WebCrypto unavailable')
  return api
}

function bytesEqual(a, b) {
  if (a.length !== b.length) return false
  let diff = 0
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i]
  return diff === 0
}

async function deriveKey(password, salt, usage) {
  const raw = new TextEncoder().encode(password)
  const base = await subtle().importKey('raw', raw, 'PBKDF2', false, ['deriveKey'])
  return subtle().deriveKey(
    { name: 'PBKDF2', salt, iterations: ITERATIONS, hash: 'SHA-256' },
    base,
    { name: 'AES-GCM', length: 256 },
    false,
    [usage],
  )
}

export function isValidCalendarDate(day) {
  if (typeof day !== 'string') return false
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day)
  if (!m) return false
  const y = Number(m[1]), mo = Number(m[2]), d = Number(m[3])
  if (mo < 1 || mo > 12 || d < 1 || d > 31) return false
  const dt = new Date(Date.UTC(y, mo - 1, d))
  return dt.getUTCFullYear() === y && dt.getUTCMonth() + 1 === mo && dt.getUTCDate() === d
}

export function isValidClockTime(clock) {
  if (typeof clock !== 'string') return false
  const m = /^(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(clock)
  if (!m) return false
  const h = Number(m[1]), mi = Number(m[2]), s = m[3] != null ? Number(m[3]) : 0
  return h >= 0 && h <= 23 && mi >= 0 && mi <= 59 && s >= 0 && s <= 59
}

/**
 * Returns a valid flight duration in minutes (1..1440), or 0 when unknown/invalid.
 * Never produces NaN, never concatenates numeric strings ("60060"), and never allows negatives.
 */
export function safeFlightMinutes(value) {
  if (typeof value !== 'number' || !Number.isFinite(value)) return 0
  const n = Math.round(value)
  return n >= 1 && n <= 1440 ? n : 0
}

/**
 * Strict .skyobs duration validator: undefined/null/0 represent unknown duration;
 * non-number values (e.g. "60"), negatives (-10), NaN/Infinity, fractions, or >1440 are rejected.
 */
export function isValidSkyobsMinutes(value) {
  if (value === undefined || value === null || value === 0) return true
  return typeof value === 'number' && Number.isInteger(value) && value >= 1 && value <= 1440
}

function normalizeClockString(v) {
  return typeof v === 'string' ? v.trim() : ''
}

/**
 * Inspects Android (planned, arrivalClock) and Web (future, landing) fields on a .skyobs row.
 * Deterministically resolves conflicts (planned wins over future; arrivalClock wins over landing)
 * identically on Android and Web while preserving backward compatibility.
 */
export function resolveSkyobsCompatFields(row) {
  const conflicts = []
  const hasPlanned = typeof row?.planned === 'boolean'
  const hasFuture = typeof row?.future === 'boolean'
  if (hasPlanned && hasFuture && row.planned !== row.future) {
    conflicts.push({ field: 'planned_future', kept: row.planned, dropped: row.future })
  }
  const hasAnyPlan = hasPlanned || hasFuture
  const resolvedFuture = hasPlanned ? row.planned : (hasFuture ? row.future : false)

  const arrClock = normalizeClockString(row?.arrivalClock)
  const landing = normalizeClockString(row?.landing)
  if (arrClock && landing && arrClock !== landing) {
    conflicts.push({ field: 'arrival_clock', kept: arrClock, dropped: landing })
  }
  const resolvedArrival = arrClock || landing
  return {
    hasAnyPlan,
    resolvedFuture,
    resolvedArrival,
    conflicts,
  }
}

export function normalizeSkyobsRow(row) {
  if (!row || typeof row !== 'object') return row
  const { resolvedFuture, resolvedArrival } = resolveSkyobsCompatFields(row)
  const out = {
    ...row,
    number: typeof row.number === 'string' ? row.number.trim() : '',
    clock: normalizeClockString(row.clock),
    minutes: safeFlightMinutes(row.minutes),
    future: resolvedFuture,
    planned: resolvedFuture,
    landing: resolvedArrival,
    arrivalClock: resolvedArrival,
  }
  return out
}

function prepareSkyobsWireRow(row) {
  if (!row || typeof row !== 'object') return row
  const { hasAnyPlan, resolvedFuture, resolvedArrival } = resolveSkyobsCompatFields(row)
  const out = { ...row }
  if (hasAnyPlan) {
    out.planned = resolvedFuture
    out.future = resolvedFuture
  }
  if (resolvedArrival) {
    if (hasAnyPlan || row.landing !== undefined) {
      out.arrivalClock = resolvedArrival
      out.landing = resolvedArrival
    }
  }
  return out
}

export function validateSkyobsRow(row) {
  if (!row || typeof row !== 'object') return 'format'
  if (!isValidCalendarDate(row.day)) return 'day'
  if (!row.from || !row.to || typeof row.from !== 'string' || typeof row.to !== 'string' || !row.from.trim() || !row.to.trim() || row.from === row.to) return 'route'
  if (row.clock != null && row.clock !== '' && !isValidClockTime(row.clock)) return 'clock'
  if (row.arrivalClock != null && row.arrivalClock !== '' && !isValidClockTime(row.arrivalClock)) return 'arrivalClock'
  if (row.landing != null && row.landing !== '' && !isValidClockTime(row.landing)) return 'landing'
  if (!isValidSkyobsMinutes(row.minutes)) return 'minutes'
  return null
}

export function partitionSkyobsRows(rows) {
  if (!Array.isArray(rows)) throw Error('format')
  const valid = []
  const invalid = []
  const fieldConflicts = []
  for (let i = 0; i < rows.length; i++) {
    const row = rows[i]
    const reason = validateSkyobsRow(row)
    if (reason) invalid.push({ line: i + 1, reason, row })
    else {
      const { conflicts } = resolveSkyobsCompatFields(row)
      for (const c of conflicts) fieldConflicts.push({ line: i + 1, ...c })
      valid.push(row)
    }
  }
  return { valid, invalid, fieldConflicts, total: rows.length }
}

function validateRows(rows) {
  if (!Array.isArray(rows) || !rows.length) throw Error('empty')
  const { invalid } = partitionSkyobsRows(rows)
  if (invalid.length) {
    const err = Error(invalid[0].reason)
    err.invalidRows = invalid
    throw err
  }
}

export async function encodeSkyobs(rows, password) {
  if (typeof password !== 'string' || password.length < 12) throw Error('password')
  validateRows(rows)
  const wireRows = rows.map(prepareSkyobsWireRow)
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
  const key = await deriveKey(password, salt, 'encrypt')
  const payload = new TextEncoder().encode(JSON.stringify(wireRows))
  if (payload.length + 52 > LIMIT) throw Error('size')
  const encrypted = new Uint8Array(await subtle().encrypt(
    { name: 'AES-GCM', iv, additionalData: HEADER, tagLength: 128 },
    key,
    payload,
  ))
  const out = new Uint8Array(8 + 16 + 12 + encrypted.length)
  out.set(HEADER, 0)
  out.set(salt, 8)
  out.set(iv, 24)
  out.set(encrypted, 36)
  return out
}

async function decryptSkyobsRows(input, password) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length < 53 || bytes.length > LIMIT || !bytesEqual(bytes.subarray(0, 8), HEADER)) {
    throw Error('format')
  }
  if (typeof password !== 'string' || !password.length) throw Error('password')
  const salt = bytes.subarray(8, 24)
  const iv = bytes.subarray(24, 36)
  const cipher = bytes.subarray(36)
  const key = await deriveKey(password, salt, 'decrypt')
  let plain
  try {
    plain = new Uint8Array(await subtle().decrypt(
      { name: 'AES-GCM', iv, additionalData: HEADER, tagLength: 128 },
      key,
      cipher,
    ))
  } catch {
    throw Error('password')
  }
  let rows
  try {
    rows = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(plain))
  } catch {
    throw Error('data')
  }
  if (!Array.isArray(rows) || !rows.length) throw Error('empty')
  return rows
}

export async function decodeSkyobsDetailed(input, password) {
  const rawRows = await decryptSkyobsRows(input, password)
  const { valid, invalid, fieldConflicts, total } = partitionSkyobsRows(rawRows)
  return { rows: valid.map(normalizeSkyobsRow), invalid, fieldConflicts, total }
}

export async function decodeSkyobs(input, password) {
  const rows = await decryptSkyobsRows(input, password)
  validateRows(rows)
  return rows.map(prepareSkyobsWireRow)
}

function validateKeys(keys) {
  if (!keys || typeof keys !== 'object' || Array.isArray(keys)) throw Error('format')
  const out = {}
  for (const src of ALLOWED_KEY_SOURCES) {
    const entry = keys[src]
    if (entry && typeof entry === 'object' && typeof entry.key === 'string' && entry.key.trim()) {
      out[src] = { key: entry.key.trim(), mode: entry.mode === 'direct' ? 'direct' : 'gateway' }
    }
  }
  // Backward compatibility: legacy backups may store vf_usr_ / sk-user- under variflight.
  if (out.variflight && !out.variflight_mcp && /^(?:Bearer\s+)?(?:vf_usr_|sk-user-)/i.test(out.variflight.key)) {
    out.variflight_mcp = out.variflight
    delete out.variflight
  }
  if (!Object.keys(out).length) throw Error('empty')
  return out
}

export async function encodeApiKeys(keys, password) {
  if (typeof password !== 'string' || password.length < 12) throw Error('password')
  const clean = validateKeys(keys)
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
  const key = await deriveKey(password, salt, 'encrypt')
  const payload = new TextEncoder().encode(JSON.stringify(clean))
  if (payload.length + 52 > 65536) throw Error('size')
  const encrypted = new Uint8Array(await subtle().encrypt(
    { name: 'AES-GCM', iv, additionalData: KEY_HEADER, tagLength: 128 },
    key,
    payload,
  ))
  const out = new Uint8Array(8 + 16 + 12 + encrypted.length)
  out.set(KEY_HEADER, 0)
  out.set(salt, 8)
  out.set(iv, 24)
  out.set(encrypted, 36)
  return out
}

export async function decodeApiKeys(input, password) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length < 53 || bytes.length > 65536 || !bytesEqual(bytes.subarray(0, 8), KEY_HEADER)) {
    throw Error('format')
  }
  if (typeof password !== 'string' || !password.length) throw Error('password')
  const salt = bytes.subarray(8, 24)
  const iv = bytes.subarray(24, 36)
  const cipher = bytes.subarray(36)
  const key = await deriveKey(password, salt, 'decrypt')
  const plain = new Uint8Array(await subtle().decrypt(
    { name: 'AES-GCM', iv, additionalData: KEY_HEADER, tagLength: 128 },
    key,
    cipher,
  ))
  return validateKeys(JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(plain)))
}

const WALLET_HEADER = new Uint8Array([0x53, 0x6b, 0x79, 0x57, 0x61, 0x6c, 0x30, 0x31]) // "SkyWal01"

function validateWalletBundle(bundle) {
  if (!bundle || typeof bundle !== 'object' || Array.isArray(bundle)) throw Error('format')
  return {
    schemaVersion: 2,
    timestamp: Date.now(),
    baggageItems: Array.isArray(bundle.baggageItems) ? bundle.baggageItems : [],
    loungeCards: Array.isArray(bundle.loungeCards) ? bundle.loungeCards : [],
    travelWalletItems: Array.isArray(bundle.travelWalletItems) ? bundle.travelWalletItems : [],
    boardingPasses: Array.isArray(bundle.boardingPasses) ? bundle.boardingPasses : [],
    tickets: Array.isArray(bundle.tickets) ? bundle.tickets : [],
    guestPassIds: Array.isArray(bundle.guestPassIds) ? bundle.guestPassIds : [],
    tripEvents: Array.isArray(bundle.tripEvents) ? bundle.tripEvents.map(sanitizeTripEvent).filter(Boolean) : [],
  }
}

export async function encodeWalletBackup(bundle, password) {
  if (typeof password !== 'string' || password.length < 12) throw Error('password')
  const clean = validateWalletBundle(bundle)
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
  const key = await deriveKey(password, salt, 'encrypt')
  const payload = new TextEncoder().encode(JSON.stringify(clean))
  if (payload.length + 52 > LIMIT) throw Error('size')
  const encrypted = new Uint8Array(await subtle().encrypt(
    { name: 'AES-GCM', iv, additionalData: WALLET_HEADER, tagLength: 128 },
    key,
    payload,
  ))
  const out = new Uint8Array(8 + 16 + 12 + encrypted.length)
  out.set(WALLET_HEADER, 0)
  out.set(salt, 8)
  out.set(iv, 24)
  out.set(encrypted, 36)
  return out
}

export async function decodeWalletBackup(input, password) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length < 53 || bytes.length > LIMIT || !bytesEqual(bytes.subarray(0, 8), WALLET_HEADER)) {
    throw Error('format')
  }
  if (typeof password !== 'string' || !password.length) throw Error('password')
  const salt = bytes.subarray(8, 24)
  const iv = bytes.subarray(24, 36)
  const cipher = bytes.subarray(36)
  const key = await deriveKey(password, salt, 'decrypt')
  const plain = new Uint8Array(await subtle().decrypt(
    { name: 'AES-GCM', iv, additionalData: WALLET_HEADER, tagLength: 128 },
    key,
    cipher,
  ))
  return validateWalletBundle(JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(plain)))
}
