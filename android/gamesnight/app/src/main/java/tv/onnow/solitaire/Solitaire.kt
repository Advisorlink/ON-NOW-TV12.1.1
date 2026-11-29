package tv.onnow.solitaire

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** One deal. A card is suit * 13 + rank (rank 0 is the ace; suits 0 spades, 1 hearts, 2 diamonds, 3 clubs), plus 64 while it is face down.
 *  kind 0 Klondike: pile 0 stock, 1 waste, 2-5 foundations, 6-12 columns. kind 1 Spider: 0 stock, 1-10 columns. kind 2 FreeCell: 0-3 cells, 4-7 foundations, 8-15 columns. */
class Deal(val kind: Int, val draw: Int, val suits: Int, rng: java.util.Random) {
    val piles = ArrayList<ArrayList<Int>>(); var done = 0; var moves = 0
    private val past = ArrayList<Pair<List<List<Int>>, Int>>()
    val cols get() = when (kind) { 0 -> 6..12; 1 -> 1..10; else -> 8..15 }
    val homes get() = when (kind) { 0 -> 2..5; 1 -> IntRange.EMPTY; else -> 4..7 }
    val cells get() = if (kind == 2) 0..3 else IntRange.EMPTY
    init {
        val pack = ArrayList<Int>()
        if (kind == 1) repeat(8) { k -> for (r in 0..12) pack += (if (suits == 1) 0 else k % 2) * 13 + r } else for (c in 0..51) pack += c
        pack.shuffle(rng); repeat(if (kind == 0) 13 else if (kind == 1) 11 else 16) { piles += ArrayList<Int>() }
        when (kind) {
            0 -> { for (i in 0..6) for (k in 0..i) piles[6 + i] += pack.removeAt(pack.size - 1) + (if (k == i) 0 else 64); piles[0] += pack.map { it + 64 } }
            1 -> { for (i in 0..9) { val n = if (i < 4) 6 else 5; for (k in 0 until n) piles[1 + i] += pack.removeAt(pack.size - 1) + (if (k == n - 1) 0 else 64) }; piles[0] += pack.map { it + 64 } }
            else -> pack.forEachIndexed { i, c -> piles[8 + i % 8] += c }
        }
    }
    private fun red(c: Int) = c / 13 in 1..2
    /** True when the cards from index i to the top of a column can be lifted together. */
    private fun run(p: List<Int>, i: Int): Boolean {
        if (i !in p.indices || p[i] >= 64) return false
        for (k in i + 1 until p.size) { val a = p[k - 1]; val b = p[k]; if (a % 13 != b % 13 + 1 || (if (kind == 1) a / 13 != b / 13 else red(a) == red(b))) return false }
        return true
    }
    fun can(from: Int, n: Int, to: Int): Boolean {
        if (from == to || from !in piles.indices || to !in piles.indices || n < 1) return false
        val src = piles[from]; val dst = piles[to]; if (n > src.size) return false; val c = src[src.size - n]
        if (from in cols) { if (!run(src, src.size - n)) return false } else if (n != 1 || c >= 64 || (kind != 2 && from == 0) || (kind == 2 && from in homes)) return false
        if (kind == 2 && n > 1) { val free = cells.count { piles[it].isEmpty() }; val empty = cols.count { piles[it].isEmpty() && it != to }; if (n > (free + 1) shl empty) return false }
        return when (to) {
            in homes -> n == 1 && c % 13 == dst.size && (dst.isEmpty() || dst.last() / 13 == c / 13)
            in cells -> n == 1 && dst.isEmpty()
            in cols -> if (dst.isEmpty()) kind != 0 || c % 13 == 12 else dst.last().let { t -> t < 64 && t % 13 == c % 13 + 1 && (kind == 1 || red(t) != red(c)) }
            else -> false
        }
    }
    private fun keep() { past += piles.map { it.toList() } to done; if (past.size > 400) past.removeAt(0) }
    private fun tidy() {
        for (i in cols) { val p = piles[i]; if (p.isNotEmpty() && p.last() >= 64) p[p.size - 1] -= 64
            if (kind == 1 && p.size >= 13 && p.last() % 13 == 0 && run(p, p.size - 13)) { repeat(13) { p.removeAt(p.size - 1) }; done++; if (p.isNotEmpty() && p.last() >= 64) p[p.size - 1] -= 64 } }
    }
    fun move(from: Int, n: Int, to: Int): Boolean {
        if (!can(from, n, to)) return false; keep(); val src = piles[from]; val part = src.subList(src.size - n, src.size); piles[to] += part.toList(); part.clear(); tidy(); moves++; return true
    }
    /** Turns cards from the stock: Klondike to the waste (and back round when it runs out), Spider one onto every column. */
    fun deal(): Boolean {
        if (kind == 2) return false; val st = piles[0]
        if (kind == 0) { val w = piles[1]; if (st.isEmpty() && w.isEmpty()) return false; keep()
            if (st.isEmpty()) { st += w.reversed().map { it + 64 }; w.clear() } else repeat(minOf(draw, st.size)) { w += st.removeAt(st.size - 1) - 64 } }
        else { if (st.isEmpty()) return false; keep(); for (i in cols) if (st.isNotEmpty()) piles[i] += st.removeAt(st.size - 1) - 64; tidy() }
        moves++; return true
    }
    fun undo(): Boolean { val (p, d) = past.removeLastOrNull() ?: return false; for (i in piles.indices) { piles[i].clear(); piles[i] += p[i] }; done = d; moves++; return true }
    /** Where the cards lifted from a pile would best go: a foundation, then a column that is not empty, then an empty column, then a free cell. */
    fun best(from: Int, n: Int): Int = (homes + cols.filter { piles[it].isNotEmpty() } + cols.filter { piles[it].isEmpty() } + cells).firstOrNull { can(from, n, it) } ?: -1
    val won get() = if (kind == 1) done == 8 else homes.sumOf { piles[it].size } == 52
    /** Klondike with every card face up and the stock used up plays itself out: the next card that can go home, as from-pile. */
    fun finish(): Int {
        if (kind != 0 || piles[0].isNotEmpty() || piles[1].isNotEmpty() || cols.any { i -> piles[i].any { it >= 64 } }) return -1
        return cols.firstOrNull { i -> piles[i].isNotEmpty() && homes.any { h -> can(i, 1, h) } } ?: -1
    }
}

