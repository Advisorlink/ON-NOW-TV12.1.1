package tv.onnow.scatter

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

/** One letter, eight categories, two minutes. Unique answers that start with the letter score a point; the room votes out bad ones. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "scatter", asset) {
    companion object {
        const val LETTERS = "ABCDEFGHIJKLMNOPRSTW"; const val WRITE = 120000L; const val VOTE = 25000L
        val CATS = ("A Type of Food;A Movie Title;A Celebrity;A Country;Something in a Bathroom;A Sport;A Reason to Celebrate;A Type of Animal;A Boy's Name;A Girl's Name;A City;Something in a Kitchen;A TV Show;A Song Title;A Band or Singer;Something You Wear;" +
            "A Fruit or Vegetable;A Job;Something at the Beach;A Car Brand;Something in a School;A Drink;A Hobby;Something Cold;Something Hot;A Colour;A Cartoon Character;Something in a Garden;A Toy or Game;Something You Find in a Fridge;A Book Title;A Body Part;" +
            "Something Round;A Musical Instrument;Something in the Sky;A Superhero or Villain;Something at a Party;A Shop or Brand;Something Scary;A Dessert;Something You Plug In;A Bird;Something in a Handbag;A Famous Athlete;Something in an Office;A Pizza Topping;" +
            "A Tool;Something Sticky;A Fish or Sea Creature;A Type of Transport;Something You Do on Holiday;An Australian Town;A Word Ending in ING;Something Green;A Board or Card Game;Something in a Bedroom;A Lolly or Chocolate;A Flower or Plant;Something Loud;" +
            "A Video Game;Something Expensive;An Excuse for Being Late;A Thing You Shout;Something at a Zoo;A Breakfast Food;Something With Wheels;A Villain;A Type of Dance;Something in a Shed;A Pet Name;Something Soft;A School Subject;A Thing in Space;A Christmas Thing").split(";")
        fun norm(s: String) = s.uppercase().replace(Regex("^(THE|AN|A) +"), "").filter { it in 'A'..'Z' || it in '0'..'9' }
    }
    override val maxPlayers = 6; override val opts = arrayOf("3 rounds", "4 rounds", "5 rounds"); override val optName = "Game length"
    val rounds get() = opt + 3
    var roundNo = 0; var letter = 'S'; var cats = listOf<String>(); var ans = Array(0) { Array(8) { "" } }; var done = BooleanArray(0); var pts = IntArray(0); var gain = IntArray(0)
    /** 0 writing, 1 voting on one category, 2 the round's scores. */
    var step = 0; var ci = 0; var until = 0L; var rej = Array(0) { HashSet<Int>() }; private var sec = -1L; private val usedCats = HashSet<String>(); private var usedLetters = ""
    override fun score(seat: Int) = "${pts.getOrElse(seat) { 0 }}"
    override fun begin(now: Long) { pts = IntArray(seats.size); roundNo = 0; usedCats.clear(); usedLetters = ""; deal(now) }
    private fun deal(now: Long) {
        val free = LETTERS.filter { it !in usedLetters }.ifEmpty { LETTERS }; letter = free[rng.nextInt(free.length)]; usedLetters += letter
        val pool = CATS.filter { it !in usedCats }.let { if (it.size < 8) { usedCats.clear(); CATS } else it }.shuffled(rng); cats = pool.take(8); usedCats += cats
        ans = Array(seats.size) { Array(8) { "" } }; done = BooleanArray(seats.size); gain = IntArray(seats.size); step = 0; until = now + WRITE; sound(0)
    }
    fun starts(s: String) = norm(s).startsWith(letter)
    /** An answer counts when it starts with the letter and fewer than half of the other players reject it. */
    fun valid(s: Int, c: Int) = starts(ans[s][c]) && (if (c == ci && step == 1) rej[s].size * 2 <= seats.size - 1 || rej[s].isEmpty() else !bad[c][s])
    private var bad = Array(8) { BooleanArray(0) }
    fun unique(s: Int, c: Int) = seats.indices.none { it != s && starts(ans[it][c]) && !bad[c][it] && norm(ans[it][c]) == norm(ans[s][c]) }
    private fun vote(now: Long) { step = 1; rej = Array(seats.size) { HashSet<Int>() }; until = now + VOTE; sound(4) }
    private fun close(now: Long) {
        for (s in seats.indices) bad[ci][s] = !starts(ans[s][ci]) || (rej[s].isNotEmpty() && rej[s].size * 2 > seats.size - 1)
        for (s in seats.indices) if (!bad[ci][s] && unique(s, ci)) { pts[s]++; gain[s]++ }
        if (ci < 7) { ci++; vote(now) } else { step = 2; until = now + 8000; val best = seats.indices.maxByOrNull { gain[it] } ?: 0; say("${seats[best].name} takes the round with ${gain[best]}"); sound(3) }
    }
    private fun endWriting(now: Long) { bad = Array(8) { BooleanArray(seats.size) }; ci = 0; say("Pens down!"); vote(now) }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        val host = known.values.firstOrNull { it.on } === p
        when (t) {
            "ans" -> { if (step != 0 || done[seat]) return false; val i = m.optInt("i", -1); if (i !in 0..7) return false; val before = ans[seat][i].isBlank()
                ans[seat][i] = m.optString("v").replace(Regex("[\\p{Cntrl}<>]"), "").trim().take(28); return before != ans[seat][i].isBlank() }
            "done" -> { if (step != 0) return false; done[seat] = true; if (seats.indices.all { done[it] || !seats[it].on }) endWriting(now); return true }
            "rej" -> { val s = m.optInt("s", -1); if (step != 1 || s !in seats.indices || s == seat || !starts(ans[s][ci])) return false; if (!rej[s].add(seat)) rej[s].remove(seat); return true }
            "next" -> { if (!host) return false; if (step == 1) close(now) else if (step == 0) endWriting(now) else return false; return true }
            "end" -> { if (!host) return false; finish(); return true }
        }
        return false
    }
    private fun finish() { val w = seats.indices.maxByOrNull { pts[it] } ?: 0; over(w, "${seats[w].name} wins with ${pts[w]} points!") }
    override fun tick(now: Long): Boolean {
        when (step) {
            0 -> { if (autoAll) { for (s in seats.indices) for (c in 0..7) ans[s][c] = if (rng.nextInt(4) == 0) "" else "$letter word ${rng.nextInt(3)}"; endWriting(now); return true }
                if (now >= until) { endWriting(now); return true }; val s = (until - now) / 1000; if (s != sec) { sec = s; if (s <= 10 && s > 0) sound(1); return true } }
            1 -> if (now >= until || autoAll) { close(now); return true } else { val s = (until - now) / 1000; if (s != sec) { sec = s; return true } }
            2 -> if (now >= until) { roundNo++; if (roundNo >= rounds) finish() else deal(now); return true }
        }
        return false
    }
    fun left(now: Long) = maxOf(0L, (until - now + 999) / 1000)
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("letter", "$letter").put("cats", JSONArray(cats)).put("round", "${minOf(roundNo + 1, rounds)} of $rounds").put("left", left(now)).put("ci", ci).put("total", if (seat >= 0) pts[seat] else 0)
        if (seat >= 0) o.put("mine", JSONArray(ans[seat].toList())).put("done", done[seat])
        if (step == 1) o.put("list", JSONArray(seats.indices.map { s -> JSONObject().put("a", ans[s][ci]).put("ok", starts(ans[s][ci])).put("rej", rej[s].size).put("me", seat in rej[s]).put("out", rej[s].isNotEmpty() && rej[s].size * 2 > seats.size - 1) }))
        if (step == 2) o.put("gain", JSONArray(gain.toList()))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) { override fun hot() = 0xFF3EA5; override fun setup() {}; override fun frame(now: Long) {} }

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "SCATTERGORIES", 0xFFFF3EA5.toInt()) {
    private val g = h; private val bg = art("scatter/bg.jpg")
    override val how = "2 to 6 players, everyone on a phone"
    override val logoArt = "scatter/logo.png"; override val logoBox = floatArrayOf(410f, 10f, 980f, 236f); override val toastY = 290f; override val top = 330f; override val howY = -170f
    private val cols = intArrayOf(0xFF2E9BFF.toInt(), 0xFFFF3EA5.toInt(), 0xFF3CD26E.toInt(), 0xFFFFC21F.toInt(), 0xFFC86EFF.toInt(), 0xFFFF8C28.toInt())
    override fun under(cv: Canvas, H: Float) { bg?.let { r.set(0f, 0f, 1920f, H); p.shader = null; p.color = Color.WHITE; cv.drawBitmap(it, null, r, p) }; p.color = 0x44040616; cv.drawRect(0f, 0f, 1920f, H, p) }
    private fun head(cv: Canvas, letter: String, round: String, left: Long, total: Long) {
        text(cv, round, 700f, 268f, 40f, Color.WHITE, Paint.Align.CENTER)
        neon(cv, 1060f, 30f, 1300f, 270f, 40f, 0xF0102A8A.toInt(), 0xFF6FC0FF.toInt(), 5f); text(cv, "LETTER", 1180f, 70f, 34f, Color.WHITE, Paint.Align.CENTER)
        r.set(1110f, 100f, 1250f, 250f); p.shader = LinearGradient(0f, 100f, 0f, 250f, Color.WHITE, 0xFFB8D4FF.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 28f, 28f, p); p.shader = null; text(cv, letter, 1180f, 175f, 130f, 0xFF1038C0.toInt(), Paint.Align.CENTER)
        val cx = 1480f; val cy = 150f; p.style = Paint.Style.FILL; p.color = 0xE60A0A2A.toInt(); cv.drawCircle(cx, cy, 112f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 16f; p.color = 0xFF3A1A6A.toInt(); cv.drawCircle(cx, cy, 104f, p)
        p.color = if (left <= 10) 0xFFFF3040.toInt() else 0xFFFF3EA5.toInt(); r.set(cx - 104f, cy - 104f, cx + 104f, cy + 104f); cv.drawArc(r, -90f, 360f * left / maxOf(1L, total), false, p); p.style = Paint.Style.FILL
        text(cv, "${left / 60}:${String.format("%02d", left % 60)}", cx, cy, 72f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun grid(cv: Canvas, cats: List<String>, names: List<String>, cell: (Int, Int) -> Pair<String, Int>?, hotRow: Int) {
        val n = maxOf(1, names.size); val x0 = 950f; val w = 930f / n; val y0 = 414f; val rh = 72f
        neon(cv, 300f, 300f, 1900f, y0 + 8 * rh + 16f, 30f, 0xB3140A3A.toInt(), 0xFF8A5AFF.toInt(), 4f)
        r.set(320f, 318f, 900f, 392f); p.shader = LinearGradient(0f, 318f, 0f, 392f, 0xFFFFD84A.toInt(), 0xFFE89A10.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 22f, 22f, p); p.shader = null; text(cv, "CATEGORIES", 350f, 355f, 44f, ink)
        names.forEachIndexed { i, nm -> val cx = x0 + i * w + w / 2; r.set(x0 + i * w + 6f, 312f, x0 + (i + 1) * w - 6f, y0 + 8 * rh + 6f); p.color = (cols[i % 6] and 0xFFFFFF) or 0x33000000; cv.drawRoundRect(r, 20f, 20f, p)
            face(cv, hub.seats.getOrNull(i)?.av ?: i, cx - minOf(w / 2 - 44f, 70f), 360f, 34f, cols[i % 6], nm); text(cv, nm, cx + 30f, 360f, 30f, Color.WHITE, Paint.Align.CENTER, w - 110f) }
        for (c in 0 until 8) { val y = y0 + c * rh; val hot = c == hotRow
            r.set(320f, y + 6f, 930f, y + rh - 6f); p.shader = LinearGradient(320f, 0f, 930f, 0f, if (hot) 0xFFFFE9A0.toInt() else 0xFFF0F2FF.toInt(), if (hot) 0xFFFFC21F.toInt() else 0xFFB8BEEA.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 14f, 14f, p); p.shader = null
            p.color = 0xFFD0202C.toInt(); cv.drawCircle(356f, y + rh / 2, 26f, p); text(cv, "${c + 1}", 356f, y + rh / 2, 34f, Color.WHITE, Paint.Align.CENTER); text(cv, cats.getOrElse(c) { "" }, 396f, y + rh / 2, 34f, ink, max = 520f)
            for (i in names.indices) { val v = cell(i, c); r.set(x0 + i * w + 16f, y + 12f, x0 + (i + 1) * w - 16f, y + rh - 12f); p.color = if (v == null) 0x40FFFFFF else (cols[i % 6] and 0xFFFFFF) or 0xE6000000.toInt(); cv.drawRoundRect(r, 12f, 12f, p)
                if (v != null && v.first.isNotEmpty()) text(cv, v.first, x0 + i * w + w / 2, y + rh / 2, 28f, v.second, Paint.Align.CENTER, w - 44f) } }
    }
    override fun lobby(cv: Canvas, H: Float) { val names = hub.lobby().map { it.name }; head(cv, "S", "▲ ▼  ${hub.opts[hub.opt]}", 120, 120); grid(cv, Hub.CATS.take(8), names, { _, _ -> null }, -1)
        if (names.size >= hub.minPlayers) button(cv, 40f, 560f, 280f, 640f, "▶ OK to play", blue) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        head(cv, "${g.letter}", "ROUND ${minOf(g.roundNo + 1, g.rounds)} of ${g.rounds}", if (g.step == 2) 0 else g.left(now), if (g.step == 0) Hub.WRITE / 1000 else Hub.VOTE / 1000)
        grid(cv, g.cats, g.seats.map { it.name }, { s, c -> val a = g.ans[s][c]
            if (g.step == 0) (if (a.isBlank()) null else "" to 0) else if (c > g.ci && g.step == 1) (if (a.isBlank()) null else "" to 0)
            else if (a.isBlank()) "—" to 0xFFFFFFFF.toInt() else if (!g.valid(s, c)) "✗ $a" to 0xFF50101A.toInt() else if (!g.unique(s, c)) "= $a" to 0xFF3A3A4A.toInt() else a to 0xFF0A0E20.toInt() }, if (g.step == 1) g.ci else -1)
        g.seats.forEachIndexed { i, s -> val y = 330f + i * 112f; neon(cv, 30f, y, 280f, y + 98f, 26f, navy, cols[i % 6], 3.5f); text(cv, s.name, 155f, y + 30f, 28f, Color.WHITE, Paint.Align.CENTER, 220f)
            text(cv, "${g.pts[i]}" + (if (g.step == 0 && g.done[i]) "  ✓" else ""), 155f, y + 68f, 40f, gold, Paint.Align.CENTER) }
        text(cv, when (g.step) { 0 -> "Write your answers on your phone"; 1 -> "Vote: tap an answer on your phone if it should not count"; else -> "Round scores are in" }, 1100f, H - 30f, 28f, soft, Paint.Align.CENTER, 1500f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8302, 8303, 8304)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
