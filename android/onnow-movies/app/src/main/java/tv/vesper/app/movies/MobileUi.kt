package tv.vesper.app.movies

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

// The phone version: upright, touch-first, tabs along the bottom. Same data, profiles and player as the TV app.

private val mp = 16.dp
private val M_TABS = listOf("home", "search", "movies", "series", "calendar", "mylist").map { id -> TABS.first { it.id == id } }

/** Two panes: side by side on a TV, stacked on a phone. */
@Composable
fun Panes(content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxSize()) { ms, c ->
        val w = c.maxWidth; val h = c.maxHeight
        val a = if (Device.phone) (h * 0.42f).toInt() else (w * 0.42f).toInt()
        val first = ms[0].measure(if (Device.phone) Constraints.fixed(w, a) else Constraints.fixed(a, h))
        val second = ms.getOrNull(1)?.measure(if (Device.phone) Constraints.fixed(w, h - a) else Constraints.fixed(w - a, h))
        layout(w, h) { first.place(0, 0); second?.place(if (Device.phone) 0 else a, if (Device.phone) a else 0) }
    }
}

@Composable
fun MobileApp() {
    val act = LocalContext.current as? ComponentActivity
    BackHandler { if (Nav.launch != null) Nav.launch = null else if (!Nav.back()) Nav.exitAsk = true }
    // A trailer turns the phone on its side; everything else is upright.
    val wide = Nav.trailer != null
    LaunchedEffect(wide) { act?.requestedOrientation = if (wide) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    Box(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Haze, 0.35f to Color.Transparent)).testTag("mobile-app")) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { Screens() }
            if (!wide) MBottomBar()
        }
        if (Nav.trailerWait) TrailerWait()
        Nav.trailer?.let { FullTrailer(it) }
        Nav.launch?.let { MLaunch(it) }
        if (Nav.account) AccountPanel()
        if (Nav.launch == null && !Nav.paused && !Nav.exitAsk && !Nav.account && !wide && !SpeedTest.open) NewEpisodes()
        SpeedTestDialog()
        if (Nav.exitAsk) ExitAsk()
        Toast()
    }
}

