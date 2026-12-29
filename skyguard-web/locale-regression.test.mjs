import {readFileSync} from 'node:fs'
import test from 'node:test'
import assert from 'node:assert/strict'
import {cityLabel,intlLocale,calendarDate} from './i18n.mjs'
import {localPort,tripRouteHeaderLabel,tripEndpointLabel} from './routes.mjs'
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
  const latin=JSON.parse(read('./i18n.mjs').split('const latinCityNames=')[1].split('const [cityNames,cityLetters]=')[0])
  assert.deepEqual(latin,JSON.parse(read('../app/src/main/resources/i18n/cities-latn.json')))
  const catalog=JSON.parse(read('./catalog.json'))
  for(const lang of ['sr','cnr-Cyrl']){
    for(const code of Object.keys(catalog.airports)){
      assert.doesNotMatch(cityLabel(catalog,code,lang),/\p{Script=Latin}/u,code)
    }
  }
})

test('saved trips, return trips and map labels follow all ten app languages',()=>{
  const catalog=JSON.parse(readFileSync(new URL('./catalog.json',import.meta.url),'utf8'))
  const legs=[{from:'SVO',to:'VIE'},{from:'VIE',to:'SVO'}]
  const latin=['Moskva','Beč','Minhen']
  const cyrillic=['Москва','Беч','Минхен']
  const names={ru:['Москва','Вена','Мюнхен'],en:['Moscow','Vienna','Munich'],
    de:['Moskau','Wien','München'],es:['Moscú','Viena','Múnich'],
    hr:['Moskva','Beč','München'],bs:latin,'sr-Latn':latin,'cnr-Latn':latin,sr:cyrillic,'cnr-Cyrl':cyrillic}
  for(const [lang,[moscow,vienna,munich]] of Object.entries(names)){
    assert.equal(tripEndpointLabel('svo',catalog,lang),moscow+' (SVO)',lang)
    assert.equal(localPort(catalog,'VIE',lang)[0],vienna,lang)
    assert.equal(cityLabel(catalog,'MUC',lang),munich,lang)
    const end=tripEndpointLabel('VIE',catalog,lang)
    assert.ok(end===vienna||end===vienna+' (VIE)',lang)
    assert.equal(tripRouteHeaderLabel(legs,catalog,lang,true),moscow+' (SVO) ⇄ '+end,lang)
    assert.equal(tripRouteHeaderLabel(legs.slice(0,1),catalog,lang),moscow+' (SVO) → '+end,lang)
    assert.equal(tripEndpointLabel('ZZZ',{},lang),'ZZZ')
  }
  assert.equal(catalog.airports.VIE[0],'Vienna')
})
