import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import {
  parseBcbp,
  isCompleteBcbp,
  extractPdfFlightHints,
  parsePkPassObject,
  canonicalBarcodeFormat,
  normalizeBarcodeEncoding,
  normalizePass,
  normalizeWirePassForBackup,
  serializePassForBackup,
  passesForFlight,
  passengerLabel,
  samePass,
} from './wallet.mjs'
import {
  encodeAztecMatrix,
  encodeQrZxingMatrix,
  codeRenderNotice,
  formatMismatchNotice,
  renderCodeWithStatus,
} from './pass-code.mjs'
import { encodeQrMatrix } from './qr.mjs'
import { encodePdf417Matrix, setPdf417TablesFromSource } from './pdf417.mjs'
import {
  isValidCalendarDate,
  isValidClockTime,
  safeFlightMinutes,
  isValidSkyobsMinutes,
  validateSkyobsRow,
  partitionSkyobsRows,
  resolveSkyobsCompatFields,
  normalizeSkyobsRow,
  encodeSkyobs,
  decodeSkyobs,
  decodeSkyobsDetailed,
} from './skyobs-backup.mjs'
import {
  dedupeJournalImport,
  appendSelectedLegs,
  archiveJournalCandidates,
  applyDiversionChoice,
  formatDiversionNotice,
  readJournal,
  exportCsv,
  commitJournalRows,
  migrateStoredJournalRows,
  isPlannedJournalRow,
  journalArrivalClock,
  tracking,
  totals,
  report,
  scheduled,
  same,
} from './journal.mjs'
import { buildYearReviewStats, compareYears, timeBreakdown } from './stats.mjs'
import {
  buildWalletBackupBundle,
  exportEncryptedWalletBackup,
  decodeAndPlanWalletBackup,
  planWalletBackupRestore,
  applyWalletBackupRestore,
} from './wallet-backup-flow.mjs'
import { STORAGE_KEYS } from './storage-io.mjs'
import { tr, uiFormat } from './i18n.mjs'

const require = createRequire(import.meta.url)
const zxingSrc = readFileSync(new URL('./zxing.js', import.meta.url), 'utf8')
const ZXing = require('./zxing.js')
const pdfTables = setPdf417TablesFromSource(zxingSrc)

const ALL_10_LOCALES = ['ru', 'en', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn', 'cnr-Latn', 'cnr-Cyrl']

function makeMemoryStorage(initial = {}, { failOnKey = null } = {}) {
  const map = new Map(Object.entries(initial))
  return {
    _map: map,
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) {
      if (failOnKey && failOnKey(k, v)) {
        const err = new Error('QuotaExceededError')
        err.name = 'QuotaExceededError'
        throw err
      }
      map.set(String(k), String(v))
    },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

function decodeSquareMatrix(matrix, ReaderClass) {
  const scale = 3
  const pad = 4 * scale
  const h = matrix.length
  const w = matrix[0].length
  const imgW = w * scale + pad * 2
  const imgH = h * scale + pad * 2
  const lum = new Uint8ClampedArray(imgW * imgH).fill(255)
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      if (matrix[y][x] === 1) {
        for (let dy = 0; dy < scale; dy++) {
          const yy = pad + y * scale + dy
          for (let dx = 0; dx < scale; dx++) {
            lum[yy * imgW + pad + x * scale + dx] = 0
          }
        }
      }
    }
  }
  const bmp = new ZXing.BinaryBitmap(new ZXing.HybridBinarizer(new ZXing.RGBLuminanceSource(lum, imgW, imgH)))
  return new ReaderClass().decode(bmp).getText()
}

function decodePdf417Matrix(mat) {
  const sx = 2, sy = 6, px = 12, py = 12
  const w = mat.width * sx + px * 2
  const h = mat.rows * sy + py * 2
  const lum = new Uint8ClampedArray(w * h).fill(255)
  for (let r = 0; r < mat.rows; r++) {
    for (let c = 0; c < mat.width; c++) {
      if (mat.modules[r][c] === 1) {
        for (let dy = 0; dy < sy; dy++) {
          const yy = py + r * sy + dy
          for (let dx = 0; dx < sx; dx++) {
            lum[yy * w + px + c * sx + dx] = 0
          }
        }
      }
    }
  }
  const bmp = new ZXing.BinaryBitmap(new ZXing.HybridBinarizer(new ZXing.RGBLuminanceSource(lum, w, h)))
  const hints = new Map([
    [ZXing.DecodeHintType.POSSIBLE_FORMATS, [ZXing.BarcodeFormat.PDF_417]],
    [ZXing.DecodeHintType.TRY_HARDER, true],
  ])
  return new ZXing.MultiFormatReader().decode(bmp, hints).getText()
}

// =========================================================================
// Г01 (P1): Exact Barcode Payload Integrity (no silent 520-char slice/trim)
// =========================================================================

test('G01: 577+ char M2 multi-segment BCBP with trailing spaces is preserved verbatim across parse, normalize, PKPass, backup, and independent ZXing QR/PDF417/Aztec decode', async () => {
  // Synthetic M2 string with two segments and two 240-char variable blocks (total 577 chars + trailing spaces)
  const seg1Var = 'A'.repeat(240)
  const seg2Var = 'B'.repeat(237) + '   ' // 240 chars ending in 3 significant spaces
  const varHex1 = seg1Var.length.toString(16).toUpperCase().padStart(2, '0')
  const varHex2 = seg2Var.length.toString(16).toUpperCase().padStart(2, '0')
  const raw577 =
    'M2IVANOV/IVAN         E' +
    'ABC123 JFKISTTK 0002 365Y014A0023 1' + varHex1 + seg1Var +
    'ABC123 ISTBEGTK 1081 001Y004C0011 1' + varHex2 + seg2Var
  assert.equal(raw577.length, 577)
  assert.ok(raw577.endsWith('   '), 'Test payload must retain trailing spaces')

  // 1. parseBcbp preserves exact raw payload verbatim (NO 520-char slice, NO trim)
  const parsed = parseBcbp(raw577, new Date('2026-12-31T12:00:00Z'))
  assert.ok(parsed)
  assert.equal(parsed.segments.length, 2)
  assert.equal(parsed.segments[0].date, '2026-12-31')
  assert.equal(parsed.segments[1].date, '2027-01-01')
  assert.equal(parsed.raw.length, 577)
  assert.equal(parsed.raw, raw577)

  // 2. normalizePass preserves exact raw payload verbatim and canonicalizes PDF_417 -> PDF417
  const normalized = normalizePass({ ...parsed, barcodeFormat: 'PDF_417', displayFormat: 'aztec' })
  assert.equal(normalized.raw.length, 577)
  assert.equal(normalized.raw, raw577)
  assert.equal(normalized.barcodeFormat, 'PDF417')
  assert.equal(normalized.displayFormat, 'aztec')

  // 3. PKPass preserves exact raw barcode message (including trailing spaces & >520 chars)
  const pkPass = parsePkPassObject({
    boardingPass: {
      headerFields: [{ key: 'pax', label: 'Passenger', value: 'Иван Иванов' }],
    },
    barcodes: [{ format: 'PKBarcodeFormatAztec', message: raw577 }],
    relevantDate: '2026-12-31T23:00:00Z',
  })
  assert.equal(pkPass.raw.length, 577)
  assert.equal(pkPass.raw, raw577)

  // 4. Encrypted .skyobs-wallet backup round-trip preserves exact 577-char raw payload + both segments + formats
  const prevLs = globalThis.localStorage
  try {
    const srcStore = makeMemoryStorage()
    globalThis.localStorage = srcStore
    srcStore.setItem(STORAGE_KEYS.PASSES, JSON.stringify([normalized]))
    const bundle = buildWalletBackupBundle(srcStore)
    assert.equal(bundle.boardingPasses[0].rawValue, raw577)
    assert.equal(bundle.boardingPasses[0].raw, raw577)
    const { bytes } = await exportEncryptedWalletBackup('skyobs-g01-pass-2027', srcStore)

    const dstStore = makeMemoryStorage()
    globalThis.localStorage = dstStore
    const { decoded } = await decodeAndPlanWalletBackup(bytes, 'skyobs-g01-pass-2027', dstStore)
    const restoreRes = applyWalletBackupRestore(decoded, { mode: 'merge', storage: dstStore })
    assert.equal(restoreRes.ok, true)
    const restoredPasses = JSON.parse(dstStore.getItem(STORAGE_KEYS.PASSES))
    assert.equal(restoredPasses.length, 1)
    assert.equal(restoredPasses[0].raw.length, 577)
    assert.equal(restoredPasses[0].raw, raw577)
    assert.equal(restoredPasses[0].barcodeFormat, 'PDF417')
    assert.equal(restoredPasses[0].displayFormat, 'aztec')
    assert.equal(passesForFlight(restoredPasses, { number: 'TK1081', from: 'IST', to: 'BEG' }, '2027-01-01').length, 1)
  } finally {
    globalThis.localStorage = prevLs
  }

  // 5. Independent ZXing decoder verification of all 3 barcode formats for the exact 577-char payload
  const qrMatrix = encodeQrZxingMatrix(raw577, ZXing)
  assert.ok(qrMatrix, 'Full QR encoder must encode 577-char M2 payload')
  assert.equal(decodeSquareMatrix(qrMatrix, ZXing.QRCodeReader), raw577)

  const azMatrix = encodeAztecMatrix(raw577, ZXing)
  assert.ok(azMatrix, 'Aztec encoder must encode 577-char M2 payload')
  assert.equal(decodeSquareMatrix(azMatrix, ZXing.AztecCodeReader), raw577)

  const pdfMatrix = encodePdf417Matrix(raw577, pdfTables)
  assert.ok(pdfMatrix, 'PDF417 encoder must encode 577-char M2 payload')
  assert.equal(decodePdf417Matrix(pdfMatrix), raw577)
})

