import {cityLabel,airportWarningLabel} from './i18n.mjs'
// Shared interactive airport card used in the main app, Telegram Mini App, and client /track pages.
// Features: live ticking airport clock, interactive OSM terminal map (zoom + drag),
// live daylight sun arc, rich WuDailyForecast weather + SVG wind compass + AQI + NOAA Aurora,
// clickable 5-day forecast, Rosaviatsia status badge (RU), and official board links.

import { wall, friendlyTimeZone } from './routes.mjs'
import { countryForAirport, formatCountryTip, isRuAirportCode } from './country-info.mjs'
import { fetchAirportForecast, fetchAirportAirQuality, fetchAuroraChance } from './live-extras.mjs'
import { intlLocale, resolveLang, tr } from './i18n.mjs'
import { wmoWeatherPair } from './terms.mjs'

export const OFFICIAL_BOARD_URLS = {
  SVO: 'https://www.svo.aero/ru/timetable/today', DME: 'https://www.dme.ru/flight/live-board/', VKO: 'https://www.vnukovo.ru/ru/for-passengers/flights/',
  ZIA: 'https://zia.aero/passengers/flights/', LED: 'https://pulkovoairport.ru/passengers/timetable/', AER: 'https://aer.aero/passengers/online-tablo/',
  KZN: 'https://kazan.aero/for-passengers-and-guests/online-tablo/', SVX: 'https://svx.aero/passengers/online-tablo/', OVB: 'https://tolmachevo.ru/passengers/information/timetable/',
  KRR: 'https://krr.aero/', ROV: 'https://rov.aero/passengers/online-tablo/', UFA: 'https://www.airportufa.ru/passengers/online-tablo/',
  KUF: 'https://kuf.aero/passengers/online-tablo/', MRV: 'https://mvairport.ru/passengers/online-tablo/', GOJ: 'https://goj.aero/passengers/online-tablo/',
  KGD: 'https://kgdavia.ru/passengers/online-tablo/', IST: 'https://www.istairport.com/en/flights/flight-info/', SAW: 'https://www.sabihagokcen.aero/flight-info',
  DXB: 'https://www.dubaiairports.ae/flight-status', AUH: 'https://www.zayedinternationalairport.ae/en/flight-status', DOH: 'https://dohahamadairport.com/airlines/flight-status',
  LHR: 'https://www.heathrow.com/departures', LGW: 'https://www.gatwickairport.com/flights/', CDG: 'https://www.parisaeroport.fr/en/passengers/flights/arrivals-departures',
  AMS: 'https://www.schiphol.nl/en/departures/', FRA: 'https://www.frankfurt-airport.com/en/flights-and-transfer/departures.html',
  JFK: 'https://www.jfkairport.com/', LAX: 'https://www.flylax.com/', HND: 'https://tokyo-haneda.com/en/flight/flightInfo_int.html',
  SIN: 'https://www.changiairport.com/en/flights.html', HKG: 'https://www.hongkongairport.com/en/flights/', BKK: 'https://suvarnabhumi.airportthai.co.th/',
  AYT: 'https://www.antalya-airport.aero/passengers-visitors/flight-info/domestic-arrivals',
}

function el(parent, tag, text = '', cls = '') {
  const node = document.createElement(tag)
  if (text) node.textContent = text
  if (cls) node.className = cls
  parent.append(node)
  return node
}

function regionNameFor(iso, lang) {
  if (!/^[A-Z]{2}$/.test(iso || '')) return ''
  try { return new Intl.DisplayNames(intlLocale(lang), { type: 'region' }).of(iso) || '' } catch { return '' }
}

// live-extras returns Russian labels, and the weather cache is shared across languages.
const WIND_EN = { 'С': 'N', 'СВ': 'NE', 'В': 'E', 'ЮВ': 'SE', 'Ю': 'S', 'ЮЗ': 'SW', 'З': 'W', 'СЗ': 'NW' }
const AQI_EN = { 'Хороший': 'Good', 'Удовлетв.': 'Fair', 'Средний': 'Moderate', 'Плохой': 'Poor', 'Очень плохой': 'Very poor' }

function windDirLabel(ruDir, lang) {
  if (!ruDir) return ''
  const enDir = WIND_EN[ruDir] || ruDir
  return tr(ruDir, enDir, lang)
}

function aqiLabelFor(ruLabel, lang) {
  if (!ruLabel) return ''
  const enLabel = AQI_EN[ruLabel] || ruLabel
  return tr(ruLabel, enLabel, lang)
}

function wmoInfo(code, lang) {
  const [glyph, ru, en] = wmoWeatherPair(code)
  if (!glyph) return ['·', '']
  return [glyph, tr(ru, en, lang)]
}

function lon2tileX(lon, z) { return ((lon + 180) / 360) * (1 << z) }
function lat2tileY(lat, z) {
  const r = (lat * Math.PI) / 180
  return ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * (1 << z)
}

