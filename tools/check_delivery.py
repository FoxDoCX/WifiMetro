"""Read-only verification. Never publishes, installs or executes downloaded packages."""
from pathlib import Path
import hashlib, json, os, re, subprocess, tempfile, urllib.request, base64
from publish_data import ASSETS,ROOT,KEY,digest,require,NAMES

CERT="5ef1906947a2b983e6b197f184eb2fa74f961e9cc8cf5df6af6fc5505d764c05"
API="https://api.github.com/repos/FoxDoCX/WifiMetro/releases"
def report(message):
    print(message)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"],"a",encoding="utf8") as out: print(message+"  ",file=out)

def verify(raw):
    public=ASSETS/"map.pub"
    require(digest(public.read_bytes())==KEY,"key changed")
    obj=json.loads(raw)
    body=base64.b64decode(obj["signed"],validate=True)
    with tempfile.TemporaryDirectory() as tmp:
        sig=Path(tmp)/"signature"
        sig.write_bytes(base64.b64decode(obj["signature"],validate=True))
        subprocess.run(["openssl","dgst","-sha256","-keyform","DER","-verify",str(public),
                        "-signature",str(sig)],input=body,check=True)
    return json.loads(body)

def profiles():
    path=ROOT/"updates/portals.wifi"
    if not path.exists():
        report("Wi-Fi · отдельный пакет не опубликован, используются встроенные профили")
        return
    require(0<path.stat().st_size<=32768,"profile size")
    data=verify(path.read_bytes())
    require(set(data)=={"format","revision","paths"} and data["format"]=="WifiMetroPortals1"
            and type(data["revision"]) is int and 0<data["revision"]<=2147483647,"profile revision")
    require(isinstance(data["paths"],list) and len(data["paths"])<=32,"path count")
    seen=set()
    for row in data["paths"]:
        city,path=row["city"],row["path"]
        require(set(row)=={"city","path"} and city in ("msk","spb"),"profile city")
        prefix="spb" if city=="spb" else "metro"
        require(re.fullmatch(r"/(?:"+prefix+r"/)?[a-z0-9_-]{1,32}",path) and path not in seen,"profile path")
        require(path not in ("/auth","/new","/spb","/metro","/spb/new") and
                path.split("/")[-1] not in ("identification","gapi","login","logout","init","check"),"reserved path")
        seen.add(path)
    report("Wi-Fi · подпись и пути проверены, версия "+str(data["revision"]))

def package():
    base=ROOT/"updates"
    manifest=(base/"manifest.json").read_bytes()
    feed=verify(manifest)
    require(feed["format"]=="WifiMetroData1" and list(feed["files"])==NAMES,"format")
    raw=b"WM32"+len(manifest).to_bytes(4,"big")+manifest
    for name,part in feed["files"].items():
        b=(base/name).read_bytes()
        require(digest(b)==part["sha256"] and len(b)==part["bytes"],"bad "+name)
        raw+=b
    require(raw==(base/f"WifiMetro-{feed['revision']}.wdata").read_bytes(),"wdata mismatch")
    report("Проверены подпись, пять компонентов и файл пакета №"+str(feed["revision"]))

def read(url,limit):
    require(url.startswith("https://"),"scheme")
    with urllib.request.urlopen(url,timeout=75) as res:
        data=res.read(limit+1)
        require(res.url.startswith("https://") and 0<len(data)<=limit,"download size")
        return data

def apks():
    release=json.loads(read(API+"/latest",500000))
    tag=release["tag_name"]
    require(not release["draft"] and not release["prerelease"] and re.fullmatch(r"v\d+(?:\.\d+){1,3}",tag),"release")
    assets={a["name"]:a for a in release["assets"]}
    def download(name,limit):
        asset=assets[name]
        url=asset["browser_download_url"]
        require(url=="https://github.com/FoxDoCX/WifiMetro/releases/download/"+tag+"/"+name,"asset URL")
        data=read(url,limit)
        require(asset["digest"]=="sha256:"+digest(data) and asset["size"]==len(data),"bad digest")
        return data
    checks={s.split()[-1]:s.split()[0].lower() for s in download("SHA256.txt",32768).decode("utf-8-sig").splitlines() if s.strip()}
    sdk=Path(os.environ["ANDROID_HOME"])/"build-tools"
    tools=max((p for p in sdk.iterdir() if re.fullmatch(r"\d+\.\d+\.\d+",p.name)),key=lambda p:tuple(map(int,p.name.split("."))))
    base=None
    with tempfile.TemporaryDirectory() as tmp:
        for i,abi in enumerate(["universal","armeabi-v7a","arm64-v8a","x86","x86_64"]):
            name=f"WifiMetro-{tag[1:]}-{abi}.apk"
            data=download(name,100000000)
            require(digest(data)==checks[name],"checksum mismatch")
            apk=Path(tmp)/name
            apk.write_bytes(data)
            cert=subprocess.check_output([tools/"apksigner","verify","--print-certs",apk],text=True)
            require(re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-f]+)",cert)==[CERT],"signer")
            meta=subprocess.check_output([tools/"aapt","dump","badging",apk],text=True,errors="replace")
            m=re.match(r"package: name='pw\.thedrhax\.mosmetro' versionCode='(\d+)' versionName='([^']+)'",meta)
            require(m and m[2]==tag[1:] and "application-debuggable" not in meta,"APK metadata")
            if base is None: base=int(m[1])
            require(base%10==0 and int(m[1])==base+i,"ABI code")
            report(name+" · подпись, SHA-256 и версия подтверждены")

if __name__=="__main__":
    package()
    profiles()
    apks()
