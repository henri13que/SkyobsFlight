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

function validateRows(rows) {
  if (!Array.isArray(rows) || !rows.length) throw Error('empty')
  for (const row of rows) {
    if (!row || typeof row.day !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(row.day)) throw Error('day')
    if (!row.from || !row.to || row.from === row.to) throw Error('route')
    if (row.clock != null && row.clock !== '' && !/^\d{2}:\d{2}(?::\d{2})?$/.test(row.clock)) throw Error('clock')
    if (row.arrivalClock != null && row.arrivalClock !== '' && !/^\d{2}:\d{2}(?::\d{2})?$/.test(row.arrivalClock)) throw Error('arrivalClock')
  }
}

export async function encodeSkyobs(rows, password) {
  if (typeof password !== 'string' || password.length < 12) throw Error('password')
  validateRows(rows)
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
  const key = await deriveKey(password, salt, 'encrypt')
  const payload = new TextEncoder().encode(JSON.stringify(rows))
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

export async function decodeSkyobs(input, password) {
  const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
  if (bytes.length < 53 || bytes.length > LIMIT || !bytesEqual(bytes.subarray(0, 8), HEADER)) {
    throw Error('format')
  }
  if (typeof password !== 'string' || !password.length) throw Error('password')
  const salt = bytes.subarray(8, 24)
  const iv = bytes.subarray(24, 36)
  const cipher = bytes.subarray(36)
  const key = await deriveKey(password, salt, 'decrypt')
  const plain = new Uint8Array(await subtle().decrypt(
    { name: 'AES-GCM', iv, additionalData: HEADER, tagLength: 128 },
    key,
    cipher,
  ))
  const rows = JSON.parse(new TextDecoder('utf-8', { fatal: true }).decode(plain))
  validateRows(rows)
  return rows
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
