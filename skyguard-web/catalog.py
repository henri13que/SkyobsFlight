"""Build the web directory from the project's versioned Android assets."""
import csv, json, re
from pathlib import Path
base=Path(__file__).parent
src=base.parent/'app/src/main/assets'
def read(name):
    return (src/name).read_text(encoding='utf-8-sig')
regions=dict(row.split() for row in read('journal-continents.txt').splitlines() if row.strip())
aircraft=[row.split('\t') for row in read('journal-aircraft.tsv').splitlines() if row and not row.startswith('#')]
assert all(len(row)==3 for row in aircraft)
airports={}
for line in read('airport-registry-2026-12.txt').splitlines():
    if line.startswith('#') or not line: continue
    code,icao,name,city,country,lat,lon,_,zone,*rest=line.split('|')
    if re.fullmatch('[A-Z]{3}',code):
        airports[code]=[city,name,zone,float(lat),float(lon),icao,country,regions.get(code)]
airlines={}
defunct_iata=set()
active_iata=set()
for row in csv.DictReader(read('optd_airline_best_known_so_far.csv').splitlines(),delimiter='^'):
    if not row['pk'].startswith('air-') or not row['name']:continue
    code=row['2char_code']
    if row['validity_from']<='2026-12-19'<=(row['validity_to'] or '9999'):
        if code: active_iata.add(code)
        for key in [row['2char_code'],row['3char_code']]:
            if re.fullmatch('[A-Z0-9]{2,3}',key):airlines[key]=row['name']
    elif code and row['validity_to'] and row['validity_to']<'2026-12-19':
        defunct_iata.add(code)
defunct_only=defunct_iata-active_iata
for row in csv.DictReader(read('airline-registry-optd.csv').splitlines(),delimiter='^'):
    if row['iata_code'] in defunct_only: continue
    for key in [row['iata_code'],row['icao_code']]:
        if key and row['name']:airlines.setdefault(key,row['name'])
# Modern reused IATA codes missing from older OPTD snapshot.
for k,v in [('2S','Southwind Airlines'),('STW','Southwind Airlines')]:
    airlines[k]=v
lines=[list(map(lambda pt:[int(n)/10 for n in pt.split(',')],line.split()[1:]))
       for line in read('route-preview-borders.txt').splitlines() if line.startswith(('C ','B '))]
brands={}
for line in read('airline-brand-accents.txt').splitlines():
    if not line or line.startswith('#'): continue
    iata,icao,rgb,*_=line.split('|')
    if iata in ('4O','MNE') or icao=='MNE' or not re.fullmatch('[0-9A-Fa-f]{6}',rgb): continue
    color='#'+rgb.upper()
    if re.fullmatch('[A-Z0-9]{2}',iata): brands.setdefault(iata,[color])
    if re.fullmatch('[A-Z0-9]{3}',icao): brands.setdefault(icao,[color])
# Curated pairs matching Android CarrierPalette.kt & AviationRegistry.kt boarding passes.
for codes,pair in [
    (('W6','W4','W9','5W','WZZ','WMT','WUK','WAZ'),['#C6007E','#312782','wizzair']),
    (('FR','RK','RYR','RUK'),['#073590','#F1C933','ryanair']),
    (('TK','THY'),['#C70A0C','#FFFFFF','turkishairlines']),
    (('LH','DLH'),['#05164D','#FFAD00','lufthansa']),
    (('U2','EC','DS','EZY','EJU','EZS'),['#FF6600','#FFFFFF','easyjet']),
    (('QR','QTR'),['#5C0D34','#D5D5D5','qatarairways']),
    (('SU','AFL'),['#02458D','#FF8200','aeroflot']),
    (('EK','UAE'),['#D71921','#FFFFFF','emirates']),
    (('JU','ASL'),['#002E5D','#E3001F']),
    (('BA','BAW'),['#153D75','#EB2226']),
    (('S7','SBI'),['#99CA3C','#242B1E']),
]:
    for c in codes: brands[c]=pair
marks={}
for xml_file in sorted((base.parent/'app/src/logos/res/drawable').glob('sg_logo_*.xml')):
    name=xml_file.stem.removeprefix('sg_logo_')
    paths=re.findall(r'android:pathData="([^"]+)"',xml_file.read_text('utf8'))
    if paths: marks[name]=' '.join(paths)
