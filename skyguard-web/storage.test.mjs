import test from 'node:test'
import assert from 'node:assert/strict'
import {flight,readStored,damagedRecords,salvage} from './model.mjs'
import {journalRow} from './journal.mjs'
import {loadBaggageItems,BAGGAGE_STORAGE_KEY} from './baggage.mjs'
import {loadPasses,savePasses,PASS_STORE} from './wallet.mjs'

const memory=(start={},full=false)=>{
  const data=new Map(Object.entries(start))
  return {getItem:k=>data.has(k)?data.get(k):null,setItem(k,v){if(full)throw Error('quota');data.set(k,String(v))},removeItem:k=>data.delete(k)}
}
const row=(number,shift=0)=>({number,from:'SVO',to:'LED',departure:1798000000000+shift,arrival:1798005000000+shift,terminal:''})
const read=(storage)=>readStored('f',r=>({...r,...flight(r)}),storage)

test('one bad flight does not hide or erase the others',()=>{
  const bad={...row('SU2'),arrival:null}
  const storage=memory({f:JSON.stringify([row('SU1'),bad,null,row('SU3')])})
  const result=read(storage)
  assert.deepEqual(result.rows.map(r=>r.number),['SU1','SU3'])
  assert.equal(result.kept,true)
  storage.setItem('f',JSON.stringify(result.rows))
  assert.deepEqual(damagedRecords('f',storage),[JSON.stringify(bad),'null'])
  assert.equal(read(storage).damaged.length,0)
  assert.equal(damagedRecords('f',storage).length,2)
})
test('unreadable text is kept whole and only once',()=>{
  const storage=memory({f:'[{"number":"SU1"'})
  assert.deepEqual(read(storage).rows,[])
  read(storage)
  assert.deepEqual(damagedRecords('f',storage),['[{"number":"SU1"'])
})
test('saving is refused when the damaged text cannot be kept',()=>{
  assert.equal(read(memory({f:'{oops'},true)).kept,false)
  assert.equal(read(memory({f:JSON.stringify([row('SU1')])},true)).kept,true)
})
test('empty storage is not damage',()=>{
  for(const text of [null,'','[]','null'])assert.deepEqual(salvage(text,x=>x),{rows:[],damaged:[]})
})
test('logbook rows need a date and a route',()=>{
  assert.equal(journalRow({day:'2026-01-01',from:'SVO',to:'LED'}).from,'SVO')
  assert.ok(!journalRow({from:'SVO',to:'LED'}))
  assert.ok(!journalRow(null))
})
test('passes and baggage keep unreadable records too',()=>{
  globalThis.localStorage=memory({
    [PASS_STORE]:JSON.stringify([{id:'p',number:'SU1',from:'SVO',to:'LED'},{id:'x'}]),
    [BAGGAGE_STORAGE_KEY]:JSON.stringify([{id:'b',passId:'p'},{label:'?'}]),
  })
  const passes=loadPasses()
  assert.equal(passes.length,1)
  savePasses(passes)
  assert.deepEqual(damagedRecords(PASS_STORE),['{"id":"x"}'])
  assert.equal(loadBaggageItems().length,1)
  assert.deepEqual(damagedRecords(BAGGAGE_STORAGE_KEY),['{"label":"?"}'])
  delete globalThis.localStorage
})
