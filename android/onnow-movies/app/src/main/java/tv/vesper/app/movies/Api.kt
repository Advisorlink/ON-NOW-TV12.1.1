package tv.vesper.app.movies

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

const val BASE = "https://onnowhub.com"

data class Title(val id: String, val type: String, val name: String, val poster: String, val backdrop: String = "", val year: String = "", val rating: String = "", val synopsis: String = "", val tmdb: String = "")
data class Episode(val id: String, val season: Int, val number: Int, val name: String, val overview: String, val thumb: String)
data class Meta(val t: Title, val logo: String, val genres: List<String>, val runtime: String, val cast: List<String>, val episodes: List<Episode>)
data class Stream(val url: String, val label: String, val source: String, val quality: String, val cached: Boolean, val english: Boolean, val size: String, val seeds: Int)

object Net {
    val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    private val JSONT = "application/json".toMediaType()

    suspend fun get(path: String, auth: Boolean = false, timeoutS: Long = 30): JSONObject = withContext(Dispatchers.IO) {
        val c = if (timeoutS == 30L) http else http.newBuilder().readTimeout(timeoutS, TimeUnit.SECONDS).build()
        val b = Request.Builder().url(if (path.startsWith("http")) path else BASE + path)
        if (auth && Account.token.isNotEmpty()) { b.header("Authorization", "Bearer ${Account.token}"); if (Device.phone) b.header("X-OTG", "1") }
        val call = c.newCall(b.build())
        // Dropping a request must end it at once, not leave the caller waiting for the answer.
        val (code, body) = kotlinx.coroutines.suspendCancellableCoroutine<Pair<Int, String>> { k ->
            k.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) { if (k.isActive) k.resumeWith(Result.failure(e)) }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    val out = runCatching { response.use { it.code to it.body?.string().orEmpty() } }
                    if (k.isActive) k.resumeWith(out)
                }
            })
        }
        if (code == 401 && auth) withContext(Dispatchers.Main) { Account.signOut() }
        if (code !in 200..299) error("HTTP $code")
        JSONObject(body)
    }

    suspend fun post(path: String, body: JSONObject, auth: Boolean = false): Pair<Int, JSONObject> = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(BASE + path).post(body.toString().toRequestBody(JSONT))
        if (auth) { b.header("Authorization", "Bearer ${Account.token}"); if (Device.phone) b.header("X-OTG", "1") }
        http.newCall(b.build()).execute().use { r -> r.code to runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject()) }
    }
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
private fun JSONObject.s(k: String) = optString(k, "").let { if (it == "null") "" else it }
private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

/** On The Go one-month free trial. Phones and tablets only: a TV box never asks. */
object Trial {
    var ended by mutableStateOf("")
    /** Days left, shown once on the welcome page; 0 when there is nothing to show. */
    var welcome by mutableStateOf(0)
    fun welcomed() { prefs?.edit()?.putString("welcomed", Account.user)?.apply(); welcome = 0 }
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) { prefs = ctx.getSharedPreferences("otg_trial", Context.MODE_PRIVATE); ended = if (Device.phone) prefs?.getString("ended", "").orEmpty() else "" }

    /** No answer (no internet) leaves things as they were. */
    suspend fun check() {
        if (!Device.phone || !Account.signedIn) return
        val b = Request.Builder().url("$BASE/api/otg/trial").header("Authorization", "Bearer ${Account.token}").build()
        val d = runCatching { withContext(Dispatchers.IO) { Net.http.newCall(b).execute().use { r -> if (r.code == 200) JSONObject(r.body?.string().orEmpty()) else null } } }.getOrNull() ?: return
        ended = if (d.optBoolean("ok", true)) "" else d.optString("message").ifBlank { "Your one-month free trial has ended. Please contact Jason to upgrade." }
        prefs?.edit()?.putString("ended", ended)?.apply()
        welcome = if (ended.isEmpty() && !d.optBoolean("full") && prefs?.getString("welcomed", null) != Account.user) d.optInt("days_left") else 0
    }
}

