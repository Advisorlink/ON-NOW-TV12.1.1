package tv.vesper.app.movies

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.vesper.app.DockState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke

/** Reborn Play's own control bar for movies and shows: one glass panel with the title logo, synopsis, scrubber and controls. */
private val Blue = Color(0xFF5DC8FF)
private val Geist = Pjs
private val Cream = Color(0xFFF5F7FA)
private val DockInk = Color(0xFF0A1222)
private val Glass = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.07f)))   // glossy button face

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0); val h = t / 3600; val m = t % 3600 / 60; val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun Modifier.onOk(action: () -> Unit) = onKeyEvent { e ->
    if (e.key == Key.Enter || e.key == Key.DirectionCenter || e.key == Key.NumPadEnter) { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) action(); true } else false
}

/** A finger tap does what OK does on the remote. Touch only, so the remote's own handling is untouched. */
@Composable
private fun Modifier.tap(action: () -> Unit): Modifier {
    val act by rememberUpdatedState(action)
    return pointerInput(Unit) { detectTapGestures { act() } }
}

/** The player layout: cover beside the logo and synopsis (the one look kept). */
object PlayerLook { const val style = 2 }

private val Face = Color(0x66060B14)                       // dark see-through button face
private val Edge = Color.White.copy(alpha = 0.38f)
private val Navy = Color(0xC70A1630)
private val Glow = Color(0xFF2E9BFF)
/** A soft blue halo behind a round or pill control. */
private fun Modifier.halo(strength: Float) = drawBehind {
    if (strength <= 0f) return@drawBehind
    val r = size.maxDimension * 0.78f
    scale(1f, (size.minDimension / size.maxDimension).coerceAtLeast(0.55f)) { drawCircle(Brush.radialGradient(0.45f to Glow.copy(alpha = 0.55f * strength), 1f to Color.Transparent, center = center, radius = r), r) }
}
/** Dark glass button with a fine light rim. Highlight = glowing blue rim. */
private fun Modifier.btn(on: Boolean, u: Float) = halo(if (on) 1f else 0f).clip(CircleShape)
    .background(Navy)
    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.02f))))
    .then(if (on) Modifier.border((3.5f * u).dp, Brush.verticalGradient(listOf(Color(0xFF9BE0FF), Glow)), CircleShape) else Modifier.border((1.6f * u).dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f))), CircleShape))

