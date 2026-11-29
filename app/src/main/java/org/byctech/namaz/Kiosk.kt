package org.byctech.namaz

import android.app.Activity
import android.app.ActivityManager

/** Ekran sabitleme (kiosk) yardımcıları */
object Kiosk {

    fun isPinned(a: Activity): Boolean {
        val am = a.getSystemService(ActivityManager::class.java) ?: return false
        return am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    }

    /** Ayar açıksa sabitler, kapalıysa sabitlemeyi kaldırır */
    fun apply(a: Activity) {
        val want = AppSettings(a).kioskPin
        try {
            if (want && !isPinned(a)) a.startLockTask()
            if (!want && isPinned(a)) a.stopLockTask()
        } catch (e: Exception) {
        }
    }

    /** Dosya seçici gibi başka uygulamaları açmadan önce sabitlemeyi geçici olarak kaldırır */
    fun unpinForPicker(a: Activity) {
        try {
            if (isPinned(a)) a.stopLockTask()
        } catch (e: Exception) {
        }
    }
}
