import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {gateway} from './gateway.mjs'
import {createPersonalClient,skyLinkStage,skyLinkAvailable,skyLinkAttempt,setSkyLinkBudget,skyLinkBudget} from './api-client.mjs'
import {personalRequest,requestFor} from './personal-api.mjs'
import {encodeApiKeys,decodeApiKeys} from './skyobs-backup.mjs'
import {SUPPORTED_LANGS,tr} from './i18n.mjs'

const key='fixture-personal-only',args={number:'BA123',from:'LHR',to:'FRA',date:'2026-12-31'}
const sample={flight_number:'BA 123',status:'Boarding',
  departure:{airport:'EGLL',scheduled_date:'31 Dec',scheduled_time:'23:30',actual_date:'31 Dec',actual_time:'23:40',gate:'B3'},
  arrival:{airport:'EDDF',scheduled_date:'1 Jan',scheduled_time:'02:00',baggage:'2'}}
const store=()=>{const map=new Map();return {getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)}}
const origin='https://skyobs.pages.dev'
const relay=mock=>(url,init)=>gateway(new Request(origin+url,{...init,headers:{...init.headers,Origin:origin}}),mock)

test('SkyLink 3.1 direct and gateway use the same local dates, leg identity and fields',async()=>{
  const req=requestFor('skylink',args,key)
  assert.equal(req.url,'https://data.skylinkapi.com/v3.1/flight_status/BA123?date=2026-12-31&origin=LHR&destination=FRA')
  assert.deepEqual(req.headers,{'x-api-key':key})
  assert.equal(requestFor('skylink',{...args,url:'untrusted'},key).status,400)
  for(const mode of ['direct','gateway']){
    const mock=async()=>Response.json(sample)
    const client=createPersonalClient(mode==='direct'?mock:relay(mock),Date.now,store())
    client.replace('skylink',key,mode)
    const result=await client.run('skylink',args)
    assert.equal(result.status,200,JSON.stringify(result))
    const [row]=result.data.rows
    assert.equal(row.source,'SkyLink')
    assert.equal(row.status,'Посадка')
    assert.equal(row.from,'LHR')
    assert.equal(row.arrival,Date.parse('2027-01-01T01:00Z'))
    assert.equal(row.dep.actual,false)
    assert.equal(row.gate,'B3')
    assert.equal(row.baggage,'2')
    assert.ok(!JSON.stringify(result).includes(key))
  }
  for(const wrong of [{flight_number:'BA124'},{arrival:{...sample.arrival,airport:'JFK'}},{departure:{...sample.departure,scheduled_date:'30 Dec'}}]){
    const data=await personalRequest('skylink',args,key,async()=>Response.json({...sample,...wrong}))
    assert.equal(data.data.rows.length,0)
  }
  const repeated={...sample,departure:{...sample.departure,scheduled_date:'25 Oct',scheduled_time:'01:30'},
    arrival:{...sample.arrival,scheduled_date:'25 Oct',scheduled_time:'05:00'}}
  const dst=await personalRequest('skylink',{...args,date:'2026-10-25'},key,async()=>Response.json(repeated))
  assert.deepEqual(dst.data.rows,[])
  const enRoute=await personalRequest('skylink',{...args,date:'2025-12-31'},key,async()=>Response.json({...sample,status:'En Route'}))
  assert.equal(enRoute.data.rows[0].dep.actual,true)
  for(const registration of ['G-ABCD','G-ABCE']){
    const result=await personalRequest('skylink',{reg:'GABCD'},key,async()=>Response.json({found:true,aircraft:{registration,icao24:'40621D'}}))
    assert.equal(result.data.hex,registration==='G-ABCD'?'40621d':null)
  }
})
test('SkyLink local budget reserves on cache miss, throttles and resets after 30 days',async()=>{
  let now=Date.UTC(2026,11,31),calls=0
  const storage=store()
  const client=createPersonalClient(async()=>{
    calls++
    return calls===2?new Response(null,{status:404}):Response.json(sample,{headers:{'X-RateLimit-Requests-Remaining':'999999'}})
  },()=>now,storage)
  client.replace('skylink',key,'direct')
  await setSkyLinkBudget(2,0,now,storage)
  const [a,b]=await Promise.all([client.run('skylink',args),client.run('skylink',args)])
  assert.equal(a.status,200);assert.ok(b.cached)
  assert.equal((await client.run('skylink',{...args,number:'BA124'})).status,429)
  assert.equal(skyLinkBudget(now,storage).used,1)
  now+=1000
  assert.equal((await client.run('skylink',{...args,number:'BA124'})).status,404)
  now+=86400000
  assert.equal((await client.run('skylink',args)).status,429)
  assert.equal(calls,2)
  assert.equal(skyLinkAvailable(now,storage),false)
  const record=await skyLinkAttempt('flight-example/gate',now,storage)
  record()
  assert.equal(await skyLinkAttempt('flight-example/gate',now+1000,storage),null)
  assert.ok(await skyLinkAttempt('flight-example/departure',now+1000,storage))
  await setSkyLinkBudget(5,3,now,storage)
  await client.run('skylink',args)
  assert.equal(skyLinkBudget(now,storage).used,4)
  now+=29*86400000
  assert.equal(skyLinkBudget(now,storage).used,0)
  assert.equal(skyLinkBudget(now,storage).limit,5)
})
test('SkyLink targeting, key interchange and localized settings',async()=>{
  const now=Date.now()
  assert.equal(skyLinkStage({departure:now+3600000},now),'gate')
  assert.equal(skyLinkStage({departure:now+3600000,gate:'A'},now),null)
  assert.equal(skyLinkStage({departure:now+500000},now),'departure')
  assert.equal(skyLinkStage({airborne:true,arrival:now+3600000},now),null)
  assert.equal(skyLinkStage({airborne:true,arrival:now+500000},now),'arrival')
  assert.equal(skyLinkStage({airborne:true,arrival:now-500000},now),'belt')
  assert.equal(skyLinkStage({airborne:true,arrival:now-500000,arrActual:now-1000},now),'belt')
  assert.equal(skyLinkStage({arr:{actual:true,time:now-1000},baggage:'1'},now),null)
  assert.equal(skyLinkStage({arr:{actual:true,time:now-2100000}},now),'belt')
  assert.equal(skyLinkStage({arr:{actual:true,time:now-2100001}},now),null)
  assert.equal(skyLinkStage({status:'Приземлился',updated:now-600000,arrival:now-600000},now),'belt')
  assert.equal(skyLinkStage({status:'Заход на посадку',departure:now-3600000,arrival:now+900000},now),'arrival')
  const map={skylink:{key,mode:'gateway'}}
  const pass='synthetic backup fixture'
  assert.deepEqual(await decodeApiKeys(await encodeApiKeys(map,pass),pass),map)
  const strings={
  "ru": [
    "Статус рейса, терминалы, выход, стойки и лента багажа.",
    "Free — только для личного некоммерческого использования. Один запрос в секунду, 1 000 за 30 дней с первого запроса.",
    "Введите личный ключ Direct API, номер рейса и дату вылета.",
    "Лимит на 30 дней",
    "Использовано на этом устройстве",
    "Лимит исчерпан или источник временно на паузе."
  ],
  "en": [
    "Flight status, terminals, gate, check-in desks and baggage belt.",
    "Free is for personal, non-commercial use only. One request per second, 1,000 per 30 days from the first request.",
    "Enter your personal Direct API key, flight number and departure date.",
    "30-day limit",
    "Used on this device",
    "Limit reached or source temporarily paused."
  ],
  "de": [
    "Flugstatus, Terminals, Gate, Check-in-Schalter und Gepäckband.",
    "Free ist nur für private, nicht kommerzielle Zwecke. Eine Anfrage pro Sekunde, 1.000 in 30 Tagen ab der ersten Anfrage.",
    "Persönlichen Direct API-Schlüssel, Flugnummer und Abflugdatum eingeben.",
    "Limit für 30 Tage",
    "Auf diesem Gerät verbraucht",
    "Limit erreicht oder Quelle vorübergehend pausiert."
  ],
  "es": [
    "Estado del vuelo, terminales, puerta, mostradores y cinta de equipaje.",
    "Free es solo para uso personal y no comercial. Una consulta por segundo y 1.000 por cada 30 días desde la primera consulta.",
    "Introduce tu clave personal de Direct API, el número de vuelo y la fecha de salida.",
    "Límite de 30 días",
    "Consumo en este dispositivo",
    "Límite alcanzado o fuente en pausa temporal."
  ],
  "hr": [
    "Status leta, terminali, izlaz, šalteri za prijavu i traka za prtljagu.",
    "Free je samo za osobnu, nekomercijalnu upotrebu. Jedan upit u sekundi, 1.000 u 30 dana od prvog upita.",
    "Unesite osobni ključ za Direct API, broj leta i datum polaska.",
    "Ograničenje za 30 dana",
    "Iskorišteno na ovom uređaju",
    "Dosegnuto je ograničenje ili izvor privremeno nije dostupan."
  ],
  "bs": [
    "Status leta, terminali, izlaz, šalteri za prijavu i traka za prtljag.",
    "Free je samo za ličnu, nekomercijalnu upotrebu. Jedan upit u sekundi, 1.000 u 30 dana od prvog upita.",
    "Unesite lični ključ za Direct API, broj leta i datum polaska.",
    "Ograničenje za 30 dana",
    "Iskorišteno na ovom uređaju",
    "Dostignuto je ograničenje ili je izvor privremeno pauziran."
  ],
  "sr-Latn": [
    "Status leta, terminali, izlaz, šalteri za prijavu i traka za prtljag.",
    "Free je samo za ličnu, nekomercijalnu upotrebu. Jedan zahtev u sekundi, 1.000 tokom 30 dana od prvog zahteva.",
    "Unesite lični ključ za Direct API, broj leta i datum polaska.",
    "Ograničenje za 30 dana",
    "Iskorišćeno na ovom uređaju",
    "Dostignuto je ograničenje ili je izvor privremeno pauziran."
  ],
  "sr": [
    "Статус лета, терминали, излаз, шалтери за пријаву и трака за пртљаг.",
    "Free је само за личну, некомерцијалну употребу. Један захтев у секунди, 1.000 током 30 дана од првог захтева.",
    "Унесите лични кључ за Direct API, број лета и датум поласка.",
    "Ограничење за 30 дана",
    "Искоришћено на овом уређају",
    "Достигнуто је ограничење или је извор привремено паузиран."
  ],
  "cnr-Latn": [
    "Status leta, terminali, izlaz, šalteri za prijavu i traka za prtljag.",
    "Free je samo za ličnu, nekomercijalnu upotrebu. Jedan zahtjev u sekundi, 1.000 tokom 30 dana od prvog zahtjeva.",
    "Unesite lični ključ za Direct API, broj leta i datum polaska.",
    "Ograničenje za 30 dana",
    "Iskorišćeno na ovom uređaju",
    "Dostignuto je ograničenje ili je izvor privremeno pauziran."
  ],
  "cnr-Cyrl": [
    "Статус лета, терминали, излаз, шалтери за пријаву и трака за пртљаг.",
    "Free је само за личну, некомерцијалну употребу. Један захтјев у секунди, 1.000 током 30 дана од првог захтјева.",
    "Унесите лични кључ за Direct API, број лета и датум поласка.",
    "Ограничење за 30 дана",
    "Искоришћено на овом уређају",
    "Достигнуто је ограничење или је извор привремено паузиран."
  ]
}
  assert.deepEqual(Object.keys(strings).sort(),[...SUPPORTED_LANGS].sort())
  for(const lang of SUPPORTED_LANGS){
    const android=['en','ru'].includes(lang)?null:JSON.parse(readFileSync(new URL('../app/src/main/resources/i18n/tr-'+lang+'.json',import.meta.url),'utf8'))
    for(const [i,label] of strings[lang].entries()){
      const en=strings.en[i]
      assert.equal(tr(strings.ru[i],en,lang),label)
      if(android)assert.equal(android[en],label)
    }
  }
})

