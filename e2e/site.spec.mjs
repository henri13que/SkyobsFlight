import {readFile} from 'node:fs/promises'
import {fileURLToPath} from 'node:url'
import {test as base,expect} from '@playwright/test'

// The site runs from the repository, and every request to another host is refused: no key, no quota, no real provider.
const test=base.extend({
  page:async({page,baseURL},use)=>{
    const errors=[]
    page.on('pageerror',e=>errors.push(e.message))
    await page.route(url=>url.origin!==new URL(baseURL).origin,route=>route.abort())
    await page.route('**/api/v1/favt',route=>route.fulfill({json:{ok:false,posts:[],byAirport:{}}}))
    await use(page)
    expect(errors).toEqual([])
  },
})
const siteFile=name=>fileURLToPath(new URL('../skyguard-web/'+name,import.meta.url))
const tab=(page,name)=>page.locator(`#mainTabs [data-tab-btn="${name}"]`)
const localTime=ms=>new Date(ms+3*3600000).toISOString().slice(0,16)

test('рейс добавляется вручную и остаётся после перезагрузки',async({page})=>{
  await page.goto('/')
  await page.locator('#add').click()
  await page.locator('#manualAdd').click()
  const form=page.locator('#form')
  await form.locator('[name=number]').fill('SU6')
  await form.locator('[name=from]').fill('SVO')
  await form.locator('[name=to]').fill('LED')
  const departure=Date.now()+48*3600000
  await form.locator('[name=departure]').fill(localTime(departure))
  await form.locator('[name=arrival]').fill(localTime(departure+90*60000))
  await form.locator('[type=submit]').click()
  await expect(page.locator('#editor')).toBeHidden()
  await page.reload()
  const card=page.locator('#cards article')
  await expect(card).toHaveCount(1)
  await expect(card.locator('.from')).toContainText('SVO')
  await expect(card.locator('.to')).toContainText('LED')
})

test('посадочный талон добавляется из строки штрихкода и показывает код',async({page})=>{
  await page.goto('/')
  await tab(page,'wallet').click()
  await page.locator('.walletImportCard > summary').click()
  const future = new Date(Date.now() + 2 * 86400000)
  const startOfYear = new Date(Date.UTC(future.getUTCFullYear(), 0, 1))
  const julian = String(Math.floor((Date.UTC(future.getUTCFullYear(), future.getUTCMonth(), future.getUTCDate()) - startOfYear.getTime()) / 86400000) + 1).padStart(3, '0')
  await page.getByPlaceholder(/^M1IVANOV/).fill(`M1IVANOV/IVAN         EABC123 SVOISTTK 0414 ${julian}Y014A0023 100`)
  await page.getByRole('button',{name:'Добавить из BCBP'}).click()
  await page.reload()
  await tab(page,'wallet').click()
  const pass=page.locator('#walletSection .passFace').filter({hasText:'TK414'})
  await expect(pass).toHaveCount(1)
  await expect(pass).toContainText('14A')
  await expect(pass.locator('canvas, svg, img').first()).toBeVisible()
  await tab(page,'flights').click()
  const flight=page.locator('#cards .trackedCard').filter({hasText:'TK414'})
  await expect(flight.locator('.routeMapWrap .clientRoute')).toHaveCount(0)
  await flight.locator('.boardingShortcut button').click()
  await expect(page.locator('#walletSection .passFace').filter({hasText:'TK414'})).toBeVisible()
})

