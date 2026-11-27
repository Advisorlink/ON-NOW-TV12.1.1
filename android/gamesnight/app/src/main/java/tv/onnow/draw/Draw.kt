package tv.onnow.draw

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

class Stroke(val color: Int, val width: Float) { val pts = ArrayList<Float>() }

/** Draw and guess: the drawer picks one of three words and draws it on their phone; everyone else types guesses. Faster guesses score more. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "draw", asset) {
    companion object {
        val INK = intArrayOf(0xFF14161E.toInt(), 0xFFE0202C.toInt(), 0xFF1F6FE0.toInt(), 0xFF1FA650.toInt(), 0xFFFF9A1F.toInt(), 0xFF8A4A20.toInt())
        const val DRAW_MS = 60000L
        val WORDS = ("apple banana bicycle bridge butterfly cactus camera candle castle caterpillar chair cheese cloud computer crown dinosaur dolphin dragon drum elephant envelope " +
            "fireworks flower football giraffe glasses guitar hammer hamburger helicopter igloo island jellyfish kangaroo kite ladder lighthouse lion mermaid monkey moon mountain mushroom octopus " +
            "owl palm tree parachute penguin piano pineapple pirate pizza rainbow robot rocket sandwich scarecrow scissors shark skateboard snail snowman spider star submarine sunflower sword " +
            "telescope tent tiger toothbrush tornado tractor train treasure trumpet turtle umbrella unicorn volcano waterfall whale windmill witch zebra anchor balloon bathtub beach bee bed bell " +
            "boat book bowtie bread broom bus cake carrot cat chicken clock cookie cow crab cup door duck ear egg eye fish flag fork frog ghost hat heart horse house ice cream key lamp leaf " +
            "lemon map mouse nose pencil pig rain ring shoe snake sock sun table tooth tree truck window").split(" ").let { w ->
                val out = ArrayList<String>(); var i = 0; while (i < w.size) { if (w[i] in listOf("palm", "ice") && i + 1 < w.size) { out += w[i] + " " + w[i + 1]; i += 2 } else { out += w[i]; i++ } }; out }
        fun norm(s: String) = s.lowercase().filter { it in 'a'..'z' }
    }
    override val maxPlayers = 8; override val opts = arrayOf("1 round", "2 rounds", "3 rounds"); override val optName = "Game length"
    val TEAMS = arrayOf("Blue Team", "Red Team", "Green Team", "Yellow Team")
    /** 0 get ready, 1 drawing, 2 time up. */
    var step = 0; var drawer = 0; var word = ""; var endsAt = 0L; var turnNo = 0; var ver = 0; var skips = 0; var gotNow = 0
    var teams = 2; var scores = IntArray(4); val strokes = ArrayList<Stroke>()
    private val used = HashSet<String>()
    fun team(seat: Int) = seat % teams
    fun rounds() = opt + 1

    override fun begin(now: Long) { teams = if (seats.size <= 5) 2 else if (seats.size <= 7) 3 else 4; scores = IntArray(4); turnNo = 0; drawer = 0; used.clear(); ready(now) }
    override fun score(seat: Int) = "${scores[team(seat)]}"
    private fun next() { strokes.clear(); ver++; val w = WORDS.filter { it !in used }.ifEmpty { used.clear(); WORDS }; word = w[rng.nextInt(w.size)]; used += word }
    private fun ready(now: Long) { step = 0; skips = 0; gotNow = 0; next(); endsAt = now + 20000 }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        if (seat != drawer) return false
        when (t) {
            "go" -> if (step == 0) { step = 1; endsAt = now + DRAW_MS; sound(4); return true }
            "got" -> if (step == 1) { scores[team(drawer)]++; gotNow++; say("${TEAMS[team(drawer)]} got ${word.uppercase()}!"); sound(4); next(); return true }
            "ungot" -> if (step == 1 && gotNow > 0) { scores[team(drawer)]--; gotNow--; say("Point removed"); sound(2); return true }
            "skip" -> if (step == 1 && skips < 2) { skips++; say("Skipped ${word.uppercase()}"); sound(2); next(); return true }
            "st" -> if (step == 1 && strokes.size < 400) { val s = Stroke(INK[m.optInt("c", 0).coerceIn(0, 5)], if (m.optInt("w", 0) == 1) 0.03f else 0.011f); add(s, m.optJSONArray("p")); strokes += s; ver++; onChange() }
            "pt" -> if (step == 1 && strokes.isNotEmpty()) { add(strokes.last(), m.optJSONArray("p")); ver++; onChange() }
            "undo" -> if (step == 1 && strokes.isNotEmpty()) { strokes.removeAt(strokes.size - 1); ver++; onChange() }
            "clear" -> if (step == 1) { strokes.clear(); ver++; onChange() }
        }
        return false
    }
    private fun add(s: Stroke, a: JSONArray?) { a ?: return; for (i in 0 until minOf(a.length(), 400)) if (s.pts.size < 4000) s.pts += a.optDouble(i, 0.0).toFloat().coerceIn(0f, 1f) }
    override fun tick(now: Long): Boolean {
        if (now < endsAt) return false
        when (step) {
            0 -> { step = 1; endsAt = now + DRAW_MS; sound(4) }
            1 -> { step = 2; endsAt = now + 4500; say("Time's up! The word was ${word.uppercase()}"); sound(2) }
            else -> { turnNo++
                if (turnNo >= seats.size * rounds()) { val top = scores.max(); val w = (0 until teams).filter { scores[it] == top }
                    for (i in seats.indices) if (team(i) in w && w.size == 1) seats[i].wins++
                    over(-1, if (w.size == 1) "${TEAMS[w[0]]} wins with $top!" else "It's a tie on $top!"); return true }
                drawer = turnNo % seats.size; ready(now) }
        }
        return true
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("drawer", drawer).put("left", maxOf(0, endsAt - now)).put("round", "${turnNo / seats.size + 1} of ${rounds()}").put("team", if (seat >= 0) team(seat) else -1).put("dteam", team(drawer))
            .put("teams", JSONArray(TEAMS.take(teams))).put("scores", JSONArray(scores.take(teams))).put("skips", 2 - skips).put("gotNow", gotNow)
        if (seat == drawer || step == 2) o.put("word", word)
        o.put("turnNo", turnNo % seats.size).put("turns", seats.size)
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var paper = 0; private var ver = -1
    private val bmp = Bitmap.createBitmap(800, 450, Bitmap.Config.RGB_565); private val cv = Canvas(bmp); private val pen = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    /** Looking straight at the paper: 353 screen pixels to one unit, with the middle of the screen at 0, 0. */
    override val tilt = 0.0; override val dist = 5f; override val lookY = 0f; override val lookZ = 0f
    override fun hot() = 0x2E9BFF
    override fun setup() { ver = -1; cv.drawColor(Color.WHITE); paper = tex(bmp, false, true) }
    override fun frame(now: Long) {
        if (g.ver != ver) {
            ver = g.ver; cv.drawColor(0xFFFDFBF4.toInt()); pen.style = Paint.Style.STROKE; pen.strokeCap = Paint.Cap.ROUND; pen.strokeJoin = Paint.Join.ROUND
            for (s in g.strokes) { pen.color = s.color; pen.strokeWidth = s.width * 800f; path.rewind()
                for (i in 0 until s.pts.size / 2) { val x = s.pts[i * 2] * 800f; val y = s.pts[i * 2 + 1] * 450f; if (i == 0) { path.moveTo(x, y); path.lineTo(x + 0.1f, y) } else path.lineTo(x, y) }
                cv.drawPath(path, pen) }
            retex(paper, bmp)
        }
        useFlat(false); flat(paper, 0.4529f, 0f, 2.768f, 1.557f, -0.184f, rx = 90f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "PICTIONARY", 0xFFFFB81F.toInt()) {
    private val g = h; private val tc = intArrayOf(0xFF2E9BFF.toInt(), 0xFFFF3EA5.toInt(), 0xFF3CD26E.toInt(), 0xFFFFC21F.toInt()); private val pa = android.graphics.Path()
    override val how = "2 to 8 players in teams. Guess out loud!"
    override val logoArt = "draw/logo.png"; override val logoBox = floatArrayOf(760f, 56f, 1480f, 276f); override val toastY = 984f; override val top = 330f
    override fun results() = (0 until g.teams).sortedByDescending { g.scores[it] }.map { g.TEAMS[it] to "${g.scores[it]}" }
    private fun people(cv: Canvas, x: Float, y: Float, c: Int) { p.color = c; cv.drawCircle(x - 9f, y - 8f, 8f, p); cv.drawCircle(x + 11f, y - 8f, 8f, p); r.set(x - 21f, y + 2f, x + 1f, y + 30f); cv.drawArc(r, 180f, 180f, true, p); r.set(x - 1f, y + 2f, x + 23f, y + 30f); cv.drawArc(r, 180f, 180f, true, p) }
    private fun frame(cv: Canvas, teams: Int, score: (Int) -> Int, names: (Int) -> String, hot: Int, ink: Int) {
        neon(cv, 60f, 330f, 520f, 416f + teams * 100f, 30f, navy, 0xFF4A66C8.toInt(), 3f); text(cv, "Team Scores", 96f, 376f, 36f)
        for (t in 0 until teams) { val y = 410f + t * 100f
            neon(cv, 80f, y, 500f, y + 84f, 22f, if (hot == t) 0xF0182878.toInt() else navy, if (hot == t) Color.WHITE else tc[t], if (hot == t) 5f else 4f); people(cv, 122f, y + 36f, tc[t])
            text(cv, g.TEAMS[t], 160f, y + (if (names(t).isEmpty()) 42f else 30f), 32f, Color.WHITE); text(cv, names(t), 160f, y + 62f, 19f, soft, max = 230f)
            r.set(410f, y + 14f, 484f, y + 70f); p.color = 0xFF050720.toInt(); cv.drawRoundRect(r, 16f, 16f, p); text(cv, "${score(t)}", 447f, y + 42f, 44f, Color.WHITE, Paint.Align.CENTER) }
        neon(cv, 600f, 306f, 1800f, 900f, 30f, 0, 0xFF6FB8FF.toInt(), 5f)
        neon(cv, 1650f, 336f, 1772f, 876f, 20f, navy, 0xFF4A66C8.toInt(), 2.5f); val x = 1711f
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE; p.strokeCap = Paint.Cap.ROUND
        cv.drawLine(x - 14f, 400f, x + 12f, 374f, p); cv.drawLine(x - 14f, 400f, x - 18f, 404f, p)
        cv.save(); cv.rotate(-35f, x, 462f); r.set(x - 18f, 452f, x + 18f, 472f); cv.drawRoundRect(r, 5f, 5f, p); cv.restore()
        r.set(x - 13f, 524f, x + 13f, 556f); cv.drawRoundRect(r, 4f, 4f, p); cv.drawLine(x - 18f, 518f, x + 18f, 518f, p); p.strokeCap = Paint.Cap.BUTT; p.style = Paint.Style.FILL
        Hub.INK.forEachIndexed { i, c -> val y = 606f + i * 48f; p.color = if (i == 0) Color.WHITE else c; cv.drawCircle(x, y, 17f, p); if (c == ink) { p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.WHITE; cv.drawCircle(x, y, 23f, p); p.style = Paint.Style.FILL } }
    }
    private fun prompt(cv: Canvas, s: String) {
        neon(cv, 700f, 928f, 1540f, 1040f, 54f, 0xFF0A1250.toInt(), 0xFF4FA8FF.toInt(), 5f); neon(cv, 960f, 876f, 1280f, 930f, 20f, 0xFF10226A.toInt(), 0xFF4FA8FF.toInt(), 3f)
        text(cv, "Current Prompt", 1120f, 903f, 28f, Color.WHITE, Paint.Align.CENTER); text(cv, s, 1120f, 986f, 68f, Color.WHITE, Paint.Align.CENTER, 780f)
    }
    private fun round(cv: Canvas, label: String, n: Int, at: Int) { neon(cv, 1560f, 170f, 1880f, 276f, 36f, navy, 0xFF4A66C8.toInt(), 3f); text(cv, label, 1720f, 206f, 28f, Color.WHITE, Paint.Align.CENTER)
        for (i in 0 until n) { p.color = if (i == at) 0xFF6FE0FF.toInt() else 0x55FFFFFF; cv.drawCircle(1720f - (n - 1) * 15f + i * 30f, 246f, if (i == at) 9f else 7f, p); if (i > 0) { p.color = 0x55FFFFFF; cv.drawRect(1720f - (n - 1) * 15f + i * 30f - 22f, 245f, 1720f - (n - 1) * 15f + i * 30f - 8f, 247f, p) } } }
    override fun lobby(cv: Canvas, H: Float) {
        val n = hub.lobby().size; val teams = if (n <= 5) 2 else if (n <= 7) 3 else 4
        frame(cv, teams, { 0 }, { t -> hub.lobby().filterIndexed { i, _ -> i % teams == t }.joinToString(", ") { it.name } }, -1, 0)
        round(cv, hub.opts[hub.opt], hub.opt + 1, -1); prompt(cv, if (n >= hub.minPlayers) "Press OK to play" else "Waiting for players")
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val t = g.team(g.drawer)
        frame(cv, g.teams, { g.scores[it] }, { k -> g.seats.indices.filter { g.team(it) == k }.joinToString(", ") { g.seats[it].name } }, if (g.phase == 2) t else -1, g.strokes.lastOrNull()?.color ?: Hub.INK[0])
        round(cv, "Round ${minOf(g.turnNo / g.seats.size + 1, g.rounds())} of ${g.rounds()}", g.seats.size, g.turnNo % g.seats.size)
        if (g.phase != 2) { prompt(cv, g.word.uppercase()); return }
        val who = g.seats[g.drawer].name; val left = maxOf(0L, g.endsAt - now) / 1000
        neon(cv, 1000f, 270f, 1240f, 350f, 40f, 0xFF0A1250.toInt(), if (g.step == 1 && left < 10) 0xFFFF6B6B.toInt() else 0xFF6FB8FF.toInt(), 5f)
        p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = Color.WHITE; cv.drawCircle(1052f, 312f, 17f, p); cv.drawLine(1052f, 312f, 1052f, 301f, p); cv.drawLine(1045f, 289f, 1059f, 289f, p); p.style = Paint.Style.FILL
        text(cv, if (g.step == 1) "0:${String.format("%02d", left)}" else "1:00", 1150f, 310f, 46f, Color.WHITE, Paint.Align.CENTER)
        text(cv, "$who draws for ${g.TEAMS[t]}" + (if (g.gotNow > 0) "  ·  +${g.gotNow} this turn" else ""), 290f, 450f + g.teams * 100f, 24f, tc[t], Paint.Align.CENTER, 450f)
        prompt(cv, if (g.step == 0) "Get ready…" else if (g.step == 1) g.word.map { if (it == ' ') "  " else "_" }.joinToString(" ") else g.word.uppercase())
        postInvalidateDelayed(250)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8182, 8183, 8184)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
