package org.byctech.namaz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** Tasarım: assets/tema.json (Tasarım Editörü ile oluşturulur) */
class Theme(root: JSONObject) {
    val palette: JSONObject = root.optJSONObject("palette") ?: JSONObject()
    val background: JSONObject = root.optJSONObject("background") ?: JSONObject()
    val elements: JSONArray = root.optJSONArray("elements") ?: JSONArray()
    val designW: Int = root.optJSONObject("screen")?.optInt("w", 1280) ?: 1280
    val designH: Int = root.optJSONObject("screen")?.optInt("h", 800) ?: 800

    /** "#RRGGBB" ya da "@accent" gibi tema rengi */
    fun color(value: String?, fallback: Int): Int {
        if (value.isNullOrEmpty()) return fallback
        val v = if (value.startsWith("@")) palette.optString(value.substring(1), "") else value
        return try {
            Color.parseColor(v)
        } catch (e: Exception) {
            fallback
        }
    }

    companion object {
        fun load(context: Context): Theme {
            val text = context.assets.open("tema.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            return Theme(JSONObject(text))
        }
    }
}

object Fonts {
    private fun family(name: String): Typeface = when (name) {
        "serif" -> Typeface.SERIF
        "mono" -> Typeface.MONOSPACE
        "condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        "light" -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }

    fun of(name: String, bold: Boolean): Typeface =
        Typeface.create(family(name), if (bold) Typeface.BOLD else Typeface.NORMAL)
}

/** "data:image/png;base64,..." -> Bitmap */
fun decodeDataUrl(s: String?): Bitmap? {
    if (s.isNullOrEmpty()) return null
    val comma = s.indexOf(',')
    val b64 = if (comma >= 0) s.substring(comma + 1) else s
    return try {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (e: Exception) {
        null
    }
}
