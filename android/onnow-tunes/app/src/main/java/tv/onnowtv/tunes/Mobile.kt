package tv.onnowtv.tunes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas

// The phone version: portrait, touch-first, same look and the same data as the TV app.

private val mp = 16.dp
private val M_TABS = listOf(
    NavItem("home", "Home", Lucide.House), NavItem("search", "Search", Lucide.Search), NavItem("charts", "Charts", Lucide.ListOrdered),
    NavItem("radio", "Radio", Lucide.Radio), NavItem("playlists", "Library", Lucide.Library),
)

@Composable
fun MobileApp() {
    BackHandler { if (!Nav.back()) Nav.exitAsk = true }
    Box(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.35f to Color.Transparent))) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Box(Modifier.weight(1f)) { MScreens() }
            AnimatedVisibility(Playback.current != null, enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) { MMini() }
            MBottomBar()
        }
        AnimatedVisibility(Nav.nowOpen, enter = fadeIn(tween(200)) + slideInVertically(tween(280)) { it / 6 }, exit = fadeOut(tween(160)) + slideOutVertically(tween(220)) { it / 6 }) { MPlayer() }
        Nav.pickFor?.let { PlaylistPicker(it) { Nav.pickFor = null } }
        if (Nav.newList) PlaylistPicker(null) { Nav.newList = false }
        Nav.importLink?.let { SpotifyImport(it) { Nav.importLink = null } }
        AnimatedVisibility(Nav.dj, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) { DjScreen() }
        if (Nav.account) AccountPanel()
        if (Nav.exitAsk) ExitAsk()
        MToast()
    }
}

@Composable
private fun BoxScope.MToast() {
    val msg = Playback.message
    LaunchedEffect(msg) { if (msg != null) { delay(3200); if (Playback.message == msg) Playback.message = null } }
    AnimatedVisibility(msg != null, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(bottom = 140.dp, start = 24.dp, end = 24.dp), enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.clip(CircleShape).background(Color(0xFF232A52)).padding(horizontal = 18.dp, vertical = 10.dp)) { T(msg ?: "", 13.sp, FontWeight.SemiBold, lines = 2) }
    }
}

@Composable
private fun MScreens() {
    val holder = rememberSaveableStateHolder()
    AnimatedContent(Nav.top, label = "mscreens", contentKey = { it.key }, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(110)) }) { r ->
        holder.SaveableStateProvider(r.key) {
            when (r) {
                is Route.Tab -> when (r.id) { "search" -> MSearch(); "charts" -> MCharts(); "radio" -> MRadio(); "playlists" -> MLibrary(); "artists" -> MArtists(); "podcasts" -> MPodcasts(); else -> MHome() }
                is Route.MixR -> MMix(r.mixes, r.kicker, r.title.replace("\n", " "))
                is Route.AlbumR -> {
                    val l = rememberLoad("album${r.id}") { Deezer.album(r.id) }; val v = l.value
                    MSongPage("album-screen", "Album", v?.first?.title ?: "", v?.let { "${it.first.artist} · ${it.second.size} songs" } ?: "", v?.first?.cover ?: "", v?.second, l)
                }
                is Route.ArtistR -> MArtist(r.id)
                Route.Liked -> MSongPage("list-screen", "Playlist", "Liked Songs", "${Store.likes.size} songs", Store.likes.firstOrNull()?.cover ?: "", Store.likes, null, "Songs you favourite in the player show up here.")
                Route.Recents -> MSongPage("list-screen", "Playlist", "Recently Played", "${Store.recents.size} songs", Store.recents.firstOrNull()?.cover ?: "", Store.recents, null, "Nothing played yet.")
                is Route.UserListR -> Store.lists.firstOrNull { it.id == r.id }?.let { MSongPage("list-screen", "Playlist", it.name, "${it.tracks.size} songs", it.tracks.firstOrNull()?.cover ?: "", it.tracks, null, "This playlist is empty. Use Playlist in the player to add the song that is playing.") }
                is Route.PodcastR -> { val l = rememberLoad(r.pod.id) { Podcasts.episodes(r.pod) }; MSongPage("podcast-screen", "Podcast", r.pod.title, r.pod.author, r.pod.cover, l.value, l, "No episodes found for this show.") }
                Route.Connect -> MHome()
            }
        }
    }
}

