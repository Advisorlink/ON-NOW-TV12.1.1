package tv.onnow.wheel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Shader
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
        fun rows(s: String): List<String> { val out = ArrayList<String>(); var line = ""; for (w in s.split(" ")) { if (line.isNotEmpty() && line.length + 1 + w.length > 12) { out += line; line = w } else line = if (line.isEmpty()) w else "$line $w" }; if (line.isNotEmpty()) out += line; return out }
    }
    override val maxBots = 3; override val maxPlayers = 6; override val opts = arrayOf("3 rounds", "5 rounds"); override val optName = "Game length"
    var puzzle = ""; var cat = ""; val guessed = BooleanArray(26); var money = IntArray(0); var bank = IntArray(0)
    /** 0 choose, 1 spinning, 2 call a consonant, 3 solved. */
    var turn = 0; var step = 0; var idx = 0; var spinNo = 0; var until = 0L; var roundNo = 0
    private var botAt = 0L; private val used = HashSet<String>()
    val rounds get() = if (opt == 0) 3 else 5

    override fun begin(now: Long) { money = IntArray(seats.size); bank = IntArray(seats.size); roundNo = 0; turn = rng.nextInt(seats.size); used.clear(); deal(now) }
    fun cash(v: Int) = "$" + String.format("%,d", v)
    override fun score(seat: Int) = cash(bank.getOrElse(seat) { 0 } + money.getOrElse(seat) { 0 })
    private fun deal(now: Long) { val free = PUZZLES.filter { it[1] !in used }.ifEmpty { PUZZLES }; val p = free[rng.nextInt(free.size)]; cat = p[0]; puzzle = p[1]; used += puzzle; guessed.fill(false); money.fill(0); step = 0; botAt = now + 2000 }
    private fun has(c: Char) = guessed[c - 'A']
    fun left(vowels: Boolean) = puzzle.filter { it in 'A'..'Z' && !has(it) && (it in VOWELS) == vowels }.toSet()
    fun board(all: Boolean = step == 3) = puzzle.map { if (it !in 'A'..'Z' || all || has(it)) it else '_' }.joinToString("")
    private fun next(now: Long) { turn = (turn + 1) % seats.size; step = 0; botAt = now + 1500 }
    private fun done(now: Long) { val w = turn; val win = maxOf(money[w], 500); bank[w] += win; money.fill(0); step = 3; until = now + 5500; say("${seats[w].name} solved it and banks $$win!"); sound(3) }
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
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = if (t in listOf("next", "end", "reset")) host(p, t, now) else when (t) { "spin" -> spin(seat, now); "letter" -> letter(seat, m.optString("l").uppercase().firstOrNull() ?: ' ', now); "solve" -> solve(seat, m.optString("g").take(60), now); else -> false }
    /** The first phone in the room can skip a puzzle, end the game early or start it again. */
    private fun host(p: P, t: String, now: Long): Boolean {
        if (known.values.firstOrNull { it.on } !== p) return false
        when (t) { "next" -> { say("New puzzle"); deal(now) }; "reset" -> { say("Game restarted"); begin(now) }
            else -> { for (i in seats.indices) bank[i] += money[i]; money.fill(0); val w = seats.indices.maxByOrNull { bank[it] } ?: 0; over(w, "${seats[w].name} wins with ${cash(bank[w])}!") } }
        return true
    }
    override fun tick(now: Long): Boolean {
        val bot = auto(seats[turn], now)
        when (step) {
            1 -> { if (now < until) return false; val v = WEDGES[idx]
                if (v == -1) { money[turn] = 0; say("Bankrupt! ${seats[turn].name} loses this round's money"); sound(2); next(now) }
                else if (v == -2) { say("${seats[turn].name} loses a turn"); sound(2); next(now) } else { step = 2; until = now + 25000; botAt = now + 1500 }
                return true }
            3 -> { if (now < until) return false; roundNo++
                if (roundNo >= rounds) { val w = seats.indices.maxByOrNull { bank[it] } ?: 0; over(w, "${seats[w].name} wins with $${bank[w]}!") } else { turn = (turn + 1) % seats.size; deal(now) }
                return true }
            2 -> { if (bot && now >= botAt) return letter(turn, ORDER.first { !has(it) }, now); if (now >= until) { say("Too slow!"); next(now); return true } }
            0 -> if (bot && now >= botAt) { val hidden = left(false).size + left(true).size
                return if (hidden <= 2 || (left(false).isEmpty() && money[turn] < 250)) solve(turn, puzzle, now) else if (left(false).isNotEmpty()) spin(turn, now) else letter(turn, left(true).first(), now) }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("turn", turn).put("board", JSONArray(rows(board()))).put("cat", cat).put("used", (0..25).filter { guessed[it] }.map { 'A' + it }.joinToString(""))
            .put("total", if (seat >= 0) score(seat) else "").put("value", WEDGES[idx]).put("money", if (seat >= 0) money[seat] else 0).put("round", "${minOf(roundNo + 1, rounds)} of $rounds").put("cons", left(false).isNotEmpty())
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var wheel = 0; private var front = 0; private var spinNo = 0; private var from = 0f; private var to = 0f; private var at = 0L; private var ang = 97.5f
    private val cols = intArrayOf(0xFFFF3EA5.toInt(), 0xFF2E9BFF.toInt(), 0xFFFFD21F.toInt(), 0xFF9A5CFF.toInt(), 0xFF3CD26E.toInt(), 0xFFFF8C28.toInt(), 0xFF22C8D8.toInt(), 0xFFE03040.toInt())
    /** Looking straight at the stage: 353 screen pixels to one unit, with the middle of the screen at 0, 0. */
    override val tilt = 0.0; override val dist = 5f; override val lookY = 0f; override val lookZ = 0f
    override fun hot() = 0x7A3CFF
    override fun setup() {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val r = RectF(12f, 12f, 1012f, 1012f)
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); p.textAlign = Paint.Align.RIGHT
        for (i in 0 until 24) { val v = Hub.WEDGES[i]
            p.style = Paint.Style.FILL; p.color = if (v == -1) 0xFF101014.toInt() else if (v == -2) Color.WHITE else if (v == 2500) 0xFFE8E8F4.toInt() else cols[i % 8]; cv.drawArc(r, i * 15f, 15f, true, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFE9A0.toInt(); cv.drawArc(r, i * 15f, 15f, true, p)
            cv.save(); cv.rotate(i * 15f + 7.5f, 512f, 512f); p.style = Paint.Style.FILL; p.color = if (v == -1) Color.WHITE else 0xFF101020.toInt()
            p.textSize = if (v < 0) 42f else 64f; cv.drawText(if (v == -1) "BANKRUPT" else if (v == -2) "LOSE A TURN" else "$$v", 985f, 512f + p.textSize * 0.35f, p); cv.restore() }
        wheel = tex(b, true)
        val f = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val fc = Canvas(f); val c = 512f
        p.style = Paint.Style.STROKE; p.strokeWidth = 44f; p.shader = LinearGradient(0f, 0f, 1024f, 1024f, intArrayOf(0xFFFFE9A0.toInt(), 0xFFC8861A.toInt(), 0xFFFFD84A.toInt()), null, Shader.TileMode.CLAMP); fc.drawCircle(c, c, 474f, p)
        p.strokeWidth = 16f; fc.drawCircle(c, c, 150f, p); p.shader = null; p.style = Paint.Style.FILL
        p.color = Color.WHITE; for (k in 0 until 24) { val a = Math.PI * 2 * (k + 0.5) / 24; fc.drawCircle(c + 474f * Math.cos(a).toFloat(), c + 474f * Math.sin(a).toFloat(), 11f, p) }
        p.shader = LinearGradient(0f, 370f, 0f, 660f, 0xFF2A3CC0.toInt(), 0xFF0A0E3A.toInt(), Shader.TileMode.CLAMP); fc.drawCircle(c, c, 143f, p); p.shader = null
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC); p.textAlign = Paint.Align.CENTER; p.color = 0xFFFFD84A.toInt(); p.textSize = 54f; fc.drawText("WHEEL OF", c, c - 6f, p); fc.drawText("FORTUNE", c, c + 52f, p)
        val tri = Path(); tri.moveTo(c - 44f, 0f); tri.lineTo(c + 44f, 0f); tri.lineTo(c, 104f); tri.close(); p.color = 0xFFFFD84A.toInt(); fc.drawPath(tri, p); p.style = Paint.Style.STROKE; p.strokeWidth = 6f; p.color = 0xFF8A5A0A.toInt(); fc.drawPath(tri, p)
        front = tex(f, true)
    }
    override fun frame(now: Long) {
        if (g.spinNo != spinNo) { spinNo = g.spinNo; from = ang; val want = g.idx * 15f + 7.5f + 90f; to = from + 1080f + ((want - from) % 360f + 360f) % 360f; at = now }
        if (at > 0) { val t = ((now - at) / 4000f).coerceIn(0f, 1f); val e = 1f - (1f - t) * (1f - t) * (1f - t); ang = from + (to - from) * e }
        val x = 1.79f; val y = 0.03f; val d = 1.72f
        useFlat(); tint(0xFFB020, 0.5f + 0.12f * Math.sin(now / 500.0).toFloat()); flat(glow, x, -0.02f, d * 1.5f, d * 1.5f, y, rx = 90f)
        tint(0xFFFFFF, 1f); flat(wheel, x, 0f, d, d, y, rx = 90f, spin = ang); flat(front, x, 0.01f, d * 1.1f, d * 1.1f, y, rx = 90f)
        val k = (now / 160 % 24).toInt(); for (j in 0 until 24 step 3) { val a = Math.PI * 2 * ((j + k) % 24 + 0.5) / 24; tint(0xFFF2B0, 0.9f); flat(glow, x + d * 0.509f * Math.cos(a).toFloat(), 0.02f, 0.16f, 0.16f, y - d * 0.509f * Math.sin(a).toFloat(), rx = 90f) }
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "WHEEL OF FORTUNE", 0xFFB04DFF.toInt()) {
    private val g = h
    override val how = "2 to 6 players, computers optional"
    override val logoArt = "wheel/logo.png"; override val logoBox = floatArrayOf(690f, 50f, 1530f, 244f); override val toastY = 862f; override val top = 300f
    override fun results() = hub.seats.indices.sortedByDescending { g.bank[it] }.map { hub.seats[it].name to g.cash(g.bank[it]) }
    private fun cards(cv: Canvas, names: List<String>, hot: Int, live: Boolean) {
        val n = names.size; val w = if (n <= 3) 440f else (1840f - (n - 1) * 24f) / n; val gap = if (n <= 3) 50f else 24f; val x0 = if (n <= 3) 150f else 40f
        val best = if (live) g.bank.maxOrNull() ?: 0 else 0
        for (i in 0 until n) card(cv, i, x0 + i * (w + gap), 900f, w, 130f, hot == i, if (live) g.score(i) else "$0", names[i].uppercase(), lead = best > 0 && g.bank[i] == best)
    }
    private fun board(cv: Canvas, rows: List<String>) {
        val tw = 82f; val th = 98f; val x0 = 100f; val y0 = 300f
        neon(cv, x0 + tw - 22f, y0 - 22f, x0 + 13 * tw + 22f, y0 + 4 * th + 22f, 10f, 0xFF061A3A.toInt(), 0xFF6FE0FF.toInt(), 5f); neon(cv, x0 - 22f, y0 + th - 6f, x0 + 14 * tw + 22f, y0 + 3 * th + 6f, 10f, 0xFF061A3A.toInt(), 0xFF6FE0FF.toInt(), 5f)
        r.set(x0 + tw - 16f, y0 - 16f, x0 + 13 * tw + 16f, y0 + 4 * th + 16f); p.color = 0xFF061A3A.toInt(); cv.drawRect(r, p)
        for (j in 0 until 4) for (i in (if (j % 3 == 0) 1 else 0) until (if (j % 3 == 0) 13 else 14)) { r.set(x0 + i * tw + 4f, y0 + j * th + 4f, x0 + (i + 1) * tw - 4f, y0 + (j + 1) * th - 4f)
            p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, 0xFF14A0B0.toInt(), 0xFF0A4A64.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 6f, 6f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xFF3AD0E0.toInt(); cv.drawRoundRect(r, 6f, 6f, p); p.style = Paint.Style.FILL }
        val j0 = if (rows.size <= 2) 1 else 0
        rows.forEachIndexed { j, row -> val c0 = 1 + (12 - row.length) / 2
            row.forEachIndexed { i, ch -> if (ch != ' ') { r.set(x0 + (c0 + i) * tw + 4f, y0 + (j0 + j) * th + 4f, x0 + (c0 + i + 1) * tw - 4f, y0 + (j0 + j + 1) * th - 4f); p.color = Color.WHITE; cv.drawRoundRect(r, 6f, 6f, p)
                if (ch != '_') text(cv, "$ch", r.centerX(), r.centerY(), 70f, ink, Paint.Align.CENTER) } } }
    }
    private fun category(cv: Canvas, s: String) { neon(cv, 420f, 762f, 1160f, 826f, 32f, 0xFF16104A.toInt(), accent, 3f); r.set(424f, 766f, 690f, 822f); p.color = 0xFF4A22B0.toInt(); cv.drawRoundRect(r, 28f, 28f, p)
        text(cv, "CATEGORY", 557f, 794f, 30f, Color.WHITE, Paint.Align.CENTER); text(cv, s, 925f, 794f, 36f, Color.WHITE, Paint.Align.CENTER, 440f) }
    override fun lobby(cv: Canvas, H: Float) {
        board(cv, listOf("GAMES", "NIGHT")); category(cv, "PRESS OK TO PLAY")
        val names = hub.lobby().map { it.name } + List(hub.cpu()) { "Computer" }; cards(cv, names, -1, false)
        text(cv, if (names.size < hub.minPlayers) "Waiting for players. ◀ ▶ adds computer players" else "◀ ▶ Computers: ${hub.cpu()}    ▲ ▼ ${hub.opts[hub.opt]}", 790f, 862f, 28f, soft, Paint.Align.CENTER)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        board(cv, Hub.rows(g.board())); category(cv, g.cat); cards(cv, g.seats.map { it.name }, if (g.phase == 2 && g.step != 3) g.turn else -1, true)
        if (g.phase != 2) return
        val who = g.seats[g.turn].name; val v = Hub.WEDGES[g.idx]
        text(cv, when (g.step) { 0 -> "Round ${minOf(g.roundNo + 1, g.rounds)} of ${g.rounds}  ·  $who: spin, buy a vowel or solve"; 1 -> "$who spins the wheel…"; 2 -> "$$v a letter! $who, call a consonant"; else -> "Solved!" }, 790f, 862f, 28f, soft, Paint.Align.CENTER, 1300f)
        if (g.step == 1) postInvalidateDelayed(200)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8222, 8223, 8224)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
