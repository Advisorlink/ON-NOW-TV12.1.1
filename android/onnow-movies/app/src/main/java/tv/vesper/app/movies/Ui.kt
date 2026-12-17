package tv.vesper.app.movies

import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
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
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import tv.vesper.app.R

// Same palette, type and controls as ON NOW Tunes.
val Bg = Color(0xFF060914)
val Surface = Color(0xFF0D1224)
val Elev = Color(0xFF151B33)
/** A colour theme: the accent every highlight, glow and button takes. Ids are V2's, so a profile looks the same in both apps. */
class Look(val id: String, val name: String, val accent: Color, val bright: Color)
val LOOKS = listOf(
    Look("", "ON NOW Ice", Color(0xFF9FE3FA), Color(0xFFDFF6FF)),
    Look("reborn", "Reborn Play", Color(0xFF1E88F0), Color(0xFF49B2FF)), Look("electric", "Electric Blue", Color(0xFF00B8FF), Color(0xFF5CDFFF)),
    Look("magenta", "Hot Magenta", Color(0xFFFF4DB8), Color(0xFFFF7AC9)), Look("sunset", "Sunset Orange", Color(0xFFFF8A3D), Color(0xFFFFB270)),
    Look("amethyst", "Amethyst", Color(0xFFA86CFF), Color(0xFFC39BFF)), Look("emerald", "Emerald", Color(0xFF3DE082), Color(0xFF7CEDA8)),
    Look("ember", "Ember Red", Color(0xFFFF5151), Color(0xFFFF8585)), Look("gold", "Gilded Gold", Color(0xFFF5C24D), Color(0xFFFFDC85)),
    Look("aurora-glass", "Aurora Glass", Color(0xFF0EA5E9), Color(0xFF38BDF8)), Look("brutalist-mono", "Brutalist Mono", Color(0xFFE5E5E5), Color(0xFFFFFFFF)),
    Look("synthwave-crt", "Synthwave", Color(0xFFFF007F), Color(0xFF00F0FF)), Look("paper-editorial", "Editorial Red", Color(0xFFDC2626), Color(0xFFF87171)),
    Look("cinema-noir", "Cinema Noir", Color(0xFFD97706), Color(0xFFF59E0B)), Look("vapor-bubble", "Vapor Bubble", Color(0xFFF472B6), Color(0xFFFB7185)),
)
/** Rows that keep the highlighted cover in one fixed place do their own scrolling, so the usual "bring it on screen" is switched off inside them. */
val LocalPinned = androidx.compose.runtime.compositionLocalOf { false }
object Theme { var id by mutableStateOf(""); val cur: Look get() = LOOKS.firstOrNull { it.id == id } ?: LOOKS[0] }
val Brand: Color get() = Theme.cur.accent
val BrandHi: Color get() = Theme.cur.bright
/** The second colour (hero button, top-bar glow, frames). Purple on the standard look; on any other theme it follows that theme. */
val Violet: Color get() = if (Theme.id.isEmpty()) Color(0xFF6D5DF6) else Theme.cur.accent
val VioletHi: Color get() = if (Theme.id.isEmpty()) Color(0xFF8B7BFF) else Theme.cur.bright
val VioletDeep: Color get() = if (Theme.id.isEmpty()) Color(0xFF5B4BE0) else androidx.compose.ui.graphics.lerp(Theme.cur.accent, Color.Black, 0.22f)
/** The soft colour wash behind the top of every page. */
val Haze: Color get() = if (Theme.id.isEmpty()) Color(0xFF1A1440) else androidx.compose.ui.graphics.lerp(Theme.cur.accent, Bg, 0.78f)
val Tile: Color get() = if (Theme.id.isEmpty()) Color(0xFF14123A) else androidx.compose.ui.graphics.lerp(Theme.cur.accent, Bg, 0.84f)
val Ink = Color(0xFF07101C)
val Gold = Color(0xFFFFC350)
val Txt = Color(0xFFFFFFFF)
val Txt2 = Color.White.copy(alpha = 0.72f)
val Txt3 = Color.White.copy(alpha = 0.40f)
val Hair = Color.White.copy(alpha = 0.08f)

val Pjs = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal), Font(R.font.geist_medium, FontWeight.Medium), Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold), Font(R.font.geist_extrabold, FontWeight.ExtraBold),
)
val MonoF = FontFamily(Font(R.font.geistmono_regular, FontWeight.Normal), Font(R.font.geistmono_medium, FontWeight.Medium))

