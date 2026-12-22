import {run} from '@encore.dev/sdk'
import {secret} from '@encore.dev/sdk/config'
import {IDEMPOTENCY_KEY_HEADER} from '@encore.dev/sdk/cron'
import {Hono} from 'hono'
import {bodyLimit} from 'hono/body-limit'
import {telegramUser} from './telegram.js'
import {query,Problem,departures,searchFlights,searchYandex} from './flight.js'
import {limit,manage,poll} from './subscriptions.js'

const bot=secret('BotToken'),users=secret('AllowedTelegramIds')
const rapid=secret('RapidApiKey'),oag=secret('OagKey'),yandex=secret('YandexKey')
const optional=(get:()=>string)=>{try{return get().trim()}catch{return ''}}
const allowed=()=>new Set(optional(()=>users()).split(',').map(x=>x.trim()).filter(x=>/^\d+$/.test(x)))
const keys=()=>({rapid:optional(()=>rapid()),oag:optional(()=>oag())})
const app=new Hono()
app.use('/flight/*',bodyLimit({maxSize:16384}))
app.use('/flight/*',async(c,next)=>{
  const origin=c.req.header('Origin')
  if(origin&&origin!=='https://skyobs.pages.dev')return c.json({error:'origin'},403)
  c.header('Cache-Control','no-store')
  await next()
})
app.get('/flight/health',c=>c.json({version:'0.7.5',publicSky:true,personalOag:true,personalYandex:true}))
app.post('/flight/:method',async c=>{
  if(!c.req.header('content-type')?.startsWith('application/json'))return c.json({error:'json'},400)
  const body=await c.req.json().catch(()=>null)
  if(!body||typeof body!=='object'||Array.isArray(body)||'key' in body)return c.json({error:'invalid_request'},400)
  const method=c.req.param('method')
  const personal=c.req.header('X-SkyObs-OAG')
  const stationKey=c.req.header('X-SkyObs-Yandex')
  if(stationKey!==undefined){
    if(method!=='departures'||personal!==undefined||body.initData||!/^[-a-zA-Z0-9_.]{8,256}$/.test(stationKey))throw new Problem(400,'credential')
    await limit('personal',60)
    return c.json(await departures(body.station,body.date,stationKey))
  }
  if(personal!==undefined){
    if(method!=='search'||body.initData||!/^[-a-zA-Z0-9_.]{8,256}$/.test(personal))throw new Problem(400,'credential')
    const input=query(body)
    await limit('personal',60)
    return c.json({data:await searchFlights(input,{oag:personal})})
  }
  if(method==='position'){
    if(typeof body.hex!=='string'||!/^[0-9a-f]{6}$/i.test(body.hex)||body.initData)throw new Problem(400,'hex')
    const hex=body.hex.toLowerCase()
    await limit('sky',5)
    const response=await fetch('https://opensky-network.org/api/states/all?extended=1&icao24='+hex,
      {redirect:'error',signal:AbortSignal.timeout(7500)})
    if(!response.ok)throw new Problem(response.status===429?429:502,'sky_'+response.status)
    const raw=await response.json()
    if(raw.states!==null&&!Array.isArray(raw.states))throw new Problem(502,'format')
    const match=raw.states?.find((v:unknown[])=>Array.isArray(v)&&v[0]===hex)
    return c.json({states:match?[match]:null})
  }
  const id=telegramUser(body.initData,optional(()=>bot()))
  if(!id)throw new Problem(401,'telegram')
  if(!allowed().has(id))throw new Problem(403,'access')
  if(method==='subscriptions'){
    if(body.action==='add'&&!optional(()=>oag())&&!optional(()=>rapid()))throw new Problem(503,'source_unconfigured')
    await limit('manage:'+id,20)
    return c.json({data:await manage(id,body)})
  }
  if(method!=='search'&&method!=='search-yandex')throw new Problem(404,'endpoint')
  const input=query(body)
  await limit('user:'+id)
  await limit('daily',200,86400000)
  return c.json({data:method==='search'?await searchFlights(input,keys()):await searchYandex(input,optional(()=>yandex()))})
})
app.post('/internal/poll',async c=>{
  if(!c.req.header(IDEMPOTENCY_KEY_HEADER))return c.notFound()
  await poll(optional(()=>bot()),keys(),allowed())
  return c.json({ok:true})
})
app.onError((err,c)=>err instanceof Problem?c.json({error:err.reason},err.status):c.json({error:'unavailable'},503))
await run(app)
