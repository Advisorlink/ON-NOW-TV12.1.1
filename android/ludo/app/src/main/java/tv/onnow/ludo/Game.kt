package tv.onnow.ludo

import java.util.Random

class Player(val id: String, var name: String, var color: Int, val bot: Boolean = false) { var on = true; var wins = 0 }

/** Board geometry in cell units: 15 x 15 cells, x to the right, y toward the viewer. Colours go clockwise: 0 red (top-left), 1 blue, 2 yellow, 3 green. */
object Track {
    private val RED: Array<FloatArray> = run {
        val c = ArrayList<IntArray>()
        for (x in 1..5) c += intArrayOf(x, 6); for (y in 5 downTo 0) c += intArrayOf(6, y); c += intArrayOf(7, 0)
        for (y in 0..5) c += intArrayOf(8, y); for (x in 9..14) c += intArrayOf(x, 6); c += intArrayOf(14, 7)
        for (x in 14 downTo 9) c += intArrayOf(x, 8); for (y in 9..14) c += intArrayOf(8, y); c += intArrayOf(7, 14)
        for (y in 14 downTo 9) c += intArrayOf(6, y); for (x in 5 downTo 0) c += intArrayOf(x, 8); c += intArrayOf(0, 7); c += intArrayOf(0, 6)
        Array(c.size) { floatArrayOf(c[it][0] + 0.5f, c[it][1] + 0.5f) }
    }
    const val HOME = 56
    /** Squares where a piece cannot be captured: the four start squares and the four stars. */
    val SAFE = setOf(0, 8, 13, 21, 26, 34, 39, 47)
    private val YARD = arrayOf(floatArrayOf(2f, 2f), floatArrayOf(4f, 2f), floatArrayOf(2f, 4f), floatArrayOf(4f, 4f))
    private fun turn(p: FloatArray, times: Int): FloatArray { var x = p[0]; var y = p[1]; repeat(times) { val t = x; x = 15f - y; y = t }; return floatArrayOf(x, y) }
    fun abs(color: Int, prog: Int) = (13 * color + prog) % 52
    fun track(i: Int) = RED[i]
    fun yard(color: Int, piece: Int) = turn(YARD[piece], color)
    /** Where a piece of this colour stands after `prog` steps (0 = its start square, 51..55 = home column, 56 = home). */
    fun cell(color: Int, prog: Int): FloatArray = turn(when {
        prog <= 50 -> RED[prog]
        prog < HOME -> floatArrayOf(prog - 50 + 0.5f, 7.5f)
        else -> floatArrayOf(6.55f, 7.5f)
    }, color)
    fun at(color: Int, piece: Int, f: Float): FloatArray {
        if (f <= -1f) return yard(color, piece)
        val a = if (f < 0f) yard(color, piece) else cell(color, f.toInt().coerceAtMost(HOME)); val b = cell(color, (if (f < 0f) 0 else f.toInt() + 1).coerceAtMost(HOME))
        val t = if (f < 0f) f + 1f else f - f.toInt()
        return floatArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
    }
}