@Composable
fun Mono(text: String, size: TextUnit = 10.sp, color: Color = Txt3, modifier: Modifier = Modifier, spacing: TextUnit = 2.sp, caps: Boolean = true) =
    Text(if (caps) text.uppercase() else text, modifier, color = color, fontFamily = MonoF, fontWeight = FontWeight.Medium, fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = spacing)

@Composable
fun T(text: String, size: TextUnit = 14.sp, weight: FontWeight = FontWeight.Medium, color: Color = Txt, modifier: Modifier = Modifier, lines: Int = 1, align: TextAlign? = null, spacing: TextUnit = 0.sp, lh: Float = 1.25f) =
    Text(text, modifier, color = color, fontFamily = Pjs, fontWeight = weight, fontSize = size, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align, letterSpacing = spacing, lineHeight = size * lh)

@Composable
fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = Brand) = Mono(text, 9.5.sp, color, modifier, spacing = 2.4.sp)

/** The control that was last pressed, so focus returns there after the player or a page closes. */
object LastFocus { var fr: FocusRequester? = null }

/** True on a handset: upright, touch, tabs along the bottom. Set once when the app opens. */
object Device { var phone = false }

fun isTvDevice(ctx: android.content.Context): Boolean {
    val pm = ctx.packageManager
    val cfg = ctx.resources.configuration
    val ui = (cfg.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
    val dm = android.util.DisplayMetrics()
    @Suppress("DEPRECATION") (ctx.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(dm)
    val box = dm.densityDpi <= 160 && maxOf(dm.widthPixels, dm.heightPixels) >= 1280
    // Cheap boxes often claim a touchscreen and no TV features, but they have no motion sensor and no battery; every phone has both.
    val noSensor = (ctx.getSystemService(android.content.Context.SENSOR_SERVICE) as? android.hardware.SensorManager)?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) == null
    val noBattery = runCatching { ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))?.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, true) == false }.getOrDefault(false)
    return ui || pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("android.software.leanback_only") || pm.hasSystemFeature("amazon.hardware.fire_tv") ||
        pm.hasSystemFeature("android.hardware.type.television") || !pm.hasSystemFeature("android.hardware.touchscreen") || box || noSensor || noBattery
}

