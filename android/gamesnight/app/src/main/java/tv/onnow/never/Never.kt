package tv.onnow.never

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONArray
import org.json.JSONObject
import tv.onnow.adult.*
import tv.onnow.kit.*
import java.io.InputStream

/** Never Have I Ever: a statement goes up, everyone answers Have or Haven't in secret, then the room sees who has. */
class Hub(port: Int, asset: (String) -> InputStream?) : AdultHub(port, "never", asset) {
    companion object { const val ANSWER = 20000L; const val SHOW = 9000L }
    override val rounds = 10
    /** step: 0 answering, 1 the reveal. ans: -1 no answer, 0 haven't, 1 have. */
    var card = ""; var ans = IntArray(0)
    private var pile = Pile { emptyList() }
    override fun begin(now: Long) { pts = IntArray(seats.size); roundNo = 0; pile = Pile { deck("never") }; deal(now) }
    private fun deal(now: Long) { card = pile.next(); ans = IntArray(seats.size) { -1 }; step = 0; until = now + ANSWER; sound(4) }
    private fun reveal(now: Long) { for (s in seats.indices) if (ans[s] == 1) pts[s]++; step = 1; until = now + SHOW; sound(0) }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        when (t) {
            "ans" -> { val v = m.optInt("v", -1); if (step != 0 || ans[seat] != -1 || v !in 0..1) return false; ans[seat] = v; if (seats.indices.all { ans[it] != -1 || !seats[it].on }) reveal(now); return true }
            "next" -> { if (!isHost(p) || step != 1) return false; until = now; return true }
            "end" -> { if (!isHost(p)) return false; finish("confessions"); return true }
        }
        return false
    }
    override fun tick(now: Long): Boolean {
        if (step == 0) { if (autoAll) for (s in seats.indices) ans[s] = rng.nextInt(2); if (autoAll || now >= until) { reveal(now); return true }; return beat(now) }
        if (now >= until) { roundNo++; if (roundNo >= rounds) finish("confessions") else deal(now); return true }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        base(o, now).put("card", card).put("mine", if (seat >= 0) ans[seat] else -1).put("sent", ans.count { it != -1 }).put("need", seats.size)
        if (step == 1) o.put("ans", JSONArray(ans.toList()))
    }
}

/** The statement stands at the back; every player has a cup that stays up for Have and is knocked over for Haven't. */
class Table(ctx: Context, private val g: Hub) : Stage(ctx, g) {
    override fun frame(now: Long) {
        floor(now); if (g.phase == 0 || g.seats.isEmpty()) { idle(); return }
        val n = g.seats.size; val gap = minOf(0.6f, 3.8f / n); useLit()
        for (i in 0 until n) { val x = (i - (n - 1) / 2f) * gap; val a = g.ans.getOrElse(i) { -1 }
            if (g.step == 0) cup(x, 0.95f, 1.5f, if (a == -1) 0x5A1424 else 0xE0182C) else cup(x, 0.95f, 1.5f, if (a == 1) 0x2FD46E else if (a == 0) 0xE0182C else 0x5A1424, a == 0) }
        useFlat(); stand(slot(0, g.card) { face(g.card, 1100, 500, 0xF214060E.toInt(), Color.WHITE, red, "NEVER HAVE I EVER", true) }, 0f, -1.05f, 2.9f, 1.32f)
        for (i in 0 until n) stand(slot(1 + i, g.seats[i].name) { face(g.seats[i].name, 240, 70, 0xE614060E.toInt(), Color.WHITE, if (i % 2 == 0) red else purple, centre = true) }, (i - (n - 1) / 2f) * gap, 1.55f, gap - 0.03f, (gap - 0.03f) * 0.3f, 58f)
        tint(0xFFFFFF, 1f)
    }
}

class Hud(ctx: Context, h: Hub) : AdultHud(ctx, h, "NEVER HAVE I EVER", "never") {
    private val g = h
    override fun play(cv: Canvas, H: Float, now: Long) {
        roster(cv, { false }, { if (g.step == 0) (if (g.ans.getOrElse(it) { -1 } != -1) "Answered" else "") else when (g.ans.getOrElse(it) { -1 }) { 1 -> "Have"; 0 -> "Haven't"; else -> "No answer" } })
        if (g.step == 0) { clock(cv, 1760f, 440f, 110f, g.left(now), Hub.ANSWER / 1000); text(cv, "Answer in secret on your phone: ${g.ans.count { it != -1 }} of ${g.seats.size} in", 1175f, H - 50f, 36f, rose, Paint.Align.CENTER, 1380f) }
        else { val have = g.seats.indices.filter { g.ans[it] == 1 }; val not = g.seats.indices.filter { g.ans[it] == 0 }
            text(cv, "HAVE (${have.size}): " + have.joinToString(", ") { g.seats[it].name }.ifEmpty { "nobody" }, 1175f, H - 92f, 36f, green, Paint.Align.CENTER, 1380f)
            text(cv, "HAVEN'T (${not.size}): " + not.joinToString(", ") { g.seats[it].name }.ifEmpty { "nobody" }, 1175f, H - 44f, 36f, 0xFFFF8A96.toInt(), Paint.Align.CENTER, 1380f) }
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8402, 8403, 8404)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
