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
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import androidx.preference.PreferenceManager;

import pw.thedrhax.mosmetro.R;
import pw.thedrhax.mosmetro.activities.SettingsActivity;
import pw.thedrhax.util.Notify;
import pw.thedrhax.util.PermissionUtils;
import pw.thedrhax.util.Util;

public class ReceiverService extends Service {
    public static final int NOTIFY_ID = 123;

    private Notify notify;
    private NetworkReceiver receiver;
    private BroadcastReceiver connection_receiver;

    @Override
    public void onCreate() {
        super.onCreate();

        notify = new Notify(this)
                .title(getString(R.string.receiver_service_title))
                .text(getString(R.string.reveiver_service_summary))
                .icon(R.drawable.ic_notification_success_colored, R.drawable.ic_notification_success)
                .onClick(PendingIntent.getActivity(
                        this, 2,
                        new Intent(this, SettingsActivity.class),
                        Util.pendingFlags(PendingIntent.FLAG_UPDATE_CURRENT)
                ))
                .id(NOTIFY_ID)
                .priority(-2)
                .locked(true);
        
        notify.show();
        receiver = new NetworkReceiver().setDynamic(true);
        connection_receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent.getBooleanExtra(ConnectionService.EXTRA_RUNNING, false)) {
                    notify.hide();
                } else {
                    notify.show();
                }
            }
        };

        Util.registerReceiver(
                this,
                connection_receiver,
                new IntentFilter(ConnectionService.ACTION_EVENT),
                false
        );

        IntentFilter filter = new IntentFilter();
        filter.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        filter.addAction(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION);
        Util.registerReceiver(this, receiver, filter, true);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Every startForegroundService() must be followed by startForeground(),
        // even if the notification is hidden right after.
        notify.show();

        if (notify.isForegroundDenied()) {
            stopSelf();
            return START_NOT_STICKY;
        }

        PermissionUtils pu = new PermissionUtils(this);
        SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(this);

        if (!settings.getBoolean("pref_location_ignore_autoconnect", false)
                && Build.VERSION.SDK_INT >= 28
                && !pu.canReadWifiSsid()) {
            notify.hide();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (ConnectionService.isRunning()) {
            notify.hide();
        }

        return START_STICKY;
    }

    @Override
    @androidx.annotation.RequiresApi(35)
    public void onTimeout(int startId, int fgsType) {
        // Android 15+: dataSync quota (6h/24h) exhausted; must stop within seconds or crash.
        notify.hide();
        stopSelf();
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(receiver);
        unregisterReceiver(connection_receiver);

        if (ConnectionService.isRunning() && !AutoConnect.isEnabled(this)) {
            Util.startService(
                    this,
                    new Intent(this, ConnectionService.class)
                            .setAction(ConnectionService.ACTION_STOP)
            );
        }

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
