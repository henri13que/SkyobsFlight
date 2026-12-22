import {Database} from '@encore.dev/sdk/storage/postgres'
import {CronJob} from '@encore.dev/sdk/cron'
import {Problem,query,searchFlights,type Credentials} from './flight.js'
import {snapshot,describe} from './changes.js'

const db=new Database('skyobs',{migrations:'./migrations'})
new CronJob('poll-subscriptions',{path:'/internal/poll',every:'10m'})

export async function limit(id:string,max=5,period=60000){
  const now=Date.now(),slot=Math.floor(now/period)
  const key=id+':'+slot
  const r=await db.queryRow`INSERT INTO usage_limits VALUES(${key},1,${now+period})
    ON CONFLICT(bucket) DO UPDATE SET hits=usage_limits.hits+1 RETURNING hits`
  if(!r||r.hits>max)throw new Problem(429,'quota')
}
export async function manage(id:string,b:Record<string,unknown>){
  const now=Date.now()
  if(b.action==='stop'){
    await db.exec`DELETE FROM subscriptions WHERE user_id=${id}`
    return []
  }
  if(b.action==='list'){
    const list=await db.queryAll`SELECT leg FROM subscriptions WHERE user_id=${id} AND expires>${now} ORDER BY departure`
    return list.map(x=>x.leg)
  }
  const q=query(b),departure=Number(b.departure),arrival=Number(b.arrival)
  if(!q.number||!q.from||!q.to||![departure,arrival].every(Number.isSafeInteger)||arrival<=departure||
    arrival-departure>86400000||arrival+10800000<now||departure>now+366*86400000||
    Math.abs(Date.parse(q.date)-departure)>2*86400000)throw new Problem(400,'leg')
  const leg=[q.number,q.from,q.to,q.date,departure].join('/')
  if(b.action==='remove')await db.exec`DELETE FROM subscriptions WHERE user_id=${id} AND leg=${leg}`
  else if(b.action==='add'){
    const added=await db.queryRow`INSERT INTO subscriptions(user_id,leg,query_data,departure,expires,next_check)
        SELECT ${id},${leg},${JSON.stringify(q)},${departure},${arrival+10800000},${departure-86400000}
        WHERE (SELECT count(*) FROM subscriptions WHERE user_id=${id} AND expires>${now}) < 10
        ON CONFLICT(user_id,leg) DO UPDATE SET expires=EXCLUDED.expires RETURNING leg`
    if(!added)throw new Problem(429,'subscription_limit')
  }else throw new Problem(400,'action')
  return [leg]
}
export async function poll(token:string,keys:Credentials,allowed:Set<string>){
  const now=Date.now()
  await db.exec`DELETE FROM subscriptions WHERE expires<=${now}`
  await db.exec`DELETE FROM usage_limits WHERE expires<=${now}`
  if(!token||!allowed.size||(!keys.oag&&!keys.rapid))return
  const jobs=await db.queryAll`UPDATE subscriptions SET next_check=${now+540000} WHERE (user_id,leg) IN
    (SELECT user_id,leg FROM subscriptions WHERE next_check<=${now} ORDER BY next_check LIMIT 10 FOR UPDATE SKIP LOCKED)
    RETURNING *`
  const cache=new Map<string,Promise<any[]>>()
  for(const job of jobs){
    if(!allowed.has(job.user_id))continue
    try{
      if(!cache.has(job.leg)){
        await limit('daily',200,86400000)
        cache.set(job.leg,searchFlights(JSON.parse(job.query_data),keys))
      }
      const flight=(await cache.get(job.leg))?.find(x=>x.departure===Number(job.departure))
      if(!flight)continue
      const value=snapshot(flight,job.snapshot)
      if(value===job.snapshot)continue
      const active=await db.queryRow`SELECT leg FROM subscriptions WHERE user_id=${job.user_id} AND leg=${job.leg}`
      if(!active)continue
      const response=await fetch('https://api.telegram.org/bot'+token+'/sendMessage',{
        method:'POST',headers:{'Content-Type':'application/json'},redirect:'error',signal:AbortSignal.timeout(5000),
        body:JSON.stringify({chat_id:job.user_id,text:describe(flight,value)})})
      if(response.status===403)await manage(job.user_id,{action:'stop'})
      else if(response.ok&&(await response.json()).ok)await db.exec`UPDATE subscriptions SET snapshot=${value} WHERE user_id=${job.user_id} AND leg=${job.leg}`
    }catch{console.warn('Subscription update deferred')}
  }
}
