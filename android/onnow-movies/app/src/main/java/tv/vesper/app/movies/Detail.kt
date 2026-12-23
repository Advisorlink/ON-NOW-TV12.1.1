package tv.vesper.app.movies

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the bottom lane has focused: the hero above swaps to it, exactly as V2's title page. */
private sealed interface Sel { object None : Sel; class Actor(val c: CastMember) : Sel; class Film(val t: Title) : Sel }

// V2's own colours and measurements (its page is drawn 1280 wide on a TV, the same canvas as this app).
private val Cyan = Color(0xFF5DC8FF)
private val CyanHi = Color(0xFF8DE0FF)
private val Dim = Color(0xFF9BA8C2)
private val Faint = Color(0xFF5B6580)
private val Ink0 = Color(0xFF06080F)
private val EDGE = 80.dp
private val CARD_W = 120.dp
private val GRAY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Title page, V2 layout: full picture, hero top-left, Cast / their work / Just like this lane along the bottom. */
@Composable
fun DetailScreen(seed: Title) {
    if (Device.phone) { MDetail(seed); return }
    val l = rememberLoad(seed.id) { val id = Catalog.imdbFor(seed); Catalog.meta(seed.type, id) }
    val play = rememberEntryFocus(l.value != null)
    val m = l.value
    val t = (m?.t ?: seed).let { it.copy(tmdb = it.tmdb.ifEmpty { seed.tmdb }) }
    var picking by remember { mutableStateOf<Episode?>(null) }
    var pickOpen by remember { mutableStateOf(false) }
    var sel by remember(seed.id) { mutableStateOf<Sel>(Sel.None) }
    val epFirst = remember { FocusRequester() }
    val seasonReq = remember { FocusRequester() }
    var epMode by remember(seed.id) { mutableStateOf(false) }
    val series = t.type == "series" && !m?.episodes.isNullOrEmpty()
    val seasons = remember(m) { m?.episodes?.map { it.season }?.distinct().orEmpty() }
    val ctx0 = LocalContext.current
    var season by remember(m) { mutableIntStateOf(m?.let { upNext(ctx0, it) }?.season ?: seasons.firstOrNull() ?: 1) }
    val pic = (sel as? Sel.Film)?.t?.backdrop?.takeIf { it.isNotEmpty() } ?: t.backdrop.ifEmpty { seed.backdrop }
    Box(Modifier.fillMaxSize().testTag("detail-screen")) {
        Crossfade(pic, animationSpec = tween(450), label = "backdrop") { u -> Img(u, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 1280) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink0.copy(alpha = 0.92f), 0.35f to Ink0.copy(alpha = 0.6f), 0.55f to Ink0.copy(alpha = 0.2f), 0.75f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 0.85f to Ink0.copy(alpha = 0.7f), 1f to Ink0.copy(alpha = 0.92f))))
        Column(Modifier.fillMaxSize().padding(top = 40.dp, bottom = 32.dp)) {
            Row(Modifier.padding(start = EDGE, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TopPill("Back", Lucide.ArrowLeft, "back-button") { Nav.back() }
                TopPill("Home", Lucide.House, "home-button") { Nav.tab("home") }
            }
            if (m == null) Box(Modifier.fillMaxWidth().padding(top = 120.dp)) { Loaded(l) { } }
            else {
                Hero(t, m, sel, play, seasons, season, seasonReq, { epMode = it }, { season = it }) { ep -> picking = ep; pickOpen = true }
                Spacer(Modifier.weight(1f))
                if (series && epMode) Episodes(m, season, epFirst, seasonReq) { ep -> picking = ep; pickOpen = true }
                else Lane(t, play) { sel = it }
            }
        }
        if (pickOpen && m != null) StreamPicker(m, picking) { pickOpen = false }
    }
}

@Composable
private fun TopPill(label: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.04f) { f ->
        Row(Modifier.height(44.dp).background(Color(0xFF111827).copy(alpha = if (f) 0.95f else 0.6f)).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = Dim); Spacer(Modifier.width(8.dp))
            Mono(label, 13.sp, Dim, spacing = 2.3.sp)
        }
    }
}

