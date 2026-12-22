import { createServer } from 'node:http'
import { randomBytes } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

const id = () => randomBytes(24).toString('base64url')
const page = readFileSync(new URL('index.html', import.meta.url))
const script = readFileSync(new URL('view.js', import.meta.url))

export function pilot(clock = Date.now) {
  const grants = new Map()
  function issue({ number, airport, terminal, eta, updated }, ttl = 3600000) {
    if (!/^[A-Z0-9]{2,3}\d{1,4}$/.test(number) || !/^[A-Z]{3}$/.test(airport) ||
        !/^[A-Z0-9]{1,4}$/.test(terminal) || !Number.isSafeInteger(updated) ||
        !/^\d{4}-\d\d-\d\dT\d\d:\d\d[+-]\d\d:\d\d$/.test(eta) ||
        !Number.isSafeInteger(ttl) || ttl <= 0 || ttl > 86400000) throw Error('Invalid snapshot')
    const token = id()
    const expires = clock() + ttl
    grants.set(token, { number, airport, terminal, eta, updated, expires })
    return { token, revoke: () => grants.delete(token) }
  }
  const server = createServer((req, res) => {
    res.setHeader('Cache-Control', 'no-store')
    res.setHeader('Referrer-Policy', 'no-referrer')
    res.setHeader('Content-Security-Policy', "default-src 'none'; script-src 'self'; style-src 'unsafe-inline'; connect-src 'self'")
    res.setHeader('X-Content-Type-Options', 'nosniff')
    if (req.method === 'GET' && (req.url === '/' || req.url === '/view.js')) {
      res.setHeader('Content-Type', req.url === '/' ? 'text/html; charset=utf-8' : 'text/javascript; charset=utf-8')
      return res.end(req.url === '/' ? page : script)
    }
    if (req.method === 'POST' && req.url === '/snapshot') {
      for (const [key, value] of grants) if (value.expires <= clock()) grants.delete(key)
      const grant = grants.get(req.headers['x-flight-link'])
      if (grant) {
        res.setHeader('Content-Type','application/json')
        return res.end(JSON.stringify(grant))
      }
    }
    res.writeHead(404).end()
  })
  return { server, issue }
}

if (process.argv[1] && pathToFileURL(process.argv[1]).href === import.meta.url) {
  const {server, issue} = pilot()
  const demo = issue({ number:'ZZ101', airport:'HKG', terminal:'1', eta:'2026-12-19T18:19+08:00', updated:Date.now() })
  server.listen(0, '127.0.0.1', () => {
    console.log('http://127.0.0.1:' + server.address().port + '/#' + demo.token)
    console.log('Enter — отозвать ссылку. Ctrl+C — остановить.')
    process.stdin.once('data', demo.revoke)
  })
}