function buildInteractiveMap(container, lat, lon, code, lang) {
  let zoom = 13
  let centerLat = lat
  let centerLon = lon
  let mode = 'sat' // 'sat' = Esri World_Imagery (no-referrer safe), 'map' = OSM (origin referrer) with Esri street fallback
  const box = el(container, 'div', '', 'apMiniMap')
  const tiles = el(box, 'div', '', 'apTileLayer')
  const pin = el(box, 'div', '', 'apPin')
  el(pin, 'span', code)

  const controls = el(box, 'div', '', 'apMapBtns')
  const zoomIn = el(controls, 'button', '+', 'apMapBtn')
  const zoomOut = el(controls, 'button', '−', 'apMapBtn')
  const recenter = el(controls, 'button', '◎', 'apMapBtn')
  const layerBtn = el(controls, 'button', '🗺', 'apMapBtn')
  zoomIn.type = zoomOut.type = recenter.type = layerBtn.type = 'button'
  zoomIn.ariaLabel = tr('Приблизить', 'Zoom in', lang)
  zoomOut.ariaLabel = tr('Отдалить', 'Zoom out', lang)
  recenter.ariaLabel = tr('Центрировать на аэропорте', 'Center on airport', lang)
  layerBtn.ariaLabel = tr('Спутник / схема', 'Switch satellite / map', lang)

  const attr = el(box, 'a', '© Esri', 'apMapAttr')
  attr.href = `https://www.openstreetmap.org/#map=${zoom}/${lat.toFixed(4)}/${lon.toFixed(4)}`
  attr.target = '_blank'
  attr.rel = 'noreferrer'

  const paint = () => {
    const w = box.clientWidth || 380
    const h = box.clientHeight || 190
    const cx = lon2tileX(centerLon, zoom) * 256
    const cy = lat2tileY(centerLat, zoom) * 256
    const maxTile = 1 << zoom
    const minX = Math.floor((cx - w / 2) / 256)
    const maxX = Math.floor((cx + w / 2) / 256)
    const minY = Math.max(0, Math.floor((cy - h / 2) / 256))
    const maxY = Math.min(maxTile - 1, Math.floor((cy + h / 2) / 256))
    tiles.replaceChildren()
    for (let ty = minY; ty <= maxY; ty++) {
      for (let tx = minX; tx <= maxX; tx++) {
        const wx = ((tx % maxTile) + maxTile) % maxTile
        const img = new Image()
        img.alt = ''
        img.draggable = false
        if (mode === 'sat') {
          img.referrerPolicy = 'no-referrer'
          img.src = `https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${zoom}/${ty}/${wx}`
        } else {
          img.referrerPolicy = 'origin'
          img.src = `https://tile.openstreetmap.org/${zoom}/${wx}/${ty}.png`
          img.onerror = () => {
            img.onerror = null
            img.referrerPolicy = 'no-referrer'
            img.src = `https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/${zoom}/${ty}/${wx}`
          }
        }
        img.style.left = Math.round(tx * 256 - (cx - w / 2)) + 'px'
        img.style.top = Math.round(ty * 256 - (cy - h / 2)) + 'px'
        tiles.append(img)
      }
    }
    const px = lon2tileX(lon, zoom) * 256 - (cx - w / 2)
    const py = lat2tileY(lat, zoom) * 256 - (cy - h / 2)
    pin.style.left = Math.round(px) + 'px'
    pin.style.top = Math.round(py) + 'px'
    attr.textContent = mode === 'sat' ? '© Esri' : '© OSM'
    attr.href = mode === 'sat'
      ? `https://www.google.com/maps/@${centerLat.toFixed(4)},${centerLon.toFixed(4)},${zoom}z/data=!3m1!1e3`
      : `https://www.openstreetmap.org/#map=${zoom}/${centerLat.toFixed(4)}/${centerLon.toFixed(4)}`
    layerBtn.textContent = mode === 'sat' ? '🗺' : '🛰'
  }

  zoomIn.onclick = () => { if (zoom < 16) { zoom++; paint() } }
  zoomOut.onclick = () => { if (zoom > 9) { zoom--; paint() } }
  recenter.onclick = () => { centerLat = lat; centerLon = lon; zoom = 13; paint() }
  layerBtn.onclick = () => { mode = mode === 'sat' ? 'map' : 'sat'; paint() }

  let drag = null
  box.addEventListener('pointerdown', e => {
    if (e.target.closest('button,a')) return
    drag = { x: e.clientX, y: e.clientY, tx: lon2tileX(centerLon, zoom) * 256, ty: lat2tileY(centerLat, zoom) * 256 }
    box.setPointerCapture?.(e.pointerId)
  })
  box.addEventListener('pointermove', e => {
    if (!drag) return
    const scale = 256 * (1 << zoom)
    const nx = drag.tx - (e.clientX - drag.x)
    const ny = Math.max(0, Math.min(scale, drag.ty - (e.clientY - drag.y)))
    centerLon = (nx / scale) * 360 - 180
    const n = Math.PI - (2 * Math.PI * ny) / scale
    centerLat = (180 / Math.PI) * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)))
    paint()
  })
  const stopDrag = () => { drag = null }
  box.addEventListener('pointerup', stopDrag)
  box.addEventListener('pointercancel', stopDrag)
  requestAnimationFrame(paint)
}

