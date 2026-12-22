import {createInterface} from 'node:readline/promises'
import {spawn} from 'node:child_process'
import {createApp} from './server.mjs'
import {siteVersion,personalVersion} from './personal-api.mjs'

async function siteOK(url) {
  try {
    const r=await fetch(url,{redirect:'error',signal:AbortSignal.timeout(6000)})
    const html=await r.text()
    if(!r.ok||!html.includes('SkyObs')||!html.includes('/app.mjs')||!html.includes('TEST '+siteVersion))return false
    const health=await fetch(new URL('/api/v1/health',url),{redirect:'error',signal:AbortSignal.timeout(6000)})
    const data=await health.json()
    return health.ok&&data.version===siteVersion&&data.protocol===personalVersion&&data.personal===true
  } catch {return false}
}
async function launch(){
  const url='http://127.0.0.1:4173/'
  if(!await siteOK(url)){
    const server=createApp()
    await new Promise((resolve,reject)=>server.once('error',reject).listen(4173,'127.0.0.1',resolve))
    console.log('Keep this window open. Ctrl+C stops SkyObs.')
  }
  console.log(url)
  spawn('rundll32.exe',['url.dll,FileProtocolHandler',url],{windowsHide:true,stdio:'ignore'}).unref()
}
async function setup(){
  if(!process.stdin.isTTY) throw Error()
  const {Writable}=await import('node:stream')
  let muted=false
  const output=new Writable({write(chunk,enc,done){if(muted)done();else process.stdout.write(chunk,enc,done)}})
  const rl=createInterface({input:process.stdin,output,terminal:true,historySize:0})
  try {
    const expected='SkyGuardflightbot'
    console.log('TEST ONLY: https://skyobs.pages.dev/ - use the test bot token only.')
    console.log('Configuring @'+expected)
    process.stdout.write('Paste token from BotFather (hidden, not saved), then press Enter: ')
    muted=true
    let token
    try {token=(await rl.question('')).trim()} finally {muted=false;console.log()}
    if(!/^\d+:[\w-]+$/.test(token))throw Error()
    async function api(method,body={}){
      const r=await fetch('https://api.telegram.org/bot'+token+'/'+method,{
        method:'POST',redirect:'error',headers:{'Content-Type':'application/json'},
        body:JSON.stringify(body),signal:AbortSignal.timeout(12000)})
      const response=await r.json()
      if(!response.ok)throw Error()
      return response.result
    }
    const bot=await api('getMe')
    if(bot.username.toLowerCase()!==expected.toLowerCase())throw Error()
    console.log('Verified https://t.me/'+bot.username)
    const url='https://skyobs.pages.dev'
    if(!url.startsWith('https://') || new URL(url).origin!==url || !await siteOK(url))throw Error()
    if(await rl.question('Replace menu of @'+bot.username+' with '+url+'? Type YES: ')!=='YES')return
    await api('setChatMenuButton',{menu_button:{type:'web_app',text:'SkyObs',web_app:{url}}})
    const menu=await api('getChatMenuButton')
    if(menu.type!=='web_app'||menu.web_app.url.replace(/\/$/,'')!==url)throw Error()
    console.log('Menu verified. Open the bot and tap SkyObs.')
  } finally {rl.close()}
}
try{
  if(process.argv[2]==='start')await launch()
  else if(process.argv[2]==='telegram')await setup()
  else if(process.argv[2]==='check')console.log(await siteOK('http://127.0.0.1:4173/')?'OK':'Offline')
}catch{console.error('Check port 4173, bot username, token, HTTPS address and network.');process.exitCode=1}
