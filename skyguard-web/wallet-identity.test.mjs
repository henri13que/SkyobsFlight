import test from 'node:test'
import assert from 'node:assert/strict'
import {samePass,sameAttachment,passengerLabel} from './wallet.mjs'
test('same payload does not suppress other people, segments or replacements',()=>{
  const a={id:'1',raw:'demo',passenger:'VOLKOVA/ANNA',from:'AAA'}
  assert.equal(passengerLabel(a.passenger),'ANNA VOLKOVA')
  assert.equal(passengerLabel('VOLKOVA\\ANNA'),'ANNA VOLKOVA')
  assert.ok(samePass(a,{...a,id:'2'}))
  for(const diff of [{passenger:'IVANOV/IVAN'},{from:'BBB'},{raw:'reissued'}])assert.ok(!samePass(a,{...a,...diff}))
  assert.ok(sameAttachment({id:1,code:'a'},{id:2,code:'a'}))
})