/** Vesper login — the same username and password as ON NOW TV V2. */
object Account {
    var token by mutableStateOf("")
    var user by mutableStateOf("")
    private lateinit var prefs: android.content.SharedPreferences

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("movies_account", Context.MODE_PRIVATE)
        token = prefs.getString("token", "") ?: ""
        user = prefs.getString("user", "") ?: ""
    }
    val signedIn get() = token.isNotEmpty()

    suspend fun login(u: String, p: String): String? {
        val (code, d) = runCatching { Net.post("/api/auth/login", JSONObject().put("username", u).put("password", p).put("client_id", "tv.onnow.movies").apply { if (Device.phone) put("otg", true) }) }.getOrElse { return "Can't reach ON NOW right now — check the internet" }
        if (code != 200) return d.optString("detail").takeIf { it.isNotBlank() && it != "null" } ?: if (code == 429) "Too many tries. Wait a minute and try again." else "Wrong username or password"
        token = d.optString("access_token"); user = d.optJSONObject("account")?.optString("username")?.takeIf { it.isNotBlank() } ?: u
        prefs.edit().putString("token", token).putString("user", user).apply()
        return null
    }

    /** Asks the phone sign-in service; null when it can't be reached or says no. */
    suspend fun qr(path: String, body: JSONObject): JSONObject? = runCatching { Net.post(path, body) }.getOrNull()?.takeIf { it.first == 200 }?.second

    /** Takes over the session a phone signed in for this box. */
    fun adopt(d: JSONObject) {
        val t = d.optString("access_token"); if (t.isEmpty()) return
        user = d.optJSONObject("account")?.optString("username").orEmpty(); token = t
        prefs.edit().putString("token", token).putString("user", user).apply()
    }

    fun signOut() { token = ""; user = ""; prefs.edit().clear().apply(); Store.reset() }
}

object Catalog {
    private const val CINEMETA = "com.linvo.cinemeta"

    private fun title(o: JSONObject): Title? {
        val id = o.s("imdb_id").ifEmpty { o.s("id") }
        if (!id.startsWith("tt")) return null
        val rating = o.s("imdbRating").toDoubleOrNull()?.let { "%.1f".format(it) } ?: ""
        val poster = o.s("poster").replace("/poster/small/", "/poster/medium/")
        return Title(id, o.s("type").ifEmpty { "movie" }, o.s("name"), poster, o.s("background"), o.s("releaseInfo").ifEmpty { o.s("year") }, rating, o.s("description"), o.s("moviedb_id"))
    }

