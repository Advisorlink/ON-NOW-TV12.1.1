package tv.onnow.trivia

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.RectF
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
    var asked = 0; var step = 0; var die = 1; var rolls = 0; var until = 0L
    var q: Q? = null; var options = listOf<String>(); var chosen = -1; var right = 0
    val need get() = intArrayOf(6, 4, 3)[opt]
    fun have(s: Int) = wedges.getOrNull(s)?.count { it } ?: 0

    override fun begin(now: Long) { pos = IntArray(seats.size); dir = IntArray(seats.size) { 1 }; wedges = Array(seats.size) { BooleanArray(6) }; turn = rng.nextInt(seats.size); asked = 0; step = 0; until = now + 1300; q = null; say("${seats[turn].name} goes first") }
    override fun score(seat: Int) = "${have(seat)}/$need"
    private fun land(d: Int) = ((pos[turn] + d * die) % 30 + 30) % 30
    fun roll(seat: Int, now: Long): Boolean { if (seat != turn || step != 0) return false; die = 1 + rng.nextInt(6); rolls++; step = 1; until = now + 1600; sound(0); return true }
    fun go(seat: Int, d: Int, now: Long): Boolean {
        if (seat != turn || step != 1 || (d != 1 && d != -1)) return false
        pos[turn] = land(d); dir[turn] = d; step = 4; until = now + die * 240L + 500; return true
    }
    private fun ask(now: Long) {
        val c = cat(pos[turn]); if (decks[c].isEmpty()) decks[c].addAll(bank.filter { it.cat == c }.shuffled(rng))
        val k = decks[c].removeAt(decks[c].size - 1); q = k; options = (k.wrong + k.right).shuffled(rng); right = options.indexOf(k.right); chosen = -1; asked++; step = 2; until = now + 25000; sound(4)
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
        o.put("step", step).put("turn", turn).put("die", die).put("rolls", rolls).put("cats", JSONArray(CATS)).put("cols", JSONArray(COL.map { String.format("#%06x", it) })).put("need", need).put("asked", asked)
            .put("mine", JSONArray((wedges.getOrNull(if (seat >= 0) seat else turn) ?: BooleanArray(6)).map { if (it) 1 else 0 }))
        if (step == 1) o.put("ways", JSONArray(intArrayOf(-1, 1).map { val l = land(it); JSONObject().put("d", it).put("cat", cat(l)).put("hq", l % 5 == 0) }))
        q?.let { o.put("q", it.text).put("cat", it.cat).put("options", JSONArray(options)).put("hq", pos[turn] % 5 == 0).put("left", maxOf(0, until - now)); if (step == 3) o.put("right", right).put("chosen", chosen) }
    }
}

