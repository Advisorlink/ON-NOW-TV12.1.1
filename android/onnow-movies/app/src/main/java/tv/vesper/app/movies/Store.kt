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

data class Profile(val id: String, val name: String, val kids: Boolean)
data class CwEntry(val id: String, val type: String, val title: String, val label: String, val backdrop: String, val poster: String, val positionMs: Long, val durationMs: Long, val updatedAt: Long, val raw: JSONObject) {
    val imdb get() = id.substringBefore(":")
    val progress get() = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
}

/**
 * Profiles, Continue Watching and My List, shared with ON NOW TV V2 through the account's cloud copy
 * (the same keys the V2 app keeps: one namespace per profile).
 */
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

    fun reset() { ready = false; profiles.clear(); profile = null; cw.clear(); myList.clear(); data = JSONObject() }

    suspend fun load(ctx: Context) {
        app = ctx.applicationContext
        val d = runCatching { Net.get("/api/vesper/sync/pull", auth = true) }.getOrNull()
        data = d?.optJSONObject("data") ?: JSONObject()
        val raw = data.optString("onnowtv-profiles-v1$suffix", "").ifEmpty { data.optString("onnowtv-profiles-v1", "[]") }
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        profiles.clear()
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { profiles += Profile(it.optString("id"), it.optString("name", "Profile"), it.optBoolean("kids", false)) }
        if (profiles.isEmpty()) profiles += Profile("global", Account.user.ifEmpty { "Me" }, false)
        val last = app.getSharedPreferences("movies_account", Context.MODE_PRIVATE).getString("profile", null)
        profile = profiles.firstOrNull { it.id == last }?.takeIf { profiles.size > 1 } ?: if (profiles.size == 1) profiles.first() else null
        if (profile != null) readProfile()
        ready = true
    }

    fun choose(p: Profile) {
        profile = p
        app.getSharedPreferences("movies_account", Context.MODE_PRIVATE).edit().putString("profile", p.id).apply()
        data.put("onnowtv-active-profile-v1$suffix", p.id); dirty += "onnowtv-active-profile-v1$suffix"
        readProfile()
    }

    private fun readProfile() {
        cw.clear(); myList.clear(); watched.clear()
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
    }

    private fun cwOf(o: JSONObject) = CwEntry(o.optString("id"), o.optString("type", "movie"), o.optString("title"), o.optString("episodeLabel"), o.optString("backdrop"), o.optString("poster"), o.optLong("positionMs"), o.optLong("durationMs"), o.optLong("updatedAt"), o)

    fun inList(id: String) = myList.any { it.id == id }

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
        data.put(key, lib.toString()); dirty += key; push()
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
