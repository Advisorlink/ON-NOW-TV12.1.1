package tv.onnow.trouble

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Pop the die, race four pegs round the track and into the finish row. A 6 brings a peg out and pops again; landing on a rival sends it back to base. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "trouble", asset) {
    companion object { const val N = 28; val COL = intArrayOf(0xFF2E3A, 0x2E7BFF, 0xFFC81F, 0x2FCB4F); val NAMES = arrayOf("Red", "Blue", "Yellow", "Green") }
    override val maxBots = 3; override val maxPlayers = 4
    /** Per seat, four pegs: -1 in base, 0..27 steps round the track from its own start, 28..31 the finish row. */
    var pegs = Array(0) { IntArray(4) }; var col = IntArray(0)
    var turn = 0; var die = 1; var pops = 0; var popAt = 0L
    /** 0 waiting for the pop, 1 choosing a peg, 2 no move (pause). */
    var step = 0; var until = 0L; private var botAt = 0L
    override fun score(seat: Int) = "${pegs.getOrNull(seat)?.count { it >= N } ?: 0}/4"
    fun spot(seat: Int, rel: Int) = (col[seat] * 7 + rel) % N
    override fun begin(now: Long) {
        pegs = Array(seats.size) { IntArray(4) { -1 } }; col = IntArray(seats.size) { if (seats.size == 2) it * 2 else it }
        turn = rng.nextInt(seats.size); step = 0; arm(now)
    }
    private fun arm(now: Long) { until = now + 30000; botAt = now + 1300 }
    /** Where peg i would land on a roll of d, or -2 when it can't move. */
    fun can(seat: Int, i: Int, d: Int): Int {
        val p = pegs[seat][i]; val n = if (p == -1) (if (d == 6) 0 else return -2) else p + d
        return if (n > N + 3 || pegs[seat].any { it == n }) -2 else n
    }
    fun movable(seat: Int, d: Int) = (0..3).filter { can(seat, it, d) >= 0 }
    private fun next(now: Long) { if (die != 6) turn = (turn + 1) % seats.size; step = 0; arm(now) }
    fun pop(seat: Int, now: Long, forced: Int = 0): Boolean {
        if (step != 0 || seat != turn) return false
        die = if (forced in 1..6) forced else rng.nextInt(6) + 1; pops++; popAt = now; sound(0)
        if (movable(seat, die).isEmpty()) { say("${seats[seat].name} popped a $die: no move" + if (die == 6) ", pop again" else ""); step = 2; until = now + 1700 }
        else { step = 1; until = now + 30000; botAt = now + 1500 }
        return true
    }
    fun move(seat: Int, i: Int, now: Long): Boolean {
        if (step != 1 || seat != turn || i !in 0..3) return false
        val n = can(seat, i, die); if (n < 0) return false
        pegs[seat][i] = n; sound(1); var hit = ""
        if (n < N) for (o in seats.indices) if (o != seat) for (j in 0..3) if (pegs[o][j] in 0 until N && spot(o, pegs[o][j]) == spot(seat, n)) { pegs[o][j] = -1; hit = seats[o].name }
        if (hit.isNotEmpty()) { say("Trouble! ${seats[seat].name} sent $hit back to base"); sound(2) }
        else if (n >= N) say("${seats[seat].name} got a peg home") else if (die == 6) say("${seats[seat].name} popped a 6: pop again")
        if (pegs[seat].all { it >= N }) { over(seat, "${seats[seat].name} got all four pegs home!"); return true }
        next(now); return true
    }
    /** The computer's pick: send a rival back, then get home, then bring a peg out, else the peg furthest along. */
    fun best(seat: Int): Int = movable(seat, die).maxByOrNull { i -> val n = can(seat, i, die)
        val hits = n < N && seats.indices.any { o -> o != seat && pegs[o].any { it in 0 until N && spot(o, it) == spot(seat, n) } }
        (if (hits) 1000 else 0) + (if (n >= N) 500 else 0) + (if (pegs[seat][i] == -1) 300 else 0) + n } ?: -1
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "pop" -> pop(seat, now)
        "move" -> move(seat, m.optInt("i", -1), now)
        "end" -> if (known.values.firstOrNull { it.on } === p) { val w = seats.indices.maxByOrNull { s -> pegs[s].sumOf { it } } ?: 0; over(w, "${seats[w].name} was furthest ahead"); true } else false
        else -> false
    }
    override fun tick(now: Long): Boolean {
        val a = auto(seats[turn], now)
        return when (step) {
            2 -> if (now >= until) { next(now); true } else false
            0 -> if ((a && now >= botAt) || now >= until) pop(turn, now) else false
            else -> if ((a && now >= botAt) || now >= until) move(turn, best(turn), now) else false
        }
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("turn", turn).put("step", step).put("die", die).put("pops", pops).put("col", JSONArray(col)).put("pegs", JSONArray(pegs.map { JSONArray(it) }))
            .put("can", JSONArray(if (seat == turn && step == 1) movable(seat, die) else emptyList<Int>()))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h
    override val tilt = 56.0; override val dist = 6.3f; override val lookZ = 0.1f; override val lookX = -0.25f
    override fun hot() = 0xFF2E3A
    override fun setup() {}
    private fun track(k: Float): FloatArray { val a = Math.toRadians(225.0 + (k + 0.5) * 360.0 / Hub.N); val c = cos(a); val s = sin(a)
        return floatArrayOf((1.12 * sign(c) * abs(c).pow(0.62)).toFloat(), (1.12 * sign(s) * abs(s).pow(0.62)).toFloat()) }
    private fun diag(c: Int, r: Float, side: Float = 0f): FloatArray { val a = Math.toRadians(225.0 + 90.0 * c); return floatArrayOf((cos(a) * r - sin(a) * side).toFloat(), (sin(a) * r + cos(a) * side).toFloat()) }
    private fun base(c: Int, j: Int) = diag(c, 1.62f + (if (j < 2) 0.1f else -0.1f), if (j % 2 == 0) 0.11f else -0.11f)
    private fun at(c: Int, rel: Int, j: Int): FloatArray = when { rel < 0 -> base(c, j); rel < Hub.N -> track(((c * 7 + rel) % Hub.N).toFloat()); else -> diag(c, 0.98f - (rel - Hub.N) * 0.15f) }
    private fun dim(rgb: Int, k: Float) = ((((rgb shr 16) and 255) * k).toInt() shl 16) or ((((rgb shr 8) and 255) * k).toInt() shl 8) or ((rgb and 255) * k).toInt()
    override fun frame(now: Long) {
        useLit()
        put(M.SLAB, 0xC9D8F2, 0f, 0f, 0f, 3.5f, 0.07f, 3.5f, spec = 1f, rim = 0.9f)
        for (c in 0..3) { val q = diag(c, 0.62f); put(M.SLAB, dim(Hub.COL[c], 0.85f), q[0], 0.07f, q[1], 0.82f, 0.008f, 0.82f, spec = 0.9f, rim = 0.5f) }
        for (k in 0 until Hub.N) { val q = track(k.toFloat()); val own = if (k % 7 == 0) Hub.COL[k / 7] else 0xF6F9FF; put(M.DISC, own, q[0], 0.09f, q[1], 0.2f, 0.12f, 0.2f, spec = 1f, rim = 0.8f) }
        for (c in 0..3) {
            for (f in 0..3) { val q = diag(c, 0.98f - f * 0.15f); put(M.DISC, 0xFFFFFF, q[0], 0.082f, q[1], 0.16f, 0.12f, 0.16f, spec = 1f, rim = 0.8f) }
            for (j in 0..3) { val q = base(c, j); put(M.DISC, dim(Hub.COL[c], 0.6f), q[0], 0.07f, q[1], 0.19f, 0.1f, 0.19f, spec = 0.8f, rim = 0.5f) }
        }
        put(M.DISC, 0x0C0E16, 0f, 0.07f, 0f, 0.86f, 0.5f, 0.86f, spec = 1f, rim = 0.6f); put(M.DISC, 0xDFE6F5, 0f, 0.16f, 0f, 0.6f, 0.2f, 0.6f, spec = 1f, rim = 1f)
        val live = g.phase != 0 && g.pegs.isNotEmpty()
        val t = if (live) ((now - g.popAt) / 800f).coerceIn(0f, 1f) else 1f
        die(if (live) g.die else 5, 0f, 0f, t, 20f, 0.3f, 0xF6F4EE, 0.2f)
        for (c in 0..3) {
            val seat = if (live) g.col.indexOf(c) else c
            if (live && seat < 0) continue
            for (j in 0..3) { val rel = if (live) g.pegs[seat][j] else -1; val q = at(c, rel, j)
                val lift = if (live && g.step == 1 && seat == g.turn && g.can(seat, j, g.die) >= 0) 0.05f + 0.05f * sin(now / 180.0).toFloat() else 0f
                put(M.PAWN, Hub.COL[c], q[0], 0.14f + lift, q[1], 0.2f, 0.25f, 0.2f, spec = 1f, rim = 0.6f) }
        }
        useFlat(); tint(0xFFFFFF, 0.22f + if (t < 1f) 0.4f * (1f - t) else 0f); flat(glow, 0f, 0f, 1.5f, 1.5f, 0.5f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "TROUBLE", 0xFFFF2E3A.toInt()) {
    private val g = h
    override val how = "2 to 4 players; computers can fill in"
    override val logoArt = "trouble/logo.png"; override val logoBox = floatArrayOf(40f, 150f, 520f, 388f); override val top = 420f
    override fun game(cv: Canvas, H: Float, now: Long) {
        for (i in g.seats.indices) { val c = 0xFF000000.toInt() or Hub.COL[g.col[i]]
            plate(cv, i, 40f, top + i * 124f, g.phase == 2 && g.turn == i, "", Hub.NAMES[g.col[i]], false, 440f, color = c)
            for (j in 0..3) { val home = j < g.pegs[i].count { it >= Hub.N }; p.shader = null; p.style = Paint.Style.FILL; p.color = if (home) c else 0x33FFFFFF; cv.drawCircle(40f + 300f + j * 34f, top + i * 124f + 48f, 13f, p) } }
        neon(cv, 1500f, 170f, 1880f, 300f, 26f, navy, accent, 3f)
        text(cv, "First to get all 4", 1690f, 212f, 32f, Color.WHITE, Paint.Align.CENTER); text(cv, "pegs home wins!", 1690f, 258f, 32f, gold, Paint.Align.CENTER)
        if (g.phase != 2) return
        val who = g.seats[g.turn].name; val c = 0xFF000000.toInt() or Hub.COL[g.col[g.turn]]
        neon(cv, 1460f, H - 250f, 1880f, H - 110f, 30f, navy, c, 4f)
        text(cv, who, 1670f, H - 208f, 36f, Color.WHITE, Paint.Align.CENTER, 380f)
        text(cv, when (g.step) { 0 -> "Press POP! on your phone"; 1 -> "Popped a ${g.die}: choose a peg"; else -> "Popped a ${g.die}: no move" }, 1670f, H - 154f, 28f, gold, Paint.Align.CENTER, 390f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8362, 8363, 8364)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