/** A small white picture for each category. */
fun icon(cv: Canvas, k: Int, cx: Float, cy: Float, s: Float, p: Paint) {
    p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.2f; p.color = Color.WHITE; val r = RectF()
    when (k) {
        0 -> { cv.drawCircle(cx, cy, s, p); r.set(cx - s * 0.45f, cy - s, cx + s * 0.45f, cy + s); cv.drawOval(r, p); cv.drawLine(cx - s, cy, cx + s, cy, p) }
        1 -> { r.set(cx - s, cy - s * 0.25f, cx + s, cy + s * 0.9f); cv.drawRoundRect(r, s * 0.15f, s * 0.15f, p); p.strokeWidth = s * 0.4f; cv.drawLine(cx - s, cy - s * 0.55f, cx + s, cy - s * 0.95f, p) }
        2 -> { r.set(cx - s, cy - s * 0.7f, cx, cy + s * 0.7f); cv.drawRect(r, p); r.set(cx, cy - s * 0.7f, cx + s, cy + s * 0.7f); cv.drawRect(r, p); cv.drawLine(cx - s * 0.7f, cy - s * 0.2f, cx - s * 0.3f, cy - s * 0.2f, p); cv.drawLine(cx + s * 0.3f, cy - s * 0.2f, cx + s * 0.7f, cy - s * 0.2f, p) }
        3 -> { cv.drawCircle(cx, cy, s, p); p.style = Paint.Style.FILL; for (j in 0..2) cv.drawCircle(cx + s * 0.5f * Math.cos(j * 2.1 - 2.4).toFloat(), cy + s * 0.5f * Math.sin(j * 2.1 - 2.4).toFloat(), s * 0.2f, p) }
        4 -> { val f = Path(); f.moveTo(cx - s * 0.3f, cy - s); f.lineTo(cx - s * 0.3f, cy - s * 0.2f); f.lineTo(cx - s, cy + s); f.lineTo(cx + s, cy + s); f.lineTo(cx + s * 0.3f, cy - s * 0.2f); f.lineTo(cx + s * 0.3f, cy - s); cv.drawPath(f, p); cv.drawLine(cx - s * 0.6f, cy + s * 0.4f, cx + s * 0.6f, cy + s * 0.4f, p) }
        else -> { cv.drawCircle(cx, cy, s, p); cv.drawCircle(cx, cy, s * 0.35f, p); for (j in 0..4) { val a = j * 1.2566 - 1.57; cv.drawLine(cx + s * 0.35f * Math.cos(a).toFloat(), cy + s * 0.35f * Math.sin(a).toFloat(), cx + s * Math.cos(a).toFloat(), cy + s * Math.sin(a).toFloat(), p) } }
    }
    p.style = Paint.Style.FILL
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private val f = FloatArray(6); private val live = BooleanArray(6); private var rolls = 0; private var rollAt = 0L; private var board = 0
    private val pawn = intArrayOf(0x2E9BFF, 0xFF3EA5, 0xFFC21F, 0x3CD26E, 0xC86EFF, 0xFF8C28)
    override val tilt = 38.0; override val dist = 4.65f; override val lookX = -1.1f; override val lookZ = 0.14f
    override fun hot() = if (g.phase == 2 && g.pos.isNotEmpty()) Hub.COL[Hub.cat(g.pos[g.turn])] else 0x2A8CF0
    override fun setup() {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val c = 512f; val r = RectF()
        p.color = 0xFF0C1240.toInt(); cv.drawCircle(c, c, 508f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = 0xFF3A6CFF.toInt(); cv.drawCircle(c, c, 504f, p)
        p.strokeWidth = 3f; p.color = 0x554A7CFF; for (k in 1..3) cv.drawCircle(c, c, 150f + k * 60f, p)
        r.set(c - 418f, c - 418f, c + 418f, c + 418f)
        for (i in 0 until 30) { p.style = Paint.Style.STROKE; p.strokeWidth = 86f; p.color = Hub.COL[Hub.cat(i)] or 0xFF000000.toInt(); cv.drawArc(r, 90f + 12f * i - 5.4f, 10.8f, false, p) }
        p.style = Paint.Style.FILL
        for (k in 0..5) { cv.save(); cv.rotate(90f + 60f * k + 30f - 90f, c, c)
            for (j in 0..2) { r.set(c - 30f, c + 166f + j * 64f, c + 30f, c + 222f + j * 64f); p.color = Hub.COL[(k + j + 2) % 6] or 0xFF000000.toInt(); cv.drawRoundRect(r, 8f, 8f, p) }; cv.restore()
            cv.save(); cv.rotate(60f * k, c, c); val w = Path(); w.moveTo(c - 104f, c + 500f); w.lineTo(c + 104f, c + 500f); w.lineTo(c, c + 282f); w.close()
            p.color = Hub.COL[k] or 0xFF000000.toInt(); cv.drawPath(w, p); p.style = Paint.Style.STROKE; p.strokeWidth = 7f; p.color = Color.WHITE; cv.drawPath(w, p); p.style = Paint.Style.FILL; icon(cv, k, c, c + 440f, 34f, p); cv.restore() }
        board = tex(b, true)
    }
    override fun frame(now: Long) {
        val R = 1.02f
        if (g.rolls != rolls) { rolls = g.rolls; rollAt = now }
        useFlat(); flat(board, 0f, 0f, 2.5f, 2.5f)
        useLit(); put(M.ROD, 0xC8CCE0, 0f, 0f, 0f, 0.8f, 0.03f, 0.8f, spec = 1f, rim = 0.6f)
        for (k in 0..5) put(M.WEDGE, Hub.COL[k], 0f, 0.02f, 0f, 0.36f, 0.04f, 0.36f, k * 60f, spec = 1f, rim = 0.5f)
        val n = if (g.phase == 0) 0 else g.seats.size
        for (i in 0 until minOf(6, n)) {
            val want = g.pos[i].toFloat()
            if (!live[i]) { f[i] = want; live[i] = true } else { val d = ((want - f[i]) * g.dir[i] % 30 + 30) % 30; if (d < 0.05f || d > 29.95f) f[i] = want else f[i] = ((f[i] + g.dir[i] * minOf(d, dt / 230f)) % 30 + 30) % 30 }
            val same = (0 until n).filter { g.pos[it] == g.pos[i] }; val r = R + (same.indexOf(i) - (same.size - 1) / 2f) * 0.17f
            val a = PI / 2 + 2 * PI * f[i] / 30; val x = r * cos(a).toFloat(); val z = r * sin(a).toFloat()
            val hop = if (f[i] != want) 0.1f * kotlin.math.abs(sin((f[i] - f[i].toInt()) * PI)).toFloat() else if (i == g.turn && g.phase == 2 && g.step < 2) 0.025f + 0.025f * sin(now / 250.0).toFloat() else 0f
            if (i == g.turn && g.phase == 2) { useFlat(); tint(pawn[i], 0.8f); flat(glow, x, z, 0.5f, 0.5f, 0.004f); useLit() }
            put(M.PAWN, pawn[i], x, hop, z, 0.17f, 0.17f, 0.17f, spec = 1f, rim = 0.6f)
        }
        if (n > 0) die(g.die, 0f, 0f, ((now - rollAt) / 700f).coerceIn(0f, 1f), 20f, 0.16f, y = 0.07f)
        if (n == 0) java.util.Arrays.fill(live, false)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "TRIVIAL PURSUIT", 0xFF2A8CF0.toInt()) {
    private val g = h
    override val how = "2 to 6 players, computers optional"
    private fun c(k: Int) = Hub.COL[k] or 0xFF000000.toInt()
    override val logoArt = "trivia/logo.png"; override val logoBox = floatArrayOf(720f, 20f, 1480f, 266f); override val toastY = 874f; override val top = 300f
    override fun under(cv: Canvas, H: Float) {
        for (i in 0..1) { val x = 1724f + i * 106f; neon(cv, x - 40f, 97f, x + 40f, 177f, 40f, navy, 0xFF4A66C8.toInt(), 3f); p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE
            if (i == 0) { r.set(x - 16f, 127f, x - 4f, 147f); cv.drawRect(r, p); cv.drawLine(x - 4f, 127f, x + 6f, 117f, p); cv.drawLine(x - 4f, 147f, x + 6f, 157f, p); cv.drawLine(x + 6f, 117f, x + 6f, 157f, p); r.set(x + 4f, 125f, x + 20f, 149f); cv.drawArc(r, -60f, 120f, false, p) }
            else { cv.drawCircle(x, 137f, 13f, p); cv.drawCircle(x, 137f, 4f, p); for (k in 0 until 8) { val a = k * Math.PI / 4; cv.drawLine(x + 14f * Math.cos(a).toFloat(), 137f + 14f * Math.sin(a).toFloat(), x + 21f * Math.cos(a).toFloat(), 137f + 21f * Math.sin(a).toFloat(), p) } }
            p.style = Paint.Style.FILL }
    }
    private fun pie(cv: Canvas, x: Float, y: Float, rad: Float, has: (Int) -> Boolean) { r.set(x - rad, y - rad, x + rad, y + rad); for (k in 0..5) { p.color = if (has(k)) c(k) else 0x44FFFFFF; cv.drawArc(r, k * 60f + 2f, 56f, true, p) } }
    private fun cards(cv: Canvas, names: List<String>, hot: Int, live: Boolean) {
        val n = names.size; val w = minOf(364f, (1800f - (n - 1) * 24f) / n); val gap = if (n <= 4) 36f else 24f
        for (i in 0 until n) { val x = 60f + i * (w + gap); card(cv, i, x, 900f, w, 126f, hot == i, if (live) "     ${g.have(i)}" else "", names[i])
            if (live) pie(cv, x + 126f * 0.72f + 30f + (w - 126f * 0.72f - 44f) / 2 - 34f, 900f + 126f * 0.68f, 24f) { g.wedges[i][it] } }
    }
    private fun panel(cv: Canvas, cat: Int, head: String, right: String) {
        neon(cv, 47f, 250f, 850f, 850f, 30f, 0xF4080A24.toInt(), 0xFFB04DFF.toInt(), 5f)
        r.set(60f, 262f, 837f, 332f); p.shader = android.graphics.LinearGradient(60f, 0f, 837f, 0f, 0xFF5A2AD0.toInt(), 0xFF2A1A80.toInt(), android.graphics.Shader.TileMode.CLAMP); cv.drawRoundRect(r, 22f, 22f, p); p.shader = null
        if (cat >= 0) icon(cv, cat, 106f, 297f, 20f, p); text(cv, head, if (cat >= 0) 152f else 90f, 297f, 34f, Color.WHITE, max = 420f); text(cv, right, 815f, 297f, 26f, Color.WHITE, Paint.Align.RIGHT)
    }
    override fun lobby(cv: Canvas, H: Float) {
        val names = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer ${it + 1}" }; cards(cv, names, -1, false)
        panel(cv, -1, "Get ready to play", "${names.size} in the room")
        wrap(cv, if (names.size < hub.minPlayers) "Waiting for more players to join the room" else "Press OK on the remote to start the game", 90f, 400f, 44f, 720f, Color.WHITE, Paint.Align.LEFT)
        listOf("◀ ▶   Computer players: ${hub.cpu()}", "▲ ▼   ${hub.optName}: ${hub.opts[hub.opt]}").forEachIndexed { i, s -> val y = 603f + i * 82f; neon(cv, 80f, y, 810f, y + 66f, 33f, 0xFF10143C.toInt(), 0xFF5A76E8.toInt(), 3f); text(cv, s, 120f, y + 33f, 30f) }
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        cards(cv, g.seats.map { it.name }, if (g.phase == 2) g.turn else -1, true)
        val who = g.seats[g.turn].name; val q = g.q
        if (q == null) {
            panel(cv, -1, if (g.step == 0) "$who: roll the die" else if (g.step == 1) "$who rolled ${g.die}" else "$who moves ${g.die}", "First to ${g.need}")
            text(cv, if (g.step == 1) "Which way? Choose on your phone" else "Land on a big wedge space to win that colour", 90f, 380f, 28f, soft, max = 730f)
            for (k in 0..5) { val y = 450f + k * 64f; neon(cv, 80f, y, 810f, y + 54f, 27f, 0xFF10143C.toInt(), c(k), 3f); p.color = c(k); cv.drawCircle(116f, y + 27f, 17f, p); text(cv, Hub.CATS[k], 152f, y + 27f, 28f) }
            return
        }
        panel(cv, q.cat, Hub.CATS[q.cat], "Question ${g.asked}" + (if (g.pos[g.turn] % 5 == 0) " · Wedge" else ""))
        wrap(cv, q.text, 90f, 376f, if (q.text.length > 70) 34f else 40f, 720f, Color.WHITE, Paint.Align.LEFT)
        g.options.forEachIndexed { i, s -> val y = 521f + i * 80f
            val right = g.step == 3 && i == g.right; val wrong = g.step == 3 && i == g.chosen && !right
            neon(cv, 80f, y, 810f, y + 64f, 32f, if (right) 0xFF0F5A2A.toInt() else if (wrong) 0xFF6A1018.toInt() else 0xFF10143C.toInt(), if (right) 0xFF3CD26E.toInt() else if (wrong) 0xFFFF4A55.toInt() else 0xFF5A76E8.toInt(), if (right) 5f else 3f)
            p.color = 0xFF0A0E30.toInt(); cv.drawCircle(116f, y + 32f, 24f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = Color.WHITE; cv.drawCircle(116f, y + 32f, 24f, p); p.style = Paint.Style.FILL
            text(cv, "${"ABCD"[i]}", 116f, y + 32f, 28f, Color.WHITE, Paint.Align.CENTER); text(cv, s, 164f, y + 32f, 32f, max = 620f) }
        if (g.step == 2) { val left = maxOf(0L, g.until - now) / 25000f; r.set(80f, 348f, 80f + 730f * left, 356f); p.color = if (left < 0.25f) 0xFFFF6B6B.toInt() else gold; cv.drawRoundRect(r, 4f, 4f, p); postInvalidateDelayed(100) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8192, 8193, 8194)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
