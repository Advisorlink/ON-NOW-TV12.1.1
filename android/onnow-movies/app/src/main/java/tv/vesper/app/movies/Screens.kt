package tv.vesper.app.movies

import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class Shelf(val title: String, val kicker: String, val type: String, val id: String)
val SHELVES = listOf(
    Shelf("Popular Movies", "Movies", "movie", "top"), Shelf("Popular TV Shows", "Series", "series", "top"),
    Shelf("New Movies", "Fresh this year", "movie", "year"), Shelf("New TV Shows", "Fresh this year", "series", "year"),
    Shelf("Featured Movies", "Highly rated", "movie", "imdbRating"), Shelf("Featured TV Shows", "Highly rated", "series", "imdbRating"),
)
val GENRES = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy", "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller", "War", "Western")

@Composable
internal fun RowHead(title: String, kicker: String) {
    Row(Modifier.padding(start = pad, top = 22.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        T(title, 20.sp, FontWeight.Bold, spacing = (-0.4).sp); Spacer(Modifier.width(10.dp)); Mono(kicker, 8.sp, Brand, Modifier.padding(bottom = 4.dp), spacing = 1.8.sp)
    }
}

/** Home rows are fetched together when the home page opens and kept, so moving down never waits. */
object HomeData {
    val lists = mutableStateMapOf<String, List<Title>>()
    val failed = mutableStateMapOf<String, Boolean>()
    var art by mutableStateOf<Map<String, Art>?>(null)
    private val busy = mutableSetOf<String>()
    fun key(s: Shelf) = "${s.type}/${s.id}"
    fun fetch(scope: kotlinx.coroutines.CoroutineScope, key: String, block: suspend () -> List<Title>) {
        if (lists.containsKey(key) || !busy.add(key)) return
        failed.remove(key)
        scope.launch { runCatching { block() }.onSuccess { lists[key] = it }.onFailure { failed[key] = true }; busy.remove(key) }
    }
    fun warm(scope: kotlinx.coroutines.CoroutineScope) {
        SHELVES.forEach { s -> fetch(scope, key(s)) { Catalog.catalog(s.type, s.id) } }
        fetch(scope, "upcoming") { Tmdb.upcoming() }
        if (art == null) scope.launch { art = runCatching { Tmdb.collectionArt() }.getOrNull() }
    }
}
internal val appScope = kotlinx.coroutines.MainScope()
private const val ROW_STEP = 18

@Composable
private fun MoreTile(tag: String, left: Int, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = RoundedCornerShape(12.dp), lift = 1.06f) { _ ->
        Column(Modifier.size(144.dp, 216.dp).background(Brush.linearGradient(listOf(Color(0xFF1A1F3D), Color(0xFF0D1124)))), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Brand.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) { Icon(Lucide.Plus, null, Modifier.size(22.dp), tint = Brand) }
            T("Load more", 14.sp, FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            Mono("$left more", 8.sp, Txt2, Modifier.padding(top = 4.dp), spacing = 1.4.sp)
        }
    }
}

private class HomeRow(val title: String, val kicker: String, val kind: Int, val shelf: Shelf? = null, val id: String = "", val query: String = "")

/** Every row Home can show, by the name Settings lists it under. */
fun homeRowCatalog(): List<Pair<String, String>> = buildList {
    add("top10" to "Top 10 This Week"); add("cw" to "Continue Watching"); add("comingup" to "Coming Up"); add("foryou" to "For You"); add("networks" to "By Network"); add("studios" to "Studios")
    SHELVES.forEach { add("shelf:" + HomeData.key(it) to it.title) }
    add("upcoming" to "Upcoming Movies")
    Store.customRows().forEach { add(it.id to it.label) }
}

/** Laid out like ON NOW Tunes: the hero and phone card stay put, and one row at a time sits underneath (as in V2). */
@Composable
fun HomeScreen() {
    if (Device.phone) { MHome(); return }
    val trending = rememberLoad("trending") { Catalog.trending() }
    var focused by remember { mutableStateOf<Title?>(null) }
    val show = focused ?: trending.value?.firstOrNull()
    val hasCw = Store.cw.isNotEmpty()
    val who = Store.profile?.name ?: ""
    val pid = Store.profile?.id.orEmpty()
    val taste = remember(pid, Store.tasteVersion) { Store.genresOf(pid) }
    val tasteKey = "foryou:$pid:" + taste.first.joinToString(",") + "/" + taste.second.joinToString(",")
    val hasTaste = taste.first.isNotEmpty() || taste.second.isNotEmpty()
    val week = Calendar.week()
    val rows = remember(hasCw, who, hasTaste, Store.rowsVersion, week.size) {
        Store.arrange(buildList {
            add(HomeRow("Top 10 This Week", "Movies + TV shows", 8, id = "top10"))
            if (hasCw) add(HomeRow("Continue Watching", who, 1, id = "cw"))
            if (week.isNotEmpty()) add(HomeRow("Coming Up", "Next 7 days · ${week.size} new episode${if (week.size == 1) "" else "s"}", 9, id = "comingup"))
            if (hasTaste) add(HomeRow("For You", "From your genres", 7, id = "foryou"))
            add(HomeRow("By Network", "${NETWORKS.size} networks", 3, id = "networks"))
            add(HomeRow("Studios", "Browse", 4, id = "studios"))
            SHELVES.forEach { add(HomeRow(it.title, it.kicker, 2, it, "shelf:" + HomeData.key(it))) }
            add(HomeRow("Upcoming Movies", "Next 60 days", 6, id = "upcoming"))
            Store.customRows().forEach { add(HomeRow(it.label, "Your row · ${it.query}", 10, id = it.id, query = it.query)) }
        }) { it.id }
    }
    LaunchedEffect(Unit) { HomeData.warm(appScope) }
    var row by rememberSaveable { mutableStateOf(0) }
    val cur = row.coerceIn(0, rows.lastIndex)
    Column(Modifier.fillMaxSize().testTag("home-screen")) {
        Row(Modifier.padding(horizontal = pad).padding(top = 8.dp).height(300.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Hero(show, Modifier.weight(1f))
            PhoneCard()
        }
        Box(Modifier.fillMaxWidth().height(304.dp).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || Preview.actions) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionDown -> { if (cur < rows.lastIndex) row = cur + 1; true }
                Key.DirectionUp -> if (cur > 0) { row = cur - 1; true } else false
                else -> false
            }
        }) {
            AnimatedContent(cur, label = "rows", transitionSpec = {
                val d = if (targetState > initialState) 1 else -1
                (fadeIn(tween(200)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { d * it / 4 }) togetherWith (fadeOut(tween(110)) + slideOutVertically(tween(160)) { -d * it / 6 })
            }) { i -> HomeRowView(rows[i.coerceIn(0, rows.lastIndex)], i, rows, i == cur, trending, tasteKey, taste) { focused = it } }
        }
    }
}

