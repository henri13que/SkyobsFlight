import {cityLabel,intlLocale,tr,getWebLang,resolveLang} from './i18n.mjs'
import {STORAGE_KEYS,writeLocalItem} from './storage-io.mjs'
import {flightStage,hasConfirmedAirborneRadar,hasConfirmedDeparture,hasConfirmedLanding,hasDivertedFlightCompleted} from './normalize.mjs'
const formats=new Map()
export function wall(t,z){
  if(!formats.has(z)) formats.set(z,new Intl.DateTimeFormat('sv-SE',{timeZone:z,year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',hourCycle:'h23'}))
  const p=Object.fromEntries(formats.get(z).formatToParts(t).map(i=>[i.type,i.value]))
  return p.year+'-'+p.month+'-'+p.day+'T'+p.hour+':'+p.minute
}
export function instant(input,z){
  const ref=Date.parse(input+'Z')
  if(!Number.isFinite(ref))throw Error('Введите дату и время.')
  const options=new Set()
  for(const offset of [-36,0,36]){
    const at=ref+offset*3600000
    const t=ref+at-Date.parse(wall(at,z)+'Z')
    if(wall(t,z)===input)options.add(t)
  }
  if(options.size!==1)throw Error('При переводе часов это время неоднозначно или пропущено. Выберите UTC и введите оба времени в UTC.')
  return [...options][0]
}
export function km(a,b){
  const r=Math.PI/180
  const h=Math.sin((a[3]-b[3])*r/2)**2+Math.cos(a[3]*r)*Math.cos(b[3]*r)*Math.sin((a[4]-b[4])*r/2)**2
  return Math.round(12742*Math.asin(Math.sqrt(Math.min(1,h))))
}
export function duration(ms,english=false){
  const m=Math.ceil(Math.abs(ms)/60000)
  if(english)return [m>=1440?Math.floor(m/1440)+'d':'',m>=60?Math.floor(m/60)%24+'h':'',m%60||!m?m%60+'m':''].filter(Boolean).join(' ')
  return [m>=1440?Math.floor(m/1440)+' д':'',m>=60?Math.floor(m/60)%24+' ч':'',m%60||!m?m%60+' мин':''].filter(Boolean).join(' ')
}
const tzNamesRu={
  'Europe/London':'Гринвич','Europe/Dublin':'Гринвич','Atlantic/Reykjavik':'Гринвич','GMT':'Гринвич',
  'UTC':'Всемирное (UTC)','Etc/UTC':'Всемирное (UTC)','Europe/Lisbon':'Западноевропейское',
  'Europe/Moscow':'Московское время','Europe/Istanbul':'Турецкое время','Europe/Minsk':'Минское время',
  'Europe/Kyiv':'Восточноевропейское','Europe/Kiev':'Восточноевропейское','Europe/Athens':'Восточноевропейское',
  'Europe/Helsinki':'Восточноевропейское','Europe/Bucharest':'Восточноевропейское','Europe/Sofia':'Восточноевропейское',
  'Europe/Riga':'Восточноевропейское','Europe/Tallinn':'Восточноевропейское','Europe/Vilnius':'Восточноевропейское','Asia/Nicosia':'Восточноевропейское',
  'Asia/Dubai':'Персидский залив','Asia/Muscat':'Персидский залив','Asia/Doha':'Аравийское время','Asia/Riyadh':'Аравийское время',
  'Asia/Bahrain':'Аравийское время','Asia/Kuwait':'Аравийское время','Asia/Jerusalem':'Израильское время',
  'Asia/Tokyo':'Японское время','Asia/Seoul':'Корейское время','Asia/Singapore':'Сингапурское время',
  'Asia/Hong_Kong':'Гонконгское время','Asia/Shanghai':'Китайское время','Asia/Taipei':'Тайбэйское время',
  'Asia/Bangkok':'Индокитайское время','Asia/Ho_Chi_Minh':'Индокитайское время','Asia/Kolkata':'Индийское время','Asia/Calcutta':'Индийское время',
  'Asia/Tashkent':'Узбекистанское время','Asia/Almaty':'Казахстанское время','Asia/Baku':'Азербайджанское время','Asia/Yerevan':'Армянское время','Asia/Tbilisi':'Грузинское время',
  'America/New_York':'Восточное время США','America/Toronto':'Восточное время','America/Montreal':'Восточное время','America/Detroit':'Восточное время США',
  'America/Chicago':'Центральное время США','America/Dallas':'Центральное время США','America/Denver':'Горное время США','America/Phoenix':'Аризонское время',
  'America/Los_Angeles':'Тихоокеанское время','America/Vancouver':'Тихоокеанское время','America/Anchorage':'Аляскинское время',
  'Pacific/Honolulu':'Гавайское время','Pacific/Fiji':'Время Фиджи','Pacific/Kiritimati':'Острова Лайн',
  'Pacific/Auckland':'Новозеландское время','Pacific/Tahiti':'Время Таити','Pacific/Guam':'Чаморро (Гуам)',
  'Australia/Sydney':'Восточная Австралия','Australia/Melbourne':'Восточная Австралия','Australia/Brisbane':'Восточная Австралия','Australia/Perth':'Западная Австралия',
  'America/Sao_Paulo':'Бразильское время','America/Argentina/Buenos_Aires':'Аргентинское время','America/Mexico_City':'Центральное Мексики',
}
const cetZones=new Set(['Europe/Paris','Europe/Berlin','Europe/Madrid','Europe/Rome','Europe/Amsterdam','Europe/Brussels','Europe/Vienna','Europe/Zurich','Europe/Prague','Europe/Warsaw','Europe/Budapest','Europe/Belgrade','Europe/Zagreb','Europe/Ljubljana','Europe/Podgorica','Europe/Sarajevo','Europe/Skopje','Europe/Tirane','Europe/Stockholm','Europe/Oslo','Europe/Copenhagen','Europe/Malta','Europe/Luxembourg','Europe/Monaco'])
export function friendlyTimeZone(zoneId,at=Date.now(),english=false){
  if(!zoneId)return ''
  const clean=String(zoneId).trim()
  let offset=''
  try{
    const parts=new Intl.DateTimeFormat('en-US',{timeZone:clean,timeZoneName:'shortOffset'}).formatToParts(at)
    offset=parts.find(p=>p.type==='timeZoneName')?.value||''
    if(offset==='GMT')offset='GMT+0'
  }catch{}
  let label=''
  if(english&&english!=='ru'){
    try{
      const parts=new Intl.DateTimeFormat(typeof english==='string'?intlLocale(english):'en-US',{timeZone:clean,timeZoneName:'longGeneric'}).formatToParts(at)
      label=parts.find(p=>p.type==='timeZoneName')?.value||''
    }catch{}
  }else{
    label=tzNamesRu[clean]||(cetZones.has(clean)?'Центральноевропейское':'')
    if(!label){
      try{
        const parts=new Intl.DateTimeFormat('ru-RU',{timeZone:clean,timeZoneName:'longGeneric'}).formatToParts(at)
        const cand=parts.find(p=>p.type==='timeZoneName')?.value||''
        if(cand&&!cand.includes('/'))label=cand
      }catch{}
    }
  }
  if(!label)label=clean.split('/').pop().replaceAll('_',' ')
  return offset?label+' · '+offset:label
}
const transferTexts={
  'ru': ["Минимальное время пересадки", "Недостаточно времени на пересадку", "Смена аэропорта", "Смена терминала", "международная пересадка", "внутренняя пересадка", "Оценка SkyObs", "Риск пропустить пересадку", "мин"],
  'en': ["Minimum connection time", "Short connection", "Airport change", "Terminal change", "international connection", "domestic connection", "SkyObs estimate", "Risk of missing the connection", "min"],
  'hr': ["Minimalno vrijeme presjedanja", "Premalo vremena za presjedanje", "Promjena zračne luke", "Promjena terminala", "međunarodno presjedanje", "domaće presjedanje", "Procjena SkyObsa", "Rizik od propuštanja leta", "min"],
  'bs': ["Minimalno vrijeme presjedanja", "Premalo vremena za presjedanje", "Promjena aerodroma", "Promjena terminala", "međunarodno presjedanje", "domaće presjedanje", "Procjena SkyObsa", "Rizik od propuštanja leta", "min"],
  'sr-Latn': ["Minimalno vreme presedanja", "Premalo vremena za presedanje", "Promena aerodroma", "Promena terminala", "međunarodno presedanje", "domaće presedanje", "Procena SkyObs-a", "Rizik od propuštanja leta", "min"],
  'sr': ["Минимално време преседања", "Премало времена за преседање", "Промена аеродрома", "Промена терминала", "међународно преседање", "домаће преседање", "Процена SkyObs-а", "Ризик од пропуштања лета", "мин"],
  'cnr-Cyrl': ["Минимално вријеме пресједања", "Премало времена за пресједање", "Промјена аеродрома", "Промјена терминала", "међународно пресједање", "домаће пресједање", "Процјена SkyObs-а", "Ризик од пропуштања лета", "мин"],
  'de': ["Mindestumsteigezeit", "Zu wenig Zeit zum Umsteigen", "Flughafenwechsel", "Terminalwechsel", "internationaler Anschluss", "Inlandsanschluss", "SkyObs-Schätzung", "Anschluss gefährdet", "Min."],
  'es': ["Tiempo mínimo de conexión", "Tiempo insuficiente para la conexión", "Cambio de aeropuerto", "Cambio de terminal", "conexión internacional", "conexión nacional", "Estimación de SkyObs", "Riesgo de perder la conexión", "min"],
  'cnr-Latn': ["Minimalno vrijeme presjedanja", "Premalo vremena za presjedanje", "Promjena aerodroma", "Promjena terminala", "međunarodno presjedanje", "domaće presjedanje", "Procjena SkyObsa", "Rizik od propuštanja leta", "min"],
}
const connectionLanguage=lang=>typeof lang==='string'?lang:lang?'en':'ru'
export function connectionLabels(lang){
  const [minimum,short,airport,terminal,international,domestic,source,risk,min]=transferTexts[connectionLanguage(lang)]||transferTexts.en
  return {minimum,short,airport,terminal,international,domestic,source,risk,min}
}
export function connectionDuration(ms,lang){
  const code=connectionLanguage(lang)
  if(code==='ru'||code==='en')return duration(ms,code==='en')
  const mins=Math.ceil(Math.abs(ms)/60000)
  const hour=code==='sr'||code==='cnr-Cyrl'?'ч':code==='de'?'Std.':'h'
  return [mins>=60?Math.floor(mins/60)+' '+hour:'',mins%60||!mins?mins%60+' '+connectionLabels(lang).min:''].filter(Boolean).join(' ')
}
export function estimateMct(a,b,airports={},english=false){
  if(!a||!b)return null
  const words=connectionLabels(english)
  const source=words.source
  if(a.to!==b.from)return{minutes:150,reason:words.airport+' '+a.to+' → '+b.from,source}
  const t1=a.arrivalTerminal?.trim()?.toUpperCase(),t2=b.departureTerminal?.trim()?.toUpperCase()
  if(t1&&t2&&t1!==t2)return{minutes:75,reason:words.terminal+' '+t1+' → '+t2,source}
  const cOrigin=airports[a.from]?.[6],cHub=airports[a.to]?.[6],cDest=airports[b.to]?.[6]
  const intl=(cOrigin&&cHub&&cOrigin!==cHub)||(cDest&&cHub&&cDest!==cHub)||(cOrigin&&cDest&&cOrigin!==cDest)
  return intl?{minutes:60,reason:words.international,source}:{minutes:45,reason:words.domestic,source}
}
export function connection(a,b,airports={},english=false){
  if(!a||!b||a.demo||b.demo||a.timeUnknown||b.timeUnknown||a.arrivalUnknown||[a,b].some(r=>['Отменён','Изменён маршрут'].includes(r.status)))return ''
  if(a.from&&b.from&&a.from===b.from&&a.to===b.to)return ''
  if(a.to&&b.from&&a.to!==b.from){
    const p1=airports?.[a.to],p2=airports?.[b.from]
    if(p1&&p2&&km(p1,p2)>150)return ''
  }
  const words=connectionLabels(english)
  const planned=b.departure-a.arrival
  const delta=(b.dep?.time??b.departure)-(a.arr?.time??a.arrival)
  if(!Number.isFinite(delta)||delta>=86400000)return ''
  if(delta<0)return planned>=0&&planned<86400000?words.risk+' · −'+connectionDuration(delta,english):''
  const mins=Math.floor(delta/60000)
  const mct=estimateMct(a,b,airports,english)
  if(mct&&mins<mct.minutes)return words.short+' · '+connectionDuration(mins*60000,english)+' ('+words.minimum+' ≈ '+mct.minutes+' '+words.min+')'
  return (a.to!==b.from?words.airport+' · '+a.to+' → '+b.from:tr('Пересадка','Connection',connectionLanguage(english))+' · '+a.to)+' · '+connectionDuration(mins*60000,english)
}
export function chains(rows,now,airports={}){
  const sorted=[...rows].sort((a,b)=>(a.dep?.time??a.departure)-(b.dep?.time??b.departure))
  const groups=[]
  for(const row of sorted){
    if(!connection(groups.at(-1)?.at(-1),row,airports))groups.push([])
    groups.at(-1).push(row)
  }
  const ended=g=>g.every(r=>(r.arr?.time??r.arrival)<=now)
  return groups.sort((a,b)=>Number(ended(a))-Number(ended(b)))
}
// Цвета схем берутся из текущей темы (переменные --map-* в style.css). Запасные значения нужны только без CSS.
export function mapColors(){
  const css=typeof document!=='undefined'&&typeof getComputedStyle==='function'?getComputedStyle(document.documentElement):null
  const pick=(name,fallback)=>css?.getPropertyValue('--map-'+name)?.trim()||fallback
  return {
    bg:pick('bg','#DCE8F4'),landFill:pick('land-fill','#EEF2F6'),land:pick('land','#6B849E'),border:pick('border','#B5C4D4'),
    route:pick('route','#0B3D91'),from:pick('from','#1E3A5F'),to:pick('to','#9B1B30'),
    plane:pick('plane','#0B1F3B'),stale:pick('stale','#A64B00'),halo:pick('halo','#FFFFFF'),label:pick('label','rgba(255,255,255,.95)'),near:pick('near','rgba(166,75,0,.14)')
  }
}
const countryFlag=code=>{
  const c=String(code||'').trim().toUpperCase()
  return /^[A-Z]{2}$/.test(c)?String.fromCodePoint(0x1F1E6+c.charCodeAt(0)-65,0x1F1E6+c.charCodeAt(1)-65):''
}
function drawTu204(ctx,colors,stale=false){
  const outline=colors.halo
  const fill=stale?colors.stale:colors.plane
  const wings=[
    [1.8,-6.2],[20.2,3.6],[21.2,5.8],[19.6,6.2],[10.6,2.7],[5.2,2.5],[1.8,3.9],
    [-1.8,3.9],[-5.2,2.5],[-10.6,2.7],[-19.6,6.2],[-21.2,5.8],[-20.2,3.6],[-1.8,-6.2]
  ]
  const tail=[
    [1.1,13.8],[8.6,19.2],[7.9,20.8],[0.9,18.2],
    [-0.9,18.2],[-7.9,20.8],[-8.6,19.2],[-1.1,13.8]
  ]
  const fuselage=[
    [0,-23.0],[1.3,-20.8],[1.9,-16.8],[1.9,10.0],[1.45,16.0],[0.55,21.2],[0,22.8],
    [-0.55,21.2],[-1.45,16.0],[-1.9,10.0],[-1.9,-16.8],[-1.3,-20.8]
  ]
  const engines=[-1,1].map(side=>{
    const x=side*7.8
    return [[x-1.45,-7.8],[x,-8.8],[x+1.45,-7.8],[x+1.5,-1.6],[x-1.5,-1.6]]
  })
  const parts=[wings,tail,...engines,fuselage]
  const trace=pts=>{
    ctx.beginPath()
    pts.forEach(([px,py],i)=>i?ctx.lineTo(px,py):ctx.moveTo(px,py))
    ctx.closePath?.()
  }
  ctx.lineJoin='round';ctx.lineCap='round'
  // Pass 1: crisp outer halo that separates the plane from the map
  ctx.strokeStyle=outline;ctx.lineWidth=4.2
  for(const pts of parts){trace(pts);ctx.stroke()}
  // Pass 2: clean unified white fill on top (no inner borders fusing parts)
  ctx.fillStyle=fill
  for(const pts of parts){trace(pts);ctx.fill()}
  // Subtle vertical tail fin line
  ctx.beginPath();ctx.moveTo(0,13.5);ctx.lineTo(0,21.6)
  ctx.strokeStyle=outline;ctx.lineWidth=0.9;ctx.stroke()
}
/** The airport record with its city in the language of the interface. Few airports have a Russian name. */
export function localPort(catalog,code,english=false){
  const port=catalog?.airports?.[code],city=typeof english==="string"?cityLabel(catalog,code,english):!english&&catalog?.ru?.[code]?.[0]
  if(!port)return undefined
  const out=city?[city,...port.slice(1)]:[...port]
  if(code)Object.defineProperty(out,'iata',{value:String(code).trim().toUpperCase(),enumerable:false,configurable:true})
  return out
}
export function draw(canvas,a,b,lines,point=null,english=false){
  if(canvas._skyobsAnim){cancelAnimationFrame(canvas._skyobsAnim);canvas._skyobsAnim=0}
  const ctx=canvas.getContext('2d'),colors=mapColors()
  canvas.skyobsRedraw=()=>draw(canvas,a,b,lines,point,english)
  const wrap=x=>((x+540)%360)-180
  const mid=a[4]+wrap(b[4]-a[4])/2
  const lat=(a[3]+b[3])/2
  const ratio=Math.max(.23,Math.cos(lat*Math.PI/180))
  const scale=Math.min(25,545/Math.max(.1,point?2*Math.abs(wrap(point[4]-mid))*ratio:0,Math.abs(wrap(a[4]-b[4]))*ratio),119/Math.max(.1,point?2*Math.abs(point[3]-lat):0,Math.abs(a[3]-b[3])))
  const xy=([x,y])=>[330+wrap(x-mid)*scale*ratio,103+(lat-y)*scale]
  const start=xy([a[4],a[3]]),end=xy([b[4],b[3]])
  const intl=Boolean(a[6]&&b[6]&&a[6]!==b[6])
  const coastCount=Math.min(127,lines.length)
  const coasts=lines.slice(0,coastCount),borders=lines.slice(coastCount)

  const paintBase=(pulseT=-1)=>{
    ctx.clearRect(0,0,canvas.width,canvas.height)
    ctx.fillStyle=colors.bg;ctx.fillRect(0,0,canvas.width,canvas.height)
    ctx.setLineDash([])
    // Filled land polygons (closed coastlines) over sea
    ctx.fillStyle=colors.landFill
    for(const line of coasts){
      if(line.length<4)continue
      const firstPt=line[0],lastPt=line[line.length-1]
      const closed=Math.hypot(firstPt[0]-lastPt[0],firstPt[1]-lastPt[1])<2.2
      if(!closed)continue
      ctx.beginPath()
      let prev,jump=false
      for(const pt of line){
        const [x,y]=xy(pt)
        if(!prev)ctx.moveTo(x,y)
        else if(Math.abs(x-prev[0])>180*scale*ratio){jump=true;break}
        else ctx.lineTo(x,y)
        prev=[x,y]
      }
      if(!jump){ctx.closePath();ctx.fill()}
    }
    // Political country borders
    if(borders.length){
      ctx.strokeStyle=colors.border;ctx.lineWidth=1.1
      ctx.beginPath()
      for(const line of borders){
        let prev
        for(const pt of line){
          const [x,y]=xy(pt)
          if(!prev || Math.abs(x-prev[0])>180*scale*ratio)ctx.moveTo(x,y)
          else ctx.lineTo(x,y)
          prev=[x,y]
        }
      }
      ctx.stroke()
    }
    // Coastline strokes
    ctx.strokeStyle=colors.land;ctx.lineWidth=1.6
    ctx.beginPath()
    for(const line of coasts){
      let prev
      for(const pt of line){
        const [x,y]=xy(pt)
        if(!prev || Math.abs(x-prev[0])>180*scale*ratio)ctx.moveTo(x,y)
        else ctx.lineTo(x,y)
        prev=[x,y]
      }
    }
    ctx.stroke()
    if(!point){
      ctx.beginPath();ctx.moveTo(...start);ctx.lineTo(...end);ctx.lineWidth=3.2
      ctx.setLineDash([10,7]);ctx.strokeStyle=colors.route;ctx.stroke();ctx.setLineDash([])
      if(pulseT>=0){
        const ease=0.5-0.5*Math.cos(Math.PI*pulseT)
        const px=start[0]+(end[0]-start[0])*ease,py=start[1]+(end[1]-start[1])*ease
        ctx.save()
        ctx.globalAlpha=0.28;ctx.fillStyle=colors.to;ctx.beginPath();ctx.arc(px,py,11,0,2*Math.PI);ctx.fill()
        ctx.globalAlpha=0.88;ctx.fillStyle=colors.to;ctx.beginPath();ctx.arc(px,py,4.5,0,2*Math.PI);ctx.fill()
        ctx.restore()
      }
    }
    for(const pt of [start,end]){
      ctx.beginPath();ctx.arc(...pt,9,0,2*Math.PI);ctx.fillStyle=pt===start?colors.from:colors.to;ctx.fill()
      ctx.lineWidth=2.5;ctx.strokeStyle=colors.halo;ctx.stroke()
    }
    if(point){
      const [x,y]=xy([point[4],point[3]])
      if(point[7]){
        const rPx=Math.max(24,Math.min(54,scale*1.35))
        ctx.save()
        ctx.beginPath();ctx.arc(x,y,rPx,0,2*Math.PI)
        ctx.fillStyle=colors.near;ctx.fill()
        ctx.setLineDash([6,5]);ctx.strokeStyle=colors.to;ctx.lineWidth=2;ctx.stroke()
        ctx.restore()
      }
      ctx.save();ctx.translate(x,y);ctx.rotate((point[5]??90)*Math.PI/180)
      drawTu204(ctx,colors,Boolean(point[6]))
      ctx.restore()
    }
  }
  paintBase(-1)
  const labelSpecs=[]
  const lang=connectionLanguage(english)
  for(const pt of [start,end]){
    const first=pt===start
    const endpoint=first?a:b
    ctx.font='700 20px "Mulish", "Segoe UI", Arial, sans-serif'
    ctx.textAlign='left'
    ctx.textBaseline='alphabetic'
    const roleLabel=first?tr('Вылет','Departure',lang):tr('Прилёт','Arrival',lang)
    const flag=intl?countryFlag(endpoint[6]):''
    const city=String(endpoint[0]||'')
    const airportName=String(endpoint[1]||'')
    const iata=String(endpoint.iata||'').trim().toUpperCase()
    const lead=(flag?flag+' ':'')+roleLabel+' · '+city
    const text=iata?lead+' ('+iata+')':lead
    const fullText=[lead,airportName&&airportName!==city?airportName:'',iata].filter(Boolean).join(' · ')
    const measured=ctx.measureText(text).width
    const w=Math.min(290,(measured>0?measured:text.length*11)+22)
    const left=Math.max(4,Math.min(656-w,pt[0]-w/2))
    const y=Math.max(4,Math.min(canvas.height-36,pt[1]+(first?-45:14)))
    labelSpecs.push({first,lead,iata,text,fullText,left,y,w})
    if(typeof document==='undefined'||!canvas.parentElement){
      ctx.fillStyle=colors.label;ctx.fillRect(left,y,w,32)
      ctx.strokeStyle=first?colors.from:colors.to;ctx.lineWidth=1.5;ctx.strokeRect(left,y,w,32)
      ctx.fillStyle=first?colors.from:colors.to
      const canvasText=iata?(flag?flag+' ':'')+iata+' · '+roleLabel+' · '+city:text
      if(measured>270)ctx.fillText(canvasText,left+11,y+22,w-22)
      else ctx.fillText(canvasText,left+11,y+22)
    }
  }
  if(typeof document!=='undefined'&&canvas.parentElement){
    let wrapEl=canvas.parentElement
    if(!wrapEl.classList?.contains('routeMapWrap')){
      wrapEl=document.createElement('div')
      wrapEl.className='routeMapWrap'
      canvas.parentElement.insertBefore(wrapEl,canvas)
      wrapEl.append(canvas)
    }
    wrapEl.querySelectorAll('.routeMapLabel').forEach(el=>el.remove())
    wrapEl.querySelectorAll('.routeMapLegend').forEach(el=>el.remove())
    const ch=canvas.height||240
    for(const lbl of labelSpecs){
      const tag=document.createElement('button')
      tag.type='button'
      tag.className='routeMapLabel '+(lbl.first?'is-from':'is-to')
      tag.title=lbl.fullText
      tag.setAttribute('aria-label',lbl.fullText)
      tag.setAttribute('aria-expanded','false')
      const textSpan=document.createElement('span')
      textSpan.className='routeMapLabelText'
      textSpan.textContent=lbl.lead
      tag.append(textSpan)
      if(lbl.iata){
        const codeSpan=document.createElement('span')
        codeSpan.className='routeMapLabelCode'
        codeSpan.textContent=lbl.iata
        tag.append(codeSpan)
      }
      tag.onclick=()=>{
        const expanded=tag.classList.toggle('is-expanded')
        tag.setAttribute('aria-expanded',String(expanded))
        textSpan.textContent=expanded?lbl.fullText:lbl.lead
      }
      tag.style.left=(lbl.left/660*100).toFixed(2)+'%'
      tag.style.top=(lbl.y/ch*100).toFixed(2)+'%'
      wrapEl.append(tag)
    }
    if(labelSpecs.length){
      const legend=document.createElement('div')
      legend.className='routeMapLegend'
      legend.setAttribute('role','group')
      legend.setAttribute('aria-label',tr('Маршрут','Route',lang))
      for(const lbl of labelSpecs){
        const item=document.createElement('span')
        item.className='routeMapLegendItem '+(lbl.first?'is-from':'is-to')
        const dot=document.createElement('span')
        dot.className='routeMapLegendDot'
        dot.setAttribute('aria-hidden','true')
        const txt=document.createElement('span')
        txt.className='routeMapLegendText'
        txt.textContent=lbl.text
        item.append(dot,txt)
        legend.append(item)
      }
      wrapEl.append(legend)
      canvas.setAttribute('aria-label',labelSpecs.map(l=>l.text).join(' → '))
    }
    const reduced=typeof window!=='undefined'&&window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
    if(!point&&!reduced&&typeof requestAnimationFrame==='function'){
      const t0=performance.now()
      const step=now=>{
        if(!canvas.isConnected){canvas._skyobsAnim=0;return}
        paintBase(((now-t0)%3200)/3200)
        canvas._skyobsAnim=requestAnimationFrame(step)
      }
      canvas._skyobsAnim=requestAnimationFrame(step)
    }
  }
}

const mapLabels={
  ru:['Интерактивная карта','Маршрут'],en:['Interactive map','Route'],
  de:['Interaktive Karte','Route'],es:['Mapa interactivo','Ruta'],
  hr:['Interaktivna karta','Ruta'],bs:['Interaktivna karta','Ruta'],
  'sr-Latn':['Interaktivna mapa','Ruta'],'cnr-Latn':['Interaktivna mapa','Ruta'],
  sr:['Интерактивна мапа','Рута'],'cnr-Cyrl':['Интерактивна мапа','Рута'],
}
export function mapText(lang){
  const [title,route]=mapLabels[lang]||mapLabels.en
  return {title,route,departure:tr('Вылет','Departure',lang),arrival:tr('Прилёт','Arrival',lang)}
}
export function interactive(parent,a,b,plane,en=getWebLang()){
  const labels=mapText(resolveLang(en))
  const details=document.createElement('details'),title=document.createElement('summary')
  details.className='osmDetails'
  title.textContent=labels.title
  details.append(title);parent.append(details)
  details.ontoggle=()=>{
    if(!details.open||details.children.length>1)return
    const frame=document.createElement('div')
    frame.className='osmBox';details.append(frame)
    const layer=document.createElement('div')
    layer.className='tileLayer';frame.append(layer)
    const wrap=x=>x-Math.round(x)
    const project=p=>[p[4]/360+.5,.5-Math.asinh(Math.tan(Math.max(-85,Math.min(85,p[3]))*Math.PI/180))/(2*Math.PI)]
    const points=[a,b,plane].filter(Boolean).map(project)
    const xs=points.map(p=>wrap(p[0]-points[0][0])),ys=points.map(p=>p[1])
    let cx,cy,z
    function reset(){
      cx=points[0][0]+(Math.min(...xs)+Math.max(...xs))/2
      cy=(Math.min(...ys)+Math.max(...ys))/2
      z=Math.max(0,Math.min(10,Math.floor(Math.log2(Math.min((frame.clientWidth-55)/Math.max(.001,Math.max(...xs)-Math.min(...xs)),(frame.clientHeight-100)/Math.max(.001,Math.max(...ys)-Math.min(...ys)))/256))))
      paint()
    }
    function paint(){
      const n=2**z,w=frame.clientWidth,h=frame.clientHeight,x=cx*n-w/512,y=cy*n-h/512
      layer.replaceChildren()
      for(let i=Math.floor(x);i<x+w/256;i++)for(let j=Math.max(0,Math.floor(y));j<Math.min(n,y+h/256);j++){
        const img=new Image(256,256);img.alt='';img.referrerPolicy='origin'
        img.src='https://tile.openstreetmap.org/'+z+'/'+((i%n+n)%n)+'/'+j+'.png'
        img.style.left=Math.round(256*(i-x))+'px';img.style.top=Math.round(256*(j-y))+'px';layer.append(img)
      }
      points.forEach(([lon,lat],i)=>{
        const marker=document.createElement('span'),px=w/2+wrap(lon-cx)*n*256,py=h/2+(lat-cy)*n*256
        marker.className='pin pin'+i
        marker.style.left=px+'px';marker.style.top=py+'px'
        if(i===2){marker.textContent=plane[6]?'●':'✈︎';marker.style.rotate=((plane[5]??90)-90)+'deg';if(plane[8])marker.title=String(plane[8])}
        else{
          const tag=document.createElement('b');tag.textContent=(i?labels.arrival:labels.departure)+' · '+(i?b:a)[0]
          tag.style.left=(Math.max(80,Math.min(w-80,px))-px)+'px';marker.append(tag)
        }
        layer.append(marker)
      })
    }
    let drag
    layer.onpointerdown=e=>{layer.setPointerCapture(e.pointerId);drag=[e.clientX,e.clientY]}
    layer.onpointermove=e=>{if(drag)layer.style.transform='translate('+(e.clientX-drag[0])+'px,'+(e.clientY-drag[1])+'px)'}
    layer.onpointerup=layer.onpointercancel=e=>{
      if(!drag)return
      cx-=(e.clientX-drag[0])/(256*2**z);cy=Math.max(0,Math.min(1,cy-(e.clientY-drag[1])/(256*2**z)))
      layer.style.transform='';drag=null;paint()
    }
    for(const [name,d] of [['+',1],['−',-1],[labels.route,0]]){
      const button=document.createElement('button');button.type='button';button.textContent=name
      button.onclick=()=>{if(!d)return reset();z=Math.min(15,Math.max(0,z+d));paint()}
      frame.append(button)
    }
    const credit=document.createElement('a');credit.href='https://www.openstreetmap.org/copyright';credit.textContent='© OpenStreetMap contributors';credit.rel='noreferrer';credit.target='_blank';frame.append(credit)
    reset()
  }
}

export const TRIP_GROUPS_KEY=STORAGE_KEYS.TRIP_GROUPS

export function loadTripGrouping(){
  try{
    const raw=JSON.parse(localStorage.getItem(TRIP_GROUPS_KEY)||'{}')
    const groups=Array.isArray(raw.groups)?raw.groups.filter(g=>g&&typeof g.id==='string'&&Array.isArray(g.flightIds)&&g.flightIds.length>=2).map(g=>({
      id:g.id,title:String(g.title||'').trim().slice(0,60),flightIds:[...new Set(g.flightIds.map(String))]
    })):[]
    const detachedIds=Array.isArray(raw.detachedIds)?[...new Set(raw.detachedIds.map(String))]:[]
    return {groups,detachedIds}
  }catch{return {groups:[],detachedIds:[]}}
}

export function saveTripGrouping(state){
  return writeLocalItem(TRIP_GROUPS_KEY,JSON.stringify({groups:state.groups||[],detachedIds:state.detachedIds||[]})).ok
}

export function createManualTripGroup(state,title,flightIds){
  const clean=[...new Set((flightIds||[]).map(String).filter(Boolean))]
  if(clean.length<2)return state
  const picked=new Set(clean)
  const pruned=(state.groups||[]).map(g=>({...g,flightIds:g.flightIds.filter(id=>!picked.has(id))})).filter(g=>g.flightIds.length>=2)
  const next={id:'tg-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2,6),title:String(title||'').trim().slice(0,60),flightIds:clean}
  return {groups:[...pruned,next],detachedIds:(state.detachedIds||[]).filter(id=>!picked.has(id))}
}

export function ungroupManualTrip(state,groupId){
  const target=(state.groups||[]).find(g=>g.id===groupId)
  if(!target)return state
  return {
    groups:(state.groups||[]).filter(g=>g.id!==groupId),
    detachedIds:[...new Set([...(state.detachedIds||[]),...target.flightIds])],
  }
}

export function detachAutoTrip(state,flightIds){
  return {
    groups:state.groups||[],
    detachedIds:[...new Set([...(state.detachedIds||[]),...(flightIds||[]).map(String)])],
  }
}

const ROUND_TRIP_AUTO_MAX_MS=30*86400000
const METRO_GROUPS=[
  ['SVO','DME','VKO','ZIA'],['LHR','LGW','STN','LTN','LCY','SEN'],['CDG','ORY','BVA'],
  ['CTU','TFU'],['PEK','PKX'],['PVG','SHA'],['HND','NRT'],['ICN','GMP'],
  ['JFK','EWR','LGA'],['ORD','MDW'],['IAD','DCA','BWI'],['FCO','CIA'],
  ['MXP','LIN','BGY'],['IST','SAW'],['BKK','DMK'],['ARN','BMA','NYO','VST'],
  ['OSL','TRF'],['EZE','AEP'],['GRU','CGH','VCP'],['GIG','SDU'],
  ['DXB','DWC'],['TPE','TSA'],['KIX','ITM'],['DFW','DAL'],['IAH','HOU'],
]
export function isMultiAirportCity(code,airports={}){
  const c=String(code||'').trim().toUpperCase()
  if(!/^[A-Z]{3}$/.test(c))return false
  if(METRO_GROUPS.some(g=>g.includes(c)))return true
  const entry=airports?.[c]
  if(!entry?.[0])return false
  const cityKey=String(entry[0]).trim().toLowerCase()
  const country=String(entry[6]||'').trim().toUpperCase()
  let count=0
  for(const [k,v] of Object.entries(airports)){
    if(/^[A-Z]{3}$/.test(k)&&String(v?.[0]||'').trim().toLowerCase()===cityKey&&(!country||String(v?.[6]||'').trim().toUpperCase()===country)){
      count++
      if(count>1)return true
    }
  }
  return false
}
export function tripEndpointLabel(code,catalog,lang=false){
  const c=String(code||'').trim().toUpperCase()
  if(!c)return ''
  const airports=catalog?.airports||{}
  const city=cityLabel(catalog,c,resolveLang(lang))
  if(!city)return c
  return isMultiAirportCity(c,airports)?`${city} (${c})`:city
}
export function tripRouteHeaderLabel(legs,catalog,lang=false,isRoundTrip=false){
  if(!Array.isArray(legs)||!legs.length)return ''
  const first=legs[0],last=legs[legs.length-1]
  const start=tripEndpointLabel(first.from,catalog,lang)
  const end=tripEndpointLabel(isRoundTrip?first.to:last.to,catalog,lang)
  return [start,end].filter(Boolean).join(isRoundTrip?' ⇄ ':' → ')
}
export function sameMetroArea(c1,c2,airports={}){
  const a=String(c1||'').toUpperCase(),b=String(c2||'').toUpperCase()
  if(!a||!b)return false
  if(a===b)return true
  if(METRO_GROUPS.some(g=>g.includes(a)&&g.includes(b)))return true
  const p1=airports?.[a],p2=airports?.[b]
  if(p1&&p2){
    if(p1[0]&&p2[0]&&String(p1[0]).toLowerCase()===String(p2[0]).toLowerCase())return true
    if(km(p1,p2)<=150)return true
  }
  return false
}
function isRoundTripPair(a,b,airports={}){
  if(!a||!b||a.demo||b.demo||a.timeUnknown||b.timeUnknown||a.arrivalUnknown)return false
  if([a,b].some(r=>['Отменён','Изменён маршрут'].includes(r.status)))return false
  if(sameMetroArea(a.from,a.to,airports))return false
  return sameMetroArea(a.to,b.from,airports)&&sameMetroArea(a.from,b.to,airports)
}
function roundTripGapMs(a,b){
  const endA=a.arr?.time??a.arrival??a.dep?.time??a.departure
  const startB=b.dep?.time??b.departure
  const gap=startB-endA
  return Number.isFinite(gap)&&gap>=0?gap:null
}

export function findLongRoundTripPrompts(rows,state={groups:[],detachedIds:[]},airports={}){
  const sorted=[...rows].sort((a,b)=>(a.dep?.time??a.departure)-(b.dep?.time??b.departure))
  const manualIds=new Set((state.groups||[]).filter(g=>g.flightIds?.length>=2).flatMap(g=>g.flightIds))
  const detached=new Set(state.detachedIds||[])
  const prompts=[]
  for(let i=0;i+1<sorted.length;i++){
    const a=sorted[i],b=sorted[i+1]
    if(manualIds.has(a.id)||manualIds.has(b.id)||detached.has(a.id)||detached.has(b.id))continue
    if(connection(a,b,airports))continue
    if(isRoundTripPair(a,b,airports)){
      const gap=roundTripGapMs(a,b)
      if(gap!=null&&gap>ROUND_TRIP_AUTO_MAX_MS){
        prompts.push({
          outbound:a,
          inbound:b,
          gapDays:Math.max(31,Math.floor(gap/86400000)),
          label:(a.from||'?')+' ⇄ '+(a.to||'?'),
        })
        i++
      }
    }
  }
  return prompts
}

export function buildTripGroups(rows,now,state={groups:[],detachedIds:[]},airports={}){
  const sorted=[...rows].sort((a,b)=>(a.dep?.time??a.departure)-(b.dep?.time??b.departure))
  const byId=new Map(sorted.map(r=>[r.id,r]))
  const detached=new Set(state.detachedIds||[])
  const used=new Set()
  const out=[]
  for(const g of (state.groups||[])){
    const legs=g.flightIds.map(id=>byId.get(id)).filter(r=>r&&!used.has(r.id)).sort((a,b)=>(a.dep?.time??a.departure)-(b.dep?.time??b.departure))
    if(legs.length>=2){
      legs.forEach(r=>used.add(r.id))
      out.push({key:'manual_'+g.id,title:g.title||null,legs,manualGroupId:g.id,isAutoGrouped:false})
    }
  }
  const rest=sorted.filter(r=>!used.has(r.id))
  const auto=[]
  for(const row of rest){
    const prevGroup=auto.at(-1),prev=prevGroup?.at(-1)
    if(prev&&!detached.has(prev.id)&&!detached.has(row.id)&&connection(prev,row,airports))prevGroup.push(row)
    else auto.push([row])
  }
  // Auto-merge chronologically adjacent singletons that form a round-trip (incl. same-city airports) with gap <= 30 days
  const posInSorted=new Map(sorted.map((r,idx)=>[r.id,idx]))
  const merged=[]
  for(let i=0;i<auto.length;i++){
    const cur=auto[i],nxt=auto[i+1]
    if(cur.length===1&&nxt?.length===1){
      const a=cur[0],b=nxt[0]
      const adjacent=posInSorted.get(b.id)===posInSorted.get(a.id)+1
      const eligible=adjacent&&!detached.has(a.id)&&!detached.has(b.id)&&isRoundTripPair(a,b,airports)
      const gap=eligible?roundTripGapMs(a,b):null
      if(gap!=null&&gap<=ROUND_TRIP_AUTO_MAX_MS){
        merged.push({key:`rt_${a.id}_${b.id}`,title:(a.from||'?')+' ⇄ '+(a.to||'?'),legs:[a,b],manualGroupId:null,isAutoGrouped:true,isRoundTrip:true})
        i++
        continue
      }
    }
    merged.push({key:(cur.length>1?'auto_':'')+cur[0].id,title:null,legs:cur,manualGroupId:null,isAutoGrouped:cur.length>1})
  }
  out.push(...merged)
  const ended=g=>g.legs.every(r=>(r.arr?.time??r.arrival)<=now)
  return out.sort((a,b)=>Number(ended(a))-Number(ended(b))||((a.legs[0].dep?.time??a.legs[0].departure)-(b.legs[0].dep?.time??b.legs[0].departure)))
}

export function updatedAgo(minutes,lang=getWebLang()){
  if(minutes<1)return tr('Обновлено только что','Updated just now',lang)
  return tr('Обновлено %1$s мин назад','Updated %1$s min ago',lang).replace('%1$s',String(minutes))
}

export function formatFreshnessState({online=true,lastSyncAt=0,now=Date.now(),hasRealFlights=false,en=false,lang=resolveLang(en)}){
  const t=(ru,english)=>tr(ru,english,lang)
  const clock=t=>{
    if(!t)return ''
    try{return ' · '+new Intl.DateTimeFormat(intlLocale(lang),{hour:'2-digit',minute:'2-digit'}).format(t)}catch{return ''}
  }
  if(!online)return {tone:'offline',label:t('Офлайн · показаны сохранённые данные','Offline · showing saved data')+clock(lastSyncAt),showRefresh:false}
  if(!lastSyncAt||lastSyncAt<=0)return {
    tone:hasRealFlights?'stale':'fresh',
    label:hasRealFlights?t('Онлайн · статусы ещё не обновлялись','Online · statuses not refreshed yet'):t('Онлайн','Online'),
    showRefresh:hasRealFlights,
  }
  const ageMin=Math.max(0,Math.floor((now-lastSyncAt)/60000))
  if(ageMin<30)return {tone:'fresh',label:updatedAgo(ageMin,lang)+clock(lastSyncAt),showRefresh:true}
  const ageText=ageMin<60?t('%1$s мин назад','%1$s min ago').replace('%1$s',String(ageMin)):
    t('%1$s ч назад','%1$sh ago').replace('%1$s',String(Math.floor(ageMin/60)))
  return {tone:'stale',label:t('Обновлено %1$s · проверьте статус','Updated %1$s · refresh status').replace('%1$s',ageText),showRefresh:true}
}

// Legacy Web flights had no ID. Keep the same ID across reloads before the first write.
export function identifyLegs(rows){
  const used=new Set(), reserved=new Set(rows.map(r=>r.id))
  return rows.map(row=>{
    if(typeof row.id==='string'&&row.id.trim()&&!used.has(row.id)){
      used.add(row.id)
      return row
    }
    const base=['leg',row.number,row.from,row.to,row.departure].join(':')
    let id=base
    for(let i=2;used.has(id)||reserved.has(id);i++)id=base+':'+i
    used.add(id)
    return {...row,id}
  })
}

/**
 * Re-reads a flight by stable id before applying an async update.
 * Never resurrects a flight deleted by the user during an in-flight network request,
 * and preserves concurrent telemetry/fields updated on the live record.
 */
export function applyAsyncFlightPatch(currentRows, targetId, updater){
  if(!targetId||!Array.isArray(currentRows))return {found:false,row:null,rows:currentRows||[]}
  const idx=currentRows.findIndex(r=>r&&r.id===targetId)
  if(idx<0)return {found:false,row:null,rows:currentRows}
  const live=currentRows[idx]
  const next=updater(live)
  if(!next)return {found:true,row:live,rows:currentRows}
  const withId=next.id===targetId?next:{...next,id:targetId}
  const updatedRows=currentRows.map((r,i)=>i===idx?withId:r)
  return {found:true,row:withId,rows:updatedRows}
}

const CLOCK_RE=/^([01]\d|2[0-3]):([0-5]\d)$/
function cleanShortField(v,max=12){
  return String(v??'').trim().toUpperCase().replace(/[^A-Z0-9-]/g,'').slice(0,max)
}

/**
 * Build a tracked flight from a boarding pass or booking segment without ever conflating
 * boarding time with scheduled departure or fabricating a confirmed arrival time.
 */
export function buildPassFlightRow(segment,{fromTz='UTC',toTz='UTC',canonicalFn,flightFn}={}){
  if(!segment||typeof segment!=='object')return null
  const num=typeof canonicalFn==='function'
    ?canonicalFn(segment.number||'')
    :String(segment.number||'').replace(/[\s-]/g,'').toUpperCase().replace(/^([A-Z0-9]{2})0+(?=\d)/,'$1')
  const from=String(segment.from||'').trim().toUpperCase()
  const to=String(segment.to||'').trim().toUpperCase()
  const dateIso=String(segment.date||'').trim()
  if(!num||!/^[A-Z]{3}$/.test(from)||!/^[A-Z]{3}$/.test(to)||from===to||!/^\d{4}-\d{2}-\d{2}$/.test(dateIso))return null

  // Strictly separate boarding time from scheduled departure time.
  const depClock=CLOCK_RE.test(String(segment.departureTime||'').trim())?String(segment.departureTime).trim():''
  const arrClock=CLOCK_RE.test(String(segment.arrivalTime||'').trim())?String(segment.arrivalTime).trim():''
  const boardingRaw=String(segment.boarding||segment.boardingTime||'').trim()
  const boardingTime=CLOCK_RE.test(boardingRaw)?boardingRaw:''

  const hasDepTime=Boolean(depClock)
  let depMs=null
  try{depMs=instant(dateIso+'T'+(hasDepTime?depClock:'12:00'),fromTz)}catch{depMs=Date.parse(dateIso+'T12:00:00Z')}
  if(!Number.isFinite(depMs))return null

  let arrMs=null
  let arrivalUnknown=true
  if(hasDepTime&&arrClock){
    try{
      let candidateArr=instant(dateIso+'T'+arrClock,toTz)
      if(Number.isFinite(candidateArr)&&candidateArr<=depMs)candidateArr+=86400000
      if(Number.isFinite(candidateArr)&&candidateArr>depMs&&candidateArr-depMs<=24*3600000){
        arrMs=candidateArr
        arrivalUnknown=false
      }
    }catch{}
  }
  if(!Number.isFinite(arrMs)){
    // Sentinel +2h satisfies core flight() storage invariant while arrivalUnknown=true prevents rendering/using fake arrival.
    arrMs=depMs+2*3600000
    arrivalUnknown=true
  }

  const isBooking=segment.source==='Booking'
  const docSource=isBooking?'Booking':'BoardingPass'
  const gate=cleanShortField(segment.gate,10)||undefined
  const departureTerminal=cleanShortField(segment.departureTerminal||segment.terminal,6)||undefined
  const arrivalTerminal=cleanShortField(segment.arrivalTerminal,6)
  const core=typeof flightFn==='function'
    ?flightFn({number:num,from,to,departure:depMs,arrival:arrMs,terminal:arrivalTerminal})
    :{number:num,from,to,departure:depMs,arrival:arrMs,terminal:arrivalTerminal}

  return {
    ...core,
    status:hasDepTime
      ?(isBooking?'Из брони · статус не проверялся':'Из посадочного · статус не проверялся')
      :'Время не указано · уточните из билета',
    source:docSource,
    documentSource:docSource,
    gate,
    departureTerminal,
    boardingTime:boardingTime||undefined,
    localDate:dateIso,
    timeUnknown:!hasDepTime,
    arrivalUnknown,
    scheduleConfirmed:false,
  }
}

const ARCHIVE_CONFIRMED_AFTER_MS=3600000
const ARCHIVE_ESTIMATED_AFTER_MS=3*3600000
const ARCHIVE_RADAR_FRESH_MS=10*60000
const ARCHIVE_ACTIVE_STATUS_FRESH_MS=2*3600000
const ARCHIVE_ACTIVE_STAGES=new Set(['CHECK_IN','BOARDING','GATE_CLOSED','DELAYED','DEPARTED','EN_ROUTE','APPROACHING'])

/**
 * Cross-platform archive classifier matching Android TripFlightArchive.kt (A-04, A-11).
 * Never archives active in-flight, approaching, delayed, diverted-airborne or fresh-telemetry legs
 * right after ETA.
 */
export function flightArchiveReason(row,now=Date.now()){
  if(!row||row.demo)return null
  const stage=flightStage(row,now)
  if(stage==='CANCELED')return 'confirmed'
  if(stage==='DIVERTED'){
    if(!hasDivertedFlightCompleted(row,now))return null
    const completedAt=Number(row.diversionLandedAt||(row.onGround===true&&Number.isFinite(row.signal)?row.signal:NaN))
    if(Number.isFinite(completedAt))return now-completedAt>=ARCHIVE_CONFIRMED_AFTER_MS?'confirmed':null
    return 'estimated'
  }
  if(hasConfirmedLanding(row,now)){
    const landedAt=row.arr?.actual&&Number.isFinite(row.arr.time)?row.arr.time
      :(Number.isFinite(row.arrActual)?row.arrActual
      :(Number.isFinite(row.statusUpdatedAt)?row.statusUpdatedAt
      :(Number.isFinite(row.updated)?row.updated:(row.arr?.time??row.arrival))))
    return Number.isFinite(landedAt)&&now-landedAt>=ARCHIVE_CONFIRMED_AFTER_MS?'confirmed':null
  }
  // Fresh airborne ADS-B radar evidence keeps the flight active even hours past ETA.
  if(!row.approx&&row.onGround===false&&Number.isFinite(row.signal)&&now-row.signal>=0&&now-row.signal<=ARCHIVE_RADAR_FRESH_MS)return null
  if(hasConfirmedAirborneRadar(row,now))return null

  const dep=row.dep?.time??row.departure
  if(row.arrivalUnknown===true){
    return Number.isFinite(dep)&&now-dep>=24*3600000?'estimated':null
  }
  const scheduledArr=row.arr?.time??row.arrival
  if(!Number.isFinite(scheduledArr))return null
  if(now-scheduledArr<ARCHIVE_ESTIMATED_AFTER_MS)return null

  // Fresh active status evidence or recent confirmed departure delays estimated archiving.
  const depActual=row.dep?.actual&&Number.isFinite(row.dep.time)?row.dep.time:(Number.isFinite(row.depActual)?row.depActual:NaN)
  if(Number.isFinite(depActual)&&now-depActual>=0&&now-depActual<6*3600000&&now-scheduledArr<6*3600000)return null
  const obsAt=Number(row.statusUpdatedAt??row.updated)||0
  if(ARCHIVE_ACTIVE_STAGES.has(stage)&&obsAt>0&&obsAt<=now&&now-obsAt<=ARCHIVE_ACTIVE_STATUS_FRESH_MS)return null
  return 'estimated'
}

export function isFlightArchived(row,now=Date.now()){
  return flightArchiveReason(row,now)!==null
}