ru={}
registry_kt=(base.parent/'app/src/main/java/com/skyguard/flight/AviationRegistry.kt').read_text('utf8')
for m in re.finditer(r'AirportEntry\(\s*"([A-Z0-9]{3})",\s*"[^"]*",\s*"([^"]+)",\s*"[^"]*",\s*"([^"]+)"',registry_kt):
    code,name_ru,city_ru=m.groups()
    ru[code]=[city_ru,name_ru]
# Major international hubs not yet listed in AviationRegistry.kt.
for code,city_ru,name_ru in [
    # Европа
    ('LHR','Лондон','Хитроу'),('LGW','Лондон','Гатвик'),('STN','Лондон','Станстед'),('LTN','Лондон','Лутон'),
    ('MAN','Манчестер','Манчестер'),('EDI','Эдинбург','Эдинбург'),('DUB','Дублин','Дублин'),
    ('CDG','Париж','Шарль-де-Голль'),('ORY','Париж','Орли'),('NCE','Ницца','Кот-д’Азур'),('LYS','Лион','Сент-Экзюпери'),('MRS','Марсель','Прованс'),
    ('AMS','Амстердам','Схипхол'),('BRU','Брюссель','Брюссель'),
    ('FRA','Франкфурт','Франкфурт'),('MUC','Мюнхен','Мюнхен'),('BER','Берлин','Бранденбург'),('DUS','Дюссельдорф','Дюссельдорф'),('HAM','Гамбург','Гамбург'),('CGN','Кёльн','Кёльн/Бонн'),
    ('ZRH','Цюрих','Цюрих'),('GVA','Женева','Женева'),('VIE','Вена','Швехат'),('PRG','Прага','Вацлав Гавел'),('BUD','Будапешт','Ференц Лист'),
    ('WAW','Варшава','Шопен'),('KRK','Краков','Краков'),('GDN','Гданьск','Гданьск'),('OTP','Бухарест','Отопени'),('SOF','София','София'),
    ('ATH','Афины','Элефтериос Венизелос'),('SKG','Салоники','Македония'),
    ('FCO','Рим','Фьюмичино'),('MXP','Милан','Мальпенса'),('LIN','Милан','Линате'),('BGY','Милан','Бергамо'),('VCE','Венеция','Марко Поло'),('NAP','Неаполь','Неаполь'),('BLQ','Болонья','Болонья'),
    ('MAD','Мадрид','Барахас'),('BCN','Барселона','Эль-Прат'),('AGP','Малага','Малага'),('ALC','Аликанте','Аликанте'),('PMI','Пальма','Пальма-де-Майорка'),('VLC','Валенсия','Валенсия'),('TFS','Тенерифе','Тенерифе Южный'),
    ('LIS','Лиссабон','Лиссабон'),('OPO','Порту','Порту'),
    ('CPH','Копенгаген','Каструп'),('ARN','Стокгольм','Арланда'),('OSL','Осло','Гардермуэн'),('HEL','Хельсинки','Вантаа'),('KEF','Рейкьявик','Кеблавик'),
    ('LCA','Ларнака','Ларнака'),('PFO','Пафос','Пафос'),('MLA','Мальта','Мальта'),
    ('ZAG','Загреб','Загреб'),('LJU','Любляна','Любляна'),('SPU','Сплит','Сплит'),('DBV','Дубровник','Дубровник'),('TIV','Тиват','Тиват'),('TIA','Тирана','Тирана'),('SKP','Скопье','Скопье'),('SJJ','Сараево','Сараево'),
    ('RIX','Рига','Рига'),('VNO','Вильнюс','Вильнюс'),('TLL','Таллин','Таллин'),('ESB','Анкара','Эсенбога'),('ADB','Измир','Аднан Мендерес'),
    # Северная и Центральная Америка
    ('JFK','Нью-Йорк','Джон Кеннеди'),('EWR','Нью-Йорк','Ньюарк'),('LGA','Нью-Йорк','Ла-Гуардия'),
    ('BOS','Бостон','Логан'),('IAD','Вашингтон','Даллес'),('DCA','Вашингтон','Рейган'),('PHL','Филадельфия','Филадельфия'),
    ('MIA','Майами','Майами'),('FLL','Форт-Лодердейл','Форт-Лодердейл'),('MCO','Орландо','Орландо'),('ATL','Атланта','Хартсфилд-Джексон'),
    ('ORD','Чикаго','О’Хара'),('MDW','Чикаго','Мидуэй'),('DFW','Даллас','Даллас/Форт-Уэрт'),('IAH','Хьюстон','Джордж Буш'),('DEN','Денвер','Денвер'),
    ('LAX','Лос-Анджелес','Лос-Анджелес'),('SFO','Сан-Франциско','Сан-Франциско'),('SAN','Сан-Диего','Сан-Диего'),('LAS','Лас-Вегас','Гарри Рид'),('SEA','Сиэтл','Сиэтл/Такома'),('PHX','Финикс','Скай-Харбор'),
    ('PDX','Портленд','Портленд'),('SLC','Солт-Лейк-Сити','Солт-Лейк-Сити'),('AUS','Остин','Остин-Бергстром'),('BNA','Нашвилл','Нашвилл'),('RDU','Роли','Роли-Дарем'),('ANC','Анкоридж','Тед Стивенс'),
    ('HNL','Гонолулу','Дэниел Иноуэ'),('OGG','Мауи','Кахулуи'),('KOA','Кона','Кона'),('LIH','Лихуэ','Лихуэ'),
    ('MSP','Миннеаполис','Миннеаполис/Сент-Пол'),('DTW','Детройт','Детройт'),('CLT','Шарлотт','Шарлотт'),
    ('YYZ','Торонто','Пирсон'),('YVR','Ванкувер','Ванкувер'),('YUL','Монреаль','Трюдо'),
    ('MEX','Мехико','Бенито Хуарес'),('CUN','Канкун','Канкун'),('HAV','Гавана','Хосе Марти'),('PUJ','Пунта-Кана','Пунта-Кана'),('PTY','Панама','Токумен'),
    # Ближний Восток и Африка
    ('TLV','Тель-Авив','Бен-Гурион'),('AMM','Амман','Королева Алия'),('RUH','Эр-Рияд','Король Халид'),('JED','Джидда','Король Абдул-Азиз'),('DMM','Даммам','Король Фахд'),
    ('BAH','Бахрейн','Бахрейн'),('KWI','Кувейт','Кувейт'),('MCT','Маскат','Маскат'),
    ('CMN','Касабланка','Мухаммед V'),('RAK','Марракеш','Менара'),('TUN','Тунис','Тунис-Карфаген'),
    ('ADD','Аддис-Абеба','Боле'),('NBO','Найроби','Джомо Кениата'),('CPT','Кейптаун','Кейптаун'),('JNB','Йоханнесбург','О. Р. Тамбо'),
    ('MRU','Маврикий','Сивусагур Рамгулам'),('SEZ','Сейшелы','Маэ'),('ZNZ','Занзибар','Абейд Амани Каруме'),
    # Азия и Тихоокеанский регион
    ('SIN','Сингапур','Чанги'),('KUL','Куала-Лумпур','Куала-Лумпур'),('HKG','Гонконг','Гонконг'),('MFM','Макао','Макао'),('TPE','Тайбэй','Таоюань'),
    ('ICN','Сеул','Инчхон'),('GMP','Сеул','Кимпхо'),('NRT','Токио','Нарита'),('HND','Токио','Ханэда'),('KIX','Осака','Кансай'),('CTS','Саппоро','Нью-Титосэ'),('FUK','Фукуока','Фукуока'),
    ('SGN','Хошимин','Таншоннят'),('HAN','Ханой','Нойбай'),('DAD','Дананг','Дананг'),('CXR','Нячанг','Камрань'),
    ('MNL','Манила','Ниной Акино'),('CGK','Джакарта','Сукарно-Хатта'),('DPS','Бали','Нгурах-Рай'),
    ('BOM','Мумбаи','Чатрапати Шиваджи'),('BLR','Бангалор','Кемпегоуда'),('MAA','Ченнаи','Ченнаи'),('CCU','Калькутта','Калькутта'),('GOI','Гоа','Даболим'),('GOX','Гоа','Мопа'),('KTM','Катманду','Трибхуван'),
    ('SZX','Шэньчжэнь','Баоань'),('CTU','Чэнду','Шуанлю'),('TFU','Чэнду','Тяньфу'),('CKG','Чунцин','Цзянбэй'),('XIY','Сиань','Сяньян'),('KMG','Куньмин','Чаншуй'),('HGH','Ханчжоу','Сяошань'),('NKG','Нанкин','Лукоу'),
    ('SYD','Сидней','Кингсфорд Смит'),('MEL','Мельбурн','Тулламарин'),('BNE','Брисбен','Брисбен'),('PER','Перт','Перт'),('AKL','Окленд','Окленд'),
    ('NAN','Нади','Нади'),('CXI','Киритимати','Кэссиди'),('PPT','Папеэте','Фааа'),('APW','Апиа','Фалеоло'),('TBU','Нукуалофа','Фуаамоту'),('GUM','Гуам','Гуам'),
    # Южная Америка
    ('GRU','Сан-Паулу','Гуарульюс'),('GIG','Рио-де-Жанейро','Галеан'),('EZE','Буэнос-Айрес','Эсейса'),('SCL','Сантьяго','Артуро Мерино Бенитес'),('BOG','Богота','Эль-Дорадо'),('LIM','Лима','Хорхе Чавес'),
]:
    if code in airports:
        ru.setdefault(code,[city_ru,name_ru])
