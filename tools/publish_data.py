"""Validate GitHub observations and build the same candidate on Windows and Linux."""
import base64, hashlib, io, json, math, os, re, struct, sys, time, urllib.request, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT/"app/src/main/assets"
NAMES = ["metro.wmap","tariffs.json","schedule.json","transfers.json","closures.json"]
TOPICS = ["stations","exits","fares","schedule","closures"]
API = "https://api.github.com/repos/FoxDoCX/WifiMetro/actions/"
KEY = "5c66b6a983a4c80824a480a993e6a3fb58729dd2388ecf983d2b1ee728c1c89f"

def require(ok, message):
    if not ok: raise ValueError(message)

def digest(b):
    return hashlib.sha256(b).hexdigest()

def encode(x):
    return json.dumps(x,ensure_ascii=False,separators=(",",":")).encode()

def block(b):
    return struct.pack(">I",len(b))+b

def fetch(path):
    req = urllib.request.Request(API+path,headers={"User-Agent":"WifiMetro-data"})
    req.add_unredirected_header("Authorization","Bearer "+os.environ["GH_TOKEN"])
    with urllib.request.urlopen(req,timeout=60) as res:
        require(res.url.startswith("https://"),"HTTPS required")
        data = res.read(40000001)
        require(len(data)<=40000000,"oversized artifact")
        return data

def evidence(topic, archive):
    with zipfile.ZipFile(io.BytesIO(archive)) as z:
        def read(name,limit):
            require(z.getinfo(name).file_size<=limit,"oversized report")
            return z.read(name)
        status = json.loads(read("status.json",32768))
        require(status["topic"]==topic and status["status"]=="live","stale source: "+topic)
        days = 10 if topic in ("schedule","exits") else 2
        require(-600<=time.time()-status["success"]<=days*86400,"expired: "+topic)
        raw = read(topic+".json",64000000)
        require(digest(raw)==status["sha256"],"report checksum mismatch")
        return json.loads(raw)

def reports(ids):
    chosen, result = [], {}
    for i,topic in enumerate(TOPICS):
        name = "travel-review-"+topic
        if ids:
            item = json.loads(fetch("artifacts/"+str(ids[i])))
        else:
            items = json.loads(fetch("artifacts?name="+name+"&per_page=50"))["artifacts"]
            item = max((a for a in items if not a["expired"] and a["workflow_run"]["head_branch"]=="main"),key=lambda a:a["id"])
        run = item["workflow_run"]
        require(item["name"]==name and run["head_branch"]=="main" and
                run["repository_id"]==run["head_repository_id"],"unexpected origin")
        source = json.loads(fetch("runs/"+str(run["id"])))
        require(source["path"]==".github/workflows/travel-data.yml" and source["conclusion"]=="success"
                and source["event"] in ("schedule","workflow_dispatch"),"report run not successful")
        chosen.append(item["id"])
        result[topic] = evidence(topic,fetch("artifacts/"+str(item["id"])+"/zip"))
    return chosen,result

def validate(topic,data):
    if topic=="fares":
        if "city" in data:
            require(1<=data["city"]<=data["suburb"]<=10000,"invalid zone prices")
        else: require(bool(data.get("amounts")),"no prices")
    if topic=="stations":
        require(len(data.get("stations",data.get("links",[])))>=100,"short directory")
    if topic=="closures":
        require(bool(data.get("news")),"no news")
    if topic=="schedule":
        pages = data.get("by_track",data)
        require(len(pages)>=40,"schedule coverage")
        for rows in pages.values():
            stamps = [s for row in rows for s in (row["first"],row["last"])] if isinstance(rows,list) else rows["times"]
            require(stamps and all(re.fullmatch(r"(?:[01]\d|2[0-3]):[0-5]\d",v) for v in stamps),"bad times")
    if topic in ("exits","city"):
        require(not data.get("remark") and len(data["elements"])>=100,"incomplete OSM")

