"""Offline release checks for both distributions. Run after python pages.py."""
import hashlib
import json
import re
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1]
visa_copies = [
    root / 'data' / 'visa-rules.json',
    root / 'app' / 'src' / 'main' / 'assets' / 'visa-rules.json',
    root / 'skyguard-web' / 'visa-rules.json',
]
visa_hashes = {p: hashlib.sha256(p.read_bytes()).hexdigest() for p in visa_copies}
assert len(set(visa_hashes.values())) == 1, f'visa-rules.json mismatch: {visa_hashes}'

build = root / 'build'
with ZipFile(build/'skyobs-pages.zip') as pages, ZipFile(build/'SkyObs-Web-1.4.5-local.zip') as local:
    for archive in (pages, local):
        files = set(archive.namelist())
        assert archive.testzip() is None
        assert len(files)==len(archive.namelist())
        assert not {'provider.mjs','bot.mjs','.env'}.intersection(files)
        for name in files:
            assert re.fullmatch(r'[a-zA-Z0-9_][a-zA-Z0-9_.-]*', name)
            assert not name.endswith(('.test.mjs','.csv','.apk','.key','.pem','.pfx','.log','.env'))
            if name.endswith(('.mjs','.js','.html')):
                data=archive.read(name).decode()
                assert 'staging-skyobs-backend-' not in data
                assert 'test-only-local' not in data and 'demo-invalid' not in data
                assert not re.search(r'\b[0-9]{8,12}:[a-zA-Z0-9_-]{30,}\b',data)
                for imported in re.findall(r"from ['\"]\./([^'\"]+)['\"]",data):
                    assert imported in files,(name,imported)
        index_html = archive.read('index.html').decode('utf8')
        assert '1.4.5' in index_html
        assert re.search(r'/style\.css\?v=[0-9a-f]{8}"', index_html), 'Missing cache-busting ?v= on /style.css'
        assert re.search(r'/theme\.js\?v=[0-9a-f]{8}"', index_html), 'Missing cache-busting ?v= on /theme.js'
        assert re.search(r'/app\.mjs\?v=[0-9a-f]{8}"', index_html), 'Missing cache-busting ?v= on /app.mjs'
        assert 'sw.js' in files, 'Missing offline Service Worker sw.js'
        assert 'manifest.webmanifest' in files, 'Missing PWA manifest.webmanifest'
        # E03: Every CORE_ASSETS entry in sw.js must exist in the packaged bundle,
        # and every static ES import reachable from app.mjs / track.mjs must be precached.
        sw_text = archive.read('sw.js').decode('utf8')
        assert 'Promise.allSettled' not in sw_text, 'sw.js install must be atomic (no Promise.allSettled)'
        sw_block = re.search(r'const CORE_ASSETS = \[(.*?)\]', sw_text, re.S)
        assert sw_block, 'Missing CORE_ASSETS array in sw.js'
        sw_assets = set(re.findall(r"'([^']+)'", sw_block.group(1)))
        for entry in sw_assets:
            if entry == '/':
                continue
            rel = entry.lstrip('/')
            assert rel in files, f'sw.js precache entry missing from package: {entry}'
        static_graph = set()
        stack = ['app.mjs', 'track.mjs']
        while stack:
            cur = stack.pop()
            if cur in static_graph:
                continue
            static_graph.add(cur)
            src = archive.read(cur).decode('utf8')
            for imp in re.findall(r"(?:from|import)\s+['\"]\./([^'\"]+)['\"]", src):
                stack.append(imp)
        missing_in_sw = sorted(m for m in static_graph if '/' + m not in sw_assets)
        assert not missing_in_sw, f'Static ES modules missing from sw.js CORE_ASSETS: {missing_in_sw}'
        # F03: Verify HTML pages and all local static resources referenced by index.html / track.html are precached.
        for html_page in ('index.html', 'track.html'):
            assert '/' + html_page in sw_assets, f'Missing HTML shell in sw.js CORE_ASSETS: /{html_page}'
            html_src = archive.read(html_page).decode('utf8')
            for ref in re.findall(r'(?:src|href)=["\'](/[^"\'?#]+)', html_src):
                if ref.startswith('/api/'):
                    continue
                if ref.lstrip('/') in files:
                    assert ref in sw_assets, f'Static resource {ref} from {html_page} missing in sw.js CORE_ASSETS'
    headers_text = pages.read('_headers').decode('utf8')
    assert 'https://opendata.adsb.fi' in headers_text, 'Missing opendata.adsb.fi in CSP connect-src'
    assert 'https://api.adsb.lol' in headers_text, 'Missing api.adsb.lol in CSP connect-src'
    assert not {'server.mjs','setup.mjs','gateway.mjs'}.intersection(pages.namelist())
    assert json.loads(pages.read('_routes.json'))=={'version':1,'include':['/api/v1/*'],'exclude':[]}
    for name in set(local.namelist()).intersection(pages.namelist()):
        assert local.read(name)==pages.read(name)
    with tempfile.TemporaryDirectory(dir=build) as tmp:
        local.extractall(tmp)
        worker=Path(tmp)/'bundle.mjs'
        worker.write_bytes(pages.read('_worker.js'))
        for name in Path(tmp).glob('*.mjs'):
            subprocess.run(['node','--check',name.name],cwd=tmp,check=True)
        source=r"""
import assert from 'node:assert/strict'
import {once} from 'node:events'
import app from './bundle.mjs'
import {createApp} from './server.mjs'
const host='https://app.example'
const check=async response=>{
  assert.equal(response.status,200)
  assert.match(response.headers.get('cache-control'),/no-store/)
  const body=await response.json()
  assert.equal(body.version,'1.4.5')
  assert.equal(body.protocol,'0.7.5')
  assert.equal(body.personal,true)
  assert.deepEqual(body.providers,['oag','rapid','yandex','sky','adsb','variflight','variflight_mcp','skylink'])
}
await check(await app.fetch(new Request(host+'/api/v1/health'),{}))
const options={method:'POST',headers:{Origin:host,'Content-Type':'application/json'},body:'{"date":"2026-12-21","number":"TK2"}'}
const refused=await app.fetch(new Request(host+'/api/v1/oag',options),{})
assert.equal(refused.status,401)
assert.equal((await refused.json()).error,'missing_key')
const sent=await app.fetch(new Request(host+'/'),{ASSETS:{fetch:async()=>new Response('asset')}})
assert.equal(await sent.text(),'asset')
const s=createApp()
s.listen(0,'127.0.0.1')
await once(s,'listening')
try {
 const url='http://127.0.0.1:'+s.address().port
 await check(await fetch(url+'/api/v1/health'))
 const html=await (await fetch(url+'/')).text()
 assert.match(html,/1\.4\.5/)
 for(const asset of ['app.mjs','stats.mjs','sources.mjs','personal-api.mjs','normalize.mjs','style.css','catalog.json']){
    assert.equal((await fetch(url+'/'+asset)).status,200)
 }
 for(const asset of ['server.mjs','setup.mjs','gateway.mjs','provider.mjs']){
    assert.equal((await fetch(url+'/'+asset)).status,404)
 }
}finally{s.close()}
"""
        subprocess.run(['node','--input-type=module','-'],input=source.encode(),cwd=tmp,check=True,timeout=40)
    print('Pages and portable Node distribution OK.',len(pages.namelist()),len(local.namelist()))
