package tv.onnow.scrabble

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** One tile laid on the board; blank tiles carry the letter they stand for and score nothing. */
class Lay(val r: Int, val c: Int, val l: Char, val blank: Boolean)
class Move(val lays: List<Lay>, val score: Int, val words: List<String>)

/** Classic crossword game: 15 x 15 board, 100 tiles, Collins word list checks every word. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "scrabble", asset) {
    companion object {
        const val N = 15
        val VAL = intArrayOf(1, 3, 3, 2, 1, 4, 2, 4, 1, 8, 5, 1, 3, 1, 1, 3, 10, 1, 1, 1, 1, 4, 4, 8, 4, 10)
        val COUNT = intArrayOf(9, 2, 2, 4, 12, 2, 3, 2, 9, 1, 1, 4, 2, 6, 8, 2, 1, 6, 4, 6, 4, 2, 2, 1, 2, 1)
        /** T triple word, D double word, t triple letter, d double letter. */
        val PREMIUM = arrayOf("T..d...T...d..T", ".D...t...t...D.", "..D...d.d...D..", "d..D...d...D..d", "....D.....D....", ".t...t...t...t.", "..d...d.d...d..", "T..d...D...d..T",
            "..d...d.d...d..", ".t...t...t...t.", "....D.....D....", "d..D...d...D..d", "..D...d.d...D..", ".D...t...t...D.", "T..d...T...d..T")
        fun value(ch: Char) = if (ch in 'A'..'Z') VAL[ch - 'A'] else 0
    }
    override val maxBots = 3; override val maxPlayers = 4
    /** Upper case a lettered tile, lower case a blank standing for that letter, '.' empty. */
    val board = Array(N) { CharArray(N) { '.' } }
    val bag = ArrayList<Char>(); var racks = Array(0) { ArrayList<Char>() }; var pts = IntArray(0); var turn = 0; var passes = 0
    var last = listOf<Lay>(); var lastText = ""; private var botAt = 0L; var plays = 0
    val dict: Array<String> by lazy { asset("scrabble/words.txt")!!.use { it.bufferedReader().readLines().filter { w -> w.isNotEmpty() }.toTypedArray() } }
    fun isWord(w: String) = java.util.Arrays.binarySearch(dict, w) >= 0
    private fun isPrefix(w: String): Boolean { val i = java.util.Arrays.binarySearch(dict, w); if (i >= 0) return true; val j = -i - 1; return j < dict.size && dict[j].startsWith(w) }
    override fun score(seat: Int) = "${pts.getOrElse(seat) { 0 }}"
    override fun begin(now: Long) {
        for (row in board) row.fill('.'); bag.clear(); for (i in 0..25) repeat(COUNT[i]) { bag += 'A' + i }; bag += '?'; bag += '?'; bag.shuffle(rng)
        racks = Array(seats.size) { ArrayList<Char>() }; pts = IntArray(seats.size); for (r in racks) draw(r); turn = rng.nextInt(seats.size); passes = 0; plays = 0; last = emptyList(); lastText = ""; botAt = now + 2500
        Thread { dict.size }.start()
    }
    private fun draw(rack: ArrayList<Char>) { while (rack.size < 7 && bag.isNotEmpty()) rack += bag.removeAt(bag.size - 1) }
    private fun at(r: Int, c: Int) = if (r in 0 until N && c in 0 until N) board[r][c] else '.'
    val empty get() = board[7][7] == '.'
    /** Checks a play against the rules and scores it; the error says what is wrong. */
    fun judge(lays: List<Lay>): Pair<Move?, String> {
        if (lays.isEmpty()) return null to "Put some tiles on the board first"
        if (lays.any { it.r !in 0 until N || it.c !in 0 until N || board[it.r][it.c] != '.' || it.l !in 'A'..'Z' } || lays.map { it.r * N + it.c }.toSet().size != lays.size) return null to "Those squares are not free"
        val across = lays.all { it.r == lays[0].r }; val down = lays.all { it.c == lays[0].c }
        if (!across && !down) return null to "Tiles must be in one straight line"
        val put = HashMap<Int, Lay>(); for (l in lays) put[l.r * N + l.c] = l
        fun ch(r: Int, c: Int): Char = put[r * N + c]?.l ?: at(r, c).uppercaseChar()
        fun word(r0: Int, c0: Int, dr: Int, dc: Int): Pair<String, Int>? {
            var r = r0; var c = c0; while (ch(r - dr, c - dc) != '.' && r - dr >= 0 && c - dc >= 0) { r -= dr; c -= dc }
            val sb = StringBuilder(); var sum = 0; var mult = 1
            while (r < N && c < N && ch(r, c) != '.') { val l = put[r * N + c]; val x = ch(r, c); sb.append(x)
                if (l != null) { val v = if (l.blank) 0 else value(x); when (PREMIUM[r][c]) { 'd' -> sum += v * 2; 't' -> sum += v * 3; 'D' -> { sum += v; mult *= 2 }; 'T' -> { sum += v; mult *= 3 }; else -> sum += v } }
                else sum += if (board[r][c].isLowerCase()) 0 else value(x)
                r += dr; c += dc }
            return if (sb.length < 2) null else sb.toString() to sum * mult
        }
        val dr = if (across && !(down && lays.size == 1 && ch(lays[0].r, lays[0].c - 1) == '.' && ch(lays[0].r, lays[0].c + 1) == '.')) 0 else 1; val dc = 1 - dr
        val lo = lays.minOf { it.r * dr + it.c * dc }; val hi = lays.maxOf { it.r * dr + it.c * dc }
        for (k in lo..hi) if (ch(if (dr == 1) k else lays[0].r, if (dc == 1) k else lays[0].c) == '.') return null to "Leave no gaps in your word"
        val touches = lays.any { l -> at(l.r - 1, l.c) != '.' || at(l.r + 1, l.c) != '.' || at(l.r, l.c - 1) != '.' || at(l.r, l.c + 1) != '.' }
        if (empty) { if (put[7 * N + 7] == null) return null to "The first word must cover the centre star"; if (lays.size < 2) return null to "The first word needs two letters or more" }
        else if (!touches) return null to "Your word must join the tiles on the board"
        val words = ArrayList<Pair<String, Int>>(); word(lays[0].r, lays[0].c, dr, dc)?.let { words += it }
        for (l in lays) word(l.r, l.c, dc, dr)?.let { words += it }
        if (words.isEmpty()) return null to "That does not make a word"
        words.firstOrNull { !isWord(it.first) }?.let { return null to "${it.first} is not in the word list" }
        return Move(lays, words.sumOf { it.second } + (if (lays.size == 7) 50 else 0), words.map { it.first }) to ""
    }
    private fun next(now: Long) { plays++; turn = (turn + 1) % seats.size; botAt = now + 2500 }
    private fun apply(seat: Int, m: Move, now: Long) {
        for (l in m.lays) { board[l.r][l.c] = if (l.blank) l.l.lowercaseChar() else l.l; racks[seat].remove(if (l.blank) '?' else l.l) }
        pts[seat] += m.score; draw(racks[seat]); passes = 0; last = m.lays; lastText = "${m.words[0]} - ${m.score} pts"; say("${seats[seat].name}: ${m.words[0]} for ${m.score}" + if (m.lays.size == 7) " (all 7 tiles! +50)" else ""); sound(if (m.score >= 30) 3 else 4)
        if (racks[seat].isEmpty() && bag.isEmpty()) { for (i in seats.indices) if (i != seat) { val v = racks[i].sumOf { value(it) }; pts[i] -= v; pts[seat] += v }; finish() } else next(now)
    }
    private fun finish() { val w = seats.indices.maxByOrNull { pts[it] } ?: 0; over(w, "${seats[w].name} wins with ${pts[w]} points!") }
    fun play(seat: Int, lays: List<Lay>, now: Long): String {
        if (seat != turn) return "Wait for your turn"
        val need = ArrayList(racks[seat]); for (l in lays) if (!need.remove(if (l.blank) '?' else l.l)) return "You do not have those tiles"
        val (m, err) = judge(lays); if (m == null) return err; apply(seat, m, now); return ""
    }
    fun pass(seat: Int, now: Long): Boolean {
        if (seat != turn) return false; passes++; lastText = "${seats[seat].name} passed"; say(lastText)
        if (passes >= seats.size * 2) { for (i in seats.indices) pts[i] -= racks[i].sumOf { value(it) }; finish() } else next(now); return true
    }
    fun swap(seat: Int, tiles: String, now: Long): String {
        if (seat != turn) return "Wait for your turn"; if (bag.size < 7) return "Fewer than 7 tiles left in the bag, so no swapping"; if (tiles.isEmpty()) return "Pick the tiles to swap"
        val rack = ArrayList(racks[seat]); val out = ArrayList<Char>(); for (ch in tiles) { if (!rack.remove(ch)) return "You do not have those tiles"; out += ch }
        racks[seat] = rack; draw(rack); bag += out; bag.shuffle(rng); passes++; lastText = "${seats[seat].name} swapped ${out.size} tile${if (out.size == 1) "" else "s"}"; say(lastText); next(now); return ""
    }
    /** Every legal play found inside the time allowed, best first. */
    fun moves(seat: Int, ms: Long = 900): List<Move> {
        val stop = System.currentTimeMillis() + ms; val rack = racks[seat]; val found = HashMap<String, Move>()
        for (dir in 0..1) { val dr = dir; val dc = 1 - dir
            for (line in 0 until N) for (start in 0 until N) {
                val r0 = if (dr == 1) start else line; val c0 = if (dc == 1) start else line
                if (at(r0 - dr, c0 - dc) != '.') continue; if (System.currentTimeMillis() > stop) break
                val left = ArrayList(rack); val lays = ArrayList<Lay>(); val sb = StringBuilder()
                fun go(k: Int) {
                    val r = r0 + dr * k; val c = c0 + dc * k; val here = if (k + start < N) at(r, c) else '#'
                    if (lays.isNotEmpty() && (here == '.' || here == '#') && sb.length >= 2 && isWord(sb.toString())) { val (m, _) = judge(ArrayList(lays)); if (m != null) { val key = lays.joinToString("") { "${it.r},${it.c}${it.l}" }; found[key] = m } }
                    if (here == '#' || System.currentTimeMillis() > stop) return
                    if (here != '.') { sb.append(here.uppercaseChar()); if (isPrefix(sb.toString())) go(k + 1); sb.setLength(sb.length - 1); return }
                    for (t in left.toSet()) { left.remove(t)
                        for (ch in if (t == '?') "ESARTINO".toList() else listOf(t)) { sb.append(ch); if (isPrefix(sb.toString())) { lays += Lay(r, c, ch, t == '?'); go(k + 1); lays.removeAt(lays.size - 1) }; sb.setLength(sb.length - 1) }
                        left.add(t) }
                }
                go(0)
            } }
        return found.values.sortedByDescending { it.score }
    }
    private fun bot(now: Long): Boolean {
        val all = moves(turn); if (all.isEmpty()) { if (bag.size >= 7) swap(turn, racks[turn].take(3 + rng.nextInt(4)).joinToString(""), now) else pass(turn, now); return true }
        apply(turn, all[(all.size * rng.nextInt(35) / 100).coerceAtMost(all.size - 1)], now); return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        fun tell(err: String): Boolean { if (err.isNotEmpty()) { note(seat, err) }; return true }
        return when (t) {
            "play" -> { val a = m.optJSONArray("tiles") ?: JSONArray(); tell(play(seat, (0 until minOf(7, a.length())).map { val o = a.getJSONObject(it); Lay(o.optInt("r", -1), o.optInt("c", -1), o.optString("l").uppercase().firstOrNull() ?: ' ', o.optBoolean("b")) }, now)) }
            "swap" -> tell(swap(seat, m.optString("tiles").take(7), now))
            "pass" -> pass(seat, now)
            "end" -> if (known.values.firstOrNull { it.on } === p) { finish(); true } else false
            else -> false
        }
    }
    /** A private message for one phone; shown until that player's next action. */
    val notes = HashMap<Int, String>()
    private fun note(seat: Int, s: String) { notes[seat] = s }
    override fun tick(now: Long): Boolean = if (auto(seats[turn], now) && now >= botAt) bot(now) else false
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("turn", turn).put("board", JSONArray(board.map { String(it) })).put("bag", bag.size).put("last", JSONArray(last.map { it.r * N + it.c })).put("lastText", lastText).put("first", empty)
            .put("counts", JSONArray(racks.map { it.size }))
        if (seat >= 0) { o.put("rack", racks[seat].joinToString("")).put("total", pts[seat]); notes.remove(seat)?.let { o.put("note", it) } }
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) { override fun hot() = 0xE0202C; override fun setup() {}; override fun frame(now: Long) {} }

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "SCRABBLE", 0xFFE0202C.toInt()) {
    private val g = h
    override val how = "2 to 4 players; computers can fill in"
    override val logoArt = "scrabble/logo.png"; override val logoBox = floatArrayOf(1500f, 140f, 1890f, 290f); override val toastY = -70f; override val top = 230f; override val howY = -200f
    override fun under(cv: Canvas, H: Float) { p.shader = LinearGradient(0f, 0f, 0f, H, 0xFF12307A.toInt(), 0xFF060E2A.toInt(), Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1920f, H, p); p.shader = null }
    private fun tile(cv: Canvas, l: Float, t: Float, s: Float, ch: Char, hot: Boolean) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0x66000000; r.set(l + 3f, t + 4f, l + s + 1f, t + s + 2f); cv.drawRoundRect(r, s * 0.14f, s * 0.14f, p)
        r.set(l + 2f, t + 2f, l + s - 2f, t + s - 2f); p.shader = LinearGradient(l, t, l + s, t + s, if (hot) 0xFFFFF0B0.toInt() else 0xFFF6E2B4.toInt(), if (hot) 0xFFF2C24A.toInt() else 0xFFD8B878.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, s * 0.14f, s * 0.14f, p); p.shader = null
        val up = ch.uppercaseChar(); if (up in 'A'..'Z') { text(cv, "$up", l + s * 0.46f, t + s * 0.48f, s * 0.66f, if (ch.isLowerCase()) 0xFF8A3A20.toInt() else 0xFF20160A.toInt(), Paint.Align.CENTER)
            if (!ch.isLowerCase()) text(cv, "${Hub.value(up)}", l + s * 0.8f, t + s * 0.78f, s * 0.24f, 0xFF20160A.toInt(), Paint.Align.CENTER) }
    }
    private fun wood(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, rad: Float) {
        p.style = Paint.Style.FILL; p.shader = null; p.color = 0x88000000.toInt(); r.set(l + 8f, t + 10f, rt + 8f, b + 10f); cv.drawRoundRect(r, rad, rad, p)
        r.set(l, t, rt, b); p.shader = LinearGradient(l, t, rt, b, intArrayOf(0xFFB07A44.toInt(), 0xFF7A4A22.toInt(), 0xFF9A6634.toInt(), 0xFF5E3616.toInt()), floatArrayOf(0f, 0.4f, 0.7f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, rad, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0x55FFE0B0; cv.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL
    }
    /** Returns the square size and the board's top-left corner. */
    private fun board(cv: Canvas, cell: (Int, Int) -> Char, last: Set<Int>, H: Float): FloatArray {
        val s = minOf(60f, (H - 196f) / 15f); val x0 = 960f - s * 7.5f; val y0 = 34f
        wood(cv, x0 - 26f, y0 - 26f, x0 + s * 15 + 26f, y0 + s * 15 + 26f, 16f); p.color = 0xFFD9D2C2.toInt(); r.set(x0 - 3f, y0 - 3f, x0 + s * 15 + 3f, y0 + s * 15 + 3f); cv.drawRect(r, p)
        for (rr in 0 until 15) for (c in 0 until 15) { val l = x0 + c * s; val t = y0 + rr * s; val pr = Hub.PREMIUM[rr][c]
            p.color = when (pr) { 'T' -> 0xFFD8323C.toInt(); 'D' -> 0xFFF08CA0.toInt(); 't' -> 0xFF2F7FE0.toInt(); 'd' -> 0xFF8CC8F0.toInt(); else -> 0xFFF4F0E6.toInt() }
            r.set(l + 1.5f, t + 1.5f, l + s - 1.5f, t + s - 1.5f); cv.drawRoundRect(r, 4f, 4f, p)
            val ch = cell(rr, c); if (ch != '.') tile(cv, l, t, s, ch, (rr * 15 + c) in last)
            else if (rr == 7 && c == 7) text(cv, "★", l + s / 2, t + s / 2, s * 0.6f, 0xFFFFFFFF.toInt(), Paint.Align.CENTER)
            else if (pr != '.') text(cv, when (pr) { 'T' -> "TW"; 'D' -> "DW"; 't' -> "TL"; else -> "DL" }, l + s / 2, t + s / 2, s * 0.34f, if (pr == 'd') 0xFF103050.toInt() else Color.WHITE, Paint.Align.CENTER) }
        return floatArrayOf(s, x0, y0)
    }
    /** The wooden rack under the board: tile backs for the player whose turn it is. */
    private fun rack(cv: Canvas, n: Int, H: Float, label: String) {
        val w = 74f; val l = 960f - 7 * w / 2 - 30f; val t = H - 128f; wood(cv, l, t + 34f, l + 7 * w + 60f, t + 104f, 12f)
        for (i in 0 until n) tile(cv, 960f - n * w / 2 + i * w, t - 4f, w - 4f, ' ', false)
        text(cv, label, 960f, t + 80f, 28f, 0xFFFFE9C0.toInt(), Paint.Align.CENTER, 500f)
    }
    private fun panel(cv: Canvas, t: Float, b: Float, title: String) { neon(cv, 1500f, t, 1890f, b, 22f, navy, 0xFFD8B878.toInt(), 3f); text(cv, title, 1695f, t + 36f, 30f, Color.WHITE, Paint.Align.CENTER) }
    private fun key(cv: Canvas, y0: Float) { var y = y0
        for ((c, n) in listOf(0xFFD8323C.toInt() to "TW  Triple word", 0xFFF08CA0.toInt() to "DW  Double word", 0xFF2F7FE0.toInt() to "TL  Triple letter", 0xFF8CC8F0.toInt() to "DL  Double letter")) { p.shader = null; p.color = c; r.set(1510f, y - 18f, 1546f, y + 18f); cv.drawRoundRect(r, 6f, 6f, p); text(cv, n, 1562f, y, 28f, Color.WHITE); y += 50f } }
    override fun lobby(cv: Canvas, H: Float) { super.lobby(cv, H); board(cv, { rr, c -> if (rr == 7 && c in 5..9) "GAMES"[c - 5] else if (c == 7 && rr in 6..11) "NMIGHT"[rr - 6] else '.' }, emptySet(), H); rack(cv, 7, H, "Tap a tile, then a square, on your phone"); key(cv, 330f) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        board(cv, { rr, c -> g.board[rr][c] }, g.last.map { it.r * 15 + it.c }.toSet(), H)
        val best = g.pts.maxOrNull() ?: 0
        g.seats.forEachIndexed { i, _ -> plate(cv, i, 30f, top + i * 120f, g.phase == 2 && g.turn == i, g.score(i), "${g.racks[i].size} tiles", best > 0 && g.pts[i] == best, 410f) }
        panel(cv, 310f, 470f, "Round ${g.plays / maxOf(1, g.seats.size) + 1}"); text(cv, "Tiles Left: ${g.bag.size}", 1695f, 420f, 40f, gold, Paint.Align.CENTER)
        panel(cv, 500f, 670f, "Last Play"); r.set(1524f, 566f, 1866f, 646f); p.shader = LinearGradient(0f, 566f, 0f, 646f, 0xFFFFF4D6.toInt(), 0xFFE8CF9A.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 14f, 14f, p); p.shader = null
        text(cv, g.lastText.ifEmpty { "No words yet" }, 1695f, 606f, 30f, ink, Paint.Align.CENTER, 320f); key(cv, 730f)
        if (g.phase == 2) rack(cv, g.racks[g.turn].size, H, "${g.seats[g.turn].name}'s turn")
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8322, 8323, 8324)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
