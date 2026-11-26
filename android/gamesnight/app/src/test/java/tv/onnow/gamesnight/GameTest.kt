package tv.onnow.gamesnight

import org.junit.Test
import java.io.File

class GameTest {
    /** Not a test: -Dserve=8127 keeps the real room up so the phone page can be driven from a browser.
     *  Writing a port number into /tmp/gn-game pretends a game was opened; deleting the file closes it. */
    @Test fun serve() {
        val port = System.getProperty("serve").orEmpty().toIntOrNull() ?: return
        val root = File("src/main/assets")
        val hub = Hub(port) { p -> File(root, p).takeIf { it.isFile }?.inputStream() }
        hub.start(30000, false)
        val end = System.currentTimeMillis() + 280_000; var last = 0
        while (System.currentTimeMillis() < end && !File("/tmp/gamesnight-stop").exists()) {
            val g = File("/tmp/gn-game").takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0
            if (g != last) { last = g; hub.setGame(g, "Guess Who?") }
            Thread.sleep(200)
        }
        hub.shutdown()
    }
}
