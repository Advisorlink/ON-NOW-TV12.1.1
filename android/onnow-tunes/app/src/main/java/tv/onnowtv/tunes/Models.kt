package tv.onnowtv.tunes

import org.json.JSONArray
import org.json.JSONObject

/** One playable thing. kind: song | radio | episode | karaoke. `url` is only set for radio and podcast episodes. */
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val cover: String = "",
    val duration: Int = 0,
    val kind: String = "song",
    val url: String = "",
    val artistId: String = "",
    val albumId: String = "",
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("title", title).put("artist", artist).put("album", album).put("cover", cover)
        .put("duration", duration).put("kind", kind).put("url", url).put("artistId", artistId).put("albumId", albumId)

    companion object {
        fun of(o: JSONObject) = Track(o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("album"), o.optString("cover"),
            o.optInt("duration"), o.optString("kind", "song"), o.optString("url"), o.optString("artistId"), o.optString("albumId"))
        fun list(a: JSONArray?): List<Track> = (0 until (a?.length() ?: 0)).map { of(a!!.getJSONObject(it)) }
    }
}

data class Album(val id: String, val title: String, val artist: String, val cover: String, val year: String = "")
data class Artist(val id: String, val name: String, val picture: String)
/** A list of songs: an editor playlist, a chart, an album or one of the listener's own playlists. */
data class Mix(val id: String, val title: String, val subtitle: String = "", val cover: String = "", val tint: Long = 0xFF1ED760)
data class Podcast(val id: String, val title: String, val author: String, val cover: String, val feed: String)

/** What is waiting to go into a playlist: one song, or everything in an album, artist, playlist, station or show. */
class Pick(val title: String, val what: String, val one: Track? = null, val load: suspend () -> List<Track>) {
    companion object {
        fun song(t: Track) = Pick(t.title, if (t.kind == "radio") "this station" else if (t.kind == "episode") "this episode" else "this song", t) { listOf(t) }
        fun album(id: String, title: String) = Pick(title, "every song on this album") { Deezer.album(id).second }
        fun artist(id: String, name: String) = Pick(name, "this artist's top songs") { Deezer.artistTop(id) }
        fun mixes(m: List<Mix>, title: String) = Pick(title, "these songs") { m.take(4).flatMap { Deezer.playlists(it.id.removePrefix("pl:")) }.distinctBy { it.id }.take(300) }
        fun podcast(p: Podcast) = Pick(p.title, "this show's latest episodes") { Podcasts.episodes(p).take(50) }
        fun songs(title: String, l: List<Track>) = Pick(title, "these songs") { l.toList() }
    }
}

data class LyricLine(val ms: Long, val text: String)
