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

val Bg = Color(0xFF0A0118)
val Surface = Color(0xFF160329)
val Elev = Color(0xFF2A0945)
val Brand = Color(0xFFFF2D7F)
val BrandHi = Color(0xFFFF7EB3)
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

/** TV boxes report all sorts of densities; draw every TV on the same 1280-wide canvas so the layout is identical everywhere. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCanvas(tv: Boolean, content: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    val real = LocalDensity.current
    if (!tv || cfg.screenWidthDp <= cfg.screenHeightDp) { CompositionLocalProvider(LocalTv provides false) { content() }; return }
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
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else if (focused) lift else 1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(180), label = "glow")
    Box(
        (if (requester != null) modifier.focusRequester(requester) else modifier)
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                if (glow > 0f && ring) {
                    val r = 14.dp.toPx()
                    for (i in 1..4) drawRoundRect(Brand.copy(alpha = 0.07f * glow), Offset(-i * 3f, -i * 3f + 4f), Size(size.width + i * 6f, size.height + i * 6f), CornerRadius(r + i * 3f))
                }
            }
            .onFocusChanged { focused = it.isFocused; onFocus?.invoke(it.isFocused) }
            .onPreviewKeyEvent { e ->
                if (onLong == null || (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) { if (e.nativeKeyEvent.repeatCount >= 2 && !held) { held = true; onLong() }; true }
                else { val was = held; held = false; if (!was) onClick(); true }
            }
            .clip(shape)
            .combinedClickable(interactionSource = src, indication = null, onClick = onClick, onLongClick = onLong)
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

@Composable
fun PillButton(label: String, icon: ImageVector? = null, primary: Boolean = false, tag: String = "", modifier: Modifier = Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.05f, requester = requester) { f ->
        Row(
            Modifier.height(44.dp).background(if (primary) Brush.verticalGradient(listOf(Color.White, Color(0xFFCFD8EA))) else Brush.verticalGradient(listOf(Color.White.copy(alpha = if (f) 0.18f else 0.07f), Color.White.copy(alpha = if (f) 0.18f else 0.07f))))
                .then(if (primary || f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (primary) Color(0xFF0A0118) else Txt
            if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
            T(label, 13.5.sp, FontWeight.Bold, fg)
        }
    }
}

@Composable
fun IconBtn(icon: ImageVector, tag: String = "", size: Dp = 44.dp, tint: Color = Txt, filled: Boolean = false, modifier: Modifier = Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.12f, requester = requester) { f ->
        Box(Modifier.size(size).background(if (filled) Color.White else if (f) Color.White.copy(alpha = 0.14f) else Color.Transparent).then(if (filled) Modifier.border(2.dp, Brand.copy(alpha = 0.75f), CircleShape) else Modifier), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(size * 0.46f), tint = if (filled) Color(0xFF0A0118) else tint)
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

val pad: Dp @Composable get() = if (LocalTv.current) 51.dp else 16.dp

@Composable
fun ShelfTitle(title: String, eyebrow: String = "") {
    Row(Modifier.padding(start = pad, end = pad, top = if (LocalTv.current) 34.dp else 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (eyebrow.isNotEmpty()) { Mono(eyebrow, 9.sp, Brand, spacing = 2.6.sp); Spacer(Modifier.width(12.dp)) }
        T(title, if (LocalTv.current) 26.sp else 21.sp, FontWeight.Bold, spacing = (-0.6).sp)
    }
}

@Composable
fun Shelf(title: String, eyebrow: String = "", content: LazyListScope.() -> Unit) {
    ShelfTitle(title, eyebrow)
    LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(if (LocalTv.current) 16.dp else 12.dp), content = content)
}

/** Cover with the title and a mono line laid over its lower edge. `round` = artist (name sits underneath). */
@Composable
fun CoverCard(title: String, sub: String, cover: String, tag: String, round: Boolean = false, width: Dp = if (LocalTv.current) 162.dp else 140.dp, playing: Boolean = false, below: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    if (below) {   // radio stations and podcasts: picture with the name underneath
        Column(Modifier.width(width)) {
            Press(onClick, tag = tag, onLong = onLong, shape = RoundedCornerShape(12.dp)) { _ ->
                Box(Modifier.size(width).background(Brush.linearGradient(listOf(Color(0xFF07485A), Color(0xFF0A0A2A)))), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Radio, null, Modifier.size(width * 0.26f), tint = Color.White.copy(alpha = 0.45f))
                    if (cover.isNotEmpty()) AsyncImage(ImageRequest.Builder(LocalContext.current).data(cover).size(320).crossfade(250).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (playing) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Brand), contentAlignment = Alignment.Center) { EqBars(Playback.playing, Modifier.size(11.dp), Color.White) }
                }
            }
            T(title, 13.sp, FontWeight.Bold, if (playing) Brand else Txt, Modifier.padding(top = 12.dp))
            if (sub.isNotEmpty()) T(sub, 11.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 3.dp), lines = 2)
        }
        return
    }
    if (round) {
        Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
            Press(onClick, tag = tag, onLong = onLong, shape = CircleShape) { _ -> Cover(cover, Modifier.size(width - 14.dp), CircleShape) }
            Spacer(Modifier.height(12.dp))
            T(title, 13.sp, FontWeight.SemiBold, align = TextAlign.Center)
            Mono("Artist", 8.5.sp, Txt3, Modifier.padding(top = 5.dp), spacing = 2.4.sp)
        }
        return
    }
    val shape = RoundedCornerShape(8.dp)
    Press(onClick, Modifier.size(width), tag, onLong = onLong, shape = shape) { f ->
        Cover(cover, Modifier.fillMaxSize(), shape)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xF2080112))))
        if (!f) Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.10f), shape))
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 11.dp, vertical = 10.dp)) {
            T(title, 12.5.sp, FontWeight.Bold, if (playing) BrandHi else Txt)
            if (sub.isNotEmpty()) Mono(sub, 8.sp, Txt2, Modifier.padding(top = 4.dp), spacing = 1.6.sp)
        }
        if (playing) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(26.dp).clip(CircleShape).background(Brand), contentAlignment = Alignment.Center) { EqBars(Playback.playing, Modifier.size(11.dp), Color.White) }
    }
}