def update_rates(files,price):
    rates=json.loads(files["tariffs.json"])
    rate=rates[-1]
    if "city" not in price or "suburb" not in price:
        require(all(rate[z] in price["amounts"] for z in ("city","suburb")),"unknown prices")
        return
    if "official" in price:
        require(price["official"]==[price["city"],price["suburb"]],"fare disagreement")
    if (price["city"],price["suburb"])==(rate["city"],rate["suburb"]): return
    import datetime as dt
    start=dt.date.fromisoformat(price["effective"]) if price.get("effective") else None
    require(start and start>dt.date.fromisoformat(rate["start"]),"fare date missing or outdated")
    require(price.get("official")==[price["city"],price["suburb"]],"fare disagreement")
    require(price.get("confirmed_by") in ("https://mosmetro.ru/mobile-app-screens/tariffs","https://old.mosgortrans.ru/passenger/fares/"),"unconfirmed fare change")
    require(all(type(price[z]) is int and .65<=price[z]/rate[z]<=1.5 for z in ("city","suburb")),"fare jump")
    require(len(rates)<100,"tariff limit")
    rates.append(dict(rate,start=start.isoformat(),city=price["city"],suburb=price["suburb"]))
    files["tariffs.json"]=encode(rates)

def update_closures(files,news,stops):
    import datetime as dt
    current=json.loads(files["closures.json"])
    by_name={}
    for key in stops: by_name.setdefault(key.split("/",1)[1],[]).append(key)
    for post in news["news"]:
        if not isinstance(post,dict) or not re.fullmatch(r"https://t.me/DtRoad/\d+",post.get("url","")): continue
        for event in post.get("events",[]):
            keys=by_name.get(event["name"],[])
            if len(keys)!=1: continue
            begin,end=(dt.datetime.strptime(event[k],"%d.%m.%Y") for k in ("start","end"))
            announced=dt.datetime.fromisoformat(post["date"]).date()
            if not (0<(end-begin).days<=60 and -30<=(begin.date()-announced).days<=90): continue
            def utc(date): return (date-dt.timedelta(hours=3)).strftime("%Y-%m-%dT%H:%M:%SZ")
            row={"station":keys[0],"from":utc(begin),"until":utc(end),"reason":"Закрытие · "+post["url"]}
            if any(x["station"]==keys[0] and x["from"]<row["until"] and row["from"]<x["until"] for x in current): continue
            current.append(row)
    require(len(current)<=2000,"too many closures")
    if current!=json.loads(files["closures.json"]): files["closures.json"]=encode(current)

def update_times(files,report):
    rows=json.loads(files["schedule.json"])
    changes=0
    sources={key.split("\t")[1]+"/"+key.split("\t")[2] for key in
             (ASSETS/"metro.tsv").read_text(encoding="utf8").splitlines() if key.count("\t")==6}
    for i,line in enumerate(rows):
        src,dst,*old,ref=line.split("\t")
        if not ref.isdigit() and "by_track" not in report: continue
        candidates=report.get(ref,{}).get("times",[])
        groups=[candidates[k:k+4] for k in range(0,len(candidates),4)]
        for url,tracks in report.get("by_track",{}).items():
            name=src.split("/",1)[1]
            if report.get("station_names",{}).get(url)!=name: continue
            if sum(1 for key in sources if key.split("/",1)[1]==name)!=1: continue
            for track in {r["track"] for r in tracks}:
                times=[r for r in tracks if r["track"]==track]
                if len(times)!=2 or {r["days"].replace("ё","е") for r in times}!={"четным","нечетным"}: continue
                even,odd=sorted(times,key=lambda r:r["days"].startswith("не"))
                groups.append([even["first"],odd["first"],even["last"],odd["last"]])
        if old in groups: continue
        def minutes(s): return int(s[:2])*60+int(s[3:])
        # Change one time only when the three other times uniquely identify a direction.
        matches=[g for g in groups if len(g)==4 and sum(a==b for a,b in zip(old,g))==3
                 and all(abs(minutes(a)-minutes(b))<=15 for a,b in zip(old,g))]
        if len(matches)!=1: continue
        g=matches[0]
        peers=[row.split("\t")[2:6] for row in rows if row.startswith(src+"\t")]
        if sum(sum(a==b for a,b in zip(other,g))>=3 for other in peers)!=1: continue
        rows[i]="\t".join([src,dst,*g,ref])
        changes+=1
    require(changes<=25,"excessive schedule changes")
    if changes: files["schedule.json"]=encode(rows)
    print("Timetable corrections:",changes)

