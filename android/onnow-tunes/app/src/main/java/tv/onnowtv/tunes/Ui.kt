package tv.onnowtv.tunes

import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*

val Bg = Color(0xFF060914)
val Surface = Color(0xFF0D1224)
val Elev = Color(0xFF151B33)
val Brand = Color(0xFF9FE3FA)
val BrandHi = Color(0xFFDFF6FF)
val Violet = Color(0xFF6D5DF6)
val Ink = Color(0xFF07101C)
val Coral = Color(0xFFFF385C)
val Cyan = Color(0xFF00E5FF)
val Amber = Color(0xFFFF9800)
val Txt = Color(0xFFFFFFFF)
val Txt2 = Color.White.copy(alpha = 0.72f)
val Txt3 = Color.White.copy(alpha = 0.40f)
val Hair = Color.White.copy(alpha = 0.08f)

val Pjs = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal), Font(R.font.geist_medium, FontWeight.Medium), Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold), Font(R.font.geist_extrabold, FontWeight.ExtraBold),
)
val MonoF = FontFamily(Font(R.font.geistmono_regular, FontWeight.Normal), Font(R.font.geistmono_medium, FontWeight.Medium))

/** Small spaced capitals in the mono face: kickers, artist lines on cards, times. */
@Composable
fun Mono(text: String, size: TextUnit = 10.sp, color: Color = Txt3, modifier: Modifier = Modifier, spacing: TextUnit = 2.sp, caps: Boolean = true) =
    Text(if (caps) text.uppercase() else text, modifier, color = color, fontFamily = MonoF, fontWeight = FontWeight.Medium, fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = spacing)

/** The control that was last pressed, so focus can go back to it when the full-screen player closes. */
object LastFocus { var fr: FocusRequester? = null }

/** Fixed focus targets: the Now Playing icon in the top menu and the play button in the player. */
object Focus { val navNow = FocusRequester(); val play = FocusRequester() }

/** True on TV boxes / sticks (remote, landscape, fixed canvas). False on phones and tablets (touch). */
val LocalTv = staticCompositionLocalOf { false }

fun isTvDevice(ctx: Context): Boolean {
    val pm = ctx.packageManager
    val ui = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    val dm = android.util.DisplayMetrics()
    @Suppress("DEPRECATION") (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(dm)
    val box = dm.densityDpi <= 160 && maxOf(dm.widthPixels, dm.heightPixels) >= 1280
    // Cheap boxes often claim a touchscreen and no TV features, but they have no motion sensor and no battery; every phone and tablet has both.
    val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
    val noSensor = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) == null
    val noBattery = runCatching { ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, true) == false }.getOrDefault(false)
    return ui || pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("android.software.leanback_only") || pm.hasSystemFeature("amazon.hardware.fire_tv") ||
        pm.hasSystemFeature("android.hardware.type.television") || !pm.hasSystemFeature("android.hardware.touchscreen") || box || noSensor || noBattery
}

/** A real handset: touch, battery, motion sensor, small screen and a display that is naturally upright. Everything else gets the TV layout. */
fun isPhone(ctx: Context): Boolean {
    if (isTvDevice(ctx) || ctx.getSharedPreferences("tunes", Context.MODE_PRIVATE).getBoolean("tv", false)) return false
    if (ctx.resources.configuration.smallestScreenWidthDp >= 600) return false
    val dm = android.util.DisplayMetrics()
    @Suppress("DEPRECATION") val disp = (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
    @Suppress("DEPRECATION") disp.getRealMetrics(dm)
    val turned = disp.rotation == android.view.Surface.ROTATION_90 || disp.rotation == android.view.Surface.ROTATION_270
    return if (turned) dm.widthPixels > dm.heightPixels else dm.heightPixels > dm.widthPixels
}

/** Phones draw on a 390-wide canvas so every handset gets the same proportions, whatever its size or font setting. */
@Composable
fun PhoneCanvas(content: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    val real = LocalDensity.current
    val d = cfg.screenWidthDp * real.density / 390f
    val canvas = remember(cfg, d) { Configuration(cfg).apply { screenWidthDp = 390; screenHeightDp = Math.round(cfg.screenHeightDp * real.density / d); densityDpi = Math.round(d * 160f); fontScale = 1f } }
    CompositionLocalProvider(LocalDensity provides Density(d, 1f), LocalConfiguration provides canvas, LocalTv provides false) { content() }
}

/** TV boxes report all sorts of densities; draw every TV on the same 1280-wide canvas so the layout is identical everywhere. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCanvas(tv: Boolean, content: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    val real = LocalDensity.current
    if (cfg.screenWidthDp <= cfg.screenHeightDp) { Box(Modifier.fillMaxSize().background(Bg)); return }
    val d = cfg.screenWidthDp * real.density / 1280f
    val canvas = remember(cfg, d) { Configuration(cfg).apply { screenWidthDp = 1280; screenHeightDp = Math.round(cfg.screenHeightDp * real.density / d); densityDpi = Math.round(d * 160f); fontScale = 1f } }
    CompositionLocalProvider(LocalDensity provides Density(d, 1f), LocalConfiguration provides canvas, LocalTv provides true, LocalBringIntoViewSpec provides TvBring) { content() }
}

/** Keeps the focused card a comfortable distance in from the edge instead of hugging it. */
@OptIn(ExperimentalFoundationApi::class)
object TvBring : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val lead = containerSize * 0.22f
        val trail = containerSize * 0.30f
        return when {
            offset < lead -> offset - lead
            offset + size > containerSize - trail -> offset + size - (containerSize - trail)
            else -> 0f
        }
    }
}

