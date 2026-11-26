package tv.onnow.decodables

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class Snap(val phase: Int, val teams: List<List<String>>, val score: IntArray, val target: Int, val round: Int, val card: Int, val cardNo: Int,
           val parts: List<String>, val step: Int, val award: Int, val stepAt: Long, val answer: String, val judge: String, val judgeColor: Int,
           val winner: Int, val msg: String, val msgAt: Long, val ev: Int)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val game = Game(Puzzles.parse(asset("puzzles.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()))
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L; private var stepAt = 0L; private var lastEv = -1
    @Volatile private var running = true
    @Volatile var snap = Snap(0, listOf(emptyList(), emptyList()), IntArray(2), 10, 1, 1, 0, emptyList(), 0, -1, 0, "", "", -1, -1, "", 0, 0)
    @Volatile var onChange: () -> Unit = {}

    init {
        game.emit = { msg = it; msgAt = System.currentTimeMillis() }
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (game.tick(System.currentTimeMillis())) publish() } } }, "decodables-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }

    fun cycleTarget(d: Int) = synchronized(lock) { if (game.phase != 2) { val o = listOf(5, 10, 15); game.target = o[(o.indexOf(game.target).coerceAtLeast(0) + d + 3) % 3]; publish() } }

    fun startGame() = synchronized(lock) {
        if (game.phase == 2) return@synchronized
        known.values.retainAll { it.on }
        game.players.clear(); game.players.addAll(known.values)
        if (!game.start(System.currentTimeMillis())) say("Scan the code with a phone to be the judge")
        publish()
    }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Player(id, name, 0).also { if (known.size < 16) known[id] = it else return@synchronized }
            p.name = name; p.on = true; p.color = m.optInt("color", p.color).coerceIn(0, 1)
            if (game.phase == 2 && p !in game.players) game.players.add(p)
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val ok = when (t) {
            "start" -> { if (host && game.phase != 2) startGame(); false }
            "target" -> if (host && game.phase != 2) { game.target = m.optInt("v", 10).let { if (it == 5 || it == 15) it else 10 }; true } else false
            "award" -> game.award(p, m.optInt("v", -2), System.currentTimeMillis())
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
        if (g.ev != lastEv) { lastEv = g.ev; stepAt = System.currentTimeMillis() }
        val seats = if (live) g.players.toList() else known.values.filter { it.on }
        val judge = if (g.phase == 2) g.judge else null
        val pz = if (live) g.puzzle else null
        snap = Snap(g.phase, (0..1).map { c -> seats.filter { it.color == c && it.on }.map { it.name } }, g.score.clone(), g.target, g.round, g.card, g.cardNo,
            pz?.parts ?: emptyList(), g.step, g.award, stepAt, if (g.phase == 2 && g.step == 1 || g.phase == 3) pz?.answer.orEmpty() else "", judge?.name.orEmpty(), judge?.color ?: -1,
            if (g.phase == 3) g.winner else -1, msg, msgAt, g.ev)
        val list = JSONArray()
        seats.forEach { list.put(JSONObject().put("name", it.name).put("color", it.color).put("on", it.on).put("judge", it === judge)) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val mine = judge === p
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("color", p.color).put("host", host === p).put("target", g.target)
                .put("score", JSONArray().put(g.score[0]).put(g.score[1])).put("round", g.round).put("card", g.card).put("cardNo", g.cardNo).put("step", g.step).put("award", g.award)
                .put("judge", mine).put("judgeName", judge?.name.orEmpty()).put("winner", if (g.phase == 3) g.winner else -1).put("name", p.name)
                .put("msg", if (System.currentTimeMillis() - msgAt < 3500) msg else "")
            if (pz != null && (mine || g.step == 1 || g.phase == 3)) o.put("answer", pz.answer)
            if (pz != null && mine) o.put("hints", JSONArray(pz.hints))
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
