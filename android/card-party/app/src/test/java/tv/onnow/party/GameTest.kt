package tv.onnow.party

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    @Test fun botGamesFinishAndKeepAllCards() {
        for (n in 2..8) repeat(60) { seed ->
            val g = Game(Random(seed * 31L + n))
            repeat(n) { g.players += Player("b$it", "B$it", it, true) }
            assertTrue(g.start())
            assertEquals(108, g.pile.size + g.discard.size + g.players.sumOf { it.hand.size })
            var steps = 0
            while (g.phase == 1 && steps++ < 20000) {
                val before = g.top; val p = g.current
                g.auto()
                assertEquals(108, g.pile.size + g.discard.size + g.players.sumOf { it.hand.size })
                assertEquals(108, (g.pile + g.discard + g.players.flatMap { it.hand }).map { it.id }.toSet().size)
                if (g.top !== before) assertTrue(g.top.wild || g.top.color == before.color || g.top.value == before.value || before.wild)
                assertTrue(p.hand.size >= 0)
            }
            assertEquals("players=$n seed=$seed", 2, g.phase)
            assertTrue(g.players[g.winner].hand.isEmpty())
        }
    }

    @Test fun rules() {
        val g = Game(Random(7)); val a = Player("a", "A", 0, false); val b = Player("b", "B", 1, false); val c = Player("c", "C", 2, false)
        g.players += listOf(a, b, c); g.start()
        val p = g.current; val other = g.players.first { it !== p }
        assertFalse("not your turn", g.draw(other))
        assertFalse(g.play(other, other.hand[0].id, 0))
        val bad = p.hand.firstOrNull { !g.canPlay(it) }
        if (bad != null) assertFalse("unplayable card refused", g.play(p, bad.id, 0))
        // forgetting to call costs two cards once the next player acts
        p.hand.clear(); p.hand += Card(900, g.color, 5); p.hand += Card(901, g.color, 6)
        assertTrue(g.play(p, 900, -1)); assertEquals(1, p.hand.size)
        val nx = g.current; assertNotSame(p, nx); assertTrue(g.draw(nx))
        assertEquals(3, p.hand.size)
        // wild needs a colour; draw four hits the next seat and skips it
        val q = g.current; q.hand.clear(); q.hand += Card(902, 4, 14); q.hand += Card(903, 0, 1); q.hand += Card(904, 0, 2); g.drawn = null
        assertFalse(g.play(q, 902, -1))
        val victim = g.players[((g.turn + g.dir) % 3 + 3) % 3]; val had = victim.hand.size
        assertTrue(g.play(q, 902, 2)); assertEquals(2, g.color); assertEquals(had + 4, victim.hand.size); assertNotSame(victim, g.current)
    }

    /** Not a test: `-Dserve=8123` keeps the real hub running so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 150_000
        while (System.currentTimeMillis() < end && !File("/tmp/party-stop").exists()) Thread.sleep(500)
        hub.shutdown()
    }
}
