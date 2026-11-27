package tv.onnow.monopoly

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class SeatView(val name: String, val token: Int, val bot: Boolean, val on: Boolean, val cash: Int, val pos: Int, val jail: Boolean, val out: Boolean, val wins: Int, val worth: Int, val walk: Boolean, val props: Int)
class Snap(val phase: Int, val seats: List<SeatView>, val turn: Int, val step: Int, val d1: Int, val d2: Int, val rolls: Int, val owner: IntArray, val houses: IntArray, val mort: BooleanArray,
           val winner: Int, val msg: String, val msgAt: Long, val bots: Int, val mode: Int, val waiting: Int, val card: String, val deck: Int, val focus: Int, val bid: Int, val bidder: String,
           val until: Long, val endAt: Long, val note: String)

/** Runs the game on the TV box, serves the phone page and talks to each phone over its own socket. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    companion object { val MODES = intArrayOf(20, 40, 0); val MODE_NAMES = arrayOf("Quick 20 min", "Quick 40 min", "Classic") }
    private val lock = Any()
    private val game = Game()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Player>()
    private var msg = ""; private var msgAt = 0L
    private var bots = 0; private var mode = 1
    @Volatile private var running = true
    @Volatile var snap = Snap(0, emptyList(), -1, 0, 1, 1, 0, IntArray(40) { -1 }, IntArray(40), BooleanArray(40), -1, "", 0, 0, 1, 0, "", 0, -1, 0, "", 0, 0, "")
    @Volatile var onChange: () -> Unit = {}
    private val boardJson: String = JSONObject().put("t", "board").put("tokens", JSONArray(Rules.TOKENS)).put("house", JSONArray(Rules.HOUSE)).put("modes", JSONArray(MODE_NAMES))
        .put("icons", JSONArray(Rules.ICON.map { JSONArray(it.map { v -> v.toDouble() }) })).put("groups", JSONArray(Rules.GROUP_COL.map { String.format("#%06x", it) })).put("colors", JSONArray(Rules.COLORS.map { String.format("#%06x", it) }))
        .put("spaces", JSONArray(Rules.B.map { JSONObject().put("n", it.name).put("k", it.kind).put("p", it.price).put("g", it.group).put("r", JSONArray(it.rent)) })).toString()

    init {
        game.emit = { msg = it; msgAt = System.currentTimeMillis() }
        Thread({ while (running) { try { Thread.sleep(100) } catch (_: InterruptedException) {}; synchronized(lock) { if (game.tick(System.currentTimeMillis())) publish() } } }, "monopoly-tick").apply { isDaemon = true; start() }
    }
    fun shutdown() { running = false; runCatching { stop() } }
    private fun playing() = game.phase == 2
    private fun humans() = known.values.filter { it.on && it.token in 0..5 }
    private fun say(s: String) { msg = s; msgAt = System.currentTimeMillis() }

    fun cycleBots(d: Int) = synchronized(lock) { if (!playing()) { bots = (bots + d + 6) % 6; publish() } }
    fun cycleMode(d: Int) = synchronized(lock) { if (!playing()) { mode = (mode + d + 3) % 3; publish() } }

    fun startGame() = synchronized(lock) {
        if (playing()) return@synchronized
        known.values.retainAll { it.on }
        val people = humans(); val free = (0..5).filter { c -> people.none { it.token == c } }
        val cpu = free.take(bots).map { c -> Player("bot$c", "${Rules.TOKENS[c]} (CPU)", c, true) }
        if (people.isEmpty()) { say("Join the room on the home screen first"); publish(); return@synchronized }
        if (people.size + cpu.size < 2) { say("Add a computer player or a second phone"); publish(); return@synchronized }
        game.players.clear(); game.players.addAll(people); game.players.addAll(cpu)
        game.start(System.currentTimeMillis(), MODES[mode]); publish()
    }

    private fun ints(a: JSONArray?) = IntArray(minOf(a?.length() ?: 0, 28)) { a!!.optInt(it, -1) }
    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        val t = m.optString("t")
        if (t == "ping") { c.push("{\"t\":\"pong\"}"); return@synchronized }
        if (t == "hello") { c.push(boardJson); return@synchronized }
        if (t == "join") {
            val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
            val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
            val p = known[id] ?: Player(id, name, -1).also { if (known.size < 14) known[id] = it else return@synchronized }
            p.name = name; p.on = true
            if (!playing() || p !in game.players) {
                val want = m.optInt("token", 0).coerceIn(0, 5); val taken = known.values.filter { it !== p && it.on }.map { it.token } + (if (playing()) game.players.map { it.token } else emptyList())
                p.token = if (want !in taken) want else (0..5).firstOrNull { it !in taken } ?: -1
            }
            conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
            conns[id] = c; c.pid = id; c.push(boardJson)
            publish(); return@synchronized
        }
        val p = c.pid?.let { known[it] } ?: return@synchronized
        val host = known.values.firstOrNull { it.on } === p
        val now = System.currentTimeMillis(); val g = game
        val ok = when (t) {
            "start" -> { if (host && !playing()) startGame(); false }
            "bots" -> { if (host && !playing()) { bots = m.optInt("v", 0).coerceIn(0, 5); true } else false }
            "mode" -> { if (host && !playing()) { mode = m.optInt("v", 1).coerceIn(0, 2); true } else false }
            "roll" -> g.roll(p, now)
            "buy" -> g.buy(p, now)
            "auction" -> g.auction(p, now)
            "bid" -> g.bid(p, m.optInt("v", 0), now)
            "ok" -> g.cardOk(p, now)
            "end" -> g.endTurn(p, now)
            "jailpay" -> g.payJail(p)
            "jailcard" -> g.useCard(p)
            "act" -> g.manage(p, m.optInt("a", -1), m.optInt("sq", -1), now)
            "bankrupt" -> g.bankrupt(p, now)
            "trade" -> g.propose(p, m.optInt("to", -1), ints(m.optJSONArray("give")), ints(m.optJSONArray("get")), m.optInt("giveCash", 0), m.optInt("getCash", 0), now)
            "answer" -> g.answer(p, m.optBoolean("yes", false), now)
            else -> false
        }
        if (ok) publish()
    }

    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.let { it.on = false; it.offAt = System.currentTimeMillis() }; publish() }
    }

    private fun publish() {
        val g = game; val live = g.phase != 0; val now = System.currentTimeMillis()
        val seats = if (live) g.players.toList() else humans()
        val cur = if (playing()) g.current else null; val B = Rules.B
        val views = seats.mapIndexed { i, s -> SeatView(s.name, s.token, s.bot, s.on, s.cash, s.pos, s.jail > 0, s.out, s.wins, if (live) g.worth(i) else 0, s.walk, if (live) g.owner.count { it == i } else 0) }
        val focus = if (!playing()) -1 else if (g.step == Rules.AUCTION) g.aSq else if (B[cur!!.pos].price > 0 && B[cur.pos].kind != Rules.TAX && g.step != Rules.MOVE) cur.pos else -1
        val n = cur?.name.orEmpty()
        val note = if (cur == null) "" else when (g.step) {
            Rules.ROLL -> if (cur.jail > 0) "$n is in jail: roll a double" else "$n: roll the dice"
            Rules.MOVE -> "$n rolled ${g.d1 + g.d2}"
            Rules.BUY -> "$n: buy ${B[cur.pos].name}?"
            Rules.AUCTION -> "Auction! Bid on your phone"
            Rules.CARD -> if (g.deck == 0) "Chance" else "Community Chest"
            Rules.DEBT -> "$n must raise £${-cur.cash}"
            Rules.TRADE -> "${g.players[g.tFrom].name} offers ${g.players[g.tTo].name} a trade"
            else -> "$n: end your turn"
        }
        snap = Snap(g.phase, views, if (playing()) g.turn else -1, g.step, g.d1, g.d2, g.rolls, g.owner.clone(), g.houses.clone(), g.mort.clone(), if (g.phase == 3) g.winner else -1, msg, msgAt, bots, mode,
            known.values.count { it.on && it !in seats }, if (g.step == Rules.CARD && playing()) g.card?.text.orEmpty() else "", g.deck, focus, g.bid, if (g.bidder >= 0) g.players[g.bidder].name else "", g.until, if (playing()) g.endAt else 0, note)
        val list = JSONArray()
        views.forEachIndexed { i, it -> list.put(JSONObject().put("name", it.name).put("token", it.token).put("bot", it.bot).put("on", it.on).put("cash", it.cash).put("pos", it.pos).put("jail", it.jail).put("out", it.out)
            .put("wins", it.wins).put("worth", it.worth).put("hot", i == snap.turn)) }
        val host = known.values.firstOrNull { it.on }
        val own = JSONArray(g.owner); val hs = JSONArray(g.houses); val mg = JSONArray(g.mort.map { if (it) 1 else 0 })
        for ((id, c) in conns) {
            val p = known[id] ?: continue
            val me = seats.indexOf(p); val mine = cur === p
            val o = JSONObject().put("t", "state").put("phase", g.phase).put("players", list).put("me", me).put("token", p.token).put("host", host === p).put("bots", bots).put("mode", mode)
                .put("room", 6 - humans().size).put("step", if (playing()) g.step else -1).put("d1", g.d1).put("d2", g.d2).put("rolls", g.rolls).put("mine", mine).put("turnName", n).put("note", note)
                .put("msg", if (now - msgAt < 4000) msg else "").put("name", p.name).put("left", if (playing() && g.endAt > 0) maxOf(0, g.endAt - now) else -1)
            if (live) o.put("own", own).put("hs", hs).put("mg", mg)
            if (playing() && me >= 0) {
                if (mine && g.step == Rules.ROLL) o.put("canRoll", true).put("jail", JSONObject().put("n", p.jail).put("cards", p.cards).put("canPay", p.cash >= 50))
                if (g.step == Rules.BUY) o.put("buy", JSONObject().put("sq", cur!!.pos).put("can", mine && p.cash >= B[cur.pos].price))
                if (g.step == Rules.AUCTION) o.put("auc", JSONObject().put("sq", g.aSq).put("bid", g.bid).put("by", snap.bidder).put("byMe", g.bidder == me).put("left", maxOf(0, g.until - now)))
                if (g.step == Rules.CARD) o.put("card", JSONObject().put("deck", g.deck).put("text", g.card?.text.orEmpty()))
                if (g.step == Rules.TRADE) o.put("trade", JSONObject().put("from", g.tFrom).put("to", g.tTo).put("give", JSONArray(g.tGive)).put("get", JSONArray(g.tGet)).put("giveCash", g.tGiveCash).put("getCash", g.tGetCash))
                if (g.canManage(p)) { val acts = JSONObject()
                    for (s in 0..39) if (g.owner[s] == me) acts.put("$s", (if (g.canBuild(s)) 1 else 0) or (if (g.canSell(s)) 2 else 0) or (if (g.canMortgage(s)) 4 else 0) or (if (g.canRedeem(s)) 8 else 0))
                    o.put("acts", acts).put("canTrade", g.step != Rules.DEBT) }
            }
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