function buildDaylightArc(container, sunriseIso, sunsetIso, zone, lang) {
  const en = lang !== 'ru'
  const timeOf = iso => {
    const m = /T(\d{2}:\d{2})/.exec(String(iso || ''))
    return m ? m[1] : ''
  }
  const sr = timeOf(sunriseIso), ss = timeOf(sunsetIso)
  if (!sr || !ss) return
  const toMin = t => Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5))
  const nowStr = wall(Date.now(), zone).slice(11)
  const srM = toMin(sr), ssM = toMin(ss), nowM = toMin(nowStr)
  const span = Math.max(1, ssM - srM)
  const durH = Math.floor(span / 60), durM = span % 60
  const durTxt = `${durH} ${tr('ч', 'h', lang)} ${durM} ${tr('мин', 'm', lang)}`

  const wrap = el(container, 'div', '', 'apSunArc')
  const head = el(wrap, 'div', '', 'apSunHead')
  el(head, 'strong', friendlyTimeZone(zone, Date.now(), lang) || tr('местное время', 'Local time', lang))
  el(head, 'small', `${tr('Сейчас', 'Now', lang)} ${nowStr}`)

  const pill = el(wrap, 'div', '', 'apSunPill')
  el(pill, 'span', tr('Световой день', 'Daylight', lang))
  el(pill, 'strong', durTxt)

  const track = el(wrap, 'div', '', 'apSunTrack')
  const fill = el(track, 'div', '', 'apSunFill')
  fill.style.left = `${(srM / 1440 * 100).toFixed(2)}%`
  fill.style.width = `${(Math.max(0, ssM - srM) / 1440 * 100).toFixed(2)}%`
  const marker = el(track, 'div', '', 'apSunNow')
  marker.style.left = `${(Math.max(0, Math.min(1440, nowM)) / 1440 * 100).toFixed(2)}%`

  const foot = el(wrap, 'div', '', 'apSunFoot')
  el(foot, 'small', '00:00')
  el(foot, 'small', `☀↑ ${sr}`, 'sunTime')
  el(foot, 'small', `☀↓ ${ss}`, 'sunTime')
  el(foot, 'small', '24:00')
}

const airportWxCache = new Map()
let activeClockTimer = null

const FAVT_FRESH_MS = 30 * 60000

/** Short Rosaviatsia state of an airport: open, approval, closed, unknown, or null when there is nothing to show. */
export function favtBriefState(favt, code, catalog, now = Date.now()) {
  const c = String(code || '').trim().toUpperCase()
  const covered = isRuAirportCode(c)
  if (!favt?.loaded || (!covered && catalog?.airports?.[c]?.[6] !== 'RU')) return null
  // Old data or an airport that the channel parser does not know must never look like "no restrictions".
  if (!covered || !favt.fetchedAt || now - favt.fetchedAt > FAVT_FRESH_MS) return 'unknown'
  const state = favt.byAirport?.[c]?.state
  return state === 'restricted' ? 'closed' : state === 'approval' ? 'approval' : 'open'
}

/** One line under the route: a blinking dot and a short text for each Russian end of the flight. */
export function renderFavtBrief(parent, { favt, from, to, catalog, en = false, lang = null, departed = false, landed = false }) {
  const activeLang = resolveLang(lang ?? en)
  const label = {
    open: tr('Без ограничений', 'No restrictions', activeLang),
    approval: tr('По согласованию', 'By approval', activeLang),
    closed: tr('Ограничения', 'Restrictions', activeLang),
    unknown: tr('Нет данных', 'No data', activeLang),
  }
  const ends = [[from, 'from', departed || landed], [to, 'to', landed]]
    .map(([code, side, done]) => [code, side, done ? null : favtBriefState(favt, code, catalog)])
    .filter(([, , state]) => state)
  if (!ends.length) return null
  const row = el(parent, 'div', '', 'favtBrief')
  for (const [code, side, state] of ends) {
    const item = el(row, 'span', '', 'favtState ' + state + ' ' + side)
    item.title = tr('Росавиация (@favt_info) · ', 'Rosaviatsia (@favt_info) · ', activeLang) + code
    el(item, 'i', '', 'favtDot').ariaHidden = 'true'
    el(item, 'span', code + ' · ' + label[state])
  }
  return row
}

