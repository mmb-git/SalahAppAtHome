package org.byctech.namaz

import android.content.Context
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * Öğeleri tasarım koordinatlarına (ör. 1280x800) göre yerleştirir ve ekrana ölçekler.
 * LP'si olmayan çocuklar (arka plan, motif) tüm ekranı kaplar.
 */
class DesignLayout(context: Context, private val designW: Int, private val designH: Int) : ViewGroup(context) {

    class LP(val x: Float, val y: Float, val w: Float, val h: Float) : ViewGroup.LayoutParams(0, 0)

    var scale = 0f
        private set
    var onScaleChanged: ((Float) -> Unit)? = null
    private var offX = 0f
    private var offY = 0f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val s = minOf(w / designW.toFloat(), h / designH.toFloat())
        offX = (w - designW * s) / 2f
        offY = (h - designH * s) / 2f
        if (s > 0f && s != scale) {
            scale = s
            onScaleChanged?.invoke(s)
        }
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            if (lp is LP) {
                c.measure(exact(lp.w * s), exact(lp.h * s))
            } else {
                c.measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
                )
            }
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            if (lp is LP) {
                val left = (offX + lp.x * scale).roundToInt()
                val top = (offY + lp.y * scale).roundToInt()
                c.layout(left, top, left + c.measuredWidth, top + c.measuredHeight)
            } else {
                c.layout(0, 0, r - l, b - t)
            }
        }
    }

    private fun exact(v: Float) = MeasureSpec.makeMeasureSpec(v.roundToInt().coerceAtLeast(0), MeasureSpec.EXACTLY)
}
