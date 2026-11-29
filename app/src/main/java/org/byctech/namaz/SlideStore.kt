package org.byctech.namaz

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Slayt ayarları (slides.json) ve resimler (slides/ klasörü). */
object SlideStore {

    private fun file(c: Context) = File(c.filesDir, "slides.json")
    fun dir(c: Context) = File(c.filesDir, "slides").apply { mkdirs() }

    const val DEFAULT = """{"enabled":true,"prayerSec":30,"slideSec":15,"lockBefore":15,"lockAfter":10,
        "images":[],"ayahEnabled":true,"ayahMode":"auto","manual":[]}"""

    fun json(c: Context): String {
        val f = file(c)
        return if (f.exists()) f.readText(Charsets.UTF_8) else DEFAULT
    }

    fun load(c: Context): JSONObject = try {
        JSONObject(json(c))
    } catch (e: Exception) {
        JSONObject(DEFAULT)
    }

    /** Kaydeder ve listede olmayan resimleri siler */
    fun save(c: Context, json: String) {
        val o = JSONObject(json)
        val tmp = File(c.filesDir, "slides.json.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        tmp.renameTo(file(c))
        val keep = HashSet<String>()
        val imgs = o.optJSONArray("images") ?: JSONArray()
        for (i in 0 until imgs.length()) imgs.optJSONObject(i)?.optString("file")?.let { keep += it }
        dir(c).listFiles()?.forEach { if (it.name !in keep) it.delete() }
    }

    /** "data:image/jpeg;base64,..." -> slides/ altına kaydeder, dosya adını döner */
    fun addImage(c: Context, dataUrl: String): String {
        val b64 = dataUrl.substring(dataUrl.indexOf(',') + 1)
        val name = "img_${System.currentTimeMillis()}_${(1000..9999).random()}.jpg"
        File(dir(c), name).writeBytes(Base64.decode(b64, Base64.DEFAULT))
        return name
    }
}
