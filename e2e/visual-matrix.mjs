import {test,expect} from '@playwright/test'

// A single frozen forecast lets us compare the same conditions in all languages.
const cities = {ru:'Москва',en:'Moscow',hr:'Moskva',bs:'Moskva','sr-Latn':'Moskva',sr:'Москва',
  'cnr-Latn':'Moskva','cnr-Cyrl':'Москва',de:'Moskau',es:'Moscú'}
const forecast = {
  current:{temperature_2m:-2,weather_code:71,precipitation:0.4,wind_speed_10m:4},
  daily:{time:['2026-12-29'],temperature_2m_min:[-2],temperature_2m_max:[0],weather_code:[71],
    snowfall_sum:[2.9],uv_index_max:[0.4],precipitation_probability_max:[93]},
}
import fs from 'node:fs'
import {fileURLToPath} from 'node:url'
const out = new URL('../build/visual-435/web/',import.meta.url)
test('visual profiles',async({page,baseURL})=>{
  test.setTimeout(1800000)
  fs.mkdirSync(out,{recursive:true})
  const log=new URL('checks.jsonl',out)
  fs.writeFileSync(log,'')
  const errors=[]
  page.on('pageerror',err=>errors.push(err.message))
  await page.setViewportSize({width:360,height:800})
  await page.route('**/*',route=>{
    const url=new URL(route.request().url())
    if(url.origin===new URL(baseURL).origin)return route.continue()
    if(url.hostname==='api.open-meteo.com')return route.fulfill({json:forecast})
    if(url.hostname==='air-quality-api.open-meteo.com')return route.fulfill({json:{current:{european_aqi:23,pm2_5:7.8}}})
    return route.abort()
  })
  await page.goto('/')

  await page.locator('#demo').click()
  await page.locator('#cards .flightDisclosure').first().waitFor()
  const click = sel=>page.locator(sel).first().evaluate(el=>el.click())
  const close = ()=>page.evaluate(()=>document.querySelectorAll('dialog[open]').forEach(d=>d.close()))
  for(const size of [150,100])for(const theme of ['light','dark'])for(const shape of ['clean','soft'])
    for(const lang of Object.keys(cities)){
      const profile=[lang,theme,shape,size].join('-')
      console.log(profile)
      await page.evaluate(async({lang,theme,shape})=>{
        const {setWebLang}=await import('/i18n.mjs')
        window.skyobsApplyLang(setWebLang(lang))
        window.skyobsTheme.set(theme)
        window.skyobsTheme.setShape(shape)
        if(window.skyobsTheme.current!==theme||document.documentElement.dataset.shape!==shape)throw Error('profile')
      },{lang,theme,shape})
      async function shot(name,selector){
        const id=profile+'-'+name
        await page.locator(selector).first().waitFor({state:'visible',timeout:5000})
        await page.evaluate(async size=>{
          window.scrollTo(0,0)
          await document.fonts.ready
          const nodes=[...document.querySelectorAll('body *')].filter(n=>n.clientWidth&&
            (n.matches('input,select,textarea')||[...n.childNodes].some(c=>c.nodeType===3&&c.textContent.trim())))
          const values=nodes.map(n=>[n,parseFloat(getComputedStyle(n).fontSize),n.style.fontSize])
          if(size!==100)for(const [n,v] of values)n.style.fontSize=v*size/100+'px'
          await new Promise(requestAnimationFrame)
          window.restoreFonts=()=>{for(const [n,,v] of values)n.style.fontSize=v}
        },size)
        if(['settings','keys','data','directory'].includes(name)){
          const overflow=await page.locator('dialog[open] .settingsHubTabs button').evaluateAll(buttons=>
            buttons.filter(b=>b.scrollWidth>b.clientWidth+1).map(b=>b.innerText))
          expect.soft(overflow,id).toEqual([])
        }
        if(!process.env.SKYOBS_LAYOUT_ONLY) await page.screenshot({path:fileURLToPath(new URL(id+'.jpg',out)),type:'jpeg',quality:76,scale:'css',animations:'disabled'})
        const issues=await page.evaluate(()=>{
          const root=document.querySelector('dialog[open]')||document.body
          const bad=[...root.querySelectorAll('button, label, h1,h2,h3,strong,small,summary, [role=tab]')]
            .filter(n=>n.clientWidth&&!n.closest('.srOnlyLabel,[hidden]')&&
              (n.scrollWidth>n.clientWidth+2||n.scrollHeight>n.clientHeight+2))
            .map(n=>[n.id||n.className||n.tagName,n.innerText.slice(0,50)])
          if(document.documentElement.scrollWidth>innerWidth+1)bad.push(['body','width'])
          window.restoreFonts()
          return bad
        })
        fs.appendFileSync(log,JSON.stringify({id,issues})+'\n')
      }
      for(const [tab,name] of Object.entries({search:'schedule',wallet:'wallet',boards:'airports',stats:'stats',flights:'flights'})){
        await click('[data-tab-btn='+tab+']')
        await shot(name,'[data-tab-btn='+tab+'][aria-pressed=true]')
      }
      await click('#add')
      await shot('add','#manualAdd')
      await click('#manualAdd')
      await shot('manual','#editor')
      await close()
      for(const [btn,name,dialog] of [['custom','settings','builder'],['settings','keys','keys'],['dataHubBtn','data','dataHub'],['guideOpen','directory','directory'],['search','finder','finder']]){
        await click('#'+btn)
        await shot(name,'#'+dialog)
        await close()
      }
      await page.evaluate(async lang=>{
        const {openRichAirportDialog}=await import('/airport-card.mjs')
        openRichAirportDialog({code:'VKO',catalog:await (await fetch('/catalog.json')).json(),lang})
      },lang)
      await shot('airport','#airportInfo')
      await click('#airportInfo .apTabs button:nth-child(2)')
      await shot('weather','#airportInfo .airportTiles:visible')
      await close()
    }
  expect(errors).toEqual([])
})
