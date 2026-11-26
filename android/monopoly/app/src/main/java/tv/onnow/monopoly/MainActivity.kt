package tv.onnow.monopoly

import android.app.Activity
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : Activity() {
    private var hub: Hub? = null
    private var gl: GLSurfaceView? = null
    private var hud: Hud? = null
    private var port = 0
    private var backAt = 0L
    private var sfx: Sfx? = null
    private val ui = Handler(Looper.getMainLooper())
    private val watchNet = object : Runnable { override fun run() { hud?.url = localIp()?.let { "http://$it:$port" }; ui.postDelayed(this, 3000) } }

    private fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .sortedBy { n -> if (n.name.startsWith("wlan")) 0 else if (n.name.startsWith("eth")) 1 else 2 }
            .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        var h: Hub? = null
        for (p in intArrayOf(8152, 8153, 8154, 8951, 9144)) {
            val t = Hub(p) { path -> runCatching { assets.open(path) }.getOrNull() }
            if (runCatching { t.start(30000, true) }.isSuccess) { h = t; port = p; break } else t.shutdown()
        }
        if (h == null) { Toast.makeText(this, "Could not start the game server on this box", Toast.LENGTH_LONG).show(); finish(); return }
        hub = h
        val root = FrameLayout(this)
        val g = GLSurfaceView(this).apply { setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 0, 16, 0); preserveEGLContextOnPause = true; setRenderer(Board(this@MainActivity, h)) }
        val d = Hud(this, h)
        root.addView(g); root.addView(d)
        setContentView(root)
        gl = g; hud = d
        val fx = Sfx(); sfx = fx
        h.onChange = { d.postInvalidate(); fx.on(h.snap) }
    }

    override fun onResume() { super.onResume(); gl?.onResume(); ui.post(watchNet) }
    override fun onPause() { ui.removeCallbacks(watchNet); gl?.onPause(); super.onPause() }
    override fun onDestroy() { hub?.shutdown(); sfx?.release(); super.onDestroy() }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val h = hub ?: return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                val s = h.snap
                if (s.phase == 0 && s.seats.isEmpty()) Toast.makeText(this, "Scan the code with a phone to join first", Toast.LENGTH_SHORT).show()
                else if (s.phase == 0 || s.phase == 3) Thread { h.startGame() }.start()
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { val d = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1; Thread { h.cycleBots(d) }.start(); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { val d = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1; Thread { h.cycleMode(d) }.start(); return true }
            KeyEvent.KEYCODE_BACK -> {
                if ((h.snap.phase == 2) && System.currentTimeMillis() - backAt > 2500) { backAt = System.currentTimeMillis(); Toast.makeText(this, "Press Back again to leave the game", Toast.LENGTH_SHORT).show(); return true }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
