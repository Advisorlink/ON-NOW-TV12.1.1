package tv.rebornplay

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import tv.vesper.app.R
import kotlinx.coroutines.launch

/** "Subscription expiring soon": shown once the provider's expiry date is within WARN_DAYS, until snoozed. */
object Expiry {
    const val WARN_DAYS = 30
    private const val DAY = 86_400_000L
    /** The provider's expiry (ms), set by every sign-in check; null when the account has no end date. */
    var at: Long? by mutableStateOf(null)
    var open by mutableStateOf(false)
    var status by mutableStateOf("Active")
    var connections: Int? by mutableStateOf(null)
    fun expiring(): Boolean = at?.let { it - System.currentTimeMillis() <= WARN_DAYS * DAY } ?: false
    /** 0 the notice, 1 renew, 2 contact (both show the support code). */
    var view by mutableStateOf(0)
    /** 0 Renew, 1 Remind me later, 2 Contact us, 3 Hide for 7 days. */
    var sel by mutableStateOf(0)
    var hide by mutableStateOf(false)
    private var armed = false
    /** Remind me later: gone until the app is next opened. */
    var dismissed = false
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reborn_expiry", Context.MODE_PRIVATE)
    fun note(expDate: String?) { at = expDate?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1000 } }
    fun days(): Int = (((at ?: 0L) - System.currentTimeMillis()) / DAY).toInt().coerceAtLeast(0)
    fun date(): String = java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.UK).format(java.util.Date(at ?: 0L))
    fun maybeShow(ctx: Context) {
        val t = at ?: return; val now = System.currentTimeMillis()
        if (open || dismissed || t - now > WARN_DAYS * DAY || now < prefs(ctx).getLong("snooze", 0L)) return
        view = 0; sel = 0; hide = false; armed = false; open = true
    }
    /** Hides it until the app is next opened, or for a week when ticked (never past the day before expiry). */
    fun close(ctx: Context) {
        val now = System.currentTimeMillis()
        if (hide) prefs(ctx).edit().putLong("snooze", minOf(now + 7 * DAY, maxOf(now + 3_600_000L, (at ?: now) - DAY))).apply() else dismissed = true
        open = false; view = 0
    }
    fun key(ctx: Context, e: KeyEvent): Boolean {
        if (!open) return false
        val down = e.type == KeyEventType.KeyDown
        when (e.key) {
            Key.DirectionLeft -> if (down && view == 0 && sel in 1..2) sel--
            Key.DirectionRight -> if (down && view == 0 && sel in 0..1) sel++
            Key.DirectionDown -> if (down && view == 0) sel = 3
            Key.DirectionUp -> if (down && view == 0 && sel == 3) sel = 1
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                if (down) { if (e.nativeKeyEvent.repeatCount == 0) armed = true }
                else if (armed) { armed = false
                    if (view != 0) view = 0 else when (sel) { 0 -> view = 1; 2 -> view = 2; 3 -> hide = !hide; else -> close(ctx) } }
            Key.Back, Key.Escape -> return false
        }
        return true
    }
}

@Composable
fun ExpiryButton(icon: ImageVector, label: String, on: Boolean, primary: Boolean = false) {
    val fg = if (primary) Color(0xFF04233A) else Color.White
    Row(Modifier.height(48.dp).focusScale(on, 1.06f).pillFocus(on).clip(CircleShape)
        .background(if (primary) Brush.verticalGradient(listOf(Color(0xFF7FE3FF), Color(0xFF35B6F2))) else Brush.verticalGradient(listOf(Color(0xB30A1838), Color(0xB30A1838))))
        .border(if (on) 2.5.dp else 1.5.dp, if (on) Color.White else Color.White.copy(alpha = 0.55f), CircleShape).padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(9.dp))
        Text(label, color = fg, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
    }
}

@Composable
private fun ExpiryDate() {
    Row(Modifier.padding(top = 18.dp, bottom = 22.dp).clip(CircleShape).background(Color(0x383C78DC)).border(1.dp, Color(0x6678B4FF), CircleShape).padding(horizontal = 22.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.CalendarDays, null, Modifier.size(16.dp), tint = Color.White); Spacer(Modifier.width(9.dp))
        Text(buildAnnotatedString { append("Expires on "); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(Expiry.date()) } }, color = Color.White, fontFamily = Geist, fontSize = 15.sp)
    }
}

