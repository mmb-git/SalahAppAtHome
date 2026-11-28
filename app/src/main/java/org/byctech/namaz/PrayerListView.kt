package org.byctech.namaz

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import kotlin.math.roundToInt

/** 6 vakitlik liste. orientation: "vertical" (alt alta) ya da "horizontal" (yan yana) */
class PrayerListView(context: Context, cfg: JSONObject, theme: Theme) : LinearLayout(context) {

    private val horizontal = cfg.optString("orientation", "vertical") == "horizontal"
    private val nameSize = cfg.optDouble("nameSize", 40.0).toFloat()
    private val timeSize = cfg.optDouble("timeSize", 46.0).toFloat()
    private val padding = cfg.optDouble("padding", 28.0).toFloat()
    private val gap = cfg.optDouble("gap", 8.0).toFloat()
    private val radius = cfg.optDouble("radius", 14.0).toFloat()

    private val cRow = theme.color(cfg.optString("rowText", "@rowText"), Color.WHITE)
    private val cNext = theme.color(cfg.optString("nextText", "@rowNext"), Color.YELLOW)
    private val cCurText = theme.color(cfg.optString("currentText", "@rowCurrentText"), Color.BLACK)
    private val curBg = GradientDrawable().apply {
        setColor(theme.color(cfg.optString("currentBg", "@rowCurrentBg"), Color.YELLOW))
    }

    private val cells = ArrayList<LinearLayout>()
    private val names = ArrayList<TextView>()
    private val times = ArrayList<TextView>()

    init {
        orientation = if (horizontal) HORIZONTAL else VERTICAL
        val font = cfg.optString("font", "sans")
        for (n in Names.PRAYERS) {
            val cell = LinearLayout(context).apply {
                orientation = if (horizontal) VERTICAL else HORIZONTAL
                gravity = Gravity.CENTER
            }
            val name = TextView(context).apply {
                text = n
                includeFontPadding = false
                typeface = Fonts.of(font, cfg.optBoolean("nameBold", false))
                setTextColor(cRow)
            }
            val time = TextView(context).apply {
                text = "--:--"
                includeFontPadding = false
                typeface = Fonts.of(font, cfg.optBoolean("timeBold", true))
                setTextColor(cRow)
            }
            if (horizontal) {
                name.gravity = Gravity.CENTER
                time.gravity = Gravity.CENTER
                cell.addView(name, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                cell.addView(time, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            } else {
                cell.addView(name, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                cell.addView(time, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                addView(cell, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            }
            cells += cell
            names += name
            times += time
        }
    }

    fun applyScale(s: Float) {
        val pad = (padding * s).roundToInt()
        val half = (gap * s / 2f).roundToInt()
        for (i in cells.indices) {
            if (horizontal) cells[i].setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
            else cells[i].setPadding(pad, 0, pad, 0)
            val lp = cells[i].layoutParams as LayoutParams
            if (horizontal) lp.setMargins(half, 0, half, 0) else lp.setMargins(0, half, 0, half)
            cells[i].layoutParams = lp
            names[i].setTextSize(TypedValue.COMPLEX_UNIT_PX, nameSize * s)
            times[i].setTextSize(TypedValue.COMPLEX_UNIT_PX, timeSize * s)
        }
        curBg.cornerRadius = radius * s
    }

    /** values: 6 saat metni (null = yükleniyor) */
    fun update(values: List<String>?, current: Int, next: Int) {
        for (i in cells.indices) {
            times[i].text = values?.getOrNull(i) ?: "--:--"
            val isCurrent = values != null && i == current
            cells[i].background = if (isCurrent) curBg else null
            val c = when {
                isCurrent -> cCurText
                values != null && i == next -> cNext
                else -> cRow
            }
            names[i].setTextColor(c)
            times[i].setTextColor(c)
        }
    }
}