    /** Cinemeta catalogue: top / year / imdbRating, optional genre. */
    suspend fun catalog(type: String, id: String, genre: String = "", skip: Int = 0): List<Title> {
        val q = listOfNotNull(genre.takeIf { it.isNotEmpty() }?.let { "genre=${enc(it)}" }, skip.takeIf { it > 0 }?.let { "skip=$it" }).joinToString("&")
        val d = Net.get("/api/addons/$CINEMETA/catalog/$type/$id" + if (q.isNotEmpty()) "?$q" else "")
        val arr = d.optJSONObject("data")?.optJSONArray("metas") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::title) }
    }

    /** Hero billboard: what's trending this week, with wide pictures. */
    private fun trendList(arr: JSONArray): List<Title> = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Title("tmdb:${it.optString("type")}:${it.optLong("tmdb_id")}", it.s("type").ifEmpty { "movie" }, it.s("title"), it.s("poster"), it.s("backdrop"), it.s("year"), it.optDouble("rating", 0.0).takeIf { r -> r > 0 }?.let { r -> "%.1f".format(r) } ?: "", it.s("synopsis"), it.optLong("tmdb_id").toString()) } }
            .filter { it.backdrop.isNotEmpty() }
    suspend fun trending(): List<Title> = trendList(Net.get("/api/tmdb/trending").optJSONArray("data") ?: JSONArray()).take(10)

    /** This week's ten most watched, films and shows together. The mixed chart gives the order; if it is short, the film and show charts fill the last places. */
    suspend fun top10(): List<Title> {
        val all = trending()
        if (all.size >= 10) return all
        val extra = listOf("movie", "tv").map { m -> runCatching { trendList(Net.get("/api/tmdb/trending?media=$m").optJSONArray("data") ?: JSONArray()) }.getOrDefault(emptyList()) }
        val out = all.toMutableList(); var i = 0
        while (out.size < 10 && i < 8) { extra.forEach { l -> l.getOrNull(i)?.let { t -> if (out.size < 10 && out.none { it.id == t.id }) out += t } }; i++ }
        return out
    }

    suspend fun search(q: String): List<Title> {
        val arr = Net.get("/api/tmdb/search?q=${enc(q)}").optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Title("tmdb:${it.optString("type")}:${it.optLong("tmdb_id")}", it.s("type").ifEmpty { "movie" }, it.s("title"), it.s("poster"), it.s("backdrop"), it.s("year"), it.optDouble("rating", 0.0).takeIf { r -> r > 0 }?.let { r -> "%.1f".format(r) } ?: "", it.s("synopsis"), it.optLong("tmdb_id").toString()) } }
            .filter { it.poster.isNotEmpty() }
    }

    /** Search/trending results carry TMDB ids; the players and sources need the IMDb id. */
    private val imdbIds = java.util.concurrent.ConcurrentHashMap<String, String>()
    suspend fun imdbFor(t: Title): String {
        if (t.id.startsWith("tt")) return t.id
        imdbIds[t.id]?.let { return it }
        return lookupImdb(t).also { if (it.isNotEmpty()) imdbIds[t.id] = it }
    }

    private suspend fun lookupImdb(t: Title): String {
        val kind = if (t.type == "series") "tv" else "movie"
        return runCatching { Net.get("/api/tmdb/imdb/$kind/${t.tmdb}").s("imdb_id") }.getOrDefault("").ifEmpty {
            Net.get("/api/tmdb/imdb/${t.type}/${t.tmdb}").s("imdb_id")
        }
    }

    suspend fun meta(type: String, id: String): Meta {
        val m = Net.get("/api/meta/$type/$id").optJSONObject("data")?.optJSONObject("meta") ?: error("no meta")
        val t = title(m) ?: error("bad meta")
        Sources.note(id, t.name, t.year)
        val v = m.optJSONArray("videos") ?: JSONArray()
        val eps = (0 until v.length()).mapNotNull { i ->
            val e = v.optJSONObject(i) ?: return@mapNotNull null
            val s = e.s("season").toIntOrNull() ?: return@mapNotNull null
            val n = e.s("episode").ifEmpty { e.s("number") }.toIntOrNull() ?: return@mapNotNull null
            if (s <= 0) null else Episode(e.s("id").ifEmpty { "$id:$s:$n" }, s, n, e.s("name").ifEmpty { e.s("title") }.ifEmpty { "Episode $n" }, e.s("overview").ifEmpty { e.s("description") }, e.s("thumbnail"))
        }.sortedWith(compareBy({ it.season }, { it.number }))
        return Meta(t.copy(type = type), m.s("logo"), m.optJSONArray("genres").strings().ifEmpty { m.optJSONArray("genre").strings() }, m.s("runtime"), m.optJSONArray("cast").strings().take(6), eps)
    }
}

/** Same sources and order as V2: ON NOW Direct, then Torrentio, MediaFusion, EasyNews, the rest; inside each, 1080p copies of 1–4 GB first, smallest first. */
object Sources {
    private val UHD = Regex("(^|[^0-9a-z])(2160p|4k|uhd)([^0-9a-z]|$)", RegexOption.IGNORE_CASE)
    private val AV1 = Regex("\\bav1\\b", RegexOption.IGNORE_CASE)
    private val SIZE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(GB|MB)\\b", RegexOption.IGNORE_CASE)

    private class Row(val s: Stream, val group: Int, val fhd: Int, val band: Int, val gb: Double, val key: Int, val i: Int, val cam: Boolean)
    private val BY = Regex("\u2699\uFE0F?\\s*([\\w.\\-]{2,24})")
    private val CAM = Regex("\\b(cam|hdcam|telesync|ts|hdts|telecine)\\b", RegexOption.IGNORE_CASE)

