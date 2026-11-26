package tv.onnow.mousetrap

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentLinkedQueue

class SeatView(val name: String, val color: Int, val cheese: Int, val alive: Boolean, val on: Boolean, val pos: Int, val wins: Int)
class Snap(val phase: Int, val seats: List<SeatView>, val turn: Int, val built: Int, val winner: Int, val round: Int, val msg: String, val msgAt: Long, val waiting: Int, val busy: Boolean = false)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Mouse>()
    private var turnAt = 0L; private var lastMoves = -1
    private var busyUntil = 0L; private var wasBusy = false
    private var msg = ""; private var msgAt = 0L
    private var later: String? = null; private var holdMsg = false
    @Volatile private var running = true
    val events = ConcurrentLinkedQueue<Ev>()
    @Volatile var snap = Snap(0, emptyList(), 0, 0, -1, 0, "", 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { e ->
            val now = System.currentTimeMillis(); val from = maxOf(now, busyUntil)
            when (e) {
                is Ev.Msg -> if (holdMsg) { later = e.text; holdMsg = false } else { msg = e.text; msgAt = now }
                is Ev.Roll -> { busyUntil = from + 1500; events.add(e) }
                is Ev.Move -> { busyUntil = from + e.steps * 230L + 350; events.add(e) }
                is Ev.Jump -> { busyUntil = from + 900; events.add(e) }
                is Ev.Build -> { busyUntil = from + 1500; events.add(e) }
                is Ev.Trap -> { busyUntil = from + 6600; holdMsg = true; events.add(e) }
                is Ev.Reset -> { busyUntil = now + 600; later = null; holdMsg = false; events.clear(); events.add(e) }
            }
        }
        Thread({ while (running) { try { Thread.sleep(200) } catch (_: InterruptedException) {}; tick() } }, "mt-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }

    fun startGame() = synchronized(lock) {
        if (game.phase == 1) return@synchronized
        known.values.retainAll { it.on }
        val people = known.values.take(4)
        if (people.size < 2) { msg = "Two or more players are needed"; msgAt = System.currentTimeMillis(); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people); game.players.shuffle()
        game.start(); publish()
    }

    private fun tick() = synchronized(lock) {
        val now = System.currentTimeMillis(); val busy = now < busyUntil
        if (wasBusy && !busy) { later?.let { msg = it; msgAt = now; later = null }; turnAt = now; wasBusy = false; publish() }
        if (busy) { wasBusy = true; return@synchronized }
        if (game.phase != 1) return@synchronized
        if (game.moves != lastMoves) { lastMoves = game.moves; turnAt = now; return@synchronized }
        if (now - turnAt > (if (game.current.on) 40000L else 4000L)) { game.auto(); publish() }
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Mouse(id, name, -1).also { if (known.size < 12) known[id] = it else return@synchronized }
            p.name = name; p.on = true
            if (game.phase != 1 || p !in game.players) {
                val want = m.optInt("color", 0).coerceIn(0, 3); val taken = known.values.filter { it !== p && it.on }.map { it.color }
                p.color = if (want !in taken) want else (0..3).firstOrNull { it !in taken } ?: want
            }
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        if (t == "start") { if (game.phase != 1 && known.values.firstOrNull { it.on } === p) startGame(); return@synchronized }
        if (System.currentTimeMillis() < busyUntil) return@synchronized
        when (t) {
            "roll" -> game.roll(p)
            "act" -> game.act(p)
            "lure" -> game.lure(p, m.optInt("seat", -1))
        }
        publish()
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val g = game; val playing = g.phase != 0
        val busy = System.currentTimeMillis() < busyUntil
        if (busy) wasBusy = true
        val seats = if (playing) g.players else known.values.filter { it.on }.take(4)
        snap = Snap(g.phase, seats.map { SeatView(it.name, it.color, it.cheese, it.alive, it.on, it.pos, it.wins) }, g.turn, g.built, g.winner, g.round, msg, msgAt,
            known.values.count { it.on && it !in seats }, busy)
        val list = JSONArray()
        seats.forEachIndexed { i, s -> list.put(JSONObject().put("name", s.name).put("color", s.color).put("cheese", s.cheese).put("alive", s.alive).put("on", s.on)
            .put("turn", g.phase == 1 && i == g.turn).put("wins", s.wins)) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seat = seats.indexOf(p)
            val mine = g.phase == 1 && seat == g.turn && !busy
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("seat", seat).put("host", host === p).put("busy", busy)
                .put("step", if (mine) g.step else -1).put("die", g.die).put("built", g.built).put("parts", Tiles.PARTS).put("msg", msg).put("msgAt", msgAt)
                .put("me", JSONObject().put("name", p.name).put("color", p.color).put("cheese", p.cheese).put("alive", p.alive))
            if (mine && g.step == 3) o.put("targets", JSONArray(g.targets()))
            if (g.phase == 2 && g.winner >= 0 && !busy) o.put("winner", g.players[g.winner].name).put("won", g.winner == seat)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val path = when {
            uri == "/" || uri == "/index.html" -> "web/index.html"
            Regex("^/(m[0-3]|logo|cheese)\\.png$").matches(uri) -> "web$uri"
            else -> null
        }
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
