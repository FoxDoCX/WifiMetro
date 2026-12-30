package pw.thedrhax.util;

import pw.thedrhax.mosmetro.authenticator.providers.MetroPortal;

public class PortalTest {
    public static void main(String[] args) {
        String base = "https://auth.wi-fi.ru";
        for (String path : new String[]{"","/","/auth","/auth/","/new","/metro","/spb","/spb/","/spb/new","/spb/new/"}) {
            assert MetroPortal.accepts(base + path);
            assert MetroPortal.accepts(base + path + "?segment=metro#test");
            assert MetroPortal.accepts("http://AUTH.WI-FI.RU" + path);
        }
        for (String value : new String[]{null,"","http://unknown.example/spb","https://auth.wi-fi.ru.fake/spb",
                base + "@other.test/spb",base+"/spb-other",base+"/spb/identification",base+"/spb/../",
                base+"/spb%2Fnew",base+"//spb",base+":123/spb","ftp://auth.wi-fi.ru/spb"}) {
            assert !MetroPortal.accepts(value);
        }
        int cellular = WifiChoice.rank(false,true,false,true);
        int vpn = WifiChoice.rank(true,false,false,true);
        int portal = WifiChoice.rank(true,true,true,false);
        assert cellular == 0 && vpn == 0;
        assert portal > WifiChoice.rank(true,true,false,true);
        assert WifiChoice.rank(true,true,false,false) > cellular;
        System.out.println("30 accepted, 12 rejected, 3 transport checks passed");
    }
}
