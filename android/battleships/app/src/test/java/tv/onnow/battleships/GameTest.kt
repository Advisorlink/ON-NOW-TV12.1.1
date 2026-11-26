package tv.onnow.battleships

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private val line = listOf(Ship(5, 0, 0, false), Ship(4, 0, 1, false), Ship(3, 0, 2, false), Ship(3, 0, 3, false), Ship(2, 0, 4, false))
    private fun game(seed: Long = 1, bots: Boolean = false): Game { val g = Game(Random(seed)); repeat(2) { g.players += Player("p$it", "P$it", it, bots) }; assertTrue(g.start(0)); return g }
    private fun ready(g: Game) { g.players.forEach { assertTrue(g.place(it, line, 0)) }; assertEquals(2, g.phase) }
    private fun pass(g: Game, t: Long): Long { var now = t; var n = 0; while (g.step == 1 && g.phase == 2 && n++ < 100) { now += 100; g.tick(now) }; return now }

    @Test fun fleets() {
        repeat(300) { val f = Fleet.random(Random(it.toLong())); assertTrue(Fleet.valid(f)); assertEquals(17, f.flatMap { s -> s.cells }.toSet().size) }
        assertTrue(Fleet.valid(line))
        assertFalse("overlap", Fleet.valid(line.toMutableList().also { it[1] = Ship(4, 0, 0, true) }))
        assertFalse("off the board", Fleet.valid(line.toMutableList().also { it[0] = Ship(5, 6, 0, false) }))
        assertFalse("wrong sizes", Fleet.valid(line.toMutableList().also { it[4] = Ship(3, 0, 4, false) }))
        assertFalse(Fleet.valid(line.take(4)))
    }

    @Test fun placing() {
        val g = game(); val a = g.players[0]; val b = g.players[1]
        assertEquals(1, g.phase); assertFalse(g.fire(a, 0, 0, 0))
        assertFalse(g.place(a, line.take(3), 0)); assertTrue(g.place(a, line, 0)); assertFalse("only once", g.place(a, line, 0)); assertEquals(1, g.phase)
        assertTrue(g.place(b, line, 0)); assertEquals(2, g.phase)
    }

    @Test fun shooting() {
        val g = game(); ready(g); var a = g.current; var b = g.players[1 - g.turn]; val t = b.color
        assertFalse("not your turn", g.fire(b, 0, 0, 0))
        assertTrue(g.fire(a, 99, 0, 0)); assertEquals(1, g.shots[t][99]); assertEquals(0, g.lastHits); assertFalse("one shot per turn", g.fire(a, 98, 0, 0))
        var now = pass(g, 0); assertSame(b, g.current)
        assertTrue(g.fire(b, 40, 0, now)); assertEquals(2, g.shots[a.color][40]); assertEquals(1, g.lastHits); now = pass(g, now); assertSame("a hit does not give another shot", a, g.current)
        assertFalse("same square twice", g.fire(a, 99, 0, now))
        assertTrue(g.fire(a, 41, 0, now)); now = pass(g, now)
        assertTrue(g.fire(b, 41, 0, now)); assertEquals("Destroyer", Fleet.NAMES[g.lastSunk]); assertEquals(4, g.left(a.color)); pass(g, now)
    }

    @Test fun powers() {
        val g = game(); ready(g); val a = g.current; val b = g.players[1 - g.turn]; val t = b.color
        assertTrue(g.fire(a, 0, 1, 0)); assertEquals("radar fires nothing", 0, g.shots[t].sum())
        assertEquals(9, g.scan[a.color].count { it != 0 }); assertEquals(1, g.scan[a.color][0]); assertEquals(1, g.scan[a.color][22]); assertEquals(9, g.lastHits)
        var now = pass(g, 0); assertSame("radar uses the turn", b, g.current)
        assertTrue(g.fire(b, 25, 2, now)); assertEquals(10, g.lastCells.size); assertEquals(3, g.lastHits); assertEquals("Cruiser", Fleet.NAMES[g.lastSunk]); now = pass(g, now)
        assertFalse("radar only once", g.fire(a, 55, 1, now)); assertTrue(g.fire(a, 55, 0, now)); now = pass(g, now)
        assertFalse("strike only once", g.fire(b, 5, 2, now))
    }

    @Test fun winning() {
        val g = game(); ready(g); var now = 0L; val first = g.current
        val cells = line.flatMap { it.cells }; var k = 0; var junk = 99
        while (g.phase == 2) { val p = g.current; assertTrue(g.fire(p, if (p === first) cells[k++] else junk--, 0, now)); now = pass(g, now); if (g.step == 1) { now += 2000; g.tick(now) } }
        assertEquals(3, g.phase); assertSame(first, g.players[g.winner]); assertEquals(1, first.wins); assertEquals(0, g.left(1 - first.color))
    }

    @Test fun computerGamesFinish() {
        repeat(60) { seed ->
            val g = game(seed.toLong(), true); assertEquals(2, g.phase); var now = 0L; var n = 0
            while (g.phase == 2 && n++ < 100000) { now += 100; g.tick(now) }
            assertEquals(3, g.phase); assertEquals(0, g.left(1 - g.winner)); assertTrue("the computer hunts, it does not just guess", g.shots[1 - g.winner].count { it != 0 } < 90)
        }
    }

    /** Not a test: -Dserve=8127 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 280_000
        while (System.currentTimeMillis() < end && !File("/tmp/battleships-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