    private fun row(o: JSONObject, i: Int): Row? {
        val url = o.s("url").ifEmpty { o.s("externalUrl") }.trim()
        if (!url.startsWith("http", true)) return null
        val title = o.s("title").ifEmpty { o.s("name") }
        val all = "$title ${o.s("name")} ${o.s("description")}"
        if (UHD.containsMatchIn("$all ${o.s("_quality_label")}") || "3D" in all) return null
        val addon = o.s("_addon_id").lowercase()
        if (addon == "gorilla-direct") return null
        val hay = "$addon ${o.s("_addon_name")} ${o.s("_addon_source")} ${o.s("name")}".lowercase()
        val direct = o.optBoolean("_onnow_direct", false) || addon == "onnowtv-direct"
        val src = when { direct -> 0; "torrentio" in hay -> 1; "mediafusion" in hay || "media fusion" in hay -> 2; "easynews" in hay || "easy news" in hay -> 3; else -> 4 }
        val gb = o.optDouble("_size_gb").takeIf { !it.isNaN() && it > 0 }
        val band = when { gb == null -> 3; gb < 1.0 -> 1; gb > 4.0 -> 2; else -> 0 }
        val fhd = if ("1080" in all && !AV1.containsMatchIn(all)) 0 else 1
        val key = (if (o.optBoolean("_pm_cached", false)) 0 else 4) + (if (o.optBoolean("_english_strict", false)) 0 else 2) + (if (o.optBoolean("_is_english", true)) 0 else 1)
        val size = SIZE.find(all)?.let { "${it.groupValues[1].replace(',', '.')} ${it.groupValues[2].uppercase()}" } ?: gb?.let { "%.1f GB".format(it) } ?: ""
        val name = o.s("_addon_source").ifEmpty { o.s("_addon_name") }.ifEmpty { o.s("name").substringBefore('\n') }.let { n -> BY.find(all)?.groupValues?.get(1)?.let { "$n from $it" } ?: n }
        val st = Stream(url, title.ifBlank { "Stream" }.take(200), name, o.s("_quality_label"), o.optBoolean("_pm_cached", false), o.optBoolean("_is_english", false), size, o.optInt("_seeders", o.optInt("seeders", 0)).coerceAtLeast(0))
        return Row(st, if (o.optBoolean("_pm_uncached", false)) 5 else src, if (direct) 0 else fhd, if (direct) 0 else band, if (direct) 0.0 else gb ?: Double.MAX_VALUE, if (direct) 0 else key, i, CAM.containsMatchIn(title))
    }

    private fun order(lists: List<JSONObject?>): List<Stream> {
        val rows = mutableListOf<Row>()
        for (j in lists) {
            val arr = j?.optJSONArray("streams") ?: continue
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { o -> row(o, rows.size)?.let { rows += it } }
        }
        val sorted = rows.sortedWith(compareBy({ it.group }, { it.fhd }, { it.band }, { it.gb }, { it.key }, { it.i })).distinctBy { it.s.url }
        // Up to three ready, English, 1080p, sensibly sized copies go straight under ON NOW Direct, marked Recommended.
        val rec = sorted.filter { it.group in 1..4 && it.fhd == 0 && it.band == 0 && it.key == 0 && !it.cam }.take(3)
        return sorted.filter { it.group == 0 }.map { it.s } + rec.map { it.s.copy(source = "Recommended · " + it.s.source) } + sorted.filter { it.group != 0 && it !in rec }.map { it.s }
    }

    /** Names and years of titles seen, so the server can find the file even when its own name look-up is down. */
    private val names = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String>>()
    fun note(id: String, name: String, year: String) { if (id.startsWith("tt") && name.isNotBlank()) names[id.substringBefore(":")] = name to (Regex("(19|20)\\d\\d").find(year)?.value ?: "") }
    private fun hint(imdb: String, key: String = "title"): String = names[imdb]?.let { (n, y) -> "&$key=${enc(n)}" + if (y.isNotEmpty()) "&year=$y" else "" } ?: ""

    private class Hit(val json: JSONObject?, val at: Long)
    private val hits = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Hit>>()

