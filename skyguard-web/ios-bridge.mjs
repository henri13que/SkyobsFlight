// Native iOS Capacitor 7 bridge. Safe no-op in regular browsers and Telegram WebView.
import {tr,uiFormat,getWebLang} from './i18n.mjs'

const MIRROR_KEYS=['skyguard-web-v1','skyobs_trip_events_v1','skyobs_passes_v1','skyobs_keys_v1']
const REMINDER_MIN_ID=10000
const REMINDER_MAX_ID=19999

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
  const items=[]
  const usedIds=new Set()
  const pushUnique=(seed,title,body,at)=>{
    if(!Number.isFinite(at)||at<=now+60000||at>now+30*86400000)return
    let id=reminderId(seed)
    while(usedIds.has(id))id=id+1>=REMINDER_MAX_ID?REMINDER_MIN_ID:id+1
    usedIds.add(id)
    items.push({id,title,body,schedule:{at:new Date(at)}})
  }
  for(const r of Array.isArray(flights)?flights:[]){
    if(!r||r.demo||r.timeUnknown)continue
    if(/отмен|изменён маршрут|приземлился|прибыл|у гейта|cancel|divert|landed|arrived/i.test(String(r.status||'')))continue
    if(r.dep?.actual||r.arr?.actual)continue
    const dep=Number(r.dep?.time||r.departure)
    if(!Number.isFinite(dep)||dep<=now)continue
    const num=String(r.number||'').trim(),from=String(r.from||'').trim(),to=String(r.to||'').trim()
    if(!num||!from||!to)continue
    const key=`${num}/${from}/${to}/${r.departure}`
    pushUnique(
      'dep3h:'+key,
      uiFormat(tr('Через 3 ч вылет %1$s (%2$s → %3$s)','Flight %1$s (%2$s → %3$s) departs in 3h',lang),num,from,to),
      tr('Проверьте регистрацию, терминал и выход на посадку.','Check check-in, terminal and gate.',lang),
      dep-3*3600000,
    )
    const gate=String(r.gate||'').trim()
    pushUnique(
      'board45:'+key,
      uiFormat(tr('Скоро посадка · %1$s (%2$s → %3$s)','Boarding soon · %1$s (%2$s → %3$s)',lang),num,from,to),
      gate
        ?uiFormat(tr('Выход %1$s · проверьте табло аэропорта.','Gate %1$s · check the airport board.',lang),gate)
        :tr('Проверьте выход на посадку на табло аэропорта.','Check your departure gate on the airport board.',lang),
      dep-45*60000,
    )
  }
  for(const ev of Array.isArray(tripEvents)?tripEvents:[]){
    if(!ev||ev.status==='cancelled'||ev.status==='refunded'||!ev.cancelUntil)continue
    const m=/^(\d{4})-(\d{2})-(\d{2})$/.exec(String(ev.cancelUntil).trim())
    if(!m)continue
    const deadline=Date.UTC(Number(m[1]),Number(m[2])-1,Number(m[3]),9,0,0)
    const label=String(ev.title||ev.city||ev.kind||'').trim()
    if(!label)continue
    pushUnique(
      'cancel24:'+ev.id+':'+ev.cancelUntil,
      tr('Завтра истекает бесплатная отмена','Free cancellation ends tomorrow',lang),
      `${label} · ${ev.cancelUntil}`,
      deadline-86400000,
    )
  }
  return items.slice(0,48)
}

export async function syncIosReminders(flights=[],tripEvents=[],lang=getWebLang(),now=Date.now(),win=globalThis.window){
  if(!isNativeIos(globalThis.document,win))return 0
  const ln=capPlugins(win)?.LocalNotifications
  if(!ln?.schedule||!ln?.getPending)return 0
  const plan=buildIosReminderPlan(flights,tripEvents,now,lang)
  try{
    let perm=await ln.checkPermissions?.()
    if(perm?.display!=='granted'){
      if(!plan.length)return 0
      perm=await ln.requestPermissions?.()
      if(perm?.display!=='granted')return 0
    }
    const pending=await ln.getPending()
    const stale=(pending?.notifications||[]).filter(n=>n.id>=REMINDER_MIN_ID&&n.id<=REMINDER_MAX_ID)
    if(stale.length)await ln.cancel?.({notifications:stale.map(n=>({id:n.id}))})
    if(plan.length)await ln.schedule({notifications:plan})
    return plan.length
  }catch{return 0}
}
