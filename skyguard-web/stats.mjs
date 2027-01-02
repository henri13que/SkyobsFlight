import {cityLabel,intlLocale} from './i18n.mjs'
// Offline profile. The aircraft rules and the continent index come from the Android assets.
import {mapColors} from './routes.mjs'
import {getWebLang,tr} from './i18n.mjs'
import {LIVERIES_205} from './liveries-205.mjs'
import {safeFlightMinutes} from './skyobs-backup.mjs'
const isoFlag=code=>{
  const c=String(code||'').trim().toUpperCase()
  return /^[A-Z]{2}$/.test(c)?String.fromCodePoint(0x1F1E6+c.charCodeAt(0)-65,0x1F1E6+c.charCodeAt(1)-65):''
}
export const romanMonths='I II III IV V VI VII VIII IX X XI XII'.split(' ')
const monthsRu='Январь Февраль Март Апрель Май Июнь Июль Август Сентябрь Октябрь Ноябрь Декабрь'.split(' ')
const monthsEn='January February March April May June July August September October November December'.split(' ')
export const monthNames=()=>Array.from({length:12},(_,i)=>{
  const name=new Intl.DateTimeFormat(intlLocale(),{month:'long',timeZone:'UTC'}).format(Date.UTC(2024,i,1))
  return name[0].toLocaleUpperCase(intlLocale())+name.slice(1)
})
const calendarMonth=i=>monthNames()[i]
const regions={EU:'Европа',AS:'Азия',AF:'Африка',NA:'Северная Америка',SA:'Южная Америка',OC:'Океания',AN:'Антарктида'}
const regionsEn={EU:'Europe',AS:'Asia',AF:'Africa',NA:'North America',SA:'South America',OC:'Oceania',AN:'Antarctica'}
const regionName=code=>tr(regions,regionsEn)[code]
const manufacturer=/^(?:AIRBUSINDUSTRIE|AIRBUS|BOEING|EMBRAER|BOMBARDIER|MCDONNELLDOUGLAS|DEHAVILLANDCANADA|DEHAVILLAND|SUKHOI|TUPOLEV|ILYUSHIN|YAKOVLEV|ANTONOV|БОИНГ|АЭРОБУС|ЭЙРБАС)/
const normalize=value=>value.toUpperCase().replace(/[^A-ZА-Я0-9]/g,'')
const missing=new Set(['','0','UNKNOWN','NONE','NULL','TBD','UNK','NIL','NA'])
export function classifier(aircraft=[]){
  const rules=aircraft.map(([family,label,regex])=>({
    family,type:label==='Серия не указана'?family+' · серия не указана':label,pattern:new RegExp('^(?:'+regex+')$')
  }))
  return raw=>{
    const source=(raw||'').trim().slice(0,128)
    const suffix=source.match(/\(([^()]*)\)\s*$/)
    const model=source.slice(0,suffix?.index??source.length).trim(),code=suffix?.[1]||''
    for(const value of [model,code]){
      const key=normalize(value).replace(manufacturer,'')
      if(missing.has(key))continue
      const match=rules.find(r=>r.pattern.test(key))
      if(match)return {family:match.family,type:match.type}
    }
    return missing.has(normalize(model||code))?null:{family:null,type:model||code}
  }
}
const descending=map=>[...map].sort(([a,x],[b,y])=>y-x||(a<b?-1:a>b?1:0))
function count(items){
  const byName=new Map()
  for(const key of items)if(key)byName.set(key,(byName.get(key)||0)+1)
  return descending(byName)
}
export function equipment(rows,aircraft){
  const classify=classifier(aircraft)
  const index=new Map()
  const known=[]
  for(const row of rows){
    if(!index.has(row.model))index.set(row.model,classify(row.model))
    const group=index.get(row.model)
    if(group)known.push(group)
  }
  return {families:count(known.map(g=>g.family)),types:count(known.map(g=>g.type)),
    recognized:known.length,unmapped:known.filter(g=>!g.family).length,
    byFamily:family=>count(known.filter(g=>g.family===family).map(g=>g.type))}
}

