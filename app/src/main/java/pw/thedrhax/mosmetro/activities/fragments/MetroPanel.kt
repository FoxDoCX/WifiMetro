package pw.thedrhax.mosmetro.activities.fragments

import android.view.*
import android.widget.*
import android.graphics.Typeface
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop

internal class MetroPanel(private val p: MetroUi.Palette): LinearLayout(p.c) {
    private val net = MetroNetwork(context.assets.open("metro.tsv"))
    private val prefs = context.getSharedPreferences("metro",0)
    private val stars = prefs.getStringSet("stars",emptySet()).orEmpty().toMutableSet()
    private fun saved(k: String) = net.stops.find { it.key == prefs.getString(k,null) }
    private var from = saved("from")
    private var to = saved("to")
    private var mode = MetroNetwork.Mode.FAST
    private val map = MetroCanvas(p,net) { stationInfo(it) }
    private val ru = resources.configuration.locales[0].language == "ru"
    private fun tr(russian: String, english: String) = if (ru) russian else english
    private val modes = listOf(tr("Быстрее","Fastest"),tr("Меньше пересадок","Fewer changes"),tr("Меньше пешком","Less walking"))
    private val card = LinearLayout(context)
    private fun str(id: Int) = context.getString(id)
    private fun dp(n: Int) = p.dp(n)
    private fun button(label: String,size: Int = 16, action: () -> Unit) = TextView(context).apply {
        text = label
        textSize = size.toFloat()
        setTextColor(p.ink)
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        isFocusable = true
        background = p.shape(p.surface)
        setOnClickListener { action() }
    }
    private fun weight() = LayoutParams(0,-2,1f)
    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    init {
        val wide = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        orientation = if (wide) HORIZONTAL else VERTICAL
        val frame = FrameLayout(context)
        addView(frame,if (wide) LayoutParams(0,-1,1f) else LayoutParams(-1,0,1f))
        frame.addView(map)
        map.transparency = prefs.getInt("cityTransparency",35)
        val bar = LinearLayout(context).apply {
            background = p.shape(p.surface,17)
            elevation = dp(4).toFloat()
            isBaselineAligned = false
            addView(button(str(R.string.map_search)) { search(from == null || to != null) }.apply {
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(p.muted)
                setPadding(dp(16),0,0,0)
                setCompoundDrawablesWithIntrinsicBounds(R.drawable.metro_search,0,0,0)
                androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,android.content.res.ColorStateList.valueOf(p.muted))
                compoundDrawablePadding = dp(10)
            },weight())
            addView(button("☆",25) { search(from == null || to != null,true) }.apply {
                contentDescription = str(R.string.map_favorites)
            },dp(52),-2)
        }
        frame.addView(bar,FrameLayout.LayoutParams(-1,-2).apply { setMargins(dp(14),dp(12),dp(14),0) })
        val adjust = LinearLayout(context).apply {
            visibility = GONE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12),0,0,0)
            background = p.shape(p.surface,17)
            elevation = dp(5).toFloat()
        }
        val percent = label("",14,p.ink)
        fun report(value: Int) {
            percent.text = context.getString(R.string.map_opacity_value,value)
        }
        report(map.transparency)
        val slider = SeekBar(context).apply {
            contentDescription = str(R.string.map_transparency)
            max = 100
            progress = map.transparency
            progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
            thumbTintList = progressTintList
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(p.muted)
            setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar,value: Int,user: Boolean) {
                    map.transparency = value
                    report(value)
                    if (!view.isPressed) prefs.edit().putInt("cityTransparency",value).apply()
                }
                override fun onStartTrackingTouch(view: SeekBar) {}
                override fun onStopTrackingTouch(view: SeekBar) {
                    prefs.edit().putInt("cityTransparency",view.progress).apply()
                }
            })
        }
        val choices = LinearLayout(context)
        adjust.addView(column().apply {
            setPadding(0,dp(8),0,0)
            addView(percent)
            addView(slider,-1,dp(48))
            addView(choices.apply {
                listOf(tr("Схема","Diagram"),tr("Карта","Map")).forEachIndexed { i,title ->
                    addView(button(title,14) {
                        map.city.diagram = i == 0
                        prefs.edit().putBoolean("diagram",map.city.diagram).apply()
                        adjust.visibility = GONE
                        bar.visibility = VISIBLE
                        if (map.path.isEmpty()) map.overview() else map.fit()
                    }.apply {
                        setTextColor(p.accent)
                        background = p.shape(p.selection)
                    },weight())
                }
            },-1,-2)
        },weight())
        adjust.addView(button("✓",23) {
            adjust.visibility = GONE
            bar.visibility = VISIBLE
        }.apply {
            contentDescription = str(android.R.string.ok)
            setTextColor(p.accent)
        },dp(48),-2)
        frame.addView(adjust,FrameLayout.LayoutParams(-1,-2).apply { setMargins(dp(14),dp(12),dp(14),0) })
        bar.addView(button("") {
            bar.visibility = GONE
            adjust.visibility = VISIBLE
            for (i in 0..1) choices.getChildAt(i).background = p.shape(if (map.city.diagram == (i == 0)) p.selection else p.surface)
        }.apply {
            contentDescription = str(R.string.map_transparency)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.metro_layers,0,0,0)
            setPaddingRelative(dp(12),0,dp(12),0)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,android.content.res.ColorStateList.valueOf(p.accent))
        },dp(48),-2)
        map.city.diagram = prefs.getBoolean("diagram",true)
        frame.addView(label("© OpenStreetMap contributors · ODbL",10,p.muted).apply {
            setPadding(dp(6),dp(2),dp(6),dp(2))
            background = p.shape(p.surface,6)
            setOnClickListener {
                val credits = context.assets.open("OSM.txt").bufferedReader().use { it.readText() }
                menu("OpenStreetMap",ScrollView(context).apply { addView(label(credits,14)) },android.R.string.ok).show()
            }
        },FrameLayout.LayoutParams(-2,-2,Gravity.START or Gravity.BOTTOM))
        val controls = column().apply {
            background = p.shape(p.surface)
            elevation = dp(3).toFloat()
            addView(button("+",24) { map.zoom(1.6f) },-1,-2)
            addView(button("−",24) { map.zoom(.625f) },-1,-2)
            addView(button("◎",23) { map.fit() }.apply {
                contentDescription = str(R.string.map_fit)
                setTextColor(p.accent)
            },-1,-2)
        }
        frame.addView(controls,FrameLayout.LayoutParams(dp(48),-2,Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(12) })
        card.orientation = VERTICAL
        card.background = p.shape(p.surface,22)
        card.setPadding(dp(14),dp(6),dp(14),dp(8))
        if (wide) addView(ScrollView(context).apply { addView(card,-1,-2) },LayoutParams(0,-1,.86f))
        else addView(card,-1,-2)
        setBackgroundColor(if (p.dark) 0xff101c29.toInt() else 0xfff4f7fa.toInt())
        update()
    }

    private fun choose(s: Stop,origin: Boolean,restart: Boolean = false) {
        if (origin) {
            from = s
            if (restart || to == s) to = null
        } else if (from != s) to = s
        update()
    }

    private var opened: Dialog? = null

    override fun onDetachedFromWindow() {
        opened?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun label(value: String, size: Int, color: Int = p.ink) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
    }

    private fun menu(title: String, content: View, action: Int): Dialog {
        val theme = if (p.dark) android.R.style.Theme_Material_Dialog_NoActionBar
            else android.R.style.Theme_Material_Light_Dialog_NoActionBar
        val dialog = Dialog(context,theme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(column().apply {
            background = p.shape(p.surface,24)
            setPadding(dp(20),dp(20),dp(20),dp(16))
            addView(label(title,21).apply {
                isAccessibilityHeading = true
                setTypeface(null,Typeface.BOLD)
                setPadding(0,0,0,dp(12))
            },-1,-2)
            addView(content,LayoutParams(-1,-2,1f))
            addView(button(str(action)) { dialog.dismiss() }.apply {
                background = p.shape(if (action == android.R.string.ok) p.accent else p.selection,16)
                setTextColor(if (action == android.R.string.ok) p.surface else p.accent)
                setTypeface(null,Typeface.BOLD)
            },LayoutParams(-1,-2).apply { topMargin = dp(12) })
        })
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.setOnShowListener {
            dialog.window?.setLayout(dp((resources.configuration.screenWidthDp-32).coerceIn(200,460)),-2)
        }
        dialog.setOnDismissListener { if (opened === dialog) opened = null }
        opened?.dismiss()
        opened = dialog
        return dialog
    }

    private fun station(s: Stop, subtitle: String? = null) = LinearLayout(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        setPadding(0,dp(8),0,dp(8))
        val ink = if (ColorUtils.calculateContrast(Color.WHITE,s.color) >= 4.5) Color.WHITE else Color.BLACK
        addView(label(s.line,14,ink).apply {
            gravity = Gravity.CENTER
            setTypeface(null,Typeface.BOLD)
            background = p.shape(s.color,10)
        },dp(40),dp(32))
        addView(column().apply {
            setPadding(dp(12),0,dp(4),0)
            addView(label(s.name,16).apply { typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL) })
            if (subtitle != null) addView(label(subtitle,13,p.muted))
        },weight())
    }

    private fun places() = listOf("home" to tr("Дом","Home"),"office" to tr("Работа","Work"))
    private fun searchPlace(key: String) = search(true,placeKey=key)
    private fun stationInfo(s: Stop) {
        val body = column()
        val links = net.adjacent(s)
        body.addView(station(s,s.title))
        fun section(title: String,value: String) {
            if (value.isEmpty()) return
            body.addView(label(title,13,p.accent).apply { setPadding(0,dp(10),0,dp(3)) })
            body.addView(label(value,15))
        }
        if (s.key in listOf("1/Лубянка","1/Охотный ряд")) {
            section(tr("Удобные вагоны","Suggested cars"),tr("Середина поезда для перехода в центре зала","Middle cars for the central transfer"))
        }
        section(tr("Соседние станции","Adjacent stops"),links.filterNot { it.transfer }.joinToString(" · ") { it.b.name })
        section(tr("Пересадки","Transfers"),links.filter { it.transfer }.joinToString("\n") { it.b.line+" · "+it.b.name })
        section(tr("Выходы по данным OSM","Exits via OSM"),map.city.exits[s.id])
        val actions = LinearLayout(context)
        for (origin in listOf(true,false)) {
            actions.addView(button(str(if (origin) R.string.map_from else R.string.map_to),15) {
                opened?.dismiss()
                if (!origin && from == s) from = null
                choose(s,origin)
            }.apply { setTextColor(p.accent); background = p.shape(p.selection) },weight())
        }
        body.addView(actions,LayoutParams(-1,-2).apply { topMargin = dp(16) })
        val shortcuts = LinearLayout(context)
        for ((key,name) in places()) {
            val active = saved(key)==s
            shortcuts.addView(button((if (active) "✓ " else "+ ")+name,14) {
                prefs.edit().putString(key,if (active) null else s.key).apply()
                opened?.dismiss()
                update()
            },weight())
        }
        body.addView(shortcuts,-1,-2)
        menu(tr("Станция","Station"),ScrollView(context).apply { addView(body) },android.R.string.cancel).show()
    }
    private fun remember(a: Stop,b: Stop) {
        val key = a.key+"|"+b.key
        val rows = prefs.getString("trips","").orEmpty().lines()
        prefs.edit().putString("trips",(listOf(key)+rows).filter { it.isNotEmpty() }.distinct().take(10).joinToString("\n")).apply()
    }
    private fun recent() {
        val list = column()
        for (row in prefs.getString("trips","").orEmpty().lines()) {
            val keys = row.split('|')
            if (keys.size != 2) continue
            val start = net.stops.find { it.key == keys[0] } ?: continue
            val end = net.stops.find { it.key == keys[1] } ?: continue
            list.addView(button(start.line+" "+start.name+" → "+end.line+" "+end.name,15) {
                opened?.dismiss()
                from = start
                to = end
                update()
            },-1,-2)
        }
        if (list.childCount == 0) list.addView(label(tr("Здесь появятся просмотренные маршруты","Viewed routes will appear here"),15,p.muted))
        else list.addView(button(tr("Очистить историю","Clear history")) {
            prefs.edit().remove("trips").apply()
            opened?.dismiss()
        }.apply { setTextColor(p.accent) },-1,-2)
        menu(tr("Недавние маршруты","Recent routes"),ScrollView(context).apply { addView(list) },android.R.string.cancel).show()
    }
    private fun search(origin: Boolean,favorites: Boolean = false,placeKey: String? = null) {
        val body = column()
        val input = EditText(context).apply {
            hint = str(if (origin) R.string.map_from else R.string.map_to)
            setSingleLine()
            setTextColor(p.ink)
            setHintTextColor(p.muted)
            textSize = 16f
            minimumHeight = dp(48)
            background = p.shape(ColorUtils.blendARGB(p.surface,p.ink,.07f))
            setPadding(dp(12),0,dp(12),0)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.metro_search,0,0,0)
            compoundDrawablePadding = dp(10)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,android.content.res.ColorStateList.valueOf(p.muted))
        }
        val list = ListView(context).apply {
            divider = ColorDrawable(ColorUtils.blendARGB(p.surface,p.ink,.12f))
            dividerHeight = 1
        }
        body.addView(input,-1,-2)
        body.addView(list,LayoutParams(-1,dp(344),1f).apply { topMargin = dp(8) })
        val empty = label(str(if (favorites) R.string.map_empty else R.string.map_missing),16,p.muted).apply {
            setPadding(0,dp(20),0,dp(8))
        }
        body.addView(empty)
        list.emptyView = empty
        val dialog = menu(places().find { it.first == placeKey }?.second ?: str(if (favorites) R.string.map_favorites else R.string.map_search),body,android.R.string.cancel)
        fun results() = net.search(input.text.toString()).filter { (!favorites || it.key in stars) && (origin || it != from) }
        val adapter = object: BaseAdapter() {
            var rows = results()
            fun refresh() { rows = results(); notifyDataSetChanged() }
            override fun getCount() = rows.size
            override fun getItem(i: Int) = rows[i]
            override fun getItemId(i: Int) = rows[i].id.toLong()
            override fun getView(i: Int,v: View?,parent: ViewGroup): View {
                val s = rows[i]
                return LinearLayout(context).apply {
                    isBaselineAligned = false
                    gravity = Gravity.CENTER_VERTICAL
                    addView(station(s,s.title).apply {
                        setOnLongClickListener { stationInfo(s); true }
                        isFocusable = true
                        setOnClickListener {
                            dialog.dismiss()
                            if (placeKey != null) prefs.edit().putString(placeKey,s.key).apply()
                            choose(s,if (placeKey == null) origin else from == null,favorites && origin)
                        }
                    },weight())
                    addView(button(if (s.key in stars) "★" else "☆",24) {
                        if (!stars.add(s.key)) stars.remove(s.key)
                        prefs.edit().putStringSet("stars",stars.toSet()).apply()
                        refresh()
                    }.apply {
                        setTextColor(if (s.key in stars) p.accent else p.muted)
                        isSelected = s.key in stars
                        contentDescription = str(R.string.map_favorites)+" · "+s.name+" · "+s.line
                    },dp(48),-2)
                }
            }
        }
        list.adapter = adapter
        input.doAfterTextChanged { adapter.refresh() }
        dialog.show()
    }

    private fun update() {
        prefs.edit().putString("from",from?.key).putString("to",to?.key).apply()
        val a = from
        val b = to
        val route = if (a != null && b != null) net.route(a,b,mode) else null
        map.path = route?.path ?: listOfNotNull(a,b)
        map.invalidate()
        map.post { if (map.path.isEmpty()) map.overview() else map.fit() }
        card.removeAllViews()
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
        }
        fun field(stop: Stop?,origin: Boolean) {
            row.addView(button(stop?.name ?: str(if (origin) R.string.map_from else R.string.map_to)) {
                search(origin)
            }.apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTypeface(null,Typeface.BOLD)
                if (stop == null) setTextColor(p.muted)
            },weight())
        }
        field(a,true)
        row.addView(button("⇄",23) { from = b; to = a; update() }.apply {
            contentDescription = str(R.string.map_swap)
            isEnabled = route != null
        },dp(48),-2)
        field(b,false)
        if (a != null || b != null) row.addView(button("×",23) { from = null; to = null; update() }.apply {
            contentDescription = str(R.string.map_clear)
        },dp(48),-2)
        card.addView(row,-1,-2)
        if (route == null) {
            val quick = LinearLayout(context)
            for ((key,name) in places()) {
                val place = saved(key)
                quick.addView(button(name,14) {
                    if (place == null) searchPlace(key)
                    else if (place == from || place == to) stationInfo(place)
                    else choose(place,from == null)
                }.apply {
                    setTextColor(p.accent)
                    setOnLongClickListener { searchPlace(key); true }
                },weight())
            }
            quick.addView(button(tr("Недавние","Recent"),14) { recent() }.apply { setTextColor(p.accent) },weight())
            card.addView(quick,-1,-2)
            return
        }
        val path = route.path
        val transfers = route.changes.count { path[it].line != path[it-1].line }
        val warning = if (path.any { it.key == "D4/Новопеределкино" }) "\n"+str(R.string.map_shuttle) else ""
        val lines = path.map { it.line }.distinct().joinToString(" → ")
        val info = context.getString(R.string.map_summary,route.minutes,path.size-1-transfers,route.changes.size)
        card.addView(TextView(context).apply {
            text = lines+"   ·   "+info + warning
            setTextColor(p.muted)
            gravity = Gravity.CENTER
            setPadding(0,dp(2),0,dp(10))
        },-1,-2)
        card.addView(button(modes[mode.ordinal]+"  ▾",14) {
            val options = column()
            for (option in MetroNetwork.Mode.values()) {
                val trip = net.route(path.first(),path.last(),option)
                val caption = context.getString(R.string.map_summary,trip.minutes,trip.path.size-1-trip.changes.count {
                    trip.path[it].line != trip.path[it-1].line
                },trip.changes.size)
                options.addView(button(modes[option.ordinal]+"\n"+caption,14) {
                    opened?.dismiss()
                    mode = option
                    update()
                }.apply {
                    setPadding(dp(8),dp(10),dp(8),dp(10))
                    if (option == mode) background = p.shape(p.selection)
                },-1,-2)
            }
            menu(tr("Варианты маршрута","Route options"),ScrollView(context).apply { addView(options) },android.R.string.cancel).show()
        }.apply { setTextColor(p.accent) },-1,-2)
        card.addView(button(str(R.string.map_show)) {
            remember(path.first(),path.last())
            val details = column()
            path.forEachIndexed { i,s ->
                if (i in route.changes && path[i-1].line != s.line ||
                    i+1 in route.changes && path[i+1].line == s.line) {
                    details.addView(label(str(R.string.map_change),14,p.accent).apply {
                        setPadding(dp(12),dp(8),dp(12),dp(8))
                        background = p.shape(p.selection,10)
                    },-1,-2)
                }
                details.addView(station(s,if (i == 0 || i in route.changes) s.title else null).apply {
                    setOnClickListener { stationInfo(s) }
                },-1,-2)
                if (i > 0 && i+1 in route.changes && s.key in listOf("1/Лубянка","1/Охотный ряд") && path[i-1].line == s.line) {
                    details.addView(label(tr("Для перехода удобнее середина поезда","Use the middle cars for the transfer"),14,p.accent))
                }
            }
            details.addView(label((warning.trim()+" "+str(R.string.map_estimate)).trim(),14,p.muted).apply {
                setPadding(0,dp(12),0,dp(8))
            })
            if (path.size > 2 && path.last().line == path[path.lastIndex-1].line) {
                val before = path[path.lastIndex-1]
                val lastLeg = net.adjacent(before).first { it.b == path.last() }
                val seconds = (route.minutes*60-lastLeg.seconds).coerceAtLeast(1)
                details.addView(button(tr("Таймер до «","Timer to “")+before.name+tr("» · ≈ ","” · ≈ ")+
                    ((seconds+30)/60)+tr(" мин"," min"),15) {
                    val intent = android.content.Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                        .putExtra(android.provider.AlarmClock.EXTRA_LENGTH,seconds)
                        .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE,tr("Следующая — ","Next stop — ")+path.last().name)
                    try { context.startActivity(intent) } catch (_: SecurityException) {
                        Toast.makeText(context,tr("Часы недоступны","Clock unavailable"),Toast.LENGTH_LONG).show()
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context,tr("Нет приложения часов","No clock app"),Toast.LENGTH_LONG).show()
                    }
                }.apply { setTextColor(p.accent); background = p.shape(p.selection) },-1,-2)
                details.addView(label(tr("Таймер откроется в часах для предпоследней станции. Время примерное, положение поезда не отслеживается.",
                    "Opens an estimated timer in Clock. Train location is not tracked."),13,p.muted))
            }
            menu(info,ScrollView(context).apply { addView(details,-1,-2) },android.R.string.ok).show()
        }.apply {
            background = p.shape(p.accent)
            setTextColor(p.surface)
            setTypeface(null,Typeface.BOLD)
        },-1,-2)
    }
}
