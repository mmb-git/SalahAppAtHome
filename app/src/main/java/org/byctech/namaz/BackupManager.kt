package org.byctech.namaz

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.File

/** Bütün ayarları, tasarımı, resimleri, notu ve ezan sesini tek dosyaya yedekler. */
object BackupManager {

    private fun b64(f: File): String = if (f.exists()) Base64.encodeToString(f.readBytes(), Base64.NO_WRAP) else ""

    fun exportTo(c: Context, uri: Uri) {
        val images = JSONObject()
        SlideStore.dir(c).listFiles()?.forEach { images.put(it.name, b64(it)) }
        val o = JSONObject()
            .put("app", "byctech-namaz-ekrani")
            .put("version", 1)
            .put("theme", JSONObject(ThemeStore.currentJson(c)))
            .put("settings", AppSettings(c).toBackupJson())
            .put("slides", SlideStore.load(c))
            .put("images", images)
            .put("note", b64(NoteActivity.noteFile(c)))
            .put("ezan", b64(AdhanService.customFile(c)))
        c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(o.toString().toByteArray(Charsets.UTF_8)) }
    }

    fun importFrom(c: Context, uri: Uri) {
        val text = c.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val o = JSONObject(text)
        require(o.optString("app") == "byctech-namaz-ekrani") { "Bu dosya bir Namaz Ekranı yedeği değil" }
        o.optJSONObject("theme")?.let { ThemeStore.save(c, it.toString()) }
        o.optJSONObject("settings")?.let { AppSettings(c).restoreBackup(it) }
        val dir = SlideStore.dir(c)
        o.optJSONObject("images")?.let { imgs ->
            imgs.keys().forEach { name ->
                val safe = File(name).name
                File(dir, safe).writeBytes(Base64.decode(imgs.getString(name), Base64.DEFAULT))
            }
        }
        o.optJSONObject("slides")?.let { SlideStore.save(c, it.toString()) }
        restoreFile(o.optString("note", ""), NoteActivity.noteFile(c))
        restoreFile(o.optString("ezan", ""), AdhanService.customFile(c))
        AppSettings(c).bumpVersion()
    }

    private fun restoreFile(b64: String, f: File) {
        if (b64.isEmpty()) f.delete() else f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
    }
}
