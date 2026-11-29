package tv.onnow.tapple

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.kit.*
import java.io.InputStream
import kotlin.math.abs
import kotlin.math.sin

/**
 * Tapple. A category is chosen; in turn each player has ten seconds to say a word that fits, starting with a letter nobody has used, and tap that letter.
 * Run out of time (or have your answer thrown out) and you sit out the round. The last player in wins the category card.
 * If all twenty letters go, the wheel resets with a new category and everyone needs one more answer per turn; the winner takes every card from the round.
 */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "tapple", asset) {
    companion object {
        /** The twenty letters on the wheel: no Q, U, V, X, Y or Z. */
        const val LETTERS = "ABCDEFGHIJKLMNOPRSTW"; const val TURN = 10000L
        val CATS = arrayOf("Movies", "Animals", "Foods", "Countries", "Things in a kitchen", "Sports", "Boys' names", "Girls' names", "TV shows", "Fruit and vegetables", "Things at the beach", "Jobs", "Cities", "Things you wear", "Musical instruments", "Car brands",
            "Things in a school", "Drinks", "Cartoon characters", "Famous people", "Things in a bathroom", "Colours and shades", "Things that fly", "Board games and toys", "Bands and singers", "Things in a garden", "Parts of the body", "Things in a supermarket",
            "Hobbies", "Things that are cold", "Things that are hot", "Superheroes and villains", "Things in a bedroom", "Sweets and desserts", "Things with wheels", "Australian places", "Things at a party", "Brands", "Things in the sky", "Sea creatures",
            "Things you find in a shed", "Video games", "Things that are round", "Birds", "Things at a zoo", "Pizza toppings", "Things on a farm", "Book titles", "Things in an office", "Things you take camping", "Songs", "Insects and bugs",
            "Things that make noise", "Dog breeds", "Things at a wedding", "Ice cream flavours", "Things in a hospital", "Languages", "Things that are green", "Things at Christmas", "Things you plug in", "Breakfast foods", "Things in a handbag", "Words about the weather")
    }
    override val maxBots = 0; override val minPlayers = 2; override val maxPlayers = 8; override val opts = arrayOf("First to 3 cards", "First to 5 cards", "First to 1 card"); override val optName = "Game"
    val target get() = intArrayOf(3, 5, 1)[opt]
    val used = BooleanArray(20); var alive = BooleanArray(0); var won = IntArray(0)
    /** 0 the starter picks a category, 1 the round is on, 2 the round's result is on show. */
    var step = 0; var starter = 0; var cur = 0; var endsAt = 0L; var until = 0L
    var card = listOf<String>(); var pick = 0; var cat = ""
    /** Answers needed each turn (more in overtime), how many are done, and the category cards riding on this round. */
    var need = 1; var done = 0; var stake = 1; var roundNo = 0
    var last = -1; var lastLetter = -1; val votes = HashSet<Int>(); var pressAt = 0L; var roundWinner = -1
    private val pile = ArrayList<String>()
    private fun draw(n: Int): List<String> { val out = ArrayList<String>(); repeat(n) { if (pile.isEmpty()) pile.addAll(CATS.toList().shuffled(rng)); out += pile.removeAt(pile.size - 1) }; return out }

    override fun begin(now: Long) { won = IntArray(seats.size); alive = BooleanArray(seats.size); roundNo = 0; pile.clear(); starter = rng.nextInt(seats.size); setUp() }
    private fun setUp() { step = 0; roundNo++; card = draw(4); pick = 0; cat = card[0]; used.fill(false); alive.fill(true); need = 1; done = 0; stake = 1; last = -1; lastLetter = -1; votes.clear(); roundWinner = -1; cur = starter }
    override fun score(seat: Int) = "${won.getOrElse(seat) { 0 }}"
    fun left() = alive.count { it }
    private fun next(now: Long) { do { cur = (cur + 1) % seats.size } while (!alive[cur]); done = 0; endsAt = now + TURN }
    fun start(seat: Int, now: Long): Boolean { if (step != 0 || seat != starter) return false; cat = card[pick]; step = 1; cur = starter; done = 0; endsAt = now + TURN; say("$cat! ${seats[cur].name} goes first"); sound(1); return true }
    /** The player whose turn it is says a word and taps its letter. */
    fun press(seat: Int, i: Int, now: Long): Boolean {
        if (step != 1 || seat != cur || i !in 0..19 || used[i]) return false
        used[i] = true; last = seat; lastLetter = i; votes.clear(); pressAt = now; done++; sound(1)
        if (used.all { it }) { used.fill(false); need++; stake++; cat = draw(1)[0]; say("Overtime! New category: $cat. $need answers a turn"); sound(4); next(now); return true }
        if (done >= need) next(now)
        return true
    }
    private fun out(seat: Int, why: String, now: Long) {
        alive[seat] = false; sound(2)
        if (left() <= 1) { val w = alive.indexOfFirst { it }; roundWinner = w; won[w] += stake; step = 2; until = now + 4500
            if (won[w] >= target) { step = 2; over(w, "${seats[w].name} wins Tapple with ${won[w]} cards!") } else say("$why ${seats[w].name} wins ${if (stake > 1) "$stake cards" else "the card"}!"); return }
        say(why); if (seat == cur || !alive[cur]) next(now)
    }
    /** Anyone else can challenge the last answer; when more than half of the other players do, that player is out. */
    fun challenge(seat: Int, now: Long): Boolean {
        if (step != 1 || last < 0 || seat == last || !alive[last] || !votes.add(seat)) return false
        if (votes.size * 2 > seats.size - 1) { val l = last; last = -1; votes.clear(); out(l, "${seats[l].name}'s answer was thrown out.", now) } else say("${seats[seat].name} challenges ${seats[last].name}'s answer!")
        return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) {
        "cat" -> if (step == 0 && seat == starter) { pick = (pick + m.optInt("d", 1).coerceIn(-1, 1) + 4) % 4; cat = card[pick]; true } else false
        "card" -> if (step == 0 && seat == starter) { card = draw(4); pick = 0; cat = card[0]; true } else false
        "go" -> start(seat, now); "press" -> press(seat, m.optInt("i", -1), now); "challenge" -> challenge(seat, now)
        else -> false
    }
    override fun tick(now: Long): Boolean {
        when (step) {
            0 -> if (auto(seats[starter], now)) return start(starter, now)
            1 -> if (now >= endsAt) { out(cur, "Time's up! ${seats[cur].name} is out.", now); return true }
            else -> if (phase == 2 && now >= until) { starter = if (roundWinner >= 0) roundWinner else starter; setUp(); return true }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("cur", cur).put("starter", starter).put("cat", cat).put("card", JSONArray(card)).put("pick", pick).put("letters", LETTERS).put("used", JSONArray(used)).put("alive", JSONArray(alive))
            .put("need", need).put("done", done).put("left", maxOf(0L, endsAt - now)).put("last", last).put("lastLetter", if (lastLetter >= 0) LETTERS[lastLetter].toString() else "").put("voted", seat in votes).put("votes", votes.size)
            .put("stake", stake).put("target", target).put("round", roundNo).put("roundWinner", roundWinner)
    }
}

/** The room behind the wheel; the wheel itself is a picture drawn by the Hud. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    override val tilt = 50.0; override val dist = 5.5f; override val lookX = 0f; override val lookZ = -0.12f
    override fun hot() = 0x2E9BFF
    override fun setup() {}
    override fun frame(now: Long) {}
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "TAPPLE", 0xFF2E9BFF.toInt()) {
    private val g = h; private val box = art("tapple/box.png")
    private companion object {
        /** Where wheel.png sits on the 1920 grid, the size of one piece in keys.png, each piece's corner on the wheel, and each key's middle. */
        const val WX = 541f; const val WY = 276f; const val CW = 236; const val CH = 201; const val MIDY = 302f
        val POS = intArrayOf(321, 0, 421, 0, 502, 15, 575, 52, 635, 107, 675, 179, 685, 256, 655, 321, 597, 382, 515, 430, 421, 460, 299, 460, 182, 430, 93, 382, 41, 321, 28, 256, 33, 179, 69, 107, 135, 52, 221, 15, 301, 138)
        val MID = intArrayOf(368, 45, 468, 45, 559, 65, 638, 103, 701, 156, 739, 222, 747, 303, 725, 378, 670, 446, 585, 496, 479, 522, 357, 522, 252, 496, 166, 446, 111, 378, 90, 303, 97, 222, 135, 156, 198, 103, 278, 65)
    }
    /** wheel.png is the whole unit with every key up; keys.png holds each key pressed down and, last, the button lit red (tools/render_tapple.py makes both). */
    private val wheel = art("tapple/wheel.png"); private val keys = art("tapple/keys.png"); private val down = FloatArray(20); private var lastAt = 0L
    private val halo = android.graphics.RadialGradient(0f, 0f, 480f, intArrayOf(0x002E9BFF, 0x002E9BFF, 0x9A3AA8FF.toInt(), 0x002E9BFF), floatArrayOf(0f, 0.8f, 0.885f, 1f), android.graphics.Shader.TileMode.CLAMP)
    private fun piece(cv: Canvas, j: Int, a: Float) {
        val b = keys ?: return; if (a < 0.02f) return; val x = WX + POS[2 * j]; val y = WY + POS[2 * j + 1]; val ox = j % 7 * CW; val oy = j / 7 * CH
        cv.save(); cv.clipRect(x, y, x + CW, y + CH); r.set(x - ox, y - oy, x - ox + b.width, y - oy + b.height); p.shader = null; p.color = Color.WHITE; p.alpha = (a * 255).toInt(); cv.drawBitmap(b, null, r, p); p.alpha = 255; cv.restore()
    }
    private fun unit(cv: Canvas) {
        val b = wheel ?: return; val now = System.currentTimeMillis(); val dt = if (lastAt == 0L) 1000f else (now - lastAt).toFloat(); lastAt = now; var moving = false
        cv.save(); cv.translate(960f, WY + MIDY); cv.scale(1f, 0.74f); p.shader = halo; p.color = Color.WHITE; p.alpha = (170 + 70 * pulse).toInt(); cv.drawCircle(0f, 0f, 480f, p); p.shader = null; p.alpha = 255; cv.restore()
        r.set(WX, WY, WX + b.width, WY + b.height); p.color = Color.WHITE; cv.drawBitmap(b, null, r, p)
        for (i in 0..19) { val want = if (g.phase != 0 && g.used[i]) 1f else 0f; down[i] += (want - down[i]) * minOf(1f, dt / 110f); if (abs(want - down[i]) < 0.02f) down[i] = want else moving = true; piece(cv, i, down[i]) }
        if (g.phase == 2 && g.step == 1) {
            if ((g.endsAt - now) / Hub.TURN.toFloat() < 0.35f) { piece(cv, 20, 0.5f + 0.5f * sin(now / 90.0).toFloat()); moving = true }
            val age = now - g.pressAt
            if (g.lastLetter >= 0 && age in 0..450) { val k = age / 450f; p.style = Paint.Style.STROKE; p.strokeWidth = 10f * (1f - k) + 2f; p.color = 0xFF8FE8FF.toInt(); p.alpha = (255 * (1f - k)).toInt()
                cv.drawCircle(WX + MID[2 * g.lastLetter], WY + MID[2 * g.lastLetter + 1], 50f + 60f * k, p); p.style = Paint.Style.FILL; p.alpha = 255; moving = true }
        }
        if (moving) postInvalidateOnAnimation()
    }
    override val how = "2 to 8 players. Answers are said out loud"
    override val logoArt = "tapple/logo.png"; override val logoBox = floatArrayOf(620f, 0f, 1300f, 236f); override val toastY = 250f; override val top = 300f
    override fun under(cv: Canvas, H: Float) {
        unit(cv)
        neon(cv, 60f, 262f, 420f, 478f, 26f, navy, 0xFF5A76E8.toInt(), 3f)
        listOf("2 – 8 Players", "Ages 8+", "~15–30 mins").forEachIndexed { i, s -> val y = 300f + i * 70f
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.WHITE
            when (i) { 0 -> { cv.drawCircle(104f, y - 8f, 8f, p); cv.drawCircle(124f, y - 8f, 8f, p); r.set(92f, y + 4f, 136f, y + 30f); cv.drawArc(r, 180f, 180f, false, p) }
                1 -> { cv.drawCircle(114f, y - 8f, 9f, p); r.set(98f, y + 4f, 130f, y + 30f); cv.drawArc(r, 180f, 180f, false, p) }
                else -> { cv.drawCircle(114f, y, 16f, p); cv.drawLine(114f, y, 114f, y - 9f, p); cv.drawLine(114f, y, 121f, y + 4f, p) } }
            p.style = Paint.Style.FILL; text(cv, s, 160f, y, 30f, Color.WHITE)
            if (i < 2) { p.color = 0x555A76E8; cv.drawRect(84f, y + 34f, 396f, y + 36f, p) } }
        pic(cv, box, 70f, 500f, 400f, 880f)
        text(cv, "FAST WORD FUN FOR EVERYONE!", 960f, 250f, 26f, Color.WHITE, Paint.Align.CENTER)
    }
    private fun cards(cv: Canvas, names: List<String>, live: Boolean) {
        val n = names.size; val w = minOf(400f, (1840f - (n - 1) * 20f) / n); val gap = if (n <= 4) 40f else 20f; val x0 = 960f - (n * w + (n - 1) * gap) / 2; val best = if (live) g.won.maxOrNull() ?: 0 else 0
        for (i in 0 until n) { val outNow = live && g.step == 1 && !g.alive[i]
            card(cv, i, x0 + i * (w + gap), 916f, w, 128f, live && g.step == 1 && g.cur == i && g.phase == 2, if (outNow) "OUT" else if (live) "${g.won[i]}" else "", names[i].uppercase(), color = if (outNow) 0xFF5A6078.toInt() else seatCol[i % 8], lead = best > 0 && g.won[i] == best) }
    }
    private fun side(cv: Canvas, head: String, big: String, lines: List<String>, bigCol: Int = Color.WHITE) {
        neon(cv, 1500f, 262f, 1870f, 700f, 26f, navy, 0xFF5A76E8.toInt(), 3f); text(cv, head, 1685f, 302f, 28f, soft, Paint.Align.CENTER, 340f)
        wrap(cv, big, 1685f, 350f, if (big.length > 14) 38f else 48f, 330f, bigCol, Paint.Align.CENTER)
        lines.forEachIndexed { i, s -> text(cv, s, 1685f, 610f + i * 40f, 26f, Color.WHITE, Paint.Align.CENTER, 340f) }
    }
    override fun lobby(cv: Canvas, H: Float) {
        val names = hub.lobby().map { it.name }; cards(cv, names, false)
        side(cv, "HOW TO PLAY", "Say a word, tap its letter", listOf("10 seconds a turn", "Last one in wins the card", "▲ ▼  ${hub.opts[hub.opt]}"))
        wrap(cv, if (names.size < hub.minPlayers) "Waiting for at least two players" else "Press OK on the remote to start", 1685f, 470f, 30f, 320f, gold, Paint.Align.CENTER)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        cards(cv, g.seats.map { it.name }, true)
        when (g.step) {
            0 -> side(cv, "ROUND ${g.roundNo}", g.cat, listOf("${g.seats[g.starter].name} is choosing", "First to ${g.target} cards"))
            1 -> { val s = ((g.endsAt - now + 999) / 1000).coerceIn(0, 10).toInt()
                side(cv, "CATEGORY", g.cat, listOf(if (g.need > 1) "OVERTIME: ${g.need} answers a turn" else "${g.left()} players still in", if (g.stake > 1) "${g.stake} cards to win" else "Round ${g.roundNo}"))
                text(cv, "$s", 1685f, 500f, 110f, if (s <= 3) 0xFFFF5A6A.toInt() else 0xFF6FE0FF.toInt(), Paint.Align.CENTER) }
            else -> side(cv, "ROUND OVER", if (g.roundWinner >= 0) "${g.seats[g.roundWinner].name} wins!" else "", listOf(g.cat, "First to ${g.target} cards"), gold)
        }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8242, 8243, 8244)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
