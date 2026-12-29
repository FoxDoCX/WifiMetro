from pathlib import Path
import math

base = Path(__file__).resolve().parents[1]
assets = (base if (base/'app').is_dir() else base/'build/original-293')/'app/src/main/assets'
rows = [r.split('\t') for r in (assets/'metro.tsv').read_text(encoding='utf8').splitlines()]
stations = {r[1]+'/'+r[2]: int(r[0]) for r in rows if len(r)==7}
legs = {frozenset(map(int, r[:2])) for r in rows if len(r)==3}
seen, points = set(), {}
for chain in (assets/'diagram.txt').read_text(encoding='utf8').splitlines():
    previous = last = None
    for anchor in chain.split(';'):
        x, y, name = anchor.split(',', 2)
        point = float(x), float(y)
        assert all(map(math.isfinite,point)) and point != last, anchor
        if last:
            dx,dy = (abs(p-q) for p,q in zip(point,last))
            assert min(dx,dy,abs(dx-dy)) <= 1, (anchor,last)
        last = point
        if name == '-':
            assert previous
            continue
        line = name.split('/')[0]
        assert line not in {'5','11','14'} and name in stations, name
        assert points.setdefault(name,point) == point, name
        if previous:
            leg = frozenset((stations[previous],stations[name]))
            assert previous.startswith(line+'/') and leg in legs and leg not in seen, (previous,name)
            seen.add(leg)
        previous = name
    assert name != '-'
# Ring edges are drawn as circular arcs. Every other ride must have a dedicated track.
routes = {int(r[0]): r[1] for r in rows if len(r)==7}
rings = {'5','11','14'}
expected = {frozenset((a,b)) for a,b in legs if routes[a]==routes[b] and routes[a] not in rings}
assert seen == expected, (expected-seen, seen-expected)
assert set(points) == {key for key,i in stations.items() if routes[i] not in rings}
assert len(set(points.values())) == len(points)
print(len(points),'station anchors,', len(seen),'connected schematic legs')
