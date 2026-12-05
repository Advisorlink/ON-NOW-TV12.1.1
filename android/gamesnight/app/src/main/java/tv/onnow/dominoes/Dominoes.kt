package tv.onnow.dominoes

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** One laid tile on the table: centre, whether it lies along x, and the value on each half (lo = left or far half). */
class Laid(val x: Float, val z: Float, val alongX: Boolean, val lo: Int, val hi: Int)

/** Draw dominoes with a double-six set: match an open end, draw when you can't, first out scores everyone else's pips. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "dominoes", asset) {
    companion object {
        const val L = 0.36f; const val W = 0.18f; const val EDGE = 1.3f
        fun a(t: Int) = t / 8; fun b(t: Int) = t % 8; fun pips(t: Int) = a(t) + b(t)
        /** Where every tile of the line sits: the first tile played is in the middle, one arm runs right and snakes toward the players, the other runs left and snakes away. */
        fun layout(chain: List<IntArray>, origin: Int): List<Laid> {
            val out = ArrayList<Laid>(); if (chain.isEmpty()) return out
            val first = chain[origin]; val w0 = if (first[0] == first[1]) W else L
            fun arm(tiles: List<IntArray>, dir0: Int, turn: Int, x0: Float) {
                var x = x0; var z = 0f; var dir = dir0; var down = false
                for (t in tiles) {
                    val vin = if (dir0 > 0) t[0] else t[1]; val vout = if (dir0 > 0) t[1] else t[0]; val dbl = vin == vout
                    if (!down && kotlin.math.abs(x + dir * (if (dbl) W else L)) > EDGE) { down = true; x -= dir * W / 2; z += turn * W / 2 }
                    if (down) { out += Laid(x, z + turn * L / 2, false, if (turn > 0) vin else vout, if (turn > 0) vout else vin); z += turn * L; x += -dir * W / 2; z -= turn * W / 2; dir = -dir; down = false }
                    else { val len = if (dbl) W else L; out += Laid(x + dir * len / 2, z, !dbl, if (dir > 0) vin else vout, if (dir > 0) vout else vin); x += dir * len }
                }
            }
            out += Laid(0f, 0f, first[0] != first[1], first[0], first[1])
            arm(chain.subList(origin + 1, chain.size), 1, 1, w0 / 2); arm(chain.subList(0, origin).reversed(), -1, -1, -w0 / 2)
            return out
        }
    }
    override val maxBots = 3; override val maxPlayers = 4; override val opts = arrayOf("3 rounds", "5 rounds", "First to 100"); override val optName = "Game"
    var hands = Array(0) { ArrayList<Int>() }; val bone = ArrayList<Int>(); val chain = ArrayList<IntArray>(); var origin = 0
    var turn = 0; var pts = IntArray(0); var roundNo = 0; var passes = 0; var lastWin = -1
    /** 0 playing, 1 round over. */
    var step = 0; var until = 0L; private var botAt = 0L
    val rounds get() = if (opt == 0) 3 else 5
    override fun score(seat: Int) = "${pts.getOrElse(seat) { 0 }}"
    override fun begin(now: Long) { pts = IntArray(seats.size); roundNo = 0; lastWin = -1; deal(now) }
    private fun arm(now: Long) { until = now + 45000; botAt = now + 1500 }
    fun deal(now: Long) {
        val all = ArrayList<Int>(); for (i in 0..6) for (j in i..6) all += i * 8 + j
        java.util.Collections.shuffle(all, rng); hands = Array(seats.size) { s -> ArrayList(all.subList(s * 7, s * 7 + 7)) }
        bone.clear(); bone.addAll(all.subList(seats.size * 7, all.size)); chain.clear(); origin = 0; passes = 0; step = 0
        turn = if (lastWin >= 0) lastWin else seats.indices.maxByOrNull { s -> hands[s].maxOf { if (a(it) == b(it)) 100 + a(it) else pips(it) } } ?: 0
        arm(now)
    }
    /** 1 fits the left end, 2 the right end, 3 either. */
    fun fits(t: Int): Int { if (chain.isEmpty()) return 3; val l = chain.first()[0]; val r = chain.last()[1]; return (if (a(t) == l || b(t) == l) 1 else 0) or (if (a(t) == r || b(t) == r) 2 else 0) }
    private fun next(now: Long) { turn = (turn + 1) % seats.size; arm(now) }
    fun play(seat: Int, t: Int, right: Boolean, now: Long): Boolean {
        if (step != 0 || seat != turn || t !in hands[seat]) return false
        val f = fits(t); if (f == 0) return false
        val r = if (f == 3) right else f == 2
        if (chain.isEmpty()) chain += intArrayOf(a(t), b(t))
        else if (r) { val e = chain.last()[1]; chain += if (a(t) == e) intArrayOf(a(t), b(t)) else intArrayOf(b(t), a(t)) }
        else { val e = chain.first()[0]; chain.add(0, if (b(t) == e) intArrayOf(a(t), b(t)) else intArrayOf(b(t), a(t))); origin++ }
        hands[seat].remove(t); passes = 0; sound(1)
        if (hands[seat].isEmpty()) endRound(seat, false, now) else next(now)
        return true
    }
    fun stuck(seat: Int) = hands[seat].none { fits(it) != 0 }
    fun draw(seat: Int, now: Long): Boolean {
        if (step != 0 || seat != turn || !stuck(seat) || bone.isEmpty()) return false
        hands[seat] += bone.removeAt(bone.size - 1); sound(4); arm(now); return true
    }
    fun pass(seat: Int, now: Long): Boolean {
        if (step != 0 || seat != turn || !stuck(seat) || bone.isNotEmpty()) return false
        passes++; say("${seats[seat].name} can't go")
        if (passes >= seats.size) { val w = seats.indices.minByOrNull { s -> hands[s].sumOf { pips(it) } } ?: 0; endRound(w, true, now) } else next(now)
        return true
    }
    private fun endRound(w: Int, blocked: Boolean, now: Long) {
        val gain = seats.indices.filter { it != w }.sumOf { s -> hands[s].sumOf { pips(it) } }
        pts[w] += gain; lastWin = w; step = 1; until = now + 6500; sound(3)
        say(if (blocked) "Blocked! ${seats[w].name} has the fewest pips: +$gain" else "${seats[w].name} is out: +$gain")
    }
    /** What the computer (or a player who ran out of time) does. */
    fun auto(seat: Int, now: Long): Boolean {
        val t = hands[seat].filter { fits(it) != 0 }.maxByOrNull { pips(it) + if (a(it) == b(it)) 20 else 0 }
        return if (t != null) play(seat, t, true, now) else if (bone.isNotEmpty()) draw(seat, now) else pass(seat, now)
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "play" -> play(seat, m.optInt("tile", -1), m.optInt("s", 1) == 1, now)
        "draw" -> draw(seat, now)
        "pass" -> pass(seat, now)
        "end" -> if (known.values.firstOrNull { it.on } === p) { finish(); true } else false
        else -> false
    }
    private fun finish() { val w = seats.indices.maxByOrNull { pts[it] } ?: 0; over(w, "${seats[w].name} wins with ${pts[w]} points!") }
    override fun tick(now: Long): Boolean {
        if (step == 1) { if (now < until) return false
            roundNo++; if ((opt == 2 && pts.max() >= 100) || (opt != 2 && roundNo >= rounds)) finish() else deal(now); return true }
        return if ((auto(seats[turn], now) && now >= botAt) || now >= until) auto(turn, now) else false
    }
    fun roundLabel() = if (opt == 2) "Round ${roundNo + 1}" else "Round ${minOf(roundNo + 1, rounds)} of $rounds"
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("turn", turn).put("step", step).put("bone", bone.size).put("round", roundLabel()).put("n", JSONArray(hands.map { it.size }))
            .put("ends", if (chain.isEmpty()) JSONArray() else JSONArray(intArrayOf(chain.first()[0], chain.last()[1])))
            .put("hand", JSONArray(if (seat >= 0) hands[seat].map { JSONArray(intArrayOf(a(it), b(it), fits(it), it)) } else emptyList<JSONArray>()))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h
    override val tilt = 52.0; override val dist = 5.4f; override val lookZ = 0.1f; override val felt = 0x101E4A
    override fun hot() = 0x2E9BFF
    override fun setup() {}
    private val pip = arrayOf(intArrayOf(), intArrayOf(4), intArrayOf(0, 8), intArrayOf(0, 4, 8), intArrayOf(0, 2, 6, 8), intArrayOf(0, 2, 4, 6, 8), intArrayOf(0, 2, 3, 5, 6, 8))
    private fun half(v: Int, cx: Float, cz: Float, alongX: Boolean) { for (k in pip[v]) { val u = (k % 3 - 1) * 0.048f; val w = (k / 3 - 1) * 0.048f
        put(M.DISC, 0x15161C, cx + (if (alongX) w else u), 0.062f, cz + (if (alongX) u else w), 0.034f, 0.03f, 0.034f, spec = 0.3f, rim = 0.1f) } }
    private fun tile(t: Laid) {
        put(M.SLAB, 0xF3ECD8, t.x, 0.012f, t.z, if (t.alongX) Hub.L else Hub.W, 0.05f, if (t.alongX) Hub.W else Hub.L, spec = 0.9f, rim = 0.4f)
        put(M.SLAB, 0xB08A2E, t.x, 0.06f, t.z, if (t.alongX) 0.012f else Hub.W * 0.8f, 0.006f, if (t.alongX) Hub.W * 0.8f else 0.012f, spec = 0.6f, rim = 0.2f)
        val d = Hub.L / 4; half(t.lo, t.x - (if (t.alongX) d else 0f), t.z - (if (t.alongX) 0f else d), t.alongX); half(t.hi, t.x + (if (t.alongX) d else 0f), t.z + (if (t.alongX) 0f else d), t.alongX)
    }
    private val demo = listOf(intArrayOf(3, 6), intArrayOf(6, 6), intArrayOf(6, 2), intArrayOf(2, 5), intArrayOf(5, 5), intArrayOf(5, 1))
    override fun frame(now: Long) {
        table(1.25f)
        val live = g.phase != 0; val line = if (live) Hub.layout(g.chain.toList(), g.origin) else Hub.layout(demo, 2)
        for (t in line) tile(t)
        val n = if (live) g.seats.size else 4
        for (s in 0 until n) { val side = if (n == 2) s * 2 else s; val cnt = if (live) g.hands[s].size else 7
            for (i in 0 until cnt) { val o = (i - (cnt - 1) / 2f) * 0.17f
                when (side) { 0 -> put(M.SLAB, 0xEDE5CF, o, 0.012f, 1.52f, 0.15f, 0.3f, 0.05f, spec = 0.9f, rim = 0.4f); 2 -> put(M.SLAB, 0xEDE5CF, o, 0.012f, -1.52f, 0.15f, 0.3f, 0.05f, spec = 0.9f, rim = 0.4f)
                    1 -> put(M.SLAB, 0xEDE5CF, -1.56f, 0.012f, o, 0.05f, 0.3f, 0.15f, spec = 0.9f, rim = 0.4f); else -> put(M.SLAB, 0xEDE5CF, 1.56f, 0.012f, o, 0.05f, 0.3f, 0.15f, spec = 0.9f, rim = 0.4f) } } }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "DOMINOES", 0xFF2E9BFF.toInt()) {
    private val g = h
    override val how = "2 to 4 players; computers can fill in"
    override val logoArt = "dominoes/logo.png"; override val logoBox = floatArrayOf(40f, 150f, 470f, 390f); override val top = 420f
    override fun game(cv: Canvas, H: Float, now: Long) {
        val best = g.pts.maxOrNull() ?: 0
        for (i in g.seats.indices) plate(cv, i, 40f, top + i * 120f, g.phase == 2 && g.step == 0 && g.turn == i, g.score(i), "Tiles: ${g.hands[i].size}", best > 0 && g.pts[i] == best, 430f)
        neon(cv, 1500f, 170f, 1880f, 330f, 26f, navy, accent, 3f)
        text(cv, g.roundLabel(), 1690f, 214f, 36f, Color.WHITE, Paint.Align.CENTER); text(cv, "Boneyard: ${g.bone.size} tiles", 1690f, 262f, 28f, gold, Paint.Align.CENTER)
        text(cv, if (g.opt == 2) "First to 100 wins" else "Most points wins", 1690f, 300f, 22f, soft, Paint.Align.CENTER)
        if (g.phase == 2 && g.step == 0) { neon(cv, 1460f, H - 230f, 1880f, H - 120f, 30f, navy, seatCol[g.turn % 8], 4f)
            text(cv, "${g.seats[g.turn].name} to play", 1670f, H - 175f, 34f, Color.WHITE, Paint.Align.CENTER, 390f) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8342, 8343, 8344)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
