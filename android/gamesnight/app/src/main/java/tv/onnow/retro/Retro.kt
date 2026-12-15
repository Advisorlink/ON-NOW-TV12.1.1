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
import android.widget.FrameLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** The scan-to-join picture for the TV screen. */
    @Volatile var qr: () -> ByteArray? = { null }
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
    /** Where the games library lives, first that answers wins. Empty: only the games packed in the app. */
    @Volatile var library: List<String> = emptyList()
    private val libFile = File(dir, "library.json")
    @Volatile private var remote: JSONArray = runCatching { JSONArray(libFile.readText()) }.getOrDefault(JSONArray())
    @Volatile private var remoteAt = 0L
    /** Reads the library from the server; with no answer the last list this box saw stays. */
    private fun refresh() {
        if (library.isEmpty() || SystemClock.elapsedRealtime() - remoteAt < 30000 && remoteAt != 0L) return
        for (u in library) {
            val got = runCatching {
                val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 6000; c.readTimeout = 10000
                if (c.responseCode != 200) return@runCatching null
                val base = u.substringBeforeLast("retro/games"); val src = JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).getJSONArray("games"); val out = JSONArray()
                for (i in 0 until src.length()) { val g = src.getJSONObject(i); if (g.optString("sys") !in setOf("nes", "snes")) continue
                    g.put("url", base + g.optString("rom")); for (k in arrayOf("cover", "snap")) if (g.optString(k).let { it.isNotEmpty() && it != "null" }) g.put(k, base + g.optString(k)) else g.remove(k); out.put(g) }
                out
            }.getOrNull()?.takeIf { it.length() > 0 } ?: continue
            remote = got; remoteAt = SystemClock.elapsedRealtime(); runCatching { libFile.writeText(got.toString()) }; return
        }
        remoteAt = SystemClock.elapsedRealtime()
    }
    private fun list(): JSONArray {
        val l = JSONArray(asset("retro/games.json")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "[]"); val r = remote
        val have = (0 until l.length()).map { l.getJSONObject(it).optString("id") }.toSet()
        for (i in 0 until r.length()) r.getJSONObject(i).let { if (it.optString("id") !in have) l.put(JSONObject(it.toString())) }
        return l
    }
    private fun games(): String {
        if (remote.length() > 0 && SystemClock.elapsedRealtime() - remoteAt > 30000) { remoteAt = SystemClock.elapsedRealtime(); Thread { remoteAt = 0L; refresh() }.start() } else refresh()
        val list = list()
        for (i in 0 until list.length()) list.getJSONObject(i).let { val web = webState(it.optString("id")).length() > 0; it.put("websaved", web); it.put("saved", web || nativeState(it.optString("id")).length() > 0)
            for (k in arrayOf("cover", "snap")) it.optString(k).let { u -> if (u.startsWith("https://")) it.put(k, "/img?u=" + java.net.URLEncoder.encode(u, "UTF-8")) } }
        return list.toString()
    }
    fun game(id: String): JSONObject? = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("id") == id } }
    fun rom(name: String): ByteArray? = if (name.contains("..") || name.contains('/')) null else asset("retro/roms/$name")?.use { it.readBytes() } ?: fetched(name)?.readBytes()
    fun webState(id: String) = File(states, safe(id))
    /** The built-in emulator keeps its own saved game ("n") and the cartridge's battery save ("srm"). */
    fun nativeState(id: String, ext: String = "n") = File(states, safe(id) + "." + ext)
    /** A game that is not packed in the app is fetched once from its address in the game list, then kept on the box. */
    private fun fetched(name: String): File? {
        val f = File(File(dir, "roms").apply { mkdirs() }, name.replace(Regex("[^A-Za-z0-9._-]"), "").ifEmpty { "x" }); if (f.length() > 0) return f
        val url = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("file") == name }?.optString("url").orEmpty() }
        if (!url.startsWith("https://")) return null
        return runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
            if (c.responseCode != 200) return null
            val raw = c.inputStream.use { it.readBytes() }
            val bytes = if (url.substringBefore('?').endsWith(".zip")) java.util.zip.ZipInputStream(raw.inputStream()).use { z -> z.nextEntry; z.readBytes() } else raw
            val tmp = File(f.path + ".tmp"); tmp.writeBytes(bytes); tmp.renameTo(f); f.takeIf { it.length() > 0 }
        }.getOrNull()
    }
    /** Box art and gameplay stills are fetched once and kept on the box, so the list never waits on the internet twice. */
    private fun picture(url: String): File? {
        if (!url.startsWith("https://") || library.none { url.startsWith(it.substringBeforeLast("retro/games")) }) return null
        val name = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val f = File(File(dir, "img").apply { mkdirs() }, name); if (f.length() > 0) return f
        return runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 8000; c.readTimeout = 15000
            if (c.responseCode != 200) return null
            val tmp = File(f.path + "." + Thread.currentThread().id); tmp.writeBytes(c.inputStream.use { it.readBytes() }); tmp.renameTo(f); f.takeIf { it.length() > 0 }
        }.getOrNull()
    }
    /** Fetches a game ahead of time while it is highlighted, so OK starts it straight away. */
    fun warm(id: String) { val g = game(id) ?: return; rom(g.optString("file")) }
    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "").take(60).ifEmpty { "x" }
    private fun text(code: NanoHTTPD.Response.Status, s: String, type: String = "text/plain") = NanoHTTPD.newFixedLengthResponse(code, type, s).also { it.addHeader("Cache-Control", "no-store") }
    private fun mime(p: String) = when (p.substringAfterLast('.')) { "html" -> "text/html; charset=utf-8"; "js" -> "application/javascript; charset=utf-8"; "css" -> "text/css"; "json" -> "application/json"; "wasm" -> "application/wasm"; "png" -> "image/png"; "jpg" -> "image/jpeg"; "webp" -> "image/webp"; else -> "application/octet-stream" }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)
    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val local = session.remoteIpAddress == "127.0.0.1"
        if (uri.contains("..")) return text(NanoHTTPD.Response.Status.NOT_FOUND, "Not found")
        if (uri == "/ping") return text(NanoHTTPD.Response.Status.OK, "ok").also { it.addHeader("Access-Control-Allow-Origin", "*") }
        if (uri == "/gn.png") { val f = logoFile?.takeIf { it.isFile } ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "image/png", f.inputStream()).also { it.addHeader("Cache-Control", "max-age=86400") } }
        if (uri == "/qr.png") { val b = qr() ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "image/png", java.io.ByteArrayInputStream(b), b.size.toLong()).also { it.addHeader("Cache-Control", "no-store") } }
        if (uri == "/img") { val f = picture(session.parameters["u"]?.firstOrNull().orEmpty()) ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "image/jpeg", f.inputStream(), f.length()).also { it.addHeader("Cache-Control", "max-age=2592000") } }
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
        return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, mime(path), java.io.ByteArrayInputStream(bytes), bytes.size.toLong()).also { it.addHeader("Cache-Control", if (path.contains("/data/") || path.contains("/art/")) "max-age=86400" else "no-store") }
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

