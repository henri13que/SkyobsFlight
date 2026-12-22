import {dashboard,agentDialog,syncPublication,forClient,showTracking} from './agent.mjs'
const canPublish=location.origin==='https://skyobs.pages.dev'
const checksByFlight=new Map()
import {chains,estimateMct} from './routes.mjs'
import {parseIcsFlights} from './ics.mjs'
import {setupJournal} from './journal.mjs'
import {setupSources,boardText,attribution} from './sources.mjs'
import {createPersonalClient,explain,providerLabels} from './api-client.mjs'
import {calendar,flight,timeline,shareText} from './model.mjs'
import {wall,instant,km,duration,connection,draw,friendlyTimeZone} from './routes.mjs'
import {parseFlights as parseOag,canonical,mergeFacts} from './normalize.mjs'
import {enabled,setupBuilder} from './builder.mjs'
const $=s=>document.querySelector(s)
const fragment=new URLSearchParams(location.hash.slice(1))
const standalone=document.documentElement.dataset.mode==='local'
const snapshot=fragment.get('snapshot')
const viewKey=fragment.has('snapshot')?(snapshot||'invalid'):(standalone?null:fragment.get('flight'))
const store='skyguard-web-v1'
const zone=Intl.DateTimeFormat().resolvedOptions().timeZone
const date=new Intl.DateTimeFormat('ru',{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'})
const format=t=>date.format(t)
const notice=text=>$('#notice').textContent=text
let catalog={airports:{},airlines:{},lines:[]}
const port=code=>catalog.airports[code]
const tz=code=>port(code)?.[2]||'UTC'
const local=(t,code)=>wall(t,tz(code)).replace(/^(\d+)-(\d+)-(\d+)T/,'$3.$2.$1 ')+'\n'+friendlyTimeZone(tz(code),t)
const describe='Местное время аэропортов'
$('#zone').textContent=describe
$('#formZone').textContent='Для неизвестных аэропортов выберите UTC или время устройства.'
let rows=[], editing=null, shared=null, expiry, showTarget=null
try {
  const data=JSON.parse(localStorage.getItem(store)||'[]')
  rows=data.map(row=>({...row,...flight(row)}))
} catch {notice('Не удалось прочитать локальный список.')}
function save(next){
  try{localStorage.setItem(store,JSON.stringify(next))}
  catch {notice('Хранилище недоступно. Изменения не сохранены.');return false}
  rows=next
  if(canPublish)for(const row of rows)syncPublication(clientRow(row),catalog,rows.map(clientRow))
  render()
  return true
}
async function api(path,data){
  const r=await fetch('/'+path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(data)})
  if(!r.ok)throw Error(String(r.status))
  return r.json()
}

const form=$('#form')
function places(){
  $('#places').textContent=['from','to'].map(k=>port(form.elements[k].value.trim().toUpperCase())).filter(Boolean).map(p=>p[0]+' · '+p[1]+' · '+p[2]).join(' → ')
}
for(const el of document.querySelectorAll('[list=ports]')){
  el.oninput=()=>{
    const q=el.value.trim().toUpperCase()
    const list=$('#ports')
    list.replaceChildren()
    if(q)for(const [code,p] of Object.entries(catalog.airports)){
      if([code,p[0],p[1],p[5]].some(x=>x?.toUpperCase().includes(q)))list.append(new Option(code+' · '+p[0]+' · '+p[1]+' '+p[5],code))
      if(list.children.length===15)break
    }
    places()
  }
}
function inputZone(code){
  const choice=$('#tz').value
  if(choice==='airport'&&!port(code)?.[2])throw Error('Выберите аэропорт из списка или переключитесь на UTC.')
  return choice==='airport'?tz(code):choice==='device'?zone:'UTC'
}
function edit(row){
  editing=row
  form.reset()
  $('#title').textContent=row?'Изменить рейс':'Добавить рейс'
  $('#error').textContent=''
  for(const key of ['number','from','to','terminal']) form.elements[key].value=row?.[key]||''
  places()
  if(row){
    $('#tz').value='UTC'
    for(const key of ['departure','arrival'])form.elements[key].value=wall(row[key],'UTC')
  }
  $('#editor').showModal()
}
$('#add').onclick=()=>supported().length?$('#search').click():edit(null)
$('#cancel').onclick=()=>$('#editor').close()
form.onsubmit=e=>{
  e.preventDefault()
  const raw=Object.fromEntries(new FormData(form))
  for(const key in raw)raw[key]=raw[key].trim().toUpperCase().replaceAll(' ','')
  try{
    for(const key of ['departure','arrival']){
      raw[key]=instant(raw[key],inputZone(key==='departure'?raw.from:raw.to))
    }
    const row=flight(raw)
    if(editing&&['number','from','to','departure','arrival','terminal'].every(k=>editing[k]===row[k]))Object.assign(row,editing)
    if(rows.some(r=>r!==editing && r.number===row.number && r.departure===row.departure)){
      $('#error').textContent='Этот рейс уже в списке.'
      return
    }
    if(save(editing?rows.map(r=>r===editing?row:r):[...rows,row])) $('#editor').close()
  }catch(e){$('#error').textContent=e.message!=='flight'?e.message:'Проверьте номер, трёхбуквенные коды и время. Прилёт должен быть позже вылета в пределах суток.'}
}
$('#demo').onclick=()=>{
  const dep=Math.floor(Date.now()/60000)*60000-5400000
  save([{number:'ZZ101',from:'CDG',to:'HKG',terminal:'1',departure:dep,arrival:dep+41400000,demo:true}])
}
function action(node,label,fn,style='quiet'){
  const b=document.createElement('button')
  b.className=style
  b.textContent=label
  b.onclick=async()=>{
    b.disabled=true
    try{await fn()}catch{notice('Не удалось выполнить действие. Проверьте подключение.')}
    finally{b.disabled=false}
  }
  node.append(b)
}
async function issue(row){
  const grant=await api('issue',flight(row))
  if(!save(rows.map(r=>r===row?{...row,grant}:r))){
    await api('revoke',grant)
  }
}
async function revoke(row){
  try{await api('revoke',row.grant)}catch(err){if(err.message!=='404')throw err}
  save(rows.map(r=>r===row?{...r,grant:undefined}:r))
  notice('Ссылка закрыта.')
}
function preview(row){
  const text=shareText(row,zone)
  $('#summary').textContent=text
  $('#copied').textContent=''
  const tg=fragment.has('tgWebAppData') && window.Telegram?.WebApp
  const telegram=standalone && tg && typeof tg.openTelegramLink==='function'
  if(telegram)$('#summary').textContent=location.origin+'/\n'+text
  const send=$('#send')
  send.hidden=!telegram && !navigator.share
  send.textContent=telegram?'Выбрать чат…':'Поделиться…'
  send.onclick=async()=>{
    try{
      if(telegram){
        const query=new URLSearchParams({url:location.origin+'/',text})
        tg.openTelegramLink('https://t.me/share/url?'+query)
      }else await navigator.share({text})
    }catch(e){
      if(e.name!=='AbortError')$('#copied').textContent='Скопируйте текст и вставьте его в чат.'
    }
  }
  $('#copy').onclick=async()=>{
    try{
      await navigator.clipboard.writeText(text)
      $('#copied').textContent='Текст скопирован'
    }catch{
      const range=document.createRange()
      range.selectNodeContents($('#summary'))
      const selection=window.getSelection()
      selection.removeAllRanges()
      selection.addRange(range)
      $('#copied').textContent='Выберите «Копировать» для выделенного текста.'
    }
  }
  $('#dismiss').onclick=()=>$('#share').close()
  $('#share').showModal()
}
function exportCalendar(items){
  const url=URL.createObjectURL(new Blob([calendar(items)],{type:'text/calendar;charset=utf-8'}))
  const link=document.createElement('a')
  link.href=url
  link.download='SkyObs-'+items[0].number+(items.length>1?'-trip':'')+'.ics'
  document.body.append(link)
  link.click()
  link.remove()
  setTimeout(()=>URL.revokeObjectURL(url),60000)
  notice('Файл ICS подготовлен · плановое время без автоматических обновлений.')
}
function renderFlightExtras(container,row){
  const a=port(row.from),b=port(row.to),srcTz=tz(row.from),dstTz=tz(row.to)
  const dep=row.dep?.time??row.departure,arr=row.arr?.time??row.arrival
  const grid=document.createElement('dl');grid.className='extraFacts'
  const add=(label,value)=>{
    if(!value)return
    const dt=document.createElement('dt');dt.textContent=label
    const dd=document.createElement('dd');dd.textContent=value
    grid.append(dt,dd)
  }
  const stamp=(ms,z)=>wall(ms,z).slice(11)+' · '+new Date(ms).toLocaleDateString('ru',{timeZone:z,day:'numeric',month:'short'})
  add('В пути / расстояние',[arr>dep?duration(arr-dep):'',a&&b?km(a,b)+' км':''].filter(Boolean).join(' · '))
  if(a?.[5]||b?.[5])add('Коды ICAO',(a?.[5]||row.from)+' → '+(b?.[5]||row.to))
  if(srcTz!==dstTz){
    const offsetDiff=Math.round((Date.parse(wall(dep,dstTz)+'Z')-Date.parse(wall(dep,srcTz)+'Z'))/60000)
    const sign=offsetDiff>0?'+':'−',abs=Math.abs(offsetDiff)
    const diffText=abs%60===0?(abs/60)+' ч':Math.floor(abs/60)+' ч '+abs%60+' мин'
    add('По поясу вылета ('+row.from+')',stamp(dep,srcTz)+' → '+stamp(arr,srcTz)+' (разница '+sign+diffText+')')
  }
  add('Время в UTC',stamp(dep,'UTC')+' → '+stamp(arr,'UTC'))
  if(row.dep?.time&&row.dep.time!==row.departure)add('Вылет по плану',stamp(row.departure,srcTz))
  if(row.arr?.time&&row.arr.time!==row.arrival)add('Прилёт по плану',stamp(row.arrival,dstTz))
  if(row.model||row.registration)add('Воздушное судно',[row.model,row.registration].filter(Boolean).join(' · '))
  const wx=[row.from,row.to].map(k=>forecasts.get(k)).filter(o=>o?.until>Date.now()).map(o=>o.text)
  if(wx.length)add('Погода (кэш)',wx.join(' / '))
  const lastCheck=checksByFlight.get(checkKey(row))
  add('Источник',row.updated?(row.source||'OAG')+(row.imported?' (импорт)':'')+' · обновлено '+format(row.updated):'Вручную · без онлайн-проверки')
  if(lastCheck)add('Последняя проверка',lastCheck)
  container.append(grid)
}
function show(row){
  const card=$('#card').content.firstElementChild.cloneNode(true)
  const put=(field,value)=>{const node=card.querySelector('.'+field);if(node)node.textContent=value}
  for(const k of ['number','from','to'])put(k,row[k])
  put('departure',local(row.departure,row.from))
  put('arrival',local(row.arrival,row.to))
  const a=port(row.from),b=port(row.to)
  const carrier=row.number.match(/^[A-Z]{3}(?=\d)/)?.[0]||row.number.slice(0,2)
  if(!viewKey&&!row.demo&&enabled.has('logos')&&/^[A-Z0-9]{2}$/.test(carrier)){
    const logo=new Image()
    logo.alt=carrier;logo.referrerPolicy='no-referrer';logo.onerror=()=>logo.remove()
    logo.src='https://cdn.jsdelivr.net/gh/spydogenesis/airlines-logo@latest/airlines-logo/200x200/'+carrier+'.png'
    card.querySelector('.number').prepend(logo)
  }
  put('carrier',[catalog.airlines[carrier],a?.[0],b?.[0]].filter(Boolean).join(' · '))
  const canvas=card.querySelector('canvas')
  if(a&&b&&enabled.has('map')){
    canvas.hidden=false
    draw(canvas,a,b,catalog.lines)
  }
  put('details',duration(row.arrival-row.departure)+(a&&b?' · '+km(a,b)+' км'+(canvas.hidden?'':' · схема'):''))
  if(row.updated&&!viewKey)put('live',live(row))
  const weatherId=[row.number,row.from,row.to,row.departure].join('/')
  const open=expandedWeather.has(weatherId)
  if(enabled.has('weather')&&open)put('weather',weatherText(row)||'Погода недоступна или устарела')
  put('kind',viewKey?'СНИМОК':row.demo?'ПРИМЕР':row.updated?(row.source||'OAG')+' · ПЛАН':'ВРУЧНУЮ')
  put('terminal',row.terminal?'Терм. '+row.terminal:'')
  const {label,progress,minutes}=timeline(row,Date.now())
  card.querySelector('progress').value=progress
  put('remaining',label+(minutes?' · '+duration(minutes*60000):''))
  const actions=card.querySelector('.actions')
  let detail=null
  if(!viewKey&&!row.demo){
    detail=document.createElement('details')
    detail.className='flightExtra'
    const heading=document.createElement('summary')
    heading.textContent='Подробнее'
    detail.append(heading)
    detail.addEventListener('toggle',()=>{
      if(detail.open&&detail.children.length===1)renderFlightExtras(detail,row)
    })
    actions.before(detail)
    if(canPublish)action(actions,'Отслеживание для клиента',async()=>{
      if(active('weather'))await Promise.allSettled([row.from,row.to].filter(port).map(weather))
      agentDialog(clientRow(row),catalog,rows.map(clientRow))
    },'')
  }
  if(!viewKey){
    action(actions,'Поделиться',()=>preview(row),'')
    if(a&&b&&enabled.has('weather')){
      const toggle=document.createElement('button')
      toggle.className='quiet'
      const paint=active=>{
        toggle.textContent=active?'Скрыть погоду':'Погода'
        toggle.setAttribute('aria-expanded',String(active))
      }
      paint(open)
      toggle.onclick=async()=>{
        if(expandedWeather.delete(weatherId)){render();return}
        expandedWeather.add(weatherId);paint(true)
        const weatherEl=card.querySelector('.weather')
        if(weatherEl)weatherEl.textContent='Запрашиваю текущую погоду…'
        else{
          const loading=document.createElement('small')
          loading.className='weather'
          loading.textContent='Запрашиваю текущую погоду…'
          (detail||actions).before(loading)
        }
        await Promise.allSettled([weather(row.from),weather(row.to)])
        if(canPublish&&!viewKey)syncPublication(clientRow(row),catalog,rows.map(clientRow))
        if(expandedWeather.has(weatherId))render()
      }
      actions.append(toggle)
    }
    if(!row.demo&&enabled.has('calendar'))action(actions,'В календарь',()=>exportCalendar([row]))
    if(!row.demo&&standalone&&enabled.has('guest'))action(actions,'Для встречи',()=>guest(row))
  }
  if(viewKey){
    put('meta','Создан '+format(row.updated)+' · доступ до '+format(row.expires))
  }else if(!standalone && row.grant?.expires>Date.now()){
    const url=location.origin+'/#flight='+row.grant.key
    put('meta','Снимок доступен до '+format(row.grant.expires)+'. Для правки отзовите ссылку.')
    action(actions,'Копировать ссылку',async()=>{
      try{await navigator.clipboard.writeText(url);notice('Ссылка скопирована.')}
      catch{prompt('Скопируйте ссылку',url)}
    })
    action(actions,'Отозвать',()=>revoke(row),'quiet danger')
  }else{
    if(!row.demo){
      if(!standalone&&enabled.has('alerts'))action(actions,'Подписаться',()=>subscribe(row))
      const available=enabled.has('oag')
      const channel=standalone?'Уведомления · только в открытом окне':enabled.has('alerts')?'Подписка · Telegram':'Подписка выключена'
      const reason=!available?'Модуль поиска выключен':!client.has('oag')&&!client.has('rapid')?'Для статуса подключите OAG или AeroDataBox':!row.updated?'Статус ещё не запрашивался':''
      put('meta',[checksByFlight.get(checkKey(row)),reason,channel].filter(Boolean).join(' · '))
      if(available)action(actions,'Обновить статус',()=>update(row))
      action(actions,'Изменить',()=>edit(row))
      if(!standalone&&enabled.has('guest'))action(actions,'Ссылка на сутки',()=>issue(row),'')
    }
    action(actions,'Удалить',()=>{if(row.demo||confirm('Удалить рейс '+row.number+'?'))save(rows.filter(r=>r!==row))},'quiet danger')
  }
  if(!viewKey&&!row.demo){
    const meta=card.querySelector('.meta')
    card.replaceChildren()
    card.className='trackedCard'
    const host=showTarget||$('#cards')
    host.append(card)
    const data=forClient(open?clientRow(row):row,catalog)
    showTracking(card,data,catalog,'',false,{map:enabled.has('map'),logos:enabled.has('logos'),zone:'local'})
    if(open&&!data.originWeather&&!data.destinationWeather){
      const note=document.createElement('small');note.className='weather';note.textContent='Погода пока недоступна';card.append(note)
    }
    card.append(detail,actions,meta)
    return
  }
  (showTarget||$('#cards')).append(card)
}
function checkKey(r){return [r.number,r.from,r.to,r.departure].join("/")}
function render(){
  $('#cards').replaceChildren()
  $('#intro').hidden=!!viewKey||rows.length>0
  if(viewKey){if(shared && shared.expires>Date.now())show(shared);return}
  const now=Date.now()
  const groups=chains(rows,now)
  const activeGroups=groups.filter(g=>g.some(r=>(r.arr?.time??r.arrival)>now))
  const archivedGroups=groups.filter(g=>g.every(r=>(r.arr?.time??r.arrival)<=now))
  const paintGroup=(group,target)=>{
    group.forEach((r,i)=>{
      const a=group[i-1],msg=connection(a,r,catalog.airports)
      if(msg){
        const mct=estimateMct(a,r,catalog.airports)
        const detail=document.createElement('details')
        detail.className='autoLink'+(msg.startsWith('Ниже MCT')||msg.startsWith('Риск')?' risky':'')
        const heading=document.createElement('summary')
        heading.textContent=msg
        const arrival=a.arr?.time??a.arrival,departure=r.dep?.time??r.departure
        const value=(t,point,code)=>{
          const zone=catalog.airports[code]?.[2]||'UTC'
          return code+' · '+wall(t,zone).replace('T',' ')+' · '+(!point?'план':point.actual?'факт':'оценка')
        }
        detail.append(heading)
        const parts=[a.number+' → '+r.number,'Прилёт · '+value(arrival,a.arr,a.to),
          'Вылет · '+value(departure,r.dep,r.from)]
        if(mct)parts.push('MCT ≈ '+mct.minutes+' мин · '+mct.reason+' ('+mct.source+')')
        if(r.departure>=a.arrival&&r.departure-a.arrival!==departure-arrival)parts.push('По плану · '+duration(r.departure-a.arrival))
        if(departure>now&&departure>arrival)parts.push('С учётом прилёта осталось · '+duration(departure-Math.max(now,arrival)))
        if(r.gate)parts.push('Выход · '+r.gate)
        parts.push('Время на багаж, контроль и дорогу не вычтено.')
        for(const part of parts){
          const p=document.createElement('p');p.textContent=part;detail.append(p)
        }
        target.append(detail)
      }
      const prevParent=showTarget
      showTarget=target
      show(r)
      showTarget=prevParent
    })
  }
  for(const group of activeGroups)paintGroup(group,$('#cards'))
  if(archivedGroups.length){
    const count=archivedGroups.reduce((n,g)=>n+g.length,0)
    const fold=document.createElement('details')
    fold.className='archiveFold'
    const sum=document.createElement('summary')
    sum.textContent='Завершённые и архив ('+count+')'
    fold.append(sum)
    for(const group of archivedGroups)paintGroup(group,fold)
    $('#cards').append(fold)
  }
}
const icsInput=$('#icsFile')
if(icsInput)icsInput.onchange=async()=>{
  const file=icsInput.files?.[0];icsInput.value=''
  if(!file)return
  if(file.size>2*1024*1024){notice('Файл .ics слишком большой (до 2 МБ).');return}
  try{
    const {flights,skipped}=parseIcsFlights(await file.text())
    const fresh=flights.filter(f=>!rows.some(r=>r.number===f.number&&r.departure===f.departure))
    if(!fresh.length){notice(skipped?'В файле не найдены новые рейсы (пропущено: '+skipped+').':'Все рейсы из .ics уже добавлены.');return}
    if(confirm('Добавить рейсов из .ics: '+fresh.length+(skipped?' (пропущено: '+skipped+')':'')+'?')){
      save([...rows,...fresh])
      notice('Добавлено из .ics: '+fresh.length)
    }
  }catch{notice('Не удалось прочитать файл .ics.')}
}
async function refresh(){
  if(!viewKey)return render()
  if(fragment.has('snapshot')){
    try{
      const data=JSON.parse(atob(snapshot))
      if(!Number.isSafeInteger(data.updated)||data.updated>Date.now()+60000||Date.now()>=data.updated+86400000)throw Error()
      shared={...flight(data),updated:data.updated,expires:data.updated+86400000}
      notice('Копия для встречи · без обновлений')
    }catch{shared=null;notice('Снимок недействителен или истёк.')}
    return render()
  }
  try{
    shared=await api('view',{key:viewKey})
    clearTimeout(expiry)
    expiry=setTimeout(()=>{shared=null;render();notice('Срок ссылки истёк.')},Math.max(0,shared.expires-Date.now()))
    notice('')
  }catch(err){shared=null;notice(err.message==='404'?'Ссылка недействительна или отозвана.':'Нет соединения с сервером.')}
  render()
}
if(viewKey){
  $('#mainTabs').hidden=true
  $('#tools').hidden=true
  $('#add').hidden=true
  $('h1').textContent='Встреча'
}
if(fragment.has('tgWebAppData')){
  // Reserve room before the SDK is ready, including guest sessions.
  const layout=platform=>{
    document.documentElement.dataset.tg=/^(android|android_x|ios)$/.test(platform)?'mobile':
      /^(tdesktop|macos|weba|webk|web)$/.test(platform)?'desktop':'auto'
  }
  layout(fragment.get('tgWebAppPlatform'))
  const sdk=document.createElement('script')
  sdk.src='https://telegram.org/js/telegram-web-app.js'
  sdk.onload=async()=>{
    const tg=window.Telegram?.WebApp
    if(tg?.platform)layout(tg.platform)
    tg?.ready()
    tg?.expand()
    if(standalone){
      $('#host').textContent='TG · ГОСТЬ'
      return
    }
    try{
      await api('telegram',{initData:tg?.initData})
      $('#host').textContent='TELEGRAM'
    }catch{$('#host').textContent='TG · ГОСТЬ'}
  }
  sdk.onerror=()=>$('#host').textContent='TG · ГОСТЬ'
  document.head.append(sdk)
}
const forecasts=new Map(),expandedWeather=new Set()
if(canPublish&&!viewKey){
  $('#agentPanel').hidden=false
  $('#agentPanel').onclick=()=>dashboard(rows.map(clientRow),catalog)
}
async function start(){
  try{
    const res=await fetch('/catalog.json')
    catalog=await res.json()
    if(canPublish&&!viewKey){
      const retry=()=>{if(!document.hidden)for(const row of rows)syncPublication(clientRow(row),catalog,rows.map(clientRow))}
      setInterval(retry,60000)
      window.addEventListener('online',retry)
      document.addEventListener('visibilitychange',retry)
      retry()
    }
  }catch{notice('Справочник недоступен. Время неизвестных аэропортов в UTC.')}
  refresh()
}
function live(r){
  const parts=[r.status,r.departureTerminal&&'Терминал вылета '+r.departureTerminal,r.checkIn&&'Регистрация '+r.checkIn,
    r.gate&&'Гейт '+r.gate,r.baggage&&'Багаж '+r.baggage,r.model,r.registration&&'Борт '+r.registration]
  for(const [event,code,title] of [[r.dep,r.from,'Вылет'],[r.arr,r.to,'Прилёт']]){
    if(event)parts.push(title+(r[event===r.dep?'depSource':'arrSource']?' · '+r[event===r.dep?'depSource':'arrSource']:'')+(event.actual?' факт ':' прогноз ')+local(event.time,code).split('\n')[0])
  }
  parts.push((r.source||'OAG')+' · '+(r.imported?'импорт ':'получено ')+format(r.updated)+' · '+zone)
  return parts.filter(Boolean).join(' · ')
}
async function weather(code){
  if(forecasts.get(code)?.until>Date.now())return
  const [,,,latitude,longitude]=port(code)
  const params=new URLSearchParams({latitude,longitude,current:'temperature_2m,wind_speed_10m',timeformat:'unixtime'})
  const r=await fetch('https://api.open-meteo.com/v1/forecast?'+params,{signal:AbortSignal.timeout(10000)})
  if(!r.ok)return
  const {current:c}=await r.json()
  if([c.temperature_2m,c.wind_speed_10m,c.time].every(Number.isFinite))
    forecasts.set(code,{at:c.time*1000,until:Date.now()+900000,text:code+' '+wall(c.time*1000,tz(code)).slice(-5)+' · '+c.temperature_2m+' °C · ветер '+c.wind_speed_10m+' км/ч'})
}
function clientRow(row){
  const report=code=>{
    const cached=forecasts.get(code)
    if(active('weather')&&cached?.until>Date.now())return cached.text.slice(code.length+1)
  }
  return {...row,originWeather:report(row.from),destinationWeather:report(row.to),
    originWeatherAt:report(row.from)?forecasts.get(row.from).at:undefined,
    destinationWeatherAt:report(row.to)?forecasts.get(row.to).at:undefined}
}
function weatherText(row){
  const parts=[row.from,row.to].map(k=>forecasts.get(k)).filter(o=>o?.until>Date.now()).map(o=>o.text)
  return parts.length?parts.join(' / ')+' · Open-Meteo · CC BY 4.0':''
}
function guest(row){
  if(!confirm('В ссылке будут номер, маршрут, время и терминал. Сайт показывает копию сутки. Данные можно прочитать из ссылки и позже, отозвать её нельзя. Продолжить?'))return
  const url=location.origin+'/#snapshot='+encodeURIComponent(btoa(JSON.stringify({...flight(row),updated:Date.now()})))
  return navigator.clipboard?.writeText(url).then(()=>notice('Ссылка для встречи скопирована.')).catch(()=>prompt('Скопируйте ссылку',url))||prompt('Скопируйте ссылку',url)
}
const finder=$('#finder'),file=$('#file'),selectProvider=$('#findProvider')
const client=createPersonalClient()
const active=k=>enabled.has(({rapid:'oag',adsb:'sky'})[k]||k)
const supported=()=>['oag','rapid','yandex'].filter(active)
const routeName=k=>client.mode(k)==='gateway'?'через SkyObs':'напрямую'
let requestId=0
function clearResults(){
  requestId++
  $('#options').replaceChildren()
  $('#options').classList.remove('board')
  attribution($('#boardCredit'),null)
  $('#result').textContent=''
}
const sources=setupSources({
  client,active,onChange:clearResults,
  getTelegram:()=>fragment.has('tgWebAppData')?window.Telegram?.WebApp:null,
  today:()=>wall(Date.now(),zone).slice(0,10),
  onFlights:(k,args,list)=>{
    openFinder(k)
    const fields=$('#find').elements
    fields.number.value=args.number
    fields.date.value=args.date
    fields.from.value=fields.to.value=''
    results(list)
  }
})
function configure(){
  sources.clearInactive()
  $('#search').hidden=!supported().length
  $('#settings').hidden=!['oag','yandex','sky'].some(active)
  if(!active('weather')){forecasts.clear();expandedWeather.clear()}
  clearResults()
  render()
}
setupBuilder(configure,!standalone,()=>client.has('oag')||client.has('rapid'),canvas=>{
  if(port('CDG')&&port('HKG'))draw(canvas,port('CDG'),port('HKG'),catalog.lines)
})
configure()
function showAccess(k){
  const access=client.access(k),status=$('#findStatus')
  status.textContent=access==='missing'?'Нужен ключ '+providerLabels[k]:
    access==='unchecked'?'Ключ в сеансе · ещё не проверен · '+routeName(k):client.info(k)
  status.classList.toggle('connected',access==='verified')
  status.classList.toggle('failed',['rejected','denied','limited','unavailable'].includes(access))
}
function setProvider(){
  clearResults()
  const k=selectProvider.value,has=client.has(k)
  showAccess(k)
  $('#numberField').hidden=k==='yandex'
  $('#airportFields').hidden=k==='rapid'
  $('#jsonLabel').hidden=k!=='oag'
  $('#findHelp').textContent=({
    oag:'Номер рейса, маршрут или аэропорт. Для табло прилёта укажите только «Куда». До 10 участков.',
    rapid:'Укажите номер рейса и дату вылета. Один запрос расходует квоту RapidAPI.',
    yandex:'Укажите один аэропорт. «Откуда» — вылеты, «Куда» — прилёты. Это расписание без подтверждения факта.'
  })[k]
  if(!has)$('#result').textContent='Подключите источник в «Мои API» или введите рейс вручную.'
}
function openFinder(preferred){
  const list=supported()
  if(!list.length)return edit(null)
  for(const option of selectProvider.options)option.disabled=!active(option.value)
  selectProvider.value=list.includes(preferred)?preferred:
    list.includes(selectProvider.value)&&client.has(selectProvider.value)?selectProvider.value:list.find(k=>client.has(k))||list[0]
  $('#find').elements.date.value||=wall(Date.now(),zone).slice(0,10)
  setProvider()
  finder.showModal()
  finder.scrollTop=0
}
$('#search').onclick=()=>openFinder()
$('#findKeys').onclick=()=>{
  finder.close()
  sources.open(selectProvider.value)
}
selectProvider.onchange=setProvider
finder.onclose=()=>{requestId++}
$('#find').oninput=ev=>{if(ev.target!==selectProvider)clearResults()}
$('#closeFind').onclick=()=>finder.close()
$('#manualAdd').onclick=()=>{finder.close();edit(null)}
function results(items){
  if(!Array.isArray(items))return
  clearResults()
  const list=$('#options')
  list.replaceChildren()
  $('#result').textContent=items.length?'Выберите участок для сохранения.':'Подходящих участков нет. Проверьте дату и формат Flight Instances v2.'
  for(const item of items){
    action(list,item.number+' · '+item.from+' → '+item.to+' · '+local(item.departure,item.from)+' · '+item.status,()=>{
      const existing=rows.find(r=>canonical(r.number)===canonical(item.number)&&r.departure===item.departure&&r.from===item.from&&r.to===item.to)
      if(existing?.grant?.expires>Date.now()){ $('#result').textContent='Сначала отзовите ссылку.';return }
      if(existing&&!confirm('Заменить данные этого участка?'))return
      if(save(existing?rows.map(r=>r===existing?mergeFacts(r,item):r):[...rows,item])){
        finder.close();notice('Сохранено · '+item.number)
      }
    })
  }
}
file.onchange=async()=>{
  clearResults()
  const rev=requestId
  try{
    const f=file.files[0]
    if(!f||f.size>2097152)throw Error()
    const data=JSON.parse(await f.text()).data
    if(!Array.isArray(data))throw Error()
    if(rev!==requestId||!finder.open)return
    results(parseOag(data,{},Date.now()).map(r=>({...r,imported:true})))
  }catch{$('#options').replaceChildren();$('#result').textContent='Нужен JSON с массивом data до 2 МБ.'}
  finally{file.value=''}
}
async function subscribe(row){
  const initData=window.Telegram?.WebApp?.initData
  if(standalone||!initData)return notice('Для подписки откройте Mini App с подключённым сервером Telegram. На тестовой странице подписки отключены.')
  if(!confirm('Передать данные участка боту и получать изменения? Отключить все подписки можно командой /stop.'))return
  try{
    await api('subscribe',{initData,row:flight(row)})
    notice('Подписка включена · /list и /stop в чате бота.')
  }catch{notice('Проверьте доступ к боту и OAG. Через пять минут после входа нужно заново открыть Mini App.')}
}
function flightArgs(k,input){
  const {number,date,from,to}=input
  return k==='rapid'?{number,date}:{number,date,from,to}
}
$('#find').onsubmit=async e=>{
  e.preventDefault()
  const k=selectProvider.value
  if(!active(k))return
  const input=Object.fromEntries(new FormData(e.target))
  for(const key in input)input[key]=input[key].trim().toUpperCase()
  clearResults()
  const rev=requestId
  const message=text=>{$('#result').textContent=text}
  if(k==='yandex'&&Boolean(input.from)===Boolean(input.to))return message('Заполните ровно одно поле аэропорта.')
  const args=k==='yandex'?{station:input.from||input.to,date:input.date,event:input.to?'arrival':'departure'}:flightArgs(k,input)
  $('#submitSearch').disabled=true
  message('Проверяю '+providerLabels[k]+' · '+routeName(k)+'…')
  try{
    const response=await client.run(k,args)
    if(rev!==requestId||!finder.open)return
    if(response.error)return message(explain(k,response,client.mode(k)))
    const data=response.data
    if(k==='yandex'){
      const node=$('#options')
      node.classList.add('board')
      node.textContent=boardText(data,args.station)
      message(input.to?'Прилёты по расписанию':'Вылеты по расписанию')
      attribution($('#boardCredit'),data.list.length?data:null)
    }else if(!data.rows.length){
      message(data.count?'Ответ получен, совпадений по номеру и маршруту нет.':'Ответ получен. На выбранную дату рейсы не найдены.')
    }else results(data.rows)
    if(response.cached)$('#result').textContent+=' · из памяти вкладки'
  }catch{if(rev===requestId)message('Ошибка обработки ответа. Ничего не сохранено.')}
  finally{
    $('#submitSearch').disabled=false
    if(finder.open&&selectProvider.value===k)showAccess(k)
  }
}
async function update(row){
  const {number,from,to}=row
  const preferred=row.source==='AeroDataBox'?'rapid':'oag'
  const other=preferred==='rapid'?'oag':'rapid'
  const k=client.has(preferred)||!client.has(other)?preferred:other
  function checked(reason){
    checksByFlight.set(checkKey(row),providerLabels[k]+' · проверка '+format(Date.now())+' · '+reason)
    render()
    notice(reason)
  }
  if(!client.has(k)){sources.open(k);return}
  const data=await client.run(k,flightArgs(k,{number,from,to,date:wall(row.departure,tz(from)).slice(0,10)}))
  if(data.error)return checked(explain(k,data,client.mode(k)))
  const matches=data.data.rows.filter(r=>r.from===from&&r.to===to&&canonical(r.number)===canonical(number)&&r.departure===row.departure)
  if(matches.length!==1||!rows.includes(row))return checked('Нет однозначного совпадения. Выберите участок через поиск.')
  const item=matches[0]
  if(save(rows.map(r=>r===row?mergeFacts(r,{...item,imported:false}):r)))checked((data.cached?'Из памяти · ':'Обновлено · ')+number+' · '+providerLabels[k])
}
if(!viewKey)setupJournal(()=>catalog,()=>rows,save,zone)
start()
setInterval(()=>{if(!document.hidden&&!document.querySelector('#cards .osmDetails[open]'))refresh()},30000)
document.addEventListener('visibilitychange',()=>{if(!document.hidden)refresh()})
