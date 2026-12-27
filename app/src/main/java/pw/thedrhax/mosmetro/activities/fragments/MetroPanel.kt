package pw.thedrhax.mosmetro.activities.fragments

import android.view.*
import android.widget.*
import android.graphics.Typeface
import androidx.appcompat.app.AlertDialog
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
    private val map = MetroCanvas(p,net) { choose(it,from == null || to != null, true) }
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

    private fun search(origin: Boolean,favorites: Boolean = false) {
        val body = column()
        val input = EditText(context).apply {
            hint = str(if (origin) R.string.map_from else R.string.map_to)
            setSingleLine()
        }
        val list = ListView(context)
        body.setPadding(dp(14),0,dp(14),0)
        body.addView(input)
        body.addView(list,-1,dp(340))
        val empty = TextView(context).apply {
            text = str(if (favorites) R.string.map_empty else R.string.map_missing)
            setPadding(0,dp(12),0,dp(12))
        }
        body.addView(empty)
        list.emptyView = empty
        val dialog = AlertDialog.Builder(context).setTitle(if (favorites) R.string.map_favorites else R.string.map_search)
            .setView(body).setNegativeButton(android.R.string.cancel,null).create()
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
                    addView(button(s.name+"\n"+s.line+" · "+s.title,15) {
                        dialog.dismiss()
                        choose(s,origin,favorites && origin)
                    }.apply {
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(12),dp(8),dp(4),dp(8))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setStroke(dp(2),s.color)
                            cornerRadius = dp(12).toFloat()
                        }
                    },weight())
                    addView(button(if (s.key in stars) "★" else "☆",24) {
                        if (!stars.add(s.key)) stars.remove(s.key)
                        prefs.edit().putStringSet("stars",stars.toSet()).apply()
                        refresh()
                    }.apply { contentDescription = str(R.string.map_favorites)+" · "+s.name },dp(48),-2)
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
        val route = if (a != null && b != null) net.route(a,b) else null
        map.path = route?.path ?: listOfNotNull(a,b)
        map.invalidate()
        if (map.path.isNotEmpty()) map.post { map.fit() }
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
        if (route == null) return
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
        card.addView(button(str(R.string.map_show)) {
            val details = path.mapIndexed { i,s ->
                val change = if (i in route.changes && path[i-1].line != s.line) "\n"+str(R.string.map_change)+"\n" else ""
                val switch = if (i+1 in route.changes && path[i+1].line == s.line) " · "+str(R.string.map_change) else ""
                change+s.line+"  "+s.name+switch
            }.joinToString("\n")
            AlertDialog.Builder(context).setTitle(info)
                .setMessage(details+warning+"\n\n"+str(R.string.map_estimate))
                .setPositiveButton(android.R.string.ok,null).show()
        }.apply {
            background = p.shape(p.accent)
            setTextColor(p.surface)
            setTypeface(null,Typeface.BOLD)
        },-1,-2)
    }
}