@Composable
private fun Hero(t: Title, m: Meta, sel: Sel, play: FocusRequester, seasons: List<Int>, season: Int, seasonReq: FocusRequester, epMode: (Boolean) -> Unit, pickSeason: (Int) -> Unit, choose: (Episode?) -> Unit) {
    val film = (sel as? Sel.Film)?.t
    val actor = (sel as? Sel.Actor)?.c
    Column(Modifier.testTag("detail-hero")) {
        Column(Modifier.padding(horizontal = EDGE)) {
            val kind = when { film != null -> if (film.type == "series") "TV" else "MOVIE"; t.type == "series" -> "SERIES"; else -> "MOVIE" }
            Mono("$kind · ${t.id.uppercase()}", 13.sp, Cyan, Modifier.padding(bottom = 12.dp), spacing = 4.2.sp)
            val name = film?.name ?: actor?.name ?: t.name
            val big = name.length <= 24
            T(name, if (big) 59.sp else 44.sp, FontWeight.SemiBold, modifier = Modifier.widthIn(max = 870.dp).testTag("detail-title"), lines = if (big) 1 else 2, spacing = if (big) (-2.06).sp else (-1.5).sp, lh = 1.05f)
            when {
                film != null -> { MetaLine(film.year, "", film.rating, ""); Blurb(film.synopsis, 16.sp) }
                actor != null -> ActorHero(actor)
                else -> { MetaLine(t.year, m.runtime, t.rating, m.genres.take(3).joinToString(" · ")); Blurb(t.synopsis, 17.sp) }
            }
            if (film != null) OkHint("Open ${film.name}", "detail-ok-open")
            if (actor != null) OkHint("See ${actor.name.substringBefore(' ')}'s filmography", "detail-ok-filmography")
        }
        if (film == null && actor == null) Actions(m, play, seasons, season, seasonReq, epMode, pickSeason, choose)
    }
}

@Composable
private fun ActorHero(c: CastMember) {
    val p = rememberLoad("person", c.id) { Tmdb.person(c.id) }.value
    Mono(if (c.role.isNotEmpty()) "AS ${c.role}" else "CAST", 14.sp, Cyan, Modifier.padding(top = 8.dp), spacing = 2.5.sp)
    val facts = listOfNotNull(p?.age?.takeIf { it.isNotEmpty() }?.let { "$it years old" }, p?.place?.takeIf { it.isNotEmpty() })
    if (facts.isNotEmpty()) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        facts.forEachIndexed { i, f -> if (i > 0) Dot(); T(f, 16.sp, FontWeight.Normal, Dim) }
    }
    Blurb(p?.bio?.ifEmpty { null } ?: "Loading biography…", 16.sp, 16.dp)
}

@Composable
private fun Dot() = Box(Modifier.padding(horizontal = 12.dp).size(4.dp).background(Faint, CircleShape))

@Composable
private fun MetaLine(year: String, runtime: String, rating: String, genres: String) {
    val parts = listOf(year to Cyan, runtime to Dim, (if (rating.isNotEmpty()) "★ $rating" else "") to Dim, genres to Dim).filter { it.first.isNotEmpty() }
    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { i, (text, color) -> if (i > 0) Dot(); T(text, 18.sp, FontWeight.Normal, color) }
    }
}

@Composable
private fun Blurb(text: String, size: androidx.compose.ui.unit.TextUnit, top: Dp = 24.dp) {
    if (text.isNotEmpty()) T(text, size, FontWeight.Normal, Dim, Modifier.padding(top = top).widthIn(max = 590.dp), lines = 2, lh = 1.55f)
}

