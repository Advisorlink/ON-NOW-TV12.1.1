package tv.onnowtv.livetv.data

import org.json.JSONArray
import org.json.JSONObject

/** Live sport for the phone home screen: the TV guide's What's On rule, one entry per game. */
object PhoneLive {
    fun entries(channels: List<Channel>, epg: Map<String, List<Programme>>, now: Long): List<SportsLiveGuide.Entry> =
        channels.mapNotNull { ch ->
            val p = epg[ch.epgChannelId ?: return@mapNotNull null]?.firstOrNull { it.isLiveAt(now) } ?: return@mapNotNull null
            val b = LiveSportsClassifier.liveBucket(p, ch.name, now) ?: return@mapNotNull null
            SportsLiveGuide.Entry(ch, p, b)
        }.sortedWith(compareBy<SportsLiveGuide.Entry> { LiveSportsClassifier.DISPLAY_ORDER.indexOf(it.bucket) }.thenBy { it.channel.lcn?.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.channel.name })

    fun events(entries: List<SportsLiveGuide.Entry>, ch: (Channel) -> JSONObject): JSONArray = JSONArray().also { a ->
        SportsLiveEvents.group(entries).take(80).forEach { ev ->
            val r = ev.representative
            a.put(JSONObject().put("ch", ch(r.channel)).put("b", ev.bucket).put("src", JSONArray().also { l -> ev.sources.take(40).forEach { l.put(ch(it.channel)) } }).put("t", ev.title.replace("\u1D38\u1DA6\u1D5B\u1D49", "").trim()).put("sport", LiveSportsClassifier.labelOf(ev.bucket))
                .put("col", String.format("#%06X", 0xFFFFFF and LiveSportsClassifier.colorOf(ev.bucket))).put("s", r.programme.startMs).put("e", r.programme.stopMs).put("n", ev.sources.size))
        }
    }
}
