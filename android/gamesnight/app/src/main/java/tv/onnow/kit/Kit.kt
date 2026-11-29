package tv.onnow.kit

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class P(val id: String, var name: String, val bot: Boolean = false) { var av = 0; var on = true; var offAt = 0L; var wins = 0 }

/** Shared game server: phones join over a socket, the lobby, computer players and the start are handled here; each game adds its own rules. */
abstract class GameHub(port: Int, private val slug: String, val asset: (String) -> InputStream?) : NanoWSD(port) {
    val lock = Any()
    private val conns = HashMap<String, Conn>()
    val known = LinkedHashMap<String, P>()
    /** 0 lobby, 2 playing, 3 finished. */
    var phase = 0
    val seats = ArrayList<P>()
    var bots = 0; var opt = 0; var winner = -1
    var msg = ""; var msgAt = 0L
    val rng = java.util.Random()
    open val maxBots = 0; open val minPlayers = 2; open val maxPlayers = 6
    open val opts: Array<String> = emptyArray(); open val optName = ""
    @Volatile var onChange: () -> Unit = {}
    @Volatile var onSound: (Int) -> Unit = {}
    @Volatile private var running = true
    @Volatile var logoFile: java.io.File? = null

    init {
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (phase == 2 && tick(System.currentTimeMillis())) publish() } } }, "$slug-tick").apply { isDaemon = true; start() }
    }
    abstract fun begin(now: Long)
    abstract fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean
    abstract fun tick(now: Long): Boolean
    abstract fun view(o: JSONObject, seat: Int, now: Long)
    open fun score(seat: Int): String = ""
    /** Extra files a game lets phones fetch: return the asset path, or null. */
    open fun file(uri: String): String? = null

    fun shutdown() { running = false; runCatching { stop() } }
    fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }
    /** 0 dice, 1 tick, 2 thud, 3 win, 4 chime. */
    fun sound(i: Int) = onSound(i)
    fun lobby(): List<P> = known.values.filter { it.on }.take(maxPlayers)
    fun cpu() = minOf(bots, maxBots, maxPlayers - lobby().size)
    /** Only computer seats play themselves: a player who drops out keeps their seat until they scan back in. */
    var autoAll = false
    fun auto(p: P, now: Long) = p.bot || autoAll
    fun over(w: Int, text: String) { phase = 3; winner = w; if (w in seats.indices) seats[w].wins++; say(text); sound(3) }
    fun cycleBots(d: Int) = synchronized(lock) { if (phase != 2 && maxBots > 0) { bots = (bots + d + maxBots + 1) % (maxBots + 1); publish() } }
    fun cycleOpt(d: Int) = synchronized(lock) { if (phase != 2 && opts.isNotEmpty()) { opt = (opt + d + opts.size) % opts.size; publish() } }

    fun startGame() = synchronized(lock) {
        if (phase == 2) return@synchronized
        known.values.retainAll { it.on }
        val people = lobby(); val c = cpu()
        if (people.isEmpty()) { say("Join the room on the home screen first"); publish(); return@synchronized }
        if (people.size + c < minPlayers) { say(if (maxBots > 0) "Add a computer player or another phone" else "$minPlayers players are needed"); publish(); return@synchronized }
        seats.clear(); seats.addAll(people); repeat(c) { seats += P("bot$it", if (c == 1) "Computer" else "Computer ${it + 1}", true).also { b -> b.av = 7 - it } }
        phase = 2; winner = -1; msg = ""; begin(System.currentTimeMillis()); publish()
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: P(id, name).also { if (known.size < 16) { it.av = known.size % 8; known[id] = it } else return@synchronized }
            p.name = name; p.on = true
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id; publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val ok = when (t) {
            "start" -> { if (host && phase != 2) startGame(); false }
            "bots" -> if (host && phase != 2) { bots = m.optInt("v", 0).coerceIn(0, maxBots); true } else false
            "opt" -> if (host && phase != 2 && opts.isNotEmpty()) { opt = m.optInt("v", 0).coerceIn(0, opts.size - 1); true } else false
            else -> { val s = seats.indexOf(p); if (phase == 2 && s >= 0) act(p, s, t, m, System.currentTimeMillis()) else false }
        }
        if (ok) publish()
    }
    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.let { it.on = false; it.offAt = System.currentTimeMillis() }; publish() }
    }

    fun publish() {
        val now = System.currentTimeMillis(); val live = phase != 0
        val shown = if (live) seats.toList() else lobby()
        val list = JSONArray(); shown.forEachIndexed { i, s -> list.put(JSONObject().put("name", s.name).put("bot", s.bot).put("av", s.av).put("on", s.on).put("wins", s.wins).put("score", if (live) score(i) else "")) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue; val seat = if (live) seats.indexOf(p) else -1
            val o = JSONObject().put("t", "state").put("phase", phase).put("players", list).put("me", seat).put("host", host === p).put("bots", cpu()).put("maxBots", minOf(maxBots, maxPlayers - lobby().size))
                .put("slug", slug).put("opt", opt).put("opts", JSONArray(opts)).put("optName", optName).put("min", minPlayers).put("msg", if (now - msgAt < 4000) msg else "").put("name", p.name)
            if (phase == 3) o.put("winner", seats.getOrNull(winner)?.name ?: "").put("won", winner >= 0 && winner == seat)
            if (live) view(o, seat, now)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)
    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        if (session.uri == "/gn.png") { val f = logoFile?.takeIf { it.isFile } ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "")
            return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "image/png", f.inputStream()).also { it.addHeader("Cache-Control", "max-age=86400") } }
        val path = when (session.uri.orEmpty()) { "/", "/index.html" -> "$slug/index.html"; "/kit.js" -> "kit/kit.js"; "/kit.css" -> "kit/kit.css"; "/rules.js" -> "kit/rules.js"; "/logo.png" -> "$slug/logo.png"; else -> Regex("/av[0-9]{1,2}\\.jpg").matchEntire(session.uri.orEmpty())?.let { "kit" + it.value } ?: file(session.uri.orEmpty()) }
        val stream = path?.let { asset(it) } ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")
        val img = path.endsWith(".png") || path.endsWith(".jpg")
        val r = NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, if (path.endsWith(".png")) "image/png" else if (path.endsWith(".jpg")) "image/jpeg" else if (path.endsWith(".html")) "text/html; charset=utf-8" else if (path.endsWith(".js")) "application/javascript; charset=utf-8" else "text/css; charset=utf-8", stream)
        r.addHeader("Cache-Control", if (img) "max-age=86400" else "no-store"); return r
    }
    inner class Conn(h: NanoHTTPD.IHTTPSession) : NanoWSD.WebSocket(h) {
        @Volatile var pid: String? = null
        fun push(s: String) { try { send(s) } catch (_: Exception) {} }
        override fun onOpen() {}
        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) { left(this) }
        override fun onMessage(message: NanoWSD.WebSocketFrame) { runCatching { handle(this, message.textPayload.orEmpty()) } }
        override fun onPong(pong: NanoWSD.WebSocketFrame) {}
        override fun onException(exception: IOException) { left(this) }
    }
}
