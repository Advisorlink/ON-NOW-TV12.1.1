package tv.onnowtv.tunes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResolverTest {
    private fun c(t: String, u: String, s: Long) = Match.Cand(t, u, s, "u:$t|$u")

    @Test fun picksOriginalOverCovers() {
        val cands = listOf(
            c("Wonderwall (Cover)", "Some Guy", 258), c("Wonderwall - Karaoke Version", "Sing King", 259),
            c("Wonderwall (Originally Performed by Oasis)", "Hit Crew", 258), c("Wonderwall (Remastered)", "Oasis", 259),
            c("Wonderwall (Live at Knebworth)", "Oasis", 280),
        )
        assertEquals("Wonderwall (Remastered)", Match.best("Oasis", "Wonderwall", 258, cands)!!.first.title)
    }

    @Test fun rejectsWhenOnlyCovers() {
        assertNull(Match.best("Oasis", "Wonderwall", 258, listOf(c("Wonderwall", "Boyce Avenue", 240), c("Wonderwall (Cover)", "Oasis Tribute", 258))))
    }

    @Test fun keepsLiveWhenAsked() {
        val cands = listOf(c("Hotel California (Live on MTV, 1994)", "Eagles", 432), c("Hotel California", "Eagles", 391))
        assertEquals(432L, Match.best("Eagles", "Hotel California (Live on MTV, 1994)", 432, cands)!!.first.seconds)
        assertEquals(391L, Match.best("Eagles", "Hotel California - 2013 Remaster", 391, cands)!!.first.seconds)
    }

    @Test fun featuredArtistsAndAccents() {
        assertEquals(1, listOfNotNull(Match.best("Beyoncé, JAY-Z", "Crazy In Love (feat. Jay-Z)", 236, listOf(c("Crazy In Love", "Beyoncé", 236)))).size)
        assertEquals(1, listOfNotNull(Match.best("AC/DC", "Back In Black", 255, listOf(c("Back In Black", "AC/DC", 255)))).size)
    }

    /** Live check against YouTube; only runs when LIVE=1 so normal builds stay offline. */
    @Test fun live() {
        if (System.getenv("LIVE") != "1") return
        Resolver.init()
        val songs = listOf(Triple("Oasis", "Wonderwall", 258), Triple("Nirvana", "Smells Like Teen Spirit", 301), Triple("Britney Spears", "...Baby One More Time", 211),
            Triple("TLC", "No Scrubs", 214), Triple("Men At Work", "Down Under", 222), Triple("Whitney Houston", "I Will Always Love You", 271),
            Triple("Queen", "Bohemian Rhapsody - Remastered 2011", 354), Triple("The Weeknd", "Blinding Lights", 200), Triple("Spice Girls", "Wannabe", 173), Triple("Savage Garden", "Truly Madly Deeply", 277), Triple("Cold Chisel", "Khe Sanh", 254), Triple("Fleetwood Mac", "Dreams - 2004 Remaster", 257), Triple("Dr. Dre, Snoop Dogg", "Still D.R.E.", 270), Triple("ABBA", "Dancing Queen", 231), Triple("Daryl Braithwaite", "The Horses", 256), Triple("Miley Cyrus", "Flowers", 200))
        for ((a, t, d) in songs) {
            val t0 = System.currentTimeMillis()
            val cs = runCatching { Resolver.candidates(a, t, d) }.getOrElse { println("LIVE $a - $t SEARCH FAIL ${it.message}"); emptyList() }
            println("LIVE $a - $t (${d}s) -> " + cs.joinToString { "${it.second}: ${it.first.title} | ${it.first.uploader} | ${it.first.seconds}s" } + " [${System.currentTimeMillis() - t0} ms]")
        }
        val r = runCatching { Resolver.resolve("Oasis", "Wonderwall", 258) }
        println("LIVE STREAM " + r.fold({ "OK ${it.how} direct=${it.url != null} hls=${it.hls != null}" }, { "FAIL ${it.message}" }))
        val k = runCatching { Resolver.resolve("Oasis", "Wonderwall", 258, karaoke = true) }
        println("LIVE KARAOKE " + k.fold({ "OK ${it.title} | ${it.uploader} | video=${it.videoUrl != null}" }, { "FAIL ${it.message}" }))
    }
}
