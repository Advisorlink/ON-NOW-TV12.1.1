package tv.onnowtv.tunes

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.activity.compose.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Every song, station or episode picked anywhere starts playing and opens the full-screen player. */
fun playNow(list: List<Track>, i: Int = 0) { if (list.isEmpty()) return; Playback.play(list, i); Nav.nowOpen = true }

class Pos(val ms: Long, val dur: Long)

@Composable
fun rememberPos(): Pos {
    var p by remember { mutableStateOf(Pos(0, 0)) }
    LaunchedEffect(Unit) { while (true) { val pl = Playback.player; p = Pos(pl.currentPosition.coerceAtLeast(0), pl.duration.takeIf { it > 0 } ?: 0); delay(250) } }
    return p
}

@Composable
private fun rememberSpin(): Float {
    var a by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Playback.playing) { if (Playback.playing) { var last = withFrameNanos { it }; while (true) { val n = withFrameNanos { it }; a = (a + (n - last) / 1e9f * 40f) % 360f; last = n } } }
    return a
}

@Composable
fun Disc(cover: String, d: Dp, angle: Float, vinyl: Boolean, modifier: Modifier = Modifier) {
    Box(modifier.size(d).graphicsLayer { rotationZ = angle }.clip(CircleShape).background(Color(0xFF0B0B0E)).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
        if (vinyl) Cover(cover, Modifier.size(d * 0.40f), CircleShape, 300) else Cover(cover, Modifier.fillMaxSize(), CircleShape, 500)
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            if (vinyl) { var k = 0.44f; while (k < 0.98f) { drawCircle(Color.White.copy(alpha = 0.08f), r * k, style = Stroke(1f)); k += 0.03f } }
            drawArc(Color.White.copy(alpha = if (vinyl) 0.07f else 0.14f), -70f, 36f, true); drawArc(Color.White.copy(alpha = if (vinyl) 0.07f else 0.14f), 110f, 36f, true)
        }
        Box(Modifier.size(d * (if (vinyl) 0.045f else 0.15f)).background(if (vinyl) Color(0xFFD8DCE4) else Color(0xFF0B0B0E), CircleShape).border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape))
    }
}

/** The artwork in the player, in the chosen style. `s` is the width it may use (the CD style is a little taller than wide). */
@Composable
fun Art(t: Track, s: Dp, modifier: Modifier = Modifier) {
    val skin = Store.skin
    val angle = if (skin == 2) 0f else rememberSpin()
    val p = remember(t.id, skin) { Animatable(0f) }
    LaunchedEffect(t.id, skin) { delay(250); p.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val sq = RoundedCornerShape(10.dp)
    val edge = Modifier.border(1.dp, Color.White.copy(alpha = 0.18f), sq)
    when (skin) {
        0 -> Box(modifier.size(s, s * 1.3f).testTag("player-art-cd")) {
            val d = s * 0.86f
            Disc(t.cover, d, angle, false, Modifier.align(Alignment.TopCenter).offset(y = s - d + s * 0.3f * p.value))
            Cover(t.cover, Modifier.size(s).then(edge), sq, 800)
        }
        1 -> Box(modifier.size(s).clipToBounds().testTag("player-art-vinyl")) {
            Box(Modifier.fillMaxSize().background(Color(0xFF12141C), RoundedCornerShape(14.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp)))
            Disc(t.cover, s * 0.9f, angle, true, Modifier.align(Alignment.Center).offset(x = -s * 1.1f * (1f - p.value)))
            Cover(t.cover, Modifier.fillMaxSize().graphicsLayer { translationX = -size.width * p.value; alpha = 1f - p.value }, sq, 800)
            val arm by animateFloatAsState(if (p.value >= 1f && Playback.playing) 24f else -6f, tween(900), label = "arm")
            Box(Modifier.align(Alignment.TopEnd).padding(top = s * 0.07f, end = s * 0.075f).size(s * 0.03f, s * 0.62f).graphicsLayer { rotationZ = arm; transformOrigin = TransformOrigin(0.5f, 0f); alpha = p.value }) {
                Box(Modifier.fillMaxSize().background(Color(0xFFCFD3DA), CircleShape))
                Box(Modifier.align(Alignment.BottomCenter).requiredSize(s * 0.075f, s * 0.11f).background(Color(0xFF48BBFA), RoundedCornerShape(4.dp)).border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(4.dp)))
            }
            Box(Modifier.align(Alignment.TopEnd).padding(top = s * 0.035f, end = s * 0.045f).size(s * 0.09f).graphicsLayer { alpha = p.value }.background(Color(0xFF2A2F3F), CircleShape).border(2.dp, Color(0xFFCFD3DA), CircleShape))
        }
        else -> Cover(t.cover, modifier.size(s).then(edge).testTag("player-art-cover"), sq, 800)
    }
}

