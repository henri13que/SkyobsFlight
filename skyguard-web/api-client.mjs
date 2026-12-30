import {uiFormat} from './i18n.mjs'
import {personalRequest,personalVersion,requestFor,validKey,endpointNames} from './personal-api.mjs'
import {flight} from './model.mjs'
import {getWebLang,tr} from './i18n.mjs'

export const providerLabels={oag:'OAG Flight Info',rapid:'AeroDataBox',get yandex(){return tr('Яндекс Расписания','Yandex Schedules')},sky:'OpenSky',adsb:'ADSB.lol',variflight:'VariFlight API',variflight_mcp:'VariFlight MCP'}
const viaLabel=mode=>mode==='direct'?tr('напрямую','directly'):tr('через SkyObs','via SkyObs')
const session=()=>({key:'',mode:'gateway',items:new Map(),last:null,calls:[],retry:0})
const unavailable=(status,error)=>({status,error})
const measured=(data,t)=>({...data,checkedAt:t})

function validateResult(provider,payload){
  const data=payload.data
  if(!data||typeof data!=='object')return false
  if(provider==='sky'||provider==='adsb')return data.position===null||
    [data.position?.lat,data.position?.lon,data.position?.at].every(Number.isFinite)
  if(provider==='yandex')return Array.isArray(data.list)&&data.list.every(x=>typeof x?.number==='string'&&typeof x.time==='string')
  if(!Array.isArray(data.rows))return false
  try{
    const expectedSources=provider==='rapid'?['AeroDataBox']:provider==='variflight'||provider==='variflight_mcp'?['VariFlight','VariFlight MCP','VariFlight API']:['OAG']
    return data.rows.every(row=>expectedSources.includes(row.source)&&
      typeof row.status==='string'&&flight(row).number===row.number)
  }catch{return false}
}
async function requestGateway(provider,args,key,fetcher){
  const headers={'Content-Type':'application/json'}
  if(key)headers.Authorization='Bearer '+key
  const ctrl=new AbortController()
  const timer=setTimeout(()=>ctrl.abort(),26000)
  try{
    const r=await fetcher('/api/v1/'+provider,{method:'POST',headers,body:JSON.stringify(args),credentials:'omit',
      cache:'no-store',mode:'same-origin',redirect:'error',referrerPolicy:'strict-origin',signal:ctrl.signal})
    const data=await r.json().catch(()=>null)
    if(!data||data.version!==personalVersion||data.status!==r.status)return unavailable(r.ok?502:r.status,'gateway_response')
    if(!r.ok)return data
    if(!validateResult(provider,data))return unavailable(502,'format')
    return data
  }catch{return unavailable(ctrl.signal.aborted?504:503,ctrl.signal.aborted?'gateway_timeout':'gateway_network')}
  finally{clearTimeout(timer)}
}