@Composable
private fun MBottomBar() {
    Column(Modifier.fillMaxWidth().background(Color(0xFF080B18)).testTag("mobile-tabs")) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hair))
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            M_TABS.forEach { item ->
                val on = Nav.tab == item.id
                Press({ Nav.tab(item.id) }, Modifier.weight(1f).fillMaxHeight(), "movies-nav-${item.id}", shape = RoundedCornerShape(0.dp), lift = 1f, ring = false) { _ ->
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(Modifier.size(width = 46.dp, height = 26.dp).background(if (on) Brand.copy(alpha = 0.18f) else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) { Icon(item.icon, null, Modifier.size(18.dp), tint = if (on) BrandHi else Txt2) }
                        T(item.label, 10.sp, if (on) FontWeight.Bold else FontWeight.Medium, if (on) BrandHi else Txt2, Modifier.padding(top = 3.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MHead(kicker: String, title: String, back: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(start = mp, end = mp, top = 14.dp, bottom = 8.dp)) {
        if (back) { BackChip(); Spacer(Modifier.height(12.dp)) }
        Kicker(kicker)
        T(title, if (title.length > 18) 24.sp else 30.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), lines = 2, spacing = (-0.9).sp)
    }
}

@Composable
private fun MShelfHead(title: String, kicker: String) {
    Row(Modifier.padding(start = mp, end = mp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        T(title, 19.sp, FontWeight.Bold, spacing = (-0.4).sp); Spacer(Modifier.width(10.dp)); Mono(kicker, 8.sp, Brand, spacing = 1.8.sp)
    }
}

@Composable
private fun MPosters(list: List<Title>, tagp: String, ranked: Boolean = false) {
    LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(list) { n, t ->
            Box {
                PosterCard(t, "$tagp-$n", width = 122.dp, onLong = { toggleList(t) }) { Nav.open(t) }
                if (ranked) Box(Modifier.padding(7.dp).size(28.dp).background(Brush.linearGradient(listOf(Color.White, BrandHi)), RoundedCornerShape(8.dp)).testTag("$tagp-rank-${n + 1}"), contentAlignment = Alignment.Center) { T("${n + 1}", 15.sp, FontWeight.ExtraBold, Ink) }
                else if (t.type == "series") Mono("TV", 7.5.sp, Ink, Modifier.padding(7.dp).background(BrandHi, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp), spacing = 1.2.sp)
            }
        }
    }
}

/** A home row that fills in when its list arrives; nothing is shown for a list that failed or came back empty. */
@Composable
private fun MHomeShelf(title: String, kicker: String, key: String, tagp: String, ranked: Boolean = false) {
    val list = HomeData.lists[key]
    if (HomeData.failed[key] == true || list?.isEmpty() == true) return
    MShelfHead(title, kicker)
    if (list == null) Box(Modifier.fillMaxWidth().height(183.dp), contentAlignment = Alignment.Center) { Spinner() }
    else MPosters(if (ranked) list.take(10) else list.take(30), tagp, ranked)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MHome() {
    val scope = MainScopeHolder.scope
    val trending = rememberLoad("trending") { Catalog.trending() }
    val pid = Store.profile?.id.orEmpty()
    val taste = remember(pid, Store.tasteVersion) { Store.genresOf(pid) }
    val tasteKey = "foryou:$pid:" + taste.first.joinToString(",") + "/" + taste.second.joinToString(",")
    val hasTaste = taste.first.isNotEmpty() || taste.second.isNotEmpty()
    LaunchedEffect(tasteKey) {
        HomeData.warm(scope)
        HomeData.fetch(scope, "top10") { Catalog.top10() }
        if (hasTaste) HomeData.fetch(scope, tasteKey) { Tmdb.forYou(taste.first, taste.second) }
    }
    val art = HomeData.art
    LazyColumn(Modifier.fillMaxSize().testTag("home-screen"), contentPadding = PaddingValues(bottom = 26.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = mp - 4.dp, end = mp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                OtgLogo(78.dp); Spacer(Modifier.weight(1f)); AvatarButton()
            }
        }
        item {
            val list = trending.value.orEmpty().take(6)
            if (list.isEmpty()) Box(Modifier.fillMaxWidth().height(236.dp), contentAlignment = Alignment.Center) { if (trending.failed) PillButton("Try again", Lucide.RefreshCw, tag = "retry-button") { trending.retry() } else Spinner() }
            else {
                val pager = rememberPagerState { list.size }
                HorizontalPager(pager, contentPadding = PaddingValues(horizontal = mp), pageSpacing = 10.dp) { i -> MHero(list[i]) }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
                    list.indices.forEach { n -> Box(Modifier.padding(horizontal = 3.dp).size(if (n == pager.currentPage) 16.dp else 6.dp, 6.dp).background(if (n == pager.currentPage) BrandHi else Color.White.copy(alpha = 0.22f), CircleShape)) }
                }
            }
        }
        item {
            LazyRow(Modifier.padding(top = 14.dp), contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("Box Sets", false, "home-chip-boxsets") { Nav.tab("boxsets") } }
                item { Chip("Anime", false, "home-chip-anime") { Nav.tab("anime") } }
                item { Chip("Movies", false, "home-chip-movies") { Nav.tab("movies") } }
                item { Chip("TV Shows", false, "home-chip-series") { Nav.tab("series") } }
            }
        }
        item { MHomeShelf("Top 10 This Week", "Movies + TV shows", "top10", "top10", ranked = true) }
        if (Store.cw.isNotEmpty()) item {
            MShelfHead("Continue Watching", Store.profile?.name ?: "")
            LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { itemsIndexed(Store.cw.toList()) { n, e -> CwCard(e, n) } }
        }
        if (Calendar.week().isNotEmpty()) item {
            val wk = Calendar.week()
            MShelfHead("Coming Up", "Next 7 days · ${wk.size} new")
            LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { itemsIndexed(wk, key = { _, e -> e.key }) { n, e -> ComingUpCard(e, 118.dp, "comingup-$n", null) } }
        }
        if (hasTaste) item { MHomeShelf("For You", "From your genres", tasteKey, "foryou") }
        item {
            MShelfHead("By Network", "${NETWORKS.size} networks")
            LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { itemsIndexed(NETWORKS) { _, b -> BrandTile(b, art?.get(b.slug), "brand-tile-${b.slug}", width = 172.dp) } }
        }
        SHELVES.forEachIndexed { n, s -> item { MHomeShelf(s.title, s.kicker, HomeData.key(s), "row$n") } }
        item {
            MShelfHead("Studios", "Browse")
            LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { itemsIndexed(STUDIOS) { _, b -> BrandTile(b, art?.get(b.slug), "studio-tile-${b.slug}", width = 172.dp) } }
        }
        item { MHomeShelf("Upcoming Movies", "Next 60 days", "upcoming", "upcoming") }
        Store.customRows().forEach { c -> item(c.id) { LaunchedEffect(c.id) { HomeData.fetch(appScope, c.id) { Tmdb.customRow(c.query) } }; MHomeShelf(c.label, "Your row", c.id, "custom-" + c.id.removePrefix("custom:")) } }
    }
}

@Composable
private fun MHero(t: Title) {
    val ctx = LocalContext.current
    val card = RoundedCornerShape(18.dp)
    val saved = Store.inList(t.id)
    Box(Modifier.fillMaxWidth().height(236.dp).clip(card).background(Surface).border(1.5.dp, Brush.linearGradient(listOf(VioletHi, Brand.copy(alpha = 0.5f))), card).testTag("home-hero")) {
        Img(artFor(t), Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 900)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x330B0A2A), 0.45f to Color(0x990B0A2A), 1f to Color(0xF50B0A2A))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Kicker(if (t.type == "series") "Trending  /  TV show" else "Trending  /  Movie")
            T(t.name, if (t.name.length > 20) 21.sp else 27.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp).testTag("home-hero-title"), lines = 2, spacing = (-0.8).sp, lh = 1.1f)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (t.rating.isNotEmpty()) { Icon(Lucide.Star, null, Modifier.size(12.dp), tint = Gold); Spacer(Modifier.width(5.dp)); T(t.rating, 12.5.sp, FontWeight.Bold); Spacer(Modifier.width(12.dp)) }
                T(t.year, 12.5.sp, FontWeight.SemiBold, Txt2)
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(if (t.type == "series") "Episodes" else "Play", Lucide.Play, tag = "hero-play-button", violet = true) { Player.open(ctx, t) }
                PillButton("Details", Lucide.Info, tag = "hero-details-button") { Nav.open(t) }
                MRound(if (saved) Lucide.Check else Lucide.Plus, "hero-mylist-button") { toggleList(t) }
            }
        }
    }
}

