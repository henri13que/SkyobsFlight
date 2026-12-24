// Pure Rosaviatsia (@favt_info) public channel parser and cache.
// Never returns raw HTML to the browser — strictly sanitized plain text.

const AIRPORT_NAMES = [
  ['SVO', /шереметьев|\bsvo\b|\buuee\b/i],
  ['DME', /домодедов|\bdme\b|\buudd\b/i],
  ['VKO', /внуков|\bvko\b|\buuww\b/i],
  ['ZIA', /жуковск|\bzia\b|\buubw\b/i],
  ['LED', /пулков|санкт-петербург|\bled\b|\bulli\b/i],
  ['AER', /сочи|адлер|\baer\b|\burss\b/i],
  ['KZN', /казан|\bkzn\b|\buwKD\b/i],
  ['SVX', /кольцов|екатеринбург|\bsvx\b|\bussS\b/i],
  ['OVB', /толмач[её]в|новосибирск|\bovb\b|\bunnt\b/i],
  ['KRR', /краснодар|пашковск|\bkrr\b|\burkk\b/i],
  ['ROV', /платов|ростов|\brov\b|\burrp\b/i],
  ['UFA', /(?<![а-яё])уф[аеыу](?![а-яё])|\bufa\b|\buwuu\b/i],
  ['KUF', /курумоч|самар|\bkuf\b|\buwww\b/i],
  ['MRV', /минеральн[а-яё]*\s+вод|\bmrv\b|\burmm\b/i],
  ['GOJ', /стригин|нижн[а-яё]*\s+новгород|\bgoj\b|\buwgg\b/i],
  ['KGD', /храбров|калининград|\bkgd\b|\bumkk\b/i],
  ['VOG', /гумрак|волгоград|\bvog\b|\burww\b/i],
  ['RTW', /гагарин|саратов|\brtw\b|\buwsg\b/i],
  ['GRV', /грозн|\bgrv\b|\burmg\b/i],
  ['MCX', /махачкал|уйташ|\bmcx\b|\burml\b/i],
  ['OGZ', /беслан|владикавказ|\bogz\b|\burmo\b/i],
  ['NAL', /нальчик|\bnal\b|\burmn\b/i],
  ['STW', /ставропол|\bstw\b|\burmt\b/i],
  ['ASF', /астрахан|\basf\b|\burwa\b/i],
  ['CEK', /челябинск|баландин|\bcek\b|\buscc\b/i],
  ['PEE', /больш[а-яё]*\s+савин|перм|\bpee\b|\buspp\b/i],
  ['TJM', /рощин|тюмен|\btjm\b|\bustr\b/i],
  ['OMS', /омск|\boms\b|\bunoo\b/i],
  ['KJA', /красноярск|\bkja\b|\bunkl\b/i],
  ['IKT', /иркутск|\bikt\b|\buiii\b/i],
  ['KHV', /хабаровск|\bkhv\b|\buhhh\b/i],
  ['VVO', /владивосток|кневич|\bvvo\b|\buhww\b/i],
  ['YKS', /якутск|\byks\b|\bueee\b/i],
  ['MMK', /мурманск|\bmmk\b|\bulmm\b/i],
  ['ARH', /талаг|архангельск|\barh\b|\bulaa\b/i],
  ['SCW', /сыктывкар|\bscw\b|\buuyy\b/i],
  ['IJK', /ижевск|\bijk\b|\busii\b/i],
  ['NBC', /бегишев|нижнекамск|\bnbc\b|\buwke\b/i],
  ['ULV', /баратаевк|ульяновск|\bulv\b|\buwll\b/i],
  ['CSY', /чебоксар|\bcsy\b|\buwks\b/i],
  ['SKX', /саранск|\bskx\b|\buwps\b/i],
  ['KLF', /калуг|грабцев|\bklf\b|\buubc\b/i],
  ['IAR', /туношн|ярославл|\biar\b|\buudl\b/i],
  ['VOZ', /воронеж|\bvoz\b|\buuoo\b/i],
  ['EGO', /белгород|\bego\b|\buuob\b/i],
  ['PKV', /псков|\bpkv\b|\buloo\b/i],
  ['PES', /петрозаводск|\bpes\b|\bulpb\b/i],
  ['SGC', /сургут|\bsgc\b|\bussr\b/i],
  ['NJC', /нижневартовск|\bnjc\b|\bussn\b/i],
  ['NUX', /нов[а-яё]+\s+уренго|\bnux\b|\bussm\b/i],
  ['TOF', /томск|богаш[её]в|\btof\b|\buntt\b/i],
  ['KEJ', /кемеров|\bkej\b|\bunee\b/i],
  ['BAX', /барнаул|\bbax\b|\bunbb\b/i],
  ['REN', /оренбург|\bren\b|\buwoo\b/i],
  ['OSW', /орск|\bosw\b|\buwor\b/i],
  ['ESL', /элист|\besl\b|\burwi\b/i],
  ['GDZ', /геленджик|\bgdz\b|\burkg\b/i],
  ['AAQ', /анап|витязев|\baaq\b|\burka\b/i],
  ['TBW', /тамбов|\btbw\b|\buuot\b/i],
  ['PEZ', /пенз|\bpez\b|\buwpp\b/i],
  ['HTA', /чит[аеуы](?![а-яё])|кадал|\bhta\b|\buiaa\b/i],
  ['TOX', /тобольск|\btox\b|\busto\b/i],
  ['KRO', /курган(?:а|е|у|ом)?(?![а-яё])|\bkro\b|\busuu\b/i],
  ['OVS', /советск(?:ий|ого|ом)(?![а-яё])|\bovs\b|\bushs\b/i],
  ['URJ', /ура[йяею](?![а-яё])|\burj\b|\bushu\b/i],
  ['KVX', /киров(?:а|е|у|ом)?(?![а-яё])|победилов|\bkvx\b|\buskk\b/i],
  ['MQF', /магнитогорск|\bmqf\b|\buscm\b/i],
  ['UUD', /улан-удэ|\buud\b|\buiuu\b/i],
  ['BQS', /благовещенск|\bbqs\b|\buhbb\b/i],
  ['GDX', /магадан|\bgdx\b|\buhmm\b/i],
  ['UUS', /южно-сахалинск|\buus\b|\buhss\b/i],
  ['HMA', /ханты-мансийск|\bhma\b|\bushh\b/i],
  ['NSK', /норильск|\bnsk\b|\buooo\b/i],
  ['CEE', /черепов[а-яё]*|\bcee\b|\bulwc\b/i],
]
// Other Russian airports, code=name|name. The same list is in the app: FavtNotices.kt.
const MORE_AIRPORT_NAMES = [
  'GSV=Саратов|Гагарин;ULY=Ульяновск|Ульяновск Восточный;UCT=Ухта;UUA=Бугульма;IWA=Иваново;KVK=Апатиты|Хибины;ABA=Абакан;ACS=Ачинск;ADH=Алдан;AMV=Амдерма',
  'BCX=Белорецк;BGN=Белая Гора;BTK=Братск;BVJ=Бованенково;BVV=Итуруп;BWO=Балаково;BZK=Брянск;CKH=Чокурдах;CSH=Соловки;CYX=Черский',
  'DEE=Менделеево|Южно-Курильск;DKS=Диксон;DYR=Анадырь;EIE=Енисейск;EIK=Ейск;EKS=Шахтёрск;ERG=Ербогачён;GDG=Магдагачи;GVN=Советская Гавань;GYG=Маган',
  'HTG=Хатанга;IAA=Игарка;IGT=Магас;IKS=Тикси;INA=Инта;IRM=Игрим;KCK=Киренск;KGP=Когалым;KKQ=Красноселькуп;KMW=Кострома;KPW=Кепервеем;KSZ=Котлас',
  'KXD=Кондинское;KXK=Комсомольск-на-Амуре;KYZ=Кызыл;LDG=Лешуконское;LNX=Смоленск;LPK=Липецк;MJZ=Мирный;NEF=Нефтекамск;NER=Нерюнгри|Чульман',
  'NFG=Нефтеюганск;NLI=Николаевск-на-Амуре;NNM=Нарьян-Мар;NOJ=Ноябрьск;NOZ=Новокузнецк|Спиченково;NYA=Нягань;NYM=Надым;NYR=Нюрба;ODO=Бодайбо;OEL=Орёл|Орла',
  'OHH=Оха;OHO=Охотск;OKT=Октябрьский;OLZ=Олёкминск;PEX=Печора;PKC=Петропавловск-Камчатский|Елизово;PVS=Провидения;PWE=Певек;PYJ=Полярный',
  'RGK=Горно-Алтайск;RYB=Рыбинск;RZN=Рязань;SBT=Сабетта;SLY=Салехард;SUY=Сунтар;SWT=Стрежевой;TGK=Таганрог;TGP=Подкаменная Тунгуска;THX=Туруханск',
  'TLK=Талакан;TQL=Тарко-Сале;TYD=Тында;UEN=Уренгой;UIK=Усть-Илимск;UKX=Усть-Кут;ULK=Ленск;UMS=Усть-Мая;URS=Курск;USK=Усинск;USR=Усть-Нера;UTS=Усть-Цильма',
  'VGD=Вологда;VKT=Воркута;VLU=Великие Луки;VUS=Великий Устюг;VYI=Вилюйск;YMK=Мыс Каменный;ZKP=Зырянка;ZZO=Зональное',
].join(';')
/** A name in any grammatical case, and never inside a longer word: "Орск" is not found in "Магнитогорск". */
const namePattern = name => name.split(/[\s-]+/).map(word =>
  (word.replace(/[аеёиоуыюяьй]+$/i, '') || word).replace(/[её]/gi, '[её]') + '[аеёиоуыюяьймхг]{0,3}').join('[\\s-]+') + '(?![а-яё])'
