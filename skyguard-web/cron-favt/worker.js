// Standalone Cloudflare Cron Worker for 24/7 autonomous checks every 5 min:
// 1) Rosaviatsia (@favt_info) alerts for RU departures inside the T-3h window
// 2) Server-side OAG auto-polling (when HOOK_SECRET is set here and OAG_KEY is set on Pages)
// A run that did not really check anything must reject, so Cloudflare lists it as failed.
const TIMEOUT_MS = 25000

async function pingFavt(env, base) {
  const url = (env?.TARGET_URL || base + '/api/v1/favt').trim()
  const res = await fetch(url, { headers: { 'Cache-Control': 'no-cache' }, signal: AbortSignal.timeout(TIMEOUT_MS) })
  if (!res.ok) throw new Error('favt: HTTP ' + res.status)
  // The endpoint answers HTTP 200 with ok:false when the Telegram channel could not be read.
  const data = await res.json()
  if (data?.ok !== true) throw new Error('favt: channel @favt_info could not be read')
}

async function autoPoll(base, secret) {
  const res = await fetch(base + '/api/v1/auto-poll', {
    method: 'POST',
    headers: { 'X-SkyObs-Cron-Secret': secret, 'Cache-Control': 'no-cache' },
    signal: AbortSignal.timeout(TIMEOUT_MS),
  })
  return res.status
}

async function check(env) {
  const base = (env?.TARGET_BASE || 'https://skyobs.pages.dev').trim().replace(/\/+$/, '')
  const secret = (env?.CRON_SECRET || env?.HOOK_SECRET || '').trim()
  if (!secret) return pingFavt(env, base)
  const status = await autoPoll(base, secret)
  if (status >= 200 && status < 300) return
  // 4xx means the request was refused before any work (e.g. HOOK_SECRET differs from Pages).
  // Rosaviatsia alerts do not need the secret, so still send them, then report the problem.
  if (status >= 400 && status < 500) await pingFavt(env, base)
  throw new Error('auto-poll: HTTP ' + status)
}

export default {
  async scheduled(_event, env, ctx) {
    const task = check(env)
    ctx.waitUntil(task)
    await task
  },
  async fetch() {
    return new Response('SkyObs cron ping worker', { status: 200 })
  },
}
