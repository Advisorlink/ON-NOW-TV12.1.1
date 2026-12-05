package tv.rebornplay

import android.app.Activity
import android.app.Application
import android.content.Context
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import tv.onnowtv.livetv.data.AuthStore

/** ON NOW TV V2 content source: same surface the Reborn screens use, backed by the V2 server (logins, catalogue, streams). */
object Gorilla {
    private const val TAG = "OnNowV2"
    private const val SCHEMA = "v2://"
    private var app: Application? = null

    fun init(a: Application) { app = a; applyLiveHost() }
    private fun sp(ctx: Context? = app) = ctx?.applicationContext?.getSharedPreferences("v2_session", Context.MODE_PRIVATE)
    private fun saved(key: String) = sp()?.getString(key, null)?.takeIf { it.isNotBlank() }

    val SCHEME: String get() = saved("scheme") ?: AuthStore.SCHEME
    val HOST: String get() = saved("host") ?: AuthStore.HOST
    val PORT: String get() = saved("port") ?: AuthStore.PORT
    private fun applyLiveHost() { if (saved("host") != null) AuthStore.configure(SCHEME, HOST, PORT) }

    class Catalog(val movies: List<Item>, val series: List<Item>, val movieCats: List<Pair<String, String>>, val seriesCats: List<Pair<String, String>>)
    @Volatile var catalog: Catalog? = null
        set(value) { field = value; byTmdb = value?.let { c -> (c.movies + c.series).filter { it.tmdbId != null }.associateBy { "${it.type}:${it.tmdbId}" } } ?: emptyMap() }
    @Volatile private var byTmdb: Map<String, Item> = emptyMap()

    /** The V2 account login (not the Live TV line, which can be mapped to a different one on the server). */
    fun user(ctx: Context) = sp(ctx)?.getString("user", "").orEmpty()
    fun pass(ctx: Context) = sp(ctx)?.getString("pass", "").orEmpty()
    fun token(): String = saved("token").orEmpty()