@Composable
private fun MBottomBar() {
    Column(Modifier.fillMaxWidth().background(Color(0xFF080B18))) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hair))
        Row(Modifier.fillMaxWidth().height(58.dp)) {
            M_TABS.forEach { item ->
                val on = Nav.tab == item.id
                Press({ Nav.tab(item.id) }, Modifier.weight(1f).fillMaxHeight(), "tunes-nav-${item.id}", shape = RoundedCornerShape(0.dp), lift = 1f, ring = false) { _ ->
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
private fun MMini() {
    val t = Playback.current ?: return
    Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth().height(56.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF151B33)).border(1.dp, Brand.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).testTag("tunes-mini-player"), verticalAlignment = Alignment.CenterVertically) {
        Press({ Nav.nowOpen = true }, Modifier.weight(1f).fillMaxHeight(), "tunes-mini-open", shape = RoundedCornerShape(0.dp), lift = 1f, ring = false) { _ ->
            Row(Modifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(t.cover, Modifier.size(40.dp), RoundedCornerShape(8.dp), 120)
                Spacer(Modifier.width(10.dp))
                Column {
                    T(t.title, 13.5.sp, FontWeight.Bold, modifier = Modifier.testTag("mini-player-title"))
                    T(if (Playback.buffering) "Loading…" else t.artist, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 1.dp))
                }
            }
        }
        IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "tunes-mini-toggle", 40.dp, filled = true) { Playback.toggle() }
        Spacer(Modifier.width(6.dp))
        IconBtn(Lucide.SkipForward, "tunes-mini-next", 40.dp) { Playback.next() }
        Spacer(Modifier.width(8.dp))
    }
}

@Composable
private fun MHead(title: String, kicker: String = "", back: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(start = if (back) 8.dp else mp, end = mp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) { IconBtn(Lucide.ArrowLeft, "back-button", 40.dp) { Nav.back() }; Spacer(Modifier.width(8.dp)) }
        Column { if (kicker.isNotEmpty()) Kicker(kicker); T(title, 28.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = if (kicker.isNotEmpty()) 4.dp else 0.dp), spacing = (-1).sp) }
    }
}

