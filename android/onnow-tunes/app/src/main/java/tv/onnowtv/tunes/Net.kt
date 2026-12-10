package tv.onnowtv.tunes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object Net {
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    var dir: File? = null
    private val mem = ConcurrentHashMap<String, Pair<Long, String>>()
    const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0 Safari/537.36 OnNowTunes/3"

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** GET with a memory + disk cache. A stale disk copy is used when the network fails, so screens still open offline. */
    suspend fun text(url: String, ttlMin: Int = 60): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        mem[url]?.let { if (now - it.first < ttlMin * 60_000L) return@withContext it.second }
        val f = dir?.let { File(it, "n" + url.hashCode().toString(16) + url.length) }
        if (f != null && f.exists() && now - f.lastModified() < ttlMin * 60_000L) return@withContext f.readText().also { mem[url] = now to it }
        try {
            http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
                if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                val s = r.body?.string() ?: ""
                if (ttlMin > 0) { mem[url] = now to s; runCatching { f?.writeText(s) } }
                s
            }
        } catch (e: Exception) {
            if (f != null && f.exists()) f.readText() else throw e
        }
    }

    suspend fun json(url: String, ttlMin: Int = 60) = JSONObject(text(url, ttlMin))
    suspend fun array(url: String, ttlMin: Int = 60) = JSONArray(text(url, ttlMin))

    suspend fun post(url: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val rb = (body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url(url).post(rb).header("User-Agent", UA).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            JSONObject(r.body?.string() ?: "{}")
        }
    }
}

fun JSONArray?.objs(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this!!.optJSONObject(it) }

/** The music catalogue (titles, covers, albums, artists, editor playlists). */
object Deezer {
    private const val B = "https://api.deezer.com"
    private val FAKE = Regex("tribute|karaoke|cover band|hits unlimited|made famous|kidz bop|the hit crew|starlite|studio (band|musicians|allstars)|lullab|ameritz|party tyme", RegexOption.IGNORE_CASE)

    private fun cover(o: JSONObject?): String = o?.let { it.optString("cover_xl").ifEmpty { it.optString("cover_big") }.ifEmpty { it.optString("picture_xl") }.ifEmpty { it.optString("picture_big") } } ?: ""

    fun track(t: JSONObject, alb: JSONObject? = null): Track? {
        val a = t.optJSONObject("artist"); val al = t.optJSONObject("album") ?: alb
        val title = t.optString("title"); val artist = a?.optString("name") ?: ""
        if (title.isEmpty() || artist.isEmpty() || FAKE.containsMatchIn(artist)) return null
        return Track(t.optLong("id").toString(), title, artist, al?.optString("title") ?: "", cover(al), t.optInt("duration"), "song", "", a?.optLong("id")?.toString() ?: "", al?.optLong("id")?.toString() ?: "")
    }
    private fun tracks(a: JSONArray?, alb: JSONObject? = null) = a.objs().mapNotNull { track(it, alb) }
    private fun album(o: JSONObject) = Album(o.optLong("id").toString(), o.optString("title"), o.optJSONObject("artist")?.optString("name") ?: "", cover(o), o.optString("release_date").take(4))
    private fun artist(o: JSONObject) = Artist(o.optLong("id").toString(), o.optString("name"), cover(o))

    suspend fun playlist(id: String): Pair<Mix, List<Track>> {
        val o = Net.json("$B/playlist/$id", 360)
        return Mix("pl:$id", o.optString("title"), o.optString("description"), cover(o)) to tracks(o.optJSONObject("tracks")?.optJSONArray("data"))
    }
    /** One or more playlists ("id+id") merged into a single list without repeats. */
    suspend fun playlists(ids: String): List<Track> = ids.split("+").flatMap { playlist(it).second }.distinctBy { Match.core(it.title) + "|" + Match.norm(it.artist) }
    suspend fun newReleases(): List<Album> = Net.json("$B/editorial/0/releases?limit=30", 360).optJSONArray("data").objs().map { album(it) }
    suspend fun topArtists(): List<Artist> = Net.json("$B/chart/0/artists?limit=30", 360).optJSONArray("data").objs().map { artist(it) }
    suspend fun album(id: String): Pair<Album, List<Track>> { val o = Net.json("$B/album/$id", 720); return album(o) to tracks(o.optJSONObject("tracks")?.optJSONArray("data"), o) }
    suspend fun artist(id: String): Artist = artist(Net.json("$B/artist/$id", 720))
    suspend fun artistTop(id: String): List<Track> = tracks(Net.json("$B/artist/$id/top?limit=40", 720).optJSONArray("data"))
    suspend fun artistAlbums(id: String): List<Album> = Net.json("$B/artist/$id/albums?limit=50", 720).optJSONArray("data").objs().map { album(it).copy(artist = it.optString("record_type").replaceFirstChar { c -> c.uppercase() }) }
    suspend fun related(id: String): List<Artist> = Net.json("$B/artist/$id/related?limit=20", 720).optJSONArray("data").objs().map { artist(it) }
    suspend fun searchTracks(q: String, n: Int = 40): List<Track> = tracks(Net.json("$B/search?limit=$n&q=${Net.enc(q)}", 30).optJSONArray("data"))
    suspend fun searchAlbums(q: String): List<Album> = Net.json("$B/search/album?limit=20&q=${Net.enc(q)}", 30).optJSONArray("data").objs().map { album(it) }
    suspend fun searchArtists(q: String): List<Artist> = Net.json("$B/search/artist?limit=12&q=${Net.enc(q)}", 30).optJSONArray("data").objs().map { artist(it) }.filter { !FAKE.containsMatchIn(it.name) }
    suspend fun radioFor(artistId: String): List<Track> = tracks(Net.json("$B/artist/$artistId/radio?limit=40", 60).optJSONArray("data"))
}

