package tv.onnowtv.tunes

import java.text.Normalizer

/** Picks the original studio recording out of a list of YouTube results. Pure logic so it can be unit-tested. */
object Match {
    data class Cand(val title: String, val uploader: String, val seconds: Long, val url: String, val verified: Boolean = false)

    /** Words that mean "not the original recording" unless the wanted title itself contains them. */
    private val BAD = listOf(
        "cover", "karaoke", "tribute", "instrumental", "originally performed", "made famous", "in the style of", "style of",
        "backing track", "lullaby", "piano version", "8d", "nightcore", "sped up", "slowed", "reverb", "mashup", "parody",
        "live", "remix", "acoustic", "re-recorded", "rerecorded", "re-record", "demo", "reaction", "lesson", "tutorial", "guitar tab",
        "bass boosted", "fan made", "kidz bop", "medley", "megamix", "ringtone", "music box", "8-bit", "8 bit", "cover by", "top of the pops", "performance", "session", "concert", "tour", "rehearsal",
        "subtitulado", "traduzione", "traduction", "legendado", "español", "choreography", "dance video", "full album", "playlist", "greatest hits",
    )
    private val BAD_UPLOADERS = listOf("karaoke", "tribute", "cover", "kidz bop", "hit crew", "starlite", "sing king", "karafun", "party tyme", "ameritz", "lullaby")

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").replace("&", " and ").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Title without "(feat. X)", "- Remastered 2011", "[Radio Edit]" and similar. */
    fun core(title: String): String {
        var t = title.lowercase()
        t = t.replace(Regex("[(\\[][^)\\]]*(feat|ft\\.|with |remaster|version|edit|mix|mono|stereo|bonus|deluxe|from |single|explicit|album)[^)\\]]*[)\\]]"), " ")
        t = t.replace(Regex(" - .*(remaster|version|edit|mix|mono|stereo|single|bonus|from ).*$"), " ")
        t = t.replace(Regex("\\b(feat\\.?|ft\\.?|featuring)\\b.*$"), " ")
        return norm(t)
    }

    private fun words(s: String) = norm(s).split(' ').filter { it.isNotEmpty() }

    private fun compact(s: String) = s.replace(" ", "")

    /**
     * 100+ = the artist's own channel (official video / audio). 40-99 = someone else's upload of the same recording
     * (same length to within a few seconds). Below 0 = not the original.
     */
    fun score(artist: String, title: String, seconds: Int, c: Cand): Int {
        val wantTitle = core(title)
        val wantRaw = norm(title)
        val gotTitle = norm(c.title)
        val up = norm(c.uploader)
        if (wantTitle.isEmpty()) return -100
        val gw = gotTitle.split(' ')
        if (!wantTitle.split(' ').all { gw.contains(it) }) return -100
        for (b in BAD) { val re = Regex("\\b" + Regex.escape(b) + "\\b"); if (re.containsMatchIn(gotTitle) && !re.containsMatchIn(wantRaw)) return -100 }
        if (BAD_UPLOADERS.any { up.contains(it) }) return -100

        val main = norm(artist.split(Regex(",| feat| ft\\.| & | x | and ", RegexOption.IGNORE_CASE)).first())
        if (main.isEmpty()) return -100
        val cu = compact(up); val cm = compact(main)
        val own = cu == cm || cu == cm + "vevo" || cu == cm + "topic" || cu == cm + "official" || cu == "the$cm" || (c.verified && cm.length > 3 && cu.contains(cm))
        val d = if (seconds > 0 && c.seconds > 0) kotlin.math.abs(c.seconds - seconds) else -1L
        if (own) {
            var s = 100
            s += when { d < 0 -> 0; d <= 3 -> 40; d <= 8 -> 30; d <= 30 -> 10; d <= 100 -> 0; else -> -70 }
            if (gotTitle.contains("audio")) s += 12 else if (gotTitle.contains("official")) s += 8 else if (gotTitle.contains("lyric")) s += 4
            return s
        }
        // Someone else's upload: only when it is clearly the same recording.
        if (!(gotTitle.contains(main) || cu.contains(cm))) return -100
        if (d > 4) return -100
        var s = 50
        if (d in 0..2) s += 15
        if (gotTitle.contains("audio")) s += 10
        if (gotTitle.contains("lyric")) s -= 5
        if (c.verified) s += 5
        return s
    }

    /** Best original-recording candidate, or null when nothing is good enough. */
    fun ranked(artist: String, title: String, seconds: Int, cands: List<Cand>): List<Pair<Cand, Int>> =
        cands.map { it to score(artist, title, seconds, it) }.filter { it.second >= 40 }.sortedByDescending { it.second }
    fun best(artist: String, title: String, seconds: Int, cands: List<Cand>) = ranked(artist, title, seconds, cands).firstOrNull()
}