class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "solitaire", asset) {
    override val minPlayers = 1; override val maxPlayers = 4
    override val opts = arrayOf("Klondike, draw 1", "Klondike, draw 3", "Spider, 1 suit", "Spider, 2 suits", "FreeCell"); override val optName = "Game"
    var d = Deal(0, 1, 4, rng); var startAt = 0L; private var autoAt = 0L
    /** The last cards moved, for the TV to slide: from pile, to pile, how many, when. */
    var from = -1; var to = -1; var count = 0; var movedAt = 0L
    val name get() = opts[opt]
    private fun fresh(now: Long) { d = when (opt) { 0 -> Deal(0, 1, 4, rng); 1 -> Deal(0, 3, 4, rng); 2 -> Deal(1, 1, 1, rng); 3 -> Deal(1, 1, 2, rng); else -> Deal(2, 1, 4, rng) }; startAt = now; from = -1; to = -1; sound(0) }
    override fun begin(now: Long) = fresh(now)
    override fun score(seat: Int) = "${d.moves} moves"
    fun move(f: Int, n: Int, t: Int, now: Long): Boolean {
        if (t < 0 || !d.move(f, n, t)) { say("That card can't go there"); return true }
        from = f; to = t; count = n; movedAt = now; sound(1); autoAt = now + 260
        if (d.won) over(0, "Solved in ${d.moves} moves!")
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "mv" -> move(m.optInt("f", -1), m.optInt("n", 1), m.optInt("to", -1), now)
        "auto" -> { val f = m.optInt("f", -1); val n = m.optInt("n", 1); move(f, n, d.best(f, n), now) }
        "draw" -> { if (d.deal()) { from = -1; to = -1; sound(1) } else say("No more cards to deal"); true }
        "undo" -> { if (d.undo()) { from = -1; to = -1 } else say("Nothing to undo"); true }
        "new" -> { fresh(now); true }
        else -> false
    }
    override fun tick(now: Long): Boolean { if (now < autoAt) return false; val f = d.finish(); if (f < 0) return false; return move(f, 1, d.best(f, 1), now) }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("kind", d.kind).put("piles", JSONArray(d.piles.map { p -> JSONArray(p.map { if (it >= 64) -1 else it }) })).put("done", d.done).put("moves", d.moves).put("gameName", name)
    }
}

