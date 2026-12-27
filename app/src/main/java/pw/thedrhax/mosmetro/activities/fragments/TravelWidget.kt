package pw.thedrhax.mosmetro.activities.fragments

import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import android.net.*
import android.net.wifi.WifiInfo
import android.widget.RemoteViews
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.activities.SettingsActivity

class TravelWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(c.packageName,R.layout.travel_widget)
        listOf(R.id.quick_home,R.id.quick_work,R.id.quick_star).forEachIndexed { index,id ->
            val dest = listOf("home","office","stars")[index]
            val open = Intent(c,SettingsActivity::class.java).putExtra("metroQuick",dest)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            views.setOnClickPendingIntent(id,PendingIntent.getActivity(c,320+index,open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        }
        manager.updateAppWidget(ids,views)
    }

    companion object {
        internal fun trip(c: Context,next: String?) {
            val manager = AppWidgetManager.getInstance(c)
            val ids = manager.getAppWidgetIds(ComponentName(c,TravelWidget::class.java))
            if (ids.isEmpty()) return
            if (next == null) TravelWidget().onUpdate(c,manager,ids)
            else {
                val views = RemoteViews(c.packageName,R.layout.travel_widget)
                views.setTextViewText(R.id.quick_star,if (next=="Пауза") next else "Далее\n"+next)
                views.setOnClickPendingIntent(R.id.quick_star,PendingIntent.getActivity(c,331,
                    Intent(c,SettingsActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                    PendingIntent.FLAG_IMMUTABLE))
                manager.partiallyUpdateAppWidget(ids,views)
            }
        }
        @JvmStatic fun wifi(c: Context): String {
            val cm = c.getSystemService(ConnectivityManager::class.java) ?: return "Wi-Fi · —"
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "Wi-Fi · не основная сеть"
            val status = when {
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "Интернет подтверждён Android"
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) -> "Требуется вход"
                else -> "Интернет не подтверждён"
            }
            val db = (caps.transportInfo as? WifiInfo)?.rssi?.takeIf { it in -126..-1 }
            return "Wi-Fi · "+status+(db?.let { " · "+it+" dBm" } ?: "")
        }
    }
}
