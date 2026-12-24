// Shared interactive airport card used in the main app, Telegram Mini App, and client /track pages.
// Features: live ticking airport clock, interactive OSM terminal map (zoom + drag),
// live daylight sun arc, rich WuDailyForecast weather + SVG wind compass + AQI + NOAA Aurora,
// clickable 5-day forecast, Rosaviatsia status badge (RU), and official board links.

import { wall, friendlyTimeZone } from './routes.mjs'
import { countryForAirport, formatCountryTip, isRuAirportCode } from './country-info.mjs'
import { fetchAirportForecast, fetchAirportAirQuality, fetchAuroraChance } from './live-extras.mjs'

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

function regionNameEn(iso) {
  if (!/^[A-Z]{2}$/.test(iso || '')) return ''
  try { return new Intl.DisplayNames('en', { type: 'region' }).of(iso) || '' } catch { return '' }
}

// live-extras returns Russian labels, and the weather cache is shared by both languages.
const WIND_EN = { 'С': 'N', 'СВ': 'NE', 'В': 'E', 'ЮВ': 'SE', 'Ю': 'S', 'ЮЗ': 'SW', 'З': 'W', 'СЗ': 'NW' }
const AQI_EN = { 'Хороший': 'Good', 'Удовлетв.': 'Fair', 'Средний': 'Moderate', 'Плохой': 'Poor', 'Очень плохой': 'Very poor' }

function wmoInfo(code, en) {
  if (code === 0) return ['☀️', en ? 'Clear' : 'Ясно']
  if (code === 1) return ['🌤', en ? 'Mostly clear' : 'Преим. ясно']
  if (code === 2) return ['⛅', en ? 'Partly cloudy' : 'Переменная облачность']
  if (code === 3) return ['☁️', en ? 'Overcast' : 'Пасмурно']
  if (code === 45 || code === 48) return ['🌫', en ? 'Fog' : 'Туман']
  if (code >= 51 && code <= 57) return ['🌦', en ? 'Drizzle' : 'Морось']
  if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return ['🌧', en ? 'Rain' : 'Дождь']
  if ((code >= 71 && code <= 77) || (code >= 85 && code <= 86)) return ['🌨', en ? 'Snow' : 'Снег']
  if (code >= 95) return ['⛈', en ? 'Thunderstorm' : 'Гроза']
  return ['·', '']
}

function lon2tileX(lon, z) { return ((lon + 180) / 360) * (1 << z) }
function lat2tileY(lat, z) {
  const r = (lat * Math.PI) / 180
  return ((1 - Math.log(Math.tan(r) + 1 / Math.cos(r)) / Math.PI) / 2) * (1 << z)
}

