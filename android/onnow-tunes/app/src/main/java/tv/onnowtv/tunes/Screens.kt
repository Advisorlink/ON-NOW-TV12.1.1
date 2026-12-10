package tv.onnowtv.tunes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.composables.icons.lucide.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
object NoBring : BringIntoViewSpec { override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f }

private val card = RoundedCornerShape(18.dp)
private val gap = 18.dp

@Composable
fun BackChip(label: String, requester: FocusRequester? = null) {
    Press({ Nav.back() }, tag = "back-button", shape = CircleShape, lift = 1.05f, requester = requester) { f ->
        Row(Modifier.height(32.dp).background(Color.White.copy(alpha = if (f) 0.18f else 0.07f)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.ArrowLeft, null, Modifier.size(12.dp), tint = Txt); Spacer(Modifier.width(8.dp)); T(label, 11.5.sp, FontWeight.SemiBold)
        }
    }
}

@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val m = remember(text) { runCatching { QRCodeWriter().encode(text.ifEmpty { "http://tunes" }, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1)) }.getOrNull() }
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(9.dp).testTag("phone-qr-code")) {
        if (m == null) return@Canvas
        val cell = size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}

/** Photo tile with a small badge and the name on it, and a line underneath. `image` is a web address or a bundled picture. */
@Composable
fun PhotoTile(title: String, badge: String, sub: String, image: Any, tag: String, width: Dp = 236.dp, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.width(width)) {
        Press(onClick, tag = tag, onLong = onLong, shape = shape, lift = 1.04f, requester = requester, onFocus = onFocus) { f ->
            Box(Modifier.size(width, 132.dp).background(Elev)) {
                AsyncImage(ImageRequest.Builder(LocalContext.current).data(image).size(640).crossfade(200).build(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color(0xE6060914))))
                if (!f) Box(Modifier.fillMaxSize().border(1.dp, Color.White.copy(alpha = 0.10f), shape))
                Box(Modifier.padding(10.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xB3060914)).padding(horizontal = 7.dp, vertical = 4.dp)) { Mono(badge, 8.sp, Txt, spacing = 1.4.sp) }
                T(title, 20.sp, FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp), spacing = (-0.4).sp)
            }
        }
        T(sub, 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 9.dp, start = 12.dp))
    }
}

@Composable
fun EraTile(e: Catalogue.Era, tag: String, width: Dp = 236.dp, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null) =
    PhotoTile(e.title.removePrefix("Top 100 ").removePrefix("The "), "Top 100", if (e.flag.isNotEmpty()) "Country chart" else "Decade chart", e.image, tag, width, requester, onFocus, onLong = { Nav.pickFor = Pick.mixes(e.mixes, e.title) }) {
        Nav.go(Route.MixR(e.mixes, if (e.flag.isNotEmpty()) e.title.removePrefix("Top 100 ") + "  /  Charts" else "Decades  /  Charts", if (e.flag.isNotEmpty()) e.title.removePrefix("Top 100 ") + "\nTop 100" else e.title))
    }

fun openChristmas() = Nav.go(Route.MixR(Catalogue.christmas, "Seasonal  /  Christmas", "Christmas\nFavourites"))

@Composable
fun ChristmasTile(tag: String, width: Dp = 236.dp, requester: FocusRequester? = null, onFocus: ((Boolean) -> Unit)? = null) =
    PhotoTile("Christmas", "Seasonal", "All the favourites", R.drawable.tunes_christmas, tag, width, requester, onFocus, onLong = { Nav.pickFor = Pick.mixes(Catalogue.christmas, "Christmas") }) { openChristmas() }

// ───────────────────────── Home ─────────────────────────