/** A real handset: touch, battery, motion sensor, small screen and a display that is naturally upright. Everything else gets the TV layout. */
fun isPhone(ctx: android.content.Context): Boolean {
    if (isTvDevice(ctx)) return false
    if (ctx.resources.configuration.smallestScreenWidthDp >= 600) return false
    val dm = android.util.DisplayMetrics()
    @Suppress("DEPRECATION") val disp = (ctx.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
    @Suppress("DEPRECATION") disp.getRealMetrics(dm)
    val turned = disp.rotation == android.view.Surface.ROTATION_90 || disp.rotation == android.view.Surface.ROTATION_270
    return if (turned) dm.widthPixels > dm.heightPixels else dm.heightPixels > dm.widthPixels
}

/** Phones draw on a canvas 390 across the short side, so every handset gets the same proportions whatever its size or font setting. */
@Composable
fun PhoneCanvas(content: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    val real = LocalDensity.current
    val d = minOf(cfg.screenWidthDp, cfg.screenHeightDp) * real.density / 390f
    val canvas = remember(cfg, d) { android.content.res.Configuration(cfg).apply { screenWidthDp = Math.round(cfg.screenWidthDp * real.density / d); screenHeightDp = Math.round(cfg.screenHeightDp * real.density / d); densityDpi = Math.round(d * 160f); fontScale = 1f } }
    CompositionLocalProvider(LocalDensity provides Density(d, 1f), LocalConfiguration provides canvas) {
        Box(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
    }
}

/** Every TV draws on the same 1280-wide canvas so the layout is identical on every box. */
@Composable
fun TvCanvas(content: @Composable () -> Unit) {
    val cfg = LocalConfiguration.current
    val real = LocalDensity.current
    val d = maxOf(cfg.screenWidthDp, cfg.screenHeightDp) * real.density / 1280f
    val canvas = remember(cfg, d) { android.content.res.Configuration(cfg).apply { screenWidthDp = 1280; screenHeightDp = Math.round(minOf(cfg.screenWidthDp, cfg.screenHeightDp) * real.density / d); densityDpi = Math.round(d * 160f); fontScale = 1f } }
    CompositionLocalProvider(LocalDensity provides Density(d, 1f), LocalConfiguration provides canvas) { content() }
}

/** Everything pressable: remote focus (lift, ice ring, glow), touch dip, OK = click, hold OK = long. */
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
    shine: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    // A band of light crosses a cover once, each time it is highlighted.
    val sweep = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(focused) { if (shine && focused) { sweep.snapTo(0f); sweep.animateTo(1f, tween(750)) } else sweep.snapTo(1f) }
    var held by remember { mutableStateOf(false) }
    val own = requester ?: remember { FocusRequester() }
    val click = { LastFocus.fr = own; onClick() }
    val long: (() -> Unit)? = onLong?.let { f -> { LastFocus.fr = own; f() } }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.96f else if (focused) lift else 1f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "lift")
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(180), label = "glow")
    // A highlighted item is scrolled fully into view with the page margin beside it, so nothing sits half off the edge of the screen.
    val reveal = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val revealScope = androidx.compose.runtime.rememberCoroutineScope()
    var box by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val margin = with(LocalDensity.current) { pad.toPx() }
    val pinned = LocalPinned.current
    Box(
        modifier.focusRequester(own)
            .bringIntoViewRequester(reveal).onSizeChanged { box = it }
            .then(if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                if (glow > 0f && ring) for (i in 1..4) {
                    val o = shape.createOutline(Size(size.width + i * 6f, size.height + i * 6f), layoutDirection, this)
                    translate(-i * 3f, -i * 3f + 3f) { drawOutline(o, Brand.copy(alpha = 0.07f * glow)) }
                }
            }
            .onFocusChanged {
                focused = it.isFocused; onFocus?.invoke(it.isFocused)
                if (it.isFocused && box.width > 0 && !pinned) revealScope.launch { runCatching { reveal.bringIntoView(androidx.compose.ui.geometry.Rect(-margin, -margin / 4, box.width + margin, box.height + margin / 4)) } }
            }
            .onPreviewKeyEvent { e ->
                if (onLong == null || (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter)) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) { if (e.nativeKeyEvent.repeatCount >= 2 && !held) { held = true; long?.invoke() }; true }
                else { val was = held; held = false; if (!was) click(); true }
            }
            .clip(shape)
            .drawWithContent {
                drawContent()
                val v = sweep.value
                if (shine && v < 1f) {
                    val band = size.width * 0.45f; val x = -band + (size.width + size.height + band * 2) * v
                    drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.34f), Color.Transparent), start = Offset(x - band, 0f), end = Offset(x, band)))
                }
            }
            .combinedClickable(interactionSource = src, indication = null, onClick = click, onLongClick = long)
            .then(if (ring && focused) Modifier.border(2.dp, Brand, shape) else Modifier),
    ) { content(focused) }
}