test('G01: edge cases — Cyrillic name, multi-passenger same PNR, reissued seat, archived pass, and explicit localized warning when payload exceeds renderable size', async () => {
  // Multi-passenger with identical PNR + reissued seat + Cyrillic display name
  const p1 = normalizePass({
    number: 'SU100', from: 'SVO', to: 'LED', date: '2027-02-01',
    passenger: 'ИВАНОВ/ИВАН', pnr: 'SAMEPN', seat: '12A', raw: 'RAW-PAX-1 ',
  })
  const p2 = normalizePass({
    number: 'SU100', from: 'SVO', to: 'LED', date: '2027-02-01',
    passenger: 'ИВАНОВА/АННА', pnr: 'SAMEPN', seat: '12B', raw: 'RAW-PAX-2 ',
  })
  const p1Reissued = normalizePass({ ...p1, seat: '14F', raw: 'RAW-PAX-1-REISSUED ' })
  const pArchived = normalizePass({ ...p1, archivedAt: 1798000000000 })

  assert.equal(passengerLabel(p1.passenger), 'ИВАН ИВАНОВ')
  assert.equal(samePass(p1, p2), false)
  assert.equal(samePass(p1, p1Reissued), false)
  assert.equal(p1.raw, 'RAW-PAX-1 ')
  assert.equal(passesForFlight([pArchived], { number: 'SU100', from: 'SVO', to: 'LED' }, '2027-02-01').length, 0)

  // Oversized payload (>2331 bytes): preserved verbatim, NEVER truncated, explicit localized unsupported warning on all 10 locales
  const hugeRaw = 'M1' + 'Z'.repeat(2600) + '  '
  const hugePass = normalizePass({ number: 'TK2', from: 'JFK', to: 'IST', date: '2027-01-01', raw: hugeRaw })
  assert.equal(hugePass.raw.length, hugeRaw.length)
  assert.equal(hugePass.raw, hugeRaw)

  const prevZxing = globalThis.ZXing
  globalThis.ZXing = ZXing
  try {
    const status = await renderCodeWithStatus(hugeRaw, 'qr', 220)
    assert.equal(status.svg, null)
    assert.equal(status.unsupported, true)
    const seenTexts = new Set()
    for (const lang of ALL_10_LOCALES) {
      const unsupportedMsg = codeRenderNotice({ unsupported: true }, lang)
      const fallbackMsg = codeRenderNotice({ fallbackUsed: true, requestedFormat: 'aztec' }, lang)
      assert.ok(unsupportedMsg.length > 10, `Missing unsupported notice for ${lang}`)
      assert.ok(fallbackMsg.includes('Aztec'), `Missing format label in fallback notice for ${lang}`)
      assert.ok(!fallbackMsg.includes('%1$s'), `Unexpanded placeholder for ${lang}`)
      seenTexts.add(unsupportedMsg)
    }
    assert.ok(seenTexts.size >= 8, 'Must have localized notices across languages')
  } finally {
    globalThis.ZXing = prevZxing
  }
})

// =========================================================================
// Е01 (P1): Strict Calendar Date & 24h Time Validation in .skyobs
// =========================================================================

test('E01: .skyobs strictly rejects impossible calendar dates (2027-02-31) and invalid clock times (27:87), reports 1-based row numbers, and allows partial salvage without modifying original', async () => {
  assert.equal(isValidCalendarDate('2027-02-31'), false)
  assert.equal(isValidCalendarDate('2026-02-29'), false)
  assert.equal(isValidCalendarDate('2028-02-29'), true) // leap year
  assert.equal(isValidCalendarDate('2027-13-01'), false)
  assert.equal(isValidClockTime('27:87'), false)
  assert.equal(isValidClockTime('24:00'), false)
  assert.equal(isValidClockTime('12:60'), false)
  assert.equal(isValidClockTime('23:59'), true)
  assert.equal(isValidClockTime('00:00:59'), true)

  const pwd = 'strong-skyobs-password-2027'
  const badDateRow = { day: '2027-02-31', from: 'IST', to: 'BEG', clock: '10:00', number: 'TK1081' }
  const badClockRow = { day: '2027-01-15', from: 'IST', to: 'BEG', clock: '27:87', number: 'TK1081' }
  const goodRow = { day: '2027-01-15', from: 'IST', to: 'BEG', clock: '09:30', arrivalClock: '10:15', number: 'TK1081' }

  // 1. encodeSkyobs rejects invalid dates and times BEFORE writing
  await assert.rejects(() => encodeSkyobs([badDateRow], pwd), err => err.message === 'day' && err.invalidRows?.[0]?.line === 1)
  await assert.rejects(() => encodeSkyobs([goodRow, badClockRow], pwd), err => err.message === 'clock' && err.invalidRows?.[0]?.line === 2)

  // 2. partitionSkyobsRows returns exact 1-based row numbers and separates valid rows
  const part = partitionSkyobsRows([goodRow, badDateRow, badClockRow])
  assert.equal(part.valid.length, 1)
  assert.deepEqual(part.invalid.map(x => [x.line, x.reason]), [[2, 'day'], [3, 'clock']])

  // 3. Simulate a legacy archive already containing invalid rows (2027-02-31 and 27:87) encrypted with SkyObs01 header:
  const HEADER = new Uint8Array([0x53, 0x6b, 0x79, 0x4f, 0x62, 0x73, 0x30, 0x31])
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
  const baseKey = await globalThis.crypto.subtle.importKey('raw', new TextEncoder().encode(pwd), 'PBKDF2', false, ['deriveKey'])
  const aesKey = await globalThis.crypto.subtle.deriveKey({ name: 'PBKDF2', salt, iterations: 600000, hash: 'SHA-256' }, baseKey, { name: 'AES-GCM', length: 256 }, false, ['encrypt'])
  const legacyPayload = new TextEncoder().encode(JSON.stringify([goodRow, badDateRow, badClockRow]))
  const cipher = new Uint8Array(await globalThis.crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: HEADER, tagLength: 128 }, aesKey, legacyPayload))
  const legacyBytes = new Uint8Array(36 + cipher.length)
  legacyBytes.set(HEADER, 0); legacyBytes.set(salt, 8); legacyBytes.set(iv, 24); legacyBytes.set(cipher, 36)
  const snapshotCopy = new Uint8Array(legacyBytes)

  // Strict decodeSkyobs rejects the legacy file with exact invalid line numbers
  await assert.rejects(() => decodeSkyobs(legacyBytes, pwd), err => err.message === 'day' && err.invalidRows.length === 2)

  // decodeSkyobsDetailed salvages valid rows, reports lines #2 and #3, and leaves original bytes untouched
  const detailed = await decodeSkyobsDetailed(legacyBytes, pwd)
  assert.equal(detailed.total, 3)
  assert.equal(detailed.rows.length, 1)
  assert.deepEqual(detailed.rows[0], { ...goodRow, minutes: 0, future: false, planned: false, landing: '10:15' })
  assert.deepEqual(detailed.invalid.map(x => [x.line, x.reason]), [[2, 'day'], [3, 'clock']])
  assert.deepEqual(legacyBytes, snapshotCopy, 'Original archive bytes must never be mutated')

  // Verify E01 messages are localized across all 10 locales
  for (const lang of ALL_10_LOCALES) {
    const allBad = uiFormat(tr('В файле .skyobs найдены некорректные строки (%1$s). Импорт отменён, исходный файл не изменён.', 'Invalid rows were found in the .skyobs file (%1$s). Import cancelled; the original file was not modified.', lang), '#2, #3')
    const partial = uiFormat(tr('В файле .skyobs найдены некорректные строки (%1$s) с неверной датой, временем или маршрутом.\n\nПропустить их и продолжить с остальными (%2$d)? Исходный файл не изменится.', 'Invalid rows (%1$s) with a bad date, time, or route were found in the .skyobs file.\n\nSkip them and continue with the remaining %2$d rows? The original file will not be modified.', lang), '#2, #3', 1)
    assert.ok(allBad.includes('#2, #3') && !allBad.includes('%1$s'), `E01 allBad broken in ${lang}`)
    assert.ok(partial.includes('#2, #3') && partial.includes('1') && !partial.includes('%2$d'), `E01 partial broken in ${lang}`)
  }
})

// =========================================================================
// Д01 (P1): Intra-Batch Journal Deduplication & Same-Day Distinct Flights
// =========================================================================

test('D01: dedupeJournalImport removes duplicates inside the same .skyobs batch and against saved, while keeping two real flights on the same route/day', () => {
  const existing = [{ day: '2027-01-10', from: 'BEG', to: 'IST', clock: '08:00', number: 'JU552', future: false }]
  const morningFlight = { day: '2027-01-15', from: 'IST', to: 'BEG', clock: '08:30', number: 'TK1081', future: false }
  const morningDup = { ...morningFlight }
  const eveningFlight = { day: '2027-01-15', from: 'IST', to: 'BEG', clock: '19:15', number: 'TK1083', future: false }
  const existingDup = { ...existing[0] }

  assert.equal(same(morningFlight, morningDup), true)
  assert.equal(same(morningFlight, eveningFlight), false)

  const res = dedupeJournalImport(existing, [morningFlight, morningDup, eveningFlight, existingDup])
  assert.equal(res.added.length, 2, 'Should keep morningFlight and eveningFlight, dropping both duplicates')
  assert.equal(res.duplicatesInBatch, 1)
  assert.equal(res.duplicatesExisting, 1)
  assert.equal(res.duplicatesTotal, 2)
  assert.deepEqual(res.added.map(r => r.number), ['TK1081', 'TK1083'])

  // Repeat import after saving yields 0 added and 4 duplicates skipped
  const afterSave = [...existing, ...res.added]
  const repeat = dedupeJournalImport(afterSave, [morningFlight, morningDup, eveningFlight, existingDup])
  assert.equal(repeat.added.length, 0)
  assert.equal(repeat.duplicatesTotal, 4)
})

// =========================================================================
// Е02 (P1): Honest Journal Commit & Rollback (No False "Импортировано")
// =========================================================================

test('E02: commitJournalRows returns explicit false on QuotaExceededError, cross-tab conflict, and sync failure, rolling back storage and undo cleanly', () => {
  const key = 'skyobs.journal.v1'
  const undoKey = key + '-undo'
  const initialRow = { day: '2027-01-10', from: 'BEG', to: 'IST', clock: '08:00', number: 'JU552', future: false }
  const newRow = { day: '2027-01-15', from: 'IST', to: 'BEG', clock: '09:30', number: 'TK1081', future: false }
  const initialJson = JSON.stringify([initialRow])

  // 1. QuotaExceededError on writing main journal key -> returns ok:false, rolls back undo key cleanly
  const fullStorage = makeMemoryStorage({ [key]: initialJson }, { failOnKey: k => k === key })
  const rFull = commitJournalRows({ storage: fullStorage, key, saved: [initialRow], next: [initialRow, newRow], batch: true })
  assert.equal(rFull.ok, false)
  assert.equal(rFull.reason, 'storage')
  assert.equal(fullStorage.getItem(key), initialJson, 'Original journal must remain intact')
  assert.equal(fullStorage.getItem(undoKey), null, 'Orphan undo entry must be rolled back on write failure')

  // 2. Cross-tab version conflict -> returns ok:false without touching other tab's newer storage
  const otherTabJson = JSON.stringify([initialRow, { day: '2027-01-12', from: 'BEG', to: 'TGD', clock: '11:00', number: 'JU172', future: false }])
  const conflictStorage = makeMemoryStorage({ [key]: otherTabJson })
  const rConflict = commitJournalRows({ storage: conflictStorage, key, saved: [initialRow], next: [initialRow, newRow], batch: true })
  assert.equal(rConflict.ok, false)
  assert.equal(rConflict.reason, 'conflict')
  assert.equal(conflictStorage.getItem(key), otherTabJson)
  assert.equal(conflictStorage.getItem(undoKey), null)

  // 3. Downstream saveCards() failure -> rolls back BOTH main journal and undo entry
  const prevUndoVal = JSON.stringify({ before: [], after: [initialRow] })
  const syncFailStorage = makeMemoryStorage({ [key]: initialJson, [undoKey]: prevUndoVal })
  const rSync = commitJournalRows({
    storage: syncFailStorage,
    key,
    saved: [initialRow],
    next: [initialRow, newRow],
    batch: true,
    cards: [{ number: 'TK1081' }],
    saveCards: () => false,
  })
  assert.equal(rSync.ok, false)
  assert.equal(rSync.reason, 'sync')
  assert.equal(syncFailStorage.getItem(key), initialJson)
  assert.equal(syncFailStorage.getItem(undoKey), prevUndoVal)

  // 4. Successful batch commit writes both journal and undo snapshot; undo restores exact previous state
  const okStorage = makeMemoryStorage({ [key]: initialJson })
  let mirroredKey = ''
  const rOk = commitJournalRows({
    storage: okStorage,
    key,
    saved: [initialRow],
    next: [initialRow, newRow],
    batch: true,
    onMirror: (k) => { mirroredKey = k },
  })
  assert.equal(rOk.ok, true)
  assert.equal(mirroredKey, key)
  assert.equal(JSON.parse(okStorage.getItem(key)).length, 2)
  const undoSnap = JSON.parse(okStorage.getItem(undoKey))
  assert.deepEqual(undoSnap.before, [initialRow])

  const rUndo = commitJournalRows({ storage: okStorage, key, saved: [initialRow, newRow], next: undoSnap.before, batch: false })
  assert.equal(rUndo.ok, true)
  assert.deepEqual(JSON.parse(okStorage.getItem(key)), [initialRow])
  assert.equal(okStorage.getItem(undoKey), null)
})