test('копия журнала восстанавливается после очистки браузера',async({page})=>{
  const password='e2e-password-2026'
  page.on('dialog',d=>d.type()==='prompt'?d.accept(password):d.accept())
  const openTools=async()=>{
    // The profile opens only after the airport directory has loaded.
    await page.waitForLoadState('networkidle')
    await tab(page,'stats').click()
    if(await page.locator('#dataToggle').getAttribute('aria-expanded')==='false')await page.locator('#dataToggle').click()
  }
  // The rows are drawn only after the group is opened.
  const own=page.locator('#personalList details').filter({hasText:'Мои отметки и ручные записи'})
  await page.goto('/')
  await openTools()
  await page.locator('#addLeg').click()
  const leg=page.locator('#editLeg')
  await leg.locator('[name=day]').fill('2026-05-10')
  await leg.locator('[name=from]').fill('SVO')
  await leg.locator('[name=to]').fill('IST')
  await leg.locator('[name=number]').fill('TK414')
  await leg.getByRole('button',{name:'Сохранить'}).click()
  await own.locator('summary').click()
  await expect(own).toContainText('TK414')
  await openTools()
  const submitSecretDialog=async()=>{
    const dlg=page.locator('dialog.inlinePromptDlg[open]')
    await expect(dlg).toBeVisible()
    const inputs=dlg.locator('input[type=password]')
    const count=await inputs.count()
    for(let i=0;i<count;i++)await inputs.nth(i).fill(password)
    await dlg.locator('button[type=submit]').click()
  }
  const download=page.waitForEvent('download')
  await page.locator('#exportSkyobs').click()
  await submitSecretDialog()
  // As a buffer: a path with Russian letters from the test title does not reach the browser in every locale.
  const file={name:'journal.skyobs',mimeType:'application/octet-stream',buffer:await readFile(await (await download).path())}

  await page.evaluate(()=>localStorage.clear())
  await page.reload()
  await openTools()
  await expect(own).toHaveCount(0)
  await page.locator('#skyobsFile').setInputFiles(file)
  await submitSecretDialog()
  await expect(page.locator('#personalList')).toContainText('· 1')
  await page.locator('#personalList summary').first().click()
  await expect(page.locator('#personalList')).toContainText('TK414')
})

test('клиентская ссылка открывает рейс, а отозванная его скрывает',async({page})=>{
  const now=Date.now()
  let revoked=false
  await page.route('**/api/v1/agent',route=>revoked?route.fulfill({status:410,json:{error:'gone'}}):route.fulfill({json:{
    revision:1,edited:now,expires:now+86400000,signature:'Агент',message:'Ждём вас у стойки',
    card:{number:'TK414',from:'SVO',to:'IST',departure:now+7200000,arrival:now+21600000,status:'По расписанию',updated:now},
  }}))
  // Cloudflare Pages serves these two files, the local server does not.
  await page.route('**/track',route=>route.fulfill({path:siteFile('track.html')}))
  await page.route('**/track.mjs',route=>route.fulfill({path:siteFile('track.mjs'),contentType:'text/javascript'}))
  const link='/track#'+'a'.repeat(64)
  await page.goto(link)
  const view=page.locator('#tracking')
  await expect(view).toContainText('TK414')
  await expect(view).toContainText('Ждём вас у стойки')
  revoked=true
  await page.reload()
  await expect(view).toContainText('Доступ завершён или ссылка недействительна.')
  await expect(view).not.toContainText('TK414')
})

test('без ключей и без сети открываются все разделы и сохранённый рейс',async({page,context})=>{
  await page.goto('/')
  await page.locator('#demo').click()
  await context.setOffline(true)
  for(const name of ['search','wallet','boards','stats','flights']){
    await tab(page,name).click()
    await expect(tab(page,name)).toHaveAttribute('aria-pressed','true')
  }
  await expect(page.locator('#cards article')).toHaveCount(8)
})

test('язык и тема переключаются и запоминаются',async({page})=>{
  await page.goto('/')
  await expect(page.locator('html')).toHaveAttribute('data-theme','light')
  await page.locator('#custom').click()
  await page.locator('#langSelect').selectOption('en')
  await page.locator('#cancelSetup').click()
  await expect(tab(page,'flights')).toContainText('Flights')
  await page.evaluate(()=>window.skyobsTheme.set('dark'))
  await page.reload()
  await expect(page.locator('html')).toHaveAttribute('data-theme','dark')
  await expect(tab(page,'flights')).toContainText('Flights')
  await expect(page.locator('#add')).not.toContainText(/[а-яё]/i)
})

test('wallet separates travel documents without losing an unfinished import',async({page})=>{
  await page.goto('/')
  await tab(page,'wallet').click()
  const wallet=page.locator('#walletSection')
  await wallet.locator('.walletImportCard > summary').click()
  const input=wallet.getByPlaceholder(/^M1IVANOV/)
  await input.fill('M1TEST')
  await wallet.locator('[data-panel=cards]').click()
  await expect(wallet.locator('.walletTravelSection').first()).toBeVisible()
  await expect(input).toBeHidden()
  await wallet.locator('[data-panel=passes]').click()
  await expect(input).toHaveValue('M1TEST')
})

