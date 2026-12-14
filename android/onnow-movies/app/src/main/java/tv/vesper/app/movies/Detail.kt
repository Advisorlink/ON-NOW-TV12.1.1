package tv.vesper.app.movies

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*
import kotlinx.coroutines.launch

/** Film or show page: big picture, play / resume, My List, and seasons with their episodes. */
@Composable
fun DetailScreen(seed: Title) {
    val l = rememberLoad(seed.id) { val id = Catalog.imdbFor(seed); Catalog.meta(seed.type, id) }
    val play = rememberEntryFocus(l.value != null)
    val m = l.value
    val t = m?.t ?: seed
    var picking by remember { mutableStateOf<Episode?>(null) }
    var pickOpen by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().testTag("detail-screen")) {
        Img(t.backdrop.ifEmpty { seed.backdrop }, Modifier.fillMaxWidth().height(520.dp), RoundedCornerShape(0.dp), 1280)
        Box(Modifier.fillMaxWidth().height(520.dp).background(Brush.horizontalGradient(0f to Bg, 0.5f to Bg.copy(alpha = 0.7f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.75f to Bg)))
        if (m == null) Box(Modifier.fillMaxSize().padding(top = 200.dp)) { Loaded(l) { } }
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 86.dp, bottom = 40.dp)) {
            item {
                Column(Modifier.padding(horizontal = pad).widthIn(max = 820.dp)) {
                    Kicker(if (t.type == "series") "TV show" else "Movie")
                    if (m.logo.isNotEmpty()) AsyncImage(m.logo, t.name, Modifier.padding(top = 10.dp).height(96.dp).widthIn(max = 420.dp), contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
                    else T(t.name, 42.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), lines = 2, spacing = (-1.2).sp)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (t.rating.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.Star, null, Modifier.size(12.dp), tint = Gold); Spacer(Modifier.width(5.dp)); T(t.rating, 13.sp, FontWeight.Bold) }
                        listOf(t.year, m.runtime, m.genres.take(3).joinToString(" · ")).filter { it.isNotEmpty() }.forEach { T(it, 13.sp, FontWeight.SemiBold, Txt2) }
                    }
                    T(t.synopsis, 14.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 4)
                    if (m.cast.isNotEmpty()) T("Starring " + m.cast.joinToString(", "), 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 10.dp), lines = 1)
                    Spacer(Modifier.height(22.dp))
                    Actions(m, play) { ep -> picking = ep; pickOpen = true }
                }
            }
            if (t.type == "series" && m.episodes.isNotEmpty()) item { Seasons(m) }
            item { CastLane(t.copy(tmdb = t.tmdb.ifEmpty { seed.tmdb })) }
            item { SimilarLane(t.copy(tmdb = t.tmdb.ifEmpty { seed.tmdb })) }
        }
        if (pickOpen && m != null) StreamPicker(m, picking) { pickOpen = false }
    }
}

@Composable
private fun Actions(m: Meta, play: androidx.compose.ui.focus.FocusRequester, choose: (Episode?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val series = m.t.type == "series"
    val resume = Store.resumeFor(m.t.id)
    val nextEp = if (series) resume?.let { r -> m.episodes.firstOrNull { it.id == r.id } } ?: m.episodes.firstOrNull() else null
    val label = when {
        resume != null && series && nextEp != null -> "Resume S%02dE%02d".format(nextEp.season, nextEp.number)
        resume != null && !series -> "Resume"
        series && nextEp != null -> "Play S%02dE%02d".format(nextEp.season, nextEp.number)
        else -> "Play"
    }
    LaunchedEffect(m.t.id, nextEp?.id) { Sources.prepare(m.t.type, nextEp?.id ?: m.t.id) }
    val saved = Store.inList(m.t.id)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        PillButton(label, Lucide.Play, primary = true, tag = "detail-play-button", requester = play) { Player.play(ctx, m, nextEp) }
        PillButton("Choose Stream", Lucide.ListVideo, tag = "detail-choose-stream") { choose(nextEp) }
        PillButton("Trailer", Lucide.Clapperboard, tag = "detail-trailer") { Nav.message = "Finding the trailer…"; scope.launch { val u = Trailers.urlFor(m.t); if (u == null) Nav.message = "No trailer for ${m.t.name} yet" else Nav.trailer = u } }
        PillButton(if (saved) "In My List" else "My List", if (saved) Lucide.Check else Lucide.Plus, tag = "detail-mylist-button") { Store.toggleList(m.t); Nav.message = if (saved) "Removed from My List" else "Added to My List" }
        if (resume != null && !series && resume.durationMs > 0) Mono("${((resume.durationMs - resume.positionMs) / 60000).coerceAtLeast(1)} min left", 9.sp, Brand, spacing = 1.6.sp)
    }
}

@Composable
private fun Seasons(m: Meta) {
    val ctx = LocalContext.current
    val seasons = remember(m) { m.episodes.map { it.season }.distinct() }
    val start = Store.resumeFor(m.t.id)?.let { r -> m.episodes.firstOrNull { it.id == r.id }?.season } ?: seasons.first()
    var season by remember(m) { mutableIntStateOf(start) }
    val eps = m.episodes.filter { it.season == season }
    Column(Modifier.padding(top = 30.dp)) {
        Row(Modifier.padding(start = pad, bottom = 12.dp), verticalAlignment = Alignment.Bottom) { T("Episodes", 20.sp, FontWeight.Bold); Spacer(Modifier.width(10.dp)); Mono("${eps.size} in season $season", 8.sp, Brand, Modifier.padding(bottom = 4.dp), spacing = 1.8.sp) }
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(seasons) { i, s -> Chip("Season $s", s == season, "season-$i") { season = s } }
        }
        Spacer(Modifier.height(14.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) {
            itemsIndexed(eps, key = { _, e -> e.id }) { i, e ->
                val r = Store.cw.firstOrNull { it.id == e.id }
                Column(Modifier.width(250.dp)) {
                    WideCard("${e.number}. ${e.name}", "", e.thumb.ifEmpty { m.t.backdrop }, r?.progress ?: 0f, "episode-$i", width = 250.dp, onFocus = { f -> if (f) Sources.prepareSoon(m.t.type, e.id) }) { Player.play(ctx, m, e) }
                    T(e.overview, 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 4.dp), lines = 2)
                }
            }
        }
    }
}
