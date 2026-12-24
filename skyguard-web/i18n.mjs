// Lightweight RU/EN i18n helper for SkyObs Web (localStorage persisted, zero dependencies).
import { formatBaggageRu } from './baggage.mjs'

export const LANG_STORAGE_KEY = 'skyobs.lang.v1'

export const WEB_DICT = {
  // Bottom nav
  'nav.flights': ['Рейсы', 'Flights'],
  'nav.boards': ['Табло', 'Boards'],
  'nav.wallet': ['Кошелёк', 'Wallet'],
  'nav.search': ['Поиск', 'Search'],
  'nav.stats': ['Итоги', 'Stats'],
  // Header tooltips
  'hdr.links': ['Мои ссылки', 'My links'],
  'hdr.data': ['Данные и копии', 'Data & backups'],
  'hdr.api': ['Мои API', 'My APIs'],
  'hdr.modules': ['⚙ Настройки', '⚙ Settings'],
  'hdr.guide': ['Источники', 'Sources'],
  // Headings & primary actions
  'flights.title': ['Рейсы', 'Flights'],
  'flights.add': ['＋ Добавить', '＋ Add'],
  'flights.searchBtn': ['Поиск и табло', 'Search & boards'],
  'boards.title': ['Табло и аэропорты', 'Boards & airports'],
  'boards.refresh': ['Обновить', 'Refresh'],
  'boards.all': ['Все', 'All'],
  'boards.fav': ['Избранные', 'Favorites'],
  'search.title': ['Поиск', 'Search'],
  'search.manual': ['Ввести вручную', 'Enter manually'],
  'search.mode.number': ['По номеру', 'By number'],
  'search.mode.route': ['По маршруту', 'By route'],
  'search.mode.board': ['Табло', 'Board'],
  'search.submit': ['Найти', 'Search'],
  'stats.title': ['Мой профиль', 'My profile'],
  'stats.past': ['Прошлые', 'Past'],
  'stats.future': ['Будущие', 'Upcoming'],
  'date.yesterday': ['Вчера', 'Yesterday'],
  'date.today': ['Сегодня', 'Today'],
  'date.tomorrow': ['Завтра', 'Tomorrow'],
  'footer.sources': ['Справочник источников', 'Source directory'],
  // Settings hub & data center
  'hub.modules': ['Модули', 'Modules'],
  'hub.api': ['API и ключи', 'APIs & keys'],
  'hub.data': ['Данные и копии', 'Data & backups'],
  'hub.guide': ['Справочник', 'Guide'],
  'hub.links': ['Ссылки', 'Links'],
  'dh.title': ['Данные и копии', 'Data & backups'],
  'dh.expJournal': ['Экспорт .skyobs', 'Export .skyobs'],
  'dh.impJournal': ['Импорт .skyobs', 'Import .skyobs'],
  'dh.openStats': ['CSV и статистика', 'CSV & stats'],
  'dh.expWallet': ['Экспорт кошелька', 'Export wallet'],
  'dh.impWallet': ['Импорт кошелька', 'Import wallet'],
  'dh.expKeys': ['Выгрузить ключи', 'Export keys'],
  'dh.impKeys': ['Загрузить ключи', 'Import keys'],
  'dh.openKeys': ['Открыть Мои API', 'Open My APIs'],
  'builder.title': ['Мой SkyObs', 'My SkyObs'],
  'builder.save': ['Применить', 'Apply'],
  'builder.cancel': ['Отмена', 'Cancel'],
  'keys.close': ['Применить и закрыть', 'Apply & close'],
}