test('wallet keeps the draft and the selected ticket type on a narrow screen',async({page})=>{
  await page.setViewportSize({width:320,height:800})
  await page.goto('/')
  await tab(page,'wallet').click()
  const wallet=page.locator('#walletSection')
  await wallet.locator('.walletSwitch [data-panel=cards]').click()
  await expect(wallet.locator('#ticketsSection h2')).toHaveText('Авиабилеты')
  const other=wallet.locator('#otherTicketsSection')
  await expect(other.locator('h2')).toHaveText('Другие билеты и брони')
  await expect(other.locator('select')).toHaveValue('transit')
  await other.getByRole('button',{name:'Отель и авто'}).click()
  await other.locator('button.emptyTab').click()
  await expect(other.locator('select')).toHaveValue('stay')
  const title=other.locator('input[type=text]').first()
  await title.fill('Test hotel')
  await other.locator('summary').click()
  await other.getByRole('button',{name:'Транспорт'}).click()
  await other.locator('button.emptyTab').click()
  await expect(title).toHaveValue('Test hotel')
  await expect(other.locator('select')).toHaveValue('stay')
  expect(await page.evaluate(()=>document.documentElement.scrollWidth)).toBeLessThanOrEqual(321)
})

test('wide navigation and mobile search fit without horizontal scroll',async({page})=>{
  await page.goto('/')
  for(const width of [360,1280]){
    await page.setViewportSize({width,height:840})
    for(const name of ['search','boards','wallet','stats','flights']){
      await tab(page,name).click()
      await expect(tab(page,name)).toHaveAttribute('aria-pressed','true')
      expect(await page.evaluate(()=>document.documentElement.scrollWidth),name).toBeLessThanOrEqual(width+1)
    }
  }
})

test('booking entry opens the correct wallet panel even without passes',async({page})=>{
  await page.goto('/')
  await page.locator('#addFromBooking').click()
  await expect(page.locator('#walletSection')).toHaveAttribute('data-panel','cards')
  await expect(page.locator('#ticketsAddFold')).toBeVisible()
  await expect(page.locator('#ticketsAddFold')).toHaveJSProperty('open',true)
  await page.locator('.walletHead button').click()
  await expect(page.locator('.walletImportCard')).toBeVisible()
  await expect(page.locator('.walletImportCard')).toHaveJSProperty('open',true)
})

// Shape and colour preferences are independent and survive a page reload.
test('interface shape updates dialogs, buttons and stats panels and survives a reload',async({page})=>{
  await page.goto('/')
  const theme=await page.locator('html').getAttribute('data-theme')
  for (const [mode,button,panel,dialog] of [['clean','3px','5px','6px'],['soft','14px','18px','22px']]) {
    await page.locator('#custom').click()
    const option=page.locator('[data-form-mode="'+mode+'"]')
    await option.click()
    await expect(option).toHaveAttribute('aria-checked','true')
    await expect(page.locator('#builder')).toHaveCSS('border-top-left-radius',dialog)
    await page.reload()
    await page.waitForLoadState('networkidle')
    await expect(page.locator('#custom')).toHaveCSS('border-top-left-radius',button)
    await expect(page.locator('html')).toHaveAttribute('data-theme',theme)
    await tab(page,'stats').click()
    await expect(page.locator('#journal .periodFilters')).toHaveCSS('border-top-left-radius',panel)
  }
})

test('add menu opens booking and boarding inputs directly',async({page})=>{
  await page.goto('/')
  await page.locator('#add').click()
  const menu=page.locator('.addChoices')
  await menu.getByText(/Из брони/).click()
  await expect(page.locator('#ticketsAddFold textarea')).toBeVisible()
  await tab(page,'flights').click()
  await page.locator('#add').click()
  await menu.getByText(/Посадочный/).click()
  await expect(page.getByPlaceholder(/^M1IVANOV/)).toBeVisible()
})
test('each demo card can be collapsed independently',async({page})=>{
  await page.goto('/')
  await page.locator('#demo').click()
  const buttons=page.locator('#cards .flightDisclosure')
  await buttons.first().click()
  await expect(buttons.first()).toHaveAttribute('aria-expanded','false')
  await expect(buttons.nth(1)).toHaveAttribute('aria-expanded','true')
  await buttons.first().click()
  await expect(buttons.first()).toHaveAttribute('aria-expanded','true')
})