    // ---- sign-in -------------------------------------------------------------------------------
    // Same shapes as Reborn Play's sign-in so the shared screens build; V2 has no "expired" screen, so Expired is never thrown.
    class Expired : IllegalStateException("expired")
    class Rejected(msg: String = "Wrong username or password") : IllegalStateException(msg)
    fun rejection(ctx: Context?, user: String): IllegalStateException = Rejected()
    fun login(user: String, pass: String, ctx: Context?): JSONObject = try { login(user, pass) } catch (e: IllegalStateException) {
        val m = e.message.orEmpty(); if (m.startsWith("Wrong") || m.startsWith("Account")) throw Rejected(m) else throw e
    }
    fun login(user: String, pass: String): JSONObject {
        val (code, body) = try {
            val c = (URL(RebornApi.BASE + "/api/auth/login").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json"); setRequestProperty("User-Agent", "OnNowV2/1.0 Android")
            }
            try {
                c.outputStream.use { it.write(JSONObject().put("username", user).put("password", pass).toString().toByteArray()) }
                val code = c.responseCode
                code to (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            } finally { c.disconnect() }
        } catch (t: Throwable) { throw IllegalStateException("Can't reach the service right now") }
        val o = runCatching { JSONObject(body) }.getOrNull()
        if (code == 401) throw IllegalStateException("Wrong username or password")
        if (code == 403) throw IllegalStateException("Account problem: " + (o?.optString("detail")?.takeIf { it.isNotBlank() } ?: "this account can't sign in"))
        if (code !in 200..299 || o == null) throw IllegalStateException(o?.optString("detail")?.takeIf { it.isNotBlank() } ?: "Can't reach the service right now")
        val iptv = o.optJSONObject("iptv") ?: JSONObject()
        sp()?.edit()?.putString("user", user)?.putString("pass", pass)?.putString("token", o.optString("access_token"))
            ?.putString("xu", iptv.optString("xtream_username"))?.putString("xp", iptv.optString("xtream_password"))
            ?.putString("scheme", iptv.optString("scheme"))?.putString("host", iptv.optString("host"))?.putString("port", iptv.optString("port"))?.apply()
        applyLiveHost()
        return o
    }

    /** Live TV line for this account: the server's mapping when there is one, otherwise the login itself. */
    fun saveLive(ctx: Context, user: String, pass: String) {
        applyLiveHost()
        AuthStore.saveCredentials(ctx, saved("xu") ?: user, saved("xp") ?: pass)
    }

    // ---- helpers -------------------------------------------------------------------------------
    private fun s(o: JSONObject, k: String): String? = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
    private fun data(o: JSONObject): JSONObject = o.optJSONObject("data") ?: o
    private fun get(path: String): JSONObject { val raw = RebornApi.raw(path, token().takeIf { it.isNotBlank() }); runCatching { Boot.addBytes(raw.length) }; return JSONObject(raw) }
    fun hd(u: String) = u.replace("/t/p/original/", "/t/p/w1280/").replace("/t/p/w300/", "/t/p/w1280/").replace("/t/p/w780/", "/t/p/w1280/").replace("/t/p/w500/", "/t/p/w1280/")
    fun posterSize(u: String) = u.replace("/t/p/original/", "/t/p/w500/").replace("/t/p/w780/", "/t/p/w500/")
    private fun nice(runtime: String?, type: String): String? {
        val m = Regex("(\\d+)").find(runtime.orEmpty())?.value?.toIntOrNull()?.takeIf { it > 0 } ?: return runtime?.takeIf { it.isNotBlank() }
        return if (type == "movie" && m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }
    private fun strings(o: JSONObject, vararg keys: String): List<String> {
        for (k in keys) { val a = o.optJSONArray(k) ?: continue; return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } }
        return emptyList()
    }
    private fun trailerOf(m: JSONObject): String? =
        m.optJSONArray("trailers")?.optJSONObject(0)?.let { s(it, "source") } ?: m.optJSONArray("trailerStreams")?.optJSONObject(0)?.let { s(it, "ytId") }
    private fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date())
    private fun playUrl(type: String, key: String) = if (type == "movie") "${SCHEMA}movie/$key" else null

    private fun metaItem(m: JSONObject, type: String, catId: String?, catName: String?, added: Long): Item? {
        val id = s(m, "id") ?: s(m, "imdb_id") ?: return null
        val name = s(m, "name") ?: return null
        // Films that aren't out yet have nothing to play.
        if (type == "movie" && (s(m, "released")?.take(10) ?: "") > today()) return null
        return Item(id = id, type = type, name = name, poster = s(m, "poster"), background = s(m, "background")?.replace("/background/medium/", "/background/large/"), logo = s(m, "logo"),
            description = s(m, "description"), year = (s(m, "releaseInfo") ?: s(m, "year"))?.take(4), rating = s(m, "imdbRating"), runtime = nice(s(m, "runtime"), type),
            genres = strings(m, "genres", "genre"), tmdbId = s(m, "moviedb_id")?.toLongOrNull(), trailerYt = trailerOf(m),
            category = catName, categoryId = catId, added = added, playUrl = playUrl(type, id))
    }
    private fun tmdbListItem(o: JSONObject, catId: String?, catName: String?, added: Long): Item? {
        val tmdb = o.optLong("tmdb_id").takeIf { it > 0 } ?: return null
        val type = if (o.optString("type", o.optString("media_type")).let { it == "series" || it == "tv" }) "series" else "movie"
        val name = s(o, "title") ?: s(o, "name") ?: return null
        val id = "tm:$type:$tmdb"
        return Item(id = id, type = type, name = name, poster = s(o, "poster"), background = s(o, "backdrop")?.let { hd(it) }, description = s(o, "overview") ?: s(o, "synopsis"),
            year = s(o, "year")?.take(4), rating = o.optDouble("rating", 0.0).takeIf { it > 0 }?.let { String.format("%.1f", it) }, tmdbId = tmdb,
            category = catName, categoryId = catId, added = added, playUrl = playUrl(type, id))
    }

