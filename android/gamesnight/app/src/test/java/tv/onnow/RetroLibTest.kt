package tv.onnow

import org.json.JSONArray
import org.junit.Assume
import org.junit.Test
import tv.onnow.retro.RetroHub
import java.io.File

/** Asks the real library servers, as a box does. Runs only with LIBLIVE=1 (it needs the internet). */
class RetroLibTest {
    @Test fun everyServersGamesShow() {
        Assume.assumeTrue(System.getenv("LIBLIVE") == "1")
        val dir = File(System.getProperty("java.io.tmpdir"), "retro-lib-test").apply { deleteRecursively(); mkdirs() }
        val h = RetroHub(8499, { null }, dir); h.start(30000, true)
        h.library = listOf("https://onnowhub.com/launcher/api/launcher/retro/games", "https://rebrand-app-5.preview.emergentagent.com/api/launcher-admin/api/launcher/retro/games")
        fun ask(): Map<String, Int> { val a = JSONArray(java.net.URL("http://127.0.0.1:8499/games.json").readText()); return (0 until a.length()).groupingBy { a.getJSONObject(it).optString("sys") }.eachCount() }
        val t = System.currentTimeMillis(); val first = ask(); println("LIBTEST first ${System.currentTimeMillis() - t}ms $first")
        Thread.sleep(12000); val second = ask(); println("LIBTEST second $second")
        Thread.sleep(12000); val third = ask(); println("LIBTEST third $third"); h.stop()
        org.junit.Assert.assertEquals(1, third["gba"])
    }
}
