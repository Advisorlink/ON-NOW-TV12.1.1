package tv.onnow.deal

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

/** 24 cases, one is yours. Open the rest a few at a time; after each batch the banker makes an offer: Deal or No Deal. */
class Hub(port: Int, asset: (String) -> InputStream?) : GameHub(port, "deal", asset) {
    companion object {
        /** In cents. */
        val AMOUNTS = longArrayOf(1, 100, 500, 1000, 2500, 5000, 7500, 10000, 25000, 50000, 75000, 100000, 250000, 500000, 750000, 1000000, 2000000, 3000000, 4000000, 5000000, 7500000, 10000000, 25000000, 50000000)
        val PLAN = intArrayOf(6, 5, 4, 3, 2, 1, 1)
        fun cash(c: Long) = if (c < 100) "$" + String.format("%.2f", c / 100.0) else "$" + String.format("%,d", c / 100)
    }
    override val minPlayers = 1; override val maxPlayers = 6; override val opts = arrayOf("Take turns", "One contestant", "Play together"); override val optName = "How to play"
    val value = LongArray(24); val opened = BooleanArray(24); var own = -1; var who = 0; var turn = 0; var won = LongArray(0); var played = 0
    /** 0 choose your case, 1 open cases, 2 the offer, 3 keep or swap, 4 the result. */
    var step = 0; var round = 0; var toOpen = 0; var offer = 0L; var last = -1; var until = 0L; var result = 0L; var tookDeal = false
    val votes = HashMap<Int, Boolean>(); private var botAt = 0L; private var nextUp = 0
    val together get() = opt == 2
    /** Whose phone opens the next case. */
    val actor get() = if (together) turn % seats.size else who
    override fun score(seat: Int) = cash(won.getOrElse(seat) { 0L })
    override fun begin(now: Long) { won = LongArray(seats.size); played = 0; who = if (opt == 1) nextUp++ % seats.size else 0; turn = 0; deal(now) }
    private fun deal(now: Long) {
        val v = AMOUNTS.toMutableList(); for (i in 23 downTo 1) { val j = rng.nextInt(i + 1); val t = v[i]; v[i] = v[j]; v[j] = t }
        for (i in 0 until 24) value[i] = v[i]; opened.fill(false); own = -1; step = 0; round = 0; last = -1; votes.clear(); tookDeal = false; botAt = now + 1200
    }
    fun left() = (0 until 24).filter { !opened[it] }
    private fun banker(): Long { val l = left(); val mean = l.sumOf { value[it] } / l.size; val raw = (mean * minOf(0.95, 0.22 + 0.1 * round)).toLong()
        val unit = when { raw >= 10000000 -> 100000L; raw >= 1000000 -> 50000L; raw >= 100000 -> 10000L; raw >= 10000 -> 1000L; else -> 100L }; return maxOf(100L, raw / unit * unit) }
    fun pick(seat: Int, c: Int, now: Long): Boolean {
        if (seat != actor || c !in 0..23 || opened[c]) return false
        if (step == 0) { own = c; step = 1; toOpen = PLAN[0]; say("Case ${c + 1} is ${if (together) "the team's" else seats[seat].name + "'s"} case"); sound(4); turn++; botAt = now + 1200; return true }
        if (step != 1 || c == own) return false
        opened[c] = true; last = c; toOpen--; turn++; say("Case ${c + 1}: ${cash(value[c])}"); sound(if (value[c] >= 1000000) 2 else 4); botAt = now + 1200
        if (toOpen == 0) { offer = banker(); step = 2; votes.clear(); until = now + 45000; sound(0) }
        return true
    }
    private fun settle(amount: Long, text: String, now: Long) { result = amount; step = 4; until = now + 7000; say(text); sound(3)
        if (together) for (i in won.indices) won[i] = amount else won[who] = amount }
    private fun decide(deal: Boolean, now: Long) {
        if (deal) { tookDeal = true; settle(offer, "DEAL! ${cash(offer)}. The case held ${cash(value[own])}", now); return }
        round++; votes.clear(); if (round < PLAN.size) { step = 1; toOpen = PLAN[round]; say("NO DEAL!") } else { step = 3; until = now + 45000; say("Last two cases: keep yours or swap?") }
        botAt = now + 1200
    }
    private fun finalPick(swap: Boolean, now: Long) { val other = left().first { it != own }; val mine = if (swap) other else own; opened[if (swap) own else other] = true; settle(value[mine], "${if (swap) "Swapped" else "Kept"}: the case held ${cash(value[mine])}!", now) }
    private fun tally(now: Long, force: Boolean): Boolean {
        val need = seats.count { it.on || it.bot }.coerceAtLeast(1); if (!force && votes.size < need) return true
        val yes = votes.values.count { it }; val go = yes * 2 > votes.size
        if (step == 2) decide(go, now) else finalPick(go, now); return true
    }
    /** Deal / no deal, or swap / keep on the last two. In a shared game everyone votes; otherwise the contestant decides and the rest advise. */
    fun choose(seat: Int, yes: Boolean, now: Long): Boolean {
        if (step != 2 && step != 3) return false
        if (together) { votes[seat] = yes; return tally(now, false) }
        if (seat != who) { votes[seat] = yes; return true }
        if (step == 2) decide(yes, now) else finalPick(yes, now); return true
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean = when (t) { "pick" -> pick(seat, m.optInt("c", -1), now); "deal" -> choose(seat, m.optBoolean("d"), now); else -> false }
    override fun tick(now: Long): Boolean {
        when (step) {
            0, 1 -> if (auto(seats[actor], now) && now >= botAt) { val l = left().filter { it != own }; return pick(actor, l[rng.nextInt(l.size)], now) }
            2, 3 -> { if (autoAll && now >= botAt) return choose(if (together) votes.size % seats.size else who, step == 2 && offer >= left().sumOf { value[it] } / left().size * 0.8, now)
                if (together && now >= until && votes.isNotEmpty()) return tally(now, true) }
            4 -> if (now >= until) { played++
                if (opt == 0 && played < seats.size) { who = played; deal(now) }
                else if (together) over(-1, "The team wins ${cash(result)}!") else { val w = seats.indices.maxByOrNull { won[it] } ?: who; over(w, "${seats[w].name} wins ${cash(won[w])}!") }
                return true }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        o.put("step", step).put("actor", actor).put("who", who).put("own", own).put("together", together).put("offer", cash(offer)).put("toOpen", toOpen).put("last", last).put("result", cash(result))
            .put("open", JSONArray((0 until 24).map { if (opened[it]) cash(value[it]) else "" })).put("gone", JSONArray(AMOUNTS.map { a -> (0 until 24).any { opened[it] && value[it] == a } }))
            .put("amounts", JSONArray(AMOUNTS.map { cash(it) })).put("voted", votes.containsKey(seat)).put("yes", votes.values.count { it }).put("no", votes.values.count { !it }).put("total", if (seat >= 0) score(seat) else "")
    }
}

/** Twenty-four silver cases standing on four gold shelves in the studio. */
class Table(ctx: Context, h: Hub) : Scene(ctx, h) {
    private val g = h; private var wall = 0; private val num = IntArray(24); private val amt = IntArray(24); private val rf = android.graphics.RectF(0f, 0f, 0f, 0f)
    override val tilt = 14.0; override val dist = 6.4f; override val lookY = 0.47f; override val lookZ = 0f; override val bgTint = floatArrayOf(0.25f, 0.25f, 0.35f)
    override fun hot() = 0xFFC21F
    override fun setup() {
        wall = tex(hub.asset("deal/bg.jpg")!!.use { android.graphics.BitmapFactory.decodeStream(it) }, true)
        for (i in 0 until 24) {
            num[i] = tex(tv.onnow.scrabble.paint(160, 112) { cv, p -> rf.set(0f, 0f, 160f, 112f); p.shader = LinearGradient(0f, 0f, 160f, 112f, intArrayOf(0xFFF4F6FA.toInt(), 0xFFB4B8C2.toInt(), 0xFFE8EAF0.toInt(), 0xFF8A8E9A.toInt()), floatArrayOf(0f, 0.45f, 0.6f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(rf, 10f, 10f, p); p.shader = null
                p.color = 0xFF6A6E7A.toInt(); cv.drawRect(4f, 22f, 156f, 25f, p); p.color = 0xFF50545E.toInt(); cv.drawRect(24f, 12f, 40f, 34f, p); cv.drawRect(120f, 12f, 136f, 34f, p); p.midText(cv, "${i + 1}", 80f, 68f, 62f, 0xFF101014.toInt()) }, true)
            amt[i] = tex(tv.onnow.scrabble.paint(160, 112) { cv, p -> rf.set(2f, 2f, 158f, 110f); p.color = 0xFF14141C.toInt(); cv.drawRoundRect(rf, 12f, 12f, p); p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = 0xFFFFD34D.toInt(); cv.drawRoundRect(rf, 12f, 12f, p); p.style = Paint.Style.FILL
                val t = Hub.cash(Hub.AMOUNTS[i]); p.midText(cv, t, 80f, 56f, if (t.length > 7) 30f else 38f, Color.WHITE) }, true)
        }
    }
    private fun Paint.midText(cv: Canvas, s: String, x: Float, y: Float, size: Float, c: Int) { shader = null; style = Paint.Style.FILL; color = c; textSize = size; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.DEFAULT_BOLD; cv.drawText(s, x, y - (descent() + ascent()) / 2, this) }
    override fun frame(now: Long) {
        useFlat(false); tint(0xFFFFFF, 0.8f); flat(wall, 0f, -1.6f, 10.4f, 5.8f, 1.2f, rx = 90f); tint(0xFFFFFF, 1f)
        useLit()
        for (j in 0 until 4) { val y = (3 - j) * 0.44f; val z = j * 0.2f; put(M.SLAB, 0xC8961E, 0f, y - 0.06f, z, 3.1f, 0.06f, 0.34f, spec = 1f, rim = 0.8f)
            for (i in 0 until 6) { val c = j * 6 + i; if (c == g.own && g.phase != 0) continue; if (g.phase != 0 && g.opened[c]) continue; val x = (i - 2.5f) * 0.5f
                put(M.SLAB, 0xD4D8E0, x, y, z, 0.4f, 0.3f, 0.12f, spec = 1f, rim = 0.6f); put(M.SLAB, 0x30323A, x, y + 0.3f, z, 0.15f, 0.045f, 0.03f, spec = 0.6f, rim = 0.3f) } }
        useFlat(true)
        for (j in 0 until 4) { val y = (3 - j) * 0.44f; val z = j * 0.2f
            for (i in 0 until 6) { val c = j * 6 + i; val x = (i - 2.5f) * 0.5f; if (c == g.own && g.phase != 0) continue
                if (g.phase != 0 && g.opened[c]) { tint(0xFFFFFF, if (c == g.last) 1f else 0.5f); flat(amt[Hub.AMOUNTS.indexOf(g.value[c])], x, z + 0.02f, 0.4f, 0.28f, y + 0.15f, rx = 90f) }
                else { tint(0xFFFFFF, 1f); flat(num[c], x, z + 0.062f, 0.39f, 0.29f, y + 0.15f, rx = 90f) } } }
        tint(0xFFFFFF, 1f)
    }
}

class Hud(ctx: Context, h: Hub) : Overlay(ctx, h, "DEAL OR NO DEAL", 0xFFFFC21F.toInt()) {
    private val g = h
    override val how = "1 to 6 players. ▲ ▼ changes how you play"
    override val logoArt = "deal/logo.png"; override val logoBox = floatArrayOf(560f, 14f, 1360f, 190f); override val toastY = 232f; override val top = 240f; override val howY = -170f
    private fun ladder(cv: Canvas, gone: (Long) -> Boolean) {
        for (i in 0 until 24) { val rightCol = i >= 12; val x = if (rightCol) 1570f else 40f; val y = 262f + (i % 12) * 58f; val a = Hub.AMOUNTS[i]; val out = gone(a)
            val fill = if (out) 0x99101018.toInt() else if (rightCol) 0xF0B07A10.toInt() else 0xF0104AB8.toInt()
            neon(cv, x, y, x + 310f, y + 50f, 8f, fill, if (out) 0xFF3A3A48.toInt() else if (rightCol) 0xFFFFD86A.toInt() else 0xFF6FC0FF.toInt(), 2.5f)
            text(cv, Hub.cash(a), x + 155f, y + 25f, 32f, if (out) 0xFF5A5A68.toInt() else Color.WHITE, Paint.Align.CENTER) }
    }
    private fun case(cv: Canvas, cx: Float, cy: Float, w: Float, label: String, lit: Boolean, small: String = "") {
        val h = w * 0.72f; val l = cx - w / 2; val t = cy - h / 2
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.06f; p.color = 0xFF2A2C34.toInt(); r.set(cx - w * 0.2f, t - w * 0.13f, cx + w * 0.2f, t + w * 0.1f); cv.drawRoundRect(r, w * 0.07f, w * 0.07f, p); p.style = Paint.Style.FILL
        if (lit) { p.color = 0x88FFD34D.toInt(); r.set(l - 10f, t - 10f, l + w + 10f, t + h + 10f); cv.drawRoundRect(r, 18f, 18f, p) }
        r.set(l, t, l + w, t + h); p.shader = LinearGradient(l, t, l + w, t + h, intArrayOf(0xFFF4F6FA.toInt(), 0xFFB4B8C2.toInt(), 0xFFE8EAF0.toInt(), 0xFF8A8E9A.toInt()), floatArrayOf(0f, 0.45f, 0.6f, 1f), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 10f, 10f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xFF6A6E7A.toInt(); cv.drawRoundRect(r, 10f, 10f, p); cv.drawLine(l + 4f, t + h * 0.2f, l + w - 4f, t + h * 0.2f, p); p.style = Paint.Style.FILL
        p.color = 0xFF50545E.toInt(); r.set(l + w * 0.14f, t + h * 0.12f, l + w * 0.24f, t + h * 0.28f); cv.drawRect(r, p); r.set(l + w * 0.76f, t + h * 0.12f, l + w * 0.86f, t + h * 0.28f); cv.drawRect(r, p)
        text(cv, label, cx, cy + h * 0.1f, h * 0.52f, 0xFF101014.toInt(), Paint.Align.CENTER, w - 14f); if (small.isNotEmpty()) text(cv, small, cx, t + h + 22f, 24f, gold, Paint.Align.CENTER)
    }
    override fun lobby(cv: Canvas, H: Float) {
        ladder(cv) { false }; val n = hub.lobby()
        neon(cv, 560f, 800f, 1360f, 900f, 20f, 0xF0101018.toInt(), gold, 4f); text(cv, if (n.isEmpty()) "Scan the code on the home screen to join" else "▲ ▼  ${hub.opts[hub.opt]}     OK to play", 960f, 850f, 40f, gold, Paint.Align.CENTER, 760f)
        text(cv, n.joinToString("   ") { it.name }, 960f, 940f, 34f, Color.WHITE, Paint.Align.CENTER, 1000f)
    }
    override fun game(cv: Canvas, H: Float, now: Long) {
        ladder(cv) { a -> (0 until 24).any { g.opened[it] && g.value[it] == a } }
        val name = if (g.together) "Team" else g.seats[g.who].name
        if (g.own >= 0) case(cv, 470f, 890f, 150f, "${g.own + 1}", true, if (g.together) "THE TEAM'S CASE" else "${name.uppercase()}'S CASE")
        if (!g.together) plate(cv, g.who, 1540f, 970f, true, w = 340f)
        when (g.step) {
            0 -> { neon(cv, 620f, 810f, 1300f, 900f, 20f, 0xF0101018.toInt(), gold, 4f); text(cv, "${g.seats[g.actor].name}, choose a case to keep", 960f, 855f, 40f, gold, Paint.Align.CENTER, 640f) }
            1 -> { neon(cv, 620f, 810f, 1300f, 900f, 20f, 0xF0101018.toInt(), gold, 4f); text(cv, "${g.seats[g.actor].name}: open ${g.toOpen} more case${if (g.toOpen == 1) "" else "s"}", 960f, 855f, 40f, Color.WHITE, Paint.Align.CENTER, 640f) }
            2, 3, 4 -> { neon(cv, 620f, 790f, 1300f, 920f, 16f, 0xFF0C0C10.toInt(), gold, 5f); r.set(632f, 846f, 1288f, 912f); p.shader = LinearGradient(0f, 846f, 0f, 912f, 0xFFFFE9A0.toInt(), 0xFFC8861A.toInt(), Shader.TileMode.CLAMP); cv.drawRoundRect(r, 10f, 10f, p); p.shader = null
                text(cv, if (g.step == 2) "BANKER'S OFFER" else if (g.step == 3) "LAST TWO CASES" else if (g.tookDeal) "DEAL DONE" else "$name WINS", 960f, 820f, 34f, Color.WHITE, Paint.Align.CENTER, 640f)
                text(cv, if (g.step == 2) Hub.cash(g.offer) else if (g.step == 3) "KEEP OR SWAP?" else Hub.cash(g.result), 960f, 880f, 56f, ink, Paint.Align.CENTER, 640f)
                if (g.step != 4) { button(cv, 640f, 940f, 940f, 1030f, if (g.step == 2) "DEAL" else "SWAP", 0xFF1E9A3C.toInt()); button(cv, 980f, 940f, 1280f, 1030f, if (g.step == 2) "NO DEAL" else "KEEP", 0xFFC0202C.toInt())
                    if (g.votes.isNotEmpty()) text(cv, "${if (g.together) "Votes" else "Audience"}: ${g.votes.values.count { it }} ${if (g.step == 2) "deal" else "swap"} · ${g.votes.values.count { !it }} ${if (g.step == 2) "no deal" else "keep"}", 960f, 1056f, 26f, soft, Paint.Align.CENTER) } }
        }
        if (g.opt == 0 && g.seats.size > 1) text(cv, g.seats.indices.joinToString("    ") { "${g.seats[it].name} ${if (it < g.played || (it == g.who && g.step == 4)) g.score(it) else "…"}" }, 960f, 214f, 26f, soft, Paint.Align.CENTER, 1000f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8312, 8313, 8314)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