// =========================================================================
// Wave D — D01 + D02 + D03 + D05: BCBP integrity, M3/M4 2-cycle backup,
// strict structural validation, and no PDF-text barcode fabrication
// =========================================================================

function makeSyntheticBcbp(legs, { pax = 'IVANOV/IVAN         ', tailSuffix = '' } = {}) {
  const count = String(legs.length)
  let out = `M${count}${pax.padEnd(20, ' ').slice(0, 20)}E`
  for (const leg of legs) {
    const pnr = (leg.pnr || 'ABC123').padEnd(6, ' ').slice(0, 6) + ' '
    const from = leg.from.padEnd(3, ' ').slice(0, 3)
    const to = leg.to.padEnd(3, ' ').slice(0, 3)
    const carrier = leg.carrier.padEnd(3, ' ').slice(0, 3)
    const num = String(leg.num).padStart(4, '0').padEnd(5, ' ').slice(0, 5)
    const julian = String(leg.julian).padStart(3, '0').slice(0, 3)
    const cabin = (leg.cabin || 'Y').slice(0, 1)
    const seat = String(leg.seat || '012A').padStart(4, '0').slice(0, 4)
    const seq = String(leg.seq || '0011').padStart(4, '0').slice(0, 4) + ' '
    const varData = leg.varData || ''
    const varHex = varData.length.toString(16).toUpperCase().padStart(2, '0')
    out += `${pnr}${from}${to}${carrier}${num}${julian}${cabin}${seat}${seq}1${varHex}${varData}`
  }
  return out + tailSuffix
}

test('Wave D (D01 + D02 + D03): M1–M4 (97–800+ chars) with trailing spaces, distinct tails, and long fastTrack/lounge codes survive 2 consecutive backup cycles & ZXing QR/Aztec/PDF417 decode', async () => {
  // D02 positive control: New Year M2 31 Dec -> 1 Jan (97 chars)
  const m2NewYear = makeSyntheticBcbp([
    { from: 'JFK', to: 'IST', carrier: 'TK', num: 2, julian: 365, seat: '014A', seq: '0023' },
    { from: 'IST', to: 'BEG', carrier: 'TK', num: 1081, julian: 1, seat: '004C', seq: '0011' },
  ])
  assert.equal(m2NewYear.length, 97)
  assert.equal(isCompleteBcbp(m2NewYear), true)
  const parsedNy = parseBcbp(m2NewYear, new Date('2026-12-31T12:00:00Z'))
  assert.equal(parsedNy.bcbpComplete, true)
  assert.equal(parsedNy.segments.length, 2)
  assert.equal(parsedNy.segments[0].date, '2026-12-31')
  assert.equal(parsedNy.segments[1].date, '2027-01-01')

  const variedVar = (seed, len) => {
    const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ0123456789'
    let out = ''
    for (let i = 0; i < len; i++) out += alphabet[(i * 11 + seed * 7) % alphabet.length]
    return out
  }

  // D03: 614-char M3 pass with trailing spaces + >240-char fastTrackCode & loungeAccessCode
  const m3Raw = makeSyntheticBcbp([
    { from: 'JFK', to: 'IST', carrier: 'TK', num: 2, julian: 10, seat: '014A', varData: variedVar(1, 160) },
    { from: 'IST', to: 'BEG', carrier: 'TK', num: 1081, julian: 11, seat: '004C', varData: variedVar(2, 160) },
    { from: 'BEG', to: 'TGD', carrier: 'JU', num: 172, julian: 11, seat: '008F', varData: variedVar(3, 157) + '   ' },
  ])
  assert.equal(m3Raw.length, 614)
  assert.ok(m3Raw.endsWith('   '))
  assert.equal(isCompleteBcbp(m3Raw), true)

  // D03: 800+ char M4 pass with trailing spaces
  const m4Raw = makeSyntheticBcbp([
    { from: 'LAX', to: 'JFK', carrier: 'AA', num: 2, julian: 20, seat: '002A', varData: variedVar(4, 160) },
    { from: 'JFK', to: 'IST', carrier: 'TK', num: 2, julian: 20, seat: '014A', varData: variedVar(5, 160) },
    { from: 'IST', to: 'BEG', carrier: 'TK', num: 1081, julian: 21, seat: '004C', varData: variedVar(6, 160) },
    { from: 'BEG', to: 'TGD', carrier: 'JU', num: 172, julian: 21, seat: '008F', varData: variedVar(7, 157) + '   ' },
  ])
  assert.ok(m4Raw.length > 800, `Expected >800 char M4, got ${m4Raw.length}`)
  assert.equal(isCompleteBcbp(m4Raw), true)

  // D01: Distinct tails beyond 520 chars MUST NOT collide in samePass()
  const m3DistinctTail = m3Raw.slice(0, -1) + 'X'
  const pM3A = normalizePass({
    ...parseBcbp(m3Raw, new Date('2027-01-10T10:00:00Z')),
    fastTrackCode: 'FT-' + 'X'.repeat(280) + '  ',
    loungeAccessCode: 'LG-' + 'Y'.repeat(280) + '  ',
  })
  const pM3B = normalizePass(parseBcbp(m3DistinctTail, new Date('2027-01-10T10:00:00Z')))
  const pM4 = normalizePass(parseBcbp(m4Raw, new Date('2027-01-20T10:00:00Z')))
  assert.equal(samePass(pM3A, pM3B), false)
  assert.equal(pM3A.raw, m3Raw)
  assert.equal(pM3A.segments.length, 3)
  assert.equal(pM4.raw, m4Raw)
  assert.equal(pM4.segments.length, 4)
  assert.equal(pM3A.fastTrackCode, 'FT-' + 'X'.repeat(280) + '  ')
  assert.equal(pM3A.loungeAccessCode, 'LG-' + 'Y'.repeat(280) + '  ')

  // Two consecutive encrypted .skyobs-wallet backup & restore cycles
  const prevLs = globalThis.localStorage
  try {
    let store = makeMemoryStorage()
    globalThis.localStorage = store
    store.setItem(STORAGE_KEYS.PASSES, JSON.stringify([pM3A, pM4]))

    for (let cycle = 1; cycle <= 2; cycle++) {
      const { bytes } = await exportEncryptedWalletBackup(`wave-d-cycle-${cycle}-2027`, store)
      const nextStore = makeMemoryStorage()
      globalThis.localStorage = nextStore
      const { decoded } = await decodeAndPlanWalletBackup(bytes, `wave-d-cycle-${cycle}-2027`, nextStore)
      const res = applyWalletBackupRestore(decoded, { mode: 'merge', storage: nextStore })
      assert.equal(res.ok, true, `Cycle ${cycle} restore failed`)
      const passes = JSON.parse(nextStore.getItem(STORAGE_KEYS.PASSES))
      assert.equal(passes.length, 2, `Cycle ${cycle} pass count mismatch`)
      const rM3 = passes.find(p => p.raw === m3Raw)
      const rM4 = passes.find(p => p.raw === m4Raw)
      assert.ok(rM3, `Cycle ${cycle} lost verbatim M3 raw payload`)
      assert.ok(rM4, `Cycle ${cycle} lost verbatim M4 raw payload`)
      assert.equal(rM3.segments.length, 3, `Cycle ${cycle} M3 lost segments`)
      assert.equal(rM4.segments.length, 4, `Cycle ${cycle} M4 lost segments`)
      assert.equal(rM3.fastTrackCode, 'FT-' + 'X'.repeat(280) + '  ', `Cycle ${cycle} truncated fastTrackCode`)
      assert.equal(rM3.loungeAccessCode, 'LG-' + 'Y'.repeat(280) + '  ', `Cycle ${cycle} truncated loungeAccessCode`)
      assert.equal(passesForFlight(passes, { number: 'JU172', from: 'BEG', to: 'TGD' }, '2027-01-11').length, 1)
      assert.equal(passesForFlight(passes, { number: 'JU172', from: 'BEG', to: 'TGD' }, '2027-01-21').length, 1)
      store = nextStore
    }
  } finally {
    globalThis.localStorage = prevLs
  }

  // Independent ZXing decode across critical payload sizes: 97, 213, 214, 519, 520, 521, 577, 614, 800+
  const variedPayload = len => {
    const alphabet = 'ABCDEFGHJKLMNPQRSTUVWXYZ0123456789/ '
    let s = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 100'
    let x = (len * 2654435761) >>> 0
    while (s.length < len - 2) {
      x = (Math.imul(x, 1664525) + 1013904223) >>> 0
      s += alphabet[(x >>> 16) % alphabet.length]
    }
    return (s + '  ').slice(0, len)
  }
  const payloadSizes = [m2NewYear, variedPayload(213), variedPayload(214), variedPayload(519), variedPayload(520), variedPayload(521), variedPayload(577), m3Raw, m4Raw]
  for (const payload of payloadSizes) {
    const qrM = encodeQrZxingMatrix(payload, ZXing)
    assert.ok(qrM, `QR failed for len ${payload.length}`)
    assert.equal(decodeSquareMatrix(qrM, ZXing.QRCodeReader), payload, `QR round-trip mismatch at len ${payload.length}`)

    const azM = encodeAztecMatrix(payload, ZXing)
    assert.ok(azM, `Aztec failed for len ${payload.length}`)
    assert.equal(decodeSquareMatrix(azM, ZXing.AztecCodeReader), payload, `Aztec round-trip mismatch at len ${payload.length}`)

    const pdfM = encodePdf417Matrix(payload, pdfTables)
    assert.ok(pdfM, `PDF417 failed for len ${payload.length}`)
    assert.equal(decodePdf417Matrix(pdfM), payload, `PDF417 round-trip mismatch at len ${payload.length}`)
  }
})

