package tv.rebornplay

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * ON NOW TV V2: brings the account's existing profiles, My Library and Continue Watching down from the V2 cloud
 * the first time the account signs in on this box. Read-only: nothing is ever written back, so the saved data
 * the older app uses can't be damaged from here.
 */
object Cloud {
    private fun p(ctx: Context) = ctx.getSharedPreferences("v2_cloud", Context.MODE_PRIVATE)
    private fun str(o: JSONObject, k: String): String? = o.optString(k).takeIf { it.isNotBlank() && it != "null" }

    fun onceWorked(user: String, pass: String): Long? = null
    suspend fun remember(ctx: Context) {}
    suspend fun forget(ctx: Context) {}
    suspend fun recall(ctx: Context): Pair<String, String>? = null
    fun pushIfChanged(ctx: Context) {}

    suspend fun pull(ctx: Context) = withContext(Dispatchers.IO) {
        val user = Gorilla.user(ctx).trim(); if (user.isBlank()) return@withContext
        // Profiles and lists left on the box by a different login never leak into this one.
        val owner = p(ctx).getString("owner", null)
        if (owner != null && owner != user.lowercase()) {
            listOf("reborn_profiles", "reborn_library", "reborn_cw", "reborn_notify", "reborn_actors", "reborn_sets", "onnowtv_progress").forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
            p(ctx).edit().clear().apply()
        }
        p(ctx).edit().putString("owner", user.lowercase()).apply()
        val flag = "imported:" + user.lowercase()
        if (p(ctx).getBoolean(flag, false)) return@withContext
        val r = runCatching { JSONObject(RebornApi.raw("/api/vesper/sync/pull", Gorilla.token())) }.onFailure { Log.w("OnNowV2", "cloud pull: ${it.message}") }.getOrNull() ?: return@withContext
        if (r.optBoolean("found")) r.optJSONObject("data")?.let { d -> runCatching { import(ctx, d, user) }.onFailure { Log.w("OnNowV2", "cloud import: ${it.message}") } }
        p(ctx).edit().putBoolean(flag, true).apply()
    }

    private fun import(ctx: Context, d: JSONObject, user: String) {
        val key = listOf("onnowtv-profiles-v1:$user", "onnowtv-profiles-v1:${user.lowercase()}", "onnowtv-profiles-v1").firstOrNull { d.has(it) }
            ?: d.keys().asSequence().firstOrNull { it.startsWith("onnowtv-profiles-v1") } ?: return
        val profiles = Profiles.parse(d.optString(key))
        if (profiles.isEmpty()) return
        if (Profiles.all(ctx).isEmpty()) Profiles.save(ctx, profiles)
        val lib = ctx.getSharedPreferences("reborn_library", Context.MODE_PRIVATE)
        val cw = ctx.getSharedPreferences("reborn_cw", Context.MODE_PRIVATE)
        val progress = ctx.getSharedPreferences("onnowtv_progress", Context.MODE_PRIVATE)
        profiles.forEach { pr ->
            runCatching {
                val fav = JSONObject(d.optString("vesper-library:${pr.id}", "{}")).optJSONObject("favorites") ?: JSONObject()
                val list = JSONArray()
                fav.keys().forEach { id ->
                    val f = fav.optJSONObject(id) ?: return@forEach; val m = f.optJSONObject("meta") ?: JSONObject()
                    list.put(JSONObject().put("id", id).put("type", f.optString("type", "movie")).put("name", m.optString("name", m.optString("title"))).put("poster", str(m, "poster")).put("year", str(m, "year")))
                }
                if (list.length() > 0 && !lib.contains("list:${pr.id}")) lib.edit().putString("list:${pr.id}", list.toString()).apply()
            }
            runCatching {
                val src = JSONArray(d.optString("onnowtv-continue-watching-v1:${pr.id}", "[]"))
                val out = JSONArray(); val pe = progress.edit()
                for (i in 0 until src.length()) {
                    val e = src.getJSONObject(i); val id = str(e, "id") ?: continue
                    if (!id.startsWith("tt")) continue
                    val series = e.optString("type") == "series" || id.contains(':')
                    val parts = id.split(":")
                    val label = if (series && parts.size >= 3) "S${parts[1]} E${parts[2]}" else ""
                    out.put(JSONObject().put("cwId", id).put("itemId", parts[0]).put("type", if (series) "series" else "movie").put("name", e.optString("title").substringBefore(" · "))
                        .put("poster", str(e, "poster")).put("background", str(e, "backdrop")).put("year", str(e, "year")).put("rating", str(e, "rating")).put("label", label)
                        .put("url", if (series) "v2://series/$id" else "v2://movie/$id").put("updatedAt", e.optLong("updatedAt")))
                    if (!progress.contains(id)) pe.putString(id, JSONObject().put("positionMs", e.optLong("positionMs")).put("durationMs", e.optLong("durationMs")).toString())
                }
                if (out.length() > 0 && !cw.contains("cw:${pr.id}")) { cw.edit().putString("cw:${pr.id}", out.toString()).apply(); pe.apply() }
            }
        }
    }
}
