// This file is bundled with the two pure modules by pages.py. No account secrets.
import {personalRequest,personalVersion,siteVersion,endpointNames} from './personal-api.mjs'

import {agentGateway,clientBot,whatsappBot,checkAndNotifyFavtDepartures,runAutoPoll} from './agent-api.mjs'
import {fetchFavtFeed} from './favt.mjs'
import {decodeMetarWx} from './terms.mjs'
const apiPrefix='/api/v1/'
function apiReply(payload){
  return new Response(JSON.stringify({version:personalVersion,...payload}),{
    status:payload.status,headers:{
      'content-type':'application/json; charset=utf-8','cache-control':'private, no-store, max-age=0',
      'x-content-type-options':'nosniff','referrer-policy':'no-referrer',
      'content-security-policy':"default-src 'none'; frame-ancestors 'none'"
    }
  })
}
export async function gateway(request,fetcher=fetch){
  const url=new URL(request.url)
  const deny=(status,error)=>apiReply({status,error})
  if(!url.pathname.startsWith(apiPrefix))return deny(400,'path')
  const mode=url.pathname.slice(apiPrefix.length)
  if(url.search&&!['metar','adsb-live','ac-thumb'].includes(mode))return deny(400,'path')
  if(mode==='health'&&request.method==='GET')return apiReply({status:200,version:siteVersion,protocol:personalVersion,personal:true,providers:endpointNames})
  if(mode==='favt'){
    if(request.method!=='GET')return deny(405,'method')
    const sfs=request.headers.get('sec-fetch-site')
    if(sfs&&sfs!=='same-origin'&&sfs!=='none')return deny(403,'origin')
    try{return apiReply({status:200,...await fetchFavtFeed(fetcher)})}
    catch{return deny(502,'gateway')}
  }
  if(mode==='metar'){
    if(request.method!=='GET')return deny(405,'method')
    const sfs=request.headers.get('sec-fetch-site')
    if(sfs&&sfs!=='same-origin'&&sfs!=='none')return deny(403,'origin')
    const icao=(url.searchParams.get('icao')||'').trim().toUpperCase()
    if(!/^[A-Z0-9]{4}$/.test(icao))return deny(400,'icao')
    try{
      const r=await fetcher(`https://aviationweather.gov/api/data/metar?ids=${icao}&format=json`,{headers:{Accept:'application/json'},signal:AbortSignal.timeout(8000)})
      if(!r.ok)return deny(502,'metar')
      const arr=await r.json().catch(()=>[])
      const item=Array.isArray(arr)?arr[0]:null
      return apiReply({status:200,metar:item?{icao,rawOb:String(item.rawOb||'').slice(0,220),temp:item.temp??null,wspd:item.wspd??null,wgst:item.wgst??null,wdir:item.wdir??null,fltCat:item.fltCat||null,wxString:item.wxString||null,wx:decodeMetarWx(item.wxString)}:null})
    }catch{return deny(502,'metar')}
  }
  if(mode==='adsb-live'){
    if(request.method!=='GET')return deny(405,'method')
    const sfs=request.headers.get('sec-fetch-site')
    if(sfs&&sfs!=='same-origin'&&sfs!=='none')return deny(403,'origin')
    const kind=(url.searchParams.get('kind')||'').trim().toLowerCase()
    const rawQ=(url.searchParams.get('q')||'').trim()
    const q=kind==='hex'?rawQ.toLowerCase():rawQ.toUpperCase()
    const ok=(kind==='hex'&&/^[0-9a-f]{6}$/.test(q))||(kind==='callsign'&&/^[A-Z0-9]{2,8}$/.test(q))||(kind==='reg'&&/^[A-Z0-9-]{2,10}$/.test(q))
    if(!ok)return deny(400,'adsb')
    const upstreams=[
      ['adsb.fi',`https://opendata.adsb.fi/api/v2/${kind}/${encodeURIComponent(q)}`],
      ['adsb.lol',`https://api.adsb.lol/v2/${kind}/${encodeURIComponent(q)}`],
    ]
    for(const [source,target] of upstreams){
      try{
        const r=await fetcher(target,{headers:{Accept:'application/json'},signal:AbortSignal.timeout(7000)})
        if(!r.ok)continue
        const data=await r.json().catch(()=>null)
        const ac=Array.isArray(data?.ac)?data.ac:(Array.isArray(data?.aircraft)?data.aircraft:[])
        if(ac.length||source==='adsb.lol')return apiReply({status:200,source,ac})
      }catch{}
    }
    return apiReply({status:200,source:'adsb.fi',ac:[]})
  }
  if(mode==='ac-thumb'){
    if(request.method!=='GET')return deny(405,'method')
    const sfs=request.headers.get('sec-fetch-site')
    if(sfs&&sfs!=='same-origin'&&sfs!=='none')return deny(403,'origin')
    const hex=(url.searchParams.get('hex')||'').trim().toLowerCase()
    if(!/^[0-9a-f]{6}$/.test(hex))return deny(400,'hex')
    try{
      const r=await fetcher(`https://airport-data.com/api/ac_thumb.json?m=${hex}&n=1`,{headers:{Accept:'application/json'},signal:AbortSignal.timeout(7000)})
      if(!r.ok)return deny(502,'thumb')
      const data=await r.json().catch(()=>null)
      const item=data?.data?.[0]
      const valid=item?.image?.startsWith('https://airport-data.com/images/aircraft/thumbnails/')&&item?.link?.startsWith('https://airport-data.com/aircraft/photo/')
      return apiReply({status:200,data:valid?[{image:item.image,link:item.link,photographer:item.photographer||''}]:[]})
    }catch{return deny(502,'thumb')}
  }
  if(!endpointNames.includes(mode))return deny(404,'endpoint')
  if(request.method!=='POST')return deny(405,'method')
  const h=request.headers
  if(h.get('origin')!==url.origin||(h.has('sec-fetch-site')&&h.get('sec-fetch-site')!=='same-origin'))return deny(403,'origin')
  if(!/^application\/json(?:\s*;|$)/i.test(h.get('content-type')||''))return deny(415,'json')
  if(h.has('content-encoding')||Number(h.get('content-length'))>768)return deny(413,'size')
  const auth=h.get('authorization')||''
  const match=/^Bearer ([^\s]+)$/.exec(auth)
  if(auth&&!match)return deny(400,'credential')
  let args
  try{
    const reader=request.body?.getReader()
    if(!reader)return deny(400,'input')
    let size=0,text=''
    const decoder=new TextDecoder()
    for(;;){
      const {done,value}=await reader.read()
      if(done)break
      size+=value.byteLength
      if(size>768){await reader.cancel();return deny(413,'size')}
      text+=decoder.decode(value,{stream:true})
    }
    args=JSON.parse(text+decoder.decode())
  }catch{return deny(400,'input')}
  try{return apiReply(await personalRequest(mode,args,match?.[1]||'',fetcher))}
  catch{return deny(502,'gateway')}
}
export default {
  async fetch(request,env,ctx){
    const p=new URL(request.url).pathname
    if(p==='/api/v1/client-bot')return clientBot(request,env)
    if(p==='/api/v1/whatsapp')return whatsappBot(request,env)
    if(p==='/api/v1/auto-poll'&&request.method==='POST'){
      const secret=env?.HOOK_SECRET?.trim()
      if(!secret||request.headers.get('X-SkyObs-Cron-Secret')!==secret)return apiReply({status:403,error:'forbidden'})
      if(!env?.AGENT_DB)return apiReply({status:503,error:'storage'})
      const [favt,poll]=await Promise.all([
        fetchFavtFeed(fetch).then(data=>data.ok?checkAndNotifyFavtDepartures(env.AGENT_DB,env,data):0).catch(()=>0),
        runAutoPoll(env.AGENT_DB,env).catch(()=>({ok:false,reason:'error',polled:0,notified:0})),
      ])
      return apiReply({status:200,favtNotified:favt,autoPoll:poll})
    }
    if(p==='/api/v1/favt'&&request.method==='GET'){
      const data=await fetchFavtFeed(fetch)
      if(data.ok&&env.AGENT_DB){
        const task=checkAndNotifyFavtDepartures(env.AGENT_DB,env,data).catch(()=>{})
        if(ctx?.waitUntil)ctx.waitUntil(task);else await task
      }
      return apiReply({status:200,...data})
    }
    if(p==='/api/v1/agent'){
      const resp=await agentGateway(request,{...env,wait:ctx?x=>ctx.waitUntil(x):null,AGENT_DB:env.AGENT_DB,AGENT_HASH:env.AGENT_HASH?.trim()||''})
      if(request.method==='POST'&&env.AGENT_DB){
        const task=fetchFavtFeed(fetch).then(data=>data.ok?checkAndNotifyFavtDepartures(env.AGENT_DB,env,data):0).catch(()=>{})
        if(ctx?.waitUntil)ctx.waitUntil(task)
      }
      return resp
    }
    if(p.startsWith(apiPrefix))return gateway(request)
    return env.ASSETS.fetch(request)
  },
  async scheduled(_event,env,ctx){
    if(!env?.AGENT_DB)return
    const task=Promise.all([
      fetchFavtFeed(fetch).then(data=>data.ok?checkAndNotifyFavtDepartures(env.AGENT_DB,env,data):0).catch(()=>0),
      runAutoPoll(env.AGENT_DB,env).catch(()=>null),
    ])
    if(ctx?.waitUntil)ctx.waitUntil(task);else await task
  }
}