test('Wave D (D05): strict BCBP completeness rejects truncated strings and PDF text extraction NEVER fabricates a scannable barcode', () => {
  const validWithSecurity = makeSyntheticBcbp([
    { from: 'JFK', to: 'IST', carrier: 'TK', num: 2, julian: 365, seat: '014A', varData: '>602AB02CD' },
    { from: 'IST', to: 'BEG', carrier: 'TK', num: 1081, julian: 1, seat: '004C', varData: '00' },
  ])
  assert.equal(isCompleteBcbp(validWithSecurity), true)
  assert.equal(parseBcbp(validWithSecurity, new Date('2026-12-31T12:00:00Z')).bcbpComplete, true)

  // Truncated before '>' (Codex D05 reproducer: 60 chars of an M2 pass)
  const truncatedBeforeGt = validWithSecurity.slice(0, validWithSecurity.indexOf('>'))
  assert.equal(isCompleteBcbp(truncatedBeforeGt), false)
  assert.equal(parseBcbp(truncatedBeforeGt, new Date('2026-12-31T12:00:00Z')).bcbpComplete, false)

  // Truncated by a single trailing character inside varData
  const truncatedByOne = validWithSecurity.slice(0, -1)
  assert.equal(isCompleteBcbp(truncatedByOne), false)

  // Declared varSize exceeds remaining bytes
  const badVarLen = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 1FF1234'
  assert.equal(isCompleteBcbp(badVarLen), false)

  // Truncated security '>' uSize block
  const badSecurityBlock = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 105>609X'
  assert.equal(isCompleteBcbp(badSecurityBlock), false)

  // PDF text containing truncated or even full M2 string MUST ONLY yield prefill hints, NEVER a scannable barcode
  const pdfText = `BOARDING PASS\nFlight TK1081 IST -> BEG\nSeat 14A\nPNR ABC123\n${validWithSecurity}\n`
  const extracted = extractPdfFlightHints(pdfText)
  assert.equal(extracted.scannableRaw, '')
  assert.equal(extracted.hasHints, true)
  assert.equal(extracted.hints.number, 'TK2')
  assert.equal(extracted.hints.from, 'JFK')
  assert.equal(extracted.hints.to, 'IST')
  assert.equal(extracted.hints.seat, '14A')
  assert.equal(extracted.hints.pnr, 'ABC123')

  // All 5 new PR #104 user-facing messages are localized across all 10 languages
  const pr104Pairs = [
    [
      'Строка не похожа на IATA BCBP (начинается с M1… / M2…).',
      'Not a valid IATA BCBP string (starts with M1… / M2…).',
    ],
    [
      'Талон добавлен из BCBP',
      'Pass added from BCBP',
    ],
    [
      'Строка BCBP неполная или обрезана (не совпадает число сегментов или длина полей). Вставьте оригинал целиком или импортируйте .pkpass.',
      'This BCBP string is incomplete or truncated (segment count or field lengths do not match). Paste the full original or import .pkpass.',
    ],
    [
      'В PDF не найден графический штрихкод — данные рейса можно использовать как подсказку, но сканируемый код посадки не создан. Для сканера в аэропорту загрузите .pkpass или скриншот кода.',
      'No graphical barcode was found in the PDF — flight details can be used as a hint, but no scannable boarding barcode was created. Upload .pkpass or a barcode screenshot for the gate scanner.',
    ],
    [
      'Не удалось распознать QR/BCBP-штрихкод в PDF. Загрузите скриншот кода, .pkpass или полную строку M1….',
      'Could not recognize a QR/BCBP barcode in the PDF. Upload a barcode screenshot, .pkpass, or full M1… string.',
    ],
  ]
  for (const [ru, en] of pr104Pairs) {
    const localized = new Set()
    for (const lang of ALL_10_LOCALES) {
      const val = tr(ru, en, lang)
      assert.ok(val && val.length > 5, `Empty translation for "${en}" in ${lang}`)
      if (lang !== 'en') assert.notEqual(val, en, `Untranslated English fallback for "${en}" in ${lang}`)
      if (lang !== 'ru') assert.notEqual(val, ru, `Untranslated Russian fallback for "${en}" in ${lang}`)
      localized.add(val)
    }
    assert.ok(localized.size >= 7, `Insufficient distinct translations for "${en}"`)
  }
})

// =========================================================================
// Wave D — D04 (P1): Full QR V1..V40 without 213B cap, NO silent format
// substitution, honest gate-compatibility warning & 10-language notices
// =========================================================================

test('Wave D (D04): native encodeQrMatrix handles 214..2331 bytes without ZXing and renderCodeWithStatus NEVER silently substitutes another format', async () => {
  const prevZxing = globalThis.ZXing
  globalThis.ZXing = ZXing
  try {
    // 1. Native qr.mjs encodeQrMatrix handles 214, 520, 577, 614 bytes directly & decodes verbatim
    for (const len of [213, 214, 519, 520, 521, 577, 614]) {
      const alpha = 'ABCDEFGHJKLMNPQRSTUVWXYZ0123456789/ '
      let s = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 100'
      let x = (len * 2654435761) >>> 0
      while (s.length < len - 2) {
        x = (Math.imul(x, 1664525) + 1013904223) >>> 0
        s += alpha[(x >>> 16) % alpha.length]
      }
      const payload = (s + '  ').slice(0, len)
      const qr = encodeQrMatrix(payload)
      assert.ok(qr, `Native encodeQrMatrix returned null at ${len} bytes`)
      assert.equal(decodeSquareMatrix(qr.modules, ZXing.QRCodeReader), payload, `Native QR mismatch at ${len} bytes`)
    }

    // 2. When Aztec cannot encode a Cyrillic payload, renderCodeWithStatus MUST NOT silently return QR!
    const cyrillicPayload = 'БОРДИНГ-ТАЛОН-ИВАНОВ-123456'
    const azRes = await renderCodeWithStatus(cyrillicPayload, 'aztec', 220)
    assert.equal(azRes.svg, null, 'Must never silently substitute QR under Aztec request')
    assert.equal(azRes.actualFormat, null)
    assert.equal(azRes.requestedFormat, 'aztec')
    assert.equal(azRes.fallbackUsed, false)
    assert.equal(azRes.unsupported, true)
    assert.ok(azRes.availableAlternatives.includes('qr'), 'Should report qr as manual alternative')

    // 3. Explicit 10-language notices for format unavailability, format mismatch gate warning, and original payload controls
    for (const lang of ALL_10_LOCALES) {
      const unavail = codeRenderNotice(azRes, lang)
      assert.ok(unavail.includes('Aztec'), `Missing format name in unavailable notice for ${lang}`)
      assert.ok(!unavail.includes('%1$s'), `Unexpanded placeholder in unavailable notice for ${lang}`)

      const mismatch = formatMismatchNotice('qr', 'pdf417', lang)
      assert.ok(mismatch.includes('QR') && mismatch.includes('PDF417'), `Missing formats in mismatch notice for ${lang}`)
      assert.ok(!mismatch.includes('%1$s') && !mismatch.includes('%2$s'), `Unexpanded placeholders in mismatch notice for ${lang}`)
      assert.equal(formatMismatchNotice('pdf417', 'PKBarcodeFormatPDF417', lang), '', 'Same canonical format must not warn')
    }

    const pr105Pairs = [
      ['Показать оригинал кода', 'Show original payload'],
      ['Скрыть оригинал кода', 'Hide original payload'],
      ['Скопировать оригинал', 'Copy original'],
      ['Скопировано', 'Copied'],
      ['Формат недоступен для этого кода', 'Format unavailable for this payload'],
      ['Попробовать %1$s', 'Try %1$s'],
    ]
    for (const [ru, en] of pr105Pairs) {
      const seen = new Set()
      for (const lang of ALL_10_LOCALES) {
        const val = tr(ru, en, lang)
        assert.ok(val && val.length >= 4, `Empty translation for "${en}" in ${lang}`)
        if (lang !== 'en') assert.notEqual(val, en, `Untranslated English fallback for "${en}" in ${lang}`)
        if (lang !== 'ru') assert.notEqual(val, ru, `Untranslated Russian fallback for "${en}" in ${lang}`)
        seen.add(val)
      }
      assert.ok(seen.size >= 5, `Insufficient distinct translations for "${en}"`)
    }
  } finally {
    globalThis.ZXing = prevZxing
  }
})

// =========================================================================
// Wave D — D06 + D07 + D08: Non-IATA passes & rejected counts, canonical
// PKPass formats/encoding/access formats, and guestPassIds/baggage remapping
// =========================================================================

test('Wave D (D06): preserves non-IATA Android passes across backup restore and reports unimportable records before confirmation in merge & replace', async () => {
  const customPass = { id: 'custom-aztec-1', rawValue: 'NON-IATA-CUSTOM-GATE-9988  ', format: 'AZTEC' }
  const normalizedCustom = normalizeWirePassForBackup(customPass)
  assert.ok(normalizedCustom, 'Non-IATA pass with rawValue MUST NOT be dropped')
  assert.equal(normalizedCustom.id, 'custom-aztec-1')
  assert.equal(normalizedCustom.raw, 'NON-IATA-CUSTOM-GATE-9988  ')
  assert.equal(normalizedCustom.barcodeFormat, 'AZTEC')
  assert.equal(normalizedCustom.displayFormat, undefined)

  // Backup containing 1 IATA pass, 1 non-IATA Android pass, and 1 genuinely corrupt/empty entry
  const validIata = serializePassForBackup(normalizePass({
    id: 'iata-1',
    raw: 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0042 100',
    number: 'TK414', from: 'SVO', to: 'IST', date: '2026-12-22', barcodeFormat: 'QR',
  }))
  const incomingRaw = {
    boardingPasses: [validIata, customPass, { id: 'corrupt-empty' }],
    loungeCards: [{ id: 'bad-lounge', service: 'MissingPayload' }],
  }

  const prevLs = globalThis.localStorage
  try {
    const store = makeMemoryStorage()
    globalThis.localStorage = store
    const plan = planWalletBackupRestore(incomingRaw, {
      baggageItems: [], loungeCards: [], travelWalletItems: [], boardingPasses: [], tickets: [], guestPassIds: [], tripEvents: [],
    })
    assert.equal(plan.incoming.boardingPasses.length, 2, 'Must keep both IATA and non-IATA passes')
    assert.equal(plan.rejectedTotal, 2, 'Must explicitly report 2 unimportable records before confirmation')
    assert.equal(plan.rejectedCounts.boardingPasses, 1)
    assert.equal(plan.rejectedCounts.loungeCards, 1)

    for (const mode of ['merge', 'replace']) {
      const target = makeMemoryStorage()
      globalThis.localStorage = target
      const res = applyWalletBackupRestore(incomingRaw, { mode, storage: target })
      assert.equal(res.ok, true)
      assert.equal(res.plan.rejectedTotal, 2)
      const stored = JSON.parse(target.getItem(STORAGE_KEYS.PASSES))
      assert.equal(stored.length, 2, `${mode}: must retain non-IATA pass`)
      assert.ok(stored.some(p => p.id === 'custom-aztec-1' && p.raw === 'NON-IATA-CUSTOM-GATE-9988  ' && p.barcodeFormat === 'AZTEC'))
    }
  } finally {
    globalThis.localStorage = prevLs
  }

  // 10-language check for rejected records warning
  const ruWarn = 'Невозможно импортировать повреждённых или пустых записей: %1$d.'
  const enWarn = 'Records that cannot be imported (invalid or empty): %1$d.'
  for (const lang of ALL_10_LOCALES) {
    const msg = uiFormat(tr(ruWarn, enWarn, lang), 3)
    assert.ok(msg.includes('3'), `Missing count in ${lang}`)
    assert.ok(!msg.includes('%1$d'), `Unexpanded placeholder in ${lang}`)
    if (lang !== 'en') assert.notEqual(msg, uiFormat(enWarn, 3))
    if (lang !== 'ru') assert.notEqual(msg, uiFormat(ruWarn, 3))
  }
})

