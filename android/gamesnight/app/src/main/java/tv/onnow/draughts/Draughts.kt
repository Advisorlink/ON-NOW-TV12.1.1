package tv.onnow.draughts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** English draughts. Square = column + row * 8; seat 0 starts on rows 0-2 and moves up. 1/2 = seat 0 man/king, 3/4 = seat 1 man/king. Captures are compulsory. */
class Pos(val b: IntArray, var turn: Int, var chain: Int = -1) {
    fun copy() = Pos(b.clone(), turn, chain)
    private fun dirs(v: Int) = if (v % 2 == 0) intArrayOf(1, -1) else if (v == 1) intArrayOf(1) else intArrayOf(-1)
    /** Each move is from, to, captured square (or -1). */
    fun moves(): List<IntArray> {
        val jumps = ArrayList<IntArray>(); val steps = ArrayList<IntArray>()
        for (i in 0..63) { val v = b[i]; if (v == 0 || (v - 1) / 2 != turn || (chain >= 0 && i != chain)) continue; val r = i / 8; val c = i % 8
            for (dr in dirs(v)) for (dc in intArrayOf(-1, 1)) { val r1 = r + dr; val c1 = c + dc; if (r1 !in 0..7 || c1 !in 0..7) continue; val m = c1 + r1 * 8
                if (b[m] == 0) steps += intArrayOf(i, m, -1)
                else if ((b[m] - 1) / 2 != turn) { val r2 = r + 2 * dr; val c2 = c + 2 * dc; if (r2 in 0..7 && c2 in 0..7 && b[c2 + r2 * 8] == 0) jumps += intArrayOf(i, c2 + r2 * 8, m) } } }
        return if (jumps.isNotEmpty() || chain >= 0) jumps else steps
    }
    fun play(m: IntArray) {
        var v = b[m[0]]; b[m[0]] = 0; if (m[2] >= 0) b[m[2]] = 0
        val crown = v % 2 == 1 && m[1] / 8 == (if (turn == 0) 7 else 0); if (crown) v++
        b[m[1]] = v
        if (m[2] >= 0 && !crown) { chain = m[1]; if (moves().isNotEmpty()) return }
        chain = -1; turn = 1 - turn
    }
    fun value(me: Int): Int { var s = 0; for (i in 0..63) { val v = b[i]; if (v == 0) continue; val o = (v - 1) / 2; val adv = if (v % 2 == 0) 0 else if (o == 0) i / 8 else 7 - i / 8
        val w = (if (v % 2 == 0) 170 else 100) + adv * 3; s += if (o == me) w else -w }; return s }
    fun search(me: Int, depth: Int, alpha: Int, beta: Int): Int {
        val ms = moves(); if (ms.isEmpty()) return if (turn == me) -100000 - depth else 100000 + depth
        if (depth <= 0) return value(me)
        var a = alpha; var bt = beta; var best = if (turn == me) Int.MIN_VALUE else Int.MAX_VALUE
        for (m in ms) { val n = copy(); n.play(m); val v = n.search(me, if (n.turn == turn) depth else depth - 1, a, bt)
            if (turn == me) { if (v > best) best = v; if (best > a) a = best } else { if (v < best) best = v; if (best < bt) bt = best }
            if (a >= bt) break }
        return best
    }
    fun best(depth: Int = 6): IntArray? = moves().shuffled().maxByOrNull { m -> val n = copy(); n.play(m); n.search(turn, depth - 1, Int.MIN_VALUE, Int.MAX_VALUE) }
    companion object { fun start() = Pos(IntArray(64) { i -> val r = i / 8; if ((r + i % 8) % 2 == 0) (if (r < 3) 1 else if (r > 4) 3 else 0) else 0 }, 0) }
}