/** A hero up top and one row of opening covers at a time underneath, as V2 lays out Anime and each box set. */
@Composable
fun RailsScreen(routeKey: String, tag: String, l: Load<List<Rail>>, title: String = "") {
    if (Device.phone) { MRails(tag, l, title); return }
    val rails = l.value
    if (rails == null) { Loaded(l, Modifier.testTag(tag)) { }; return }
    if (rails.isEmpty()) { T("Nothing here right now.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad, vertical = 30.dp).testTag(tag)); return }
    var focused by remember(routeKey) { mutableStateOf<Title?>(null) }
    var row by rememberSaveable(routeKey) { mutableStateOf(0) }
    val cur = row.coerceIn(0, rails.lastIndex)
    Column(Modifier.fillMaxSize().testTag(tag)) {
        Hero(focused ?: rails[cur].items.firstOrNull(), Modifier.padding(horizontal = pad).padding(top = 8.dp).height(300.dp).fillMaxWidth())
        Box(Modifier.fillMaxWidth().height(304.dp).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || Preview.actions) return@onPreviewKeyEvent false
            when (e.key) {
                Key.DirectionDown -> { if (cur < rails.lastIndex) row = cur + 1; true }
                Key.DirectionUp -> if (cur > 0) { row = cur - 1; true } else false
                else -> false
            }
        }) {
            AnimatedContent(cur, label = "rails", transitionSpec = {
                val d = if (targetState > initialState) 1 else -1
                (fadeIn(tween(200)) + slideInVertically(tween(240, easing = FastOutSlowInEasing)) { d * it / 4 }) togetherWith (fadeOut(tween(110)) + slideOutVertically(tween(160)) { -d * it / 6 })
            }) { i -> RailRow(rails[i.coerceIn(0, rails.lastIndex)], i, rails, i == cur, routeKey) { focused = it } }
        }
    }
}

@Composable
private fun RailRow(r: Rail, i: Int, rails: List<Rail>, active: Boolean, routeKey: String, onFocus: (Title) -> Unit) {
    val fr = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    var shown by rememberSaveable(routeKey, r.title) { mutableIntStateOf(ROW_STEP) }
    LaunchedEffect(active) { if (active) { delay(90); runCatching { fr.requestFocus() } } }
    Column(Modifier.fillMaxSize().testTag("rail-row-$i")) {
        Row(Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 8.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            T(r.title, 25.sp, FontWeight.Bold, spacing = (-0.6).sp); Spacer(Modifier.width(16.dp)); Kicker(r.kicker)
            Spacer(Modifier.weight(1f))
            if (rails.size > 1) Column(horizontalAlignment = Alignment.End) {
                Mono(if (i < rails.lastIndex) "↓  " + rails[i + 1].title else "↑  " + rails[i - 1].title, 8.sp, Brand, spacing = 1.6.sp)
                Mono("Row ${i + 1}/${rails.size}", 7.5.sp, Txt2, Modifier.padding(top = 6.dp), spacing = 1.4.sp)
            }
        }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
            itemsIndexed(r.items.take(shown), key = { _, t -> t.id }) { n, t -> PreviewCard(t, "rail$i-$n", if (n == 0) fr else null, routeKey, onFocus = { if (it) onFocus(t) }) { scope.launch { runCatching { state.animateScrollToItem(n) } } } }
            if (r.items.size > shown) item(key = "more") { MoreTile("rail$i-more", r.items.size - shown) { shown += ROW_STEP } }
        }
    }
}

@Composable
fun AnimeScreen() = RailsScreen("tab:anime", "anime-screen", rememberLoad("anime") { Tmdb.anime() }, "Anime")

@Composable
fun BoxSetScreen(b: Hub) = RailsScreen("brand:${b.kind}:${b.slug}", "boxset-screen", rememberLoad("boxset", b.slug) { Tmdb.boxSet(b) }, b.name)

