import test from 'node:test'
import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { draw, localPort, mapText } from './routes.mjs'
import { tr, uiFormat, translateText, SUPPORTED_LANGS } from './i18n.mjs'

const webDir = fileURLToPath(new URL('.', import.meta.url))
const rootDir = join(webDir, '..')

function makeMockElement(tag) {
  const attrs = new Map()
  const classes = new Set()
  const el = {
    tagName: tag.toUpperCase(),
    type: '',
    textContent: '',
    title: '',
    children: [],
    parentElement: null,
    style: {},
    width: 660,
    height: 206,
    isConnected: false,
    onclick: null,
    get className() { return [...classes].join(' ') },
    set className(v) {
      classes.clear()
      for (const c of String(v || '').split(/\s+/).filter(Boolean)) classes.add(c)
    },
    classList: {
      add(c) { classes.add(c) },
      remove(c) { classes.delete(c) },
      contains(c) { return classes.has(c) },
      toggle(c) {
        if (classes.has(c)) { classes.delete(c); return false }
        classes.add(c); return true
      },
    },
    setAttribute(k, v) { attrs.set(k, String(v)) },
    getAttribute(k) { return attrs.get(k) ?? null },
    append(...nodes) {
      for (const n of nodes) {
        if (n && typeof n === 'object') n.parentElement = el
        el.children.push(n)
      }
    },
    insertBefore(node, ref) {
      const idx = el.children.indexOf(ref)
      if (node && typeof node === 'object') node.parentElement = el
      if (idx >= 0) el.children.splice(idx, 0, node)
      else el.children.push(node)
    },
    remove() {
      if (!el.parentElement) return
      const idx = el.parentElement.children.indexOf(el)
      if (idx >= 0) el.parentElement.children.splice(idx, 1)
      el.parentElement = null
    },
    querySelectorAll(sel) {
      const cls = sel.startsWith('.') ? sel.slice(1) : null
      const out = []
      const walk = node => {
        for (const ch of node.children || []) {
          if (cls ? ch.classList?.contains(cls) : ch.tagName === sel.toUpperCase()) out.push(ch)
          walk(ch)
        }
      }
      walk(el)
      return out
    },
    getContext() {
      return {
        clearRect() {}, setLineDash() {}, beginPath() {}, moveTo() {}, lineTo() {},
        stroke() {}, arc() {}, fill() {}, fillRect() {}, strokeRect() {},
        fillText() {}, strokeText() {}, measureText(s) { return { width: String(s || '').length * 10 } },
        save() {}, restore() {}, translate() {}, rotate() {},
      }
    },
  }
  return el
}

// =========================================================================
// Ж01 (P2): Route map labels keep IATA visible, interactive expand + a11y
// =========================================================================