@Composable
private fun MShelf(title: String, kicker: String, content: LazyListScope.() -> Unit) {
    Row(Modifier.padding(start = mp, end = mp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) { T(title, 20.sp, FontWeight.Bold, spacing = (-0.4).sp); Spacer(Modifier.width(10.dp)); Mono(kicker, 8.sp, Brand, spacing = 1.8.sp) }
    LazyRow(contentPadding = PaddingValues(horizontal = mp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun MRow(title: String, sub: String, cover: String, tag: String, round: Boolean = false, playing: Boolean = false, trailing: String = "", number: Int = 0, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth(), tag, onLong = onLong, shape = RoundedCornerShape(10.dp), lift = 1f, ring = false) { _ ->
        Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = mp), verticalAlignment = Alignment.CenterVertically) {
            if (number > 0) Mono("%02d".format(number), 11.sp, if (playing) Brand else Txt3, Modifier.width(30.dp), spacing = 0.5.sp)
            Cover(cover, Modifier.size(46.dp), if (round) CircleShape else RoundedCornerShape(7.dp), 140)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { T(title, 14.5.sp, FontWeight.Bold, if (playing) BrandHi else Txt); T(sub, 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
            if (playing) EqBars(Playback.playing, Modifier.padding(start = 8.dp).size(14.dp)) else if (trailing.isNotEmpty()) Mono(trailing, 10.5.sp, Txt3, Modifier.padding(start = 8.dp), spacing = 0.5.sp, caps = false)
        }
    }
}

private fun LazyListScope.mSongs(tracks: List<Track>) {
    itemsIndexed(tracks, key = { i, t -> "$i-${t.id}" }) { i, t -> MRow(t.title, t.artist, t.cover, "track-row-$i", playing = Playback.current?.id == t.id, trailing = if (t.duration > 0) mmss(t.duration.toLong()) else "", number = i + 1, onLong = { Nav.pickFor = Pick.song(t) }) { playNow(tracks, i) } }
}

// ───────────────────────── Home ─────────────────────────

@Composable
private fun MHome() {
    val chart = rememberLoad("hero") { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second }
    val releases = rememberLoad("releases") { Deezer.newReleases() }
    val artists = rememberLoad("artists") { Deezer.topArtists() }
    val xmas = rememberLoad("xmas") { Deezer.playlists(Catalogue.christmas[0].id.removePrefix("pl:")) }
    val hero = RoundedCornerShape(18.dp)
    LazyColumn(Modifier.fillMaxSize().testTag("home-screen"), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = mp, end = mp, top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OtgLogo(112.dp, Modifier.weight(1f)) { Logo(false) }; DjButton(38.dp); Spacer(Modifier.width(10.dp)); AvatarButton(38.dp)
            }
        }
        item {
            Box(Modifier.padding(horizontal = mp).fillMaxWidth().height(214.dp).clip(hero).background(Surface).border(1.5.dp, Brush.linearGradient(listOf(Color(0xFF8B7BFF), Brand.copy(alpha = 0.5f))), hero).testTag("home-hero")) {
                Image(painterResource(R.drawable.tunes_christmas), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.CenterEnd)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x660B0A2A), 1f to Color(0xF20B0A2A))))
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    Kicker("Seasonal  /  Christmas")
                    T("Christmas Favourites", 27.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp), spacing = (-0.9).sp)
                    T("Play all your favourite Christmas songs here.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Play Christmas", Lucide.Play, tag = "hero-play-button", violet = true) { xmas.value?.takeIf { it.isNotEmpty() }?.let { playNow(it) } ?: run { Playback.message = "Still loading — try again in a moment" } }
                        PillButton("See Songs", Lucide.ListMusic, tag = "hero-songs-button") { openChristmas() }
                    }
                }
            }
        }
        val tracks = chart.value.orEmpty()
        item { MShelf("Trending Now", "Albums") { itemsIndexed(tracks.filter { it.albumId.isNotEmpty() }.distinctBy { it.albumId }.take(18), key = { _, t -> t.albumId }) { n, t -> CoverCard(t.album, t.artist, t.cover, "trending-$n", 136.dp, onLong = { Nav.pickFor = Pick.album(t.albumId, t.album) }) { Nav.go(Route.AlbumR(t.albumId)) } } } }
        item { MShelf("Top Charts", "Songs right now") { itemsIndexed(tracks.take(30), key = { n, t -> "$n${t.id}" }) { n, t -> CoverCard(t.title, t.artist, t.cover, "chart-$n", 136.dp, playing = Playback.current?.id == t.id, badge = "#${n + 1}", onLong = { Nav.pickFor = Pick.song(t) }) { playNow(tracks, n) } } } }
        item { MShelf("Top Artists", "Artist picks") { itemsIndexed(artists.value.orEmpty(), key = { _, a -> a.id }) { n, a -> CoverCard(a.name, "Artist", a.picture, "artist-$n", 112.dp, round = true, onLong = { Nav.pickFor = Pick.artist(a.id, a.name) }) { Nav.go(Route.ArtistR(a.id)) } } } }
        item { MShelf("New Releases", "Fresh this week") { itemsIndexed(releases.value.orEmpty(), key = { _, a -> a.id }) { n, a -> CoverCard(a.title, a.artist, a.cover, "release-$n", 136.dp, onLong = { Nav.pickFor = Pick.album(a.id, a.title) }) { Nav.go(Route.AlbumR(a.id)) } } } }
        item { MShelf("Top 100", "Countries & decades") { itemsIndexed(Catalogue.eras, key = { _, e -> e.id }) { _, e -> EraTile(e, "tunes-chart-${e.id}", 200.dp) } } }
        item { MShelf("Genres", "Christmas & more") {
            item { ChristmasTile("tunes-genre-christmas", 200.dp) }
            itemsIndexed(Catalogue.genres, key = { _, g -> g.id }) { _, g -> PhotoTile(g.label, "Genre", "${g.mixes.size} playlists", g.image, "tunes-genre-${g.id}", 200.dp, onLong = { Nav.pickFor = Pick.mixes(g.mixes, g.label) }) { Nav.go(Route.MixR(g.mixes, "Genre  /  ${g.label}", g.label)) } }
        } }
    }
}