/** What the big banner shows while a tile is highlighted. Null = the Christmas banner. */
class HeroInfo(val kicker: String, val title: String, val sub: String, val cover: String)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen() {
    val chart = rememberLoad("hero") { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second }
    val releases = rememberLoad("releases") { Deezer.newReleases() }
    val artists = rememberLoad("artists") { Deezer.topArtists() }
    val xmas = rememberLoad("xmas") { Deezer.playlists(Catalogue.christmas[0].id.removePrefix("pl:")) }
    val fr = rememberEntryFocus()
    var hero by remember { mutableStateOf<HeroInfo?>(null) }
    fun pick(h: HeroInfo?): (Boolean) -> Unit = { on -> if (on) hero = h }
    val rows = listOf("Trending Now" to "Albums in rotation", "Top Charts" to "Songs right now", "Top Artists" to "Artist picks", "New Releases" to "Fresh this week", "Top 100" to "Countries & decades", "Genres" to "Christmas & more")
    val rowH = 286.dp
    val rowPx = with(LocalDensity.current) { rowH.toPx() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var row by remember { mutableIntStateOf(0) }
    fun show(i: Int) { row = i; scope.launch { scroll.animateScrollTo((i * rowPx).toInt(), androidx.compose.animation.core.tween(220)) } }
    Column(Modifier.fillMaxSize().testTag("home-screen")) {
        Row(Modifier.padding(horizontal = pad).padding(top = 8.dp).height(300.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().clip(card).background(Surface).border(1.5.dp, Brush.linearGradient(listOf(Color(0xFF8B7BFF), Brand.copy(alpha = 0.5f))), card).testTag("home-hero")) {
                androidx.compose.animation.Crossfade(hero?.cover, animationSpec = androidx.compose.animation.core.tween(320), label = "hero") { c ->
                    if (c == null) Image(painterResource(R.drawable.tunes_christmas), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Box(Modifier.fillMaxSize()) {
                        Cover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.45f }, RoundedCornerShape(0.dp), 700)
                        Cover(c, Modifier.align(Alignment.CenterEnd).padding(end = 30.dp).size(232.dp).border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp), 700)
                    }
                }
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF20B0A2A), 0.5f to Color(0x800B0A2A), 1f to Color.Transparent)))
                Column(Modifier.align(Alignment.CenterStart).padding(start = 28.dp, top = 46.dp).fillMaxWidth(0.62f)) {
                    val title = hero?.title ?: "Christmas Favourites"
                    Kicker(hero?.kicker ?: "Seasonal  /  Christmas")
                    T(title, if (title.length > 22) 34.sp else 48.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 10.dp).testTag("home-hero-title"), lines = 2, spacing = (-1.6).sp)
                    T(hero?.sub ?: "Play all your favourite Christmas songs here.", 16.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(top = 20.dp).onFocusChanged { if (it.hasFocus) hero = null }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PillButton("Play Christmas", Lucide.Play, tag = "hero-play-button", requester = fr, violet = true) { xmas.value?.takeIf { it.isNotEmpty() }?.let { playNow(it) } ?: run { Playback.message = "Still loading — try again in a moment" } }
                        PillButton("See Songs", Lucide.ListMusic, tag = "hero-songs-button") { openChristmas() }
                        PillButton("Connect Phone", Lucide.QrCode, tag = "hero-connect-button") { Nav.go(Route.Connect) }
                    }
                }
            }
            Column(Modifier.width(258.dp).fillMaxHeight().clip(card).background(Color(0xFF0B1022)).border(1.5.dp, Brand.copy(alpha = 0.55f), card).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Phone Controller", 17.sp, FontWeight.Bold, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                QrCode(Phone.url, Modifier.size(150.dp))
                T("Scan to control the music", 13.5.sp, FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
                T("Play, pause, skip and queue", 11.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp))
                Spacer(Modifier.weight(1f))
                Mono(if (Phone.connected) "Phone connected" else if (Phone.url.isEmpty()) "No network found" else "Same wi-fi  ·  ready", 7.5.sp, if (Phone.connected) Brand else Txt3, Modifier.testTag("phone-status"), spacing = 1.6.sp)
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoBring) {
            Column(Modifier.height(rowH).verticalScroll(scroll, enabled = false)) {
                rows.forEachIndexed { i, (title, kick) ->
                    Column(Modifier.height(rowH).onFocusChanged { if (it.hasFocus && row != i) show(i) }) {
                        Row(Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 8.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                            T(title, 25.sp, FontWeight.Bold, spacing = (-0.6).sp); Spacer(Modifier.width(16.dp)); Kicker(kick)
                            Spacer(Modifier.weight(1f))
                            Column(horizontalAlignment = Alignment.End) {
                                Mono(if (i < rows.size - 1) "↓  " + rows[i + 1].first else "↑  " + rows[i - 1].first, 8.sp, Brand, Modifier.pointerInput(i) { detectTapGestures { show(if (i < rows.size - 1) i + 1 else i - 1) } }, spacing = 1.6.sp)
                                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Mono("Row ${i + 1}/${rows.size}", 7.5.sp, Txt2, Modifier.padding(end = 6.dp), spacing = 1.4.sp)
                                    rows.indices.forEach { n -> Box(Modifier.size(18.dp, 2.dp).background(if (n == i) BrandHi else Color.White.copy(alpha = 0.18f))) }
                                }
                            }
                        }
                        CompositionLocalProvider(LocalBringIntoViewSpec provides TvBring) {
                            LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                                val tracks = chart.value.orEmpty()
                                when (i) {
                                    0 -> itemsIndexed(tracks.filter { it.albumId.isNotEmpty() }.distinctBy { it.albumId }.take(18), key = { _, t -> t.albumId }) { n, t -> CoverCard(t.album, t.artist, t.cover, "trending-$n", 170.dp, onFocus = pick(HeroInfo("Trending now  /  Album", t.album, t.artist, t.cover)), onLong = { Nav.pickFor = Pick.album(t.albumId, t.album) }) { Nav.go(Route.AlbumR(t.albumId)) } }
                                    1 -> itemsIndexed(tracks.take(30), key = { n, t -> "$n${t.id}" }) { n, t -> CoverCard(t.title, t.artist, t.cover, "chart-$n", 170.dp, playing = Playback.current?.id == t.id, badge = "#${n + 1}", onFocus = pick(HeroInfo("Top charts  /  #${n + 1}", t.title, t.artist, t.cover)), onLong = { Nav.pickFor = Pick.song(t) }) { playNow(tracks, n) } }
                                    2 -> itemsIndexed(artists.value.orEmpty(), key = { _, a -> a.id }) { n, a -> CoverCard(a.name, "Artist", a.picture, "artist-$n", 170.dp, round = true, onFocus = pick(HeroInfo("Top artists", a.name, "Artist", a.picture)), onLong = { Nav.pickFor = Pick.artist(a.id, a.name) }) { Nav.go(Route.ArtistR(a.id)) } }
                                    3 -> itemsIndexed(releases.value.orEmpty(), key = { _, a -> a.id }) { n, a -> CoverCard(a.title, a.artist, a.cover, "release-$n", 170.dp, onFocus = pick(HeroInfo("New release  /  Album", a.title, a.artist, a.cover)), onLong = { Nav.pickFor = Pick.album(a.id, a.title) }) { Nav.go(Route.AlbumR(a.id)) } }
                                    4 -> itemsIndexed(Catalogue.eras, key = { _, e -> e.id }) { _, e -> EraTile(e, "tunes-chart-${e.id}", onFocus = pick(HeroInfo("Top 100", e.title, e.subtitle, e.image))) }
                                    else -> {
                                        item { ChristmasTile("tunes-genre-christmas", onFocus = pick(null)) }
                                        itemsIndexed(Catalogue.genres, key = { _, g -> g.id }) { _, g -> PhotoTile(g.label, "Genre", "${g.mixes.size} playlists", g.image, "tunes-genre-${g.id}", onFocus = pick(HeroInfo("Genre", g.label, "${g.mixes.size} playlists inside", g.image)), onLong = { Nav.pickFor = Pick.mixes(g.mixes, g.label) }) { Nav.go(Route.MixR(g.mixes, "Genre  /  ${g.label}", g.label)) } }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConnectScreen() {
    val fr = rememberEntryFocus()
    Row(Modifier.fillMaxSize().padding(horizontal = pad).testTag("connect-screen"), verticalAlignment = Alignment.CenterVertically) {
        QrCode(Phone.url, Modifier.size(330.dp))
        Spacer(Modifier.width(56.dp))
        Column {
            Kicker("Phone controller")
            T("Your phone is the remote", 44.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), spacing = (-1.4).sp)
            T("1.  Put your phone on the same wi-fi as this TV.\n2.  Point the phone camera at the code.\n3.  The player opens: cover art, skip, seek and lyrics.\n4.  Press back on the phone to search and pick songs.", 16.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 16.dp), lines = 6)
            Mono(Phone.url.ifEmpty { "No network found" }, 11.sp, Brand, Modifier.padding(top = 18.dp).testTag("phone-url"), spacing = 1.sp, caps = false)
            Spacer(Modifier.height(22.dp))
            PillButton("Done", Lucide.Check, true, "connect-done-button", requester = fr) { Nav.back() }
        }
    }
}

// ───────────────────────── Song pages ─────────────────────────

private fun LazyListScope.songRows(tracks: List<Track>, onFocus: ((Track) -> Unit)? = null) {
    itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { i, t -> TrackRow(t, i + 1, "track-row-$i", onFocus = onFocus?.let { f -> { on: Boolean -> if (on) f(t) } }) { playNow(tracks, i) } }
}

@Composable
private fun TableHead(count: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) { T("Songs", 26.sp, FontWeight.Bold, modifier = Modifier.weight(1f), spacing = (-0.6).sp); Kicker(count) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp)) {
        Spacer(Modifier.width(18.dp)); Mono("#", 8.sp, Txt2, Modifier.width(52.dp)); Mono("Title", 8.sp, Txt2, Modifier.weight(1.45f)); Mono("Artist", 8.sp, Txt2, Modifier.weight(1f)); Mono("Time", 8.sp, Txt2, Modifier.width(48.dp))
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Hair)); Spacer(Modifier.height(6.dp))
}

/** A chart: title panel on the left, the song table on the right. */
@Composable
fun MixScreen(mixes: List<Mix>, kicker: String, title: String) {
    var sel by remember { mutableIntStateOf(0) }
    val mix = mixes[sel]
    val l = rememberLoad(mix.id) { Deezer.playlists(mix.id.removePrefix("pl:")) }
    val tracks = l.value
    val fr = rememberEntryFocus(tracks != null)
    var look by remember(mix.id) { mutableStateOf<Track?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = pad).testTag("mix-screen")) {
        BackChip("Back")
        Row(Modifier.weight(1f).padding(top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            val shown = look ?: tracks?.firstOrNull()
            Box(Modifier.width(312.dp).fillMaxHeight().clip(card).background(Surface).border(1.dp, Color(0xFF8B7BFF).copy(alpha = 0.35f), card).testTag("mix-art-panel")) {
                // The panel wears the artwork of whichever song is highlighted.
                androidx.compose.animation.Crossfade(shown?.cover ?: "", animationSpec = androidx.compose.animation.core.tween(350), label = "panel") { c -> Cover(c, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f; scaleX = 1.9f; scaleY = 1.9f }, RoundedCornerShape(0.dp), 24) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0xD90D1026), 0.45f to Color(0x800D1026), 1f to Color(0xE60D1026))))
                Column(Modifier.fillMaxSize().padding(20.dp)) {
                    Kicker(kicker)
                    T(title.ifEmpty { mix.title }, if (title.length > 20) 28.sp else 36.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 10.dp), lines = 2, spacing = (-1.2).sp)
                    T(if (tracks != null) "${tracks.size} songs, ranked" else "Loading…", 14.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton("Play Chart", Lucide.Play, true, "play-all-button", requester = fr) { tracks?.let { playNow(it) } }
                        PillButton("Save", Lucide.Plus, tag = "save-chart-button") { tracks?.let { ts -> val pl = Store.newList(title.replace("\n", " ").ifEmpty { mix.title }); ts.forEach { Store.addTo(pl, it) }; Playback.message = "Saved to Playlists" } }
                    }
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.animation.Crossfade(shown?.cover ?: "", animationSpec = androidx.compose.animation.core.tween(250), label = "art") { c -> Cover(c, Modifier.size(minOf(maxWidth, maxHeight)).border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp), 600) }
                    }
                    T(shown?.title ?: "", 15.sp, FontWeight.Bold)
                    T(shown?.artist ?: "", 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 3.dp))
                    Mono("${mix.title}  ·  original recordings", 7.5.sp, Txt3, Modifier.padding(top = 8.dp), spacing = 1.4.sp)
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().clip(card).background(Color(0xCC0A0E1C)).border(1.dp, Color.White.copy(alpha = 0.10f), card).padding(horizontal = 16.dp, vertical = 16.dp)) {
                if (mixes.size > 1) LazyRow(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(mixes) { i, m -> Press({ sel = i }, tag = "mix-chip-$i", shape = CircleShape, lift = 1.05f) { f -> Box(Modifier.height(30.dp).background(if (i == sel) BrandHi else Color.White.copy(alpha = if (f) 0.18f else 0.07f)).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { T(m.title, 11.5.sp, FontWeight.Bold, if (i == sel) Ink else Txt) } } }
                }
                TableHead(if (tracks != null) "${tracks.size} songs" else "")
                if (tracks == null) Loaded(l) {} else LazyColumn(Modifier.fillMaxSize()) { songRows(tracks) { look = it } }
            }
        }
    }
}

