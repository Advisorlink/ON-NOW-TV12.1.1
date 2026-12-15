package tv.onnow.gamesnight

import org.junit.Assert.*
import org.junit.Test
import tv.onnow.kit.GameHub
import tv.onnow.kit.P
import java.io.File

class GameTest {
    /** Not a test: -Dserve=8127 keeps the real room up so the phone page can be driven from a browser.
     *  Writing a port number into /tmp/gn-game pretends a game was opened; deleting the file closes it. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val yz = tv.onnow.yahtzee.Hub(port + 1, asset); yz.logoFile = File("/tmp/gn.png"); yz.start(30000, true)
        val end = System.currentTimeMillis() + 280_000; var last = 0
        while (System.currentTimeMillis() < end && !File("/tmp/gamesnight-stop").exists()) {
            val g = File("/tmp/gn-game").takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
            if (g != last) { last = g; hub.setGame(g, "Guess Who?") }
            Thread.sleep(200)
        }
        hub.shutdown(); yz.shutdown()
    }

    private val root = File("src/main/assets")
    private val asset: (String) -> java.io.InputStream? = { p -> File(root, p).takeIf { it.isFile }?.inputStream() }

    /** Retro library on the server (only run by hand: RETRO_LIB=<list address>): its games join the packed ones and download through the box. */
    @Test fun retroLibrary() {
        val lib = System.getenv("RETRO_LIB") ?: return
        val dir = File(System.getProperty("java.io.tmpdir"), "retro-lib-" + System.nanoTime()); val h = tv.onnow.retro.RetroHub(18432, asset, dir); h.library = listOf("https://127.0.0.1:1/retro/games", lib); h.start(30000, true)
        try {
            fun open(path: String): Pair<Int, ByteArray> { val c = java.net.URL("http://127.0.0.1:18432$path").openConnection() as java.net.HttpURLConnection; val code = c.responseCode; return code to (if (code < 400) c.inputStream.use { it.readBytes() } else ByteArray(0)) }
            val list = org.json.JSONArray(String(open("/games.json").second)); val far = (0 until list.length()).map { list.getJSONObject(it) }.filter { it.has("url") }
            assertTrue(list.length() > far.size); assertTrue(far.isNotEmpty())
            for (g in far) { assertTrue(g.getString("url").startsWith("https://")); assertTrue(g.getString("cover").startsWith("https://")); val rom = open("/roms/" + g.getString("file")); assertEquals(200, rom.first); assertEquals(g.getInt("size"), rom.second.size); assertNotNull(h.rom(g.getString("file"))) }
            println("RETRO LIBRARY OK " + far.map { it.getString("id") })
            h.library = listOf("https://127.0.0.1:1/retro/games"); Thread.sleep(100)
            assertEquals(list.length(), tv.onnow.retro.RetroHub(18433, asset, dir).let { o -> o.start(30000, true); try { org.json.JSONArray(String(java.net.URL("http://127.0.0.1:18433/games.json").readBytes())).length() } finally { o.shutdown() } })
        } finally { h.shutdown(); dir.deleteRecursively() }
    }

    /** Retro Arcade: the box serves the emulator and games, keeps a saved game exactly as sent, and seats phones as controllers 1-4. */
    @Test fun retroServer() {
        val dir = File(System.getProperty("java.io.tmpdir"), "retro-test-" + System.nanoTime()); val h = tv.onnow.retro.RetroHub(18422, asset, dir); h.start(30000, true)
        try {
            fun open(path: String, body: ByteArray? = null): Pair<Int, ByteArray> { val c = java.net.URL("http://127.0.0.1:18422$path").openConnection() as java.net.HttpURLConnection
                if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
                val code = c.responseCode; return code to (if (code < 400) c.inputStream.use { it.readBytes() } else ByteArray(0)) }
            assertEquals(200, open("/").first); assertEquals(200, open("/tv/index.html").first); assertEquals(200, open("/tv/data/loader.js").first); assertEquals(200, open("/tv/art/bg-snes.jpg").first); assertEquals(404, open("/tv/../../x").first)
            val list = org.json.JSONArray(String(open("/games.json").second)); assertTrue(list.length() >= 3)
            for (i in 0 until list.length()) { val g = list.getJSONObject(i); assertFalse(g.getBoolean("saved")); assertTrue(g.getString("sys") in listOf("nes", "snes"))
                val rom = open("/roms/" + g.getString("file")); assertEquals(200, rom.first); assertTrue(rom.second.size > 20000) }
            assertEquals(404, open("/state/nova").first)
            val state = ByteArray(700_000) { (it * 31 + it / 7).toByte() }
            assertEquals(200, open("/state/nova", state).first); assertArrayEquals(state, open("/state/nova").second)
            assertTrue(org.json.JSONArray(String(open("/games.json").second)).getJSONObject(0).getBoolean("saved"))
        } finally { h.shutdown(); dir.deleteRecursively() }
    }
    private fun seat(h: GameHub, n: Int) { repeat(n) { h.known["player$it"] = P("player$it", "P$it") } }
    /** Lets the computer play every seat until the game ends; time is faked so nothing waits. */
    private fun autoplay(h: GameHub, maxSteps: Int = 400000): Boolean {
        var t = System.currentTimeMillis() + 60000; h.autoAll = true
        var n = 0; while (h.phase == 2 && n++ < maxSteps) { t += 700; synchronized(h.lock) { h.tick(t) } }
        return h.phase == 3
    }

    @Test fun connect4RulesAndComputer() {
        val C = tv.onnow.connect4.Hub
        assertEquals(69, C.LINES.size)
        val b = IntArray(42) { -1 }; for (c in 0..2) b[c] = 0
        assertNull(C.won(b)); assertEquals("takes the win", 3, C.best(b.clone(), 0)); assertEquals("blocks the win", 3, C.best(b.clone(), 1)); b[3] = 0; assertNotNull(C.won(b))
        val h = tv.onnow.connect4.Hub(0, asset); seat(h, 2); h.startGame(); assertEquals(2, h.phase)
        val first = h.turn; assertFalse(h.drop(1 - first, 0, 0)); assertTrue(h.drop(first, 0, 0)); assertEquals(first, h.b[0]); assertEquals(1 - first, h.turn)
        repeat(5) { assertTrue(h.drop(h.turn, 0, 0)) }; assertFalse("column full", h.drop(h.turn, 0, 0))
        assertTrue(autoplay(h)); assertTrue(h.line != null || h.b.none { it < 0 })
    }

    @Test fun yahtzeeScoring() {
        val Y = tv.onnow.yahtzee.Hub
        assertEquals(50, Y.points(intArrayOf(4, 4, 4, 4, 4), 11)); assertEquals(25, Y.points(intArrayOf(2, 2, 3, 3, 3), 8)); assertEquals(0, Y.points(intArrayOf(2, 2, 2, 2, 3), 8))
        assertEquals(30, Y.points(intArrayOf(1, 2, 3, 4, 6), 9)); assertEquals(0, Y.points(intArrayOf(1, 2, 3, 4, 6), 10)); assertEquals(40, Y.points(intArrayOf(2, 3, 4, 5, 6), 10))
        assertEquals(12, Y.points(intArrayOf(4, 4, 4, 1, 2), 3)); assertEquals(15, Y.points(intArrayOf(4, 4, 4, 1, 2), 6)); assertEquals(0, Y.points(intArrayOf(4, 4, 4, 1, 2), 7)); assertEquals(15, Y.points(intArrayOf(4, 4, 4, 1, 2), 12))
        assertEquals(63 + 35, Y.total(intArrayOf(3, 6, 9, 12, 15, 18, -1, -1, -1, -1, -1, -1, -1)))
        val h = tv.onnow.yahtzee.Hub(0, asset); seat(h, 3); h.startGame()
        assertFalse("must roll first", h.take(0, 12, 0)); assertTrue(h.roll(0, 0)); assertFalse(h.roll(1, 0)); assertTrue(h.hold(0, 2)); val kept = h.dice[2]; assertTrue(h.roll(0, 0)); assertEquals(kept, h.dice[2])
        assertTrue(h.roll(0, 0)); assertFalse("only three rolls", h.roll(0, 0)); assertTrue(h.take(0, 12, 0)); assertEquals(1, h.turn); assertFalse(h.held.any { it })
        assertTrue(autoplay(h)); assertTrue(h.cards.all { c -> c.none { it < 0 } }); assertEquals(h.cards.maxOf { Y.total(it) }, Y.total(h.cards[h.winner]))
    }

