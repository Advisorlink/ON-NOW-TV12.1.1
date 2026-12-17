package tv.vesper.app.movies

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** True while a cover's buttons are showing, so Up/Down move between them instead of changing rows. */
object Preview { var actions by mutableStateOf(false) }

/**
 * A home-row cover that behaves like V2's: rest on it and it slides open into a wide card that plays the trailer;
 * press OK on the open card for Open Trailer / Play / Library / Details. A quick OK before it opens plays straight away.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PreviewCard(t: Title, tag: String, requester: FocusRequester? = null, routeKey: String = "tab:home", tvTag: Boolean = false, wide: Boolean = false, onFocus: (Boolean) -> Unit, onOpened: () -> Unit) {
    // A wide card is a rectangle from the start: fan art behind, the film's own logo above its name, and nothing to open out.
    var logo by remember(t.id) { mutableStateOf("") }
    if (wide) LaunchedEffect(t.id) { val id = runCatching { Catalog.imdbFor(t) }.getOrDefault(""); if (id.startsWith("tt")) logo = "https://images.metahub.space/logo/medium/$id/img" }
    val pinned = LocalPinned.current
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(12.dp)
    val h = if (wide) 163.dp else 216.dp   // a wide card is the same size as a Continue Watching one
    val card = requester ?: remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    var trailer by remember { mutableStateOf<Trailer?>(null) }
    val showActions: (Boolean) -> Unit = { v -> if (actions != v) { actions = v; Preview.actions = v } }
    val reveal = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val openRect = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.geometry.Rect(-pad.toPx(), 0f, (h * 16f / 9f).toPx() + pad.toPx(), h.toPx()) }
    val quiet = Nav.launch != null || Nav.paused || Nav.trailer != null || Nav.top.key != routeKey || Nav.account || Nav.exitAsk
    LaunchedEffect(focused, quiet) {
        if (!focused || quiet) { if (!quiet) delay(140); open = false; trailer = null; showActions(false); return@LaunchedEffect }
        // Once the cover has finished opening, bring the whole wide card on screen (the last covers in a row used to hang off the edge).
        if (!open) { delay(450); open = true; onOpened(); if (!pinned) launch { delay(330); runCatching { reveal.bringIntoView(openRect) } }; Diag.trailer(mapOf("stage" to "open", "page" to routeKey.substringBefore(":") + ":" + routeKey.substringAfter(":").substringBefore(":"))); if (t.type != "series") MainScopeHolder.scope.launch { val id = runCatching { Catalog.imdbFor(t) }.getOrDefault(""); if (id.isNotEmpty()) Sources.note(id, t.name, t.year); if (id.isNotEmpty()) Sources.prepare("movie", id) }; delay(700) }
        if (trailer == null) trailer = Trailers.urlFor(t)
    }
    DisposableEffect(Unit) { onDispose { if (actions) Preview.actions = false } }
    val grow by animateDpAsState(if (open) h * 16f / 9f else 144.dp, tween(220), label = "open")
    val w = if (wide) 290.dp else grow   // 290 x 163: exactly a Continue Watching card
    Box(Modifier.bringIntoViewRequester(reveal).onFocusChanged { focused = it.hasFocus; onFocus(it.hasFocus) }.focusGroup().size(w, h)) {
        Press({ if (open) showActions(true) else if (Store.autoplay) Player.open(ctx, t) else Nav.open(t) }, Modifier.fillMaxSize(), tag = tag, onLong = { toggleList(t) }, shape = shape, lift = if (wide) 1.04f else if (open) 1.03f else 1.06f, requester = card, shine = true) { f ->
            Crossfade(open || wide, Modifier.fillMaxSize(), animationSpec = tween(200), label = "art") { big -> Img(if (big) artFor(t).ifEmpty { t.poster } else t.poster, Modifier.fillMaxSize(), shape, if (big) 640 else 360) }
            if (open) trailer?.let { u -> key(u) { TrailerView(u) { trailer = null } } }
            if (open) StreamCheck(t, trailer != null)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (wide) 96.dp else 86.dp).background(Brush.verticalGradient(0f to Color.Transparent, 0.78f to Color(0xEE06080F), 1f to Color(0xFF06080F))))
            if (!f && !open) Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.06f), shape))
            if (tvTag && !open && t.type == "series") Box(Modifier.align(Alignment.TopEnd).padding(7.dp).background(Color(0xE606080F), RoundedCornerShape(6.dp)).border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp).testTag("$tag-tv")) { Mono("TV show", 7.5.sp, Color.White, spacing = 1.2.sp) }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp)) {
                if (wide && logo.isNotEmpty()) AsyncImage(logo, null, Modifier.padding(bottom = 6.dp).size(130.dp, 38.dp).testTag("$tag-logo"), alignment = Alignment.BottomStart, contentScale = ContentScale.Fit, onError = { logo = "" })
                T(t.name, if (open) 15.sp else 13.sp, FontWeight.SemiBold, Txt, lines = if (open) 1 else 2, spacing = (-0.2).sp)
                Mono(listOf(t.year, if (t.type == "series") "Series" else "Movie", if (open && !actions) "OK for options" else "").filter { it.isNotEmpty() }.joinToString(" · "), 7.5.sp, Txt2, Modifier.padding(top = 4.dp), spacing = 1.4.sp)
            }
        }
        if (actions) PreviewActions(t, trailer, card) { showActions(false) }
    }
}

/**
 * V2's tag on an open cover: once the trailer is up it counts how many links exist for the film (or a show's first episode)
 * and says what that means — 1-20 Cam copy, 21-35 Watchable cam copy, 36+ HD copy. Nothing is kept, so each visit checks again.
 */
