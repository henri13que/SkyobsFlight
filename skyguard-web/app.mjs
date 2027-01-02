import {feedOn,trackRequest,aeroStatusDue,guideCopy} from './feed-settings.mjs'
import {uiFormat} from './i18n.mjs'
import {calendarDate,cityLabel,intlLocale} from './i18n.mjs'
import {flightBrandCode,flightBrandName,airlineBrand,createCarrierLogo,dashboard,agentDialog,syncPublication,forClient,showTracking,hasActiveStream,pushStreamUpdate,listActiveStreams,inspectStreamLink,findRowForStream} from './agent.mjs'
document.addEventListener('click',e=>{const b=e.target?.closest?.('[data-close-dialog]');if(b)b.closest('dialog')?.close()})
document.addEventListener('click',e=>{const t=e.target?.closest?.('[data-file-trigger]');if(!t)return;const inp=document.getElementById(t.dataset.fileTrigger);if(inp){inp.addEventListener('cancel',()=>{if(t.isConnected)t.focus()},{once:true});inp.click()}})
// Native Telegram Mini App integration (safe no-op outside Telegram WebView).
;(function initTgMiniApp(){
  const tg=typeof window!=='undefined'?window.Telegram?.WebApp:null
  if(!tg)return
  try{
    tg.ready?.()
    tg.expand?.()
    window.skyobsTheme?.useTelegram?.(tg)
    const syncBack=()=>{
      const openDlg=[...document.querySelectorAll('dialog[open]')].pop()
      if(openDlg||currentTab!=='flights')tg.BackButton?.show?.()
      else tg.BackButton?.hide?.()
    }
    tg.BackButton?.onClick?.(()=>{
      const openDlg=[...document.querySelectorAll('dialog[open]')].pop()
      if(openDlg){openDlg.close();syncBack();return}
      if(currentTab!=='flights'){switchTab('flights');syncBack()}
    })
    document.addEventListener('click',()=>setTimeout(syncBack,50))
    document.addEventListener('close',syncBack,true)
    if(tg.themeParams?.bg_color)document.documentElement.style.setProperty('--tg-bg',tg.themeParams.bg_color)
    if(typeof tg.addToHomeScreen==='function'){
      const mountHomeBtn=()=>{
        const host=document.querySelector('footer')
        if(!host||host.querySelector('.tgHomeBtn'))return
        const btn=document.createElement('button')
        btn.type='button';btn.className='quiet miniBtn tgHomeBtn'
        btn.textContent=tr('Добавить на экран','Add to Home Screen')
        btn.onclick=()=>{try{tg.addToHomeScreen()}catch{}}
        host.append(btn)
        try{tg.checkHomeScreenStatus?.(status=>{if(status==='added'||status==='unsupported')btn.remove()})}catch{}
      }
      if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',mountHomeBtn,{once:true})
      else mountHomeBtn()
    }
  }catch{}
})()
const canPublish=['https://skyobs.fly','https://skyobs.pages.dev'].includes(location.origin)
const checksByFlight=new Map()
import {chains,estimateMct,loadTripGrouping,saveTripGrouping,createManualTripGroup,ungroupManualTrip,detachAutoTrip,buildTripGroups,findLongRoundTripPrompts,formatFreshnessState,updatedAgo,tripRouteHeaderLabel,isFlightArchived} from './routes.mjs'
import {northernNight,fetchAuroraChance,windowEvent,underYear,fetchMetar,locateAircraft,fetchAircraftPhoto,normalizeHex,normalizeCallsign,normalizeReg,formatAircraftAge,curatedAircraftInfo,detectTakeoffTrigger,skyIdentity,skyInterval,applySkyPosition,flightDataGaps,statusPauseMs,chooseBoardProvider,isUniversalVariFlightKey,canExecutePollRequest,shouldTreatAsAppReturn} from './live-extras.mjs'
import {openRichAirportDialog,OFFICIAL_BOARD_URLS} from './airport-card.mjs'
import {isRuAirportCode} from './country-info.mjs'
import {parseIcsFlights} from './ics.mjs'
import {passengerLabel,renderWalletView,passesForFlight,loadPasses,savePasses,restorePassesFromBackup,PASS_STORE,loadStoredTickets,matchTicketForFlight,focusWalletPass} from './wallet.mjs'
import {isConfirmedWindowSeat} from './pass-enrich.mjs'
import {encodeWalletBackup,decodeWalletBackup} from './skyobs-backup.mjs'
import {loadTripEvents,mergeTripEventsFromBackup,renderTripEventCard,renderTripLedgerSummary,isInactiveTripEvent,openTripEventDialog} from './trip-events.mjs'
import {loadBaggageItems,saveBaggageItems,BAGGAGE_STORAGE_KEY} from './baggage.mjs'
import {appendOriginalPayloadControl,codeFormat,codeFormatLabel,codeRenderNotice,formatMismatchNotice,renderCodeWithStatus} from './pass-code.mjs'
import {ageLabel,applyWebLang,routeMapLabel,getWebLang,setWebLang,statusLabel,tKey,tr,weatherLabel} from './i18n.mjs'
import {wmoWeatherPair} from './terms.mjs'
import {parseMrz,iso3ToIso2} from './mrz.mjs'
import {visaAvailable,visaScope,VISA_OPTIONS,visaOptionLabel,loadDocsProfile,saveDocsProfile,setVisaRules,evaluateDestination,evaluateTransit,getVisaBenefits} from './visa.mjs'
import {setupJournal} from './journal.mjs'
import {monthNames} from './stats.mjs'
import {setupSources,boardText,attribution} from './sources.mjs'
import {insightText,insightStatusLabel,formatPlanBClientMessage,skyLinkFeedback,createPersonalClient,explain,providerLabels,skyLinkStage,skyLinkAvailable,skyLinkAttempt,vfMcpAvailable} from './api-client.mjs'
import {calendar,flight,timeline,shareText,readStored,damagedRecords,damagedRawSnapshots} from './model.mjs'
import {identifyLegs,applyAsyncFlightPatch,buildPassFlightRow,wall,instant,km,connection,connectionLabels,connectionDuration,draw,localPort,friendlyTimeZone} from './routes.mjs'
import {parseFlights as parseOag,canonical,mergeFacts,matchFlightCandidate,hasConfirmedDeparture} from './normalize.mjs'
import {enabled,setupBuilder} from './builder.mjs'
import {isNativeIos,initIosNative,iosHaptic,iosShare,canNativeShare,publicAppOrigin,publicAppUrl,mirrorIosStorage,syncIosReminders,getIosRemindersEnabled,setIosRemindersEnabled,checkIosRemindersPermission,downloadOrShareFile} from './ios-bridge.mjs'
import {STORAGE_KEYS,writeLocalItem,storageErrorMessage,createTabPollCoordinator,getIosMirrorProtectionStatus,formatIosMirrorStatus} from './storage-io.mjs'
import {exportEncryptedWalletBackup,decodeAndPlanWalletBackup,openWalletRestorePreviewDialog,applyWalletBackupRestore,loadWalletPreRestoreSnapshot,recoverWalletFromPreRestoreSnapshot,formatWalletExportSummary,formatWalletRestoreSummary,formatWalletRestoreFailureMessage,formatWalletRollbackRetryMessage} from './wallet-backup-flow.mjs'
const $=s=>document.querySelector(s)
const fragment=new URLSearchParams(location.hash.slice(1))
const standalone=document.documentElement.dataset.mode==='local'
const snapshot=fragment.get('snapshot')
const viewKey=fragment.has('snapshot')?(snapshot||'invalid'):(standalone?null:fragment.get('flight'))
const store=STORAGE_KEYS.FLIGHTS
const zone=Intl.DateTimeFormat().resolvedOptions().timeZone
// Collect and translate the static page text before anything dynamic is rendered.
document.title='SkyObs · '+tKey('nav.flights')
applyWebLang(document,getWebLang())
const dateLocale=()=>intlLocale()
const dateFormats=new Map()
const format=t=>{
  const l=dateLocale()
  if(!dateFormats.has(l))dateFormats.set(l,new Intl.DateTimeFormat(l,{day:'numeric',month:'short',hour:'2-digit',minute:'2-digit'}))
  return dateFormats.get(l).format(t)
}
const cityName=code=>cityLabel(catalog,code)
let noticeTimer=0
const OK_NOTICE_RE=/^(✓|Добавлен|Сохранен|Сохранён|Автоматически добавлен|Экспорт|Импорт|Восстановлен|Обновл|Профиль документов сохран|Копия |Пример очищен|Added |Saved |Export|Import|Restored |Updated |Sample )/i
const ERR_NOTICE_RE=/(ошибк|недоступн|не сохранен|не сохранён|не найден|не удалось|отменён|error|fail|could not|not available|not found)/i
const notice=text=>{
  const el=$('#notice');if(!el)return
  const isOk=Boolean(text&&OK_NOTICE_RE.test(text)&&!ERR_NOTICE_RE.test(text))
  const display=isOk&&!text.startsWith('✓')?'✓ '+text:text
  el.textContent=display
  el.classList.toggle('noticeOk',isOk)
  if(display)iosHaptic(isOk?'success':ERR_NOTICE_RE.test(text)?'warning':'light')
  clearTimeout(noticeTimer)
  if(display)noticeTimer=setTimeout(()=>{el.textContent='';el.classList.remove('noticeOk')},4500)
}
let catalog={airports:{},airlines:{},lines:[]}
const port=code=>catalog.airports[code]
function resolvePortCode(raw){
  const q=String(raw||'').trim()
  if(!q)return ''
  const up=q.toUpperCase()
  if(catalog.airports?.[up])return up
  for(const [code,p] of Object.entries(catalog.airports||{})){
    if(p?.[5]?.toUpperCase()===up)return code
  }
  const low=q.toLowerCase()
  const ru=catalog.ru||{}
  for(const [code,arr] of Object.entries(ru)){
    const city=(arr?.[0]||'').toLowerCase()
    const name=(arr?.[1]||'').toLowerCase()
    if(cityName(code).toLowerCase()===low||city===low||name===low)return code
  }
  for(const [code,p] of Object.entries(catalog.airports||{})){
    if((p?.[0]||'').toLowerCase()===low)return code
  }
  for(const [code,arr] of Object.entries(ru)){
    if((arr?.[0]||'').toLowerCase().startsWith(low))return code
  }
  for(const [code,p] of Object.entries(catalog.airports||{})){
    if((p?.[0]||'').toLowerCase().startsWith(low))return code
  }
  return up
}
const tz=code=>port(code)?.[2]||'UTC'
const local=(t,code)=>{
  const stamp=wall(t,tz(code))
  return calendarDate(stamp.slice(0,10))+' '+stamp.slice(11)+'\n'+friendlyTimeZone(tz(code),t,getWebLang())
}
function describeZones(){
  $('#zone').textContent=tr('Местное время аэропортов','Local time at each airport')
  $('#formZone').textContent=tr('Для неизвестных аэропортов выберите UTC или время устройства.','For unknown airports choose UTC or device time.')
}
describeZones()
let rows=[], editing=null, shared=null, expiry, showTarget=null
let flightsView='all', showInactiveTripEvents=false
window.addEventListener('skyobs-streams-changed',()=>{if(!viewKey)render()})
window.addEventListener('skyobs-trip-events-changed',()=>{
  if(isNativeIos()){
    const evs=loadTripEvents()
    syncIosReminders(rows,evs,getWebLang(),Date.now(),window,{requestPermission:evs.some(ev=>!isInactiveTripEvent(ev)&&Boolean(ev.freeCancelUntil))})
  }
})
let boardsOnlyFav=false,favtState={ok:false,fetchedAt:0,posts:[],byAirport:{},loaded:false},favtLoading=false
const storedFlights=readStored(store,row=>({...row,...flight(row)}))
rows=identifyLegs(storedFlights.rows)
// Without a copy of the unreadable text a save would erase it, so saving stays off.
const saveBlocked=!storedFlights.kept
if(saveBlocked)notice(tr('Не удалось прочитать локальный список. Изменения не сохраняются.','Could not read the local list. Changes are not saved.'))
else if(storedFlights.damaged.length)notice(tr('Не удалось прочитать записей: ','Records that could not be read: ')+storedFlights.damaged.length+tr('. Остальные рейсы на месте. Скачать непрочитанное: «Настройки», «Данные и копии».','. Other flights are in place. To download the unread ones: Settings, Data and backups.'))
const tabCoordinator=createTabPollCoordinator({
  onSync:msg=>{
    if(viewKey||msg?.kind!=='flights')return
    const reloaded=readStored(store,row=>({...row,...flight(row)}))
    if(reloaded.kept){
      rows=identifyLegs(reloaded.rows)
      render()
    }
  },
})
if(typeof window!=='undefined'){
  window.addEventListener('pagehide',()=>tabCoordinator.release())
  window.addEventListener('beforeunload',()=>tabCoordinator.release())
}
function save(next,{requestPermission=true,syncReminders=true}={}){
  next=identifyLegs(next)
  if(saveBlocked){notice(storageErrorMessage('corrupt'));return false}
  const json=JSON.stringify(next)
  const res=writeLocalItem(store,json)
  if(!res.ok){notice(storageErrorMessage(res.reason));return false}
  rows=next
  if(isNativeIos()&&syncReminders)syncIosReminders(rows,loadTripEvents(),getWebLang(),Date.now(),window,{requestPermission})
  tabCoordinator.broadcastSync('flights')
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
      if([code,cityName(code),p[0],p[1],p[5]].some(x=>x?.toUpperCase().includes(q)))list.append(new Option(code+' · '+cityName(code)+' · '+p[1]+' '+p[5],code))
      if(list.children.length===15)break
    }
    places()
  }
}
function inputZone(code){
  const choice=$('#tz').value
  if(choice==='airport'&&!port(code)?.[2])throw Error(tr('Выберите аэропорт из списка или переключитесь на UTC.','Choose an airport from the list or switch to UTC.'))
  return choice==='airport'?tz(code):choice==='device'?zone:'UTC'
}
function edit(row){
  editing=row
  form.reset()
  $('#title').textContent=row?tr('Изменить рейс','Edit flight'):tr('Добавить рейс','Add flight')
  $('#error').textContent=''
  for(const key of ['number','from','to','terminal']) form.elements[key].value=row?.[key]||''
  places()
  if(row){
    $('#tz').value='UTC'
    for(const key of ['departure','arrival'])form.elements[key].value=wall(row[key],'UTC')
  }
  $('#editor').showModal()
}
function openAddMenu(){
  const dlg=document.createElement('dialog')
  dlg.className='inlinePromptDlg addChoices'
  const heading=document.createElement('h2')
  heading.textContent=tr('Добавить','Add')
  dlg.setAttribute('aria-label',heading.textContent)
  dlg.append(heading)
  const choice=(label,run)=>{
    const btn=document.createElement('button')
    btn.type='button';btn.className='quiet';btn.textContent=label
    btn.onclick=()=>{dlg.close();run()}
    dlg.append(btn)
    return btn
  }
  choice(tr('Поиск и табло','Search and boards'),()=>switchTab('search'))
  choice(tr('Из брони · PDF, фото или текст','Booking · PDF, photo or text'),openBookingEntry)
  choice(tr('Посадочный · QR, PDF или .pkpass','Boarding pass · QR, PDF or .pkpass'),()=>{
    $('#walletSection').dataset.panel='passes'
    switchTab('wallet')
    $('#walletSection .walletHead button')?.click()
  })
  choice(tr('Календарь .ics','Calendar .ics'),()=>icsInput.click())
  choice(tr('Ввести вручную','Enter manually'),()=>edit(null)).id='manualAdd'
  choice(tr('Закрыть','Close'),()=>{})
  document.body.append(dlg)
  dlg.onclose=()=>dlg.remove()
  dlg.showModal()
}
$('#add').onclick=openAddMenu
// instant() in routes.mjs reports these errors in Russian.
const timeError=message=>tr(message,({'Введите дату и время.':'Enter a date and time.',
  'При переводе часов это время неоднозначно или пропущено. Выберите UTC и введите оба времени в UTC.':'This time is ambiguous or skipped because of a clock change. Choose UTC and enter both times in UTC.'})[message]||message)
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
    if(editing)row.id=editing.id
    if(editing&&['number','from','to','departure','arrival','terminal'].every(k=>editing[k]===row[k]))Object.assign(row,editing)
    if(rows.some(r=>r!==editing && r.number===row.number && r.departure===row.departure)){
      $('#error').textContent=tr('Этот рейс уже в списке.','This flight is already in the list.')
      return
    }
    if(save(editing?rows.map(r=>r===editing?row:r):[...rows,row])) $('#editor').close()
  }catch(e){$('#error').textContent=e.message!=='flight'?timeError(e.message):tr('Проверьте номер, трёхбуквенные коды и время. Прилёт должен быть позже вылета в пределах суток.','Check the number, the three-letter codes and the times. Arrival must be within 24 hours after departure.')}
}
$('#demo').onclick=()=>{
  const now=Math.floor(Date.now()/60000)*60000
  const d=hours=>now+hours*3600000
  const demoFlights=[
    {number:'SU2404',from:'SVO',to:'FCO',terminal:'C',departure:d(-1.5),arrival:d(2.2),demo:true},
    {number:'TK414',from:'LED',to:'IST',terminal:'1',departure:d(28),arrival:d(32.1),demo:true},
    {number:'TK720',from:'IST',to:'SIN',terminal:'1',departure:d(34.5),arrival:d(45.2),demo:true},
    {number:'LH112',from:'FRA',to:'MUC',terminal:'2',departure:d(96),arrival:d(97),demo:true},
    {number:'KL861',from:'AMS',to:'HND',terminal:'3',departure:d(144),arrival:d(156.5),demo:true},
    {number:'QR230',from:'DOH',to:'BKK',terminal:'1',departure:d(240),arrival:d(247),demo:true},
    {number:'OS719',from:'VIE',to:'BEG',terminal:'3',departure:d(336),arrival:d(337.2),demo:true},
    {number:'JU170',from:'BEG',to:'TGD',terminal:'2',departure:d(339.5),arrival:d(340.5),demo:true},
  ]
  save(demoFlights,{requestPermission:false})
  notice(tr('Добавлен пример: 8 рейсов с пересадками','Sample loaded: 8 flights with transfers'))
}
function action(node,label,fn,style='quiet'){
  const b=document.createElement('button')
  b.className=style
  b.textContent=label
  b.onclick=async()=>{
    b.disabled=true
    try{await fn()}catch{notice(tr('Не удалось выполнить действие. Проверьте подключение.','Could not complete the action. Check your connection.'))}
    finally{b.disabled=false}
  }
  node.append(b)
}
async function issue(row){
  const targetId=row?.id
  const grant=await api('issue',flight(row))
  const patched=applyAsyncFlightPatch(rows,targetId,live=>({...live,grant}))
  if(!patched.found||!save(patched.rows)){
    await api('revoke',grant)
  }
}
async function revoke(row){
  const targetId=row?.id
  try{await api('revoke',row.grant)}catch(err){if(err.message!=='404')throw err}
  const patched=applyAsyncFlightPatch(rows,targetId,live=>({...live,grant:undefined}))
  if(patched.found)save(patched.rows)
  notice(tr('Ссылка закрыта.','Link closed.'))
}
function preview(row){
  const text=shareText(row,zone,getWebLang())
  $('#summary').textContent=text
  $('#copied').textContent=''
  const tg=fragment.has('tgWebAppData') && window.Telegram?.WebApp
  const telegram=standalone && tg && typeof tg.openTelegramLink==='function'
  if(telegram)$('#summary').textContent=publicAppUrl('/')+'\n'+text
  const send=$('#send')
  send.hidden=!telegram && !canNativeShare()
  send.textContent=telegram?tr('Выбрать чат…','Choose a chat…'):tr('Поделиться…','Share…')
  send.onclick=async()=>{
    try{
      if(telegram){
        const query=new URLSearchParams({url:publicAppUrl('/'),text})
        tg.openTelegramLink('https://t.me/share/url?'+query)
      }else{
        const shared=await iosShare({title:'SkyObs',text})
        if(!shared)$('#copied').textContent=tr('Скопируйте текст и вставьте его в чат.','Copy the text and paste it into a chat.')
      }
    }catch(e){
      if(e.name!=='AbortError')$('#copied').textContent=tr('Скопируйте текст и вставьте его в чат.','Copy the text and paste it into a chat.')
    }
  }
  $('#copy').onclick=async()=>{
    try{
      await navigator.clipboard.writeText(text)
      $('#copied').textContent=tr('Текст скопирован','Text copied')
    }catch{
      const range=document.createRange()
      range.selectNodeContents($('#summary'))
      const selection=window.getSelection()
      selection.removeAllRanges()
      selection.addRange(range)
      $('#copied').textContent=tr('Выберите «Копировать» для выделенного текста.','Choose Copy for the selected text.')
    }
  }
  $('#share').showModal()
}
async function exportCalendar(items){
  await downloadOrShareFile(calendar(items),'SkyObs-'+items[0].number+(items.length>1?'-trip':'')+'.ics','text/calendar;charset=utf-8')
  notice(tr('Файл ICS подготовлен · плановое время без автоматических обновлений.','ICS file ready · scheduled times without automatic updates.'))
}
function buildInsightTrackSvg(track){
  const pts=track?.points
  if(!Array.isArray(pts)||!pts.length||typeof document.createElementNS!=='function')return null
  const ns='http://www.w3.org/2000/svg'
  const W=320,H=86,pad=10
  const lats=pts.map(p=>p.lat),lons=pts.map(p=>p.lon)
  const minLat=Math.min(...lats),maxLat=Math.max(...lats)
  const minLon=Math.min(...lons),maxLon=Math.max(...lons)
  const spanLon=maxLon-minLon>0.0001?maxLon-minLon:1
  const spanLat=maxLat-minLat>0.0001?maxLat-minLat:1
  const mapPt=p=>({
    x:pad+((p.lon-minLon)/spanLon)*(W-pad*2),
    y:pad+(1-(p.lat-minLat)/spanLat)*(H-pad*2),
  })
  const svg=document.createElementNS(ns,'svg')
  svg.setAttribute('viewBox',`0 0 ${W} ${H}`)
  svg.setAttribute('class','vfTrackSvg')
  const add=(tag,attrs)=>{
    const n=document.createElementNS(ns,tag)
    for(const [k,v] of Object.entries(attrs))n.setAttribute(k,String(v))
    svg.appendChild(n)
    return n
  }
  add('line',{x1:pad,y1:H/2,x2:W-pad,y2:H/2,stroke:'currentColor','stroke-opacity':0.16,'stroke-width':1})
  if(pts.length>=2){
    const d=pts.map((p,i)=>{const c=mapPt(p);return `${i===0?'M':'L'} ${c.x.toFixed(1)} ${c.y.toFixed(1)}`}).join(' ')
    add('path',{d,fill:'none',stroke:'var(--accent)','stroke-width':2.5,'stroke-linecap':'round','stroke-linejoin':'round'})
  }
  const first=mapPt(pts[0]),last=mapPt(pts[pts.length-1])
  add('circle',{cx:first.x.toFixed(1),cy:first.y.toFixed(1),r:3.5,fill:'currentColor',opacity:0.6})
  add('circle',{cx:last.x.toFixed(1),cy:last.y.toFixed(1),r:4.5,fill:'var(--accent)'})
  return svg
}
function insightPanel(host,params){
  if(viewKey||!active('variflight_mcp')||!feedOn('variflight_mcp')||!client.has('variflight_mcp'))return
  const lang=getWebLang()
  const labels=insightText(lang),format=new Intl.NumberFormat(intlLocale(lang))
  const panel=document.createElement('section')
  panel.className='vfInsight'
  const heading=document.createElement('strong'),note=document.createElement('small')
  heading.textContent='VariFlight MCP'
  note.textContent=labels.cost
  panel.append(heading,note)
  const isAirport=Boolean(params.station)
  const disrupted=!isAirport&&Boolean(params.disrupted)
  if(disrupted){
    const warn=document.createElement('small')
    warn.className='vfDisruptNote'
    warn.textContent=labels.disruptedHint
    panel.append(warn)
  }
  const kinds=isAirport
    ?['operations','brief','strategy']
    :disrupted
      ?['plan_b','service','punctual','track','rotation']
      :['service','punctual','track','plan_b','rotation']
  for(const kind of kinds){
    const button=document.createElement('button'),result=document.createElement('div')
    button.type='button'
    button.textContent=labels[kind]
    if(kind==='plan_b'&&disrupted)button.className='vfPlanBAlert'
    result.setAttribute('role','status')
    button.onclick=async()=>{
      button.disabled=true
      result.textContent='…'
      try{
        const effectiveParams=isAirport&&!params.country&&params.station?{...params,country:port(params.station)?.[6]||''}:params
        const response=await client.insight(kind,effectiveParams)
        const data=response.data
        if(!data){result.textContent=labels.failed;return}
        result.replaceChildren()
        if(kind==='track'){
          const track=data.track
          if(!track?.points?.length){result.textContent=labels.empty;return}
          const svg=buildInsightTrackSvg(track)
          if(svg)result.append(svg)
          const meta=[labels.trackPoints+' · '+format.format(track.totalPoints)]
          if(Number.isFinite(track.maxAltitudeM))meta.push(labels.maxAlt+' · '+format.format(track.maxAltitudeM)+' '+labels.unitM)
          if(Number.isFinite(track.maxSpeedKmh))meta.push(labels.maxSpeed+' · '+format.format(track.maxSpeedKmh)+' '+labels.unitKmh)
          if(track.lastTime)meta.push(track.lastTime)
          const line=document.createElement('div')
          line.textContent=meta.join(' · ')
          result.append(line)
        }else if(kind==='plan_b'){
          const flights=Array.isArray(data.flights)?data.flights:[]
          if(!flights.length){result.textContent=labels.empty;return}
          const list=document.createElement('div')
          list.className='vfInsightList'
          for(const item of flights){
            const rowEl=document.createElement('div')
            rowEl.className='vfInsightRow'
            const times=[item.depTime,item.arrTime].filter(Boolean).join(' → ')
            const st=insightStatusLabel(item.statusKey,lang)
            rowEl.textContent='• '+[item.number,times,st].filter(Boolean).join(' · ')
            list.append(rowEl)
          }
          const copyBtn=document.createElement('button')
          copyBtn.type='button';copyBtn.className='quiet miniBtn'
          copyBtn.textContent=labels.copyPlanB
          copyBtn.onclick=async()=>{
            const msg=formatPlanBClientMessage(params,flights,lang)
            try{await navigator.clipboard.writeText(msg);copyBtn.textContent=labels.copiedPlanB;notice(labels.copiedPlanB)}
            catch{prompt(labels.plan_b,msg)}
          }
          result.append(list,copyBtn)
        }else if(kind==='rotation'){
          const flights=Array.isArray(data.flights)?data.flights:[]
          if(!flights.length){result.textContent=labels.empty;return}
          const list=document.createElement('div')
          list.className='vfInsightList'
          const reg=flights.find(f=>f.registration)?.registration||params.reg||''
          if(reg){
            const regEl=document.createElement('small')
            regEl.className='vfInsightReg'
            regEl.textContent=labels.aircraft+' · '+reg
            list.append(regEl)
          }
          const curNum=canonical(params.number)
          for(const item of flights){
            const isCurrent=curNum&&item.number===curNum
            const rowEl=document.createElement('div')
            rowEl.className='vfInsightRow'+(isCurrent?' vfInsightCurrent':'')
            const route=item.from&&item.to?`${item.from} → ${item.to}`:''
            const times=[item.depTime,item.arrTime].filter(Boolean).join(' → ')
            const st=insightStatusLabel(item.statusKey,lang)
            rowEl.textContent='• '+[item.number,route,times,st,isCurrent?labels.currentFlight:''].filter(Boolean).join(' · ')
            list.append(rowEl)
          }
          result.append(list)
        }else if(kind==='strategy'){
          const strat=data.strategy
          const bullets=Array.isArray(strat?.highlights)?strat.highlights:[]
          const guideUrl=typeof strat?.guideUrl==='string'&&/^https:\/\//i.test(strat.guideUrl)?strat.guideUrl:''
          if(!bullets.length&&!guideUrl){result.textContent=labels.empty;return}
          const list=document.createElement('div')
          list.className='vfInsightList'
          for(const txt of bullets){
            const rowEl=document.createElement('div')
            rowEl.className='vfInsightRow'
            rowEl.textContent='• '+txt
            list.append(rowEl)
          }
          if(guideUrl){
            const a=document.createElement('a')
            a.className='vfGuideLink'
            a.href=guideUrl;a.target='_blank';a.rel='noopener noreferrer'
            a.textContent=labels.openGuide
            list.append(a)
          }
          result.append(list)
        }else{
          const facts=data.facts
          if(!facts){result.textContent=labels.failed;return}
          for(const [field,value] of Object.entries(facts)){
            if(!Object.hasOwn(labels,field))continue
            const line=document.createElement('div')
            const text=typeof value==='boolean'?(value?labels.yes:labels.no)
              :(field==='cancelRisk'||field==='advisoryRisk')?(value===0?labels.riskLow:value===1?labels.riskMid:labels.riskHigh)
              :field==='comfort'?format.format(value)+' / 100'
              :format.format(value)+(field==='rate'||field==='remoteStand'?'%':'')
            line.textContent=labels[field]+' · '+text
            result.append(line)
          }
          if(!result.childElementCount)result.textContent=labels.empty
        }
      }catch{result.textContent=labels.failed}
      finally{button.disabled=false}
    }
    panel.append(button,result)
  }
  host.append(panel)
}
const landingReports=new Map()
function addJourneyNotes(host,row,a,b,dep,eta){
  if(!a||!b||viewKey||!Number.isFinite(eta)||!Number.isFinite(dep)||eta<=Date.now()||/cancel|отмен/i.test(row.status))return
  const lang=getWebLang(),city=cityLabel(catalog,row.to,lang)||row.to
  const line=(...parts)=>{
    const node=document.createElement('p')
    node.textContent=parts.filter(Boolean).join(' · ')
    host.append(node)
  }
  const clock=t=>wall(t,b[2]).slice(11,16)
  if(a[2]&&b[2]){
    const shift=(Date.parse(wall(eta,b[2])+'Z')-Date.parse(wall(eta,a[2])+'Z'))/60000
    if(Math.abs(shift)>=180)line(tr("Разница во времени к прилёту", "Time difference at arrival", lang),city,clock(eta),(shift<0?'−':'+')+Math.floor(Math.abs(shift)/60)+':'+String(Math.abs(shift)%60).padStart(2,'0'))
    const sun=windowEvent(dep,eta,a,b)
    if(sun&&sun.at>Date.now())line(tr("Расчётный маршрут", "Estimated route", lang),sun.rising?tr("Восход", "Sunrise", lang):tr("Закат", "Sunset", lang),city+' ≈ '+clock(sun.at),sun.right===null?'':sun.right?tr("Справа", "Right side", lang):tr("Слева", "Left side", lang))
  }
  if(!active('weather')||row.demo||!b[2])return
  const arr=forecasts.get(row.to),origin=forecasts.get(row.from)
  const h=arr?.hourly
  if(feedOn('meteo')&&arr?.until>Date.now()&&Array.isArray(h?.time)){
    const i=h.time.indexOf(Math.round(eta/3600000)*3600)
    const temp=h.temperature_2m?.[i],base=origin?.until>Date.now()?origin.temp:null
    if(Number.isFinite(temp)){
      const advice=h.precipitation_probability?.[i]>=50&&temp>1?tr("Возьмите дождевик", "Bring a raincoat", lang):
        temp<=5||Number.isFinite(base)&&temp<=base-8?tr("Возьмите тёплую одежду", "Pack a warm layer", lang):
        h.wind_speed_10m?.[i]>=36?tr("Возьмите ветровку", "Bring a windbreaker", lang):Number.isFinite(base)&&temp>=base+8?tr("Выберите одежду полегче", "Dress for warmer weather", lang):null
      if(advice)line(tr("Прогноз к прилёту", "Arrival forecast", lang),city,clock(eta),Math.round(temp)+' °C',advice)
    }
  }
  if(!row.approx&&row.onGround===false&&row.signal<=Date.now()&&Date.now()-row.signal<=120000&&northernNight(Date.now(),row.lat,row.lon)){
    fetchAuroraChance(row.lat,row.lon).then(p=>{
      if(p&&host.isConnected&&feedOn('aurora'))line(tr('Возможно северное сияние','Possible aurora',lang),'NOAA OVATION')
    })
  }
  if(eta-Date.now()>7200000||!b[5]||!feedOn('metar'))return
  let cached=landingReports.get(b[5])
  if(!cached||cached.until<=Date.now()){
    cached={until:Date.now()+1800000,task:fetchMetar(b[5])}
    landingReports.set(b[5],cached)
  }
  cached.task.then(m=>{
    const at=Date.parse(m?.reportTime)
    if(!host.isConnected||!feedOn('metar')||!(at<=Date.now()&&Date.now()-at<=3600000))return
    const facts=[]
    if(Number.isFinite(m.visibilityMeters))facts.push(insightText(lang).visibility+' '+m.visibilityMeters)
    if(Number.isFinite(m.wgst))facts.push(tr("Порывы (м/с)", "Gusts (m/s)", lang)+' '+Math.round(m.wgst*0.51444))
    if(/SN/.test(m.wxString))facts.push(tr("Снег", "Snow", lang))
    else if(/RA/.test(m.wxString))facts.push(tr("Дождь", "Rain", lang))
    if(facts.length)line('METAR',city,clock(at),...facts)
  })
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
  const stamp=(ms,z)=>wall(ms,z).slice(11)+' · '+new Date(ms).toLocaleDateString(dateLocale(),{timeZone:z,day:'numeric',month:'short'})
  add(tr('В пути / расстояние','Travel time / distance'),[arr>dep?connectionDuration(arr-dep,getWebLang()):'',a&&b?km(a,b)+tr(' км',' km'):''].filter(Boolean).join(' · '))
  if(a?.[5]||b?.[5])add(tr('Коды ICAO','ICAO codes'),(a?.[5]||row.from)+' → '+(b?.[5]||row.to))
  if(srcTz!==dstTz){
    const offsetDiff=Math.round((Date.parse(wall(dep,dstTz)+'Z')-Date.parse(wall(dep,srcTz)+'Z'))/60000)
    const sign=offsetDiff>0?'+':'−',abs=Math.abs(offsetDiff)
    const diffText=connectionDuration(abs*60000,getWebLang())
    add(tr('По поясу вылета (','In the departure time zone (')+row.from+')',stamp(dep,srcTz)+' → '+stamp(arr,srcTz)+tr(' (разница ',' (difference ')+sign+diffText+')')
  }
  add(tr('Время в UTC','Time in UTC'),stamp(dep,'UTC')+' → '+stamp(arr,'UTC'))
  if(row.dep?.time&&row.dep.time!==row.departure)add(tr('Вылет по плану','Scheduled departure'),stamp(row.departure,srcTz))
  if(row.arr?.time&&row.arr.time!==row.arrival)add(tr('Прилёт по плану','Scheduled arrival'),stamp(row.arrival,dstTz))
  if(row.model||row.registration)add(tr('Воздушное судно','Aircraft'),[row.model,row.registration].filter(Boolean).join(' · '))
  const wx=[row.from,row.to].map(k=>forecasts.get(k)).filter(o=>o?.until>Date.now()).map(o=>weatherLabel(o.text))
  if(wx.length)add(tr('Погода (кэш)','Weather (cached)'),wx.join(' / '))
  const lastCheck=lastCheckText(row)
  add(tr('Источник','Source'),row.updated?(row.source||'OAG')+(row.imported?tr(' (импорт)',' (import)'):'')+tr(' · обновлено ',' · updated ')+format(row.updated):tr('Вручную · без онлайн-проверки','Manual · not checked online'))
  if(lastCheck)add(tr('Последняя проверка','Last check'),lastCheck)
  const depIso=wall(dep,srcTz).slice(0,10)
  const linkedBooking=matchTicketForFlight(loadStoredTickets(),row,depIso)
  if(linkedBooking){
    if(linkedBooking.pnr)add('PNR',linkedBooking.pnr)
    if(linkedBooking.ticketNumber)add(tr('Билет','Ticket'),linkedBooking.ticketNumber)
    if(linkedBooking.baggageFare)add(tr('Багаж','Baggage'),linkedBooking.baggageFare)
  }
  container.append(grid)
  addJourneyNotes(container,row,a,b,dep,arr)
  if(!row.demo&&row.number&&a&&b&&row.departure){
    const depDelayMin=row.dep?.time&&row.departure?Math.round((row.dep.time-row.departure)/60000):0
    const arrDelayMin=row.arr?.time&&row.arrival?Math.round((row.arr.time-row.arrival)/60000):0
    const disrupted=/cancel|divert|отмен|запасн|изменён маршрут/i.test(row.status||'')||depDelayMin>=60||arrDelayMin>=60
    insightPanel(container,{number:row.number,from:row.from,to:row.to,date:wall(row.departure,srcTz).slice(0,10),reg:row.registration||'',disrupted})
  }
  if(linkedBooking?.pnr){
    const cp=document.createElement('button')
    cp.type='button';cp.className='quiet miniBtn';cp.style.marginTop='8px'
    cp.textContent=tr('Копировать PNR','Copy PNR')+' · '+linkedBooking.pnr
    cp.onclick=async()=>{
      try{await navigator.clipboard.writeText(linkedBooking.pnr);notice(tr('Скопировано','Copied'))}
      catch{prompt('PNR',linkedBooking.pnr)}
    }
    container.append(cp)
  }
}
function miniQrIconSvg(){
  const ns='http://www.w3.org/2000/svg'
  if(typeof document.createElementNS!=='function')return null
  const svg=document.createElementNS(ns,'svg')
  svg.setAttribute('viewBox','0 0 20 20');svg.setAttribute('width','20');svg.setAttribute('height','20')
  svg.setAttribute('class','passMiniQr');svg.setAttribute('aria-hidden','true')
  svg.innerHTML='<rect x="2" y="2" width="6" height="6" rx="1.4" fill="currentColor" opacity=".82"/><rect x="12" y="2" width="6" height="6" rx="1.4" fill="currentColor" opacity=".82"/><rect x="2" y="12" width="6" height="6" rx="1.4" fill="currentColor" opacity=".82"/><rect x="10.5" y="10.5" width="3.2" height="3.2" rx=".8" fill="currentColor" opacity=".46"/><rect x="14.5" y="14.2" width="3.5" height="3.8" rx=".8" fill="currentColor" opacity=".52"/>'
  return svg
}
function addBoardingShortcut(host,row,passes) {
  if (!host || !passes.length || (row.arr?.time ?? row.arrival) <= Date.now()) return
  const matches=passesForFlight(passes,row,wall(row.departure,tz(row.from)).slice(0,10))
  if (!matches.length) return
  const brand=airlineBrand(row.number,catalog?.airlines?.[row.number?.slice(0,2)],catalog)
  const picker=document.createElement(matches.length===1?'div':'details')
  picker.className='boardingShortcut variantB'
  if(brand?.primary)picker.style.setProperty('--pass-tint',brand.primary)
  if(matches.length>1){
    const title=document.createElement('summary')
    const qr=miniQrIconSvg();if(qr)title.append(qr)
    const span=document.createElement('span')
    span.textContent=`${tr('Выбрать талон','Choose a pass')} · ×${matches.length}`
    title.append(span)
    picker.append(title)
  }
function portholeIconSvg(title=''){
  const ns='http://www.w3.org/2000/svg'
  const svg=document.createElementNS(ns,'svg')
  svg.setAttribute('viewBox','0 0 24 24')
  svg.setAttribute('class','portholeIcon')
  if(title){svg.setAttribute('aria-label',title);const t=document.createElementNS(ns,'title');t.textContent=title;svg.append(t)}
  else svg.setAttribute('aria-hidden','true')
  const p1=document.createElementNS(ns,'path')
  p1.setAttribute('d','M12 2.5C15.8 2.5 18.5 5.2 18.5 9V15C18.5 18.8 15.8 21.5 12 21.5C8.2 21.5 5.5 18.8 5.5 15V9C5.5 5.2 8.2 2.5 12 2.5Z')
  p1.setAttribute('fill','none');p1.setAttribute('stroke','currentColor');p1.setAttribute('stroke-width','1.8');p1.setAttribute('stroke-linecap','round');p1.setAttribute('stroke-linejoin','round')
  const p2=document.createElementNS(ns,'path')
  p2.setAttribute('d','M9.6 6.8H14.4');p2.setAttribute('fill','none');p2.setAttribute('stroke','currentColor');p2.setAttribute('stroke-width','1.4');p2.setAttribute('stroke-linecap','round')
  const p3=document.createElementNS(ns,'path')
  p3.setAttribute('d','M6.8 14.8Q12 12.8 17.2 14.8');p3.setAttribute('fill','none');p3.setAttribute('stroke','currentColor');p3.setAttribute('stroke-width','1.4');p3.setAttribute('stroke-linecap','round')
  svg.append(p1,p2,p3)
  return svg
}
  matches.forEach((pass,i)=>{
    const btn=document.createElement('button')
    btn.type='button'
    if(matches.length===1){const qr=miniQrIconSvg();if(qr)btn.append(qr)}
    const confirmedWin=Boolean(pass.seat&&isConfirmedWindowSeat(pass.seat,row.model))
    const label=matches.length===1?tr('Талон','Pass'):(pass.passenger?passengerLabel(pass.passenger):tr('Пассажир ','Passenger ')+(i+1))
    const txt=document.createElement('span')
    txt.textContent=[label,pass.seat||''].filter(Boolean).join(' · ')
    btn.append(txt)
    if(confirmedWin)btn.append(portholeIconSvg(tr('Иллюминатор','Window seat')))
    btn.addEventListener('click',()=>{focusWalletPass(pass.id);switchTab('wallet');window.scrollTo?.({top:0,behavior:'smooth'})})
    picker.append(btn)
  })
  host.before(picker)
}
const foldedFlights=new Set()
function flightDisclosure(card,row){
  if(viewKey)return
  const id=row.id||checkKey(row)
  const button=document.createElement('button')
  button.type='button';button.className='quiet flightDisclosure'
  function paint(){
    const folded=foldedFlights.has(id)
    card.classList.toggle('flightFolded',folded)
    button.setAttribute('aria-expanded',String(!folded))
    button.textContent=folded?[row.number,row.from+' → '+row.to,local(row.departure,row.from).replace('\n',' '),statusLabel(row.status),'▾'].filter(Boolean).join(' · '):tr('Свернуть рейс ▴','Collapse flight ▴')
  }
  button.onclick=()=>{if(foldedFlights.has(id))foldedFlights.delete(id);else foldedFlights.add(id);paint()}
  paint()
  card.prepend(button)
}
function profilePanel(row){
  const panel=document.createElement('section'),lang=getWebLang(),fmt=new Intl.NumberFormat(intlLocale())
  const hex=normalizeHex(row.hex||row.aircraftModeS)
  const points=Array.isArray(row.skyPath)&&hex?row.skyPath.filter(s=>s?.hex===hex&&Number.isFinite(s.at)).slice(-256):[]
  const line=text=>{const el=document.createElement('div');el.textContent=text;panel.append(el)}
  for(const [field,title,min,max] of [['altitudeM',tr("Высота (м)", "Altitude (m)", lang),-500,20000],['speedKmh',tr("Скорость (км/ч)", "Speed (km/h)", lang),0,1500]]){
    const valid=v=>Number.isFinite(v)&&v>=min&&v<=max
    const values=points.map(p=>p[field]).filter(valid)
    if(!values.length)continue
    line(title+' · '+fmt.format(values.at(-1)))
    if(values.length===1)continue
    const svg=document.createElementNS('http://www.w3.org/2000/svg','svg')
    svg.setAttribute('viewBox','0 0 320 52')
    svg.setAttribute('aria-hidden','true')
    svg.style.width='100%'
    const path=document.createElementNS(svg.namespaceURI,'path')
    const low=Math.min(0,...values),high=Math.max(1,...values),span=points.at(-1).at-points[0].at
    if(!(span>0))continue
    let d='',join=false
    for(const p of points){
      if(!valid(p[field])){join=false;continue}
      d+=(join&&!p.gap?'L':'M')+(320*(p.at-points[0].at)/span)+' '+(2+48*(high-p[field])/(high-low))
      join=true
    }
    path.setAttribute('d',d)
    path.setAttribute('fill','none')
    path.setAttribute('stroke','var(--accent)')
    path.setAttribute('stroke-width','2')
    svg.append(path)
    panel.append(svg)
  }
  if(underYear(row.firstFlight))line(tr("Самолёту меньше года", "Aircraft under one year old", lang))
  const now=Date.now()
  if(hex&&!row.airborne&&row.departure>=now&&row.departure-now<=86400000){
    const matches=rows.filter(r=>r!==row&&r.to===row.from&&normalizeHex(r.trackedHex)===hex&&normalizeHex(r.hex)===hex&&!r.approx&&r.onGround===false&&
      r.signal<=now&&now-r.signal<=120000&&Number.isFinite(r.lat)&&Number.isFinite(r.lon)&&port(r.from)&&port(r.to))
    if(matches.length===1){
      const other=matches[0]
      line(tr("Прибывающий борт", "Inbound aircraft", lang)+' · '+other.number)
      const canvas=document.createElement('canvas')
      canvas.width=660;canvas.height=206;canvas.style.width='100%'
      panel.append(canvas)
      draw(canvas,localPort(catalog,other.from,lang),localPort(catalog,other.to,lang),catalog.lines,[other.number,'','',other.lat,other.lon],lang)
    }
  }
  return panel
}
function show(row,passes=[]){
  const card=$('#card').content.firstElementChild.cloneNode(true)
  const put=(field,value)=>{const node=card.querySelector('.'+field);if(node)node.textContent=value}
  for(const k of ['number','from','to'])put(k,row[k])
  put('departure',local(row.departure,row.from))
  put('arrival',local(row.arrival,row.to))
  const a=localPort(catalog,row.from,getWebLang()),b=localPort(catalog,row.to,getWebLang())
  const carrier=flightBrandCode(row.number)
  const brand=airlineBrand(row.number,catalog.airlines[carrier],catalog)
  const topBar=card.querySelector('.bar')
  if(brand&&topBar){
    topBar.classList.add('cardBrandBar')
    topBar.style.setProperty('--brand-bg',brand.background||brand.primary)
    topBar.style.setProperty('--brand-fg',brand.foreground)
    if(brand.accent&&brand.accent.toLowerCase()!==brand.primary.toLowerCase()&&brand.accent.toLowerCase()!==brand.foreground.toLowerCase()){
      topBar.style.setProperty('--brand-accent',brand.accent)
      topBar.classList.add('hasAccent')
    }
  }
  if(!viewKey&&/^[A-Z0-9]{2,3}$/.test(carrier)){
    const logo=createCarrierLogo(carrier,brand,catalog,'cardCarrierLogo')
    if(logo)card.querySelector('.number').prepend(logo)
  }
  put('carrier',[flightBrandName(row.number,catalog.airlines[carrier],getWebLang()),a?.[0],b?.[0]].filter(Boolean).join(' · '))
  const canvas=card.querySelector('canvas')
  if(a&&b&&enabled.has('map')){
    canvas.hidden=false
    draw(canvas,a,b,catalog.lines,null,getWebLang())
  }
  put('details',connectionDuration(row.arrival-row.departure,getWebLang())+(a&&b?' · '+km(a,b)+tr(' км',' km')+(canvas.hidden?'':' · '+routeMapLabel()):''))
  if(row.updated&&!viewKey)put('live',live(row))
  const weatherId=[row.number,row.from,row.to,row.departure].join('/')
  const open=expandedWeather.has(weatherId)
  if(enabled.has('weather')&&open)put('weather',weatherText(row)||tr('Погода недоступна или устарела','Weather is unavailable or out of date'))
  put('kind',viewKey?tr('СНИМОК','SNAPSHOT'):row.demo?tr('ПРИМЕР','SAMPLE'):row.updated?(row.source||'OAG')+tr(' · ПЛАН',' · SCHEDULED'):tr('ВРУЧНУЮ','MANUAL'))
  put('terminal',row.terminal?tr('Терм. ','Term. ')+row.terminal:'')
  const {label,progress,minutes}=timeline(row,Date.now(),getWebLang())
  card.querySelector('progress').value=progress
  put('remaining',label+(minutes?' · '+connectionDuration(minutes*60000,getWebLang()):''))
  const depDone=Boolean(row.dep?.actual||row.airborne||/в полёте|вылетел|прибыл|приземлился|in flight|departed|arrived|landed/i.test(row.status||''))
  const depBestMs=row.dep?.time??row.departure
  if(!viewKey&&!depDone&&Number.isFinite(depBestMs)&&depBestMs>Date.now()&&depBestMs-Date.now()<=86400000&&!/отмен|cancel/i.test(row.status||'')){
    const domestic=isRuAirportCode(row.from)&&isRuAirportCode(row.to)
    const regBefore=depBestMs-(domestic?40:60)*60000
    const boardBefore=depBestMs-20*60000
    const fmtClock=t=>wall(t,tz(row.from)).replace(/^(\d+)-(\d+)-(\d+)T/,'$3.$2 ')
    const bb=document.createElement('small')
    bb.className='beforeBoardingLine'
    bb.style.cssText='display:block;color:var(--muted);margin:4px 0;font-size:12px;font-variant-numeric:tabular-nums'
    bb.textContent=tr('Регистрация до ≈ ','Check-in until ≈ ')+fmtClock(regBefore)+tr(' · Посадка до ≈ ',' · Boarding until ≈ ')+fmtClock(boardBefore)
    card.querySelector('progress')?.before(bb)
  }
  const destIso=b?.[6]||''
  const srcIso=a?.[6]||''
  if(active('visa')&&loadDocsProfile().citizenships.includes('RU')&&!viewKey&&destIso&&destIso!==srcIso&&!(isRuAirportCode(row.from)&&isRuAirportCode(row.to))){
    const depDateIso=wall(row.departure,tz(row.from)).slice(0,10)
    const ev=evaluateDestination({profile:loadDocsProfile(),destCountry:destIso,flightDateIso:depDateIso})
    if(ev){
      const vp=document.createElement('a')
      vp.className='visaPill '+ev.level
      vp.href=ev.iataUrl
      vp.target='_blank'
      vp.rel='noreferrer'
      vp.title=ev.detail+(ev.caution?'\n\n'+ev.caution:'')
      vp.textContent=visaScope().citizens+' · '+(ev.level==='ok'?'✓ ':ev.level==='error'?'⚠️ ':'• ')+ev.badge+' ('+destIso+') ↗'
      card.querySelector('progress')?.before(vp)
    }
  }
  const actions=card.querySelector('.actions')
  let detail=null
  const actionWrap=document.createElement('div')
  actionWrap.className='cardActionGroups'
  const gPrimary=document.createElement('div');gPrimary.className='actionGroup primaryGroup'
  const gShare=document.createElement('div');gShare.className='actionGroup secondaryGroup'
  const gManage=document.createElement('div');gManage.className='actionGroup manageGroup'
  const btnTo=(group,text,fn,cls='')=>{
    const b=document.createElement('button')
    b.type='button';b.textContent=text;b.className=cls
    b.onclick=async()=>{
      b.disabled=true
      try{await fn()}catch{notice(tr('Не удалось выполнить действие. Проверьте подключение.','Could not complete the action. Check your connection.'))}
      finally{b.disabled=false}
    }
    group.append(b)
    return b
  }
  if(!viewKey&&!row.demo){
    detail=document.createElement('details')
    detail.className='flightExtra'
    const extraKey='extra:'+(row.id||checkKey(row))
    detail.dataset.foldKey=extraKey
    const heading=document.createElement('summary')
    heading.textContent=tr('Подробнее','Details')
    detail.append(heading)
    if(openCardFolds.has(extraKey)){detail.open=true;renderFlightExtras(detail,row)}
    detail.addEventListener('toggle',()=>{
      if(detail.open){
        openCardFolds.add(extraKey)
        if(detail.children.length===1)renderFlightExtras(detail,row)
      }else openCardFolds.delete(extraKey)
    })
    actions.before(detail)
    if(canPublish)btnTo(gPrimary,tr('Отслеживание для клиента','Client tracking'),async()=>{
      if(active('weather'))await Promise.allSettled([row.from,row.to].filter(port).map(weather))
      agentDialog(clientRow(row),catalog,rows.map(clientRow))
    },'')
    if(canPublish&&hasActiveStream(row))btnTo(gPrimary,tr('Передать изменения','Send changes'),async()=>{
      const state=await pushStreamUpdate(clientRow(row),catalog,rows.map(clientRow))
      notice(state==='sent'?tr('Данные переданы клиенту.','Data sent to the client.')
        :state==='sent_partial'?tr('Изменения переданы, но расписание другого участка изменилось — перевыпустите ссылку.',"Changes sent, but another leg's schedule changed — reissue the link.")
        :state==='same'?tr('У клиента уже актуальные данные.','The client already has the latest data.')
        :state==='mismatch'?tr('Расписание или маршрут изменились — данные не отправлены. Перевыпустите ссылку.','The schedule or route has changed — data was not sent. Reissue the link.')
        :tr('Не удалось передать изменения.','Could not send the changes.'))
    },'tonal')
  }
  if(!viewKey){
    btnTo(gShare,tr('Копировать','Copy'),async()=>{
      const txt=[row.number,row.from&&row.to?row.from+' → '+row.to:''].filter(Boolean).join(' · ')
      try{await navigator.clipboard.writeText(txt);notice(tr('Скопировано','Copied'))}
      catch{prompt(tr('Копировать','Copy'),txt)}
    },'quiet')
    btnTo(gShare,tr('Поделиться','Share'),()=>preview(row),'quiet')
    if(a&&b&&enabled.has('weather')){
      const toggle=document.createElement('button')
      toggle.className='quiet'
      const paint=active=>{
        toggle.textContent=active?tr('Скрыть погоду','Hide weather'):tr('Обновить погоду','Update weather')
        toggle.setAttribute('aria-expanded',String(active))
      }
      paint(open)
      toggle.onclick=async()=>{
        if(expandedWeather.delete(weatherId)){render();return}
        expandedWeather.add(weatherId);paint(true)
        await Promise.allSettled([weather(row.from),weather(row.to)])
        if(canPublish&&!viewKey)syncPublication(clientRow(row),catalog,rows.map(clientRow))
        if(expandedWeather.has(weatherId))render()
      }
      gShare.append(toggle)
    }
    if(!row.demo&&enabled.has('calendar'))btnTo(gShare,tr('В календарь','Add to calendar'),()=>exportCalendar([row]),'quiet')
    if(!row.demo&&standalone&&enabled.has('guest'))btnTo(gShare,tr('Для встречи','For pickup'),()=>guest(row),'quiet')
  }
  if(viewKey){
    put('meta',tr('Создан ','Created ')+format(row.updated)+tr(' · доступ до ',' · available until ')+format(row.expires))
  }else if(!standalone && row.grant?.expires>Date.now()){
    const url=publicAppUrl('/#flight='+row.grant.key)
    put('meta',tr('Снимок доступен до ','Snapshot available until ')+format(row.grant.expires)+tr('. Для правки отзовите ссылку.','. Revoke the link to edit.'))
    btnTo(gShare,tr('Копировать ссылку','Copy link'),async()=>{
      try{await navigator.clipboard.writeText(url);notice(tr('Ссылка скопирована.','Link copied.'))}
      catch{prompt(tr('Скопируйте ссылку','Copy the link'),url)}
    },'quiet')
    btnTo(gManage,tr('Отозвать','Revoke'),()=>revoke(row),'quiet danger')
  }else{
    if(!row.demo){
      if(!standalone&&enabled.has('alerts'))btnTo(gShare,tr('Подписаться','Subscribe'),()=>subscribe(row),'quiet')
      const available=enabled.has('skylink')||enabled.has('oag')||enabled.has('variflight')
      const channel=isNativeIos()?tr('Уведомления · локальные iOS','Notifications · local iOS'):standalone?tr('Уведомления · только в открытом окне','Notifications · only while the window is open'):enabled.has('alerts')?tr('Подписка · Telegram','Subscription · Telegram'):tr('Подписка выключена','Subscription off')
      const hasStatusKey=(enabled.has('skylink')&&client.has('skylink'))||(enabled.has('oag')&&(client.has('oag')||client.has('rapid')))||(enabled.has('variflight')&&(client.has('variflight_mcp')||client.has('variflight')))
      const reason=!available?tr('Модуль поиска выключен','The search module is off'):!hasStatusKey?tr('Подключите источник в «Мои API» или введите рейс вручную.','Connect a source in My APIs or enter the flight manually.'):!row.updated?tr('Статус ещё не запрашивался','Status not requested yet'):''
      put('meta',[lastCheckText(row),reason,channel].filter(Boolean).join(' · '))
      if(available)btnTo(gPrimary,tr('Обновить статус','Update status'),()=>update(row),'tonal')
      btnTo(gPrimary,tr('Найти в небе','Find in the sky'),()=>findInSky(row),'tonal')
      btnTo(gShare,tr('Борт / ICAO','Aircraft / ICAO'),()=>openSkyOverride(row),'quiet')
      btnTo(gManage,tr('Изменить','Edit'),()=>edit(row),'quiet')
      if(!standalone&&enabled.has('guest'))btnTo(gShare,tr('Ссылка на сутки','24-hour link'),()=>issue(row),'quiet')
    }
    btnTo(gManage,tr('Удалить','Delete'),()=>{if(row.demo||confirm(tr('Удалить рейс ','Delete flight ')+row.number+'?'))save(rows.filter(r=>r!==row),{requestPermission:false})},'quiet danger')
  }
  const addGroup=(g,title,collapsible=false)=>{
    if(!g.children.length)return
    if(collapsible){
      const fold=document.createElement('details');fold.className='actionSection cardActionFold'
      const foldKey=(row.id||checkKey(row))+':'+title
      fold.dataset.foldKey=foldKey
      if(openCardFolds.has(foldKey))fold.open=true
      fold.addEventListener('toggle',()=>{if(fold.open)openCardFolds.add(foldKey);else openCardFolds.delete(foldKey)})
      const sum=document.createElement('summary');sum.className='actionLabel';sum.textContent=title
      fold.append(sum,g);actionWrap.append(fold)
    }else if(title){
      const wrap=document.createElement('div');wrap.className='actionSection'
      const lbl=document.createElement('small');lbl.className='actionLabel';lbl.textContent=title
      wrap.append(lbl,g);actionWrap.append(wrap)
    }else actionWrap.append(g)
  }
  addGroup(gPrimary,tr('Отслеживание и обновление','Tracking and updates'),false)
  addGroup(gShare,tr('Поделиться и инструменты','Share and tools'),true)
  addGroup(gManage,tr('Управление','Manage'),true)
  actions.replaceChildren(actionWrap)
  if(!viewKey&&!row.demo){
    const meta=card.querySelector('.meta')
    card.replaceChildren()
    card.className='trackedCard'
    const host=showTarget||$('#cards')
    host.append(card)
    const data=forClient(clientRow(row),catalog)
    showTracking(card,data,catalog,'',false,{lang:getWebLang(),map:enabled.has('map'),logos:true,zone:'local',history:Array.isArray(row.history)?row.history:[],favt:favtState,onAirport:openAirportInfo,skyState:lastSkyPoll.get(row.id||checkKey(row))||null})
    if(active('weather'))queueWeather(row)
    queueAircraftPhoto(row)
    // Keep the shared tracking page untouched. Prioritise gate and boarding on personal cards.
    const route=card.querySelector('.clientRoute')
    const facts=card.querySelector('.clientFacts')
    const map=card.querySelector('.clientCard > .routeMapWrap')
    if(map && route && facts)map.before(route,facts)
    if(!viewKey){
      const profile=profilePanel(row)
      if(profile.childElementCount){
        if(map)map.after(profile)
        else card.append(profile)
      }
    }
    if(facts){
      for(const field of [...facts.children]) {
        if(field.querySelector('.unknown'))field.remove()
      }
      if(!facts.children.length)facts.hidden=true
    }
    addBoardingShortcut(facts||route,row,passes)
    card.append(detail,actions,meta)
    flightDisclosure(card,row)
    return
  }
  flightDisclosure(card,row)
  ;(showTarget||$('#cards')).append(card)
}
function checkKey(r){return r?.id||[r?.number,r?.from,r?.to,r?.departure].join("/")}
// Values are functions, so that a language switch also translates earlier checks.
function lastCheckText(r){return checksByFlight.get(checkKey(r))?.()}
const openCardFolds=new Set()
let webLastSyncAt=0
function openGroupFlightsDialog(){
  const sorted=[...rows].sort((a,b)=>(a.dep?.time??a.departure)-(b.dep?.time??b.departure))
  if(sorted.length<2)return
  const dlg=document.createElement('dialog')
  dlg.className='inlinePromptDlg'
  const form=document.createElement('form')
  const h=document.createElement('h3');h.textContent=tr('Объединить рейсы в поездку','Group flights into a trip')
  const hint=document.createElement('small');hint.className='muted';hint.textContent=tr('Выберите 2 или более рейсов — они будут показаны единой карточкой поездки.','Select 2 or more flights to display them together as one trip.')
  const titleIn=document.createElement('input');titleIn.type='text';titleIn.maxLength=60;titleIn.placeholder=tr('Название поездки (необязательно) · Рим · декабрь','Trip name (optional) · Rome · Dec')
  const list=document.createElement('div');list.className='groupPickList'
  const selected=new Set()
  const ok=document.createElement('button');ok.type='submit';ok.disabled=true
  const syncOk=()=>{ok.disabled=selected.size<2;ok.textContent=tr(`Объединить (${selected.size})`,`Group (${selected.size})`)}
  syncOk()
  for(const r of sorted){
    const lbl=document.createElement('label');lbl.className='tkTrackCheck'
    const cb=document.createElement('input');cb.type='checkbox'
    cb.onchange=()=>{if(cb.checked)selected.add(r.id);else selected.delete(r.id);syncOk()}
    const day=wall(r.departure,tz(r.from)).slice(0,10)
    lbl.append(cb,' ',[r.number,(r.from||'?')+' → '+(r.to||'?'),day].filter(Boolean).join(' · '))
    list.append(lbl)
  }
  const acts=document.createElement('div');acts.className='actions'
  const cancel=document.createElement('button');cancel.type='button';cancel.className='quiet';cancel.textContent=tr('Отмена','Cancel')
  cancel.onclick=()=>dlg.close()
  acts.append(ok,cancel)
  form.append(h,hint,titleIn,list,acts)
  form.onsubmit=e=>{
    e.preventDefault()
    if(selected.size<2)return
    const next=createManualTripGroup(loadTripGrouping(),titleIn.value,[...selected])
    saveTripGrouping(next)
    dlg.close()
    render()
    notice(tr('Поездка объединена','Trip grouped'))
  }
  dlg.append(form)
  dlg.onclose=()=>dlg.remove()
  document.body.append(dlg);dlg.showModal()
}
function render(){
  const host=$('#cards')
  for(const d of host.querySelectorAll('details')){
    const key=d.dataset.foldKey||d.querySelector('summary')?.textContent?.trim()?.slice(0,36)
    if(key){if(d.open)openCardFolds.add(key);else openCardFolds.delete(key)}
  }
  host.replaceChildren()
  const now=Date.now()
  const activeStreams=viewKey?[]:listActiveStreams(now)
  const showClientLinksSegment=!viewKey&&(canPublish||activeStreams.length>0)&&(rows.length>0||activeStreams.length>0)
  if(!showClientLinksSegment&&flightsView==='links')flightsView='all'
  const tripEvents=viewKey?[]:loadTripEvents()
  $('#intro').hidden=!!viewKey||rows.length>0||tripEvents.length>0||activeStreams.length>0
  const evHost=$('#tripEventsList')
  if(evHost){
    evHost.replaceChildren()
    evHost.hidden=!!viewKey||!tripEvents.length||(showClientLinksSegment&&flightsView==='links')
    if(!viewKey&&tripEvents.length&&!(showClientLinksSegment&&flightsView==='links')){
      const h=document.createElement('h3');h.className='tripEventsHeading'
      h.textContent=tr('Отели, поезда и брони','Trip bookings')
      evHost.append(h)
      const ledger=renderTripLedgerSummary(tripEvents,{
        showInactive:showInactiveTripEvents,
        onToggleShowInactive:v=>{showInactiveTripEvents=v;render()},
      })
      if(ledger)evHost.append(ledger)
      const visibleEvents=showInactiveTripEvents?tripEvents:tripEvents.filter(ev=>!isInactiveTripEvent(ev))
      for(const ev of visibleEvents){
        evHost.append(renderTripEventCard(ev,{
          onChanged:render,
          onNotice:notice,
          onEdit:item=>openTripEventDialog({initial:item,onSaved:render,onNotice:notice}),
        }))
      }
    }
  }
  if(viewKey){if(shared && shared.expires>Date.now())show(shared);return}
  if(rows.length){
    const latestSync=Math.max(webLastSyncAt,...rows.map(r=>Math.max(r.updated||0,r.live?.fetchedAt||0)))
    const fresh=formatFreshnessState({
      online:typeof navigator==='undefined'||navigator.onLine!==false,
      lastSyncAt:latestSync,
      now,
      hasRealFlights:rows.some(r=>!r.demo),
      lang:getWebLang(),
    })
    const bar=document.createElement('div');bar.className='freshnessBar '+fresh.tone
    const dot=document.createElement('span');dot.className='freshnessDot';dot.setAttribute('aria-hidden','true')
    const txt=document.createElement('span');txt.className='freshnessText';txt.textContent=fresh.label
    bar.append(dot,txt)
    if(fresh.showRefresh){
      const refBtn=document.createElement('button');refBtn.type='button';refBtn.className='quiet miniBtn'
      refBtn.textContent=tr('Обновить','Refresh')
      refBtn.onclick=()=>{webLastSyncAt=Date.now();autoRefreshStatuses(true);pollApproachingFlights();loadFavtIfNeeded(true);render()}
      bar.append(refBtn)
    }
    host.append(bar)
  }
  if(showClientLinksSegment){
    const tabs=document.createElement('div')
    tabs.className='subTabs flightsViewTabs'
    tabs.setAttribute('role','tablist')
    const mkTab=(id,label)=>{
      const b=document.createElement('button')
      b.type='button'
      b.setAttribute('aria-pressed',String(flightsView===id))
      b.textContent=label
      b.onclick=()=>{if(flightsView!==id){flightsView=id;render()}}
      return b
    }
    const countSuffix=activeStreams.length?' ('+activeStreams.length+')':''
    tabs.append(
      mkTab('all',tr('Все рейсы','All flights')),
      mkTab('links',tr('Ссылки клиентов','Client links')+countSuffix),
    )
    host.append(tabs)
  }
  if(showClientLinksSegment&&flightsView==='links'){
    const hubBar=document.createElement('div');hubBar.className='clientHubHeader'
    const totalLinks=activeStreams.reduce((n,item)=>n+item.saved.links.length,0)
    const sum=document.createElement('small');sum.className='muted'
    sum.textContent=uiFormat(tr('Активные маршруты: %1$s · ссылок: %2$s','Active routes: %1$s · links: %2$s'),activeStreams.length,totalLinks)
    const manageAll=document.createElement('button');manageAll.type='button';manageAll.className='quiet miniBtn'
    manageAll.textContent=tr('Отозвать / архив','Revoke / manage')
    manageAll.onclick=()=>dashboard(rows.map(clientRow),catalog)
    hubBar.append(sum,manageAll)
    host.append(hubBar)
    if(!activeStreams.length){
      const empty=document.createElement('section');empty.className='emptyTab clientHubEmpty'
      const h=document.createElement('h3');h.textContent=tr('Пока нет активных клиентских ссылок','No active client links yet')
      const p=document.createElement('p');p.textContent=tr('Откройте любой рейс и нажмите «Отслеживание для клиента», чтобы создать ссылку с автоуведомлениями.','Open any flight and tap “Client tracking” to create a link with automatic alerts.')
      const acts=document.createElement('div');acts.className='actions'
      const backBtn=document.createElement('button');backBtn.type='button';backBtn.className='tonal miniBtn';backBtn.textContent=tr('Все рейсы','All flights')
      backBtn.onclick=()=>{flightsView='all';render()}
      const oldBtn=document.createElement('button');oldBtn.type='button';oldBtn.className='quiet miniBtn';oldBtn.textContent=tr('Отозвать старую ссылку','Revoke an old link')
      oldBtn.onclick=()=>dashboard(rows.map(clientRow),catalog)
      acts.append(backBtn,oldBtn)
      empty.append(h,p,acts)
      host.append(empty)
      return
    }
    const publicBase=publicAppOrigin()
    for(const {key,saved,card} of activeStreams){
      const item=document.createElement('article');item.className='clientHubCard'
      const legs=card?[card,...(Array.isArray(card.legs)?card.legs:[])]:[]
      const routeNums=legs.length?legs.map(l=>l.number).filter(Boolean).join(' → '):tr('Рейс','Flight')
      const routeEnds=legs.length&&legs[0].from&&legs.at(-1).to?legs[0].from+' → '+legs.at(-1).to:''
      const isStale=!card?.updated||now-card.updated>1800000
      if(isStale)item.classList.add('stale')
      const top=document.createElement('div');top.className='clientHubHead'
      const titleWrap=document.createElement('div')
      const title=document.createElement('strong');title.textContent=[routeNums,routeEnds].filter(Boolean).join(' · ')
      titleWrap.append(title)
      if(saved.signature){const sig=document.createElement('small');sig.className='muted';sig.textContent=saved.signature;titleWrap.append(sig)}
      top.append(titleWrap)
      if(card?.status){const st=document.createElement('span');st.className='agentPill';st.textContent=statusLabel(card.status);top.append(st)}
      item.append(top)
      const pills=document.createElement('div');pills.className='agentMetaBar'
      const cntPill=document.createElement('span');cntPill.className='agentPill';cntPill.textContent=tr('Ссылок: ','Links: ')+saved.links.length
      pills.append(cntPill)
      if(saved.boardingBoost){const ap=document.createElement('span');ap.className='agentPill';ap.textContent=tr('Автоуведомления','Auto alerts');pills.append(ap)}
      if(isStale){const sp=document.createElement('span');sp.className='agentPill warn';sp.textContent=tr('Проверьте актуальность данных','Check that the data is up to date');pills.append(sp)}
      const livePills=document.createElement('span');livePills.className='clientHubLivePills'
      pills.append(livePills)
      item.append(pills)
      const primaryToken=saved.links[0]
      if(primaryToken&&canPublish){
        inspectStreamLink(saved.owner,primaryToken).then(info=>{
          if(!livePills.isConnected)return
          livePills.replaceChildren()
          if(typeof info.subscribed==='boolean'){
            const sub=document.createElement('span')
            sub.className='agentPill '+(info.subscribed?'ok':'muted')
            sub.textContent=info.subscribed?tr('Подписан','Subscribed'):tr('Не подписан','Not subscribed')
            livePills.append(sub)
          }
          const op=document.createElement('span');op.className='agentPill muted';op.textContent=tr('Открытий: ','Opens: ')+(info.opens||0)
          livePills.append(op)
        }).catch(()=>{})
      }
      const matchedRow=findRowForStream(rows,key,saved)
      const acts=document.createElement('div');acts.className='actions'
      if(primaryToken){
        const url=publicBase+'/track#'+primaryToken
        const cp=document.createElement('button');cp.type='button';cp.className='tonal miniBtn';cp.textContent=tr('Копировать','Copy')
        cp.onclick=async()=>{try{await navigator.clipboard.writeText(url);notice(tr('Ссылка скопирована.','Link copied.'))}catch{prompt(tr('Скопируйте ссылку','Copy the link'),url)}}
        acts.append(cp)
        if(canNativeShare()){
          const sh=document.createElement('button');sh.type='button';sh.className='quiet miniBtn';sh.textContent=tr('Поделиться','Share')
          sh.onclick=()=>{iosShare({title:'SkyObs',url})}
          acts.append(sh)
        }
      }
      if(matchedRow){
        const pushBtn=document.createElement('button');pushBtn.type='button';pushBtn.className='quiet miniBtn';pushBtn.textContent=tr('Обновить клиенту','Update client')
        pushBtn.onclick=async()=>{
          pushBtn.disabled=true
          try{
            const state=await pushStreamUpdate(clientRow(matchedRow),catalog,rows.map(clientRow))
            notice(state==='sent'?tr('Данные переданы клиенту.','Data sent to the client.')
              :state==='sent_partial'?tr('Изменения переданы, но расписание другого участка изменилось — перевыпустите ссылку.',"Changes sent, but another leg's schedule changed — reissue the link.")
              :state==='same'?tr('У клиента уже актуальные данные.','The client already has the latest data.')
              :state==='mismatch'?tr('Расписание или маршрут изменились — данные не отправлены. Перевыпустите ссылку.','The schedule or route has changed — data was not sent. Reissue the link.')
              :tr('Не удалось передать изменения.','Could not send the changes.'))
          }finally{pushBtn.disabled=false}
        }
        acts.append(pushBtn)
      }
      const mBtn=document.createElement('button');mBtn.type='button';mBtn.className='quiet miniBtn';mBtn.textContent=tr('Управление','Manage')
      mBtn.onclick=()=>matchedRow?agentDialog(clientRow(matchedRow),catalog,rows.map(clientRow)):dashboard(rows.map(clientRow),catalog)
      acts.append(mBtn)
      item.append(acts)
      host.append(item)
    }
    return
  }
  const demoCount=rows.filter(r=>r.demo).length
  if(demoCount){
    const bar=document.createElement('div');bar.className='demoBanner'
    const txt=document.createElement('span')
    txt.textContent=tr(`Показан пример (${demoCount}) — ваши реальные рейсы не затрагиваются`,`Sample mode (${demoCount}) — your real flights stay untouched`)
    const clearBtn=document.createElement('button');clearBtn.type='button';clearBtn.className='demoClearBtn'
    clearBtn.textContent=tr('Очистить пример','Clear sample')
    clearBtn.onclick=()=>{save(rows.filter(r=>!r.demo),{requestPermission:false});notice(tr('Пример очищен','Sample cleared'))}
    bar.append(txt,clearBtn)
    host.append(bar)
  }
  if(rows.length>=2){
    const toolRow=document.createElement('div');toolRow.className='tripToolsBar'
    const grpBtn=document.createElement('button');grpBtn.type='button';grpBtn.className='quiet miniBtn'
    grpBtn.textContent=tr('Собрать поездку','Group trip')
    grpBtn.onclick=openGroupFlightsDialog
    toolRow.append(grpBtn)
    host.append(toolRow)
  }
  const boardingPasses=loadPasses()
  const groupingState=loadTripGrouping()
  const rtPrompts=findLongRoundTripPrompts(rows,groupingState,catalog.airports)
  for(const p of rtPrompts){
    const bar=document.createElement('div');bar.className='demoBanner'
    const txt=document.createElement('span')
    txt.textContent=tr(`Поездка туда-обратно ${p.label} (через ${p.gapDays} дн.). Объединить в одну поездку?`,`Round-trip ${p.label} (${p.gapDays} days apart). Group into one trip?`)
    const acts=document.createElement('div');acts.className='actions'
    const yesBtn=document.createElement('button');yesBtn.type='button';yesBtn.className='miniBtn'
    yesBtn.textContent=tr('Объединить','Group')
    yesBtn.onclick=()=>{
      const next=createManualTripGroup(loadTripGrouping(),p.label,[p.outbound.id,p.inbound.id])
      saveTripGrouping(next);render();notice(tr('Поездка объединена','Trip grouped'))
    }
    const noBtn=document.createElement('button');noBtn.type='button';noBtn.className='quiet miniBtn'
    noBtn.textContent=tr('Не объединять','Keep separate')
    noBtn.onclick=()=>{
      const next=detachAutoTrip(loadTripGrouping(),[p.outbound.id,p.inbound.id])
      saveTripGrouping(next);render()
    }
    acts.append(yesBtn,noBtn)
    bar.append(txt,acts)
    host.append(bar)
  }
  const groups=buildTripGroups(rows,now,groupingState,catalog.airports)
  const activeGroups=groups.filter(g=>g.legs.some(r=>!isFlightArchived(r,now)))
  const archivedGroups=groups.filter(g=>g.legs.every(r=>isFlightArchived(r,now)))
  const paintGroup=(groupObj,target)=>{
    const group=groupObj.legs
    let groupHost=target
    if(group.length>1){
      const wrap=document.createElement('section')
      wrap.className='tripGroup'
      const hdr=document.createElement('div')
      hdr.className='tripGroupHeader'
      const titleBox=document.createElement('div')
      const title=document.createElement('strong')
      const routeTxt=tripRouteHeaderLabel(group,catalog,getWebLang(),Boolean(groupObj.isRoundTrip))||((group[0].from||'?')+' → '+(group[group.length-1].to||'?'))
      const rawIataTitle=/^[A-Z]{3}\s*(?:→|⇄|->|<->|-)\s*[A-Z]{3}$/
      const isCustomTitle=Boolean(groupObj.manualGroupId&&groupObj.title&&!rawIataTitle.test(String(groupObj.title).trim()))
      title.textContent=isCustomTitle?groupObj.title:routeTxt
      titleBox.append(title)
      if(isCustomTitle){
        const sub=document.createElement('small');sub.className='muted';sub.textContent=' · '+routeTxt
        titleBox.append(sub)
      }
      const right=document.createElement('div');right.className='tripGroupRight'
      const meta=document.createElement('span')
      meta.textContent=tr('Перелёты','Flights')+' · '+group.length
      const splitBtn=document.createElement('button');splitBtn.type='button';splitBtn.className='quiet miniBtn'
      splitBtn.textContent=tr('Разделить','Split')
      splitBtn.onclick=()=>{
        const cur=loadTripGrouping()
        const next=groupObj.manualGroupId?ungroupManualTrip(cur,groupObj.manualGroupId):detachAutoTrip(cur,group.map(x=>x.id))
        saveTripGrouping(next)
        render()
        notice(tr('Рейсы разделены','Flights split'))
      }
      right.append(meta,splitBtn)
      hdr.append(titleBox,right)
      wrap.append(hdr)
      target.append(wrap)
      groupHost=wrap
    }
    group.forEach((r,i)=>{
      const a=group[i-1],msg=connection(a,r,catalog.airports,getWebLang())
      if(msg){
        const mct=estimateMct(a,r,catalog.airports,getWebLang()),words=connectionLabels(getWebLang())
        const detail=document.createElement('details')
        detail.className='autoLink'+((r.dep?.time??r.departure)-(a.arr?.time??a.arrival)<mct.minutes*60000?' risky':'')
        const heading=document.createElement('summary')
        heading.textContent=msg
        const arrival=a.arr?.time??a.arrival,departure=r.dep?.time??r.departure
        const value=(t,point,code)=>{
          const zone=catalog.airports[code]?.[2]||'UTC'
          return code+' · '+wall(t,zone).replace('T',' ')+' · '+(!point?tr('план','scheduled'):point.actual?tr('факт','actual'):tr('оценка','estimated'))
        }
        detail.append(heading)
        const parts=[a.number+' → '+r.number,tr('Прилёт','Arrival')+' · '+value(arrival,a.arr,a.to),
          tr('Вылет','Departure')+' · '+value(departure,r.dep,r.from)]
        if(mct)parts.push(words.minimum+' ≈ '+mct.minutes+' '+words.min+' · '+mct.reason+' ('+mct.source+')')
        if(r.departure>=a.arrival&&r.departure-a.arrival!==departure-arrival)parts.push(tr('По плану','Scheduled')+' · '+connectionDuration(r.departure-a.arrival,getWebLang()))
        const sameAp=a.to&&r.from&&a.to===r.from
        const diffTerm=sameAp&&a.arrivalTerminal&&r.departureTerminal&&a.arrivalTerminal!==r.departureTerminal
        const transferLbl=(!sameAp?words.airport:diffTerm?words.terminal:tr('Пересадка','Transfer'))+' · '
        if(departure>now&&departure>arrival)parts.push(transferLbl+connectionDuration(departure-Math.max(now,arrival),getWebLang()))
        if(r.gate)parts.push(tr('Выход','Gate')+' · '+r.gate)
        parts.push(tr('Время на багаж, контроль и дорогу не вычтено.','Time for baggage, security and walking is not deducted.'))
        for(const part of parts){
          const p=document.createElement('p');p.textContent=part;detail.append(p)
        }
        const tv=active('visa')?evaluateTransit({profile:loadDocsProfile(),prevLeg:a,nextLeg:r,airports:catalog.airports}):null
        if(tv){
          const warn=document.createElement('p')
          warn.className='transferVisa '+tv.level
          warn.textContent=visaScope().citizens+' · '+tv.text+' '
          const link=document.createElement('a')
          link.href=tv.iataUrl;link.target='_blank';link.rel='noreferrer';link.textContent='Timatic ↗'
          warn.append(link)
          detail.append(warn)
        }
        groupHost.append(detail)
      }
      const prevParent=showTarget
      showTarget=groupHost
      show(r,boardingPasses)
      showTarget=prevParent
    })
  }
  for(const group of activeGroups)paintGroup(group,$('#cards'))
  if(archivedGroups.length){
    const count=archivedGroups.reduce((n,g)=>n+g.legs.length,0)
    const fold=document.createElement('details')
    fold.className='archiveFold'
    const sum=document.createElement('summary')
    sum.textContent=tr('Завершённые и архив (','Completed and archive (')+count+')'
    fold.append(sum)
    for(const group of archivedGroups)paintGroup(group,fold)
    $('#cards').append(fold)
  }
  for(const d of host.querySelectorAll('details')){
    const key=d.querySelector('summary')?.textContent?.trim()?.slice(0,36)
    if(key&&openCardFolds.has(key))d.open=true
  }
}
const icsInput=$('#icsFile')
const openBookingEntry=()=>{
  if($('#finder')?.open)$('#finder').close()
  $('#walletSection').dataset.panel='cards'
  switchTab('wallet')
  setTimeout(()=>{
    const fold=document.getElementById('ticketsAddFold')
    if(fold)fold.open=true
    document.getElementById('ticketsSection')?.scrollIntoView({behavior:'smooth',block:'start'})
  },60)
}
const addBookingBtn=$('#addFromBooking')
if(addBookingBtn)addBookingBtn.onclick=openBookingEntry
const addTripEventBtn=$('#addTripEvent')
if(addTripEventBtn)addTripEventBtn.onclick=()=>openTripEventDialog({onSaved:render,onNotice:notice})
const finderBookingBtn=$('#finderFromBooking')
if(finderBookingBtn)finderBookingBtn.onclick=openBookingEntry
if(icsInput)icsInput.onchange=async()=>{
  const file=icsInput.files?.[0];icsInput.value=''
  if(!file)return
  if(file.size>2*1024*1024){notice(tr('Файл .ics слишком большой (до 2 МБ).','The .ics file is too large (2 MB maximum).'));return}
  try{
    const {flights,skipped}=parseIcsFlights(await file.text(),code=>port(code)?.[2])
    const fresh=flights.filter(f=>!rows.some(r=>r.number===f.number&&r.departure===f.departure))
    if(!fresh.length){notice(skipped?tr('В файле не найдены новые рейсы (пропущено: ','No new flights found in the file (skipped: ')+skipped+').':tr('Все рейсы из .ics уже добавлены.','All flights from the .ics file are already added.'));return}
    if(confirm(tr('Добавить рейсов из .ics: ','Add flights from the .ics file: ')+fresh.length+(skipped?tr(' (пропущено: ',' (skipped: ')+skipped+')':'')+'?')){
      save([...rows,...fresh])
      notice(tr('Добавлено из .ics: ','Added from .ics: ')+fresh.length)
    }
  }catch{notice(tr('Не удалось прочитать файл .ics.','Could not read the .ics file.'))}
}
async function refresh(){
  if(!viewKey)return render()
  if(fragment.has('snapshot')){
    try{
      const data=JSON.parse(atob(snapshot))
      if(!Number.isSafeInteger(data.updated)||data.updated>Date.now()+60000||Date.now()>=data.updated+86400000)throw Error()
      shared={...flight(data),updated:data.updated,expires:data.updated+86400000}
      notice(tr('Копия для встречи · без обновлений','Pickup copy · no updates'))
    }catch{shared=null;notice(tr('Снимок недействителен или истёк.','The snapshot is invalid or has expired.'))}
    return render()
  }
  try{
    shared=await api('view',{key:viewKey})
    clearTimeout(expiry)
    expiry=setTimeout(()=>{shared=null;render();notice(tr('Срок ссылки истёк.','The link has expired.'))},Math.max(0,shared.expires-Date.now()))
    notice('')
  }catch(err){shared=null;notice(err.message==='404'?tr('Ссылка недействительна или отозвана.','The link is invalid or was revoked.'):tr('Нет соединения с сервером.','No connection to the server.'))}
  render()
}
if(viewKey){
  $('#mainTabs').hidden=true
  $('#tools').hidden=true
  $('#add').hidden=true
  const util=document.querySelector('.utilIcons');if(util)util.hidden=true
  $('h1').textContent=tr('Встреча','Pickup')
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
    window.skyobsTheme?.useTelegram(tg)
    if(standalone){
      $('#host').textContent=tr('TG · ГОСТЬ','TG · GUEST')
      return
    }
    try{
      await api('telegram',{initData:tg?.initData})
      $('#host').textContent='TELEGRAM'
    }catch{$('#host').textContent=tr('TG · ГОСТЬ','TG · GUEST')}
  }
  sdk.onerror=()=>$('#host').textContent=tr('TG · ГОСТЬ','TG · GUEST')
  document.head.append(sdk)
}
const forecasts=new Map(),expandedWeather=new Set()
if(canPublish&&!viewKey){
  $('#agentPanel').hidden=false
  $('#agentPanel').onclick=()=>dashboard(rows.map(clientRow),catalog)
}
function setupDocsProfile(){
  const fold=$('#docsProfileFold'),sum=$('#docsProfileSummary'),mrzInp=$('#docsMrzInput'),mrzBtn=$('#docsMrzApply'),mrzStatus=$('#docsMrzStatus'),manualFold=$('#docsManualFold'),citWrap=$('#docsCitChips'),typeWrap=$('#docsRuTypeChips'),expVal=$('#docsExpValue'),expToggle=$('#docsExpToggle'),wheelBox=$('#docsWheelBox'),mCol=$('#docsWheelMonth'),yCol=$('#docsWheelYear'),wrap=$('#docsVisasWrap'),btn=$('#saveDocsProfile')
  if(!fold||!citWrap||!typeWrap||!expVal||!expToggle||!wheelBox||!mCol||!yCol||!wrap||!btn)return
  fold.hidden=!active('visa')
  if(fold.hidden)fold.open=false
  if(!visaAvailable())return
  const scope=visaScope()
  const notice=fold.querySelector('.scopeNotice')||document.createElement('p')
  notice.className='scopeNotice'
  notice.textContent=scope.citizens+'. '+scope.notice
  fold.querySelector('summary').after(notice)
  const SCHENGEN_ISO2=new Set(['FR','DE','NL','ES','IT','GR','AT','CH','PT','FI','NO','SE','IS','PL','CZ','HU','HR','BG','RO'])
  const MONTHS=monthNames()
  const CITS=[['RU',tr('🇷🇺 РФ','🇷🇺 RU')],['BY','🇧🇾 BY'],['KZ','🇰🇿 KZ'],['AM','🇦🇲 AM'],['GE','🇬🇪 GE'],['RS','🇷🇸 RS'],['IL','🇮🇱 IL'],['TR','🇹🇷 TR'],['DE','🇩🇪 DE'],['FR','🇫🇷 FR'],['US','🇺🇸 US']]
  const TYPES=[['unknown',tr('Не указано','Not set')],['biometric',tr('10 л. био','10-year biometric')],['non_biometric',tr('5 л. небио','5-year non-biometric')]]
  const curY=new Date().getUTCFullYear()
  const YEARS=Array.from({length:16},(_,i)=>curY+i)
  const formatExp=ym=>{const m=/^(\d{4})-(\d{2})$/.exec(ym||'');return m?`${MONTHS[Number(m[2])-1]||m[2]} ${m[1]}`:tr('не указано','not set')}
  let draft=loadDocsProfile()
  let hasExp=Boolean(draft.expiryMonth)
  let selYear=hasExp?Math.min(YEARS[YEARS.length-1],Math.max(YEARS[0],Number(draft.expiryMonth.slice(0,4)))):curY+5
  let selMonth=hasExp?Math.min(12,Math.max(1,Number(draft.expiryMonth.slice(5,7)))):new Date().getUTCMonth()+1
  const ITEM_H=38

  const updateSummary=p=>{
    const typeLbl=p.ruPassportType==='biometric'?tr('10 л. био','10-year biometric'):p.ruPassportType==='non_biometric'?tr('5 л. небио','5-year non-biometric'):tr('тип не указан','type not set')
    const visaLbl=p.visas.length?tr(' · визы: ',' · visas: ')+p.visas.join(', '):''
    const expLbl=p.expiryMonth?tr(' · до ',' · until ')+formatExp(p.expiryMonth):''
    sum.textContent='· '+p.citizenships.join('/')+(p.citizenships.includes('RU')?' · '+typeLbl:'')+expLbl+visaLbl
  }
  const updateExpLabel=()=>{
    expVal.textContent=hasExp?`${MONTHS[selMonth-1]} ${selYear}`:tr('не указано','not set')
    expToggle.textContent=hasExp?tr('Сбросить','Reset'):tr('Выбрать','Choose')
    wheelBox.hidden=!hasExp
  }
  const highlightCol=(col,activeIdx)=>{
    [...col.children].forEach((n,i)=>n.classList.toggle('active',i===activeIdx))
  }
  const buildWheel=(col,items,initIdx,onPick)=>{
    col.replaceChildren()
    items.forEach((txt,idx)=>{
      const div=document.createElement('div')
      div.className='wheelItem'+(idx===initIdx?' active':'')
      div.textContent=txt
      div.onclick=()=>{col.scrollTo({top:idx*ITEM_H,behavior:'smooth'});onPick(idx)}
      col.append(div)
    })
    requestAnimationFrame(()=>{col.scrollTop=initIdx*ITEM_H})
    let timer=null
    col.onscroll=()=>{
      clearTimeout(timer)
      const idx=Math.max(0,Math.min(items.length-1,Math.round(col.scrollTop/ITEM_H)))
      highlightCol(col,idx)
      timer=setTimeout(()=>onPick(idx),60)
    }
  }
  let lastVisaBenefitCode=''
  document.querySelector('.visaBenefitBox')?.remove() // left over from the previous language
  const benefitBox=document.createElement('div')
  benefitBox.className='visaBenefitBox'
  benefitBox.hidden=true
  mrzStatus?.after(benefitBox)
  const showVisaBenefit=code=>{
    const info=code?getVisaBenefits(code):null
    if(!info){benefitBox.hidden=true;benefitBox.replaceChildren();return}
    lastVisaBenefitCode=code
    benefitBox.hidden=false
    benefitBox.replaceChildren()
    const title=document.createElement('strong');title.textContent=info.title
    benefitBox.append(title)
    const ul=document.createElement('ul')
    for(const pt of info.points){const li=document.createElement('li');li.textContent=pt;ul.append(li)}
    const note=document.createElement('small')
    note.className='muted'
    note.textContent=tr('Сведения носят справочный характер: условия въезда зависят от кратности визы, типа ВНЖ и конкретного маршрута. Рекомендуется уточнить актуальные требования в системе IATA Timatic.','For reference only: entry conditions depend on the number of entries, the type of residence permit and the route. Check the current requirements in IATA Timatic.')
    benefitBox.append(ul,note)
  }
  const renderChips=()=>{
    citWrap.replaceChildren()
    for(const [code,label] of CITS){
      const b=document.createElement('button')
      b.type='button';b.className='docChip'+(draft.citizenships.includes(code)?' active':'');b.textContent=label
      b.onclick=()=>{
        const set=new Set(draft.citizenships)
        if(set.has(code)&&set.size>1)set.delete(code);else set.add(code)
        draft={...draft,citizenships:[...set]}
        renderChips()
      }
      citWrap.append(b)
    }
    const showRuType=draft.citizenships.includes('RU')
    typeWrap.hidden=!showRuType
    if(typeWrap.previousElementSibling)typeWrap.previousElementSibling.hidden=!showRuType
    typeWrap.replaceChildren()
    for(const [val,label] of TYPES){
      const b=document.createElement('button')
      b.type='button';b.className='docChip'+(draft.ruPassportType===val?' active':'');b.textContent=label
      b.onclick=()=>{draft={...draft,ruPassportType:val};renderChips()}
      typeWrap.append(b)
    }
    wrap.replaceChildren()
    for(const [code] of VISA_OPTIONS){
      const label=visaOptionLabel(code)
      const b=document.createElement('button')
      b.type='button';b.className='docChip'+(draft.visas.includes(code)?' active':'');b.textContent=label
      b.onclick=()=>{
        const set=new Set(draft.visas)
        if(set.has(code)){
          set.delete(code)
          if(lastVisaBenefitCode===code)showVisaBenefit('')
        }else{
          set.add(code)
          showVisaBenefit(code)
        }
        draft={...draft,visas:[...set]}
        renderChips()
      }
      wrap.append(b)
    }
  }
  const setupWheels=()=>{
    buildWheel(mCol,MONTHS,selMonth-1,idx=>{selMonth=idx+1;updateExpLabel()})
    buildWheel(yCol,YEARS.map(String),Math.max(0,YEARS.indexOf(selYear)),idx=>{selYear=YEARS[idx];updateExpLabel()})
  }
  wheelBox.querySelectorAll('.wheelArrow').forEach(arr=>{
    arr.onclick=()=>{
      const step=Number(arr.dataset.step||1)
      if(arr.dataset.wheel==='month'){
        selMonth=((selMonth-1+step+12)%12)+1
        mCol.scrollTo({top:(selMonth-1)*ITEM_H,behavior:'smooth'})
        highlightCol(mCol,selMonth-1)
      }else{
        const nextIdx=Math.max(0,Math.min(YEARS.length-1,YEARS.indexOf(selYear)+step))
        selYear=YEARS[nextIdx]
        yCol.scrollTo({top:nextIdx*ITEM_H,behavior:'smooth'})
        highlightCol(yCol,nextIdx)
      }
      updateExpLabel()
    }
  })
  expToggle.onclick=()=>{
    hasExp=!hasExp
    updateExpLabel()
    if(hasExp)setupWheels()
  }
  if(mrzBtn&&mrzInp){
    mrzBtn.onclick=()=>{
      const mrz=parseMrz(mrzInp.value)
      if(!mrz){
        if(mrzStatus)mrzStatus.textContent=tr('MRZ не распознана или не сошлась контрольная сумма (7-3-1).','The MRZ was not recognised or its checksum (7-3-1) does not match.')
        return
      }
      mrzInp.value=''
      if(mrz.format.startsWith('MRV')){
        const iso2=iso3ToIso2(mrz.issuer)
        const flag=SCHENGEN_ISO2.has(iso2)?'SCHENGEN':['US','GB','CA','JP','AU','NZ'].includes(iso2)?iso2:''
        if(flag){
          draft=saveDocsProfile({...draft,visas:[...new Set([...draft.visas,flag])]})
          if(mrzStatus)mrzStatus.textContent=tr(`Виза распознана и добавлена: ${flag}. ФИО и номер не сохранены.`,`Visa read and added: ${flag}. The name and number were not saved.`)
          showVisaBenefit(flag)
        }else{
          if(mrzStatus)mrzStatus.textContent=tr(`Виза распознана (${iso2||mrz.issuer}), отметьте флаг вручную ниже.`,`Visa read (${iso2||mrz.issuer}). Select it manually below.`)
          if(manualFold)manualFold.open=true
        }
      }else{
        showVisaBenefit('') // Reference guide is only for visas / residence permits, NOT passports.
        const nat=mrz.nationalityIso2||iso3ToIso2(mrz.issuer)
        const expYm=mrz.expiryDate.slice(0,7)
        const nextCits=nat?[nat,...draft.citizenships.filter(c=>c!==nat&&c!=='RU')]:draft.citizenships
        selYear=Math.min(YEARS[YEARS.length-1],Math.max(YEARS[0],Number(expYm.slice(0,4))))
        selMonth=Math.min(12,Math.max(1,Number(expYm.slice(5,7))))
        hasExp=true
        draft=saveDocsProfile({...draft,citizenships:nextCits,expiryMonth:expYm})
        if(mrzStatus)mrzStatus.textContent=tr(`Паспорт считан: ${draft.citizenships.join('/')} · до ${formatExp(expYm)}. ФИО и номер не сохранены.`,`Passport read: ${draft.citizenships.join('/')} · until ${formatExp(expYm)}. The name and number were not saved.`)+(draft.citizenships.includes('RU')&&draft.ruPassportType==='unknown'?tr(' Укажите тип паспорта РФ (10 л. / 5 л.) ниже.',' Choose the Russian passport type (10-year / 5-year) below.'):'')
        if(manualFold&&draft.citizenships.includes('RU')&&draft.ruPassportType==='unknown')manualFold.open=true
      }
      renderChips()
      updateExpLabel()
      if(hasExp)setupWheels()
      updateSummary(draft)
      refresh()
    }
  }
  btn.onclick=()=>{
    const expStr=hasExp?`${selYear}-${String(selMonth).padStart(2,'0')}`:''
    const saved=saveDocsProfile({...draft,expiryMonth:expStr})
    draft=saved
    updateSummary(saved)
    notice(tr('Профиль документов сохранён локально.','Document profile saved on this device.'))
    refresh()
  }
  renderChips()
  updateExpLabel()
  if(hasExp)setupWheels()
  updateSummary(draft)
}
async function start(){
  setupDocsProfile()
  try{
    const [res,vRes]=await Promise.all([fetch('/catalog.json'),fetch('/visa-rules.json').catch(()=>null)])
    catalog=await res.json()
    if(vRes?.ok){try{setVisaRules(await vRes.json())}catch{}}
    if(canPublish&&!viewKey){
      const retry=()=>{if(!document.hidden)for(const row of rows)syncPublication(clientRow(row),catalog,rows.map(clientRow))}
      setInterval(retry,60000)
      window.addEventListener('online',retry)
      document.addEventListener('visibilitychange',retry)
      retry()
    }
    autoRefreshStatuses(true)
    if(!viewKey)loadFavtIfNeeded()
  }catch{notice(tr('Справочник недоступен. Время неизвестных аэропортов в UTC.','The directory is unavailable. Times at unknown airports are in UTC.'))}
  refresh()
}
function live(r){
  const parts=[statusLabel(r.status),r.departureTerminal&&tr('Терминал вылета ','Departure terminal ')+r.departureTerminal,r.checkIn&&tr('Регистрация ','Check-in ')+r.checkIn,
    r.gate&&tr('Гейт ','Gate ')+r.gate,r.baggage&&tr('Багаж ','Belt ')+r.baggage,r.model,r.registration&&tr('Борт ','Aircraft ')+r.registration]
  for(const [event,code,title] of [[r.dep,r.from,tr('Вылет','Departure')],[r.arr,r.to,tr('Прилёт','Arrival')]]){
    if(event)parts.push(title+(r[event===r.dep?'depSource':'arrSource']?' · '+r[event===r.dep?'depSource':'arrSource']:'')+(event.actual?tr(' факт ',' actual '):tr(' прогноз ',' estimated '))+local(event.time,code).split('\n')[0])
  }
  parts.push((r.source||'OAG')+' · '+(r.imported?tr('импорт ','imported '):tr('получено ','received '))+format(r.updated)+' · '+zone)
  return parts.filter(Boolean).join(' · ')
}
const wxPending=new Set()
const photoTried=new Set()
const forecastCache=new Map()
function queueAircraftPhoto(row){
  if(row.photo)return
  const targetId=row.id
  const key=(normalizeReg(row.registration)||'')+'|'+(normalizeHex(row.manualModeS||row.hex)||'')
  if(key==='|'||photoTried.has(key))return
  photoTried.add(key)
  fetchAircraftPhoto({registration:row.registration,hex:row.manualModeS||row.hex}).then(pic=>{
    if(!pic)return
    const patched=applyAsyncFlightPatch(rows,targetId,live=>({...live,...pic}))
    if(patched.found)save(patched.rows,{requestPermission:false})
  }).catch(()=>{})
}
async function findInSky(row){
  const targetId=row?.id
  notice(uiFormat(tr('Ищу %1$s в небе (adsb.lol)…','Looking for %1$s in the sky (adsb.lol)…'),row.number))
  const identity=skyIdentity(row)
  const findLive=()=>targetId?rows.find(r=>r.id===targetId):rows.find(r=>skyIdentity(r)===identity)
  let {position,error}=await locateAircraft(row,fetch,Date.now(),port(row.from))
  row=findLive()
  if(row&&!position&&!['network','quota'].includes(error)&&!row.manualModeS&&!row.manualCallsign&&
      !row.hex&&!row.aircraftModeS&&row.registration&&active('skylink')&&client.has('skylink')&&!hasActiveStream(row)){
    const registry=await client.run('skylink',{reg:row.registration})
    row=findLive()
    if(row&&registry.data?.hex){
      const located=await locateAircraft({...row,manualModeS:registry.data.hex},fetch,Date.now(),port(row.from))
      row=findLive()
      position=located.position
      error=located.error
    }
  }
  if(!row)return
  if(!position){
    const at=Date.now()
    const hint=()=>error==='quota'?tr('Лимит запросов исчерпан. Повторим позже.','Request limit reached. We’ll retry later.'):error==='network'?tr('Ошибка сети при опросе adsb.lol. Повторите позже.','Network error while querying adsb.lol. Try again later.'):tr('Сигнала в небе пока нет. Задайте ICAO24 или позывной через «Борт / ICAO».','No signal in the sky yet. Set the ICAO24 or callsign under Aircraft / ICAO.')
    checksByFlight.set(checkKey(row),()=>'ADS-B · '+format(at)+' · '+hint())
    render();notice(hint());return
  }
  const cur=curatedAircraftInfo(position.registration||row.registration)
  const firstFlight=row.firstFlight||cur?.firstFlight||undefined
  const year=row.year||position.year||(cur?.year?String(cur.year):undefined)
  const next={
    ...applySkyPosition(row,position),
    model:row.model||position.model||cur?.model,
    year,
    firstFlight,
    age:formatAircraftAge(firstFlight||year)||row.age,
  }
  const foundAt=Date.now()
  const srcLabel=()=>(position.source||'adsb.lol').replace('район приёмника',tr('район приёмника','receiver area'))+(position.approx?tr(' (без GPS)',' (no GPS)'):'')
  checksByFlight.set(checkKey(row),()=>srcLabel()+' · '+format(foundAt)+' · '+[position.hex?.toUpperCase(),position.callsign].filter(Boolean).join(' · '))
  const patched=applyAsyncFlightPatch(rows,row.id,()=>next)
  if(patched.found)save(patched.rows)
  notice(tr('Борт найден','Aircraft found')+(position.approx?tr(' (район приёмника, без GPS)',' (receiver area, no GPS)'):'')+': '+[next.registration,next.model,next.altitudeM!=null?next.altitudeM+tr(' м',' m'):null].filter(Boolean).join(' · '))
  queueAircraftPhoto(next)
}
function openSkyOverride(row){
  const targetId=row?.id
  const dlg=$('#skyOverride'),form=$('#skyOverrideForm'),msg=$('#skyOverrideMsg')
  if(!dlg||!form)return
  msg.textContent=''
  form.elements.manualModeS.value=row.manualModeS||''
  form.elements.manualCallsign.value=row.manualCallsign||''
  form.elements.registration.value=row.registration||''
  form.elements.firstFlight.value=row.firstFlight||row.year||''
  $('#closeSkyOverride').onclick=()=>dlg.close()
  $('#clearSkyOverride').onclick=()=>{
    const patched=applyAsyncFlightPatch(rows,targetId,live=>({...live,manualModeS:undefined,manualCallsign:undefined}))
    if(patched.found)save(patched.rows)
    dlg.close();notice(tr('Ручное переопределение сброшено.','Manual override cleared.'))
  }
  form.onsubmit=async e=>{
    e.preventDefault()
    const rawHex=form.elements.manualModeS.value.trim()
    const manualModeS=rawHex?normalizeHex(rawHex):undefined
    if(rawHex&&!manualModeS){msg.textContent=tr('ICAO24 должен содержать ровно 6 шестнадцатеричных символов.','ICAO24 must be exactly 6 hexadecimal characters.');return}
    const manualCallsign=normalizeCallsign(form.elements.manualCallsign.value)||undefined
    const registration=form.elements.registration.value.trim().toUpperCase()||undefined
    const rawDate=form.elements.firstFlight.value.trim()
    if(rawDate&&!/^(?:\d{4}|\d{4}-\d{2}-\d{2})$/.test(rawDate)){msg.textContent=tr('Введите год (2014) или дату (2014-05-01).','Enter a year (2014) or a date (2014-05-01).');return}
    const isFull=/^\d{4}-\d{2}-\d{2}$/.test(rawDate)
    const patched=applyAsyncFlightPatch(rows,targetId,live=>({
      ...live,
      manualModeS,
      manualCallsign,
      registration,
      firstFlight:isFull?rawDate:live.firstFlight,
      year:rawDate&&!isFull?rawDate:live.year,
      age:rawDate?formatAircraftAge(rawDate):live.age,
    }))
    if(patched.found)save(patched.rows)
    dlg.close()
    if(patched.row)await findInSky(patched.row)
  }
  dlg.showModal()
}
function openAirportInfo(code){
  if(!favtState.loaded&&!viewKey&&isRuAirportCode(code))loadFavtIfNeeded()
  openRichAirportDialog({
    code,
    catalog,
    lang:getWebLang(),
    favtNotice:favtState.byAirport?.[code]||null,
    onOpenBoard:openInlineBoard,
    onInsights:insightPanel,
  })
}
// Stored and published in Russian. weatherLabel() translates it for display.
function wmoWeather(code){
  const [glyph,ru]=wmoWeatherPair(code)
  return [glyph,ru]
}
function queueWeather(row){
  if(!feedOn('meteo'))return
  const need=[row.from,row.to].filter(code=>port(code)&&!wxPending.has(code)&&!(forecasts.get(code)?.until>Date.now()))
  if(!need.length)return
  for(const code of need)wxPending.add(code)
  Promise.allSettled(need.map(weather)).then(res=>{
    for(const code of need)wxPending.delete(code)
    if(res.some(r=>r.status==='fulfilled'))render()
  })
}
async function weather(code){
  if(forecasts.get(code)?.until>Date.now())return
  const [,,,latitude,longitude]=port(code)
  const params=new URLSearchParams({latitude,longitude,hourly:'temperature_2m,precipitation_probability,wind_speed_10m',current:'temperature_2m,wind_speed_10m,weather_code',timeformat:'unixtime'})
  if(!trackRequest('meteo'))return
  const r=await fetch('https://api.open-meteo.com/v1/forecast?'+params,{signal:AbortSignal.timeout(10000)})
  if(!r.ok)return
  const {current:c,hourly}=await r.json()
  if([c.temperature_2m,c.wind_speed_10m,c.time].every(Number.isFinite)){
    const [glyph,desc]=wmoWeather(c.weather_code)
    const windMs=Math.round(c.wind_speed_10m/3.6)
    const chip=[glyph,Math.round(c.temperature_2m)+' °C',desc,windMs+' м/с'].filter(Boolean).join(' ')
    const isRain=Number.isFinite(c.weather_code)&&((c.weather_code>=51&&c.weather_code<=67)||(c.weather_code>=80&&c.weather_code<=82)||c.weather_code>=95)
    forecasts.set(code,{hourly,temp:c.temperature_2m,windMs,rain:isRain,at:c.time*1000,until:Date.now()+900000,text:code+' '+chip})
  }
}
function buildClientConcierge(row){
  const out={}
  const now=Date.now()
  const a=port(row.from),b=port(row.to),srcTz=tz(row.from),dstTz=tz(row.to)
  const dep=row.dep?.time??row.departure,arr=row.arr?.time??row.arrival
  const depDate=row.departure?wall(row.departure,srcTz).slice(0,10):''
  const fParams=row.number&&depDate?{number:row.number,from:row.from,to:row.to,date:depDate}:null
  const svc=fParams?client.peekInsight('service',fParams):null
  const punct=fParams?client.peekInsight('punctual',fParams):null
  const ops=row.from?client.peekInsight('operations',{station:row.from}):null
  if(typeof svc?.wifi==='boolean')out.wifi=svc.wifi
  if(typeof svc?.meal==='boolean')out.meal=svc.meal
  if(Number.isFinite(punct?.rate))out.onTimePct=Math.round(punct.rate)
  if(Number.isFinite(punct?.delay))out.avgDelayMin=Math.round(punct.delay)
  if(Number.isFinite(ops?.rate))out.airportOnTimePct=Math.round(ops.rate)
  if(Number.isFinite(ops?.cancel))out.airportCancelled=Math.round(ops.cancel)
  const hex=normalizeHex(row.hex||row.aircraftModeS)
  const reg=normalizeReg(row.registration)
  const departed=Boolean(row.dep?.actual||row.airborne)
  if(!departed&&(hex||reg)&&Number.isFinite(row.departure)){
    const inbound=rows.find(other=>{
      if(other===row||other.to!==row.from)return false
      const oArr=other.arr?.time??other.arrival
      const gap=row.departure-oArr
      if(!(gap>=-1800000&&gap<=86400000))return false
      const oHex=normalizeHex(other.hex||other.aircraftModeS),oReg=normalizeReg(other.registration)
      return (hex&&oHex===hex)||(reg&&oReg===reg)
    })
    if(inbound?.number){
      out.inboundNumber=inbound.number
      if(inbound.from)out.inboundFrom=inbound.from
      const oArr=inbound.arr?.time??inbound.arrival
      if(Number.isFinite(oArr)&&Number.isFinite(inbound.arrival)&&oArr!==inbound.arrival){
        const dMin=Math.round((oArr-inbound.arrival)/60000)
        if(dMin>=-120&&dMin<=1440&&dMin!==0)out.inboundDelayMin=dMin
      }
    }
  }
  const landed=Boolean(row.arr?.actual||/прибыл|приземлился|arrived|landed/i.test(row.status||''))
  if(!landed&&active('weather')){
    const arrWx=forecasts.get(row.to),depWx=forecasts.get(row.from)
    if(arrWx?.until>now){
      const base=depWx?.until>now?depWx.temp:null
      const idx=Array.isArray(arrWx.hourly?.time)&&Number.isFinite(arr)?arrWx.hourly.time.indexOf(Math.round(arr/3600000)*3600):-1
      const outlookTemp=idx>=0?arrWx.hourly.temperature_2m?.[idx]:undefined
      const hasOutlook=Number.isFinite(outlookTemp)
      // Use arrival-time forecast exclusively when available; fall back to current airport weather only if absent (Android parity).
      const temp=hasOutlook?outlookTemp:arrWx.temp
      const hasRain=hasOutlook?arrWx.hourly.precipitation_probability?.[idx]>=40:Boolean(arrWx.rain)
      const windMs=hasOutlook?Math.round((arrWx.hourly.wind_speed_10m?.[idx]||0)/3.6):(arrWx.windMs||0)
      if(Number.isFinite(temp)){
        const tip=hasRain&&temp>1?'rain':
          temp<=5||(Number.isFinite(base)&&temp<=base-8)?'warm_layer':
          windMs>=10?'wind':
          Number.isFinite(base)&&temp>=base+8?'lighter':null
        if(tip)out.arrivalTip=tip
      }
    }
  }
  if(a?.[2]&&b?.[2]&&Number.isFinite(arr)){
    const shift=Math.round((Date.parse(wall(arr,dstTz)+'Z')-Date.parse(wall(arr,srcTz)+'Z'))/60000)
    if(Math.abs(shift)>=180)out.tzShiftMin=shift
  }
  return Object.keys(out).length?out:undefined
}
function clientRow(row){
  const report=code=>{
    const cached=forecasts.get(code)
    if(active('weather')&&cached?.until>Date.now())return cached.text.slice(code.length+1)
  }
  return {...row,originWeather:report(row.from),destinationWeather:report(row.to),
    originWeatherAt:report(row.from)?forecasts.get(row.from).at:undefined,
    destinationWeatherAt:report(row.to)?forecasts.get(row.to).at:undefined,
    concierge:buildClientConcierge(row)}
}
function weatherText(row){
  const arr=forecasts.get(row.to), dep=forecasts.get(row.from), now=Date.now()
  const parts=[]
  if(arr?.until>now)parts.push(tr('Прилёт · ','Arrival · ')+weatherLabel(arr.text))
  if(dep?.until>now)parts.push(tr('Вылет · ','Departure · ')+weatherLabel(dep.text))
  return parts.length?parts.join('  |  '):''
}
async function guest(row){
  if(!confirm(tr('В ссылке будут номер, маршрут, время и терминал. Сайт показывает копию сутки. Данные можно прочитать из ссылки и позже, отозвать её нельзя. Продолжить?','The link will contain the number, route, times and terminal. The site shows the copy for 24 hours. The data can still be read from the link later, and the link cannot be revoked. Continue?')))return
  const url=publicAppUrl('/#snapshot='+encodeURIComponent(btoa(JSON.stringify({...flight(row),updated:Date.now()}))))
  if(isNativeIos()&&canNativeShare()){
    const shared=await iosShare({title:'SkyObs',url})
    if(shared)return
  }
  return navigator.clipboard?.writeText(url).then(()=>notice(tr('Ссылка для встречи скопирована.','Pickup link copied.'))).catch(()=>prompt(tr('Скопируйте ссылку','Copy the link'),url))||prompt(tr('Скопируйте ссылку','Copy the link'),url)
}
const finder=$('#finder'),file=$('#file'),selectProvider=$('#findProvider')
const client=createPersonalClient()
const active=k=>k==='visa'?visaAvailable()&&enabled.has(k):enabled.has(({rapid:'oag',adsb:'sky',variflight_mcp:'variflight'})[k]||k)
const supported=()=>['oag','rapid','skylink','variflight_mcp','variflight','yandex'].filter(active)
const routeName=k=>client.mode(k)==='gateway'?tr('через SkyObs','via SkyObs'):tr('напрямую','directly')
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
  $('#settings').hidden=!['oag','skylink','yandex','sky'].some(active)
  if(!active('weather')){forecasts.clear();expandedWeather.clear()}
  const docsFold=$('#docsProfileFold')
  if(docsFold){docsFold.hidden=!active('visa');if(!active('visa'))docsFold.open=false}
  clearResults()
  render()
  if($('#walletSection')&&!$('#walletSection').hidden)renderWallet()
}
const refreshVisa=setupBuilder(configure,!standalone,()=>client.has('oag')||client.has('rapid')||client.has('skylink'),canvas=>{
  if(port('CDG')&&port('HKG'))draw(canvas,localPort(catalog,'CDG',getWebLang()),localPort(catalog,'HKG',getWebLang()),catalog.lines,null,getWebLang())
})
// Navigation must exist even if a saved flight cannot be rendered.
setupSettingsHub()
function showAccess(k){
  const access=client.access(k),status=$('#findStatus')
  status.textContent=access==='missing'?tr('Нужен ключ ','Key needed: ')+providerLabels[k]:
    access==='unchecked'?tr('Ключ в сеансе · ещё не проверен · ','Key in session · not checked yet · ')+routeName(k):client.info(k)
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
    oag:tr('Номер рейса, маршрут или аэропорт. Для табло прилёта укажите только «Куда». До 10 участков.','Flight number, route or airport. For an arrivals board fill in only To. Up to 10 legs.'),
    rapid:tr('Укажите номер рейса и дату вылета. Один запрос расходует квоту RapidAPI.','Enter a flight number and departure date. Each request uses your RapidAPI quota.'),
    skylink:tr("Введите личный ключ Direct API, номер рейса и дату вылета.", "Enter your personal Direct API key, flight number and departure date."),
    variflight_mcp:tr('Укажите номер рейса и дату вылета (VariFlight MCP · c-gw.variflight.com).','Enter a flight number and departure date (VariFlight MCP · c-gw.variflight.com).'),
    variflight:tr('Укажите номер рейса и дату вылета (VariFlight API · ai.variflight.com · 1–2 ключа).','Enter a flight number and departure date (VariFlight API · ai.variflight.com · 1–2 keys).'),
    yandex:tr('Укажите один аэропорт. «Откуда» — вылеты, «Куда» — прилёты. Это расписание без подтверждения факта.','Enter one airport. From shows departures, To shows arrivals. This is a timetable without confirmed actual times.')
  })[k]
  if(!has)$('#result').textContent=tr('Подключите источник в «Мои API» или введите рейс вручную.','Connect a source in My APIs or enter the flight manually.')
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
$('#finderManualAdd').onclick=()=>{finder.close();edit(null)}
function results(items){
  if(!Array.isArray(items))return
  clearResults()
  const list=$('#options')
  list.replaceChildren()
  $('#result').textContent=items.length?tr('Выберите участок для сохранения.','Choose a leg to save.'):tr('Подходящих участков нет. Проверьте дату и формат Flight Instances v2.','No matching legs. Check the date and the Flight Instances v2 format.')
  for(const item of items){
    action(list,item.number+' · '+item.from+' → '+item.to+' · '+local(item.departure,item.from)+' · '+statusLabel(item.status),()=>{
      const existing=rows.find(r=>canonical(r.number)===canonical(item.number)&&r.departure===item.departure&&r.from===item.from&&r.to===item.to)
      if(existing?.grant?.expires>Date.now()){ $('#result').textContent=tr('Сначала отзовите ссылку.','Revoke the link first.');return }
      if(existing&&!confirm(tr('Заменить данные этого участка?','Replace the data of this leg?')))return
      if(save(existing?rows.map(r=>r===existing?mergeFacts(r,item):r):[...rows,item])){
        finder.close();notice(tr('Сохранено · ','Saved · ')+item.number)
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
  }catch{$('#options').replaceChildren();$('#result').textContent=tr('Нужен JSON с массивом data до 2 МБ.','A JSON file with a data array is needed, up to 2 MB.')}
  finally{file.value=''}
}
async function subscribe(row){
  const initData=window.Telegram?.WebApp?.initData
  if(standalone||!initData)return notice(tr('Для подписки откройте Mini App с подключённым сервером Telegram. На тестовой странице подписки отключены.','To subscribe, open the Mini App with a connected Telegram server. Subscriptions are off on the test page.'))
  if(!confirm(tr('Передать данные участка боту и получать изменения? Отключить все подписки можно командой /stop.','Send this leg to the bot and receive changes? You can turn off all subscriptions with /stop.')))return
  try{
    await api('subscribe',{initData,row:flight(row)})
    notice(tr('Подписка включена · /list и /stop в чате бота.','Subscription on · /list and /stop in the bot chat.'))
  }catch{notice(tr('Проверьте доступ к боту и OAG. Через пять минут после входа нужно заново открыть Mini App.','Check your access to the bot and OAG. The Mini App must be reopened five minutes after signing in.'))}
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
  if(input.from)input.from=resolvePortCode(input.from)
  if(input.to)input.to=resolvePortCode(input.to)
  clearResults()
  const rev=requestId
  const message=text=>{$('#result').textContent=text}
  if(k==='yandex'&&Boolean(input.from)===Boolean(input.to))return message(tr('Заполните ровно одно поле аэропорта.','Fill in exactly one airport field.'))
  const args=k==='yandex'?{station:input.from||input.to,date:input.date,event:input.to?'arrival':'departure'}:flightArgs(k,input)
  $('#submitSearch').disabled=true
  message(tr('Проверяю ','Checking ')+providerLabels[k]+' · '+routeName(k)+'…')
  try{
    const response=await client.run(k,args)
    if(rev!==requestId||!finder.open)return
    if(response.error)return message(explain(k,response,client.mode(k)))
    const data=response.data
    if(k==='yandex'){
      const node=$('#options')
      node.classList.add('board')
      node.textContent=boardText(data,args.station)
      message(input.to?tr('Прилёты по расписанию','Scheduled arrivals'):tr('Вылеты по расписанию','Scheduled departures'))
      attribution($('#boardCredit'),data.list.length?data:null)
    }else if(!data.rows.length){
      message((skyLinkFeedback(data.skyLinkIssue)+(data.skyLinkRoute?' · '+data.skyLinkRoute:''))||(data.count?tr('Ответ получен, совпадений по номеру и маршруту нет.','Response received, but nothing matches this number and route.'):tr('Ответ получен. На выбранную дату рейсы не найдены.','Response received. No flights found on this date.')))
    }else results(data.rows)
    if(response.cached)$('#result').textContent+=tr(' · из памяти вкладки',' · from this tab’s cache')
  }catch{if(rev===requestId)message(tr('Ошибка обработки ответа. Ничего не сохранено.','Could not process the response. Nothing was saved.'))}
  finally{
    $('#submitSearch').disabled=false
    if(finder.open&&selectProvider.value===k)showAccess(k)
  }
}
const statusTried=new Map(),statusBlocked=new Map(),conflictCrossChecked=new Map(),conflictCrossCheckIdx=new Map()
let statusRunning=false
const aeroLastAttempt=new Map()
const statusBlock=k=>{const b=statusBlocked.get(k);return b&&b.key===client.forDevice(k)&&b.until>Date.now()}
async function crossCheckStatusConflict(row,conflictingKey,at){
  const key=checkKey(row)
  const prevCheck=conflictCrossChecked.get(key)||0
  if(at-prevCheck<15*60000)return row
  conflictCrossChecked.set(key,at)
  let verified=row
  const date=wall(row.departure,tz(row.from)).slice(0,10)
  const alts=['oag','variflight_mcp','skylink','rapid'].filter(p=>p!==conflictingKey&&active(p)&&feedOn(p)&&client.has(p)&&!statusBlock(p)&&
    (p!=='skylink'||(!hasActiveStream(row)&&skyLinkAvailable()))&&
    (p!=='rapid'||aeroStatusDue(row,at,aeroLastAttempt.get(key))))
  // Limit each conflict cross-check cycle to AT MOST ONE alternative provider; rotate to the next provider on the next 15-min cycle.
  if(alts.length){
    const idx=(conflictCrossCheckIdx.get(key)||0)%alts.length
    conflictCrossCheckIdx.set(key,idx+1)
    const alt=alts[idx]
    if(alt==='rapid')aeroLastAttempt.set(key,at)
    const res=await client.run(alt,flightArgs(alt,{number:row.number,from:row.from,to:row.to,date}))
    if(res?.error){
      if([401,403,429].includes(res.status))statusBlocked.set(alt,{key:client.forDevice(alt),until:at+(res.status===429&&res.retry?res.retry*1000:3600000)})
    }else{
      const matchedAlt=matchFlightCandidate(verified,res.data?.rows||[],{localDateOf:(ms,code)=>wall(ms,tz(code)).slice(0,10)})
      if(matchedAlt)verified=mergeFacts(verified,{...matchedAlt,imported:false})
    }
  }
  checksByFlight.set(key,()=>providerLabels[conflictingKey]+tr(' · проверка ',' · checked ')+format(at)+' · '+tr('Конфликт источников — сохранён подтверждённый этап, выполнена перепроверка.','Source conflict — confirmed stage kept, cross-check completed.'))
  return verified
}
let lastHiddenAt=0, lastReturnPollAt=0
async function autoRefreshStatuses(returned=false,awayMs=null){
  const hasAutoSource=(enabled.has('skylink')&&client.has('skylink'))||(enabled.has('oag')&&(client.has('oag')||client.has('rapid')))||(enabled.has('variflight')&&client.has('variflight_mcp'))
  if(statusRunning||viewKey||document.hidden||navigator.onLine===false||!hasAutoSource)return
  const now=Date.now()
  const returnOpts=awayMs!=null?{awayMs,lastReturnedAt:lastReturnPollAt}:{lastReturnedAt:lastReturnPollAt}
  const effectiveReturned=Boolean(returned)&&(awayMs==null||shouldTreatAsAppReturn(awayMs,now,lastReturnPollAt))
  const due=rows.filter(r=>{
    if(r.demo)return false
    const gaps=flightDataGaps(r,now)
    const pause=statusPauseMs(r,now,effectiveReturned,returnOpts)
    const elapsed=now-Math.max(r.updated||0,statusTried.get(checkKey(r))||0)
    if(pause===null)return gaps.needsBaggage&&elapsed>=300000
    if(!gaps.needsScheduleOrStatus)return false
    return elapsed>=pause
  }).sort((a,b)=>a.departure-b.departure)
  if(!due.length)return
  statusRunning=true
  let dispatchedAny=false
  try{
    for(const initialCandidate of due){
      // B-05: Re-verify visibility, connectivity, live flight existence, provider & budget right before each request.
      if(document.hidden||viewKey||navigator.onLine===false)break
      const targetId=initialCandidate.id
      const candidate=rows.find(r=>r.id===targetId)
      if(!candidate||candidate.demo)continue
      const reqNow=Date.now()
      const pauseNow=statusPauseMs(candidate,reqNow,effectiveReturned,returnOpts)
      const gapsNow=flightDataGaps(candidate,reqNow)
      if(pauseNow===null&&!gapsNow.needsBaggage)continue
      const {number,from,to,departure,source}=candidate
      const key=checkKey(candidate)
      const preferred=source==='VariFlight MCP'?'variflight_mcp':'oag'
      const order=[preferred,'oag','rapid','variflight_mcp'].filter((x,i,a)=>a.indexOf(x)===i&&active(x)&&feedOn(x)&&client.has(x)&&!statusBlock(x)&&
        (x!=='rapid'||aeroStatusDue(candidate,reqNow,aeroLastAttempt.get(key)))&&
        (x!=='variflight_mcp'||vfMcpAvailable(reqNow)))
      const slot=skyLinkStage(candidate,reqNow)
      const attempt=slot&&'skylink/'+key+'/'+slot
      const record=attempt&&feedOn('skylink')&&active('skylink')&&!hasActiveStream(candidate)&&client.has('skylink')&&!statusBlock('skylink')&&skyLinkAvailable()&&
        !statusTried.has(attempt)&&await skyLinkAttempt(attempt,reqNow)
      if(record)order.unshift('skylink')
      else if(pauseNow===null&&!gapsNow.needsBaggage)continue
      const k=order[0]
      if(!k)continue
      const liveCheck=canExecutePollRequest({
        hidden:document.hidden||Boolean(viewKey),
        online:navigator.onLine!==false,
        flight:rows.find(r=>r.id===targetId),
        providerActive:active(k),
        providerEnabled:feedOn(k),
        hasKey:client.has(k),
        blocked:statusBlock(k),
        budgetOk:k==='skylink'?skyLinkAvailable():k==='variflight_mcp'?vfMcpAvailable():true,
      })
      if(!liveCheck.ok){
        if(liveCheck.reason==='hidden'||liveCheck.reason==='offline')break
        continue
      }
      // B-07: Deduplicate identical flight+provider requests across simultaneously open tabs.
      const slotCooldown=Math.min(pauseNow||300000,120000)
      const acquired=await tabCoordinator.tryAcquirePollSlot(`status:${targetId}:${k}`,slotCooldown,Date.now())
      if(!acquired)continue
      const reqDate=candidate.localDate||wall(departure,tz(from)).slice(0,10)
      dispatchedAny=true
      const data=await client.run(k,flightArgs(k,{number,from,to,date:reqDate}))
      // The client allows five requests a minute. The rest of the list waits for the next pass.
      if(data.error==='local_limit'||data.error==='skylink_budget')continue
      if(k==='rapid')aeroLastAttempt.set(key,Date.now())
      if(k==='skylink'){record();statusTried.set(attempt,Date.now())}
      const at=Date.now()
      statusTried.set(key,at)
      if(data.error){
        const mode=client.mode(k)
        checksByFlight.set(key,()=>providerLabels[k]+tr(' · попытка ',' · attempt ')+format(at)+' · '+(data.status?'HTTP '+data.status:explain(k,data,mode)))
        // A rejected key or a spent quota will not recover in a minute. A new key is tried at once.
        if([401,403,429].includes(data.status))statusBlocked.set(k,{key:client.forDevice(k),until:at+(data.status===429&&data.retry?data.retry*1000:3600000)})
        continue
      }
      // The list may have changed during the request, for example by a new aircraft position or user deletion.
      const row=rows.find(r=>r.id===targetId)
      if(!row)continue
      const match=matchFlightCandidate(row,data.data?.rows||[],{localDateOf:(ms,code)=>wall(ms,tz(code)).slice(0,10)})
      if(!match)continue
      let merged=mergeFacts(row,{...match,imported:false})
      if(merged.statusConflict&&merged.statusConflict.at!==row.statusConflict?.at&&!document.hidden&&navigator.onLine!==false){
        merged=await crossCheckStatusConflict(merged,k,at)
      }
      const patched=applyAsyncFlightPatch(rows,targetId,live=>{
        let next=merged
        if(live!==row){
          next=mergeFacts(live,{...match,imported:false})
          if(merged.statusConflict)next.statusConflict=merged.statusConflict
        }
        const changes=[]
        for(const [field,oldVal,newVal] of [
          ['status',live.status,next.status],
          ['gate',live.gate,next.gate],
          ['departureTerminal',live.departureTerminal,next.departureTerminal],
          ['arrivalTerminal',live.terminal,next.terminal],
          ['depEstimate',live.dep?.time,next.dep?.time],
          ['arrEstimate',live.arr?.time,next.arr?.time],
        ]){if(oldVal&&newVal&&oldVal!==newVal)changes.push({at,field,from:oldVal,to:newVal})}
        if(changes.length)next.history=[...changes,...(Array.isArray(live.history)?live.history:[])].slice(0,20)
        return next
      })
      if(patched.found&&!save(patched.rows,{requestPermission:false}))break
    }
    if(effectiveReturned&&dispatchedAny)lastReturnPollAt=Date.now()
  }finally{statusRunning=false}
  render()
}
async function update(rowOrId){
  const initial=typeof rowOrId==='string'?rows.find(r=>r.id===rowOrId):rowOrId
  if(!initial)return
  const targetId=initial.id
  const {number,from,to}=initial
  const preferred=initial.source==='AeroDataBox'?'rapid':initial.source==='VariFlight MCP'?'variflight_mcp':initial.source==='VariFlight'?'variflight':'oag'
  const order=['variflight_mcp','skylink',preferred,'oag','rapid','variflight'].filter((x,i,a)=>a.indexOf(x)===i&&active(x))
  const ready=order.filter(p=>feedOn(p)&&client.has(p)&&(p!=='skylink'||!hasActiveStream(initial)))
  if(!ready.length){sources.open(order[0]||'oag');return}
  let used=ready[0],lastErr=null,item=null,fromCache=false
  const localDateOf=(ms,code)=>wall(ms,tz(code)).slice(0,10)
  const reqDate=initial.localDate||localDateOf(initial.departure,from)
  for(const k of ready){
    used=k
    const data=await client.run(k,flightArgs(k,{number,from,to,date:reqDate}))
    if(data.error){lastErr={k,data,mode:client.mode(k)};continue}
    const liveCheck=(targetId?rows.find(r=>r.id===targetId):null)||initial
    const matched=matchFlightCandidate(liveCheck,data.data?.rows||[],{localDateOf})
    if(matched){item=matched;fromCache=Boolean(data.cached);break}
    lastErr={k,nomatch:true}
  }
  const liveBeforeMerge=targetId?rows.find(r=>r.id===targetId):rows.find(r=>r===initial)
  // Never resurrect a flight that the user deleted while the request was in flight.
  if(!liveBeforeMerge)return
  function checked(reason){
    const at=Date.now()
    checksByFlight.set(checkKey(liveBeforeMerge),()=>providerLabels[used]+tr(' · проверка ',' · checked ')+format(at)+' · '+reason())
    render()
    notice(reason())
  }
  if(!item){
    if(lastErr?.data)return checked(()=>explain(lastErr.k,lastErr.data,lastErr.mode))
    return checked(()=>tr('Нет однозначного совпадения. Выберите участок через поиск.','No single match. Choose the leg through search.'))
  }
  let merged=mergeFacts(liveBeforeMerge,{...item,imported:false,timeUnknown:false,arrivalUnknown:false,scheduleConfirmed:true})
  const conflictTriggered=Boolean(merged.statusConflict&&merged.statusConflict.at!==liveBeforeMerge.statusConflict?.at)
  if(conflictTriggered){
    merged=await crossCheckStatusConflict(merged,used,Date.now())
  }
  let resolvedHex=null
  if(used!=='skylink'&&!hasActiveStream(liveBeforeMerge)&&active('skylink')&&client.has('skylink')&&enabled.has('sky')&&
      !merged.manualModeS&&!merged.hex&&merged.registration&&!/отмен|изменён маршрут|приземлился/i.test(merged.status||'')){
    const registry=await client.run('skylink',{reg:merged.registration})
    if(registry.data?.hex)resolvedHex=registry.data.hex
  }
  const at=Date.now()
  const patched=applyAsyncFlightPatch(rows,liveBeforeMerge.id,live=>{
    // Re-apply against the latest live row so concurrent telemetry/edits made during await are never lost.
    let finalRow=live===liveBeforeMerge?{...merged}:mergeFacts(live,{...item,imported:false,timeUnknown:false,arrivalUnknown:false,scheduleConfirmed:true})
    if(merged.statusConflict)finalRow.statusConflict=merged.statusConflict
    if(resolvedHex&&!finalRow.hex&&!finalRow.manualModeS)finalRow.hex=resolvedHex
    // Keep newer ADS-B telemetry if a radar tick landed while status refresh was in flight.
    if(Number(live.signal||0)>Number(finalRow.signal||0)){
      for(const k of ['signal','lat','lon','heading','altitudeM','speedKmh','onGround','airborne','approx','skySource','hex','trackedHex','callsign']){
        if(live[k]!=null)finalRow[k]=live[k]
      }
    }
    const changes=[]
    for(const [field,oldVal,newVal] of [
      ['status',live.status,finalRow.status],
      ['gate',live.gate,finalRow.gate],
      ['departureTerminal',live.departureTerminal,finalRow.departureTerminal],
      ['arrivalTerminal',live.terminal,finalRow.terminal],
      ['depEstimate',live.dep?.time,finalRow.dep?.time],
      ['arrEstimate',live.arr?.time,finalRow.arr?.time],
    ]){
      if(oldVal&&newVal&&oldVal!==newVal)changes.push({at,field,from:oldVal,to:newVal})
    }
    if(changes.length)finalRow.history=[...changes,...(Array.isArray(live.history)?live.history:[])].slice(0,20)
    return finalRow
  })
  if(!patched.found)return
  if(save(patched.rows)){
    if(conflictTriggered){
      render()
      notice(tr('Подтверждённый этап рейса сохранён — более ранний статус другого источника не откатывает рейс и запускает перепроверку.','Confirmed flight stage kept — an earlier status from another source won’t roll the flight back and triggers a cross-check.'))
    }else checked(()=>(fromCache?tr('Из памяти · ','From cache · '):tr('Обновлено · ','Updated · '))+number+' · '+providerLabels[used])
  }
}
const relabelJournal=viewKey?null:setupJournal(()=>catalog,()=>rows,save,zone)

const PILOT_AIRPORTS=['SVO','DME','VKO','LED','AER','KZN','SVX','OVB','IST','DXB','JFK','LHR','CDG']
const QUICK_SEARCH_PORTS=['SVO','LED','AER','DME','VKO','KZN','SVX','OVB','IST','DXB']
const FAV_AIRPORTS_STORE=STORAGE_KEYS.FAV_AIRPORTS
let favAirports=new Set()
try{const a=JSON.parse(localStorage.getItem(FAV_AIRPORTS_STORE)||'[]');if(Array.isArray(a))favAirports=new Set(a.filter(x=>typeof x==='string'))}catch{}
function saveFavAirports(){writeLocalItem(FAV_AIRPORTS_STORE,JSON.stringify([...favAirports]))}
let currentTab='flights',inlineSearchMode='number',inlineReqId=0

const pageTitle=tab=>'SkyObs · '+tKey('nav.'+tab)
function switchTab(tab){
  if(viewKey)return
  if(currentTab!==tab)iosHaptic('light')
  currentTab=tab
  document.body.dataset.tab=tab
  for(const btn of document.querySelectorAll('#mainTabs [data-tab-btn]')){
    btn.setAttribute('aria-pressed',String(btn.dataset.tabBtn===tab))
  }
  const journal=$('#journal')
  if(tab!=='stats'&&journal&&!journal.hidden){journal.hidden=true;document.body.classList.remove('statsOpen')}
  document.title=pageTitle(tab)
  window.scrollTo(0,0)
  if(tab==='boards'){renderBoards();loadFavtIfNeeded()}
  if(tab==='flights')render()
  if(tab==='wallet')renderWallet()
  if(tab==='search')renderInlineSearchState()
}
window.skyobsTabSync=tab=>{
  currentTab=tab
  document.body.dataset.tab=tab
  for(const btn of document.querySelectorAll('#mainTabs [data-tab-btn]')){
    btn.setAttribute('aria-pressed',String(btn.dataset.tabBtn===tab))
  }
  document.title=pageTitle(tab)
}
if(!viewKey){
  const tabs=$('#mainTabs')
  if(tabs&&typeof ResizeObserver!=='undefined'){
    new ResizeObserver(()=>{
      document.documentElement.style.setProperty('--tabs-height',tabs.offsetHeight+'px')
    }).observe(tabs)
  }
  for(const btn of document.querySelectorAll('#mainTabs [data-tab-btn]')){
    if(btn.id==='flightPage'||btn.id==='stats')continue
    btn.onclick=()=>switchTab(btn.dataset.tabBtn)
  }
  $('#flightPage')?.addEventListener('click',()=>switchTab('flights'))
}

function openPassViewer(pass){
  const dlg=$('#passViewer'),body=$('#passViewerBody')
  if(!dlg||!body||!pass)return
  $('#passViewerTitle').textContent=pass.number+' · '+(pass.from||'—')+' → '+(pass.to||'—')
  body.replaceChildren()
  const card=document.createElement('div')
  card.className='scannerCard'
  const route=document.createElement('div')
  route.className='scannerRoute'
  const f=document.createElement('b');f.textContent=pass.from||'—'
  const arr=document.createElement('span');arr.textContent='✈︎'
  const t=document.createElement('b');t.textContent=pass.to||'—'
  route.append(f,arr,t)
  card.append(route)
  const grid=document.createElement('div')
  grid.className='scannerGrid'
  for(const [lbl,lblEn,val] of [
    ['Рейс','Flight',pass.number||'—'],
    ['Дата','Date',pass.date?calendarDate(pass.date):'—'],
    ['Место','Seat',pass.seat||'—'],
    ['Выход','Gate',pass.gate||'—'],
    ['Посадка','Boarding',pass.boarding||'—'],
    ['Терминал','Terminal',pass.terminal||'—'],
    ['PNR','PNR',pass.pnr||'—'],
    ['Группа','Group',pass.boardingGroup||'—'],
  ]){
    if(val==='—'&&(lbl==='Группа'||lbl==='Терминал'))continue
    const cell=document.createElement('div')
    const sm=document.createElement('small');sm.textContent=tr(lbl,lblEn)
    const st=document.createElement('strong');st.textContent=val
    cell.append(sm,st)
    grid.append(cell)
  }
  card.append(grid)
  if(pass.passenger){
    const pax=document.createElement('p')
    pax.className='scannerPax'
    pax.textContent=passengerLabel(pass.passenger)
    card.append(pax)
  }
  if(pass.raw){
    const qrBox=document.createElement('div')
    qrBox.className='scannerQrBox'
    const fmtBar=document.createElement('div')
    fmtBar.className='passSegBar'
    fmtBar.style.justifyContent='center'
    let mode=codeFormat(pass.displayFormat||pass.barcodeFormat)
    const chips=[['qr','QR'],['pdf417','PDF417'],['aztec','Aztec']].map(([id,text])=>{
      const chip=document.createElement('button')
      chip.type='button';chip.textContent=text
      chip.onclick=()=>{
        mode=id
        paintCode()
        // The chosen code is remembered for this pass, as in the Android app.
        const list=loadPasses()
        if(list.some(p=>p.id===pass.id)&&savePasses(list.map(p=>p.id===pass.id?{...p,displayFormat:id}:p))&&currentTab==='wallet')renderWallet()
      }
      fmtBar.append(chip)
      return [id,chip]
    })
    const paintCode=async()=>{
      for(const [id,chip] of chips)chip.className=id===mode?'segChip active':'segChip'
      const wanted=mode
      const res=await renderCodeWithStatus(pass.raw,wanted,wanted==='pdf417'?280:250,{encoding:pass.messageEncoding||pass.pkPassEncoding||''})
      if(wanted!==mode)return
      const curLang=getWebLang()
      const nodes=[]
      if(res.svg)nodes.push(res.svg)
      const noteText=codeRenderNotice(res,curLang)
      if(noteText){
        const note=document.createElement('small')
        note.className='passCodeStatusNote muted'
        note.setAttribute('role','status')
        note.textContent=noteText
        nodes.push(note)
      }
      if(res.actualFormat){
        const mismatch=formatMismatchNotice(res.actualFormat,pass.barcodeFormat||res.actualFormat,curLang)
        if(mismatch){
          const warn=document.createElement('small')
          warn.className='passCodeStatusNote muted'
          warn.setAttribute('role','status')
          warn.textContent=mismatch
          nodes.push(warn)
        }
      }
      if(res.unsupported&&res.availableAlternatives?.length){
        const altRow=document.createElement('div')
        altRow.className='passAltFormatRow'
        for(const alt of res.availableAlternatives){
          const btn=document.createElement('button')
          btn.type='button'
          btn.className='segChip'
          btn.textContent=uiFormat(tr('Попробовать %1$s','Try %1$s',curLang),codeFormatLabel(alt))
          btn.onclick=()=>{
            mode=alt
            paintCode()
            const list=loadPasses()
            if(list.some(p=>p.id===pass.id)&&savePasses(list.map(p=>p.id===pass.id?{...p,displayFormat:alt}:p))&&currentTab==='wallet')renderWallet()
          }
          altRow.append(btn)
        }
        nodes.push(altRow)
      }
      qrBox.replaceChildren(...nodes)
      if(res.unsupported)appendOriginalPayloadControl(qrBox,pass.raw,curLang)
    }
    card.append(qrBox,fmtBar)
    paintCode()
  }
  body.append(card)
  $('#closePassViewer').onclick=()=>dlg.close()
  dlg.showModal()
}
function ensureFlightsForPass(pass){
  if(!pass||viewKey)return
  const segs=Array.isArray(pass.segments)&&pass.segments.length?pass.segments:[pass]
  const added=[]
  let nextRows=[...rows]
  for(const s of segs){
    const num=canonical(s.number||'')
    const from=(s.from||'').toUpperCase()
    const to=(s.to||'').toUpperCase()
    const dateIso=s.date||''
    if(!num||!/^[A-Z]{3}$/.test(from)||!/^[A-Z]{3}$/.test(to)||!/^\d{4}-\d{2}-\d{2}$/.test(dateIso))continue
    const fromTz=tz(from),toTz=tz(to)
    const exists=nextRows.some(r=>canonical(r.number)===num&&r.from===from&&r.to===to&&(r.localDate||wall(r.departure,fromTz).slice(0,10))===dateIso)
    if(exists)continue
    const row=buildPassFlightRow(s,{fromTz,toTz,canonicalFn:canonical,flightFn:flight})
    if(!row)continue
    nextRows.push(row)
    added.push(row)
  }
  if(added.length){
    const startIdx=nextRows.length-added.length
    const identified=identifyLegs(nextRows)
    const savedAdded=identified.slice(startIdx)
    if(!save(identified))return
    const missingTime=savedAdded.some(r=>r.timeUnknown)
    notice(missingTime
      ? tr('Добавлено в «Рейсы». Впишите время вылета из билета: ','Added to Flights. Enter departure time from your ticket: ')+savedAdded.map(r=>r.number).join(', ')
      : tr('Автоматически добавлено в «Рейсы»: ','Added to Flights automatically: ')+savedAdded.map(r=>r.number).join(', '))
    if(client.has('oag')||client.has('rapid')||(active('skylink')&&client.has('skylink'))||(active('variflight_mcp')&&client.has('variflight_mcp'))){
      for(const r of savedAdded)update(r.id).catch(()=>{})
    }
  }
}
function renderWallet(){
  renderWalletView($('#walletSection'),{
    getCatalog:()=>catalog,
    getRows:()=>rows,
    getFavtState:()=>favtState,
    getWeatherText:weatherText,
    onNotice:notice,
    visaEnabled:active('visa'),
    onOpenPassViewer:openPassViewer,
    onPassAdded:ensureFlightsForPass,
    onTrackPass:ensureFlightsForPass,
    onOpenFlight:()=>switchTab('flights'),
  })
}

async function loadFavtIfNeeded(force=false){
  if(favtLoading||viewKey||navigator.onLine===false)return
  if(!force&&currentTab!=='flights'&&currentTab!=='boards')return
  if(!force&&favtState.loaded&&Date.now()-favtState.fetchedAt<300000)return
  favtLoading=true
  try{
    const res=await fetch('/api/v1/favt',{cache:'no-store',signal:AbortSignal.timeout(10000)})
    if(res.ok){
      const data=await res.json()
      if(!data.ok)favtState={...favtState,ok:false,loaded:true}
      else favtState={ok:Boolean(data.ok),fetchedAt:data.fetchedAt||Date.now(),posts:Array.isArray(data.posts)?data.posts:[],byAirport:data.byAirport||{},loaded:true}
    }else favtState={...favtState,ok:false,loaded:true}
  }catch{favtState={...favtState,ok:false,loaded:true}}
  finally{favtLoading=false;if(currentTab==='boards')renderBoards();else if(!viewKey)refresh()}
}

function renderBoards(){
  const grid=$('#boardsGrid'),favtCard=$('#favtFeedCard'),favtList=$('#favtList'),favtSum=$('#favtSummary')
  if(!grid||!favtCard||!favtList||!favtSum)return
  const posts=favtState.posts||[]
  const restrictedCount=Object.values(favtState.byAirport||{}).filter(x=>x.state==='restricted'||x.state==='approval').length
  favtCard.classList.toggle('hasRestricted',restrictedCount>0)
  if(!favtState.loaded)favtSum.textContent=tr('Росавиация (@favt_info) · загрузка…','Rosaviatsia (@favt_info) · loading…')
  else if(!favtState.ok)favtSum.textContent=tr('Росавиация (@favt_info) · сводка временно недоступна','Rosaviatsia (@favt_info) · the summary is temporarily unavailable')
  else{
    const ageMs=favtState.fetchedAt?Math.max(0,Date.now()-favtState.fetchedAt):null
    const ageMin=ageMs==null?null:Math.floor(ageMs/60000)
    const freshTxt=ageMin==null?'':updatedAgo(ageMin)
    const staleWarn=ageMs!=null&&ageMs>1800000?tr(' (устарело)',' (out of date)'):''
    favtSum.textContent=tr('Росавиация (@favt_info) · ','Rosaviatsia (@favt_info) · ')+(restrictedCount?uiFormat(tr('ограничения: %1$s аэроп.','airports with restrictions: %1$s'),restrictedCount):tr('ограничений не найдено','no restrictions found'))+tr(' · сообщений: ',' · messages: ')+posts.length+(freshTxt?' · '+freshTxt+staleWarn:'')
  }
  favtList.replaceChildren()
  if(favtState.ok&&posts.length){
    for(const p of posts.slice(0,8)){
      const div=document.createElement('div')
      div.className='favtItem'+(p.state==='restricted'?' restricted':p.state==='approval'?' approval':p.state==='lifted'?' lifted':'')
      div.translate=false // the channel's own words
      div.textContent=p.text
      const sm=document.createElement('small')
      sm.textContent=[p.at?format(p.at):'',p.airports?.length?p.airports.join(', '):''].filter(Boolean).join(' · ')
      if(sm.textContent)div.append(sm)
      favtList.append(div)
    }
  }else if(favtState.loaded){
    const div=document.createElement('div');div.className='favtItem'
    div.textContent=tr('Откройте канал @favt_info вручную, если шлюз сайта не отвечает или вы работаете оффлайн.','Open the @favt_info channel yourself if the site gateway does not respond or you are offline.')
    favtList.append(div)
  }

  const q=($('#boardSearch')?.value||'').trim().toUpperCase()
  const baseCodes=[...new Set([...favAirports,...rows.flatMap(r=>[r.from,r.to]),...PILOT_AIRPORTS])].filter(c=>port(c))
  let listCodes
  if(q){
    listCodes=Object.entries(catalog.airports).filter(([code,p])=>{
      const ru=catalog.ru?.[code]
      return [code,p[0],p[1],p[5],ru?.[0],ru?.[1]].some(x=>x&&String(x).toUpperCase().includes(q))
    }).slice(0,24).map(([code])=>code)
  }else{
    listCodes=boardsOnlyFav?baseCodes.filter(c=>favAirports.has(c)):baseCodes
  }
  grid.replaceChildren()
  if(!listCodes.length){
    const empty=document.createElement('div');empty.className='emptyTab'
    const h=document.createElement('h3');h.textContent=boardsOnlyFav?tr('Нет избранных аэропортов','No favorite airports'):tr('Аэропорт не найден','Airport not found')
    const p=document.createElement('p');p.textContent=boardsOnlyFav?tr('Нажмите ★ на нужном аэропорте во вкладке «Все».','Tap ★ on an airport in the All tab.'):tr('Попробуйте код IATA/ICAO или название города.','Try an IATA/ICAO code or a city name.')
    empty.append(h,p);grid.append(empty);return
  }
  const wxToFetch=[]
  for(const code of listCodes){
    const p=port(code)
    const city=cityName(code)||code,icao=p[5]||'—',z=p[2]||'UTC'
    const favt=favtState.byAirport?.[code]
    const wx=forecasts.get(code)
    if(!(wx?.until>Date.now())&&!wxPending.has(code))wxToFetch.push(code)
    const card=document.createElement('article')
    const isSevere=wx?.text&&/гроз|метел|шторм|ливень|туман/i.test(wx.text)
    card.className='boardCard'+(favt?.state==='restricted'?' restricted':favt?.state==='approval'?' approval':favt?.state==='lifted'?' lifted':'')+(isSevere?' wxSevere':'')
    const head=document.createElement('div');head.className='boardCardHead'
    const left=document.createElement('div')
    const title=document.createElement('div');title.className='boardCardCode';title.textContent=code
    const icaoEl=document.createElement('small');icaoEl.textContent=icao;title.append(icaoEl)
    const cityEl=document.createElement('div');cityEl.style.cssText='font-size:13px;color:var(--text-soft);margin-top:2px';cityEl.textContent=city
    left.append(title,cityEl)
    const star=document.createElement('button');star.type='button';star.className='boardStar'
    const isFav=favAirports.has(code)
    star.textContent=isFav?'★':'☆';star.setAttribute('aria-pressed',String(isFav))
    star.setAttribute('aria-label',isFav?tr('Убрать из избранного','Remove from favorites'):tr('Добавить в избранное','Add to favorites'))
    star.onclick=()=>{if(favAirports.has(code))favAirports.delete(code);else favAirports.add(code);saveFavAirports();renderBoards()}
    head.append(left,star)

    const meta=document.createElement('div');meta.className='boardMeta'
    const clock=document.createElement('span');clock.textContent=wall(Date.now(),z).slice(11)+' · '+friendlyTimeZone(z,Date.now(),getWebLang()).split(' · ')[0]
    meta.append(clock)
    if(wx?.text){const wxBadge=document.createElement('span');wxBadge.className='boardBadge';wxBadge.textContent=weatherLabel(wx.text.slice(code.length+1));meta.append(wxBadge)}
    if(favt){
      const b=document.createElement('span');b.className='boardBadge '+favt.state
      b.textContent=favt.state==='restricted'?tr('Ограничения','Restrictions'):favt.state==='approval'?tr('По согласованию','By approval'):favt.state==='lifted'?tr('Ограничения сняты','Restrictions lifted'):'@favt_info'
      meta.append(b)
    }

    const acts=document.createElement('div');acts.className='actions'
    const infoBtn=document.createElement('button');infoBtn.type='button';infoBtn.textContent=tr('Инфо ⓘ','Info ⓘ')
    infoBtn.onclick=()=>openAirportInfo(code)
    const boardBtn=document.createElement('button');boardBtn.type='button';boardBtn.textContent=tr('Табло','Board')
    boardBtn.onclick=()=>openInlineBoard(code)
    acts.append(infoBtn,boardBtn)
    const offUrl=OFFICIAL_BOARD_URLS[code]
    if(offUrl){
      const link=document.createElement('a');link.href=offUrl;link.target='_blank';link.rel='noreferrer';link.textContent=tr('Сайт аэропорта ↗','Airport website ↗')
      acts.append(link)
    }
    card.append(head,meta)
    if(favt?.text){
      const fold=document.createElement('details');fold.className='favtNoteFold'
      const sum=document.createElement('summary')
      sum.textContent=tr('Сообщение Росавиации','Rosaviatsia notice')+(favt.at?' · '+wall(favt.at,z).slice(11):'')
      const body=document.createElement('p');body.className='favtNoteFull';body.translate=false;body.textContent=favt.text
      fold.append(sum,body)
      card.append(fold)
    }
    card.append(acts);grid.append(card)
  }
  const batch=wxToFetch.slice(0,6)
  if(batch.length){
    for(const code of batch)wxPending.add(code)
    Promise.allSettled(batch.map(weather)).then(res=>{
      for(const code of batch)wxPending.delete(code)
      if(res.some(r=>r.status==='fulfilled')&&currentTab==='boards')renderBoards()
    })
  }
}
if($('#boardsAll'))$('#boardsAll').onclick=()=>{boardsOnlyFav=false;$('#boardsAll').setAttribute('aria-pressed','true');$('#boardsAll').classList.remove('quiet');$('#boardsFav').setAttribute('aria-pressed','false');$('#boardsFav').classList.add('quiet');renderBoards()}
if($('#boardsFav'))$('#boardsFav').onclick=()=>{boardsOnlyFav=true;$('#boardsFav').setAttribute('aria-pressed','true');$('#boardsFav').classList.remove('quiet');$('#boardsAll').setAttribute('aria-pressed','false');$('#boardsAll').classList.add('quiet');renderBoards()}
if($('#boardSearch'))$('#boardSearch').oninput=()=>renderBoards()
if($('#refreshBoards'))$('#refreshBoards').onclick=()=>{const b=$('#refreshBoards');b.classList.remove('is-spinning');void b.offsetWidth;b.classList.add('is-spinning');setTimeout(()=>b.classList.remove('is-spinning'),600);loadFavtIfNeeded(true);renderBoards()}

let inlineBoardDir='departure',inlineBoardItems=null,inlineBoardStation=''
function setInlineBoardDir(dir){
  inlineBoardDir=dir==='arrival'?'arrival':'departure'
  for(const b of document.querySelectorAll('[data-board-dir]'))b.setAttribute('aria-pressed',String(b.dataset.boardDir===inlineBoardDir))
}
function displayNumShort(n){
  return String(n||'').replace(/\s+/g,'').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/,'$1')
}
function boardSelection(item,station,dir,date){
  ++inlineReqId
  $('#inlineOptions').replaceChildren()
  $('#inlineSubmit').disabled=false
  $('#inlineResult').textContent=''
  $('#inlineBoardFilterWrap').hidden=true
  inlineBoardItems=null
  const number=displayNumShort(item.number)
  const from=item.from||(dir==='departure'?station:'')
  const to=item.to||(dir==='arrival'?station:'')
  const eligible=supported().find(k=>k!=='yandex'&&client.has(k))
  if(!eligible){
    edit(null)
    Object.assign(form.elements.number,{value:number})
    form.elements.from.value=from
    form.elements.to.value=to
    if(item.time)form.elements[dir==='arrival'?'arrival':'departure'].value=item.time.slice(0,16)
    places()
    return
  }
  switchTab('search')
  setInlineMode('number')
  $('#inlineProvider').value=eligible
  const f=$('#inlineFind').elements
  f.number.value=number
  f.from.value=from
  f.to.value=to
  f.date.value=date
  $('#inlineFind').requestSubmit()
}
function paintYandexBoard(items,station){
  const list=$('#inlineOptions'),filterWrap=$('#inlineBoardFilterWrap'),filterEl=$('#inlineBoardFilter')
  list.classList.add('board');list.replaceChildren()
  const q=(filterEl?.value||'').trim().toUpperCase()
  const shown=(items||[]).filter(x=>!q||[x.number,displayNumShort(x.number),x.title].some(v=>String(v||'').toUpperCase().includes(q))).slice(0,60)
  if(filterWrap)filterWrap.hidden=!(items?.length>3)
  if(!shown.length){
    const p=document.createElement('p');p.className='muted';p.textContent=items?.length?tr('По фильтру рейсы не найдены.','No flights match the filter.'):tr('Рейсов на выбранную дату нет.','No flights on this date.')
    list.append(p);return
  }
  for(const x of shown){
    const btn=document.createElement('button');btn.type='button';btn.className='boardRow'
    const tm=document.createElement('span');tm.className='bTime';tm.textContent=(x.time||'').slice(11,16)||'—'
    const main=document.createElement('span');main.className='bMain'
    const num=document.createElement('span');num.className='bNum';num.textContent=displayNumShort(x.number)||'—'
    const ttl=document.createElement('span');ttl.className='bTitle';ttl.textContent=x.title||station
    main.append(num,ttl);btn.append(tm,main)
    btn.onclick=()=>{
      const clean=displayNumShort(x.number)
      if(!clean)return
      boardSelection(x,station,inlineBoardDir,$('#inlineFind').elements.date.value)
    }
    list.append(btn)
  }
}
function setInlineMode(mode){
  inlineSearchMode=mode
  for(const b of document.querySelectorAll('[data-search-mode]'))b.setAttribute('aria-pressed',String(b.dataset.searchMode===mode))
  const prov=$('#inlineProvider')
  if(prov){
    if(mode==='board'&&active('yandex'))prov.value='yandex'
    else if(mode==='route'&&active('oag'))prov.value='oag'
    else if(mode==='number'&&prov.value==='yandex')prov.value=supported().find(k=>k!=='yandex'&&client.has(k))||'oag'
  }
  renderInlineSearchState()
}
function renderInlineSearchState(){
  const form=$('#inlineFind'),prov=$('#inlineProvider')
  if(!form||!prov)return
  if(!form.elements.date.value)form.elements.date.value=wall(Date.now(),zone).slice(0,10)
  for(const opt of prov.options){
    const unsupported=(inlineSearchMode!=='board'&&opt.value==='yandex')||(inlineSearchMode!=='number'&&opt.value==='skylink')
    opt.hidden=unsupported
    opt.disabled=!active(opt.value)||unsupported
  }
  if(prov.options[prov.selectedIndex]?.disabled){
    const fallback=[...prov.options].find(o=>!o.disabled)
    if(fallback)prov.value=fallback.value
  }
  const k=prov.value
  const isBoard=inlineSearchMode==='board'||k==='yandex'
  const showNum=!isBoard&&inlineSearchMode==='number'
  const showRoute=!isBoard&&inlineSearchMode==='route'
  const access=client.access(k),status=$('#inlineStatus')
  if(status){
    status.textContent=access==='missing'?tr('Нужен ключ ','Key needed: ')+providerLabels[k]:access==='unchecked'?tr('Ключ в сеансе · не проверен','Key in session · not checked'):client.info(k)
    status.classList.toggle('connected',access==='verified')
    status.classList.toggle('failed',['rejected','denied','limited','unavailable'].includes(access))
  }
  $('#inlineNumberWrap').hidden=!showNum
  $('#inlineRouteWrap').hidden=!showRoute
  if($('#inlineBoardWrap'))$('#inlineBoardWrap').hidden=!isBoard
  $('#inlineQuickChips').hidden=!(showRoute||isBoard)
  $('#inlineJsonWrap').hidden=k!=='oag'||isBoard
  if($('#inlinePortCardBtn'))$('#inlinePortCardBtn').hidden=!isBoard
  $('#inlineSubmit').textContent=isBoard?tr('Показать табло','Show board'):tKey('search.submit')
  $('#inlineHelp').textContent=isBoard
    ?(k==='yandex'?tr('Табло вылетов или прилётов выбранного аэропорта по расписанию (без факта).','Scheduled departures or arrivals of the chosen airport (no actual times).'):tr('Онлайн-табло выбранного аэропорта (вылеты или прилёты, OAG).','Live board of the chosen airport (departures or arrivals, OAG).'))
    :({
      oag:tr('Номер рейса или маршрут (до 10 участков).','Flight number or route (up to 10 legs).'),
      rapid:tr('Поиск по номеру и дате вылета (AeroDataBox · RapidAPI).','Search by number and departure date (AeroDataBox · RapidAPI).'),
      skylink:tr("Введите личный ключ Direct API, номер рейса и дату вылета.", "Enter your personal Direct API key, flight number and departure date."),
      variflight_mcp:tr('Поиск по номеру и дате вылета (VariFlight MCP · живой статус).','Search by number and departure date (VariFlight MCP · live status).'),
      variflight:tr('Поиск по номеру и дате вылета (VariFlight API · 1–2 ключа).','Search by number and departure date (VariFlight API · 1–2 keys).'),
      yandex:tr('Выберите аэропорт и направление табло.','Choose an airport and the board direction.'),
    })[k]||''
  setInlineBoardDir(inlineBoardDir)
  const chips=$('#inlineQuickChips')
  if(chips&&!chips.children.length){
    for(const code of QUICK_SEARCH_PORTS){
      const b=document.createElement('button');b.type='button'
      const city=cityName(code)
      b.textContent=city?code+' ('+city+')':code
      b.onclick=()=>{
        const f=form.elements
        if(inlineSearchMode==='board'||prov.value==='yandex'){
          f.station.value=code
        }else if(!f.from.value)f.from.value=code
        else f.to.value=code
      }
      chips.append(b)
    }
  }
}
let fidsState={code:'',dir:'departure',date:'',provider:'yandex',rows:[],total:0,raw:null,reqId:0}
function renderFidsRows(){
  const list=$('#fidsList'),q=($('#fidsQuery')?.value||'').trim().toUpperCase()
  if(!list)return
  list.replaceChildren()
  const items=(fidsState.rows||[]).filter(x=>!q||[x.number,displayNumShort(x.number),x.title,x.from,x.to].some(v=>String(v||'').toUpperCase().includes(q)))
  if(!items.length){
    const p=document.createElement('p');p.className='muted'
    p.textContent=fidsState.rows.length?tr('По фильтру совпадений нет.','Nothing matches the filter.'):tr('Рейсы не найдены.','No flights found.')
    list.append(p);return
  }
  for(const x of items.slice(0,120)){
    const rowEl=document.createElement('div');rowEl.className='fidsRow'
    const tm=document.createElement('span');tm.className='fTime'
    tm.textContent=typeof x.time==='string'?x.time.slice(11,16):(x.departure?wall(x.departure,tz(fidsState.code)).slice(11):'—')
    const main=document.createElement('div');main.className='fMain'
    const badge=document.createElement('span');badge.className='fBadge';badge.textContent=displayNumShort(x.number)||'—'
    const ttl=document.createElement('span');ttl.className='fTitle';ttl.textContent=x.title||(x.from&&x.to?x.from+' → '+x.to:fidsState.code)
    const liveParts=[x.status&&statusLabel(x.status),x.gate&&tr('Выход','Gate')+' '+x.gate].filter(Boolean)
    if(liveParts.length){const badge=document.createElement('small');badge.className='muted';badge.textContent=' · '+liveParts.join(' · ');ttl.append(badge)}
    main.append(badge,ttl)
    const addBtn=document.createElement('button');addBtn.type='button';addBtn.className='quiet fAdd';addBtn.textContent='＋'
    addBtn.ariaLabel=tr('Добавить ','Add ')+badge.textContent
    addBtn.onclick=()=>{
      if(x.from&&x.to&&x.departure&&x.arrival){
        const existing=rows.find(r=>canonical(r.number)===canonical(x.number)&&r.departure===x.departure&&r.from===x.from&&r.to===x.to)
        if(existing?.grant?.expires>Date.now()){$('#fidsMeta').textContent=tr('Сначала отзовите ссылку.','Revoke the link first.');return}
        if(existing&&!confirm(tr('Заменить данные этого участка?','Replace the data of this leg?')))return
        if(save(existing?rows.map(r=>r===existing?mergeFacts(r,x):r):[...rows,x])){
          $('#fidsDialog')?.close();switchTab('flights');notice(tr('Сохранено · ','Saved · ')+displayNumShort(x.number))
        }
      }else{
        const clean=displayNumShort(x.number)
        if(!clean)return
        $('#fidsDialog')?.close()
        boardSelection(x,fidsState.code,fidsState.dir,fidsState.date)
      }
    }
    rowEl.append(tm,main,addBtn)
    rowEl.onclick=e=>{if(!e.target.closest('button,a'))addBtn.click()}
    list.append(rowEl)
  }
}
function syncFidsHeader(){
  const code=fidsState.code,z=tz(code)||zone
  const city=cityName(code)||code
  const provLabel=fidsState.provider==='variflight_mcp'?tr('VariFlight MCP · Живое табло','VariFlight MCP · Live board'):fidsState.provider==='oag'?'OAG Flight Info':tr('Яндекс.Расписания','Yandex Schedules')
  if($('#fidsTitle'))$('#fidsTitle').textContent=tr('Табло ','Board ')+code
  if($('#fidsSub'))$('#fidsSub').textContent=city+' · '+provLabel
  if($('#fidsDepTab'))$('#fidsDepTab').setAttribute('aria-pressed',String(fidsState.dir==='departure'))
  if($('#fidsArrTab'))$('#fidsArrTab').setAttribute('aria-pressed',String(fidsState.dir==='arrival'))
  if($('#fidsDate'))$('#fidsDate').value=fidsState.date
  const todayLocal=wall(Date.now(),z).slice(0,10)
  for(const b of document.querySelectorAll('[data-fids-offset]')){
    const target=wall(Date.now()+Number(b.dataset.fidsOffset||0)*86400000,z).slice(0,10)
    b.setAttribute('aria-pressed',String(fidsState.date===target))
  }
  const vfBtn=$('#fidsVfLiveBtn')
  if(vfBtn){
    const hasVfMcp=active('variflight')&&client.has('variflight_mcp')
    const hasYandex=active('yandex')&&client.has('yandex')
    const isToday=fidsState.date===todayLocal
    vfBtn.hidden=!(hasVfMcp&&(fidsState.forceVfLive||(isToday&&hasYandex)))
    vfBtn.textContent=fidsState.forceVfLive
      ?tr('Вернуться к расписанию Яндекса','Back to Yandex schedule')
      :tr('Живое табло · VariFlight MCP','Live board · VariFlight MCP')
  }
  const off=$('#fidsOfficial'),url=OFFICIAL_BOARD_URLS[code]
  if(off){
    off.hidden=!url
    if(url){off.href=url;off.textContent=tr('Официальное табло ','Official board ')+code+' ↗'}
  }
}
async function loadFidsBoard(){
  const rev=++fidsState.reqId
  const list=$('#fidsList'),meta=$('#fidsMeta'),credit=$('#fidsCredit')
  if(!list||!meta)return
  list.replaceChildren();attribution(credit,null)
  const isRu=isRuAirportCode(fidsState.code)
  const isToday=fidsState.date===wall(Date.now(),tz(fidsState.code)||zone).slice(0,10)
  const hasVfUni=active('variflight')&&client.has('variflight_mcp')
  const hasYandex=active('yandex')&&client.has('yandex')
  const hasOag=active('oag')&&client.has('oag')
  const primary=fidsState.forceVfLive&&hasVfUni
    ?'variflight_mcp'
    :chooseBoardProvider(fidsState.code,{isRu,hasVariFlightUniversal:hasVfUni,hasYandex,hasOag,isToday})
  const fallbackChain=['yandex','variflight_mcp','oag'].filter(p=>
    p==='variflight_mcp'?(hasVfUni&&(isToday||fidsState.forceVfLive)):p==='yandex'?hasYandex:hasOag
  )
  const candidates=primary?[primary,...fallbackChain.filter(p=>p!==primary)]:(active('yandex')?['yandex']:active('variflight')?['variflight_mcp']:active('oag')?['oag']:[])
  if(!candidates.length){
    meta.textContent=tr('Подключите ключ Яндекс.Расписаний, VariFlight MCP или OAG в «Мои API».','Connect a Yandex Schedules, VariFlight MCP or OAG key in My APIs.')
    const btn=document.createElement('button');btn.type='button';btn.textContent=tr('Мои API','My APIs')
    btn.onclick=()=>sources.open(isRu?'yandex':'variflight_mcp')
    list.append(btn);return
  }
  let lastErr=''
  for(const k of candidates){
    fidsState.provider=k
    syncFidsHeader()
    meta.textContent=tr('Загружаю табло ','Loading board ')+fidsState.code+' ('+(fidsState.dir==='arrival'?tr('прилёты','arrivals'):tr('вылеты','departures'))+')…'
    const args=k==='yandex'||k==='variflight_mcp'
      ?{station:fidsState.code,date:fidsState.date,event:fidsState.dir}
      :{date:fidsState.date,from:fidsState.dir==='departure'?fidsState.code:'',to:fidsState.dir==='arrival'?fidsState.code:''}
    try{
      const resp=await client.run(k,args)
      if(rev!==fidsState.reqId)return
      if(resp.error){lastErr=explain(k,resp,client.mode(k));continue}
      const data=resp.data
      const loadedRows=k==='yandex'?(data.list||[]):(data.rows||[])
      if(!loadedRows.length&&k!==candidates[candidates.length-1])continue
      fidsState.rows=loadedRows
      fidsState.total=k==='yandex'?(data.total??loadedRows.length):loadedRows.length
      if(k==='yandex'){
        meta.textContent=tr('Загружено ','Loaded ')+fidsState.rows.length+(fidsState.total>fidsState.rows.length?tr(' из ',' of ')+fidsState.total:'')+' · '+(fidsState.dir==='arrival'?tr('прилёты','arrivals'):tr('вылеты','departures'))+(resp.cached?tr(' · кэш',' · cached'):'')
        attribution(credit,fidsState.rows.length?data:null)
      }else{
        const tag=k==='variflight_mcp'?tr('VariFlight MCP · Живое табло','VariFlight MCP · Live board'):'OAG'
        meta.textContent=tr('Найдено ','Found ')+fidsState.rows.length+' · '+tag+(resp.cached?tr(' · кэш',' · cached'):'')
      }
      renderFidsRows()
      return
    }catch{if(rev!==fidsState.reqId)return;lastErr=tr('Ошибка загрузки табло.','Could not load the board.')}
  }
  if(rev===fidsState.reqId)meta.textContent=lastErr||tr('Ошибка загрузки табло.','Could not load the board.')
}
function openInlineBoard(code,dir='departure'){
  const clean=String(code||'').trim().toUpperCase()
  const dlg=$('#fidsDialog')
  if(!dlg||!clean)return
  const isRu=isRuAirportCode(clean)
  const initialProv=chooseBoardProvider(clean,{
    isRu,
    hasVariFlightUniversal:active('variflight')&&client.has('variflight_mcp'),
    hasYandex:active('yandex')&&client.has('yandex'),
    hasOag:active('oag')&&client.has('oag'),
    isToday:true,
  })||(active('yandex')?'yandex':'oag')
  fidsState={
    code:clean,
    dir:dir==='arrival'?'arrival':'departure',
    date:wall(Date.now(),tz(clean)||zone).slice(0,10),
    provider:initialProv,
    forceVfLive:false,
    rows:[],total:0,raw:null,reqId:fidsState.reqId,
  }
  if($('#fidsQuery'))$('#fidsQuery').value=''
  syncFidsHeader()
  if(!dlg.open)dlg.showModal()
  loadFidsBoard()
}
if($('#fidsVfLiveBtn'))$('#fidsVfLiveBtn').onclick=()=>{fidsState.forceVfLive=!fidsState.forceVfLive;loadFidsBoard()}
if($('#fidsBack'))$('#fidsBack').onclick=()=>$('#fidsDialog')?.close()
if($('#fidsRefresh'))$('#fidsRefresh').onclick=()=>loadFidsBoard()
if($('#fidsDepTab'))$('#fidsDepTab').onclick=()=>{fidsState.dir='departure';loadFidsBoard()}
if($('#fidsArrTab'))$('#fidsArrTab').onclick=()=>{fidsState.dir='arrival';loadFidsBoard()}
if($('#fidsDate'))$('#fidsDate').onchange=e=>{if(e.target.value){fidsState.date=e.target.value;loadFidsBoard()}}
if($('#fidsQuery'))$('#fidsQuery').oninput=()=>renderFidsRows()
for(const b of document.querySelectorAll('[data-fids-offset]'))b.onclick=()=>{
  const z=tz(fidsState.code)||zone
  fidsState.date=wall(Date.now()+Number(b.dataset.fidsOffset||0)*86400000,z).slice(0,10)
  loadFidsBoard()
}
for(const b of document.querySelectorAll('[data-search-mode]'))b.onclick=()=>setInlineMode(b.dataset.searchMode)
for(const b of document.querySelectorAll('[data-board-dir]'))b.onclick=()=>setInlineBoardDir(b.dataset.boardDir)
for(const b of document.querySelectorAll('[data-date-offset]'))b.onclick=()=>{
  const off=Number(b.dataset.dateOffset||0)
  const z=inlineSearchMode==='board'?(tz($('#inlineFind').elements.station.value.trim().toUpperCase())||zone):zone
  $('#inlineFind').elements.date.value=wall(Date.now()+off*86400000,z).slice(0,10)
}
if($('#inlinePortCardBtn'))$('#inlinePortCardBtn').onclick=()=>{
  const code=$('#inlineFind').elements.station.value.trim().toUpperCase()
  if(port(code))openAirportInfo(code)
  else $('#inlineResult').textContent=tr('Введите трёхбуквенный код аэропорта, например SVO или IST.','Enter a three-letter airport code, for example SVO or IST.')
}
if($('#inlineBoardFilter'))$('#inlineBoardFilter').oninput=()=>{if(inlineBoardItems)paintYandexBoard(inlineBoardItems,inlineBoardStation)}
if($('#inlineProvider'))$('#inlineProvider').onchange=renderInlineSearchState
if($('#inlineKeysBtn'))$('#inlineKeysBtn').onclick=()=>sources.open($('#inlineProvider').value)
if($('#searchManualBtn'))$('#searchManualBtn').onclick=()=>edit(null)
if($('#inlineSwap'))$('#inlineSwap').onclick=()=>{
  const f=$('#inlineFind').elements
  const tmp=f.from.value;f.from.value=f.to.value;f.to.value=tmp
}
if($('#inlineFile'))$('#inlineFile').onchange=async()=>{
  const inp=$('#inlineFile'),f=inp.files?.[0];inp.value=''
  if(!f)return
  try{
    if(f.size>2097152)throw Error()
    const data=JSON.parse(await f.text()).data
    if(!Array.isArray(data))throw Error()
    const items=parseOag(data,{},Date.now()).map(r=>({...r,imported:true}))
    paintInlineResults(items)
  }catch{$('#inlineOptions').replaceChildren();$('#inlineResult').textContent=tr('Нужен JSON с массивом data до 2 МБ.','A JSON file with a data array is needed, up to 2 MB.')}
}
function paintInlineResults(items){
  const list=$('#inlineOptions');list.classList.remove('board');list.replaceChildren()
  if($('#inlineBoardFilterWrap'))$('#inlineBoardFilterWrap').hidden=true
  inlineBoardItems=null
  attribution($('#inlineCredit'),null)
  $('#inlineResult').textContent=items.length?tr('Нажмите на участок, чтобы добавить в «Рейсы»:','Tap a leg to add it to Flights:'):tr('Подходящих участков нет.','No matching legs.')
  for(const item of items){
    action(list,item.number+' · '+item.from+' → '+item.to+' · '+local(item.departure,item.from).replace('\n',' ')+' · '+statusLabel(item.status),()=>{
      const existing=rows.find(r=>canonical(r.number)===canonical(item.number)&&r.departure===item.departure&&r.from===item.from&&r.to===item.to)
      if(existing?.grant?.expires>Date.now()){$('#inlineResult').textContent=tr('Сначала отзовите ссылку.','Revoke the link first.');return}
      if(existing&&!confirm(tr('Заменить данные этого участка?','Replace the data of this leg?')))return
      if(save(existing?rows.map(r=>r===existing?mergeFacts(r,item):r):[...rows,item])){
        switchTab('flights');notice(tr('Сохранено · ','Saved · ')+item.number)
      }
    })
  }
}
const RECENT_SEARCH_KEY='skyobs.recent_search.v1'
function loadRecentSearches(){
  try{const arr=JSON.parse(localStorage.getItem(RECENT_SEARCH_KEY)||'[]');return Array.isArray(arr)?arr.filter(x=>typeof x==='string'&&x.trim()).slice(0,5):[]}
  catch{return []}
}
function saveRecentSearch(q){
  const clean=String(q||'').trim().slice(0,48)
  if(clean.length<2)return
  const next=[clean,...loadRecentSearches().filter(x=>x.toLowerCase()!==clean.toLowerCase())].slice(0,5)
  try{localStorage.setItem(RECENT_SEARCH_KEY,JSON.stringify(next))}catch{}
  renderRecentSearches()
}
function renderRecentSearches(){
  const form=$('#inlineSmartForm')
  if(!form)return
  let box=$('#recentSearchChips')
  const items=loadRecentSearches()
  if(!items.length){box?.remove();return}
  if(!box){
    box=document.createElement('div');box.id='recentSearchChips';box.className='recentSearchRow'
    form.after(box)
  }
  box.replaceChildren()
  for(const q of items){
    const b=document.createElement('button')
    b.type='button';b.className='quiet miniBtn';b.textContent=q
    b.onclick=()=>{
      const inp=$('#inlineSmartQuery')
      if(inp)inp.value=q
      form.requestSubmit()
    }
    box.append(b)
  }
}
renderRecentSearches()
if($('#inlineSmartForm'))$('#inlineSmartForm').onsubmit=e=>{
  e.preventDefault()
  const inp=$('#inlineSmartQuery')
  const q=String(inp?.value||'').trim()
  if(!q)return
  saveRecentSearch(q)
  const f=$('#inlineFind')?.elements
  if(!f)return
  const flightRe=/^([A-Z0-9]{2,3})\s*(\d{1,4}[A-Z]?)$/i
  const routeSep=/^(.+?)\s*(?:→|->|-|–|—)\s*(.+)$/
  const fm=flightRe.exec(q)
  if(fm&&!(q.length===3&&port(q.toUpperCase()))){
    setInlineMode('number')
    f.number.value=(fm[1]+fm[2]).toUpperCase()
    $('#inlineFind').requestSubmit()
    return
  }
  const rm=routeSep.exec(q)
  const parts=rm?[rm[1].trim(),rm[2].trim()]:(q.split(/\s+/).filter(Boolean).length===2?q.split(/\s+/).filter(Boolean):null)
  if(parts&&parts.length===2){
    const c1=resolvePortCode(parts[0]),c2=resolvePortCode(parts[1])
    setInlineMode('route')
    f.from.value=c1||parts[0]
    f.to.value=c2||parts[1]
    if(c1&&c2&&c1!==c2)$('#inlineFind').requestSubmit()
    return
  }
  const single=resolvePortCode(q)
  if(single){
    setInlineMode('board')
    f.station.value=single
    const autoProv=chooseBoardProvider(single,{
      isRu:isRuAirportCode(single),
      hasVariFlightUniversal:active('variflight')&&client.has('variflight_mcp'),
      hasYandex:active('yandex')&&client.has('yandex'),
      hasOag:active('oag')&&client.has('oag'),
      isToday:true,
    })
    if(autoProv&&$('#inlineProvider'))$('#inlineProvider').value=autoProv
    $('#inlineFind').requestSubmit()
  }else{
    setInlineMode('number')
    f.number.value=q.toUpperCase()
    $('#inlineFind').requestSubmit()
  }
}
$('#inlineFind')?.addEventListener('input',e=>{
  if(e.target.id==='inlineBoardFilter')return
  ++inlineReqId
  $('#inlineSubmit').disabled=false
  $('#inlineOptions').replaceChildren()
  $('#inlineResult').textContent=''
  inlineBoardItems=null
})
if($('#inlineFind'))$('#inlineFind').onsubmit=async e=>{
  e.preventDefault()
  let k=$('#inlineProvider').value
  if(!active(k))return
  const input=Object.fromEntries(new FormData(e.target))
  for(const key in input)input[key]=String(input[key]).trim().toUpperCase()
  if(input.station)input.station=resolvePortCode(input.station)
  if(input.from)input.from=resolvePortCode(input.from)
  if(input.to)input.to=resolvePortCode(input.to)
  const list=$('#inlineOptions'),resEl=$('#inlineResult')
  list.replaceChildren();list.classList.remove('board');attribution($('#inlineCredit'),null)
  if($('#inlineBoardFilterWrap'))$('#inlineBoardFilterWrap').hidden=true
  inlineBoardItems=null
  const isBoard=inlineSearchMode==='board'||k==='yandex'
  let args
  if(isBoard){
    const station=input.station||input.from||input.to
    if(!station||!/^[A-Z0-9]{3,4}$/.test(station)){resEl.textContent=tr('Укажите трёхбуквенный код аэропорта (например SVO, DME, IST).','Enter a three-letter airport code (for example SVO, DME, IST).');return}
    args=k==='yandex'||k==='variflight_mcp'
      ?{station,date:input.date,event:inlineBoardDir}
      :{date:input.date,from:inlineBoardDir==='departure'?station:'',to:inlineBoardDir==='arrival'?station:''}
  }else{
    args=flightArgs(k,input)
  }
  const rev=++inlineReqId
  $('#inlineSubmit').disabled=true
  resEl.textContent=tr('Проверяю ','Checking ')+providerLabels[k]+' · '+routeName(k)+'…'
  try{
    const response=await client.run(k,args)
    if(rev!==inlineReqId)return
    if(response.error){resEl.textContent=explain(k,response,client.mode(k));return}
    const data=response.data
    if(k==='yandex'){
      inlineBoardItems=data.list||[]
      inlineBoardStation=args.station
      if($('#inlineBoardFilter'))$('#inlineBoardFilter').value=''
      paintYandexBoard(inlineBoardItems,inlineBoardStation)
      resEl.textContent=(inlineBoardDir==='arrival'?tr('Прилёты по расписанию','Scheduled arrivals'):tr('Вылеты по расписанию','Scheduled departures'))+' · '+args.station+' ('+(data.total??inlineBoardItems.length)+')'
      attribution($('#inlineCredit'),inlineBoardItems.length?data:null)
    }else if(!data.rows.length){
      resEl.textContent=(skyLinkFeedback(data.skyLinkIssue)+(data.skyLinkRoute?' · '+data.skyLinkRoute:''))||(data.count?tr('Ответ получен, совпадений нет.','Response received, no matches.'):tr('На выбранную дату рейсы не найдены.','No flights found on this date.'))
    }else paintInlineResults(data.rows)
    if(response.cached)resEl.textContent+=tr(' · из памяти вкладки',' · from this tab’s cache')
  }catch{if(rev===inlineReqId)resEl.textContent=tr('Ошибка обработки ответа.','Could not process the response.')}
  finally{if(rev===inlineReqId){$('#inlineSubmit').disabled=false;renderInlineSearchState()}}
}
const lastSkyPoll=new Map()
async function pollApproachingFlights(){
  if(document.hidden||viewKey||navigator.onLine===false)return
  if(!tabCoordinator.isLeader())return
  for(const initialRow of [...rows]){
    if(document.hidden||viewKey||navigator.onLine===false)break
    const row=rows.find(r=>r.id===initialRow.id)
    if(!row)continue
    const now=Date.now()
    const key=row.id||checkKey(row)
    const state=lastSkyPoll.get(key)||{misses:0}
    if(state.running)continue
    const identity=skyIdentity(row)
    const departed=hasConfirmedDeparture(row,now)
    const changed=identity!==state.identity || departed&&!state.departed
    if(changed){
      state.misses=0
      state.started=departed?(row.dep?.actual?row.dep.time:now):(row.dep?.time??row.departure)
    }
    const interval=skyInterval(row,state,now)
    if(interval===null){lastSkyPoll.delete(key);continue}
    if(!changed && now-state.at<interval)continue
    const slotOk=await tabCoordinator.tryAcquirePollSlot(`sky:${key}`,Math.min(interval,60000),now)
    if(!slotOk)continue
    if(document.hidden||viewKey||navigator.onLine===false)break
    Object.assign(state,{identity,departed,running:true,at:now})
    lastSkyPoll.set(key,state)
    try{
      const {position,error}=await locateAircraft(row,fetch,now,port(row.from),{misses:state.misses||0,arrivalPort:port(row.to)})
      const current=rows.find(r=>skyIdentity(r)===identity)
      if(!current || skyInterval(current,state,Date.now())===null)continue
      const prevMisses=state.misses||0
      const gotExact=Boolean(position&&!position.approx)
      state.misses=gotExact?0:prevMisses+1
      state.recovered=gotExact&&prevMisses>0&&Boolean(current.signal)
      state.error=gotExact?null:(error||null)
      if(!position){if(error==='quota')render();continue}
      const next=applySkyPosition(current,position)
      if(next===current)continue
      if(detectTakeoffTrigger(next,port(next.from),now))next.airborne=true
      // A telemetry observation never dispatches a paid status request.
      // B-04: Pure coordinate updates do not reschedule iOS local reminders unless takeoff state transitioned.
      const takeoffTransition=Boolean(next.airborne&&!current.airborne)
      state.identity=skyIdentity(next)
      state.departed=departed||Boolean(next.airborne)
      save(rows.map(r=>r===current?next:r),{requestPermission:false,syncReminders:takeoffTransition})
    }finally{state.running=false}
  }
}
function setupSettingsHub(){
  const hubMap=[
    ['builder','Модули',()=>{$('#custom')?.click()}],
    ['keys','API и ключи',()=>sources.open()],
    ['dataHub','Данные и копии',()=>{openDataHub()}],
    ['directory',guideCopy().setup,()=>{$('#guideOpen')?.click()}],
  ]
  const attachNav=dialogId=>{
    const dlg=document.getElementById(dialogId)
    if(!dlg||dlg.querySelector('.settingsHubTabs'))return
    const bar=document.createElement('nav')
    bar.className='settingsHubTabs'
    bar.setAttribute('aria-label','Разделы настроек')
    for(const [id,label,openFn] of hubMap){
      const b=document.createElement('button')
      b.type='button'
      b.textContent=label
      b.setAttribute('aria-pressed',String(id===dialogId))
      b.onclick=()=>{
        if(id===dialogId)return
        if(dlg.open)dlg.close()
        openFn()
      }
      bar.append(b)
    }
    if(canPublish&&!viewKey){
      const linkBtn=document.createElement('button')
      linkBtn.type='button'
      linkBtn.textContent='Ссылки'
      linkBtn.onclick=()=>{if(dlg.open)dlg.close();dashboard(rows.map(clientRow),catalog)}
      bar.append(linkBtn)
    }
    const heading=dlg.querySelector('.keyTitle')
    if(heading)heading.after(bar)
    else dlg.prepend(bar)
    if(dialogId==='builder'&&window.skyobsTheme){
      const hint=document.createElement('small')
      hint.className='appearanceHint'
      hint.textContent=tr('Оформление и язык меняются сразу. Кнопки внизу относятся к модулям.', 'Appearance and language change immediately. The buttons below apply to modules.')
      const extras=[hint,window.skyobsTheme.picker()]
      if(isNativeIos()){
        const remBox=document.createElement('div')
        remBox.className='themePick iosReminderPick'
        const remLbl=document.createElement('label')
        remLbl.className='feedToggle'
        const remChk=document.createElement('input')
        remChk.type='checkbox'
        remChk.checked=getIosRemindersEnabled()
        const remTxt=document.createElement('span')
        remTxt.textContent=tr('Напоминания о рейсах и отмене броней (iOS)','Flight & booking cancellation reminders (iOS)')
        remLbl.append(remChk,remTxt)
        const remNote=document.createElement('small')
        remNote.className='muted'
        remNote.textContent=tr('Локальные офлайн-напоминания за 3 ч и 45 мин до вылета и за сутки до конца бесплатной отмены.','Local offline reminders 3h and 45m before departure and 24h before free cancellation ends.')
        const updateRemNote=async()=>{
          if(!getIosRemindersEnabled()){
            remNote.textContent=tr('Локальные офлайн-напоминания отключены.','Local offline reminders are turned off.')
            return
          }
          const perm=await checkIosRemindersPermission()
          remNote.textContent=perm==='denied'
            ?tr('Разрешение на уведомления отключено в настройках iOS.','Notification permission is disabled in iOS Settings.')
            :tr('Локальные офлайн-напоминания за 3 ч и 45 мин до вылета и за сутки до конца бесплатной отмены.','Local offline reminders 3h and 45m before departure and 24h before free cancellation ends.')
        }
        remChk.onchange=async()=>{
          setIosRemindersEnabled(remChk.checked)
          await syncIosReminders(rows,loadTripEvents(),getWebLang(),Date.now(),window,{requestPermission:remChk.checked})
          updateRemNote()
        }
        remBox.append(remLbl,remNote)
        updateRemNote()
        extras.push(remBox)
      }
      bar.after(...extras)
    }
  }
  const dlg=$('#dataHub'),st=$('#dataHubStatus'),pwd=$('#dhWalletPwd')
  const showHubStatus=(text,kind='info')=>{
    if(!st)return
    const display=text&&kind==='ok'&&!String(text).startsWith('✓')?'✓ '+text:text
    st.textContent=display
    st.className='walletStatus '+kind
    st.hidden=!display
  }
  const readArr=key=>{try{const v=JSON.parse(localStorage.getItem(key)||'[]');return Array.isArray(v)?v:[]}catch{return []}}
  const damagedKeys=[store,'skyobs-history-1',PASS_STORE,BAGGAGE_STORAGE_KEY,STORAGE_KEYS.TRIP_EVENTS,STORAGE_KEYS.LOUNGE_CARDS,STORAGE_KEYS.TRAVEL_WALLET,STORAGE_KEYS.TICKETS]
  const refreshDamaged=()=>{
    const lost=Object.fromEntries(damagedKeys.map(k=>[k,damagedRecords(k)]).filter(([,list])=>list.length))
    const rawLost=Object.fromEntries(damagedKeys.map(k=>[k+'-raw',damagedRawSnapshots(k)]).filter(([,list])=>list.length))
    const count=Object.values(lost).flat().length,card=$('#dhDamaged')
    if(!card)return
    card.hidden=!count&&!Object.keys(rawLost).length
    $('#dhDamagedCount').textContent=tr('Не удалось прочитать записей: ','Records that could not be read: ')+(Object.keys(rawLost).length?count+'+':count)
    $('#dhDamagedSave').textContent=tr('Скачать файл','Download file')
    $('#dhDamagedSave').onclick=async()=>{
      await downloadOrShareFile(JSON.stringify({...lost,...rawLost},null,2),'skyobs-damaged.json','application/json')
    }
  }
  let pendingHubPreRestoreSnap=null
  const refreshHubCounts=()=>{
    refreshDamaged()
    const jCount=$('#dhJournalCount'),wCount=$('#dhWalletCount')
    if(jCount)jCount.textContent=uiFormat(tr('Перелётов в журнале: %1$s','Flights in the logbook: %1$s'),readArr('skyobs-history-1').length)
    if(wCount)wCount.textContent=uiFormat(tr('Багаж: %1$s · Лаунж-карты: %2$s · Карточки: %3$s','Bags: %1$s · Lounge cards: %2$s · Cards: %3$s'),loadBaggageItems().length,readArr('skyobs.loungeCards.v1').length,readArr('skyobs.travelWallet.v1').length)
    const retryBtn=$('#dhRetryWalletRollback')
    if(retryBtn){
      pendingHubPreRestoreSnap=loadWalletPreRestoreSnapshot()||pendingHubPreRestoreSnap
      retryBtn.hidden=!pendingHubPreRestoreSnap
    }
  }
  const openDataHub=()=>{
    if(!dlg)return
    refreshHubCounts()
    const iosStatus=isNativeIos()?formatIosMirrorStatus(getIosMirrorProtectionStatus()):''
    showHubStatus(iosStatus,getIosMirrorProtectionStatus()?.incompleteKeys?.length?'warn':'info')
    dlg.showModal()
    dlg.scrollTop=0
  }
  for(const [id] of hubMap)attachNav(id)
  if($('#dataHubBtn'))$('#dataHubBtn').onclick=openDataHub
  window.addEventListener('skyobs-open-backup',()=>openDataHub())
  if($('#closeDataHub'))$('#closeDataHub').onclick=()=>dlg?.close()
  if($('#dhExportJournal'))$('#dhExportJournal').onclick=()=>{
    const src=$('#exportSkyobs')
    if(!src){showHubStatus('Раздел журнала недоступен в этом режиме.','error');return}
    src.click()
    showHubStatus('Запущен экспорт журнала .skyobs.','ok')
  }
  if($('#dhImportJournal'))$('#dhImportJournal').onclick=()=>$('#skyobsFile')?.click()
  if($('#dhOpenStats'))$('#dhOpenStats').onclick=()=>{
    dlg?.close()
    switchTab('stats')
    if($('#dataToggle')?.getAttribute('aria-expanded')==='false')$('#dataToggle').click()
  }
  if($('#dhExportKeys'))$('#dhExportKeys').onclick=()=>{
    const src=$('#exportKeys')
    if(!src){showHubStatus('Экспорт ключей недоступен.','error');return}
    src.click()
    showHubStatus('Проверьте запрос пароля для .skyobs-keys.','info')
  }
  if($('#dhImportKeys'))$('#dhImportKeys').onclick=()=>$('#keysFile')?.click()
  if($('#dhOpenKeys'))$('#dhOpenKeys').onclick=()=>{dlg?.close();$('#settings')?.click()}
  if($('#dhExportWallet'))$('#dhExportWallet').onclick=async()=>{
    try{
      const {bundle,bytes}=await exportEncryptedWalletBackup(pwd?.value||'')
      await downloadOrShareFile(bytes,'skyobs-wallet.skyobs-wallet','application/octet-stream')
      showHubStatus('✓ '+formatWalletExportSummary(bundle,getWebLang()),'ok')
    }catch(e){
      showHubStatus(e?.message==='password'?tr('Пароль должен быть не короче 12 символов.','Password must be at least 12 characters.'):tr('Не удалось создать копию кошелька.','Could not create wallet backup.'),'error')
    }
  }
  if($('#dhImportWallet'))$('#dhImportWallet').onchange=async()=>{
    const file=$('#dhImportWallet').files?.[0];$('#dhImportWallet').value=''
    if(!file)return
    const lang=getWebLang()
    try{
      const {decoded,plan,missingAttachments}=await decodeAndPlanWalletBackup(new Uint8Array(await file.arrayBuffer()),pwd?.value||'')
      const mode=await openWalletRestorePreviewDialog(plan,missingAttachments,lang)
      if(!mode)return
      const res=applyWalletBackupRestore(decoded,{mode})
      if(!res.ok){
        pendingHubPreRestoreSnap=loadWalletPreRestoreSnapshot()||(res.rollbackState==='partial'?res.preRestoreSnapshot:null)
        refreshHubCounts()
        showHubStatus(formatWalletRestoreFailureMessage(res,lang),'error')
        return
      }
      pendingHubPreRestoreSnap=null
      refreshHubCounts()
      showHubStatus('✓ '+formatWalletRestoreSummary(res.plan,missingAttachments,lang),'ok')
      if(currentTab==='wallet')renderWallet()
      if(currentTab==='flights')render()
    }catch{
      showHubStatus(tr('Неверный пароль или повреждённый файл .skyobs-wallet.','Wrong password or damaged .skyobs-wallet file.'),'error')
    }
  }
  if($('#dhRetryWalletRollback'))$('#dhRetryWalletRollback').onclick=()=>{
    const lang=getWebLang()
    const rec=recoverWalletFromPreRestoreSnapshot(globalThis.localStorage,globalThis.window,pendingHubPreRestoreSnap)
    if(rec.ok){
      pendingHubPreRestoreSnap=null
      refreshHubCounts()
      showHubStatus('✓ '+formatWalletRollbackRetryMessage(rec,lang),'ok')
      if(currentTab==='wallet')renderWallet()
      if(currentTab==='flights')render()
    }else{
      pendingHubPreRestoreSnap=loadWalletPreRestoreSnapshot()||pendingHubPreRestoreSnap
      refreshHubCounts()
      showHubStatus(formatWalletRollbackRetryMessage(rec,lang),'error')
    }
  }
}
window.skyobsApplyLang=(lang=getWebLang())=>{
  applyWebLang(document,lang)
  refreshVisa()
  document.title=pageTitle(currentTab)
  describeZones()
  notice('')
  setupDocsProfile()
  $('#inlineQuickChips').replaceChildren()
  $('#inlineOptions').replaceChildren()
  $('#inlineResult').textContent=''
  inlineBoardItems=null
  $('#inlineBoardFilterWrap').hidden=true
  attribution($('#inlineCredit'),null)
  renderInlineSearchState()
  render()
  relabelJournal?.()
  if($('#langSelect'))$('#langSelect').value=lang
  if(currentTab==='boards')renderBoards()
  if(currentTab==='wallet')renderWallet()
  if(isNativeIos()){
    mirrorIosStorage(STORAGE_KEYS.LANG,lang)
    syncIosReminders(rows,loadTripEvents(),lang,Date.now(),window,{requestPermission:false})
  }
}
if($('#langSelect'))$('#langSelect').onchange=e=>{
  const next=setWebLang(e.target.value)
  window.skyobsApplyLang(next)
}
if(!viewKey)applyWebLang(document,getWebLang()) // the settings tabs were just created
configure()
start()
initIosNative({
  onResume:()=>{
    const awayMs=lastHiddenAt?Date.now()-lastHiddenAt:0
    lastHiddenAt=0
    pollApproachingFlights()
    if(currentTab==='flights'&&rows.length)refresh()
    loadFavtIfNeeded()
    autoRefreshStatuses(true,awayMs)
    syncIosReminders(rows,loadTripEvents(),getWebLang(),Date.now(),window,{requestPermission:false})
  },
  onRestored:()=>{location.reload()},
}).then(active=>{if(active)syncIosReminders(rows,loadTripEvents(),getWebLang(),Date.now(),window,{requestPermission:false})})
pollApproachingFlights()
setInterval(pollApproachingFlights,15000)
setInterval(()=>{if(!document.hidden){if(currentTab==='flights'&&rows.length)refresh();loadFavtIfNeeded();autoRefreshStatuses()}},30000)
document.addEventListener('visibilitychange',()=>{
  if(document.hidden){
    lastHiddenAt=Date.now()
    return
  }
  const awayMs=lastHiddenAt?Date.now()-lastHiddenAt:0
  lastHiddenAt=0
  pollApproachingFlights()
  if(currentTab==='flights'&&rows.length)refresh()
  autoRefreshStatuses(true,awayMs)
})
window.addEventListener('online',()=>{render();pollApproachingFlights()})
window.addEventListener('offline',()=>render())
if(typeof navigator!=='undefined'&&'serviceWorker' in navigator&&!window.Telegram?.WebApp?.initData&&!window.Capacitor&&/^https?:$/.test(location.protocol)){
  window.addEventListener('load',()=>{navigator.serviceWorker.register('/sw.js').catch(()=>{})})
}
