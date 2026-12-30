import java.io.FileInputStream;
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork;

public class RegionalRoutes {
    public static void main(String[] args) throws Exception {
        int count = 0;
        String[] codes = {"spb","nsk","nn","ekb","kzn","sam"};
        int[] size = {75,14,16,9,11,10};
        for (int i=0;i<codes.length;i++) {
            var network = new MetroNetwork(new FileInputStream("app/src/main/assets/regions/"+codes[i]+".tsv"),false);
            if(network.getStops().size()!=size[i] || !network.search("Лужники").isEmpty()) throw new AssertionError();
            for(var a:network.getStops()) {
                if(!network.search(a.getName()).contains(a)) throw new AssertionError(a);
                for(var b:network.getStops()) {
                    if(a==b) continue;
                    var r=network.route(a,b);
                    if(r.getMinutes()<=0 || r.getPath().get(0)!=a ||
                        r.getPath().get(r.getPath().size()-1)!=b ||
                        r.getChanges().isEmpty()!=a.getLine().equals(b.getLine())) throw new AssertionError(r);
                    count++;
                }
            }
        }
        System.out.println("Routes passed: "+count);
    }
}
