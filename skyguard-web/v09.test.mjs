import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { estimateMct, connection, connectionLabels, friendlyTimeZone } from './routes.mjs'
import { saveLocalKey, readLocalKeys, removeLocalKey } from './sources.mjs'
import { calendar } from './model.mjs'
import { parseIcsFlights } from './ics.mjs'
import { encodeSkyobs, decodeSkyobs, encodeApiKeys, decodeApiKeys } from './skyobs-backup.mjs'
import { readJournal } from './journal.mjs'

const catalog = JSON.parse(readFileSync(new URL('./catalog.json', import.meta.url), 'utf8'))

test('catalog.json contains synced Pacific and US Russian hub names', () => {
  assert.equal(catalog.ru.HNL[0], 'Гонолулу')
  assert.equal(catalog.ru.NAN[0], 'Нади')
  assert.equal(catalog.ru.CXI[0], 'Киритимати')
  assert.equal(catalog.ru.OGG[0], 'Мауи')
  assert.equal(catalog.ru.SFO[0], 'Сан-Франциско')
  assert.equal(catalog.ru.EWR[0], 'Нью-Йорк')
  assert.equal(catalog.ru.DCA[0], 'Вашингтон')
  assert.equal(catalog.ru.LHR[0], 'Лондон')
})

test('estimateMct and connection flag risky airport, terminal and international transfers', () => {
  const base = Date.UTC(2026, 11, 22, 10, 0, 0)
  const airportSwitch = connection(
    { number: 'DL1', from: 'JFK', to: 'DCA', departure: base - 5400000, arrival: base },
    { number: 'VS22', from: 'IAD', to: 'LHR', departure: base + 120 * 60000, arrival: base + 9 * 3600000 },
    catalog.airports,
  )
  assert.match(airportSwitch, /Недостаточно времени на пересадку/)
  assert.match(airportSwitch, /150 мин/)

  const termSwitch = estimateMct(
    { from: 'LED', to: 'SVO', arrivalTerminal: 'B' },
    { from: 'SVO', to: 'IST', departureTerminal: 'C' },
    catalog.airports,
  )
  assert.equal(termSwitch.minutes, 75)

  const intl = estimateMct(
    { from: 'VKO', to: 'IST' },
    { from: 'IST', to: 'JFK' },
    catalog.airports,
  )
  assert.equal(intl.minutes, 60)

  const domestic = estimateMct(
    { from: 'LED', to: 'SVO' },
    { from: 'SVO', to: 'AER' },
    catalog.airports,
  )
  assert.equal(domestic.minutes, 45)
})

test('parseIcsFlights round-trips SkyObs calendar export and ignores malformed entries', () => {
  const dep = Date.UTC(2026, 11, 22, 11, 0, 0)
  const arr = Date.UTC(2026, 11, 22, 15, 0, 0)
  const ics = calendar([{ number: 'TK414', from: 'VKO', to: 'IST', departure: dep, arrival: arr, terminal: 'A' }], dep - 3600000)
  const withNoise = ics.replace('END:VCALENDAR', 'BEGIN:VEVENT\r\nSUMMARY:Dentist\r\nEND:VEVENT\r\nEND:VCALENDAR')
  const { flights, skipped } = parseIcsFlights(withNoise)
  assert.equal(flights.length, 1)
  assert.equal(skipped, 1)
  assert.equal(flights[0].number, 'TK414')
  assert.equal(flights[0].from, 'VKO')
  assert.equal(flights[0].to, 'IST')
  assert.equal(flights[0].terminal, 'A')
})

test('skyobs WebCrypto backup round-trips with Cyrillic password and rejects bad password or corruption', async () => {
  const rows = [
    { day: '2026-12-22', from: 'VKO', to: 'IST', number: 'TK414', clock: '14:00', arrivalClock: '18:00', airline: 'Turkish Airlines' },
    { day: '2026-12-23', from: 'IST', to: 'JFK', number: 'TK1', clock: '', arrivalClock: '', airline: 'Turkish Airlines' },
  ]
  const password = 'ПарольДляSkyObs2026!'
  const bytes = await encodeSkyobs(rows, password)
  assert.equal(new TextDecoder().decode(bytes.subarray(0, 8)), 'SkyObs01')
  const decoded = await decodeSkyobs(bytes, password)
  assert.deepEqual(decoded, rows)
  await assert.rejects(() => decodeSkyobs(bytes, 'НеверныйПароль2026!'))
  await assert.rejects(() => decodeSkyobs(bytes.subarray(0, Math.floor(bytes.length / 2)), password))
})

test('shared golden CSV fixture parses consistently across platforms', () => {
  const csv = readFileSync(new URL('../docs/myfr24-exchange.csv', import.meta.url), 'utf8')
  const parsed = readJournal(csv, catalog.airports, '2026-01-01', Date.UTC(2026, 0, 1))
  assert.equal(parsed.rows.length + parsed.skipped + parsed.repeats, 5)
  assert.ok(parsed.rows.some(r => r.number === 'ZZ90' && r.future))
  assert.ok(parsed.skipped >= 1 || parsed.rows.some(r => r.from === 'ZZZZ'))
})