/** Scrub bar. Remote: left / right jump 10 seconds. Touch: tap or drag. */
@Composable
fun Scrubber(pos: Pos, live: Boolean, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    var w by remember { mutableIntStateOf(1) }
    var drag by remember { mutableStateOf(-1f) }
    val frac = if (drag >= 0) drag else if (pos.dur > 0) (pos.ms.toFloat() / pos.dur).coerceIn(0f, 1f) else if (live) 1f else 0f
    val thick by animateFloatAsState(if (focused || drag >= 0) 8f else 4f, label = "thick")
    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(24.dp).testTag("player-scrubber").onSizeChanged { w = it.width.coerceAtLeast(1) }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (live || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) { Key.DirectionRight -> { Playback.seek((Playback.player.currentPosition + 10_000).coerceAtMost(pos.dur)); true }; Key.DirectionLeft -> { Playback.seek((Playback.player.currentPosition - 10_000).coerceAtLeast(0)); true }; else -> false }
            }
            .focusable()
            .pointerInput(live, pos.dur) { if (!live && pos.dur > 0) detectTapGestures { o -> Playback.seek((o.x / w * pos.dur).toLong()) } }
            .pointerInput(live, pos.dur) {
                if (!live && pos.dur > 0) detectHorizontalDragGestures(onDragStart = { o -> drag = (o.x / w).coerceIn(0f, 1f) }, onDragEnd = { Playback.seek((drag * pos.dur).toLong()); drag = -1f }, onDragCancel = { drag = -1f }) { c, _ -> drag = (c.position.x / w).coerceIn(0f, 1f) }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(thick.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)))
            Box(Modifier.fillMaxWidth(frac).height(thick.dp).clip(CircleShape).background(Brush.horizontalGradient(listOf(Brand, BrandHi))))
            if (!live) Box(Modifier.fillMaxWidth(frac).wrapContentWidth(Alignment.End).offset(x = 6.dp).size(if (focused || drag >= 0) 16.dp else 11.dp).clip(CircleShape).background(Color.White))
        }
        Row(Modifier.fillMaxWidth()) {
            Mono(if (live) "Live" else mmss(((if (drag >= 0) drag * pos.dur else pos.ms.toFloat()) / 1000).toLong()), 10.sp, Txt2, Modifier.weight(1f), spacing = 0.5.sp)
            if (!live) Mono(mmss(pos.dur / 1000), 10.sp, Txt2, spacing = 0.5.sp)
        }
    }
}

