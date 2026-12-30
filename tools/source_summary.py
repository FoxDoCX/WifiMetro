"""Show missing evidence separately from a valid cache."""
from publish_data import fetch
import datetime as dt
import io,json,os,zipfile

def main():
    run=os.environ["GITHUB_RUN_ID"]
    items=json.loads(fetch("runs/"+run+"/artifacts?per_page=100"))["artifacts"]
    reports={a["name"]:a["id"] for a in items}
    with open(os.environ["GITHUB_STEP_SUMMARY"],"a",encoding="utf8") as out:
        print("## Источники данных\n|Раздел|Состояние|Проверено, МСК|Результат|\n|---|---|---|---|",file=out)
        for topic in json.loads(os.environ["TOPICS"]):
            id=reports.get("travel-review-"+topic)
            if not id:
                print(f"|{topic}|🔴 Нет отчёта|—|Проверьте журнал|",file=out)
                continue
            with zipfile.ZipFile(io.BytesIO(fetch(f"artifacts/{id}/zip"))) as z:
                s=json.loads(z.read("status.json"))
                failed=len(json.loads(z.read("errors.json")))
            result=s.get("result",{})
            state="🟢 Получены" if s["status"]=="live" else "🔴 Сбой" if s.get("alert") else "🟡 Резерв"
            if isinstance(result,dict) and (result.get("unresolved") or result.get("failed") or result.get("unconfirmed") or result.get("manual")):
                state="🟠 Нужна проверка"
            when=dt.datetime.fromtimestamp(s["success"],dt.timezone(dt.timedelta(hours=3))).strftime("%d.%m %H:%M") if s.get("success") else "—"
            print(f"|{topic}|{state}|{when}|{str(result)[:260]} · ошибок запросов {failed}|",file=out)
if __name__=="__main__": main()
