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
  downloadOrShareFile,
} from './storage-io.mjs'

export {STORAGE_KEYS,IOS_MIRROR_KEYS,IOS_LEGACY_KEY_MAP,IOS_HYDRATED_SENTINEL,isNativeIos,mirrorIosStorage,syncAllIosStorageToPreferences,restoreIosMirroredStorage,downloadOrShareFile}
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

export function hasIosKeychain(doc=globalThis.document,win=globalThis.window){
  if(!isNativeIos(doc,win))return false
  const kc=capPlugins(win)?.SkyObsKeychain
  return Boolean(kc&&typeof kc.get==='function'&&typeof kc.set==='function'&&typeof kc.remove==='function')
}

const keychainStates=new WeakMap()
function getKeychainState(win=globalThis.window){
  const key=win&&typeof win==='object'?win:globalThis
  let st=keychainStates.get(key)
  if(!st){st={hydrated:false,keys:{},chain:Promise.resolve()};keychainStates.set(key,st)}
  return st
}

function parseKeysBlob(raw){
  if(!raw||typeof raw!=='string')return {}
  try{
    const obj=JSON.parse(raw)
    if(!obj||typeof obj!=='object'||Array.isArray(obj))return {}
    const out={}
    for(const [k,v] of Object.entries(obj)){
      if(v&&typeof v==='object'&&typeof v.key==='string'&&v.key.trim()){
        out[k]={key:v.key,mode:'direct'}
      }
    }
    return out
  }catch{return {}}
}

export function getIosKeychainCache(win=globalThis.window){
  const st=getKeychainState(win)
  const copy={}
  for(const [k,v] of Object.entries(st.keys))copy[k]={...v}
  return copy
}

export function setIosKeychainCache(keysMap,win=globalThis.window){
  const st=getKeychainState(win)
  const next={}
  for(const [k,v] of Object.entries(keysMap||{})){
    if(v&&typeof v==='object'&&typeof v.key==='string'&&v.key.trim()){
      next[k]={key:v.key,mode:'direct'}
    }
  }
  st.keys=next
  st.hydrated=true
  return next
}

export function flushIosKeychainWrites(win=globalThis.window){
  return getKeychainState(win).chain
}

async function scrubLegacyPlaintextKeys(win){
  try{win?.localStorage?.removeItem?.(STORAGE_KEYS.API_KEYS)}catch{}
  try{await capPlugins(win)?.Preferences?.remove?.({key:STORAGE_KEYS.API_KEYS})?.catch?.(()=>{})}catch{}
}

export function writeIosKeychainKeys(keysMap,win=globalThis.window,doc=globalThis.document){
  const st=getKeychainState(win)
  const snapshot=setIosKeychainCache(keysMap,win)
  if(!hasIosKeychain(doc,win))return Promise.resolve({ok:false,reason:'unavailable'})
  const kc=capPlugins(win).SkyObsKeychain
  const run=async()=>{
    const names=Object.keys(snapshot)
    if(!names.length){
      try{
        await kc.remove({key:STORAGE_KEYS.API_KEYS})
        const verify=await kc.get({key:STORAGE_KEYS.API_KEYS})
        if(verify?.value)return {ok:false,reason:'keychain_delete'}
        await scrubLegacyPlaintextKeys(win)
        return {ok:true,removed:true}
      }catch{return {ok:false,reason:'keychain_delete'}}
    }
    const json=JSON.stringify(snapshot)
    try{
      await kc.set({key:STORAGE_KEYS.API_KEYS,value:json})
      const verify=await kc.get({key:STORAGE_KEYS.API_KEYS})
      if(verify?.value!==json)return {ok:false,reason:'keychain_verify'}
      await scrubLegacyPlaintextKeys(win)
      return {ok:true,verified:true}
    }catch{return {ok:false,reason:'keychain_write'}}
  }
  const next=st.chain.then(run,run)
  st.chain=next.catch(()=>{})
  return next
}

export function removeIosKeychainKeys(win=globalThis.window,doc=globalThis.document){
  return writeIosKeychainKeys({},win,doc)
}

/**
 * Migrates legacy plaintext API keys (from localStorage or Capacitor Preferences) into Apple Keychain.
 * Guarantees:
 * - Never deletes old copies until Keychain write + read-back verification succeed.
 * - Never overwrites newer Keychain values with stale legacy copies.
 * - After verified migration, zero plaintext API keys remain in localStorage or Preferences.
 */
