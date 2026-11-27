package tv.onnow.trivia

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class Q(val cat: Int, val text: String, val right: String, val wrong: List<String>)

/** A ring of 30 spaces in six colours. Roll, pick a direction, answer the question for the colour you land on. A right answer on a headquarters space (every fifth) wins that wedge and any right answer rolls again. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "trivia", asset) {
    companion object {
        val CATS = arrayOf("Geography", "Entertainment", "History", "Arts & Literature", "Science & Nature", "Sports & Leisure")
        val COL = intArrayOf(0x2A8CF0, 0xFF4FA8, 0xFFD21F, 0x9A5CFF, 0x2FC85A, 0xFF8A1E)
        fun cat(i: Int) = if (i % 5 == 0) i / 5 else (i / 5 + 1 + i % 5) % 6
        fun parse(text: String) = text.lines().mapNotNull { l -> val f = l.split("|"); if (f.size == 6) Q(f[0].toInt(), f[1], f[2], f.subList(3, 6)) else null }
    }
    override val maxBots = 3; override val maxPlayers = 6; override val opts = arrayOf("All 6 wedges", "4 wedges", "3 wedges"); override val optName = "To win"
    private val bank = parse(asset("trivia/questions.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
    private val decks = Array(6) { ArrayList<Q>() }
    var pos = IntArray(0); var dir = IntArray(0); var wedges = arrayOf<BooleanArray>(); var turn = 0
    /** 0 roll, 1 pick a direction, 4 moving, 2 question, 3 answer shown. */
    var step = 0; var die = 1; var rolls = 0; var until = 0L
    var q: Q? = null; var options = listOf<String>(); var chosen = -1; var right = 0
    val need get() = intArrayOf(6, 4, 3)[opt]
    fun have(s: Int) = wedges.getOrNull(s)?.count { it } ?: 0

    override fun begin(now: Long) { pos = IntArray(seats.size); dir = IntArray(seats.size) { 1 }; wedges = Array(seats.size) { BooleanArray(6) }; turn = rng.nextInt(seats.size); step = 0; until = now + 1300; q = null; say("${seats[turn].name} goes first") }
    override fun score(seat: Int) = "${have(seat)}/$need"
    private fun land(d: Int) = ((pos[turn] + d * die) % 30 + 30) % 30
    fun roll(seat: Int, now: Long): Boolean { if (seat != turn || step != 0) return false; die = 1 + rng.nextInt(6); rolls++; step = 1; until = now + 1600; sound(0); return true }
    fun go(seat: Int, d: Int, now: Long): Boolean {
        if (seat != turn || step != 1 || (d != 1 && d != -1)) return false
        pos[turn] = land(d); dir[turn] = d; step = 4; until = now + die * 240L + 500; return true
    }
    private fun ask(now: Long) {
        val c = cat(pos[turn]); if (decks[c].isEmpty()) decks[c].addAll(bank.filter { it.cat == c }.shuffled(rng))
        val k = decks[c].removeAt(decks[c].size - 1); q = k; options = (k.wrong + k.right).shuffled(rng); right = options.indexOf(k.right); chosen = -1; step = 2; until = now + 25000; sound(4)
    }
    fun answer(seat: Int, i: Int, now: Long): Boolean { if (seat != turn || step != 2 || i !in -1..3) return false; chosen = i; step = 3; until = now + 3200; sound(if (i == right) 4 else 2); return true }
    private fun settle(now: Long) {
        val c = cat(pos[turn]); val p = seats[turn]
        if (chosen == right) {
            if (pos[turn] % 5 == 0 && !wedges[turn][c]) { wedges[turn][c] = true; say("${p.name} wins the ${CATS[c]} wedge!") } else say("Correct! ${p.name} rolls again")
            if (have(turn) >= need) { over(turn, "${p.name} wins!"); return }
        } else { turn = (turn + 1) % seats.size; say("${seats[turn].name}'s turn") }
        step = 0; q = null; until = now + 1400
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = when (t) { "roll" -> roll(seat, now); "go" -> go(seat, m.optInt("d", 0), now); "ans" -> answer(seat, m.optInt("i", -1).coerceIn(0, 3), now); else -> false }
    override fun tick(now: Long): Boolean {
        val bot = auto(seats[turn], now)
        if (step == 2 && bot && now >= until - 21500) return answer(turn, if (rng.nextInt(100) < 60) right else (right + 1 + rng.nextInt(3)) % 4, now)
        if (now < until) return false
        return when (step) {
            4 -> { ask(now); true }
            3 -> { settle(now); true }
            2 -> answer(turn, -1, now)
            0 -> bot && roll(turn, now)
            1 -> bot && go(turn, intArrayOf(1, -1).firstOrNull { val l = land(it); l % 5 == 0 && !wedges[turn][cat(l)] } ?: if (rng.nextBoolean()) 1 else -1, now)
            else -> false
        }
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("turn", turn).put("die", die).put("rolls", rolls).put("cats", JSONArray(CATS)).put("cols", JSONArray(COL.map { String.format("#%06x", it) })).put("need", need)
            .put("mine", JSONArray((wedges.getOrNull(if (seat >= 0) seat else turn) ?: BooleanArray(6)).map { if (it) 1 else 0 }))
        if (step == 1) o.put("ways", JSONArray(intArrayOf(-1, 1).map { val l = land(it); JSONObject().put("d", it).put("cat", cat(l)).put("hq", l % 5 == 0) }))
        q?.let { o.put("q", it.text).put("cat", it.cat).put("options", JSONArray(options)).put("hq", pos[turn] % 5 == 0).put("left", maxOf(0, until - now)); if (step == 3) o.put("right", right).put("chosen", chosen) }
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private val f = FloatArray(6); private val live = BooleanArray(6); private var rolls = 0; private var rollAt = 0L
    override val felt = 0x10143C; override val lookX = -0.5f; override val lookZ = 0.16f
    override fun hot() = if (g.phase == 2 && g.pos.isNotEmpty()) Hub.COL[Hub.cat(g.pos[g.turn])] else 0x2A8CF0
    override fun setup() {}
    override fun frame(now: Long) {
        table(1.08f); val R = 1.02f
        if (g.rolls != rolls) { rolls = g.rolls; rollAt = now }
        for (i in 0 until 30) { val a = PI / 2 + 2 * PI * i / 30; val hq = i % 5 == 0
            put(M.SLAB, Hub.COL[Hub.cat(i)], R * cos(a).toFloat(), 0f, R * sin(a).toFloat(), if (hq) 0.2f else 0.185f, if (hq) 0.07f else 0.03f, if (hq) 0.4f else 0.27f, 90f - Math.toDegrees(a).toFloat(), spec = 0.9f, rim = 0.5f) }
        for (k in 0..5) put(M.WEDGE, Hub.COL[k], 0f, 0f, 0f, 0.4f, 0.05f, 0.4f, k * 60f, spec = 0.9f, rim = 0.4f)
        put(M.ROD, 0xC8CCE0, 0f, 0f, 0f, 0.86f, 0.03f, 0.86f, spec = 1f, rim = 0.6f)
        for (k in 0..5) { val a = PI / 2 + 2 * PI * k / 6; for (j in 0..3) { val rr = 0.5f + j * 0.105f
            put(M.SLAB, Hub.COL[(k + j + 2) % 6], rr * cos(a).toFloat(), 0f, rr * sin(a).toFloat(), 0.13f, 0.03f, 0.095f, 90f - Math.toDegrees(a).toFloat(), spec = 0.9f, rim = 0.5f) } }
        val n = if (g.phase == 0) 0 else g.seats.size
        for (i in 0 until minOf(6, n)) {
            val want = g.pos[i].toFloat()
            if (!live[i]) { f[i] = want; live[i] = true } else { val d = ((want - f[i]) * g.dir[i] % 30 + 30) % 30; if (d < 0.05f || d > 29.95f) f[i] = want else f[i] = ((f[i] + g.dir[i] * minOf(d, dt / 230f)) % 30 + 30) % 30 }
            val same = (0 until n).filter { g.pos[it] == g.pos[i] }; val r = R + (same.indexOf(i) - (same.size - 1) / 2f) * 0.2f
            val a = PI / 2 + 2 * PI * f[i] / 30; val x = r * cos(a).toFloat(); val z = r * sin(a).toFloat(); val hop = if (f[i] != want) 0.08f * kotlin.math.abs(sin((f[i] - f[i].toInt()) * PI)).toFloat() else 0f
            val y = (if (g.pos[i] % 5 == 0 && f[i] == want) 0.07f else 0.03f) + hop
            put(M.ROD, 0xF2F2F6, x, y, z, 0.19f, 0.05f, 0.19f, spec = 1f, rim = 0.5f)
            put(M.ROD, intArrayOf(0xFF4A55, 0xFFD21F, 0x3C96FF, 0x3CD26E, 0xC86EFF, 0xFF8C28)[i], x, y + 0.05f, z, 0.1f, 0.05f, 0.1f, spec = 1f, rim = 0.5f)
            for (k in 0..5) if (g.wedges[i][k]) put(M.WEDGE, Hub.COL[k], x, y + 0.05f, z, 0.092f, 0.03f, 0.092f, k * 60f, spec = 1f, rim = 0.5f)
        }
        if (n > 0) die(g.die, 0f, 0f, ((now - rollAt) / 700f).coerceIn(0f, 1f), 20f, 0.2f, y = 0.05f)
        if (n == 0) java.util.Arrays.fill(live, false)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "TRIVIAL PURSUIT", 0xFF2A8CF0.toInt()) {
    private val g = h
    override val how = "2 to 6 players, computers optional"
    private fun c(k: Int) = Hub.COL[k] or 0xFF000000.toInt()
    override val titleX = 1080f
    override fun game(cv: Canvas, H: Float, now: Long) {
        val n = g.seats.size; val w = minOf(380f, (1840f - (n - 1) * 20f) / n); val x0 = 960f - (n * w + (n - 1) * 20f) / 2
        for (i in 0 until n) { val x = x0 + i * (w + 20f); plate(cv, i, x, H - 126f, g.turn == i && g.phase == 2, g.score(i), w = w)
            for (k in 0..5) { p.color = if (g.wedges[i][k]) c(k) else 0x33FFFFFF; cv.drawCircle(x + 112f + k * 24f, H - 54f, 9f, p) } }
        if (g.phase != 2) return
        val who = g.seats[g.turn].name; val q = g.q; val l = 40f; val rt = 660f
        if (q == null) {
            neon(cv, l, top, rt, top + 330f, 30f, navy, blue)
            text(cv, if (g.step == 0) "$who: roll the die" else if (g.step == 1) "$who rolled ${g.die}" else "$who moves ${g.die}", (l + rt) / 2, top + 50f, 36f, Color.WHITE, Paint.Align.CENTER, 560f)
            text(cv, if (g.step == 1) "Which way? Choose on your phone" else "Land on a tall space to play for its wedge", (l + rt) / 2, top + 100f, 24f, soft, Paint.Align.CENTER, 560f)
            for (k in 0..5) { val y = top + 150f + (k / 2) * 54f; val x = l + 40f + (k % 2) * 300f; p.color = c(k); cv.drawCircle(x, y, 14f, p); text(cv, Hub.CATS[k], x + 28f, y, 24f, Color.WHITE, max = 250f) }
            return
        }
        neon(cv, l, top, rt, top + 560f, 30f, 0xF4080A24.toInt(), c(q.cat), 5f)
        strip(cv, l + 14f, top + 14f, rt - 14f, Hub.CATS[q.cat] + (if (g.pos[g.turn] % 5 == 0) "  ·  for the wedge" else ""), c(q.cat), 50f)
        text(cv, "$who to answer", rt - 30f, top + 90f, 22f, soft, Paint.Align.RIGHT)
        wrap(cv, q.text, l + 30f, top + 136f, 32f, 560f, Color.WHITE, Paint.Align.LEFT)
        g.options.forEachIndexed { i, s -> val y = top + 268f + i * 68f
            val right = g.step == 3 && i == g.right; val wrong = g.step == 3 && i == g.chosen && !right
            neon(cv, l + 24f, y, rt - 24f, y + 56f, 28f, if (right) 0xFF0F5A2A.toInt() else if (wrong) 0xFF6A1018.toInt() else 0xFF10143C.toInt(), if (right) 0xFF3CD26E.toInt() else if (wrong) 0xFFFF4A55.toInt() else 0xFF5A76E8.toInt(), 3f)
            p.color = 0xFF0A0E30.toInt(); cv.drawCircle(l + 56f, y + 28f, 21f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.WHITE; cv.drawCircle(l + 56f, y + 28f, 21f, p); p.style = Paint.Style.FILL
            text(cv, "${"ABCD"[i]}", l + 56f, y + 28f, 24f, Color.WHITE, Paint.Align.CENTER); text(cv, s, l + 96f, y + 28f, 27f, max = 470f) }
        if (g.step == 2) { val left = maxOf(0L, g.until - now) / 25000f; r.set(l + 24f, top + 542f, l + 24f + 572f * left, top + 552f); p.color = if (left < 0.25f) 0xFFFF6B6B.toInt() else gold; cv.drawRoundRect(r, 5f, 5f, p); postInvalidateDelayed(100) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8192, 8193, 8194)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