/** A felt table seen at an angle; every card is a picture lying on it. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private val tex = IntArray(54); private var slot = 0; private val xy = FloatArray(2); private val xy2 = FloatArray(2)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val r = android.graphics.RectF(); private val path = Path()
    override val tilt = 57.0; override val dist = 4.75f; override val lookX = -0.34f; override val lookZ = 0.16f
    override fun hot() = 0x18B06A
    private val rank = arrayOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")
    private fun pip(cv: Canvas, suit: Int, cx: Float, cy: Float, s: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = if (suit in 1..2) 0xFFE0182C.toInt() else 0xFF14161E.toInt(); val h = s / 2; path.rewind()
        when (suit) {
            2 -> { path.moveTo(cx, cy - h); path.lineTo(cx + h * 0.72f, cy); path.lineTo(cx, cy + h); path.lineTo(cx - h * 0.72f, cy); path.close(); cv.drawPath(path, p) }
            1 -> { cv.drawCircle(cx - h * 0.43f, cy - h * 0.38f, h * 0.5f, p); cv.drawCircle(cx + h * 0.43f, cy - h * 0.38f, h * 0.5f, p); path.moveTo(cx - h * 0.9f, cy - h * 0.14f); path.lineTo(cx + h * 0.9f, cy - h * 0.14f); path.lineTo(cx, cy + h); path.close(); cv.drawPath(path, p) }
            0 -> { cv.drawCircle(cx - h * 0.43f, cy + h * 0.2f, h * 0.5f, p); cv.drawCircle(cx + h * 0.43f, cy + h * 0.2f, h * 0.5f, p); path.moveTo(cx - h * 0.9f, cy); path.lineTo(cx + h * 0.9f, cy); path.lineTo(cx, cy - h); path.close(); cv.drawPath(path, p)
                path.rewind(); path.moveTo(cx, cy + h * 0.2f); path.lineTo(cx + h * 0.36f, cy + h); path.lineTo(cx - h * 0.36f, cy + h); path.close(); cv.drawPath(path, p) }
            else -> { cv.drawCircle(cx, cy - h * 0.48f, h * 0.46f, p); cv.drawCircle(cx - h * 0.5f, cy + h * 0.2f, h * 0.46f, p); cv.drawCircle(cx + h * 0.5f, cy + h * 0.2f, h * 0.46f, p)
                path.moveTo(cx, cy); path.lineTo(cx + h * 0.36f, cy + h); path.lineTo(cx - h * 0.36f, cy + h); path.close(); cv.drawPath(path, p) }
        }
    }
    /** One card picture, 128 x 180: 0..51 the faces, 52 the back, 53 an empty place. */
    private fun art(c: Int): android.graphics.Bitmap {
        val b = android.graphics.Bitmap.createBitmap(128, 180, android.graphics.Bitmap.Config.ARGB_8888); val cv = Canvas(b); r.set(2f, 2f, 126f, 178f); p.shader = null; p.style = Paint.Style.FILL
        p.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD)
        if (c == 53) { p.color = 0x40000000; cv.drawRoundRect(r, 13f, 13f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xAAFFFFFF.toInt(); cv.drawRoundRect(r, 13f, 13f, p); p.style = Paint.Style.FILL; return b }
        if (c == 52) { p.shader = LinearGradient(0f, 0f, 128f, 180f, 0xFF1B4FE0.toInt(), 0xFF7A2BD0.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 13f, 13f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE; cv.drawRoundRect(r, 13f, 13f, p); r.set(14f, 14f, 114f, 166f); p.strokeWidth = 3f; p.color = 0xAAFFFFFF.toInt(); cv.drawRoundRect(r, 7f, 7f, p); p.style = Paint.Style.FILL
            p.color = 0x77FFFFFF; path.rewind(); path.moveTo(64f, 56f); path.lineTo(92f, 90f); path.lineTo(64f, 124f); path.lineTo(36f, 90f); path.close(); cv.drawPath(path, p); return b }
        p.color = 0xFFFCFBF6.toInt(); cv.drawRoundRect(r, 13f, 13f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xFF8A90A6.toInt(); cv.drawRoundRect(r, 13f, 13f, p); p.style = Paint.Style.FILL
        val s = c / 13; p.color = if (s in 1..2) 0xFFE0182C.toInt() else 0xFF14161E.toInt(); p.textAlign = Paint.Align.LEFT; p.textSize = 44f; cv.drawText(rank[c % 13], 9f, 44f, p); pip(cv, s, 100f, 28f, 36f)
        if (c % 13 >= 10) { p.textAlign = Paint.Align.CENTER; p.textSize = 86f; cv.drawText(rank[c % 13], 64f, 146f, p) } else pip(cv, s, 64f, 114f, 84f)
        return b
    }
    override fun setup() { for (i in 0..53) tex[i] = tex(art(i), false) }
    private fun gap() = if (g.d.kind == 1) 0.345f else if (g.d.kind == 2) 0.425f else 0.48f
    private fun cw() = if (g.d.kind == 1) 0.31f else if (g.d.kind == 2) 0.37f else 0.41f
    private fun left() = -(g.d.cols.count() - 1) * gap() / 2
    /** The middle of card k in a pile, on the table: x and z. */
    private fun at(pile: Int, k: Int, out: FloatArray) {
        val d = g.d; val gp = gap(); val ch = cw() * 1.4f
        if (pile in d.cols) { val list = d.piles[pile]; val downs = list.count { it >= 64 }; val ups = maxOf(list.size, k + 1) - downs; val z0 = -0.5f
            val fan = if (ups > 1) minOf(ch * 0.27f, (1.32f - ch / 2 - z0 - downs * 0.045f) / (ups - 1)) else ch * 0.27f
            out[0] = left() + (pile - d.cols.first) * gp; out[1] = z0 + minOf(k, downs) * 0.045f + maxOf(0, k - downs) * fan; return }
        out[1] = -1.08f
        out[0] = when (d.kind) { 0 -> if (pile < 2) left() + pile * gp + (if (pile == 1) minOf(2, maxOf(0, k - (d.piles[1].size - 3))) * 0.11f else 0f) else left() + (pile + 1) * gp; 1 -> left(); else -> left() + pile * gp }
    }
    private var lift = 0f
    private fun card(c: Int, x: Float, z: Float) { lift += 0.0012f; flat(tex[if (c >= 64) 52 else c], x, z, cw(), cw() * 1.4f, lift) }
    override fun frame(now: Long) {
        val d = g.d; val gp = gap(); val n = d.cols.count(); val half = (n - 1) * gp / 2 + cw() / 2 + 0.16f
        useLit(); put(M.SLAB, 0x2A1408, 0f, -0.34f, 0.06f, half * 2 + 0.36f, 0.14f, 3.36f, spec = 0.9f, rim = 0.6f); put(M.SLAB, 0x6A3716, 0f, -0.22f, 0.06f, half * 2 + 0.2f, 0.15f, 3.2f, spec = 1f, rim = 0.8f)
        put(M.SLAB, 0x0C6A44, 0f, -0.06f, 0.06f, half * 2, 0.06f, 3.0f, spec = 0.25f, rim = 0.5f)
        useFlat(); lift = 0.002f; tint(0xFFFFFF, 1f)
        if (d.kind != 2) { at(0, 0, xy); flat(tex[53], xy[0], xy[1], cw(), cw() * 1.4f, 0.002f); val left = d.piles[0].size; for (k in 0 until minOf(6, (left + 3) / 4)) { lift = 0.004f + k * 0.012f; flat(tex[52], xy[0], xy[1] - k * 0.006f, cw(), cw() * 1.4f, lift) } }
        lift = 0.002f
        if (d.kind == 0) flat(tex[53], left() + gp, -1.08f, cw(), cw() * 1.4f, 0.002f)
        for (i in d.cells) { at(i, 0, xy); flat(tex[53], xy[0], xy[1], cw(), cw() * 1.4f, 0.002f) }
        for (i in d.homes) { at(i, 0, xy); flat(tex[53], xy[0], xy[1], cw(), cw() * 1.4f, 0.002f) }
        if (d.kind == 1) for (k in 0 until 8) { val x = left() + (2 + k) * gp; if (k < d.done) { lift = 0.004f; flat(tex[12], x, -1.08f, cw(), cw() * 1.4f, 0.006f) } else flat(tex[53], x, -1.08f, cw(), cw() * 1.4f, 0.002f) }
        val t = if (g.phase == 0) 1f else ((System.currentTimeMillis() - g.movedAt) / 240f).coerceIn(0f, 1f); val ease = 1f - (1f - t) * (1f - t)
        for (i in d.piles.indices) { if (i == 0 && d.kind != 2) continue; val list = d.piles[i]; if (i in d.cols && list.isEmpty()) { at(i, 0, xy); flat(tex[53], xy[0], xy[1], cw(), cw() * 1.4f, 0.002f) }
            val lo = if (i in d.cols) 0 else maxOf(0, list.size - (if (i == 1 && d.kind == 0) 3 else 2)); lift = 0.004f
            for (k in lo until list.size) { at(i, k, xy)
                if (i == g.to && t < 1f && g.from >= 0 && g.from != i && k >= list.size - g.count) { at(g.from, d.piles[g.from].size + k - (list.size - g.count), xy2); xy[0] = xy2[0] + (xy[0] - xy2[0]) * ease; xy[1] = xy2[1] + (xy[1] - xy2[1]) * ease; lift += 0.25f * Math.sin(Math.PI * t).toFloat() }
                card(list[k], xy[0], xy[1]) } }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "SOLITAIRE", 0xFF2E9BFF.toInt()) {
    private val g = h
    override val how = "One phone plays, or take turns on a few"
    override val logoArt = "solitaire/logo.png"; override val logoBox = floatArrayOf(40f, 214f, 400f, 400f)
    override val toastY = -50f
    private fun info(cv: Canvas, live: Boolean) {
        neon(cv, 40f, 420f, 400f, 640f, 30f, navy, blue, 3f); text(cv, if (live) g.name else hub.opts[hub.opt], 220f, 462f, 30f, gold, Paint.Align.CENTER, 330f)
        if (live) { val s = (System.currentTimeMillis() - g.startAt) / 1000; text(cv, "Moves  ${g.d.moves}", 220f, 520f, 34f, Color.WHITE, Paint.Align.CENTER); text(cv, "Time  %d:%02d".format(s / 60, s % 60), 220f, 572f, 34f, Color.WHITE, Paint.Align.CENTER)
            if (g.d.kind == 1) text(cv, "Runs  ${g.d.done} / 8", 220f, 616f, 26f, soft, Paint.Align.CENTER) }
        else { text(cv, "▲ ▼ on the remote", 220f, 524f, 26f, soft, Paint.Align.CENTER); text(cv, "changes the game", 220f, 560f, 26f, soft, Paint.Align.CENTER) }
        val who = if (live) g.seats.toList() else hub.lobby(); who.take(4).forEachIndexed { i, q -> plate(cv, i, 40f, 664f + i * 104f, false, w = 360f, name = q.name) }
    }
    override fun lobby(cv: Canvas, H: Float) { info(cv, false); if (hub.lobby().isNotEmpty()) button(cv, 980f, 950f, 1460f, 1034f, "▶  Press OK to Deal", blue) }
    override fun game(cv: Canvas, H: Float, now: Long) { info(cv, true); if (g.movedAt + 400 > now) postInvalidateDelayed(40) }
    override fun results() = listOf(g.name to "${g.d.moves} moves")
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8272, 8273, 8274)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
