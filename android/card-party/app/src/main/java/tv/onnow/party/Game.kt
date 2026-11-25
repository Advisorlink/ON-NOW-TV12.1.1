package tv.onnow.party

import java.util.Random

/** color 0 red, 1 yellow, 2 green, 3 blue, 4 wild. value 0-9, 10 skip, 11 reverse, 12 draw two, 13 wild, 14 wild draw four. */
data class Card(val id: Int, val color: Int, val value: Int) {
    val wild get() = color == 4
    val face get() = if (wild) 52 + (value - 13) else color * 13 + value
}

class Player(val id: String, var name: String, var avatar: Int, val bot: Boolean) {
    val hand = ArrayList<Card>()
    var called = false
    var on = true
    var wins = 0
}

sealed class Ev {
    class Play(val seat: Int, val face: Int) : Ev()
    class Draw(val seat: Int, val n: Int) : Ev()
    class Deal(val seats: Int, val topFace: Int) : Ev()
    class Msg(val text: String) : Ev()
}

/** Classic rules. Not thread safe: the hub calls it under one lock. */
class Game(private val rng: Random = Random()) {
    val players = ArrayList<Player>()
    val pile = ArrayList<Card>()
    val discard = ArrayList<Card>()
    var phase = 0 // 0 lobby, 1 playing, 2 round over
    var turn = 0
    var dir = 1
    var color = 0
    var round = 0
    var winner = -1
    var moves = 0
    var drawn: Card? = null
    var pendingCall = -1
    var emit: (Ev) -> Unit = {}
    val top: Card get() = discard[discard.size - 1]
    val current: Player get() = players[turn]

    fun start(): Boolean {
        if (players.size < 2) return false
        pile.clear(); discard.clear()
        var id = 0
        for (c in 0..3) { pile += Card(id++, c, 0); for (v in 1..12) repeat(2) { pile += Card(id++, c, v) } }
        repeat(4) { pile += Card(id++, 4, 13); pile += Card(id++, 4, 14) }
        pile.shuffle(rng)
        players.forEach { p -> p.hand.clear(); p.called = false; repeat(7) { p.hand += pile.removeAt(pile.size - 1) } }
        while (true) { val c = pile.removeAt(pile.size - 1); if (c.value <= 9) { discard += c; break } else pile.add(0, c) }
        color = top.color; dir = 1; turn = rng.nextInt(players.size); drawn = null; pendingCall = -1; winner = -1
        phase = 1; round++; moves++
        emit(Ev.Deal(players.size, top.face))
        return true
    }

    fun canPlay(c: Card) = c.wild || c.color == color || c.value == top.value
    fun playable(p: Player): List<Card> = drawn?.let { d -> if (canPlay(d)) listOf(d) else emptyList() } ?: p.hand.filter { canPlay(it) }
    private fun next(k: Int) = ((turn + dir * k) % players.size + players.size) % players.size
    private fun advance(k: Int) { drawn = null; turn = next(k); moves++ }

    private fun take(): Card? {
        if (pile.isEmpty() && discard.size > 1) {
            val t = discard.removeAt(discard.size - 1); pile.addAll(discard); discard.clear(); discard += t; pile.shuffle(rng)
        }
        return if (pile.isEmpty()) null else pile.removeAt(pile.size - 1)
    }
    private fun give(i: Int, n: Int) {
        var got = 0
        repeat(n) { take()?.let { players[i].hand += it; got++ } }
        players[i].called = false
        if (got > 0) emit(Ev.Draw(i, got))
    }
    private fun settleCall() {
        val i = pendingCall; if (i < 0) return
        pendingCall = -1
        emit(Ev.Msg("${players[i].name} forgot to call Last Card!  +2")); give(i, 2)
    }

    fun play(p: Player, cardId: Int, chosen: Int): Boolean {
        if (phase != 1 || current !== p) return false
        val c = playable(p).firstOrNull { it.id == cardId } ?: return false
        if (c.wild && chosen !in 0..3) return false
        settleCall()
        val seat = turn
        p.hand.remove(c); discard += c; color = if (c.wild) chosen else c.color; drawn = null
        emit(Ev.Play(seat, c.face))
        if (p.hand.isEmpty()) { phase = 2; winner = seat; p.wins++; moves++; emit(Ev.Msg("${p.name} wins!")); return true }
        if (p.hand.size == 1) { if (p.called || p.bot) emit(Ev.Msg("${p.name}: Last Card!")) else pendingCall = seat } else p.called = false
        when (c.value) {
            10 -> { emit(Ev.Msg("${players[next(1)].name} is skipped")); advance(2) }
            11 -> { dir = -dir; emit(Ev.Msg("Reverse!")); advance(if (players.size == 2) 2 else 1) }
            12 -> { val n = next(1); emit(Ev.Msg("${players[n].name} draws 2")); give(n, 2); advance(2) }
            14 -> { val n = next(1); emit(Ev.Msg("${players[n].name} draws 4")); give(n, 4); advance(2) }
            else -> advance(1)
        }
        return true
    }

    fun draw(p: Player): Boolean {
        if (phase != 1 || current !== p || drawn != null) return false
        settleCall()
        val c = take()
        if (c == null) { advance(1); return true }
        p.hand += c; p.called = false
        emit(Ev.Draw(turn, 1))
        if (canPlay(c)) { drawn = c; moves++ } else advance(1)
        return true
    }

    fun pass(p: Player): Boolean {
        if (phase != 1 || current !== p || drawn == null) return false
        advance(1); return true
    }

    fun call(p: Player): Boolean {
        val i = players.indexOf(p)
        if (phase != 1 || i < 0) return false
        if (pendingCall == i) { pendingCall = -1; p.called = true; emit(Ev.Msg("${p.name}: Last Card!")); return true }
        if (i == turn && p.hand.size == 2 && playable(p).isNotEmpty()) { p.called = true; return true }
        return false
    }

    /** Plays the current seat's turn for it (computer players, and people who are away or too slow). */
    fun auto() {
        if (phase != 1) return
        val p = current
        if (playable(p).isEmpty() && drawn == null) { draw(p); if (drawn == null || current !== p) return }
        val opts = playable(p)
        if (opts.isEmpty()) { pass(p); return }
        val c = opts.filter { !it.wild }.maxByOrNull { it.value } ?: opts.first()
        val best = (0..3).maxByOrNull { k -> p.hand.count { it.color == k && it !== c } * 10 + rng.nextInt(5) } ?: 0
        if (p.hand.size == 2) p.called = true
        play(p, c.id, best)
    }
}
