package tv.onnow.mousetrap

import java.util.Random

class Mouse(val id: String, var name: String, var color: Int) {
    var pos = 0; var cheese = 0; var alive = true; var on = true; var wins = 0
}

object Tiles {
    const val N = 32; const val PARTS = 6; const val CAGE = 14
    const val NORMAL = 0; const val START = 1; const val BUILD = 2; const val CHEESE = 3; const val DANGER = 4; const val AGAIN = 5
    val type = IntArray(N).also { t ->
        t[0] = START
        intArrayOf(2, 5, 9, 12, 16, 19, 22, 26, 29).forEach { t[it] = BUILD }
        intArrayOf(3, 8, 13, 18, 23, 28).forEach { t[it] = CHEESE }
        intArrayOf(6, 14, 20, 27, 31).forEach { t[it] = DANGER }
        intArrayOf(11, 25).forEach { t[it] = AGAIN }
    }
}

sealed class Ev {
    class Roll(val seat: Int, val n: Int) : Ev()
    class Move(val seat: Int, val from: Int, val steps: Int) : Ev()
    class Jump(val seat: Int, val to: Int) : Ev()
    class Build(val part: Int) : Ev()
    class Trap(val caught: List<Int>, val missed: List<Int>) : Ev()
    object Reset : Ev()
    class Msg(val text: String) : Ev()
}

/** Classic flow: roll, move, build the trap piece by piece, then crank it to catch the others. Last mouse free wins. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Mouse>()
    var phase = 0 // 0 lobby, 1 playing, 2 over
    var turn = 0
    var step = 0 // 0 roll, 1 build, 2 crank, 3 lure
    var built = 0
    var die = 0
    var round = 0
    var winner = -1
    var moves = 0
    var emit: (Ev) -> Unit = {}
    val current: Mouse get() = players[turn]

    fun start(): Boolean {
        if (players.size < 2) return false
        players.forEach { it.pos = 0; it.cheese = 0; it.alive = true }
        built = 0; die = 0; step = 0; winner = -1; turn = rng.nextInt(players.size); phase = 1; round++; moves++
        emit(Ev.Reset); emit(Ev.Msg("${current.name} goes first"))
        return true
    }

    fun victims(): List<Int> = players.indices.filter { it != turn && players[it].alive && Tiles.type[players[it].pos] == Tiles.DANGER }
    fun targets(): List<Int> = players.indices.filter { it != turn && players[it].alive }

    private fun next() {
        step = 0
        do { turn = (turn + 1) % players.size } while (!players[turn].alive)
        moves++
    }

    fun roll(p: Mouse): Boolean {
        if (phase != 1 || current !== p || step != 0) return false
        val n = 1 + rng.nextInt(6); die = n
        val from = p.pos; p.pos = (from + n) % Tiles.N
        emit(Ev.Roll(turn, n)); emit(Ev.Move(turn, from, n))
        if (from + n >= Tiles.N) { p.cheese++; emit(Ev.Msg("${p.name} passed Start: +1 cheese")) }
        when (Tiles.type[p.pos]) {
            Tiles.BUILD -> if (built < Tiles.PARTS) { step = 1; moves++ } else crank(p)
            Tiles.CHEESE -> { p.cheese++; emit(Ev.Msg("${p.name} found cheese!")); next() }
            Tiles.AGAIN -> { emit(Ev.Msg("${p.name} rolls again!")); step = 0; moves++ }
            Tiles.DANGER -> { if (built >= Tiles.PARTS) emit(Ev.Msg("${p.name} is standing under the cage…")); next() }
            else -> next()
        }
        return true
    }

    private fun crank(p: Mouse) {
        if (victims().isNotEmpty()) { step = 2; moves++ }
        else if (p.cheese >= 2 && targets().isNotEmpty()) { step = 3; moves++ }
        else { emit(Ev.Msg("${p.name} reached the crank, but the trap is empty")); next() }
    }

    /** Build button (step 1) or Turn the crank button (step 2). */
    fun act(p: Mouse): Boolean {
        if (phase != 1 || current !== p) return false
        if (step == 1) {
            emit(Ev.Build(built)); built++
            emit(Ev.Msg(if (built == Tiles.PARTS) "The trap is ready! Watch out for the cage" else "${p.name} built piece $built of ${Tiles.PARTS}"))
            next(); return true
        }
        if (step == 2) { spring(p, victims()); return true }
        return false
    }

    /** Spend two cheese to lure another mouse under the cage and turn the crank. target -1 keeps the cheese. */
    fun lure(p: Mouse, target: Int): Boolean {
        if (phase != 1 || current !== p || step != 3) return false
        if (target < 0) { next(); return true }
        if (target !in targets() || p.cheese < 2) return false
        p.cheese -= 2; players[target].pos = Tiles.CAGE
        emit(Ev.Jump(target, Tiles.CAGE))
        spring(p, listOf(target)); return true
    }

    private fun spring(p: Mouse, who: List<Int>) {
        val caught = who.filter { rng.nextInt(4) != 0 }; val missed = who - caught.toSet()
        caught.forEach { players[it].alive = false }
        emit(Ev.Trap(caught, missed))
        emit(Ev.Msg(if (caught.isEmpty()) "The cage missed! ${missed.joinToString(" and ") { players[it].name }} got away"
            else "${caught.joinToString(" and ") { players[it].name }} ${if (caught.size > 1) "are" else "is"} trapped!"))
        if (players.count { it.alive } <= 1) { phase = 2; winner = players.indexOfFirst { it.alive }; players[winner].wins++; moves++ } else next()
    }

    /** Takes the pending step for a player who is away or too slow. */
    fun auto() {
        if (phase != 1) return
        val p = current
        when (step) { 0 -> roll(p); 1, 2 -> act(p); else -> lure(p, -1) }
    }
}
