package tv.onnow.guesswho

import java.util.Random

class Player(val id: String, var name: String, var color: Int) { var on = true; var wins = 0 }

/** The 24 people, in the same order as the picture sheet (6 across, 4 down). */
object Faces {
    val NAMES = listOf("Marcus", "Helen", "Carlos", "Mei", "Walter", "Zara", "Finn", "Bruno", "Ruby", "Ravi", "Dot", "Jamal",
        "Nia", "Hank", "Ken", "Joan", "Rory", "Daisy", "Omar", "Frank", "Tasha", "Leo", "Rosa", "Earl")
    const val N = 24
}

/** Classic Guess Who for two: ask aloud, the other player answers, flip faces, and a wrong guess loses. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 2 playing, 3 over
    var turn = 0
    var step = 0 // 0 asking, 1 answered
    var answer = 0 // 1 yes, 2 no
    var ev = 0
    var winner = -1
    var guess = -1
    val secret = IntArray(2) { -1 }
    val down = Array(2) { BooleanArray(Faces.N) }
    var emit: (String) -> Unit = {}
    private var games = 0
    val current: Player get() = players[turn]

    fun start(): Boolean {
        if (players.size != 2) return false
        players.sortBy { it.color }
        secret[0] = rng.nextInt(Faces.N); secret[1] = (secret[0] + 1 + rng.nextInt(Faces.N - 1)) % Faces.N
        down.forEach { it.fill(false) }
        turn = games++ % 2; step = 0; answer = 0; winner = -1; guess = -1; phase = 2; ev++
        emit("${current.name} asks first"); return true
    }
    fun left(c: Int) = down[c].count { !it }

    fun answer(p: Player, yes: Boolean): Boolean {
        if (phase != 2 || step != 0 || p !in players || p === current) return false
        answer = if (yes) 1 else 2; step = 1; ev++; return true
    }
    fun flip(p: Player, i: Int): Boolean {
        if (phase != 2 || p !in players || i !in 0 until Faces.N) return false
        down[p.color][i] = !down[p.color][i]; ev++; return true
    }
    fun endTurn(p: Player): Boolean {
        if (phase != 2 || step != 1 || p !== current) return false
        turn = 1 - turn; step = 0; answer = 0; ev++; return true
    }
    fun guess(p: Player, i: Int): Boolean {
        if (phase != 2 || step != 0 || p !== current || i !in 0 until Faces.N) return false
        guess = i; val right = i == secret[1 - turn]
        winner = if (right) turn else 1 - turn; players[winner].wins++; phase = 3; ev++
        emit(if (right) "${p.name} guessed right!" else "${p.name} guessed wrong"); return true
    }
}
