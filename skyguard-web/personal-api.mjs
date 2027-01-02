// Same request contract in the browser, the local Node stand and the Pages Worker.
// Never accept hostnames, arbitrary headers, forwarding URLs or raw provider responses.
import {canonical,parseFlights,oagQuery} from './normalize.mjs'
import {airportZone,skyLinkPort,skyLinkTitle} from './airport-zones.mjs'

// Keep the personal request protocol compatible with already-open 0.7.5 sessions.
export const siteVersion='1.4.5'
export const personalVersion='0.7.5'
export const endpointNames=Object.freeze(['oag','rapid','yandex','sky','adsb','variflight','variflight_mcp','skylink'])
const iata=/^[A-Z]{3}$/
const dayOK=s=>typeof s==='string'&&/^\d{4}-\d\d-\d\d$/.test(s)&&Number.isFinite(Date.parse(s))&&new Date(s).toISOString().slice(0,10)===s
const short=(v,n=60)=>typeof v==='string'?v.replace(/[\u0000-\u001f]/g,' ').trim().slice(0,n):''
const fail=(status,error,extra={})=>({status,error,...extra})
const success=data=>({status:200,data})

export function validKey(provider,key){
  if(typeof key!=='string')return false
  if(provider==='skylink')return /^[-a-zA-Z0-9_+.~]{8,254}$/.test(key)
  if(provider==='adsb')return key===''
  if(provider==='sky')return !key||/^[A-Za-z0-9._~+/-]{6,8188}={0,2}$/.test(key)
  if(provider==='variflight'||provider==='variflight_mcp'){
    const parts=key.split(',').map(s=>s.trim().replace(/^Bearer\s+/i,'')).filter(Boolean)
    return parts.length>=1&&parts.length<=2&&parts.every(p=>/^[-a-zA-Z0-9_+.~]{12,254}={0,2}$/.test(p))
  }
  return ['oag','yandex','rapid'].includes(provider)&&/^[-a-zA-Z0-9_+.~]{5,254}={0,2}$/.test(key)
}

// Normalize both sides of the provider boundary. Keep ICAO aliases out of global flight IDs.
const skyLinkIata = new Map(Object.entries({
  THY:'TK',AFL:'SU',SDM:'FV',BAW:'BA',DLH:'LH',AFR:'AF',AAL:'AA',DAL:'DL',UAL:'UA',QTR:'QR',UAE:'EK',
  SVR:'U6',SBI:'S7',PBD:'DP',UTA:'UT',NWS:'N4',RWZ:'WZ',LLM:'YC',AZO:'A4',AUL:'5N',RLU:'7R',
  IZA:'I8',SYL:'R3',DRU:'6R',FDB:'FZ',UZB:'HY',KZR:'KC',PGT:'PC',AHY:'J2',BRU:'B2'
}))
function skyLinkNumber(raw){
  const m=/^([A-Z]{3}|[A-Z][A-Z0-9]|\d[A-Z])\s*[\p{Pd}\u2212]?\s*(0?\d{1,4})$/u.exec(String(raw??'').normalize('NFKC').trim().toUpperCase())
  if(!m||!Number(m[2]))return ''
  return (skyLinkIata.get(m[1])||m[1])+Number(m[2])
}

