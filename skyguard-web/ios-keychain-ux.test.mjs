import test from 'node:test'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'

import { STORAGE_KEYS, IOS_MIRROR_KEYS, downloadOrShareFile } from './storage-io.mjs'
import {
  hasIosKeychain,
  getIosKeychainCache,
  migrateIosKeysToKeychain,
  flushIosKeychainWrites,
  initIosNative,
} from './ios-bridge.mjs'
import { readLocalKeys, saveLocalKey, removeLocalKey } from './sources.mjs'
import { encodeApiKeys, decodeApiKeys } from './skyobs-backup.mjs'
import { SUPPORTED_LANGS, tr } from './i18n.mjs'

const webDir = fileURLToPath(new URL('.', import.meta.url))
const rootDir = join(webDir, '..')

function makeStorage(initial = {}) {
  const map = new Map(Object.entries(initial))
  return {
    _map: map,
    getItem(k) { return map.has(k) ? map.get(k) : null },
    setItem(k, v) { map.set(String(k), String(v)) },
    removeItem(k) { map.delete(String(k)) },
    clear() { map.clear() },
  }
}

function makeIosKeychainEnv({ lsInitial = {}, prefsInitial = {}, kcInitial = {}, failSet = false, corruptReadBack = false } = {}) {
  const ls = makeStorage(lsInitial)
  const prefsMap = new Map(Object.entries(prefsInitial))
  const kcMap = new Map(Object.entries(kcInitial))
  const fsFiles = new Map()
  const shared = []

  const doc = { documentElement: { dataset: { platform: 'ios' } } }
  const win = {
    localStorage: ls,
    dispatchEvent() {},
    Capacitor: {
      isNativePlatform: () => true,
      Plugins: {
        Preferences: {
          get: async ({ key }) => ({ value: prefsMap.has(key) ? prefsMap.get(key) : null }),
          set: async ({ key, value }) => { prefsMap.set(key, String(value)) },
          remove: async ({ key }) => { prefsMap.delete(key) },
        },
        SkyObsKeychain: {
          get: async ({ key }) => {
            if (corruptReadBack && kcMap.has(key)) return { value: '{"corrupted":true}' }
            return { value: kcMap.has(key) ? kcMap.get(key) : null }
          },
          set: async ({ key, value }) => {
            if (failSet) throw new Error('KEYCHAIN_WRITE_ERROR')
            kcMap.set(key, String(value))
            return { ok: true }
          },
          remove: async ({ key }) => {
            kcMap.delete(key)
            return { ok: true }
          },
        },
        Filesystem: {
          writeFile: async ({ path, data, directory }) => { fsFiles.set(`${directory}:${path}`, data) },
          getUri: async ({ path, directory }) => ({ uri: `file:///var/mobile/Caches/${path}` }),
        },
        Share: {
          share: async payload => { shared.push(payload) },
        },
      },
    },
  }
  return { doc, win, ls, prefsMap, kcMap, fsFiles, shared }
}

test('API_KEYS is strictly excluded from plaintext IOS_MIRROR_KEYS', () => {
  assert.equal(IOS_MIRROR_KEYS.includes(STORAGE_KEYS.API_KEYS), false, 'API keys must never mirror into plaintext Preferences')
  assert.equal(STORAGE_KEYS.API_KEYS, 'skyobs_keys_v1')
})

