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
/** Which built-in player runs each console's games. */
val CORES = mapOf("snes" to "snes9x", "nes" to "fceumm", "gb" to "gambatte", "gbc" to "gambatte", "gba" to "mgba", "md" to "genesis_plus_gx", "sms" to "genesis_plus_gx",
    "gg" to "genesis_plus_gx", "atari" to "stella2014", "n64" to "mupen64plus_next_gles3", "arcade" to "fbneo")
/** Disc and big-cartridge consoles: their saved states are large, so they are written on leaving the game, not every minute. */
/** Nintendo DS on a TV box: the fast processor mode, the console's own picture size, a 32-bit picture (the 16-bit one came up black), every other frame drawn and the costly timing extras off. */
val NDS_LIGHT = mapOf("desmume_cpu_mode" to "jit", "desmume_internal_resolution" to "256x192", "desmume_color_depth" to "32-bit", "desmume_frameskip" to "1",
    "desmume_num_cores" to "4", "desmume_advanced_timing" to "disabled", "desmume_opengl_mode" to "disabled", "desmume_gfx_edgemark" to "disabled",
    "desmume_gfx_texture_scaling" to "1", "desmume_gfx_texture_smoothing" to "disabled", "desmume_gfx_texture_deposterize" to "disabled", "desmume_screens_layout" to "top/bottom")
/** Nintendo DS on a 64-bit box: melonDS with its recompiler and the picture drawn on its own thread. */
val NDS_FAST = mapOf("melonds_console_mode" to "DS", "melonds_boot_directly" to "enabled", "melonds_jit_enable" to "enabled", "melonds_jit_block_size" to "32",
    "melonds_jit_branch_optimisations" to "enabled", "melonds_jit_literal_optimisations" to "enabled", "melonds_jit_fast_memory" to "enabled",
    "melonds_threaded_renderer" to "enabled", "melonds_audio_interpolation" to "None", "melonds_screen_layout" to "Top/Bottom")
/** Nintendo DS on a 32-bit box: the lighter 2015 DeSmuME with its recompiler, drawing every third frame so the sound keeps up. */
val NDS_2015 = mapOf("desmume_cpu_mode" to "jit", "desmume_jit_block_size" to "100", "desmume_frameskip" to "2", "desmume_num_cores" to "4",
    "desmume_advanced_timing" to "disabled", "desmume_internal_resolution" to "256x192", "desmume_gfx_edgemark" to "disabled", "desmume_screens_layout" to "top/bottom")
val HEAVY = setOf("ps1", "sat", "dc", "psp", "nds")
val STICKS = setOf("n64", "dc", "psp")
/** The classic arcade player would otherwise stop at two "type OK" notices before every game. */
val MAME_QUIET = mapOf("mame2003_skip_disclaimer" to "enabled", "mame2003_skip_warnings" to "enabled")
/** That player numbers its buttons differently: the pad's bottom row is buttons 1 2 3 and its top row 4 5 6, as on the other arcade player. */
val MAME_KEYS = intArrayOf(0, 8, 2, 3, 4, 5, 6, 7, 1, 10, 11, 9)
val N64_LIGHT = mapOf("mupen64plus-43screensize" to "320x240", "mupen64plus-aspect" to "4:3", "mupen64plus-FrameDuping" to "True", "mupen64plus-cpucore" to "dynamic_recompiler",
    "mupen64plus-rdp-plugin" to "gliden64", "mupen64plus-rsp-plugin" to "hle", "mupen64plus-EnableLegacyBlending" to "True", "mupen64plus-EnableFragmentDepthWrite" to "False",
    "mupen64plus-EnableN64DepthCompare" to "False", "mupen64plus-EnableHWLighting" to "False", "mupen64plus-EnableLODEmulation" to "False", "mupen64plus-EnableCopyColorToRDRAM" to "Off",
    "mupen64plus-EnableCopyDepthToRDRAM" to "Off", "mupen64plus-EnableCopyAuxToRDRAM" to "False", "mupen64plus-BilinearMode" to "standard", "mupen64plus-MultiSampling" to "0",
    "mupen64plus-FXAA" to "0", "mupen64plus-txFilterMode" to "None", "mupen64plus-txEnhancementMode" to "None", "mupen64plus-EnableShadersStorage" to "True", "mupen64plus-Framerate" to "Original")

/** The shortest a button press lasts for the game, however quick the tap: about four pictures. */
const val HOLD_MS = 70L
/** After a game closes or Back is pressed, phone buttons that open things are ignored this long. */
const val QUIET_MS = 3000L
private val OPENERS = setOf(0, 1, 3, 8)

class RetroHub(port: Int, private val asset: (String) -> InputStream?, private val dir: File) : NanoWSD(port) {
    private val lock = Any()
    private val conns = HashMap<String, Conn>()
    private val seats = arrayOfNulls<String>(4)
    private var sys = ""; private var game = ""
    @Volatile var onButton: (Int, Int, Int) -> Unit = { _, _, _ -> }
    @Volatile var onMenu: () -> Unit = {}
    @Volatile var onStick: (Int, Float, Float, Boolean) -> Unit = { _, _, _, _ -> }
    @Volatile var onPlayers: (Int) -> Unit = {}
    var logoFile: File? = null
    /** The scan-to-join picture for the TV screen. */
    @Volatile var qr: () -> ByteArray? = { null }
    private val states = File(dir, "states").apply { mkdirs() }

