package tv.onnow.cluedo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** The mansion: 24 x 25 squares, square = x + y * 24. Cards 0-5 are the suspects, 6-11 the weapons, 12-20 the rooms. */
object House {
    const val W = 24; const val H = 25
    val NAMES = arrayOf("Miss Scarlett", "Colonel Mustard", "Mrs White", "Reverend Green", "Mrs Peacock", "Professor Plum", "Candlestick", "Dagger", "Lead Pipe", "Revolver", "Rope", "Spanner",
        "Kitchen", "Ballroom", "Conservatory", "Dining Room", "Billiard Room", "Library", "Lounge", "Hall", "Study")
    val COL = intArrayOf(0xE0202C, 0xF2C218, 0xF4F4F0, 0x1FA84A, 0x2A6CF0, 0x9A3CD8)
    /** Each room's left, top, right, bottom square. */
    val ROOMS = arrayOf(intArrayOf(0, 1, 5, 6), intArrayOf(8, 2, 15, 7), intArrayOf(18, 1, 23, 5), intArrayOf(0, 9, 7, 15), intArrayOf(18, 8, 23, 12), intArrayOf(17, 14, 23, 18), intArrayOf(0, 19, 6, 24), intArrayOf(9, 18, 14, 24), intArrayOf(17, 21, 23, 24))
    val MID = intArrayOf(10, 10, 14, 16)
    /** The corridor square outside each of a room's doors. */
    val DOORS = arrayOf(intArrayOf(sq(4, 7)), intArrayOf(sq(7, 5), sq(16, 5), sq(9, 8), sq(14, 8)), intArrayOf(sq(18, 6)), intArrayOf(sq(8, 12), sq(6, 16)), intArrayOf(sq(17, 9), sq(22, 13)), intArrayOf(sq(16, 16), sq(20, 13)), intArrayOf(sq(6, 18)), intArrayOf(sq(11, 17), sq(12, 17), sq(15, 20)), intArrayOf(sq(17, 20)))
    /** The room a secret passage leads to, or -1. */
    val PASS = intArrayOf(8, -1, 6, -1, -1, -1, 2, -1, 0)
    val START = intArrayOf(sq(7, 24), sq(0, 17), sq(9, 0), sq(14, 0), sq(23, 6), sq(23, 19))
    fun sq(x: Int, y: Int) = x + y * W
    private fun inside(b: IntArray, x: Int, y: Int) = x >= b[0] && x <= b[2] && y >= b[1] && y <= b[3]
    /** The room a square is in, -1 for corridor, -2 for the middle. */
    val CELL = IntArray(W * H) { i -> val x = i % W; val y = i / W; if (inside(MID, x, y)) -2 else ROOMS.indexOfFirst { inside(it, x, y) } }
    /** Steps along the corridors from the given squares to every square (99 when it cannot be reached). */
    fun walk(from: IntArray): IntArray {
        val d = IntArray(W * H) { 99 }; val q = ArrayDeque<Int>(); for (s in from) { d[s] = 0; q += s }
        while (q.isNotEmpty()) { val c = q.removeFirst(); val x = c % W; val y = c / W
            for (k in 0..3) { val nx = x + intArrayOf(1, -1, 0, 0)[k]; val ny = y + intArrayOf(0, 0, 1, -1)[k]; if (nx !in 0 until W || ny !in 0 until H) continue; val n = sq(nx, ny); if (CELL[n] == -1 && d[n] == 99) { d[n] = d[c] + 1; q += n } } }
        return d
    }
    private val toRoom = Array(9) { walk(DOORS[it]) }
    /** Steps from a pawn (in a room when room >= 0, otherwise on a square) into each room. */
    fun steps(room: Int, cell: Int): IntArray = IntArray(9) { r -> if (r == room) 99 else if (room >= 0) DOORS[room].minOf { toRoom[r][it] } + 2 else toRoom[r][cell] + 1 }
    /** The corridor square a pawn stops on when it heads for a room it cannot reach with this roll. */
    fun toward(room: Int, cell: Int, target: Int, roll: Int): Int {
        val d = if (room >= 0) walk(DOORS[room]) else walk(intArrayOf(cell)); val extra = if (room >= 0) 1 else 0
        return (0 until W * H).filter { CELL[it] == -1 && d[it] + extra <= roll }.minByOrNull { toRoom[target][it] * 100 + d[it] } ?: cell
    }
}