(base/'catalog.json').write_text(json.dumps(dict(aircraft=aircraft,airports=airports,airlines=airlines,brands=brands,marks=marks,ru=ru,lines=lines),ensure_ascii=False,separators=(',',':')),encoding='utf8')
(base/'credits.txt').write_text('SkyObs · airport and airline directory, compact web adaptation.\n'+
    'Navigation icons QrCode2 and Domain (Outlined), adapted from Compose Material Icons to SVG. Copyright 2025 The Android Open Source Project. Apache License 2.0.\n'+
    'Route outlines: Natural Earth 1:110m, public domain, simplified. https://naturalearthdata.com/\n'+
    read('airport-data-sources.txt')+'\n'+read('aviation-registry-sources.txt').split('Airline display accents')[0],encoding='utf8')
print(len(airports),len(airlines),len(brands),len(marks),len(ru),len(lines))

# Compact ICAO resolver for SkyLink status replies. Ignore ambiguous identifiers.
def sky_link_codes(airports):
    ids={}
    for code,entry in airports.items():
        ident=entry[5]
        if re.fullmatch('[A-Z]{4}',ident or '') and re.fullmatch('[A-Z]{3}',code):
            ids[ident]=code if ident not in ids else None
    return ''.join(a+b for a,b in sorted(ids.items()) if b)

