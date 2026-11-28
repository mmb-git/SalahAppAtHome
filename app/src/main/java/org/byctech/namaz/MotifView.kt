package org.byctech.namaz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.ceil

/** Arka plan deseni. Desenler editördekilerle aynı (tasarım pikseli cinsinden). */
class MotifView(context: Context, kind: String, color: Int, opacity: Float) : View(context) {

    var scale = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var tileW = 0f
    private var tileH = 0f

    init {
        paint.color = color
        paint.alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
        paint.style = Paint.Style.STROKE
        when (kind) {
            "stars" -> {
                tileW = 80f; tileH = 80f; paint.strokeWidth = 2f
                path.addRect(22f, 22f, 58f, 58f, Path.Direction.CW)
                val r = Path()
                r.addRect(22f, 22f, 58f, 58f, Path.Direction.CW)
                val m = Matrix()
                m.setRotate(45f, 40f, 40f)
                r.transform(m)
                path.addPath(r)
            }
            "dots" -> {
                tileW = 30f; tileH = 30f; paint.style = Paint.Style.FILL
                path.addCircle(15f, 15f, 2.5f, Path.Direction.CW)
            }
            "grid" -> {
                tileW = 40f; tileH = 40f; paint.strokeWidth = 1.5f
                path.moveTo(0f, 20f); path.lineTo(20f, 0f); path.lineTo(40f, 20f); path.lineTo(20f, 40f); path.close()
            }
            "arch" -> {
                tileW = 60f; tileH = 70f; paint.strokeWidth = 2f
                path.moveTo(5f, 70f); path.lineTo(5f, 35f)
                path.quadTo(5f, 8f, 30f, 4f); path.quadTo(55f, 8f, 55f, 35f); path.lineTo(55f, 70f)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (tileW <= 0f || scale <= 0f) return
        val tw = tileW * scale
        val th = tileH * scale
        val cols = ceil(width / tw).toInt()
        val rows = ceil(height / th).toInt()
        for (r in 0..rows) {
            for (c in 0..cols) {
                canvas.save()
                canvas.translate(c * tw, r * th)
                canvas.scale(scale, scale)
                canvas.drawPath(path, paint)
                canvas.restore()
            }
        }
    }
}
