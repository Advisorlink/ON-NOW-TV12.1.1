package tv.onnow.cluedo

import android.content.Context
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
    val room = IntArray(6) { -1 }; val cell = House.START.clone(); val weapon = IntArray(6); val dragged = BooleanArray(6)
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

/** The room behind the board; the mansion and pawns are pictures drawn by the Hud. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h
    override fun hot() = House.COL[g.turn.coerceIn(0, 5)]
    override fun setup() {}
    override fun frame(now: Long) {}
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "CLUEDO", 0xFF2E9BFF.toInt()) {
    private val g = h; private val pics = Array(12) { art("cluedo/c$it.jpg") }; private val board = art("cluedo/board.jpg"); private val pawns = art("cluedo/pawns.png"); private val mark = art("cluedo/logo.png")
    override val how = "3 to 6 detectives; computers can fill in"
    override val logoArt = "cluedo/logo.png"; override val logoBox = floatArrayOf(1010f, 30f, 1410f, 128f)
    override val toastY = -50f; override val howY = -180f
    init { for (i in 0..5) seatCol[i] = House.COL[i] or 0xFF000000.toInt() }
    private companion object {
        /** The mansion picture on the 1920 grid, and spots on it (in the picture's own 1264 x 848 pixels): where pawns stand in each room, and along the corridors. */
        const val BX = 541f; const val BY = 150f; const val K = 1.2185f; const val BWD = 1115f * K
        val ROOM = floatArrayOf(335f, 200f, 640f, 185f, 965f, 185f, 300f, 415f, 990f, 368f, 990f, 520f, 262f, 665f, 645f, 665f, 1030f, 675f)
        val WAY = floatArrayOf(470f, 110f, 470f, 160f, 470f, 215f, 470f, 270f, 470f, 330f, 470f, 390f, 470f, 450f, 470f, 510f, 445f, 590f, 445f, 650f, 445f, 710f, 442f, 765f,
            825f, 110f, 825f, 160f, 825f, 215f, 825f, 270f, 825f, 330f, 825f, 390f, 825f, 450f, 825f, 510f, 850f, 590f, 850f, 650f, 850f, 710f, 850f, 765f,
            530f, 278f, 590f, 278f, 650f, 278f, 710f, 278f, 770f, 278f, 645f, 535f)
        fun sx(ix: Float) = BX + (ix - 90f) * K
        fun sy(iy: Float) = BY + (iy - 50f) * K
    }
    /** The corridor spot nearest each square of the map. */
    private val spot = IntArray(House.W * House.H) { c -> val ix = 110f + (c % House.W) / 23f * 1075f; val iy = 70f + (c / House.W) / 24f * 715f
        (0 until WAY.size / 2).minByOrNull { (WAY[it * 2] - ix) * (WAY[it * 2] - ix) + (WAY[it * 2 + 1] - iy) * (WAY[it * 2 + 1] - iy) }!! }
    private val want = Array(6) { FloatArray(2) }; private val at = Array(6) { floatArrayOf(Float.NaN, 0f) }; private var lastAt = 0L; private val order = arrayOf(0, 1, 2, 3, 4, 5)
    private fun label(cv: Canvas, s: String, cx: Float, cy: Float) {
        p.typeface = bold; p.textSize = 24f; val w = p.measureText(s) + 36f
        neon(cv, cx - w / 2, cy - 22f, cx + w / 2, cy + 22f, 12f, 0xE6070B2C.toInt(), 0xFFD9A441.toInt(), 2.5f); text(cv, s, cx, cy, 24f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun pip(cv: Canvas, v: Int, cx: Float, cy: Float) {
        r.set(cx - 34f, cy - 34f, cx + 34f, cy + 34f); p.shader = null; p.style = Paint.Style.FILL; p.color = 0x66000000; r.set(cx - 31f, cy - 29f, cx + 37f, cy + 39f); cv.drawRoundRect(r, 14f, 14f, p); r.set(cx - 34f, cy - 34f, cx + 34f, cy + 34f); p.color = 0xFFF8F6EE.toInt(); cv.drawRoundRect(r, 14f, 14f, p)
        p.color = 0xFF14161E.toInt(); val d = 19f
        if (v % 2 == 1) cv.drawCircle(cx, cy, 6.5f, p); if (v > 1) { cv.drawCircle(cx - d, cy - d, 6.5f, p); cv.drawCircle(cx + d, cy + d, 6.5f, p) }
        if (v > 3) { cv.drawCircle(cx + d, cy - d, 6.5f, p); cv.drawCircle(cx - d, cy + d, 6.5f, p) }; if (v == 6) { cv.drawCircle(cx - d, cy, 6.5f, p); cv.drawCircle(cx + d, cy, 6.5f, p) }
    }
    override fun under(cv: Canvas, H: Float) {
        val b = board ?: return; val now = System.currentTimeMillis(); val dt = if (lastAt == 0L) 1000f else (now - lastAt).toFloat(); lastAt = now; var moving = false
        neon(cv, BX - 10f, BY - 10f, BX + BWD + 10f, BY + 755f * K + 10f, 30f, 0xFF060A24.toInt(), 0xFF2E9BFF.toInt(), 4f)
        r.set(BX, BY, BX + BWD, BY + 755f * K); p.color = Color.WHITE; cv.drawBitmap(b, null, r, p)
        mark?.let { r.set(sx(648f) - 100f, sy(442f) - 24f, sx(648f) + 100f, sy(442f) + 25f); cv.drawBitmap(it, null, r, p) }
        for (i in 0..8) label(cv, House.NAMES[12 + i].uppercase(), sx(ROOM[i * 2]), sy(ROOM[i * 2 + 1]) + 74f)
        val inW = IntArray(9)
        for (i in 0..5) { val rm = g.weapon[i]; val n = inW[rm]++; p.typeface = bold; p.textSize = 24f; val x = sx(ROOM[rm * 2]) + p.measureText(House.NAMES[12 + rm].uppercase()) / 2 + 54f + n * 62f; val y = sy(ROOM[rm * 2 + 1]) + 74f
            neon(cv, x - 29f, y - 29f, x + 29f, y + 29f, 10f, navy, gold, 2.5f); pics[6 + i]?.let { r.set(x - 26f, y - 26f, x + 26f, y + 26f); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p) } }
        val inRoom = IntArray(9); val onWay = IntArray(WAY.size / 2)
        for (i in 0..5) { val rm = g.room[i]
            if (rm >= 0) { val n = inRoom[rm]++; want[i][0] = sx(ROOM[rm * 2]) + (n % 3 - 1) * 58f; want[i][1] = sy(ROOM[rm * 2 + 1]) + n / 3 * 44f }
            else { val w = spot[g.cell[i]]; val n = onWay[w]++; want[i][0] = sx(WAY[w * 2]) + n * 30f; want[i][1] = sy(WAY[w * 2 + 1]) + n * 6f }
            if (at[i][0].isNaN() || g.phase == 0) { at[i][0] = want[i][0]; at[i][1] = want[i][1] }
            else { val f = minOf(1f, dt / 160f); at[i][0] += (want[i][0] - at[i][0]) * f; at[i][1] += (want[i][1] - at[i][1]) * f; if (Math.abs(want[i][0] - at[i][0]) + Math.abs(want[i][1] - at[i][1]) > 1f) moving = true else { at[i][0] = want[i][0]; at[i][1] = want[i][1] } } }
        order.sortBy { at[it][1] }
        for (i in order) { val x = at[i][0]; val y = at[i][1]; val k = 0.82f + 0.3f * (y - BY) / (755f * K); val hot = g.phase == 2 && i == g.turn; val hop = if (hot) 7f + 7f * Math.sin(now / 200.0).toFloat() else 0f
            p.shader = null; p.style = Paint.Style.FILL; p.color = if (hot) (House.COL[i] or 0xAA000000.toInt()) else 0x77000000; r.set(x - 34f * k, y - 13f * k, x + 34f * k, y + 13f * k); cv.drawOval(r, p)
            pawns?.let { val w = it.width / 6f; cv.save(); cv.clipRect(x - 45f * k, y - 138f * k - hop, x + 45f * k, y + 12f * k - hop); r.set(x - 45f * k - i * 90f * k, y - 138f * k - hop, x - 45f * k - i * 90f * k + 540f * k, y + 12f * k - hop); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p); cv.restore() }
            if (hot) moving = true }
        if (g.phase == 2 && g.dice[0] > 0 && g.sug == null) { pip(cv, g.dice[0], sx(648f) - 44f, sy(345f)); pip(cv, g.dice[1], sx(648f) + 44f, sy(345f)) }
        if (moving) postInvalidateOnAnimation()
    }
    private fun who(cv: Canvas, i: Int, y: Float, name: String, hot: Boolean, out: Boolean) {
        val c = House.COL[i] or 0xFF000000.toInt()
        neon(cv, 30f, y, 440f, y + 92f, 20f, if (hot) 0xFF1B2A7A.toInt() else navy, if (hot) gold else c, if (hot) 5f else 3f)
        pics[i]?.let { r.set(40f, y + 10f, 112f, y + 82f); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = c; cv.drawRoundRect(r, 8f, 8f, p); p.style = Paint.Style.FILL }
        text(cv, House.NAMES[i], 128f, y + 30f, 27f, Color.WHITE, max = 300f); text(cv, if (out) "$name · out" else name, 128f, y + 64f, 22f, if (out) 0xFFFF8A94.toInt() else soft, max = 300f)
    }
    override fun lobby(cv: Canvas, H: Float) {
        val people = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer ${it + 1}" }
        for (i in people.indices.take(6)) who(cv, i, 196f + i * 100f, people[i], false, false)
        neon(cv, 30f, 810f, 440f, 890f, 26f, navy, 0xFFB04DFF.toInt(), 3f); text(cv, "◀  Computers: ${hub.cpu()}  ▶", 235f, 850f, 28f, Color.WHITE, Paint.Align.CENTER)
        if (people.size >= hub.minPlayers) button(cv, 30f, 910f, 440f, 1000f, "▶  Press OK to Play", blue) else text(cv, "Needs 3 detectives", 235f, 955f, 28f, gold, Paint.Align.CENTER)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        for (i in g.seats.indices) who(cv, i, 196f + i * 100f, g.seats[i].name, g.turn == i && g.phase == 2, g.out[i])
        val q = g.sug; val name = g.seats[g.turn].name
        neon(cv, 30f, 810f, 440f, 1060f, 30f, navy, gold, 4f)
        if (q == null) { text(cv, "$name's turn", 235f, 852f, 34f, gold, Paint.Align.CENTER, 380f)
            wrap(cv, when (g.step) { 0 -> "Roll the dice or take a secret passage"; 1 -> "Rolled ${g.dice[0] + g.dice[1]}: choosing a room"; else -> "In the ${House.NAMES[12 + maxOf(0, g.room[g.turn])]}: suggest or end turn" }, 235f, 920f, 28f, 370f, Color.WHITE) }
        else { text(cv, "${g.seats[q[0]].name} suggests", 235f, 838f, 28f, gold, Paint.Align.CENTER, 380f)
            for (k in 0..1) pics[q[1 + k]]?.let { val x = 46f + k * 112f; r.set(x, 862f, x + 104f, 966f); p.color = Color.WHITE; cv.drawBitmap(it, null, r, p); p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = gold; cv.drawRoundRect(r, 8f, 8f, p); p.style = Paint.Style.FILL }
            text(cv, House.NAMES[q[1]], 276f, 880f, 21f, Color.WHITE, max = 156f); text(cv, "with the " + House.NAMES[q[2]], 276f, 914f, 21f, Color.WHITE, max = 156f); text(cv, "in the " + House.NAMES[12 + q[3]], 276f, 948f, 21f, 0xFF8FE8FF.toInt(), max = 156f)
            wrap(cv, if (g.step == 3) "${g.seats[q[4]].name} is choosing a card to show" else if (q[4] < 0) "Nobody could show a card!" else "${g.seats[q[4]].name} showed a card", 235f, 996f, 23f, 380f, if (q[4] < 0) green else Color.WHITE) }
    }
    override fun results() = g.seats.indices.map { g.seats[it].name to House.NAMES[it] }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8252, 8253, 8254)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