@Composable
private fun OkHint(text: String, tag: String) {
    Row(Modifier.padding(top = 32.dp).testTag(tag).background(Color(0x990D121C), CircleShape).border(1.dp, Cyan.copy(alpha = 0.22f), CircleShape).padding(start = 14.dp, end = 18.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(Cyan.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) { T("OK", 13.sp, FontWeight.Bold, CyanHi) }
        Spacer(Modifier.width(12.dp))
        Column { Mono("PRESS OK", 10.sp, CyanHi, spacing = 2.2.sp); T(text, 15.sp, FontWeight.SemiBold, Txt) }
    }
}

/** V2's pill buttons. style: 1 blue call to action, 2 blue-tinted (Trailer), 0 dark outlined. size: 0 main (51), 1 secondary (44), 2 compact (38). */
@Composable
private fun VPill(label: String, icon: ImageVector? = null, style: Int = 0, size: Int = 1, tag: String, requester: FocusRequester? = null, on: Boolean = false, count: Int? = null, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.04f, requester = requester, onFocus = { if (it) onFocus() }) { f ->
        // Season buttons sit on the show's picture, so they are solid and dark with white lettering rather than see-through.
        val bg = when { style == 1 || on -> Cyan; style == 2 -> Cyan.copy(alpha = if (f) 0.3f else 0.16f); size == 2 -> if (f) Color.White else Color(0xF00B1020); else -> Color.White.copy(alpha = if (f) 0.2f else 0.10f) }
        val fg = when { style == 1 || on -> Ink0; style == 2 -> CyanHi; size == 2 -> if (f) Ink0 else Txt; else -> Txt }
        val line = when { style == 1 || on -> Color.Transparent; style == 2 -> Cyan.copy(alpha = 0.32f); size == 2 -> Color.White.copy(alpha = 0.38f); else -> Color.White.copy(alpha = 0.18f) }
        val h = when (size) { 0 -> 51.dp; 1 -> 44.dp; else -> 38.dp }
        val left = when { size == 0 && style == 1 -> 24.dp; size == 0 -> 22.dp; else -> 18.dp }
        val right = when { size == 0 && style == 1 -> 28.dp; size == 2 -> 18.dp; else -> 22.dp }
        Row(Modifier.height(h).background(bg).border(1.dp, line, CircleShape).padding(start = left, end = right), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(when (size) { 0 -> 18.dp; 1 -> 16.dp; else -> 14.dp }), tint = fg); Spacer(Modifier.width(if (size == 0) 10.dp else 8.dp)) }
            T(label, when { size == 0 && style == 1 -> 15.sp; size == 0 -> 14.sp; else -> 13.sp }, FontWeight.SemiBold, fg)
            if (count != null) Mono("($count)", 11.sp, Dim, Modifier.padding(start = 8.dp).testTag("$tag-count"), spacing = 1.sp)
        }
    }
}

