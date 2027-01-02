import {feedOn,trackRequest,guideCopy} from './feed-settings.mjs'
import {uiFormat} from './i18n.mjs'
import {personalRequest,personalVersion,requestFor,validKey,endpointNames,MCP_CATALOG_GROUPS} from './personal-api.mjs'
import {flight} from './model.mjs'
import {flightStage,hasConfirmedDeparture,hasConfirmedLanding} from './normalize.mjs'
import {getWebLang,tr} from './i18n.mjs'
import {defaultTransportMode,isNativeIos,resolveTransportMode} from './ios-bridge.mjs'
import {mirrorIosStorage} from './storage-io.mjs'

export const providerLabels={skylink:'SkyLink',oag:'OAG Flight Info',rapid:'AeroDataBox',get yandex(){return tr('Яндекс Расписания','Yandex Schedules')},sky:'OpenSky',adsb:'ADSB.lol',variflight:'VariFlight API',variflight_mcp:'VariFlight MCP'}
const viaLabel=mode=>mode==='direct'?tr('напрямую','directly'):tr('через SkyObs','via SkyObs')
const session=()=>({key:'',mode:resolveTransportMode(defaultTransportMode()),items:new Map(),last:null,calls:[],retry:0})
const unavailable=(status,error)=>({status,error})
const measured=(data,t)=>({...data,checkedAt:t})