export function openRichAirportDialog({ code, catalog, en = false, lang = null, favtNotice = null, onOpenBoard = null, onInsights = null }) {
  const activeLang = resolveLang(lang ?? en)
  const nonRu = activeLang !== 'ru'
  const loc = intlLocale(activeLang)
  const p = catalog?.airports?.[code]
  const dlg = document.getElementById('airportInfo')
  if (!p || !dlg) return
  if (activeClockTimer) { clearInterval(activeClockTimer); activeClockTimer = null }

  const ru = catalog?.ru?.[code]
  const city = cityLabel(catalog,code,activeLang) || code
  const name = nonRu ? (p[1] || '') : (ru?.[1] || p[1] || '')
  const z = p[2] || 'UTC', lat = p[3], lon = p[4], icao = p[5] || '—', country = p[6] || '—', region = p[7] || '—'

  dlg.replaceChildren()
  const top = el(dlg, 'div', '', 'bar keyTitle')
  const titleWrap = el(top, 'div', '')
  el(titleWrap, 'h2', `${city} (${code})`, '')
  const closeBtn = el(top, 'button', '×', 'quiet')
  closeBtn.type = 'button'
  closeBtn.id = 'closeAirport'
  closeBtn.ariaLabel = tr('Закрыть', 'Close', activeLang)
  closeBtn.onclick = () => dlg.close()

  dlg.onclose = () => { if (activeClockTimer) { clearInterval(activeClockTimer); activeClockTimer = null } }

  const subRow = el(dlg, 'div', '', 'apHeroSub')
  const nameTxt = name && name !== city ? name + (p[1] && p[1] !== name ? ' · ' + p[1] : '') : (p[1] || '')
  if (nameTxt) el(subRow, 'span', nameTxt, 'muted')
  const tip = formatCountryTip(code, country, loc)
  if (tip) el(subRow, 'span', tip, 'apCountryPill')

  // Live ticking airport clock bar
  const clockBar = el(dlg, 'div', '', 'apLiveClock')
  const clockTime = el(clockBar, 'strong', '')
  clockTime.style.whiteSpace = 'nowrap'
  const clockMeta = el(clockBar, 'small', friendlyTimeZone(z, Date.now(), activeLang))
  const tick = () => {
    const w = wall(Date.now(), z)
    const sec = new Date().toLocaleTimeString('ru', { timeZone: z, second: '2-digit' }).padStart(2, '0')
    clockTime.textContent = `${w.slice(11)}:${sec}`
    clockMeta.textContent = `${w.slice(8, 10)}.${w.slice(5, 7)} · ${friendlyTimeZone(z, Date.now(), activeLang)}`
  }
  tick()
  activeClockTimer = setInterval(() => { if (dlg.open) tick() }, 1000)

  // Interactive tabs: Обзор | Погода | Табло
  const tabBar = el(dlg, 'div', '', 'apTabs')
  const bodyOverview = el(dlg, 'div', '', 'apTabBody')
  const bodyWeather = el(dlg, 'div', '', 'apTabBody')
  const bodyBoard = el(dlg, 'div', '', 'apTabBody')
  bodyWeather.hidden = true
  bodyBoard.hidden = true

  const tabDefs = [
    ['overview', tr('Обзор', 'Overview', activeLang), bodyOverview],
    ['weather', tr('Погода', 'Weather', activeLang), bodyWeather],
    ['board', tr('Табло', 'Board', activeLang), bodyBoard],
  ]
  const tabBtns = {}
  const switchApTab = id => {
    for (const [k, , sec] of tabDefs) {
      sec.hidden = k !== id
      tabBtns[k].setAttribute('aria-pressed', String(k === id))
    }
  }
  for (const [k, label] of tabDefs) {
    const b = el(tabBar, 'button', label, '')
    b.type = 'button'
    tabBtns[k] = b
    b.onclick = () => switchApTab(k)
  }
  switchApTab('overview')

  // --- TAB 1: OVERVIEW (Interactive OSM map + Daylight arc + Rosaviatsia + 2x3 tiles) ---
  if (Number.isFinite(lat) && Number.isFinite(lon)) {
    buildInteractiveMap(bodyOverview, lat, lon, code, activeLang)
  }
  const sunSlot = el(bodyOverview, 'div', '')
  if (favtNotice) {
    const fBox = el(bodyOverview, 'div', '', 'apFavtBox ' + (favtNotice.state || 'info'))
    const head = favtNotice.state === 'approval'
      ? tr('⚠️ Росавиация: рейсы по согласованию', '⚠️ Rosaviatsia: flights by approval', activeLang)
      : favtNotice.state === 'restricted'
      ? tr('⚠️ Росавиация: действуют ограничения', '⚠️ Rosaviatsia: restrictions active', activeLang)
      : favtNotice.state === 'lifted'
        ? tr('✅ Росавиация: ограничения сняты', '✅ Rosaviatsia: restrictions lifted', activeLang)
        : tr('ℹ️ Росавиация (@favt_info)', 'ℹ️ Rosaviatsia (@favt_info)', activeLang)
    el(fBox, 'strong', head)
    if (favtNotice.text) el(fBox, 'small', favtNotice.text.slice(0, 220)).translate = false
  }
  const countryName = (nonRu ? regionNameFor(country, activeLang) : countryForAirport(code, country)?.name) || country
  const tiles = el(bodyOverview, 'div', '', 'airportTiles')
  for (const [lbl, val] of [
    ['IATA / ICAO', `${code} / ${icao}`],
    [tr('Страна', 'Country', activeLang), countryName],
    [tr('Регион', 'Region', activeLang), region],
    [tr('Координаты', 'Coordinates', activeLang), Number.isFinite(lat) && Number.isFinite(lon) ? `${lat.toFixed(3)}, ${lon.toFixed(3)}` : '—'],
  ]) {
    const cell = el(tiles, 'div', '')
    el(cell, 'small', lbl)
    el(cell, 'strong', val)
  }
  const offUrl = OFFICIAL_BOARD_URLS[code]
  if(/^[A-Z]{2}$/.test(country)&&country!=='RU')onInsights?.(bodyOverview,{station:code})
  const quickActs = el(bodyOverview, 'div', '', 'actions')
  if (Number.isFinite(lat) && Number.isFinite(lon)) {
    const gm = el(quickActs, 'a', 'Google Maps ↗', 'apPillLink')
    gm.href = `https://www.google.com/maps/search/?api=1&query=${lat},${lon}`
    gm.target = '_blank'; gm.rel = 'noreferrer'
  }

  // --- TAB 2: WEATHER (Full WuDailyForecast + interactive 5-day selector + wind compass) ---
  const wxStatus = el(bodyWeather, 'p', tr('Загружаю погоду, воздух и прогноз…', 'Loading live weather…', activeLang), 'muted')
  const wxContent = el(bodyWeather, 'div', '')

  // --- TAB 3: BOARD ---
  if (onOpenBoard) {
    const searchBtn = el(bodyBoard, 'button', tr('Открыть табло в поиске', 'Open board in Search', activeLang), '')
    searchBtn.type = 'button'
    searchBtn.onclick = () => { dlg.close(); onOpenBoard(code) }
  }
  if (offUrl) {
    const link = el(bodyBoard, 'a', tr('Официальное онлайн-табло аэропорта ↗', 'Official airport timetable ↗', activeLang), 'apPillLink')
    link.href = offUrl; link.target = '_blank'; link.rel = 'noreferrer'
  } else {
    el(bodyBoard, 'p', tr('В справочнике пока нет прямой ссылки на табло этого аэропорта.', 'No official board link in directory.', activeLang), 'muted')
  }
  if (favtNotice?.text) {
    const card = el(bodyBoard, 'div', '', 'apFavtBox ' + (favtNotice.state || 'info'))
    el(card, 'strong', tr('Последнее сообщение @favt_info', 'Latest @favt_info message', activeLang))
    el(card, 'small', favtNotice.text).translate = false
  }

  const paintWeather = (days, aqi, aurora) => {
    wxStatus.hidden = true
    wxContent.replaceChildren()
    sunSlot.replaceChildren()
    if (days?.[0]?.sunrise && days?.[0]?.sunset) {
      buildDaylightArc(sunSlot, days[0].sunrise, days[0].sunset, z, activeLang)
    }
    const decimal = value => airportDecimal(value,activeLang)
    const cur = days?.current
    if (cur) {
      const [glyph, desc] = wmoInfo(cur.code, activeLang)
      const hero = el(wxContent, 'div', '', 'apWxHero')
      el(hero, 'span', glyph, 'apWxGlyph')
      const mid = el(hero, 'div', '')
      el(mid, 'strong', cur.temp != null ? `${cur.temp > 0 ? '+' : ''}${cur.temp}°C` : '—')
      el(mid, 'small', [desc, cur.feelsLike != null ? `${tr('Ощущ.', 'Feels', activeLang)} ${cur.feelsLike > 0 ? '+' : ''}${cur.feelsLike}°` : ''].filter(Boolean).join(' · '))
      if (cur.windMs != null) {
        const wBox = el(hero, 'div', '', 'apWindPill')
        el(wBox, 'strong', airportWarningLabel('wind',activeLang)+' '+`${cur.windMs}${cur.gustMs != null && cur.gustMs > cur.windMs ? `–${cur.gustMs}` : ''} ${tr('м/с', 'm/s', activeLang)}`)
        if (cur.windDir) el(wBox, 'small', windDirLabel(cur.windDir, activeLang))
      }
      const grid = el(wxContent, 'div', '', 'airportTiles')
      const items = []
      if (cur.pressureMmHg != null) items.push([tr('Давление', 'Pressure', activeLang), `${cur.pressureMmHg} ${tr('мм рт. ст.', 'mmHg', activeLang)}`])
      if (cur.humidity != null) items.push([tr('Влажность', 'Humidity', activeLang), `${cur.humidity}%`])
      if (cur.cloudCover != null) items.push([tr('Облачность', 'Cloud cover', activeLang), `${cur.cloudCover}%`])
      if (cur.precipMm != null) items.push([tr('Осадки сейчас', 'Precipitation', activeLang), `${decimal(cur.precipMm)} ${tr('мм', 'mm', activeLang)}`])
      if (aqi?.aqi != null) items.push([tr('Качество воздуха', 'Air quality', activeLang), `AQI ${aqi.aqi} · ${aqiLabelFor(aqi.label, activeLang)}`])
      if (aqi?.pm25 != null) items.push(['PM2.5', `${decimal(aqi.pm25)} µg/m³`])
      if (aqi?.pollenPeak != null) items.push([tr('Пыльца', 'Pollen', activeLang), `${aqi.pollenPeak} ${tr('/м³', '/m³', activeLang)}`])
      if (aurora != null) items.push([tr('Северное сияние', 'Aurora (NOAA)', activeLang), `~${aurora}%`])
      for (const [lbl, val] of items) {
        const cell = el(grid, 'div', '')
        el(cell, 'small', lbl)
        el(cell, 'strong', val)
      }
    }
    if (days?.length) {
      el(wxContent, 'h3', tr('Прогноз на 5 дней (нажмите на день)', '5-day forecast (tap a day)', activeLang), 'apSubTitle')
      const row = el(wxContent, 'div', '', 'forecastRow')
      const detail = el(wxContent, 'div', '', 'apDayDetail')
      let selected = 0
      const paintDayDetail = idx => {
        selected = idx
        Array.from(row.children).forEach((ch, i) => ch.classList.toggle('active', i === idx))
        const d = days[idx]
        const [g, desc] = wmoInfo(d.code, activeLang)
        const dt = new Date(d.date + 'T12:00:00Z').toLocaleDateString(loc, { timeZone: 'UTC', weekday: 'short', day: 'numeric', month: 'long' })
        detail.replaceChildren()
        el(detail, 'strong', `${g} ${dt} · ${desc}`)
        const parts = []
        if (d.precip != null) parts.push(`${tr('Вероятность осадков', 'Precip', activeLang)}: ${d.precip}%`)
        if (d.rainMm >= 0.5) parts.push(`${tr('Дождь', 'Rain', activeLang)}: ${decimal(d.rainMm)} ${tr('мм', 'mm', activeLang)}`)
        if (d.snowCm >= 0.5) parts.push(`${tr('Снег', 'Snow', activeLang)}: ${decimal(d.snowCm)} ${tr('см', 'cm', activeLang)}`)
        if (d.gustMs != null) parts.push(`${tr('Порывы', 'Gusts', activeLang)}: ${d.gustMs} ${tr('м/с', 'm/s', activeLang)}`)
        if (d.uvMax != null) parts.push(`UV max: ${decimal(d.uvMax)}`)
        el(detail, 'small', parts.join(' · ') || '—')
      }
      days.forEach((d, idx) => {
        const [g] = wmoInfo(d.code, activeLang)
        const box = el(row, 'button', '', 'forecastDay')
        box.type = 'button'
        el(box, 'span', new Date(d.date + 'T12:00:00Z').toLocaleDateString(loc, { timeZone: 'UTC', day: 'numeric', month: 'short' }))
        el(box, 'div', g, 'fGlyph')
        el(box, 'strong', `${d.max != null ? d.max + '°' : '—'} / ${d.min != null ? d.min + '°' : '—'}`)
        el(box, 'span', d.precip != null ? `${d.precip}%` : '—')
        box.onclick = () => paintDayDetail(idx)
      })
      buildDailyOverlayChart(wxContent, days)
      paintDayDetail(selected)
    }
    el(wxContent, 'small', 'Open-Meteo · CC BY 4.0 · NOAA SWPC', 'muted')
  }

  function buildDailyOverlayChart(container, days) {
    if (!days || days.length < 2) return
    const all = days.flatMap(d => [d.max, d.min]).filter(v => v != null)
    if (!all.length) return
    const W = 340, H = 92, padT = 18, padB = 18, plotH = H - padT - padB
    const hi = Math.max(...all), lo = Math.min(...all), span = Math.max(3, hi - lo)
    const colW = W / days.length
    const yFor = t => padT + (1 - (t - lo) / span) * plotH
    const ns = 'http://www.w3.org/2000/svg'
    const svg = document.createElementNS(ns, 'svg')
    svg.setAttribute('viewBox', `0 0 ${W} ${H}`)
    svg.setAttribute('class', 'apForecastChart')
    svg.style.width = '100%'
    svg.style.height = '92px'
    svg.style.marginTop = '6px'
    const add = (tag, attrs, text) => {
      const n = document.createElementNS(ns, tag)
      for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, String(v))
      if (text != null) n.textContent = text
      svg.appendChild(n)
      return n
    }
    for (let i = 1; i < days.length; i++) {
      add('line', { x1: i * colW, y1: 8, x2: i * colW, y2: H - 10, stroke: 'currentColor', 'stroke-opacity': 0.14, 'stroke-width': 1 })
    }
    const maxWater = Math.max(4, ...days.map(d => (d.rainMm || 0) + (d.snowCm || 0) * 1.2))
    const barW = Math.max(8, Math.min(20, colW * 0.34))
    days.forEach((d, idx) => {
      const pct = Math.max(0, Math.min(100, d.precip || 0))
      const water = (d.rainMm || 0) + (d.snowCm || 0) * 1.2
      if (pct > 0 || water >= 0.2) {
        const share = Math.max((pct / 100) * 0.65, Math.min(1, water / maxWater) * 0.85)
        const bh = Math.max(4, share * plotH * 0.72)
        const cx = (idx + 0.5) * colW
        const isSnow = (d.snowCm || 0) >= 0.2
        add('rect', { x: cx - barW / 2, y: H - padB - bh, width: barW, height: bh, rx: 3, fill: isSnow ? '#9ec5fe' : 'var(--accent)', opacity: 0.42 })
        if (pct >= 15) add('text', { x: cx, y: H - 4, 'text-anchor': 'middle', 'font-size': 9.5, fill: 'var(--accent)' }, `${pct}%`)
      }
    })
    const smoothD = pts => {
      if (!pts.length) return ''
      let d = `M ${pts[0].x} ${pts[0].y}`
      for (let i = 0; i < pts.length - 1; i++) {
        const mx = (pts[i].x + pts[i + 1].x) / 2
        d += ` C ${mx} ${pts[i].y}, ${mx} ${pts[i + 1].y}, ${pts[i + 1].x} ${pts[i + 1].y}`
      }
      return d
    }
    const hiPts = days.map((d, i) => d.max != null ? { i, t: d.max, x: (i + 0.5) * colW, y: yFor(d.max) } : null).filter(Boolean)
    const loPts = days.map((d, i) => d.min != null ? { i, t: d.min, x: (i + 0.5) * colW, y: yFor(d.min) } : null).filter(Boolean)
    if (hiPts.length >= 2) add('path', { d: smoothD(hiPts), fill: 'none', stroke: 'var(--warn)', 'stroke-width': 2.5, 'stroke-linecap': 'round' })
    if (loPts.length >= 2) add('path', { d: smoothD(loPts), fill: 'none', stroke: 'var(--accent)', 'stroke-width': 2, 'stroke-linecap': 'round' })
    hiPts.forEach(p => add('circle', { cx: p.x, cy: p.y, r: 3, fill: 'var(--warn)' }))
    loPts.forEach(p => add('circle', { cx: p.x, cy: p.y, r: 2.5, fill: 'var(--accent)' }))
    const hiMax = hiPts.reduce((a, b) => (b.t > a.t ? b : a), hiPts[0])
    const loMin = loPts.reduce((a, b) => (b.t < a.t ? b : a), loPts[0])
    if (hiMax) add('text', { x: Math.max(16, Math.min(W - 16, hiMax.x)), y: Math.max(11, hiMax.y - 6), 'text-anchor': 'middle', 'font-size': 11, 'font-weight': 700, fill: 'var(--warn)' }, `${hiMax.t > 0 ? '+' : ''}${hiMax.t}°`)
    if (loMin) add('text', { x: Math.max(16, Math.min(W - 16, loMin.x)), y: Math.min(H - 3, loMin.y + 13), 'text-anchor': 'middle', 'font-size': 11, 'font-weight': 700, fill: 'var(--accent)' }, `${loMin.t > 0 ? '+' : ''}${loMin.t}°`)
    container.appendChild(svg)
  }

  const cached = airportWxCache.get(code)
  if (cached?.until > Date.now()) {
    paintWeather(cached.days, cached.aqi, cached.aurora)
  } else if (Number.isFinite(lat) && Number.isFinite(lon)) {
    Promise.all([
      fetchAirportForecast(lat, lon),
      fetchAirportAirQuality(lat, lon),
      Math.abs(lat) >= 55 ? fetchAuroraChance(lat, lon) : Promise.resolve(null),
    ]).then(([days, aqi, aurora]) => {
      if (!days && !aqi && aurora == null) {
        wxStatus.textContent = tr('Погода временно недоступна.', 'Weather unavailable right now.', activeLang)
        return
      }
      airportWxCache.set(code, { days, aqi, aurora, until: Date.now() + 1800000 })
      if (dlg.open) paintWeather(days, aqi, aurora)
    })
  } else {
    wxStatus.textContent = tr('Нет координат для прогноза погоды.', 'No coordinates for weather.', activeLang)
  }

  dlg.showModal()
}