    @Test fun draughtsRules() {
        val p = tv.onnow.draughts.Pos.start()
        assertEquals(12, p.b.count { it == 1 }); assertEquals(12, p.b.count { it == 3 }); assertEquals(7, p.moves().size)
        val q = tv.onnow.draughts.Pos(IntArray(64), 0); q.b[0] = 1; q.b[9] = 3; q.b[27] = 3; q.b[6] = 1
        assertEquals("a capture is compulsory", listOf(listOf(0, 18, 9)), q.moves().map { it.toList() })
        q.play(q.moves()[0]); assertEquals("must keep jumping", 0, q.turn); assertEquals(18, q.chain); assertEquals(listOf(listOf(18, 36, 27)), q.moves().map { it.toList() })
        q.play(q.moves()[0]); assertEquals(1, q.turn); assertEquals(0, q.b.count { it >= 3 }); assertTrue(q.moves().isEmpty())
        val k = tv.onnow.draughts.Pos(IntArray(64), 0); k.b[49] = 1; k.b[63] = 3; k.play(k.moves().first { it[1] == 56 }); assertEquals("crowned", 2, k.b[56])
        val h = tv.onnow.draughts.Hub(0, asset); seat(h, 2); h.startGame(); assertFalse(h.move(1, 40, 33, 0)); assertTrue(h.move(0, 16, 25, 0))
        assertTrue(autoplay(h, 3000))
    }

    @Test fun triviaQuestionsAndGame() {
        val T = tv.onnow.trivia.Hub
        val qs = T.parse(File(root, "trivia/questions.txt").readText()); assertEquals(108, qs.size)
        for (c in 0..5) assertEquals(18, qs.count { it.cat == c })
        for (q in qs) { assertEquals(q.text, 4, (q.wrong + q.right).map { it.lowercase() }.toSet().size); assertTrue(q.text.endsWith("?")) }
        assertEquals(qs.size, qs.map { it.text }.toSet().size)
        for (g in 0..5) { assertEquals(g, T.cat(g * 5)); assertEquals(4, (1..4).map { T.cat(g * 5 + it) }.toSet().size) }
        val h = tv.onnow.trivia.Hub(0, asset); seat(h, 3); h.opt = 2; h.startGame(); val a = h.turn
        assertFalse(h.go(a, 1, 0)); assertTrue(h.roll(a, 0)); assertTrue(h.go(a, -1, 0)); assertEquals((30 - h.die) % 30, h.pos[a])
        assertTrue(autoplay(h)); assertEquals(3, h.have(h.winner))
    }