// Static interface text of index.html, keyed by the Russian source text. Text nodes and
// title / placeholder / aria-label attributes are matched after whitespace is collapsed.
// The settings dialogs (UNTRANSLATED_DIALOGS) are not covered yet.
export const STATIC_EN = {
  // Header, footer, navigation
  'Настройки': 'Settings',
  'Разделы': 'Sections',
  'Рейсы хранятся только в этом браузере.': 'Flights are stored only in this browser.',
  // Flights
  'Импорт .ics': 'Import .ics',
  'Ваш первый маршрут': 'Your first route',
  'Введите данные билета или откройте пример. Рейсы сохраняются в этом браузере.': 'Enter your ticket details or open the sample. Flights are saved in this browser.',
  'Посмотреть пример': 'View sample',
  'Добавить рейс': 'Add flight',
  'Номер рейса': 'Flight number',
  'Откуда · IATA': 'From · IATA',
  'Куда · IATA': 'To · IATA',
  'Время': 'Time',
  'Местное для каждого аэропорта': 'Local time at each airport',
  'Часовой пояс устройства': 'Device time zone',
  'Вылет': 'Departure',
  'Прилёт': 'Arrival',
  'Терминал прилёта': 'Arrival terminal',
  'Необязательно': 'Optional',
  'Сохранить': 'Save',
  'Отмена': 'Cancel',
  'Закрыть': 'Close',
  'Схема маршрута': 'Route diagram',
  'Расчётный прогресс': 'Estimated progress',
  'Поделиться рейсом': 'Share flight',
  'Проверьте время и часовой пояс. Получатель увидит текст без автоматических обновлений.': 'Check the time and time zone. The recipient sees plain text that does not update.',
  'Поделиться…': 'Share…',
  'Копировать': 'Copy',
  'Борт и ICAO24': 'Aircraft and ICAO24',
  'Задайте': 'Set',
  'один': 'one',
  'параметр вручную (': 'value manually (',
  'или позывной) — поиск в небе через': 'or callsign) and the search in the sky via',
  'выполнится без двойной проверки.': 'will run without the double check.',
  'ICAO24 (HEX, 6 символов)': 'ICAO24 (hex, 6 characters)',
  'Позывной рейса (Callsign)': 'Flight callsign',
  'Регистрация борта': 'Aircraft registration',
  'Год выпуска или дата первого полёта': 'Year built or first flight date',
  '2014 или 2014-05-01': '2014 or 2014-05-01',
  'Сохранить и найти': 'Save and find',
  'Сбросить': 'Reset',
  'Посадочный талон': 'Boarding pass',
  'Кошелёк: посадочные, карты и проходы': 'Wallet: boarding passes, cards and access',
  // Airports
  'Статусы аэропортов, погода Open-Meteo и оперативные сообщения Росавиации (@favt_info).': 'Airport status, Open-Meteo weather and live notices from Rosaviatsia (@favt_info).',
  'Поиск аэропорта': 'Find an airport',
  'SVO, Пулково, Стамбул, JFK': 'SVO, Pulkovo, Istanbul, JFK',
  'Росавиация (@favt_info) · загрузка…': 'Rosaviatsia (@favt_info) · loading…',
  'Открыть канал @favt_info ↗': 'Open the @favt_info channel ↗',
  'Аэропорт': 'Airport',
  'Погода, воздух и световой день': 'Weather, air and daylight',
  'Прогноз на 5 дней': '5-day forecast',
  'Табло': 'Board',
  'Назад': 'Back',
  'Направление': 'Direction',
  'Вылеты': 'Departures',
  'Прилёты': 'Arrivals',
  'Другая дата': 'Another date',
  'Номер рейса, город или аэропорт': 'Flight number, city or airport',
  // Search
  'Поиск и табло': 'Search & boards',
  'Режим поиска': 'Search mode',
  'Источник': 'Source',
  'Яндекс Расписания · табло': 'Yandex Schedules · board',
  'Мои API': 'My APIs',
  'Откуда': 'From',
  'Куда': 'To',
  'Поменять аэропорты местами': 'Swap airports',
  'Направление табло': 'Board direction',
  'Дата по местному времени': 'Date in local time',
  'Карточка аэропорта': 'Airport card',
  'Открыть OAG JSON': 'Open OAG JSON',
  'Фильтр табло': 'Filter board',
  'Номер рейса, город или направление': 'Flight number, city or direction',
  'Или открыть ответ OAG · JSON до 2 МБ': 'Or open an OAG response · JSON up to 2 MB',
  // Totals
  'Данные ▾': 'Data ▾',
  'Ваши отметки и импорт хранятся в этом браузере.': 'Your entries and imports are stored in this browser.',
  'Год': 'Year',
  'Поиск в статистике': 'Search in stats',
  'Рейс, аэропорт, модель, борт': 'Flight, airport, model, registration',
  'Будущие планы актуальны?': 'Are the upcoming plans still valid?',
  'Выберите ответ': 'Choose an answer',
  'Нет, ничего не менять': 'No, change nothing',
  'Да, проверить и добавить в отслеживание': 'Yes, review and add to tracking',
  'Режим импорта': 'Import mode',
  'Дополнить без повторов': 'Add without duplicates',
  'Только обогатить · без новых строк': 'Only fill in details · no new rows',
  'Заменить предыдущий импорт': 'Replace the previous import',
  'Пропустить раздел': 'Skip this section',
  'Далее': 'Next',
  'Перелёт в личном журнале': 'Flight in your logbook',
  'Дата вылета': 'Departure date',
  'Вылет по местному времени': 'Departure, local time',
  'Длительность в минутах': 'Duration in minutes',
  'Авиакомпания': 'Airline',
  'Модель': 'Model',
  'После правки запись защищена от замены через CSV.': 'Once edited, the entry is protected from being replaced by a CSV import.',
  'Добавить перелёт вручную': 'Add a flight manually',
  'Скачать историю myFlightradar24 ↗': 'Download myFlightradar24 history ↗',
  'Импорт myFlightradar24 · CSV до 4 МБ': 'Import myFlightradar24 · CSV up to 4 MB',
  'Если файл недоступен в Telegram': 'If Telegram cannot open the file',
  'Сохраните CSV в «Файлы» или «Загрузки». Если выбор по-прежнему недоступен, откройте CSV текстовым редактором и вставьте весь текст вместе с заголовком.': 'Save the CSV to Files or Downloads. If you still cannot select it, open the CSV in a text editor and paste all of the text, including the header row.',
  'Текст CSV': 'CSV text',
  'Проверить CSV': 'Check CSV',
  'Восстановить раздел': 'Restore section',
  'Отменить весь импорт': 'Undo the whole import',
  'Аэропорты без координат': 'Airports without coordinates',
  // Totals · documents and visas
  'Мои документы и визы': 'My documents and visas',
  '· РФ · тип паспорта не указан': '· Russia · passport type not set',
  '🔒 Считывание нужно только для удобства ввода. Оно просто смотрит цифры в нижней строчке, чтобы подставить страну, месяц/год окончания или флаг визы — сам документ, ФИО, дата рождения и номер': '🔒 Reading the code only saves typing. It looks at the bottom lines to fill in the country, the expiry month and year or the visa flag. The document itself, your name, date of birth and number are',
  'не сохраняются и никуда не отправляются': 'never saved or sent anywhere',
  'Строки MRZ паспорта или визы': 'MRZ lines of a passport or visa',
  'Распознать и заполнить': 'Read and fill in',
  'Указать / поправить вручную (ролеты)': 'Set or correct manually',
  'Гражданство': 'Citizenship',
  'Гражданства': 'Citizenships',
  'Тип паспорта РФ': 'Russian passport type',
  'Срок действия паспорта:': 'Passport valid until:',
  'не указано': 'not set',
  'Выбрать': 'Choose',
  'Предыдущий месяц': 'Previous month',
  'Месяц': 'Month',
  'Следующий месяц': 'Next month',
  'Предыдущий год': 'Previous year',
  'Следующий год': 'Next year',
  'Действующие визы / ВНЖ': 'Valid visas / residence permits',
  'Действующие визы и ВНЖ': 'Valid visas and residence permits',
  'Сохранить профиль': 'Save profile',
}