export function compareYears(rows){
  const byYear=new Map()
  for(const r of rows){
    const year=r.day?.slice(0,4)
    if(!year)continue
    if(!byYear.has(year))byYear.set(year,{year,count:0,minutes:0,timed:0,airborne:0,airborneCount:0})
    const entry=byYear.get(year)
    entry.count++
    const m=safeFlightMinutes(r.minutes)
    const am=safeFlightMinutes(r.airborne)
    if(m>0){entry.minutes+=m;entry.timed++}
    if(am>0){entry.airborne+=am;entry.airborneCount++}
  }
  return [...byYear.values()].sort((a,b)=>b.year.localeCompare(a.year))
}
export function timeBreakdown(rows){
  let blockMinutes=0,blockCount=0,airMinutes=0,airCount=0
  for(const r of rows){
    const m=safeFlightMinutes(r.minutes)
    const am=safeFlightMinutes(r.airborne)
    if(m>0){blockMinutes+=m;blockCount++}
    if(am>0){airMinutes+=am;airCount++}
  }
  return {blockMinutes,blockCount,airMinutes,airCount,total:rows.length}
}
export function atlas(rows,ports,selection=null){
  const codes=[...new Set(rows.flatMap(r=>[r.from,r.to]))]
  const valid=codes.filter(code=>{
    const p=ports[code]
    return p&&Number.isFinite(p[3])&&Number.isFinite(p[4])&&Math.abs(p[3])<=90&&Math.abs(p[4])<=180
  })
  const counts=new Map(count(valid.map(c=>ports[c][7]).filter(key=>Object.hasOwn(regions,key))))
  const region=counts.has(selection)?selection:null
  const visible=new Set(region?valid.filter(c=>ports[c][7]===region):valid)
  const links=new Map()
  for(const {from,to} of rows)if(visible.has(from)&&visible.has(to))links.set(from+'/'+to,[ports[from],ports[to]])
  const registered=new Set(valid)
  return {airports:[...visible].map(c=>ports[c]),airportCodes:[...visible],routes:[...links.values()],counts,region,missing:codes.filter(c=>!registered.has(c)).sort()}
}
const wrap=x=>(x+540)%360-180
export function frame(airports,regional){
  if(!regional||!airports.length)return {lon:0,lat:0,width:360,height:180}
  const longitudes=airports.map(p=>p[4]).sort((a,b)=>a-b),latitudes=airports.map(p=>p[3])
  longitudes.push(longitudes[0]+360)
  let gap=0
  for(let i=1;i<longitudes.length-1;i++)if(longitudes[i+1]-longitudes[i]>longitudes[gap+1]-longitudes[gap])gap=i
  const span=360-(longitudes[gap+1]-longitudes[gap])
  const south=Math.min(...latitudes),north=Math.max(...latitudes)
  const lon=wrap(longitudes[gap]-span/2),lat=(north+south)/2,aspect=1.5/Math.max(.45,Math.cos(lat*Math.PI/180))
  const height=Math.max(12,north-south,span/aspect)*1.22
  return {lon,lat,width:height*aspect,height}
}
export function world(canvas,rows,catalog,selection=null){
  const data=atlas(rows,catalog.airports,selection),viewport=frame(data.airports,!!data.region)
  const ctx=canvas.getContext('2d'),{width,height,lon,lat}=viewport
  canvas.width=1200;canvas.height=data.region?800:600
  const colors=mapColors()
  canvas.skyobsRedraw=()=>world(canvas,rows,catalog,selection)
  ctx.fillStyle=colors.bg;ctx.fillRect(0,0,canvas.width,canvas.height)
  const xScale=(canvas.width-36)/width
  const projectX=x=>canvas.width/2+wrap(x-lon)*xScale
  const projectY=y=>canvas.height/2+(lat-y)*(canvas.height-36)/height
  const coastCount=Math.min(127,catalog.lines.length)
  const coasts=catalog.lines.slice(0,coastCount),borders=catalog.lines.slice(coastCount)
  // Filled land polygons over sea
  ctx.fillStyle=colors.landFill
  for(const line of coasts){
    if(line.length<4)continue
    const a0=line[0],a1=line[line.length-1]
    if(Math.hypot(a0[0]-a1[0],a0[1]-a1[1])>=2.2)continue
    ctx.beginPath()
    let last,jump=false
    for(const [x,y] of line){
      const u=projectX(x),v=projectY(y)
      if(last==null)ctx.moveTo(u,v)
      else if(Math.abs(u-last)>180*xScale){jump=true;break}
      else ctx.lineTo(u,v)
      last=u
    }
    if(!jump){ctx.closePath();ctx.fill()}
  }
  // Political country borders
  if(borders.length){
    ctx.lineWidth=1.1;ctx.strokeStyle=colors.border
    ctx.beginPath()
    for(const line of borders){
      let last
      for(const [x,y] of line){
        const u=projectX(x),v=projectY(y)
        if(last==null||Math.abs(u-last)>180*xScale)ctx.moveTo(u,v)
        else ctx.lineTo(u,v)
        last=u
      }
    }
    ctx.stroke()
  }
  ctx.lineWidth=1.8;ctx.strokeStyle=colors.land
  ctx.beginPath()
  for(const line of coasts){
    let last
    for(const [x,y] of line){
      const u=projectX(x),v=projectY(y)
      if(last==null||Math.abs(u-last)>180*xScale)ctx.moveTo(u,v)
      else ctx.lineTo(u,v)
      last=u
    }
  }
  ctx.stroke()
  ctx.beginPath()
  for(const [a,b] of data.routes){
    const x=projectX(a[4]),diff=wrap(b[4]-a[4])*xScale
    for(const shift of [-360,0,360]){
      ctx.moveTo(x+shift*xScale,projectY(a[3]));ctx.lineTo(x+shift*xScale+diff,projectY(b[3]))
    }
  }
  ctx.globalAlpha=.6;ctx.strokeStyle=colors.route;ctx.lineWidth=2.8;ctx.stroke();ctx.globalAlpha=1
  ctx.fillStyle=colors.to;ctx.strokeStyle=colors.halo;ctx.lineWidth=3.5
  const hitPoints=[]
  for(let i=0;i<data.airports.length;i++){
    const port=data.airports[i],x=projectX(port[4]),y=projectY(port[3])
    hitPoints.push({code:data.airportCodes[i],x,y})
    ctx.beginPath();ctx.arc(x,y,data.airports.length>50?7:10,0,Math.PI*2);ctx.fill();ctx.stroke()
  }
  canvas.setAttribute('aria-label',(regionName(data.region)||tr('Мир','World'))+tr(' · аэропорты ',' · airports ')+data.airports.length+tr(' · направления ',' · routes ')+data.routes.length)
  return {...data,hitPoints}
}

