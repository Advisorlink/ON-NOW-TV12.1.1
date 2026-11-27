package tv.onnow.yahtzee

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** Yahtzee: three rolls a turn, thirteen boxes each, 35 bonus for 63 or more in the top six. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "yahtzee", asset) {
    companion object {
        val CATS = arrayOf("Ones", "Twos", "Threes", "Fours", "Fives", "Sixes", "Three of a kind", "Four of a kind", "Full house", "Small straight", "Large straight", "Yahtzee", "Chance")
        fun points(d: IntArray, c: Int): Int {
            val n = IntArray(7); for (v in d) n[v]++; val sum = d.sum(); val top = n.maxOrNull() ?: 0
            fun run(len: Int): Boolean { var k = 0; for (v in 1..6) { k = if (n[v] > 0) k + 1 else 0; if (k >= len) return true }; return false }
            return when (c) { in 0..5 -> n[c + 1] * (c + 1); 6 -> if (top >= 3) sum else 0; 7 -> if (top >= 4) sum else 0; 8 -> if (n.contains(3) && n.contains(2)) 25 else 0
                9 -> if (run(4)) 30 else 0; 10 -> if (run(5)) 40 else 0; 11 -> if (top == 5) 50 else 0; else -> sum }
        }
        fun total(card: IntArray): Int { val up = (0..5).sumOf { maxOf(0, card[it]) }; return card.sumOf { maxOf(0, it) } + if (up >= 63) 35 else 0 }
    }
    override val maxBots = 3; override val minPlayers = 1; override val maxPlayers = 6
    val dice = IntArray(5) { it + 1 }; val held = BooleanArray(5); val rolled = BooleanArray(5); var left = 3; var rolls = 0; var turn = 0
    var cards = arrayOf<IntArray>(); private var botAt = 0L

    override fun begin(now: Long) { cards = Array(seats.size) { IntArray(13) { -1 } }; turn = 0; left = 3; held.fill(false); botAt = now + 1200 }
    override fun score(seat: Int) = cards.getOrNull(seat)?.let { total(it).toString() } ?: ""
    fun roll(seat: Int, now: Long): Boolean {
        if (seat != turn || left == 0) return false
        if (left == 3) held.fill(false)
        for (i in 0..4) { rolled[i] = !held[i]; if (!held[i]) dice[i] = 1 + rng.nextInt(6) }
        left--; rolls++; sound(0); botAt = now + 1500; return true
    }
    fun hold(seat: Int, i: Int): Boolean { if (seat != turn || left == 3 || left == 0 || i !in 0..4) return false; held[i] = !held[i]; sound(1); return true }
    fun take(seat: Int, c: Int, now: Long): Boolean {
        if (seat != turn || left == 3 || c !in 0..12 || cards[seat][c] >= 0) return false
        val v = points(dice, c); cards[seat][c] = v; say("${seats[seat].name}: ${CATS[c]} for $v"); sound(if (v > 0) 4 else 2)
        if (cards.all { k -> k.none { it < 0 } }) { val w = seats.indices.maxByOrNull { total(cards[it]) } ?: 0; over(w, "${seats[w].name} wins with ${total(cards[w])}!"); return true }
        turn = (turn + 1) % seats.size; left = 3; held.fill(false); botAt = now + 1400; return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = when (t) { "roll" -> roll(seat, now); "hold" -> hold(seat, m.optInt("i", -1)); "score" -> take(seat, m.optInt("c", -1), now); else -> false }
    override fun tick(now: Long): Boolean {
        if (!auto(seats[turn], now) || now < botAt) return false
        val card = cards[turn]; val free = (0..12).filter { card[it] < 0 }
        if (left == 3) return roll(turn, now)
        val bestNow = free.maxOf { points(dice, it) }
        if (left > 0 && bestNow < 25) {
            val n = IntArray(7); for (v in dice) n[v]++
            val keep = (6 downTo 1).maxByOrNull { n[it] * 10 + (if (card[it - 1] < 0) 1 else 0) } ?: 6
            for (i in 0..4) held[i] = dice[i] == keep
            return roll(turn, now)
        }
        val c = free.maxByOrNull { val v = points(dice, it); if (v == 0) -(if (it == 11) 5 else if (it < 6) it else 20) else v * 10 - (if (it == 12) 60 else 0) + (if (it < 6) v * 3 else 0) } ?: free[0]
        return take(turn, c, now)
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("dice", JSONArray(dice)).put("held", JSONArray(held.map { if (it) 1 else 0 })).put("left", left).put("rolls", rolls).put("turn", turn)
            .put("card", JSONArray(cards.getOrNull(if (seat >= 0) seat else turn) ?: IntArray(13))).put("pot", JSONArray(IntArray(13) { points(dice, it) })).put("cats", JSONArray(CATS))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var rolls = 0; private var rollAt = 0L
    override val tilt = 54.0; override val lookZ = -0.72f; override val lookX = -0.03f
    override fun hot() = 0x2E9BFF
    override fun setup() {}
    override fun frame(now: Long) {
        useLit(); val z0 = 0.12f
        put(M.SLAB, 0x0A1038, 0f, 0f, z0, 2.2f, 0.04f, 0.5f, spec = 1f, rim = 0.8f)
        for (sx in intArrayOf(-1, 1)) put(M.SLAB, 0x2E9BFF, sx * 1.12f, 0f, z0, 0.04f, 0.08f, 0.54f, spec = 1f, rim = 1f)
        for (sz in intArrayOf(-1, 1)) put(M.SLAB, 0x2E9BFF, 0f, 0f, z0 + sz * 0.27f, 2.28f, 0.08f, 0.04f, spec = 1f, rim = 1f)
        if (g.rolls != rolls) { rolls = g.rolls; rollAt = now }
        val t = ((now - rollAt) / 800f).coerceIn(0f, 1f); val live = g.phase == 2 && g.left < 3
        useFlat(); for (i in 0..4) { val hd = g.held[i] && live; tint(if (hd) 0xFF2E4A else 0x2E9BFF, if (hd) 0.9f else 0.35f + 0.1f * Math.sin(now / 400.0 + i).toFloat()); flat(glow, (i - 2) * 0.41f, z0, 0.56f, 0.56f, 0.042f) }
        useLit()
        for (i in 0..4) die(g.dice[i], (i - 2) * 0.41f, z0, if (g.rolled[i]) minOf(1f, t * (1f + i * 0.06f)) else 1f, (i * 37 % 30) - 15f, 0.27f, if (g.held[i] && live) (if (i % 2 == 0) 0xFF4A5A else 0x3A7BFF) else 0xF6F4EE, 0.04f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "YAHTZEE", 0xFFFF2E4A.toInt()) {
    private val g = h; private val cup = art("yahtzee/cup.png")
    override val how = "1 to 6 players, computers optional"
    override val howY = 300f; override val top = 316f; override val logoArt = "yahtzee/logo.png"; override val logoBox = floatArrayOf(500f, 196f, 1090f, 452f)
    override fun under(cv: Canvas, H: Float) { nav(cv); pic(cv, cup, 800f, 250f, 1480f, 640f) }
    private fun pips(cv: Canvas, v: Int, x: Float, y: Float, s: Float) {
        r.set(x - s, y - s, x + s, y + s); p.color = Color.WHITE; cv.drawRoundRect(r, s * 0.3f, s * 0.3f, p); p.color = ink
        val on = arrayOf(intArrayOf(4), intArrayOf(0, 8), intArrayOf(0, 4, 8), intArrayOf(0, 2, 6, 8), intArrayOf(0, 2, 4, 6, 8), intArrayOf(0, 2, 3, 5, 6, 8))[v - 1]
        for (k in on) cv.drawCircle(x + (k % 3 - 1) * s * 0.55f, y + (k / 3 - 1) * s * 0.55f, s * 0.17f, p)
    }
    private fun pill(cv: Canvas, l: Float, rt: Float, y: Float, label: String) { neon(cv, l, y, rt, y + 66f, 33f, navy, 0xFF8A96D8.toInt(), 3f); text(cv, label, (l + rt) / 2, y + 33f, 30f, Color.WHITE, Paint.Align.CENTER) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val best = g.seats.indices.maxOfOrNull { Hub.total(g.cards[it]) } ?: 0
        for (i in g.seats.indices) plate(cv, i, 60f, top + i * 116f, g.turn == i && g.phase == 2, g.score(i), lead = best > 0 && Hub.total(g.cards[i]) == best, w = 400f)
        val card = g.cards.getOrNull(g.turn) ?: return; val who = g.seats[g.turn]; val l = 1500f; val rt = 1890f
        neon(cv, l, 170f, rt, 962f, 26f, navy, blue)
        text(cv, "SCORE SHEET", (l + rt) / 2, 204f, 32f, Color.WHITE, Paint.Align.CENTER); text(cv, who.name, (l + rt) / 2, 240f, 22f, seatCol[g.turn % 8], Paint.Align.CENTER, 360f)
        fun row(label: String, v: String, y: Float, c: Int = Color.WHITE, hi: Boolean = false, die: Int = 0) { if (hi) { r.set(l + 10f, y - 18f, rt - 10f, y + 18f); p.color = 0xFF1C4FD0.toInt(); cv.drawRoundRect(r, 8f, 8f, p) }
            if (die > 0) pips(cv, die, l + 38f, y, 12f); text(cv, label, l + (if (die > 0) 66f else 26f), y, 26f, if (hi) Color.WHITE else soft); text(cv, v, rt - 26f, y, 28f, c, Paint.Align.RIGHT) }
        val pot = g.left < 3 && g.phase == 2; val bestC = if (pot) (0..12).filter { card[it] < 0 }.maxByOrNull { Hub.points(g.dice, it) } ?: -1 else -1
        fun cat(c: Int, y: Float) = row(Hub.CATS[c], if (card[c] >= 0) "${card[c]}" else if (pot) "${Hub.points(g.dice, c)}" else "", y, if (card[c] >= 0) Color.WHITE else 0xFFFFE27A.toInt(), c == bestC, if (c < 6) c + 1 else 0)
        strip(cv, l + 10f, 262f, rt - 10f, "Upper Section", 0xFF1C4FD0.toInt(), 36f); for (c in 0..5) cat(c, 322f + c * 37f)
        val up = (0..5).sumOf { maxOf(0, card[it]) }; row("Subtotal", "$up", 546f); row("Bonus (63+)", if (up >= 63) "35" else "0", 582f, gold)
        strip(cv, l + 10f, 606f, rt - 10f, "Lower Section", 0xFF1C4FD0.toInt(), 36f); for (c in 6..12) cat(c, 666f + (c - 6) * 33f)
        neon(cv, l + 10f, 894f, rt - 10f, 950f, 14f, 0xFF1C6FE8.toInt(), Color.WHITE, 3f); text(cv, "TOTAL", l + 30f, 922f, 30f); text(cv, "${Hub.total(card)}", rt - 30f, 922f, 38f, Color.WHITE, Paint.Align.RIGHT)
        if (g.phase == 2) { pill(cv, 520f, 730f, 958f, "Hold"); pill(cv, 1250f, 1460f, 958f, "Clear")
            button(cv, 770f, 950f, 1210f, 1032f, if (g.left == 3) "${who.name}: ROLL" else if (g.left == 0) "Pick a score" else "ROLL  (${3 - g.left}/3)", 0xFF1C4FD0.toInt()) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8172, 8173, 8174)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