@Composable
fun ExpiryDialog(onHome: Boolean, resumeTick: Int) {
    val ctx = LocalContext.current
    LaunchedEffect(Expiry.at, onHome, resumeTick) { if (onHome) { kotlinx.coroutines.delay(1500); Expiry.maybeShow(ctx) } }
    if (!Expiry.open) return
    BackHandler { if (Expiry.view != 0) Expiry.view = 0 else Expiry.close(ctx) }
    val shape = RoundedCornerShape(30.dp); val days = Expiry.days()
    Box(Modifier.fillMaxSize().background(Color(0x9E030814)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(680.dp).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF143F7A), Color(0xFF0A1A3C), Color(0xFF081430))))
            .border(1.5.dp, Color(0x8C6EC8FF), shape).padding(start = 36.dp, end = 36.dp, top = 32.dp, bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (Expiry.view == 0) {
                Icon(Lucide.CalendarClock, null, Modifier.size(62.dp), tint = Color(0xFF6FD2FF))
                Text("Subscription expiring soon", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 32.sp, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp))
                Text(buildAnnotatedString { append("Your access expires "); withStyle(SpanStyle(color = Color(0xFF5FD6FF), fontWeight = FontWeight.ExtraBold)) { append(if (days == 0) "today." else if (days == 1) "in 1 day." else "in $days days.") } },
                    color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 21.sp)
                Text("Renew before expiry to avoid interruption.", color = Color.White.copy(alpha = 0.86f), fontFamily = Geist, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
                ExpiryDate()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ExpiryButton(Lucide.RefreshCw, "Renew Now", Expiry.sel == 0, primary = true)
                    ExpiryButton(Lucide.Bell, "Remind Me Later", Expiry.sel == 1)
                    ExpiryButton(Lucide.Headset, "Contact Us", Expiry.sel == 2)
                }
                val h = Expiry.sel == 3
                Row(Modifier.padding(top = 18.dp).pillFocus(h).clip(CircleShape).border(1.5.dp, if (h) Color.White else Color.Transparent, CircleShape).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) { if (Expiry.hide) Icon(Lucide.Check, null, Modifier.size(14.dp), tint = Color(0xFF5FD6FF)) }
                    Spacer(Modifier.width(10.dp)); Text("Hide for 7 days", color = Color.White.copy(alpha = 0.9f), fontFamily = Geist, fontSize = 14.sp)
                }
            } else {
                Text(if (Expiry.view == 1) "Renew your subscription" else "Contact us", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp)
                Text("Scan this code with your phone camera to message us on Telegram" + (if (Expiry.view == 1) " and renew." else "."), color = Color.White.copy(alpha = 0.86f), fontFamily = Geist, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
                Image(painterResource(R.drawable.reborn_support_qr), "Support code", Modifier.size(230.dp).clip(RoundedCornerShape(16.dp)))
                ExpiryDate()
                ExpiryButton(Lucide.ArrowLeft, "Back", true)
            }
        }
    }
}

/** Centred pop-up shown only once the service has confirmed the account expired. The saved login is kept so Try again works; Back goes to sign-in. */
@Composable
fun ExpiredScreen(onRenewed: () -> Unit, onRejected: (String?) -> Unit, onOtherLogin: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    FocusOnShow(first, Unit)
    BackHandler { onOtherLogin() }
    val retry = {
        if (!busy) { busy = true; note = null
            scope.launch {
                val e = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Gorilla.login(Gorilla.user(ctx), Gorilla.pass(ctx), ctx) } }.exceptionOrNull()
                busy = false
                when (e) {
                    null -> onRenewed()
                    is Gorilla.Expired -> note = "Still showing as expired. If you have just renewed, give it a few minutes and try again."
                    is Gorilla.Rejected -> onRejected(e.message)
                    else -> note = e.message
                }
            }
        }
    }
    val amber = Color(0xFFFFB74A); val cyan = Color(0xFF5ADBE8)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ScreenBackdrop()
        Box(Modifier.fillMaxSize().background(Color(0xB3000000)))
        Column(Modifier.width(760.dp).clip(RoundedCornerShape(26.dp)).background(Color(0xFF0C1627)).border(1.5.dp, Color(0x596EC8FF), RoundedCornerShape(26.dp)).padding(horizontal = 30.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("REBORN PLAY", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp)
                Spacer(Modifier.weight(1f))
                Text("ACCOUNT STATUS", color = Color.White.copy(alpha = 0.85f), fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
            Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(1.dp).background(Color(0x33FFFFFF)))
            Text("!", color = amber, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, modifier = Modifier.padding(top = 10.dp))
            Text("Your Subscription Has Expired", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, maxLines = 1)
            Text("Your subscription is no longer active. To continue using Reborn Play, please contact our support team to arrange a renewal.", color = Color.White.copy(alpha = 0.85f), fontFamily = Geist, fontSize = 15.sp, lineHeight = 21.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp).widthIn(max = 560.dp))
            if (Expiry.at != null) Text("Expired on ${Expiry.date()}  ·  Account: ${Gorilla.user(ctx)}", color = Color.White.copy(alpha = 0.65f), fontFamily = Geist, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 16.dp).width(520.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF22324C)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.reborn_support_qr), "Support code", Modifier.size(132.dp).clip(RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(18.dp))
                Column {
                    Text("SCAN TO CONTACT SUPPORT", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                    Text("Open your phone camera and scan the QR code.", color = Color.White.copy(alpha = 0.85f), fontFamily = Geist, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Text("Telegram: @Rebornclientsupportbot", color = cyan, fontFamily = Geist, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Focusable(onClick = { retry() }, requester = first) { f ->
                Box(Modifier.width(400.dp).height(46.dp).clip(RoundedCornerShape(23.dp)).background(cyan).border(if (f) 3.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(23.dp)), contentAlignment = Alignment.Center) {
                    Text(if (busy) "CHECKING…" else "TRY LOGGING IN AGAIN", color = Color(0xFF06202B), fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                }
            }
            Text(note ?: "Already renewed? Try again.   ·   Press Back to use a different login.", color = if (note != null) Color(0xFFFFC9A0) else Color.White.copy(alpha = 0.6f), fontFamily = Geist, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
        }
    }
}