test('iOS Keychain migrates legacy plaintext keys safely, scrubs after verified read-back, handles save/replace/delete-last/relaunch & .skyobs-keys', async () => {
  const prevDoc = globalThis.document
  const prevWin = globalThis.window
  const prevLs = globalThis.localStorage
  try {
    // 1. Upgrade from Build #6: legacy keys exist in BOTH localStorage and Preferences
    const legacyLs = JSON.stringify({ oag: { key: 'oag_legacy_1234567890', mode: 'gateway' } })
    const legacyPrefs = JSON.stringify({ skylink: { key: 'sk_legacy_1234567890ab', mode: 'gateway' } })
    const env = makeIosKeychainEnv({
      lsInitial: { [STORAGE_KEYS.API_KEYS]: legacyLs },
      prefsInitial: { [STORAGE_KEYS.API_KEYS]: legacyPrefs },
    })
    globalThis.document = env.doc
    globalThis.window = env.win
    globalThis.localStorage = env.ls

    assert.equal(hasIosKeychain(env.doc, env.win), true)
    const mig = await migrateIosKeysToKeychain(env.doc, env.win)
    assert.equal(mig.active, true)
    assert.equal(mig.migrated, true)
    assert.equal(mig.verified, true)
    assert.equal(mig.keys.oag.key, 'oag_legacy_1234567890')
    assert.equal(mig.keys.oag.mode, 'direct')
    assert.equal(mig.keys.skylink.key, 'sk_legacy_1234567890ab')
    assert.equal(mig.keys.skylink.mode, 'direct')

    // Zero plaintext copies remain in localStorage or Preferences after verified migration!
    assert.equal(env.ls.getItem(STORAGE_KEYS.API_KEYS), null, 'localStorage plaintext must be scrubbed after Keychain verify')
    assert.equal(env.prefsMap.has(STORAGE_KEYS.API_KEYS), false, 'Preferences plaintext must be scrubbed after Keychain verify')
    assert.ok(env.kcMap.has(STORAGE_KEYS.API_KEYS), 'Keychain must hold migrated keys')

    // 2. Save new key & replace existing key via sources.mjs -> Keychain only, zero plaintext leak
    assert.equal(saveLocalKey('variflight_mcp', 'vf_usr_1234567890abcdef', 'gateway'), true)
    assert.equal(saveLocalKey('oag', 'oag_updated_0987654321', 'gateway'), true)
    await flushIosKeychainWrites(env.win)
    assert.equal(env.ls.getItem(STORAGE_KEYS.API_KEYS), null)
    assert.equal(env.prefsMap.has(STORAGE_KEYS.API_KEYS), false)
    const current = readLocalKeys()
    assert.equal(current.oag.key, 'oag_updated_0987654321')
    assert.equal(current.oag.mode, 'direct')
    assert.equal(current.variflight_mcp.key, 'vf_usr_1234567890abcdef')

    // 3. .skyobs-keys encrypted export/import round-trip compatibility
    const enc = await encodeApiKeys(current, 'StrongKeyPass2027!')
    const dec = await decodeApiKeys(enc, 'StrongKeyPass2027!')
    assert.equal(dec.oag.key, 'oag_updated_0987654321')
    assert.equal(dec.variflight_mcp.key, 'vf_usr_1234567890abcdef')

    // 4. Cold relaunch (fresh window + empty localStorage, same Keychain store) -> restores all keys cleanly!
    const relaunch = makeIosKeychainEnv({ kcInitial: Object.fromEntries(env.kcMap) })
    globalThis.document = relaunch.doc
    globalThis.window = relaunch.win
    globalThis.localStorage = relaunch.ls
    let loadedKeys = null
    await initIosNative({ onKeysLoaded: k => { loadedKeys = k } }, relaunch.doc, relaunch.win)
    assert.ok(loadedKeys, 'initIosNative must hydrate keys from Keychain on cold launch')
    assert.equal(loadedKeys.oag.key, 'oag_updated_0987654321')
    assert.equal(loadedKeys.skylink.key, 'sk_legacy_1234567890ab')
    assert.equal(loadedKeys.variflight_mcp.key, 'vf_usr_1234567890abcdef')
    assert.equal(relaunch.ls.getItem(STORAGE_KEYS.API_KEYS), null, 'cold launch must not copy Keychain keys to localStorage')

    // 5. Delete keys one by one including the LAST key -> Keychain entry completely removed!
    for (const src of ['oag', 'skylink', 'variflight_mcp']) {
      assert.equal(removeLocalKey(src), true)
    }
    await flushIosKeychainWrites(relaunch.win)
    assert.equal(relaunch.kcMap.has(STORAGE_KEYS.API_KEYS), false, 'deleting last key must remove Keychain item')
    assert.deepEqual(getIosKeychainCache(relaunch.win), {})
    assert.deepEqual(readLocalKeys(), {})

    // 6. Failure safety: if Keychain write or read-back fails, legacy plaintext copies MUST NOT be deleted!
    const failWriteEnv = makeIosKeychainEnv({
      lsInitial: { [STORAGE_KEYS.API_KEYS]: legacyLs },
      prefsInitial: { [STORAGE_KEYS.API_KEYS]: legacyPrefs },
      failSet: true,
    })
    const failRes = await migrateIosKeysToKeychain(failWriteEnv.doc, failWriteEnv.win)
    assert.equal(failRes.verified, false)
    assert.equal(failWriteEnv.ls.getItem(STORAGE_KEYS.API_KEYS), legacyLs, 'must keep localStorage copy if Keychain write fails')
    assert.equal(failWriteEnv.prefsMap.get(STORAGE_KEYS.API_KEYS), legacyPrefs, 'must keep Preferences copy if Keychain write fails')

    const badVerifyEnv = makeIosKeychainEnv({
      lsInitial: { [STORAGE_KEYS.API_KEYS]: legacyLs },
      corruptReadBack: true,
    })
    const badRes = await migrateIosKeysToKeychain(badVerifyEnv.doc, badVerifyEnv.win)
    assert.equal(badRes.verified, false)
    assert.equal(badVerifyEnv.ls.getItem(STORAGE_KEYS.API_KEYS), legacyLs, 'must keep localStorage copy if read-back mismatch')
  } finally {
    globalThis.document = prevDoc
    globalThis.window = prevWin
    globalThis.localStorage = prevLs
  }
})