@Composable
private fun Hero(t: Title?, modifier: Modifier) {
    val ctx = LocalContext.current
    val card = RoundedCornerShape(18.dp)
    val saved = t != null && Store.inList(t.id)
    Box(modifier.fillMaxHeight().clip(card).background(Surface).border(1.5.dp, Brush.linearGradient(listOf(VioletHi, Brand.copy(alpha = 0.5f))), card).testTag("home-hero")) {
        Crossfade(t?.let { artFor(it) }, animationSpec = tween(320), label = "hero") { b -> if (!b.isNullOrEmpty()) Img(b, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 1280) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF20B0A2A), 0.5f to Color(0x990B0A2A), 1f to Color.Transparent)))
        Column(Modifier.align(Alignment.CenterStart).padding(start = 28.dp, top = 46.dp).fillMaxWidth(0.62f)) {
            val name = t?.name ?: ""
            Kicker(if (t?.type == "series") "Now showing  /  TV show" else "Now showing  /  Movie")
            T(name, if (name.length > 22) 30.sp else 44.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp).testTag("home-hero-title"), lines = if (name.length > 22) 2 else 1, spacing = (-1.4).sp)
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (t?.rating?.isNotEmpty() == true) { Icon(Lucide.Star, null, Modifier.size(12.dp), tint = Gold); Spacer(Modifier.width(5.dp)); T(t.rating, 13.sp, FontWeight.Bold); Spacer(Modifier.width(14.dp)) }
                T(t?.year ?: "", 13.sp, FontWeight.SemiBold, Txt2)
            }
            T(t?.synopsis ?: "", 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp), lines = 2)
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (t?.type == "series") "Episodes" else "Play", Lucide.Play, tag = "hero-play-button", violet = true) { t?.let { Player.open(ctx, it) } }
                PillButton("Details", Lucide.Info, tag = "hero-details-button") { t?.let { Nav.open(it) } }
                PillButton(if (saved) "In My List" else "My List", if (saved) Lucide.Check else Lucide.Plus, tag = "hero-mylist-button") { t?.let { toggleList(it) } }
            }
        }
    }
}

/** Plays a trailer once, with sound: cropped to fill a card, or fitted to the whole screen. Tries YouTube's files, then its adaptive stream, then its own player. */
@Composable
fun TrailerView(tr: Trailer, crop: Boolean = true, onFail: (() -> Unit)? = null, onDone: () -> Unit) {
    var step by remember(tr) { mutableIntStateOf(Trailers.step[tr] ?: if (tr.video.isEmpty()) 1 else 0) }
    val to: (Int) -> Unit = { n -> Trailers.step[tr] = n; step = n }
    val where = if (crop) "card" else "full"
    when (step) {
        0 -> NativeTrailer(tr.video, tr.audio, false, crop, where, onDone) { to(1) }
        1 -> {
            var hls by remember(tr) { mutableStateOf<String?>(null) }
            LaunchedEffect(tr) { val u = Trailers.hls(tr); if (u.isEmpty()) to(2) else hls = u }
            hls?.let { u -> NativeTrailer(u, "", true, crop, where, onDone) { to(2) } }
        }
        else -> YouTubeEmbed(tr.keys, crop, where, onDone, onFail ?: onDone)
    }
}

/** One trailer player shared by the open cover and the whole-screen view, so "Open Trailer" carries on from the same moment. */
private object TrailerStage {
    private class Slot(val key: String, val player: androidx.media3.exoplayer.ExoPlayer, var users: Int)
    private var slot: Slot? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    fun take(key: String, make: () -> androidx.media3.exoplayer.ExoPlayer): androidx.media3.exoplayer.ExoPlayer {
        val s = slot
        if (s != null && s.key == key) {
            s.users++
            if (s.player.playbackState == androidx.media3.common.Player.STATE_ENDED) s.player.seekTo(0)
            s.player.playWhenReady = true
            return s.player
        }
        s?.player?.release()
        return make().also { slot = Slot(key, it, 1) }
    }
    fun drop(p: androidx.media3.exoplayer.ExoPlayer) {
        val s = slot?.takeIf { it.player === p } ?: return
        s.users--
        main.postDelayed({ if (slot === s && s.users <= 0) { p.release(); slot = null } }, 700)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun NativeTrailer(video: String, audio: String, hls: Boolean, crop: Boolean, where: String, onDone: () -> Unit, onFail: () -> Unit) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val how = if (hls) "hls" else "files"
    val t0 = remember { android.os.SystemClock.elapsedRealtime() }
    val fail: (String, Int) -> Unit = { why, http -> if (!failed) { failed = true; Diag.trailer(mapOf("stage" to "failed", "how" to how, "where" to where, "error" to why, "http" to http, "ms" to android.os.SystemClock.elapsedRealtime() - t0)); onFail() } }
    val player = remember {
        TrailerStage.take(video) {
            androidx.media3.exoplayer.ExoPlayer.Builder(ctx.applicationContext).build().apply {
                val http = androidx.media3.datasource.DefaultHttpDataSource.Factory().setUserAgent("Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36").setAllowCrossProtocolRedirects(true)
                if (hls) {
                    trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(1920, 1080).build()
                    setMediaSource(androidx.media3.exoplayer.hls.HlsMediaSource.Factory(http).createMediaSource(androidx.media3.common.MediaItem.fromUri(video)))
                } else {
                    // One open-ended download is slowed to a crawl by the video host after a few seconds; small pieces keep full speed.
                    val f = androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory { ChunkedDataSource(http.createDataSource()) }
                        // A refusal (403) never comes good on a retry: give up at once so the second way in starts 3 seconds sooner.
                        .setLoadErrorHandlingPolicy(object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
                            override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                                if ((info.exception as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode == 403) androidx.media3.common.C.TIME_UNSET else super.getRetryDelayMsFor(info)
                        })
                    val v = f.createMediaSource(androidx.media3.common.MediaItem.fromUri(video))
                    setMediaSource(if (audio.isEmpty()) v else androidx.media3.exoplayer.source.MergingMediaSource(v, f.createMediaSource(androidx.media3.common.MediaItem.fromUri(audio))))
                }
                playWhenReady = true; prepare()
            }
        }
    }
    val listener = remember {
        var waits = 0
        object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { if (!shown) { shown = true; if (!hls) Trailers.shaky = false; Diag.trailer(mapOf("stage" to "playing", "how" to how, "where" to where, "at_s" to player.currentPosition / 1000, "ms" to android.os.SystemClock.elapsedRealtime() - t0)) } }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == androidx.media3.common.Player.STATE_ENDED) onDone()
                if (state == androidx.media3.common.Player.STATE_BUFFERING && shown && waits++ < 3) Diag.trailer(mapOf("stage" to "rebuffer", "how" to how, "where" to where, "at_s" to player.currentPosition / 1000))
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                val http = generateSequence(error as Throwable?) { it.cause }.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode ?: 0
                if (!hls && http == 403) Trailers.shaky = true
                fail(error.errorCodeName, http)
            }
        }
    }
    LaunchedEffect(Unit) { delay(10_000); if (!shown) fail("no picture in 10s", 0) }
    DisposableEffect(Unit) { player.addListener(listener); onDispose { player.removeListener(listener); TrailerStage.drop(player) } }
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(300), label = "trailer")
    BoxWithConstraints(Modifier.fillMaxSize().testTag("trailer-view"), contentAlignment = Alignment.Center) {
        val h = if (crop) maxOf(maxHeight, maxWidth * 9f / 16f) else minOf(maxHeight, maxWidth * 9f / 16f)
        AndroidView({ c -> android.view.TextureView(c).also { player.setVideoTextureView(it) } }, Modifier.requiredSize(h * 16f / 9f, h).graphicsLayer { alpha = a })
    }
}

