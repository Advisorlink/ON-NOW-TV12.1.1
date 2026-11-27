package tv.onnow.party

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentLinkedQueue

class SeatView(val name: String, val avatar: Int, val count: Int, val bot: Boolean, val on: Boolean, val wins: Int)
class Snap(val phase: Int, val seats: List<SeatView>, val turn: Int, val dir: Int, val color: Int, val topFace: Int, val pile: Int, val winner: Int, val round: Int, val msg: String, val msgAt: Long, val waiting: Int)

/** Game host: serves the phone page, keeps one socket per phone, and sends each phone only its own cards. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var bots = -1
    private var turnAt = 0L
    private var lastMoves = -1
    private var msg = ""; private var msgAt = 0L
    @Volatile private var running = true
    val events = ConcurrentLinkedQueue<Ev>()
    @Volatile var snap = Snap(0, emptyList(), 0, 1, 0, 54, 0, -1, 0, "", 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { e -> if (e is Ev.Msg) { msg = e.text; msgAt = System.currentTimeMillis() } else events.add(e) }
        Thread({ while (running) { try { Thread.sleep(300) } catch (_: InterruptedException) {}; tick() } }, "party-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }

    private val botNames = listOf("Robo", "Pixel", "Gizmo", "Bolt", "Chip", "Nova", "Zap")
    private fun humans() = known.values.filter { it.on || game.phase != 0 }

    /** OK on the TV remote, or the Start / Play again button on the host's phone. */
    fun startRound(wantBots: Int = bots) = synchronized(lock) {
        if (game.phase == 1) return@synchronized
        val people = known.values.filter { it.on }
        if (people.isEmpty()) return@synchronized
        known.values.retainAll { it.on }
        val n = (if (wantBots < 0) maxOf(0, 4 - people.size) else wantBots).coerceIn(maxOf(0, 2 - people.size), 8 - minOf(8, people.size))
        bots = n
        val used = people.map { it.avatar }.toMutableSet()
        game.players.clear(); game.players.addAll(people.take(8))
        repeat(n) { i ->
            val av = (0..7).firstOrNull { it !in used } ?: i % 8; used += av
            game.players += Player("bot$i", botNames[i % botNames.size], av, true)
        }
        game.players.shuffle()
        events.clear(); game.start(); publish()
    }

    private fun tick() = synchronized(lock) {
        if (game.phase != 1) return@synchronized
        if (game.moves != lastMoves) { lastMoves = game.moves; turnAt = System.currentTimeMillis(); return@synchronized }
        val p = game.current
        val wait = if (p.bot) 1700L else if (!p.on) 5000L else 45000L
        if (System.currentTimeMillis() - turnAt > wait) { game.auto(); publish() }
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Player(id, name, 0, false).also { if (known.size < 16) known[id] = it else return@synchronized }
            p.name = name; p.avatar = m.optInt("avatar", 0).coerceIn(0, 7); p.on = true
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        when (t) {
            "start" -> if (game.phase != 1 && known.values.firstOrNull { it.on } === p) { bots = m.optInt("bots", -1); startRound(bots) }
            "play" -> game.play(p, m.optInt("id", -1), m.optInt("color", -1))
            "draw" -> game.draw(p)
            "pass" -> game.pass(p)
            "call" -> game.call(p)
        }
        publish()
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val g = game
        val playing = g.phase != 0
        val seats = if (playing) g.players else known.values.filter { it.on }
        snap = Snap(g.phase, seats.map { SeatView(it.name, it.avatar, it.hand.size, it.bot, it.on || it.bot, it.wins) }, g.turn, g.dir, g.color,
            if (g.discard.isEmpty()) 54 else g.top.face, g.pile.size, g.winner, g.round, msg, msgAt, if (playing) known.values.count { it.on && it !in g.players } else 0)
        val list = JSONArray()
        seats.forEachIndexed { i, s -> list.put(JSONObject().put("name", s.name).put("avatar", s.avatar).put("count", s.hand.size).put("bot", s.bot).put("on", s.on || s.bot)
            .put("turn", g.phase == 1 && i == g.turn).put("wins", s.wins)) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val seat = if (playing) g.players.indexOf(p) else -1
            val mine = g.phase == 1 && seat == g.turn
            val ok = if (mine) g.playable(p).map { it.id }.toSet() else emptySet()
            val hand = JSONArray()
            if (seat >= 0) p.hand.sortedWith(compareBy({ it.color }, { it.value })).forEach { hand.put(JSONObject().put("id", it.id).put("c", it.color).put("v", it.value).put("ok", it.id in ok)) }
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("hand", hand).put("seat", seat).put("host", host === p)
                .put("myTurn", mine).put("canDraw", mine && g.drawn == null).put("canPass", mine && g.drawn != null)
                .put("canCall", seat >= 0 && g.phase == 1 && (g.pendingCall == seat || (mine && p.hand.size == 2 && !p.called && ok.isNotEmpty())))
                .put("color", g.color).put("dir", g.dir).put("bots", bots).put("msg", msg).put("msgAt", msgAt).put("round", g.round)
                .put("me", JSONObject().put("name", p.name).put("avatar", p.avatar))
            if (g.discard.isNotEmpty()) o.put("top", JSONObject().put("c", g.top.color).put("v", g.top.value))
            if (g.phase == 2 && g.winner >= 0) o.put("winner", g.players[g.winner].name).put("won", g.winner == seat)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val path = when {
            uri == "/" || uri == "/index.html" -> "web/index.html"
            uri == "/logo.png" -> "web/logo.png"
            Regex("^/av/a[0-7]\\.jpg$").matches(uri) -> "web$uri"
            else -> null
        }
        val stream = path?.let { asset(it) } ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")
        val r = NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, if (path.endsWith(".html")) "text/html; charset=utf-8" else "image/jpeg", stream)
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