@Composable
private fun MRound(icon: ImageVector, tag: String, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1f, ring = false) { _ ->
        Box(Modifier.size(40.dp).background(Color(0xD1151A2E)).border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(16.dp), tint = Txt) }
    }
}

@Composable
fun MSearch() {
    var q by rememberSaveable { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(450); shown = q.trim() }
    val res = rememberLoad(shown) { if (shown.length < 2) emptyList() else Catalog.search(shown) }
    val keys = LocalSoftwareKeyboardController.current
    Column(Modifier.fillMaxSize().testTag("search-screen")) {
        MHead("Find something to watch", "Search")
        Box(Modifier.padding(horizontal = mp)) { Field(q, { q = it.take(40) }, "Movies and TV shows", "search-input", onDone = { keys?.hide() }) }
        Spacer(Modifier.height(12.dp))
        when {
            shown.length < 2 && Store.recents.isNotEmpty() -> { Kicker("Recent searches", Modifier.padding(start = mp, bottom = 8.dp)); RecentSearches(null) { q = it } }
            shown.length < 2 -> T("Type a film or show name. Results appear as you type.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 10.dp), lines = 2)
            else -> Loaded(res) { list -> if (list.isEmpty()) T("Nothing found for \"$shown\".", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 10.dp), lines = 2) else TitleGrid(list, "result") { Store.addRecent(shown) } }
        }
    }
}

