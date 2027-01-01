import test from 'node:test'
import assert from 'node:assert/strict'
import {readFile} from 'node:fs/promises'
// The Worker is a .js ES module without package.json, so load it explicitly as a module.
const source=await readFile(new URL('./cron-favt/worker.js',import.meta.url),'utf8')
const {default:worker}=await import('data:text/javascript;base64,'+Buffer.from(source).toString('base64'))

async function run(t,env,replies){
  const calls=[]
  t.mock.method(globalThis,'fetch',async(url,init={})=>{
    calls.push({path:new URL(url).pathname,method:init.method||'GET',secret:init.headers?.['X-SkyObs-Cron-Secret']})
    const reply=replies[new URL(url).pathname]
    if(reply instanceof Error)throw reply
    return Response.json(reply.body??{},{status:reply.status??200})
  })
  let waited
  const error=await worker.scheduled({},env,{waitUntil(p){waited=p;p.catch(()=>{})}}).then(()=>null,e=>e)
  assert.ok(waited instanceof Promise)
  return {calls,error}
}
const favtOk={'/api/v1/favt':{body:{ok:true}}}

test('cron without a secret checks Rosaviatsia',async t=>{
  const {calls,error}=await run(t,{},favtOk)
  assert.equal(error,null)
  assert.deepEqual(calls,[{path:'/api/v1/favt',method:'GET',secret:undefined}])
})
test('cron reports a failed check instead of hiding it',async t=>{
  assert.match((await run(t,{},{'/api/v1/favt':{status:500}})).error.message,/HTTP 500/)
  assert.match((await run(t,{},{'/api/v1/favt':{body:{ok:false}}})).error.message,/could not be read/)
  assert.match((await run(t,{},{'/api/v1/favt':new Error('network')})).error.message,/network/)
})
test('cron with a secret makes only the combined call',async t=>{
  const {calls,error}=await run(t,{HOOK_SECRET:' s '},{'/api/v1/auto-poll':{}})
  assert.equal(error,null)
  assert.deepEqual(calls,[{path:'/api/v1/auto-poll',method:'POST',secret:'s'}])
})
test('a wrong secret still sends Rosaviatsia alerts and is reported',async t=>{
  const {calls,error}=await run(t,{HOOK_SECRET:'wrong'},{'/api/v1/auto-poll':{status:403},...favtOk})
  assert.deepEqual(calls.map(c=>c.path),['/api/v1/auto-poll','/api/v1/favt'])
  assert.match(error.message,/auto-poll: HTTP 403/)
})
test('cron prefers dedicated CRON_SECRET without touching HOOK_SECRET',async t=>{
  const {calls,error}=await run(t,{CRON_SECRET:' cron-only '},{'/api/v1/auto-poll':{}})
  assert.equal(error,null)
  assert.deepEqual(calls,[{path:'/api/v1/auto-poll',method:'POST',secret:'cron-only'}])
})
test('a server error is not repeated, so alerts cannot be sent twice',async t=>{
  const {calls,error}=await run(t,{HOOK_SECRET:'s'},{'/api/v1/auto-poll':{status:503},...favtOk})
  assert.equal(calls.length,1)
  assert.match(error.message,/HTTP 503/)
})