@Composable
fun LyricsPane(t: Track, pos: Pos, modifier: Modifier = Modifier) {
    val l = rememberLoad(t.id) { Lyrics.get(t) }
    val lines = l.value
    val state = rememberLazyListState()
    val timed = lines?.firstOrNull()?.let { it.ms >= 0 } == true
    val active = if (timed) lines!!.indexOfLast { it.ms <= pos.ms + 250 } else -1
    LaunchedEffect(active) { if (active >= 0) runCatching { state.animateScrollToItem((active - 2).coerceAtLeast(0)) } }
    Box(modifier) {
        when {
            lines == null && !l.failed -> Spinner(Modifier.align(Alignment.Center))
            lines.isNullOrEmpty() -> T("No lyrics on file for this song", 14.sp, FontWeight.SemiBold, Txt3, Modifier.align(Alignment.Center))
            else -> LazyColumn(Modifier.fillMaxSize().testTag("lyrics-list"), state, contentPadding = PaddingValues(vertical = 14.dp), userScrollEnabled = !timed) {
                itemsIndexed(lines) { i, line ->
                    val a by animateFloatAsState(if (!timed) 0.9f else if (i == active) 1f else if (i < active) 0.28f else 0.5f, tween(300), label = "la")
                    T(line.text, 19.sp, FontWeight.Bold, if (i == active) BrandHi else Color.White.copy(alpha = a), Modifier.fillMaxWidth().padding(vertical = 6.dp), lines = 3, spacing = (-0.3).sp)
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, icon: ImageVector, on: Boolean, tag: String, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.05f) { f ->
        Row(Modifier.height(36.dp).background(if (on) BrandHi else Color.White.copy(alpha = if (f) 0.18f else 0.07f)).then(if (on || f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(14.dp), tint = if (on) Ink else Txt); Spacer(Modifier.width(8.dp)); T(label, 12.5.sp, FontWeight.Bold, if (on) Ink else Txt)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
/** The full-screen player: cover, title, scrub bar and transport, with Up Next (or lyrics) on the right. */
@Composable
fun NowPlaying() {
    val t = Playback.current ?: run { LaunchedEffect(Unit) { Nav.nowOpen = false }; return }
    val pos = rememberPos()
    val song = t.kind == "song"
    val live = t.kind == "radio"
    var lyrics by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(180); runCatching { Focus.play.requestFocus() } }
    val panel = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().clipToBounds().background(Bg).pointerInput(Unit) { detectTapGestures { } }.testTag("now-playing-screen")
        // Up leaves the player for the top menu; every other edge stops here so focus can't fall onto the page underneath.
        .focusProperties { exit = { d -> if (!Nav.nowOpen) FocusRequester.Default else if (d == FocusDirection.Up && Nav.pickFor == null) Focus.navNow else FocusRequester.Cancel } }.focusGroup()) {
        Crossfade(t.cover, Modifier.fillMaxSize(), animationSpec = tween(600), label = "bg") { c -> Cover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.6f; scaleX = 1.5f; scaleY = 1.5f }, RoundedCornerShape(0.dp), 20) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.72f), Bg.copy(alpha = 0.5f), Bg.copy(alpha = 0.9f)))))
        Column(Modifier.fillMaxSize().padding(start = pad, end = pad, top = 96.dp, bottom = 30.dp)) {
            BackChip("Back to browsing")
            Row(Modifier.weight(1f).padding(top = 14.dp)) {
                Column(Modifier.width(372.dp)) {
                    Art(t, if (Store.skin == 0) 340.dp else 372.dp)
                    Mono("${t.artist}  /  ${t.title}", 9.sp, Color(0xFFF5B27A), Modifier.padding(top = 18.dp), spacing = 1.8.sp)
                }
                Spacer(Modifier.width(30.dp))
                Column(Modifier.weight(1f).padding(top = 10.dp)) {
                    Kicker(if (JoinMix.on) "Join the Mix  /  ${JoinMix.code}" else if (live) "Live radio" else if (Dj.active) "My DJ  /  ${Dj.from}" else "Now playing", color = if (JoinMix.on || Dj.active && !live) DjBlue else Brand)
                    T(t.title, if (t.title.length > 20) 34.sp else 50.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 10.dp).testTag("player-title"), lines = 2, spacing = (-1.8).sp)
                    T(t.artist, 24.sp, FontWeight.SemiBold, Color(0xFFF3E9DC), Modifier.padding(top = 10.dp).testTag("player-artist"))
                    T(if (Playback.buffering) "Loading…" else t.album, 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
                    Spacer(Modifier.weight(1f))
                    Scrubber(pos, live, Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        IconBtn(Lucide.Shuffle, "player-shuffle-button", 40.dp, if (Playback.shuffle) Brand else Txt) { Playback.toggleShuffle() }
                        IconBtn(Lucide.SkipBack, "player-prev-button", 40.dp) { Playback.prev() }
                        Box(contentAlignment = Alignment.Center) {
                            IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "player-play-button", 56.dp, filled = true, requester = Focus.play) { Playback.toggle() }
                            if (Playback.buffering) Spinner(size = 68.dp)
                        }
                        IconBtn(Lucide.SkipForward, "player-next-button", 40.dp) { Playback.next() }
                        IconBtn(if (Playback.repeat == 2) Lucide.Repeat1 else Lucide.Repeat, "player-repeat-button", 40.dp, if (Playback.repeat > 0) Brand else Txt) { Playback.cycleRepeat() }
                    }
                    Row(Modifier.padding(top = 22.dp, bottom = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(if (Store.liked(t)) "Favourited" else "Favourite", Lucide.Heart, Store.liked(t), "player-like-button") { Store.toggleLike(t) }
                        if (song) Chip("Lyrics", Lucide.Info, lyrics, "player-lyrics-button") { lyrics = !lyrics }
                        if (song) Chip("Playlist", Lucide.Plus, false, "player-add-button") { Nav.pickFor = Pick.song(t) }
                        if (JoinMix.on) { Chip("Add Song", Lucide.Plus, true, "mix-add-button") { JoinMix.screen = "add" }; Chip("Host", Lucide.Lock, false, "mix-host-button") { JoinMix.host() } }
                        Chip(listOf("CD", "Vinyl", "Cover")[Store.skin], Lucide.Disc3, false, "player-skin-button") { Store.cycleSkin() }
                    }
                }
                Spacer(Modifier.width(30.dp))
                Column(Modifier.width(362.dp).fillMaxHeight().padding(bottom = 40.dp).clip(panel).background(Color(0xB30D1226)).border(1.dp, Color.White.copy(alpha = 0.12f), panel).padding(18.dp)) {
                    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.ListMusic, null, Modifier.size(16.dp), tint = Txt); Spacer(Modifier.width(10.dp)); T(if (lyrics && song) "Lyrics" else if (JoinMix.on) "Join the Mix" else "Up Next", 24.sp, FontWeight.Bold, spacing = (-0.5).sp) }
                            Kicker(if (lyrics && song) t.title else if (JoinMix.on) "Add songs from any phone" else "${(Playback.queue.size - Playback.index - 1).coerceAtLeast(0)} songs to go", Modifier.padding(top = 10.dp))
                        }
                        if (Phone.url.isNotEmpty() && !JoinMix.on) Column(Modifier.testTag("player-phone-qr"), horizontalAlignment = Alignment.CenterHorizontally) {
                            QrCode(Phone.url, Modifier.size(80.dp))
                            Mono("Scan for phone remote", 6.5.sp, Txt2, Modifier.padding(top = 5.dp), spacing = 1.sp)
                        }
                    }
                    if (lyrics && song) LyricsPane(t, pos, Modifier.fillMaxSize())
                    else if (JoinMix.on) MixSide(Modifier.fillMaxSize())
                    else LazyColumn(Modifier.fillMaxSize().testTag("queue-list")) {
                        val from = Playback.index + 1
                        itemsIndexed(Playback.queue.drop(from), key = { i, x -> "$i${x.id}" }) { i, x ->
                            Press({ Playback.jump(from + i) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), "queue-row-$i", onLong = { Nav.pickFor = Pick.song(x) }, shape = RoundedCornerShape(9.dp), lift = 1.01f) { f ->
                                Row(Modifier.fillMaxWidth().height(50.dp).background(Color.White.copy(alpha = if (f) 0.16f else 0.05f)).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(9.dp))).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Mono("%02d".format(from + i + 1), 10.sp, Brand, Modifier.width(30.dp), spacing = 0.5.sp)
                                    Column { T(x.title, 14.5.sp, FontWeight.Bold); T(x.artist, 10.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        DjNextCard(pos, 96.dp)
    }
}

@Composable
fun PickRow(title: String, sub: String, icon: ImageVector, tag: String, requester: FocusRequester?, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth().padding(vertical = 4.dp), tag, shape = RoundedCornerShape(10.dp), lift = 1.01f, requester = requester) { f ->
        Row(Modifier.fillMaxWidth().height(52.dp).background(if (f) Color(0xFF123847) else Color.White.copy(alpha = 0.05f)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = Brand); Spacer(Modifier.width(14.dp))
            Column { T(title, 15.sp, FontWeight.Bold); T(sub, 11.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
        }
    }
}

/** Asks what to call a new playlist. TV: on-screen keys. Phone: the phone's own keyboard. */
@Composable
private fun NameEntry(onSave: (String) -> Unit, onCancel: () -> Unit) {
    val tv = LocalTv.current
    var name by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); runCatching { fr.requestFocus() } }
    val save = { onSave(name.trim().ifEmpty { "My Playlist ${Store.lists.size + 1}" }) }
    Kicker("New playlist")
    T("What do you want to call it?", 21.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp), spacing = (-0.4).sp)
    Row(Modifier.fillMaxWidth().height(46.dp).background(Color(0xFF0A0E1C), RoundedCornerShape(12.dp)).border(1.5.dp, Brand.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (tv) T(if (name.isEmpty()) "Type a name" else "$name|", 16.sp, FontWeight.Bold, if (name.isEmpty()) Txt3 else Txt, Modifier.testTag("playlist-name-input"))
            else {
                if (name.isEmpty()) T("Type a name", 16.sp, FontWeight.Medium, Txt3)
                BasicTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().focusRequester(fr).testTag("playlist-name-input"), singleLine = true,
                    textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.Bold, fontSize = 16.sp), cursorBrush = SolidColor(Brand),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { save() }))
            }
        }
    }
    if (tv) {
        val key: @Composable (String, Modifier, FocusRequester?, () -> Unit) -> Unit = { label, m, r, act ->
            Press(act, m.height(36.dp), "name-key-$label", shape = RoundedCornerShape(8.dp), lift = 1.08f, requester = r) { f ->
                Box(Modifier.fillMaxSize().background(if (f) BrandHi else Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) { T(label, 13.sp, FontWeight.Bold, if (f) Ink else Txt) }
            }
        }
        Spacer(Modifier.height(12.dp))
        "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".chunked(9).forEachIndexed { ri, row ->
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { ci, c -> key(c.toString(), Modifier.width(38.dp), if (ri == 0 && ci == 0) fr else null) { if (name.length < 40) name += if (name.isEmpty() || name.endsWith(" ")) c.toString() else c.lowercase() } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            key("Space", Modifier.width(126.dp), null) { if (name.isNotEmpty() && !name.endsWith(" ")) name += " " }
            key("Delete", Modifier.width(126.dp), null) { name = name.dropLast(1) }
            key("Clear", Modifier.width(126.dp), null) { name = "" }
        }
    }
    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Save", Lucide.Check, true, "playlist-name-save") { save() }
        PillButton("Cancel", Lucide.X, tag = "playlist-name-cancel") { onCancel() }
    }
}

