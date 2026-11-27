package tv.onnow.wheel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** Spin the wheel, call consonants for the wedge value, buy vowels for 250, solve the puzzle to bank your round money. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "wheel", asset) {
    companion object {
        /** -1 bankrupt, -2 lose a turn. */
        val WEDGES = intArrayOf(500, 600, 700, -1, 900, 300, 800, 550, -2, 650, 500, 900, 2500, -1, 600, 700, 300, 800, 400, 650, -2, 500, 450, 350)
        const val VOWELS = "AEIOU"; const val ORDER = "TNSRHLDCMPGBFYWKVXZJQ"
        val PUZZLES = ("FILM & TV|THE LION KING;FILM & TV|BACK TO THE FUTURE;FILM & TV|STRANGER THINGS;FILM & TV|THE WIZARD OF OZ;FILM & TV|FINDING NEMO;FILM & TV|JURASSIC PARK;FILM & TV|GAME OF THRONES;FILM & TV|HOME ALONE;" +
            "PHRASE|BETTER LATE THAN NEVER;PHRASE|A PIECE OF CAKE;PHRASE|BREAK THE ICE;PHRASE|ONCE IN A BLUE MOON;PHRASE|THE BEST OF BOTH WORLDS;PHRASE|PRACTICE MAKES PERFECT;PHRASE|ACTIONS SPEAK LOUDER THAN WORDS;PHRASE|EASY COME EASY GO;" +
            "PLACE|THE EIFFEL TOWER;PLACE|BUCKINGHAM PALACE;PLACE|THE GRAND CANYON;PLACE|SYDNEY OPERA HOUSE;PLACE|THE GREAT WALL OF CHINA;PLACE|NIAGARA FALLS;PLACE|TIMES SQUARE;PLACE|THE NORTH POLE;" +
            "FOOD & DRINK|FISH AND CHIPS;FOOD & DRINK|CHOCOLATE BROWNIE;FOOD & DRINK|SPAGHETTI BOLOGNESE;FOOD & DRINK|STRAWBERRY MILKSHAKE;FOOD & DRINK|CHEESE AND ONION CRISPS;FOOD & DRINK|ROAST CHICKEN DINNER;FOOD & DRINK|APPLE CRUMBLE;FOOD & DRINK|HOT BUTTERED TOAST;" +
            "THING|ELECTRIC GUITAR;THING|WASHING MACHINE;THING|BIRTHDAY PRESENT;THING|REMOTE CONTROL;THING|ROLLER COASTER;THING|TREASURE CHEST;THING|HOT AIR BALLOON;THING|MAGNIFYING GLASS;" +
            "MUSIC|DANCING QUEEN;MUSIC|BOHEMIAN RHAPSODY;MUSIC|HERE COMES THE SUN;MUSIC|SWEET CAROLINE;MUSIC|DRUM AND BASS;MUSIC|ROCK AND ROLL;MUSIC|YELLOW SUBMARINE;MUSIC|HAPPY BIRTHDAY TO YOU;" +
            "AROUND THE HOUSE|KITCHEN TABLE;AROUND THE HOUSE|FRONT DOOR KEYS;AROUND THE HOUSE|COMFY ARMCHAIR;AROUND THE HOUSE|BEDSIDE LAMP;AROUND THE HOUSE|GARDEN SHED;AROUND THE HOUSE|BATHROOM MIRROR").split(";").map { it.split("|") }
        fun norm(s: String) = s.uppercase().filter { it in 'A'..'Z' }
        /** Splits a phrase into rows of at most 13 characters. */
        fun rows(s: String): List<String> { val out = ArrayList<String>(); var line = ""; for (w in s.split(" ")) { if (line.isNotEmpty() && line.length + 1 + w.length > 13) { out += line; line = w } else line = if (line.isEmpty()) w else "$line $w" }; if (line.isNotEmpty()) out += line; return out }
    }
    override val maxBots = 3; override val maxPlayers = 6; override val opts = arrayOf("3 rounds", "5 rounds"); override val optName = "Game length"
    var puzzle = ""; var cat = ""; val guessed = BooleanArray(26); var money = IntArray(0); var bank = IntArray(0)
    /** 0 choose, 1 spinning, 2 call a consonant, 3 solved. */
    var turn = 0; var step = 0; var idx = 0; var spinNo = 0; var until = 0L; var roundNo = 0
    private var botAt = 0L; private val used = HashSet<String>()
    val rounds get() = if (opt == 0) 3 else 5

    override fun begin(now: Long) { money = IntArray(seats.size); bank = IntArray(seats.size); roundNo = 0; turn = rng.nextInt(seats.size); used.clear(); deal(now) }
    override fun score(seat: Int) = "£${bank.getOrElse(seat) { 0 } + money.getOrElse(seat) { 0 }}"
    private fun deal(now: Long) { val free = PUZZLES.filter { it[1] !in used }.ifEmpty { PUZZLES }; val p = free[rng.nextInt(free.size)]; cat = p[0]; puzzle = p[1]; used += puzzle; guessed.fill(false); money.fill(0); step = 0; botAt = now + 2000 }
    private fun has(c: Char) = guessed[c - 'A']
    fun left(vowels: Boolean) = puzzle.filter { it in 'A'..'Z' && !has(it) && (it in VOWELS) == vowels }.toSet()
    fun board(all: Boolean = step == 3) = puzzle.map { if (it !in 'A'..'Z' || all || has(it)) it else '_' }.joinToString("")
    private fun next(now: Long) { turn = (turn + 1) % seats.size; step = 0; botAt = now + 1500 }
    private fun done(now: Long) { val w = turn; val win = maxOf(money[w], 500); bank[w] += win; money.fill(0); step = 3; until = now + 5500; say("${seats[w].name} solved it and banks £$win!"); sound(3) }
    private fun call(c: Char, now: Long): Int { guessed[c - 'A'] = true; return puzzle.count { it == c } }

    fun spin(seat: Int, now: Long): Boolean { if (seat != turn || step != 0 || left(false).isEmpty()) return false; idx = rng.nextInt(24); spinNo++; step = 1; until = now + 4300; sound(0); return true }
    fun letter(seat: Int, c: Char, now: Long): Boolean {
        if (seat != turn || c !in 'A'..'Z' || has(c)) return false
        val vowel = c in VOWELS
        if (vowel) { if (step != 0 || money[turn] < 250) return false; money[turn] -= 250 } else if (step != 2) return false
        val n = call(c, now)
        if (n == 0) { say("No $c"); sound(2); next(now); return true }
        if (!vowel) money[turn] += WEDGES[idx] * n
        say(if (n == 1) "One $c" else "$n ${c}s"); sound(4)
        if (left(false).isEmpty() && left(true).isEmpty()) done(now) else { step = 0; botAt = now + 1700 }
        return true
    }
    fun solve(seat: Int, g: String, now: Long): Boolean {
        if (seat != turn || (step != 0 && step != 2) || g.isBlank()) return false
        if (norm(g) == norm(puzzle)) done(now) else { say("${seats[turn].name} guessed wrong"); sound(2); next(now) }
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = when (t) { "spin" -> spin(seat, now); "letter" -> letter(seat, m.optString("l").uppercase().firstOrNull() ?: ' ', now); "solve" -> solve(seat, m.optString("g").take(60), now); else -> false }
    override fun tick(now: Long): Boolean {
        val bot = auto(seats[turn], now)
        when (step) {
            1 -> { if (now < until) return false; val v = WEDGES[idx]
                if (v == -1) { money[turn] = 0; say("Bankrupt! ${seats[turn].name} loses this round's money"); sound(2); next(now) }
                else if (v == -2) { say("${seats[turn].name} loses a turn"); sound(2); next(now) } else { step = 2; until = now + 25000; botAt = now + 1500 }
                return true }
            3 -> { if (now < until) return false; roundNo++
                if (roundNo >= rounds) { val w = seats.indices.maxByOrNull { bank[it] } ?: 0; over(w, "${seats[w].name} wins with £${bank[w]}!") } else { turn = (turn + 1) % seats.size; deal(now) }
                return true }
            2 -> { if (bot && now >= botAt) return letter(turn, ORDER.first { !has(it) }, now); if (now >= until) { say("Too slow!"); next(now); return true } }
            0 -> if (bot && now >= botAt) { val hidden = left(false).size + left(true).size
                return if (hidden <= 2 || (left(false).isEmpty() && money[turn] < 250)) solve(turn, puzzle, now) else if (left(false).isNotEmpty()) spin(turn, now) else letter(turn, left(true).first(), now) }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("turn", turn).put("board", JSONArray(rows(board()))).put("cat", cat).put("used", (0..25).filter { guessed[it] }.map { 'A' + it }.joinToString(""))
            .put("value", WEDGES[idx]).put("money", if (seat >= 0) money[seat] else 0).put("round", "${minOf(roundNo + 1, rounds)} of $rounds").put("cons", left(false).isNotEmpty())
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var wheel = 0; private var spinNo = 0; private var from = 0f; private var to = 0f; private var at = 0L; private var ang = 0f
    private val cols = intArrayOf(0xFFFF3EA5.toInt(), 0xFF2E9BFF.toInt(), 0xFFFFC21F.toInt(), 0xFF9A5CFF.toInt(), 0xFF3CD26E.toInt(), 0xFFFF8C28.toInt(), 0xFF22C8D8.toInt(), 0xFFE03040.toInt())
    override val tilt = 60.0; override val lookX = -1.4f; override val lookZ = 0.0f; override val dist = 5.0f
    override fun hot() = 0xFFC21F
    override fun setup() {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val r = RectF(12f, 12f, 1012f, 1012f)
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.RIGHT
        for (i in 0 until 24) { val v = Hub.WEDGES[i]
            p.style = Paint.Style.FILL; p.color = if (v == -1) 0xFF101014.toInt() else if (v == -2) Color.WHITE else if (v == 2500) 0xFFE8E8F4.toInt() else cols[i % 8]; cv.drawArc(r, i * 15f, 15f, true, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFE9A0.toInt(); cv.drawArc(r, i * 15f, 15f, true, p)
            cv.save(); cv.rotate(i * 15f + 7.5f, 512f, 512f); p.style = Paint.Style.FILL; p.color = if (v == -1) Color.WHITE else 0xFF101020.toInt()
            p.textSize = if (v < 0) 40f else 58f; cv.drawText(if (v == -1) "BANKRUPT" else if (v == -2) "LOSE A TURN" else "£$v", 990f, 512f + p.textSize * 0.35f, p); cv.restore() }
        p.style = Paint.Style.FILL; p.color = 0xFF1A1450.toInt(); cv.drawCircle(512f, 512f, 150f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 14f; p.color = 0xFFFFC21F.toInt(); cv.drawCircle(512f, 512f, 150f, p); cv.drawCircle(512f, 512f, 500f, p)
        wheel = tex(b, true)
    }
    override fun frame(now: Long) {
        if (g.spinNo != spinNo) { spinNo = g.spinNo; from = ang; val want = g.idx * 15f + 7.5f - 90f; to = from + 720f + ((want - from) % 360f + 360f) % 360f; at = now }
        if (at > 0) { val t = ((now - at) / 4000f).coerceIn(0f, 1f); val e = 1f - (1f - t) * (1f - t) * (1f - t); ang = from + (to - from) * e }
        useLit()
        put(M.ROD, 0x140C3A, 0f, -0.16f, 0f, 2.7f, 0.16f, 2.7f, spec = 1f, rim = 0.8f)
        put(M.ROD, 0xC89A2A, 0f, 0f, 0f, 2.16f, 0.09f, 2.16f, spec = 1f, rim = 0.8f)
        useFlat(); flat(wheel, 0f, 0f, 2.06f, 2.06f, 0.092f, yaw = ang)
        tint(0xFFFFFF, 0.5f + 0.3f * Math.sin(now / 300.0).toFloat()); for (k in 0 until 16) { val a = Math.PI * 2 * k / 16; flat(glow, 1.055f * Math.cos(a).toFloat(), 1.055f * Math.sin(a).toFloat(), 0.09f, 0.09f, 0.095f) }
        useLit(); put(M.ROD, 0xFFC21F, 0f, 0.09f, 0f, 0.3f, 0.1f, 0.3f, spec = 1f, rim = 1f)
        put(M.WEDGE, 0xFFD84A, 0f, 0.14f, 0.98f, 0.26f, 0.06f, 0.26f, -60f, spec = 1f, rim = 1f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "WHEEL OF FORTUNE", 0xFFB04DFF.toInt()) {
    private val g = h
    override val how = "2 to 6 players, computers optional"
    override val titleX = 1000f
    override fun results() = hub.seats.indices.sortedByDescending { g.bank[it] }.map { hub.seats[it].name to "£${g.bank[it]}" }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val l = 40f; val tw = 66f; val th = 82f; val rows = Hub.rows(g.board()); val y0 = top + 26f + (4 - rows.size) * th / 2
        neon(cv, l, top, l + 13 * tw + 52f, top + 4 * th + 52f, 26f, 0xFF061A3A.toInt(), blue, 5f)
        for (j in 0 until 4) for (i in 0 until 13) { r.set(l + 26f + i * tw + 3f, top + 26f + j * th + 3f, l + 26f + (i + 1) * tw - 3f, top + 26f + (j + 1) * th - 3f); p.color = 0xFF0E6A78.toInt(); cv.drawRoundRect(r, 6f, 6f, p) }
        rows.forEachIndexed { j, row -> val x0 = l + 26f + (13 - row.length) / 2 * tw
            row.forEachIndexed { i, ch -> if (ch != ' ') { r.set(x0 + i * tw + 3f, y0 + j * th + 3f, x0 + (i + 1) * tw - 3f, y0 + (j + 1) * th - 3f); p.color = Color.WHITE; cv.drawRoundRect(r, 6f, 6f, p)
                if (ch != '_') text(cv, "$ch", x0 + (i + 0.5f) * tw, y0 + (j + 0.5f) * th, 56f, ink, Paint.Align.CENTER) } } }
        val cy = top + 4 * th + 76f
        neon(cv, l + 170f, cy, l + 910f, cy + 64f, 32f, 0xFF2A1470.toInt(), accent, 3f); text(cv, "CATEGORY", l + 200f, cy + 32f, 26f, soft); text(cv, g.cat, l + 630f, cy + 32f, 34f, Color.WHITE, Paint.Align.CENTER, 420f)
        text(cv, "Round ${minOf(g.roundNo + 1, g.rounds)} of ${g.rounds}", l + 26f, cy + 32f, 22f, soft)
        val n = g.seats.size; val w = minOf(360f, (1840f - (n - 1) * 20f) / n); val x0 = 40f
        val best = g.bank.maxOrNull() ?: 0
        for (i in 0 until n) plate(cv, i, x0 + i * (w + 20f), H - 126f, g.turn == i && g.phase == 2 && g.step != 3, "£${g.money[i]}", "Banked £${g.bank[i]}", best > 0 && g.bank[i] == best, w)
        if (g.phase != 2) return
        val who = g.seats[g.turn].name; val v = Hub.WEDGES[g.idx]
        val msg = when (g.step) { 0 -> "$who: spin, buy a vowel or solve"; 1 -> "$who spins the wheel…"; 2 -> "£$v a letter! $who, call a consonant"; else -> "Solved!" }
        neon(cv, 40f, cy + 90f, 950f, cy + 160f, 35f, navy, gold, 3f); text(cv, msg, 495f, cy + 125f, 28f, Color.WHITE, Paint.Align.CENTER, 860f)
        if (g.step == 1) postInvalidateDelayed(200)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8222, 8223, 8224)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
