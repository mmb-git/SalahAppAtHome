package org.byctech.namaz

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Tam ekran aylık takvim (Google Takvim'den gelen etkinlikler). */
class CalendarActivity : Activity() {

    private val tr = Locale.forLanguageTag("tr-TR")
    private lateinit var grid: CalendarGridView
    private lateinit var titleView: TextView
    private lateinit var detail: TextView
    private var month = YearMonth.now()
    private var cBg = Color.BLACK
    private var cText = Color.WHITE
    private var cAccent = Color.YELLOW
    private var cMuted = Color.GRAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            val t = Theme.load(this, "landscape")
            cBg = t.color("@bg", cBg)
            cText = t.color("@text", cText)
            cAccent = t.color("@accent", cAccent)
            cMuted = t.color("@muted", cMuted)
        } catch (e: Exception) {
        }
        val land = resources.configuration.screenWidthDp > resources.configuration.screenHeightDp
        val density = resources.displayMetrics.density

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(cBg)
            setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(button("◀") { setMonth(month.minusMonths(1)) })
        titleView = TextView(this).apply {
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(cAccent)
            gravity = Gravity.CENTER
        }
        bar.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(button("▶") { setMonth(month.plusMonths(1)) })
        bar.addView(button("Bugün") { setMonth(YearMonth.now()); select(LocalDate.now()) })
        bar.addView(button("✖") { finish() })
        root.addView(bar)

        grid = CalendarGridView(this, true).apply {
            textColor = cText
            accentColor = cAccent
            mutedColor = cMuted
            baseSize = 16 * density
            onDayClick = { d ->
                if (YearMonth.from(d) != this@CalendarActivity.month) setMonth(YearMonth.from(d))
                select(d)
            }
        }
        detail = TextView(this).apply {
            textSize = 18f
            setTextColor(cText)
            setPadding((8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt(), (8 * density).toInt())
        }
        val detailScroll = ScrollView(this).apply { addView(detail) }

        if (land) {
            val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            body.addView(grid, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 2.2f))
            body.addView(detailScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            root.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        } else {
            root.addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 2.2f))
            root.addView(detailScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        setMonth(month)
        select(LocalDate.now())
        if (AppSettings(this).calendarUrl.isBlank()) {
            Toast.makeText(this, "Google Takvim adresi girilmemiş (Ayarlar → Takvim)", Toast.LENGTH_LONG).show()
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 18f
        setTextColor(cText)
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { onClick() }
    }

    private fun setMonth(m: YearMonth) {
        month = m
        titleView.text = m.atDay(1).format(DateTimeFormatter.ofPattern("MMMM yyyy", tr)).replaceFirstChar { it.uppercase(tr) }
        grid.month = m
        val from = m.atDay(1).minusDays(7)
        grid.events = CalendarStore.events(this, from, m.atEndOfMonth().plusDays(8))
        // Hicri gün numaraları (kayıtlı namaz vakitlerinden)
        val repo = PrayerRepository(this, AppSettings(this))
        val h = HashMap<LocalDate, Int>()
        for (ym in listOf(m.minusMonths(1), m, m.plusMonths(1))) repo.cachedMonth(ym)?.forEach { (d, t) -> h[d] = t.hijriDay }
        grid.hijri = h
        grid.invalidate()
    }

    private fun select(d: LocalDate) {
        grid.selected = d
        val evs = CalendarStore.events(this, d, d.plusDays(1))
        val head = d.format(DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", tr))
        val tf = DateTimeFormatter.ofPattern("HH:mm")
        detail.text = buildString {
            append(head).append("\n\n")
            if (evs.isEmpty()) append("Etkinlik yok")
            for (e in evs) {
                append(
                    when {
                        e.allDay -> "Tüm gün"
                        e.start.toLocalDate() != d -> "…"
                        e.end > e.start -> e.start.format(tf) + "–" + e.end.format(tf)
                        else -> e.start.format(tf)
                    }
                ).append("  ").append(e.title).append("\n")
            }
        }
    }
}
