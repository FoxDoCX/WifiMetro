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

HH = "https://api.hh.ru/metro/1"
VG = "https://vgorode.moscow/sitemap-metro.xml"
TG = "https://t.me/s/DtRoad?q="+urllib.parse.quote("метро")
PRICE = "https://troikarta.ru/tarify/"

# Independent position references, cross-checked against OSM station nodes
# 1994609835, 1994609794 and 6605207003. Never count the same source twice.
REFERENCES = {
    ("МЦД-3","Фабричная"):(55+34/60+22/3600,38+12/60+24/3600,"https://ru.wikipedia.org/wiki/Фабричная_(платформа)"),
    ("МЦД-3","Раменское"):(55.5655,38.2263,"https://ramenskoe.esbd.ru/zdvokzal"),
    ("МЦД-4","Чухлинка"):(55+44/60+2/3600,37+45/60+56/3600,"https://ru.wikipedia.org/wiki/Чухлинка_(платформа,_Горьковское_направление_МЖД)")
}

def coordinates(rows):
    invalid=unresolved=0
    for row in rows:
        lat,lon=row.get("lat"),row.get("lon")
        if all(type(x) in (int,float) for x in (lat,lon)) and 54<lat<57 and 35<lon<40: continue
        invalid+=1
        ref=REFERENCES.get((row["line"],row["station"]))
        if ref:
            row["lat"],row["lon"],row["reference"]=ref
        else:
            row["lat"]=row["lon"]=None
            unresolved+=1
    return dict(stations=len(rows),invalid_coordinates=invalid,recovered=invalid-unresolved,unresolved=unresolved)

def closure_events(text):
    import datetime as dt
    months="января февраля марта апреля мая июня июля августа сентября октября ноября декабря".split()
    date=r"(\d{1,2}\.\d{1,2}\.\d{4}|\d{1,2} (?:"+"|".join(months)+r") \d{4}(?: года)?)"
    def parse(value):
        if "." in value: return dt.datetime.strptime(value,"%d.%m.%Y").date()
        d,m,y,*_=value.lower().split()
        return dt.date(int(y),months.index(m)+1,int(d))
    station=r'станция (?:метро )?[«"]([^»"]{1,70})[»"]'
    period=r"с "+date+r" (до|по) "+date
    action=r"(?:будет закрыта|закрыта|не будет работать)"
    events=[]
    for sentence in re.split(r"(?<=[.!?])\s+",text):
        line=sentence.strip(" .!?")
        match=re.fullmatch(station+" "+action+" "+period,line,re.I)
        if match:
            name,start,kind,end=match.groups()
        else:
            match=re.fullmatch(period+" "+station+" "+action,line,re.I)
            if not match: continue
            start,kind,end,name=match.groups()
        try:
            first=parse(start)
            last=parse(end)+dt.timedelta(days=int(kind.lower()=="по"))
        except (OverflowError,ValueError): continue
        if 0<(last-first).days<=60:
            events.append(dict(name=name,start=first.strftime("%d.%m.%Y"),end=last.strftime("%d.%m.%Y")))
    return events

def closure_candidate(text):
    return bool(re.search(r"(?:станци[яиюй]|участ(?:ок|ка|ке)|движени[ея] поездов|вестибюл|выход №).{0,75}(?:закрыт|не работа|не будет работа|ограничено|приостановлено)|(?:закроют|закрыт[аы]?|нет движения|не будет движения|приостановлено движение).{0,50}(?:станци|участ|поезд|лини)",text,re.I))

OFFICIAL="https://mosmetro.ru/mobile-app-screens/tariffs"
BUS="https://old.mosgortrans.ru/passenger/fares/"
def fare_evidence(text):
    from datetime import datetime
    date=re.search(r'С (\d\d\.\d\d\.\d{4}) стоимость разовой поездки по «Кошельку» в Москве составляет (\d+) ₽',text)
    result={}
    if date: result["effective"]=datetime.strptime(date[1],"%d.%m.%Y").date().isoformat()
    for url,pattern in [(BUS,r'Кошел[её]к.{0,50}Центральная.{0,20}Пригород.{0,75}1 поездка \+ (\d+) ₽ (\d+) ₽'),
                        (OFFICIAL,r'1 поездка (\d+) ₽ 1 поездка Пригород (\d+) ₽')]:
        try: pair=re.search(pattern,plain(get(url)),re.I)
        except (URLError,TimeoutError,ConnectionError,http.client.HTTPException,ValueError):
            continue
        if pair:
            result.update(confirmed_by=url,official=[int(pair[1]),int(pair[2])])
            break
    return result

def station_pages(links):
    # Two in flight at most. Respect the provider's rate limits.
    from concurrent.futures import ThreadPoolExecutor
    def read(link):
        time.sleep(.55)
        try: return get(link)
        except HTTPError as exc:
            if exc.code==429: raise
        except (URLError,TimeoutError,ConnectionError,http.client.HTTPException,ValueError):
            pass
    with ThreadPoolExecutor(2) as pool:
        for i in range(0,len(links),2):
            batch=links[i:i+2]
            yield from zip(batch,pool.map(read,batch))