/** Anime and each box set on a phone: every row on one page, swipe sideways along a row. */
@Composable
fun MRails(tag: String, l: Load<List<Rail>>, title: String) {
    Column(Modifier.fillMaxSize().testTag(tag)) {
        MHead("Browse", title, back = true)
        Loaded(l) { rails ->
            if (rails.isEmpty()) T("Nothing here right now.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 20.dp))
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 26.dp)) {
                itemsIndexed(rails) { i, r -> Column { MShelfHead(r.title, r.kicker); MPosters(r.items.take(40), "rail$i") } }
            }
        }
    }
}

@Composable
fun MPerson(id: String, name: String) {
    val l = rememberLoad("person", id) { Tmdb.person(id) }
    Loaded(l, Modifier.padding(top = 80.dp)) { p ->
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().testTag("person-screen"), contentPadding = PaddingValues(start = mp, end = mp, top = 14.dp, bottom = 26.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    BackChip(); Spacer(Modifier.height(14.dp))
                    Row {
                        Img(p.photo, Modifier.size(112.dp, 150.dp), RoundedCornerShape(14.dp), 400, Lucide.User)
                        Column(Modifier.padding(start = 14.dp)) {
                            Kicker("Cast"); T(p.name.ifEmpty { name }, 22.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), lines = 2)
                            if (p.facts.isNotEmpty()) T(p.facts, 11.5.sp, FontWeight.SemiBold, Txt2, Modifier.padding(top = 6.dp), lines = 2)
                            T(p.bio, 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 8.dp), lines = 5, lh = 1.4f)
                        }
                    }
                    T("Films and shows", 18.sp, FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
                }
            }
            itemsIndexed(p.titles) { i, t -> BoxWithConstraints { PosterCard(t, "person-title-$i", width = maxWidth, onLong = { toggleList(t) }) { Nav.open(t) } } }
        }
    }
}

@Composable
private fun RowScope.MAct(label: String, icon: ImageVector, tag: String, on: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Press(onClick, Modifier.weight(1f), tag, shape = shape, lift = 1f, ring = false) { _ ->
        Column(Modifier.fillMaxWidth().height(58.dp).background(if (on) Brand.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f)).border(1.dp, if (on) Brand.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.14f), shape), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(17.dp), tint = if (on) BrandHi else Txt)
            T(label, 11.sp, FontWeight.SemiBold, if (on) BrandHi else Txt2, Modifier.padding(top = 5.dp))
        }
    }
}