@Composable
fun MoviesPlayerDock(st: DockState) {
    val ctx = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val u = maxWidth.value / 1890f                 // every size below is in pixels of the 1890-wide design
        fun d(px: Float): Dp = (px * u).dp
        fun f(px: Float) = (px * u).sp
        val logo = st.logoUrl.ifBlank { EpisodeQueue.logo }
        val screenH = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp.toPx() }
        val look = PlayerLook.style; val cover = st.info.poster
        val coverShape = RoundedCornerShape(d(12f))
        val playFocus = remember { FocusRequester() }
        val nextFocus = remember { FocusRequester() }
        // Near the credits the controls open with "Next episode" already highlighted.
        LaunchedEffect(Unit) { runCatching { if (st.hasNextEp) nextFocus.requestFocus() else playFocus.requestFocus() }.onFailure { runCatching { playFocus.requestFocus() } } }

        // scrub: Left / Right move a marker, the jump happens once you pause on it
        var pending by remember { mutableStateOf<Long?>(null) }
        // the episode highlighted in the strip below: its own description takes the place of the show's
        var peek by remember { mutableStateOf<Episode?>(null) }
        LaunchedEffect(pending) { val t = pending ?: return@LaunchedEffect; delay(260); st.onSeekTo(t); pending = null }

        Column(Modifier.fillMaxWidth().drawBehind {
            // soft black behind the words on the left, and along the bottom behind the controls
            val cy = size.height * 0.58f
            scale(1.9f, 1f, Offset(0f, cy)) { drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = 0.80f), 0.55f to Color.Black.copy(alpha = 0.50f), 1f to Color.Transparent, center = Offset(0f, cy), radius = cy), cy, Offset(0f, cy)) }
            // darker along the bottom
            drawRect(Brush.verticalGradient(0.42f to Color.Transparent, 0.72f to Color.Black.copy(alpha = 0.70f), 1f to Color.Black.copy(alpha = 0.96f)))
            // vignette: all four corners of the screen fall off to black
            val top = size.height - screenH; val r = size.width * 0.42f
            for (c in listOf(Offset(0f, top), Offset(size.width, top), Offset(0f, size.height), Offset(size.width, size.height)))
                drawCircle(Brush.radialGradient(0f to Color.Black.copy(alpha = 0.78f), 0.6f to Color.Black.copy(alpha = 0.28f), 1f to Color.Transparent, center = c, radius = r), r, c)
        }.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); st.onActivity() } } }.padding(top = d(110f))) {

            // ── title logo · synopsis · year / runtime / quality
            Row(Modifier.padding(start = d(47f)), verticalAlignment = Alignment.Bottom) {
                if (look == 2 && cover.isNotBlank()) {
                    AsyncImage(cover, null, Modifier.size(d(206f), d(309f)).clip(coverShape).border(d(1.5f), Color.White.copy(alpha = 0.25f), coverShape), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(d(32f)))
                }
            Column {
                if (look == 1 && cover.isNotBlank()) {
                    AsyncImage(cover, null, Modifier.size(d(150f), d(225f)).clip(coverShape).border(d(1.5f), Color.White.copy(alpha = 0.25f), coverShape), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(d(18f)))
                }
                Box(Modifier.width(d(640f)).height(d(132f)), contentAlignment = Alignment.BottomStart) {
                    if (logo.isNotBlank()) AsyncImage(logo, st.info.title, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart)
                    else Text(st.info.title.uppercase(), color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = f(64f), lineHeight = f(70f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val about = peek?.let { it.overview.takeIf { o -> o.isNotBlank() } ?: "No description for this episode." } ?: st.info.synopsis.ifBlank { EpisodeQueue.version.let { EpisodeQueue.about() } }
                peek?.let { Text("S${it.season} E${it.number}  ·  ${it.name}", color = Blue, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = f(22f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = d(16f)).width(d(720f))) }
                if (about.isNotBlank()) Text(about, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = f(22f), lineHeight = f(32f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = d(if (peek != null) 6f else 20f)).width(d(720f)))
                Row(Modifier.padding(top = d(14f)), verticalAlignment = Alignment.CenterVertically) {
                    val meta = listOfNotNull(st.info.year.takeIf { it.isNotBlank() }, st.info.runtime.takeIf { it.isNotBlank() }?.let { "Runtime $it" }).joinToString("  ·  ")
                    if (meta.isNotBlank()) { Text(meta, color = Color(0xFFE8EBF0), fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = f(20f), maxLines = 1); Spacer(Modifier.width(d(12f))) }
                    val src = (st.info.quality + " " + (st.streams.firstOrNull { it.selected }?.let { it.label + " " + it.quality } ?: "")).lowercase()
                    val q = when { "2160" in src || "4k" in src || "uhd" in src -> "4K"; "1080" in src -> "FULL HD"; "720" in src -> "HD"; else -> null }
                    val hdr = when { "dolby vision" in src || Regex("\\b(dv|dovi)\\b").containsMatchIn(src) -> "DOLBY VISION"; "hdr" in src -> "HDR"; else -> null }
                    listOfNotNull(q, hdr).forEach {
                        Text(it, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = f(16f), letterSpacing = f(1.2f), maxLines = 1,
                            modifier = Modifier.padding(end = d(8f)).border(d(1.8f), Color.White.copy(alpha = 0.9f), RoundedCornerShape(d(8f))).padding(horizontal = d(9f), vertical = d(4f)))
                    }
                }
            }

            }

            // ── scrubber
            Row(Modifier.fillMaxWidth().padding(start = d(50f), end = d(50f), top = d(36f)), verticalAlignment = Alignment.CenterVertically) {
                val dur = st.durationMs.coerceAtLeast(1L)
                val shown = pending ?: st.positionMs
                var barOn by remember { mutableStateOf(false) }
                Text(clock(shown), color = Color.White, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = f(21f), maxLines = 1, modifier = Modifier.widthIn(min = d(72f)))
                BoxWithConstraints(Modifier.weight(1f).height(d(34f)).onFocusChanged { barOn = it.isFocused }.focusable().onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            st.onActivity()
                            val step = if (e.nativeKeyEvent.repeatCount > 12) 60_000L else if (e.nativeKeyEvent.repeatCount > 4) 30_000L else 10_000L
                            pending = ((pending ?: st.positionMs) + if (e.key == Key.DirectionRight) step else -step).coerceIn(0L, st.durationMs.coerceAtLeast(0L)); true
                        }
                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> { if (e.nativeKeyEvent.repeatCount == 0) { pending?.let { st.onSeekTo(it); pending = null } ?: st.onPlayPause() }; true }
                        else -> false
                    }
                }
                    // touch: tap or drag along the bar; the jump happens when the finger pauses or lifts
                    .pointerInput(st.durationMs) { detectTapGestures { o -> if (st.durationMs > 0L) pending = ((o.x / size.width).coerceIn(0f, 1f) * st.durationMs).toLong() } }
                    .pointerInput(st.durationMs) { detectHorizontalDragGestures { c, _ -> if (st.durationMs > 0L) pending = ((c.position.x / size.width).coerceIn(0f, 1f) * st.durationMs).toLong() } },
                    contentAlignment = Alignment.CenterStart) {
                    val frac = if (st.durationMs <= 0L) 0f else (shown.toFloat() / dur).coerceIn(0f, 1f)   // length not known yet (still loading): empty, not full
                    val thumb = d(if (barOn) 30f else 24f)
                    Box(Modifier.fillMaxWidth().height(d(8f)).clip(CircleShape).background(Color.White.copy(alpha = 0.26f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Brush.horizontalGradient(listOf(Glow, Color(0xFF6FD6FF)))))
                    }
                    Box(Modifier.offset(x = ((maxWidth - thumb) * frac)).size(thumb).halo(if (barOn) 1.4f else 0.8f).clip(CircleShape).background(Color.White).then(if (barOn) Modifier.border(d(3f), Glow, CircleShape) else Modifier))
                }
                Text("-" + clock(st.durationMs - shown), color = Color.White, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = f(21f), maxLines = 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(min = d(104f)))
            }

            // ── controls
            Row(Modifier.fillMaxWidth().padding(start = d(50f), end = d(50f), top = d(16f)).height(d(104f)), verticalAlignment = Alignment.CenterVertically) {
                Round(Icons.Filled.Replay, "10s", u) { st.onSeekBy(-10_000L) }
                Spacer(Modifier.width(d(12f)))
                var playOn by remember { mutableStateOf(false) }
                Box(Modifier.size(d(104f)).halo(if (playOn) 1.5f else 0.75f).clip(CircleShape).background(Color(0xE6071022)).border(d(if (playOn) 6f else 4f), Brush.verticalGradient(listOf(Color(0xFF8FDBFF), Glow)), CircleShape)
                    .focusRequester(playFocus).onFocusChanged { playOn = it.isFocused }.focusable().onOk(st.onPlayPause).tap(st.onPlayPause), contentAlignment = Alignment.Center) {
                    Icon(if (st.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (st.isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(d(52f)))
                }
                Spacer(Modifier.width(d(12f)))
                Round(Icons.Filled.Refresh, "10s", u) { st.onSeekBy(10_000L) }
                Spacer(Modifier.width(d(12f)))
                Volume(ctx, u, st.onActivity)
                Spacer(Modifier.weight(1f))
                if (st.hasNextEp) { Pill(Icons.Filled.SkipNext, "Next episode", u, st.onNextEp, nextFocus); Spacer(Modifier.width(d(12f))) }
                Pill(Icons.Filled.SwapHoriz, "Swap stream", u, st.onStreams)
                Spacer(Modifier.width(d(12f)))
                Pill(Icons.Outlined.ClosedCaption, "Subs", u, st.onSubs)
                Spacer(Modifier.width(d(12f)))
                val layout = st.audios.firstOrNull { it.selected }?.label.orEmpty().lowercase().let { l ->
                    when { "atmos" in l -> "Atmos"; "7.1" in l -> "7.1"; "5.1" in l || "6ch" in l || "6 ch" in l -> "5.1"; "stereo" in l || "2.0" in l || "2ch" in l -> "Stereo"; else -> null }
                }
                Pill(Icons.Filled.MusicNote, if (layout != null) "Audio · $layout" else "Audio", u, st.onAudio)
                Spacer(Modifier.width(d(12f)))
                Round(Icons.Outlined.Info, null, u, st.onInfo)
                Spacer(Modifier.width(d(12f)))
                Round(Icons.Filled.Settings, null, u, st.onSettings)
                Spacer(Modifier.width(d(12f)))
                Round(Icons.Filled.Fullscreen, null, u, st.onAspect)
            }
            EpisodeStrip(u, st.onActivity) { peek = it }
        }
    }
}

