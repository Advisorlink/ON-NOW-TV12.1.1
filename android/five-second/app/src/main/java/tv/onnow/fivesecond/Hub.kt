package tv.onnow.fivesecond

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class SeatView(val name: String, val color: Int, val pos: Int, val on: Boolean, val wins: Int, val pass: Boolean, val swap: Boolean)
class Snap(val phase: Int, val seats: List<SeatView>, val origin: Int, val hot: Int, val step: Int, val stepAt: Long, val card: String, val judge: String,
           val winner: Int, val msg: String, val msgAt: Long, val pack: Int, val lastOk: Boolean, val lastSeat: Int, val results: Int, val waiting: Int, val round: Int = 1)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L
    private var pack = 0
    @Volatile private var running = true
    @Volatile var snap = Snap(0, emptyList(), 0, 0, 0, 0, "", "", -1, "", 0, 0, false, -1, 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { msg = it; msgAt = System.currentTimeMillis() }
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (game.tick(System.currentTimeMillis())) publish() } } }, "fsr-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }
    private fun lines(name: String) = asset(name)?.use { it.bufferedReader().readLines() }.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }

    fun togglePack() = synchronized(lock) { if (game.phase != 1) { pack = 1 - pack; publish() } }

    fun startGame() = synchronized(lock) {
        if (game.phase == 1) return@synchronized
        known.values.retainAll { it.on }
        val people = known.values.take(8)
        if (people.size < 2) { msg = "Two or more players are needed"; msgAt = System.currentTimeMillis(); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people)
        game.start(lines("family.txt") + (if (pack == 1) lines("adults.txt") else emptyList()), System.currentTimeMillis()); publish()
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Player(id, name, -1).also { if (known.size < 16) known[id] = it else return@synchronized }
            p.name = name; p.on = true
            if (game.phase != 1 || p !in game.players) {
                val want = m.optInt("color", 0).coerceIn(0, 7); val taken = known.values.filter { it !== p && it.on }.map { it.color }
                p.color = if (want !in taken) want else (0..7).firstOrNull { it !in taken } ?: want
            }
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val now = System.currentTimeMillis()
        when (t) {
            "start" -> if (host && game.phase != 1) startGame()
            "pack" -> if (host && game.phase != 1) { pack = m.optInt("v", 0).coerceIn(0, 1); publish() }
            "ready" -> if (game.ready(p, now)) publish()
            "swap" -> if (game.swap(p, now)) publish()
            "pass" -> if (game.pass(p, now)) publish()
            "rule" -> if (game.rule(p, m.optBoolean("ok"), now)) publish()
        }
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val g = game; val playing = g.phase != 0; val now = System.currentTimeMillis()
        val seats = if (playing) g.players else known.values.filter { it.on }.take(8)
        val show = g.phase == 1 && (g.step >= 1 || g.seen)
        val judge = if (g.phase == 1) g.judge() else null
        snap = Snap(g.phase, seats.map { SeatView(it.name, it.color, it.pos, it.on, it.wins, it.pass, it.swap) }, g.origin, g.hot, g.step, g.stepAt, if (show) g.card else "",
            judge?.name.orEmpty(), g.winner, msg, msgAt, pack, g.lastOk, g.lastSeat, g.results, known.values.count { it.on && it !in seats }, g.round)
        val list = JSONArray()
        seats.forEachIndexed { i, s -> list.put(JSONObject().put("name", s.name).put("color", s.color).put("pos", s.pos).put("where", Game.label(s.pos)).put("on", s.on).put("hot", g.phase == 1 && i == g.hot).put("wins", s.wins)) }
        val host = known.values.firstOrNull { it.on }
        val left = when (g.step) { 1 -> Game.READ; 2 -> Game.TIME; else -> 0L }.let { if (it == 0L) 0L else maxOf(0L, it - (now - g.stepAt)) }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seat = seats.indexOf(p); val mine = g.phase == 1 && seat == g.hot
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("seat", seat).put("host", host === p).put("pack", pack).put("goal", Game.GOAL).put("round", g.round)
                .put("step", if (g.phase == 1) g.step else -1).put("left", left).put("mine", mine).put("card", if (show) g.card else "").put("seen", g.seen)
                .put("hotName", if (g.phase == 1) g.current.name else "").put("judge", judge === p).put("judgeName", judge?.name.orEmpty())
                .put("canSwap", mine && g.step == 1 && g.hot == g.origin && p.swap).put("canPass", mine && g.step == 1 && g.hot == g.origin && p.pass)
                .put("ok", g.lastOk).put("results", g.results).put("msg", msg).put("msgAt", msgAt)
                .put("me", JSONObject().put("name", p.name).put("color", p.color).put("pos", p.pos).put("where", Game.label(p.pos)).put("pass", p.pass).put("swap", p.swap))
            if (g.phase == 2 && g.winner >= 0) o.put("winner", g.players[g.winner].name).put("won", g.winner == seat)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val path = when (uri) { "/", "/index.html" -> "web/index.html"; "/logo.png" -> "web/logo.png"; else -> null }
        val stream = path?.let { asset(it) } ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")
        val r = NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, if (path.endsWith(".html")) "text/html; charset=utf-8" else "image/png", stream)
        r.addHeader("Cache-Control", if (path.endsWith(".html")) "no-store" else "max-age=86400")
        return r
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
