package tv.onnowtv.tunes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

val DjPink = Color(0xFFFF4FD8)
val DjBlue = Color(0xFF39D5FF)
val DjBrush = Brush.horizontalGradient(listOf(DjPink, Color(0xFF48BBFA), DjBlue))

/** My DJ: learns from a playlist or the liked songs, then plays those mixed with new songs by the same and related artists, and keeps going. */
object Dj {
    var active by mutableStateOf(false)
    var from by mutableStateOf("")
    private var seed: List<Track> = emptyList()
    private var growing = false
    private fun key(t: Track) = Match.core(t.title) + "|" + Match.norm(t.artist)

    /** One of the listener's songs, then one new song, and so on. `skip` = songs already lined up. */
    suspend fun build(seed: List<Track>, skip: Set<String> = emptySet(), size: Int = 60): List<Track> = coroutineScope {
        val songs = seed.filter { it.kind == "song" }
        val own = songs.filter { key(it) !in skip }.ifEmpty { songs }.shuffled()
        val artists = songs.filter { it.artistId.isNotEmpty() }.groupingBy { it.artistId }.eachCount().entries.sortedByDescending { it.value }.take(10).shuffled().take(6).map { it.key }
        val have = (songs.map { key(it) } + skip).toHashSet()
        val fresh = artists.map { id -> async { runCatching { Deezer.radioFor(id) }.getOrDefault(emptyList()) } }.awaitAll().flatMap { it.shuffled().take(10) }.filter { have.add(key(it)) }.shuffled()
        val out = ArrayList<Track>(); val a = ArrayDeque(own); val b = ArrayDeque(fresh)
        while (out.size < size && (a.isNotEmpty() || b.isNotEmpty())) { a.removeFirstOrNull()?.let { out += it }; b.removeFirstOrNull()?.let { out += it } }
        out
    }

    fun start(name: String, learned: List<Track>, set: List<Track>) { seed = learned; from = name; Playback.play(set, 0, dj = true); Nav.nowOpen = true }

    /** Called on every song change: tops the set up before it runs out. */
    fun advanced() {
        if (!active || growing || Playback.queue.size - Playback.index > 6) return
        growing = true
        MainScope().launch {
            val more = runCatching { build(seed, Playback.queue.map { key(it) }.toSet(), 30) }.getOrDefault(emptyList())
            if (active && more.isNotEmpty()) Playback.add(more)
            growing = false
        }
    }
}

private class DjSource(val title: String, val sub: String, val icon: ImageVector, val covers: List<String>, val load: suspend () -> List<Track>)

private fun djSources(): List<DjSource> = buildList {
    fun songs(l: List<Track>) = l.filter { it.kind == "song" }
    fun covers(l: List<Track>) = l.map { it.cover }.filter { it.isNotEmpty() }.distinct().take(2)
    val likes = songs(Store.likes)
    if (likes.isNotEmpty()) add(DjSource("Liked Songs", "${likes.size} songs you favourited", Lucide.Heart, covers(likes)) { likes })
    val lists = Store.lists.map { it to songs(it.tracks) }.filter { it.second.isNotEmpty() }
    if (lists.size > 1) lists.flatMap { it.second }.distinctBy { it.id }.let { all -> add(DjSource("All My Playlists", "${all.size} songs from ${lists.size} playlists", Lucide.Library, covers(all.shuffled())) { all }) }
    lists.forEach { (l, s) -> add(DjSource(l.name, "Playlist · ${s.size} songs", Lucide.ListMusic, covers(s)) { s }) }
    val recents = songs(Store.recents)
    if (recents.isNotEmpty()) add(DjSource("Recently Played", "${recents.size} songs you played lately", Lucide.Clock, covers(recents)) { recents })
    add(DjSource("Today's Top Hits", "Nothing saved yet? Start from the chart", Lucide.Flame, emptyList()) { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second })
}

/** Seconds since the screen opened, read only while drawing so nothing is laid out again each frame. */
@Composable
private fun rememberClock(): State<Float> {
    val s = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) { val t0 = withFrameNanos { it }; while (true) s.floatValue = (withFrameNanos { it } - t0) / 1e9f }
    return s
}

