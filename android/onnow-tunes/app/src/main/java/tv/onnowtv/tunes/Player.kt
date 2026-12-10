package tv.onnowtv.tunes

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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

/** Every song, station or episode picked anywhere starts playing and opens the full-screen player. */
fun playNow(list: List<Track>, i: Int = 0) { if (list.isEmpty()) return; Playback.play(list, i); Nav.nowOpen = true }

class Pos(val ms: Long, val dur: Long)

@Composable
fun rememberPos(): Pos {
    var p by remember { mutableStateOf(Pos(0, 0)) }
    LaunchedEffect(Unit) { while (true) { val pl = Playback.player; p = Pos(pl.currentPosition.coerceAtLeast(0), pl.duration.takeIf { it > 0 } ?: 0); delay(250) } }
    return p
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
                when (e.key) { Key.DirectionRight -> { Playback.player.seekTo((Playback.player.currentPosition + 10_000).coerceAtMost(pos.dur)); true }; Key.DirectionLeft -> { Playback.player.seekTo((Playback.player.currentPosition - 10_000).coerceAtLeast(0)); true }; else -> false }
            }
            .focusable()
            .pointerInput(live, pos.dur) { if (!live && pos.dur > 0) detectTapGestures { o -> Playback.player.seekTo((o.x / w * pos.dur).toLong()) } }
            .pointerInput(live, pos.dur) {
                if (!live && pos.dur > 0) detectHorizontalDragGestures(onDragStart = { o -> drag = (o.x / w).coerceIn(0f, 1f) }, onDragEnd = { Playback.player.seekTo((drag * pos.dur).toLong()); drag = -1f }, onDragCancel = { drag = -1f }) { c, _ -> drag = (c.position.x / w).coerceIn(0f, 1f) }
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
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(picking) { if (!picking) { delay(180); runCatching { Focus.play.requestFocus() } } }
    val panel = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().clipToBounds().background(Bg).pointerInput(Unit) { detectTapGestures { } }.testTag("now-playing-screen")
        // Up leaves the player for the top menu; every other edge stops here so focus can't fall onto the page underneath.
        .focusProperties { exit = { d -> if (!Nav.nowOpen) FocusRequester.Default else if (d == FocusDirection.Up && !picking) Focus.navNow else FocusRequester.Cancel } }.focusGroup()) {
        Crossfade(t.cover, Modifier.fillMaxSize(), animationSpec = tween(600), label = "bg") { c -> Cover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.6f; scaleX = 1.5f; scaleY = 1.5f }, RoundedCornerShape(0.dp), 20) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.72f), Bg.copy(alpha = 0.5f), Bg.copy(alpha = 0.9f)))))
        Column(Modifier.fillMaxSize().padding(start = pad, end = pad, top = 96.dp, bottom = 30.dp)) {
            BackChip("Back to browsing")
            Row(Modifier.weight(1f).padding(top = 14.dp)) {
                Column(Modifier.width(372.dp)) {
                    AnimatedContent(t.cover, transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) }, label = "cover") { c -> Cover(c, Modifier.size(372.dp).border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp), 800) }
                    Mono("${t.artist}  /  ${t.title}", 9.sp, Color(0xFFF5B27A), Modifier.padding(top = 18.dp), spacing = 1.8.sp)
                }
                Spacer(Modifier.width(30.dp))
                Column(Modifier.weight(1f).padding(top = 10.dp)) {
                    Kicker(if (live) "Live radio" else "Now playing")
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
                        if (song) Chip("Playlist", Lucide.Plus, false, "player-add-button") { picking = true }
                    }
                }
                Spacer(Modifier.width(30.dp))
                Column(Modifier.width(362.dp).fillMaxHeight().padding(bottom = 40.dp).clip(panel).background(Color(0xB30D1226)).border(1.dp, Color.White.copy(alpha = 0.12f), panel).padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.ListMusic, null, Modifier.size(16.dp), tint = Txt); Spacer(Modifier.width(10.dp)); T(if (lyrics && song) "Lyrics" else "Up Next", 24.sp, FontWeight.Bold, spacing = (-0.5).sp) }
                    Kicker(if (lyrics && song) t.title else "${(Playback.queue.size - Playback.index - 1).coerceAtLeast(0)} songs to go", Modifier.padding(top = 10.dp, bottom = 10.dp))
                    if (lyrics && song) LyricsPane(t, pos, Modifier.fillMaxSize())
                    else LazyColumn(Modifier.fillMaxSize().testTag("queue-list")) {
                        val from = Playback.index + 1
                        itemsIndexed(Playback.queue.drop(from), key = { i, x -> "$i${x.id}" }) { i, x ->
                            Press({ Playback.jump(from + i) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), "queue-row-$i", shape = RoundedCornerShape(9.dp), lift = 1.01f) { f ->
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
        if (picking) PlaylistPicker(t) { picking = false }
    }
}

@Composable
private fun PickRow(title: String, sub: String, icon: ImageVector, tag: String, requester: FocusRequester?, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth().padding(vertical = 4.dp), tag, shape = RoundedCornerShape(10.dp), lift = 1.01f, requester = requester) { f ->
        Row(Modifier.fillMaxWidth().height(52.dp).background(if (f) Color(0xFF123847) else Color.White.copy(alpha = 0.05f)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = Brand); Spacer(Modifier.width(14.dp))
            Column { T(title, 15.sp, FontWeight.Bold); T(sub, 11.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
        }
    }
}

/** Choose which playlist the playing song goes into, or start a new one. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlaylistPicker(t: Track, close: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { fr.requestFocus() } }
    BackHandler { close() }
    val add: (UserList) -> Unit = { pl -> val had = pl.tracks.any { it.id == t.id }; Store.addTo(pl, t); Playback.message = if (had) "Already in ${pl.name}" else "Added to ${pl.name}"; close() }
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize().background(Color(0xCC000000)).pointerInput(Unit) { detectTapGestures { close() } }, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 460.dp).clip(shape).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.55f), shape).padding(20.dp)
            .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("playlist-picker")) {
            Kicker("Add to playlist")
            T(t.title, 22.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp), spacing = (-0.4).sp)
            LazyColumn {
                item { PickRow("New playlist", "Starts My Playlist ${Store.lists.size + 1} with this song", Lucide.Plus, "picker-new", fr) { add(Store.newList("My Playlist ${Store.lists.size + 1}")) } }
                itemsIndexed(Store.lists.toList(), key = { _, x -> x.id }) { i, pl -> PickRow(pl.name, "${pl.tracks.size} songs" + (if (pl.tracks.any { it.id == t.id }) "  ·  already in here" else ""), Lucide.ListMusic, "picker-list-$i", null) { add(pl) } }
            }
        }
    }
}
