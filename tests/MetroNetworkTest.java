import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork;
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop;
import java.io.*;
import java.util.*;

public class MetroNetworkTest {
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
