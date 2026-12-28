// Тема сайта: auto (как в системе), light или dark. Подключается в <head> до первой отрисовки,
// поэтому обычный скрипт, а не модуль: страница не мигает чужой темой.
(() => {
  const KEY = 'skyobs-theme', MODES = ['auto', 'light', 'dark'], root = document.documentElement
  const system = window.matchMedia?.('(prefers-color-scheme: dark)')
  const read = () => { try { const v = localStorage.getItem(KEY); return MODES.includes(v) ? v : 'auto' } catch { return 'auto' } }
  const shapeKey = 'skyobs-shape'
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
    const color = next === 'dark' ? '#0B1221' : '#F2F5FA'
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
  function picker(en = false) {
    const row = document.createElement('div'), label = document.createElement('span'), group = document.createElement('div')
    row.className = 'themePick'
    label.textContent = en ? 'Appearance' : 'Оформление'
    group.setAttribute('role', 'radiogroup')
    group.setAttribute('aria-label', label.textContent)
    for (const [id, text] of en ? [['auto', 'System'], ['light', 'Light'], ['dark', 'Dark']] : [['auto', 'Как в системе'], ['light', 'Светлая'], ['dark', 'Тёмная']]) {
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
    title.textContent = en ? 'Interface shape' : 'Форма интерфейса'
    options.setAttribute('role', 'radiogroup')
    options.setAttribute('aria-label', title.textContent)
    for (const [id, text] of [['clean', en ? 'Clean lines' : 'Чёткие линии'], ['soft', en ? 'Soft curves' : 'Мягкие формы']]) {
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
    const wrap = document.createElement('div')
    wrap.append(row, forms)
    return wrap
  }
  window.skyobsTheme = {
    set, picker, setShape,
    get mode() { return mode },
    get current() { return resolve() },
    useTelegram(tg) {
      const take = () => { telegram = tg?.colorScheme === 'dark' ? 'dark' : tg?.colorScheme === 'light' ? 'light' : null; apply() }
      tg?.onEvent?.('themeChanged', take)
      take()
    },
  }
  window.addEventListener('storage', e => { if (e.key === shapeKey || e.key === null) setShape(readShape(), false) })
  apply()
  system?.addEventListener?.('change', apply)
  window.addEventListener('storage', e => { if (e.key === KEY || e.key === null) { mode = read(); apply() } })
})()