/** Round outlined button; [caption] sits under a smaller icon (the 10m skips). Highlight = blue outline. */
@Composable
private fun Round(icon: ImageVector, caption: String?, u0: Float, onClick: () -> Unit) {
    val u = u0 * 0.78f   // controls are drawn smaller than the design mock-up, in line with the rest of the app
    var on by remember { mutableStateOf(false) }
    Box(Modifier.size((94 * u).dp).btn(on, u).onFocusChanged { on = it.isFocused }.focusable().onOk(onClick).tap(onClick), contentAlignment = Alignment.Center) {
        if (caption == null) Icon(icon, null, tint = Color.White, modifier = Modifier.size((44 * u).dp))
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size((40 * u).dp))
            Text(caption, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = (19 * u).sp, lineHeight = (20 * u).sp, modifier = Modifier.offset(y = (-3 * u).dp))
        }
    }
}

@Composable
private fun Pill(icon: ImageVector, label: String, u0: Float, onClick: () -> Unit, requester: FocusRequester? = null) {
    val u = u0 * 0.78f   // controls are drawn smaller than the design mock-up, in line with the rest of the app
    var on by remember { mutableStateOf(false) }
    Row(Modifier.height((94 * u).dp).btn(on, u).then(if (requester != null) Modifier.focusRequester(requester) else Modifier).onFocusChanged { on = it.isFocused }.focusable().onOk(onClick).tap(onClick)
        .padding(start = (28 * u).dp, end = (30 * u).dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size((32 * u).dp))
        Spacer(Modifier.width((12 * u).dp))
        Text(label, color = Color.White, fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = (26 * u).sp, maxLines = 1)
    }
}

