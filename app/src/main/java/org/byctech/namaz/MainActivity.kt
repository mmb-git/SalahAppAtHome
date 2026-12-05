package org.byctech.namaz

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    private var built = false
    private var loadedVersion = 0

    private var days: Map<LocalDate, DayTimes> = emptyMap()
    private var lastSuccessDate: LocalDate? = null
    private var lastAttemptMillis = 0L
    private var loading = false
    private var statusText = ""

    // Ekrandaki öğeler (her türden birden fazla olabilir, iki sayfada da)
    private val clocks = ArrayList<Triple<TextView, JSONObject, DesignLayout>>()
    private val dateViews = ArrayList<TextView>()
    private val hijriViews = ArrayList<TextView>()
    private val nextLabelViews = ArrayList<TextView>()
    private val countdownViews = ArrayList<TextView>()
    private val statusViews = ArrayList<TextView>()
    private val prayerLists = ArrayList<PrayerListView>()
    private val ayahArViews = ArrayList<TextView>()
    private val ayahTrViews = ArrayList<TextView>()
    private val ayahRefViews = ArrayList<TextView>()

    // ---------- Slayt ----------
    private var prayerPage: View? = null
    private var ayahPage: View? = null
    private var imagePage: ImageView? = null
    private var slides = JSONObject(SlideStore.DEFAULT)
    private var ayahList = JSONArray()
    private var slideItems = ArrayList<String>() // resim dosya adı ya da "@ayah"
    private var slideIdx = 0
    private val slideSecs = ArrayList<Int>()
    private var pagesShown = 0
    private var showingSlide = false
    private val slideImages = ArrayList<String>()
    private var ayahOnImage = false
    private var ayahPhoto: ImageView? = null
    private var photoIdx = 0
    private var customPage: View? = null
    private var mapPage: View? = null
    private var calPage: View? = null
    private var warnView: TextView? = null
    private var warnKey = ""
    private var warnDismissed = ""
    private var lastItem = ""
    private var pageUntil = 0L

    // ---------- Takvim, not, gece ----------
    private val calendarViews = ArrayList<CalendarGridView>()
    private val eventViews = ArrayList<Pair<TextView, JSONObject>>()
    private var lastCalAttempt = 0L
    private var calLoading = false
    private var lastMinute = -1L
    private var settingsOpened = false
    private var dimOverlay: View? = null
    private var dimmed = false
    private var wakeUntil = 0L

    private val tick = object : Runnable {
        override fun run() {
            render()
            updateNight()
            if (!dimmed) stepSlides()
            maybeReload()
            maybeReloadCalendar()
            val minute = System.currentTimeMillis() / 60_000L
            if (minute != lastMinute) {
                lastMinute = minute
                checkWarn()
                updateCalendarViews()
            }
            handler.postDelayed(this, 1000L - System.currentTimeMillis() % 1000L)
        }
    }

    // Ekrana 2 saniye basılı tutunca ayarlar açılır
    private var downX = 0f
    private var downY = 0f
    private val openSettings = Runnable {
        settingsOpened = true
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
        Fonts.init(this)
        loadedVersion = settings.version
        repo = PrayerRepository(this, settings)

        // Önce kayıtlı vakitleri göster, internetten sonra yenilenir
        val thisMonth = YearMonth.now(zone)
        val cached = HashMap<LocalDate, DayTimes>()
        repo.cachedMonth(thisMonth)?.let { cached.putAll(it) }
        repo.cachedMonth(thisMonth.plusMonths(1))?.let { cached.putAll(it) }
        days = cached

        try {
            setContentView(buildRoot(portrait))
            built = true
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
        RemoteServer.start(this)
        if (Build.VERSION.SDK_INT >= 33 && !settings.hintShown &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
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
        Kiosk.sync(this)
        // Telefondan kaydedilince ekranı hemen yenile
        RemoteServer.onSaved = {
            runOnUiThread { if (!isFinishing && AppSettings(this).version != loadedVersion) recreate() }
        }
        startLightSensor()
        settingsOpened = false
        lastMinute = -1L
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(openSettings)
        RemoteServer.onSaved = null
        stopLightSensor()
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
                settingsOpened = false
                // Gece karartmasındaysa dokununca 1 dakika aydınlanır
                if (dimmed) {
                    wakeUntil = System.currentTimeMillis() + 60_000L
                    updateNight()
                    return true
                }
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
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(openSettings)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dx) > 120 && abs(dx) > abs(dy) * 1.5f && slideItems.isNotEmpty() && !locked()) {
                    // Kaydırma: sola = sonraki sayfa, sağa = önceki sayfa
                    if (dx > 0) slideIdx -= if (showingSlide) 2 else 1
                    pagesShown = 0
                    showNextSlide()
                    // elle geçince biraz daha uzun kalsın
                    pageUntil = maxOf(pageUntil, System.currentTimeMillis() + 30_000L)
                    return true
                }
                // Slayttayken dokununca namaz ekranına dön
                if (showingSlide && abs(dx) < 40 && abs(dy) < 40) showPrayer()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN ->
                handler.removeCallbacks(openSettings)
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---------- Arayüz ----------

    private fun buildRoot(portrait: Boolean): View {
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        val prayerTheme = Theme.load(this, if (portrait) "portrait" else "landscape")
        val prayer = buildPage(prayerTheme)
        root.addView(prayer)
        prayerPage = prayer

        slides = SlideStore.load(this)
        if (slides.optBoolean("enabled", true) && slides.optJSONArray("order") != null) {
            buildFromOrder(root, portrait, prayerTheme)
        } else if (slides.optBoolean("enabled", true)) {
            val imgs = slides.optJSONArray("images") ?: JSONArray()
            for (i in 0 until imgs.length()) imgs.optJSONObject(i)?.optString("file")?.let {
                if (it.isNotEmpty()) slideImages += it
            }
            // "Ayet resmin üstünde" seçiliyse resimler ayrı gösterilmez, ayetin arka planı olur
            ayahOnImage = slides.optString("ayahStyle", "separate") == "onImage" && slideImages.isNotEmpty() &&
                slides.optBoolean("ayahEnabled", true)
            if (!ayahOnImage) slideItems.addAll(slideImages)
            if (slides.optBoolean("ayahEnabled", true)) {
                ayahList = if (slides.optString("ayahMode", "auto") == "manual") {
                    slides.optJSONArray("manual") ?: JSONArray()
                } else {
                    try {
                        JSONArray(assets.open("ayetler.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
                    } catch (e: Exception) {
                        JSONArray()
                    }
                }
                if (ayahList.length() > 0) {
                    // Ayeti resimlerin arasına serpiştir: resim, ayet, resim, ayet...
                    val mixed = ArrayList<String>()
                    if (slideItems.isEmpty()) mixed += AYAH
                    for (img in slideItems) {
                        mixed += img
                        mixed += AYAH
                    }
                    slideItems = mixed
                    val ayahTheme = Theme.load(this, if (portrait) "ayahPortrait" else "ayahLandscape")
                    val page = buildPage(ayahTheme, photoSlot = ayahOnImage)
                    page.visibility = View.INVISIBLE
                    root.addView(page)
                    ayahPage = page
                }
            }
            // Takvim sayfası
            if (slides.optBoolean("calEnabled", false)) {
                val page = buildPage(Theme.load(this, if (portrait) "calPortrait" else "calLandscape"))
                page.visibility = View.INVISIBLE
                root.addView(page)
                calPage = page
                slideItems += CAL
            }
            // Harita sayfası
            if (slides.optBoolean("mapEnabled", false)) {
                val page = buildPage(Theme.load(this, if (portrait) "mapPortrait" else "mapLandscape"))
                page.visibility = View.INVISIBLE
                root.addView(page)
                mapPage = page
                slideItems += MAP
            }
            // Serbest sayfa
            if (slides.optBoolean("customEnabled", false)) {
                val page = buildPage(Theme.load(this, if (portrait) "customPortrait" else "customLandscape"))
                page.visibility = View.INVISIBLE
                root.addView(page)
                customPage = page
                slideItems += CUSTOM
            }
            if (slideItems.any { it != AYAH && it != CUSTOM && it != MAP && it != CAL }) {
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(prayerTheme.color("@bg", Color.BLACK))
                    visibility = View.GONE
                }
                root.addView(iv)
                imagePage = iv
            }
        }
        pageUntil = System.currentTimeMillis() + slides.optInt("prayerSec", 30) * 1000L

        // Gece karartma katmanı (en üstte)
        val overlay = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        root.addView(overlay)
        dimOverlay = overlay

        // Vakit çıkıyor uyarısı (karartmanın da üstünde)
        val wt = Theme.load(this, if (portrait) "portrait" else "landscape")
        warnView = TextView(this).apply {
            setBackgroundColor(Color.argb(235, 0, 0, 0))
            setTextColor(wt.color("@accent", Color.YELLOW))
            gravity = Gravity.CENTER
            typeface = Fonts.of("serif", true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (portrait) 30f else 44f)
            setPadding(60, 60, 60, 60)
            visibility = View.GONE
            setOnClickListener { warnDismissed = warnKey; visibility = View.GONE }
        }
        root.addView(warnView)
        updateCalendarViews()
        return root
    }

    /** Yeni slayt sırası: kullanıcının dizdiği liste (resim, ayet, takvim, harita, serbest) */
    private fun buildFromOrder(root: FrameLayout, portrait: Boolean, prayerTheme: Theme) {
        val order = slides.optJSONArray("order") ?: return
        val dir = SlideStore.dir(this)
        fun page(key: String): View {
            val p = buildPage(Theme.load(this, key + if (portrait) "Portrait" else "Landscape"))
            p.visibility = View.INVISIBLE
            root.addView(p)
            return p
        }
        for (i in 0 until order.length()) {
            val o = order.optJSONObject(i) ?: continue
            if (!o.optBoolean("on", true)) continue
            val sec = o.optInt("sec", 15).coerceAtLeast(3)
            val item = when (o.optString("t")) {
                "img" -> o.optString("f").takeIf { it.isNotEmpty() && File(dir, it).exists() }
                "ayah" -> {
                    if (ayahPage == null) {
                        ayahList = if (slides.optString("ayahMode", "auto") == "manual") {
                            slides.optJSONArray("manual") ?: JSONArray()
                        } else {
                            try {
                                JSONArray(assets.open("ayetler.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
                            } catch (e: Exception) {
                                JSONArray()
                            }
                        }
                        if (ayahList.length() > 0) ayahPage = page("ayah")
                    }
                    if (ayahPage != null) AYAH else null
                }
                "cal" -> { if (calPage == null) calPage = page("cal"); CAL }
                "map" -> { if (mapPage == null) mapPage = page("map"); MAP }
                "custom" -> { if (customPage == null) customPage = page("custom"); CUSTOM }
                else -> null
            } ?: continue
            slideItems += item
            slideSecs += sec
        }
        if (slideItems.any { it != AYAH && it != CUSTOM && it != MAP && it != CAL }) {
            val iv = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setBackgroundColor(prayerTheme.color("@bg", Color.BLACK))
                visibility = View.GONE
            }
            root.addView(iv)
            imagePage = iv
        }
    }

    /** Bir sayfayı (namaz ya da ayet) temadan kurar */
    /** photoSlot = true: arka planda slayt resimleri döner (ayet resmin üstünde) */
    private fun buildPage(theme: Theme, photoSlot: Boolean = false): DesignLayout {
        val page = DesignLayout(this, theme.designW, theme.designH)
        val scalers = ArrayList<(Float) -> Unit>()
        val bg = theme.background
        page.setBackgroundColor(theme.color(bg.optString("color", "@bg"), Color.BLACK))

        if (photoSlot) {
            val iv = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            page.addView(iv)
            ayahPhoto = iv
        } else {
            decodeDataUrl(bg.optString("image", ""))?.let { bmp ->
                page.addView(ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                })
            }
        }
        var dim = bg.optDouble("dim", 0.0).toFloat().coerceIn(0f, 1f)
        if (photoSlot && dim < 0.35f) dim = 0.45f // yazı resmin üstünde okunsun
        if (dim > 0f) {
            page.addView(View(this).apply { setBackgroundColor(Color.argb((dim * 255).toInt(), 0, 0, 0)) })
        }
        val motif = bg.optString("motif", "none")
        if (motif != "none") {
            val mv = MotifView(
                this, motif,
                theme.color(bg.optString("motifColor", "@accent"), Color.WHITE),
                bg.optDouble("motifOpacity", 0.08).toFloat()
            )
            scalers += { s -> mv.scale = s; mv.invalidate() }
            page.addView(mv)
        }

        for (i in 0 until theme.elements.length()) {
            val e = theme.elements.optJSONObject(i) ?: continue
            if (!e.optBoolean("visible", true)) continue
            val view = createElement(e, theme, page, scalers) ?: continue
            view.alpha = e.optDouble("opacity", 1.0).toFloat()
            page.addView(
                view,
                DesignLayout.LP(
                    e.optDouble("x", 0.0).toFloat(), e.optDouble("y", 0.0).toFloat(),
                    e.optDouble("w", 100.0).toFloat(), e.optDouble("h", 50.0).toFloat()
                )
            )
        }

        page.onScaleChanged = { s ->
            page.post {
                scalers.forEach { it(s) }
                render()
            }
        }
        return page
    }

    private fun createElement(
        e: JSONObject, theme: Theme, page: DesignLayout, scalers: ArrayList<(Float) -> Unit>
    ): View? = when (e.optString("type")) {
        "clock" -> textView(e, theme, scalers, "@text").also {
            it.tag = theme.color(e.optString("secondsColor", "@muted"), Color.GRAY)
            clocks += Triple(it, e, page)
        }
        "city" -> textView(e, theme, scalers, "@accent").also { it.text = e.optString("text", "").ifEmpty { settings.city } }
        "date" -> textView(e, theme, scalers, "@text").also { dateViews += it }
        "hijri" -> textView(e, theme, scalers, "@accent").also { hijriViews += it }
        "nextLabel" -> textView(e, theme, scalers, "@muted").also { nextLabelViews += it }
        "countdown" -> textView(e, theme, scalers, "@accent").also { countdownViews += it }
        "status" -> textView(e, theme, scalers, "@muted").also { statusViews += it }
        "text" -> textView(e, theme, scalers, "@text", multiLine = true).also { it.text = e.optString("text", "") }
        "ayahArabic" -> textView(e, theme, scalers, "@text", multiLine = true, fit = true).also {
            it.textDirection = View.TEXT_DIRECTION_RTL
            ayahArViews += it
        }
        "ayahTurkish" -> textView(e, theme, scalers, "@text", multiLine = true, fit = true).also { ayahTrViews += it }
        "ayahRef" -> textView(e, theme, scalers, "@accent").also { ayahRefViews += it }
        "worldmap" -> {
            // Ülke -> nokta rengi (gruplar: Gittiğim, Gideceğim, …)
            val colors = HashMap<String, Int>()
            val sl = SlideStore.load(this)
            val groups = sl.optJSONArray("mapGroups")
            if (groups != null && groups.length() > 0) {
                for (g in 0 until groups.length()) {
                    val go = groups.optJSONObject(g) ?: continue
                    val col = theme.color(go.optString("color", "#FF3B30"), Color.RED)
                    val cs = go.optJSONArray("countries") ?: continue
                    for (i in 0 until cs.length()) colors[cs.optString(i)] = col
                }
            } else {
                val arr = sl.optJSONArray("mapCountries")
                val col = theme.color(e.optString("dotColor", "#FF3B30"), Color.RED)
                if (arr != null) for (i in 0 until arr.length()) colors[arr.optString(i)] = col
            }
            WorldMapView(this, e, theme, colors).also { mv ->
                scalers += { s -> mv.scale = s; mv.invalidate() }
            }
        }
        "calendar" -> CalendarGridView(this, false).also { cv ->
            cv.textColor = theme.color(e.optString("color", "@text"), Color.WHITE)
            cv.accentColor = theme.color(e.optString("accentColor", "@accent"), Color.YELLOW)
            cv.mutedColor = theme.color("@muted", Color.GRAY)
            cv.typeface = Fonts.of(e.optString("font", "sans"), false)
            val size = e.optDouble("size", 24.0).toFloat()
            scalers += { s -> cv.baseSize = size * s }
            cv.setOnClickListener { if (!settingsOpened) startActivity(Intent(this, CalendarActivity::class.java)) }
            calendarViews += cv
        }
        "events" -> textView(e, theme, scalers, "@text", multiLine = true, fit = true).also { tv ->
            tv.gravity = Gravity.TOP or when (e.optString("align", "left")) {
                "center" -> Gravity.CENTER_HORIZONTAL
                "right" -> Gravity.END
                else -> Gravity.START
            }
            tv.setOnClickListener { if (!settingsOpened) startActivity(Intent(this, CalendarActivity::class.java)) }
            eventViews += tv to e
        }
        "note" -> ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            val f = NoteActivity.noteFile(this@MainActivity)
            if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { setImageBitmap(it) }
            setOnClickListener { if (!settingsOpened) startActivity(Intent(this@MainActivity, NoteActivity::class.java)) }
        }
        "line" -> View(this).apply { setBackgroundColor(theme.color(e.optString("color", "@accent"), Color.WHITE)) }
        "icon", "image" -> decodeDataUrl(e.optString("png", ""))?.let { bmp ->
            ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = if (e.optString("fit") == "cover") ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            }
        }
        "prayers" -> PrayerListView(this, e, theme).also { pv ->
            prayerLists += pv
            scalers += { s -> pv.applyScale(s) }
        }
        else -> null
    }

    /** fit = true: uzun yazı kutuya sığsın diye küçülür (ayetler için) */
    private fun textView(
        e: JSONObject, theme: Theme, scalers: ArrayList<(Float) -> Unit>, defColor: String,
        multiLine: Boolean = false, fit: Boolean = false
    ): TextView {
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
        scalers += { s ->
            val max = (size * s).roundToInt().coerceAtLeast(2)
            if (fit) {
                tv.setAutoSizeTextTypeUniformWithConfiguration(
                    minOf((10 * s).roundToInt().coerceAtLeast(1), max - 1), max, 1, TypedValue.COMPLEX_UNIT_PX
                )
            } else {
                tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s)
            }
        }
        return tv
    }

    private fun clockText(now: LocalDateTime, e: JSONObject, page: DesignLayout, secColor: Int): CharSequence {
        val sb = SpannableStringBuilder(now.format(clockFmt))
        val secSize = e.optDouble("secondsSize", 0.0).toFloat()
        if (secSize > 0f) {
            val start = sb.length
            sb.append(" ").append(now.format(secFmt))
            val px = (secSize * page.scale.coerceAtLeast(0.01f)).roundToInt().coerceAtLeast(1)
            sb.setSpan(AbsoluteSizeSpan(px), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(secColor), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }

    // ---------- Slayt gösterisi ----------

    /** Vakte yakınsa ya da ezan okunuyorsa namaz ekranı sabit kalır */
    private fun locked(): Boolean {
        if (AdhanService.isPlaying) return true
        val now = LocalDateTime.now(zone)
        val before = slides.optInt("lockBefore", 15).toLong()
        val after = slides.optInt("lockAfter", 10).toLong()
        for (d in listOf(now.toLocalDate(), now.toLocalDate().plusDays(1))) {
            val day = days[d] ?: continue
            for ((i, t) in day.times.withIndex()) {
                if (i == 1) continue // Güneş
                val at = d.atTime(t)
                val mins = Duration.between(now, at).toMinutes()
                if (now.isBefore(at) && mins < before) return true
                if (!now.isBefore(at) && Duration.between(at, now).toMinutes() < after) return true
            }
        }
        return false
    }

    // ---------- Takvim ----------

    private fun maybeReloadCalendar() {
        val url = settings.calendarUrl
        if (url.isBlank() || calLoading) return
        val now = System.currentTimeMillis()
        if (now - lastCalAttempt < 30 * 60_000L) return
        lastCalAttempt = now
        calLoading = true
        executor.execute {
            try {
                CalendarStore.fetch(this, url)
            } catch (e: Exception) {
                // İnternet yoksa kayıtlı takvim kullanılır
            }
            runOnUiThread {
                calLoading = false
                updateCalendarViews()
            }
        }
    }

    private fun updateCalendarViews() {
        if (calendarViews.isEmpty() && eventViews.isEmpty()) return
        val today = LocalDate.now(zone)
        if (calendarViews.isNotEmpty()) {
            val ym = YearMonth.from(today)
            val evs = CalendarStore.events(this, ym.atDay(1).minusDays(7), ym.atEndOfMonth().plusDays(8))
            calendarViews.forEach {
                it.month = ym
                it.events = evs
            }
        }
        if (eventViews.isEmpty()) return
        val now = LocalDateTime.now(zone)
        val tf = DateTimeFormatter.ofPattern("HH:mm")
        val df = DateTimeFormatter.ofPattern("d MMM EEE", tr)
        for ((tv, e) in eventViews) {
            val days = e.optInt("days", 7).coerceIn(1, 60)
            val max = e.optInt("maxItems", 5).coerceIn(1, 30)
            val accent = theme0Color(e.optString("accentColor", "@accent"))
            val list = CalendarStore.events(this, today, today.plusDays(days.toLong()))
                .filter { ev -> if (ev.allDay) ev.end.toLocalDate() > today else (if (ev.end > ev.start) ev.end else ev.start) > now }
                .take(max)
            val sb = SpannableStringBuilder()
            if (list.isEmpty()) sb.append("Yaklaşan etkinlik yok")
            for (ev in list) {
                val d = ev.start.toLocalDate()
                val dayLabel = when {
                    !d.isAfter(today) -> "Bugün"
                    d == today.plusDays(1) -> "Yarın"
                    else -> d.format(df)
                }
                val time = if (ev.allDay) "" else " " + ev.start.format(tf)
                val soon = !ev.allDay && !ev.start.isAfter(now.plusMinutes(15)) && (if (ev.end > ev.start) ev.end else ev.start.plusMinutes(1)) > now
                if (sb.isNotEmpty()) sb.append("\n")
                val st = sb.length
                sb.append(dayLabel).append(time)
                sb.setSpan(ForegroundColorSpan(accent), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val ts = sb.length
                sb.append("  ").append(ev.title)
                if (soon) {
                    sb.setSpan(ForegroundColorSpan(accent), ts, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sb.setSpan(StyleSpan(Typeface.BOLD), ts, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            tv.text = sb
        }
    }

    private var paletteCache: Theme? = null
    private fun theme0Color(v: String): Int {
        val t = paletteCache ?: Theme.load(this, "landscape").also { paletteCache = it }
        return t.color(v, Color.YELLOW)
    }

    // ---------- Gece karartma ----------

    private fun inNight(): Boolean {
        if (!settings.nightEnabled) return false
        val now = LocalDateTime.now(zone)
        val today = now.toLocalDate()
        for (d in listOf(today.minusDays(1), today)) {
            val isha = days[d]?.times?.getOrNull(5) ?: continue
            val imsak = days[d.plusDays(1)]?.times?.getOrNull(0) ?: continue
            val start = d.atTime(isha).plusMinutes(settings.nightAfterIsha.toLong())
            val end = d.plusDays(1).atTime(imsak).minusMinutes(settings.nightBeforeImsak.toLong())
            if (end.isAfter(start) && !now.isBefore(start) && now.isBefore(end)) return true
        }
        return false
    }

    private fun updateNight() {
        val want = built && inNight() && System.currentTimeMillis() > wakeUntil && !AdhanService.isPlaying
        if (want == dimmed) return
        dimmed = want
        val lp = window.attributes
        if (want) {
            if (showingSlide) showPrayer()
            val level = settings.nightLevel.coerceIn(1, 100) / 100f
            lp.screenBrightness = 0.01f
            dimOverlay?.alpha = ((1f - level) * 0.92f).coerceIn(0f, 0.95f)
            dimOverlay?.visibility = View.VISIBLE
        } else {
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            dimOverlay?.visibility = View.GONE
        }
        window.attributes = lp
        if (!want) { appliedBright = -1f; applyAutoBright() }
    }

    // ---------- Vakit çıkıyor uyarısı ----------
    private fun checkWarn() {
        val wv = warnView ?: return
        if (!settings.warnEnabled) { wv.visibility = View.GONE; return }
        val now = LocalDateTime.now(zone)
        val today = now.toLocalDate()
        val on = settings.warnPrayers.split(",").map { it.trim() == "1" }
        var found: Pair<String, Long>? = null
        var key = ""
        for (d in listOf(today.minusDays(1), today)) {
            val t = days[d]?.times ?: continue
            for (i in 0 until 6) {
                if (i == 1 || !on.getOrElse(i) { true }) continue // Güneş bir namaz değil
                val start = d.atTime(t[i])
                val end = when (i) {
                    0 -> d.atTime(t[1]) // sabah namazı güneş doğunca çıkar
                    5 -> days[d.plusDays(1)]?.times?.getOrNull(0)?.let { d.plusDays(1).atTime(it) } ?: continue
                    else -> d.atTime(t[i + 1])
                }
                if (now.isBefore(start) || !now.isBefore(end)) continue
                val left = Duration.between(now, end).toMinutes() + 1
                if (left <= settings.warnMinutes) { found = Names.PRAYERS[i] to left; key = "$d-$i" }
            }
        }
        if (found == null) { wv.visibility = View.GONE; warnKey = ""; return }
        if (key != warnKey) { // yeni uyarı: ses çal
            warnKey = key
            playWarnSound()
        }
        if (warnDismissed == key) { wv.visibility = View.GONE; return }
        val (name, left) = found
        val vakit = if (name == "İmsak") "Sabah" else name
        wv.text = "⏳ $vakit namazının çıkmasına\n$left dakika kaldı\n\nKılmadıysan şimdi kıl 🤲\n\n(kapatmak için dokun)"
        if (showingSlide) showPrayer()
        wakeUntil = System.currentTimeMillis() + 60_000L
        wv.visibility = View.VISIBLE
    }

    private fun playWarnSound() {
        try {
            when (settings.warnSound) {
                "beep" -> android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 90).apply {
                    startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 1500)
                    handler.postDelayed({ release() }, 2000)
                }
                "notify" -> android.media.RingtoneManager.getRingtone(
                    this, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                )?.play()
            }
        } catch (e: Exception) {
        }
    }

    // ---------- Otomatik parlaklık (ışık sensörü) ----------
    private var lux = -1f
    private var appliedBright = -1f
    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(ev: SensorEvent) {
            val v = ev.values.getOrNull(0) ?: return
            lux = if (lux < 0) v else lux * 0.85f + v * 0.15f // ani değişimleri yumuşat
            applyAutoBright()
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    private fun startLightSensor() {
        if (!settings.autoBright) return
        val sm = getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (s == null) {
            Toast.makeText(this, "Bu tablette ışık sensörü yok, otomatik parlaklık çalışmaz", Toast.LENGTH_LONG).show()
            return
        }
        sm.registerListener(lightListener, s, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun stopLightSensor() {
        getSystemService(SensorManager::class.java)?.unregisterListener(lightListener)
    }

    private fun applyAutoBright() {
        if (!settings.autoBright || dimmed || lux < 0) return
        // 0 lux (karanlık oda) -> en düşük, ~1000 lux (gün ışığı) -> en yüksek
        val f = (Math.log10(lux + 1.0) / 3.0).toFloat().coerceIn(0f, 1f)
        val lo = settings.autoMin / 100f
        val hi = maxOf(settings.autoMax / 100f, lo)
        val target = (lo + (hi - lo) * f).coerceIn(0.01f, 1f)
        if (appliedBright >= 0 && abs(target - appliedBright) < 0.03f) return
        appliedBright = target
        val lp = window.attributes
        lp.screenBrightness = target
        window.attributes = lp
    }

    private fun stepSlides() {
        if (!built || slideItems.isEmpty()) return
        val now = System.currentTimeMillis()
        if (locked()) {
            if (showingSlide) showPrayer()
            return
        }
        if (now < pageUntil) return
        if (slides.optJSONArray("order") != null) {
            // Namaz ekranı kaç sayfada bir gelsin (0 = sadece vakit yaklaşınca)
            val every = slides.optInt("prayerEvery", 1)
            if (showingSlide && every > 0 && pagesShown >= every) showPrayer() else showNextSlide()
            return
        }
        if (showingSlide) {
            // "Arka arkaya" seçiliyse resimden sonra araya namaz ekranı girmeden ayet gelir
            val chain = slides.optString("ayahStyle", "separate") == "chain" &&
                lastItem != AYAH && lastItem != CUSTOM && lastItem != MAP && lastItem != CAL &&
                slideItems.isNotEmpty() && slideItems[slideIdx % slideItems.size] == AYAH
            if (chain) showNextSlide() else showPrayer()
        } else {
            showNextSlide()
        }
    }

    private fun showPrayer() {
        showingSlide = false
        pagesShown = 0
        imagePage?.visibility = View.GONE
        imagePage?.setImageDrawable(null)
        ayahPage?.visibility = View.INVISIBLE
        customPage?.visibility = View.INVISIBLE
        mapPage?.visibility = View.INVISIBLE
        calPage?.visibility = View.INVISIBLE
        prayerPage?.let { fadeIn(it) }
        pageUntil = System.currentTimeMillis() + slides.optInt("prayerSec", 30).coerceAtLeast(5) * 1000L
    }

    private fun showNextSlide() {
        if (slideItems.isEmpty()) return
        val idx = ((slideIdx % slideItems.size) + slideItems.size) % slideItems.size
        val item = slideItems[idx]
        slideIdx = idx + 1
        pagesShown++
        lastItem = item
        val target: View? = if (item == CUSTOM) {
            customPage
        } else if (item == MAP) {
            mapPage
        } else if (item == CAL) {
            calPage
        } else if (item == AYAH) {
            setAyah()
            if (ayahOnImage && slideImages.isNotEmpty()) {
                val f = File(SlideStore.dir(this), slideImages[photoIdx % slideImages.size])
                photoIdx++
                ayahPhoto?.setImageBitmap(
                    try {
                        BitmapFactory.decodeFile(f.path)
                    } catch (e: Throwable) {
                        null
                    }
                )
            }
            ayahPage
        } else {
            val f = File(SlideStore.dir(this), item)
            val bmp = try {
                BitmapFactory.decodeFile(f.path)
            } catch (e: Throwable) {
                null
            }
            if (bmp == null) {
                null
            } else {
                imagePage?.setImageBitmap(bmp)
                imagePage
            }
        }
        if (target == null) {
            pageUntil = 0L // bu öğe açılamadı, sıradakine geç
            return
        }
        showingSlide = true
        prayerPage?.visibility = View.INVISIBLE
        if (target !== ayahPage) ayahPage?.visibility = View.INVISIBLE
        if (target !== customPage) customPage?.visibility = View.INVISIBLE
        if (target !== mapPage) mapPage?.visibility = View.INVISIBLE
        if (target !== calPage) calPage?.visibility = View.INVISIBLE
        if (target !== imagePage) imagePage?.visibility = View.GONE
        fadeIn(target)
        val base = slides.optInt("slideSec", 15)
        val sec = slideSecs.getOrNull(idx) ?: when (item) {
            AYAH -> slides.optInt("ayahSec", base)
            CUSTOM -> slides.optInt("customSec", base)
            MAP -> slides.optInt("mapSec", base)
            CAL -> slides.optInt("calSec", base)
            else -> slides.optInt("imageSec", base)
        }
        pageUntil = System.currentTimeMillis() + sec.coerceAtLeast(3) * 1000L
    }

    /** Sıradaki ayeti yazar. Sıra uygulama kapansa da kaldığı yerden devam eder. */
    private fun setAyah() {
        if (ayahList.length() == 0) return
        val p = getSharedPreferences("slides_state", MODE_PRIVATE)
        val idx = p.getInt("ayah_idx", 0)
        val a = ayahList.optJSONObject(idx % ayahList.length()) ?: return
        p.edit().putInt("ayah_idx", idx + 1).apply()
        ayahArViews.forEach { it.text = a.optString("ar") }
        ayahTrViews.forEach { it.text = a.optString("tr") }
        ayahRefViews.forEach { it.text = a.optString("ref") }
    }

    private fun fadeIn(v: View) {
        v.alpha = 0f
        v.visibility = View.VISIBLE
        v.animate().alpha(1f).setDuration(600).start()
    }

    // ---------- Her saniye ----------

    private fun render() {
        if (!built) return
        val now = LocalDateTime.now(zone)
        for ((tv, e, page) in clocks) {
            val secColor = (tv.tag as? Int) ?: Color.GRAY
            tv.text = clockText(now, e, page, secColor)
        }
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

    companion object {
        private const val AYAH = "@ayah"
        private const val CUSTOM = "@custom"
        private const val MAP = "@map"
        private const val CAL = "@cal"
    }
}
