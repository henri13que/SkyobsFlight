// Monthly live check: one data request per source, run by .github/workflows/providers.yml.
// The repository and its logs are public. Print only a source name, an HTTP code and a fixed phrase,
// never a key, an address, an exception text or anything a provider sent.
import {pathToFileURL} from 'node:url'
import {personalRequest} from '../skyguard-web/personal-api.mjs'
import {parseFavtHtml} from '../skyguard-web/favt.mjs'

const aircraft='4baa1a'
const reasons={provider:'отказ источника',format:'ответ изменил формат',timeout:'нет ответа вовремя',network:'нет связи',
  redirect:'адрес источника изменился',empty:'пустой ответ',credential:'ключ записан с ошибкой'}

async function get(fetcher,url,options={}){
  const res=await fetcher(url,{redirect:'manual',signal:AbortSignal.timeout(20000),...options})
  if(res.status>=300&&res.status<400)return {status:502,error:'redirect'}
  if(!res.ok)return {status:res.status,error:'provider'}
  if(res.status===204)return {status:204,error:'empty'}
  return {status:200,res}
}
async function json(fetcher,url,valid,options){
  const answer=await get(fetcher,url,options)
  if(answer.error)return answer
  let body
  try{body=await answer.res.json()}catch{return {status:200,error:'format'}}
  return valid(body)?{status:200,body}:{status:200,error:'format'}
}

// personalRequest also asks Yandex for its banner. That second request is not needed here.
const single=fetcher=>{
  let used=false
  return (...args)=>{
    if(used)return Promise.resolve(new Response(null,{status:404}))
    used=true
    return fetcher(...args)
  }
}
const personal=(provider,args,key,fetcher)=>personalRequest(provider,args,key,single(fetcher))
const oag=(fetcher,path,params,key,valid)=>
  json(fetcher,'https://api.oag.com/'+path+'/?'+new URLSearchParams({...params,Limit:'1',version:'v1'}),valid,{headers:{'Subscription-Key':key}})
const hasPlanes=b=>Array.isArray(b?.ac)

export const sources=[
  {name:'adsb.lol',secrets:[],run:c=>personal('adsb',{hex:aircraft},'',c.fetcher)},
  {name:'adsb.fi',secrets:[],run:c=>json(c.fetcher,'https://opendata.adsb.fi/api/v2/hex/'+aircraft,hasPlanes)},
  {name:'Open-Meteo',secrets:[],run:c=>json(c.fetcher,
    'https://api.open-meteo.com/v1/forecast?latitude=41.26&longitude=28.74&current=temperature_2m',b=>Number.isFinite(b?.current?.temperature_2m))},
  {name:'Росавиация (Telegram)',secrets:[],run:async c=>{
    const answer=await get(c.fetcher,'https://t.me/s/favt_info')
    if(answer.error)return answer
    return parseFavtHtml(await answer.res.text()).length?answer:{status:200,error:'format'}
  }},
  {name:'OAG Flight Info',secrets:['OAG_FLIGHT_INFO_KEY'],run:(c,key)=>personal('oag',{number:'TK1',date:c.day(0)},key,c.fetcher)},
  {name:'OAG Connections',secrets:['OAG_CONNECTIONS_KEY'],run:(c,key)=>oag(c.fetcher,'flight-connections',
    {DepartureDate:c.day(1),DepartureAirport:'AMS',ArrivalAirport:'SIN',Service:'p'},key,b=>!!(b?.data?.[0]?.leg1&&b.data[0].leg2))},
  {name:'OAG Master Data',secrets:['OAG_MASTER_DATA_KEY'],run:(c,key)=>oag(c.fetcher,'carriers',
    {CarrierCode:'AF',CodeType:'IATA'},key,b=>Array.isArray(b?.data)?b.data.length>0:Array.isArray(b)&&b.length>0)},
  {name:'AeroDataBox',secrets:['AERODATABOX_KEY'],run:(c,key)=>personal('rapid',{number:'TK1',date:c.day(0)},key,c.fetcher)},
  {name:'Яндекс Расписания',secrets:['YANDEX_KEY'],run:(c,key)=>personal('yandex',{station:'SVO',date:c.day(0)},key,c.fetcher)},
  {name:'VariFlight',secrets:['VARIFLIGHT_KEY'],run:(c,key)=>personal('variflight',{number:'CA981',date:c.day(0)},key,c.fetcher)},
  {name:'OpenSky',secrets:['OPENSKY_CLIENT_ID','OPENSKY_CLIENT_SECRET'],run:async(c,id,secret)=>{
    const login=await json(c.fetcher,'https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token',
      b=>typeof b?.access_token==='string',
      {method:'POST',body:new URLSearchParams({grant_type:'client_credentials',client_id:id,client_secret:secret})})
    return login.error?login:personal('sky',{hex:aircraft},login.body.access_token,c.fetcher)
  }},
]

/** 429 proves that the address and the key work, so a used up quota is not a failure. */
export function verdict(result){
  const code=Number.isInteger(result?.upstream)?result.upstream:Number.isInteger(result?.status)?result.status:0
  if(code===429)return {state:'ok',text:'отвечает, лимит исчерпан (429)'}
  if(!result?.error)return {state:'ok',text:'отвечает'}
  if(code===401||code===403)return {state:'fail',text:`ключ не принят или нет доступа (${code})`}
  const reason=Object.hasOwn(reasons,result.error)?reasons[result.error]:'сбой проверки'
  return {state:'fail',text:result.error==='provider'&&code?`${reason} (${code})`:reason}
}

export async function checkSources(env,fetcher=fetch,now=Date.now()){
  const context={fetcher,day:n=>new Date(now+n*86400000).toISOString().slice(0,10)}
  const rows=[]
  for(const source of sources){
    const values=source.secrets.map(name=>(env[name]||'').trim())
    if(values.some(v=>!v)){
      rows.push({name:source.name,state:'skip',text:'пропущен, нет '+source.secrets.filter((_,i)=>!values[i]).join(', ')})
      continue
    }
    let result
    try{result=await source.run(context,...values)}
    catch(e){result={error:e?.name==='TimeoutError'?'timeout':'network'}}
    rows.push({name:source.name,...verdict(result)})
  }
  return rows
}

if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  const rows=await checkSources(process.env)
  const mark={ok:'✓',skip:'–',fail:'✗'}
  for(const row of rows){
    console.log(`${mark[row.state]} ${row.name}: ${row.text}`)
    if(row.state==='fail')console.log(`::error::${row.name}: ${row.text}`)
  }
  if(rows.some(r=>r.state==='fail'))process.exitCode=1
}
