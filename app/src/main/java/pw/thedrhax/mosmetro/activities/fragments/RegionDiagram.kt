package pw.thedrhax.mosmetro.activities.fragments

import android.graphics.*
import android.view.*
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop
import kotlin.math.*

internal class RegionDiagram(private val p: MetroUi.Palette, private val net: MetroNetwork, cityId: String,
                             private val choose: (Stop) -> Unit): View(p.c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val transfers = net.legs.filter { it.transfer }.flatMap { listOf(it.a,it.b) }.toSet()
    private val edges = net.legs.sortedBy { it.transfer }
    private val points = Array(net.stops.size) { RectF() }
    private val boxes = Array(net.stops.size) { RectF() }
    private val occupied = ArrayList<RectF>(net.stops.size*2)
    private val captions = net.stops.map { it.name.replace("Технологический институт","Техн. институт")
        .replace("Площадь ","Пл. ").replace("Проспект ","Пр. ").replace(" проспект"," пр.") }
    private var stops = net.stops.toList()
    private var unit = 1f
    private var base = 1f
    private var left = 0f
    private var top = 0f
    private var selected = emptyList<Stop>()
    private var activeEdges = emptySet<Pair<Stop,Stop>>()
    // Real coordinates from https://api.hh.ru/metro. Diagram units are not GPS coordinates.
    private val coordinates = context.assets.open("region-coordinates.tsv").bufferedReader().useLines { rows ->
        rows.filter { it.startsWith(cityId+"\t") }.associate {
            val (_,key,lat,lon)=it.split('\t')
            key to (lat.toDouble() to lon.toDouble())
        }
    }
    private var nearest: Stop? = null
    fun position(loc:android.location.Location?,center:Boolean):String {
        nearest=null
        invalidate()
        if(loc==null) return ""
        val result=FloatArray(1)
        var distance=Float.MAX_VALUE
        for(s in net.stops) {
            val point=coordinates[s.key] ?: continue
            android.location.Location.distanceBetween(loc.latitude,loc.longitude,point.first,point.second,result)
            if(result[0]<distance) { distance=result[0]; nearest=s }
        }
        if(distance>15000) {
            nearest=null
            return "Вы за пределами выбранного города. Проверьте город на схеме"
        }
        val stop=nearest ?: return ""
        if(center) {
            unit=max(unit,32*d)
            left=width*.5f-stop.x*unit
            top=height*.5f-stop.y*unit*stretch
        }
        return "Ближайшая станция · "+stop.name+" ≈ "+distance.roundToInt()+" м · точность ±"+loc.accuracy.roundToInt()+" м"
    }
    private val labels = mutableMapOf<Stop,RectF>()
    private fun x(s: Stop) = left+s.x*unit
    private var stretch = 1f
    private fun y(s: Stop) = top+s.y*unit*stretch
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        if(nearest!=null && oldw>0 && oldh>0) {
            left+=(w-oldw)/2f
            top+=(h-oldh)/2f
        } else fit(selected)
    }
    fun fit(path: List<Stop>) {
        selected = path
        activeEdges=path.zipWithNext().flatMap { (a,b) -> listOf(a to b,b to a) }.toSet()
        this.stops=net.stops.sortedByDescending { when(it) {
            selected.firstOrNull(),selected.lastOrNull() -> 3
            in selected -> 2
            in transfers -> 1
            else -> 0
        } }
        val stops = if (path.size<2) net.stops else path
        val xs = stops.map { it.x }
        val ys = stops.map { it.y }
        val span = { values:List<Int> -> max(1,values.max()-values.min()) }
        val natural = width*.73f/span(xs)
        val vertical = height*.86f/span(ys)
        if(stops === net.stops) stretch=(vertical/natural.coerceAtLeast(1f)).coerceIn(1f,1.48f)
        val scale = min(natural,vertical/stretch)
        if (stops === net.stops) base = max(1f,scale)
        unit = scale.coerceIn(base, max(base,52*d))
        val center = path.singleOrNull()
        if (center!=null) unit=max(unit,28*d)
        left = width*.5f-unit*(center?.x?.toFloat() ?: (xs.min()+xs.max())*.5f)
        top = height*.5f-unit*stretch*(center?.y?.toFloat() ?: (ys.min()+ys.max())*.5f)
        invalidate()
    }
    private val zoom = ScaleGestureDetector(context,object: ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(g:ScaleGestureDetector):Boolean {
            val next = (unit*g.scaleFactor).coerceIn(base*.8f,max(base,88*d))
            left = g.focusX+(left-g.focusX)*next/unit
            top = g.focusY+(top-g.focusY)*next/unit
            unit=next
            invalidate()
            return true
        }
    })
    private val gestures = GestureDetector(context,object: GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent)=true
        override fun onScroll(e:MotionEvent?,end:MotionEvent,dx:Float,dy:Float):Boolean {
            if (!zoom.isInProgress) { left-=dx; top-=dy; invalidate() }
            return true
        }
        override fun onSingleTapConfirmed(e:MotionEvent):Boolean {
            val hit = labels.entries.find { it.value.contains(e.x,e.y) }?.key
            fun distance(s:Stop)=hypot(x(s)-e.x,y(s)-e.y)
            val s = hit ?: net.stops.minByOrNull(::distance)?.takeIf { distance(it)<22*d }
            if (s!=null) { performClick(); choose(s) }
            return true
        }
    })
    override fun performClick():Boolean { super.performClick(); return true }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        zoom.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
    override fun onDraw(canvas:Canvas) {
        val bg = if (p.dark) 0xff101c29.toInt() else 0xfff4f7fa.toInt()
        canvas.drawColor(bg)
        val radius = (unit*.25f).coerceIn(3*d,6*d)
        fun alpha(s:Stop) = if (selected.size<2 || s in selected) 255 else 60
        paint.strokeCap=Paint.Cap.ROUND
        for (edge in edges) {
            val a=edge.a
            val b=edge.b
            paint.color=if(edge.transfer) p.ink else a.color
            paint.alpha=if(selected.size<2 || (a to b) in activeEdges) 255 else 60
            paint.strokeWidth=radius*if(edge.transfer) 2f else 1.35f
            canvas.drawLine(x(a),y(a),x(b),y(b),paint)
        }
        occupied.clear()
        for(s in stops) {
            val end=s==selected.firstOrNull() || s==selected.lastOrNull()
            val r=radius*if(end) 1.6f else 1f
            paint.color=s.color
            paint.alpha=alpha(s)
            canvas.drawCircle(x(s),y(s),r,paint)
            paint.color=if(end) p.ink else bg
            canvas.drawCircle(x(s),y(s),r*.55f,paint)
            points[s.id].set(x(s)-r,y(s)-r,x(s)+r,y(s)+r)
            occupied.add(points[s.id])
        }
        nearest?.let { s ->
            paint.color=Color.WHITE
            canvas.drawCircle(x(s),y(s),10*d,paint)
            paint.color=0xff186bd8.toInt()
            canvas.drawCircle(x(s),y(s),7*d,paint)
        }
        labels.clear()
        paint.textSize=(unit*.78f).coerceIn(11*d,15*d)
        for(s in if(nearest==null) stops else stops.sortedBy { it!=nearest }) {
            if(x(s) !in 0f..width.toFloat() || y(s) !in 0f..height.toFloat()) continue
            paint.isFakeBoldText=s in selected || s in transfers
            val caption=if(unit>=24*d || s==nearest) s.name else captions[s.id]
            val w=paint.measureText(caption)+4*d
            val h=paint.textSize*.66f
            val gap=if(s==nearest) 13*d else radius*1.7f
            for(dy in listOf(0f,-2*h,2*h,-3*h,3*h)) {
                for(l in listOf(x(s)+gap,x(s)-gap-w,(x(s)-w/2).coerceIn(0f,max(0f,width-w)))) {
                    val t=y(s)+dy
                    val box=boxes[s.id]
                    box.set(l,t-h,l+w,t+h)
                    if(l<0 || box.right>width || box.top<0 || box.bottom>height ||
                        occupied.any { RectF.intersects(box,it) }) continue
                    occupied.add(box)
                    labels[s]=box
                    paint.color=bg
                    paint.style=Paint.Style.STROKE
                    paint.strokeWidth=3*d
                    canvas.drawText(caption,l+2*d,t+h*.54f,paint)
                    paint.style=Paint.Style.FILL
                    paint.color=if(alpha(s)<255 && s!=nearest) p.muted else p.ink
                    canvas.drawText(caption,l+2*d,t+h*.54f,paint)
                    break
                }
                if(s in labels) break
            }
        }
    }
}
