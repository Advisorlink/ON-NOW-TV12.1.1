package tv.rebornplay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Home row of rectangle tiles: the streaming networks or the studios. */
@Composable
fun V2BrandRow(kind: String, row: Int, rowNav: RowNav?, onOpen: (Brand) -> Unit) {
    if (rowNav != null) DisposableEffect(row) { onDispose { rowNav.forget(row) } }
    var list by remember(kind) { mutableStateOf(Gorilla.brandsReady(kind)) }
    LaunchedEffect(kind) {
        if (list.isEmpty()) {
            list = withContext(Dispatchers.IO) { runCatching { Gorilla.brands(kind) }.getOrDefault(emptyList()) }
            // The row was opened before its tiles arrived: give it the highlight now.
            if (list.isNotEmpty() && rowNav != null && (rowNav.current == row || (rowNav.paged && rowNav.page == row - 1 && (rowNav.current ?: 0) >= 0))) { withFrameNanos { }; withFrameNanos { }; rowNav.focusPending() }
        }
    }
    if (list.isEmpty()) { Box(Modifier.fillMaxWidth().height(170.dp)); return }
    BrandShelf(if (kind == "networks") "Networks" else "Studios", if (kind == "networks") "networks" else "collections", list, row, rowNav, onOpen)
}

private suspend fun brandPages(kind: String, slug: String, type: String, pages: Int, onMore: (List<Item>) -> Unit) {
    val all = ArrayList<Item>()
    for (page in 1..pages) {
        val more = withContext(Dispatchers.IO) { runCatching { Gorilla.brandTitles(kind, slug, type, page) }.getOrDefault(emptyList()) }
        if (more.isEmpty()) break
        all += more.filter { it.poster != null }; onMore(all.distinctBy { it.id })
    }
    if (all.isEmpty()) onMore(emptyList())
}

/** One network (TV shows / Movies switch + grid) or one studio (side-scrolling rows), under a banner in the brand's colour. */
@Composable
fun BrandScreen(kind: String, slug: String, name: String, onOpen: (Item) -> Unit) {
    val network = kind == "networks"
    val colours = NETWORKS[slug]?.gradient ?: listOf(androidx.compose.ui.graphics.Color(0xFF070A12), androidx.compose.ui.graphics.Color(0xFF0D1424), BlueDim.copy(alpha = 0.55f))
    val first = remember { FocusRequester() }
    LocalRowNav.current?.fallback = first
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(168.dp).background(androidx.compose.ui.graphics.Brush.linearGradient(colours))) {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0.35f to androidx.compose.ui.graphics.Color.Transparent, 1f to Bg0)))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 64.dp, bottom = 14.dp)) {
                Mono(if (network) "Network" else "Studio", 10.sp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.78f))
                Text(name, color = Txt, fontFamily = Geist, fontWeight = FontWeight.Bold, fontSize = 34.sp)
            }
        }
        if (network) {
            var tab by remember(slug) { mutableStateOf("tv") }
            var items by remember(slug, tab) { mutableStateOf<List<Item>?>(null) }
            LaunchedEffect(slug, tab) { brandPages(kind, slug, tab, 6) { items = it } }
            FocusOnShow(first, slug)
            Row(Modifier.padding(start = 64.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("TV Shows", white = tab == "tv", height = 38.dp, fontSize = 13.sp, requester = first) { tab = "tv" }
                Spacer(Modifier.width(12.dp))
                Pill("Movies", white = tab == "movie", height = 38.dp, fontSize = 13.sp) { tab = "movie" }
                Spacer(Modifier.width(18.dp)); items?.let { Mono("${it.size} titles", 10.sp, Txt3) }
            }
            val list = items
            if (list == null) Spinner("Loading $name") else TitleGrid(list, null, onOpen)
        } else {
            var movies by remember(slug) { mutableStateOf<List<Item>?>(null) }
            var series by remember(slug) { mutableStateOf<List<Item>>(emptyList()) }
            LaunchedEffect(slug) { brandPages(kind, slug, "movie", 3) { movies = it } }
            LaunchedEffect(slug) { brandPages(kind, slug, "series", 2) { series = it } }
            val m = movies
            if (m == null) { Spinner("Loading $name"); return@Column }
            if (m.isNotEmpty() || series.isNotEmpty()) FocusOnShow(first, slug, m.isEmpty())
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = 40.dp)) {
                if (m.isEmpty() && series.isEmpty()) Mono("Nothing here yet", 12.sp, Txt3, modifier = Modifier.padding(start = 64.dp))
                PosterShelf(name, "Movies", m, firstRequester = first, onOpen = onOpen)
                PosterShelf(name, "TV Shows", series, firstRequester = if (m.isEmpty()) first else null, onOpen = onOpen)
            }
        }
    }
}

/** Sign-in background: the original V2 artwork, darkened on the left and along the bottom so the words stay readable. */
@Composable
fun V2LoginBackdrop() {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Bg0))
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(tv.vesper.app.R.drawable.v2_login_bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    val k = androidx.compose.ui.graphics.Color(0xFF05080F)
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to k.copy(alpha = 0.90f), 0.42f to k.copy(alpha = 0.62f), 1f to k.copy(alpha = 0.55f))))
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to k.copy(alpha = 0.35f), 0.30f to androidx.compose.ui.graphics.Color.Transparent, 0.62f to androidx.compose.ui.graphics.Color.Transparent, 1f to k.copy(alpha = 0.75f))))
}
