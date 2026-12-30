package local.wm.probe;

import android.app.Instrumentation;
import pw.thedrhax.mosmetro.activities.fragments.RailBoard;
import pw.thedrhax.mosmetro.activities.fragments.SourceDates;
import pw.thedrhax.mosmetro.activities.fragments.WifiProfiles;
import pw.thedrhax.mosmetro.activities.fragments.PortalStore;
import pw.thedrhax.mosmetro.httpclient.*;
import pw.thedrhax.mosmetro.httpclient.clients.OkHttp;
import android.content.Context;
import android.os.Bundle;
import android.net.ConnectivityManager;
import android.net.Network;
import java.io.*;
import java.net.*;
import java.util.*;
import pw.thedrhax.mosmetro.authenticator.*;
import pw.thedrhax.mosmetro.authenticator.providers.*;
import pw.thedrhax.mosmetro.services.ConnectionTrace;
import pw.thedrhax.util.*;

public class PortalProbe extends Instrumentation {
    public void onCreate(Bundle data) { start(); }
    private volatile String reply;
    private int checks;
    void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }
    void serve(ServerSocket server) {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(3000);
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                String line;
                while ((line=in.readLine())!=null && !line.isEmpty()) {}
                socket.getOutputStream().write(("HTTP/1.1 "+reply).getBytes("US-ASCII"));
            } catch (IOException ignored) { return; }
        }
    }
    private byte[] signed(java.security.KeyPair pair,String path,int revision) throws Exception {
        byte[] body = ("{\"format\":\"WifiMetroPortals1\",\"revision\":"+revision+
                ",\"paths\":[{\"path\":\""+path+"\",\"city\":\"spb\"}]}").getBytes("UTF-8");
        java.security.Signature sign = java.security.Signature.getInstance("SHA256withRSA");
        sign.initSign(pair.getPrivate());
        sign.update(body);
        return new org.json.JSONObject().put("signed",Base64.getEncoder().encodeToString(body))
                .put("signature",Base64.getEncoder().encodeToString(sign.sign())).toString().getBytes("UTF-8");
    }
    private void profiles(Context c,Listener<Boolean> run,String tail) throws Exception {
        android.content.SharedPreferences s = android.preference.PreferenceManager.getDefaultSharedPreferences(c);
        String[] keys = {"wifi_city","wifi_operator","wifi_method","wifi_reserve","pref_mosmetro_v2_wv","wifi_web_spb"};
        Map<String,?> prior = s.getAll();
        MetroPortal original = MetroPortal.active();
        try {
            java.security.KeyPairGenerator gen = java.security.KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            java.security.KeyPair pair = gen.generateKeyPair();
            byte[] key = pair.getPublic().getEncoded();
            WifiProfiles w = WifiProfiles.INSTANCE;
            byte[] bytes = signed(pair,"/spb/fixture",3);
            try { w.install(c,bytes); throw new AssertionError("foreign key"); }
            catch (Exception expected) { check(original==MetroPortal.active(),"original preserved"); }
            for (String path : new String[]{"/spb/../login","/auth","//other","/spb/identification","https://other"}) {
                try { w.verify(signed(pair,path,4),key); throw new AssertionError("bad path "+path); }
                catch (IllegalArgumentException expected) { checks++; }
            }
            android.util.AtomicFile temp = new android.util.AtomicFile(new File(c.getCacheDir(),"probe.wifi"));
            try {
                PortalStore store = new PortalStore(temp,key);
                check(store.replace(bytes,0).getFirst()==3,"install");
                check(store.replace(bytes,3)==null,"no-op");
                for (int rev : new int[]{1,3}) {
                    try { store.replace(signed(pair,"/alternate",rev),3); throw new AssertionError("rollback"); }
                    catch (IllegalArgumentException expected) { checks++; }
                }
                byte[] modified = bytes.clone();
                modified[modified.length/2]^=1;
                try { store.replace(modified,3); throw new AssertionError("modified"); }
                catch (Exception expected) { checks++; }
                check(new PortalStore(temp,key).read().getFirst()==3,"reopen");
                MetroPortal.activate(store.read().getSecond());
            } finally { temp.delete(); }
            reply="302 Found\r\nLocation: https://auth.wi-fi.ru/spb/fixture?segment=metro"+tail;
            HttpResponse response = new Gen204(c,run).check(false).getResponse();
            s.edit().putString("wifi_city","spb").putString("wifi_method","auto").putString("wifi_operator","mt")
                .putBoolean("wifi_reserve",true).putBoolean("pref_mosmetro_v2_wv",false).commit();
            Provider first = Provider.find(c,response);
            check(first instanceof MosMetroV2 && first.profile().equals("spb"),"signed alias");
            HashMap<String,Object> vars = new HashMap<>();
            check(first.getFirst().run(vars) && "spb".equals(vars.get("branch")),"signed branch");
            check(first.alternative(response)==null,"consent");
            s.edit().putBoolean("pref_mosmetro_v2_wv",true).commit();
            Provider second = first.alternative(response);
            check(second instanceof MosMetroV2WV,"reserve");
            first.rememberSuccess();
            check(Provider.find(c,response) instanceof MosMetroV2,"remember V2");
            second.rememberSuccess();
            check(Provider.find(c,response) instanceof MosMetroV2WV,"remember WebView");
            s.edit().putString("wifi_city","auto").commit();
            reply="302 Found\r\nLocation: https://auth.wi-fi.ru/metro"+tail;
            check(second.alternative(new Gen204(c,run).check(false).getResponse())==null,"different portal");
            s.edit().putBoolean("wifi_reserve",false).commit();
            check(second.alternative(response)==null,"reserve off");
            s.edit().putString("wifi_method","v2").commit();
            check(Provider.find(c,response) instanceof MosMetroV2,"explicit method");
            s.edit().putString("wifi_city","msk").commit();
            check(Provider.find(c,response) instanceof Unknown,"wrong city");
            s.edit().putString("wifi_city","auto").putString("wifi_operator","manual").commit();
            check(Provider.find(c,response).start()==Provider.RESULT.NOT_SUPPORTED,"manual");
            s.edit().putString("wifi_operator","auto").commit();
            for (String host : new String[]{"welcome.wi-fi.ru","login.wi-fi.ru","wifi.mai.ru","lbpfs.bmstu.ru:8003","ciscowifi.beltelecom.by"}) {
                reply="302 Found\r\nLocation: https://"+host+"/entry"+tail;
                check(!(Provider.find(c,run) instanceof Unknown),"known operator "+host);
                reply="302 Found\r\nLocation: https://untrusted.invalid/?next="+host+tail;
                check(Provider.find(c,run) instanceof Unknown,"false host "+host);
            }
        } finally {
            MetroPortal.activate(original);
            android.content.SharedPreferences.Editor edit = s.edit();
            for (String key:keys) {
                Object old = prior.get(key);
                if (old==null) edit.remove(key);
                else if (old instanceof Boolean) edit.putBoolean(key,(Boolean)old);
                else edit.putString(key,(String)old);
            }
            edit.commit();
        }
    }

    public void onStart() {
        Bundle result = new Bundle();
        Context c = getTargetContext();
        WifiUtils wifi = new WifiUtils(c);
        Network network = wifi.getNetwork(ConnectivityManager.TYPE_WIFI);
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network before = cm.getBoundNetworkForProcess();
        String[] original = Gen204.URL_RELIABLE.clone(), fallback = Gen204.URL_DEFAULT.clone();
        try (ServerSocket server = new ServerSocket(0,8, InetAddress.getByName("127.0.0.1"))) {
            if (network != null) {
                wifi.beginSession(network);
                check(wifi.bindToWifi() && network.equals(cm.getBoundNetworkForProcess()),"bind");
            }
            result.putString("wifi",network==null?"offline":"bound");
            String url = "127.0.0.1:"+server.getLocalPort()+"/generate_204";
            Arrays.fill(Gen204.URL_RELIABLE,url);
            Arrays.fill(Gen204.URL_DEFAULT,url);
            new Thread(()->serve(server)).start();
            String tail = "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n";
            Listener<Boolean> run = new Listener<>(true);
            for (String path : new String[]{"/spb","/spb/","/spb/new","/auth","/metro","/new","/"}) {
                reply = "302 Found\r\nLocation: https://auth.wi-fi.ru"+path+"?segment=metro&mac=PRIVATE_MARKER"+tail;
                Provider provider = Provider.find(c,run);
                check(provider instanceof MosMetroV2 || provider instanceof MosMetroV2WV,path+" "+provider.getName());
                HashMap<String,Object> vars = new HashMap<>();
                check(provider.getFirst().run(vars),path);
                String branch = path.startsWith("/spb")?"spb":path.equals("/auth")?"default":"metro";
                check(branch.equals(vars.get("branch")),path+" branch");
                android.content.SharedPreferences settings = android.preference.PreferenceManager.getDefaultSharedPreferences(c);
                String option = "pref_mosmetro_v2_wv";
                boolean had = settings.contains(option);
                boolean prior = settings.getBoolean(option,false);
                try {
                    settings.edit().putBoolean(option,true).commit();
                    Provider web = Provider.find(c,run);
                    check(web instanceof MosMetroV2WV,"WebView choice");
                    vars.clear();
                    check(web.getFirst().run(vars) && branch.equals(vars.get("branch")),"WebView branch");
                } finally {
                    if (had) settings.edit().putBoolean(option,prior).commit();
                    else settings.edit().remove(option).commit();
                }
                check(!ConnectionTrace.report().contains("PRIVATE_MARKER"),"privacy");
            }
            for (String branch : new String[]{"/spb","/spb/new","/new","/spb/"}) {
                boolean deny = branch.equals("/spb/");
                String prefix = branch.startsWith("/spb") ? "/spb" : "";
                reply="302 Found\r\nLocation: https://auth.wi-fi.ru"+branch+"?segment=metro"+tail;
                Provider provider = Provider.find(c,run);
                List<String> calls = new ArrayList<>();
                provider.setClient(new OkHttp(c) {
                    @Override protected HttpResponse request(HttpRequest req) throws IOException {
                        String target = URI.create(req.getUrl()).getPath();
                        calls.add(req.getMethod()+" "+target);
                        String body="{}";
                        if (target.endsWith("/start")) body="{\"data\":{\"segmentParams\":{\"auth\":{},\"common\":{\"redirectUrl\":{\"afterAuth\":null}}},\"userParams\":{}}}";
                        if (deny && target.endsWith("/init")) body="{\"auth_error_code\":\"err_device_not_identified\"}";
                        reply="200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: "+body.length()+"\r\n\r\n"+body;
                        return super.request(req.setUrl("http://127.0.0.1:"+server.getLocalPort()+target));
                    }
                });
                provider.setGen204(new Gen204(c,run) {
                    @Override public Gen204Result check(boolean positive) {
                        reply="204 No Content"+tail;
                        return super.check(false);
                    }
                });
                Provider.RESULT status = provider.start();
                check(status==(deny ? Provider.RESULT.NOT_REGISTERED : Provider.RESULT.CONNECTED),status+" "+calls);
                check(calls.contains("GET "+prefix+"/gapi/auth/start"),"start "+calls);
                check(calls.contains("POST "+prefix+"/gapi/auth/init"),"init "+calls);
                check(calls.contains("GET "+prefix+"/gapi/auth/check")!=deny,"check "+calls);
            }
            String html = "<html><head><meta http-equiv=\"refresh\" content=\"0; URL=https://auth.wi-fi.ru/spb/new\"></head></html>";
            reply = "200 OK\r\nContent-Type: text/html\r\nConnection: close\r\nContent-Length: "+html.length()+"\r\n\r\n"+html;
            check(Provider.find(c,run) instanceof MosMetroV2,"meta");
            reply = "302 Found\r\nLocation: https://portal.invalid/entry"+tail;
            check(Provider.find(c,run) instanceof Unknown,"unknown");
            reply = "204 No Content"+tail;
            check(Provider.find(c,run).start()==Provider.RESULT.ALREADY_CONNECTED,"204");
            profiles(c,run,tail);
            String sample="<h1>Раменское</h1><section data-snapshot=\"2026-12-30\">"
                    + "<details data-station-event=\"departures\"><table><tr><td>05:04</td>"
                    + "<td>1501</td><td><a href=\"/x\">Ипподром</a></td></tr></table>";
            RailBoard board=RailBoard.INSTANCE;
            check(board.parse(sample,"Раменское","2026-12-30").contains("05:04 → Ипподром"),"rail");
            for (String[] pair:new String[][]{{"Сокол","2026-12-30"},{"Раменское","2026-12-31"}}) {
                try { board.parse(sample,pair[0],pair[1]); throw new AssertionError("unexpected train"); }
                catch (IllegalArgumentException expected) { checks++; }
            }
            for (String topic:new String[]{"stations","schedule","exits","city","closures","fares"})
                check(SourceDates.INSTANCE.describe(c,topic).matches(".*[0-9]{2}[.][0-9]{2}[.][0-9]{2} [0-9]{2}:[0-9]{2}"),topic);
            try (InputStream stream=c.getAssets().open("rail.json");
                    Scanner scan = new Scanner(stream,"UTF-8").useDelimiter("\\A")) {
                org.json.JSONObject rows=new org.json.JSONObject(scan.next());
                check(rows.getJSONObject("D3/Раменское").getString("rail").equals("ramenskoe"),"D3");
                check(rows.getJSONObject("14/Панфиловская").getJSONArray("tracks").length()>0,"MCC");
            }
            check(!new Gen204(c,run).confirm(null),"no Wi-Fi confirmation");
            if (network!=null) {
                System.arraycopy(original,0,Gen204.URL_RELIABLE,0,original.length);
                result.putBoolean("https204",new Gen204(c,run).confirm(network));
            }
            result.putString("passed",""+checks);
        } catch (Throwable t) {
            result.putString("failure",t.toString()+" "+t.getStackTrace()[0]);
        } finally {
            System.arraycopy(original,0,Gen204.URL_RELIABLE,0,original.length);
            System.arraycopy(fallback,0,Gen204.URL_DEFAULT,0,fallback.length);
            if (network!=null) wifi.endSession();
            result.putBoolean("restored",Objects.equals(before,cm.getBoundNetworkForProcess()));
        }
        finish(-1,result);
    }
}