/** Speaker button + level. OK on the speaker switches the level on: then Left / Right change the volume, OK again to finish. */
@Composable
private fun Volume(ctx: Context, u0: Float, onActivity: () -> Unit) {
    val u = u0 * 0.78f   // controls are drawn smaller than the design mock-up, in line with the rest of the app
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var level by remember { mutableStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var on by remember { mutableStateOf(false) }
    var adjust by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(700); level = am.getStreamVolume(AudioManager.STREAM_MUSIC) } }
    Row(Modifier.onFocusChanged { on = it.isFocused; if (!it.isFocused) adjust = false }.focusable().onKeyEvent { e ->
        val ok = e.key == Key.Enter || e.key == Key.DirectionCenter || e.key == Key.NumPadEnter
        when {
            ok -> { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) adjust = !adjust; true }
            adjust && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) -> {
                if (e.type == KeyEventType.KeyDown) {
                    onActivity()
                    runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (e.key == Key.DirectionRight) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) }
                    level = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
                true
            }
            else -> false
        }
    }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size((94 * u).dp).btn(on, u).tap { runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) }; level = am.getStreamVolume(AudioManager.STREAM_MUSIC) }, contentAlignment = Alignment.Center) {
            Icon(if (level == 0) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Volume", tint = Color.White, modifier = Modifier.size((40 * u).dp))
        }
        Spacer(Modifier.width((18 * u).dp))
        BoxWithConstraints(Modifier.width((136 * u).dp).height((34 * u).dp).pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round((c.position.x / size.width).coerceIn(0f, 1f) * max), 0) }; level = am.getStreamVolume(AudioManager.STREAM_MUSIC) } }, contentAlignment = Alignment.CenterStart) {
            val frac = level.toFloat() / max
            val thumb = (30 * u).dp
            Box(Modifier.fillMaxWidth().height((12 * u).dp).clip(CircleShape).background(Color.White.copy(alpha = 0.34f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Brush.horizontalGradient(listOf(Glow, Color(0xFF6FD6FF)))))
            }
            Box(Modifier.offset(x = (maxWidth - thumb) * frac).size(thumb).clip(CircleShape).background(Color.White).then(if (adjust) Modifier.border((3 * u).dp, Glow, CircleShape) else Modifier))
        }
    }
}

