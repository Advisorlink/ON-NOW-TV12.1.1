package tv.onnow.adult

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

/** A shuffled stack that deals itself again when it runs out. */
class Pile(private val fill: () -> List<String>) {
    private val q = ArrayList<String>()
    fun next(): String { if (q.isEmpty()) q.addAll(fill()); return if (q.isEmpty()) "" else q.removeAt(q.size - 1) }
}

/** Shared by the Adults Only games: the spice level, the card decks, the round clock and the points. */
abstract class AdultHub(port: Int, slug: String, asset: (String) -> InputStream?) : GameHub(port, slug, asset) {
    override val opts = arrayOf("Mild", "Wild", "Extreme"); override val optName = "Spice level"; override val maxPlayers = 8
    abstract val rounds: Int
    var pts = IntArray(0); var step = 0; var until = 0L; var roundNo = 0
    private var sec = -1L
    init { opt = 1 }
    override fun score(seat: Int) = "${pts.getOrElse(seat) { 0 }}"
    fun left(now: Long) = maxOf(0L, (until - now + 999) / 1000)
    fun isHost(p: P) = known.values.firstOrNull { it.on } === p
    /** Lines of assets/adult/name.txt are "level|text". Mild plays level 0, Wild levels 0 and 1, Extreme levels 1 and 2. */
    fun deck(name: String): List<String> {
        val want = if (opt == 0) 0..0 else if (opt == 1) 0..1 else 1..2
        return asset("adult/$name.txt")?.use { it.bufferedReader().readLines() }.orEmpty()
            .filter { it.length > 2 && it[1] == '|' && (it[0] - '0') in want }.map { it.substring(2).trim() }.shuffled(rng)
    }
    fun finish(what: String = "points") { val w = seats.indices.maxByOrNull { pts[it] } ?: 0; over(w, "${seats[w].name} wins with ${pts[w]} $what!") }
    /** True once a second while a clock runs, so the TV and the phones keep counting. */
    fun beat(now: Long): Boolean { val s = left(now); if (s != sec) { sec = s; if (s in 1..5) sound(1); return true }; return false }
    fun base(o: JSONObject, now: Long): JSONObject = o.put("step", step).put("left", left(now)).put("round", "${minOf(roundNo + 1, rounds)} of $rounds").put("level", opts[opt])
}

/** One prompt, everyone but the judge plays a card from their hand, and the judge picks the funniest. Cards Against Humanity and What Do You Meme? */
open class JudgeHub(port: Int, slug: String, asset: (String) -> InputStream?, private val prompts: String, private val answers: String, override val rounds: Int, val pics: Int = 0) : AdultHub(port, slug, asset) {
    companion object { const val HAND = 6; const val PLAY = 60000L; const val PICK = 45000L; const val SHOW = 7000L }
    override val minPlayers = 3
    var prompt = ""; var pic = -1; var judge = 0; var hands = Array(0) { ArrayList<String>() }; var played = arrayOfNulls<String>(0); var order = listOf<Int>(); var best = -1
    private var black = Pile { emptyList() }; private var white = Pile { emptyList() }; private val picsLeft = ArrayList<Int>()
    override fun begin(now: Long) {
        pts = IntArray(seats.size); roundNo = 0; judge = rng.nextInt(seats.size); black = Pile { deck(prompts) }; white = Pile { deck(answers) }
        hands = Array(seats.size) { ArrayList<String>() }; picsLeft.clear(); deal(now)
    }
    private fun deal(now: Long) {
        if (pics > 0) { if (picsLeft.isEmpty()) picsLeft.addAll((0 until pics).shuffled(rng)); pic = picsLeft.removeAt(picsLeft.size - 1) } else prompt = black.next()
        for (h in hands) while (h.size < HAND) h += white.next()
        played = arrayOfNulls(seats.size); order = emptyList(); best = -1; step = 0; until = now + PLAY; sound(4)
    }
    private fun reveal(now: Long) {
        for (s in seats.indices) if (s != judge && played[s] == null) played[s] = hands[s].removeAt(rng.nextInt(hands[s].size))
        order = seats.indices.filter { it != judge }.shuffled(rng); step = 1; until = now + PICK; sound(0)
    }
    private fun pick(i: Int, now: Long) { best = order[i]; pts[best]++; step = 2; until = now + SHOW; say("${seats[best].name} wins the round"); sound(3) }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        val i = m.optInt("i", -1)
        when (t) {
            "play" -> { if (step != 0 || seat == judge || played[seat] != null || i !in hands[seat].indices) return false
                played[seat] = hands[seat].removeAt(i); if (seats.indices.all { it == judge || played[it] != null }) reveal(now); return true }
            "pick" -> { if (step != 1 || seat != judge || i !in order.indices) return false; pick(i, now); return true }
            "end" -> { if (!isHost(p)) return false; finish(); return true }
        }
        return false
    }
    override fun tick(now: Long): Boolean {
        when (step) {
            0 -> if (autoAll || now >= until) { reveal(now); return true } else return beat(now)
            1 -> if (autoAll || now >= until) { pick(rng.nextInt(order.size), now); return true } else return beat(now)
            else -> if (now >= until) { roundNo++; if (roundNo >= rounds) finish() else { judge = (judge + 1) % seats.size; deal(now) }; return true }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        base(o, now).put("prompt", prompt).put("pic", pic).put("judge", judge).put("judgeName", seats[judge].name).put("sent", played.count { it != null }).put("need", seats.size - 1)
        if (seat >= 0) o.put("hand", JSONArray(hands[seat])).put("played", played[seat] != null).put("isJudge", seat == judge)
        if (step >= 1) o.put("cards", JSONArray(order.map { played[it] }))
        if (step == 2) o.put("best", order.indexOf(best)).put("bestName", seats[best].name)
    }
}

