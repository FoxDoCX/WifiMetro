package pw.thedrhax.mosmetro.activities.fragments

import android.graphics.*
import android.view.*
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop
import kotlin.math.*

internal class MetroCanvas(private val p: MetroUi.Palette, private val net: MetroNetwork,
                           private val select: (Stop) -> Unit) : View(p.c) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val paper = Color.parseColor(if (p.dark) "#101c29" else "#f4f7fa")
    private var cx = 60f
    private var cy = -80f
    private var scale = d * .94f
    private val boxes = Array(2*net.stops.size+2) { RectF() }
    private val occupied = ArrayList<RectF>(boxes.size)
    private val labels = mutableMapOf<Stop,RectF>()
    var path = emptyList<Stop>()
    private fun x(s: Stop) = width/2f + (s.x-cx)*scale
    private fun y(s: Stop) = height/2f + (s.y-cy)*scale
    private fun color(s: Stop) = if (!p.dark) s.color else s.color or 0x303030
    private val pinch = ScaleGestureDetector(context,object: ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(g: ScaleGestureDetector): Boolean {
            zoom(g.scaleFactor,g.focusX,g.focusY)
            return true
        }
    })
    private val gestures = GestureDetector(context,object: GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?,e2: MotionEvent,dx: Float,dy: Float): Boolean {
            if (!pinch.isInProgress) {
                cx += dx/scale
                cy += dy/scale
                constrain()
            }
            return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val s = net.stops.minByOrNull { hypot(x(it)-e.x,y(it)-e.y) } ?: return false
            val distance = hypot(x(s)-e.x,y(s)-e.y)
            val label = labels.entries.firstOrNull { it.value.contains(e.x,e.y) }?.key
            if (distance < 10*d) select(s) else if (label != null) select(label)
            else if (distance < 22*d) select(s)
            performClick()
            return true
        }
    })
    override fun performClick(): Boolean { super.performClick(); return true }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
    private fun constrain() {
        cx = cx.coerceIn(-4500f,4200f)
        cy = cy.coerceIn(-3600f,4000f)
        invalidate()
    }
    fun zoom(factor: Float, fx: Float = width/2f, fy: Float = height/2f) {
        val old = scale
        scale = (scale*factor).coerceIn(.025f*d,5f*d)
        cx += (fx-width/2f)*(1/old-1/scale)
        cy += (fy-height/2f)*(1/old-1/scale)
        constrain()
    }
    fun fit() {
        val points = path.ifEmpty { net.stops }
        val left = points.minOf { it.x }
        val top = points.minOf { it.y }
        val right = points.maxOf { it.x }
        val bottom = points.maxOf { it.y }
        cx = (right+left)/2f
        cy = (bottom+top)/2f
        scale = min((width-112*d)/max(1,right-left),(height-130*d)/max(1,bottom-top)).coerceIn(.025f*d,1.65f*d)
        cy -= 20*d/scale
        invalidate()
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        if (path.isNotEmpty() && w > 0 && h > 0) fit()
    }
    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(paper)
        val unit = (scale*3).coerceIn(.26f*d,d)
        val fade = if (path.size < 2) 245 else 103
        fun stroke(a: Stop,b: Stop,selected: Boolean) {
            paint.color = if (a.line == b.line) color(a) else p.muted
            paint.alpha = if (selected) 255 else fade
            paint.strokeWidth = when {
                selected -> 6*d
                a.line != b.line -> 2*unit
                a.line.startsWith("D") -> 3*unit
                else -> 4*unit
            }
            canvas.drawLine(x(a),y(a),x(b),y(b),paint)
        }
        net.legs.forEach { stroke(it.a,it.b,false) }
        path.zipWithNext { a,b -> stroke(a,b,true) }
        val visible = net.stops.filter { x(it) in 0f..width.toFloat() && y(it) in 0f..height.toFloat() }
        labels.clear()
        occupied.clear()
        occupied.add(boxes[0].apply { set(0f,0f,width.toFloat(),68*d) })
        occupied.add(boxes[1].apply { set(width-68*d,height/2f-86*d,width.toFloat(),height/2f+86*d) })
        for (s in visible) {
            val end = s == path.firstOrNull() || s == path.lastOrNull()
            val r = if (end) 15*d else 5*unit
            paint.color = color(s)
            paint.alpha = if (s in path) 255 else fade
            canvas.drawCircle(x(s),y(s),r,paint)
            paint.color = paper
            if (end) {
                paint.color = Color.WHITE
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = 15*d
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(if (s == path.first()) "А" else "Б",x(s),y(s)+5*d,paint)
            } else canvas.drawCircle(x(s),y(s),3*unit,paint)
            occupied.add(boxes[occupied.size].apply { set(x(s)-r,y(s)-r,x(s)+r,y(s)+r) })
        }
        paint.textAlign = Paint.Align.LEFT
        for (s in visible.sortedBy { if (it == path.firstOrNull() || it == path.lastOrNull()) 0 else if (it in path) 1 else 2 }) {
            if (labels.keys.any { it.name == s.name && hypot(x(it)-x(s),y(it)-y(s)) < 85*d }) continue
            val end = s == path.firstOrNull() || s == path.lastOrNull()
            paint.typeface = if (s in path) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = (if (end) 14 else 12)*d
            val w = paint.measureText(s.name)
            val gap = if (end) 18*d else 8*d
            for (side in 0..3) {
                val left = when(side) { 0 -> x(s)+gap; 1 -> x(s)-gap-w; else -> x(s)-w/2 }
                val top = when(side) { 2 -> y(s)+gap; 3 -> y(s)-gap-18*d; else -> y(s)-9*d }
                val rect = boxes[occupied.size]
                rect.set(left-2*d,top,left+w+2*d,top+18*d)
                if (rect.left < 0 || rect.right > width || rect.bottom > height || occupied.any { RectF.intersects(rect,it) }) continue
                paint.color = paper
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3*d
                canvas.drawText(s.name,left,top+13*d,paint)
                paint.style = Paint.Style.FILL
                paint.color = if (s in path) p.ink else p.muted
                canvas.drawText(s.name,left,top+13*d,paint)
                labels[s] = rect
                occupied.add(rect)
                break
            }
        }
    }
}
