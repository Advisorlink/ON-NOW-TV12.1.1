package tv.onnow.battleships

import java.util.Random

class Player(val id: String, var name: String, var color: Int, val bot: Boolean = false) { var on = true; var wins = 0 }

/** A ship on the 10 x 10 sea: x across (A-J), y down (1-10), v means it points down. */
class Ship(val len: Int, val x: Int, val y: Int, val v: Boolean) {
    val cells: List<Int> = (0 until len).map { if (v) x + (y + it) * 10 else x + it + y * 10 }
    val fits get() = x >= 0 && y >= 0 && (if (v) x < 10 && y + len <= 10 else x + len <= 10 && y < 10)
}

object Fleet {
    val SIZES = intArrayOf(5, 4, 3, 3, 2)
    val NAMES = listOf("Carrier", "Battleship", "Cruiser", "Submarine", "Destroyer")
    fun valid(s: List<Ship>): Boolean {
        if (s.size != SIZES.size || s.indices.any { s[it].len != SIZES[it] || !s[it].fits }) return false
        val all = s.flatMap { it.cells }; return all.size == all.toSet().size
    }
    fun random(rng: Random): List<Ship> {
        val out = ArrayList<Ship>(); val used = HashSet<Int>()
        for (n in SIZES) while (true) {
            val v = rng.nextBoolean(); val s = Ship(n, rng.nextInt(if (v) 10 else 11 - n), rng.nextInt(if (v) 11 - n else 10), v)
            if (s.cells.none { it in used }) { out += s; used += s.cells; break }
        }
        return out
    }
}

/** Classic Battleships for two, one shot a turn, plus a one-time radar scan and a one-time row strike each. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 1 placing ships, 2 playing, 3 over
    var turn = 0
    var step = 0 // 0 aiming, 1 showing what the shot did
    var stepAt = 0L
    var ev = 0
    var winner = -1
    val fleets = Array(2) { emptyList<Ship>() }
    val ready = BooleanArray(2)
    val shots = Array(2) { IntArray(100) } // shots[c] landed in c's sea: 1 miss, 2 hit
    val scan = Array(2) { IntArray(100) } // what c's radar saw in the enemy sea: 1 ship, 2 empty
    val radar = IntArray(2); val strike = IntArray(2)
    var lastBy = -1; var lastKind = 0; var lastCells = IntArray(0); var lastHits = 0; var lastSunk = -1
    var emit: (String) -> Unit = {}
    private var games = 0
    val current: Player get() = players[turn]

    fun start(now: Long): Boolean {
        if (players.size != 2) return false
        players.sortBy { it.color }
        for (c in 0..1) { fleets[c] = Fleet.random(rng); ready[c] = players[c].bot; shots[c].fill(0); scan[c].fill(0); radar[c] = 1; strike[c] = 1 }
        phase = 1; winner = -1; lastBy = -1; lastCells = IntArray(0); step = 0; stepAt = now; ev++
        emit("Place your ships"); if (ready.all { it }) begin(now); return true
    }
    private fun begin(now: Long) { phase = 2; turn = games++ % 2; step = 0; stepAt = now; ev++; emit("${current.name} fires first") }

    fun place(p: Player, ships: List<Ship>, now: Long): Boolean {
        if (phase != 1 || p !in players || ready[p.color] || !Fleet.valid(ships)) return false
        fleets[p.color] = ships; ready[p.color] = true; ev++
        if (ready.all { it }) begin(now); return true
    }
    fun sunk(c: Int, s: Ship) = s.cells.all { shots[c][it] == 2 }
    fun left(c: Int) = fleets[c].count { !sunk(c, it) }

    /** kind 0 one shot, 1 radar over a 3 x 3 patch, 2 strike along the whole row. */
    fun fire(p: Player, i: Int, kind: Int, now: Long): Boolean {
        if (phase != 2 || step != 0 || p !== current || i !in 0..99) return false
        val me = turn; val t = 1 - me
        val cells = when (kind) {
            0 -> if (shots[t][i] == 0) intArrayOf(i) else return false
            1 -> { if (radar[me] < 1) return false; val cx = (i % 10).coerceIn(1, 8); val cy = (i / 10).coerceIn(1, 8); IntArray(9) { cx - 1 + it % 3 + (cy - 1 + it / 3) * 10 } }
            2 -> { if (strike[me] < 1) return false; val row = (0..9).map { it + i / 10 * 10 }.filter { shots[t][it] == 0 }; if (row.isEmpty()) return false; row.toIntArray() }
            else -> return false
        }
        val ship = fleets[t].flatMap { it.cells }.toSet()
        val before = fleets[t].map { sunk(t, it) }
        lastHits = 0; lastSunk = -1
        if (kind == 1) {
            radar[me]--
            for (c in cells) { scan[me][c] = if (c in ship) 1 else 2; if (c in ship && shots[t][c] == 0) lastHits++ }
            emit("${p.name} scans with radar")
        } else {
            if (kind == 2) strike[me]--
            for (c in cells) { val h = c in ship; shots[t][c] = if (h) 2 else 1; if (h) lastHits++ }
            fleets[t].forEachIndexed { k, s -> if (!before[k] && sunk(t, s)) lastSunk = k }
            if (left(t) == 0) winner = me
            emit(if (winner >= 0) "${p.name} sinks the last ship!" else if (lastSunk >= 0) "${p.name} sank the ${Fleet.NAMES[lastSunk]}!" else if (lastHits > 0) "Hit!" else "Miss")
        }
        lastBy = me; lastKind = kind; lastCells = cells; step = 1; stepAt = now; ev++
        return true
    }

    /** Moves the clock on. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 2) return false
        val age = now - stepAt
        if (step == 1) {
            if (age < (if (lastKind == 2) 2400 else 1600)) return false
            if (winner >= 0) { phase = 3; players[winner].wins++; emit("${players[winner].name} wins!") } else { turn = 1 - turn; step = 0; stepAt = now }
            ev++; return true
        }
        if (current.bot && age > 1200) return fire(current, aim(1 - turn), 0, now)
        return false
    }

    /** The computer: finish off a ship it has found, otherwise search every second square. */
    private fun aim(t: Int): Int {
        val s = shots[t]; val live = fleets[t].filter { !sunk(t, it) }.flatMap { it.cells }.filter { s[it] == 2 }.toSet()
        val score = HashMap<Int, Int>()
        for (h in live) for (d in 0..3) {
            val dx = intArrayOf(1, -1, 0, 0)[d]; val dy = intArrayOf(0, 0, 1, -1)[d]
            val x = h % 10 + dx; val y = h / 10 + dy; if (x !in 0..9 || y !in 0..9) continue
            val n = x + y * 10; if (s[n] != 0) continue
            val bx = h % 10 - dx; val by = h / 10 - dy; val inline = bx in 0..9 && by in 0..9 && (bx + by * 10) in live
            score[n] = maxOf(score[n] ?: 0, if (inline) 3 else 1)
        }
        if (score.isNotEmpty()) { val top = score.values.maxOf { it }; val c = score.filter { it.value == top }.keys.sorted(); return c[rng.nextInt(c.size)] }
        val free = (0..99).filter { s[it] == 0 }; val pool = free.filter { (it % 10 + it / 10) % 2 == 0 }.ifEmpty { free }
        return pool[rng.nextInt(pool.size)]
    }
}