export function airportDecimal(value,lang){
  const locale=intlLocale(lang)
  return new Intl.NumberFormat(locale,{minimumFractionDigits:1,maximumFractionDigits:1,useGrouping:false}).format(value)
}

function buildCompactDailyChart(container, days) {
  if (!days || days.length < 2) return
  const all = days.flatMap(d => [d.max, d.min]).filter(v => v != null)
  if (!all.length) return
  const W = 340, H = 88, padT = 18, padB = 18, plotH = H - padT - padB
  const hi = Math.max(...all), lo = Math.min(...all), span = Math.max(3, hi - lo)
  const colW = W / days.length
  const yFor = t => padT + (1 - (t - lo) / span) * plotH
  const ns = 'http://www.w3.org/2000/svg'
  const svg = document.createElementNS(ns, 'svg')
  svg.setAttribute('viewBox', `0 0 ${W} ${H}`)
  svg.setAttribute('class', 'apForecastChart')
  svg.style.width = '100%'
  svg.style.height = '88px'
  svg.style.marginTop = '6px'
  const add = (tag, attrs, text) => {
    const n = document.createElementNS(ns, tag)
    for (const [k, v] of Object.entries(attrs)) n.setAttribute(k, String(v))
    if (text != null) n.textContent = text
    svg.appendChild(n)
    return n
  }
  const maxWater = Math.max(4, ...days.map(d => (d.rainMm || 0) + (d.snowCm || 0) * 1.2))
  const barW = Math.max(8, Math.min(20, colW * 0.34))
  days.forEach((d, idx) => {
    const pct = Math.max(0, Math.min(100, d.precip || 0))
    const water = (d.rainMm || 0) + (d.snowCm || 0) * 1.2
    if (pct > 0 || water >= 0.2) {
      const share = Math.max((pct / 100) * 0.65, Math.min(1, water / maxWater) * 0.85)
      const bh = Math.max(4, share * plotH * 0.72)
      const cx = (idx + 0.5) * colW
      const isSnow = (d.snowCm || 0) >= 0.2
      add('rect', { x: cx - barW / 2, y: H - padB - bh, width: barW, height: bh, rx: 3, fill: isSnow ? '#9ec5fe' : 'var(--accent)', opacity: 0.42 })
      if (pct >= 15) add('text', { x: cx, y: H - 4, 'text-anchor': 'middle', 'font-size': 9.5, fill: 'var(--accent)' }, `${pct}%`)
    }
  })
  const smoothD = pts => {
    if (!pts.length) return ''
    let d = `M ${pts[0].x} ${pts[0].y}`
    for (let i = 0; i < pts.length - 1; i++) {
      const mx = (pts[i].x + pts[i + 1].x) / 2
      d += ` C ${mx} ${pts[i].y}, ${mx} ${pts[i + 1].y}, ${pts[i + 1].x} ${pts[i + 1].y}`
    }
    return d
  }
  const hiPts = days.map((d, i) => d.max != null ? { i, t: d.max, x: (i + 0.5) * colW, y: yFor(d.max) } : null).filter(Boolean)
  const loPts = days.map((d, i) => d.min != null ? { i, t: d.min, x: (i + 0.5) * colW, y: yFor(d.min) } : null).filter(Boolean)
  if (hiPts.length >= 2) add('path', { d: smoothD(hiPts), fill: 'none', stroke: 'var(--warn)', 'stroke-width': 2.4, 'stroke-linecap': 'round' })
  if (loPts.length >= 2) add('path', { d: smoothD(loPts), fill: 'none', stroke: 'var(--accent)', 'stroke-width': 2, 'stroke-linecap': 'round' })
  hiPts.forEach(p => add('circle', { cx: p.x, cy: p.y, r: 2.8, fill: 'var(--warn)' }))
  loPts.forEach(p => add('circle', { cx: p.x, cy: p.y, r: 2.4, fill: 'var(--accent)' }))
  const hiMax = hiPts.reduce((a, b) => (b.t > a.t ? b : a), hiPts[0])
  const loMin = loPts.reduce((a, b) => (b.t < a.t ? b : a), loPts[0])
  if (hiMax) add('text', { x: Math.max(16, Math.min(W - 16, hiMax.x)), y: Math.max(11, hiMax.y - 6), 'text-anchor': 'middle', 'font-size': 11, 'font-weight': 700, fill: 'var(--warn)' }, `${hiMax.t > 0 ? '+' : ''}${hiMax.t}°`)
  if (loMin) add('text', { x: Math.max(16, Math.min(W - 16, loMin.x)), y: Math.min(H - 3, loMin.y + 13), 'text-anchor': 'middle', 'font-size': 11, 'font-weight': 700, fill: 'var(--accent)' }, `${loMin.t > 0 ? '+' : ''}${loMin.t}°`)
  container.appendChild(svg)
}

