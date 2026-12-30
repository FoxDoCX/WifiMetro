import java.time.LocalDate;
import pw.thedrhax.mosmetro.activities.fragments.RegionalFare;

public class RegionalFareTest {
    public static void main(String[] args) {
        var fare = RegionalFare.INSTANCE;
        var december = LocalDate.of(2026,12,31);
        var january = december.plusDays(1);
        assert fare.reference("kzn",december)==46 && fare.reference("kzn",january)==50;
        assert fare.reference("ekb",december)==42 && fare.reference("ekb",january)==50;
        assert fare.reference("nsk",december)==55;
        assert fare.reference("nn",december)==50;
        assert fare.reference("sam",december)==37;
        assert fare.reference("msk",december)==null && fare.reference("spb",december)==null;
        assert "42,5".equals(fare.manual("042,50"));
        assert "45,75".equals(fare.manual("45.75"));
        assert "0".equals(fare.manual("0"));
        for (String s : new String[]{"", "-1", "10.000", "10000", "1,2,3", "текст"})
            assert fare.manual(s) == null;
        String html = "<h1>Стоимость проезда с 01.01.2026</h1><table>"
            + "<tr><td>Жетон на одну поездку</td><td>99&nbsp;руб.</td></tr>"
            + "<tr><td>Оплата багажа</td><td>88 руб.</td></tr>"
            + "<tr><td>Единый билет (ЕБ)*, предоставляющий право</td><td>70 руб.</td></tr></table>";
        var day = LocalDate.of(2026, 6, 1);
        var price = fare.parse(html,day);
        assert price.getToken()==99 && price.getTicket()==70;
        for (String s : new String[]{html.replace("2026","2025"), html.replace("01.01","01.12"),
                html.replace("Жетон","Багаж"),html.replace("70 руб.","0 руб."),html+html})
            try { fare.parse(s,day); throw new AssertionError(); } catch(RuntimeException expected) {}
        System.out.println("Regional fares OK");
    }
}