test('SkyLink TK2 compact lookup, overnight local dates and one debit per normalized search',async()=>{
  for(const mode of ['gateway','direct']){
    let calls=0
    const mock=async url=>{
      calls++
      assert.equal(String(url),'https://data.skylinkapi.com/v3.1/flight_status/TK2?date=2026-12-31')
      return Response.json({flight_number:'TK 0002',status:'Scheduled',
        departure:{airport:'KJFK',scheduled_date:'31 DEC',scheduled_time:'19:30'},
        arrival:{airport:'LTFM',scheduled_date:'01-01-2027',scheduled_time:'13:00'}})
    }
    const client=createPersonalClient(mode==='direct'?mock:relay(mock),Date.now,store())
    client.replace('skylink',key,mode)
    for(const number of ['TK2','tk 0002','THY002','TK-2']){
      const result=await client.run('skylink',{number,date:'2026-12-31'})
      assert.equal(result.status,200)
      const [flight]=result.data.rows
      assert.equal(flight.number,'TK2')
      assert.equal(flight.departure,Date.parse('2027-01-01T00:30Z'))
      assert.equal(flight.arrival,Date.parse('2027-01-01T10:00Z'))
    }
    assert.equal(calls,1)
  }
})

test('SkyLink no-match feedback uses the departure date in all supported languages',()=>{
  const expected={"en": "No matching flight. Check the local departure date.", "ru": "Рейс не найден. Проверьте дату вылета по времени аэропорта отправления.", "de": "Kein passender Flug. Prüfen Sie das Ortsdatum am Abflughafen.", "es": "No se ha encontrado el vuelo. Comprueba la fecha local de salida.", "hr": "Let nije pronađen. Provjerite lokalni datum polaska.", "bs": "Let nije pronađen. Provjerite lokalni datum polaska.", "sr-Latn": "Let nije pronađen. Proverite lokalni datum polaska.", "sr": "Лет није пронађен. Проверите локални датум поласка.", "cnr-Latn": "Let nije pronađen. Provjerite lokalni datum polaska.", "cnr-Cyrl": "Лет није пронађен. Провјерите локални датум поласка."}
  for(const lang of SUPPORTED_LANGS)assert.equal(tr(expected.ru,expected.en,lang),expected[lang])
})

