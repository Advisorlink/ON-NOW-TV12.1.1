package tv.onnow.fivesecond

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private val topics = (1..40).map { "Name 3 things number $it" }
    private fun game(n: Int, seed: Long = 1): Game { val g = Game(Random(seed)); repeat(n) { g.players += Player("p$it", "P$it", it) }; assertTrue(g.start(topics, 0)); return g }
    private fun toJudging(g: Game, t0: Long): Long { var t = t0; assertTrue(g.ready(g.current, t)); if (g.step == 1) { t += Game.READ; g.tick(t) }; assertEquals(2, g.step); t += Game.TIME; g.tick(t); assertEquals(3, g.step); return t }

    @Test fun turnFlow() {
        val g = game(3); val a = g.current; val card = g.card
        assertFalse("needs two players", Game().start(topics, 0))
        assertFalse("not your turn", g.ready(g.players.first { it !== a }, 0))
        var t = toJudging(g, 0)
        assertFalse("the answering player cannot judge", g.rule(a, true, t)); assertNotSame(a, g.judge())
        assertTrue(g.rule(g.judge(), true, t)); assertEquals(1, a.pos); assertEquals(4, g.step)
        t += Game.SHOW; g.tick(t); assertEquals(0, g.step); assertNotSame(a, g.current); assertNotEquals(card, g.card)
        // a miss hands the same card on; if nobody gets it, the player who started it moves
        val b = g.current; val c2 = g.card; val o = g.origin
        t = toJudging(g, t); g.rule(g.judge(), false, t); assertEquals(0, b.pos); assertEquals(c2, g.card); assertNotSame(b, g.current); assertTrue(g.seen)
        g.ready(g.current, t); assertEquals("no reading time second time round", 2, g.step); t += Game.TIME; g.tick(t); g.rule(g.judge(), false, t)
        g.ready(g.current, t); t += Game.TIME; g.tick(t); g.rule(g.judge(), false, t)
        assertEquals(1, b.pos); assertEquals(4, g.step); t += Game.SHOW; g.tick(t); assertEquals((o + 1) % 3, g.origin)
    }

    @Test fun dangerZoneSlidesYouBack() {
        val g = game(3); val a = g.current; a.pos = 5
        var t = toJudging(g, 0); g.rule(g.judge(), false, t); assertEquals(4, a.pos); assertNotSame(a, g.current)
        val h = game(3); val b = h.current; b.pos = 5
        t = toJudging(h, 0); h.rule(h.judge(), true, t); assertEquals(6, b.pos)
    }

    @Test fun passAndSwitchCards() {
        val g = game(3); val a = g.current
        assertFalse("only while reading", g.swap(a, 0)); g.ready(a, 0)
        val c = g.card; assertTrue(g.swap(a, 100)); assertNotEquals(c, g.card); assertFalse("once per game", g.swap(a, 200))
        assertTrue(g.pass(a, 300)); assertNotSame(a, g.current); assertEquals(0, g.step); assertTrue(g.seen); assertFalse(a.pass)
        assertFalse("a passed card cannot be passed again", g.pass(g.current, 400))
    }

    @Test fun wholeGames() {
        var turns = 0
        repeat(200) { seed ->
            val rnd = Random(seed.toLong()); val g = game(2 + seed % 7, seed.toLong()); var t = 0L; var guard = 0
            while (g.phase == 1 && guard++ < 5000) {
                when (g.step) {
                    0 -> g.ready(g.current, t)
                    1 -> { if (rnd.nextInt(6) == 0) g.pass(g.current, t) else if (rnd.nextInt(6) == 0) g.swap(g.current, t); t += Game.READ; g.tick(t) }
                    2 -> { t += Game.TIME; g.tick(t) }
                    3 -> { g.rule(g.judge(), rnd.nextInt(10) < 6, t); turns++ }
                    4 -> { t += Game.SHOW; g.tick(t) }
                }
            }
            assertEquals(2, g.phase); assertEquals(Game.GOAL, g.players[g.winner].pos); assertTrue(g.players.all { it.pos <= Game.GOAL })
        }
        println("average answers per game: ${turns / 200}")
    }

    @Test fun cardsAndBoard() {
        for (f in listOf("family.txt", "adults.txt")) {
            val l = File("src/main/assets/$f").readLines().filter { it.isNotBlank() }
            assertTrue("$f has ${l.size}", l.size >= 60); assertEquals(l.size, l.toSet().size); assertTrue(l.all { it.startsWith("Name 3 ") && it.length <= 70 })
        }
        assertEquals(Game.GOAL + 1, Track.pts.size)
        for (i in 1..Game.GOAL) { val a = Track.pts[i - 1]; val b = Track.pts[i]; val d = Math.hypot((a[0] - b[0]).toDouble(), (a[1] - b[1]).toDouble()); assertTrue("spaces $i apart $d", d > 0.2 && d < 0.4) }
        assertTrue(Track.pts.all { Math.abs(it[0]) < 1.05 && Math.abs(it[1]) < 1.05 })
        assertEquals(listOf("START", "1", "4", "DANGER", "5", "11", "DANGER", "12", "FINISH"), listOf(0, 1, 4, 5, 6, 12, 13, 14, 15).map { Game.label(it) })
    }

    /** Not a test: -Dserve=8126 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && !File("/tmp/fsr-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
