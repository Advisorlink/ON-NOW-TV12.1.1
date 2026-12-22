package tv.onnow.gamesnight

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

class MainActivity : Activity() {
    private var hub: Hub? = null
    private var home: Home? = null
    private var pick: Spotlight? = null
    /** True while the chooser is on show; false inside Board Games or Adults Only. */
    private var choosing = true
    private var port = 0
    private var inGame = false
    @Volatile private var probe = 0
    private val ui = Handler(Looper.getMainLooper())
    private val watchNet = object : Runnable { override fun run() { home?.url = localIp()?.let { "http://$it:$port" }; tv.onnow.kit.Skin.roomUrl = home?.url; ui.postDelayed(this, 3000) } }

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { n -> if (n.name.startsWith("wlan")) 0 else if (n.name.startsWith("eth")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    private fun logoFile() = File(cacheDir, "games-night.png")
    private fun showLogo() {
        val b = runCatching { BitmapFactory.decodeFile(logoFile().path) }.getOrNull() ?: return
        val s = Bitmap.createScaledBitmap(b, 940, maxOf(1, 940 * b.height / b.width), true); if (s !== b) b.recycle()
        home?.logo = s
    }
    private fun fetchLogo() = Thread {
        runCatching {
            val c = URL(Home.LOGO).openConnection(); c.connectTimeout = 8000; c.readTimeout = 20000
            val tmp = File(cacheDir, "games-night.tmp"); tmp.writeBytes(c.getInputStream().use { it.readBytes() })
            if (BitmapFactory.decodeFile(tmp.path) != null && tmp.renameTo(logoFile())) ui.post { showLogo() }
        }
    }.apply { isDaemon = true; start() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        Usage.init(application)
        tv.onnow.kit.Faces.dir = File(filesDir, "faces")
        var h: Hub? = null
        for (p in intArrayOf(8200, 8201, 8202, 8300, 9200)) {
            val t = Hub(p) { path -> runCatching { assets.open(path) }.getOrNull() }
            if (runCatching { t.start(30000, true) }.isSuccess) { h = t; port = p; break } else t.shutdown()
        }
        if (h == null) { Toast.makeText(this, "Could not start the room on this box", Toast.LENGTH_LONG).show(); finish(); return }
        hub = h
        val v = Home(this, h); home = v
        v.onLaunch = { launch(it) }
        val store = getSharedPreferences("gn", MODE_PRIVATE)
        v.loadPin = { store.getString("pin18", null) }; v.savePin = { store.edit().putString("pin18", it).apply() }
        val c = Spotlight(this); pick = c
        c.contentDescription = "Choose Board Games, Retro Arcade or Adults Only"
        c.onPick = { i -> if (i == 1) launch(Home.RETRO) else { v.enter(i == 2); choosing = false; setContentView(v) } }
        v.onLeave = { chooser() }
        setContentView(c)
        h.onChange = { v.postInvalidate() }
        if (logoFile().exists()) showLogo() else fetchLogo()
    }

    /** Back to the chooser, with the area that was just left still highlighted. Adults Only locks on the way out. */
    private fun chooser() { val v = home ?: return; val c = pick ?: return; c.show(if (v.adult) 2 else 0); v.lock(); choosing = true; setContentView(c) }

    /** Opens the game, then finds which port its phone page came up on and sends every phone there. */
    private fun launch(g: GameInfo) {
        val h = hub ?: return
        try { startActivity(Intent().setClassName(this, g.pkg + ".MainActivity")) }
        catch (_: Exception) { if (choosing) Toast.makeText(this, "${g.title} could not be opened", Toast.LENGTH_LONG).show() else home?.say("${g.title} could not be opened"); return }
        inGame = true
        val token = ++probe
        Thread {
            val end = System.currentTimeMillis() + 25000
            while (token == probe && System.currentTimeMillis() < end) {
                for (p in g.ports) {
                    val ok = runCatching { val c = URL("http://127.0.0.1:$p/").openConnection() as HttpURLConnection; c.connectTimeout = 300; c.readTimeout = 600; val r = c.responseCode == 200; c.disconnect(); r }.getOrDefault(false)
                    if (ok && token == probe) { h.setGame(p, g.title); return@Thread }
                }
                try { Thread.sleep(350) } catch (_: InterruptedException) {}
            }
        }.apply { isDaemon = true; start() }
    }

    override fun onResume() { super.onResume(); if (!inGame) { home?.lock(); if (!choosing && home?.adult == true) chooser() }; inGame = false; probe++; hub?.let { h -> Thread { h.setGame(0, "") }.start() }; ui.post(watchNet); home?.invalidate(); Updater.check(this) }
    override fun onPause() { ui.removeCallbacks(watchNet); super.onPause() }
    override fun onDestroy() { probe++; hub?.shutdown(); super.onDestroy() }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (choosing) return if (pick?.key(keyCode) == true) true else super.onKeyDown(keyCode, event)
        if (home?.key(keyCode) == true) return true
        // Back on the first screen of a library returns to the chooser rather than closing the app.
        if (keyCode == KeyEvent.KEYCODE_BACK) { chooser(); return true }
        return super.onKeyDown(keyCode, event)
    }
}