    private val out = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun shutdown() { runCatching { stop() }; out.shutdown() }
    /** True while a game is on screen: nothing is downloaded behind it, so the game keeps the whole box to itself. */
    @Volatile var playing = false
    fun now(s: String, g: String) = synchronized(lock) { sys = s; game = g; playing = s.isNotEmpty(); publish() }
    /** The console whose game list is open on the TV: phones wear its controller before a game starts. */
    private var browse = ""
    fun look(s: String) = synchronized(lock) { browse = s; publish() }
    private fun seatOf(id: String) = seats.indexOf(id)
    private fun publish() {
        for ((id, c) in conns) c.push(JSONObject().put("t", "you").put("p", seatOf(id)).put("sys", sys.ifEmpty { browse }).put("game", game).toString())
        onPlayers(seats.count { it != null && conns.containsKey(it) })
    }
    private fun handle(c: Conn, text: String) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return
        when (m.optString("t")) {
            "ping" -> c.push("{\"t\":\"pong\"}")
            "b" -> { val k = m.optInt("k", -1)
                // An arcade pad's two white buttons press Start for player 1 or 2, whichever phone they are on.
                val p = if (k == 3 && m.has("as") && c.seat in 0..3) m.optInt("as").coerceIn(0, 1) else c.seat; if (p in 0..3 && k in 0..17) onButton(p, k, if (m.optInt("v") != 0) 1 else 0) }
            // The thumb stick: how far it is pushed each way, -1 to 1. "off" means the phone went back to the arrows.
            "a" -> { val p = c.seat; if (p in 0..3) onStick(p, m.optDouble("x", 0.0).toFloat().coerceIn(-1f, 1f), m.optDouble("y", 0.0).toFloat().coerceIn(-1f, 1f), m.optInt("off") != 0) }
            "menu" -> if (c.seat in 0..3) onMenu()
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
        if (conns[id] === c) { conns.remove(id); for (k in 0..13) if (c.seat in 0..3) onButton(c.seat, k, 0); publish() }
    }
    /** Where the games library lives, first that answers wins. Empty: only the games packed in the app. */
    @Volatile var library: List<String> = emptyList()
    private val libFile = File(dir, "library.json"); private val baseFile = File(dir, "library.base"); private val thumbs = File(dir, "thumb")
    @Volatile private var remote: JSONArray = runCatching { JSONArray(libFile.readText()) }.getOrDefault(JSONArray())
    @Volatile private var remoteAt = 0L
    @Volatile private var asking = false
    private fun fetchLib(u: String): JSONArray? = runCatching {
        val c = java.net.URL(u).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 6000; c.readTimeout = 12000
        if (c.responseCode != 200) return@runCatching null
        val base = u.substringBeforeLast("retro/games"); val src = JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).getJSONArray("games"); val out = JSONArray()
        for (i in 0 until src.length()) { val g = src.getJSONObject(i); if (g.optString("sys") !in CORES) continue
            g.put("url", base + g.optString("rom")); for (k in arrayOf("cover", "snap")) if (g.optString(k).let { it.isNotEmpty() && it != "null" }) g.put(k, base + g.optString(k)) else g.remove(k); out.put(g) }
        out
    }.getOrNull()?.takeIf { it.length() > 0 }
    /**
     * Reads the library from the server; with no answer the last list this box saw stays. Every server is asked at once and the
     * quickest one with games is used (games then download from that same server), so one slow server no longer slows every box.
     * The server used last time gets a short head start, so a box does not hop between two that are equally quick.
     */
    private fun refresh() {
        if (library.isEmpty() || SystemClock.elapsedRealtime() - remoteAt < 30000 && remoteAt != 0L) return
        val q = java.util.concurrent.LinkedBlockingQueue<Pair<String, JSONArray>>(); val none = JSONArray()
        library.forEach { u -> Thread { q.put(u to (fetchLib(u) ?: none)) }.start() }
        // The quickest server that answers comes first; a slower one only adds the games the quick one does not have.
        // (A game added on one server used to stay invisible while a quicker server without it kept winning.)
        // With a list already on the box this runs behind the scenes, so it can wait for a slow server; the very first visit does not.
        val got = ArrayList<Pair<String, JSONArray>>(); var left = library.size; val patience = if (remote.length() == 0) 2500L else 9000L
        while (left > 0) {
            val g = q.poll(if (got.isEmpty()) 20000L else patience, java.util.concurrent.TimeUnit.MILLISECONDS) ?: break; left--
            if (g.second.length() > 0) got.add(g)
        }
        remoteAt = SystemClock.elapsedRealtime()
        if (got.isEmpty()) return
        val list = JSONArray(); val have = HashSet<String>()
        for ((_, l) in got) for (i in 0 until l.length()) l.getJSONObject(i).let { if (have.add(it.optString("id"))) list.put(it) }
        remote = list; runCatching { libFile.writeText(list.toString()); baseFile.writeText(got[0].first.substringBeforeLast("retro/games")) }
    }
    private fun list(): JSONArray {
        val l = JSONArray(asset("retro/games.json")?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "[]"); val r = remote
        val have = (0 until l.length()).map { l.getJSONObject(it).optString("id") }.toSet()
        for (i in 0 until r.length()) r.getJSONObject(i).let { if (it.optString("id") !in have) l.put(JSONObject(it.toString())) }
        return l
    }
    private fun games(): String {
        // With a list already on the box the page gets it at once and the servers are asked behind the scenes (the page asks again a few seconds later).
        if (remote.length() > 0) { if (!asking && (remoteAt == 0L || SystemClock.elapsedRealtime() - remoteAt > 30000)) { asking = true; Thread { try { remoteAt = 0L; refresh() } finally { asking = false } }.start() } } else refresh()
        val list = list()
        for (i in 0 until list.length()) list.getJSONObject(i).let { val web = webState(it.optString("id")).length() > 0; it.put("websaved", web); it.put("saved", web || nativeState(it.optString("id")).length() > 0)
            it.optString("cover").let { u -> if (u.startsWith("https://")) it.put("thumb", "/thumb?id=" + safe(it.optString("id")) + "&u=" + java.net.URLEncoder.encode(u, "UTF-8")) }
            for (k in arrayOf("cover", "snap")) it.optString(k).let { u -> if (u.startsWith("https://")) it.put(k, "/img?u=" + java.net.URLEncoder.encode(u, "UTF-8")) } }
        // System files that arcade games need are fetched with the game, never listed.
        val shown = JSONArray(); for (i in 0 until list.length()) list.getJSONObject(i).let { if (!it.optBoolean("hidden")) shown.put(it) }
        return shown.toString()
    }
    /** The library as the TV menu reads it. */
    fun gamesJson() = games()
    fun game(id: String): JSONObject? = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("id") == id } }
    /** The game as a file on the box, fetched first if it is not here yet (the newer players read the file themselves). */
    fun romFile(name: String): File? = if (name.contains("..") || name.contains('/')) null else fetched(name)
    fun rom(name: String): ByteArray? = if (name.contains("..") || name.contains('/')) null else asset("retro/roms/$name")?.use { it.readBytes() } ?: fetched(name)?.readBytes()
    fun webState(id: String) = File(states, safe(id))
    /** The built-in emulator keeps its own saved game ("n") and the cartridge's battery save ("srm"). */
    fun nativeState(id: String, ext: String = "n") = File(states, safe(id) + "." + ext)
    /** A game that is not packed in the app is fetched once from its address in the game list, then kept on the box. */
    /** Told how far a big game's download has got, 0 to 100. */
    @Volatile var onFetch: ((String, Int) -> Unit)? = null
    private val fetching = HashMap<String, Any>()
    /** One download per game at a time: a second asker waits for the first and then finds the finished file. */
    private fun fetched(name: String): File? { val lock = synchronized(fetching) { fetching.getOrPut(name) { Any() } }; return synchronized(lock) { fetchOne(name) } }
    private fun fetchOne(name: String): File? {
        val f = File(File(dir, "roms").apply { mkdirs() }, name.replace(Regex("[^A-Za-z0-9._-]"), "").ifEmpty { "x" }); if (f.length() > 0) { f.setLastModified(System.currentTimeMillis()); return f }
        val url = list().let { l -> (0 until l.length()).map { l.getJSONObject(it) }.firstOrNull { it.optString("file") == name }?.optString("url").orEmpty() }
        if (!url.startsWith("https://")) return null
        val tmp = File(f.path + ".tmp")
        return runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
            if (c.responseCode != 200) return null
            if (url.substringBefore('?').endsWith(".zip")) tmp.writeBytes(java.util.zip.ZipInputStream(c.inputStream).use { z -> z.nextEntry; z.readBytes() })
            else {
                // Written straight to the box as it arrives: a disc game is far too big to hold in memory.
                val total = c.contentLengthLong; val room = f.parentFile!!
                if (total > 0) {
                    // Not enough space: the big games played longest ago make way.
                    room.listFiles()?.filter { it.length() > (64L shl 20) }?.sortedBy { it.lastModified() }?.forEach { if (room.usableSpace < total + (300L shl 20)) it.delete() }
                    if (room.usableSpace < total + (100L shl 20)) return null
                }
                var got = 0L; var last = -1; val buf = ByteArray(1 shl 16)
                c.inputStream.use { i -> tmp.outputStream().use { o -> while (true) { val r = i.read(buf); if (r < 0) break; o.write(buf, 0, r); got += r
                    if (total > (1L shl 20)) { val pc = (got * 100 / total).toInt(); if (pc != last) { last = pc; onFetch?.invoke(name, pc) } } } } }
                if (total > 0 && got != total) { tmp.delete(); return null }
            }
            tmp.renameTo(f); f.takeIf { it.length() > 0 }
        }.getOrElse { tmp.delete(); null }
    }
    /** Box art and gameplay stills are fetched once and kept on the box, so the list never waits on the internet twice. */
    private fun picture(url: String): File? {
        if (!url.startsWith("https://") || library.none { url.startsWith(it.substringBeforeLast("retro/games")) }) return null
        val name = java.security.MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
        val f = File(File(dir, "img").apply { mkdirs() }, name); if (f.length() > 0) return f
        if (playing) return null
        return runCatching {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection; c.connectTimeout = 8000; c.readTimeout = 15000
            if (c.responseCode != 200) return null
            val tmp = File(f.path + "." + Thread.currentThread().id); tmp.writeBytes(c.inputStream.use { it.readBytes() }); tmp.renameTo(f); f.takeIf { it.length() > 0 }
        }.getOrNull()
    }
    /** True once this box holds the small box art for the list. */
    fun hasThumbs() = (thumbs.list()?.size ?: 0) > 1
    /** All the small box art comes from the server as one file, fetched again only when the server says it changed. */
    fun preload() {
        refresh(); val base = runCatching { baseFile.readText() }.getOrDefault(""); if (!base.startsWith("https://")) return
        val mark = File(thumbs.apply { mkdirs() }, ".tag")
        runCatching {
            val c = java.net.URL(base + "retro/thumbs").openConnection() as java.net.HttpURLConnection; c.connectTimeout = 8000; c.readTimeout = 20000
            runCatching { mark.readText() }.getOrNull()?.takeIf { it.startsWith(base + " ") && hasThumbs() }?.let { c.setRequestProperty("If-None-Match", it.substringAfter(' ')) }
            if (c.responseCode != 200) return@runCatching
            val keep = HashSet<String>()
            java.util.zip.ZipInputStream(c.inputStream.buffered()).use { z -> while (true) { val e = z.nextEntry ?: break; val n = safe(e.name.substringBeforeLast('.')) + ".jpg"
                val tmp = File(thumbs, "$n.tmp"); tmp.writeBytes(z.readBytes()); tmp.renameTo(File(thumbs, n)); keep.add(n) } }
            thumbs.listFiles()?.forEach { if (it.name != ".tag" && it.name !in keep) it.delete() }
            mark.writeText(base + " " + c.getHeaderField("ETag").orEmpty())
        }
    }
    private fun thumb(id: String): File? = File(thumbs, safe(id) + ".jpg").takeIf { it.length() > 0 }
    /** Fetches a game ahead of time while it is highlighted, so OK starts it straight away. */
    fun warm(id: String) { if (playing) return; val g = game(id) ?: return; romFile(g.optString("file")) }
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
        if (uri == "/thumb") { val small = thumb(session.parameters["id"]?.firstOrNull().orEmpty())
            val f = small ?: picture(session.parameters["u"]?.firstOrNull().orEmpty()) ?: return text(NanoHTTPD.Response.Status.NOT_FOUND, "")
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "image/jpeg", f.inputStream(), f.length()).also { it.addHeader("Cache-Control", if (small != null) "max-age=2592000" else "no-store") } }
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
        /** Sent from its own thread: Android refuses network writes made from the screen thread, and the menu runs there. */
        fun push(s: String) { runCatching { out.execute { try { send(s) } catch (_: Exception) {} } } }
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
    /** The console rail and game library, drawn by the app itself; without it the web page draws the older menu. */
    private var menu: tv.onnow.rail.ArcadeMenu? = null
    @Volatile private var webPlay = false
    private var port = 0
    private var wait: View? = null; @Volatile private var waitDone = false
    /** The app's own menu cannot run on this box: the web page draws the older one instead. */
    private fun menuFailed() { val m = menu ?: return; menu = null; runCatching { root?.removeView(m); m.dispose() }; webPlay = false; web?.visibility = View.VISIBLE; web?.loadUrl("http://127.0.0.1:$port/tv/index.html") }
    private fun waitOver() { pageReady = true; if (artReady) { waitDone = true; (wait as? Loading)?.let { root?.removeView(it) } } }
    /** Reads the library off the screen thread and hands it to the menu; with a game id the menu opens on that game. */
    private fun refreshGames(at: String? = null) { val h = hub ?: return; val m = menu ?: return
        Thread { runCatching { m.setGames(h.gamesJson()) }; ui.post { if (at != null && menu === m) runCatching { m.focus(at) }.onFailure { menuFailed() }; waitOver() } }.start() }
    /** Back on the menu, after a game or when one could not start. */
    private fun toList(id: String?) { val m = menu
        if (m == null) { js(if (id == null) "location.replace('index.html')" else "location.replace('index.html?at=$id')"); return }
        webPlay = false; m.loading(null); m.visibility = View.VISIBLE; refreshGames(id) }
    /** The backup player in the web page takes this game. */
    private fun webStart(id: String, resume: Boolean) { val m = menu
        if (m != null) { webPlay = true; m.loading(null); m.visibility = View.GONE; web?.visibility = View.VISIBLE; web?.loadUrl("http://127.0.0.1:$port/tv/index.html?play=$id" + if (resume) "&resume=1" else "") }
        else js("location.replace('index.html?play=$id')") }

    /** One running game on the built-in emulator. */
    /** Which Nintendo DS emulator this box got: melonDS on 64-bit, the lighter 2015 DeSmuME on 32-bit, else the standard one. */
    private fun dsCore() = listOf("melonds", "desmume2015").firstOrNull { File(applicationInfo.nativeLibraryDir, "lib${it}_libretro_android.so").isFile } ?: "desmume"
    private inner class Native(val id: String, val view: GLRetroView, val sys: String = "", val core: String = "") : LifecycleOwner {
        /** Nintendo 64 games steer with a stick: the arrows held by each player, turned into a stick push. */
        val held = Array(4) { BooleanArray(4) }
        val held2 = Array(4) { BooleanArray(4) }
        val stick = BooleanArray(4)
        val reg = LifecycleRegistry(this)
        @Volatile var ready = false
        override fun getLifecycle(): Lifecycle = reg
    }
    private val keys = intArrayOf(KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2)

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
    private fun stick(p: Int, x: Float, y: Float, off: Boolean) { val n = game ?: return; if (n.sys !in STICKS) return
        n.stick[p] = !off; n.view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, if (off) 0f else x, if (off) 0f else y, p) }
    @Volatile private var starting: String? = null
    /** When each button last went down, and a count that tells a late "up" it has been overtaken by a newer press. */
    private val downAt = Array(4) { LongArray(18) }; private val taps = Array(4) { IntArray(18) }
    /** Phones cannot open a game until this time: a thumb still on a button as a game closes must not start it again. */
    @Volatile private var quietUntil = 0L
    private fun press(p: Int, k: Int, v: Int, rep: Boolean = false, phone: Boolean = false) { val n = game
        if (n == null) { val m = menu
            if (phone && k in OPENERS && SystemClock.uptimeMillis() < quietUntil) return
            if (m == null || webPlay) js("pad($p,$k,$v)") else if (v != 0) ui.post { if (game == null && !webPlay && menu === m) runCatching { m.pad(k, rep) }.onFailure { menuFailed() } }; return }
        // The four yellow C buttons of the Nintendo 64 are the right stick to the emulator.
        if (k in 14..17) { if (n.sys == "n64") { val h = n.held2[p]; h[k - 14] = v != 0
            n.view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, (if (h[3]) 1f else 0f) - (if (h[2]) 1f else 0f), (if (h[1]) 1f else 0f) - (if (h[0]) 1f else 0f), p) }; return }
        // A phone using the thumb stick steers by how far it is pushed, so its arrow presses are left out for these consoles.
        if (k in 4..7 && n.stick[p] && n.sys in STICKS) return
        if (n.sys == "n64" && k in 4..7 && p in 0..3) { val h = n.held[p]; h[k - 4] = v != 0
            n.view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, (if (h[3]) 1f else 0f) - (if (h[2]) 1f else 0f), (if (h[1]) 1f else 0f) - (if (h[0]) 1f else 0f), p); return }
        // Dreamcast and PSP games mostly steer with the stick: the arrows move it as well as the d-pad.
        if (n.sys in setOf("dc", "psp") && k in 4..7 && p in 0..3) { val h = n.held[p]; h[k - 4] = v != 0
            n.view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, (if (h[3]) 1f else 0f) - (if (h[2]) 1f else 0f), (if (h[1]) 1f else 0f) - (if (h[0]) 1f else 0f), p) }
        // The Nintendo 64 pad has a Z trigger where this one has Select.
        val code = if (n.sys == "n64" && k == 2) KeyEvent.KEYCODE_BUTTON_L2 else keys[if (n.core == "mame2003" && k in MAME_KEYS.indices) MAME_KEYS[k] else k]
        if (p !in 0..3 || k !in 0..17) { n.view.sendKeyEvent(if (v != 0) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, p); return }
        // A game reads its buttons once per picture. A quick tap whose press and release arrive together would be over before the game looked,
        // so every press is held for at least a few pictures before its release is passed on.
        val now = SystemClock.uptimeMillis()
        if (v != 0) { downAt[p][k] = now; taps[p][k]++; n.view.sendKeyEvent(KeyEvent.ACTION_DOWN, code, p); return }
        val held = now - downAt[p][k]; val tap = taps[p][k]
        if (held >= HOLD_MS) n.view.sendKeyEvent(KeyEvent.ACTION_UP, code, p)
        else ui.postDelayed({ if (game === n && taps[p][k] == tap) n.view.sendKeyEvent(KeyEvent.ACTION_UP, code, p) }, HOLD_MS - held) }

    private fun startNative(id: String, resume: Boolean) {
        val h = hub ?: return; if (game != null) return
        val g = h.game(id) ?: return
        Thread {
            val old = g.optString("sys") in setOf("snes", "nes")
            // Only this game's own download is shown, and only while it is being started (games are also fetched quietly while highlighted).
            val mine = g.optString("file"); starting = id
            h.onFetch = { name, pc -> if (name == mine && starting == id) { js("window.prog&&prog($pc)"); ui.post { if (game == null && starting == id) menu?.loading("Getting " + g.optString("title").take(40) + " ready…  $pc%") } } }
            // PSP games draw their menus and text with files the player keeps beside it: unpack them the first time.
            if (g.optString("sys") == "psp") runCatching { val d = File(filesDir, "retro/sys").apply { mkdirs() }
                if (!File(d, "PPSSPP/ppge_atlas.zim").isFile) java.util.zip.ZipInputStream(assets.open("retro/ppsspp.zip")).use { z -> while (true) { val e = z.nextEntry ?: break; val o = File(d, e.name)
                    if (!o.canonicalPath.startsWith(d.canonicalPath)) continue
                    if (e.isDirectory) o.mkdirs() else { o.parentFile?.mkdirs(); o.outputStream().use { out -> z.copyTo(out) } } } } }
            // An arcade game often needs its parent game or its machine's system file beside it: fetch those first (the ones the library has).
            g.optJSONArray("needs")?.let { n -> for (i in 0 until n.length()) runCatching { h.romFile(n.optString(i) + ".zip") } }
            val file = if (old) null else h.romFile(g.optString("file"))
            val rom = if (old) h.rom(g.optString("file")) else if (file != null) ByteArray(0) else null
            ui.post { starting = null; h.onFetch = null
                if (rom == null) { Toast.makeText(this, "That game could not be loaded. Check the internet connection and the free space on this box.", Toast.LENGTH_LONG).show(); toList(id) } else launch(h, g, rom, resume, file) }
        }.start()
    }
    private fun launch(h: RetroHub, g: JSONObject, rom: ByteArray, resume: Boolean, file: File? = null) {
        val id = g.optString("id"); val sys = g.optString("sys"); var n: Native? = null
        // Arcade games come in two families; the library says which player each one fits.
        val core = if (sys == "arcade" && g.optString("core") == "mame2003") "mame2003" else CORES[sys] ?: "fceumm"
        try {
            val data = GLRetroViewData(this).apply {
                // Nintendo DS: the faster emulator is only built for 64-bit boxes; 32-bit ones keep the older one.
                val ds = if (sys == "nds") dsCore() else ""; val fastDs = ds != "desmume" && ds != ""
                val lib = "lib" + (if (fastDs) ds else core) + "_libretro_android.so"
                coreFilePath = File(applicationInfo.nativeLibraryDir, lib).takeIf { it.isFile }?.absolutePath ?: lib
                if (file != null) gameFilePath = file.absolutePath else gameFileBytes = rom
                val d = File(filesDir, "retro/sys").apply { mkdirs() }.absolutePath; systemDirectory = d; savesDirectory = d
                saveRAMState = h.nativeState(id, "srm").takeIf { it.length() > 0 && (!fastDs || h.nativeState(id, ds).isFile) }?.readBytes()   // saves made by the older DS emulator do not fit the new one
                rumbleEventsEnabled = false; preferLowLatencyAudio = false
                // Nintendo 64 is the heaviest cartridge console for these boxes: draw at the console's own size and leave out the costly extras.
                if (sys == "nds") variables = (when (ds) { "melonds" -> NDS_FAST; "desmume2015" -> NDS_2015; else -> NDS_LIGHT }).map { com.swordfish.libretrodroid.Variable(it.key, it.value) }.toTypedArray()
                if (core == "mame2003") variables = MAME_QUIET.map { com.swordfish.libretrodroid.Variable(it.key, it.value) }.toTypedArray()
                if (sys == "n64") variables = N64_LIGHT.map { com.swordfish.libretrodroid.Variable(it.key, it.value) }.toTypedArray()
            }
            val v = GLRetroView(this, data); val made = Native(id, v, sys, core); n = made
            made.reg.addObserver(v); made.reg.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            root?.addView(v, 0, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            made.reg.handleLifecycleEvent(Lifecycle.Event.ON_START); made.reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            game = made
            val state = h.nativeState(id).takeIf { resume && it.length() > 0 && (sys != "nds" || dsCore() == "desmume" || h.nativeState(id, dsCore()).isFile) }?.readBytes()
            made.lifecycleScope.launch { val code = v.getGLRetroErrors().first(); fallback(made, id, sys, "code $code") }
            // A game that shows nothing after half a minute is not going to: back to the list rather than a frozen screen.
            ui.postDelayed({ if (game === made && !made.ready) { close(made); Toast.makeText(this, "That game did not start (no picture after 30 seconds).", Toast.LENGTH_LONG).show(); toList(id) } }, 30000)
            made.lifecycleScope.launch {
                v.getGLRetroEvents().first { it is GLRetroView.GLRetroEvents.FrameRendered }
                if (state != null) withContext(Dispatchers.IO) { runCatching { v.unserializeState(state) } }
                made.ready = true; web?.visibility = View.INVISIBLE; menu?.let { it.visibility = View.GONE; it.loading(null); it.rest() }; h.now(sys.take(8), g.optString("title").take(60))
            }
        } catch (t: Throwable) { fallback(n, id, sys, t.javaClass.simpleName) }
    }
    /** The built-in emulator cannot run on this box: play this game, and the rest of this visit, on the web one. */
    private fun fallback(n: Native?, id: String, sys: String = "snes", why: String = "") {
        // Only Super Nintendo and NES have a backup player; a newer console that will not start goes back to the list.
        if (sys !in setOf("snes", "nes")) { if (n != null) close(n); Toast.makeText(this, "This game could not start on this box" + (if (why.isEmpty()) "." else " ($why)."), Toast.LENGTH_LONG).show(); toList(id); return }
        nativeOk = false; if (n != null) close(n); Toast.makeText(this, "Using the backup player for this game. Sound may be rougher.", Toast.LENGTH_LONG).show(); webStart(id, false) }
    private fun save(n: Native) { if (!n.ready) return; val h = hub ?: return
        runCatching { val s = n.view.serializeState(); if (s.isNotEmpty()) File(h.nativeState(n.id).path + ".tmp").let { it.writeBytes(s); it.renameTo(h.nativeState(n.id)) } }
        runCatching { val s = n.view.serializeSRAM(); if (s.isNotEmpty()) h.nativeState(n.id, "srm").writeBytes(s) }
        if (n.sys == "nds" && dsCore() != "desmume") runCatching { h.nativeState(n.id, dsCore()).writeText("1") } }
    private fun close(n: Native) { if (game === n) game = null; web?.visibility = View.VISIBLE
        runCatching { if (n.reg.currentState.isAtLeast(Lifecycle.State.CREATED)) n.reg.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        root?.removeView(n.view); hub?.now("", "") }
    /** Back, or Game list on controller 1: keep the game where it is and return to the list. */
    private fun leave() { val n = game; quietUntil = SystemClock.uptimeMillis() + QUIET_MS
        if (n == null) { val m = menu; if (m == null || webPlay) js("back()") else if (!(runCatching { m.back() }.getOrElse { menuFailed(); true })) finish(); return }
        save(n); close(n); toList(n.id) }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        val f = FrameLayout(this); f.setBackgroundColor(0xFF05061C.toInt()); root = f
        // The Retro Arcade start screen: it leaves once the menu behind it is really on screen.
        val wait: View = runCatching { tv.onnow.rail.RetroLoadingView(this, object : tv.onnow.rail.RetroLoadingView.Readiness {
            override fun firstFrame() = waitDone && (menu?.drawn() ?: true)
            override fun surfaceStarted() = pageReady || menu?.started() == true
        }, Runnable { this.wait?.let { f.removeView(it) }; this.wait = null }) as View }.getOrElse { Loading(this) }
        this.wait = wait
        f.addView(wait, FrameLayout.LayoutParams(-1, -1)); setContentView(f)
        ui.postDelayed({ if (!isFinishing && !isDestroyed) boot(f, wait) }, 60)
    }
    @SuppressLint("SetJavaScriptEnabled")
    private var pageReady = false; private var artReady = false
    private fun boot(f: FrameLayout, wait: View) {
        val over = { waitDone = true; if (wait is Loading) f.removeView(wait) }
        var h: RetroHub? = null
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
            @JavascriptInterface fun about(): String = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty() + " · " +
                (if (android.os.Process.is64Bit()) "64-bit" else "32-bit") + " · DS " + dsCore()
            @JavascriptInterface fun warm(id: String) { Thread { runCatching { h.warm(id) } }.start() }
            @JavascriptInterface fun ready() { ui.post { if (menu == null) { pageReady = true; if (artReady) over() } } }
            /** The page has no game to play: true when the app's own menu takes the screen (on the game just left, if any). */
            @JavascriptInterface fun menu(at: String): Boolean { if (menu == null) return false; h.now("", ""); ui.post { if (game == null) toList(at.takeIf { it.isNotEmpty() && Regex("[A-Za-z0-9_-]+").matches(it) }) }; return true }
            @JavascriptInterface fun look(sys: String) { h.look(sys.take(8)) }
            @JavascriptInterface fun now(sys: String, title: String) { h.now(sys.take(8), title.take(60)); if (sys.isNotEmpty()) { ui.postDelayed({ tap() }, 300); ui.postDelayed({ tap() }, 2500) } }
            /** True when the built-in emulator takes the game; false sends the page to the web one. */
            @JavascriptInterface fun play(id: String, resume: Boolean): Boolean { if (!nativeOk && h.game(id)?.optString("sys") in setOf("snes", "nes")) return false; ui.post { startNative(id, resume) }; return true }
        }, "A")
        h.qr = { qrPng(port) }
        h.onButton = { p, k, v -> press(p, k, v, phone = true) }
        h.onMenu = { ui.post { if (game != null || webPlay) leave() else runCatching { menu?.list() } } }
        h.onStick = { p, x, y, off -> stick(p, x, y, off) }
        h.onPlayers = { n -> js("players($n)"); ui.post { menu?.players(n) } }
        f.addView(w, 0); ui.postDelayed({ over(); ui.postDelayed({ f.removeView(wait) }, 3000) }, 20000)
        runCatching {
            val m = tv.onnow.rail.ArcadeMenu(this, object : tv.onnow.rail.ArcadeMenu.Host {
                override fun open(url: String): InputStream = when {
                    url.startsWith("/") || url.startsWith("http") -> (java.net.URL(if (url.startsWith("/")) "http://127.0.0.1:$port$url" else url).openConnection() as java.net.HttpURLConnection)
                        .apply { connectTimeout = 8000; readTimeout = 20000 }.inputStream
                    else -> assets.open("retro/tv/$url")
                }
                override fun play(id: String, resume: Boolean) { val g = h.game(id) ?: return
                    menu?.loading("Loading " + g.optString("title").take(40) + "…")
                    if (!nativeOk && g.optString("sys") in setOf("snes", "nes")) webStart(id, resume && h.webState(id).length() > 0) else startNative(id, resume) }
                override fun warm(id: String) { Thread { runCatching { h.warm(id) } }.start() }
                override fun look(sys: String) { h.look(sys.take(8)) }
                override fun failed() { menuFailed() }
            })
            f.addView(m, 1, FrameLayout.LayoutParams(-1, -1)); menu = m
            Thread { var b: ByteArray? = null; for (i in 0 until 6) { b = runCatching { qrPng(port) }.getOrNull(); if (b != null) break; Thread.sleep(2500) }
                b?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { q -> ui.post { menu?.setQr(q) } } }.start()
            refreshGames()
            // The box shows the list it already holds straight away and asks the servers behind the scenes: pick up anything new a few seconds later.
            for (t in longArrayOf(4000, 9000, 15000, 24000, 40000)) ui.postDelayed({ if (game == null && !webPlay && !isFinishing) refreshGames() }, t)
        }
        // A box that already holds the box art opens straight away; a first visit waits a few seconds for the one file at most.
        artReady = h.hasThumbs(); if (!artReady) ui.postDelayed({ artReady = true; if (pageReady) over() }, 7000)
        Thread { runCatching { h.preload() }; ui.post { artReady = true; if (pageReady) over() } }.start()
        if (menu == null) w.loadUrl("http://127.0.0.1:$port/tv/index.html")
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
        if (e.action == KeyEvent.ACTION_DOWN && (e.repeatCount == 0 || game == null && k in 4..7)) { val r = e.repeatCount > 0; press(0, k, 1, r); if (game == null && e.repeatCount > 12) press(0, k, 1, r); if (game == null && e.repeatCount > 40) press(0, k, 1, r) } else if (e.action == KeyEvent.ACTION_UP) press(0, k, 0)
        return true
    }
    override fun onPause() { val n = game; if (n != null) { save(n); n.reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) } else js("save()"); web?.onPause(); menu?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web?.onResume(); menu?.onResume(); game?.reg?.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
    override fun onDestroy() { game?.let { close(it) }; menu?.dispose(); hub?.shutdown(); web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null; super.onDestroy() }
}