/** Reads a remote file as a series of small ranged requests instead of one open-ended download. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class ChunkedDataSource(private val up: androidx.media3.datasource.HttpDataSource, private val chunk: Long = 2L * 1024 * 1024) : androidx.media3.datasource.DataSource {
    private var spec: androidx.media3.datasource.DataSpec? = null
    private var pos = 0L; private var end = -1L; private var left = 0L; private var got = 0L; private var done = false
    override fun addTransferListener(l: androidx.media3.datasource.TransferListener) = up.addTransferListener(l)
    override fun open(dataSpec: androidx.media3.datasource.DataSpec): Long {
        spec = dataSpec; pos = dataSpec.position; done = false
        val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
        end = if (dataSpec.length != androidx.media3.common.C.LENGTH_UNSET.toLong()) pos + dataSpec.length else total ?: -1L
        if (!next()) done = true
        return if (end >= 0) (end - pos).coerceAtLeast(0) else androidx.media3.common.C.LENGTH_UNSET.toLong()
    }
    private fun next(): Boolean {
        if (end in 0..pos) return false
        val len = if (end >= 0) minOf(chunk, end - pos) else chunk
        runCatching { up.close() }
        try { up.open(spec!!.buildUpon().setPosition(pos).setLength(len).build()) }
        catch (e: androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) { if (e.responseCode == 416) return false; throw e }
        left = len; got = 0; return true
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        while (true) {
            if (done) return androidx.media3.common.C.RESULT_END_OF_INPUT
            if (left == 0L && !next()) { done = true; continue }
            val n = up.read(buffer, offset, minOf(length.toLong(), left).toInt())
            if (n == androidx.media3.common.C.RESULT_END_OF_INPUT) { if (end < 0 || got == 0L) done = true; left = 0; continue }
            pos += n; left -= n; got += n; return n
        }
    }
    override fun getUri() = spec?.uri
    override fun getResponseHeaders() = up.responseHeaders
    override fun close() { runCatching { up.close() } }
}

/** YouTube's own player (as V2's fallback): plays each candidate in turn, never takes the remote's focus. */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YouTubeEmbed(keys: List<String>, crop: Boolean, where: String, onDone: () -> Unit, onFail: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val giveUp by rememberUpdatedState(onFail)
    val t0 = remember { android.os.SystemClock.elapsedRealtime() }
    val fail: (String) -> Unit = { why -> if (!failed && !shown) { failed = true; Diag.trailer(mapOf("stage" to "failed", "how" to "youtube player", "where" to where, "error" to why, "ms" to android.os.SystemClock.elapsedRealtime() - t0)); giveUp() } }
    LaunchedEffect(Unit) { delay(15_000); if (!shown) fail("no picture in 15s") }
    val main = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val list = keys.joinToString(",") { "'" + it.filter { c -> c.isLetterOrDigit() || c == '_' || c == '-' } + "'" }
    val html = """<!doctype html><html><head><meta name=viewport content="width=device-width,initial-scale=1"><style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;inset:0;width:100%;height:100%}</style></head><body><div id=p></div>
<script>var k=[$list],i=0,pl,er=[];function nx(e){er.push(e&&e.data);i++;if(i<k.length)pl.loadVideoById(k[i]);else A.fail(er.join(' '))}
function onYouTubeIframeAPIReady(){pl=new YT.Player('p',{width:'100%',height:'100%',videoId:k[0],playerVars:{autoplay:1,controls:0,rel:0,modestbranding:1,playsinline:1,iv_load_policy:3,fs:0,disablekb:1,cc_load_policy:0},events:{onReady:function(e){e.target.unMute();e.target.setVolume(100);e.target.playVideo()},onStateChange:function(e){if(e.data==1)A.shown();if(e.data==0)A.done()},onError:nx}})}</script>
<script src="https://www.youtube.com/iframe_api"></script></body></html>"""
    val a by animateFloatAsState(if (shown) 1f else 0f, tween(300), label = "embed")
    BoxWithConstraints(Modifier.fillMaxSize().testTag("trailer-embed"), contentAlignment = Alignment.Center) {
        val h = if (crop) maxOf(maxHeight, maxWidth * 9f / 16f) else minOf(maxHeight, maxWidth * 9f / 16f)
        AndroidView({ c ->
            android.webkit.WebView(c).apply {
                isFocusable = false; isFocusableInTouchMode = false; descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
                webChromeClient = android.webkit.WebChromeClient()
                addJavascriptInterface(object {
                    @android.webkit.JavascriptInterface fun shown() { main.post { if (!shown) { shown = true; Diag.trailer(mapOf("stage" to "playing", "how" to "youtube player", "where" to where, "ms" to android.os.SystemClock.elapsedRealtime() - t0)) } } }
                    @android.webkit.JavascriptInterface fun fail(codes: String) { main.post { fail("youtube error ${codes.take(40)}") } }
                    @android.webkit.JavascriptInterface fun done() { main.post { done() } }
                }, "A")
                loadDataWithBaseURL("https://onnowhub.com/", html, "text/html", "utf-8", null)
            }
        }, Modifier.requiredSize(h * 16f / 9f, h).graphicsLayer { alpha = a }, onRelease = { it.loadUrl("about:blank"); it.destroy() })
    }
}