// ───────────────────────── Song pages ─────────────────────────

@Composable
private fun MSongPage(tag: String, kicker: String, title: String, sub: String, cover: String, tracks: List<Track>?, load: Load<*>?, empty: String = "", round: Boolean = false,
                      chips: (@Composable () -> Unit)? = null, footer: (LazyListScope.() -> Unit)? = null) {
    LazyColumn(Modifier.fillMaxSize().testTag(tag), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                Cover(cover, Modifier.fillMaxWidth().height(300.dp).graphicsLayer { alpha = 0.4f }, RoundedCornerShape(0.dp), 24)
                Box(Modifier.fillMaxWidth().height(300.dp).background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.3f), 1f to Bg)))
                Column(Modifier.fillMaxWidth().padding(horizontal = mp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) { Box(Modifier.offset(x = (-8).dp)) { IconBtn(Lucide.ArrowLeft, "back-button", 40.dp) { Nav.back() } } }
                    Cover(cover, Modifier.padding(top = 4.dp).size(184.dp).border(1.dp, Color.White.copy(alpha = 0.16f), if (round) CircleShape else RoundedCornerShape(12.dp)), if (round) CircleShape else RoundedCornerShape(12.dp), 600)
                    Kicker(kicker, Modifier.padding(top = 16.dp))
                    T(title, if (title.length > 24) 22.sp else 28.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp), lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center, spacing = (-0.9).sp)
                    T(sub, 13.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 5.dp))
                    if (!tracks.isNullOrEmpty()) Row(Modifier.padding(top = 14.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Play All", Lucide.Play, true, "play-all-button") { playNow(tracks.toList()) }
                        PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { playNow(tracks.toList().shuffled()) }
                    }
                }
            }
        }
        if (chips != null) item { chips() }
        if (tracks == null) { if (load != null) item { Loaded(load) {} } }
        else if (tracks.isEmpty()) item { T(empty, 14.sp, FontWeight.Medium, Txt3, Modifier.padding(horizontal = 24.dp, vertical = 24.dp), lines = 4) }
        else mSongs(tracks.toList())
        footer?.invoke(this)
    }
}

@Composable
private fun MChip(label: String, on: Boolean, tag: String, icon: ImageVector? = null, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1f, ring = false) { _ ->
        Row(Modifier.height(36.dp).background(if (on) BrandHi else Color.White.copy(alpha = 0.07f)).then(if (on) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) { Icon(icon, null, Modifier.size(14.dp), tint = if (on) Ink else Txt); Spacer(Modifier.width(7.dp)) }
            T(label, 12.5.sp, FontWeight.Bold, if (on) Ink else Txt)
        }
    }
}

@Composable
private fun MMix(mixes: List<Mix>, kicker: String, title: String) {
    var sel by remember { mutableIntStateOf(0) }
    val mix = mixes[sel]
    val l = rememberLoad(mix.id) { Deezer.playlists(mix.id.removePrefix("pl:")) }
    val tracks = l.value
    MSongPage("mix-screen", kicker, title.ifEmpty { mix.title }, if (tracks != null) "${tracks.size} songs · original recordings" else "Loading…", tracks?.firstOrNull()?.cover ?: "", tracks, l,
        chips = if (mixes.size > 1) ({ LazyRow(contentPadding = PaddingValues(horizontal = mp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(mixes) { i, m -> MChip(m.title, i == sel, "mix-chip-$i") { sel = i } } } }) else null)
}

@Composable
private fun MArtist(id: String) {
    val l = rememberLoad("artist$id") { coroutineScope {
        val a = async { Deezer.artist(id) }; val t = async { Deezer.artistTop(id) }; val al = async { runCatching { Deezer.artistAlbums(id) }.getOrDefault(emptyList()) }
        Triple(a.await(), t.await(), al.await())
    } }
    val v = l.value
    MSongPage("artist-screen", "Artist", v?.first?.name ?: "", v?.let { "${it.second.size} top songs · ${it.third.size} albums" } ?: "", v?.first?.picture ?: "", v?.second, l, round = true, footer = {
        val albums = v?.third.orEmpty()
        if (albums.isNotEmpty()) item { MShelf("Albums & singles", "Discography") { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, listOf(a.year, a.artist).filter { it.isNotEmpty() }.joinToString(" · "), a.cover, "artist-album-$i", 136.dp, onLong = { Nav.pickFor = Pick.album(a.id, a.title) }) { Nav.go(Route.AlbumR(a.id)) } } } }
    })
}

