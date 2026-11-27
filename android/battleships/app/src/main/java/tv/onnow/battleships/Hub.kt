package tv.onnow.battleships

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class SeatView(val name: String, val color: Int, val on: Boolean, val bot: Boolean, val left: Int, val hits: Int, val wins: Int, val ready: Boolean)
class ShipView(val x: Int, val y: Int, val len: Int, val v: Boolean, val sunk: Boolean)
class Snap(val phase: Int, val seats: List<SeatView>, val turn: Int, val step: Int, val shots: Array<IntArray>, val ships: List<List<ShipView>>,
           val lastBy: Int, val lastKind: Int, val lastCells: IntArray, val lastHits: Int, val lastSunk: Int, val lastAt: Long,
           val winner: Int, val msg: String, val msgAt: Long, val waiting: Int, val ev: Int)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L; private var lastAt = 0L; private var lastEv = -1
    @Volatile private var running = true
    @Volatile var snap = Snap(0, emptyList(), -1, 0, Array(2) { IntArray(100) }, listOf(emptyList(), emptyList()), -1, 0, IntArray(0), 0, -1, 0, -1, "", 0, 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { msg = it; msgAt = System.currentTimeMillis() }
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (game.tick(System.currentTimeMillis())) publish() } } }, "battleships-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }
    private fun live() = game.phase == 1 || game.phase == 2
    /** Everyone walked away mid-game, so anybody may start a new one. */
    private fun stuck() = live() && game.players.none { !it.bot && it.on }
    private fun humans() = known.values.filter { it.on && it.color in 0..1 }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }
    private fun seat(p: Player) {
        val taken = known.values.filter { it !== p && it.on }.map { it.color }
        if (p.color !in 0..1 || p.color in taken) p.color = (0..1).firstOrNull { it !in taken } ?: -1
    }

    fun startGame() = synchronized(lock) {
        if (live() && !stuck()) return@synchronized
        known.values.retainAll { it.on }
        known.values.forEach { if (it.color !in 0..1) it.color = -1 }
        known.values.forEach { seat(it) }
        val people = humans()
        if (people.isEmpty()) { say("Join the room on the home screen first"); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people)
        if (people.size == 1) game.players.add(Player("bot", "Computer", 1 - people[0].color, true))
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
            if (!live() && (game.phase == 0 || p !in game.players)) seat(p)
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val now = System.currentTimeMillis()
        val ok = when (t) {
            "start" -> { if (host && (!live() || stuck())) startGame(); false }
            "ready" -> {
                val a = m.optJSONArray("ships"); val ships = ArrayList<Ship>()
                if (a != null && a.length() == Fleet.SIZES.size) for (k in 0 until a.length()) { val s = a.optJSONArray(k) ?: break; ships += Ship(Fleet.SIZES[k], s.optInt(0, -1), s.optInt(1, -1), s.optInt(2, 0) == 1) }
                game.place(p, ships, now)
            }
            "fire" -> game.fire(p, m.optInt("i", -1), m.optInt("k", 0), now)
            else -> false
        }
        if (ok) publish()
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun shipJson(s: Ship, sunk: Boolean) = JSONArray().put(s.x).put(s.y).put(s.len).put(if (s.v) 1 else 0).put(if (sunk) 1 else 0)

    private fun publish() {
        val g = game; val on = g.phase != 0
        if (g.ev != lastEv) { lastEv = g.ev; if (g.step == 1) lastAt = System.currentTimeMillis() }
        val seats = if (on) g.players.toList() else humans().sortedBy { it.color }
        val cur = if (g.phase == 2) g.current else null
        val views = seats.map { s -> SeatView(s.name, s.color, s.on, s.bot, if (on) g.left(s.color) else 5, if (on) g.shots[1 - s.color].count { it == 2 } else 0, s.wins, on && g.ready[s.color]) }
        val shown = (0..1).map { c -> if (!on) emptyList() else g.fleets[c].filter { g.phase == 3 || g.sunk(c, it) }.map { ShipView(it.x, it.y, it.len, it.v, g.sunk(c, it)) } }
        snap = Snap(g.phase, views, cur?.color ?: -1, g.step, Array(2) { g.shots[it].clone() }, shown, g.lastBy, g.lastKind, g.lastCells.clone(), g.lastHits, g.lastSunk, lastAt,
            if (g.phase == 3) g.winner else -1, msg, msgAt, known.values.count { it.on && it !in seats }, g.ev)
        val list = JSONArray()
        views.forEach { list.put(JSONObject().put("name", it.name).put("color", it.color).put("on", it.on).put("bot", it.bot).put("left", it.left).put("hits", it.hits).put("wins", it.wins).put("ready", it.ready)) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seated = p in seats
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("color", if (seated) p.color else -1).put("host", host === p)
                .put("step", if (g.phase == 2) g.step else -1).put("mine", cur === p).put("turnName", cur?.name.orEmpty()).put("ev", g.ev)
                .put("stuck", stuck()).put("msg", if (System.currentTimeMillis() - msgAt < 3500) msg else "").put("name", p.name)
            if (seated && on) {
                val me = p.color; val t = 1 - me
                val fleet = JSONArray(); g.fleets[me].forEach { fleet.put(shipJson(it, g.sunk(me, it))) }
                val enemy = StringBuilder(); for (i in 0..99) enemy.append(if (g.shots[t][i] != 0) g.shots[t][i] else if (g.scan[me][i] == 1) 4 else if (g.scan[me][i] == 2) 5 else 0)
                val es = JSONArray(); g.fleets[t].forEach { if (g.phase == 3 || g.sunk(t, it)) es.put(shipJson(it, g.sunk(t, it))) }
                val lc = JSONArray(); g.lastCells.forEach { lc.put(it) }
                o.put("fleet", fleet).put("sea", g.shots[me].joinToString("")).put("enemy", enemy.toString()).put("esunk", es).put("ready", g.ready[me])
                    .put("radar", g.radar[me]).put("strike", g.strike[me]).put("opp", g.players[t].name).put("lastBy", g.lastBy).put("lastKind", g.lastKind).put("lastCells", lc)
                    .put("lastHits", g.lastHits).put("lastSunk", if (g.lastSunk >= 0) Fleet.NAMES[g.lastSunk] else "")
            }
            if (g.phase == 3) o.put("winner", g.players[g.winner].name).put("won", g.players[g.winner] === p)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val path = when (session.uri.orEmpty()) { "/", "/index.html" -> "web/index.html"; "/logo.png" -> "web/logo.png"; else -> null }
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