function buildInteractiveMap(container, lat, lon, code, en) {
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
  zoomIn.ariaLabel = en ? 'Zoom in' : 'Приблизить'
  zoomOut.ariaLabel = en ? 'Zoom out' : 'Отдалить'
  recenter.ariaLabel = en ? 'Center on airport' : 'Центрировать на аэропорте'
  layerBtn.ariaLabel = en ? 'Switch satellite / map' : 'Спутник / схема'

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

function buildDaylightArc(container, sunriseIso, sunsetIso, zone, en) {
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
  const durTxt = `${durH} ${en ? 'h' : 'ч'} ${durM} ${en ? 'm' : 'мин'}`

  const wrap = el(container, 'div', '', 'apSunArc')
  const head = el(wrap, 'div', '', 'apSunHead')
  el(head, 'strong', friendlyTimeZone(zone, Date.now(), en) || (en ? 'Local time' : 'местное время'))
  el(head, 'small', `${en ? 'Now' : 'Сейчас'} ${nowStr}`)

  const pill = el(wrap, 'div', '', 'apSunPill')
  el(pill, 'span', en ? 'Daylight' : 'Световой день')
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
export function renderFavtBrief(parent, { favt, from, to, catalog, en = false, departed = false, landed = false }) {
  const label = {
    open: en ? 'No restrictions' : 'Без ограничений',
    approval: en ? 'By approval' : 'По согласованию',
    closed: en ? 'Restrictions' : 'Ограничения',
    unknown: en ? 'No data' : 'Нет данных',
  }
  const ends = [[from, 'from', departed || landed], [to, 'to', landed]]
    .map(([code, side, done]) => [code, side, done ? null : favtBriefState(favt, code, catalog)])
    .filter(([, , state]) => state)
  if (!ends.length) return null
  const row = el(parent, 'div', '', 'favtBrief')
  for (const [code, side, state] of ends) {
    const item = el(row, 'span', '', 'favtState ' + state + ' ' + side)
    item.title = (en ? 'Rosaviatsia (@favt_info) · ' : 'Росавиация (@favt_info) · ') + code
    el(item, 'i', '', 'favtDot').ariaHidden = 'true'
    el(item, 'span', code + ' · ' + label[state])
  }
  return row
}

export function openRichAirportDialog({ code, catalog, en = false, favtNotice = null, onOpenBoard = null }) {
  const p = catalog?.airports?.[code]
  const dlg = document.getElementById('airportInfo')
  if (!p || !dlg) return
  if (activeClockTimer) { clearInterval(activeClockTimer); activeClockTimer = null }

  const ru = catalog?.ru?.[code]
  const city = en ? (p[0] || code) : (ru?.[0] || p[0] || code)
  const name = en ? (p[1] || '') : (ru?.[1] || p[1] || '')
  const z = p[2] || 'UTC', lat = p[3], lon = p[4], icao = p[5] || '—', country = p[6] || '—', region = p[7] || '—'

  dlg.replaceChildren()
  const top = el(dlg, 'div', '', 'bar keyTitle')
  const titleWrap = el(top, 'div', '')
  el(titleWrap, 'h2', `${city} (${code})`, '')
  const closeBtn = el(top, 'button', '×', 'quiet')
  closeBtn.type = 'button'
  closeBtn.id = 'closeAirport'
  closeBtn.ariaLabel = en ? 'Close' : 'Закрыть'
  closeBtn.onclick = () => dlg.close()

  dlg.onclose = () => { if (activeClockTimer) { clearInterval(activeClockTimer); activeClockTimer = null } }

  const subRow = el(dlg, 'div', '', 'apHeroSub')
  const nameTxt = name && name !== city ? name + (p[1] && p[1] !== name ? ' · ' + p[1] : '') : (p[1] || '')
  if (nameTxt) el(subRow, 'span', nameTxt, 'muted')
  const tip = formatCountryTip(code, country, en)
  if (tip) el(subRow, 'span', tip, 'apCountryPill')

  // Live ticking airport clock bar
  const clockBar = el(dlg, 'div', '', 'apLiveClock')
  const clockTime = el(clockBar, 'strong', '')
  const clockMeta = el(clockBar, 'small', friendlyTimeZone(z, Date.now(), en))
  const tick = () => {
    const w = wall(Date.now(), z)
    const sec = new Date().toLocaleTimeString('ru', { timeZone: z, second: '2-digit' }).padStart(2, '0')
    clockTime.textContent = `${w.slice(11)}:${sec}`
    clockMeta.textContent = `${w.slice(8, 10)}.${w.slice(5, 7)} · ${friendlyTimeZone(z, Date.now(), en)}`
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
    ['overview', en ? 'Overview' : 'Обзор', bodyOverview],
    ['weather', en ? 'Weather' : 'Погода', bodyWeather],
    ['board', en ? 'Board' : 'Табло', bodyBoard],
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
    buildInteractiveMap(bodyOverview, lat, lon, code, en)
  }
  const sunSlot = el(bodyOverview, 'div', '')
  if (favtNotice) {
    const fBox = el(bodyOverview, 'div', '', 'apFavtBox ' + (favtNotice.state || 'info'))
    const head = favtNotice.state === 'approval'
      ? (en ? '⚠️ Rosaviatsia: flights by approval' : '⚠️ Росавиация: рейсы по согласованию')
      : favtNotice.state === 'restricted'
      ? (en ? '⚠️ Rosaviatsia: restrictions active' : '⚠️ Росавиация: действуют ограничения')
      : favtNotice.state === 'lifted'
        ? (en ? '✅ Rosaviatsia: restrictions lifted' : '✅ Росавиация: ограничения сняты')
        : (en ? 'ℹ️ Rosaviatsia (@favt_info)' : 'ℹ️ Росавиация (@favt_info)')
    el(fBox, 'strong', head)
    if (favtNotice.text) el(fBox, 'small', favtNotice.text.slice(0, 220)).translate = false
  }
  const countryName = (en ? regionNameEn(country) : countryForAirport(code, country)?.name) || country
  const tiles = el(bodyOverview, 'div', '', 'airportTiles')
  for (const [lbl, val] of [
    ['IATA / ICAO', `${code} / ${icao}`],
    [en ? 'Country' : 'Страна', countryName],
    [en ? 'Region' : 'Регион', region],
    [en ? 'Coordinates' : 'Координаты', Number.isFinite(lat) && Number.isFinite(lon) ? `${lat.toFixed(3)}, ${lon.toFixed(3)}` : '—'],
  ]) {
    const cell = el(tiles, 'div', '')
    el(cell, 'small', lbl)
    el(cell, 'strong', val)
  }
  const offUrl = OFFICIAL_BOARD_URLS[code]
  const quickActs = el(bodyOverview, 'div', '', 'actions')
  if (Number.isFinite(lat) && Number.isFinite(lon)) {
    const gm = el(quickActs, 'a', 'Google Maps ↗', 'apPillLink')
    gm.href = `https://www.google.com/maps/search/?api=1&query=${lat},${lon}`
    gm.target = '_blank'; gm.rel = 'noreferrer'
  }

  // --- TAB 2: WEATHER (Full WuDailyForecast + interactive 5-day selector + wind compass) ---
  const wxStatus = el(bodyWeather, 'p', en ? 'Loading live weather…' : 'Загружаю погоду, воздух и прогноз…', 'muted')
  const wxContent = el(bodyWeather, 'div', '')

  // --- TAB 3: BOARD ---
  if (onOpenBoard) {
    const searchBtn = el(bodyBoard, 'button', en ? 'Open board in Search' : 'Открыть табло в поиске', '')
    searchBtn.type = 'button'
    searchBtn.onclick = () => { dlg.close(); onOpenBoard(code) }
  }
  if (offUrl) {
    const link = el(bodyBoard, 'a', en ? 'Official airport timetable ↗' : 'Официальное онлайн-табло аэропорта ↗', 'apPillLink')
    link.href = offUrl; link.target = '_blank'; link.rel = 'noreferrer'
  } else {
    el(bodyBoard, 'p', en ? 'No official board link in directory.' : 'В справочнике пока нет прямой ссылки на табло этого аэропорта.', 'muted')
  }
  if (favtNotice?.text) {
    const card = el(bodyBoard, 'div', '', 'apFavtBox ' + (favtNotice.state || 'info'))
    el(card, 'strong', en ? 'Latest @favt_info message' : 'Последнее сообщение @favt_info')
    el(card, 'small', favtNotice.text).translate = false
  }

  const paintWeather = (days, aqi, aurora) => {
    wxStatus.hidden = true
    wxContent.replaceChildren()
    sunSlot.replaceChildren()
    if (days?.[0]?.sunrise && days?.[0]?.sunset) {
      buildDaylightArc(sunSlot, days[0].sunrise, days[0].sunset, z, en)
    }
    const cur = days?.current
    if (cur) {
      const [glyph, desc] = wmoInfo(cur.code, en)
      const hero = el(wxContent, 'div', '', 'apWxHero')
      el(hero, 'span', glyph, 'apWxGlyph')
      const mid = el(hero, 'div', '')
      el(mid, 'strong', cur.temp != null ? `${cur.temp > 0 ? '+' : ''}${cur.temp}°C` : '—')
      el(mid, 'small', [desc, cur.feelsLike != null ? `${en ? 'Feels' : 'Ощущ.'} ${cur.feelsLike > 0 ? '+' : ''}${cur.feelsLike}°` : ''].filter(Boolean).join(' · '))
      if (cur.windMs != null) {
        const wBox = el(hero, 'div', '', 'apWindPill')
        el(wBox, 'strong', `${cur.windMs}${cur.gustMs != null && cur.gustMs > cur.windMs ? `–${cur.gustMs}` : ''} ${en ? 'm/s' : 'м/с'}`)
        if (cur.windDir) el(wBox, 'small', (en && WIND_EN[cur.windDir]) || cur.windDir)
      }
      const grid = el(wxContent, 'div', '', 'airportTiles')
      const items = []
      if (cur.pressureMmHg != null) items.push([en ? 'Pressure' : 'Давление', `${cur.pressureMmHg} ${en ? 'mmHg' : 'мм рт. ст.'}`])
      if (cur.humidity != null) items.push([en ? 'Humidity' : 'Влажность', `${cur.humidity}%`])
      if (cur.cloudCover != null) items.push([en ? 'Cloud cover' : 'Облачность', `${cur.cloudCover}%`])
      if (cur.precipMm != null) items.push([en ? 'Precipitation' : 'Осадки сейчас', `${cur.precipMm} ${en ? 'mm' : 'мм'}`])
      if (aqi?.aqi != null) items.push([en ? 'Air quality' : 'Качество воздуха', `AQI ${aqi.aqi} · ${(en && AQI_EN[aqi.label]) || aqi.label}`])
      if (aqi?.pm25 != null) items.push(['PM2.5', `${aqi.pm25} µg/m³`])
      if (aqi?.pollenPeak != null) items.push([en ? 'Pollen' : 'Пыльца', `${aqi.pollenPeak} ${en ? '/m³' : '/м³'}`])
      if (aurora != null) items.push([en ? 'Aurora (NOAA)' : 'Северное сияние', `~${aurora}%`])
      for (const [lbl, val] of items) {
        const cell = el(grid, 'div', '')
        el(cell, 'small', lbl)
        el(cell, 'strong', val)
      }
    }
    if (days?.length) {
      el(wxContent, 'h3', en ? '5-day forecast (tap a day)' : 'Прогноз на 5 дней (нажмите на день)', 'apSubTitle')
      const row = el(wxContent, 'div', '', 'forecastRow')
      const detail = el(wxContent, 'div', '', 'apDayDetail')
      let selected = 0
      const paintDayDetail = idx => {
        selected = idx
        Array.from(row.children).forEach((ch, i) => ch.classList.toggle('active', i === idx))
        const d = days[idx]
        const [g, desc] = wmoInfo(d.code, en)
        const dt = new Date(d.date + 'T12:00:00Z').toLocaleDateString(en ? 'en-GB' : 'ru', { weekday: 'short', day: 'numeric', month: 'long' })
        detail.replaceChildren()
        el(detail, 'strong', `${g} ${dt} · ${desc}`)
        const parts = []
        if (d.precip != null) parts.push(`${en ? 'Precip' : 'Вероятность осадков'}: ${d.precip}%`)
        if (d.rainMm >= 0.5) parts.push(`${en ? 'Rain' : 'Дождь'}: ${d.rainMm} ${en ? 'mm' : 'мм'}`)
        if (d.snowCm >= 0.5) parts.push(`${en ? 'Snow' : 'Снег'}: ${d.snowCm} ${en ? 'cm' : 'см'}`)
        if (d.gustMs != null) parts.push(`${en ? 'Gusts' : 'Порывы'}: ${d.gustMs} ${en ? 'm/s' : 'м/с'}`)
        if (d.uvMax != null) parts.push(`UV max: ${d.uvMax}`)
        el(detail, 'small', parts.join(' · ') || '—')
      }
      days.forEach((d, idx) => {
        const [g] = wmoInfo(d.code, en)
        const box = el(row, 'button', '', 'forecastDay')
        box.type = 'button'
        el(box, 'span', new Date(d.date + 'T12:00:00Z').toLocaleDateString(en ? 'en-GB' : 'ru', { day: 'numeric', month: 'short' }))
        el(box, 'div', g, 'fGlyph')
        el(box, 'strong', `${d.max != null ? d.max + '°' : '—'} / ${d.min != null ? d.min + '°' : '—'}`)
        el(box, 'span', d.precip != null ? `${d.precip}%` : '—')
        box.onclick = () => paintDayDetail(idx)
      })
      paintDayDetail(selected)
    }
    el(wxContent, 'small', 'Open-Meteo · CC BY 4.0 · NOAA SWPC', 'muted')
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
        wxStatus.textContent = en ? 'Weather unavailable right now.' : 'Погода временно недоступна.'
        return
      }
      airportWxCache.set(code, { days, aqi, aurora, until: Date.now() + 1800000 })
      if (dlg.open) paintWeather(days, aqi, aurora)
    })
  } else {
    wxStatus.textContent = en ? 'No coordinates for weather.' : 'Нет координат для прогноза погоды.'
  }

  dlg.showModal()
}
