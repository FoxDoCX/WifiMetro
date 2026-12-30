"""Separate per-track timetables from dated rail departure boards and opening hours."""
from pathlib import Path
import json, re, sys, time
from html import unescape

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
RAIL = "https://xn--90aiim0b.xn--80aswg/elektrichki/"

def norm(name):
    return name.lower().replace("ё","е").replace("–","-").strip()

def lines():
    result = {}
    for row in (ASSETS/"metro.tsv").read_text(encoding="utf8").splitlines():
        cells = row.split("\t")
        if len(cells)==7:
            code, name = cells[1:3]
            result.setdefault(norm(name),[]).append(code+"/"+name)
    return result

ALIASES = {
    "Москва (Курский вокзал)":"Курская",
    "Москва (Белорусский вокзал)":"Белорусская",
    "Москва (Савёловский вокзал)":"Савёловская",
    "Матвеевская":"Матвеевское",
    "Люберцы 1":"Люберцы",
}

def rail_links(fetch):
    index = lines()
    links = {}
    for code in ["14","D1","D2","D3","D4"]:
        path = "mtsk" if code=="14" else "mtsd-"+code[1]
        page=fetch(RAIL+"regiony/moskva/"+path+"/")
        for slug,name in re.findall(r'/elektrichki/stantsii/([a-z0-9-]+)/","name":"([^"]+)"',page):
            label=unescape(name).removesuffix(", МЦК")
            canonical=ALIASES.get(label,label.partition(" (")[0])
            for key in index.get(norm(canonical),[]):
                if key.startswith(code+"/"):
                    links.setdefault(key,set()).add(slug)
        time.sleep(.4)
    # Two additional branches indexed only as radial services. Exclude
    # the unrelated Malino station on the Paveletsky line.
    for line,key,slug in [("leningradskoe","D3/Левобережная","levoberezhnaya"),
                          ("kievskoe","D4/Новопеределкино","novoperedelkino")]:
        page=fetch(RAIL+"regiony/moskva/"+line+"/")
        if "/elektrichki/stantsii/"+slug+"/" in page:
            links.setdefault(key,set()).add(slug)
        time.sleep(.4)
    return {k:next(iter(v)) for k,v in links.items() if len(v)==1}

def supplement(report,links):
    index = lines()
    data = {k:{"rail":v} for k,v in links.items()}
    for url,tracks in report.get("by_track",{}).items():
        keys = index.get(norm(report["station_names"].get(url,"")),[])
        if len(keys)!=1 or keys[0].startswith("D"): continue
        dest = data.setdefault(keys[0],{})
        for track in sorted({t["track"] for t in tracks}):
            rows = [t for t in tracks if t["track"]==track]
            pairs = {norm(r["days"]):r["first"]+" – "+r["last"] for r in rows}
            if len(rows)==2 and set(pairs)=={"четным","нечетным"}:
                even,odd=pairs["четным"],pairs["нечетным"]
                dest.setdefault("tracks",[]).append("Путь "+track+" · "+(even if even==odd else "чёт. "+even+" · нечёт. "+odd))
    return {k:v for k,v in data.items() if v}

if __name__=="__main__":
    from review_sources import get
    source=json.loads(Path(sys.argv[1]).read_bytes())
    result=supplement(source,rail_links(get))
    if sum("rail" in v for v in result.values())<80 or sum("tracks" in v for v in result.values())<100:
        raise SystemExit("incomplete directory")
    (ASSETS/"rail.json").write_text(json.dumps(result,ensure_ascii=False,sort_keys=True),encoding="utf8")
