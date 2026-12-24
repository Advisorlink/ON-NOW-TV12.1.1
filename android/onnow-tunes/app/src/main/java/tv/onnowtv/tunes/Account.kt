package tv.onnowtv.tunes

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** The listener's ON NOW account: the same username and password as the other ON NOW apps. Only the sign-in pass is kept, never the password. */
object Account {
    private lateinit var ctx: Context
    var user by mutableStateOf("")
    var signedIn by mutableStateOf(false)
    var notice by mutableStateOf("")
    private val prefs get() = ctx.getSharedPreferences("tunes_account", Context.MODE_PRIVATE)
    const val QR_SITE = "https://onnowhub.com"
    private val HOSTS = listOf(BuildConfig.API_BASE, "https://onnowhub.com")

    fun init(c: Context) { ctx = c.applicationContext; user = prefs.getString("user", "").orEmpty(); signedIn = !prefs.getString("token", null).isNullOrEmpty() }

    /** Status code and body from the account service; the second address is only tried when the first can't be reached. */
    private fun call(path: String, token: String?, body: JSONObject?): Pair<Int, String> {
        var last: Exception? = null
        for (h in HOSTS) try {
            val b = Request.Builder().url(h + path).header("User-Agent", Net.UA)
            if (token != null) b.header("Authorization", "Bearer $token")
            if (body != null) b.post(body.toString().toRequestBody("application/json".toMediaType()))
            return Net.http.newCall(b.build()).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: java.io.IOException) { last = e }
        throw last ?: java.io.IOException("No connection")
    }

    suspend fun login(username: String, password: String) {
        val (code, body) = try { withContext(Dispatchers.IO) { call("/api/auth/login", null, JSONObject().put("username", username).put("password", password).put("client_id", BuildConfig.APPLICATION_ID).apply { if (isPhone(ctx)) put("otg", true) }) } }
            catch (e: java.io.IOException) { throw java.io.IOException("Can't reach the sign-in service. Check the internet connection and try again.") }
        val o = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
        val token = o.optString("access_token")
        if (code !in 200..299 || token.isEmpty()) throw java.io.IOException((o.opt("detail") as? String)?.takeIf { it.isNotBlank() } ?: "Sign-in failed ($code). Try again.")
        prefs.edit().putString("token", token).putString("user", username).apply()
        user = username; notice = ""; signedIn = true
    }

    /** On The Go one-month free trial, phones and tablets only. The words to show once it is over; empty while it is running. */
    var trialEnded by mutableStateOf("")
    /** Days left, shown once on the welcome page; 0 when there is nothing to show. */
    var trialWelcome by mutableStateOf(0)
    fun welcomed() { ctx.getSharedPreferences("otg_trial", Context.MODE_PRIVATE).edit().putString("welcomed", user).apply(); trialWelcome = 0 }

    /** No answer (no internet) leaves things as they were. */
    suspend fun trial() {
        if (!isPhone(ctx)) { trialEnded = ""; return }
        val p = ctx.getSharedPreferences("otg_trial", Context.MODE_PRIVATE)
        trialEnded = p.getString("ended", "").orEmpty()
        val token = prefs.getString("token", null)?.takeIf { it.isNotEmpty() } ?: return
        val (code, body) = runCatching { withContext(Dispatchers.IO) { call("/api/otg/trial", token, null) } }.getOrNull() ?: return
        if (code != 200) return
        val d = runCatching { JSONObject(body) }.getOrNull() ?: return
        trialEnded = if (d.optBoolean("ok", true)) "" else d.optString("message").ifBlank { "Your one-month free trial has ended. Please contact Jason to upgrade." }
        p.edit().putString("ended", trialEnded).apply()
        trialWelcome = if (trialEnded.isEmpty() && !d.optBoolean("full") && p.getString("welcomed", null) != user) d.optInt("days_left") else 0
        if (trialEnded.isNotEmpty()) Playback.stop()
    }

    /** On start: an account that has been switched off or has run out goes back to sign-in. No internet leaves things as they are. */
    suspend fun check() {
        val token = prefs.getString("token", null)?.takeIf { it.isNotEmpty() } ?: return
        val code = runCatching { withContext(Dispatchers.IO) { call("/api/auth/me", token, null).first } }.getOrNull() ?: return
        if (code == 401 || code == 403) signOut("Please sign in again to keep listening.")
    }

