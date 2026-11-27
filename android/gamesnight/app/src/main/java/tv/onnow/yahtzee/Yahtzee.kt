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
    private val g = h; private var rolls = 0; private var rollAt = 0L; private val z = FloatArray(5) { 0.2f }
    override val felt = 0x10184A; override val lookZ = -0.1f
    override fun hot() = 0x2E9BFF
    override fun setup() {}
    override fun frame(now: Long) {
        table(1.05f)
        put(M.SLAB, 0x0A1038, 0f, 0f, 0.62f, 2.3f, 0.05f, 0.62f, spec = 1f, rim = 0.8f)
        for (sx in intArrayOf(-1, 1)) put(M.SLAB, 0x2E9BFF, sx * 1.17f, 0f, 0.62f, 0.05f, 0.1f, 0.66f, spec = 1f, rim = 1f)
        for (sz in intArrayOf(-1, 1)) put(M.SLAB, 0x2E9BFF, 0f, 0f, 0.62f + sz * 0.33f, 2.38f, 0.1f, 0.05f, spec = 1f, rim = 1f)
        if (g.rolls != rolls) { rolls = g.rolls; rollAt = now }
        val t = ((now - rollAt) / 800f).coerceIn(0f, 1f); val live = g.phase == 2 && g.left < 3
        useFlat(); tint(0, 0.5f); for (i in 0..4) flat(glow, (i - 2) * 0.44f + 0.02f, z[i] + 0.03f, 0.5f, 0.44f)
        for (i in 0..4) if (g.held[i] && live) { tint(0xFF2E4A, 0.8f); flat(glow, (i - 2) * 0.44f, z[i], 0.62f, 0.62f, 0.052f) }
        useLit()
        for (i in 0..4) {
            val want = if (g.held[i] && live) 0.62f else -0.22f; z[i] += (want - z[i]) * minOf(1f, dt * 0.01f)
            die(g.dice[i], (i - 2) * 0.44f, z[i], if (g.rolled[i]) minOf(1f, t * (1f + i * 0.06f)) else 1f, (i * 37 % 50) - 25f, 0.3f, if (g.held[i] && live) 0xFF4A5A else 0xF6F4EE, if (z[i] > 0.3f) 0.05f else 0f)
        }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "YAHTZEE", 0xFFFF2E4A.toInt()) {
    private val g = h
    override val how = "1 to 6 players, computers optional"
    override val titleX = 880f
    override fun game(cv: Canvas, H: Float, now: Long) {
        val best = g.seats.indices.maxOfOrNull { Hub.total(g.cards[it]) } ?: 0
        for (i in g.seats.indices) plate(cv, i, 40f, top + i * 108f, g.turn == i && g.phase == 2, g.score(i), lead = best > 0 && Hub.total(g.cards[i]) == best, w = 380f)
        val card = g.cards.getOrNull(g.turn) ?: return; val who = g.seats[g.turn]; val l = 1480f; val rt = 1890f
        neon(cv, l, 150f, rt, 890f, 26f, navy, blue)
        text(cv, "SCORE SHEET", (l + rt) / 2, 182f, 30f, Color.WHITE, Paint.Align.CENTER); text(cv, who.name, (l + rt) / 2, 216f, 22f, seatCol[g.turn % 8], Paint.Align.CENTER, 380f)
        fun row(label: String, v: String, y: Float, c: Int = Color.WHITE, hi: Boolean = false) { if (hi) { r.set(l + 10f, y - 16f, rt - 10f, y + 16f); p.color = 0xFF1C4FD0.toInt(); cv.drawRoundRect(r, 8f, 8f, p) }; text(cv, label, l + 26f, y, 25f, if (hi) Color.WHITE else soft); text(cv, v, rt - 26f, y, 27f, c, Paint.Align.RIGHT) }
        val pot = g.left < 3 && g.phase == 2; val bestC = if (pot) (0..12).filter { card[it] < 0 }.maxByOrNull { Hub.points(g.dice, it) } ?: -1 else -1
        fun cat(c: Int, y: Float) = row(Hub.CATS[c], if (card[c] >= 0) "${card[c]}" else if (pot) "${Hub.points(g.dice, c)}" else "", y, if (card[c] >= 0) Color.WHITE else 0xFFFFE27A.toInt(), c == bestC)
        strip(cv, l + 10f, 236f, rt - 10f, "Upper Section", 0xFF1C4FD0.toInt(), 34f); for (c in 0..5) cat(c, 290f + c * 34f)
        val up = (0..5).sumOf { maxOf(0, card[it]) }; row("Subtotal", "$up", 496f); row("Bonus (63+)", if (up >= 63) "35" else "0", 530f, gold)
        strip(cv, l + 10f, 552f, rt - 10f, "Lower Section", 0xFF1C4FD0.toInt(), 34f); for (c in 6..12) cat(c, 608f + (c - 6) * 33f)
        neon(cv, l + 10f, 826f, rt - 10f, 878f, 14f, 0xFF1C6FE8.toInt(), Color.WHITE, 3f); text(cv, "TOTAL", l + 30f, 852f, 30f); text(cv, "${Hub.total(card)}", rt - 30f, 852f, 36f, Color.WHITE, Paint.Align.RIGHT)
        if (g.phase == 2) button(cv, 640f, H - 150f, 1120f, H - 74f, if (g.left == 3) "${who.name}: ROLL" else if (g.left == 0) "${who.name}: pick a score" else "ROLL  (${3 - g.left}/3)", 0xFF1C4FD0.toInt())
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8172, 8173, 8174)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