@Composable
private fun HomeRowView(r: HomeRow, i: Int, rows: List<HomeRow>, active: Boolean, trending: Load<List<Title>>, tasteKey: String, taste: Pair<List<Int>, List<Int>>, onFocus: (Title) -> Unit) {
    val ctx = LocalContext.current
    val fr = remember { FocusRequester() }
    val shelf = r.shelf
    val scope = rememberCoroutineScope()
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val dataKey = when (r.kind) { 2 -> HomeData.key(shelf!!); 7 -> tasteKey; 8 -> "top10"; 10 -> r.id; else -> "upcoming" }
    val load: () -> Unit = { when (r.kind) { 2 -> HomeData.fetch(appScope, dataKey) { Catalog.catalog(shelf!!.type, shelf.id) }; 7 -> HomeData.fetch(appScope, dataKey) { Tmdb.forYou(taste.first, taste.second) }; 8 -> HomeData.fetch(appScope, dataKey) { Catalog.top10() }; 10 -> HomeData.fetch(appScope, dataKey) { Tmdb.customRow(r.query) }; else -> HomeData.fetch(appScope, dataKey) { Tmdb.upcoming() } } }
    if (r.kind == 7 || r.kind == 8 || r.kind == 10) LaunchedEffect(dataKey) { load() }
    val l: Load<List<Title>>? = when (r.kind) {
        2, 6, 7, 8, 10 -> Load(HomeData.lists[dataKey], HomeData.failed[dataKey] == true, load)
        0 -> trending
        else -> null
    }
    val art = HomeData.art
    var shown by rememberSaveable(r.title) { mutableIntStateOf(ROW_STEP) }
    val ready = l == null || l.value != null
    LaunchedEffect(active, ready) { if (active && ready) { delay(90); runCatching { fr.requestFocus() } } }
    val edge = PaddingValues(horizontal = pad, vertical = 8.dp)
    Column(Modifier.fillMaxSize().testTag("home-row-$i")) {
        Row(Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 8.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
            T(r.title, 25.sp, FontWeight.Bold, spacing = (-0.6).sp); Spacer(Modifier.width(16.dp)); Kicker(r.kicker)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Mono(if (i < rows.lastIndex) "↓  " + rows[i + 1].title else "↑  " + rows[i - 1].title, 8.sp, Brand, spacing = 1.6.sp)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Mono("Row ${i + 1}/${rows.size}", 7.5.sp, Txt2, Modifier.padding(end = 6.dp), spacing = 1.4.sp)
                    rows.indices.forEach { n -> Box(Modifier.size(14.dp, 2.dp).background(if (n == i) BrandHi else Color.White.copy(alpha = 0.18f))) }
                }
            }
        }
        when {
            r.kind == 1 -> LazyRow(contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(gap())) {
                itemsIndexed(Store.cw.toList()) { n, e -> CwCard(e, n, if (n == 0) fr else null) { onFocus(Title(e.imdb, e.type, e.title, e.poster, e.backdrop)) } }
            }
            r.kind == 9 -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 22.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                itemsIndexed(Calendar.week(), key = { _, e -> e.key }) { n, e -> ComingUpCard(e, 164.dp, "comingup-$n", if (n == 0) fr else null) }
            }
            l == null -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 30.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
                itemsIndexed(when (r.kind) { 3 -> NETWORKS; 4 -> STUDIOS; else -> BOX_SETS }) { n, b -> BrandTile(b, art?.get(b.slug), "brand-tile-${b.slug}", if (n == 0) fr else null) }
            }
            r.kind == 8 -> Loaded(l) { list -> TopTen(list, i, fr, onFocus) }
            r.kind == 6 -> Loaded(l) { list ->
                LazyRow(contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(gap())) {
                    itemsIndexed(list) { n, t -> PosterCard(t, "row$i-$n", requester = if (n == 0) fr else null, onFocus = { if (it) onFocus(t) }, onLong = { toggleList(t) }) { Nav.open(t) } }
                }
            }
            else -> Loaded(l) { list ->
                if (list.isEmpty()) T(if (r.kind == 10) "Nothing found for \u201C${r.query}\u201D. Try different words in Settings, Home rows." else "Nothing here right now.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad, vertical = 30.dp))
                else LazyRow(state = state, contentPadding = edge, horizontalArrangement = Arrangement.spacedBy(gap())) {
                    itemsIndexed(list.take(shown), key = { _, t -> t.id }) { n, t -> PreviewCard(t, "row$i-$n", if (n == 0) fr else null, onFocus = { if (it) onFocus(t) }) { scope.launch { runCatching { state.animateScrollToItem(n) } } } }
                    if (list.size > shown) item(key = "more") { MoreTile("row$i-more", list.size - shown) { shown += ROW_STEP } }
                }
            }
        }
    }
}

