package org.byctech.namaz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Kullanıcı ayarları. */
class AppSettings(context: Context) {

    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    val city: String get() = p.getString("city", null) ?: Config.CITY_NAME
    val lat: Double get() = p.getString("lat", null)?.toDoubleOrNull() ?: Config.LATITUDE
    val lon: Double get() = p.getString("lon", null)?.toDoubleOrNull() ?: Config.LONGITUDE
    val method: Int get() = p.getInt("method", Config.METHOD)
    val offsets: IntArray
        get() = p.getString("offsets", null)
            ?.split(",")
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.takeIf { it.size == 6 }
            ?.toIntArray()
            ?: Config.OFFSETS

    /** Google Takvim "iCal biçiminde gizli adres" */
    val calendarUrl: String get() = p.getString("calendar_url", "") ?: ""

    /** Gece karartma */
    val nightEnabled: Boolean get() = p.getBoolean("night_enabled", false)
    val nightAfterIsha: Int get() = p.getInt("night_after", 60)
    val nightBeforeImsak: Int get() = p.getInt("night_before", 30)
    val nightLevel: Int get() = p.getInt("night_level", 10)

    /** Kiosk: uygulamayı ekrana sabitle */
    val kioskPin: Boolean get() = p.getBoolean("kiosk_pin", false)

    /** Ayar ya da tasarım her kaydedildiğinde artar. Ana ekran buna bakıp kendini yeniler. */
    val version: Int get() = p.getInt("version", 0)

    /** Ezan açık mı: İmsak, Güneş, Öğle, İkindi, Akşam, Yatsı (Güneş hep kapalı) */
    val adhan: BooleanArray
        get() {
            val v = p.getString("adhan", null)?.split(",")?.map { it.trim() == "1" }
            val arr = if (v != null && v.size == 6) v.toBooleanArray() else booleanArrayOf(true, false, true, true, true, true)
            arr[1] = false
            return arr
        }

    fun saveAdhan(values: BooleanArray) {
        p.edit().putString("adhan", values.mapIndexed { i, b -> if (b && i != 1) "1" else "0" }.joinToString(",")).commit()
    }

    /** Seçilen ezan sesinin adı (boşsa varsayılan ses) */
    var adhanName: String
        get() = p.getString("adhan_name", "") ?: ""
        set(v) {
            p.edit().putString("adhan_name", v).apply()
        }

    var hintShown: Boolean
        get() = p.getBoolean("hint_shown", false)
        set(v) {
            p.edit().putBoolean("hint_shown", v).apply()
        }

    fun toJson(): String = JSONObject()
        .put("city", city)
        .put("lat", lat)
        .put("lon", lon)
        .put("method", method)
        .put("offsets", JSONArray(offsets.toList()))
        .put("calendarUrl", calendarUrl)
        .put(
            "night", JSONObject()
                .put("enabled", nightEnabled)
                .put("afterIsha", nightAfterIsha)
                .put("beforeImsak", nightBeforeImsak)
                .put("level", nightLevel)
        )
        .put("kioskPin", kioskPin)
        .toString()

    fun saveJson(json: String) {
        val o = JSONObject(json)
        val offs = o.optJSONArray("offsets")
        val list = (0 until 6).map { offs?.optInt(it, 0) ?: 0 }
        val n = o.optJSONObject("night") ?: JSONObject()
        p.edit()
            .putString("city", o.optString("city", Config.CITY_NAME))
            .putString("lat", o.optDouble("lat", Config.LATITUDE).toString())
            .putString("lon", o.optDouble("lon", Config.LONGITUDE).toString())
            .putInt("method", o.optInt("method", Config.METHOD))
            .putString("offsets", list.joinToString(","))
            .putString("calendar_url", o.optString("calendarUrl", "").trim())
            .putBoolean("night_enabled", n.optBoolean("enabled", false))
            .putInt("night_after", n.optInt("afterIsha", 60))
            .putInt("night_before", n.optInt("beforeImsak", 30))
            .putInt("night_level", n.optInt("level", 10).coerceIn(1, 100))
            .putBoolean("kiosk_pin", o.optBoolean("kioskPin", false))
            .commit()
    }

    /** Yedek için ezan ayarları da dahil */
    fun toBackupJson(): JSONObject = JSONObject(toJson())
        .put("adhan", JSONArray(adhan.toList()))
        .put("adhanName", adhanName)

    fun restoreBackup(o: JSONObject) {
        saveJson(o.toString())
        o.optJSONArray("adhan")?.let { a -> saveAdhan(BooleanArray(6) { a.optBoolean(it, it != 1) }) }
        adhanName = o.optString("adhanName", "")
    }

    fun bumpVersion() {
        p.edit().putInt("version", version + 1).commit()
    }
}
