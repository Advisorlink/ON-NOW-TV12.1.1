package tv.onnow.bingo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream
import kotlin.math.cos
import kotlin.math.sin

/** 75-ball bingo: a ball is called every few seconds, players dab their own card and shout Bingo when the pattern is complete. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "bingo", asset) {
    companion object {
        val PAT = arrayOf("One Line", "Four Corners", "Full House"); val COL = intArrayOf(0xE8202E, 0x1E6CF0, 0xF2B41A, 0x1FA84A, 0x8A3CE0)
        val LINES: List<IntArray> = (0..4).map { r -> IntArray(5) { r * 5 + it } } + (0..4).map { c -> IntArray(5) { it * 5 + c } } + listOf(IntArray(5) { it * 6 }, IntArray(5) { 4 + it * 4 })
        fun letter(n: Int) = "BINGO"[(n - 1) / 15]
        fun card(rng: java.util.Random) = IntArray(25).also { c -> for (col in 0..4) { val nums = (col * 15 + 1..col * 15 + 15).shuffled(rng); for (r in 0..4) c[r * 5 + col] = nums[r] }; c[12] = 0 }
        fun has(mark: (Int) -> Boolean, pat: Int) = when (pat) { 0 -> LINES.any { l -> l.all(mark) }; 1 -> intArrayOf(0, 4, 20, 24).all(mark); else -> (0..24).all(mark) }
    }
    override val maxBots = 5; override val maxPlayers = 8; override val minPlayers = 1; override val opts = arrayOf("3 Games", "One Line", "Full House"); override val optName = "Game"
    var cards = Array(0) { IntArray(25) }; var dab = Array(0) { BooleanArray(25) }; var autoDab = BooleanArray(0); var wins = IntArray(0)
    val called = ArrayList<Int>(); private val bag = ArrayList<Int>(); var gameNo = 0; var calledAt = 0L
    /** 0 calling balls, 1 a game was just won. */
    var step = 0; var until = 0L; var nextAt = 0L; private var shoutAt = LongArray(0)
    /** Where the TV drew each numbered ball this frame (x, y, radius), so the numbers can be painted on top. */
    @Volatile var spots = FloatArray(0)
    val plan get() = when (opt) { 0 -> intArrayOf(0, 1, 2); 1 -> intArrayOf(0); else -> intArrayOf(2) }
    val pattern get() = plan[minOf(gameNo, plan.size - 1)]
    override fun score(seat: Int) = "${wins.getOrElse(seat) { 0 }}"
    override fun begin(now: Long) {
        val n = seats.size; cards = Array(n) { card(rng) }; dab = Array(n) { BooleanArray(25) }; autoDab = BooleanArray(n) { seats[it].bot }; wins = IntArray(n); shoutAt = LongArray(n)
        called.clear(); bag.clear(); bag.addAll((1..75).shuffled(rng)); gameNo = 0; step = 0; nextAt = now + 4000
    }
    fun mark(seat: Int): (Int) -> Boolean = { it == 12 || dab[seat][it] }
    fun call(now: Long) {
        val n = bag.removeAt(bag.size - 1); called += n; calledAt = now; sound(1)
        for (s in seats.indices) if (autoDab[s] || auto(seats[s], now)) { val i = cards[s].indexOf(n); if (i >= 0) dab[s][i] = true; if (shoutAt[s] == 0L && has(mark(s), pattern)) shoutAt[s] = now + 1200 + rng.nextInt(1800) }
    }
    fun tap(seat: Int, i: Int): Boolean { if (step != 0 || i !in 0..24 || i == 12 || cards[seat][i] !in called) return false; dab[seat][i] = !dab[seat][i]; return true }
    fun setAuto(seat: Int, on: Boolean): Boolean { autoDab[seat] = on; if (on) for (i in 0..24) if (cards[seat][i] in called) dab[seat][i] = true; return true }
    fun shout(seat: Int, now: Long): Boolean {
        if (step != 0) return false
        if (!has(mark(seat), pattern)) { say("${seats[seat].name}: not a Bingo yet!"); sound(2); return true }
        wins[seat]++; say("BINGO! ${seats[seat].name} wins ${PAT[pattern]}"); sound(3); step = 1; until = now + 6500; return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "dab" -> tap(seat, m.optInt("i", -1))
        "auto" -> setAuto(seat, m.optBoolean("on"))
        "bingo" -> shout(seat, now)
        "end" -> if (known.values.firstOrNull { it.on } === p) { finish(); true } else false
        else -> false
    }
    private fun finish() { val w = seats.indices.maxByOrNull { wins[it] } ?: 0; if (wins[w] == 0) over(-1, "Nobody called Bingo") else over(w, "${seats[w].name} wins the night with ${wins[w]} Bingo${if (wins[w] == 1) "" else "s"}!") }
    override fun tick(now: Long): Boolean {
        if (step == 1) { if (now < until) return false
            gameNo++; if (gameNo >= plan.size) { finish(); return true }
            step = 0; nextAt = now + 3000; shoutAt.fill(0L)
            for (s in seats.indices) if ((autoDab[s] || auto(seats[s], now)) && has(mark(s), pattern)) shoutAt[s] = now + 2500 + rng.nextInt(2000)
            return true }
        for (s in seats.indices) if ((seats[s].bot || autoAll) && shoutAt[s] in 1..now) return shout(s, now)
        if (now < nextAt) return false
        if (bag.isEmpty()) { finish(); return true }
        call(now); nextAt = now + 5000; return true
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("pat", PAT[pattern]).put("game", "Game ${minOf(gameNo + 1, plan.size)} of ${plan.size}").put("n", called.size).put("last", JSONArray(called.takeLast(6).reversed()))
        if (seat >= 0) o.put("card", JSONArray(cards[seat])).put("dab", JSONArray((0..24).map { dab[seat][it] })).put("auto", autoDab[seat]).put("ok", JSONArray((0..24).map { cards[seat][it] in called }))
    }
}