const el=(parent,tag,text='',className='')=>{
  const node=document.createElement(tag)
  node.textContent=text
  if(className)node.className=className
  parent.append(node)
  return node
}
function action(parent,title,handler,className=''){
  const button=el(parent,'button',title,className)
  button.type='button';button.onclick=handler
  return button
}
function toggle(button,selected){
  button.setAttribute('aria-pressed',String(selected))
}
function panel(parent,title){
  const section=el(parent,'section','','statPanel')
  el(section,'h3',title)
  return section
}
const format=n=>n.toLocaleString(intlLocale())
const time=m=>Math.floor(m/60)+tr(' ч ','h ')+m%60+tr(' мин','m')
function value(parent,main,caption,className=''){
  const metric=el(parent,'div','',className)
  el(metric,'b',main);el(metric,'span',caption)
}
// Items are [id, count, label]. The label is optional and defaults to the id.
function rankBars(parent,items,pick,colorFor=null){
  let first=0
  const draw=()=>{
    parent.replaceChildren()
    for(const [i,[name,n,label=name]] of items.slice(first,first+5).entries()){
      const row=pick?action(parent,'',()=>pick(name),'rankLine linked'):el(parent,'div','','rankLine')
      const tint=colorFor?colorFor(name):''
      if(tint){row.style.borderLeft='3px solid '+tint;row.style.paddingLeft='10px'}
      const head=el(row,'span','','rankTitle')
      if(!pick)el(head,'small',String(first+i+1).padStart(2,'0'))
      el(head,'span',label);el(head,'b',n)
      if(pick)el(head,'span','›','rankArrow').setAttribute('aria-hidden','true')
      const track=el(row,'span','','rankBar')
      const fill=el(track,'i')
      fill.style.width=(100*n/items[0][1])+'%'
      if(tint)fill.style.background=tint
      if(!first&&!i)row.classList.add('topRank')
    }
    if(items.length<=5)return
    const buttons=el(parent,'div','','rankPages')
    const change=(step,side)=>{first+=step;draw();const targets=parent.querySelectorAll('.rankPages button');(targets[side].disabled?targets[1-side]:targets[side]).focus({preventScroll:true})}
    action(buttons,tr('Назад','Back'),()=>change(-5,0)).disabled=!first
    el(buttons,'small',(first+1)+'–'+Math.min(first+5,items.length)+tr(' из ',' of ')+items.length)
    action(buttons,tr('Далее','Next'),()=>change(5,1)).disabled=first+5>=items.length
  }
  draw()
}
function showDrilldown(details,title,list){
  details.hidden=false;details.replaceChildren();details.className='statDrill'
  const header=el(details,'div','','bar')
  el(header,'b',title+' · '+list.length)
  action(header,tr('Закрыть','Close'),()=>{details.hidden=true},'quiet')
  for(const r of [...list].sort((a,b)=>(a.day||'').localeCompare(b.day||''))){
    el(details,'p',[r.day,r.clock,r.number,r.from+' → '+r.to,r.model,r.registration].filter(Boolean).join(' · '))
  }
  details.scrollIntoView?.({block:'nearest'})
}
const typeName=name=>tr(name,name.replace(/серия не указана$/,'series not specified'))
function showEquipment(parent,rows,rules){
  const card=panel(parent,tr('Воздушные суда','Aircraft'))
  const classify=classifier(rules)
  const data=equipment(rows,rules)
  if(!data.recognized){
    el(card,'p',tr('Модели не указаны. Их можно добавить в записях журнала.','No aircraft models yet. You can add them in the logbook entries.'))
    return
  }
  const switcher=el(card,'div','','statsSwitch')
  const families=data.families.length&&action(switcher,tr('Семейства · ','Families · ')+data.families.length,()=>show(true))
  const types=action(switcher,tr('Типы · ','Types · ')+data.types.length,()=>show(false))
  const configs=count(rows.map(r=>r.model?.trim()).filter(v=>v&&v!=='()'))
  const detail=action(switcher,tr('Конфигурации · ','Configurations · ')+configs.length,()=>show(false,'',true))
  const body=el(card,'div')
  const drill=el(card,'div')
  drill.hidden=true
  function show(familyMode,filter='',full=false){
    if(families)toggle(families,familyMode)
    toggle(types,!familyMode&&!full);toggle(detail,full)
    body.replaceChildren();drill.hidden=true
    const entries=full?configs:familyMode?data.families:filter?data.byFamily(filter):data.types
    if(filter){
      const title=el(body,'div','','bar activeFamily')
      el(title,'b',typeName(filter))
      action(title,tr('Все типы','All types'),()=>show(false),'quiet')
      title.tabIndex=-1;title.focus({preventScroll:true})
    }
    const qty=filter?tr('Перелёты · ','Flights · ')+entries.reduce((s,e)=>s+e[1],0):tr('Модель указана · ','Model known · ')+data.recognized+tr(' из ',' of ')+rows.length
    el(body,'p',qty+(familyMode&&data.unmapped?tr(' · без семейства ',' · without a family ')+data.unmapped+tr(', см. типы',', see types'):'')+
      (familyMode?tr('\nНажмите на семейство, чтобы увидеть типы','\nTap a family to see its types'):tr('\nНажмите на строку, чтобы увидеть рейсы и даты','\nTap a row to see flights and dates')))
    rankBars(el(body,'div'),entries.map(([name,n])=>[name,n,typeName(name)]),familyMode?name=>show(false,name):name=>{
      const list=full?rows.filter(r=>r.model?.trim()===name):rows.filter(r=>classify(r.model)?.type===name)
      showDrilldown(drill,typeName(name),list)
    })
  }
  show(!!families)
}
function showGeography(parent,rows,catalog,totals,directions){
  const {airports}=catalog
  const geo=panel(parent,tr('География','Geography'))
  const cities=new Set(totals.codes.filter(code=>airports[code]?.[0]).map(code=>airports[code][0]+'|'+airports[code][6]))
  const top=el(geo,'div','','statGrid three')
  const data=atlas(rows,airports)
  value(top,cities.size,tr('Города','Cities'))
  value(top,data.counts.size,tr('Континенты','Continents'),'sky')
  value(top,directions,tr('Направления','Routes'))
  if(data.airports.length){
    const bar=el(geo,'div','','statsSwitch places')
    const frame=el(geo,'div','','mapWindow')
    const map=el(frame,'canvas',tr('Схема маршрутов','Route map'))
    const zoomBar=el(geo,'div','','statsSwitch')
    let scale=1,initial=1,span=0
    const distance=e=>Math.hypot(e.touches[0].clientX-e.touches[1].clientX,e.touches[0].clientY-e.touches[1].clientY)
    function zoom(value){
      const ratio=Math.min(5,Math.max(1,value))/scale
      const x=frame.scrollLeft+frame.clientWidth/2,y=frame.scrollTop+frame.clientHeight/2
      scale*=ratio
      frame.style.height=scale>1?frame.clientWidth*map.height/map.width+'px':''
      map.style.width=scale*100+'%'
      frame.scrollLeft=x*ratio-frame.clientWidth/2
      frame.scrollTop=y*ratio-frame.clientHeight/2
      reset.textContent=Math.round(scale*100)+tr('% · Сброс','% · Reset')
    }
    action(zoomBar,'−',()=>zoom(scale/1.5))
    const reset=action(zoomBar,tr('Сброс','Reset'),()=>zoom(1))
    action(zoomBar,'+',()=>zoom(scale*1.5))
    map.addEventListener('touchstart',e=>{if(e.touches.length===2){span=distance(e);initial=scale}},{passive:true})
    map.addEventListener('touchmove',e=>{
      if(e.touches.length===2&&span){e.preventDefault();zoom(initial*distance(e)/span)}
    },{passive:false})
    map.setAttribute('role','img')
    const note=el(geo,'small')
    const portDrill=el(geo,'div')
    portDrill.hidden=true
    let lastPoints=[]
    map.onclick=e=>{
      const rect=map.getBoundingClientRect()
      if(!rect.width||!rect.height||!lastPoints.length)return
      const cx=(e.clientX-rect.left)*map.width/rect.width
      const cy=(e.clientY-rect.top)*map.height/rect.height
      const hit=lastPoints.map(p=>({...p,d:Math.hypot(p.x-cx,p.y-cy)})).sort((a,b)=>a.d-b.d)[0]
      if(hit&&hit.d<=28){
        const city=cityLabel(catalog,hit.code)
        showDrilldown(portDrill,[hit.code,city].filter(Boolean).join(' · '),rows.filter(r=>r.from===hit.code||r.to===hit.code))
      }
    }
    const buttons=new Map()
    for(const [code,name] of Object.entries({all:tr('Мир','World'),...tr(regions,regionsEn)})){
      if(code!=='all'&&!data.counts.has(code))continue
      buttons.set(code,action(bar,name+(code==='all'?'':' · '+data.counts.get(code)),()=>draw(code)))
    }
    function draw(code){
      const selected=world(map,rows,catalog,code)
      lastPoints=selected.hitPoints||[]
      portDrill.hidden=true
      zoom(1)
      for(const [key,button] of buttons)toggle(button,key===code)
      note.textContent=(selected.region?regionName(code)+tr(' · направления внутри региона ',' · routes within the region ')+selected.routes.length:
        tr('На карте · ','On the map · ')+selected.airports.length+tr(' из ',' of ')+totals.codes.length+tr(' аэропортов',' airports'))+tr(' · нажмите на точку для списка рейсов',' · tap a point to list its flights')
    }
    draw('all')
  }
  if(totals.km)value(geo,'≈ '+(totals.km/40075).toFixed(2).replace('.',tr(',','.'))+' ×',tr('Вокруг Земли по экватору','Around the Earth at the equator'),'equator')
  if(data.missing.length){
    const details=el(geo,'details')
    el(details,'summary',tr('Без координат · ','Without coordinates · ')+data.missing.length)
    el(details,'p',data.missing.join(' · ')+tr('. Рейсы учтены. Без обеих точек линия и расстояние недоступны. Проверьте коды в записях журнала.','. These flights are counted. Without both points there is no line or distance. Check the codes in the logbook entries.'))
  }
}
function monthChart(parent,rows,months,future){
  const section=panel(parent,tr('Перелёты по месяцам','Flights by month'))
  const peak=Math.max(...months,1)
  const scroll=el(section,'div','','seasonScroll')
  const chart=el(scroll,'div','','monthChart')
  chart.setAttribute('role','list')
  chart.style.setProperty('--bar-width',Math.max(1.3,String(peak).length*.55)+'rem')
  months.forEach((n,i)=>{
    const col=el(chart,'div','',n===peak?'peak':'')
    col.title=calendarMonth(i)+' · '+n
    col.setAttribute('role','listitem')
    col.setAttribute('aria-label',col.title)
    el(col,'small',n||'')
    const bar=el(col,'i')
    bar.style.height=(2+67*n/peak)+'px'
    el(col,'span',romanMonths[i])
  })
  const [[month,n]]=count(rows.map(r=>r.day.slice(0,7)))
  const detail=el(section,'div','','statGrid')
  const multiple=rows.some(r=>r.day.slice(0,4)!==month.slice(0,4))
  if(multiple)value(detail,calendarMonth(months.indexOf(peak))+' · '+peak,tr('Сумма за все годы','Total for all years'),'gold')
  value(detail,calendarMonth(Number(month.slice(5))-1)+' '+month.slice(0,4)+' · '+n,
    future?tr('Самый загруженный месяц','Busiest month'):tr('Рекорд за один месяц','Record for a single month'),multiple?'':'gold')
}
function showYearComparison(parent,rows){
  const list=compareYears(rows)
  if(list.length<2)return
  const section=panel(parent,tr('Сравнение по годам','Year comparison'))
  const details=el(section,'details')
  const summary=el(details,'summary',tr('Выбрать 2 года · ','Choose 2 years · ')+list.length)
  const chips=el(details,'div','','statsSwitch')
  const body=el(section,'div')
  let selected=[]
  const buttons=new Map()
  for(const y of list){
    const btn=action(chips,y.year,()=>{
      selected=selected.includes(y.year)?selected.filter(v=>v!==y.year):[...selected,y.year].slice(-2)
      paint()
    })
    buttons.set(y.year,btn)
  }
  function paint(){
    for(const [yr,btn] of buttons)toggle(btn,selected.includes(yr))
    summary.textContent=selected.length?tr('Выбрано: ','Selected: ')+selected.join(' vs '):tr('Выбрать 2 года · ','Choose 2 years · ')+list.length
    body.replaceChildren()
    const visible=selected.length?list.filter(y=>selected.includes(y.year)):list.slice(0,3)
    const peak=Math.max(...visible.map(y=>y.count),1)
    for(const y of visible){
      const row=el(body,'div','','bar')
      el(row,'b',y.year)
      el(row,'span',tr('Рейсов · ','Flights · ')+y.count)
      el(row,'span',y.timed?time(y.minutes):'—')
      const track=el(body,'span','','rankBar')
      el(track,'i').style.width=(100*y.count/peak)+'%'
      if(y.timed!==y.count)el(body,'small',tr('Время известно · ','Time known · ')+y.timed+tr(' из ',' of ')+y.count)
    }
  }
  paint()
}
function showTimes(parent,data,analytics,rows,future){
  const split=timeBreakdown(rows)
  if(!split.blockCount&&!split.airCount)return
  const section=panel(parent,future?tr('Длительность по плану','Scheduled duration'):tr('Время в пути','Travel time'))
  if(split.blockCount){
    const avg=el(section,'div','','bar average')
    value(avg,time(Math.floor(split.blockMinutes/split.blockCount)),tr('В среднем (блок)','Average (block)'),'sky')
    el(avg,'small',tr('От стоянки до стоянки · ','Gate to gate · ')+split.blockCount+tr(' из ',' of ')+split.total)
    const grid=el(section,'div','','statGrid records')
    function record(title,row,style){
      const box=el(grid,'div')
      el(box,'span',title)
      el(box,'b',row.from+' → '+row.to)
      el(box,'strong',time(safeFlightMinutes(row.minutes)),style)
      el(box,'span',[row.day,row.clock,row.number].filter(Boolean).join(' · '))
    }
    record(split.blockCount===1?tr('Перелёт','Flight'):tr('Самый долгий','Longest'),analytics.longest,'gold')
    if(split.blockCount>1)record(tr('Самый короткий','Shortest'),analytics.shortest,'sky')
  }
  if(!future&&split.airCount){
    const airRow=el(section,'div','','statGrid')
    value(airRow,time(split.airMinutes),tr('В воздухе · ','In the air · ')+split.airCount+tr(' из ',' of ')+split.total,'sky')
    value(airRow,time(Math.floor(split.airMinutes/split.airCount)),tr('Среднее в воздухе','Average in the air'))
  }
}
const carrierGroups=new Map()
for(const key of ["aeroflot","aeroflotrussianairlines","аэрофлот","rossiya","rossiyaairlines","россия","pobeda","pobedaairlines","победа","pulkovo","pulkovoaviation","pulkovoairlines","pulkovoavia","пулково"])carrierGroups.set(key,"Aeroflot Group")
for(const key of ["lufthansa","deutschelufthansa","lufthansacityline","lufthansacityairlines","airdolomiti","swiss","swissinternationalairlines","swissinternationalairlinesag","austrian","austrianairlines","brusselsairlines","edelweissair","discoverairlines","eurowings","eurowingsdiscover","germanwings"])carrierGroups.set(key,"Lufthansa Group")
for(const key of ["ryanair","ryanairdac","ryanairuk","ryanairsun","buzz","maltaair","laudaeurope","laudamotion"])carrierGroups.set(key,"Ryanair Group")
for(const key of ["wizzair","wizzairuk","wizzairhungary","wizzairmalta","wizzairabudhabi"])carrierGroups.set(key,"Wizz Air Group")
export function carrierName(row,airlines={},group=false){
  const code=/^([A-Z0-9]{2})[0-9]+[A-Z]?$/.exec(row.number)?.[1]
  const raw=row.airline?.trim()
  const name=raw&&raw!=='(/)'?raw:airlines[code]||code
  if(!name)return ''
  const id=name.toLowerCase().replace(/[^a-zа-яё0-9]/g,'')
  return (group&&carrierGroups.get(id))||({__proto__:null,aeroflotrussianairlines:'Aeroflot',аэрофлот:'Aeroflot',россия:'Rossiya',wizzairhungary:'Wizz Air',rossiyaairlines:'Rossiya',ryanairdac:'Ryanair',swissinternationalairlines:'SWISS'})[id]||name
}
// Ranking ids come from report() and stay Russian. Only their labels are translated.
const rankingsEn={'Аэропорты':'Airports','Маршруты':'Routes','Авиакомпании':'Airlines','Страны · вылеты и прилёты':'Countries · departures and arrivals',
  'Регистрации':'Registrations','Повторные борта':'Repeat aircraft','По годам':'By year','По месяцам':'By month','Классы · код CSV':'Cabins · CSV code','Места · код CSV':'Seats · CSV code'}
