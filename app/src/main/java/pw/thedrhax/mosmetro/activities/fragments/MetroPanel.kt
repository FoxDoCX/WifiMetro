package pw.thedrhax.mosmetro.activities.fragments

import android.view.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.widget.*
import android.graphics.Typeface
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.doOnPreDraw
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop

internal class MetroPanel(private val p: MetroUi.Palette): LinearLayout(p.c) {
    private val pack = MapPack.current(context)
    private val data = pack.travel(context)
    private var activeRide: Dialog? = null
    fun stale() = activeRide == null && pack !== MapPack.current(context)
    private val net = MetroNetwork(pack.open(context,"metro.tsv"))
    private val prefs = context.getSharedPreferences("metro",0)
    private val stars = prefs.getStringSet("stars",emptySet()).orEmpty().toMutableSet()
    private fun saved(k: String) = net.stops.find { it.key == prefs.getString(k,null) }
    private var via = saved("via")
    private var from = saved("from")
    private var to = saved("to")
    private var budget = false
    private var avoidedLine:String?=null
    private var mode = MetroNetwork.Mode.FAST
    private val map = MetroCanvas(p,net,pack) { stationInfo(it) }
    private val ru = resources.configuration.locales[0].language == "ru"
    private fun tr(russian: String, english: String) = if (ru) russian else english
    private val modes = listOf(tr("Быстрее","Fastest"),tr("Меньше пересадок","Fewer changes"),tr("Меньше пешком","Less walking"))
    private val card = LinearLayout(context)
    private val rideBar = LinearLayout(context).apply {
        visibility = GONE
        gravity = Gravity.CENTER_VERTICAL
        background = p.shape(p.surface,22)
        setPadding(dp(14),dp(8),dp(12),dp(8))
    }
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
    private val cities = linkedMapOf("msk" to "Москва","spb" to "Санкт-Петербург",
        "nsk" to "Новосибирск","nn" to "Нижний Новгород","kzn" to "Казань",
        "ekb" to "Екатеринбург","sam" to "Самара")
    private val location = MapLocation(map,map::position)
    private var regionLocation: MapLocation?=null
    private var regionalSearch: (() -> Unit)?=null
    private var region: View? = null
    private fun cityMenu() {
        if(activeRide!=null) { expandRide(); return }
        val body=column()
        val dialog=menu(tr("Выберите город","Select city"),ScrollView(context).apply { addView(body) },android.R.string.cancel)
        for((id,name) in cities) body.addView(button(name) {
            dialog.dismiss()
            if(id=="msk" || id=="spb") showCity(id) else askPrice(id)
        },-1,-2)
        dialog.show()
    }

    private fun askPrice(id:String) {
        val key="region.$id.fare"
        val body=column()
        val reference=RegionalFare.reference(id,RegionalFare.today())
        val field=input(tr("Цена одной поездки, ₽","Fare per trip, ₽"),false).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(prefs.getString(key,reference?.toString().orEmpty()))
            selectAll()
        }
        body.addView(label(tr("Цена одной поездки в рублях","Fare per trip in rubles"),15,p.muted))
        if(reference!=null) body.addView(label("Справочно · $reference ₽"+if(id=="sam") " по банковской карте" else " за поездку",14,p.muted))
        body.addView(field,-1,-2)
        val dialog=menu(cities.getValue(id),body,android.R.string.cancel)
        val save=button(tr("Сохранить","Save")) {
            val value=RegionalFare.manual(field.text.toString())
            if(value==null) {
                field.error=tr("Введите от 0 до 9999,99 ₽","Enter 0 to 9999.99 ₽")
            } else {
                prefs.edit().putString(key,value).apply()
                dialog.dismiss()
                showCity(id)
            }
        }.apply { background=p.shape(p.accent);setTextColor(p.surface) }
        body.addView(save,-1,-2)
        field.setOnEditorActionListener { _,action,_ ->
            action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE && save.performClick()
        }
        dialog.show()
        field.requestFocus()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun spbPrice(): TextView {
        val today=RegionalFare.today()
        val key="region.spb."
        val initial=if(today.year>=2027) RegionalFare.Prices(95,75,2027) else RegionalFare.bundled
        var prices=RegionalFare.Prices(prefs.getInt(key+"token",initial.token),
            prefs.getInt(key+"ticket",initial.ticket),prefs.getInt(key+"year",initial.year))
        if(prices.year<initial.year) prices=initial
        val view=button("",13) {}
        fun display(status:String) {
            view.text=tr("Жетон ${prices.token} ₽ · Единый билет ${prices.ticket} ₽",
                "Token ${prices.token} ₽ · Single ticket ${prices.ticket} ₽")+"\n"+status
        }
        fun sync() {
            view.isEnabled=false
            display(tr("Проверяем тарифы…","Checking fares…"))
            val date=RegionalFare.today()
            kotlin.concurrent.thread(name="MetroSpbFare") {
                val fresh=runCatching { RegionalFare.load(date) }.getOrNull()
                if(fresh!=null) {
                    prefs.edit().putInt(key+"token",fresh.token).putInt(key+"ticket",fresh.ticket)
                        .putInt(key+"year",fresh.year).putString(key+"checked",date.toString()).apply()
                }
                view.post {
                    view.isEnabled=true
                    if(fresh!=null) {
                        prices=fresh
                        display(tr("metro.spb.ru · проверено сегодня","metro.spb.ru · checked today"))
                    } else display(tr("Данные за ${prices.year} г. · Повторить проверку","Fares for ${prices.year} · Retry"))
                }
            }
        }
        view.setOnClickListener { sync() }
        if(prefs.getString(key+"checked",null)==today.toString())
            display(tr("metro.spb.ru · проверено сегодня","metro.spb.ru · checked today"))
        else sync()
        return view
    }

    private fun regionFare(id:String): TextView {
        val custom=prefs.getString("region.$id.fare",null)
        if(id=="spb" && custom==null) return spbPrice()
        val ref=RegionalFare.reference(id,RegionalFare.today())
        val title=when {
            custom!=null -> "Моя цена · $custom ₽"
            ref!=null -> "Поездка · $ref ₽"+if(id=="sam") " по карте" else ""
            else -> "Указать цену поездки"
        }
        return button("$title   ✎",15) { opened?.dismiss(); askPrice(id) }.apply { setTextColor(p.accent) }
    }

    private fun regionalTools(id:String) {
        val body=column()
        body.addView(label("Тарифы · "+cities.getValue(id),17))
        body.addView(regionFare(id),-1,-2)
        body.addView(button("Указать свою цену",15) { askPrice(id) },-1,-2)
        if(prefs.contains("region.$id.fare")) {
            val ref=RegionalFare.reference(id,RegionalFare.today())
            val reset=if(ref==null) "Вернуть проверку тарифов" else "Использовать справочный тариф · $ref ₽"
            body.addView(button(reset,15) {
                opened?.dismiss()
                prefs.edit().remove("region.$id.fare").apply()
                showCity(id)
            },-1,-2)
        }
        body.addView(label("Схема и координаты станций обновляются с приложением. "+
            if(id=="spb") "Источник тарифов · metro.spb.ru" else "Справочные цены встроены. Свою цену можно изменить в любое время.",14,p.muted))
        body.addView(button("Моё местоположение") { opened?.dismiss(); post { locate() } },-1,-2)
        body.addView(button("Выбрать город") { cityMenu() },-1,-2)
        sheet("Обновление данных",body)
    }

    private fun lineDetails(body:LinearLayout,network:MetroNetwork,trip:MetroNetwork.Route,
                            excluded:String?,find:(String)->MetroNetwork.Route?,change:(String?)->Unit) {
        val segments=network.segments(trip)
        body.addView(label(tr("Время по линиям","Time by line"),18,p.accent))
        for(part in segments) {
            val line=part.line
            val stop=trip.path.firstOrNull { it.line==line }
            val name=if(stop==null) tr("Переход","Transfer") else "$line · ${stop.title}"
            val row=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
            row.addView(View(context).apply { background=p.shape(stop?.color ?: p.muted,3) },dp(6),dp(24))
            row.addView(label(name,14).apply { setPadding(dp(8),dp(7),dp(6),dp(7)) },weight())
            row.addView(label("${part.seconds/60} "+tr("мин","min")+
                if(part.seconds%60==0) "" else " ${part.seconds%60} "+tr("с","s"),14))
            body.addView(row,-1,-2)
        }
        body.addView(label(tr("С учётом ожидания. Время ориентировочное.","Estimated, including waiting time."),13,p.muted))
        if(excluded!=null) {
            body.addView(button(tr("Вернуть линию ","Restore line ")+excluded,15) { change(null) }
                .apply { setTextColor(p.accent) },-1,-2)
        } else {
            val lines=segments.mapNotNull { it.line }.distinct()
            if(lines.isNotEmpty()) body.addView(button(tr("Объехать линию…","Avoid a line…"),15) {
                val list=column()
                for(line in lines) {
                    val alternate=find(line)
                    val title=trip.path.first { it.line==line }.title
                    val info=if(alternate==null) tr("Объезда нет","No alternative")
                        else "≈ ${alternate.minutes} "+tr("мин · пересадки","min · transfers")+" ${alternate.changes.size}"
                    list.addView(button("$line · $title\n$info",15) { if(alternate!=null) change(line) }.apply {
                        isEnabled=alternate!=null
                        setTextColor(if(isEnabled) p.accent else p.muted)
                        setPadding(dp(6),dp(10),dp(6),dp(10))
                    },-1,-2)
                }
                sheet(tr("Без поездки по линии","Avoid a line"),list)
            }.apply { setTextColor(p.accent) },-1,-2)
        }
    }

    private fun routeOptionsButton(action:()->Unit) =
        button(tr("Варианты маршрута","Route options")+"  ▾",16,action).apply {
            setTypeface(null,Typeface.BOLD)
            setTextColor(p.surface)
            background=p.shape(p.accent,16)
            setPadding(dp(10),dp(6),dp(10),dp(6))
        }

