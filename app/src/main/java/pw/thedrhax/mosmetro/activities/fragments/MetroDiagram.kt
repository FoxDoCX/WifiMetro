package pw.thedrhax.mosmetro.activities.fragments

import android.graphics.Path
import android.graphics.PointF
import kotlin.math.min

/** Each row is a chain of x,y,line/station anchors. A dash is a bend without a stop. */
internal class MetroDiagram(net: MetroNetwork, city: MetroBackdrop, rows: List<String>) {
    private val n = net.stops.size
    private val tracks = mutableMapOf<Int,Path>()
    private fun key(a: Int,b: Int) = min(a,b)*n + maxOf(a,b)
    fun track(a: Int,b: Int) = tracks[key(a,b)]

    init {
        val stops = net.stops.associateBy { it.key }
        val links = net.legs.mapTo(hashSetOf()) { key(it.a.id,it.b.id) }
        for (row in rows) {
            val points = mutableListOf<PointF>()
            val ids = mutableListOf<Int?>()
            for (item in row.split(';')) {
                val (x,y,name) = item.split(',',limit=3)
                points.add(PointF(x.toFloat(),y.toFloat()))
                ids.add(if (name == "-") null else stops[name]?.id ?: -1)
            }
            // Updated packs may rename stations or insert a new one. Keep their own geometry then.
            val chain = ids.filterNotNull()
            if (-1 in chain || chain.zipWithNext().any { key(it.first,it.second) !in links }) continue
            var start = chain.first()
            var section = Path()
            for ((i,c) in points.withIndex()) {
                val before = points.getOrElse(i-1) { c }
                val after = points.getOrElse(i+1) { c }
                fun distance(to: PointF) = PointF.length(to.x-c.x,to.y-c.y)
                val radius = min(95f,min(distance(before),distance(after))*.47f)
                fun trim(to: PointF): PointF {
                    val ratio = radius / maxOf(1f,distance(to))
                    return PointF(c.x+(to.x-c.x)*ratio,c.y+(to.y-c.y)*ratio)
                }
                // Split the quadratic at t=1/2 so a station on a corner belongs to both legs.
                val entry = trim(before)
                val exit = trim(after)
                val x = (entry.x+2*c.x+exit.x)/4
                val y = (entry.y+2*c.y+exit.y)/4
                if (i>0) {
                    section.lineTo(entry.x,entry.y)
                    section.quadTo((entry.x+c.x)/2,(entry.y+c.y)/2,x,y)
                }
                val id = ids[i]
                if (id != null) {
                    city.x[id] = x
                    city.y[id] = y
                    if (i>0) tracks[key(start,id)] = section
                    start = id
                    section = Path()
                    section.moveTo(x,y)
                }
                section.quadTo((exit.x+c.x)/2,(exit.y+c.y)/2,exit.x,exit.y)
            }
        }
    }
}