// Settings dialogs that still show Russian text apart from the labels in WEB_DICT.
export const UNTRANSLATED_DIALOGS = ['builder', 'keys', 'dataHub', 'directory']

const pairsByRu = new Map(Object.values(WEB_DICT))
export function staticEn(ru) {
  const key = String(ru || '').replace(/\s+/g, ' ').trim()
  return Object.hasOwn(STATIC_EN, key) ? STATIC_EN[key] : pairsByRu.get(key)
}

// Statuses, weather and aircraft ages stay Russian in stored and published data.
// These helpers translate them only when they are shown.
const STATUS_EN = {
  'Прибыл': 'Arrived', 'В полёте': 'In flight', 'Вылетел': 'Departed', 'По расписанию': 'Scheduled', 'Задержан': 'Delayed',
  'Отменён': 'Cancelled', 'Приземлился': 'Landed', 'Ожидается': 'Expected', 'Регистрация': 'Check-in', 'У гейта': 'At gate',
  'Отход от гейта': 'Off gate', 'Посадка': 'Boarding', 'Изменён маршрут': 'Diverted', 'Статус не получен': 'Status unavailable',
  'На подлёте': 'Approaching', 'Приближается': 'Approaching',
}
const WEATHER_EN = {
  'Ясно': 'Clear', 'Малооблачно': 'Partly cloudy', 'Пасмурно': 'Overcast', 'Туман': 'Fog', 'Морось': 'Drizzle',
  'Дождь': 'Rain', 'Снег': 'Snow', 'Гроза': 'Thunderstorm', 'м/с': 'm/s',
}

