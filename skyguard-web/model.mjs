import {intlLocale,resolveLang,tr} from './i18n.mjs'
export function flight(input) {
  const {number, from, to, departure, arrival, terminal = ''} = input
  if (!/^[A-Z0-9]{2,3}\d{1,4}[A-Z]?$/.test(number) ||
      ![from,to].every(x => typeof x === 'string' && /^[A-Z]{3}$/.test(x)) || from === to ||
      typeof number !== 'string' || typeof terminal !== 'string' || !/^[A-Z0-9-]{0,6}$/.test(terminal) ||
      ![departure,arrival].every(x => Number.isSafeInteger(x) && x > 0 && x < 4102444800000) ||
      arrival <= departure || arrival - departure > 24*3600000) throw Error('flight')
  return {number,from,to,departure,arrival,terminal}
}
export function calendar(rows,now=Date.now()){
  if(!rows.length)throw Error('empty')
  const utc=t=>new Date(t).toISOString().replace(/[-:]/g,'').split('.')[0]+'Z'
  const events=rows.flatMap(input=>{
    const r=flight(input)
    return ['BEGIN:VEVENT','UID:'+r.number+'-'+r.from+'-'+r.to+'-'+r.departure+'@skyobs.local',
      'DTSTAMP:'+utc(now),'DTSTART:'+utc(r.departure),'DTEND:'+utc(r.arrival),
      'SUMMARY:'+r.number+' '+r.from+' - '+r.to,'LOCATION:'+r.from,
      ...(r.terminal?['DESCRIPTION:Arrival terminal '+r.terminal]:[]),'END:VEVENT']
  })
  return ['BEGIN:VCALENDAR','VERSION:2.0','PRODID:-//SkyObs//Flights//EN',...events,'END:VCALENDAR',''].join('\r\n')
}
export function timeline({departure,arrival}, now, english=false) {
  const lang=resolveLang(english)
  const t=(ru,en)=>tr(ru,en,lang)
  const before = now < departure
  const minutes = Math.ceil(((before ? departure : arrival) - now)/60000)
  return {
    label: before ? t('До вылета','Until departure') : minutes > 0 ? t('До прилёта','Until arrival') : t('Время прилёта прошло','Arrival time has passed'),
    minutes: Math.max(0,minutes),
    progress: Math.max(0,Math.min(1,(now-departure)/(arrival-departure)))
  }
}
export function shareText(row, zone, english=false) {
  const lang=resolveLang(english)
  const t=(ru,en)=>tr(ru,en,lang)
  const f=flight(row)
  const fmt=new Intl.DateTimeFormat(intlLocale(lang),{timeZone:zone,day:'2-digit',month:'2-digit',year:'numeric',hour:'2-digit',minute:'2-digit'})
  return [
    (row.demo?t('Учебный пример','Sample')+' · ':'')+f.number+' · '+f.from+' → '+f.to,
    t('Вылет','Departure')+' · '+fmt.format(f.departure),
    t('Прилёт','Arrival')+' · '+fmt.format(f.arrival),
    t('Часовой пояс','Time zone')+' · '+zone,
    f.terminal && t('Терминал прилёта','Arrival terminal')+' · '+f.terminal,
    'SkyObs · '+(row.demo?t('демонстрационные данные','demo data'):row.updated?(row.source||'OAG')+t(' · снимок на ',' · snapshot of ')+fmt.format(row.updated):t('время введено вручную','times entered manually'))
  ].filter(Boolean).join('\n')
}

// Saved lists are read one record at a time: a bad record is skipped, and its text is kept
// under "<key>-damaged" so the next save does not erase it.
export function salvage(text,accept){
  const rows=[],damaged=[]
  if(text==null||text==='')return {rows,damaged}
  let list
  try{list=JSON.parse(text)}catch{return {rows,damaged:[text]}}
  if(!Array.isArray(list))return {rows,damaged:list===null?[]:[text]}
  for(const item of list){
    let row=null
    try{row=accept(item)}catch{}
    if(row)rows.push(row)
    else damaged.push(JSON.stringify(item))
  }
  return {rows,damaged}
}
export const DAMAGED_PREVIEW_LIMIT = 50
const damagedKey=key=>key+'-damaged'
const damagedRawKey=key=>key+'-damaged-raw'
export function damagedRecords(key,storage=globalThis.localStorage){
  try{const list=JSON.parse(storage.getItem(damagedKey(key))||'[]');return Array.isArray(list)?list:[]}catch{return []}
}
export function damagedRawSnapshots(key,storage=globalThis.localStorage){
  try{const list=JSON.parse(storage.getItem(damagedRawKey(key))||'[]');return Array.isArray(list)?list:[]}catch{return []}
}
export function readStored(key,accept,storage=globalThis.localStorage){
  let text
  try{text=storage.getItem(key)}catch{return {rows:[],damaged:[],kept:false,overflow:false,totalDamaged:0,rawPreserved:false}}
  const result=salvage(text,accept)
  if(!result.damaged.length)return {...result,kept:true,overflow:false,totalDamaged:0,rawPreserved:false}
  const before=damagedRecords(key,storage)
  const uniqueIncoming=result.damaged.filter((x,i,all)=>!before.includes(x)&&all.indexOf(x)===i)
  const allUnique=[...before,...uniqueIncoming]
  const overflow=allUnique.length>DAMAGED_PREVIEW_LIMIT
  const preview=allUnique.slice(0,DAMAGED_PREVIEW_LIMIT)
  let previewSaved=false
  try{
    storage.setItem(damagedKey(key),JSON.stringify(preview))
    previewSaved=true
  }catch{
    return {...result,kept:false,overflow,totalDamaged:allUnique.length,rawPreserved:false}
  }
  if(overflow){
    // F09: Keep UI list capped at 50, preserve full raw original separately, and refuse automatic overwrite
    // (kept: false) so items beyond #50 are never silently dropped until exported locally.
    let rawPreserved=false
    try{
      const prevRaw=damagedRawSnapshots(key,storage)
      const nextRaw=text!=null&&!prevRaw.includes(text)?[...prevRaw,text]:prevRaw
      storage.setItem(damagedRawKey(key),JSON.stringify(nextRaw))
      rawPreserved=true
    }catch{
      rawPreserved=false
    }
    return {...result,kept:false,overflow:true,totalDamaged:allUnique.length,rawPreserved}
  }
  return {...result,kept:previewSaved,overflow:false,totalDamaged:allUnique.length,rawPreserved:false}
}

export function canSafelyOverwriteStored(key,accept,storage=globalThis.localStorage){
  const res=readStored(key,accept,storage)
  if(res.kept)return {ok:true,reason:null,overflow:false,damagedCount:res.damaged.length,totalDamaged:res.totalDamaged||0}
  return {
    ok:false,
    reason:res.overflow?'damaged_overflow':'damaged_unprotected',
    overflow:Boolean(res.overflow),
    damagedCount:res.damaged.length,
    totalDamaged:res.totalDamaged||res.damaged.length,
  }
}