/** A title's page on a phone: picture, the facts, Play, then episodes, cast and more like it down one scrolling page. */
@Composable
fun MDetail(seed: Title) {
    val ctx = LocalContext.current
    val l = rememberLoad(seed.id) { val id = Catalog.imdbFor(seed); Catalog.meta(seed.type, id) }
    val m = l.value
    val t = (m?.t ?: seed).let { it.copy(tmdb = it.tmdb.ifEmpty { seed.tmdb }) }
    var picking by remember { mutableStateOf<Episode?>(null) }
    var pickOpen by remember { mutableStateOf(false) }
    var more by remember(seed.id) { mutableStateOf(false) }
    val series = t.type == "series" && !m?.episodes.isNullOrEmpty()
    val seasons = remember(m) { m?.episodes?.map { it.season }?.distinct().orEmpty() }
    var season by remember(m) { mutableIntStateOf(m?.let { upNext(ctx, it) }?.season ?: seasons.firstOrNull() ?: 1) }
    val eps = if (series) m?.episodes.orEmpty().filter { it.season == season } else emptyList()
    // Read again each time the player closes, so what was just watched is marked straight away.
    val seen = remember(t.id, season, Nav.paused, Nav.launch == null, Store.cw.size) { eps.associate { it.id to EpisodeQueue.fraction(ctx, it.id) } }
    Box(Modifier.fillMaxSize().testTag("detail-screen")) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(250.dp)) {
                    Img(t.backdrop.ifEmpty { seed.backdrop.ifEmpty { artFor(t) } }, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 900)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x66060914), 0.5f to Color.Transparent, 1f to Bg)))
                    Box(Modifier.padding(start = mp, top = 12.dp)) { BackChip() }
                }
            }
            item {
                Column(Modifier.padding(horizontal = mp)) {
                    Kicker(if (t.type == "series") "TV show" else "Movie")
                    T(t.name, if (t.name.length > 22) 24.sp else 30.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp).testTag("detail-title"), lines = 3, spacing = (-0.9).sp, lh = 1.1f)
                    val facts = listOf(t.year, m?.runtime.orEmpty(), if (t.rating.isNotEmpty()) "★ ${t.rating}" else "").filter { it.isNotEmpty() }.joinToString("   ·   ")
                    if (facts.isNotEmpty()) T(facts, 13.5.sp, FontWeight.SemiBold, Txt2, Modifier.padding(top = 8.dp))
                    val genres = m?.genres.orEmpty().take(3).joinToString(" · ")
                    if (genres.isNotEmpty()) Mono(genres, 9.sp, Brand, Modifier.padding(top = 8.dp), spacing = 1.6.sp)
                }
            }
            if (m == null) item { Loaded(l) { } }
            else {
                item { MActions(m) { picking = null; pickOpen = true } }
                if (t.synopsis.isNotEmpty()) item {
                    Press({ more = !more }, Modifier.fillMaxWidth().padding(top = 6.dp), "detail-synopsis", shape = RoundedCornerShape(0.dp), lift = 1f, ring = false) { _ ->
                        T(t.synopsis, 14.sp, FontWeight.Normal, Txt2, Modifier.padding(horizontal = mp, vertical = 8.dp), lines = if (more) 40 else 4, lh = 1.5f)
                    }
                }
                if (series) {
                    item {
                        Column(Modifier.testTag("detail-episodes")) {
                            MShelfHead("Episodes", "${eps.size} in this season")
                            LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(seasons) { i, s -> Chip(if (s == 0) "Specials" else "Season $s", s == season, "season-$i") { season = s } }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    itemsIndexed(eps) { i, e ->
                        val frac = if (Store.isWatched(e.id)) 1f else maxOf(seen[e.id] ?: 0f, Store.cw.firstOrNull { it.id == e.id }?.progress ?: 0f)
                        MEpisode(e, i, frac, t.backdrop, { picking = e; pickOpen = true }) { Player.play(ctx, m, e) }
                    }
                }
                item { CastLane(t) }
                item { SimilarLane(t) }
            }
        }
        if (pickOpen && m != null) StreamPicker(m, picking) { pickOpen = false }
    }
}