export function statusLabel(status, en = getWebLang() === 'en') {
  return (en && STATUS_EN[status]) || status || ''
}

export function weatherLabel(text, en = getWebLang() === 'en') {
  const s = String(text || '')
  return en ? s.replace(/[а-яё]+(?:\/с)?/gi, word => WEATHER_EN[word] || word) : s
}

export function ageLabel(age, en = getWebLang() === 'en') {
  const s = String(age || '')
  const m = en && /^(\d+) (?:год|года|лет) \((первый полёт|выпущен) в (\d{4}) г\.\)$/.exec(s)
  if (!m) return s
  return `${m[1]} ${m[1] === '1' ? 'year' : 'years'} (${m[2] === 'выпущен' ? 'built' : 'first flight'} in ${m[3]})`
}

const staticNodes = new WeakMap()
function collectStatic(doc) {
  const found = []
  const skip = new Set(UNTRANSLATED_DIALOGS)
  const walk = node => {
    if (node.nodeType === 3) {
      if (staticEn(node.data) !== undefined) found.push([node, null, node.data])
      return
    }
    if (node.nodeType === 1) {
      if (skip.has(node.id) || node.tagName === 'SCRIPT') return
      for (const attr of ['title', 'placeholder', 'aria-label']) {
        const v = node.getAttribute(attr)
        if (v && staticEn(v) !== undefined) found.push([node, attr, v])
      }
      if (node.tagName === 'TEMPLATE') walk(node.content)
    }
    for (const child of node.childNodes) walk(child)
  }
  walk(doc.body)
  return found
}

// The first call must run before any dynamic content is rendered, so that only
// text shipped in index.html is collected and user data is never touched.
function applyStatic(doc, lang) {
  if (!doc.body?.childNodes) return
  if (!staticNodes.has(doc)) staticNodes.set(doc, collectStatic(doc))
  for (const [node, attr, ru] of staticNodes.get(doc)) {
    const text = lang === 'en' ? ru.replace(/\S[\s\S]*\S|\S/, () => staticEn(ru)) : ru
    if (attr) node.setAttribute(attr, text)
    else node.data = text
  }
}

export function getWebLang() {
  try {
    const v = localStorage.getItem(LANG_STORAGE_KEY)
    return v === 'en' ? 'en' : 'ru'
  } catch {
    return 'ru'
  }
}

export function setWebLang(lang) {
  const next = lang === 'en' ? 'en' : 'ru'
  try { localStorage.setItem(LANG_STORAGE_KEY, next) } catch {}
  return next
}

export function tr(ru, en, lang = getWebLang()) {
  return lang === 'en' ? en : ru
}

export function tKey(key, lang = getWebLang()) {
  const pair = WEB_DICT[key]
  if (!pair) return key
  return lang === 'en' ? pair[1] : pair[0]
}

