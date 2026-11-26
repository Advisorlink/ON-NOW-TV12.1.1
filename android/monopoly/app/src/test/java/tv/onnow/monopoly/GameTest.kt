package tv.onnow.monopoly

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    /** Dice that can be set: queued numbers come out first (a die face is the number + 1). */
    private class Rig(seed: Long) : Random(seed) { val q = ArrayDeque<Int>(); override fun nextInt(bound: Int) = if (q.isEmpty()) super.nextInt(bound) else q.removeFirst() }
    private fun game(n: Int, seed: Long = 1, bots: Boolean = true, minutes: Int = 0): Pair<Game, Rig> {
        val r = Rig(seed); val g = Game(r); repeat(n) { g.players += Player("p$it", "P$it", it, bots) }; g.start(0, minutes); return g to r
    }
    private fun settle(g: Game, from: Long = 0): Long { var t = from; while (g.step == Rules.MOVE || g.step == Rules.CARD) { t += 100; g.tick(t) }; return t }
    private fun dice(r: Rig, a: Int, b: Int) { r.q.addLast(a - 1); r.q.addLast(b - 1) }
    private fun sane(g: Game) {
        for (s in 0..39) {
            assertTrue(g.owner[s] in -1 until g.players.size); assertTrue(g.houses[s] in 0..5)
            if (g.houses[s] > 0) { val grp = Rules.GROUP[Rules.B[s].group]; assertEquals(Rules.STREET, Rules.B[s].kind); assertTrue(grp.all { g.owner[it] == g.owner[s] && !g.mort[it] }); assertTrue(grp.maxOf { g.houses[it] } - grp.minOf { g.houses[it] } <= 1) }
            if (g.owner[s] >= 0) { assertTrue(Rules.B[s].price > 0 && Rules.B[s].kind != Rules.TAX); assertFalse(g.players[g.owner[s]].out) } else assertFalse(g.mort[s])
        }
    }

    @Test fun boardData() {
        assertEquals(40, Rules.B.size); assertEquals(listOf(2, 3, 3, 3, 3, 3, 3, 2, 4, 2), Rules.GROUP.map { it.size })
        assertEquals(22, Rules.B.count { it.kind == Rules.STREET }); assertTrue(Rules.B.filter { it.kind == Rules.STREET }.all { it.rent.size == 6 })
        assertEquals("Mayfair", Rules.B[39].name); assertEquals(Rules.JAIL, Rules.B[10].kind); assertEquals(Rules.GOTOJAIL, Rules.B[30].kind)
        assertEquals(listOf(16, 16), Rules.CARDS.map { it.size }); assertTrue(Rules.ICON.all { it.size % 2 == 0 && it.size >= 20 }); assertEquals(6, Rules.ICON.size)
    }

    @Test fun computersKeepPlayingClassicGamesWithoutStalling() {
        var ended = 0
        for (seed in 1..12) {
            val (g, _) = game(2 + seed % 5, seed.toLong()); var t = 0L; var mark = g.rolls; var markAt = 0L
            while (g.phase == 2 && t < 4 * 3600_000L) {
                t += 100; if (g.tick(t) && t % 5000 == 0L) sane(g)
                if (g.rolls != mark) { mark = g.rolls; markAt = t }
                assertTrue("seed $seed stalled at step ${g.step}", t - markAt < 120_000)
            }
            sane(g); if (g.phase == 3) { ended++; assertEquals(1, g.players.count { !it.out }); assertFalse(g.players[g.winner].out) }
        }
        println("classic games finished inside four hours: $ended of 12")
    }

    @Test fun quickGameEndsOnTimeWithTheRichestPlayer() {
        val (g, _) = game(4, 5, minutes = 20); var t = 0L
        while (g.phase == 2 && t < 40 * 60000L) { t += 100; g.tick(t) }
        assertEquals(3, g.phase); assertTrue(t in 20 * 60000L..21 * 60000L)
        assertEquals(g.players.indices.filter { !g.players[it].out }.maxOf { g.worth(it) }, g.worth(g.winner))
    }

    @Test fun buyingRentSetsAndBuilding() {
        val (g, r) = game(2, 3, bots = false); val a = g.current; val ai = g.turn; val b = g.players[1 - ai]
        dice(r, 1, 2); assertTrue(g.roll(a, 0)); assertFalse(g.roll(a, 0)); var t = settle(g)
        assertEquals(3, a.pos); assertEquals(Rules.BUY, g.step); assertFalse(g.buy(b, t)); assertTrue(g.buy(a, t)); assertEquals(1440, a.cash); assertEquals(ai, g.owner[3])
        assertEquals(4, g.rent(3, 7)); g.owner[1] = ai; assertEquals(8, g.rent(3, 7)); assertEquals(4, g.rent(1, 7))
        assertEquals(Rules.END, g.step); assertTrue(g.canBuild(1)); assertTrue(g.manage(a, 0, 1, t)); assertFalse("must build evenly", g.manage(a, 0, 1, t)); assertTrue(g.manage(a, 0, 3, t))
        assertEquals(1340, a.cash); assertEquals(20, g.rent(3, 7)); assertFalse("no mortgage with houses on the set", g.manage(a, 2, 1, t))
        assertTrue(g.manage(a, 1, 3, t)); assertTrue(g.manage(a, 1, 1, t)); assertEquals(1390, a.cash); assertTrue(g.manage(a, 2, 1, t)); assertEquals(1420, a.cash); assertFalse(g.canBuild(3))
        assertFalse(g.manage(b, 2, 3, t)); assertTrue(g.endTurn(a, t)); assertSame(b, g.current)
        dice(r, 1, 2); g.roll(b, t); t = settle(g, t); assertEquals("rent to the owner", 1492, b.cash); assertEquals(1428, a.cash)
        g.owner[5] = ai; g.owner[15] = ai; assertEquals(50, g.rent(5, 7)); g.owner[12] = ai; assertEquals(28, g.rent(12, 7)); g.owner[28] = ai; assertEquals(70, g.rent(12, 7)); sane(g)
    }

    @Test fun doublesAndJail() {
        val (g, r) = game(2, 4, bots = false); val a = g.current
        dice(r, 2, 2); g.roll(a, 0); var t = settle(g); assertEquals(4, a.pos); assertEquals(1300, a.cash); assertEquals(Rules.ROLL, g.step); assertSame(a, g.current)
        dice(r, 3, 3); g.roll(a, t); t = settle(g, t); assertEquals(Rules.ROLL, g.step); dice(r, 1, 1); g.roll(a, t)
        assertEquals(10, a.pos); assertTrue(a.jail > 0); assertEquals(Rules.END, g.step); g.endTurn(a, t)
        val b = g.current; dice(r, 1, 2); g.roll(b, t); t = settle(g, t); assertTrue(g.buy(b, t)); g.endTurn(b, t)
        assertSame(a, g.current); val cash = a.cash; assertTrue(g.payJail(a)); assertEquals(cash - 50, a.cash); assertEquals(0, a.jail)
        a.jail = 1; dice(r, 1, 2); g.roll(a, t); assertEquals(10, a.pos); assertEquals(2, a.jail); assertEquals(Rules.END, g.step)
        g.step = Rules.ROLL; a.cards = 1; assertTrue(g.useCard(a)); assertEquals(0, a.jail); assertEquals(0, a.cards)
    }

    @Test fun auctionGoesToTheHighestBidder() {
        val (g, r) = game(3, 6, bots = false); val a = g.current; val b = g.players[(g.turn + 1) % 3]
        dice(r, 2, 4); g.roll(a, 0); var t = settle(g); assertEquals(Rules.BUY, g.step); assertTrue(g.auction(a, t)); assertEquals(6, g.aSq)
        assertTrue(g.bid(b, 40, t)); assertFalse(g.bid(a, 40, t)); assertTrue(g.bid(a, 60, t + 500)); assertFalse(g.bid(b, 5000, t)); assertTrue(g.bid(b, 70, t + 900))
        while (g.step == Rules.AUCTION) { t += 100; g.tick(t) }
        assertEquals(g.players.indexOf(b), g.owner[6]); assertEquals(1430, b.cash); assertEquals(1500, a.cash); assertEquals(Rules.END, g.step)
    }

    @Test fun tradesSwapDeedsAndCash() {
        val (g, _) = game(2, 7, bots = false); val a = g.current; val ai = g.turn; val bi = 1 - ai; val b = g.players[bi]
        g.owner[1] = ai; g.owner[3] = bi; g.owner[6] = bi
        assertFalse(g.propose(a, bi, intArrayOf(6), intArrayOf(3), 0, 0, 0)); assertFalse(g.propose(a, bi, intArrayOf(), intArrayOf(3), 0, 0, 0)); assertFalse(g.propose(a, bi, intArrayOf(), intArrayOf(3), 5000, 0, 0))
        assertTrue(g.propose(a, bi, intArrayOf(), intArrayOf(3), 150, 0, 0)); assertEquals(Rules.TRADE, g.step); assertFalse(g.roll(a, 0)); assertFalse(g.answer(a, true, 0))
        assertTrue(g.answer(b, true, 0)); assertEquals(ai, g.owner[3]); assertEquals(1350, a.cash); assertEquals(1650, b.cash); assertEquals(Rules.ROLL, g.step)
        assertTrue(g.propose(a, bi, intArrayOf(1), intArrayOf(6), 0, 0, 0)); assertTrue(g.answer(a, false, 0)); assertEquals(ai, g.owner[1]); assertEquals(bi, g.owner[6])
        assertTrue(g.propose(a, bi, intArrayOf(1), intArrayOf(), 0, 10, 0)); g.tick(60001); assertEquals(Rules.ROLL, g.step); assertEquals(ai, g.owner[1])
    }

    @Test fun debtMustBeRaisedOrThePlayerGoesBankrupt() {
        val (g, r) = game(3, 8, bots = false); val a = g.current; val ai = g.turn; val bi = (ai + 1) % 3
        g.owner[39] = bi; g.owner[37] = bi; g.houses[39] = 5; g.houses[37] = 5; g.owner[1] = ai; g.owner[5] = ai; a.pos = 36; a.cash = 100
        dice(r, 1, 2); g.roll(a, 0); val t = settle(g); assertEquals(Rules.DEBT, g.step); assertEquals(-1900, a.cash); assertEquals(3500, g.players[bi].cash)
        assertFalse(g.endTurn(a, t)); assertTrue(g.manage(a, 2, 1, t)); assertEquals(Rules.DEBT, g.step); assertTrue(g.bankrupt(a, t))
        assertTrue(a.out); assertEquals(bi, g.owner[1]); assertTrue(g.mort[1]); assertEquals(bi, g.owner[5]); assertEquals(2, g.phase); assertNotSame(a, g.current); sane(g)
        g.step = Rules.END; assertTrue(g.endTurn(g.current, t)); val c = g.current; assertNotSame(g.players[bi], c); g.owner[1] = -1; g.mort[1] = false; c.cash = -5; g.step = Rules.DEBT; assertTrue(g.bankrupt(c, t)); assertEquals(3, g.phase); assertEquals(bi, g.winner)
    }

    /** Not a test: -Dserve=8157 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 280_000
        while (System.currentTimeMillis() < end && !File("/tmp/monopoly-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
