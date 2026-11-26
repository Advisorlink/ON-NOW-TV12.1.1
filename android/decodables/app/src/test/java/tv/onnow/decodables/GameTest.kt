package tv.onnow.decodables

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private val text = File("src/main/assets/puzzles.txt").readText()
    private val all = Puzzles.parse(text)
    private fun game(blue: Int, red: Int, seed: Long = 1): Game {
        val g = Game(all, Random(seed)); repeat(blue) { g.players += Player("b$it", "B$it", 0) }; repeat(red) { g.players += Player("r$it", "R$it", 1) }
        assertTrue(g.start(0)); return g
    }
    private fun next(g: Game, t: Long): Long { g.tick(t + 3300); return t + 3300 }

    @Test fun puzzleFile() {
        assertEquals("every line parses", text.lines().count { it.contains("|") }, all.size)
        assertTrue(all.size >= 90); assertEquals(80, text.lines().first().split(" ").toSet().size)
        assertEquals(all.size, all.map { it.answer }.toSet().size)
        all.forEach { assertTrue(it.answer, it.parts.size in 2..4 && it.parts.any { p -> p in Puzzles.names }); assertEquals(it.answer, 3, it.hints.size); assertTrue(it.hints.all { h -> h.isNotBlank() }) }
        assertTrue("letters as well as pictures", all.count { it.parts.any { p -> p !in Puzzles.names } } > 60)
        val p = all.first(); assertEquals("I Love You", p.answer); assertEquals(listOf("eye", "heart", "U"), p.parts); assertEquals("3 words, starting with I", p.hints[2])
    }

    @Test fun judging() {
        val g = game(1, 1); val j = g.judge!!; val other = g.players.first { it !== j }
        assertFalse("only the judge awards", g.award(other, 0, 0)); assertFalse(g.award(j, 2, 0))
        val first = g.cur
        assertTrue(g.award(j, 1, 0)); assertEquals(1, g.score[1]); assertEquals(1, g.step); assertFalse("once per card", g.award(j, 1, 0))
        assertFalse(g.tick(1000)); var t = next(g, 0); assertEquals(0, g.step); assertEquals(2, g.card); assertNotEquals(first, g.cur)
        assertTrue(g.award(j, -1, t)); assertArrayEquals("a pass scores nothing", intArrayOf(0, 1), g.score); t = next(g, t); assertEquals(3, g.card); assertSame(j, g.judge)
        assertTrue(g.award(j, 0, t)); t = next(g, t)
        assertEquals(2, g.round); assertEquals(1, g.card); assertSame("the other team judges the next round", other, g.judge)
        other.on = false; assertSame("a judge who left is skipped", j, g.judge)
    }

    @Test fun judgeOrderAndSolo() {
        val g = game(3, 1); val seen = ArrayList<String>()
        repeat(4) { seen += g.judge!!.name; g.round++ }
        assertEquals(listOf("B0", "R0", "B1", "B2"), seen)
        val solo = game(1, 0); val j = solo.judge!!; solo.round = 5; assertSame(j, solo.judge)
        assertFalse(Game(all).start(0))
    }

    @Test fun winningAndDeck() {
        val g = game(1, 1); g.target = 5; var t = 0L; val seen = HashSet<Int>(); var n = 0
        while (g.phase == 2 && n++ < 100) { seen += g.cur; assertTrue(g.award(g.judge!!, if (n % 3 == 0) 1 else 0, t)); t = next(g, t) }
        assertEquals(3, g.phase); assertEquals(0, g.winner); assertEquals(5, g.score[0]); assertEquals("no repeats", n, seen.size)
        val long = game(1, 1, 7); long.target = 30; t = 0; val order = ArrayList<Int>()
        repeat(all.size + 5) { order += long.cur; long.award(long.judge!!, -1, t); t = next(long, t) }
        assertEquals("every card is used before the deck repeats", all.size, order.take(all.size).toSet().size)
        assertNotEquals(order[all.size - 1], order[all.size])
    }

    /** Not a test: -Dserve=8127 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 280_000
        while (System.currentTimeMillis() < end && !File("/tmp/decodables-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