test('Wave D (D07): canonicalizes Apple PKPass formats, separates original vs display format, and preserves messageEncoding + Fast Track/Lounge formats across 2 cycles', async () => {
  assert.equal(canonicalBarcodeFormat('PKBarcodeFormatPDF417'), 'PDF417')
  assert.equal(canonicalBarcodeFormat('PKBarcodeFormatAztec'), 'AZTEC')
  assert.equal(canonicalBarcodeFormat('PKBarcodeFormatQR'), 'QR')
  assert.equal(canonicalBarcodeFormat('PDF_417'), 'PDF417')
  assert.equal(canonicalBarcodeFormat('qr_code'), 'QR')
  assert.equal(normalizeBarcodeEncoding('iso-8859-1'), 'ISO-8859-1')
  assert.equal(normalizeBarcodeEncoding('utf8'), 'UTF-8')

  const rawBcbp = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 100'
  for (const [pkFmt, canon] of [['PKBarcodeFormatAztec', 'AZTEC'], ['PKBarcodeFormatPDF417', 'PDF417'], ['PKBarcodeFormatQR', 'QR']]) {
    const pk = parsePkPassObject({
      barcodes: [{ format: pkFmt, message: rawBcbp, messageEncoding: 'iso-8859-1' }],
      relevantDate: '2026-12-31',
    })
    assert.equal(pk.barcodeFormat, canon)
    assert.equal(pk.displayFormat, undefined, 'Original format stays separate from user display override')
    assert.equal(pk.messageEncoding, 'ISO-8859-1')
    const wire = serializePassForBackup(pk)
    assert.equal(wire.format, canon)
    assert.equal(wire.barcodeFormat, canon)
    assert.equal(wire.displayFormat, undefined)
    assert.equal(wire.messageEncoding, 'ISO-8859-1')
    assert.equal(wire.pkPassEncoding, 'ISO-8859-1')
  }

  // User switches displayFormat to 'qr' on an original AZTEC pass + attaches PDF417 Fast Track and AZTEC Lounge
  const enriched = normalizePass({
    ...parsePkPassObject({
      barcodes: [{ format: 'PKBarcodeFormatAztec', message: rawBcbp, messageEncoding: 'iso-8859-1' }],
      relevantDate: '2026-12-31',
    }),
    displayFormat: 'qr',
    fastTrackCode: 'FT-PDF417-001 ',
    fastTrackFormat: 'PKBarcodeFormatPDF417',
    loungeAccessCode: 'LG-AZTEC-002 ',
    loungeFormat: 'PKBarcodeFormatAztec',
    loungeProvider: 'Priority Pass',
  })

  const prevLs = globalThis.localStorage
  try {
    let store = makeMemoryStorage()
    globalThis.localStorage = store
    store.setItem(STORAGE_KEYS.PASSES, JSON.stringify([enriched]))
    for (let cycle = 1; cycle <= 2; cycle++) {
      const { bytes } = await exportEncryptedWalletBackup(`wave-d-d07-cycle-${cycle}-2027`, store)
      const nextStore = makeMemoryStorage()
      globalThis.localStorage = nextStore
      const { decoded } = await decodeAndPlanWalletBackup(bytes, `wave-d-d07-cycle-${cycle}-2027`, nextStore)
      const res = applyWalletBackupRestore(decoded, { mode: 'merge', storage: nextStore })
      assert.equal(res.ok, true)
      const p = JSON.parse(nextStore.getItem(STORAGE_KEYS.PASSES))[0]
      assert.equal(p.barcodeFormat, 'AZTEC', `Cycle ${cycle} corrupted original barcodeFormat`)
      assert.equal(p.displayFormat, 'qr', `Cycle ${cycle} lost user displayFormat`)
      assert.equal(p.messageEncoding, 'ISO-8859-1', `Cycle ${cycle} lost messageEncoding`)
      assert.equal(p.fastTrackCode, 'FT-PDF417-001 ')
      assert.equal(p.fastTrackFormat, 'PDF417', `Cycle ${cycle} lost fastTrackFormat`)
      assert.equal(p.loungeAccessCode, 'LG-AZTEC-002 ')
      assert.equal(p.loungeFormat, 'AZTEC', `Cycle ${cycle} lost loungeFormat`)
      store = nextStore
    }
  } finally {
    globalThis.localStorage = prevLs
  }
})

test('Wave D (D08): remaps guestPassIds & baggage passId when merging identical passes with different IDs and protects ownership in both conflict directions', () => {
  const raw = 'M1IVANOV/IVAN         EABC123 JFKISTTK 0002 365Y014A0023 100'
  const basePass = parseBcbp(raw, new Date('2026-12-31T00:00:00Z'))
  const makeWire = (id, ts = 1000) => ({ ...serializePassForBackup({ ...basePass, id, createdAt: ts, addedAt: ts }), id, createdAt: ts, addedAt: ts })

  // 1. Codex D08 reproducer: local has id='local' (personal), incoming has id='other' marked in guestPassIds (same ts)
  //    Must keep single pass id='local', remap guestPassIds to ['local'], and drop dangling 'other' + remap baggage passId!
  const current1 = {
    baggageItems: [],
    loungeCards: [],
    travelWalletItems: [],
    boardingPasses: [normalizeWirePassForBackup(makeWire('local', 1000))],
    tickets: [],
    guestPassIds: [],
    tripEvents: [],
  }
  const incoming1 = {
    boardingPasses: [makeWire('other', 1000)],
    guestPassIds: ['other'],
    baggageItems: [{ id: 'bg-other', passId: 'other', kind: 'checked', status: 'dropped', label: 'Rimowa', updatedAt: 1000 }],
  }
  const plan1 = planWalletBackupRestore(incoming1, current1)
  assert.deepEqual(plan1.merged.boardingPasses.map(p => p.id), ['local'])
  assert.deepEqual(plan1.merged.guestPassIds, ['local'])
  assert.equal(plan1.merged.baggageItems[0].passId, 'local')
  assert.equal(plan1.guestOwnershipConflicts, 1)

  // 2. Ownership conflict with strictly newer local personal pass (ts 5000 vs incoming guest ts 1000):
  //    Local stays personal, NO dangling 'other' in guestPassIds
  const current2 = { ...current1, boardingPasses: [normalizeWirePassForBackup(makeWire('local', 5000))] }
  const plan2 = planWalletBackupRestore(incoming1, current2)
  assert.deepEqual(plan2.merged.boardingPasses.map(p => p.id), ['local'])
  assert.deepEqual(plan2.merged.guestPassIds, [])
  assert.equal(plan2.guestOwnershipConflicts, 1)

  // 3. Reverse conflict: local is guest (ts 2000), incoming is personal (ts 1000 stale):
  //    Must stay guest so guest pass NEVER leaks into personal statistics!
  const current3 = { ...current1, boardingPasses: [normalizeWirePassForBackup(makeWire('local', 2000))], guestPassIds: ['local'] }
  const incoming3 = { boardingPasses: [makeWire('other', 1000)], guestPassIds: [] }
  const plan3 = planWalletBackupRestore(incoming3, current3)
  assert.deepEqual(plan3.merged.guestPassIds, ['local'])
  assert.equal(plan3.guestOwnershipConflicts, 1)

  // 4. Reverse conflict with strictly newer incoming personal edit (ts 5000 > local 2000): explicitly promoted to personal
  const incoming4 = { boardingPasses: [makeWire('other', 5000)], guestPassIds: [] }
  const plan4 = planWalletBackupRestore(incoming4, current3)
  assert.deepEqual(plan4.merged.boardingPasses.map(p => p.id), ['local'])
  assert.deepEqual(plan4.merged.guestPassIds, [])
  assert.equal(plan4.guestOwnershipConflicts, 1)
})

// =========================================================================
// Wave E — E03 (P1): Cross-platform .skyobs parity (Android <-> Web <-> iOS),
// invisible row migration, mixed conflict resolution, 2-cycle restore;
// E04 (P1): Atomic commit failure isolation (undo/main/conflict/sync/retry);
// E02 (Control): Arithmetic, 5000-row scaling & timezone-aware New Year plan
// =========================================================================

