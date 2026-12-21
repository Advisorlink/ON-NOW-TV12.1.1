package tv.onnow

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import tv.onnow.retro.RetroHub
import java.io.File
import java.net.Socket

/** A phone joined to the box is told which console's controller to wear as the TV moves between lists and games. */
class RetroPadTest {
    @Test fun phoneFollowsTheConsole() {
        val dir = File(System.getProperty("java.io.tmpdir"), "retro-pad-test").apply { deleteRecursively(); mkdirs() }
        val h = RetroHub(8497, { null }, dir); h.start(30000, true)
        // A bare web-socket phone: one upgrade request, masked text frames out, short text frames in.
        val k = Socket("127.0.0.1", 8497); k.soTimeout = 5000; val o = k.getOutputStream(); val i = k.getInputStream()
        o.write("GET /ws HTTP/1.1\r\nHost: 127.0.0.1\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\n\r\n".toByteArray()); o.flush()
        var tail = 0; while (tail != 0x0d0a0d0a) { val c = i.read(); check(c >= 0) { "no upgrade" }; tail = (tail shl 8) or c }
        fun say(t: String) { val d = t.toByteArray(); check(d.size < 126); o.write(byteArrayOf(0x81.toByte(), (0x80 or d.size).toByte(), 0, 0, 0, 0)); o.write(d); o.flush() }
        fun next(): JSONObject { while (true) { val op = i.read() and 15; var n = i.read() and 127; if (n == 126) n = (i.read() shl 8) or i.read()
            val d = ByteArray(n); var at = 0; while (at < n) at += i.read(d, at, n - at); if (op == 1) return JSONObject(String(d)) } }
        try {
            say("{\"t\":\"join\",\"id\":\"phone-123456\",\"name\":\"A\"}")
            next().let { assertEquals(0, it.getInt("p")); assertEquals("", it.getString("sys")) }
            h.look("gba"); assertEquals("gba", next().getString("sys"))
            h.now("gba", "Some Game"); next().let { assertEquals("gba", it.getString("sys")); assertEquals("Some Game", it.getString("game")) }
            h.now("", ""); next().let { assertEquals("gba", it.getString("sys")); assertEquals("", it.getString("game")) }
            h.look(""); assertEquals("", next().getString("sys"))
            h.look("md"); assertEquals("md", next().getString("sys"))
        } finally { k.close(); h.shutdown() }
    }
}