@Composable
private fun BoxScope.StreamCheck(t: Title, active: Boolean) {
    var count by remember(t.id) { mutableStateOf<Int?>(null) }
    var checking by remember(t.id) { mutableStateOf(false) }
    LaunchedEffect(t.id, active) {
        count = null; checking = false
        if (!active) return@LaunchedEffect
        checking = true
        val imdb = runCatching { Catalog.imdbFor(t) }.getOrDefault("")
        if (imdb.isNotEmpty()) {
            val series = t.type == "series"
            count = runCatching { Net.get("/api/streams/${if (series) "series" else "movie"}/${if (series) "$imdb:1:1" else imdb}", timeoutS = 40).optJSONArray("streams")?.length() ?: 0 }.getOrDefault(0)
        }
        checking = false
    }
    if (!checking && count == null) return
    val n = count
    val (label, bg) = when { n == null -> "Checking stream quality" to Color(0xB8080C12); n >= 36 -> "HD copy" to Color(0xFF15903F); n >= 21 -> "Watchable cam copy" to Color(0xFFC47A06); n >= 1 -> "Cam copy" to Color(0xFFB9401C); else -> "No streams yet" to Color(0xFF3A4356) }
    Row(Modifier.align(Alignment.TopStart).padding(8.dp).background(bg, RoundedCornerShape(7.dp)).padding(horizontal = 8.dp, vertical = 4.dp).testTag("preview-stream-check"), verticalAlignment = Alignment.CenterVertically) {
        Mono(label + if (n != null && n > 0) "  –  $n" else "", 8.sp, Color.White, spacing = 1.2.sp)
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, tag: String, modifier: Modifier, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null, onClick: () -> Unit) {
    Press(onClick, modifier, tag, shape = CircleShape, lift = 1.05f, requester = requester, onFocus = onFocus) { f ->
        Row(Modifier.fillMaxWidth().height(32.dp).background(if (f) BrandHi else Color(0xF0151A2E)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(13.dp), tint = if (f) Ink else Txt); Spacer(Modifier.width(7.dp)); T(label, 12.sp, FontWeight.Bold, if (f) Ink else Txt)
        }
    }
}

/** The same four buttons V2 shows on an open cover. Left / Right or Back puts them away. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PreviewActions(t: Title, trailer: Trailer?, card: FocusRequester, close: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var onLib by remember { mutableStateOf(false) }
    var onDet by remember { mutableStateOf(false) }
    val saved = Store.inList(t.id)
    val leave: () -> Unit = { LastFocus.fr = card; close(); MainScopeHolder.scope.launch { delay(50); runCatching { card.requestFocus() } } }
    LaunchedEffect(Unit) { delay(60); runCatching { first.requestFocus() } }
    BackHandler { leave() }
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color(0x9905070D)).testTag("preview-actions")
        .onPreviewKeyEvent { e ->
            val side = e.key == Key.DirectionLeft || e.key == Key.DirectionRight
            if (!side || (e.key == Key.DirectionLeft && onDet) || (e.key == Key.DirectionRight && onLib)) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyDown) leave()
            true
        }
        .focusProperties { exit = { FocusRequester.Cancel } }.focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        ActionButton("Open Trailer", Lucide.Maximize2, "preview-open-trailer", Modifier.width(208.dp), first) {
            if (trailer != null) { LastFocus.fr = card; close(); Nav.trailer = trailer } else Trailers.open(t) { LastFocus.fr = card; close() }
        }
        if (t.type == "series") ActionButton("Choose Episode", Lucide.ListVideo, "preview-episodes", Modifier.width(208.dp)) { LastFocus.fr = card; close(); Nav.open(t) }
        else ActionButton("Play Movie", Lucide.Play, "preview-play", Modifier.width(208.dp)) { LastFocus.fr = card; close(); Player.open(ctx, t) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(if (saved) "Saved" else "Library", if (saved) Lucide.Check else Lucide.Plus, "preview-library", Modifier.width(100.dp), onFocus = { onLib = it }) { toggleList(t) }
            ActionButton("Details", Lucide.Info, "preview-details", Modifier.width(100.dp), onFocus = { onDet = it }) { LastFocus.fr = card; close(); Nav.open(t) }
        }
    }
}

/** Shown from the moment Trailer is pressed until the trailer is found. Back cancels. */
@Composable
fun TrailerWait() {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { fr.requestFocus() } }
    BackHandler { Nav.trailerWait = false }
    Box(Modifier.fillMaxSize().background(Color(0xE6030510)).focusRequester(fr).focusable().onPreviewKeyEvent { it.key != Key.Back && it.key != Key.Escape }.testTag("trailer-wait"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.CircularProgressIndicator(Modifier.size(34.dp), color = Brand, strokeWidth = 3.dp)
            T("Finding the trailer…", 18.sp, FontWeight.SemiBold, Txt, Modifier.padding(top = 18.dp))
        }
    }
}

