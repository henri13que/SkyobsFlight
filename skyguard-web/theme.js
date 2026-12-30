// Тема сайта: auto (как в системе), light или dark. Подключается в <head> до первой отрисовки,
// поэтому обычный скрипт, а не модуль: страница не мигает чужой темой.
(() => {
  const KEY = 'skyobs-theme', MODES = ['auto', 'light', 'dark'], root = document.documentElement
  const system = window.matchMedia?.('(prefers-color-scheme: dark)')
  const read = () => { try { const v = localStorage.getItem(KEY); return MODES.includes(v) ? v : 'auto' } catch { return 'auto' } }
  const shapeKey = 'skyobs-shape'
  const iconKey = 'skyobs-icon'
  const svgUri = body => 'data:image/svg+xml;utf8,' + encodeURIComponent(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108">${body}</svg>`)
  const ICONS = {
    classic: '/icon.svg',
    graphite: svgUri('<rect width="108" height="108" rx="24" fill="#0B0C0E"/><circle cx="54" cy="54" r="36" fill="none" stroke="#3A404C" stroke-width="2.2"/><circle cx="54" cy="54" r="26" fill="none" stroke="#D6DBE3" stroke-width="2.2"/><rect x="30" y="57" width="48" height="3" rx="1.5" fill="#F5C86E"/><path fill="#F2F4F7" d="M54 32l3.5 13L72 52v3.5L57.5 52v11l5.5 4v3l-9-2.5-9 2.5v-3l5.5-4V52L36 55.5V52l14.5-7z"/>'),
    delta: svgUri('<rect width="108" height="108" rx="24" fill="#0B1F3B"/><rect width="108" height="8" fill="#C8102E"/><circle cx="54" cy="54" r="32" fill="none" stroke="#FFFFFF" stroke-width="2.2"/><path fill="#FFFFFF" d="M54 32l18 36-18-8-18 8z"/><path fill="#C8102E" d="M54 60l18 8-18 6-18-6z"/>'),
    teget: svgUri('<rect width="108" height="108" rx="24" fill="#0E1B2E"/><circle cx="54" cy="54" r="34" fill="none" stroke="#E5C484" stroke-width="2.4"/><circle cx="54" cy="54" r="22" fill="none" stroke="#4B5668" stroke-width="1.5"/><path fill="#F5C86E" d="M54 26l6 22 22 6-22 6-6 22-6-22-22-6 22-6z"/>'),
    swiss: svgUri('<rect width="108" height="108" rx="24" fill="#F7F8FA"/><circle cx="54" cy="54" r="34" fill="none" stroke="#0B1F3B" stroke-width="3.2"/><path fill="none" stroke="#0B1F3B" stroke-width="4.2" stroke-linecap="round" d="M48 42c0-4-12-4-12 2s12 5 12 12-12 6-12 1"/><ellipse cx="65" cy="50" rx="9" ry="11" fill="none" stroke="#0B1F3B" stroke-width="4.2"/><rect x="34" y="69" width="40" height="4" rx="2" fill="#C8102E"/>'),
  }
  function readIcon() {
    try { const v = localStorage.getItem(iconKey); return v && Object.hasOwn(ICONS, v) ? v : 'classic' } catch { return 'classic' }
  }
  function setIcon(value, persist = true) {
    const key = Object.hasOwn(ICONS, value) ? value : 'classic'
    root.dataset.icon = key
    if (persist) try { localStorage.setItem(iconKey, key) } catch {}
    const src = ICONS[key]
    const hdr = document.querySelector('header img')
    if (hdr) hdr.src = src
    const fav = document.querySelector('link[rel="icon"]')
    if (fav) fav.href = src
    for (const b of document.querySelectorAll('[data-icon-mode]')) {
      b.setAttribute('aria-checked', String(b.dataset.iconMode === key))
    }
  }
  function readShape() {
    try { return localStorage.getItem(shapeKey) === 'clean' ? 'clean' : 'soft' } catch { return 'soft' }
  }
  function setShape(value, persist = true) {
    root.dataset.shape = value === 'clean' ? 'clean' : 'soft'
    if (persist) try { localStorage.setItem(shapeKey, root.dataset.shape) } catch {}
    for (const b of document.querySelectorAll('[data-form-mode]')) {
      b.setAttribute('aria-checked', String(b.dataset.formMode === root.dataset.shape))
    }
  }
  setShape(readShape(), false)
  let mode = read(), telegram = null
  const resolve = () => mode !== 'auto' ? mode : telegram || (system?.matches ? 'dark' : 'light')
  const paintTelegram = color => {
    const tg = window.Telegram?.WebApp
    if (!tg) return
    try { tg.setHeaderColor?.(color); tg.setBackgroundColor?.(color) } catch {}
  }
  const syncPickers = () => {
    for (const b of document.querySelectorAll('[data-theme-mode]')) b.setAttribute('aria-checked', String(b.dataset.themeMode === mode))
  }
  function apply() {
    const next = resolve(), changed = root.dataset.theme !== next
    root.dataset.theme = next
    const color = next === 'dark' ? '#0B0C0E' : '#F7F8FA'
    document.querySelector('meta[name=theme-color]')?.setAttribute('content', color)
    paintTelegram(color)
    syncPickers()
    // Схемы маршрутов нарисованы пикселями: перерисовываем их в цветах новой темы.
    if (changed) for (const c of document.querySelectorAll('canvas')) c.skyobsRedraw?.()
  }
  function set(next) {
    mode = MODES.includes(next) ? next : 'auto'
    try { localStorage.setItem(KEY, mode) } catch {}
    apply()
  }
  function picker(en = false, t = (ru, english) => en ? english : ru) {
    const row = document.createElement('div'), label = document.createElement('span'), group = document.createElement('div')
    row.className = 'themePick'
    label.textContent = t('Оформление', 'Appearance')
    group.setAttribute('role', 'radiogroup')
    group.setAttribute('aria-label', label.textContent)
    for (const [id, text] of [['auto', t('Как в системе', 'System')], ['light', t('Светлая', 'Light')], ['dark', t('Тёмная', 'Dark')]]) {
      const b = document.createElement('button')
      b.type = 'button'; b.dataset.themeMode = id; b.textContent = text
      b.setAttribute('role', 'radio'); b.setAttribute('aria-checked', String(id === mode))
      b.onclick = () => set(id)
      group.append(b)
    }
    row.append(label, group)
    const forms = document.createElement('div'), title = document.createElement('span')
    const options = document.createElement('div')
    forms.className = 'themePick formPick'
    title.textContent = t('Форма интерфейса', 'Interface shape')
    options.setAttribute('role', 'radiogroup')
    options.setAttribute('aria-label', title.textContent)
    for (const [id, text] of [['clean', t('Чёткие линии', 'Clean lines')], ['soft', t('Мягкие формы', 'Soft curves')]]) {
      const b = document.createElement('button')
      b.type = 'button'
      b.dataset.formMode = id
      b.textContent = text
      b.setAttribute('role', 'radio')
      b.setAttribute('aria-checked', String(id === root.dataset.shape))
      b.onclick = () => setShape(id)
      options.append(b)
    }
    forms.append(title, options)
    const icons = document.createElement('div'), iconTitle = document.createElement('span')
    const iconOpts = document.createElement('div')
    icons.className = 'themePick iconPick'
    iconTitle.textContent = t('Иконка приложения', 'App icon')
    iconOpts.setAttribute('role', 'radiogroup')
    iconOpts.setAttribute('aria-label', iconTitle.textContent)
    for (const [id, text] of [
      ['classic', t('Классика', 'Classic')],
      ['graphite', t('Графит', 'Graphite')],
      ['delta', t('Delta', 'Delta')],
      ['teget', t('Тегет', 'Teget')],
      ['swiss', t('Swiss', 'Swiss')],
    ]) {
      const b = document.createElement('button')
      b.type = 'button'
      b.dataset.iconMode = id
      b.setAttribute('role', 'radio')
      b.setAttribute('aria-checked', String(id === (root.dataset.icon || readIcon())))
      const im = document.createElement('img')
      im.src = ICONS[id]; im.alt = ''; im.width = 28; im.height = 28
      const sp = document.createElement('span')
      sp.textContent = text
      b.append(im, sp)
      b.onclick = () => setIcon(id)
      iconOpts.append(b)
    }
    icons.append(iconTitle, iconOpts)
    const wrap = document.createElement('div')
    wrap.append(row, forms, icons)
    return wrap
  }
  window.skyobsTheme = {
    set, picker, setShape, setIcon,
    get mode() { return mode },
    get current() { return resolve() },
    useTelegram(tg) {
      const take = () => { telegram = tg?.colorScheme === 'dark' ? 'dark' : tg?.colorScheme === 'light' ? 'light' : null; apply() }
      tg?.onEvent?.('themeChanged', take)
      take()
    },
  }
  window.addEventListener('storage', e => {
    if (e.key === shapeKey || e.key === null) setShape(readShape(), false)
    if (e.key === iconKey || e.key === null) setIcon(readIcon(), false)
  })
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', () => setIcon(readIcon(), false))
  else setIcon(readIcon(), false)
  apply()
  system?.addEventListener?.('change', apply)
  window.addEventListener('storage', e => { if (e.key === KEY || e.key === null) { mode = read(); apply() } })
})()
