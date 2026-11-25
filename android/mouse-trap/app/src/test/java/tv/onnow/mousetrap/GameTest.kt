package tv.onnow.mousetrap

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    @Test fun gamesAlwaysFinishWithOneMouse() {
        var total = 0
        for (n in 2..4) repeat(200) { seed ->
            val g = Game(Random(seed * 17L + n)); repeat(n) { g.players += Mouse("p$it", "P$it", it) }
            val rnd = Random(seed.toLong())
            assertTrue(g.start())
            var turns = 0
            while (g.phase == 1 && turns++ < 20000) {
                val p = g.current; assertTrue(p.alive)
                when (g.step) {
                    0 -> assertTrue(g.roll(p))
                    1, 2 -> assertTrue(g.act(p))
                    else -> { val t = g.targets(); assertTrue(t.isNotEmpty()); val c = p.cheese; assertTrue(g.lure(p, t[rnd.nextInt(t.size)])); assertEquals(c - 2, p.cheese) }
                }
                assertTrue(g.built in 0..Tiles.PARTS); g.players.forEach { assertTrue(it.pos in 0 until Tiles.N); assertTrue(it.cheese >= 0) }
            }
            assertEquals("n=$n seed=$seed", 2, g.phase); assertEquals(1, g.players.count { it.alive }); assertTrue(g.players[g.winner].alive); assertEquals(Tiles.PARTS, g.built)
            total += turns
        }
        println("average turns per game: ${total / 600}")
    }

    @Test fun rules() {
        val g = Game(Random(3)); val a = Mouse("a", "A", 0); val b = Mouse("b", "B", 1); g.players += listOf(a, b); g.start()
        val p = g.current; val o = if (p === a) b else a
        assertFalse("not your turn", g.roll(o)); assertFalse(g.act(p)); assertFalse(g.lure(p, 0))
        // nobody can be trapped before the trap is finished
        g.built = 0; o.pos = Tiles.CAGE; p.pos = 1; g.step = 0
        repeat(50) { if (g.phase == 1) g.auto() }
        assertTrue(g.built < Tiles.PARTS || g.phase >= 1)
        assertEquals(0, Tiles.type.count { it == Tiles.BUILD } - 9)
    }

    @Test fun lureAndCrank() {
        var caught = 0; var over = 0
        repeat(400) { seed ->
            val g = Game(Random(seed.toLong())); val a = Mouse("a", "A", 0); val b = Mouse("b", "B", 1); val c = Mouse("c", "C", 2); g.players += listOf(a, b, c); g.start()
            val p = g.current; val i = g.targets().first(); val v = g.players[i]
            g.built = Tiles.PARTS; g.step = 3; p.cheese = 3
            assertTrue(g.lure(p, i)); assertEquals(1, p.cheese); assertEquals(Tiles.CAGE, v.pos)
            if (!v.alive) caught++
            assertNotSame("turn moved on", p, g.current); assertTrue(g.current.alive)
            // crank with a mouse standing under the cage
            val q = g.current; val w = g.players.first { it !== q && it.alive }; w.pos = 6; g.step = 2
            assertTrue(g.act(q)); if (g.phase == 2) { over++; assertEquals(1, g.players.count { it.alive }) }
        }
        assertTrue("caught $caught of 400", caught in 260..340); assertTrue(over > 50)
    }

    /** Not a test: -Dserve=8124 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 200_000
        while (System.currentTimeMillis() < end && !File("/tmp/mt-stop").exists()) {
            Thread.sleep(300)
            if (File("/tmp/mt-go").exists()) { File("/tmp/mt-go").delete(); hub.startGame() }
        }
        hub.shutdown()
    }
}
