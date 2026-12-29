import {test,expect} from '@playwright/test'

// A single frozen forecast lets us compare the same conditions in all languages.
const cities = {ru:'Москва',en:'Moscow',hr:'Moskva',bs:'Moskva','sr-Latn':'Moskva',sr:'Москва',
  'cnr-Latn':'Moskva','cnr-Cyrl':'Москва',de:'Moskau',es:'Moscú'}
const forecast = {
  current:{temperature_2m:-2,weather_code:71,precipitation:0.4,wind_speed_10m:4},
  daily:{time:['2026-12-29'],temperature_2m_min:[-2],temperature_2m_max:[0],weather_code:[71],
    snowfall_sum:[2.9],uv_index_max:[0.4],precipitation_probability_max:[93]},
}
test('airport weather fits a narrow screen across all languages',async({page,baseURL},info)=>{
  test.setTimeout(120000)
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
  for(const [lang,city] of Object.entries(cities)){
    await page.evaluate(async lang=>{
      const {openRichAirportDialog}=await import('/airport-card.mjs')
      const {setWebLang}=await import('/i18n.mjs')
      window.skyobsApplyLang(setWebLang(lang))
      openRichAirportDialog({code:'VKO',catalog:await (await fetch('/catalog.json')).json(),lang})
    },lang)
    const dialog=page.locator('#airportInfo')
    await expect(dialog).toContainText(city)
    await dialog.locator('.apTabs button').nth(1).click()
    const tiles=dialog.locator('.airportTiles:visible')
    await expect(tiles).toContainText('AQI 23')
    await expect.soft(tiles).toContainText(lang==='en'?'7.8 µg/m³':'7,8 µg/m³')
    await expect.soft(dialog.locator('.apDayDetail')).toContainText(lang==='en'?'2.9':'2,9')
    await expect.soft(dialog.locator('.apDayDetail')).not.toContainText('M12')
    await tiles.scrollIntoViewIfNeeded()
    await page.screenshot({path:info.outputPath('VKO-'+lang+'.png'),animations:'disabled'})
    const overflow=await tiles.locator('small,strong').evaluateAll(nodes=>nodes.filter(n=>n.scrollWidth>n.clientWidth+1||n.scrollHeight>n.clientHeight+1).map(n=>n.textContent))
    expect.soft(overflow,lang).toEqual([])
    const hero=dialog.locator('.apWxHero')
    await hero.evaluate(el=>{
      for(const n of el.querySelectorAll('strong,small,.apWxGlyph')){
        n.style.fontSize=(parseFloat(getComputedStyle(n).fontSize)*1.5)+'px'
      }
    })
    const clipped=await hero.evaluate(el=>[el,...el.querySelectorAll('strong,small')]
      .filter(n=>n.scrollWidth>n.clientWidth+2||n.scrollHeight>n.clientHeight+2).map(n=>n.innerText))
    expect.soft(clipped,lang+' 150%').toEqual([])
    await dialog.evaluate(node=>node.close())
  }
  expect(errors).toEqual([])
})
