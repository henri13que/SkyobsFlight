import {cityLabel} from './i18n.mjs'
import {LIVERIES_205} from './liveries-205.mjs'
import {wall,connectionDuration,draw,km,localPort,friendlyTimeZone} from './routes.mjs'
import {curatedAircraftInfo,formatAircraftAge,detectLandingTrigger,trackingStatusBadge} from './live-extras.mjs'
import {formatCountryTip,isRuAirportCode} from './country-info.mjs'
import {openRichAirportDialog,renderFavtBrief} from './airport-card.mjs'
import {normalizePublicStatus,sanitizePublicWeather} from './terms.mjs'
import {ageLabel,applyWebLang,getWebLang,setWebLang,statusLabel,SUPPORTED_LANGS,tr,uiFormat,weatherLabel} from './i18n.mjs'
import {publicAppOrigin,canNativeShare,iosShare} from './ios-bridge.mjs'
const TRACK_LANG_OPTIONS=[
  ['ru','Русский'],
  ['en','English'],
  ['hr','Hrvatski'],
  ['bs','Bosanski'],
  ['cnr-Latn','Crnogorski (Lat)'],
  ['cnr-Cyrl','Црногорски (Ћир)'],
  ['sr-Latn','Srpski (Lat)'],
  ['sr','Српски (Ћир)'],
  ['de','Deutsch'],
  ['es','Español'],
]
function trackLocale(lang){
  if(lang==='ru')return 'ru'
  if(lang==='en')return 'en-GB'
  if(lang==='cnr-Latn')return 'bs'
  if(lang==='cnr-Cyrl'||lang==='sr')return 'sr-Cyrl'
  if(lang==='sr-Latn')return 'sr-Latn'
  return lang||'ru'
}
function detectInitialTrackLang(){
  try{
    const q=new URLSearchParams(location.search).get('lang')
    if(q&&(q==='cnr'||SUPPORTED_LANGS.includes(q)))return setWebLang(q)
  }catch{}
  try{
    const saved=localStorage.getItem('skyobs.lang.v1')
    if(saved&&(saved==='cnr'||SUPPORTED_LANGS.includes(saved)))return getWebLang()
    const legacy=localStorage.getItem('skyobs-language')
    if(legacy==='en')return 'en'
    if(legacy==='ru')return 'ru'
  }catch{}
  return getWebLang()
}
const root='/api/v1/agent'
const secret=()=>Array.from(crypto.getRandomValues(new Uint8Array(32)),n=>n.toString(16).padStart(2,'0')).join('')
const storeKey=r=>'skyobs-stream-1/'+[r.number,r.from,r.to,r.departure].join('/')
const label=t=>new Date(t).toLocaleString(trackLocale(getWebLang()))
const codeProof=async code=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(code.trim()))),v=>v.toString(16).padStart(2,'0')).join('')
export const linkToken=text=>/(?:^|#)([a-f0-9]{64})$/.exec(String(text||'').trim())?.[1]||null
export async function exchange(body){
  const r=await fetch(root,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body),cache:'no-store',referrerPolicy:'no-referrer',redirect:'error',signal:AbortSignal.timeout(12000)})
  if(!r.ok)throw Object.assign(Error(({403:tr('Проверьте код агента','Check the agent code'),410:tr('Ссылка отозвана или истекла','The link was revoked or has expired'),409:tr('Карточка уже изменилась. Проверьте публикацию.','The card has already changed. Check what is published.'),400:tr('Проверьте номер и время рейса.','Check the flight number and times.')})[r.status]||tr('Сервис ссылок временно недоступен','The link service is temporarily unavailable')),{status:r.status,revision:(await r.json().catch(()=>({}))).revision})
  return r.json()
}
function element(parent,tag,txt='',cls=''){
  const el=document.createElement(tag)
  el.textContent=txt;el.className=cls;parent.append(el);return el
}
function button(parent,txt,fn,cls='quiet'){
  const b=element(parent,'button',txt,cls);b.type='button';b.onclick=fn;return b
}
const logoTintCache=new Map()
function isLightHex(hex){
  const m=/^#?([0-9a-f]{6})$/i.exec(String(hex||'').trim())
  if(!m)return true
  const n=parseInt(m[1],16),r=(n>>16)&255,g=(n>>8)&255,b=n&255
  return (0.299*r+0.587*g+0.114*b)>145
}
function parseHexRgb(hex){
  const m=/^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(String(hex||'').trim())
  return m?[parseInt(m[1],16),parseInt(m[2],16),parseInt(m[3],16)]:null
}
export function analyzeCarrierLogoPixels(w,h,rgbaAt){
  if(!w||!h)return {tintable:false,hasOpaqueCorners:false,dominantRgb:null}
  const corners=[rgbaAt(0,0)[3],rgbaAt(w-1,0)[3],rgbaAt(0,h-1)[3],rgbaAt(w-1,h-1)[3]]
  const hasOpaqueCorners=corners.filter(a=>a>100).length>=2
  const stepX=Math.max(1,Math.floor(w/16)),stepY=Math.max(1,Math.floor(h/16))
  let total=0,opaque=0,whiteInterior=0,coloredOrDark=0,sumR=0,sumG=0,sumB=0,coloredSamples=0
  for(let y=0;y<h;y+=stepY){
    for(let x=0;x<w;x+=stepX){
      total++
      const [r,g,b,a]=rgbaAt(x,y)
      if(a>200){
        opaque++
        const mx=Math.max(r,g,b),mn=Math.min(r,g,b)
        if(mn>=210)whiteInterior++
        if((mx-mn)>=50||mx<=130){coloredOrDark++;sumR+=r;sumG+=g;sumB+=b;coloredSamples++}
      }
    }
  }
  const dominantRgb=coloredSamples?[Math.round(sumR/coloredSamples),Math.round(sumG/coloredSamples),Math.round(sumB/coloredSamples)]:null
  if(hasOpaqueCorners||!total||!opaque||opaque/total>0.85){
    return {tintable:false,hasOpaqueCorners,dominantRgb}
  }
  const hasWhiteInterior=(whiteInterior/opaque)>=0.06&&(coloredOrDark/opaque)>=0.25
  return {tintable:!hasWhiteInterior,hasOpaqueCorners:false,dominantRgb}
}
export function carrierMarkNeedsLightBadge(analysis,headerPrimaryHex){
  if(!analysis||analysis.tintable)return false
  if(analysis.hasOpaqueCorners)return false
  const dom=analysis.dominantRgb,bg=parseHexRgb(headerPrimaryHex)
  if(!dom||!bg)return false
  const dr=dom[0]-bg[0],dg=dom[1]-bg[1],db=dom[2]-bg[2]
  return dr*dr+dg*dg+db*db<130*130
}
function analyzeLogoImg(img,key){
  if(logoTintCache.has(key))return logoTintCache.get(key)
  try{
    const w=32,h=32
    const c=document.createElement('canvas');c.width=w;c.height=h
    const ctx=c.getContext('2d',{willReadFrequently:true});if(!ctx)return null
    ctx.drawImage(img,0,0,w,h)
    const d=ctx.getImageData(0,0,w,h).data
    const res=analyzeCarrierLogoPixels(w,h,(x,y)=>{const o=(y*w+x)*4;return [d[o],d[o+1],d[o+2],d[o+3]]})
    logoTintCache.set(key,res);return res
  }catch{return null}
}
const logoTrimCache=new Map()
function trimTransparentLogo(img,key){
  if(logoTrimCache.has(key))return logoTrimCache.get(key)
  try{
    const w=img.naturalWidth,h=img.naturalHeight
    if(!w||!h||typeof document==='undefined')return null
    const c=document.createElement('canvas');c.width=w;c.height=h
    const ctx=c.getContext('2d',{willReadFrequently:true});if(!ctx)return null
    ctx.drawImage(img,0,0)
    const d=ctx.getImageData(0,0,w,h).data
    let minX=w,minY=h,maxX=-1,maxY=-1
    for(let y=0;y<h;y++){
      for(let x=0;x<w;x++){
        if(d[(y*w+x)*4+3]>16){
          if(x<minX)minX=x
          if(x>maxX)maxX=x
          if(y<minY)minY=y
          if(y>maxY)maxY=y
        }
      }
    }
    if(maxX<=minX||maxY<=minY){logoTrimCache.set(key,null);return null}
    const pad=2
    const sx=Math.max(0,minX-pad),sy=Math.max(0,minY-pad)
    const sw=Math.min(w-sx,maxX-minX+1+pad*2),sh=Math.min(h-sy,maxY-minY+1+pad*2)
    // Only crop when transparent margins waste a noticeable share of the 200x200 box (e.g. wide wordmarks JU/AF/OS).
    if(sw>=w*0.92&&sh>=h*0.92){logoTrimCache.set(key,null);return null}
    const out=document.createElement('canvas');out.width=sw;out.height=sh
    out.getContext('2d')?.drawImage(c,sx,sy,sw,sh,0,0,sw,sh)
    const dataUrl=out.toDataURL('image/png')
    logoTrimCache.set(key,dataUrl);return dataUrl
  }catch{return null}
}
/** APK-parity airline emblem: S7 badge, catalog vector mark, or alpha-analyzed PNG tinted to brand foreground. */
export function createCarrierLogo(rawCode,brand,catalog,className='carrierLogo',fgOverride=''){
  const carrierId=String(rawCode||'').trim().toUpperCase()
  const markPath=brand?.mark&&catalog?.marks?.[brand.mark]
  if((carrierId==='S7'||carrierId==='SBI')&&typeof document.createElementNS==='function'){
    const ns='http://www.w3.org/2000/svg'
    const svg=document.createElementNS(ns,'svg')
    svg.setAttribute('viewBox','0 0 36 36');svg.setAttribute('aria-hidden','true');svg.setAttribute('class',className+' carrierCircle')
    const c=document.createElementNS(ns,'circle')
    c.setAttribute('cx','18');c.setAttribute('cy','18');c.setAttribute('r','17');c.setAttribute('fill','#FFFFFF')
    const txt=document.createElementNS(ns,'text')
    txt.setAttribute('x','18');txt.setAttribute('y','23.5');txt.setAttribute('text-anchor','middle')
    txt.setAttribute('font-family','system-ui,-apple-system,Segoe UI,Arial,sans-serif')
    txt.setAttribute('font-size','16.5');txt.setAttribute('font-weight','900');txt.setAttribute('font-style','italic')
    txt.setAttribute('letter-spacing','-0.8');txt.setAttribute('fill','#72A818')
    txt.textContent='S7'
    svg.append(c,txt);return svg
  }
  if(markPath&&typeof document.createElementNS==='function'){
    const ns='http://www.w3.org/2000/svg'
    const svg=document.createElementNS(ns,'svg')
    svg.setAttribute('viewBox','0 0 24 24');svg.setAttribute('aria-hidden','true');svg.setAttribute('class',className+' carrierMark')
    const path=document.createElementNS(ns,'path')
    path.setAttribute('d',markPath);svg.append(path);return svg
  }
  const code=carrierId.slice(0,2)
  if(!/^[A-Z0-9]{2}$/.test(code)||code==='4O'||code==='MW')return null
  const img=new Image()
  img.alt=code;img.className=className;img.referrerPolicy='no-referrer';img.crossOrigin='anonymous'
  const onBrand=Boolean(brand||fgOverride)
  if(onBrand&&['AS','UA','FJ'].includes(code))img.classList.add('logoSquare')
  const fg=fgOverride||brand?.foreground||'#ffffff'
  const applyContrast=()=>{
    if(!img.dataset.trimmed){
      const trimmed=trimTransparentLogo(img,code+(img.dataset.fb?'_fb':''))
      if(trimmed){img.dataset.trimmed='1';img.src=trimmed;return}
    }
    if(!onBrand)return
    img.classList.remove('logoTintLight','logoTintDark','logoFramed','logoOriginal','logoBadgeLight')
    const analysis=analyzeLogoImg(img,code+(img.dataset.fb?'_fb':''))
    const allowKnockout=typeof brand?.knockout==='boolean'
      ?(brand.knockout&&analysis?.tintable!==false)
      :(analysis?.tintable===true)
    if(code==='FJ'&&analysis&&!analysis.hasOpaqueCorners&&brand?.primary?.toLowerCase()==='#382b1f'){
      img.classList.add('logoTintLight')
    }else if(allowKnockout){
      img.classList.add(isLightHex(fg)?'logoTintLight':'logoTintDark')
    }else if(carrierMarkNeedsLightBadge(analysis,brand?.primary)){
      img.classList.add('logoBadgeLight')
    }else{
      img.classList.add('logoOriginal')
    }
  }
  img.onload=applyContrast
  img.onerror=()=>{
    if(!img.dataset.fb){img.dataset.fb='1';img.removeAttribute('crossorigin');img.src='https://pics.avs.io/200/200/'+code+'.png'}
    else img.remove()
  }
  img.src='https://cdn.jsdelivr.net/gh/spydogenesis/airlines-logo@latest/airlines-logo/200x200/'+code+'.png'
  return img
}
const CLIENT_CONCIERGE_TIPS=new Set(['rain','warm_layer','wind','lighter'])
function sanitizeClientConcierge(raw){
  if(!raw||typeof raw!=='object'||Array.isArray(raw))return undefined
  const out={}
  if(typeof raw.wifi==='boolean')out.wifi=raw.wifi
  if(typeof raw.meal==='boolean')out.meal=raw.meal
  if(Number.isFinite(raw.onTimePct)&&raw.onTimePct>=0&&raw.onTimePct<=100)out.onTimePct=Math.round(raw.onTimePct)
  if(Number.isFinite(raw.avgDelayMin)&&raw.avgDelayMin>=0&&raw.avgDelayMin<=600)out.avgDelayMin=Math.round(raw.avgDelayMin)
  if(Number.isFinite(raw.airportOnTimePct)&&raw.airportOnTimePct>=0&&raw.airportOnTimePct<=100)out.airportOnTimePct=Math.round(raw.airportOnTimePct)
  if(Number.isFinite(raw.airportCancelled)&&raw.airportCancelled>=0&&raw.airportCancelled<=9999)out.airportCancelled=Math.round(raw.airportCancelled)
  if(typeof raw.inboundNumber==='string'){
    const num=raw.inboundNumber.trim().toUpperCase().replace(/\s+/g,'')
    if(/^([A-Z0-9]{2,3})\d{1,5}[A-Z]?$/.test(num)){
      out.inboundNumber=num
      if(typeof raw.inboundFrom==='string'){
        const from=raw.inboundFrom.trim().toUpperCase()
        if(/^[A-Z]{3,4}$/.test(from))out.inboundFrom=from
      }
      if(Number.isFinite(raw.inboundDelayMin)&&raw.inboundDelayMin>=-120&&raw.inboundDelayMin<=1440)out.inboundDelayMin=Math.round(raw.inboundDelayMin)
    }
  }
  if(typeof raw.arrivalTip==='string'&&CLIENT_CONCIERGE_TIPS.has(raw.arrivalTip))out.arrivalTip=raw.arrivalTip
  if(Number.isFinite(raw.tzShiftMin)&&Math.abs(raw.tzShiftMin)>=180&&Math.abs(raw.tzShiftMin)<=1440)out.tzShiftMin=Math.round(raw.tzShiftMin)
  return Object.keys(out).length?out:undefined
}
export function forClient(r,catalog){
  const {number,from,to,departure,arrival,status,gate,checkIn,departureTerminal,terminal,registration,model,baggage,updated,age,year,firstFlight,signal,lat,lon,approx,heading,altitudeM,speedKmh,onGround,airborne,photo,credit,photoPage,license,timeUnknown,arrivalUnknown,boardingTime,scheduleConfirmed,concierge}=r
  const derivedAge=age||formatAircraftAge(firstFlight||year||curatedAircraftInfo(registration)?.firstFlight||curatedAircraftInfo(registration)?.year)||undefined
  const safeConcierge=sanitizeClientConcierge(concierge)
  return {number,from,to,departure,arrival,status,gate,checkIn,departureTerminal,arrivalTerminal:terminal||r.arrivalTerminal,registration,model,baggage,updated,age:derivedAge,signal,lat,lon,approx:approx===true||undefined,timeUnknown:timeUnknown===true||undefined,arrivalUnknown:arrivalUnknown===true||undefined,boardingTime:boardingTime||undefined,scheduleConfirmed:scheduleConfirmed===false?false:undefined,heading,altitudeM,speedKmh,onGround,airborne,photo,credit,photoPage,license,operatingCarrier:r.operatingCarrier||r.operatingCarrierIata||undefined,
    originWeatherAt:r.originWeatherAt,destinationWeatherAt:r.destinationWeatherAt,originWeather:r.originWeather,destinationWeather:r.destinationWeather,
    concierge:safeConcierge,
    airline:catalog.airlines[flightBrandCode(number)]||catalog.airlines[number.slice(0,2)],zone:catalog.airports[from]?.[2],destinationZone:catalog.airports[to]?.[2],
    [r.dep?.actual?'depActual':'depEstimate']:r.dep?.time??r.depActual??r.depEstimate,[r.arr?.actual?'arrActual':'arrEstimate']:r.arr?.time??r.arrActual??r.arrEstimate}
}
function colorLuminance(hex){
  const v=/^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(hex||'')
  if(!v)return 0
  const lin=s=>{const c=parseInt(s,16)/255;return c<=0.03928?c/12.92:((c+0.055)/1.055)**2.4}
  return 0.2126*lin(v[1])+0.7152*lin(v[2])+0.0722*lin(v[3])
}
const BRAND_GRADIENTS={
  W6:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  W4:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  W9:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  '5W':'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  WZZ:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  WMT:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  WUK:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  WAZ:'linear-gradient(115deg,#C6007E 0%,#87117F 52%,#312782 100%)',
  FR:'linear-gradient(115deg,#062A73 0%,#0940AD 68%,#0E51CC 100%)',
  RK:'linear-gradient(115deg,#062A73 0%,#0940AD 68%,#0E51CC 100%)',
  RYR:'linear-gradient(115deg,#062A73 0%,#0940AD 68%,#0E51CC 100%)',
  RUK:'linear-gradient(115deg,#062A73 0%,#0940AD 68%,#0E51CC 100%)',
  LH:'linear-gradient(115deg,#05164D 0%,#0B236E 65%,#13328A 100%)',
  DLH:'linear-gradient(115deg,#05164D 0%,#0B236E 65%,#13328A 100%)',
  U2:'linear-gradient(115deg,#FF7700 0%,#FF5E00 55%,#DC4200 100%)',
  EC:'linear-gradient(115deg,#FF7700 0%,#FF5E00 55%,#DC4200 100%)',
  DS:'linear-gradient(115deg,#FF7700 0%,#FF5E00 55%,#DC4200 100%)',
  EZY:'linear-gradient(115deg,#FF7700 0%,#FF5E00 55%,#DC4200 100%)',
  QR:'linear-gradient(115deg,#4A092A 0%,#6B113E 58%,#82194D 100%)',
  QTR:'linear-gradient(115deg,#4A092A 0%,#6B113E 58%,#82194D 100%)',
  SU:'linear-gradient(115deg,#013570 0%,#044E9E 60%,#1562B5 100%)',
  AFL:'linear-gradient(115deg,#013570 0%,#044E9E 60%,#1562B5 100%)',
  JU:'linear-gradient(115deg,#00234A 0%,#063A73 62%,#144B8A 100%)',
  ASL:'linear-gradient(115deg,#00234A 0%,#063A73 62%,#144B8A 100%)',
  BA:'linear-gradient(115deg,#0F2B57 0%,#194787 65%,#2359A3 100%)',
  BAW:'linear-gradient(115deg,#0F2B57 0%,#194787 65%,#2359A3 100%)',
  S7:'linear-gradient(115deg,#A8D941 0%,#86BC32 55%,#5C9829 100%)',
  SBI:'linear-gradient(115deg,#A8D941 0%,#86BC32 55%,#5C9829 100%)',
  '4O':'linear-gradient(115deg,#1C1D4A 0%,#2A2C6E 58%,#393C8A 100%)',
  MNE:'linear-gradient(115deg,#1C1D4A 0%,#2A2C6E 58%,#393C8A 100%)',
}
const LIVERY_ALIAS={
  W4:'W6',W9:'W6','5W':'W6',WZZ:'W6',WMT:'W6',WUK:'W6',WAZ:'W6',
  RK:'FR',RYR:'FR',RUK:'FR',
  EC:'U2',DS:'U2',EZY:'U2',EJU:'U2',EZS:'U2',
  D8:'DY',NAX:'DY',NSZ:'DY',
  TRA:'HV',TVF:'HV',
  THY:'TK',DLH:'LH',QTR:'QR',AFL:'SU',UAE:'EK',ASL:'JU',BAW:'BA',SBI:'S7',
}
// Marketing number stays on the ticket, in shared links, and in live queries.
export function rossiyaLeg(number){
  return /^(?:SU|AFL|FV|SDM)\s*[\p{Pd}\u2212]?\s*0?(6\d{3}[A-Z]?)$/u.exec(String(number||'').trim().toUpperCase())?.[1]
}
export function flightBrandCode(number){
  return rossiyaLeg(number)?'FV':/^[A-Z]{3}(?=\d)/.exec(number||'')?.[0]||number?.slice(0,2)?.toUpperCase()
}
export function flightBrandName(number,otherwise,lang){
  return rossiyaLeg(number)?tr('Россия','Rossiya Airlines',lang):otherwise
}
export function airlineBrand(number,airlineName,catalog){
  const code=flightBrandCode(number)
  if(!code)return null
  if((code==='4O'||code==='MNE')&&!/air montenegro/i.test(airlineName||''))return null
  if(code==='4O'||code==='MNE'){
    const gradient=BRAND_GRADIENTS['4O']
    return {primary:'#25265E',gradient,background:gradient,accent:'#FFFFFF',mark:null,foreground:'#ffffff',light:false,knockout:true}
  }
  const canonical=LIVERY_ALIAS[code]||code
  const liv=LIVERIES_205[canonical]
  if(liv){
    const [s0,s1,s2,stripe,ko,wm]=liv
    const effLum=0.35*colorLuminance(s0)+0.45*colorLuminance(s1)+0.20*colorLuminance(s2)
    const light=effLum>0.28
    const gradient=`linear-gradient(135deg,${s0} 0%,${s1} 52%,${s2} 100%)`
    const mark=catalog?.brands?.[code]?.[2]||catalog?.brands?.[canonical]?.[2]||null
    return {primary:s0,gradient,background:gradient,accent:stripe||null,mark,foreground:light?'#0c1b2c':'#ffffff',light,knockout:Boolean(ko),wordmark:Boolean(wm)}
  }
  const pair=catalog?.brands?.[code]
  if(!pair?.length||!/^#[0-9a-f]{6}$/i.test(pair[0]))return null
  const light=colorLuminance(pair[0])>0.28
  const gradient=BRAND_GRADIENTS[code]||null
  return {primary:pair[0],gradient,background:gradient||pair[0],accent:pair[1]||null,mark:pair[2]||null,foreground:light?'#0c1b2c':'#ffffff',light}
}
function cssColorIsLight(color){
  const s=String(color||'').trim()
  if(/^#[0-9a-f]{6}$/i.test(s))return colorLuminance(s)>0.179
  const rgb=/^rgb\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})\s*\)$/i.exec(s)
  if(rgb){
    const hex='#'+[rgb[1],rgb[2],rgb[3]].map(v=>Math.min(255,Number(v)).toString(16).padStart(2,'0')).join('')
    return colorLuminance(hex)>0.179
  }
  return false
}
function contrastRatio(hexA,hexB){
  const a=colorLuminance(hexA)+0.05,b=colorLuminance(hexB)+0.05
  return Math.max(a,b)/Math.min(a,b)
}
/** Builds IACVT-safe CSS custom properties for boarding passes & wallet spines (never nests gradients inside color-mix). */
export function resolveBrandCssVars(brand,customBg='',customFg=''){
  const cBg=String(customBg||'').trim()
  if(cBg&&!/gradient/i.test(cBg)){
    const lightBg=cssColorIsLight(cBg)
    const fg=String(customFg||'').trim()||(lightBg?'#0c1b2c':'#ffffff')
    const mixTarget=lightBg?'#ffffff':'#0b192c'
    return {
      bg:`linear-gradient(155deg,${cBg} 0%,color-mix(in srgb,${cBg} 82%,${mixTarget} 18%) 100%)`,
      primary:cBg,
      fg,
      heading:fg,
      badgeFg:cssColorIsLight(fg)?'#0c1829':'#ffffff',
      accent:'',
      leftBar:false,
    }
  }
  if(!brand)return null
  const primary=brand.primary
  const fg=brand.foreground||'#ffffff'
  const rawAccent=brand.accent&&/^#[0-9a-f]{6}$/i.test(brand.accent)?brand.accent:''
  const heading=rawAccent&&contrastRatio(rawAccent,primary)>=4.5?rawAccent:fg
  const hasAccent=Boolean(rawAccent&&rawAccent.toLowerCase()!==primary.toLowerCase()&&rawAccent.toLowerCase()!==fg.toLowerCase())
  const leftBar=Boolean(hasAccent&&heading.toLowerCase()!==rawAccent.toLowerCase())
  const mixEnd=hasAccent?rawAccent:(brand.light?'#ffffff':'#0b192c')
  const bg=brand.gradient||`linear-gradient(155deg,${primary} 0%,color-mix(in srgb,${primary} 66%,${mixEnd} 34%) 100%)`
  return {
    bg,
    primary,
    fg,
    heading,
    badgeFg:cssColorIsLight(fg)?'#0c1829':'#ffffff',
    accent:hasAccent?rawAccent:'',
    leftBar,
  }
}
const significantWxRe=/дожд|снег|туман|дым|мгл|гроз|град|метел|ливень|шторм|пыль|rain|snow|fog|haze|mist|storm|drizzle|sleet|thunder/i
function compactWeather(raw){
  if(!raw)return ''
  const s=String(raw).trim()
  const windMs=Number(s.match(/(\d+(?:\.\d+)?)\s*(?:м\/с|m\/s)/i)?.[1]||0)
  const tempMatch=s.match(/(-?\d+(?:\.\d+)?)\s*°\s*C?/i)
  const glyphMatch=s.match(/^([^\d\w+\-°\s]+(?:\ufe0f)?)/u)
  const isSig=significantWxRe.test(s)||windMs>=15
  if(isSig){
    // Keep concise text without trailing verbose calm wind if already has hazard word
    return windMs>=15?s:(s.replace(/\s*\d+(?:\.\d+)?\s*(?:м\/с|m\/s)$/i,'').trim()||s)
  }
  if(tempMatch){
    const val=Math.round(Number(tempMatch[1]))
    const tStr=(val>0?'+':'')+val+'°C'
    return [glyphMatch?.[1]||'',tStr].filter(Boolean).join(' ')
  }
  return s
}
export function preFlightCountdown(dep,now,status,lang){
  const boarding=dep-now<=3*3600000&&dep-now>40*60000&&!/посадка|выход закрыт|boarding|gate closed/i.test(status||'')
  const target=boarding?dep-40*60000:dep
  if(!(target>now))return ''
  return (boarding?'≈ '+tr('До начала посадки','Until boarding starts',lang):tr('До вылета','Until departure',lang))+' · '+connectionDuration(target-now,lang)
}
export function liveWeatherWords(text,lang){
  return weatherLabel(text,lang).replace(/^[^\p{L}\d+−-]+/u,'').trim()
}
export function showTracking(parent,r,catalog,signature='',preview=false,opts={}){
  const lang=typeof opts.lang==='string'&&SUPPORTED_LANGS.includes(opts.lang)?opts.lang:(opts.en===true?(getWebLang()==='ru'?'en':getWebLang()):opts.en===false?'ru':getWebLang())
  const en=lang!=='ru',loc=trackLocale(lang),t=(ru,eng)=>tr(ru,eng,lang)
  const a=catalog.airports[r.from],b=catalog.airports[r.to],now=Date.now()
  const src=r.zone||a?.[2]||'UTC',dest=r.destinationZone||b?.[2]||'UTC'
  const zone=opts.zone==='device'?Intl.DateTimeFormat().resolvedOptions().timeZone:src
  const dayOf=(v,z=zone)=>wall(v,z).slice(0,10)
  const shortDate=(v,z=zone)=>new Date(v).toLocaleDateString(loc,{timeZone:z,day:'numeric',month:'short'})
  const timeOnly=(v,z=zone)=>wall(v,z).slice(11)
  const stamp=(v,z=zone)=>timeOnly(v,z)+' · '+shortDate(v,z)
  const dep=r.depActual||r.depEstimate||r.departure,arr=r.arrActual||r.arrEstimate||r.arrival
  const depDay=dayOf(dep,zone)
  const timeIfSameDay=(v,z=zone)=>timeOnly(v,z)+(dayOf(v,z)!==depDay?' · '+shortDate(v,z):'')
  const history=opts.history||[]
  const gate=history.find(e=>e.field==='gate')
  const statusStr=String(r.status||'')
  const depShiftMin=Math.round((dep-r.departure)/60000)
  const isAlert=/отмен|изменён маршрут|cancel|divert/i.test(statusStr)
  const isWarn=!isAlert&&(depShiftMin>=15||/задерж|delay/i.test(statusStr)||Boolean(gate&&r.gate===gate.to))
  const departed=Boolean(r.depActual||r.airborne||/в полёте|вылетел|на подлёте|приземлился|прибыл|in flight|departed|approaching|landed|arrived/i.test(statusStr))
  const landed=Boolean(r.arrActual||/приземлился|прибыл|landed|arrived/i.test(statusStr))
  const card=element(parent,'section','','clientCard'+(isAlert?' alert':isWarn?' warn':''))
  const head=element(card,'div','','clientHead')
  element(head,'small',signature||t('ОТСЛЕЖИВАНИЕ РЕЙСА','FLIGHT TRACKING'))
  const safeStatus=r.status?(normalizePublicStatus(r.status)||'Статус не получен'):''
  element(head,'strong',statusLabel(safeStatus,lang)||t('По плану','Scheduled'))
  const cityFor=(code,port)=>cityLabel(catalog,code,lang)||code
  const airportFor=(code,port)=>en?(port?.[1]||''):(catalog?.ru?.[code]?.[1]||port?.[1]||'')
  const brand=airlineBrand(r.number,r.airline,catalog)
  const h=element(card,'h2','','flightTitle'+(brand?' branded '+(brand.light?'brandLight':'brandDark'):''))
  if(brand&&h.style?.setProperty){
    h.style.setProperty('--brand-bg',brand.background||brand.primary)
    h.style.setProperty('--brand-fg',brand.foreground)
    if(brand.accent&&brand.accent.toLowerCase()!==brand.primary.toLowerCase()&&brand.accent.toLowerCase()!==brand.foreground.toLowerCase())h.style.setProperty('--brand-accent',brand.accent)
  }
  const displayNumber=n=>String(n||'').replace(/\s/g,'').toUpperCase().replace(/^([A-Z]{3}|[A-Z]\d|\d[A-Z]|[A-Z]{2})0+(?=\d)/,'$1')
  const titleGroup=element(h,'div','','titleGroup')
  element(titleGroup,'strong',displayNumber(r.number)+' · '+cityFor(r.from,a)+' → '+cityFor(r.to,b))
  const timeUnknown=r.timeUnknown===true
  const arrivalUnknown=timeUnknown||r.arrivalUnknown===true
  const opCode=r.operatingCarrier?.trim()?.toUpperCase()
  const flightCode=/^[A-Z]{3}(?=\d)/.exec(r.number||'')?.[0]||r.number?.slice(0,2)?.toUpperCase()
  const opName=opCode&&opCode!==flightCode&&!(rossiyaLeg(r.number)&&['FV','SDM','SU','AFL'].includes(opCode))?(catalog?.airlines?.[opCode]||opCode):null
  const flightDur=!arrivalUnknown&&arr>dep?connectionDuration(arr-dep,lang):null
  const routeKm=a&&b?km(a,b)+t(' км',' km'):null
  const subParts=[shortDate(dep,zone),flightDur,routeKm,flightBrandName(r.number,r.airline,lang)].filter(Boolean)
  if(subParts.length)element(titleGroup,'small',subParts.join(' · '))
  if(opName)element(titleGroup,'small','↳ '+uiFormat(tr('Выполняется %1$s','Operated by %1$s',lang),opName),'codeshareLine')
  if(!preview&&opts.logos!==false&&(rossiyaLeg(r.number)||/^[A-Z0-9]{2}\d/.test(r.number))){
    const carrierId=flightBrandCode(r.number)
    const emblem=createCarrierLogo(carrierId,brand,catalog,'carrierLogo')
    if(emblem)h.prepend(emblem)
  }
  if(gate&&r.gate===gate.to)element(card,'div',t('Изменён выход','Gate change')+' · '+gate.from+' → '+gate.to+' · '+stamp(gate.at),'gateNotice')
  if(r.staleBinding===true)element(card,'div',t('Показаны последние известные данные — расписание этого участка могло измениться, уточните у перевозчика или агента.',"Showing last known data — this leg's schedule may have changed; confirm with the airline or agent."),'gateNotice staleBindingNotice')
  const planeLabel=departed?displayNumber(r.number):[t('Прилетающий борт','Inbound aircraft'),r.registration].filter(Boolean).join(' · ')
  const point=r.signal&&now>=r.signal-60000&&!r.arrActual&&Number.isFinite(r.lat)&&Number.isFinite(r.lon)?[null,null,null,r.lat,r.lon,r.heading,now-r.signal>300000,Boolean(r.approx),planeLabel]:null
  if(a&&b&&!preview&&opts.map!==false){
    const map=element(card,'canvas');map.width=660;map.height=206
    draw(map,localPort(catalog,r.from,lang),localPort(catalog,r.to,lang),catalog.lines,point,lang)
    const ageMin=point?Math.max(0,Math.floor((now-r.signal)/60000)):0
    const ageTxt=ageMin===0?t('<1 мин назад','<1 min ago'):ageMin>=60?Math.floor(ageMin/60)+t(' ч ','h ')+(ageMin%60?ageMin%60+t(' мин назад','m ago'):t('назад','ago')):ageMin+t(' мин назад',' min ago')
    const approxTxt=point&&r.approx?t(' · район приёмника (без GPS)',' · receiver area (no GPS)'):''
    const inboundPrefix=point&&!departed?t('Прилетающий борт','Inbound aircraft')+' · ':''
    const skyBadge=opts.skyState?trackingStatusBadge(r,opts.skyState,b,now,lang):null
    const mapLead=point
      ?inboundPrefix+(skyBadge?skyBadge.full+' · ':(now-r.signal>300000?t('Местоположение получено · ','Location received · '):t('Сигнал · ','Signal · ')))+ageTxt+approxTxt
      :(skyBadge?t('Схема маршрута','Route diagram')+' · '+skyBadge.full:t('Схема маршрута','Route diagram'))
    element(card,'small',mapLead+' · '+km(a,b)+t(' км',' km'))
    if(point&&(Number.isFinite(r.altitudeM)||Number.isFinite(r.speedKmh)||r.onGround)){
      const parts=[]
      if(r.onGround)parts.push(t('На земле','On ground'))
      else if(Number.isFinite(r.altitudeM))parts.push(r.altitudeM.toLocaleString(loc)+t(' м',' m'))
      if(Number.isFinite(r.speedKmh))parts.push(r.speedKmh+t(' км/ч',' km/h'))
      if(Number.isFinite(r.heading))parts.push(Math.round(r.heading)+'°')
      if(parts.length)element(card,'small',parts.join(' · '),'telemetryLine')
    }
  }
  const offline=globalThis.navigator?.onLine===false
  const stale=r.updated>0&&now-r.updated>1800000
  const wxSide=departed?'destination':'origin'
  const wxAt=r[wxSide+'WeatherAt']
  const wx=r[wxSide+'Weather']
  if(!landed&&!isAlert&&wx&&wxAt&&now-wxAt>=0&&now-wxAt<=10800000){
    const city=departed?cityFor(r.to,b):cityFor(r.from,a)
    element(card,'small',[city,liveWeatherWords(wx,lang),(offline||now-wxAt>=3600000)&&stamp(wxAt)].filter(Boolean).join(' · '),'liveWeather')
  }
  if(!landed&&!isAlert&&(offline||stale)){
    const note=offline?t('Без сети','Offline'):t('Сохранённый статус','Saved status')
    element(card,'small',[note,r.updated&&stamp(r.updated)].filter(Boolean).join(' · '),'liveDataNote')
  }
  if(timeUnknown){
    element(card,'small',t('Время не указано','Time not specified'),'mapEta')
  }else if(arrivalUnknown){
    if(!isAlert&&now<dep&&!departed)element(card,'small',preFlightCountdown(dep,now,r.status,lang),'mapEta')
  }else if(!isAlert&&arr>dep){
    const dur=ms=>connectionDuration(ms,lang)
    const remKm=point&&b&&!r.arrActual?km(point,b):null
    const groundTouchdown=departed&&!landed&&detectLandingTrigger(r,b,now)
    const awaitingDeparture=!departed&&!landed&&now>=dep&&now<arr
    if(groundTouchdown){
      const etaBox=element(card,'div','','etaBig touch')
      const left=element(etaBox,'div')
      element(left,'small',t('Борт на земле','Aircraft on ground'))
      element(left,'strong',t('Ждём подтверждения прилёта','Awaiting arrival confirmation'))
    }else if(awaitingDeparture){
      const etaBox=element(card,'div','','etaBig touch')
      const left=element(etaBox,'div')
      element(left,'small',t('Готовится к вылету','Preparing for departure'))
      element(left,'strong',t('Ждём подтверждения вылета','Awaiting departure confirmation'))
      if(now-dep>=60000)element(etaBox,'span','+'+dur(now-dep),'etaDist')
    }else if(departed&&!landed&&now<arr){
      const etaBox=element(card,'div','','etaBig')
      const left=element(etaBox,'div')
      element(left,'small',(offline||stale?'≈ ':'')+t('До прилёта','Until arrival'))
      element(left,'strong',dur(arr-now))
      if(remKm!=null)element(etaBox,'span','~'+remKm+t(' км до ',' km to ')+cityFor(r.to,b),'etaDist')
    }else{
      const etaText=landed?t('Прибытие подтверждено','Arrival confirmed')
        :now<dep&&!departed?preFlightCountdown(dep,now,r.status,lang)
        :now<arr?t('До прилёта по времени ','Estimated arrival in ')+dur(arr-now)+(remKm!=null?' · ~'+remKm+t(' км до ',' km to ')+cityFor(r.to,b):'')
        :t('Ожидаем подтверждения прилёта','Awaiting arrival confirmation')
      element(card,'small',etaText,'mapEta')
    }
    const bar=element(card,'progress','','mapProgress');bar.max=1;bar.value=Math.min(1,Math.max(0,(now-dep)/(arr-dep)))
  }
  const route=element(card,'div','','clientRoute')
  const sides=[[a,r.from,dep,r.departure,r.depActual,'origin',true,zone],[b,r.to,arr,r.arrival,r.arrActual,'destination',false,opts.zone==='local'?dest:zone]]
  for(const [port,code,v,plan,actual,side,first,z] of sides)
    element(route,'small',(first?t('Вылет','Departure'):t('Прилёт','Arrival'))+' · '+friendlyTimeZone(z,v,lang),'routeLabel')
  for(const [port,code,v,plan,actual,side,first] of sides){
    if(opts.onAirport&&port){
      const bEl=element(route,'button','','routeCode codeBtn')
      bEl.type='button'
      bEl.ariaLabel=t('Информация об аэропорте ','Airport info ')+code
      bEl.onclick=()=>opts.onAirport(code)
      const codeSpan=element(bEl,'span',code,'codeText')
      const dot=element(bEl,'span','ⓘ','infoDot')
      if(!first){bEl.replaceChildren(dot,codeSpan)}
    }else element(route,'b',code,'routeCode')
  }
  for(const [port,code,v,plan,actual,side,first,z] of sides){
    const sideUnknown=first?timeUnknown:arrivalUnknown
    if(sideUnknown){
      element(route,'strong','—','routeTime unknown')
    }else{
      const shift=Math.round((v-plan)/60000)
      element(route,'strong',timeIfSameDay(v,z),'routeTime '+(shift>0?'late':shift<0?'early':''))
    }
  }
  for(const [port,code,v,plan,actual,side,first,z] of sides){
    const meta=element(route,'div','','routeMeta')
    const sideUnknown=first?timeUnknown:arrivalUnknown
    if(sideUnknown){
      element(meta,'small',t('Время не указано','Time not specified'))
    }else{
      const shift=Math.round((v-plan)/60000),changed=shift!==0
      const baseLabel=actual?t('Факт','Actual'):changed?t('Прогноз','Estimated'):r.scheduleConfirmed===false?t('Из документа','From document'):t('План','Scheduled')
      element(meta,'small',baseLabel+(shift?' · '+(shift>0?'+':'')+shift+t(' мин',' min'):''))
      if(changed)element(meta,'small',t('По плану ','Scheduled ')+timeIfSameDay(plan,z))
      if(!first&&z!==dest)element(meta,'small',t('На месте ','Local ')+timeIfSameDay(v,dest))
    }
  }
  for(const [port,code] of sides)
    element(route,'small',airportFor(code,port),'airportName')
  if(sides.some(s=>sanitizePublicWeather(r[s[5]+'Weather']))){
    for(const [port,code,v,plan,actual,side] of sides){
      const weather=sanitizePublicWeather(r[side+'Weather'])
      const received=r[side+'WeatherAt']
      if(weather&&(!received||now-received<=10800000)){
        const temp=Number(weather.match(/(-?\d+(?:\.\d+)?)\s*°/)?.[1])
        const chip=element(route,'div',compactWeather(weatherLabel(weather,lang)),'wx '+(temp<0?'frost':temp>28?'hot':''))
        chip.title=weatherLabel(weather,lang)
      }else element(route,'span','','wxEmpty')
    }
  }
  if(sides.some(s=>r[s[5]+'WeatherAt'])){
    for(const [port,code,v,plan,actual,side,first,z] of sides){
      const at=r[side+'WeatherAt']
      if(at)element(route,'small',timeIfSameDay(at,z)+(now-at>3600000?t(' · архив',' · stale'):''),'wxTime')
      else element(route,'span','','wxEmpty')
    }
  }
  if(!/отмен|cancel/i.test(statusStr))renderFavtBrief(card,{favt:opts.favt,from:r.from,to:r.to,catalog,lang,departed,landed})
  const factDefs=departed
    ?[['arrivalTerminal',t('Терминал прилёта','Arrival terminal')],['baggage',t('Багаж','Belt')]]
    :[...(r.boardingTime?[['boardingTime',t('Посадка','Boarding')]]:[]),['departureTerminal',t('Терминал вылета','Departure terminal')],['checkIn',t('Стойки регистрации','Check-in')],['gate',t('Выход на посадку','Gate')],['arrivalTerminal',t('Терминал прилёта','Arrival terminal')],['baggage',t('Багаж','Belt')]]
  const change=element(card,'div','','clientFacts')
  for(const [k,title] of factDefs){
    const field=element(change,'div')
    element(field,'small',title)
    element(field,'strong',r[k]||'—',r[k]?'':'unknown')
  }
  const aircraftAge=r.age||formatAircraftAge(curatedAircraftInfo(r.registration)?.firstFlight||curatedAircraftInfo(r.registration)?.year)
  const info=[r.model,r.registration,ageLabel(aircraftAge,lang)].filter(Boolean).join(' · ')
  if(info)element(card,'p',t('Борт · ','Aircraft · ')+info)
  const conc=r.concierge
  if(conc&&typeof conc==='object'&&!isAlert){
    const chips=[]
    if(typeof conc.wifi==='boolean')chips.push({text:'Wi-Fi · '+(conc.wifi?t('Есть','Available'):t('Нет','Not available'))})
    if(typeof conc.meal==='boolean')chips.push({text:t('Питание на борту','Meal on board')+' · '+(conc.meal?t('Есть','Available'):t('Нет','Not available'))})
    if(Number.isFinite(conc.onTimePct)){
      const delayTxt=Number.isFinite(conc.avgDelayMin)&&conc.avgDelayMin>=5?' (~+'+conc.avgDelayMin+' '+t('мин','min')+')':''
      chips.push({text:t('Вовремя','On time')+' · '+conc.onTimePct+'%'+delayTxt})
    }
    if(Number.isFinite(conc.airportOnTimePct)){
      const cancelTxt=Number.isFinite(conc.airportCancelled)&&conc.airportCancelled>0?' · '+t('отмен','cancelled')+': '+conc.airportCancelled:''
      chips.push({text:r.from+' '+t('вовремя','on time')+' · '+conc.airportOnTimePct+'%'+cancelTxt})
    }
    if(conc.inboundNumber&&!departed){
      const inDelay=Number.isFinite(conc.inboundDelayMin)&&conc.inboundDelayMin>=15?' · +'+conc.inboundDelayMin+' '+t('мин','min'):''
      chips.push({text:t('Входящий борт','Inbound aircraft')+' · '+displayNumber(conc.inboundNumber)+(conc.inboundFrom?' ('+conc.inboundFrom+')':'')+inDelay,warn:Number(conc.inboundDelayMin)>=15})
    }
    const tipTexts={
      rain:t('Возьмите дождевик','Bring a raincoat'),
      warm_layer:t('Возьмите тёплую одежду','Pack a warm layer'),
      wind:t('Возьмите ветровку','Bring a windbreaker'),
      lighter:t('Выберите одежду полегче','Dress for warmer weather'),
    }
    if(conc.arrivalTip&&tipTexts[conc.arrivalTip]&&!landed)chips.push({text:tipTexts[conc.arrivalTip]})
    if(Number.isFinite(conc.tzShiftMin)&&Math.abs(conc.tzShiftMin)>=180){
      const sign=conc.tzShiftMin<0?'−':'+',abs=Math.abs(conc.tzShiftMin)
      chips.push({text:t('Разница во времени','Time difference')+' · '+sign+Math.floor(abs/60)+':'+String(abs%60).padStart(2,'0')})
    }
    if(chips.length){
      const bar=element(card,'div','','clientConcierge')
      for(const ch of chips)element(bar,'span',ch.text,'conciergeChip'+(ch.warn?' warn':''))
    }
  }
  if(r.photo&&r.credit&&!preview){
    const link=element(card,'a','© '+r.credit+(r.license?' · '+r.license:''));link.href=r.photoPage;link.rel='noreferrer';link.target='_blank'
    const img=new Image();img.className='airframe';img.alt=r.registration;img.loading='lazy';img.referrerPolicy='no-referrer';img.onerror=()=>link.remove();img.src=r.photo;link.prepend(img)
  }
  if(history.length){
    const d=element(card,'details');element(d,'summary',t('Изменения','Changes')+' · '+history.length)
    for(const e of history){
      const val=v=>typeof v==='number'?stamp(v):statusLabel(v,lang)
      element(d,'p',stamp(e.at)+' · '+({gate:t('Выход','Gate'),status:t('Статус','Status'),depEstimate:t('Вылет','Departure'),arrEstimate:t('Прилёт','Arrival'),departureTerminal:t('Терминал вылета','Departure terminal'),arrivalTerminal:t('Терминал прилёта','Arrival terminal')})[e.field]+' · '+val(e.from)+' → '+val(e.to))
    }
  }
  const foot=element(card,'div','','cardFooter')
  if(r.originWeather||r.destinationWeather)element(foot,'small','Open-Meteo · CC BY 4.0 / METAR')
  element(foot,'small',r.updated?t('Данные на ','Updated ')+stamp(r.updated)+(now-r.updated>1800000?t(' · Нет свежих данных',' · Stale data'):''):t('Время обновления неизвестно','Update time unknown'))
}
export function previewLinkExpiry(leg,now=Date.now()){
  if(!leg||!Number.isFinite(leg.departure)||!Number.isFinite(leg.arrival))return now+86400000
  const depActual=leg.depActual||(leg.dep?.actual?leg.dep.time:null)
  const depEstimate=leg.depEstimate||(!leg.dep?.actual?leg.dep?.time:null)
  const arrActual=leg.arrActual||(leg.arr?.actual?leg.arr.time:null)
  const arrEstimate=leg.arrEstimate||(!leg.arr?.actual?leg.arr?.time:null)
  const departs=depActual||depEstimate||leg.departure
  const expArr=arrActual||Math.max(arrEstimate||leg.arrival,departs+(leg.arrival-leg.departure))
  return Math.min(now+31*86400000,leg.arrival+7*86400000,expArr+86400000)
}
function loadStreamByKey(key){
  try{const data=JSON.parse(localStorage.getItem(key));if(data?.expires>Date.now())return data}catch{}
}
function findStream(r){
  if(!r)return null
  const own=storeKey(r)
  const direct=loadStreamByKey(own)
  if(direct)return {key:own,saved:direct,secondary:false,scheduleMismatch:false}
  const now=Date.now()
  for(let i=0;i<localStorage.length;i++){
    const k=localStorage.key(i)
    if(!k?.startsWith('skyobs-stream-1/'))continue
    try{
      const data=JSON.parse(localStorage.getItem(k))
      if(data?.expires>now&&Array.isArray(data.following)&&data.following.includes(own)){
        return {key:k,saved:data,secondary:true,scheduleMismatch:false}
      }
    }catch{}
  }
  // Stable flight id lookup when scheduled departure or route shifted on the SAME tracked flight.
  // Never auto-match purely by flight number!
  if(r.id){
    for(let i=0;i<localStorage.length;i++){
      const k=localStorage.key(i)
      if(!k?.startsWith('skyobs-stream-1/'))continue
      try{
        const data=JSON.parse(localStorage.getItem(k))
        if(!data||!(data.expires>now))continue
        if(data.rootId&&data.rootId===r.id){
          return {key:k,saved:data,secondary:false,scheduleMismatch:true}
        }
        if(Array.isArray(data.followingIds)&&data.followingIds.includes(r.id)){
          return {key:k,saved:data,secondary:true,scheduleMismatch:true}
        }
      }catch{}
    }
  }
  return null
}
export function findRowForStream(rows,key,saved){
  if(!Array.isArray(rows))return null
  return rows.find(r=>storeKey(r)===key)||(saved?.rootId?rows.find(r=>r?.id===saved.rootId):null)||null
}
function loadStream(r){
  return findStream(r)?.saved
}
function legFinishedSnapshot(snap,now=Date.now()){
  return Boolean(snap&&(snap.arrActual||(Number.isFinite(snap.arrival)&&snap.arrival<now)))
}
export function inspectStreamBinding(found,row,catalog,rows=[],now=Date.now()){
  if(!found)return {card:null,targetMismatch:false,hasIssues:false,shiftedLegs:[],missingLegs:[],reissueRows:null,staleCount:0}
  const {key,saved,secondary,scheduleMismatch}=found
  const prevCard=(()=>{try{return JSON.parse(saved.previous||'null')}catch{return null}})()
  const prevRoot=prevCard?(()=>{const copy={...prevCard};delete copy.legs;delete copy.history;return copy})():null
  const prevLegs=Array.isArray(prevCard?.legs)?prevCard.legs:[]
  const allRows=Array.isArray(rows)?rows:[]
  const shiftedLegs=[]
  const missingLegs=[]
  const reissueRows=[]
  let staleCount=0
  let targetMismatch=Boolean(scheduleMismatch)

  const exactRoot=(!secondary&&row&&storeKey(row)===key)?row:(allRows.find(r=>storeKey(r)===key)||null)
  const shiftedRoot=!exactRoot&&saved.rootId?(row?.id===saved.rootId?row:(allRows.find(r=>r?.id===saved.rootId)||null)):null
  let base=null
  if(exactRoot){
    base=forClient(exactRoot,catalog)
    reissueRows.push(exactRoot)
  }else if(shiftedRoot){
    shiftedLegs.push(`${shiftedRoot.number} (${shiftedRoot.from} → ${shiftedRoot.to})`)
    reissueRows.push(shiftedRoot)
    if(!secondary)targetMismatch=true
    if(prevRoot){base={...prevRoot,staleBinding:true};staleCount++}
  }else if(prevRoot){
    if(legFinishedSnapshot(prevRoot,now)){
      base={...prevRoot}
    }else{
      missingLegs.push(`${prevRoot.number} (${prevRoot.from} → ${prevRoot.to})`)
      base={...prevRoot,staleBinding:true}
      staleCount++
    }
  }
  if(!base)return {card:null,targetMismatch,hasIssues:true,shiftedLegs,missingLegs,reissueRows:null,staleCount}

  if(saved.following?.length){
    const followingIds=Array.isArray(saved.followingIds)?saved.followingIds:[]
    const extra=[]
    for(let i=0;i<saved.following.length;i++){
      const k=saved.following[i]
      const expId=followingIds[i]||null
      const live=(secondary&&row&&storeKey(row)===k)?row:(allRows.find(r=>storeKey(r)===k)||null)
      if(live){
        extra.push(forClient(live,catalog))
        reissueRows.push(live)
        continue
      }
      const shifted=expId?(row?.id===expId?row:(allRows.find(r=>r?.id===expId)||null)):null
      const prevLeg=prevLegs[i]||null
      if(shifted){
        shiftedLegs.push(`${shifted.number} (${shifted.from} → ${shifted.to})`)
        reissueRows.push(shifted)
        if(row&&shifted===row)targetMismatch=true
        if(!prevLeg)return {card:null,targetMismatch,hasIssues:true,shiftedLegs,missingLegs,reissueRows:null,staleCount}
        extra.push({...prevLeg,staleBinding:true})
        staleCount++
      }else if(prevLeg){
        if(legFinishedSnapshot(prevLeg,now)){
          extra.push({...prevLeg})
        }else{
          missingLegs.push(`${prevLeg.number} (${prevLeg.from} → ${prevLeg.to})`)
          extra.push({...prevLeg,staleBinding:true})
          staleCount++
        }
      }else{
        return {card:null,targetMismatch,hasIssues:true,shiftedLegs,missingLegs,reissueRows:null,staleCount}
      }
    }
    base.legs=extra
  }
  const canReissue=reissueRows.length>0&&!missingLegs.length&&reissueRows.every((v,i)=>!i||v.departure>=reissueRows[i-1].arrival)
  return {
    card:base,
    targetMismatch,
    hasIssues:shiftedLegs.length>0||missingLegs.length>0,
    shiftedLegs,
    missingLegs,
    reissueRows:canReissue?reissueRows:null,
    staleCount,
  }
}
function buildStreamCard(found,row,catalog,rows){
  return inspectStreamBinding(found,row,catalog,rows).card
}
const publishing=new Set()
const pendingPublish=new Map()
const deferredOfflinePublish=new Map()
let onlineFlushBound=false

