package tv.onnow.gamesnight

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import tv.onnow.kit.Faces

class Guest(var name: String) { var on = true; var av = 0; var ver = 0 }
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
                // A changed name takes its photo along.
                if (g.name != name) { Faces.get(g.name)?.jpg?.let { Faces.photo(name, it) }; g.ver++ }
                g.name = name; g.on = true
                if (m.has("av")) { g.av = m.optInt("av", 0).coerceIn(0, 24); g.ver++ } else if (Faces.get(name) == null) g.av = (known.size - 1) % 8
                Faces.avatar(name, g.av)
                conns[id]?.takeIf { it !== c }?.let { old -> old.pid = null; runCatching { old.close(NanoWSD.WebSocketFrame.CloseCode.NormalClosure, "moved", false) } }
                conns[id] = c; c.pid = id; publish()
            }
            "photo" -> { val g = known[c.pid ?: return@synchronized] ?: return@synchronized; val d = m.optString("data")
                val ok = if (d.isEmpty()) Faces.photo(g.name, null) else d.length <= 400000 && Faces.base64(d)?.let { Faces.photo(g.name, it) } == true
                c.push("{\"t\":\"photo\",\"ok\":$ok}"); if (ok) { g.ver++; publish() } }
        }
    }
    private fun left(c: Conn) = synchronized(lock) {
        val id = c.pid ?: return@synchronized
        if (conns[id] === c) { conns.remove(id); known[id]?.on = false; publish() }
    }
    private fun publish() {
        val names = known.values.filter { it.on }.map { it.name }
        snap = Snap(names, gameName)
        val list = JSONArray(known.values.filter { it.on }.map { JSONObject().put("name", it.name).put("v", it.ver) })
        for ((id, c) in conns) c.push(JSONObject().put("t", "state").put("players", list).put("game", gamePort).put("gameName", gameName).put("name", known[id]?.name.orEmpty()).put("av", known[id]?.av ?: 0).put("photo", Faces.get(known[id]?.name)?.photo != null).toString())
        onChange()
    }

    override fun openWebSocket(handshake: NanoHTTPD.IHTTPSession): NanoWSD.WebSocket = Conn(handshake)
    override fun serveHttp(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val uri = session.uri.orEmpty()
        if (uri == "/ping") return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "text/plain", "ok").also { it.addHeader("Access-Control-Allow-Origin", "*"); it.addHeader("Cache-Control", "no-store") }
        if (uri == "/face") { val w = Faces.get(session.parameters["n"]?.firstOrNull())
            val jpg = w?.jpg ?: asset("kit/av${(w?.av ?: return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.NOT_FOUND, "text/plain", "Not found")) % 25}.jpg")?.use { it.readBytes() } ?: ByteArray(0)
            return NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "image/jpeg", java.io.ByteArrayInputStream(jpg), jpg.size.toLong()).also { it.addHeader("Cache-Control", "no-store"); it.addHeader("Access-Control-Allow-Origin", "*") } }
        Regex("/av([0-9]{1,2})\\.jpg").matchEntire(uri)?.let { m -> asset("kit/av${m.groupValues[1]}.jpg")?.let { return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "image/jpeg", it).also { r -> r.addHeader("Cache-Control", "max-age=86400") } } }
        if (uri == "/rules.js") asset("kit/rules.js")?.let { return NanoHTTPD.newChunkedResponse(NanoHTTPD.Response.Status.OK, "application/javascript; charset=utf-8", it).also { r -> r.addHeader("Cache-Control", "no-store") } }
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