test('SkyLink distinguishes rejected HTTP 200 responses in all locales',async()=>{
 const {skyLinkFeedback}=await import('./api-client.mjs')
 const expected={"number": {"en": "The returned flight number does not match.", "ru": "В ответе другой номер рейса.", "de": "Die Flugnummer in der Antwort stimmt nicht überein.", "es": "El número de vuelo recibido no coincide.", "hr": "Broj leta u odgovoru ne odgovara upitu.", "bs": "Broj leta u odgovoru ne odgovara upitu.", "sr-Latn": "Broj leta u odgovoru ne odgovara upitu.", "sr": "Број лета у одговору не одговара упиту.", "cnr-Latn": "Broj leta u odgovoru ne odgovara upitu.", "cnr-Cyrl": "Број лета у одговору не одговара упиту."}, "date": {"en": "The local departure date does not match.", "ru": "Местная дата вылета не совпадает с выбранной.", "de": "Das lokale Abflugdatum stimmt nicht überein.", "es": "La fecha local de salida no coincide.", "hr": "Lokalni datum polaska ne odgovara upitu.", "bs": "Lokalni datum polaska ne odgovara upitu.", "sr-Latn": "Lokalni datum polaska ne odgovara upitu.", "sr": "Локални датум поласка не одговара упиту.", "cnr-Latn": "Lokalni datum polaska ne odgovara upitu.", "cnr-Cyrl": "Локални датум поласка не одговара упиту."}, "route": {"en": "The airports could not be matched.", "ru": "Не удалось сопоставить аэропорты рейса.", "de": "Die Flughäfen konnten nicht zugeordnet werden.", "es": "No se han podido identificar los aeropuertos del vuelo.", "hr": "Nije moguće povezati zračne luke leta.", "bs": "Nije moguće povezati aerodrome leta.", "sr-Latn": "Nije moguće povezati aerodrome leta.", "sr": "Није могуће повезати аеродроме лета.", "cnr-Latn": "Nije moguće povezati aerodrome leta.", "cnr-Cyrl": "Није могуће повезати аеродроме лета."}, "time": {"en": "The schedule is incomplete or inconsistent.", "ru": "В расписании не хватает данных или время указано противоречиво.", "de": "Der Flugplan ist unvollständig oder widersprüchlich.", "es": "El horario está incompleto o es incoherente.", "hr": "Red letenja je nepotpun ili nedosljedan.", "bs": "Red letenja je nepotpun ili nedosljedan.", "sr-Latn": "Red letenja je nepotpun ili nedosledan.", "sr": "Ред летења је непотпун или недоследан.", "cnr-Latn": "Red letenja je nepotpun ili nedosljedan.", "cnr-Cyrl": "Ред летења је непотпун или недосљедан."}, "format": {"en": "The flight response format was not recognized.", "ru": "Не удалось распознать формат ответа о рейсе.", "de": "Das Format der Flugdaten wurde nicht erkannt.", "es": "No se reconoce el formato de los datos del vuelo.", "hr": "Format podataka o letu nije prepoznat.", "bs": "Format podataka o letu nije prepoznat.", "sr-Latn": "Format podataka o letu nije prepoznat.", "sr": "Формат података о лету није препознат.", "cnr-Latn": "Format podataka o letu nije prepoznat.", "cnr-Cyrl": "Формат података о лету није препознат."}}
 for(const [reason,raw] of Object.entries({format:{},number:{...sample,flight_number:'BA124'},date:{...sample,departure:{...sample.departure,scheduled_date:'30 Dec'}},route:{...sample,arrival:{...sample.arrival,airport:'XXXX'}},time:{...sample,arrival:{...sample.arrival,scheduled_time:'--'}}})){
  const res=await personalRequest('skylink',args,key,async()=>Response.json(raw))
  assert.equal(res.data.skyLinkIssue,reason)
  assert.deepEqual(res.data.rows,[])
  for(const lang of SUPPORTED_LANGS)assert.equal(skyLinkFeedback(reason,lang),'SkyLink · HTTP 200 · '+expected[reason][lang])
 }
 const res=await personalRequest('skylink',args,key,async()=>Response.json({data:{...sample,departure:{...sample.departure,scheduled_date:'31 Dec 2026'}}}))
 assert.equal(res.data.rows.length,1)
})

