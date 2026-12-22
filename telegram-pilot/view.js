const token = location.hash.slice(1) || new URLSearchParams(location.search).get('tgWebAppStartParam')
history.replaceState(null, '', '/')
const title = document.querySelector('h1')
const time = document.querySelector('strong')
const info = document.querySelector('p')
let timer
async function refresh() {
  clearTimeout(timer)
  try {
    const response = await fetch('/snapshot', {method:'POST',headers:{'X-Flight-Link':token}})
    if (!response.ok) throw Error()
    const data = await response.json()
    title.textContent = data.number + ' → ' + data.airport
    time.textContent = data.eta.slice(11,16) + ' · Т' + data.terminal
    info.textContent = data.eta.slice(0,10) + ' · UTC' + data.eta.slice(16) +
      ' · Снимок на ' + new Date(data.updated).toLocaleTimeString('ru') + '. Данные учебные.'
    timer = setTimeout(refresh, Math.max(1000, Math.min(30000, data.expires - Date.now())))
  } catch {
    title.textContent = 'Рейс недоступен'
    time.textContent = ''
    info.textContent = 'Проверьте соединение или запросите новую ссылку.'
  }
}
document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh() })
refresh()