    /** Asks the phone sign-in service; null when it can't be reached or says no. */
    suspend fun qr(path: String, body: JSONObject): JSONObject? = withContext(Dispatchers.IO) {
        // Always the address the phone page lives on, so the box and the phone talk to the same place.
        runCatching {
            val r = Request.Builder().url(QR_SITE + path).header("User-Agent", Net.UA).post(body.toString().toRequestBody("application/json".toMediaType())).build()
            Net.http.newCall(r).execute().use { if (it.code == 200) JSONObject(it.body?.string().orEmpty()) else null }
        }.getOrNull()
    }

    /** Takes over the session a phone signed in for this box. */
    fun adopt(d: JSONObject) {
        val t = d.optString("access_token"); if (t.isEmpty()) return
        val u = d.optJSONObject("account")?.optString("username").orEmpty()
        prefs.edit().putString("token", t).putString("user", u).apply()
        user = u; notice = ""; signedIn = true
    }

    fun signOut(why: String = "") {
        prefs.edit().remove("token").apply()
        Playback.stop(); Nav.dj = false; Nav.account = false; Nav.pickFor = null; Nav.newList = false; Nav.importLink = null; Nav.exitAsk = false; Nav.tab("home")
        notice = why; signedIn = false
    }
}

@Composable
fun LoginField(value: String, onChange: (String) -> Unit, hint: String, icon: ImageVector, tag: String, password: Boolean = false, requester: FocusRequester? = null, onDone: (() -> Unit)? = null) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().height(50.dp).clip(shape).background(Color(0xFF0A0E1C)).border(if (focused) 2.dp else 1.dp, if (focused) Brand else Color.White.copy(alpha = 0.14f), shape).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(17.dp), tint = if (focused) Brand else Txt3); Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(hint, 15.sp, FontWeight.Medium, Txt3)
            BasicTextField(value, onChange, Modifier.fillMaxWidth().then(if (requester != null) Modifier.focusRequester(requester) else Modifier).onFocusChanged { focused = it.isFocused }.testTag(tag), singleLine = true,
                textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), cursorBrush = SolidColor(Brand),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
                keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }))
        }
    }
}

@Composable
fun LoginScreen() {
    val tv = LocalTv.current
    if (tv) { TvLogin(); return }
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf(Account.user) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(Account.notice) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) { delay(200); runCatching { fr.requestFocus() } } }
    val submit = {
        if (user.isBlank() || pass.isEmpty()) error = "Enter your username and password to continue."
        else if (!busy) { busy = true; error = ""; scope.launch { runCatching { Account.login(user.trim(), pass) }.onFailure { error = it.message ?: "Sign-in failed. Try again." }; busy = false } }
    }
    val form: @Composable () -> Unit = {
        val shape = RoundedCornerShape(18.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(Color(0xE610162C)).border(1.5.dp, Brand.copy(alpha = 0.45f), shape).padding(24.dp).testTag("login-form")) {
            Kicker("Sign in")
            T("Sign in to your account", 23.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp), spacing = (-0.5).sp)
            T("Use the username and password you were given by ON NOW TV.", 12.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 5.dp, bottom = 18.dp), lines = 2)
            Mono("Username", 9.sp, Txt2, Modifier.padding(bottom = 6.dp))
            LoginField(user, { user = it; error = "" }, "Enter your username", Lucide.User, "login-username-input", requester = fr)
            Mono("Password", 9.sp, Txt2, Modifier.padding(top = 14.dp, bottom = 6.dp))
            LoginField(pass, { pass = it; error = "" }, "Enter your password", Lucide.Lock, "login-password-input", password = true, onDone = { submit() })
            if (error.isNotEmpty()) T(error, 12.5.sp, FontWeight.SemiBold, Color(0xFFFF9B9B), Modifier.padding(top = 12.dp).testTag("login-error"), lines = 3)
            Row(Modifier.padding(top = 18.dp)) { PillButton(if (busy) "Signing in…" else "Sign In", Lucide.LogIn, true, "login-submit-button") { submit() } }
            T("Need an account? Contact ON NOW TV support.", 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 16.dp))
        }
    }
    val pitch: @Composable () -> Unit = {
        if (tv) Logo(true) else OtgLogo(190.dp)
        T("All your music,\nin one place.", if (tv) 44.sp else 30.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = if (tv) 26.dp else 18.dp), lines = 2, spacing = (-1.4).sp)
        T("Original recordings, charts, radio, podcasts and your own playlists.", if (tv) 15.sp else 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 3)
    }
    Box(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF0F2C50), 0.6f to Color.Transparent)).testTag("login-screen")) {
        if (tv) Row(Modifier.fillMaxSize().padding(horizontal = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { pitch() }
            Spacer(Modifier.width(60.dp))
            Box(Modifier.width(390.dp)) { form() }
        } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 28.dp)) {
            pitch(); Spacer(Modifier.height(26.dp)); form()
        }
    }
}

