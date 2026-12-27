"""Read-only source review: no signing keys, writes only to a local report folder."""
from pathlib import Path
from html import unescape
import argparse, hashlib, json, re, time, urllib.parse, urllib.request
from urllib.error import HTTPError

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"
WEB = {
    "fares":"https://transport.mos.ru/mcd/about",
    "stations":"https://mosmetro.ru/passengers/information/stations",
    "closures":"https://mosmetro.ru/news",
}
BOX = "(55.32,36.95,56.15,38.45)"
OSM = {
    "exits":'node["railway"~"^(subway_entrance|train_station_entrance|station|halt)$"]'+BOX+';out body;',
    "city":'(way["waterway"~"^(river|canal)$"]'+BOX+';way["highway"~"^(motorway|trunk|primary)$"]'+BOX+';way["leisure"="park"]'+BOX+';);out geom;'
}
def get(url):
    req = urllib.request.Request(url,headers={"User-Agent":"WifiMetro-source-review/3.2"})
    with urllib.request.urlopen(req,timeout=65) as response:
        if not response.url.startswith("https://"): raise ValueError("non-HTTPS response")
        raw = response.read(32000001)
        if not 100 < len(raw) <= 32000000: raise ValueError("unexpected size")
        return raw.decode("utf-8")

def plain(html):
    text = re.sub(r"<(script|style)\b[^>]*>.*?</\1>"," ",html,flags=re.I|re.S)
    return " ".join(unescape(re.sub("<[^>]*>"," ",text)).split())

def fares(text):
    return sorted({int(v) for v in re.findall(r"\b(\d{2,4})\s*(?:руб|₽)",text)})

def trains(text):
    return re.findall(r"(?:[0-2]\d):[0-5]\d",text.partition("Расписание работы станции")[2].partition("КОНТАКТЫ")[0])

def save(folder,key,data):
    (folder/(key+".json")).write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding="utf8")

def check(topic,folder):
    if topic in OSM:
        query = "[out:json][timeout:45];"+OSM[topic]
        payload = json.loads(get("https://overpass.kumi.systems/api/interpreter?"+urllib.parse.urlencode({"data":query})))
        if payload.get("remark") or not payload.get("elements"): raise ValueError("incomplete OSM response")
        save(folder,topic,payload)
        return {"objects":len(payload["elements"])}
    if topic=="schedule":
        stations = {}
        for row in (ASSETS/"times.tsv").read_text(encoding="utf8").splitlines():
            station,dest,*times,ref = row.split("\t")
            if ref.isdigit(): stations.setdefault(ref,[]).append((station,dest,times))
        checks = {}
        for ref,rows in stations.items():
            time.sleep(1)
            url = "https://mosmetro.ru/passengers/information/stations/"+ref
            try:
                text = plain(get(url))
                times = trains(text)
                if not times: raise ValueError("no train times")
                checks[ref] = {"url":url,"times":times,"review":[dest for _,dest,old in rows
                    if not any(old==times[i:i+4] for i in range(0,len(times),4))]}
            except HTTPError as e:
                if e.code!=404: raise
                checks[ref] = {"missing":True}
            save(folder,topic,checks)
        return {"review":sum(bool(d.get("review") or d.get("missing")) for d in checks.values()),"pages":len(checks)}
    html = get(WEB[topic])
    text = plain(html)
    if len(text)<500 or "captcha" in text.lower(): raise ValueError("no accessible content")
    result = {"url":WEB[topic],"sha256":hashlib.sha256(text.encode()).hexdigest()}
    if topic=="fares":
        result["amounts"] = fares(text)
        if not result["amounts"]: raise ValueError("prices unavailable")
        result["stored"] = [[r["city"],r["suburb"]] for r in json.loads((ASSETS/"tariffs.json").read_text(encoding="utf8"))]
    elif topic=="closures":
        result["news"] = sorted(set(re.findall(r'/news/details/\d+',html)))
        if not result["news"]: raise ValueError("news links absent")
        result["keywords"] = len(re.findall("закрыт|огранич|приостанов",text,re.I))
    else:
        result["links"] = sorted(set(re.findall(r'/passengers/information/stations/\d+',html)))
        if not result["links"]: raise ValueError("station links absent")
        known = {r.split("\t")[-1] for r in (ASSETS/"times.tsv").read_text(encoding="utf8").splitlines()}
        result["without_times"] = [url for url in result["links"] if url.split("/")[-1] not in known]
    save(folder,topic,result)
    return result["sha256"]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("group",choices=["daily","weekly","monthly","closures","all","test"])
    parser.add_argument("--out",type=Path,default=Path("review"))
    args = parser.parse_args()
    if args.group=="test":
        assert fares(plain("<b>75&nbsp;₽</b> 102 рубля <script>80 ₽</script>"))==[75,102]
        assert trains("Расписание работы станции 05:01 01:22 КОНТАКТЫ 00:00")==["05:01","01:22"]
        print("Source parsing OK")
        return
    args.out.mkdir(parents=True,exist_ok=True)
    groups = {"daily":["fares","stations"],"weekly":["schedule","exits"],"monthly":["city"],"closures":["closures"]}
    problems = []
    for topic in (sum(groups.values(),[]) if args.group=="all" else groups[args.group]):
        try: print(topic,check(topic,args.out))
        except Exception as e: problems.append([topic,str(e)[:160]])
    save(args.out,"errors",problems)
    if problems: raise SystemExit("Incomplete evidence: see errors.json")
if __name__=="__main__": main()
