import {visaAvailable,visaScope} from './visa.mjs'
import {tr} from './i18n.mjs'
import {STORAGE_KEYS,writeLocalItem} from './storage-io.mjs'
const skyLinkAbout=()=>tr('Статус рейса, терминалы, выход, стойки и лента багажа.', 'Flight status, terminals, gate, check-in desks and baggage belt.')
const skyLinkTerms=()=>tr('Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.', 'Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request.')
const modules={
  get skylink(){return ['SkyLink',skyLinkAbout(),'Direct API',skyLinkTerms(),'https://skylinkapi.com/docs/']},
  calendar:['В календарь','Сохраните рейс файлом ICS. Изменения не синхронизируются.','Без ключа','Нажмите «В календарь» на сохранённом рейсе. Откройте файл ICS в календаре. Это копия плана без обновлений.'],
  map:['Схема пути','Увидите аэропорты и расстояние между ними. Это не трек самолёта.','Встроено','Схема между аэропортами из локального справочника. Координаты самолёта не запрашиваются.'],
  weather:['Погода','Проверьте температуру и ветер в обоих аэропортах. Повторное нажатие скроет прогноз.','Без ключа','Нажмите «Погода» в карточке. Open-Meteo получит координаты аэропортов. Кэш на 15 минут.','https://open-meteo.com/'],
  guest:['Встреча','Отправьте встречающему ссылку на один рейс без доступа к журналу.','Без ключа','На сайте создаётся копия на сутки. Содержимое остаётся в ссылке. На закрытом стенде доступен отзыв.'],
  logos:['Логотипы','Узнавайте перевозчика по эмблеме рядом с номером рейса.','Без ключа','Браузер запросит изображение по коду перевозчика у jsDelivr. Если логотипа нет, останется название.','https://github.com/spydogenesis/airlines-logo'],
  yandex:['Табло аэропорта','Посмотрите вылеты или прилёты аэропорта на выбранный день. Фактический вылет не подтверждается.','Яндекс Расписания · личный ключ','В «Мои API» выберите Яндекс Расписания и проверьте дату и аэропорт.','https://yandex.ru/dev/rasp/doc/ru/concepts/access'],
  sky:['Где самолёт','Проверьте последнюю точку борта по коду ICAO24. Нужны покрытие и известный код.','ADSB.lol или OpenSky','В «Мои API» выберите ADSB.lol или OpenSky при наличии разрешения. Для проверки нужен шестизначный ICAO24. Точка борта сама по себе не подтверждает рейс.','https://openskynetwork.github.io/opensky-api/rest.html'],
  oag:['Поиск и табло','Найдите рейс и сравните план с обновлённым временем, если перевозчик передал статус.','OAG, AeroDataBox или JSON','Выберите OAG или AeroDataBox в «Мои API». Введите личный ключ, номер и местную дату вылета, нажмите «Проверить и найти рейс». Для запроса по маршруту выберите OAG. Если у вас уже есть ответ Flight Instances v2, можно открыть JSON в «Поиск и табло».','https://developers.oag.com/'],
  variflight:['VariFlight MCP · API','Обогащение рейсов, живое табло по кнопке и резервный статус (два раздельных источника: VariFlight MCP и VariFlight API).','Личные ключи','VariFlight MCP (c-gw.variflight.com, токен vf_usr_…) участвует в цепочке обогащения, экстренном обновлении и открывает живое табло аэропортов по кнопке. VariFlight API (ai.variflight.com, X-API-Key, 1–2 ключа) работает отдельно для ручного поиска и резерва. Подключаются в «Мои API» как два независимых источника.','https://cmcp.variflight.com/en/console/'],
  visa:['Визы и документы','Офлайн-проверка виз, транзитных рисков, профиль документов и сверка MRZ. По умолчанию скрыто.','Без ключа','Локальный справочник (88 стран и территорий) и сверка MRZ без отправки данных на сервер. Пока модуль выключен, визовые элементы полностью скрыты из интерфейса.','https://www.iatatravelcentre.com/'],
  alerts:['Уведомления','Получайте сообщение в Telegram при изменении рейса. На публичном сайте недоступно.','Нужен сервер','Требуется разрешение владельца. В Mini App нажмите «Подписаться» в карточке. Для отключения откройте «Подписки Telegram». На локальном Node-стенде используйте /list и /stop. Отключение плитки только скрывает кнопку. Токен в браузер не вводите.','https://t.me/BotFather']
}
const presets={'Минимум':[],'В дороге':['map','weather','guest','logos','oag','skylink','variflight','yandex','sky'],'Все модули':Object.keys(modules)}
const storage=STORAGE_KEYS.MODULES
const vfMigKey='skyobs-vf-independent-v1'
const $=s=>document.querySelector(s)
export const enabled=new Set(presets['В дороге'])
try{
  const saved=JSON.parse(localStorage.getItem(storage))
  if(Array.isArray(saved)){
    enabled.clear()
    for(const k of saved)if(Object.hasOwn(modules,k))enabled.add(k)
    if(!localStorage.getItem('skyobs.skylink.enabled.v1')&&enabled.has('oag'))enabled.add('skylink')
    // One-time migration: until 4.0.40 VariFlight piggybacked on OAG. Keep it enabled once for existing keys/OAG users.
    if(!localStorage.getItem(vfMigKey)){
      const rawKeys=JSON.parse(localStorage.getItem('skyobs_keys_v1')||'{}')
      if(rawKeys?.variflight?.key||enabled.has('oag'))enabled.add('variflight')
      localStorage.setItem(storage,JSON.stringify([...enabled]))
      localStorage.setItem(vfMigKey,'1')
    }
    if(!localStorage.getItem('skyobs.skylink.enabled.v1')){
      localStorage.setItem(storage,JSON.stringify([...enabled]))
      localStorage.setItem('skyobs.skylink.enabled.v1','1')
    }
  }else if(!localStorage.getItem(vfMigKey)){
    localStorage.setItem(vfMigKey,'1')
  }
}catch{}
export function setupBuilder(apply,hosted,hasKey,paint){
  const dialog=$('#builder'),tiles=$('#tiles')
  if(!hosted)enabled.delete('alerts')
  const checks=new Map()
  const available=keys=>keys.filter(k=>(hosted||k!=='alerts')&&(k!=='visa'||visaAvailable()))
  const preview=()=>{
    const picks=[...checks].filter(([,el])=>!el.disabled&&el.checked).map(([k])=>k)
    $('#count').textContent=picks.length+' из '+available(Object.keys(modules)).length
    for(const el of $('#sample').querySelectorAll('[data-module]'))el.hidden=!picks.includes(el.dataset.module)
    $('#badges').replaceChildren()
    for(const k of ['calendar','guest','logos','oag','skylink','variflight','yandex','sky','visa','alerts'])if(picks.includes(k)){
      const part=document.createElement('span')
      part.textContent=modules[k][0]
      $('#badges').append(part)
    }
    for(const btn of $('#sets').children){
      const set=available(presets[btn.dataset.set])
      btn.setAttribute('aria-pressed',set.length===picks.length&&picks.every(k=>set.includes(k)))
    }
  }
  const set=keys=>{for(const [k,box] of checks)box.checked=!box.disabled&&keys.includes(k);preview()}
  for(const [name,keys] of Object.entries(presets)){
    const btn=document.createElement('button')
    btn.textContent=name;btn.dataset.set=name;btn.onclick=()=>set(keys)
    $('#sets').append(btn)
  }
  for(const [key,[title,desc,badge,info,url]] of Object.entries(modules)){
    const tile=document.createElement('label')
    tile.dataset.moduleTile=key
    const box=document.createElement('input')
    box.type='checkbox';box.onchange=preview
    box.disabled=key==='alerts'&&!hosted
    if(box.disabled)tile.className='unavailable'
    checks.set(key,box);tile.append(box)
    for(const [tag,value] of [['strong',title],['span',desc],['small',box.disabled?'Недоступно на сайте':badge]]){
      const part=document.createElement(tag);part.textContent=value;tile.append(part)
    }
    tiles.append(tile)
    const help=document.createElement('details')
    const heading=document.createElement('summary')
    heading.textContent=title+' · '+badge
    const p=document.createElement('p')
    p.textContent=(key==='alerts'&&!hosted?'На тестовой странице подписки недоступны. ':'')+info
    help.append(heading,p)
    if(key==='visa')help.dataset.visaHelp=''
    if(url){
      const link=document.createElement('a')
      link.href=url;link.rel='noreferrer';link.target='_blank';link.textContent='Открыть источник ↗'
      help.append(link)
    }
    $('#instructions').append(help)
  }
  const refreshVisa=()=>{
    const box=checks.get('visa'),tile=box.parentElement
    const {title,citizens,languages,notice}=visaScope()
    const help=$('#instructions [data-visa-help]')
    if(box.disabled===visaAvailable())box.checked=visaAvailable()&&enabled.has('visa')
    box.disabled=!visaAvailable()
    if(box.disabled)box.checked=false
    tile.classList.toggle('unavailable',box.disabled)
    tile.querySelector('strong').textContent=title
    tile.querySelector('span').textContent=citizens+'. '+languages
    tile.querySelector('small').textContent=notice
    help.hidden=box.disabled
    if(box.disabled)help.open=false
    preview()
  }
  refreshVisa()
  $('#custom').onclick=()=>{refreshVisa();checks.get('oag').parentElement.querySelector('small').textContent=hasKey()?'Есть личный ключ · статус в «Мои API»':'JSON · ключ не задан'
    paint($('#sample canvas'))
    set([...enabled]);dialog.showModal();dialog.scrollTop=0}
  $('#cancelSetup').onclick=()=>dialog.close()
  $('#saveSetup').onclick=()=>{
    const keys=[...checks].filter(([,el])=>!el.disabled&&el.checked).map(([k])=>k)
    if(!visaAvailable()&&enabled.has('visa'))keys.push('visa')
    const res=writeLocalItem(storage,JSON.stringify(keys))
    if(!res.ok)$('#notice').textContent='Настройки действуют до перезагрузки.'
    enabled.clear();keys.forEach(k=>enabled.add(k))
    dialog.close();apply()
  }
  return refreshVisa
}
