package tv.onnow.backgammon

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** The board. Each seat counts its own points 0..23 with its home at 0..5 and moves downwards; 24 is the bar. Seat 0's point r is pts[r], seat 1's is pts[23 - r]; pts > 0 are seat 0's checkers. */
class Board(val pts: IntArray, val bar: IntArray, val off: IntArray) {
    fun copy() = Board(pts.clone(), bar.clone(), off.clone())
    /** Checkers on seat s's point r: its own are positive, the other side's negative. */
    fun at(s: Int, r: Int) = if (s == 0) pts[r] else -pts[23 - r]
    private fun set(s: Int, r: Int, v: Int) { if (s == 0) pts[r] = v else pts[23 - r] = -v }
    fun pips(s: Int): Int { var n = bar[s] * 25; for (r in 0..23) if (at(s, r) > 0) n += at(s, r) * (r + 1); return n }
    fun can(s: Int, r: Int, d: Int): Boolean {
        if (r == 24) { if (bar[s] == 0) return false } else if (bar[s] > 0 || at(s, r) <= 0) return false
        val t = r - d
        if (t >= 0) return at(s, t) >= -1
        for (i in 6..23) if (at(s, i) > 0) return false
        if (t == -1) return true
        for (i in r + 1..5) if (at(s, i) > 0) return false
        return true
    }
    /** Moves one checker; returns true when it hit a blot. */
    fun play(s: Int, r: Int, d: Int): Boolean {
        if (r == 24) bar[s]-- else set(s, r, at(s, r) - 1)
        val t = r - d; if (t < 0) { off[s]++; return false }
        val hit = at(s, t) == -1; if (hit) { set(s, t, 0); bar[1 - s]++ }
        set(s, t, at(s, t) + 1); return hit
    }
    /** Every legal way to play the dice, each a list of (from, die). As many dice as possible must be played, and a lone die must be the bigger one when it can be. */
    fun turns(s: Int, dice: List<Int>): List<List<IntArray>> {
        val out = ArrayList<List<IntArray>>()
        fun go(b: Board, left: List<Int>, done: List<IntArray>) {
            var any = false
            for (d in left.distinct()) for (r in 24 downTo 0) if (b.can(s, r, d)) { any = true; val n = b.copy(); n.play(s, r, d); go(n, left - d, done + intArrayOf(r, d)) }
            if (!any) out += done
        }
        go(this, dice, emptyList())
        val max = out.maxOf { it.size }; var best = out.filter { it.size == max }
        if (max == 1 && dice.size == 2 && dice[0] != dice[1]) { val big = maxOf(dice[0], dice[1]); if (best.any { it[0][1] == big }) best = best.filter { it[0][1] == big } }
        return best
    }
    /** How good the board looks to seat s once its turn is done. */
    fun value(s: Int): Int {
        var v = (pips(1 - s) - pips(s)) * 2 + off[s] * 6 + bar[1 - s] * 14
        for (r in 0..23) { val n = at(s, r)
            if (n >= 2) v += if (r in 3..7) 10 else 5
            if (n == 1) { var risk = 0; for (q in r + 1..minOf(23, r + 11)) if (at(s, q) < 0) risk++; if (bar[1 - s] > 0 && r >= 18) risk++; if (risk > 0) v -= 6 + risk * 3 + (23 - r) / 2 } }
        return v
    }
    companion object {
        fun start() = Board(IntArray(24).also { it[23] = 2; it[12] = 5; it[7] = 3; it[5] = 5; it[0] = -2; it[11] = -5; it[16] = -3; it[18] = -5 }, IntArray(2), IntArray(2))
    }
}

