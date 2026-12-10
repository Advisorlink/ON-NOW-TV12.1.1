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

class DjTest {
    /** Only runs when asked for (TUNES_LIVE=1): builds a real DJ set from 20 chart songs. */
    @Test fun liveSet() {
        if (System.getenv("TUNES_LIVE") == null) return
        val seed = runBlocking { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second }.take(20)
        val set = runBlocking { Dj.build(seed) }
        val ids = seed.map { it.id }.toSet()
        println("LIVE DJ seed=${seed.size} set=${set.size} own=${set.count { it.id in ids }} new=${set.count { it.id !in ids }} | " + set.take(8).joinToString { (if (it.id in ids) "" else "+") + it.artist + " - " + it.title })
        assertTrue(set.count { it.id in ids } == 20 && set.count { it.id !in ids } >= 10)
        assertEquals(set.size, set.distinctBy { it.id }.size)
    }
}

class UsageTest {
    private val song = Track("1", "Hey Ya!", "OutKast")
    @Test fun whatThePanelShows() {
        assertEquals("Hey Ya! - OutKast" to "music_track", Usage.now(true, true, song, false))
        assertEquals("Triple J" to "radio", Usage.now(true, true, Track("2", "Triple J", "", kind = "radio"), true))
        assertEquals("Browsing" to "browsing", Usage.now(true, false, song, true))
        assertEquals(null, Usage.now(true, false, song, false))
        assertEquals(null, Usage.now(false, true, song, true))
    }
}

class UpdaterTest {
    @Test fun offersOnlyNewerVersions() {
        assertEquals(true, Updater.newer("4.6.3", "4.6.2"))
        assertEquals(true, Updater.newer("4.10.0", "4.9.9"))
        assertEquals(false, Updater.newer("4.6.2", "4.6.2"))
        assertEquals(false, Updater.newer("4.6.0", "4.6.2"))
    }
}