/** Album, artist, playlist or podcast: big picture on the left, title, buttons and the list on the right. */
@Composable
fun CoverPage(tag: String, kicker: String, title: String, sub: String, cover: String, tracks: List<Track>?, load: Load<*>?, empty: String = "", playLabel: String = "Play All", footer: (LazyListScope.() -> Unit)? = null) {
    val fr = rememberEntryFocus(tracks != null)
    Row(Modifier.fillMaxSize().padding(horizontal = pad).padding(top = 8.dp).testTag(tag)) {
        Column(Modifier.width(330.dp)) { BackChip("Back", if (tracks.isNullOrEmpty()) fr else null); Spacer(Modifier.height(12.dp)); Cover(cover, Modifier.size(330.dp), RoundedCornerShape(12.dp), 700) }
        Spacer(Modifier.width(36.dp))
        Column(Modifier.weight(1f).padding(top = 14.dp)) {
            Kicker(kicker)
            T(title, if (title.length > 26) 32.sp else 44.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), lines = 2, spacing = (-1.4).sp)
            T(sub, 15.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!tracks.isNullOrEmpty()) {
                    PillButton(playLabel, Lucide.Play, true, "play-all-button", requester = fr) { playNow(tracks.toList()) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { playNow(tracks.toList().shuffled()) }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
                if (tracks == null) { if (load != null) item { Loaded(load) {} } }
                else if (tracks.isEmpty()) item { T(empty, 14.sp, FontWeight.Medium, Txt3, Modifier.padding(vertical = 20.dp), lines = 3) }
                else songRows(tracks.toList())
                footer?.invoke(this)
            }
        }
    }
}

