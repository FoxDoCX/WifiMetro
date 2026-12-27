from pathlib import Path
import struct,zipfile
from collections import defaultdict
base=Path(__file__).resolve().parents[1]
assets=(base if (base/'app').exists() else base/'build/original-293')/'app/src/main/assets'
rows=[r.split('\t') for r in (assets/'metro.tsv').read_text(encoding='utf8').splitlines()]
stations=[r for r in rows if len(r)==7]
tracks=defaultdict(set)
expected=defaultdict(set)
with (assets/'city.bin').open('rb') as data:
 for i,s in enumerate(stations):
  size=struct.unpack('>ffH',data.read(10))[2]
  expected[i].update(filter(None,data.read(size).decode().split(', ')))
assert [i for i in expected if not expected[i]]==[306,373]
for r in rows:
 if len(r)!=3:continue
 a,b,_=map(int,r)
 if stations[a][1]==stations[b][1]:
  tracks[a].add(b);tracks[b].add(a)
 else:
  expected[a].add('@'+str(b));expected[b].add('@'+str(a))
guide={}
for line in (assets/'guide.tsv').read_text().splitlines():
 a,b,*groups=line.split('\t')
 key=int(a),int(b)
 assert key not in guide
 g=guide[key]={}
 for group in groups:
  zone,items=group.split(':')
  assert zone in 'FBMCU'
  for item in items.split(','):
   assert item not in g
   g[item]=zone
 assert set(g)==expected[int(a)]
assert set(guide)=={(a,b) for a in tracks for b in tracks[a]}
flip=dict(F='B',B='F',M='M',C='C',U='U')
for a,neighbors in tracks.items():
 if len(neighbors)==2:
  b,c=neighbors
  assert guide[a,b]=={k:flip[v] for k,v in guide[a,c].items()}
assert guide[8,9]['@133']==guide[9,8]['@38']=='C'
print(len(guide),'arrivals,',sum(x.startswith('@') for g in expected.values() for x in g),'directed transfers,',sum(x=='U' for g in guide.values() for x in g.values()),'unknown car assignments')
for apk in (base/'app/build/outputs/apk/debug').glob('*.apk'):
 with zipfile.ZipFile(apk) as z:
  for name in ['guide.tsv','metro.tsv','city.bin','amenities.tsv','map.pub','times.tsv']:
   assert z.read('assets/'+name)==(assets/name).read_bytes()
 print(apk.name,'offline data OK')

keys={s[1]+"/"+s[2]:int(s[0]) for s in stations}
seen=set()
for row in (assets/"times.tsv").read_text(encoding="utf8").splitlines():
 a,b,f1,f2,l1,l2,source=row.split("\t")
 assert keys[b] in tracks[keys[a]] and (a,b) not in seen
 assert source and all(len(t)==5 and t[2]==":" and 0<=int(t[:2])<24 and 0<=int(t[3:])<60 for t in [f1,f2,l1,l2])
 seen.add((a,b))
assert ("1/Лубянка","1/Охотный ряд") in seen
assert guide[132,131]["@37"]=="C" and guide[88,89]["@5"]=="C"
print(len(seen),"verified directional records")

# 3.3 offline exit coordinates and packaged data
coords = (assets/'entrances.tsv').read_bytes()
keys = {s[1]+'/'+s[2] for s in stations}
locations = set()
for line in coords.decode().splitlines():
 key,ref,x,y = line.split('\t')
 assert key in keys and ref and abs(int(x))<150000 and abs(int(y))<150000
 locations.add(key)
assert len(locations)>=400
for apk in (base/'app/build/outputs/apk/debug').glob('*.apk'):
 with zipfile.ZipFile(apk) as z:
  assert z.read('assets/entrances.tsv')==coords
print('Exit coordinates',len(coords.splitlines()),'stations',len(locations))