function validateResult(provider,payload,args){
  const data=payload.data
  if(!data||typeof data!=='object')return false
  if(provider==='sky'||provider==='adsb')return data.position===null||
    [data.position?.lat,data.position?.lon,data.position?.at].every(Number.isFinite)
  if(provider==='skylink'&&args.reg)return data.hex===null||/^[0-9a-f]{6}$/.test(data.hex)
  if(provider==='yandex')return Array.isArray(data.list)&&data.list.every(x=>typeof x?.number==='string'&&typeof x.time==='string')
  if(provider==='variflight_mcp'&&args.insight){
    if(args.insight==='catalog')return typeof data.plans==='object'&&(!data.catalog||(Number.isFinite(data.catalog.total)&&Array.isArray(data.catalog.tools)))
    if(!data.facts||typeof data.facts!=='object')return false
    if(data.track!=null){
      if(!Array.isArray(data.track.points)||data.track.points.length>120)return false
      if(!data.track.points.every(p=>p&&Number.isFinite(p.lat)&&p.lat>=-90&&p.lat<=90&&Number.isFinite(p.lon)&&p.lon>=-180&&p.lon<=180))return false
    }
    if(data.flights!=null){
      if(!Array.isArray(data.flights)||data.flights.length>8)return false
      if(!data.flights.every(f=>f&&typeof f.number==='string'&&f.number.length<=12&&(f.statusKey==null||typeof f.statusKey==='string')))return false
    }
    if(data.strategy!=null){
      if(typeof data.strategy!=='object'||!Array.isArray(data.strategy.highlights)||data.strategy.highlights.length>6)return false
      if(!data.strategy.highlights.every(h=>typeof h==='string'&&h.length<=200))return false
      if(data.strategy.guideUrl!=null&&(typeof data.strategy.guideUrl!=='string'||!/^https:\/\//i.test(data.strategy.guideUrl)||data.strategy.guideUrl.length>240))return false
    }
    return true
  }
  if(!Array.isArray(data.rows))return false
  try{
    const expectedSources=provider==='skylink'?['SkyLink']:provider==='rapid'?['AeroDataBox']:provider==='variflight'||provider==='variflight_mcp'?['VariFlight','VariFlight MCP','VariFlight API']:['OAG']
    return data.rows.every(row=>expectedSources.includes(row.source)&&
      typeof row.status==='string'&&flight(row).number===row.number)
  }catch{return false}
}
async function requestGateway(provider,args,key,fetcher){
  if(isNativeIos())return unavailable(503,'ios_direct_only')
  const headers={'Content-Type':'application/json'}
  if(key)headers.Authorization='Bearer '+key
  const ctrl=new AbortController()
  const timer=setTimeout(()=>ctrl.abort(),26000)
  try{
    const r=await fetcher('/api/v1/'+provider,{method:'POST',headers,body:JSON.stringify(args),credentials:'omit',
      cache:'no-store',mode:'same-origin',redirect:'error',referrerPolicy:'strict-origin',signal:ctrl.signal})
    const data=await r.json().catch(()=>null)
    if(!data||data.version!==personalVersion||data.status!==r.status)return unavailable(r.ok?502:r.status,'gateway_response')
    if(!r.ok)return data
    if(!validateResult(provider,data,args))return unavailable(502,'format')
    return data
  }catch{return unavailable(ctrl.signal.aborted?504:503,ctrl.signal.aborted?'gateway_timeout':'gateway_network')}
  finally{clearTimeout(timer)}
}

// Single page session. Credentials are separate from the non-secret cache identifier.
// One submit, one provider. No automatic retries, including after a CORS failure.
const linkQuotaKey='skyobs.skylink.budget.v1'
const linkWindow=30*86400000
export function skyLinkBudget(now=Date.now(),store=globalThis.localStorage){
  const saved=JSON.parse(store?.getItem(linkQuotaKey)||'{}')
  const limit=Number.isSafeInteger(saved.limit)&&saved.limit>0?saved.limit:1000
  const start=saved.start??null
  const cycles=start===null?0:Math.max(0,Math.floor((now-start)/linkWindow))
  return {start:start===null?null:start+cycles*linkWindow,limit,used:cycles?0:saved.used||0,next:saved.next||0}
}
function writeLinkBudget(b,store){
  if(!store)throw Error('storage')
  const json=JSON.stringify(b)
  store.setItem(linkQuotaKey,json)
  if(store===globalThis.localStorage)mirrorIosStorage(linkQuotaKey,json)
  globalThis.window?.dispatchEvent(new Event('skyobs-budget'))
}
function linkLock(action){
  return globalThis.navigator?.locks?.request?globalThis.navigator.locks.request(linkQuotaKey,action):action()
}
export function setSkyLinkBudget(limit,used,now=Date.now(),store=globalThis.localStorage){
  if(!Number.isSafeInteger(limit)||limit<1||limit>9999999||!Number.isSafeInteger(used)||used<0)throw Error('budget')
  return linkLock(()=>{
    const b=skyLinkBudget(now,store)
    writeLinkBudget({...b,limit,used,start:b.start??(used?now:null)},store)
  })
}
export function skyLinkAvailable(now=Date.now(),store){
  try{
    store??=globalThis.localStorage
    const b=skyLinkBudget(now,store)
    return Boolean(store)&&b.used<b.limit&&b.next<=now
  }catch{return false}
}
// No flight numbers, passenger details or credentials in the budget journal.
export async function skyLinkAttempt(key,now,store){
  try{
    store??=globalThis.localStorage
    const id='skyobs.skylink.stages.v1'
    const digest=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(key))
    const token=Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,'0')).join('')
    const recent=()=>Object.fromEntries(Object.entries(JSON.parse(store.getItem(id)||'{}')).filter(([,at])=>now-at<2*86400000))
    if(recent()[token])return null
    return ()=>{try{store.setItem(id,JSON.stringify({...recent(),[token]:now}))}catch{}}
  }catch{return null}
}
async function countedSkyLink(request,clock,store){
  try{
    store??=globalThis.localStorage
    const ok=await linkLock(()=>{
      const now=clock(),b=skyLinkBudget(now,store)
      if(b.used>=b.limit||b.next>now)return false
      writeLinkBudget({...b,start:b.start??now,used:b.used+1,next:now+1000},store)
      return true
    })
    if(!ok)return unavailable(429,'skylink_budget')
    const result=await request()
    if(result.status===401||result.status===429)await linkLock(()=>{
      const b=skyLinkBudget(clock(),store)
      if(result.status===401)b.used=Math.max(0,b.used-1)
      else b.next=Math.max(b.next,clock()+Math.max(1,result.retry||60)*1000)
      writeLinkBudget(b,store)
    })
    return result
  }catch{return unavailable(503,'storage')}
}
const vfQuotaKey='skyobs.vfmcp.budget.v1'
let vfLocalChain=Promise.resolve()
function vfLock(action){
  const run=()=>{
    const next=vfLocalChain.then(action,action)
    vfLocalChain=next.then(()=>{},()=>{})
    return next
  }
  return globalThis.navigator?.locks?.request?globalThis.navigator.locks.request(vfQuotaKey,run):run()
}
export function vfMcpBudget(now=Date.now(),store=globalThis.localStorage){
  let saved={}
  try{saved=JSON.parse(store?.getItem(vfQuotaKey)||'{}')}catch{}
  const limit=Number.isSafeInteger(saved.limit)&&saved.limit>0?saved.limit:100
  const start=saved.start??null
  const cycles=start===null?0:Math.max(0,Math.floor((now-start)/linkWindow))
  return {start:start===null?null:start+cycles*linkWindow,limit,used:cycles?0:saved.used||0}
}
export function vfMcpAvailable(now=Date.now(),store=globalThis.localStorage){
  try{
    if(!store||typeof store.getItem!=='function'||typeof store.setItem!=='function')return false
    const raw=store.getItem(vfQuotaKey)
    if(raw!=null)JSON.parse(raw)
    const b=vfMcpBudget(now,store)
    return b.used<b.limit
  }catch{return false}
}
export function setVfMcpBudget(limit,used,now=Date.now(),store=globalThis.localStorage){
  if(!Number.isSafeInteger(limit)||limit<1||limit>9999999||!Number.isSafeInteger(used)||used<0)throw Error('budget')
  if(!store)throw Error('storage')
  const b=vfMcpBudget(now,store)
  const json=JSON.stringify({...b,limit,used,start:b.start??(used?now:null)})
  store.setItem(vfQuotaKey,json)
  if(store===globalThis.localStorage)mirrorIosStorage(vfQuotaKey,json)
  globalThis.window?.dispatchEvent(new Event('skyobs-budget'))
}
function createMemoryStore(){
  const m=new Map()
  return {getItem:k=>m.has(k)?m.get(k):null,setItem:(k,v)=>m.set(k,String(v)),removeItem:k=>m.delete(k)}
}
function resolveVfStore(store,hasExplicit){
  if(hasExplicit)return store
  const ls=globalThis.localStorage
  if(ls&&typeof ls.getItem==='function'&&typeof ls.setItem==='function')return ls
  // In real browsers / WebViews / iOS (window present), missing localStorage must fail closed.
  if(typeof globalThis.window!=='undefined')return null
  return null
}
async function reserveVfMcpCall(clock,store,{allowUnmeteredManual=false,hasExplicitStore=false}={}){
  return vfLock(()=>{
    try{
      const target=resolveVfStore(store,hasExplicitStore)
      if(!target||typeof target.getItem!=='function'||typeof target.setItem!=='function'){
        return allowUnmeteredManual?{ok:true,reserved:false,unmetered:true}:{ok:false,reserved:false,storageError:true}
      }
      const raw=target.getItem(vfQuotaKey)
      if(raw!=null)JSON.parse(raw)
      const now=clock(),b=vfMcpBudget(now,target)
      if(b.used>=b.limit)return {ok:false,reserved:false,storageError:false}
      const json=JSON.stringify({...b,start:b.start??now,used:b.used+1})
      target.setItem(vfQuotaKey,json)
      if(target===globalThis.localStorage)mirrorIosStorage(vfQuotaKey,json)
      globalThis.window?.dispatchEvent(new Event('skyobs-budget'))
      return {ok:true,reserved:true,storageError:false}
    }catch{
      return allowUnmeteredManual?{ok:true,reserved:false,unmetered:true}:{ok:false,reserved:false,storageError:true}
    }
  })
}
async function refundVfMcpCall(clock,store,{hasExplicitStore=false}={}){
  return vfLock(()=>{
    try{
      const target=resolveVfStore(store,hasExplicitStore)
      if(!target||typeof target.getItem!=='function'||typeof target.setItem!=='function')return
      const now=clock(),b=vfMcpBudget(now,target)
      const json=JSON.stringify({...b,used:Math.max(0,b.used-1)})
      target.setItem(vfQuotaKey,json)
      if(target===globalThis.localStorage)mirrorIosStorage(vfQuotaKey,json)
      globalThis.window?.dispatchEvent(new Event('skyobs-budget'))
    }catch{}
  })
}
export function skyLinkStage(r,now){
  if(!r||r.demo||r.timeUnknown)return null
  const stage=flightStage(r,now)
  if(stage==='CANCELED'||stage==='DIVERTED')return null
  if(stage==='ARRIVED'||hasConfirmedLanding(r,now)){
    const t=r.arr?.actual&&Number.isFinite(r.arr.time)?r.arr.time
      :(Number.isFinite(r.arrActual)?r.arrActual
      :(Number.isFinite(r.statusUpdatedAt)?r.statusUpdatedAt
      :(Number.isFinite(r.updated)?r.updated:(r.arr?.time??r.arrival))))
    return !r.baggage&&Number.isFinite(t)&&now>=t&&now-t<=2100000?'belt':null
  }
  const departed=hasConfirmedDeparture(r,now)
  const dep=(r.dep?.time||r.depEstimate||r.departure)-now,arr=(r.arr?.time||r.arrEstimate||r.arrival)-now
  if(!departed&&dep>1800000&&dep<=7200000&&!r.gate)return 'gate'
  if(!departed&&dep>=-1200000&&dep<=1800000)return 'departure'
  if(departed&&arr>0&&arr<=2700000)return 'arrival'
  if(departed&&arr>=-2100000&&arr<=0&&!r.baggage)return 'belt'
  return null
}