@Composable
fun AlbumScreen(id: String) {
    val l = rememberLoad("album$id") { Deezer.album(id) }
    val v = l.value
    CoverPage("album-screen", "Album", v?.first?.title ?: "", v?.let { "${it.first.artist} · ${it.second.size} songs" + (if (it.first.year.isNotEmpty()) " · ${it.first.year}" else "") } ?: "", v?.first?.cover ?: "", v?.second, l)
}

@Composable
fun ListScreen(title: String, tracks: List<Track>, empty: String) =
    CoverPage("list-screen", "Playlist", title, "${tracks.size} songs · Saved to your library", tracks.firstOrNull()?.cover ?: "", tracks, null, empty)

@Composable
fun ArtistScreen(id: String) {
    val l = rememberLoad("artist$id") { coroutineScope {
        val a = async { Deezer.artist(id) }; val t = async { Deezer.artistTop(id) }; val al = async { runCatching { Deezer.artistAlbums(id) }.getOrDefault(emptyList()) }
        Triple(a.await(), t.await(), al.await())
    } }
    val v = l.value
    CoverPage("artist-screen", "Artist", v?.first?.name ?: "", v?.let { "${it.second.size} top songs · ${it.third.size} albums & singles" } ?: "", v?.first?.picture ?: "", v?.second, l, footer = {
        val albums = v?.third.orEmpty()
        if (albums.isNotEmpty()) item {
            T("Albums & singles", 20.sp, FontWeight.Bold, modifier = Modifier.padding(top = 22.dp, bottom = 12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)) { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, listOf(a.year, a.artist).filter { it.isNotEmpty() }.joinToString(" · "), a.cover, "artist-album-$i", width = 140.dp, onLong = { Nav.pickFor = Pick.album(a.id, a.title) }) { Nav.go(Route.AlbumR(a.id)) } } }
        }
    })
}