// Single page session. Credentials are separate from the non-secret cache identifier.
// One submit, one provider. No automatic retries, including after a CORS failure.
export function createPersonalClient(fetcher=fetch,clock=Date.now){
  const accounts=new Map(endpointNames.map(name=>[name,session()]))
  function replace(provider,key,mode){
    const old=accounts.get(provider)
    if(!old||!['gateway','direct'].includes(mode)||key&&!validKey(provider,key))throw Error('credential')
    if(old.key===key&&old.mode===mode)return
    const fresh=session()
    if(old.key===key){fresh.calls=old.calls;fresh.retry=old.retry}
    old.items.clear()
    accounts.set(provider,{...fresh,key,mode})
  }
  async function run(provider,args){
    const s=accounts.get(provider)
    if(!s)return unavailable(400,'endpoint')
    const valid=requestFor(provider,args,s.key)
    if(valid.error)return valid
    const t=clock()
    for(const [k,v] of s.items)if(v.until<=t)s.items.delete(k)
    const id=valid.url
    const prior=s.items.get(id)
    if(prior){
      const value=await prior.task
      if(s!==accounts.get(provider))return unavailable(409,'changed')
      if(!value.error)s.last=value
      return {...value,cached:true}
    }
    s.calls=s.calls.filter(time=>time>t-60000)
    if(t<s.retry||s.calls.length>=5)return {status:429,error:'local_limit',retry:Math.max(1,Math.ceil(((s.retry>t?s.retry:s.calls[0]+60000)-t)/1000))}
    s.calls.push(t)
    const task=(s.mode==='direct'?personalRequest(provider,args,s.key,fetcher):requestGateway(provider,args,s.key,fetcher))
      .then(value=>measured(value,clock()))
    const entry={task,until:Infinity}
    s.items.set(id,entry)
    const value=await task
    if(s!==accounts.get(provider))return unavailable(409,'changed')
    if(value.status===429)s.retry=clock()+Math.max(1,value.retry||60)*1000
    if(value.error)s.items.delete(id)
    else entry.until=clock()+(['sky','adsb'].includes(provider)?15000:60000)
    s.last=value
    return value
  }
  return {
    run,replace,
    has:provider=>!!accounts.get(provider)?.key,
    // Used only for Telegram SecureStorage on explicit user action.
    forDevice:provider=>accounts.get(provider)?.key||'',
    mode:provider=>accounts.get(provider)?.mode,
    clear(provider){const old=accounts.get(provider);old?.items.clear();accounts.set(provider,session())},
    access(provider){
      const s=accounts.get(provider)
      if(!s.key&&!['sky','adsb'].includes(provider))return 'missing'
      if(!s.last)return 'unchecked'
      if(!s.last.error)return 'verified'
      if(s.last.error==='provider'&&s.last.status===401)return 'rejected'
      if(s.last.error==='provider'&&s.last.status===403)return 'denied'
      return s.last.status===429?'limited':'unavailable'
    },
    info(provider){
      const s=accounts.get(provider)
      const path=viaLabel(s.mode)
      if(!s.last)return tr('Доступ ещё не проверен','Access not checked yet')+' · '+path
      const stamp=new Date(s.last.checkedAt).toLocaleTimeString(getWebLang()==='ru'?'ru':(getWebLang()==='en'?'en-GB':getWebLang()),{hour:'2-digit',minute:'2-digit'})
      const last=s.last
      const label=last.error?
        ({rejected:tr('Ключ отклонён','Key rejected'),denied:tr('Доступ запрещён','Access denied'),limited:tr('Лимит запросов','Request limit')})[this.access(provider)]||tr('Проверка не пройдена','Check failed'):
        tr('Ответ получен','Response received')
      return label+' · '+(last.upstream||last.status)+' · '+path+' · '+stamp
    }
  }
}
export function explain(provider,result,mode='gateway'){
  const p=providerLabels[provider]||tr('Источник','Source')
  const {status,error,upstream,retry}=result
  const local={
    credential:tr('Проверьте формат ключа. Вставьте значение без кавычек и названия заголовка.','Check the key format. Paste the value without quotes or the header name.'),
    missing_key:uiFormat(tr('Укажите личный ключ %1$s в «Мои API».','Enter your personal %1$s key in My APIs.'),p),
    input:tr('Проверьте поля запроса.','Check the request fields.'),
    flight:tr('Введите номер рейса или трёхбуквенные коды разных аэропортов.','Enter a flight number or the three-letter codes of two different airports.'),
    date:tr('Проверьте местную дату рейса.','Check the local flight date.'),
    station:tr('Укажите код IATA аэропорта, например LHR.','Enter the airport IATA code, for example LHR.'),
    number:tr('Для AeroDataBox укажите номер рейса и дату.','AeroDataBox needs a flight number and a date.'),
    hex:tr('Введите шесть символов ICAO24, например 406531.','Enter the six ICAO24 characters, for example 406531.'),
    changed:tr('Настройки изменились. Результат предыдущего запроса отброшен.','The settings changed. The previous result was discarded.'),
    gateway_network:tr('Нет связи с сайтом SkyObs. Проверьте интернет.','Cannot reach the SkyObs site. Check your internet connection.'),
    gateway_response:tr('Обработчик SkyObs не ответил в ожидаемом формате. Обновите страницу.','The SkyObs gateway replied in an unexpected format. Reload the page.'),
    gateway_timeout:tr('Сайт не получил ответ вовремя. Проверьте соединение.','The site did not get a response in time. Check your connection.'),
    network:mode==='direct'?uiFormat(tr('Браузер не смог прочитать ответ %1$s. Выберите «Через SkyObs» в «Мои API».','The browser could not read the response from %1$s. Choose the connection via SkyObs in My APIs.'),p):
      uiFormat(tr('Сайт доступен, но подключиться к %1$s не удалось.','The site is available, but it could not connect to %1$s.'),p),
    timeout:provider==='sky'?tr('OpenSky не ответил вовремя. В «Источник» выберите ADSB.lol, чтобы проверить этот HEX без токена.','OpenSky did not respond in time. Choose ADSB.lol as the source to check this hex code without a token.'):
      tr(p+' не ответил вовремя. Автоповтора нет.',p+' did not respond in time. There is no automatic retry.'),
    origin:tr('Этот домен не разрешён. Откройте skyobs.fly.','This domain is not allowed. Open skyobs.fly.'),
    redirect:tr(p+' ответил перенаправлением. Ключ дальше не передавался.',p+' replied with a redirect. The key was not passed on.'),
    format:tr(p+' ответил, но данные не соответствуют формату. Ничего не сохранено.',p+' replied, but the data has an unexpected format. Nothing was saved.'),
    endpoint:tr('Эта операция не поддерживается.','This operation is not supported.')
  }
  if(Object.hasOwn(local,error))return local[error]
  if(status===429)return (error==='local_limit'?tr('Пауза в этой вкладке','Paused in this tab'):p+tr(' · лимит запросов',' · request limit'))+(retry?uiFormat(tr(' · повторите через %1$s с.',' · retry in %1$s s.'),retry):tr(' · повторите позже.',' · try again later.'))
  if(status===401)return p+(provider==='sky'?tr(' отклонил токен. Получите новый access_token.',' rejected the token. Get a new access_token.'):tr(' отклонил ключ. Проверьте продукт и значение ключа.',' rejected the key. Check the product and the key value.'))+' (HTTP '+(upstream||status)+')'
  if(status===403)return p+tr(' · доступ запрещён (403). ',' · access denied (403). ')+(provider==='oag'?tr('Проверьте доступ к Flight Instances v2 и Status.','Check your access to Flight Instances v2 and Status.'):provider==='rapid'?tr('Проверьте ключ RapidAPI и подписку AeroDataBox.','Check your RapidAPI key and AeroDataBox subscription.'):tr('Проверьте права доступа к методу.','Check your access rights to this method.'))
  if(status===400||status===422)return p+tr(' не принял параметры. Проверьте дату, номер и коды аэропортов.',' did not accept the parameters. Check the date, number and airport codes.')
  if(status===404)return p+tr(' не нашёл запись для этих параметров (404).',' found no record for these parameters (404).')
  return p+uiFormat(tr(' временно недоступен (HTTP %1$s). Автоповтора нет.',' is temporarily unavailable (HTTP %1$s). There is no automatic retry.'),(upstream||status))
}
export function positionText(provider,data,now=Date.now()){
  const label=providerLabels[provider]
  const x=data.position
  if(!x)return label+(data.partial?' · сигнал без координат или времени.':' · ответ получен, наблюдения с этим HEX нет.')
  const age=now-x.at
  const point=age< -30000||age>300000?'Время точки вне окна актуальности.':x.lat.toFixed(4)+', '+x.lon.toFixed(4)
  return label+' · '+x.hex.toUpperCase()+' · '+(x.callsign||'без позывного')+'\n'+new Date(x.at).toISOString().replace('T',' ').slice(0,19)+' UTC · '+point+'\nПринадлежность рейсу не проверена.'
}
