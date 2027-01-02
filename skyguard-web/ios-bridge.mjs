// Native iOS Capacitor 7 bridge. Safe no-op in regular browsers and Telegram WebView.
import {tr,uiFormat,getWebLang} from './i18n.mjs'
import {canonical} from './normalize.mjs'
import {isInactiveTripEvent,parseTripCancelDeadline,formatTripCancelDeadline} from './trip-events.mjs'
import {
  STORAGE_KEYS,
  IOS_MIRROR_KEYS,
  IOS_LEGACY_KEY_MAP,
  IOS_HYDRATED_SENTINEL,
  isNativeIos,
  mirrorIosStorage,
  writeLocalItem,
  syncAllIosStorageToPreferences,
  restoreIosMirroredStorage,
} from './storage-io.mjs'

export {STORAGE_KEYS,IOS_MIRROR_KEYS,IOS_LEGACY_KEY_MAP,IOS_HYDRATED_SENTINEL,isNativeIos,mirrorIosStorage,syncAllIosStorageToPreferences,restoreIosMirroredStorage}
export const IOS_REMINDERS_PREF_KEY=STORAGE_KEYS.IOS_REMINDERS
const REMINDER_MIN_ID=10000
const REMINDER_MAX_ID=19999
const MAX_IOS_REMINDERS=48
const INACTIVE_FLIGHT_RE=/отмен|изменён маршрут|уход на запасной|ушёл на запасной|приземлился|прибыл|у гейта|вылетел|в полёте|на подлёте|заход на посадку|посадка|выход закрыт|cancel|divert|landed|arrived|at gate|departed|in flight|en route|approach|boarding|gate closed/i

export function getIosRemindersEnabled(storage=globalThis.localStorage){
  try{return storage?.getItem?.(IOS_REMINDERS_PREF_KEY)!=='off'}catch{return true}
}

export function setIosRemindersEnabled(enabled,storage=globalThis.localStorage){
  const val=enabled?'on':'off'
  writeLocalItem(IOS_REMINDERS_PREF_KEY,val,storage)
  return Boolean(enabled)
}

export const PUBLIC_APP_ORIGIN='https://skyobs.fly'

export function defaultTransportMode(doc=globalThis.document,win=globalThis.window){
  return isNativeIos(doc,win)?'direct':'gateway'
}

/**
 * Centralized transport resolver: native iOS Capacitor ALWAYS uses direct transport
 * (CapacitorHttp), even when importing Web backups or saved keys marked 'gateway'.
 */
export function resolveTransportMode(requested,doc=globalThis.document,win=globalThis.window){
  if(isNativeIos(doc,win))return 'direct'
  return requested==='direct'?'direct':'gateway'
}

/**
 * Canonical public web origin for external shareable links (pickup, /track, #flight, /privacy).
 * Never emits internal WKWebView schemes such as capacitor://skyobs.local or file://.
 */
export function publicAppOrigin(loc=globalThis.location,doc=globalThis.document,win=globalThis.window){
  if(isNativeIos(doc,win))return PUBLIC_APP_ORIGIN
  const proto=String(loc?.protocol||'')
  const origin=String(loc?.origin||'')
  if(!origin||origin==='null'||!/^https?:$/.test(proto))return PUBLIC_APP_ORIGIN
  if(['https://skyobs.fly','https://skyobs.pages.dev'].includes(origin))return PUBLIC_APP_ORIGIN
  return origin
}

export function publicAppUrl(path='/',loc=globalThis.location,doc=globalThis.document,win=globalThis.window){
  const base=publicAppOrigin(loc,doc,win).replace(/\/+$/,'')
  const tail=String(path||'/')
  if(!tail||tail==='/')return base+'/'
  return tail.startsWith('/')?base+tail:base+'/'+tail
}

export function canNativeShare(doc=globalThis.document,win=globalThis.window){
  return Boolean((isNativeIos(doc,win)&&capPlugins(win)?.Share?.share)||win?.navigator?.share)
}

function capPlugins(win=globalThis.window){
  return win?.Capacitor?.Plugins||null
}

export function iosHaptic(kind='light',win=globalThis.window){
  if(!isNativeIos(globalThis.document,win))return
  const h=capPlugins(win)?.Haptics
  if(!h)return
  try{
    if(kind==='success'||kind==='warning'||kind==='error'){
      h.notification?.({type:kind.toUpperCase()})?.catch?.(()=>{})
    }else{
      const style=kind==='medium'?'MEDIUM':kind==='heavy'?'HEAVY':'LIGHT'
      h.impact?.({style})?.catch?.(()=>{})
    }
  }catch{}
}

