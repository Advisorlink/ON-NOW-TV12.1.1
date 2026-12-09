package tv.onnowtv.tunes

import android.view.SurfaceView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay

class Pos(val ms: Long, val dur: Long)

/** Playback position, refreshed four times a second while something is on screen. */
@Composable
fun rememberPos(): Pos {
    var p by remember { mutableStateOf(Pos(0, 0)) }
    LaunchedEffect(Unit) { while (true) { val pl = Playback.player; p = Pos(pl.currentPosition.coerceAtLeast(0), pl.duration.takeIf { it > 0 } ?: 0); delay(250) } }
    return p
}

private fun sub(t: Track) = if (t.kind == "radio") "LIVE · ${t.artist}" else t.artist

@Composable
fun MiniPlayer() {
    val t = Playback.current ?: return
    val tv = LocalTv.current
    val pos = rememberPos()
    val frac = if (pos.dur > 0) (pos.ms.toFloat() / pos.dur).coerceIn(0f, 1f) else 0f
    val live = t.kind == "radio"
    if (tv) {
        // The classic bar: song on the left, transport and scrub in the middle, full-screen on the right.
        Box(Modifier.fillMaxWidth().height(86.dp).background(Color(0xFF05060B)).testTag("tunes-mini-player")) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
            Row(Modifier.align(Alignment.CenterStart).padding(start = 22.dp).width(330.dp), verticalAlignment = Alignment.CenterVertically) {
                Press({ Nav.nowOpen = true }, Modifier.weight(1f, fill = false), "tunes-mini-now-btn", shape = RoundedCornerShape(12.dp), lift = 1.02f) { f ->
                    Row(Modifier.background(if (f) Color.White.copy(alpha = 0.08f) else Color.Transparent).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(t.cover, Modifier.size(56.dp), RoundedCornerShape(10.dp), 160)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.widthIn(max = 200.dp)) {
                            T(t.title, 13.5.sp, FontWeight.Bold, modifier = Modifier.testTag("mini-player-title"))
                            T(if (Playback.buffering) "Loading…" else sub(t), 11.5.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (t.kind == "song") IconBtn(Lucide.Heart, "tunes-mini-like", 38.dp, if (Store.liked(t)) Brand else Txt2) { Store.toggleLike(t) }
            }
            Column(Modifier.align(Alignment.Center).width(370.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconBtn(Lucide.Shuffle, "tunes-mini-shuffle", 36.dp, if (Playback.shuffle) Brand else Txt2) { Playback.toggleShuffle() }
                    IconBtn(Lucide.SkipBack, "tunes-mini-prev", 38.dp) { Playback.prev() }
                    Box(contentAlignment = Alignment.Center) {
                        IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "tunes-mini-toggle", 48.dp, filled = true) { Playback.toggle() }
                        if (Playback.buffering) Spinner(size = 58.dp)
                    }
                    IconBtn(Lucide.SkipForward, "tunes-mini-next", 38.dp) { Playback.next() }
                    IconBtn(if (Playback.repeat == 2) Lucide.Repeat1 else Lucide.Repeat, "tunes-mini-repeat", 36.dp, if (Playback.repeat > 0) Brand else Txt2) { Playback.cycleRepeat() }
                }
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Mono(if (live) "LIVE" else mmss(pos.ms / 1000), 9.5.sp, if (live) Brand else Txt3, spacing = 0.5.sp)
                    Box(Modifier.padding(horizontal = 14.dp).weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))) { Box(Modifier.fillMaxWidth(if (live) 1f else frac).fillMaxHeight().clip(CircleShape).background(Brand)) }
                    Mono(if (live) "" else mmss(pos.dur / 1000), 9.5.sp, Txt3, spacing = 0.5.sp)
                }
            }
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)) { IconBtn(Lucide.Maximize2, "tunes-mini-expand", 40.dp) { Nav.nowOpen = true } }
        }
        return
    }
    Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF2A0945)).testTag("tunes-mini-player")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Press({ Nav.nowOpen = true }, Modifier.weight(1f), "tunes-mini-now-btn", shape = RoundedCornerShape(10.dp), lift = 1f, ring = false) { _ ->
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(t.cover, Modifier.size(44.dp), RoundedCornerShape(8.dp), 140)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T(t.title, 14.sp, FontWeight.Bold, modifier = Modifier.testTag("mini-player-title"))
                        T(if (Playback.buffering) "Loading…" else sub(t), 12.sp, FontWeight.Medium, Txt2)
                    }
                }
            }
            IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "tunes-mini-toggle", 42.dp, filled = true) { Playback.toggle() }
            IconBtn(Lucide.SkipForward, "tunes-mini-next", 42.dp) { Playback.next() }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Hair)) { Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Brand)) }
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
        Box(Modifier.fillMaxWidth().height(26.dp).testTag("player-scrubber").onSizeChanged { w = it.width.coerceAtLeast(1) }
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (live || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) { Key.DirectionRight -> { Playback.player.seekTo((Playback.player.currentPosition + 10_000).coerceAtMost(pos.dur)); true }; Key.DirectionLeft -> { Playback.player.seekTo((Playback.player.currentPosition - 10_000).coerceAtLeast(0)); true }; else -> false }
            }
            .focusable()
            .pointerInput(live, pos.dur) {
                if (!live && pos.dur > 0) detectTapGestures { o -> Playback.player.seekTo((o.x / w * pos.dur).toLong()) }
            }
            .pointerInput(live, pos.dur) {
                if (!live && pos.dur > 0) detectHorizontalDragGestures(onDragStart = { o -> drag = (o.x / w).coerceIn(0f, 1f) }, onDragEnd = { Playback.player.seekTo((drag * pos.dur).toLong()); drag = -1f }, onDragCancel = { drag = -1f }) { c, _ -> drag = (c.position.x / w).coerceIn(0f, 1f) }
            }, contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth().height(thick.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
            Box(Modifier.fillMaxWidth(frac).height(thick.dp).clip(CircleShape).background(if (focused || live) Brand else Color.White))
            if (!live) Box(Modifier.fillMaxWidth(frac).wrapContentWidth(Alignment.End).offset(x = 6.dp).size(if (focused || drag >= 0) 16.dp else 10.dp).clip(CircleShape).background(if (focused) Brand else Color.White))
        }
        Row(Modifier.fillMaxWidth()) {
            T(if (live) "LIVE" else mmss(((if (drag >= 0) drag * pos.dur else pos.ms.toFloat()) / 1000).toLong()), 12.sp, FontWeight.SemiBold, if (live) Brand else Txt2, Modifier.weight(1f))
            if (!live) T(mmss(pos.dur / 1000), 12.sp, FontWeight.SemiBold, Txt2)
        }
    }
}

