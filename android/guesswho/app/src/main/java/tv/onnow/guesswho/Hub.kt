package tv.onnow.guesswho

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class SeatView(val name: String, val color: Int, val on: Boolean, val left: Int, val wins: Int)
class Snap(val phase: Int, val seats: List<SeatView>, val turn: Int, val step: Int, val answer: Int, val down: Array<BooleanArray>, val secret: IntArray,
           val winner: Int, val guess: Int, val msg: String, val msgAt: Long, val waiting: Int, val ev: Int)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L
    @Volatile var snap = Snap(0, emptyList(), -1, 0, 0, Array(2) { BooleanArray(Faces.N) }, IntArray(2) { -1 }, -1, -1, "", 0, 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init { game.emit = { msg = it; msgAt = System.currentTimeMillis() } }
    fun shutdown() { runCatching { stop() } }
    private fun playing() = game.phase == 2
    private fun humans() = known.values.filter { it.on && it.color in 0..1 }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }
    private fun seat(p: Player) {
        val taken = known.values.filter { it !== p && it.on }.map { it.color }
        if (p.color !in 0..1 || p.color in taken) p.color = (0..1).firstOrNull { it !in taken } ?: -1
    }

    fun startGame() = synchronized(lock) {
        if (playing()) return@synchronized
        known.values.retainAll { it.on }
        known.values.forEach { seat(it) }
        val people = humans()
        if (people.size < 2) { say(if (people.isEmpty()) "Two phones need to join the room first" else "A second phone needs to join"); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people)
        game.start(); publish()
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Player(id, name, -1).also { if (known.size < 12) known[id] = it else return@synchronized }
            p.name = name; p.on = true
            if (game.phase == 0) seat(p)
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val ok = when (t) {
            "start" -> { if (host && !playing()) startGame(); false }
            "answer" -> game.answer(p, m.optBoolean("v"))
            "flip" -> game.flip(p, m.optInt("i", -1))
            "end" -> game.endTurn(p)
            "guess" -> game.guess(p, m.optInt("i", -1))
            else -> false
        }
        if (ok) publish()
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val g = game; val live = g.phase != 0
        val seats = if (live) g.players.toList() else humans().sortedBy { it.color }
        val cur = if (playing()) g.current else null
        val views = seats.map { s -> SeatView(s.name, s.color, s.on, if (live) g.left(s.color) else Faces.N, s.wins) }
        snap = Snap(g.phase, views, cur?.color ?: -1, g.step, g.answer, Array(2) { g.down[it].clone() }, if (g.phase == 3) g.secret.clone() else IntArray(2) { -1 },
            if (g.phase == 3) g.winner else -1, g.guess, msg, msgAt, known.values.count { it.on && it !in seats }, g.ev)
        val list = JSONArray()
        views.forEach { list.put(JSONObject().put("name", it.name).put("color", it.color).put("on", it.on).put("left", it.left).put("wins", it.wins)) }
        val names = JSONArray(Faces.NAMES)
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seated = p in seats
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("color", if (seated) p.color else -1).put("host", host === p)
                .put("step", if (playing()) g.step else -1).put("mine", cur === p).put("answer", g.answer).put("turnName", cur?.name.orEmpty()).put("names", names)
                .put("msg", if (System.currentTimeMillis() - msgAt < 3500) msg else "").put("name", p.name)
            if (seated && live) {
                o.put("secret", g.secret[p.color]).put("opp", g.players[1 - p.color].name)
                val d = JSONArray(); g.down[p.color].forEach { d.put(if (it) 1 else 0) }; o.put("down", d)
            }
            if (g.phase == 3) {
                val guesser = g.players[if (g.guess == g.secret[1 - g.winner]) g.winner else 1 - g.winner]
                o.put("winner", g.players[g.winner].name).put("won", g.players[g.winner] === p).put("guess", g.guess).put("guesser", guesser.name).put("right", guesser === g.players[g.winner])
                    .put("secrets", JSONArray().put(g.secret[0]).put(g.secret[1]))
            }
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val path = when (session.uri.orEmpty()) { "/", "/index.html" -> "web/index.html"; "/logo.png" -> "web/logo.png"; "/faces.jpg" -> "web/faces.jpg"; else -> null }
        val stream = path?.let { asset(it) } ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")
        val r = NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, if (path.endsWith(".html")) "text/html; charset=utf-8" else if (path.endsWith(".jpg")) "image/jpeg" else "image/png", stream)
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
