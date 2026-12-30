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

package pw.thedrhax.util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.SupplicantState;
import android.os.Build;
import androidx.preference.PreferenceManager;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

public class WifiUtils {
    public static final String UNKNOWN_SSID = "<unknown ssid>";

    private final SharedPreferences settings;
    private final ConnectivityManager cm;
    private final WifiManager wm;

    public WifiUtils(@NonNull Context context) {
        this.settings = PreferenceManager.getDefaultSharedPreferences(context);
        this.cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        this.wm = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    /*
     * Read-only methods
     */

    // Wi-Fi connectivity conditions
    public boolean isConnected(String SSID) {
        if (!wm.isWifiEnabled()) return false;
        if (!getSSID().equalsIgnoreCase(SSID)) return false;
        return true;
    }

    // Clear SSID from platform-specific symbols
    private static String clear (String text) {
        return (text != null && !text.isEmpty()) ? text.replace("\"", "") : UNKNOWN_SSID;
    }

    // Get WifiInfo from Intent or, if not available, from WifiManager / NetworkCapabilities
    public WifiInfo getWifiInfo(Intent intent) {
        if (intent != null) {
            WifiInfo result = intent.getParcelableExtra(WifiManager.EXTRA_WIFI_INFO);
            if (result != null) return result;
        }

        if (Build.VERSION.SDK_INT >= 29) {
            WifiInfo fromCaps = getWifiInfoFromCapabilities();
            if (fromCaps != null) return fromCaps;
        }

        return wm.getConnectionInfo();
    }

    @Nullable
    @RequiresApi(29)
    private WifiInfo getWifiInfoFromCapabilities() {
        Network network = cm.getActiveNetwork();
        if (network == null) {
            network = getNetwork(ConnectivityManager.TYPE_WIFI);
        }
        if (network == null) return null;

        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            return null;
        }

        Object transport = caps.getTransportInfo();
        if (transport instanceof WifiInfo) {
            return (WifiInfo) transport;
        }
        return null;
    }

    // Get SSID from Intent's EXTRA_WIFI_INFO (API > 14)
    public String getSSID(Intent intent) {
        return clear(getWifiInfo(intent).getSSID());
    }

    // Get SSID directly from WifiManager
    public String getSSID() {
        return getSSID(null);
    }

    /** True when SSID could not be read (usually missing location / nearby Wi‑Fi permission). */
    public boolean isSsidUnknown() {
        String ssid = getSSID();
        return UNKNOWN_SSID.equalsIgnoreCase(ssid) || ssid.isEmpty();
    }

    // Get current IP from WifiManager
    public int getIP() {
        return wm.getConnectionInfo().getIpAddress();
    }

    @RequiresApi(21)
    public LinkProperties getLinkProperies() {
        Network network = getNetwork(ConnectivityManager.TYPE_WIFI);
        if (network == null) return null;
        return cm.getLinkProperties(network);
    }

    // Get IP addresses of DNS servers from DHCP
    public List<InetAddress> getDns() {
        if (Build.VERSION.SDK_INT >= 21) {
            LinkProperties props = getLinkProperies();
            if (props != null) {
                List<InetAddress> dns = props.getDnsServers();
                if (!dns.isEmpty()) {
                    return dns;
                }
            }
        }

        DhcpInfo dhcp = wm.getDhcpInfo();
        List<InetAddress> result = new LinkedList<>();

        try {
            if (dhcp.dns1 != 0)
                result.add(Util.intToAddr(dhcp.dns1));

            if (dhcp.dns2 != 0)
                result.add(Util.intToAddr(dhcp.dns2));
        } catch (UnknownHostException ignored) {}

        return result;
    }

    // Get main Wi-Fi radio state (on/off), not association state
    public boolean isEnabled() {
        return wm.isWifiEnabled();
    }

    // True when the device is associating / associated with an AP
    public boolean isAssociated() {
        WifiInfo info = wm.getConnectionInfo();
        if (info == null) return false;

        SupplicantState state = info.getSupplicantState();
        Logger.log(this, "SupplicantState is: " + state);

        switch (state) {
            case AUTHENTICATING:
            case ASSOCIATING:
            case ASSOCIATED:
            case FOUR_WAY_HANDSHAKE:
            case GROUP_HANDSHAKE:
            case COMPLETED:
                return true;
            default:
                return false;
        }
    }

    // Get Private DNS state (API 28+)
    public boolean isPrivateDnsActive() {
        if (Build.VERSION.SDK_INT < 28) return false;
        LinkProperties props = getLinkProperies();
        if (props == null) return false;
        return props.isPrivateDnsActive();
    }

    // Get Network by type
    @Nullable
    @RequiresApi(21)
    public Network getNetwork(int type) {
        if (type == ConnectivityManager.TYPE_WIFI) {
            Network preferred = cm.getActiveNetwork();
            if (isPhysicalWifi(preferred)) return preferred;
            // Android may keep mobile data as default until the Wi-Fi portal is cleared.
            Network candidate = null;
            int best = 0;
            for (Network network : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps == null) continue;
                int rank = WifiChoice.rank(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN),
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL),
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
                if (rank > best) {
                    candidate = network;
                    best = rank;
                }
            }
            return candidate;
        }
        for (Network network : cm.getAllNetworks()) {
            NetworkInfo info = cm.getNetworkInfo(network);
            if (info != null && info.getType() == type) {
                return network;
            }
        }
        return null;
    }

    public boolean isVpnConnected() {
        if (Build.VERSION.SDK_INT < 21) return false;
        return getNetwork(ConnectivityManager.TYPE_VPN) != null;
    }

    /*
     * Control methods
     */

    private boolean isPhysicalWifi(Network network) {
        NetworkCapabilities caps = network == null ? null : cm.getNetworkCapabilities(network);
        return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
    }

    // One authentication worker owns the process binding, including DNS callbacks.
    private static Network sessionWifi;
    private static Network previousBinding;

    public void beginSession(Network network) {
        synchronized (WifiUtils.class) {
            previousBinding = cm.getBoundNetworkForProcess();
            sessionWifi = network;
        }
    }

    public void endSession() {
        synchronized (WifiUtils.class) {
            Network old = sessionWifi;
            sessionWifi = null;
            if (old != null && old.equals(cm.getBoundNetworkForProcess())) {
                if (!cm.bindProcessToNetwork(previousBinding)) cm.bindProcessToNetwork(null);
            }
            previousBinding = null;
        }
    }

    public boolean bindToWifi() {
        synchronized (WifiUtils.class) {
            if (sessionWifi == null) return true;
            Network current = getNetwork(ConnectivityManager.TYPE_WIFI);
            if (!sessionWifi.equals(current)) return false;
            if (!settings.getBoolean("pref_wifi_bind", true)) return true;
            return current.equals(cm.getBoundNetworkForProcess()) || cm.bindProcessToNetwork(current);
        }
    }

    // Report connectivity status to system
    @RequiresApi(21)
    public void report(boolean status) {
        Network network = getNetwork(ConnectivityManager.TYPE_WIFI);
        if (network == null) return;

        if (Build.VERSION.SDK_INT >= 23)
            cm.reportNetworkConnectivity(network, status);
        else
            cm.reportBadNetwork(network);
    }

    /*
     * External access
     */

    public ConnectivityManager getConnectivityManager() {
        return cm;
    }

    public WifiManager getWifiManager() {
        return wm;
    }
}
