import java.io.FileInputStream;
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork;

public class RegionalRoutes {
    public static void main(String[] args) throws Exception {
        int count = 0, alternate = 0, same = 0;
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
                    for (var mode:MetroNetwork.Mode.values()) {
                        var trip=network.route(a,b,mode);
                        int seconds=network.segments(trip).stream().mapToInt(MetroNetwork.Segment::getSeconds).sum();
                        if ((seconds+59)/60!=trip.getMinutes() || trip.getMinutes()<r.getMinutes())
                            throw new AssertionError(trip);
                        if(mode!=MetroNetwork.Mode.FAST && trip.getChanges().size()>r.getChanges().size())
                            throw new AssertionError(trip);
                    }
                    if(i==0 && a.getId()==9 && b.getId()==12) {
                        var alt=network.available(a,b,MetroNetwork.Mode.FAST,java.util.Set.of(),null,"1");
                        if(alt==null || network.segments(alt).stream().anyMatch(x -> "1".equals(x.getLine())))
                            throw new AssertionError("Line 1 bypass");
                        alternate++;
                    }
                    if(i>=3 && network.available(a,b,MetroNetwork.Mode.FAST,java.util.Set.of(),null,"1")!=null)
                        throw new AssertionError("No alternate on a single line");
                    if(b.getId()==1 && a.getId()==0) {
                        var via=network.getStops().get(2);
                        var detour=network.available(a,b,MetroNetwork.Mode.FAST,java.util.Set.of(),via);
                        if(!detour.getPath().contains(via)) throw new AssertionError("Missing waypoint");
                        same++;
                    }
                    count++;
                }
            }
        }
        if (!geo.isEmpty()) throw new AssertionError(geo);
        if (alternate!=1 || same!=6) throw new AssertionError();
        System.out.println("Routes passed: "+count);
    }
}
