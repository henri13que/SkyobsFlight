import test from 'node:test'
import assert from 'node:assert/strict'
import {once} from 'node:events'
import {cpSync,mkdtempSync,readdirSync,readFileSync,rmSync,statSync} from 'node:fs'
import {tmpdir} from 'node:os'
import {join} from 'node:path'
import {fileURLToPath,pathToFileURL} from 'node:url'
import {createApp} from './server.mjs'

const web=fileURLToPath(new URL('.',import.meta.url))
/** The subset of .dockerignore syntax used here: one name or *.ext per line, the last match wins. */
function shipped(name){
  let ignored=false
  for(const line of readFileSync(join(web,'.dockerignore'),'utf8').split(/\r?\n/).filter(Boolean)){
    const keep=line.startsWith('!'),mask=line.replace(/^!/,'')
    if(new RegExp('^'+mask.replace(/[.]/g,'\\.').replace('*','.*')+'$').test(name))ignored=!keep
  }
  return !ignored
}
const files=readdirSync(web).filter(name=>statSync(join(web,name)).isFile())

test('the Docker image holds every file the site serves and no tests, bot or settings',async()=>{
  const app=createApp();app.listen(0,'127.0.0.1');await once(app,'listening')
  try{
    for(const name of files){
      const {status}=await fetch('http://127.0.0.1:'+app.address().port+'/'+name)
      if(status===200)assert.ok(shipped(name),name+' is served but missing from the image')
    }
  }finally{app.close()}
  for(const name of [...files.filter(n=>n.endsWith('.test.mjs')),'bot.mjs','provider.mjs','.env','compose.yaml','cron-favt'])assert.equal(shipped(name),false,name)
})

test('the server starts from the image files alone',async()=>{
  const dir=mkdtempSync(join(tmpdir(),'skyobs-image-'))
  try{
    for(const name of files.filter(shipped))cpSync(join(web,name),join(dir,name))
    const image=await import(pathToFileURL(join(dir,'server.mjs')).href)
    const app=image.createApp();app.listen(0,'127.0.0.1');await once(app,'listening')
    try{
      const base='http://127.0.0.1:'+app.address().port
      assert.equal((await fetch(base+'/api/v1/health')).status,200)
      // Every module that a served module imports must be served too.
      for(const name of files.filter(n=>n.endsWith('.mjs')&&shipped(n))){
        const page=await fetch(base+'/'+name)
        if(page.status!==200)continue
        for(const [,dep] of (await page.text()).matchAll(/from ['"]\.\/([^'"]+)['"]/g))assert.equal((await fetch(base+'/'+dep)).status,200,name+' → '+dep)
      }
    }finally{app.close()}
  }finally{rmSync(dir,{recursive:true,force:true})}
})