object Lyrics {
    private val mem = ConcurrentHashMap<String, List<LyricLine>>()
    private fun parse(s: String): List<LyricLine> = s.lines().mapNotNull { l ->
        val m = Regex("^\\[(\\d+):(\\d+)(?:[.:](\\d+))?](.*)$").find(l.trim()) ?: return@mapNotNull null
        val (mm, ss, cs, txt) = m.destructured
        LyricLine(mm.toLong() * 60000 + ss.toLong() * 1000 + (cs.padEnd(3, '0').take(3).toLongOrNull() ?: 0), txt.trim())
    }.filter { it.text.isNotEmpty() }

    /** Timed lines when available; plain lines come back with ms = -1. Empty when the song has no lyrics on file. */
    suspend fun get(t: Track): List<LyricLine> {
        mem[t.id]?.let { return it }
        val title = Match.core(t.title).ifEmpty { t.title }
        val out = runCatching {
            val o = runCatching { Net.json("https://lrclib.net/api/get?artist_name=${Net.enc(t.artist)}&track_name=${Net.enc(title)}" + (if (t.duration > 0) "&duration=${t.duration}" else ""), 1440) }.getOrNull()
                ?: Net.array("https://lrclib.net/api/search?artist_name=${Net.enc(t.artist)}&track_name=${Net.enc(title)}", 1440).objs().let { l -> l.firstOrNull { it.optString("syncedLyrics").length > 10 } ?: l.firstOrNull() }
            val synced = o?.optString("syncedLyrics").orEmpty().takeIf { it != "null" }.orEmpty()
            val plain = o?.optString("plainLyrics").orEmpty().takeIf { it != "null" }.orEmpty()
            parse(synced).ifEmpty { plain.lines().filter { it.isNotBlank() }.map { LyricLine(-1, it.trim()) } }
        }.getOrDefault(emptyList())
        mem[t.id] = out
        return out
    }
}

object Radio {
    private const val B = "https://de1.api.radio-browser.info/json/stations"
    private fun station(o: JSONObject): Track? {
        val url = o.optString("url_resolved").ifEmpty { o.optString("url") }
        if (url.isEmpty() || o.optString("name").isBlank()) return null
        val sub = listOf(o.optString("tags").split(',').filter { it.isNotBlank() }.take(2).joinToString(" · "), o.optString("country")).filter { it.isNotBlank() }.joinToString(" · ")
        return Track("radio:" + o.optString("stationuuid"), o.optString("name").trim(), sub.ifEmpty { "Live radio" }, "Live radio", o.optString("favicon"), 0, "radio", url)
    }
    private suspend fun q(p: String) = Net.array("$B/search?hidebroken=true&order=clickcount&reverse=true&limit=60&$p", 240).objs().mapNotNull { station(it) }.distinctBy { it.title.lowercase() }
    suspend fun country(code: String) = q("countrycode=$code")
    suspend fun tag(tag: String) = q("tag=${Net.enc(tag)}")
    suspend fun search(name: String) = q("name=${Net.enc(name)}")
}

