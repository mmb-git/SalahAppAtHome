package org.byctech.namaz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import org.json.JSONObject
import kotlin.math.sin

/** Dünya haritası: gidilen ülkeler boyanır, üzerlerinde kırmızı nokta yanıp söner. */
class WorldMapView(
    context: Context,
    cfg: JSONObject,
    theme: Theme,
    private val visited: Set<String>
) : View(context) {

    private class Country(val iso: String, val label: PointF, val path: Path)

    private val land = theme.color(cfg.optString("landColor", "#3A4A44"), Color.DKGRAY)
    private val visitedFill = theme.color(cfg.optString("visitedColor", "@accent"), Color.YELLOW)
    private val border = theme.color(cfg.optString("borderColor", "@bg"), Color.BLACK)
    private val dot = theme.color(cfg.optString("dotColor", "#FF3B30"), Color.RED)
    private val dotSize = cfg.optDouble("dotSize", 9.0).toFloat()
    private val fillVisited = cfg.optBoolean("fillVisited", true)
    private val zoomVisited = cfg.optBoolean("zoomVisited", true)
    private val ocean = theme.color(cfg.optString("oceanColor", "#0E2438"), Color.rgb(14, 36, 56))
    private val showGrid = cfg.optBoolean("grid", true)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val oceanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    var scale = 1f

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val countries = load(context)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0 || countries.isEmpty()) return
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
            dotPaint.color = dot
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
