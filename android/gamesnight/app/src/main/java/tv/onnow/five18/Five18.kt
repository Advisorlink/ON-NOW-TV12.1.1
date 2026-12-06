package tv.onnow.five18

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONObject
import tv.onnow.adult.*
import tv.onnow.kit.*
import java.io.InputStream

/** 5 Second Rule Uncensored: say three answers out loud in five seconds, then the room votes on whether you made it. */
class Hub(port: Int, asset: (String) -> InputStream?) : AdultHub(port, "five18", asset) {
    companion object { const val READY = 30000L; const val GO = 5000L; const val VOTE = 15000L; const val SHOW = 3500L }
    override val rounds = 3
    /** step: 0 getting ready, 1 the five seconds, 2 the vote, 3 the outcome. votes: -1 none, 0 no, 1 yes. */
    var turn = 0; var card = ""; var got = 0; var votes = IntArray(0); var pass = false
    private var pile = Pile { emptyList() }
    override fun begin(now: Long) { pts = IntArray(seats.size); roundNo = 0; turn = 0; pile = Pile { deck("five") }; open(now) }
    private fun open(now: Long) { card = pile.next(); got = 0; votes = IntArray(seats.size) { -1 }; step = 0; until = now + READY; sound(4) }
    private fun go(now: Long) { step = 1; until = now + GO; sound(0) }
    private fun result(now: Long) {
        val yes = votes.count { it == 1 }; val no = votes.count { it == 0 }; pass = if (yes + no > 0) yes >= no else got >= 3
        if (pass) pts[turn]++; step = 3; until = now + SHOW; say(seats[turn].name + (if (pass) " gets the point!" else " misses out")); sound(if (pass) 3 else 2)
    }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        when (t) {
            "go" -> { if (step != 0 || seat != turn) return false; go(now); return true }
            "tap" -> { if (step != 1 || seat != turn || got >= 3) return false; got++; sound(1); return true }
            "vote" -> { val v = m.optInt("v", -1); if (step != 2 || seat == turn || votes[seat] != -1 || v !in 0..1) return false; votes[seat] = v
                if (seats.indices.all { it == turn || votes[it] != -1 || !seats[it].on }) result(now); return true }
            "end" -> { if (!isHost(p)) return false; finish(); return true }
        }
        return false
    }
    override fun tick(now: Long): Boolean {
        when (step) {
            0 -> if (autoAll || now >= until) { go(now); return true } else return beat(now)
            1 -> if (autoAll || now >= until) { if (autoAll) got = rng.nextInt(4); step = 2; until = now + VOTE; sound(2); return true } else return beat(now)
            2 -> { if (autoAll) for (s in seats.indices) if (s != turn) votes[s] = rng.nextInt(2); if (autoAll || now >= until) { result(now); return true }; return beat(now) }
            else -> if (now >= until) { turn++; if (turn >= seats.size) { turn = 0; roundNo++ }; if (roundNo >= rounds) finish() else open(now); return true }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        base(o, now).put("turn", turn).put("turnName", seats[turn].name).put("card", card).put("got", got).put("pass", pass).put("voted", if (seat >= 0) votes[seat] else -1).put("yes", votes.count { it == 1 }).put("no", votes.count { it == 0 })
    }
}

/** A chrome stopwatch on the table sweeps through the five seconds, and three lamps light as the answers are counted. */
class Table(ctx: Context, private val g: Hub) : Stage(ctx, g) {
    override fun frame(now: Long) {
        floor(now); if (g.phase == 0 || g.seats.isEmpty()) { idle(); return }
        val run = if (g.step == 1) 1f - maxOf(0L, g.until - System.currentTimeMillis()) / Hub.GO.toFloat() else if (g.step == 0) 0f else 1f; val yaw = 180f - run * 360f
        useLit(); put(M.DISC, 0xD8DEEA, 0f, 0f, 0.75f, 1.5f, 0.5f, 1.5f, spec = 1f, rim = 1f); put(M.DISC, 0x16060F, 0f, 0.06f, 0.75f, 1.28f, 0.4f, 1.28f, spec = 1f, rim = 0.6f)
        put(M.ROD, 0xD8DEEA, 0f, 0f, -0.12f, 0.2f, 0.22f, 0.2f, spec = 1f, rim = 1f); put(M.ROD, 0xFF2D46, 0f, 0.16f, 0.75f, 0.06f, 0.56f, 0.06f, yaw = yaw, rx = 90f, spec = 1f, rim = 1f); put(M.BALL, 0xF4F0F0, 0f, 0.12f, 0.75f, 0.14f, 0.14f, 0.14f, spec = 1f, rim = 1f)
        for (i in 0..2) put(M.BALL, if (g.got > i) 0x2FD46E else 0x3A1030, (i - 1) * 0.55f, 0.15f, 1.75f, 0.3f, 0.3f, 0.3f, spec = 1f, rim = 1f)
        cup(-2.0f, -0.2f, 1.2f); cup(2.0f, -0.2f, 1.2f, 0xB04DFF); useFlat()
        val head = g.seats[g.turn].name.uppercase() + "'S TURN"; val body = if (g.step == 0) "GET READY…" else g.card.uppercase()
        stand(slot(0, head + body) { face(body, 1100, 500, 0xF214060E.toInt(), Color.WHITE, red, head, true) }, 0f, -1.05f, 2.9f, 1.32f); tint(0xFFFFFF, 1f)
    }
}

class Hud(ctx: Context, h: Hub) : AdultHud(ctx, h, "5 SECOND RULE UNCENSORED", "five18") {
    private val g = h
    override fun play(cv: Canvas, H: Float, now: Long) {
        roster(cv, { it == g.turn })
        val name = g.seats[g.turn].name; val ms = if (g.step == 1) maxOf(0L, g.until - now) else if (g.step == 0) Hub.GO else 0L
        clock(cv, 1760f, 440f, 110f, (ms + 999) / 1000, 5, "SECONDS")
        text(cv, when (g.step) { 0 -> "$name: press GO on your phone, then say three answers out loud"; 1 -> "GO GO GO! Tap your phone for each answer"
            2 -> "Did $name name three? Everyone else votes on their phone (${g.left(now)})"; else -> if (g.pass) "$name gets the point!" else "No point for $name" }, 1175f, H - 50f, if (g.step == 3) 56f else 36f, if (g.step == 3) (if (g.pass) green else gold) else rose, Paint.Align.CENTER, 1380f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8412, 8413, 8414)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