test('downloadOrShareFile uses native Capacitor Filesystem Cache + Share Sheet on iOS for PDFs and backups', async () => {
  const env = makeIosKeychainEnv()
  const okPdf = await downloadOrShareFile(new Uint8Array([0x25, 0x50, 0x44, 0x46]), 'hotel booking.pdf', 'application/pdf', env.win, env.doc)
  const okWallet = await downloadOrShareFile(new Uint8Array([1, 2, 3, 4]), 'skyobs-wallet.skyobs-wallet', 'application/octet-stream', env.win, env.doc)
  assert.equal(okPdf, true)
  assert.equal(okWallet, true)
  assert.equal(env.fsFiles.has('CACHE:skyobs-export/hotel_booking.pdf'), true)
  assert.equal(env.fsFiles.has('CACHE:skyobs-export/skyobs-wallet.skyobs-wallet'), true)
  assert.equal(env.shared.length, 2)
  assert.match(env.shared[0].url, /hotel_booking\.pdf$/)
  assert.match(env.shared[1].url, /skyobs-wallet\.skyobs-wallet$/)
})

test('first-party SkyobsKeychain Capacitor 7 plugin, PrivacyInfo.xcprivacy, workflow & CSS safe-area guards are valid', () => {
  const pluginDir = join(rootDir, 'ios-capacitor', 'plugins', 'skyobs-keychain')
  const pkg = JSON.parse(readFileSync(join(pluginDir, 'package.json'), 'utf8'))
  assert.equal(pkg.name, 'skyobs-keychain')
  assert.equal(pkg.capacitor?.ios?.src, 'ios')

  const capPkg = JSON.parse(readFileSync(join(rootDir, 'ios-capacitor', 'package.json'), 'utf8'))
  assert.equal(capPkg.version, '1.0.1')
  assert.equal(capPkg.dependencies['skyobs-keychain'], 'file:./plugins/skyobs-keychain')

  const podspec = readFileSync(join(pluginDir, 'SkyobsKeychain.podspec'), 'utf8')
  assert.match(podspec, /s\.name\s*=\s*'SkyobsKeychain'/)
  assert.match(podspec, /s\.dependency\s+'Capacitor'/)
  assert.match(podspec, /s\.frameworks\s*=\s*'Security'/)
  assert.match(podspec, /PrivacyInfo\.xcprivacy/)

  const swift = readFileSync(join(pluginDir, 'ios', 'Sources', 'SkyObsKeychainPlugin', 'SkyObsKeychainPlugin.swift'), 'utf8')
  assert.match(swift, /import Security/)
  assert.match(swift, /@objc\(SkyObsKeychainPlugin\)/)
  assert.match(swift, /CAPPlugin,\s*CAPBridgedPlugin/)
  assert.match(swift, /jsName\s*=\s*"SkyObsKeychain"/)
  assert.match(swift, /kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly/)
  assert.match(swift, /SecItemCopyMatching/)
  assert.match(swift, /SecItemAdd/)
  assert.match(swift, /SecItemUpdate/)
  assert.match(swift, /SecItemDelete/)
  assert.equal(/\b(?:print|NSLog)\s*\(/.test(swift), false, 'Keychain plugin must never log secrets')

  const appPrivacy = readFileSync(join(rootDir, 'ios-capacitor', 'PrivacyInfo.xcprivacy'), 'utf8')
  assert.match(appPrivacy, /NSPrivacyTracking<\/key>\s*<false\/>/)
  assert.match(appPrivacy, /NSPrivacyAccessedAPICategoryUserDefaults/)
  assert.match(appPrivacy, /CA92\.1/)
  assert.match(appPrivacy, /NSPrivacyAccessedAPICategoryFileTimestamp/)
  assert.match(appPrivacy, /C617\.1/)

  const wf = readFileSync(join(rootDir, '.github', 'workflows', 'ios-testflight.yml'), 'utf8')
  assert.match(wf, /PrivacyInfo\.xcprivacy/)
  assert.match(wf, /SkyobsKeychain/)
  assert.match(wf, /default:\s*'1\.0\.1'/)

  // Verify configure-ios.py validates and stages PrivacyInfo.xcprivacy cleanly
  const py = process.platform === 'win32' ? 'python' : 'python3'
  const tmp = mkdtempSync(join(tmpdir(), 'skyobs-ios-privacy-'))
  try {
    const appDir = join(tmp, 'ios', 'App', 'App')
    const projDir = join(tmp, 'ios', 'App', 'App.xcodeproj')
    mkdirSync(appDir, { recursive: true })
    mkdirSync(projDir, { recursive: true })
    writeFileSync(join(tmp, 'icon-1024.png'), readFileSync(join(rootDir, 'ios-capacitor', 'icon-1024.png')))
    writeFileSync(join(tmp, 'PrivacyInfo.xcprivacy'), appPrivacy)
    writeFileSync(
      join(appDir, 'Info.plist'),
      '<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0"><dict><key>CFBundleDisplayName</key><string>App</string></dict></plist>',
    )
    writeFileSync(join(projDir, 'project.pbxproj'), 'PRODUCT_BUNDLE_IDENTIFIER = com.example.app;\nMARKETING_VERSION = 0.1;\nCURRENT_PROJECT_VERSION = 1;\nIPHONEOS_DEPLOYMENT_TARGET = 13.0;\n')
    const out = execFileSync(py, [
      join(rootDir, 'ios-capacitor', 'configure-ios.py'),
      '--ios-dir', tmp, '--team-id', 'A1B2C3D4E5', '--version', '1.0.1', '--build', '7', '--upload', 'false',
    ], { encoding: 'utf8' })
    assert.match(out, /privacy_manifest=True/)
    assert.ok(existsSync(join(appDir, 'PrivacyInfo.xcprivacy')))
  } finally {
    rmSync(tmp, { recursive: true, force: true })
  }

  // Verify CSS safe-area, Dynamic Island, input zoom guard & pass accent stripe integrity
  const css = readFileSync(join(webDir, 'style.css'), 'utf8')
  assert.match(css, /env\(safe-area-inset-right\)/)
  assert.match(css, /:root\[data-platform="ios"\]\s+#mainTabs\{padding-bottom:5px;bottom:max\(10px,env\(safe-area-inset-bottom\)\)\}/)
  assert.match(css, /:root\[data-platform="ios"\]\s+dialog\{/)
  assert.match(css, /:root\[data-platform="ios"\]\s+:is\(input,select,textarea\)\{font-size:max\(16px,1em\)\}/)
  assert.match(css, /\.passAccentStripe\{[\s\S]*inset:0 auto 0 0;/)
  assert.match(css, /\.fieldErr\{/)
  assert.match(css, /\.tripSaveErr\{/)

  // Verify Keychain badge string across all 10 locales
  const enVal = tr('✓ Сохранён в Связке ключей iOS (Keychain)', '✓ Saved in iOS Keychain', 'en')
  const ruVal = tr('✓ Сохранён в Связке ключей iOS (Keychain)', '✓ Saved in iOS Keychain', 'ru')
  for (const lang of SUPPORTED_LANGS) {
    const out = tr('✓ Сохранён в Связке ключей iOS (Keychain)', '✓ Saved in iOS Keychain', lang)
    assert.ok(out.includes('Keychain'), `Missing Keychain label in ${lang}: ${out}`)
    if (lang !== 'ru') assert.notEqual(out, ruVal, `Untranslated RU Keychain label in ${lang}`)
    if (lang !== 'ru' && lang !== 'en') assert.notEqual(out, enVal, `Untranslated EN Keychain label in ${lang}`)
    if (!['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(!/[а-яё]/i.test(out), `Unexpected Cyrillic in ${lang}: ${out}`)
    if (['ru', 'sr', 'cnr-Cyrl'].includes(lang)) assert.ok(/[а-яёјљњћђџ]/i.test(out), `Expected Cyrillic in ${lang}: ${out}`)
  }
})