export async function iosShare(payload,win=globalThis.window){
  const share=capPlugins(win)?.Share
  if(isNativeIos(globalThis.document,win)&&share?.share){
    try{
      await share.share({
        title:payload?.title||'SkyObs',
        text:payload?.text||undefined,
        url:payload?.url||undefined,
      })
      return true
    }catch{return false}
  }
  if(win?.navigator?.share){
    try{await win.navigator.share(payload);return true}catch{return false}
  }
  return false
}

function syncStatusBarTheme(doc=globalThis.document,win=globalThis.window){
  const sb=capPlugins(win)?.StatusBar
  if(!sb?.setStyle)return
  const dark=doc?.documentElement?.dataset?.theme==='dark'
  try{sb.setStyle({style:dark?'DARK':'LIGHT'})?.catch?.(()=>{})}catch{}
}

export async function initIosNative({onResume,onRestored}={},doc=globalThis.document,win=globalThis.window){
  if(!isNativeIos(doc,win))return false
  const plugins=capPlugins(win)
  syncStatusBarTheme(doc,win)
  if(typeof MutationObserver==='function'&&doc?.documentElement){
    const mo=new MutationObserver(()=>{
      syncStatusBarTheme(doc,win)
      try{
        const t=win?.localStorage?.getItem?.(STORAGE_KEYS.THEME)
        if(t)mirrorIosStorage(STORAGE_KEYS.THEME,t,win)
        const s=win?.localStorage?.getItem?.(STORAGE_KEYS.SHAPE)
        if(s)mirrorIosStorage(STORAGE_KEYS.SHAPE,s,win)
      }catch{}
    })
    mo.observe(doc.documentElement,{attributes:true,attributeFilter:['data-theme','data-shape']})
  }
  try{plugins?.SplashScreen?.hide?.()?.catch?.(()=>{})}catch{}
  if(plugins?.App?.addListener){
    try{
      plugins.App.addListener('appStateChange',state=>{
        if(state?.isActive){
          if(typeof onResume==='function')onResume()
        }else{
          syncAllIosStorageToPreferences(win,doc).catch(()=>{})
        }
      })
    }catch{}
  }
  // Restore mirrored UserDefaults keys ONLY when iOS WebKit cleared localStorage (or migrating legacy keys).
  const rec=await restoreIosMirroredStorage(doc,win)
  if(rec.restored&&typeof onRestored==='function')onRestored(rec)
  return true
}

function reminderId(seed){
  let h=2166136261
  for(const ch of String(seed||'')){
    h^=ch.charCodeAt(0)
    h=Math.imul(h,16777619)
  }
  return REMINDER_MIN_ID+(Math.abs(h)%(REMINDER_MAX_ID-REMINDER_MIN_ID))
}

export function buildIosReminderPlan(flights=[],tripEvents=[],now=Date.now(),lang=getWebLang()){
  const candidates=[]
  const seenSeeds=new Set()
  const addCandidate=(seed,title,body,at)=>{
    if(!Number.isFinite(at)||at<=now+60000||at>now+30*86400000)return
    if(seenSeeds.has(seed))return
    seenSeeds.add(seed)
    candidates.push({seed,title,body,at})
  }
  for(const r of Array.isArray(flights)?flights:[]){
    if(!r||r.demo||r.timeUnknown)continue
    if(r.dep?.actual||r.depActual||r.arr?.actual||r.arrActual||r.airborne===true)continue
    if(INACTIVE_FLIGHT_RE.test(String(r.status||'')))continue
    const dep=Number(r.dep?.time||r.depEstimate||r.departure)
    if(!Number.isFinite(dep)||dep<=now)continue
    const rawNum=String(r.number||'').trim()
    const num=canonical(rawNum)||rawNum.replace(/\s+/g,'').toUpperCase()
    const from=String(r.from||'').trim().toUpperCase()
    const to=String(r.to||'').trim().toUpperCase()
    if(!num||!from||!to)continue
    const baseDep=Number(r.departure)||dep
    const key=`${num}/${from}/${to}/${baseDep}`
    addCandidate(
      'dep3h:'+key,
      uiFormat(tr('Через 3 ч вылет %1$s (%2$s → %3$s)','Flight %1$s (%2$s → %3$s) departs in 3h',lang),num,from,to),
      tr('Проверьте регистрацию, терминал и выход на посадку.','Check check-in, terminal and gate.',lang),
      dep-3*3600000,
    )
    const gate=String(r.gate||'').trim()
    addCandidate(
      'board45:'+key,
      uiFormat(tr('Скоро посадка · %1$s (%2$s → %3$s)','Boarding soon · %1$s (%2$s → %3$s)',lang),num,from,to),
      gate
        ?uiFormat(tr('Выход %1$s · проверьте табло аэропорта.','Gate %1$s · check the airport board.',lang),gate)
        :tr('Проверьте выход на посадку на табло аэропорта.','Check your departure gate on the airport board.',lang),
      dep-45*60000,
    )
  }
  for(const ev of Array.isArray(tripEvents)?tripEvents:[]){
    if(!ev||isInactiveTripEvent(ev)||!ev.freeCancelUntil)continue
    const dl=parseTripCancelDeadline(ev.freeCancelUntil)
    if(!dl)continue
    const label=String(ev.title||ev.city||ev.kind||'').trim()
    if(!label)continue
    const evKey=ev.id?String(ev.id):`${ev.kind||''}|${ev.startDate||''}|${label.toLowerCase()}`
    addCandidate(
      `cancel24:${evKey}:${dl.deadlineMs}`,
      tr('Завтра истекает бесплатная отмена','Free cancellation ends tomorrow',lang),
      `${label} · ${formatTripCancelDeadline(ev.freeCancelUntil,lang)}`,
      dl.reminderAt,
    )
  }
  // Prioritize chronologically closest events before applying iOS pending-queue limit (48 <= 64).
  candidates.sort((a,b)=>a.at-b.at||a.seed.localeCompare(b.seed))
  const top=candidates.slice(0,MAX_IOS_REMINDERS)
  const usedIds=new Set()
  return top.map(item=>{
    let id=reminderId(item.seed)
    while(usedIds.has(id))id=id+1>REMINDER_MAX_ID?REMINDER_MIN_ID:id+1
    usedIds.add(id)
    return {id,title:item.title,body:item.body,schedule:{at:new Date(item.at)}}
  })
}

