package tv.onnow.million

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream

class Q(val level: Int, val text: String, val right: String, val wrong: List<String>)

/** Fifteen questions to a million. Everyone can play each question on their own phone, or players take the hot seat one at a time. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "million", asset) {
    companion object {
        val LADDER = intArrayOf(100, 200, 300, 500, 1000, 2000, 4000, 8000, 16000, 32000, 64000, 125000, 250000, 500000, 1000000)
        val LIFE = arrayOf("Ask the Audience", "50:50", "Phone a Friend", "Switch Question")
        fun money(n: Int) = "$" + String.format("%,d", n)
        /** What a wrong answer on question q (0-based) leaves you with. */
        fun safe(q: Int) = if (q >= 10) LADDER[9] else if (q >= 5) LADDER[4] else 0
        fun parse(text: String) = text.lines().mapNotNull { l -> val f = l.split("|"); if (f.size == 6) Q(f[0].toInt(), f[1], f[2], f.subList(3, 6)) else null }
    }
    override val maxBots = 3; override val maxPlayers = 6; override val minPlayers = 1; override val opts = arrayOf("Everyone answers", "Hot seat"); override val optName = "How to play"
    val bank = parse(asset("million/questions.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
    private val asked = HashSet<String>()
    var qn = 0; var q: Q? = null; var options: List<String> = emptyList(); var right = 0
    var ans = IntArray(0); var done = BooleanArray(0); var prize = IntArray(0); var used = Array(0) { BooleanArray(4) }
    var hide = Array<IntArray?>(0) { null }; var poll = Array<IntArray?>(0) { null }; var friend = Array<String?>(0) { null }
    /** The seat in the chair in hot-seat play, or -1 when everyone answers. */
    var hot = -1
    /** 0 question open, 1 answer shown. */
    var step = 0; var until = 0L; private var botAt = LongArray(0)
    override fun score(seat: Int) = money(prize.getOrElse(seat) { 0 })
    fun active(): List<Int> = if (hot >= 0) listOf(hot) else seats.indices.filter { !done[it] }
    override fun begin(now: Long) {
        val n = seats.size; ans = IntArray(n) { -1 }; done = BooleanArray(n); prize = IntArray(n); used = Array(n) { BooleanArray(4) }; hide = arrayOfNulls(n); poll = arrayOfNulls(n); friend = arrayOfNulls(n); botAt = LongArray(n)
        qn = 0; hot = if (opt == 1) 0 else -1; ask(now)
    }
    fun ask(now: Long) {
        val lv = qn / 5; var pool = bank.filter { it.level == lv && it.text !in asked }
        if (pool.isEmpty()) { asked.removeAll(bank.filter { it.level == lv }.map { it.text }.toSet()); pool = bank.filter { it.level == lv } }
        val pick = pool[rng.nextInt(pool.size)]; asked += pick.text; q = pick
        options = (pick.wrong + pick.right).shuffled(rng); right = options.indexOf(pick.right)
        ans.fill(-1); hide.fill(null); poll.fill(null); friend.fill(null); step = 0; until = now + (if (qn < 5) 30000 else if (qn < 10) 45000 else 60000)
        for (s in seats.indices) botAt[s] = now + 3000 + rng.nextInt(4000)
    }
    private fun settle(now: Long) { if (active().all { ans[it] >= 0 || done[it] }) reveal(now) }
    fun lock(seat: Int, a: Int, now: Long): Boolean {
        if (step != 0 || seat !in active() || ans[seat] >= 0 || a !in 0..3 || hide[seat]?.contains(a) == true) return false
        ans[seat] = a; sound(1); settle(now); return true
    }
    fun walk(seat: Int, now: Long): Boolean {
        if (step != 0 || seat !in active() || ans[seat] >= 0) return false
        done[seat] = true; say("${seats[seat].name} walks away with ${money(prize[seat])}")
        if (hot >= 0) { step = 1; until = now + 2500 } else if (active().isEmpty()) finish() else settle(now)
        return true
    }
    fun life(seat: Int, k: Int, now: Long): Boolean {
        if (step != 0 || seat !in active() || ans[seat] >= 0 || k !in 0..3 || used[seat][k] || (k == 3 && hot < 0)) return false
        used[seat][k] = true; sound(4); val open = (0..3).filter { hide[seat]?.contains(it) != true }
        when (k) {
            0 -> { val p = IntArray(4); val top = 42 + rng.nextInt(30) - qn * 2; var rest = 100 - top; val others = open.filter { it != right }
                others.forEachIndexed { i, o -> val v = if (i == others.size - 1) rest else rng.nextInt(rest + 1); p[o] = v; rest -= v }; p[right] = top; poll[seat] = p }
            1 -> hide[seat] = (0..3).filter { it != right }.shuffled(rng).take(2).toIntArray()
            2 -> { val sure = rng.nextFloat() < 0.88f - qn * 0.035f; val pick = if (sure) right else open.filter { it != right }.let { it[rng.nextInt(it.size)] }
                friend[seat] = (if (qn < 8) "I'm pretty sure it's " else "I think it's ") + "${"ABCD"[pick]}: ${options[pick]}" + (if (qn < 8) "." else ", but don't hold me to it.") }
            else -> { say("${seats[seat].name} switches the question"); ask(now) }
        }
        return true
    }
    fun reveal(now: Long) {
        step = 1; until = now + 4500; var good = 0
        for (s in active()) if (!done[s]) {
            if (ans[s] == right) { prize[s] = LADDER[qn]; good++; if (qn == 14) done[s] = true }
            else { done[s] = true; if (ans[s] >= 0) prize[s] = safe(qn) }
        }
        sound(if (good > 0) 3 else 2)
        say("The answer is ${"ABCD"[right]}: ${options[right]}")
    }
    private fun finish() { val w = seats.indices.maxByOrNull { prize[it] } ?: 0; over(w, if (prize[w] >= 1000000) "${seats[w].name} is a MILLIONAIRE!" else "${seats[w].name} wins with ${money(prize[w])}") }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "lock" -> lock(seat, m.optInt("a", -1), now)
        "walk" -> walk(seat, now)
        "life" -> life(seat, m.optInt("k", -1), now)
        "end" -> if (known.values.firstOrNull { it.on } === p) { finish(); true } else false
        else -> false
    }
    override fun tick(now: Long): Boolean {
        if (step == 1) { if (now < until) return false
            if (hot >= 0) { if (done[hot]) { val nx = seats.indices.firstOrNull { !done[it] }; if (nx == null) { finish(); return true }; hot = nx; qn = 0 } else qn++ }
            else { qn++; if (qn > 14 || active().isEmpty()) { finish(); return true } }
            ask(now); return true }
        for (s in active()) if (ans[s] < 0 && auto(seats[s], now) && now >= botAt[s]) {
            val open = (0..3).filter { hide[s]?.contains(it) != true }
            return lock(s, if (rng.nextFloat() < 0.93f - qn * 0.045f) right else open[rng.nextInt(open.size)], now) }
        if (now >= until) { reveal(now); return true }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("q", q?.text ?: "").put("opts", JSONArray(options)).put("qn", qn).put("step", step).put("hot", hot).put("left", maxOf(0L, (until - now) / 1000)).put("money", money(LADDER[qn]))
            .put("right", if (step == 1) right else -1).put("locked", JSONArray(seats.indices.map { ans[it] >= 0 }))
        if (seat >= 0) o.put("in", seat in active()).put("ans", ans[seat]).put("out", done[seat]).put("prize", score(seat)).put("used", JSONArray(used[seat].toList())).put("hide", JSONArray(hide[seat] ?: IntArray(0)))
            .put("poll", poll[seat]?.let { JSONArray(it) } ?: JSONObject.NULL).put("friend", friend[seat] ?: "")
    }
}

