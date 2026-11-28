package org.byctech.namaz

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val zone: ZoneId = ZoneId.of(Config.TIMEZONE)
    private val tr: Locale = Locale.forLanguageTag("tr-TR")
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val secFmt = DateTimeFormatter.ofPattern("ss")
    private val dateFmt = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", tr)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    // Renkler res/values/colors.xml'den okunur
    private var colorRow = 0
    private var colorNext = 0
    private var colorCurrent = 0

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var repo: PrayerRepository

    private var days: Map<LocalDate, DayTimes> = emptyMap()
    private var lastSuccessDate: LocalDate? = null
    private var lastAttemptMillis = 0L
    private var loading = false

    private lateinit var clockView: TextView
    private lateinit var secondsView: TextView
    private lateinit var dateView: TextView
    private lateinit var hijriView: TextView
    private lateinit var nextLabelView: TextView
    private lateinit var countdownView: TextView
    private lateinit var statusView: TextView

    private val rows = ArrayList<LinearLayout>()
    private val rowNames = ArrayList<TextView>()
    private val rowTimes = ArrayList<TextView>()

    private val tick = object : Runnable {
        override fun run() {
            render()
            maybeReload()
            handler.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)

        repo = PrayerRepository(this)
        clockView = findViewById(R.id.clock)
        secondsView = findViewById(R.id.seconds)
        dateView = findViewById(R.id.date)
        hijriView = findViewById(R.id.hijri)
        nextLabelView = findViewById(R.id.next_label)
        countdownView = findViewById(R.id.countdown)
        statusView = findViewById(R.id.status)
        findViewById<TextView>(R.id.city).text = Config.CITY_NAME

        colorRow = getColor(R.color.row_text)
        colorNext = getColor(R.color.row_next_text)
        colorCurrent = getColor(R.color.row_current_text)
        buildRows()

        // Önce kayıtlı vakitleri göster, internetten sonra yenilenir
        val thisMonth = YearMonth.now(zone)
        val cached = HashMap<LocalDate, DayTimes>()
        repo.cachedMonth(thisMonth)?.let { cached.putAll(it) }
        repo.cachedMonth(thisMonth.plusMonths(1))?.let { cached.putAll(it) }
        days = cached
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Satır tasarımı: res/layout/item_prayer_row.xml */
    private fun buildRows() {
        val container = findViewById<LinearLayout>(R.id.rows)
        for (name in Names.PRAYERS) {
            val row = layoutInflater.inflate(R.layout.item_prayer_row, container, false) as LinearLayout
            row.findViewById<TextView>(R.id.row_name).text = name
            container.addView(row)
            rows += row
            rowNames += row.findViewById<TextView>(R.id.row_name)
            rowTimes += row.findViewById<TextView>(R.id.row_time)
        }
    }

    private fun render() {
        val now = LocalDateTime.now(zone)
        clockView.text = now.format(clockFmt)
        secondsView.text = now.format(secFmt)
        dateView.text = now.format(dateFmt)

        val today = days[now.toLocalDate()]
        if (today == null) {
            hijriView.text = ""
            nextLabelView.text = "Vakitler yükleniyor…"
            countdownView.text = "--:--:--"
            rowTimes.forEach { it.text = "--:--" }
            return
        }

        hijriView.text = "${today.hijriDay} ${Names.HIJRI_MONTHS[today.hijriMonth - 1]} ${today.hijriYear}"

        val nowTime = now.toLocalTime()
        var nextIdx = today.times.indexOfFirst { it.isAfter(nowTime) }
        val nextAt: LocalDateTime?
        if (nextIdx >= 0) {
            nextAt = today.date.atTime(today.times[nextIdx])
        } else {
            // Yatsıdan sonra: sıradaki vakit yarının imsakı
            nextIdx = 0
            nextAt = days[today.date.plusDays(1)]?.let { it.date.atTime(it.times[0]) }
        }
        // İçinde bulunduğumuz vakit. İmsaktan önce ve yatsıdan sonra = Yatsı
        val currentIdx = if (nextIdx == 0) 5 else nextIdx - 1

        for (i in rows.indices) {
            rowTimes[i].text = today.times[i].format(timeFmt)
            val isCurrent = i == currentIdx
            if (isCurrent) rows[i].setBackgroundResource(R.drawable.row_current_bg) else rows[i].background = null
            val c = when {
                isCurrent -> colorCurrent
                i == nextIdx -> colorNext
                else -> colorRow
            }
            rowNames[i].setTextColor(c)
            rowTimes[i].setTextColor(c)
        }

        if (nextAt != null) {
            val s = Duration.between(now, nextAt).seconds.coerceAtLeast(0)
            countdownView.text = String.format(
                Locale.US, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60
            )
            nextLabelView.text = "${Names.PRAYERS[nextIdx]} vaktine kalan"
        } else {
            countdownView.text = "--:--:--"
            nextLabelView.text = "Yarının vakitleri bekleniyor"
        }
    }

    /** Günde bir kez yeniler. Başarısız olursa: veri yoksa her dakika, varsa saatte bir dener. */
    private fun maybeReload() {
        if (loading) return
        val today = LocalDate.now(zone)
        if (lastSuccessDate == today) return
        val wait = if (days.containsKey(today)) 60 * 60_000L else 60_000L
        if (System.currentTimeMillis() - lastAttemptMillis < wait) return
        loadData()
    }

    private fun loadData() {
        loading = true
        lastAttemptMillis = System.currentTimeMillis()
        val thisMonth = YearMonth.now(zone)
        executor.execute {
            val merged = HashMap<LocalDate, DayTimes>()
            var ok = true
            for (ym in listOf(thisMonth, thisMonth.plusMonths(1))) {
                try {
                    merged.putAll(repo.fetchMonth(ym))
                } catch (e: Exception) {
                    ok = false
                    repo.cachedMonth(ym)?.let { merged.putAll(it) }
                }
            }
            runOnUiThread {
                loading = false
                if (merged.isNotEmpty()) days = merged
                if (ok) lastSuccessDate = LocalDate.now(zone)
                statusView.text = if (ok) "" else "İnternet yok, kayıtlı vakitler gösteriliyor"
                render()
            }
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
    }
}