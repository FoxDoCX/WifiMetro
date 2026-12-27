from pathlib import Path
import math, struct
base=Path(__file__).resolve().parents[1]
root=(base if (base/'app').is_dir() else base/'build/original-293')/'app/src/main/assets'
rings={'5':(-15,0,296),'11':(-178,310,850),'14':(-10,-209,835)}
stations=[s.split('\t') for s in (root/'metro.tsv').read_text(encoding='utf8').splitlines() if s.count('\t')==6]
circles=exits=features=0
with (root/'city.bin').open('rb') as data:
    for station in stations:
        x,y,size=struct.unpack('>ffH',data.read(10))
        assert math.isfinite(x) and math.isfinite(y)
        if data.read(size).decode('utf8'):exits+=1
        if station[1] in rings:
            a,b,r=rings[station[1]]
            assert abs(math.hypot(x-a,y-b)-r)<0.01
            circles+=1
    while (kind:=data.read(1))!=b'!':
        assert kind and kind in b'PRHMW'
        n=struct.unpack('>H',data.read(2))[0]
        assert n>=2
        for point in struct.iter_unpack('>ffff',data.read(16*n)):
            assert all(math.isfinite(c) for c in point)
        features+=1
    assert not data.read() and circles==72 and exits>250 and features>8000
print(f'{circles} ring stops, {exits} exit records, {features} city features')