@Composable
private fun MActions(m: Meta, choose: () -> Unit) {
    val ctx = LocalContext.current
    val series = m.t.type == "series"
    val resume = Store.resumeFor(m.t.id)
    val nextEp = if (series) upNext(ctx, m) else null
    val label = when {
        resume != null && series && nextEp != null -> "Resume S%02dE%02d".format(nextEp.season, nextEp.number)
        resume != null && !series -> "Resume"
        series && nextEp != null -> "Play S%02dE%02d".format(nextEp.season, nextEp.number)
        else -> "Play"
    }
    LaunchedEffect(m.t.id, nextEp?.id) { Sources.prepare(m.t.type, nextEp?.id ?: m.t.id) }
    val saved = Store.inList(m.t.id)
    // Something part-watched: ask before playing whether to carry on or go back to the start.
    var ask by remember(m.t.id) { mutableStateOf(false) }
    val part = resume != null && resume.positionMs > 5_000L && (!series || nextEp?.id == resume.id)
    if (ask) androidx.compose.ui.window.Dialog(onDismissRequest = { ask = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(horizontal = 22.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).border(1.dp, Brand.copy(alpha = 0.45f), RoundedCornerShape(22.dp)).padding(22.dp).testTag("resume-popup")) {
            Kicker(if (series && nextEp != null) "S%02dE%02d  /  part watched".format(nextEp.season, nextEp.number) else "Part watched")
            T("Would you like to resume or start from the beginning?", 21.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), lines = 3, lh = 1.2f)
            if (resume != null && resume.durationMs > 0) T("You have ${((resume.durationMs - resume.positionMs) / 60000).coerceAtLeast(1)} minutes left.", 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(20.dp))
            PillButton("Resume", Lucide.Play, primary = true, tag = "resume-continue") { ask = false; Player.play(ctx, m, nextEp) }
            Spacer(Modifier.height(10.dp))
            PillButton("Start from the beginning", Lucide.RefreshCw, tag = "resume-restart") { ask = false; Player.play(ctx, m, nextEp, fresh = true) }
            Spacer(Modifier.height(10.dp))
            PillButton("Cancel", tag = "resume-cancel") { ask = false }
        }
    }
    Column(Modifier.padding(start = mp, end = mp, top = 16.dp)) {
        Press({ if (part) ask = true else Player.play(ctx, m, nextEp) }, Modifier.fillMaxWidth(), "detail-play-button", shape = CircleShape, lift = 1f, ring = false) { _ ->
            Row(Modifier.fillMaxWidth().height(50.dp).background(Brush.verticalGradient(listOf(Color.White, BrandHi))), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(Lucide.Play, null, Modifier.size(17.dp), tint = Ink); Spacer(Modifier.width(9.dp)); T(label, 15.5.sp, FontWeight.Bold, Ink)
            }
        }
        if (resume != null && !series && resume.durationMs > 0) Mono("${((resume.durationMs - resume.positionMs) / 60000).coerceAtLeast(1)} min left", 9.sp, BrandHi, Modifier.padding(top = 8.dp), spacing = 1.6.sp)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MAct("Trailer", Lucide.Film, "detail-trailer") { Trailers.open(m.t) }
            MAct(if (saved) "In My List" else "My List", if (saved) Lucide.Check else Lucide.Plus, "detail-mylist-button", on = saved) { Store.toggleList(m.t); Nav.message = if (saved) "Removed from My List" else "Added to My List" }
            if (!series) MAct("Streams", Lucide.RefreshCw, "detail-choose-stream", onClick = choose)
            if (series) Store.isFollowing(m.t.id).let { fol -> MAct(if (fol) "Following" else "Follow", if (fol) Lucide.BellRing else Lucide.Bell, "detail-follow", on = fol) { toggleFollow(ctx, m.t) } }
        }
    }
}

@Composable
private fun MEpisode(e: Episode, i: Int, frac: Float, fallback: String, onLong: () -> Unit, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth(), "episode-$i", onLong = onLong, shape = RoundedCornerShape(0.dp), lift = 1f, ring = false) { _ ->
        Row(Modifier.fillMaxWidth().padding(horizontal = mp, vertical = 8.dp)) {
            Box(Modifier.size(138.dp, 78.dp).clip(RoundedCornerShape(9.dp))) {
                Img(e.thumb.ifEmpty { fallback }, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 420)
                Icon(Lucide.Play, null, Modifier.align(Alignment.Center).size(26.dp).clip(CircleShape).background(Color(0x99060914)).padding(7.dp), tint = Txt)
                if (frac >= 0.92f) Mono("Watched", 7.sp, Color(0xFF06080F), Modifier.align(Alignment.TopEnd).padding(5.dp).background(Color(0xFF22C55E), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp).testTag("episode-$i-badge"), spacing = 1.sp)
                else if (frac > 0.02f) Box(Modifier.align(Alignment.BottomStart).padding(6.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) { Box(Modifier.fillMaxWidth(frac.coerceIn(0.02f, 1f)).fillMaxHeight().background(Brand)) }
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                T("${e.number}. ${e.name}", 14.sp, FontWeight.Bold, lines = 2, lh = 1.2f)
                if (e.overview.isNotEmpty()) T(e.overview, 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 4.dp), lines = 3, lh = 1.35f)
            }
        }
    }
}

