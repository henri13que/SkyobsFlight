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

test('iOS native bridge defaults to direct transport, builds 10-locale offline reminders, and skips cancelled/demo legs', async () => {
  const { isNativeIos, defaultTransportMode, buildIosReminderPlan } = await import('./ios-bridge.mjs')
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
  ]
  const events = [
    { id: 'ev1', title: 'Hotel Podgorica', status: 'confirmed', cancelUntil: '2027-01-05' },
    { id: 'ev2', title: 'Cancelled Hotel', status: 'cancelled', cancelUntil: '2027-01-05' },
  ]
  const ruPlan = buildIosReminderPlan(flights, events, now, 'ru')
  const enPlan = buildIosReminderPlan(flights, events, now, 'en')
  for (const lang of SUPPORTED_LANGS) {
    const plan = buildIosReminderPlan(flights, events, now, lang)
    assert.equal(plan.length, 3, `expected 2 flight + 1 trip deadline reminders for ${lang}`)
    assert.equal(new Set(plan.map(p => p.id)).size, 3, 'reminder IDs must be unique')
    for (let i = 0; i < plan.length; i++) {
      const item = plan[i]
      assert.ok(item.title && item.body)
      if (lang !== 'ru') assert.notEqual(item.title, ruPlan[i].title, `untranslated RU title in ${lang}`)
      if (lang !== 'ru' && lang !== 'en') assert.notEqual(item.title, enPlan[i].title, `fallback EN title in ${lang}`)
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(!/[а-яё]/i.test(item.title), `unexpected Cyrillic in ${lang}: ${item.title}`)
    }
    const localLabel = tr('Уведомления · локальные iOS', 'Notifications · local iOS', lang)
    assert.ok(localLabel.length > 5)
    if (lang !== 'ru' && lang !== 'en') assert.notEqual(localLabel, 'Notifications · local iOS', `missing iOS label in ${lang}`)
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
