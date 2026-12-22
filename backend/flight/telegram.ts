import {createHmac,timingSafeEqual} from 'node:crypto'

// Return only the verified user ID. Never log the signed payload.
export function telegramUser(raw:unknown,token:string,now=Date.now()):string|null {
  if(!token||typeof raw!=='string'||!raw||raw.length>8192)return null
  const params=new URLSearchParams(raw)
  if(new Set(params.keys()).size!==params.size)return null
  const hash=params.get('hash'),date=params.get('auth_date')
  if(!hash||!/^[0-9a-f]{64}$/i.test(hash)||!date||!/^\d{10}$/.test(date))return null
  const age=Math.floor(now/1000)-Number(date)
  if(age<0||age>300)return null
  params.delete('hash')
  const signed=[...params.keys()].sort().map(k=>k+'='+params.get(k)).join('\n')
  const secret=createHmac('sha256','WebAppData').update(token).digest()
  const expected=createHmac('sha256',secret).update(signed).digest()
  if(!timingSafeEqual(expected,Buffer.from(hash,'hex')))return null
  try{
    const {id}=JSON.parse(params.get('user')||'{}')
    return Number.isSafeInteger(id)&&id>0?String(id):null
  }catch{return null}
}
export function checkTelegramInitData(raw:string,token:string){return telegramUser(raw,token)!==null}
