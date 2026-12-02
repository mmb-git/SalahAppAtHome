package org.byctech.namaz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin
import kotlin.math.tan

/** Dünya haritası: gidilen ülkeler boyanır, üzerlerinde kırmızı nokta yanıp söner. */
class WorldMapView(
    context: Context,
    cfg: JSONObject,
    theme: Theme,
    private val colors: Map<String, Int>
) : View(context) {

    private class Country(val iso: String, val label: PointF, val path: Path)

    private val land = theme.color(cfg.optString("landColor", "#3A4A44"), Color.DKGRAY)
    private val visitedFill = theme.color(cfg.optString("visitedColor", "@accent"), Color.YELLOW)
    private val border = theme.color(cfg.optString("borderColor", "@bg"), Color.BLACK)
    private val visited: Set<String> = colors.keys
    private val dot = theme.color(cfg.optString("dotColor", "#FF3B30"), Color.RED)
    private val dotSize = cfg.optDouble("dotSize", 9.0).toFloat()
    private val fillVisited = cfg.optBoolean("fillVisited", true)
    private val zoomVisited = cfg.optBoolean("zoomVisited", true)
    private val ocean = theme.color(cfg.optString("oceanColor", "#0E2438"), Color.rgb(14, 36, 56))
    private val showGrid = cfg.optBoolean("grid", true)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val oceanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    var scale = 1f

    /** vector = kendi çizimimiz; osm / voyager / dark = internetten gerçek harita (OpenStreetMap) */
    private val style = cfg.optString("style", "vector")
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val attrPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val countries = load(context)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0 || countries.isEmpty()) return
        if (style != "vector") {
            drawTiles(canvas, w, h)
            return
        }
        // Görünen alan: tüm dünya ya da gidilen ülkeleri kapsayan bölge (yakınlaştırma)
        val area = viewArea()
        val s = maxOf(w / area.width(), h / area.height())
        val ox = w / 2 - area.centerX() * s
        val oy = h / 2 - area.centerY() * s

        oceanPaint.color = ocean
        canvas.drawRoundRect(0f, 0f, w, h, 18f * scale, 18f * scale, oceanPaint)
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        if (showGrid) {
            gridPaint.color = Color.argb(28, 255, 255, 255)
            gridPaint.strokeWidth = 1f
            var lon = 0f
            while (lon <= MAP_W) { val x = ox + lon * s; canvas.drawLine(x, 0f, x, h, gridPaint); lon += 15f }
            var lat = 4f
            while (lat <= MAP_H) { val y = oy + lat * s; canvas.drawLine(0f, y, w, y, gridPaint); lat += 15f }
        }
        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)
        strokePaint.color = border
        strokePaint.strokeWidth = 0.8f / s
        for (c in countries) {
            fillPaint.color = if (fillVisited && c.iso in visited) visitedFill else land
            canvas.drawPath(c.path, fillPaint)
            canvas.drawPath(c.path, strokePaint)
        }
        canvas.restore()

        // Yanıp sönen noktalar
        val phase = (SystemClock.uptimeMillis() % 1600L) / 1600f
        val r = dotSize * scale
        var any = false
        for (c in countries) {
            if (c.iso !in visited) continue
            any = true
            val x = ox + c.label.x * s
            val y = oy + c.label.y * s
            dotPaint.color = colors[c.iso] ?: dot
            dotPaint.alpha = ((1f - phase) * 160).toInt()
            canvas.drawCircle(x, y, r * (1f + 1.8f * phase), dotPaint)
            dotPaint.alpha = (190 + 65 * sin(phase * 2 * Math.PI)).toInt().coerceIn(0, 255)
            canvas.drawCircle(x, y, r, dotPaint)
            dotPaint.color = Color.WHITE
            dotPaint.alpha = 220
            canvas.drawCircle(x, y, r * 0.35f, dotPaint)
        }
        canvas.restore()
        if (any && isShown) postInvalidateDelayed(40)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) invalidate()
    }

    // ---------- Gerçek harita (döşeme / tile) ----------
    private fun mx(lon: Double) = (lon + 180.0) / 360.0
    private fun my(lat: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        return (1.0 - ln(tan(r) + 1.0 / Math.cos(r)) / PI) / 2.0
    }

    private fun drawTiles(canvas: Canvas, w: Float, h: Float) {
        val area = viewArea()
        val x0 = mx(area.left - 180.0); val x1 = mx(area.right - 180.0)
        val y0 = my(84.0 - area.top); val y1 = my(84.0 - area.bottom)
        val s = maxOf(w / (x1 - x0), h / (y1 - y0)) // ekran pikseli / dünya birimi
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val z = ceil(log2(s / 256.0)).toInt().coerceIn(1, 9)
        val n = 1 shl z
        val tile = (s / n).toFloat() // bir döşemenin ekrandaki boyu

        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.drawColor(ocean)
        val txA = floor((cx - w / 2 / s) * n).toInt(); val txB = floor((cx + w / 2 / s) * n).toInt()
        val tyA = floor((cy - h / 2 / s) * n).toInt().coerceAtLeast(0); val tyB = floor((cy + h / 2 / s) * n).toInt().coerceAtMost(n - 1)
        val dst = RectF()
        for (ty in tyA..tyB) for (tx in txA..txB) {
            val bmp = tileBitmap(z, ((tx % n) + n) % n, ty) ?: continue
            val left = (w / 2 + (tx.toDouble() / n - cx) * s).toFloat()
            val top = (h / 2 + (ty.toDouble() / n - cy) * s).toFloat()
            dst.set(left, top, left + tile + 0.5f, top + tile + 0.5f)
            canvas.drawBitmap(bmp, null, dst, tilePaint)
        }
        // Noktalar
        val phase = (SystemClock.uptimeMillis() % 1600L) / 1600f
        val r = dotSize * scale
        var any = false
        for (c in countries) {
            if (c.iso !in visited) continue
            any = true
            val x = (w / 2 + (mx(c.label.x - 180.0) - cx) * s).toFloat()
            val y = (h / 2 + (my(84.0 - c.label.y) - cy) * s).toFloat()
            dotPaint.color = colors[c.iso] ?: dot
            dotPaint.alpha = ((1f - phase) * 160).toInt()
            canvas.drawCircle(x, y, r * (1f + 1.8f * phase), dotPaint)
            dotPaint.alpha = 235
            canvas.drawCircle(x, y, r, dotPaint)
            dotPaint.color = Color.WHITE
            dotPaint.alpha = 220
            canvas.drawCircle(x, y, r * 0.35f, dotPaint)
        }
        // Lisans gereği kaynak yazısı
        attrPaint.textSize = 11f * scale.coerceAtLeast(1f)
        val attr = if (style == "osm") "© OpenStreetMap" else "© OpenStreetMap © CARTO"
        val tw = attrPaint.measureText(attr)
        attrPaint.color = Color.argb(150, 255, 255, 255)
        canvas.drawRect(w - tw - 12, h - attrPaint.textSize - 8, w, h, attrPaint)
        attrPaint.color = Color.DKGRAY
        canvas.drawText(attr, w - tw - 6, h - 6, attrPaint)
        canvas.restore()
        if (isShown && (any || pending.isNotEmpty())) postInvalidateDelayed(if (any) 40 else 300)
    }

    private fun tileUrl(z: Int, x: Int, y: Int) = when (style) {
        "dark" -> "https://basemaps.cartocdn.com/dark_all/$z/$x/$y.png"
        "voyager" -> "https://basemaps.cartocdn.com/rastertiles/voyager/$z/$x/$y.png"
        else -> "https://tile.openstreetmap.org/$z/$x/$y.png"
    }

    private fun tileBitmap(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$style/$z/$x/$y"
        synchronized(memCache) { memCache[key] }?.let { return it }
        val file = File(context.filesDir, "tiles/$key.png")
        if (file.exists()) {
            val b = try { BitmapFactory.decodeFile(file.path) } catch (e: Throwable) { null }
            if (b != null) { putMem(key, b); return b }
        }
        if (pending.add(key)) {
            val url = tileUrl(z, x, y)
            pool.execute {
                try {
                    val conn = URL(url).openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "Byctech-NamazEkrani/1.0 (github.com/mmb-git/SalahAppAtHome)")
                    conn.connectTimeout = 15_000; conn.readTimeout = 15_000
                    val bytes = conn.inputStream.use { it.readBytes() }
                    conn.disconnect()
                    file.parentFile?.mkdirs()
                    file.writeBytes(bytes) // bir kez indirilir, sonra internetsiz de görünür
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { putMem(key, it) }
                } catch (e: Exception) {
                } finally {
                    pending.remove(key)
                    postInvalidate()
                }
            }
        }
        return null
    }

    private fun viewArea(): RectF {
        val all = RectF(0f, 0f, MAP_W, MAP_H)
        val ar = if (height > 0) width.toFloat() / height else 2f
        val b = RectF()
        var first = true
        if (zoomVisited) for (c in countries) {
            if (c.iso !in visited) continue
            val r = RectF(c.label.x - 12f, c.label.y - 9f, c.label.x + 12f, c.label.y + 9f)
            if (first) { b.set(r); first = false } else b.union(r)
        }
        if (first) b.set(all)
        var vw = maxOf(b.width() * (if (first) 1f else 1.3f), 40f)
        var vh = maxOf(b.height() * (if (first) 1f else 1.3f), 25f)
        // Ekranı tamamen doldur (boş kenar kalmasın)
        if (vw / vh < ar) vw = vh * ar else vh = vw / ar
        vw = minOf(vw, MAP_W); vh = minOf(vh, MAP_H)
        val l = (b.centerX() - vw / 2).coerceIn(0f, MAP_W - vw)
        val t = (b.centerY() - vh / 2).coerceIn(0f, MAP_H - vh)
        return RectF(l, t, l + vw, t + vh)
    }

    companion object {
        private const val MAP_W = 360f
        private const val MAP_H = 142f // 84°K ile 58°G arası (Antarktika yok)

        @Volatile
        private var cache: List<Country>? = null
        private val pool = Executors.newFixedThreadPool(2)
        private val pending: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
        private val memCache = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 80
        }
        private fun putMem(k: String, b: Bitmap) = synchronized(memCache) { memCache[k] = b }

        private fun load(c: Context): List<Country> {
            cache?.let { return it }
            val list = ArrayList<Country>()
            try {
                val js = c.assets.open("world.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(js.substringAfter("=").trim().removeSuffix(";"))
                val arr = json.getJSONArray("c")
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = Path()
                    val rings = o.getJSONArray("p")
                    for (r in 0 until rings.length()) {
                        val ring = rings.getJSONArray(r)
                        var k = 0
                        while (k + 1 < ring.length()) {
                            val x = (ring.getDouble(k) + 180.0).toFloat()
                            val y = (84.0 - ring.getDouble(k + 1)).toFloat()
                            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            k += 2
                        }
                        path.close()
                    }
                    val l = o.getJSONArray("l")
                    list += Country(
                        o.getString("i"),
                        PointF((l.getDouble(0) + 180.0).toFloat(), (84.0 - l.getDouble(1)).toFloat()),
                        path
                    )
                }
            } catch (e: Exception) {
            }
            cache = list
            return list
        }
    }
}
