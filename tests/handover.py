# Compile the production methods against small deterministic Android doubles.
from pathlib import Path
import tempfile, subprocess, os
root = Path(__file__).resolve().parents[1]
src = root/'app/src/main/java/pw/thedrhax'
wifi = (src/'util/WifiUtils.java').read_text(encoding='utf8')
svc = (src/'mosmetro/services/ConnectionService.java').read_text(encoding='utf8')
def block(s, start, end):
    return s[s.index(start):s.index(end,s.index(start))]
code = """
class WifiUtils {
    static class Network {}
    static class ConnectivityManager {
        static int TYPE_WIFI=1;
        Network bound;
        Network getBoundNetworkForProcess(){return bound;}
        boolean bindProcessToNetwork(Network n){bound=n;return true;}
    }
    static class Settings {boolean enabled=true; boolean getBoolean(String key,boolean fallback){return enabled;}}
    static class ConnectionTrace {static void mark(String stage){}}
    Settings settings=new Settings();
    ConnectivityManager cm=new ConnectivityManager();
    Network current;
    Network getNetwork(int type){return current;}
    static class Intent {Intent(Object x,Class<?> y){}}
    static class ConnectionService {}
    static class AutoConnect {static boolean enabled=true;static boolean isEnabled(Object o){return enabled;}}
    java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean(true);
    int pending_tasks=1;
    boolean destroyed,cancelled,from_shortcut;
    WifiUtils wifi=this;
""" + block(wifi,'    private static Network sessionWifi;', '    // Report connectivity status') + block(svc,'    private Intent pendingRestart;', '    }\n',).split('    private boolean sameWifi')[0] + block(svc,'    private boolean sameWifi()', '    }\n\n    private void checkHandover') + '    }\n' + block(svc,'    private void checkHandover()', '\n    }\n') + """
    }
    public static void main(String[] args) {
        WifiUtils w=new WifiUtils();
        Network a=new Network(),b=new Network(),old=new Network();
        w.cm.bound=old;
        assert w.bindToWifi() && w.cm.bound==old;
        w.sessionNetwork=w.current=a;
        w.beginSession(a);
        assert w.bindToWifi() && w.cm.bound==a;
        w.checkHandover();
        assert w.sameWifi() && w.pendingRestart==null;
        w.current=null;
        w.checkHandover();
        assert !w.running.get() && !w.bindToWifi() && w.pendingRestart==null;
        w.current=b;
        assert !w.bindToWifi();
        w.checkHandover();
        assert w.automaticRestart && w.pendingRestart!=null;
        w.endSession();
        assert w.cm.bound==old;
        w.pendingRestart=null;
        w.cancelled=true;
        w.checkHandover();
        assert w.pendingRestart==null;
        w.cancelled=false;
        w.from_shortcut=true;
        w.checkHandover();
        assert w.pendingRestart==null;
        w.from_shortcut=false;
        AutoConnect.enabled=false;
        w.checkHandover();
        assert w.pendingRestart==null;
        AutoConnect.enabled=true;
        w.settings.enabled=false;
        w.checkHandover();
        assert w.pendingRestart==null;
        w.beginSession(b);
        assert w.bindToWifi() && w.cm.bound==old;
        w.current=a;
        assert !w.bindToWifi();
        System.out.println("13 handover assertions OK");
    }
}
"""
gen = (src/'mosmetro/authenticator/Gen204.java').read_text(encoding='utf8')
code = 'import java.io.IOException;\n'+code + """
class Confirm {
    static final String[] URL_RELIABLE={"a", "b", "c", "d"};
    java.util.concurrent.atomic.AtomicBoolean running=new java.util.concurrent.atomic.AtomicBoolean(true);
    static class Network {
        int[] replies;
        int calls, closed;
        Network(int... codes){ replies=codes; }
        java.net.HttpURLConnection openConnection(java.net.URL url){
            assert "https".equals(url.getProtocol());
            int code=replies[calls++];
            return new java.net.HttpURLConnection(url){
                public int getResponseCode() throws IOException {
                    assert !getInstanceFollowRedirects() && !getUseCaches();
                    assert getReadTimeout()>0 && getConnectTimeout()>0;
                    if(code<0) throw new IOException();
                    return code;
                }
                public void disconnect(){closed++;}
                public void connect(){}
                public boolean usingProxy(){return false;}
            };
        }
    }
""" + block(gen,'    public boolean confirm(', '    @Nullable\n    public Gen204Result getLastResult').replace("android.net.Network","Network") + """
    static void test(){
        Confirm c=new Confirm();
        Network n=new Network(204);
        assert c.confirm(n) && n.closed==1;
        n=new Network(-1,204);
        assert c.confirm(n) && n.closed==2;
        n=new Network(302,200);
        assert !c.confirm(n) && n.closed==2;
        c.running.set(false);
        assert !c.confirm(n) && n.calls==2;
        assert !c.confirm(null);
        System.out.println("5 confirmation scenarios OK");
    }
}
"""
code=code.replace('WifiUtils w=new WifiUtils();','Confirm.test(); WifiUtils w=new WifiUtils();')
with tempfile.TemporaryDirectory(dir=root/'build') as d:
    p=Path(d)/'WifiUtils.java'
    p.write_text(code,encoding='utf8')
    subprocess.run([Path(os.environ['JAVA_HOME'])/'bin/java.exe','-ea',p],check=True)
