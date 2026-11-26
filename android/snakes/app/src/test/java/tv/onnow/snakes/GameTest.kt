package tv.onnow.snakes

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private fun game(n: Int, seed: Long = 1, bots: Boolean = true): Game { val g = Game(Random(seed)); repeat(n) { g.players += Player("p$it", "P$it", it, bots) }; assertTrue(g.start(0)); return g }
    private fun run(g: Game, from: Long = 0, until: (Game) -> Boolean): Long { var t = from; var guard = 0; while (!until(g) && guard++ < 400000) { t += 100; g.tick(t) }; assertTrue(until(g)); return t }

    @Test fun boardGeometry() {
        val cells = (1..100).map { Track.cell(it) }
        assertEquals(100, cells.map { "${it[0]},${it[1]}" }.toSet().size)
        for (i in 0 until 99) { val a = cells[i]; val b = cells[i + 1]; assertEquals("step ${i + 1}", 1f, Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]), 0.001f) }
        assertArrayEquals(floatArrayOf(0.5f, 0.5f), Track.cell(1), 0.001f); assertArrayEquals(floatArrayOf(9.5f, 0.5f), Track.cell(10), 0.001f)
        assertArrayEquals(floatArrayOf(9.5f, 1.5f), Track.cell(11), 0.001f); assertArrayEquals(floatArrayOf(0.5f, 9.5f), Track.cell(100), 0.001f)
    }

    @Test fun snakesAndLaddersAreSound() {
        val ends = Track.LADDERS.keys + Track.LADDERS.values + Track.SNAKES.keys + Track.SNAKES.values
        assertEquals("no square is used twice", ends.size, ends.toSet().size)
        assertTrue(ends.all { it in 2..99 })
        Track.LADDERS.forEach { (a, b) -> assertTrue(b > a); assertTrue(Track.cell(b)[1] > Track.cell(a)[1]) }
        Track.SNAKES.forEach { (a, b) -> assertTrue(b < a); assertTrue(Track.cell(b)[1] < Track.cell(a)[1]) }
        for ((a, b) in Track.SNAKES + Track.LADDERS) {
            assertArrayEquals(Track.cell(a), Track.slide(a, b, 0f), 0.001f); assertArrayEquals(Track.cell(b), Track.slide(a, b, 1f), 0.001f)
            for (i in 0..20) { val p = Track.slide(a, b, i / 20f); assertTrue("stays on the board", p[0] in 0.05f..9.95f && p[1] in 0.05f..9.95f) }
        }
    }

    @Test fun rules() {
        val g = game(2, 3, bots = false); val a = g.players[0]; val b = g.players[1]
        assertFalse("not your turn", g.roll(b, 0))
        assertTrue(g.roll(a, 0, 3)); assertEquals(3, g.pos[0]); assertEquals(0, g.jump); assertFalse("no second roll while moving", g.roll(a, 0, 1))
        var t = run(g) { it.step == 0 }; assertSame(b, g.current)
        assertTrue(g.roll(b, t, 4)); assertEquals("ladder", 25, g.pos[1]); assertEquals(4, g.via[1]); assertEquals(1, g.jump)
        t = run(g, t) { it.step == 0 }; assertSame(a, g.current)
        g.pos[0] = 33; assertTrue(g.roll(a, t, 6)); assertEquals("snake", 3, g.pos[0]); assertEquals(39, g.via[0]); assertEquals(2, g.jump)
        t = run(g, t) { it.step == 0 }; assertSame("a six rolls again", a, g.current)
        g.pos[0] = 97; assertTrue(g.roll(a, t, 5)); assertEquals("too high stays put", 97, g.pos[0]); assertEquals(2, g.step)
        t = run(g, t) { it.step == 0 }; assertSame(b, g.current)
        g.pos[1] = 99; assertTrue(g.roll(b, t, 1)); assertEquals(100, g.pos[1])
        run(g, t) { it.phase == 3 }; assertEquals(1, g.winner); assertEquals(1, b.wins)
        assertFalse(g.roll(a, t, 1))
    }

    @Test fun computerGamesFinish() {
        var ms = 0L
        repeat(80) { seed ->
            val g = game(2 + seed % 3, seed.toLong()); ms += run(g) { it.phase == 3 }
            assertEquals(100, g.pos[g.players[g.winner].color]); assertTrue(g.players.all { g.pos[it.color] in 0..100 })
        }
        println("average game: ${ms / 80 / 60000.0} minutes of table time")
    }

    /** Not a test: -Dserve=8127 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && !File("/tmp/snakes-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
