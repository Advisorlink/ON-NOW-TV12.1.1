package tv.vesper.app.movies

import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject

/** A streaming service, studio or box set (same lists and order as V2). */
class Hub(val kind: String, val slug: String, val name: String, val region: String = "US", val moviesOnly: Boolean = false)
class Art(val backdrop: String, val logo: String, val treatment: String)
/** One titled row of covers on a rails page (Anime, a box set). */
class Rail(val title: String, val kicker: String, val items: List<Title>)
class CastMember(val id: String, val name: String, val role: String, val photo: String)
class PersonInfo(val name: String, val photo: String, val bio: String, val facts: String, val titles: List<Title>, val age: String = "", val place: String = "")

private fun n(slug: String, name: String, region: String = "US") = Hub("networks", slug, name, region)
val NETWORKS = listOf(
    n("netflix", "Netflix"), n("apple-tv", "Apple TV+"), n("disney-plus", "Disney+"), n("prime-video", "Prime Video"), n("hulu", "Hulu"), n("hbo", "Max"),
    n("paramount-plus", "Paramount+", "AU"), n("binge", "Binge", "AU"), n("stan", "Stan", "AU"), n("hayu", "Hayu", "AU"), n("peacock", "Peacock"), n("crunchyroll", "Crunchyroll"),
    n("britbox", "BritBox", "AU"), n("foxtel-now", "Foxtel Now", "AU"), n("abc-iview", "ABC iview", "AU"), n("sbs-on-demand", "SBS On Demand", "AU"), n("9now", "9Now", "AU"),
    n("7plus", "7plus", "AU"), n("10-play", "10 Play", "AU"), n("shudder", "Shudder", "AU"),
)
val STUDIOS = listOf(
    "marvel" to "Marvel",
    "dc" to "DC",
    "disney" to "Disney",
    "pixar" to "Pixar",
    "dreamworks" to "DreamWorks",
    "illumination" to "Illumination",
    "ghibli" to "Studio Ghibli",
    "warner-bros" to "Warner Bros.",
    "universal" to "Universal",
    "paramount" to "Paramount",
    "20th-century" to "20th Century",
    "a24" to "A24",
    "blumhouse" to "Blumhouse",
    "legendary" to "Legendary",
    "lionsgate" to "Lionsgate",
    "lucasfilm" to "Lucasfilm",
    "sony-pictures" to "Sony Pictures",
    "columbia" to "Columbia Pictures",
    "mgm" to "MGM",
    "new-line" to "New Line Cinema",
    "amblin" to "Amblin",
    "focus-features" to "Focus Features",
    "searchlight" to "Searchlight",
    "miramax" to "Miramax",
    "aardman" to "Aardman",
    "laika" to "LAIKA",
    "disney-animation" to "Walt Disney Animation",
    "sony-animation" to "Sony Pictures Animation",
    "bad-robot" to "Bad Robot",
    "working-title" to "Working Title",
    "village-roadshow" to "Village Roadshow",
    "touchstone" to "Touchstone",
    "hbo" to "HBO",
    "netflix-studios" to "Netflix",
    "amazon-studios" to "Amazon Studios",
    "apple-studios" to "Apple Studios",
    "studiocanal" to "StudioCanal",
    "gaumont" to "Gaumont",
    "toho" to "TOHO",
    "bbc-film" to "BBC Film",
    "neon" to "NEON",
    "plan-b" to "Plan B",
    "skydance" to "Skydance",
    "syncopy" to "Syncopy",
    "bruckheimer" to "Jerry Bruckheimer Films",
    "apatow" to "Apatow Productions",
    "ghost-house" to "Ghost House Pictures",
).map { Hub("collections", it.first, it.second) }
val BOX_SETS = listOf(
    Triple("mcu-timeline", "Marvel Cinematic Universe", true),
    Triple("star-wars", "Star Wars", false),
    Triple("wizarding-world", "Wizarding World", true),
    Triple("middle-earth", "Middle-earth", true),
    Triple("james-bond", "James Bond", true),
    Triple("fast-furious", "Fast & Furious", true),
    Triple("jurassic", "Jurassic", true),
    Triple("mission-impossible", "Mission: Impossible", true),
    Triple("john-wick", "John Wick", true),
    Triple("spider-man", "Spider-Man", true),
    Triple("batman", "Batman", true),
    Triple("avengers", "Avengers", true),
    Triple("x-men", "X-Men", true),
    Triple("deadpool", "Deadpool", true),
    Triple("transformers", "Transformers", true),
    Triple("indiana-jones", "Indiana Jones", true),
    Triple("pirates", "Pirates of the Caribbean", true),
    Triple("toy-story", "Toy Story", true),
    Triple("shrek", "Shrek", true),
    Triple("despicable-me", "Despicable Me", true),
    Triple("matrix", "The Matrix", true),
    Triple("rocky", "Rocky & Creed", true),
    Triple("alien", "Alien", true),
    Triple("terminator", "Terminator", true),
    Triple("hunger-games", "The Hunger Games", true),
    Triple("twilight", "Twilight", true),
    Triple("godzilla", "MonsterVerse", true),
    Triple("star-trek", "Star Trek", true),
    Triple("mad-max", "Mad Max", true),
    Triple("back-to-the-future", "Back to the Future", true),
    Triple("bourne", "Bourne", true),
    Triple("die-hard", "Die Hard", true),
    Triple("oceans", "Ocean's", true),
    Triple("conjuring", "The Conjuring", true),
    Triple("scream", "Scream", true),
    Triple("planet-of-the-apes", "Planet of the Apes", true),
    Triple("ice-age", "Ice Age", true),
    Triple("kung-fu-panda", "Kung Fu Panda", true),
    Triple("httyd", "How to Train Your Dragon", true),
    Triple("iron-man", "Iron Man", true),
    Triple("thor", "Thor", true),
    Triple("captain-america", "Captain America", true),
    Triple("guardians", "Guardians of the Galaxy", true),
    Triple("ant-man", "Ant-Man", true),
    Triple("doctor-strange", "Doctor Strange", true),
    Triple("wolverine", "The Wolverine", true),
    Triple("venom", "Venom", true),
    Triple("fantastic-four", "Fantastic Four", true),
    Triple("superman", "Superman", true),
    Triple("wonder-woman", "Wonder Woman", true),
    Triple("avatar", "Avatar", true),
    Triple("dune", "Dune", true),
    Triple("blade-runner", "Blade Runner", true),
    Triple("men-in-black", "Men in Black", true),
    Triple("ghostbusters", "Ghostbusters", true),
    Triple("predator", "Predator", true),
    Triple("riddick", "Riddick", true),
    Triple("pacific-rim", "Pacific Rim", true),
    Triple("jumanji", "Jumanji", true),
    Triple("sonic", "Sonic the Hedgehog", true),
    Triple("kingsman", "Kingsman", true),
    Triple("sherlock-holmes", "Sherlock Holmes", true),
    Triple("jack-reacher", "Jack Reacher", true),
    Triple("expendables", "The Expendables", true),
    Triple("rambo", "Rambo", true),
    Triple("lethal-weapon", "Lethal Weapon", true),
    Triple("bad-boys", "Bad Boys", true),
    Triple("rush-hour", "Rush Hour", true),
    Triple("beverly-hills-cop", "Beverly Hills Cop", true),
    Triple("national-treasure", "National Treasure", true),
    Triple("the-mummy", "The Mummy", true),
    Triple("robert-langdon", "The Da Vinci Code", true),
    Triple("kill-bill", "Kill Bill", true),
    Triple("godfather", "The Godfather", true),
    Triple("karate-kid", "The Karate Kid", true),
    Triple("blade", "Blade", true),
    Triple("underworld", "Underworld", true),
    Triple("resident-evil", "Resident Evil", true),
    Triple("divergent", "Divergent", true),
    Triple("maze-runner", "The Maze Runner", true),
    Triple("narnia", "The Chronicles of Narnia", true),
    Triple("fifty-shades", "Fifty Shades", true),
    Triple("saw", "Saw", true),
    Triple("halloween", "Halloween", true),
    Triple("friday-13th", "Friday the 13th", true),
    Triple("elm-street", "A Nightmare on Elm Street", true),
    Triple("chucky", "Child's Play", true),
    Triple("evil-dead", "Evil Dead", true),
    Triple("hellraiser", "Hellraiser", true),
    Triple("final-destination", "Final Destination", true),
    Triple("paranormal-activity", "Paranormal Activity", true),
    Triple("insidious", "Insidious", true),
    Triple("the-purge", "The Purge", true),
    Triple("scary-movie", "Scary Movie", true),
    Triple("hangover", "The Hangover", true),
    Triple("american-pie", "American Pie", true),
    Triple("meet-the-parents", "Meet the Parents", true),
    Triple("austin-powers", "Austin Powers", true),
    Triple("ace-ventura", "Ace Ventura", true),
    Triple("home-alone", "Home Alone", true),
    Triple("night-at-the-museum", "Night at the Museum", true),
    Triple("cars", "Cars", true),
    Triple("frozen", "Frozen", true),
    Triple("incredibles", "The Incredibles", true),
    Triple("finding-nemo", "Finding Nemo", true),
    Triple("monsters-inc", "Monsters, Inc.", true),
    Triple("wreck-it-ralph", "Wreck-It Ralph", true),
    Triple("madagascar", "Madagascar", true),
    Triple("hotel-transylvania", "Hotel Transylvania", true),
    Triple("secret-life-of-pets", "The Secret Life of Pets", true),
    Triple("lego-movie", "The LEGO Movie", true),
    Triple("scooby-doo", "Scooby-Doo", true),
    Triple("rio", "Rio", true),
).map { Hub("collections", it.first, it.second, moviesOnly = it.third) }

