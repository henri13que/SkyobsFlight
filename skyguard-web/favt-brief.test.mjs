import test from 'node:test'
import assert from 'node:assert/strict'
import { parseFavtHtml, classifyFavtText, matchFavtAirports, summarizeFavtByAirport, fetchFavtFeed, isRussianAirport, resetFavtCacheForTest } from './favt.mjs'
import { favtBriefState } from './airport-card.mjs'
import { isRuAirportCode } from './country-info.mjs'
import { readFileSync } from 'node:fs'

const catalog = JSON.parse(readFileSync(new URL('./catalog.json', import.meta.url)))
const now = Date.parse('2026-12-24T12:00:00Z')
const fresh = byAirport => ({ loaded: true, fetchedAt: now - 60000, byAirport })

test('brief state is green, yellow or red for Russian airports only', () => {
  const favt = fresh({ LED: { state: 'restricted' }, KZN: { state: 'approval' }, AER: { state: 'lifted' }, UFA: { state: 'info' } })
  const states = ['SVO', 'AER', 'UFA', 'KZN', 'LED', 'IST'].map(code => favtBriefState(favt, code, catalog, now))
  assert.deepEqual(states, ['open', 'open', 'open', 'approval', 'closed', null])
})

test('missing or old data is never shown as "no restrictions"', () => {
  assert.equal(favtBriefState({ loaded: false, fetchedAt: 0, byAirport: {} }, 'SVO', catalog, now), null)
  assert.equal(favtBriefState({ loaded: true, fetchedAt: 0, byAirport: {} }, 'SVO', catalog, now), 'unknown')
  assert.equal(favtBriefState({ ...fresh({}), fetchedAt: now - 31 * 60000 }, 'SVO', catalog, now), 'unknown')
  const outside = Object.keys(catalog.airports).find(c => catalog.airports[c][6] === 'RU' && !isRuAirportCode(c))
  assert.equal(favtBriefState(fresh({}), outside, catalog, now), 'unknown')
})

test('every airport shown with a status can be recognised in the channel', () => {
  const codes = Object.keys(catalog.airports).filter(isRuAirportCode)
  assert.deepEqual(codes.filter(c => !isRussianAirport(c)), [])
  assert.deepEqual(matchFavtAirports('Аэропорт Омск (Центральный)'), ['OMS'])
  assert.deepEqual(matchFavtAirports('Аэропорт Магнитогорск'), ['MQF'])
  assert.deepEqual(matchFavtAirports('Аэропорт Томск'), ['TOF'])
  assert.deepEqual(matchFavtAirports('Как указано ранее, читайте канал'), [])
  assert.deepEqual(matchFavtAirports('Аэропорты Чита, Курган, Урай, Советский и Тобольск'), ['HTA', 'TOX', 'KRO', 'OVS', 'URJ'])
  assert.ok(matchFavtAirports('в Новом Уренгое').includes('NUX'))
})

test('notices are classified by severity and a general post does not hide a restriction', () => {
  assert.equal(classifyFavtText('Аэропорт Калуга. Введены временные ограничения на прием и выпуск ВС.'), 'restricted')
  assert.equal(classifyFavtText('Временные ограничения на прием и выпуск ВС в аэропорту Калуга сняты.'), 'lifted')
  assert.equal(classifyFavtText('Ограничения пока не сняты, действуют временные ограничения на прием ВС.'), 'restricted')
  assert.equal(classifyFavtText('Внуково принимает и отправляет рейсы по согласованию с соответствующими органами.'), 'approval')
  assert.equal(classifyFavtText('Введены временные ограничения на использование воздушного пространства.'), 'restricted')
  assert.equal(classifyFavtText('Ограничения на полеты введены с 10:00.'), 'restricted')
  assert.equal(classifyFavtText('Введены ограничения. О снятии ограничений сообщим дополнительно.'), 'restricted')
  assert.equal(classifyFavtText('Сняты временные ограничения на прием ВС.'), 'lifted')
  const by = summarizeFavtByAirport([
    { state: 'info', text: 'Внуково: о работе аэропорта', airports: ['VKO'] },
    { state: 'restricted', text: 'Внуково', airports: ['VKO'] },
    { state: 'lifted', text: 'Внуково', airports: ['VKO'] },
  ])
  assert.equal(by.VKO.state, 'restricted')
})