export function createPersonalClient(fetcher=fetch,clock=Date.now,budgetStore){
  const hasExplicitStore=arguments.length>=3
  const effectiveBudgetStore=hasExplicitStore
    ?budgetStore
    :(typeof globalThis.window==='undefined'&&!globalThis.localStorage?createMemoryStore():undefined)
  const effectiveHasExplicit=hasExplicitStore||effectiveBudgetStore!==undefined
  const accounts=new Map(endpointNames.map(name=>[name,session()]))
  const insightMemo=new Map()
  const insightMemoKey=(kind,params)=>{
    if(['operations','brief','strategy'].includes(kind))return [kind,params?.station||''].join('|')
    if(kind==='plan_b')return [kind,params?.date||'',params?.from||'',params?.to||''].join('|')
    if(kind==='rotation'||kind==='rotation_reg')return [kind,params?.number||'',params?.date||'',params?.reg||''].join('|')
    return [kind,params?.number||'',params?.date||'',params?.from||'',params?.to||''].join('|')
  }
  function replace(provider,key,mode){
    const old=accounts.get(provider)
    if(!old||!['gateway','direct'].includes(mode)||key&&!validKey(provider,key))throw Error('credential')
    const effectiveMode=resolveTransportMode(mode)
    if(old.key===key&&old.mode===effectiveMode)return
    const fresh=session()
    if(old.key===key){fresh.calls=old.calls;fresh.retry=old.retry}
    old.items.clear()
    if(provider==='variflight_mcp')insightMemo.clear()
    accounts.set(provider,{...fresh,key,mode:effectiveMode})
  }
  async function run(provider,args){
    const s=accounts.get(provider)
    if(!s)return unavailable(400,'endpoint')
    if(!feedOn(provider))return unavailable(403,'disabled')
    const allowUnmeteredManual=Boolean(args?.allowUnmeteredManual)
    const reqArgs=args&&typeof args==='object'&&Object.hasOwn(args,'allowUnmeteredManual')
      ?Object.fromEntries(Object.entries(args).filter(([k])=>k!=='allowUnmeteredManual'))
      :args
    const valid=requestFor(provider,reqArgs,s.key)
    if(valid.error)return valid
    const t=clock()
    for(const [k,v] of s.items)if(v.until<=t)s.items.delete(k)
    const id=valid.q&&provider.startsWith('variflight')?JSON.stringify(valid.q):valid.url
    const prior=s.items.get(id)
    if(prior){
      const value=await prior.task
      if(s!==accounts.get(provider))return unavailable(409,'changed')
      if(!value.error)s.last=value
      return {...value,cached:true}
    }
    if(reqArgs.insight&&s.blocked)return s.blocked
    if(reqArgs.insight&&globalThis.navigator?.onLine===false)return unavailable(503,'offline')
    s.calls=s.calls.filter(time=>time>t-60000)
    if(t<s.retry||s.calls.length>=5)return {status:429,error:'local_limit',retry:Math.max(1,Math.ceil(((s.retry>t?s.retry:s.calls[0]+60000)-t)/1000))}
    const task=(async ()=>{
      let vfReserved=false
      if(provider==='variflight_mcp'){
        const resv=await reserveVfMcpCall(clock,effectiveBudgetStore,{allowUnmeteredManual,hasExplicitStore:effectiveHasExplicit})
        if(!resv.ok)return measured(resv.storageError?unavailable(503,'vfmcp_storage'):unavailable(429,'vfmcp_budget'),clock())
        vfReserved=resv.reserved
      }
      if(s!==accounts.get(provider)||!feedOn(provider)){
        if(vfReserved)await refundVfMcpCall(clock,effectiveBudgetStore,{hasExplicitStore:effectiveHasExplicit})
        return measured(!feedOn(provider)?unavailable(403,'disabled'):unavailable(409,'changed'),clock())
      }
      s.calls.push(t)
      const useDirect=isNativeIos()||s.mode==='direct'
      const send=()=>!trackRequest(provider)?unavailable(403,'disabled'):useDirect?personalRequest(provider,reqArgs,s.key,fetcher):requestGateway(provider,reqArgs,s.key,fetcher)
      const raw=await (provider==='skylink'?countedSkyLink(send,clock,budgetStore):send())
      const value=measured(raw,clock())
      if(vfReserved&&(value.status===401||value.error==='disabled'||value.error==='local_limit')){
        await refundVfMcpCall(clock,effectiveBudgetStore,{hasExplicitStore:effectiveHasExplicit})
      }
      return value
    })()
    const entry={task,until:Infinity}
    s.items.set(id,entry)
    const value=await task
    if(s!==accounts.get(provider))return unavailable(409,'changed')
    if(reqArgs.insight&&[401,403].includes(value.status))s.blocked=value
    if(value.status===429&&value.error!=='skylink_budget')s.retry=clock()+Math.max(1,value.retry||60)*1000
    if(value.error)s.items.delete(id)
    else if(reqArgs.insight){
      const ttl=reqArgs.insight==='track'||reqArgs.insight==='track_line'?300000
        :reqArgs.insight==='plan_b'||reqArgs.insight==='rotation'||reqArgs.insight==='rotation_reg'?900000
        :reqArgs.insight==='operations'||reqArgs.insight==='brief'?1800000
        :86400000
      entry.until=clock()+ttl
      if(reqArgs.insight!=='catalog'&&value.data?.facts)insightMemo.set(insightMemoKey(reqArgs.insight,reqArgs),{facts:value.data.facts,until:entry.until})
    }
    else entry.until=clock()+(provider==='skylink'&&reqArgs.reg?86400000:['sky','adsb'].includes(provider)?15000:provider==='rapid'?120000:60000)
    s.last=value
    return value
  }
  return {
    run,replace,
    async mcpCatalog(){
      const provider='variflight_mcp',account=accounts.get(provider)
      if(!account.key||!feedOn(provider))return unavailable(403,'disabled')
      return run(provider,{insight:'catalog'})
    },
    async insight(kind,params){
      const provider='variflight_mcp',account=accounts.get(provider)
      if(!account.key||!feedOn(provider))return unavailable(403,'disabled')
      const catalog=await run(provider,{insight:'catalog'})
      if(account!==accounts.get(provider))return unavailable(409,'changed')
      const plans=catalog.data?.plans||{}
      const clean={}
      for(const k of ['station','number','date','from','to','reg','country']){
        if(typeof params?.[k]==='string'&&params[k].trim())clean[k]=params[k].trim()
      }
      const attempts=[]
      if(kind==='track'){
        if(plans.track)attempts.push('track')
        if(plans.track_line)attempts.push('track_line')
      }else if(kind==='rotation'){
        if(plans.rotation)attempts.push('rotation')
        if(clean.reg&&plans.rotation_reg)attempts.push('rotation_reg')
      }else if(plans[kind]){
        attempts.push(kind)
      }
      if(!attempts.length)return catalog.error?catalog:unavailable(422,'unsupported')
      let lastRes=null
      for(const resolvedKind of attempts){
        const plan=plans[resolvedKind]
        let reqArgs
        if(resolvedKind==='strategy'){
          reqArgs={...(clean.station?{station:clean.station}:{}),...(clean.country?{country:clean.country}:{}),insight:resolvedKind,plan}
        }else if(resolvedKind==='operations'||resolvedKind==='brief'){
          reqArgs={station:clean.station||'',insight:resolvedKind,plan}
        }else if(resolvedKind==='plan_b'){
          reqArgs={from:clean.from||'',to:clean.to||'',date:clean.date||'',...(clean.number?{number:clean.number}:{}),insight:resolvedKind,plan}
        }else if(resolvedKind==='rotation_reg'){
          reqArgs={reg:clean.reg||'',date:clean.date||'',insight:resolvedKind,plan}
        }else{
          reqArgs={number:clean.number||'',from:clean.from||'',to:clean.to||'',date:clean.date||'',insight:resolvedKind,plan}
        }
        const res=await run(provider,reqArgs)
        lastRes=res
        const d=res.data
        const hasData=Boolean(d&&((d.track?.points?.length)||(d.flights?.length)||(d.strategy&&(d.strategy.highlights?.length||d.strategy.guideUrl))||(d.facts&&Object.keys(d.facts).length)))
        if(hasData||attempts.length===1)return res
      }
      return lastRes
    },
    peekInsight(kind,params){
      const hit=insightMemo.get(insightMemoKey(kind,params))
      return hit&&hit.until>clock()?hit.facts:null
    },
    has:provider=>!!accounts.get(provider)?.key,
    // Used only for Telegram SecureStorage on explicit user action.
    forDevice:provider=>accounts.get(provider)?.key||'',
    mode:provider=>accounts.get(provider)?.mode,
    clear(provider){const old=accounts.get(provider);old?.items.clear();if(provider==='variflight_mcp')insightMemo.clear();accounts.set(provider,session())},
    access(provider){
      const s=accounts.get(provider)
      if(!s.key&&!['sky','adsb'].includes(provider))return 'missing'
      if(!s.last)return 'unchecked'
      if(!s.last.error)return 'verified'
      if(s.last.error==='provider'&&s.last.status===401)return 'rejected'
      if(s.last.error==='provider'&&s.last.status===403)return 'denied'
      return s.last.status===429?'limited':'unavailable'
    },
    info(provider){
      const s=accounts.get(provider)
      const path=viaLabel(s.mode)
      if(!s.last)return tr('Доступ ещё не проверен','Access not checked yet')+' · '+path
      const stamp=new Date(s.last.checkedAt).toLocaleTimeString(getWebLang()==='ru'?'ru':(getWebLang()==='en'?'en-GB':getWebLang()),{hour:'2-digit',minute:'2-digit'})
      const last=s.last
      const label=last.error?
        ({rejected:tr('Ключ отклонён','Key rejected'),denied:tr('Доступ запрещён','Access denied'),limited:tr('Лимит запросов','Request limit')})[this.access(provider)]||tr('Проверка не пройдена','Check failed'):
        tr('Ответ получен','Response received')
      return label+' · '+(last.upstream||last.status)+' · '+path+' · '+stamp
    }
  }
}
export function explain(provider,result,mode='gateway',lang=getWebLang()){
  const p=providerLabels[provider]||tr('Источник','Source',lang)
  const {status,error,upstream,retry}=result
  if(error==='disabled')return guideCopy(lang).notice
  if(error==='skylink_budget'||error==='vfmcp_budget')return tr("Лимит исчерпан или источник временно на паузе.", "Limit reached or source temporarily paused.", lang)
  if(error==='vfmcp_storage')return tr("Не удалось подтвердить лимит VariFlight MCP — локальное хранилище недоступно. Автоматический запрос отменён.", "Could not verify VariFlight MCP quota — local storage is unavailable. Automatic request cancelled.", lang)
  const local={
    credential:tr('Проверьте формат ключа. Вставьте значение без кавычек и названия заголовка.','Check the key format. Paste the value without quotes or the header name.'),
    missing_key:uiFormat(tr('Укажите личный ключ %1$s в «Мои API».','Enter your personal %1$s key in My APIs.'),p),
    input:tr('Проверьте поля запроса.','Check the request fields.'),
    flight:tr('Введите номер рейса или трёхбуквенные коды разных аэропортов.','Enter a flight number or the three-letter codes of two different airports.'),
    date:tr('Проверьте местную дату рейса.','Check the local flight date.'),
    station:tr('Укажите код IATA аэропорта, например LHR.','Enter the airport IATA code, for example LHR.'),
    number:tr('Для AeroDataBox укажите номер рейса и дату.','AeroDataBox needs a flight number and a date.'),
    hex:tr('Введите шесть символов ICAO24, например 406531.','Enter the six ICAO24 characters, for example 406531.'),
    changed:tr('Настройки изменились. Результат предыдущего запроса отброшен.','The settings changed. The previous result was discarded.'),
    gateway_network:tr('Нет связи с сайтом SkyObs. Проверьте интернет.','Cannot reach the SkyObs site. Check your internet connection.'),
    gateway_response:tr('Обработчик SkyObs не ответил в ожидаемом формате. Обновите страницу.','The SkyObs gateway replied in an unexpected format. Reload the page.'),
    gateway_timeout:tr('Сайт не получил ответ вовремя. Проверьте соединение.','The site did not get a response in time. Check your connection.',lang),
    ios_direct_only:tr('На iPhone используется только прямое подключение к поставщику.','On iPhone, only direct connection to the provider is supported.',lang),
    network:isNativeIos()
      ?uiFormat(tr('Не удалось подключиться к %1$s. Проверьте интернет и ключ в «Мои API».','Could not connect to %1$s. Check your internet connection and key in My APIs.',lang),p)
      :mode==='direct'?uiFormat(tr('Браузер не смог прочитать ответ %1$s. Выберите «Через SkyObs» в «Мои API».','The browser could not read the response from %1$s. Choose the connection via SkyObs in My APIs.',lang),p):
      uiFormat(tr('Сайт доступен, но подключиться к %1$s не удалось.','The site is available, but it could not connect to %1$s.',lang),p),
    timeout:provider==='sky'?tr('OpenSky не ответил вовремя. В «Источник» выберите ADSB.lol, чтобы проверить этот HEX без токена.','OpenSky did not respond in time. Choose ADSB.lol as the source to check this hex code without a token.'):
      tr(p+' не ответил вовремя. Автоповтора нет.',p+' did not respond in time. There is no automatic retry.'),
    origin:tr('Этот домен не разрешён. Откройте skyobs.fly.','This domain is not allowed. Open skyobs.fly.'),
    redirect:tr(p+' ответил перенаправлением. Ключ дальше не передавался.',p+' replied with a redirect. The key was not passed on.'),
    format:tr(p+' ответил, но данные не соответствуют формату. Ничего не сохранено.',p+' replied, but the data has an unexpected format. Nothing was saved.'),
    endpoint:tr('Эта операция не поддерживается.','This operation is not supported.')
  }
  if(Object.hasOwn(local,error))return local[error]
  if(status===429)return (error==='local_limit'?tr('Пауза в этой вкладке','Paused in this tab'):p+tr(' · лимит запросов',' · request limit'))+(retry?uiFormat(tr(' · повторите через %1$s с.',' · retry in %1$s s.'),retry):tr(' · повторите позже.',' · try again later.'))
  if(status===401)return p+(provider==='sky'?tr(' отклонил токен. Получите новый access_token.',' rejected the token. Get a new access_token.'):tr(' отклонил ключ. Проверьте продукт и значение ключа.',' rejected the key. Check the product and the key value.'))+' (HTTP '+(upstream||status)+')'
  if(status===403)return p+tr(' · доступ запрещён (403). ',' · access denied (403). ')+(provider==='oag'?tr('Проверьте доступ к Flight Instances v2 и Status.','Check your access to Flight Instances v2 and Status.'):provider==='rapid'?tr('Проверьте ключ RapidAPI и подписку AeroDataBox.','Check your RapidAPI key and AeroDataBox subscription.'):tr('Проверьте права доступа к методу.','Check your access rights to this method.'))
  if(status===400||status===422)return p+tr(' не принял параметры. Проверьте дату, номер и коды аэропортов.',' did not accept the parameters. Check the date, number and airport codes.')
  if(status===404)return p+tr(' не нашёл запись для этих параметров (404).',' found no record for these parameters (404).')
  return p+uiFormat(tr(' временно недоступен (HTTP %1$s). Автоповтора нет.',' is temporarily unavailable (HTTP %1$s). There is no automatic retry.'),(upstream||status))
}
export function positionText(provider,data,now=Date.now()){
  const label=providerLabels[provider]
  const x=data.position
  if(!x)return label+(data.partial?' · сигнал без координат или времени.':' · ответ получен, наблюдения с этим HEX нет.')
  const age=now-x.at
  const point=age< -30000||age>300000?'Время точки вне окна актуальности.':x.lat.toFixed(4)+', '+x.lon.toFixed(4)
  return label+' · '+x.hex.toUpperCase()+' · '+(x.callsign||'без позывного')+'\n'+new Date(x.at).toISOString().replace('T',' ').slice(0,19)+' UTC · '+point+'\nПринадлежность рейсу не проверена.'
}

