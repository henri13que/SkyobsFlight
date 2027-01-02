// Only the Pages worker imports this file. Optional server-side OAG auto-poll uses env.OAG_KEY secret only.
import {formatCountryTip,formatCountryShortTip,isRuAirportCode} from './country-info.mjs'
import {oagQuery,parseFlights,flightStageRank} from './normalize.mjs'
import {personalRequest} from './personal-api.mjs'
import {statusEn,normalizePublicStatus,weatherEn,WEATHER_EN_TERMS,aircraftAgeText,sanitizePublicWeather} from './terms.mjs'
import {botIntlLocale,botTr,normalizeBotLang} from './bot-i18n.mjs'
const agentDay=86400000
const PRE_5H_WINDOW_MS=5*3600000
const PRE_DEP_WINDOW_MS=3*3600000
const VF_BOARDING_MIN_MS=15*60000
const VF_BOARDING_MAX_MS=75*60000
const VF_BOARDING_MAX_POLLS=3
const VF_AUTO_LEG_CAP=12
const VF_BAGGAGE_WINDOW_MS=35*60000
const VF_BAGGAGE_INTERVAL_MS=10*60000
const AUTO_POLL_LANDING_LEAD_MS=35*60000
const AUTO_POLL_LANDING_TAIL_MS=4*3600000
const AUTO_POLL_EARLY_MS=15*60000
const AUTO_POLL_FINAL_MS=7*60000
const AUTO_POLL_LANDING_MS=5*60000
const AUTO_POLL_ERR_BACKOFF_MS=15*60000
// A cancellation the evening before must not wait for the 3-hour window. A few cheap checks in the last day.
const AUTO_POLL_DAY_BEFORE_MS=24*3600000
const AUTO_POLL_DAY_MS=4*3600000
const AUTO_POLL_DIVERTED_MS=30*60000
// Cancelled flights are re-checked sparsely (max 2 times, >= 3h apart, never after planned departure)
// to catch carrier reinstatement without burning active-flight 7-minute OAG cadence.
export const AUTO_POLL_CANCELLED_MS=3*3600000
export const AUTO_POLL_CANCELLED_MAX_RECHECKS=2
const LINK_MAX_MS=31*agentDay
const LINK_MAX_DELAY_MS=7*agentDay
/** Statuses a client must know at any time. The app and the website use different words. */
export function criticalStatus(value){
  const s=String(value||'')
  return /отмен|cancel/i.test(s)?'cancelled':/изменён маршрут|изменен маршрут|запасн|divert/i.test(s)?'diverted':null
}
const noStatus=value=>!value||/^статус не/i.test(String(value))
/** The best known arrival. A delayed departure moves the arrival even when nobody has sent a new estimate. */
function expectedArrival(leg){
  const departs=leg.depActual||leg.depEstimate||leg.departure
  return leg.arrActual||Math.max(leg.arrEstimate||leg.arrival,departs+(leg.arrival-leg.departure))
}
/** The link lives until a day after arrival and follows a delay, within a week of the planned arrival. */
export function linkExpiry(leg,now){
  return Math.min(now+LINK_MAX_MS,leg.arrival+LINK_MAX_DELAY_MS,expectedArrival(leg)+agentDay)
}
/** Changes between two versions of one leg, for the client page history and Telegram. */
function legChanges(i,before,after,history,at){
  const list=[]
  for(const field of ['gate','checkIn','status','depEstimate','arrEstimate','depActual','arrActual','departureTerminal','arrivalTerminal','baggage']){
    const old=before?.[field]??history.find(e=>e.i===i&&e.field===field)?.to
    const value=after[field]
    if(!value||old===value)continue
    // The first gate or estimate is not a change. A first departure, belt, desk or cancellation is news.
    if(old||['depActual','arrActual','baggage','checkIn'].includes(field)||field==='status'&&criticalStatus(value))
      list.push({i,field,from:old||null,to:value,at})
  }
  return list
}
/** Telegram-only enrichment events (first gate assignment, aircraft assignment/swap, and first Boarding status) without polluting /track change history. */
function telegramExtraChanges(i,before,after,history,at){
  const extra=[]
  const oldGate=before?.gate??history.find(e=>e.i===i&&e.field==='gate')?.to
  if(!oldGate&&after.gate)extra.push({i,field:'gate',from:null,to:after.gate,at})
  const oldReg=before?.registration
  if(after.registration&&oldReg!==after.registration)extra.push({i,field:'registration',from:oldReg||null,to:after.registration,at})
  const oldStatus=before?.status??history.find(e=>e.i===i&&e.field==='status')?.to
  if(!oldStatus&&after.status&&/посадка|boarding/i.test(String(after.status)))extra.push({i,field:'status',from:null,to:after.status,at})
  return extra
}
export function isInPre5hBriefWindow(leg,now=Date.now()){
  if(!leg||leg.depActual||leg.arrActual||criticalStatus(leg.status)==='cancelled')return false
  const planned=Number(leg?.departure)||0
  const est=Number(leg?.depEstimate)||0
  const ref=planned&&est?Math.min(planned,est):(planned||est)
  return ref>0&&now>=ref-PRE_5H_WINDOW_MS&&now<ref-PRE_DEP_WINDOW_MS
}
export function preDepWindowStart(leg){
  const planned=Number(leg?.departure)||0
  const est=Number(leg?.depEstimate)||0
  const ref=planned&&est?Math.min(planned,est):(planned||est)
  return ref?ref-PRE_DEP_WINDOW_MS:0
}
export function isInPreDepartureWindow(leg,now=Date.now()){
  if(!leg||leg.depActual||leg.arrActual||criticalStatus(leg.status)==='cancelled')return false
  const start=preDepWindowStart(leg)
  return start>0&&now>=start
}
const PRE_DEP_TG_FIELDS=new Set(['gate','departureTerminal','checkIn','depEstimate','status','depActual','registration'])
export function filterChangesForTelegram(changes,oldLegs,newLegs,history=[],now=Date.now()){
  return (changes||[]).filter(e=>{
    const leg=newLegs[e.i]
    const oldLeg=oldLegs[e.i]
    if(!leg)return false
    const current=criticalStatus(leg.status)
    if(e.field==='status'){
      const was=criticalStatus(e.from),is=criticalStatus(e.to)
      if(is||was){
        // Different words for the same event, or a source that lost the status, are not news.
        if(is===was||noStatus(e.to)||oldLeg?.arrActual)return false
        // Two sources that disagree must not send the same pair of messages all day.
        const kind=is||was
        const repeats=history.filter(h=>h.i===e.i&&h.field==='status'&&criticalStatus(h.to)===kind&&now-h.at<agentDay/2).length
        if(repeats>=2)return false
        // Cancellation, diversion and their withdrawal go out at once, at any time before or during the flight.
        if(is||!leg.depActual)return true
      }
    }
    // A cancelled flight has no other news, and a diverted one has not arrived at the planned airport.
    if(current==='cancelled'||current==='diverted'&&e.field==='arrActual')return false
    // Actual arrival is sent exactly ONCE (never repeated), even after takeoff.
    if(e.field==='arrActual'){
      const alreadySent=Boolean(oldLeg?.arrActual)||history.some(h=>h.i===e.i&&h.field==='arrActual')
      return !alreadySent
    }
    // Once arrival is recorded, suppress everything else except the first baggage belt appearance.
    if(oldLeg?.arrActual){
      if(e.field==='baggage'&&e.to&&!oldLeg.baggage&&!history.some(h=>h.i===e.i&&h.field==='baggage'))return true
      return false
    }
    // Also allow the single landed status event if arrActual is not yet present and not already sent.
    if(e.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(e.to||''))){
      const alreadySent=Boolean(oldLeg?.arrActual)||history.some(h=>h.i===e.i&&(h.field==='arrActual'||(h.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(h.to||'')))))
      return !alreadySent
    }
    // Once takeoff is already recorded, suppress all mid-flight updates (only arrival will notify once).
    if(oldLeg?.depActual)return false
    // Suppress minor departure time jitter (< 15 min) to avoid notification fatigue; pinned card still updates silently.
    if(e.field==='depEstimate'&&Number.isFinite(e.from)&&Number.isFinite(e.to)&&Math.abs(e.to-e.from)<15*60000)return false
    // Before takeoff: send ONLY primary departure updates inside the [T-3h .. actual takeoff] window.
    if(!PRE_DEP_TG_FIELDS.has(e.field))return false
    const start=preDepWindowStart(leg)
    return start>0&&now>=start
  })
}
/** Loud alerts only for actionable events (cancellation, diversion, boarding, >=15m delay, gate/terminal swap, landing). */
export function isSilentAlert(changes){
  for(const e of (changes||[])){
    if(e.field==='arrActual')return false
    if(e.field==='status'){
      if(criticalStatus(e.to)||criticalStatus(e.from))return false
      if(/посадка|boarding|задерж|delay|прибыл|приземлился|arrived|landed/i.test(String(e.to||'')))return false
    }
    if((e.field==='gate'||e.field==='departureTerminal')&&e.from)return false
    if(e.field==='depEstimate'&&Number.isFinite(e.from)&&Number.isFinite(e.to)&&Math.abs(e.to-e.from)>=15*60000)return false
  }
  return true
}
export async function agentDigest(value){
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value))
  return Array.from(new Uint8Array(bytes),v=>v.toString(16).padStart(2,'0')).join('')
}
const CONCIERGE_TIPS=new Set(['rain','warm_layer','wind','lighter'])
export function sanitizeConcierge(raw){
  if(!raw||typeof raw!=='object'||Array.isArray(raw))return undefined
  const out={}
  if(typeof raw.wifi==='boolean')out.wifi=raw.wifi
  if(typeof raw.meal==='boolean')out.meal=raw.meal
  if(Number.isFinite(raw.onTimePct)&&raw.onTimePct>=0&&raw.onTimePct<=100)out.onTimePct=Math.round(raw.onTimePct)
  if(Number.isFinite(raw.avgDelayMin)&&raw.avgDelayMin>=0&&raw.avgDelayMin<=600)out.avgDelayMin=Math.round(raw.avgDelayMin)
  if(Number.isFinite(raw.airportOnTimePct)&&raw.airportOnTimePct>=0&&raw.airportOnTimePct<=100)out.airportOnTimePct=Math.round(raw.airportOnTimePct)
  if(Number.isFinite(raw.airportCancelled)&&raw.airportCancelled>=0&&raw.airportCancelled<=9999)out.airportCancelled=Math.round(raw.airportCancelled)
  if(typeof raw.inboundNumber==='string'){
    const num=raw.inboundNumber.trim().toUpperCase().replace(/\s+/g,'')
    if(/^([A-Z0-9]{2,3})\d{1,5}[A-Z]?$/.test(num)){
      out.inboundNumber=num
      if(typeof raw.inboundFrom==='string'){
        const from=raw.inboundFrom.trim().toUpperCase()
        if(/^[A-Z]{3,4}$/.test(from))out.inboundFrom=from
      }
      if(Number.isFinite(raw.inboundDelayMin)&&raw.inboundDelayMin>=-120&&raw.inboundDelayMin<=1440)out.inboundDelayMin=Math.round(raw.inboundDelayMin)
    }
  }
  if(typeof raw.arrivalTip==='string'&&CONCIERGE_TIPS.has(raw.arrivalTip))out.arrivalTip=raw.arrivalTip
  if(Number.isFinite(raw.tzShiftMin)&&Math.abs(raw.tzShiftMin)>=180&&Math.abs(raw.tzShiftMin)<=1440)out.tzShiftMin=Math.round(raw.tzShiftMin)
  return Object.keys(out).length?out:undefined
}
export function publicFlight(raw,now){
  if(!raw||!/^([A-Z0-9]{2,3})\d{1,5}[A-Z]?$/.test(raw.number)||!(/^[A-Z]{3,4}$/.test(raw.from)&&/^[A-Z]{3,4}$/.test(raw.to))||raw.from===raw.to)throw Error()
  const out={}
  for(const key of ['number','from','to','status','gate','checkIn','departureTerminal','arrivalTerminal','baggage','registration','model','age','airline','operatingCarrier','originWeather','destinationWeather','zone','destinationZone']){
    const v=raw[key]
    if(typeof v==='string'&&v.trim())out[key]=v.trim().slice(0,80)
  }
  if(out.status){
    if(!normalizePublicStatus(out.status))out.status='Статус не получен'
  }
  const origWx=sanitizePublicWeather(out.originWeather,Number.isInteger(raw.originWeatherCode)||Number.isFinite(raw.originTempC)?{code:raw.originWeatherCode,tempC:raw.originTempC,windMs:raw.originWindMs}:null)
  if(origWx)out.originWeather=origWx;else delete out.originWeather
  const destWx=sanitizePublicWeather(out.destinationWeather,Number.isInteger(raw.destinationWeatherCode)||Number.isFinite(raw.destinationTempC)?{code:raw.destinationWeatherCode,tempC:raw.destinationTempC,windMs:raw.destinationWindMs}:null)
  if(destWx)out.destinationWeather=destWx;else delete out.destinationWeather
  for(const key of ['departure','arrival','updated','depEstimate','arrEstimate','depActual','arrActual','signal']){
    const v=raw[key]
    if(Number.isSafeInteger(v)&&v>0&&v<4102444800000)out[key]=v
  }
  if(!out.number||!out.from||!out.to||!out.departure||!out.arrival||out.arrival<=out.departure||out.arrival-out.departure>2*agentDay||out.updated>now+300000||out.arrActual>now+300000)throw Error()
  for(const z of [out.zone,out.destinationZone])if(z)new Intl.DateTimeFormat('en',{timeZone:z})
  if(out.signal&&out.signal<=now+60000&&Number.isFinite(raw.lat)&&Number.isFinite(raw.lon)&&Math.abs(raw.lat)<=90&&Math.abs(raw.lon)<=180){
    out.lat=raw.lat;out.lon=raw.lon
  }else delete out.signal
  for(const k of ['originWeatherAt','destinationWeatherAt'])if(Number.isSafeInteger(raw[k])&&raw[k]>0&&raw[k]<=now+60000)out[k]=raw[k]
  if(out.signal&&raw.airborne===true)out.airborne=true
  if(out.signal&&raw.approx===true)out.approx=true
  if(out.signal&&Number.isFinite(raw.heading)&&raw.heading>=0&&raw.heading<360)out.heading=raw.heading
  if(raw.staleBinding===true)out.staleBinding=true
  if(out.registration&&/^https:\/\/(?:cdn\.planespotters\.net|t\.planespotters\.net|airport-data\.com|thumb\.wikimedia\.org|upload\.wikimedia\.org)\/[A-Za-z0-9._/%(),:-]+$/i.test(raw.photo)&&/^https:\/\/(?:www\.planespotters\.net|airport-data\.com|commons\.wikimedia\.org)\/[A-Za-z0-9._/%(),:-]+$/i.test(raw.photoPage)&&typeof raw.credit==='string'&&raw.credit.trim()){
    out.photo=raw.photo;out.photoPage=raw.photoPage;out.credit=raw.credit.trim().slice(0,90)
    if(typeof raw.license==='string'&&raw.license.trim())out.license=raw.license.trim().slice(0,40)
  }
  const concierge=sanitizeConcierge(raw.concierge)
  if(concierge)out.concierge=concierge
  return out
}
export async function agentGateway(request,env,now=Date.now()){
  const reply=(status,obj={})=>new Response(JSON.stringify(obj),{status,headers:{'Content-Type':'application/json','Cache-Control':'private, no-store','Referrer-Policy':'no-referrer','X-Content-Type-Options':'nosniff'}})
  const db=env.AGENT_DB
  if(!db)return reply(503)
  if(request.method!=='POST'||!request.headers.get('content-type')?.startsWith('application/json'))return reply(405)
  if(request.headers.get('origin')&&request.headers.get('origin')!==new URL(request.url).origin)return reply(403)
  const size=Number(request.headers.get('content-length'))
  if(!size||size>32768)return reply(413)
  let x
  try{x=await request.json()}catch{return reply(400)}
  const valid=v=>typeof v==='string'&&/^[a-f0-9]{64}$/.test(v)
  if(!x||!['read','create','publish','add','revoke','inspect','edit','subscribe','boost'].includes(x.op))return reply(400)
  if(x.op!=='publish'&&x.op!=='boost'&&!valid(x.token))return reply(400)
  const token=x.token&&await agentDigest(x.token)
  const sql=(query,...args)=>db.prepare(query).bind(...args)
  try{
    if(x.op==='read'||x.op==='subscribe'){
      await viewerSchema(db)
      const row=await sql('SELECT card,revision,expires,signature,published,message,contact,coalesce(edited,0) edited FROM viewers JOIN streams ON viewers.stream=streams.id LEFT JOIN notes ON viewers.id=notes.viewer WHERE viewers.id=? AND expires>?',token,now).first()
      if(!row)return reply(410)
      if(x.op==='subscribe'){
        const isWa=x.channel==='whatsapp'
        if(isWa?!whatsappReady(env):!botReady(env))return reply(503)
        const ticket=crypto.randomUUID().replaceAll('-','')
        const linkEnc=await encryptLinkToken(x.token,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim()||env.WA_VERIFY_TOKEN?.trim())
        await sql('INSERT INTO notes(viewer,ticket,untilMs,link_enc,ticket_lang) VALUES(?,?,?,?,?) ON CONFLICT(viewer) DO UPDATE SET ticket=excluded.ticket,untilMs=excluded.untilMs,link_enc=excluded.link_enc,ticket_lang=excluded.ticket_lang',token,await agentDigest(ticket),now+300000,linkEnc,normalizeBotLang(x.lang)).run()
        if(isWa){
          const cmd='START '+ticket
          return reply(200,{url:'https://wa.me/'+env.WA_BOT_PHONE.trim()+'?text='+encodeURIComponent(cmd),command:cmd})
        }
        return reply(200,{url:'https://t.me/'+env.BOT_USERNAME.trim()+'?start='+ticket,command:'/start '+ticket})
      }
      if(x.open===true){
        const openId=typeof x.openId==='string'&&/^[a-f0-9]{16,32}$/.test(x.openId)?x.openId:null
        if(openId){
          const claim=await sql('INSERT OR IGNORE INTO open_seen(viewer,open_id,at) VALUES(?,?,?)',token,openId,now).run()
          if(Number(claim?.meta?.changes??claim?.changes??0)>0){
            await sql('INSERT INTO notes(viewer,opens) VALUES(?,1) ON CONFLICT(viewer) DO UPDATE SET opens=opens+1',token).run()
          }
        }else{
          await sql('INSERT INTO notes(viewer,opens) VALUES(?,1) ON CONFLICT(viewer) DO UPDATE SET opens=opens+1',token).run()
        }
      }
      if(x.revision===row.revision&&(x.edited||0)===row.edited)return reply(200,{same:true,expires:row.expires})
      return reply(200,{...row,telegram:botReady(env),whatsapp:whatsappReady(env),card:JSON.parse(row.card)})
    }
    const agentCode=async()=>typeof x.code==='string'&&Boolean(env.AGENT_HASH)&&await agentDigest(x.code)===env.AGENT_HASH
    let owner
    if(x.op==='revoke'&&x.owner==null){
      // The owner key is lost with the phone or the browser. The link itself and the agent code are enough to close it.
      if(!await agentCode())return reply(403)
      await viewerSchema(db)
      owner=(await sql('SELECT stream FROM viewers WHERE id=?',token).first())?.stream
      if(!owner)return reply(410)
    }else{
      if(!valid(x.owner))return reply(403)
      owner=await agentDigest(x.owner)
    }
    if(x.op==='create'){
      if(!await agentCode())return reply(403)
      await viewerSchema(db)
    }
    const current=await sql('SELECT * FROM streams WHERE id=?',owner).first()
    if(x.op!=='create'&&(!current||current.expires<=now))return reply(410)
    if(x.op==='inspect'||x.op==='edit'){
      await viewerSchema(db)
      if(!await sql('SELECT id FROM viewers WHERE id=? AND stream=?',token,owner).first())return reply(403)
      if(x.op==='edit'){
        const message=String(x.message||'').trim(),contact=String(x.contact||'').trim()
        if(message.length>480||contact&&!/^https:\/\/(?:t\.me\/[a-zA-Z][a-zA-Z0-9_]{4,31}|wa\.me\/[1-9]\d{6,14})$/.test(contact))return reply(400)
        await sql('INSERT INTO notes(viewer,message,contact,edited) VALUES(?,?,?,?) ON CONFLICT(viewer) DO UPDATE SET message=excluded.message,contact=excluded.contact,edited=max(edited+1,excluded.edited)',token,message,contact,now).run()
      }
      const row=await sql('SELECT message,contact,opens,edited,chat,wa_phone,wa_window_until FROM notes WHERE viewer=?',token).first()
      const telegramSubscribed=Boolean(row?.chat)
      const whatsappSubscribed=Boolean(row?.wa_phone&&Number(row?.wa_window_until||0)>now)
      const base={
        opens:Number(row?.opens||0),
        edited:Number(row?.edited||0),
        subscribed:telegramSubscribed||whatsappSubscribed,
        telegramSubscribed,
        whatsappSubscribed,
        autoNotify:Boolean(current.boarding_boost),
      }
      if(x.op==='inspect'&&x.brief===true)return reply(200,base)
      return reply(200,{
        ...base,
        message:row?.message||'',
        contact:row?.contact||'',
      })
    }
    if(x.op==='revoke'){
      let subscriber=null
      if(botReady(env)||whatsappReady(env)){
        await viewerSchema(db)
        subscriber=await sql('SELECT chat,wa_phone,wa_window_until,lang FROM notes JOIN viewers ON viewer=id WHERE viewers.id=? AND stream=? AND (chat IS NOT NULL OR wa_phone IS NOT NULL)',token,owner).first()
      }
      const [removed]=await db.batch([sql('DELETE FROM viewers WHERE id=? AND stream=?',token,owner),
        sql('DELETE FROM streams WHERE id=? AND NOT EXISTS (SELECT 1 FROM viewers WHERE stream=?)',owner,owner)])
      if(removed?.meta?.changes&&subscriber){
        const text=botTr('Ссылка на отслеживание рейса отозвана. Уведомления остановлены.','The flight tracking link has been revoked. Notifications have stopped.',subscriber.lang)
        const tasks=[]
        if(botReady(env)&&subscriber.chat)tasks.push(telegramSend(env,subscriber.chat,text).catch(()=>false))
        if(whatsappReady(env)&&subscriber.wa_phone&&Number(subscriber.wa_window_until||0)>now)tasks.push(whatsappSendText(env,subscriber.wa_phone,text).catch(()=>false))
        if(tasks.length){
          const send=Promise.allSettled(tasks)
          if(env.wait)env.wait(send);else await send
        }
      }
      return reply(200,{ok:true})
    }
    if(x.op==='add'){
      await sql('INSERT OR IGNORE INTO viewers VALUES (?,?)',token,owner).run()
      return reply(200,{expires:current.expires,revision:current.revision})
    }
    if(x.op==='boost'){
      if(typeof x.boardingBoost!=='boolean')return reply(400)
      const nextBoost=x.boardingBoost?1:0
      await sql('UPDATE streams SET boarding_boost=? WHERE id=?',nextBoost,owner).run()
      return reply(200,{ok:true,boardingBoost:Boolean(nextBoost)})
    }
    let card
    try{card=publicFlight(x.card,now)}catch{return reply(400)}
    let legs=[card]
    if(x.card.legs!=null){
      if(!Array.isArray(x.card.legs)||x.card.legs.length>3)return reply(400)
      try{card.legs=x.card.legs.map(leg=>publicFlight(leg,now))}catch{return reply(400)}
      legs=legs.concat(card.legs)
      if(legs.some((v,i)=>i&&v.departure<legs[i-1].arrival))return reply(400)
    }
    const last=legs.at(-1)
    const identity=legs.map(v=>[v.number,v.from,v.to,v.departure].join('/')).join('|')
    const expires=linkExpiry(last,now)
    if(expires<=now)return reply(410)
    if(x.op==='create'){
      if(current)return reply(409)
      const name=typeof x.signature==='string'?x.signature.trim().slice(0,48):''
      const boost=x.boardingBoost===false?0:1
      await db.batch([sql('DELETE FROM streams WHERE expires<=?',now),
        sql('DELETE FROM favt_sent WHERE sent_at<?',now-LINK_MAX_MS),
        sql('DELETE FROM open_seen WHERE at<?',now-agentDay),
        sql('INSERT INTO streams(id,identity,signature,card,revision,expires,published,boarding_boost) VALUES (?,?,?,?,1,?,?,?)',owner,identity,name,JSON.stringify(card),expires,now,boost),
        sql('INSERT INTO viewers VALUES (?,?)',token,owner)])
      return reply(200,{expires,revision:1,published:now,boardingBoost:Boolean(boost)})
    }
    const previous=JSON.parse(current.card)
    const history=previous.history||[]
    delete previous.history
    const old=[previous,...(previous.legs||[])]
    // A source that no longer sends a status has not withdrawn the cancellation.
    legs.forEach((leg,i)=>{if(noStatus(leg.status)&&criticalStatus(old[i]?.status))leg.status=old[i].status})
    // A retry after a lost response is safe only for the exact same normalized payload.
    if(current.identity===identity&&x.revision===current.revision-1&&JSON.stringify(previous)===JSON.stringify(card))
      return reply(200,{revision:current.revision,expires:current.expires,published:current.published})
    if(current.identity!==identity||current.revision!==x.revision|| legs.some((leg,i)=>(old[i]?.updated||0)>(leg.updated||0)))return reply(409,{revision:current.revision})
    const changes=[]
    const tgRawChanges=[]
    legs.forEach((leg,i)=>{
      const baseChanges=legChanges(i,old[i],leg,history,now)
      changes.push(...baseChanges)
      tgRawChanges.push(...baseChanges,...telegramExtraChanges(i,old[i],leg,history,now))
    })
    card.history=[...changes,...history].slice(0,40)
    const nextBoost=typeof x.boardingBoost==='boolean'?(x.boardingBoost?1:0):Number(current.boarding_boost||0)
    const result=await sql('UPDATE streams SET card=?,revision=revision+1,published=?,expires=?,boarding_boost=? WHERE id=? AND revision=?',JSON.stringify(card),now,expires,nextBoost,owner,current.revision).run()
    if(!result.meta.changes)return reply(409)
    for(let i=0;i<legs.length;i++){
      if(criticalStatus(old[i]?.status)==='cancelled'&&criticalStatus(legs[i]?.status)!=='cancelled'){
        try{await sql('UPDATE auto_poll SET cancel_polls=0 WHERE stream=? AND leg_idx=?',owner,i).run()}catch{}
      }
    }
    const tgChanges=filterChangesForTelegram(tgRawChanges,old,legs,history,now)
    if(botReady(env)||whatsappReady(env)){
      const work=Promise.allSettled([
        sendPre5hBriefIfDue(db,owner,legs,env,now),
        tgChanges.length?notifyChats(db,owner,tgChanges,legs,env,telegramSend,whatsappSendText,now):Promise.resolve(0),
        botReady(env)?updateLiveCards(db,owner,legs,env,now):Promise.resolve(0),
      ]).catch(()=>{})
      if(env.wait)env.wait(work);else await work
    }
    return reply(200,{revision:current.revision+1,expires,published:now})
  }catch{return reply(503)}
}

