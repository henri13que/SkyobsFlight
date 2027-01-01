import test from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync,readdirSync} from 'node:fs'
import {calendarDate,intlLocale,SUPPORTED_LANGS,WEB_DICT,STATIC_EN,RU_TO_EN_EXACT,staticEn,tr,translateText,uiFormat} from './i18n.mjs'
import {EXTRA_EN} from './i18n-texts.mjs'
import {BCSM_PACKS} from './i18n-bcsm.mjs'
import {DE_ES_PACKS} from './i18n-de-es.mjs'
import {formatFreshnessState,connectionDuration} from './routes.mjs'
import {botTr} from './bot-i18n.mjs'
import {WEATHER_EN_TERMS} from './terms.mjs'
import {formatSubscriptionSummary} from './agent-api.mjs'
import {shareText,timeline} from './model.mjs'

const read=name=>readFileSync(new URL(name,import.meta.url),'utf8')
const packs={...BCSM_PACKS,...DE_ES_PACKS}
const extra=SUPPORTED_LANGS.filter(lang=>lang!=='ru'&&lang!=='en')
const fmt=s=>(s.match(/%(?:\d+\$)?[-+.,\d]*[sfd]/g)||[]).sort()
const literal=/\b(?:tr|t)\(\s*(?:'(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")\s*,\s*('(?:[^'\\]|\\.)*'|"(?:[^"\\]|\\.)*")\s*[,)]/g

test('all UI language packs cover static English keys, HTML and literal calls',ctx=>{
  assert.deepEqual(Object.keys(packs).sort(),[...extra].sort())
  const keys=new Set([...Object.values(WEB_DICT).map(pair=>pair[1]),...Object.values(STATIC_EN),
    ...Object.values(RU_TO_EN_EXACT),...Object.values(EXTRA_EN)])
  const files=readdirSync(new URL('.',import.meta.url)).filter(name=>
    /\.(mjs|js)$/.test(name)&&!name.endsWith('.test.mjs')&&!name.endsWith('.min.mjs')&&name!=='agent-api.mjs')
  for(const name of files){
    for(const [,literalText] of read(name).matchAll(literal)){
      keys.add(literalText.slice(1,-1).replace(/\\n/g,'\n').replace(/\\(['"])/g,'$1'))
    }
  }
  const html=read('index.html')
  let nodes=0
  for(const match of html.matchAll(/>([^<>]+)<|(?:title|aria-label|placeholder)="([^"]+)"/g)){
    const raw=(match[1]||match[2]).trim()
    if(!/[а-яё]/i.test(raw))continue
    const en=staticEn(raw)??translateText(raw,'en')
    assert.doesNotMatch(en.replace(/«(?:Все продукты|Ещё|API Яндекс Расписаний)»/g,''),/[а-яё]/i,raw)
    keys.add(en)
    nodes++
  }
  const missing=new Map()
  for(const lang of extra){
    const pack=packs[lang]
    for(const key of keys){
      if(!/[a-z]/i.test(key))continue
      if(!Object.hasOwn(pack,key)&&!Object.hasOwn(pack,key.trim())){
        if(!missing.has(key))missing.set(key,[])
        missing.get(key).push(lang)
        continue
      }
      const text=tr('',key,lang)
      assert.ok(text.trim(),lang+' '+key)
      assert.deepEqual(fmt(text),fmt(key),lang+' '+key)
      assert.doesNotMatch(text,/скyобс|\\[ну]|%\d+\$[+.\d]*ф/i,lang+' '+key)
    }
  }
  ctx.diagnostic([files.length+' files',nodes+' HTML labels',keys.size+' distinct keys'].join(', '))
  assert.equal(missing.size,0,JSON.stringify([...missing.keys()]))
})

test('freshness, timeline and share text use all ten app locales',()=>{
  const row={number:'SU123',from:'SVO',to:'LED',departure:1800000000000,arrival:1800003600000,terminal:'B'}
  for(const lang of SUPPORTED_LANGS){
    const text=shareText(row,'UTC',lang)
    assert.ok(text.includes('SU123 · SVO → LED'))
    assert.ok(text.includes('UTC'))
    const values=[text,timeline(row,0,lang).label,timeline(row,row.arrival,lang).label,
      connectionDuration(3900000,lang),formatFreshnessState({online:false,lang}).label,
      ...[0,12,42,90].map(min=>formatFreshnessState({lang,lastSyncAt:row.departure,now:row.departure+min*60000}).label)]
    for(const value of values){
      assert.doesNotMatch(value,/%\d+\$s|undefined/)
      if(lang!=='en')assert.doesNotMatch(value,/Updated |Until departure|times entered manually|Arrival time has passed|showing saved data/)
    }
  }
})

test('the Web and Telegram show the same operational vocabulary',()=>{
  const statuses=['Arrived','In flight','Departed','Scheduled','Delayed','Cancelled','Landed','Expected',
    'Check-in','At gate','Off gate','Boarding','Diverted','Status unavailable','Approaching','Gate closed','Incident']
  for(const lang of extra){
    for(const key of [...statuses,...WEATHER_EN_TERMS]){
      assert.ok(Object.hasOwn(packs[lang],key),key)
      assert.equal(botTr('',key,lang),tr('',key,lang),lang+' '+key)
    }
    const text=formatSubscriptionSummary({number:'SU123',from:'SVO',to:'LED',status:'Задержан',
      destinationWeather:'Небольшой снег · -2°C',age:'4 года'},lang)
    assert.ok(text.includes(tr('','Delayed',lang)),lang+' status')
    assert.ok(text.toLowerCase().includes(tr('','Light snow',lang).toLowerCase()),lang+' weather')
    assert.ok(text.includes('-2°C'))
    assert.doesNotMatch(text,/4 года|Light snow|Delayed/i)
  }
})

test('format after lookup and never translate a value or substitute it twice',()=>{
  const value='SU123 %2$s $&'
  for(const lang of SUPPORTED_LANGS){
    const key='Delete the pass %1$s?'
    const result=uiFormat(tr('Удалить талон %1$s?',key,lang),value)
    assert.ok(result.includes(value),lang)
    if(lang!=='en')assert.doesNotMatch(result,/Delete the pass/)
    assert.equal(uiFormat('%2$s %1$s',value,'A12'),'A12 '+value)
    assert.match(tr(' · снимок на ',' · snapshot of ',lang),/^ · .+ $/)
  }
})

test('Wallet labels and ticket actions agree in Web, Android Pro and Play for every language',()=>{
  const dirs={
    ru:'values',en:'values-en',hr:'values-hr',bs:'values-bs',
    'cnr-Latn':'values-bs-rME','cnr-Cyrl':'values-sr-rME',
    'sr-Latn':'values-b+sr+Latn',sr:'values-sr',de:'values-de',es:'values-es',
  }
  const pairs=[
    ['tickets_title', 'Авиабилеты', 'Flight tickets'],
    ['tickets_add_flight', 'Добавить авиабилет', 'Add flight ticket'],
    ['tickets_save', 'Сохранить авиабилет', 'Save flight ticket'],
    ['tw_section_title', 'Другие билеты и брони', 'Other tickets and bookings'],
    ['tw_add_ticket', 'Добавить билет', 'Add ticket'],
    ['tw_add_btn', 'Добавить карточку', 'Add a card'],
    ['tw_empty_title', 'Пока пусто — нажмите, чтобы добавить', 'Nothing here yet — tap to add'],
  ]
  const wallet=read('wallet.mjs')
  assert.deepEqual(Object.keys(dirs).sort(),[...SUPPORTED_LANGS].sort())
  for(const [key,ru,en] of pairs){
    const call="t('"+ru+"', '"+en+"')"
    assert.ok(wallet.includes(call),key)
    if(key==='tickets_title' || key==='tw_section_title'){
      assert.ok(wallet.includes("'h2', "+call),key)
      assert.ok(wallet.includes('jump('+call),key)
    }
  }
  for(const [lang,dir] of Object.entries(dirs)){
    const day='2090-09-28'
    const date=new Date(day+'T00:00:00Z')
    const expected=date.toLocaleDateString(intlLocale(lang),{month:'short',day:'numeric',timeZone:'UTC'})
    assert.equal(calendarDate(day,lang,{compact:true}),expected,lang)
    assert.match(calendarDate(day,lang),/2090/,lang)
    assert.equal(calendarDate('2026-02-29',lang,{compact:true}),'2026-02-29')
    const root='../app/src/main/res/'+dir+'/'
    const xml=readdirSync(new URL(root,import.meta.url)).filter(name=>name.endsWith('.xml')).map(name=>read(root+name)).join('\n')
    for(const [key,ru,en] of pairs){
      const value=xml.match(new RegExp('<string name="'+key+'">([^<]+)</string>'))?.[1]
      assert.ok(value,lang+' '+key)
      assert.equal(tr(ru,en,lang),value,lang+' '+key)
      if(lang!=='en') assert.notEqual(value,en,lang+' '+key)
    }
  }
})

test('The pass mask clips a single full-height accent flush with the left edge',()=>{
  const css=read('style.css')
  const stripe=css.match(/\.passAccentStripe\s*\{([^}]*)\}/)?.[1]||''
  assert.match(stripe,/inset:\s*0 auto 0 0;/)
  assert.match(stripe,/width:\s*4px;/)
  assert.doesNotMatch(css,/\.passFace[^{}]*\{[^{}]*box-shadow:\s*inset [^;{}]*var\(--brand-accent\)/)
  const face=read('../app/src/main/java/com/skyguard/flight/ui/WalletTab.kt')
  assert.match(face,/\.clip\(passShape\)\s*\.drawWithContent\s*\{[\s\S]*?drawRect\(color = accent, topLeft = Offset\.Zero, size = Size\(4\.dp\.toPx\(\), size\.height\)\)/)
})

test('Wallet and airports use the Android dock symbols on Web',()=>{
  const dashboard=read('../app/src/main/java/com/skyguard/flight/DashboardScreen.kt')
  const html=read('index.html')
  for(const [tab,android,icon] of [['wallet','WALLET','QrCode2'],['boards','AIRPORTS','Domain']]){
    assert.ok(dashboard.includes('AppTab.'+android+', R.string.tab_'+android.toLowerCase()+', Icons.Outlined.'+icon))
    const button=html.split('data-tab-btn="'+tab+'"')[1].split('</button>')[0]
    assert.ok(button.includes('data-material-icon="'+icon+'"'))
    assert.match(button,/<svg viewBox="0 0 24 24" aria-hidden="true"[^>]*><path d="M[^"]+Z"\/><\/svg><span>[^<]+<\/span>/)
  }
})
