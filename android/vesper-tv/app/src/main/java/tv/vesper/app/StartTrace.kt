package tv.vesper.app

import android.os.SystemClock

/** Times one playback start, from opening the player to the first moving picture, so a slow start seen on a TV can be explained. Holds no addresses or login details. */
object StartTrace {
    /** Where a finished report goes; unset means reports are dropped. */
    @Volatile var post: ((Map<String, Any>) -> Unit)? = null
    private var t0 = 0L; private var f = LinkedHashMap<String, Any>(); private var opens = 0; private var bytes = 0L; private var log = StringBuilder(); private var done = true; private var asked = 0L; private var id = 0
    private fun ms() = SystemClock.elapsedRealtime() - t0
    /** Starts a new report and returns its number; one still open is sent first. */
    @Synchronized fun begin(engine: String, startAtMs: Long, url: String): Int {
        if (!done) finish("replaced")
        t0 = SystemClock.elapsedRealtime(); opens = 0; bytes = 0L; log = StringBuilder(); done = false
        f = linkedMapOf("kind" to "vod_start", "engine" to engine, "resume_s" to startAtMs / 1000, "ext" to url.substringBefore('?').substringAfterLast('.', "").take(5))
        return ++id
    }
    /** First time each named moment is reached, in ms since the start. */
    /** A press of Play/Pause: which engine, and whether it was playing at the time. */
    fun press(engine: String, wasPlaying: Boolean) { post?.invoke(mapOf("kind" to "play_pause", "engine" to engine, "was_playing" to wasPlaying)) }
    @Synchronized fun mark(name: String) { if (!done && !f.containsKey(name)) f[name] = ms() }
    @Synchronized fun note(name: String, value: Any) { if (!done) f[name] = value }
    @Synchronized fun asking() { if (!done) asked = ms() }
    /** One connection to the file: when it was asked for, when it answered, and where in the file it starts. */
    @Synchronized fun opened(position: Long) { if (done) return; opens++; if (log.length < 170) log.append("$asked-${ms()}@${position shr 20}M ") }
    @Synchronized fun read(n: Int) { if (!done) bytes += n }
    /** [only]: close the report only if it is still that screen's own. */
    @Synchronized fun finish(why: String, only: Int = 0) {
        if (done || (only != 0 && only != id)) return; done = true
        f["end"] = why; f["total_ms"] = ms(); f["opens"] = opens; f["open_log"] = log.toString().trim(); f["mb"] = "%.1f".format(bytes / 1048576.0)
        post?.invoke(f)
    }
}
