package tv.onnow.ludo

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private fun game(n: Int, seed: Long = 1, bots: Boolean = true): Game { val g = Game(Random(seed)); repeat(n) { g.players += Player("p$it", "P$it", it, bots) }; assertTrue(g.start(0)); return g }
    private fun run(g: Game, until: (Game) -> Boolean): Long { var t = 0L; var guard = 0; while (!until(g) && guard++ < 400000) { t += 100; g.tick(t) }; assertTrue(until(g)); return t }

    @Test fun boardGeometry() {
        val cells = (0 until 52).map { Track.track(it) }
        assertEquals(52, cells.map { "${it[0]},${it[1]}" }.toSet().size)
        for (i in 0 until 52) { val a = cells[i]; val b = cells[(i + 1) % 52]; assertTrue("step $i", Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) <= 2.01f && Math.abs(a[0] - b[0]) <= 1.01f && Math.abs(a[1] - b[1]) <= 1.01f) }
        // every colour's own lap is the red lap turned a quarter, and lands on the shared squares
        for (c in 0..3) for (p in 0..50) { val a = Track.cell(c, p); val b = Track.track(Track.abs(c, p)); assertEquals(b[0], a[0], 0.001f); assertEquals(b[1], a[1], 0.001f) }
        assertArrayEquals(floatArrayOf(1.5f, 6.5f), Track.cell(0, 0), 0.001f); assertArrayEquals(floatArrayOf(8.5f, 1.5f), Track.cell(1, 0), 0.001f)
        assertArrayEquals(floatArrayOf(13.5f, 8.5f), Track.cell(2, 0), 0.001f); assertArrayEquals(floatArrayOf(6.5f, 13.5f), Track.cell(3, 0), 0.001f)
        assertArrayEquals(floatArrayOf(7.5f, 5.5f), Track.cell(1, 55), 0.001f); assertArrayEquals(floatArrayOf(4f, 13f), Track.yard(3, 3).let { floatArrayOf(it[0], it[1]) }, 2.01f)
        File("/tmp/art/webl").takeIf { it.isDirectory }?.let { d ->
            fun j(a: FloatArray) = "[${a[0]},${a[1]}]"
            File(d, "geo.json").writeText("{\"track\":[${cells.joinToString(",") { j(it) }}],\"home\":[${(0..3).joinToString(",") { c -> "[" + (51..55).joinToString(",") { j(Track.cell(c, it)) } + "]" }}],\"yard\":[${(0..3).joinToString(",") { c -> "[" + (0..3).joinToString(",") { j(Track.yard(c, it)) } + "]" }}]}")
        }
    }

    @Test fun rollOffPutsTheHighestRollerOnTheBoard() {
        repeat(30) { seed ->
            val g = game(2 + seed % 3, seed.toLong()); run(g) { it.phase == 2 }
            val out = g.players.filter { p -> g.prog[p.color].any { it >= 0 } }
            assertEquals(1, out.size); assertSame(g.current, out[0]); assertEquals(0, g.prog[out[0].color][0]); assertEquals(0, g.step)
        }
    }

    @Test fun rules() {
        val g = game(2, 3, bots = false); g.players.forEach { it.on = true }
        var t = 0L
        while (g.phase == 1) { t += 100; if (g.step == 0) g.roll(g.current, t) else g.tick(t) }
        val me = g.current; val other = g.players.first { it !== me }; val c = me.color
        assertFalse("not your turn", g.roll(other, t))
        // a piece at home needs a six
        g.prog[c].fill(-1); g.roll(me, t)
        if (g.die == 6) { assertEquals(4, g.moves.size); assertEquals("Leave home", g.describe(c, 0)) } else { assertEquals(0, g.moves.size); assertEquals(2, g.step) }
        // capture sends the rival home and is refused on a safe square
        val h = game(2, 5, bots = false); h.phase = 2; h.turn = 0; h.step = 0; val a = h.players[0]; val b = h.players[1]
        h.prog[a.color][0] = 20; h.prog[b.color][0] = Track.abs(a.color, 23).let { (it - 13 * b.color + 52) % 52 }
        assertTrue(h.captures(a.color, 23)); assertFalse(h.captures(a.color, 8)); assertFalse(h.captures(a.color, 22))
        // exact roll to get home
        h.prog[a.color][1] = 54; var tries = 0
        while (tries++ < 200) { h.step = 0; h.turn = 0; h.roll(a, 0); if (h.die > 2) assertFalse(1 in h.moves) else assertTrue(1 in h.moves); if (h.step == 2 && h.moves.isEmpty()) continue; if (h.die == 3) break }
        h.step = 0; h.turn = 0; h.prog[a.color][0] = 20
        do { h.step = 0; h.roll(a, 0) } while (h.die != 3 || h.step != 1)
        assertTrue(h.describe(a.color, 0).contains("capture")); assertTrue(h.move(a, 0, 0)); assertEquals(-1, h.prog[b.color][0]); assertEquals(23, h.prog[a.color][0])
        run(h) { it.step == 0 }; assertSame("capture earns another roll", a, h.current)
    }

    @Test fun computerGamesFinish() {
        var turns = 0L
        repeat(60) { seed ->
            val g = game(2 + seed % 3, seed.toLong()); turns += run(g) { it.phase == 3 } / 1000
            val w = g.players[g.winner]; assertTrue(g.prog[w.color].all { it == Track.HOME })
            assertTrue(g.players.all { p -> g.prog[p.color].all { it in -1..Track.HOME } })
        }
        println("average game: ${turns / 60 / 60} minutes of table time")
    }

    /** Not a test: -Dserve=8127 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && !File("/tmp/ludo-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