    /** Why each title's Direct look-up ended the way it did. */
    private val whys = androidx.compose.runtime.mutableStateMapOf<String, String>()
    fun why(sid: String): String = whys[sid] ?: ""
    /** The ON NOW Direct answer for one film or episode, kept for three minutes so pressing Play doesn't ask again. */
    private suspend fun direct(type: String, sid: String): JSONObject? {
        if (!Account.signedIn) return null
        val key = "${Account.token.hashCode()}:$type:$sid"
        hits[key]?.let { d -> val running = !d.isCompleted; val h = d.await(); if (running || (h.json != null && System.currentTimeMillis() - h.at < 180_000)) return h.json }
        val job = MainScopeHolder.scope.async {
            val imdb = sid.substringBefore(":")
            var j: JSONObject? = null
            var why = ""
            // "retry" / "warming" mean the server couldn't finish the look-up this time, not that the title is missing.
            for (attempt in 0 until 3) {
                j = runCatching { Net.get(if (type == "movie") "/api/vod/match?imdb_id=$imdb${hint(imdb)}" else "/api/vod/match-episode?id=${enc(sid)}${hint(imdb)}", auth = true, timeoutS = 12) }.getOrNull()
                why = j?.optString("reason").orEmpty().ifEmpty { if (j == null) "no answer" else "" }
                if (j != null && why !in listOf("retry", "warming")) break
                if (attempt < 2) kotlinx.coroutines.delay(1200)
            }
            if (whys.size > 200) whys.clear()
            whys[sid] = if ((j?.optJSONArray("streams")?.length() ?: 0) > 0) "found" else why.ifEmpty { "not on the line" }
            Hit(j?.takeIf { (it.optJSONArray("streams")?.length() ?: 0) > 0 }, System.currentTimeMillis())
        }
        hits[key] = job
        if (hits.size > 40) hits.keys.take(20).forEach { if (it != key) hits.remove(it) }
        return job.await().json
    }

    /** Called when a film or episode is highlighted: find its file and where it is served from, before Play is pressed. */
    fun prepare(type: String, sid: String) {
        if (!sid.startsWith("tt")) return
        MainScopeHolder.scope.launch {
            val url = direct(type, sid)?.optJSONArray("streams")?.optJSONObject(0)?.optString("url").orEmpty()
            if (url.isNotEmpty()) tv.vesper.app.VodWarm.locate(url)
        }
    }
    private var soon: kotlinx.coroutines.Job? = null
    /** Same, once the highlight has rested for a moment (so scrolling past episodes asks for nothing). */
    fun prepareSoon(type: String, sid: String) { soon?.cancel(); soon = MainScopeHolder.scope.launch { kotlinx.coroutines.delay(500); prepare(type, sid) } }
    val ready: (String, String) -> Boolean = { type, sid -> hits["${Account.token.hashCode()}:$type:$sid"]?.isCompleted == true }

    /** Returns the list and whether more are still coming (the player then fills its own picker). */
    private val full = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Stream>>>()
    suspend fun find(type: String, sid: String, all: Boolean = false): Pair<List<Stream>, Boolean> {
        if (all) full[sid]?.takeIf { System.currentTimeMillis() - it.first < 180_000 }?.let { return it.second to false }
        val r = search(type, sid, all)
        if (all && r.first.isNotEmpty()) { if (full.size > 30) full.clear(); full[sid] = System.currentTimeMillis() to r.first }
        return r
    }

    private suspend fun search(type: String, sid: String, all: Boolean): Pair<List<Stream>, Boolean> = coroutineScope {
        val addons = async { runCatching { Net.get("/api/streams/$type/$sid", timeoutS = 40) }.getOrNull() }
        val d = direct(type, sid)
        // ON NOW Direct is ready: start on it now instead of waiting for every other source.
        if ((d?.optJSONArray("streams")?.length() ?: 0) > 0) {
            val a = if (all) addons.await() else { addons.cancel(); null }
            order(listOf(d, a)) to (a == null)
        } else order(listOf(addons.await())) to false
    }

    /** The list the V2 player's "Swap stream" picker reads, plus the meta row so it can refresh it itself. */
    fun json(list: List<Stream>, sid: String, pending: Boolean = false): String {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("label", it.label).put("url", it.url).put("isEnglish", it.english).put("addonSource", it.source).put("quality", it.quality).put("pmCached", it.cached).put("size", it.size).put("seeds", it.seeds)) }
        a.put(JSONObject().put("_meta", true).put("token", Account.token).put("stremioId", sid).put("pending", pending || list.isEmpty()))
        return a.toString()
    }
}

