package tv.onnow

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assume
import org.junit.Test
import tv.onnow.retro.RetroHub
import java.io.File

/** Fetches real games from the library as a box does: highlighted (pre-fetch) and OK pressed at the same moment. Runs only with LIBLIVE=1. */
class RetroFetchTest {
    @Test fun okWhileHighlightedGetsTheWholeGame() {
        Assume.assumeTrue(System.getenv("LIBLIVE") == "1")
        val dir = File(System.getProperty("java.io.tmpdir"), "retro-fetch-test").apply { deleteRecursively(); mkdirs() }
        val h = RetroHub(8496, { null }, dir); h.start(30000, true)
        h.library = listOf("https://onnowhub.com/launcher/api/launcher/retro/games")
        try {
            var a = JSONArray(h.gamesJson()); for (i in 0 until 10) { if (a.length() > 0) break; Thread.sleep(2000); a = JSONArray(h.gamesJson()) }
            val all = (0 until a.length()).map { a.getJSONObject(it) }
            println("FETCHTEST library ${all.size} games")
            for (sys in listOf("gba", "snes", "md", "n64", "sms", "atari")) {
                val g = all.filter { it.optString("sys") == sys }.maxByOrNull { it.optLong("size") } ?: continue
                val t = System.currentTimeMillis(); var pc = -1; h.onFetch = { _, p -> pc = p }
                val warm = Thread { h.warm(g.getString("id")) }; warm.start(); Thread.sleep(150)
                val f = h.romFile(g.getString("file")); warm.join()
                println("FETCHTEST $sys ${g.getString("title")} listed=${g.optLong("size")} got=${f?.length()} last%=$pc ${System.currentTimeMillis() - t}ms head=${f?.inputStream()?.use { s -> ByteArray(4).also { s.read(it) }.joinToString("") { "%02x".format(it) } }}")
                assertNotNull("$sys did not download", f); assertEquals("$sys size", g.optLong("size"), f!!.length())
                assertEquals(f.length(), h.romFile(g.getString("file"))!!.length())
            }
        } finally { h.shutdown() }
    }
}
