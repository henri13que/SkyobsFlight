// SkyObs offline shell Service Worker (iOS Safari PWA / Desktop / Android Web).
// Never caches /api/v1/* or cross-origin live data — only same-origin static assets.
const CACHE = 'skyobs-shell-v1.4.5-full'
const SKYOBS_CACHE_RE = /^(?:skyobs|skyguard)-/i
const CORE_ASSETS = [
  '/',
  '/index.html',
  '/track.html',
  '/style.css',
  '/theme.js',
  '/manifest.webmanifest',
  '/icon.svg',
  '/apple-touch-icon.png',
  '/catalog.json',
  '/visa-rules.json',
  '/credits.txt',
  '/mulish_regular.ttf',
  '/mulish_semibold.ttf',
  '/mulish_bold.ttf',
  '/source_serif_semibold.ttf',
  '/jsqr.js',
  '/zxing.js',
  '/agent.mjs',
  '/airport-card.mjs',
  '/airport-zones.mjs',
  '/api-client.mjs',
  '/app.mjs',
  '/baggage.mjs',
  '/barcode-scan.mjs',
  '/boarding-rules.mjs',
  '/builder.mjs',
  '/country-info.mjs',
  '/feed-settings.mjs',
  '/i18n-bcsm.mjs',
  '/i18n-de-es.mjs',
  '/i18n-texts.mjs',
  '/i18n.mjs',
  '/ics.mjs',
  '/ios-bridge.mjs',
  '/journal.mjs',
  '/live-extras.mjs',
  '/liveries-205.mjs',
  '/model.mjs',
  '/mrz.mjs',
  '/normalize.mjs',
  '/pass-code.mjs',
  '/pass-enrich.mjs',
  '/pdf417.mjs',
  '/personal-api.mjs',
  '/qr.mjs',
  '/routes.mjs',
  '/skyobs-backup.mjs',
  '/sources.mjs',
  '/stats.mjs',
  '/storage-io.mjs',
  '/terms.mjs',
  '/track.mjs',
  '/trip-events.mjs',
  '/visa.mjs',
  '/wallet-backup-flow.mjs',
  '/wallet.mjs',
]

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE).then(cache =>
      Promise.all(CORE_ASSETS.map(async url => {
        const res = await fetch(url, { cache: 'reload' })
        if (!res || !res.ok) throw new Error(`Failed to precache ${url}: ${res ? res.status : 'no response'}`)
        await cache.put(url, res)
      }))
    ).then(() => self.skipWaiting()).catch(async err => {
      // Abort activation cleanly and remove incomplete new cache so the previous working SW stays active.
      await caches.delete(CACHE).catch(() => {})
      throw err
    })
  )
})

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(
        keys
          .filter(k => k !== CACHE && SKYOBS_CACHE_RE.test(k))
          .map(k => caches.delete(k))
      ))
      .then(() => self.clients.claim())
  )
})

self.addEventListener('fetch', event => {
  const { request } = event
  if (request.method !== 'GET') return
  const url = new URL(request.url)
  if (url.origin !== self.location.origin) return
  if (url.pathname.startsWith('/api/v1/')) return

  // Network-first so fresh deployments arrive immediately, with offline cache fallback for airplane mode.
  event.respondWith(
    fetch(request)
      .then(response => {
        if (response && response.ok && response.type === 'basic') {
          const copy = response.clone()
          caches.open(CACHE).then(cache => cache.put(request, copy)).catch(() => {})
        }
        return response
      })
      .catch(() =>
        caches.open(CACHE)
          .then(cache => cache.match(request, { ignoreSearch: true })
            .then(hit => hit || caches.match(request, { ignoreSearch: true }))
            .then(hit => hit || (request.mode === 'navigate' ? cache.match('/index.html') : undefined)))
      )
  )
})
