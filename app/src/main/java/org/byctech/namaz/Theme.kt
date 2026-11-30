package org.byctech.namaz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Tasarımın saklandığı yer: önce tablete kaydedilen, yoksa APK içindeki assets/tema.json */
object ThemeStore {
    private fun file(context: Context) = File(context.filesDir, "tema.json")

    fun assetJson(context: Context): String =
        context.assets.open("tema.json").bufferedReader(Charsets.UTF_8).use { it.readText() }

    fun currentJson(context: Context): String {
        val f = file(context)
        return if (f.exists()) f.readText(Charsets.UTF_8) else assetJson(context)
    }

    fun save(context: Context, json: String) {
        JSONObject(json) // geçersizse hata fırlatır, dosyaya yazılmaz
        val tmp = File(context.filesDir, "tema.json.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        tmp.renameTo(file(context))
    }

    fun reset(context: Context) {
        file(context).delete()
    }
}

/**
 * Tema. Biçim:
 * { palette, background, layouts: { landscape: {w,h,elements}, portrait: {w,h,elements} } }
 * Eski biçim (köke "elements") yatay yerleşim sayılır.
 */
class Theme(user: JSONObject, def: JSONObject, key: String) {
    val palette: JSONObject = user.optJSONObject("palette") ?: def.optJSONObject("palette") ?: JSONObject()
    private val layout: JSONObject = pick(user, key) ?: pick(def, key) ?: pick(def, "landscape") ?: JSONObject()
    /** Sayfanın kendi arka planı varsa o (ayet sayfası), yoksa genel arka plan */
    val background: JSONObject = layout.optJSONObject("background")
        ?: user.optJSONObject("background") ?: def.optJSONObject("background") ?: JSONObject()
    private val portrait = key.endsWith("ortrait")
    val elements: JSONArray = layout.optJSONArray("elements") ?: JSONArray()
    val designW: Int = layout.optInt("w", if (portrait) 450 else 1280)
    val designH: Int = layout.optInt("h", if (portrait) 900 else 800)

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
        private fun pick(root: JSONObject, key: String): JSONObject? {
            val layouts = root.optJSONObject("layouts")
            if (layouts != null) return layouts.optJSONObject(key)
            if (key == "landscape" && root.has("elements")) {
                val s = root.optJSONObject("screen")
                return JSONObject()
                    .put("w", s?.optInt("w", 1280) ?: 1280)
                    .put("h", s?.optInt("h", 800) ?: 800)
                    .put("elements", root.getJSONArray("elements"))
            }
            return null
        }

        /** key: landscape, portrait, ayahLandscape, ayahPortrait */
        fun load(context: Context, key: String): Theme {
            val def = JSONObject(ThemeStore.assetJson(context))
            val user = try {
                JSONObject(ThemeStore.currentJson(context))
            } catch (e: Exception) {
                def
            }
            return Theme(user, def, key)
        }
    }
}

object Fonts {
    private var amiri: Typeface? = null

    /** Uygulama içindeki yazı tiplerini yükler (Amiri: Arapça / Kur'an yazısı) */
    fun init(context: Context) {
        if (amiri != null) return
        amiri = try {
            Typeface.createFromAsset(context.assets, "fonts/Amiri-Regular.ttf")
        } catch (e: Exception) {
            null
        }
    }

    private fun family(name: String): Typeface = when (name) {
        "amiri" -> amiri ?: Typeface.SERIF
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