// ───────────────────────── Tabs ─────────────────────────

@Composable
private fun MCharts() {
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize().testTag("charts-screen"), contentPadding = PaddingValues(start = mp, end = mp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(2) }) { Box(Modifier.offset(x = -mp)) { MHead("Charts", "Top 100") } }
        item(key = "christmas") { ChristmasTile("tunes-chart-christmas", 173.dp) }
        gridItemsIndexed(Catalogue.eras, key = { _, e -> e.id }) { _, e -> EraTile(e, "tunes-chart-${e.id}", 173.dp) }
        item(span = { GridItemSpan(2) }) { T("Genres", 20.sp, FontWeight.Bold, modifier = Modifier.padding(top = 10.dp)) }
        gridItemsIndexed(Catalogue.genres, key = { _, g -> g.id }) { _, g -> PhotoTile(g.label, "Genre", "${g.mixes.size} playlists", g.image, "tunes-genre-${g.id}", 173.dp, onLong = { Nav.pickFor = Pick.mixes(g.mixes, g.label) }) { Nav.go(Route.MixR(g.mixes, "Genre  /  ${g.label}", g.label)) } }
    }
}

@Composable
private fun MArtists() {
    val l = rememberLoad("artists") { Deezer.topArtists() }
    Column(Modifier.fillMaxSize().testTag("artists-screen")) {
        MHead("Artists", "Popular right now", back = true)
        val v = l.value
        if (v == null) Loaded(l) {} else LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = mp, end = mp, top = 8.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(13.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            gridItemsIndexed(v, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "artist-$i", 110.dp, round = true, onLong = { Nav.pickFor = Pick.artist(a.id, a.name) }) { Nav.go(Route.ArtistR(a.id)) } }
        }
    }
}

@Composable
private fun MPodcasts() {
    val l = rememberLoad("pods") { Podcasts.top() }
    Column(Modifier.fillMaxSize().testTag("podcasts-screen")) {
        MHead("Podcasts", "Popular shows", back = true)
        val v = l.value
        if (v == null) Loaded(l) {} else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = mp, end = mp, top = 8.dp, bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            gridItemsIndexed(v, key = { _, p -> p.id }) { i, p -> CoverCard(p.title, p.author, p.cover, "podcast-$i", 173.dp, onLong = { Nav.pickFor = Pick.podcast(p) }) { Nav.go(Route.PodcastR(p)) } }
        }
    }
}

@Composable
private fun MRadio() {
    val l = rememberLoad("radio-au") { Radio.country("AU") }
    Column(Modifier.fillMaxSize().testTag("radio-screen")) {
        MHead("Radio", "Live stations")
        val v = l.value
        if (v == null) Loaded(l) {} else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            itemsIndexed(v, key = { _, s -> s.id }) { i, s -> MRow(s.title, s.artist.ifEmpty { "Live radio" }, s.cover, "station-$i", playing = Playback.current?.id == s.id, trailing = "LIVE", onLong = { Nav.pickFor = Pick.song(s) }) { playNow(v, i) } }
        }
    }
}

@Composable
private fun MLink(title: String, sub: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    Press(onClick, Modifier.fillMaxWidth(), tag, shape = RoundedCornerShape(10.dp), lift = 1f, ring = false) { _ ->
        Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = mp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(46.dp).background(Brush.linearGradient(listOf(Color(0xFF2A2470), Color(0xFF123847))), RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(19.dp), tint = BrandHi) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { T(title, 14.5.sp, FontWeight.Bold); T(sub, 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
            Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = Txt3)
        }
    }
}