@Composable
private fun Transport(big: Boolean, fr: FocusRequester?) {
    val t = Playback.current
    val one = t?.kind == "radio"
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 14.dp else 8.dp)) {
        if (!one) IconBtn(Lucide.Shuffle, "player-shuffle-button", 46.dp, if (Playback.shuffle) Brand else Txt2) { Playback.toggleShuffle() }
        IconBtn(Lucide.SkipBack, "player-prev-button", 54.dp) { Playback.prev() }
        Box(contentAlignment = Alignment.Center) {
            IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "player-play-button", if (big) 76.dp else 68.dp, filled = true, requester = fr) { Playback.toggle() }
            if (Playback.buffering) Spinner(size = if (big) 92.dp else 82.dp)
        }
        IconBtn(Lucide.SkipForward, "player-next-button", 54.dp) { Playback.next() }
        if (!one) IconBtn(if (Playback.repeat == 2) Lucide.Repeat1 else Lucide.Repeat, "player-repeat-button", 46.dp, if (Playback.repeat > 0) Brand else Txt2) { Playback.cycleRepeat() }
    }
}

@Composable
private fun TabChip(label: String, icon: ImageVector, on: Boolean, tag: String, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.05f) { f ->
        Row(Modifier.height(38.dp).background(if (on) Color.White else if (f) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f)).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(15.dp), tint = if (on) Bg else Txt); Spacer(Modifier.width(7.dp)); T(label, 13.sp, FontWeight.Bold, if (on) Bg else Txt)
        }
    }
}