    @Test fun checkersArrowsAndMatch() {
        val h = tv.onnow.draughts.Hub(0, asset); seat(h, 2); h.opt = 1; h.startGame(); val now = System.currentTimeMillis()
        assertEquals(2, h.need); assertEquals(-1, h.picked); assertTrue(h.cur in h.spots())
        assertFalse("only the player on turn steers", h.steer(1, 1, 0)); val first = h.cur
        assertTrue(h.steer(0, 1, 0)); assertTrue(h.cur in h.spots()); assertNotEquals(first, h.cur)
        assertTrue(h.select(0, now)); val from = h.picked; assertTrue(from >= 0); assertTrue(h.cur in h.spots())
        assertTrue(h.undo(0)); assertEquals(-1, h.picked); assertEquals(from, h.cur)
        assertTrue(h.select(0, now)); val to = h.cur; assertTrue(h.select(0, now)); assertEquals(1, h.pos.turn); assertEquals(0, h.pos.b[from]); assertEquals(1, h.pos.b[to])
        // Leave seat 1 with one trapped man so seat 0 wins the round, then the match on the second round.
        for (round in 1..2) { val b = h.pos.b; b.fill(0); b[62] = 3; b[53] = 1; b[55] = 1; b[44] = 1; b[46] = 1; b[0] = 1; h.pos.turn = 0; h.pos.chain = -1
            assertTrue(h.move(0, 0, 9, now)); assertEquals(round, h.won[0])
            if (round == 1) { assertEquals(2, h.phase); assertTrue(h.tick(now + 5000)); assertEquals(2, h.round); assertEquals(12, h.count(0)); assertEquals("black and red swap who starts", 1, h.pos.turn) } }
        assertEquals(3, h.phase); assertEquals(0, h.winner)
        val d = tv.onnow.draw.Hub(0, asset); seat(d, 4); d.startGame(); val o = org.json.JSONObject(); val dr = d.seats[d.drawer]
        assertTrue(d.act(dr, d.drawer, "go", o, now)); assertFalse(d.act(dr, d.drawer, "ungot", o, now)); assertTrue(d.act(dr, d.drawer, "got", o, now)); assertEquals(1, d.scores[d.team(d.drawer)])
        assertTrue(d.act(dr, d.drawer, "ungot", o, now)); assertEquals(0, d.scores[d.team(d.drawer)]); assertEquals(0, d.gotNow)
        val w = tv.onnow.wheel.Hub(0, asset); seat(w, 2); w.startGame(); val host = w.known.values.first(); val guest = w.seats.first { it !== host }; val before = w.puzzle
        assertFalse(w.act(guest, w.seats.indexOf(guest), "next", o, now)); assertEquals(before, w.puzzle); assertTrue(w.act(host, w.seats.indexOf(host), "next", o, now)); assertNotEquals(before, w.puzzle)
        assertEquals("$1,250", w.cash(1250)); assertTrue(tv.onnow.wheel.Hub.PUZZLES.all { z -> tv.onnow.wheel.Hub.rows(z[1]).let { it.size <= 4 && it.all { r -> r.length <= 12 } } })
        assertTrue(w.act(host, w.seats.indexOf(host), "end", o, now)); assertEquals(3, w.phase)
    }
    @Test fun olderGamesCarryTheSharedLook() {
        val web = java.io.File("/tmp/gn-merged/assets/ludo"); if (!web.isDirectory) return
        val h = tv.onnow.ludo.Hub(8377) { p -> if (p == "web/gn.png") "png".byteInputStream() else java.io.File(web, p).takeIf { it.isFile }?.inputStream() }; h.start(5000, true)
        try { val page = java.net.URL("http://localhost:8377/").readText()
            assertTrue(page.contains("gnbar")); assertTrue(page.contains("connected-pill")); assertEquals("png", java.net.URL("http://localhost:8377/gn.png").readText())
            for (g in listOf("monopoly", "decodables", "party", "guesswho", "fivesec", "mousetrap", "battleships", "snakes", "chess")) {
                assertTrue(g, java.io.File("/tmp/gn-merged/assets/$g/web/index.html").readText().contains("gnbar")); assertTrue(g, java.io.File("/tmp/gn-merged/java/tv/onnow").walk().any { it.name == "Hub.kt" && it.readText().contains("\"/gn.png\"") }) }
        } finally { h.shutdown() }
    }
    @Test fun logoGameRules() {
        val L = tv.onnow.logo.Hub; val h = tv.onnow.logo.Hub(0, asset); assertEquals(61, h.cards.size)
        for (c in h.cards) { assertTrue(c.q.all { it.length > 8 } && c.a.all { it.isNotBlank() }); if (c.type == 'P') assertTrue(c.pic, File(root, "logo/pics/${c.pic}.jpg").isFile) else assertEquals("", c.pic) }
        assertEquals(34, h.cards.count { it.type == 'P' }); assertEquals(listOf(0, 1, 2, 3), L.PATH.take(4)); assertTrue((0..3).all { c -> L.PATH.count { it == c } >= 8 })
        assertEquals(0, L.next(-1, 0)); assertEquals(3, L.next(-1, 3)); assertEquals(L.N, L.next(L.N - 1, 0)); assertTrue(L.next(3, 0) > 3)
        assertEquals("logo/pics/qantas.jpg", h.file("/pic/qantas.jpg")); assertNull(h.file("/pic/../x.jpg"))
        seat(h, 3); h.startGame(); var now = 1000L; val qm = h.qm; val a = (qm + 1) % 3; val b = (qm + 2) % 3
        fun wait() { now += 10000; assertTrue(h.tick(now)) }
        assertEquals(a, h.cur); assertFalse("only the Question Master judges", h.judge(a, true, now))
        assertTrue(h.judge(qm, true, now)); assertEquals(0, h.pos[a]); assertEquals(1, h.step); wait(); assertEquals(1, h.qi); assertEquals("a right answer keeps the turn", a, h.cur)
        assertTrue(h.judge(qm, false, now)); assertEquals("a wrong answer passes the same question on", b, h.cur); assertEquals(1, h.qi); assertEquals(0, h.step)
        assertTrue(h.judge(qm, false, now)); assertEquals(-2, h.res[1]); assertEquals(1, h.step); wait(); assertEquals(2, h.qi); assertEquals("after nobody gets it the first player is asked next", a, h.cur)
        assertTrue(h.judge(qm, false, now)); assertTrue(h.judge(qm, true, now)); assertEquals("a bonus move to the next yellow space", L.next(-1, 2), h.pos[b]); wait(); assertEquals(3, h.qi); assertEquals(b, h.cur)
        assertTrue(h.judge(qm, true, now)); assertEquals(L.next(L.next(-1, 2), 3), h.pos[b]); val card = h.cardNo; wait()
        assertEquals("the next player becomes Question Master", (qm + 1) % 3, h.qm); assertEquals(card + 1, h.cardNo); assertEquals(0, h.qi); assertEquals((qm + 2) % 3, h.cur)
        // Winning Zone: entering it does not win; then two in a row, or a red question, does.
        val c = h.cur; h.pos[c] = L.N - 1; val last = L.PATH[L.N - 1]; h.qi = (last + 1) % 3
        assertTrue(h.judge(h.qm, true, now)); assertEquals(L.N, h.pos[c]); assertEquals(2, h.phase); wait()
        assertTrue(h.judge(h.qm, true, now)); assertEquals(2, h.phase); assertEquals(1, h.streak[c])
        if (h.qi < 3) { wait(); assertTrue(h.judge(h.qm, true, now)) }
        assertEquals(3, h.phase); assertEquals(c, h.winner)
        val r = tv.onnow.logo.Hub(0, asset); seat(r, 2); r.startGame(); r.pos[r.cur] = L.N; r.qi = 3; assertTrue(r.judge(r.qm, true, now)); assertEquals("a red question wins from the zone", 3, r.phase)
        val w = tv.onnow.logo.Hub(0, asset); seat(w, 2); w.startGame(); w.pos[w.cur] = L.N; w.streak[w.cur] = 1; w.qi = 0; assertTrue(w.judge(w.qm, false, now)); assertEquals("a wrong answer breaks the run", 0, w.streak[w.cur]); assertEquals(2, w.phase)
        h.shutdown(); r.shutdown(); w.shutdown()
    }
    @Test fun playerPhotosFollowTheName() {
        val F = tv.onnow.kit.Faces; val jpg = File(root, "tiles/logo.jpg").readBytes()
        assertNull(F.get("Nobody")); assertFalse(F.photo("Zed", "not a picture".toByteArray())); assertNull(F.get("Zed")?.photo)
        F.avatar("Zed", 21); assertEquals(21, F.get(" ZED ")!!.av); assertTrue((0..24).all { File(root, "kit/av$it.jpg").isFile }); F.avatar("Zed", 5); assertEquals(5, F.get(" ZED ")!!.av); assertTrue(F.photo("Zed", jpg)); assertNotNull(F.get("zed")!!.photo); assertEquals(5, F.get("zed")!!.av)
        assertTrue(F.photo("Zed", null)); assertNull(F.get("Zed")!!.photo)
        assertEquals("hello", String(F.base64("aGVsbG8=")!!)); assertNull(F.base64("a b"))
        val dir = File(System.getProperty("java.io.tmpdir"), "gn-faces-test"); dir.deleteRecursively(); F.dir = dir
        try { assertTrue(F.photo("Kept", jpg)); assertEquals(1, dir.listFiles()!!.size); assertTrue(F.photo("Kept", null)); assertEquals(0, dir.listFiles()!!.size) } finally { F.dir = null; dir.deleteRecursively() }
    }
    @Test fun tappleRules() {
        val T = tv.onnow.tapple.Hub; assertEquals(20, T.LETTERS.length); assertTrue("QUVXYZ".none { it in T.LETTERS }); assertEquals(T.CATS.size, T.CATS.toSet().size)
        val h = tv.onnow.tapple.Hub(0, asset); seat(h, 3); h.startGame(); var now = 1000L; val s = h.starter
        assertEquals(0, h.step); assertEquals(4, h.card.size); assertFalse(h.start((s + 1) % 3, now)); assertFalse(h.press(s, 0, now))
        assertTrue(h.act(h.seats[s], s, "cat", org.json.JSONObject().put("d", 1), now)); assertEquals(h.card[1], h.cat); assertTrue(h.start(s, now)); assertEquals(1, h.step); assertEquals(s, h.cur)
        assertFalse("not your turn", h.press((s + 1) % 3, 0, now)); assertTrue(h.press(s, 0, now)); assertEquals((s + 1) % 3, h.cur); assertFalse("a used letter", h.press(h.cur, 0, now)); assertEquals(now + T.TURN, h.endsAt)
        // Out of time: that player sits out and play moves on.
        val slow = h.cur; now += T.TURN + 1; assertTrue(h.tick(now)); assertFalse(h.alive[slow]); assertEquals(2, h.left()); assertEquals((slow + 1) % 3, h.cur)
        // A challenge from more than half of the others throws the answer out.
        val a = h.cur; assertTrue(h.press(a, 1, now)); val b = h.cur; assertFalse(h.challenge(a, now)); assertTrue(h.challenge(slow, now)); assertTrue(h.alive[a]); assertTrue(h.challenge(b, now))
        assertFalse(h.alive[a]); assertEquals(2, h.step); assertEquals(b, h.roundWinner); assertEquals(1, h.won[b]); assertEquals(2, h.phase)
        now += 5000; assertTrue(h.tick(now)); assertEquals(0, h.step); assertEquals("the round winner starts the next", b, h.starter); assertTrue(h.alive.all { it }); assertTrue(h.used.none { it })
        // Overtime: all twenty letters gone resets the wheel with a new category, two answers a turn, and two cards at stake.
        assertTrue(h.start(b, now)); val first = h.cat; for (i in 0..19) assertTrue(h.press(h.cur, i, now))
        assertEquals(2, h.need); assertEquals(2, h.stake); assertTrue(h.used.none { it }); assertNotEquals(first, h.cat)
        val c = h.cur; assertTrue(h.press(c, 0, now)); assertEquals("two answers in the same turn", c, h.cur); assertTrue(h.press(c, 1, now)); assertNotEquals(c, h.cur)
        while (h.left() > 1) { now += T.TURN + 1; assertTrue(h.tick(now)) }
        val w = h.roundWinner; assertEquals(if (w == b) 3 else 2, h.won[w]); if (w == b) { assertEquals(3, h.phase); assertEquals(b, h.winner) } else assertEquals(2, h.phase)
        h.shutdown()
    }
    @Test fun drawingTeams() {
        val D = tv.onnow.draw.Hub
        assertTrue(D.WORDS.size > 120); assertTrue("ice cream" in D.WORDS); assertEquals(D.WORDS.size, D.WORDS.toSet().size)
        val h = tv.onnow.draw.Hub(0, asset); seat(h, 4); h.startGame(); val now = System.currentTimeMillis(); val p = h.seats; val o = org.json.JSONObject()
        assertEquals(2, h.teams); assertEquals(0, h.team(2)); assertEquals(1, h.team(3)); assertEquals(0, h.step)
        assertFalse(h.act(p[1], 1, "go", o, now)); assertTrue(h.act(p[0], 0, "go", o, now)); assertEquals(1, h.step)
        h.act(p[0], 0, "st", org.json.JSONObject("{c:1,w:0,p:[0.1,0.2,0.3,0.4]}"), now); assertEquals(1, h.strokes.size)
        val w = h.word; assertFalse("only the drawer scores", h.act(p[2], 2, "got", o, now)); assertTrue(h.act(p[0], 0, "got", o, now))
        assertEquals(1, h.scores[0]); assertEquals(0, h.scores[1]); assertNotEquals(w, h.word); assertEquals("the pad is wiped for the next word", 0, h.strokes.size)
        assertTrue(h.act(p[0], 0, "skip", o, now)); assertTrue(h.act(p[0], 0, "skip", o, now)); assertFalse("two skips a turn", h.act(p[0], 0, "skip", o, now))
        assertTrue(autoplay(h)); assertEquals(1, h.scores[0]); assertTrue(h.msg.contains("Blue Team wins"))
    }

