// SkyObs offline shell Service Worker (iOS Safari PWA / Desktop / Android Web).
// Never caches /api/v1/* or cross-origin live data — only same-origin static assets.
const CACHE = 'skyobs-shell-v1.4.5'
const CORE_ASSETS = [
  '/',
  '/index.html',
  '/style.css',
  '/theme.js',
  '/app.mjs',
  '/storage-io.mjs',
  '/ios-bridge.mjs',
  '/feed-settings.mjs',
  '/wallet.mjs',
  '/wallet-backup-flow.mjs',
  '/journal.mjs',
  '/stats.mjs',
  '/model.mjs',
  '/routes.mjs',
  '/i18n.mjs',
  '/i18n-texts.mjs',
  '/terms.mjs',
  '/baggage.mjs',
  '/boarding-rules.mjs',
  '/pass-enrich.mjs',
  '/pass-code.mjs',
  '/qr.mjs',
  '/pdf417.mjs',
  '/mrz.mjs',
  '/visa.mjs',
  '/visa-rules.json',
  '/catalog.json',
  '/icon.svg',
  '/apple-touch-icon.png',
  '/manifest.webmanifest',
]

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE).then(cache =>
      Promise.allSettled(CORE_ASSETS.map(url => cache.add(url)))
    ).then(() => self.skipWaiting())
  )
})

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(k => k !== CACHE).map(k => caches.delete(k))))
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
        caches.match(request, { ignoreSearch: true })
          .then(cached => cached || (request.mode === 'navigate' ? caches.match('/index.html') : undefined))
      )
  )
})
