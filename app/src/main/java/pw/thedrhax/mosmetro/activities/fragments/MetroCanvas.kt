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
    private val diagram = MetroDiagram(net,city,context.assets.open("diagram.txt").bufferedReader().use { it.readLines() })
    private val transform = Matrix()
    private val measure = PathMeasure()
    private val midpoint = FloatArray(2)
    private val rings = mapOf("5" to RectF(-311f,-296f,281f,296f),
        "11" to RectF(-1028f,-540f,672f,1160f), "14" to RectF(-845f,-1044f,825f,626f))
    private val oval = RectF()
    // Redundant links in a multi-line interchange form a mesh. Keep the shortest
    // connected set for the background only. A selected route always uses its real legs.
    private val transfers = net.legs.filter { it.transfer }
    private val interchanges = transfers.flatMap { listOf(it.a,it.b) }.toSet()
    private val corridors = Path()
    private val footpaths = Path()
    private val orderedTransfers = transfers.sortedBy {
        hypot(city.x[it.a.id]-city.x[it.b.id],city.y[it.a.id]-city.y[it.b.id])
    }
    private val group = IntArray(net.stops.size)
    private fun root(id: Int): Int {
        var index = id
        while (index != group[index]) index = group[index]
        return index
    }
    private fun worldX(s: Stop) = if (city.diagram) city.x[s.id] else s.x.toFloat()
    private fun worldY(s: Stop) = if (city.diagram) city.y[s.id] else s.y.toFloat()
    fun overview() {
        cx = -100f
        cy = 0f
        scale = min((width-30*d)/2060f,(height-100*d)/2350f).coerceAtLeast(.025f*d)
        cy -= 43*d/scale
        invalidate()
    }
    private val layers = context.getSharedPreferences("metro",0)
    private fun shown(s: Stop) = s in path || when {
        s.line.startsWith("D") -> !layers.getBoolean("hideD",false)
        s.line=="14" -> !layers.getBoolean("hideRing",false)
        else -> true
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
    private val walk = DashPathEffect(floatArrayOf(3*d,3*d),0f)
    private val segment = Path()
    private val itinerary = Path()
    private val footprint = Path()
    private val routeArea = Region()
    private val viewport = Region()
    private val probe = Region()
    private val clearance = Paint().apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 10*d
    }
    private fun crossesRoute(rect: RectF): Boolean {
        if (routeArea.isEmpty) return false
        probe.set(rect.left.toInt(),rect.top.toInt(),ceil(rect.right).toInt(),ceil(rect.bottom).toInt())
        return probe.op(routeArea,Region.Op.INTERSECT)
    }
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
        override fun onDoubleTap(e: MotionEvent): Boolean {
            zoom(1.8f,e.x,e.y)
            return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            val s = displayed.minByOrNull { hypot(x(it)-e.x,y(it)-e.y) } ?: return false
            val distance = hypot(x(s)-e.x,y(s)-e.y)
            val label = labels.entries.firstOrNull { it.value.contains(e.x,e.y) }?.key
            if (label != null) select(label)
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
        val margin = if (path.isEmpty()) 44 else 112
        scale = min((width-margin*d)/max(1f,right-left),(height-182*d)/max(1f,bottom-top)).coerceIn(.025f*d,1.65f*d)
        // Give edge interchanges room for two names without moving the end pins off screen.
        if (path.size > 2) {
            val interchange = path.zipWithNext().firstOrNull { (a,b) -> a.line != b.line }
            if (interchange != null) {
                val edge = x(interchange.first)
                cx -= (width/2f-edge).coerceIn(-30*d,30*d)/scale
            }
        }
        cy -= 46*d/scale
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
        val distant = scale < .095f*d
        fun showStop(s: Stop) = shown(s) && when {
            !compact || s in path -> true
            distant -> neighbours.getValue(s).size == 1
            else -> s.name in hubs || neighbours.getValue(s).size == 1 ||
                (s in interchanges && max(abs(worldX(s)),abs(worldY(s))) > 1040)
        }
        val unit = (scale*3).coerceIn(.37f*d,d)
        val fade = if (path.size < 2) 245 else if (p.dark) 92 else 78
        paint.style = Paint.Style.STROKE
        transform.setScale(scale,scale)
        transform.postTranslate(width/2f-cx*scale,height/2f-cy*scale)
        itinerary.rewind()
        corridors.rewind()
        footpaths.rewind()
        fun stroke(a: Stop,b: Stop,selected: Boolean) {
            if (!selected && (!shown(a) || !shown(b))) return
            val transfer = a.line != b.line
            if (transfer && !selected && (!showStop(a) || !showStop(b))) return
            val thickness = when {
                compact && selected -> 4*d
                distant -> if (a.line.startsWith("D")) 1.35f*d else 2*d
                compact && a.line in rings -> 4.4f*d
                compact -> if (a.line.startsWith("D")) 1.5f*d else 3.2f*d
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
            val track = if (city.diagram && !transfer) diagram.track(a.id,b.id) else null
            if (track != null) {
                track.transform(transform,segment)
            } else if (ring != null) {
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
            if (transfer && !selected) {
                val span = hypot(bx-ax,by-ay)
                if (span < 2*d) return
                val link = if (span < (if (compact) 19 else 36)*d) corridors else footpaths
                link.addPath(segment)
                return
            }
            if (selected) itinerary.addPath(segment)
            paint.color = if (transfer && selected) p.ink else paper
            paint.strokeWidth = if (transfer && selected) 17*d else thickness + (if (selected) 3*d else 2*unit)
            if (!compact || selected) canvas.drawPath(segment,paint)
            paint.color = if (transfer && selected) Color.WHITE else if (transfer) p.muted else color(a)
            paint.alpha = if (selected) 255 else if (compact && a.line.startsWith("D")) fade*2/3 else fade
            paint.strokeWidth = if (transfer && selected) 14*d else thickness
            canvas.drawPath(segment,paint)
            if (!transfer && a.line == "14") {
                paint.color = paper
                paint.strokeWidth = thickness * .38f
                canvas.drawPath(segment,paint)
            }
        }
        for (leg in net.legs) if (!leg.transfer) stroke(leg.a,leg.b,false)
        if (city.diagram) {
            for (i in group.indices) group[i] = i
            for ((a,b) in orderedTransfers) {
                if (!showStop(a) || !showStop(b)) continue
                val first = root(a.id)
                val second = root(b.id)
                if (first == second) continue
                group[first] = second
                stroke(a,b,false)
            }
        } else for (leg in transfers) stroke(leg.a,leg.b,false)
        // Outline the whole junction before filling it so links join without internal seams.
        paint.color = p.muted
        paint.alpha = if (path.isEmpty()) 210 else 65
        paint.strokeWidth = 1.8f*unit
        paint.pathEffect = walk
        canvas.drawPath(footpaths,paint)
        paint.pathEffect = null
        paint.color = p.ink
        paint.alpha = if (path.isEmpty()) 210 else 65
        paint.strokeWidth = if (compact) 9*d else 13*unit
        canvas.drawPath(corridors,paint)
        paint.color = paper
        paint.strokeWidth = if (compact) 6*d else 9*unit
        canvas.drawPath(corridors,paint)
        for (transfer in listOf(false,true)) {
            for (i in 1..min(path.lastIndex,visibleEdges)) {
                if ((path[i-1].line != path[i].line) == transfer) stroke(path[i-1],path[i],true)
            }
        }
        viewport.set(0,0,width,height)
        clearance.getFillPath(itinerary,footprint)
        routeArea.setPath(footprint,viewport)
        paint.style = Paint.Style.FILL
        labels.clear()
        occupied.clear()
        occupied.add(boxes[0].apply { set(0f,0f,width.toFloat(),110*d) })
        occupied.add(boxes[1].apply { set(0f,height-20*d,175*d,height.toFloat()) })
        if (compact && !distant && path.isEmpty()) {
            for ((line,bounds) in rings) {
                if (line=="14" && layers.getBoolean("hideRing",false)) continue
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
            showStop(it) &&
                x(it) in 0f..width.toFloat() && y(it) in 0f..height.toFloat()
        }
        displayed = visible
        if (!city.diagram && transparency < 100 && scale > .70f*d) {
            val ox = width/2f-cx*scale
            val oy = height/2f-cy*scale
            occupied.add(boxes[2].apply {
                set(ox-5*scale-23*d,oy+30*scale-12*d,ox-5*scale+23*d,oy+30*scale+4*d)
            })
            occupied.add(boxes[3].apply {
                set(ox-21*scale-39*d,oy+78*scale-16*d,ox-21*scale+39*d,oy+78*scale+16*d)
            })
        }
        fun diameterBadge(s: Stop) = distant && path.isEmpty() && s.line.startsWith("D")
        val reserved = occupied.toMutableList()
        for (s in visible.sortedBy { it in path }) {
            val end = s == path.firstOrNull() || s == path.lastOrNull()
            val badge = diameterBadge(s)
            val r = when {
                end -> 15*d
                badge -> 11*d
                s in path -> 6*d
                compact -> 4*d
                s in interchanges -> 5.6f*unit
                else -> 4.4f*unit
            }
            if (end || badge) {
                paint.color = Color.WHITE
                canvas.drawCircle(x(s),y(s),r+2*d,paint)
            }
            paint.color = color(s)
            paint.alpha = if (s in path) 255 else fade
            canvas.drawCircle(x(s),y(s),r,paint)
            paint.color = if (s in path) Color.WHITE else paper
            if (end || badge) {
                paint.color = if (androidx.core.graphics.ColorUtils.calculateContrast(Color.WHITE,color(s)) >= 4.5) Color.WHITE else Color.BLACK
                paint.typeface = Typeface.DEFAULT_BOLD
                paint.textSize = if (badge) 10*d else 15*d
                paint.textAlign = Paint.Align.CENTER
                val title = if (badge) s.line else if (s == path.first()) "А" else "Б"
                canvas.drawText(title,x(s),y(s)-(paint.ascent()+paint.descent())/2,paint)
            } else canvas.drawCircle(x(s),y(s),if (s in path) 3.5f*d else if (compact) 2*d else 3*unit,paint)
            occupied.add(boxes[occupied.size].apply { set(x(s)-r,y(s)-r,x(s)+r,y(s)+r) })
            if (s in path) reserved.add(occupied.last())
        }
        paint.textAlign = Paint.Align.LEFT
        val changes = path.zipWithNext().filter { (a,b) -> a.line != b.line }.flatMap { listOf(it.first,it.second) }
        for (s in visible.sortedBy { when (it) {
            path.firstOrNull(),path.lastOrNull() -> 0
            in changes -> 1+changes.indexOf(it)
            in path -> changes.size+1
            in interchanges -> changes.size+2
            else -> changes.size+3
        } }) {
            if (distant && s !in path && (!s.line.startsWith("D") || path.isNotEmpty())) continue
            if (layers.getBoolean("hideText",false) && s !in path) continue
            if (labels.keys.any { it.name == s.name && hypot(x(it)-x(s),y(it)-y(s)) < 85*d }) continue
            val end = s == path.firstOrNull() || s == path.lastOrNull()
            paint.typeface = if (s in path) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            paint.textSize = (if (end) 16f else if (s in path) 14f else (10f+scale/d*4).coerceIn(11f,14f))*d*labelScale
            val w = paint.measureText(s.name)
            val h = paint.fontSpacing+2*d
            val gap = if (end) 20*d else if (s in changes || diameterBadge(s)) 15*d else 9*d
            val avoid = if (s in path) reserved else occupied
            // Only route labels may fall back to crossing the stroke in tight spaces.
            val attempts = if (s in path) 14 else 8
            for (candidate in 0 until (if (s in path) attempts+8 else attempts)) {
                val side = when {
                    diameterBadge(s) -> candidate xor 2
                    candidate < attempts -> candidate
                    else -> candidate-attempts
                }
                val left = when(side) {
                    8,9 -> (x(s)-w).coerceIn(3*d,max(3*d,width-w-3*d))
                    10,12 -> x(s)+22*d
                    11,13 -> x(s)-22*d-w
                    0,4,6 -> x(s)+gap
                    1,5,7 -> x(s)-gap-w
                    else -> (x(s)-w/2).coerceIn(3*d,max(3*d,width-w-3*d))
                }
                val top = when(side) {
                    8 -> y(s)+gap
                    9 -> y(s)-gap-h
                    10,11 -> y(s)+gap+10*d
                    12,13 -> y(s)-gap-10*d-h
                    2,4,5 -> y(s)+gap
                    3,6,7 -> y(s)-gap-h
                    else -> y(s)-h/2
                }
                val rect = boxes[occupied.size]
                rect.set(left-2*d,top,left+w+2*d,top+h)
                if (rect.left < 0 || rect.top < 0 || rect.right > width || rect.bottom > height || avoid.any { RectF.intersects(rect,it) }) continue
                if (candidate < attempts && crossesRoute(rect)) continue
                if (s in path) reserved.add(rect)
                paint.color = paper
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4*d
                canvas.drawText(s.name,left,top+d-paint.ascent(),paint)
                paint.style = Paint.Style.FILL
                paint.color = if (s in path || compact) p.ink else p.muted
                canvas.drawText(s.name,left,top+d-paint.ascent(),paint)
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
            if (!shown(a) || city.diagram && a.line in rings || leg.transfer || a.line in numbered || a in path || b in path) continue
            val mx = (x(a)+x(b))/2
            val my = (y(a)+y(b))/2
            if (mx !in 14*d..width-14*d || my !in 14*d..height-14*d ||
                hypot(x(a)-x(b),y(a)-y(b)) < 52*d) continue
            val prev = opposite(a,b)
            val next = opposite(b,a)
            val track = if (city.diagram) diagram.track(a.id,b.id) else null
            if (track != null) {
                measure.setPath(track,false)
                if (!measure.getPosTan(measure.length/2,midpoint,null)) continue
                transform.mapPoints(midpoint)
            }
            val px = if (track != null) midpoint[0] else mx + .0525f*(x(b)-x(prev)+x(a)-x(next))
            val py = if (track != null) midpoint[1] else my + .0525f*(y(b)-y(prev)+y(a)-y(next))
            val rect = boxes[occupied.size]
            rect.set(px-13*d,py-13*d,px+13*d,py+13*d)
            if (occupied.any { RectF.intersects(it,rect) } || crossesRoute(rect)) continue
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
