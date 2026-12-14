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
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the bottom lane has focused: the hero above swaps to it, exactly as V2's title page. */
private sealed interface Sel { object None : Sel; class Actor(val c: CastMember) : Sel; class Film(val t: Title) : Sel }

private val Cyan = Color(0xFF19B8FF)
private val GRAY = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** Title page, V2 layout: full picture, hero top-left, Cast / their work / Just like this lane along the bottom. */
@Composable
fun DetailScreen(seed: Title) {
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
    var season by remember(m) { mutableIntStateOf(Store.resumeFor(t.id)?.let { r -> m?.episodes?.firstOrNull { it.id == r.id }?.season } ?: seasons.firstOrNull() ?: 1) }
    val pic = (sel as? Sel.Film)?.t?.backdrop?.takeIf { it.isNotEmpty() } ?: t.backdrop.ifEmpty { seed.backdrop }
    Box(Modifier.fillMaxSize().testTag("detail-screen")) {
        Crossfade(pic, animationSpec = tween(450), label = "backdrop") { u -> Img(u, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 1280) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg.copy(alpha = 0.9f), 0.4f to Bg.copy(alpha = 0.5f), 0.72f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Bg)))
        if (m == null) Box(Modifier.fillMaxSize().padding(top = 200.dp)) { Loaded(l) { } }
        else Column(Modifier.fillMaxSize().padding(top = 66.dp, bottom = 10.dp)) {
            Hero(t, m, sel, play, seasons, season, seasonReq, { epMode = it }, { season = it }) { ep -> picking = ep; pickOpen = true }
            Spacer(Modifier.weight(1f))
            if (series && epMode) Episodes(m, season, epFirst, seasonReq) { ep -> picking = ep; pickOpen = true }
            else Lane(t, play) { sel = it }
        }
        if (pickOpen && m != null) StreamPicker(m, picking) { pickOpen = false }
    }
}

@Composable
private fun Hero(t: Title, m: Meta, sel: Sel, play: FocusRequester, seasons: List<Int>, season: Int, seasonReq: FocusRequester, epMode: (Boolean) -> Unit, pickSeason: (Int) -> Unit, choose: (Episode?) -> Unit) {
    val film = (sel as? Sel.Film)?.t
    val actor = (sel as? Sel.Actor)?.c
    Column(Modifier.padding(horizontal = pad).testTag("detail-hero")) {
        val kind = when { film != null -> if (film.type == "series") "TV" else "MOVIE"; t.type == "series" -> "SERIES"; else -> "MOVIE" }
        Mono("$kind  ·  ${t.id.uppercase()}", 8.5.sp, Cyan, spacing = 3.2.sp)
        T(film?.name ?: actor?.name ?: t.name, 40.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp).widthIn(max = 620.dp).testTag("detail-title"), spacing = (-1.6).sp)
        when {
            film != null -> {
                MetaLine(film.year, "", film.rating, "")
                Blurb(film.synopsis)
                OkHint("Open ${film.name}", "detail-ok-open")
            }
            actor != null -> ActorHero(actor)
            else -> {
                MetaLine(t.year, m.runtime, t.rating, m.genres.take(3).joinToString(" · "))
                Blurb(t.synopsis)
                Actions(m, play, seasons, season, seasonReq, epMode, pickSeason, choose)
            }
        }
    }
}

@Composable
private fun ActorHero(c: CastMember) {
    val p = rememberLoad("person", c.id) { Tmdb.person(c.id) }.value
    if (c.role.isNotEmpty()) Mono("AS ${c.role}", 8.5.sp, Cyan, Modifier.padding(top = 4.dp), spacing = 2.4.sp)
    val facts = listOfNotNull(p?.age?.takeIf { it.isNotEmpty() }?.let { "$it years old" }, p?.place?.takeIf { it.isNotEmpty() })
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        facts.forEachIndexed { i, f -> if (i > 0) T("  •  ", 12.sp, FontWeight.Normal, Txt3); T(f, 12.5.sp, FontWeight.Normal, Txt2) }
    }
    Blurb(p?.bio ?: "", top = 8.dp)
    OkHint("See ${c.name.substringBefore(' ')}'s filmography", "detail-ok-filmography")
}