@Composable
private fun Actions(m: Meta, play: FocusRequester, seasons: List<Int>, season: Int, seasonReq: FocusRequester, epMode: (Boolean) -> Unit, pickSeason: (Int) -> Unit, choose: (Episode?) -> Unit) {
    val ctx = LocalContext.current
    val series = m.t.type == "series"
    val count = if (series) null else rememberLoad("count", m.t.id) { Sources.find("movie", m.t.id, all = true).first.size }.value
    val resume = Store.resumeFor(m.t.id)
    val nextEp = if (series) upNext(ctx, m) else null
    val label = when {
        resume != null && series && nextEp != null -> "Resume S%02dE%02d".format(nextEp.season, nextEp.number)
        resume != null && !series -> "Resume"
        series && nextEp != null -> "Play S%02dE%02d".format(nextEp.season, nextEp.number)
        else -> "Autoplay"
    }
    LaunchedEffect(m.t.id, nextEp?.id) { Sources.prepare(m.t.type, nextEp?.id ?: m.t.id) }
    val saved = Store.inList(m.t.id)
    val side = if (series) 2 else 1
    LazyRow(Modifier.padding(top = 22.dp), contentPadding = PaddingValues(start = EDGE, end = EDGE, top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        item { VPill(label, Lucide.Play, 1, 0, "detail-play-button", play, onFocus = { epMode(false) }) { Player.play(ctx, m, nextEp) } }
        if (!series) item { VPill("Swap stream", null, 0, 0, "detail-choose-stream", count = count) { choose(null) } }
        item { VPill("Trailer", Lucide.Film, 2, side, "detail-trailer", onFocus = { epMode(false) }) { Trailers.open(m.t) } }
        item { VPill(if (saved) "In Library" else "Add to Library", if (saved) Lucide.Check else Lucide.Bookmark, if (saved) 2 else 0, side, "detail-mylist-button", onFocus = { epMode(false) }) { Store.toggleList(m.t); Nav.message = if (saved) "Removed from My List" else "Added to My List" } }
        if (series) item { Store.isFollowing(m.t.id).let { fol -> VPill(if (fol) "Following" else "Follow", if (fol) Lucide.BellRing else Lucide.Bell, if (fol) 2 else 0, side, "detail-follow", onFocus = { epMode(false) }) { toggleFollow(ctx, m.t) } } }
        if (series) itemsIndexed(seasons) { i, s -> VPill(if (s == 0) "Specials" else "Season $s", null, 0, 2, "season-$i", if (s == season) seasonReq else null, on = s == season, onFocus = { pickSeason(s); epMode(true) }) { pickSeason(s) } }
        if (!series) item { DirectNote(Sources.why(m.t.id)) }
        if (resume != null && !series && resume.durationMs > 0) item { Mono("${((resume.durationMs - resume.positionMs) / 60000).coerceAtLeast(1)} min left", 11.sp, CyanHi, spacing = 1.6.sp) }
    }
}

/** The episode Play goes to: the one being watched, otherwise the one after the last finished, otherwise the first. */
internal fun upNext(ctx: android.content.Context, m: Meta): Episode? {
    Store.resumeFor(m.t.id)?.let { r -> m.episodes.firstOrNull { it.id == r.id } }?.let { return it }
    val last = m.episodes.indexOfLast { Store.isWatched(it.id) || EpisodeQueue.fraction(ctx, it.id) >= 0.92f }
    return m.episodes.getOrNull(last + 1) ?: m.episodes.firstOrNull()
}

/** Says plainly whether this film or episode is on the subscriber's own ON NOW line. */
@Composable
private fun DirectNote(why: String, modifier: Modifier = Modifier) {
    when (why) {
        "found" -> Mono("ON NOW Direct ready", 10.sp, Color(0xFF6EE7A8), modifier.testTag("direct-note"), spacing = 1.8.sp)
        "not on the line" -> Mono("Not on your ON NOW line · other sources", 10.sp, Faint, modifier.testTag("direct-note"), spacing = 1.8.sp)
    }
}

@Composable
private fun Episodes(m: Meta, season: Int, first: FocusRequester, up: FocusRequester, choose: (Episode) -> Unit) {
    val ctx = LocalContext.current
    val eps = m.episodes.filter { it.season == season }
    var cur by remember(season) { mutableStateOf("") }
    // Read again each time the player closes, so what was just watched is marked straight away.
    val seen = remember(m.t.id, season, Nav.paused, Nav.launch == null, Store.cw.size) { eps.associate { it.id to EpisodeQueue.fraction(ctx, it.id) } }
    Column(Modifier.testTag("detail-episodes").onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) { runCatching { up.requestFocus() }; true } else false }) {
        Row(Modifier.padding(start = EDGE, bottom = 10.dp), verticalAlignment = Alignment.Bottom) { T(if (season == 0) "Specials" else "Season $season", 18.sp, FontWeight.SemiBold, spacing = (-0.36).sp); Mono("${eps.size} episodes", 10.sp, Faint, Modifier.padding(start = 12.dp, bottom = 2.dp), spacing = 2.2.sp); DirectNote(Sources.why(cur), Modifier.padding(start = 16.dp, bottom = 2.dp)) }
        key(season) {
            LazyRow(contentPadding = PaddingValues(start = EDGE, end = EDGE, top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(eps, key = { _, e -> e.id }) { i, e ->
                    val r = Store.cw.firstOrNull { it.id == e.id }
                    val frac = if (Store.isWatched(e.id)) 1f else maxOf(seen[e.id] ?: 0f, r?.progress ?: 0f)
                    val badge = when { frac >= 0.92f -> "WATCHED" to Color(0xFF22C55E); frac > 0.02f -> "CONTINUE" to Color(0xFFFFB74A); else -> null }
                    Column(Modifier.width(230.dp)) {
                        WideCard("${e.number}. ${e.name}", "", e.thumb.ifEmpty { m.t.backdrop }, if (frac >= 0.92f) 0f else frac, "episode-$i", width = 230.dp, badge = badge, requester = if (i == 0) first else null, onFocus = { f -> if (f) { cur = e.id; Sources.prepareSoon(m.t.type, e.id) } }, onLong = { choose(e) }) { Player.play(ctx, m, e) }
                        T(e.overview, 12.sp, FontWeight.Normal, Dim, Modifier.padding(top = 4.dp), lines = 2, lh = 1.4f)
                    }
                }
            }
        }
    }
}