/** Unified compact arrival weather card for Wallet boarding passes: arrival hero + 5-day temp/precip chart + daylight bar + single departure summary line. */
export function renderPassArrivalWeather(container, { fromCode, fromCity, fromPort, toCode, toCity, toPort, lang = 'ru', onOpenAirport } = {}) {
  if (!container || !toCode || !toPort) return
  const activeLang = resolveLang(lang)
  const card = el(container, 'div', '', 'passWxCard')
  const head = el(card, 'div', '', 'passWxHead')
  const titleWrap = el(head, 'div', '', 'passWxTitle')
  el(titleWrap, 'strong', [toCity, toCode].filter(Boolean).join(' · '))
  el(titleWrap, 'small', tr('Погода прилёта', 'Arrival weather', activeLang))
  if (typeof onOpenAirport === 'function') {
    const btn = el(head, 'button', `${tr('Детали', 'Details', activeLang)} ›`, 'quiet miniBtn')
    btn.type = 'button'
    btn.onclick = () => onOpenAirport(toCode)
  }
  const body = el(card, 'div', '', 'passWxBody')
  el(body, 'small', tr('Загрузка погоды…', 'Loading weather…', activeLang), 'muted')

  const loadPort = (code, port) => {
    if (!code || !port || !Number.isFinite(port[3]) || !Number.isFinite(port[4])) return Promise.resolve(null)
    const hit = airportWxCache.get(code)
    if (hit?.until > Date.now() && hit.days) return Promise.resolve(hit.days)
    return fetchAirportForecast(port[3], port[4]).then(days => {
      if (days) airportWxCache.set(code, { ...(hit || {}), days, until: Date.now() + 1800000 })
      return days
    }).catch(() => null)
  }

  Promise.all([loadPort(toCode, toPort), loadPort(fromCode, fromPort)]).then(([toDays, fromDays]) => {
    body.replaceChildren()
    if (!toDays?.length && !toDays?.current) {
      el(body, 'small', tr('Погода временно недоступна.', 'Weather unavailable right now.', activeLang), 'muted')
      return
    }
    const cur = toDays.current
    const first = toDays[0]
    const [glyph, desc] = wmoInfo(cur?.code ?? first?.code, activeLang)
    const tempVal = cur?.temp != null ? cur.temp : first?.max
    const hero = el(body, 'div', '', 'passWxHero')
    el(hero, 'strong', tempVal != null ? `${tempVal > 0 ? '+' : ''}${tempVal}°` : '—', 'passWxTemp')
    const meta = el(hero, 'div', '', 'passWxMeta')
    el(meta, 'span', desc)
    const subParts = []
    if (first?.min != null && first?.max != null) subParts.push(`${first.min}° / ${first.max}°`)
    if (cur?.windMs != null) subParts.push(`${cur.windMs} ${tr('м/с', 'm/s', activeLang)}`)
    if (first?.precip != null && first.precip > 0) subParts.push(`${first.precip}%`)
    if (subParts.length) el(meta, 'small', subParts.join(' · '))
    el(hero, 'span', glyph, 'passWxGlyph')

    if (toDays.length >= 2) buildCompactDailyChart(body, toDays)
    if (first?.sunrise && first?.sunset) {
      buildDaylightArc(body, first.sunrise, first.sunset, toPort[2] || 'UTC', activeLang)
    }
    if (fromCode) {
      const fCur = fromDays?.current
      const fDay = fromDays?.[0]
      const [fg, fd] = wmoInfo(fCur?.code ?? fDay?.code, activeLang)
      const ft = fCur?.temp != null ? fCur.temp : fDay?.max
      const depRow = el(body, 'button', '', 'passWxDepRow')
      depRow.type = 'button'
      const depSummary = [fg, ft != null ? `${ft > 0 ? '+' : ''}${ft}°C` : null, fd].filter(Boolean).join(' · ')
      el(depRow, 'span', `${tr('Вылет', 'Departure', activeLang)} · ${fromCode}${depSummary ? ': ' + depSummary : ''}`)
      el(depRow, 'span', '›', 'muted')
      if (typeof onOpenAirport === 'function') depRow.onclick = () => onOpenAirport(fromCode)
    }
  })
}
