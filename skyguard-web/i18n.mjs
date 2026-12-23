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
