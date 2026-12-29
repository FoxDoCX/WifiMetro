package pw.thedrhax.mosmetro.activities.fragments

import android.widget.*
import android.view.Gravity
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.Intent
import pw.thedrhax.mosmetro.activities.SettingsActivity

internal object Board {
    fun fill(box: LinearLayout,p: MetroUi.Palette,open: (String)->Unit) {
        box.removeAllViews()
        val c = box.context
        val prefs = c.getSharedPreferences("metro",0)
        val pack = MapPack.current(c)
        val data = pack.travel(c)
        val net = MetroNetwork(pack.open(c,"metro.tsv"))
        val stations = net.stops.associateBy { it.key }
        val closed = data.active().map { it.key }.toSet()
        fun cell(title: String,key: String,size: Int = 15) = TextView(c).apply {
            text = title
            gravity = Gravity.CENTER
            textSize = size.toFloat()
            minimumHeight = p.dp(52)
            setPadding(p.dp(8),p.dp(8),p.dp(8),p.dp(8))
            setTextColor(p.ink)
            background = p.shape(p.surface)
            isFocusable = true
            setOnClickListener { open(key) }
        }
        fun row(vararg cells: TextView) {
            val line = LinearLayout(c).apply { isBaselineAligned = false }
            cells.forEachIndexed { i,v -> line.addView(v,LinearLayout.LayoutParams(0,-1,1f).apply {
                if (i>0) marginStart = p.dp(4)
                if (i<cells.lastIndex) marginEnd = p.dp(4)
            }) }
            box.addView(line,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = p.dp(8) })
        }
        val title = java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMMM",java.util.Locale("ru")))
        box.addView(TextView(c).apply {
            text = "Поездки · "+title
            setTextColor(p.ink)
            textSize = 23f
            setPadding(0,p.dp(4),0,p.dp(12))
            isAccessibilityHeading = true
        })
        val start = stations[prefs.getString("from",null)]
        val allowed = c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)==android.content.pm.PackageManager.PERMISSION_GRANTED
        val lastFix = if (!allowed) null else try {
            val lm = c.getSystemService(android.location.LocationManager::class.java)
            lm?.let { manager -> manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.filter {
                it.hasAccuracy() && it.accuracy<1000 && (android.os.SystemClock.elapsedRealtimeNanos()-it.elapsedRealtimeNanos) in 0L..120000000000L
            }.maxByOrNull { it.elapsedRealtimeNanos } }
        } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
        val near = lastFix?.let { loc ->
            fun distance(s: MetroNetwork.Stop) = kotlin.math.hypot((loc.longitude-37.62)*6250-s.x,(55.755-loc.latitude)*11100-s.y)*10
            net.stops.minByOrNull(::distance)?.takeIf { distance(it)<15000 }?.let { it.name+" · ≈ "+distance(it).toInt()+" м" }
        }
        row(cell(near ?: "Найти ближайшую станцию","location",16).apply {
            setTextColor(p.accent)
            gravity = Gravity.CENTER
        })
        val now=java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Moscow"))
        if(start!=null){
            Crowd.estimate(prefs,start.key,now.dayOfWeek.value,now.hour)?.let {
                row(cell(start.name+" · ≈ "+it+"\nВ этот час по "+if(now.dayOfWeek.value<=5) "будням" else "выходным","tools",14))
            }
        }
        val pending = start!=null && stations[prefs.getString("to",null)]==null
        row(cell(if (pending) "Куда едем?" else "Отправление","search",18).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(p.dp(16),0,p.dp(16),0)
            background = p.shape(p.selection)
            setTextColor(p.accent)
            val icon = c.getDrawable(android.R.drawable.ic_menu_search)?.mutate()
            icon?.setTint(p.accent)
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon,null,null,null)
            compoundDrawablePadding = p.dp(12)
        })
        fun place(key: String,title: String): TextView {
            val dest = stations[prefs.getString(key,null)]
            val start = stations[prefs.getString("from",null)]
            val time = if (dest!=null && start!=null && start!=dest)
                net.available(start,dest,MetroNetwork.Mode.FAST,closed)?.minutes else null
            return cell(title+(time?.let { " · ≈ $it мин" } ?: "")+(dest?.let { "\n"+it.name } ?: ""),key)
        }
        row(place("home","Дом"),place("office","Работа"))
        val last = prefs.getString("trips","").orEmpty().lineSequence().first().split('|').mapNotNull { stations[it]?.name }
        row(cell(if (last.size>=2) "Недавние   ·   "+last.take(2).joinToString(" → ")+if (last.size==3) "\nЧерез "+last.last() else "" else "Недавние маршруты","recent",14))
        row(cell("Тройка","wallet"),cell("Избранное","stars"),cell("Помощь","help"))
        val signal = TravelWidget.wifi(c)
        if (signal.contains("Мбит") || signal.contains("dBm")) row(cell(signal,"wifi",14))
        val checked=MapSync.source(c).getLong("checked",0)
        val date=if(checked==0L) "Проверить данные" else "Проверка · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(checked))
        row(cell(date,"updates",14))
        if(prefs.getBoolean("starAlert",false)) Updates.schedule(c)
        if (closed.isNotEmpty()) row(cell("Закрытые станции · "+closed.size,"updates"))
        val manager = c.getSystemService(ShortcutManager::class.java) ?: return
        val free = manager.maxShortcutCountPerActivity-manager.manifestShortcuts.size
        if (free > 0 && manager.dynamicShortcuts.isEmpty() && !manager.isRateLimitingActive) {
            val choices = listOf("search" to "Маршрут","home" to "Дом","office" to "Работа","help" to "Помощь")
                .take(free).map { (key,title) ->
                    ShortcutInfo.Builder(c,key).setShortLabel(title)
                        .setIntent(Intent(c,SettingsActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("metroQuick",key)).build()
                }
            try { manager.setDynamicShortcuts(choices) } catch (_: IllegalArgumentException) {
                // Some launchers reserve more slots for manifest shortcuts.
            }
        }
    }
}
