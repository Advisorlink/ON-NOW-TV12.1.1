package tv.onnow.n64test

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import com.swordfish.libretrodroid.Variable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

const val LIBRARY = "https://onnowhub.com/launcher/api/launcher/retro/games"
const val REPORT = "https://rebrand-app-5.preview.emergentagent.com/api/reborn/diag"

class Profile(val id: String, val name: String, val core: String, val vars: Map<String, String>)

private val NEXT = mapOf("mupen64plus-43screensize" to "320x240", "mupen64plus-aspect" to "4:3", "mupen64plus-FrameDuping" to "True", "mupen64plus-cpucore" to "dynamic_recompiler",
    "mupen64plus-rdp-plugin" to "gliden64", "mupen64plus-rsp-plugin" to "hle", "mupen64plus-EnableLegacyBlending" to "True", "mupen64plus-EnableFragmentDepthWrite" to "False",
    "mupen64plus-EnableN64DepthCompare" to "False", "mupen64plus-EnableHWLighting" to "False", "mupen64plus-EnableLODEmulation" to "False", "mupen64plus-EnableCopyColorToRDRAM" to "Off",
    "mupen64plus-EnableCopyDepthToRDRAM" to "Off", "mupen64plus-EnableCopyAuxToRDRAM" to "False", "mupen64plus-BilinearMode" to "standard", "mupen64plus-MultiSampling" to "0",
    "mupen64plus-FXAA" to "0", "mupen64plus-txFilterMode" to "None", "mupen64plus-txEnhancementMode" to "None", "mupen64plus-txHiresEnable" to "False", "mupen64plus-EnableShadersStorage" to "True",
    "mupen64plus-Framerate" to "Original", "mupen64plus-ThreadedRenderer" to "False")
private fun par(gfx: String) = mapOf("parallel-n64-gfxplugin" to gfx, "parallel-n64-rspplugin" to "hle", "parallel-n64-cpucore" to "dynamic_recompiler", "parallel-n64-screensize" to "320x240",
    "parallel-n64-aspectratiohint" to "normal", "parallel-n64-gfxplugin-accuracy" to "low", "parallel-n64-filtering" to "automatic", "parallel-n64-framerate" to "original", "parallel-n64-virefresh" to "auto")

val PROFILES = listOf(
    Profile("next2", "Mupen64Plus-Next GLES2 · GLideN64 fast", "mupen64plus_next_gles2", NEXT),
    Profile("next2t", "Mupen64Plus-Next GLES2 · GLideN64 fast, drawing on its own thread", "mupen64plus_next_gles2", NEXT + ("mupen64plus-ThreadedRenderer" to "True")),
    Profile("rice", "ParaLLEl N64 · Rice", "parallel_n64", par("rice")),
    Profile("glide", "ParaLLEl N64 · Glide64", "parallel_n64", par("glide64")),
    Profile("gln", "ParaLLEl N64 · gln64", "parallel_n64", par("gln64")),
    Profile("next3", "Mupen64Plus-Next GLES3 (what Games Night uses today)", "mupen64plus_next_gles3", NEXT))
val AUTO_GAMES = listOf("n64-super-mario-64", "n64-mario-kart-64", "n64-goldeneye-007")

fun resultFile(c: Context) = File(c.filesDir, "result.json")

class MainActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var table: TextView
    private lateinit var info: TextView
    private lateinit var list: LinearLayout
    private var games = JSONArray()
    private var gl = "reading"
    private val queue = ArrayList<Pair<String, Profile>>()
    private var running: Pair<String, Profile>? = null
    private var auto = false
    private val prefs by lazy { getSharedPreferences("res", Context.MODE_PRIVATE) }
    private val device by lazy { Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID).orEmpty().takeLast(6).uppercase() }

    private fun text(s: String, size: Float, color: Int = Color.WHITE, mono: Boolean = false) = TextView(this).apply { text = s; textSize = size; setTextColor(color); if (mono) typeface = Typeface.MONOSPACE; setPadding(0, 10, 0, 10) }
    private fun button(s: String, tap: () -> Unit) = Button(this).apply { text = s; textSize = 18f; isAllCaps = false; isFocusable = true; setOnClickListener { tap() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(60, 40, 60, 60) }
        col.addView(text("Nintendo 64 test", 30f))
        info = text("", 15f, Color.LTGRAY); col.addView(info)
        col.addView(text("The automatic test plays Super Mario 64, Mario Kart 64 and GoldenEye 007 for 30 seconds on each of the 6 set-ups (about 10 minutes). Leave the box alone while it runs. 60 is full speed (50 for European games).", 16f, Color.LTGRAY))
        val go = button("Run the automatic test") { startAuto() }; col.addView(go)
        status = text("", 18f, Color.rgb(120, 200, 255)); col.addView(status)
        table = text("", 14f, Color.WHITE, true); col.addView(table)
        col.addView(button("Clear results") { prefs.edit().clear().apply(); draw() })
        col.addView(text("Try one game by hand", 22f))
        col.addView(text("Arrows = stick · OK = A · Menu or Play = Start · Back = stop. A game controller works as normal.", 15f, Color.LTGRAY))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; col.addView(list)
        val root = FrameLayout(this); root.setBackgroundColor(Color.rgb(8, 10, 20))
        // A one-pixel drawing surface, only to ask the box which graphics chip and driver it has.
        root.addView(GLSurfaceView(this).apply { setEGLContextClientVersion(2); setRenderer(object : GLSurfaceView.Renderer {
            override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) { gl = GLES20.glGetString(GLES20.GL_RENDERER) + " · " + GLES20.glGetString(GLES20.GL_VERSION); ui.post { draw() } }
            override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) {}
            override fun onDrawFrame(g: GL10?) {}
        }); renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY }, FrameLayout.LayoutParams(1, 1))
        root.addView(ScrollView(this).apply { addView(col) })
        setContentView(root); go.requestFocus(); draw()
        Thread { loadGames() }.start()
    }

    private fun about(): String {
        val es = (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).deviceConfigurationInfo.reqGlEsVersion
        return "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · app runs ${if (android.os.Process.is64Bit()) "64-bit" else "32-bit"} · box supports ${Build.SUPPORTED_ABIS.joinToString("/")} · " +
            "OpenGL ES ${es shr 16}.${es and 0xffff} · $gl"
    }

    private fun title(id: String): String { for (i in 0 until games.length()) games.getJSONObject(i).let { if (it.optString("id") == id) return it.optString("title") }; return id.removePrefix("n64-") }

    private fun draw() {
        info.text = about() + "\nBox code $device"
        val sb = StringBuilder(); val ids = prefs.all.keys.map { it.substringBefore('|') }.distinct().sortedBy { AUTO_GAMES.indexOf(it).let { i -> if (i < 0) 99 else i } }
        for (g in ids) { sb.append(title(g)).append('\n'); for (p in PROFILES) prefs.getString("$g|${p.id}", null)?.let { sb.append("   ").append(p.name.take(52).padEnd(54)).append(it).append('\n') } }
        table.text = if (sb.isEmpty()) "No results yet." else sb.toString()
    }

    private fun loadGames() {
        val got = runCatching { val c = URL(LIBRARY).openConnection() as HttpURLConnection; c.connectTimeout = 10000; c.readTimeout = 20000
            val all = JSONObject(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).getJSONArray("games"); val out = JSONArray()
            for (i in 0 until all.length()) all.getJSONObject(i).let { if (it.optString("sys") == "n64") out.put(it.put("url", LIBRARY.substringBeforeLast("retro/games") + it.optString("rom"))) }
            out }.getOrNull()
        ui.post {
            if (got == null || got.length() == 0) { status.text = "The games list could not be loaded. Check the internet and open the app again."; return@post }
            games = got; draw()
            val order = (0 until got.length()).map { got.getJSONObject(it) }.sortedBy { AUTO_GAMES.indexOf(it.optString("id")).let { i -> if (i < 0) 99 else i } }
            for (g in order) list.addView(button(g.optString("title")) { pick(g.optString("id")) })
        }
    }

    private fun pick(id: String) {
        AlertDialog.Builder(this).setTitle(title(id)).setItems(PROFILES.map { it.name }.toTypedArray()) { _, i -> auto = false; queue.clear(); queue.add(id to PROFILES[i]); next() }.show()
    }

    private fun startAuto() {
        if (games.length() == 0) { status.text = "Still loading the games list. Try again in a moment."; return }
        auto = true; queue.clear(); for (g in AUTO_GAMES) for (p in PROFILES) queue.add(g to p); next()
    }

    private fun rom(id: String): File? {
        val g = (0 until games.length()).map { games.getJSONObject(it) }.firstOrNull { it.optString("id") == id } ?: return null
        val f = File(File(filesDir, "roms").apply { mkdirs() }, id + ".z64"); if (f.length() > 0) return f
        val tmp = File(f.path + ".tmp")
        return runCatching { val c = URL(g.optString("url")).openConnection() as HttpURLConnection; c.connectTimeout = 15000; c.readTimeout = 30000
            if (c.responseCode != 200) return null
            c.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }; tmp.renameTo(f); f.takeIf { it.length() > 0 } }.getOrElse { tmp.delete(); null }
    }

    private fun next() {
        if (queue.isEmpty()) { running = null; status.text = if (auto) "Test finished. Results are below and have been sent in." else ""; auto = false; draw(); return }
        val job = queue.removeAt(0); running = job
        status.text = "Getting ${title(job.first)} ready · ${queue.size + 1} left"
        Thread {
            val f = rom(job.first)
            ui.post {
                if (running !== job) return@post
                if (f == null) { save(job, "game file could not be downloaded"); next(); return@post }
                resultFile(this).delete()
                startActivityForResult(Intent(this, PlayActivity::class.java).putExtra("rom", f.absolutePath).putExtra("core", job.second.core).putExtra("name", "${title(job.first)} · ${job.second.name}")
                    .putExtra("vars", JSONObject(job.second.vars as Map<*, *>).toString()).putExtra("secs", if (auto) 30 else 0), 1)
            }
        }.start()
    }

    private fun save(job: Pair<String, Profile>, r: String) {
        prefs.edit().putString("${job.first}|${job.second.id}", r).apply(); draw()
        val body = JSONObject().put("app", "n64test").put("box", device).put("model", Build.MODEL).put("abi", if (android.os.Process.is64Bit()) "64" else "32").put("gl", gl.take(120))
            .put("game", job.first).put("profile", job.second.id).put("result", r)
        Thread { runCatching { val c = URL(REPORT).openConnection() as HttpURLConnection; c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) }; c.responseCode; c.disconnect() } }.start()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val job = running ?: return
        val r = runCatching { JSONObject(resultFile(this).readText()) }.getOrNull()
        save(job, r?.optString("text") ?: "CRASHED: the emulator closed by itself")
        // Back pressed during the automatic test stops the rest of it.
        if (auto && r?.optBoolean("stopped") == true) { queue.clear(); auto = false; running = null; status.text = "Test stopped."; return }
        ui.postDelayed({ next() }, 1500)
    }
}

