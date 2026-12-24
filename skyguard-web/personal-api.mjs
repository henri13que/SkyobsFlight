// Same request contract in the browser, the local Node stand and the Pages Worker.
// Never accept hostnames, arbitrary headers, forwarding URLs or raw provider responses.
import {canonical,parseFlights,oagQuery} from './normalize.mjs'

// Keep the personal request protocol compatible with already-open 0.7.5 sessions.
export const siteVersion='1.0.2'
export const personalVersion='0.7.5'
export const endpointNames=Object.freeze(['oag','rapid','yandex','sky','adsb','variflight'])
const iata=/^[A-Z]{3}$/
const dayOK=s=>typeof s==='string'&&/^\d{4}-\d\d-\d\d$/.test(s)&&Number.isFinite(Date.parse(s))&&new Date(s).toISOString().slice(0,10)===s
const short=(v,n=60)=>typeof v==='string'?v.replace(/[\u0000-\u001f]/g,' ').trim().slice(0,n):''
const fail=(status,error,extra={})=>({status,error,...extra})
const success=data=>({status:200,data})

export function validKey(provider,key){
  if(typeof key!=='string')return false
  if(provider==='adsb')return key===''
  if(provider==='sky')return !key||/^[A-Za-z0-9._~+/-]{6,8188}={0,2}$/.test(key)
  if(provider==='variflight'){
    const parts=key.split(',').map(s=>s.trim()).filter(Boolean)
    return parts.length>=1&&parts.length<=2&&parts.every(p=>/^[-a-zA-Z0-9_+.~]{12,254}={0,2}$/.test(p))
  }
  return ['oag','yandex','rapid'].includes(provider)&&/^[-a-zA-Z0-9_+.~]{5,254}={0,2}$/.test(key)
}

export function requestFor(provider,args,key){
  if(!endpointNames.includes(provider))return fail(404,'endpoint')
  if(!args||typeof args!=='object'||Array.isArray(args))return fail(400,'input')
  const keys=provider==='sky'||provider==='adsb'?['hex']:provider==='yandex'?['station','date','event']:['number','date','from','to']
  if(Object.keys(args).some(k=>!keys.includes(k)||typeof args[k]!=='string'||args[k].length>16))return fail(400,'input')
  if(!validKey(provider,key))return fail(key?400:401,key?'credential':'missing_key')
  if(provider==='sky'||provider==='adsb'){
    const hex=args.hex?.trim().toLowerCase()
    if(!hex||!/^[0-9a-f]{6}$/.test(hex))return fail(400,'hex')
    return provider==='adsb'
      ?{url:'https://api.adsb.lol/v2/hex/'+hex,headers:{},hex}
      :{url:'https://opensky-network.org/api/states/all?extended=1&icao24='+hex,
         headers:key?{Authorization:'Bearer '+key}:{},hex}
  }
  if(!dayOK(args.date))return fail(400,'date')
  if(provider==='yandex'){
    const station=args.station?.trim().toUpperCase(),event=args.event||'departure'
    if(!station||!iata.test(station)||!['departure','arrival'].includes(event))return fail(400,'station')
    const params=new URLSearchParams({system:'iata',transport_types:'plane',event,station,date:args.date,format:'json'})
    return {url:'https://api.rasp.yandex-net.ru/v3.0/schedule/?'+params,headers:{Authorization:key},event,station}
  }
  const q={date:args.date,from:args.from?.trim().toUpperCase()||'',to:args.to?.trim().toUpperCase()||'',number:canonical(args.number)}
  const params=oagQuery(q)
  if(!params||q.from&&q.from===q.to)return fail(400,'flight')
  if(provider==='rapid'){
    if(!q.number)return fail(400,'number')
    return {url:'https://aerodatabox.p.rapidapi.com/flights/number/'+q.number+'/'+q.date,
      headers:{'X-RapidAPI-Host':'aerodatabox.p.rapidapi.com','X-RapidAPI-Key':key},q}
  }
  if(provider==='variflight'){
    if(!q.number)return fail(400,'number')
    const keys=key.split(',').map(s=>s.trim()).filter(Boolean)
    return {url:'https://ai.variflight.com/servers/aviation/mcp',headers:{},keys,q}
  }
  // Match the Android Flight Info request. Arrival-only boards use the arrival day.
  params.set('Limit','10')
  if(q.to&&!q.from&&!q.number){params.delete('DepartureDateTime');params.set('ArrivalDateTime',q.date)}
  return {url:'https://api.oag.com/flight-instances/?'+params,headers:{'Subscription-Key':key},q}
}