    /** Any TMDB tile becomes a playable V2 title (everything is on the server). Unreleased films stay "coming soon". */
    fun fromTmdb(t: Item): Item? {
        val id = t.tmdbId ?: t.id.removePrefix("tmdb:").toLongOrNull() ?: return null
        t.category?.takeIf { it.startsWith("Releases ") }?.let { c ->
            val d = runCatching { java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).parse(c.removePrefix("Releases ")) }.getOrNull()
            if (d != null && d.time > System.currentTimeMillis()) return null
        }
        byTmdb["${t.type}:$id"]?.let { return it }
        val key = "tm:${t.type}:$id"
        return Item(id = key, type = t.type, name = t.name, poster = t.poster, background = t.background, logo = t.logo, description = t.description, year = t.year, rating = t.rating,
            runtime = t.runtime, genres = t.genres, tmdbId = id, trailerYt = t.trailerYt, playUrl = playUrl(t.type, key))
    }

    // ---- catalogue (cached on the box) ----------------------------------------------------------
    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "gorilla_v2cat2.json")
    fun hasCache(ctx: Context) = Xt.hasCache(ctx) || cacheFile(ctx).let { it.exists() && it.length() > 2 }
    fun clearCache(ctx: Context) { ctx.filesDir.listFiles { _, n -> n.startsWith("gorilla_") }?.forEach { it.delete() }; catalog = null }

    private fun toJson(i: Item) = JSONObject().put("id", i.id).put("type", i.type).put("name", i.name).put("poster", i.poster).put("background", i.background).put("logo", i.logo)
        .put("description", i.description).put("year", i.year).put("rating", i.rating).put("runtime", i.runtime).put("genres", JSONArray(i.genres)).put("tmdbId", i.tmdbId ?: 0L)
        .put("trailer", i.trailerYt).put("category", i.category).put("categoryId", i.categoryId).put("added", i.added)
    private fun fromJson(o: JSONObject): Item { val type = o.optString("type", "movie"); val id = o.getString("id")
        return Item(id = id, type = type, name = o.optString("name"), poster = s(o, "poster"), background = s(o, "background"), logo = s(o, "logo"), description = s(o, "description"),
            year = s(o, "year"), rating = s(o, "rating"), runtime = s(o, "runtime"), genres = strings(o, "genres"), tmdbId = o.optLong("tmdbId").takeIf { it > 0 }, trailerYt = s(o, "trailer"),
            category = s(o, "category"), categoryId = s(o, "categoryId"), added = o.optLong("added"), playUrl = playUrl(type, id)) }
    private fun pairs(a: JSONArray?) = a?.let { (0 until it.length()).map { i -> it.getJSONArray(i).let { p -> p.getString(0) to p.getString(1) } } } ?: emptyList()
    private fun save(ctx: Context, c: Catalog) = runCatching {
        fun cats(l: List<Pair<String, String>>) = JSONArray().apply { l.forEach { put(JSONArray().put(it.first).put(it.second)) } }
        val o = JSONObject().put("movies", JSONArray().apply { c.movies.forEach { put(toJson(it)) } }).put("series", JSONArray().apply { c.series.forEach { put(toJson(it)) } })
            .put("movieCats", cats(c.movieCats)).put("seriesCats", cats(c.seriesCats))
        val tmp = File(cacheFile(ctx).path + ".tmp"); tmp.writeText(o.toString()); if (!tmp.renameTo(cacheFile(ctx))) { tmp.copyTo(cacheFile(ctx), overwrite = true); tmp.delete() }
    }
    private fun read(ctx: Context): Catalog? = runCatching {
        val o = JSONObject(cacheFile(ctx).readText())
        fun list(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map { fromJson(a.getJSONObject(it)) } }
        Catalog(list("movies"), list("series"), pairs(o.optJSONArray("movieCats")), pairs(o.optJSONArray("seriesCats"))).takeIf { it.movies.isNotEmpty() || it.series.isNotEmpty() }
    }.getOrNull()

    private val refreshing = java.util.concurrent.atomic.AtomicBoolean(false)
    suspend fun loadCatalog(ctx: Context, force: Boolean = false): Catalog = withContext(Dispatchers.IO) {
        MainScope().launch(Dispatchers.IO) { runCatching { brands("networks"); brands("studios") } }
        if (!force) catalog?.let { return@withContext it }
        if (force) clearCache(ctx)
        val app = ctx.applicationContext
        // Everything on the account's own ON NOW TV line (all movies + series). Accounts without a working line get the browse lists instead.
        runCatching { Xt.loadCatalog(app, false) }.onFailure { Log.w(TAG, "line catalogue: ${it.message}") }.getOrNull()
            ?.takeIf { it.movies.isNotEmpty() || it.series.isNotEmpty() }?.let { catalog = it; return@withContext it }
        val f = cacheFile(app)
        val cached = if (f.exists()) read(app) else null
        if (cached != null) {
            catalog = cached
            // Opens instantly from what the box already has; anything older than 6 hours refreshes quietly for next time.
            if (System.currentTimeMillis() - f.lastModified() > 6 * 3_600_000L && refreshing.compareAndSet(false, true))
                MainScope().launch(Dispatchers.IO) { try { val fresh = build(); save(app, fresh); catalog = fresh } catch (t: Throwable) { Log.w(TAG, "background refresh failed: ${t.message}") } finally { refreshing.set(false) } }
            return@withContext cached
        }
        try { build().also { save(app, it); catalog = it } }
        catch (t: Throwable) { Log.e(TAG, "catalogue load failed", t); throw IllegalStateException(t.message?.takeIf { it.isNotBlank() } ?: "Can't reach the service", t) }
    }

    private class Src(val catId: String, val name: String, val added: Long, val row: Boolean, val fetch: () -> List<Item>)
    private const val CINEMETA = "/api/addons/com.linvo.cinemeta/catalog"
    private val GENRES = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy", "History", "Horror", "Mystery", "Romance", "Sci-Fi", "Sport", "Thriller", "War", "Western", "Biography")
    private suspend fun build(): Catalog = coroutineScope {
        val sources = ArrayList<Src>()
        fun cinemeta(type: String, cat: String, catId: String, name: String, added: Long, genre: String? = null, pages: Int = 1, row: Boolean = true) {
            for (p in 0 until pages) sources += Src(catId, name, added, row) {
                val q = listOfNotNull(genre?.let { "genre=" + java.net.URLEncoder.encode(it, "UTF-8") }, if (p > 0) "skip=${p * 50}" else null).joinToString("&")
                val a = data(get("$CINEMETA/$type/$cat" + if (q.isEmpty()) "" else "?$q")).optJSONArray("metas") ?: JSONArray()
                (0 until a.length()).mapNotNull { i -> metaItem(a.getJSONObject(i), type, catId, name, added - p * 50 - i) }
            }
        }
        val year = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
        for (type in listOf("movie", "series")) {
            val k = if (type == "movie") "m" else "s"; val word = if (type == "movie") "movies" else "series"
            cinemeta(type, "year", "cm:$k:new", "New releases", 2_000_000, row = false)
            cinemeta(type, "top", "cm:$k:top", "Popular $word", 1_900_000)
            cinemeta(type, "imdbRating", "cm:$k:rated", "Top rated $word", 1_800_000)
            var base = 1_700_000L
            (GENRES + if (type == "series") listOf("Reality-TV") else emptyList()).forEach { g -> base -= 1000; cinemeta(type, "top", "g:$k:$g", g, base, genre = g, pages = 3) }
            base -= 1000; cinemeta(type, "top", "more:$k", "More", base, pages = 10, row = false)
            for (y in year - 1 downTo year - 15) { base -= 1000; cinemeta(type, "year", "y:$k:$y", "$y", base, genre = "$y", pages = if (type == "movie") 2 else 1, row = false) }
        }
        val gate = Semaphore(8)
        val lists = sources.map { src -> async(Dispatchers.IO) { gate.withPermit { runCatching { src.fetch() }.onFailure { Log.w(TAG, "${src.catId}: ${it.message}") }.getOrDefault(emptyList()) } } }.awaitAll()
        if (lists.all { it.isEmpty() }) throw IllegalStateException("Can't reach the service right now")
        // One tile per title: the first list that carries it keeps it.
        val seenId = HashSet<String>(); val seenTmdb = HashSet<String>()
        val movies = ArrayList<Item>(); val series = ArrayList<Item>()
        val mCats = ArrayList<Pair<String, String>>(); val sCats = ArrayList<Pair<String, String>>()
        val mCount = HashMap<String, Int>(); val sCount = HashMap<String, Int>()
        sources.forEachIndexed { n, src ->
            lists[n].forEach { it ->
                val tk = it.tmdbId?.let { x -> "${it.type}:$x" }
                if (!seenId.add(it.id) || (tk != null && !seenTmdb.add(tk))) return@forEach
                if (it.type == "movie") { movies += it; mCount[src.catId] = (mCount[src.catId] ?: 0) + 1 } else { series += it; sCount[src.catId] = (sCount[src.catId] ?: 0) + 1 }
            }
        }
        sources.filter { it.row }.distinctBy { it.catId }.forEach { src -> if ((mCount[src.catId] ?: 0) >= 4) mCats += src.catId to src.name; if ((sCount[src.catId] ?: 0) >= 4) sCats += src.catId to src.name }
        Log.i(TAG, "catalogue: ${movies.size} movies, ${series.size} series, ${mCats.size + sCats.size} rows")
        Catalog(movies, series, mCats, sCats)
    }

    // ---- networks + studios (the rectangle tiles on Home) ------------------------------------------
    private val brandCache = java.util.concurrent.ConcurrentHashMap<String, List<Brand>>()
    fun brandsReady(kind: String): List<Brand> = brandCache[kind] ?: emptyList()
    fun brands(kind: String): List<Brand> = brandCache[kind] ?: run {
        val d = data(get(if (kind == "networks") "/api/networks/logos" else "/api/collections/logos"))
        d.keys().asSequence().mapNotNull { k -> val o = d.optJSONObject(k) ?: return@mapNotNull null
            if (kind != "networks" && o.optString("group") != "studio") null else Brand(k, o.optString("name", k), s(o, "logo"), s(o, "backdrop")) }.toList().also { if (it.isNotEmpty()) brandCache[kind] = it }
    }
    /** type: "tv" / "movie" for a network, "movie" / "series" for a studio. */
    fun brandTitles(kind: String, slug: String, type: String, page: Int): List<Item> {
        val a = data(get(if (kind == "networks") "/api/networks/$slug?type=$type&page=$page" else "/api/collections/$slug?type=$type&region=US&page=$page")).optJSONArray("results") ?: JSONArray()
        return (0 until a.length()).mapNotNull { i -> tmdbListItem(a.getJSONObject(i), null, null, 0)?.let { byTmdb["${it.type}:${it.tmdbId}"] ?: it } }
    }

    // ---- title details ---------------------------------------------------------------------------
    private val infoCache = java.util.concurrent.ConcurrentHashMap<String, Item>()
    fun cachedInfo(item: Item): Item? = infoCache[item.id]
    private fun imdbOf(item: Item): String? = imdbOf(item.id, item.type, item.tmdbId)
    private fun imdbOf(id: String, type: String, tmdbId: Long?): String? {
        if (id.startsWith("tt")) return id.substringBefore(':')
        val t = tmdbId ?: id.substringAfterLast(':').toLongOrNull() ?: return null
        val k = "imdb:$type:$t"
        saved(k)?.let { return it }
        return runCatching { RebornApi.imdbFor(type, t) }.getOrNull()?.also { sp()?.edit()?.putString(k, it)?.apply() }
    }

    /** Focus-time enrichment (backdrop + trailer key) for tiles, hero and trailer player — never looks up streams. */
    private fun fromLine(item: Item) = item.id.startsWith("movie:") || item.id.startsWith("series:")
    suspend fun enrich(ctx: Context, item: Item): Item {
        if (item.id.startsWith("tmdb:")) return item
        if (fromLine(item)) return Xt.enrich(ctx, item)
        infoCache[item.id]?.let { return it }
        if (item.trailerYt != null && item.background != null) return item
        val t = item.tmdbId ?: return item
        val key = withContext(Dispatchers.IO) { runCatching { RebornApi.trailerKey(item.type, t) }.getOrNull() }
        return (if (key != null) item.copy(trailerYt = key) else item).also { if (key != null) infoCache[item.id] = it }
    }

    private fun merged(item: Item, m: Item): Item = item.copy(
        background = m.background?.replace("/background/medium/", "/background/large/") ?: item.background, description = m.description ?: item.description, logo = m.logo ?: item.logo,
        trailerYt = item.trailerYt ?: m.trailerYt, runtime = nice(m.runtime, item.type) ?: item.runtime, rating = m.rating ?: item.rating, year = item.year ?: m.year?.take(4),
        genres = m.genres.ifEmpty { item.genres }, tmdbId = item.tmdbId ?: m.tmdbMediaId, poster = item.poster ?: m.poster, playUrl = playUrl(item.type, item.id))

    suspend fun movieInfo(ctx: Context, item: Item): Item = withContext(Dispatchers.IO) {
        if (fromLine(item)) return@withContext Xt.movieInfo(ctx, item)
        infoCache[item.id]?.takeIf { it.description != null }?.let { return@withContext it }
        val imdb = imdbOf(item) ?: return@withContext item.copy(playUrl = playUrl("movie", item.id))
        val m = runCatching { RebornApi.meta(token(), "movie", imdb).first }.getOrNull() ?: return@withContext item.copy(playUrl = playUrl("movie", item.id))
        merged(item, m).also { infoCache[item.id] = it }
    }

    suspend fun seriesInfo(ctx: Context, item: Item): Pair<Item, List<Episode>> = withContext(Dispatchers.IO) {
        if (fromLine(item)) return@withContext Xt.seriesInfo(ctx, item)
        val imdb = imdbOf(item) ?: return@withContext item to emptyList()
        val (m, eps) = runCatching { RebornApi.meta(token(), "series", imdb) }.getOrNull() ?: return@withContext item to emptyList()
        val now = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.UK).format(java.util.Date())
        // Episodes that haven't aired yet have nothing to play.
        val aired = eps.filter { e -> e.released.isNullOrBlank() || e.released.take(10) <= now }
        merged(item, m).also { infoCache[item.id] = it } to aired.map { e -> e.copy(id = e.id.ifBlank { "$imdb:${e.season}:${e.episode}" }, url = "${SCHEMA}series/" + e.id.ifBlank { "$imdb:${e.season}:${e.episode}" }) }
    }

    // ---- streams: ON NOW TV Direct first, then Torrentio near 2 GB, then the next best -----------
    private class Src2(val url: String, val label: String, val source: String, val quality: String, val english: Boolean, val cached: Boolean, val size: String, val rank: Int, val fhd: Int, val band: Int, val off: Double, val order: Int)
    private val sources = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val stable = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun sourcesJson(url: String): String = sources[url]
        ?: JSONArray().put(JSONObject().put("url", url).put("label", "ON NOW TV").put("addonSource", "ON NOW TV").put("quality", "").put("pmCached", true).put("isEnglish", true).put("size", "")).toString()
    /** What Continue Watching remembers: the title itself, so resuming always finds a fresh link. */
    fun stableUrl(url: String): String = stable[url] ?: url

    private fun ranked(type: String, id: String): List<Src2> {
        fun call() = RebornApi.obj("/api/streams/$type/$id", token().takeIf { it.isNotBlank() })
        val root = try { call() } catch (e: IllegalStateException) {
            if (e.message?.contains("HTTP 401") != true) throw e
            app?.let { a -> login(user(a), pass(a)) }; call()
        }
        val arr = root.optJSONArray("streams") ?: JSONArray()
        val out = ArrayList<Src2>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val url = s(o, "url")?.takeIf { it.startsWith("http") } ?: continue
            val addonId = o.optString("_addon_id"); val addon = o.optString("_addon_name"); val src = o.optString("_addon_source")
            val text = (o.optString("name") + " " + o.optString("title") + " " + o.optString("description")).lowercase()
            val q = o.optString("_quality_label")
            val direct = o.optBoolean("_onnow_direct") || addonId == "onnowtv-direct"
            val all = "$addonId $addon $src".lowercase()
            val rank = when {
                o.optBoolean("_pm_uncached") -> 5
                direct -> 0
                all.contains("torrentio") -> 1
                Regex("media[\\s_-]?fusion").containsMatchIn(all) -> 2
                Regex("easy[\\s_-]?news").containsMatchIn(all + " " + text) -> 3
                else -> 4
            }
            val fourK = q.contains("4k", true) || q.contains("2160") || Regex("\\b(2160p|4k|uhd)\\b").containsMatchIn(text)
            val av1 = Regex("\\bav1\\b").containsMatchIn(text)
            val fhd = (q.contains("1080") || text.contains("1080p")) && !fourK && !av1
            val gb = if (o.isNull("_size_gb")) null else o.optDouble("_size_gb").takeIf { !it.isNaN() && it > 0 }
            val band = when { gb == null -> 3; gb < 1.0 -> 1; gb > 4.0 -> 2; else -> 0 }
            val size = s(o, "_size_label") ?: gb?.let { String.format("%.1f GB", it) }.orEmpty()
            val label = if (direct) "ON NOW TV Direct" else listOf(addon.ifBlank { "Stream" }, q, size).filter { it.isNotBlank() }.joinToString(" · ")
            out += Src2(url, label, if (direct) "ON NOW TV Direct" else src.ifBlank { addon }, q, !o.has("_is_english") || o.optBoolean("_is_english", true), o.optBoolean("_pm_cached"), size,
                rank, if (fhd) 0 else if (fourK || av1) 2 else 1, band, gb?.let { kotlin.math.abs(it - 2.0) } ?: 99.0, i)
        }
        return out.sortedWith(compareBy<Src2> { it.rank }.thenBy { if (it.rank == 0) 0 else it.fhd }.thenBy { if (it.rank == 0) 0 else it.band }
            .thenBy { if (it.rank == 0 || it.english) 0 else 1 }.thenBy { if (it.rank == 0) 0.0 else it.off }.thenBy { it.order })
    }

    private val ready: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    /** True when Play should first look up the stream list (a title from the server, or a film on the line that can also offer alternatives). */
    fun needsLookup(meta: Item, url: String): Boolean = url.startsWith(SCHEMA) || (meta.type == "movie" && fromLine(meta) && url.startsWith("http") && !ready.remove(url))

    private val alts = java.util.concurrent.ConcurrentHashMap<String, List<Src2>>()
    private val warming: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    /** Title page opened: quietly collect the other sources for a film on the line, ready for Swap stream. */
    fun prewarm(ctx: Context, meta: Item) {
        if (meta.type != "movie" || !fromLine(meta) || alts.containsKey(meta.id) || !warming.add(meta.id)) return
        val app = ctx.applicationContext
        MainScope().launch(Dispatchers.IO) {
            runCatching {
                val t = meta.tmdbId ?: Xt.movieInfo(app, meta).tmdbId
                val imdb = t?.let { imdbOf("tm:movie:$it", "movie", it) }
                if (imdb != null) alts[meta.id] = ranked("movie", imdb).filter { it.rank != 0 }
            }
            warming.remove(meta.id)
        }
    }

    /** A film on the line: Direct starts straight away; whatever other sources are already known go to Swap stream. */
    private fun lineFirst(meta: Item, url: String): List<Src2> =
        listOf(Src2(url, "ON NOW TV Direct", "ON NOW TV Direct", "HD", true, true, "", 0, 0, 0, 0.0, -1)) + (alts[meta.id] ?: emptyList())

    private fun picks(ctx: Context) = ctx.applicationContext.getSharedPreferences("v2_last_stream", Context.MODE_PRIVATE)
    private fun lastPick(ctx: Context, url: String): Pair<String, String>? = runCatching {
        val o = JSONObject(picks(ctx).getString(url, null) ?: return null)
        if (System.currentTimeMillis() - o.optLong("t") > 6 * 3600_000L) null else o.getString("u") to o.getString("s")
    }.getOrNull()
    @Volatile private var resolving = false
    /** Play button → find the streams for this title, pick the best one, hand every option to the player's Swap stream list. */
    fun resolveThenPlay(activity: Activity, meta: Item, title: String, url: String, cwId: String, startAtMs: Long) {
        if (!url.startsWith(SCHEMA)) {
            val list = lineFirst(meta, url)
            sources[url] = JSONArray().apply { list.take(40).forEach { x -> put(JSONObject().put("url", x.url).put("label", x.label).put("addonSource", x.source).put("quality", x.quality).put("pmCached", x.cached).put("isEnglish", x.english).put("size", x.size)) } }.toString()
            ready.add(url); launchPlayer(activity, meta, title, url, cwId, startAtMs); return
        }
        // Resuming: the stream found last time is reused straight away (for 6 hours), so there is no search to wait for.
        if (startAtMs > 0L) lastPick(activity, url)?.let { (u, list) ->
            sources[u] = list; stable[u] = url
            launchPlayer(activity, meta, title, u, cwId, startAtMs); return
        }
        if (resolving) return
        resolving = true
        Toast.makeText(activity, "Finding the best stream…", Toast.LENGTH_SHORT).show()
        MainScope().launch {
            val found = withContext(Dispatchers.IO) { runCatching {
                val rest = url.removePrefix(SCHEMA); val type = rest.substringBefore('/'); val key = rest.substringAfter('/')
                val id = if (key.startsWith("tt")) key else imdbOf(key, type, null) ?: throw IllegalStateException("This title isn't available yet")
                ranked(type, id)
            } }
            resolving = false
            val list = found.getOrNull()
            if (list.isNullOrEmpty()) { Toast.makeText(activity, found.exceptionOrNull()?.message?.takeIf { list == null && !it.startsWith("HTTP") } ?: "No streams found for this title yet", Toast.LENGTH_LONG).show(); return@launch }
            if (activity.isFinishing || activity.isDestroyed) return@launch
            val best = list.first()
            sources[best.url] = JSONArray().apply { list.take(40).forEach { x -> put(JSONObject().put("url", x.url).put("label", x.label).put("addonSource", x.source).put("quality", x.quality).put("pmCached", x.cached).put("isEnglish", x.english).put("size", x.size)) } }.toString()
            if (url.startsWith(SCHEMA)) stable[best.url] = url else ready.add(best.url)
            runCatching { picks(activity)?.edit()?.putString(url, JSONObject().put("u", best.url).put("s", sources[best.url]).put("t", System.currentTimeMillis()).toString())?.apply() }
            launchPlayer(activity, meta, title, best.url, cwId, startAtMs)
        }
    }
}
