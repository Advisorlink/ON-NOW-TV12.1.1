package tv.vesper.app.movies

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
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
        if (auth && Account.token.isNotEmpty()) b.header("Authorization", "Bearer ${Account.token}")
        c.newCall(b.build()).execute().use { r ->
            if (r.code == 401 && auth) withContext(Dispatchers.Main) { Account.signOut() }
            if (!r.isSuccessful) error("HTTP ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
    }

    suspend fun post(path: String, body: JSONObject, auth: Boolean = false): Pair<Int, JSONObject> = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(BASE + path).post(body.toString().toRequestBody(JSONT))
        if (auth) b.header("Authorization", "Bearer ${Account.token}")
        http.newCall(b.build()).execute().use { r -> r.code to runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrDefault(JSONObject()) }
    }
}

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
private fun JSONObject.s(k: String) = optString(k, "").let { if (it == "null") "" else it }
private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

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
        val (code, d) = runCatching { Net.post("/api/auth/login", JSONObject().put("username", u).put("password", p).put("client_id", "tv.onnow.movies")) }.getOrElse { return "Can't reach ON NOW right now — check the internet" }
        if (code != 200) return d.optString("detail").takeIf { it.isNotBlank() && it != "null" } ?: if (code == 429) "Too many tries. Wait a minute and try again." else "Wrong username or password"
        token = d.optString("access_token"); user = d.optJSONObject("account")?.optString("username")?.takeIf { it.isNotBlank() } ?: u
        prefs.edit().putString("token", token).putString("user", user).apply()
        return null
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
    suspend fun trending(): List<Title> {
        val arr = Net.get("/api/tmdb/trending").optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Title("tmdb:${it.optString("type")}:${it.optLong("tmdb_id")}", it.s("type").ifEmpty { "movie" }, it.s("title"), it.s("poster"), it.s("backdrop"), it.s("year"), it.optDouble("rating", 0.0).takeIf { r -> r > 0 }?.let { r -> "%.1f".format(r) } ?: "", it.s("synopsis"), it.optLong("tmdb_id").toString()) } }
            .filter { it.backdrop.isNotEmpty() }.take(10)
    }

    suspend fun search(q: String): List<Title> {
        val arr = Net.get("/api/tmdb/search?q=${enc(q)}").optJSONArray("data") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { Title("tmdb:${it.optString("type")}:${it.optLong("tmdb_id")}", it.s("type").ifEmpty { "movie" }, it.s("title"), it.s("poster"), it.s("backdrop"), it.s("year"), it.optDouble("rating", 0.0).takeIf { r -> r > 0 }?.let { r -> "%.1f".format(r) } ?: "", it.s("synopsis"), it.optLong("tmdb_id").toString()) } }
            .filter { it.poster.isNotEmpty() }
    }

    /** Search/trending results carry TMDB ids; the players and sources need the IMDb id. */
    suspend fun imdbFor(t: Title): String {
        if (t.id.startsWith("tt")) return t.id
        val kind = if (t.type == "series") "tv" else "movie"
        return runCatching { Net.get("/api/tmdb/imdb/$kind/${t.tmdb}").s("imdb_id") }.getOrDefault("").ifEmpty {
            Net.get("/api/tmdb/imdb/${t.type}/${t.tmdb}").s("imdb_id")
        }
    }

    suspend fun meta(type: String, id: String): Meta {
        val m = Net.get("/api/meta/$type/$id").optJSONObject("data")?.optJSONObject("meta") ?: error("no meta")
        val t = title(m) ?: error("bad meta")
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

/** Same sources and order the V2 player uses: ON NOW Direct → Torrentio → MediaFusion → EasyNews → rest; 1080p, cached, English first. */
object Sources {
    private val UHD = Regex("(^|[^0-9a-z])(2160p|4k|uhd)([^0-9a-z]|$)", RegexOption.IGNORE_CASE)
    private val SIZE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(GB|MB)\\b", RegexOption.IGNORE_CASE)

    private fun score(s: JSONObject): Int {
        val addon = s.s("_addon_id").lowercase()
        val hay = "$addon ${s.s("_addon_name")} ${s.s("_addon_source")} ${s.s("name")}".lowercase()
        val src = when {
            s.optBoolean("_onnow_direct", false) || addon == "onnowtv-direct" || addon == "gorilla-direct" -> 0
            "torrentio" in hay -> 1
            "mediafusion" in hay || "media fusion" in hay -> 2
            "easynews" in hay || "easy news" in hay -> 3
            else -> 4
        }
        val q = s.s("_quality_label").lowercase()
        return (if (s.optBoolean("_pm_uncached", false)) 1000 else 0) + src * 100 + (if ("1080" in q || q == "hd") 0 else 20) + (if (s.optBoolean("_pm_cached", false)) 0 else 4) + (if (s.optBoolean("_is_english", true)) 0 else 1)
    }

    private fun entry(s: JSONObject): Stream? {
        val url = s.s("url").ifEmpty { s.s("externalUrl") }.trim()
        if (!url.startsWith("http", true)) return null
        val title = s.s("title").ifEmpty { s.s("name") }
        val all = "$title ${s.s("name")} ${s.s("description")}"
        if (UHD.containsMatchIn("$all ${s.s("_quality_label")}") || "3D" in all) return null
        val size = SIZE.find(all)?.let { "${it.groupValues[1].replace(',', '.')} ${it.groupValues[2].uppercase()}" } ?: ""
        val src = s.s("_addon_source").ifEmpty { s.s("_addon_name") }.ifEmpty { s.s("name").substringBefore('\n') }
        return Stream(url, title.ifBlank { "Stream" }.take(200), src, s.s("_quality_label"), s.optBoolean("_pm_cached", false), s.optBoolean("_is_english", false), size, s.optInt("_seeders", s.optInt("seeders", 0)).coerceAtLeast(0))
    }

    suspend fun find(type: String, sid: String): List<Stream> = coroutineScope {
        val imdb = sid.substringBefore(":")
        val addons = async { runCatching { Net.get("/api/streams/$type/$sid", timeoutS = 40) }.getOrNull() }
        val direct = async { if (type == "movie") runCatching { Net.get("/api/vod/match?imdb_id=$imdb", auth = true, timeoutS = 10) }.getOrNull() else null }
        val test = async { runCatching { Net.get("/api/vod/test-direct?type=$type&id=${enc(sid)}", auth = true, timeoutS = 25) }.getOrNull() }
        val rows = mutableListOf<Pair<Int, Stream>>()
        for (j in listOf(direct.await(), test.await(), addons.await())) {
            val arr = j?.optJSONArray("streams") ?: continue
            for (i in 0 until arr.length()) { val o = arr.optJSONObject(i) ?: continue; entry(o)?.let { rows += score(o) to it } }
        }
        rows.sortedBy { it.first }.map { it.second }.distinctBy { it.url }
    }

    /** The list the V2 player's "Swap stream" picker reads, plus the meta row so it can refresh it itself. */
    fun json(list: List<Stream>, sid: String): String {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("label", it.label).put("url", it.url).put("isEnglish", it.english).put("addonSource", it.source).put("quality", it.quality).put("pmCached", it.cached).put("size", it.size).put("seeds", it.seeds)) }
        a.put(JSONObject().put("_meta", true).put("token", Account.token).put("stremioId", sid).put("pending", list.isEmpty()))
        return a.toString()
    }
}
