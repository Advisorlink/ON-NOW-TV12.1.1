package tv.vesper.app.movies

import org.json.JSONArray
import org.json.JSONObject

/** A streaming service, studio or box set (same lists and order as V2). */
class Hub(val kind: String, val slug: String, val name: String, val region: String = "US", val moviesOnly: Boolean = false)
class CastMember(val id: String, val name: String, val role: String, val photo: String)
class PersonInfo(val name: String, val photo: String, val bio: String, val facts: String, val titles: List<Title>)

private fun n(slug: String, name: String, region: String = "US") = Hub("networks", slug, name, region)
val NETWORKS = listOf(
    n("netflix", "Netflix"), n("apple-tv", "Apple TV+"), n("disney-plus", "Disney+"), n("prime-video", "Prime Video"), n("hulu", "Hulu"), n("hbo", "Max"),
    n("paramount-plus", "Paramount+", "AU"), n("binge", "Binge", "AU"), n("stan", "Stan", "AU"), n("hayu", "Hayu", "AU"), n("peacock", "Peacock"), n("crunchyroll", "Crunchyroll"),
    n("britbox", "BritBox", "AU"), n("foxtel-now", "Foxtel Now", "AU"), n("abc-iview", "ABC iview", "AU"), n("sbs-on-demand", "SBS On Demand", "AU"), n("9now", "9Now", "AU"),
    n("7plus", "7plus", "AU"), n("10-play", "10 Play", "AU"), n("shudder", "Shudder", "AU"),
)
val STUDIOS = listOf("marvel" to "Marvel", "dc" to "DC", "disney" to "Disney", "pixar" to "Pixar").map { Hub("collections", it.first, it.second) }
val BOX_SETS = listOf(
    "mcu-timeline" to "Marvel Cinematic Universe", "star-wars" to "Star Wars", "wizarding-world" to "Wizarding World", "middle-earth" to "Middle-earth", "james-bond" to "James Bond",
    "fast-furious" to "Fast & Furious", "jurassic" to "Jurassic", "mission-impossible" to "Mission: Impossible", "john-wick" to "John Wick", "spider-man" to "Spider-Man", "batman" to "Batman",
    "avengers" to "Avengers", "x-men" to "X-Men", "deadpool" to "Deadpool", "transformers" to "Transformers", "indiana-jones" to "Indiana Jones", "pirates" to "Pirates of the Caribbean",
    "toy-story" to "Toy Story", "shrek" to "Shrek", "despicable-me" to "Despicable Me", "matrix" to "The Matrix", "rocky" to "Rocky & Creed", "alien" to "Alien", "terminator" to "Terminator",
    "hunger-games" to "The Hunger Games", "twilight" to "Twilight", "godzilla" to "MonsterVerse", "star-trek" to "Star Trek", "mad-max" to "Mad Max", "back-to-the-future" to "Back to the Future",
).map { Hub("collections", it.first, it.second, moviesOnly = it.first != "star-wars") }

private fun JSONObject.str(k: String) = optString(k, "").let { if (it == "null") "" else it }
private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/** The TMDB-backed lists V2 uses: networks, studios, upcoming, cast, more like this, people. */
object Tmdb {
    private fun title(o: JSONObject, typeKey: String = "type"): Title? {
        val id = o.optLong("tmdb_id")
        if (id <= 0 || o.str("poster").isEmpty()) return null
        val type = if (o.str(typeKey) == "tv" || o.str(typeKey) == "series") "series" else "movie"
        val imdb = o.str("imdb_id")
        val rating = o.optDouble("rating", 0.0).takeIf { it > 0 }?.let { "%.1f".format(it) } ?: ""
        return Title(if (imdb.startsWith("tt")) imdb else "tmdb:$type:$id", type, o.str("title"), o.str("poster"), o.str("backdrop"), o.str("year"), rating, o.str("synopsis").ifEmpty { o.str("overview") }, id.toString())
    }

    /** One page of a network or collection, and how many pages there are. */
    suspend fun brand(b: Hub, type: String, page: Int): Pair<List<Title>, Int> {
        val d = Net.get("/api/${b.kind}/${b.slug}?type=$type&page=$page&region=${b.region}").optJSONObject("data") ?: JSONObject()
        return d.optJSONArray("results").objs().mapNotNull { title(it) } to d.optInt("total_pages", 1)
    }

    /** slug -> (wide picture, logo) for studios and box sets. */
    suspend fun collectionArt(): Map<String, Pair<String, String>> {
        val d = Net.get("/api/collections/logos").optJSONObject("data") ?: return emptyMap()
        return d.keys().asSequence().associateWith { k -> d.optJSONObject(k).let { (it?.str("backdrop") ?: "") to (it?.str("logo") ?: "") } }
    }

    suspend fun upcoming(): List<Title> = Net.get("/api/tmdb/upcoming-movies?limit=18&days=60").optJSONArray("data").objs().mapNotNull { o ->
        title(o)?.let { t -> o.str("release_date").takeIf { it.length >= 10 }?.let { t.copy(year = "In cinemas ${it.substring(8, 10)}/${it.substring(5, 7)}") } ?: t }
    }

    suspend fun idFor(t: Title): String {
        if (t.tmdb.isNotEmpty()) return t.tmdb
        if (!t.id.startsWith("tt")) return ""
        return Net.get("/api/tmdb/find-by-imdb/${t.id}").optLong("tmdb_id").takeIf { it > 0 }?.toString() ?: ""
    }
    private fun kind(t: Title) = if (t.type == "series") "tv" else "movie"

    suspend fun cast(t: Title): List<CastMember> {
        val id = idFor(t).ifEmpty { return emptyList() }
        return (Net.get("/api/tmdb/credits/${kind(t)}/$id").optJSONObject("data")?.optJSONArray("cast")).objs().map { CastMember(it.optLong("id").toString(), it.str("name"), it.str("character"), it.str("profile")) }.filter { it.name.isNotEmpty() }
    }

    suspend fun similar(t: Title): List<Title> {
        val id = idFor(t).ifEmpty { return emptyList() }
        return (Net.get("/api/tmdb/recommendations/${kind(t)}/$id").optJSONObject("data")?.optJSONArray("results")).objs().mapNotNull { title(it, "media_type") }
    }

    suspend fun person(id: String): PersonInfo {
        val d = Net.get("/api/tmdb/person/$id").optJSONObject("data") ?: error("no person")
        val facts = listOf(d.str("known_for_department"), d.str("age").takeIf { it.isNotEmpty() && d.str("deathday").isEmpty() }?.let { "Age $it" } ?: "", d.str("place_of_birth")).filter { it.isNotEmpty() }.joinToString("  ·  ")
        return PersonInfo(d.str("name"), d.str("profile"), d.str("biography"), facts, d.optJSONArray("filmography").objs().mapNotNull { title(it, "media_type") }.distinctBy { it.id })
    }
}
