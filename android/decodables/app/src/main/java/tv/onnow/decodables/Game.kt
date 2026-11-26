package tv.onnow.decodables

import java.util.Random

class Player(val id: String, var name: String, var color: Int) { var on = true }

/** Pictures and letters that say a word or phrase when read together. A part is a picture name or the letters to show. */
class Puzzle(val parts: List<String>, val answer: String, val hints: List<String>)

object Puzzles {
    var names = emptyList<String>(); private set
    /** First line names the pictures in sheet order; every other line is "part part|Answer|hint|fact". */
    fun parse(text: String): List<Puzzle> {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        names = lines.first().split(" ")
        return lines.drop(1).mapNotNull { l ->
            val f = l.split("|"); val p = f[0].split(" ").filter { it.isNotEmpty() }
            if (f.size < 2 || p.size !in 2..4 || p.none { it in names }) return@mapNotNull null
            val words = f[1].split(" ").size
            Puzzle(p, f[1], f.drop(2) + "${if (words == 1) "One word" else "$words words"}, starting with ${f[1].first().uppercaseChar()}")
        }
    }
}

/** Team Blue against Team Red. One phone judges a round of three cards, then the next phone takes over. */
class Game(private val puzzles: List<Puzzle>, private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 2 playing, 3 over
    var target = 10
    val score = IntArray(2)
    var round = 1; var card = 1; var cardNo = 0
    var step = 0 // 0 guessing, 1 showing the answer
    var award = -1 // who took the card being shown: 0 blue, 1 red, -1 nobody
    var stepAt = 0L
    var ev = 0
    var winner = -1
    var emit: (String) -> Unit = {}
    private val deck = ArrayList<Int>()
    private var order = emptyList<Player>()
    var cur = -1; private set
    val puzzle: Puzzle get() = puzzles[maxOf(0, cur)]

    /** Judges take turns, swapping team each round where both teams have a phone. */
    private fun judges(): List<Player> {
        val t = Array(2) { c -> players.filter { it.color == c } }; val out = ArrayList<Player>()
        for (i in 0 until maxOf(t[0].size, t[1].size)) for (c in 0..1) t[c].getOrNull(i)?.let { out += it }
        return out
    }
    val judge: Player? get() {
        order = judges(); if (order.isEmpty()) return null
        for (i in order.indices) { val p = order[(round - 1 + i) % order.size]; if (p.on) return p }
        return null
    }
    private fun draw() { if (deck.isEmpty()) { deck += puzzles.indices.filter { it != cur || puzzles.size == 1 }; deck.shuffle(rng) }; cur = deck.removeAt(deck.size - 1); cardNo++ }

    fun start(now: Long): Boolean {
        if (players.none { it.on } || puzzles.isEmpty()) return false
        score.fill(0); round = 1; card = 1; step = 0; award = -1; winner = -1; phase = 2; stepAt = now; ev++
        draw(); emit("${judge?.name} is the first judge"); return true
    }

    /** team 0 or 1 takes the card, -1 means nobody got it. */
    fun award(p: Player, team: Int, now: Long): Boolean {
        if (phase != 2 || step != 0 || p !== judge || team !in -1..1) return false
        award = team; if (team >= 0) score[team]++
        step = 1; stepAt = now; ev++; return true
    }

    /** Moves the clock on. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 2 || step != 1 || now - stepAt < 3200) return false
        if (award >= 0 && score[award] >= target) { phase = 3; winner = award; ev++; return true }
        if (++card > 3) { card = 1; round++; judge?.let { emit("${it.name} is the judge now") } }
        draw(); step = 0; award = -1; stepAt = now; ev++; return true
    }
}