/**
 * Top 10: the highlighted title always sits in the same place on the left. Its big outlined number slides out beside it and the
 * cover opens into the trailer; pressing Right slides that one right off the screen and puts the next in the very same spot.
 */
@Composable
private fun TopTen(list: List<Title>, row: Int, first: FocusRequester, onFocus: (Title) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    var at by remember { mutableIntStateOf(-1) }
    LaunchedEffect(at) { if (at >= 0) runCatching { state.scrollToItem(at) } }   // instant: the next one is simply there
    androidx.compose.runtime.CompositionLocalProvider(LocalPinned provides true) {
        // No side padding inside the row itself: whatever is left of the highlighted title is clipped away, never left peeking.
        LazyRow(Modifier.padding(start = pad - 14.dp, top = 8.dp, bottom = 8.dp).fillMaxWidth().testTag("top10-row"), state = state, contentPadding = PaddingValues(end = 1100.dp), verticalAlignment = Alignment.CenterVertically) {
            itemsIndexed(list.take(10), key = { _, t -> t.id }) { n, t ->
                var on by remember { mutableStateOf(false) }
                Row(Modifier.padding(end = gap()), verticalAlignment = Alignment.CenterVertically) {
                    if (on) {
                        // As tall as the cover, and tucked a little way behind it (the cover is drawn after, so it sits on top).
                        Box(Modifier.padding(start = 6.dp).layout { m, c -> val p = m.measure(c.copy(maxHeight = androidx.compose.ui.unit.Constraints.Infinity)); val tuck = (if (n == 0) 27 else 42).dp.roundToPx(); layout((p.width - tuck).coerceAtLeast(0), 163.dp.roundToPx()) { p.place(0, (163.dp.roundToPx() - p.height) / 2) } }.testTag("top10-rank-${n + 1}")) {
                            val num = "${n + 1}"
                            val big = androidx.compose.ui.text.TextStyle(fontFamily = Pjs, fontWeight = FontWeight.ExtraBold, fontSize = 198.sp, lineHeight = 198.sp, letterSpacing = (-10).sp, platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
                            androidx.compose.material3.Text(num, color = Color(0xFF0A0D15), style = big.copy(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), androidx.compose.ui.geometry.Offset(7f, 10f), 18f)), maxLines = 1, softWrap = false)
                            androidx.compose.material3.Text(num, color = BrandHi.copy(alpha = 0.30f), style = big.copy(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 11f)), maxLines = 1, softWrap = false)
                            androidx.compose.material3.Text(num, color = Color.White, style = big.copy(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, join = androidx.compose.ui.graphics.StrokeJoin.Round)), maxLines = 1, softWrap = false)
                        }
                    }
                    Box(Modifier.padding(start = if (on) 0.dp else 14.dp)) {
                        PreviewCard(t, "top10-$n", if (n == 0) first else null, tvTag = true, wide = true, onFocus = { on = it; if (it) { at = n; onFocus(t) } }) { }
                    }
                }
            }
        }
    }
}

@Composable
fun CwCard(e: CwEntry, i: Int, requester: FocusRequester? = null, width: androidx.compose.ui.unit.Dp = if (Device.phone) 236.dp else 290.dp, onFocus: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    WideCard(e.title, listOf(e.label, if (e.durationMs > 0) "${((e.durationMs - e.positionMs) / 60000).coerceAtLeast(1)} min left" else "").filter { it.isNotEmpty() }.joinToString(" · "), e.backdrop, e.progress, "cw-$i", width = width, requester = requester, onFocus = { if (it) { onFocus?.invoke(); Sources.prepareSoon(e.type, e.id) } },
        onLong = { Store.forget(e); Nav.message = "Removed ${e.title} from Continue Watching" }) { Player.resume(ctx, e) }
}

fun toggleList(t: Title) {
    MainScopeHolder.scope.launch {
        val id = runCatching { Catalog.imdbFor(t) }.getOrDefault("")
        if (id.isEmpty()) { Nav.message = "Couldn't add ${t.name} right now"; return@launch }
        val was = Store.inList(id)
        Store.toggleList(t.copy(id = id))
        Nav.message = if (was) "Removed ${t.name} from My List" else "Added ${t.name} to My List"
    }
}
object MainScopeHolder { val scope = kotlinx.coroutines.MainScope() }