/** V2's CastRow: Cast (black-and-white until focused) → OK shows their work → ↓ Just like this → ↑ back to Cast. */
@Composable
private fun Lane(t: Title, up: FocusRequester, onSel: (Sel) -> Unit) {
    val cast = rememberLoad("cast", t.id) { Tmdb.cast(t) }.value.orEmpty()
    val similar = rememberLoad("similar", t.id) { Tmdb.similar(t) }.value.orEmpty()
    var mode by remember(t.id) { mutableStateOf("cast") }
    var actor by remember(t.id) { mutableStateOf<CastMember?>(null) }
    var back by remember(t.id) { mutableStateOf<CastMember?>(null) }
    val films = actor?.let { a -> rememberLoad("person", a.id) { Tmdb.person(a.id) }.value?.titles }
    val view = if (mode == "cast" && cast.isEmpty()) "similar" else mode
    val first = remember { FocusRequester() }
    val actorReq = remember { FocusRequester() }
    var want by remember { mutableIntStateOf(0) }
    val items = when (view) { "films" -> films?.size ?: 0; "similar" -> similar.size; else -> cast.size }
    LaunchedEffect(want, view, items) { if (want > 0 && items > 0) { delay(40); runCatching { if (want == 2) actorReq.requestFocus() else first.requestFocus() }; want = 0 } }
    if (cast.isEmpty() && similar.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().testTag("cast-row")
            .onFocusChanged { if (!it.hasFocus) onSel(Sel.None) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (view != "similar" && similar.isNotEmpty()) { onSel(Sel.None); mode = "similar"; actor = null; want = 1; true } else false
                    Key.DirectionUp -> when (view) {
                        "films" -> { onSel(Sel.None); mode = "cast"; actor = null; want = 2; true }
                        "similar" -> if (cast.isNotEmpty()) { onSel(Sel.None); mode = "cast"; back = null; want = 1; true } else { onSel(Sel.None); runCatching { up.requestFocus() }; true }
                        else -> { onSel(Sel.None); runCatching { up.requestFocus() }; true }
                    }
                    else -> false
                }
            },
    ) {
        Row(Modifier.fillMaxWidth().padding(start = EDGE, end = EDGE, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            T(when (view) { "films" -> "${actor?.name}'s work"; "similar" -> "Just like this"; else -> "Cast" }, 18.sp, FontWeight.SemiBold, modifier = Modifier.testTag("cast-row-title"), spacing = (-0.36).sp)
            Mono(when (view) { "films" -> if (films == null) "loading…" else "${films.size} titles"; "similar" -> "${similar.size} titles"; else -> "${cast.size} actors" }, 10.sp, Faint, Modifier.padding(start = 12.dp, bottom = 2.dp), spacing = 2.2.sp)
            Spacer(Modifier.weight(1f))
            if (similar.isNotEmpty() && cast.isNotEmpty() && view != "films") Level(view == "similar")
        }
        key(view, actor?.id) {
            LazyRow(contentPadding = PaddingValues(start = EDGE, end = EDGE, top = 12.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                when (view) {
                    "films" -> itemsIndexed(films.orEmpty(), key = { _, f -> "f-" + f.id }) { i, f -> LaneTitle(f, "cast-film-$i", if (i == 0) first else null, { onSel(Sel.Film(f)) }) { Nav.open(f) } }
                    "similar" -> itemsIndexed(similar, key = { _, f -> "s-" + f.id }) { i, f -> LaneTitle(f, "cast-similar-$i", if (i == 0) first else null, { onSel(Sel.Film(f)) }) { Nav.open(f) } }
                    else -> itemsIndexed(cast, key = { _, c -> "a-" + c.id }) { i, c ->
                        val req = when { back != null && back?.id == c.id -> actorReq; back == null && i == 0 -> first; else -> null }
                        LaneActor(c, "cast-actor-$i", req, { onSel(Sel.Actor(c)) }) { back = c; onSel(Sel.None); actor = c; mode = "films"; want = 1 }
                    }
                }
            }
        }
    }
}

@Composable
private fun Level(similar: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag("cast-level-indicator")) {
        Box(Modifier.size(26.dp).background(Cyan.copy(alpha = 0.18f), RoundedCornerShape(6.dp)).border(1.dp, Cyan.copy(alpha = 0.35f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Icon(if (similar) Lucide.ArrowUp else Lucide.ArrowDown, null, Modifier.size(16.dp), tint = CyanHi)
        }
        T(if (similar) "Back to Cast" else "Just like this", 15.sp, FontWeight.SemiBold, Txt, Modifier.padding(start = 8.dp, end = 18.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf(!similar, similar).forEach { on -> Box(Modifier.size(if (on) 11.dp else 7.dp).background(if (on) Cyan else Color.White.copy(alpha = 0.32f), CircleShape)) }
        }
    }
}

@Composable
private fun LaneActor(c: CastMember, tag: String, requester: FocusRequester?, focus: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Press(onClick, Modifier.width(CARD_W), tag = tag, shape = shape, lift = 1.05f, requester = requester, onFocus = { if (it) focus() }) { f ->
        Box(Modifier.size(CARD_W, CARD_W * 1.5f).background(Elev), contentAlignment = Alignment.Center) {
            T(c.name.take(1).uppercase(), 64.sp, FontWeight.SemiBold, Cyan.copy(alpha = 0.18f))
            if (c.photo.isNotEmpty()) AsyncImage(c.photo, c.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = if (f) null else GRAY)
        }
        CardFoot(c.name, if (c.role.isNotEmpty()) "AS ${c.role}" else "", f, shape)
    }
}

@Composable
private fun LaneTitle(t: Title, tag: String, requester: FocusRequester?, focus: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Press(onClick, Modifier.width(CARD_W), tag = tag, shape = shape, lift = 1.05f, requester = requester, onFocus = { if (it) focus() }, onLong = { toggleList(t) }) { f ->
        Img(t.poster, Modifier.size(CARD_W, CARD_W * 1.5f), RoundedCornerShape(0.dp), 300)
        CardFoot(t.name, listOf(if (t.type == "series") "TV" else "MOVIE", t.year).filter { it.isNotEmpty() }.joinToString(" · "), f, shape)
    }
}

@Composable
private fun BoxScope.CardFoot(name: String, sub: String, f: Boolean, shape: RoundedCornerShape) {
    Box(Modifier.align(Alignment.BottomStart).width(CARD_W).height(CARD_W * 0.6f).background(Brush.verticalGradient(0f to Color.Transparent, 0.78f to Color(0xED06080F), 1f to Ink0)))
    if (!f) Box(Modifier.size(CARD_W, CARD_W * 1.5f).border(1.dp, Color.White.copy(alpha = 0.05f), shape))
    Column(Modifier.align(Alignment.BottomStart).width(CARD_W).padding(12.dp)) {
        T(name, 12.sp, FontWeight.SemiBold, Txt, spacing = (-0.18).sp, lh = 1.15f)
        if (sub.isNotEmpty()) Mono(sub, 9.sp, Dim, Modifier.padding(top = 4.dp), spacing = 1.4.sp)
    }
}
