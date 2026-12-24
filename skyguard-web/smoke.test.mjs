import test from 'node:test'
import assert from 'node:assert/strict'
import {checkSources,sources,verdict} from '../smoke/providers.mjs'

// The live check itself never runs here: every request goes to a stub.
const secret='SECRETKEY0123456789'
const env=Object.fromEntries(sources.flatMap(s=>s.secrets).map(name=>[name,secret]))
const now=Date.parse('2026-12-24T12:00:00Z')

test('a used up quota passes, a rejected key fails, a missing key is skipped',async()=>{
  const limited=await checkSources(env,async()=>new Response('{}',{status:429}),now)
  assert.deepEqual(limited.map(r=>r.state),sources.map(()=>'ok'))
  const rejected=await checkSources(env,async()=>new Response('{}',{status:401}),now)
  assert.ok(rejected.every(r=>r.state==='fail'))
  const bare=await checkSources({},async()=>new Response('{}',{status:429}),now)
  assert.deepEqual(bare.map(r=>r.state),sources.map(s=>s.secrets.length?'skip':'ok'))
})

test('one data request per source',async()=>{
  const urls=[]
  await checkSources(env,async url=>{
    urls.push(String(url))
    if(String(url).includes('openid-connect'))return Response.json({access_token:secret})
    if(String(url).includes('rasp.yandex'))return Response.json({schedule:[{departure:'2026-12-24T10:00:00+03:00',thread:{number:'SU 1',title:'A'}}]})
    return new Response('{}',{status:500})
  },now)
  const data=urls.filter(u=>!u.includes('openid-connect'))
  assert.equal(data.length,sources.length)
  assert.equal(new Set(data).size,sources.length)
})

test('the public log never shows a key, a response or an exception text',async()=>{
  const echo='RAWBODY '+secret
  for(const fetcher of [
    async()=>new Response(echo,{status:200}),
    async()=>new Response(echo,{status:500}),
    async()=>Response.json({access_token:secret,error:echo,data:[echo]}),
    async()=>{throw new Error(echo)},
  ]){
    const text=JSON.stringify(await checkSources(env,fetcher,now))
    assert.ok(!text.includes(secret)&&!text.includes('RAWBODY'),text)
  }
  assert.ok(!verdict({error:echo}).text.includes(secret))
})