@Composable
fun LyricsPane(t: Track, pos: Pos, modifier: Modifier = Modifier, big: Boolean = false) {
    val l = rememberLoad(t.id) { Lyrics.get(t) }
    val lines = l.value
    val state = rememberLazyListState()
    val timed = lines?.firstOrNull()?.let { it.ms >= 0 } == true
    val active = if (timed) lines!!.indexOfLast { it.ms <= pos.ms + 250 } else -1
    LaunchedEffect(active) { if (active >= 0) runCatching { state.animateScrollToItem((active - 2).coerceAtLeast(0)) } }
    Box(modifier) {
        when {
            lines == null && !l.failed -> Spinner(Modifier.align(Alignment.Center))
            lines.isNullOrEmpty() -> T("No lyrics on file for this song", 15.sp, FontWeight.SemiBold, Txt3, Modifier.align(Alignment.Center))
            else -> LazyColumn(Modifier.fillMaxSize().testTag("lyrics-list"), state, contentPadding = PaddingValues(vertical = 24.dp), userScrollEnabled = !timed || !LocalTv.current) {
                itemsIndexed(lines) { i, line ->
                    val on = i == active
                    val a by animateFloatAsState(if (!timed) 0.9f else if (on) 1f else if (i < active) 0.28f else 0.45f, tween(300), label = "la")
                    val s by animateFloatAsState(if (on) 1.04f else 1f, spring(dampingRatio = 0.7f), label = "ls")
                    T(line.text, if (big) 34.sp else 22.sp, FontWeight.ExtraBold, if (on) Txt else Color.White.copy(alpha = a), Modifier.fillMaxWidth().padding(vertical = if (big) 10.dp else 7.dp).graphicsLayer { scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }, lines = 3, spacing = (-0.4).sp)
                }
            }
        }
    }
}

@Composable
private fun QueuePane(modifier: Modifier = Modifier) {
    val state = rememberLazyListState()
    LaunchedEffect(Unit) { runCatching { state.scrollToItem((Playback.index - 1).coerceAtLeast(0)) } }
    LazyColumn(modifier.testTag("queue-list"), state, contentPadding = PaddingValues(vertical = 8.dp)) {
        itemsIndexed(Playback.queue, key = { i, t -> "$i${t.id}" }) { i, t ->
            val now = i == Playback.index
            Press({ Playback.jump(i) }, Modifier.fillMaxWidth().padding(vertical = 2.dp), "queue-row-$i", shape = RoundedCornerShape(10.dp), lift = 1.01f) { f ->
                Row(Modifier.fillMaxWidth().background(if (f) Color.White.copy(alpha = 0.12f) else if (now) Color.White.copy(alpha = 0.06f) else Color.Transparent).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(t.cover, Modifier.size(42.dp), RoundedCornerShape(6.dp), 120); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { T(t.title, 14.sp, FontWeight.SemiBold, if (now) Brand else Txt); T(t.artist, 12.sp, FontWeight.Normal, Txt2) }
                    if (now) EqBars(Playback.playing)
                }
            }
        }
    }
}

