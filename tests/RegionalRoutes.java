import java.io.FileInputStream;
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork;

public class RegionalRoutes {
    public static void main(String[] args) throws Exception {
        int count = 0;
        var geo = new java.util.HashSet<String>();
        for (String row:java.nio.file.Files.readAllLines(java.nio.file.Path.of("app/src/main/assets/region-coordinates.tsv"))) {
            String[] fields=row.split("\t");
            double lat=Double.parseDouble(fields[2]), lon=Double.parseDouble(fields[3]);
            if (!(lat>52 && lat<61 && lon>30 && lon<84) || !geo.add(fields[0]+"/"+fields[1]))
                throw new AssertionError(row);
        }
        String[] codes = {"spb","nsk","nn","ekb","kzn","sam"};
        int[] size = {75,14,16,9,11,10};
        for (int i=0;i<codes.length;i++) {
            var network = new MetroNetwork(new FileInputStream("app/src/main/assets/regions/"+codes[i]+".tsv"),false);
            if(network.getStops().size()!=size[i] || !network.search("Лужники").isEmpty()) throw new AssertionError();
            for(var a:network.getStops()) {
                if (!geo.remove(codes[i]+"/"+a.getKey())) throw new AssertionError(a);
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
        if (!geo.isEmpty()) throw new AssertionError(geo);
        System.out.println("Routes passed: "+count);
    }
}