/** Classic Ludo. The opening roll-off puts the highest roller's first piece on the board; everyone else needs a six to leave home. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 1 roll-off, 2 playing, 3 over
    var turn = 0
    var step = 0 // 0 waiting for the roll, 1 choosing a piece, 2 pause (no move or roll-off result), 3 piece moving
    var stepAt = 0L
    var die = 0; var rolls = 0
    val prog = Array(4) { IntArray(4) { -1 } }
    var moves = IntArray(0)
    var winner = -1
    var emit: (String) -> Unit = {}
    private var sixes = 0; private var extra = false; private var moveMs = 0L
    private var contenders = ArrayList<Int>(); private var rollIdx = 0; private val rolled = IntArray(4)
    val current: Player get() = players[turn]

    fun start(now: Long): Boolean {
        if (players.size !in 2..4) return false
        players.sortBy { it.color }
        prog.forEach { it.fill(-1) }
        contenders = ArrayList(players.indices.toList()); rollIdx = 0; turn = 0; step = 0; stepAt = now; die = 0; sixes = 0; winner = -1; moves = IntArray(0); phase = 1
        emit("Everyone rolls. Highest roll starts on the board"); return true
    }

    fun captures(color: Int, np: Int): Boolean {
        if (np > 50) return false
        val a = Track.abs(color, np); if (a in Track.SAFE) return false
        return players.any { o -> o.color != color && prog[o.color].any { it in 0..50 && Track.abs(o.color, it) == a } }
    }
    private fun dest(color: Int, piece: Int): Int { val p = prog[color][piece]; return if (p < 0) (if (die == 6) 0 else -1) else if (p + die <= Track.HOME) p + die else -1 }
    fun describe(color: Int, piece: Int): String {
        val np = dest(color, piece)
        return (if (prog[color][piece] < 0) "Leave home" else if (np == Track.HOME) "Go home!" else "Move $die") + (if (captures(color, np)) " · capture!" else "")
    }

    fun roll(p: Player, now: Long): Boolean {
        if ((phase != 1 && phase != 2) || step != 0 || current !== p) return false
        die = 1 + rng.nextInt(6); rolls++; stepAt = now
        if (phase == 1) { rolled[turn] = die; step = 2; return true }
        val c = p.color
        if (die == 6 && ++sixes == 3) { sixes = 0; extra = false; moves = IntArray(0); step = 2; emit("Three sixes! ${p.name} loses the turn"); return true }
        moves = (0..3).filter { dest(c, it) >= 0 }.toIntArray()
        if (moves.isEmpty()) { extra = die == 6; step = 2 } else step = 1
        return true
    }

    fun move(p: Player, piece: Int, now: Long): Boolean {
        if (phase != 2 || step != 1 || current !== p || piece !in moves) return false
        val c = p.color; val was = prog[c][piece]; val np = dest(c, piece); val hit = captures(c, np)
        if (hit) { val a = Track.abs(c, np); for (o in players) if (o.color != c) for (i in 0..3) if (prog[o.color][i] in 0..50 && Track.abs(o.color, prog[o.color][i]) == a) prog[o.color][i] = -1 }
        prog[c][piece] = np; moves = IntArray(0); stepAt = now
        moveMs = (if (was < 0) 1 else die) * 150L + 500L
        if (hit) emit("${p.name} captures! Roll again") else if (np == Track.HOME) emit("${p.name} gets a piece home! Roll again")
        if (prog[c].all { it == Track.HOME }) { phase = 3; winner = turn; p.wins++; emit("${p.name} wins!"); return true }
        extra = die == 6 || hit || np == Track.HOME; step = 3
        return true
    }

    /** The move a computer player (or an absent one) makes. */
    fun best(): Int {
        val c = current.color
        return moves.maxByOrNull { i ->
            val p = prog[c][i]; val np = dest(c, i)
            (if (captures(c, np)) 1000 else 0) + (if (np == Track.HOME) 500 else 0) + (if (p < 0) 300 else 0) + (if (np <= 50 && Track.abs(c, np) in Track.SAFE) 120 else 0) + (if (p in 0..50 && np > 50) 80 else 0) + np
        } ?: -1
    }

    private fun next(now: Long) {
        if (!extra) { sixes = 0; turn = (turn + 1) % players.size }
        extra = false; step = 0; stepAt = now
    }

    /** Moves the clock on. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 1 && phase != 2) return false
        val age = now - stepAt; val p = current; val auto = p.bot || (!p.on && age > 4000) || age > 60000
        when (step) {
            0 -> if (auto && age > 900) return roll(p, now)
            1 -> if ((auto && age > 800) || (moves.size == 1 && age > 500)) return move(p, if (moves.size == 1) moves[0] else best(), now)
            2 -> if (age > 1100) {
                if (phase == 2) { next(now); return true }
                if (++rollIdx < contenders.size) { turn = contenders[rollIdx]; step = 0; stepAt = now; return true }
                val top = contenders.maxOf { rolled[it] }; val tied = contenders.filter { rolled[it] == top }
                if (tied.size > 1) { contenders = ArrayList(tied); rollIdx = 0; turn = tied[0]; step = 0; stepAt = now; emit("Tie on $top! Roll again"); return true }
                turn = tied[0]; prog[current.color][0] = 0; phase = 2; step = 0; stepAt = now; sixes = 0; extra = false
                emit("${current.name} rolled highest and starts on the board"); return true
            }
            3 -> if (age > moveMs) { next(now); return true }
        }
        return false
    }
}