@Composable
fun T(text: String, size: TextUnit = 14.sp, weight: FontWeight = FontWeight.Medium, color: Color = Txt, modifier: Modifier = Modifier, lines: Int = 1, align: TextAlign? = null, spacing: TextUnit = 0.sp) =
    Text(text, modifier, color = color, fontFamily = Pjs, fontWeight = weight, fontSize = size, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align, letterSpacing = spacing, lineHeight = size * 1.25f)

/**
 * Everything that can be pressed goes through here: remote focus (lift, green ring, glow), touch press (dip),
 * OK = click, holding OK or a long touch = the "more" menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Press(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = "",
    onLong: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(14.dp),
    lift: Float = 1.06f,
    ring: Boolean = true,
    requester: FocusRequester? = null,
    onFocus: ((Boolean) -> Unit)? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val own = requester ?: remember { FocusRequester() }
    val click = { if (!Nav.nowOpen) LastFocus.fr = own; onClick() }
    val long: (() -> Unit)? = onLong?.let { f -> { if (!Nav.nowOpen) LastFocus.fr = own; f() } }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else if (focused) lift else 1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(180), label = "glow")
    Box(
        modifier.focusRequester(own)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                if (glow > 0f && ring) {
                    // The glow takes the control's own outline, so circles glow round.
                    for (i in 1..4) {
                        val o = shape.createOutline(Size(size.width + i * 6f, size.height + i * 6f), layoutDirection, this)
                        translate(-i * 3f, -i * 3f + 3f) { drawOutline(o, Brand.copy(alpha = 0.07f * glow)) }
                    }
                }
            }
            .onFocusChanged { focused = it.isFocused; onFocus?.invoke(it.isFocused) }
            .onPreviewKeyEvent { e ->
                if (onLong == null || (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) { if (e.nativeKeyEvent.repeatCount >= 2 && !held) { held = true; long?.invoke() }; true }
                else { val was = held; held = false; if (!was) click(); true }
            }
            .clip(shape)
            .combinedClickable(interactionSource = src, indication = null, onClick = click, onLongClick = long)
            .then(if (ring && focused) Modifier.border(2.dp, Brand, shape) else Modifier),
    ) { content(focused) }
}

@Composable
fun Cover(url: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp), px: Int = 320) {
    Box(modifier.clip(shape).background(Elev), contentAlignment = Alignment.Center) {
        Icon(Lucide.Music2, null, Modifier.fillMaxSize(0.3f), tint = Color.White.copy(alpha = 0.12f))
        if (url.isNotEmpty()) AsyncImage(ImageRequest.Builder(LocalContext.current).data(url).size(px).crossfade(250).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** style: 0 = outlined dark, 1 = ice-white (main action), 2 = violet (hero). */
