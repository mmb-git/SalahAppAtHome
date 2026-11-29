package org.byctech.namaz

import android.app.Activity
import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val tr: Locale = Locale.forLanguageTag("tr-TR")
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val secFmt = DateTimeFormatter.ofPattern("ss")
    private val dateFmt = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", tr)
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var settings: AppSettings
    private lateinit var repo: PrayerRepository
    private lateinit var theme: Theme
    private var design: DesignLayout? = null
    private var loadedVersion = 0

    private var days: Map<LocalDate, DayTimes> = emptyMap()
    private var lastSuccessDate: LocalDate? = null
    private var lastAttemptMillis = 0L
    private var loading = false
    private var statusText = ""

    // Ekrandaki öğeler (her türden birden fazla olabilir)
    private val scalers = ArrayList<(Float) -> Unit>()
    private val clocks = ArrayList<Pair<TextView, JSONObject>>()
    private val dateViews = ArrayList<TextView>()
    private val hijriViews = ArrayList<TextView>()
    private val nextLabelViews = ArrayList<TextView>()
    private val countdownViews = ArrayList<TextView>()
    private val statusViews = ArrayList<TextView>()
    private val prayerLists = ArrayList<PrayerListView>()

    private val tick = object : Runnable {
        override fun run() {
            render()
            maybeReload()
            handler.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
        }
    }

    // Ekrana 2 saniye basılı tutunca ayarlar açılır
    private var downX = 0f
    private var downY = 0f
    private val openSettings = Runnable {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Tablet yatay, telefon dikey
        val isTablet = resources.configuration.smallestScreenWidthDp >= 600
        requestedOrientation = if (isTablet) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

        settings = AppSettings(this)
        loadedVersion = settings.version
        repo = PrayerRepository(this, settings)

        // Önce kayıtlı vakitleri göster, internetten sonra yenilenir
        val thisMonth = YearMonth.now(zone)
        val cached = HashMap<LocalDate, DayTimes>()
        repo.cachedMonth(thisMonth)?.let { cached.putAll(it) }
        repo.cachedMonth(thisMonth.plusMonths(1))?.let { cached.putAll(it) }
        days = cached

        try {
            theme = Theme.load(this, portrait)
            setContentView(buildUi())
        } catch (e: Exception) {
            setContentView(TextView(this).apply {
                text = "Tasarım okunamadı:\n${e.message}\n\nAyarlar için ekrana 2 saniye basılı tut."
                textSize = 24f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
            })
        }

        AdhanScheduler.schedule(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED && !settings.hintShown) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        if (!settings.hintShown) {
            Toast.makeText(this, "Ayarlar için ekrana 2 saniye basılı tut", Toast.LENGTH_LONG).show()
            settings.hintShown = true
        }
    }

    override fun onResume() {
        super.onResume()
        // Ayarlar ya da tasarım değiştiyse ekranı baştan kur
        if (AppSettings(this).version != loadedVersion) {
            recreate()
            return
        }
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(openSettings)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Ezan okunuyorsa dokununca durur
                if (AdhanService.isPlaying) {
                    startService(Intent(this, AdhanService::class.java).setAction(AdhanService.ACTION_STOP))
                    return true
                }
                downX = ev.x
                downY = ev.y
                handler.removeCallbacks(openSettings)
                handler.postDelayed(openSettings, 2000)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(ev.x - downX) > 40 || abs(ev.y - downY) > 40) handler.removeCallbacks(openSettings)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN ->
                handler.removeCallbacks(openSettings)
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---------- Arayüzü temadan kur ----------

    private fun buildUi(): DesignLayout {
        val root = DesignLayout(this, theme.designW, theme.designH)
        design = root
        val bg = theme.background
        root.setBackgroundColor(theme.color(bg.optString("color", "@bg"), Color.BLACK))

        decodeDataUrl(bg.optString("image", ""))?.let { bmp ->
            root.addView(ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
            })
        }
        val dim = bg.optDouble("dim", 0.0).toFloat().coerceIn(0f, 1f)
        if (dim > 0f) {
            root.addView(View(this).apply { setBackgroundColor(Color.argb((dim * 255).toInt(), 0, 0, 0)) })
        }
        val motif = bg.optString("motif", "none")
        if (motif != "none") {
            val mv = MotifView(
                this, motif,
                theme.color(bg.optString("motifColor", "@accent"), Color.WHITE),
                bg.optDouble("motifOpacity", 0.08).toFloat()
            )
            scalers += { s -> mv.scale = s; mv.invalidate() }
            root.addView(mv)
        }

        for (i in 0 until theme.elements.length()) {
            val e = theme.elements.optJSONObject(i) ?: continue
            if (!e.optBoolean("visible", true)) continue
            val view = createElement(e) ?: continue
            view.alpha = e.optDouble("opacity", 1.0).toFloat()
            root.addView(
                view,
                DesignLayout.LP(
                    e.optDouble("x", 0.0).toFloat(), e.optDouble("y", 0.0).toFloat(),
                    e.optDouble("w", 100.0).toFloat(), e.optDouble("h", 50.0).toFloat()
                )
            )
        }

        root.onScaleChanged = { s ->
            root.post {
                scalers.forEach { it(s) }
                render()
            }
        }
        return root
    }

    private fun createElement(e: JSONObject): View? = when (e.optString("type")) {
        "clock" -> textView(e, "@text").also { clocks += it to e }
        "city" -> textView(e, "@accent").also { it.text = e.optString("text", "").ifEmpty { settings.city } }
        "date" -> textView(e, "@text").also { dateViews += it }
        "hijri" -> textView(e, "@accent").also { hijriViews += it }
        "nextLabel" -> textView(e, "@muted").also { nextLabelViews += it }
        "countdown" -> textView(e, "@accent").also { countdownViews += it }
        "status" -> textView(e, "@muted").also { statusViews += it }
        "text" -> textView(e, "@text", multiLine = true).also { it.text = e.optString("text", "") }
        "line" -> View(this).apply { setBackgroundColor(theme.color(e.optString("color", "@accent"), Color.WHITE)) }
        "icon" -> decodeDataUrl(e.optString("png", ""))?.let { bmp ->
            ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        "prayers" -> PrayerListView(this, e, theme).also { pv ->
            prayerLists += pv
            scalers += { s -> pv.applyScale(s) }
        }
        else -> null
    }

    private fun textView(e: JSONObject, defColor: String, multiLine: Boolean = false): TextView {
        val tv = TextView(this)
        tv.setTextColor(theme.color(e.optString("color", defColor), Color.WHITE))
        tv.typeface = Fonts.of(e.optString("font", "sans"), e.optBoolean("bold", false))
        tv.includeFontPadding = false
        val h = when (e.optString("align", "center")) {
            "left" -> Gravity.START
            "right" -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        tv.gravity = h or Gravity.CENTER_VERTICAL
        if (!multiLine) {
            tv.setSingleLine(true)
            tv.ellipsize = TextUtils.TruncateAt.END
        }
        val size = e.optDouble("size", 30.0).toFloat()
        scalers += { s -> tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s) }
        return tv
    }

    private fun clockText(now: LocalDateTime, e: JSONObject): CharSequence {
        val sb = SpannableStringBuilder(now.format(clockFmt))
        val secSize = e.optDouble("secondsSize", 0.0).toFloat()
        if (secSize > 0f) {
            val start = sb.length
            sb.append(" ").append(now.format(secFmt))
            val px = (secSize * (design?.scale ?: 1f)).roundToInt().coerceAtLeast(1)
            sb.setSpan(AbsoluteSizeSpan(px), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(
                ForegroundColorSpan(theme.color(e.optString("secondsColor", "@muted"), Color.GRAY)),
                start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return sb
    }

    // ---------- Her saniye ----------

    private fun render() {
        if (design == null) return
        val now = LocalDateTime.now(zone)
        for ((tv, e) in clocks) tv.text = clockText(now, e)
        dateViews.forEach { it.text = now.format(dateFmt) }
        statusViews.forEach { it.text = statusText }

        val today = days[now.toLocalDate()]
        if (today == null) {
            hijriViews.forEach { it.text = "" }
            nextLabelViews.forEach { it.text = "Vakitler yükleniyor…" }
            countdownViews.forEach { it.text = "--:--:--" }
            prayerLists.forEach { it.update(null, -1, -1) }
            return
        }

        val hijri = "${today.hijriDay} ${Names.HIJRI_MONTHS[today.hijriMonth - 1]} ${today.hijriYear}"
        hijriViews.forEach { it.text = hijri }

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
        val timeTexts = today.times.map { it.format(timeFmt) }
        prayerLists.forEach { it.update(timeTexts, currentIdx, nextIdx) }

        if (nextAt != null) {
            val s = Duration.between(now, nextAt).seconds.coerceAtLeast(0)
            val cd = String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
            countdownViews.forEach { it.text = cd }
            nextLabelViews.forEach { it.text = "${Names.PRAYERS[nextIdx]} vaktine kalan" }
        } else {
            countdownViews.forEach { it.text = "--:--:--" }
            nextLabelViews.forEach { it.text = "Yarının vakitleri bekleniyor" }
        }
    }

    // ---------- Vakitleri yükle ----------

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
                AdhanScheduler.schedule(this)
                statusText = if (ok) "" else "İnternet yok, kayıtlı vakitler gösteriliyor"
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
