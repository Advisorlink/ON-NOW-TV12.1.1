package tv.onnow.logo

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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** One card: P picture, T theme or L pot luck, with a purple, green, yellow and red question. */
class Card(val type: Char, val title: String, val pic: String, val q: List<String>, val a: List<String>)

/**
 * The Logo Game, individual rules. One player is Question Master and reads a card from their phone; the player on their left answers out loud.
 * A right answer moves that player to the next space of the question's colour and they keep going; a wrong one offers the same question round the table.
 * When no space of that colour is left the piece enters the Winning Zone, where two right answers in a row or a red question wins.
 */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "logo", asset) {
    companion object {
        const val N = 44
        val NAMES = arrayOf("Purple", "Green", "Yellow", "Red"); val COL = intArrayOf(0x8A3CE0, 0x2FB84A, 0xFFC81F, 0xE8202C)
        /** The colour of each space: purple, green, yellow, red to begin, then mixed. */
        val PATH: IntArray = IntArray(N).also { a -> val r = java.util.Random(11); for (i in 0 until N) a[i] = if (i < 4) i else { var c: Int; do { c = r.nextInt(4) } while (c == a[i - 1] || (i > 4 && c == a[i - 2])); c } }
        /** Where each space sits on a board of half-width 1: x, z and its angle, spiralling in two turns from the rim. Index N is the start marker. */
        val XY: Array<FloatArray> = run {
            val k = 0.5f / (4 * PI.toFloat()); var lo = 0.05f; var hi = 0.4f; var out = Array(N + 1) { FloatArray(3) }
            repeat(24) { val s = (lo + hi) / 2; var th = 0f; val o = Array(N + 1) { FloatArray(3) }
                for (i in 0 until N) { val r = 0.9f - k * th; val a = 2.2f - th; o[i] = floatArrayOf(r * cos(a), r * sin(a), a); th += s / r }
                o[N] = floatArrayOf(0.9f * cos(2.2f + s / 0.9f) * 1.02f, 0.9f * sin(2.2f + s / 0.9f) * 1.02f, 2.2f + s / 0.9f)
                if (th > 4 * PI) hi = s else lo = s; out = o }
            out
        }
        fun parse(text: String) = text.lines().mapNotNull { l -> val f = l.split("|"); if (f.size == 11) Card(f[0][0], f[1], f[2], listOf(f[3], f[5], f[7], f[9]), listOf(f[4], f[6], f[8], f[10])) else null }
        /** The next space of a colour after a position (-1 is the start), or N for the Winning Zone. */
        fun next(pos: Int, c: Int): Int { for (i in pos + 1 until N) if (PATH[i] == c) return i; return N }
    }
    override val maxBots = 0; override val minPlayers = 2; override val maxPlayers = 6
    val cards = parse(asset("logo/cards.txt")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty())
    private val deck = ArrayList<Card>()
    var card: Card = cards.firstOrNull() ?: Card('L', "Pot Luck", "", List(4) { "" }, List(4) { "" })
    var pos = IntArray(0); var streak = IntArray(0)
    /** qm reads; cur is being asked; first is the player on the QM's left for this card. */
    var qm = 0; var cur = 0; var first = 0; var qi = 0; var tried = 0; var cardNo = 0
    /** 0 the QM is judging an answer, 1 the answer is on show. */
    var step = 0; var until = 0L; var got = -1
    /** For each question on the card: -1 not asked yet, -2 nobody got it, otherwise the seat that did. */
    val res = IntArray(4) { -1 }

    override fun file(uri: String) = Regex("/pic/([a-z0-9]+)\\.jpg").matchEntire(uri)?.let { "logo/pics/${it.groupValues[1]}.jpg" } ?: if (uri == "/box.png") "logo/box.png" else null
    override fun begin(now: Long) { pos = IntArray(seats.size) { -1 }; streak = IntArray(seats.size); cardNo = 0; deck.clear(); qm = rng.nextInt(seats.size); deal(); say("${seats[qm].name} is the first Question Master") }
    private fun deal() {
        if (deck.isEmpty()) deck.addAll(cards.shuffled(rng))
        card = deck.removeAt(deck.size - 1); cardNo++; qi = 0; tried = 0; res.fill(-1); first = (qm + 1) % seats.size; cur = first; step = 0; got = -1
    }
    override fun score(seat: Int) = pos.getOrNull(seat).let { if (it == null || it < 0) "Start" else if (it >= N) "Win Zone" else "Space ${it + 1}" }
    /** The Question Master taps whether the answer they heard was right. */
    fun judge(seat: Int, ok: Boolean, now: Long): Boolean {
        if (seat != qm || step != 0) return false
        val p = seats[cur]
        if (ok) {
            got = cur; res[qi] = cur; sound(4)
            if (pos[cur] >= N) { streak[cur]++; if (qi == 3 || streak[cur] >= 2) { step = 1; over(cur, "${p.name} wins the Logo Game!"); return true }; say("${p.name} needs one more in a row to win!") }
            else { pos[cur] = next(pos[cur], PATH_OF(qi)); streak[cur] = 0; say(if (pos[cur] >= N) "${p.name} reaches the Winning Zone!" else "Correct! ${p.name} moves to the next ${NAMES[qi].lowercase()} space") }
            step = 1; until = now + 3800; return true
        }
        streak[cur] = 0; tried++; sound(2)
        if (tried >= seats.size - 1) { got = -1; res[qi] = -2; step = 1; until = now + 4200; say("Nobody got it"); return true }
        do { cur = (cur + 1) % seats.size } while (cur == qm)
        say("Wrong! Over to ${seats[cur].name}"); return true
    }
    @Suppress("FunctionName") private fun PATH_OF(q: Int) = q
    private fun advance() {
        if (qi == 3) { qm = (qm + 1) % seats.size; deal(); say("${seats[qm].name} is now Question Master"); return }
        qi++; tried = 0; step = 0; cur = if (got >= 0) got else first; got = -1
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long) = when (t) { "right" -> judge(seat, true, now); "wrong" -> judge(seat, false, now); else -> false }
    override fun tick(now: Long): Boolean {
        if (step == 1) { if (now < until) return false; advance(); return true }
        // A Question Master whose phone has gone hands the card to the next player.
        if (auto(seats[qm], now) && seats.count { it.on } >= 1 && seats.any { it.on && it !== seats[qm] }) { do { qm = (qm + 1) % seats.size } while (!seats[qm].on); deal(); say("${seats[qm].name} takes over as Question Master"); return true }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("qm", qm).put("cur", cur).put("qi", qi).put("type", card.type.toString()).put("title", card.title).put("pic", card.pic).put("cardNo", cardNo)
            .put("q", card.q[qi]).put("res", JSONArray(res)).put("got", got).put("zone", JSONArray(pos.map { it >= N })).put("cols", JSONArray(COL.map { String.format("#%06x", it) })).put("colNames", JSONArray(NAMES))
        if (step == 1 || seat == qm || phase == 3) o.put("ans", card.a[qi])
        if (seat == qm) o.put("qs", JSONArray(card.q)).put("as", JSONArray(card.a))
    }
}

