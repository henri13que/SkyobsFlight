// Local PDF.js and Tesseract assets. No document or extracted data leaves the device.
const maxBytes=16*1024*1024
export function readableText(value){
  const text=value.replace(/[\u0000-\u0008\u000e-\u001f\ufffd]/g,' ').trim()
  if(!text||text.length>0&&((text.match(/[\p{L}\p{N}]/gu)||[]).length<text.length*.30))return ''
  return text.slice(0,12000)
}
async function recognize(source){
  const {default:ocr}=await import('./ocr.mjs')
  const abs=file=>new URL(file,import.meta.url).href
  const worker=await ocr.createWorker('eng+rus',1,{
    workerPath:abs('ocr-worker.js'),workerBlobURL:false,
    corePath:abs('ocr-core.js'),langPath:abs('.').replace(/\/$/,'')
  })
  try{return readableText((await worker.recognize(source)).data.text)}
  finally{await worker.terminate()}
}
export async function readBooking(file){
  if(file.size>maxBytes)throw Error('size')
  if(file.type.startsWith('image/'))return recognize(file)
  return (await readDocument(await file.arrayBuffer(),{ocr:true})).text
}
export async function readDocument(input,{scan,ocr=false}={}){
  if(!input.byteLength||input.byteLength>maxBytes)throw Error('size')
  const pdf=await import('./pdf.min.mjs')
  pdf.GlobalWorkerOptions.workerSrc=new URL('./pdf.worker.min.mjs',import.meta.url).href
  const task=pdf.getDocument({data:new Uint8Array(input).slice(),isEvalSupported:false,
    disableFontFace:true,isOffscreenCanvasSupported:false,maxImageSize:20000000,stopAtErrors:false})
  let text='',hit=null
  try{
    const doc=await task.promise
    for(let i=1;i<=Math.min(doc.numPages,24);i++){
      const page=await doc.getPage(i)
      try{
        const content=await page.getTextContent().catch(()=>({items:[]}))
        let chunk=readableText(content.items.map(item=>(item.str||'')+(item.hasEOL?'\n':' ')).join(''))
        const needsOCR=ocr&&i<=3&&chunk.length<30
        if(scan||needsOCR){
          const view=page.getViewport({scale:1})
          const viewport=page.getViewport({scale:Math.min(4,2400/Math.max(view.width,view.height))})
          const canvas=document.createElement('canvas')
          canvas.width=Math.ceil(viewport.width);canvas.height=Math.ceil(viewport.height)
          try{
            await page.render({canvasContext:canvas.getContext('2d'),viewport}).promise
            if(scan){
              const blob=await new Promise(resolve=>canvas.toBlob(resolve,'image/png'))
              if(blob)hit=await scan(blob)
            }
            if(needsOCR)chunk=await recognize(canvas)||chunk
          }finally{canvas.width=canvas.height=0}
        }
        text=(text+'\n'+chunk).trim().slice(0,12000)
        if(hit||(!scan&&text.length>=12000))break
      }finally{page.cleanup()}
    }
    return {text,hit}
  }finally{await task.destroy()}
}
