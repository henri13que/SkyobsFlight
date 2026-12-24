import {personalRequest,personalVersion,requestFor,validKey,endpointNames} from './personal-api.mjs'
import {flight} from './model.mjs'

export const providerLabels={oag:'OAG Flight Info',rapid:'AeroDataBox',yandex:'Яндекс Расписания',sky:'OpenSky',adsb:'ADSB.lol',variflight:'VariFlight MCP'}
const viaLabel=mode=>mode==='direct'?'напрямую':'через SkyObs'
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
    return data.rows.every(row=>row.source===(provider==='rapid'?'AeroDataBox':provider==='variflight'?'VariFlight':'OAG')&&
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
      if(!s.last)return 'Доступ ещё не проверен · '+path
      const stamp=new Date(s.last.checkedAt).toLocaleTimeString('ru',{hour:'2-digit',minute:'2-digit'})
      const last=s.last
      const label=last.error?
        ({rejected:'Ключ отклонён',denied:'Доступ запрещён',limited:'Лимит запросов'})[this.access(provider)]||'Проверка не пройдена':
        'Ответ получен'
      return label+' · '+(last.upstream||last.status)+' · '+path+' · '+stamp
    }
  }
}
export function explain(provider,result,mode='gateway'){
  const p=providerLabels[provider]||'Источник'
  const {status,error,upstream,retry}=result
  const local={
    credential:'Проверьте формат ключа. Вставьте значение без кавычек и названия заголовка.',
    missing_key:'Укажите личный ключ '+p+' в «Мои API».',
    input:'Проверьте поля запроса.',flight:'Введите номер рейса или трёхбуквенные коды разных аэропортов.',
    date:'Проверьте местную дату рейса.',station:'Укажите код IATA аэропорта, например LHR.',
    number:'Для AeroDataBox укажите номер рейса и дату.',hex:'Введите шесть символов ICAO24, например 406531.',
    changed:'Настройки изменились. Результат предыдущего запроса отброшен.',
    gateway_network:'Нет связи с сайтом SkyObs. Проверьте интернет.',
    gateway_response:'Обработчик SkyObs не ответил в ожидаемом формате. Обновите страницу.',
    gateway_timeout:'Сайт не получил ответ вовремя. Проверьте соединение.',
    network:mode==='direct'?'Браузер не смог прочитать ответ '+p+'. Выберите «Через SkyObs» в «Мои API».':'Сайт доступен, но подключиться к '+p+' не удалось.',
    timeout:provider==='sky'?'OpenSky не ответил вовремя. В «Источник» выберите ADSB.lol, чтобы проверить этот HEX без токена.':p+' не ответил вовремя. Автоповтора нет.',
    origin:'Этот домен не разрешён. Откройте skyobs.pages.dev.',
    redirect:p+' ответил перенаправлением. Ключ дальше не передавался.',
    format:p+' ответил, но данные не соответствуют формату. Ничего не сохранено.',
    endpoint:'Эта операция не поддерживается.'
  }
  if(Object.hasOwn(local,error))return local[error]
  if(status===429)return (error==='local_limit'?'Пауза в этой вкладке':p+' · лимит запросов')+(retry?' · повторите через '+retry+' с.':' · повторите позже.')
  if(status===401)return p+' отклонил '+(provider==='sky'?'токен. Получите новый access_token.':'ключ. Проверьте продукт и значение ключа.')+' (HTTP '+(upstream||status)+')'
  if(status===403)return p+' · доступ запрещён (403). '+(provider==='oag'?'Проверьте доступ к Flight Instances v2 и Status.':provider==='rapid'?'Проверьте ключ RapidAPI и подписку AeroDataBox.':'Проверьте права доступа к методу.')
  if(status===400||status===422)return p+' не принял параметры. Проверьте дату, номер и коды аэропортов.'
  if(status===404)return p+' не нашёл запись для этих параметров (404).'
  return p+' временно недоступен (HTTP '+(upstream||status)+'). Автоповтора нет.'
}
export function positionText(provider,data,now=Date.now()){
  const label=providerLabels[provider]
  const x=data.position
  if(!x)return label+(data.partial?' · сигнал без координат или времени.':' · ответ получен, наблюдения с этим HEX нет.')
  const age=now-x.at
  const point=age< -30000||age>300000?'Время точки вне окна актуальности.':x.lat.toFixed(4)+', '+x.lon.toFixed(4)
  return label+' · '+x.hex.toUpperCase()+' · '+(x.callsign||'без позывного')+'\n'+new Date(x.at).toISOString().replace('T',' ').slice(0,19)+' UTC · '+point+'\nПринадлежность рейсу не проверена.'
}