    @Test fun wheelOfFortune() {
        val W = tv.onnow.wheel.Hub
        assertEquals(24, W.WEDGES.size); assertTrue(W.PUZZLES.size >= 50); assertEquals(W.PUZZLES.size, W.PUZZLES.map { it[1] }.toSet().size)
        for (q in W.PUZZLES) { assertEquals(2, q.size); val rows = W.rows(q[1]); assertTrue(q[1], rows.size <= 4 && rows.all { it.length <= 13 }); assertTrue(q[1].all { it == ' ' || it in 'A'..'Z' }) }
        val h = tv.onnow.wheel.Hub(0, asset); seat(h, 2); h.startGame(); val a = h.turn; var now = 0L
        assertFalse("must spin before calling a consonant", h.letter(a, 'T', now)); assertFalse("vowels cost 250", h.letter(a, 'E', now))
        assertTrue(h.spin(a, now)); assertEquals(1, h.step); assertFalse(h.spin(a, now)); h.idx = 0; synchronized(h.lock) { h.tick(now + 5000) }; assertEquals(2, h.step)
        val c = h.puzzle.first { it in 'A'..'Z' && it !in W.VOWELS }; val n = h.puzzle.count { it == c }
        assertTrue(h.letter(a, c, now)); assertEquals(500 * n, h.money[a]); assertEquals(a, h.turn); assertEquals(0, h.step); assertTrue(h.board().contains(c)); assertTrue(h.board().contains('_'))
        val v = W.VOWELS.first { it in h.puzzle }; assertTrue(h.letter(a, v, now)); assertEquals(500 * n - 250, h.money[a])
        assertTrue(h.solve(a, "wrong answer", now)); assertEquals(1 - a, h.turn)
        assertTrue(h.solve(1 - a, h.puzzle.lowercase(), now)); assertEquals(3, h.step); assertEquals(500, h.bank[1 - a]); assertEquals(0, h.money[a]); assertFalse(h.board().contains('_'))
        assertTrue(autoplay(h)); assertEquals(h.bank.max(), h.bank[h.winner])
    }

