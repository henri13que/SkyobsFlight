"""Refresh the shared stats atlas from the bundled snapshots, without network requests."""
import csv
from pathlib import Path
from math import cos, radians

root = Path(__file__).parent / 'src/main/assets'
with (root / 'ourairports-airports.csv').open(encoding='utf-8-sig') as stream:
    rows = [r for r in csv.DictReader(stream) if r['continent']]
index = {r['iata_code']: r['continent'] for r in rows if r['iata_code']}
by_id = {r['ident']: r for r in rows}
by_code = {r['iata_code']: r for r in rows if r['iata_code']}
places = [(float(r['latitude_deg']),float(r['longitude_deg']),r['continent']) for r in rows]
nearby = 0
for row in (root / 'airport-registry-2026-12.txt').read_text(encoding='utf-8-sig').splitlines():
    if not row or row.startswith('#'):
        continue
    code,icao,_,_,_,x,y,*_ = row.split('|')
    if not code:
        continue
    lat,lon = float(x),float(y)
    def distance(point):
        return (lat-point[0])**2 + (cos(radians(lat)) * ((lon-point[1]+180)%360-180))**2
    for ref in (by_id.get(icao),by_code.get(code)):
        if ref and distance((float(ref['latitude_deg']),float(ref['longitude_deg']))) < .25:
            index[code] = ref['continent']
            break
    else:
        # Older or reassigned IATA codes. Use nearby airfields only when they agree.
        close = sorted((distance(p),p[2]) for p in places if abs(p[0]-lat)<3 and distance(p)<9)[:3]
        if close and len({p[1] for p in close}) == 1:
            index[code] = close[0][1]
            nearby += 1
        else:
            index.pop(code, None)
# Explicit atlas grouping for the five ambiguous places in the December snapshot.
# Magdagachi / Amur, Hellinikon / Athens, Neftekamsk west of the Urals, two New Guinea airfields.
index.update(GDG='AS', HEW='EU', NEF='EU', UBR='OC', WAR='OC')
result = ''.join(code+' '+r+'\n' for code,r in sorted(index.items()) if len(code)==3)
(root / 'journal-continents.txt').write_bytes(result.encode())
print(len(result.splitlines()), 'IATA regions, including',nearby,'by nearby airfields')
