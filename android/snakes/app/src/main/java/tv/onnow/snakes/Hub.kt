package tv.onnow.snakes

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class SeatView(val name: String, val color: Int, val bot: Boolean, val on: Boolean, val sq: Int, val wins: Int)
class Snap(val phase: Int, val seats: List<SeatView>, val pos: IntArray, val via: IntArray, val turn: Int, val step: Int, val die: Int, val rolls: Int, val jump: Int,
           val winner: Int, val msg: String, val msgAt: Long, val bots: Int, val waiting: Int)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L
    private var bots = 0
    @Volatile private var running = true
    @Volatile var snap = Snap(0, emptyList(), IntArray(4) { -1 }, IntArray(4) { -1 }, -1, 0, 0, 0, 0, -1, "", 0, 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { msg = it; msgAt = System.currentTimeMillis() }
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (game.tick(System.currentTimeMillis())) publish() } } }, "snakes-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }
    private fun playing() = game.phase == 2
    private fun humans() = known.values.filter { it.on && it.color in 0..3 }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }

    fun cycleBots(d: Int) = synchronized(lock) { if (!playing()) { bots = (bots + d + 4) % 4; publish() } }

    fun startGame() = synchronized(lock) {
        if (playing()) return@synchronized
        known.values.retainAll { it.on }
        val people = humans(); val free = (0..3).filter { c -> people.none { it.color == c } }
        val cpu = free.take(bots).mapIndexed { i, c -> Player("bot$c", "Computer ${i + 1}", c, true) }
        if (people.isEmpty()) { say("Join the room on the home screen first"); publish(); return@synchronized }
        if (people.size + cpu.size < 2) { say("Add a computer player or a second phone"); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people); game.players.addAll(cpu)
        game.start(System.currentTimeMillis()); publish()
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
            if (!playing() || p !in game.players) {
                val want = m.optInt("color", 0).coerceIn(0, 3); val taken = known.values.filter { it !== p && it.on }.map { it.color } + (if (playing()) game.players.map { it.color } else emptyList())
                p.color = if (want !in taken) want else (0..3).firstOrNull { it !in taken } ?: -1
            }
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        when (t) {
            "start" -> if (host && !playing()) startGame()
            "bots" -> if (host && !playing()) { bots = m.optInt("v", 0).coerceIn(0, 3); publish() }
            "roll" -> if (game.roll(p, System.currentTimeMillis())) publish()
        }
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val g = game; val live = g.phase != 0
        val seats = if (live) g.players.toList() else humans()
        val cur = if (playing()) g.current else null
        val views = seats.map { s -> SeatView(s.name, s.color, s.bot, s.on, if (live) maxOf(0, g.pos[s.color]) else 0, s.wins) }
        snap = Snap(g.phase, views, if (live) g.pos.clone() else IntArray(4) { -1 }, g.via.clone(), cur?.color ?: -1, g.step, g.die, g.rolls, g.jump,
            if (g.phase == 3) g.players[g.winner].color else -1, msg, msgAt, bots, known.values.count { it.on && it !in seats })
        val list = JSONArray()
        views.forEach { list.put(JSONObject().put("name", it.name).put("color", it.color).put("bot", it.bot).put("on", it.on).put("sq", it.sq).put("wins", it.wins).put("hot", it.color == snap.turn)) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seated = p in seats; val mine = cur === p
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("color", if (seated) p.color else -1).put("host", host === p).put("bots", bots)
                .put("room", 4 - humans().size).put("step", if (playing()) g.step else -1).put("die", g.die).put("rolls", g.rolls).put("mine", mine).put("jump", g.jump)
                .put("turnName", cur?.name.orEmpty()).put("turnColor", cur?.color ?: -1).put("canRoll", mine && g.step == 0).put("msg", if (System.currentTimeMillis() - msgAt < 3500) msg else "").put("name", p.name)
                .put("sq", if (seated && live) maxOf(0, g.pos[p.color]) else 0)
            if (g.phase == 3) o.put("winner", g.players[g.winner].name).put("won", g.players[g.winner] === p)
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
