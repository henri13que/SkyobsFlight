import {canonical,parseFlights,oagQuery} from './normalize.mjs'
export type Query={number?:string,date:string,from?:string,to?:string}
export type Credentials={rapid?:string,oag?:string,yandex?:string}
export class Problem extends Error {
  constructor(readonly status:400|401|403|404|409|429|502|503|504,public reason:string){super(reason)}
}
export function query(body: Record<string,unknown>):Query{
  for(const k of ['date','number','from','to'])if(body[k]!=null&&(typeof body[k]!=='string'||body[k].length>16))throw new Problem(400,'input')
  const q={number:canonical(body.number),date:String(body.date||''),from:String(body.from||'').toUpperCase(),to:String(body.to||'').toUpperCase()}
  if(!oagQuery(q)||q.from&&q.from===q.to)throw new Problem(400,'input')
  return q
}
async function get(fetcher:typeof fetch,url:string,headers:Record<string,string>){
  try{
    const res=await fetcher(url,{headers,redirect:'error',cache:'no-store',signal:AbortSignal.timeout(4500)})
    if(!res.ok)throw new Problem(res.status===429?429:res.status===401||res.status===403?403:502,'provider_'+res.status)
    return await res.json()
  }catch(e){
    if(e instanceof Problem)throw e
    throw new Problem(e instanceof Error&&e.name==='TimeoutError'?504:502,'upstream')
  }
}
export async function searchFlights(input:Query,keys:Credentials,fetcher:typeof fetch=fetch){
  const q=query({...input})
  const providers=q.number&&keys.rapid?['rapid','oag']:['oag']
  let failure:Problem|undefined,attempted=false
  for(const provider of providers){
    const rapid=provider==='rapid',key=rapid?keys.rapid:keys.oag
    if(!key)continue
    attempted=true
    try{
      const raw=rapid?await get(fetcher,'https://aerodatabox.p.rapidapi.com/flights/number/'+q.number+'/'+q.date,
        {'X-RapidAPI-Key':key,'X-RapidAPI-Host':'aerodatabox.p.rapidapi.com'}):
        await get(fetcher,'https://api.oag.com/flight-instances/?'+oagQuery(q),{'Subscription-Key':key})
      const entries=rapid?raw:raw?.data
      if(!Array.isArray(entries))throw new Problem(502,'format')
      const rows=parseFlights(entries.map(x=>({...x,sourceProvider:rapid?'AeroDataBox':'OAG'})),q)
      if(rows.length)return rows
      if(entries.length&&!entries.some(x=>x?.departure?.airport))throw new Problem(502,'format')
    }catch(e){failure=e instanceof Problem?e:new Problem(502,'upstream')}
  }
  if(!attempted)throw new Problem(503,'source_unconfigured')
  if(failure)throw failure
  return []
}
export async function departures(station:unknown,date:unknown,key:string,fetcher:typeof fetch=fetch){
  if(typeof station!=='string'||!/^[A-Z]{3}$/.test(station)||typeof date!=='string'||!oagQuery({from:station,date}))throw new Problem(400,'station')
  const params=new URLSearchParams({system:'iata',transport_types:'plane',event:'departure',station,date})
  const raw=await get(fetcher,'https://api.rasp.yandex-net.ru/v3.0/schedule/?'+params,{Authorization:key})
  if(!Array.isArray(raw?.schedule))throw new Problem(502,'format')
  return {schedule:raw.schedule.slice(0,500).map((x:any)=>({
    departure:x?.departure,thread:{number:x?.thread?.number,title:x?.thread?.title}
  }))}
}
export async function searchYandex(input:Query,key:string,fetcher:typeof fetch=fetch){
  const q=query({...input})
  if(!q.from||!q.to||q.number)throw new Problem(400,'route')
  if(!key)throw new Problem(503,'source_unconfigured')
  const params=new URLSearchParams({from:q.from,to:q.to,date:q.date,transport_types:'plane',system:'iata'})
  const raw=await get(fetcher,'https://api.rasp.yandex-net.ru/v3.0/search/?'+params,{Authorization:key})
  if(!Array.isArray(raw?.segments))throw new Problem(502,'format')
  return raw.segments.slice(0,50).map((x:any)=>({number:x.thread?.number,from:q.from,to:q.to,departure:x.departure,arrival:x.arrival,source:'Яндекс Расписания'}))
}