function showRankings(parent,rows,analytics,catalog){
  const section=panel(parent,tr('Рейтинг','Rankings'))
  const selector=el(section,'select')
  selector.setAttribute('aria-label',tr('Выбрать рейтинг','Choose a ranking'))
  const ranks=new Map(analytics.rankings.filter(([name,items])=>items.size&&name!=='Модели самолётов'))
  const start=['Аэропорты','Маршруты','Авиакомпании']
  const categories=new Map([...start.filter(name=>ranks.has(name)).map(name=>[name,ranks.get(name)]),...ranks])
  for(const [title,values] of [
    ['По годам',rows.map(r=>r.day.slice(0,4))],['По месяцам',rows.map(r=>r.day.slice(0,7))],
    ['Классы · код CSV',rows.map(r=>r.cabin)],['Места · код CSV',rows.map(r=>r.seat)]
  ]){
    const valuesByName=new Map(count(values))
    if(valuesByName.size)categories.set(title,valuesByName)
  }
  for(const [name,items] of categories)selector.append(new Option(tr(name,rankingsEn[name]||name)+' · '+items.size,name))
  const countryNames=typeof Intl.DisplayNames==='function'?new Intl.DisplayNames(intlLocale(),{type:'region'}):null
  const modes=el(section,'div','','statsSwitch')
  let grouping=false
  const carriers=action(modes,tr('Перевозчики','Carriers'),()=>{grouping=false;draw()})
  const groups=action(modes,tr('Группы','Groups'),()=>{grouping=true;draw()})
  const label=el(section,'small')
  const bars=el(section,'div')
  const details=el(section,'div')
  function draw(){
    details.replaceChildren()
    const title=selector.value
    label.hidden=!(title==='Аэропорты'||title.startsWith('Страны'))
    label.textContent=tr('Вылеты и прилёты','Departures and arrivals')
    modes.hidden=title!=='Авиакомпании'
    toggle(carriers,!grouping);toggle(groups,grouping)
    const breakdown=title==='Авиакомпании'?count(rows.map(r=>carrierName(r,catalog.airlines,grouping))):descending(categories.get(title))
    const keyMap=new Map()
    const entries=breakdown.map(([raw,n])=>{
      let name=raw
      const city=title==='Аэропорты'&&(cityLabel(catalog,raw))
      if(city)name+=' · '+city
      if(title.startsWith('Страны')&&countryNames&&/^[A-Z]{2}$/.test(raw))name=countryNames.of(raw)
      keyMap.set(name,raw)
      return [name,n]
    })
    details.hidden=true
    label.hidden=false
    label.textContent=(title==='Аэропорты'||title.startsWith('Страны')?tr('Вылеты и прилёты · ','Departures and arrivals · '):'')+tr('нажмите на строку, чтобы увидеть рейсы и даты','tap a row to see flights and dates')
    const airlineTint=title==='Авиакомпании'?(labelName=>{
      const raw=keyMap.get(labelName)??labelName
      const sample=rows.find(r=>carrierName(r,catalog.airlines,grouping)===raw)
      const iata=/^([A-Z0-9]{2})[0-9]+[A-Z]?$/i.exec(sample?.number||'')?.[1]?.toUpperCase()
        ||(/^[A-Z0-9]{2}$/i.test(raw)?raw.toUpperCase():'')
      return (iata&&LIVERIES_205[iata]?.[0])||''
    }):null
    rankBars(bars,entries,labelName=>{
      const raw=keyMap.get(labelName)??labelName
      const filtered=rows.filter(r=>{
        if(title==='Аэропорты')return r.from===raw||r.to===raw
        if(title.startsWith('Страны'))return catalog.airports[r.from]?.[6]===raw||catalog.airports[r.to]?.[6]===raw
        if(title==='Маршруты')return (r.from+' → '+r.to)===raw
        if(title==='Авиакомпании')return carrierName(r,catalog.airlines,grouping)===raw
        if(title==='По годам'||title==='По месяцам')return r.day?.startsWith(raw)
        if(title==='Классы · код CSV')return r.cabin===raw
        if(title==='Места · код CSV')return r.seat===raw
        return r.registration?.toUpperCase().replace(/[- ]/g,'')===raw
      })
      showDrilldown(details,labelName,filtered)
    },airlineTint)
  }
  selector.onchange=draw;draw()
  if(ranks.has('Регистрации')){
    const regs=el(section,'div','','statGrid')
    value(regs,ranks.get('Регистрации').size,tr('Разных бортов','Different aircraft'))
    value(regs,ranks.get('Повторные борта')?.size||0,tr('Повторных бортов','Repeat aircraft'),'sky')
  }
}
export function buildYearReviewStats(rows,catalog,periodLabel=''){
  const ports=catalog?.airports||{}
  let kmTotal=0,longestKm=0,longestRoute=''
  const haversine=(a,b)=>{
    const R=6371,dLat=(b[3]-a[3])*Math.PI/180,dLon=(b[4]-a[4])*Math.PI/180
    const s=Math.sin(dLat/2)**2+Math.cos(a[3]*Math.PI/180)*Math.cos(b[3]*Math.PI/180)*Math.sin(dLon/2)**2
    return Math.round(2*R*Math.atan2(Math.sqrt(s),Math.sqrt(1-s)))
  }
  for(const r of rows){
    const a=ports[r.from],b=ports[r.to]
    if(a&&b&&Number.isFinite(a[3])&&Number.isFinite(b[3])){
      const d=haversine(a,b)
      kmTotal+=d
      if(d>longestKm){longestKm=d;longestRoute=r.from+' → '+r.to}
    }
  }
  const totalMinutes=rows.reduce((s,r)=>s+safeFlightMinutes(r.minutes),0)
  const airportList=rows.flatMap(r=>[r.from,r.to]).filter(Boolean)
  const airports=[...new Set(airportList)]
  const countries=[...new Set(airportList.map(c=>ports[c]?.[6]).filter(Boolean))]
  const airlinesList=rows.map(r=>carrierName(r,catalog?.airlines||{})).filter(Boolean)
  const modelsList=rows.map(r=>r.model?.trim()).filter(v=>v&&v!=='()')
  const topAirline=count(airlinesList)[0]
  const topAp=count(airportList)[0]
  const topModel=count(modelsList)[0]
  const topApCity=topAp?(cityLabel(catalog,topAp[0])):''
  const years=[...new Set(rows.map(r=>r.day?.slice(0,4)).filter(Boolean))].sort()
  const fallbackRange=years.length===1?years[0]:years.length>1?years[0]+' – '+years.at(-1):tr('Все годы','All years')
  return {
    periodLabel:periodLabel||fallbackRange,
    flightsCount:rows.length,
    totalKm:kmTotal,
    earthLaps:kmTotal/40075,
    totalMinutes,
    airportsCount:airports.length,
    countriesCount:countries.length,
    airlinesCount:new Set(airlinesList).size,
    longestRoute:longestRoute||null,
    longestKm:longestKm||null,
    topAirline:topAirline?topAirline[0]+' · '+topAirline[1]:null,
    topAirport:topAp?[topAp[0],topApCity].filter(Boolean).join(' · ')+' · '+topAp[1]:null,
    topAircraft:topModel?topModel[0]+' · '+topModel[1]:null,
  }
}

