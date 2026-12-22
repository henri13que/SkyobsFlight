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
export function timeline({departure,arrival}, now) {
  const before = now < departure
  const minutes = Math.ceil(((before ? departure : arrival) - now)/60000)
  return {
    label: before ? 'До вылета' : minutes > 0 ? 'До прилёта' : 'Время прилёта прошло',
    minutes: Math.max(0,minutes),
    progress: Math.max(0,Math.min(1,(now-departure)/(arrival-departure)))
  }
}
export function shareText(row, zone) {
  const f=flight(row)
  const fmt=new Intl.DateTimeFormat('ru-RU',{timeZone:zone,day:'2-digit',month:'2-digit',year:'numeric',hour:'2-digit',minute:'2-digit'})
  return [
    (row.demo?'Учебный пример · ':'')+f.number+' · '+f.from+' → '+f.to,
    'Вылет · '+fmt.format(f.departure),
    'Прилёт · '+fmt.format(f.arrival),
    'Часовой пояс · '+zone,
    f.terminal && 'Терминал прилёта · '+f.terminal,
    'SkyObs · '+(row.demo?'демонстрационные данные':row.updated?(row.source==='AeroDataBox'?'AeroDataBox':'OAG')+' · снимок на '+fmt.format(row.updated):'время введено вручную')
  ].filter(Boolean).join('\n')
}
