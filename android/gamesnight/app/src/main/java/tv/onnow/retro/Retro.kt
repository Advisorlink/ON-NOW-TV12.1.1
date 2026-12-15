package tv.onnow.retro

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Serves the emulator page to the TV and the controller page to phones, and passes every phone button to the TV. Up to four controllers. */
class RetroHub(port: Int, private val asset: (String) -> InputStream?, private val dir: File) : NanoWSD(port) {
    private val lock = Any()
    private val conns = HashMap<String, Conn>()
    private val seats = arrayOfNulls<String>(4)
    private var sys = ""; private var game = ""
    @Volatile var onButton: (Int, Int, Int) -> Unit = { _, _, _ -> }
    @Volatile var onMenu: () -> Unit = {}
    @Volatile var onPlayers: (Int) -> Unit = {}
    var logoFile: File? = null
    private val states = File(dir, "states").apply { mkdirs() }

    fun shutdown() { runCatching { stop() } }
    fun now(s: String, g: String) = synchronized(lock) { sys = s; game = g; publish() }
    private fun seatOf(id: String) = seats.indexOf(id)
    private fun publish() {
        for ((id, c) in conns) c.push(JSONObject().put("t", "you").put("p", seatOf(id)).put("sys", sys).put("game", game).toString())
        onPlayers(seats.count { it != null && conns.containsKey(it) })
    }
    private fun handle(c: Conn, text: String) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (m.optString("t")) {
            "ping" -> c.push("{\"t\":\"pong\"}")
            "b" -> { val p = c.seat; val k = m.optInt("k", -1); if (p in 0..3 && k in 0..11) onButton(p, k, if (m.optInt("v") != 0) 1 else 0) }
            "menu" -> if (c.seat == 0) onMenu()
            "join" -> synchronized(lock) {
                val id = m.optString("id").take(40); if (id.length < 6) return
                conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
                if (seatOf(id) < 0) {
                    // A free seat, or one whose phone has gone away.
                    val free = seats.indexOfFirst { it == null }.takeIf { it >= 0 } ?: seats.indexOfFirst { it != null && !conns.containsKey(it) }
                    if (free >= 0) seats[free] = id
                }
                conns[id] = c; c.pid = id; c.seat = seatOf(id); publish()
            }
        }
    }
    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); for (k in 0..11) if (c.seat in 0..3) onButton(c.seat, k, 0); publish() }
    }
    private fun games(): String {
        val list = JSONArray(asset("retro/games.json")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "[]")
        for (i in 0 until list.length()) list.getJSONObject(i).let { it.put("saved", File(states, safe(it.optString("id"))).length() > 0) }
        return list.toString()
    }
    /** A game that is not packed in the app is fetched once from its address in the game list, then kept on the box. */
    private fun fetched(name: String): File? {
        val f = File(File(dir, "roms").apply { mkdirs() }, name.replace(Regex("[^A-Za-z0-9._-]"), "").ifEmpty { "x" }); if (f.length() > 0) return f
        val list = JSONArray(asset("retro/games.json")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "[]")
        val url = (0 until list.length()).map { list.getJSONObject(it) }.firstOrNull { it.optString("file") == name }?.optString("url").orEmpty()
        if (!url.startsWith("https://")) return null
        return runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
            val raw = c.inputStream.use { it.readBytes() }
            val bytes = if (url.substringBefore('?').endsWith(".zip")) java.util.zip.ZipInputStream(raw.inputStream()).use { z -> z.nextEntry; z.readBytes() } else raw
            val tmp = File(f.path + ".tmp"); tmp.writeBytes(bytes); tmp.renameTo(f); f.takeIf { it.length() > 0 }
        }.getOrNull()
    }
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "").take(60).ifEmpty { "x" }
    private fun text(code: NanoHTTPD.Response.Status, s: String, type: String = "text/plain") = NanoHTTPD.newFixedLengthResponse(code, type, s).also { it.addHeader("Cache-Control", "no-store") }
    private fun mime(p: String) = when (p.substringAfterLast('.')) { "html" -> "text/html; charset=utf-8"; "js" -> "application/javascript; charset=utf-8"; "css" -> "text/css"; "json" -> "application/json"; "wasm" -> "application/wasm"; "png" -> "image/png"; else -> "application/octet-stream" }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)
    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val local = session.remoteIpAddress == "127.0.0.1"
        if (uri.contains("..")) return text(NanoHTTPD.Response.Status.NOT_FOUND, "Not found")
        if (uri == "/ping") return text(NanoHTTPD.Response.Status.OK, "ok").also { it.addHeader("Access-Control-Allow-Origin", "*") }
        if (uri == "/gn.png") { val f = logoFile?.takeIf { it.isFile } ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "image/png", f.inputStream()).also { it.addHeader("Cache-Control", "max-age=86400") } }
        if (uri == "/games.json") return text(NanoHTTPD.Response.Status.OK, games(), "application/json")
        if (uri.startsWith("/state/")) {
            val f = File(states, safe(uri.removePrefix("/state/")))
            if (session.method == NanoHTTPD.Method.POST) {
                if (!local) return text(NanoHTTPD.Response.Status.FORBIDDEN, "no")
                val n = session.headers["content-length"]?.toIntOrNull() ?: 0
                if (n <= 0 || n > 24_000_000) return text(NanoHTTPD.Response.Status.BAD_REQUEST, "size")
                val buf = ByteArray(n); var got = 0
                while (got < n) { val r = session.inputStream.read(buf, got, n - got); if (r < 0) break; got += r }
                if (got != n) return text(NanoHTTPD.Response.Status.BAD_REQUEST, "short")
                val tmp = File(states, f.name + ".tmp"); tmp.writeBytes(buf); tmp.renameTo(f)
                return text(NanoHTTPD.Response.Status.OK, "ok")
            }
            if (!f.isFile) return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/octet-stream", f.inputStream(), f.length()).also { it.addHeader("Cache-Control", "no-store") }
        }
        val path = when { uri == "/" || uri == "/index.html" -> "retro/pad.html"; uri.startsWith("/tv/") || uri.startsWith("/roms/") -> "retro" + uri; else -> null }
        val bytes = path?.let { p -> asset(p)?.use { it.readBytes() } ?: if (uri.startsWith("/roms/")) fetched(uri.removePrefix("/roms/"))?.readBytes() else null } ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "Not found")
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime(path), java.io.ByteArrayInputStream(bytes), bytes.size.toLong()).also { it.addHeader("Cache-Control", if (path.contains("/data/")) "max-age=86400" else "no-store") }
    }

    inner class Conn(h: NanoHTTPD.IHTTPSession) : NanoWSD.WebSocket(h) {
        @Volatile var pid: String? = null
        @Volatile var seat = -1
        fun push(s: String) { try { send(s) } catch (_: Exception) {} }
        override fun onOpen() {}
        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) { left(this) }
        override fun onMessage(message: NanoWSD.WebSocketFrame) { runCatching { handle(this, message.textPayload.orEmpty()) } }
        override fun onPong(pong: NanoWSD.WebSocketFrame) {}
        override fun onException(exception: IOException) { left(this) }
    }
}