/** The ball machine on its gold stand, the ball just called beside it and the last five in the tray. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var wall = 0
    override val tilt = 12.0; override val dist = 7.6f; override val lookY = 1.15f; override val lookZ = 0f; override val bgTint = floatArrayOf(0.25f, 0.2f, 0.4f)
    override fun hot() = 0xB04DFF
    override fun setup() { wall = tex(hub.asset("bingo/bg.jpg")!!.use { android.graphics.BitmapFactory.decodeStream(it) }, true) }
    private fun px(x: Float, y: Float, z: Float): FloatArray { val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
        return floatArrayOf(((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w * 0.5f + 0.5f) * 1920f, (1f - ((vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w * 0.5f + 0.5f)) * 1080f) }
    override fun frame(now: Long) {
        useFlat(false); tint(0xFFFFFF, 0.9f); flat(wall, 0f, -1.6f, 9.8f, 5.5f, 1.35f, rx = 90f); tint(0xFFFFFF, 1f)
        useLit()
        put(M.DISC, 0xC9962A, -0.35f, 0f, 0f, 1.9f, 0.5f, 1.9f, spec = 1f, rim = 0.8f); put(M.DISC, 0x8A6418, -0.35f, 0.1f, 0f, 1.3f, 1.1f, 1.3f, spec = 1f, rim = 0.8f)
        put(M.ROD, 0xD8DCE8, -0.35f, 0.3f, 0f, 0.08f, 1.9f, 0.08f, spec = 1f, rim = 1f)
        val live = g.phase != 0; val left = if (live) maxOf(6, 22 - g.called.size / 3) else 22
        for (i in 0 until left) { val a = i * 2.399f + now / (900f + i * 31f); val rad = 0.12f + 0.42f * ((i * 37 % 17) / 17f); val bob = 0.07f * sin(now / 230.0 + i * 1.3).toFloat()
            put(M.BALL, Hub.COL[i % 5], -0.35f + cos(a) * rad, 0.42f + (i % 4) * 0.19f + bob, sin(a) * rad * 0.5f, 0.23f, 0.23f, 0.23f, spec = 1f, rim = 0.5f) }
        put(M.SLAB, 0x1A1030, -0.35f, 0f, 0.95f, 2.5f, 0.1f, 0.5f, spec = 1f, rim = 0.8f)
        val sp = ArrayList<Float>(); val last = if (live) g.called.takeLast(6).reversed() else listOf(14, 27, 36, 52, 71, 8)
        if (last.isNotEmpty()) { val n = last[0]; val t = if (live) ((now - g.calledAt) / 600f).coerceIn(0f, 1f) else 1f; val y = 0.42f + (1f - t) * (1f - t) * 1.2f
            put(M.BALL, Hub.COL[(n - 1) / 15], 1.55f, y, 0.2f, 1.0f, 1.0f, 1.0f, spec = 1f, rim = 0.5f); val c = px(1.55f, y + 0.5f, 0.7f); val e = px(2.05f, y + 0.5f, 0.7f); sp += c[0]; sp += c[1]; sp += e[0] - c[0]; sp += n.toFloat() }
        for (i in 1 until last.size) { val n = last[i]; val x = -0.35f + (i - 3) * 0.47f
            put(M.BALL, Hub.COL[(n - 1) / 15], x, 0.1f, 0.95f, 0.42f, 0.42f, 0.42f, spec = 1f, rim = 0.5f); val c = px(x, 0.31f, 1.16f); val e = px(x + 0.21f, 0.31f, 1.16f); sp += c[0]; sp += c[1]; sp += e[0] - c[0]; sp += n.toFloat() }
        g.spots = sp.toFloatArray()
        useFlat(); tint(0xFFFFFF, 0.2f); flat(glow, -0.35f, 0.3f, 2.3f, 2.3f, 1.05f, rx = 90f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "BINGO", 0xFFB04DFF.toInt()) {
    private val g = h
    override val how = "1 to 8 players; computers can join in"
    override val logoArt = "bingo/logo.png"; override val logoBox = floatArrayOf(560f, 96f, 1180f, 304f); override val top = 240f
    private fun numbers(cv: Canvas) {
        val s = g.spots; var i = 0
        while (i + 3 < s.size) { val x = s[i]; val y = s[i + 1]; val rad = s[i + 2]; val n = s[i + 3].toInt()
            p.style = Paint.Style.FILL; p.shader = RadialGradient(x - rad * 0.15f, y - rad * 0.2f, rad * 0.7f, Color.WHITE, 0xFFD8D8E0.toInt(), Shader.TileMode.CLAMP); cv.drawCircle(x, y, rad * 0.62f, p); p.shader = null
            text(cv, "${Hub.letter(n)}", x, y - rad * 0.3f, rad * 0.34f, ink, Paint.Align.CENTER); text(cv, "$n", x, y + rad * 0.1f, rad * 0.56f, ink, Paint.Align.CENTER); i += 4 }
    }
    private fun pattern(cv: Canvas, pat: Int, label: String) {
        neon(cv, 1500f, 170f, 1880f, 250f, 24f, navy, accent, 3f); text(cv, label, 1690f, 210f, 34f, Color.WHITE, Paint.Align.CENTER)
        neon(cv, 1560f, 270f, 1820f, 600f, 24f, navy, accent, 3f)
        val on: (Int) -> Boolean = when (pat) { 0 -> { i -> i / 5 == 2 }; 1 -> { i -> i == 0 || i == 4 || i == 20 || i == 24 }; else -> { _ -> true } }
        for (i in 0..24) { p.shader = null; p.style = Paint.Style.FILL; p.color = if (on(i)) 0xFFB04DFF.toInt() else 0x33FFFFFF; cv.drawCircle(1606f + (i % 5) * 42f, 320f + (i / 5) * 42f, 16f, p) }
        text(cv, Hub.PAT[pat], 1690f, 556f, 32f, gold, Paint.Align.CENTER)
    }
    override fun lobby(cv: Canvas, H: Float) { super.lobby(cv, H); numbers(cv) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        val best = g.wins.maxOrNull() ?: 0
        for (i in g.seats.indices) plate(cv, i, 40f, top + i * 104f, false, g.score(i), "${(0..24).count { g.dab[i][it] }} dabbed", best > 0 && g.wins[i] == best, 400f)
        pattern(cv, g.pattern, "Game ${minOf(g.gameNo + 1, g.plan.size)} of ${g.plan.size}")
        text(cv, "Balls called: ${g.called.size} of 75", 1690f, 640f, 28f, soft, Paint.Align.CENTER)
        numbers(cv)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8332, 8333, 8334)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