class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var board = 0; private val f = FloatArray(6) { -1f }; private val live = BooleanArray(6)
    private val pawn = intArrayOf(0x2E9BFF, 0xFF3EA5, 0xFFC21F, 0x3CD26E, 0xC86EFF, 0xFF8C28)
    override val tilt = 17.0; override val dist = 6.3f; override val lookX = 0f; override val lookZ = -0.2f; override val lookY = 0.8f
    override fun hot() = if (g.phase == 2) Hub.COL[g.qi] else 0x2A5CF0
    override fun setup() {
        val b = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888); val cv = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG); val c = 512f; val hf = 500f; val r = RectF()
        p.color = 0xFF10184A.toInt(); cv.drawCircle(c, c, 510f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 10f; p.color = 0xFFB8C8FF.toInt(); cv.drawCircle(c, c, 504f, p); p.style = Paint.Style.FILL
        for (i in 0..Hub.N) { val s = Hub.XY[i]; cv.save(); cv.rotate(Math.toDegrees(s[2].toDouble()).toFloat() + 90f, c + s[0] * hf, c + s[1] * hf)
            r.set(c + s[0] * hf - 34f, c + s[1] * hf - 52f, c + s[0] * hf + 34f, c + s[1] * hf + 52f)
            p.color = if (i == Hub.N) Color.WHITE else Hub.COL[Hub.PATH[i]] or 0xFF000000.toInt(); cv.drawRoundRect(r, 12f, 12f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xCCFFFFFF.toInt(); cv.drawRoundRect(r, 12f, 12f, p); p.style = Paint.Style.FILL; cv.restore() }
        p.color = 0xFFFFD84A.toInt(); cv.drawCircle(c, c, 178f, p); p.color = 0xFF1A2470.toInt(); cv.drawCircle(c, c, 166f, p)
        runCatching { g.asset("logo/logo.png")?.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()?.let { r.set(c - 150f, c - 99f, c + 150f, c + 99f); cv.drawBitmap(it, null, r, p) }
        board = tex(b, true)
    }
    /** Where a piece stands for a place along the path: -1 start, N and beyond the Winning Zone. */
    private fun spot(v: Float, i: Int, out: FloatArray) {
        val B = 1.25f; val side = (i - 2.5f) * 0.05f
        if (v >= Hub.N - 1) { val t = (v - (Hub.N - 1)).coerceIn(0f, 1f); val a = i * 1.05f + 0.5f; val l = Hub.XY[Hub.N - 1]; out[0] = (l[0] + (0.24f * cos(a) - l[0]) * t) * B; out[1] = (l[1] + (0.24f * sin(a) - l[1]) * t) * B; return }
        val a = if (v < 0) Hub.XY[Hub.N] else Hub.XY[v.toInt()]; val b = if (v < 0) Hub.XY[0] else Hub.XY[v.toInt() + 1]; val t = if (v < 0) v + 1 else v - v.toInt()
        val x = a[0] + (b[0] - a[0]) * t; val z = a[1] + (b[1] - a[1]) * t; val ang = a[2]
        out[0] = (x + side * cos(ang)) * B; out[1] = (z + side * sin(ang)) * B
    }
    private val xz = FloatArray(2)
    override fun frame(now: Long) {
        useFlat(); flat(board, 0f, 0f, 2.5f, 2.5f)
        useLit(); for (k in 0..5) put(M.SLAB, if (k == 5) 0xB04DFF else 0xE8E0F4, 1.62f, k * 0.022f, 0.2f, 0.34f, 0.02f, 0.48f, 18f, spec = 1f, rim = 0.6f)
        val n = if (g.phase == 0) 0 else minOf(6, g.seats.size)
        for (i in 0 until n) {
            val want = g.pos[i].toFloat()
            if (!live[i]) { f[i] = want; live[i] = true } else if (f[i] < want) f[i] = minOf(want, f[i] + dt / 170f) else f[i] = want
            spot(f[i], i, xz); val moving = f[i] != want
            val hop = if (moving) 0.09f * kotlin.math.abs(sin((f[i] - kotlin.math.floor(f[i])) * PI)).toFloat() else if (i == g.cur && g.phase == 2 && g.step == 0) 0.02f + 0.02f * sin(now / 250.0).toFloat() else 0f
            if (i == g.cur && g.phase == 2) { useFlat(); tint(pawn[i], 0.8f); flat(glow, xz[0], xz[1], 0.45f, 0.45f, 0.004f); useLit() }
            put(M.PAWN, pawn[i], xz[0], hop, xz[1], 0.16f, 0.16f, 0.16f, spec = 1f, rim = 0.6f)
        }
        if (n == 0) java.util.Arrays.fill(live, false)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "THE LOGO GAME", 0xFFE8202C.toInt()) {
    private val g = h; private val box = art("logo/box.png"); private val pics = HashMap<String, Bitmap?>()
    override val how = "2 to 6 players. Answers are said out loud"
    override val logoArt = "logo/logo.png"; override val logoBox = floatArrayOf(770f, 2f, 1150f, 226f); override val toastY = 708f; override val top = 300f
    private fun c(k: Int) = Hub.COL[k] or 0xFF000000.toInt()
    override fun under(cv: Canvas, H: Float) {
        neon(cv, 60f, 262f, 420f, 478f, 26f, navy, 0xFF5A76E8.toInt(), 3f)
        listOf("2 – 6 Players", "Ages 12+", "~30–45 mins").forEachIndexed { i, s -> val y = 300f + i * 70f
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.WHITE
            when (i) { 0 -> { cv.drawCircle(104f, y - 8f, 8f, p); cv.drawCircle(124f, y - 8f, 8f, p); r.set(92f, y + 4f, 136f, y + 30f); cv.drawArc(r, 180f, 180f, false, p) }
                1 -> { cv.drawCircle(114f, y - 8f, 9f, p); r.set(98f, y + 4f, 130f, y + 30f); cv.drawArc(r, 180f, 180f, false, p) }
                else -> { cv.drawCircle(114f, y, 16f, p); cv.drawLine(114f, y, 114f, y - 9f, p); cv.drawLine(114f, y, 121f, y + 4f, p) } }
            p.style = Paint.Style.FILL; text(cv, s, 160f, y, 30f, Color.WHITE)
            if (i < 2) { p.color = 0x555A76E8; cv.drawRect(84f, y + 34f, 396f, y + 36f, p) } }
        pic(cv, box, 70f, 500f, 400f, 880f)
    }
    private fun cards(cv: Canvas, names: List<String>, hot: Int, live: Boolean) {
        val n = names.size; val w = minOf(400f, (1800f - (n - 1) * 24f) / n); val gap = if (n <= 4) 40f else 24f; val x0 = 960f - (n * w + (n - 1) * gap) / 2
        val best = if (live) g.pos.maxOrNull() ?: -1 else -1
        for (i in 0 until n) card(cv, i, x0 + i * (w + gap), 916f, w, 128f, hot == i, if (live) g.score(i) else "", names[i].uppercase(), lead = best >= 0 && g.pos[i] == best)
    }
    private fun master(cv: Canvas, name: String, av: Int, line: String) {
        neon(cv, 1500f, 262f, 1860f, 560f, 26f, navy, 0xFF5A76E8.toInt(), 3f); text(cv, "QUESTION MASTER", 1680f, 300f, 28f, Color.WHITE, Paint.Align.CENTER, 330f)
        face(cv, av, 1680f, 392f, 58f, 0xFFFFD84A.toInt(), name); text(cv, name, 1680f, 482f, 34f, Color.WHITE, Paint.Align.CENTER, 330f); text(cv, line, 1680f, 526f, 22f, soft, Paint.Align.CENTER, 330f)
    }
    private fun panel(cv: Canvas, head: String, color: Int) {
        neon(cv, 470f, 234f, 1450f, 650f, 44f, 0xFFF6F8FF.toInt(), 0xFFC8D4FF.toInt(), 7f); neon(cv, 560f, 248f, 1360f, 312f, 32f, color, Color.WHITE, 3f)
        text(cv, head, 960f, 280f, 34f, Color.WHITE, Paint.Align.CENTER, 760f)
    }
    override fun lobby(cv: Canvas, H: Float) {
        val names = hub.lobby().map { it.name }; cards(cv, names, -1, false)
        panel(cv, "Which brand is this logo?", 0xFF1C4FD0.toInt()); pic(cv, art("logo/logo.png"), 760f, 326f, 1160f, 548f)
        text(cv, if (names.size < hub.minPlayers) "Waiting for at least two players to join the room" else "Press OK on the remote to start", 960f, 580f, 32f, ink, Paint.Align.CENTER, 900f)
        text(cv, "One player reads each card from their phone. Everyone else answers out loud.", 960f, 622f, 23f, 0xFF4A5478.toInt(), Paint.Align.CENTER, 920f)
        names.firstOrNull()?.let { master(cv, it, hub.lobby().first().av, "takes a turn first, then it passes round") }
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        cards(cv, g.seats.map { it.name }, if (g.phase == 2 && g.step == 0) g.cur else -1, true)
        val k = g.card; val who = g.seats[g.cur].name
        master(cv, g.seats[g.qm].name, g.seats[g.qm].av, "Card ${g.cardNo}  ·  " + (if (k.type == 'P') "Picture card" else if (k.type == 'T') "Theme card" else "Pot Luck card"))
        panel(cv, "${Hub.NAMES[g.qi]} question for $who", c(g.qi))
        for (i in 0..3) { val y = 366f + i * 68f; val on = i == g.qi
            p.color = c(i); cv.drawCircle(540f, y, if (on) 26f else 20f, p); p.style = Paint.Style.STROKE; p.strokeWidth = if (on) 6f else 3f; p.color = if (on) ink else 0x55141620; cv.drawCircle(540f, y, if (on) 26f else 20f, p); p.style = Paint.Style.FILL
            val v = g.res[i]; if (v != -1) text(cv, if (v >= 0) "✓" else "✗", 540f, y, 28f, Color.WHITE, Paint.Align.CENTER)
            if (v >= 0) text(cv, g.seats[v].name, 576f, y, 22f, ink, max = 120f) }
        val by = wrap(cv, k.q[g.qi], 1010f, 350f, if (k.q[g.qi].length > 40) 30f else 36f, 800f, ink, Paint.Align.CENTER)
        if (k.type == 'P') pic(cv, pics.getOrPut(k.pic) { art("logo/pics/${k.pic}.jpg") }, 760f, 432f, 1260f, 636f)
        else { text(cv, if (k.type == 'T') "THEME" else "POT LUCK", 1010f, if (k.type == 'T') 452f else 500f, if (k.type == 'T') 28f else 80f, 0xFF7A3CE0.toInt(), Paint.Align.CENTER); if (k.type == 'T') text(cv, k.title, 1010f, 514f, 62f, ink, Paint.Align.CENTER, 760f) }
        if (g.step == 1 || g.phase == 3) { neon(cv, 620f, 572f, 1400f, 640f, 35f, if (g.got >= 0) 0xFF1E9A48.toInt() else 0xFF3A4270.toInt(), Color.WHITE, 3f)
            text(cv, (if (g.got >= 0) "✓  " else "Answer:  ") + k.a[g.qi], 1010f, 606f, 34f, Color.WHITE, Paint.Align.CENTER, 740f) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8232, 8233, 8234)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