@Composable
private fun DjBackdrop(clock: State<Float>) {
    Canvas(Modifier.fillMaxSize()) {
        val t = clock.value; val w = size.width; val h = size.height
        drawCircle(Brush.radialGradient(listOf(DjPink.copy(alpha = 0.34f), Color.Transparent), Offset(w * (0.22f + 0.07f * sin(t * 0.6f)), h * (0.30f + 0.06f * sin(t * 0.45f))), w * 0.5f), w * 0.5f, Offset(w * (0.22f + 0.07f * sin(t * 0.6f)), h * (0.30f + 0.06f * sin(t * 0.45f))))
        drawCircle(Brush.radialGradient(listOf(DjBlue.copy(alpha = 0.30f), Color.Transparent), Offset(w * (0.80f + 0.06f * sin(t * 0.5f + 2f)), h * (0.72f + 0.07f * sin(t * 0.7f))), w * 0.5f), w * 0.5f, Offset(w * (0.80f + 0.06f * sin(t * 0.5f + 2f)), h * (0.72f + 0.07f * sin(t * 0.7f))))
        // Club lights sweeping down from the top.
        for (i in 0..5) {
            val x0 = w * (0.12f + i * 0.152f); val x1 = x0 + sin(t * (0.5f + i * 0.07f) + i * 1.3f) * w * 0.28f
            drawLine(Brush.verticalGradient(listOf((if (i % 2 == 0) DjPink else DjBlue).copy(alpha = 0.16f), Color.Transparent)), Offset(x0, 0f), Offset(x1, h), w * 0.035f, StrokeCap.Round)
        }
    }
}

@Composable
private fun Deck(cover: String, d: Dp, clock: State<Float>, speed: Float, tint: Color) {
    Box(Modifier.size(d * 1.16f).drawBehind {
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.55f), Color.Transparent)), size.minDimension / 2 * (1f + 0.05f * sin(clock.value * 6f)))
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.graphicsLayer { rotationZ = (clock.value * speed) % 360f }) { Disc(cover, d, 0f, true) }
    }
}

@Composable
private fun Bars(clock: State<Float>, modifier: Modifier) {
    Canvas(modifier) {
        val n = 16; val gap = size.width * 0.02f; val bw = (size.width - gap * (n - 1)) / n; val t = clock.value
        for (i in 0 until n) {
            val v = 0.18f + 0.82f * abs(sin(t * (2.6f + (i * 7 % 5) * 0.55f) + i * 0.9f)) * (0.55f + 0.45f * abs(sin(t * 1.1f + i * 0.4f)))
            drawRoundRect(Brush.verticalGradient(listOf(DjPink, Color(0xFF48BBFA), DjBlue), size.height * (1f - v), size.height), Offset(i * (bw + gap), size.height * (1f - v)), Size(bw, size.height * v), CornerRadius(bw / 2))
        }
    }
}

@Composable
private fun DjLearning(tv: Boolean, src: DjSource, clock: State<Float>) {
    val steps = listOf("ON NOW DJ is learning your tracks", "Reading your favourite artists", "Finding new songs that fit", "Building your set")
    var step by remember { mutableIntStateOf(0) }
    val prog = remember { Animatable(0f) }
    LaunchedEffect(Unit) { launch { prog.animateTo(0.96f, tween(5200, easing = LinearEasing)) }; while (step < steps.lastIndex) { delay(1300); step++ } }
    val d = if (tv) 190.dp else 118.dp
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).testTag("dj-learning"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Mono("My DJ  /  ${src.title}", if (tv) 11.sp else 10.sp, DjBlue, spacing = 3.sp)
        Row(Modifier.padding(top = if (tv) 22.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Deck(src.covers.getOrNull(0) ?: "", d, clock, 150f, DjPink)
            if (tv) Bars(clock, Modifier.padding(horizontal = 26.dp).size(230.dp, 150.dp)) else Spacer(Modifier.width(10.dp))
            Deck(src.covers.getOrNull(1) ?: src.covers.getOrNull(0) ?: "", d, clock, -130f, DjBlue)
        }
        if (!tv) Bars(clock, Modifier.padding(top = 22.dp).size(250.dp, 90.dp))
        // Crossfader sliding between the two decks.
        Box(Modifier.padding(top = if (tv) 20.dp else 22.dp).size(240.dp, 18.dp).drawBehind {
            drawRoundRect(Color.White.copy(alpha = 0.14f), Offset(0f, size.height * 0.38f), Size(size.width, size.height * 0.24f), CornerRadius(8f))
            val x = size.width * (0.5f + 0.42f * sin(clock.value * 1.4f))
            drawRoundRect(Color.White, Offset(x - size.height * 0.45f, 0f), Size(size.height * 0.9f, size.height), CornerRadius(6f))
        })
        AnimatedContent(step, Modifier.padding(top = if (tv) 26.dp else 30.dp), transitionSpec = { (fadeIn(tween(300)) + slideInVertically { it / 2 }) togetherWith fadeOut(tween(200)) }, label = "djstep") { i ->
            androidx.compose.material3.Text(steps[i] + "…", fontFamily = Pjs, fontWeight = FontWeight.ExtraBold, fontSize = if (tv) 34.sp else 23.sp, letterSpacing = (-0.8).sp, textAlign = TextAlign.Center, lineHeight = if (tv) 40.sp else 28.sp,
                style = TextStyle(brush = Brush.horizontalGradient(listOf(Color.White, Color(0xFFDFF6FF), DjBlue))), modifier = Modifier.testTag("dj-learning-text"))
        }
        Box(Modifier.padding(top = 20.dp).size(if (tv) 360.dp else 250.dp, 5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).drawBehind { drawRect(DjBrush, size = Size(size.width * prog.value, size.height)) })
        T("Your songs, plus new ones picked to match.", 13.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 14.dp))
    }
}