/** Retro Arcade: classic consoles on the TV, phones as the controllers. Games run on an emulator built into the app; the web one is only the fallback. */
class MainActivity : Activity() {
    private var hub: RetroHub? = null
    private var web: WebView? = null
    private var root: FrameLayout? = null
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var game: Native? = null
    @Volatile private var nativeOk = true

    /** One running game on the built-in emulator. */
    private inner class Native(val id: String, val view: GLRetroView) : LifecycleOwner {
        val reg = LifecycleRegistry(this)
        @Volatile var ready = false
        override fun getLifecycle(): Lifecycle = reg
    }
    private val keys = intArrayOf(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1)

    private fun js(code: String) { ui.post { web?.evaluateJavascript(code, null) } }
    private var qrFor = ""; private var qrBytes: ByteArray? = null
    /** A QR code for the Games Night room (phones there follow into Retro), or straight to this controller page. */
    private fun qrPng(port: Int): ByteArray? {
        val url = tv.onnow.kit.Skin.roomUrl ?: runCatching { java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress }.getOrNull()?.let { "http://$it:$port" } ?: return null
        if (url == qrFor) return qrBytes
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 2)); val k = 8
        val b = android.graphics.Bitmap.createBitmap(m.width * k, m.height * k, android.graphics.Bitmap.Config.RGB_565); b.eraseColor(android.graphics.Color.WHITE)
        val px = IntArray(k * k) { android.graphics.Color.BLACK }
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) b.setPixels(px, 0, k, x * k, y * k, k, k)
        val o = java.io.ByteArrayOutputStream(); b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); b.recycle()
        qrFor = url; qrBytes = o.toByteArray(); return qrBytes
    }
    /** Sound in a web page needs one touch before it may start; the game waits for its sound, so give it that touch. */
    private fun tap() { val w = web ?: return; val t = SystemClock.uptimeMillis()
        for (a in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) { val e = MotionEvent.obtain(t, t + 20, a, w.width / 2f, w.height / 2f, 0); w.dispatchTouchEvent(e); e.recycle() } }
    /** Every button, from a phone or the remote: to the running game, otherwise to the game list. */
    private fun press(p: Int, k: Int, v: Int) { val n = game
        if (n != null) n.view.sendKeyEvent(if (v != 0) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, keys[k], p) else js("pad($p,$k,$v)") }

    private fun startNative(id: String, resume: Boolean) {
        val h = hub ?: return; if (game != null) return
        val g = h.game(id) ?: return
        Thread {
            val rom = h.rom(g.optString("file"))
            ui.post { if (rom == null) { Toast.makeText(this, "That game could not be loaded. Check the internet connection.", Toast.LENGTH_LONG).show(); js("location.replace('index.html?at=$id')") } else launch(h, g, rom, resume) }
        }.start()
    }
    private fun launch(h: RetroHub, g: JSONObject, rom: ByteArray, resume: Boolean) {
        val id = g.optString("id"); val sys = g.optString("sys"); var n: Native? = null
        try {
            val data = GLRetroViewData(this).apply {
                val lib = if (sys == "snes") "libsnes9x_libretro_android.so" else "libfceumm_libretro_android.so"
                coreFilePath = File(applicationInfo.nativeLibraryDir, lib).takeIf { it.isFile }?.absolutePath ?: lib
                gameFileBytes = rom
                val d = File(filesDir, "retro/sys").apply { mkdirs() }.absolutePath; systemDirectory = d; savesDirectory = d
                saveRAMState = h.nativeState(id, "srm").takeIf { it.length() > 0 }?.readBytes()
                rumbleEventsEnabled = false; preferLowLatencyAudio = false
            }
            val v = GLRetroView(this, data); val made = Native(id, v); n = made
            made.reg.addObserver(v); made.reg.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            root?.addView(v, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            made.reg.handleLifecycleEvent(Lifecycle.Event.ON_START); made.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            game = made
            val state = h.nativeState(id).takeIf { resume && it.length() > 0 }?.readBytes()
            made.lifecycleScope.launch { v.getGLRetroErrors().first(); fallback(made, id) }
            made.lifecycleScope.launch {
                v.getGLRetroEvents().first { it is GLRetroView.GLRetroEvents.FrameRendered }
                if (state != null) withContext(Dispatchers.IO) { runCatching { v.unserializeState(state) } }
                made.ready = true; web?.visibility = View.INVISIBLE; h.now(sys.take(8), g.optString("title").take(60))
                while (true) { delay(60000); withContext(Dispatchers.IO) { save(made) } }
            }
        } catch (t: Throwable) { fallback(n, id) }
    }
    /** The built-in emulator cannot run on this box: play this game, and the rest of this visit, on the web one. */
    private fun fallback(n: Native?, id: String) { nativeOk = false; if (n != null) close(n); js("location.replace('index.html?play=$id')") }
    private fun save(n: Native) { if (!n.ready) return; val h = hub ?: return
        runCatching { val s = n.view.serializeState(); if (s.isNotEmpty()) File(h.nativeState(n.id).path + ".tmp").let { it.writeBytes(s); it.renameTo(h.nativeState(n.id)) } }
        runCatching { val s = n.view.serializeSRAM(); if (s.isNotEmpty()) h.nativeState(n.id, "srm").writeBytes(s) } }
    private fun close(n: Native) { if (game === n) game = null; web?.visibility = View.VISIBLE
        runCatching { if (n.reg.currentState.isAtLeast(Lifecycle.State.CREATED)) n.reg.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        root?.removeView(n.view); hub?.now("", "") }
    /** Back, or Game list on controller 1: keep the game where it is and return to the list. */
    private fun leave() { val n = game; if (n == null) { js("back()"); return }; save(n); close(n); js("location.replace('index.html?at=${n.id}')") }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        val f = FrameLayout(this); f.setBackgroundColor(0xFF05061C.toInt()); root = f
        val wait = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER; setBackgroundColor(0xFF05061C.toInt())
            addView(android.widget.ProgressBar(context))
            addView(android.widget.TextView(context).apply { text = "Loading your game consoles…"; textSize = 30f; setTextColor(0xFFFFD34D.toInt()); typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = android.view.Gravity.CENTER; setPadding(0, 36, 0, 0) }) }
        f.addView(wait, FrameLayout.LayoutParams(-1, -1)); setContentView(f)
        ui.postDelayed({ if (!isFinishing && !isDestroyed) boot(f, wait) }, 60)
    }
    @SuppressLint("SetJavaScriptEnabled")
    private fun boot(f: FrameLayout, wait: View) {
        var h: RetroHub? = null; var port = 0
        for (p in intArrayOf(8422, 8423, 8424)) { val t = RetroHub(p, { path -> runCatching { assets.open(path) }.getOrNull() }, File(filesDir, "retro")); if (runCatching { t.start(30000, true) }.isSuccess) { h = t; port = p; break } else t.shutdown() }
        if (h == null) { Toast.makeText(this, "Could not start Retro Arcade on this box", Toast.LENGTH_LONG).show(); finish(); return }
        hub = h; h.logoFile = File(cacheDir, "games-night.png")
        h.library = listOf("https://onnowhub.com/launcher/api/launcher/retro/games", "https://rebrand-app-5.preview.emergentagent.com/api/launcher-admin/api/launcher/retro/games")
        val w = try { WebView(this) } catch (_: Throwable) { Toast.makeText(this, "This box has no web engine for Retro Arcade", Toast.LENGTH_LONG).show(); finish(); return }
        web = w
        w.setBackgroundColor(0xFF05061C.toInt())
        w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false }
        w.webViewClient = WebViewClient(); w.webChromeClient = WebChromeClient()
        w.addJavascriptInterface(object {
            @JavascriptInterface fun close() { ui.post { finish() } }
            @JavascriptInterface fun warm(id: String) { Thread { runCatching { h.warm(id) } }.start() }
            @JavascriptInterface fun ready() { ui.post { f.removeView(wait) } }
            @JavascriptInterface fun now(sys: String, title: String) { h.now(sys.take(8), title.take(60)); if (sys.isNotEmpty()) { ui.postDelayed({ tap() }, 300); ui.postDelayed({ tap() }, 2500) } }
            /** True when the built-in emulator takes the game; false sends the page to the web one. */
            @JavascriptInterface fun play(id: String, resume: Boolean): Boolean { if (!nativeOk) return false; ui.post { startNative(id, resume) }; return true }
        }, "A")
        h.qr = { qrPng(port) }
        h.onButton = { p, k, v -> press(p, k, v) }
        h.onMenu = { ui.post { leave() } }
        h.onPlayers = { n -> js("players($n)") }
        f.addView(w, 0); ui.postDelayed({ f.removeView(wait) }, 25000)
        w.loadUrl("http://127.0.0.1:$port/tv/index.html")
    }

    /** The TV remote: arrows and OK work the game list and play as controller 1; Back saves and returns to the list, then leaves. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val k = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 4; KeyEvent.KEYCODE_DPAD_DOWN -> 5; KeyEvent.KEYCODE_DPAD_LEFT -> 6; KeyEvent.KEYCODE_DPAD_RIGHT -> 7
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BUTTON_A -> 8
            KeyEvent.KEYCODE_BUTTON_B -> 0; KeyEvent.KEYCODE_BUTTON_X -> 9; KeyEvent.KEYCODE_BUTTON_Y -> 1; KeyEvent.KEYCODE_BUTTON_L1 -> 10; KeyEvent.KEYCODE_BUTTON_R1 -> 11
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> 3; KeyEvent.KEYCODE_BUTTON_SELECT -> 2
            KeyEvent.KEYCODE_BACK -> { if (e.action == KeyEvent.ACTION_UP) leave(); return true }
            else -> return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || game == null && k in 4..7 && e.repeatCount % 2 == 0)) press(0, k, 1) else if (e.action == KeyEvent.ACTION_UP) press(0, k, 0)
        return true
    }
    override fun onPause() { val n = game; if (n != null) { save(n); n.reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) } else js("save()"); web?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web?.onResume(); game?.reg?.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
    override fun onDestroy() { game?.let { close(it) }; hub?.shutdown(); web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null; super.onDestroy() }
}
