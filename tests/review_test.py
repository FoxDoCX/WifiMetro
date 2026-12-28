import sys, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/"tools"))
import review_sources as r

class TestReview(unittest.TestCase):
    def test_tracks(self):
        row = r.track_times("По нечётным дням, путь 2 05:30 01:00 05:58 01:50")
        self.assertEqual(row,[dict(days="нечётным",track="2",first="05:58",last="01:50")])
        self.assertEqual(r.track_times("Открытие 05:30 Закрытие 01:00"),[])

    @patch("builtins.print",lambda *a,**kw: None)
    @patch.object(r.time,"sleep")
    def test_recovery(self,sleep):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            def run(n,t):
                return r.review("fares",root/str(n),root/str(n-1),t)
            with patch.object(r,"get",side_effect=[TimeoutError(), "x "*500+"75 ₽ 102 ₽"]) as get:
                self.assertEqual(run(1,1)["status"],"live")
                self.assertNotEqual(get.call_args_list[0],get.call_args_list[1])
            with patch.object(r,"get",side_effect=TimeoutError()) as get:
                self.assertFalse(run(2,10)["alert"])
                self.assertEqual(get.call_count,4)
                self.assertFalse(run(3,86409)["alert"])
                self.assertTrue(run(4,86410)["alert"])
                self.assertEqual((root/"1/fares.json").read_bytes(),(root/"4/fares.json").read_bytes())
                state = r.review("closures",root/"fallback",root/"none",123)
                self.assertEqual(state["source"],"bundled closures.json")
            with patch.object(r,"get",return_value="по «Кошельку» в Москве составляет 75 ₽ МЦД в зоне «Пригород» 102 ₽"):
                self.assertEqual(run(5,86411)["failures"],0)

if __name__=="__main__":
    unittest.main()