/** The glowing arc under the controls and, below it, this season's episodes. They peek over the bottom edge; Down brings them up. */
@Composable
private fun EpisodeStrip(u: Float, onActivity: () -> Unit, onPeek: (Episode?) -> Unit) {
    val ctx = LocalContext.current
    fun d(px: Float): Dp = (px * u).dp
    val cur = EpisodeQueue.current
    val eps = remember(cur, EpisodeQueue.version) { EpisodeQueue.season() }
    var focused by remember { mutableStateOf(-1) }
    val open = focused >= 0
    // the arc: a wide shallow curve that fades out at both ends, with a chevron pointing at what is below
    Box(Modifier.fillMaxWidth().height(d(if (eps.isEmpty()) 30f else 78f)).drawBehind {
        if (eps.isEmpty()) return@drawBehind
        val w = size.width; val top = size.height * 0.30f
        fun arc(stroke: Float, alpha: Float) = drawArc(Brush.horizontalGradient(0f to Color.Transparent, 0.22f to Glow.copy(alpha = alpha), 0.5f to Color(0xFFBFE9FF).copy(alpha = alpha), 0.78f to Glow.copy(alpha = alpha), 1f to Color.Transparent),
            startAngle = 180f, sweepAngle = 180f, useCenter = false, topLeft = Offset(-w * 0.06f, top), size = Size(w * 1.12f, size.height * 1.5f), style = Stroke(stroke))
        arc(14f * u * density, 0.10f); arc(7f * u * density, 0.22f); arc(2.4f * u * density, 0.95f)
    }, contentAlignment = Alignment.BottomCenter) {
        if (eps.isNotEmpty()) Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(d(46f)))
    }
    if (eps.isEmpty()) return
    val h by animateDpAsState(d(if (open) 250f else 92f), label = "episodes")
    val state = rememberLazyListState((eps.indexOfFirst { it.id == cur }).coerceAtLeast(0))
    val player = remember(ctx) { var c: Context? = ctx; while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext; c as? android.app.Activity }
    // Keep the highlighted episode whole and near the middle; the last one used to sit half off the screen.
    LaunchedEffect(focused) {
        if (focused < 0) return@LaunchedEffect
        val info = state.layoutInfo; val item = info.visibleItemsInfo.firstOrNull()?.size ?: 0
        runCatching { state.animateScrollToItem(focused, -((info.viewportEndOffset - info.viewportStartOffset - item) / 2 - info.beforeContentPadding).coerceAtLeast(0)) }
    }
    LazyRow(Modifier.fillMaxWidth().height(h), state = state, contentPadding = PaddingValues(horizontal = d(50f)), horizontalArrangement = Arrangement.spacedBy(d(20f)), verticalAlignment = Alignment.Top) {
        itemsIndexed(eps, key = { _, e -> e.id }) { i, e ->
            val on = focused == i; val now = e.id == cur
            val frac = remember(e.id, cur) { EpisodeQueue.fraction(ctx, e.id) }
            val shape = RoundedCornerShape(d(18f))
            Column(Modifier.width(d(340f)).padding(top = d(8f))) {
                Box(Modifier.fillMaxWidth().height(d(190f)).halo(if (on) 0.9f else 0f).clip(shape).background(Color(0xFF0A1630))
                    .border(d(if (on) 4f else 1.5f), if (on) Glow else Color.White.copy(alpha = 0.22f), shape)
                    .onFocusChanged { if (it.isFocused) { focused = i; onPeek(e); onActivity() } else if (focused == i) { focused = -1; onPeek(null) } }.focusable()
                    .onOk { if (now) onActivity() else EpisodeQueue.play(player, e) }.tap { if (now) onActivity() else EpisodeQueue.play(player, e) }) {
                    AsyncImage(EpisodeQueue.showArt(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)   // stays visible if this episode has no still of its own
                    if (e.thumb.isNotEmpty()) AsyncImage(e.thumb, e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))))
                    val tag = when { now -> "WATCHING" to Glow; frac >= 0.95f -> "WATCHED" to Color(0xFF22C55E); frac > 0.02f -> "CONTINUE" to Color(0xFFFFB74A); else -> null }
                    if (tag != null) Text(tag.first, color = if (now) Color.White else DockInk, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = (15 * u).sp, letterSpacing = (1 * u).sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(d(10f)).clip(RoundedCornerShape(d(8f))).background(tag.second).padding(horizontal = d(10f), vertical = d(4f)))
                    Text("E${e.number}", color = Color.White, fontFamily = Geist, fontWeight = FontWeight.Black, fontSize = (26 * u).sp, modifier = Modifier.align(Alignment.BottomStart).padding(start = d(14f), bottom = d(12f)))
                    if (frac > 0.02f && frac < 0.95f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(d(6f)).background(Color.White.copy(alpha = 0.25f))) { Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Glow)) }
                }
                Text(e.name.ifBlank { "Episode ${e.number}" }, color = if (on) Color.White else Color(0xFFD5DBE6), fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = (20 * u).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = d(10f), start = d(4f)))
            }
        }
    }
}