/** Photo tile with a label on it (charts, eras, genres). */
@Composable
fun PhotoTile(title: String, kicker: String, image: String, tag: String, modifier: Modifier = Modifier, flag: String = "", a: Long = 0xFF311154, b: Long = 0xFF160329, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Press(onClick, modifier, tag, shape = shape, lift = 1.04f) { _ ->
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(a), Color(b)))))
        if (image.isNotEmpty()) AsyncImage(ImageRequest.Builder(LocalContext.current).data(image).size(640).crossfade(250).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.25f to Color.Transparent, 1f to Color(0xD9000000))))
        if (flag.isNotEmpty()) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(34.dp).clip(CircleShape).background(Color(0xB3160A12)), contentAlignment = Alignment.Center) { Text(flag, fontSize = 17.sp) }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 14.dp)) {
            if (kicker.isNotEmpty()) Mono(kicker, 8.5.sp, Color.White.copy(alpha = 0.85f), Modifier.padding(bottom = 5.dp), spacing = 2.sp)
            T(title, if (kicker.isNotEmpty()) 18.sp else 15.sp, FontWeight.Bold, spacing = (-0.3).sp)
        }
    }
}

fun mmss(sec: Long): String { val s = sec.coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

@Composable
fun TrackRow(t: Track, number: Int, tag: String, showCover: Boolean = true, requester: FocusRequester? = null, onMore: () -> Unit, onClick: () -> Unit) {
    val now = Playback.current?.id == t.id
    val tv = LocalTv.current
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().padding(horizontal = if (tv) 0.dp else 8.dp)) {
        Press(onClick, Modifier.fillMaxWidth(), tag, onLong = onMore, shape = shape, lift = 1.012f, requester = requester) { f ->
            Row(Modifier.fillMaxWidth().background(if (f) Color.White.copy(alpha = 0.10f) else if (now) Color.White.copy(alpha = 0.06f) else Color.Transparent)
                .then(if (now && !f) Modifier.border(1.dp, Brand.copy(alpha = 0.45f), shape) else Modifier).padding(horizontal = 12.dp, vertical = if (tv) 9.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(38.dp), contentAlignment = Alignment.CenterStart) { if (now) Icon(Lucide.Play, null, Modifier.size(13.dp), tint = Brand) else Mono(number.toString(), 11.sp, Txt3, spacing = 0.sp) }
                if (showCover && !tv) { Cover(t.cover, Modifier.size(42.dp), RoundedCornerShape(6.dp), 120); Spacer(Modifier.width(12.dp)) }
                Column(Modifier.weight(1f)) {
                    T(t.title, 14.sp, FontWeight.SemiBold, if (now) Brand else Txt)
                    T(t.artist, 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 1.dp))
                }
                if (Store.liked(t)) Icon(Lucide.Heart, null, Modifier.padding(end = 12.dp).size(14.dp), tint = Brand)
                if (t.duration > 0) Mono(mmss(t.duration.toLong()), 11.sp, Txt2, spacing = 0.5.sp)
                if (!tv) IconBtn(Lucide.Plus, "$tag-more", 36.dp, Txt2) { onMore() } else { Spacer(Modifier.width(18.dp)); Icon(Lucide.Plus, null, Modifier.size(13.dp), tint = Txt3) }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.06f)))
    }
}
