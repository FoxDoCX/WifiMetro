import sys,unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"tools"))
import review_sources as r
import publish_data as p
import rail_coverage as rail

class Sources(unittest.TestCase):
    def test_coordinates(self):
        rows=[dict(line=code,station=name,lat=55.7,lon=1) for code,name in r.REFERENCES]
        rows.append(dict(line="МЦД-2",station="Чухлинка",lat=None,lon=None))
        self.assertEqual(r.coordinates(rows)["recovered"],3)
        self.assertIsNone(rows[-1]["lat"])
        for row in rows[:-1]: self.assertTrue(37<row["lon"]<39 and "reference" in row)

    def test_scope(self):
        for text in ["Станция «Сокол» закрыта с 1 января 2026 по 3 января 2026 только на вход.",
                     "Станция «Сокол» закрыта с 01.12.2026 до 30.11.2026.",
                     "Станция «Сокол» закрыта с 1 января 2026 года.",
                     "На станции «Сокол» закрыт выход №3.",
                     "Поезда не останавливаются на станции «Сокол»."]:
            self.assertFalse(r.closure_events(text))
        self.assertFalse(r.closure_candidate("23 года назад открыли участок линии метро"))
        events=r.closure_events("С 30 декабря 2026 года по 2 января 2027 года станция метро «Сокол» не будет работать.")
        self.assertEqual(events,[dict(name="Сокол",start="30.12.2026",end="03.01.2027")])
        self.assertEqual(r.closure_events('Станция "Сокол" закрыта с 1.12.2026 до 5.12.2026.')[0]["end"],"05.12.2026")

    def test_disagreement(self):
        files={"tariffs.json":p.encode([dict(city=75,suburb=102,start="2026-01-01")])}
        with self.assertRaises(ValueError):
            p.update_rates(files,dict(city=75,suburb=102,official=[75,110]))

    def test_official(self):
        with patch.object(r,"get",return_value="Кошелёк Зона Центральная Зона Пригород 1 поездка + 75 ₽ 102 ₽"):
            self.assertEqual(r.fare_evidence("")["official"],[75,102])

    def test_track(self):
        tracks=[dict(days=day,track="1",first="05:50",last="01:01") for day in ("чётным","нечётным")]
        result=rail.supplement(dict(by_track={"a":tracks,"b":tracks[:1]},
            station_names={"a":"Сокол","b":"Аэропорт"}),{})
        self.assertEqual(result,{"2/Сокол":{"tracks":["Путь 1 · 05:50 – 01:01"]}})
        self.assertFalse(r.track_times("Ежедневно 05:30 01:00"))

    def test_failover(self):
        self.assertGreaterEqual(len(set(r.PAIRS["exits"])),3)

if __name__=="__main__": unittest.main()