/** "Are you sure?" before leaving the app from the home screen. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ExitAsk() {
    val act = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { fr.requestFocus() } }
    BackHandler { Nav.exitAsk = false }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { Nav.exitAsk = false } }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 420.dp).fillMaxWidth().clip(shape).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.55f), shape)
            .pointerInput(Unit) { detectTapGestures { } }.padding(22.dp).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("exit-dialog")) {
            Kicker("Leaving so soon?")
            T("Are you sure you want to exit ON NOW Tunes?", 21.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp), lines = 2, spacing = (-0.4).sp)
            T(if (Playback.current != null) "The music will stop." else "You can come back any time.", 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Stay", Lucide.Music, true, "exit-stay-button", requester = fr) { Nav.exitAsk = false }
                PillButton("Exit", Lucide.LogOut, tag = "exit-confirm-button") { Nav.exitAsk = false; Playback.stop(); act?.finish() }
            }
        }
    }
}

/** Megabits per second, measured by downloading for a few seconds. */
suspend fun speedTest(): Double = withContext(Dispatchers.IO) {
    Net.http.newCall(Request.Builder().url("https://speed.cloudflare.com/__down?bytes=60000000").header("User-Agent", Net.UA).build()).execute().use { r ->
        if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
        val src = r.body!!.byteStream(); val buf = ByteArray(64 * 1024); var total = 0L; val t0 = System.nanoTime()
        while (System.nanoTime() - t0 < 6_000_000_000L) { val n = src.read(buf); if (n < 0) break; total += n }
        total * 8 / 1e6 / ((System.nanoTime() - t0) / 1e9)
    }
}

/** The round account button: the first letter of the username. */
@Composable
fun AvatarButton(size: androidx.compose.ui.unit.Dp = 46.dp) {
    Press({ Nav.account = true }, tag = "account-button", shape = androidx.compose.foundation.shape.CircleShape, lift = 1.08f) { f ->
        Box(Modifier.size(size).background(Brush.linearGradient(listOf(Color(0xFF2A3260), Color(0xFF0D2A4A)))).then(if (f) Modifier else Modifier.border(1.5.dp, Brush.linearGradient(listOf(Color(0xFF48BBFA), Brand)), androidx.compose.foundation.shape.CircleShape)), contentAlignment = Alignment.Center) {
            T(Account.user.take(1).uppercase().ifEmpty { "?" }, (size.value * 0.4f).sp, FontWeight.ExtraBold, BrandHi)
        }
    }
}

/** Opens from the account button: who is signed in, speed test, player style and sign out. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun AccountPanel() {
    val scope = rememberCoroutineScope()
    var speed by remember { mutableStateOf("Check the internet speed on this device") }
    var testing by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { fr.requestFocus() } }
    BackHandler { Nav.account = false }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { Nav.account = false } }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 440.dp).fillMaxWidth().clip(shape).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.55f), shape)
            .pointerInput(Unit) { detectTapGestures { } }.padding(20.dp).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("account-panel")) {
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).background(Brush.linearGradient(listOf(Color(0xFF48BBFA), Brand)), androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) { T(Account.user.take(1).uppercase().ifEmpty { "?" }, 22.sp, FontWeight.ExtraBold, Ink) }
                Spacer(Modifier.width(14.dp))
                Column { Kicker("Signed in as"); T(Account.user.ifEmpty { "Your account" }, 22.sp, FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).testTag("account-username"), spacing = (-0.4).sp) }
            }
            PickRow("Speed Test", speed, Lucide.Gauge, "account-speed-test", fr) {
                if (!testing) { testing = true; speed = "Testing… about six seconds"
                    scope.launch { speed = runCatching { speedTest() }.fold({ "%.0f Mbps  ·  %s".format(it, if (it >= 5) "plenty for music" else if (it >= 1.5) "fine for music" else "slow, songs may pause") }, { "Couldn't test. Check the internet connection." }); testing = false } }
            }
            PickRow("Player Style", listOf("Spinning CD", "Record player", "Cover only")[Store.skin] + "  ·  press to change", Lucide.Disc3, "account-player-style", null) { Store.cycleSkin() }
            PickRow("Sign Out", "Go back to the sign-in screen", Lucide.LogOut, "account-sign-out", null) { Account.signOut() }
            PickRow("Close", "Back to the music", Lucide.X, "account-close", null) { Nav.account = false }
        }
    }
}