@Composable
private fun MLibrary() {
    LazyColumn(Modifier.fillMaxSize().testTag("playlists-screen"), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MHead("Library", "Your collection") }
        item { MLink("Liked Songs", "${Store.likes.size} songs", Lucide.Heart, "playlist-liked") { Nav.go(Route.Liked) } }
        item { MLink("Recently Played", "${Store.recents.size} songs", Lucide.Clock, "playlist-recents") { Nav.go(Route.Recents) } }
        item { MLink("Artists", "Popular right now", Lucide.User, "library-artists") { Nav.go(Route.Tab("artists")) } }
        item { MLink("Podcasts", "Popular shows", Lucide.Mic, "library-podcasts") { Nav.go(Route.Tab("podcasts")) } }
        item {
            Row(Modifier.fillMaxWidth().padding(start = mp, end = mp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Your Playlists", 20.sp, FontWeight.Bold, modifier = Modifier.weight(1f), spacing = (-0.4).sp)
                PillButton("New", Lucide.Plus, true, "new-playlist-button") { Nav.newList = true }
            }
        }
        item { MLink("Import from Spotify", "Paste a playlist's Share link", Lucide.Download, "import-spotify-button") { Nav.importLink = "" } }
        if (Store.lists.isEmpty()) item { T("No playlists yet. Tap New, or use Playlist in the player while a song is on.", 13.5.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 10.dp), lines = 3) }
        itemsIndexed(Store.lists.toList(), key = { _, x -> x.id }) { i, x -> MRow(x.name, "${x.tracks.size} songs", x.tracks.firstOrNull()?.cover ?: "", "user-playlist-$i", onLong = { Nav.pickFor = Pick.songs(x.name, x.tracks) }) { Nav.go(Route.UserListR(x.id)) } }
        item { MLink("Sign Out", if (Account.user.isNotEmpty()) "Signed in as ${Account.user}" else "Switch account", Lucide.LogOut, "sign-out-button") { Account.signOut() } }
        item { MShelf("Editor mixes", "Moods") { itemsIndexed(Catalogue.moods, key = { _, m -> m.id }) { i, m ->
            val c = rememberLoad(m.mix.id) { Deezer.playlist(m.mix.id.removePrefix("pl:")).first.cover }
            CoverCard(m.mix.title, m.title, c.value ?: "", "mix-$i", 136.dp, onLong = { Nav.pickFor = Pick.mixes(listOf(m.mix), m.mix.title) }) { Nav.go(Route.MixR(listOf(m.mix), "Mix  /  ${m.title}", m.mix.title)) }
        } } }
    }
}

// ───────────────────────── Search ─────────────────────────

private class MHit(val title: String, val sub: String, val cover: String, val round: Boolean = false, val pick: Pick? = null, val go: () -> Unit)

