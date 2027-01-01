import test from 'node:test'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'

const webDir = fileURLToPath(new URL('.', import.meta.url))
const rootDir = join(webDir, '..')

test('PWA manifest is valid and includes standalone iOS icons and shortcuts', () => {
  const manifest = JSON.parse(readFileSync(join(webDir, 'manifest.webmanifest'), 'utf8'))
  assert.equal(manifest.name, 'SkyObs')
  assert.equal(manifest.display, 'standalone')
  assert.equal(manifest.start_url, '/')
  assert.ok(manifest.icons.some(i => i.src === '/icon.svg'))
  assert.ok(manifest.icons.some(i => i.src === '/apple-touch-icon.png' && i.sizes === '180x180'))
  assert.ok(Array.isArray(manifest.shortcuts) && manifest.shortcuts.length >= 3)
})

test('Service Worker sw.js is valid JS and never caches /api/v1/ calls', () => {
  const swPath = join(webDir, 'sw.js')
  const sw = readFileSync(swPath, 'utf8')
  execFileSync(process.execPath, ['--check', swPath])
  assert.match(sw, /pathname\.startsWith\(['"]\/api\/v1\/['"]\)/)
  assert.match(sw, /caches\.open/)
  assert.match(sw, /caches\.keys/)
  assert.match(sw, /index\.html/)
})

test('Capacitor iOS config, opaque 1024x1024 icon, and prepare-web.py produce a clean offline bundle', () => {
  const cap = JSON.parse(readFileSync(join(rootDir, 'ios-capacitor', 'capacitor.config.json'), 'utf8'))
  assert.equal(cap.appId, 'com.skyobs.flight')
  assert.equal(cap.appName, 'SkyObs')
  assert.equal(cap.webDir, '../build/ios-web')
  assert.equal(cap.server?.iosScheme, 'capacitor', 'iOS WKWebView reserves http/https; iosScheme must be capacitor')
  assert.equal(cap.plugins?.CapacitorHttp?.enabled, true, 'CapacitorHttp must be enabled for native iOS URLSession requests')

  // Verify App Store 1024x1024 opaque RGB PNG icon (no alpha channel)
  const icon = readFileSync(join(rootDir, 'ios-capacitor', 'icon-1024.png'))
  assert.deepEqual([...icon.subarray(0, 8)], [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
  const width = icon.readUInt32BE(16)
  const height = icon.readUInt32BE(20)
  const bitDepth = icon[24]
  const colorType = icon[25]
  assert.equal(width, 1024)
  assert.equal(height, 1024)
  assert.equal(bitDepth, 8)
  assert.equal(colorType, 2, 'App Store icon must be opaque RGB without alpha channel')

  const py = process.platform === 'win32' ? 'python' : 'python3'
  const out = execFileSync(py, [join(rootDir, 'ios-capacitor', 'prepare-web.py')], { encoding: 'utf8' })
  assert.match(out, /iOS Capacitor web bundle OK/)
  const indexHtml = readFileSync(join(rootDir, 'build', 'ios-web', 'index.html'), 'utf8')
  assert.match(indexHtml, /data-platform="ios"/)
  assert.match(indexHtml, /<small id="host">iOS<\/small>/)
  assert.ok(existsSync(join(rootDir, 'build', 'ios-web', 'ios-bridge.mjs')))
  assert.ok(existsSync(join(rootDir, 'build', 'ios-web', 'sw.js')))
  assert.ok(!existsSync(join(rootDir, 'build', 'ios-web', 'server.mjs')))
  assert.ok(!existsSync(join(rootDir, 'build', 'ios-web', 'bot.mjs')))
  assert.ok(!existsSync(join(rootDir, 'build', 'ios-web', 'agent-api.mjs')))
})

test('iOS native bridge defaults to direct transport, builds 10-locale offline reminders from real TripEvents & backups, and skips cancelled/demo/airborne legs', async () => {
  const { isNativeIos, defaultTransportMode, buildIosReminderPlan } = await import('./ios-bridge.mjs')
  const { sanitizeTripEvent } = await import('./trip-events.mjs')
  const { encodeWalletBackup, decodeWalletBackup } = await import('./skyobs-backup.mjs')
  const { SUPPORTED_LANGS, tr } = await import('./i18n.mjs')

  const iosDoc = { documentElement: { dataset: { platform: 'ios' } } }
  const webDoc = { documentElement: { dataset: {} } }
  assert.equal(isNativeIos(iosDoc, {}), true)
  assert.equal(isNativeIos(webDoc, {}), false)
  assert.equal(defaultTransportMode(iosDoc, {}), 'direct')
  assert.equal(defaultTransportMode(webDoc, {}), 'gateway')

  const now = Date.UTC(2027, 0, 1, 10, 0)
  const flights = [
    { number: 'JU664', from: 'BEG', to: 'TGD', departure: now + 6 * 3600000, status: 'По расписанию', gate: 'A4' },
    { number: 'TK414', from: 'VKO', to: 'IST', departure: now + 8 * 3600000, status: 'Отменён' },
    { number: 'SU2404', from: 'SVO', to: 'FCO', departure: now + 7 * 3600000, demo: true, status: 'По расписанию' },
    { number: 'LH1407', from: 'BEG', to: 'FRA', departure: now + 5 * 3600000, status: 'В полёте', airborne: true },
    { number: 'AF188', from: 'CDG', to: 'HKG', departure: now + 4 * 3600000, status: 'Вылетел' },
    { number: 'OS728', from: 'TGD', to: 'VIE', departure: now + 4 * 3600000, status: 'Ушёл на запасной' },
    { number: 'BA890', from: 'LHR', to: 'SOF', departure: now + 4 * 3600000, status: 'Посадка' },
  ]
  // Build real sanitized TripEvent records via production sanitizeTripEvent()
  const rawEvents = [
    sanitizeTripEvent({ id: 'ev1', kind: 'hotel', title: 'Hotel Podgorica', startDate: '2027-01-06', bookingStatus: 'confirmed', freeCancelUntil: '2027-01-05' }),
    sanitizeTripEvent({ id: 'ev2', kind: 'hotel', title: 'Paid Refundable Stay', startDate: '2027-01-08', bookingStatus: 'paid', freeCancelUntil: '2027-01-07T18:30:00Z' }),
    sanitizeTripEvent({ id: 'ev3', kind: 'car', title: 'Pay Later Rental', startDate: '2027-01-09', bookingStatus: 'pay_later', freeCancelUntil: '2027-01-08 14:00' }),
    sanitizeTripEvent({ id: 'ev4', kind: 'hotel', title: 'Cancelled Hotel', startDate: '2027-01-06', bookingStatus: 'cancelled', freeCancelUntil: '2027-01-05' }),
    sanitizeTripEvent({ id: 'ev5', kind: 'hotel', title: 'Refunded Hotel', startDate: '2027-01-06', bookingStatus: 'refunded', freeCancelUntil: '2027-01-05' }),
    sanitizeTripEvent({ id: 'ev6', kind: 'hotel', title: 'Bad Date Hotel', startDate: '2027-01-06', bookingStatus: 'confirmed', freeCancelUntil: '2027-02-30' }),
  ].filter(Boolean)

  // Verify round-trip through real encrypted .skyobs-wallet backup serialization
  const pass = 'StrongPassphrase123!'
  const packed = await encodeWalletBackup({ baggageItems: [], loungeCards: [], travelWalletItems: [], boardingPasses: [], tripEvents: rawEvents }, pass)
  const decoded = await decodeWalletBackup(packed, pass)
  const importedEvents = decoded.tripEvents.map(sanitizeTripEvent).filter(Boolean)

  const ruPlan = buildIosReminderPlan(flights, importedEvents, now, 'ru')
  const enPlan = buildIosReminderPlan(flights, importedEvents, now, 'en')
  for (const lang of SUPPORTED_LANGS) {
    const plan = buildIosReminderPlan(flights, importedEvents, now, lang)
    assert.equal(plan.length, 5, `expected 2 flight + 3 booking cancel reminders (confirmed, paid, pay_later) for ${lang}, got ${plan.length}`)
    assert.equal(new Set(plan.map(p => p.id)).size, 5, 'reminder IDs must be unique')
    for (let i = 1; i < plan.length; i++) {
      assert.ok(plan[i - 1].schedule.at.getTime() <= plan[i].schedule.at.getTime(), `queue must be sorted ascending for ${lang}`)
    }
    // Check explicit UTC timestamp (2027-01-07T18:30:00Z - 24h = 2027-01-06T18:30:00Z)
    const paidItem = plan.find(p => p.body.includes('Paid Refundable Stay'))
    assert.ok(paidItem, `missing paid booking reminder in ${lang}`)
    assert.equal(paidItem.schedule.at.getTime(), Date.UTC(2027, 0, 6, 18, 30, 0))
    for (let i = 0; i < plan.length; i++) {
      const item = plan[i]
      assert.ok(item.title && item.body)
      if (lang !== 'ru') assert.notEqual(item.title, ruPlan[i].title, `untranslated RU title in ${lang}: ${item.title}`)
      if (lang !== 'ru' && lang !== 'en') assert.notEqual(item.title, enPlan[i].title, `fallback EN title in ${lang}: ${item.title}`)
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(!/[а-яё]/i.test(item.title), `unexpected Cyrillic in ${lang}: ${item.title}`)
      if (['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(/[а-яёјљњћђџ]/i.test(item.title), `expected Cyrillic in ${lang}: ${item.title}`)
    }
    const localLabel = tr('Уведомления · локальные iOS', 'Notifications · local iOS', lang)
    assert.ok(localLabel.length > 5)
    if (lang !== 'ru' && lang !== 'en') assert.notEqual(localLabel, 'Notifications · local iOS', `missing iOS label in ${lang}`)
  }
})

test('iOS reminder queue sorts chronologically, deduplicates, scales safely (0..12000 legs), respects estimated departure & mixes bookings', async () => {
  const { buildIosReminderPlan } = await import('./ios-bridge.mjs')
  const { sanitizeTripEvent } = await import('./trip-events.mjs')
  const now = Date.UTC(2027, 0, 1, 8, 0)

  // 0 flights
  assert.equal(buildIosReminderPlan([], [], now, 'en').length, 0)

  // 1 flight with rescheduled dep.time (+2h delay) -> reminders shift by +2h
  const delayed = {
    number: 'JU664', from: 'BEG', to: 'TGD',
    departure: now + 5 * 3600000,
    dep: { time: now + 7 * 3600000, actual: false },
    status: 'Задержан',
  }
  const onePlan = buildIosReminderPlan([delayed, { ...delayed, number: 'JU 664' }], [], now, 'en')
  assert.equal(onePlan.length, 2, 'duplicate canonical flights must be deduplicated')
  assert.equal(onePlan[0].schedule.at.getTime(), now + 4 * 3600000, '3h reminder must use revised dep.time')
  assert.equal(onePlan[1].schedule.at.getTime(), now + 7 * 3600000 - 45 * 60000, '45m reminder must use revised dep.time')

  // Reverse chronological order: 25 flights -> 50 possible -> top 48 nearest MUST include flight #0!
  const makeReverseFlights = count => Array.from({ length: count }, (_, idx) => {
    const legIndex = count - 1 - idx
    return {
      number: `TK${100 + legIndex}`,
      from: 'IST',
      to: 'BEG',
      departure: now + (5 + legIndex * 3) * 3600000,
      status: 'По расписанию',
    }
  })

  for (const count of [24, 25, 50, 100]) {
    const plan = buildIosReminderPlan(makeReverseFlights(count), [], now, 'en')
    const expected = Math.min(48, count * 2)
    assert.equal(plan.length, expected, `expected ${expected} reminders for ${count} flights`)
    assert.ok(plan[0].title.includes('TK100'), `nearest flight TK100 must be prioritized first for count=${count}`)
    assert.ok(plan[1].title.includes('TK100'), `nearest flight TK100 must get both reminders for count=${count}`)
    for (let i = 1; i < plan.length; i++) {
      assert.ok(plan[i - 1].schedule.at.getTime() <= plan[i].schedule.at.getTime())
    }
  }

  // Huge import (> 10,000 flights -> > 20,000 candidates, exceeding 9999 ID range): must NOT infinite-loop!
  const hugeFlights = Array.from({ length: 12000 }, (_, i) => ({
    number: `AA${1 + (i % 9000)}`,
    from: 'JFK',
    to: 'LAX',
    departure: now + (4 + (i % 650)) * 3600000 + i * 1000,
    status: 'On schedule',
  }))
  const hugePlan = buildIosReminderPlan(hugeFlights, [], now, 'en')
  assert.equal(hugePlan.length, 48)
  assert.equal(new Set(hugePlan.map(x => x.id)).size, 48)
  assert.ok(hugePlan.every(x => x.id >= 10000 && x.id <= 19999))

  // Mixed queue: booking cancel deadline tomorrow beats distant flights
  const farFlights = makeReverseFlights(30).map((f, i) => ({ ...f, departure: now + (72 + i * 4) * 3600000 }))
  const urgentBooking = sanitizeTripEvent({
    id: 'bk-urgent', kind: 'hotel', title: 'Urgent Hotel',
    startDate: '2027-01-04', bookingStatus: 'confirmed', freeCancelUntil: '2027-01-02T20:00:00Z',
  })
  const mixed = buildIosReminderPlan(farFlights, [urgentBooking], now, 'en')
  assert.equal(mixed.length, 48)
  assert.ok(mixed[0].body.includes('Urgent Hotel'), 'nearest booking deadline must outrank later flights')
})

test('syncIosReminders serializes concurrent calls, preserves foreign notifications, respects permission policy and settings toggle', async () => {
  const { syncIosReminders, setIosRemindersEnabled, getIosRemindersEnabled } = await import('./ios-bridge.mjs')
  const { sanitizeTripEvent } = await import('./trip-events.mjs')
  const now = Date.UTC(2027, 0, 1, 10, 0)
  const mem = new Map()
  const localStorage = {
    getItem: k => mem.has(k) ? mem.get(k) : null,
    setItem: (k, v) => mem.set(k, String(v)),
    removeItem: k => mem.delete(k),
  }
  const scheduledBatches = []
  const cancelledIds = []
  let permissionState = 'prompt'
  let requestCalls = 0
  let activePending = [{ id: 42, title: 'Other feature' }, { id: 12345, title: 'Old SkyObs reminder' }]
  let slowFirst = true

  const win = {
    localStorage,
    Capacitor: {
      isNativePlatform: () => true,
      Plugins: {
        LocalNotifications: {
          checkPermissions: async () => ({ display: permissionState }),
          requestPermissions: async () => { requestCalls++; permissionState = 'granted'; return { display: permissionState } },
          getPending: async () => {
            if (slowFirst) { slowFirst = false; await new Promise(r => setTimeout(r, 40)) }
            return { notifications: [...activePending] }
          },
          cancel: async ({ notifications }) => {
            const ids = new Set(notifications.map(n => n.id))
            cancelledIds.push(...ids)
            activePending = activePending.filter(n => !ids.has(n.id))
          },
          schedule: async ({ notifications }) => {
            scheduledBatches.push(notifications)
            activePending.push(...notifications)
          },
        },
      },
    },
  }
  const origDoc = globalThis.document
  globalThis.document = { documentElement: { dataset: { platform: 'ios' } } }
  try {
    const legA = { number: 'JU664', from: 'BEG', to: 'TGD', departure: now + 6 * 3600000, status: 'По расписанию' }
    const legB = { number: 'TK414', from: 'VKO', to: 'IST', departure: now + 8 * 3600000, status: 'По расписанию' }

    // 1. Passive sync (default requestPermission=false) must NOT pop surprise OS prompt when permission is 'prompt'
    const passiveCount = await syncIosReminders([legA], [], 'en', now, win)
    assert.equal(passiveCount, 0)
    assert.equal(requestCalls, 0, 'passive sync must not unexpectedly call requestPermissions()')

    // 2. User-initiated sync (requestPermission=true) requests once and schedules cleanly while preserving ID 42
    slowFirst = false
    const grantedCount = await syncIosReminders([legA], [], 'en', now, win, { requestPermission: true })
    assert.equal(grantedCount, 2)
    assert.equal(requestCalls, 1)
    assert.ok(activePending.some(n => n.id === 42), 'foreign notification ID 42 must never be cancelled')
    assert.ok(!activePending.some(n => n.id === 12345), 'old SkyObs reminder ID 12345 must be cancelled')

    // 3. Concurrent overlapping calls: slow call #1 (legA) vs newer call #2 (legB + booking) -> final pending MUST reflect call #2 only!
    slowFirst = true
    const ev = sanitizeTripEvent({ id: 'ev-new', kind: 'hotel', title: 'Hotel Budva', startDate: '2027-01-05', bookingStatus: 'confirmed', freeCancelUntil: '2027-01-03T15:00:00Z' })
    const [r1, r2] = await Promise.all([
      syncIosReminders([legA], [], 'en', now, win),
      syncIosReminders([legB], [ev], 'en', now, win),
    ])
    assert.equal(r2, 3)
    const skyobsPending = activePending.filter(n => n.id >= 10000 && n.id <= 19999)
    assert.equal(skyobsPending.length, 3, 'concurrent calls must leave exact latest queue without stale overlap')
    assert.ok(skyobsPending.every(n => !n.title.includes('JU664')), 'stale legA must not overwrite newer legB')
    assert.ok(skyobsPending.some(n => n.title.includes('TK414')))
    assert.ok(skyobsPending.some(n => n.body.includes('Hotel Budva')))

    // 4. Updating freeCancelUntil replaces old booking reminder; clearing removes it; disabling cancels all SkyObs reminders
    const evMoved = sanitizeTripEvent({ ...ev, freeCancelUntil: '2027-01-06T12:00:00Z' })
    const movedCount = await syncIosReminders([legB], [evMoved], 'en', now, win)
    assert.equal(movedCount, 3)
    const movedBooking = activePending.find(n => n.body?.includes('Hotel Budva'))
    assert.equal(movedBooking.schedule.at.getTime(), Date.UTC(2027, 0, 5, 12, 0, 0), 'moved deadline must reschedule cleanly')
    const evCleared = sanitizeTripEvent({ ...ev, freeCancelUntil: null })
    const clearedCount = await syncIosReminders([legB], [evCleared], 'en', now, win)
    assert.equal(clearedCount, 2)
    assert.ok(!activePending.some(n => n.body?.includes('Hotel Budva')), 'cleared freeCancelUntil must leave zero booking notifications')

    setIosRemindersEnabled(false, localStorage)
    assert.equal(getIosRemindersEnabled(localStorage), false)
    const offCount = await syncIosReminders([legB], [ev], 'en', now, win, { requestPermission: true })
    assert.equal(offCount, 0)
    assert.equal(activePending.filter(n => n.id >= 10000 && n.id <= 19999).length, 0)
    assert.ok(activePending.some(n => n.id === 42), 'foreign ID 42 still preserved when reminders turned off')

    // 5. Re-enabling after permission denied then granted on resume
    setIosRemindersEnabled(true, localStorage)
    permissionState = 'denied'
    const deniedCount = await syncIosReminders([legB], [], 'en', now, win, { requestPermission: true })
    assert.equal(deniedCount, 0)
    assert.equal(requestCalls, 1, 'must not spam requestPermissions when OS permission is denied')
    permissionState = 'granted'
    const resumedCount = await syncIosReminders([legB], [], 'en', now, win)
    assert.equal(resumedCount, 2, 'resume sync must reschedule once user enables permission in iOS Settings')
  } finally {
    globalThis.document = origDoc
  }
})

test('trip event mutations dispatch resync event and all 10 locales translate iOS reminder settings strings', async () => {
  const { saveTripEvents, upsertTripEvent, removeTripEvent, mergeTripEventsFromBackup, parseTripCancelDeadline } = await import('./trip-events.mjs')
  const { SUPPORTED_LANGS, tr } = await import('./i18n.mjs')

  // Verify timezone offsets & malformed deadlines
  const plus2 = parseTripCancelDeadline('2027-01-05T18:00:00+02:00')
  assert.equal(plus2.deadlineMs, Date.UTC(2027, 0, 5, 16, 0, 0))
  assert.equal(plus2.reminderAt, Date.UTC(2027, 0, 4, 16, 0, 0))
  const minus5 = parseTripCancelDeadline('2027-01-05T18:00:00-05:00')
  assert.equal(minus5.deadlineMs, Date.UTC(2027, 0, 5, 23, 0, 0))
  assert.equal(minus5.reminderAt, Date.UTC(2027, 0, 4, 23, 0, 0))
  assert.equal(parseTripCancelDeadline('2027-01-05T25:99'), null)
  assert.equal(parseTripCancelDeadline('2027-02-30'), null)

  // Verify save/upsert/remove/merge dispatch 'skyobs-trip-events-changed'
  const origWin = globalThis.window
  const origLs = globalThis.localStorage
  const mem = new Map()
  let dispatched = 0
  globalThis.localStorage = {
    getItem: k => mem.has(k) ? mem.get(k) : null,
    setItem: (k, v) => mem.set(k, String(v)),
    removeItem: k => mem.delete(k),
  }
  globalThis.window = {
    dispatchEvent: ev => { if (ev?.type === 'skyobs-trip-events-changed') dispatched++ },
  }
  try {
    upsertTripEvent({ id: 'e1', kind: 'hotel', title: 'Hotel A', startDate: '2027-02-01', bookingStatus: 'confirmed', freeCancelUntil: '2027-01-29' })
    upsertTripEvent({ id: 'e1', kind: 'hotel', title: 'Hotel A', startDate: '2027-02-01', bookingStatus: 'cancelled', freeCancelUntil: '2027-01-29' })
    mergeTripEventsFromBackup([{ id: 'e2', kind: 'train', title: 'Train B', startDate: '2027-02-02', bookingStatus: 'paid', freeCancelUntil: '2027-01-30' }])
    removeTripEvent('e1')
    saveTripEvents([])
    assert.equal(dispatched, 5, 'every booking add/edit/cancel/import/delete must dispatch resync event')
  } finally {
    globalThis.window = origWin
    globalThis.localStorage = origLs
  }

  // Verify all 10 locales render non-fallback iOS reminder settings strings in expected script
  const pairs = [
    ['Напоминания о рейсах и отмене броней (iOS)', 'Flight & booking cancellation reminders (iOS)'],
    ['Локальные офлайн-напоминания за 3 ч и 45 мин до вылета и за сутки до конца бесплатной отмены.', 'Local offline reminders 3h and 45m before departure and 24h before free cancellation ends.'],
    ['Локальные офлайн-напоминания отключены.', 'Local offline reminders are turned off.'],
    ['Разрешение на уведомления отключено в настройках iOS.', 'Notification permission is disabled in iOS Settings.'],
  ]
  for (const [ru, en] of pairs) {
    for (const lang of SUPPORTED_LANGS) {
      const out = tr(ru, en, lang)
      assert.ok(out && out.length > 5)
      if (lang !== 'ru') assert.notEqual(out, ru, `untranslated RU in ${lang}: ${out}`)
      if (lang !== 'ru' && lang !== 'en') assert.notEqual(out, en, `fallback EN in ${lang}: ${out}`)
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(!/[а-яё]/i.test(out), `unexpected Cyrillic in ${lang}: ${out}`)
      if (['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(/[а-яёјљњћђџ]/i.test(out), `expected Cyrillic in ${lang}: ${out}`)
    }
  }
})

test('configure-ios.py patches mock Xcode project, Info.plist, AppIcon and ExportOptions cleanly', () => {
  const py = process.platform === 'win32' ? 'python' : 'python3'
  const tmp = mkdtempSync(join(tmpdir(), 'skyobs-ios-test-'))
  try {
    const appDir = join(tmp, 'ios', 'App', 'App')
    const projDir = join(tmp, 'ios', 'App', 'App.xcodeproj')
    mkdirSync(appDir, { recursive: true })
    mkdirSync(projDir, { recursive: true })
    writeFileSync(join(tmp, 'icon-1024.png'), readFileSync(join(rootDir, 'ios-capacitor', 'icon-1024.png')))
    writeFileSync(
      join(appDir, 'Info.plist'),
      '<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0"><dict><key>CFBundleDisplayName</key><string>App</string></dict></plist>',
    )
    writeFileSync(
      join(projDir, 'project.pbxproj'),
      'PRODUCT_BUNDLE_IDENTIFIER = com.example.app;\nMARKETING_VERSION = 0.1;\nCURRENT_PROJECT_VERSION = 1;\nIPHONEOS_DEPLOYMENT_TARGET = 13.0;\n',
    )
    execFileSync(py, [
      join(rootDir, 'ios-capacitor', 'configure-ios.py'),
      '--ios-dir', tmp,
      '--team-id', 'A1B2C3D4E5',
      '--version', '1.0.0',
      '--build', '42',
      '--upload', 'true',
    ], { encoding: 'utf8' })

    const pbx = readFileSync(join(projDir, 'project.pbxproj'), 'utf8')
    assert.match(pbx, /PRODUCT_BUNDLE_IDENTIFIER = com\.skyobs\.flight;/)
    assert.match(pbx, /DEVELOPMENT_TEAM = A1B2C3D4E5;/)
    assert.match(pbx, /CODE_SIGN_STYLE = Automatic;/)
    assert.match(pbx, /IPHONEOS_DEPLOYMENT_TARGET = 15\.0;/)
    assert.match(pbx, /MARKETING_VERSION = 1\.0\.0;/)
    assert.match(pbx, /CURRENT_PROJECT_VERSION = 42;/)

    const plist = readFileSync(join(appDir, 'Info.plist'), 'utf8')
    assert.match(plist, /<key>ITSAppUsesNonExemptEncryption<\/key>\s*<false\/>/)
    assert.match(plist, /<key>CFBundleDevelopmentRegion<\/key>\s*<string>en<\/string>/)
    assert.match(plist, /<key>CFBundleLocalizations<\/key>/)
    assert.match(plist, /<string>ru<\/string>/)
    assert.match(plist, /<string>hr<\/string>/)
    assert.match(plist, /<key>NSCameraUsageDescription<\/key>/)
    assert.match(plist, /<key>CFBundleShortVersionString<\/key>\s*<string>1\.0\.0<\/string>/)

    for (const loc of ['en', 'ru', 'de', 'es', 'hr', 'bs', 'sr', 'sr-Latn']) {
      const stringsPath = join(tmp, 'lproj', `${loc}.lproj`, 'InfoPlist.strings')
      assert.ok(existsSync(stringsPath), `missing localized InfoPlist.strings for ${loc}`)
      const content = readFileSync(stringsPath, 'utf8')
      assert.match(content, /"NSCameraUsageDescription"/)
      assert.match(content, /"NSPhotoLibraryUsageDescription"/)
    }

    const exp = readFileSync(join(tmp, 'ExportOptions.plist'), 'utf8')
    assert.match(exp, /<string>app-store-connect<\/string>/)
    assert.match(exp, /<string>upload<\/string>/)
    assert.match(exp, /<string>A1B2C3D4E5<\/string>/)

    assert.ok(existsSync(join(appDir, 'Assets.xcassets', 'AppIcon.appiconset', 'AppIcon-512@2x.png')))
  } finally {
    rmSync(tmp, { recursive: true, force: true })
  }

  // Verify GitHub Actions workflows reference secrets cleanly and clean up .p8
  const wf = readFileSync(join(rootDir, '.github', 'workflows', 'ios-testflight.yml'), 'utf8')
  for (const secret of ['APPLE_TEAM_ID', 'ASC_KEY_ID', 'ASC_ISSUER_ID', 'ASC_KEY_P8']) {
    assert.match(wf, new RegExp(`secrets\\.${secret}`), `workflow missing secret ${secret}`)
  }
  assert.match(wf, /default:\s*'macos-26'/)
  assert.match(wf, /runs-on:\s*\$\{\{\s*inputs\.runner \|\| 'macos-26'\s*\}\}/)
  assert.match(wf, /xcodebuild -version/)
  assert.match(wf, /CODE_SIGNING_ALLOWED=NO/)
  assert.match(wf, /cp -R ios-capacitor\/lproj\/\*\.lproj/)
  assert.match(wf, /if:\s*always\(\)/)
  assert.match(wf, /rm -rf "\$RUNNER_TEMP\/asc"/)

  const ascWf = readFileSync(join(rootDir, '.github', 'workflows', 'ios-asc-metadata.yml'), 'utf8')
  for (const secret of ['ASC_KEY_ID', 'ASC_ISSUER_ID', 'ASC_KEY_P8']) {
    assert.match(ascWf, new RegExp(`secrets\\.${secret}`), `ASC workflow missing secret ${secret}`)
  }
  assert.match(ascWf, /if:\s*always\(\)/)
  assert.match(ascWf, /rm -rf "\$RUNNER_TEMP\/asc"/)

  // Validate App Store Connect metadata limits offline (all 5 storefront locales)
  const ascOut = execFileSync(py, [join(rootDir, 'ios-capacitor', 'sync-asc-metadata.py'), '--validate-only'], { encoding: 'utf8' })
  assert.match(ascOut, /ASC metadata validation OK: 5 locales/)

  // Privacy policy bundled for skyobs.fly/privacy.html must cover iOS as well as Android
  const privacy = readFileSync(join(rootDir, 'docs', 'play', 'privacy.html'), 'utf8')
  assert.match(privacy, /Android и iOS \(com\.skyobs\.flight\)/)
  assert.match(privacy, /Android and iOS app \(com\.skyobs\.flight\)/)
})

test('iOS first-launch language detection defaults to English and maps all 10 supported device locales', async () => {
  const { detectSystemLang } = await import('./i18n.mjs')
  assert.equal(detectSystemLang('en-US'), 'en')
  assert.equal(detectSystemLang('fr-FR'), 'en')
  assert.equal(detectSystemLang(''), 'en')
  assert.equal(detectSystemLang('ru-RU'), 'ru')
  assert.equal(detectSystemLang('de-DE'), 'de')
  assert.equal(detectSystemLang('es-ES'), 'es')
  assert.equal(detectSystemLang('hr-HR'), 'hr')
  assert.equal(detectSystemLang('bs-BA'), 'bs')
  assert.equal(detectSystemLang('sr-RS'), 'sr')
  assert.equal(detectSystemLang('sr-Latn-RS'), 'sr-Latn')
  assert.equal(detectSystemLang('cnr-ME'), 'cnr-Latn')
  assert.equal(detectSystemLang('cnr-Cyrl-ME'), 'cnr-Cyrl')
})
