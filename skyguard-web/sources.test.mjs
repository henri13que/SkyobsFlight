import test from 'node:test'
import assert from 'node:assert/strict'
import {deviceStore,boardText} from './sources.mjs'
test('Telegram vault isolated keys, unsupported clients and refusal',async()=>{
  assert.equal(deviceStore(null),null)
  assert.equal(deviceStore({initData:'data',isVersionAtLeast:()=>false}),null)
  const m=new Map()
  const store=deviceStore({initData:'data',isVersionAtLeast:()=>true,SecureStorage:{
    setItem(k,v,cb){m.set(k,v);cb(null,true)},getItem(k,cb){cb(null,m.get(k))},
    removeItem(k,cb){cb(null,m.delete(k))}
  }})
  await store('setItem','yandex','foo')
  await store('setItem','oag','bar')
  await store('removeItem','yandex')
  assert.equal(await store('getItem','oag'),'bar')
  await assert.rejects(store('removeItem','sky'))
})
import {createPersonalClient,positionText} from './api-client.mjs'
import {gateway} from './gateway.mjs'
test('Yandex sends authorization only in header',async()=>{
  const api=createPersonalClient(async(url,{headers})=>{
    assert.ok(!url.includes('example-key'))
    assert.equal(headers.Authorization,'example-key')
    return Response.json({schedule:[]})
  })
  api.replace('yandex','example-key','direct')
  const result=await api.run('yandex',{station:'led',date:'2026-12-19'})
  assert.match(boardText(result.data,'led'),/LED.*0/)
})
test('OpenSky lowercase request, mismatched HEX, missing coverage and stale fix',async()=>{
  for(const [states,expected] of [[null,/наблюдения/],[[['8966a6']],/наблюдения/],[[['8963c3','ETD44',null,1,null,15,30]],/вне окна/]]){
    const client=createPersonalClient(async(url,{headers})=>{
      assert.match(url,/icao24=8963c3/)
      assert.equal(headers.Authorization,'Bearer sample')
      return Response.json({states})
    })
    client.replace('sky','sample','direct')
    const result=await client.run('sky',{hex:'8963C3'})
    assert.match(positionText('sky',result.data),expected)
  }
})
test('LHR same-origin request includes only the typed query and corresponding bearer header',async()=>{
  const client=createPersonalClient(async(url,opts)=>{
    assert.equal(url,'/api/v1/yandex')
    assert.deepEqual(JSON.parse(opts.body),{station:'LHR',date:'2026-12-20'})
    assert.equal(opts.headers.Authorization,'Bearer example-key')
    return Response.json({status:200,version:'0.7.5',data:{list:[],total:0}})
  })
  client.replace('yandex','example-key','gateway')
  const result=await client.run('yandex',{station:'LHR',date:'2026-12-20'})
  assert.match(boardText(result.data,'LHR'),/LHR.*0/)
})
test('public HEX lookup never includes OpenSky or board credentials',async()=>{
  const client=createPersonalClient(async(url,opts)=>{
    assert.equal(url,'/api/v1/adsb')
    assert.deepEqual(JSON.parse(opts.body),{hex:'3965a0'})
    assert.ok(!JSON.stringify(opts).includes('never-forward'))
    return Response.json({status:200,version:'0.7.5',data:{position:null}})
  })
  client.replace('sky','never-forward','gateway')
  const result=await client.run('adsb',{hex:'3965a0'})
  assert.match(positionText('adsb',result.data),/наблюдения/)
})
