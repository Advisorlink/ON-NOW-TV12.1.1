package tv.onnow.chess

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.Random

class Person(val id: String, var name: String) { var on = true }
class Snap(val phase: Int, val board: IntArray, val wName: String, val bName: String, val wOn: Boolean, val bOn: Boolean, val whiteTurn: Boolean,
           val from: Int, val to: Int, val gameId: Int, val check: Int, val sans: List<String>, val title: String, val sub: String,
           val thinking: Boolean, val lobby: List<String>, val msg: String, val msgAt: Long,
           val cur: Int = -1, val sel: Int = -1, val targets: IntArray = IntArray(0), val hintF: Int = -1, val hintT: Int = -1)

/** Runs the chess game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val chess = Chess()
    private val rng = Random()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Person>()
    private var wP: Person? = null; private var bP: Person? = null
    private var phase = 0; private var vsAi = false; private var level = 1; private var gameId = 0
    private var from = -1; private var to = -1
    private val sans = ArrayList<String>()
    private var title = ""; private var sub = ""; private var winner = -1
    private var offer = -1
    private var thinking = false
    private val hist = ArrayList<Int>()
    private var cur = -1; private var sel = -1; private var hintF = -1; private var hintT = -1; private var hinting = false
    private var msg = ""; private var msgAt = 0L
    @Volatile var snap = Snap(0, chess.b.clone(), "", "", false, false, true, -1, -1, 0, -1, emptyList(), "", "", false, emptyList(), "", 0)
    @Volatile var onChange: () -> Unit = {}

    fun shutdown() { runCatching { stop() } }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }
    private fun levelName() = arrayOf("Easy", "Medium", "Hard")[level.coerceIn(0, 2)]
    private fun nameOf(white: Boolean) = (if (white) wP else bP)?.name ?: "Computer · ${levelName()}"

    /** side: 0 the first player takes white, 1 black, anything else picks at random. */
    fun startGame(lv: Int = level, side: Int = 2) = synchronized(lock) {
        if (phase == 1) return@synchronized
        val people = known.values.filter { it.on }.take(2)
        if (people.isEmpty()) { say("Join the room on the home screen first"); publish(); return@synchronized }
        level = lv.coerceIn(0, 2); chess.setFen(Chess.START); sans.clear(); hist.clear(); cur = -1; sel = -1; hintF = -1; hintT = -1; from = -1; to = -1; gameId++; offer = -1; winner = -1; title = ""; sub = ""; phase = 1
        val firstWhite = when (side) { 0 -> true; 1 -> false; else -> rng.nextBoolean() }
        vsAi = people.size == 1
        val other = people.getOrNull(1)
        if (firstWhite) { wP = people[0]; bP = other } else { bP = people[0]; wP = other }
        say("${nameOf(true)} plays white"); publish(); computer()
    }

    private fun computer() {
        if (phase != 1 || !vsAi || (if (chess.white) wP else bP) != null) return
        val c = chess.copy(); val gid = gameId; val n = sans.size; val lv = level
        thinking = true
        Thread({
            val t0 = System.currentTimeMillis()
            val m = runCatching { c.think(lv, rng) }.getOrDefault(0)
            val wait = 900 - (System.currentTimeMillis() - t0); if (wait > 0) runCatching { Thread.sleep(wait) }
            synchronized(lock) { if (gameId == gid && sans.size == n && phase == 1) { thinking = false; if (m != 0) apply(m) else publish() } }
        }, "chess-ai").apply { isDaemon = true; start() }
    }

    private fun apply(m: Int) {
        val mover = nameOf(chess.white)
        sans += chess.san(m); hist += m; cur = -1; sel = -1; hintF = -1; hintT = -1; from = Chess.from(m); to = Chess.dest(m); chess.play(m); offer = -1
        when (chess.status()) {
            1 -> end("Checkmate!", "$mover wins", if (chess.white) 1 else 0)
            2 -> end("Stalemate", "No legal move, so it is a draw", -1)
            3 -> end("Draw", "Fifty moves without a capture or pawn move", -1)
            4 -> end("Draw", "The same position came up three times", -1)
            5 -> end("Draw", "Not enough pieces left to checkmate", -1)
            else -> if (chess.inCheck()) say("Check!")
        }
        publish(); computer()
    }
    private fun end(t: String, s: String, win: Int) { phase = 2; title = t; sub = s; winner = win; thinking = false }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Person(id, name).also { if (known.size < 12) known[id] = it else return@synchronized }
            p.name = name; p.on = true
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val side = if (p === wP) 0 else if (p === bP) 1 else -1
        when (t) {
            "start" -> if (host && phase != 1) startGame(m.optInt("level", level), m.optInt("side", 2))
            "lobby" -> if (host && phase == 2) { phase = 0; chess.setFen(Chess.START); from = -1; to = -1; sans.clear(); publish() }
            "move" -> if (phase == 1 && side == (if (chess.white) 0 else 1)) {
                val want = m.optInt("m", 0) and 0x7FFF
                chess.legal().firstOrNull { it and 0x7FFF == want }?.let { apply(it) }
            }
            "cur" -> if (phase == 1 && side == (if (chess.white) 0 else 1)) { cur = m.optInt("c", -1).coerceIn(-1, 63); sel = m.optInt("s", -1).coerceIn(-1, 63); publish() }
            "undo" -> if (phase == 1 && vsAi && !thinking && side == (if (chess.white) 0 else 1) && hist.size >= 2) {
                val keep = ArrayList(hist.dropLast(2)); val gid = gameId
                chess.setFen(Chess.START); hist.clear(); sans.clear()
                for (x in keep) { sans += chess.san(x); hist += x; chess.play(x) }
                from = keep.lastOrNull()?.let { Chess.from(it) } ?: -1; to = keep.lastOrNull()?.let { Chess.dest(it) } ?: -1
                cur = -1; sel = -1; hintF = -1; hintT = -1; gameId = gid; say("Move taken back"); publish()
            }
            "hint" -> if (phase == 1 && !hinting && side == (if (chess.white) 0 else 1)) {
                val c = chess.copy(); val gid = gameId; val n = sans.size; hinting = true
                Thread({
                    val best = runCatching { c.think(1, rng) }.getOrDefault(0)
                    synchronized(lock) { hinting = false; if (gameId == gid && sans.size == n && phase == 1 && best != 0) { hintF = Chess.from(best); hintT = Chess.dest(best); publish() } }
                }, "chess-hint").apply { isDaemon = true; start() }
            }
            "resign" -> if (phase == 1 && side >= 0) { end("Resigned", "${nameOf(side == 1)} wins", 1 - side); publish() }
            "draw" -> if (phase == 1 && side >= 0 && !vsAi) {
                if (offer == 1 - side) end("Draw agreed", "Both players shook hands", -1) else { offer = side; say("${p.name} offers a draw") }
                publish()
            }
            "nodraw" -> if (phase == 1 && side >= 0 && offer == 1 - side) { offer = -1; say("Draw declined"); publish() }
        }
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }

    private fun publish() {
        val playing = phase != 0
        val check = if (playing && chess.inCheck()) (if (chess.white) chess.wk else chess.bk) else -1
        val lobby = known.values.filter { it.on }.map { it.name }
        val legal = if (phase == 1) chess.legal() else emptyList()
        snap = Snap(phase, chess.b.clone(), if (playing) nameOf(true) else "", if (playing) nameOf(false) else "", wP?.on ?: true, bP?.on ?: true, chess.white,
            from, to, gameId, check, ArrayList(sans), title, sub, thinking, lobby, msg, msgAt,
            if (phase == 1) cur else -1, if (phase == 1) sel else -1, if (phase == 1 && sel >= 0) legal.filter { Chess.from(it) == sel }.map { Chess.dest(it) }.distinct().toIntArray() else IntArray(0), hintF, hintT)
        val board = JSONArray(); chess.b.forEach { board.put(it) }
        val host = known.values.firstOrNull { it.on }
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val side = if (!playing) -1 else if (p === wP) 0 else if (p === bP) 1 else -1
            val mine = phase == 1 && side == (if (chess.white) 0 else 1)
            val o = JSONObject().put("t", "state").put("phase", phase).put("host", host === p).put("players", JSONArray(lobby)).put("name", p.name).put("side", side)
                .put("board", board).put("turn", if (chess.white) 0 else 1).put("mine", mine).put("last", JSONArray().put(from).put(to)).put("check", check)
                .put("white", snap.wName).put("black", snap.bName).put("vsAi", vsAi).put("level", level).put("offer", side >= 0 && offer == 1 - side).put("offered", side >= 0 && offer == side)
                .put("thinking", thinking).put("hint", JSONArray().put(hintF).put(hintT)).put("canUndo", mine && vsAi && hist.size >= 2).put("msg", msg).put("msgAt", msgAt).put("n", sans.size)
            if (mine) o.put("moves", JSONArray(legal.map { it and 0x7FFF }))
            if (phase == 2) o.put("title", title).put("sub", sub).put("won", if (winner < 0 || side < 0) 0 else if (winner == side) 1 else -1)
            c.push(o.toString())
        }
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)

    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        val path = when {
            uri == "/" || uri == "/index.html" -> "web/index.html"
            Regex("^/([wb][0-5]|logo)\\.png$").matches(uri) -> "web$uri"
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
