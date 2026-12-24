import test from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { parseFavtHtml, summarizeFavtByAirport, fetchFavtFeed, isRussianAirport, resetFavtCacheForTest } from './favt.mjs'
import { parseBcbp, normalizePass, parsePkPassObject, extractPkPassJson, formatBaggageRu } from './wallet.mjs'
import { windCompassRu, hpaToMmHg, aqiLabelRu, daylightSummary } from './live-extras.mjs'
import { countryForAirport, formatCountryTip, formatCountryShortTip, isRuAirportCode } from './country-info.mjs'
import { gateway } from './gateway.mjs'
import { agentGateway, agentDigest, checkAndNotifyFavtDepartures, encryptLinkToken, decryptLinkToken, buildAlertReplyMarkup } from './agent-api.mjs'

const minutesAgo = m => new Date(Date.now() - m * 60000).toISOString()
const sampleFavtHtml = `
<div class="tgme_widget_message_wrap js-widget_message_wrap">
  <div class="tgme_widget_message_text js-message_text">В аэропорту Пулково &laquo;введены&raquo; временные ограничения на прием и выпуск воздушных судов <script>alert(1)</script></div>
  <time datetime="${minutesAgo(120)}"></time>
</div>
<div class="tgme_widget_message_wrap js-widget_message_wrap">
  <div class="tgme_widget_message_text js-message_text">Ограничения на прием и выпуск ВС в аэропорту Пулково сняты. Шереметьево работает в штатном режиме.</div>
  <time datetime="${minutesAgo(75)}"></time>
</div>
<div class="tgme_widget_message_wrap js-widget_message_wrap">
  <div class="tgme_widget_message_text js-message_text">В аэропорту Казань временные ограничения на прием и выпуск воздушных судов.</div>
  <time datetime="${minutesAgo(60)}"></time>
</div>
`

test('parseFavtHtml strips HTML, decodes entities, matches RU hubs and preserves newest-first precedence', () => {
  const posts = parseFavtHtml(sampleFavtHtml)
  assert.equal(posts.length, 3)
  assert.equal(posts[0].airports.includes('KZN'), true)
  assert.equal(posts[0].state, 'restricted')
  assert.equal(posts[1].airports.includes('LED'), true)
  assert.equal(posts[1].airports.includes('SVO'), true)
  assert.equal(posts[1].state, 'lifted')
  assert.ok(!posts[2].text.includes('<script>'))

  const byAirport = summarizeFavtByAirport(posts)
  assert.equal(byAirport.KZN.state, 'restricted')
  assert.equal(byAirport.LED.state, 'lifted')
  assert.equal(byAirport.SVO.state, 'lifted')
})

test('gateway GET /api/v1/favt returns sanitized notices and blocks wrong methods/cross-origin', async () => {
  resetFavtCacheForTest()
  const ok = await gateway(
    new Request('https://skyobs.pages.dev/api/v1/favt', { method: 'GET', headers: { 'Sec-Fetch-Site': 'same-origin' } }),
    async () => new Response(sampleFavtHtml, { status: 200, headers: { 'content-type': 'text/html' } }),
  )
  assert.equal(ok.status, 200)
  const body = await ok.json()
  assert.equal(body.ok, true)
  assert.equal(body.byAirport.KZN.state, 'restricted')
  assert.equal(body.byAirport.LED.state, 'lifted')
  assert.ok(!JSON.stringify(body).includes('<script>'))

  const badMethod = await gateway(new Request('https://skyobs.pages.dev/api/v1/favt', { method: 'POST' }))
  assert.equal(badMethod.status, 405)
  const badOrigin = await gateway(new Request('https://skyobs.pages.dev/api/v1/favt', { method: 'GET', headers: { 'Sec-Fetch-Site': 'cross-site' } }))
  assert.equal(badOrigin.status, 403)
  resetFavtCacheForTest()
})

test('fetchFavtFeed fails closed on redirects or network error without throwing', async () => {
  resetFavtCacheForTest()
  const res = await fetchFavtFeed(async () => Response.redirect('https://example.org'), Date.now())
  assert.equal(res.ok, false)
  assert.deepEqual(res.posts, [])
})

test('parseBcbp extracts passenger, PNR, route, normalized flight number, seat and date', () => {
  const sample = 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0023 100'
  const p = parseBcbp(sample)
  assert.ok(p)
  assert.equal(p.passenger, 'IVANOV/IVAN')
  assert.equal(p.pnr, 'ABC123')
  assert.equal(p.from, 'SVO')
  assert.equal(p.to, 'IST')
  assert.equal(p.number, 'TK414')
  assert.equal(p.seat, '14A')
  assert.equal(p.cabin, 'Y')
  assert.equal(parseBcbp('not-a-bcbp'), null)
})