    private fun showCity(id:String) {
        location.stop()
        regionLocation?.stop()
        regionLocation=null
        regionalSearch=null
        region?.let { removeView(it) }
        region=null
        val moscow=id=="msk" || id !in cities
        for(i in 0 until childCount) getChildAt(i).visibility=if(moscow) VISIBLE else GONE
        prefs.edit().putString("diagram_city",if(moscow) "msk" else id).apply()
        if(moscow) { post { if(map.isShown) location.resume() }; return }
        val network=MetroNetwork(context.assets.open("regions/$id.tsv"),false)
        val body=column()
        body.setPadding(dp(10),dp(6),dp(10),dp(8))
        val header=LinearLayout(context)
        header.addView(button(cities.getValue(id)+"  ▾",17) { cityMenu() },weight())
        body.addView(header)
        val footer=column()
        fun remembered(field:String) = network.stops.find { it.key==prefs.getString("region.$id.$field",null) }
        var origin=remembered("from")
        var destination=remembered("to")
        var middle=remembered("via")
        var excluded=prefs.getString("region.$id.avoid",null)
        var selectedMode=MetroNetwork.Mode.values().firstOrNull {
            it.name==prefs.getString("region.$id.mode",null)
        } ?: MetroNetwork.Mode.FAST
        lateinit var diagram: RegionDiagram
        fun refresh() {
            val a=origin
            val b=destination
            prefs.edit().putString("region.$id.from",a?.key).putString("region.$id.to",b?.key).apply()
            if(middle==a || middle==b || a==null || b==null) middle=null
            prefs.edit().putString("region.$id.via",middle?.key)
                .putString("region.$id.mode",selectedMode.name).apply()
            val route=if(a!=null && b!=null) {
                network.available(a,b,selectedMode,emptySet(),middle,excluded) ?: run {
                    excluded=null
                    network.available(a,b,selectedMode,emptySet(),middle)
                }
            } else null
            prefs.edit().putString("region.$id.avoid",excluded).apply()
            diagram.fit(route?.path ?: listOfNotNull(a,b))
            footer.removeAllViews()
            fun pick(start:Boolean,waypoint:Boolean=false) {
                val list=column()
                val query=input(tr("Поиск станции","Find station"),false)
                val content=column().apply {
                    addView(query,-1,-2)
                    addView(ScrollView(context).apply { addView(list) },LayoutParams(-1,0,1f))
                }
                val dialog=menu(if(waypoint) tr("Через станцию","Via station") else if(start) tr("Отправление","From") else tr("Куда едем","To"),
                    content,android.R.string.cancel)
                fun filter() {
                    list.removeAllViews()
                    val found=network.search(query.text.toString().trim()).filter { !waypoint || (it!=a && it!=b) }
                    if(found.isEmpty()) list.addView(label(tr("Станция не найдена","No stations found"),15))
                    for(s in found) list.addView(button("${s.line}  ·  ${s.name}",15) {
                        dialog.dismiss()
                        if(waypoint) middle=s
                        else if(start) { origin=s; if(destination==s) destination=null }
                        else { destination=s; if(origin==s) origin=null }
                        refresh()
                    },-1,-2)
                }
                query.doAfterTextChanged { filter() }
                filter()
                dialog.show()
            }
            regionalSearch={ pick(origin==null || destination!=null) }
            val fields=LinearLayout(context)
            fields.addView(button(a?.name ?: tr("Отправление","From"),14){ pick(true) },weight())
            fields.addView(button("⇄",21){
                origin=b; destination=a; refresh()
            }.apply { contentDescription=tr("Поменять местами","Swap") },dp(46),-2)
            fields.addView(button(b?.name ?: tr("Куда едем","To"),14){ pick(false) },weight())
            footer.addView(fields)
            if(route!=null && a!=null && b!=null) {
                footer.addView(routeOptionsButton {
                    val options=column()
                    val paths=mutableSetOf<List<Stop>>()
                    for(option in MetroNetwork.Mode.values()) {
                        val trip=network.available(a,b,option,emptySet(),middle,excluded) ?: continue
                        paths.add(trip.path)
                        val selected=option==selectedMode
                        val walk=network.segments(trip).filter { it.line==null }.sumOf { it.seconds }/60
                        val summary="≈ ${trip.minutes} "+tr("мин · пересадки","min · transfers")+
                            " ${trip.changes.size} · "+tr("пешком","walking")+" $walk "+tr("мин","min")
                        options.addView(button((if(selected) "✓  " else "")+modes[option.ordinal]+"\n"+summary,15) {
                            opened?.dismiss()
                            selectedMode=option
                            refresh()
                        }.apply {
                            setPadding(dp(6),dp(9),dp(6),dp(9))
                            if(selected) { background=p.shape(p.selection);setTextColor(p.accent) }
                        },-1,-2)
                    }
                    if(paths.size==1) options.addView(label(tr("Во всех режимах путь совпадает.","All modes follow the same path."),14,p.muted))
                    options.addView(button(tr("Через станцию…","Via station…")) { pick(false,true) },-1,-2)
                    middle?.let { stop ->
                        options.addView(button(tr("Убрать","Remove")+" · ${stop.name}  ×") {
                            opened?.dismiss();middle=null;refresh()
                        },-1,-2)
                    }
                    options.addView(label(tr("Тариф одинаков для всех вариантов в пределах одной поездки.",
                        "Same fare for all variants of a single ride."),13,p.muted))
                    lineDetails(options,network,route,excluded,
                        { line -> network.available(a,b,selectedMode,emptySet(),middle,line) },
                        { line -> opened?.dismiss(); excluded=line; refresh() })
                    sheet(tr("Варианты маршрута","Route options"),options)
                },-1,-2)
                footer.addView(button("≈ ${route.minutes} "+tr("мин","min")+"   ·   "+tr("Пересадки","Transfers")+" ${route.changes.size}  ▴"+(middle?.let { "\nЧерез "+it.name } ?: "")+(excluded?.let { " · Без линии "+it } ?: ""),15){
                    val steps=column()
                    route.path.forEachIndexed { i,s ->
                        val prefix=if(i in route.changes) tr("Пересадка → ","Transfer → ") else ""
                        steps.addView(label("$prefix${s.line} · ${s.name}",16).apply { setPadding(0,dp(7),0,dp(7)) })
                    }
                    steps.addView(label(tr("Оценка без расписания. 2,5 мин на перегон, 3 мин на переход и 75 с на ожидание поезда.",
                        "Estimate only. 150 s per stop, 180 s per transfer, 75 s per boarding."),14))
                    sheet(cities.getValue(id),steps)
                }.apply { setTextColor(p.accent) },-1,-2)
            }
        }
        header.addView(button("⌖",24) { locate() }.apply { contentDescription="Моё местоположение" },dp(46),-2)
        header.addView(button(tr("Сброс","Reset"),14) {
            origin=null;destination=null;middle=null;excluded=null;selectedMode=MetroNetwork.Mode.FAST;refresh()
        },dp(82),-2)
        diagram=RegionDiagram(p,network,id) { s ->
            if(origin==null && destination!=s) origin=s
            else if(destination==null && s!=origin) destination=s
            else { origin=s;destination=null }
            refresh()
        }
        body.addView(diagram,LayoutParams(-1,0,1f))
        regionLocation=MapLocation(diagram,diagram::position)
        body.addView(regionFare(id),-1,-2)
        body.addView(footer,-1,-2)
        region=body
        addView(body,-1,-1)
        refresh()
    }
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
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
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
        val controls = column()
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
        adjust.addView(column().apply {
            addView(percent)
            addView(slider,-1,dp(48))
        },weight())
        val choices=LinearLayout(context).apply {
            background=p.shape(p.surface,24)
            elevation=dp(2).toFloat()
            setPadding(dp(3),dp(3),dp(3),dp(3))
        }
        fun highlight(){
            for(i in 0..1) (choices.getChildAt(i) as TextView).apply {
                isSelected=map.city.diagram==(i==0)
                background=p.shape(if(isSelected) p.accent else p.surface,20)
                setTextColor(if(isSelected) p.surface else p.muted)
                setTypeface(null,if(isSelected) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        listOf(tr("Схема","Diagram"),tr("Карта","Map")).forEachIndexed { i,title ->
            choices.addView(button(title,14){
                map.city.diagram=i==0
                prefs.edit().putBoolean("diagram",map.city.diagram).apply()
                highlight()
                if(map.path.isEmpty()) map.overview() else map.animateFit()
            },dp(98),dp(36))
        }
        choices.addView(button("Москва ▾",14) { cityMenu() },dp(94),dp(36))
        frame.addView(choices,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin=dp(68) })
        adjust.addView(button("✓",23) {
            adjust.visibility = GONE
            controls.visibility = GONE
            bar.visibility = VISIBLE
            choices.visibility=VISIBLE
        }.apply {
            contentDescription = str(android.R.string.ok)
            setTextColor(p.accent)
        },dp(48),-2)
        frame.addView(adjust,FrameLayout.LayoutParams(-1,-2).apply { setMargins(dp(14),dp(12),dp(14),0) })
        bar.addView(button("⋮",25) { toolsMenu() }.apply {
            contentDescription = tr("Инструменты","Tools")
        },dp(44),-2)
        bar.addView(button("") {
            bar.visibility = GONE
            adjust.visibility = VISIBLE
            controls.visibility = VISIBLE
            choices.visibility=GONE
        }.apply {
            contentDescription = str(R.string.map_transparency)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.metro_layers,0,0,0)
            setPaddingRelative(dp(12),0,dp(12),0)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(this,android.content.res.ColorStateList.valueOf(p.accent))
        },dp(48),-2)
        map.city.diagram = prefs.getBoolean("diagram",true)
        highlight()
        bar.addView(button(if(p.dark) "☀" else "☾",21){
            activity()?.let { pw.thedrhax.util.ThemeUtils.toggle(it) }
        }.apply { contentDescription=tr("Сменить тему","Toggle theme") },dp(40),-2)
        frame.addView(label("© OpenStreetMap contributors · ODbL",10,p.muted).apply {
            setPadding(dp(6),dp(2),dp(6),dp(2))
            background = p.shape(p.surface,6)
            setOnClickListener {
                val credits = pack.open(context,"OSM.txt").bufferedReader().use { it.readText() }
                menu("OpenStreetMap",ScrollView(context).apply { addView(label(credits,14)) },android.R.string.ok).show()
            }
        },FrameLayout.LayoutParams(-2,-2,Gravity.START or Gravity.BOTTOM))
        controls.apply {
            background = p.shape(p.surface)
            elevation = dp(3).toFloat()
            addView(button("+",24) { map.zoom(1.6f) },-1,-2)
            addView(button("−",24) { map.zoom(.625f) },-1,-2)
            addView(button("⌖",26) { locate() }.apply {
                contentDescription = "Моё местоположение"
                setTextColor(p.accent)
            },-1,-2)
            addView(button("◎",23) { map.fit() }.apply {
                contentDescription = str(R.string.map_fit)
                setTextColor(p.accent)
            },-1,-2)
        }
        controls.visibility=GONE
        frame.addView(controls,FrameLayout.LayoutParams(dp(48),-2,Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(12) })
        card.orientation = VERTICAL
        card.background = p.shape(p.surface,22)
        card.setPadding(dp(14),dp(6),dp(14),dp(8))
        val bottom = column().apply {
            addView(rideBar,-1,-2)
            addView(card,-1,-2)
        }
        if (wide) addView(ScrollView(context).apply { addView(bottom,-1,-2) },LayoutParams(0,-1,.86f))
        else addView(bottom,-1,-2)
        setBackgroundColor(if (p.dark) 0xff101c29.toInt() else 0xfff4f7fa.toInt())
        update()
        showCity(prefs.getString("diagram_city","msk") ?: "msk")
    }