export function migrateIosKeysToKeychain(doc=globalThis.document,win=globalThis.window){
  if(!hasIosKeychain(doc,win))return Promise.resolve({active:false,migrated:false,verified:false,keys:{}})
  const st=getKeychainState(win)
  const kc=capPlugins(win).SkyObsKeychain
  const prefs=capPlugins(win)?.Preferences
  const run=async()=>{
    let kcRaw=null
    try{
      const res=await kc.get({key:STORAGE_KEYS.API_KEYS})
      if(typeof res?.value==='string'&&res.value.trim())kcRaw=res.value
    }catch{
      return {active:true,migrated:false,verified:false,keys:getIosKeychainCache(win)}
    }
    const kcMap=parseKeysBlob(kcRaw)

    let lsRaw=null
    try{lsRaw=win?.localStorage?.getItem?.(STORAGE_KEYS.API_KEYS)||null}catch{}
    let prefRaw=null
    try{
      const pr=await prefs?.get?.({key:STORAGE_KEYS.API_KEYS})
      if(typeof pr?.value==='string'&&pr.value.trim())prefRaw=pr.value
    }catch{}

    const legacyMap={...parseKeysBlob(prefRaw),...parseKeysBlob(lsRaw)}
    const merged={...legacyMap,...kcMap}
    const hasLegacyPlaintext=Boolean(lsRaw||prefRaw)
    const needsWrite=Object.keys(merged).some(k=>!kcMap[k]||kcMap[k].key!==merged[k].key)

    if(needsWrite&&Object.keys(merged).length>0){
      const json=JSON.stringify(merged)
      try{
        await kc.set({key:STORAGE_KEYS.API_KEYS,value:json})
        const check=await kc.get({key:STORAGE_KEYS.API_KEYS})
        if(check?.value!==json){
          setIosKeychainCache(merged,win)
          return {active:true,migrated:false,verified:false,keys:getIosKeychainCache(win)}
        }
        await scrubLegacyPlaintextKeys(win)
        setIosKeychainCache(merged,win)
        try{win?.dispatchEvent?.(new CustomEvent('skyobs-ios-keys-ready',{detail:{keys:getIosKeychainCache(win)}}))}catch{}
        return {active:true,migrated:true,verified:true,keys:getIosKeychainCache(win)}
      }catch{
        // Keep legacy plaintext intact on failure so zero keys are lost.
        setIosKeychainCache(merged,win)
        return {active:true,migrated:false,verified:false,keys:getIosKeychainCache(win)}
      }
    }

    // Keychain already has authoritative keys (or both are empty). Scrub any leftover plaintext.
    if(hasLegacyPlaintext){
      if(Object.keys(kcMap).length>0||Object.keys(legacyMap).length===0){
        await scrubLegacyPlaintextKeys(win)
      }
    }
    setIosKeychainCache(merged,win)
    try{win?.dispatchEvent?.(new CustomEvent('skyobs-ios-keys-ready',{detail:{keys:getIosKeychainCache(win)}}))}catch{}
    return {active:true,migrated:false,verified:true,keys:getIosKeychainCache(win)}
  }
  const next=st.chain.then(run,run)
  st.chain=next.catch(()=>{})
  return next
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

export async function initIosNative({onResume,onRestored,onKeysLoaded}={},doc=globalThis.document,win=globalThis.window){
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
  // Migrate & hydrate API keys in Apple Keychain (scrubbing plaintext copies ONLY after verified read-back).
  const kcRes=await migrateIosKeysToKeychain(doc,win)
  if(kcRes.active&&Object.keys(kcRes.keys).length>0&&typeof onKeysLoaded==='function')onKeysLoaded(kcRes.keys)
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

function pendingFireMs(n){
  const raw=n?.schedule?.at
  if(raw instanceof Date)return raw.getTime()
  if(typeof raw==='number'&&Number.isFinite(raw))return raw
  if(typeof raw==='string'){const ms=Date.parse(raw);if(Number.isFinite(ms))return ms}
  return NaN
}

function sameReminderSlot(a,b){
  if(!a||!b||a.id!==b.id)return false
  if(String(a.title||'')!==String(b.title||''))return false
  if(String(a.body||'')!==String(b.body||''))return false
  const atA=pendingFireMs(a),atB=pendingFireMs(b)
  return Number.isFinite(atA)&&Number.isFinite(atB)&&Math.abs(atA-atB)<1000
}

export function buildIosReminderPlan(flights=[],tripEvents=[],now=Date.now(),lang=getWebLang(),opts={}){
  const existingPending=Array.isArray(opts?.existingPending)?opts.existingPending:[]
  const pendingById=new Map()
  for(const n of existingPending){
    if(n&&Number.isInteger(n.id)&&n.id>=REMINDER_MIN_ID&&n.id<=REMINDER_MAX_ID)pendingById.set(n.id,n)
  }
  const candidates=[]
  const seenSeeds=new Set()
  const addCandidate=(seed,title,body,at)=>{
    if(!Number.isFinite(at)||at<=now||at>now+30*86400000)return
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
  const usedIds=new Set()
  const out=[]
  for(const item of candidates){
    let id=reminderId(item.seed)
    while(usedIds.has(id))id=id+1>REMINDER_MAX_ID?REMINDER_MIN_ID:id+1
    // B-03: Fresh reminders require >60s lead, while already-pending valid reminders due in 1..60s are preserved!
    const imminent=item.at<=now+60000
    if(imminent){
      const existing=pendingById.get(id)
      const existingAt=pendingFireMs(existing)
      const validPending=Boolean(existing&&Number.isFinite(existingAt)&&existingAt>now&&Math.abs(existingAt-item.at)<60000)
      if(!validPending)continue
    }
    usedIds.add(id)
    out.push({id,title:item.title,body:item.body,schedule:{at:new Date(item.at)}})
    if(out.length>=MAX_IOS_REMINDERS)break
  }
  return out
}

/**
 * Computes minimal diff between existing SkyObs pending notifications (10000..19999) and desired plan (B-04).
 * Identical notifications are never cancelled or rescheduled; foreign IDs outside 10000..19999 are untouched.
 */
export function diffIosReminderQueue(pendingList=[],desiredPlan=[]){
  const ownPending=(Array.isArray(pendingList)?pendingList:[])
    .filter(n=>n&&Number.isInteger(n.id)&&n.id>=REMINDER_MIN_ID&&n.id<=REMINDER_MAX_ID)
  const existingById=new Map(ownPending.map(n=>[n.id,n]))
  const desiredById=new Map((Array.isArray(desiredPlan)?desiredPlan:[]).map(n=>[n.id,n]))
  const kept=[],addedOnly=[],replaced=[],removedOnly=[]
  for(const [id,desired] of desiredById.entries()){
    const prev=existingById.get(id)
    if(!prev)addedOnly.push(desired)
    else if(sameReminderSlot(prev,desired))kept.push(prev)
    else replaced.push({prev,next:desired})
  }
  for(const [id,prev] of existingById.entries()){
    if(!desiredById.has(id))removedOnly.push(prev)
  }
  const toCancel=[...removedOnly,...replaced.map(r=>r.prev)]
  const toSchedule=[...addedOnly,...replaced.map(r=>r.next)]
  return {kept,addedOnly,replaced,removedOnly,toCancel,toSchedule}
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
        const previewPlan=buildIosReminderPlan(snapFlights,snapEvents,now,lang)
        if(!requestPermission||!previewPlan.length||display==='denied')return 0
        const req=await ln.requestPermissions?.()
        display=req?.display||display
        if(display!=='granted')return 0
      }
      if(mySeq!==st.seq)return 0
      const pending=await ln.getPending()
      if(mySeq!==st.seq)return 0
      const pendingList=pending?.notifications||[]
      const plan=buildIosReminderPlan(snapFlights,snapEvents,now,lang,{existingPending:pendingList})
      const diff=diffIosReminderQueue(pendingList,plan)
      // B-04: Unchanged queue requires zero cancel and zero schedule calls.
      if(!diff.toCancel.length&&!diff.toSchedule.length)return plan.length

      // 1) Schedule brand-new notifications first; on error the existing queue remains completely intact.
      if(diff.addedOnly.length){
        if(mySeq!==st.seq)return 0
        await ln.schedule({notifications:diff.addedOnly})
      }
      // 2) Replace modified notifications with rollback if re-scheduling fails.
      if(diff.replaced.length){
        if(mySeq!==st.seq)return 0
        await ln.cancel?.({notifications:diff.replaced.map(r=>({id:r.prev.id}))})
        try{
          await ln.schedule({notifications:diff.replaced.map(r=>r.next)})
        }catch(err){
          const restore=diff.replaced.map(r=>r.prev).filter(n=>pendingFireMs(n)>now)
          if(restore.length){
            try{await ln.schedule({notifications:restore})}catch{}
          }
          throw err
        }
      }
      // 3) Cancel removed notifications only after new/updated schedules succeeded.
      if(diff.removedOnly.length){
        if(mySeq!==st.seq)return 0
        await ln.cancel?.({notifications:diff.removedOnly.map(n=>({id:n.id}))})
      }
      return plan.length
    }catch{return 0}
  }
  const next=st.chain.then(run,run)
  st.chain=next.catch(()=>{})
  return next
}