/** Retro Arcade: classic consoles on the TV, phones as the controllers. */
class MainActivity : Activity() {
    private var hub: RetroHub? = null
    private var web: WebView? = null
    private val ui = Handler(Looper.getMainLooper())

    private fun js(code: String) { ui.post { web?.evaluateJavascript(code, null) } }
    /** Sound in a web page needs one touch before it may start; the game waits for its sound, so give it that touch. */
    private fun tap() { val w = web ?: return; val t = SystemClock.uptimeMillis()
        for (a in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(t, t + 20, a, w.width / 2f, w.height / 2f, 0); w.dispatchTouchEvent(e); e.recycle() } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        var h: RetroHub? = null; var port = 0
        for (p in intArrayOf(8422, 8423, 8424)) { val t = RetroHub(p, { path -> runCatching { assets.open(path) }.getOrNull() }, File(filesDir, "retro")); if (runCatching { t.start(30000, true) }.isSuccess) { h = t; port = p; break } else t.shutdown() }
        if (h == null) { Toast.makeText(this, "Could not start Retro Arcade on this box", Toast.LENGTH_LONG).show(); finish(); return }
        hub = h; h.logoFile = File(cacheDir, "games-night.png")
        val w = try { WebView(this) } catch (_: Throwable) { Toast.makeText(this, "This box has no web engine for Retro Arcade", Toast.LENGTH_LONG).show(); finish(); return }
        web = w
        w.setBackgroundColor(0xFF05061C.toInt())
        w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false }
        w.webViewClient = WebViewClient(); w.webChromeClient = WebChromeClient()
        w.addJavascriptInterface(object {
            @JavascriptInterface fun close() { ui.post { finish() } }
            @JavascriptInterface fun now(sys: String, title: String) { h.now(sys.take(8), title.take(60)); if (sys.isNotEmpty()) { ui.postDelayed({ tap() }, 300); ui.postDelayed({ tap() }, 2500) } }
        }, "A")
        h.onButton = { p, k, v -> js("pad($p,$k,$v)") }
        h.onMenu = { js("leave()") }
        h.onPlayers = { n -> js("players($n)") }
        setContentView(w)
        w.loadUrl("http://127.0.0.1:$port/tv/index.html")
    }

    /** The TV remote: arrows and OK work the game list and play as controller 1; Back saves and returns to the list, then leaves. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 4; KeyEvent.KEYCODE_DPAD_DOWN -> 5; KeyEvent.KEYCODE_DPAD_LEFT -> 6; KeyEvent.KEYCODE_DPAD_RIGHT -> 7
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> 8
            KeyEvent.KEYCODE_BUTTON_B -> 0; KeyEvent.KEYCODE_BUTTON_X -> 9; KeyEvent.KEYCODE_BUTTON_Y -> 1; KeyEvent.KEYCODE_BUTTON_L1 -> 10; KeyEvent.KEYCODE_BUTTON_R1 -> 11
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> 3; KeyEvent.KEYCODE_BUTTON_SELECT -> 2
            KeyEvent.KEYCODE_BACK -> { if (e.action == KeyEvent.ACTION_UP) js("back()"); return true }
            else -> return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) js("pad(0,$k,1)") else if (e.action == KeyEvent.ACTION_UP) js("pad(0,$k,0)")
        return true
    }
    override fun onPause() { js("save()"); web?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onDestroy() { hub?.shutdown(); web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null; super.onDestroy() }
}