@Composable
private fun MSearch() {
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(350); shown = q.trim() } }
    val res = rememberLoad(shown) { if (shown.isEmpty()) emptyList() else coroutineScope {
        val t = async { runCatching { Deezer.searchTracks(shown, 12) }.getOrDefault(emptyList()) }; val al = async { runCatching { Deezer.searchAlbums(shown) }.getOrDefault(emptyList()) }; val ar = async { runCatching { Deezer.searchArtists(shown) }.getOrDefault(emptyList()) }
        val po = async { runCatching { Podcasts.search(shown) }.getOrDefault(emptyList()) }; val ra = async { runCatching { Radio.search(shown) }.getOrDefault(emptyList()) }
        val tracks = t.await(); val stations = ra.await()
        listOf(
            "Songs" to tracks.take(8).mapIndexed { i, x -> MHit(x.title, "Song · ${x.artist}", x.cover, pick = Pick.song(x)) { playNow(tracks, i) } },
            "Artists" to ar.await().take(4).map { MHit(it.name, "Artist", it.picture, true, Pick.artist(it.id, it.name)) { Nav.go(Route.ArtistR(it.id)) } },
            "Albums" to al.await().take(5).map { MHit(it.title, "Album · ${it.artist}", it.cover, pick = Pick.album(it.id, it.title)) { Nav.go(Route.AlbumR(it.id)) } },
            "Podcasts" to po.await().take(4).map { MHit(it.title, "Podcast · ${it.author}", it.cover, pick = Pick.podcast(it)) { Nav.go(Route.PodcastR(it)) } },
            "Radio" to stations.take(4).mapIndexed { i, x -> MHit(x.title, "Radio · ${x.artist}", x.cover, pick = Pick.song(x)) { playNow(stations, i) } },
        ).filter { it.second.isNotEmpty() }
    } }
    Column(Modifier.fillMaxSize().testTag("search-screen")) {
        MHead("Search", "Find something to play")
        Row(Modifier.padding(horizontal = mp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF10162C)).border(1.5.dp, Brand.copy(alpha = 0.7f), RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Search, null, Modifier.size(16.dp), tint = Txt2); Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) T("Songs, albums, artists, podcasts, radio", 14.5.sp, FontWeight.Medium, Txt3)
                BasicTextField(q, { q = it }, Modifier.fillMaxWidth().testTag("search-input"), singleLine = true, textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), cursorBrush = SolidColor(Brand),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { kb?.hide() }))
            }
            if (q.isNotEmpty()) IconBtn(Lucide.X, "search-clear", 32.dp, Txt2) { q = "" }
        }
        val v = res.value
        if (shown.isEmpty()) T("Type a song, an artist, an album, a podcast or a radio station.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 20.dp), lines = 3)
        else if (v == null) Loaded(res) {}
        else if (v.isEmpty()) T("Nothing found for \"$shown\".", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = mp, vertical = 20.dp), lines = 2)
        else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            v.forEach { (name, hits) ->
                item(key = "h$name") { Kicker(name, Modifier.padding(start = mp, top = 16.dp, bottom = 6.dp)) }
                itemsIndexed(hits, key = { i, _ -> "$name$i" }) { i, h -> MRow(h.title, h.sub, h.cover, "result-${name.lowercase()}-$i", h.round, onLong = h.pick?.let { pk -> { Nav.pickFor = pk } }) { kb?.hide(); h.go() } }
            }
        }
    }
}

// ───────────────────────── Player ─────────────────────────