// A name must start a word, otherwise "указано" is read as Kazan and "Магнитогорск" as Orsk.
// JS \b ignores Cyrillic letters, so the check is added to every Russian alternative here.
const RU_AIRPORT_PATTERNS = AIRPORT_NAMES.map(([code, re]) =>
  [code, new RegExp(re.source.replace(/(^|\|)(?=[а-яё])/g, '$1(?<![а-яё])'), 'i')])
  .concat(MORE_AIRPORT_NAMES.split(';').map(row => {
    const [code, names] = row.split('=')
    return [code, new RegExp('(?<![а-яё])(?:' + names.split('|').map(namePattern).join('|') + ')', 'i')]
  }))

const APPROVAL_RE = /по\s+согласованию/i
const RESTRICTED_RE = /ков[её]р|введен[ыо](?![а-яё])|временн[а-яё]*\s+ограничен[а-яё]*\s+на\s+при[её]м|ограничен[а-яё]*\s+введен|закрыт\s+на\s+при[её]м|приостановлен[а-яё]*\s+при[её]м|не\s+принимает\s+и\s+не\s+отправляет/i
const LIFTED_RE = /(?<!не\s)(?<!будут\s)снят[ыо]?(?![а-яё])|ограничен[а-яё]*\s+снят|возобновил[а-яё]*\s+при[её]м|работает\s+в\s+штатном|штатном\s+режиме/i

