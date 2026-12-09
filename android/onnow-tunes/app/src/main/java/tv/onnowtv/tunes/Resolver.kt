package tv.onnowtv.tunes

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Finds the original recording of a song on YouTube Music and returns a direct audio address. Runs on the device. */
object Resolver {
    class Found(val url: String?, val videoUrl: String?, val hls: String?, val title: String, val uploader: String, val page: String, val how: String, val at: Long)

    private val cache = ConcurrentHashMap<String, Found>()
    private const val TTL = 3L * 60 * 60 * 1000
    @Volatile private var ready = false
    @Volatile var lastHow = ""

    private val KARAOKE_CHANNELS = listOf("sing king", "karafun", "stingray karaoke", "zoom karaoke", "karaoke version", "party tyme", "kfn karaoke", "the karaoke channel", "musisi karaoke", "atomic karaoke", "singa")

    private class Dl(val client: OkHttpClient) : Downloader() {
        override fun execute(request: Request): Response {
            val b = okhttp3.Request.Builder().method(request.httpMethod(), request.dataToSend()?.toRequestBody(null)).url(request.url())
            request.headers().forEach { (n, vs) -> vs.forEach { b.addHeader(n, it) } }
            if (request.headers()["User-Agent"].isNullOrEmpty()) b.header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0")
            val r = client.newCall(b.build()).execute()
            val body = r.body?.string() ?: ""
            if (r.code == 429) throw ReCaptchaException("busy", request.url())
            return Response(r.code, r.message, r.headers.toMultimap(), body, r.request.url.toString())
        }
    }

    @Synchronized internal fun init() {
        if (ready) return
        val c = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
        NewPipe.init(Dl(c), Localization("en", "US"), ContentCountry("US"))
        ready = true
    }

    internal fun search(q: String, filter: String?): List<Match.Cand> {
        val yt = ServiceList.YouTube
        val ex = if (filter == null) yt.getSearchExtractor(q) else yt.getSearchExtractor(q, listOf(filter), "")
        ex.fetchPage()
        return ex.initialPage.items.orEmpty().filterIsInstance<StreamInfoItem>().take(12)
            .map { Match.Cand(it.name ?: "", it.uploaderName ?: "", it.duration, it.url, it.isUploaderVerified) }
    }

    /** Candidate pages for a song, best first: the artist's own channel, then identical-length uploads of the same recording. */
    fun candidates(artist: String, title: String, seconds: Int): List<Pair<Match.Cand, String>> {
        init()
        val q = "$artist ${Match.core(title).ifEmpty { title }}"
        var r = Match.ranked(artist, title, seconds, search(q, "videos"))
        if (r.isEmpty() || r.first().second < 100) r = (r + runCatching { Match.ranked(artist, title, seconds, search("$q official audio", "videos")) }.getOrDefault(emptyList())).sortedByDescending { it.second }
        return r.distinctBy { it.first.url }.take(3).map { it.first to (if (it.second >= 100) "official" else "same recording") }
    }

    private fun karaokeCandidates(artist: String, title: String): List<Match.Cand> {
        init()
        val all = search("$artist ${Match.core(title).ifEmpty { title }} karaoke", null)
        val t = Match.core(title)
        val ok = all.filter { c -> val n = Match.norm(c.title); t.split(' ').all { n.contains(it) } && (n.contains("karaoke") || n.contains("instrumental")) }
        return ok.sortedByDescending { c -> if (KARAOKE_CHANNELS.any { Match.norm(c.uploader).contains(it) }) 1 else 0 }
    }

    private fun streams(page: String, video: Boolean): Triple<String?, String?, String?>? {
        val info = StreamInfo.getInfo(ServiceList.YouTube, page)
        val http = { s: String? -> s != null && s.startsWith("http") }
        val audio = info.audioStreams.orEmpty().filter { http(it.content) && it.isUrl }
        val m4a = audio.filter { (it.format?.name ?: "").uppercase().contains("M4A") }
        val a = (m4a.ifEmpty { audio }).maxByOrNull { it.averageBitrate }?.content
        var v: String? = null
        if (video) {
            val vs = info.videoOnlyStreams.orEmpty().filter { http(it.content) && it.isUrl && (it.format?.name ?: "").uppercase().contains("MPEG") }
            val h = { r: String? -> r?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0 }
            v = (vs.filter { h(it.resolution) in 360..720 }.maxByOrNull { h(it.resolution) } ?: vs.minByOrNull { h(it.resolution) })?.content
        }
        val hls = info.hlsUrl?.takeIf { http(it) }
        if (a == null && hls == null) return null
        return Triple(a, v, hls)
    }

    /** Blocking. Throws IOException when no original recording can be found or played. */
    fun resolve(artist: String, title: String, seconds: Int, karaoke: Boolean = false): Found {
        val key = "${Match.norm(artist)}|${Match.norm(title)}|$karaoke"
        cache[key]?.let { if (System.currentTimeMillis() - it.at < TTL) return it }
        val list: List<Pair<Match.Cand, String>> = try {
            if (karaoke) karaokeCandidates(artist, title).take(4).map { it to "karaoke" } else candidates(artist, title, seconds)
        } catch (e: Exception) { throw IOException("Search failed: ${e.message}") }
        if (list.isEmpty()) throw IOException(if (karaoke) "No karaoke version found" else "Original recording not found")
        var last: Exception? = null
        for ((c, how) in list) {
            try {
                val s = streams(c.url, karaoke) ?: continue
                val f = Found(s.first, s.second, s.third, c.title, c.uploader, c.url, how, System.currentTimeMillis())
                cache[key] = f; lastHow = how
                return f
            } catch (e: Exception) { last = e }
        }
        throw IOException("Could not open the stream: ${last?.message ?: "no audio"}")
    }

    fun forget(artist: String, title: String) { cache.keys.filter { it.startsWith("${Match.norm(artist)}|${Match.norm(title)}|") }.forEach { cache.remove(it) } }
}