    private fun locate() {
        val target=regionLocation ?: location
        // Settings switches tabs first. Wait for the new map size before centering.
        doOnPreDraw {
            if(isShown && target===(regionLocation ?: location)) target.center(activity())
        }
        invalidate()
    }
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) post { if (isShown) (regionLocation ?: location).resume() } else (regionLocation ?: location).stop()
    }
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && isShown) (regionLocation ?: location).resume()
    }

    private fun expandRide() {
        val dialog = activeRide ?: return
        if (opened !== dialog) opened?.dismiss()
        opened = dialog
        dialog.show()
    }

    private fun ride(route: MetroNetwork.Route) {
        if (activeRide != null) {
            expandRide()
            return
        }
        val summary = label("",15,p.ink).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val path = route.path
        val paid = TravelRules.fare(route,data.rate()).total
        val clock = TripClock(route.times) { android.os.SystemClock.elapsedRealtime() }
        val body = column()
        val remaining = label("",22,p.accent)
        val current = label("",if (prefs.getBoolean("largeRide",false)) 32 else 19)
        val upcoming = label("",15,p.muted)
        val hint = label("",15,p.accent)
        val progress = ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
            max = route.times.last()
            progressTintList = android.content.res.ColorStateList.valueOf(p.accent)
        }
        body.addView(remaining)
        body.addView(progress,-1,dp(30))
        body.addView(current)
        body.addView(upcoming)
        body.addView(hint)
        var voice: android.speech.tts.TextToSpeech? = null
        var ready = false
        var last = -1
        fun refresh() {
            val i = clock.index
            val rest = route.times.last()-clock.elapsed
            val state = if (clock.paused) tr("Пауза","Paused") else tr("В пути","In transit")
            summary.text = state+" · "+remaining.text+"\n"+path[i].line+" · "+path[i].name
            progress.progress = clock.elapsed
            remaining.text = if (rest == 0) tr("Прибытие","Arrival") else "≈ %d:%02d".format(rest/60,rest%60)
            if (i == last) return
            last = i
            Journey.progress(context,route,clock)
            val stopsLeft = path.drop(i).zipWithNext().count { it.first.line==it.second.line }
            current.text = path[i].line+" · "+path[i].name+"\nОсталось перегонов · "+stopsLeft
            val next = path.getOrNull(i+1)
            upcoming.text = if (next == null) "" else
                (if (i+1 in route.changes) tr("Пересадка → ","Transfer → ") else tr("Далее · ","Next · "))+next.name
            val end = route.changes.firstOrNull { it > i }?.minus(1) ?: path.lastIndex
            val stop = path[end]
            val cars = if (end > 0 && stop.line == path[end-1].line)
                carHint(stop,path[end-1],path.getOrNull(end+1)?.takeIf { it.line != stop.line }) else ""
            val side = if(end>0) prefs.getInt("doors:"+path[end-1].key+">"+stop.key,0) else 0
            hint.text = "\n"+stop.name+"\n"+cars+listOf("","\nВыход слева","\nВыход справа","\nВыход с двух сторон")[side]+
                (if(side==0) "" else " · моя отметка")
            if (ready && !clock.paused) voice?.speak(current.text.toString()+". "+upcoming.text,android.speech.tts.TextToSpeech.QUEUE_FLUSH,null,"stop")
        }
        body.addView(button("Размер станции · А / АА",14) {
            val large = !prefs.getBoolean("largeRide",false)
            prefs.edit().putBoolean("largeRide",large).apply()
            current.textSize = if (large) 32f else 19f
        })
        val row = LinearLayout(context)
        val pause = button(tr("Пауза","Pause"),15) {}
        fun sync() {
            if (clock.paused) voice?.stop()
            pause.text = if (clock.paused) tr("Продолжить","Resume") else tr("Пауза","Pause")
            refresh()
            Journey.reset(context,route,clock)
        }
        val locator = context.getSystemService(android.location.LocationManager::class.java)
        var tracking = false
        val gps = button("Уточнять по GPS · выкл",14) {}
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(loc: android.location.Location) {
                if (!tracking || clock.paused || !loc.hasAccuracy() || loc.accuracy>60 ||
                    android.os.SystemClock.elapsedRealtimeNanos()-loc.elapsedRealtimeNanos !in 0L..15000000000L) return
                val idx = clock.index+1
                val next = path.getOrNull(idx) ?: return
                if (idx in route.changes || route.times[idx]-clock.elapsed>120) return
                val d = FloatArray(1)
                android.location.Location.distanceBetween(loc.latitude,loc.longitude,55.755-next.y/11100.0,37.62+next.x/6250.0,d)
                if (d[0]+loc.accuracy<140) {
                    clock.jump(idx)
                    sync()
                }
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String,status: Int,extras: android.os.Bundle?) {}
        }
        fun stopGps() {
            if (tracking) locator?.removeUpdates(listener)
            tracking = false
            gps.text = "Уточнять по GPS · выкл"
        }
        gps.setOnClickListener {
            val permission = android.Manifest.permission.ACCESS_FINE_LOCATION
            if (tracking) stopGps()
            else if (context.checkSelfPermission(permission)!=PERMISSION_GRANTED) {
                activity()?.requestPermissions(arrayOf(permission,android.Manifest.permission.ACCESS_COARSE_LOCATION),3232)
                Toast.makeText(context,"После разрешения нажмите ещё раз",Toast.LENGTH_LONG).show()
            } else if (locator?.isProviderEnabled("gps")==true) {
                try {
                    locator.requestLocationUpdates("gps",5000L,0f,listener)
                    tracking = true
                    gps.text = "Уточнять по GPS · вкл"
                } catch (_: SecurityException) { stopGps() }
            } else Toast.makeText(context,"GPS недоступен",Toast.LENGTH_SHORT).show()
        }
        body.addView(gps)
        pause.setOnClickListener { clock.toggle(); sync() }
        row.addView(button("− 1") { clock.jump(clock.index-1); sync() },weight())
        row.addView(pause,LayoutParams(0,-2,1.4f))
        row.addView(button("+ 1") { clock.jump(clock.index+1); sync() },weight())
        body.addView(row)
        body.addView(button(tr("Голос · выкл","Voice · off"),15) {}.apply {
            setOnClickListener {
                if (voice != null) {
                    ready = false
                    voice?.shutdown()
                    voice = null
                    text = tr("Голос · выкл","Voice · off")
                } else {
                    text = tr("Загрузка…","Loading…")
                    voice = android.speech.tts.TextToSpeech(context) { status ->
                        post {
                            val engine = voice ?: return@post
                            val local = if (status == 0) engine.voices?.firstOrNull {
                                !it.isNetworkConnectionRequired && it.locale.language == "ru" &&
                                    "notInstalled" !in it.features.orEmpty()
                            } else null
                            ready = local != null && engine.setVoice(local) == 0
                            text = if (ready) tr("Голос · вкл","Voice · on") else tr("Нет офлайн-голоса","No offline voice")
                            last = -1
                            refresh()
                        }
                    }
                }
            }
        },-1,-2)
        body.addView(label(tr("По умолчанию — расчёт по времени. На поверхности GPS может отметить следующую станцию раньше. Уведомления могут задерживаться. Завершите для записи всей поездки в сводку.",
            "Estimated without GPS. Adjust with −1 or +1. Alerts may be late. Closing ends the trip."),13,p.muted))
        if (context.getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled() != true)
            body.addView(button(tr("Разрешить уведомления","Enable notifications"),14) {
                context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName))
            })
        body.addView(button(tr("Отменить без записи","Cancel without saving"),14) { opened?.dismiss() })
        var recorded = false
        val priorVisibility = card.visibility
        val dialog = menu(tr("В пути","In transit"),ScrollView(context).apply { addView(body) },
            R.string.trip_finish, minimize = { window ->
                opened = null
                window.hide()
                card.visibility = GONE
                rideBar.visibility = VISIBLE
            }) {
            if (!recorded) {
                recorded = true
                TripStats.add(context,route,clock.activeSeconds,paid)
                Toast.makeText(context,tr("Поездка добавлена в сводку","Trip added to summary"),Toast.LENGTH_SHORT).show()
            }
        }
        val loop = object : Runnable {
            override fun run() {
                if (activeRide !== dialog) return
                refresh()
                current.postDelayed(this,500)
            }
        }
        val rideAction: (Int)->Unit = { step ->
            if (step == 0) dialog.dismiss()
            else { clock.jump(clock.index+step); sync() }
        }
        dialog.setOnDismissListener {
            activeRide = null
            rideBar.visibility = GONE
            rideBar.removeAllViews()
            card.visibility = priorVisibility
            stopGps()
            current.removeCallbacks(loop)
            voice?.shutdown()
            voice = null
            if (Journey.action === rideAction) { Journey.action = null; Journey.reset(context) }
            if (opened === dialog) opened = null
        }
        body.addView(button("Пропустил остановку · изменить старт",14) {
            dialog.dismiss()
            via = null
            search(true)
        })
        activeRide = dialog
        rideBar.addView(summary,weight())
        rideBar.addView(button(tr("Развернуть","Expand"),15) { expandRide() }.apply {
            setPadding(dp(14),0,dp(14),0)
            setTextColor(p.accent)
            background = p.shape(p.selection,16)
        },-2,-2)
        dialog.show()
        Journey.action = rideAction
        sync()
        loop.run()
    }

    private fun train(part: Char): View = LinearLayout(context).apply {
        contentDescription = tr("Начало поезда справа","Front on right")
        gravity = Gravity.CENTER_VERTICAL
        for (i in 0..5) {
            val on = when(part) { 'F' -> i>=4; 'B' -> i<=1; else -> i in 2..3 }
            addView(View(context).apply { background = p.shape(if (on) p.accent else p.muted,4)
                alpha = if (on) 1f else .32f
            },LayoutParams(0,dp(15),1f).apply { marginEnd = dp(3) })
        }
        addView(label("▶",14,p.accent))
    }

    private fun planner(minutes: Int) {
        val time = java.util.Calendar.getInstance().apply { add(java.util.Calendar.MINUTE,minutes+15) }
        android.app.TimePickerDialog(context,{ _,h,m ->
            time.set(java.util.Calendar.HOUR_OF_DAY,h)
            time.set(java.util.Calendar.MINUTE,m)
            time.set(java.util.Calendar.SECOND,0)
            if (time.timeInMillis <= System.currentTimeMillis()) time.add(java.util.Calendar.DAY_OF_MONTH,1)
            time.add(java.util.Calendar.MINUTE,-minutes)
            val whenText = java.text.SimpleDateFormat("dd.MM HH:mm",java.util.Locale.getDefault()).format(time.time)
            val message = if (time.timeInMillis < System.currentTimeMillis()) tr("Уже поздно. Выезд требовался в ","Too late. Departure was due at ")
                else tr("Выезжайте около ","Leave around ")
            Toast.makeText(context,message+whenText,Toast.LENGTH_LONG).show()
        },time.get(java.util.Calendar.HOUR_OF_DAY),time.get(java.util.Calendar.MINUTE),true).show()
    }

    fun shortcut(key: String) {
        if(region!=null) {
            val id=prefs.getString("diagram_city",null) ?: return
            when(key) {
                "location" -> locate()
                "search" -> regionalSearch?.invoke()
                "wifi" -> diagnostics()
                "updates","tools","wallet" -> regionalTools(id)
                else -> android.widget.Toast.makeText(context,"Эта функция доступна на схеме Москвы",android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        when (key) {
            "recent" -> recent()
            "search" -> search(from==null || to!=null,planning=true)
            "wallet" -> wallet()
            "help" -> help()
            "wifi" -> diagnostics()
            "location" -> locate()
            "tools" -> toolsMenu()
            "updates" -> updatesMenu()
            "stars" -> search(from == null || to != null,true)
            else -> {
                via = null
                val dest = saved(key)
                if (dest == null) searchPlace(key)
                else {
                    to = dest
                    if (from == dest) from = null
                    update()
                    if (from == null) search(true)
                }
            }
        }
    }

    private fun updatesMenu() {
        val prefs = MapSync.source(context)
        val body = column()
        val url = prefs.getString("url","").orEmpty()
        val history = prefs.getString("changes34","").orEmpty()
        if(history.isNotEmpty()) body.addView(button("История обновлений",14){
            val list = column()
            list.addView(label(history,15))
            sheet("Установленные пакеты",list)
        })
        val current = data.rate()
        val labels = listOf("Карта","Тарифы","Расписание","Выходы и пересадки","Закрытия")
        val topics = listOf("stations","fares","schedule","exits","closures")
        val checks = mutableListOf<TextView>()
        body.addView(label("Проверки источников · московское время",13,p.muted))
        for ((i,file) in DataFeed.names.withIndex()) {
            val version = pack.feed?.parts?.get(file)?.version
            val value = version?.let { "v$it" } ?: when (i) {
                0,2,3 -> "v"+pack.version
                else -> "встроено"
            }
            val caption = when (i) {
                0 -> net.stops.size.toString()+" станций"
                1 -> "${current.city} / ${current.suburb} ₽"
                2 -> "${timetable.size} направлений · справочник · ${rail.length()} станций"
                4 -> "${data.active().size} сейчас"
                else -> "вагоны и выходы"
            }
            body.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10),dp(6),dp(10),dp(6))
                if (i%2==0) background = p.shape(p.selection,12)
                addView(column().apply {
                    addView(label(labels[i],16,p.ink))
                    addView(label(caption,13,p.muted))
                    val dateView = label(SourceDates.describe(context,topics[i]),12,p.muted)
                    checks.add(dateView)
                    addView(dateView)
                },weight())
                addView(label(value,13,p.accent))
            },-1,-2)
        }
        val cityCheck=label("Подложка · "+SourceDates.describe(context,"city"),13,p.muted)
        body.addView(cityCheck)
        body.addView(label("Дата проверки источника может отличаться от даты установки пакета.",12,p.muted))
        data.active().forEach { body.addView(label(it.key+" · "+it.note,14,p.accent)) }
        data.upcoming()?.let { body.addView(label("С ${it.start} по Москве · ${it.city} / ${it.suburb} ₽",14,p.accent)) }
        val checked = prefs.getLong("checked",0)
        val status = label(if (checked==0L) "На устройстве обновления ещё не проверялись" else
            java.text.DateFormat.getDateTimeInstance(3,3).format(java.util.Date(checked))+" · "+prefs.getString("status",""),14,p.muted)
        status.setPadding(0,dp(12),0,dp(8))
        body.addView(status)
        val link = EditText(context).apply {
            setTextColor(p.ink)
            setHintTextColor(p.muted)
            hint = "HTTPS · manifest.json"
            setText(url.ifEmpty { prefs.getString("manual",MapSync.DEFAULT) })
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(false)
            setHorizontallyScrolling(false)
            textSize = 14f
            maxLines = 4
            visibility = GONE
        }
        val sourceTitle = if (link.text.toString()==MapSync.DEFAULT) "GitHub · WifiMetro" else "Другой сервер"
        body.addView(button("Источник · $sourceTitle  ▾",14) {
            link.visibility = if (link.visibility==GONE) VISIBLE else GONE
        }.apply { setTextColor(p.accent) },-1,-2)
        body.addView(link)
        fun address(): String? {
            val text = link.text.toString().trim()
            if (!MapDownload.valid(text)) {
                link.visibility = VISIBLE
                link.error = "HTTPS · manifest.json или .wmap без параметров"
                return null
            }
            prefs.edit().putString("manual",text).apply()
            return text
        }
        fun option(text: String, action: () -> Unit) = body.addView(button(text,15,action),-1,-2)
        option(if (url.isEmpty()) "Автообновление · выкл" else "✓ Автообновление · каждые 6 ч") {
            val value = if (url.isEmpty()) address() else ""
            if (value!=null) { MapSync.schedule(context,value); updatesMenu() }
        }
        for ((key,title) in listOf("wifi" to "Только Wi-Fi","notify" to "Уведомлять об изменениях")) {
            body.addView(CheckBox(context).apply {
                text = title
                setTextColor(p.ink)
                isChecked = prefs.getBoolean(key,key=="wifi")
                setOnCheckedChangeListener { _,on ->
                    prefs.edit().putBoolean(key,on).apply()
                    if (key=="notify" && on && context.getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled()!=true)
                        status.text = "Уведомления запрещены в настройках Android"
                }
            })
        }
        if ((pack.feed?.revision ?: 0)<MapSync.BUNDLED_REVISION) option("Установить пакет №${MapSync.BUNDLED_REVISION} из приложения") {
            val app = context.applicationContext
            status.text = "Проверка подписи…"
            Thread {
                val result = MapSync.local(app)
                post {
                    Toast.makeText(app,result,Toast.LENGTH_LONG).show()
                    if (stale()) activity()?.recreate() else status.text = result
                }
            }.start()
        }
        val checkButton = button("Проверить обновления") {
            address()?.let { addr ->
                if (url.isNotEmpty() && addr!=url) MapSync.schedule(context,addr)
                status.text = "Проверка…"
                val app = context.applicationContext
                Thread {
                    val text = MapSync.check(app,addr) { false }
                    post {
                        if (stale()) { Toast.makeText(app,text,Toast.LENGTH_LONG).show(); activity()?.recreate() }
                        else if (status.isAttachedToWindow) {
                            checks.forEachIndexed { i,v -> v.text=SourceDates.describe(context,topics[i]) }
                            cityCheck.text="Подложка · "+SourceDates.describe(context,"city")
                            status.text = text
                            Toast.makeText(context,text,Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }
        }
        body.addView(checkButton.apply {
            setTextColor(p.surface)
            background = p.shape(p.accent)
        },-1,-2)
        fun chooseFile(task: String) = context.startActivity(android.content.Intent(context,TravelFiles::class.java).setAction(task))
        option("Обновить из папки") { chooseFile("folder") }
        option("Импорт .wdata или .wmap") { chooseFile("map") }
        if (pack.installed) option("Вернуть встроенные данные и отключить автообновление") {
            MapSync.schedule(context,"")
            MapPack.revert(context)
            activity()?.recreate()
        }
        menu("Обновление данных",ScrollView(context).apply { addView(body) },android.R.string.cancel).show()
    }

    private fun sheet(title: String,body: LinearLayout) =
        menu(title,ScrollView(context).apply { addView(body) },android.R.string.cancel).show()

    private fun input(prompt: String,number: Boolean = true) = EditText(context).apply {
        hint = prompt
        setTextColor(p.ink)
        setHintTextColor(p.muted)
        minimumHeight = dp(52)
        if (number) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(android.text.InputFilter.LengthFilter(if (number) 6 else 500))
    }

    private fun walking(route: MetroNetwork.Route) {
        val body = column()
        val result = label("",20,p.accent)
        val fields = listOf("До входа" to route.path.first(),"После выхода" to route.path.last()).map { (title,s) ->
            body.addView(station(s,net.landmark(s)))
            val key = "walk:"+s.key
            input(title+" · мин").also { field ->
                field.setText(prefs.getString(key,""))
                body.addView(field)
            }
        }
        fun calculate() {
            val extra = fields.sumOf { it.text.toString().toIntOrNull() ?: 0 }
            result.text = "≈ "+(route.minutes+extra)+" мин вместе с метро"
        }
        fields.forEach { it.doAfterTextChanged { calculate() } }
        calculate()
        body.addView(result)
        body.addView(label("Укажите своё время пешком. Пустое поле считается за 0 мин.",14,p.muted))
        menu("От двери до двери",body,android.R.string.ok) {
            prefs.edit().putString("walk:"+route.path.first().key,fields.first().text.toString())
                .putString("walk:"+route.path.last().key,fields.last().text.toString()).apply()
        }.show()
    }

    private fun help() {
        val body = column()
        body.addView(label("Покажите сотруднику метро, где вы находитесь",15,p.muted))
        body.addView(button("Выбрать станцию",17) { searchPlace("info") })
        for ((name,num) in listOf("Экстренные службы" to "112","Забытые вещи · Московский транспорт" to "3210")) {
            body.addView(button(name+"  ·  "+num) {
                try {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL,android.net.Uri.parse("tel:"+num)))
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context,"Номер для звонка — "+num,Toast.LENGTH_LONG).show()
                }
            }.apply { setTextColor(p.accent) })
        }
        body.addView(label("Для поиска вещи укажите время, линию, направление и приметы вещи. Для звонка нужна мобильная связь.",15))
        body.addView(button("Станции с туалетом рядом") {
            val list = column()
            val nearby = net.stops.filter { amenities[it.id]?.contains("Туалет")==true }.sortedBy { it.name }
            for (s in nearby) list.addView(station(s,amenities[s.id]?.lines()?.firstOrNull { it.contains("Туалет") }).apply {
                setOnClickListener { stationInfo(s) }
            })
            if (nearby.isEmpty()) list.addView(label("Данных нет",16))
            sheet("Рядом со станцией · OSM",list)
        })
        sheet("Помощь в пути",body)
    }

    private fun wallet() {
        val body = column()
        val rate = data.rate()
        body.addView(label("Кошелёк · центр "+rate.city+" ₽ · пригород "+rate.suburb+" ₽",16))
        val cost = input("Цена проездного, ₽")
        cost.setText(prefs.getString("pass",""))
        val count = input("Оплачиваемых поездок за срок")
        val outer = CheckBox(context).apply { text = "Пригород"; setTextColor(p.ink) }
        val result = label("",16,p.accent)
        fun compare() {
            val price = cost.text.toString().toLongOrNull()?.takeIf { it in 1..100000000 } ?: 0
            val trips = count.text.toString().toLongOrNull()?.takeIf { it in 0..1000000 } ?: 0
            val unit = if (outer.isChecked) rate.suburb else rate.city
            result.text = if (price<=0 || unit<=0) "Сравните билеты одной зоны" else
                "Проездной выгоднее от "+(price/unit+1)+" поездок"+
                if (trips==0L) "" else "\nКошелёк ≈ "+unit*trips+" ₽ · "+
                    when {
                        price==unit*trips -> "одинаково"
                        price<unit*trips -> "экономия с проездным "+(unit*trips-price)+" ₽"
                        else -> "экономия с кошельком "+(price-unit*trips)+" ₽"
                    }
        }
        cost.doAfterTextChanged { prefs.edit().putString("pass",it.toString()).apply(); compare() }
        count.doAfterTextChanged { compare() }

        compare()
        listOf(cost,count,outer,result).forEach { body.addView(it) }
        val daily = input("Поездок в день · от 1 до 100")
        val forecast = label("",15,p.accent)
        fun project() {
            val n = daily.text.toString().toIntOrNull()?.takeIf { it in 1..100 }
            val unit = if (outer.isChecked) rate.suburb else rate.city
            forecast.text = if(n==null) "Прогноз при ежедневных поездках" else
                "7 дней ≈ " + TravelRules.costForDays(n,unit,7) + " ₽ · этот месяц ≈ " + TravelRules.costForDays(n,unit,java.time.YearMonth.now(java.time.ZoneId.of("Europe/Moscow")).lengthOfMonth())+" ₽"
        }
        daily.doAfterTextChanged { project() }
        outer.setOnCheckedChangeListener { _,_ -> compare(); project() }
        body.addView(daily)
        body.addView(forecast)
        project()
        val timer = Chronometer(context).apply {
            isCountDown = true
            setTextColor(p.accent)
            textSize = 24f
            gravity = Gravity.CENTER
            setOnChronometerTickListener { if (base<=android.os.SystemClock.elapsedRealtime()) { stop(); text="Время вышло" } }
        }
        fun start(end: Long) {
            val left = end-System.currentTimeMillis()
            timer.visibility = if (left>0) VISIBLE else GONE
            if (left>0) {
                timer.base = android.os.SystemClock.elapsedRealtime()+left
                timer.start()
            } else timer.stop()
        }
        start(prefs.getLong("transferEnd",0))
        body.addView(timer)
        body.addView(label("\nТаймер от момента оплаты. Право на пересадку зависит от маршрута.",14,p.muted))
        val row = LinearLayout(context)
        for (minutes in listOf(rate.normal,rate.extended,0)) row.addView(button(if (minutes==0) "Сброс" else "$minutes мин") {
            val end = System.currentTimeMillis()+minutes*60000L
            prefs.edit().putLong("transferEnd",end).apply()
            start(end)
        },weight())
        body.addView(row)
        body.addView(button("Окончание проездного · в календарь",14) {
            val today = java.time.LocalDate.now()
            android.app.DatePickerDialog(context,{ _,y,m,d ->
                val time = java.time.LocalDate.of(y,m+1,d).atTime(9,0)
                    .atZone(java.time.ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()
                val intent = android.content.Intent(android.content.Intent.ACTION_INSERT)
                    .setData(android.provider.CalendarContract.Events.CONTENT_URI)
                    .putExtra(android.provider.CalendarContract.Events.TITLE,"Истекает проездной Тройки")
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,time)
                    .putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,time+900000L)
                try { context.startActivity(intent) }
                catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context,"Календарь не установлен",Toast.LENGTH_SHORT).show()
                }
            },today.year,today.monthValue-1,today.dayOfMonth).show()
        })
        sheet("Тройка",body)
    }

    private val entrances by lazy { Entrances(context) }

    private fun notebook(s: Stop) {
        val body = column()
        body.addView(label(s.name,30))
        body.addView(label(s.line+" · "+s.title,16,p.accent))
        val gates = entrances.gates(s,map.city.exits[s.id])
        if (gates.isNotEmpty()) {
            body.addView(Entrances.Plot(p,s,gates),-1,dp(184))
            body.addView(label("Выходы по данным OSM · север вверху\nБлизкие номера могут быть скрыты",13,p.muted))
        }
        val links = net.adjacent(s)
        val row = LinearLayout(context)
        for (leg in links.filterNot { it.transfer }) row.addView(button("→ "+leg.b.name,14) { notebook(leg.b) },weight())
        body.addView(row)
        body.addView(View(context).apply { setBackgroundColor(s.color) },-1,dp(6))
        body.addView(label("Выходы · "+map.city.exits[s.id].ifBlank { "нет данных" },16))
        for (leg in links.filter { it.transfer }) body.addView(button("Переход → "+leg.b.line+" · "+leg.b.name,15) { notebook(leg.b) })
        body.addView(label(amenities[s.id].orEmpty(),14,p.muted))
        body.addView(label("\nМои отметки · по московскому времени",16,p.accent))
        val now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Moscow"))
        val key = "crowd:"+s.key+":"+now.dayOfWeek.value+":"
        val levels = listOf("Свободно","Средне","Тесно")
        val history = label("",14)
        fun refresh() {
            val marks = (0..23).mapNotNull { h -> levels.getOrNull(prefs.getInt(key+h,-1))?.let { "$h ч · $it" } }
            val estimate = Crowd.estimate(prefs,s.key,now.dayOfWeek.value,now.hour)
            history.text = (estimate?.let { "В этот час по "+(if(now.dayOfWeek.value<=5) "будням" else "выходным")+" ≈ "+it+"\n" } ?: "") + if (marks.isEmpty()) "За этот день недели отметок пока нет" else marks.joinToString("\n")
        }
        val choices = LinearLayout(context)
        levels.forEachIndexed { i,title -> choices.addView(button(title,14) {
            prefs.edit().putInt(key+now.hour,i).apply()
            refresh()
        },weight()) }
        body.addView(choices)
        refresh()
        body.addView(history)
        val note = input("Моя заметка",false)
        note.setText(prefs.getString("note:"+s.key,""))
        body.addView(note)
        body.addView(button("Сохранить заметку") {
            prefs.edit().putString("note:"+s.key,note.text.toString().trim()).apply()
            opened?.dismiss()
        }.apply { background = p.shape(p.selection) })
        sheet("Связи станции · условная схема",body)
    }

    private fun diagnostics() {
        val body = column()
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        val vpn = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)
        val dns = cm.getLinkProperties(cm.activeNetwork)?.isPrivateDnsActive
        fun state(v: Boolean?) = when(v) { true -> "включён"; false -> "выключен"; null -> "нет данных" }
        val status = TravelWidget.wifi(context)
        body.addView(label(status,19,p.accent))
        body.addView(label(RadioStats.report(context),14,p.muted))
        val trace = pw.thedrhax.mosmetro.services.ConnectionTrace.report()
        body.addView(label(tr("Последняя попытка в этом сеансе","Last attempt in this session"),15,p.accent))
        body.addView(label(trace,14,p.ink))
        body.addView(button(tr("Поделиться обезличенным отчётом","Share anonymous report"),15) {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,trace)
            activity()?.startActivity(android.content.Intent.createChooser(send,null))
        })
        body.addView(label(tr("Незнакомая сеть? Выберите её в настройках Android и откройте уведомление о входе в сеть. Регистрацию выполняет оператор.",
            "Unknown network? Select it in Android settings and open the sign-in notification."),14,p.muted))
        body.addView(button(tr("Открыть настройки Wi-Fi","Open Wi-Fi settings"),15) {
            activity()?.startActivity(android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
        })
        val wifiPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        body.addView(CheckBox(context).apply {
            text = "Повторять вход при потере интернета · со следующего запуска службы"
            setTextColor(p.ink)
            isChecked = wifiPrefs.getBoolean("pref_internet_check",true)
            setOnCheckedChangeListener { _,v -> wifiPrefs.edit().putBoolean("pref_internet_check",v).apply() }
        })
        body.addView(label("\nVPN · "+state(vpn)+"\nЧастный DNS · "+state(dns),16))
        val s = from
        if (s!=null) {
            val key = "wifi:"+s.key
            val log = prefs.getString(key,"").orEmpty()
            body.addView(button("Записать замер · "+s.name) {
                val time = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"))
                prefs.edit().putString(key,("$time · $status\n"+log).lines().take(10).joinToString("\n")).apply()
                diagnostics()
            })
            body.addView(label(log,14,p.muted))
            body.addView(button("Очистить замеры") { prefs.edit().remove(key).apply(); diagnostics() })
        } else body.addView(label("Выберите станцию отправления для записи замера.",15,p.muted))
        body.addView(button("Проверить снова") { diagnostics() })
        sheet("Сеть Android",body)
    }

    private fun toolsMenu() {
        val body = column()
        fun heading(title: String) = body.addView(label(title,15,p.accent).apply { setPadding(0,dp(12),0,dp(5)) })
        fun option(name: String, action: () -> Unit) = body.addView(button(name,15,action),-1,-2)
        fun file(action: String) = context.startActivity(android.content.Intent(context,TravelFiles::class.java).setAction(action))
        option("Помощь в пути") { help() }
        option("Тройка · расходы и пересадки") { wallet() }
        option("Диагностика Wi-Fi") { diagnostics() }
        option("Станции · заметки и загруженность") { searchPlace("info") }
        val widgetManager = android.appwidget.AppWidgetManager.getInstance(context)
        if(widgetManager.isRequestPinAppWidgetSupported){
            for((name,provider) in listOf("Маршруты" to TravelWidget::class.java,"Wi-Fi" to WifiWidget::class.java)){
                option("Добавить виджет · "+name){
                    widgetManager.requestPinAppWidget(android.content.ComponentName(context,provider),null,null)
                }
            }
        }
        heading("В пути")
        for ((key,title) in listOf("early" to "Будильник за две станции вместо одной",
            "starAlert" to "Закрытия избранных · офлайн",
            "hideD" to "Скрыть МЦД","hideRing" to "Скрыть МЦК","hideText" to "Скрыть названия вне маршрута")) {
            body.addView(CheckBox(context).apply {
                text = title
                setTextColor(p.ink)
                isChecked = prefs.getBoolean(key,false)
                setOnCheckedChangeListener { _,on ->
                    prefs.edit().putBoolean(key,on).apply()
                    map.invalidate()
                    if (key=="starAlert") {
                        if(on && context.getSystemService(android.app.NotificationManager::class.java)?.areNotificationsEnabled()!=true)
                            Toast.makeText(context,"Разрешите уведомления WifiMetro в настройках Android",Toast.LENGTH_LONG).show()
                        Updates.schedule(context)
                    }
                }
            })
        }
        heading(tr("Карта","Map"))
        option(if (card.visibility == GONE) tr("Вернуть панель","Show panel") else tr("На весь экран","Full screen")) {
            card.visibility = if (card.visibility == GONE) VISIBLE else GONE
            opened?.dismiss()
        }
        option(tr("Ближайшие станции · GPS","Nearby stations · GPS")) { nearby() }
        option(tr("Размер подписей · ","Label size · ")+prefs.getInt("font",100)+"%") {
            val value = when (prefs.getInt("font",100)) { 100 -> 115; 115 -> 130; 130 -> 90; else -> 100 }
            prefs.edit().putInt("font",value).apply()
            map.labelScale = value/100f
            map.invalidate()
            toolsMenu()
        }
        for ((key,title) in listOf("autoTheme" to tr("Тема системы","System theme"),
            "oled" to tr("AMOLED · чёрный фон","AMOLED · dark map"),"dynamic" to "Material You · Android 12+")) {
            if (key == "dynamic" && android.os.Build.VERSION.SDK_INT < 31) continue
            val active = prefs.getBoolean(key,false)
            option((if (active) "✓ " else "")+title) {
                if(key=="oled" && !active) {
                    androidx.preference.PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean("pref_dark_theme",true).apply()
                    prefs.edit().putBoolean("autoTheme",false).apply()
                }
                prefs.edit().putBoolean(key,!active).apply()
                activity()?.recreate()
            }
        }
        heading(tr("Диагностика","Diagnostics"))
        val report = label(TravelWidget.wifi(context),15)
        body.addView(report)
        option(tr("Повторить проверку","Refresh status")) {
            report.text = TravelWidget.wifi(context)
            pw.thedrhax.mosmetro.widgets.StatusWidget.updateAll(context)
        }
        val settings = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val quiet = settings.getBoolean("metro_problems_only",false)
        option((if (quiet) "✓ " else "")+tr("Оповещать о проблемах","Alert on problems")) {
            settings.edit().putBoolean("metro_problems_only",!quiet).apply()
            toolsMenu()
        }
        body.addView(label(tr("Успешный вход без звука. Системное уведомление службы остаётся.",
            "Silent on success. The service notification remains visible."),13,p.muted))
        option(tr("Панель Wi-Fi","Wi-Fi panel")) {
            try { context.startActivity(android.content.Intent(android.provider.Settings.Panel.ACTION_WIFI)) }
            catch (_: android.content.ActivityNotFoundException) { report.text = tr("Панель недоступна","Panel unavailable") }
        }
        option("Обновление данных · "+(pack.feed?.revision ?: pack.version)) { updatesMenu() }
        heading(tr("Избранное и настройки карты","Places and map settings"))
        body.addView(label(tr("Файл содержит Дом и Работу. Храните его в надёжном месте.","File includes Home and Work. Keep it private."),13,p.muted))
        option(tr("Сохранить копию","Back up")) { file("backup") }
        option(tr("Восстановить","Restore")) { file("restore") }
        menu(tr("Инструменты","Tools"),ScrollView(context).apply { addView(body) },android.R.string.cancel).show()
    }

    private fun activity(): android.app.Activity? {
        var c = context
        while (c is android.content.ContextWrapper) {
            if (c is android.app.Activity) return c
            c = c.baseContext
        }
        return null
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun nearby() {
        val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
        val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
        if (context.checkSelfPermission(fine) != PERMISSION_GRANTED && context.checkSelfPermission(coarse) != PERMISSION_GRANTED) {
            activity()?.requestPermissions(arrayOf(fine,coarse),3232)
            Toast.makeText(context,tr("После разрешения повторите поиск","Retry after granting access"),Toast.LENGTH_LONG).show()
            return
        }
        val lm = context.getSystemService(android.location.LocationManager::class.java) ?: return
        val body = column()
        val msg = label(tr("Поиск на поверхности…","Getting location…"),15)
        body.addView(msg)
        val dialog = menu(tr("Рядом","Nearby"),ScrollView(context).apply { addView(body) },android.R.string.cancel)
        dialog.show()
        val listener = object: android.location.LocationListener {
            override fun onLocationChanged(loc: android.location.Location) {
                lm.removeUpdates(this)
                if (!dialog.isShowing) return
                msg.text = tr("По прямой · приблизительно","Straight line · approximate")
                net.stops.map { s ->
                    val result = FloatArray(1)
                    android.location.Location.distanceBetween(loc.latitude,loc.longitude,55.755-s.y/11100.0,37.62+s.x/6250.0,result)
                    s to result[0].toInt()
                }.sortedBy { it.second }.take(5).forEach { (s,m) ->
                    body.addView(station(s,"≈ "+m+tr(" м"," m")+entrances.nearest(s,map.city.exits[s.id],loc)).apply {
                        setOnClickListener { dialog.dismiss(); choose(s,true) }
                    })
                }
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String,status: Int,extras: android.os.Bundle?) {}
        }
        fun stop() {
            lm.removeUpdates(listener)
            if (body.childCount == 1) msg.text = tr("Нет сигнала. Повторите на поверхности.","No fix. Try outdoors.")
        }
        val timeout = Runnable { stop() }
        dialog.setOnDismissListener { msg.removeCallbacks(timeout); stop(); if (opened === dialog) opened = null }
        val provider = if (context.checkSelfPermission(fine)==PERMISSION_GRANTED && lm.isProviderEnabled("gps")) "gps" else "network"
        try {
            if (!lm.isProviderEnabled(provider)) stop() else {
                lm.requestLocationUpdates(provider,1000L,0f,listener)
                msg.postDelayed(timeout,20000)
            }
        } catch (_: SecurityException) { stop() } catch (_: IllegalArgumentException) { stop() }
    }

    private fun share(path: List<Stop>, info: String) {
        val text = info+"\n"+path.joinToString("\n") { it.line+" · "+it.name }
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT,text)
        context.startActivity(android.content.Intent.createChooser(intent,null))
    }

    private fun saveMap() {
        if (map.width == 0 || map.height == 0) return
        val image = android.graphics.Bitmap.createBitmap(map.width,map.height,android.graphics.Bitmap.Config.ARGB_8888)
        map.draw(android.graphics.Canvas(image))
        val resolver = context.contentResolver
        Thread {
            var uri: android.net.Uri? = null
            val success = try {
                val values = android.content.ContentValues().apply {
                    put("_display_name","WifiMetro-"+System.currentTimeMillis()+".png")
                    put("mime_type","image/png")
                    put("is_pending",1)
                }
                val row = requireNotNull(resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values))
                uri = row
                requireNotNull(resolver.openOutputStream(row)).use { check(image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)) }
                values.clear()
                values.put("is_pending",0)
                check(resolver.update(row,values,null,null)==1)
                true
            } catch (_: Exception) {
                uri?.let { runCatching { resolver.delete(it,null,null) } }
                false
            } finally { image.recycle() }
            post { Toast.makeText(context,if (success) tr("Карта в галерее","Saved to gallery") else tr("Ошибка записи","Save failed"),Toast.LENGTH_SHORT).show() }
        }.start()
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
        location.stop()
        regionLocation?.stop()
        opened?.dismiss()
        if (activeRide !== opened) activeRide?.dismiss()
        super.onDetachedFromWindow()
    }

    private fun label(value: String, size: Int, color: Int = p.ink) = TextView(context).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
    }

    private fun menu(title: String, content: View, action: Int,
                     minimize: ((Dialog) -> Unit)? = null, confirm: (() -> Unit)? = null): Dialog {
        val theme = if (p.dark) android.R.style.Theme_Material_Dialog_NoActionBar
            else android.R.style.Theme_Material_Light_Dialog_NoActionBar
        val dialog = Dialog(context,theme)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(column().apply {
            background = p.shape(p.surface,24)
            setPadding(dp(20),dp(20),dp(20),dp(16))
            val heading = label(title,21).apply {
                isAccessibilityHeading = true
                setTypeface(null,Typeface.BOLD)
                setPadding(0,0,0,if (minimize == null) dp(12) else 0)
            }
            if (minimize == null) addView(heading,-1,-2)
            else addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(heading,weight())
                addView(button(tr("Свернуть","Minimize"),16) { minimize(dialog) }.apply {
                    setTextColor(p.accent)
                    setPadding(dp(12),0,dp(12),0)
                    background = p.shape(p.selection,16)
                },-2,-2)
            },-1,-2)
            if (content is ScrollView) content.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            addView(content,LayoutParams(-1,-2,1f))
            addView(button(str(action)) { confirm?.invoke(); dialog.dismiss() }.apply {
                background = p.shape(if (action == android.R.string.ok) p.accent else p.selection,16)
                setTextColor(if (action == android.R.string.ok) p.surface else p.accent)
                setTypeface(null,Typeface.BOLD)
            },LayoutParams(-1,-2).apply { topMargin = dp(12) })
        })
        if (action == R.string.trip_finish) dialog.setCanceledOnTouchOutside(false)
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
    private val guide by lazy {
        pack.open(context,"guide.tsv").bufferedReader().useLines { rows ->
            rows.associate { row ->
                val fields = row.split('\t')
                (fields[0].toInt() to fields[1].toInt()) to fields.drop(2).associate {
                    it.first() to it.drop(2).split(',')
                }
            }
        }
    }

    private val rail by lazy {
        context.assets.open("rail.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
    }

    private val timetable by lazy {
        pack.open(context,"times.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { row ->
                val t = row.split('\t')
                if (t.size!=7) null else (t[0] to t[1]) to TravelRules.trainTimes(t.subList(2,6),t[6].toIntOrNull()==null)
            }.toMap()
        }
    }
    private fun transferNote(a: Stop,b: Stop) = when (a.key+"→"+b.key) {
        "7/Пушкинская→2/Тверская","7/Пушкинская→9/Чеховская",
        "2/Тверская→7/Пушкинская","2/Тверская→9/Чеховская" -> "Центр зала → лестница по указателю «"+b.name+"»"
        "5/Комсомольская→1/Комсомольская" -> "Центр зала → коридор к Сокольнической линии и Казанскому вокзалу"
        "8/Третьяковская→2/Новокузнецкая" -> "Северный зал → восточный торец → середина зала «Новокузнецкой»"
        "2/Новокузнецкая→8/Третьяковская" -> "Южный торец → южный зал «Третьяковской» → поезда к Новокосино"
        else -> ""
    }
    private val amenities by lazy {
        pack.open(context,"amenities.tsv").bufferedReader().useLines { lines ->
            lines.associate { it.substringBefore('\t').toInt() to it.substringAfter('\t').replace("\\n","\n") }
        }
    }
    private fun accessNote(s: Stop) = when (s.key) {
        "17/Звенигородская" -> tr("Восточный и западный вестибюли · ул. Шеногина, Шелепихинское шоссе, 1-й Силикатный проезд","East and west lobbies · Шеногина, Шелепихинское шоссе, 1-й Силикатный проезд")
        "D3/Малино" -> tr("Платформу закрывали на реконструкцию. Проверьте остановку поезда перед поездкой.","Platform closed for reconstruction in 2023. Check current service before travelling.")
        "D1/Тимирязевская" -> tr("№1 · метро, Дмитровское шоссе\n№2 · ул. Яблочкова и Фонвизина","№1 · Metro, Дмитровское шоссе\n№2 · Яблочкова, Фонвизина")
        "D2/Царицыно" -> tr("№1–2 · метро, парк «Сосенки»\n№3–4 · музей-заповедник «Царицыно»","№1–2 · Metro, Сосенки park\n№3–4 · Царицыно museum")
        "D4/Серп и Молот" -> tr("№1 · метро, Международная ул.\n№2 · шоссе Энтузиастов","№1 · Metro, Международная\n№2 · шоссе Энтузиастов")
        else -> ""
    }

    private val estimateNote get() = tr("≈ По расположению на карте. Лестницы и коридоры могут вести в другую часть платформы.",
        "≈ Based on map positions. Stairs and corridors may lead to a different part of the platform.")

    private fun carHint(s: Stop, previous: Stop, target: Stop? = null, all: Boolean = false): String {
        val groups = guide[s.id to previous.id].orEmpty()
        val hints = mutableListOf<String>()
        for (zone in "FCMBU") {
            val items = groups[zone] ?: continue
            val destinations = mutableListOf<String>()
            val selected = prefs.getString("exit:"+s.key,null)
            val exits = items.filterNot { it.startsWith("@") }.filter {
                all || selected == null || selected !in map.city.exits[s.id].split(", ") || it == selected
            }
            if (target == null && exits.isNotEmpty()) destinations.add("№ " + exits.joinToString(", "))
            for (id in items.filter { it.startsWith("@") }) {
                val stop = net.stops[id.drop(1).toInt()]
                if (all || stop == target) destinations.add("→ " + stop.line + " · " + stop.name)
            }
            if (destinations.isEmpty()) continue
            val part = when (zone) {
                'F' -> tr("≈ Первые вагоны","≈ Front cars")
                'B' -> tr("≈ Последние вагоны","≈ Rear cars")
                'C' -> tr("Середина поезда","Middle cars")
                'U' -> tr("Вагон неизвестен","Car unknown")
                else -> tr("≈ Середина поезда","≈ Middle cars")
            }
            hints.add(part + "  " + destinations.joinToString("  "))
        }
        return hints.joinToString("\n")
    }

    private fun stationInfo(s: Stop, arrival: Stop? = null) {
        val body = column()
        val links = net.adjacent(s)
        body.addView(station(s,s.title))
        body.addView(button("Схема станции · заметки · загрузка",15) { notebook(s) }.apply { setTextColor(p.accent) })
        body.addView(button("Ехать через эту станцию",15) { opened?.dismiss(); via=s; update() })
        fun section(title: String,value: String) {
            if (value.isEmpty()) return
            body.addView(label(title,13,p.accent).apply { setPadding(0,dp(10),0,dp(3)) })
            body.addView(label(value,15))
        }
        data.active().firstOrNull { it.key==s.key }?.let { section("Станция закрыта",it.note) }
        val departures = links.filterNot { it.transfer }.mapNotNull {
            timetable[s.key to it.b.key]?.let { times -> "→ "+it.b.name+" · "+times }
        }
        if (departures.isNotEmpty()) {
            section(tr("Первый и последний поезд · мск","First and last train · MSK"),departures.joinToString("\n"))
            body.addView(label(tr("Мосметро и vMetro · возможны изменения","Metro directory · times may change"),12,p.muted))
        }
        val extra = rail.optJSONObject(s.key)
        if (departures.size < links.count { !it.transfer }) {
            extra?.optJSONArray("tracks")?.let { tracks ->
                section("По путям · первый и последний поезд",
                    (0 until tracks.length()).joinToString("\n") { tracks.getString(it) })
                body.addView(label("Справочно · vgorode.moscow · чётные и нечётные даты",12,p.muted))
            }
        }
        val slug=extra?.optString("rail").orEmpty()
        if (slug.isNotEmpty()) {
            val app=context.applicationContext
            val cache=app.getSharedPreferences("rail.board",0)
            fun display(text:String) {
                val board=column()
                board.addView(label(text,15))
                board.addView(label("билет.сайт · уточняйте изменения у перевозчика",13,p.muted))
                sheet(s.name+" · отправления",board)
            }
            if (cache.getString(slug,"")?.startsWith(RailBoard.today()+" ·")==true)
                body.addView(button("Рейсы на сегодня · сохранено",15) {
                    val saved=cache.getString(slug,"").orEmpty()
                    if (saved.startsWith(RailBoard.today()+" ·")) display(saved)
                })
            val request=button("Загрузить отправления на сегодня",15) {}
            request.setOnClickListener {
                val day=RailBoard.today()
                request.isEnabled=false
                request.text="Проверяем расписание…"
                Thread {
                    val text=runCatching { RailBoard.load(slug,s.name,day) }.getOrNull()
                    if (text!=null && RailBoard.today()==day) cache.edit().putString(slug,text).apply()
                    request.post {
                        if (request.isAttachedToWindow) {
                            request.isEnabled=true
                            request.text="Загрузить отправления на сегодня"
                            if (text==null || RailBoard.today()!=day) request.text="Нет свежих данных · повторить"
                            else display(text)
                        }
                    }
                }.start()
            }
            body.addView(request)
            body.addView(label("билет.сайт · по запросу через интернет, сохраняется до конца дня",12,p.muted))
        }
        section(tr("Ориентиры","Landmarks"),net.landmark(s))
        section(tr("Выходы","Exits"),map.city.exits[s.id])
        val numbers = map.city.exits[s.id].split(", ").filter { it.isNotEmpty() }
        if (numbers.size > 1) {
            val buttons = LinearLayout(context)
            for (number in numbers) buttons.addView(button("№"+number,14) {
                prefs.edit().putString("exit:"+s.key,number).apply()
                if (from == s) from = null
                choose(s,false)
                opened?.dismiss()
            },dp(54),-2)
            body.addView(label(tr("Выбрать выход для маршрута","Choose destination exit"),13,p.muted))
            body.addView(HorizontalScrollView(context).apply { addView(buttons) })
        }
        section(tr("На станции","At the station"),accessNote(s))
        val directions = links.filterNot { it.transfer }.map { it.b }
        if (directions.isNotEmpty()) {
            val hints = label("",15)
            val choices = column()
            fun select(previous: Stop) {
                hints.text = carHint(s,previous,all=true)
                directions.forEachIndexed { i,stop ->
                    val selected = stop == previous
                    val item = choices.getChildAt(i) as TextView
                    item.isSelected = selected
                    item.text = (if (selected) "✓ " else "") + stop.name
                    item.background = p.shape(if (selected) p.selection else p.surface)
                }
            }
            for (stop in directions) choices.addView(button(stop.name,14) { select(stop) },-1,-2)
            select(arrival?.takeIf { it in directions } ?: directions.first())
            if (hints.text.isNotEmpty()) {
                body.addView(label(tr("Вагоны · откуда приезжаете?","Cars · arriving from"),13,p.accent))
                body.addView(choices)
                body.addView(hints)
                body.addView(label(estimateNote,13,p.muted))
            } else section(tr("Соседние станции","Adjacent stops"),directions.joinToString(" · ") { it.name })
        }
        section(tr("Пересадки","Transfers"),links.filter { it.transfer }.joinToString("\n") { it.b.line+" · "+it.b.name })
        section(tr("Как пройти","Directions"),links.filter { it.transfer }.map { transferNote(s,it.b) }.filter { it.isNotEmpty() }.joinToString("\n"))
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
                TravelWidget.refresh(context)
                opened?.dismiss()
                update()
            },weight())
        }
        body.addView(shortcuts,-1,-2)
        amenities[s.id]?.let {
            section("OpenStreetMap · "+tr("На станции и рядом","At or near the station"),it)
            body.addView(label(tr("По прямой от центра станции. Доступность и часы работы могут меняться. Время поездов уточняйте отдельно.",
                "Straight-line distances. Access and opening hours may change. Check train schedules separately."),13,p.muted))
        }
        menu(tr("Станция","Station"),ScrollView(context).apply { addView(body) },android.R.string.cancel).apply {
            window?.setGravity(Gravity.BOTTOM)
            window?.setWindowAnimations(android.R.style.Animation_InputMethod)
            show()
        }
    }
    private fun remember(a: Stop,b: Stop) {
        val key = a.key+"|"+b.key+(via?.let { "|"+it.key } ?: "")
        val rows = prefs.getString("trips","").orEmpty().lines()
        prefs.edit().putString("trips",(listOf(key)+rows).filter { it.isNotEmpty() }.distinct().take(10).joinToString("\n")).apply()
    }
    private fun recent() {
        val list = column()
        for (row in prefs.getString("trips","").orEmpty().lines()) {
            val keys = row.split('|')
            if (keys.size !in 2..3) continue
            val start = net.stops.find { it.key == keys[0] } ?: continue
            val end = net.stops.find { it.key == keys[1] } ?: continue
            val middle = if (keys.size==3) net.stops.find { it.key == keys[2] } ?: continue else null
            list.addView(button(start.line+" "+start.name+" → "+end.line+" "+end.name+(middle?.let { "\nЧерез "+it.name } ?: ""),15) {
                opened?.dismiss()
                via = middle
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
    private fun search(origin: Boolean,favorites: Boolean = false,placeKey: String? = null,planning: Boolean = false) {
        val body = column()
        val input = EditText(context).apply {
            hint = if (placeKey=="via" || placeKey=="info") "Название станции" else str(if (origin) R.string.map_from else R.string.map_to)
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
        val dialog = menu(if (planning) (if (origin) tr("Отправление","Departure") else tr("Куда едем?","Destination")) else if (placeKey=="via") "Через станцию" else places().find { it.first == placeKey }?.second ?: str(if (favorites) R.string.map_favorites else R.string.map_search),body,android.R.string.cancel)
        fun results() = net.search(input.text.toString()).filter { (!favorites || it.key in stars) && (origin || it != from) && (placeKey != "via" || (it != from && it != to)) }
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
                            if (placeKey == "via") { via = s; update(); return@setOnClickListener }
                            if (placeKey == "info") { notebook(s); return@setOnClickListener }
                            if (placeKey != null) prefs.edit().putString(placeKey,s.key).apply()
                            if (planning && origin) {
                                via = null
                                choose(s,true,true)
                                search(false,planning=true)
                                return@setOnClickListener
                            }
                            choose(s,if (placeKey == null) origin else from == null,favorites && origin)
                        }
                    },weight())
                    addView(button(if (s.key in stars) "★" else "☆",24) {
                        if (!stars.add(s.key)) stars.remove(s.key)
                        prefs.edit().putStringSet("stars",stars.toSet()).apply()
                        Updates.alert(context)
                        TravelWidget.refresh(context)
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
        if (via == from || via == to) via = null
        prefs.edit().putString("via",via?.key).putString("from",from?.key).putString("to",to?.key).apply()
        TravelWidget.refresh(context)
        val a = from
        val b = to
        val blocked = data.active().map { it.key }.toSet()
        if(a==null || b==null || (avoidedLine!=null && net.available(a,b,mode,blocked,via,avoidedLine)==null))
            avoidedLine=null
        fun variants(origin: Stop,dest: Stop) = MetroNetwork.Mode.values().mapNotNull {
            net.available(origin,dest,it,blocked,via,avoidedLine)?.let { trip -> it to trip }
        }
        fun cheapest(origin: Stop,dest: Stop) = variants(origin,dest).minWithOrNull(
            compareBy<Pair<MetroNetwork.Mode,MetroNetwork.Route>> { TravelRules.fare(it.second,data.rate()).total }.thenBy { it.second.minutes })
        val route = if (a == null || b == null) null else if (budget) cheapest(a,b)?.second else net.available(a,b,mode,blocked,via,avoidedLine)
        map.path = route?.path ?: if (a!=null && b!=null) emptyList() else listOfNotNull(a,b)
        map.invalidate()
        map.post { if (map.path.isEmpty()) map.overview() else map.animateFit() }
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
        if (a != null || b != null) row.addView(button("×",23) { from = null; to = null; via = null; update() }.apply {
            contentDescription = str(R.string.map_clear)
        },dp(48),-2)
        card.addView(row,-1,-2)
        if(route!=null) row.visibility=GONE
        via?.let { v -> card.addView(button("Через "+v.name+"   ×",14) { via = null; update() },-1,-2) }
        if (route == null) {
            if (a!=null && b!=null) card.addView(label("Маршрут недоступен с учётом закрытий",14,p.accent))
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
        val info = context.getString(R.string.map_summary,route.minutes,path.size-1-transfers,route.changes.size)
        val handle=View(context).apply { background=p.shape(p.muted,3); alpha=.4f }
        card.addView(handle,0,LayoutParams(dp(36),dp(4)).apply { gravity=Gravity.CENTER_HORIZONTAL; bottomMargin=dp(4) })
        val summary=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
        summary.addView(button(tr(route.minutes.toString()+" мин",route.minutes.toString()+" min"),25){
            row.visibility=if(row.visibility==VISIBLE) GONE else VISIBLE
        }.apply {
            gravity=Gravity.CENTER_VERTICAL
            setTypeface(null,Typeface.BOLD)
            contentDescription=tr("Изменить маршрут","Edit route")
        },weight())
        val n=route.changes.size
        val caption=when(n){
            0 -> tr("Без пересадок","Direct")
            1 -> tr("1 пересадка","1 transfer")
            in 2..4 -> tr("$n пересадки","$n transfers")
            else -> tr("$n пересадок","$n transfers")
        }
        fun openOptions() {
            val options = column()
            options.addView(button("Через станцию…") { searchPlace("via") })
            cheapest(path.first(),path.last())?.second?.let { low ->
                options.addView(button("Дешевле среди вариантов · "+TravelRules.fare(low,data.rate()).total+" ₽ · "+low.minutes+" мин",15) {
                    budget = true
                    opened?.dismiss()
                    update()
                })
            }
            for (option in MetroNetwork.Mode.values()) {
                val trip = net.available(path.first(),path.last(),option,data.active().map { it.key }.toSet(),via,avoidedLine) ?: continue
                val caption = context.getString(R.string.map_summary,trip.minutes,trip.path.size-1-trip.changes.count {
                    trip.path[it].line != trip.path[it-1].line
                },trip.changes.size)
                options.addView(button(modes[option.ordinal]+"\n"+caption+
                    "\n≈ "+TravelRules.fare(trip,data.rate()).total+" ₽  ·  %.1f км".format(trip.path.zipWithNext().sumOf { (u,v) ->
                        kotlin.math.hypot((u.x-v.x).toDouble(),(u.y-v.y).toDouble()) } / 100),14) {
                    opened?.dismiss()
                    budget = false
                    mode = option
                    update()
                }.apply {
                    setPadding(dp(8),dp(10),dp(8),dp(10))
                    if (!budget && option == mode) background = p.shape(p.selection)
                },-1,-2)
            }
            lineDetails(options,net,route,avoidedLine,
                { line -> net.available(path.first(),path.last(),mode,blocked,via,line) },
                { line -> opened?.dismiss(); avoidedLine=line; budget=false; update() })
            menu(tr("Варианты маршрута","Route options"),ScrollView(context).apply { addView(options) },android.R.string.cancel).show()
        }
        summary.addView(button(caption+"  ▾",15,::openOptions).apply { setTextColor(p.muted) },-2,-2)
        summary.addView(button("✎",20){ row.visibility=if(row.visibility==GONE) VISIBLE else GONE }.apply {
            contentDescription=tr("Изменить маршрут","Edit route")
        },dp(40),-2)
        card.addView(summary,-1,-2)
        card.addView(routeOptionsButton(::openOptions).apply {
            avoidedLine?.let { text="$text · Без линии $it" }
        },-1,-2)
        if(warning.isNotEmpty()) card.addView(label(warning.trim(),13,p.accent))
        val legRow=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL; isBaselineAligned=false }
        fun badge(s:Stop)=label(s.line,13,if(ColorUtils.calculateContrast(Color.WHITE,s.color)>=4.5) Color.WHITE else Color.BLACK).apply {
            gravity=Gravity.CENTER
            setPadding(0,0,0,0)
            setTypeface(null,Typeface.BOLD)
            background=p.shape(s.color,16)
        }
        val change=route.changes.firstOrNull()
        val desc=if(change==null) path.first().name+" → "+path.last().name else
            path[change-1].name+" → "+path[change].name
        legRow.addView(badge(path.first()),dp(28),dp(28))
        legRow.addView(button(desc,14){}.apply { maxLines=2; ellipsize=android.text.TextUtils.TruncateAt.END; setTypeface(null,Typeface.BOLD) },weight())
        if(change!=null) legRow.addView(badge(path[change]),dp(28),dp(28))
        card.addView(legRow,-1,-2)
        legRow.getChildAt(1).setOnClickListener {
            if (blocked != data.active().map { it.key }.toSet()) {
                update()
                Toast.makeText(context,"Изменились ограничения. Маршрут пересчитан.",Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            remember(path.first(),path.last())
            val details = column()
            details.addView(button(tr("Начать поездку","Start trip")) { ride(route) }.apply {
                background = p.shape(p.selection)
                setTextColor(p.accent)
            },-1,-2)
            val actions = LinearLayout(context)
            actions.addView(button(tr("Прибыть к","Arrive by"),14) { planner(route.minutes) },weight())
            actions.addView(button(tr("Поделиться","Share"),14) { share(path,info) },weight())
            actions.addView(button("PNG",14) { saveMap() },weight())
            details.addView(actions,-1,-2)
            details.addView(button("Пешком до и после метро",15) { walking(route) })
            val price = data.rate()
            val fare = TravelRules.fare(route,price)
            val zone = if (fare.outer) tr("Пригород","Suburban") else tr("Центральная","Central")
            details.addView(label("Тройка · "+zone+" · ≈ "+fare.total+" ₽ · "+fare.payments+tr(" опл."," payments"),14,p.muted))
            details.addView(label(tr("Кошелёк · ${price.start} · без льгот и повторного входа",
                "Wallet · ${price.start} · no discounts or re-entry"),12,p.muted))
            val exitKey = "exit:"+path.last().key
            prefs.getString(exitKey,null)?.let { number ->
                details.addView(button(tr("Выход №","Exit №")+number+tr(" · Сбросить"," · Reset"),14) {
                    prefs.edit().remove(exitKey).apply()
                    opened?.dismiss()
                    update()
                },-1,-2)
            }
            path.forEachIndexed { i,s ->
                if (i in route.changes && path[i-1].line != s.line ||
                    i+1 in route.changes && path[i+1].line == s.line) {
                    val change = if (i > 0 && i in route.changes && path[i-1].line != s.line) {
                        val minutes = (route.times[i]-route.times[i-1]+59)/60
                        path[i-1].line+" → "+s.line+" · ≈ "+minutes+tr(" мин пешком"," min walk")
                    } else tr("Смена поезда","Change trains")
                    details.addView(label(str(R.string.map_change)+" · "+change,14,p.accent).apply {
                        setPadding(dp(12),dp(8),dp(12),dp(8))
                        background = p.shape(p.selection,10)
                    },-1,-2)
                }
                details.addView(station(s,if (i == 0 || i in route.changes) s.title else null).apply {
                    setOnClickListener { stationInfo(s,path.getOrNull(i-1)) }
                },-1,-2)
                val next = path.getOrNull(i+1)
                if (next!=null && (i==0 || i in route.changes)) {
                    details.addView(label("Направление → "+next.name,14,p.accent))
                    timetable[s.key to next.key]?.let { times ->
                        details.addView(label(tr("Первый / последний · ","First / last · ")+times,13,p.muted))
                    }
                }
                if (next!=null && s.line!=next.line) {
                    val note = transferNote(s,next)
                    if (note.isNotEmpty()) details.addView(label(note,14,p.muted))
                }
                val arriving = i > 0 && path[i-1].line == s.line
                if (arriving && (next == null || next.line != s.line)) {
                    val following = next?.let { " · переход на "+it.line } ?: " · выход в город"
                    details.addView(label("Прибытие со ст. "+path[i-1].name+following,13,p.muted))
                    val sideKey = "doors:"+path[i-1].key+">"+s.key
                    val sides = listOf("Сторона выхода · отметить","По моей отметке · слева","По моей отметке · справа","По моей отметке · обе стороны")
                    val side = button(sides[prefs.getInt(sideKey,0)],14) {}
                    side.setOnClickListener {
                        android.app.AlertDialog.Builder(context).setTitle("Двери по ходу поезда · "+s.name)
                            .setItems(arrayOf("Убрать отметку","Слева","Справа","Обе стороны")) { _,which ->
                                prefs.edit().putInt(sideKey,which).apply()
                                side.text = sides[which]
                            }.show()
                    }
                    details.addView(side,-1,-2)
                    val hint = carHint(s,path[i-1],next)
                    for (line in hint.lines().filter { it.isNotBlank() }) {
                        details.addView(label(line,14,p.accent))
                        val part = when (line.substringBefore("  ")) {
                            tr("≈ Первые вагоны","≈ Front cars") -> 'F'
                            tr("≈ Последние вагоны","≈ Rear cars") -> 'B'
                            tr("Вагон неизвестен","Car unknown") -> 'U'
                            else -> 'M'
                        }
                        if (part != 'U') {
                            details.addView(train(part),-1,dp(26))
                            details.addView(label("Начало поезда →",13,p.muted))
                        }
                    }
                } else if (next == null && map.city.exits[s.id].isNotBlank()) {
                    details.addView(label(tr("Выходы · ","Exits · ")+map.city.exits[s.id],14,p.accent))
                }
                val note = accessNote(s)
                if (note.isNotBlank() && (next == null || s.key == "D3/Малино")) details.addView(label(note,14))
            }
            details.addView(label(estimateNote,13,p.muted))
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
        }
        legRow.getChildAt(1).contentDescription=desc+" · "+str(R.string.map_show)
        card.addView(button(tr("Начать поездку","Start trip"),17){
            if(blocked!=data.active().map { it.key }.toSet()) update() else {
                remember(path.first(),path.last())
                ride(route)
            }
        }.apply {
            background = p.shape(p.selection)
            setTextColor(p.accent)
            setTypeface(null,Typeface.BOLD)
        },-1,-2)
    }
}