// ───────────────────────── Charts, Artists ─────────────────────────

@Composable
private fun PageHead(kicker: String, title: String, sub: String = "") {
    Column(Modifier.padding(horizontal = pad)) {
        Kicker(kicker)
        T(title, 50.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp), spacing = (-1.8).sp)
        if (sub.isNotEmpty()) T(sub, 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 6.dp))
    }
}

@Composable
fun ChartsScreen() {
    val fr = rememberEntryFocus()
    Column(Modifier.fillMaxSize().testTag("charts-screen")) {
        PageHead("Top 100", "Charts", "Countries, decades and Christmas. Original recordings only.")
        LazyVerticalGrid(GridCells.Fixed(5), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = 22.dp, bottom = 60.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(key = "christmas") { ChristmasTile("tunes-chart-christmas", 224.dp, fr) }
            gridItemsIndexed(Catalogue.eras, key = { _, e -> e.id }) { _, e -> EraTile(e, "tunes-chart-${e.id}", 224.dp) }
        }
    }
}

@Composable
fun ArtistsScreen() {
    val l = rememberLoad("artists") { Deezer.topArtists() }
    val fr = rememberEntryFocus(l.value != null)
    Column(Modifier.fillMaxSize().testTag("artists-screen")) {
        PageHead("Popular right now", "Artists")
        val v = l.value
        if (v == null) Loaded(l) {} else LazyVerticalGrid(GridCells.Fixed(6), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = 22.dp, bottom = 60.dp), horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            gridItemsIndexed(v, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "Artist", a.picture, "artist-$i", requester = if (i == 0) fr else null, round = true, onLong = { Nav.pickFor = Pick.artist(a.id, a.name) }) { Nav.go(Route.ArtistR(a.id)) } }
        }
    }
}