/** The 3D lounge table every Adults Only game is played on: cards and props are real objects on it. */
abstract class Stage(ctx: Context, h: AdultHub) : Scene(ctx, h) {
    override val tilt = 30.0; override val dist = 6.4f; override val lookY = 0.62f; override val lookZ = 0f; override val lookX = -0.5f
    override val bgTint = floatArrayOf(0.8f, 0.72f, 0.85f); override val backdrop = "adult/bg.jpg"
    override fun hot() = 0xFF2D46
    val red = 0xFFFF2D46.toInt(); val purple = 0xFFB04DFF.toInt(); val dark = 0xFF14060E.toInt()
    private val ids = IntArray(16); private val keys = arrayOfNulls<String>(16)
    private val q = Paint(Paint.ANTI_ALIAS_FLAG); private val bold = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD); private val box = android.graphics.RectF()
    override fun setup() { ids.fill(0); keys.fill(null) }
    /** A card face: rounded and outlined, with the text wrapped and sized to fit. */
    fun face(text: String, w: Int, h: Int, bg: Int, fg: Int, line: Int, head: String = "", centre: Boolean = false): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(b)
        box.set(5f, 5f, w - 5f, h - 5f); q.shader = null; q.style = Paint.Style.FILL; q.color = bg; cv.drawRoundRect(box, 30f, 30f, q)
        q.style = Paint.Style.STROKE; q.strokeWidth = 9f; q.color = line; cv.drawRoundRect(box, 30f, 30f, q); q.style = Paint.Style.FILL; q.typeface = bold
        q.textAlign = if (centre) Paint.Align.CENTER else Paint.Align.LEFT; val x = if (centre) w / 2f else 34f; var top = 30f
        if (head.isNotEmpty()) { q.textSize = minOf(h * 0.1f, 44f); q.color = line; cv.drawText(head, x, top + q.textSize, q); top += q.textSize * 1.6f }
        var size = if (head.isEmpty() && centre) h * 0.5f else h * 0.2f; var lines: List<String>
        while (true) { q.textSize = size; val out = ArrayList<String>(); var cur = ""
            for (word in text.split(" ")) { val t = if (cur.isEmpty()) word else "$cur $word"; if (q.measureText(t) > w - 68f && cur.isNotEmpty()) { out += cur; cur = word } else cur = t }
            if (cur.isNotEmpty()) out += cur; lines = out
            if (size < 16f || lines.size * size * 1.2f <= h - top - 30f && lines.all { q.measureText(it) <= w - 60f }) break; size *= 0.92f }
        q.color = fg; val y0 = if (centre) top + (h - top - 30f - lines.size * size * 1.2f) / 2 else top
        lines.forEachIndexed { i, s -> cv.drawText(s, x, y0 + size + i * size * 1.2f, q) }
        return b
    }
    /** The texture in slot i, redrawn only when its key changes. */
    fun slot(i: Int, key: String, make: () -> Bitmap): Int {
        if (keys[i] != key) { val b = make(); if (ids[i] == 0) ids[i] = tex(b, false) else { retex(ids[i], b); if (rec == null) b.recycle() }; keys[i] = key }
        return ids[i]
    }
    /** A card standing on the table and leaning back. */
    fun stand(t: Int, x: Float, z: Float, w: Float, h: Float, lean: Float = 70f, a: Float = 1f) { tint(0xFFFFFF, a); flat(t, x, z, w, h, h / 2 * kotlin.math.sin(Math.toRadians(lean.toDouble())).toFloat() + 0.01f, rx = lean) }
    fun floor(now: Long) {
        useLit(); put(M.DISC, 0x1A0812, 0f, -0.09f, 0f, 4.6f, 0.25f, 4.6f, spec = 1f, rim = 1f); put(M.DISC, 0xFF2D46, 0f, -0.24f, 0f, 4.8f, 0.2f, 4.8f, spec = 1f, rim = 1f)
        useFlat(); tint(0xB04DFF, 0.26f + 0.06f * kotlin.math.sin(now / 600.0).toFloat()); flat(glow, 0f, 0f, 4.2f, 4.2f, 0.02f); tint(0xFFFFFF, 1f)
    }
    /** A party cup; call between useLit() and useFlat(). */
    fun cup(x: Float, z: Float, s: Float = 1f, rgb: Int = 0xE0182C, down: Boolean = false) {
        if (down) put(M.ROD, rgb, x, 0.1f * s, z, 0.2f * s, 0.3f * s, 0.2f * s, yaw = 40f, rx = 90f, spec = 1f, rim = 0.8f)
        else { put(M.ROD, rgb, x, 0f, z, 0.2f * s, 0.3f * s, 0.2f * s, spec = 1f, rim = 0.8f); put(M.DISC, 0xF4F0F0, x, 0.29f * s, z, 0.22f * s, 0.05f, 0.22f * s, spec = 1f, rim = 0.6f) }
    }
    /** What sits on the table while the lobby waits. */
    fun idle() { useLit(); cup(-1.3f, 0.5f, 1.3f); cup(-0.95f, 0.85f, 1.3f); cup(1.2f, 0.6f, 1.3f, down = true); useFlat()
        val t = slot(15, "back") { face("18+", 300, 400, dark, Color.WHITE, red, centre = true) }; for (i in -1..1) flat(t, i * 0.5f, 0.3f + kotlin.math.abs(i) * 0.12f, 0.6f, 0.8f, 0.01f + (i + 1) * 0.004f, yaw = -i * 16f) }
}