test('J01: route map labels keep non-shrinking IATA visible, expose full aria-label/title, expand on click, and localize across all 10 languages', () => {
  const catalog = {
    airports: {
      UUS: ['Yuzhno-Sakhalinsk', 'Yuzhno-Sakhalinsk Khomutovo International Airport', 'Asia/Sakhalin', 46.89, 142.72, 'UHSS', 'RU'],
      JFK: ['New York', 'John F. Kennedy International Airport', 'America/New_York', 40.64, -73.78, 'KJFK', 'US'],
    },
    ru: {
      UUS: ['Южно-Сахалинск', 'Хомутово'],
      JFK: ['Нью-Йорк', 'Кеннеди'],
    },
    lines: [],
  }

  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  try {
    globalThis.document = { createElement: makeMockElement }
    globalThis.window = { matchMedia: () => ({ matches: true }) }

    for (const lang of SUPPORTED_LANGS) {
      const host = makeMockElement('div')
      const canvas = makeMockElement('canvas')
      host.append(canvas)

      const depPort = localPort(catalog, 'UUS', lang)
      const arrPort = localPort(catalog, 'JFK', lang)
      assert.equal(depPort.iata, 'UUS')
      assert.equal(arrPort.iata, 'JFK')

      draw(canvas, depPort, arrPort, [], null, lang)
      const labels = host.querySelectorAll('.routeMapLabel')
      assert.equal(labels.length, 2, `Expected 2 map labels for ${lang}`)

      const [fromLbl, toLbl] = labels
      assert.equal(fromLbl.tagName, 'BUTTON')
      assert.equal(toLbl.tagName, 'BUTTON')
      assert.equal(fromLbl.getAttribute('aria-expanded'), 'false')
      assert.ok(fromLbl.getAttribute('aria-label').includes('UUS'), `aria-label must include IATA UUS in ${lang}`)
      assert.ok(toLbl.getAttribute('aria-label').includes('JFK'), `aria-label must include IATA JFK in ${lang}`)
      assert.equal(fromLbl.title, fromLbl.getAttribute('aria-label'))

      // Dedicated non-shrinking IATA code span
      const fromCode = fromLbl.querySelectorAll('.routeMapLabelCode')[0]
      const toCode = toLbl.querySelectorAll('.routeMapLabelCode')[0]
      assert.equal(fromCode?.textContent, 'UUS')
      assert.equal(toCode?.textContent, 'JFK')

      // Click toggles expanded state and reveals full airport name
      const fromText = fromLbl.querySelectorAll('.routeMapLabelText')[0]
      const collapsedText = fromText.textContent
      fromLbl.onclick()
      assert.equal(fromLbl.getAttribute('aria-expanded'), 'true')
      assert.equal(fromLbl.classList.contains('is-expanded'), true)
      assert.equal(fromText.textContent, fromLbl.title)
      assert.ok(fromText.textContent.includes('UUS'))
      // Second click collapses cleanly
      fromLbl.onclick()
      assert.equal(fromLbl.getAttribute('aria-expanded'), 'false')
      assert.equal(fromText.textContent, collapsedText)

      // G01: Full wrapping route legend below canvas exposes untruncated departure & arrival names for keyboard & screen readers
      const legend = host.querySelectorAll('.routeMapLegend')[0]
      assert.ok(legend, `Expected accessible .routeMapLegend for ${lang}`)
      assert.equal(legend.getAttribute('role'), 'group')
      const legendItems = legend.querySelectorAll('.routeMapLegendItem')
      assert.equal(legendItems.length, 2, `Expected 2 route legend items in ${lang}`)
      const legendTexts = legend.querySelectorAll('.routeMapLegendText').map(n => n.textContent)
      assert.ok(legendTexts[0].includes('UUS'), `Legend departure must include UUS in ${lang}: ${legendTexts[0]}`)
      assert.ok(legendTexts[1].includes('JFK'), `Legend arrival must include JFK in ${lang}: ${legendTexts[1]}`)
      assert.ok(canvas.getAttribute('aria-label').includes('→'), `Canvas aria-label must describe full route in ${lang}`)

      // Positive control: mapText returns localized title, route, departure & arrival in all 10 locales
      const mt = mapText(lang)
      assert.ok(mt.title && mt.route && mt.departure && mt.arrival, `mapText incomplete for ${lang}`)
      if (lang !== 'en') {
        assert.notEqual(mt.title, 'Interactive map', `mapText title untranslated in ${lang}`)
      }
      if (['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
        assert.match(mt.title, /[А-Яа-яЁё]/, `Expected Cyrillic mapText title in ${lang}`)
      } else {
        assert.doesNotMatch(mt.title, /[А-Яа-яЁё]/, `Unexpected Cyrillic mapText title in ${lang}`)
      }
    }
  } finally {
    globalThis.document = prevDoc
    globalThis.window = prevWin
  }

  // Verify CSS preserves non-shrinking IATA and expanded state in Clean/Soft + both themes
  const css = readFileSync(join(webDir, 'style.css'), 'utf8')
  assert.match(css, /\.routeMapLabelCode\{[^}]*flex:0 0 auto/)
  assert.match(css, /\.routeMapLabelText\{[^}]*min-width:0[^}]*text-overflow:ellipsis/)
  assert.match(css, /\.routeMapLabel\.is-expanded\{[^}]*max-width:calc\(100% - 8px\)/)
  assert.match(css, /\.routeMapLabel\{[^}]*var\(--map-label\)/)
  assert.match(css, /\.routeMapLabel\{[^}]*border-radius:var\(--r-chip/)
  assert.match(css, /\.routeMapLegend\{[^}]*flex-wrap:wrap/)
  assert.match(css, /\.routeMapLegendText\{[^}]*white-space:normal;overflow-wrap:anywhere/)

  // Android FlightRoutePreview.kt parity: RouteCity wraps multi-line with TalkBack semantics instead of maxLines = 1
  const androidRoutePreview = readFileSync(join(rootDir, 'app', 'src', 'main', 'java', 'com', 'skyguard', 'flight', 'ui', 'FlightRoutePreview.kt'), 'utf8')
  assert.match(androidRoutePreview, /maxLines\s*=\s*3/)
  assert.match(androidRoutePreview, /softWrap\s*=\s*true/)
  assert.match(androidRoutePreview, /semantics\(mergeDescendants\s*=\s*true\)/)
})

// =========================================================================
// Ж02 (P2): wallet.mjs backup UI & gate change strings localize on 10 locales
// =========================================================================

test('J02: wallet.mjs export/import section and gate change notice have zero bare Russian leaks and localize on all 10 locales', () => {
  const walletSrc = readFileSync(join(webDir, 'wallet.mjs'), 'utf8')
  assert.ok(!walletSrc.includes("el(wbFold, 'summary', 'Экспорт"), 'wbFold summary must use tr(..., lang)')
  assert.ok(!walletSrc.includes("el(wbRow, 'button', 'Экспортировать"), 'wbExp button must use tr(..., lang)')
  assert.ok(!walletSrc.includes('⚠️ Смена выхода: было ${view.gate}'), 'Gate change alert must use uiFormat(tr(...))')

  const pairs = [
    ['Смена выхода: было %1$s → стало %2$s', 'Gate change: was %1$s → now %2$s'],
    ['Экспорт и импорт кошелька (skyobs-wallet.skyobs-wallet)', 'Export & import wallet (skyobs-wallet.skyobs-wallet)'],
    ['Ожидаемый файл: skyobs-wallet.skyobs-wallet (или любой *.skyobs-wallet). Шифруется AES-256-GCM прямо в браузере (талоны, багаж, лаунж-карты, билеты, брони и 6 категорий). Пароль от 12 символов.', 'Expected file: skyobs-wallet.skyobs-wallet (or any *.skyobs-wallet). Encrypted locally with AES-256-GCM (passes, baggage, lounge cards, tickets, bookings and 6 categories). Password of 12+ characters.'],
    ['Экспортировать кошелёк', 'Export wallet'],
    ['Импортировать кошелёк', 'Import wallet'],
    ['Пароль шифрования (от 12 символов)', 'Encryption password (12+ chars)'],
    ['Шифруется AES-256-GCM локально · минимум 12 символов.', 'Encrypted locally with AES-256-GCM · at least 12 characters.'],
  ]
  for (const [ru, en] of pairs) {
    for (const lang of SUPPORTED_LANGS) {
      const val = ru.includes('%1$s') ? uiFormat(tr(ru, en, lang), 'A1', 'B12') : tr(ru, en, lang)
      assert.ok(val && val.length > 4, `Empty translation for ${en} in ${lang}`)
      if (lang !== 'ru' && lang !== 'en') {
        assert.notEqual(val, ru, `Russian leak for ${en} in ${lang}`)
        assert.notEqual(val, en, `English fallback for ${en} in ${lang}`)
      }
      if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) {
        assert.doesNotMatch(val, /[А-Яа-яЁё]/, `Unexpected Cyrillic in ${lang}: ${val}`)
      }
      if (ru.includes('%1$s')) {
        assert.ok(val.includes('A1') && val.includes('B12') && !val.includes('%1$s'), `Broken placeholder in ${lang}: ${val}`)
      }
    }
  }

  // G02: Dynamic translateText('Импортировать кошелёк' / 'Экспортировать кошелёк') never leaks 'Wallet' or 'Wаллет' in BCSM
  for (const lang of ['hr', 'bs', 'sr-Latn', 'cnr-Latn']) {
    for (const srcRu of ['Импортировать кошелёк', 'Экспортировать кошелёк']) {
      const out = translateText(srcRu, lang)
      assert.doesNotMatch(out, /Wallet/i, `Unlocalized Wallet leak in ${lang}: ${out}`)
      assert.match(out, /novčanik/i, `Expected native wallet word in ${lang}: ${out}`)
    }
  }
  for (const lang of ['sr', 'cnr-Cyrl']) {
    for (const srcRu of ['Импортировать кошелёк', 'Экспортировать кошелёк']) {
      const out = translateText(srcRu, lang)
      assert.doesNotMatch(out, /[A-Za-z]|Wаллет/i, `Transliteration leak in ${lang}: ${out}`)
      assert.match(out, /новчаник/i, `Expected Cyrillic wallet word in ${lang}: ${out}`)
    }
  }

  // G03 + G04: Native focusable <button> file triggers (zero hidden-input label.fileBtn) and permanent <label for="..."> on password inputs
  const indexHtml = readFileSync(join(webDir, 'index.html'), 'utf8')
  const tripEventsSrc = readFileSync(join(webDir, 'trip-events.mjs'), 'utf8')
  assert.doesNotMatch(indexHtml, /<label[^>]*class="[^"]*fileBtn/, 'index.html must use native focusable <button> triggers instead of label.fileBtn')
  assert.doesNotMatch(walletSrc, /el\([^,]+,\s*'label',[^)]*fileBtn/, 'wallet.mjs must use makeFileTriggerButton instead of label.fileBtn')
  assert.doesNotMatch(tripEventsSrc, /el\([^,]+,\s*'label',[^)]*fileBtn/, 'trip-events.mjs must use native button instead of label.fileBtn')
  assert.ok(walletSrc.includes("wbPwdLabel.htmlFor = 'walletBackupPass'"), 'wallet.mjs password field must have permanent associated <label>')
  assert.ok(walletSrc.includes("wbPwd.setAttribute('aria-describedby', 'walletBackupPassHint')"), 'wallet.mjs password field must reference hint via aria-describedby')
  assert.match(indexHtml, /<label for="dhWalletPwd"/, 'index.html Data Hub wallet password must have permanent <label>')
  assert.match(indexHtml, /id="dhWalletPwd"[^>]*aria-describedby="dhWalletPwdHint"/, 'index.html Data Hub wallet password must reference hint via aria-describedby')
})

