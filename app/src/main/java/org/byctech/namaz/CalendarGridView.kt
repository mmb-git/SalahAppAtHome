package org.byctech.namaz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Aylık takvim ızgarası.
 * detailed = false: namaz ekranındaki küçük takvim (etkinlik günleri nokta ile)
 * detailed = true: tam ekran takvim (günlerde etkinlik başlıkları)
 */
class CalendarGridView(context: Context, private val detailed: Boolean) : View(context) {

    var month: YearMonth = YearMonth.now()
        set(v) {
            field = v
            invalidate()
        }
    var events: List<CalEvent> = emptyList()
        set(v) {
            field = v
            invalidate()
        }
    var hijri: Map<LocalDate, Int> = emptyMap()
    var selected: LocalDate? = null
        set(v) {
            field = v
            invalidate()
        }
    var onDayClick: ((LocalDate) -> Unit)? = null

    var textColor = Color.WHITE
    var accentColor = Color.YELLOW
    var mutedColor = Color.GRAY
    var baseSize = 24f
        set(v) {
            field = v
            invalidate()
        }
    var typeface: Typeface = Typeface.DEFAULT

    private val tr = Locale.forLanguageTag("tr-TR")
    private val titleFmt = DateTimeFormatter.ofPattern("MMMM yyyy", tr)
    private val dayNames = listOf("Pt", "Sa", "Ça", "Pe", "Cu", "Ct", "Pz")
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    private var gridTop = 0f
    private var cellW = 0f
    private var cellH = 0f
    private var firstCell: LocalDate = LocalDate.now()

    private fun daysWithEvents(): Map<LocalDate, List<CalEvent>> {
        val map = HashMap<LocalDate, MutableList<CalEvent>>()
        for (e in events) {
            var d = e.start.toLocalDate()
            val last = if (e.end > e.start) e.end.minusNanos(1).toLocalDate() else d
            var guard = 0
            while (!d.isAfter(last) && guard < 62) {
                map.getOrPut(d) { ArrayList() } += e
                d = d.plusDays(1)
                guard++
            }
        }
        return map
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val today = LocalDate.now()
        val byDay = daysWithEvents()
        paint.typeface = typeface

        // Başlık: ay ve yıl
        val titleH = if (detailed) 0f else h * 0.14f
        if (!detailed) {
            paint.color = accentColor
            paint.textSize = baseSize * 1.1f
            paint.isFakeBoldText = true
            paint.textAlign = Paint.Align.CENTER
            val t = month.atDay(1).format(titleFmt).replaceFirstChar { it.uppercase(tr) }
            canvas.drawText(t, w / 2, titleH * 0.72f, paint)
            paint.isFakeBoldText = false
        }
        // Gün adları
        val namesH = h * (if (detailed) 0.06f else 0.10f)
        cellW = w / 7f
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = baseSize * 0.75f
        paint.color = mutedColor
        for (i in 0 until 7) canvas.drawText(dayNames[i], cellW * i + cellW / 2, titleH + namesH * 0.75f, paint)

        gridTop = titleH + namesH
        cellH = (h - gridTop) / 6f
        firstCell = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        for (i in 0 until 42) {
            val d = firstCell.plusDays(i.toLong())
            val cx = (i % 7) * cellW
            val cy = gridTop + (i / 7) * cellH
            val inMonth = d.month == month.month
            val evs = byDay[d]
            if (detailed) drawDetailedCell(canvas, d, cx, cy, inMonth, d == today, evs)
            else drawSmallCell(canvas, d, cx, cy, inMonth, d == today, evs)
        }
    }

    private fun drawSmallCell(c: Canvas, d: LocalDate, x: Float, y: Float, inMonth: Boolean, isToday: Boolean, evs: List<CalEvent>?) {
        val cx = x + cellW / 2
        val cy = y + cellH * 0.45f
        val r = minOf(cellW, cellH) * 0.38f
        if (isToday) {
            shape.style = Paint.Style.FILL
            shape.color = accentColor
            c.drawCircle(cx, cy, r, shape)
        }
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = minOf(baseSize, cellH * 0.5f)
        paint.isFakeBoldText = isToday
        paint.color = when {
            isToday -> contrast(accentColor)
            inMonth -> textColor
            else -> mutedColor
        }
        if (inMonth || isToday) c.drawText(d.dayOfMonth.toString(), cx, cy + paint.textSize * 0.35f, paint)
        paint.isFakeBoldText = false
        if (!evs.isNullOrEmpty() && inMonth) {
            shape.style = Paint.Style.FILL
            shape.color = if (isToday) textColor else accentColor
            c.drawCircle(cx, y + cellH * 0.88f, maxOf(2f, cellH * 0.06f), shape)
        }
    }

    private fun drawDetailedCell(c: Canvas, d: LocalDate, x: Float, y: Float, inMonth: Boolean, isToday: Boolean, evs: List<CalEvent>?) {
        rect.set(x + 2, y + 2, x + cellW - 2, y + cellH - 2)
        shape.style = Paint.Style.FILL
        shape.color = when {
            d == selected -> withAlpha(accentColor, 90)
            isToday -> withAlpha(accentColor, 45)
            else -> withAlpha(textColor, if (inMonth) 14 else 5)
        }
        c.drawRoundRect(rect, 8f, 8f, shape)
        val pad = cellW * 0.06f
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = baseSize
        paint.isFakeBoldText = isToday
        paint.color = if (isToday) accentColor else if (inMonth) textColor else mutedColor
        c.drawText(d.dayOfMonth.toString(), x + pad, y + pad + baseSize, paint)
        paint.isFakeBoldText = false
        hijri[d]?.let {
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = baseSize * 0.6f
            paint.color = mutedColor
            c.drawText(it.toString(), x + cellW - pad, y + pad + baseSize * 0.8f, paint)
        }
        if (evs.isNullOrEmpty()) return
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = baseSize * 0.58f
        val lineH = paint.textSize * 1.25f
        var ly = y + pad + baseSize * 1.5f + lineH * 0.6f
        val maxLines = ((y + cellH - pad - ly) / lineH).toInt() + 1
        for ((i, e) in evs.withIndex()) {
            if (i >= maxLines.coerceAtLeast(1)) break
            val more = evs.size - i
            val label = if (i == maxLines - 1 && more > 1) "+$more" else
                (if (e.allDay || e.start.toLocalDate() != d) "" else e.start.format(timeFmt) + " ") + e.title
            paint.color = accentColor
            val txt = TextUtils.ellipsize(label, paint, cellW - pad * 2, TextUtils.TruncateAt.END)
            c.drawText(txt, 0, txt.length, x + pad, ly, paint)
            ly += lineH
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val cb = onDayClick ?: return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) return true
        if (event.actionMasked == MotionEvent.ACTION_UP && event.y > gridTop && cellW > 0 && cellH > 0) {
            val col = (event.x / cellW).toInt().coerceIn(0, 6)
            val row = ((event.y - gridTop) / cellH).toInt().coerceIn(0, 5)
            cb(firstCell.plusDays((row * 7 + col).toLong()))
            return true
        }
        return super.onTouchEvent(event)
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    private fun contrast(c: Int): Int {
        val l = 0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c)
        return if (l > 150) Color.BLACK else Color.WHITE
    }
}