function decodeEntities(raw) {
  return String(raw || '')
    .replace(/<br\s*\/?>/gi, '\n')
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/gi, ' ')
    .replace(/&amp;/gi, '&')
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&quot;/gi, '"')
    .replace(/&#39;|&apos;/gi, "'")
    .replace(/&#x([0-9a-f]+);/gi, (_, h) => {
      const n = parseInt(h, 16)
      return Number.isFinite(n) && n > 0 && n <= 0x10ffff ? String.fromCodePoint(n) : ''
    })
    .replace(/&#(\d+);/g, (_, d) => {
      const n = parseInt(d, 10)
      return Number.isFinite(n) && n > 0 && n <= 0x10ffff ? String.fromCodePoint(n) : ''
    })
    .replace(/[ \t]+/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}

// "СНЯТЫ ограничения на выпуск. Ограничения на прием введены": departures are open, arrivals are not.
const PARTIAL_RE = /снят[ыо]?\s+(?:временн[а-яё]*\s+)?ограничен[а-яё]*\s*на\s+выпуск[\s\S]*ограничен[а-яё]*\s+на\s+при[её]м\s+введен/i
// The channel sometimes reopens an airport by editing the original post: "UPD: аэропорт открыт".
const REOPENED_RE = /аэропорт[а-яё]*\s+(?:снова\s+)?открыт[ыо]?(?![а-яё])/i

/** Departures are allowed again while arrivals are still restricted. */
export function isFavtPartial(text) {
  return PARTIAL_RE.test(text)
}

export function classifyFavtText(text) {
  if (isFavtPartial(text)) return 'restricted'
  if (REOPENED_RE.test(text)) return 'lifted'
  if (LIFTED_RE.test(text)) return 'lifted'
  if (APPROVAL_RE.test(text)) return 'approval'
  if (RESTRICTED_RE.test(text)) return 'restricted'
  return 'info'
}

export function matchFavtAirports(text) {
  const found = []
  const seen = new Set()
  for (const [code, re] of RU_AIRPORT_PATTERNS) {
    if (seen.has(code)) continue
    if (re.test(text)) {
      seen.add(code)
      found.push(code)
    }
  }
  return found
}