class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "draughts", asset) {
    override val maxBots = 1; override val maxPlayers = 2
    var pos = Pos.start(); var from = -1; var to = -1; var movedAt = 0L; private var botAt = 0L; private var quiet = 0
    override fun begin(now: Long) { pos = Pos.start(); from = -1; to = -1; quiet = 0; botAt = now + 1300 }
    fun count(seat: Int) = pos.b.count { it != 0 && (it - 1) / 2 == seat }
    override fun score(seat: Int) = "${count(seat)}"
    fun move(seat: Int, f: Int, t: Int, now: Long): Boolean {
        if (seat != pos.turn) return false
        val m = pos.moves().firstOrNull { it[0] == f && it[1] == t } ?: return false
        pos.play(m); from = f; to = t; movedAt = now; sound(if (m[2] >= 0) 2 else 1); quiet = if (m[2] >= 0) 0 else quiet + 1; botAt = now + 1000
        if (pos.moves().isEmpty()) over(1 - pos.turn, "${seats[1 - pos.turn].name} wins!") else if (quiet >= 80) over(-1, "It's a draw!")
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        if (t == "resign") { over(1 - seat, "${seats[seat].name} resigned. ${seats[1 - seat].name} wins!"); return true }
        return t == "move" && move(seat, m.optInt("f", -1), m.optInt("to", -1), now)
    }
    override fun tick(now: Long): Boolean { if (!auto(seats[pos.turn], now) || now < botAt) return false; val m = pos.best() ?: return false; return move(pos.turn, m[0], m[1], now) }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("b", JSONArray(pos.b)).put("turn", pos.turn).put("from", from).put("to", to).put("chain", pos.chain)
        o.put("moves", JSONArray(if (seat == pos.turn && phase == 2) pos.moves().map { JSONArray(intArrayOf(it[0], it[1])) } else emptyList<JSONArray>()))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var board = 0
    override val felt = 0x4A2A14; override val lookX = -0.12f
    override fun hot() = if (g.pos.turn == 0) 0xFF2A3A else 0x2E9BFF
    override fun setup() {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565); val cv = Canvas(b); val p = Paint()
        for (j in 0..7) for (c in 0..7) { val r = 7 - j; p.color = if ((r + c) % 2 == 0) 0xFF5A3418.toInt() else 0xFFF0D8A8.toInt(); cv.drawRect(c * 64f, j * 64f, c * 64f + 64f, j * 64f + 64f, p) }
        board = tex(b, true)
    }
    override fun frame(now: Long) {
        val s = 0.27f; table(0.92f)
        useFlat(false); flat(board, 0f, 0f, 8 * s, 8 * s)
        useFlat(); if (g.to >= 0 && g.phase != 0) { tint(0x2E9BFF, 0.5f); flat(glow, (g.from % 8 - 3.5f) * s, (3.5f - g.from / 8) * s, 0.5f, 0.5f); tint(0x2E9BFF, 0.8f); flat(glow, (g.to % 8 - 3.5f) * s, (3.5f - g.to / 8) * s, 0.6f, 0.6f) }
        useLit()
        val t = ((System.currentTimeMillis() - g.movedAt) / 320f).coerceIn(0f, 1f)
        for (i in 0..63) { val v = g.pos.b[i]; if (v == 0) continue
            var x = (i % 8 - 3.5f) * s; var z = (3.5f - i / 8) * s; var y = 0f
            if (i == g.to && t < 1f) { val fx = (g.from % 8 - 3.5f) * s; val fz = (3.5f - g.from / 8) * s; x = fx + (x - fx) * t; z = fz + (z - fz) * t; y = 0.22f * Math.sin(Math.PI * t).toFloat() }
            val col = if (v < 3) 0xE0202C else 0x2A2C36
            put(M.DISC, col, x, y, z, 0.82f * s, 0.34f, 0.82f * s, spec = 1f, rim = 0.5f)
            if (v % 2 == 0) { put(M.DISC, col, x, y + 0.075f, z, 0.82f * s, 0.34f, 0.82f * s, spec = 1f, rim = 0.5f); put(M.DISC, 0xFFD21F, x, y + 0.15f, z, 0.4f * s, 0.12f, 0.4f * s, spec = 1f, rim = 0.6f) }
        }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "CHECKERS", 0xFF2E9BFF.toInt()) {
    private val g = h; private val pc = intArrayOf(0xFFFF2A3A.toInt(), 0xFF2E9BFF.toInt())
    override val how = "Two phones, or one against the computer"
    init { seatCol[0] = pc[0]; seatCol[1] = pc[1] }
    override fun game(cv: Canvas, H: Float, now: Long) {
        text(cv, "A classic strategy game", 50f, top + 30f, 30f, soft); text(cv, "for family and friends", 50f, top + 68f, 30f, soft)
        for (i in g.seats.indices) { val hot = g.pos.turn == i && g.phase == 2
            plate(cv, i, 1500f, 190f + i * 190f, hot, "${12 - g.count(1 - i)}", if (hot) (if (g.pos.chain >= 0) "Keep jumping!" else "Your move") else if (i == 0) "Red" else "Black", w = 380f, color = pc[i]) }
        if (g.seats.size == 2) text(cv, "VS", 1690f, 334f, 46f, 0xFFC86EFF.toInt(), Paint.Align.CENTER)
        neon(cv, 1560f, 500f, 1880f, 600f, 24f, navy, soft, 3f); text(cv, "Pieces taken", 1720f, 530f, 24f, soft, Paint.Align.CENTER); text(cv, "Kings are stacked with a crown", 1720f, 568f, 19f, soft, Paint.Align.CENTER, 290f)
        if (g.movedAt + 400 > now) postInvalidateDelayed(50)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8212, 8213, 8214)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
