package tv.onnow.trumps

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

class Pack(val name: String, val cats: List<String>, val names: ArrayList<String> = ArrayList(), val vals: ArrayList<IntArray> = ArrayList())

class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "trumps", asset) {
    val packs = ArrayList<Pack>()
    init { asset("trumps/packs.txt")?.bufferedReader()?.forEachLine { l -> if (l.startsWith("#")) l.drop(1).split("|").let { packs += Pack(it[0], it.drop(1)) } else if (l.isNotBlank()) l.split(",").let { packs.last().names += it[0]; packs.last().vals += IntArray(5) { k -> it[k + 1].toInt() } } } }
    override val maxBots = 5; override val maxPlayers = 6; override val opts = packs.map { it.name }.toTypedArray(); override val optName = "Pack"
    var pack = packs[0]; var pk = 0; var hands: List<ArrayList<Int>> = emptyList(); val pile = ArrayList<Int>()
    /** 0 the leader is choosing a category, 1 the cards are face up. */
    var turn = 0; var step = 0; var cat = -1; var win = -1; var shownAt = 0L; var rounds = 0; val played = IntArray(6) { -1 }; private var botAt = 0L
    override fun file(uri: String) = Regex("/t([0-9]{1,2})_([0-9]{1,2})\\.jpg").matchEntire(uri)?.let { "trumps/p${it.groupValues[1]}_${it.groupValues[2]}.jpg" } ?: if (uri == "/back.jpg") "trumps/back.jpg" else null
    override fun score(seat: Int) = "${hands.getOrNull(seat)?.size ?: 0} cards"
    override fun begin(now: Long) {
        pk = opt.coerceIn(0, packs.size - 1); pack = packs[pk]; val deck = (0 until pack.names.size).shuffled(rng); val each = deck.size / seats.size
        hands = List(seats.size) { s -> ArrayList(deck.subList(s * each, s * each + each)) }; pile.clear(); turn = 0; step = 0; cat = -1; win = -1; rounds = 0; played.fill(-1); botAt = now + 2500
        say("${seats[0].name} picks the first category")
    }
    fun pick(seat: Int, c: Int, now: Long): Boolean {
        if (seat != turn || step != 0 || c !in 0..4) return false
        for (i in seats.indices) played[i] = hands[i].firstOrNull() ?: -1
        val best = seats.indices.filter { played[it] >= 0 }.maxOf { pack.vals[played[it]][c] }; val tops = seats.indices.filter { played[it] >= 0 && pack.vals[played[it]][c] == best }
        cat = c; win = if (tops.size == 1) tops[0] else -1; step = 1; shownAt = now; sound(if (win >= 0) 4 else 2)
        say(if (win >= 0) "${seats[win].name} wins the round with ${pack.names[played[win]]}" else "It's a tie! The cards stay in the middle"); return true
    }
    private fun settle(now: Long) {
        val cards = ArrayList<Int>(); for (i in seats.indices) if (played[i] >= 0) { cards += hands[i].removeAt(0); played[i] = -1 }
        if (win >= 0) { hands[win] += cards; hands[win] += pile; pile.clear(); turn = win } else { pile += cards; var t = turn; repeat(seats.size) { if (hands[t].isEmpty()) t = (t + 1) % seats.size }; turn = t }
        rounds++; step = 0; cat = -1; botAt = now + 2200; val alive = seats.indices.filter { hands[it].isNotEmpty() }
        if (alive.size <= 1 || rounds >= 40) { val w = seats.indices.maxByOrNull { hands[it].size }!!; val tie = seats.indices.count { hands[it].size == hands[w].size } > 1
            if (tie) over(-1, "It's a draw!") else over(w, if (alive.size <= 1) "${seats[w].name} wins every card!" else "${seats[w].name} wins with ${hands[w].size} cards!") }
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = if (t == "pick") pick(seat, m.optInt("c", -1), now) else false
    override fun tick(now: Long): Boolean {
        if (step == 1) { if (now - shownAt < 5000) return false; settle(now); return true }
        if (!auto(seats[turn], now) || now < botAt) return false
        val v = pack.vals[hands[turn][0]]; val c = (0..4).maxByOrNull { k -> pack.vals.count { it[k] < v[k] } * 10 + rng.nextInt(10) }!!
        return pick(turn, c, now)
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("pk", pk).put("pack", pack.name).put("cats", JSONArray(pack.cats)).put("turn", turn).put("step", step).put("cat", cat).put("win", win).put("pile", pile.size).put("round", rounds + 1).put("counts", JSONArray(hands.map { it.size }))
        if (seat >= 0 && hands[seat].isNotEmpty()) { val c = hands[seat][0]; o.put("mine", JSONObject().put("i", c).put("name", pack.names[c]).put("v", JSONArray(pack.vals[c]))) }
        if (step == 1) o.put("shown", JSONArray(seats.indices.filter { played[it] >= 0 }.map { JSONObject().put("seat", it).put("i", played[it]).put("name", pack.names[played[it]]).put("v", JSONArray(pack.vals[played[it]])) }))
    }
}

/** The room behind the cards; everything else is drawn by the Hud. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h
    override fun hot() = if (g.turn % 2 == 0) 0xB04DFF else 0x2E9BFF
    override fun setup() {}
    override fun frame(now: Long) {}
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "TOP TRUMPS", 0xFF2E9BFF.toInt()) {
    private val g = h; private val bg = art("trumps/bg.jpg"); private val back = art("trumps/back.jpg"); private val pics = HashMap<String, Bitmap?>()
    override val how = "2 to 6 players; computers can fill in"
    override val logoArt = "trumps/logo.png"; override val logoBox = floatArrayOf(800f, 4f, 1120f, 210f)
    override val toastY = -44f; override val howY = -400f
    private val frame = intArrayOf(0xFFB04DFF.toInt(), 0xFF2E9BFF.toInt(), 0xFFFFC21F.toInt(), 0xFF3CD26E.toInt(), 0xFFFF3EA5.toInt(), 0xFFFF8C28.toInt())
    init { for (i in 0..5) seatCol[i] = frame[i] }
    private fun pic(pk: Int, i: Int): Bitmap? { val k = "$pk/$i"; if (pics.size > 40) pics.clear(); return pics.getOrPut(k) { art("trumps/p${pk}_$i.jpg") } }
    private fun num(v: Int) = "%,d".format(v)
    override fun under(cv: Canvas, H: Float) { bg?.let { r.set(0f, 0f, 1920f, H); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p); p.color = 0x66040616; cv.drawRect(0f, 0f, 1920f, H, p) } }
    /** One card, w wide and 1.5 w tall. pk < 0 draws the back. */
    private fun card(cv: Canvas, x: Float, y: Float, w: Float, col: Int, pk: Int, i: Int, pack: Pack, cat: Int, won: Boolean, glow: Boolean) {
        val k = w / 430f; val h = w * 1.5f
        if (glow) { p.style = Paint.Style.STROKE; p.strokeWidth = 26f * k; p.color = (col and 0xFFFFFF) or 0x55000000; r.set(x, y, x + w, y + h); cv.drawRoundRect(r, 34f * k, 34f * k, p); p.style = Paint.Style.FILL }
        neon(cv, x, y, x + w, y + h, 30f * k, 0xFF080C2E.toInt(), col, 7f * k)
        if (pk < 0) { back?.let { r.set(x + 12f * k, y + 12f * k, x + w - 12f * k, y + h - 12f * k); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p) }; return }
        text(cv, pack.names[i].uppercase(), x + w / 2, y + 44f * k, 36f * k, Color.WHITE, Paint.Align.CENTER, w - 40f * k)
        pic(pk, i)?.let { r.set(x + 20f * k, y + 80f * k, x + w - 20f * k, y + 80f * k + (w - 40f * k) * 0.72f); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f * k; p.color = col; cv.drawRoundRect(r, 6f * k, 6f * k, p); p.style = Paint.Style.FILL }
        val t = y + 80f * k + (w - 40f * k) * 0.72f + 12f * k; val rh = (y + h - 14f * k - t) / 5f
        for (c in 0..4) { val ry = t + c * rh; val on = c == cat
            r.set(x + 20f * k, ry + 3f * k, x + w - 20f * k, ry + rh - 3f * k); p.color = if (on && won) 0xFF1E9A4A.toInt() else if (on) 0xFF9A1E2C.toInt() else if (c % 2 == 0) 0xFF141C5A.toInt() else 0xFF0E1444.toInt(); cv.drawRoundRect(r, 10f * k, 10f * k, p)
            if (on) { p.style = Paint.Style.STROKE; p.strokeWidth = 3f * k; p.color = gold; cv.drawRoundRect(r, 10f * k, 10f * k, p); p.style = Paint.Style.FILL }
            text(cv, pack.cats[c], x + 34f * k, ry + rh / 2, 24f * k, if (on) Color.WHITE else soft, max = w * 0.56f); text(cv, num(pack.vals[i][c]), x + w - 34f * k, ry + rh / 2, 30f * k, if (on) gold else Color.WHITE, Paint.Align.RIGHT) }
    }
    private fun row(cv: Canvas, H: Float, n: Int, draw: (Int, Float, Float, Float) -> Unit) {
        val gap = if (n == 2) 240f else 30f; val w = minOf(410f, (1860f - (n - 1) * gap) / n); val l = 960f - (n * w + (n - 1) * gap) / 2; val y = 232f + (615f - w * 1.5f) / 2
        for (k in 0 until n) draw(k, l + k * (w + gap), y, w)
        if (n == 2) { text(cv, "VS", 964f, y + w * 0.75f + 4f, 120f, 0xFF7A2A00.toInt(), Paint.Align.CENTER); text(cv, "VS", 960f, y + w * 0.75f, 120f, gold, Paint.Align.CENTER) }
    }
    private fun tag(cv: Canvas, x: Float, y: Float, w: Float, i: Int, name: String, sub: String, hot: Boolean) {
        neon(cv, x, y, x + w, y + 84f, 24f, if (hot) 0xFF1B2A7A.toInt() else navy, if (hot) gold else frame[i % 6], if (hot) 5f else 3f)
        text(cv, name, x + w / 2, y + 28f, 28f, Color.WHITE, Paint.Align.CENTER, w - 30f); text(cv, sub, x + w / 2, y + 60f, 22f, if (hot) gold else soft, Paint.Align.CENTER, w - 30f)
    }
    override fun lobby(cv: Canvas, H: Float) {
        val pk = hub.opt.coerceIn(0, g.packs.size - 1); val pack = g.packs[pk]; val people = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer ${it + 1}" }
        row(cv, H, 2) { k, x, y, w -> card(cv, x, y, w, frame[k], pk, k, pack, -1, false, true); if (k < people.size) tag(cv, x, y + w * 1.5f + 16f, w, k, people[k], "ready", false) }
        neon(cv, 40f, 400f, 380f, 560f, 28f, navy, 0xFF3CD26E.toInt(), 3f); text(cv, "▲  PACK  ▼", 210f, 436f, 24f, soft, Paint.Align.CENTER); text(cv, pack.name, 210f, 482f, 34f, gold, Paint.Align.CENTER, 310f); text(cv, "${pk + 1} of ${g.packs.size}", 210f, 528f, 22f, soft, Paint.Align.CENTER)
        neon(cv, 40f, 580f, 380f, 660f, 28f, navy, 0xFFB04DFF.toInt(), 3f); text(cv, "◀  Computers: ${hub.cpu()}  ▶", 210f, 620f, 26f, Color.WHITE, Paint.Align.CENTER)
        for (k in 2 until minOf(6, people.size)) tag(cv, 1540f, 400f + (k - 2) * 96f, 340f, k, people[k], "ready", false)
        if (people.size >= 2) button(cv, 40f, 680f, 380f, 764f, "▶  OK to Play", blue)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val pack = g.pack; val live = g.seats.indices.filter { if (g.step == 1) g.played[it] >= 0 else g.hands[it].isNotEmpty() }
        row(cv, H, live.size) { k, x, y, w -> val s = live[k]
            if (g.step == 1) card(cv, x, y, w, frame[s % 6], g.pk, g.played[s], pack, g.cat, s == g.win, s == g.win) else card(cv, x, y, w, frame[s % 6], -1, 0, pack, -1, false, s == g.turn)
            tag(cv, x, y + w * 1.5f + 16f, w, s, g.seats[s].name, if (g.step == 1 && s == g.win) "WINS THE ROUND" else if (g.step == 0 && s == g.turn) "is choosing…" else "${g.hands[s].size} cards", (g.step == 1 && s == g.win) || (g.step == 0 && s == g.turn)) }
        neon(cv, 30f, H - 84f, 330f, H - 20f, 24f, navy, blue, 3f); text(cv, pack.name, 180f, H - 52f, 26f, gold, Paint.Align.CENTER, 270f)
        neon(cv, 1590f, H - 84f, 1890f, H - 20f, 24f, navy, blue, 3f); text(cv, if (g.pile.isNotEmpty()) "Round ${g.rounds + 1}  ·  ${g.pile.size} in the middle" else "Round ${g.rounds + 1}", 1740f, H - 52f, 24f, Color.WHITE, Paint.Align.CENTER, 270f)
        if (g.step == 1 && g.cat >= 0) { val s = pack.cats[g.cat].uppercase(); p.typeface = bold; p.textSize = 34f; val w = p.measureText(s) + 80f; neon(cv, 960f - w / 2, 214f, 960f + w / 2, 270f, 28f, 0xFF9A1E2C.toInt(), gold, 4f); text(cv, s, 960f, 242f, 34f, Color.WHITE, Paint.Align.CENTER) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8282, 8283, 8284)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
