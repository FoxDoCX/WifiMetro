"""Read-only branch rehearsal. No production artifact, key or ref writes."""
import json, os, math
from publish_data import ROOT,TOPICS,fetch,require,evidence,candidate

def main():
    branch=os.environ["GITHUB_REF_NAME"]
    require(branch!="main","only a test branch")
    reviews={}
    for topic in TOPICS+["city"]:
        name="travel-review-"+topic
        items=json.loads(fetch("artifacts?name="+name+"&per_page=50"))["artifacts"]
        item=max((i for i in items if not i["expired"] and i["workflow_run"]["head_branch"]==branch),key=lambda i:i["id"])
        run=json.loads(fetch("runs/"+str(item["workflow_run"]["id"])))
        require(run["path"]==".github/workflows/travel-data.yml" and run["conclusion"]=="success" and
                run["head_repository"]["id"]==run["repository"]["id"] and run["event"]=="workflow_dispatch","unexpected review")
        reviews[topic]=evidence(topic,fetch("artifacts/"+str(item["id"])+"/zip"))
        print(topic,item["id"])
    for row in reviews["stations"].get("stations",[]):
        if not row.get("reference"): continue
        distances=[math.hypot((n["lat"]-row["lat"])*111000,(n["lon"]-row["lon"])*62500)
                   for n in reviews["exits"]["elements"] if n.get("tags",{}).get("name")==row["station"]
                   and n["tags"].get("railway") in ("station","halt")]
        require(distances and min(distances)<100,"unverified station "+row["station"])
        print(row["station"],round(min(distances)),"m from OSM")
    from rail_coverage import supplement,rail_links
    from review_sources import get
    rail=supplement(reviews["schedule"],rail_links(get))
    for line in ("D1","D2","D3","D4","14"):
        covered=sum("rail" in row for key,row in rail.items() if key.startswith(line+"/"))
        require(covered>0,"missing railway "+line)
        print(line,"board links",covered)
    require(sum("tracks" in row for row in rail.values())>=100,"low track coverage")
    files,body,changed=candidate(ROOT/"updates",reviews)
    print("Dry run",json.loads(body)["revision"],"changed",changed)

if __name__=="__main__": main()