test('normalizePass drops raw uploaded images/PDFs and normalizes flight fields', () => {
  const good = normalizePass({ number: 'tk 0414', from: 'vko', to: 'ist', seat: '12c', image: 'data:image/png;base64,AAAA', pdf: 'data:application/pdf;base64,BBBB' })
  assert.equal(good.number, 'TK414')
  assert.equal(good.from, 'VKO')
  assert.equal(good.to, 'IST')
  assert.equal(good.seat, '12C')
  assert.equal(good.image, undefined)
  assert.equal(good.pdf, undefined)

  const badImg = normalizePass({ number: 'SU100', from: 'SVO', to: 'LED', image: 'javascript:alert(1)' })
  assert.equal(badImg.image, undefined)
  assert.equal(normalizePass({}), null)
})

function buildStoredZip(filename, contentStr) {
  const nameBytes = new TextEncoder().encode(filename)
  const dataBytes = new TextEncoder().encode(contentStr)
  const localSize = 30 + nameBytes.length + dataBytes.length
  const cdSize = 46 + nameBytes.length
  const total = localSize + cdSize + 22
  const buf = new Uint8Array(total)
  const view = new DataView(buf.buffer)
  // Local file header
  view.setUint32(0, 0x04034b50, true)
  view.setUint16(4, 20, true)
  view.setUint16(8, 0, true) // STORE
  view.setUint32(18, dataBytes.length, true)
  view.setUint32(22, dataBytes.length, true)
  view.setUint16(26, nameBytes.length, true)
  buf.set(nameBytes, 30)
  buf.set(dataBytes, 30 + nameBytes.length)
  // Central directory header
  const cd = localSize
  view.setUint32(cd, 0x02014b50, true)
  view.setUint16(cd + 4, 20, true)
  view.setUint16(cd + 6, 20, true)
  view.setUint16(cd + 10, 0, true)
  view.setUint32(cd + 20, dataBytes.length, true)
  view.setUint32(cd + 24, dataBytes.length, true)
  view.setUint16(cd + 28, nameBytes.length, true)
  view.setUint32(cd + 42, 0, true)
  buf.set(nameBytes, cd + 46)
  // End of central directory
  const eocd = cd + cdSize
  view.setUint32(eocd, 0x06054b50, true)
  view.setUint16(eocd + 8, 1, true)
  view.setUint16(eocd + 10, 1, true)
  view.setUint32(eocd + 12, cdSize, true)
  view.setUint32(eocd + 16, cd, true)
  return buf
}

test('extractPkPassJson and parsePkPassObject read stored .pkpass archive with BCBP + semantics', async () => {
  const passJson = {
    barcodes: [{ format: 'PKBarcodeFormatQR', message: 'M1IVANOV/IVAN         EABC123 SVOISTTK 0414 356Y014A0023 100' }],
    semantics: { departureGate: 'B12', departureTerminal: 'C', currentBoardingDate: '2026-12-22T13:20:00+03:00' },
  }
  const zip = buildStoredZip('pass.json', JSON.stringify(passJson))
  const parsed = await extractPkPassJson(zip)
  const bp = parsePkPassObject(parsed)
  assert.equal(bp.number, 'TK414')
  assert.equal(bp.from, 'SVO')
  assert.equal(bp.to, 'IST')
  assert.equal(bp.seat, '14A')
  assert.equal(bp.gate, 'B12')
  assert.equal(bp.terminal, 'C')
  assert.equal(bp.boarding, '13:20')
  assert.equal(bp.source, 'PKPass')
})

test('WuDailyForecast weather helpers convert compass, pressure, AQI and daylight cleanly', () => {
  assert.equal(windCompassRu(0), 'С')
  assert.equal(windCompassRu(90), 'В')
  assert.equal(windCompassRu(225), 'ЮЗ')
  assert.equal(hpaToMmHg(1013.25), 760)
  assert.equal(aqiLabelRu(15), 'Хороший')
  assert.equal(aqiLabelRu(55), 'Средний')
  assert.equal(aqiLabelRu(90), 'Очень плохой')
  const dl = daylightSummary('2026-12-22T08:57', '2026-12-22T15:59')
  assert.equal(dl.sunrise, '08:57')
  assert.equal(dl.sunset, '15:59')
  assert.equal(dl.length, '7 ч 2 мин')
})

test('country-info returns zero-network travel facts and Russian airport checks', () => {
  assert.equal(isRuAirportCode('SVO'), true)
  assert.equal(isRuAirportCode('IST'), false)
  assert.equal(isRussianAirport('LED'), true)
  assert.equal(countryForAirport('IST').currency, 'TRY')
  assert.match(formatCountryTip('IST'), /Турция · турецкая лира/)
  assert.ok(!/розетк|экстр/i.test(formatCountryTip('IST')))
  assert.equal(formatCountryShortTip('DXB'), '🇦🇪 дирхам ОАЭ')
})