/** The show being played and its episodes, so the player can list this season and offer the next one. */
object EpisodeQueue {
    private var meta: Meta? = null
    private var app: Context? = null
    var logo by mutableStateOf("")
    var current by mutableStateOf("")
    var version by mutableStateOf(0)
    private fun label(e: Episode) = "S%02dE%02d".format(e.season, e.number)

    fun set(m: Meta, ep: Episode?) { meta = if (ep != null) m else null; logo = m.logo; current = ep?.id.orEmpty(); version++ }
    fun season(): List<Episode> { val l = meta?.episodes ?: return emptyList(); val s = l.firstOrNull { it.id == current }?.season ?: return emptyList(); return l.filter { it.season == s } }
    fun about(): String = meta?.t?.synopsis.orEmpty()
    fun showArt(): String = meta?.t?.let { it.backdrop.ifEmpty { it.poster } }.orEmpty()
    fun fraction(ctx: Context, cwId: String): Float = runCatching {
        val o = org.json.JSONObject(ctx.getSharedPreferences("onnowtv_progress", Context.MODE_PRIVATE).getString(cwId, null) ?: return 0f)
        val d = o.optLong("durationMs"); if (d > 0) (o.optLong("positionMs").toFloat() / d).coerceIn(0f, 1f) else 0f
    }.getOrDefault(0f)

    /** Leave the episode on screen and start [e]. */
    fun play(player: android.app.Activity?, e: Episode) {
        val m = meta ?: return; val a = app ?: return
        player?.finish()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Player.play(a, m, e, replace = true) }, 350)
    }

    fun install(ctx: Context) {
        app = ctx.applicationContext
        tv.vesper.app.PlayerDockSkin.dock = { MoviesPlayerDock(it) }
        tv.vesper.app.PlayerDockSkin.logo = { logo }
        tv.vesper.app.PlayerNextUp.after = after@{ cwId ->
            val m = meta ?: return@after null
            val i = m.episodes.indexOfFirst { it.id == cwId }; if (i < 0) return@after null
            val n = m.episodes.getOrNull(i + 1) ?: return@after null
            tv.vesper.app.NextUpItem("episode:${n.id}", n.id, "${m.t.name} · ${label(n)} ${n.name}", "${label(n)} · ${n.name}", n.thumb.ifEmpty { showArt() })
        }
        tv.vesper.app.PlayerNextUp.handoff = handoff@{ n ->
            val m = meta ?: return@handoff false; val a = app ?: return@handoff false
            val e = m.episodes.firstOrNull { it.id == n.cwId } ?: return@handoff false
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Player.play(a, m, e, replace = true) }, 350)
            true
        }
    }
}
