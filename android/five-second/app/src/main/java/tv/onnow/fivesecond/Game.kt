package tv.onnow.fivesecond

import java.util.Random

class Player(val id: String, var name: String, var color: Int) {
    var pos = 0; var on = true; var wins = 0; var pass = true; var swap = true
}

/** Board edition: name three things in five seconds to move one space. First piece to the middle wins. */
class Game(private val rng: Random = Random()) {
    companion object {
        const val GOAL = 15; const val READ = 3500L; const val TIME = 5000L; const val SHOW = 2600L
        /** Stand on one of these and miss, and you slide back a space. */
        val DANGER = setOf(5, 13)
        fun label(pos: Int) = when { pos <= 0 -> "START"; pos >= GOAL -> "FINISH"; pos in DANGER -> "DANGER"; pos < 5 -> "$pos"; pos < 13 -> "${pos - 1}"; else -> "12" }
    }
    var round = 1
    val players = ArrayList<Player>()
    var phase = 0 // 0 lobby, 1 playing, 2 over
    var origin = 0 // whose card this is
    var hot = 0 // who is answering right now
    var step = 0 // 0 waiting for the tap, 1 reading the card, 2 timer running, 3 judging, 4 showing the result
    var stepAt = 0L
    var card = ""
    var seen = false // the card has already been read out, so a passed player goes straight to the timer
    var lastOk = false; var lastSeat = -1; var results = 0; var winner = -1
    var emit: (String) -> Unit = {}
    private var cards: List<String> = emptyList(); private val deck = ArrayList<String>()
    val current: Player get() = players[hot]

    fun start(topics: List<String>, now: Long): Boolean {
        if (players.size < 2 || topics.isEmpty()) return false
        cards = topics; deck.clear()
        players.forEach { it.pos = 0; it.pass = true; it.swap = true }
        origin = rng.nextInt(players.size); hot = origin; round = 1; winner = -1; lastSeat = -1; seen = false; step = 0; stepAt = now; phase = 1
        draw(); emit("${current.name} goes first")
        return true
    }
    private fun draw() { if (deck.isEmpty()) { deck.addAll(cards); deck.shuffle(rng) }; card = deck.removeAt(deck.size - 1) }

    /** The host decides, unless the host is the one answering. */
    fun judge(): Player = players.firstOrNull { it.on && it !== current } ?: players.first { it !== current }

    fun ready(p: Player, now: Long): Boolean {
        if (phase != 1 || step != 0 || current !== p) return false
        step = if (seen) 2 else 1; stepAt = now; return true
    }
    /** Switch card: once per game, swap your card for a new one while it is being read. */
    fun swap(p: Player, now: Long): Boolean {
        if (phase != 1 || step != 1 || hot != origin || current !== p || !p.swap) return false
        p.swap = false; draw(); stepAt = now; emit("${p.name} switched the card"); return true
    }
    /** Pass On card: once per game, hand your card to the next player before the timer starts. */
    fun pass(p: Player, now: Long): Boolean {
        if (phase != 1 || step != 1 || hot != origin || current !== p || !p.pass) return false
        p.pass = false; hot = (hot + 1) % players.size; seen = true; step = 0; stepAt = now
        emit("${p.name} passed it on to ${current.name}!"); return true
    }
    fun rule(by: Player, ok: Boolean, now: Long): Boolean {
        if (phase != 1 || step != 3 || judge() !== by) return false
        resolve(ok, now); return true
    }

    fun resolve(ok: Boolean, now: Long) {
        val p = current; lastOk = ok; lastSeat = hot; results++; stepAt = now
        if (ok) { forward(p, "${p.name} named three! One space forward"); return }
        val slid = p.pos in DANGER
        if (slid) p.pos--
        val nx = (hot + 1) % players.size
        if (nx == origin) { val o = players[origin]; lastSeat = origin; forward(o, "Nobody got it, so ${o.name} moves forward") }
        else { hot = nx; seen = true; step = 0; emit(if (slid) "Danger Zone! ${p.name} slides back. Over to ${current.name}" else "Not this time! Same card, over to ${current.name}") }
    }
    private fun forward(p: Player, text: String) {
        p.pos++
        if (p.pos >= GOAL) { phase = 2; winner = players.indexOf(p); p.wins++; emit("${p.name} wins!") } else { step = 4; emit(text) }
    }

    /** Moves the clock on. Returns true when something changed. */
    fun tick(now: Long): Boolean {
        if (phase != 1) return false
        val age = now - stepAt
        when (step) {
            0 -> if (!current.on && age > 4000) { resolve(false, now); return true } else if (age > 45000) return ready(current, now)
            1 -> if (age >= READ) { step = 2; stepAt = now; return true }
            2 -> if (age >= TIME) { step = 3; stepAt = now; return true }
            3 -> if (age > 40000) { resolve(true, now); return true }
            4 -> if (age >= SHOW) { round++; origin = (origin + 1) % players.size; hot = origin; seen = false; draw(); step = 0; stepAt = now; return true }
        }
        return false
    }
}
