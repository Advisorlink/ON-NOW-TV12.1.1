package tv.vesper.app

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Hands trailer files to the page from 127.0.0.1, fetching the real file in small ranged pieces so the video host keeps full speed. */
object TrailerRelay {
    var piece = 2L * 1024 * 1024
    private val http = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val urls = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 64
    }
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "trailer-relay").apply { isDaemon = true } }
    private var port = 0

    @Synchronized private fun start(): Int {
        if (port != 0) return port
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        port = server.localPort
        pool.execute { while (true) { val c = try { server.accept() } catch (_: Throwable) { break }; pool.execute { serve(c) } } }
        return port
    }

    private fun query(url: String, name: String) = Regex("[?&]$name=([^&]+)").find(url)?.groupValues?.get(1)
    private fun size(url: String) = query(url, "clen")?.toLongOrNull() ?: -1L

    /** Local address for [url]; the address itself when its size is unknown or the relay cannot start. */
    fun wrap(url: String?): String {
        if (url.isNullOrBlank()) return ""
        if (size(url) <= 0) return url
        return try {
            val p = start(); val id = UUID.randomUUID().toString().replace("-", "")
            synchronized(urls) { urls[id] = url }
            "http://127.0.0.1:$p/t/$id"
        } catch (_: Throwable) { url }
    }

    private fun head(out: BufferedOutputStream, status: String, lines: List<String> = emptyList()) {
        out.write(("HTTP/1.1 $status\r\n" + (lines + listOf("Access-Control-Allow-Origin: *", "Connection: close")).joinToString("\r\n") + "\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
        out.flush()
    }

    private fun fetch(url: String, from: Long, to: Long, agent: String) = http.newCall(
        Request.Builder().url(url).header("Range", "bytes=$from-$to").header("User-Agent", agent).build()
    ).execute()

    private fun serve(c: Socket) {
        try {
            c.use {
                c.soTimeout = 20000
                val inp = BufferedReader(InputStreamReader(c.getInputStream(), Charsets.ISO_8859_1))
                val out = BufferedOutputStream(c.getOutputStream(), 64 * 1024)
                val first = inp.readLine()?.split(' ') ?: return
                var range: String? = null; var agent = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                while (true) {
                    val h = inp.readLine() ?: return
                    if (h.isEmpty()) break
                    if (h.startsWith("range:", true)) range = h.substring(6).trim()
                    if (h.startsWith("user-agent:", true)) agent = h.substring(11).trim()
                }
                val id = first.getOrNull(1)?.substringBefore('?')?.substringAfterLast('/')
                val url = synchronized(urls) { urls[id] }
                if (url == null || first[0] != "GET" && first[0] != "HEAD") { head(out, "404 Not Found", listOf("Content-Length: 0")); return }
                val total = size(url)
                val m = Regex("bytes=(\\d*)-(\\d*)").find(range ?: "")
                val a = m?.groupValues?.get(1)?.toLongOrNull(); val b = m?.groupValues?.get(2)?.toLongOrNull()
                val from = a ?: if (b != null) (total - b).coerceAtLeast(0) else 0L
                val to = (if (a != null && b != null) b else total - 1).coerceAtMost(total - 1)
                if (from > to) { head(out, "416 Range Not Satisfiable", listOf("Content-Range: bytes */$total", "Content-Length: 0")); return }
                val type = query(url, "mime")?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() } ?: "video/mp4"
                val lines = listOf("Content-Type: $type", "Accept-Ranges: bytes", "Content-Length: ${to - from + 1}") +
                    if (m != null) listOf("Content-Range: bytes $from-$to/$total") else emptyList()
                if (first[0] == "HEAD") { head(out, if (m != null) "206 Partial Content" else "200 OK", lines); return }
                var pos = from; var started = false; val buf = ByteArray(64 * 1024)
                while (pos <= to) {
                    val end = minOf(pos + piece - 1, to)
                    fetch(url, pos, end, agent).use { r ->
                        if (!r.isSuccessful) { if (!started) head(out, "502 Bad Gateway", listOf("Content-Length: 0")); return }
                        if (!started) { head(out, if (m != null) "206 Partial Content" else "200 OK", lines); started = true }
                        val body = r.body?.byteStream() ?: return
                        var want = end - pos + 1
                        while (want > 0) {
                            val n = body.read(buf, 0, minOf(buf.size.toLong(), want).toInt())
                            if (n < 0) return
                            out.write(buf, 0, n); want -= n
                        }
                        out.flush()
                    }
                    pos = end + 1
                }
            }
        } catch (_: Throwable) {
        }
    }
}
