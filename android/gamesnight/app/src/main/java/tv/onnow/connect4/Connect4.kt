package tv.onnow.connect4

import android.content.Context
import android.graphics.Canvas
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream
import kotlin.math.abs

/** Four in a row on a 7 x 6 grid. Cell = column + row * 7, row 0 at the bottom. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "connect4", asset) {
    companion object {
        val LINES: List<IntArray> = ArrayList<IntArray>().apply {
            for (r in 0..5) for (c in 0..6) for ((dc, dr) in listOf(1 to 0, 0 to 1, 1 to 1, 1 to -1)) {
                val ec = c + 3 * dc; val er = r + 3 * dr; if (ec in 0..6 && er in 0..5) add(IntArray(4) { (c + it * dc) + (r + it * dr) * 7 }) }
        }
        fun row(b: IntArray, c: Int): Int { for (r in 0..5) if (b[c + r * 7] < 0) return r; return -1 }
        fun won(b: IntArray): IntArray? = LINES.firstOrNull { l -> b[l[0]] >= 0 && l.all { b[it] == b[l[0]] } }
        private fun value(b: IntArray, me: Int): Int { var v = 0
            for (l in LINES) { var a = 0; var o = 0; for (i in l) if (b[i] == me) a++ else if (b[i] >= 0) o++
                if (o == 0) v += intArrayOf(0, 1, 5, 40, 100000)[a] else if (a == 0) v -= intArrayOf(0, 1, 5, 45, 100000)[o] }
            return v }
        private val ORDER = intArrayOf(3, 2, 4, 1, 5, 0, 6)
        private fun search(b: IntArray, who: Int, me: Int, depth: Int, alpha: Int, beta: Int): Int {
            if (won(b) != null) return if (who == me) -900000 - depth else 900000 + depth
            if (depth == 0) return value(b, me)
            var a = alpha; var bt = beta; var best = if (who == me) Int.MIN_VALUE else Int.MAX_VALUE; var any = false
            for (c in ORDER) { val r = row(b, c); if (r < 0) continue; any = true
                b[c + r * 7] = who; val v = search(b, 1 - who, me, depth - 1, a, bt); b[c + r * 7] = -1
                if (who == me) { if (v > best) best = v; if (best > a) a = best } else { if (v < best) best = v; if (best < bt) bt = best }
                if (a >= bt) break }
            return if (any) best else 0
        }
        fun best(b: IntArray, me: Int, depth: Int = 5): Int { var bc = -1; var bv = Int.MIN_VALUE
            for (c in ORDER) { val r = row(b, c); if (r < 0) continue; b[c + r * 7] = me; val v = search(b, 1 - me, me, depth - 1, Int.MIN_VALUE, Int.MAX_VALUE); b[c + r * 7] = -1; if (v > bv) { bv = v; bc = c } }
            return bc }
    }
    override val maxBots = 1; override val maxPlayers = 2
    val b = IntArray(42) { -1 }; var turn = 0; var last = -1; var line: IntArray? = null; private var botAt = 0L

    override fun begin(now: Long) { b.fill(-1); turn = rng.nextInt(2); last = -1; line = null; botAt = now + 1200; say("${seats[turn].name} goes first") }
    fun drop(seat: Int, c: Int, now: Long): Boolean {
        if (seat != turn || c !in 0..6) return false; val r = row(b, c); if (r < 0) return false
        b[c + r * 7] = seat; last = c + r * 7; sound(2); line = won(b)
        if (line != null) over(seat, "${seats[seat].name} wins!") else if (b.none { it < 0 }) over(-1, "It's a draw!") else { turn = 1 - turn; botAt = now + 1100 }
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = t == "drop" && drop(seat, m.optInt("c", -1), now)
    override fun tick(now: Long) = auto(seats[turn], now) && now >= botAt && drop(turn, best(b.clone(), turn), now)
    override fun view(o: JSONObject, seat: Int, now: Long) { o.put("b", JSONArray(b)).put("turn", turn).put("last", last).put("line", JSONArray(line ?: IntArray(0))) }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private val seen = IntArray(42) { -1 }; private val at = LongArray(42)
    private val col = intArrayOf(0xFF2A3A, 0xFFD21F)
    override val tilt = 13.0; override val dist = 5.6f; override val lookY = 1.22f; override val lookZ = 0f
    override val felt = 0x101A4A
    override fun hot() = col[g.turn]
    override fun setup() {}
    override fun frame(now: Long) {
        val s = 0.37f; val base = 0.24f
        useLit(); put(M.TRAY, felt, 0f, 0f, 0f, 1.15f, 1f, 0.5f, spec = 1f, rim = 0.7f)
        for (sx in intArrayOf(-1, 1)) put(M.SLAB, 0x0E3CB0, sx * 3.62f * s, 0f, 0f, 0.14f, base + 6.15f * s, 0.62f)
        put(M.SLAB, 0x0E3CB0, 0f, 0f, 0f, 7.5f * s, 0.1f, 0.5f)
        for (i in 0 until 42) {
            val v = if (g.phase == 0) -1 else g.b[i]
            if (v != seen[i]) { seen[i] = v; at[i] = now }
            if (v < 0) continue
            val ty = base + (i / 7 + 0.5f) * s; val top = base + 6.7f * s; val t = (now - at[i]) / 1000f
            var y = top - 4.5f * t * t; if (y < ty) { val u = t - Math.sqrt(((top - ty) / 4.5f).toDouble()).toFloat(); y = ty + maxOf(0f, 0.12f * (1f - u * 4f)) * abs(Math.sin(u * 22.0)).toFloat() }
            put(M.DISC, col[v], (i % 7 - 3) * s, y, -0.09f, 0.9f * s, 0.85f, 0.9f * s, rx = 90f, spec = 1f, rim = 0.5f)
        }
        put(M.GRID, 0x1450E0, 0f, base + 3f * s, 0f, s, s, 0.8f, spec = 0.9f, rim = 0.5f)
        g.line?.let { l -> useFlat(); tint(0xFFFFFF, 0.5f + 0.4f * Math.sin(now / 160.0).toFloat()); for (i in l) flat(glow, (i % 7 - 3) * s, 0.2f, 0.5f, 0.5f, base + (i / 7 + 0.5f) * s, rx = 90f) }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "CONNECT 4", 0xFF2E7BFF.toInt()) {
    private val g = h
    override val how = "Two phones, or one against the computer"
    override val logoArt = "connect4/logo.png"; override val logoBox = floatArrayOf(640f, 10f, 1280f, 190f)
    init { seatCol[0] = 0xFFFF2A3A.toInt(); seatCol[1] = 0xFFFFD21F.toInt() }
    override fun results() = hub.seats.map { it.name to "" }
    override fun game(cv: Canvas, H: Float, now: Long) {
        for (i in g.seats.indices) plate(cv, i, if (i == 0) 40f else 1480f, top + 40f, g.turn == i && g.phase == 2, sub = if (g.turn == i && g.phase == 2) "Your turn: pick a column" else if (i == 0) "Red" else "Yellow")
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8162, 8163, 8164)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
