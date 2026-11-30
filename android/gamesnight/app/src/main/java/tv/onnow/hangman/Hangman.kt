package tv.onnow.hangman

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** Take turns guessing letters. A right letter scores and you go again; a wrong one adds to the hangman and passes the turn. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "hangman", asset) {
    companion object {
        const val MAX = 6; const val FREQ = "ETAOINSRHDLUCMFYWGPBVKXQJZ"
        val WORDS = ("Movies|JURASSIC PARK;THE LION KING;FINDING NEMO;BACK TO THE FUTURE;HOME ALONE;TOY STORY;THE MATRIX;STAR WARS;FROZEN;TITANIC;JAWS;SHREK;GLADIATOR;TOP GUN;GHOSTBUSTERS;THE GODFATHER;MAD MAX;CROCODILE DUNDEE;HAPPY FEET;THE CASTLE;" +
            "Animals|KANGAROO;PLATYPUS;CROCODILE;ELEPHANT;GIRAFFE;KOOKABURRA;WOMBAT;DOLPHIN;PENGUIN;CHIMPANZEE;RHINOCEROS;HIPPOPOTAMUS;ECHIDNA;TASMANIAN DEVIL;GREAT WHITE SHARK;COCKATOO;OCTOPUS;BUTTERFLY;HEDGEHOG;KOALA;" +
            "Food|SPAGHETTI BOLOGNESE;MEAT PIE;SAUSAGE ROLL;PAVLOVA;LAMINGTON;FISH AND CHIPS;CHOCOLATE CAKE;PINEAPPLE;AVOCADO TOAST;CHICKEN PARMIGIANA;HAMBURGER;PANCAKES;ICE CREAM;VEGEMITE;FAIRY BREAD;BANANA BREAD;GARLIC PRAWNS;MASHED POTATO;DOUGHNUT;WATERMELON;" +
            "Places|SYDNEY OPERA HOUSE;GREAT BARRIER REEF;ULURU;EIFFEL TOWER;NEW YORK;GOLD COAST;BONDI BEACH;MELBOURNE;NEW ZEALAND;GRAND CANYON;LONDON BRIDGE;TASMANIA;HOLLYWOOD;MOUNT EVEREST;ANTARCTICA;DISNEYLAND;SINGAPORE;BRISBANE;NIAGARA FALLS;PARIS;" +
            "Sport|CRICKET;RUGBY LEAGUE;AUSSIE RULES;NETBALL;SWIMMING;BASKETBALL;TENNIS;SURFING;GYMNASTICS;TABLE TENNIS;MARATHON;SKATEBOARD;VOLLEYBALL;BADMINTON;ICE HOCKEY;SNOOKER;HORSE RACING;GOLF;BOXING;ROWING;" +
            "TV Shows|HOME AND AWAY;NEIGHBOURS;THE SIMPSONS;STRANGER THINGS;BLUEY;GAME OF THRONES;MASTERCHEF;FRIENDS;THE BLOCK;BREAKING BAD;DOCTOR WHO;SPONGEBOB SQUAREPANTS;THE OFFICE;PLAY SCHOOL;SURVIVOR;THE WIGGLES;SQUID GAME;BIG BROTHER;PEPPA PIG;SEINFELD;" +
            "Music|BOHEMIAN RHAPSODY;DANCING QUEEN;WATERLOO;THUNDERSTRUCK;DOWN UNDER;SWEET CAROLINE;ELECTRIC GUITAR;DRUM KIT;SAXOPHONE;ROCK AND ROLL;KARAOKE;DIDGERIDOO;HAPPY BIRTHDAY;PIANO;TRUMPET;UKULELE;HARMONICA;VIOLIN;MICROPHONE;ORCHESTRA;" +
            "Around the House|WASHING MACHINE;REMOTE CONTROL;FRYING PAN;TOOTHBRUSH;VACUUM CLEANER;BOOKSHELF;DISHWASHER;LAWN MOWER;CLOTHES LINE;MICROWAVE;FRONT DOOR;PILLOW;LETTERBOX;CEILING FAN;KETTLE;WARDROBE;DOORBELL;BLANKET;TOASTER;ARMCHAIR").split("|")
        /** Category to its words. */
        val CATS: List<Pair<String, List<String>>> = WORDS.drop(1).mapIndexed { i, s -> val parts = s.split(";"); val name = if (i == 0) WORDS[0] else WORDS[i].substringAfterLast(";"); name to (if (i == WORDS.size - 2) parts else parts.dropLast(1)) }
        fun clean(s: String) = s.uppercase().replace(Regex("[^A-Z ]"), "").replace(Regex(" +"), " ").trim()
        fun rows(s: String): List<String> { val out = ArrayList<String>(); var line = ""; for (w in s.split(" ")) { if (line.isNotEmpty() && line.length + 1 + w.length > 13) { out += line; line = w } else line = if (line.isEmpty()) w else "$line $w" }; if (line.isNotEmpty()) out += line; return out }
    }
    override val maxBots = 3; override val maxPlayers = 6; override val opts = arrayOf("Built-in", "Players set it"); override val optName = "Words"
    var word = ""; var cat = ""; val guessed = BooleanArray(26); var wrong = 0; var turn = 0; var roundNo = 0; var rounds = 5; var pts = IntArray(0)
    /** 0 guessing, 1 round over, 4 waiting for the setter's word. */
    var step = 0; var setter = -1; var until = 0L; private var botAt = 0L; private val used = HashSet<String>(); private var setters = emptyList<Int>(); var solved = false
    override fun score(seat: Int) = String.format("%,d", pts.getOrElse(seat) { 0 })
    override fun begin(now: Long) {
        pts = IntArray(seats.size); roundNo = 0; turn = rng.nextInt(seats.size); used.clear()
        setters = if (opt == 1) seats.indices.filter { !seats[it].bot } else emptyList(); rounds = if (opt == 1) maxOf(1, setters.size) else 5; deal(now)
    }
    private fun builtIn() { val all = CATS.flatMap { c -> c.second.map { c.first to it } }.filter { it.second !in used }; val p = all[rng.nextInt(all.size)]; cat = p.first; word = p.second; used += word }
    private fun deal(now: Long) {
        guessed.fill(false); wrong = 0; solved = false; word = ""; cat = ""
        if (opt == 1 && setters.isNotEmpty() && seats.size > 1) { setter = setters[roundNo % setters.size]; step = 4; until = now + 75000 } else { setter = -1; builtIn(); open(now) }
    }
    private fun open(now: Long) { step = 0; if (turn == setter) turn = (turn + 1) % seats.size; until = now + 30000; botAt = now + 1800 }
    fun setWord(seat: Int, w: String, c: String, now: Long): Boolean {
        if (step != 4 || seat != setter) return false
        val v = clean(w); if (v.count { it != ' ' } < 3 || v.length > 26 || v.split(" ").any { it.length > 13 }) { say("Use 3 to 26 letters, words up to 13 letters"); return true }
        word = v; cat = c.trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(20).ifBlank { "${seats[seat].name}'s word" }; open(now); return true
    }
    fun board(all: Boolean = step == 1) = word.map { if (it == ' ' || all || guessed[it - 'A']) it else '_' }.joinToString("")
    private fun pass(now: Long) { do turn = (turn + 1) % seats.size while (turn == setter && seats.size > 1); until = now + 30000; botAt = now + 1800 }
    private fun finish(now: Long) { step = 1; until = now + 6000 }
    fun letter(seat: Int, c: Char, now: Long): Boolean {
        if (step != 0 || seat != turn || c !in 'A'..'Z' || guessed[c - 'A']) return false
        guessed[c - 'A'] = true; val n = word.count { it == c }
        if (n == 0) { wrong++; sound(2)
            if (wrong >= MAX) { if (setter >= 0) pts[setter] += 500; say("Hanged! It was $word"); finish(now) } else { say("No $c"); pass(now) }
            return true }
        pts[seat] += 100 * n; sound(4)
        if (word.all { it == ' ' || guessed[it - 'A'] }) { pts[seat] += 500; solved = true; if (setter >= 0) pts[setter] += 100 * wrong; say("${seats[seat].name} finished the word! +500"); sound(3); finish(now) }
        else { say(if (n == 1) "One $c" else "$n ${c}s"); until = now + 30000; botAt = now + 1800 }
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "letter" -> letter(seat, m.optString("l").uppercase().firstOrNull() ?: ' ', now)
        "word" -> setWord(seat, m.optString("w").take(40), m.optString("c"), now)
        "skip" -> if (known.values.firstOrNull { it.on } === p && step == 0 && setter < 0) { say("New word"); guessed.fill(false); wrong = 0; builtIn(); open(now); true } else false
        "end" -> if (known.values.firstOrNull { it.on } === p) { end(); true } else false
        else -> false
    }
    private fun end() { val w = seats.indices.maxByOrNull { pts[it] } ?: 0; over(w, "${seats[w].name} wins with ${score(w)} points!") }
    override fun tick(now: Long): Boolean {
        when (step) {
            4 -> if (now >= until || auto(seats[setter], now)) { say("${seats[setter].name} took too long, so here is one of ours"); setter = -1; builtIn(); open(now); return true }
            1 -> if (now >= until) { roundNo++; if (roundNo >= rounds) end() else { pass(now); deal(now) }; return true }
            0 -> { if (auto(seats[turn], now) && now >= botAt) return letter(turn, FREQ.first { !guessed[it - 'A'] }, now)
                if (now >= until) { say("${seats[turn].name} ran out of time"); pass(now); return true } }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("turn", turn).put("board", org.json.JSONArray(rows(board()))).put("cat", cat).put("wrong", wrong).put("max", MAX).put("round", "${minOf(roundNo + 1, rounds)} / $rounds").put("setter", setter)
            .put("used", (0..25).filter { guessed[it] }.map { 'A' + it }.joinToString("")).put("bad", (0..25).filter { guessed[it] && ('A' + it) !in word }.map { 'A' + it }.joinToString("")).put("total", if (seat >= 0) score(seat) else "")
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) { override fun hot() = 0x2E9BFF; override fun setup() {}; override fun frame(now: Long) {} }

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "HANGMAN", 0xFF2E9BFF.toInt()) {
    private val g = h; private val bg = art("hangman/bg.jpg")
    override val how = "2 to 6 players; computers can fill in"
    override val logoArt = "hangman/logo.png"; override val logoBox = floatArrayOf(420f, 20f, 900f, 230f); override val toastY = -150f; override val top = 300f; override val howY = -320f
    override fun under(cv: Canvas, H: Float) { bg?.let { r.set(0f, 0f, 1920f, H); p.shader = null; p.color = Color.WHITE; cv.drawBitmap(it, null, r, p) }; p.color = 0x66040616; cv.drawRect(0f, 0f, 1920f, H, p) }
    private fun chalk(cv: Canvas, w: Float) { p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = 0xFFF2F2EC.toInt(); p.strokeCap = Paint.Cap.ROUND }
    private fun gallows(cv: Canvas, wrong: Int) {
        val x = 520f; val y = 330f; p.shader = null; p.style = Paint.Style.FILL
        fun beam(l: Float, t: Float, rt: Float, b: Float) { p.color = 0xFF4A2E18.toInt(); r.set(l + 6f, t + 6f, rt + 6f, b + 6f); cv.drawRoundRect(r, 6f, 6f, p); p.color = 0xFF8A5A30.toInt(); r.set(l, t, rt, b); cv.drawRoundRect(r, 6f, 6f, p); p.color = 0x33FFFFFF; r.set(l + 4f, t + 4f, rt - 4f, t + 10f); cv.drawRect(r, p) }
        beam(x - 30f, y + 520f, x + 330f, y + 566f); beam(x + 30f, y, x + 76f, y + 524f); beam(x, y, x + 300f, y + 44f)
        p.style = Paint.Style.STROKE; p.strokeWidth = 26f; p.color = 0xFF8A5A30.toInt(); cv.drawLine(x + 60f, y + 150f, x + 160f, y + 40f, p)
        p.strokeWidth = 7f; p.color = 0xFFC8A060.toInt(); cv.drawLine(x + 250f, y + 44f, x + 250f, y + 118f, p)
        val cx = x + 250f; chalk(cv, 8f)
        if (wrong > 0) cv.drawCircle(cx, y + 160f, 42f, p)
        if (wrong > 1) cv.drawLine(cx, y + 202f, cx, y + 340f, p)
        if (wrong > 2) cv.drawLine(cx, y + 236f, cx - 66f, y + 290f, p)
        if (wrong > 3) cv.drawLine(cx, y + 236f, cx + 66f, y + 290f, p)
        if (wrong > 4) cv.drawLine(cx, y + 340f, cx - 54f, y + 440f, p)
        if (wrong > 5) cv.drawLine(cx, y + 340f, cx + 54f, y + 440f, p)
        p.style = Paint.Style.FILL
    }
    private fun keys(cv: Canvas, used: (Char) -> Boolean, good: (Char) -> Boolean) {
        val rowsK = listOf("ABCDEFGHI", "JKLMNOPQR", "STUVWXYZ"); val s = 86f
        rowsK.forEachIndexed { j, row -> val x0 = 1400f - row.length * s / 2
            row.forEachIndexed { i, c -> val l = x0 + i * s; val t = 640f + j * s; val col = if (!used(c)) 0xFF1C4FB0.toInt() else if (good(c)) 0xFF1E9A3C.toInt() else 0xFFC0202C.toInt()
                neon(cv, l + 5f, t + 5f, l + s - 5f, t + s - 5f, 16f, col, if (!used(c)) 0xFF8FC4FF.toInt() else Color.WHITE, 3f); text(cv, "$c", l + s / 2, t + s / 2, 46f, Color.WHITE, Paint.Align.CENTER) } }
    }
    private fun wordRows(cv: Canvas, rows: List<String>) {
        val n = rows.maxOf { it.length }; val w = minOf(84f, 940f / n); val y0 = if (rows.size == 1) 440f else 400f
        rows.forEachIndexed { j, row -> val x0 = 1400f - row.length * w / 2; val y = y0 + j * 104f
            row.forEachIndexed { i, c -> if (c != ' ') { val cx = x0 + i * w + w / 2; if (c != '_') text(cv, "$c", cx, y, w * 0.86f, Color.WHITE, Paint.Align.CENTER)
                p.shader = null; p.style = Paint.Style.FILL; p.color = Color.WHITE; r.set(cx - w * 0.38f, y + 44f, cx + w * 0.38f, y + 51f); cv.drawRoundRect(r, 3f, 3f, p) } } }
    }
    private fun pill(cv: Canvas, a: String, b: String) { neon(cv, 1120f, 280f, 1680f, 350f, 22f, 0xE61A2038.toInt(), 0xFF8A94B8.toInt(), 3f); p.typeface = bold; p.textSize = 38f; val wa = p.measureText(a); val wb = p.measureText(b); val x = 1400f - (wa + wb) / 2
        text(cv, a, x, 315f, 38f, Color.WHITE); text(cv, b, x + wa, 315f, 38f, gold, max = 520f - wa) }
    private fun top(cv: Canvas, players: Int, round: String) { neon(cv, 1000f, 150f, 1880f, 226f, 26f, 0xE60A1A4A.toInt(), blue, 3f); text(cv, "Players: $players", 1200f, 188f, 38f, Color.WHITE, Paint.Align.CENTER); text(cv, "Round: $round", 1640f, 188f, 38f, gold, Paint.Align.CENTER) }
    override fun lobby(cv: Canvas, H: Float) { super.lobby(cv, H); gallows(cv, 3); top(cv, hub.lobby().size + hub.cpu(), "-"); pill(cv, "", "Guess the word, letter by letter"); wordRows(cv, listOf("GAMES", "NIGHT")) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val best = g.pts.maxOrNull() ?: 0
        g.seats.forEachIndexed { i, _ -> plate(cv, i, 40f, top + i * 110f, g.phase == 2 && g.step == 0 && g.turn == i, g.score(i), if (i == g.setter) "set the word" else "", best > 0 && g.pts[i] == best, 420f) }
        gallows(cv, g.wrong); top(cv, g.seats.size, "${minOf(g.roundNo + 1, g.rounds)} / ${g.rounds}")
        if (g.step == 4) { pill(cv, "", "${g.seats[g.setter].name} is choosing a word…"); keys(cv, { false }, { false }); return }
        pill(cv, "Category: ", g.cat); wordRows(cv, Hub.rows(g.board()))
        val bad = ('A'..'Z').filter { g.guessed[it - 'A'] && it !in g.word }
        text(cv, "Wrong Letters:", 1000f, 600f, 34f, soft); bad.forEachIndexed { i, c -> val cx = 1350f + i * 76f; p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFF8A1018.toInt(); cv.drawCircle(cx, 600f, 32f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFF5A64.toInt(); cv.drawCircle(cx, 600f, 32f, p); p.style = Paint.Style.FILL; text(cv, "$c", cx, 600f, 38f, Color.WHITE, Paint.Align.CENTER) }
        keys(cv, { g.guessed[it - 'A'] }, { it in g.word })
        if (g.phase == 2 && g.step == 0) text(cv, "${g.seats[g.turn].name}, pick a letter on your phone", 1400f, 930f, 30f, soft, Paint.Align.CENTER, 900f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8292, 8293, 8294)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
