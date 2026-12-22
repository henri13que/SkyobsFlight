// Pure Rosaviatsia (@favt_info) public channel parser and cache.
// Never returns raw HTML to the browser — strictly sanitized plain text.

const RU_AIRPORT_PATTERNS = [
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
  ['OMS', /\bомск|\boms\b|\bunoo\b/i],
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
  ['NUX', /новый\s+уренгой|\bnux\b|\bussm\b/i],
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
]

const RESTRICTED_RE = /временн[а-яё]*\s+ограничен[а-яё]*\s+на\s+при[её]м|ограничен[а-яё]*\s+введен|закрыт\s+на\s+при[её]м|приостановлен[а-яё]*\s+при[её]м|не\s+принимает\s+и\s+не\s+отправляет/i
const LIFTED_RE = /ограничен[а-яё]*\s+снят|снят[а-яё]*\s+(?:временн[а-яё]*\s+)?ограничен|возобновил[а-яё]*\s+при[её]м|работает\s+в\s+штатном|штатном\s+режиме/i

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

export function classifyFavtText(text) {
  if (LIFTED_RE.test(text)) return 'lifted'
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

export function parseFavtHtml(html) {
  const src = String(html || '')
  if (!src) return []
  const blocks = src.split(/<div class="tgme_widget_message_wrap/i).slice(1)
  const items = []
  for (const block of blocks) {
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
  return items.slice(-25).reverse()
}

export function summarizeFavtByAirport(posts) {
  const byAirport = {}
  for (const post of posts || []) {
    for (const code of post.airports || []) {
      if (!byAirport[code]) {
        byAirport[code] = {
          state: post.state || 'info',
          text: String(post.text || '').slice(0, 280),
          at: post.at ?? null,
        }
      }
    }
  }
  return byAirport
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
    const res = await fetcher('https://t.me/s/favt_info', {
      method: 'GET',
      headers: { Accept: 'text/html', 'User-Agent': 'SkyObs/0.10' },
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'manual',
      referrerPolicy: 'no-referrer',
      signal: controller.signal,
    })
    if (res.type === 'opaqueredirect' || (res.status >= 300 && res.status < 400) || !res.ok) {
      return favtCache || { ok: false, fetchedAt: now, posts: [], byAirport: {} }
    }
    const html = (await res.text()).slice(0, 450000)
    const posts = parseFavtHtml(html)
    const data = {
      ok: posts.length > 0,
      fetchedAt: now,
      posts,
      byAirport: summarizeFavtByAirport(posts),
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
