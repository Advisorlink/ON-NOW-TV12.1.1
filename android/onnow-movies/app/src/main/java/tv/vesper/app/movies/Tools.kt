package tv.vesper.app.movies

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** The same test V2 runs: ping, then 8 seconds of download against Cloudflare's speed-test network. */
object SpeedTest {
    var open by mutableStateOf(false)
    private const val CF = "https://speed.cloudflare.com/__down"
    private fun conn(bytes: Long) = (URL("$CF?bytes=$bytes&r=${System.nanoTime()}").openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 8000; useCaches = false }
    fun ping(): Int {
        val s = (0 until 6).map { val t = System.nanoTime(); val c = conn(0); try { c.inputStream.use { it.read() } } finally { c.disconnect() }; (System.nanoTime() - t) / 1_000_000 }.sorted()
        return s[s.size / 4].toInt()
    }
    suspend fun download(ms: Long, onProgress: (Float, Float) -> Unit): Float = coroutineScope {
        val total = AtomicLong(0); val stop = AtomicBoolean(false); val failed = AtomicBoolean(false)
        val jobs = (0 until 4).map { launch(Dispatchers.IO) {
            val buf = ByteArray(64 * 1024)
            while (!stop.get()) { val c = conn(25_000_000); try { c.inputStream.use { i -> while (!stop.get()) { val n = i.read(buf); if (n < 0) break; total.addAndGet(n.toLong()) } } } catch (t: Throwable) { if (!stop.get()) { failed.set(true); stop.set(true) } } finally { c.disconnect() } }
        } }
        val start = System.nanoTime(); val samples = ArrayList<Pair<Long, Long>>(); var warm: Pair<Long, Long>? = null
        try {
            while (true) {
                delay(200)
                val t = (System.nanoTime() - start) / 1_000_000; val b = total.get()
                samples += t to b; if (warm == null && t >= 1000) warm = t to b
                val w = samples.firstOrNull { it.first >= t - 1000 } ?: samples.first()
                onProgress(if (t > w.first) (b - w.second) * 8f / ((t - w.first) / 1000f) / 1e6f else 0f, (t.toFloat() / ms).coerceAtMost(1f))
                if (t >= ms || failed.get()) break
            }
        } finally { stop.set(true); jobs.forEach { it.cancel() } }
        if (failed.get() && total.get() == 0L) throw java.io.IOException("no connection")
        val t = (System.nanoTime() - start) / 1_000_000; val w = warm ?: (0L to 0L)
        if (t > w.first) (total.get() - w.second) * 8f / ((t - w.first) / 1000f) / 1e6f else 0f
    }
}

