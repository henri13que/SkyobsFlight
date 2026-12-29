import {readFileSync} from 'node:fs'
import test from 'node:test'
import assert from 'node:assert/strict'
import {cityLabel,intlLocale,calendarDate} from './i18n.mjs'
import {localPort} from './routes.mjs'
test('Serbian and Montenegrin Cyrillic use localized cities and calendar',()=>{
  const catalog={airports:{BEG:['Belgrade'],TIV:['Tivat']},ru:{BEG:['Белград']}}
  for(const lang of ['sr','cnr-Cyrl']){
    assert.equal(cityLabel(catalog,'BEG',lang),'Београд')
    assert.equal(localPort(catalog,'TIV',lang)[0],'Тиват')
    assert.match(new Intl.DateTimeFormat(intlLocale(lang),{month:'long'}).format(new Date(2026,0,15)),/јануар/i)
  }
  assert.equal(cityLabel(catalog,'BEG','en'),'Belgrade')
  assert.equal(cityLabel(catalog,'BEG','ru'),'Белград')
})

test('dates follow app language and preserve the local flight day',()=>{
  assert.equal(calendarDate('2027-01-03','de'),'03.01.2027')
  assert.equal(calendarDate('2027-01-03','en'),'03/01/2027')
  assert.equal(calendarDate('2027-01-03','sr'),new Intl.DateTimeFormat('sr-Cyrl',{year:'numeric',month:'2-digit',day:'2-digit',timeZone:'UTC'}).format(Date.UTC(2027,0,3)))
})

test('the Web and Android city tables agree and cover the airport directory',()=>{
  const read=path=>readFileSync(new URL(path,import.meta.url),'utf8')
  const android=JSON.parse(read('../app/src/main/resources/i18n/cities-cyrl.json'))
  const web=JSON.parse(read('./i18n.mjs').split('const [cityNames,cityLetters]=')[1].split('export function cityLabel')[0])
  assert.deepEqual(web,android)
  const catalog=JSON.parse(read('./catalog.json'))
  for(const lang of ['sr','cnr-Cyrl']){
    for(const code of Object.keys(catalog.airports)){
      assert.doesNotMatch(cityLabel(catalog,code,lang),/\p{Script=Latin}/u,code)
    }
  }
})