@Composable
private fun SourceRow(s: DjSource, tag: String, requester: FocusRequester?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Press(onClick, Modifier.fillMaxWidth().padding(vertical = 5.dp), tag, shape = shape, lift = 1.02f, requester = requester) { f ->
        Row(Modifier.fillMaxWidth().height(62.dp).background(if (f) Color(0xFF2A1F52) else Color.White.copy(alpha = 0.06f)).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), shape)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(Brush.linearGradient(listOf(DjPink, Color(0xFF48BBFA), DjBlue)), CircleShape), contentAlignment = Alignment.Center) { Icon(s.icon, null, Modifier.size(17.dp), tint = Color.White) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) { T(s.title, 15.5.sp, FontWeight.Bold); T(s.sub, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
            Icon(Lucide.Play, null, Modifier.size(15.dp), tint = if (f) Color.White else Txt3)
        }
    }
}

@Composable
private fun DjTitle(tv: Boolean) {
    Mono("ON NOW DJ", 10.sp, DjBlue, spacing = 3.sp)
    androidx.compose.material3.Text("My DJ", fontFamily = Pjs, fontWeight = FontWeight.ExtraBold, fontSize = if (tv) 76.sp else 46.sp, letterSpacing = (-2.5).sp, lineHeight = if (tv) 80.sp else 50.sp, style = TextStyle(brush = DjBrush))
    T("Pick what your DJ should learn from. It plays your songs and mixes in new ones that fit, and it never runs out.", if (tv) 15.sp else 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp), lines = 4)
}

