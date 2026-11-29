package org.byctech.namaz

import android.content.Context
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Bir günün vakitleri. times: İmsak, Güneş, Öğle, İkindi, Akşam, Yatsı */
data class DayTimes(
    val date: LocalDate,
    val times: List<LocalTime>,
    val hijriDay: Int,
    val hijriMonth: Int,
    val hijriYear: Int
)

/**
 * Vakitleri Aladhan API'den aylık çeker ve cihaza kaydeder.
 * İnternet yoksa kayıtlı ay kullanılır.
 */
class PrayerRepository(context: Context, settings: AppSettings) {

    private val prefs = context.getSharedPreferences("prayer_cache", Context.MODE_PRIVATE)
    private val dateFmt = DateTimeFormatter.ofPattern("dd-MM-yyyy")
    private val lat = settings.lat
    private val lon = settings.lon
    private val method = settings.method
    private val offsets = settings.offsets

    fun cachedMonth(ym: YearMonth): Map<LocalDate, DayTimes>? {
        val body = prefs.getString(key(ym), null) ?: return null
        return try {
            parse(body)
        } catch (e: Exception) {
            null
        }
    }

    /** Ağ isteği yapar, ana thread'de çağırma. */
    fun fetchMonth(ym: YearMonth): Map<LocalDate, DayTimes> {
        val url = URL(
            "https://api.aladhan.com/v1/calendar/${ym.year}/${ym.monthValue}" +
                "?latitude=$lat&longitude=$lon&method=$method" +
                "&timezonestring=${ZoneId.systemDefault().id}"
        )
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val parsed = parse(body) // bozuk cevabı kaydetmemek için önce parse et
            prefs.edit().putString(key(ym), body).apply()
            return parsed
        } finally {
            conn.disconnect()
        }
    }

    /** Konum ya da yöntem değişince eski kayıt kullanılmasın diye anahtarda var */
    private fun key(ym: YearMonth) = "month_${ym}_${lat}_${lon}_$method"

    private fun parse(body: String): Map<LocalDate, DayTimes> {
        val data = JSONObject(body).getJSONArray("data")
        val result = HashMap<LocalDate, DayTimes>()
        for (i in 0 until data.length()) {
            val day = data.getJSONObject(i)
            val timings = day.getJSONObject("timings")
            val dateObj = day.getJSONObject("date")
            val date = LocalDate.parse(dateObj.getJSONObject("gregorian").getString("date"), dateFmt)
            val hijri = dateObj.getJSONObject("hijri")
            val times = KEYS.mapIndexed { idx, k ->
                parseTime(timings.getString(k)).plusMinutes(offsets[idx].toLong())
            }
            result[date] = DayTimes(
                date = date,
                times = times,
                hijriDay = hijri.getString("day").toInt(),
                hijriMonth = hijri.getJSONObject("month").getInt("number"),
                hijriYear = hijri.getString("year").toInt()
            )
        }
        return result
    }

    /** "06:13 (CET)" -> 06:13 */
    private fun parseTime(s: String): LocalTime = LocalTime.parse(s.trim().substring(0, 5))

    companion object {
        private val KEYS = listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
    }
}