def update_geometry(parts,locations,nodes):
    stations={}
    for node in nodes:
        tags=node.get("tags",{})
        if tags.get("railway") in ("station","halt") and tags.get("name"):
            stations.setdefault(tags["name"],[]).append(((node["lon"]-37.62)*62500,(55.755-node["lat"])*111000))
    rows=parts[0].decode().splitlines()
    labels=[r.split("\t")[2] for r in rows if r.count("\t")==6]
    diagram=bytearray(parts[1])
    pos=changes=0
    for index,name in enumerate(labels):
        record=rows[index].split("\t")
        x,y=map(int,record[3:5])
        px,py,n=struct.unpack_from(">ffH",diagram,pos)
        if labels.count(name)==1 and len(stations.get(name,[]))==len(locations.get(name,[]))==1:
            a,b=stations[name][0]
            h,k=locations[name][0]
            nx,ny=round(a/10),round(b/10)
            if math.hypot(a-h,b-k)<=35 and 6<=math.hypot(nx-x,ny-y)<=20:
                record[3:5]=[str(nx),str(ny)]
                rows[index]="\t".join(record)
                if record[1] not in ("5","11","14"):
                    struct.pack_into(">ff",diagram,pos,px+nx-x,py+ny-y)
                changes+=1
        pos+=10+n
    require(changes<=40,"excessive coordinate changes")
    if changes:
        parts[0]=("\n".join(rows)+"\n").encode()
        parts[1]=bytes(diagram)
    print("Station coordinate corrections:",changes)

def candidate(base,reviews):
    for k in TOPICS: validate(k,reviews[k])
    files = {n:(base/n).read_bytes() for n in NAMES}
    old = json.loads(base64.b64decode(json.loads((base/"manifest.json").read_bytes())["signed"]))
    require(old["format"]=="WifiMetroData1" and list(old["files"])==NAMES,"format")
    for n,b in files.items():
        require(digest(b)==old["files"][n]["sha256"] and len(b)==old["files"][n]["bytes"],"damaged base")
    update_rates(files,reviews["fares"])
    rate=json.loads(files["tariffs.json"])[-1]
    update_times(files,reviews["schedule"])
    locations = {}
    for s in reviews["stations"].get("stations",[]):
        if s["lat"] and s["lon"]:
            locations.setdefault(s["station"],[]).append(((s["lon"]-37.62)*62500,(55.755-s["lat"])*111000))
    gates = {}
    for node in reviews["exits"]["elements"]:
        tags = node.get("tags",{})
        if tags.get("railway") in ("subway_entrance","train_station_entrance") and tags.get("entrance")!="entrance":
            gates.setdefault(tags.get("ref"),[]).append(((node["lon"]-37.62)*62500,(55.755-node["lat"])*111000))
    parts = []
    remain = files["metro.wmap"]
    for _ in range(4):
        size = int.from_bytes(remain[:4],"big")
        require(0<size<=len(remain)-4,"invalid map section")
        parts.append(remain[4:4+size])
        remain = remain[4+size:]
    require(not remain,"trailing bytes")
    update_geometry(parts,locations,reviews['exits']['elements'])
    stops = {}
    for row in parts[0].decode().splitlines():
        cells = row.split("\t")
        if len(cells)==7:
            i,line,name,x,y,*_ = cells
            stops[line+"/"+name]=(int(i),name,int(x)*10,int(y)*10)
    update_closures(files,reviews['closures'],stops)
    bearings = {}
    for row in (ASSETS/"entrances.tsv").read_text(encoding="utf8").splitlines():
        key,ref,x,y = row.split("\t")
        if key not in stops or not re.fullmatch(r"\d{1,3}[а-яА-Яa-zA-Z]?",ref): continue
        i,name,sx,sy = stops[key]
        if not any(math.hypot(a-sx,b-sy)<350 for a,b in locations.get(name,[])): continue
        if not any(math.hypot(a-int(x),b-int(y))<12 for a,b in gates.get(ref,[])): continue
        dx,dy=int(x)-sx,int(y)-sy
        dist=math.hypot(dx,dy)
        if not 40<=dist<=750: continue
        direction = ["С","СВ","В","ЮВ","Ю","ЮЗ","З","СЗ"][round(math.atan2(dx,-dy)*4/math.pi)%8]
        bearings.setdefault(i,{}).setdefault(ref,set()).add(direction)
    require(len(bearings)>=200,"insufficient independent station and exit matches")
    marker = "Ориентиры выходов от центра станции · "
    amenities = {}
    for row in parts[3].decode().splitlines():
        i,info=row.split("\t",1)
        amenities[int(i)]=info
    for i,refs in bearings.items():
        labels = ["№"+ref+" "+next(iter(ds)) for ref,ds in refs.items() if len(ds)==1]
        if labels:
            info = [v for v in amenities.get(i,"").split("\\n") if v and not v.startswith(marker)]
            amenities[i]="\\n".join(info+[marker+", ".join(labels)])
    print("Cross-checked stations:",len(bearings),"; prices:",rate["city"],rate["suburb"])
    parts[3]="".join(str(i)+"\t"+v+"\n" for i,v in sorted(amenities.items())).encode()
    files["metro.wmap"]=b"".join(map(block,parts))
    changed = False
    for name,b in files.items():
        meta=old["files"][name]
        if digest(b)!=meta["sha256"]:
            changed=True
            meta.update(version=meta["version"]+1,bytes=len(b),sha256=digest(b))
    if changed: old["revision"]+=1
    require(sum(map(len,files.values()))<7900000 and max(map(len,files.values()))<=4000000,"size limit")
    return files,encode(old),changed