@Composable
fun PillButton(label: String, icon: ImageVector? = null, primary: Boolean = false, tag: String = "", modifier: Modifier = Modifier, requester: FocusRequester? = null, violet: Boolean = false, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.06f, requester = requester) { f ->
        val bg = when { violet -> Brush.horizontalGradient(listOf(Color(0xFF5B4BE0), Color(0xFF8B7BFF))); primary -> Brush.verticalGradient(listOf(Color.White, BrandHi)); else -> Brush.verticalGradient(listOf(Color(0xFF151A2E).copy(alpha = if (f) 1f else 0.82f), Color(0xFF151A2E).copy(alpha = if (f) 1f else 0.82f))) }
        Row(Modifier.height(38.dp).background(bg).then(if (primary || violet || f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val fg = if (primary) Ink else Txt
            if (icon != null) { Icon(icon, null, Modifier.size(14.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
            T(label, 13.sp, FontWeight.Bold, fg)
        }
    }
}

@Composable
fun IconBtn(icon: ImageVector, tag: String = "", size: Dp = 44.dp, tint: Color = Txt, filled: Boolean = false, modifier: Modifier = Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.12f, requester = requester) { f ->
        Box(Modifier.size(size).background(if (filled) BrandHi else Color.White.copy(alpha = if (f) 0.18f else 0.07f)).then(if (!filled && !f) Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape) else Modifier), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(size * 0.42f), tint = if (filled) Ink else tint)
        }
    }
}

/** Three bouncing bars shown on whatever is playing right now. */
@Composable
fun EqBars(on: Boolean, modifier: Modifier = Modifier, color: Color = Brand) {
    val t = rememberInfiniteTransition(label = "eq")
    Row(modifier.size(16.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 0..2) {
            val h by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(380 + i * 140), RepeatMode.Reverse), label = "b$i")
            Box(Modifier.weight(1f).fillMaxHeight(if (on) h else 0.3f).clip(RoundedCornerShape(1.dp)).background(color))
        }
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 34.dp) {
    val t = rememberInfiniteTransition(label = "spin")
    val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = androidx.compose.animation.core.LinearEasing)), label = "a")
    Box(modifier.size(size).graphicsLayer { rotationZ = a }.drawBehind {
        drawArc(Brush.sweepGradient(listOf(Color.Transparent, Brand)), 0f, 300f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(size.toPx() * 0.11f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
    })
}

/** Loads something once per key, with a retry. `null` value = still loading. */
class Load<T>(val value: T?, val failed: Boolean, val retry: () -> Unit)
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Load<T> {
    var v by remember(*keys) { mutableStateOf<T?>(null) }
    var failed by remember(*keys) { mutableStateOf(false) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(n, *keys) { failed = false; runCatching { block() }.onSuccess { v = it }.onFailure { if (it !is kotlinx.coroutines.CancellationException) failed = true } }
    return Load(v, failed, { n++ })
}

@Composable
fun <T> Loaded(l: Load<T>, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    val v = l.value
    when {
        v != null -> content(v)
        l.failed -> Column(modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            T("Couldn't load this right now", 16.sp, FontWeight.SemiBold, Txt2); Spacer(Modifier.height(14.dp))
            PillButton("Try again", Lucide.RefreshCw, tag = "retry-button") { l.retry() }
        }
        else -> Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Spinner() }
    }
}

val pad: Dp get() = 51.dp

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = Brand) = Mono(text, 9.5.sp, color, modifier, spacing = 2.4.sp)

/** Picture with the name and a small line underneath. `round` = artist. */
@Composable
fun CoverCard(title: String, sub: String, cover: String, tag: String, width: Dp = 181.dp, playing: Boolean = false, badge: String = "", requester: FocusRequester? = null, round: Boolean = false, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = if (round) CircleShape else RoundedCornerShape(10.dp)
    Column(Modifier.width(width), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        Press(onClick, tag = tag, onLong = onLong, shape = shape, lift = 1.04f, requester = requester, onFocus = onFocus) { f ->
            Cover(cover, Modifier.size(width), shape, 420)
            if (!f) Box(Modifier.size(width).border(1.dp, Color.White.copy(alpha = 0.10f), shape))
            if (badge.isNotEmpty()) Box(Modifier.padding(9.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xB3060914)).padding(horizontal = 7.dp, vertical = 4.dp)) { Mono(badge, 8.sp, Txt, spacing = 1.4.sp) }
            if (playing) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(BrandHi), contentAlignment = Alignment.Center) { EqBars(Playback.playing, Modifier.size(11.dp), Ink) }
        }
        T(title, 13.5.sp, FontWeight.Bold, if (playing) Brand else Txt, Modifier.padding(top = 10.dp).fillMaxWidth(), align = if (round) TextAlign.Center else TextAlign.Start)
        if (sub.isNotEmpty()) T(sub, 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 3.dp).fillMaxWidth(), align = if (round) TextAlign.Center else TextAlign.Start)
    }
}

fun mmss(sec: Long): String { val s = sec.coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** One line of the song table: number, title, artist, time. */
@Composable
fun TrackRow(t: Track, number: Int, tag: String, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = { Nav.pickFor = Pick.song(t) }, onClick: () -> Unit) {
    val now = Playback.current?.id == t.id
    Press(onClick, Modifier.fillMaxWidth().padding(vertical = 2.dp), tag, onLong = onLong, shape = RoundedCornerShape(8.dp), lift = 1.006f, requester = requester, onFocus = onFocus) { f ->
        Row(Modifier.fillMaxWidth().height(40.dp).background(if (f) Color(0xFF123847) else Color.White.copy(alpha = 0.03f)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(18.dp)) { if (f || now) Icon(Lucide.Play, null, Modifier.size(10.dp), tint = Brand) }
            Mono("%02d".format(number), 12.sp, if (f || now) Brand else Txt2, Modifier.width(52.dp), spacing = 0.5.sp)
            T(t.title, 16.sp, FontWeight.Bold, if (f || now) BrandHi else Txt, Modifier.weight(1.45f).padding(end = 16.dp))
            T(t.artist, 13.sp, FontWeight.Normal, Txt2, Modifier.weight(1f).padding(end = 12.dp))
            T(if (t.duration > 0) mmss(t.duration.toLong()) else "", 12.sp, FontWeight.Normal, Txt2, Modifier.width(48.dp), align = TextAlign.End)
        }
    }
}
