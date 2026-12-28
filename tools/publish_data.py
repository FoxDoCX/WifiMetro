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

def candidate(base,reviews):
    for k in TOPICS: validate(k,reviews[k])
    files = {n:(base/n).read_bytes() for n in NAMES}
    old = json.loads(base64.b64decode(json.loads((base/"manifest.json").read_bytes())["signed"]))
    require(old["format"]=="WifiMetroData1" and list(old["files"])==NAMES,"format")
    for n,b in files.items():
        require(digest(b)==old["files"][n]["sha256"] and len(b)==old["files"][n]["bytes"],"damaged base")
    # Never guess fare effective dates, closure intervals or train directions.
    rate = json.loads(files["tariffs.json"])[-1]
    price = reviews["fares"]
    for zone in ("city","suburb"):
        require(price.get(zone)==rate[zone] if zone in price else rate[zone] in price["amounts"],"fare disagreement: manual review")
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
    stops = {}
    for row in parts[0].decode().splitlines():
        cells = row.split("\t")
        if len(cells)==7:
            i,line,name,x,y,*_ = cells
            stops[line+"/"+name]=(int(i),name,int(x)*10,int(y)*10)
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

def main():
    base=ROOT/"updates"
    key=ASSETS/"map.pub"
    require(digest(key.read_bytes())==KEY,"public key changed")
    signing = sys.argv[1]=="prepare"
    ids=[] if signing else json.loads(os.environ["REPORT_IDS"])
    if not signing:
        require(len(ids)==len(TOPICS) and all(type(i)==int and i>0 for i in ids),"artifact ids")
    chosen,observations=reports(ids)
    files,body,changed=candidate(base,observations)
    if signing:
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