def sky_link_resolver(airports):
    names={}
    for code,entry in airports.items():
        name=' '.join(entry[1].lower().split())
        if len(name)>4:
            names[name]=code if name not in names else None
    unique={name:code for name,code in names.items() if code}
    return ("const skyLinkTitles="+json.dumps(unique,ensure_ascii=False,separators=(',',':'))+"\n"
            "export function skyLinkTitle(label){return Object.hasOwn(skyLinkTitles,label.toLowerCase())?skyLinkTitles[label.toLowerCase()]:null}\n"
            "let skyLinkIds\n"
            "export function skyLinkPort(raw){\n"
            "  const code=String(raw??'').trim().toUpperCase()\n"
            "  if(/^[A-Z]{3}$/.test(code))return airportZone(code)?code:null\n"
            "  if(!skyLinkIds){\n"
            "    const pairs='"+sky_link_codes(airports)+"'\n"
            "    skyLinkIds=new Map()\n"
            "    for(let i=0;i<pairs.length;i+=7)skyLinkIds.set(pairs.slice(i,i+4),pairs.slice(i+4,i+7))\n"
            "  }\n"
            "  return skyLinkIds.get(code)\n"
            "}\n")

# Time zones and ICAO aliases for the Pages Worker.
zones={}
for code,airport in airports.items(): zones.setdefault(airport[2],[]).append(code)
(base/'airport-zones.mjs').write_text(
    "// Generated by catalog.py. Do not edit.\n"
    "const zoneAirports={\n"+''.join(f"  '{zone}':'{''.join(sorted(codes))}',\n" for zone,codes in sorted(zones.items()) if zone)+"}\n"
    "let zoneByAirport\n"
    "export function airportZone(code){\n"
    "  if(!zoneByAirport){\n"
    "    zoneByAirport=new Map()\n"
    "    for(const [zone,codes] of Object.entries(zoneAirports))for(let i=0;i<codes.length;i+=3)zoneByAirport.set(codes.slice(i,i+3),zone)\n"
    "  }\n"
    "  return zoneByAirport.get(code)\n"
    "}\n"+sky_link_resolver(airports),'utf8')
