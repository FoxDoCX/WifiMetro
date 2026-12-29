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
        val prefs=c.getSharedPreferences("metro",0)
        val pack=MapPack.current(c)
        val net=MetroNetwork(pack.open(c,"metro.tsv"))
        val closed=pack.travel(c).active().map { it.key }.toSet()
        val saved=net.stops.associateBy { it.key }
        val origin=saved[prefs.getString("from",null)]
        for((id,key,title) in listOf(Triple(R.id.quick_work,"office","Работа"),Triple(R.id.quick_home,"home","Дом"))){
            val dest=saved[prefs.getString(key,null)]
            val caption=when {
                dest==null -> title
                dest.key in closed -> "$title\nЗакрыто"
                origin==null || origin==dest -> title+"\n"+dest.name
                else -> net.available(origin,dest,MetroNetwork.Mode.FAST,closed)?.let { title+"\n≈ "+it.minutes+" мин" } ?: "$title\nНет пути"
            }
            views.setTextViewText(id,caption)
        }
        val lines=prefs.getStringSet("stars",emptySet()).orEmpty().map { it.substringBefore("/") }.toSet()
        val affected=closed.map { it.substringBefore("/") }.filter { it in lines }.distinct()
        if(lines.isNotEmpty() && affected.isEmpty()) views.setTextViewText(R.id.quick_star,"Линии ★\nБез закрытий")
        if(affected.isNotEmpty()) views.setTextViewText(R.id.quick_star,"Закрытия\n"+affected.joinToString())
        manager.updateAppWidget(ids,views)
    }

    companion object {
        fun refresh(c:Context){
            val manager=AppWidgetManager.getInstance(c)
            val ids=manager.getAppWidgetIds(ComponentName(c,TravelWidget::class.java))
            if(ids.isNotEmpty()) TravelWidget().onUpdate(c,manager,ids)
        }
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
            val info = (caps.transportInfo as? WifiInfo) ?: runCatching {
                @Suppress("DEPRECATION")
                c.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)?.connectionInfo
            }.getOrNull()
            val db = info?.rssi?.takeIf { it in -126..-1 }
            val speed=info?.linkSpeed?.takeIf { it>0 }
            return "Wi-Fi · "+status+(speed?.let { " · канал $it Мбит/с" } ?: "")+(db?.let { " · "+it+" dBm" } ?: "")
        }
    }
}