@Composable
fun NowPlaying() {
    val t = Playback.current ?: run { LaunchedEffect(Unit) { Nav.nowOpen = false }; return }
    val tv = LocalTv.current
    val wide = tv || LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val pos = rememberPos()
    val song = t.kind == "song"
    var pane by remember { mutableStateOf(if (wide) "queue" else "art") }
    LaunchedEffect(t.kind) { if (!song && pane == "lyrics") pane = "art" }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(200); runCatching { fr.requestFocus() } }

    Box(Modifier.fillMaxSize().background(Bg).clickable(MutableInteractionSource(), null) {}.testTag("now-playing-screen")) {
        Crossfade(t.cover, animationSpec = tween(700), label = "bg") { c -> Cover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f; scaleX = 1.4f; scaleY = 1.4f }, RoundedCornerShape(0.dp), 24) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.55f), Bg.copy(alpha = 0.92f)))))

        val info: @Composable (Modifier) -> Unit = { m ->
            Column(m) {
                AnimatedContent(t.id, transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) }, label = "meta") { _ ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(t.title, if (tv) 30.sp else 23.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("player-title"), lines = 2, spacing = (-0.6).sp)
                            T(sub(t), 15.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 4.dp).testTag("player-artist"))
                        }
                        if (song) IconBtn(Lucide.Heart, "player-like-button", 46.dp, if (Store.liked(t)) Brand else Txt2) { Store.toggleLike(t) }
                        IconBtn(Lucide.Ellipsis, "player-more-button", 46.dp, Txt2) { Nav.menuFor = t }
                    }
                }
                Spacer(Modifier.height(if (tv) 18.dp else 22.dp))
                Scrubber(pos, t.kind == "radio", Modifier.fillMaxWidth())
                Spacer(Modifier.height(if (tv) 10.dp else 16.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Transport(!tv, fr) }
            }
        }
        val chips: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!wide) TabChip("Cover", Lucide.Disc3, pane == "art", "player-tab-art") { pane = "art" }
                if (song) TabChip("Lyrics", Lucide.Quote, pane == "lyrics", "player-tab-lyrics") { pane = "lyrics" }
                TabChip(if (wide) "Queue" else "Up next", Lucide.ListMusic, pane == "queue", "player-tab-queue") { pane = "queue" }
                if (song) TabChip("Sing it", Lucide.MicVocal, false, "player-sing-button") { Nav.nowOpen = false; Playback.play(listOf(t.copy(kind = "karaoke"))); Nav.stageOpen = true }
            }
        }
        val art: @Composable (Modifier) -> Unit = { m ->
            val s by animateFloatAsState(if (Playback.playing) 1f else 0.9f, spring(dampingRatio = 0.6f, stiffness = 180f), label = "art")
            Box(m, contentAlignment = Alignment.Center) {
                AnimatedContent(t.cover, transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(250)) }, label = "cover") { c ->
                    Cover(c, Modifier.aspectRatio(1f, matchHeightConstraintsFirst = wide).graphicsLayer { scaleX = s; scaleY = s }, RoundedCornerShape(20.dp), 800)
                }
            }
        }

        if (wide) Box(Modifier.fillMaxSize()) {
            // Classic layout: artwork | big title | up-next panel, with the scrub bar and transport docked along the bottom.
            Row(Modifier.fillMaxSize().padding(start = 58.dp, end = 58.dp, top = if (tv) 64.dp else 48.dp, bottom = if (tv) 170.dp else 150.dp), verticalAlignment = Alignment.CenterVertically) {
                art(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(36.dp))
                Column(Modifier.weight(1.2f)) {
                    AnimatedContent(t.id, transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) }, label = "meta") { _ ->
                        Column {
                            T(t.title, if (t.title.length > 22) 38.sp else 52.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("player-title"), lines = 3, spacing = (-2).sp)
                            T(sub(t), 19.sp, FontWeight.Medium, Brand, Modifier.padding(top = 12.dp).testTag("player-artist"))
                            if (t.album.isNotEmpty()) T(t.album, 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    chips()
                }
                Spacer(Modifier.width(36.dp))
                Column(Modifier.width(310.dp).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha = 0.05f)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 16.dp)) {
                    Mono(if (pane == "queue" || !song) "Up next" else "Lyrics", 9.5.sp, Brand, spacing = 3.sp)
                    if (pane == "queue" || !song) QueuePane(Modifier.weight(1f).fillMaxWidth()) else LyricsPane(t, pos, Modifier.weight(1f).fillMaxWidth())
                }
            }
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(horizontal = 30.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Lucide.ChevronDown, "player-close-button", 42.dp) { Nav.nowOpen = false }
                Spacer(Modifier.weight(1f))
                if (song) IconBtn(Lucide.Heart, "player-like-button", 42.dp, if (Store.liked(t)) Brand else Txt2) { Store.toggleLike(t) }
                IconBtn(Lucide.Ellipsis, "player-more-button", 42.dp, Txt2) { Nav.menuFor = t }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 58.dp).padding(bottom = if (tv) 26.dp else 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Scrubber(pos, t.kind == "radio", Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Transport(false, fr)
            }
        } else Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Lucide.ChevronDown, "player-close-button", 44.dp) { Nav.nowOpen = false }
                T(if (t.album.isNotEmpty()) t.album else "Now playing", 12.5.sp, FontWeight.Bold, Txt2, Modifier.weight(1f), align = TextAlign.Center)
                Spacer(Modifier.width(44.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp)) {
                when (pane) { "lyrics" -> LyricsPane(t, pos, Modifier.fillMaxSize()); "queue" -> QueuePane(Modifier.fillMaxSize()); else -> art(Modifier.fillMaxSize()) }
            }
            info(Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { chips() }
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ───────────────────────── Song menu ─────────────────────────

@Composable
fun TrackMenu(t: Track) {
    val tv = LocalTv.current
    var picking by remember { mutableStateOf(false) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(picking) { delay(80); runCatching { fr.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f)).clickable(MutableInteractionSource(), null) { Nav.menuFor = null }.testTag("track-menu"), contentAlignment = if (tv) Alignment.Center else Alignment.BottomCenter) {
        Column(Modifier.then(if (tv) Modifier.width(420.dp) else Modifier.fillMaxWidth()).clip(if (tv) RoundedCornerShape(22.dp) else RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Color(0xFF1D0638)).clickable(MutableInteractionSource(), null) {}.padding(14.dp)) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.cover, Modifier.size(52.dp), RoundedCornerShape(8.dp), 140); Spacer(Modifier.width(12.dp))
                Column { T(t.title, 15.5.sp, FontWeight.Bold); T(t.artist, 13.sp, FontWeight.Medium, Txt2) }
            }
            Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(Hair))
            if (picking) {
                MenuRow("New playlist", Lucide.Plus, "menu-new-playlist", fr) { Store.addTo(Store.newList("My playlist ${Store.lists.size + 1}"), t); Playback.message = "Added to a new playlist"; Nav.menuFor = null }
                Store.lists.forEachIndexed { i, l -> MenuRow(l.name, Lucide.ListMusic, "menu-playlist-$i") { Store.addTo(l, t); Playback.message = "Added to ${l.name}"; Nav.menuFor = null } }
            } else {
                val song = t.kind == "song"
                var first: FocusRequester? = fr
                if (song) { MenuRow("Play next", Lucide.ListEnd, "menu-play-next", first) { Playback.playNext(t); Nav.menuFor = null }; first = null }
                MenuRow(if (Store.liked(t)) "Remove from Liked Songs" else "Add to Liked Songs", Lucide.Heart, "menu-like", first) { Store.toggleLike(t); Nav.menuFor = null }
                if (song) {
                    MenuRow("Add to playlist", Lucide.ListPlus, "menu-add-to-playlist") { picking = true }
                    MenuRow("Sing it (karaoke)", Lucide.MicVocal, "menu-sing") { Nav.menuFor = null; Nav.nowOpen = false; Playback.play(listOf(t.copy(kind = "karaoke"))); Nav.stageOpen = true }
                    if (t.artistId.isNotEmpty()) MenuRow("Go to artist", Lucide.User, "menu-go-artist") { Nav.go(Route.ArtistR(t.artistId)) }
                    if (t.albumId.isNotEmpty()) MenuRow("Go to album", Lucide.Disc3, "menu-go-album") { Nav.go(Route.AlbumR(t.albumId)) }
                }
            }
            MenuRow("Close", Lucide.X, "menu-close") { Nav.menuFor = null }
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, tag: String, fr: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth(), tag, shape = RoundedCornerShape(10.dp), lift = 1.02f, ring = false, requester = fr) { f ->
        Row(Modifier.fillMaxWidth().height(48.dp).background(if (f) Color.White.copy(alpha = 0.14f) else Color.Transparent).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(19.dp), tint = if (f) Brand else Txt2); Spacer(Modifier.width(14.dp)); T(label, 15.sp, FontWeight.SemiBold)
        }
    }
}