/** The studio: a glass stage with the two chairs and the desk between them. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private var wall = 0
    override val tilt = 14.0; override val dist = 8.4f; override val lookY = 0.6f; override val lookZ = 0f; override val bgTint = floatArrayOf(0.2f, 0.25f, 0.5f)
    override fun hot() = 0x2E6BFF
    override fun setup() { wall = tex(hub.asset("million/bg.jpg")!!.use { android.graphics.BitmapFactory.decodeStream(it) }, true) }
    private fun chair(x: Float, yaw: Float) {
        put(M.DISC, 0xB8C2D8, x, 0f, 0f, 0.5f, 0.12f, 0.5f, spec = 1f, rim = 1f); put(M.ROD, 0xD8DEEA, x, 0.02f, 0f, 0.07f, 0.5f, 0.07f, spec = 1f, rim = 1f)
        put(M.SLAB, 0x14161E, x, 0.5f, 0f, 0.52f, 0.1f, 0.5f, yaw = yaw, spec = 0.9f, rim = 0.5f); put(M.SLAB, 0x101218, x - 0.2f * Math.signum(x), 0.58f, -0.06f, 0.1f, 0.62f, 0.5f, yaw = yaw, spec = 0.9f, rim = 0.5f)
    }
    override fun frame(now: Long) {
        useFlat(false); tint(0xFFFFFF, 0.95f); flat(wall, 0f, -1.9f, 12.6f, 7.1f, 1.25f, rx = 90f); tint(0xFFFFFF, 1f)
        useLit(); put(M.DISC, 0x0A1648, 0f, -0.06f, 0f, 3.6f, 0.25f, 3.6f, spec = 1f, rim = 1f); put(M.DISC, 0x2E6BFF, 0f, -0.07f, 0f, 3.75f, 0.2f, 3.75f, spec = 1f, rim = 1f)
        chair(-0.8f, 25f); chair(0.8f, -25f)
        put(M.ROD, 0x1C2A6A, 0f, 0f, 0.1f, 0.26f, 0.62f, 0.26f, spec = 1f, rim = 1f); put(M.SLAB, 0x2E6BFF, 0f, 0.62f, 0.1f, 0.62f, 0.05f, 0.42f, spec = 1f, rim = 1f); put(M.SLAB, 0xC8D4F4, 0f, 0.67f, 0.1f, 0.5f, 0.02f, 0.32f, spec = 1f, rim = 1f)
        useFlat(); tint(0x4F8BFF, 0.3f + 0.08f * Math.sin(now / 500.0).toFloat()); flat(glow, 0f, 0.1f, 3.4f, 3.4f, 0.02f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "MILLIONAIRE", 0xFF2E6BFF.toInt()) {
    private val g = h
    override val how = "1 to 6 players; computers can play too"
    override val logoArt = "million/logo.png"; override val logoBox = floatArrayOf(810f, 90f, 1110f, 390f); override val top = 240f; override val howY = 300f
    private val deep = 0xF0061040.toInt(); private val amber = 0xFFE89A10.toInt()
    private fun ladder(cv: Canvas, at: Int) {
        neon(cv, 1560f, 150f, 1880f, 640f, 22f, deep, accent, 3f)
        for (i in 14 downTo 0) { val y = 180f + (14 - i) * 31f; val on = i == at
            if (on) { r.set(1570f, y - 15f, 1870f, y + 15f); p.shader = null; p.style = Paint.Style.FILL; p.color = amber; cv.drawRoundRect(r, 8f, 8f, p) }
            text(cv, "${i + 1}", 1620f, y, 24f, if (on) ink else Color.WHITE, Paint.Align.RIGHT)
            text(cv, Hub.money(Hub.LADDER[i]), 1860f, y, 25f, if (on) ink else if (i == 4 || i == 9 || i == 14) Color.WHITE else gold, Paint.Align.RIGHT) }
    }
    private fun lifelines(cv: Canvas, used: BooleanArray?, who: String) {
        neon(cv, 40f, 222f, 380f, 644f, 22f, deep, accent, 3f); text(cv, "LIFELINES", 210f, 254f, 30f, Color.WHITE, Paint.Align.CENTER)
        Hub.LIFE.forEachIndexed { i, s -> val y = 282f + i * 82f; val gone = used?.get(i) == true
            neon(cv, 60f, y, 360f, y + 70f, 35f, if (gone) 0x66101830 else 0xFF0A1E6A.toInt(), if (gone) 0x668A94B8 else Color.WHITE, 3f); text(cv, s, 210f, y + 35f, 26f, if (gone) 0x88FFFFFF.toInt() else Color.WHITE, Paint.Align.CENTER, 280f) }
        text(cv, who, 210f, 622f, 21f, soft, Paint.Align.CENTER, 320f)
    }
    private fun hex(cv: Canvas, l: Float, t: Float, rt: Float, b: Float, fill: Int, line: Int = 0xFF8FB4FF.toInt()) { neon(cv, l, t, rt, b, (b - t) / 2, fill, line, 3f) }
    override fun lobby(cv: Canvas, H: Float) { super.lobby(cv, H); ladder(cv, -1) }
    override fun game(cv: Canvas, H: Float, now: Long) {
        ladder(cv, g.qn)
        if (g.hot >= 0) lifelines(cv, g.used[g.hot], "${g.seats[g.hot].name} is in the hot seat") else lifelines(cv, null, "On your own phone")
        val q = g.q ?: return
        hex(cv, 200f, 668f, 1720f, 770f, deep); wrap(cv, q.text, 960f, 698f, if (q.text.length > 62) 32f else 40f, 1400f, Color.WHITE)
        g.options.forEachIndexed { i, s -> val l = if (i % 2 == 0) 200f else 970f; val t = 786f + (i / 2) * 84f
            val show = g.step == 1 && i == g.right; val hotPick = g.hot >= 0 && g.ans[g.hot] == i
            hex(cv, l, t, l + 750f, t + 72f, if (show) 0xFF1E9A3C.toInt() else if (hotPick) amber else deep, if (show) Color.WHITE else 0xFF8FB4FF.toInt())
            text(cv, "${"ABCD"[i]}:", l + 46f, t + 36f, 34f, if (hotPick && !show) ink else gold); text(cv, s, l + 110f, t + 36f, 32f, if (hotPick && !show) ink else Color.WHITE, max = 610f) }
        val n = g.seats.size; val w = minOf(250f, 1180f / n)
        g.seats.forEachIndexed { i, s -> val cx = 150f + i * w; val live = if (g.hot >= 0) i == g.hot else !g.done[i]
            face(cv, s.av, cx, H - 78f, 40f, if (live) seatCol[i % 8] else 0xFF555A70.toInt(), s.name)
            text(cv, s.name, cx + 52f, H - 94f, 24f, if (live) Color.WHITE else 0x99FFFFFF.toInt(), max = w - 110f); text(cv, g.score(i), cx + 52f, H - 62f, 24f, gold, max = w - 110f)
            if (g.ans[i] >= 0 && g.step == 0) { p.shader = null; p.style = Paint.Style.FILL; p.color = 0xFF1E9A3C.toInt(); cv.drawCircle(cx + 30f, H - 48f, 14f, p); text(cv, "✓", cx + 30f, H - 48f, 20f, Color.WHITE, Paint.Align.CENTER) } }
        neon(cv, 1360f, H - 122f, 1600f, H - 34f, 26f, deep, accent, 3f); text(cv, "QUESTION ${g.qn + 1} OF 15", 1480f, H - 96f, 22f, Color.WHITE, Paint.Align.CENTER); text(cv, Hub.money(Hub.LADDER[g.qn]), 1480f, H - 62f, 34f, gold, Paint.Align.CENTER)
        if (g.step == 0) { neon(cv, 1630f, H - 122f, 1880f, H - 34f, 26f, deep, accent, 3f); text(cv, "TIME", 1755f, H - 96f, 22f, Color.WHITE, Paint.Align.CENTER); text(cv, "${maxOf(0L, (g.until - now) / 1000)}", 1755f, H - 62f, 38f, gold, Paint.Align.CENTER) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8352, 8353, 8354)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
