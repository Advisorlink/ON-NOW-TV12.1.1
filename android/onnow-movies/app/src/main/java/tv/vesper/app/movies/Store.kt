package tv.vesper.app.movies

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class Profile(val id: String, val name: String, val kids: Boolean, val avatarId: String = "", val pin: String = "")
data class CwEntry(val id: String, val type: String, val title: String, val label: String, val backdrop: String, val poster: String, val positionMs: Long, val durationMs: Long, val updatedAt: Long, val raw: JSONObject) {
    val imdb get() = id.substringBefore(":")
    val progress get() = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
}

/**
 * Profiles, Continue Watching and My List, shared with ON NOW TV V2 through the account's cloud copy
 * (the same keys the V2 app keeps: one namespace per profile).
 */
class CustomRow(val id: String, val label: String, val query: String)

object Store {
    var ready by mutableStateOf(false)
    val profiles = mutableStateListOf<Profile>()
    var profile by mutableStateOf<Profile?>(null)
    val cw = mutableStateListOf<CwEntry>()
    val myList = mutableStateListOf<Title>()
    /** Films and episodes watched to the end, kept with the profile in the same place and form V2 keeps them. */
    val watched = mutableStateListOf<String>()
    private const val WATCHED = "onnowtv-watched-v1"
    private val EP = Regex("^(tt\\d+):(\\d+):(\\d+)$")
    private fun v2Id(id: String) = EP.find(id)?.let { "${it.groupValues[1]}:s${it.groupValues[2]}e${it.groupValues[3]}" } ?: id
    fun isWatched(id: String) = v2Id(id) in watched
    private fun ids(raw: String): List<String> = runCatching { JSONArray(raw) }.getOrDefault(JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } } }
    private var data = JSONObject()
    private val dirty = mutableSetOf<String>()
    private var pushJob: Job? = null
    private lateinit var app: Context

    private val suffix get() = ":" + Account.user.replace(Regex("[^A-Za-z0-9_-]+"), "_")
    private fun k(base: String) = "$base:${profile?.id ?: "global"}"

    fun reset() { ready = false; profiles.clear(); profile = null; cw.clear(); myList.clear(); recents.clear(); following.clear(); data = JSONObject() }

    suspend fun load(ctx: Context) {
        app = ctx.applicationContext
        val d = runCatching { Net.get("/api/vesper/sync/pull", auth = true) }.getOrNull()
        data = d?.optJSONObject("data") ?: JSONObject()
        readProfiles()
        val last = app.getSharedPreferences("movies_account", Context.MODE_PRIVATE).getString("profile", null)
        // A box that has never chosen a profile always asks who is watching, even when there is only one.
        profile = profiles.firstOrNull { it.id == last }
        if (profile != null) readProfile()
        ready = true
    }

    private fun readProfiles() {
        val raw = data.optString("onnowtv-profiles-v1$suffix", "").ifEmpty { data.optString("onnowtv-profiles-v1", "[]") }
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        profiles.clear()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { profiles += Profile(it.optString("id"), it.optString("name", "Profile"), it.optBoolean("kids", false), it.optString("avatarId"), it.optString("pin").takeIf { p -> p.length == 4 }.orEmpty()) }
        if (profiles.isEmpty()) profiles += Profile("global", Account.user.ifEmpty { "Me" }, false)
    }

    fun choose(p: Profile) {
        profile = p
        app.getSharedPreferences("movies_account", Context.MODE_PRIVATE).edit().putString("profile", p.id).apply()
        data.put("onnowtv-active-profile-v1$suffix", p.id); dirty += "onnowtv-active-profile-v1$suffix"
        readProfile()
    }

    private fun readProfile() {
        cw.clear(); myList.clear(); watched.clear()
        Theme.id = data.optString(k("onnowtv-theme"), "")
        watched += ids(data.optString(k(WATCHED), "[]")).distinct()
        val c = runCatching { JSONArray(data.optString(k("onnowtv-continue-watching-v1"), "[]")) }.getOrDefault(JSONArray())
        val rows = (0 until c.length()).mapNotNull { c.optJSONObject(it) }.map(::cwOf)
        cw += rows.sortedByDescending { it.updatedAt }.distinctBy { it.imdb }.take(30)
        val lib = runCatching { JSONObject(data.optString(k("vesper-library"), "{}")) }.getOrDefault(JSONObject())
        val fav = lib.optJSONObject("favorites") ?: JSONObject()
        val items = fav.keys().asSequence().mapNotNull { id ->
            val o = fav.optJSONObject(id) ?: return@mapNotNull null
            val m = o.optJSONObject("meta") ?: JSONObject()
            o.optString("addedAt") to Title(id, o.optString("type", "movie"), m.optString("name", m.optString("title", "")), m.optString("poster", ""), m.optString("background", m.optString("backdrop", "")), m.optString("year", m.optString("releaseInfo", "")))
        }.toList().sortedByDescending { it.first }.map { it.second }
        myList += items
        recents.clear(); recents += ids(data.optString(k(RECENT), "[]")).take(12)
        following.clear()
        val f = runCatching { JSONArray(data.optString(k(FOLLOW), "[]")) }.getOrDefault(JSONArray())
        following += (0 until f.length()).mapNotNull { f.optJSONObject(it) }.filter { it.optString("id").isNotEmpty() }.map { Title(it.optString("id"), "series", it.optString("name"), it.optString("poster"), it.optString("backdrop"), it.optString("year")) }
        noteShows()
    }

    /** What this profile searched for and then opened, newest first. */
    val recents = mutableStateListOf<String>()
    private const val RECENT = "onnowtv-movies-recent-searches-v1"
    private fun saveRecents() { val key = k(RECENT); data.put(key, JSONArray(recents.toList()).toString()); dirty += key; push() }
    fun addRecent(q: String) {
        val s = q.trim().lowercase().split(Regex("\\s+")).joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        if (s.length < 2) return
        recents.removeAll { it.equals(s, true) }; recents.add(0, s)
        while (recents.size > 12) recents.removeAt(recents.lastIndex)
        saveRecents()
    }
    fun removeRecent(q: String) { recents.remove(q); saveRecents() }
    fun clearRecents() { recents.clear(); saveRecents() }

    /** TV shows this profile follows for new episodes, newest first. */
    val following = mutableStateListOf<Title>()
    private const val FOLLOW = "onnowtv-movies-following-v1"
    fun isFollowing(id: String) = following.any { it.id == id }
    fun toggleFollow(t: Title) {
        if (isFollowing(t.id)) following.removeAll { it.id == t.id } else following.add(0, t)
        val key = k(FOLLOW)
        data.put(key, JSONArray(following.map { JSONObject().put("id", it.id).put("name", it.name).put("poster", it.poster).put("backdrop", it.backdrop).put("year", it.year) }).toString()); dirty += key
        noteShows(); push()
    }
    /** Everything the calendar watches: followed shows, then the series in My List. */
    fun calendarShows(): List<Title> = (following.toList() + myList.filter { it.type == "series" }).filter { it.id.startsWith("tt") }.distinctBy { it.id }
    private fun noteShows() { runCatching { Calendar.remember(app, calendarShows()) } }

    private fun cwOf(o: JSONObject) = CwEntry(o.optString("id"), o.optString("type", "movie"), o.optString("title"), o.optString("episodeLabel"), o.optString("backdrop"), o.optString("poster"), o.optLong("positionMs"), o.optLong("durationMs"), o.optLong("updatedAt"), o)

    fun inList(id: String) = myList.any { it.id == id }

    /** V2's "play straight away" choice for this profile (on unless turned off). */
    private var autoplayVersion by mutableStateOf(0)
    val autoplay: Boolean get() { autoplayVersion; return data.optString(k("onnowtv-autoplay-1080p"), "1") != "0" }

    /** Photos people added themselves, kept where V2 keeps them: id -> picture. */
    fun customAvatar(id: String): String = runCatching { JSONArray(data.optString("onnowtv-custom-avatars-v1", "[]")) }.getOrDefault(JSONArray()).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("id") == id }?.optString("src").orEmpty() }
    fun saveAvatar(dataUrl: String): String {
        val id = "upload-" + java.util.UUID.randomUUID().toString().take(8)
        val a = runCatching { JSONArray(data.optString("onnowtv-custom-avatars-v1", "[]")) }.getOrDefault(JSONArray())
        a.put(JSONObject().put("id", id).put("src", dataUrl).put("glow", "#5DC8FF").put("upload", JSONObject().put("mime", "image/jpeg").put("name", "photo.jpg")).put("createdAt", System.currentTimeMillis()))
        data.put("onnowtv-custom-avatars-v1", a.toString()); dirty += "onnowtv-custom-avatars-v1"
        return id
    }

    /** A new profile, written exactly as V2 writes one, with its own empty shelves and the choices made while setting it up. */
    fun addProfile(name: String, avatarId: String, pin: String, movieGenres: List<Int>, tvGenres: List<Int>, autoplay: Boolean, theme: String = "", items: List<JSONObject> = emptyList()) {
        val id = java.util.UUID.randomUUID().toString()
        val listKey = "onnowtv-profiles-v1$suffix"
        val old = runCatching { JSONArray(data.optString(listKey, "").ifEmpty { data.optString("onnowtv-profiles-v1", "[]") }) }.getOrDefault(JSONArray())
        val next = JSONArray().put(JSONObject().put("id", id).put("name", name.ifBlank { "Profile" }).put("avatarId", avatarId.ifEmpty { "fn-popcorn-fg" }).put("kids", false).put("pin", pin).put("createdAt", System.currentTimeMillis()))
        for (i in 0 until old.length()) old.optJSONObject(i)?.let { next.put(it) }
        data.put(listKey, next.toString()); dirty += listKey
        val seeds = mapOf(
            "vesper-library" to JSONObject().put("favorites", JSONObject()).put("watchLater", JSONArray()).put("dismissed", JSONObject()).toString(),
            "onnowtv-continue-watching-v1" to "[]", "onnowtv-watched-v1" to "[]",
            "onnowtv-viewing-style-v1" to JSONObject().put("movieGenres", JSONArray(movieGenres)).put("tvGenres", JSONArray(tvGenres)).put("items", JSONArray(items)).toString(),
            "onnowtv-theme" to theme,
            "onnowtv-autoplay-1080p" to if (autoplay) "1" else "0",
        )
        for ((base, v) in seeds) { data.put("$base:$id", v); dirty += "$base:$id" }
        val p = Profile(id, name.ifBlank { "Profile" }, false, avatarId, pin)
        if (profiles.size == 1 && profiles[0].id == "global") profiles.clear()
        profiles.add(0, p)
        choose(p); push()
    }

    fun toggleList(t: Title) {
        val key = k("vesper-library")
        val lib = runCatching { JSONObject(data.optString(key, "{}")) }.getOrDefault(JSONObject())
        val fav = lib.optJSONObject("favorites") ?: JSONObject().also { lib.put("favorites", it) }
        for (f in listOf("watchLater", "actors", "dismissed", "notifyList")) if (!lib.has(f)) lib.put(f, if (f == "watchLater") JSONArray() else JSONObject())
        if (fav.has(t.id)) { fav.remove(t.id); myList.removeAll { it.id == t.id } }
        else {
            val now = java.time.Instant.now().toString()
            fav.put(t.id, JSONObject().put("type", t.type).put("addedAt", now).put("lastSeenAt", now).put("meta", JSONObject().put("id", t.id).put("type", t.type).put("name", t.name).put("poster", t.poster).put("background", t.backdrop).put("year", t.year)))
            myList.add(0, t)
        }
        data.put(key, lib.toString()); dirty += key; noteShows(); push()
    }

    /** After the player closes: copy its saved position into Continue Watching (V2 sees it too). */
    fun recordProgress(ctx: Context, cwId: String, m: Meta, label: String) {
        val p = ctx.getSharedPreferences("onnowtv_progress", Context.MODE_PRIVATE).getString(cwId, null) ?: return
        val o = runCatching { JSONObject(p) }.getOrNull() ?: return
        val pos = o.optLong("positionMs"); val dur = o.optLong("durationMs")
        val key = k("onnowtv-continue-watching-v1")
        val arr = runCatching { JSONArray(data.optString(key, "[]")) }.getOrDefault(JSONArray())
        val keep = JSONArray()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { if (it.optString("id") != cwId) keep.put(it) }
        val done = dur > 0 && pos > dur * 0.92
        if (dur > 0 && (done || dur - pos <= 60_000) && !isWatched(cwId)) { watched += v2Id(cwId); data.put(k(WATCHED), JSONArray(watched.toList()).toString()); dirty += k(WATCHED) }
        if (!done) keep.put(JSONObject().put("id", cwId).put("type", m.t.type).put("title", m.t.name).put("episodeLabel", label).put("backdrop", m.t.backdrop.ifEmpty { m.t.poster }).put("poster", m.t.poster)
            .put("synopsis", m.t.synopsis).put("year", m.t.year).put("rating", m.t.rating).put("runtime", m.runtime).put("genres", JSONArray(m.genres))
            .put("positionMs", pos).put("durationMs", dur).put("updatedAt", System.currentTimeMillis()).put("route", "/title/${m.t.type}/${m.t.id}"))
        data.put(key, keep.toString()); dirty += key
        readProfile(); push()
    }

    fun forget(e: CwEntry) {
        val key = k("onnowtv-continue-watching-v1")
        val arr = runCatching { JSONArray(data.optString(key, "[]")) }.getOrDefault(JSONArray())
        val keep = JSONArray()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { if (it.optString("id").substringBefore(":") != e.imdb) keep.put(it) }
        data.put(key, keep.toString()); dirty += key; readProfile(); push()
    }

    fun resumeFor(id: String): CwEntry? = cw.firstOrNull { it.id == id || it.imdb == id }

    /**
     * Where to pick this film or episode up from. The Continue Watching row keeps one entry per show, so an earlier episode
     * is looked up in the full saved list and in what the player last wrote on this box; the newer of the two wins.
     */
    fun positionFor(ctx: Context, id: String): Long {
        val c = runCatching { JSONArray(data.optString(k("onnowtv-continue-watching-v1"), "[]")) }.getOrDefault(JSONArray())
        val cloud = (0 until c.length()).mapNotNull { c.optJSONObject(it) }.filter { it.optString("id") == id }.maxByOrNull { it.optLong("updatedAt") }
        val local = runCatching { JSONObject(ctx.getSharedPreferences("onnowtv_progress", Context.MODE_PRIVATE).getString(id, null) ?: "") }.getOrNull()
        val o = listOfNotNull(cloud, local).maxByOrNull { it.optLong("updatedAt") } ?: return 0L
        val pos = o.optLong("positionMs"); val dur = o.optLong("durationMs")
        return if (dur > 0 && pos > dur * 0.92) 0L else pos
    }

    private fun listKey() = "onnowtv-profiles-v1$suffix"
    private fun rawProfiles(): JSONArray = runCatching { JSONArray(data.optString(listKey(), "").ifEmpty { data.optString("onnowtv-profiles-v1", "[]") }) }.getOrDefault(JSONArray())

    /** Change a profile's name, picture or PIN (an empty PIN removes it), in V2's own list. */
    fun updateProfile(id: String, name: String? = null, avatarId: String? = null, pin: String? = null) {
        val arr = rawProfiles()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.takeIf { it.optString("id") == id }?.let { o -> name?.let { o.put("name", it.ifBlank { "Profile" }) }; avatarId?.let { o.put("avatarId", it) }; pin?.let { o.put("pin", it) } }
        data.put(listKey(), arr.toString()); dirty += listKey()
        val i = profiles.indexOfFirst { it.id == id }
        if (i >= 0) { val o = profiles[i]; val n = o.copy(name = name?.ifBlank { "Profile" } ?: o.name, avatarId = avatarId ?: o.avatarId, pin = pin ?: o.pin); profiles[i] = n; if (profile?.id == id) profile = n }
        push()
    }

    /** Remove a profile from the account, as V2 does. */
    fun deleteProfile(id: String) {
        val arr = rawProfiles(); val keep = JSONArray()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { if (it.optString("id") != id) keep.put(it) }
        data.put(listKey(), keep.toString()); dirty += listKey()
        profiles.removeAll { it.id == id }
        if (profile?.id == id) { profile = null; cw.clear(); myList.clear(); watched.clear() }
        if (profiles.isEmpty()) profiles += Profile("global", Account.user.ifEmpty { "Me" }, false)
        push()
    }

    /** Goes up whenever a profile's genres change, so Home rebuilds its For You row. */
    var tasteVersion by mutableStateOf(0)
    fun genresOf(id: String): Pair<List<Int>, List<Int>> {
        val o = runCatching { JSONObject(data.optString("onnowtv-viewing-style-v1:$id", "{}")) }.getOrDefault(JSONObject())
        fun l(key: String): List<Int> = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList()
        return l("movieGenres") to l("tvGenres")
    }
    /** The profile's colour theme (V2's id; empty = this app's own look). */
    fun themeOf(id: String) = data.optString("onnowtv-theme:$id", "")
    fun setTheme(id: String, theme: String) { val key = "onnowtv-theme:$id"; data.put(key, theme); dirty += key; if (profile?.id == id) Theme.id = theme; push() }
    /** Call when leaving profile set-up, so a theme that was only being tried on is put back. */
    fun applyTheme() { Theme.id = profile?.let { themeOf(it.id) }.orEmpty() }
    /** The films and shows a profile ticked while choosing genres. */
    fun itemsOf(id: String): List<JSONObject> = runCatching { JSONObject(data.optString("onnowtv-viewing-style-v1:$id", "{}")) }.getOrDefault(JSONObject()).optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()
    fun setGenres(id: String, movie: List<Int>, tv: List<Int>, items: List<JSONObject>? = null) {
        val key = "onnowtv-viewing-style-v1:$id"
        val o = runCatching { JSONObject(data.optString(key, "{}")) }.getOrDefault(JSONObject())
        o.put("movieGenres", JSONArray(movie)).put("tvGenres", JSONArray(tv)); if (items != null) o.put("items", JSONArray(items)) else if (!o.has("items")) o.put("items", JSONArray())
        data.put(key, o.toString()); dirty += key; push(); tasteVersion++
    }
    fun autoplayOf(id: String) = data.optString("onnowtv-autoplay-1080p:$id", "1") != "0"
    fun setAutoplay(id: String, on: Boolean) { val key = "onnowtv-autoplay-1080p:$id"; data.put(key, if (on) "1" else "0"); dirty += key; autoplayVersion++; push() }

    /** Goes up whenever the Home rows are rearranged, so Home lays itself out again. */
    var rowsVersion by mutableStateOf(0)
    private const val ROWS = "onnowtv-movies-home-rows-v1"
    /** This profile's Home rows: the order they were put in, and the ones hidden. */
    fun homeRowPrefs(): Pair<List<String>, Set<String>> {
        val o = runCatching { JSONObject(data.optString(k(ROWS), "{}")) }.getOrDefault(JSONObject())
        return ids(o.optJSONArray("order")?.toString() ?: "[]") to ids(o.optJSONArray("hidden")?.toString() ?: "[]").toSet()
    }
    private fun writeRows(order: List<String>, hidden: Collection<String>, custom: List<CustomRow>) {
        val key = k(ROWS)
        data.put(key, JSONObject().put("order", JSONArray(order)).put("hidden", JSONArray(hidden.toList())).put("custom", JSONArray(custom.map { JSONObject().put("id", it.id).put("label", it.label).put("query", it.query) })).toString())
        dirty += key; rowsVersion++; push()
    }
    fun setHomeRowPrefs(order: List<String>, hidden: Set<String>) = writeRows(order, hidden, customRows())
    /** The usual order again; rows the viewer made themselves are kept. */
    fun resetHomeRows() = writeRows(emptyList(), emptyList(), customRows())
    /** Rows the viewer made by typing what they want (as V2's "Your category"). */
    fun customRows(): List<CustomRow> {
        val a = runCatching { JSONObject(data.optString(k(ROWS), "{}")).optJSONArray("custom") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("id").startsWith("custom:") && it.optString("query").isNotEmpty() }.map { CustomRow(it.optString("id"), it.optString("label"), it.optString("query")) }
    }
    fun addCustomRow(text: String): CustomRow? {
        val q = text.trim().replace(Regex("\\s+"), " ").take(60)
        val slug = q.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        if (q.length < 2 || slug.isEmpty()) return null
        val all = customRows()
        if (all.any { it.id == "custom:$slug" } || all.size >= 12) return null
        val row = CustomRow("custom:$slug", q.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }, q)
        val (o, h) = homeRowPrefs()
        writeRows(if (o.isEmpty()) o else o + row.id, h, all + row)
        return row
    }
    fun removeCustomRow(id: String) { val (o, h) = homeRowPrefs(); writeRows(o - id, h - id, customRows().filter { it.id != id }) }
    fun <T> arrange(all: List<T>, id: (T) -> String): List<T> {
        val (order, hidden) = homeRowPrefs()
        val pos = order.withIndex().associate { it.value to it.index }
        return all.withIndex().filter { id(it.value) !in hidden }.sortedBy { pos[id(it.value)] ?: (1000 + it.index) }.map { it.value }.ifEmpty { all }
    }

    private val NOT_SAVED = listOf("onnowtv-livecache-", "onnowtv-channelcache-", "onnowtv-xmltv-", "onnowtv-bootcache-", "vesper-tmdb-", "vesper-recent-", "vesper-poster-", "vesper-backdrop-", "vesper-party-breadcrumbs")
    private fun kept(key: String) = (key.startsWith("onnowtv-") || key.startsWith("vesper-")) && NOT_SAVED.none { key.startsWith(it) }
    private val ACCOUNT_KEYS = listOf("onnowtv-profiles-v1", "onnowtv-active-profile-v1", "onnowtv-kids-config-v1")
    private fun text(v: Any?): String? = if (v == null || v == JSONObject.NULL) null else v as? String ?: v.toString()
    private fun accountValue(p: JSONObject, base: String): String? = text(p.opt("$base$suffix")) ?: text(p.opt(base)) ?: p.keys().asSequence().firstOrNull { it.startsWith("$base:") }?.let { text(p.opt(it)) }

    /** Everything a V2 backup holds: the same keys, in the same form. */
    fun backupPayload(): JSONObject = JSONObject().also { o -> data.keys().forEach { key -> if (kept(key)) o.put(key, data.optString(key)) } }
    fun profilesIn(p: JSONObject): Int = runCatching { JSONArray(accountValue(p, "onnowtv-profiles-v1") ?: "[]").length() }.getOrDefault(0)

    /** Put a backup in place of what the account holds, as V2 does, and go back to choosing a profile. */
    fun restore(p: JSONObject) {
        for (key in p.keys().asSequence().toList()) { if (!kept(key)) continue; val v = text(p.opt(key)) ?: continue; data.put(key, v); dirty += key }
        // A backup made under another sign-in still shows its profiles here.
        for (base in ACCOUNT_KEYS) { val v = accountValue(p, base) ?: continue; data.put("$base$suffix", v); data.put(base, v); dirty += "$base$suffix"; dirty += base }
        readProfiles(); profile = null; cw.clear(); myList.clear(); watched.clear(); rowsVersion++
        push()
    }

    /** Merge into the newest cloud copy so changes made in V2 meanwhile are kept. */
    private fun push() {
        pushJob?.cancel()
        pushJob = MainScope().launch {
            delay(2000)
            val keys = dirty.toList()
            val fresh = runCatching { Net.get("/api/vesper/sync/pull", auth = true).optJSONObject("data") }.getOrNull() ?: JSONObject()
            // Watched marks only ever add up: keep what another box marked meanwhile.
            for (kk in keys) fresh.put(kk, if (kk.startsWith(WATCHED)) JSONArray((ids(fresh.optString(kk, "[]")) + ids(data.optString(kk, "[]"))).distinct()).toString() else data.optString(kk))
            val (code, _) = runCatching { Net.post("/api/vesper/sync/push", JSONObject().put("data", fresh).put("client_updated_at", System.currentTimeMillis()), auth = true) }.getOrDefault(0 to JSONObject())
            if (code == 200) { dirty.removeAll(keys.toSet()); data = fresh; val all = ids(data.optString(k(WATCHED), "[]")); watched += all.filter { it !in watched } }
        }
    }
}