test('Wave E (E03 + E02): bidirectional .skyobs parity (Android/Web/mixed/legacy), invisible row migration without duplicates, 2-cycle restore & zero network calls', async () => {
  const prevFetch = globalThis.fetch
  let networkCalls = 0
  globalThis.fetch = async () => { networkCalls++; throw Error('unexpected network') }
  try {
    const ports = {
      JFK: ['NY', '', 'UTC', 40.64, -73.78, '', 'US'],
      IST: ['Istanbul', '', 'UTC', 41.26, 28.74, '', 'TR'],
      BEG: ['Belgrade', '', 'UTC', 44.82, 20.3, '', 'RS'],
    }
    const catalog = { airports: ports, airlines: {} }
    const now = Date.UTC(2026, 11, 31, 12)
    const pwd = 'wave-e-e03-parity-2027'
    const baseRow = { day: '2026-12-31', clock: '20:00', number: 'TK2', from: 'JFK', to: 'IST', minutes: 600 }

    // 1. Android -> Web: planned/arrivalClock (including legacy planned:null & empty number)
    const androidRows = [
      { ...baseRow, planned: false },
      { ...baseRow, day: '2027-01-01', planned: true, arrivalClock: '06:00' },
      { day: '2026-10-10', from: 'IST', to: 'BEG', number: '', clock: '' }, // legacy Android: planned omitted, empty number
    ]
    const androidBytes = await encodeSkyobs(androidRows, pwd)
    const decodedAndroid = await decodeSkyobsDetailed(androidBytes, pwd)
    assert.equal(decodedAndroid.rows.length, 3)
    assert.equal(decodedAndroid.invalid.length, 0)
    assert.equal(decodedAndroid.rows.filter(r => r.future === false).length, 2)
    assert.equal(decodedAndroid.rows.filter(r => r.future === true).length, 1)
    assert.equal(decodedAndroid.rows[1].landing, '06:00')
    assert.equal(decodedAndroid.rows[1].arrivalClock, '06:00')
    assert.equal(decodedAndroid.rows[2].number, '')
    assert.equal(tracking([], [], decodedAndroid.rows, ports, now).length, 1)

    // 2. Web -> Android (2 consecutive cycles): future/landing also emit planned/arrivalClock
    const webPast = { ...baseRow, future: false }
    const webPlan = { ...baseRow, day: '2027-01-01', landing: '06:00', future: true }
    let cycleRows = [webPast, webPlan]
    for (let cycle = 1; cycle <= 2; cycle++) {
      const bytes = await encodeSkyobs(cycleRows, pwd)
      const dec = await decodeSkyobs(bytes, pwd)
      assert.equal(dec.length, 2, `Cycle ${cycle} row count mismatch`)
      assert.equal(dec[0].planned, false)
      assert.equal(dec[0].future, false)
      assert.equal(dec[1].planned, true)
      assert.equal(dec[1].future, true)
      assert.equal(dec[1].arrivalClock, '06:00')
      assert.equal(dec[1].landing, '06:00')
      assert.equal(tracking([], [], dec, ports, now).length, 1)
      cycleRows = dec
    }

    // 3. Mixed conflicting fields (planned vs future, arrivalClock vs landing): explicit deterministic resolution & reporting
    const mixedRow = { ...baseRow, day: '2027-01-02', planned: true, future: false, arrivalClock: '06:00', landing: '07:30' }
    const compat = resolveSkyobsCompatFields(mixedRow)
    assert.equal(compat.conflicts.length, 2)
    assert.equal(compat.resolvedFuture, true)
    assert.equal(compat.resolvedArrival, '06:00')
    const mixedDet = await decodeSkyobsDetailed(await encodeSkyobs([mixedRow], pwd), pwd)
    assert.equal(mixedDet.rows[0].planned, true)
    assert.equal(mixedDet.rows[0].future, true)
    assert.equal(mixedDet.rows[0].arrivalClock, '06:00')
    assert.equal(mixedDet.rows[0].landing, '06:00')

    // 4. Migration of already-saved invisible rows in skyobs-history-1 (no duplicates!)
    const storedWithInvisible = [
      { ...baseRow, future: false }, // already visible
      { ...baseRow, planned: false }, // invisible duplicate of above!
      { ...baseRow, day: '2027-01-01', planned: true, arrivalClock: '06:00' }, // invisible plan -> must recover!
      { day: '2026-08-15', from: 'IST', to: 'BEG', number: 'TK1081', clock: '10:00', minutes: 90, planned: false }, // invisible past -> must recover!
    ]
    const migrated = migrateStoredJournalRows(storedWithInvisible)
    assert.equal(migrated.changed, true)
    assert.equal(migrated.recoveredInvisible, 2)
    assert.equal(migrated.duplicatesRemoved, 1)
    assert.equal(migrated.rows.length, 3)
    assert.equal(migrated.rows.filter(r => r.future === false).length, 2)
    assert.equal(migrated.rows.filter(r => r.future === true).length, 1)
    assert.equal(isPlannedJournalRow(migrated.rows[1]), true)
    assert.equal(journalArrivalClock(migrated.rows[1]), '06:00')

    // 5. E02 positive control: 1 vs 5,000 rows arithmetic, New Year split, and local-timezone crossing
    const t1 = totals([webPast], ports)
    const r1 = buildYearReviewStats([webPast], catalog)
    assert.equal(t1.km, r1.totalKm)
    assert.equal(t1.minutes, 600)
    assert.equal(r1.totalMinutes, 600)

    const many = Array.from({ length: 5000 }, () => webPast)
    const t5k = totals(many, ports)
    const r5k = buildYearReviewStats(many, catalog)
    assert.equal(t5k.km, r5k.totalKm)
    assert.equal(t5k.km, t1.km * 5000)
    assert.equal(t5k.minutes, 3000000)
    assert.equal(r5k.totalMinutes, 3000000)
    assert.equal(r5k.airportsCount, 2)
    assert.equal(r5k.countriesCount, 2)

    const chain = [webPast, { ...webPlan, from: 'IST', to: 'BEG', number: 'TK1081', clock: '10:00', landing: '11:30', minutes: 90, future: false }]
    assert.deepEqual(report(chain, ports).years.map(y => [y.year, y.count, y.minutes]), [['2027', 1, 90], ['2026', 1, 600]])
    assert.equal(buildYearReviewStats(chain, catalog).totalMinutes, 690)

    const localPorts = { JFK: ['NY', '', 'America/New_York', 40.64, -73.78, '', 'US'], IST: ['Istanbul', '', 'Europe/Istanbul', 41.26, 28.74, '', 'TR'] }
    const cross = scheduled({ ...webPlan, day: '2026-12-31', landing: '14:00' }, localPorts)
    assert.equal(new Date(cross.departure).toISOString(), '2027-01-01T01:00:00.000Z')
    assert.equal(new Date(cross.arrival).toISOString(), '2027-01-01T11:00:00.000Z')
    assert.equal(networkCalls, 0, 'Must never perform external or paid API requests')

    // 6. All new PR #107 strings localize cleanly across all 10 languages
    const pr107Pairs = [
      ['Восстановлено ранее невидимых записей из копии: %1$d.', 'Recovered previously invisible entries from backup: %1$d.'],
      ['Смешанных записей со спором полей: %1$d (приоритет у planned/arrivalClock).', 'Mixed records with conflicting fields: %1$d (planned/arrivalClock kept).'],
      ['Добавить будущие планы (%1$d) в локальный список отслеживания? Внешние и платные запросы при импорте не выполняются.', 'Add upcoming plans (%1$d) to local tracking? No external or paid API requests are made during import.'],
    ]
    for (const [ru, en] of pr107Pairs) {
      for (const lang of ALL_10_LOCALES) {
        const val = uiFormat(tr(ru, en, lang), 3)
        assert.ok(val.includes('3'), `Missing placeholder value in ${lang}`)
        assert.ok(!val.includes('%1$d'), `Unexpanded placeholder in ${lang}`)
        if (lang !== 'en') assert.notEqual(val, uiFormat(en, 3))
        if (lang !== 'ru') assert.notEqual(val, uiFormat(ru, 3))
      }
    }
  } finally {
    globalThis.fetch = prevFetch
  }
})

test('Wave E (E04): commitJournalRows isolates undo failure, main failure, throwing saveCards, concurrent conflict, and succeeds cleanly on retry', () => {
  const key = 'skyobs-history-1'
  const undoKey = key + '-undo'
  const rowA = { day: '2026-12-31', from: 'JFK', to: 'IST', number: 'TK2', clock: '20:00', minutes: 600, future: false }
  const rowB = { day: '2027-01-01', from: 'IST', to: 'BEG', number: 'TK1081', clock: '10:00', minutes: 90, future: true }
  const initialJson = JSON.stringify([rowA])
  const prevUndo = JSON.stringify({ before: [], after: [rowA] })

  // 1. Undo write fails (QuotaExceededError) -> main untouched, previous undo untouched, saveCards never called
  let saveCalls = 0
  const undoFail = makeMemoryStorage({ [key]: initialJson, [undoKey]: prevUndo }, { failOnKey: k => k === undoKey })
  const r1 = commitJournalRows({ storage: undoFail, key, saved: [rowA], next: [rowA, rowB], batch: true, cards: [{ id: 'c1' }], saveCards: () => { saveCalls++; return true } })
  assert.equal(r1.ok, false)
  assert.equal(r1.reason, 'storage')
  assert.equal(undoFail.getItem(key), initialJson)
  assert.equal(undoFail.getItem(undoKey), prevUndo)
  assert.equal(saveCalls, 0)

  // 2. Main write fails AFTER undo succeeded -> undo rolls back to prevUndo, saveCards never called
  const mainFail = makeMemoryStorage({ [key]: initialJson, [undoKey]: prevUndo }, { failOnKey: k => k === key })
  const r2 = commitJournalRows({ storage: mainFail, key, saved: [rowA], next: [rowA, rowB], batch: true, cards: [{ id: 'c1' }], saveCards: () => { saveCalls++; return true } })
  assert.equal(r2.ok, false)
  assert.equal(r2.reason, 'storage')
  assert.equal(mainFail.getItem(key), initialJson)
  assert.equal(mainFail.getItem(undoKey), prevUndo)
  assert.equal(saveCalls, 0)

  // 3. saveCards throws exception -> both main AND undo roll back cleanly with reason 'sync'
  const syncThrow = makeMemoryStorage({ [key]: initialJson, [undoKey]: prevUndo })
  const r3 = commitJournalRows({ storage: syncThrow, key, saved: [rowA], next: [rowA, rowB], batch: true, cards: [{ id: 'c1' }], saveCards: () => { throw Error('cards full') } })
  assert.equal(r3.ok, false)
  assert.equal(r3.reason, 'sync')
  assert.equal(syncThrow.getItem(key), initialJson)
  assert.equal(syncThrow.getItem(undoKey), prevUndo)

  // 4. Retry on the same storage once space/sync is available succeeds cleanly
  let savedCards = null
  const r4 = commitJournalRows({ storage: syncThrow, key, saved: [rowA], next: [rowA, rowB], batch: true, cards: [{ id: 'c1' }], saveCards: c => { savedCards = c; return true } })
  assert.equal(r4.ok, true)
  assert.equal(JSON.parse(syncThrow.getItem(key)).length, 2)
  assert.deepEqual(savedCards, [{ id: 'c1' }])
})

// =========================================================================
// Wave E — E05 + E06: Safe duration arithmetic/validation, strict calendar
// date & clock/landing validation, and distinct .skyobs error classification
// =========================================================================