function clearStreamPublishQueues(key){
  pendingPublish.delete(key)
  deferredOfflinePublish.delete(key)
}

function bindOnlinePublicationFlush(){
  if(onlineFlushBound||typeof globalThis.window?.addEventListener!=='function')return
  onlineFlushBound=true
  globalThis.window.addEventListener('online',()=>{flushPendingPublications()})
}

function resolveQueuedCard(key,actual,queued){
  if(queued.row&&queued.catalog){
    const rebuilt=buildStreamCard({key,saved:actual,secondary:Boolean(queued.secondary),scheduleMismatch:false},queued.row,queued.catalog,queued.rows||[])
    if(rebuilt)return {card:rebuilt,serialized:JSON.stringify(rebuilt)}
  }
  return {card:queued.card,serialized:queued.serialized}
}

async function drainPublication(key,initialOwner,initialCard,initialSerialized){
  publishing.add(key)
  let nextOwner=initialOwner
  let nextCard=initialCard
  let nextSerialized=initialSerialized
  let retried409=0
  try{
    while(nextCard){
      const actualBefore=loadStreamByKey(key)
      if(!actualBefore||actualBefore.owner!==nextOwner){
        clearStreamPublishQueues(key)
        break
      }
      if(actualBefore.previous===nextSerialized){
        const queued=pendingPublish.get(key)
        if(queued){
          pendingPublish.delete(key)
          if(queued.owner===actualBefore.owner){
            const fresh=resolveQueuedCard(key,actualBefore,queued)
            if(fresh.serialized!==actualBefore.previous){
              nextOwner=queued.owner;nextCard=fresh.card;nextSerialized=fresh.serialized;retried409=0
              continue
            }
          }
        }
        break
      }
      if(globalThis.navigator?.onLine===false){
        deferredOfflinePublish.set(key,{owner:nextOwner,card:nextCard,serialized:nextSerialized})
        bindOnlinePublicationFlush()
        break
      }
      try{
        const next=await exchange({op:'publish',owner:actualBefore.owner,revision:actualBefore.revision,card:nextCard})
        const actual=loadStreamByKey(key)
        if(!actual||actual.owner!==nextOwner){
          // Link was revoked or replaced while request was in flight — never re-publish.
          clearStreamPublishQueues(key)
          break
        }
        const savedAfter={...actual,...next,previous:nextSerialized}
        localStorage.setItem(key,JSON.stringify(savedAfter))
        deferredOfflinePublish.delete(key)
        retried409=0
        const queued=pendingPublish.get(key)
        if(queued){
          pendingPublish.delete(key)
          if(queued.owner===savedAfter.owner){
            const fresh=resolveQueuedCard(key,savedAfter,queued)
            if(fresh.serialized!==nextSerialized){
              nextOwner=queued.owner;nextCard=fresh.card;nextSerialized=fresh.serialized
              continue
            }
          }
        }
        break
      }catch(e){
        const actual=loadStreamByKey(key)
        if(!actual||actual.owner!==nextOwner){
          clearStreamPublishQueues(key)
          break
        }
        if(e.status===410){
          localStorage.removeItem(key)
          clearStreamPublishQueues(key)
          break
        }
        if(e.status===409&&e.revision>actualBefore.revision&&retried409<2){
          retried409++
          const bumped={...actual,revision:Math.max(actual.revision,e.revision)}
          localStorage.setItem(key,JSON.stringify(bumped))
          const queued=pendingPublish.get(key)
          if(queued&&queued.owner===bumped.owner){
            pendingPublish.delete(key)
            const fresh=resolveQueuedCard(key,bumped,queued)
            nextOwner=queued.owner;nextCard=fresh.card;nextSerialized=fresh.serialized
          }
          continue
        }
        if(e.status===409||e.status===400||e.status===403){
          clearStreamPublishQueues(key)
          break
        }
        // Transient network / offline error: preserve latest desired state for reconnect retry.
        const latest=pendingPublish.get(key)
        pendingPublish.delete(key)
        if(latest&&latest.owner===actual.owner){
          const fresh=resolveQueuedCard(key,actual,latest)
          deferredOfflinePublish.set(key,{owner:latest.owner,card:fresh.card,serialized:fresh.serialized})
        }else{
          deferredOfflinePublish.set(key,{owner:nextOwner,card:nextCard,serialized:nextSerialized})
        }
        bindOnlinePublicationFlush()
        break
      }
    }
  }finally{
    publishing.delete(key)
    const late=pendingPublish.get(key)
    if(late){
      pendingPublish.delete(key)
      const actual=loadStreamByKey(key)
      if(actual&&actual.owner===late.owner){
        const fresh=resolveQueuedCard(key,actual,late)
        if(actual.previous!==fresh.serialized){
          await drainPublication(key,late.owner,fresh.card,fresh.serialized)
        }
      }
    }
  }
}