function observation(provider,raw,hex){
  const sky=provider==='sky'
  const all=sky?raw?.states:raw?.ac
  if(sky&&all===null)return success({position:null})
  if(!Array.isArray(all))return fail(502,'format')
  const item=all.find(v=>String(sky?v?.[0]:v?.hex).toLowerCase()===hex)
  if(!item)return success({position:null})
  const lat=sky?item[6]:item.lat,lon=sky?item[5]:item.lon
  const timestamp=sky?item[3]*1000:Number.isFinite(raw.now)&&Number.isFinite(item.seen_pos)&&item.seen_pos>=0
    ?(raw.now<1e11?raw.now*1000:raw.now)-item.seen_pos*1000:0
  if(!Number.isFinite(lat)||!Number.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180||
      !Number.isFinite(timestamp)||timestamp<=0||timestamp>=4102444800000)return success({position:null,partial:true})
  return success({position:{hex,lat,lon,at:Math.floor(timestamp),callsign:short(sky?item[1]:item.flight,12)}})
}

function parseResponse(provider,raw,request){
  if(provider==='sky'||provider==='adsb')return observation(provider,raw,request.hex)
  if(provider==='yandex'){
    if(!Array.isArray(raw?.schedule))return fail(502,'format')
    const event=request.event
    const list=raw.schedule.slice(0,500).map(x=>({time:short(x?.[event],35),number:short(x?.thread?.number,18),title:short(x?.thread?.title,140)}))
      .filter(x=>x.time&&x.number)
    if(raw.schedule.length&&!list.length)return fail(502,'format')
    return success({list,total:Number.isInteger(raw.pagination?.total)?raw.pagination.total:list.length})
  }
  const entries=provider==='rapid'?raw:raw?.data
  if(!Array.isArray(entries))return fail(502,'format')
  if(!entries.length)return success({rows:[],count:0})
  const filter={...request.q}
  if(!filter.from&&!filter.number&&filter.to)delete filter.date
  const mapped=entries.slice(0,100).map(x=>({...x,sourceProvider:provider==='rapid'?'AeroDataBox':'OAG'}))
  const rows=parseFlights(mapped,filter)
  if(!rows.length&&!parseFlights(mapped).length)return fail(502,'format')
  return success({rows,count:entries.length})
}

