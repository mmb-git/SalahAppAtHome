package org.byctech.namaz

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Ezan vakti gelince ve tablet açılınca çalışır. */
class AdhanReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_ADHAN) {
            try {
                context.startForegroundService(Intent(context, AdhanService::class.java))
            } catch (e: Exception) {
                // Arka planda servis başlatılamadıysa sessizce geç
            }
        }
        // Her durumda bir sonraki ezanı kur (açılış, güncelleme, ezan sonrası)
        AdhanScheduler.schedule(context)
    }

    companion object {
        const val ACTION_ADHAN = "org.byctech.namaz.ADHAN"
    }
}