export function requestFor(provider,args,key){
  if(!endpointNames.includes(provider))return fail(404,'endpoint')
  if(!args||typeof args!=='object'||Array.isArray(args))return fail(400,'input')
  const keys=provider==='skylink'?['number','date','from','to','reg']:provider==='sky'||provider==='adsb'?['hex']:provider==='yandex'?['station','date','event']:provider==='variflight_mcp'?['insight','plan','number','date','from','to','reg','station','event','country']:provider==='variflight'?['number','date','from','to','reg','station','event']:['number','date','from','to']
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
  if(provider==='skylink'&&args.reg){
    const reg=args.reg.trim().toUpperCase()
    if(!/^[A-Z0-9-]{3,12}$/.test(reg)||Object.keys(args).length!==1)return fail(400,'input')
    return {url:'https://data.skylinkapi.com/v3.1/aircraft/registration/'+reg,headers:{'x-api-key':key},q:{reg}}
  }
  if(provider==='variflight_mcp'&&args.insight)return vfInsightRequest(args,key)
  if(!dayOK(args.date))return fail(400,'date')
  if(provider==='yandex'){
    const station=args.station?.trim().toUpperCase(),event=args.event||'departure'
    if(!station||!iata.test(station)||!['departure','arrival'].includes(event))return fail(400,'station')
    const params=new URLSearchParams({system:'iata',transport_types:'plane',event,station,date:args.date,format:'json'})
    return {url:'https://api.rasp.yandex-net.ru/v3.0/schedule/?'+params,headers:{Authorization:key},event,station}
  }
  const q={date:args.date,from:args.from?.trim().toUpperCase()||'',to:args.to?.trim().toUpperCase()||'',number:canonical(args.number)}
  if(provider==='variflight'||provider==='variflight_mcp'){
    const isMcp=provider==='variflight_mcp'
    const station=typeof args.station==='string'?args.station.trim().toUpperCase():''
    const event=typeof args.event==='string'?args.event.trim().toLowerCase():''
    if(station){
      if(!iata.test(station)||!['departure','arrival'].includes(event))return fail(400,'station')
      const keys=key.split(',').map(s=>s.trim()).filter(Boolean)
      return {url:'https://c-gw.variflight.com/chat_message/mcp/api',headers:{},keys,isMcp:true,q:{date:args.date,station,event,from:event==='departure'?station:'',to:event==='arrival'?station:'',board:true}}
    }
    const reg=typeof args.reg==='string'?args.reg.trim().toUpperCase().replace(/[^A-Z0-9-]/g,'').slice(0,12):''
    if(!q.number&&!reg)return fail(400,'number')
    if(q.from&&q.from===q.to)return fail(400,'flight')
    const keys=key.split(',').map(s=>s.trim()).filter(Boolean)
    return {url:isMcp?'https://c-gw.variflight.com/chat_message/mcp/api':'https://ai.variflight.com/servers/aviation/mcp',headers:{},keys,isMcp,q:{...q,reg}}
  }
  if(provider==='skylink'){
    q.number=skyLinkNumber(args.number)
    if(!dayOK(q.date)||!/^[A-Z0-9]{2,3}[0-9]{1,4}$/.test(q.number||'')||q.from&&!iata.test(q.from)||q.to&&!iata.test(q.to)||q.from&&q.from===q.to)return fail(400,'flight')
    const params=new URLSearchParams({date:q.date})
    if(q.from)params.set('origin',q.from)
    if(q.to)params.set('destination',q.to)
    return {url:'https://data.skylinkapi.com/v3.1/flight_status/'+q.number+'?'+params,headers:{'x-api-key':key},q}
  }
  const params=oagQuery(q)
  if(!params||q.from&&q.from===q.to)return fail(400,'flight')
  if(provider==='rapid'){
    if(!q.number)return fail(400,'number')
    return {url:'https://aerodatabox.p.rapidapi.com/flights/number/'+q.number+'/'+q.date,
      headers:{'X-RapidAPI-Host':'aerodatabox.p.rapidapi.com','X-RapidAPI-Key':key},q}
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

// SkyLink 3.1 uses local airport clocks and often omits the year (e.g. "31 Dec").
function skyLinkClock(data,prefix,day,port){
  const stamp=short(data?.[prefix+'_date'],20).replace(/\s+/g,' ').replace(/^(\d\d)-(\d\d)-(\d{4})$/,'$3-$2-$1')
  const time=short(data?.[prefix+'_time'],8).replace(/^(\d):/,'0$1:')
  if(!/^(?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d)?$/.test(time))return
  const m=/^(\d\d?) ([A-Za-z]{3})(?: (\d{4}))?$/.exec(stamp)
  const month=m?'jan feb mar apr may jun jul aug sep oct nov dec'.split(' ').indexOf(m[2].toLowerCase())+1:0
  for(let delta=-1;delta<=3;delta++){
    const iso=new Date(Date.parse(day)+delta*86400000).toISOString().slice(0,10)
    if(stamp===iso||m&&(!m[3]||iso.startsWith(m[3]))&&Number(iso.slice(5,7))===month&&Number(iso.slice(8))===Number(m[1])){
      // No UTC offset in this feed. Ignore nonexistent and repeated local hours.
      const zone=airportZone(port)
      if(!zone)return
      const ref=Date.parse(iso+'T'+time+'Z')
      const offsets=[...new Set([zoneOffset(ref-86400000,zone),zoneOffset(ref+86400000,zone)])]
      const valid=offsets.filter(o=>zoneOffset(ref-o,zone)===o)
      if(valid.length===1)return {day:iso,time:ref-valid[0]}
      return
    }
  }
}

function skyLinkAirport(data,hints){
  const codes=new Set(),titles=new Set()
  const collect=value=>{
    if(typeof value!=='string')return
    const s=value.replace(/[\u200b-\u200f\ufeff]/g,'').trim().replace(/\s+/g,' ')
    const title=s.normalize('NFKD').replace(/\p{M}+/gu,'').toLowerCase().replace(/ı/g,'i').replace(/[^a-z]+/g,' ').trim()
    if(/^(new york )?john f kennedy (international |intl )?airport( new york)?$/.test(title))codes.add('JFK')
    if(['istanbul airport','istanbul international airport','istanbul havalimani'].includes(title))codes.add('IST')
    for(const m of s.matchAll(/\b(?:ICAO|IATA)\s*[:=]\s*([A-Z]{3,4})\b/g))codes.add(m[1])
    const pair=/^([a-z]{3,4})\s*[/|,–-]\s*([a-z]{3,4})$/i.exec(s)
    if(/^[a-z]{3,4}$/i.test(s))codes.add(s)
    else if(pair){codes.add(pair[1]);codes.add(pair[2])}
    else{
      for(const m of s.matchAll(/[(\[]\s*([A-Za-z]{3,4})\s*[)\]]/g))codes.add(m[1])
      for(const m of s.matchAll(/(?:^|[(\[])\s*([A-Z]{3,4})(?:\s*[/|,–-]\s*|\s+)([A-Z]{3,4})\s*(?:$|[)\]])/g)){codes.add(m[1]);codes.add(m[2])}
      for(const m of s.matchAll(/^([A-Z]{3,4})\s+[-–—:]\s+|\s+[-–—:]\s+([A-Z]{3,4})$/g))codes.add(m[1]||m[2])
      if(s.length>4)titles.add(s)
    }
  }
  const nested=data.airport
  for(const obj of [data,nested]){
    if(!obj||typeof obj!=='object')continue
    for(const k of ['iata','icao','iata_code','icao_code','airport_iata','airport_icao','airport_code','airport','airport_full','airport_name','airportCode','iataCode','icaoCode','airportIata','airportIcao'])collect(obj[k])
  }
  collect(nested?.code)
  collect(nested?.name)
  const shape=k=>data[k]==null?'∅':Array.isArray(data[k])?'[]':typeof data[k]==='object'?'{}':'#'+String(data[k]).length
  hints.push([...new Set([...codes].map(x=>x.toUpperCase()))].slice(0,4).join('/')||'airport='+shape('airport')+',airport_full='+shape('airport_full'))
  const found=new Set([...codes].map(skyLinkPort).filter(Boolean))
  if(!found.size)for(const label of titles){
    const code=skyLinkTitle(label)
    if(code)found.add(code)
  }
  return found.size===1?[...found][0]:null
}

function skyLinkResponse(raw,q){
  if(q.reg){
    const reg=short(raw?.aircraft?.registration,12).toUpperCase()
    const hex=short(raw?.aircraft?.icao24,12).toLowerCase()
    const match=raw?.found===true&&reg.replaceAll('-','')===q.reg.replaceAll('-','')&&/^[0-9a-f]{6}$/.test(hex)&&!['000000','ffffff'].includes(hex)
    return success({hex:match?hex:null})
  }
  const reject=reason=>success({rows:[],count:0,skyLinkIssue:reason})
  if(!raw?.flight_number&&raw?.data)raw=raw.data
  const d=raw?.departure,a=raw?.arrival
  const number=skyLinkNumber(raw?.flight_number)
  if(!d||!a||!number)return reject('format')
  if(number!==q.number)return reject('number')
  const hints=[],from=skyLinkAirport(d,hints),to=skyLinkAirport(a,hints)
  if(!from||!to||from===to||q.from&&from!==q.from||q.to&&to!==q.to)return success({rows:[],count:0,skyLinkIssue:'route',skyLinkRoute:hints.join(' → ')})
  const plan=skyLinkClock(d,'scheduled',q.date,from),departure=plan?.time,arrival=skyLinkClock(a,'scheduled',q.date,to)?.time
  if(plan&&plan.day!==q.date)return reject('date')
  if(!departure||!arrival||arrival<=departure||arrival-departure>86400000)return reject('time')
  const status=variFlightStatus(raw.status)
  const disrupted=/отмен|изменён маршрут/i.test(status)
  const airborne=/в полёте|вылетел|приземлился|прибыл/i.test(status)
  const dt=skyLinkClock(d,'actual',q.date,from)?.time,at=skyLinkClock(a,'estimated',q.date,to)?.time
  const text=(v,n=16)=>{const value=short(String(v??''),n);return /^(-|--|null|unknown|n\/a)$/i.test(value)?'':value}
  const terminal=value=>{
    const t=text(value).toUpperCase().replace(/^TERMINAL\s*/,'')
    return /^[A-Z0-9-]{1,6}$/.test(t)?t:''
  }
  const row={number,from,to,departure,arrival,status,source:'SkyLink',updated:Date.now(),
    airline:text(raw.airline,60),departureTerminal:terminal(d.terminal),gate:text(d.gate),checkIn:text(d.checkin,40),
    terminal:disrupted?'':terminal(a.terminal),baggage:disrupted?'':text(a.baggage)}
  if(!disrupted&&dt&&(dt!==departure||airborne))row.dep={time:dt,actual:airborne&&dt<=row.updated}
  if(!disrupted&&at&&at!==arrival)row.arr={time:at,actual:false}
  return success({rows:[row],count:1})
}

function parseResponse(provider,raw,request){
  if(provider==='skylink')return skyLinkResponse(raw,request.q)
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

// The tool may answer with a text block: "Flight details: {'code': 200, 'data': [...]}", a Python literal and not JSON.
function parseVariFlightText(text){
  const body=text.trim().replace(/^Flight details:\s*/,'').replace(/^```\w*\s*|\s*```$/g,'').trim()
  const literals={None:'null',True:'true',False:'false'}
  const tryJson=raw=>{
    const s=String(raw||'').trim()
    if(!s)return null
    try{const v=JSON.parse(s);if(v&&typeof v==='object')return v}catch{}
    try{
      const v=JSON.parse(s.replace(/'((?:[^'\\]|\\.)*)'|"(?:[^"\\]|\\.)*"|\b(?:None|True|False)\b/gs,(token,quoted)=>
        quoted===undefined?literals[token]||token:JSON.stringify(quoted.replace(/\\(['"\\])/g,'$1'))))
      if(v&&typeof v==='object')return v
    }catch{}
    return null
  }
  const direct=tryJson(body)
  if(direct)return direct
  const marker=/(?:结果数据\s*[（(]JSON[)）]\s*[：:]|JSON\s*[：:])\s*([\s\S]+)/i.exec(body)
  if(marker?.[1]){
    const after=marker[1].trim()
    const mHit=tryJson(after)
    if(mHit)return mHit
    const end=Math.max(after.lastIndexOf('}'),after.lastIndexOf(']'))
    if(end>0){const hit=tryJson(after.slice(0,end+1));if(hit)return hit}
  }
  const starts=[]
  for(let i=body.indexOf('{');i>=0&&starts.length<8;i=body.indexOf('{',i+1))starts.push([i,'}'])
  for(let i=body.indexOf('[');i>=0&&starts.length<12;i=body.indexOf('[',i+1))starts.push([i,']'])
  for(const [start,closer] of starts){
    const hit=tryJson(body.slice(start))
    if(hit)return hit
    const end=body.lastIndexOf(closer)
    if(end>start){const hit2=tryJson(body.slice(start,end+1));if(hit2)return hit2}
  }
  return null
}
function collectVariFlightRows(result){
  const out=[]
  const walk=el=>{
    if(!el||typeof el!=='object')return
    if(Array.isArray(el)){el.forEach(walk);return}
    if(el.FlightNo||el.FlightDepcode||el.fnum||el.flightNo||el.flight_no||el.flightNumber){out.push(el);return}
    for(const k of ['item','entity','data','flights','flight_list','flightList','results','list','items','result','board','records'])if(el[k])walk(el[k])
  }
  if(result?.structuredContent)walk(result.structuredContent)
  if(!out.length&&Array.isArray(result?.content)){
    for(const b of result.content)if(typeof b?.text==='string')walk(parseVariFlightText(b.text))
  }
  return out
}

// Status words of VariFlight V3 (English) and of the older Chinese answers.
export function variFlightStatus(raw){
  const s=String(raw??'').trim().toLowerCase().replace(/[\s_-]+/g,' ')
  if(!s)return 'Статус не получен'
  // Before "departure" and "arrival": "diverted flight arrival" is not an arrival at the planned airport.
  if(/^(diver|return)|备降|返航/.test(s))return 'Изменён маршрут'
  if(/^cancel|取消/.test(s))return 'Отменён'
  if(/^delay|延误/.test(s))return 'Задержан'
  if(/^(arriv|landed)|到达/.test(s))return 'Приземлился'
  if(/^(depart|circl|climb|cruis|descend|landing|in ?air|en ?route)|起飞/.test(s))return 'В полёте'
  if(/^(gate ?closed)|登机结束|登机口关闭/.test(s))return 'Посадка окончена'
  if(/^boarding|登机/.test(s))return 'Посадка'
  if(/^check ?in|值机/.test(s))return 'Регистрация'
  if(/^(schedul|expected)|计划/.test(s))return 'По расписанию'
  return 'Статус не получен'
}

const zoneClocks=new Map()
function zoneOffset(ms,zone){
  if(!zoneClocks.has(zone))zoneClocks.set(zone,new Intl.DateTimeFormat('en-US',{timeZone:zone,hourCycle:'h23',year:'numeric',month:'numeric',day:'numeric',hour:'numeric',minute:'numeric',second:'numeric'}))
  const p=Object.fromEntries(zoneClocks.get(zone).formatToParts(ms).map(x=>[x.type,Number(x.value)]))
  return Date.UTC(p.year,p.month-1,p.day,p.hour,p.minute,p.second)-ms
}
/** VariFlight sends airport local time without a zone. providerOffset is its org_timezone or dst_timezone, in seconds. */
export function airportLocalTime(text,code,providerOffset){
  const m=/^(\d{4}-\d\d-\d\d)[T ](\d\d:\d\d)(?::\d\d(?:\.\d+)?)?\s*(Z|[+-]\d\d:?\d\d)?$/.exec(String(text??'').trim())
  if(!m)return
  const ref=Date.parse(m[1]+'T'+m[2]+'Z')
  if(!Number.isFinite(ref))return
  if(m[3])return Date.parse(m[1]+'T'+m[2]+m[3].replace(/^([+-]\d\d)(\d\d)$/,'$1:$2'))
  const offset=/^-?\d{1,5}$/.test(String(providerOffset??''))&&Math.abs(providerOffset)<=50400?Number(providerOffset)*1000:undefined
  const zone=airportZone(code)
  if(!zone)return offset===undefined?undefined:ref-offset
  const around=[...new Set([zoneOffset(ref-86400000,zone),zoneOffset(ref+86400000,zone)])]
  const valid=around.filter(o=>zoneOffset(ref-o,zone)===o)
  // The hour repeated when clocks go back has two answers: take the one the provider names, else the first.
  return ref-(valid.length>1&&valid.includes(offset)?offset:valid[0]??around[0])
}

function mapVariFlightRows(rawRows,q,sourceName='VariFlight'){
  const out=[]
  // A diverted flight also comes as extra legs (LegFlag 1 and 2) next to the planned one.
  const plannedLegs=rawRows.filter(r=>!['1','2'].includes(String(r.LegFlag??'')))
  for(const r of plannedLegs.length?plannedLegs:rawRows){
    const pick=(...keys)=>keys.map(k=>r[k]).find(v=>v!=null&&String(v).trim()&&String(v).trim()!=='None')
    const from=String(pick('FlightDepcode','depCode','dep_code','dep','depAirportCode','origin')||'').trim().toUpperCase()
    const to=String(pick('FlightArrcode','arrCode','arr_code','arr','arrAirportCode','destination')||'').trim().toUpperCase()
    if(!iata.test(from)||!iata.test(to)||from===to)continue
    if(q.from&&from!==q.from)continue
    if(q.to&&to!==q.to)continue
    const depTime=v=>airportLocalTime(v,from,r.org_timezone),arrTime=v=>airportLocalTime(v,to,r.dst_timezone)
    let departure=depTime(pick('FlightDeptimePlanDate','planDepTime','plan_dep_time','depPlanTime','depTimePlan','depTime','dep_time','std')),arrival=arrTime(pick('FlightArrtimePlanDate','planArrTime','plan_arr_time','arrPlanTime','arrTimePlan','arrTime','arr_time','sta'))
    if(q.board){
      if(!departure&&arrival)departure=arrival-7200000
      if(!arrival&&departure)arrival=departure+7200000
    }
    if(!departure||!arrival||arrival<=departure||arrival-departure>86400000)continue
    const moment=(convert,plan,actual,...estimates)=>{
      for(const [text,isActual] of [[actual,true],...estimates.map(v=>[v,false])]){
        const time=convert(text)
        if(time&&Math.abs(time-plan)<=3*86400000)return {time,actual:isActual}
      }
    }
    let status=variFlightStatus(pick('FlightState','flightState','flight_state','flightStatus','flight_status','status','state'))
    const dep=moment(depTime,departure,pick('FlightDeptimeDate','actualDepTime','actual_dep_time','atd'),pick('FlightDeptimeReadyDate','estDepTime','est_dep_time','etd'),r.VeryZhunReadyDeptimeDate)
    const diverted=status==='Изменён маршрут'
    const arr=diverted?undefined:moment(arrTime,arrival,pick('FlightArrtimeDate','actualArrTime','actual_arr_time','ata'),pick('FlightArrtimeReadyDate','estArrTime','est_arr_time','eta'),r.VeryZhunReadyArrtimeDate)
    if(['По расписанию','Статус не получен'].includes(status))status=arr?.actual?'Приземлился':dep?.actual?'В полёте':status
    const num=canonical(pick('FlightNo','fnum','flightNo','flight_no','flightNumber')||q.number)||q.number
    if(!num)continue
    out.push({
      number:num,from,to,departure,arrival,dep,arr,
      airline:short(r.FlightCompany,60)||undefined,
      terminal:diverted?'':code6(r.FlightTerminal),
      departureTerminal:code6(r.FlightHTerminal),
      gate:short(r.BoardGate,10),
      checkIn:short(r.CheckinTable||r.CheckInTable,16),
      baggage:diverted?'':short(r.BaggageID,12),
      registration:short(r.AircraftNumber||r.Registration,14),
      hex:short(r.Icao24||r.ModeS,8).toLowerCase().replace(/[^0-9a-f]/g,'').slice(0,6)||undefined,
      status,
      source:sourceName,
      updated:Date.now(),
    })
  }
  return out
}
// The flight card accepts only short terminal codes, any other text would reject the whole answer.
const code6=v=>short(String(v??''),20).toUpperCase().replace(/[^A-Z0-9-]/g,'').slice(0,6)

export function variFlightTarget(rawKey,forceUniversal=null){
  const clean=String(rawKey||'').trim().replace(/^Bearer\s+/i,'')
  const universal=forceUniversal===true||(forceUniversal===null&&/^(?:vf_usr_|sk-user-)/i.test(clean))
  if(universal){
    return {url:'https://c-gw.variflight.com/chat_message/mcp/api',authHeader:'Authorization',authValue:'Bearer '+clean,toolName:'getFlightStatus',universal:true,clean}
  }
  return {url:'https://ai.variflight.com/servers/aviation/mcp',authHeader:'X-API-Key',authValue:clean,toolName:'searchFlightsByNumber',universal:false,clean}
}

const variFlightSessions=new Map()

async function initVariFlightSession(target,fetcher,signal){
  try{
    const res=await fetcher(target.url,{
      method:'POST',
      headers:{[target.authHeader]:target.authValue,'Content-Type':'application/json','Accept':'application/json, text/event-stream'},
      body:JSON.stringify({jsonrpc:'2.0',id:0,method:'initialize',params:{protocolVersion:'2025-03-26',capabilities:{},clientInfo:{name:'SkyObs',version:siteVersion}}}),
      cache:'no-store',credentials:'omit',redirect:'manual',referrerPolicy:'no-referrer',signal,
    })
    if(!res.ok)return null
    const sid=res.headers?.get?.('Mcp-Session-Id')?.trim()||null
    if(sid)variFlightSessions.set(target.url+'|'+Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(target.clean)))).join('.'),sid)
    await fetcher(target.url,{
      method:'POST',
      headers:{[target.authHeader]:target.authValue,...(sid?{'Mcp-Session-Id':sid}:{}),'Content-Type':'application/json','Accept':'application/json, text/event-stream'},
      body:JSON.stringify({jsonrpc:'2.0',method:'notifications/initialized'}),
      cache:'no-store',credentials:'omit',redirect:'manual',referrerPolicy:'no-referrer',signal,
    }).catch(()=>{})
    return sid||'__initialized__'
  }catch{return null}
}

// The gateway accepts only fixed read operations and known parameter names.
export const MCP_CATALOG_GROUPS=Object.freeze([
  Object.freeze({id:'status',tools:Object.freeze(['getFlightStatus','getFlightList'])}),
  Object.freeze({id:'service',tools:Object.freeze(['getFlightServiceProfile','flightAnalyze'])}),
  Object.freeze({id:'rotation',tools:Object.freeze(['getAircraftRotation','getFlightByAircraftNumber','getFlightByPaintName'])}),
  Object.freeze({id:'airports',tools:Object.freeze(['getAirportFlightBoard','getAirportOperationOverview','getAirportWeatherBriefing','getAirportStrategy','getAirportUrl','getAirportInfoByCode','getAirlineInfoByCode'])}),
  Object.freeze({id:'tracks',tools:Object.freeze(['getFlightTrackLine','getFlightTrackDetail','getRouteOperationSummary','getRouteMapData'])}),
  Object.freeze({id:'recovery',tools:Object.freeze(['getFlightTicketPrice','flight_price_calendar','getRoutePriceData','getAirportLowPriceRoutes','internationalNearbySuggest','domesticPriceForecast','intermodalTransferSearch','domesticDirectTrainSearch','trainDetail','flight_product_detail'])}),
])
const MCP_SAFE_ALLOWLIST=new Set(MCP_CATALOG_GROUPS.flatMap(g=>g.tools))
const vfTools={
  service:'getFlightServiceProfile',
  punctual:'flightAnalyze',
  track:'getFlightTrackDetail',
  track_line:'getFlightTrackLine',
  plan_b:'getFlightList',
  rotation:'getAircraftRotation',
  rotation_reg:'getFlightByAircraftNumber',
  operations:'getAirportOperationOverview',
  brief:'getAirportWeatherBriefing',
  strategy:'getAirportStrategy',
}
const vfAirportKinds=new Set(['operations','brief','strategy'])
const vfFields={
  number:['fnum','flightNo','flightNumber','flightNum','flight_no'],
  date:['date','flightDate','depDate','flight_date'],
  from:['dep','depCode','depAirportCode','origin','from'],
  to:['arr','arrCode','arrAirportCode','destination','to'],
  station:['local','airportCode','iata','airport','airportIata','code'],
  reg:['aircraftNumber','registration','reg','tailNumber'],
  country:['country','countryCode','region'],
  flightStr:['flightStr'],
  isFull:['isFull'],
  out:['out'],
}
export const vfAllFields=Object.values(vfFields).flat()
function vfPlan(kind,schema){
  if(!schema?.properties||schema.type!=='object'||schema.oneOf||schema.anyOf||schema.allOf)return null
  const airport=vfAirportKinds.has(kind)
  const fieldOrder=kind==='strategy'?['country','station']
    :kind==='operations'?['station','out']
    :airport?['station']
    :kind==='plan_b'?['from','to','date']
    :kind==='track_line'?['flightStr','number','date','from','to']
    :kind==='track'?['number','date','from','to','isFull']
    :kind==='rotation_reg'?['reg','date']
    :['number','date','from','to']
  const keys=[]
  for(const field of fieldOrder){
    const key=vfFields[field].find(k=>{
      const spec=schema.properties[k]
      if(!spec)return false
      if(field==='isFull')return spec.type==='integer'||spec.type==='string'
      if(field==='out')return spec.type==='string'&&!spec.enum
      return spec.type==='string'&&!spec.enum&&(!spec.format||spec.format==='date'&&field==='date')
    })
    if(key)keys.push(key)
  }
  const hasRequiredAnchor=kind==='strategy'
    ?keys.some(k=>vfFields.country.includes(k)||vfFields.station.includes(k))
    :airport
      ?keys.some(k=>vfFields.station.includes(k))
      :kind==='plan_b'
        ?keys.some(k=>vfFields.from.includes(k))&&keys.some(k=>vfFields.to.includes(k))
        :kind==='track_line'
          ?keys.some(k=>vfFields.flightStr.includes(k)||vfFields.number.includes(k))
          :kind==='rotation_reg'
            ?keys.some(k=>vfFields.reg.includes(k))
            :keys.some(k=>vfFields.number.includes(k))
  if(!hasRequiredAnchor||!(schema.required||[]).every(k=>keys.includes(k)))return null
  return keys.map(k=>vfAllFields.indexOf(k).toString(36)).join('')
}
function vfArguments(q){
  const args={}
  for(const c of q.plan){
    const key=vfAllFields[parseInt(c,36)]
    const field=Object.keys(vfFields).find(f=>vfFields[f].includes(key))
    if(!field)return null
    if(field==='isFull'){args[key]=1;continue}
    if(field==='out'){args[key]='2';continue}
    if(field==='flightStr'){
      if(!q.number||!q.from||!q.to||!q.date)return null
      args[key]=`${q.number}_${q.from}_${q.to}_${q.date}_0`
      continue
    }
    if(!q[field])return null
    args[key]=q[field]
  }
  return args
}
function vfInsightRequest(args,key){
  const {insight,plan='',station='',from='',to='',date='',number='',reg='',country=''}=args
  const keys=[key.split(',')[0].trim()]
  const cleanReg=String(reg||'').trim().toUpperCase()
  const cleanCountry=String(country||'').trim().toUpperCase()
  const q={insight,plan,station,from,to,date,number:canonical(number),reg:cleanReg,country:cleanCountry}
  if(insight!=='catalog'){
    if(!Object.hasOwn(vfTools,insight)||!(/^[0-9a-z]{1,6}$/).test(plan))return fail(400,'input')
    const airport=vfAirportKinds.has(insight)
    if(insight==='strategy'){
      const okCountry=/^[A-Z]{2}$/.test(cleanCountry)
      const okStation=iata.test(station)
      if((!okCountry&&!okStation)||from||to||number||date||cleanReg)return fail(400,'input')
    }else if(airport){
      if(!iata.test(station)||from||to||number||date||cleanReg)return fail(400,'input')
    }else if(insight==='plan_b'){
      if(station||!iata.test(from)||!iata.test(to)||from===to||!dayOK(date))return fail(400,'input')
    }else if(insight==='rotation_reg'){
      if(station||!/^[A-Z0-9-]{3,12}$/.test(cleanReg)||!dayOK(date))return fail(400,'input')
    }else{
      if(station||!iata.test(from)||!iata.test(to)||from===to||!dayOK(date)||!/^[A-Z0-9]{2}\d{1,4}$/.test(q.number))return fail(400,'input')
    }
    const values=vfArguments(q)
    const okAnchor=values&&(insight==='strategy'
      ?Object.keys(values).some(k=>vfFields.country.includes(k)||vfFields.station.includes(k))
      :airport
        ?Object.keys(values).some(k=>vfFields.station.includes(k))
        :insight==='plan_b'
          ?Object.keys(values).some(k=>vfFields.from.includes(k))&&Object.keys(values).some(k=>vfFields.to.includes(k))
          :insight==='track_line'
            ?Object.keys(values).some(k=>vfFields.flightStr.includes(k)||vfFields.number.includes(k))
            :insight==='rotation_reg'
              ?Object.keys(values).some(k=>vfFields.reg.includes(k))
              :Object.keys(values).some(k=>vfFields.number.includes(k)))
    if(!okAnchor)return fail(400,'input')
  }
  return {url:'https://c-gw.variflight.com/chat_message/mcp/api',headers:{},keys,isMcp:true,q}
}
const vfStats={
 service:{
  wifi:['wifi','hasWifi','has_wifi','wifiAvailable','wifi_available','isWifi','wifiFlag','wifiStatus','wlan','hasWlan','internet'],
  meal:['meal','hasMeal','has_meal','mealAvailable','meal_available','food','hasFood','catering','mealFlag','mealStatus','dining','mealType','foodType'],
  comfort:['comfortScore','comfort_score','comfortIndex','comfort_index'],
  remoteStand:['arrivalRemoteStandRate','arrival_remote_stand_rate','remoteStandRate','remote_stand_rate']
 },
 punctual:{
  rate:['onTimeRate','on_time_rate','punctualityRate','punctuality_rate','depOnTimeRate','dep_on_time_rate','ontimeRate','historyOnTimeRate','arrOnTimeRate','onTimePercent','normalRate','normal_rate','onTimeProb'],
  delay:['averageDelayMinutes','avgDelayMinutes','avg_delay_minutes','avgDelay','avg_delay','delayMinutes','delay_minutes','averageDelay','depAvgDelay','expectedDelay'],
  cancelRisk:['cancelRisk','cancel_risk','cancellationRisk','cancellation_risk_level'],
  advisoryRisk:['advisoryRisk','advisory_risk','delayRisk','delay_risk','delay_risk_level']
 },
 operations:{
  rate:['onTimeRate','on_time_rate','onTimePercent','departureOnTimeRate','depOnTimeRate','dep_on_time_rate','normalRate','normal_rate','punctualityRate','punctuality_rate'],
  cancel:['cancelledFlights','canceledFlights','cancelCount','cancel_count','cancelled_flights','canceled_flights','cancelNum','cancel_num'],
  delay:['averageDelayMinutes','avgDelayMinutes','avg_delay_minutes','avgDelay','avg_delay','delayMinutes','delay_minutes']
 },
 brief:{
  visibility:['visibilityMeters','visibilityM','visibility_m','visibility','seefar','vis'],
  wind:['windSpeedMps','windMps','wind_mps','windSpeed','wind_speed','wind'],
  temp:['temperatureC','tempC','temp_c','temperature','temper','temp']
 }
}
const vfFactContainers=['item','entity','record','detail','payload','statusInfo','abnormalDelayChart','genericWeather','latestWeather','rows','airportForecast','airportReports','flightService','flightData','pun','risk','etdRange','data','result','results','items','list','profile','statistics','summary','weather','overview','amenities','service','services','cabin','aircraft','analysis','rawResult','departure','arrival','flight','info','metrics','impact','current','realtime','forecast','airport','operations']
function vfRead(result,kind){
  if(!Object.hasOwn(vfStats,kind))return {}
  const facts={}
  function visit(obj,depth=0){
    if(!obj||typeof obj!=='object'||depth>6)return
    if(Array.isArray(obj)){for(const item of obj.slice(0,8))visit(item,depth+1);return}
    const keysLower=new Map(Object.keys(obj).map(k=>[k.toLowerCase(),k]))
    for(const [field,aliases] of Object.entries(vfStats[kind])){
      if(facts[field]!=null)continue
      let raw=null,matchedKey=''
      for(const k of aliases){
        const actual=obj[k]!=null?k:keysLower.get(k.toLowerCase())
        if(actual!=null&&obj[actual]!=null&&typeof obj[actual]!=='object'){raw=obj[actual];matchedKey=actual.toLowerCase();break}
      }
      if(raw==null)continue
      if(field==='wifi'||field==='meal'){
        const low=String(raw).trim().toLowerCase()
        if(/^(true|yes|y|1|available|free|paid|has|有)$/i.test(low)||/\b(wifi|wi-fi|meal|snack|hot|breakfast|lunch|dinner|refreshment|catering)\b/.test(low))facts[field]=true
        else if(/^(false|no|n|0|none|unavailable|null|无)$/i.test(low))facts[field]=false
        continue
      }
      const v=String(raw).trim()
      if(field==='temp'){
        const m=/^(-?\d{1,3}(?:\.\d+)?)\s*(?:°[Cc]?|℃)?$/.exec(v)
        if(!m)continue
        const n=parseFloat(m[1])
        if(n>=-100&&n<=70)facts.temp=n
        continue
      }
      if(field==='visibility'){
        const m=/^[<>≥≤~\s]*(\d{1,6}(?:\.\d+)?)\s*(km|m|км|м|米|公里)?$/i.exec(v)
        if(!m)continue
        const base=parseFloat(m[1])
        const unit=(m[2]||'').toLowerCase()
        const meters=['km','км','公里'].includes(unit)?base*1000:base
        if(meters>=0&&meters<=100000)facts.visibility=Math.round(meters*10)/10
        continue
      }
      if(field==='wind'){
        const keyIsMps=['windspeedmps','windmps','wind_mps'].includes(matchedKey)
        const m=/(\d{1,3}(?:\.\d+)?)\s*(m\/s|mps|km\/h|kph|kt|kts|knots|м\/с|км\/ч|米\/秒)?/i.exec(v)
        const pure=/^\d{1,3}(?:\.\d+)?$/.test(v)
        if(!m)continue
        const unit=(m[2]||'').toLowerCase()
        if(!unit&&!(keyIsMps&&pure))continue
        const base=parseFloat(m[1])
        const mps=['km/h','kph','км/ч'].includes(unit)?base/3.6:['kt','kts','knots'].includes(unit)?base*0.514444:base
        if(mps>=0&&mps<=120)facts.wind=Math.round(mps*10)/10
        continue
      }
      if(field==='cancelRisk'||field==='advisoryRisk'){
        const low=v.toLowerCase()
        if(/^(low|no|none|normal|0|低|无|正常)$/.test(low))facts[field]=0
        else if(/^(medium|mid|moderate|1|中|中等)$/.test(low))facts[field]=1
        else if(/^(high|severe|2|高)$/.test(low))facts[field]=2
        continue
      }
      if(!/^-?\d{1,6}(\.\d+)?%?$/.test(v)||v.endsWith('%')&&field!=='rate'&&field!=='remoteStand')continue
      const n=parseFloat(v)
      if((field==='rate'||field==='remoteStand')&&n>=0&&n<=100)facts[field]=n<=1&&!v.endsWith('%')?Math.round(n*1000)/10:n
      else if(field==='comfort'&&n>=0&&n<=100)facts.comfort=n
      else if(field!=='rate'&&field!=='remoteStand'&&field!=='comfort'&&n>=0)facts[field]=n
    }
    for(const k of vfFactContainers)if(obj[k]!=null)visit(obj[k],depth+1)
  }
  const {structured,textRoots}=vfCollectRoots(result)
  for(const r of structured)visit(r)
  if(!Object.keys(facts).length)for(const r of textRoots)visit(r)
  return facts
}
function vfCollectRoots(result){
  const structured=[]
  if(result?.structuredContent&&typeof result.structuredContent==='object')structured.push(result.structuredContent)
  const textRoots=[]
  if(Array.isArray(result?.content)){
    for(const b of result.content){
      if(typeof b?.text==='string'){
        const parsed=parseVariFlightText(b.text)
        if(parsed&&typeof parsed==='object')textRoots.push(parsed)
      }
    }
  }
  return {structured,textRoots}
}
const vfNum=(obj,keys)=>{
  for(const k of keys){
    const raw=obj?.[k]
    if(raw==null||raw==='')continue
    const n=typeof raw==='number'?raw:Number(String(raw).trim())
    if(Number.isFinite(n))return n
  }
  return null
}
const vfStr=(obj,keys)=>{
  for(const k of keys){
    if(typeof obj?.[k]==='string'||typeof obj?.[k]==='number'){
      const s=short(String(obj[k]),220)
      if(s)return s
    }
  }
  return ''
}
const vfClock=raw=>{
  const m=/(?:^|[T\s])([01]\d|2[0-3]):([0-5]\d)(?::\d{2})?/.exec(String(raw||''))
  return m?`${m[1]}:${m[2]}`:''
}
const vfIsoDate=raw=>{
  const m=/\b(20\d{2}-\d{2}-\d{2})\b/.exec(String(raw||''))
  return m?m[1]:''
}
const vfEpochClock=(rawNum,code)=>{
  if(!Number.isFinite(rawNum)||rawNum<=946684800)return null
  const ms=rawNum<10000000000?Math.round(rawNum*1000):Math.round(rawNum)
  const resolvedZone=code&&iata.test(code)?airportZone(code):null
  const zone=resolvedZone||'UTC'
  try{
    const parts=Object.fromEntries(new Intl.DateTimeFormat('en-CA',{timeZone:zone,hourCycle:'h23',year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit'}).formatToParts(ms).map(p=>[p.type,p.value]))
    return {date:`${parts.year}-${parts.month}-${parts.day}`,clock:`${parts.hour}:${parts.minute}${resolvedZone?'':' UTC'}`}
  }catch{return null}
}
const vfStrictCoord=v=>{
  if(v==null||typeof v==='boolean'||typeof v==='object')return NaN
  if(typeof v==='string'&&!v.trim())return NaN
  return Number(v)
}
export function normalizeInsightStatusKey(raw){
  const s=String(raw||'').trim().toLowerCase()
  if(!s)return ''
  if(/cancel|取消|отмен/.test(s))return 'cancelled'
  if(/divert|备降|返航|запасн/.test(s))return 'diverted'
  if(/delay|延误|задерж/.test(s))return 'delayed'
  if(/board|登机|посадк/.test(s))return 'boarding'
  if(/arr|land|到达|降落|приз|приб/.test(s))return 'landed'
  if(/dep|air|flight|route|起飞|飞行|полёт|вылет/.test(s))return 'departed'
  if(/sched|plan|计划|распис|on time/.test(s))return 'scheduled'
  return ''
}
function vfReadTrack(result){
  const rawPoints=[]
  const addPoint=(lat,lon,altM,spdKmh,time)=>{
    if(!Number.isFinite(lat)||!Number.isFinite(lon)||lat<-90||lat>90||lon<-180||lon>180)return
    if(Math.abs(lat)<0.0001&&Math.abs(lon)<0.0001)return
    const altitudeM=Number.isFinite(altM)&&altM>=-500&&altM<=20000?Math.round(altM*10)/10:null
    const speedKmh=Number.isFinite(spdKmh)&&spdKmh>=0&&spdKmh<=1500?Math.round(spdKmh*10)/10:null
    rawPoints.push({lat:Math.round(lat*10000)/10000,lon:Math.round(lon*10000)/10000,...(altitudeM!=null?{altitudeM}:{}),...(speedKmh!=null?{speedKmh}:{}),...(time?{time:time.slice(0,24)}:{})})
  }
  const visit=(node,depth=0)=>{
    if(!node||typeof node!=='object'||depth>6||rawPoints.length>=4000)return
    if(Array.isArray(node)){for(const item of node)visit(item,depth+1);return}
    if(String(node.type||'').toLowerCase()==='linestring'&&Array.isArray(node.coordinates)){
      for(const c of node.coordinates){
        if(Array.isArray(c)&&c.length>=2){
          const lon=vfStrictCoord(c[0]),lat=vfStrictCoord(c[1])
          const alt=c.length>=3?vfStrictCoord(c[2]):null
          addPoint(lat,lon,Number.isFinite(alt)?alt:null,null,'')
        }
      }
      return
    }
    const coordStr=vfStr(node,['coordinates','trackLine','line'])
    if(coordStr&&coordStr.includes(',')){
      const pairs=coordStr.split(/[;|\s]+/).map(s=>s.trim()).filter(s=>s.includes(','))
      if(pairs.length>=2){
        for(const p of pairs){
          const parts=p.split(',')
          if(parts.length>=2){
            const lon=vfStrictCoord(parts[0]),lat=vfStrictCoord(parts[1])
            const alt=parts.length>=3?vfStrictCoord(parts[2]):null
            addPoint(lat,lon,Number.isFinite(alt)?alt:null,null,'')
          }
        }
        if(rawPoints.length)return
      }
    }
    const lat=vfNum(node,['lat','latitude','Lat','Latitude','fLatitude','flati','y'])
    const lon=vfNum(node,['lon','lng','longitude','Lon','Lng','Longitude','fLongitude','flong','x'])
    if(lat!=null&&lon!=null){
      const altDirect=vfNum(node,['altitudeM','altM','altitudeMeters','height','heightM','fHeight','altitude','alt','h'])
      const altFt=altDirect==null?vfNum(node,['altitudeFt','altFt','altitudeFeet']):null
      const altM=altDirect!=null?altDirect:altFt!=null?altFt*0.3048:null
      const spdDirect=vfNum(node,['speedKmh','groundSpeedKmh','speed','fSpeed','spd','gs','groundSpeed','v'])
      const spdKt=spdDirect==null?vfNum(node,['speedKt','groundSpeedKt','knots']):null
      const spdKmh=spdDirect!=null?spdDirect:spdKt!=null?spdKt*1.852:null
      const rawT=vfStr(node,['time','timestamp','updateTime','fTime','at','utcTime'])
      const ep=vfEpochClock(vfNum(node,['timestamp','time','updateTime','updatetime']),'')
      addPoint(lat,lon,altM,spdKmh,vfClock(rawT)||ep?.clock||rawT.slice(0,16))
      return
    }
    for(const k of ['item','entity','detail','lines','flight_flow','points','track','tracks','trackList','trackDetail','path','positions','geometry','features','data','result','results','items','list'])visit(node[k],depth+1)
  }
  const {structured,textRoots}=vfCollectRoots(result)
  for(const r of structured)visit(r)
  if(!rawPoints.length)for(const r of textRoots)visit(r)
  if(!rawPoints.length)return null
  const alts=rawPoints.map(p=>p.altitudeM).filter(Number.isFinite)
  const spds=rawPoints.map(p=>p.speedKmh).filter(Number.isFinite)
  const lastTime=[...rawPoints].reverse().find(p=>p.time)?.time||''
  let points=rawPoints
  if(rawPoints.length>120){
    const step=(rawPoints.length-1)/119
    points=Array.from({length:120},(_,i)=>rawPoints[Math.min(rawPoints.length-1,Math.round(i*step))])
  }
  return {
    points,
    totalPoints:rawPoints.length,
    ...(alts.length?{maxAltitudeM:Math.round(Math.max(...alts))}:{}),
    ...(spds.length?{maxSpeedKmh:Math.round(Math.max(...spds))}:{}),
    ...(lastTime?{lastTime}:{}),
  }
}
function vfReadFlights(result,{excludeNumber='',excludeCancelled=false,expectedFrom='',expectedTo='',expectedDate='',excludeDisruptedOrFlown=false}={}){
  const excludeNorm=canonical(excludeNumber)
  const expFrom=String(expectedFrom||'').trim().toUpperCase()
  const expTo=String(expectedTo||'').trim().toUpperCase()
  const expDate=String(expectedDate||'').trim().slice(0,10)
  const found=[]
  const visit=(node,depth=0)=>{
    if(!node||typeof node!=='object'||depth>6||found.length>=64)return
    if(Array.isArray(node)){for(const item of node)visit(item,depth+1);return}
    const isRotationEnvelope=Boolean(node.currentFlight||node.predecessorFlights||node.successorFlights)
    const num=isRotationEnvelope?'':canonical(vfStr(node,['FlightNo','flightNo','fnum','flightNumber','flight_no','number','flightNum']))
    if(num){
      const from=vfStr(node,['FlightDepcode','departureCode','depCode','dep_code','dep','origin','from','depAirportCode','depAirport','dep_airport','depIata']).toUpperCase()
      const to=vfStr(node,['FlightArrcode','arrivalCode','arrCode','arr_code','arr','destination','to','arrAirportCode','arrAirport','arr_airport','arrIata']).toUpperCase()
      const depRaw=vfStr(node,['FlightDeptimeReadyDate','FlightDeptimeDate','FlightDeptimePlanDate','departureActualTime','departureEstimateTime','departurePlanTime','depTime','dep_time','planDepTime','plan_dep_time','depPlanTime','dep_plan_time','scheduledDepTime','scheduled_dep_time','estDepTime','actualDepTime','departureTime','departure_time','std','etd','atd','scheduledDeparture'])
      const depPlanRaw=vfStr(node,['FlightDeptimePlanDate','departurePlanTime','planDepTime','plan_dep_time','depPlanTime','dep_plan_time','depDate','dep_date','flightDate','flight_date','date','scheduledDeparture'])||depRaw
      const depEpoch=vfEpochClock(vfNum(node,['departureActualTimestamp','departureEstimateTimestamp','departurePlanTimestamp']),from)
      const depPlanEpoch=vfEpochClock(vfNum(node,['departurePlanTimestamp']),from)||depEpoch
      const arrEpoch=vfEpochClock(vfNum(node,['arrivalActualTimestamp','arrivalEstimateTimestamp','arrivalPlanTimestamp']),to)
      const depTime=vfClock(depRaw)||depEpoch?.clock||''
      const depDate=vfIsoDate(depPlanRaw)||depPlanEpoch?.date||''
      const arrTime=vfClock(vfStr(node,['FlightArrtimeReadyDate','FlightArrtimeDate','FlightArrtimePlanDate','arrivalActualTime','arrivalEstimateTime','arrivalPlanTime','arrTime','arr_time','planArrTime','plan_arr_time','arrPlanTime','arr_plan_time','scheduledArrTime','scheduled_arr_time','estArrTime','actualArrTime','arrivalTime','arrival_time','sta','eta','ata','scheduledArrival']))||arrEpoch?.clock||''
      const statusKey=normalizeInsightStatusKey(vfStr(node,['FlightState','flightState','flight_state','flightStatus','flight_status','statusName','status_name','status','state']))
      const airline=vfStr(node,['FlightCompany','airline','carrier','airlineName','airline_name','airlinesName']).slice(0,40)
      const regRaw=vfStr(node,['AircraftNumber','aircraftNumber','aircraft_number','Registration','registration','reg','tailNumber','tail_number','acReg']).toUpperCase()
      const registration=/^[A-Z0-9-]{3,12}$/.test(regRaw)?regRaw:''
      found.push({
        number:num,
        ...(airline?{airline}:{}),
        from:iata.test(from)?from:'',
        to:iata.test(to)?to:'',
        ...(depTime?{depTime}:{}),
        ...(arrTime?{arrTime}:{}),
        ...(statusKey?{statusKey}:{}),
        ...(registration?{registration}:{}),
        _depDate:depDate,
      })
    }
    for(const k of ['predecessorFlights','currentFlight','successorFlights','aircraftFlights','item','entity','detail','flights','flight_list','flightList','candidates','rotation','rotations','rotation_chain','rotationChain','preceding_flights','precedingFlights','preFlights','nextFlights','chain','before','after','inbound','outbound','flightInfo','legs','segments','previous','next','data','result','results','items','list'])visit(node[k],depth+1)
  }
  const {structured,textRoots}=vfCollectRoots(result)
  for(const r of structured)visit(r)
  if(!found.length)for(const r of textRoots)visit(r)
  const seen=new Set()
  return found
    .filter(item=>!excludeNorm||item.number!==excludeNorm)
    .filter(item=>!expFrom||!item.from||item.from===expFrom)
    .filter(item=>!expTo||!item.to||item.to===expTo)
    .filter(item=>!expDate||!item._depDate||item._depDate===expDate)
    .filter(item=>!excludeCancelled||item.statusKey!=='cancelled')
    .filter(item=>!excludeDisruptedOrFlown||!['cancelled','diverted','departed','landed'].includes(item.statusKey))
    .sort((a,b)=>(a.depTime||'99:99').localeCompare(b.depTime||'99:99'))
    .filter(item=>{const k=`${item.number}|${item.from}|${item.to}|${item.depTime||''}`;if(seen.has(k))return false;seen.add(k);return true})
    .slice(0,8)
    .map(({_depDate,...rest})=>rest)
}
export function sanitizeHttpsGuideUrl(raw){
  const trimmed=String(raw||'').trim()
  if(trimmed.length<12||trimmed.length>240||/[\u0000-\u0020\s]/.test(trimmed))return ''
  try{
    const u=new URL(trimmed)
    if(u.protocol!=='https:'||u.username||u.password||!u.hostname||!u.hostname.includes('.'))return ''
    return u.href
  }catch{return ''}
}
function vfReadStrategy(result){
  const lines=[]
  const seen=new Set()
  let guideUrl=''
  const addLine=raw=>{
    const cleaned=String(raw||'')
      .replace(/<(script|style|noscript)\b[^>]*>[\s\S]*?<\/\1>/gi,' ')
      .replace(/<[^>]*>/g,' ')
      .replace(/[\u0000-\u001f]/g,'\n')
    for(const part of cleaned.split('\n')){
      const line=part.replace(/^[#*\-•\s]+/,'').replace(/\s+/g,' ').trim()
      if(line.length<4||line.startsWith('{')||line.startsWith('[')||/^https?:\/\//i.test(line))continue
      if(line.includes('结果数据')||line.includes('"kind":')||/:\s*no data\s*$/i.test(line))continue
      const clipped=line.slice(0,180)
      if(!seen.has(clipped)){seen.add(clipped);lines.push(clipped)}
      if(lines.length>=6)return
    }
  }
  const visit=(node,depth=0)=>{
    if(node==null||depth>5)return
    if(typeof node==='string'){
      if(!guideUrl)guideUrl=sanitizeHttpsGuideUrl(node)
      addLine(node)
      return
    }
    if(typeof node!=='object')return
    if(Array.isArray(node)){for(const item of node)visit(item,depth+1);return}
    if(!guideUrl){
      for(const k of ['url','guideUrl','mapUrl','arrivalMapUrl','link','h5Url','webUrl','strategyUrl','applyUrl','entryCardUrl']){
        const u=sanitizeHttpsGuideUrl(node[k])
        if(u){guideUrl=u;break}
      }
    }
    for(const k of ['item','entity','detail','summary','strategy','arrivalGuide','transferTip','transfer','transport','terminalInfo','checkInGuide','baggageGuide','tips','notice','content','description','text','highlights','items','sections','data','result','results','list'])visit(node[k],depth+1)
  }
  const {structured,textRoots}=vfCollectRoots(result)
  for(const r of structured)visit(r)
  if(!lines.length&&!guideUrl)for(const r of textRoots)visit(r)
  const explicitEmptyJson=[...structured,...textRoots].some(r=>r&&typeof r==='object'&&!Array.isArray(r)&&((Object.hasOwn(r,'item')&&r.item==null)||(Array.isArray(r.items)&&r.items.length===0)))
  if(!lines.length&&!guideUrl&&!explicitEmptyJson&&Array.isArray(result?.content)){
    for(const b of result.content){
      if(typeof b?.text!=='string')continue
      if(!guideUrl){
        const m=/https:\/\/[^\s)"<>]{8,220}/.exec(b.text)
        if(m)guideUrl=sanitizeHttpsGuideUrl(m[0])
      }
      addLine(b.text)
    }
  }
  if(!lines.length&&!guideUrl)return null
  return {highlights:lines.slice(0,6),...(guideUrl?{guideUrl}:{})}
}
function vfReadPayload(result,kind,q){
  if(Object.hasOwn(vfStats,kind))return {facts:vfRead(result,kind)}
  if(kind==='track'||kind==='track_line'){
    const track=vfReadTrack(result)
    const facts=track?{points:track.totalPoints,...(track.maxAltitudeM!=null?{maxAlt:track.maxAltitudeM}:{}),...(track.maxSpeedKmh!=null?{maxSpeed:track.maxSpeedKmh}:{})}:{}
    return {facts,...(track?{track}:{})}
  }
  if(kind==='plan_b')return {facts:{},flights:vfReadFlights(result,{excludeNumber:q.number,excludeCancelled:true,expectedFrom:q.from,expectedTo:q.to,expectedDate:q.date,excludeDisruptedOrFlown:true})}
  if(kind==='rotation'||kind==='rotation_reg')return {facts:{},flights:vfReadFlights(result,{excludeCancelled:false})}
  if(kind==='strategy'){
    const strategy=vfReadStrategy(result)
    return {facts:{},...(strategy?{strategy}:{})}
  }
  return {facts:{}}
}

async function runVariFlightRequest(req,fetcher){
  const runOnce=async()=>{
    const keys=req.keys||[]
    if(!keys.length)return fail(401,'missing_key')
    const start=Math.min(variFlightActiveKeyIdx,keys.length-1)
    const isBoard=Boolean(req.q.board&&req.q.station)
    const isRotation=Boolean(!isBoard&&req.q.reg&&!req.q.number)
    const args=isBoard
      ?{local:req.q.station,out:req.q.event==='arrival'?'1':'0'}
      :isRotation?{aircraftNumber:req.q.reg,date:req.q.date}
        :{fnum:req.q.number,date:req.q.date,...(req.q.from&&req.q.to?{dep:req.q.from,arr:req.q.to}:{})}
    let lastErr=fail(502,'network')
    for(let off=0;off<keys.length;off++){
      const idx=(start+off)%keys.length
      const target=variFlightTarget(keys[idx],req.isMcp===true?true:null)
      if((isBoard||isRotation)&&!target.universal){lastErr=fail(400,'endpoint');continue}
      const toolName=isBoard?'getAirportFlightBoard':isRotation?'getFlightByAircraftNumber':target.toolName
      const kind=req.q.insight
      const body=JSON.stringify(kind==='catalog'?{jsonrpc:'2.0',id:1,method:'tools/list'}:
        {jsonrpc:'2.0',id:1,method:'tools/call',params:kind?{name:vfTools[kind],arguments:vfArguments(req.q)}:{name:toolName,arguments:args}})
      const controller=new AbortController()
      const timer=setTimeout(()=>controller.abort(),25000)
      const sessKey=target.url+'|'+Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(target.clean)))).join('.')
      const callOnce=async(allowInit)=>{
        const sid=variFlightSessions.get(sessKey)
        const headers={[target.authHeader]:target.authValue,'Content-Type':'application/json','Accept':'application/json, text/event-stream'}
        if(sid&&sid!=='__initialized__')headers['Mcp-Session-Id']=sid
        const res=await fetcher(target.url,{
          method:'POST',headers,body,cache:'no-store',credentials:'omit',redirect:'manual',referrerPolicy:'no-referrer',signal:controller.signal
        })
        if(res.type==='opaqueredirect'||res.status>=300&&res.status<400)return {err:fail(502,'redirect')}
        const nextSid=res.headers?.get?.('Mcp-Session-Id')?.trim()
        if(nextSid)variFlightSessions.set(sessKey,nextSid)
        const rawText=await res.text()
        if(allowInit&&![401,403,429].includes(res.status)&&(res.status===400||res.status===404||/session|initialize/i.test(rawText))){
          variFlightSessions.delete(sessKey)
          if(await initVariFlightSession(target,fetcher,controller.signal))return callOnce(false)
        }
        if(!res.ok){
          const status=[400,401,403,404,408,422,429,503,504].includes(res.status)?res.status:502
          return {err:fail(status,'provider',{upstream:res.status})}
        }
        const env=parseVariFlightMcpBody(rawText)
        if(allowInit&&env?.error&&/session|initialize/i.test(String(env.error.message||''))){
          variFlightSessions.delete(sessKey)
          if(await initVariFlightSession(target,fetcher,controller.signal))return callOnce(false)
        }
        if(!env||env.error||!env.result||env.result.isError)return {err:fail(502,'format')}
        return {result:env.result}
      }
      try{
        const out=await callOnce(true)
        if(out.err){lastErr=out.err;continue}
        if(off>0)variFlightActiveKeyIdx=idx
        if(kind==='catalog'){
          const plans={}
          const rawTools=Array.isArray(out.result.tools)?out.result.tools:[]
          for(const [key,name] of Object.entries(vfTools)){
            const plan=vfPlan(key,rawTools.find(t=>t?.name===name)?.inputSchema)
            if(plan)plans[key]=plan
          }
          const allowlisted=[...new Set(rawTools.map(t=>typeof t?.name==='string'?t.name:'').filter(name=>MCP_SAFE_ALLOWLIST.has(name)))]
          return success({plans,catalog:{total:rawTools.length,tools:allowlisted}})
        }
        if(kind)return success(vfReadPayload(out.result,kind,req.q))
        const found=collectVariFlightRows(out.result)
        return success({rows:mapVariFlightRows(found,req.q,target.universal?'VariFlight MCP':'VariFlight'),count:found.length})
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
  if(provider==='variflight'||provider==='variflight_mcp'){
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
