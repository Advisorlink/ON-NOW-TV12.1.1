package tv.vesper.app.movies

import org.json.JSONObject
import tv.vesper.app.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

/** Sends how long each film or episode took to start, and how it played, so slow starts seen on a TV can be traced. No addresses or login details. */
object Diag {
    private val hosts = listOf("https://rebrand-app-5.preview.emergentagent.com", BASE)
    fun install() { tv.vesper.app.StartTrace.post = ::send }
    private var trailers = 0
    /** Where a trailer got to (found, playing, or which step failed). No addresses. */
    fun trailer(m: Map<String, Any>) { if (trailers++ < 150) send(m + ("kind" to "trailer")) }
    fun send(m: Map<String, Any>) {
        Thread {
            val body = JSONObject(m).put("app", "movies").put("version", BuildConfig.VERSION_NAME + "-" + BuildConfig.VERSION_CODE)
                .put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " / Android " + android.os.Build.VERSION.RELEASE).toString().toByteArray()
            for (host in hosts) {
                val ok = runCatching {
                    val c = (URL("$host/api/reborn/diag").openConnection() as HttpURLConnection).apply { requestMethod = "POST"; doOutput = true; connectTimeout = 8_000; readTimeout = 15_000; setRequestProperty("Content-Type", "application/json") }
                    try { c.outputStream.use { it.write(body) }; c.responseCode in 200..299 } finally { c.disconnect() }
                }.getOrDefault(false)
                if (ok) break
            }
        }.start()
    }
}
