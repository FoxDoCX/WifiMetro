package pw.thedrhax.mosmetro.services;

import java.util.ArrayDeque;
import pw.thedrhax.mosmetro.BuildConfig;

/** Process-only, bounded, no network identifiers or free-form log messages. */
public final class ConnectionTrace {
    private static final ArrayDeque<String> steps = new ArrayDeque<>();
    private ConnectionTrace() {}

    static synchronized void begin(boolean manual) {
        steps.clear();
        mark(manual ? "manual" : "auto");
    }

    static synchronized void mark(String stage) {
        if (steps.size() == 16) steps.removeFirst();
        steps.addLast(stage);
    }

    public static void portal(boolean spb) {
        mark(spb ? "portal:SPB" : "portal:MT");
    }

    public static synchronized String report() {
        return "WifiMetro " + BuildConfig.VERSION_NAME + " / Android API " + android.os.Build.VERSION.SDK_INT
                + "\n" + (steps.isEmpty() ? "—" : String.join(" → ", steps));
    }
}
