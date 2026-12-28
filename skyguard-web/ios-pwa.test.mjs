import test from 'node:test'
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync } from 'node:fs'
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

test('Capacitor iOS config and prepare-web.py produce a clean offline bundle', () => {
  const cap = JSON.parse(readFileSync(join(rootDir, 'ios-capacitor', 'capacitor.config.json'), 'utf8'))
  assert.equal(cap.appId, 'com.skyobs.flight')
  assert.equal(cap.appName, 'SkyObs')
  assert.equal(cap.webDir, '../build/ios-web')
  const py = process.platform === 'win32' ? 'python' : 'python3'
  const out = execFileSync(py, [join(rootDir, 'ios-capacitor', 'prepare-web.py')], { encoding: 'utf8' })
  assert.match(out, /iOS Capacitor web bundle OK/)
  assert.ok(existsSync(join(rootDir, 'build', 'ios-web', 'index.html')))
  assert.ok(existsSync(join(rootDir, 'build', 'ios-web', 'sw.js')))
  assert.ok(!existsSync(join(rootDir, 'build', 'ios-web', 'server.mjs')))
  assert.ok(!existsSync(join(rootDir, 'build', 'ios-web', 'bot.mjs')))
})