/** Choose which playlist a song goes into, or name a new one. With no song it only names a new playlist and opens it. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlaylistPicker(p: Pick?, close: () -> Unit) {
    val t = p?.one
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(p == null) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(naming) { if (!naming) { delay(80); runCatching { fr.requestFocus() } } }
    BackHandler { if (naming && p != null) naming = false else close() }
    val add: (UserList) -> Unit = { pl -> if (p == null) close() else if (!busy) { busy = true; scope.launch {
        val l = runCatching { p.load() }.getOrDefault(emptyList())
        val n = Store.addAll(pl, l)
        Playback.message = when { l.isEmpty() -> "Couldn't load ${p.title}. Try again."; n == 0 -> "Already in ${pl.name}"; l.size == 1 -> "Added to ${pl.name}"; else -> "Added $n to ${pl.name}" }
        close()
    } } }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { close() } }.imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 470.dp).clip(shape).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.55f), shape)
            .pointerInput(Unit) { detectTapGestures { } }.padding(20.dp).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("playlist-picker")) {
            if (naming) NameEntry({ name -> val pl = Store.newList(name); if (p != null) add(pl) else { LastFocus.fr = null; close(); Nav.go(Route.UserListR(pl.id)) } }, { if (p != null) naming = false else close() })
            else {
                Kicker(if (busy) "Adding…" else "Add to playlist")
                T(p?.title ?: "", 22.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp), spacing = (-0.4).sp)
                LazyColumn {
                    item { PickRow("New playlist", "Give it a name and add ${p?.what ?: "songs"}", Lucide.Plus, "picker-new", fr) { naming = true } }
                    itemsIndexed(Store.lists.toList(), key = { _, x -> x.id }) { i, pl -> PickRow(pl.name, "${pl.tracks.size} songs" + (if (t != null && pl.tracks.any { it.id == t.id }) "  ·  already in here" else ""), Lucide.ListMusic, "picker-list-$i", null) { add(pl) } }
                }
            }
        }
    }
}

/** Copy a Spotify playlist into Playlists. Phone: paste the Share link here. TV: scan the code and paste it on the phone. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SpotifyImport(initial: String, close: () -> Unit) {
    val tv = LocalTv.current
    val scope = rememberCoroutineScope()
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var link by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    val run = {
        if (link.isBlank()) error = "Paste the playlist link first." else if (!busy) {
            busy = true; error = ""
            scope.launch {
                runCatching { Spotify.import(link) }
                    .onSuccess { Playback.message = "Imported ${it.tracks.size} songs into ${it.name}"; LastFocus.fr = null; close(); Nav.go(Route.UserListR(it.id)) }
                    .onFailure { error = it.message ?: "Import failed. Try again."; busy = false }
            }
        }
    }
    LaunchedEffect(Unit) { if (initial.isNotBlank()) run() else if (tv) { delay(120); runCatching { fr.requestFocus() } } }
    BackHandler { close() }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { close() } }.imePadding(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = if (tv) 620.dp else 440.dp).fillMaxWidth().clip(shape).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.55f), shape)
            .pointerInput(Unit) { detectTapGestures { } }.padding(20.dp).focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("spotify-import")) {
            Kicker("Import from Spotify")
            T("Bring a Spotify playlist across", 21.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp), spacing = (-0.4).sp)
            if (tv) Row(verticalAlignment = Alignment.CenterVertically) {
                QrCode(Phone.url, Modifier.size(170.dp))
                Spacer(Modifier.width(22.dp))
                Column {
                    T("1.  In Spotify, open the playlist, tap Share, then Copy link.\n2.  Scan this code with your phone camera.\n3.  Tap Playlists, paste the link and tap Import.\n\nThe playlist then shows up here under Playlists. It has to be set to public in Spotify.", 14.sp, FontWeight.Normal, Txt2, lines = 9)
                    Row(Modifier.padding(top = 14.dp)) { PillButton("Close", Lucide.X, true, "spotify-import-close", requester = fr) { close() } }
                }
            } else {
                T("In Spotify, open the playlist, tap Share, then Copy link. It has to be set to public.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(bottom = 12.dp), lines = 3)
                Row(Modifier.fillMaxWidth().height(46.dp).background(Color(0xFF0A0E1C), RoundedCornerShape(12.dp)).border(1.5.dp, Brand.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        if (link.isEmpty()) T("Paste the playlist link", 15.sp, FontWeight.Medium, Txt3)
                        BasicTextField(link, { link = it.trim(); error = "" }, Modifier.fillMaxWidth().testTag("spotify-link-input"), singleLine = true, enabled = !busy,
                            textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), cursorBrush = SolidColor(Brand),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { run() }))
                    }
                }
                if (busy) T("Importing… this can take up to half a minute.", 13.sp, FontWeight.SemiBold, BrandHi, Modifier.padding(top = 10.dp).testTag("spotify-import-status"), lines = 2)
                if (error.isNotEmpty()) T(error, 13.sp, FontWeight.SemiBold, Color(0xFFFF9B9B), Modifier.padding(top = 10.dp).testTag("spotify-import-error"), lines = 3)
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Import", Lucide.Download, true, "spotify-import-go") { run() }
                    PillButton("Paste", Lucide.Clipboard, tag = "spotify-import-paste") { if (!busy) clip.getText()?.text?.trim()?.takeIf { it.isNotEmpty() }?.let { link = it; error = "" } ?: run { error = "Nothing copied yet. Copy the link in Spotify first." } }
                    PillButton("Cancel", Lucide.X, tag = "spotify-import-cancel") { close() }
                }
            }
        }
    }
}