/** A trailer on the whole screen. Back closes it. */
@Composable
fun FullTrailer(tr: Trailer) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { fr.requestFocus() } }
    BackHandler { Nav.trailer = null }
    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(fr).focusable().onPreviewKeyEvent { it.key != Key.Back && it.key != Key.Escape }.testTag("trailer-fullscreen")) {
        key(tr) { TrailerView(tr, crop = false, onFail = { Nav.trailer = null; Nav.message = "This trailer couldn't be played just now" }) { Nav.trailer = null } }
        Mono("Trailer  ·  Back to close", 9.sp, Txt2, Modifier.align(Alignment.TopStart).padding(start = pad, top = 28.dp), spacing = 2.sp)
    }
}

/** Turns TMDB's black studio marks white, as V2 does. */
private val INVERT = androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)))

/** A network, studio or box-set tile for the home rows. */
@Composable
fun BrandTile(b: Hub, art: Art?, tag: String, requester: FocusRequester? = null, width: androidx.compose.ui.unit.Dp = 232.dp) {
    val net = b.kind == "networks"
    val shape = RoundedCornerShape(if (net) 20.dp else 14.dp)
    val h = width * 0.5625f
    Press({ Nav.go(Route.BrandR(b)) }, tag = tag, shape = shape, lift = 1.05f, requester = requester) { f ->
        Box(Modifier.size(width, h).background(Brush.linearGradient(listOf(Color(0xFF0B0F1A), Color(0xFF111A2C)))), contentAlignment = Alignment.Center) {
            if (net) AsyncImage("$BASE/networks/${b.slug}.webp", b.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else {
                if (!art?.backdrop.isNullOrEmpty()) AsyncImage(art?.backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.55f)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x2605080F), 0.6f to Color(0x7305080F), 1f to Color(0xD905080F))))
                if (!art?.logo.isNullOrEmpty()) Box(Modifier.align(Alignment.TopStart).padding(start = width * 0.14f, top = h * 0.18f).size(width * 0.72f, h * 0.58f), contentAlignment = Alignment.Center) {
                    if (art?.treatment == "plate") Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f), Color.Transparent))))
                    AsyncImage(art?.logo, b.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = if (art?.treatment == "invert") INVERT else null)
                }
                else T(b.name, 17.sp, FontWeight.ExtraBold, Txt, Modifier.padding(horizontal = 16.dp), lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
                Mono(b.name, 9.sp, Color.White.copy(alpha = 0.75f), Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 10.dp), spacing = 1.8.sp)
                if (!f) Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.08f), shape))
            }
        }
    }
}