test('Wave E (E05 + E06): safeFlightMinutes blocks NaN/concat/negative durations; .skyobs rejects bad minutes/dates/landing and classifies decode errors', async () => {
  const ports = {
    JFK: ['NY', '', 'UTC', 40.64, -73.78, '', 'US'],
    IST: ['Istanbul', '', 'UTC', 41.26, 28.74, '', 'TR'],
  }
  const catalog = { airports: ports, airlines: {} }
  const good = { day: '2026-12-31', clock: '20:00', number: 'TK2', from: 'JFK', to: 'IST', minutes: 600, future: false }

  // 1. E05: unit checks for safeFlightMinutes & isValidSkyobsMinutes
  assert.equal(safeFlightMinutes(600), 600)
  assert.equal(safeFlightMinutes(1440), 1440)
  assert.equal(safeFlightMinutes(undefined), 0)
  assert.equal(safeFlightMinutes(null), 0)
  assert.equal(safeFlightMinutes(0), 0)
  assert.equal(safeFlightMinutes(-10), 0)
  assert.equal(safeFlightMinutes(2000), 0)
  assert.equal(safeFlightMinutes('60'), 0)
  assert.equal(safeFlightMinutes(NaN), 0)

  assert.equal(isValidSkyobsMinutes(undefined), true)
  assert.equal(isValidSkyobsMinutes(null), true)
  assert.equal(isValidSkyobsMinutes(0), true)
  assert.equal(isValidSkyobsMinutes(600), true)
  assert.equal(isValidSkyobsMinutes(1440), true)
  assert.equal(isValidSkyobsMinutes('60'), false)
  assert.equal(isValidSkyobsMinutes(-10), false)
  assert.equal(isValidSkyobsMinutes(1441), false)
  assert.equal(isValidSkyobsMinutes(60.5), false)
  assert.equal(isValidSkyobsMinutes(NaN), false)

  // 2. E05: totals, report, compareYears, timeBreakdown, buildYearReviewStats NEVER return NaN, '60060', or 590
  for (const badMinutes of [undefined, null, 0, '60', -10, 2000, NaN]) {
    const pair = [good, { ...good, day: '2026-12-30', minutes: badMinutes }]
    const t = totals(pair, ports)
    const rev = buildYearReviewStats(pair, catalog)
    const yr = compareYears(pair)
    const tb = timeBreakdown(pair)
    const rep = report(pair, ports)
    assert.strictEqual(t.minutes, 600, `totals.minutes corrupted for ${String(badMinutes)}`)
    assert.strictEqual(t.timed, 1, `totals.timed must ignore ${String(badMinutes)}`)
    assert.strictEqual(rev.totalMinutes, 600, `buildYearReviewStats.totalMinutes corrupted for ${String(badMinutes)}`)
    assert.strictEqual(yr[0].minutes, 600, `compareYears.minutes corrupted for ${String(badMinutes)}`)
    assert.strictEqual(yr[0].timed, 1, `compareYears.timed must ignore ${String(badMinutes)}`)
    assert.strictEqual(tb.blockMinutes, 600, `timeBreakdown.blockMinutes corrupted for ${String(badMinutes)}`)
    assert.strictEqual(tb.blockCount, 1, `timeBreakdown.blockCount must ignore ${String(badMinutes)}`)
    assert.strictEqual(rep.longest?.minutes, 600)
    assert.strictEqual(rep.shortest?.minutes, 600)
  }

  // 3. E05 + E06: .skyobs validation of dates (leap year), clock, arrivalClock, landing, and minutes
  assert.equal(validateSkyobsRow({ ...good, day: '2028-02-29' }), null)
  assert.equal(validateSkyobsRow({ ...good, day: '2027-02-29' }), 'day')
  assert.equal(validateSkyobsRow({ ...good, day: '2027-02-31' }), 'day')
  assert.equal(validateSkyobsRow({ ...good, clock: '27:87' }), 'clock')
  assert.equal(validateSkyobsRow({ ...good, arrivalClock: '99:99' }), 'arrivalClock')
  assert.equal(validateSkyobsRow({ ...good, landing: '99:99' }), 'landing')
  assert.equal(validateSkyobsRow({ ...good, minutes: '60' }), 'minutes')
  assert.equal(validateSkyobsRow({ ...good, minutes: -10 }), 'minutes')
  assert.equal(validateSkyobsRow({ ...good, minutes: 2000 }), 'minutes')
  assert.equal(validateSkyobsRow({ ...good, minutes: 60.5 }), 'minutes')
  assert.equal(validateSkyobsRow({ ...good, minutes: undefined }), null)
  assert.equal(validateSkyobsRow({ ...good, minutes: null }), null)
  assert.equal(validateSkyobsRow({ ...good, minutes: 0 }), null)

  // Encrypt raw synthetic payloads to verify decodeSkyobs / decodeSkyobsDetailed + distinct errors
  const pwd = 'wave-e-e05-e06-password-2027'
  const encryptRaw = async (textPayload, pass = pwd) => {
    const HEADER = new Uint8Array([0x53, 0x6b, 0x79, 0x4f, 0x62, 0x73, 0x30, 0x31])
    const salt = globalThis.crypto.getRandomValues(new Uint8Array(16))
    const iv = globalThis.crypto.getRandomValues(new Uint8Array(12))
    const baseKey = await globalThis.crypto.subtle.importKey('raw', new TextEncoder().encode(pass), 'PBKDF2', false, ['deriveKey'])
    const aesKey = await globalThis.crypto.subtle.deriveKey({ name: 'PBKDF2', salt, iterations: 600000, hash: 'SHA-256' }, baseKey, { name: 'AES-GCM', length: 256 }, false, ['encrypt'])
    const cipher = new Uint8Array(await globalThis.crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: HEADER, tagLength: 128 }, aesKey, new TextEncoder().encode(textPayload)))
    const out = new Uint8Array(36 + cipher.length)
    out.set(HEADER, 0); out.set(salt, 8); out.set(iv, 24); out.set(cipher, 36)
    return out
  }

  // Bad landing '99:99' & bad minutes '60' / -10 are rejected cleanly
  const badPayloadBytes = await encryptRaw(JSON.stringify([
    { ...good, day: '2028-02-29', minutes: 0 },
    { ...good, landing: '99:99' },
    { ...good, minutes: '60' },
    { ...good, minutes: -10 },
    { ...good, day: '2027-02-29' },
  ]))
  await assert.rejects(() => decodeSkyobs(badPayloadBytes, pwd), err => err.message === 'landing')
  const salvaged = await decodeSkyobsDetailed(badPayloadBytes, pwd)
  assert.equal(salvaged.rows.length, 1)
  assert.equal(salvaged.rows[0].day, '2028-02-29')
  assert.equal(salvaged.rows[0].minutes, 0)
  assert.deepEqual(salvaged.invalid.map(x => [x.line, x.reason]), [
    [2, 'landing'],
    [3, 'minutes'],
    [4, 'minutes'],
    [5, 'day'],
  ])

  // Distinct error codes: format vs password vs data vs empty
  await assert.rejects(() => decodeSkyobsDetailed(new Uint8Array(60), pwd), err => err.message === 'format')
  await assert.rejects(() => decodeSkyobsDetailed(badPayloadBytes, 'wrong-password-2027'), err => err.message === 'password')
  const corruptJsonBytes = await encryptRaw('{not valid json')
  await assert.rejects(() => decodeSkyobsDetailed(corruptJsonBytes, pwd), err => err.message === 'data')
  const emptyArrayBytes = await encryptRaw('[]')
  await assert.rejects(() => decodeSkyobsDetailed(emptyArrayBytes, pwd), err => err.message === 'empty')

  // 4. All 3 new PR #108 strings localize across all 10 languages
  const pr108Pairs = [
    ['Длительность должна быть от 1 до 1440 минут (или оставьте поле пустым).', 'Duration must be between 1 and 1440 minutes (or leave blank).'],
    ['Файл .skyobs расшифрован, но содержит повреждённые или пустые данные журнала.', 'The .skyobs file was decrypted, but its logbook data is corrupted or empty.'],
    ['Неверный пароль или повреждённый зашифрованный файл .skyobs.', 'Wrong password or corrupted encrypted .skyobs file.'],
    ['Файл не похож на резервную копию SkyObs (.skyobs).', 'This file does not look like a SkyObs backup (.skyobs).'],
  ]
  for (const [ru, en] of pr108Pairs) {
    const distinct = new Set()
    for (const lang of ALL_10_LOCALES) {
      const val = tr(ru, en, lang)
      assert.ok(val && val.length > 5, `Empty translation for "${en}" in ${lang}`)
      if (lang !== 'en') assert.notEqual(val, en, `Untranslated English fallback for "${en}" in ${lang}`)
      if (lang !== 'ru') assert.notEqual(val, ru, `Untranslated Russian fallback for "${en}" in ${lang}`)
      distinct.add(val)
    }
    assert.ok(distinct.size >= 7, `Too few distinct translations for "${en}"`)
  }
})

// =========================================================================
// Wave E — E01 + E09: O(N) route-indexed deduplication, exact vs disputed
// match classification, and deterministic 500/1000/2500/5000 scaling
// =========================================================================

test('Wave E (E01 + E09): route-indexed dedupe separates exact vs disputed matches, keeps distinct same-day flights, and runs in strictly O(N) comparisons up to 5,000 rows', () => {
  const ports = {
    JFK: ['NY', '', 'UTC', 40.64, -73.78, '', 'US'],
    IST: ['Istanbul', '', 'UTC', 41.26, 28.74, '', 'TR'],
  }
  const past = { day: '2026-12-31', clock: '20:00', number: 'TK2', from: 'JFK', to: 'IST', minutes: 600, future: false }

  // 1. E01: intra-batch exact duplicate [past, past] never doubles statistics (8,027 km, NOT 16,054)
  const batchDup = dedupeJournalImport([], [past, { ...past, model: 'B77W' }])
  assert.equal(batchDup.added.length, 1)
  assert.equal(batchDup.duplicatesInBatch, 1)
  assert.equal(batchDup.disputed.length, 0)
  assert.equal(totals(batchDup.added, ports).km, totals([past], ports).km)

  // 2. E01: two real flights on the same route & day with different numbers and times are BOTH kept
  const morning = { day: '2027-01-15', from: 'IST', to: 'JFK', clock: '08:30', number: 'TK1', minutes: 600, future: false }
  const evening = { day: '2027-01-15', from: 'IST', to: 'JFK', clock: '19:15', number: 'TK11', minutes: 600, future: false }
  const twoFlights = dedupeJournalImport([], [morning, evening])
  assert.equal(twoFlights.added.length, 2)
  assert.equal(twoFlights.duplicatesTotal, 0)
  assert.equal(twoFlights.disputed.length, 0)

  // 3. E01: disputed matches (same clock different number; same number different clock; blank-clock matching 2 flights)
  const diffNumSameClock = { day: '2027-01-15', from: 'IST', to: 'JFK', clock: '08:30', number: 'TK99', minutes: 600, future: false }
  const sameNumDiffClock = { day: '2027-01-15', from: 'IST', to: 'JFK', clock: '12:00', number: 'TK1', minutes: 600, future: false }
  const ambiguousNoClock = { day: '2027-01-15', from: 'IST', to: 'JFK', clock: '', number: '', minutes: 600, future: false }
  const disp = dedupeJournalImport([morning, evening], [diffNumSameClock, sameNumDiffClock, ambiguousNoClock])
  assert.equal(disp.added.length, 0)
  assert.equal(disp.duplicatesTotal, 0)
  assert.equal(disp.disputed.length, 3)
  assert.equal(disp.disputed[0].candidates.length, 1)
  assert.equal(disp.disputed[2].candidates.length, 2)

  // 4. E09: deterministic O(N) comparison counter across 500, 1000, 2500, 5000 distinct dates (NO flaky ms threshold)
  const makeUniqueRows = n => Array.from({ length: n }, (_, i) => {
    const d = new Date(Date.UTC(2010, 0, 1) + i * 86400000).toISOString().slice(0, 10)
    return { day: d, from: 'JFK', to: 'IST', clock: '20:00', number: 'TK2', minutes: 600, future: false }
  })
  for (const n of [500, 1000, 2500, 5000]) {
    const rows = makeUniqueRows(n)
    let freshChecks = 0
    const freshRes = dedupeJournalImport([], rows, { sameFn: (a, b) => { freshChecks++; return same(a, b) } })
    assert.equal(freshRes.added.length, n)
    assert.equal(freshChecks, 0, `Fresh ${n}-row unique-day import must do 0 pairwise same() checks (got ${freshChecks})`)

    let repeatChecks = 0
    const repRes = dedupeJournalImport(rows, rows, { sameFn: (a, b) => { repeatChecks++; return same(a, b) } })
    assert.equal(repRes.added.length, 0)
    assert.equal(repRes.duplicatesExisting, n)
    assert.equal(repeatChecks, n, `Repeat ${n}-row unique-day import must be O(N) (${n} checks, got ${repeatChecks})`)
  }

  // 5. E09: appendSelectedLegs + commitJournalRows rollback cleanly on 5,000-row logbook
  const big5k = makeUniqueRows(5000)
  const extra1 = { day: '2035-06-01', from: 'JFK', to: 'IST', clock: '20:00', number: 'TK2', minutes: 600, future: false }
  const appended = appendSelectedLegs(big5k, [big5k[0], extra1, extra1])
  assert.equal(appended.length, 5001)

  const mem = makeMemoryStorage({ 'skyobs-history-1': JSON.stringify(big5k.slice(0, 10)) })
  const commitOk = commitJournalRows({ storage: mem, key: 'skyobs-history-1', saved: big5k.slice(0, 10), next: big5k, batch: true })
  assert.equal(commitOk.ok, true)
  assert.equal(JSON.parse(mem.getItem('skyobs-history-1')).length, 5000)
  const undoSnap = JSON.parse(mem.getItem('skyobs-history-1-undo'))
  const rollbackOk = commitJournalRows({ storage: mem, key: 'skyobs-history-1', saved: big5k, next: undoSnap.before, batch: false })
  assert.equal(rollbackOk.ok, true)
  assert.equal(JSON.parse(mem.getItem('skyobs-history-1')).length, 10)

  // 6. All new PR #109 user strings localize cleanly across all 10 languages
  const pr109Pairs = [
    ['Новых однозначных перелётов не найдено. Спорных совпадений (разные номера или время): %1$d — проверьте их вручную.', 'No unambiguous new flights found. Disputed matches (different flight numbers or times): %1$d — review them manually.'],
    ['Пропущено спорных совпадений (разные номера или время): %1$d.', 'Disputed matches skipped (different flight numbers or times): %1$d.'],
  ]
  for (const [ru, en] of pr109Pairs) {
    for (const lang of ALL_10_LOCALES) {
      const val = uiFormat(tr(ru, en, lang), 4)
      assert.ok(val.includes('4') && !val.includes('%1$d'), `Broken placeholder in ${lang}`)
      if (lang !== 'en') assert.notEqual(val, uiFormat(en, 4))
      if (lang !== 'ru') assert.notEqual(val, uiFormat(ru, 4))
    }
  }
})

