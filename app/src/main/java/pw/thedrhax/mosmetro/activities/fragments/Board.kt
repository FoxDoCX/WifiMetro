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
        val hour = java.time.LocalTime.now().hour
        box.addView(TextView(c).apply {
            text = when (hour) { in 5..11 -> "Доброе утро"; in 12..17 -> "Добрый день"; in 18..22 -> "Добрый вечер"; else -> "Доброй ночи" }
            setTextColor(p.ink)
            textSize = 23f
            setPadding(0,p.dp(4),0,p.dp(12))
            isAccessibilityHeading = true
        })
        val start = stations[prefs.getString("from",null)]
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
        row(cell("Тройка","wallet"),cell("Wi-Fi","wifi"),cell("Помощь","help"))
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