/** Box Sets, as V2's top-menu page: every film series, then the studios. */
@Composable
fun BoxSetsScreen() {
    LaunchedEffect(Unit) { HomeData.warm(MainScopeHolder.scope) }
    val art = HomeData.art
    val first = rememberEntryFocus()
    val sets = if (art == null) BOX_SETS else BOX_SETS.filter { !art[it.slug]?.logo.isNullOrEmpty() || !art[it.slug]?.backdrop.isNullOrEmpty() }
    LazyVerticalGrid(GridCells.Fixed(if (Device.phone) 2 else 5), Modifier.fillMaxSize().testTag("boxsets-screen"), contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 10.dp)) { if (Device.phone) { BackChip(); Spacer(Modifier.height(12.dp)) }; Kicker("Browse  /  ${sets.size} collections"); T("Box Sets", 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp) } }
        itemsIndexed(sets, key = { _, b -> "set-" + b.slug }) { i, b -> BoxWithConstraints { BrandTile(b, art?.get(b.slug), "boxset-tile-${b.slug}", if (i == 0) first else null, maxWidth) } }
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Column(Modifier.padding(top = 18.dp)) { Kicker("Browse  /  ${STUDIOS.size} studios"); T("Studios", 28.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp) } }
        itemsIndexed(STUDIOS, key = { _, b -> "studio-" + b.slug }) { _, b -> BoxWithConstraints { BrandTile(b, art?.get(b.slug), "studio-tile-${b.slug}", width = maxWidth) } }
    }
}

/** Everything on one network, studio or box set: TV Shows / Movies tabs and a grid that keeps loading as you go down. */
@Composable
fun BrandScreen(b: Hub) {
    val network = b.kind == "networks"
    var type by rememberSaveable(b.slug) { mutableStateOf(if (network) "tv" else "movie") }
    val items = remember(b.slug, type) { mutableStateListOf<Title>() }
    var page by remember(b.slug, type) { mutableIntStateOf(0) }
    var pages by remember(b.slug, type) { mutableIntStateOf(1) }
    var busy by remember(b.slug, type) { mutableStateOf(false) }
    var failed by remember(b.slug, type) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val more: () -> Unit = {
        if (!busy && page < pages) {
            busy = true; failed = false
            scope.launch {
                runCatching { Tmdb.brand(b, type, page + 1) }.onSuccess { (list, total) -> val have = items.map { it.id }.toHashSet(); items.addAll(list.filter { have.add(it.id) }); page += 1; pages = total }.onFailure { failed = true }
                busy = false
            }
        }
    }
    LaunchedEffect(b.slug, type) { more() }
    val first = rememberEntryFocus()
    Column(Modifier.fillMaxSize().testTag("brand-screen")) {
        Column(Modifier.padding(start = pad, top = 18.dp, bottom = 8.dp)) {
            if (Device.phone) { BackChip(); Spacer(Modifier.height(12.dp)) }
            Kicker(if (network) "Browse  /  By network" else "Browse  /  Studios & box sets"); T(b.name, 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp)
        }
        Row(Modifier.padding(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (network || !b.moviesOnly) Chip("TV Shows", type == "tv", "brand-tab-tv", if (network) first else null) { type = "tv" }
            Chip("Movies", type == "movie", "brand-tab-movie", if (network) null else first) { type = "movie" }
        }
        Spacer(Modifier.height(10.dp))
        when {
            items.isEmpty() && failed -> Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) { T("Couldn't load this right now", 16.sp, FontWeight.SemiBold, Txt2); Spacer(Modifier.height(14.dp)); PillButton("Try again", Lucide.RefreshCw, tag = "retry-button") { more() } }
            items.isEmpty() && !busy && page > 0 -> T("Nothing here right now.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
            items.isEmpty() -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Spinner() }
            else -> LazyVerticalGrid(GridCells.Fixed(if (Device.phone) 3 else 7), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(gap()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(items, key = { _, t -> t.id }) { i, t ->
                    if (i >= items.size - 8) LaunchedEffect(items.size) { more() }
                    BoxWithConstraints { PosterCard(t, "brand-$i", width = maxWidth, onLong = { toggleList(t) }) { Nav.open(t) } }
                }
            }
        }
    }
}

/** An actor's page: photo, a little about them, and everything they've been in. */
@Composable
fun PersonScreen(id: String, name: String) {
    if (Device.phone) { MPerson(id, name); return }
    val l = rememberLoad("person", id) { Tmdb.person(id) }
    val first = rememberEntryFocus(l.value != null)
    Loaded(l, Modifier.padding(top = 80.dp)) { p ->
        Row(Modifier.fillMaxSize().padding(start = pad).testTag("person-screen")) {
            Column(Modifier.width(250.dp).padding(top = 18.dp)) {
                Img(p.photo, Modifier.size(250.dp, 330.dp), RoundedCornerShape(16.dp), 500, Lucide.User)
                Kicker("Cast", Modifier.padding(top = 16.dp)); T(p.name.ifEmpty { name }, 26.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), lines = 2)
                if (p.facts.isNotEmpty()) T(p.facts, 11.5.sp, FontWeight.SemiBold, Txt2, Modifier.padding(top = 6.dp), lines = 2)
                T(p.bio, 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 10.dp), lines = 7)
            }
            LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 34.dp, end = pad, top = 18.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(gap()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                itemsIndexed(p.titles) { i, t -> BoxWithConstraints { PosterCard(t, "person-title-$i", width = maxWidth, requester = if (i == 0) first else null, onLong = { toggleList(t) }) { Nav.open(t) } } }
            }
        }
    }
}

