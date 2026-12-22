import {canonical,parseFlights,oagQuery,mergeFacts} from './normalize.mjs'
import {flight} from './model.mjs'
export {canonical,parseFlights,mergeFacts,parseFlights as parseOag}
const base='https://staging-skyobs-backend-9g2i.encr.app/flight/'
const options=()=>({redirect:'error',credentials:'omit',cache:'no-store',referrerPolicy:'no-referrer',signal:AbortSignal.timeout(15000)})
export async function available(fetcher=fetch){
  try{
    const r=await fetcher(base+'health',options())
    const data=await r.json()
    return r.ok&&['0.7.3','0.7.4','0.7.5'].includes(data.version)&&data.personalOag===true
  }catch{return false}
}
export async function encoreCall(path,body,key='',fetcher=fetch){
  if(!['search','subscriptions'].includes(path)||key&&(path!=='search'||body.initData))return [400]
  try{
    const headers={'Content-Type':'application/json'}
    if(key)headers['X-SkyObs-OAG']=key
    const r=await fetcher(base+path,{...options(),method:'POST',headers,body:JSON.stringify(body)})
    if(!r.ok){
      const issue=await r.json().catch(()=>({}))
      return [r.status,undefined,issue?.error]
    }
    const {data}=await r.json()
    return Array.isArray(data)?[200,data]:[502]
   }catch(e){return [503,undefined,e.name==='TimeoutError'?'timeout':'network']}
}
let cache=new Map(),calls=[]
export function resetCache(){cache=new Map();calls=[]}
async function request(input,q,fetcher,now){
  const {key,number,date,from,to,initData}=input
  try{
    if(key&&!input.proxy){
      const r=await fetcher('https://api.oag.com/flight-instances/?'+q,{...options(),headers:{'Subscription-Key':key}})
      if(!r.ok)return [r.status]
      const raw=await r.json()
      return Array.isArray(raw?.data)?[200,parseFlights(raw,input,now)]:[502]
    }
    const [status,data,reason]=await encoreCall('search',{number,date,from,to,initData:key?undefined:initData},key,fetcher)
    if(status!==200)return [status,undefined,reason]
    const rows=data.slice(0,15).flatMap(r=>{
      try{
      const core=flight(r)
      if(!['AeroDataBox','OAG'].includes(r.source)||key&&r.source!=='OAG'||typeof r.status!=='string')throw Error()
      const row={...core,model:String(r.model||'').slice(0,48),registration:String(r.registration||"").slice(0,12),status:r.status,source:r.source,gate:String(r.gate||''),updated:now}
      for(const k of ['checkIn','baggage','departureTerminal'])row[k]=String(r[k]||'').slice(0,12)
      for(const name of ['dep','arr'])if(Number.isSafeInteger(r[name]?.time))row[name]={time:r[name].time,actual:r[name].actual===true}
      return [row]
      }catch{return []}
    })
    if(data.length&&!rows.length)return [502,undefined,"format"]
    return [200,rows.filter(r=>(!from||r.from===from)&&(!to||r.to===to)&&(!number||canonical(number)===canonical(r.number)))]
   }catch(e){return [503,undefined,e.name==='TimeoutError'?'timeout':'network']}
}
export async function lookup(input,fetcher=fetch,now=Date.now()){
  const q=oagQuery(input)
  if(!q)return [400]
  if(!input.key&&!input.initData)return [401]
  calls=calls.filter(t=>t>now-60000)
  if(calls.length>=5)return [429]
  const store=cache
  for(const [id,item] of store)if(item.until<=now)store.delete(id)
  const id=JSON.stringify([String(q),input.proxy===true,input.key||input.initData,!!input.key])
  if(store.has(id)){const result=await store.get(id).promise;return store===cache?result:[409]}
  calls.push(now)
  const promise=request(input,q,fetcher,now)
  store.set(id,{promise,until:now+60000})
  const result=await promise
  if(result[0]!==200)store.delete(id)
  return store===cache?result:[409]
}