// =========================================================================
// Wave E — E07 + E08: Archive candidate gating (cancelled excluded,
// diverted/unconfirmed separated) & structured CSV diversion confirmation
// =========================================================================

test('Wave E (E07 + E08): archiveJournalCandidates excludes cancelled and separates unconfirmed/diverted; CSV Diverted To stays structured with explicit destination choice and 10-locale notices', () => {
  const ports = {
    JFK: ['New York', 'JFK', 'America/New_York', 40.64, -73.78, 'KJFK', 'US'],
    IST: ['Istanbul', 'IST', 'Europe/Istanbul', 41.26, 28.74, 'LTFM', 'TR'],
    BEG: ['Belgrade', 'BEG', 'Europe/Belgrade', 44.82, 20.30, 'LYBE', 'RS'],
  }
  const now = Date.UTC(2027, 0, 2, 12, 0)
  const pastDep = Date.UTC(2027, 0, 1, 10, 0)
  const pastArr = Date.UTC(2027, 0, 1, 20, 0)
  const futureDep = Date.UTC(2027, 0, 5, 10, 0)
  const futureArr = Date.UTC(2027, 0, 5, 20, 0)

  // 1. E07: archiveJournalCandidates strictly separates confirmed landed, diverted, unconfirmed past-ETA, and excludes cancelled
  const flights = [
    { from: 'JFK', to: 'IST', number: 'TK2', departure: pastDep, arrival: pastArr, status: 'Приземлился', arr: { actual: true, time: pastArr } },
    { from: 'JFK', to: 'IST', number: 'TK4', departure: pastDep + 3600000, arrival: pastArr + 3600000, status: 'Отменён' },
    { from: 'JFK', to: 'IST', number: 'TK6', departure: pastDep + 7200000, arrival: pastArr + 7200000, status: 'Изменён маршрут', divertedTo: 'BEG' },
    { from: 'JFK', to: 'IST', number: 'TK8', departure: pastDep + 10800000, arrival: pastArr + 10800000, status: 'По расписанию' }, // schedule-only past ETA
    { from: 'JFK', to: 'IST', number: 'TK10', departure: pastDep + 14400000, arrival: pastArr + 14400000, status: 'Приземлился', archivedByEstimate: true },
    { from: 'JFK', to: 'IST', number: 'TK12', departure: futureDep, arrival: futureArr, status: 'Отменён' },
    { from: 'JFK', to: 'IST', number: 'TK14', departure: futureDep + 3600000, arrival: futureArr + 3600000, status: 'По расписанию' },
  ]
  const pastCand = archiveJournalCandidates(flights, [], ports, false, now)
  assert.deepEqual(pastCand.confirmed.map(r => r.number), ['TK2'], 'Only confirmed landed flight belongs in regular archive candidates')
  assert.deepEqual(pastCand.disputed.map(r => [r.number, r.confirmationReason]), [
    ['TK6', 'diverted'],
    ['TK8', 'unconfirmed'],
    ['TK10', 'unconfirmed'],
  ], 'Diverted and unconfirmed/estimate-only flights must be separated for explicit confirmation')
  assert.equal(pastCand.disputed[0].divertedTo, 'BEG')
  assert.equal(pastCand.confirmed.some(r => r.number === 'TK4'), false, 'Cancelled flight must NEVER enter confirmed')
  assert.equal(pastCand.disputed.some(r => r.number === 'TK4'), false, 'Cancelled flight must NEVER enter disputed')

  const futureCand = archiveJournalCandidates(flights, [], ports, true, now)
  assert.deepEqual(futureCand.confirmed.map(r => r.number), ['TK14'], 'Cancelled future flight must be excluded')
  assert.equal(futureCand.disputed.length, 0)

  // 2. E08: CSV Diverted To parses into structured divertedTo WITHOUT polluting user note or silently changing destination
  const csv = [
    'Date,Airline,Flight,From,To,Canceled,Diverted To,Gate Departure (Actual),Gate Arrival (Actual),Notes,Flight Flighty ID',
    '2026-12-31,TK,2,JFK,IST,false,BEG,2026-12-31T20:00,2027-01-01T14:00,Window seat,fl-div-1',
    '2026-12-30,TK,3,JFK,IST,true,,2026-12-30T20:00,,,fl-can-1',
  ].join('\n')
  const parsed = readJournal(csv, ports, '2027-01-02', now)
  assert.equal(parsed.rows.length, 1)
  assert.equal(parsed.skipped, 1)
  const divRow = parsed.rows[0]
  assert.equal(divRow.to, 'IST', 'Must not silently overwrite scheduled destination before explicit user confirmation')
  assert.equal(divRow.divertedTo, 'BEG')
  assert.equal(divRow.note, 'Window seat', 'Must NEVER append raw English "Diverted to BEG" into user note')
  assert.equal(divRow.plannedTo, undefined)

  // Explicit confirmation switches to BEG while preserving plannedTo='IST', and declines cleanly back to 'IST'
  const confirmedDiv = applyDiversionChoice(divRow, true)
  assert.equal(confirmedDiv.to, 'BEG')
  assert.equal(confirmedDiv.plannedTo, 'IST')
  assert.equal(confirmedDiv.divertedTo, 'BEG')
  assert.equal(confirmedDiv.note, 'Window seat')

  const keptScheduled = applyDiversionChoice(confirmedDiv, false)
  assert.equal(keptScheduled.to, 'IST')
  assert.equal(keptScheduled.plannedTo, undefined)
  assert.equal(keptScheduled.divertedTo, 'BEG')

  // CSV round-trip preserves divertedTo, plannedTo, and clean user note
  const roundTripped = readJournal(exportCsv([confirmedDiv]), ports, '2027-01-02', now).rows[0]
  assert.equal(roundTripped.to, 'BEG')
  assert.equal(roundTripped.divertedTo, 'BEG')
  assert.equal(roundTripped.plannedTo, 'IST')
  assert.equal(roundTripped.note, 'Window seat')

  // 3. Localized diversion notices & all PR #110 strings across all 10 languages
  for (const lang of ALL_10_LOCALES) {
    const nConfirmed = formatDiversionNotice(confirmedDiv, lang)
    const nKept = formatDiversionNotice(divRow, lang)
    assert.ok(nConfirmed.includes('BEG') && nConfirmed.includes('IST') && !nConfirmed.includes('%1$s'), `Broken confirmed notice in ${lang}`)
    assert.ok(nKept.includes('BEG') && nKept.includes('IST') && !nKept.includes('%1$s'), `Broken kept notice in ${lang}`)
    if (lang !== 'en') {
      assert.notEqual(nConfirmed, formatDiversionNotice(confirmedDiv, 'en'))
      assert.notEqual(nKept, formatDiversionNotice(divRow, 'en'))
    }
    if (lang !== 'ru') {
      assert.notEqual(nConfirmed, formatDiversionNotice(confirmedDiv, 'ru'))
      assert.notEqual(nKept, formatDiversionNotice(divRow, 'ru'))
    }
  }

  const pr110StaticPairs = [
    ['Требуют подтверждения маршрута', 'Needs route confirmation'],
    ['Уход на запасной', 'Diverted'],
    ['Посадка не подтверждена', 'Landing not confirmed'],
    ['Выбранные рейсы не имеют подтверждённой посадки в аэропорту назначения (или был уход на запасной). Подтвердить маршрут и добавить в статистику?', 'The selected flights do not have a confirmed landing at the destination (or were diverted). Confirm the route and add them to statistics?'],
    ['Подтвердить и добавить', 'Confirm and add'],
    ['Засчитать посадку на запасном %1$s вместо %2$s', 'Count landing at diversion airport %1$s instead of %2$s'],
  ]
  for (const [ru, en] of pr110StaticPairs) {
    for (const lang of ALL_10_LOCALES) {
      const val = uiFormat(tr(ru, en, lang), 'BEG', 'IST')
      assert.ok(val && val.length > 3 && !val.includes('%1$s'), `Broken PR #110 translation for "${en}" in ${lang}`)
      if (lang !== 'en') assert.notEqual(val, uiFormat(en, 'BEG', 'IST'))
      if (lang !== 'ru') assert.notEqual(val, uiFormat(ru, 'BEG', 'IST'))
    }
  }
})