/** Cast lane for the title page, as in V2: round photos, name and part; OK opens the actor. */
@Composable
fun CastLane(t: Title) {
    val l = rememberLoad("cast", t.id) { Tmdb.cast(t) }
    val cast = l.value ?: return
    if (cast.isEmpty()) return
    Column(Modifier.padding(top = 30.dp).testTag("detail-cast-lane")) {
        Row(Modifier.padding(start = pad, bottom = 12.dp), verticalAlignment = Alignment.Bottom) { T("Cast", 20.sp, FontWeight.Bold); Spacer(Modifier.width(10.dp)); Mono("OK to see their films and shows", 8.sp, Brand, Modifier.padding(bottom = 4.dp), spacing = 1.8.sp) }
        LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            itemsIndexed(cast) { i, c ->
                Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Press({ Nav.go(Route.PersonR(c.id, c.name)) }, tag = "cast-$i", shape = CircleShape, lift = 1.08f) { _ -> Img(c.photo, Modifier.size(96.dp), CircleShape, 240, Lucide.User) }
                    T(c.name, 12.sp, FontWeight.Bold, Txt, Modifier.padding(top = 9.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                    T(c.role, 10.5.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 2.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable
fun SimilarLane(t: Title) {
    val l = rememberLoad("similar", t.id) { Tmdb.similar(t) }
    val list = l.value ?: return
    if (list.isEmpty()) return
    Column(Modifier.padding(top = 30.dp).testTag("detail-similar-lane")) {
        Row(Modifier.padding(start = pad, bottom = 12.dp), verticalAlignment = Alignment.Bottom) { T("More Like This", 20.sp, FontWeight.Bold); Spacer(Modifier.width(10.dp)); Mono("Recommended", 8.sp, Brand, Modifier.padding(bottom = 4.dp), spacing = 1.8.sp) }
        LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
            itemsIndexed(list) { i, s -> PosterCard(s, "similar-$i", onLong = { toggleList(s) }) { Nav.open(s) } }
        }
    }
}

/** "Choose Stream": every source for this film or episode, best first. OK plays that one. */
@Composable
fun StreamPicker(m: Meta, ep: Episode?, close: () -> Unit) {
    val ctx = LocalContext.current
    val sid = ep?.id ?: m.t.id
    val l = rememberLoad("streams", sid) { Sources.find(m.t.type, sid, all = true).first }
    val first = rememberEntryFocus(l.value != null)
    BackHandler { close() }
    Box(Modifier.fillMaxSize().background(Color(0xE6030510)).testTag("stream-picker"), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = if (Device.phone) 12.dp else 0.dp).widthIn(max = 760.dp).fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(22.dp)).background(Surface).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(22.dp)).padding(if (Device.phone) 18.dp else 28.dp)) {
            Kicker("Choose stream"); T(if (ep != null) "${m.t.name} · S%02dE%02d".format(ep.season, ep.number) else m.t.name, 24.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp))
            Loaded(l) { list ->
                if (list.isEmpty()) T("No sources found for this yet — try again later.", 14.sp, FontWeight.Normal, Txt3)
                else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                    itemsIndexed(list) { i, s ->
                        Press({ close(); Player.playFrom(ctx, m, ep, list, i) }, Modifier.fillMaxWidth(), "stream-$i", shape = RoundedCornerShape(12.dp), lift = 1.015f, requester = if (i == 0) first else null) { f ->
                            Column(Modifier.fillMaxWidth().background(if (f) Color(0xFF232A52) else Color.White.copy(alpha = 0.05f)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                                T(s.label.lineSequence().firstOrNull { it.isNotBlank() } ?: "Stream", 13.5.sp, FontWeight.Bold)
                                Mono(listOf(s.source, s.quality, s.size, if (s.cached) "Instant" else "").filter { it.isNotEmpty() }.joinToString("  ·  "), 8.5.sp, if (i == 0) Brand else Txt2, Modifier.padding(top = 4.dp), spacing = 1.4.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