@Composable
private fun MetaLine(year: String, runtime: String, rating: String, genres: String) {
    val parts = listOf(year to Cyan, runtime to Txt2, (if (rating.isNotEmpty()) "★ $rating" else "") to Txt2, genres to Txt2).filter { it.first.isNotEmpty() }
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        parts.forEachIndexed { i, (text, color) -> if (i > 0) T("  •  ", 12.sp, FontWeight.Normal, Txt3); T(text, 14.sp, FontWeight.Normal, color) }
    }
}

@Composable
private fun Blurb(text: String, top: androidx.compose.ui.unit.Dp = 14.dp) =
    T(text, 12.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = top).widthIn(max = 340.dp).heightIn(min = 34.dp), lines = 2)

@Composable
private fun OkHint(text: String, tag: String) {
    Row(Modifier.padding(top = 18.dp).testTag(tag).clip(CircleShape).background(Color(0xB30B1120)).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape).padding(start = 8.dp, end = 16.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).background(Cyan.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) { T("OK", 8.sp, FontWeight.Bold, Cyan) }
        Spacer(Modifier.width(10.dp))
        Column { Mono("PRESS OK", 6.sp, Txt3, spacing = 1.8.sp); T(text, 12.sp, FontWeight.Bold, Txt) }
    }
}

