package tv.onnow.tod

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.json.JSONObject
import tv.onnow.adult.*
import tv.onnow.kit.*
import java.io.InputStream

/** Truth or Dare: on your turn pick one, then do it for a point or use your one skip. */
class Hub(port: Int, asset: (String) -> InputStream?) : AdultHub(port, "tod", asset) {
    companion object { const val CHOOSE = 20000L; const val DO = 180000L; const val SHOW = 3500L }
    override val rounds = 5
    /** step: 0 choosing, 1 doing it, 2 the outcome. kind: 0 truth, 1 dare. */
    var turn = 0; var kind = 0; var card = ""; var skips = IntArray(0); var done = false
    private var truth = Pile { emptyList() }; private var dare = Pile { emptyList() }
    override fun begin(now: Long) { pts = IntArray(seats.size); skips = IntArray(seats.size) { 1 }; roundNo = 0; turn = 0; truth = Pile { deck("truth") }; dare = Pile { deck("dare") }; open(now) }
    private fun open(now: Long) { step = 0; card = ""; until = now + CHOOSE; sound(4) }
    private fun choose(k: Int, now: Long) { kind = k; card = (if (k == 0) truth else dare).next(); step = 1; until = now + DO; sound(0) }
    private fun close(ok: Boolean, now: Long) { done = ok; if (ok) pts[turn]++; step = 2; until = now + SHOW; say(seats[turn].name + (if (ok) " did it!" else " skipped")); sound(if (ok) 3 else 2) }
    override fun act(p: P, seat: Int, t: String, m: JSONObject, now: Long): Boolean {
        when (t) {
            "choose" -> { val k = m.optInt("k", -1); if (step != 0 || seat != turn || k !in 0..1) return false; choose(k, now); return true }
            "done" -> { if (step != 1 || seat != turn) return false; close(true, now); return true }
            "skip" -> { if (step != 1 || !(seat == turn && skips[seat] > 0 || isHost(p) && seat != turn)) return false; if (seat == turn) skips[seat]--; close(false, now); return true }
            "end" -> { if (!isHost(p)) return false; finish("completed"); return true }
        }
        return false
    }
    override fun tick(now: Long): Boolean {
        when (step) {
            0 -> if (autoAll || now >= until) { choose(rng.nextInt(2), now); return true } else return beat(now)
            1 -> if (autoAll) { close(rng.nextBoolean(), now); return true } else if (now >= until) { close(false, now); return true }
            else -> if (now >= until) { turn++; if (turn >= seats.size) { turn = 0; roundNo++ }; if (roundNo >= rounds) finish("completed") else open(now); return true }
        }
        return false
    }
    override fun view(o: JSONObject, seat: Int, now: Long) {
        base(o, now).put("turn", turn).put("turnName", seats[turn].name).put("kind", kind).put("card", card).put("done", done).put("skips", if (seat >= 0) skips[seat] else 0)
    }
}

/** A bottle spins on the table while the player chooses, then points at Truth or Dare and the challenge card stands up. */
class Table(ctx: Context, private val g: Hub) : Stage(ctx, g) {
    private var ang = 0f
    private fun bottle(x: Float, z: Float) { val d = Math.toRadians(ang.toDouble()); val s = kotlin.math.sin(d).toFloat(); val c = kotlin.math.cos(d).toFloat()
        put(M.ROD, 0x1F9A52, x - 0.5f * s, 0.14f, z - 0.5f * c, 0.28f, 0.62f, 0.28f, yaw = ang, rx = 90f, spec = 1f, rim = 1f)
        put(M.ROD, 0x27B866, x + 0.12f * s, 0.14f, z + 0.12f * c, 0.11f, 0.34f, 0.11f, yaw = ang, rx = 90f, spec = 1f, rim = 1f)
        put(M.ROD, 0xFFD34D, x + 0.44f * s, 0.14f, z + 0.44f * c, 0.13f, 0.06f, 0.13f, yaw = ang, rx = 90f, spec = 1f, rim = 1f) }
    override fun frame(now: Long) {
        floor(now); if (g.phase == 0 || g.seats.isEmpty()) { idle(); return }
        val chosen = g.step > 0; val want = if (g.kind == 0) -90f else 90f
        if (!chosen) ang = (ang + dt * 0.4f) % 360f else { var d = (want - ang) % 360f; if (d > 180f) d -= 360f; if (d < -180f) d += 360f; ang += d * (if (rec != null) 1f else 0.12f) }
        useLit(); put(M.DISC, 0x8A3CFF, -1.55f, 0f, 0.7f, 1.0f, 0.3f, 1.0f, spec = 1f, rim = 1f); put(M.DISC, 0xFF2D46, 1.55f, 0f, 0.7f, 1.0f, 0.3f, 1.0f, spec = 1f, rim = 1f)
        bottle(0f, 0.75f); cup(-2.0f, -0.4f, 1.2f); cup(2.0f, -0.4f, 1.2f); useFlat()
        stand(slot(1, "t") { face("TRUTH", 420, 190, 0xF0200A40.toInt(), Color.WHITE, purple, centre = true) }, -1.55f, 0.55f, 0.95f, 0.43f, 75f, if (chosen && g.kind == 1) 0.3f else 1f)
        stand(slot(2, "d") { face("DARE", 420, 190, 0xF0500A14.toInt(), Color.WHITE, red, centre = true) }, 1.55f, 0.55f, 0.95f, 0.43f, 75f, if (chosen && g.kind == 0) 0.3f else 1f)
        if (chosen) stand(slot(0, g.card) { face(g.card, 1100, 500, 0xF214060E.toInt(), Color.WHITE, if (g.kind == 0) purple else red, (if (g.kind == 0) "TRUTH" else "DARE") + " FOR " + g.seats[g.turn].name.uppercase(), true) }, 0f, -1.05f, 2.9f, 1.32f)
        tint(0xFFFFFF, 1f)
    }
}

class Hud(ctx: Context, h: Hub) : AdultHud(ctx, h, "TRUTH OR DARE", "tod") {
    private val g = h
    override fun play(cv: Canvas, H: Float, now: Long) {
        roster(cv, { it == g.turn }, { if (g.skips.getOrElse(it) { 0 } > 0) "1 skip left" else "No skips left" })
        val name = g.seats[g.turn].name
        if (g.step == 0) { text(cv, "$name: Truth or Dare?", 1175f, 360f, 70f, Color.WHITE, Paint.Align.CENTER, 1000f); clock(cv, 1760f, 440f, 110f, g.left(now), Hub.CHOOSE / 1000, "ON YOUR PHONE") }
        text(cv, when (g.step) { 0 -> "The bottle is spinning… choose on your phone"; 1 -> "$name: press Done on your phone when you have finished"; else -> if (g.done) "$name did it!  +1" else "$name skipped" }, 1175f, H - 50f, if (g.step == 2) 56f else 36f, if (g.step == 2) (if (g.done) green else gold) else rose, Paint.Align.CENTER, 1380f)
    }
}

class MainActivity : GameActivity() {
    override val ports = intArrayOf(8382, 8383, 8384)
    override fun hub(port: Int, asset: (String) -> InputStream?) = Hub(port, asset)
    override fun scene(h: GameHub) = Table(this, h as Hub)
    override fun hud(h: GameHub) = Hud(this, h as Hub)
}