/** A trailer: YouTube's own picture + sound files when they can be read, otherwise YouTube's player (keys). */
class Trailer(val video: String, val audio: String, val keys: List<String>)

/** Trailer lookup as V2: TMDB candidates, native YouTube files first, YouTube's embedded player as the fallback. */
object Trailers {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Trailer>()
    private val none = Trailer("", "", emptyList())

    suspend fun urlFor(t: Title): Trailer? {
        cache[t.id]?.let { return it.takeIf { it.keys.isNotEmpty() } }
        val r = try { lookup(t) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { none }
        cache[t.id] = r
        // When YouTube has just refused a trailer's files, have the second way in ready before it is needed.
        if (shaky && r.keys.isNotEmpty()) MainScopeHolder.scope.launch { runCatching { hls(r) } }
        return r.takeIf { it.keys.isNotEmpty() }
    }

    /** True after YouTube refused a trailer's files; cleared when files play again. */
    @Volatile var shaky = false
    /** Which way each trailer is playing (0 files, 1 adaptive stream, 2 YouTube's own player), so the whole-screen view carries on the same way. */
    val step = java.util.concurrent.ConcurrentHashMap<Trailer, Int>()

    private suspend fun lookup(t: Title): Trailer {
        var tmdb = t.tmdb; var kind = if (t.type == "series") "tv" else "movie"
        if (tmdb.isEmpty() && t.id.startsWith("tt")) {
            val f = Net.get("/api/tmdb/find-by-imdb/${t.id}")
            tmdb = f.optLong("tmdb_id").takeIf { it > 0 }?.toString() ?: return none
            kind = f.s("media_type").ifEmpty { kind }
        }
        if (tmdb.isEmpty()) return none
        val d = Net.get("/api/tmdb/trailer/$kind/$tmdb").optJSONObject("data") ?: return none
        val c = d.optJSONArray("candidates")
        val keys = (listOf(d.s("key")) + (0 until (c?.length() ?: 0)).mapNotNull { c?.optJSONObject(it)?.takeIf { o -> o.s("type") != "Featurette" }?.s("key") }).filter { it.isNotEmpty() }.distinct().take(4)
        if (keys.isEmpty()) return none
        val t0 = android.os.SystemClock.elapsedRealtime()
        val s = withTimeoutOrNull(15_000) { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { tv.vesper.app.YouTubeTrailerExtractor.extract(keys[0], 1080) } }
        Diag.trailer(mapOf("stage" to "lookup", "keys" to keys.size, "extract_ms" to android.os.SystemClock.elapsedRealtime() - t0, "files" to (s != null), "height" to (s?.heightPx ?: 0), "sound" to !s?.audioUrl.isNullOrEmpty()))
        return Trailer(s?.videoUrl.orEmpty(), s?.audioUrl.orEmpty(), keys)
    }

    private val hlsCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Second way in: YouTube's adaptive stream. Empty when it can't be read. */
    suspend fun hls(tr: Trailer): String {
        val k = tr.keys.firstOrNull() ?: return ""
        hlsCache[k]?.let { return it }
        val t0 = android.os.SystemClock.elapsedRealtime()
        val u = withTimeoutOrNull(15_000) { kotlinx.coroutines.runInterruptible(Dispatchers.IO) { tv.vesper.app.YouTubeTrailerExtractor.hls(k) } }.orEmpty()
        Diag.trailer(mapOf("stage" to "hls_lookup", "found" to u.isNotEmpty(), "ms" to android.os.SystemClock.elapsedRealtime() - t0))
        if (u.isNotEmpty()) hlsCache[k] = u
        return u
    }

    /** Trailer button: a "finding" screen straight away, then the trailer on the whole screen (or a plain message). */
    fun open(t: Title, before: () -> Unit = {}) {
        if (Nav.trailerWait) return
        Nav.trailerWait = true
        MainScopeHolder.scope.launch {
            val u = runCatching { urlFor(t) }.getOrNull()
            if (!Nav.trailerWait) return@launch
            Nav.trailerWait = false
            if (u == null) Nav.message = "No trailer for ${t.name} yet" else { before(); Nav.trailer = u }
        }
    }
}
