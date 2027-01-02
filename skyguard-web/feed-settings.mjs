import {tr,getWebLang} from './i18n.mjs'
import {STORAGE_KEYS,writeLocalItem} from './storage-io.mjs'

export const feedGroups=[
  ['adsb','fi','metar','meteo','air','aurora'],
  ['skylink','yandex','sky','rapid'],
  ['oag','variflight_mcp','variflight']
]
const storeKey=STORAGE_KEYS.DISABLED_SOURCES
const counts=new Map()
let disabled=new Set()
function load(){
  try{
    const ids=JSON.parse(globalThis.localStorage?.getItem(storeKey)||'[]')
    if(Array.isArray(ids))disabled=new Set(ids)
  }catch{}
}
load()
globalThis.window?.addEventListener('storage',e=>{if(e.key===storeKey||e.key===null)load()})

export function setFeed(id,enabled){
  if(!feedGroups.flat().includes(id))throw Error('source')
  const next=new Set(disabled)
  if(enabled)next.delete(id)
  else next.add(id)
  const res=writeLocalItem(storeKey,JSON.stringify([...next]))
  if(!res.ok)throw res.error||Error('storage')
  disabled=next
}
export const feedOn=id=>!disabled.has(id)
export const sessionRequests=id=>counts.get(id)||0
export function trackRequest(id){
  if(!feedOn(id))return false
  counts.set(id,sessionRequests(id)+1)
  return true
}
export const feedNames={adsb:'ADSB.lol',fi:'adsb.fi',metar:'METAR · AviationWeather',meteo:'Open-Meteo',
  air:'Open-Meteo · AQI',aurora:'NOAA · OVATION',skylink:'SkyLink',get yandex(){return tr('Яндекс Расписания','Yandex Schedules')},
  sky:'OpenSky Network',rapid:'AeroDataBox',oag:'OAG Flight Info',variflight_mcp:'VariFlight MCP',variflight:'VariFlight API'}

export function guideCopy(lang=getWebLang()){
  const groups=[tr("Бесплатные без ключа", "Free without a key",lang),tr("Бесплатные с ключом", "Free with a key",lang),tr("Платные и пробные", "Paid and trial plans",lang)]
  const benefits={adsb:tr("Живые координаты. Если нет сигнала у одного приёмника, проверяем другую сеть.", "Live positions. If one receiver network has no signal, we check the other.",lang),metar:tr("Наблюдения на аэродроме, включая видимость и ветер.", "Airport observations, including visibility and wind.",lang),meteo:tr("Прогноз погоды к вылету и прилёту, качество воздуха.", "Departure and arrival forecasts and air quality.",lang),aurora:tr("Возможно северное сияние", "Possible aurora",lang),skylink:tr("SkyLink проверяет выход перед вылетом, затем отправление, прибытие и ленту багажа. На каждом этапе возможна одна автоматическая проверка.", "SkyLink checks the gate before departure, then departure, arrival and the baggage belt. Each stage allows one automatic check.",lang),yandex:tr("Расписание и табло, даже когда фактический вылет ещё неизвестен.", "Schedules and airport boards, even before departure is confirmed.",lang),sky:tr("Положение по адресу борта и история полётов при наличии доступа.", "Positions by aircraft address and flight history where available.",lang),rapid:tr("Модель и регистрация самолёта. Повторные автоматические проверки статуса ограничены для экономии единиц.", "Aircraft model and registration. Repeated automatic status checks are limited to save units.",lang),
    oag:tr("Плановое и уточнённое время, терминал и выход. Полезен при изменениях расписания.", "Scheduled and revised times, terminal and gate. Useful for schedule changes.",lang),variflight_mcp:tr("Живое табло и уточнение статуса, когда других данных недостаточно.", "Live boards and status updates when other sources lack details.",lang),variflight:tr("Дополнительная проверка рейса вручную за баллы.", "An extra manual flight check using credits.",lang),extras:tr("Варианты пересадок и справочные данные аэропортов.", "Connection options and airport reference data.",lang)}
  return {title:tr("Источники и подключение", "Sources and setup",lang),groups,how:tr("Как уточняются данные рейса", "How flight details are updated",lang),notice:tr("Отключение останавливает новые запросы. Ключи и сохранённые данные остаются на устройстве.", "Turning a source off stops new requests. Keys and saved data stay on this device.",lang),setup:tr("Подключение", "Setup",lang),access:tr("Настройки доступа", "Access settings",lang),counts:tr("Запросы за сеанс", "Requests this session",lang),units:tr("Оценка в единицах", "Estimated units",lang),benefits,
    steps:[tr("На Android поиск по номеру объединяет ответы подключённых источников. На сайте вы выбираете один источник.", "On Android, flight number search combines results from connected sources. On the web, you choose one source.",lang),tr("Для обновления сверяем рейс, дату и маршрут. Прогноз не заменяет подтверждённое время.", "We match the flight, date and route. An estimate never replaces a confirmed time.",lang),benefits.skylink,'ADSB.lol · adsb.fi — '+benefits.adsb,'METAR — '+benefits.metar,
      'Open-Meteo — '+benefits.meteo,'AeroDataBox — '+benefits.rapid]}
}

export function aeroStatusDue(row,now,last=0){
  const departed=row.dep?.actual||row.airborne||/в полёте|вылетел|на подлёте|en route|in flight|departed/i.test(row.status||'')
  const left=((departed?row.arr?.time||row.arrival:row.dep?.time||row.departure)-now)/60000
  const minutes=!departed&&left>1440?360:left>=-60&&left<=(departed?45:120)?15:60
  const previous=Math.max(last,row.updated||0)
  return !previous||now<previous||now-previous>=minutes*60000
}
