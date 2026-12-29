package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.preference.Preference
import androidx.recyclerview.widget.RecyclerView
import pw.thedrhax.mosmetro.R
import pw.thedrhax.util.ConnectionHistory
import pw.thedrhax.util.ThemeUtils
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.function.IntConsumer

object MetroUi {
    internal class Palette(val c: Context) {
        val dark = ThemeUtils.isDark(c)
        val ink = c.getColor(if (dark) R.color.textPrimaryDarkTheme else R.color.textPrimary)
        val muted = c.getColor(if (dark) R.color.textSecondaryDarkTheme else R.color.textSecondary)
        private val prefs = c.getSharedPreferences("metro",0)
        val oled = dark && prefs.getBoolean("oled",false)
        val accent = if (android.os.Build.VERSION.SDK_INT >= 31 && prefs.getBoolean("dynamic",false))
            c.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_700)
            else c.getColor(if (dark) R.color.colorAccentDarkTheme else R.color.colorAccent)
        val surface = if (oled) android.graphics.Color.BLACK else c.getColor(if (dark) R.color.bgSurfaceDarkTheme else R.color.bgSurface)
        val selection = if (dark) 0xff153C38.toInt() else c.getColor(R.color.colorAccentSoft)
        fun dp(n: Int) = (n*c.resources.displayMetrics.density).toInt()
        fun shape(color: Int, radius: Int = 14) = GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setColor(color)
        }
    }

    @JvmStatic fun style(f: NestedFragment) {
        val list = f.listView
        val p = Palette(list.context)
        f.setDivider(null)
        list.setPadding(p.dp(16), p.dp(4), p.dp(16), p.dp(16))
        list.clipToPadding = false
        list.scrollBarStyle = View.SCROLLBARS_OUTSIDE_OVERLAY
        list.addOnChildAttachStateChangeListener(object: RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewDetachedFromWindow(v: View) {}
            override fun onChildViewAttachedToWindow(v: View) {
                val title = v.findViewById<TextView>(android.R.id.title) ?: return
                val lp = v.layoutParams as RecyclerView.LayoutParams
                lp.bottomMargin = p.dp(8)
                if (v.isClickable || v.isFocusable || v.findViewById<TextView>(android.R.id.summary)?.visibility == View.VISIBLE) {
                    v.background = RippleDrawable(ColorStateList.valueOf(0x3025bba4), p.shape(p.surface), null)
                    title.setTextColor(p.ink)
                    title.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    title.textSize = 16f
                    v.findViewById<TextView>(android.R.id.summary)?.setTextColor(p.muted)
                } else if (v.isEnabled) title.setTextColor(p.accent)
            }
        })
    }

    @JvmStatic fun wrap(f: SettingsFragment, content: View, initial: Int, save: IntConsumer): View {
        val c = content.context
        val p = Palette(c)
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if(p.oled) { root.setBackgroundColor(0xff000000.toInt()); content.setBackgroundColor(0xff000000.toInt()); f.listView.setBackgroundColor(0xff000000.toInt()) }
        root.addView(content, LinearLayout.LayoutParams(-1,0,1f))
        val stats = ScrollView(c)
        root.addView(stats, LinearLayout.LayoutParams(-1,0,1f))
        val panel = FrameLayout(c)
        root.addView(panel, LinearLayout.LayoutParams(-1,0,1f))
        val nav = LinearLayout(c).apply {
            setBackgroundColor(p.surface)
            setPadding(p.dp(8),p.dp(8),p.dp(8),p.dp(8))
            isBaselineAligned = false
        }
        root.addView(nav,-1,-2)
        val labels = listOf(R.string.m3_home,R.string.map_tab,R.string.m3_stats,R.string.m3_settings)
        val icons = listOf(R.drawable.m3_home,R.drawable.metro_fold,R.drawable.m3_stats,R.drawable.m3_settings)
        val buttons = labels.map { id ->
            TextView(c).apply {
                setText(id)
                gravity = Gravity.CENTER
                textSize = 12f
                compoundDrawablePadding = p.dp(4)
                minimumHeight = p.dp(60)
                setPadding(0,p.dp(6),0,p.dp(6))
                isFocusable = true
                nav.addView(this,LinearLayout.LayoutParams(0,-1,1f))
            }
        }
        fun pref(key: String) = requireNotNull(f.findPreference<Preference>(key))
        pref("pref_history").isVisible = false
        val back = object : androidx.activity.OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { buttons.first().performClick() }
        }
        f.requireActivity().onBackPressedDispatcher.addCallback(f.viewLifecycleOwner, back)
        fun select(index: Int) {
            back.isEnabled = index != 0
            save.accept(index)
            content.visibility = if (index == 0 || index == 3) View.VISIBLE else View.GONE
            stats.visibility = if (index == 2) View.VISIBLE else View.GONE
            panel.visibility = if (index == 1) View.VISIBLE else View.GONE
            (f.requireActivity() as androidx.appcompat.app.AppCompatActivity).supportActionBar
                ?.apply {
                    if(index==1) hide() else { setTitle(R.string.app_name); show() }
                }
            if (index == 1 && panel.childCount > 0 && (panel.getChildAt(0) as MetroPanel).stale()) panel.removeAllViews()
            if (index == 1 && panel.childCount == 0) panel.addView(MetroPanel(p))
            if (index == 2) {
                stats.removeAllViews()
                stats.addView(week(p).apply {
                    addView(TextView(c).apply {
                        setTextColor(p.ink)
                        textSize = 16f
                        text = "Мои поездки\n\n"+TripStats.summary(c)+"\n\n"+RadioStats.report(c)
                        setPadding(0,p.dp(20),0,p.dp(12))
                    })
                    addView(Button(c).apply {
                        text = "Очистить статистику поездок"
                        setOnClickListener {
                            android.app.AlertDialog.Builder(c).setMessage("Удалить счётчики поездок за всё время?")
                                .setNegativeButton(android.R.string.cancel,null)
                                .setPositiveButton(android.R.string.ok) { _,_ -> TripStats.clear(c); select(2) }.show()
                        }
                    })
                    addView(Button(c).apply {
                        setText(R.string.m3_history)
                        setOnClickListener {
                            val history = pref("pref_history")
                            history.onPreferenceClickListener?.onPreferenceClick(history)
                        }
                    })
                })
                stats.scrollTo(0,0)
            }
            for (key in listOf("metro_status","metro_board","metro_quick")) pref(key).isVisible = index == 0
            for (key in listOf("metro_tools","pref_category_main","metro_about")) pref(key).isVisible = index == 3
            buttons.forEachIndexed { i,b ->
                val selected = i == index
                val color = if (selected) p.accent else p.muted
                b.isSelected = selected
                b.typeface = if (selected) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
                b.setTextColor(color)
                b.background = if (selected) p.shape(p.selection) else null
                val icon = androidx.appcompat.content.res.AppCompatResources.getDrawable(c,icons[i])?.mutate()
                icon?.setTint(color)
                b.setCompoundDrawablesWithIntrinsicBounds(null,icon,null,null)
            }
        }
        for (key in listOf("updates","location","tools")) {
            pref("tool_"+key).setOnPreferenceClickListener {
                select(1)
                (panel.getChildAt(0) as MetroPanel).shortcut(key)
                true
            }
        }
        buttons.forEachIndexed { i,b -> b.setOnClickListener { select(i) } }
        f.listView.addOnChildAttachStateChangeListener(object: RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewDetachedFromWindow(v: View) {}
            override fun onChildViewAttachedToWindow(v: View) {
                val box = v.findViewById<LinearLayout>(R.id.metro_board) ?: return
                Board.fill(box,p) { key ->
                    select(1)
                    (panel.getChildAt(0) as MetroPanel).shortcut(key)
                }
            }
        })
        val intent = f.requireActivity().intent
        val shortcut = intent.getStringExtra("metroQuick")
        intent.removeExtra("metroQuick")
        if (shortcut in listOf("home","office","stars","tools","updates","search","help")) {
            select(1)
            (panel.getChildAt(0) as MetroPanel).post { (panel.getChildAt(0) as MetroPanel).shortcut(shortcut!!) }
        } else select(initial)
        return root
    }

    private fun week(p: Palette): LinearLayout {
        val c = p.c
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val days = (6 downTo 0).map { today.minusDays(it.toLong()) }
        val start = days.first().atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = ConnectionHistory(c).read().filter { it.timestamp in start..now }
        val ok = rows.filter { it.isSuccess }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            val pad = p.dp(18)
            setPadding(pad,pad,pad,pad)
        }
        fun label(value: String, size: Int, color: Int) {
            body.addView(TextView(c).apply {
                text = value
                textSize = size.toFloat()
                setTextColor(color)
                setPadding(0,p.dp(6),0,p.dp(6))
                if (size >= 20) setTypeface(null,Typeface.BOLD)
            })
        }
        label(c.getString(R.string.m3_week),24,p.ink)
        label(c.getString(R.string.m3_success),15,p.muted)
        label(if (rows.isEmpty()) c.getString(R.string.m3_empty)
              else "${ok.size} / ${rows.size}   ·   ${100 * ok.size / rows.size}%",24,p.accent)
        val fmt = DateTimeFormatter.ofPattern("EEE, dd.MM")
        for (day in days) {
            val daily = rows.filter { java.time.Instant.ofEpochMilli(it.timestamp).atZone(zone).toLocalDate() == day }
            val success = daily.count { it.isSuccess }
            label(day.format(fmt) + "     " + success + " / " + daily.size,15,p.ink)
            body.addView(ProgressBar(c,null,android.R.attr.progressBarStyleHorizontal).apply {
                max = daily.size.coerceAtLeast(1)
                progress = success
                progressTintList = ColorStateList.valueOf(p.accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },-1,p.dp(12))
        }
        if (ok.isNotEmpty()) {
            label(c.getString(R.string.m3_average),15,p.muted)
            label("%.1f".format(ok.map { it.duration }.average()/1000) + " " + c.getString(R.string.m3_seconds),22,p.ink)
        }
        label(c.getString(R.string.m3_limit),13,p.muted)
        return body
    }
}
