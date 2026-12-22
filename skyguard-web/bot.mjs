import {lookup} from './provider.mjs'
import {wall} from './routes.mjs'
import {flight} from './model.mjs'
export function subscriptions({allowed,airports,clock=Date.now}){
  const users=new Map()
  function list(id){
    const rows=(users.get(id)||[]).filter(s=>s.row.arrival+10800000>clock())
    users.set(id,rows)
    return rows
  }
  function add(id,input){
    const row=flight(input)
    if(!allowed.has(id)||!airports[row.from]?.[2]||row.arrival+10800000<=clock())return false
    const rows=list(id)
    if(rows.some(s=>s.row.number===row.number&&s.row.departure===row.departure&&s.row.from===row.from&&s.row.to===row.to))return true
    if(rows.length>=5)return false
    rows.push({row})
    return true
  }
  function command(id,text){
    if(!allowed.has(id))return null
    const rows=list(id)
    if(text==='/start')return 'SkyObs · откройте Mini App в меню, включите Telegram в «Мой SkyObs» и нажмите «Подписаться» на рейсе. /list — рейсы, /stop — отключить всё. Подписки действуют до перезапуска стенда.'
    if(text==='/list')return rows.map(({row:r},i)=>r.number+' '+r.from+' → '+r.to+' '+wall(r.departure,airports[r.from][2])+' · /stop_'+(i+1)).join('\n')||'Нет подписок.'
    if(text==='/stop'){users.delete(id);return 'Все подписки отключены.'}
    if(/^\/stop_[1-5]$/.test(text))return rows.splice(Number(text.slice(-1))-1,1).length?'Подписка отключена.':'Проверьте /list.'
    return null
  }
  async function tick(key,send,search=lookup){
    for(const id of users.keys())for(const item of list(id)){
      const {number,from,to,departure}=item.row
      if(departure-clock()>86400000)continue
      const [status,data]=await search({key,number,from,to,date:wall(departure,airports[from][2]).slice(0,10)})
      if(status!==200||!list(id).includes(item))continue
      const matches=data.filter(r=>r.departure===departure)
      if(matches.length!==1)continue
      const r=matches[0]
      const label=(ev,code)=>ev&&((ev.actual?'факт ':'прогноз ')+wall(ev.time,airports[code]?.[2]||'UTC'))
      const value=[r.status,r.gate&&'Гейт '+r.gate,r.terminal&&'Терминал '+r.terminal,label(r.dep,from)&&'Вылет '+label(r.dep,from),label(r.arr,to)&&'Прилёт '+label(r.arr,to)].filter(Boolean).join(' · ')
      if(item.last!==value){
        await send(id,number+' '+from+' → '+to+' · OAG · '+value)
        item.last=value
      }
    }
  }
  return {add,command,tick}
}
export function startBot(bot,token,key){
  let offset=0,busy=false
  async function telegram(method,body){
    const res=await fetch('https://api.telegram.org/bot'+token+'/'+method,{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body),signal:AbortSignal.timeout(35000)})
    if(!res.ok)throw Error('telegram')
    return (await res.json()).result
  }
  const send=(chat_id,text)=>telegram('sendMessage',{chat_id,text})
  async function poll(){
    try{
      const updates=await telegram('getUpdates',{offset,timeout:25,allowed_updates:['message']})
      for(const u of updates){
        offset=u.update_id+1
        const m=u.message
        if(m?.chat?.type!=='private'||m.from?.id!==m.chat.id)continue
        const answer=bot.command(m.chat.id,m.text)
        if(answer)await send(m.chat.id,answer)
      }
      setTimeout(poll,500)
    }catch{setTimeout(poll,30000)}
  }
  poll()
  setInterval(async()=>{
    if(busy)return
    busy=true
    try{await bot.tick(key,send)}catch{console.warn('Notification cycle failed')}finally{busy=false}
  },600000)
}
