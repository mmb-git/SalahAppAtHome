package org.byctech.namaz

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

/** Takvimdeki bir etkinlik (cihaz saatine çevrilmiş). allDay ise end hariç tutulan gündür. */
data class CalEvent(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean
)

/**
 * Google Takvim'in "iCal biçiminde gizli adres"ini (.ics) indirir, saklar ve okur.
 * Tekrarlanan etkinlikler (günlük, haftalık, aylık, yıllık) desteklenir.
 */
object CalendarStore {

    private class Master(
        val uid: String,
        val title: String,
        val start: LocalDateTime,
        val duration: Duration,
        val allDay: Boolean,
        val zone: ZoneId,
        val rrule: Map<String, String>?,
        val exdates: List<ZonedDateTime>,
        val recurrenceId: ZonedDateTime?
    )

    @Volatile
    private var masters: List<Master>? = null

    private fun file(c: Context) = File(c.filesDir, "calendar.ics")

    /** İndirir, okunabiliyorsa kaydeder. Etkinlik sayısını döner. Ağ isteği: ana thread'de çağırma. */
    fun fetch(c: Context, rawUrl: String): Int {
        val text = download(rawUrl)
        val parsed = parse(text)
        file(c).writeText(text, Charsets.UTF_8)
        masters = parsed
        return parsed.size
    }