export function insightStatusLabel(statusKey,lang=getWebLang()){
  switch(statusKey){
    case 'scheduled': return tr('По расписанию','On schedule',lang)
    case 'delayed': return tr('Задержан','Delayed',lang)
    case 'cancelled': return tr('Отменён','Cancelled',lang)
    case 'departed': return tr('В полёте','In flight',lang)
    case 'landed': return tr('Приземлился','Landed',lang)
    case 'diverted': return tr('Уход на запасной','Diverted',lang)
    case 'boarding': return tr('Посадка','Boarding',lang)
    default: return ''
  }
}

export function formatPlanBClientMessage(params,flights,lang=getWebLang()){
  const header=[tr('План Б','Plan B',lang)]
  if(params?.from&&params?.to)header.push(`${params.from} → ${params.to}`)
  if(params?.date)header.push(params.date)
  const lines=[header.join(' · ')]
  if(Array.isArray(flights)&&flights.length){
    lines.push(tr('Альтернативные рейсы по маршруту:','Alternative flights on this route:',lang))
    for(const item of flights){
      const parts=[item.number]
      const times=[item.depTime,item.arrTime].filter(Boolean).join(' → ')
      if(times)parts.push(times)
      const st=insightStatusLabel(item.statusKey,lang)
      if(st)parts.push(st)
      lines.push('• '+parts.join(' · '))
    }
  }
  return lines.join('\n')
}

