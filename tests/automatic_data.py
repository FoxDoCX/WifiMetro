import sys, unittest, json, struct
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"tools"))
import publish_data as p
import review_sources as r

class Rules(unittest.TestCase):
    def test_price(self):
        files={"tariffs.json":p.encode([dict(city=75,suburb=102,start="2026-01-01")])}
        data=dict(city=80,suburb=109,effective="2026-12-01",official=[80,111],confirmed_by="https://mosmetro.ru/mobile-app-screens/tariffs")
        with self.assertRaises(ValueError): p.update_rates(files,data)
        data["official"]=[80,109]
        p.update_rates(files,data)
        p.update_rates(files,data)
        self.assertEqual(len(json.loads(files["tariffs.json"])),2)

    def test_closure(self):
        self.assertFalse(r.closure_events("Вход на станцию закрыт"))
        events=r.closure_events("Станция метро «Лубянка» закрыта с 01.12.2026 по 02.12.2026.")
        files={"closures.json":b"[]"}
        news={"news":[dict(events=events,date="2026-11-30T10:00:00+03:00",url="https://t.me/DtRoad/1")]}
        p.update_closures(files,news,["1/Лубянка","2/Лубянка"])
        self.assertEqual(files["closures.json"],b"[]")
        p.update_closures(files,news,["1/Лубянка"])
        self.assertEqual(json.loads(files["closures.json"])[0]["until"],"2026-12-02T21:00:00Z")

    def test_times(self):
        files={"schedule.json":p.encode(["1/A\t1/B\t05:30\t05:30\t01:05\t01:05\t9"])}
        p.update_times(files,{"9":{"times":["05:32","05:30","01:05","01:05"]}})
        self.assertIn(b"05:32",files["schedule.json"])
        p.update_times(files,{"9":{"times":["06:32","05:30","01:05","01:05"]}})
        self.assertNotIn(b"06:32",files["schedule.json"])

    def test_geometry(self):
        parts=[b"0\t1\tA\t10\t0\t123456\tLine\n",struct.pack(">ffH",10,0,0)]
        node=dict(tags=dict(railway="station",name="A"),lat=55.755,lon=37.62)
        p.update_geometry(parts,{"A":[(500,0)]},[node])
        self.assertEqual(struct.unpack(">ffH",parts[1])[0],10)
        p.update_geometry(parts,{"A":[(5,0)]},[node])
        self.assertEqual(struct.unpack(">ffH",parts[1])[0],0)

if __name__=="__main__": unittest.main()