def proposal():
    items=json.loads(fetch("artifacts?name=travel-candidate&per_page=30"))["artifacts"]
    item=max((a for a in items if not a["expired"] and a["workflow_run"]["head_branch"]=="main"
              and a["workflow_run"]["head_repository_id"]==a["workflow_run"]["repository_id"]),key=lambda a:a["id"])
    run=json.loads(fetch("runs/"+str(item["workflow_run"]["id"])))
    require(run["path"]==".github/workflows/prepare-data.yml" and run["conclusion"]=="success","candidate not ready")
    with zipfile.ZipFile(io.BytesIO(fetch("artifacts/"+str(item["id"])+"/zip"))) as z:
        require(z.getinfo("ids").file_size<1024 and z.getinfo("proposal.json").file_size<32768,"proposal size")
        return json.loads(z.read("ids")),z.read("proposal.json")

def main():
    base=ROOT/"updates"
    key=ASSETS/"map.pub"
    require(digest(key.read_bytes())==KEY,"public key changed")
    signing = sys.argv[1]=="local"
    preparing = sys.argv[1]=="prepare"
    if signing:
        base=Path(sys.argv[2])
        ids,expected=proposal()
    elif preparing: ids=[]
    else: ids=json.loads(os.environ["REPORT_IDS"])
    if not preparing:
        require(len(ids)==len(TOPICS) and all(type(i)==int and i>0 for i in ids),"artifact ids")
    chosen,observations=reports(ids)
    files,body,changed=candidate(base,observations)
    if preparing:
        out=Path(sys.argv[2])
        (out/"proposal.json").write_bytes(body)
        (out/"ids").write_bytes(encode(chosen))
        status="Ready to sign" if changed else "No verified changes"
        print(status)
        if os.getenv("GITHUB_STEP_SUMMARY"):
            with open(os.environ["GITHUB_STEP_SUMMARY"],"a") as log:
                print(status, "· revision",json.loads(body)["revision"],file=log)
        return
    if signing:
        require(body==expected,"candidate differs from local recomputation")
        if not changed:
            print("No verified changes")
            return
        out=Path(sys.argv[2])
        (out/"body").write_bytes(body)
        (out/"ids").write_bytes(encode(chosen))
        return
    require(changed,"unchanged or replayed package")
    import subprocess
    signature=base64.b64decode(os.environ["SIGNATURE"],validate=True)
    sig=Path(os.environ["RUNNER_TEMP"])/"data.sig"
    sig.write_bytes(signature)
    subprocess.run(["openssl","dgst","-sha256","-keyform","DER","-verify",str(key),
                    "-signature",str(sig)],input=body,check=True)
    manifest=encode(dict(signed=base64.b64encode(body).decode(),signature=os.environ["SIGNATURE"]))
    revision=json.loads(body)["revision"]
    bundle=b"WM32"+block(manifest)+b"".join(files.values())
    for name,b in files.items(): (base/name).write_bytes(b)
    (base/"manifest.json").write_bytes(manifest)
    (base/("WifiMetro-"+str(revision)+".wdata")).write_bytes(bundle)
    print("Verified package",revision,digest(bundle))

if __name__=="__main__":
    main()
