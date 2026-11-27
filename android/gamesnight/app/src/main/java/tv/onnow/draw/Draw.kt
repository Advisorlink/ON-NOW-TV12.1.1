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
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var paper = 0; private var ver = -1
    private val bmp = Bitmap.createBitmap(640, 480, Bitmap.Config.RGB_565); private val cv = Canvas(bmp); private val pen = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    override val tilt = 12.0; override val dist = 5.7f; override val lookY = 1.3f; override val lookZ = 0f
    override val felt = 0x2A1A5A
    override fun hot() = 0xB04DFF
    override fun setup() { ver = -1; cv.drawColor(Color.WHITE); paper = tex(bmp, false, true) }
    override fun frame(now: Long) {
        if (g.ver != ver) {
            ver = g.ver; cv.drawColor(0xFFFDFBF4.toInt()); pen.style = Paint.Style.STROKE; pen.strokeCap = Paint.Cap.ROUND; pen.strokeJoin = Paint.Join.ROUND
            for (s in g.strokes) { pen.color = s.color; pen.strokeWidth = s.width * 640f; path.rewind()
                for (i in 0 until s.pts.size / 2) { val x = s.pts[i * 2] * 640f; val y = s.pts[i * 2 + 1] * 480f; if (i == 0) { path.moveTo(x, y); path.lineTo(x + 0.1f, y) } else path.lineTo(x, y) }
                cv.drawPath(path, pen) }
            retex(paper, bmp)
        }
        useLit(); put(M.TRAY, felt, 0f, 0f, 0f, 1.25f, 1f, 0.5f, spec = 1f, rim = 0.7f)
        for (sx in intArrayOf(-1, 1)) put(M.ROD, 0x8A5A2A, sx * 1.2f, 0f, -0.2f, 0.09f, 2.75f, 0.09f)
        put(M.SLAB, 0x8A5A2A, 0f, 0.26f, -0.02f, 3.1f, 0.08f, 0.2f); put(M.SLAB, 0xC89A5A, 0f, 0.3f, -0.1f, 3.0f, 2.3f, 0.06f)
        useFlat(false); flat(paper, 0f, -0.06f, 2.88f, 2.16f, 1.45f, rx = 90f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "PICTIONARY", 0xFFFFB81F.toInt()) {
    private val g = h; private val tc = intArrayOf(0xFF2E9BFF.toInt(), 0xFFFF3EA5.toInt(), 0xFF3CD26E.toInt(), 0xFFFFC21F.toInt())
    override val how = "2 to 8 players in teams. Guess out loud!"
    override fun results() = (0 until g.teams).sortedByDescending { g.scores[it] }.map { g.TEAMS[it] to "${g.scores[it]}" }
    override fun game(cv: Canvas, H: Float, now: Long) {
        neon(cv, 40f, top, 440f, top + 70f + g.teams * 118f, 30f, navy, blue); text(cv, "Team Scores", 66f, top + 36f, 30f)
        for (t in 0 until g.teams) { val y = top + 66f + t * 118f; val hot = g.phase == 2 && g.team(g.drawer) == t
            neon(cv, 56f, y, 424f, y + 104f, 24f, if (hot) 0xF0142060.toInt() else navy, if (hot) Color.WHITE else tc[t], if (hot) 5f else 3.5f)
            text(cv, g.TEAMS[t], 78f, y + 34f, 30f, tc[t]); text(cv, "${g.scores[t]}", 404f, y + 44f, 48f, Color.WHITE, Paint.Align.RIGHT)
            text(cv, g.seats.indices.filter { g.team(it) == t }.joinToString(", ") { g.seats[it].name }, 78f, y + 76f, 20f, soft, max = 270f) }
        if (g.phase != 2) return
        val who = g.seats[g.drawer].name; val left = maxOf(0L, g.endsAt - now) / 1000; val t = g.team(g.drawer)
        neon(cv, 1500f, 150f, 1880f, 240f, 34f, navy, blue, 3f); text(cv, "Round ${g.turnNo / g.seats.size + 1} of ${g.rounds()}", 1690f, 180f, 26f, Color.WHITE, Paint.Align.CENTER)
        val n = g.seats.size; for (i in 0 until n) { p.color = if (i == g.turnNo % n) Color.WHITE else 0x55FFFFFF; cv.drawCircle(1690f - (n - 1) * 13f + i * 26f, 214f, 7f, p) }
        if (g.step == 1) { neon(cv, 850f, 150f, 1070f, 222f, 36f, 0xFF0A1250.toInt(), if (left < 10) 0xFFFF6B6B.toInt() else blue); text(cv, "⏱ 0:${String.format("%02d", left)}", 960f, 186f, 40f, Color.WHITE, Paint.Align.CENTER) }
        plate(cv, g.drawer, 1500f, 270f, true, sub = "Drawing for ${g.TEAMS[t]}", w = 380f, color = tc[t])
        if (g.gotNow > 0) text(cv, "+${g.gotNow} this turn", 1690f, 400f, 30f, green, Paint.Align.CENTER)
        neon(cv, 600f, H - 150f, 1320f, H - 66f, 42f, 0xFF0A1250.toInt(), tc[t], 5f)
        text(cv, if (g.step == 0) "$who, get ready to draw!" else if (g.step == 1) "${g.TEAMS[t]}: shout out your guesses!" else g.word.uppercase(), 960f, H - 108f, 38f, Color.WHITE, Paint.Align.CENTER, 680f)
        postInvalidateDelayed(250)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8182, 8183, 8184)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
