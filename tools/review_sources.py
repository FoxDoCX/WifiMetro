"""Read-only source review: no signing keys, writes only to a local report folder."""
from pathlib import Path
from html import unescape
import argparse, hashlib, json, re, time, urllib.parse, urllib.request
from urllib.error import HTTPError, URLError
import os, shutil, http.client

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
    with urllib.request.urlopen(req,timeout=35 if "overpass" in url else 10) as response:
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

def check(topic,folder,url):

    if topic in OSM:
        query = "[out:json][timeout:28];"+OSM[topic]
        payload = json.loads(get(url+"?"+urllib.parse.urlencode({"data":query})))
        if payload.get("remark") or not payload.get("elements"): raise ValueError("incomplete OSM response")
        save(folder,topic,payload)
        return {"objects":len(payload["elements"])}
    if topic=="schedule":
        stations = {}
        for row in (ASSETS/"times.tsv").read_text(encoding="utf8").splitlines():
            station,dest,*times,ref = row.split("\t")
            if ref.isdigit(): stations.setdefault(ref,[]).append((station,dest,times))
        checks = {}
        deadline = time.monotonic()+400
        for ref,rows in stations.items():
            if time.monotonic()>deadline: raise TimeoutError("schedule budget exceeded")
            time.sleep(1)
            page = url+"/"+ref
            try:
                text = plain(get(page))
                times = trains(text)
                if not times: raise ValueError("no train times")
                checks[ref] = {"url":page,"times":times,"review":[dest for _,dest,old in rows
                    if not any(old==times[i:i+4] for i in range(0,len(times),4))]}
            except HTTPError as e:
                if e.code!=404: raise
                raise ValueError("station page missing: "+ref) from e
        if not any("times" in v for v in checks.values()): raise ValueError("no valid schedule pages")
        save(folder,topic,checks)
        return {"review":sum(bool(d.get("review") or d.get("missing")) for d in checks.values()),"pages":len(checks)}
    html = get(url)
    text = plain(html)
    if len(text)<500 or "captcha" in text.lower(): raise ValueError("no accessible content")
    result = {"url":url,"sha256":hashlib.sha256(text.encode()).hexdigest()}
    if topic=="fares":
        result["amounts"] = fares(text)
        if not result["amounts"]: raise ValueError("prices unavailable")
        result["stored"] = [[r["city"],r["suburb"]] for r in json.loads((ASSETS/"tariffs.json").read_text(encoding="utf8"))]
    elif topic=="closures":
        result["news"] = sorted(set(re.findall(r'/(?:news/details|mostrans/all_news)/\d+',html)))
        if not result["news"]: raise ValueError("news links absent")
        result["keywords"] = len(re.findall("закрыт|огранич|приостанов",text,re.I))
    else:
        result["links"] = sorted(set(re.findall(r'/passengers/information/stations/\d+',html)))
        if not result["links"]: raise ValueError("station links absent")
        known = {r.split("\t")[-1] for r in (ASSETS/"times.tsv").read_text(encoding="utf8").splitlines()}
        result["without_times"] = [url for url in result["links"] if url.split("/")[-1] not in known]
    save(folder,topic,result)
    return result["sha256"]

GROUPS = {"daily":["fares","stations"],"weekly":["schedule","exits"],"monthly":["city"],"closures":["closures"]}
TOPICS = sum(GROUPS.values(),[])
PAIRS = {
    "fares":[WEB["fares"],"https://mosmetro.ru/mobile-app-screens/tariffs"],
    "closures":[WEB["closures"],"https://transport.mos.ru/mostrans/all_news"],
    "stations":[WEB["stations"],WEB["stations"].replace("://","://www.")],
    "schedule":[WEB["stations"],WEB["stations"].replace("://","://www.")],
}
for topic in OSM:
    PAIRS[topic] = ["https://overpass.kumi.systems/api/interpreter","https://overpass-api.de/api/interpreter"]

def snapshot(topic):
    name = dict(fares="tariffs.json",closures="closures.json",stations="metro.tsv",
                schedule="times.tsv",exits="entrances.tsv",city="city.bin")[topic]
    path = ASSETS/name
    raw = path.read_bytes()
    if not raw: raise RuntimeError("empty snapshot")
    if name.endswith(".json"):
        if not isinstance(json.loads(raw),list): raise RuntimeError("invalid snapshot")
    elif name.endswith(".tsv"):
        if "\t" not in raw.decode(): raise RuntimeError("invalid table")
    return path

def review(topic, folder, previous, now):
    folder.mkdir(parents=True,exist_ok=True)
    statefile = previous/"status.json"
    old = json.loads(statefile.read_text(encoding="utf8")) if statefile.exists() else {}
    if old and old["topic"] != topic: raise RuntimeError("wrong topic")
    errors = []
    dest = folder/(topic+".json")
    for i in range(4):
        if i: time.sleep(2**i)
        url = PAIRS[topic][i%2]
        try:
            result = check(topic,folder,url)
        except (URLError,TimeoutError,ConnectionError,http.client.HTTPException,ValueError) as exc:
            errors.append({"attempt":i+1,"url":url,"error":str(exc)[:160]})
            continue
        state = dict(topic=topic,status="live",source=url,success=now,failures=0,
                     sha256=hashlib.sha256(dest.read_bytes()).hexdigest(),result=result)
        break
    else:
        since = old.get("since",now)
        count = old.get("failures",0)+1
        state = dict(topic=topic,status="degraded",since=since,failures=count,
                     success=old.get("success"),alert=count>=2 and now-since>=86400)
        if state["success"]:
            src = previous/dest.name
            digest = hashlib.sha256(src.read_bytes()).hexdigest()
            if digest!=old["sha256"]: raise RuntimeError("snapshot checksum mismatch")
            shutil.copyfile(src,dest)
            state.update(source="last successful review",sha256=digest)
        else:
            src = snapshot(topic)
            shutil.copyfile(src,folder/src.name)
            state.update(source="bundled "+src.name)
    save(folder,"status",state)
    save(folder,"errors",errors)
    msg = f"{topic}: {state['status']} | {state['source']} | failed attempts: {len(errors)}"
    print(("::warning::" if state["status"]!="live" else "")+msg)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"],"a",encoding="utf8") as out:
            print(msg,file=out)
    return state

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("group",choices=[*GROUPS,*TOPICS,"all","test"])
    parser.add_argument("--out",type=Path,default=Path("review"))
    args = parser.parse_args()
    if args.group=="test":
        assert fares(plain("<b>75&nbsp;₽</b> 102 рубля <script>80 ₽</script>"))==[75,102]
        assert trains("Расписание работы станции 05:01 01:22 КОНТАКТЫ 00:00")==["05:01","01:22"]
        print("Source parsing OK")
        return
    topics = TOPICS if args.group=="all" else GROUPS.get(args.group,[args.group])
    for topic in topics:
        target = args.out if len(topics)==1 else args.out/topic
        review(topic,target,Path("previous")/topic,int(time.time()))

if __name__=="__main__": main()