// ───────────────────────── Karaoke stage ─────────────────────────

@Composable
fun KaraokeStage() {
    val t = Playback.current
    val pos = rememberPos()
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(200); runCatching { fr.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black).clickable(MutableInteractionSource(), null) {}.testTag("karaoke-stage")) {
        if (t == null) { T("Waiting for the next singer…", 22.sp, FontWeight.Bold, Txt2, Modifier.align(Alignment.Center)) }
        else if (t.kind == "karaoke") {
            AndroidView({ c -> SurfaceView(c).also { Playback.player.setVideoSurfaceView(it) } }, Modifier.fillMaxSize(), onRelease = { Playback.player.clearVideoSurfaceView(it) })
            if (!Playback.hasVideo) Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) { Spinner(size = 46.dp); Spacer(Modifier.height(18.dp)); T("Finding the karaoke version…", 16.sp, FontWeight.SemiBold, Txt2) }
            }
        } else {
            Cover(t.cover, Modifier.fillMaxSize().graphicsLayer { alpha = 0.4f; scaleX = 1.4f; scaleY = 1.4f }, RoundedCornerShape(0.dp), 24)
            Box(Modifier.fillMaxSize().background(Bg.copy(alpha = 0.7f)))
            LyricsPane(t, pos, Modifier.fillMaxSize().padding(horizontal = if (LocalTv.current) 120.dp else 24.dp, vertical = 90.dp), big = true)
        }
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))).padding(horizontal = pad, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, "stage-close-button", 46.dp) { Nav.back() }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                T(t?.title ?: "Karaoke", 18.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("stage-title"))
                T(listOfNotNull(t?.artist, Party.singer?.let { "Singing: $it" }).joinToString("  ·  "), 13.sp, FontWeight.Medium, Txt2)
            }
            IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "stage-play-button", 50.dp, filled = true, requester = fr) { Playback.toggle() }
            if (Party.code != null) { Spacer(Modifier.width(8.dp)); PillButton("Next singer", Lucide.SkipForward, tag = "stage-next-button") { Party.advance() } }
        }
    }
}