object Podcasts {
    private fun pod(o: JSONObject) = Podcast(o.optLong("collectionId").toString(), o.optString("collectionName"), o.optString("artistName"), o.optString("artworkUrl600").ifEmpty { o.optString("artworkUrl100") }, o.optString("feedUrl"))
    suspend fun top(country: String = "au"): List<Podcast> {
        val ids = Net.json("https://itunes.apple.com/$country/rss/toppodcasts/limit=40/json", 720).optJSONObject("feed")?.optJSONArray("entry").objs()
            .mapNotNull { it.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id") }
        if (ids.isEmpty()) return emptyList()
        val by = Net.json("https://itunes.apple.com/lookup?id=${ids.joinToString(",")}", 720).optJSONArray("results").objs().map { pod(it) }.associateBy { it.id }
        return ids.mapNotNull { by[it] }.filter { it.feed.isNotEmpty() }
    }
    suspend fun search(q: String): List<Podcast> = Net.json("https://itunes.apple.com/search?media=podcast&limit=30&term=${Net.enc(q)}", 60).optJSONArray("results").objs().map { pod(it) }.filter { it.feed.isNotEmpty() }

    /** Episodes straight from the show's own feed. */
    suspend fun episodes(p: Podcast): List<Track> {
        val xml = Net.text(p.feed, 30)
        val out = ArrayList<Track>()
        for (m in Regex("<item[\\s>].*?</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val it = m.value
            val url = Regex("<enclosure[^>]*url=\"([^\"]+)\"").find(it)?.groupValues?.get(1)?.replace("&amp;", "&") ?: continue
            val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(it)?.groupValues?.get(1).orEmpty().replace("<![CDATA[", "").replace("]]>", "").replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"").trim()
            val dur = Regex("<itunes:duration>([^<]+)<").find(it)?.groupValues?.get(1)?.trim().orEmpty()
            val secs = dur.split(':').fold(0) { acc, s -> acc * 60 + (s.toIntOrNull() ?: 0) }
            val date = Regex("<pubDate>([^<]+)<").find(it)?.groupValues?.get(1)?.trim().orEmpty().let { d -> Regex("(\\d{1,2} \\w{3} \\d{4})").find(d)?.value ?: "" }
            val img = Regex("<itunes:image[^>]*href=\"([^\"]+)\"").find(it)?.groupValues?.get(1) ?: p.cover
            out += Track("ep:" + url.hashCode(), title, p.title, date, img, secs, "episode", url)
            if (out.size >= 80) break
        }
        return out
    }
}

/** Copies a public Spotify playlist (or album) across from its Share link. Only the song list is read; the songs play the usual way. */
object Spotify {
    class Raw(val title: String, val artist: String, val secs: Int)
    class Page(val name: String, val cover: String, val songs: List<Raw>)
    private val REF = Regex("(playlist|album)[/:]([A-Za-z0-9]{16,})")

    fun ref(text: String): Pair<String, String>? = REF.find(text)?.let { it.groupValues[1] to it.groupValues[2] }

    fun parse(html: String): Page {
        val e = Regex("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)?.let {
            JSONObject(it.groupValues[1]).optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
        } ?: throw java.io.IOException("Couldn't read that playlist. Check it is set to public in Spotify.")
        val songs = e.optJSONArray("trackList").objs().mapNotNull { t ->
            val title = t.optString("title").trim(); val artist = t.optString("subtitle").replace('\u00a0', ' ').split(",").first().trim()
            if (title.isEmpty() || artist.isEmpty()) null else Raw(title, artist, t.optInt("duration") / 1000)
        }
        return Page(e.optString("name").ifEmpty { e.optString("title") }.ifEmpty { "Spotify playlist" }, e.optJSONObject("coverArt")?.optJSONArray("sources").objs().lastOrNull()?.optString("url").orEmpty(), songs)
    }

    /** Shortened share links (spotify.link) only reveal the playlist after following them. */
    private suspend fun follow(link: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        val url = Regex("https?://\\S+").find(link)?.value ?: return@withContext null
        runCatching { Net.http.newCall(Request.Builder().url(url).header("User-Agent", Net.UA).build()).execute().use { r -> ref(r.request.url.toString()) ?: ref(r.body?.string().orEmpty()) } }.getOrNull()
    }

    private suspend fun find(r: Raw, cover: String): Track {
        val t = Match.core(r.title).ifEmpty { Match.norm(r.title) }; val a = Match.norm(r.artist)
        val hits = runCatching { Deezer.searchTracks("${r.artist} $t", 8) }.getOrDefault(emptyList())
        return hits.firstOrNull { Match.core(it.title) == t && Match.norm(it.artist) == a } ?: hits.firstOrNull { Match.core(it.title) == t && (a in Match.norm(it.artist) || Match.norm(it.artist) in a) }
            ?: Track("sp:" + (a + "|" + t).hashCode().toString(16), r.title, r.artist, "", cover, r.secs)
    }

    /** Playlist id, name and its songs, each matched to the catalogue for artwork where possible. */
    suspend fun fetch(link: String): Triple<String, String, List<Track>> {
        val (kind, id) = ref(link) ?: follow(link) ?: throw java.io.IOException("That isn't a Spotify playlist link. In Spotify tap Share, then Copy link.")
        val page = parse(runCatching { Net.text("https://open.spotify.com/embed/$kind/$id", 0) }.getOrElse { throw java.io.IOException("Couldn't open that playlist. Check it is set to public in Spotify.") })
        if (page.songs.isEmpty()) throw java.io.IOException("No songs found. Check the playlist is set to public in Spotify.")
        val chunks = page.songs.chunked(10)
        val tracks = chunks.flatMapIndexed { i, c -> coroutineScope { c.map { async { find(it, page.cover) } }.awaitAll() }.also { if (i < chunks.size - 1) delay(1100) } }
        return Triple("sp$id", page.name, tracks.distinctBy { it.id })
    }

    suspend fun import(link: String): UserList { val (id, name, tracks) = fetch(link); return withContext(Dispatchers.Main) { Store.imported(id, name, tracks) } }
}
