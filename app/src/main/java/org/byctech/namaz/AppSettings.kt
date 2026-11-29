package org.byctech.namaz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Kullanıcı ayarları (şehir, konum, yöntem, dakika düzeltmeleri). */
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
        .toString()

    fun saveJson(json: String) {
        val o = JSONObject(json)
        val offs = o.optJSONArray("offsets")
        val list = (0 until 6).map { offs?.optInt(it, 0) ?: 0 }
        p.edit()
            .putString("city", o.optString("city", Config.CITY_NAME))
            .putString("lat", o.optDouble("lat", Config.LATITUDE).toString())
            .putString("lon", o.optDouble("lon", Config.LONGITUDE).toString())
            .putInt("method", o.optInt("method", Config.METHOD))
            .putString("offsets", list.joinToString(","))
            .commit()
    }

    fun bumpVersion() {
        p.edit().putInt("version", version + 1).commit()
    }
}
