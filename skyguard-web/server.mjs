import {createServer} from 'node:http'
import {createHmac,randomBytes,timingSafeEqual} from 'node:crypto'
import {readFileSync,existsSync} from 'node:fs'
import {pathToFileURL} from 'node:url'
import {flight} from './model.mjs'
import {gateway} from './gateway.mjs'

const id = () => randomBytes(24).toString('base64url')
const mimeTypes = {
  '.html': 'text/html',
  '.js': 'text/javascript',
  '.mjs': 'text/javascript',
  '.css': 'text/css',
  '.json': 'application/json',
  '.txt': 'text/plain',
  '.svg': 'image/svg+xml',
  '.webmanifest': 'application/manifest+json'
}

export function checkTelegram(raw, token, now) {
  if (!token || !raw) return false
  const p = new URLSearchParams(raw)
  if (new Set(p.keys()).size !== p.size) return false
  const hash = p.get('hash')
  const age = Math.floor(now/1000) - Number(p.get('auth_date'))
  if (!/^[a-f0-9]{64}$/.test(hash) || !Number.isInteger(age) || age < -30 || age > 300) return false
  p.delete('hash')
  p.sort()
  const body = [...p].map(([k,v])=>k+'='+v).join('\n')
  const key = createHmac('sha256','WebAppData').update(token).digest()
  return timingSafeEqual(createHmac('sha256',key).update(body).digest(),Buffer.from(hash,'hex'))
}

export function createApp({clock=Date.now, botToken='', origin='', bot=null,providerFetch=fetch}={}) {
  const grants = new Map()
  return createServer(async (req,res)=>{
    res.setHeader('Cache-Control','no-store')
    res.setHeader('X-Content-Type-Options','nosniff')
    res.setHeader('Referrer-Policy','no-referrer')
    res.setHeader('Content-Security-Policy',"default-src 'self'; script-src 'self' 'wasm-unsafe-eval' https://telegram.org; worker-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https://server.arcgisonline.com https://tile.openstreetmap.org https://airport-data.com https://cdn.planespotters.net https://t.planespotters.net https://thumb.wikimedia.org https://upload.wikimedia.org https://cdn.jsdelivr.net https://pics.avs.io; connect-src 'self' https://api.open-meteo.com https://air-quality-api.open-meteo.com https://services.swpc.noaa.gov https://api.oag.com https://api.rasp.yandex-net.ru https://opensky-network.org https://aerodatabox.p.rapidapi.com https://api.adsb.lol https://opendata.adsb.fi https://api.planespotters.net; frame-src https://yandex.st https://yastatic.net https://rasp.yandex.ru; object-src 'none'; base-uri 'none'; form-action 'self'")
    function reply(status,data={}) {
      res.writeHead(status,{'Content-Type':'application/json'})
      res.end(JSON.stringify(data))
    }
    const path = req.url.split('?')[0]
    if(path.startsWith('/api/v1/')){
      const base=origin||'http://127.0.0.1:'+req.socket.localPort
      if(req.headers.host!==new URL(base).host)return reply(403)
      try{
        const chunks=[]
        let count=0
        for await(const part of req){
          count+=part.length
          if(count>768)return reply(413)
          chunks.push(part)
        }
        const request=new Request(base+req.url,{method:req.method,headers:req.headers,body:count?Buffer.concat(chunks):undefined})
        const result=await gateway(request,providerFetch)
        res.writeHead(result.status,Object.fromEntries(result.headers))
        return res.end(await result.text())
      }catch{return reply(400)}
    }
    let filePath = path === '/' ? '/index.html' : path
    const fullPath = new URL('.' + filePath, import.meta.url)
    if (req.method === 'GET' && ['/index.html','/style.css','/theme.js','/sw.js','/icon.svg','/manifest.webmanifest','/catalog.json','/visa-rules.json','/credits.txt','/jsqr.js','/pdf.min.mjs','/pdf.worker.min.mjs','/ocr.mjs','/ocr-worker.js','/ocr-core.js','/eng.traineddata.gz','/rus.traineddata.gz','/document-reader.mjs','/zxing.js',...['app','storage-io','ios-bridge','agent','liveries-205','model','builder','journal','stats','routes','sources','normalize','api-client','feed-settings','personal-api','airport-zones','live-extras','ics','skyobs-backup','wallet-backup-flow','trip-events','favt','wallet','country-info','airport-card','mrz','visa','pass-enrich','qr','barcode-scan','i18n','i18n-texts','i18n-bcsm','i18n-de-es','terms','baggage','boarding-rules','pdf417','pass-code'].map(n=>'/'+n+'.mjs')].includes(filePath) && existsSync(fullPath)) {
      const ext = filePath.slice(filePath.lastIndexOf('.'))
      const mime = mimeTypes[ext] || (filePath.endsWith('.mjs') ? 'text/javascript' : 'text/plain')
      res.writeHead(200, {'Content-Type': mime + '; charset=utf-8', 'Cache-Control': 'no-store'})
      return res.end(readFileSync(fullPath))
    }
    if (req.method!=='POST' || req.headers['content-type']!=='application/json') return reply(404)
    const base = origin || 'http://127.0.0.1:'+req.socket.localPort
    if (req.headers.origin!==base || req.headers.host!==new URL(base).host) return reply(403)
    try {
      let raw=''
      for await (const chunk of req) {
        raw+=chunk
        if(raw.length>16384) return reply(413)
      }
      const input=JSON.parse(raw)
      const now=clock()
      for (const [key,g] of grants) if(g.expires<=now) grants.delete(key)
      if(path==='/subscribe'){
        if(!bot||!checkTelegram(input.initData,botToken,now))return reply(401)
        const user=JSON.parse(new URLSearchParams(input.initData).get('user'))
        return reply(bot.add(user.id,input.row)?200:403)
      }
      if(path==='/telegram') return reply(checkTelegram(input.initData,botToken,now)?200:401)
      if(path==='/issue') {
        const row=flight(input)
        const key=id()
        const expires=now+86400000
        const owner=id()
        grants.set(key,{row,expires,owner,updated:now})
        return reply(200,{key,expires,owner})
      }
      if(path==='/view') {
        const grant=grants.get(input.key)
        if(!grant || grant.expires<=now) return reply(404)
        return reply(200,{...grant.row,updated:grant.updated,expires:grant.expires})
      }
      if(path==='/revoke') {
        const grant=grants.get(input.key)
        if(!grant||grant.owner!==input.owner) return reply(404)
        grants.delete(input.key)
        return reply(200,{})
      }
      return reply(404)
    } catch {
      return reply(400)
    }
  })
}

// Standalone site, including the optional local container. No shared account or bot credentials.
export function siteOptions(env){
  const port=Number(env.PORT||4173)
  if(!Number.isInteger(port)||port<1||port>65535)throw Error('Invalid PORT')
  const container=env.SKYGUARD_CONTAINER==='1'
  const loopback='http://127.0.0.1:'+port
  const origin=env.WEB_ORIGIN||loopback
  const url=new URL(origin)
  if(url.origin!==origin||url.protocol!=='https:'&&(container||origin!==loopback))throw Error('Use the exact HTTPS origin in WEB_ORIGIN')
  return {port,host:container?'0.0.0.0':'127.0.0.1',origin}
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  const {port,host,origin}=siteOptions(process.env)
  createApp({origin}).listen(port,host,()=>console.log('SkyObs · '+origin))
}
