import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork;
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop;
import pw.thedrhax.mosmetro.activities.fragments.TravelRules;
import java.io.*;
import java.util.*;

public class MetroNetwork34Test {
    static MetroNetwork net;
    static Stop stop(String s) {
        return net.getStops().stream().filter(x -> x.getKey().equals(s)).findFirst().orElseThrow();
    }
    static int walking(MetroNetwork.Route trip) {
        int total = 0;
        var path = trip.getPath();
        for(int i = 1; i < path.size(); i++) {
            var next = path.get(i);
            var edge = net.adjacent(path.get(i-1)).stream().filter(e -> e.getB().equals(next)).findFirst().orElseThrow();
            if(edge.getTransfer()) total += edge.getSeconds();
        }
        return total;
    }
    public static void main(String[] args) throws Exception {
        net = new MetroNetwork(new FileInputStream(args[0]));
        var stops = net.getStops();
        var via = net.available(stops.get(0), stops.get(3), MetroNetwork.Mode.FAST, Set.of(), stops.get(5));
        assert via != null && via.getPath().contains(stops.get(5));
        assert via.getPath().get(via.getPath().size()-1).equals(stops.get(3));
        assert net.available(stops.get(0), stops.get(3), MetroNetwork.Mode.FAST, Set.of(stops.get(5).getKey()), stops.get(5)) == null;
        assert net.available(stops.get(0), stops.get(3), MetroNetwork.Mode.FAST, Set.of(), stops.get(0))
            .equals(net.available(stops.get(0), stops.get(3), MetroNetwork.Mode.FAST, Set.of()));
        var input = pw.thedrhax.mosmetro.activities.fragments.MapDownload.INSTANCE;
        assert input.valid("https://example.org/metro.wmap");
        assert !input.valid("http://example.org/metro.wmap");
        assert !input.valid("https://example.org/file.apk");
        assert !input.valid("https://x:y@example.org/metro.wmap");
        assert !input.valid("https://example.org/metro.wmap?query");
        assert input.read(new ByteArrayInputStream(new byte[4000000]),4000000).length==4000000;
        try {
            input.read(new ByteArrayInputStream(new byte[4000001]),4000000);
            throw new AssertionError("oversize accepted");
        } catch (IllegalArgumentException expected) { }
        System.out.println("Map download URL + size boundary OK");
        var rules = TravelRules.INSTANCE;
        for(int days: new int[]{7,28,29,30,31}) {
            assert rules.costForDays(2,75,days)==150L*days;
            assert rules.costForDays(100,10000,days)==1000000L*days;
        }
        for(int bad: new int[]{-1,0,101}) {
            try {rules.costForDays(bad,75,7);throw new AssertionError();} catch(IllegalArgumentException ok){}
        }
        var alarm = new pw.thedrhax.mosmetro.activities.fragments.TripClock(Arrays.asList(0,80,200,300), () -> 0L);
        assert alarm.warningSeconds(1,2)==1;
        assert alarm.warningSeconds(3,1)==200;
        assert alarm.warningSeconds(3,2)==80;
        alarm.jump(2);
        assert alarm.warningSeconds(3,1)==1;
        System.out.println("17 forecast and reminder assertions OK");
        for (String name: List.of("D1/Сетунь","D1/Марк","D2/Остафьево","D2/Волоколамская","D3/Ховрино","D3/Ухтомская","D4/Реутов","D4/Внуково","D4/Новопеределкино"))
            assert !rules.suburban(stop(name));
        for (String name: List.of("D1/Лобня","D2/Подольск","D3/Ипподром","D4/Железнодорожная"))
            assert rules.suburban(stop(name));
        assert rules.window(stop("D3/Ипподром"),stop("D3/Ховрино"))==120;
        assert rules.window(stop("D3/Ховрино"),stop("D3/Ипподром"))==90;
        var jan = java.time.LocalDate.of(2027,1,1);
        var rate = new TravelRules.Rate(jan.minusYears(1),75,102,90,120,null);
        var future = new TravelRules.Rate(jan,80,110,90,120,null);
        assert rules.active(List.of(rate,future),java.time.Instant.parse("2026-12-31T20:59:59Z"))==rate;
        assert rules.active(List.of(rate,future),java.time.Instant.parse("2026-12-31T21:00:00Z"))==future;
        assert net.available(stops.get(0),stops.get(1),MetroNetwork.Mode.FAST,Set.of(stops.get(1).getKey()))==null;
        assert input.valid("https://example.org/updates/manifest.json");
        var ride = List.of(stop("D3/Ипподром"),stop("D3/Ховрино"),stop("2/Ховрино"));
        assert rules.fare(new MetroNetwork.Route(ride,120,Set.of(2),List.of(0,6900,7200)),rate).getTotal()==102;
        assert rules.fare(new MetroNetwork.Route(ride,121,Set.of(2),List.of(0,6900,7201)),rate).getTotal()==177;
        assert rules.trainTimes(List.of("05:40","05:42","01:15","01:16"),true).equals("05:40–05:42 / 01:15–01:16");
        System.out.println("Zone boundaries, time windows and train ranges OK");
        assert net.search("Красная площадь").get(0).getName().equals("Охотный ряд");
        long[] now = {5000};
        var timer = new pw.thedrhax.mosmetro.activities.fragments.TripClock(Arrays.asList(0,80,200), () -> now[0]);
        now[0]+=80000;
        assert timer.getIndex()==1;
        timer.toggle();
        now[0]+=300000;
        assert timer.getElapsed()==80;
        timer.jump(0);
        timer.toggle();
        assert timer.getElapsed()==0;
        timer.jump(12);
        assert timer.getElapsed()==200;
        timer.jump(1);
        timer.toggle(); timer.toggle();
        now[0]+=1000;
        assert timer.getElapsed()==81;
        assert timer.getActiveSeconds()==81;
        for (int k=0;k<stops.size();k++) {
            var trip = net.route(stops.get(k),stops.get((k+130)%stops.size()),MetroNetwork.Mode.FAST);
            var times = trip.getTimes();
            assert times.size()==trip.getPath().size() && times.get(0)==0;
            assert (times.get(times.size()-1)+59)/60==trip.getMinutes();
            for (int t=1;t<times.size();t++) assert times.get(t)>times.get(t-1);
        }
        System.out.println("448 timelines + timer controls + landmark OK");
        assert stops.size() == 448;
        assert stops.stream().map(Stop::getKey).distinct().count() == stops.size();
        assert stops.stream().map(Stop::getLine).distinct().count() == 21;
        assert net.search("щелковская").get(0).getName().equals("Щёлковская");
        assert net.search("Китай город").size() == 2;
        assert net.search("Петровско-разумовская").size() == 4;
        assert net.search("zzzzzz").isEmpty();
        for (var e: net.getLegs()) {
            assert e.getSeconds() > 0 && e.getSeconds() <= 900;
            assert Math.hypot(e.getA().getX()-e.getB().getX(),e.getA().getY()-e.getB().getY()) < 800 : e;
        }
        for (var s: stops) {
            var trip = net.route(stops.get(0),s);
            assert trip.getPath().get(trip.getPath().size()-1).equals(s);
            assert trip.getMinutes() > 0 || s.equals(stops.get(0));
        }
        var spur = net.route(stop("D4/Новопеределкино"),stop("D4/Переделкино"));
        assert spur.getChanges().size()==1 && spur.getMinutes()>40;
        assert net.route(stop("D4/Мещерская"),stop("D4/Переделкино")).getChanges().isEmpty();
        assert net.route(stop("D2/Москва-Товарная"),stop("D2/Курская")).getPath().size()==2;
        var demo = net.route(stop("1/Комсомольская"),stop("1/Охотный ряд"));
        assert demo.getPath().size()==5 && demo.getChanges().isEmpty();
        assert demo.getMinutes()>=7 && demo.getMinutes()<=13;
        assert net.route(stop("4/Студенческая"),stop("4/Деловой центр")).getChanges().size()==1;
        assert net.route(stop("4/Александровский сад"),stop("4/Москва-Сити")).getChanges().isEmpty();
        assert net.route(stop("5/Белорусская"),stop("5/Новослободская")).getPath().size()==2;
        assert net.route(stop("14/Лихоборы"),stop("14/Окружная")).getPath().size()==2;
        assert net.route(stop("11/Аминьевская"),stop("11/Мичуринский проспект")).getPath().size()==2;
        assert net.route(stop("3/Смоленская"),stop("4/Смоленская")).getPath().size()>2;
        for (String end: List.of("D1/Лобня","D2/Подольск","D3/Ипподром","D4/Апрелевка"))
            assert !net.route(stop(end),stop("17/Звенигородская")).getChanges().isEmpty();
        int alternatives = 0;
        for(int i=0;i<stops.size();i+=5) {
            var a=stops.get(i);
            var b=stops.get((i*7+115)%stops.size());
            var fast=net.route(a,b);
            var few=net.route(a,b,MetroNetwork.Mode.FEW_CHANGES);
            var walk=net.route(a,b,MetroNetwork.Mode.LESS_WALK);
            assert fast.getMinutes()<=few.getMinutes() && fast.getMinutes()<=walk.getMinutes();
            assert few.getChanges().size()<=fast.getChanges().size() && few.getChanges().size()<=walk.getChanges().size();
            assert walking(walk)<=walking(fast) && walking(walk)<=walking(few);
            if(!fast.equals(few)||!fast.equals(walk)) alternatives++;
        }
        assert alternatives>0;
        System.out.println("90 route comparisons OK, different choices "+alternatives);
        System.out.println("PASS "+stops.size()+" stops, "+net.getLegs().size()+" links, demo "+demo.getMinutes()+" min");
    }
}
