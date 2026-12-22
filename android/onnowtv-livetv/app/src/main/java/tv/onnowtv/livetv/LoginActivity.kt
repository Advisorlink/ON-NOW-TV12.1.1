package tv.onnowtv.livetv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.onnowtv.livetv.data.AuthStore
import tv.onnowtv.livetv.data.XtreamRepository
import java.net.HttpURLConnection
import java.net.URL

/**
 * First-launch sign-in.
 *
 * v2.14.5 — Two-stage authentication:
 *   1. Attempt a Vesper login (`/api/auth/login`) using the entered
 *      credentials.  If the account has an Xtream Codes mapping
 *      (`xtream_username` + `xtream_password` set by the operator on
 *      the launcher-backend admin), the backend returns those in the
 *      response `iptv` block — we save the MAPPED creds to
 *      [AuthStore], NOT what the user typed.  The client sees only
 *      their memorable Vesper login (e.g. "Damo26") but the Live TV
 *      app authenticates against the provider with the real creds.
 *   2. Any failure (Vesper 401 / no mapping / network down) falls
 *      through to the legacy pass-through: whatever the user typed
 *      is treated directly as their Xtream username + password.
 *      Preserves backwards compatibility with the previous flow —
 *      customers whose operator hasn't set up the mapping (or who
 *      are on a self-provisioned build) still work exactly as before.
 *
 * The provider auth check itself happens later in MainActivity
 * (bundle fetch).  If the provider rejects whatever creds we saved,
 * MainActivity bounces the user back here with an "auth error" —
 * unchanged since v2.9.14.
 */
class LoginActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(if (PhoneMode.isPhone(newBase)) PhoneMode.canvas(newBase) else tvCanvas(newBase))

    /** Every TV draws this screen 1280 across, so the card lands on the one painted into the backdrop. */
    private fun tvCanvas(base: android.content.Context): android.content.Context {
        val dm = base.resources.displayMetrics
        val cfg = android.content.res.Configuration(base.resources.configuration)
        cfg.fontScale = 1f; cfg.densityDpi = Math.round(160f * maxOf(dm.widthPixels, dm.heightPixels) / 1280f)
        return base.createConfigurationContext(cfg)
    }

    private var qrPane: View? = null
    private var formPane: View? = null
    private var qrJob: kotlinx.coroutines.Job? = null


    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var loginBtn: View
    private lateinit var loginBtnLabel: TextView
    private lateinit var statusText: TextView
    private lateinit var showPassToggle: TextView
    @Volatile private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // v2.16.7 — Restore the normal NoActionBar theme AFTER the
        // manifest-declared Splash theme has already painted the
        // login-screen backdrop instantly.  Must run before
        // super.onCreate so subsequent theming is correct.
        setTheme(R.style.Theme_OnNowLiveTV_NoActionBar)
        super.onCreate(savedInstanceState)
        PhoneMode.upright(this)
        setContentView(R.layout.activity_login)

        usernameField = findViewById(R.id.login_username)
        passwordField = findViewById(R.id.login_password)
        loginBtn = findViewById(R.id.login_submit)
        loginBtnLabel = findViewById(R.id.login_submit_label)
        statusText = findViewById(R.id.login_status)
        showPassToggle = findViewById(R.id.login_show_pass)

        loginBtn.setOnClickListener { proceed() }
        showPassToggle.setOnClickListener { togglePasswordVisibility() }

        // v2.16.22 — On-screen keyboard "Next" from the username
        // field must jump focus to the password field (used to drop
        // focus + hide the IME instead, forcing the user to grab a
        // mouse).  Explicit editor-action listener guarantees it
        // works on every Android TV OEM, not just the ones that
        // honour `imeOptions="actionNext"` layout attr.
        usernameField.setOnEditorActionListener { _, actionId, event ->
            val isNext = actionId == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT ||
                (event != null && event.keyCode == android.view.KeyEvent.KEYCODE_ENTER)
            if (isNext) {
                passwordField.requestFocus()
                // Move the cursor to the end if the field already
                // has text (e.g. autofill filled it in).
                passwordField.setSelection(passwordField.text?.length ?: 0)
                // Keep the IME open on the password field so the
                // user can start typing immediately without a
                // second tap.
                val imm = getSystemService(INPUT_METHOD_SERVICE)
                    as? android.view.inputmethod.InputMethodManager
                imm?.showSoftInput(passwordField,
                    android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                true
            } else false
        }
        // "Done" on the password field triggers the sign-in click
        // directly instead of just closing the keyboard.
        passwordField.setOnEditorActionListener { _, actionId, event ->
            val isDone = actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                actionId == android.view.inputmethod.EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == android.view.KeyEvent.KEYCODE_ENTER)
            if (isDone) {
                proceed()
                true
            } else false
        }

        usernameField.requestFocus()

        val authError = intent?.getStringExtra(EXTRA_AUTH_ERROR)?.takeIf { it.isNotBlank() }
        authError?.let { msg ->
            statusText.text = msg
            statusText.visibility = View.VISIBLE
        }

        // TV layout only: scan-to-sign-in first, the remote form one press away.
        qrPane = findViewById(R.id.login_qr_pane)
        formPane = findViewById(R.id.login_form_pane)
        if (qrPane != null) {
            findViewById<View>(R.id.login_use_remote).setOnClickListener { showPane(remote = true) }
            findViewById<View>(R.id.login_use_phone).setOnClickListener { showPane(remote = false) }
            showPane(remote = authError != null)
            qrJob = CoroutineScope(Dispatchers.Main).launch { phoneSignIn() }
        }
    }

    override fun onDestroy() { qrJob?.cancel(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (qrPane != null && formPane?.visibility == View.VISIBLE && !busy) showPane(remote = false) else super.onBackPressed()
    }

    private fun showPane(remote: Boolean) {
        qrPane?.visibility = if (remote) View.GONE else View.VISIBLE
        formPane?.visibility = if (remote) View.VISIBLE else View.GONE
        if (remote) usernameField.requestFocus() else findViewById<View>(R.id.login_use_remote).requestFocus()
    }

    /** Draws the code and the line under it. `link` empty = no code to show. */
    internal fun showQr(link: String, state: String) {
        val img = findViewById<android.widget.ImageView>(R.id.login_qr) ?: return
        val off = findViewById<TextView>(R.id.login_qr_off)
        val bmp = link.takeIf { it.isNotEmpty() }?.let { qrBitmap(it) }
        img.setImageBitmap(bmp)
        off.visibility = if (bmp == null) View.VISIBLE else View.GONE
        off.text = if (state == "off") "Scan sign-in can't be reached right now." else "Getting your code ready\u2026"
        findViewById<TextView>(R.id.login_qr_status).text = when (state) {
            "opened" -> "Phone connected.\nFinish signing in there."
            "off" -> "Can't reach ON NOW right now.\nUse the remote instead."
            "starting" -> "Getting your code ready\u2026\nOne moment."
            "done" -> "Signed in.\nLoading your channels\u2026"
            else -> "Works on Wi-Fi or mobile data.\nWaiting for your phone\u2026"
        }
    }

    private fun qrBitmap(text: String): android.graphics.Bitmap? = runCatching {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 0))
        val cell = 12
        val px = IntArray(m.width * cell * m.height * cell)
        for (y in 0 until m.height * cell) for (x in 0 until m.width * cell) px[y * m.width * cell + x] = if (m.get(x / cell, y / cell)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        android.graphics.Bitmap.createBitmap(px, m.width * cell, m.height * cell, android.graphics.Bitmap.Config.RGB_565)
    }.getOrNull()

    /** Shows a code, then asks the service every two seconds until a phone has signed in; a fresh code replaces one that runs out. */
    private suspend fun phoneSignIn() {
        while (true) {
            val s = withContext(Dispatchers.IO) { ask("/api/tv-signin/start", JSONObject().put("app", "live")) }
            val code = s?.optString("code").orEmpty()
            if (code.isEmpty()) { showQr("", "off"); kotlinx.coroutines.delay(15000); continue }
            val link = XtreamRepository.BACKEND_BASE.trimEnd('/') + s!!.optString("path")
            showQr(link, "waiting")
            while (true) {
                kotlinx.coroutines.delay(2000)
                if (busy) continue
                val p = withContext(Dispatchers.IO) { ask("/api/tv-signin/poll/$code", JSONObject().put("secret", s.optString("secret"))) } ?: continue
                when (p.optString("status")) {
                    "done" -> {
                        val l = p.optJSONObject("live_login")
                        val u = l?.optString("username").orEmpty(); val pw = l?.optString("password").orEmpty()
                        if (u.isEmpty() || pw.isEmpty()) break
                        busy = true; showQr(link, "done")
                        finishSignIn(u, pw)
                        return
                    }
                    "expired" -> break
                    "opened" -> showQr(link, "opened")
                }
            }
        }
    }

    /** POST to the ON NOW service; null when it can't be reached or says no. */
    private fun ask(path: String, body: JSONObject): JSONObject? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(XtreamRepository.BACKEND_BASE.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = 8000; readTimeout = 8000; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toString().toByteArray()) }
            }
            if (conn.responseCode != 200) null else JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun togglePasswordVisibility() {
        val showing = passwordField.inputType ==
            (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        passwordField.inputType = if (showing) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        showPassToggle.text = if (showing) "Show" else "Hide"
        passwordField.setSelection(passwordField.text?.length ?: 0)
    }

    /**
     * v2.14.5 — Save AFTER attempting to swap the entered
     * memorable-name creds for real Xtream provider creds via the
     * Vesper backend mapping.  Falls back to pass-through save on
     * any error so the app never bricks itself waiting on network.
     */
    private fun proceed() {
        if (busy) return
        val u = usernameField.text.toString().trim()
        val p = passwordField.text.toString().trim()
        if (u.isBlank() || p.isBlank()) {
            statusText.text = "Please enter both your username and password."
            statusText.visibility = View.VISIBLE
            return
        }
        busy = true
        statusText.text = "Signing in\u2026"
        statusText.visibility = View.VISIBLE
        loginBtn.isEnabled = false
        val ctx = this
        CoroutineScope(Dispatchers.Main).launch {
            val mapped = withContext(Dispatchers.IO) { resolveXtreamMapping(u, p) }
            // If the backend returned a mapping, use those creds;
            // otherwise use exactly what the user typed (legacy path).
            val (saveUser, savePass) = mapped ?: (u to p)
            finishSignIn(saveUser, savePass)
        }
    }

    /** Saves the provider login, offers a cloud backup if there is one, then opens the app. */
    private suspend fun finishSignIn(saveUser: String, savePass: String) {
        val ctx = this
        run {
            AuthStore.saveCredentials(ctx, saveUser, savePass)

            // v2.16.12 — On successful sign-in, check the cloud
            // backup keyed by this Xtream login.  If a snapshot
            // exists we prompt the user before restoring, per user
            // preference (Vesper-style popup rather than silent).
            statusText.text = "Checking backups\u2026"
            val snap = withContext(Dispatchers.IO) {
                pullSnapshotBlocking(ctx)
            }
            if (snap != null &&
                tv.onnowtv.livetv.data.SyncManager
                    .isRestorableSnapshot(snap)) {
                showRestorePrompt(ctx, snap)
            } else {
                launchMain(ctx)
            }
        }
    }

    /** Blocking cloud-backup fetch.  Called from IO. */
    private fun pullSnapshotBlocking(ctx: android.content.Context): org.json.JSONObject? {
        val out = java.util.concurrent.atomic.AtomicReference<org.json.JSONObject?>(null)
        val latch = java.util.concurrent.CountDownLatch(1)
        tv.onnowtv.livetv.data.SyncManager.pullOnce(ctx) { snap ->
            out.set(snap)
            latch.countDown()
        }
        try {
            latch.await(6, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: Throwable) {
            // Fall through with whatever we got (probably null).
        }
        return out.get()
    }

    private fun showRestorePrompt(
        ctx: android.content.Context,
        snap: org.json.JSONObject,
    ) {
        val favCount = snap.optJSONArray("favourites")?.length() ?: 0
        val colCount = snap.optJSONArray("collections")?.length() ?: 0
        val remCount = snap.optJSONArray("reminders")?.length() ?: 0
        val parts = mutableListOf<String>()
        if (favCount > 0) parts.add("$favCount favourite${if (favCount != 1) "s" else ""}")
        if (colCount > 0) parts.add("$colCount collection${if (colCount != 1) "s" else ""}")
        if (remCount > 0) parts.add("$remCount reminder${if (remCount != 1) "s" else ""}")

        // v2.16.15 — Replaced the stock AlertDialog with the same
        // brand-styled ActionSheetDialog used across the rest of
        // the app (channel long-press, sign-out, etc.) so the
        // popup no longer looks like a bare Android system dialog.
        val body = buildString {
            append("We found a backup of your data on the cloud:\n\n")
            for (p in parts) append("•  ").append(p).append('\n')
            append("\nRestore them onto this device?")
        }

        tv.onnowtv.livetv.ui.ActionSheetDialog(this)
            .title("Restore your data?")
            .subtitle("Cloud backup found")
            .body(body)
            .item("Restore", icon = "↺") {
                statusText.text = "Restoring\u2026"
                CoroutineScope(Dispatchers.Main).launch {
                    withContext(Dispatchers.IO) {
                        tv.onnowtv.livetv.data.SyncManager
                            .applySnapshot(ctx, snap)
                    }
                    launchMain(ctx)
                }
            }
            .item("Start fresh", icon = "✕") {
                launchMain(ctx)
            }
            .show()
            .apply {
                // The action-sheet is cancelable by default; if the
                // user hits BACK we still need to leave the login
                // screen behind so the flow doesn't wedge.  If they
                // picked an action explicitly the dismiss listener
                // fires AFTER launchMain has already been called
                // above — `finish()` inside launchMain means this
                // no-ops harmlessly.
                setOnDismissListener {
                    if (!isFinishing) launchMain(ctx)
                }
            }
    }

    private fun launchMain(ctx: android.content.Context) {
        startActivity(
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        overridePendingTransition(0, 0)
        finish()
    }

    /**
     * POST /api/auth/login on the Vesper backend.  Returns the
     * (xtream_username, xtream_password) pair when the account has
     * a mapping; null on any failure (network down, 401, no
     * mapping, malformed response).  Never throws — always returns
     * quickly so the login UI stays responsive on flaky networks.
     */
    private fun resolveXtreamMapping(username: String, password: String): Pair<String, String>? {
        val base = XtreamRepository.BACKEND_BASE.trimEnd('/')
        val url = URL("$base/api/auth/login")
        val body = JSONObject().apply {
            put("username", username)
            put("password", password)
            put("client_id", "livetv")
        }.toString()
        var conn: HttpURLConnection? = null
        return try {
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            if (code != 200) return null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            val iptv = root.optJSONObject("iptv") ?: return null
            val xu = iptv.optString("xtream_username", "").trim()
            val xp = iptv.optString("xtream_password", "").trim()
            if (xu.isEmpty() || xp.isEmpty()) null else (xu to xp)
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    companion object {
        const val EXTRA_AUTH_ERROR = "auth_error"
    }
}
