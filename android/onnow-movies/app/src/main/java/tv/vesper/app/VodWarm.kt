package tv.vesper.app

import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Gets the connections a movie or episode needs open before the player asks for them: each new one costs seconds on a far-away server. */
object VodWarm {
    const val UA = "Vesper-ExoPlayer/2.7.43"
    private const val TTL_MS = 4 * 60_000L
    private const val SPARE = false

    /** The one client (and connection pool) every direct movie/episode request goes through. */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true).followRedirects(true).followSslRedirects(true)
            .connectionPool(ConnectionPool(6, 50, TimeUnit.SECONDS)).protocols(listOf(Protocol.HTTP_1_1)).build()
    }
    private val probe by lazy { client.newBuilder().followRedirects(false).followSslRedirects(false).build() }
    private class Hit(val relay: String, val at: Long)
    private val relays = ConcurrentHashMap<String, Hit>()
    private val sparing = AtomicBoolean(false)

    /** Where [source] was last redirected to, while that answer is still fresh. */
    fun relayFor(source: String): String? = relays[source]?.takeIf { System.currentTimeMillis() - it.at < TTL_MS }?.relay
    fun forget(source: String) { relays.remove(source) }

    /** Ask the provider where the file really lives. No Range header: for episodes the provider bakes the asked range into the link it returns. */
    fun resolve(source: String): String? = runCatching {
        probe.newCall(Request.Builder().url(source).header("User-Agent", UA).build()).execute().use { r ->
            val to = if (r.code in 301..308) r.header("Location") else null
            if (to.isNullOrBlank()) null else java.net.URI(source).resolve(to).toString().also { relays[source] = Hit(it, System.currentTimeMillis()) }
        }
    }.getOrNull()

    /** Fetch one byte and hand the connection back to the pool, open and ready. */
    private fun ping(url: String) = runCatching {
        client.newCall(Request.Builder().url(url).header("User-Agent", UA).header("Range", "bytes=0-0").build()).execute().use { it.body?.bytes() }
    }

    /** Called the moment Play is pressed: find the file and open [n] connections to it while the player is still starting. */
    fun warm(source: String, n: Int = 2) {
        if (!source.startsWith("http") || !ExoPlayerActivity.isXtreamVodUrl(source)) return
        // Box reports (Dec 2026): starts were held up waiting for new connections to answer; the player now makes the only ones, as TiviMate does.
        thread(name = "vod-warm") { relayFor(source) ?: resolve(source) }
    }

    /** Find where the file is served from, ahead of time, without opening any connection to it. */
    fun locate(source: String) {
        if (!source.startsWith("http") || !ExoPlayerActivity.isXtreamVodUrl(source) || relayFor(source) != null) return
        thread(name = "vod-locate") { resolve(source) }
    }

    /** One more spare connection, ready for the player's next jump within the file. */
    fun spare(relay: String) {
        if (!SPARE) return
        if (!sparing.compareAndSet(false, true)) return
        thread(name = "vod-warm") { try { ping(relay) } finally { sparing.set(false) } }
    }
}