test('SkyLink uses consistent airport aliases and rejects ambiguous routes',async()=>{
  for(const [dep,arr,from,to] of [
    [{airport:'New York (JFK / KJFK)'},{airport:'LTFM — Istanbul'},'JFK','IST'],
    [{airport:'New York, John F. Kennedy Intl Airport'},{airport:'İstanbul Havalimanı'},'JFK','IST'],
    [{airport:'JFK KJFK'},{airport:'IST'},'JFK','IST'],
    [{airport:'Saint Petersburg Pulk',airport_full:'Saint Petersburg Pulkovo Airport'},{airport:'Sheremetyevo',airport_full:'Moscow Sheremetyevo International Airport'},'LED','SVO'],
    [{airport:'Sheremetyevo',airport_full:'Moscow Sheremetyevo International Airport'},{airport:'Yuzhno-Sakhalinsk Airp',airport_full:'Yuzhno-Sakhalinsk Khomutovo Airport'},'SVO','UUS'],
    [{airport:'New York (JFK / LYBE)'},{airport:'IST'}],
    [{airport:'New York (JFK)'},{airport:'IST / LTFM'},'JFK','IST'],
    [{airport:'New York',airport_iata:'JFK'},{airport:{icao:'LYBE'}},'JFK','BEG'],
    [{airport_full:'John F Kennedy International Airport'},{airport:'Istanbul Airport'},'JFK','IST'],
    [{airport:'JFK',icao:'LYBE'},{airport:'IST'}],
    [{airport:'New York'},{airport:'IST'}]
  ]){
    const body={flight_number:'TK 2',departure:{...dep,scheduled_date:'31 Dec',scheduled_time:'19:30'},
      arrival:{...arr,scheduled_date:'1 Jan',scheduled_time:'13:00'}}
    const result=await personalRequest('skylink',{number:'TK2',date:'2026-12-31'},key,async()=>Response.json(body))
    if(from)assert.deepEqual(result.data.rows.map(x=>[x.from,x.to]),[[from,to]])
    else {
      assert.equal(result.data.skyLinkIssue,'route')
      assert.equal(result.data.skyLinkRoute,dep.airport==='New York'?'airport=#8,airport_full=∅ → IST':dep.icao?'LYBE/JFK → IST':'JFK/LYBE → IST')
    }
  }
})