private fun JSONObject.str(k: String) = optString(k, "").let { if (it == "null") "" else it }
/** Some lists come wrapped in "data", others at the top level. */
private fun body(j: JSONObject): JSONObject = j.optJSONObject("data") ?: j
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

    /** V2's Anime page: the same rows, in the same order. */
    suspend fun anime(): List<Rail> = Net.get("/api/tmdb/anime?limit=40").optJSONArray("rails").objs().map { r ->
        Rail(r.str("title"), r.str("eyebrow").substringAfter("· ").ifEmpty { "Anime" }, r.optJSONArray("data").objs().mapNotNull { title(it) }.distinctBy { it.id })
    }.filter { it.items.isNotEmpty() }

    /** A box set as V2 shows it: every film in the order the server lists them (story order), then its TV shows. */
    suspend fun boxSet(b: Hub): List<Rail> {
        suspend fun all(type: String, max: Int): List<Title> {
            val out = mutableListOf<Title>(); var page = 1; var pages = 1
            while (page <= pages && page <= max) { val (list, total) = brand(b, type, page); out += list; pages = total; page++ }
            return out.distinctBy { it.id }
        }
        val set = BOX_SETS.any { it.slug == b.slug }
        val films = all("movie", if (set) 6 else 5)
        val shows = if (b.moviesOnly) emptyList() else runCatching { all("tv", 3) }.getOrDefault(emptyList())
        return listOfNotNull(Rail(if (set) "${b.name} · Films in order" else "${b.name} · Movies", "${films.size} films", films).takeIf { films.isNotEmpty() }, Rail("${b.name} · TV Shows", "${shows.size} shows", shows).takeIf { shows.isNotEmpty() })
    }

    /** slug -> wide picture, logo and how V2 treats the logo ("invert" turns a black mark white) for studios and box sets. */
    suspend fun collectionArt(): Map<String, Art> {
        val d = Net.get("/api/collections/logos").optJSONObject("data") ?: return emptyMap()
        return d.keys().asSequence().associateWith { k -> d.optJSONObject(k).let { Art(it?.str("backdrop") ?: "", it?.str("logo") ?: "", it?.str("logo_treatment") ?: "") } }
    }

    /** V2's For You list: popular films and shows in the genres a profile picked. */
    suspend fun forYou(movie: List<Int>, tv: List<Int>): List<Title> =
        Net.get("/api/tmdb/for-you?movie_genres=${movie.joinToString(",")}&tv_genres=${tv.joinToString(",")}&limit=40").optJSONArray("data").objs().mapNotNull { title(it) }.distinctBy { it.id }

    /** V2's own shelves: In Cinema (-4), Christmas (-3) and Hallmark (-7, three pages deep, as V2 loads it). */
    suspend fun special(id: Int): List<Title> = kotlinx.coroutines.coroutineScope {
        (if (id == -7) listOf(1, 2, 3) else listOf(1)).map { p -> async { runCatching { Net.get("/api/tmdb/by-genres/movie?genre_ids=$id&limit=100&page=$p").optJSONArray("data").objs() }.getOrNull() } }
            .map { it.await() }.also { if (it.all { l -> l == null }) error("offline") }.flatMap { it.orEmpty() }.mapNotNull { title(it) }.distinctBy { it.tmdb }
    }

    /** A row the viewer typed for themselves: the server turns the words into genres, keywords or people and finds the titles. */
    suspend fun customRow(q: String): List<Title> = Net.get("/api/tmdb/custom-row?q=" + java.net.URLEncoder.encode(q, "UTF-8") + "&limit=40").optJSONArray("data").objs().mapNotNull { title(it) }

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
        return body(Net.get("/api/tmdb/credits/${kind(t)}/$id")).optJSONArray("cast").objs().map { CastMember(it.optLong("id").toString(), it.str("name"), it.str("character"), it.str("profile")) }.filter { it.name.isNotEmpty() }
    }

    suspend fun similar(t: Title): List<Title> {
        val id = idFor(t).ifEmpty { return emptyList() }
        return body(Net.get("/api/tmdb/recommendations/${kind(t)}/$id")).optJSONArray("results").objs().mapNotNull { title(it, "media_type") }
    }

    private val people = java.util.concurrent.ConcurrentHashMap<String, PersonInfo>()
    suspend fun person(id: String): PersonInfo = people[id] ?: loadPerson(id).also { people[id] = it }
    private suspend fun loadPerson(id: String): PersonInfo {
        val d = body(Net.get("/api/tmdb/person/$id")).takeIf { it.has("name") } ?: error("no person")
        val facts = listOf(d.str("known_for_department"), d.str("age").takeIf { it.isNotEmpty() && d.str("deathday").isEmpty() }?.let { "Age $it" } ?: "", d.str("place_of_birth")).filter { it.isNotEmpty() }.joinToString("  ·  ")
        return PersonInfo(d.str("name"), d.str("profile"), d.str("biography"), facts, d.optJSONArray("filmography").objs().mapNotNull { title(it, "media_type") }.distinctBy { it.id }, d.str("age").takeIf { d.str("deathday").isEmpty() } ?: "", d.str("place_of_birth"))
    }
}