@Composable
private fun MPlayer() {
    val t = Playback.current ?: run { LaunchedEffect(Unit) { Nav.nowOpen = false }; return }
    val pos = rememberPos()
    val song = t.kind == "song"
    val live = t.kind == "radio"
    var pane by remember { mutableStateOf("art") }
    var swipe by remember { mutableFloatStateOf(0f) }
    val slide by androidx.compose.animation.core.animateFloatAsState(swipe, if (swipe == 0f) tween(220) else tween(0), label = "swipe")
    Box(Modifier.fillMaxSize().clipToBounds().background(Bg).pointerInput(Unit) { detectTapGestures { } }.testTag("now-playing-screen")) {
        Cover(t.cover, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f; scaleX = 1.6f; scaleY = 1.6f }, RoundedCornerShape(0.dp), 20)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.6f), Bg.copy(alpha = 0.55f), Bg.copy(alpha = 0.94f)))))
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 22.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Lucide.ChevronDown, "player-close-button", 42.dp) { Nav.nowOpen = false }
                Mono(if (live) "Live radio" else if (Dj.active) "My DJ" else "Now playing", 10.sp, if (Dj.active && !live) DjBlue else Brand, Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally), spacing = 2.6.sp)
                IconBtn(Lucide.Disc3, "player-skin-button", 42.dp) { Store.cycleSkin() }
                Spacer(Modifier.width(8.dp))
                IconBtn(Lucide.Heart, "player-like-button", 42.dp, if (Store.liked(t)) Brand else Txt) { Store.toggleLike(t) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                when (if (song) pane else if (pane == "queue") "queue" else "art") {
                    "lyrics" -> LyricsPane(t, pos, Modifier.fillMaxSize())
                    "queue" -> LazyColumn(Modifier.fillMaxSize().testTag("queue-list")) {
                        val from = Playback.index + 1
                        item { T("Up Next", 22.sp, FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp)) }
                        itemsIndexed(Playback.queue.drop(from), key = { i, x -> "$i${x.id}" }) { i, x -> Box(Modifier.offset(x = -mp)) { MRow(x.title, x.artist, x.cover, "queue-row-$i", number = from + i + 1, onLong = { Nav.pickFor = Pick.song(x) }) { Playback.jump(from + i) } } }
                    }
                    else -> BoxWithConstraints(Modifier.fillMaxSize().testTag("player-art-swipe").pointerInput(Unit) {
                        // Swipe the cover: left = next song, right = the one before.
                        detectHorizontalDragGestures(onDragEnd = { val d = swipe; swipe = 0f; if (d < -size.width * 0.18f) Playback.next() else if (d > size.width * 0.18f) Playback.back() }, onDragCancel = { swipe = 0f }) { _, dx -> swipe += dx }
                    }, contentAlignment = Alignment.Center) {
                        Art(t, if (Store.skin == 0) minOf(maxWidth, maxHeight / 1.3f) else minOf(maxWidth, maxHeight), Modifier.graphicsLayer { translationX = slide; alpha = 1f - (kotlin.math.abs(slide) / size.width).coerceIn(0f, 0.6f) })
                    }
                }
            }
            T(t.title, if (t.title.length > 26) 21.sp else 26.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("player-title"), lines = 2, spacing = (-0.8).sp)
            T(if (Playback.buffering) "Loading…" else t.artist, 16.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 4.dp, bottom = 12.dp).testTag("player-artist"))
            Scrubber(pos, live, Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconBtn(Lucide.Shuffle, "player-shuffle-button", 44.dp, if (Playback.shuffle) Brand else Txt) { Playback.toggleShuffle() }
                IconBtn(Lucide.SkipBack, "player-prev-button", 54.dp) { Playback.prev() }
                Box(contentAlignment = Alignment.Center) {
                    IconBtn(if (Playback.playing) Lucide.Pause else Lucide.Play, "player-play-button", 72.dp, filled = true) { Playback.toggle() }
                    if (Playback.buffering) Spinner(size = 84.dp)
                }
                IconBtn(Lucide.SkipForward, "player-next-button", 54.dp) { Playback.next() }
                IconBtn(if (Playback.repeat == 2) Lucide.Repeat1 else Lucide.Repeat, "player-repeat-button", 44.dp, if (Playback.repeat > 0) Brand else Txt) { Playback.cycleRepeat() }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                if (song) MChip("Lyrics", pane == "lyrics", "player-lyrics-button", Lucide.Info) { pane = if (pane == "lyrics") "art" else "lyrics" }
                MChip("Up Next", pane == "queue", "player-queue-button", Lucide.ListMusic) { pane = if (pane == "queue") "art" else "queue" }
                if (song) MChip("Playlist", false, "player-add-button", Lucide.Plus) { Nav.pickFor = Pick.song(t) }
            }
        }
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { DjNextCard(pos, 58.dp) }
    }
}

/** The On The Go mark shown on phones. Its artwork sits on black, so it is laid over the page with a screen blend. */
@Composable
fun OtgLogo(width: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, fallback: @Composable () -> Unit) {
    var failed by remember { mutableStateOf(false) }
    Box(modifier) {
        if (failed) fallback()
        else coil.compose.AsyncImage(coil.request.ImageRequest.Builder(androidx.compose.ui.platform.LocalContext.current).data("https://customer-assets-jt897jd0.emergentagent.net/job_rebrand-app-5/artifacts/92bb3e24ac9a12cd_Screenshot_20261218_190615_ChatGPT.jpg").size(900).build(), "On The Go. Powered by On Now TV",
            Modifier.size(width, width * 0.514f).testTag("on-the-go-logo").drawWithContent {
                drawIntoCanvas { c -> c.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height), androidx.compose.ui.graphics.Paint().apply { blendMode = androidx.compose.ui.graphics.BlendMode.Screen }); drawContent(); c.restore() }
            }, contentScale = androidx.compose.ui.layout.ContentScale.Fit, onError = { failed = true })
    }
}
