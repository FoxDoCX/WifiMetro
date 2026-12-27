package pw.thedrhax.mosmetro.activities.fragments

import android.graphics.*
import android.view.*
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop
import kotlin.math.*

internal class MetroCanvas(private val p: MetroUi.Palette, private val net: MetroNetwork, pack: MapPack,
                           private val select: (Stop) -> Unit) : View(p.c) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val paper = Color.parseColor(if (p.oled) "#000000" else if (p.dark) "#101c29" else "#fafafa")
    val city = MetroBackdrop(p.dark,pack.open(context,"city.bin"),net.stops.size)
    private val rings = mapOf("5" to RectF(-311f,-296f,281f,296f),
        "11" to RectF(-1028f,-540f,672f,1160f), "14" to RectF(-845f,-1044f,825f,626f))
    private val oval = RectF()
    private fun worldX(s: Stop) = if (city.diagram) city.x[s.id] else s.x.toFloat()
    private fun worldY(s: Stop) = if (city.diagram) city.y[s.id] else s.y.toFloat()
    fun overview() {
        cx = -100f
        cy = 0f
        scale = min((width-30*d)/2060f,(height-100*d)/2350f).coerceAtLeast(.025f*d)
        cy -= 30*d/scale
        invalidate()
    }
    var labelScale = context.getSharedPreferences("metro",0).getInt("font",100)/100f
    var transparency = 35
        set(value) {
            field = value.coerceIn(0,100)
            invalidate()
        }

    // Tangents shared by adjoining sections keep curves on station centres.
    private val neighbours = net.stops.associateWith { s ->
        net.legs.filter { !it.transfer && (it.a == s || it.b == s) }
            .map { if (it.a == s) it.b else it.a }
    }
    private fun opposite(a: Stop,b: Stop): Stop {
        val pair = neighbours.getValue(a)
        return if (pair.size == 2 && pair.contains(b)) pair.first { it != b } else a
    }
    private val segment = Path()
    private var cx = 60f
    private var cy = -80f
    private var scale = d * .94f
    private val hubs = setOf("ВДНХ","Киевская","Курская","Павелецкая","Белорусская","ЗИЛ","Сокольники",
        "Нижегородская","Динамо","Кунцевская","Печатники","Владыкино","Лужники","Каширская",
        "Выхино","Сокол","Каховская","Москва-Сити","Тёплый Стан","Новогиреево","Щёлковская","Саларьево")
    private var displayed = emptyList<Stop>()
    private val numbered = mutableSetOf<String>()
    private val boxes = Array(3*net.stops.size+4) { RectF() }
    private val occupied = ArrayList<RectF>(boxes.size)
    private val labels = mutableMapOf<Stop,RectF>()
    private var visibleEdges = Int.MAX_VALUE
    private var reveal: android.animation.ValueAnimator? = null
    var path = emptyList<Stop>()
        set(value) {
            if (field == value) return
            field = value
            reveal?.cancel()
            visibleEdges = Int.MAX_VALUE
            if (value.size > 2 && isAttachedToWindow) {
                reveal = android.animation.ValueAnimator.ofInt(1,value.lastIndex).apply {
                    duration = (value.size*55L).coerceIn(350,1100)
                    addUpdateListener { visibleEdges = it.animatedValue as Int; invalidate() }
                    start()
                }
            }
        }
    override fun onDetachedFromWindow() {
        reveal?.end()
        motion?.cancel()
        super.onDetachedFromWindow()
    }
    private fun x(s: Stop) = width/2f + (worldX(s)-cx)*scale
    private fun y(s: Stop) = height/2f + (worldY(s)-cy)*scale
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
            val s = displayed.minByOrNull { hypot(x(it)-e.x,y(it)-e.y) } ?: return false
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
        motion?.cancel()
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
    private var motion: android.animation.ValueAnimator? = null
    fun animateFit() {
        motion?.cancel()
        val x0 = cx
        val y0 = cy
        val z0 = scale
        fit()
        val x1 = cx
        val y1 = cy
        val z1 = scale
        motion = android.animation.ValueAnimator.ofFloat(0f,1f).apply {
            duration = 300
            addUpdateListener {
                val v = it.animatedFraction
                cx = x0+(x1-x0)*v
                cy = y0+(y1-y0)*v
                scale = z0+(z1-z0)*v
                invalidate()
            }
            start()
        }
    }
    fun fit() {
        val points = path.ifEmpty { net.stops }
        val left = points.minOf { worldX(it) }
        val top = points.minOf { worldY(it) }
        val right = points.maxOf { worldX(it) }
        val bottom = points.maxOf { worldY(it) }
        cx = (right+left)/2f
        cy = (bottom+top)/2f
        scale = min((width-112*d)/max(1f,right-left),(height-130*d)/max(1f,bottom-top)).coerceIn(.025f*d,1.65f*d)
        cy -= 12*d/scale
        if (path.size > 1 && width > 170*d) {
            val edge = max(x(path.first()),x(path.last()))
            cx += max(0f,edge-width+84*d)/scale
        }
        invalidate()
    }
    override fun onSizeChanged(w: Int,h: Int,oldw: Int,oldh: Int) {
        if (path.isNotEmpty() && w > 0 && h > 0) fit()
    }
    private var anchor: Stop? = null
    private var offsetX = 0f
    private var offsetY = 0f
    private var accuracy = 0f
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    fun position(loc: android.location.Location?,center: Boolean): String {
        anchor = null
        invalidate()
        if (loc==null) return ""
        val east = ((loc.longitude-37.62)*6250).toFloat()
        val south = ((55.755-loc.latitude)*11100).toFloat()
        val nearest = net.stops.minByOrNull { hypot(east-it.x,south-it.y) } ?: return ""
        offsetX = east-nearest.x
        offsetY = south-nearest.y
        val distance = hypot(offsetX,offsetY)*10
        if (distance>15000) return "Вы за пределами схемы метро"
        anchor = nearest
        accuracy = loc.accuracy
        if (center) {
            motion?.cancel()
            cx = worldX(nearest)+offsetX
            cy = worldY(nearest)+offsetY
            scale = (min(width,height)*4f/max(accuracy,distance)).coerceIn(.08f*d,1.25f*d)
        }
        return "Ближайшая станция · "+nearest.name+" ≈ "+distance.roundToInt()+" м · точность ±"+
            accuracy.roundToInt()+" м"+if (city.diagram) " · на схеме приблизительно" else ""
    }
    override fun onDraw(canvas: Canvas) {
        drawNetwork(canvas)
        val s = anchor ?: return
        val px = x(s)+offsetX*scale
        val py = y(s)+offsetY*scale
        dot.color = 0x302C87FF
        canvas.drawCircle(px,py,(accuracy*scale/10).coerceIn(16*d,120*d),dot)
        dot.color = Color.WHITE
        canvas.drawCircle(px,py,9*d,dot)
        dot.color = 0xff1269dc.toInt()
        canvas.drawCircle(px,py,6*d,dot)
    }
    private fun drawNetwork(canvas: Canvas) {
        canvas.drawColor(paper)
        city.draw(canvas,width/2f-cx*scale,height/2f-cy*scale,scale,d,100-transparency)
        val compact = scale < .21f*d
        val unit = (scale*3).coerceIn(.37f*d,d)
        val fade = if (path.size < 2) 245 else 147
        paint.style = Paint.Style.STROKE
        fun stroke(a: Stop,b: Stop,selected: Boolean) {
            val transfer = a.line != b.line
            if (compact && transfer && !selected) return
            val thickness = when {
                compact && selected -> 4*d
                compact && a.line in rings -> 3.2f*d
                compact -> if (a.line.startsWith("D")) 1.2f*d else 1.9f*d
                transfer -> if (selected) 4*d else 2*unit
                selected -> 7*d
                a.line.startsWith("D") -> 3*unit
                else -> 4.5f*unit
            }
            val ax = x(a)
            val ay = y(a)
            val bx = x(b)
            val by = y(b)
            if (max(ax,bx) < -100*d || min(ax,bx) > width+100*d ||
                max(ay,by) < -100*d || min(ay,by) > height+100*d) return
            segment.rewind()
            segment.moveTo(ax,ay)
            val ring = if (city.diagram && !transfer) rings[a.line] else null
            if (ring != null) {
                oval.set(ring)
                oval.left = width/2f+(ring.left-cx)*scale
                oval.right = width/2f+(ring.right-cx)*scale
                oval.top = height/2f+(ring.top-cy)*scale
                oval.bottom = height/2f+(ring.bottom-cy)*scale
                fun angle(x: Float,y: Float) = Math.toDegrees(atan2(y-oval.centerY(),x-oval.centerX()).toDouble()).toFloat()
                val start = angle(ax,ay)
                segment.arcTo(oval,start,(angle(bx,by)-start+540f)%360f-180f,true)
            } else if (transfer) segment.lineTo(bx,by) else {
                val prev = opposite(a,b)
                val next = opposite(b,a)
                segment.cubicTo(ax+(bx-x(prev))*.14f,ay+(by-y(prev))*.14f,
                    bx+(ax-x(next))*.14f,by+(ay-y(next))*.14f,bx,by)
            }
            paint.color = if (selected && p.dark) Color.WHITE else paper
            paint.strokeWidth = thickness + (if (selected) 3*d else 2*unit)
            canvas.drawPath(segment,paint)
            paint.color = if (transfer) p.muted else color(a)
            paint.alpha = if (selected) 255 else fade
            paint.strokeWidth = thickness
            canvas.drawPath(segment,paint)
        }
        net.legs.forEach { stroke(it.a,it.b,false) }
        for (i in 1..min(path.lastIndex,visibleEdges)) stroke(path[i-1],path[i],true)
        paint.style = Paint.Style.FILL
        labels.clear()
        occupied.clear()
        occupied.add(boxes[0].apply { set(0f,0f,width.toFloat(),68*d) })
        occupied.add(boxes[1].apply { set(width-68*d,height/2f-86*d,width.toFloat(),height/2f+86*d) })
        if (compact && path.isEmpty()) {
            for ((line,bounds) in rings) {
                val s = net.stops.first { it.line == line }
                val px = width/2f+(bounds.centerX()-cx)*scale
                val py = height/2f+(bounds.top-cy)*scale
                if (!city.diagram) continue
                occupied.add(boxes[occupied.size].apply { set(px-12*d,py-12*d,px+12*d,py+12*d) })
                paint.color = color(s)
                canvas.drawCircle(px,py,11*d,paint)
                paint.textAlign = Paint.Align.CENTER
                paint.textSize = 11*d
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.color = if (line == "11") Color.BLACK else Color.WHITE
                canvas.drawText(line,px,py+4*d,paint)
            }
        }
        val visible = net.stops.filter {
            (!compact || it.name in hubs || it in path) &&
                x(it) in 0f..width.toFloat() && y(it) in 0f..height.toFloat()
        }
        displayed = visible
        if (transparency < 100 && scale > .70f*d) {
            val ox = width/2f-cx*scale
            val oy = height/2f-cy*scale
            occupied.add(boxes[2].apply {
                set(ox-5*scale-23*d,oy+30*scale-12*d,ox-5*scale+23*d,oy+30*scale+4*d)
            })
            occupied.add(boxes[3].apply {
                set(ox-21*scale-39*d,oy+78*scale-16*d,ox-21*scale+39*d,oy+78*scale+16*d)
            })
        }
        for (s in visible) {
            val end = s == path.firstOrNull() || s == path.lastOrNull()
            val r = if (end) 15*d else if (compact) 3.5f*d else 5*unit
            if (end) {
                paint.color = Color.WHITE
                canvas.drawCircle(x(s),y(s),r+2*d,paint)
            }
            paint.color = color(s)
            paint.alpha = if (s in path) 255 else fade
            canvas.drawCircle(x(s),y(s),r,paint)
            paint.color = paper
            if (end) {
                paint.color = if (androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE,color(s)) >= 3) Color.WHITE else Color.BLACK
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
            paint.textSize = (if (end) 15 else if (s in path) 14 else if (compact) 11 else 12)*d*labelScale
            val w = paint.measureText(s.name)
            val gap = if (end) 18*d else 8*d
            for (side in 0..3) {
                val left = when(side) { 0 -> x(s)+gap; 1 -> x(s)-gap-w; else -> (x(s)-w/2).coerceIn(3*d,max(3*d,width-w-3*d)) }
                val top = when(side) { 2 -> y(s)+gap; 3 -> y(s)-gap-18*d; else -> y(s)-9*d }
                val rect = boxes[occupied.size]
                rect.set(left-2*d,top,left+w+2*d,top+18*d)
                if (rect.left < 0 || rect.right > width || rect.bottom > height || occupied.any { RectF.intersects(rect,it) }) continue
                paint.color = paper
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4*d
                canvas.drawText(s.name,left,top+13*d,paint)
                paint.style = Paint.Style.FILL
                paint.color = if (s in path || compact) p.ink else p.muted
                canvas.drawText(s.name,left,top+13*d,paint)
                labels[s] = rect
                occupied.add(rect)
                break
            }
        }
        // One line number per visible line where a long segment leaves enough space.
        if (scale < .55f*d) return
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 10*d
        numbered.clear()
        for (leg in net.legs) {
            val a = leg.a
            val b = leg.b
            if (city.diagram && a.line in rings || leg.transfer || a.line in numbered || a in path || b in path) continue
            val mx = (x(a)+x(b))/2
            val my = (y(a)+y(b))/2
            if (mx !in 14*d..width-14*d || my !in 14*d..height-14*d ||
                hypot(x(a)-x(b),y(a)-y(b)) < 52*d) continue
            val prev = opposite(a,b)
            val next = opposite(b,a)
            val px = mx + .0525f*(x(b)-x(prev)+x(a)-x(next))
            val py = my + .0525f*(y(b)-y(prev)+y(a)-y(next))
            val rect = boxes[occupied.size]
            rect.set(px-13*d,py-13*d,px+13*d,py+13*d)
            if (occupied.any { RectF.intersects(it,rect) }) continue
            occupied.add(rect)
            numbered.add(a.line)
            paint.color = paper
            canvas.drawCircle(px,py,11*d,paint)
            paint.color = color(a)
            canvas.drawCircle(px,py,10*d,paint)
            paint.color = if (androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE,color(a)) >= 4.5) Color.WHITE else Color.BLACK
            canvas.drawText(a.line,px,py+3.5f*d,paint)
        }
    }
}