// =========================================================================
// З01 (P2): Reproducible iOS Capacitor build lockfile, npm ci, lproj & versions
// =========================================================================

test('Z01: ios-capacitor has package-lock.json, workflow uses npm ci & verifies InfoPlist.strings, and platform versions are aligned', () => {
  const lockPath = join(rootDir, 'ios-capacitor', 'package-lock.json')
  assert.ok(existsSync(lockPath), 'ios-capacitor/package-lock.json must be committed for reproducible builds')
  const lock = JSON.parse(readFileSync(lockPath, 'utf8'))
  assert.ok(lock.lockfileVersion >= 2, 'Expected npm lockfile v2/v3')
  assert.equal(lock.name, 'skyobs-ios')
  assert.equal(lock.version, '1.0.1')

  const workflow = readFileSync(join(rootDir, '.github', 'workflows', 'ios-testflight.yml'), 'utf8')
  assert.match(workflow, /\bnpm ci\b/, 'ios-testflight.yml must use npm ci instead of npm install')
  assert.doesNotMatch(workflow, /\bnpm install\b/, 'ios-testflight.yml must not run unpinned npm install')
  assert.match(workflow, /NSCameraUsageDescription/, 'ios-testflight.yml must verify NSCameraUsageDescription in archive')
  assert.match(workflow, /NSPhotoLibraryUsageDescription/, 'ios-testflight.yml must verify NSPhotoLibraryUsageDescription in archive')

  const configurePy = readFileSync(join(rootDir, 'ios-capacitor', 'configure-ios.py'), 'utf8')
  for (const loc of ['"en"', '"ru"', '"de"', '"es"', '"hr"', '"bs"', '"sr"', '"sr-Latn"', '"cnr-Latn"', '"cnr-Cyrl"']) {
    assert.ok(configurePy.includes(loc), `Missing iOS lproj locale ${loc} in configure-ios.py`)
  }
  assert.ok(existsSync(join(rootDir, 'ios-capacitor', 'PrivacyInfo.xcprivacy')))

  // H04: Common pre-release CI workflow (.github/workflows/tests.yml) must run i18n audit, ASC validation, prepare-web, and iOS lproj check
  const testsYml = readFileSync(join(rootDir, '.github', 'workflows', 'tests.yml'), 'utf8')
  assert.match(testsYml, /python3 docs\/i18n\/audit\.py/)
  assert.match(testsYml, /python3 ios-capacitor\/sync-asc-metadata\.py --validate-only/)
  assert.match(testsYml, /python3 ios-capacitor\/prepare-web\.py/)
  assert.match(testsYml, /python3 ios-capacitor\/configure-ios\.py --verify-lproj/)

  // Cross-platform version alignment check
  const gradle = readFileSync(join(rootDir, 'app', 'build.gradle.kts'), 'utf8')
  assert.match(gradle, /versionName\s*=\s*"4\.0\.53"/)
  assert.match(gradle, /versionCode\s*=\s*453/)
  const indexHtml = readFileSync(join(webDir, 'index.html'), 'utf8')
  assert.match(indexHtml, /1\.4\.5/)
  const swJs = readFileSync(join(webDir, 'sw.js'), 'utf8')
  assert.match(swJs, /skyobs-shell-v1\.4\.5/)
})