/** Full-screen My DJ: choose what it learns from, watch it learn, then the music starts. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DjScreen() {
    val tv = LocalTv.current
    val scope = rememberCoroutineScope()
    val clock = rememberClock()
    val sources = remember { djSources() }
    var learning by remember { mutableStateOf<DjSource?>(null) }
    var error by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(learning) { if (learning == null) { delay(150); runCatching { fr.requestFocus() } } }
    BackHandler { JoinMix.armed = null; Nav.dj = false }
    val pick: (DjSource) -> Unit = { src ->
        learning = src; error = ""
        scope.launch {
            val began = System.currentTimeMillis()
            val learned = runCatching { src.load() }.getOrDefault(emptyList())
            val set = runCatching { Dj.build(learned) }.getOrDefault(emptyList())
            delay((5400 - (System.currentTimeMillis() - began)).coerceAtLeast(0))
            if (set.isEmpty()) { error = "Your DJ couldn't build a set just now. Check the internet and try again."; learning = null } else { Nav.dj = false; Dj.start(src.title, learned, set); JoinMix.armedGo() }
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xFF05060F)).pointerInput(Unit) { detectTapGestures { } }.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag("dj-screen")) {
        DjBackdrop(clock)
        val src = learning
        if (src != null) DjLearning(tv, src, clock)
        else {
            val list: @Composable (Modifier) -> Unit = { m ->
                LazyColumn(m.testTag("dj-source-list")) {
                    item { MixEntry() }
                    if (error.isNotEmpty()) item { T(error, 13.sp, FontWeight.SemiBold, Color(0xFFFF9B9B), Modifier.padding(bottom = 8.dp).testTag("dj-error"), lines = 3) }
                    itemsIndexed(sources) { i, s -> SourceRow(s, "dj-source-$i", if (i == 0) fr else null) { pick(s) } }
                }
            }
            if (tv) Row(Modifier.fillMaxSize().padding(horizontal = 70.dp, vertical = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    DjTitle(true)
                    Row(Modifier.padding(top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                        Deck(sources.firstOrNull()?.covers?.getOrNull(0) ?: "", 104.dp, clock, 60f, DjPink)
                        Bars(clock, Modifier.padding(horizontal = 16.dp).size(130.dp, 70.dp))
                        Deck(sources.firstOrNull()?.covers?.getOrNull(1) ?: "", 104.dp, clock, -50f, DjBlue)
                    }
                }
                Spacer(Modifier.width(50.dp))
                Column(Modifier.width(400.dp)) {
                    Mono("Learn from", 9.5.sp, Txt2, Modifier.padding(bottom = 8.dp), spacing = 2.4.sp)
                    list(Modifier.heightIn(max = 380.dp))
                }
            } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 10.dp)) { Box(Modifier.offset(x = (-8).dp)) { IconBtn(Lucide.ChevronDown, "dj-close-button", 42.dp) { JoinMix.armed = null; Nav.dj = false } } }
                Spacer(Modifier.height(8.dp))
                DjTitle(false)
                Bars(clock, Modifier.padding(top = 18.dp).fillMaxWidth().height(54.dp))
                Mono("Learn from", 9.5.sp, Txt2, Modifier.padding(top = 20.dp, bottom = 6.dp), spacing = 2.4.sp)
                list(Modifier.weight(1f))
            }
        }
    }
}

/** The My DJ button for the top menu and the phone's home screen. */
@Composable
fun DjButton(height: Dp = 46.dp, requester: FocusRequester? = null) {
    Press({ Nav.dj = true }, tag = "my-dj-button", shape = CircleShape, lift = 1.07f, requester = requester) { f ->
        Row(Modifier.height(height).background(DjBrush).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Headphones, null, Modifier.size(height * 0.36f), tint = Color.White); Spacer(Modifier.width(8.dp))
            T("My DJ", if (height > 40.dp) 13.5.sp else 12.5.sp, FontWeight.ExtraBold, Color.White, spacing = 0.2.sp)
            if (Dj.active) { Spacer(Modifier.width(8.dp)); EqBars(Playback.playing, Modifier.size(12.dp), Color.White) }
        }
    }
}

/** While My DJ is playing: a card drops in over the last seconds of a song with what is coming up. */
@Composable
fun BoxScope.DjNextCard(pos: Pos, top: Dp) {
    val next = Playback.queue.getOrNull(Playback.index + 1)
    var shown by remember { mutableStateOf<Track?>(null) }
    if (next != null) shown = next
    val shape = RoundedCornerShape(16.dp)
    AnimatedVisibility(!JoinMix.on && Dj.active && next != null && pos.dur > 0 && pos.dur - pos.ms < 12_000, Modifier.align(Alignment.TopCenter).padding(top = top, start = 16.dp, end = 16.dp), enter = fadeIn() + slideInVertically { -it }, exit = fadeOut()) {
        val t = shown ?: return@AnimatedVisibility
        Row(Modifier.widthIn(max = 420.dp).clip(shape).background(Color(0xF2140F2E)).border(1.5.dp, DjBrush, shape).padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).testTag("dj-next-card"), verticalAlignment = Alignment.CenterVertically) {
            Cover(t.cover, Modifier.size(44.dp), RoundedCornerShape(9.dp), 140)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f, fill = false)) {
                Mono("My DJ  ·  coming up next", 8.sp, DjBlue, spacing = 1.8.sp)
                T(t.title, 14.5.sp, FontWeight.Bold, modifier = Modifier.padding(top = 3.dp)); T(t.artist, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 1.dp))
            }
            Spacer(Modifier.width(14.dp)); EqBars(Playback.playing, Modifier.size(16.dp), DjPink)
        }
    }
}