test('friendlyTimeZone returns human-readable Russian names', () => {
  const sample = Date.UTC(2026, 11, 22, 12, 0, 0)
  assert.match(friendlyTimeZone('Europe/London', sample), /Гринвич/)
  assert.match(friendlyTimeZone('Europe/Paris', sample), /Центральноевропейское/)
  assert.match(friendlyTimeZone('America/Los_Angeles', sample), /Тихоокеанское время/)
  assert.match(friendlyTimeZone('Pacific/Honolulu', sample), /Гавайское время/)
  assert.match(friendlyTimeZone('Europe/Moscow', sample), /Московское время/)
})

test('local API key storage saves, reloads, validates and removes keys safely', () => {
  const map = new Map()
  const mem = { getItem: k => map.get(k) ?? null, setItem: (k, v) => map.set(k, v), removeItem: k => map.delete(k) }
  assert.equal(saveLocalKey('oag', 'abc1234567890123456789', 'gateway', mem), true)
  assert.equal(saveLocalKey('yandex', 'bad key with spaces', 'gateway', mem), false)
  assert.deepEqual(readLocalKeys(mem), { oag: { key: 'abc1234567890123456789', mode: 'gateway' } })
  removeLocalKey('oag', mem)
  assert.deepEqual(readLocalKeys(mem), {})
})

test('skyobs-keys WebCrypto export/import round-trips multiple times and isolates from journal header', async () => {
  const keys = {
    oag: { key: 'abc1234567890123456789', mode: 'gateway' },
    yandex: { key: 'xyz9876543210987654321', mode: 'gateway' },
  }
  const pass = 'КлючиДляSkyObs2026!'
  const blob = await encodeApiKeys(keys, pass)
  assert.equal(new TextDecoder().decode(blob.subarray(0, 8)), 'SkyKey01')
  assert.deepEqual(await decodeApiKeys(blob, pass), keys)
  assert.deepEqual(await decodeApiKeys(blob, pass), keys)
  await assert.rejects(() => decodeSkyobs(blob, pass), /format/)
  await assert.rejects(() => decodeApiKeys(blob, 'ДругойПароль2026!'))
})

test('calendar times without Z are local at the airport or in the named zone', () => {
  const zones = { VKO: 'Europe/Moscow', IST: 'Europe/Istanbul', JFK: 'America/New_York' }
  const event = (start, end) => ['BEGIN:VCALENDAR', 'BEGIN:VEVENT', 'SUMMARY:Перелёт', 'LOCATION:VKO → JFK',
    'DESCRIPTION:Flight SU 100\\, terminal A', start, end, 'BEGIN:VALARM', 'DESCRIPTION:Reminder', 'END:VALARM', 'END:VEVENT', 'END:VCALENDAR'].join('\r\n')
  const read = (start, end) => parseIcsFlights(event(start, end), code => zones[code]).flights[0]
  const floating = read('DTSTART:20270210T100000', 'DTEND:20270210T130000')
  assert.equal(floating.number, 'SU100')
  assert.equal(floating.departure, Date.UTC(2027, 1, 10, 7))
  assert.equal(floating.arrival, Date.UTC(2027, 1, 10, 18))
  const named = read('DTSTART;TZID=Europe/Istanbul:20270210T100000', 'DTEND;TZID="America/New_York":20270210T130000')
  assert.equal(named.departure, Date.UTC(2027, 1, 10, 7))
  assert.equal(named.arrival, Date.UTC(2027, 1, 10, 18))
  assert.equal(read('DTSTART;TZID=Moscow Time:20270210T100000', 'DTEND:20270210T180000Z').departure, Date.UTC(2027, 1, 10, 7))
})

test('connection explanations match Android for every supported language',()=>{
  const a={from:'VKO',to:'IST',arrival:0}, b={from:'IST',to:'CDG',departure:475*60000}
  for(const [lang,suffix] of Object.entries({"ru":"","en":"-en","sr":"-sr","cnr-Cyrl":"-sr-rME","sr-Latn":"-b+sr+Latn","cnr-Latn":"-bs-rME","hr":"-hr","bs":"-bs","de":"-de","es":"-es"})){
    const words=connectionLabels(lang)
    const file=lang==='ru'||lang==='en'?'strings_ui.xml':'strings.xml'
    const xml=readFileSync(new URL(`../app/src/main/res/values${suffix}/${file}`,import.meta.url),'utf8')
    assert.ok(xml.includes(`name="fl_mct_line">${words.minimum} ≈`),lang)
    assert.ok(xml.includes(`name="fl_conn_below_mct">${words.short}</string>`),lang)
    const estimate=estimateMct(a,b,catalog.airports,lang)
    assert.equal(estimate.minutes,60)
    const heading=connection(a,b,catalog.airports,lang)
    assert.match(heading,/IST.*7.*55/)
    if(lang==='sr-Latn')assert.equal(heading,'Presedanje · IST · 7 h 55 min')
    const short=connection(a,{...b,departure:1200000},catalog.airports,lang)
    assert.ok(short.includes(words.minimum+' ≈ 60'))
    if(lang!=='en')assert.doesNotMatch([heading,short,...Object.values(words)].join(' '),/MCT|connection|airport change|terminal change|SkyObs estimate/i)
  }
})