def reserve(topic,folder,url):
    html = get(url)
    if url==HH:
        city = json.loads(html)
        if city.get("name")!="Москва": raise ValueError("wrong city")
        rows = [{"line":line["name"],"station":s["name"],"lat":s["lat"],"lon":s["lng"]}
                for line in city["lines"] for s in line["stations"]]
        result=coordinates(rows)
        if len(rows)-result["invalid_coordinates"]<200:
            raise ValueError("incomplete Moscow feed")
        data = {"stations":rows}
    elif url==TG:
        posts = []
        for num,block in re.findall(r'data-post="DtRoad/(\d+)"(.*?)(?=data-post="DtRoad/|\Z)',html,re.S):
            date = re.search(r'<time datetime="([^"]+)"',block)
            message = re.search(r'js-message_text"[^>]*>(.*?)</div>',block,re.S)
            if not date or not message: continue
            text = plain(message[1])
            if re.search("метро|лини[ия]|станци",text,re.I):
                posts.append({"events":closure_events(text),"date":date[1],"url":"https://t.me/DtRoad/"+num,
                              "candidate":closure_candidate(text) or bool(closure_events(text))})
        if not posts: raise ValueError("no transport announcements")
        data = {"news":posts}
        result = {"posts":len(posts),"manual":[p["url"].split("/")[-1] for p in posts if p["candidate"] and not p["events"]],"events":sum(len(p["events"]) for p in posts),"candidates":sum(p["candidate"] for p in posts),"latest":max(p["date"] for p in posts)}
    elif url==PRICE:
        text = plain(html)
        city = re.search(r'по «Кошельку» в Москве составляет (\d+) ₽',text)
        suburb = re.search(r'МЦД в зоне «Пригород»[^₽]{0,80}? (\d+) ₽',text)
        if not city or not suburb: raise ValueError("wallet zones missing")
        result = {"city":int(city[1]),"suburb":int(suburb[1])}
        data = dict(result,**fare_evidence(text),stored=json.loads((ASSETS/"tariffs.json").read_text(encoding="utf8"))[-1])
        result.update(unconfirmed=data.get("official")!=[data["city"],data["suburb"]],
                      confirmed_by=data.get("confirmed_by"),official=data.get("official"))
    else:
        links = sorted(set(re.findall(r'<loc>(https://vgorode\.moscow/transport/metro/[a-z0-9-]+)</loc>',html)))
        if len(links)<200: raise ValueError("incomplete directory")
        if topic=="stations":
            data = {"links":links}
            result = {"links":len(links)}
        else:
            pages,missing,names,hours = {},[],{},{}
            for link,page in station_pages(links):
                if page is None:
                    missing.append(link)
                    if len(missing)>=10: raise ValueError("station pages unavailable")
                    continue
                text=plain(page)
                opened=re.search(r"Ежедневно ([012]\d:[0-5]\d) ([012]\d:[0-5]\d)",text)
                if opened: hours[link]=list(opened.groups())
                rows = track_times(text)
                if rows:
                    pages[link]=rows
                    title=re.search(r"<h1[^>]*>Станция метро ([^<]+)</h1>",page)
                    if title: names[link]=unescape(title[1]).strip()
            if len(pages)<50: raise ValueError("insufficient train times")
            if len(names)<len(pages)*.9: raise ValueError("station names missing")
            result = {"stations":len(pages),"named":len(names),"hours":len(hours),"directory":len(links),"failed":len(missing)}
            data = {"by_track":pages,"station_names":names,"opening_hours":hours,"failed":missing}
    save(folder,topic,dict(data,source=url))
    return result

def track_times(text):
    clock = r'([012]\d:[0-5]\d)'
    pattern = r'По ((?:не)?ч[её]тным) дням, путь (\d+) '+(" ".join([clock]*4))
    return [dict(days=d,track=n,first=f,last=l) for d,n,_,_,f,l in re.findall(pattern,text,re.I)]

def check(topic,folder,url):
    if url in (PRICE,VG,TG,HH): return reserve(topic,folder,url)

    if topic in OSM:
        query = "[out:json][timeout:28];"+OSM[topic]
        payload = json.loads(get(url+"?"+urllib.parse.urlencode({"data":query})))
        if payload.get("remark") or len(payload.get("elements",[]))<100: raise ValueError("incomplete OSM response")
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
    return {"unconfirmed":True,"reason":"Only a directory or a list of amounts was available"}

GROUPS = {"daily":["fares","stations"],"weekly":["schedule","exits"],"monthly":["city"],"closures":["closures"]}
TOPICS = sum(GROUPS.values(),[])
PAIRS = {
    "fares":[PRICE,WEB["fares"],PRICE,"https://mosmetro.ru/mobile-app-screens/tariffs"],
    "closures":[TG,WEB["closures"],TG,"https://transport.mos.ru/mostrans/all_news"],
    "stations":[HH,WEB["stations"],HH,VG],
    "schedule":[VG,WEB["stations"]],
}
for topic in OSM:
    PAIRS[topic] = ["https://overpass-api.de/api/interpreter",
                    "https://overpass.private.coffee/api/interpreter",
                    "https://overpass.kumi.systems/api/interpreter",
                    "https://overpass-api.de/api/interpreter"]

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
        url = PAIRS[topic][i%len(PAIRS[topic])]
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
    if "result" in state: print("Evidence:",str(state["result"])[:220])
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
