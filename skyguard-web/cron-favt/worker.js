// Standalone Cloudflare Cron Worker for 24/7 autonomous checks every 5 min:
// 1) Rosaviatsia (@favt_info) alerts for RU departures inside the T-3h window
// 2) Server-side OAG auto-polling (when HOOK_SECRET is set here and OAG_KEY is set on Pages)
export default {
  async scheduled(_event, env, ctx) {
    const base = (env?.TARGET_BASE || 'https://skyobs.pages.dev').replace(/\/+$/, '')
    const secret = env?.HOOK_SECRET?.trim()
    const req = secret
      ? fetch(base + '/api/v1/auto-poll', { method: 'POST', headers: { 'X-SkyObs-Cron-Secret': secret, 'Cache-Control': 'no-cache' } })
      : fetch((env?.TARGET_URL || base + '/api/v1/favt').trim(), { headers: { 'Cache-Control': 'no-cache' } })
    ctx.waitUntil(req.catch(() => null))
  },
  async fetch() {
    return new Response('SkyObs cron ping worker', { status: 200 })
  },
}
