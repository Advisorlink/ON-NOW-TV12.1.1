package tv.onnow.guesswho

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class GameTest {
    private fun game(seed: Long = 1): Game { val g = Game(Random(seed)); repeat(2) { g.players += Player("p$it", "P$it", it) }; assertTrue(g.start()); return g }

    @Test fun setup() {
        assertEquals(24, Faces.NAMES.size); assertEquals(24, Faces.NAMES.toSet().size)
        assertFalse(Game().start())
        repeat(200) { val g = game(it.toLong()); assertTrue(g.secret.all { s -> s in 0..23 }); assertNotEquals(g.secret[0], g.secret[1]); assertEquals(24, g.left(0)) }
    }

    @Test fun turnFlow() {
        val g = game(); val a = g.current; val b = g.players[1 - g.turn]
        assertFalse("you cannot answer your own question", g.answer(a, true))
        assertFalse("no ending the turn before an answer", g.endTurn(a))
        assertTrue(g.answer(b, false)); assertEquals(2, g.answer); assertEquals(1, g.step)
        assertFalse("one answer per question", g.answer(b, true))
        assertFalse("no guess after asking", g.guess(a, 0))
        assertTrue(g.flip(a, 3)); assertTrue(g.flip(a, 4)); assertTrue(g.flip(a, 4)); assertEquals(23, g.left(a.color)); assertEquals(24, g.left(b.color))
        assertFalse(g.flip(a, 24)); assertFalse(g.endTurn(b))
        assertTrue(g.endTurn(a)); assertSame(b, g.current); assertEquals(0, g.step); assertEquals(0, g.answer)
    }

    @Test fun guessing() {
        var g = game(5); var a = g.current; var b = g.players[1 - g.turn]
        assertFalse(g.guess(b, 0))
        assertTrue(g.guess(a, g.secret[b.color])); assertEquals(3, g.phase); assertSame(a, g.players[g.winner]); assertEquals(1, a.wins)
        assertFalse(g.flip(a, 1))
        g = game(6); a = g.current; b = g.players[1 - g.turn]
        assertTrue(g.guess(a, (g.secret[b.color] + 1) % 24)); assertSame("a wrong guess loses", b, g.players[g.winner])
        val first = g.turn; assertTrue(g.start()); assertNotEquals("the other player starts the next game", first, g.turn)
    }

    /** Not a test: -Dserve=8127 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && !File("/tmp/guesswho-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