@Composable
fun Img(url: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(10.dp), px: Int = 400, icon: ImageVector = Lucide.Film) {
    Box(modifier.clip(shape).background(Elev), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.fillMaxSize(0.26f), tint = Color.White.copy(alpha = 0.12f))
        if (url.isNotEmpty()) AsyncImage(ImageRequest.Builder(LocalContext.current).data(url).size(px).crossfade(250).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun PillButton(label: String, icon: ImageVector? = null, primary: Boolean = false, tag: String = "", modifier: Modifier = Modifier, requester: FocusRequester? = null, violet: Boolean = false, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.06f, requester = requester) { f ->
        val bg = when { violet -> Brush.horizontalGradient(listOf(VioletDeep, VioletHi)); primary -> Brush.verticalGradient(listOf(Color.White, BrandHi)); else -> Brush.verticalGradient(listOf(Color(0xFF151A2E).copy(alpha = if (f) 1f else 0.82f), Color(0xFF151A2E).copy(alpha = if (f) 1f else 0.82f))) }
        Row(Modifier.height(40.dp).background(bg).then(if (primary || violet || f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            val fg = if (primary || (violet && VioletHi.luminance() > 0.5f)) Ink else Txt
            if (icon != null) { Icon(icon, null, Modifier.size(15.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
            T(label, 13.5.sp, FontWeight.Bold, fg)
        }
    }
}

@Composable
fun Chip(label: String, on: Boolean, tag: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.06f, requester = requester) { f ->
        Box(Modifier.height(32.dp).background(if (on) BrandHi else Color.White.copy(alpha = if (f) 0.18f else 0.07f)).then(if (on || f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            T(label, 12.sp, FontWeight.Bold, if (on) Ink else Txt)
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

class Load<T>(val value: T?, val failed: Boolean, val retry: () -> Unit)
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): Load<T> {
    var v by remember(*keys) { mutableStateOf<T?>(null) }
    var failed by remember(*keys) { mutableStateOf(false) }
    var n by remember { mutableIntStateOf(0) }
    LaunchedEffect(n, *keys) { failed = false; runCatching { block() }.onSuccess { v = it }.onFailure { if (it !is kotlinx.coroutines.CancellationException) failed = true } }
    return Load(v, failed) { n++ }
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

val pad: Dp get() = if (Device.phone) 16.dp else 51.dp

/** Wide picture for a title: its own backdrop, or the standard one for its IMDb id. */
fun artFor(t: Title): String = t.backdrop.ifEmpty { if (t.id.startsWith("tt")) "https://images.metahub.space/background/medium/${t.id}/img" else "" }

/** Portrait cover, same as V2: the name and year sit on the bottom of the picture. */
@Composable
fun PosterCard(t: Title, tag: String, width: Dp = 144.dp, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Press(onClick, Modifier.width(width), tag = tag, onLong = onLong, shape = shape, lift = 1.06f, requester = requester, onFocus = onFocus, shine = true) { f ->
        Img(t.poster, Modifier.width(width).height(width * 1.5f), shape, 360)
        Box(Modifier.align(Alignment.BottomStart).width(width).height(width * 0.6f).background(Brush.verticalGradient(0f to Color.Transparent, 0.78f to Color(0xEE06080F), 1f to Color(0xFF06080F))))
        if (!f) Box(Modifier.width(width).height(width * 1.5f).border(1.dp, Color.White.copy(alpha = 0.06f), shape))
        Column(Modifier.align(Alignment.BottomStart).width(width).padding(horizontal = 11.dp, vertical = 10.dp)) {
            T(t.name, 13.sp, FontWeight.SemiBold, Txt, lines = 2, spacing = (-0.2).sp)
            Mono(listOf(t.year, if (t.type == "series") "Series" else "Movie").filter { it.isNotEmpty() }.joinToString(" · "), 7.5.sp, Txt2, Modifier.padding(top = 4.dp), spacing = 1.4.sp)
        }
    }
}

/** 16:9 card with a progress line, for Continue Watching. */
@Composable
fun WideCard(title: String, sub: String, image: String, progress: Float, tag: String, width: Dp = 260.dp, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = null, badge: Pair<String, Color>? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(width)) {
        Press(onClick, tag = tag, onLong = onLong, shape = shape, lift = 1.04f, requester = requester, onFocus = onFocus, shine = true) { _ ->
            Img(image, Modifier.width(width).height(width * 0.5625f), shape, 560)
            Box(Modifier.width(width).height(width * 0.5625f).background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xCC060914))))
            Icon(Lucide.Play, null, Modifier.align(Alignment.Center).size(30.dp).clip(CircleShape).background(Color(0x99060914)).padding(8.dp), tint = Txt)
            if (badge != null) Mono(badge.first, 8.sp, Color(0xFF06080F), Modifier.align(Alignment.TopEnd).padding(8.dp).background(badge.second, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 3.dp).testTag("$tag-badge"), spacing = 1.2.sp)
            if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).fillMaxHeight().background(Brand))
            }
        }
        T(title, 13.sp, FontWeight.Bold, Txt, Modifier.padding(top = 9.dp))
        if (sub.isNotEmpty()) T(sub, 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 2.dp))
    }
}

@Composable
fun BackChip(label: String = "Back", requester: FocusRequester? = null) {
    Press({ Nav.back() }, tag = "back-button", shape = CircleShape, lift = 1.05f, requester = requester) { f ->
        Row(Modifier.height(32.dp).background(Color.White.copy(alpha = if (f) 0.18f else 0.07f)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.ArrowLeft, null, Modifier.size(12.dp), tint = Txt); Spacer(Modifier.width(8.dp)); T(label, 11.5.sp, FontWeight.SemiBold)
        }
    }
}

@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val m = remember(text) { runCatching { QRCodeWriter().encode(text.ifEmpty { "http://movies" }, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1)) }.getOrNull() }
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(9.dp).testTag("phone-qr-code")) {
        if (m == null) return@Canvas
        val cell = size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}

@Composable
fun rememberEntryFocus(ready: Boolean = true): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(ready) { if (ready) { kotlinx.coroutines.delay(140); runCatching { fr.requestFocus() } } }
    return fr
}