/** Cards Against Humanity and What Do You Meme?: the prompt stands at the back and the answers line up in front of it. */
class JudgeTable(ctx: Context, private val g: JudgeHub) : Stage(ctx, g) {
    override fun frame(now: Long) {
        floor(now); if (g.phase == 0 || g.seats.isEmpty()) { idle(); return }
        useLit(); cup(-2.0f, -0.2f, 1.2f); cup(2.0f, 0.1f, 1.2f, 0xB04DFF); useFlat()
        val top = if (g.pics > 0) slot(0, "p${g.pic}") { hub.asset("meme/m${g.pic}.jpg")!!.use { android.graphics.BitmapFactory.decodeStream(it) } } else slot(0, g.prompt) { face(g.prompt, 800, 500, 0xFF050505.toInt(), Color.WHITE, red, "FILL THE BLANK") }
        if (g.pics > 0) stand(slot(14, "frame") { face("", 64, 64, 0xFF000000.toInt(), 0, purple) }, -0.55f, -1.02f, 2.16f, 1.46f)
        stand(top, -0.55f, -1.0f, 2.04f, if (g.pics > 0) 1.37f else 1.28f)
        val n = g.seats.size - 1; val w = minOf(0.74f, 4.0f / n - 0.06f); val h = w * 1.25f; val back = slot(13, "back") { face("?", 300, 375, dark, red, red, centre = true) }
        for (i in 0 until n) { val x = (i - (n - 1) / 2f) * (w + 0.06f); val seat = g.order.getOrNull(i)
            if (seat == null) { if (i < g.played.count { it != null }) stand(back, x, 0.95f, w, h, 62f) }
            else { val win = g.step == 2 && seat == g.best; val s = g.played[seat].orEmpty() + (if (g.step == 2) "|" + g.seats[seat].name + win else "")
                stand(slot(1 + i, s) { face(g.played[seat].orEmpty(), 400, 500, Color.WHITE, 0xFF14161E.toInt(), if (win) 0xFFFFC21F.toInt() else red, if (g.step == 2) g.seats[seat].name.uppercase() else "") }, x, if (win) 0.8f else 0.95f, if (win) w * 1.12f else w, if (win) h * 1.12f else h, 62f, if (g.step == 2 && !win) 0.55f else 1f) } }
        tint(0xFFFFFF, 1f)
    }
}

