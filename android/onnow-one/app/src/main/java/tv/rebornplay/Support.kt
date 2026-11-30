package tv.rebornplay

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import tv.vesper.app.R

/** Support & account panel: slides in from the right off the top menu's Support button. */
object Support {
    var open by mutableStateOf(false)
    /** Focus: "renew", "contact" (only while expiring) and "telegram". */
    var sel by mutableStateOf("telegram")
    /** null the panel, otherwise the title of the big scan-me code. */
    var scan: String? by mutableStateOf(null)
    private var armed = false
    private fun items() = if (Expiry.expiring()) listOf("renew", "contact", "telegram") else listOf("telegram")
    fun show() { sel = items().first(); scan = null; armed = false; open = true }
    fun key(e: KeyEvent): Boolean {
        if (!open) return false
        val down = e.type == KeyEventType.KeyDown; val list = items(); val i = list.indexOf(sel).coerceAtLeast(0)
        when (e.key) {
            Key.DirectionLeft -> if (down && scan == null && sel == "contact") sel = "renew"
            Key.DirectionRight -> if (down && scan == null && sel == "renew") sel = "contact"
            Key.DirectionUp -> if (down && scan == null && sel == "telegram" && list.size > 1) sel = "renew"
            Key.DirectionDown -> if (down && scan == null) sel = "telegram"
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter ->
                if (down) { if (e.nativeKeyEvent.repeatCount == 0) armed = true }
                else if (armed) { armed = false; scan = if (scan != null) null else when (list[i]) { "renew" -> "Renew your subscription"; "contact" -> "Contact us"; else -> "Message us on Telegram" } }
            Key.Back, Key.Escape -> return false
        }
        return true
    }
}

private val CardShape = RoundedCornerShape(20.dp)
private fun Modifier.card(edge: Color = Color(0x596EC8FF)) = clip(CardShape).background(Brush.verticalGradient(listOf(Color(0xFF102C58), Color(0xFF0A1A3A)))).border(1.5.dp, edge, CardShape)

@Composable
private fun StatusLine(label: String, content: @Composable () -> Unit) = Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, color = Color.White.copy(alpha = 0.72f), fontFamily = Geist, fontSize = 14.sp, modifier = Modifier.width(104.dp)); content()
}

@Composable
fun SupportPanel() {
    BackHandler(Support.open) { if (Support.scan != null) Support.scan = null else Support.open = false }
    AnimatedVisibility(Support.open, enter = fadeIn(tween(160)), exit = fadeOut(tween(200))) { Box(Modifier.fillMaxSize().background(Color(0x8C030814))) }
    AnimatedVisibility(Support.open, enter = slideInHorizontally(tween(260)) { it }, exit = slideOutHorizontally(tween(220)) { it }) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(Modifier.width(470.dp).fillMaxHeight().background(Brush.verticalGradient(listOf(Color(0xFF0B2046), Color(0xFF060F24)))).border(1.dp, Color(0x406EC8FF))
                .verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp + safeInset(), top = 18.dp + safeInset(), bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val scan = Support.scan
                if (scan != null) {
                    Column(Modifier.fillMaxWidth().card().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(scan, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp)
                        Text("Scan this code with your phone camera to open a ticket with us on Telegram.", color = Color.White.copy(alpha = 0.82f), fontFamily = Geist, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
                        Image(painterResource(R.drawable.reborn_support_qr), "Support code", Modifier.size(250.dp).clip(RoundedCornerShape(16.dp)))
                        Spacer(Modifier.height(18.dp)); ExpiryButton(Lucide.ArrowLeft, "Back", true)
                    }
                    return@Column
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Headset, null, Modifier.size(22.dp), tint = Color(0xFF6FD2FF)); Spacer(Modifier.width(10.dp))
                    Text("Support & account", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                }
                Row(Modifier.fillMaxWidth().card().padding(16.dp)) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Brush.verticalGradient(listOf(Color(0xFF2F7BE0), Color(0xFF1A4FA8)))), contentAlignment = Alignment.Center) { Icon(Lucide.UserRound, null, Modifier.size(28.dp), tint = Color.White) }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Account Status", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        StatusLine("Status:") { val ok = Expiry.status == "Active"
                            Text(Expiry.status, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.clip(CircleShape).background(if (ok) Color(0xFF22A552) else Color(0xFFC0392B)).padding(horizontal = 12.dp, vertical = 2.dp)) }
                        StatusLine("Expires:") { Text(if (Expiry.at != null) Expiry.date() else "No end date", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                        Expiry.connections?.let { n -> StatusLine("Connections:") { Text("$n", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 15.sp) } }
                    }
                }
                if (Expiry.expiring()) Column(Modifier.fillMaxWidth().card(Color(0xB3FFB74A)).padding(16.dp)) {
                    val d = Expiry.days()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.CalendarClock, null, Modifier.size(34.dp), tint = Color(0xFFFFC350)); Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Your account expires " + (if (d == 0) "today" else if (d == 1) "in 1 day" else "in $d days"), color = Color(0xFFFFC350), fontFamily = Geist, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            Text("Renew now to keep uninterrupted access to all your entertainment.", color = Color.White.copy(alpha = 0.85f), fontFamily = Geist, fontSize = 13.sp, lineHeight = 18.sp)
                        }
                    }
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ExpiryButton(Lucide.RefreshCw, "Renew Now", Support.sel == "renew", primary = true)
                        ExpiryButton(Lucide.Headset, "Contact Us", Support.sel == "contact")
                    }
                }
                Column(Modifier.fillMaxWidth().card().padding(16.dp)) {
                    Text("Get Support / Contact Us", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Text("Need help? Scan the code to start a ticket.", color = Color.White.copy(alpha = 0.78f), fontFamily = Geist, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val f = Support.sel == "telegram"; val pill = RoundedCornerShape(16.dp)
                        Row(Modifier.weight(1f).height(54.dp).focusScale(f, 1.03f).pillFocus(f).clip(pill).background(Color(if (f) 0xFF1C4A8E else 0xFF12284E)).border(if (f) 2.dp else 1.dp, if (f) Color.White else Color(0x406EC8FF), pill).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFF2AA3E0)), contentAlignment = Alignment.Center) { Icon(Lucide.Send, null, Modifier.size(16.dp), tint = Color.White) }
                            Spacer(Modifier.width(12.dp)); Text("Telegram", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = Color.White)
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(painterResource(R.drawable.reborn_support_qr), "Support code", Modifier.size(128.dp).clip(RoundedCornerShape(12.dp)))
                            Text("Scan for Support", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
            }
        }
    }
}
