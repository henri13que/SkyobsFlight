import {test,expect} from '@playwright/test'
test('read a rendered QR on page two, PDF text and photo offline', async ({page,baseURL})=>{
  test.setTimeout(90000)
  await page.route(url=>url.origin!==new URL(baseURL).origin,route=>route.abort())
  await page.goto('/')
  const source=await page.context().newPage()
  await source.goto('/')
  await source.evaluate(async()=>{
    const {qrSvgElement}=await import('/qr.mjs')
    document.body.replaceChildren()
    document.head.replaceChildren()
    const title=document.createElement('h1')
    title.textContent='BOOKING ABC123'
    title.style.breakAfter='page'
    document.body.append(title,qrSvgElement('SKYOBS-DEMO-TEST',300))
  })
  const bytes=await source.pdf({format:'A4'})
  const result=await page.evaluate(async data=>{
    const {readDocument,readBooking}=await import('/document-reader.mjs')
    const {decodeBarcodeFromFile}=await import('/barcode-scan.mjs')
    const pdf=await readDocument(new Uint8Array(data),{scan:async blob=>decodeBarcodeFromFile(blob).catch(()=>null)})
    const canvas=document.createElement('canvas')
    canvas.width=900;canvas.height=180
    const ctx=canvas.getContext('2d')
    ctx.fillStyle='white';ctx.fillRect(0,0,900,180)
    ctx.fillStyle='black';ctx.font='60px Arial';ctx.fillText('BOOKING 123456',45,100)
    const image=await new Promise(resolve=>canvas.toBlob(resolve))
    return [pdf.text,pdf.hit?.rawValue,await readBooking(image)]
  },[...bytes])
  expect(result[0]).toContain('ABC123')
  expect(result[1]).toBe('SKYOBS-DEMO-TEST')
  expect(result[2]).toContain('123456')
})