class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "cluedo", asset) {
    override val maxBots = 5; override val minPlayers = 3; override val maxPlayers = 6
    val secret = IntArray(3); var hands: List<MutableList<Int>> = emptyList(); var seen: Array<BooleanArray> = emptyArray(); var out = BooleanArray(6)
    /** Where each suspect's pawn is: its room, or -1 with its corridor square in cell. Seat i plays suspect i. */
    val room = IntArray(6) { -1 }; val cell = IntArray(6); val weapon = IntArray(6); val dragged = BooleanArray(6)
    var turn = 0; val dice = IntArray(2); var rolledAt = 0L; var movedAt = 0L
    /** 0 start of the turn, 1 rolled and choosing where to go, 2 in a room and may suggest, 3 someone is choosing a card to show, 4 the answer is in. */
    var step = 0; private var botAt = 0L
    /** The suggestion on the table: who asked, suspect, weapon, room, who must show (-1 nobody), and the card shown (-1 not yet). */
    var sug: IntArray? = null
    override fun file(uri: String) = Regex("/c([0-9]{1,2})\\.jpg").matchEntire(uri)?.let { "cluedo/c${it.groupValues[1]}.jpg" }
    override fun score(seat: Int) = if (out[seat]) "Out" else ""
    override fun begin(now: Long) {
        secret[0] = rng.nextInt(6); secret[1] = 6 + rng.nextInt(6); secret[2] = 12 + rng.nextInt(9)
        val rest = (0..20).filter { it !in secret }.shuffled(rng); hands = List(seats.size) { ArrayList<Int>() }; rest.forEachIndexed { i, c -> hands[i % seats.size] += c }
        seen = Array(seats.size) { s -> BooleanArray(21) { it in hands[s] } }; out = BooleanArray(6); dragged.fill(false)
        for (i in 0..5) { room[i] = -1; cell[i] = House.START[i] }; (0..8).shuffled(rng).take(6).forEachIndexed { i, r -> weapon[i] = r }
        turn = 0; step = 0; sug = null; dice.fill(0); botAt = now + 1500; say("${seats[0].name} is ${House.NAMES[0]} and goes first")
    }
    private fun name(s: Int) = seats[s].name
    fun matches(s: Int): List<Int> = sug?.let { q -> hands[s].filter { it == q[1] || it == q[2] || it == 12 + q[3] } } ?: emptyList()
    fun steps(seat: Int) = House.steps(room[seat], cell[seat])
    private fun next(now: Long) { dragged[turn] = false; sug = null; step = 0; dice.fill(0); do { turn = (turn + 1) % seats.size } while (out[turn]); botAt = now + 1400 }
    fun roll(seat: Int, now: Long, a: Int = 1 + rng.nextInt(6), b: Int = 1 + rng.nextInt(6)): Boolean {
        if (seat != turn || step != 0) return false; dice[0] = a; dice[1] = b; rolledAt = now; step = 1; sound(0); botAt = now + 2200; return true
    }
    fun go(seat: Int, r: Int, now: Long): Boolean {
        if (seat != turn || step != 1 || r !in 0..8 || r == room[seat]) return false; val roll = dice[0] + dice[1]; movedAt = now; sound(1); botAt = now + 1600
        if (steps(seat)[r] <= roll) { room[seat] = r; step = 2; say("${name(seat)} enters the ${House.NAMES[12 + r]}") }
        else { cell[seat] = House.toward(room[seat], cell[seat], r, roll); room[seat] = -1; next(now) }
        return true
    }
    fun pass(seat: Int, now: Long): Boolean {
        if (seat != turn || step != 0 || room[seat] < 0 || House.PASS[room[seat]] < 0) return false
        room[seat] = House.PASS[room[seat]]; step = 2; movedAt = now; sound(4); botAt = now + 1600; say("${name(seat)} takes the secret passage to the ${House.NAMES[12 + room[seat]]}"); return true
    }
    fun suggest(seat: Int, s: Int, w: Int, now: Long): Boolean {
        if (seat != turn || room[seat] < 0 || !(step == 2 || (step == 0 && dragged[seat])) || s !in 0..5 || w !in 6..11) return false
        val r = room[seat]; if (s != seat) { room[s] = r; if (s < seats.size) dragged[s] = true }; weapon[w - 6] = r; movedAt = now; sound(4)
        val q = intArrayOf(seat, s, w, r, -1, -1); sug = q
        for (k in 1 until seats.size) { val o = (seat + k) % seats.size; if (matches(o).isNotEmpty()) { q[4] = o; break } }
        step = if (q[4] < 0) 4 else 3; botAt = now + 2600; if (q[4] < 0) say("Nobody could show a card!"); return true
    }
    fun show(seat: Int, c: Int, now: Long): Boolean {
        val q = sug ?: return false; if (step != 3 || seat != q[4] || c !in matches(seat)) return false
        q[5] = c; seen[turn][c] = true; step = 4; sound(1); botAt = now + 2600; say("${name(seat)} showed ${name(turn)} a card"); return true
    }
    fun end(seat: Int, now: Long): Boolean { if (seat != turn || (step != 2 && step != 4)) return false; next(now); return true }
    private fun answer() = "It was ${House.NAMES[secret[0]]} with the ${House.NAMES[secret[1]]} in the ${House.NAMES[secret[2]]}"
    fun accuse(seat: Int, s: Int, w: Int, r: Int, now: Long): Boolean {
        if (seat != turn || step == 3 || step == 1) return false
        if (s == secret[0] && w == secret[1] && r == secret[2] - 12) { over(seat, "${name(seat)} solved it! ${answer()}"); return true }
        out[seat] = true; sound(2); val left = seats.indices.filter { !out[it] }
        if (left.size == 1) over(left[0], "${name(left[0])} wins! ${answer()}") else if (left.isEmpty()) over(-1, "Nobody solved it. ${answer()}")
        else { next(now); say("${name(seat)} accused wrongly and is out of the hunt") }
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "roll" -> roll(seat, now); "go" -> go(seat, m.optInt("r", -1), now); "pass" -> pass(seat, now); "sug" -> suggest(seat, m.optInt("s", -1), m.optInt("w", -1), now)
        "show" -> show(seat, m.optInt("c", -1), now); "end" -> end(seat, now); "acc" -> accuse(seat, m.optInt("s", -1), m.optInt("w", -1), m.optInt("r", -1), now)
        else -> false
    }
    private fun unknown(s: Int, cards: IntRange) = cards.filter { !seen[s][it] }
    private fun solved(s: Int) = unknown(s, 0..5).size == 1 && unknown(s, 6..11).size == 1 && unknown(s, 12..20).size == 1
    override fun tick(now: Long): Boolean {
        if (now < botAt) return false; val q = sug
        if (step == 3 && q != null) { val o = q[4]; val ms = matches(o); return if (auto(seats[o], now) || ms.size == 1) show(o, ms[rng.nextInt(ms.size)], now) else false }
        val s = turn; if (!auto(seats[s], now)) return false
        if (step != 1 && solved(s)) return accuse(s, unknown(s, 0..5)[0], unknown(s, 6..11)[0], unknown(s, 12..20)[0] - 12, now)
        val want = unknown(s, 12..20).map { it - 12 }
        return when (step) {
            0 -> if (dragged[s] && room[s] in want) think(s, now) else if (room[s] >= 0 && House.PASS[room[s]] in want) pass(s, now) else roll(s, now)
            1 -> { val d = steps(s); val pool = (want.filter { it != room[s] }.ifEmpty { (0..8).filter { it != room[s] } }); go(s, pool.minByOrNull { d[it] * 10 + rng.nextInt(10) }!!, now) }
            2 -> think(s, now)
            4 -> if (q != null && q[4] < 0 && !seen[s][q[1]] && !seen[s][q[2]] && !seen[s][12 + q[3]]) accuse(s, q[1], q[2], q[3], now) else end(s, now)
            else -> false
        }
    }
    private fun think(s: Int, now: Long): Boolean { val a = unknown(s, 0..5).ifEmpty { (0..5).toList() }; val b = unknown(s, 6..11).ifEmpty { (6..11).toList() }; return suggest(s, a[rng.nextInt(a.size)], b[rng.nextInt(b.size)], now) }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        val q = sug; val mine = seat == turn
        o.put("turn", turn).put("step", step).put("dice", JSONArray(dice)).put("out", JSONArray(out.take(seats.size))).put("room", JSONArray(room))
        if (seat >= 0) o.put("hand", JSONArray(hands[seat])).put("seen", JSONArray((0..20).filter { seen[seat][it] })).put("dragged", dragged[seat])
        if (mine && step == 1) { val d = steps(seat); o.put("far", JSONArray(d)) }
        if (q != null) o.put("sug", JSONObject().put("by", q[0]).put("s", q[1]).put("w", q[2]).put("r", q[3]).put("who", q[4]).put("card", if (mine) q[5] else if (q[5] >= 0) 99 else -1))
        if (q != null && step == 3 && seat == q[4]) o.put("pick", JSONArray(matches(seat)))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var board = 0; private val wtex = IntArray(6); private val at = Array(6) { FloatArray(2) }; private val seenAt = Array(6) { floatArrayOf(Float.NaN, 0f) }
    override val tilt = 62.0; override val dist = 5.6f; override val lookZ = 0.14f; override val lookX = -0.08f
    private val cs = 0.109f
    override fun hot() = House.COL[g.turn.coerceIn(0, 5)]
    private val floor = intArrayOf(0xFFB8C7D6.toInt(), 0xFFC9A26A.toInt(), 0xFF8FCB9B.toInt(), 0xFFB5651D.toInt(), 0xFF2F8F6B.toInt(), 0xFF8A5A3C.toInt(), 0xFFC7566A.toInt(), 0xFFD9C7A0.toInt(), 0xFF6A5ACD.toInt())
    override fun setup() {
        val k = 40f; val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.RGB_565); val cv = Canvas(b); cv.scale(1024f / 960f, 1024f / 1000f); val p = Paint(Paint.ANTI_ALIAS_FLAG); val r = android.graphics.RectF()
        p.color = 0xFF0A1238.toInt(); cv.drawRect(0f, 0f, 960f, 1000f, p)
        for (i in 0 until House.W * House.H) if (House.CELL[i] == -1) { val x = i % House.W * k; val y = i / House.W * k; p.color = 0xFFE2B33C.toInt(); cv.drawRect(x + 1.5f, y + 1.5f, x + k - 1.5f, y + k - 1.5f, p); p.color = 0x33FFFFFF; cv.drawRect(x + 1.5f, y + 1.5f, x + k - 1.5f, y + 6f, p) }
        p.typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD); p.textAlign = Paint.Align.CENTER
        House.ROOMS.forEachIndexed { i, q -> r.set(q[0] * k + 3f, q[1] * k + 3f, (q[2] + 1) * k - 3f, (q[3] + 1) * k - 3f); p.style = Paint.Style.FILL; p.color = floor[i]; cv.drawRoundRect(r, 14f, 14f, p)
            hub.asset("cluedo/r$i.jpg")?.use { android.graphics.BitmapFactory.decodeStream(it) }?.let { pic -> p.color = Color.WHITE; cv.drawBitmap(pic, null, r, p) }
            for (d in House.DOORS[i]) { val cx = d % House.W * k + k / 2; val cy = d / House.W * k + k / 2; val ex = cx.coerceIn(r.left + 16f, r.right - 16f); val ey = cy.coerceIn(r.top + 16f, r.bottom - 16f)
                p.color = 0xFFFFF2B0.toInt(); cv.drawRect(minOf(cx, ex) - 15f, minOf(cy, ey) - 15f, maxOf(cx, ex) + 15f, maxOf(cy, ey) + 15f, p) }
            p.style = Paint.Style.STROKE; p.strokeWidth = 8f; p.color = 0xFF2A1608.toInt(); cv.drawRoundRect(r, 10f, 10f, p); p.strokeWidth = 2.5f; p.color = 0xFFE2B33C.toInt(); cv.drawRoundRect(r, 10f, 10f, p); p.style = Paint.Style.FILL
            p.textSize = 30f; val nm = House.NAMES[12 + i].uppercase(); val w = minOf(p.measureText(nm), r.width() - 30f); if (p.measureText(nm) > w) p.textSize = 30f * w / p.measureText(nm)
            p.color = 0xD9070B2C.toInt(); cv.drawRoundRect(android.graphics.RectF(r.centerX() - w / 2 - 12f, r.top + 12f, r.centerX() + w / 2 + 12f, r.top + 54f), 12f, 12f, p); p.color = Color.WHITE; cv.drawText(nm, r.centerX(), r.top + 44f, p)
            if (House.PASS[i] >= 0) { p.textSize = 17f; val t = "Passage to " + House.NAMES[12 + House.PASS[i]]; val tw = p.measureText(t)
                p.color = 0xD9070B2C.toInt(); cv.drawRoundRect(android.graphics.RectF(r.centerX() - tw / 2 - 10f, r.bottom - 34f, r.centerX() + tw / 2 + 10f, r.bottom - 8f), 8f, 8f, p); p.color = 0xFFFFD34D.toInt(); cv.drawText(t, r.centerX(), r.bottom - 15f, p) } }
        val m = House.MID; r.set(m[0] * k + 3f, m[1] * k + 3f, (m[2] + 1) * k - 3f, (m[3] + 1) * k - 3f); p.color = 0xFF10184A.toInt(); cv.drawRoundRect(r, 14f, 14f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFFFFD34D.toInt(); cv.drawRoundRect(r, 14f, 14f, p); p.style = Paint.Style.FILL
        p.textSize = 34f; p.color = 0xFFFFD34D.toInt(); cv.drawText("CASE", r.centerX(), r.centerY() - 62f, p); cv.drawText("FILE", r.centerX(), r.centerY() - 24f, p); p.textSize = 110f; p.color = Color.WHITE; cv.drawText("?", r.centerX(), r.centerY() + 100f, p)
        board = tex(b, true)
        for (i in 0..5) wtex[i] = hub.asset("cluedo/c${6 + i}.jpg")?.use { android.graphics.BitmapFactory.decodeStream(it) }?.let { tex(Bitmap.createScaledBitmap(it, 256, 256, true), true) } ?: 0
    }
    private fun x(c: Float) = (c - 11.5f) * cs
    private fun z(c: Float) = (c - 12f) * cs
    override fun frame(now: Long) {
        useLit(); put(M.SLAB, 0x2A1608, 0f, -0.08f, 0f, 24.6f * cs, 0.08f, 25.6f * cs, spec = 0.8f, rim = 0.6f)
        useFlat(false); flat(board, 0f, 0f, 24 * cs, 25 * cs)
        val inRoom = IntArray(9)
        for (i in 0..5) { val r = g.room[i]
            if (r >= 0) { val q = House.ROOMS[r]; val n = inRoom[r]++; at[i][0] = x(q[0] + 1f + n % 3 * 1.5f + (q[2] - q[0] - 3.6f) / 2f); at[i][1] = z(q[1] + 2.2f + n / 3 * 1.2f) } else { at[i][0] = x(g.cell[i] % House.W.toFloat()); at[i][1] = z(g.cell[i] / House.W.toFloat()) }
            if (seenAt[i][0].isNaN() || g.phase == 0) { seenAt[i][0] = at[i][0]; seenAt[i][1] = at[i][1] } else { val f = minOf(1f, dt / 140f); seenAt[i][0] += (at[i][0] - seenAt[i][0]) * f; seenAt[i][1] += (at[i][1] - seenAt[i][1]) * f } }
        useFlat(); val inW = IntArray(9)
        for (i in 0..5) { val r = g.weapon[i]; val q = House.ROOMS[r]; val n = inW[r]++; if (wtex[i] != 0) { val wx = x(q[0] + 1.1f + n * 2.1f); val wz = z(q[3] - 1.2f); tint(0xFFD34D, 1f); flat(glow, wx, wz, cs * 3.1f, cs * 3.1f, 0.003f); tint(0xFFFFFF, 1f); flat(wtex[i], wx, wz, cs * 2f, cs * 2f, 0.004f) } }
        if (g.phase == 2) { tint(House.COL[g.turn], 0.6f + 0.3f * Math.sin(now / 200.0).toFloat()); flat(glow, seenAt[g.turn][0], seenAt[g.turn][1], 0.42f, 0.42f, 0.006f) }
        useLit()
        for (i in 0..5) { val mine = g.phase == 2 && i == g.turn; val hop = if (mine) 0.02f + 0.02f * Math.sin(now / 200.0).toFloat() else 0f
            put(M.PAWN, House.COL[i], seenAt[i][0], hop, seenAt[i][1], 0.125f, 0.125f, 0.125f, spec = 1f, rim = 0.6f) }
        if (g.phase == 2 && g.dice[0] > 0) { val t = ((System.currentTimeMillis() - g.rolledAt) / 900f).coerceIn(0f, 1f); for (i in 0..1) die(g.dice[i], x(11.5f) + (i - 0.5f) * 0.26f, z(15.3f), t, 20f + i * 50f, 0.15f) }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "CLUEDO", 0xFF2E9BFF.toInt()) {
    private val g = h; private val pics = Array(12) { art("cluedo/c$it.jpg") }
    override val how = "3 to 6 detectives; computers can fill in"
    override val logoArt = "cluedo/logo.png"; override val logoBox = floatArrayOf(1470f, 20f, 1890f, 190f)
    override val toastY = -50f; override val howY = -180f
    init { for (i in 0..5) seatCol[i] = House.COL[i] or 0xFF000000.toInt() }
    private fun picture(cv: Canvas, c: Int, x: Float, y: Float, s: Float) {
        neon(cv, x, y, x + s, y + s + 44f, 18f, navy, gold, 3f); pics[c]?.let { r.set(x + 6f, y + 6f, x + s - 6f, y + s - 6f); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p) }
        text(cv, House.NAMES[c], x + s / 2, y + s + 20f, 22f, Color.WHITE, Paint.Align.CENTER, s - 10f)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        for (i in g.seats.indices) plate(cv, i, 30f, top + 14f + i * 104f, g.turn == i && g.phase == 2, if (g.out[i]) "OUT" else "", House.NAMES[i], w = 400f)
        val q = g.sug; val who = g.seats[g.turn].name; val x = 1480f
        neon(cv, x, 214f, 1890f, 800f, 34f, navy, blue, 4f)
        if (q == null) {
            text(cv, "$who's turn", 1685f, 262f, 34f, gold, Paint.Align.CENTER, 380f)
            val line = when (g.step) { 0 -> "Roll the dice, or take a secret passage"; 1 -> "Rolled ${g.dice[0] + g.dice[1]}: choosing where to go"; else -> "In the ${House.NAMES[12 + maxOf(0, g.room[g.turn])]}: suggest or end the turn" }
            wrap(cv, line, 1685f, 330f, 30f, 370f, Color.WHITE)
            wrap(cv, "Find out who did it, with what, and where. Enter a room to suggest; the next player with one of those cards shows it secretly.", 1685f, 500f, 24f, 370f, soft)
        } else {
            text(cv, "${g.seats[q[0]].name} suggests", 1685f, 256f, 32f, gold, Paint.Align.CENTER, 380f)
            picture(cv, q[1], x + 22f, 290f, 174f); picture(cv, q[2], x + 214f, 290f, 174f)
            text(cv, "in the ${House.NAMES[12 + q[3]]}", 1685f, 546f, 32f, Color.WHITE, Paint.Align.CENTER, 380f)
            val res = if (g.step == 3) "${g.seats[q[4]].name} is choosing a card to show…" else if (q[4] < 0) "Nobody could show a card!" else "${g.seats[q[4]].name} showed a card"
            wrap(cv, res, 1685f, 620f, 30f, 370f, if (q[4] < 0) green else Color.WHITE)
            if (g.step == 4) text(cv, "$who may accuse or end the turn", 1685f, 760f, 22f, soft, Paint.Align.CENTER, 380f)
        }
    }
    override fun results() = g.seats.indices.map { g.seats[it].name to House.NAMES[it] }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8252, 8253, 8254)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
