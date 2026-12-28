import test from 'node:test'
import assert from 'node:assert/strict'
import {cityLabel,intlLocale} from './i18n.mjs'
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