test('checkAndNotifyFavtDepartures alerts RU departures only and deduplicates', async () => {
  const db = new DatabaseSync(':memory:')
  db.exec('PRAGMA foreign_keys = ON')
  const now = Date.now()
  const code = await agentDigest('secret-code')
  const env = {
    AGENT_HASH: await agentDigest(code),
    BOT_TOKEN: '123456:fake',
    HOOK_SECRET: 'hooksecret',
    BOT_USERNAME: 'skyobs_test_bot',
    AGENT_DB: {
      prepare(q) {
        let args = []
        return {
          bind(...a) { args = a; return this },
          first() { return db.prepare(q).get(...args) },
          all() { return { results: db.prepare(q).all(...args) } },
          run() { return { meta: db.prepare(q).run(...args) } },
        }
      },
      batch(list) { return list.map(x => x.run()) },
    },
  }
  const ownerDep = '1'.repeat(64), tokenDep = '2'.repeat(64)
  const ownerArr = '3'.repeat(64), tokenArr = '4'.repeat(64)
  const post = body => agentGateway(new Request('https://example.org/api/v1/agent', {
    method: 'POST', headers: { 'content-type': 'application/json', 'content-length': String(Buffer.byteLength(JSON.stringify(body))) }, body: JSON.stringify(body),
  }), env, now)
  // Stream 1: departing from RU (SVO -> IST)
  await post({ op: 'create', owner: ownerDep, token: tokenDep, code, card: { number: 'TK414', from: 'SVO', to: 'IST', departure: now + 3600000, arrival: now + 18000000, updated: now } })
  // Stream 2: arriving into RU (IST -> SVO) — must NOT get Rosaviatsia alert
  await post({ op: 'create', owner: ownerArr, token: tokenArr, code, card: { number: 'TK413', from: 'IST', to: 'SVO', departure: now + 3600000, arrival: now + 18000000, updated: now } })
  db.prepare('INSERT INTO notes(viewer, chat) VALUES(?, ?)').run(await agentDigest(tokenDep), '1001')
  db.prepare('INSERT INTO notes(viewer, chat) VALUES(?, ?)').run(await agentDigest(tokenArr), '2002')

  const sent = []
  const fakeSend = async (_env, chat, text) => { sent.push({ chat, text }); return true }
  const favtRestricted = { ok: true, byAirport: { SVO: { state: 'restricted', text: 'Шереметьево: временные ограничения.', at: now } } }
  assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB, env, favtRestricted, now, fakeSend), 1)
  assert.equal(sent.length, 1)
  assert.equal(sent[0].chat, '1001')
  assert.match(sent[0].text, /Росавиация · SVO.*ограничения/)
  // Duplicate notice must not resend
  assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB, env, favtRestricted, now + 60000, fakeSend), 0)
  // Lifted notice should alert departure subscriber again, still NOT arrival
  const favtLifted = { ok: true, byAirport: { SVO: { state: 'lifted', text: 'Шереметьево: ограничения сняты.', at: now + 120000 } } }
  assert.equal(await checkAndNotifyFavtDepartures(env.AGENT_DB, env, favtLifted, now + 120000, fakeSend), 1)
  assert.equal(sent.length, 2)
  assert.match(sent[1].text, /ограничения сняты/)
})

test('Telegram deep-link token encryption and inline keyboard buttons work safely', async () => {
  const raw = 'a'.repeat(64)
  const enc = await encryptLinkToken(raw, 'secret-1')
  assert.ok(enc && enc !== raw)
  assert.equal(await decryptLinkToken(enc, 'secret-1'), raw)
  assert.equal(await decryptLinkToken(enc, 'wrong-secret'), null)
  assert.equal(await decryptLinkToken(null, 'secret-1'), null)

  const kb = buildAlertReplyMarkup('TK0414', ['SVO', 'IST'], raw)
  assert.equal(kb.inline_keyboard.length, 2)
  assert.equal(kb.inline_keyboard[0][0].text, '✈️ Открыть рейс TK414')
  assert.equal(kb.inline_keyboard[0][0].url, 'https://skyobs.pages.dev/track#' + raw)
  assert.equal(kb.inline_keyboard[1][0].url, 'https://skyobs.pages.dev/track#airport=SVO')
  assert.equal(kb.inline_keyboard[1][1].url, 'https://skyobs.pages.dev/track#airport=IST')

  const noTok = buildAlertReplyMarkup('TK414', ['SVO'], null)
  assert.equal(noTok.inline_keyboard.length, 1)
  assert.equal(noTok.inline_keyboard[0][0].url, 'https://skyobs.pages.dev/track#airport=SVO')
})

test('formatBaggageRu formats BCBP codes cleanly and flags missing baggage explicitly', () => {
  assert.equal(formatBaggageRu('20K'), '20 кг')
  assert.equal(formatBaggageRu('00K'), 'Без багажа')
  assert.equal(formatBaggageRu('0PC'), 'Без багажа')
  assert.equal(formatBaggageRu('1PC'), '1 место')
  assert.equal(formatBaggageRu('2PC'), '2 места')
  assert.equal(formatBaggageRu('5PC'), '5 мест')
  assert.equal(formatBaggageRu('30L'), '30 фунтов (≈ 14 кг)')
  assert.equal(formatBaggageRu('23 КГ'), '23 кг')
  assert.equal(formatBaggageRu(''), 'Не указан в талоне')
  assert.equal(formatBaggageRu(null), 'Не указан в талоне')
})