/** Plays one game on one set-up in its own process, so an emulator that crashes cannot take the test down with it. */
class PlayActivity : Activity(), LifecycleOwner {
    private val reg = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = reg
    private val ui = Handler(Looper.getMainLooper())
    private var view: GLRetroView? = null
    private lateinit var label: TextView
    private var frames = 0; private var lastAt = 0L; private var startAt = 0L; private var firstAt = 0L
    private val perSec = ArrayList<Int>(); private var worst = 0L; private var slow = 0; private var counted = 0
    private var done = false; private var secs = 0
    private val held = BooleanArray(4)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        secs = intent.getIntExtra("secs", 0)
        val root = FrameLayout(this); root.setBackgroundColor(Color.BLACK)
        label = TextView(this).apply { textSize = 16f; setTextColor(Color.WHITE); setBackgroundColor(0xAA000000.toInt()); setPadding(16, 8, 16, 8); typeface = Typeface.MONOSPACE; text = intent.getStringExtra("name") + "\nstarting" }
        setContentView(root); startAt = SystemClock.elapsedRealtime()
        try {
            val vars = JSONObject(intent.getStringExtra("vars") ?: "{}")
            val data = GLRetroViewData(this).apply {
                val lib = "lib" + intent.getStringExtra("core") + "_libretro_android.so"
                coreFilePath = File(applicationInfo.nativeLibraryDir, lib).takeIf { it.isFile }?.absolutePath ?: lib
                gameFilePath = intent.getStringExtra("rom")
                val d = File(filesDir, "sys").apply { mkdirs() }.absolutePath; systemDirectory = d; savesDirectory = d
                rumbleEventsEnabled = false; preferLowLatencyAudio = false
                variables = vars.keys().asSequence().map { Variable(it, vars.getString(it)) }.toList().toTypedArray()
            }
            val v = GLRetroView(this, data); view = v
            reg.addObserver(v); reg.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
            root.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            reg.handleLifecycleEvent(Lifecycle.Event.ON_START); reg.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
            lifecycleScope.launch { val code = v.getGLRetroErrors().first(); end("DID NOT START (error $code)") }
            lifecycleScope.launch { v.getGLRetroEvents().collect { if (it is GLRetroView.GLRetroEvents.FrameRendered) frame() } }
        } catch (t: Throwable) { end("DID NOT START (${t.javaClass.simpleName})") }
        root.addView(label, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START))
        ui.postDelayed(object : Runnable { override fun run() { if (!done) { tick(); ui.postDelayed(this, 1000) } } }, 1000)
    }

    private fun frame() {
        val t = SystemClock.elapsedRealtime(); if (firstAt == 0L) firstAt = t
        frames++
        // The first 8 seconds are loading and logos: left out of the score.
        if (t - firstAt > 8000 && lastAt > 0) { val gap = t - lastAt; counted++; if (gap > worst) worst = gap; if (gap > 34) slow++ }
        lastAt = t
    }

    private fun tick() {
        val t = SystemClock.elapsedRealtime(); val n = frames; frames = 0
        if (firstAt == 0L) { if (t - startAt > 30000) end("NO PICTURE after 30 seconds") else label.text = intent.getStringExtra("name") + "\nstarting"; return }
        if (t - firstAt > 8000) perSec.add(n)
        label.text = intent.getStringExtra("name") + "\n$n frames a second" + (if (perSec.isNotEmpty()) " · average ${perSec.average().toInt()}" else " · warming up") + (if (secs > 0) " · ${maxOf(0, secs + 8 - (t - firstAt) / 1000)}s left" else "")
        if (secs > 0 && perSec.size >= secs) end(score())
    }

    private fun score(): String {
        if (perSec.isEmpty()) return "stopped before it could be measured"
        val avg = perSec.average(); val low = perSec.minOrNull() ?: 0
        val verdict = if (avg >= 57 && low >= 50) "SMOOTH" else if (avg >= 48 && low >= 45 && avg < 52) "SMOOTH if a 50Hz game" else if (avg >= 45) "PLAYABLE" else "TOO SLOW"
        return "%s · average %.0f, lowest %d a second · longest freeze %d ms · %d%% of frames late".format(verdict, avg, low, worst, if (counted > 0) slow * 100 / counted else 0)
    }

    private fun end(text: String, stopped: Boolean = false) {
        if (done) return; done = true
        runCatching { resultFile(this).writeText(JSONObject().put("text", text).put("stopped", stopped).toString()) }
        setResult(RESULT_OK); finish()
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val v = view ?: return super.dispatchKeyEvent(e); val down = e.action == KeyEvent.ACTION_DOWN
        when (e.keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> { if (e.action == KeyEvent.ACTION_UP) end(score(), true); return true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                held[e.keyCode - KeyEvent.KEYCODE_DPAD_UP] = down
                v.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, (if (held[3]) 1f else 0f) - (if (held[2]) 1f else 0f), (if (held[1]) 1f else 0f) - (if (held[0]) 1f else 0f), 0); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { v.sendKeyEvent(e.action, KeyEvent.KEYCODE_BUTTON_B, 0); return true }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY -> { v.sendKeyEvent(e.action, KeyEvent.KEYCODE_BUTTON_START, 0); return true }
        }
        if (KeyEvent.isGamepadButton(e.keyCode)) { v.sendKeyEvent(e.action, e.keyCode, 0); return true }
        return super.dispatchKeyEvent(e)
    }

    override fun onDestroy() {
        runCatching { reg.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE); reg.handleLifecycleEvent(Lifecycle.Event.ON_STOP); reg.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        super.onDestroy()
        // A fresh process for every run: an emulator's leftovers never reach the next one.
        ui.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
    }
}