/** The opening screen: shown the moment Retro is chosen, while the consoles and box art are made ready. */
class Loading(c: android.content.Context) : View(c) {
    @Volatile var done = 0; @Volatile var total = 0
    private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG); private val box = android.graphics.RectF(); private val t0 = SystemClock.uptimeMillis(); private var shown = 0f
    private val bold = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD_ITALIC)
    private fun glow(cv: android.graphics.Canvas, x: Float, y: Float, r: Float, color: Int) {
        p.style = android.graphics.Paint.Style.FILL; p.shader = android.graphics.RadialGradient(x, y, r, color, color and 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP); cv.drawCircle(x, y, r, p); p.shader = null }
    override fun onDraw(cv: android.graphics.Canvas) { paint(cv, width.toFloat(), height.toFloat(), (SystemClock.uptimeMillis() - t0) / 1000f); postInvalidateOnAnimation() }
    fun paint(cv: android.graphics.Canvas, w: Float, h: Float, t: Float) {
        val u = h / 100f; val cx = w / 2; val cy = h * 0.40f
        p.style = android.graphics.Paint.Style.FILL
        p.shader = android.graphics.LinearGradient(0f, 0f, w, h, intArrayOf(0xFF070A26.toInt(), 0xFF120A3C.toInt(), 0xFF05061C.toInt()), null, android.graphics.Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, w, h, p); p.shader = null
        val sway = Math.sin(t * 0.7).toFloat()
        glow(cv, w * (0.22f + 0.03f * sway), h * 0.78f, h * 0.55f, 0x553A5BFF); glow(cv, w * (0.80f - 0.03f * sway), h * 0.20f, h * 0.50f, 0x55C846FF); glow(cv, cx, cy, 30 * u, 0x4445E0FF)
        // Three rings turning at their own pace around a small cartridge.
        p.style = android.graphics.Paint.Style.STROKE; p.strokeCap = android.graphics.Paint.Cap.ROUND
        val rings = arrayOf(Triple(15f, 0xFF45E0FF.toInt(), 150f), Triple(11.6f, 0xFFFF5AD1.toInt(), -220f), Triple(8.2f, 0xFFFFD34D.toInt(), 300f))
        for ((r, color, speed) in rings) { val rad = r * u; box.set(cx - rad, cy - rad, cx + rad, cy + rad)
            p.strokeWidth = 0.5f * u; p.color = 0x22FFFFFF; cv.drawCircle(cx, cy, rad, p)
            p.strokeWidth = 1.1f * u; p.color = color; p.setShadowLayer(2.2f * u, 0f, 0f, color); cv.drawArc(box, t * speed, 95f, false, p); cv.drawArc(box, t * speed + 180f, 40f, false, p); p.clearShadowLayer() }
        p.style = android.graphics.Paint.Style.FILL; val beat = 1f + 0.06f * Math.sin(t * 3.2).toFloat(); val cw = 4.6f * u * beat; val ch = 5.6f * u * beat
        p.color = 0xFF12305F.toInt(); box.set(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2); cv.drawRoundRect(box, 0.9f * u, 0.9f * u, p)
        p.color = 0xFF45E0FF.toInt(); box.set(cx - cw * 0.32f, cy - ch * 0.26f, cx + cw * 0.32f, cy - ch * 0.02f); cv.drawRoundRect(box, 0.3f * u, 0.3f * u, p)
        // Title in two colours, centred as one line.
        p.typeface = bold; p.textSize = 7.4f * u; p.textAlign = android.graphics.Paint.Align.LEFT; p.letterSpacing = 0.04f
        val a = "RETRO"; val b = " ARCADE"; val wa = p.measureText(a); val x0 = cx - (wa + p.measureText(b)) / 2; val ty = h * 0.685f
        p.shader = android.graphics.LinearGradient(x0, 0f, x0 + wa, 0f, 0xFFFF5AD1.toInt(), 0xFFC86BFF.toInt(), android.graphics.Shader.TileMode.CLAMP); cv.drawText(a, x0, ty, p); p.shader = null
        p.color = 0xFF45E0FF.toInt(); cv.drawText(b, x0 + wa, ty, p); p.letterSpacing = 0f
        // The bar fills as box art arrives; before the count is known a light sweeps along it.
        val bw = w * 0.34f; val bx = cx - bw / 2; val by = h * 0.755f; val bh = 1.1f * u; val want = if (total > 0) done.toFloat() / total else 0f; shown += (want - shown) * 0.12f
        p.color = 0x33FFFFFF; box.set(bx, by, bx + bw, by + bh); cv.drawRoundRect(box, bh, bh, p)
        p.shader = android.graphics.LinearGradient(bx, 0f, bx + bw, 0f, 0xFF45E0FF.toInt(), 0xFFFF5AD1.toInt(), android.graphics.Shader.TileMode.CLAMP)
        if (total > 0) box.set(bx, by, bx + bw * shown.coerceIn(0.02f, 1f), by + bh) else { val s = (t * 0.8f) % 1.3f - 0.3f; box.set(bx + bw * s.coerceIn(0f, 1f), by, bx + bw * (s + 0.3f).coerceIn(0f, 1f), by + bh) }
        p.setShadowLayer(1.6f * u, 0f, 0f, 0xFF45E0FF.toInt()); cv.drawRoundRect(box, bh, bh, p); p.clearShadowLayer(); p.shader = null
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD; p.textAlign = android.graphics.Paint.Align.CENTER; p.textSize = 3f * u; p.color = 0xFFFFFFFF.toInt()
        cv.drawText("Loading your game consoles" + ".".repeat(1 + (t * 2).toInt() % 3), cx, h * 0.835f, p)
        p.typeface = android.graphics.Typeface.DEFAULT; p.textSize = 2.1f * u; p.color = 0xFFB9B4FF.toInt()
        cv.drawText(if (total > 0 && done < total) "Getting box art  $done of $total" else if (total > 0) "Box art ready" else "Opening the games library", cx, h * 0.885f, p)
    }
}