// ───────────────────────── Search ─────────────────────────

private class Hit(val title: String, val sub: String, val cover: String, val round: Boolean = false, val pick: Pick? = null, val go: () -> Unit)

@Composable
fun SearchScreen() {
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(350); shown = q.trim() } }
    val res = rememberLoad(shown) { if (shown.isEmpty()) emptyList() else coroutineScope {
        val t = async { runCatching { Deezer.searchTracks(shown, 12) }.getOrDefault(emptyList()) }; val al = async { runCatching { Deezer.searchAlbums(shown) }.getOrDefault(emptyList()) }; val ar = async { runCatching { Deezer.searchArtists(shown) }.getOrDefault(emptyList()) }
        val po = async { runCatching { Podcasts.search(shown) }.getOrDefault(emptyList()) }; val ra = async { runCatching { Radio.search(shown) }.getOrDefault(emptyList()) }
        val tracks = t.await(); val stations = ra.await()
        val songs = tracks.take(8).mapIndexed { i, x -> Hit(x.title, "Song · ${x.artist}", x.cover, pick = Pick.song(x)) { playNow(tracks, i) } }
        // One line of each kind first, so songs, albums, artists and podcasts are all on screen without scrolling far.
        songs.take(4) + al.await().take(4).map { Hit(it.title, "Album · ${it.artist}", it.cover, pick = Pick.album(it.id, it.title)) { Nav.go(Route.AlbumR(it.id)) } } +
            ar.await().take(4).map { Hit(it.name, "Artist", it.picture, true, Pick.artist(it.id, it.name)) { Nav.go(Route.ArtistR(it.id)) } } +
            po.await().take(4).map { Hit(it.title, "Podcast · ${it.author}", it.cover, pick = Pick.podcast(it)) { Nav.go(Route.PodcastR(it)) } } + songs.drop(4) +
            stations.take(4).mapIndexed { i, x -> Hit(x.title, "Radio · ${x.artist}", x.cover, pick = Pick.song(x)) { playNow(stations, i) } }
    } }
    val fr = rememberEntryFocus()
    val key: @Composable (String, Modifier, FocusRequester?, () -> Unit) -> Unit = { label, m, r, act ->
        Press(act, m.height(38.dp), "key-$label", shape = RoundedCornerShape(8.dp), lift = 1.08f, requester = r) { f ->
            Box(Modifier.fillMaxSize().background(if (f) BrandHi else Color.White.copy(alpha = 0.06f)).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(8.dp))), contentAlignment = Alignment.Center) { T(label, 13.sp, FontWeight.Bold, if (f) Ink else Txt) }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = pad).testTag("search-screen")) {
        Kicker("Find something to play")
        T("Search Music", 46.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1.8).sp)
        Row(Modifier.padding(top = 12.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Search, null, Modifier.size(15.dp), tint = Txt2); Spacer(Modifier.width(14.dp))
            T(if (q.isEmpty()) "Search songs, albums, artists, podcasts and radio" else "$q|", 16.sp, FontWeight.Bold, if (q.isEmpty()) Txt3 else Txt, Modifier.testTag("search-input"))
        }
        Row(Modifier.weight(1f).padding(top = 18.dp)) {
            Column(Modifier.width(398.dp)) {
                T("On-screen keyboard", 16.sp, FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
                "ABCDEFGHIJKLMNOPQRSTUVWXYZ012345678".chunked(7).forEachIndexed { ri, r ->
                    Row(Modifier.padding(bottom = 7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) { r.forEachIndexed { ci, c -> key(c.toString(), Modifier.width(50.dp), if (ri == 0 && ci == 0) fr else null) { q += c.lowercase() } } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    key("9", Modifier.width(50.dp), null) { q += "9" }; key("Space", Modifier.width(107.dp), null) { if (q.isNotEmpty()) q += " " }
                    key("Delete", Modifier.width(107.dp), null) { q = q.dropLast(1) }; key("Clear", Modifier.width(107.dp), null) { q = "" }
                }
            }
            Box(Modifier.padding(horizontal = 26.dp).width(1.dp).fillMaxHeight().background(Hair))
            Column(Modifier.weight(1f)) {
                T(if (shown.isEmpty()) "Start typing" else "Top results", 22.sp, FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
                val v = res.value
                if (shown.isEmpty()) T("Use the keyboard on the left, or scan the code on Home and search from your phone.", 14.sp, FontWeight.Normal, Txt3, lines = 2)
                else if (v == null) Loaded(res) {}
                else if (v.isEmpty()) T("Nothing found for \"$shown\".", 14.sp, FontWeight.Normal, Txt3)
                else LazyVerticalGrid(GridCells.Fixed(4), Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 6.dp, start = 6.dp, end = 6.dp, bottom = 60.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    gridItemsIndexed(v) { i, h -> CoverCard(h.title, h.sub, h.cover, "result-$i", width = 166.dp, round = h.round, onLong = h.pick?.let { pk -> { Nav.pickFor = pk } }, onClick = h.go) }
                }
            }
        }
    }
}

// ───────────────────────── Podcasts, Radio, Playlists ─────────────────────────

@Composable
private fun HeroPage(tag: String, bg: Int, kicker: String, title: String, rowTitle: String, featured: @Composable ColumnScope.() -> Unit, row: LazyListScope.() -> Unit) {
    Box(Modifier.fillMaxSize().testTag(tag)) {
        Image(painterResource(bg), null, Modifier.fillMaxWidth().height(500.dp).offset(y = (-96).dp), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
        Box(Modifier.fillMaxWidth().height(500.dp).offset(y = (-96).dp).background(Brush.horizontalGradient(0f to Bg, 0.45f to Bg.copy(alpha = 0.55f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxWidth().height(500.dp).offset(y = (-96).dp).background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Bg)))
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(horizontal = pad).padding(top = 8.dp).weight(1f)) {
                Kicker(kicker)
                T(title, 58.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-2.2).sp)
                featured()
            }
            Row(Modifier.padding(horizontal = pad).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) { T(rowTitle, 24.sp, FontWeight.Bold, modifier = Modifier.weight(1f), spacing = (-0.5).sp); Mono("Featured  /  01", 8.sp, Txt2, spacing = 1.6.sp) }
            LazyRow(Modifier.height(240.dp), contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap), content = row)
        }
    }
}