export function applyWebLang(doc = globalThis.document, lang = getWebLang()) {
  if (!doc?.querySelector) return
  doc.documentElement?.setAttribute?.('lang', lang)
  applyStatic(doc, lang)
  const setText = (sel, key) => {
    const el = doc.querySelector(sel)
    if (el) el.textContent = tKey(key, lang)
  }
  const setTitle = (sel, key) => {
    const el = doc.querySelector(sel)
    if (!el) return
    const v = tKey(key, lang)
    el.setAttribute('title', v)
    el.setAttribute('aria-label', v)
  }
  setText('#flightPage span', 'nav.flights')
  setText('#boardsTab span', 'nav.boards')
  setText('#walletTab span', 'nav.wallet')
  setText('#searchTab span', 'nav.search')
  setText('#stats span', 'nav.stats')
  setTitle('#agentPanel', 'hdr.links')
  setTitle('#dataHubBtn', 'hdr.data')
  setTitle('#settings', 'hdr.api')
  setTitle('#custom', 'hdr.modules')
  setText('#custom', 'hdr.modules')
  setTitle('#guideOpen', 'hdr.guide')
  setText('#flightHeading h1', 'flights.title')
  setText('#add', 'flights.add')
  setText('#search', 'flights.searchBtn')
  setText('#boardsTitle', 'boards.title')
  setText('#refreshBoards', 'boards.refresh')
  setText('#boardsAll', 'boards.all')
  setText('#boardsFav', 'boards.fav')
  setText('#searchTitle', 'search.title')
  setText('#searchManualBtn', 'search.manual')
  setText('[data-search-mode="number"]', 'search.mode.number')
  setText('[data-search-mode="route"]', 'search.mode.route')
  setText('[data-search-mode="board"]', 'search.mode.board')
  setText('#inlineSubmit', 'search.submit')
  setText('#statsTitle', 'stats.title')
  setText('#past', 'stats.past')
  setText('#future', 'stats.future')
  setText('[data-date-offset="-1"]', 'date.yesterday')
  setText('[data-date-offset="0"]', 'date.today')
  setText('[data-date-offset="1"]', 'date.tomorrow')
  setText('#allSources', 'footer.sources')
  setText('#dataHubTitle', 'dh.title')
  setText('#dhExportJournal', 'dh.expJournal')
  setText('#dhImportJournal', 'dh.impJournal')
  setText('#dhOpenStats', 'dh.openStats')
  setText('#dhExportWallet', 'dh.expWallet')
  setText('#dhExportKeys', 'dh.expKeys')
  setText('#dhImportKeys', 'dh.impKeys')
  setText('#dhOpenKeys', 'dh.openKeys')
  setText('#buildTitle', 'builder.title')
  setText('#saveSetup', 'builder.save')
  setText('#cancelSetup', 'builder.cancel')
  setText('#closeKeys', 'keys.close')
  const langBtn = doc.querySelector('#langToggleBtn')
  if (langBtn) langBtn.textContent = lang === 'en' ? 'RU' : 'EN'
  // Update settingsHubTabs buttons dynamically
  const hubLabels = [
    tKey('hub.modules', lang),
    tKey('hub.api', lang),
    tKey('hub.data', lang),
    tKey('hub.guide', lang),
    tKey('hub.links', lang),
  ]
  for (const nav of doc.querySelectorAll?.('.settingsHubTabs') || []) {
    ;[...nav.children].forEach((btn, idx) => {
      if (hubLabels[idx]) btn.textContent = hubLabels[idx]
    })
  }
}

export function formatBaggageI18n(raw, lang = getWebLang()) {
  if (lang !== 'en') return formatBaggageRu(raw)
  const clean = String(raw || '').trim().toUpperCase()
  if (!clean) return 'Not listed on pass'
  if (clean === 'NIL' || clean === 'NO' || clean === 'NON' || clean === 'NONE' || clean === '0' || clean === '00') {
    return 'No checked bag'
  }
  const mult = /^(\d{1,2})\s*[X×]\s*(\d{1,2})\s*(K|KG|КГ|L|LB|LBS|P|PC)$/.exec(clean)
  if (mult) {
    const count = Number(mult[1])
    const amount = Number(mult[2])
    const unit = mult[3]
    if (count === 0 || amount === 0) return 'No checked bag'
    if (unit === 'K' || unit === 'KG' || unit === 'КГ') return `${count} × ${amount} kg (${count * amount} kg)`
    if (unit === 'L' || unit === 'LB' || unit === 'LBS') return `${count} × ${amount} lb (≈ ${Math.round(amount * 0.453592)} kg)`
    const total = count * amount
    return total === 1 ? '1 piece' : `${total} pieces`
  }
  const kg = /^(\d{1,2})\s*(?:K|KG|КГ)$/.exec(clean)
  if (kg) return Number(kg[1]) === 0 ? 'No checked bag' : `${Number(kg[1])} kg`
  const lb = /^(\d{1,2})\s*(?:L|LB|LBS)$/.exec(clean)
  if (lb) {
    const n = Number(lb[1])
    return n === 0 ? 'No checked bag' : `${n} lb (≈ ${Math.round(n * 0.453592)} kg)`
  }
  const pc = /^(\d{1,2})\s*(?:PC|P)$/.exec(clean)
  if (pc) {
    const n = Number(pc[1])
    return n === 0 ? 'No checked bag' : (n === 1 ? '1 piece' : `${n} pieces`)
  }
  return String(raw).trim()
}