// Limited response size, also for chunked upstream replies.
async function boundedJSON(input,size){
  if(Number(input.headers.get('content-length'))>size)throw Error('size')
  const reader=input.body?.getReader()
  if(!reader)throw Error('empty')
  const decoder=new TextDecoder()
  let bytes=0,content=''
  for(;;){
    const {value,done}=await reader.read()
    if(done)break
    bytes+=value.byteLength
    if(bytes>size){await reader.cancel();throw Error('size')}
    content+=decoder.decode(value,{stream:true})
  }
  return JSON.parse(content+decoder.decode())
}
async function upstream(url,headers,fetcher){
  const controller=new AbortController()
  const timer=setTimeout(()=>controller.abort(),11000)
  try{
    const res=await fetcher(url,{method:'GET',headers:{...headers,Accept:'application/json'},
      cache:'no-store',credentials:'omit',redirect:'manual',referrerPolicy:'no-referrer',signal:controller.signal})
    if(res.type==='opaqueredirect'||res.status>=300&&res.status<400)return fail(502,'redirect')
    if(!res.ok){
      if(res.status===400&&url.startsWith('https://api.rasp.yandex-net.ru/')){
        const problem=await boundedJSON(res,16384).catch(()=>null)
        if(/неверный ключ|invalid (?:api )?key/i.test(problem?.error?.text||''))return fail(401,'provider',{upstream:400})
      }
      const retry=Number(res.headers.get('Retry-After'))
      const status=[400,401,403,404,408,422,429,503,504].includes(res.status)?res.status:502
      const extra={upstream:res.status}
      if(status===429&&Number.isSafeInteger(retry)&&retry>0&&retry<=86400)extra.retry=retry
      return fail(status,'provider',extra)
    }
    if(res.status===204)return {status:204}
    try{return {status:200,raw:await boundedJSON(res,2097152)}}
    catch{return controller.signal.aborted?fail(504,'timeout'):fail(502,'format')}
  }catch{return controller.signal.aborted?fail(504,'timeout'):fail(502,'network')}
  finally{clearTimeout(timer)}
}

let variFlightQueue=Promise.resolve()
let variFlightActiveKeyIdx=0

function parseVariFlightMcpBody(text){
  const trimmed=String(text||'').trim()
  if(!trimmed)return null
  if(trimmed.startsWith('{')){try{return JSON.parse(trimmed)}catch{return null}}
  let buf=[]
  const msgs=[]
  for(const line of trimmed.split(/\r?\n/)){
    if(!line.trim()){if(buf.length){msgs.push(buf.join('\n'));buf=[]}}
    else if(line.trimStart().startsWith('data:'))buf.push(line.trimStart().slice(5).trimStart())
  }
  if(buf.length)msgs.push(buf.join('\n'))
  for(const m of msgs){
    try{const obj=JSON.parse(m);if(obj&&(obj.result||obj.error))return obj}catch{}
  }
  return null
}

function collectVariFlightRows(result){
  const out=[]
  const walk=el=>{
    if(!el||typeof el!=='object')return
    if(Array.isArray(el)){el.forEach(walk);return}
    if(el.FlightNo||el.FlightDepcode){out.push(el);return}
    for(const k of ['data','flights','items','result'])if(el[k])walk(el[k])
  }
  if(result?.structuredContent)walk(result.structuredContent)
  if(!out.length&&Array.isArray(result?.content)){
    for(const b of result.content){
      if(typeof b?.text==='string'){try{walk(JSON.parse(b.text))}catch{}}
    }
  }
  return out
}

function mapVariFlightRows(rawRows,q){
  const out=[]
  for(const r of rawRows){
    const from=String(r.FlightDepcode||'').trim().toUpperCase()
    const to=String(r.FlightArrcode||'').trim().toUpperCase()
    if(!iata.test(from)||!iata.test(to)||from===to)continue
    if(q.from&&from!==q.from)continue
    if(q.to&&to!==q.to)continue
    const depStr=String(r.FlightDeptimePlanDate||'').trim().replace(' ','T')
    const arrStr=String(r.FlightArrtimePlanDate||'').trim().replace(' ','T')
    const depMs=Date.parse(depStr.endsWith('Z')||/[+-]\d\d:?\d\d$/.test(depStr)?depStr:depStr+'Z')
    const arrMs=Date.parse(arrStr.endsWith('Z')||/[+-]\d\d:?\d\d$/.test(arrStr)?arrStr:arrStr+'Z')
    if(!Number.isFinite(depMs)||!Number.isFinite(arrMs)||arrMs<=depMs)continue
    const num=canonical(r.FlightNo||q.number)||q.number
    out.push({
      number:num,from,to,departure:depMs,arrival:arrMs,
      terminal:short(r.FlightTerminal,6),
      departureTerminal:short(r.FlightHTerminal,6),
      gate:short(r.BoardGate,10),
      checkIn:short(r.CheckInTable,16),
      registration:short(r.AircraftNumber||r.Registration,14),
      status:short(r.FlightState||'Scheduled',32),
      source:'VariFlight',
      updated:Date.now(),
    })
  }
  return out
}