@Composable
fun SpeedTestDialog() {
    if (!SpeedTest.open) return
    BackHandler { SpeedTest.open = false }
    var run by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf("ping") }
    var ping by remember { mutableStateOf<Int?>(null) }
    var mbps by remember { mutableFloatStateOf(0f) }
    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(run) {
        phase = "ping"; ping = null; mbps = 0f; progress = 0f
        try {
            ping = withContext(Dispatchers.IO) { SpeedTest.ping() }
            phase = "download"
            mbps = SpeedTest.download(8000) { m, p -> mbps = m; progress = p }
            phase = "done"
        } catch (c: CancellationException) { throw c } catch (t: Throwable) { phase = "error" }
    }
    val done = phase == "done" || phase == "error"
    val close = rememberEntryFocus()
    val tone = when { phase == "error" -> Color(0xFFFF8E8E); phase != "done" -> BrandHi; mbps >= 100 -> Color(0xFF7CF1A1); mbps >= 20 -> BrandHi; mbps >= 10 -> Color(0xFFFFD36B); else -> Color(0xFFFF8E8E) }
    val status = when (phase) { "ping" -> "Checking your connection…"; "download" -> "Testing download speed…"; "error" -> "Couldn't reach the test server"
        else -> if (mbps >= 100) "Your internet is very healthy" else if (mbps >= 20) "Your internet is healthy" else if (mbps >= 10) "Your internet is a bit slow" else "Your internet is struggling" }
    val arc by animateFloatAsState(if (phase == "ping" || phase == "error") 0f else kotlin.math.sqrt((mbps / 200f).coerceIn(0f, 1f)), tween(260), label = "arc")
    val shape = RoundedCornerShape(26.dp)
    Box(Modifier.fillMaxSize().background(Color(0xD9030510)).testTag("speed-test"), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 16.dp).widthIn(max = 600.dp).fillMaxWidth().clip(shape).background(Surface).border(1.dp, tone.copy(alpha = 0.35f), shape).padding(horizontal = if (Device.phone) 20.dp else 38.dp, vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.Gauge, null, Modifier.size(15.dp), tint = tone); Spacer(Modifier.width(9.dp)); Mono("Speed test", 10.sp, tone, spacing = 2.6.sp) }
            Box(Modifier.padding(top = 14.dp).size(230.dp, 190.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = 92.dp.toPx(); val c = Offset(size.width / 2, 114.dp.toPx()); val st = Stroke(13.dp.toPx(), cap = StrokeCap.Round)
                    val tl = Offset(c.x - r, c.y - r); val sz = Size(r * 2, r * 2)
                    drawArc(Color.White.copy(alpha = 0.08f), 135f, 270f, false, tl, sz, style = st)
                    if (arc > 0.005f) { drawArc(tone.copy(alpha = 0.25f), 135f, 270f * arc, false, tl, sz, style = Stroke(22.dp.toPx(), cap = StrokeCap.Round)); drawArc(tone, 135f, 270f * arc, false, tl, sz, style = st) }
                    val a = Math.toRadians((135f + 270f * arc).toDouble()); drawCircle(Color.White, 5.dp.toPx(), Offset(c.x + r * kotlin.math.cos(a).toFloat(), c.y + r * kotlin.math.sin(a).toFloat()))
                }
                Column(Modifier.padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(if (phase == "ping" || phase == "error") "—" else if (mbps >= 100) "%.0f".format(mbps) else "%.1f".format(mbps), 52.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("speed-test-mbps"), spacing = (-1.6).sp, lh = 1f)
                    Mono("Mbps download", 9.sp, Txt2, Modifier.padding(top = 4.dp), spacing = 2.2.sp)
                }
            }
            T(status, 19.sp, FontWeight.Bold, tone, Modifier.testTag("speed-test-status"), lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
            T(ping?.let { "Ping $it ms · ${if (it <= 30) "Excellent" else if (it <= 70) "Good" else if (it <= 150) "Fair" else "High"}" } ?: "Ping —", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("720p" to 10, "1080p" to 20, "4K" to 100).forEach { (label, min) ->
                    val known = phase == "done"; val ok = known && mbps >= min
                    val col = if (!known) Txt3 else if (ok) Color(0xFF7CF1A1) else Color(0xFFFF8E8E)
                    Row(Modifier.clip(CircleShape).background(col.copy(alpha = 0.08f)).border(1.dp, col.copy(alpha = 0.33f), CircleShape).padding(horizontal = 13.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (known) { Icon(if (ok) Lucide.Check else Lucide.X, null, Modifier.size(13.dp), tint = col); Spacer(Modifier.width(6.dp)) }
                        T(label, 13.sp, FontWeight.Bold, col); Spacer(Modifier.width(6.dp)); T("$min+", 10.5.sp, FontWeight.SemiBold, Txt3)
                    }
                }
            }
            Box(Modifier.padding(top = 20.dp).width(300.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(if (phase == "ping") 0.08f else if (phase == "download") 0.1f + progress * 0.9f else 1f).background(tone))
            }
            Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (done) PillButton("Test again", Lucide.RotateCw, tag = "speed-test-again") { run++ }
                PillButton(if (done) "Close" else "Cancel", primary = true, tag = "speed-test-close", requester = close) { SpeedTest.open = false }
            }
            T("Tested against Cloudflare's global speed-test network", 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 16.dp))
        }
    }
}

/** Auto play, speed test and Boost box, beside the profile button (as in V2's top bar). */
@Composable
fun TopTools() {
    val ctx = LocalContext.current
    val auto = Store.autoplay
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        TopTool(Lucide.CirclePlay, if (auto) "Auto play · On" else "Auto play · Off", "top-autoplay", auto) {
            val p = Store.profile ?: return@TopTool
            Store.setAutoplay(p.id, !auto)
            Nav.message = if (!auto) "Auto play is on: pressing a cover plays it straight away" else "Auto play is off: pressing a cover opens its page first"
        }
        TopTool(Lucide.Gauge, "Speed test", "top-speedtest") { SpeedTest.open = true }
        TopTool(Lucide.Rocket, "Boost box", "top-boost") { (ctx as? android.app.Activity)?.let { tv.vesper.app.BoxBoost.show(it, auto = false) } }
    }
}

@Composable
private fun TopTool(icon: ImageVector, label: String, tag: String, on: Boolean = false, onClick: () -> Unit) {
    var foc by remember { mutableStateOf(false) }
    Box(contentAlignment = Alignment.TopCenter) {
        Press(onClick, tag = tag, shape = CircleShape, lift = 1.1f, onFocus = { foc = it }) { f ->
            Box(Modifier.size(36.dp).background(if (f) Brush.linearGradient(listOf(Brand, VioletHi)) else Brush.linearGradient(listOf(Color(0xFF2A3260), Tile)), CircleShape).border(1.5.dp, if (on) Gold else Color.White.copy(alpha = if (f) 0.8f else 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(17.dp), tint = if (f) Ink else if (on) Gold else Txt2)
            }
        }
        if (foc) Box(Modifier.padding(top = 42.dp).wrapContentWidth(unbounded = true).background(Color(0xF2121733), RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(label, 10.5.sp, FontWeight.Bold, BrandHi) }
    }
}
