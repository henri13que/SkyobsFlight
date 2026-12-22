// Optional standalone Cloudflare Cron Worker for 24/7 Rosaviatsia (@favt_info) checks every 5 min.
// Deploy once via `npx wrangler deploy` from skyguard-web/cron-favt/ if sub-10-min intervals are desired.
export default {
  async scheduled(_event, env, ctx) {
    const url = (env?.TARGET_URL || 'https://skyobs.pages.dev/api/v1/favt').trim()
    ctx.waitUntil(fetch(url, { headers: { 'Cache-Control': 'no-cache' } }).catch(() => null))
  },
  async fetch() {
    return new Response('SkyObs FAVT cron ping worker', { status: 200 })
  },
}
