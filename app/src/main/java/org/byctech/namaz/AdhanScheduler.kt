package org.byctech.namaz

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Açık olan sıradaki vakit için ezan alarmı kurar. */
object AdhanScheduler {

    fun schedule(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, AdhanReceiver::class.java).setAction(AdhanReceiver.ACTION_ADHAN),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.cancel(pi)

        val settings = AppSettings(context)
        val enabled = settings.adhan
        if (enabled.none { it }) return

        val repo = PrayerRepository(context, settings)
        val zone = ZoneId.systemDefault()
        val thisMonth = YearMonth.now(zone)
        val days = HashMap<LocalDate, DayTimes>()
        repo.cachedMonth(thisMonth)?.let { days.putAll(it) }
        repo.cachedMonth(thisMonth.plusMonths(1))?.let { days.putAll(it) }

        // Az önce çalan vakit tekrar seçilmesin diye 30 sn sonrasından ara
        val after = System.currentTimeMillis() + 30_000L
        var next: Long? = null
        for (date in days.keys.sorted()) {
            val d = days[date] ?: continue
            for (i in d.times.indices) {
                if (!enabled[i]) continue
                val t = d.date.atTime(d.times[i]).atZone(zone).toInstant().toEpochMilli()
                if (t > after && (next == null || t < next)) next = t
            }
            if (next != null) break
        }
        val at = next ?: return

        val exactOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        if (exactOk) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }
}