export function renderYearReviewCanvas(canvas,stats,portrait=false){
  const w=1080,h=portrait?1920:1080
  canvas.width=w;canvas.height=h
  const ctx=canvas.getContext('2d')
  const bg=ctx.createLinearGradient(0,0,w,h)
  bg.addColorStop(0,'#0B0C0E');bg.addColorStop(.55,'#121418');bg.addColorStop(1,'#0D0F12')
  ctx.fillStyle=bg;ctx.fillRect(0,0,w,h)
  const glow=ctx.createRadialGradient(w*.85,h*.16,10,w*.85,h*.16,w*.65)
  glow.addColorStop(0,'rgba(214,219,227,.10)');glow.addColorStop(1,'rgba(214,219,227,0)')
  ctx.fillStyle=glow;ctx.fillRect(0,0,w,h)
  const strip=ctx.createLinearGradient(0,0,w,0)
  strip.addColorStop(0,'#D6DBE3');strip.addColorStop(.5,'#969EA9');strip.addColorStop(1,'#F5C86E')
  ctx.fillStyle=strip;ctx.fillRect(0,0,w,8)
  ctx.strokeStyle='rgba(214,219,227,.10)';ctx.lineWidth=2
  ctx.beginPath()
  ctx.moveTo(-40,h*.72);ctx.quadraticCurveTo(w*.45,h*.48,w+40,h*.62)
  ctx.moveTo(-20,h*.82);ctx.quadraticCurveTo(w*.52,h*.58,w+20,h*.76)
  ctx.stroke()
  const pad=72,topY=portrait?150:92
  ctx.fillStyle='#D6DBE3';ctx.font='700 32px Mulish, system-ui, sans-serif'
  ctx.fillText('SKYOBS',pad,topY)
  ctx.fillStyle='#F2F4F7';ctx.font=`700 ${portrait?74:60}px Mulish, system-ui, sans-serif`
  ctx.fillText(tr('Обзор полётов','Flight Review'),pad,topY+(portrait?94:76))
  ctx.fillStyle='#F5C86E';ctx.font=`700 ${portrait?42:36}px Mulish, system-ui, sans-serif`
  ctx.fillText(stats.periodLabel,pad,topY+(portrait?152:126))
  const gridTop=topY+(portrait?220:168),gap=22,colW=(w-pad*2-gap)/2,rowH=portrait?196:140
  const kmStr=stats.totalKm>0?format(stats.totalKm)+tr(' км',' km'):'—'
  const laps=stats.earthLaps>=0.05?stats.earthLaps.toFixed(1)+'× '+tr('вокруг Земли','around Earth'):tr('По дуге','Great circle')
  const timeStr=stats.totalMinutes>0?time(stats.totalMinutes):'—'
  const tiles=[
    [String(stats.flightsCount),tr('Перелёты','Flights'),'#F2F4F7'],
    [kmStr,laps,'#D6DBE3'],
    [timeStr,tr('Время в пути','Travel time'),'#F2F4F7'],
    [String(stats.airportsCount),tr('Аэропорты','Airports'),'#D6DBE3'],
    [String(stats.countriesCount),tr('Страны','Countries'),'#F5C86E'],
    [String(stats.airlinesCount),tr('Авиакомпании','Airlines'),'#F2F4F7'],
  ]
  tiles.forEach(([val,lbl,tint],i)=>{
    const col=i%2,row=Math.floor(i/2),x=pad+col*(colW+gap),y=gridTop+row*(rowH+gap)
    ctx.fillStyle='#15171B';ctx.fillRect(x,y,colW,rowH)
    ctx.strokeStyle='#272B33';ctx.lineWidth=1.5;ctx.strokeRect(x,y,colW,rowH)
    ctx.fillStyle=tint;ctx.font=`700 ${portrait?54:42}px Mulish, system-ui, sans-serif`
    ctx.fillText(val,x+28,y+(portrait?94:70))
    ctx.fillStyle='#969EA9';ctx.font=`500 ${portrait?26:23}px Mulish, system-ui, sans-serif`
    ctx.fillText(lbl,x+28,y+(portrait?144:108))
  })
  const hiTop=gridTop+3*(rowH+gap)+(portrait?26:12)
  const hiRows=[
    stats.longestRoute&&[tr('Самый длинный маршрут','Longest route'),stats.longestRoute+(stats.longestKm?' · '+format(stats.longestKm)+tr(' км',' km'):'')],
    stats.topAirline&&[tr('Любимая авиакомпания','Top airline'),stats.topAirline],
    stats.topAirport&&[tr('Частый аэропорт','Top airport'),stats.topAirport],
    stats.topAircraft&&[tr('Частый самолёт','Top aircraft'),stats.topAircraft],
  ].filter(Boolean)
  if(hiRows.length){
    const step=portrait?106:60,hiH=Math.min(hiRows.length*step+40,h-hiTop-104)
    ctx.fillStyle='#15171B';ctx.fillRect(pad,hiTop,w-pad*2,hiH)
    ctx.strokeStyle='#272B33';ctx.lineWidth=1.5;ctx.strokeRect(pad,hiTop,w-pad*2,hiH)
    hiRows.forEach(([k,v],i)=>{
      const ly=hiTop+42+i*step
      if(ly+28<hiTop+hiH){
        ctx.fillStyle='#969EA9';ctx.font=`500 ${portrait?24:20}px Mulish, system-ui, sans-serif`
        ctx.fillText(k,pad+28,ly+(portrait?0:8))
        ctx.fillStyle='#F2F4F7';ctx.font=`700 ${portrait?32:26}px Mulish, system-ui, sans-serif`
        const txt=String(v).slice(0,portrait?36:30)
        if(portrait)ctx.fillText(txt,pad+28,ly+40)
        else ctx.fillText(txt,w-pad-28-ctx.measureText(txt).width,ly+8)
      }
    })
  }
  ctx.fillStyle='#969EA9';ctx.font='500 24px Mulish, system-ui, sans-serif'
  ctx.fillText('skyobs.fly · '+tr('Личный журнал перелётов','Personal flight logbook'),pad,h-48)
}