export async function flushPendingPublications(){
  if(globalThis.navigator?.onLine===false)return
  const entries=[...deferredOfflinePublish.entries()]
  for(const [key,item] of entries){
    deferredOfflinePublish.delete(key)
    const actual=loadStreamByKey(key)
    if(!actual||actual.owner!==item.owner||actual.previous===item.serialized)continue
    if(publishing.has(key)){
      pendingPublish.set(key,item)
      continue
    }
    await drainPublication(key,item.owner,item.card,item.serialized)
  }
}

export async function syncPublication(row,catalog,rows=[]){
  const found=findStream(row)
  if(!found)return
  const {key,saved}=found
  const binding=inspectStreamBinding(found,row,catalog,rows)
  if(binding.targetMismatch||!binding.card)return
  const card=binding.card
  const current=JSON.stringify(card)
  if(publishing.has(key)){
    pendingPublish.set(key,{owner:saved.owner,row,catalog,rows,secondary:found.secondary,card,serialized:current})
    return
  }
  if(saved.previous===current){
    deferredOfflinePublish.delete(key)
    return
  }
  await drainPublication(key,saved.owner,card,current)
}
function notifyStreamsChanged(){
  try{globalThis.window?.dispatchEvent?.(new Event('skyobs-streams-changed'))}catch{}
}
export function listActiveStreams(now=Date.now()){
  const out=[]
  if(typeof localStorage==='undefined')return out
  for(let i=0;i<localStorage.length;i++){
    const key=localStorage.key(i)
    if(!key?.startsWith('skyobs-stream-1/'))continue
    try{
      const saved=JSON.parse(localStorage.getItem(key))
      if(!saved||!(saved.expires>now)||!Array.isArray(saved.links)||!saved.links.length)continue
      let card=null
      try{card=JSON.parse(saved.previous||'null')}catch{}
      out.push({key,saved,card})
    }catch{}
  }
  out.sort((a,b)=>(b.saved.published||0)-(a.saved.published||0))
  return out
}
export function inspectStreamLink(owner,token){
  return exchange({op:'inspect',owner,token,brief:true})
}
export function hasActiveStream(row){
  return Boolean(findStream(row))
}
export async function pushStreamUpdate(row,catalog,rows=[]){
  const found=findStream(row)
  if(!found)return 'none'
  const {key,saved}=found
  const binding=inspectStreamBinding(found,row,catalog,rows)
  if(binding.targetMismatch)return 'mismatch'
  if(!binding.card)return 'missing'
  const serialized=JSON.stringify(binding.card)
  if(saved.previous===serialized){
    if(binding.shiftedLegs.length)return 'mismatch'
    if(binding.missingLegs.length)return 'missing'
    return 'same'
  }
  await syncPublication(row,catalog,rows)
  if(loadStreamByKey(key)?.previous!==serialized)return 'error'
  return binding.hasIssues?'sent_partial':'sent'
}
export function agentDialog(row,catalog,rows=[]){
  const modal=element(document.body,'dialog','','clientDialog')
  modal.onclose=()=>modal.remove()
  function render(){
    modal.replaceChildren()
    const head=element(modal,'div','','clientHead')
    element(head,'h3',tr('Отслеживание для клиента','Client tracking'))
    button(head,'×',()=>modal.close())
    const found=findStream(row)
    const saved=found?.saved||null
    const targetKey=found?.key||storeKey(row)
    const binding=found?inspectStreamBinding(found,row,catalog,rows):null
    const card=(binding?.card)||forClient(row,catalog)
    showTracking(modal,card,catalog,saved?.signature,true,{lang:getWebLang()})
    if(found?.secondary){
      const nums=[card,...(card.legs||[])].map(l=>l.number).filter(Boolean).join(' → ')
      element(modal,'strong',nums?tr('Общая ссылка маршрута: ','Shared route link: ')+nums+tr(' (включает этот рейс)',' (includes this flight)'):tr('Общая ссылка маршрута включает этот рейс','The shared route link includes this flight'))
    }
    if(binding?.shiftedLegs?.length){
      element(modal,'div',uiFormat(tr('Расписание участка изменилось: %1$s. Прежняя ссылка не передаст новое время — перевыпустите её с отзывом старой.','Leg schedule changed: %1$s. The old link cannot send the new schedule — reissue it and revoke the old one.'),binding.shiftedLegs.join(', ')),'gateNotice')
    }
    if(binding?.missingLegs?.length){
      element(modal,'div',uiFormat(tr('Участок не найден в списке рейсов: %1$s. Проверьте маршрут или перевыпустите ссылку.','Leg not found in your flight list: %1$s. Check the route or reissue the link.'),binding.missingLegs.join(', ')),'gateNotice')
    }
    if(saved?.following?.length&&!card.legs)element(modal,'strong',tr('Участок недоступен. Пересоздайте маршрут.','This leg is unavailable. Recreate the route.'))
    for(const leg of card.legs||[])element(modal,'p',leg.number+' · '+leg.from+' → '+leg.to)
    element(modal,'p',tr('Любой получатель ссылки увидит данные рейса. Не отправляйте личный код. Обновления поступают при проверке статуса в этом браузере.','Anyone with the link can see the flight details. Never send your personal code. Updates are sent when the status is checked in this browser.'))
    const box=element(modal,'div','','agentControls')
    const error=element(modal,'p','','agentFeedback')
    const persist=(s,k=targetKey)=>{localStorage.setItem(k,JSON.stringify(s));notifyStreamsChanged()}
    const run=async fn=>{
      box.inert=true
      try{await fn();render()}catch(e){error.textContent=e.message;error.className='agentFeedback error';box.inert=false}
    }
    if(!saved){
      const following=[]
      const options=rows.filter(r=>!r.demo&&r.departure>=row.arrival).sort((a,b)=>a.departure-b.departure)
      const until=element(box,'small','','agentSummaryMeta')
      function expiration(){const last=following.at(-1)||row;until.textContent=tr('Доступ до ','Available until ')+label(previewLinkExpiry(last,Date.now()))}
      expiration()
      if(options.length){
        const routeFold=element(box,'details','','agentFold')
        const routeSum=element(routeFold,'summary',tr('Продолжить маршрут (до 4 рейсов)','Continue the route (up to 4 flights)'))
        const limit=element(routeFold,'small','','agentSummaryMeta')
        for(const opt of options){
          const item=element(routeFold,'label',opt.number+' · '+opt.from+' → '+opt.to+' · '+label(opt.departure),'agentCheckRow')
          const check=element(item,'input');check.type='checkbox';item.prepend(check)
          check.onchange=()=>{
            if(check.checked&&following.length===3){check.checked=false;return}
            if(check.checked)following.push(opt);else following.splice(following.indexOf(opt),1)
            following.sort((a,b)=>a.departure-b.departure)
            limit.textContent=following.length?[row,...following].map(r=>r.number).join(' → '):''
            routeSum.textContent=following.length?tr('Продолжить маршрут · выбрано ','Continue the route · selected ')+(following.length+1)+tr(' из 4',' of 4'):tr('Продолжить маршрут (до 4 рейсов)','Continue the route (up to 4 flights)')
            expiration()
          }
        }
      }
      const createFold=element(box,'details','','agentFold')
      createFold.open=true
      element(createFold,'summary',tr('Подпись и код агента','Agent signature and code'))
      const name=element(createFold,'input');name.placeholder=tr('Подпись агента (видна клиенту)','Agent signature (visible to the client)');name.maxLength=48
      name.oninput=()=>{modal.querySelector(".clientCard small").textContent=name.value||tr('ОТСЛЕЖИВАНИЕ РЕЙСА','FLIGHT TRACKING')}
      const code=element(createFold,'input');code.type='password';code.autocomplete='off';code.placeholder=tr('Личный код агента (скрытый ввод)','Personal agent code (hidden input)')
      const labelBox=element(createFold,'label',tr('Могу передавать данные клиентам по условиям моих источников','The terms of my sources allow me to share data with clients'),'agentCheckRow')
      const consent=element(labelBox,'input');consent.type='checkbox';labelBox.prepend(consent)
      const boostBox=element(createFold,'label',tr('Автоуведомления клиенту (VariFlight MCP / OAG · только если клиент подписался)','Automatic client alerts (VariFlight MCP / OAG · only if the client subscribes)'),'agentCheckRow')
      const boardingBoost=element(boostBox,'input');boardingBoost.type='checkbox';boardingBoost.checked=true;boostBox.prepend(boardingBoost)
      button(createFold,tr('Создать ссылку','Create link'),()=>run(async()=>{
        if(!consent.checked||!code.value.trim())throw Error(tr('Введите код и подтвердите право на передачу данных.','Enter the code and confirm that you may share the data.'))
        if(following.some((v,i)=>i&&v.departure<following[i-1].arrival))throw Error(tr('Проверьте порядок рейсов','Check the order of the flights'))
        if(following.length)card.legs=following.map(r=>forClient(r,catalog));else delete card.legs
        const owner=secret(),token=secret(),signature=name.value.trim()
        const data=await exchange({op:'create',code:await codeProof(code.value),owner,token,signature,card,boardingBoost:boardingBoost.checked})
        code.value=''
        persist({...data,owner,rootId:row.id||undefined,following:following.map(storeKey),followingIds:following.map(r=>r.id||null),links:[token],signature,boardingBoost:boardingBoost.checked,previous:JSON.stringify(card)})
      }),'agentPrimaryBtn')
    }else{
      const dirty=saved.previous!==JSON.stringify(card)
      const metaCard=element(box,'div','','agentMetaBar')
      element(metaCard,'span',tr('Ссылок: ','Links: ')+saved.links.length,'agentPill')
      if(saved.boardingBoost)element(metaCard,'span',tr('Автоуведомления','Auto alerts'),'agentPill')
      element(metaCard,'span',tr('Опубликовано ','Published ')+label(saved.published),'agentPill muted')
      element(metaCard,'span',tr('до ','until ')+label(saved.expires),'agentPill muted')
      if(dirty)element(metaCard,'span',tr('Есть непереданные правки','Unsent changes'),'agentPill warn')
      if(binding?.hasIssues&&binding.reissueRows?.length){
        const reissueFold=element(box,'details','','agentFold')
        reissueFold.open=true
        element(reissueFold,'summary',tr('Перевыпуск ссылки с актуальным расписанием','Reissue link with updated schedule'))
        const reissueCode=element(reissueFold,'input');reissueCode.type='password';reissueCode.autocomplete='off';reissueCode.placeholder=tr('Личный код агента (скрытый ввод)','Personal agent code (hidden input)')
        button(reissueFold,tr('Перевыпустить ссылку (отозвать старую)','Reissue link (revoke old)'),()=>run(async()=>{
          if(!reissueCode.value.trim())throw Error(tr('Введите код агента.','Enter the agent code.'))
          const [newRoot,...newFollowing]=binding.reissueRows
          const newCard=forClient(newRoot,catalog)
          if(newFollowing.length)newCard.legs=newFollowing.map(r=>forClient(r,catalog))
          const newOwner=secret(),newToken=secret(),sig=saved.signature||''
          const created=await exchange({op:'create',code:await codeProof(reissueCode.value),owner:newOwner,token:newToken,signature:sig,card:newCard,boardingBoost:Boolean(saved.boardingBoost)})
          reissueCode.value=''
          const newKey=storeKey(newRoot)
          clearStreamPublishQueues(targetKey)
          persist({...created,owner:newOwner,rootId:newRoot.id||undefined,following:newFollowing.map(storeKey),followingIds:newFollowing.map(r=>r.id||null),links:[newToken],signature:sig,boardingBoost:Boolean(saved.boardingBoost),previous:JSON.stringify(newCard)},newKey)
          if(newKey!==targetKey)localStorage.removeItem(targetKey)
          await Promise.allSettled(saved.links.map(oldTok=>exchange({op:'revoke',owner:saved.owner,token:oldTok})))
          notifyStreamsChanged()
          error.textContent=tr('Новая ссылка создана, прежние ссылки отозваны.','A new link has been created and the old links were revoked.')
          error.className='agentFeedback ok'
        }),'agentPrimaryBtn')
      }
      const boostToggleRow=element(box,'label',tr('Автоуведомления клиенту (VariFlight MCP / OAG · только если клиент подписался)','Automatic client alerts (VariFlight MCP / OAG · only if the client subscribes)'),'agentCheckRow')
      const boostToggle=element(boostToggleRow,'input');boostToggle.type='checkbox';boostToggle.checked=Boolean(saved.boardingBoost);boostToggleRow.prepend(boostToggle)
      boostToggle.onchange=()=>run(async()=>{
        const nextVal=boostToggle.checked
        await exchange({op:'boost',owner:saved.owner,boardingBoost:nextVal})
        persist({...saved,boardingBoost:nextVal})
        error.textContent=nextVal?tr('Автоуведомления включены','Automatic alerts enabled'):tr('Автоуведомления отключены','Automatic alerts turned off')
        error.className='agentFeedback ok'
      })
      const topActs=element(box,'div','','agentActionRow')
      button(topActs,tr('Передать изменения','Send changes'),()=>run(async()=>{
        const state=await pushStreamUpdate(row,catalog,rows)
        if(state==='same')error.textContent=tr('У клиента уже актуальные данные','The client already has the latest data')
        else if(state==='sent')error.textContent=tr('Данные переданы клиенту','Data sent to the client')
        else if(state==='sent_partial')error.textContent=tr('Изменения переданы, но расписание другого участка изменилось — перевыпустите ссылку.',"Changes sent, but another leg's schedule changed — reissue the link.")
        else if(state==='mismatch')throw Error(tr('Расписание или маршрут изменились — данные не отправлены. Перевыпустите ссылку.','The schedule or route has changed — data was not sent. Reissue the link.'))
        else if(state==='missing')throw Error(tr('Участок недоступен. Проверьте маршрут.','This leg is unavailable. Check the route.'))
        else throw Error(tr('Не удалось подтвердить передачу. Обновите рейс и повторите.','Could not confirm that the data was sent. Update the flight and try again.'))
        error.className='agentFeedback ok'
      }),dirty&&!binding?.targetMismatch?'agentPrimaryBtn':'quiet')
      button(topActs,tr('+ Ещё одна ссылка','+ Another link'),()=>run(async()=>{
        const token=secret()
        const result=await exchange({op:'add',owner:saved.owner,token})
        persist({...saved,...result,links:[...saved.links,token]})
      }),'quiet')
      for(const [i,token] of saved.links.entries()){
        const linkCard=element(box,'div','','agentLinkCard')
        const linkHead=element(linkCard,'div','','agentLinkHead')
        element(linkHead,'strong',tr('Ссылка № ','Link no. ')+(i+1)+' · …'+token.slice(-5))
        const publicBase=publicAppOrigin()
        const url=publicBase+'/track#'+token
        const linkBtn=element(linkCard,'button',url,'clientCopyLink')
        linkBtn.type='button'
        linkBtn.onclick=async()=>{try{await navigator.clipboard.writeText(url);error.textContent=tr('Ссылка скопирована','Link copied');error.className='agentFeedback ok'}catch{prompt(tr('Скопируйте ссылку','Copy the link'),url)}}
        const line=element(linkCard,'div','','actions')
        button(line,tr('Копировать','Copy'),async()=>{try{await navigator.clipboard.writeText(url);error.textContent=tr('Ссылка скопирована','Link copied');error.className='agentFeedback ok'}catch{prompt(tr('Скопируйте ссылку','Copy the link'),url)}},'quiet miniBtn')
        if(canNativeShare())button(line,tr('Поделиться','Share'),()=>{iosShare({title:'SkyObs',url})},'quiet miniBtn')
        button(line,tr('Отозвать','Revoke'),()=>run(async()=>{
          if(!confirm(tr('Закрыть доступ по этой ссылке?','Close access through this link?')))return
          await exchange({op:'revoke',owner:saved.owner,token})
          const links=saved.links.filter(t=>t!==token)
          if(links.length)persist({...saved,links})
          else{clearStreamPublishQueues(targetKey);localStorage.removeItem(targetKey);notifyStreamsChanged()}
        }),'quiet danger miniBtn')
        editLink(linkCard,saved.owner,token,run,linkHead)
      }
    }
  }
  render();modal.showModal()
}
function editLink(box,owner,token,run,badgeHost=null){
  const meta=element(box,'details','','agentFold inner')
  const load=()=>{
    meta.replaceChildren()
    const title=element(meta,'summary',tr('Сообщение и контакт','Message and contact'))
    exchange({op:'inspect',owner,token}).then(data=>{
      title.textContent=tr('Сообщение и контакт','Message and contact')+(data.message||data.contact?tr(' · заполнено',' · filled in'):'')
      if(badgeHost){
        const old=badgeHost.querySelector('.opensPill');if(old)old.remove()
        const oldSub=badgeHost.querySelector('.subPill');if(oldSub)oldSub.remove()
        if(typeof data.subscribed==='boolean'){
          element(badgeHost,'span',data.subscribed?tr('Подписан','Subscribed'):tr('Не подписан','Not subscribed'),'agentPill subPill '+(data.subscribed?'ok':'muted'))
        }
        element(badgeHost,'span',tr('Открытий: ','Opens: ')+data.opens,'agentPill opensPill')
      }else{
        title.textContent+=tr(' · открытий ',' · opens ')+data.opens
      }
      const message=element(meta,'textarea');message.placeholder=tr('Сообщение для этой ссылки','Message for this link');message.maxLength=480;message.value=data.message||''
      const contact=element(meta,'input');contact.placeholder=tr('https://t.me/… или https://wa.me/…','https://t.me/… or https://wa.me/…');contact.value=data.contact||''
      element(meta,'small',tr('Для удаления очистите поле и сохраните.','To remove it, clear the field and save.'))
      button(meta,tr('Сохранить','Save'),()=>run(()=>exchange({op:'edit',owner,token,message:message.value,contact:contact.value})),'quiet miniBtn')
    }).catch(()=>{
      title.textContent=tr('Сообщение и контакт · нет связи','Message and contact · no connection')
      element(meta,'small',tr('Не удалось загрузить данные ссылки. Проверьте соединение.','Could not load the link details. Check your connection.'))
      button(meta,tr('Повторить','Retry'),load,'quiet miniBtn')
    })
  }
  load()
}
export function dashboard(rows,catalog){
  const dialog=element(document.body,'dialog','','clientDialog')
  dialog.onclose=()=>dialog.remove()
  const render=()=>{
    dialog.replaceChildren()
    const head=element(dialog,'div','','clientHead')
    element(head,'h3',tr('Мои ссылки','My links'));button(head,'×',()=>dialog.close())
    const keys=Object.keys(localStorage).filter(k=>k.startsWith('skyobs-stream-1/'))
    let count=0,totalLinks=0
    const cards=[]
    for(const key of keys){
      let saved,card
      try{saved=JSON.parse(localStorage.getItem(key));card=JSON.parse(saved.previous)}catch{continue}
      if(saved.expires<=Date.now())continue
      count++
      totalLinks+=saved.links.length
      cards.push({key,saved,card})
    }
    if(count){
      const sumBar=element(dialog,'div','','agentMetaBar')
      element(sumBar,'span',tr('Маршрутов: ','Routes: ')+count,'agentPill')
      element(sumBar,'span',tr('Активных ссылок: ','Active links: ')+totalLinks,'agentPill muted')
    }
    for(const {key,saved,card} of cards){
      const fold=element(dialog,'details','','agentFold routeCard')
      fold.open=count<=2
      const routeTitle=[card,...(card.legs||[])].map(l=>l.number).join(' → ')
      const isStale=!card.updated||Date.now()-card.updated>1800000
      element(fold,'summary',routeTitle+' · '+saved.links.length+tr(' ссыл.',' link(s)')+(isStale?tr(' · проверить данные',' · check the data'):''))
      const box=element(fold,'section','','agentControls')
      const meta=element(box,'div','','agentMetaBar')
      element(meta,'span',tr('Опубликовано ','Published ')+label(saved.published),'agentPill muted')
      element(meta,'span',tr('до ','until ')+label(saved.expires),'agentPill muted')
      if(isStale)element(meta,'span',tr('Проверьте актуальность данных','Check that the data is current'),'agentPill warn')
      const row=findRowForStream(rows,key,saved)
      if(row)button(box,tr('Управление рейсом','Manage flight'),()=>{dialog.close();agentDialog(row,catalog,rows)},'agentPrimaryBtn miniBtn')
      const run=async fn=>{try{await fn();render()}catch(e){element(box,'p',e.message,'agentFeedback error')}}
      for(const [i,token] of saved.links.entries()){
        const group=element(box,'div','','agentLinkCard')
        const lh=element(group,'div','','agentLinkHead')
        element(lh,'strong',tr('Ссылка № ','Link no. ')+(i+1)+' · …'+token.slice(-5))
        const acts=element(group,'div','','actions')
        const publicBase=publicAppOrigin()
        button(acts,tr('Копировать','Copy'),()=>navigator.clipboard.writeText(publicBase+'/track#'+token).catch(()=>prompt(tr('Ссылка','Link'),publicBase+'/track#'+token)),'quiet miniBtn')
        if(canNativeShare())button(acts,tr('Поделиться','Share'),()=>{iosShare({title:'SkyObs',url:publicBase+'/track#'+token})},'quiet miniBtn')
        button(acts,tr('Отозвать','Revoke'),()=>run(async()=>{
          if(!confirm(tr('Отозвать доступ?','Revoke access?')))return
          await exchange({op:'revoke',owner:saved.owner,token})
          const latest=loadStream(card)
          if(latest?.owner!==saved.owner)return
          const links=latest.links.filter(t=>t!==token)
          if(links.length)localStorage.setItem(key,JSON.stringify({...latest,links}))
          else localStorage.removeItem(key)
          notifyStreamsChanged()
        }),'quiet danger miniBtn')
        editLink(group,saved.owner,token,run,lh)
      }
    }
    if(!count)element(dialog,'p',tr('Здесь появятся ссылки, созданные в этом браузере. Откройте рейс и выберите «Отслеживание для клиента».','Links created in this browser will appear here. Open a flight and choose “Client tracking”.'))
    const lost=element(dialog,'details','','agentFold')
    element(lost,'summary',tr('Отозвать старую ссылку','Revoke an old link'))
    const lostBox=element(lost,'section','','agentControls')
    element(lostBox,'small',tr('Для ссылок, созданных на другом устройстве или до переустановки. Вставьте ссылку из переписки с клиентом.','For links created on another device or before a reinstall. Paste the link from your chat with the client.'))
    const lostBase=publicAppOrigin()
    const address=element(lostBox,'input');address.placeholder=lostBase+'/track#…';address.autocomplete='off'
    address.setAttribute('aria-label',tr('Ссылка клиента','Client link'))
    const code=element(lostBox,'input');code.type='password';code.autocomplete='off';code.placeholder=tr('Личный код агента (скрытый ввод)','Personal agent code (hidden input)')
    const result=element(lostBox,'p','','agentFeedback')
    result.setAttribute('role','status')
    const act=button(lostBox,tr('Отозвать','Revoke'),async()=>{
      const token=linkToken(address.value)
      const say=(text,kind)=>{result.textContent=text;result.className='agentFeedback '+kind}
      if(!token)return say(tr('Вставьте ссылку целиком, вместе с частью после #.','Paste the whole link, including the part after #.'),'error')
      if(!code.value.trim())return say(tr('Введите код агента.','Enter the agent code.'),'error')
      act.disabled=true
      try{
        await exchange({op:'revoke',token,code:await codeProof(code.value)})
        code.value='';address.value=''
        for(const {key,saved} of cards.filter(c=>c.saved.links.includes(token))){
          const links=saved.links.filter(t=>t!==token)
          if(links.length)localStorage.setItem(key,JSON.stringify({...saved,links}));else localStorage.removeItem(key)
          notifyStreamsChanged()
        }
        say(tr('Доступ по ссылке закрыт.','The link no longer works.'),'ok')
      }catch(e){say(e.message,'error')}
      finally{act.disabled=false}
    },'quiet danger miniBtn')
  }
  render();dialog.showModal()
}
let clientFavt={loaded:false,fetchedAt:0,byAirport:{}},clientFavtCache=null,clientFavtFetchedAt=0,clientFavtPending=null
function loadClientFavt(){
  if(clientFavtCache&&Date.now()-clientFavtFetchedAt<300000)return Promise.resolve(clientFavtCache)
  if(clientFavtPending)return clientFavtPending
  clientFavtPending=fetch('/api/v1/favt',{cache:'no-store',signal:AbortSignal.timeout(8000)})
    .then(r=>r.ok?r.json():null)
    .then(d=>{
      clientFavtFetchedAt=Date.now()
      if(d?.ok)clientFavt={loaded:true,fetchedAt:d.fetchedAt||clientFavtFetchedAt,byAirport:d.byAirport||{}}
      else clientFavt={...clientFavt,loaded:true}
      return clientFavtCache=clientFavt.byAirport
    })
    .catch(()=>{
      clientFavtFetchedAt=Date.now()
      clientFavt={...clientFavt,loaded:true}
      return clientFavtCache=clientFavt.byAirport
    })
    .finally(()=>{clientFavtPending=null})
  return clientFavtPending
}
function openClientAirportInfo(code,catalog,lang,favtByAirport={}){
  const en=lang!=='ru'
  const show=notice=>openRichAirportDialog({code,catalog,en,lang,favtNotice:notice||null})
  if(favtByAirport?.[code])show(favtByAirport[code])
  else if(isRuAirportCode(code)&&!clientFavtCache){
    loadClientFavt().then(map=>show(map?.[code]||null))
  }else show(clientFavtCache?.[code]||null)
}
export function viewerFreshnessSignature(card,now=Date.now()){
  if(!card)return ''
  const legs=[card,...(card.legs||[])]
  return legs.map(l=>{
    const dataStale=Boolean(l.updated>0&&now-l.updated>1800000)
    const sigAge=l.signal?Math.max(0,Math.floor((now-l.signal)/60000)):-1
    const sigStale=Boolean(l.signal&&now-l.signal>300000)
    const origWxBucket=l.originWeatherAt?(now-l.originWeatherAt>10800000?2:now-l.originWeatherAt>=3600000?1:0):-1
    const destWxBucket=l.destinationWeatherAt?(now-l.destinationWeatherAt>10800000?2:now-l.destinationWeatherAt>=3600000?1:0):-1
    const activeMinute=l.arrActual?-1:Math.floor(now/60000)
    return `${dataStale?1:0}:${sigAge}:${sigStale?1:0}:${origWxBucket}:${destWxBucket}:${activeMinute}`
  }).join('|')
}

