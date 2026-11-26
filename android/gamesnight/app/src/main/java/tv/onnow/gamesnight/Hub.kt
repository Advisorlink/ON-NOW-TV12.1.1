package tv.onnow.gamesnight

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream

class Guest(var name: String) { var on = true }
class Snap(val names: List<String>, val game: String)

/** The room: phones scan once here, and are sent on to whichever game is running and back again. */
class Hub(port: Int, private val asset: (String) -> InputStream?) : NanoWSD(port) {
    private val lock = Any()
    private val conns = HashMap<String, Conn>()
    private val known = LinkedHashMap<String, Guest>()
    private var gamePort = 0; private var gameName = ""
    @Volatile var snap = Snap(emptyList(), "")
    @Volatile var onChange: () -> Unit = {}

    fun shutdown() { runCatching { stop() } }
    /** port 0 means no game is running and phones stay in the room. */
    fun setGame(port: Int, name: String) = synchronized(lock) { gamePort = port; gameName = if (port > 0) name else ""; publish() }

    private fun handle(c: Conn, text: String) = synchronized(lock) {
        val m = runCatching { JSONObject(text) }.getOrNull() ?: return@synchronized
        when (m.optString("t")) {
            "ping" -> c.push("{\"t\":\"pong\"}")
            "join" -> {
                val id = m.optString("id").take(40); if (id.length < 6) return@synchronized
                val name = m.optString("name").trim().replace(Regex("[\\p{Cntrl}<>]"), "").take(12).ifBlank { "Player" }
                val g = known[id] ?: Guest(name).also { if (known.size < 40) known[id] = it else return@synchronized }
                g.name = name; g.on = true
                conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
                conns[id] = c; c.pid = id; publish()
            }
        }
    }
    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }
    private fun publish() {
        val names = known.values.filter { it.on }.map { it.name }
        snap = Snap(names, gameName)
        val list = JSONArray(names)
        for ((id, c) in conns) c.push(JSONObject().put("t", "state").put("players", list).put("game", gamePort).put("gameName", gameName).put("name", known[id]?.name.orEmpty()).toString())
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)
    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        if (uri == "/ping") return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", "ok").also { it.addHeader("Access-Control-Allow-Origin", "*"); it.addHeader("Cache-Control", "no-store") }
        val stream = (if (uri == "/" || uri == "/index.html") asset("web/index.html") else null) ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")
        return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "text/html; charset=utf-8", stream).also { it.addHeader("Cache-Control", "no-store") }
    }

    inner class Conn(h: NanoHTTPD.IHTTPSession) : NanoWSD.WebSocket(h) {
        @Volatile var pid: String? = null
        fun push(s: String) { try { send(s) } catch (_: Exception) {} }
        override fun onOpen() {}
        override fun onClose(code: NanoWSD.WebSocketFrame.CloseCode?, reason: String?, initiatedByRemote: Boolean) { left(this) }
        override fun onMessage(message: NanoWSD.WebSocketFrame) { runCatching { handle(this, message.textPayload.orEmpty()) } }
        override fun onPong(pong: NanoWSD.WebSocketFrame) {}
        override fun onException(exception: IOException) { left(this) }
    }
}