const readyStores=new WeakSet()
async function viewerSchema(db){
  if(readyStores.has(db))return
  await db.batch([
    db.prepare('CREATE TABLE IF NOT EXISTS streams(id TEXT PRIMARY KEY,identity TEXT,signature TEXT,card TEXT,revision INTEGER,expires INTEGER,published INTEGER,boarding_boost INTEGER DEFAULT 0)'),
    db.prepare('CREATE TABLE IF NOT EXISTS viewers(id TEXT PRIMARY KEY,stream TEXT REFERENCES streams(id) ON DELETE CASCADE)'),
    db.prepare('CREATE INDEX IF NOT EXISTS by_stream ON viewers(stream)'),
    db.prepare('CREATE INDEX IF NOT EXISTS expiry ON streams(expires)'),
    db.prepare("CREATE TABLE IF NOT EXISTS notes(viewer TEXT PRIMARY KEY REFERENCES viewers(id) ON DELETE CASCADE,message TEXT DEFAULT '',contact TEXT DEFAULT '',edited INTEGER DEFAULT 0,opens INTEGER DEFAULT 0,ticket TEXT,untilMs INTEGER,chat TEXT,link_enc TEXT,ticket_lang TEXT,lang TEXT,live_msg_id INTEGER)"),
    db.prepare('CREATE TABLE IF NOT EXISTS favt_sent(stream TEXT,airport TEXT,fingerprint TEXT,sent_at INTEGER,PRIMARY KEY(stream,airport,fingerprint))'),
    db.prepare('CREATE TABLE IF NOT EXISTS pre5_sent(stream TEXT,leg_idx INTEGER,sent_at INTEGER,PRIMARY KEY(stream,leg_idx))'),
    db.prepare('CREATE TABLE IF NOT EXISTS auto_poll(stream TEXT,leg_idx INTEGER,last_poll INTEGER DEFAULT 0,last_err INTEGER DEFAULT 0,polls INTEGER DEFAULT 0,vf_polls INTEGER DEFAULT 0,cancel_polls INTEGER DEFAULT 0,PRIMARY KEY(stream,leg_idx))'),
    db.prepare('CREATE TABLE IF NOT EXISTS auto_poll_quota(day TEXT PRIMARY KEY,count INTEGER DEFAULT 0)'),
    db.prepare('CREATE TABLE IF NOT EXISTS open_seen(viewer TEXT REFERENCES viewers(id) ON DELETE CASCADE,open_id TEXT,at INTEGER,PRIMARY KEY(viewer,open_id))')])
  // Upgrade existing D1 databases created before these columns existed.
  for(const column of ['link_enc','ticket_lang','lang','wa_phone'])await Promise.resolve().then(()=>db.prepare('ALTER TABLE notes ADD COLUMN '+column+' TEXT').run()).catch(()=>{})
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE notes ADD COLUMN live_msg_id INTEGER').run()).catch(()=>{})
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE notes ADD COLUMN wa_window_until INTEGER').run()).catch(()=>{})
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE streams ADD COLUMN boarding_boost INTEGER DEFAULT 0').run()).catch(()=>{})
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE auto_poll ADD COLUMN vf_polls INTEGER DEFAULT 0').run()).catch(()=>{})
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE auto_poll ADD COLUMN cancel_polls INTEGER DEFAULT 0').run()).catch(()=>{})
  readyStores.add(db)
}
const b64u=bytes=>btoa(String.fromCharCode(...bytes)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'')
const fromB64u=str=>{const pad='='.repeat((4-str.length%4)%4);return Uint8Array.from(atob(str.replaceAll('-','+').replaceAll('_','/')+pad),c=>c.charCodeAt(0))}
async function tokenCipherKey(secret){
  const hash=await crypto.subtle.digest('SHA-256',new TextEncoder().encode('skyobs-link-v1:'+secret))
  return crypto.subtle.importKey('raw',hash,{name:'AES-GCM'},false,['encrypt','decrypt'])
}
export async function encryptLinkToken(rawToken,secret){
  if(!rawToken||!secret||!/^[a-f0-9]{64}$/.test(rawToken))return null
  const iv=crypto.getRandomValues(new Uint8Array(12))
  const key=await tokenCipherKey(secret)
  const ct=new Uint8Array(await crypto.subtle.encrypt({name:'AES-GCM',iv},key,new TextEncoder().encode(rawToken)))
  const out=new Uint8Array(12+ct.length);out.set(iv,0);out.set(ct,12)
  return b64u(out)
}
export async function decryptLinkToken(enc,secret){
  if(!enc||!secret)return null
  try{
    const bytes=fromB64u(enc)
    if(bytes.length<29)return null
    const key=await tokenCipherKey(secret)
    const plain=await crypto.subtle.decrypt({name:'AES-GCM',iv:bytes.subarray(0,12)},key,bytes.subarray(12))
    const raw=new TextDecoder().decode(plain)
    return /^[a-f0-9]{64}$/.test(raw)?raw:null
  }catch{return null}
}
const PUBLIC_BASE='https://skyobs.fly'
export function buildAlertReplyMarkup(flightNumber,airports,viewerToken,baseUrl=PUBLIC_BASE,lang=false){
  const activeLang=normalizeBotLang(lang)
  const rows=[]
  const num=displayNo(flightNumber)
  if(viewerToken&&/^[a-f0-9]{64}$/.test(viewerToken)){
    rows.push([{text:botTr('✈️ Открыть рейс ','✈️ Open flight ',activeLang)+num,url:baseUrl+'/track#'+viewerToken}])
  }
  const apBtns=[]
  const seen=new Set()
  for(const code of airports||[]){
    const c=String(code||'').trim().toUpperCase()
    if(!/^[A-Z]{3}$/.test(c)||seen.has(c))continue
    seen.add(c)
    apBtns.push({text:botTr('ⓘ Аэропорт ','ⓘ Airport ',activeLang)+c,url:baseUrl+'/track#airport='+c})
  }
  if(apBtns.length)rows.push(apBtns.slice(0,2))
  return rows.length?{inline_keyboard:rows}:undefined
}
function botReady(env){
  return !!(env.BOT_TOKEN?.trim()&&env.HOOK_SECRET?.trim()&&/^[A-Za-z0-9_]{5,32}$/.test(env.BOT_USERNAME?.trim()||''))
}
export function whatsappReady(env){
  return !!(env?.WA_PHONE_NUMBER_ID?.trim()&&env?.WA_ACCESS_TOKEN?.trim()&&env?.WA_VERIFY_TOKEN?.trim()&&/^[1-9]\d{6,14}$/.test(env?.WA_BOT_PHONE?.trim()||''))
}
export async function whatsappSendText(env,phone,text,fetcher=fetch){
  const to=String(phone||'').replace(/\D/g,'')
  if(!whatsappReady(env)||!/^[1-9]\d{6,14}$/.test(to)||!text)return false
  try{
    const res=await fetcher('https://graph.facebook.com/v21.0/'+encodeURIComponent(env.WA_PHONE_NUMBER_ID.trim())+'/messages',{
      method:'POST',redirect:'manual',
      headers:{'Content-Type':'application/json','Authorization':'Bearer '+env.WA_ACCESS_TOKEN.trim()},
      body:JSON.stringify({messaging_product:'whatsapp',to,type:'text',text:{body:String(text).slice(0,4096),preview_url:false}}),
    })
    return res.ok
  }catch{return false}
}
async function telegramSendWithId(env,id,text,replyMarkup,silent=false){
  const payload={chat_id:id,text}
  if(replyMarkup)payload.reply_markup=replyMarkup
  if(silent)payload.disable_notification=true
  const res=await fetch('https://api.telegram.org/bot'+env.BOT_TOKEN.trim()+'/sendMessage',{method:'POST',redirect:'manual',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)})
  if(res.type==='opaqueredirect'||res.status>=300&&res.status<400||!res.ok)return {ok:false,messageId:null}
  const data=await res.json().catch(()=>null)
  const mid=Number(data?.result?.message_id)
  return {ok:true,messageId:Number.isSafeInteger(mid)&&mid>0?mid:null}
}
async function telegramSend(env,id,text,replyMarkup,silent=false){
  return (await telegramSendWithId(env,id,text,replyMarkup,silent)).ok
}
async function telegramEdit(env,id,messageId,text,replyMarkup){
  if(!messageId)return false
  const payload={chat_id:id,message_id:messageId,text}
  if(replyMarkup)payload.reply_markup=replyMarkup
  const res=await fetch('https://api.telegram.org/bot'+env.BOT_TOKEN.trim()+'/editMessageText',{method:'POST',redirect:'manual',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)})
  if(res.type==='opaqueredirect'||res.status>=300&&res.status<400)return false
  return res.ok
}
async function telegramPin(env,id,messageId){
  if(!messageId)return false
  const res=await fetch('https://api.telegram.org/bot'+env.BOT_TOKEN.trim()+'/pinChatMessage',{method:'POST',redirect:'manual',headers:{'Content-Type':'application/json'},body:JSON.stringify({chat_id:id,message_id:messageId,disable_notification:true})})
  return res.ok
}
async function telegramAnswerInline(env,inlineQueryId,results){
  if(!inlineQueryId)return false
  const res=await fetch('https://api.telegram.org/bot'+env.BOT_TOKEN.trim()+'/answerInlineQuery',{
    method:'POST',redirect:'manual',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({inline_query_id:inlineQueryId,results,cache_time:20,is_personal:true}),
  })
  return res.ok
}
function displayNo(n){
  return String(n||'').replace(/\s/g,'').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/,'$1')
}
function hm(ms,zone,lang){
  return new Intl.DateTimeFormat(botIntlLocale(lang),{timeZone:zone||'UTC',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(ms)
}
function dayKey(ms,zone){
  return new Intl.DateTimeFormat('sv-SE',{timeZone:zone||'UTC',year:'numeric',month:'2-digit',day:'2-digit'}).format(ms)
}
function shortDay(ms,zone,lang=false){
  return new Intl.DateTimeFormat(botIntlLocale(lang),{timeZone:zone||'UTC',day:'numeric',month:'short'}).format(ms)
}
function youngAircraftAge(age,lang){
  const m=/^(\d{1,2})\b/.exec(String(age||'').trim())
  return m&&Number(m[1])<10?aircraftAgeText(String(age).trim(),lang):null
}
function briefDuration(ms,lang){
  const code=normalizeBotLang(lang)
  const [hour,minute]={ru:[' ч',' мин'],en:['h','m'],de:[' Std.',' Min.'],sr:[' ч',' мин'],'cnr-Cyrl':[' ч',' мин']}[code]||[' h',' min']
  const m=Math.max(1,Math.round(Math.abs(ms)/60000))
  const h=Math.floor(m/60),min=m%60
  return [h?h+hour:'',min||!h?min+minute:''].filter(Boolean).join(' ')
}
const alertWeatherPattern=new RegExp('(?<![a-z])('+WEATHER_EN_TERMS.map(term=>term.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')).join('|')+')(?![a-z])','gi')
function alertWeather(raw,lang){
  const safe=sanitizePublicWeather(raw)
  if(!safe)return ''
  if(lang==='ru')return safe
  return weatherEn(safe).replace(alertWeatherPattern,match=>{
    const term=WEATHER_EN_TERMS.find(key=>key.toLowerCase()===match.toLowerCase())
    return botTr(match,term||match,lang)
  })
}
function formatAlertText(changes,legs,lang=false){
  const activeLang=normalizeBotLang(lang)
  const nonRu=activeLang!=='ru'
  const t=(ru,en)=>botTr(ru,en,activeLang)
  const status=v=>t(v,statusEn(v)),weather=v=>alertWeather(v,activeLang)
  const byLeg=new Map()
  for(const e of changes){
    if(!byLeg.has(e.i))byLeg.set(e.i,[])
    byLeg.get(e.i).push(e)
  }
  const blocks=[]
  for(const [idx,items] of byLeg.entries()){
    const leg=legs[idx]
    if(!leg)continue
    const num=displayNo(leg.number)
    const depZone=leg.zone||'UTC'
    const arrZone=leg.destinationZone||depZone
    const baseDay=dayKey(leg.depActual||leg.depEstimate||leg.departure,depZone)
    const fmtTime=(ms,z)=>hm(ms,z,activeLang)+(dayKey(ms,z)!==baseDay?' ('+shortDay(ms,z,activeLang)+')':'')
    const depT=leg.depActual||leg.depEstimate||leg.departure
    const arrT=leg.arrActual||leg.arrEstimate||leg.arrival
    const landedEvent=items.find(e=>e.field==='arrActual')||items.find(e=>e.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(e.to)))
    const takeoffEvent=items.find(e=>e.field==='depActual')||items.find(e=>e.field==='status'&&/в полёте|вылетел|in flight|departed/i.test(String(e.to)))
    const lines=[]
    let headerShown=false
    const statusEvent=items.find(e=>e.field==='status')
    const critical=criticalStatus(statusEvent?.to)
    if(critical){
      const route=leg.from+' → '+leg.to
      const plan=shortDay(leg.departure,depZone,activeLang)+', '+hm(leg.departure,depZone,activeLang)
      blocks.push(critical==='cancelled'
        ?(nonRu
          ?'❌ '+t('Рейс','Flight')+' '+num+' '+t('отменён','is cancelled')+'\n'+route+' · '+t('вылет по плану','scheduled departure')+' '+plan+'\n'+t('Уточните у авиакомпании замену рейса или возврат.','Ask the airline about another flight or a refund.')
          :'❌ Рейс '+num+' отменён\n'+route+' · вылет по плану '+plan+'\nУточните у авиакомпании замену рейса или возврат.')
        :(nonRu
          ?'⚠️ '+t('Рейс','Flight')+' '+num+' '+t('изменён маршрут','is diverted')+'\n'+route+' · '+t('Новый аэропорт прилёта уточняйте у авиакомпании.','Ask the airline for the new arrival airport.')
          :'⚠️ У рейса '+num+' изменён маршрут\n'+route+' · самолёт не следует в '+leg.to+' по плану. Новый аэропорт прилёта уточняйте у авиакомпании.'))
      continue
    }
    if(criticalStatus(statusEvent?.from)==='cancelled'&&!landedEvent&&!takeoffEvent){
      lines.push(nonRu?'✅ '+t('Рейс','Flight')+' '+num+' '+t('снова выполняется, отмена снята','is operating again, the cancellation is withdrawn'):'✅ Рейс '+num+' снова выполняется, отмена снята',t('Вылет: ','Departure: ')+fmtTime(depT,depZone))
      headerShown=true
    }
    if(landedEvent){
      const arrAt=leg.arrActual||arrT
      const extras=[leg.arrivalTerminal?t('терм. ','term. ')+leg.arrivalTerminal:null,leg.baggage?t('багаж ','baggage belt ')+leg.baggage:null].filter(Boolean).join(' · ')
      lines.push('🛬 '+num+t(' прибыл в ',' arrived at ')+fmtTime(arrAt,arrZone)+(extras?' · '+extras:''))
      if(leg.destinationWeather)lines.push(t('Погода в ','Weather in ')+leg.to+': '+weather(leg.destinationWeather))
      const tip=formatCountryShortTip(leg.to,undefined,botIntlLocale(activeLang))
      if(tip)lines.push(tip)
      headerShown=true
    }else if(takeoffEvent){
      const depAt=leg.depActual||depT
      const durText=arrT>depAt?t(' · в пути ~',' · flight time ~')+briefDuration(arrT-depAt,activeLang):''
      const etaText=arrT>depAt?t(' · прилёт около ',' · arrival around ')+fmtTime(arrT,arrZone):''
      lines.push('🛫 '+num+t(' вылетел в ',' departed at ')+fmtTime(depAt,depZone)+durText+etaText)
      const acLine=[leg.model,leg.registration,youngAircraftAge(leg.age,activeLang)].filter(Boolean).join(' · ')
      if(acLine)lines.push('🛩 '+acLine)
      if(leg.destinationWeather)lines.push(t('Погода в ','Weather in ')+leg.to+': '+weather(leg.destinationWeather))
      const tip=formatCountryTip(leg.to,undefined,botIntlLocale(activeLang))
      if(tip)lines.push(tip)
      headerShown=true
    }
    const wxHazard=raw=>raw&&/дожд|снег|туман|гроз|град|метел|ливень|шторм|rain|snow|fog|storm|thunder/i.test(String(raw))
    for(const e of items){
      if(e.field==='arrActual'||e.field==='depActual')continue
      if(e.field==='status'&&(landedEvent||takeoffEvent||headerShown))continue
      if(e.field==='arrEstimate'&&landedEvent)continue
      if(e.field==='baggage'&&landedEvent&&e.to===leg.baggage)continue
      if(e.field==='gate')lines.push(t('Выход: ','Gate: ')+(e.from?e.from+' → ':'')+e.to)
      else if(e.field==='registration'){
        const acVal=[leg.model,e.from?e.from+' → '+e.to:e.to,youngAircraftAge(leg.age,activeLang)].filter(Boolean).join(' · ')
        if(acVal)lines.push('🛩 '+t('Борт: ','Aircraft: ')+acVal)
      }
      else if(e.field==='checkIn')lines.push(t('Стойки: ','Check-in desks: ')+(e.from?e.from+' → ':'')+e.to)
      else if(e.field==='departureTerminal')lines.push(t('Терминал вылета: ','Departure terminal: ')+e.from+' → '+e.to)
      else if(e.field==='arrivalTerminal')lines.push(t('Терминал прилёта: ','Arrival terminal: ')+e.from+' → '+e.to)
      else if(e.field==='baggage')lines.push(e.from?t('Багаж: ','Baggage belt: ')+e.from+' → '+e.to:t('Багаж: лента ','Baggage belt: ')+e.to)
      else if(e.field==='status')lines.push(t('Статус: ','Status: ')+(e.from?status(e.from)+' → ':'')+status(e.to))
      else if(e.field==='depEstimate'){
        const d=Math.round((e.to-e.from)/60000)
        lines.push(t('Вылет: ','Departure: ')+fmtTime(e.from,depZone)+' → '+fmtTime(e.to,depZone)+(d?' ('+(d>0?'+':'')+d+t(' мин)',' min)'):''))
      }else if(e.field==='arrEstimate'){
        const d=Math.round((e.to-e.from)/60000)
        lines.push(t('Прилёт расч.: ','Estimated arrival: ')+fmtTime(e.from,arrZone)+' → '+fmtTime(e.to,arrZone)+(d?' ('+(d>0?'+':'')+d+t(' мин)',' min)'):''))
      }
    }
    if(!landedEvent&&!takeoffEvent&&wxHazard(leg.originWeather)){
      lines.push(t('Погода в ','Weather in ')+leg.from+': '+weather(leg.originWeather))
    }
    if(lines.length){
      blocks.push(headerShown?lines.join('\n'):'✈️ '+num+'\n'+lines.join('\n'))
    }
  }
  return blocks.join('\n\n')
}
export function formatFavtDepartureAlert(flightNumber,airport,notice,lang=false,isArrival=false){
  const activeLang=normalizeBotLang(lang)
  const nonRu=activeLang!=='ru'
  const t=(ru,en)=>botTr(ru,en,activeLang)
  const num=displayNo(flightNumber)
  const code=String(airport||'').toUpperCase()
  const excerpt=String(notice?.text||'').trim().slice(0,220)
  const head=notice?.state==='lifted'
    ?(nonRu?'✅ Rosaviatsia · '+code+': '+t('ограничения сняты, аэропорт возобновляет работу','restrictions lifted, the airport is resuming work'):'✅ Росавиация · '+code+': ограничения сняты, аэропорт возобновляет работу')
    :notice?.partial
    ?(nonRu?'✅ Rosaviatsia · '+code+': '+t('вылеты разрешены, ограничения на приём рейсов ещё действуют','departures are allowed, arrivals are still restricted'):'✅ Росавиация · '+code+': вылеты разрешены, ограничения на приём рейсов ещё действуют')
    :notice?.state==='approval'
    ?(nonRu?'⚠️ Rosaviatsia · '+code+': '+t('аэропорт принимает и выпускает рейсы по согласованию','arrivals and departures only by approval'):'⚠️ Росавиация · '+code+': аэропорт принимает и выпускает рейсы по согласованию')
    :(nonRu?'⚠️ Rosaviatsia · '+code+': '+t('введены ограничения на приём и выпуск ВС','arrivals and departures are restricted'):'⚠️ Росавиация · '+code+': введены ограничения на приём и выпуск ВС')
  const when=notice?.at?shortDay(notice.at,'Europe/Moscow',activeLang)+', '+hm(notice.at,'Europe/Moscow',activeLang):''
  const posted=when?(nonRu?t('Сообщение от ','Posted ')+when+t(' МСК',' Moscow time'):'Сообщение от '+when+' МСК'):''
  const roleLabel=isArrival?t('Рейс прилёта: ','Arriving flight: '):t('Рейс вылета: ','Departing flight: ')
  return [head,roleLabel+num,posted,excerpt&&(nonRu?t('','Original message in Russian: '):'')+excerpt].filter(Boolean).join('\n')
}
export async function checkAndNotifyFavtDepartures(db,env,favtData,now=Date.now(),sendFn=telegramSend){
  if(!db||!favtData?.ok||!favtData?.byAirport)return 0
  if(!botReady(env)&&sendFn===telegramSend)return 0
  await viewerSchema(db)
  const {results:streams}=await db.prepare('SELECT id,card FROM streams WHERE expires>?').bind(now).all()
  let sent=0
  for(const s of streams||[]){
    let card
    try{card=JSON.parse(s.card)}catch{continue}
    const legs=[card,...(Array.isArray(card.legs)?card.legs:[])]
    for(const leg of legs){
      if(!leg||leg.arrActual||criticalStatus(leg.status)==='cancelled')continue
      const from=String(leg?.from||'').toUpperCase()
      const to=String(leg?.to||'').toUpperCase()
      // From T-3h before departure: watch Russian departure airport; once airborne: watch Russian arrival airport too.
      const watchTargets=[]
      if(from&&isRuAirportCode(from)&&isInPreDepartureWindow(leg,now))watchTargets.push({code:from,isArrival:false})
      if(to&&isRuAirportCode(to)&&leg.depActual&&!leg.arrActual)watchTargets.push({code:to,isArrival:true})
      for(const {code,isArrival} of watchTargets){
        const notice=favtData.byAirport[code]
        if(!notice||!['restricted','approval','lifted'].includes(notice.state))continue
        // Restrictions that no longer apply to departures are good news only for those who were told about them.
        const kind=notice.partial?'partial':notice.state
        const relief=kind==='lifted'||(!isArrival&&kind==='partial')
        const at=Number(notice.at)||0
        const {results:chats}=await db.prepare('SELECT chat, link_enc, lang FROM notes JOIN viewers ON viewer=id WHERE stream=? AND chat IS NOT NULL').bind(s.id).all()
        if(!chats?.length)continue
        const uniqueByChat=new Map()
        for(const c of chats)if(!uniqueByChat.has(c.chat)||c.link_enc)uniqueByChat.set(c.chat,c)
        const outcomes=await Promise.allSettled([...uniqueByChat.values()].map(async c=>{
          const target=s.id+'/'+c.chat
          const last=await db.prepare('SELECT fingerprint FROM favt_sent WHERE stream=? AND airport=? AND sent_at>? ORDER BY sent_at DESC,rowid DESC').bind(target,code,now-agentDay).first()
          const [lastKind,lastAt]=String(last?.fingerprint||'').split('|')
          // The same state again, or an older post from a copy of the channel that was cached elsewhere.
          if(lastKind===kind||at&&Number(lastAt)>at||relief&&!['restricted','approval','partial'].includes(lastKind))return false
          // Three places run this check. The row is claimed before sending, so only one of them sends.
          const fp=kind+'|'+(at||String(notice.text||'').slice(0,80))
          const claim=await db.prepare('INSERT OR IGNORE INTO favt_sent(stream,airport,fingerprint,sent_at) VALUES(?,?,?,?)').bind(target,code,fp,now).run()
          if(!claim?.meta?.changes)return false
          let delivered=false
          try{
            const rawTok=await decryptLinkToken(c.link_enc,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim())
            // Closure / approval restrictions are ALWAYS LOUD (silent=false); lifting restrictions is silent (silent=true).
            delivered=await sendFn(env,c.chat,formatFavtDepartureAlert(leg.number,code,notice,c.lang,isArrival),buildAlertReplyMarkup(leg.number,[code],rawTok,PUBLIC_BASE,c.lang),relief)
          }finally{
            // Not delivered: the next check tries again.
            if(!delivered)await db.prepare('DELETE FROM favt_sent WHERE stream=? AND airport=? AND fingerprint=?').bind(target,code,fp).run()
          }
          return delivered
        }))
        sent+=outcomes.filter(o=>o.status==='fulfilled'&&o.value).length
      }
    }
  }
  return sent
}
async function notifyChats(db,owner,changes,legs,env,sendFn=telegramSend,waSendFn=whatsappSendText,now=Date.now()){
  const {results}=await db.prepare('SELECT chat, wa_phone, wa_window_until, link_enc, lang FROM notes JOIN viewers ON viewer=id WHERE stream=? AND (chat IS NOT NULL OR wa_phone IS NOT NULL)').bind(owner).all()
  if(!formatAlertText(changes,legs))return 0
  const legIdx=changes[0]?.i??0
  const leg=legs[legIdx]||legs[0]
  const landed=changes.some(e=>e.field==='arrActual'||(e.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(e.to))))
  const takeoff=changes.some(e=>e.field==='depActual'||(e.field==='status'&&/в полёте|вылетел|in flight|departed/i.test(String(e.to))))
  const airports=leg?(landed||takeoff?[leg.to]:[leg.from,leg.to]):[]
  const uniqueByChat=new Map()
  const uniqueByWa=new Map()
  for(const r of results||[]){
    if(r.chat&&(!uniqueByChat.has(r.chat)||r.link_enc))uniqueByChat.set(r.chat,r)
    if(r.wa_phone&&Number(r.wa_window_until||0)>now&&(!uniqueByWa.has(r.wa_phone)||r.link_enc))uniqueByWa.set(r.wa_phone,r)
  }
  const silent=isSilentAlert(changes)
  const linkSecret=env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim()||env.WA_VERIFY_TOKEN?.trim()
  const tasks=[]
  if(botReady(env)||sendFn!==telegramSend){
    for(const r of uniqueByChat.values()){
      tasks.push((async()=>{
        const rawTok=await decryptLinkToken(r.link_enc,linkSecret)
        const markup=leg?buildAlertReplyMarkup(leg.number,airports,rawTok,PUBLIC_BASE,r.lang):undefined
        return sendFn(env,r.chat,formatAlertText(changes,legs,r.lang),markup,silent)
      })())
    }
  }
  if(whatsappReady(env)||waSendFn!==whatsappSendText){
    for(const r of uniqueByWa.values()){
      tasks.push((async()=>{
        const rawTok=await decryptLinkToken(r.link_enc,linkSecret)
        const suffix=rawTok?'\n\n'+PUBLIC_BASE+'/track#'+rawTok:''
        return waSendFn(env,r.wa_phone,formatAlertText(changes,legs,r.lang)+suffix)
      })())
    }
  }
  const outcomes=await Promise.allSettled(tasks)
  return outcomes.filter(o=>o.status==='fulfilled'&&o.value).length
}
export function formatPre5hBriefText(leg,lang='ru',now=Date.now()){
  const activeLang=normalizeBotLang(lang)
  const t=(ru,en)=>botTr(ru,en,activeLang)
  if(!leg)return ''
  const num=displayNo(leg.number)
  const depZone=leg.zone||'UTC',arrZone=leg.destinationZone||depZone
  const depT=leg.depEstimate||leg.departure
  const arrT=leg.arrEstimate||leg.arrival
  const dateStr=depT?shortDay(depT,depZone,activeLang):''
  const times=depT&&arrT?hm(depT,depZone,activeLang)+' → '+hm(arrT,arrZone,activeLang):''
  const normStatus=leg.status?(normalizePublicStatus(leg.status)||'Статус не получен'):''
  const statusText=normStatus?t(normStatus,statusEn(normStatus)):t('По расписанию','Scheduled')
  const lines=[
    '⏰ '+t('Сводка перед вылетом','Pre-departure summary')+' · '+num+' ('+leg.from+' → '+leg.to+')',
    '📅 '+[dateStr,times,statusText].filter(Boolean).join(' · '),
  ]
  const facts=[
    leg.departureTerminal?t('Терминал вылета: ','Departure terminal: ')+leg.departureTerminal:null,
    leg.checkIn?t('Стойки: ','Check-in desks: ')+leg.checkIn:null,
    leg.gate?t('Выход: ','Gate: ')+leg.gate:null,
  ].filter(Boolean)
  if(facts.length)lines.push(facts.join(' · '))
  const acLine=[leg.model,leg.registration,youngAircraftAge(leg.age,activeLang)].filter(Boolean).join(' · ')
  if(acLine)lines.push('🛩 '+t('Борт: ','Aircraft: ')+acLine)
  const origWxLine=leg.originWeather?alertWeather(leg.originWeather,activeLang):''
  if(origWxLine)lines.push(t('Погода в ','Weather in ')+leg.from+': '+origWxLine)
  const destWxLine=leg.destinationWeather?alertWeather(leg.destinationWeather,activeLang):''
  if(destWxLine)lines.push(t('Погода в ','Weather in ')+leg.to+': '+destWxLine)
  const c=leg.concierge
  if(c&&typeof c==='object'){
    const cParts=[]
    if(c.wifi===true)cParts.push('Wi-Fi')
    if(c.meal===true)cParts.push(t('Питание на борту','Meal on board'))
    if(Number.isFinite(c.onTimePct))cParts.push(t('Вовремя: ','On time: ')+c.onTimePct+'%'+(Number.isFinite(c.avgDelayMin)&&c.avgDelayMin>=5?' (~+'+c.avgDelayMin+t(' мин',' min')+')':''))
    if(cParts.length)lines.push('✨ '+cParts.join(' · '))
    if(c.inboundNumber){
      const inDelay=Number.isFinite(c.inboundDelayMin)&&c.inboundDelayMin>=15?' · +'+c.inboundDelayMin+t(' мин',' min'):''
      lines.push('↩️ '+t('Входящий борт: ','Inbound aircraft: ')+displayNo(c.inboundNumber)+(c.inboundFrom?' ('+c.inboundFrom+')':'')+inDelay)
    }
    const tipMap={
      rain:t('Возьмите дождевик','Bring a raincoat'),
      warm_layer:t('Возьмите тёплую одежду','Pack a warm layer'),
      wind:t('Возьмите ветровку','Bring a windbreaker'),
      lighter:t('Выберите одежду полегче','Dress for warmer weather'),
    }
    const travelParts=[]
    if(c.arrivalTip&&tipMap[c.arrivalTip])travelParts.push('🧳 '+tipMap[c.arrivalTip])
    if(Number.isFinite(c.tzShiftMin)&&Math.abs(c.tzShiftMin)>=180){
      const sign=c.tzShiftMin<0?'−':'+',abs=Math.abs(c.tzShiftMin)
      travelParts.push('🕒 '+t('Разница во времени: ','Time difference: ')+sign+Math.floor(abs/60)+':'+String(abs%60).padStart(2,'0'))
    }
    if(travelParts.length)lines.push(travelParts.join(' · '))
  }
  const updatedAt=Number(leg.updated)||0
  if(updatedAt>0&&now-updatedAt>1800000){
    const updStr=shortDay(updatedAt,depZone,activeLang)+' '+hm(updatedAt,depZone,activeLang)
    lines.push('ℹ️ '+t('Сохранённые данные на ','Saved data as of ')+updStr+t(' (обновление недоступно — сверьте с табло аэропорта).',' (live refresh unavailable — check the airport board).'))
  }
  lines.push(t('Слежу за рейсом — закреплённая карточка обновляется сама, напишу при важных изменениях.','Tracking your flight — the pinned card updates automatically, I will message you on important changes.'))
  return lines.join('\n')
}
export async function sendPre5hBriefIfDue(db,owner,legs,env,now=Date.now(),sendFn=telegramSend){
  if(!db||!owner||!Array.isArray(legs)||!legs.length)return 0
  if(!botReady(env)&&sendFn===telegramSend)return 0
  await viewerSchema(db)
  await db.prepare('CREATE TABLE IF NOT EXISTS pre5_sent_chat(stream TEXT,leg_idx INTEGER,chat TEXT,status TEXT,updated_at INTEGER,attempts INTEGER DEFAULT 0,PRIMARY KEY(stream,leg_idx,chat))').run()
  let totalSent=0
  for(let i=0;i<legs.length;i++){
    const leg=legs[i]
    if(!isInPre5hBriefWindow(leg,now))continue
    const existing=await db.prepare('SELECT 1 FROM pre5_sent WHERE stream=? AND leg_idx=?').bind(owner,i).first()
    if(existing)continue
    const {results}=await db.prepare('SELECT chat, link_enc, lang FROM notes JOIN viewers ON viewer=id WHERE stream=? AND chat IS NOT NULL').bind(owner).all()
    if(!results?.length)continue
    const uniqueByChat=new Map()
    for(const r of results)if(!uniqueByChat.has(r.chat)||r.link_enc)uniqueByChat.set(r.chat,r)
    let allDelivered=true
    const RETRY_BACKOFF_MS=60000
    const PENDING_LEASE_MS=5*60000
    for(const r of uniqueByChat.values()){
      const chatId=String(r.chat)
      // Single atomic claim per (stream, leg_idx, chat) prevents concurrent cron runs from sending duplicate T-5h briefs.
      const claim=await db.prepare(
        'INSERT INTO pre5_sent_chat(stream,leg_idx,chat,status,updated_at,attempts) VALUES(?,?,?,\'pending\',?,1) '+
        'ON CONFLICT(stream,leg_idx,chat) DO UPDATE SET status=\'pending\',updated_at=excluded.updated_at,attempts=pre5_sent_chat.attempts+1 '+
        'WHERE (pre5_sent_chat.status=\'failed\' AND pre5_sent_chat.attempts<3 AND ?-pre5_sent_chat.updated_at>=?) '+
        'OR (pre5_sent_chat.status=\'pending\' AND ?-pre5_sent_chat.updated_at>=?)'
      ).bind(owner,i,chatId,now,now,RETRY_BACKOFF_MS,now,PENDING_LEASE_MS).run()
      const claimed=Number(claim?.meta?.changes??claim?.changes??0)>0
      if(!claimed){
        const cur=await db.prepare('SELECT status FROM pre5_sent_chat WHERE stream=? AND leg_idx=? AND chat=?').bind(owner,i,chatId).first()
        if(cur?.status!=='sent')allDelivered=false
        continue
      }
      let ok=false
      try{
        const rawTok=await decryptLinkToken(r.link_enc,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim())
        const markup=buildAlertReplyMarkup(leg.number,[leg.from,leg.to],rawTok,PUBLIC_BASE,r.lang)
        ok=Boolean(await sendFn(env,r.chat,formatPre5hBriefText(leg,r.lang,now),markup,true))
      }catch{ok=false}
      await db.prepare('UPDATE pre5_sent_chat SET status=?,updated_at=? WHERE stream=? AND leg_idx=? AND chat=?')
        .bind(ok?'sent':'failed',now,owner,i,chatId).run()
      if(ok)totalSent++
      else allDelivered=false
    }
    if(allDelivered){
      await db.prepare('INSERT OR IGNORE INTO pre5_sent(stream,leg_idx,sent_at) VALUES (?,?,?)').bind(owner,i,now).run()
    }
  }
  return totalSent
}
function localDateIso(ms,zone){
  try{return new Intl.DateTimeFormat('en-CA',{timeZone:zone||'UTC',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date(ms))}
  catch{return new Date(ms).toISOString().slice(0,10)}
}
export function autoPollIntervalForLeg(leg,now=Date.now(),cancelPolls=0){
  if(!leg||leg.arrActual)return null
  const depStart=preDepWindowStart(leg)
  if(!leg.depActual){
    if(!depStart||now<depStart-(AUTO_POLL_DAY_BEFORE_MS-PRE_DEP_WINDOW_MS))return null
    if(criticalStatus(leg.status)==='cancelled'){
      const depRef=Number(leg.depEstimate)||Number(leg.departure)||0
      if(!depRef||now>=depRef)return null
      if(Number(cancelPolls)>=AUTO_POLL_CANCELLED_MAX_RECHECKS)return null
      return now<depStart?AUTO_POLL_DAY_MS:AUTO_POLL_CANCELLED_MS
    }
    if(now<depStart)return AUTO_POLL_DAY_MS
    const depRef=Number(leg.depEstimate)||Number(leg.departure)||0
    const toDep=depRef-now
    // Hard safety cutoff: don't poll pre-departure forever if abandoned > 6h past planned departure
    if(toDep<-6*3600000)return null
    return toDep<=3600000?AUTO_POLL_FINAL_MS:AUTO_POLL_EARLY_MS
  }
  // Airborne: 0 requests during cruise; only poll near real ETA (honoring departure delays) to capture the single arrival alert.
  const eta=expectedArrival(leg)
  if(!eta)return null
  if(now<eta-AUTO_POLL_LANDING_LEAD_MS)return null
  if(now>eta+AUTO_POLL_LANDING_TAIL_MS)return null
  return criticalStatus(leg.status)==='diverted'?AUTO_POLL_DIVERTED_MS:AUTO_POLL_LANDING_MS
}
function mergeOagIntoLegWithConflict(oldLeg,hit,now){
  const next={...oldLeg,updated:now}
  const hitCrit=criticalStatus(hit.status)
  const hitUnknown=!hit.status||/^статус не/i.test(String(hit.status))
  const normOldStatus=normalizePublicStatus(oldLeg.status)||oldLeg.status||''
  const normHitStatus=normalizePublicStatus(hit.status)||hit.status||''
  const oldConfirmedRank=Math.max(
    flightStageRank(normOldStatus),
    oldLeg.arrActual?7:-1,
    oldLeg.depActual?4:-1,
    oldLeg.airborne===true?5:-1,
  )
  const hitRank=flightStageRank(normHitStatus)
  const hitEffectiveRank=Math.max(hitRank,hit.arr?.actual?7:-1,hit.dep?.actual?4:-1)
  const oldDep=Number(oldLeg.depEstimate)||Number(oldLeg.departure)||0
  const newDep=Number(hit.dep?.time)||0
  const pushedLater=Boolean(oldDep&&newDep&&newDep-oldDep>=20*60000)
  const allowedReschedule=oldConfirmedRank>=1&&oldConfirmedRank<=3&&(normHitStatus==='По расписанию'||normHitStatus==='Ожидается'||normHitStatus==='Задержан')&&pushedLater
  const blockRegress=!hitUnknown&&(
    (oldConfirmedRank>=7&&hitEffectiveRank<7)||
    (!hitCrit&&!allowedReschedule&&oldConfirmedRank>=1&&hitEffectiveRank>=0&&hitEffectiveRank<oldConfirmedRank)
  )
  if(blockRegress){
    // Keep all confirmed times and airport assignments untouched when rejecting a regressive/conflicting status.
    if(!next.registration&&hit.registration)next.registration=hit.registration
    if(!next.model&&hit.model)next.model=hit.model
    return {leg:publicFlight(next,now),conflict:true}
  }
  const allowDivert=hitCrit==='diverted'&&oldConfirmedRank<7
  if(hit.dep?.actual)next.depActual=hit.dep.time
  else if(hit.dep?.time&&!oldLeg.depActual){
    const oldDelayed=Boolean(oldLeg.depEstimate&&oldLeg.departure&&oldLeg.depEstimate>oldLeg.departure)
    const keepOldDelay=oldDelayed&&hitUnknown&&hit.dep.time<=oldLeg.departure
    if(!keepOldDelay)next.depEstimate=hit.dep.time
  }
  if(allowDivert){
    delete next.arrActual;delete next.arrEstimate;delete next.arrivalTerminal;delete next.baggage
  }else if(hit.arr?.actual){
    next.arrActual=hit.arr.time
  }else if(hit.arr?.time&&!oldLeg.arrActual){
    next.arrEstimate=hit.arr.time
  }
  if(!hitUnknown&&(hitCrit||allowedReschedule||hitRank>=oldConfirmedRank||oldConfirmedRank<1))next.status=hit.status
  if(next.arrActual&&flightStageRank(normalizePublicStatus(next.status)||next.status||'')<7&&!criticalStatus(next.status))next.status='Прибыл'
  else if(next.depActual&&flightStageRank(normalizePublicStatus(next.status)||next.status||'')<4&&!criticalStatus(next.status))next.status='В полёте'
  if(hit.gate)next.gate=hit.gate
  if(hit.checkIn)next.checkIn=hit.checkIn
  if(hit.departureTerminal)next.departureTerminal=hit.departureTerminal
  if(!allowDivert){
    if(hit.terminal)next.arrivalTerminal=hit.terminal
    if(hit.baggage)next.baggage=hit.baggage
  }
  if(hit.registration)next.registration=hit.registration
  if(hit.model)next.model=hit.model
  return {leg:publicFlight(next,now),conflict:false}
}
function mergeOagIntoLeg(oldLeg,hit,now){
  return mergeOagIntoLegWithConflict(oldLeg,hit,now).leg
}
export function formatLiveCardText(cardOrLegs,lang='ru',now=Date.now(),includeStop=true){
  const activeLang=normalizeBotLang(lang)
  const t=(ru,en)=>botTr(ru,en,activeLang)
  const legs=Array.isArray(cardOrLegs)?cardOrLegs:(cardOrLegs?[cardOrLegs,...(Array.isArray(cardOrLegs.legs)?cardOrLegs.legs:[])]:[])
  if(!legs.length)return t('Уведомления о рейсе включены. Отключить все — /stop','Flight notifications are on. To turn them all off, send /stop')
  const first=legs[0]
  const headNum=legs.map(l=>displayNo(l.number)).join(' → ')
  const headRoute=first.from+' → '+legs.at(-1).to
  const lines=['📌 '+headNum+' · '+headRoute]
  for(const leg of legs){
    const depZone=leg.zone||'UTC',arrZone=leg.destinationZone||depZone
    const depT=leg.depActual||leg.depEstimate||leg.departure
    const arrT=leg.arrActual||leg.arrEstimate||leg.arrival
    const dateStr=depT?shortDay(depT,depZone,activeLang):''
    const times=depT&&arrT?hm(depT,depZone,activeLang)+' → '+hm(arrT,arrZone,activeLang):''
    const delayMin=leg.depEstimate&&leg.departure?Math.round((leg.depEstimate-leg.departure)/60000):0
    const delayTag=delayMin>=15?' (+'+delayMin+t(' мин)',' min)'):''
    const normStatus=leg.status?(normalizePublicStatus(leg.status)||'Статус не получен'):''
  const statusText=normStatus?t(normStatus,statusEn(normStatus)):t('По расписанию','Scheduled')
    const crit=criticalStatus(leg.status)
    const icon=crit==='cancelled'?'❌':crit==='diverted'?'⚠️':leg.arrActual?'🛬':leg.depActual?'🛫':/посадка|boarding/i.test(String(leg.status||''))?'🟢':delayMin>=15?'🟡':'✈️'
    const legPrefix=legs.length>1?displayNo(leg.number)+' ('+leg.from+' → '+leg.to+') · ':''
    lines.push(icon+' '+legPrefix+[dateStr,times+delayTag,statusText].filter(Boolean).join(' · '))
    if(leg.depActual&&!leg.arrActual&&arrT>leg.depActual){
      const frac=Math.max(0,Math.min(1,(now-leg.depActual)/(arrT-leg.depActual)))
      const filled=Math.round(frac*10)
      lines.push('✈️ '+'▓'.repeat(filled)+'░'.repeat(10-filled)+' '+Math.round(frac*100)+'%')
    }
    const facts=[
      leg.departureTerminal?t('Терминал вылета: ','Departure terminal: ')+leg.departureTerminal:null,
      leg.checkIn?t('Стойки: ','Check-in desks: ')+leg.checkIn:null,
      leg.gate?t('Выход: ','Gate: ')+leg.gate:null,
      leg.arrivalTerminal?t('Терминал прилёта: ','Arrival terminal: ')+leg.arrivalTerminal:null,
      leg.baggage?t('Багаж: ','Baggage belt: ')+leg.baggage:null,
    ].filter(Boolean)
    if(facts.length)lines.push(facts.join(' · '))
    const acLine=[leg.model,leg.registration,youngAircraftAge(leg.age,activeLang)].filter(Boolean).join(' · ')
    if(acLine)lines.push('🛩 '+acLine)
    const liveWx=leg.destinationWeather?alertWeather(leg.destinationWeather,activeLang):''
    if(liveWx)lines.push(t('Погода в ','Weather in ')+leg.to+': '+liveWx)
  }
  const updZone=first.zone||'UTC'
  lines.push('🔄 '+t('Обновлено ','Updated ')+hm(now,updZone,activeLang)+(includeStop?' · /stop':''))
  return lines.join('\n')
}
export function buildInlineFlightResults(query,subscribedRows,lang='ru',publicBase=PUBLIC_BASE,now=Date.now()){
  const activeLang=normalizeBotLang(lang)
  const t=(ru,en)=>botTr(ru,en,activeLang)
  const q=String(query||'').trim().toUpperCase().replace(/\s+/g,' ')
  const qCompact=q.replace(/\s+/g,'').replace(/^([A-Z]{2,3}|[A-Z]\d|\d[A-Z])0+(?=\d)/,'$1')
  const out=[]
  const seen=new Set()
  for(const row of (subscribedRows||[])){
    const card=row?.card
    if(!card||!card.number||!card.from||!card.to)continue
    const legs=[card,...(Array.isArray(card.legs)?card.legs:[])]
    const headNum=legs.map(l=>displayNo(l.number)).join(' → ')
    const route=legs[0].from+' → '+legs.at(-1).to
    const hay=(headNum+' '+route+' '+legs.map(l=>displayNo(l.number)+l.from+l.to).join(' ')).toUpperCase()
    if(qCompact&&!hay.includes(qCompact)&&!q.split(' ').every(tok=>tok&&hay.includes(tok)))continue
    const id='sub_'+String(row.viewer||out.length).slice(0,48)
    if(seen.has(id))continue
    seen.add(id)
    const first=legs[0]
    const normFirst=first.status?(normalizePublicStatus(first.status)||'Статус не получен'):''
    const statusText=normFirst?t(normFirst,statusEn(normFirst)):t('По расписанию','Scheduled')
    const depZone=first.zone||'UTC'
    const depT=first.depActual||first.depEstimate||first.departure
    const desc=[depT?shortDay(depT,depZone,activeLang)+' '+hm(depT,depZone,activeLang):'',statusText,first.gate?t('Выход: ','Gate: ')+first.gate:''].filter(Boolean).join(' · ')
    const msgText=formatLiveCardText(legs,activeLang,now,false)
    const markup=buildAlertReplyMarkup(first.number,[first.from,first.to],row.rawTok||null,publicBase,activeLang)
    const article={
      type:'article',
      id,
      title:'✈️ '+headNum+' · '+route,
      description:desc,
      input_message_content:{message_text:msgText},
    }
    if(markup)article.reply_markup=markup
    out.push(article)
    if(out.length>=10)break
  }
  if(!out.length){
    const numMatch=/^([A-Z]{2,3}|[A-Z]\d|\d[A-Z])0*(\d{1,4}[A-Z]?)$/.exec(qCompact)
    const label=numMatch?numMatch[1]+numMatch[2]:''
    out.push({
      type:'article',
      id:label?'lookup_'+label:'open_skyobs',
      title:label?'✈️ '+label+' · SkyObs':'✈️ SkyObs',
      description:label?t('Открыть поиск рейса в SkyObs','Open flight lookup in SkyObs'):t('Открыть SkyObs','Open SkyObs'),
      input_message_content:{message_text:(label?'✈️ '+label+'\n':'')+publicBase},
      reply_markup:{inline_keyboard:[[{text:t('Открыть SkyObs','Open SkyObs'),url:publicBase}]]},
    })
  }
  return out
}
async function updateLiveCards(db,owner,legs,env,now=Date.now(),editFn=telegramEdit){
  const {results}=await db.prepare('SELECT chat, link_enc, lang, live_msg_id FROM notes JOIN viewers ON viewer=id WHERE stream=? AND chat IS NOT NULL AND live_msg_id IS NOT NULL').bind(owner).all()
  if(!results?.length)return 0
  const leg=legs[0]
  const airports=leg?[leg.from,leg.to]:[]
  const uniqueByChat=new Map()
  for(const r of results)if(!uniqueByChat.has(r.chat)||r.live_msg_id)uniqueByChat.set(r.chat,r)
  const outcomes=await Promise.allSettled([...uniqueByChat.values()].map(async r=>{
    const rawTok=await decryptLinkToken(r.link_enc,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim())
    const markup=leg?buildAlertReplyMarkup(leg.number,airports,rawTok,PUBLIC_BASE,r.lang):undefined
    return editFn(env,r.chat,r.live_msg_id,formatLiveCardText(legs,r.lang,now),markup)
  }))
  return outcomes.filter(o=>o.status==='fulfilled'&&o.value).length
}
export function shouldPollVariFlightBoarding(leg,vfPolls=0,now=Date.now()){
  if(!leg||leg.depActual||leg.arrActual||criticalStatus(leg.status))return false
  if(/посадка|boarding|gate closed/i.test(String(leg.status||'')))return false
  if(Number(vfPolls)>=VF_BOARDING_MAX_POLLS)return false
  const depRef=Number(leg.depEstimate)||Number(leg.departure)||0
  if(!depRef)return false
  const toDep=depRef-now
  return toDep>=VF_BOARDING_MIN_MS&&toDep<=VF_BOARDING_MAX_MS
}
export function shouldPollVariFlightBaggage(leg,vfPolls=0,now=Date.now(),cap=VF_AUTO_LEG_CAP){
  if(!leg||!leg.arrActual||leg.baggage||criticalStatus(leg.status))return false
  if(Number(vfPolls)>=cap)return false
  const elapsed=now-Number(leg.arrActual)
  return elapsed>=0&&elapsed<=VF_BAGGAGE_WINDOW_MS
}
export function shouldPollVariFlightAutonomous(leg,vfPolls=0,now=Date.now(),cap=VF_AUTO_LEG_CAP,cancelPolls=0){
  if(!leg||Number(vfPolls)>=cap)return false
  if(shouldPollVariFlightBaggage(leg,vfPolls,now,cap))return true
  return autoPollIntervalForLeg(leg,now,cancelPolls)!==null
}
export async function runAutoPoll(db,env,now=Date.now(),fetcher=fetch,sendFn=telegramSend){
  const key=env?.OAG_KEY?.trim()
  const vfMcpKey=env?.VARIFLIGHT_MCP_KEY?.trim()
  const vfKey=vfMcpKey||env?.VARIFLIGHT_KEY?.trim()
  const vfProv=vfMcpKey||/^(?:Bearer\s+)?(?:vf_usr_|sk-user-)/i.test(vfKey||'')?'variflight_mcp':'variflight'
  const canSendBrief=botReady(env)||sendFn!==telegramSend
  if(!db||(!key&&!vfKey&&!canSendBrief))return {ok:false,reason:'unconfigured',polled:0,notified:0}
  await viewerSchema(db)
  const day=new Date(now).toISOString().slice(0,10)
  const monthKey='m:'+day.slice(0,7)
  const parseCap=(raw,fallback,min,max)=>{
    if(raw===undefined||raw===null||String(raw).trim()==='')return fallback
    const n=Number(raw)
    return Number.isFinite(n)?Math.max(min,Math.min(max,Math.floor(n))):fallback
  }
  const maxPerTick=parseCap(env?.AUTO_POLL_MAX_PER_TICK,5,1,20)
  const dailyCap=parseCap(env?.AUTO_POLL_DAILY_CAP,120,0,2000)
  const monthlyCap=parseCap(env?.AUTO_POLL_MONTHLY_CAP,3000,0,50000)
  const vfLegCap=parseCap(env?.AUTO_POLL_VF_LEG_CAP,VF_AUTO_LEG_CAP,0,30)
  const quotaRow=await db.prepare('SELECT count FROM auto_poll_quota WHERE day=?').bind(day).first()
  const monthRow=await db.prepare('SELECT count FROM auto_poll_quota WHERE day=?').bind(monthKey).first()
  let usedToday=Number(quotaRow?.count||0)
  let usedMonth=Number(monthRow?.count||0)
  const quotaReason=dailyCap<=0||usedToday>=dailyCap?'daily_cap':monthlyCap<=0||usedMonth>=monthlyCap?'monthly_cap':null
  const canPollProviders=Boolean((key||vfKey)&&!quotaReason)
  // Only active streams with at least one reachable subscriber (Telegram chat or active non-expired WhatsApp 24h window).
  const {results:streams}=await db.prepare('SELECT DISTINCT s.id, s.card, s.revision, s.expires, coalesce(s.boarding_boost,0) boarding_boost FROM streams s JOIN viewers v ON v.stream=s.id JOIN notes n ON n.viewer=v.id WHERE s.expires>? AND (n.chat IS NOT NULL OR (n.wa_phone IS NOT NULL AND coalesce(n.wa_window_until,0)>?))').bind(now,now).all()
  let polled=0,notified=0,updated=0,vfPolled=0
  // Reserve each upstream attempt atomically against both daily and monthly worker quotas.
  async function reserve(){
    if(polled>=maxPerTick||usedToday>=dailyCap||usedMonth>=monthlyCap)return false
    const mRow=await db.prepare('INSERT INTO auto_poll_quota(day,count) VALUES(?,1) ON CONFLICT(day) DO UPDATE SET count=count+1 WHERE count<? RETURNING count').bind(monthKey,monthlyCap).first()
    if(!mRow){usedMonth=monthlyCap;return false}
    const row=await db.prepare('INSERT INTO auto_poll_quota(day,count) VALUES(?,1) ON CONFLICT(day) DO UPDATE SET count=count+1 WHERE count<? RETURNING count').bind(day,dailyCap).first()
    if(!row){
      await db.prepare('UPDATE auto_poll_quota SET count=max(0,count-1) WHERE day=?').bind(monthKey).run()
      usedToday=dailyCap
      return false
    }
    polled++
    usedToday=row.count
    usedMonth=mRow.count
    return true
  }
  for(const s of streams||[]){
    // Respect explicit auto-alerts toggle for OAG, VariFlight, and autonomous T-5h briefs.
    const boostOn=Number(s.boarding_boost)===1
    if(!boostOn)continue
    let card
    try{card=JSON.parse(s.card)}catch{continue}
    const history=Array.isArray(card.history)?card.history:[]
    const base={...card};delete base.history;delete base.legs
    const oldLegs=[base,...(Array.isArray(card.legs)?card.legs:[])]
    const nextLegs=oldLegs.map(l=>({...l}))
    let dirty=false
    const allChanges=[]
    const allTgChanges=[]
    if(canPollProviders&&polled<maxPerTick&&usedToday<dailyCap&&usedMonth<monthlyCap){
      for(let i=0;i<oldLegs.length;i++){
        if(polled>=maxPerTick||usedToday>=dailyCap||usedMonth>=monthlyCap)break
        const leg=oldLegs[i]
        const wasCancelled=criticalStatus(leg.status)==='cancelled'
        const meta=await db.prepare('SELECT last_poll,last_err,polls,coalesce(vf_polls,0) vf_polls,coalesce(cancel_polls,0) cancel_polls FROM auto_poll WHERE stream=? AND leg_idx=?').bind(s.id,i).first()
        const lastPoll=Number(meta?.last_poll||0)
        const lastErr=Number(meta?.last_err||0)
        const vfCount=Number(meta?.vf_polls||0)
        const cancelCount=Number(meta?.cancel_polls||0)
        const baseInterval=autoPollIntervalForLeg(leg,now,cancelCount)
        const baggageMode=!baseInterval&&vfLegCap>0&&Boolean(vfKey)&&shouldPollVariFlightBaggage(leg,0,now,vfLegCap)
        const interval=baseInterval||(baggageMode?VF_BAGGAGE_INTERVAL_MS:null)
        if(!interval)continue
        // Early checks never use up the requests that flights about to depart or land need.
        if(interval===AUTO_POLL_DAY_MS&&usedToday>=dailyCap/2)continue
        if(lastPoll&&now-lastPoll<interval)continue
        if(lastErr&&now-lastErr<AUTO_POLL_ERR_BACKOFF_MS)continue
        const dateIso=localDateIso(Number(leg.departure)||now,leg.zone)
        let currentLeg=leg
        let legDirty=false
        let oagMatched=false
        let oagChecked=false
        let oagConflict=false
        let providerAttempted=false
        if(key&&baseInterval){
          const q=oagQuery({number:leg.number,date:dateIso,from:leg.from,to:leg.to})
          if(q&&await reserve()){
            providerAttempted=true
            oagChecked=true
            let res,raw
            try{
              res=await fetcher('https://api.oag.com/flight-instances/?'+q,{method:'GET',redirect:'error',headers:{'Subscription-Key':key},signal:AbortSignal.timeout(12000)})
              if(res.ok)raw=await res.json()
            }catch{res=null}
            if(!res?.ok||!Array.isArray(raw?.data)){
              await db.prepare('INSERT INTO auto_poll(stream,leg_idx,last_poll,last_err,polls) VALUES(?,?,?,?,1) ON CONFLICT(stream,leg_idx) DO UPDATE SET last_err=excluded.last_err').bind(s.id,i,lastPoll,now).run()
            }else{
              await db.prepare('INSERT INTO auto_poll(stream,leg_idx,last_poll,last_err,polls) VALUES(?,?,?,0,1) ON CONFLICT(stream,leg_idx) DO UPDATE SET last_poll=excluded.last_poll,last_err=0,polls=polls+1').bind(s.id,i,now).run()
              const rows=parseFlights(raw,{number:leg.number,date:dateIso,from:leg.from,to:leg.to},now)
              const hit=rows.filter(r=>r.from===leg.from&&r.to===leg.to&&Math.abs(r.departure-leg.departure)<12*3600000)
                .sort((a,b)=>Math.abs(a.departure-leg.departure)-Math.abs(b.departure-leg.departure))[0]
              if(hit){
                oagMatched=true
                try{
                  const resMerge=mergeOagIntoLegWithConflict(currentLeg,hit,now)
                  oagConflict=resMerge.conflict
                  currentLeg=resMerge.leg;nextLegs[i]=resMerge.leg;legDirty=true
                }catch{}
              }
            }
          }
        }
        // Subscriber-only autonomous VariFlight MCP:
        // - When OAG is absent, failed, or returned no matching leg: full lifecycle within vfLegCap (never double-spend on a cancelled flight already checked via OAG).
        // - When OAG matched: targeted boarding boost (T-75..T-15m, capped by min(3, vfLegCap)), +35m baggage belt fill,
        //   or 1 bounded cross-check when OAG tried to regress an already confirmed flight stage.
        const boardingCap=Math.min(VF_BOARDING_MAX_POLLS,vfLegCap)
        const vfAutonomous=vfLegCap>0&&Boolean(vfKey)&&(!key||(!oagMatched&&!(wasCancelled&&oagChecked)))&&shouldPollVariFlightAutonomous(currentLeg,vfCount,now,vfLegCap,cancelCount)
        const vfSupplement=vfLegCap>0&&Boolean(vfKey)&&oagMatched&&(oagConflict||(boardingCap>0&&shouldPollVariFlightBoarding(currentLeg,vfCount,now)&&vfCount<boardingCap)||shouldPollVariFlightBaggage(currentLeg,vfCount,now,vfLegCap))
        if(vfAutonomous||vfSupplement){
          const activeCap=vfAutonomous||baggageMode||oagConflict?vfLegCap:boardingCap
          let attempts=vfCount
          let vfFailed=false
          const countedFetch=async(url,init)=>{
            if(JSON.parse(init.body).method==='tools/call'){
              if(attempts>=activeCap||!await reserve())return new Response(null,{status:429})
              const row=await db.prepare('INSERT INTO auto_poll(stream,leg_idx,last_poll,last_err,polls,vf_polls) VALUES(?,?,?,0,1,1) ON CONFLICT(stream,leg_idx) DO UPDATE SET last_poll=excluded.last_poll,last_err=0,vf_polls=coalesce(vf_polls,0)+1 WHERE coalesce(vf_polls,0)<? RETURNING vf_polls').bind(s.id,i,now,activeCap).first()
              if(!row)return new Response(null,{status:429})
              attempts=row.vf_polls
              vfPolled++
              providerAttempted=true
            }
            const resp=await fetcher(url,init)
            if(!resp?.ok)vfFailed=true
            return resp
          }
          try{
            const vfRes=await personalRequest(vfProv,{number:leg.number,date:dateIso,from:leg.from,to:leg.to},vfKey,countedFetch)
            if(vfRes?.error)vfFailed=true
            const rows=Array.isArray(vfRes?.data?.rows)?vfRes.data.rows:[]
            const hit=rows.filter(r=>r.from===leg.from&&r.to===leg.to&&Math.abs(r.departure-leg.departure)<12*3600000)
              .sort((a,b)=>Math.abs(a.departure-leg.departure)-Math.abs(b.departure-leg.departure))[0]
            if(hit){
              const merged=mergeOagIntoLeg(currentLeg,hit,now)
              currentLeg=merged;nextLegs[i]=merged;legDirty=true
            }
          }catch{vfFailed=true}
          if(vfFailed&&!oagMatched){
            await db.prepare('INSERT INTO auto_poll(stream,leg_idx,last_poll,last_err,polls) VALUES(?,?,?,?,1) ON CONFLICT(stream,leg_idx) DO UPDATE SET last_err=excluded.last_err').bind(s.id,i,lastPoll,now).run()
          }
        }
        if(providerAttempted){
          const stillCancelled=criticalStatus(currentLeg.status)==='cancelled'
          if(wasCancelled&&stillCancelled){
            await db.prepare('INSERT INTO auto_poll(stream,leg_idx,last_poll,last_err,polls,cancel_polls) VALUES(?,?,?,0,1,1) ON CONFLICT(stream,leg_idx) DO UPDATE SET cancel_polls=coalesce(cancel_polls,0)+1').bind(s.id,i,now).run()
          }else if(!stillCancelled&&cancelCount>0){
            await db.prepare('UPDATE auto_poll SET cancel_polls=0 WHERE stream=? AND leg_idx=?').bind(s.id,i).run()
          }
        }
        if(legDirty){
          dirty=true
          const baseCh=legChanges(i,leg,nextLegs[i],history,now)
          allChanges.push(...baseCh)
          allTgChanges.push(...baseCh,...telegramExtraChanges(i,leg,nextLegs[i],history,now))
        }
      }
    }
    // Always evaluate the T-5h pre-departure brief from saved data independently of external provider quotas.
    if(canSendBrief){
      notified+=await sendPre5hBriefIfDue(db,s.id,dirty?nextLegs:oldLegs,env,now,sendFn).catch(()=>0)
    }
    if(!dirty)continue
    const nextCard={...nextLegs[0]}
    if(nextLegs.length>1)nextCard.legs=nextLegs.slice(1)
    nextCard.history=[...allChanges,...history].slice(0,40)
    const last=nextLegs.at(-1)
    const nextExpires=linkExpiry(last,now)
    const upd=await db.prepare('UPDATE streams SET card=?,revision=revision+1,published=?,expires=? WHERE id=? AND revision=?').bind(JSON.stringify(nextCard),now,nextExpires,s.id,s.revision).run()
    if(!upd?.meta?.changes)continue
    updated++
    const tgChanges=filterChangesForTelegram(allTgChanges,oldLegs,nextLegs,history,now)
    if(botReady(env)||whatsappReady(env)||sendFn!==telegramSend){
      if(tgChanges.length)notified+=await notifyChats(db,s.id,tgChanges,nextLegs,env,sendFn,whatsappSendText,now).catch(()=>0)
      if(botReady(env))await updateLiveCards(db,s.id,nextLegs,env,now).catch(()=>{})
    }
  }
  return {ok:true,...(quotaReason?{reason:quotaReason}:{}),polled,vfPolled,updated,notified,usedToday,dailyCap}
}
/** Telegram may leave the code out. Maps user language_code to one of the 10 supported SkyObs languages. */
function botLanguage(code){
  return normalizeBotLang(code)
}
export function formatSubscriptionSummary(card,lang='ru'){
  const activeLang=normalizeBotLang(lang)
  const nonRu=activeLang!=='ru'
  const t=(ru,en)=>botTr(ru,en,activeLang)
  const legs=card?[card,...(Array.isArray(card.legs)?card.legs:[])]:[]
  if(!legs.length)return t('Уведомления о рейсе включены. Отключить все — /stop','Flight notifications are on. To turn them all off, send /stop')
  const first=legs[0]
  const headNum=legs.map(l=>displayNo(l.number)).join(' → ')
  const headRoute=first.from+' → '+legs.at(-1).to
  const lines=['🔔 '+t('Уведомления включены','Notifications enabled')+' · '+headNum+' ('+headRoute+')']
  for(const leg of legs){
    const depZone=leg.zone||'UTC',arrZone=leg.destinationZone||depZone
    const depT=leg.depActual||leg.depEstimate||leg.departure
    const arrT=leg.arrActual||leg.arrEstimate||leg.arrival
    const dateStr=depT?shortDay(depT,depZone,activeLang):''
    const times=depT&&arrT?hm(depT,depZone,activeLang)+' → '+hm(arrT,arrZone,activeLang):''
    const normStatus=leg.status?(normalizePublicStatus(leg.status)||'Статус не получен'):''
  const statusText=normStatus?t(normStatus,statusEn(normStatus)):t('По расписанию','Scheduled')
    const legPrefix=legs.length>1?displayNo(leg.number)+' ('+leg.from+' → '+leg.to+') · ':''
    lines.push('📅 '+legPrefix+[dateStr,times,statusText].filter(Boolean).join(' · '))
    const facts=[
      leg.departureTerminal?t('Терминал вылета: ','Departure terminal: ')+leg.departureTerminal:null,
      leg.checkIn?t('Стойки: ','Check-in desks: ')+leg.checkIn:null,
      leg.gate?t('Выход: ','Gate: ')+leg.gate:null,
      leg.arrivalTerminal?t('Терминал прилёта: ','Arrival terminal: ')+leg.arrivalTerminal:null,
      leg.baggage?t('Багаж: ','Baggage belt: ')+leg.baggage:null,
    ].filter(Boolean)
    if(facts.length)lines.push(facts.join(' · '))
    const acLine=[leg.model,leg.registration,youngAircraftAge(leg.age,activeLang)].filter(Boolean).join(' · ')
    if(acLine)lines.push('🛩 '+acLine)
    const liveWx=leg.destinationWeather?alertWeather(leg.destinationWeather,activeLang):''
    if(liveWx)lines.push(t('Погода в ','Weather in ')+leg.to+': '+liveWx)
  }
  lines.push(t('Отключить все уведомления — /stop','To turn off all notifications, send /stop'))
  return lines.join('\n')
}
export async function clientBot(request,env){
  if(!botReady(env)||request.method!=='POST'||request.headers.get('X-Telegram-Bot-Api-Secret-Token')!==env.HOOK_SECRET.trim())return new Response(null,{status:403})
  if(!env.AGENT_DB)return new Response(null,{status:503})
  let payload
  try{payload=await request.json()}catch{return new Response('ok')}
  const iq=payload?.inline_query
  if(iq?.id&&iq.from?.id){
    const uid=String(iq.from.id),db=env.AGENT_DB,now=Date.now()
    await viewerSchema(db)
    const {results:rows}=await db.prepare('SELECT notes.viewer, notes.lang, notes.link_enc, streams.card FROM notes JOIN viewers ON notes.viewer=viewers.id JOIN streams ON viewers.stream=streams.id WHERE notes.chat=? AND streams.expires>? ORDER BY streams.expires ASC LIMIT 10').bind(uid,now).all()
    const subRows=[]
    let userLang=botLanguage(iq.from.language_code)
    for(const r of (rows||[])){
      if(r.lang)userLang=normalizeBotLang(r.lang)
      let card=null
      try{card=r.card?JSON.parse(r.card):null}catch{}
      if(!card)continue
      const rawTok=await decryptLinkToken(r.link_enc,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim())
      subRows.push({viewer:r.viewer,card,rawTok})
    }
    const items=buildInlineFlightResults(iq.query,subRows,userLang,PUBLIC_BASE,now)
    await telegramAnswerInline(env,iq.id,items)
    return new Response('ok')
  }
  const m=payload?.message
  if(m?.chat?.type==='private'&&m.from?.id===m.chat.id){
    const id=String(m.chat.id),db=env.AGENT_DB,text=typeof m.text==='string'?m.text.trim():''
    await viewerSchema(db)
    // The subscription remembers the language of the tracking page. Without one, Telegram's own language decides.
    const stored=(await db.prepare('SELECT lang FROM notes WHERE chat=? AND lang IS NOT NULL ORDER BY rowid DESC LIMIT 1').bind(id).first())?.lang
    const activeLang=normalizeBotLang(stored||botLanguage(m.from.language_code))
    const t=(ru,en)=>botTr(ru,en,activeLang)
    if(text==='/stop'){
      await db.prepare('UPDATE notes SET chat=NULL,link_enc=NULL,live_msg_id=NULL WHERE chat=?').bind(id).run()
      await telegramSend(env,id,t('Подписки на рейсы отключены.','Flight notifications are off.'))
    }else if(text==='/start'||text==='/help'){
      await telegramSend(env,id,activeLang==='ru'
        ?'✈️ SkyObs — трекер рейсов, посадочных талонов и статистики полётов\n\n'+
        '• Статус, выходы, стойки, терминалы и багаж\n'+
        '• Позиция борта, погода и минимальное время пересадки\n'+
        '• Уникальная статистика по CSV из myFR24 / Flightradar24\n'+
        '• Личные API-ключи (инструкции внутри приложения), без рекламы и подписок\n\n'+
        'Чтобы включить уведомления по рейсу, откройте ссылку отслеживания SkyObs и нажмите «Включить уведомления Telegram».\n\n'+
        'Сайт: https://skyobs.fly\n'+
        'Поддержка: support@skyobs.fly\n'+
        'Отключить все уведомления — /stop'
        :'✈️ SkyObs — flight tracker, boarding pass wallet & flight stats\n\n'+
        '• Status, gates, check-in desks, terminals and baggage\n'+
        '• Aircraft position, airport weather and minimum connection times\n'+
        '• Personal stats from myFR24 / Flightradar24 CSV import\n'+
        '• Personal API keys (guides inside the app), no ads or subscriptions\n\n'+
        'To turn on notifications for a flight, open its SkyObs tracking link and press “Enable Telegram alerts”.\n\n'+
        'Web: https://skyobs.fly\n'+
        'Support: support@skyobs.fly\n'+
        'To turn off all notifications, send /stop')
    }else{
      const ticket=/^\/start ([a-f0-9]{32})$/.exec(text)
      if(ticket){
        const now=Date.now()
        const hash=await agentDigest(ticket[1])
        const noteRow=await db.prepare('SELECT notes.viewer, notes.ticket_lang, notes.link_enc, streams.card FROM notes JOIN viewers ON notes.viewer=viewers.id JOIN streams ON viewers.stream=streams.id WHERE notes.ticket=?').bind(hash).first()
        const subLang=noteRow?.ticket_lang||activeLang
        const say=(ru,en)=>botTr(ru,en,subLang)
        const result=await db.prepare('UPDATE notes SET chat=?,ticket=NULL,lang=ticket_lang WHERE ticket=? AND untilMs>? AND viewer IN (SELECT viewers.id FROM viewers JOIN streams ON stream=streams.id WHERE expires>?) AND (chat IS NULL OR chat=?)').bind(id,hash,now,now,id).run()
        if(result.meta.changes){
          let card=null
          try{card=noteRow?.card?JSON.parse(noteRow.card):null}catch{}
          const rawTok=await decryptLinkToken(noteRow?.link_enc,env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim())
          const markup=card?buildAlertReplyMarkup(card.number,[card.from,card.to],rawTok,PUBLIC_BASE,subLang):undefined
          const sent=await telegramSendWithId(env,id,formatSubscriptionSummary(card,subLang),markup)
          if(sent.messageId&&noteRow?.viewer){
            await db.prepare('UPDATE notes SET live_msg_id=? WHERE viewer=?').bind(sent.messageId,noteRow.viewer).run().catch(()=>{})
            await telegramPin(env,id,sent.messageId).catch(()=>{})
          }
        }else{
          await telegramSend(env,id,say('Ссылка недействительна или подписка уже занята.','The link is not valid or the subscription is already taken.'))
        }
      }
    }
  }
  return new Response('ok')
}
/** Meta WhatsApp Business Cloud API webhook (GET verify + POST START/STOP subscription inside free 24h window). */
export async function whatsappBot(request,env,fetcher=fetch,now=Date.now()){
  if(!whatsappReady(env))return new Response(null,{status:503})
  if(request.method==='GET'){
    const u=new URL(request.url)
    if(u.searchParams.get('hub.mode')==='subscribe'&&u.searchParams.get('hub.verify_token')===env.WA_VERIFY_TOKEN.trim()){
      return new Response(u.searchParams.get('hub.challenge')||'',{status:200,headers:{'Content-Type':'text/plain'}})
    }
    return new Response(null,{status:403})
  }
  if(request.method!=='POST')return new Response(null,{status:405})
  if(!env.AGENT_DB)return new Response(null,{status:503})
  let payload
  try{payload=await request.json()}catch{return new Response('ok')}
  const db=env.AGENT_DB
  await viewerSchema(db)
  const linkSecret=env.LINK_KEY?.trim()||env.HOOK_SECRET?.trim()||env.WA_VERIFY_TOKEN.trim()
  for(const entry of (payload?.entry||[])){
    for(const change of (entry?.changes||[])){
      for(const msg of (change?.value?.messages||[])){
        const phone=String(msg?.from||'').replace(/\D/g,'')
        const body=String(msg?.text?.body||'').trim()
        if(!/^[1-9]\d{6,14}$/.test(phone)||!body)continue
        const stored=(await db.prepare('SELECT lang FROM notes WHERE wa_phone=? AND lang IS NOT NULL ORDER BY rowid DESC LIMIT 1').bind(phone).first())?.lang
        const activeLang=normalizeBotLang(stored||'en')
        const t=(ru,en)=>botTr(ru,en,activeLang)
        if(/^(?:\/?stop|стоп)$/i.test(body)){
          await db.prepare('UPDATE notes SET wa_phone=NULL,wa_window_until=NULL WHERE wa_phone=?').bind(phone).run()
          await whatsappSendText(env,phone,t('Подписки на рейсы отключены.','Flight notifications are off.'),fetcher)
          continue
        }
        const ticket=/^\/?start\s+([a-f0-9]{32})$/i.exec(body)
        if(ticket){
          const hash=await agentDigest(ticket[1].toLowerCase())
          const noteRow=await db.prepare('SELECT notes.viewer, notes.ticket_lang, notes.link_enc, streams.card FROM notes JOIN viewers ON notes.viewer=viewers.id JOIN streams ON viewers.stream=streams.id WHERE notes.ticket=?').bind(hash).first()
          const subLang=noteRow?.ticket_lang||activeLang
          const say=(ru,en)=>botTr(ru,en,subLang)
          const windowUntil=now+agentDay
          const result=await db.prepare('UPDATE notes SET wa_phone=?,wa_window_until=?,ticket=NULL,lang=ticket_lang WHERE ticket=? AND untilMs>? AND viewer IN (SELECT viewers.id FROM viewers JOIN streams ON stream=streams.id WHERE expires>?) AND (wa_phone IS NULL OR wa_phone=?)').bind(phone,windowUntil,hash,now,now,phone).run()
          if(result?.meta?.changes){
            let card=null
            try{card=noteRow?.card?JSON.parse(noteRow.card):null}catch{}
            const rawTok=await decryptLinkToken(noteRow?.link_enc,linkSecret)
            const linkLine=rawTok?'\n\n'+PUBLIC_BASE+'/track#'+rawTok:''
            const summary=formatSubscriptionSummary(card,subLang).replace(/\/stop/g,'STOP')+linkLine
            await whatsappSendText(env,phone,summary,fetcher)
          }else{
            await whatsappSendText(env,phone,say('Ссылка недействительна или подписка уже занята.','The link is not valid or the subscription is already taken.'),fetcher)
          }
        }
      }
    }
  }
  return new Response('ok')
}