export function parseFavtHtml(html, limit = 25) {
  const src = String(html || '')
  if (!src) return []
  const blocks = src.split(/<div class="tgme_widget_message_wrap/i).slice(1)
  const items = []
  for (const raw of blocks) {
    // Restrictions are lifted in a reply that quotes the original post. The quote comes first and must not be read.
    const block = raw.replace(/<a class="tgme_widget_message_reply[\s\S]*?<\/a>/gi, '')
    const textMatch = block.match(/<div class="tgme_widget_message_text[^"]*"[^>]*>([\s\S]*?)<\/div>/i)
    if (!textMatch) continue
    const text = decodeEntities(textMatch[1]).slice(0, 600)
    if (!text) continue
    const timeMatch = block.match(/<time[^>]+datetime="([^"]+)"/i)
    const parsedTime = timeMatch ? Date.parse(timeMatch[1]) : NaN
    const airports = matchFavtAirports(text)
    const state = classifyFavtText(text)
    items.push({
      text,
      at: Number.isFinite(parsedTime) ? parsedTime : null,
      state,
      airports,
    })
  }
  return items.slice(-limit).reverse()
}

export function summarizeFavtByAirport(posts, now = Date.now()) {
  const byAirport = {}
  for (const post of posts || []) {
    // An old post says nothing about today. The lifting may be older than the pages that were read.
    if (post.at != null && now - post.at > COVER_MS) continue
    for (const code of post.airports || []) {
      // Newest first. A general notice must not hide an earlier restriction or its lifting.
      if (!byAirport[code] || (byAirport[code].state === 'info' && post.state && post.state !== 'info')) {
        byAirport[code] = {
          state: post.state || 'info',
          ...(isFavtPartial(post.text) ? { partial: true } : {}),
          text: String(post.text || '').slice(0, 280),
          at: post.at ?? null,
        }
      }
    }
  }
  return byAirport
}

// One page of the channel holds about 20 posts, which a busy night fills in a few hours.
// Older pages are read until the posts cover this period, so that a restriction still in force is not missed.
const COVER_MS = 24 * 3600000
const MAX_PAGES = 5

/** Id of the oldest post on the page, for the ?before= link to the previous page. */
export function oldestFavtPostId(html) {
  const ids = [...String(html || '').matchAll(/data-post="favt_info\/(\d+)"/gi)].map(m => Number(m[1]))
  return ids.length ? Math.min(...ids) : null
}

let favtCache = null
let favtFetchedAt = 0

export async function fetchFavtFeed(fetcher = fetch, now = Date.now()) {
  if (favtCache && now - favtFetchedAt >= 0 && now - favtFetchedAt < 300000) {
    return favtCache
  }
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 8000)
  try {
    const page = before => fetcher('https://t.me/s/favt_info' + (before ? '?before=' + before : ''), {
      method: 'GET',
      headers: { Accept: 'text/html', 'User-Agent': 'SkyObs/0.10' },
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'manual',
      referrerPolicy: 'no-referrer',
      signal: controller.signal,
    })
    const res = await page()
    if (res.type === 'opaqueredirect' || (res.status >= 300 && res.status < 400) || !res.ok) {
      return favtCache || { ok: false, fetchedAt: now, posts: [], byAirport: {} }
    }
    const html = (await res.text()).slice(0, 450000)
    const all = parseFavtHtml(html, 200)
    let before = oldestFavtPostId(html)
    for (let n = 1; n < MAX_PAGES && before > 1 && all.length; n++) {
      const oldest = all.findLast(p => p.at != null)?.at
      if (oldest == null || now - oldest >= COVER_MS) break
      try {
        const older = await page(before)
        if (!older.ok) break
        const olderHtml = (await older.text()).slice(0, 450000)
        const next = oldestFavtPostId(olderHtml)
        if (!next || next >= before) break
        all.push(...parseFavtHtml(olderHtml, 200))
        before = next
      } catch { break }
    }
    const posts = all.slice(0, 25)
    const data = {
      ok: posts.length > 0,
      fetchedAt: now,
      posts,
      byAirport: summarizeFavtByAirport(all, now),
    }
    if (data.ok) {
      favtCache = data
      favtFetchedAt = now
    }
    return data
  } catch {
    return favtCache || { ok: false, fetchedAt: now, posts: [], byAirport: {} }
  } finally {
    clearTimeout(timer)
  }
}

export function isRussianAirport(code) {
  const c = String(code || '').trim().toUpperCase()
  return RU_AIRPORT_PATTERNS.some(([iata]) => iata === c)
}

export function resetFavtCacheForTest() {
  favtCache = null
  favtFetchedAt = 0
}