export function openYearReviewDialog(rows,catalog,periodLabel=''){
  const stats=buildYearReviewStats(rows,catalog,periodLabel)
  const dlg=document.createElement('dialog')
  dlg.className='yearReviewDlg'
  const head=el(dlg,'div','','bar keyTitle')
  el(head,'h2',tr('Обзор года · карточка','Year in Review · card'))
  const closeBtn=action(head,'×',()=>dlg.close(),'quiet')
  closeBtn.setAttribute('aria-label',tr('Закрыть','Close'))
  const modeBar=el(dlg,'div','','actions')
  let portrait=false
  const sqBtn=action(modeBar,tr('1:1 Квадрат','1:1 Square'),()=>{portrait=false;redraw()})
  const stBtn=action(modeBar,tr('9:16 Сторис','9:16 Stories'),()=>{portrait=true;redraw()},'quiet')
  const wrap=el(dlg,'div','','yearReviewPreview')
  const canvas=document.createElement('canvas')
  wrap.append(canvas)
  const msg=el(dlg,'p','','statsNote')
  const acts=el(dlg,'div','','actions')
  const redraw=()=>{
    toggle(sqBtn,!portrait);toggle(stBtn,portrait)
    sqBtn.className=portrait?'quiet':''
    stBtn.className=portrait?'':'quiet'
    canvas.className=portrait?'portrait':''
    renderYearReviewCanvas(canvas,stats,portrait)
  }
  const fileName=()=>`SkyObs_Review_${stats.periodLabel.replace(/[^A-Za-z0-9_-]/g,'_')||'all'}_${portrait?'9x16':'1x1'}.png`
  const download=()=>{
    const a=document.createElement('a')
    a.download=fileName();a.href=canvas.toDataURL('image/png');a.click()
    msg.textContent=tr('✓ Карточка PNG сохранена','✓ PNG card saved')
  }
  action(acts,tr('Поделиться','Share'),async()=>{
    try{
      const blob=await new Promise(res=>canvas.toBlob(res,'image/png'))
      const file=blob&&new File([blob],fileName(),{type:'image/png'})
      if(file&&navigator.canShare?.({files:[file]})){
        await navigator.share({files:[file],title:'SkyObs · '+stats.periodLabel})
        msg.textContent=tr('✓ Готово к отправке','✓ Shared')
        return
      }
    }catch{}
    download()
  })
  action(acts,tr('Скачать PNG','Download PNG'),download,'quiet')
  dlg.onclose=()=>dlg.remove()
  document.body.append(dlg)
  redraw()
  dlg.showModal()
}