/** V2's pill buttons: blue Autoplay, dark outlined, blue-tinted Trailer, season chips. */
@Composable
private fun VPill(label: String, icon: ImageVector? = null, style: Int = 0, tag: String, requester: FocusRequester? = null, extra: String = "", onFocus: () -> Unit = {}, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.05f, requester = requester, onFocus = { if (it) onFocus() }) { f ->
        val bg = when (style) { 1 -> Cyan; 2 -> Cyan.copy(alpha = if (f) 0.32f else 0.16f); 3 -> Color(0xFF1C3B2A).copy(alpha = 0.9f); else -> Color(0xFF0F1424).copy(alpha = if (f) 0.95f else 0.6f) }
        val fg = when (style) { 1 -> Color(0xFF04121F); 2 -> Color(0xFF8FDBFF); 3 -> Color(0xFF7BF0A8); else -> Txt }
        val line = when (style) { 1 -> Color.Transparent; 2 -> Cyan.copy(alpha = 0.35f); 3 -> Color(0xFF34D27B).copy(alpha = 0.4f); else -> Color.White.copy(alpha = 0.16f) }
        Row(Modifier.height(36.dp).background(bg).border(1.dp, line, CircleShape).padding(horizontal = if (style == 1) 20.dp else 15.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(13.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
            T(label, 12.5.sp, FontWeight.Bold, fg)
            if (extra.isNotEmpty()) Mono(extra, 7.5.sp, Txt3, Modifier.padding(start = 8.dp), spacing = 1.sp)
        }
    }
}

@Composable
private fun Actions(m: Meta, play: FocusRequester, seasons: List<Int>, season: Int, seasonReq: FocusRequester, epMode: (Boolean) -> Unit, pickSeason: (Int) -> Unit, choose: (Episode?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val series = m.t.type == "series"
    val resume = Store.resumeFor(m.t.id)
    val nextEp = if (series) resume?.let { r -> m.episodes.firstOrNull { it.id == r.id } } ?: m.episodes.firstOrNull() else null
    val label = when {
        resume != null && series && nextEp != null -> "Resume S%02dE%02d".format(nextEp.season, nextEp.number)
        resume != null && !series -> "Resume"
        series && nextEp != null -> "Play S%02dE%02d".format(nextEp.season, nextEp.number)
        else -> "Autoplay"
    }
    LaunchedEffect(m.t.id, nextEp?.id) { Sources.prepare(m.t.type, nextEp?.id ?: m.t.id) }
    val saved = Store.inList(m.t.id)
    LazyRow(Modifier.padding(top = 20.dp), contentPadding = PaddingValues(end = pad, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        item { VPill(label, Lucide.Play, 1, "detail-play-button", play, onFocus = { epMode(false) }) { Player.play(ctx, m, nextEp) } }
        if (!series) item { VPill("Swap stream", null, 0, "detail-choose-stream") { choose(null) } }
        item { VPill("Trailer", Lucide.Clapperboard, 2, "detail-trailer", onFocus = { epMode(false) }) { Nav.message = "Finding the trailer…"; scope.launch { val u = Trailers.urlFor(m.t); if (u == null) Nav.message = "No trailer for ${m.t.name} yet" else Nav.trailer = u } } }
        item { VPill(if (saved) "In Library" else "Add to Library", if (saved) Lucide.Check else Lucide.Bookmark, 0, "detail-mylist-button", onFocus = { epMode(false) }) { Store.toggleList(m.t); Nav.message = if (saved) "Removed from My List" else "Added to My List" } }
        if (series) itemsIndexed(seasons) { i, s -> SeasonPill(s, s == season, "season-$i", if (s == season) seasonReq else null, { pickSeason(s); epMode(true) }) { pickSeason(s) } }
        if (resume != null && !series && resume.durationMs > 0) item { Mono("${((resume.durationMs - resume.positionMs) / 60000).coerceAtLeast(1)} min left", 9.sp, Brand, spacing = 1.6.sp) }
    }
}

@Composable
private fun SeasonPill(s: Int, on: Boolean, tag: String, requester: FocusRequester?, focus: () -> Unit, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.05f, requester = requester, onFocus = { if (it) focus() }) { f ->
        Box(Modifier.height(36.dp).background(if (on) Cyan.copy(alpha = 0.22f) else Color(0xFF0F1424).copy(alpha = if (f) 0.95f else 0.55f)).border(1.dp, if (on) Cyan else Color.White.copy(alpha = 0.14f), CircleShape).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            T("Season $s", 12.5.sp, FontWeight.SemiBold, if (on) Txt else Txt2)
        }
    }
}

@Composable
private fun Episodes(m: Meta, season: Int, first: FocusRequester, up: FocusRequester, choose: (Episode) -> Unit) {
    val ctx = LocalContext.current
    val eps = m.episodes.filter { it.season == season }
    Column(Modifier.padding(top = 8.dp).testTag("detail-episodes").onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) { runCatching { up.requestFocus() }; true } else false }) {
        Row(Modifier.padding(start = pad, bottom = 10.dp), verticalAlignment = Alignment.Bottom) { T("Season $season", 15.sp, FontWeight.Bold); Mono("${eps.size} episodes  ·  hold OK for streams", 7.sp, Txt3, Modifier.padding(start = 10.dp, bottom = 2.dp), spacing = 2.sp) }
        key(season) {
            LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(eps, key = { _, e -> e.id }) { i, e ->
                    val r = Store.cw.firstOrNull { it.id == e.id }
                    Column(Modifier.width(210.dp)) {
                        WideCard("${e.number}. ${e.name}", "", e.thumb.ifEmpty { m.t.backdrop }, r?.progress ?: 0f, "episode-$i", width = 210.dp, requester = if (i == 0) first else null, onFocus = { f -> if (f) Sources.prepareSoon(m.t.type, e.id) }, onLong = { choose(e) }) { Player.play(ctx, m, e) }
                        T(e.overview, 10.5.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 3.dp), lines = 2)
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
        Modifier.fillMaxWidth().padding(top = 8.dp).testTag("cast-row")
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
        Row(Modifier.fillMaxWidth().padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
            T(when (view) { "films" -> "${actor?.name}'s work"; "similar" -> "Just like this"; else -> "Cast" }, 15.sp, FontWeight.Bold, modifier = Modifier.testTag("cast-row-title"))
            Mono(when (view) { "films" -> if (films == null) "loading…" else "${films.size} titles"; "similar" -> "${similar.size} titles"; else -> "${cast.size} actors" }, 7.sp, Txt3, Modifier.padding(start = 10.dp, top = 3.dp), spacing = 2.2.sp)
            Spacer(Modifier.weight(1f))
            if (similar.isNotEmpty() && cast.isNotEmpty()) Level(view == "similar")
        }
        key(view, actor?.id) {
            LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
        Box(Modifier.size(18.dp).background(Cyan.copy(alpha = 0.18f), RoundedCornerShape(5.dp)).border(1.dp, Cyan.copy(alpha = 0.35f), RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
            Icon(if (similar) Lucide.ArrowUp else Lucide.ArrowDown, null, Modifier.size(11.dp), tint = Color(0xFF8FDBFF))
        }
        T(if (similar) "Back to Cast" else "Just like this", 11.5.sp, FontWeight.SemiBold, Txt, Modifier.padding(start = 8.dp, end = 14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            listOf(!similar, similar).forEach { on -> Box(Modifier.size(if (on) 7.dp else 5.dp).background(if (on) Cyan else Color.White.copy(alpha = 0.32f), CircleShape)) }
        }
    }
}

private val CARD_W = 116.dp

@Composable
private fun LaneActor(c: CastMember, tag: String, requester: FocusRequester?, focus: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Press(onClick, Modifier.width(CARD_W), tag = tag, shape = shape, lift = 1.05f, requester = requester, onFocus = { if (it) focus() }) { f ->
        Box(Modifier.size(CARD_W, CARD_W * 1.5f).background(Elev), contentAlignment = Alignment.Center) {
            T(c.name.take(1).uppercase(), 40.sp, FontWeight.Bold, Brand.copy(alpha = 0.18f))
            if (c.photo.isNotEmpty()) AsyncImage(c.photo, c.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = if (f) null else GRAY)
        }
        CardFoot(c.name, if (c.role.isNotEmpty()) "AS ${c.role}" else "", f, shape)
    }
}

@Composable
private fun LaneTitle(t: Title, tag: String, requester: FocusRequester?, focus: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Press(onClick, Modifier.width(CARD_W), tag = tag, shape = shape, lift = 1.05f, requester = requester, onFocus = { if (it) focus() }, onLong = { toggleList(t) }) { f ->
        Img(t.poster, Modifier.size(CARD_W, CARD_W * 1.5f), RoundedCornerShape(0.dp), 300)
        CardFoot(t.name, listOf(if (t.type == "series") "TV" else "MOVIE", t.year).filter { it.isNotEmpty() }.joinToString(" · "), f, shape)
    }
}

@Composable
private fun BoxScope.CardFoot(name: String, sub: String, f: Boolean, shape: RoundedCornerShape) {
    Box(Modifier.align(Alignment.BottomStart).width(CARD_W).height(CARD_W * 0.6f).background(Brush.verticalGradient(0f to Color.Transparent, 0.78f to Color(0xED06080F), 1f to Color(0xFF06080F))))
    if (!f) Box(Modifier.size(CARD_W, CARD_W * 1.5f).border(1.dp, Color.White.copy(alpha = 0.05f), shape))
    Column(Modifier.align(Alignment.BottomStart).width(CARD_W).padding(horizontal = 9.dp, vertical = 9.dp)) {
        T(name, 12.sp, FontWeight.SemiBold, Txt, spacing = (-0.15).sp)
        if (sub.isNotEmpty()) Mono(sub, 7.sp, Txt2, Modifier.padding(top = 2.dp), spacing = 1.2.sp)
    }
}
