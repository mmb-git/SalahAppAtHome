package org.byctech.namaz

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Ayarlar ve tasarım ekranı: assets/editor.html'i WebView içinde açar. */
class SettingsActivity : Activity() {

    private lateinit var web: WebView
    private var pendingFiles: ValueCallback<Array<Uri>>? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                pendingFiles?.onReceiveValue(null)
                pendingFiles = callback
                val accept = params.acceptTypes.joinToString(",")
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = if (accept.contains("image") && !accept.contains("svg")) "image/*" else "*/*"
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    Kiosk.unpinForPicker(this@SettingsActivity)
                    startActivityForResult(Intent.createChooser(intent, "Dosya seç"), REQ_FILE)
                    true
                } catch (e: ActivityNotFoundException) {
                    pendingFiles = null
                    false
                }
            }
        }
        setContentView(web)
        web.loadUrl("file:///android_asset/editor.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if ((requestCode == REQ_EXPORT || requestCode == REQ_IMPORT) && resultCode == RESULT_OK && uri != null) {
            Thread {
                val msg = try {
                    if (requestCode == REQ_EXPORT) {
                        BackupManager.exportTo(this, uri)
                        "Yedek kaydedildi"
                    } else {
                        BackupManager.importFrom(this, uri)
                        "Yedek geri yüklendi"
                    }
                } catch (e: Throwable) {
                    "Olmadı: ${e.message}"
                }
                runOnUiThread {
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    if (requestCode == REQ_IMPORT && msg.startsWith("Yedek")) finish()
                }
            }.start()
            return
        }
        if (requestCode == REQ_FILE) {
            // Çoklu seçim: dosyalar clipData içinde gelir
            val clip = data?.clipData
            val result: Array<Uri>? = if (resultCode == RESULT_OK && clip != null && clip.itemCount > 0) {
                Array(clip.itemCount) { clip.getItemAt(it).uri }
            } else {
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            }
            pendingFiles?.onReceiveValue(result)
            pendingFiles = null
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** editor.html içinden window.Android ile çağrılır */
    inner class Bridge {
        @JavascriptInterface
        fun getTheme(): String = ThemeStore.currentJson(this@SettingsActivity)

        @JavascriptInterface
        fun getSettings(): String = AppSettings(this@SettingsActivity).toJson()

        @JavascriptInterface
        fun getSlides(): String = SlideStore.json(this@SettingsActivity)

        @JavascriptInterface
        fun addSlideImage(dataUrl: String): String = try {
            SlideStore.addImage(this@SettingsActivity, dataUrl)
        } catch (e: Exception) {
            ""
        }

        @JavascriptInterface
        fun getInfo(): String = JSONObject()
            .put("version", try {
                packageManager.getPackageInfo(packageName, 0).versionName ?: ""
            } catch (e: Exception) {
                ""
            })
            .put("portrait", resources.configuration.smallestScreenWidthDp < 600)
            .toString()

        /** Başarılıysa "ok", değilse hata mesajı döner */
        @JavascriptInterface
        fun save(theme: String, settings: String, slides: String): String {
            return try {
                ThemeStore.save(this@SettingsActivity, theme)
                SlideStore.save(this@SettingsActivity, slides)
                val s = AppSettings(this@SettingsActivity)
                s.saveJson(settings)
                if (s.calendarUrl.isBlank()) CalendarStore.clear(this@SettingsActivity)
                s.bumpVersion()
                runOnUiThread {
                    Toast.makeText(this@SettingsActivity, "Kaydedildi", Toast.LENGTH_SHORT).show()
                    finish()
                }
                "ok"
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
        }

        /** Telefondan ayar: {enabled, running, url, code} */
        @JavascriptInterface
        fun getRemote(): String = RemoteServer.info(this@SettingsActivity)

        @JavascriptInterface
        fun setRemote(on: Boolean): String {
            RemoteServer.setEnabled(this@SettingsActivity, on)
            return RemoteServer.info(this@SettingsActivity)
        }

        @JavascriptInterface
        fun newRemoteCode(): String {
            RemoteServer.newCode(this@SettingsActivity)
            return RemoteServer.info(this@SettingsActivity)
        }

        @JavascriptInterface
        fun resetTheme() {
            ThemeStore.reset(this@SettingsActivity)
            AppSettings(this@SettingsActivity).bumpVersion()
        }

        @JavascriptInterface
        fun openCalendar() {
            runOnUiThread { startActivity(Intent(this@SettingsActivity, CalendarActivity::class.java)) }
        }

        @JavascriptInterface
        fun openNote() {
            runOnUiThread { startActivity(Intent(this@SettingsActivity, NoteActivity::class.java)) }
        }

        /** Tabletin "Varsayılan ana ekran uygulaması" ayarını açar */
        @JavascriptInterface
        fun openHomeSettings() {
            runOnUiThread {
                Kiosk.unpinForPicker(this@SettingsActivity)
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS))
                } catch (e: Exception) {
                    startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            }
        }

        @JavascriptInterface
        fun exportBackup() {
            runOnUiThread {
                Kiosk.unpinForPicker(this@SettingsActivity)
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "namaz-ekrani-yedek-${java.time.LocalDate.now()}.json")
                }
                startActivityForResult(i, REQ_EXPORT)
            }
        }

        @JavascriptInterface
        fun importBackup() {
            runOnUiThread {
                Kiosk.unpinForPicker(this@SettingsActivity)
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(i, REQ_IMPORT)
            }
        }

        /** Takvim adresini dener, sonucu window.onCalendarTest(jsonText) ile verir */
        @JavascriptInterface
        fun testCalendar(url: String) {
            Thread {
                val result = try {
                    val text = CalendarStore.download(url)
                    val n = CalendarStore.countUpcoming(text)
                    JSONObject().put("ok", true).put("count", n).toString()
                } catch (e: Throwable) {
                    JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
                }
                web.post { web.evaluateJavascript("window.onCalendarTest(${JSONObject.quote(result)})", null) }
            }.start()
        }

        @JavascriptInterface
        fun openAdhan() {
            runOnUiThread { startActivity(Intent(this@SettingsActivity, AdhanActivity::class.java)) }
        }

        @JavascriptInterface
        fun close() {
            runOnUiThread { finish() }
        }

        /**
         * İnternetten indirir. kind: "text" (metin döner), "image" (data URL döner),
         * "adhan" (ezan sesi olarak kaydeder). Sonuç window.onFetched(id, jsonText) ile gelir.
         */
        @JavascriptInterface
        fun fetchUrl(id: String, url: String, kind: String, name: String) {
            Thread {
                val result = try {
                    var cur = URL(url)
                    var conn: HttpURLConnection
                    var hops = 0
                    while (true) {
                        conn = cur.openConnection() as HttpURLConnection
                        conn.instanceFollowRedirects = false
                        conn.setRequestProperty("User-Agent", "Byctech-NamazEkrani/1.0 (github.com/mmb-git/SalahAppAtHome)")
                        conn.connectTimeout = 20_000
                        conn.readTimeout = 60_000
                        val loc = conn.getHeaderField("Location")
                        if (conn.responseCode in 301..308 && loc != null && hops++ < 5) {
                            conn.disconnect(); cur = URL(cur, loc); continue
                        }
                        break
                    }
                    if (conn.responseCode >= 400) throw Exception("HTTP " + conn.responseCode)
                    val mime = conn.contentType ?: ""
                    val bytes = conn.inputStream.use { it.readBytes() }
                    conn.disconnect()
                    if (bytes.size > 25_000_000) throw Exception("Dosya çok büyük")
                    val out = JSONObject().put("ok", true)
                    when (kind) {
                        "text" -> out.put("data", String(bytes, Charsets.UTF_8))
                        "image" -> out.put("data", "data:" + (if (mime.startsWith("image")) mime.substringBefore(";")
                            else if (bytes.size > 4 && ((bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) || (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()))) "image/jpeg"
                            else "text/plain") +
                            ";base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                        "adhan" -> {
                            val tmp = java.io.File(filesDir, "ezan_custom.tmp")
                            tmp.writeBytes(bytes)
                            // Çalınabiliyor mu dene
                            val mp = android.media.MediaPlayer()
                            try { mp.setDataSource(tmp.path); mp.prepare() } finally { mp.release() }
                            val dest = AdhanService.customFile(this@SettingsActivity)
                            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
                            AppSettings(this@SettingsActivity).adhanName = name.ifEmpty { "İnternetten" }
                        }
                    }
                    out.toString()
                } catch (e: Exception) {
                    JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
                }
                web.post { web.evaluateJavascript("window.onFetched(${JSONObject.quote(id)}, ${JSONObject.quote(result)})", null) }
            }.start()
        }

        /** Şehir arar, sonucu window.onGeocode(jsonText) ile geri verir */
        @JavascriptInterface
        fun geocode(query: String) {
            Thread {
                val result = try {
                    val url = URL(
                        "https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=tr&q=" +
                            URLEncoder.encode(query, "UTF-8")
                    )
                    val conn = url.openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "Byctech-NamazEkrani/0.3")
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 15_000
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    val arr = JSONArray(body)
                    val out = JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val full = o.optString("display_name")
                        out.put(
                            JSONObject()
                                .put("name", full.split(",").first().trim())
                                .put("full", full)
                                .put("lat", o.optString("lat").toDouble())
                                .put("lon", o.optString("lon").toDouble())
                        )
                    }
                    JSONObject().put("ok", true).put("results", out).toString()
                } catch (e: Exception) {
                    JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
                }
                web.post { web.evaluateJavascript("window.onGeocode(${JSONObject.quote(result)})", null) }
            }.start()
        }
    }

    companion object {
        private const val REQ_FILE = 42
        private const val REQ_EXPORT = 43
        private const val REQ_IMPORT = 44
    }
}