@Composable
fun PodcastsScreen() {
    val l = rememberLoad("pods") { Podcasts.top() }
    val scope = rememberCoroutineScope()
    val fr = rememberEntryFocus(l.value != null)
    val first = l.value?.firstOrNull()
    HeroPage("podcasts-screen", R.drawable.tunes_podcasts, "Podcasts", "Podcasts", "Popular shows", {
        T(first?.title ?: "Loading shows…", 24.sp, FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        T(first?.author ?: "", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 6.dp))
        if (first != null) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Play Episode", Lucide.Play, true, "podcast-play-button", requester = fr) { scope.launch { runCatching { Podcasts.episodes(first) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { playNow(it) } ?: run { Playback.message = "Couldn't load that show" } } }
            PillButton("Open Show", Lucide.Plus, tag = "podcast-open-button") { Nav.go(Route.PodcastR(first)) }
        }
    }) { itemsIndexed(l.value.orEmpty(), key = { _, p -> p.id }) { i, p -> CoverCard(p.title, p.author, p.cover, "podcast-$i", onLong = { Nav.pickFor = Pick.podcast(p) }) { Nav.go(Route.PodcastR(p)) } } }
}

@Composable
fun PodcastScreen(p: Podcast) {
    val l = rememberLoad(p.id) { Podcasts.episodes(p) }
    CoverPage("podcast-screen", "Podcast", p.title, p.author, p.cover, l.value, l, "No episodes found for this show.", "Play Episode")
}