/** The red and purple TV look of the Adults Only games: backdrop, 18+ badge, round box, player column and clock. */
abstract class AdultHud(ctx: Context, h: AdultHub, title: String, slug: String) : Overlay(ctx, h, title, 0xFFFF2D46.toInt()) {
    private val a = h
    val red = 0xFFFF2D46.toInt(); val purple = 0xFFB04DFF.toInt(); val dark = 0xEB16060F.toInt(); val rose = 0xFFFFC2CC.toInt()
    override val logoArt = "$slug/logo.png"; override val logoBox = floatArrayOf(760f, 14f, 1160f, 250f); override val top = 270f; override val toastY = -44f; override val howY = -200f
    override val how = "18+ only. Everyone plays on a phone"
    override fun under(cv: Canvas, H: Float) { p.shader = android.graphics.LinearGradient(0f, 0f, 0f, 300f, 0xB3080206.toInt(), 0, android.graphics.Shader.TileMode.CLAMP); cv.drawRect(0f, 0f, 1920f, 300f, p); p.shader = null }
    fun badge(cv: Canvas, cx: Float, cy: Float, rad: Float) {
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0xF01A0408.toInt(); cv.drawCircle(cx, cy, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.3f; p.color = 0x44FF2D46; cv.drawCircle(cx, cy, rad, p); p.strokeWidth = rad * 0.09f; p.color = red; cv.drawCircle(cx, cy, rad, p); p.style = Paint.Style.FILL
        text(cv, "18+", cx, cy - rad * 0.2f, rad * 0.62f, Color.WHITE, Paint.Align.CENTER); text(cv, "ADULTS", cx, cy + rad * 0.26f, rad * 0.22f, Color.WHITE, Paint.Align.CENTER); text(cv, "ONLY", cx, cy + rad * 0.5f, rad * 0.22f, Color.WHITE, Paint.Align.CENTER)
    }
    fun roster(cv: Canvas, hot: (Int) -> Boolean, sub: (Int) -> String = { "" }) {
        val lead = a.pts.maxOrNull() ?: 0
        hub.seats.indices.forEach { i -> plate(cv, i, 30f, 270f + i * 100f, hot(i), "${a.pts.getOrElse(i) { 0 }}", sub(i), lead > 0 && a.pts[i] == lead, 390f, color = if (i % 2 == 0) red else purple) }
    }
    fun clock(cv: Canvas, cx: Float, cy: Float, rad: Float, left: Long, total: Long, label: String = "") {
        p.shader = null; p.style = Paint.Style.FILL; p.color = 0xF0100408.toInt(); cv.drawCircle(cx, cy, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = rad * 0.14f; p.color = 0xFF3A1030.toInt(); cv.drawCircle(cx, cy, rad * 0.9f, p)
        p.color = if (left <= 5) Color.WHITE else red; r.set(cx - rad * 0.9f, cy - rad * 0.9f, cx + rad * 0.9f, cy + rad * 0.9f); cv.drawArc(r, -90f, 360f * left / maxOf(1L, total), false, p); p.style = Paint.Style.FILL
        text(cv, "$left", cx, cy - (if (label.isEmpty()) 0f else rad * 0.14f), rad * 0.8f, Color.WHITE, Paint.Align.CENTER); if (label.isNotEmpty()) text(cv, label, cx, cy + rad * 0.44f, rad * 0.17f, rose, Paint.Align.CENTER, rad * 1.5f)
    }
    fun panel(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, line: Int = red, fill: Int = dark) = neon(cv, l, t, rt, b, 34f, fill, line, 5f)
    /** A white answer card with its text wrapped inside. */
    fun paper(cv: Canvas, l: Float, t: Float, w: Float, h: Float, s: String, hot: Boolean) {
        r.set(l, t, l + w, t + h); p.shader = null; p.style = Paint.Style.FILL; p.color = if (s.isEmpty()) 0xFF2A0A18.toInt() else Color.WHITE; cv.drawRoundRect(r, 22f, 22f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = if (hot) 10f else 3f; p.color = if (hot) red else 0x66FF2D46; cv.drawRoundRect(r, 22f, 22f, p); p.style = Paint.Style.FILL
        if (s.isNotEmpty()) wrap(cv, s, l + 20f, t + 44f, if (w > 300f) 34f else if (w > 230f) 28f else 23f, w - 40f, ink, Paint.Align.LEFT) else text(cv, "?", l + w / 2, t + h / 2, 90f, 0x66FFFFFF, Paint.Align.CENTER)
    }
    override fun lobby(cv: Canvas, H: Float) { super.lobby(cv, H); badge(cv, 1310f, 130f, 78f) }
    final override fun game(cv: Canvas, H: Float, now: Long) {
        badge(cv, 1310f, 130f, 78f)
        neon(cv, 1500f, 150f, 1890f, 250f, 26f, dark, purple, 4f); text(cv, "ROUND", 1590f, 200f, 30f, rose, Paint.Align.CENTER); text(cv, "${minOf(a.roundNo + 1, a.rounds)} of ${a.rounds}", 1760f, 200f, 46f, Color.WHITE, Paint.Align.CENTER)
        neon(cv, 480f, 150f, 740f, 250f, 26f, dark, red, 4f); text(cv, "SPICE", 610f, 180f, 24f, rose, Paint.Align.CENTER); text(cv, a.opts[a.opt].uppercase(), 610f, 222f, 38f, Color.WHITE, Paint.Align.CENTER)
        play(cv, H, now)
    }
    abstract fun play(cv: Canvas, H: Float, now: Long)
}

class JudgeHud(ctx: Context, h: JudgeHub, title: String, slug: String) : AdultHud(ctx, h, title, slug) {
    private val g = h
    override fun play(cv: Canvas, H: Float, now: Long) {
        roster(cv, { it == g.judge }, { if (it == g.judge) "Judge" else if (g.step == 0 && g.played.getOrNull(it) != null) "Card played" else "" })
        if (g.step < 2) clock(cv, 1740f, 430f, 120f, g.left(now), (if (g.step == 0) JudgeHub.PLAY else JudgeHub.PICK) / 1000, if (g.step == 0) "PLAY A CARD" else "JUDGE PICKS")
        else { panel(cv, 1540f, 330f, 1890f, 540f, gold); text(cv, "WINNER", 1715f, 376f, 32f, gold, Paint.Align.CENTER); text(cv, g.seats[g.best].name, 1715f, 436f, 52f, Color.WHITE, Paint.Align.CENTER, 320f); text(cv, "+1 point", 1715f, 500f, 30f, rose, Paint.Align.CENTER) }
        val n = g.seats.size - 1
        text(cv, when (g.step) { 0 -> "Play your best card on your phone: ${g.played.count { it != null }} of $n in"; 1 -> "REVEALING ANSWERS…  ${g.seats[g.judge].name} picks the winner"; else -> "${g.seats[g.best].name} wins the round!" }, 1175f, H - 50f, 38f, if (g.step == 2) gold else rose, Paint.Align.CENTER, 1380f)
    }
}