test('older channel pages are read until the last day is covered', async () => {
  resetFavtCacheForTest()
  const post = (id, hoursAgo, text) => `<div class="tgme_widget_message_wrap"><div data-post="favt_info/${id}">
    <div class="tgme_widget_message_text">${text}</div><time datetime="${new Date(now - hoursAgo * 3600000).toISOString()}"></time></div></div>`
  const pages = {
    '': post(100, 2, 'Общая информация') + post(101, 1, 'Общая информация'),
    100: post(98, 25, 'Общая информация') + post(99, 6, 'Аэропорт Пенза. Введены временные ограничения на прием ВС.'),
  }
  const asked = []
  const data = await fetchFavtFeed(async url => {
    const before = new URL(url).searchParams.get('before') || ''
    asked.push(before)
    return new Response(pages[before])
  }, now)
  assert.deepEqual(asked, ['', '100'])
  assert.equal(data.byAirport.PEZ.state, 'restricted')
  resetFavtCacheForTest()
})

test('a lifting posted as a reply is read, not the quoted restriction', () => {
  const [post] = parseFavtHtml(`<div class="tgme_widget_message_wrap"><div class="tgme_widget_message" data-post="favt_info/2">
<a class="tgme_widget_message_reply user-color-default" href="https://t.me/favt_info/1"><div class="tgme_widget_message_text js-message_reply_text">Аэропорт ТАМБОВ (Донское) ВВЕДЕНЫ временные ограничения на прием и выпуск воздушных судов.</div></a>
<div class="tgme_widget_message_text js-message_text">Аэропорт <b>ТАМБОВ</b><br/><b><u>СНЯТЫ</u> ограничения</b> на прием и выпуск воздушных судов.</div>
<time datetime="2026-12-24T03:00:00+00:00"></time></div></div>`)
  assert.equal(post.state, 'lifted')
  assert.deepEqual(post.airports, ['TBW'])
  assert.ok(!post.text.includes('ВВЕДЕНЫ'))
})

test('real channel wordings: departures reopened, reopening added to the original post, small airports', () => {
  const partial = '⬜️ Аэропорты\n\n— ВНУКОВО\n\n— ЖУКОВСКИЙ (Раменское)\n\n✈️СНЯТЫ ограничения на выпуск воздушных судов. \n\n✈️Ограничения на прием введены для обеспечения безопасности полетов.'
  assert.equal(classifyFavtText(partial), 'restricted')
  const by = summarizeFavtByAirport([{ state: 'restricted', text: partial, airports: ['VKO'], at: now }], now)
  assert.equal(by.VKO.partial, true)
  assert.equal(classifyFavtText('▫️Аэропорт ИЖЕВСК\n\n✈️ВВЕДЕНЫ временные ограничения на прием и выпуск воздушных судов.\n\nUPD: аэропорт открыт на прием и выпуск воздушных судов'), 'lifted')
  assert.equal(classifyFavtText('✈️СНЯТЫ временные ограниченияна прием и выпуск воздушных судов.\n\n✈️Ограничения вводили для обеспечения безопасности полетов.'), 'lifted')
  assert.deepEqual(matchFavtAirports('Аэропорт УХТА'), ['UCT'])
  assert.deepEqual(matchFavtAirports('Аэропорты БУГУЛЬМА, ИВАНОВО (Южный) и АПАТИТЫ (Хибины)'), ['UUA', 'IWA', 'KVK'])
  assert.deepEqual(matchFavtAirports('в аэропорту Нарьян-Мара'), ['NNM'])
})

test('a post older than a day is not presented as the current state', () => {
  const post = hours => summarizeFavtByAirport([{ state: 'restricted', text: 'Пенза', airports: ['PEZ'], at: now - hours * 3600000 }], now)
  assert.equal(post(23).PEZ.state, 'restricted')
  assert.equal(post(25).PEZ, undefined)
})

test('the app uses the same extra airport names as the website', () => {
  const list = file => [...readFileSync(new URL(file, import.meta.url), 'utf8').matchAll(/[A-Z]{3}=[А-ЯЁа-яё |-]+/g)].map(m => m[0]).sort()
  assert.ok(list('./favt.mjs').length > 80)
  assert.deepEqual(list('../app/src/main/java/com/skyguard/flight/FavtNotices.kt').filter(x => list('./favt.mjs').includes(x)), list('./favt.mjs'))
})