async function runVariFlightRequest(req,fetcher){
  const runOnce=async()=>{
    const keys=req.keys||[]
    if(!keys.length)return fail(401,'missing_key')
    const start=Math.min(variFlightActiveKeyIdx,keys.length-1)
    const args={fnum:req.q.number,date:req.q.date}
    if(req.q.from&&req.q.to){args.dep=req.q.from;args.arr=req.q.to}
    const body=JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call',params:{name:'searchFlightsByNumber',arguments:args}})
    let lastErr=fail(502,'network')
    for(let off=0;off<keys.length;off++){
      const idx=(start+off)%keys.length
      const controller=new AbortController()
      const timer=setTimeout(()=>controller.abort(),25000)
      try{
        const res=await fetcher(req.url,{
          method:'POST',
          headers:{'X-API-Key':keys[idx],'Content-Type':'application/json','Accept':'application/json, text/event-stream'},
          body,cache:'no-store',credentials:'omit',redirect:'manual',referrerPolicy:'no-referrer',signal:controller.signal
        })
        if(res.type==='opaqueredirect'||res.status>=300&&res.status<400){lastErr=fail(502,'redirect');continue}
        if(!res.ok){
          const status=[400,401,403,404,408,422,429,503,504].includes(res.status)?res.status:502
          lastErr=fail(status,'provider',{upstream:res.status});continue
        }
        const rawText=await res.text()
        const env=parseVariFlightMcpBody(rawText)
        if(!env||env.error||!env.result||env.result.isError){lastErr=fail(502,'format');continue}
        if(off>0)variFlightActiveKeyIdx=idx
        const rows=mapVariFlightRows(collectVariFlightRows(env.result),req.q)
        return success({rows,count:rows.length})
      }catch{
        lastErr=controller.signal.aborted?fail(504,'timeout'):fail(502,'network')
      }finally{clearTimeout(timer)}
    }
    return lastErr
  }
  const job=variFlightQueue.then(runOnce,runOnce)
  variFlightQueue=job.then(()=>{},()=>{})
  return job
}

export async function personalRequest(provider,args,key='',fetcher=fetch){
  const req=requestFor(provider,args,key)
  if(req.error)return req
  if(provider==='variflight'){
    const result=await runVariFlightRequest(req,fetcher)
    if(key&&JSON.stringify(result).includes(key.split(',')[0].trim()))return fail(502,'format')
    return result
  }
  const response=await upstream(req.url,req.headers,fetcher)
  if(response.error)return response
  if(response.status===204)return ['oag','rapid'].includes(provider)?success({rows:[],count:0}):fail(502,'format')
  let result
  try{result=parseResponse(provider,response.raw,req)}catch{return fail(502,'format')}
  if(provider==='yandex'&&result.data?.list?.length){
    const credit=await upstream('https://api.rasp.yandex-net.ru/v3.0/copyright/?format=json',req.headers,fetcher)
    const markup=credit.raw?.copyright?.logo_hy||credit.raw?.copyright?.logo_vm||''
    // Never render HTML received from a provider. Only a known banner origin is permitted.
    const src=typeof markup==='string'&&markup.match(/\bsrc\s*=\s*["'](?:https?:)?(\/\/(?:yandex\.st|yastatic\.net|rasp\.yandex\.ru)\/[a-zA-Z0-9_./-]+\.html)["']/i)?.[1]
    if(src)result.data.banner='https:'+src
  }
  // Neither upstream error bodies nor echoed credentials may reach the browser.
  if(key&&JSON.stringify(result).includes(key))return fail(502,'format')
  return result
}