test('Cyrillic Serbian and Montenegrin open totals in a Russian browser',async({page})=>{
  await page.goto('/')
  await page.waitForLoadState('networkidle')
  for(const lang of ['sr','cnr-Cyrl']){
    await page.locator('#custom').click()
    await page.locator('#langSelect').selectOption(lang)
    await page.locator('#cancelSetup').click()
    await tab(page,'stats').click()
    await expect(page.locator('#statsTitle')).toBeVisible()
    const result=await page.evaluate(async()=>{
      const {monthNames}=await import('/stats.mjs')
      const {cityLabel}=await import('/i18n.mjs')
      const catalog=await (await fetch('/catalog.json')).json()
      return [monthNames()[0],cityLabel(catalog,'BEG'),cityLabel(catalog,'TGD')]
    })
    expect(result).toEqual(['Јануар','Београд','Подгорица'])
  }
})
test('API connection check is explicit and defaults to a sample request',async({page})=>{
  await page.goto('/')
  await page.locator('#custom').click()
  await page.locator('#builder .settingsHubTabs button').nth(1).click()
  await expect(page.locator('#quickProbe')).toBeVisible()
  await expect(page.locator('#probeCode')).not.toBeVisible()
  await page.locator('#customProbe summary').click()
  await expect(page.locator('#probeCode')).toBeVisible()
})

test('legacy flights group, persist and enter the journal in one batch',async({page})=>{
  await page.goto('/')
  await page.evaluate(()=>{
    const departure=Date.UTC(new Date().getUTCFullYear()+1,4,10,11)
    localStorage.setItem('skyguard-web-v1',JSON.stringify([
      {number:'JU101',from:'BEG',to:'TIV',departure,arrival:departure+3600000},
      {number:'JU102',from:'BEG',to:'VIE',departure:departure+86400000,arrival:departure+90000000}
    ]))
  })
  await page.reload()
  await page.waitForLoadState('networkidle')
  await page.locator('.tripToolsBar button').first().click()
  const items=page.locator('.groupPickList input')
  await items.nth(0).check()
  await items.nth(1).check()
  await page.getByText('Объединить (2)',{exact:true}).click()
  await page.reload()
  await expect(page.locator('.tripGroupHeader').first()).toBeVisible()
  await tab(page,'stats').click()
  await page.locator('#future').click()
  const fold=page.locator('#personalList details').filter({hasText:'Добавить из отслеживания'})
  await fold.locator('summary').click()
  const boxes=fold.locator('input[type=checkbox]')
  await boxes.first().check()
  await expect(fold).toHaveJSProperty('open',true)
  await boxes.nth(1).check()
  await fold.getByText('Добавить выбранные (2)').click()
  await expect(page.locator('#personalList')).toContainText('Мои отметки и ручные записи')
  expect(await page.evaluate(()=>JSON.parse(localStorage.getItem('skyobs-history-1')).length)).toBe(2)
})

test('lounge code expands and returns focus',async({page})=>{
  await page.goto('/')
  await page.evaluate(()=>localStorage.setItem('skyobs.loungeCards.v1',JSON.stringify([{service:'LoungeKey',payload:'DEMO-123'}])))
  await tab(page,'wallet').click()
  await page.locator('button[data-panel=cards]').click()
  const code=page.locator('.expandCode').first()
  await code.click()
  await expect(page.locator('.walletCodeDialog svg')).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(code).toBeFocused()
})

test('visa restrictions survive language changes, presets and saving',async({page})=>{
  await page.addInitScript(()=>localStorage.setItem('skyobs-modules-v1','["visa"]'))
  await page.goto('/')
  const tile=page.locator('[data-module-tile="visa"]')
  const check=tile.locator('input')
  await page.locator('#custom').click()
  await expect(check).toBeChecked()
  await page.locator('#langSelect').selectOption('sr-Latn')
  await expect(tile).toBeVisible()
  await expect(tile).toContainText('Samo za državljane Rusije')
  await expect(check).toBeDisabled()
  await page.locator('#sets button').last().click()
  await expect(check).not.toBeChecked()
  await page.locator('#saveSetup').click()
  await expect(page.locator('#docsProfileFold')).toBeHidden()
  await page.locator('#custom').click()
  await page.locator('#langSelect').selectOption('en')
  await expect(check).toBeEnabled()
  await expect(check).toBeChecked()
  await expect(tile).toContainText('For Russian citizens only')
})
