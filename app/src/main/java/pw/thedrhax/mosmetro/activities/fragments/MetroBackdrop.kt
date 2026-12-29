package pw.thedrhax.mosmetro.activities.fragments

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.graphics.PathParser

/** Generalised landmarks in metro.tsv coordinates (10 m units, north up). */
internal class MetroBackdrop(private val dark: Boolean, input: java.io.InputStream, count: Int) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("serif", Typeface.ITALIC)
    }
    private fun shape(data: String) = requireNotNull(PathParser.createPathFromPathData(data))
    val x = FloatArray(count)
    val y = FloatArray(count)
    val exits = Array(count) { "" }
    var diagram = true
    private val layers = Array(2) { "PRHMW".associateWith { Path() } }

    init {
        java.io.DataInputStream(input.buffered()).use { data ->
            repeat(count) {
                x[it] = data.readFloat()
                y[it] = data.readFloat()
                exits[it] = data.readUTF()
            }
            while (true) {
                val kind = data.readUnsignedByte().toChar()
                if (kind == '!') break
                val geo = layers[0].getValue(kind)
                val scheme = layers[1].getValue(kind)
                repeat(data.readUnsignedShort()) { index ->
                    if (index == 0) {
                        geo.moveTo(data.readFloat(),data.readFloat())
                        scheme.moveTo(data.readFloat(),data.readFloat())
                    } else {
                        geo.lineTo(data.readFloat(),data.readFloat())
                        scheme.lineTo(data.readFloat(),data.readFloat())
                    }
                }
            }
        }
    }
    private val kremlin = shape("M-34 32 L-12 -2 Q-3 0 20 23 L-28 42 Z")
    private val tower = shape("M-10 14 H-7 V8 L-4 1 L-1 8 V14 H2 V21 H-10 Z")

    fun draw(c: Canvas, ox: Float, oy: Float, scale: Float, density: Float, opacity: Int) {
        if (opacity == 0) return
        val zoom = scale/density
        c.save()
        c.translate(ox,oy)
        c.scale(scale,scale)
        fun layer(path: Path, light: Int, night: Int, width: Float = 0f) {
            pen.color = if (dark) night else light
            pen.alpha = opacity*255/100
            pen.style = if (width == 0f) Paint.Style.FILL else Paint.Style.STROKE
            pen.strokeWidth = width
            c.drawPath(path,pen)
        }
        val paths = layers[if (diagram) 1 else 0]
        if (diagram) {
            layer(paths.getValue('M'),0x91d3fa,0x245e82,16f.coerceIn(3f/zoom,18f/zoom))
            c.restore()
            return
        }
        layer(paths.getValue('P'),0xb8dfac,0x16554d)
        layer(paths.getValue('M'),0x68c3ff,0x166ca2,16f.coerceIn(2f/zoom,26f/zoom))
        layer(paths.getValue('W'),0x84ceff,0x276996,5f.coerceIn(1f/zoom,10f/zoom))
        if (zoom > .24f) layer(paths.getValue('R'),0xe1e5ea,0x25384c,2.2f.coerceIn(.7f/zoom,3f/zoom))
        layer(paths.getValue('H'),0xd5d9df,0x364d65,3f.coerceIn(.8f/zoom,4f/zoom))
        layer(kremlin,0xe9c3b6,0x655351)
        if (zoom > .70f) {
            layer(tower,0xbf7464,0xd9b89b)
            pen.textSize = 11f/zoom
            pen.color = if (dark) 0xffdae8fa.toInt() else 0xff593831.toInt()
            pen.alpha = opacity*255/100
            c.drawText("Кремль",-5f,30f,pen)
            c.rotate(-17f,-21f,78f)
            pen.color = if (dark) 0xffd6f0ff.toInt() else 0xff00497b.toInt()
            pen.alpha = opacity*255/100
            c.drawText("Москва-река",-21f,81f,pen)
        }
        c.restore()
    }
}
