package tv.onnow.draughts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
    override val maxBots = 1; override val maxPlayers = 2; override val opts = arrayOf("Single game", "Best of 3", "Best of 5"); override val optName = "Match"
    var pos = Pos.start(); var from = -1; var to = -1; var movedAt = 0L; private var botAt = 0L; private var quiet = 0
    val won = IntArray(2); var round = 1; private var nextAt = 0L
    /** The square the phone's arrows are on, and the piece that has been picked up (or -1). */
    var cur = -1; var picked = -1
    val need get() = opt + 1
    override fun begin(now: Long) { won.fill(0); round = 1; deal(now, 0) }
    private fun deal(now: Long, first: Int) { pos = Pos.start(); pos.turn = first; from = -1; to = -1; quiet = 0; botAt = now + 1300; nextAt = 0; aim() }
    fun count(seat: Int) = pos.b.count { it != 0 && (it - 1) / 2 == seat }
    override fun score(seat: Int) = "${won[seat]}"
    /** Where the arrows can go: the pieces that can move, or the landing squares of the piece picked up. */
    fun spots(): List<Int> = pos.moves().let { ms -> if (picked >= 0) ms.filter { it[0] == picked }.map { it[1] } else ms.map { it[0] }.distinct() }
    private fun aim() { picked = pos.chain; cur = spots().firstOrNull() ?: -1 }
    fun steer(seat: Int, dx: Int, dy: Int): Boolean {
        if (seat != pos.turn || nextAt > 0 || (dx == 0) == (dy == 0)) return false
        val s = spots(); if (s.isEmpty()) return false; if (cur !in s) { cur = s[0]; return true }
        val cx = cur % 8; val cy = cur / 8; fun along(i: Int) = (i % 8 - cx) * dx + (i / 8 - cy) * dy
        cur = s.filter { along(it) > 0 }.minByOrNull { along(it) + 2 * Math.abs((it % 8 - cx) * dy - (it / 8 - cy) * dx) } ?: s.minByOrNull { along(it) }!!; sound(1); return true
    }
    fun select(seat: Int, now: Long): Boolean {
        if (seat != pos.turn || nextAt > 0 || cur !in spots()) return false
        if (picked < 0) { picked = cur; cur = spots().first(); sound(1); return true }
        return move(seat, picked, cur, now)
    }
    fun undo(seat: Int): Boolean { if (seat != pos.turn || picked < 0 || pos.chain >= 0) return false; cur = picked; picked = -1; return true }
    private fun win(w: Int, now: Long) {
        if (w >= 0) won[w]++
        if (need == 1 || (w >= 0 && won[w] >= need)) over(w, if (w < 0) "It's a draw!" else if (need == 1) "${seats[w].name} wins!" else "${seats[w].name} wins the match ${won[w]}-${won[1 - w]}!")
        else { say(if (w < 0) "Round $round is a draw" else "${seats[w].name} wins round $round!"); sound(3); nextAt = now + 4000 }
    }
    fun move(seat: Int, f: Int, t: Int, now: Long): Boolean {
        if (seat != pos.turn || nextAt > 0) return false
        val m = pos.moves().firstOrNull { it[0] == f && it[1] == t } ?: return false
        pos.play(m); from = f; to = t; movedAt = now; sound(if (m[2] >= 0) 2 else 1); quiet = if (m[2] >= 0) 0 else quiet + 1; botAt = now + 1000; aim()
        if (pos.moves().isEmpty()) win(1 - pos.turn, now) else if (quiet >= 80) win(-1, now)
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "resign" -> { over(1 - seat, "${seats[seat].name} resigned. ${seats[1 - seat].name} wins!"); true }
        "dir" -> steer(seat, m.optInt("x", 0).coerceIn(-1, 1), m.optInt("y", 0).coerceIn(-1, 1)); "sel" -> select(seat, now); "undo" -> undo(seat)
        else -> false
    }
    override fun tick(now: Long): Boolean {
        if (nextAt > 0) { if (now < nextAt) return false; round++; deal(now, (round - 1) % 2); return true }
        if (!auto(seats[pos.turn], now) || now < botAt) return false; val m = pos.best() ?: return false; return move(pos.turn, m[0], m[1], now)
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("turn", pos.turn).put("picked", picked >= 0).put("chain", pos.chain >= 0).put("round", round).put("need", need).put("won", JSONArray(won)).put("left", JSONArray(intArrayOf(count(0), count(1)))).put("wait", nextAt > 0)
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var board = 0; private var tile = 0
    override val tilt = 41.0; override val lookX = -0.33f; override val lookZ = 0.16f; override val dist = 4.5f; override val lookY = 0.08f
    override fun hot() = if (g.pos.turn == 0) 0x2E9BFF else 0xFF2A3A
    override fun setup() {
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.RGB_565); val cv = Canvas(b); val p = Paint()
        for (j in 0..7) for (c in 0..7) { val r = 7 - j; val dark = (r + c) % 2 == 0; p.color = if (dark) 0xFF6B3A1E.toInt() else 0xFFEBC993.toInt(); cv.drawRect(c * 64f, j * 64f, c * 64f + 64f, j * 64f + 64f, p)
            p.color = if (dark) 0x18000000 else 0x14804000; for (k in 0..3) cv.drawRect(c * 64f, j * 64f + 6f + k * 15f + (c * 7 + j * 3) % 5, c * 64f + 64f, j * 64f + 8f + k * 15f + (c * 7 + j * 3) % 5, p) }
        board = tex(b, true)
        val t = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888); val tc = Canvas(t); p.color = 0xAA4FB4FF.toInt(); tc.drawRect(0f, 0f, 64f, 64f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = 0xFFD8F0FF.toInt(); tc.drawRect(2f, 2f, 62f, 62f, p)
        tile = tex(t, false)
    }
    override fun frame(now: Long) {
        val s = 0.3f
        fun x(i: Int) = (i % 8 - 3.5f) * s
        fun z(i: Int) = (3.5f - i / 8) * s
        useLit(); put(M.SLAB, 0x7A4420, 0f, -0.09f, 0f, 8.7f * s, 0.09f, 8.7f * s, spec = 0.8f, rim = 0.6f)
        put(M.SLAB, 0xE0A93A, 0f, -0.089f, 0f, 8.22f * s, 0.09f, 8.22f * s, spec = 1f, rim = 0.7f)
        useFlat(false); flat(board, 0f, 0f, 8 * s, 8 * s)
        useFlat(); val live = g.phase == 2; val pulse = 0.75f + 0.25f * Math.sin(now / 220.0).toFloat()
        if (live && !g.auto(g.seats[g.pos.turn], System.currentTimeMillis())) {
            for (i in g.spots()) if (i != g.cur) { tint(0xFFFFFF, 0.45f); flat(tile, x(i), z(i), s, s) }
            if (g.picked >= 0) { tint(0xFFFFFF, 0.8f); flat(tile, x(g.picked), z(g.picked), s, s) }
            if (g.cur >= 0) { tint(0xFFFFFF, pulse); flat(tile, x(g.cur), z(g.cur), s, s); tint(0x2E9BFF, pulse); flat(glow, x(g.cur), z(g.cur), s * 2.2f, s * 2.2f) }
        } else if (g.to >= 0 && g.phase != 0) { tint(0xFFFFFF, 0.4f); flat(tile, x(g.from), z(g.from), s, s); tint(0xFFFFFF, 0.7f); flat(tile, x(g.to), z(g.to), s, s) }
        useLit()
        val t = ((System.currentTimeMillis() - g.movedAt) / 320f).coerceIn(0f, 1f)
        for (i in 0..63) { val v = g.pos.b[i]; if (v == 0) continue
            var px = x(i); var pz = z(i); var y = 0f
            if (i == g.to && t < 1f) { px = x(g.from) + (px - x(g.from)) * t; pz = z(g.from) + (pz - z(g.from)) * t; y = 0.22f * Math.sin(Math.PI * t).toFloat() }
            else if (live && (i == g.picked || (g.picked < 0 && i == g.cur))) y = 0.03f + 0.03f * Math.sin(now / 220.0).toFloat()
            val col = if (v < 3) 0x30323E else 0xE0202C
            put(M.DISC, col, px, y, pz, 0.82f * s, 0.36f, 0.82f * s, spec = 1f, rim = 0.6f); put(M.DISC, if (v < 3) 0x1C1E28 else 0xB01020, px, y + 0.05f, pz, 0.56f * s, 0.2f, 0.56f * s, spec = 1f, rim = 0.6f)
            if (v % 2 == 0) { put(M.DISC, col, px, y + 0.08f, pz, 0.82f * s, 0.36f, 0.82f * s, spec = 1f, rim = 0.6f); put(M.DISC, 0xFFD21F, px, y + 0.16f, pz, 0.4f * s, 0.12f, 0.4f * s, spec = 1f, rim = 0.6f) }
        }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "DRAUGHTS", 0xFF2E9BFF.toInt()) {
    private val g = h; private val pc = intArrayOf(0xFF2E9BFF.toInt(), 0xFFFF2A3A.toInt()); private val chips = art("draughts/chips.png")
    override val how = "Two phones, or one against the computer"
    override val logoArt = "draughts/logo.png"; override val logoBox = floatArrayOf(50f, 232f, 610f, 452f)
    override fun under(cv: Canvas, H: Float) { nav(cv); pic(cv, chips, 330f, 880f, 560f, 1070f) }
    private fun item(cv: Canvas, y: Float, label: String, main: Boolean = false) {
        if (main) button(cv, 80f, y, 500f, y + 84f, label, 0xFF1C5FE8.toInt()) else { neon(cv, 80f, y, 500f, y + 72f, 24f, navy, 0xFF8A96D8.toInt(), 3f); text(cv, label, 290f, y + 36f, 30f, Color.WHITE, Paint.Align.CENTER, 380f) }
    }
    private fun side(cv: Canvas, names: List<String>, hot: Int) {
        text(cv, "A classic strategy game", 84f, 478f, 32f, soft); text(cv, "for family and friends", 84f, 518f, 32f, soft)
        for (i in names.indices) card(cv, i, 1570f, 290f + i * 270f, 320f, 150f, hot == i, if (hub.phase == 0) "" else "${g.won[i]}", names[i], pc[i], hub.phase != 0 && g.won[i] > g.won[1 - i])
        if (names.size == 2) text(cv, "VS", 1730f, 500f, 60f, 0xFFC86EFF.toInt(), Paint.Align.CENTER)
        neon(cv, 1600f, 800f, 1880f, 940f, 26f, navy, 0xFF8A96D8.toInt(), 3f)
        text(cv, if (g.need == 1 && hub.phase != 0 || hub.phase == 0 && hub.opt == 0) "Single game" else "Best of ${if (hub.phase == 0) hub.opt * 2 + 1 else g.need * 2 - 1}", 1740f, 842f, 30f, Color.WHITE, Paint.Align.CENTER); text(cv, "Round ${g.round}", 1740f, 896f, 30f, Color.WHITE, Paint.Align.CENTER)
    }
    override fun lobby(cv: Canvas, H: Float) {
        val people = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer" }; side(cv, people.take(2), -1)
        item(cv, 560f, if (people.size >= 2) "▶  Play Now" else "Waiting for players…", people.size >= 2); item(cv, 664f, "Join with Phone"); item(cv, 752f, if (hub.cpu() > 0) "◀  Vs Computer  ▶" else "◀  Local Multiplayer  ▶")
        text(cv, "ⓘ  ▲ ▼  ${hub.opts[hub.opt]}", 110f, 866f, 28f, Color.WHITE)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        side(cv, g.seats.map { it.name }, if (g.phase == 2) g.pos.turn else -1); val who = g.seats[g.pos.turn].name
        item(cv, 560f, if (g.pos.chain >= 0) "$who: keep jumping!" else "$who to move", true); item(cv, 664f, "Black pieces: ${g.count(0)}"); item(cv, 752f, "Red pieces: ${g.count(1)}")
        text(cv, "ⓘ  Jumps must be taken", 110f, 866f, 28f, Color.WHITE)
        if (g.movedAt + 400 > now) postInvalidateDelayed(50)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8212, 8213, 8214)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
