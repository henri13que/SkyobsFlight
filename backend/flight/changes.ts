type Event={actual:boolean,time:number}
type Update={number:string,from:string,to:string,status:string,terminal?:string,gate?:string,dep?:Event,arr?:Event}
export function snapshot(row:Update,previous:string|null){
  const old=previous?JSON.parse(previous):{}
  function choose(k:'dep'|'arr'){
    if(k==='arr'&&row.status==='Изменён маршрут')return null
    return old[k]?.actual&&!row[k]?.actual?old[k]:row[k]||old[k]||null
  }
  return JSON.stringify({status:row.status==='Статус не получен'&&old.status?old.status:row.status,
    terminal:row.terminal||old.terminal||'',gate:row.gate||old.gate||'',dep:choose('dep'),arr:choose('arr')})
}
export function describe(row:Update,value:string){
  const s=JSON.parse(value)
  const moment=(e:Event)=>e&&(e.actual?'факт ':'прогноз ')+new Date(e.time).toISOString().slice(0,16).replace('T',' ')+' UTC'
  return [row.number+' · '+row.from+' → '+row.to,s.status,s.gate&&'Выход '+s.gate,
    s.terminal&&'Терминал прилёта '+s.terminal,s.dep&&'Вылет · '+moment(s.dep),s.arr&&'Прилёт · '+moment(s.arr)].filter(Boolean).join('\n')
}
