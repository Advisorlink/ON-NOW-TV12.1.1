package tv.onnowtv.tunes

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyTest {
    @Test fun readsLinks() {
        assertEquals("playlist" to "37i9dQZF1DXcBWIGoYBM5M", Spotify.ref("Check this out: https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123"))
        assertEquals("album" to "4aawyAB9vmqN3uQ7FjRGTy", Spotify.ref("spotify:album:4aawyAB9vmqN3uQ7FjRGTy"))
        assertEquals(null, Spotify.ref("https://example.com/hello"))
    }

    @Test fun readsSongList() {
        val html = """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":{"name":"Road Trip","coverArt":{"sources":[{"url":"https://img/c.jpg"}]},
            "trackList":[{"title":"BbY WOW","subtitle":"KAROL G,\u00a0Judeline","duration":225834},{"title":"","subtitle":"x","duration":1}]}}}}}}</script></html>"""
        val p = Spotify.parse(html)
        assertEquals("Road Trip", p.name); assertEquals("https://img/c.jpg", p.cover); assertEquals(1, p.songs.size)
        assertEquals("KAROL G", p.songs[0].artist); assertEquals(225, p.songs[0].secs)
    }

    /** Only runs when asked for (TUNES_LIVE=1): reads a real public playlist end to end. */
    @Test fun liveImport() {
        if (System.getenv("TUNES_LIVE") == null) return
        val (id, name, tracks) = runBlocking { Spotify.fetch(System.getenv("TUNES_LINK") ?: "https://open.spotify.com/playlist/37i9dQZF1DX4o1oenSJRJd?si=x") }
        val matched = tracks.count { !it.id.startsWith("sp:") }
        println("LIVE $id | $name | ${tracks.size} songs | $matched matched | " + tracks.take(5).joinToString { "${it.artist} - ${it.title}" })
        println("LIVE unmatched: " + tracks.filter { it.id.startsWith("sp:") }.take(10).joinToString { "${it.artist} - ${it.title}" })
        assertTrue(tracks.size >= 20)
    }
}