export function nextViewerStalenessDelayMs(card,now=Date.now()){
  if(!card)return null
  const legs=[card,...(card.legs||[])]
  let soonest=null
  const consider=ts=>{if(ts>now&&(soonest===null||ts<soonest))soonest=ts}
  for(const l of legs){
    if(l.updated>0)consider(l.updated+1800001)
    if(l.signal>0)consider(l.signal+300001)
    if(l.originWeatherAt>0)consider(l.originWeatherAt+3600001)
    if(l.destinationWeatherAt>0)consider(l.destinationWeatherAt+3600001)
  }
  return soonest===null?null:Math.max(50,Math.min(2147483600,soonest-now))
}

export function startViewer(target){
  const token=location.hash.slice(1)
  const airportMatch=/^airport=([A-Za-z]{3})$/.exec(token)
  // Ephemeral in-memory nonce per page load for exact open-count deduplication (never persisted).
  const pageOpenId=Array.from(crypto.getRandomValues(new Uint8Array(8)),n=>n.toString(16).padStart(2,'0')).join('')
  let last,busy=false,expiration=null,stalenessTimer=null,pollInterval=null,terminal=false,opened=false,lang=detectInitialTrackLang(),zone='departure',stale=false,favtByAirport={},lastFreshSig=''
  try{zone=localStorage.getItem('skyobs-zone')||zone}catch{}
  const t=(ru,eng)=>tr(ru,eng,lang)
  const catalog=fetch('/catalog.json').then(r=>r.json()).catch(()=>({airports:{},lines:[]}))
  if(airportMatch){
    const code=airportMatch[1].toUpperCase()
    if(isRuAirportCode(code))loadClientFavt().then(m=>{favtByAirport=m||{}})
    catalog.then(async data=>{
      const en=lang!=='ru'
      const p=data?.airports?.[code]
      if(!p){target.textContent=t('Аэропорт не найден.','Airport not found.');return}
      const ru=data?.ru?.[code]
      const city=cityLabel(data,code,lang)||code
      const name=en?(p[1]||''):(ru?.[1]||p[1]||'')
      target.replaceChildren()
      const card=element(target,'section','','clientCard')
      const head=element(card,'div','','clientHead')
      element(head,'small',t('КАРТОЧКА АЭРОПОРТА','AIRPORT INFO'))
      element(head,'strong',code+' / '+(p[5]||'—'))
      element(card,'h2',city+' ('+code+')')
      if(name&&name!==city)element(card,'p',name)
      const tip=formatCountryTip(code,p[6],trackLocale(lang))
      if(tip)element(card,'p',tip)
      const acts=element(card,'div','','actions')
      button(acts,t('Открыть карточку и погоду','Open full airport card'),()=>openClientAirportInfo(code,data,lang,favtByAirport),'')
      const back=element(acts,'a',t('Открыть SkyObs ↗','Open SkyObs ↗'))
      back.href='/';back.className='quiet';back.style.cssText='display:inline-flex;align-items:center;padding:8px 14px;border-radius:999px;text-decoration:none;font-size:13px'
      if(isRuAirportCode(code))favtByAirport=await loadClientFavt()
      openClientAirportInfo(code,data,lang,favtByAirport)
    })
    return
  }
  let themeRow=null
  const themeBar=()=>{const next=globalThis.skyobsTheme?.picker(lang!=='ru',t);if(!next)return;themeRow?.remove();target.before(next);themeRow=next}
  themeBar()
  const onVisibility=()=>{
    if(terminal)return
    if(!document.hidden&&last?.card){
      const freshSig=viewerFreshnessSignature(last.card,Date.now())
      if(freshSig!==lastFreshSig)render()
      else scheduleFreshnessTick()
    }
    refresh()
  }
  const stopPolling=()=>{
    terminal=true
    if(pollInterval!=null){clearInterval(pollInterval);pollInterval=null}
    clearTimeout(expiration);expiration=null
    clearTimeout(stalenessTimer);stalenessTimer=null
    document.removeEventListener?.('visibilitychange',onVisibility)
  }
  const clear=(isTerminal=true)=>{
    clearTimeout(expiration);clearTimeout(stalenessTimer)
    last=null;stale=false;lastFreshSig=''
    if(isTerminal)stopPolling()
    target.textContent=t('Доступ завершён или ссылка недействительна.','Access expired or revoked')
  }
  const scheduleFreshnessTick=()=>{
    clearTimeout(stalenessTimer)
    if(terminal||!last?.card)return
    const delay=nextViewerStalenessDelayMs(last.card,Date.now())
    if(delay!==null){
      stalenessTimer=setTimeout(()=>{
        if(terminal||!last?.card||document.hidden)return
        const sig=viewerFreshnessSignature(last.card,Date.now())
        if(sig!==lastFreshSig)render()
      },delay)
    }
  }
  async function render(){
    const data=await catalog
    if(!last||Date.now()>=last.expires)return clear()
    lastFreshSig=viewerFreshnessSignature(last.card,Date.now())
    scheduleFreshnessTick()
    const en=lang!=='ru',loc=trackLocale(lang)
    document.documentElement.lang=lang
    themeBar()
    target.replaceChildren()
    if(stale)element(target,'div',t('Нет связи · показаны последние сохранённые данные. Повторим автоматически.','Connection lost · showing last received data. Retrying automatically.'),'clientNote staleNotice')
    const tools=element(target,'div','','clientHead')
    const langSel=element(tools,'select','','trackLangSelect')
    langSel.ariaLabel=t('Язык интерфейса','App language')
    for(const [code,name] of TRACK_LANG_OPTIONS)langSel.append(new Option(name,code,false,code===lang))
    langSel.onchange=()=>{
      lang=setWebLang(langSel.value)
      try{localStorage.setItem('skyobs-language',lang==='ru'?'ru':'en')}catch{}
      applyWebLang(document,lang)
      render()
    }
    const select=element(tools,'select')
    for(const [k,name] of [['departure',t('Время вылета','Departure zone')],['local',t('Местное время','Airport time')],['device',t('Время устройства','Device time')]])select.append(new Option(name,k,false,k===zone))
    select.onchange=()=>{zone=select.value;try{localStorage.setItem('skyobs-zone',zone)}catch{}render()}
    if(last.contact){const a=element(tools,'a',t('Связаться','Contact'));a.href=last.contact;a.rel='noreferrer';a.target='_blank'}
    if(last.message){
      const note=element(target,'aside','','clientNote')
      element(note,'small',(last.signature||'SkyObs')+' · '+new Date(last.edited).toLocaleString(loc))
      element(note,'div',last.message)
    }
    const legs=[last.card,...(last.card.legs||[])]
    legs.forEach((leg,i)=>{
      if(i){
        const prev=legs[i-1],delta=(leg.depActual||leg.depEstimate||leg.departure)-(prev.arrActual||prev.arrEstimate||prev.arrival)
        const cross=leg.from!==prev.to
        const cancelled=[prev,leg].some(l=>/отмен|изменён маршрут|cancel|divert/i.test(l.status||''))
        const title=cancelled?t('Проверьте маршрут','Check itinerary'):delta<=0?t('Риск опоздания','Connection at risk'):cross?t('Смена аэропорта','Change airports'):t('Пересадка','Connection')
        const gap=(delta<0?'−':'')+connectionDuration(Math.abs(delta),lang)
        element(target,'div',title+' · '+prev.to+(cross?' → '+leg.from:'')+(cancelled?'':' · '+gap),cross||delta<=0||cancelled?'gateNotice':'clientNote')
      }
      showTracking(target,leg,data,last.signature,false,{en,lang,zone,history:(last.card.history||[]).filter(e=>e.i===i),favt:clientFavt,onAirport:code=>openClientAirportInfo(code,data,lang,favtByAirport)})
    })
    if(Date.now()-clientFavtFetchedAt>=300000&&legs.some(l=>isRuAirportCode(l.from)||isRuAirportCode(l.to))){
      loadClientFavt().then(map=>{favtByAirport=map||{};if(last)render()})
    }
    if(last.telegram||last.whatsapp){
      const subWrap=element(target,'div','','tgSubscribe')
      const bindChannel=(channel,btnLabel,openLabel)=>{
        button(subWrap,btnLabel,async()=>{
          try{
            const {url,command}=await exchange({op:'subscribe',token,lang,channel})
            subWrap.replaceChildren()
            const open=element(subWrap,'a',openLabel)
            open.href=url;open.target='_blank';open.rel='noreferrer'
            if(command){
              element(subWrap,'small',t('Нажмите ссылку выше или скопируйте команду и отправьте её боту (действует 5 мин):','Click the link above or copy the command and send it to the bot (valid 5 min):'))
              const code=element(subWrap,'code',command,'tgCommand')
              button(subWrap,t('Копировать команду','Copy command'),async()=>{
                try{await navigator.clipboard.writeText(command);code.classList.add('copied')}catch{prompt(t('Команда для бота','Bot command'),command)}
              })
            }
          }catch{refresh()}
        })
      }
      if(last.telegram)bindChannel('telegram',t('Включить уведомления Telegram','Enable Telegram alerts'),t('Открыть бота Telegram ↗','Open Telegram bot ↗'))
      if(last.whatsapp)bindChannel('whatsapp',t('Включить уведомления WhatsApp','Enable WhatsApp alerts'),t('Открыть WhatsApp ↗','Open WhatsApp ↗'))
    }
    const tgApp=globalThis.Telegram?.WebApp
    if(typeof tgApp?.addToHomeScreen==='function'){
      const homeBtn=button(target,t('Добавить на экран','Add to Home Screen'),()=>{try{tgApp.addToHomeScreen()}catch{}},'quiet miniBtn')
      try{tgApp.checkHomeScreenStatus?.(status=>{if(status==='added'||status==='unsupported')homeBtn.remove()})}catch{}
    }
    element(target,'small',t('Доступ до ','Available until ')+new Date(last.expires).toLocaleString(loc)+t(' · время устройства',' · device time'))
  }
  async function refresh(){
    if(terminal||document.hidden||busy)return
    if(!/^[a-f0-9]{64}$/.test(token))return clear(true)
    busy=true
    try{
      const wantOpen=!opened
      const reply=await exchange({op:'read',token,revision:last?.revision,edited:last?.edited,open:wantOpen,...(wantOpen?{openId:pageOpenId}:{})})
      opened=true
      const recovered=stale;stale=false
      if(!reply.same)last=reply
      if(!last||Date.now()>=last.expires)return clear(true)
      clearTimeout(expiration)
      expiration=setTimeout(()=>{if(last&&Date.now()>=last.expires)clear(true)},Math.min(2147483600,last.expires-Date.now()))
      const freshSig=viewerFreshnessSignature(last.card,Date.now())
      if(recovered||!reply.same||freshSig!==lastFreshSig)await render()
    }catch(e){
      if(e.status===410||(last&&Date.now()>=last.expires)){
        clear(true)
      }else if(!last){
        clear(false)
        target.textContent=t('Не удалось получить обновление. Повторим автоматически.','Connection lost. Retrying…')
      }else{
        stale=true
        await render()
      }
    }finally{busy=false}
  }
  window.addEventListener('hashchange',()=>location.reload())
  if(!/^[a-f0-9]{64}$/.test(token)){clear(true);return}
  document.addEventListener('visibilitychange',onVisibility)
  pollInterval=setInterval(refresh,45000)
  refresh()
}