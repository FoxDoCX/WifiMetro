/**
 * Wi-Fi в метро (pw.thedrhax.mosmetro, Moscow Wi-Fi autologin)
 * Copyright © 2015 Dmitry Karikh <the.dr.hax@gmail.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package pw.thedrhax.mosmetro.services;

import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import androidx.preference.PreferenceManager;
import pw.thedrhax.mosmetro.activities.fragments.RadioStats;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;

import pw.thedrhax.mosmetro.R;
import pw.thedrhax.mosmetro.activities.DebugActivity;
import pw.thedrhax.mosmetro.activities.SafeViewActivity;
import pw.thedrhax.mosmetro.activities.SettingsActivity;
import pw.thedrhax.mosmetro.authenticator.Gen204;
import pw.thedrhax.mosmetro.authenticator.Provider;
import pw.thedrhax.mosmetro.authenticator.Gen204.Gen204Result;
import pw.thedrhax.mosmetro.widgets.StatusWidget;
import pw.thedrhax.util.CaptivePortalFix;
import pw.thedrhax.util.ConnectionHistory;
import pw.thedrhax.util.Listener;
import pw.thedrhax.util.Logger;
import pw.thedrhax.util.Notify;
import pw.thedrhax.util.Randomizer;
import pw.thedrhax.util.Util;
import pw.thedrhax.util.Version;
import pw.thedrhax.util.WifiUtils;

public class ConnectionService extends Service {
    public static final String ACTION_EVENT = "pw.thedrhax.mosmetro.event.ConnectionService";
    public static final String ACTION_STOP = "STOP";
    public static final String ACTION_EVENT_CONNECTED = "pw.thedrhax.mosmetro.event.CONNECTED";
    public static final String ACTION_EVENT_DISCONNECTED = "pw.thedrhax.mosmetro.event.DISCONNECTED";

    public static final String EXTRA_DEBUG = "debug"; // boolean
    public static final String EXTRA_FORCE = "force"; // boolean
    public static final String EXTRA_SSID = "SSID"; // String, optional (manual network pick)
    public static final String EXTRA_RUNNING = "RUNNING"; // boolean
    public static final String EXTRA_STOP = "stop"; // boolean

    private static final ReentrantLock lock = new ReentrantLock();
    private static final Listener<Boolean> running = new Listener<Boolean>(false) {
        @Override public synchronized void onChange(Boolean value) { notifyAll(); }
    };
    private static volatile ConnectionPhase phase = ConnectionPhase.IDLE;

    private static volatile long completedAt;

    public static ConnectionPhase phase(long openedAt) {
        return phase.forScreen(completedAt, openedAt);
    }

    // Listener.set holds this same monitor. Cancellation wakes the worker immediately.
    private boolean validationLost;
    private boolean waitForCheck() {
        synchronized (running) {
            long deadline = android.os.SystemClock.elapsedRealtime()
                    + Math.max(1L, pref_internet_check_interval) * 1000L;
            while (running.get()) {
                long left = deadline - android.os.SystemClock.elapsedRealtime();
                if (pref_internet_check && (left <= 0 || validationLost)) {
                    validationLost = false;
                    return true;
                }
                try {
                    running.wait(pref_internet_check ? left : 0L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    running.set(false);
                }
            }
            return false;
        }
    }
    private static String SSID = WifiUtils.UNKNOWN_SSID;
    // Only the main thread owns the restart slot and the task count.
    private Intent pendingRestart;
    private volatile Network sessionNetwork;
    private boolean automaticRestart;

    private boolean sameWifi() {
        Network expected = sessionNetwork;
        if (running.get() && expected != null) {
            Network actual = wifi.getNetwork(ConnectivityManager.TYPE_WIFI);
            if (expected.equals(actual)) return true;
            ConnectionTrace.mark(actual == null ? "Wi-Fi lost" : "Wi-Fi changed");
        }
        running.set(false);
        return false;
    }

    private void checkHandover() {
        if (destroyed || pending_tasks == 0 || cancelled || sessionNetwork == null) return;
        Network current = wifi.getNetwork(ConnectivityManager.TYPE_WIFI);
        if (sessionNetwork.equals(current)) return;
        ConnectionTrace.mark(current == null ? "Wi-Fi lost" : "Wi-Fi changed");
        running.set(false);
        if (!from_shortcut && current != null && settings.getBoolean("wifi_smart",true) && AutoConnect.isEnabled(this)) {
            automaticRestart = true;
            pendingRestart = new Intent(this, ConnectionService.class);
        }
    }
    private volatile boolean cancelled;
    private boolean destroyed;
    private boolean from_shortcut = false;
    private boolean from_debug = false;

    // Runs authentication attempts one by one (replacement for deprecated IntentService)
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main_handler = new Handler(Looper.getMainLooper());
    private int pending_tasks = 0; // main thread only
    private ConnectionHistory history;

    private ConnectivityManager.NetworkCallback networkCallback = null;
    private ConnectivityManager.NetworkCallback wifiCallback = null;
    private Listener<Boolean> isWifi = new Listener<Boolean>(false) {
        @Override
        public void onChange(Boolean new_value) {
            Logger.log(Logger.LEVEL.DEBUG, "Default network: " + (new_value ? "Wi-Fi" : "Mobile"));
        }
    };

    // Preferences
    private WifiUtils wifi;
    private CaptivePortalFix cpf;
    private SharedPreferences settings;
    private int pref_retry_count;
    private int pref_ip_wait;
    private int pref_internet_check_interval;
    private boolean pref_internet_check;
    private boolean pref_manual_connection_monitoring;
    private boolean pref_notify_foreground;
    private boolean pref_wifi_any_ssid;

    // Notifications
    private Notify notify;
    private PendingIntent debug_intent;

    @Override
    public void onCreate() {
		super.onCreate();

        history = new ConnectionHistory(this);

        wifi = new WifiUtils(this) {
            @Override
            public boolean isConnected(String SSID) {
                return from_shortcut || super.isConnected(SSID);
            }
        };
        cpf = new CaptivePortalFix(this);
        settings = PreferenceManager.getDefaultSharedPreferences(this);
        pref_retry_count = Util.getIntPreference(this, "pref_retry_count", 3);
        pref_ip_wait = Util.getIntPreference(this, "pref_ip_wait", 0);
        pref_notify_foreground = settings.getBoolean("pref_notify_foreground", true);
        pref_internet_check = settings.getBoolean("pref_internet_check", true);
        pref_manual_connection_monitoring = settings.getBoolean("pref_manual_connection_monitoring", true);
        pref_internet_check_interval = Util.getIntPreference(this, "pref_internet_check_interval", 10);
        pref_wifi_any_ssid = settings.getBoolean("pref_wifi_any_ssid", false);

        final PendingIntent stop_intent = PendingIntent.getService(
                this, 0,
                new Intent(this, ConnectionService.class).setAction(ACTION_STOP),
                Util.pendingFlags(PendingIntent.FLAG_UPDATE_CURRENT)
        );

        notify = new Notify(this) {
            @Override
            public Notify locked(boolean locked) {
                // Show STOP action only if notification is locked
                clearActions();
                if (locked) addAction(getString(R.string.stop), stop_intent);
                return super.locked(locked);
            }
        };

        Intent debug = new Intent(this, DebugActivity.class);
        debug.putExtra(DebugActivity.INTENT_VIEW_ONLY, true);
        debug_intent = PendingIntent.getActivity(this, 1, debug,
                Util.pendingFlags(PendingIntent.FLAG_UPDATE_CURRENT));

        notify.id(1)
                .onClick(debug_intent)
                .onDelete(stop_intent)
                .icon(R.drawable.ic_notification_connecting_colored,
                        R.drawable.ic_notification_connecting)
                .title(getString(R.string.app_name))
                .text(getString(R.string.auth_waiting))
                .locked(pref_notify_foreground);

        if (Build.VERSION.SDK_INT >= 24) {
            ConnectivityManager cm = wifi.getConnectivityManager();

            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    NetworkInfo info = cm.getNetworkInfo(network);
                    if (info != null) isWifi.set(info.getType() == ConnectivityManager.TYPE_WIFI);
                }
            };

            // Ignore system bug https://issuetracker.google.com/issues/175055271
            try {
                cm.registerDefaultNetworkCallback(networkCallback);
            } catch (SecurityException ex) {
                networkCallback = null;
                Logger.log(Logger.LEVEL.DEBUG, ex);
                Logger.log(Logger.LEVEL.DEBUG, "Warning: Unable to register network callback");
            }
        }

        // Stop when Wi-Fi goes away (replaces DISCONNECTED handling of NetworkReceiver)
        wifiCallback = new ConnectivityManager.NetworkCallback() {
            private Network validated;
            @Override
            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities caps) {
                if (!network.equals(sessionNetwork)) return;
                boolean ok = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                boolean captive = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
                if (ok == network.equals(validated) && !captive) return;
                validated = ok ? network : null;
                StatusWidget.updateAll(ConnectionService.this);
                if (!ok && phase == ConnectionPhase.MONITORING && pref_internet_check && settings.getBoolean("wifi_smart",true)) {
                    synchronized (running) {
                        validationLost = true;
                        running.notifyAll();
                    }
                }
            }

            @Override
            public void onLost(@NonNull Network network) {
                if (network.equals(validated)) validated = null;
                StatusWidget.updateAll(ConnectionService.this);
                checkHandover();
            }

            @Override
            public void onAvailable(@NonNull Network network) {
                checkHandover();
            }
        };
        try {
            wifi.getConnectivityManager().registerNetworkCallback(
                    new NetworkRequest.Builder()
                            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                            .build(),
                    wifiCallback, main_handler);
        } catch (RuntimeException ex) {
            wifiCallback = null;
            Logger.log(Logger.LEVEL.DEBUG, ex);
        }
    }

    /** Queue an authentication run on the worker thread. Main thread only. */
    private void enqueue(final Intent intent) {
        sessionNetwork = wifi.getNetwork(ConnectivityManager.TYPE_WIFI);
        if (sessionNetwork == null) {
            ConnectionTrace.mark("no Wi-Fi");
            stopIfIdle();
            return;
        }
        automaticRestart = false;
        cancelled = false;
        pending_tasks++;
        executor.execute(() -> {
            try {
                wifi.beginSession(sessionNetwork);
                try {
                    handleIntent(intent);
                } finally {
                    wifi.endSession();
                }
            } catch (RuntimeException ex) {
                ConnectionTrace.mark("service error");
                Logger.log(Logger.LEVEL.DEBUG, ex);
            } finally {
                main_handler.post(() -> {
                    pending_tasks--;
                    if (destroyed) return;
                    Intent restart = pendingRestart;
                    pendingRestart = null;
                    sessionNetwork = null;
                    if (restart != null && (!automaticRestart || AutoConnect.isEnabled(this))) {
                        Logger.log(this, "Starting queued run");
                        onStartCommand(restart, 0, 0);
                    } else {
                        stopIfIdle();
                    }
                });
            }
        });
    }

    /** Leave foreground and stop once nothing is queued or running. Main thread only. */
    private void stopIfIdle() {
        if (pending_tasks > 0 || lock.isLocked()) return;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void notify (Provider.RESULT result) {
        notify.hideProgress();

        switch (result) {
            case CONNECTED:
            case ALREADY_CONNECTED:
                boolean problemsOnly = settings.getBoolean("metro_problems_only",false);
                boolean enabled = pref_notify_foreground;
                enabled |= settings.getBoolean("pref_notify_success", true);

                if ((problemsOnly && (from_shortcut && !pref_manual_connection_monitoring)) || !enabled || (from_debug && !pref_manual_connection_monitoring)) {
                    notify.hide();
                    break;
                }

                if (settings.getBoolean("pref_notify_success_lock", true)) {
                    notify.locked(true);
                }

                if (from_shortcut && !pref_manual_connection_monitoring) {
                    notify.id(2) // protect this notification from removing
                            .channel(Notify.CHANNEL_RESULT)
                            .cancelOnClick(true)
                            .setTimeoutAfter(30 * 1000);
                    notify.locked(false);
                }

                if (problemsOnly) notify.setSilent(true);
                notify.title(getString(R.string.notification_success))
                        .text(getString(R.string.notification_success_log))
                        .icon(R.drawable.ic_notification_success_colored,
                              R.drawable.ic_notification_success)
                        .show();
                break;

            case NOT_REGISTERED:
                notify.hide()
                        .title(getString(R.string.notification_not_registered))
                        .text(getString(R.string.notification_not_registered_register))
                        .icon(R.drawable.ic_notification_register_colored,
                              R.drawable.ic_notification_register)
                        .onClick(PendingIntent.getActivity(this, 0,
                                new Intent(this, SafeViewActivity.class)
                                        .putExtra("data", "http://wi-fi.ru"),
                                Util.pendingFlags(PendingIntent.FLAG_UPDATE_CURRENT)))
                        .channel(Notify.CHANNEL_RESULT)
                        .id(2).locked(false).show();
                break;

            case ERROR:
                notify.hide()
                        .title(getString(R.string.notification_error))
                        .text(getString(R.string.notification_error_log))
                        .icon(R.drawable.ic_notification_error_colored,
                              R.drawable.ic_notification_error)
                        .enabled(!from_debug && (settings.getBoolean("pref_notify_fail", false) || settings.getBoolean("metro_problems_only", false)))
                        .channel(Notify.CHANNEL_RESULT)
                        .id(2).locked(false).show();
                break;

            case NOT_SUPPORTED:
                notify.hide()
                        .title(getString(R.string.notification_unsupported))
                        .text(getString(R.string.notification_error_log))
                        .icon(R.drawable.ic_notification_register_colored,
                              R.drawable.ic_notification_register)
                        .enabled(!from_debug && (settings.getBoolean("pref_notify_fail", false) || settings.getBoolean("metro_problems_only", false)))
                        .channel(Notify.CHANNEL_RESULT)
                        .id(2).locked(false).show();
                break;

            case INTERRUPTED: // impossible, but IDE thinks otherwise
                notify.hide();
                break;
        }

        // Return to defaults: a disabled builder would skip startForeground() on the next start
        notify.setSilent(false);
        notify.id(1)
                .enabled(true)
                .channel(Notify.CHANNEL_ID)
                .onClick(debug_intent)
                .cancelOnClick(false)
                .setTimeoutAfter(0);
        notify.locked(pref_notify_foreground);
    }

    private boolean waitForIP(boolean silent) {
        if (wifi.getIP() != 0 && !wifi.getDns().isEmpty()) return true;

        int count = 0;

        Logger.log(getString(R.string.ip_wait));

        if (!silent)
            notify.title(getString(R.string.ip_wait))
                    .progress(0, true)
                    .show();

        while (wifi.getIP() == 0 || wifi.getDns().isEmpty()) {
            if (!running.sleep(1000)) return false;

            if (pref_ip_wait != 0 && count++ == pref_ip_wait) {
                Logger.log(getString(R.string.error,
                        getString(R.string.ip_wait_result,
                            " " + getString(R.string.not), pref_ip_wait
                        )
                ));
                return false;
            }
        }

        Logger.log(getString(R.string.ip_wait_result, "", count/2));
        return true;
    }

    private Provider.RESULT connect(Provider provider) {
        Provider.RESULT result;
        int count = 0;
        int pref_retry_delay = Util.getIntPreference(this, "pref_retry_delay", 5);

        do {
            if (count > 0) {
                String msg = String.format("%s (%s)",
                                getString(R.string.notification_progress_waiting),
                                getString(R.string.try_out_of, count + 1, pref_retry_count)
                );

                Logger.log(msg);
                notify.text(msg).progress(0, true).show();

                if (!running.sleep(RetryDelay.millis(pref_retry_delay, count, settings.getBoolean("metro_backoff", false)))) {
                    result = Provider.RESULT.INTERRUPTED;
                    break;
                }
            }

            if (!sameWifi()) return Provider.RESULT.INTERRUPTED;
            result = provider.start();

            if (result == Provider.RESULT.NOT_REGISTERED) break;
            if (from_shortcut) break;
        } while (++count < pref_retry_count && running.get() && result == Provider.RESULT.ERROR);

        return result;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;

        // Android O+: startForeground MUST run quickly after startForegroundService(),
        // even if the user disabled "persistent" notification preference.
        notify.locked(true).show();

        // Stop by intent
        if (ACTION_STOP.equals(intent.getAction()) || intent.getBooleanExtra(EXTRA_STOP, false)) {
            pendingRestart = null;
            cancelled = true;
            running.set(false);
            stopIfIdle();
            return START_NOT_STICKY;
        }

        final boolean debug = intent.getBooleanExtra(EXTRA_DEBUG, false);
        final boolean manual = debug || intent.getBooleanExtra(EXTRA_FORCE, false);
        // Includes the window before the executor acquires the lock and after it releases it.
        if (pending_tasks > 0) {
            if (!manual) checkHandover();
            if (manual) {
                automaticRestart = false;
                pendingRestart = new Intent(intent);
                cancelled = true;
                running.set(false);
            }
            return START_NOT_STICKY;
        }
        from_debug = debug;
        from_shortcut = manual;
        String source = debug ? "Started from DebugActivity"
                : manual ? "Started from shortcut" : "Started by system";
        String selected = intent.getStringExtra(EXTRA_SSID);
        SSID = wifi.getSSID(intent);
        if (selected != null && !selected.isEmpty()) {
            Logger.log(this, "Manual network selected: " + selected);
            // Manual pick: use chosen SSID for this run when forced/debug or live SSID unknown.
            if (from_shortcut || WifiUtils.UNKNOWN_SSID.equals(SSID)
                    || SSID == null || SSID.isEmpty()) {
                SSID = selected;
            }
        }

        ConnectionTrace.begin(from_shortcut);
        if (!from_shortcut && Provider.isSSIDDisabled(this, SSID)) {
            ConnectionTrace.mark("disabled");
            Logger.log(this, "Not starting: SSID is disabled by user (" + SSID + ")");
            stopIfIdle();
        } else if (Provider.isSSIDSupported(this, SSID) || from_shortcut ||
                WifiUtils.UNKNOWN_SSID.equals(SSID) || pref_wifi_any_ssid) {
            Logger.log(this, source);
            enqueue(intent);
        } else {
            ConnectionTrace.mark("unknown SSID");
            Logger.log(this, "Not starting: SSID is not supported (" + SSID + ")");
            stopIfIdle();
        }

        return START_NOT_STICKY;
    }

    private void handleIntent(Intent intent) {
        if (!lock.tryLock()) return;
        try {
            if (cancelled) return;
            phase = ConnectionPhase.CONNECTING;
            Logger.log(this, "Broadcast | ConnectionService (RUNNING = true)");
            sendEvent(new Intent(ACTION_EVENT).putExtra(EXTRA_RUNNING, true));

            Logger.date(">>> ");
            Logger.log(getString(R.string.version, Version.getFormattedVersion()));
            Logger.log(getString(R.string.auth_connecting, SSID));

            running.set(true);
            if (cancelled) return;
            boolean first_iteration = true;
            while (sameWifi()) {
                if (!first_iteration) {
                    Logger.log(this, "Still alive!");
                } else {
                    first_iteration = false;
                }

                main();
            }
        } finally {
            try {
                running.set(false);
            } finally {
                phase = phase.stopped();
                lock.unlock();
            }
            if (!cancelled) notify.hide();
            sendEvent(new Intent(ACTION_EVENT).putExtra(EXTRA_RUNNING, false));
            Logger.date("<<< ");
        }
    }

    private void sendEvent(Intent intent) {
        sendBroadcast(intent.setPackage(getPackageName()));
    }

    private boolean ignore_midsession = false;

    private boolean handleMidsession(Gen204 gen_204, Gen204Result res_204) {
        Provider midsession = Provider.find(this, res_204.getFalseNegative())
                .setRunningListener(running)
                .setGen204(gen_204);

        midsession.add(vars -> {
            Gen204Result last_result = gen_204.getLastResult();

            if (last_result != null && last_result.isFalseNegative()) {
                vars.put("result", Provider.RESULT.ERROR);
            }

            return false;
        });

        Logger.log(getString(R.string.auth_midsession_start));
        Logger.log(Logger.LEVEL.DEBUG, "Midsession | Detected (" + midsession.getName() + ")");
        Logger.log(getString(R.string.algorithm_name, midsession.getName()));

        midsession.start(new HashMap<String, Object>() {{
            put("midsession", true);
        }});

        if (!running.sleep(3000)) return false;

        res_204 = gen_204.check(true);

        if (!res_204.isConnected()) {
            Logger.log(this, "Midsession | Connection lost, aborting...");
        } else if (!res_204.isFalseNegative()) {
            Logger.log(this, "Midsession | Solved successfully");
            if (Build.VERSION.SDK_INT >= 21) wifi.report(true);
            ignore_midsession = false;
            return true;
        } else {
            Logger.log(this, "Midsession | Unable to solve, ignoring...");

            String msg = getString(R.string.auth_midsession_fail);
            SpannableString message = new SpannableString(msg);
            message.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    settings.edit().putBoolean("pref_internet_midsession", false).apply();
                    Toast.makeText(ConnectionService.this, R.string.done, Toast.LENGTH_SHORT).show();
                }
            }, msg.indexOf('>'), msg.indexOf('<') + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            Logger.log(message);
        }

        return false;
    }

    private boolean isConnected(Gen204 gen_204) {
        return isConnected(gen_204, null);
    }

    private boolean isConnected(Gen204 gen_204, Gen204Result res_204) {
        if (res_204 == null) {
            Logger.log(this, "Checking internet connection");
            res_204 = gen_204.check(true);
        }

        if (!res_204.isConnected()) {
            return false;
        }

        if (ignore_midsession || !res_204.isFalseNegative()) {
            return res_204.isConnected();
        }

        ignore_midsession = true;

        if (cpf.isApplied()) {
            Logger.log(this, "Midsession | Captive Portal fix is applied");
            return res_204.isConnected();
        }

        if (settings.getBoolean("pref_internet_midsession", false)) {
            boolean solved = handleMidsession(gen_204, res_204);
            res_204 = gen_204.getLastResult();

            if (res_204 == null) {
                res_204 = gen_204.check(true);
            }

            if (solved || !res_204.isConnected()) {
                return res_204.isConnected();
            }
        }

        if (isWifi.get()) {
            return res_204.isConnected();
        }

        String msg = getString(R.string.pref_captive_notification);
        SpannableString spanmsg = new SpannableString(msg);
        spanmsg.setSpan(new ClickableSpan() {
            @Override
            public void onClick(@NonNull View widget) {
                startActivity(
                        new Intent(ConnectionService.this, SettingsActivity.class)
                                .setAction(SettingsActivity.ACTION_MIDSESSION)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                );
            }
        }, msg.indexOf('>'), msg.indexOf('<') + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        Logger.log(spanmsg);

        return res_204.isConnected();
    }

    private void main() {
        notify.icon(R.drawable.ic_notification_connecting_colored,
                    R.drawable.ic_notification_connecting);

        new Notify(this).id(2).hide(); // hide error notification

        boolean unknownNetwork = !from_shortcut && !Provider.isSSIDSupported(this, SSID);

        ConnectionTrace.mark("Wi-Fi / IP / DNS");
        // Wait for IP before detecting the Provider
        if (!waitForIP(unknownNetwork)) {
            ConnectionTrace.mark("IP/DNS unavailable or stopped");
            if (running.get()) {
                notify(Provider.RESULT.ERROR);
                running.set(false);
            }
            return;
        }

        if (!sameWifi()) return;
        if (wifi.isVpnConnected()) {
            Logger.log(Logger.LEVEL.DEBUG, "Warning: VPN detected!");
        }

        ConnectivityManager connectivity = wifi.getConnectivityManager();
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(sessionNetwork);
        boolean captive = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
        NetworkCapabilities active = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
        if (active != null && active.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            ConnectionTrace.mark("mobile default");
        }
        if (captive) ConnectionTrace.mark("Android portal");
        if (unknownNetwork) {
            // Skip the operator-specific DNS heuristic only for explicitly opted-in networks.
            boolean optedInPortal = pref_wifi_any_ssid && captive;
            ConnectionTrace.mark(optedInPortal ? "unknown SSID / portal" : "unknown SSID / DNS probe");
            if (!optedInPortal && !Provider.dnsCheck(this)) {
                ConnectionTrace.mark("no match");
                Logger.log(this, "Stopping by dns probe (unknown network)");
                running.set(false);
                return;
            }
        }

        notify.title(getString(R.string.auth_connecting, SSID))
                .text(getString(R.string.auth_provider_check))
                .progress(0, true)
                .show();

        Gen204 gen_204 = new Gen204(this, running);

        ConnectionTrace.mark("detect portal");
        Provider.ICallback progressCallback = new Provider.ICallback() {
                    @Override
                    public void onProgressUpdate(int progress) {
                        notify.progress(progress).show();
                    }

                    @Override
                    public void onProgressUpdate(int progress, String message) {
                        notify.text(message).progress(progress).show();
                    }
                };
        Provider provider = Provider.find(this, running)
                .setRunningListener(running).setGen204(gen_204).setCallback(progressCallback);
        if (!provider.profile().isEmpty()) ConnectionTrace.mark("MT/" + provider.profile());
        notify.text(getString(R.string.auth_waiting)).show();

        // Try to connect
        Logger.log(getString(R.string.algorithm_name, provider.getName()));
        long started = System.currentTimeMillis();
        ConnectionTrace.mark(provider.getClass().getSimpleName());
        Provider.RESULT result = connect(provider);

        if ((result == Provider.RESULT.ERROR || result == Provider.RESULT.NOT_SUPPORTED)
                && !provider.profile().isEmpty() && sameWifi() && settings.getBoolean("wifi_reserve",true)) {
            Gen204Result fresh = gen_204.check(false);
            if (!sameWifi()) return;
            if (fresh.isConnected()) result = Provider.RESULT.ALREADY_CONNECTED;
            else {
                Provider backup = provider.alternative(fresh.getResponse());
                if (backup!=null && sameWifi()) {
                    ConnectionTrace.mark("reserve/" + backup.getClass().getSimpleName());
                    provider = backup.setRunningListener(running).setGen204(gen_204).setCallback(progressCallback);
                    result = provider.start();
                }
            }
        }
        if ((result == Provider.RESULT.CONNECTED || result == Provider.RESULT.ALREADY_CONNECTED) && sameWifi()) {
            boolean confirmed = gen_204.confirm(sessionNetwork);
            ConnectionTrace.mark(confirmed ? "Wi-Fi HTTPS 204" : "Wi-Fi unconfirmed");
            if (!confirmed) result = Provider.RESULT.ERROR;
        }

        // Ignore stale results after handover.
        if (sameWifi()) {
            ConnectionTrace.mark(result.name());
            if (result == Provider.RESULT.CONNECTED) provider.rememberSuccess();
            if (provider instanceof pw.thedrhax.mosmetro.authenticator.providers.Unknown
                    && (result == Provider.RESULT.ERROR || result == Provider.RESULT.NOT_SUPPORTED)) {
                Logger.log(getString(R.string.portal_manual_hint));
            }
            notify(result);
            if (result != Provider.RESULT.RESTART) {
                history.add(SSID, provider.getName(), result.name(),
                        System.currentTimeMillis() - started);
                StatusWidget.updateAll(this);
            }
        } else {
            return;
        }

        if (wifi.isVpnConnected() && (result == Provider.RESULT.NOT_SUPPORTED || result == Provider.RESULT.ERROR)) {
            Logger.log(getString(R.string.vpn_warning));
        }

        // Stop the service if connection were unsuccessful or started from shortcut
        switch (result) {
            case RESTART:
                Logger.log(this, "Restarting by result (" + result.name() + ")");
                return;
            case CONNECTED:
            case ALREADY_CONNECTED:
                if (Build.VERSION.SDK_INT >= 21) wifi.report(true);

                // Check for midsession in cached Gen204 result
                ignore_midsession = false;
                isConnected(gen_204, gen_204.getLastResult());

                if (!sameWifi()) return;
                completedAt = android.os.SystemClock.elapsedRealtimeNanos();
                phase = ConnectionPhase.success(!from_shortcut || pref_manual_connection_monitoring);
                if (phase == ConnectionPhase.MONITORING) break;
            default:
                Logger.log(this, "Stopping by result (" + result.name() + ")");
                running.set(false);
                return;
        }

        Logger.log(this, "Broadcast | CONNECTED");
        sendEvent(new Intent(ACTION_EVENT_CONNECTED)
                .putExtra("SSID", SSID)
                .putExtra("PROVIDER", provider.getName())
        );

        // Wait while internet connection is available
        long sampleStart = android.os.SystemClock.elapsedRealtime();
        long baseline = RadioStats.baseline(this);
        while (waitForCheck()) {
            if (!sameWifi()) break;
            long before = android.os.SystemClock.elapsedRealtime();
            boolean online = isConnected(gen_204);
            long after = android.os.SystemClock.elapsedRealtime();
            RadioStats.record(this, after - sampleStart, baseline, after - before, online);
            if (!online) {
                if (!settings.getBoolean("wifi_smart",true)) {
                    running.set(false);
                    break;
                }
                ConnectionTrace.mark("recheck Wi-Fi");
                if (!running.sleep(1500) || !sameWifi()) break;
                if (!isConnected(gen_204)) break;
            }
            sampleStart = after;
            baseline = RadioStats.baseline(this);
        }
        phase = running.get() ? ConnectionPhase.CONNECTING : ConnectionPhase.IDLE;

        Logger.log(this, "Broadcast | DISCONNECTED");
        sendEvent(new Intent(ACTION_EVENT_DISCONNECTED));
        // Still running means a reconnect attempt follows: stay foreground, the next
        // iteration updates the notification (re-entering foreground from background may fail)
        if (!running.get()) notify.hide();

        // Try to reconnect the Wi-Fi network
        if (settings.getBoolean("pref_wifi_reconnect", false) && Build.VERSION.SDK_INT < 29) {
            Logger.log(this, "Reconnecting to Wi-Fi");
            wifi.getWifiManager().reassociate();
            wifi.getWifiManager().reconnect();
        }
	}

    public static boolean isRunning() {
        return running.get();
    }

    @Override
    public void onDestroy() {
        ConnectivityManager cm = wifi.getConnectivityManager();
        for (ConnectivityManager.NetworkCallback callback
                : new ConnectivityManager.NetworkCallback[] {networkCallback, wifiCallback}) {
            if (callback == null) continue;
            try {
                cm.unregisterNetworkCallback(callback);
            } catch (RuntimeException ignored) {}
        }

        destroyed = true;
        cancelled = true;
        pendingRestart = null;
        running.set(false);
        executor.shutdown();
        super.onDestroy();
    }

    @Override
    public void onTimeout(int startId, int fgsType) {
        Logger.log(this, "onTimeout(): dataSync limit reached");
        running.set(false);
        cancelled = true;
        pendingRestart = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Logger.log(this, "onTaskRemoved()");
        if (!settings.getBoolean("pref_notify_foreground", true)) {
            Logger.log("Stopping because of task removal");
            running.set(false);
        }
    }
}
