package org.byctech.namaz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Collections

/**
 * Telefondan ayar: aynı WiFi'deki telefon tarayıcıdan http://<tablet-ip>:8080 adresine girer,
 * tabletteki 4 haneli kodu yazar ve ayarlar ekranının aynısını kullanır.
 * İnternet ya da sunucu gerekmez; her şey ev ağında kalır.
 */
object RemoteServer {
    const val PORT = 8080
    private const val MAX_BODY = 40_000_000

    @Volatile private var server: ServerSocket? = null
    private lateinit var app: Context
    private val tokens = Collections.synchronizedSet(HashSet<String>())
    private val rnd = SecureRandom()
    @Volatile private var lastFail = 0L

    /** Ana ekran, kayıttan sonra kendini yenilesin diye bunu dinler */
    @Volatile var onSaved: (() -> Unit)? = null

    private fun prefs(c: Context) = c.getSharedPreferences("remote", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)

    fun code(c: Context): String {
        val p = prefs(c)
        p.getString("code", null)?.let { return it }
        return newCode(c)
    }

    fun newCode(c: Context): String {
        val v = String.format("%04d", SecureRandom().nextInt(10000))
        prefs(c).edit().putString("code", v).apply()
        tokens.clear()
        return v
    }

    fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply()
        if (on) start(c) else stop()
    }

    fun address(): String {
        val ip = ip() ?: return ""
        return "http://$ip:$PORT"
    }

    /** WiFi'deki IPv4 adresi (izin gerektirmez) */
    private fun ip(): String? = try {
        val list = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
        list.flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
            ?.hostAddress
    } catch (e: Exception) {
        null
    }

    fun info(c: Context): String = JSONObject()
        .put("enabled", enabled(c))
        .put("running", server != null)
        .put("url", address())
        .put("code", code(c))
        .toString()

    @Synchronized
    fun start(c: Context) {
        app = c.applicationContext
        if (!enabled(app) || server != null) return
        val ss = try {
            ServerSocket(PORT).apply { reuseAddress = true }
        } catch (e: Exception) {
            return
        }
        server = ss
        Thread({
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (e: Exception) { break }
                Thread({ handle(s) }, "remote-client").start()
            }
        }, "remote-server").start()
    }

    @Synchronized
    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        server = null
        tokens.clear()
    }

    // ---------------- HTTP ----------------

    private class Req(val method: String, val path: String, val query: Map<String, String>,
                      val headers: Map<String, String>, val body: ByteArray)

    private fun handle(s: Socket) {
        s.use { sock ->
            try {
                sock.soTimeout = 120_000
                val inp = BufferedInputStream(sock.getInputStream())
                val req = read(inp) ?: return
                route(req, sock.getOutputStream())
            } catch (_: Exception) {
            }
        }
    }

    private fun read(inp: BufferedInputStream): Req? {
        val head = ByteArrayOutputStream()
        var last4 = 0
        while (true) {
            val b = inp.read()
            if (b < 0) return null
            head.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
            if (head.size() > 32_000) return null
        }
        val lines = head.toString("UTF-8").split("\r\n")
        val first = lines[0].split(" ")
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val len = headers["content-length"]?.toIntOrNull() ?: 0
        if (len > MAX_BODY) return null
        val body = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(body, off, len - off)
            if (n < 0) break
            off += n
        }
        val full = first[1]
        val path = URLDecoder.decode(full.substringBefore('?'), "UTF-8")
        val query = HashMap<String, String>()
        if (full.contains('?')) for (kv in full.substringAfter('?').split('&')) {
            val k = kv.substringBefore('=')
            if (k.isNotEmpty()) query[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
        }
        return Req(first[0].uppercase(), path, query, headers, body)
    }

    private fun send(out: OutputStream, status: String, type: String, body: ByteArray, extra: String = "") {
        val h = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Cache-Control: no-store\r\nConnection: close\r\n$extra\r\n"
        out.write(h.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun sendText(out: OutputStream, status: String, type: String, text: String, extra: String = "") =
        send(out, status, "$type; charset=utf-8", text.toByteArray(Charsets.UTF_8), extra)

    private fun authed(r: Req): Boolean {
        val cookie = r.headers["cookie"] ?: return false
        val t = cookie.split(';').map { it.trim() }.firstOrNull { it.startsWith("nk=") }?.substring(3) ?: return false
        return tokens.contains(t)
    }

    private fun route(r: Req, out: OutputStream) {
        // Giriş
        if (r.path == "/login" && r.method == "POST") {
            val form = String(r.body, Charsets.UTF_8).split('&').associate {
                URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val now = System.currentTimeMillis()
            if (now - lastFail < 1500) Thread.sleep(1500)
            if (form["code"]?.trim() == code(app)) {
                val t = ByteArray(16).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }
                tokens.add(t)
                sendText(out, "303 See Other", "text/plain", "",
                    "Location: /\r\nSet-Cookie: nk=$t; Path=/; Max-Age=31536000; HttpOnly; SameSite=Strict\r\n")
            } else {
                lastFail = System.currentTimeMillis()
                sendText(out, "200 OK", "text/html", loginPage(true))
            }
            return
        }
        if (!authed(r)) {
            if (r.path.startsWith("/api/")) sendText(out, "401 Unauthorized", "text/plain", "login")
            else sendText(out, "200 OK", "text/html", loginPage(false))
            return
        }
        when {
            r.path == "/" || r.path == "/editor.html" -> sendText(out, "200 OK", "text/html", editorPage())
            r.path.startsWith("/api/") && r.method == "POST" -> {
                val args = try { JSONArray(String(r.body, Charsets.UTF_8)) } catch (e: Exception) { JSONArray() }
                val res = try { api(r.path.removePrefix("/api/"), args) } catch (e: Throwable) {
                    JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
                }
                sendText(out, "200 OK", "text/plain", res)
            }
            else -> asset(r.path.trimStart('/'), out)
        }
    }

    private fun asset(name: String, out: OutputStream) {
        if (name.contains("..") || name.isEmpty()) { sendText(out, "404 Not Found", "text/plain", "yok"); return }
        val bytes = try { app.assets.open(name).use { it.readBytes() } } catch (e: Exception) {
            sendText(out, "404 Not Found", "text/plain", "yok"); return
        }
        val type = when (name.substringAfterLast('.').lowercase()) {
            "js" -> "application/javascript; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "ttf" -> "font/ttf"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "svg" -> "image/svg+xml"
            "html" -> "text/html; charset=utf-8"
            "mp3" -> "audio/mpeg"
            else -> "application/octet-stream"
        }
        send(out, "200 OK", type, bytes)
    }

    /** Ayarlar ekranını telefona verir: önüne window.Android'in HTTP'li bir kopyası eklenir */
    private fun editorPage(): String {
        val html = app.assets.open("editor.html").use { it.readBytes().toString(Charsets.UTF_8) }
        val shim = """
<script>
window.REMOTE = true;
(function () {
  function call(m, args) {
    var x = new XMLHttpRequest();
    x.open("POST", "/api/" + m, false);
    x.setRequestHeader("Content-Type", "application/json");
    x.send(JSON.stringify(args));
    if (x.status === 401) { location.href = "/"; return ""; }
    return x.responseText;
  }
  function later(m, args, cb) {
    fetch("/api/" + m, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(args) })
      .then(function (r) { return r.text(); })
      .then(cb)
      .catch(function (e) { cb(JSON.stringify({ ok: false, error: String(e) })); });
  }
  function tabletOnly() { if (window.toast) toast("Bu sadece tabletin kendisinde yapılabilir"); else alert("Bu sadece tabletin kendisinde yapılabilir"); }
  window.Android = {
    getTheme: function () { return call("getTheme", []); },
    getSettings: function () { return call("getSettings", []); },
    getSlides: function () { return call("getSlides", []); },
    getInfo: function () { return call("getInfo", []); },
    getRemote: function () { return call("getRemote", []); },
    setRemote: function (on) { return call("setRemote", [on]); },
    newRemoteCode: function () { return call("newRemoteCode", []); },
    addSlideImage: function (d) { return call("addSlideImage", [d]); },
    save: function (a, b, c) { return call("save", [a, b, c]); },
    resetTheme: function () { return call("resetTheme", []); },
    testCalendar: function (u) { later("testCalendar", [u], function (t) { window.onCalendarTest(t); }); },
    geocode: function (q) { later("geocode", [q], function (t) { window.onGeocode(t); }); },
    fetchUrl: function (id, u, k, n) { later("fetchUrl", [id, u, k, n], function (t) { window.onFetched(id, t); }); },
    openNote: tabletOnly, openCalendar: tabletOnly, openAdhan: tabletOnly, openHomeSettings: tabletOnly,
    exportBackup: tabletOnly, importBackup: tabletOnly,
    close: function () { location.reload(); }
  };
})();
</script>
"""
        val i = html.indexOf("<head>")
        return if (i >= 0) html.substring(0, i + 6) + shim + html.substring(i + 6) else shim + html
    }

    private fun loginPage(wrong: Boolean) = """<!doctype html><html lang="tr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Namaz Ekranı · Telefondan Ayar</title>
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:linear-gradient(160deg,#0c3640,#0f4f5c);font-family:system-ui,sans-serif;color:#fff}
.box{width:min(340px,90vw);text-align:center;padding:30px 24px;border-radius:18px;background:rgba(255,255,255,.08)}
h1{font-size:20px;margin:0 0 6px}p{opacity:.8;font-size:14px;margin:0 0 20px}
input{width:100%;box-sizing:border-box;font-size:34px;letter-spacing:14px;text-align:center;padding:12px;border-radius:12px;border:0;margin-bottom:14px}
button{width:100%;padding:14px;font-size:17px;border:0;border-radius:12px;background:#E3B341;color:#0c3640;font-weight:bold}
.err{color:#ffb4a8;margin-bottom:12px}</style></head><body><form class="box" method="post" action="/login">
<h1>🕌 Namaz Ekranı</h1><p>Tabletteki <b>Telefondan Ayar</b> bölümünde yazan 4 haneli kodu gir.</p>
${if (wrong) "<div class=\"err\">Kod yanlış, tekrar dene.</div>" else ""}
<input name="code" inputmode="numeric" pattern="[0-9]*" maxlength="4" autocomplete="off" autofocus required>
<button>Bağlan</button></form></body></html>"""

    // ---------------- Ayar işlemleri (tabletteki Bridge'in aynısı) ----------------

    private fun api(m: String, a: JSONArray): String {
        val c = app
        return when (m) {
            "getTheme" -> ThemeStore.currentJson(c)
            "getSettings" -> AppSettings(c).toJson()
            "getSlides" -> SlideStore.json(c)
            "getInfo" -> JSONObject()
                .put("version", try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "" } catch (e: Exception) { "" })
                .put("portrait", c.resources.configuration.smallestScreenWidthDp < 600)
                .put("remote", true)
                .toString()
            "getRemote" -> info(c)
            "setRemote" -> { "ok" } // telefondan kapatılırsa bağlantı kopar; sadece tabletten değiştirilir
            "newRemoteCode" -> info(c)
            "addSlideImage" -> try { SlideStore.addImage(c, a.optString(0)) } catch (e: Exception) { "" }
            "save" -> {
                ThemeStore.save(c, a.getString(0))
                SlideStore.save(c, a.getString(2))
                val s = AppSettings(c)
                s.saveJson(a.getString(1))
                if (s.calendarUrl.isBlank()) CalendarStore.clear(c)
                s.bumpVersion()
                AdhanScheduler.schedule(c)
                onSaved?.invoke()
                "ok"
            }
            "resetTheme" -> {
                ThemeStore.reset(c); AppSettings(c).bumpVersion(); onSaved?.invoke(); "ok"
            }
            "testCalendar" -> try {
                val text = CalendarStore.download(a.getString(0))
                JSONObject().put("ok", true).put("count", CalendarStore.countUpcoming(text)).toString()
            } catch (e: Throwable) {
                JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
            }
            "geocode" -> geocode(a.getString(0))
            "fetchUrl" -> fetch(a.getString(1), a.getString(2), a.optString(3))
            else -> JSONObject().put("ok", false).put("error", "bilinmeyen: $m").toString()
        }
    }

    private fun geocode(q: String): String {
        val conn = URL("https://nominatim.openstreetmap.org/search?format=json&limit=5&accept-language=tr&q=" +
            URLEncoder.encode(q, "UTF-8")).openConnection() as HttpURLConnection
        conn.setRequestProperty("User-Agent", "Byctech-NamazEkrani/0.12")
        conn.connectTimeout = 15_000; conn.readTimeout = 15_000
        val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        conn.disconnect()
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val full = o.optString("display_name")
            out.put(JSONObject().put("name", full.split(",").first().trim()).put("full", full)
                .put("lat", o.optString("lat").toDouble()).put("lon", o.optString("lon").toDouble()))
        }
        return JSONObject().put("ok", true).put("results", out).toString()
    }

    private fun fetch(url: String, kind: String, name: String): String = try {
        var cur = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = cur.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Byctech-NamazEkrani/1.0 (github.com/mmb-git/SalahAppAtHome)")
            conn.connectTimeout = 20_000; conn.readTimeout = 60_000
            val loc = conn.getHeaderField("Location")
            if (conn.responseCode in 301..308 && loc != null && hops++ < 5) { conn.disconnect(); cur = URL(cur, loc); continue }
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
                else "text/plain") + ";base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
            "adhan" -> {
                val tmp = java.io.File(app.filesDir, "ezan_custom.tmp")
                tmp.writeBytes(bytes)
                val mp = android.media.MediaPlayer()
                try { mp.setDataSource(tmp.path); mp.prepare() } finally { mp.release() }
                val dest = AdhanService.customFile(app)
                if (!tmp.renameTo(dest)) { tmp.copyTo(dest, true); tmp.delete() }
                AppSettings(app).adhanName = name.ifEmpty { "İnternetten" }
            }
        }
        out.toString()
    } catch (e: Exception) {
        JSONObject().put("ok", false).put("error", e.message ?: e.toString()).toString()
    }
}
