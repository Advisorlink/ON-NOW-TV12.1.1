package tv.onnowtv.livetv.data

import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Runs the phone's live-sport rule over a real guide download when one is on this machine. */
class PhoneLiveRealGuideTest {
    @Test fun findsLiveSportInRealGuide() {
        val f = File("/root/chk/eo.json"); assumeTrue(f.exists())
        val now = f.lastModified()
        val epgObj = JSONObject(f.readText()).getJSONObject("epg")
        val epg = HashMap<String, List<Programme>>(); val chans = ArrayList<Channel>()
        for (sid in epgObj.keys()) {
            val arr = epgObj.getJSONArray(sid)
            epg[sid] = (0 until arr.length()).map { arr.getJSONObject(it).let { p -> Programme(p.optString("title"), null, p.optLong("start") * 1000, p.optLong("stop") * 1000, p.optBoolean("live")) } }
            chans.add(Channel(sid, "Channel $sid", null, null, null, "x", sid))
        }
        val entries = PhoneLive.entries(chans, epg, now)
        val out = PhoneLive.events(entries) { JSONObject().put("id", it.id) }
        val js = out.toString()
        File("/root/chk/phonelive.txt").writeText("channels ${chans.size} entries ${entries.size} events ${out.length()} u2028 ${js.contains('\u2028') || js.contains('\u2029')}\n" + (0 until minOf(12, out.length())).joinToString("\n") { out.getJSONObject(it).let { o -> o.getString("sport") + " | " + o.getString("t") + " | x" + o.getInt("n") } })
        org.junit.Assert.assertTrue(entries.isNotEmpty())
    }
}