class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "backgammon", asset) {
    override val maxBots = 1; override val maxPlayers = 2; override val opts = arrayOf("Single game", "First to 3", "First to 5"); override val optName = "Match"
    var b = Board.start(); var turn = 0; val dice = IntArray(2); var left: List<Int> = emptyList(); var rolledAt = 0L
    /** 0 waiting for the roll, 1 moving checkers. */
    var step = 0; private var botAt = 0L; private var nextAt = 0L; val won = IntArray(2); var round = 1
    /** The last checker moved, as board spots for the TV: 0..23 seat 0's points, 24/25 the bars, 26/27 borne off. */
    var from = -1; var to = -1; var movedAt = 0L
    val need get() = intArrayOf(1, 3, 5)[opt]
    override fun score(seat: Int) = "${won[seat]}"
    override fun begin(now: Long) { won.fill(0); round = 1; deal(now, rng.nextInt(2)) }
    private fun deal(now: Long, first: Int) { b = Board.start(); turn = first; step = 0; left = emptyList(); dice.fill(0); from = -1; to = -1; nextAt = 0; botAt = now + 1200; say("${seats[turn].name} rolls first") }
    fun options() = if (step == 1) b.turns(turn, left) else emptyList()
    fun roll(seat: Int, now: Long, a: Int = 1 + rng.nextInt(6), c: Int = 1 + rng.nextInt(6)): Boolean {
        if (seat != turn || step != 0 || nextAt > 0) return false
        dice[0] = a; dice[1] = c; left = if (a == c) listOf(a, a, a, a) else listOf(a, c); rolledAt = now; step = 1; sound(0); botAt = now + 1700
        if (options()[0].isEmpty()) { say("${seats[turn].name} cannot move"); pass(now + 1500) }
        return true
    }
    private fun pass(now: Long) { turn = 1 - turn; step = 0; left = emptyList(); botAt = now + 1100 }
    private fun spot(s: Int, r: Int) = if (r == 24) 24 + s else if (r < 0) 26 + s else if (s == 0) r else 23 - r
    fun move(seat: Int, r: Int, d: Int, now: Long): Boolean {
        if (seat != turn || step != 1 || nextAt > 0 || options().none { it.isNotEmpty() && it[0][0] == r && it[0][1] == d }) return false
        from = spot(seat, r); to = spot(seat, r - d); movedAt = now; val hit = b.play(seat, r, d); left = left - d; sound(if (hit) 2 else 1); botAt = now + 800
        if (b.off[seat] == 15) { val o = 1 - seat
            val pts = if (b.off[o] > 0) 1 else if (b.bar[o] > 0 || (0..5).any { b.at(seat, it) < 0 }) 3 else 2; won[seat] += pts
            val how = if (pts == 3) " with a backgammon" else if (pts == 2) " with a gammon" else ""
            if (won[seat] >= need) over(seat, if (need == 1) "${seats[seat].name} wins$how!" else "${seats[seat].name} wins the match ${won[seat]}-${won[o]}!")
            else { say("${seats[seat].name} wins game $round$how"); sound(3); nextAt = now + 4500 }
        } else if (left.isEmpty() || options()[0].isEmpty()) pass(now)
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "roll" -> roll(seat, now); "mv" -> move(seat, m.optInt("f", -1), m.optInt("d", 0), now)
        "resign" -> { over(1 - seat, "${seats[seat].name} resigned. ${seats[1 - seat].name} wins!"); true }
        else -> false
    }
    override fun tick(now: Long): Boolean {
        if (nextAt > 0) { if (now < nextAt) return false; round++; deal(now, (round - 1) % 2); return true }
        if (!auto(seats[turn], now) || now < botAt) return false
        if (step == 0) return roll(turn, now)
        val s = turn; val best = options().maxByOrNull { seq -> val n = b.copy(); seq.forEach { n.play(s, it[0], it[1]) }; n.value(s) * 8 + rng.nextInt(8) } ?: return false
        return best.isNotEmpty() && move(s, best[0][0], best[0][1], now)
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        val v = if (seat == 1) 1 else 0; val first = LinkedHashSet<String>(); if (seat == turn) for (q in options()) if (q.isNotEmpty()) first += "${q[0][0]},${q[0][1]}"
        o.put("turn", turn).put("step", step).put("dice", JSONArray(dice)).put("left", JSONArray(left)).put("pt", JSONArray(IntArray(24) { b.at(v, it) })).put("bar", JSONArray(intArrayOf(b.bar[v], b.bar[1 - v])))
            .put("off", JSONArray(intArrayOf(b.off[v], b.off[1 - v]))).put("pips", JSONArray(intArrayOf(b.pips(v), b.pips(1 - v)))).put("mv", JSONArray(first.map { val (f, d) = it.split(","); JSONArray(intArrayOf(f.toInt(), d.toInt())) }))
            .put("won", JSONArray(won)).put("need", need).put("round", round).put("wait", nextAt > 0)
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var board = 0
    private val col = intArrayOf(0xF2EDE0, 0x23242C)
    override val tilt = 54.0; override val dist = 5.3f; override val lookZ = 0.1f
    override fun hot() = if (g.turn == 0) 0xFFE9B0 else 0x2E9BFF
    override fun setup() {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.RGB_565); val cv = Canvas(b); cv.scale(1f, 1024f / 768f); val p = Paint(Paint.ANTI_ALIAS_FLAG); val path = Path()
        p.color = 0xFF5A2E14.toInt(); cv.drawRect(0f, 0f, 1024f, 768f, p); p.color = 0xFF3A1C0C.toInt(); for (k in 0..40) cv.drawRect(0f, k * 19f + (k * 7 % 5), 1024f, k * 19f + 3f + (k * 7 % 5), p)
        for (half in 0..1) { val l = if (half == 0) 34f else 546f; p.color = 0xFF0F5C3C.toInt(); cv.drawRect(l, 34f, l + 444f, 734f, p); p.color = 0x22000000; for (k in 0..34) cv.drawRect(l, 34f + k * 20f, l + 444f, 36f + k * 20f, p)
            for (i in 0..5) for (top in 0..1) { val x = l + i * 74f; p.color = if ((i + top) % 2 == 0) 0xFFC8202C.toInt() else 0xFFF0DEB4.toInt()
                path.rewind(); if (top == 0) { path.moveTo(x + 3f, 34f); path.lineTo(x + 71f, 34f); path.lineTo(x + 37f, 330f) } else { path.moveTo(x + 3f, 734f); path.lineTo(x + 71f, 734f); path.lineTo(x + 37f, 438f) }; path.close(); cv.drawPath(path, p) } }
        p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFFD9A441.toInt(); cv.drawRect(31f, 31f, 481f, 737f, p); cv.drawRect(543f, 31f, 993f, 737f, p); cv.drawRect(3f, 3f, 1021f, 765f, p)
        board = tex(b, true)
    }
    /** Where the k-th checker on a spot sits: x, y, z. */
    private fun place(spot: Int, k: Int, out: FloatArray) {
        val pw = 0.224f; val lay = k / 5; val i = k % 5
        when {
            spot < 24 -> { val bottom = spot < 12; val c = if (bottom) spot else 23 - spot
                out[0] = if (c < 6) 0.103f + (5.5f - c) * pw else -1.447f + (11.5f - c) * pw; out[2] = (0.945f - 0.2f * i - 0.05f * lay) * (if (bottom) 1f else -1f) }
            spot < 26 -> { out[0] = 0f; out[2] = (0.2f + 0.21f * i) * (if (spot == 24) -1f else 1f) }
            else -> { out[0] = 1.68f; out[2] = (1.0f - 0.062f * k) * (if (spot == 26) 1f else -1f) }
        }
        out[1] = 0.068f * lay
    }
    private val a = FloatArray(3); private val c = FloatArray(3)
    private fun piece(s: Int, spot: Int, k: Int, fly: Float) {
        place(spot, k, a)
        if (fly < 1f && g.from >= 0) { place(g.from, 0, c); a[0] = c[0] + (a[0] - c[0]) * fly; a[2] = c[2] + (a[2] - c[2]) * fly; a[1] += 0.45f * Math.sin(Math.PI * fly).toFloat() }
        if (spot >= 26) { put(M.DISC, col[s], a[0], 0.1f, a[2], 0.2f, 0.3f, 0.2f, rx = 90f, spec = 1f, rim = 0.5f); return }
        put(M.DISC, col[s], a[0], a[1], a[2], 0.2f, 0.3f, 0.2f, spec = 1f, rim = 0.6f); put(M.DISC, if (s == 0) 0xD8CFB8 else 0x3A3C48, a[0], a[1] + 0.045f, a[2], 0.13f, 0.14f, 0.13f, spec = 1f, rim = 0.6f)
    }
    override fun frame(now: Long) {
        useLit(); put(M.SLAB, 0x4A2410, 0f, -0.1f, 0f, 3.16f, 0.1f, 2.36f, spec = 0.8f, rim = 0.6f); put(M.SLAB, 0x4A2410, 1.68f, -0.1f, 0f, 0.3f, 0.1f, 2.36f, spec = 0.8f, rim = 0.6f)
        useFlat(false); flat(board, 0f, 0f, 3.1f, 2.3f)
        useLit(); val wall = System.currentTimeMillis(); val fly = if (g.phase == 0) 1f else ((wall - g.movedAt) / 380f).coerceIn(0f, 1f)
        val bd = g.b
        for (i in 0..23) { val n = bd.pts[i]; val s = if (n > 0) 0 else 1; val cnt = Math.abs(n); for (k in 0 until cnt) piece(s, i, k, if (i == g.to && k == cnt - 1) fly else 1f) }
        for (s in 0..1) { for (k in 0 until bd.bar[s]) piece(s, 24 + s, k, if (g.to == 24 + s && k == bd.bar[s] - 1) fly else 1f); for (k in 0 until bd.off[s]) piece(s, 26 + s, k, if (g.to == 26 + s && k == bd.off[s] - 1) fly else 1f) }
        if (g.phase != 0 && g.dice[0] > 0) { val t = ((wall - g.rolledAt) / 900f).coerceIn(0f, 1f); val x = if (g.turn == 0) 0.52f else -0.92f
            for (i in 0..1) { val used = g.step == 0 || (g.dice[0] != g.dice[1] && g.dice[i] !in g.left) || (g.dice[0] == g.dice[1] && g.left.size <= i * 2)
                die(g.dice[i], x + i * 0.4f, 0.02f * (i * 2 - 1), t, 20f + i * 50f, 0.2f, if (used) 0x8A8E9C else 0xF6F4EE) } }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "BACKGAMMON", 0xFF2E9BFF.toInt()) {
    private val g = h; private val pc = intArrayOf(0xFFFFE9B0.toInt(), 0xFF2E9BFF.toInt())
    override val how = "Two phones, or one against the computer"
    override val logoArt = "backgammon/logo.png"; override val logoBox = floatArrayOf(610f, 6f, 1310f, 176f)
    override val toastY = 232f
    private fun side(cv: Canvas, names: List<String>, hot: Int, live: Boolean) {
        for (i in names.indices) { val x = if (i == 0) 40f else 1500f
            card(cv, i, x, 300f, 380f, 150f, hot == i, if (live) "${g.won[i]}" else "", names[i], pc[i], live && g.won[i] > g.won[1 - i])
            neon(cv, x, 474f, x + 380f, 640f, 26f, navy, pc[i], 3f); text(cv, if (i == 0) "Cream checkers" else "Black checkers", x + 190f, 510f, 28f, Color.WHITE, Paint.Align.CENTER)
            if (live) { text(cv, "Pips to go: ${g.b.pips(i)}", x + 190f, 560f, 28f, soft, Paint.Align.CENTER); text(cv, "Borne off: ${g.b.off[i]} / 15", x + 190f, 604f, 28f, soft, Paint.Align.CENTER) }
            else text(cv, if (i == 0) "Home: bottom right" else "Home: top right", x + 190f, 572f, 26f, soft, Paint.Align.CENTER) }
    }
    override fun lobby(cv: Canvas, H: Float) {
        val people = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer" }; side(cv, people.take(2), -1, false)
        if (people.size >= 2) button(cv, 40f, 700f, 420f, 784f, "▶  Press OK to Play", blue)
        neon(cv, 40f, 810f, 420f, 890f, 26f, navy, 0xFFB04DFF.toInt(), 3f); text(cv, if (hub.cpu() > 0) "◀  Vs Computer  ▶" else "◀  Two Players  ▶", 230f, 850f, 28f, Color.WHITE, Paint.Align.CENTER)
        neon(cv, 40f, 910f, 420f, 990f, 26f, navy, 0xFF3CD26E.toInt(), 3f); text(cv, "▲  ${hub.opts[hub.opt]}  ▼", 230f, 950f, 28f, Color.WHITE, Paint.Align.CENTER)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        side(cv, g.seats.map { it.name }, if (g.phase == 2) g.turn else -1, true); val who = g.seats[g.turn].name
        neon(cv, 40f, 700f, 420f, 784f, 30f, navy, pc[g.turn], 4f); text(cv, if (g.step == 0) "$who to roll" else "$who to move", 230f, 742f, 30f, Color.WHITE, Paint.Align.CENTER, 350f)
        text(cv, if (g.need == 1) "Single game" else "First to ${g.need}  ·  Game ${g.round}", 1690f, 700f, 28f, soft, Paint.Align.CENTER)
        if (g.movedAt + 500 > now || g.rolledAt + 1000 > now) postInvalidateDelayed(40)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8262, 8263, 8264)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
