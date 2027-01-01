package pw.thedrhax.mosmetro.widgets

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.*
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.services.AutoConnect
import java.time.LocalDate

internal fun isNewYear(date: LocalDate) =
    (date.monthValue == 12 && date.dayOfMonth >= 15) ||
        (date.monthValue == 1 && date.dayOfMonth <= 14)

class NetworkCard(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs),
    SharedPreferences.OnSharedPreferenceChangeListener {
    private val cm = context.getSystemService(ConnectivityManager::class.java)!!
    private val history = pw.thedrhax.util.ConnectionHistory(context)
    private val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
    private var registered = false
    private var festive = false
    private val updates = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = render()
        override fun onLost(network: Network) = render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setOnClickListener {
            val intent = Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (_: android.content.ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        findViewById<android.widget.Button>(R.id.metro_report).setOnClickListener {
            render()
            val report = listOf(pw.thedrhax.mosmetro.services.ConnectionTrace.report(),
                findViewById<TextView>(R.id.metro_state).text,
                findViewById<TextView>(R.id.metro_mode).text,
                findViewById<TextView>(R.id.metro_detail).text).joinToString("\n")
            context.getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText("WifiMetro", report))
            if (android.os.Build.VERSION.SDK_INT < 33)
                android.widget.Toast.makeText(context, R.string.m3_copied, android.widget.Toast.LENGTH_SHORT).show()
        }
        findViewById<TextView>(R.id.metro_expand).setOnClickListener {
            val detail = findViewById<TextView>(R.id.metro_detail)
            val open = detail.visibility != VISIBLE
            if (open) render()
            detail.visibility = if (open) VISIBLE else GONE
            findViewById<TextView>(R.id.metro_report).visibility = detail.visibility
            (it as TextView).setText(if (open) R.string.m3_close else R.string.m3_diagnostics)
        }
        prefs.registerOnSharedPreferenceChangeListener(this)
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        registered = runCatching {
            cm.registerNetworkCallback(request, updates, Handler(Looper.getMainLooper()))
        }.isSuccess
        render()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        if (registered) runCatching { cm.unregisterNetworkCallback(updates) }
        registered = false
        super.onDetachedFromWindow()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == "connection_history" || key == null || key == AutoConnect.PREF_ENABLED || key == AutoConnect.PREF_PERSISTENT) render()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) render()
    }

    @Suppress("DEPRECATION")
    private fun render() {
        if (!isAttachedToWindow) return
        val wifi = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
            .filter { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }
        val state = when {
            wifi.isEmpty() -> R.string.metro_offline
            wifi.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } -> R.string.metro_online
            wifi.any { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) } -> R.string.metro_login
            else -> R.string.metro_wait
        }
        val now = System.currentTimeMillis()
        val start = java.time.LocalDate.now().minusDays(6)
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val recent = history.read().filter { it.timestamp in start..now }
        val stats = if (recent.isEmpty()) context.getString(R.string.metro_empty)
            else "${recent.count { it.isSuccess }}/${recent.size}"
        fun line(label: Int, flag: Boolean) = context.getString(label) + " · " +
            context.getString(if (flag) R.string.metro_yes else R.string.metro_no)
        findViewById<TextView>(R.id.metro_detail).text = listOf(
            context.getString(R.string.metro_stats) + " · " + stats,
            line(R.string.metro_vpn, cm.getNetworkCapabilities(cm.activeNetwork)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true),
            line(R.string.metro_location, context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                == android.content.pm.PackageManager.PERMISSION_GRANTED),
            line(R.string.metro_background, context.getSystemService(android.app.ActivityManager::class.java)?.isBackgroundRestricted == true),
            line(R.string.metro_notifications, androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled())
        ).joinToString("\n")
        findViewById<TextView>(R.id.metro_state).setText(state)
        val mode = findViewById<TextView>(R.id.metro_mode)
        val holiday = isNewYear(LocalDate.now())
        if (holiday != festive) {
            festive = holiday
            mode.setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (holiday) R.drawable.metro_winter else R.drawable.metro_signal, 0,
                if (holiday) R.drawable.metro_snow else 0, 0
            )
        }
        mode.setText(when {
            !AutoConnect.isEnabled(context) -> R.string.metro_manual
            AutoConnect.isPersistent(context) -> R.string.metro_service
            else -> R.string.metro_auto
        })
    }
}