@Composable
private fun PhoneCard() {
    val card = RoundedCornerShape(18.dp)
    Column(Modifier.width(258.dp).fillMaxHeight().clip(card).background(Color(0xFF0B1022)).border(1.5.dp, Brand.copy(alpha = 0.55f), card).padding(18.dp).testTag("home-phone-card"), horizontalAlignment = Alignment.CenterHorizontally) {
        T("Phone Controller", 17.sp, FontWeight.Bold, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        QrCode(Phone.url, Modifier.size(150.dp))
        T("Scan to search and control", 13.5.sp, FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
        T("Find a movie, play, pause, skip", 11.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp))
        Spacer(Modifier.weight(1f))
        Mono(if (Phone.connected) "Phone connected" else if (Phone.url.isEmpty()) "No network found" else "Same wi-fi  ·  ready", 7.5.sp, if (Phone.connected) Brand else Txt3, Modifier.testTag("phone-status"), spacing = 1.6.sp)
    }
}

@Composable
internal fun PageHead(kicker: String, title: String) {
    Column(Modifier.padding(start = pad, top = 18.dp, bottom = 8.dp)) { Kicker(kicker); T(title, 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp) }
}

@Composable
internal fun TitleGrid(list: List<Title>, tagp: String, first: FocusRequester? = null, cols: Int = if (Device.phone) 3 else 7, start: androidx.compose.ui.unit.Dp = pad, onPick: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    LazyVerticalGrid(GridCells.Fixed(cols), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = start, end = pad, top = 8.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(gap()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(list) { i, t -> BoxWithConstraints { PosterCard(t, "$tagp-$i", width = maxWidth, requester = if (i == 0) first else null, onLong = { toggleList(t) }) { onPick?.invoke(); if (Device.phone) Nav.open(t) else Player.open(ctx, t) } } }
    }
}

/** V2's extra movie sections, in V2's order, ahead of the genres. */
val SPECIALS = listOf("In Cinema" to -4, "Christmas" to -3, "Hallmark" to -7)

@Composable
fun BrowseScreen(type: String) {
    var genre by rememberSaveable(type) { mutableStateOf("") }
    var sort by rememberSaveable(type) { mutableStateOf("top") }
    var special by rememberSaveable(type) { mutableStateOf(0) }
    val l = rememberLoad(type, genre, sort, special) { if (special != 0) Tmdb.special(special) else Catalog.catalog(type, sort, genre) }
    val first = rememberEntryFocus()
    Column(Modifier.fillMaxSize().testTag("browse-$type")) {
        PageHead(if (type == "series") "Browse  /  Series" else "Browse  /  Movies", if (type == "series") "TV Shows" else "Movies")
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip("Popular", special == 0 && sort == "top" && genre.isEmpty(), "sort-top", first) { sort = "top"; genre = ""; special = 0 } }
            item { Chip("New", special == 0 && sort == "year", "sort-new") { sort = "year"; genre = ""; special = 0 } }
            item { Chip("Top rated", special == 0 && sort == "imdbRating", "sort-rated") { sort = "imdbRating"; genre = ""; special = 0 } }
            if (type == "movie") itemsIndexed(SPECIALS) { _, (name, id) -> Chip(name, special == id, "special-" + name.lowercase().replace(" ", "-")) { special = id; genre = ""; sort = "top" } }
            itemsIndexed(GENRES) { i, g -> Chip(g, special == 0 && genre == g, "genre-$i") { genre = g; sort = "top"; special = 0 } }
        }
        Spacer(Modifier.height(10.dp))
        Loaded(l) { if (it.isEmpty()) T("Nothing here right now.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad, vertical = 20.dp)) else TitleGrid(it, "grid") }
    }
}

@Composable
fun SearchScreen() {
    if (Device.phone) { MSearch(); return }
    var q by rememberSaveable { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(450); shown = q.trim() }
    val res = rememberLoad(shown) { if (shown.length < 2) emptyList() else Catalog.search(shown) }
    val first = rememberEntryFocus()
    val keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".map { it.toString() }
    val ctx = LocalContext.current
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { q = it.trim().take(40).uppercase() }
    }
    Row(Modifier.fillMaxSize().testTag("search-screen")) {
        Column(Modifier.padding(start = pad, top = 6.dp).width(318.dp).fillMaxHeight()) {
            Kicker("Find something to watch")
            T("Search", 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp)
            Row(Modifier.padding(top = 14.dp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.5f), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Search, null, Modifier.size(16.dp), tint = Txt2); Spacer(Modifier.width(12.dp))
                T(if (q.isEmpty()) "Movies and TV shows" else q + "▏", 16.sp, FontWeight.SemiBold, if (q.isEmpty()) Txt3 else Txt, Modifier.testTag("search-input"))
            }
            Spacer(Modifier.height(14.dp))
            keys.chunked(6).forEachIndexed { r, line ->
                Row(Modifier.padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    line.forEachIndexed { c, k -> SearchKey(k, "search-key-$k", 47.dp, if (r == 0 && c == 0) first else null) { if (q.length < 40) q += k } }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                SearchKey("Voice", "search-key-voice", 78.dp) {
                    runCatching {
                        voice.launch(android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a movie or show").putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1))
                    }.onFailure { Nav.message = "Voice search isn't available on this box" }
                }
                SearchKey("Space", "search-key-space", 84.dp) { if (q.isNotEmpty() && !q.endsWith(" ")) q += " " }
                SearchKey("Delete", "search-key-delete", 72.dp) { q = q.dropLast(1) }
                SearchKey("Clear", "search-key-clear", 61.dp) { q = "" }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 6.dp)) {
            Kicker(if (shown.length < 2) (if (Store.recents.isEmpty()) "Results" else "Recent searches") else "Results for  /  $shown", Modifier.padding(start = 26.dp, bottom = 8.dp))
            when {
                shown.length < 2 && Store.recents.isNotEmpty() -> RecentSearches(first) { q = it.uppercase().take(40) }
                shown.length < 2 -> T("Pick letters on the left. Results appear here as you type.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(start = 26.dp, top = 10.dp))
                else -> Loaded(res) { list -> if (list.isEmpty()) T("Nothing found for \"$shown\".", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(start = 26.dp, top = 10.dp)) else TitleGrid(list, "result", cols = 5, start = 26.dp) { Store.addRecent(shown) } }
            }
        }
    }
}

/** What was searched for before: OK on one searches for it again, the cross beside it deletes it. */
@Composable
internal fun RecentSearches(fallback: FocusRequester?, pick: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val frs = remember { List(13) { FocusRequester() } }
    val list = Store.recents.toList()
    val side = if (Device.phone) 16.dp else 26.dp
    fun after(i: Int) { scope.launch { delay(80); runCatching { if (Store.recents.isEmpty()) fallback?.requestFocus() else frs[i.coerceAtMost(Store.recents.lastIndex)].requestFocus() } } }
    LazyColumn(Modifier.fillMaxSize().testTag("recent-searches"), contentPadding = PaddingValues(start = side, end = side, top = 4.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        itemsIndexed(list, key = { _, s -> s }) { i, s ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Press({ pick(s) }, Modifier.weight(1f, fill = false).widthIn(max = 460.dp), "recent-$i", shape = RoundedCornerShape(14.dp), lift = 1.02f) { f ->
                    Row(Modifier.fillMaxWidth().height(46.dp).background(if (f) Brand else Color(0xFF141A33)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.History, null, Modifier.size(15.dp), tint = if (f) Ink else Txt2); Spacer(Modifier.width(12.dp)); T(s, 15.sp, FontWeight.SemiBold, if (f) Ink else Txt)
                    }
                }
                Press({ Store.removeRecent(s); after(i) }, tag = "recent-delete-$i", shape = CircleShape, lift = 1.08f, requester = frs[i]) { f ->
                    Box(Modifier.size(46.dp).background(if (f) Color(0xFFFF8E8E) else Color(0xFF141A33)), contentAlignment = Alignment.Center) { Icon(Lucide.X, "Delete $s", Modifier.size(16.dp), tint = if (f) Ink else Txt2) }
                }
            }
        }
        item("clear") { Box(Modifier.padding(top = 6.dp)) { Chip("Delete all", false, "recent-clear", frs[12]) { Store.clearRecents(); after(0) } } }
    }
}

@Composable
private fun SearchKey(label: String, tag: String, width: androidx.compose.ui.unit.Dp, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = RoundedCornerShape(10.dp), lift = 1.08f, requester = requester) { f ->
        Box(Modifier.size(width, 42.dp).background(if (f) Brand else Color(0xFF141A33)), contentAlignment = Alignment.Center) {
            T(label, if (label.length > 1) 12.sp else 16.sp, FontWeight.Bold, if (f) Color(0xFF07101C) else Txt)
        }
    }
}

@Composable
fun MyListScreen() {
    val first = rememberEntryFocus()
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize().testTag("mylist-screen"), contentPadding = PaddingValues(bottom = 30.dp)) {
        item { PageHead("Your collection  /  ${Store.profile?.name ?: ""}", "My List") }
        item {
            RowHead("Continue Watching", "Pick up where you left off")
            if (Store.cw.isEmpty()) T("Nothing in progress yet.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
            else LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) { itemsIndexed(Store.cw.toList()) { i, e -> CwCard(e, i) } }
        }
        item {
            RowHead("Saved", "${Store.myList.size} titles · " + if (Device.phone) "hold to remove" else "hold OK to remove")
            if (Store.myList.isEmpty()) T(if (Device.phone) "Hold your finger on any film or show to save it here." else "Hold OK on any film or show to save it here.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
        }
        Store.myList.toList().chunked(if (Device.phone) 3 else 7).forEachIndexed { r, row ->
            item("ml$r") {
                Row(Modifier.padding(start = pad, end = pad, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
                    row.forEachIndexed { i, t -> PosterCard(t, "mylist-${r * 7 + i}", width = if (Device.phone) 107.dp else 146.dp, requester = if (r == 0 && i == 0) first else null, onLong = { Store.toggleList(t); Nav.message = "Removed ${t.name} from My List" }) { if (Device.phone) Nav.open(t) else Player.open(ctx, t) } }
                }
            }
        }
    }
}

@Composable
fun PhoneScreen() {
    Row(Modifier.fillMaxSize().padding(horizontal = pad).testTag("phone-screen"), verticalAlignment = Alignment.CenterVertically) {
        QrCode(Phone.url, Modifier.size(300.dp))
        Spacer(Modifier.width(48.dp))
        Column(Modifier.weight(1f)) {
            Kicker(if (Phone.connected) "Phone connected" else "Phone remote", color = if (Phone.connected) Gold else Brand)
            T("Use your phone as the remote", 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), lines = 2)
            T("Point your phone camera at the code. Search for films and shows, open them on the TV, press play, pause, skip and move around — all from your phone.", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 4)
            T(if (Phone.url.isEmpty()) "Connect the TV to Wi-Fi to use the phone remote." else "Phone and TV need to be on the same Wi-Fi.  ${Phone.url}", 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
fun LoginScreen() {
    if (Device.phone) { MLogin(); return }
    TvLogin()
}

@Composable
fun Field(v: String, set: (String) -> Unit, hint: String, tag: String, fr: FocusRequester? = null, password: Boolean = false, onDone: (() -> Unit)? = null) {
    var foc by remember { mutableStateOf(false) }
    val fm = LocalFocusManager.current
    Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF10162C)).border(1.5.dp, if (foc) Brand else Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
        if (v.isEmpty()) T(hint, 16.sp, FontWeight.Medium, Txt3)
        BasicTextField(v, set, Modifier.fillMaxWidth().then(if (fr != null) Modifier.focusRequester(fr) else Modifier).onFocusChanged { foc = it.isFocused }.testTag(tag), singleLine = true,
            textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 16.sp), cursorBrush = SolidColor(Brand),
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }, onDone = { onDone?.invoke() }))
    }
}

@Composable
fun <T : Any> rememberSaveable(vararg keys: Any?, init: () -> MutableState<T>): MutableState<T> = androidx.compose.runtime.saveable.rememberSaveable(*keys, init = init)