@Composable
fun RadioScreen() {
    val l = rememberLoad("radio-au") { Radio.country("AU") }
    val fr = rememberEntryFocus(l.value != null)
    val list = l.value.orEmpty()
    val first = list.firstOrNull()
    HeroPage("radio-screen", R.drawable.tunes_radio, "Live radio", "Radio", "Live stations", {
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(CircleShape).background(Color(0xFF3A1D12)).border(1.dp, Color(0xFFF5B27A).copy(alpha = 0.6f), CircleShape).padding(horizontal = 9.dp, vertical = 4.dp)) { Mono("● Live", 8.sp, Color(0xFFF5B27A), spacing = 1.4.sp) }
            Spacer(Modifier.width(12.dp)); T(first?.title ?: "Loading stations…", 24.sp, FontWeight.Bold)
        }
        T(first?.artist ?: "", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
        if (first != null) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Listen Live", Lucide.Play, true, "radio-listen-button", requester = fr) { playNow(list, 0) }
            PillButton(if (Store.liked(first)) "Saved" else "Save Station", Lucide.Plus, tag = "radio-save-button") { Store.toggleLike(first) }
        }
    }) { itemsIndexed(list, key = { _, s -> s.id }) { i, s -> CoverCard(s.title, s.artist, s.cover, "station-$i", playing = Playback.current?.id == s.id, badge = "Live", onLong = { Nav.pickFor = Pick.song(s) }) { playNow(list, i) } } }
}

@Composable
fun PlaylistsScreen() {
    val fr = rememberEntryFocus()
    HeroPage("playlists-screen", R.drawable.tunes_playlists, "Your collection", "Playlists", "Your Playlists", {
        T("Pick up a mix or start a new one.", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("New Playlist", Lucide.Plus, true, "new-playlist-button", requester = fr) { Nav.newList = true }
            PillButton("Import from Spotify", Lucide.Download, tag = "import-spotify-button") { Nav.importLink = "" }
            PillButton("Sign Out", Lucide.LogOut, tag = "sign-out-button") { Account.signOut() }
        }
    }) {
        item { CoverCard("Liked Songs", "${Store.likes.size} songs", Store.likes.firstOrNull()?.cover ?: "", "playlist-liked", onLong = { Nav.pickFor = Pick.songs("Liked Songs", Store.likes) }) { Nav.go(Route.Liked) } }
        item { CoverCard("Recently Played", "${Store.recents.size} songs", Store.recents.firstOrNull()?.cover ?: "", "playlist-recents", onLong = { Nav.pickFor = Pick.songs("Recently Played", Store.recents) }) { Nav.go(Route.Recents) } }
        itemsIndexed(Store.lists, key = { _, x -> x.id }) { i, x -> CoverCard(x.name, "${x.tracks.size} songs", x.tracks.firstOrNull()?.cover ?: "", "user-playlist-$i", onLong = { Nav.pickFor = Pick.songs(x.name, x.tracks) }) { Nav.go(Route.UserListR(x.id)) } }
        itemsIndexed(Catalogue.moods, key = { _, m -> m.id }) { i, m ->
            val c = rememberLoad(m.mix.id) { Deezer.playlist(m.mix.id.removePrefix("pl:")).first.cover }
            CoverCard(m.mix.title, "Editor mix", c.value ?: "", "mix-$i", onLong = { Nav.pickFor = Pick.mixes(listOf(m.mix), m.mix.title) }) { Nav.go(Route.MixR(listOf(m.mix), "Mix  /  ${m.title}", m.mix.title)) }
        }
    }
}
