package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop

internal class Entrances(c: Context) {
    data class Gate(val ref: String,val x: Int,val y: Int)
    private val byStation = c.assets.open("entrances.tsv").bufferedReader().useLines { lines ->
        lines.map { it.split('\t') }.groupBy({ it[0] },{ Gate(it[1],it[2].toInt(),it[3].toInt()) })
    }
    fun gates(s: Stop,numbers: String) = byStation[s.key].orEmpty().filter {
        it.ref in numbers.split(", ") && hypot(it.x-s.x*10.0,it.y-s.y*10.0)<1500
    }
    fun nearest(s: Stop,numbers: String,loc: android.location.Location): String {
        val x = (loc.longitude-37.62)*62500
        val y = (55.755-loc.latitude)*111000
        val gate = gates(s,numbers).minByOrNull { hypot(it.x-x,it.y-y) } ?: return ""
        val angle = atan2(gate.x-x,y-gate.y)*180/PI
        val dir = listOf("С","СВ","В","ЮВ","Ю","ЮЗ","З","СЗ")[((angle+360)/45).roundToInt()%8]
        return " · №"+gate.ref+" ≈ "+hypot(gate.x-x,gate.y-y).roundToInt()+" м "+dir
    }
    class Plot(val p: MetroUi.Palette,val s: Stop,val gates: List<Gate>): View(p.c) {
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
        override fun onDraw(c: Canvas) {
            val mid = width/2f
            val half = height/2f
            val gap = p.dp(18)
            val scale = min((mid-gap)/gates.maxOf { abs(it.x-s.x*10) }.coerceAtLeast(50),
                (half-gap)/gates.maxOf { abs(it.y-s.y*10) }.coerceAtLeast(50))
            pen.color = p.selection
            c.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),gap.toFloat(),gap.toFloat(),pen)
            pen.color = s.color
            c.drawCircle(mid,half,p.dp(7).toFloat(),pen)
            pen.color = p.ink
            pen.textSize = p.dp(13).toFloat()
            c.drawText("С ↑",gap.toFloat(),p.dp(20).toFloat(),pen)
            val points = gates.map { PointF(mid+(it.x-s.x*10)*scale,half+(it.y-s.y*10)*scale) }
            val labels = mutableListOf<Pair<PointF,String>>()
            val radius = p.dp(13).toFloat()
            pen.strokeWidth = p.dp(1).toFloat()
            for ((i,point) in points.withIndex()) {
                pen.color = p.accent
                c.drawCircle(point.x,point.y,p.dp(3).toFloat(),pen)
                val loc = (1..5).asSequence().flatMap { ring ->
                    (0..11).asSequence().map { j ->
                        val theta = atan2(point.y-half,point.x-mid)+j*PI/6
                        PointF(point.x+(cos(theta)*radius*ring*1.6).toFloat(),point.y+(sin(theta)*radius*ring*1.6).toFloat())
                    }
                }.firstOrNull { q ->
                    q.x in radius..width-radius && q.y in radius..height-radius &&
                    (q.x>gap*2 || q.y>gap*2) && hypot(q.x-mid,q.y-half)>radius*1.6f &&
                    labels.none { hypot(it.first.x-q.x,it.first.y-q.y)<radius*2.1f } &&
                    points.none { hypot(it.x-q.x,it.y-q.y)<radius*1.3f }
                } ?: continue
                c.drawLine(point.x,point.y,loc.x,loc.y,pen)
                labels.add(loc to gates[i].ref)
            }
            for ((point,ref) in labels) {
                pen.color = p.surface
                c.drawCircle(point.x,point.y,radius,pen)
                pen.color = p.ink
                c.drawText(ref,point.x,point.y+p.dp(4),pen)
            }
        }
    }
}