/** Shown from the moment something is picked until the player (which opens on its side) takes over. */
@Composable
private fun MLaunch(l: Launch) {
    val night = Color(0xFF06080F)
    Box(Modifier.fillMaxSize().background(night).testTag("launch-screen")) {
        if (l.backdrop.isNotEmpty()) AsyncImage(l.backdrop, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.35f }, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to night.copy(alpha = 0.5f), 1f to night)))
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (l.poster.isNotEmpty()) AsyncImage(l.poster, null, Modifier.size(170.dp, 255.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF101723)).testTag("launch-screen-poster"), contentScale = ContentScale.Crop)
            Mono("Now playing · ON NOW Movies", 9.5.sp, Brand, Modifier.padding(top = 24.dp), spacing = 2.2.sp)
            T(l.title, 24.sp, FontWeight.Bold, modifier = Modifier.padding(top = 10.dp).testTag("launch-screen-title"), lines = 3, align = TextAlign.Center)
            if (l.facts.isNotEmpty()) T(l.facts, 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp), align = TextAlign.Center)
            Spinner(Modifier.padding(top = 26.dp), 30.dp)
            T("Loading your program", 13.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 14.dp).testTag("launch-screen-status"))
        }
    }
}

@Composable
fun MLogin() {
    var u by remember { mutableStateOf("") }
    var p by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val go = { if (!busy) { if (u.isBlank() || p.isEmpty()) err = "Enter your username and password" else { busy = true; err = ""; scope.launch { err = Account.login(u.trim(), p) ?: ""; busy = false } } } }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent)).verticalScroll(rememberScrollState()).padding(horizontal = 26.dp, vertical = 40.dp).testTag("login-screen"), verticalArrangement = Arrangement.Center) {
        OtgLogo(230.dp); Spacer(Modifier.height(18.dp))
        T("Sign in to watch", 30.sp, FontWeight.ExtraBold, spacing = (-0.9).sp); Spacer(Modifier.height(8.dp))
        T("Use the same username and password as ON NOW TV V2.", 14.sp, FontWeight.Normal, Txt2, lines = 2); Spacer(Modifier.height(26.dp))
        Field(u, { u = it }, "Username", "login-username")
        Spacer(Modifier.height(12.dp))
        Field(p, { p = it }, "Password", "login-password", password = true, onDone = go)
        if (err.isNotEmpty()) T(err, 13.sp, FontWeight.SemiBold, Color(0xFFFF8FA3), Modifier.padding(top = 12.dp).testTag("login-error"), lines = 3)
        Spacer(Modifier.height(20.dp))
        if (busy) Spinner(size = 30.dp) else PillButton("Sign in", Lucide.LogIn, primary = true, tag = "login-submit") { go() }
    }
}

/** A profile photo straight from the phone's own pictures: cropped square and made small before it is saved. */
@Composable
fun MPhotoPick(back: () -> Unit, done: (String) -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val url = runCatching {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1; while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 320) sample *= 2
                val src = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) }!!
                val side = minOf(src.width, src.height)
                val sq = android.graphics.Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
                val small = android.graphics.Bitmap.createScaledBitmap(sq, 320, 320, true)
                val out = java.io.ByteArrayOutputStream(); small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                "data:image/jpeg;base64," + android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
            }.getOrNull()
            if (url != null) done(Store.saveAvatar(url)) else Nav.message = "That photo couldn't be used. Try another one"
        }
    }
    Column(Modifier.testTag("photo-pick")) {
        T("Choose a photo from your phone. It is cropped to a square for your profile picture.", 15.sp, FontWeight.SemiBold, Txt, lines = 3, lh = 1.45f)
        Spacer(Modifier.height(20.dp))
        PillButton("Choose a photo", Lucide.Image, primary = true, tag = "photo-choose") { runCatching { pick.launch("image/*") }.onFailure { Nav.message = "Couldn't open your photos" } }
        Spacer(Modifier.height(10.dp))
        PillButton("Back to pictures", Lucide.ArrowLeft, tag = "photo-back", onClick = back)
    }
}

/** The On The Go mark shown on phones. */
@Composable
fun OtgLogo(width: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(modifier) { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(tv.vesper.app.R.drawable.otg_logo), "On The Go. Powered by On Now TV", Modifier.size(width, width * 0.514f).testTag("on-the-go-logo"), contentScale = androidx.compose.ui.layout.ContentScale.Fit, colorFilter = logoTint(Brand, 200f)) }
}
