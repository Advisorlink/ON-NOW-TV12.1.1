package tv.onnowtv.tunes

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Tells the launcher panel's Live tab who is using Tunes and what is playing. */
object Usage {
    private const val HOST = "https://onnowhub.com"
    private const val KEY = "onnow-presence-ingest-3f9c2a71b8de405e9047ac1d6f8b3e5c"
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "usage").apply { isDaemon = true } }
    private val json = "application/json; charset=utf-8".toMediaType()
    @Volatile private var open = 0
    private var session: String? = null
    private var title = ""
    private var kind = ""
    private var lastBeat = 0L
    private var device = ""

    fun init(app: Application) {
        device = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { open++ }
            override fun onActivityStopped(a: Activity) { if (open > 0) open-- }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        io.scheduleWithFixedDelay({ runCatching { tick() } }, 5, 10, TimeUnit.SECONDS)
    }

    /** What to show in the panel right now; null = not using the app. */
    internal fun now(signedIn: Boolean, playing: Boolean, t: Track?, onScreen: Boolean): Pair<String, String>? = when {
        !signedIn -> null
        playing && t != null -> (if (t.artist.isBlank()) t.title else "${t.title} - ${t.artist}") to (if (t.kind == "song") "music_track" else t.kind)
        onScreen -> "Browsing" to "browsing"
        else -> null
    }

    private fun tick() {
        val user = Account.user
        val want = now(Account.signedIn && user.isNotBlank(), Playback.playing, Playback.current, open > 0)
        if (want == null) { end(); return }
        if (want.first != title || session == null) { end(); session = UUID.randomUUID().toString(); title = want.first; kind = want.second; lastBeat = 0 }
        val t = System.currentTimeMillis()
        if (t - lastBeat < 30_000) return
        lastBeat = t
        post("/api/presence/heartbeat", JSONObject().put("session_id", session).put("app", "tunes").put("content_kind", kind)
            .put("content_title", title).put("client_key", user).put("device_id", device).put("device_model", Build.MODEL ?: ""))
    }

    private fun end() {
        val s = session ?: return
        session = null; title = ""
        post("/api/presence/end", JSONObject().put("session_id", s).put("app", "tunes"))
    }

    private fun post(path: String, body: JSONObject) {
        runCatching {
            Net.http.newCall(Request.Builder().url(HOST + path).header("X-Presence-Key", KEY).header("User-Agent", Net.UA)
                .post(body.toString().toRequestBody(json)).build()).execute().close()
        }
    }
}
