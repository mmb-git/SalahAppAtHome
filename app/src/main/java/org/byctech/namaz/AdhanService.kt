package org.byctech.namaz

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import java.io.File

/** Ezanı çalar. Bildirimden ya da ana ekrana dokunarak durdurulur. */
class AdhanService : Service() {

    private var player: MediaPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopAll()
            return START_NOT_STICKY
        }
        startInForeground()
        if (player == null) play()
        return START_NOT_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ezan", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, AdhanService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_fg)
            .setContentTitle("Ezan okunuyor")
            .setContentText("Durdurmak için dokun")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Durdur", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun play() {
        try {
            val mp = MediaPlayer()
            // MEDIA: Bluetooth hoparlör bağlıysa ses oradan çıkar
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            // Kullanıcının seçtiği ses varsa o, yoksa (ya da bozuksa) varsayılan ses
            val custom = customFile(this)
            var ok = false
            if (custom.exists()) {
                try {
                    mp.setDataSource(custom.path)
                    mp.prepare()
                    ok = true
                } catch (e: Exception) {
                    mp.reset()
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                }
            }
            if (!ok) {
                val afd = resources.openRawResourceFd(R.raw.ezan)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                mp.prepare()
            }
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setOnCompletionListener { stopAll() }
            mp.setOnErrorListener { _, _, _ -> stopAll(); true }
            mp.start()
            player = mp
            isPlaying = true
        } catch (e: Exception) {
            stopAll()
        }
    }

    private fun stopAll() {
        isPlaying = false
        player?.let {
            try {
                it.stop()
            } catch (e: Exception) {
            }
            it.release()
        }
        player = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isPlaying = false
        player?.release()
        player = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "org.byctech.namaz.STOP_ADHAN"
        private const val CHANNEL = "ezan"
        private const val NOTIF_ID = 7

        @Volatile
        var isPlaying = false

        /** Kullanıcının seçtiği ezan sesi burada saklanır */
        fun customFile(context: android.content.Context) = File(context.filesDir, "ezan_custom")
    }
}