    fun download(rawUrl: String): String {
        val url = rawUrl.trim().replaceFirst(Regex("^webcal://", RegexOption.IGNORE_CASE), "https://")
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (!body.contains("BEGIN:VCALENDAR")) throw IOException("Bu adres bir takvim (.ics) değil")
            return body
        } finally {
            conn.disconnect()
        }
    }

    fun clear(c: Context) {
        file(c).delete()
        masters = emptyList()
    }

    private fun loaded(c: Context): List<Master> {
        masters?.let { return it }
        val f = file(c)
        val list = try {
            if (f.exists()) parse(f.readText(Charsets.UTF_8)) else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        masters = list
        return list
    }

    /** from (dahil) ile to (hariç) arasındaki günlere değen etkinlikler, sıralı */
    fun events(c: Context, from: LocalDate, to: LocalDate): List<CalEvent> =
        expandAll(loaded(c), from, to)

    /** Test için: metinden etkinlik sayısı (önümüzdeki 60 gün) */
    fun countUpcoming(text: String): Int {
        val today = LocalDate.now()
        return expandAll(parse(text), today, today.plusDays(60)).size
    }

    // ---------- Okuma ----------

    private fun parse(text: String): List<Master> {
        val unfolded = text.replace("\r\n", "\n").replace("\r", "\n").replace(Regex("\n[ \t]"), "")
        val out = ArrayList<Master>()
        var props: MutableList<Triple<String, Map<String, String>, String>>? = null
        for (line in unfolded.split("\n")) {
            if (line == "BEGIN:VEVENT") {
                props = ArrayList()
                continue
            }
            if (line == "END:VEVENT") {
                props?.let { p -> toMaster(p)?.let { out += it } }
                props = null
                continue
            }
            val p = props ?: continue
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val head = line.substring(0, colon)
            val value = line.substring(colon + 1)
            val parts = head.split(';')
            val params = HashMap<String, String>()
            for (i in 1 until parts.size) {
                val eq = parts[i].indexOf('=')
                if (eq > 0) params[parts[i].substring(0, eq).uppercase()] = parts[i].substring(eq + 1).trim('"')
            }
            p += Triple(parts[0].uppercase(), params, value)
        }
        return out
    }

    private fun toMaster(p: List<Triple<String, Map<String, String>, String>>): Master? {
        fun first(name: String) = p.firstOrNull { it.first == name }
        if (first("STATUS")?.third?.uppercase() == "CANCELLED") return null
        val ds = first("DTSTART") ?: return null
        val start = parseDt(ds.second, ds.third) ?: return null
        val allDay = ds.second["VALUE"] == "DATE" || ds.third.trim().length == 8
        val de = first("DTEND")
        val endZ = de?.let { parseDt(it.second, it.third) }
        val duration = when {
            endZ != null -> Duration.between(start, endZ.withZoneSameInstant(start.zone))
            allDay -> Duration.ofDays(1)
            else -> parseDuration(first("DURATION")?.third) ?: Duration.ZERO
        }.let { if (it.isNegative) Duration.ZERO else it }
        val rrule = first("RRULE")?.third?.split(';')?.mapNotNull {
            val eq = it.indexOf('=')
            if (eq > 0) it.substring(0, eq).uppercase() to it.substring(eq + 1) else null
        }?.toMap()
        val ex = ArrayList<ZonedDateTime>()
        p.filter { it.first == "EXDATE" }.forEach { e ->
            e.third.split(',').forEach { v -> parseDt(e.second, v)?.let { ex += it } }
        }
        val rid = first("RECURRENCE-ID")?.let { parseDt(it.second, it.third) }
        return Master(
            uid = first("UID")?.third ?: "",
            title = unescape(first("SUMMARY")?.third ?: "(Başlıksız)"),
            start = start.toLocalDateTime(),
            duration = duration,
            allDay = allDay,
            zone = start.zone,
            rrule = rrule,
            exdates = ex,
            recurrenceId = rid
        )
    }

    private val sys: ZoneId get() = ZoneId.systemDefault()

    private fun parseDt(params: Map<String, String>, raw: String): ZonedDateTime? {
        val v = raw.trim()
        return try {
            if (params["VALUE"] == "DATE" || v.length == 8) {
                LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay(sys)
            } else {
                val ldt = LocalDateTime.parse(v.removeSuffix("Z").take(15), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss"))
                when {
                    v.endsWith("Z") -> ldt.atZone(ZoneOffset.UTC)
                    params["TZID"] != null -> ldt.atZone(
                        try {
                            ZoneId.of(params["TZID"])
                        } catch (e: Exception) {
                            sys
                        }
                    )
                    else -> ldt.atZone(sys)
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** "PT1H30M", "P1D" gibi */
    private fun parseDuration(s: String?): Duration? = try {
        if (s == null) null else Duration.parse(s.replace(Regex("P(\\d+)W")) { "P${it.groupValues[1].toInt() * 7}D" })
    } catch (e: Exception) {
        null
    }

    private fun unescape(s: String) = s.replace("\\n", " ").replace("\\N", " ")
        .replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\").trim()

    // ---------- Tekrarları açma ----------

    private fun expandAll(list: List<Master>, from: LocalDate, to: LocalDate): List<CalEvent> {
        val overrides = HashMap<String, MutableList<ZonedDateTime>>()
        list.forEach { m -> m.recurrenceId?.let { overrides.getOrPut(m.uid) { ArrayList() } += it } }
        val fromT = from.atStartOfDay()
        val toT = to.atStartOfDay()
        val out = ArrayList<CalEvent>()
        for (m in list) {
            val skip = HashSet<LocalDateTime>()
            m.exdates.forEach { skip += it.withZoneSameInstant(m.zone).toLocalDateTime() }
            if (m.recurrenceId == null) {
                overrides[m.uid]?.forEach { skip += it.withZoneSameInstant(m.zone).toLocalDateTime() }
            }
            for (occ in occurrences(m, fromT.minusDays(2), toT.plusDays(2))) {
                if (occ in skip) continue
                val s: LocalDateTime
                val e: LocalDateTime
                if (m.allDay) {
                    s = occ.toLocalDate().atStartOfDay()
                    e = s.plus(m.duration).let { if (it <= s) s.plusDays(1) else it }
                } else {
                    s = occ.atZone(m.zone).withZoneSameInstant(sys).toLocalDateTime()
                    e = s.plus(m.duration)
                }
                // Pencereye değiyor mu (süresiz etkinlik de başlangıç günü sayılır)
                val endCheck = if (e > s) e else s.plusSeconds(1)
                if (endCheck > fromT && s < toT) out += CalEvent(m.title, s, e, m.allDay)
            }
        }
        out.sortWith(compareBy<CalEvent>({ it.start }, { !it.allDay }))
        return out
    }

    private fun occurrences(m: Master, winFrom: LocalDateTime, winTo: LocalDateTime): List<LocalDateTime> {
        val r = m.rrule ?: return listOf(m.start)
        val res = ArrayList<LocalDateTime>()
        val freq = r["FREQ"]?.uppercase() ?: return listOf(m.start)
        val interval = r["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val count = r["COUNT"]?.toIntOrNull()
        val until: LocalDateTime? = r["UNTIL"]?.let { u ->
            parseDt(emptyMap(), u)?.let { z ->
                if (u.trim().length == 8) z.toLocalDate().atTime(LocalTime.MAX) else z.withZoneSameInstant(m.zone).toLocalDateTime()
            }
        }
        val byDay = r["BYDAY"]?.split(',')?.mapNotNull { parseByDay(it) } ?: emptyList()
        val byMonthDay = r["BYMONTHDAY"]?.split(',')?.mapNotNull { it.toIntOrNull() } ?: emptyList()
        val time = m.start.toLocalTime()
        var n = 0
        var done = false

        fun emit(occ: LocalDateTime) {
            if (done || occ < m.start) return
            if (until != null && occ > until) {
                done = true
                return
            }
            if (count != null && n >= count) {
                done = true
                return
            }
            n++
            if (occ > winTo) {
                done = true
                return
            }
            if (occ.plus(m.duration) >= winFrom) res += occ
        }

        var k = 0
        while (!done && k < 5000) {
            when (freq) {
                "DAILY" -> emit(m.start.plusDays(k.toLong() * interval))
                "WEEKLY" -> {
                    val days = if (byDay.isEmpty()) listOf(m.start.dayOfWeek) else byDay.map { it.second }.distinct().sorted()
                    val weekStart = m.start.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        .plusWeeks(k.toLong() * interval)
                    for (d in days) emit(weekStart.plusDays((d.value - 1).toLong()).atTime(time))
                }
                "MONTHLY" -> {
                    val ym = YearMonth.from(m.start).plusMonths(k.toLong() * interval)
                    val dates = ArrayList<LocalDate>()
                    when {
                        byDay.isNotEmpty() -> for ((ord, dow) in byDay) {
                            if (ord == 0) {
                                var d = ym.atDay(1).with(TemporalAdjusters.nextOrSame(dow))
                                while (d.month == ym.month) {
                                    dates += d
                                    d = d.plusWeeks(1)
                                }
                            } else {
                                val d = ym.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(ord, dow))
                                if (d.month == ym.month) dates += d
                            }
                        }
                        byMonthDay.isNotEmpty() -> for (md in byMonthDay) {
                            val day = if (md < 0) ym.lengthOfMonth() + md + 1 else md
                            if (day in 1..ym.lengthOfMonth()) dates += ym.atDay(day)
                        }
                        else -> if (m.start.dayOfMonth <= ym.lengthOfMonth()) dates += ym.atDay(m.start.dayOfMonth)
                    }
                    for (d in dates.distinct().sorted()) emit(d.atTime(time))
                }
                "YEARLY" -> {
                    val y = m.start.year + k * interval
                    val md = m.start.toLocalDate()
                    if (md.monthValue != 2 || md.dayOfMonth != 29 || java.time.Year.isLeap(y.toLong())) {
                        emit(md.withYear(y).atTime(time))
                    }
                }
                else -> {
                    emit(m.start)
                    done = true
                }
            }
            k++
        }
        return res
    }

    /** "MO" -> (0, MONDAY), "2TU" -> (2, TUESDAY), "-1FR" -> (-1, FRIDAY) */
    private fun parseByDay(s: String): Pair<Int, DayOfWeek>? {
        val t = s.trim().uppercase()
        if (t.length < 2) return null
        val dow = when (t.takeLast(2)) {
            "MO" -> DayOfWeek.MONDAY
            "TU" -> DayOfWeek.TUESDAY
            "WE" -> DayOfWeek.WEDNESDAY
            "TH" -> DayOfWeek.THURSDAY
            "FR" -> DayOfWeek.FRIDAY
            "SA" -> DayOfWeek.SATURDAY
            "SU" -> DayOfWeek.SUNDAY
            else -> return null
        }
        val ord = t.dropLast(2).toIntOrNull() ?: 0
        return ord to dow
    }
}
