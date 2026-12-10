package tv.onnowtv.tunes

import android.app.Activity
import android.app.Dialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Finds a newer ON NOW Tunes in the ON NOW app list, downloads it quietly, then asks once to install it. */
object Updater {
    private const val CONFIG = "https://onnowhub.com/launcher/api/launcher/config?device_id="
    const val ACTION = "tv.onnow.tunes.UPDATE_STATUS"
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var busy = false
    @Volatile private var lastCheck = 0L
    @Volatile private var later = ""          // version the customer put off, until the app is next opened
    private var dialog: Dialog? = null

    private fun parts(v: String) = v.split('.', '-').map { it.toIntOrNull() ?: 0 }
    fun newer(a: String, b: String): Boolean {
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    private fun file(ctx: Context, v: String) = File(ctx.cacheDir, "tunes-$v.apk")

    /** Called whenever the app comes to the front. */
    fun check(a: Activity) {
        if (busy || System.currentTimeMillis() - lastCheck < 15 * 60_000L) return
        busy = true; lastCheck = System.currentTimeMillis()
        Thread {
            runCatching {
                val mine = a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: "0"
                val id = "tunes-" + (Settings.Secure.getString(a.contentResolver, Settings.Secure.ANDROID_ID) ?: "box")
                val c = URL(CONFIG + id).openConnection() as HttpURLConnection; c.connectTimeout = 10_000; c.readTimeout = 20_000
                val apks = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("apks") ?: return@runCatching
                var best: JSONObject? = null
                for (i in 0 until apks.length()) {
                    val o = apks.getJSONObject(i)
                    if (o.optString("package_id") != a.packageName || o.optString("apk_url").isBlank()) continue
                    if (newer(o.optString("version_name"), best?.optString("version_name") ?: mine)) best = o
                }
                val o = best ?: return@runCatching
                val v = o.getString("version_name"); if (v == later) return@runCatching
                val f = file(a, v)
                if (!f.exists()) {
                    a.cacheDir.listFiles { x -> x.name.startsWith("tunes-") && x.name.endsWith(".apk") }?.forEach { it.delete() }
                    val tmp = File(a.cacheDir, "tunes-update.part")
                    val d = URL(o.getString("apk_url").replace(" ", "%20")).openConnection() as HttpURLConnection; d.connectTimeout = 15_000; d.readTimeout = 60_000
                    val want = d.contentLengthLong
                    d.inputStream.use { i -> tmp.outputStream().use { i.copyTo(it, 1 shl 16) } }
                    if ((want > 0 && tmp.length() != want) || a.packageManager.getPackageArchiveInfo(tmp.path, 0)?.packageName != a.packageName || !tmp.renameTo(f)) { tmp.delete(); return@runCatching }
                }
                ui.post { if (!a.isFinishing && !a.isDestroyed) ask(a, v, f) }
            }
            busy = false
        }.apply { isDaemon = true; start() }
    }

    private fun pill(a: Activity, label: String, primary: Boolean): TextView = TextView(a).apply {
        text = label; textSize = 22f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; isFocusable = true
        setPadding(52, 24, 52, 24)
        fun paint(on: Boolean) {
            setTextColor(if (primary || on) Color.rgb(6, 20, 40) else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 60f
                setColor(if (on) Color.WHITE else if (primary) Color.rgb(159, 227, 250) else Color.argb(40, 255, 255, 255))
                if (on) setStroke(6, Color.rgb(139, 123, 255))
            }
        }
        paint(false); setOnFocusChangeListener { _, f -> paint(f) }
    }

    private fun ask(a: Activity, v: String, f: File) {
        if (dialog?.isShowing == true) return
        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val note = TextView(a).apply { textSize = 20f; setTextColor(Color.rgb(200, 214, 240)); gravity = Gravity.CENTER; text = "Version $v is downloaded and ready. It only takes a moment." }
        val go = pill(a, "Update Now", true); val wait = pill(a, "Later", false)
        go.setOnClickListener { note.text = "Installing…  Press Install if your box asks."; go.isEnabled = false; install(a, f) { note.text = it; go.isEnabled = true } }
        wait.setOnClickListener { later = v; d.dismiss() }
        d.setContentView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.argb(235, 5, 7, 26)); setPadding(60, 60, 60, 60)
            addView(TextView(a).apply { text = "ON NOW TUNES"; textSize = 16f; letterSpacing = 0.25f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(159, 227, 250)); gravity = Gravity.CENTER })
            addView(TextView(a).apply { text = "Update Available"; textSize = 38f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, 18, 0, 18) })
            addView(note)
            addView(LinearLayout(a).apply {
                gravity = Gravity.CENTER; setPadding(0, 56, 0, 0)
                addView(go); addView(View(a), ViewGroup.LayoutParams(36, 1)); addView(wait)
            })
        })
        d.setOnKeyListener { _, code, e -> if (code == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_UP) { later = v; d.dismiss(); true } else false }
        dialog = d; d.show(); go.requestFocus()
    }

    private fun install(a: Activity, f: File, failed: (String) -> Unit) {
        Thread {
            val err = runCatching {
                val pi = a.packageManager.packageInstaller
                val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(a.packageName); setSize(f.length()) }
                val sid = pi.createSession(p)
                pi.openSession(sid).use { s ->
                    s.openWrite("tunes", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out, 1 shl 16) }; s.fsync(out) }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(PendingIntent.getBroadcast(a, sid, Intent(a, UpdateReceiver::class.java).setAction(ACTION), flags).intentSender)
                }
            }.exceptionOrNull()
            if (err != null) { f.delete(); lastCheck = 0L; ui.post { failed("The update couldn't be installed. It will try again next time you open ON NOW Tunes.") } }
        }.start()
    }

    fun failed(msg: String) = ui.post { dialog?.takeIf { it.isShowing }?.dismiss(); lastCheck = 0L }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            Updater.ACTION -> when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION") val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
                PackageInstaller.STATUS_SUCCESS -> {}
                else -> Updater.failed(i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty())
            }
            // Updated: bring Tunes straight back up where the box allows it.
            Intent.ACTION_MY_PACKAGE_REPLACED -> runCatching { ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}