export function drawProfile(parent,{rows,future,catalog,totals,analytics,months}){
  const profile=el(parent,'section','','profile passportCard')
  const years=[...new Set(rows.map(r=>r.day.slice(0,4)))].sort()
  const range=[years[0],years.at(-1)].filter((v,i,all)=>!i||v!==all[0]).join(' – ')
  const carriers=new Set(rows.map(r=>carrierName(r,catalog.airlines,false)).filter(Boolean)).size
  const stampBar=el(profile,'div','','bar')
  el(stampBar,'small',(future?tr('ПЛАНЫ','PLANS'):tr('ПАСПОРТ ПОЛЁТОВ','FLIGHT PASSPORT'))+'   /   '+range,'profileStamp')
  if(!future&&rows.length){
    action(stampBar,tr('Обзор года · 1:1 / 9:16','Year in Review · 1:1 / 9:16'),()=>openYearReviewDialog(rows,catalog,range),'quiet miniBtn')
  }
  const first=el(profile,'div','','statGrid three heroStats')
  value(first,rows.length,tr('Перелёты','Flights'))
  value(first,totals.codes.length,tr('Аэропорты','Airports'),'sky')
  value(first,totals.countries.length,tr('Страны¹','Countries¹'),'gold')
  const more=el(profile,'div','','statGrid three profileTotals')
  value(more,totals.routes?'≈ '+format(totals.km)+tr(' км',' km'):'—',tr('По дуге · ','Great circle · ')+totals.routes+'/'+rows.length,'sky')
  value(more,totals.timed?time(totals.minutes):'—',tr('В пути · ','Travel time · ')+totals.timed+'/'+rows.length)
  value(more,carriers||'—',tr('Авиакомпании','Airlines'))
  const flags=totals.countries.map(isoFlag).filter(Boolean)
  if(flags.length)el(profile,'div',flags.join('  '),'passportFlags')
  const mrzRange=range.replace(/\s+/g,'').replace(/–/g,'-')
  el(profile,'small',`SKYOBS<<PASSPORT<<${mrzRange}<<${rows.length}FL<<${totals.km||0}KM`,'passportMrz')
  if(totals.km){
    const dec=tr(',','.')
    const earth=(totals.km/40075).toFixed(2).replace('.',dec)
    const moon=(totals.km/384400*100).toFixed(1).replace('.',dec)
    el(profile,'small','≈ '+earth+' × '+tr('вокруг Земли','around Earth')+' · '+moon+'% '+tr('до Луны','to the Moon'),'passportOrbit')
  }
  el(profile,'small',tr('¹ Включая пересадки','¹ Including connections'))
  monthChart(parent,rows,months,future)
  showGeography(parent,rows,catalog,totals,analytics.rankings[0][1].size)
  showYearComparison(parent,rows)
  showTimes(parent,totals,analytics,rows,future)
  showEquipment(parent,rows,catalog.aircraft)
  showRankings(parent,rows,analytics,catalog)
}
