from pathlib import Path
import base64,hashlib,json,struct,sys,zipfile
root=Path(__file__).resolve().parents[1]
data=Path(sys.argv[1]) if len(sys.argv)>1 else root/'updates'
app=root/'app/src/main/assets'
envelope=(data/'manifest.json').read_bytes()
spec=json.loads(base64.b64decode(json.loads(envelope)['signed']))
assert spec['format']=='WifiMetroData1' and spec['revision']>0
names=['metro.wmap','tariffs.json','schedule.json','transfers.json','closures.json']
assert list(spec['files'])==names
bundle=bytearray(b'WM32'+struct.pack('>I',len(envelope))+envelope)
for name,meta in spec['files'].items():
 content=(data/name).read_bytes()
 assert len(content)==meta['bytes']<=4000000
 assert hashlib.sha256(content).hexdigest()==meta['sha256']
 bundle+=content
assert bundle==(data/f"WifiMetro-{spec['revision']}.wdata").read_bytes()
for name,asset in [('schedule.json','times.tsv'),('transfers.json','guide.tsv')]:
 assert json.loads((data/name).read_text(encoding='utf8'))==(app/asset).read_text(encoding='utf8').splitlines()
for name in ['tariffs.json','closures.json']:
 assert (data/name).read_bytes()==(app/name).read_bytes()
mapbytes=(data/'metro.wmap').read_bytes()
for name in ['metro.tsv','city.bin','OSM.txt','amenities.tsv']:
 n=struct.unpack('>I',mapbytes[:4])[0]
 if name=="amenities.tsv" and spec["revision"]>5:
  rows=mapbytes[4:4+n].decode().splitlines()
  assert all(row.split("\t",1)[0].isdigit() for row in rows)
  index=dict(row.split("\t",1) for row in rows)
  for line in (app/name).read_text(encoding="utf8").splitlines():
   i,text=line.split("\t",1)
   assert index[i].split("\\nОриентиры выходов от центра станции · ")[0]==text
 else:
  assert mapbytes[4:4+n]==(app/name).read_bytes()
 mapbytes=mapbytes[4+n:]
assert not mapbytes
apks=list((root/'app/build/outputs/apk/debug').glob('*.apk'))
assert len(apks)==5
for apk in apks:
 with zipfile.ZipFile(apk) as z:
  if len(sys.argv)==1 and spec['revision'] in (5,7):
   assert z.read('assets/offline.wdata')==bundle==(app/'offline.wdata').read_bytes()
  for name in ['rail.json','source_dates.json','map.pub','tariffs.json','closures.json','times.tsv','guide.tsv','metro.tsv','city.bin']:
   assert z.read('assets/'+name)==(app/name).read_bytes()
print("5 components + package + 5 APK asset checks OK")
