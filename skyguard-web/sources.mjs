import {feedGroups,feedNames,feedOn,guideCopy,sessionRequests,setFeed} from './feed-settings.mjs'
import {uiFormat,statusLabel,intlLocale,getWebLang} from './i18n.mjs'
import {encodeApiKeys,decodeApiKeys} from './skyobs-backup.mjs'
import {defaultTransportMode,isNativeIos,resolveTransportMode,hasIosKeychain,getIosKeychainCache,writeIosKeychainKeys,downloadOrShareFile} from './ios-bridge.mjs'
const LOCAL_KEYS_STORE='skyobs_keys_v1'
const PERSIST_SOURCES=['oag','rapid','yandex','sky','variflight','variflight_mcp','skylink']
function useIosKeychain(storage){
  return hasIosKeychain()&&(!storage||storage===globalThis.localStorage)
}
export function readLocalKeys(storage=globalThis.localStorage){
  try{
    const kcActive=useIosKeychain(storage)
    const raw=kcActive
      ?{...(()=>{try{return JSON.parse(storage?.getItem?.(LOCAL_KEYS_STORE)||'{}')||{}}catch{return {}}})(),...getIosKeychainCache()}
      :JSON.parse(storage?.getItem?.(LOCAL_KEYS_STORE)||'{}')
    if(!raw||typeof raw!=='object')return {}
    const out={}
    for(const k of PERSIST_SOURCES){
      const entry=raw[k]
      if(entry&&typeof entry==='object'&&typeof entry.key==='string'&&validKey(k,entry.key)){
        out[k]={key:entry.key,mode:resolveTransportMode(entry.mode)}
      }
    }
    // One-time split migration: move vf_usr_ / sk-user- from variflight into variflight_mcp.
    if(out.variflight&&!out.variflight_mcp&&/^(?:Bearer\s+)?(?:vf_usr_|sk-user-)/i.test(out.variflight.key)){
      out.variflight_mcp=out.variflight
      delete out.variflight
      if(kcActive){writeIosKeychainKeys(out).catch(()=>{})}
      else{try{storage?.setItem(LOCAL_KEYS_STORE,JSON.stringify(out))}catch{}}
    }
    return out
  }catch{return {}}
}
export function saveLocalKey(source,key,mode=defaultTransportMode(),storage=globalThis.localStorage){
  if(!PERSIST_SOURCES.includes(source)||!validKey(source,key))return false
  try{
    const all=readLocalKeys(storage)
    all[source]={key,mode:resolveTransportMode(mode)}
    if(useIosKeychain(storage)){
      writeIosKeychainKeys(all).catch(()=>{})
      return true
    }
    const json=JSON.stringify(all)
    storage.setItem(LOCAL_KEYS_STORE,json)
    return true
  }catch{return false}
}
export function removeLocalKey(source,storage=globalThis.localStorage){
  try{
    const all=readLocalKeys(storage)
    delete all[source]
    if(useIosKeychain(storage)){
      writeIosKeychainKeys(all).catch(()=>{})
      return true
    }
    if(Object.keys(all).length){
      const json=JSON.stringify(all)
      storage.setItem(LOCAL_KEYS_STORE,json)
    }else{
      storage.removeItem(LOCAL_KEYS_STORE)
    }
    return true
  }catch{return false}
}
export function deviceStore(tg){
  if(!tg?.initData||!tg.isVersionAtLeast?.('9.0')||!tg.SecureStorage)return null
  return (method,source,value)=>new Promise((resolve,reject)=>{
    if(!['oag','rapid','yandex','sky','variflight','variflight_mcp','skylink'].includes(source))return reject(Error('source'))
    const id='skyobs_v1_'+source
    const timer=setTimeout(()=>reject(Error('timeout')),8000)
    const done=(error,result)=>{
      clearTimeout(timer)
      if(error||(method!=='getItem'&&result!==true))reject(Error('storage'))
      else resolve(result)
    }
    try{
      if(method==='setItem')tg.SecureStorage.setItem(id,value,done)
      else tg.SecureStorage[method](id,done)
    }catch{done(true)}
  })
}
import {validKey} from './personal-api.mjs'
import {tr} from './i18n.mjs'
import {skyLinkFeedback,positionText,explain,providerLabels,skyLinkBudget,setSkyLinkBudget,vfMcpBudget,setVfMcpBudget,formatMcpCatalogReport} from './api-client.mjs'
export function transportHelp(k,direct,hostname,ios=isNativeIos(),lang=getWebLang()){
  if(ios){
    return {
      label:tr('Напрямую (iOS)','Direct (iOS)',lang),
      blocked:false,
      text:tr('На iPhone запросы отправляются напрямую поставщику без ограничений CORS и без промежуточного сервера SkyObs.','On iPhone, requests are sent directly to the provider without browser CORS limits or a SkyObs proxy.',lang),
    }
  }
  const local=hostname==='127.0.0.1'||hostname==='localhost'
  const blocked=['skyobs.fly','skyobs.pages.dev'].includes(hostname)&&['oag','yandex','sky'].includes(k)
  const label=blocked?'Напрямую · блокирует CORS':'Напрямую · зависит от CORS'
  const handler=local?'Локальный обработчик на этом компьютере':'Обработчик сайта на Cloudflare'
  const hint=blocked?providerLabels[k]+' не разрешил этому сайту читать ответ напрямую. Браузер блокирует доступ по правилам CORS.':
    'Браузер даст прочитать прямой ответ, только если поставщик разрешит это сайту по правилам CORS.'
  const scope=k==='adsb'?handler+' передаст ADSB.lol только HEX.':
    handler+' получит '+(k==='sky'?'HEX и токен, если он введён':'личный ключ')+' и передаст только '+providerLabels[k]+'. SkyObs не сохраняет ключ на сервере.'
  return {label,blocked,text:direct?hint+' Рекомендуем «Через SkyObs».'+(k==='adsb'?'':' Запрос может расходовать квоту.'):
    scope+(blocked?' Прямое чтение блокирует политика CORS поставщика.':'')}
}
export function boardText(data,station){
  const visible=data.list.slice(0,30)
  return tr('Яндекс Расписания','Yandex Schedules')+' · '+station.toUpperCase()+' · '+data.total+
    (data.total>visible.length?tr(' · показано ',' · shown ')+visible.length:'')+'\n'+
    visible.map(x=>[x.time.slice(11,16),x.number,x.title].filter(Boolean).join(' · ')).join('\n')
}
export function attribution(element,data){
  element.replaceChildren()
  element.hidden=!data
  if(!data)return
  const link=document.createElement('a')
  link.textContent=tr('Данные предоставлены сервисом Яндекс.Расписания','Data provided by Yandex Schedules')
  link.href='https://rasp.yandex.ru/';link.rel='noreferrer';link.target='_blank'
  element.append(link)
  if(data.banner&&/^https:\/\/(yandex\.st|yastatic\.net|rasp\.yandex\.ru)\/[a-zA-Z0-9_./-]+\.html$/.test(data.banner)){
    const banner=document.createElement('iframe')
    banner.referrerPolicy='no-referrer';banner.setAttribute('sandbox','allow-popups')
    banner.title=tr('Яндекс Расписания','Yandex Schedules');banner.src=data.banner;banner.width='240';banner.height='64'
    element.append(banner)
  }
}
export function setupSources({client,getTelegram,active,today,onChange,onFlights}){
  const $=s=>document.querySelector(s)
  const dialog=$('#keys'),picker=$('#source'),field=$('#secret'),state=$('#keyState')
  const transport=$('#transport')
  const store=()=>deviceStore(getTelegram())
  const directory=$('#directory'),filter=$('#findSource')
  const make=(tag,text)=>{
    const el=document.createElement(tag)
    if(text)el.textContent=text
    return el
  }
  function tools(host,withCounts){
    const copy=guideCopy()
    host.replaceChildren()
    function fold(title){
      const d=make('details')
      d.append(make('summary',title))
      host.append(d)
      return d
    }
    const switches=fold(copy.access)
    switches.append(make('p',copy.notice))
    const usage=withCounts?fold(copy.counts):null
    feedGroups.forEach((ids,i)=>{
      switches.append(make('strong',copy.groups[i]))
      usage?.append(make('strong',copy.groups[i]))
      for(const id of ids){
        const label=make('label'),box=make('input')
        label.className='feedToggle'
        box.type='checkbox'
        box.checked=feedOn(id)
        box.onchange=()=>{
          try{setFeed(id,box.checked)}
          catch{box.checked=feedOn(id);noticeStorage.hidden=false;return}
          onChange(id)
          if(dialog.open)renderSourceChips()
        }
        label.append(box,make('span',feedNames[id]))
        switches.append(label)
        if(usage){
          const item=make('p')
          item.dataset.feed=id
          usage.append(item)
        }
      }
    })
    const noticeStorage=make('p',tr('Хранилище недоступно. Изменения не сохранены.','Storage is not available. Changes were not saved.'))
    noticeStorage.hidden=true
    switches.prepend(noticeStorage)
    if(usage)usage.ontoggle=()=>{
      if(!usage.open)return
      for(const el of usage.querySelectorAll('[data-feed]')){
        const id=el.dataset.feed,n=sessionRequests(id)
        el.textContent=feedNames[id]+' · '+n+(id==='rapid'?' · '+copy.units+' '+(2*n):'')
      }
    }
    const how=fold(copy.how)
    for(const step of copy.steps)how.append(make('p',step))
  }

  const sections=[...directory.querySelectorAll('details')]
  const grouped=[]
  const original=sections.filter(el=>!el.id)
  const groups=[
    [$('#guide-adsb'),...original.slice(0,3)],
    ['skylink','yandex','sky','rapid'].map(k=>$('#guide-'+k)),
    ['oag','extras','varmcp','var'].map(k=>$('#guide-'+k)),
    original.slice(3)
  ]
  for(const items of groups){
    const title=make('h3')
    $('#noSource').before(title,...items)
    grouped.push({title,items})
    for(const item of items){
      const id=({varmcp:'variflight_mcp',var:'variflight'})[item.id.slice(6)]||item.id.slice(6)
      if(!id)continue
      const note=make('p')
      note.dataset.benefit=id
      note.textContent=guideCopy().benefits[id]
      item.querySelector('summary').after(note)
    }
  }
  const directoryTools=make('section'),keyTools=make('section')
  directoryTools.className=keyTools.className='feedTools'
  filter.before(directoryTools)
  $('#sourceChips').before(keyTools)
  const probeAdsb=make('button','ADSB.lol · ICAO24')
  probeAdsb.type='button'
  probeAdsb.className='quiet'
  probeAdsb.onclick=()=>{directory.close();open('adsb')}
  $('#guide-adsb').append(probeAdsb)
  filter.oninput=()=>{
    const query=filter.value.toLowerCase().trim()
    for(const {title,items} of grouped){
      for(const item of items)item.hidden=!(title.textContent+' '+item.textContent).toLowerCase().includes(query)
      title.hidden=items.every(item=>item.hidden)
    }
    $('#noSource').hidden=sections.some(s=>!s.hidden)
  }
  $('#allSources').onclick=$('#guideOpen').onclick=()=>{
    const copy=guideCopy()
    tools(directoryTools,false)
    probeAdsb.hidden=!active('adsb')
    grouped.forEach(({title},i)=>title.textContent=copy.groups[i]||copy.setup)
    for(const note of directory.querySelectorAll('[data-benefit]'))note.textContent=copy.benefits[note.dataset.benefit]
    $('#guide-skylink p:not([data-benefit])').textContent=tr("Введите личный ключ Direct API, номер рейса и дату вылета.", "Enter your personal Direct API key, flight number and departure date.")
    filter.value='';filter.oninput()
    for(const section of sections)section.open=false
    directory.showModal();directory.scrollTop=0
  }
  let generation=0
  let pending=false
  const show=msg=>{state.textContent=msg}
  const isFlight=k=>k==='skylink'||k==='oag'||k==='rapid'||k==='variflight'||k==='variflight_mcp'
  const shortNames={skylink:'SkyLink',oag:'OAG',rapid:'AeroDataBox',variflight_mcp:'VariFlight MCP',variflight:'VariFlight API',yandex:'Яндекс Расписания',adsb:'ADSB.lol',sky:'OpenSky'}
  function renderSourceChips(){
    const host=$('#sourceChips')
    if(!host)return
    host.replaceChildren()
    const copy=guideCopy()
    const plain=make('small',copy.groups[0]+' · '+feedGroups[0].filter(feedOn).map(id=>feedNames[id]).join(', '))
    host.append(plain)
    for(const [index,ids] of feedGroups.entries()){
      if(!index)continue
      const options=ids.map(id=>Array.from(picker.options).find(o=>o.value===id)).filter(o=>o&&!o.disabled)
      if(!options.length)continue
      host.append(make('strong',copy.groups[index]))
      for(const opt of options){
      if(opt.disabled)continue
      const k=opt.value
      const ready=feedOn(k)&&(client.has(k)||Boolean(readLocalKeys()[k]?.key))
      const btn=document.createElement('button')
      btn.type='button'
      btn.className='sourceChip'+(k===picker.value?' is-active':'')+(ready?' is-ready':'')
      btn.setAttribute('role','tab')
      btn.setAttribute('aria-selected',String(k===picker.value))
      btn.textContent=(ready?'✓ ':'')+(shortNames[k]||opt.textContent)
      btn.onclick=()=>{
        if(picker.value===k)return
        picker.value=k
        display()
      }
      host.append(btn)
      }
    }
  }
  function badge(){
    const k=picker.value,has=client.has(k),secure=k==='adsb'?null:store(),rev=generation
    const label=k==='sky'?'Токен':'Ключ'
    const access=client.access(k)
    $('#keyBadge').classList.toggle('hasKey',access==='verified')
    $('#keyBadge').classList.toggle('failed',['rejected','denied','limited','unavailable'].includes(access))
    $('#sessionState').textContent=has?label+' применён в этом сеансе':k==='sky'||k==='adsb'?'Публичная проверка · без ключа':'Ключ не введён'
    field.placeholder=has?'••••••••  '+tr('Заменить ключ','Replace key'):''
    $('#keyBadge').dataset.access=access
    $('#apply').textContent='Применить'
    $('#accessState').textContent=client.info(k)
    const localSaved=readLocalKeys()[k]
    const savedLocalText=hasIosKeychain()
      ?tr('✓ Сохранён в Связке ключей iOS (Keychain)','✓ Saved in iOS Keychain')
      :'✓ Сохранён на этом устройстве (localStorage)'
    $('#savedState').textContent=k==='adsb'?'Запрос только по HEX':secure?'Проверяю копию на устройстве…':localSaved&&localSaved.key===client.forDevice(k)?savedLocalText:has?'До перезагрузки · на устройстве не сохранён':'В браузере ключ сохранится после «Применить»'
    if(secure)secure('getItem',k).then(v=>{
      if(rev!==generation||!dialog.open)return
      $('#savedState').textContent=!v?(localSaved?'✓ Сохранён локально (в Telegram копии нет)':'Копии в Telegram нет'):!has?'Сохранён в Telegram · автозагрузка…':v===client.forDevice(k)?'✓ Сохранён в Telegram на этом устройстве':'В Telegram сохранён другой ключ'
    }).catch(()=>{if(rev===generation)$('#savedState').textContent=localSaved?'✓ Сохранён локально':'Не удалось проверить хранилище Telegram'})
  }
  function describe(){
    const k=picker.value
    const ios=isNativeIos()
    const gwOpt=transport.querySelector('option[value="gateway"]')
    if(gwOpt){gwOpt.hidden=ios;gwOpt.disabled=ios}
    if(ios&&transport.value!=='direct')transport.value='direct'
    const help=transportHelp(k,transport.value==='direct',location.hostname,ios)
    transport.querySelector('option[value="direct"]').textContent=help.label
    $('#transportNote').textContent=help.text
    $('#transportNote').classList.toggle('directWarning',!ios&&transport.value==='direct')
  }
  let previousSource=''
  function showLinkBudget(){
    const host=$('#skyLinkBudget')
    if(!host)return
    const k=picker.value
    host.hidden=k!=='skylink'&&k!=='variflight_mcp'
    host.replaceChildren()
    if(host.hidden)return
    const isMcp=k==='variflight_mcp'
    let b
    try{b=isMcp?vfMcpBudget():skyLinkBudget()}catch{host.textContent=tr("Лимит исчерпан или источник временно на паузе.", "Limit reached or source temporarily paused.");return}
    const input=(name,value,min)=>{
      const label=document.createElement('label'),el=document.createElement('input')
      label.textContent=name
      el.type='number';el.min=min;el.max=9999999;el.step=1;el.value=value;el.required=true
      label.append(el);host.append(label);return el
    }
    const meter=document.createElement('progress')
    meter.max=b.limit;meter.value=Math.min(b.used,b.limit);meter.setAttribute('aria-label',isMcp?'VariFlight MCP':'SkyLink')
    host.append(meter)
    const limit=input(tr("Лимит на 30 дней", "30-day limit"),b.limit,1)
    const used=input(tr("Использовано на этом устройстве", "Used on this device"),b.used,0)
    const actions=document.createElement('div')
    actions.className='actions'
    if(isMcp){
      const preset=document.createElement('button')
      preset.type='button';preset.className='quiet';preset.textContent='5 000'
      preset.onclick=()=>{limit.value='5000'}
      actions.append(preset)
    }
    const save=document.createElement('button')
    save.type='button';save.textContent=tr('Применить','Apply')
    save.onclick=async()=>{
      if(!limit.reportValidity()||!used.reportValidity())return
      try{
        if(isMcp)setVfMcpBudget(limit.valueAsNumber,used.valueAsNumber)
        else await setSkyLinkBudget(limit.valueAsNumber,used.valueAsNumber)
        showLinkBudget()
      }catch{report(tr("Лимит исчерпан или источник временно на паузе.", "Limit reached or source temporarily paused."))}
    }
    actions.append(save)
    host.append(actions)
    if(isMcp){
      const inspectBtn=document.createElement('button')
      inspectBtn.type='button';inspectBtn.className='quiet'
      inspectBtn.textContent=tr("Проверить доступные инструменты MCP", "Check available MCP tools")
      const inspectOut=document.createElement('pre')
      inspectOut.style.cssText='white-space:pre-wrap;font:inherit;margin:.5rem 0 0'
      inspectOut.setAttribute('role','status')
      inspectBtn.onclick=async()=>{
        if(field.value&&!accept('variflight_mcp',report))return
        if(!client.has('variflight_mcp')){inspectOut.textContent=tr("Не удалось получить каталог инструментов MCP. Проверьте ключ и лимит.", "Could not load MCP tool catalog. Check your key and quota.");return}
        inspectBtn.disabled=true
        inspectOut.textContent=tr('Проверяю…','Checking…')
        try{
          const res=await client.mcpCatalog()
          inspectOut.textContent=res.data?.catalog?formatMcpCatalogReport(res.data.catalog):tr("Не удалось получить каталог инструментов MCP. Проверьте ключ и лимит.", "Could not load MCP tool catalog. Check your key and quota.")
        }finally{inspectBtn.disabled=false}
      }
      host.append(inspectBtn,inspectOut)
    }
  }
  globalThis.window?.addEventListener('skyobs-budget',()=>{if(picker.value==='skylink'||picker.value==='variflight_mcp')showLinkBudget()})
  function display(){
    showLinkBudget()
    generation++
    const k=picker.value,position=k==='sky'||k==='adsb'
    field.value=''
    transport.value=client.mode(k)
    describe()
    if(!position||!['sky','adsb'].includes(previousSource))$('#probeCode').value=''
    previousSource=k
    $('#customProbe').open=false
    $('#probeCode').maxLength=position?6:isFlight(k)?9:9
    $('#probeCode').placeholder=position?'ICAO24 · 406531':k==='variflight_mcp'?tr('Аэропорт IATA или рейс · TGD / TK2','Airport IATA or flight · TGD / TK2'):isFlight(k)?'Номер рейса · TK2':'IATA или маршрут · LED / SVO-LED'
    $('#probeDate').hidden=position
    $('#probeDate').value=today()
    const probeNumber=()=>k==='skylink'?$('#probeCode').value.trim().toUpperCase()||probeExample(k):probeExample(k)
    const updateProbe=()=>{
      const day=k==='skylink'&&$('#probeDate').value?' · '+$('#probeDate').value:''
      $('#quickProbe').textContent=tr('Проверить подключение','Test connection')+' · '+probeNumber()+day
    }
    $('#probeCode').oninput=updateProbe
    $('#probeDate').oninput=updateProbe
    updateProbe()
    $('#checkSource').textContent=k==='variflight_mcp'?tr('Проверить табло или рейс','Check board or flight'):isFlight(k)?'Проверить и найти рейс':position?'Проверить HEX':'Проверить вылеты'
    $('#cost').textContent=k==='variflight_mcp'?tr('Один запрос расходует лимит VariFlight MCP. Введите IATA аэропорта (TGD) для живого табло или номер рейса (TK2).','One request uses VariFlight MCP quota. Enter an airport IATA (TGD) for the live board or a flight number (TK2).'):isFlight(k)?'Один поиск расходует квоту вашего тарифа.':k==='yandex'?'Яндекс ищет по расписанию аэропортов (например, LED или SVO-LED). При наличии рейсов запрашивается баннер Яндекса.':'Поиск по бортовому адресу, а не по номеру рейса.'
    renderSourceChips()
    const guideId=k==='variflight_mcp'?'varmcp':k==='variflight'?'var':k
    const guide=$('#guide-'+guideId).cloneNode(true)
    guide.removeAttribute('id')
    guide.querySelector('button')?.remove()
    const benefit=guide.querySelector('[data-benefit]')
    if(benefit)benefit.textContent=guideCopy().benefits[k]
    if(k==='skylink'){guide.querySelector('p:not([data-benefit])').textContent=tr("Введите личный ключ Direct API, номер рейса и дату вылета.", "Enter your personal Direct API key, flight number and departure date.");$('#cost').textContent=tr("Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.", "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request.")}
    guide.querySelector('summary').textContent='Как подключить и проверить'
    $('#selectedGuide').replaceChildren(guide)
    $('#credentialFields').hidden=k==='adsb'
    $('#device').hidden=!store()||k==='adsb'
    $('#credential').textContent=({skylink:'SkyLink · x-api-key',oag:'OAG · Subscription Key',rapid:'AeroDataBox · X-RapidAPI-Key',variflight_mcp:tr('VariFlight MCP · Bearer-токен (vf_usr_…)','VariFlight MCP · Bearer token (vf_usr_…)'),variflight:tr('VariFlight API · X-API-Key (ai.variflight.com)','VariFlight API · X-API-Key (ai.variflight.com)'),sky:'OpenSky · временный access_token',yandex:'Яндекс Расписания · API-ключ'})[k]||''
    $('#skyTerms').hidden=k!=='sky';$('#skyRights').checked=false
    $('#adsbCredit').hidden=k!=='adsb'
    attribution($('#probeCredit'),null)
    show('')
    badge()
  }
  picker.onchange=display
  transport.onchange=()=>{
    const k=picker.value
    const effective=resolveTransportMode(transport.value)
    transport.value=effective
    client.replace(k,client.forDevice(k),effective)
    onChange(k);describe();badge();show('Способ подключения изменён для этой вкладки.')
  }
  function open(source){
    for(const option of picker.options)option.disabled=!active(option.value)
    if(source&&active(source))picker.value=source
    if(!active(picker.value))picker.value=Array.from(picker.options).find(o=>!o.disabled)?.value||''
    tools(keyTools,true)
    dialog.classList.toggle('noProviders',!picker.value)
    if(picker.value)display()
    else {
      field.value=''
      $('#sourceChips').replaceChildren()
      const modules=make('button',$('#builder .settingsHubTabs button')?.textContent||$('#buildTitle').textContent)
      modules.type='button'
      modules.onclick=()=>{dialog.close();$('#custom').click()}
      $('#sourceChips').append(modules)
    }
    dialog.showModal();dialog.scrollTop=0
  }
  $('#settings').onclick=()=>open()
  dialog.onclose=()=>{field.value='';state.textContent='';previousSource='';generation++}
  $('#cancelKeys').onclick=()=>dialog.close()
  $('#closeKeys').onclick=()=>{
    if(pending)return
    if(field.value.trim()&&!accept(picker.value,show)){field.focus();return}
    dialog.close()
  }
  function run(id,fn){
    $(id).onclick=async()=>{
      if(pending)return
      pending=true
      const rev=++generation,k=picker.value
      const valid=()=>generation===rev&&dialog.open
      const report=msg=>{if(valid())show(msg)}
      const controls=[...dialog.querySelectorAll('button:not(#cancelKeys),select,input')]
      controls.forEach(el=>el.disabled=true)
      attribution($('#probeCredit'),null)
      report('Проверяю…')
      try{await fn(k,report,valid)}
      catch{report((id==='#checkSource'||id==='#quickProbe')?'Не удалось обработать ответ источника.':'Проверьте значение и доступность хранилища Telegram.')}
      finally{pending=false;controls.forEach(el=>el.disabled=false);if(dialog.open)badge()}
    }
  }
  function accept(k,report){
    const v=field.value.trim()
    if(!v||!validKey(k,v)){report('Вставьте значение ключа без кавычек и заголовков.');return false}
    const effectiveMode=resolveTransportMode(transport.value)
    transport.value=effectiveMode
    client.replace(k,v,effectiveMode);field.value=''
    const rememberBox=$('#rememberKey')
    let savedMsg='Ключ применён для этой вкладки.'
    if(!rememberBox||rememberBox.checked){
      const localOk=saveLocalKey(k,v,effectiveMode)
      const sec=store()
      if(sec)sec('setItem',k,v).catch(()=>{})
      if(localOk)savedMsg=sec?'Ключ применён и сохранён в Telegram и на устройстве.':'Ключ применён и сохранён на этом устройстве.'
    }else{
      removeLocalKey(k)
    }
    onChange(k)
    renderSourceChips()
    report(savedMsg+' Проверка выполняется по отдельной кнопке.')
    return true
  }
  run('#apply',accept)
  run('#forget',(k,report)=>{client.clear(k);removeLocalKey(k);transport.value=client.mode(k);describe();field.value='';onChange(k);report('Ключ удалён из браузера и памяти вкладки.')})
  run('#persist',async(k,report)=>{
    if(field.value&&!accept(k,report))return
    if(!client.has(k))return report('Сначала введите ключ.')
    await store()('setItem',k,client.forDevice(k));report('Сохранено в Telegram на этом устройстве.')
  })
  run('#restore',async(k,report,valid)=>{
    const value=await store()('getItem',k)
    if(!valid())return
    if(!value)return report('На этом устройстве ключ не найден.')
    client.replace(k,value,transport.value);field.value='';onChange(k);report('Загружено из Telegram. Проверьте подключение.')
  })
  run('#erase',async(k,report)=>{
    client.clear(k);removeLocalKey(k);transport.value=client.mode(k);describe();field.value='';onChange(k)
    await store()('removeItem',k);report('Ключ удалён из Telegram, браузера и вкладки.')
  })
  const askKeySecret=(title,confirmTwice=false)=>new Promise(resolve=>{
    const dlg=document.createElement('dialog')
    dlg.className='inlinePromptDlg'
    const form=document.createElement('form')
    const h=document.createElement('h3');h.textContent=title
    const p1=document.createElement('input');p1.type='password';p1.autocomplete='off';p1.placeholder=tr('Пароль (от 12 символов)','Password (12+ chars)')
    form.append(h,p1)
    let p2=null
    if(confirmTwice){p2=document.createElement('input');p2.type='password';p2.autocomplete='off';p2.placeholder=tr('Повторите пароль','Repeat password');form.append(p2)}
    const err=document.createElement('small');err.className='muted';err.style.color='var(--err)';err.hidden=true
    form.append(err)
    const acts=document.createElement('div');acts.className='actions'
    const ok=document.createElement('button');ok.type='submit';ok.textContent=tr('Продолжить','Continue')
    const cancel=document.createElement('button');cancel.type='button';cancel.className='quiet';cancel.textContent=tr('Отмена','Cancel')
    acts.append(ok,cancel);form.append(acts);dlg.append(form)
    let done=false
    const finish=v=>{if(done)return;done=true;dlg.close();dlg.remove();resolve(v)}
    cancel.onclick=()=>finish(null)
    dlg.oncancel=e=>{e.preventDefault();finish(null)}
    form.onsubmit=e=>{
      e.preventDefault()
      if(confirmTwice&&p1.value.length<12){err.textContent=tr('Пароль должен быть не короче 12 символов.','Password must be at least 12 characters.');err.hidden=false;return}
      if(confirmTwice&&p1.value!==p2.value){err.textContent=tr('Пароли не совпадают.','Passwords do not match.');err.hidden=false;return}
      if(!p1.value){err.textContent=tr('Введите пароль.','Enter password.');err.hidden=false;return}
      finish(p1.value)
    }
    document.body.append(dlg);dlg.showModal();p1.focus()
  })
  if($('#exportKeys'))$('#exportKeys').onclick=async()=>{
    const saved=readLocalKeys()
    const payload={}
    for(const src of PERSIST_SOURCES){
      const key=client.has(src)?client.forDevice(src):saved[src]?.key
      if(key&&validKey(src,key))payload[src]={key,mode:client.has(src)?client.mode(src):(saved[src]?.mode||'gateway')}
    }
    const count=Object.keys(payload).length
    if(!count)return show('Нет ключей для выгрузки. Сначала примените хотя бы один ключ.')
    const pass=await askKeySecret(tr('Пароль для шифрования .skyobs-keys','Password to encrypt .skyobs-keys'),true)
    if(pass===null)return
    try{
      show('Шифрование ключей…')
      const bytes=await encodeApiKeys(payload,pass)
      await downloadOrShareFile(bytes,'SkyObs-keys.skyobs-keys','application/octet-stream')
      show('✓ Файл .skyobs-keys сохранён (ключей: '+count+'). Его можно загружать повторно в браузер и Telegram.')
    }catch{show('Не удалось зашифровать файл ключей.')}
  }
  if($('#keysFile'))$('#keysFile').onchange=async()=>{
    const file=$('#keysFile').files?.[0];$('#keysFile').value=''
    if(!file)return
    const pass=await askKeySecret(tr('Пароль от файла .skyobs-keys','Password for .skyobs-keys file'),false)
    if(!pass)return
    try{
      show('Расшифровка ключей…')
      const imported=await decodeApiKeys(new Uint8Array(await file.arrayBuffer()),pass)
      applyImportedKeys(imported,true)
    }catch(e){
      show(e?.message==='format'?'Файл не похож на архив ключей .skyobs-keys.':'Не удалось расшифровать ключи. Проверьте пароль.')
    }
  }
  const collectKeys=()=>{
    const saved=readLocalKeys()
    const payload={}
    for(const src of PERSIST_SOURCES){
      const key=client.has(src)?client.forDevice(src):saved[src]?.key
      if(key&&validKey(src,key))payload[src]={key,mode:resolveTransportMode(client.has(src)?client.mode(src):(saved[src]?.mode||defaultTransportMode()))}
    }
    return payload
  }
  const applyImportedKeys=(imported,markOk=false)=>{
    const sec=store()
    const rememberBox=$('#rememberKey')
    const shouldPersist=!rememberBox||rememberBox.checked
    const loaded=[]
    for(const [src,entry] of Object.entries(imported||{})){
      if(!PERSIST_SOURCES.includes(src)||!entry?.key||!validKey(src,entry.key))continue
      const mode=resolveTransportMode(entry.mode)
      client.replace(src,entry.key,mode)
      if(shouldPersist){
        saveLocalKey(src,entry.key,mode)
        if(sec)sec('setItem',src,entry.key).catch(()=>{})
      }
      onChange(src)
      loaded.push(providerLabels[src]||src)
    }
    if(!loaded.length)return show('В файле не найдено подходящих ключей.')
    if(dialog.open)display()
    show((markOk?'✓ ':'')+'Загружено ключей: '+loaded.length+' ('+loaded.join(', ')+')'+(shouldPersist?' · сохранено на устройстве.':'.'))
  }
  if($('#exportKeysPlain'))$('#exportKeysPlain').onclick=async()=>{
    const payload=collectKeys()
    const count=Object.keys(payload).length
    if(!count)return show('Нет ключей для выгрузки. Сначала примените хотя бы один ключ.')
    if(!confirm(uiFormat(tr('Внимание: ключи будут сохранены в открытом виде (JSON без пароля)!\nНе пересылайте файл в открытых чатах и удалите его после импорта клиентом.\n\nВыгрузить ключей: %1$s?','Warning: the keys will be saved unencrypted (JSON without a password)!\nDo not send the file in open chats, and delete it once the client has imported it.\n\nKeys to export: %1$s. Continue?'),count)))return
    await downloadOrShareFile(JSON.stringify({format:'skyobs-keys-plain-1',keys:payload},null,2),'SkyObs-client-keys.json','application/json')
    show('Открытый JSON ключей сохранён ('+count+'). Удалите файл после передачи клиенту.')
  }
  if($('#keysPlainFile'))$('#keysPlainFile').onchange=async()=>{
    const file=$('#keysPlainFile').files?.[0];$('#keysPlainFile').value=''
    if(!file)return
    if(file.size>65536)return show('Файл слишком большой для архива ключей.')
    try{
      const data=JSON.parse(await file.text())
      const map=data?.format==='skyobs-keys-plain-1'&&data?.keys?data.keys:data
      applyImportedKeys(map)
    }catch{show('Не удалось прочитать JSON-файл ключей.')}
  }
  const probe=async(k,report,valid,quick)=>{
    if(k==='sky'&&!$('#skyRights').checked)return report('Проверьте условия использования OpenSky. Для публичного наблюдения выберите ADSB.lol.')
    if(field.value&&!accept(k,report))return
    const typed=$('#probeCode').value.trim().toUpperCase()
    const id=quick&&(k!=='skylink'||!typed)?probeExample(k):typed
    const date=quick&&k!=='skylink'?today():$('#probeDate').value
    if(!id)return report(isFlight(k)?'Укажите номер рейса.':k==='yandex'?'Введите код аэропорта (LED) или маршрут (SVO-LED).':'Введите шестизначный HEX.')
    report('Проверяю '+providerLabels[k]+'…')
    const isMcpStation=k==='variflight_mcp'&&/^[A-Z]{3}$/.test(id)
    const routeMatch=k==='yandex'?id.match(/^([A-Z]{3})\s*[-–—/\s→>]+\s*([A-Z]{3})$/):null
    const yandexStation=routeMatch?routeMatch[1]:id
    const args=isMcpStation?{station:id,date,event:'departure'}:isFlight(k)?{date,number:id}:k==='yandex'?{station:yandexStation,date,event:'departure'}:{hex:id.toLowerCase()}
    let result=await client.run(k,args)
    if(k==='variflight_mcp'&&result.error==='vfmcp_storage'&&valid()){
      const proceed=typeof globalThis.confirm==='function'&&globalThis.confirm(tr(
        'Не удалось проверить локальный счётчик VariFlight MCP. Выполнить этот ручной запрос без учёта лимита?',
        'Could not verify the local VariFlight MCP counter. Run this manual request without quota tracking?',
      ))
      if(proceed)result=await client.run(k,{...args,allowUnmeteredManual:true})
    }
    if(!valid())return
    const localDay=k==='skylink'&&date?new Date(date+'T12:00Z').toLocaleDateString(intlLocale(getWebLang()),{timeZone:'UTC'}):''
    if(k==='skylink'&&result.data?.skyLinkIssue)return report([id,localDay,(skyLinkFeedback(result.data.skyLinkIssue)+(result.data.skyLinkRoute?' · '+result.data.skyLinkRoute:''))].join(' · '))
    if(k==='skylink'&&(result.status===404||result.data?.rows?.length===0))
      return report(['SkyLink','HTTP '+result.status,id,localDay].join(' · ')+'\n'+tr('Рейс не найден. Проверьте дату вылета по времени аэропорта отправления.','No matching flight. Check the local departure date.'))
    if(result.error)return report(explain(k,result,client.mode(k)))
    const data=result.data
    if(isMcpStation){
      const count=(data.rows||[]).length
      if(!count)return report(tr('VariFlight MCP ответил. На живом табло ','VariFlight MCP responded. The live board for ')+id+tr(' сейчас нет вылетов.',' has no departures right now.'))
      const sample=(data.rows||[]).slice(0,5).map(r=>[r.number,r.from+' → '+r.to,r.status].filter(Boolean).join(' · ')).join('\n')
      return report(tr('VariFlight MCP · живое табло ','VariFlight MCP · live board ')+id+' ('+count+')\n'+sample)
    }
    if(isFlight(k)){
      if(quick&&k==='skylink'){
        const row=data.rows[0]
        return report([row.number,row.from+' → '+row.to,new Date(date+'T12:00Z').toLocaleDateString(intlLocale(getWebLang()),{timeZone:'UTC'}),statusLabel(row.status,getWebLang())].filter(Boolean).join(' · '))
      }
      if(quick)return report(tr('Источник ответил. Подключение работает.','Source responded. Connection verified.'))
      if(!data.rows.length)return report('Доступ подтверждён. На эту дату совпадений нет.')
      dialog.close()
      onFlights(k,args,data.rows)
    }else if(k==='yandex'){
      if(routeMatch){
        const filtered=(data.list||[]).filter(item=>String(item.to||'').toUpperCase()===routeMatch[2]||String(item.title||'').toUpperCase().includes(routeMatch[2]))
        report(boardText({...data,list:filtered},routeMatch[1]+' → '+routeMatch[2]))
        attribution($('#probeCredit'),filtered.length?data:null)
      }else{
        report(boardText(data,id));attribution($('#probeCredit'),data.list.length?data:null)
      }
    }else report(positionText(k,data))
  }
  run('#checkSource',(k,report,valid)=>probe(k,report,valid,false))
  run('#quickProbe',(k,report,valid)=>probe(k,report,valid,true))
  // Auto-load saved keys once on page startup (Keychain / localStorage first, then Telegram SecureStorage).
  const hydrateFromMap=map=>{
    for(const [k,entry] of Object.entries(map||{})){
      if(active(k)&&entry?.key&&validKey(k,entry.key)&&!client.has(k)){
        try{client.replace(k,entry.key,resolveTransportMode(entry.mode));onChange(k)}catch{}
      }
    }
    if(dialog.open){renderSourceChips();badge()}
  }
  hydrateFromMap(readLocalKeys())
  globalThis.window?.addEventListener?.('skyobs-ios-keys-ready',ev=>{
    hydrateFromMap(ev?.detail?.keys||readLocalKeys())
  })
  const initialSecure=store()
  if(initialSecure){
    for(const k of PERSIST_SOURCES){
      if(!active(k))continue
      initialSecure('getItem',k).then(v=>{
        if(v&&validKey(k,v)&&!client.has(k)){
          try{
            const m=resolveTransportMode(client.mode(k)||defaultTransportMode())
            client.replace(k,v,m)
            saveLocalKey(k,v,m)
            onChange(k)
          }catch{}
        }
      }).catch(()=>{})
    }
  }
  return {open,clearInactive(){
    for(const k of Object.keys(providerLabels))if(!active(k))client.clear(k)
  }}
}

export function probeExample(k){
  if(k==='adsb'||k==='sky')return '406531'
  if(k==='variflight_mcp')return 'TGD'
  return k==='yandex'?'LED':'TK2'
}
