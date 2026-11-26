package tv.onnow.snakes

import java.util.Random
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

class Player(val id: String, var name: String, var color: Int, val bot: Boolean = false) { var on = true; var wins = 0 }

/** Board geometry in cell units: 10 x 10, x to the right, y away from the viewer. Square 1 is bottom-left and the rows snake upward. */
object Track {
    val LADDERS = linkedMapOf(4 to 25, 8 to 29, 43 to 77, 52 to 71)
    val SNAKES = linkedMapOf(98 to 60, 93 to 74, 66 to 27, 39 to 3, 49 to 11)
    fun jump(n: Int) = LADDERS[n] ?: SNAKES[n] ?: n
    fun cell(n: Int): FloatArray { val r = (n - 1) / 10; val i = (n - 1) % 10; return floatArrayOf((if (r % 2 == 0) i else 9 - i) + 0.5f, r + 0.5f) }
    /** Where a piece is part-way along a ladder (straight) or a snake (the same wiggle as the 3D model). */
    fun slide(from: Int, to: Int, t: Float): FloatArray {
        val a = cell(from); val b = cell(to); val dx = b[0] - a[0]; val dy = b[1] - a[1]
        val x = a[0] + dx * t; val y = a[1] + dy * t
        if (to > from) return floatArrayOf(x, y)
        val len = hypot(dx, dy); val w = maxOf(1f, floor(len / 2.5f + 0.5f))
        val o = 0.45f * sin(2 * PI * w * t).toFloat() * sin(PI * t).toFloat()
        return floatArrayOf(x - dy / len * o, y + dx / len * o)
    }
}

/** Classic Snakes & Ladders: exact roll to land on 100, and a six rolls again. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 2 playing, 3 over
    var turn = 0
    var step = 0 // 0 waiting for the roll, 2 pause (roll too high), 3 piece moving
    var stepAt = 0L
    var die = 0; var rolls = 0
    val pos = IntArray(4) { -1 }
    val via = IntArray(4) { -1 }
    var jump = 0 // the move being shown: 1 ladder, 2 snake
    var winner = -1
    var emit: (String) -> Unit = {}
    private var extra = false; private var moveMs = 0L
    val current: Player get() = players[turn]

    fun start(now: Long): Boolean {
        if (players.size !in 2..4) return false
        players.sortBy { it.color }
        pos.fill(-1); via.fill(-1); players.forEach { pos[it.color] = 0; via[it.color] = 0 }
        turn = 0; step = 0; stepAt = now; die = 0; jump = 0; winner = -1; extra = false; phase = 2
        emit("${current.name} rolls first"); return true
    }

    fun roll(p: Player, now: Long, d: Int = 1 + rng.nextInt(6)): Boolean {
        if (phase != 2 || step != 0 || current !== p) return false
        die = d; rolls++; stepAt = now; extra = d == 6; jump = 0
        val c = p.color; val np = pos[c] + d
        if (np > 100) { step = 2; emit("${p.name} needs exactly ${100 - pos[c]} to finish"); return true }
        val end = Track.jump(np); via[c] = np; pos[c] = end
        jump = if (end > np) 1 else if (end < np) 2 else 0
        moveMs = 650L + d * 230L + (if (jump != 0) 1500L else 300L)
        step = 3; return true
    }

    private fun next(now: Long) {
        if (!extra) turn = (turn + 1) % players.size
        extra = false; step = 0; stepAt = now
    }

    /** Moves the clock on. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 2) return false
        val age = now - stepAt; val p = current; val auto = p.bot || (!p.on && age > 4000) || age > 60000
        when (step) {
            0 -> if (auto && age > 900) return roll(p, now)
            2 -> if (age > 1500) { next(now); return true }
            3 -> if (age > moveMs) {
                val sq = pos[p.color]
                if (sq == 100) { phase = 3; winner = turn; p.wins++; emit("${p.name} wins!"); return true }
                if (jump == 1) emit("${p.name} climbs a ladder to $sq!") else if (jump == 2) emit("A snake! ${p.name} slides down to $sq") else if (extra) emit("Six! ${p.name} rolls again")
                next(now); return true
            }
        }
        return false
    }
}
