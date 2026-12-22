package tv.onnowtv.tunes

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private val CardBg = Color(0xFF10243A)
private val QrCyan = Color(0xFF6FD6FF)

/** TV sign-in: a code to scan with a phone, with the remote as the other way in. Keeps asking the service until the phone has signed in. */
@Composable
fun TvLogin() {
    var link by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("starting") }
    LaunchedEffect(Unit) {
        while (true) {
            val s = Account.qr("/api/tv-signin/start", JSONObject().put("app", APP))
            val code = s?.optString("code").orEmpty()
            if (code.isEmpty()) { link = ""; state = "off"; delay(15000); continue }
            link = SITE + s!!.optString("path"); state = "waiting"
            while (true) {
                delay(2000)
                val p = Account.qr("/api/tv-signin/poll/$code", JSONObject().put("secret", s.optString("secret"))) ?: continue
                when (p.optString("status")) {
                    "done" -> { Account.adopt(p); return@LaunchedEffect }
                    "expired" -> break
                    "opened" -> state = "opened"
                }
            }
        }
    }
    TvLoginCard(link, state)
}

/** The card sits exactly over the one painted into the backdrop picture (1280-wide canvas). */
@Composable
fun TvLoginCard(link: String, state: String, startOnRemote: Boolean = false) {
    var remote by remember { mutableStateOf(startOnRemote) }
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxSize().background(Color(0xFF05080F)).testTag("login-screen")) {
        Image(painterResource(R.drawable.login_qr_backdrop), null, Modifier.fillMaxSize().testTag("login-backdrop"), contentScale = ContentScale.Crop)
        Box(Modifier.offset(259.dp, 229.dp).size(762.dp, 391.dp).clip(shape).background(CardBg).border(1.dp, QrCyan.copy(alpha = 0.35f), shape)) {
            if (remote) RemotePane { remote = false } else QrPane(link, state) { remote = true }
        }
    }
}

@Composable
private fun QrPane(link: String, state: String, onRemote: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(250); runCatching { fr.requestFocus() } }
    Row(Modifier.fillMaxSize().testTag("login-qr-pane")) {
        Box(Modifier.padding(start = 34.dp, top = 46.dp).size(262.dp).clip(RoundedCornerShape(20.dp)).background(Color.White), contentAlignment = Alignment.Center) {
            when {
                link.isNotEmpty() -> QrCode(link, Modifier.size(236.dp))
                state == "off" -> T("Scan sign-in can't be reached right now.", 15.sp, FontWeight.Bold, CardBg, Modifier.padding(24.dp).testTag("login-qr-off"), lines = 3, align = TextAlign.Center)
                else -> Spinner()
            }
        }
        Box(Modifier.padding(start = 33.dp, top = 31.dp).width(1.dp).height(329.dp).background(Color.White.copy(alpha = 0.14f)))
        Column(Modifier.fillMaxHeight().padding(start = 31.dp, top = 34.dp, end = 30.dp, bottom = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Smartphone, null, Modifier.size(34.dp), tint = QrCyan); Spacer(Modifier.width(10.dp))
                T("Scan with your phone.", 21.sp, FontWeight.Bold)
            }
            T("Scan the QR code and sign in\non your phone.", 18.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 14.dp), lines = 2)
            val box = RoundedCornerShape(12.dp)
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().clip(box).background(Color(0xFF102F47)).border(1.dp, QrCyan.copy(alpha = 0.7f), box).padding(horizontal = 16.dp, vertical = 14.dp)) {
                T(when (state) {
                    "opened" -> "Phone connected.\nFinish signing in there."
                    "off" -> "Can't reach ON NOW right now.\nUse the remote instead."
                    "starting" -> "Getting your code ready…\nOne moment."
                    else -> "Works on Wi-Fi or mobile data.\nWaiting for your phone…"
                }, 15.5.sp, FontWeight.Bold, QrCyan, Modifier.testTag("login-qr-status"), lines = 2)
            }
            T("No more fighting with the remote.", 14.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 14.dp))
            Spacer(Modifier.weight(1f))
            WideButton("Sign in with remote", "login-use-remote", fr, onRemote)
        }
    }
}

/** The wide outlined button from the design; fills in when the remote is on it. */
@Composable
private fun WideButton(label: String, tag: String, fr: FocusRequester, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth(), tag, shape = CircleShape, lift = 1.03f, requester = fr) { f ->
        Row(Modifier.fillMaxWidth().height(44.dp).background(if (f) QrCyan else Color(0xFF12364B)).border(1.5.dp, if (f) Color.White else QrCyan, CircleShape), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            val fg = if (f) Color(0xFF04121D) else Color.White
            T(label, 16.sp, FontWeight.Bold, fg); Spacer(Modifier.width(10.dp)); Icon(Lucide.ArrowRight, null, Modifier.size(17.dp), tint = fg)
        }
    }
}

@Composable
private fun RemotePane(onPhone: () -> Unit) {
    var u by remember { mutableStateOf("") }
    var p by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(NOTICE()) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(250); runCatching { fr.requestFocus() } }
    val go = { if (!busy) { if (u.isBlank() || p.isEmpty()) err = "Enter your username and password" else { busy = true; err = ""; scope.launch { err = signIn(u.trim(), p) ?: ""; busy = false } } } }
    Row(Modifier.fillMaxSize().padding(34.dp).testTag("login-remote-pane")) {
        Column(Modifier.width(270.dp).fillMaxHeight()) {
            T("Sign in with\nyour remote.", 26.sp, FontWeight.ExtraBold, lines = 2)
            T("Use the username and password you were given by ON NOW TV.", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 3)
            Spacer(Modifier.weight(1f))
            PillButton("Use my phone instead", Lucide.ArrowLeft, tag = "login-use-phone") { onPhone() }
        }
        Spacer(Modifier.width(34.dp))
        Column(Modifier.weight(1f)) {
            Entry(u, { u = it; err = "" }, "Username", "login-username", fr)
            Spacer(Modifier.height(12.dp))
            Entry(p, { p = it; err = "" }, "Password", "login-password", password = true, onDone = go)
            if (err.isNotEmpty()) T(err, 13.sp, FontWeight.SemiBold, Color(0xFFFF8FA3), Modifier.padding(top = 12.dp).testTag("login-error"), lines = 2)
            Spacer(Modifier.height(18.dp))
            if (busy) Spinner(size = 30.dp) else PillButton("Sign in", Lucide.LogIn, primary = true, tag = "login-submit") { go() }
        }
    }
}

private const val APP = "music"
private const val SITE = Account.QR_SITE
private fun NOTICE() = Account.notice
private suspend fun signIn(u: String, p: String): String? = runCatching { Account.login(u, p) }.exceptionOrNull()?.let { it.message ?: "Sign-in failed. Try again." }

@Composable
private fun Entry(v: String, set: (String) -> Unit, hint: String, tag: String, fr: FocusRequester? = null, password: Boolean = false, onDone: (() -> Unit)? = null) =
    LoginField(v, set, hint, if (password) Lucide.Lock else Lucide.User, tag, password, fr, onDone)
