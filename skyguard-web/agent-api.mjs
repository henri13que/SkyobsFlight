// Only the Pages worker imports this file. No airline API calls here.
import {formatCountryTip,formatCountryShortTip,isRuAirportCode} from './country-info.mjs'
const agentDay=86400000
export async function agentDigest(value){
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value))
  return Array.from(new Uint8Array(bytes),v=>v.toString(16).padStart(2,'0')).join('')
}
export function publicFlight(raw,now){
  if(!raw||!/^([A-Z0-9]{2,3})\d{1,5}[A-Z]?$/.test(raw.number)||!(/^[A-Z]{3,4}$/.test(raw.from)&&/^[A-Z]{3,4}$/.test(raw.to))||raw.from===raw.to)throw Error()
  const out={}
  for(const key of ['number','from','to','status','gate','checkIn','departureTerminal','arrivalTerminal','baggage','registration','model','age','airline','operatingCarrier','originWeather','destinationWeather','zone','destinationZone']){
    const v=raw[key]
    if(typeof v==='string'&&v.trim())out[key]=v.trim().slice(0,80)
  }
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
  if(out.registration&&/^https:\/\/(?:cdn\.planespotters\.net|t\.planespotters\.net|airport-data\.com|thumb\.wikimedia\.org|upload\.wikimedia\.org)\/[A-Za-z0-9._/%(),:-]+$/i.test(raw.photo)&&/^https:\/\/(?:www\.planespotters\.net|airport-data\.com|commons\.wikimedia\.org)\/[A-Za-z0-9._/%(),:-]+$/i.test(raw.photoPage)&&typeof raw.credit==='string'&&raw.credit.trim()){
    out.photo=raw.photo;out.photoPage=raw.photoPage;out.credit=raw.credit.trim().slice(0,90)
    if(typeof raw.license==='string'&&raw.license.trim())out.license=raw.license.trim().slice(0,40)
  }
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
  if(!x||!['read','create','publish','add','revoke','inspect','edit','subscribe'].includes(x.op))return reply(400)
  if(x.op!=='publish'&&!valid(x.token))return reply(400)
  const token=x.token&&await agentDigest(x.token)
  const sql=(query,...args)=>db.prepare(query).bind(...args)
  try{
    if(x.op==='read'||x.op==='subscribe'){
      await viewerSchema(db)
      const row=await sql('SELECT card,revision,expires,signature,published,message,contact,coalesce(edited,0) edited FROM viewers JOIN streams ON viewers.stream=streams.id LEFT JOIN notes ON viewers.id=notes.viewer WHERE viewers.id=? AND expires>?',token,now).first()
      if(!row)return reply(410)
      if(x.op==='subscribe'){
        if(!botReady(env))return reply(503)
        const ticket=crypto.randomUUID().replaceAll('-','')
        const linkEnc=await encryptLinkToken(x.token,env.HOOK_SECRET.trim())
        await sql('INSERT INTO notes(viewer,ticket,untilMs,link_enc) VALUES(?,?,?,?) ON CONFLICT(viewer) DO UPDATE SET ticket=excluded.ticket,untilMs=excluded.untilMs,link_enc=excluded.link_enc',token,await agentDigest(ticket),now+300000,linkEnc).run()
        return reply(200,{url:'https://t.me/'+env.BOT_USERNAME.trim()+'?start='+ticket,command:'/start '+ticket})
      }
      if(x.open===true)await sql('INSERT INTO notes(viewer,opens) VALUES(?,1) ON CONFLICT(viewer) DO UPDATE SET opens=opens+1',token).run()
      if(x.revision===row.revision&&(x.edited||0)===row.edited)return reply(200,{same:true,expires:row.expires})
      return reply(200,{...row,telegram:botReady(env),card:JSON.parse(row.card)})
    }
    if(!valid(x.owner))return reply(403)
    const owner=await agentDigest(x.owner)
    if(x.op==='create'){
      if(typeof x.code!=='string'||!env.AGENT_HASH||await agentDigest(x.code)!==env.AGENT_HASH)return reply(403)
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
      return reply(200,await sql('SELECT message,contact,opens,edited FROM notes WHERE viewer=?',token).first()||{message:'',contact:'',opens:0,edited:0})
    }
    if(x.op==='revoke'){
      let subscriber=null
      if(botReady(env)){
        await viewerSchema(db)
        subscriber=await sql('SELECT chat FROM notes JOIN viewers ON viewer=id WHERE viewers.id=? AND stream=? AND chat IS NOT NULL',token,owner).first()
      }
      const [removed]=await db.batch([sql('DELETE FROM viewers WHERE id=? AND stream=?',token,owner),
        sql('DELETE FROM streams WHERE id=? AND NOT EXISTS (SELECT 1 FROM viewers WHERE stream=?)',owner,owner)])
      if(removed?.meta?.changes&&subscriber?.chat){
        const send=telegramSend(env,subscriber.chat,'Ссылка на отслеживание рейса отозвана. Уведомления остановлены.').catch(()=>false)
        if(env.wait)env.wait(send);else await send
      }
      return reply(200,{ok:true})
    }
    if(x.op==='add'){
      await sql('INSERT OR IGNORE INTO viewers VALUES (?,?)',token,owner).run()
      return reply(200,{expires:current.expires,revision:current.revision})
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
    const expires=Math.min(current?.expires??now+31*agentDay,(last.arrActual||last.arrEstimate||last.arrival)+agentDay)
    if(expires<=now)return reply(410)
    if(x.op==='create'){
      if(current)return reply(409)
      const name=typeof x.signature==='string'?x.signature.trim().slice(0,48):''
      await db.batch([sql('DELETE FROM streams WHERE expires<=?',now),
        sql('INSERT INTO streams VALUES (?,?,?,?,1,?,?)',owner,identity,name,JSON.stringify(card),expires,now),
        sql('INSERT INTO viewers VALUES (?,?)',token,owner)])
      return reply(200,{expires,revision:1,published:now})
    }
    const previous=JSON.parse(current.card)
    const history=previous.history||[]
    delete previous.history
    const old=[previous,...(previous.legs||[])]
    // A retry after a lost response is safe only for the exact same normalized payload.
    if(current.identity===identity&&x.revision===current.revision-1&&JSON.stringify(previous)===JSON.stringify(card))
      return reply(200,{revision:current.revision,expires:current.expires,published:current.published})
    if(current.identity!==identity||current.revision!==x.revision|| legs.some((leg,i)=>(old[i]?.updated||0)>(leg.updated||0)))return reply(409,{revision:current.revision})
    const changes=[]
    legs.forEach((leg,i)=>{
      for(const field of ['gate','status','depEstimate','arrEstimate','depActual','arrActual','departureTerminal','arrivalTerminal','baggage']){
        const before=old[i]?.[field]??history.find(e=>e.i===i&&e.field===field)?.to
        if((field==='depActual'||field==='arrActual'||field==='baggage')&&!before&&leg[field])changes.push({i,field,from:null,to:leg[field],at:now})
        else if(before&&leg[field]&&before!==leg[field])changes.push({i,field,from:before,to:leg[field],at:now})
      }
    })
    card.history=[...changes,...history].slice(0,40)
    const result=await sql('UPDATE streams SET card=?,revision=revision+1,published=?,expires=? WHERE id=? AND revision=?',JSON.stringify(card),now,expires,owner,current.revision).run()
    if(!result.meta.changes)return reply(409)
    if(changes.length&&botReady(env)){
      const send=notifyChats(db,owner,changes,legs,env).catch(()=>{})
      if(env.wait)env.wait(send);else await send
    }
    return reply(200,{revision:current.revision+1,expires,published:now})
  }catch{return reply(503)}
}

const readyStores=new WeakSet()
async function viewerSchema(db){
  if(readyStores.has(db))return
  await db.batch([
    db.prepare('CREATE TABLE IF NOT EXISTS streams(id TEXT PRIMARY KEY,identity TEXT,signature TEXT,card TEXT,revision INTEGER,expires INTEGER,published INTEGER)'),
    db.prepare('CREATE TABLE IF NOT EXISTS viewers(id TEXT PRIMARY KEY,stream TEXT REFERENCES streams(id) ON DELETE CASCADE)'),
    db.prepare('CREATE INDEX IF NOT EXISTS by_stream ON viewers(stream)'),
    db.prepare('CREATE INDEX IF NOT EXISTS expiry ON streams(expires)'),
    db.prepare("CREATE TABLE IF NOT EXISTS notes(viewer TEXT PRIMARY KEY REFERENCES viewers(id) ON DELETE CASCADE,message TEXT DEFAULT '',contact TEXT DEFAULT '',edited INTEGER DEFAULT 0,opens INTEGER DEFAULT 0,ticket TEXT,untilMs INTEGER,chat TEXT,link_enc TEXT)"),
    db.prepare('CREATE TABLE IF NOT EXISTS favt_sent(stream TEXT,airport TEXT,fingerprint TEXT,sent_at INTEGER,PRIMARY KEY(stream,airport,fingerprint))')])
  // Upgrade existing D1 databases created before link_enc existed.
  await Promise.resolve().then(()=>db.prepare('ALTER TABLE notes ADD COLUMN link_enc TEXT').run()).catch(()=>{})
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
const PUBLIC_BASE='https://skyobs.pages.dev'
export function buildAlertReplyMarkup(flightNumber,airports,viewerToken,baseUrl=PUBLIC_BASE){
  const rows=[]
  const num=displayNo(flightNumber)
  if(viewerToken&&/^[a-f0-9]{64}$/.test(viewerToken)){
    rows.push([{text:'✈️ Открыть рейс '+num,url:baseUrl+'/track#'+viewerToken}])
  }
  const apBtns=[]
  const seen=new Set()
  for(const code of airports||[]){
    const c=String(code||'').trim().toUpperCase()
    if(!/^[A-Z]{3}$/.test(c)||seen.has(c))continue
    seen.add(c)
    apBtns.push({text:'ⓘ Аэропорт '+c,url:baseUrl+'/track#airport='+c})
  }
  if(apBtns.length)rows.push(apBtns.slice(0,2))
  return rows.length?{inline_keyboard:rows}:undefined
}
function botReady(env){
  return !!(env.BOT_TOKEN?.trim()&&env.HOOK_SECRET?.trim()&&/^[A-Za-z0-9_]{5,32}$/.test(env.BOT_USERNAME?.trim()||''))
}
async function telegramSend(env,id,text,replyMarkup){
  const payload={chat_id:id,text}
  if(replyMarkup)payload.reply_markup=replyMarkup
  const res=await fetch('https://api.telegram.org/bot'+env.BOT_TOKEN.trim()+'/sendMessage',{method:'POST',redirect:'manual',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)})
  if(res.type==='opaqueredirect'||res.status>=300&&res.status<400)return false
  return res.ok
}
function displayNo(n){
  return String(n||'').replace(/\s/g,'').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/,'$1')
}
function hm(ms,zone){
  return new Intl.DateTimeFormat('ru-RU',{timeZone:zone||'UTC',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}).format(ms)
}
function dayKey(ms,zone){
  return new Intl.DateTimeFormat('sv-SE',{timeZone:zone||'UTC',year:'numeric',month:'2-digit',day:'2-digit'}).format(ms)
}
function shortDay(ms,zone){
  return new Intl.DateTimeFormat('ru-RU',{timeZone:zone||'UTC',day:'numeric',month:'short'}).format(ms)
}
function durRu(ms){
  const m=Math.max(1,Math.round(Math.abs(ms)/60000))
  const h=Math.floor(m/60),min=m%60
  return [h?h+' ч':'',min||!h?min+' мин':''].filter(Boolean).join(' ')
}
function formatAlertText(changes,legs){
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
    const fmtTime=(ms,z)=>hm(ms,z)+(dayKey(ms,z)!==baseDay?' ('+shortDay(ms,z)+')':'')
    const depT=leg.depActual||leg.depEstimate||leg.departure
    const arrT=leg.arrActual||leg.arrEstimate||leg.arrival
    const landedEvent=items.find(e=>e.field==='arrActual')||items.find(e=>e.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(e.to)))
    const takeoffEvent=items.find(e=>e.field==='depActual')||items.find(e=>e.field==='status'&&/в полёте|вылетел|in flight|departed/i.test(String(e.to)))
    const lines=[]
    let headerShown=false
    if(landedEvent){
      const arrAt=leg.arrActual||arrT
      const extras=[leg.arrivalTerminal?'терм. '+leg.arrivalTerminal:null,leg.baggage?'багаж '+leg.baggage:null].filter(Boolean).join(' · ')
      lines.push('🛬 '+num+' прибыл в '+fmtTime(arrAt,arrZone)+(extras?' · '+extras:''))
      if(leg.destinationWeather)lines.push('Погода в '+leg.to+': '+leg.destinationWeather)
      const tip=formatCountryShortTip(leg.to)
      if(tip)lines.push(tip)
      headerShown=true
    }else if(takeoffEvent){
      const depAt=leg.depActual||depT
      const durText=arrT>depAt?' · в пути ~'+durRu(arrT-depAt):''
      const etaText=arrT>depAt?' · прилёт около '+fmtTime(arrT,arrZone):''
      lines.push('🛫 '+num+' вылетел в '+fmtTime(depAt,depZone)+durText+etaText)
      if(leg.destinationWeather)lines.push('Погода в '+leg.to+': '+leg.destinationWeather)
      const tip=formatCountryTip(leg.to)
      if(tip)lines.push(tip)
      headerShown=true
    }
    const wxHazard=raw=>raw&&/дожд|снег|туман|гроз|град|метел|ливень|шторм|rain|snow|fog|storm|thunder/i.test(String(raw))
    for(const e of items){
      if(e.field==='arrActual'||e.field==='depActual')continue
      if(e.field==='status'&&(landedEvent||takeoffEvent))continue
      if(e.field==='arrEstimate'&&landedEvent)continue
      if(e.field==='baggage'&&landedEvent&&e.to===leg.baggage)continue
      if(e.field==='gate')lines.push('Выход: '+e.from+' → '+e.to)
      else if(e.field==='departureTerminal')lines.push('Терминал вылета: '+e.from+' → '+e.to)
      else if(e.field==='arrivalTerminal')lines.push('Терминал прилёта: '+e.from+' → '+e.to)
      else if(e.field==='baggage')lines.push(e.from?'Багаж: '+e.from+' → '+e.to:'Багаж: лента '+e.to)
      else if(e.field==='status')lines.push('Статус: '+e.from+' → '+e.to)
      else if(e.field==='depEstimate'){
        const d=Math.round((e.to-e.from)/60000)
        lines.push('Вылет: '+fmtTime(e.from,depZone)+' → '+fmtTime(e.to,depZone)+(d?' ('+(d>0?'+':'')+d+' мин)':''))
      }else if(e.field==='arrEstimate'){
        const d=Math.round((e.to-e.from)/60000)
        lines.push('Прилёт расч.: '+fmtTime(e.from,arrZone)+' → '+fmtTime(e.to,arrZone)+(d?' ('+(d>0?'+':'')+d+' мин)':''))
      }
    }
    if(!landedEvent&&!takeoffEvent&&wxHazard(leg.originWeather)){
      lines.push('Погода в '+leg.from+': '+leg.originWeather)
    }
    if(lines.length){
      blocks.push(headerShown?lines.join('\n'):'✈️ '+num+'\n'+lines.join('\n'))
    }
  }
  return blocks.join('\n\n')
}
export function formatFavtDepartureAlert(flightNumber,airport,notice){
  const num=displayNo(flightNumber)
  const code=String(airport||'').toUpperCase()
  const excerpt=String(notice?.text||'').trim().slice(0,220)
  const head=notice?.state==='lifted'
    ?'✅ Росавиация · '+code+': ограничения сняты, аэропорт возобновляет работу'
    :'⚠️ Росавиация · '+code+': введены ограничения на приём и выпуск ВС'
  return [head,'Рейс вылета: '+num,excerpt].filter(Boolean).join('\n')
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
      const from=String(leg?.from||'').toUpperCase()
      // Only departure airports in Russia trigger Rosaviatsia alerts; arrival is not relevant.
      if(!from||!isRuAirportCode(from))continue
      if(leg.depActual||leg.arrActual)continue
      const notice=favtData.byAirport[from]
      if(!notice||(notice.state!=='restricted'&&notice.state!=='lifted'))continue
      const fp=notice.state+'|'+String(notice.text||'').slice(0,80)
      const dup=await db.prepare('SELECT 1 ok FROM favt_sent WHERE stream=? AND airport=? AND fingerprint=?').bind(s.id,from,fp).first()
      if(dup)continue
      const {results:chats}=await db.prepare('SELECT chat, link_enc FROM notes JOIN viewers ON viewer=id WHERE stream=? AND chat IS NOT NULL').bind(s.id).all()
      if(!chats?.length)continue
      const msg=formatFavtDepartureAlert(leg.number,from,notice)
      const uniqueByChat=new Map()
      for(const c of chats)if(!uniqueByChat.has(c.chat)||c.link_enc)uniqueByChat.set(c.chat,c)
      const outcomes=await Promise.allSettled([...uniqueByChat.values()].map(async c=>{
        const rawTok=await decryptLinkToken(c.link_enc,env.HOOK_SECRET?.trim())
        const markup=buildAlertReplyMarkup(leg.number,[from],rawTok)
        return sendFn(env,c.chat,msg,markup)
      }))
      const delivered=outcomes.filter(o=>o.status==='fulfilled'&&o.value).length
      if(delivered>0){
        await db.prepare('INSERT OR IGNORE INTO favt_sent(stream,airport,fingerprint,sent_at) VALUES(?,?,?,?)').bind(s.id,from,fp,now).run()
        sent+=delivered
      }
    }
  }
  return sent
}
async function notifyChats(db,owner,changes,legs,env){
  const {results}=await db.prepare('SELECT chat, link_enc FROM notes JOIN viewers ON viewer=id WHERE stream=? AND chat IS NOT NULL').bind(owner).all()
  const text=formatAlertText(changes,legs)
  if(!text)return 0
  const legIdx=changes[0]?.i??0
  const leg=legs[legIdx]||legs[0]
  const landed=changes.some(e=>e.field==='arrActual'||(e.field==='status'&&/прибыл|приземлился|arrived|landed/i.test(String(e.to))))
  const takeoff=changes.some(e=>e.field==='depActual'||(e.field==='status'&&/в полёте|вылетел|in flight|departed/i.test(String(e.to))))
  const airports=leg?(landed||takeoff?[leg.to]:[leg.from,leg.to]):[]
  const uniqueByChat=new Map()
  for(const r of results||[])if(!uniqueByChat.has(r.chat)||r.link_enc)uniqueByChat.set(r.chat,r)
  const outcomes=await Promise.allSettled([...uniqueByChat.values()].map(async r=>{
    const rawTok=await decryptLinkToken(r.link_enc,env.HOOK_SECRET?.trim())
    const markup=leg?buildAlertReplyMarkup(leg.number,airports,rawTok):undefined
    return telegramSend(env,r.chat,text,markup)
  }))
  return outcomes.filter(o=>o.status==='fulfilled'&&o.value).length
}
export async function clientBot(request,env){
  if(!botReady(env)||request.method!=='POST'||request.headers.get('X-Telegram-Bot-Api-Secret-Token')!==env.HOOK_SECRET.trim())return new Response(null,{status:403})
  if(!env.AGENT_DB)return new Response(null,{status:503})
  let payload
  try{payload=await request.json()}catch{return new Response('ok')}
  const m=payload?.message
  if(m?.chat?.type==='private'&&m.from?.id===m.chat.id){
    const id=String(m.chat.id),db=env.AGENT_DB,text=typeof m.text==='string'?m.text.trim():''
    await viewerSchema(db)
    if(text==='/stop'){
      await db.prepare('UPDATE notes SET chat=NULL,link_enc=NULL WHERE chat=?').bind(id).run()
      await telegramSend(env,id,'Подписки на рейсы отключены.')
    }else if(text==='/start'||text==='/help'){
      await telegramSend(env,id,
        '✈️ SkyObs — личный трекер рейсов и пересадок\n\n'+
        '• Статус, выходы, стойки, терминалы и багаж\n'+
        '• Живая позиция борта (Ту-204), телеметрия и отсчёт до прилёта\n'+
        '• Погода в аэропортах и прогноз на 5 дней\n'+
        '• Пересадки (MCT), история полётов и статистика\n'+
        '• Уведомления об изменениях и фактической посадке\n\n'+
        'Чтобы включить уведомления по рейсу, откройте ссылку отслеживания SkyObs и нажмите «Включить уведомления Telegram» (если код не отправился автоматически — вставьте /start <код>).\n\n'+
        'Открыть веб-приложение — кнопка «Открыть SkyObs» внизу экрана.\n'+
        'Отключить все уведомления — /stop')
    }else{
      const ticket=/^\/start ([a-f0-9]{32})$/.exec(text)
      if(ticket){
        const now=Date.now()
        const result=await db.prepare('UPDATE notes SET chat=?,ticket=NULL WHERE ticket=? AND untilMs>? AND viewer IN (SELECT viewers.id FROM viewers JOIN streams ON stream=streams.id WHERE expires>?) AND (chat IS NULL OR chat=?)').bind(id,await agentDigest(ticket[1]),now,now,id).run()
        await telegramSend(env,id,result.meta.changes?'Уведомления о рейсе включены. Отключить все — /stop':'Ссылка недействительна или подписка уже занята.')
      }
    }
  }
  return new Response('ok')
}