    @Test fun hangmanRules() {
        assertEquals(8, tv.onnow.hangman.Hub.CATS.size); for (c in tv.onnow.hangman.Hub.CATS) { assertEquals(c.first, 20, c.second.size); for (w in c.second) assertTrue(w, w.matches(Regex("[A-Z ]+")) && w.split(" ").all { it.length <= 13 }) }
        val h = tv.onnow.hangman.Hub(0, asset); seat(h, 2); h.startGame(); val now = System.currentTimeMillis(); val t = h.turn; h.word = "HELLO WORLD"; h.guessed.fill(false)
        assertTrue(h.letter(t, 'L', now)); assertEquals(300, h.pts[t]); assertEquals(t, h.turn); assertEquals("__LL_ ___L_", h.board())
        assertFalse(h.letter(t, 'L', now)); assertTrue(h.letter(t, 'Z', now)); assertEquals(1, h.wrong); assertEquals(1 - t, h.turn)
        for (c in "HEOWRD") assertTrue(h.letter(1 - t, c, now)); assertEquals(1, h.step); assertEquals(700 + 500, h.pts[1 - t])
        val s = tv.onnow.hangman.Hub(0, asset); seat(s, 3); s.opt = 1; s.startGame(); assertEquals(4, s.step); assertEquals(3, s.rounds); val who = s.setter
        assertFalse(s.setWord((who + 1) % 3, "CHEAT", "", now)); assertTrue(s.setWord(who, "x", "", now)); assertEquals(4, s.step)
        assertTrue(s.setWord(who, "pine-apple!", "Fruit", now)); assertEquals("PINEAPPLE", s.word); assertEquals(0, s.step); assertNotEquals(who, s.turn)
        repeat(6) { i -> val g = s.turn; assertNotEquals(who, g); assertTrue(s.letter(g, "ZXQJKW"[i], now)) }; assertEquals(1, s.step); assertEquals(500, s.pts[who])
        repeat(4) { val g = tv.onnow.hangman.Hub(0, asset); seat(g, 1 + it % 3); g.bots = 1; g.opt = it % 2; g.startGame(); assertTrue(autoplay(g, 4000)); assertEquals(3, g.phase) }
    }
    @Test fun dealRules() {
        val h = tv.onnow.deal.Hub(0, asset); seat(h, 1); h.startGame(); val now = System.currentTimeMillis(); assertEquals(24, h.value.toSet().size); assertEquals("$0.01", tv.onnow.deal.Hub.cash(1)); assertEquals("$500,000", tv.onnow.deal.Hub.cash(50000000))
        assertTrue(h.pick(0, 4, now)); assertEquals(4, h.own); assertFalse(h.pick(0, 4, now)); assertEquals(6, h.toOpen)
        for (c in listOf(0, 1, 2, 3, 5, 6)) assertTrue(h.pick(0, c, now)); assertEquals(2, h.step); assertTrue(h.offer > 0); assertTrue(h.offer < h.left().sumOf { h.value[it] } / h.left().size)
        assertTrue(h.choose(0, false, now)); assertEquals(1, h.step); assertEquals(5, h.toOpen)
        for (c in 7..11) h.pick(0, c, now); val offer = h.offer; assertTrue(h.choose(0, true, now)); assertEquals(4, h.step); assertEquals(offer, h.won[0]); synchronized(h.lock) { h.tick(now + 8000) }; assertEquals(3, h.phase)
        val f = tv.onnow.deal.Hub(0, asset); seat(f, 1); f.startGame(); f.pick(0, 0, now); var c = 1
        while (f.step != 3) { if (f.step == 1) f.pick(0, c++, now) else f.choose(0, false, now) }; assertEquals(2, f.left().size); val other = f.left().first { it != 0 }; f.choose(0, true, now); assertEquals(f.value[other], f.won[0])
        val t = tv.onnow.deal.Hub(0, asset); seat(t, 3); t.opt = 2; t.startGame(); t.pick(0, 0, now); assertEquals(1, t.actor); assertFalse(t.pick(0, 1, now)); assertTrue(t.pick(1, 1, now))
        var k = 2; while (t.step == 1) { t.pick(t.actor, k++, now) }; t.choose(0, true, now); t.choose(1, false, now); assertEquals(2, t.step); t.choose(2, true, now); assertEquals(4, t.step); assertTrue(t.won.all { it == t.offer })
        repeat(6) { val g = tv.onnow.deal.Hub(0, asset); seat(g, 1 + it % 4); g.opt = it % 3; g.startGame(); assertTrue(autoplay(g, 4000)); assertEquals(3, g.phase) }
    }
    @Test fun scatterRules() {
        assertTrue(tv.onnow.scatter.Hub.CATS.size >= 64); assertEquals(tv.onnow.scatter.Hub.CATS.size, tv.onnow.scatter.Hub.CATS.toSet().size); assertEquals("SIMPSONS", tv.onnow.scatter.Hub.norm("The Simpsons"))
        val h = tv.onnow.scatter.Hub(0, asset); seat(h, 3); h.startGame(); val now = System.currentTimeMillis(); h.letter = 'S'; assertEquals(8, h.cats.size)
        fun ans(s: Int, i: Int, v: String) = h.act(h.seats[s], s, "ans", org.json.JSONObject().put("i", i).put("v", v), now)
        ans(0, 0, "Sausage"); ans(1, 0, "sausage "); ans(2, 0, "Spaghetti"); ans(0, 1, "The Shining"); ans(1, 1, "Jaws"); ans(2, 1, "Sqzzx")
        for (s in 0..2) h.act(h.seats[s], s, "done", org.json.JSONObject(), now); assertEquals(1, h.step); assertEquals(0, h.ci)
        h.act(h.seats[0], 0, "next", org.json.JSONObject(), now); assertEquals(listOf(0, 0, 1), h.pts.toList()); assertEquals(1, h.ci)
        assertFalse(h.act(h.seats[0], 0, "rej", org.json.JSONObject().put("s", 1), now)); assertFalse(h.act(h.seats[2], 2, "rej", org.json.JSONObject().put("s", 2), now))
        assertTrue(h.act(h.seats[0], 0, "rej", org.json.JSONObject().put("s", 2), now)); assertTrue(h.act(h.seats[1], 1, "rej", org.json.JSONObject().put("s", 2), now))
        h.act(h.seats[0], 0, "next", org.json.JSONObject(), now); assertEquals(listOf(1, 0, 1), h.pts.toList())
        repeat(3) { val g = tv.onnow.scatter.Hub(0, asset); seat(g, 2 + it); g.opt = it; g.startGame(); assertTrue(autoplay(g, 4000)); assertEquals(3, g.phase) }
    }
    @Test fun scrabbleRules() {
        val h = tv.onnow.scrabble.Hub(0, asset); assertTrue(h.dict.size > 270000); assertTrue(h.isWord("QI")); assertTrue(h.isWord("ZA")); assertFalse(h.isWord("ZQ")); assertEquals(100, tv.onnow.scrabble.Hub.COUNT.sum() + 2)
        seat(h, 2); h.startGame(); val now = System.currentTimeMillis(); assertEquals(86, h.bag.size); val t = h.turn
        fun lay(w: String, r: Int, c: Int, down: Boolean = false, skip: Set<Int> = emptySet()) = w.indices.filter { it !in skip }.map { tv.onnow.scrabble.Lay(if (down) r + it else r, if (down) c else c + it, w[it], false) }
        h.racks[t] = ArrayList("QUIZAEO".toList()); assertEquals("Wait for your turn", h.play(1 - t, lay("QUIZ", 7, 7), now))
        assertTrue(h.play(t, lay("QUIZ", 5, 5), now).contains("centre")); assertTrue(h.play(t, lay("QZUI", 7, 4), now).contains("not in the word list")); assertEquals("You do not have those tiles", h.play(t, lay("QUIT", 7, 4), now))
        assertEquals("", h.play(t, lay("QUIZ", 7, 4), now)); assertEquals((10 + 1 + 1 + 10) * 2, h.pts[t]); assertEquals(7, h.racks[t].size); assertEquals(1 - t, h.turn)
        h.racks[1 - t] = ArrayList("ONESXYT".toList()); assertTrue(h.play(1 - t, lay("ONE", 0, 0), now).contains("join")); assertTrue(h.play(1 - t, listOf(tv.onnow.scrabble.Lay(6, 7, 'O', false), tv.onnow.scrabble.Lay(8, 7, 'E', false), tv.onnow.scrabble.Lay(9, 8, 'S', false)), now).contains("straight"))
        assertEquals("", h.play(1 - t, lay("ZONES", 7, 7, true, setOf(0)), now)); assertEquals(10 + 1 + 1 + 1 + 2, h.pts[1 - t])
        val g = tv.onnow.scrabble.Hub(0, asset); seat(g, 1); g.bots = 1; g.startGame(); val all = g.moves(g.turn, 3000); assertTrue(all.isNotEmpty()); assertTrue(all.all { m -> m.lays.any { it.r == 7 && it.c == 7 } })
        assertTrue(autoplay(g, 4000)); assertEquals(3, g.phase); assertTrue(g.pts.max() > 60); for (row in g.board) for (w in String(row).uppercase().split('.')) if (w.length > 1) assertTrue(w, g.isWord(w))
        for (c in 0..14) for (w in (0..14).map { g.board[it][c] }.joinToString("").uppercase().split('.')) if (w.length > 1) assertTrue(w, g.isWord(w))
    }
    @Test fun trumpsRules() {
        val h = tv.onnow.trumps.Hub(0, asset); assertEquals(12, h.packs.size); for (p in h.packs) { assertEquals(p.name, 30, p.names.size); assertEquals(5, p.cats.size); assertEquals(30, p.names.toSet().size) }
        for (p in 0..11) for (i in 0..29) assertNotNull("picture $p/$i", asset("trumps/p${p}_$i.jpg")?.also { it.close() })
        seat(h, 3); h.startGame(); assertEquals(listOf(10, 10, 10), h.hands.map { it.size }); assertFalse(h.pick(1, 0, 0)); val v = h.seats.indices.map { h.pack.vals[h.hands[it][0]][2] }
        assertTrue(h.pick(0, 2, 0)); val top = v.max(); val tie = v.count { it == top } > 1; assertEquals(if (tie) -1 else v.indexOf(top), h.win); assertFalse(h.pick(0, 1, 0)); h.tick(6000)
        assertEquals(0, h.step); if (tie) { assertEquals(3, h.pile.size); assertEquals(0, h.turn) } else { assertEquals(12, h.hands[h.win].size); assertEquals(h.win, h.turn) }; assertEquals(30, h.hands.sumOf { it.size } + h.pile.size)
        repeat(6) { val g = tv.onnow.trumps.Hub(0, asset); seat(g, 1); g.bots = 1 + it % 5; g.opt = it * 2; g.startGame(); assertTrue(autoplay(g, 40000)); assertEquals(3, g.phase) }
    }
    @Test fun backgammonRules() {
        val B = tv.onnow.backgammon.Board; val b = B.start(); assertEquals(167, b.pips(0)); assertEquals(167, b.pips(1)); assertEquals(15, (0..23).sumOf { maxOf(0, b.at(1, it)) })
        assertTrue("an opening 3-1 can make the five point", b.turns(0, listOf(3, 1)).any { q -> q.size == 2 && q.any { it[0] == 7 && it[1] == 3 } && q.any { it[0] == 5 && it[1] == 1 } })
        assertTrue("doubles play four times", b.turns(0, listOf(2, 2, 2, 2)).all { it.size == 4 })
        assertFalse("cannot land on a made point", b.can(0, 23, 5)); assertFalse("cannot bear off with checkers outside home", b.can(0, 5, 6))
        val bar = B.start(); bar.bar[0] = 1; bar.pts[23] = 1; assertTrue("a checker on the bar must come in first", bar.turns(0, listOf(3, 4)).all { it[0][0] == 24 })
        val shut = tv.onnow.backgammon.Board(IntArray(24), intArrayOf(1, 0), IntArray(2)); for (i in 18..23) shut.pts[i] = -2; assertTrue("a closed board leaves no move", shut.turns(0, listOf(3, 4))[0].isEmpty())
        val hit = tv.onnow.backgammon.Board(IntArray(24), IntArray(2), IntArray(2)); hit.pts[10] = 1; hit.pts[6] = -1; assertTrue(hit.play(0, 10, 4)); assertEquals(1, hit.bar[1]); assertEquals(1, hit.pts[6])
        val off = tv.onnow.backgammon.Board(IntArray(24), IntArray(2), IntArray(2)); off.pts[3] = 1; off.pts[1] = 1; assertTrue("a bigger die bears off the highest checker", off.can(0, 3, 6)); assertFalse(off.can(0, 1, 6)); assertTrue(off.can(0, 1, 2))
        val big = tv.onnow.backgammon.Board(IntArray(24), IntArray(2), IntArray(2)); big.pts[10] = 1; big.pts[1] = -2
        assertTrue("when only one die can be played it must be the bigger", big.turns(0, listOf(6, 3)).let { it.size == 1 && it[0].size == 1 && it[0][0][1] == 6 })
        val h = tv.onnow.backgammon.Hub(0, asset); seat(h, 2); h.startGame(); h.turn = 0; assertFalse(h.move(0, 23, 3, 0)); assertTrue(h.roll(0, 0, 3, 1)); assertFalse(h.roll(0, 0)); assertFalse("not a die that was rolled", h.move(0, 23, 5, 0))
        assertTrue(h.move(0, 7, 3, 0)); assertTrue(h.move(0, 5, 1, 0)); assertEquals("the turn passes", 1, h.turn); assertEquals(2, h.b.pts[4])
        repeat(3) { val g = tv.onnow.backgammon.Hub(0, asset); seat(g, 1); g.bots = 1; g.opt = 1; g.startGame(); assertTrue("computers finish a match", autoplay(g)); assertTrue(g.won.max() >= 3); assertEquals(30, g.b.off.sum() + g.b.bar.sum() + g.b.pts.sumOf { Math.abs(it) }) }
    }
    @Test fun solitaireRules() {
        val S = { k: Int, n: Int, u: Int -> tv.onnow.solitaire.Deal(k, n, u, java.util.Random(5)) }
        val k = S(0, 3, 4); assertEquals(24, k.piles[0].size); assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), k.cols.map { k.piles[it].size }); assertTrue(k.cols.all { i -> k.piles[i].last() < 64 && k.piles[i].dropLast(1).all { it >= 64 } })
        assertTrue(k.deal()); assertEquals(3, k.piles[1].size); assertTrue(k.undo()); assertEquals(24, k.piles[0].size); repeat(8) { k.deal() }; assertTrue(k.piles[0].isEmpty()); assertTrue("the waste turns back over", k.deal()); assertEquals(24, k.piles[0].size)
        k.piles[6].clear(); k.piles[6] += 12; k.piles[7].clear(); k.piles[7] += 64 + 5; k.piles[7] += 13 + 11; assertFalse("only a king goes on an empty column", S(0, 1, 4).also { it.piles[6].clear(); it.piles[7].clear(); it.piles[7] += 3 }.can(7, 1, 6))
        assertTrue("red queen on black king", k.move(7, 1, 6)); assertEquals("the card under it turns face up", 5, k.piles[7].last()); assertFalse("same colour", k.can(7, 1, 6))
        k.piles[8].clear(); k.piles[8] += 0; assertTrue("ace goes home", k.move(8, 1, 2)); k.piles[8] += 14; assertFalse("wrong suit", k.can(8, 1, 2)); k.piles[8][0] = 1; assertTrue(k.move(8, 1, 2))
        val f = S(2, 1, 4); assertEquals(52, f.cols.sumOf { f.piles[it].size }); for (i in 8..15) f.piles[i].clear(); f.piles[8] += listOf(12, 13 + 11, 10, 13 + 9); f.piles[9] += 25
        assertTrue("four cards move with four free cells", f.can(8, 4, 10)); for (i in 0..3) f.piles[i] += 30 + i; assertFalse("too many cards for the free cells", f.can(8, 4, 9)); assertFalse(f.can(8, 1, 0)); assertTrue(f.can(8, 2, 11))
        val p = S(1, 1, 1); assertEquals(104, p.piles.sumOf { it.size }); assertEquals(50, p.piles[0].size); assertTrue(p.deal()); assertEquals(40, p.piles[0].size)
        p.piles[1].clear(); p.piles[1] += (12 downTo 1).toList(); p.piles[2].clear(); p.piles[2] += listOf(64 + 3, 0); assertTrue(p.move(2, 1, 1)); assertEquals("a full run is taken off", 1, p.done); assertTrue(p.piles[1].isEmpty()); assertEquals(3, p.piles[2].last())
        val w = S(0, 1, 4); for (q in w.piles) q.clear(); for (s in 0..3) for (r in 0..12) w.piles[6 + s] += s * 13 + (12 - r); assertFalse(w.won)
        val h = tv.onnow.solitaire.Hub(0, asset); seat(h, 1); h.startGame(); for (q in h.d.piles) q.clear(); for (s in 0..3) for (r in 0..12) h.d.piles[6 + s] += (if (r % 2 == 0) s else (s + 1) % 4) * 13 + (12 - r)
        var t = 1000L; repeat(60) { t += 400; h.tick(t) }; assertEquals("a finished Klondike plays itself out", 3, h.phase)
    }
    @Test fun cluedoRules() {
        val M = tv.onnow.cluedo.House; assertEquals(9, M.ROOMS.size); for (r in 0..8) for (d in M.DOORS[r]) { assertEquals("door square ${d % 24},${d / 24} of room $r is corridor", -1, M.CELL[d])
            val q = M.ROOMS[r]; val x = d % 24; val y = d / 24; assertTrue("door touches its room", (x in q[0]..q[2] && (y == q[1] - 1 || y == q[3] + 1)) || (y in q[1]..q[3] && (x == q[0] - 1 || x == q[2] + 1))) }
        for (s in M.START) assertEquals(-1, M.CELL[s]); val all = M.walk(intArrayOf(M.START[0])); assertTrue("every corridor square can be reached", (0 until 600).none { M.CELL[it] == -1 && all[it] == 99 })
        for (r in 0..8) if (M.PASS[r] >= 0) assertEquals(r, M.PASS[M.PASS[r]])
        val h = tv.onnow.cluedo.Hub(0, asset); seat(h, 3); h.startGame(); assertEquals(18, h.hands.sumOf { it.size }); assertTrue(h.secret.none { c -> h.hands.any { c in it } }); assertEquals(0, h.turn)
        assertFalse(h.suggest(0, 1, 6, 0)); assertTrue(h.roll(0, 0, 6, 6)); val far = h.steps(0); assertTrue("the lounge is next to Scarlett's start", far[6] <= 12); assertTrue(h.go(0, 6, 0)); assertEquals(6, h.room[0]); assertEquals(2, h.step)
        h.hands[1].clear(); h.hands[2].clear(); h.hands[2] += 7; assertTrue(h.suggest(0, 1, 7, 0)); assertEquals("the suspect is pulled into the room", 6, h.room[1]); assertEquals(6, h.weapon[1]); assertEquals("the first player holding a card must show", 2, h.sug!![4])
        assertFalse(h.show(1, 7, 0)); assertTrue(h.show(2, 7, 0)); assertTrue(h.seen[0][7]); assertTrue(h.end(0, 0)); assertEquals(1, h.turn); assertTrue("pulled in, so may suggest without moving", h.suggest(1, 0, 8, 0))
        h.step = 4; assertTrue(h.accuse(1, (h.secret[0] + 1) % 6, h.secret[1], h.secret[2] - 12, 0)); assertTrue(h.out[1]); assertEquals(2, h.turn); assertTrue(h.accuse(2, h.secret[0], h.secret[1], h.secret[2] - 12, 0)); assertEquals(3, h.phase); assertEquals(2, h.winner)
        assertTrue(h.pass(0, 0) || true); val p = tv.onnow.cluedo.Hub(0, asset); seat(p, 3); p.startGame(); p.room[0] = 0; assertTrue(p.pass(0, 0)); assertEquals(8, p.room[0])
        repeat(20) { val g = tv.onnow.cluedo.Hub(0, asset); seat(g, 2); g.bots = 1 + it % 4; g.startGame(); assertTrue("computers always solve it", autoplay(g, 40000)); assertTrue(g.winner >= 0); assertFalse(g.out[g.winner]) }
    }
    /** Not a test: -Dport=8300 keeps the six shared-kit games up for a browser on that port and the next four. */
    @Test fun serveGame() {
        val port = System.getProperty("port").orEmpty().toIntOrNull() ?: return
        val hubs = listOf(tv.onnow.connect4.Hub(port, asset), tv.onnow.yahtzee.Hub(port + 1, asset), tv.onnow.draw.Hub(port + 2, asset), tv.onnow.trivia.Hub(port + 3, asset), tv.onnow.draughts.Hub(port + 4, asset), tv.onnow.wheel.Hub(port + 5, asset), tv.onnow.logo.Hub(port + 6, asset), tv.onnow.tapple.Hub(port + 7, asset), tv.onnow.cluedo.Hub(port + 8, asset), tv.onnow.backgammon.Hub(port + 9, asset), tv.onnow.solitaire.Hub(port + 10, asset), tv.onnow.trumps.Hub(port + 11, asset), tv.onnow.scrabble.Hub(port + 12, asset), tv.onnow.scatter.Hub(port + 13, asset), tv.onnow.deal.Hub(port + 14, asset), tv.onnow.hangman.Hub(port + 15, asset), tv.onnow.bingo.Hub(port + 16, asset), tv.onnow.million.Hub(port + 17, asset), tv.onnow.trouble.Hub(port + 18, asset), tv.onnow.dominoes.Hub(port + 19, asset), tv.onnow.cah.Hub(port + 20, asset), tv.onnow.tod.Hub(port + 21, asset), tv.onnow.meme.Hub(port + 22, asset), tv.onnow.never.Hub(port + 23, asset), tv.onnow.five18.Hub(port + 24, asset))
        hubs.forEach { it.logoFile = File("/tmp/gn.png"); it.start(30000, false) }; val end = System.currentTimeMillis() + 280_000
        while (System.currentTimeMillis() < end && !File("/tmp/gamesnight-stop").exists()) Thread.sleep(300)
        hubs.forEach { it.shutdown() }
    }

    @Test fun troubleRules() {
        val h = tv.onnow.trouble.Hub(0, asset); seat(h, 2); h.startGame(); val now = System.currentTimeMillis(); h.turn = 0; h.step = 0
        assertArrayEquals(intArrayOf(0, 2), h.col); assertTrue(h.pop(0, now, 3)); assertEquals(2, h.step)
        h.step = 0; h.turn = 0; assertTrue(h.pop(0, now, 6)); assertEquals(1, h.step); assertTrue(h.move(0, 0, now)); assertEquals(0, h.pegs[0][0]); assertEquals(0, h.turn)
        h.pegs[1][0] = 19; h.pegs[0][0] = 0; h.turn = 0; h.step = 0; h.pop(0, now, 5); assertEquals(-2, h.can(0, 1, 5)); h.move(0, 0, now); assertEquals(5, h.pegs[0][0]); assertEquals(-1, h.pegs[1][0])
        h.pegs[0][0] = 26; h.pegs[0][1] = 29; h.turn = 0; h.step = 0; assertEquals(-2, h.can(0, 0, 3)); assertEquals(-2, h.can(0, 0, 6)); assertEquals(28, h.can(0, 0, 2))
        repeat(4) { val g = tv.onnow.trouble.Hub(0, asset); seat(g, 1 + it % 2); g.bots = 1 + it % 3; g.startGame(); assertTrue(autoplay(g)); assertEquals(3, g.phase); assertTrue(g.pegs[g.winner].all { p -> p >= 28 }) }
    }
    @Test fun dominoesRules() {
        val D = tv.onnow.dominoes.Hub
        val h = tv.onnow.dominoes.Hub(0, asset); seat(h, 2); h.startGame(); val now = System.currentTimeMillis()
        assertEquals(7, h.hands[0].size); assertEquals(14, h.bone.size); assertEquals(28, (h.hands[0] + h.hands[1] + h.bone).toSet().size)
        h.hands[0].clear(); h.hands[0].addAll(listOf(3 * 8 + 6, 6 * 8 + 6, 1 * 8 + 2)); h.hands[1].clear(); h.hands[1].addAll(listOf(2 * 8 + 3, 0 * 8 + 0)); h.turn = 0
        assertTrue(h.play(0, 3 * 8 + 6, true, now)); assertFalse(h.play(1, 0, true, now)); assertFalse(h.pass(1, now)); assertTrue(h.play(1, 2 * 8 + 3, true, now))
        assertArrayEquals(intArrayOf(2, 3), h.chain[0]); assertEquals(1, h.origin); assertTrue(h.play(0, 6 * 8 + 6, true, now)); assertEquals(6, h.chain.last()[1])
        assertTrue(h.draw(1, now)); h.hands[1].clear(); h.hands[1].add(0); h.bone.clear(); assertTrue(h.pass(1, now)); assertTrue(h.play(0, 1 * 8 + 2, true, now)); assertEquals(1, h.step); assertEquals(0, h.pts[0] - 0)
        val lay = D.layout((0..20).map { intArrayOf(it % 7, (it + 1) % 7) }, 10); assertEquals(21, lay.size); assertTrue(lay.all { kotlin.math.abs(it.x) < 1.6f && kotlin.math.abs(it.z) < 1.5f })
        for (i in lay.indices) for (j in 0 until i) assertTrue("$i $j", kotlin.math.abs(lay[i].x - lay[j].x) > 0.1f || kotlin.math.abs(lay[i].z - lay[j].z) > 0.1f)
        repeat(6) { val g = tv.onnow.dominoes.Hub(0, asset); seat(g, 1 + it % 3); g.bots = 1; g.opt = it % 3; g.startGame(); assertTrue(autoplay(g)); assertEquals(3, g.phase) }
    }
    @Test fun bingoRules() {
        val B = tv.onnow.bingo.Hub
        val c = B.card(java.util.Random(3)); assertEquals(0, c[12]); for (i in 0..24) if (i != 12) assertTrue(c[i] in (i % 5) * 15 + 1..(i % 5) * 15 + 15); assertEquals(25, c.toSet().size)
        assertTrue(B.has({ it / 5 == 3 }, 0)); assertTrue(B.has({ it % 6 == 0 }, 0)); assertFalse(B.has({ it < 4 }, 0)); assertTrue(B.has({ it % 4 == 0 }, 1)); assertFalse(B.has({ it != 7 }, 2))
        val h = tv.onnow.bingo.Hub(0, asset); seat(h, 2); h.opt = 1; h.startGame(); val now = System.currentTimeMillis()
        assertFalse(h.tap(0, 0)); assertTrue(h.shout(0, now)); assertEquals(0, h.wins[0]); assertEquals(0, h.step)
        for (i in 0..4) { h.called += h.cards[0][i]; if (i != 2) assertTrue(h.tap(0, i)) }; assertTrue(h.shout(0, now)); assertEquals(0, h.wins[0]); h.tap(0, 2); assertTrue(h.shout(0, now)); assertEquals(1, h.wins[0]); assertEquals(1, h.step)
        repeat(3) { val g = tv.onnow.bingo.Hub(0, asset); seat(g, 2); g.bots = 2; g.opt = it; g.startGame(); assertTrue(autoplay(g)); assertEquals(3, g.phase); assertEquals(g.plan.size, g.wins.sum()) }
    }
    @Test fun adultRules() {
        fun J(k: String, v: Int) = org.json.JSONObject().put(k, v)
        val now = System.currentTimeMillis()
        for (f in listOf("cah_black", "cah_white", "meme", "truth", "dare", "never", "five")) { val lines = File(root, "adult/$f.txt").readLines().filter { it.isNotBlank() }
            assertTrue(f, lines.all { it.length > 4 && it[1] == '|' && it[0] in '0'..'2' }); for (l in 0..2) assertTrue("$f level $l", lines.count { it[0] == '0' + l } >= 12); assertEquals(f, lines.size, lines.toSet().size) }
        val mild = File(root, "adult/cah_white.txt").readLines().filter { it.startsWith("0|") }.map { it.substring(2).trim() }.toSet()
        val h = tv.onnow.cah.Hub(0, asset); seat(h, 2); h.startGame(); assertEquals("three are needed", 0, h.phase)
        seat(h, 4); h.opt = 0; h.startGame(); assertEquals(2, h.phase); assertTrue(h.hands.all { it.size == 6 }); assertTrue("Mild deals only mild cards", h.hands.flatMap { it }.all { it in mild }); assertTrue(h.prompt.contains("____"))
        val j = h.judge; val others = (0..3).filter { it != j }; val card = h.hands[others[0]][2]; assertFalse("the judge does not play", h.act(h.seats[j], j, "play", J("i", 0), now))
        for (s in others) assertTrue(h.act(h.seats[s], s, "play", J("i", 2), now)); assertEquals(1, h.step); assertFalse(h.act(h.seats[others[0]], others[0], "play", J("i", 0), now))
        assertFalse("only the judge picks", h.act(h.seats[others[0]], others[0], "pick", J("i", 0), now)); assertTrue(h.act(h.seats[j], j, "pick", J("i", h.order.indexOf(others[0])), now))
        assertEquals(1, h.pts[others[0]]); assertEquals(card, h.played[others[0]]); h.tick(now + 8000); assertEquals(0, h.step); assertEquals((j + 1) % 4, h.judge); assertEquals(1, h.roundNo); assertTrue(h.hands.all { it.size == 6 })
        val x = tv.onnow.cah.Hub(0, asset); seat(x, 3); x.opt = 2; x.startGame(); assertTrue("Extreme deals no mild cards", x.hands.flatMap { it }.none { it in mild })
        val m = tv.onnow.meme.Hub(0, asset); seat(m, 3); m.startGame(); assertTrue(m.pic in 0..16); assertEquals("meme/m3.jpg", m.file("/m3.jpg")); assertNull(m.file("/../kit/kit.js")); for (i in 0..16) assertTrue(File(root, "meme/m$i.jpg").isFile)
        val t = tv.onnow.tod.Hub(0, asset); seat(t, 2); t.startGame(); assertEquals(0, t.turn); assertFalse(t.act(t.seats[1], 1, "choose", J("k", 1), now)); assertTrue(t.act(t.seats[0], 0, "choose", J("k", 1), now)); assertEquals(1, t.kind); assertTrue(t.card.length > 10)
        assertFalse("only the host may skip someone else", t.act(t.seats[1], 1, "skip", J("k", 0), now)); assertTrue(t.act(t.seats[0], 0, "done", J("k", 0), now)); assertEquals(1, t.pts[0]); t.tick(now + 4000); assertEquals(1, t.turn)
        assertTrue(t.act(t.seats[1], 1, "choose", J("k", 0), now)); assertTrue(t.act(t.seats[1], 1, "skip", J("k", 0), now)); assertEquals(0, t.skips[1]); assertEquals(0, t.pts[1]); t.tick(now + 4000); assertEquals(0, t.turn); assertEquals(1, t.roundNo)
        t.act(t.seats[0], 0, "choose", J("k", 0), now); t.act(t.seats[0], 0, "done", J("k", 0), now); t.tick(now + 4000); t.act(t.seats[1], 1, "choose", J("k", 0), now); assertFalse("one skip each", t.act(t.seats[1], 1, "skip", J("k", 0), now)); assertTrue(t.act(t.seats[0], 0, "skip", J("k", 0), now))
        val n = tv.onnow.never.Hub(0, asset); seat(n, 3); n.startGame(); assertTrue(n.act(n.seats[0], 0, "ans", J("v", 1), now)); assertFalse(n.act(n.seats[0], 0, "ans", J("v", 0), now)); n.act(n.seats[1], 1, "ans", J("v", 0), now); assertEquals(0, n.step)
        n.act(n.seats[2], 2, "ans", J("v", 1), now); assertEquals(1, n.step); assertEquals(listOf(1, 0, 1), n.pts.toList())
        val f = tv.onnow.five18.Hub(0, asset); seat(f, 3); f.startGame(); assertFalse(f.act(f.seats[1], 1, "go", J("v", 0), now)); assertTrue(f.act(f.seats[0], 0, "go", J("v", 0), now)); repeat(3) { assertTrue(f.act(f.seats[0], 0, "tap", J("v", 0), now)) }; assertFalse(f.act(f.seats[0], 0, "tap", J("v", 0), now))
        f.tick(now + 6000); assertEquals(2, f.step); assertFalse("you cannot vote for yourself", f.act(f.seats[0], 0, "vote", J("v", 1), now)); f.act(f.seats[1], 1, "vote", J("v", 1), now); f.act(f.seats[2], 2, "vote", J("v", 0), now); assertEquals(3, f.step); assertTrue("a tie goes to the player", f.pass); assertEquals(1, f.pts[0])
        repeat(3) { o -> for (g in listOf<GameHub>(tv.onnow.cah.Hub(0, asset), tv.onnow.meme.Hub(0, asset), tv.onnow.tod.Hub(0, asset), tv.onnow.never.Hub(0, asset), tv.onnow.five18.Hub(0, asset))) { seat(g, 3 + o); g.opt = o; g.startGame(); assertTrue(autoplay(g, 4000)); assertEquals(3, g.phase); assertTrue(g.winner >= 0) } }
    }
    @Test fun millionRules() {
        val M = tv.onnow.million.Hub
        val h = tv.onnow.million.Hub(0, asset); assertEquals(75, h.bank.size); for (l in 0..2) assertEquals(25, h.bank.count { it.level == l }); assertEquals(1000, M.safe(7)); assertEquals(0, M.safe(4)); assertEquals(32000, M.safe(12))
        seat(h, 2); h.startGame(); val now = System.currentTimeMillis(); assertEquals(-1, h.hot); assertFalse(h.life(0, 3, now))
        assertTrue(h.life(0, 1, now)); assertEquals(2, h.hide[0]!!.size); assertFalse(h.right in h.hide[0]!!); assertFalse(h.lock(0, h.hide[0]!![0], now)); assertFalse(h.life(0, 1, now))
        assertTrue(h.life(0, 0, now)); assertEquals(100, h.poll[0]!!.sum()); assertTrue(h.life(0, 2, now)); assertTrue(h.friend[0]!!.isNotEmpty())
        assertTrue(h.lock(0, h.right, now)); assertEquals(0, h.step); assertTrue(h.lock(1, (h.right + 1) % 4, now)); assertEquals(1, h.step); assertEquals(100, h.prize[0]); assertTrue(h.done[1]); assertFalse(h.done[0])
        val s = tv.onnow.million.Hub(0, asset); seat(s, 2); s.opt = 1; s.startGame(); assertEquals(0, s.hot); assertFalse(s.lock(1, 0, now)); val q0 = s.q; assertTrue(s.life(0, 3, now)); assertNotSame(q0, s.q)
        s.qn = 6; s.prize[0] = 2000; assertTrue(s.lock(0, (s.right + 1) % 4, now)); assertEquals(1000, s.prize[0]); synchronized(s.lock) { s.tick(now + 9000) }; assertEquals(1, s.hot); assertEquals(0, s.qn)
        repeat(4) { val g = tv.onnow.million.Hub(0, asset); seat(g, 1 + it % 2); g.bots = it % 3; g.opt = it % 2; g.startGame(); assertTrue(autoplay(g)); assertEquals(3, g.phase) }
    }
}