const reminderSyncQueues=new WeakMap()
function getSyncState(win){
  const key=win&&typeof win==='object'?win:globalThis
  let st=reminderSyncQueues.get(key)
  if(!st){st={chain:Promise.resolve(),seq:0};reminderSyncQueues.set(key,st)}
  return st
}

export async function checkIosRemindersPermission(win=globalThis.window){
  if(!isNativeIos(globalThis.document,win))return 'unsupported'
  const ln=capPlugins(win)?.LocalNotifications
  if(!ln?.checkPermissions)return 'unsupported'
  try{const res=await ln.checkPermissions();return res?.display||'prompt'}catch{return 'unknown'}
}

export function syncIosReminders(flights=[],tripEvents=[],lang=getWebLang(),now=Date.now(),win=globalThis.window,opts={}){
  if(!isNativeIos(globalThis.document,win))return Promise.resolve(0)
  const ln=capPlugins(win)?.LocalNotifications
  if(!ln?.schedule||!ln?.getPending)return Promise.resolve(0)
  const st=getSyncState(win)
  const mySeq=++st.seq
  const requestPermission=Boolean(opts?.requestPermission)
  const snapFlights=Array.isArray(flights)?flights.slice():[]
  const snapEvents=Array.isArray(tripEvents)?tripEvents.slice():[]
  const run=async()=>{
    // Coalesce superseded overlapping requests so stale queues never overwrite newer state.
    if(mySeq!==st.seq)return 0
    const enabled=getIosRemindersEnabled(win?.localStorage)
    const plan=enabled?buildIosReminderPlan(snapFlights,snapEvents,now,lang):[]
    try{
      const permBefore=await ln.checkPermissions?.()
      let display=permBefore?.display||'prompt'
      if(!enabled){
        if(display==='granted'){
          const pending=await ln.getPending()
          if(mySeq!==st.seq)return 0
          const stale=(pending?.notifications||[]).filter(n=>n.id>=REMINDER_MIN_ID&&n.id<=REMINDER_MAX_ID)
          if(stale.length)await ln.cancel?.({notifications:stale.map(n=>({id:n.id}))})
        }
        return 0
      }
      if(display!=='granted'){
        if(!requestPermission||!plan.length||display==='denied')return 0
        const req=await ln.requestPermissions?.()
        display=req?.display||display
        if(display!=='granted')return 0
      }
      if(mySeq!==st.seq)return 0
      const pending=await ln.getPending()
      if(mySeq!==st.seq)return 0
      const stale=(pending?.notifications||[]).filter(n=>n.id>=REMINDER_MIN_ID&&n.id<=REMINDER_MAX_ID)
      if(stale.length)await ln.cancel?.({notifications:stale.map(n=>({id:n.id}))})
      if(mySeq!==st.seq)return 0
      if(plan.length)await ln.schedule({notifications:plan})
      return plan.length
    }catch{return 0}
  }
  const next=st.chain.then(run,run)
  st.chain=next.catch(()=>{})
  return next
}