export function insightText(lang=getWebLang()){
  return {
    service:tr("Услуги на борту", "Onboard services", lang),
    punctual:tr("Пунктуальность рейса", "Flight punctuality", lang),
    track:tr("Траектория полёта (MCP)", "Flight trajectory (MCP)", lang),
    plan_b:tr("План Б · замены по маршруту", "Plan B · route alternatives", lang),
    rotation:tr("Ротация борта за день", "Aircraft day rotation", lang),
    operations:tr("Работа аэропорта", "Airport operations", lang),
    brief:tr("Сводка погоды в аэропорту", "Airport weather briefing", lang),
    strategy:tr("Памятка прилёта и трансфера", "Arrival & transfer guide", lang),
    disruptedHint:tr("Рейс задержан или отменён — План Б поможет быстро найти замену.", "Flight delayed or cancelled — Plan B helps find an alternative fast.", lang),
    trackPoints:tr("Точки траектории", "Trajectory points", lang),
    maxAlt:tr("Макс. высота", "Max altitude", lang),
    maxSpeed:tr("Макс. скорость", "Max speed", lang),
    unitM:tr("м", "m", lang),
    unitKmh:tr("км/ч", "km/h", lang),
    copyPlanB:tr("Скопировать План Б для клиента", "Copy Plan B for client", lang),
    copiedPlanB:tr("План Б скопирован", "Plan B copied", lang),
    aircraft:tr("Борт", "Aircraft", lang),
    currentFlight:tr("Текущий рейс", "Current flight", lang),
    openGuide:tr("Открыть карту прилёта ↗", "Open arrival map ↗", lang),
    wifi:'Wi-Fi',meal:tr("Питание на борту", "Meal on board", lang),comfort:tr("Комфорт рейса", "Flight comfort", lang),remoteStand:tr("Удалённая стоянка (автобус)", "Remote stand (bus)", lang),rate:tr("Вовремя", "On time", lang),
    delay:tr("Средняя задержка (мин)", "Average delay (min)", lang),cancelRisk:tr("Риск отмены", "Cancellation risk", lang),advisoryRisk:tr("Риск задержки и сбоя", "Delay & disruption risk", lang),riskLow:tr("Низкий", "Low", lang),riskMid:tr("Средний", "Medium", lang),riskHigh:tr("Высокий", "High", lang),cancel:tr("Отменённые рейсы", "Cancelled flights", lang),visibility:tr("Видимость (м)", "Visibility (m)", lang),wind:tr("Ветер (м/с)", "Wind (m/s)", lang),temp:tr("Температура воздуха (°C)", "Air temperature (°C)", lang),yes:tr("Есть", "Available", lang),no:tr("Нет", "Not available", lang),empty:tr("Подходящих данных нет", "No matching data", lang),failed:tr("Запрос недоступен. Проверьте доступ и лимит.", "Request unavailable. Check access and quota.", lang),cost:tr("По одному запросу на кнопку и одна проверка доступа в начале.", "One request per button, plus an initial access check.", lang)}
}
export function classifyMcpCatalog(catalog){
  const allow=new Set(MCP_CATALOG_GROUPS.flatMap(g=>g.tools))
  const list=Array.isArray(catalog?.tools)?catalog.tools:Array.isArray(catalog)?catalog:[]
  const available=new Set(list.filter(name=>allow.has(name)))
  const total=Number.isFinite(catalog?.total)?catalog.total:list.length
  return {totalTools:total,availableTools:available,supportedCount:available.size,supportedTotal:allow.size}
}
export function formatMcpCatalogReport(catalog,lang=getWebLang()){
  const report=classifyMcpCatalog(catalog)
  const titles={
    status:tr("Статус и поиск рейсов", "Flight status & search", lang),
    service:tr("Сервис и пунктуальность", "Service & punctuality", lang),
    rotation:tr("Ротация борта и спецливреи", "Aircraft rotation & special liveries", lang),
    airports:tr("Табло, сводки и памятки аэропортов", "Airport boards, ops & guides", lang),
    tracks:tr("Траектория и маршруты", "Flight tracks & routes", lang),
    recovery:tr("План Б: замены, цены и поезда", "Plan B: alternatives, fares & trains", lang),
  }
  const lines=[uiFormat(tr("Доступно %1$s из %2$s инструментов SkyObs (всего в MCP: %3$s)", "%1$s of %2$s SkyObs tools available (%3$s total in MCP)", lang),report.supportedCount,report.supportedTotal,report.totalTools)]
  for(const group of MCP_CATALOG_GROUPS){
    const count=group.tools.filter(t=>report.availableTools.has(t)).length
    lines.push((count>0?'✓ ':'– ')+titles[group.id]+' ('+count+'/'+group.tools.length+')')
  }
  return lines.join('\n')
}
export function skyLinkFeedback(reason,lang=getWebLang()){
  const prefix='SkyLink · HTTP 200 · '
  switch(reason){
    case 'number': return prefix+tr('В ответе другой номер рейса.','The returned flight number does not match.',lang)
    case 'date': return prefix+tr('Местная дата вылета не совпадает с выбранной.','The local departure date does not match.',lang)
    case 'route': return prefix+tr('Не удалось сопоставить аэропорты рейса.','The airports could not be matched.',lang)
    case 'time': return prefix+tr('В расписании не хватает данных или время указано противоречиво.','The schedule is incomplete or inconsistent.',lang)
    case 'format': return prefix+tr('Не удалось распознать формат ответа о рейсе.','The flight response format was not recognized.',lang)
    default: return ''
  }
}
