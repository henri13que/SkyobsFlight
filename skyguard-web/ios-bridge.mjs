// Native iOS Capacitor 7 bridge. Safe no-op in regular browsers and Telegram WebView.
import {tr,uiFormat,getWebLang} from './i18n.mjs'
import {canonical} from './normalize.mjs'
import {isInactiveTripEvent,parseTripCancelDeadline,formatTripCancelDeadline} from './trip-events.mjs'

const MIRROR_KEYS=['skyguard-web-v1','skyobs_trip_events_v1','skyobs_passes_v1','skyobs_keys_v1']
export const IOS_REMINDERS_PREF_KEY='skyobs.ios.reminders.v1'
const REMINDER_MIN_ID=10000
const REMINDER_MAX_ID=19999
const MAX_IOS_REMINDERS=48
const INACTIVE_FLIGHT_RE=/отмен|изменён маршрут|уход на запасной|ушёл на запасной|приземлился|прибыл|у гейта|вылетел|в полёте|на подлёте|заход на посадку|посадка|выход закрыт|cancel|divert|landed|arrived|at gate|departed|in flight|en route|approach|boarding|gate closed/i

export function getIosRemindersEnabled(storage=globalThis.localStorage){
  try{return storage?.getItem?.(IOS_REMINDERS_PREF_KEY)!=='off'}catch{return true}
}

export function setIosRemindersEnabled(enabled,storage=globalThis.localStorage){
  const val=enabled?'on':'off'
  try{storage?.setItem?.(IOS_REMINDERS_PREF_KEY,val)}catch{}
  return Boolean(enabled)
}

export function isNativeIos(doc=globalThis.document,win=globalThis.window){
  return Boolean(doc?.documentElement?.dataset?.platform==='ios'||win?.Capacitor?.isNativePlatform?.())
}

export function defaultTransportMode(doc=globalThis.document,win=globalThis.window){
  return isNativeIos(doc,win)?'direct':'gateway'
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

export function mirrorIosStorage(key,value,win=globalThis.window){
  if(!isNativeIos(globalThis.document,win)||!MIRROR_KEYS.includes(key))return
  const prefs=capPlugins(win)?.Preferences
  if(!prefs?.set)return
  try{
    if(value==null||value==='')prefs.remove?.({key})?.catch?.(()=>{})
    else prefs.set({key,value:String(value)})?.catch?.(()=>{})
  }catch{}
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
    const mo=new MutationObserver(()=>syncStatusBarTheme(doc,win))
    mo.observe(doc.documentElement,{attributes:true,attributeFilter:['data-theme']})
  }
  try{plugins?.SplashScreen?.hide?.()?.catch?.(()=>{})}catch{}
  if(plugins?.App?.addListener){
    try{
      plugins.App.addListener('appStateChange',state=>{
        if(state?.isActive){
          if(typeof onResume==='function')onResume()
        }else if(win?.localStorage){
          for(const key of MIRROR_KEYS){
            try{
              const val=win.localStorage.getItem(key)
              if(val)mirrorIosStorage(key,val,win)
            }catch{}
          }
        }
      })
    }catch{}
  }
  // Restore mirrored UserDefaults keys only if iOS WebKit cleared localStorage.
  if(plugins?.Preferences?.get&&win?.localStorage){
    let restored=false
    for(const key of MIRROR_KEYS){
      try{
        if(!win.localStorage.getItem(key)){
          const res=await plugins.Preferences.get({key})
          if(res?.value){
            win.localStorage.setItem(key,res.value)
            restored=true
          }
        }
      }catch{}
    }
    if(restored&&typeof onRestored==='function')onRestored()
  }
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
