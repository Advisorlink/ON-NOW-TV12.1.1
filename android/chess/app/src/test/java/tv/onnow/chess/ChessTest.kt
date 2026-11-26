package tv.onnow.chess

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.Random

class ChessTest {
    private fun at(fen: String) = Chess().also { it.setFen(fen) }

    @Test fun moveCountsMatchTheKnownTables() {
        assertEquals(20, Chess().perft(1)); assertEquals(8902, Chess().perft(3)); assertEquals(197281, Chess().perft(4))
        val kiwi = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1"
        assertEquals(48, at(kiwi).perft(1)); assertEquals(2039, at(kiwi).perft(2)); assertEquals(97862, at(kiwi).perft(3))
        assertEquals(43238, at("8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1").perft(4))
        assertEquals(9467, at("r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1").perft(3))
        assertEquals(62379, at("rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8").perft(3))
    }

    @Test fun endings() {
        val c = Chess()
        for (m in listOf("f2f3", "e7e5", "g2g4", "d8h4")) { val l = c.legal().first { Chess.name(Chess.from(it)) + Chess.name(Chess.dest(it)) == m }; if (m == "d8h4") assertEquals("Qh4#", c.san(l)); c.play(l) }
        assertEquals(1, c.status())
        assertEquals(2, at("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1").status())
        assertEquals(5, at("7k/8/6K1/8/8/8/8/5B2 w - - 0 1").status())
        assertEquals(3, at("7k/8/6K1/8/8/8/8/5R2 w - - 100 80").status())
        val r = Chess()
        repeat(2) { for (m in listOf("g1f3", "g8f6", "f3g1", "f6g8")) r.play(r.legal().first { Chess.name(Chess.from(it)) + Chess.name(Chess.dest(it)) == m }) }
        assertEquals(4, r.status())
        val k = at("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1")
        assertEquals("O-O", k.san(k.legal().first { Chess.flag(it) == 2 && Chess.dest(it) == 6 }))
        val p = at("8/P6k/8/8/8/8/8/K7 w - - 0 1"); assertEquals(4, p.legal().count { Chess.promo(it) != 0 })
    }

    @Test fun computerPlaysWholeGames() {
        // mate in one is found at every level above easy
        for (lv in 1..2) { val c = at("6k1/5ppp/8/8/8/8/5PPP/R5K1 w - - 0 1"); val m = c.think(lv, Random(1)); assertEquals("Ra8#", c.san(m)) }
        // hard takes a free queen
        val q = at("4k3/8/8/3q4/4P3/8/8/4K3 w - - 0 1"); assertEquals("exd5", q.san(q.think(2, Random(1))))
        var done = 0
        repeat(6) { seed ->
            val c = Chess(); val rnd = Random(seed.toLong()); var plies = 0
            while (c.status() == 0 && plies++ < 400) { val m = c.think(if (plies % 2 == 0) 0 else 1, rnd); assertTrue(m in c.legal()); c.play(m) }
            if (c.status() != 0) done++
        }
        println("games finished: $done of 6"); assertTrue(done >= 3)
    }

    /** Not a test: -Dserve=8125 keeps the real hub up so the phone page can be driven from a browser. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 240_000
        while (System.currentTimeMillis() < end && !File("/tmp/chess-stop").exists()) Thread.sleep(300)
        hub.shutdown()
    }
}
