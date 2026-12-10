package tv.onnow.gamesnight

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Tells the launcher panel's Live tab that this box is using Games Night and which game is open. */
object Usage {
    private const val HOST = "https://onnowhub.com"
    private const val KEY = "onnow-presence-ingest-3f9c2a71b8de405e9047ac1d6f8b3e5c"
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "usage").apply { isDaemon = true } }
    private var started = false
    @Volatile private var open = 0
    @Volatile private var screen = ""
    private var session: String? = null
    private var title = ""
    private var lastBeat = 0L
    private var device = ""

    /** The name shown for an open screen: the game's title, or the home screen. */
    fun titleFor(className: String): String {
        val pkg = className.substringBeforeLast('.')
        if (pkg == "tv.onnow.gamesnight") return "Choosing a game"
        return (Home.GAMES + Home.ADULT).firstOrNull { it.pkg == pkg }?.title ?: "Playing a game"
    }

    fun init(app: Application) {
        if (started) return
        started = true
        device = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { open++ }
            override fun onActivityStopped(a: Activity) { if (open > 0) open-- }
            override fun onActivityResumed(a: Activity) { screen = titleFor(a.javaClass.name) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        io.scheduleWithFixedDelay({ runCatching { tick() } }, 3, 10, TimeUnit.SECONDS)
    }

    private fun tick() {
        val want = screen
        if (open <= 0 || want.isEmpty()) { end(); return }
        if (want != title || session == null) { end(); session = UUID.randomUUID().toString(); title = want; lastBeat = 0 }
        val t = System.currentTimeMillis()
        if (t - lastBeat < 30_000) return
        lastBeat = t
        val model = Build.MODEL ?: ""
        post("/api/presence/heartbeat", JSONObject().put("session_id", session).put("app", "gamesnight").put("content_kind", "game")
            .put("content_title", title).put("client_key", "Box " + device.takeLast(6).uppercase().ifEmpty { model })
            .put("device_id", device).put("device_model", model))
    }

    private fun end() {
        val s = session ?: return
        session = null; title = ""
        post("/api/presence/end", JSONObject().put("session_id", s).put("app", "gamesnight"))
    }

    private fun post(path: String, body: JSONObject) {
        runCatching {
            val c = URL(HOST + path).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 12000; c.requestMethod = "POST"; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("X-Presence-Key", KEY)
            c.setRequestProperty("User-Agent", "OnNowGamesNight/3 (Android)")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            c.responseCode; c.disconnect()
        }
    }
}
