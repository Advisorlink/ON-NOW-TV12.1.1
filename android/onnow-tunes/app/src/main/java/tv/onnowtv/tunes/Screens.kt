package tv.onnowtv.tunes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Room under every scrolling page so the last row clears the mini player. */
val bottomGap: Dp @Composable get() = if (LocalTv.current) 40.dp else if (Playback.current != null) 96.dp else 28.dp

@Composable
fun PageTitle(title: String, sub: String = "") {
    Column(Modifier.padding(start = pad, end = pad, top = if (LocalTv.current) 26.dp else 20.dp, bottom = 6.dp)) {
        T(title, if (LocalTv.current) 44.sp else 30.sp, FontWeight.ExtraBold, spacing = (-1.6).sp)
        if (sub.isNotEmpty()) Mono(sub, if (LocalTv.current) 10.5.sp else 9.sp, Txt2, Modifier.padding(top = 10.dp), spacing = 2.6.sp)
    }
}

/** A playlist card that fetches its own cover the first time it is shown. */
@Composable
fun MixCard(mix: Mix, tag: String, karaoke: Boolean = false, width: Dp = if (LocalTv.current) 162.dp else 140.dp) {
    val l = rememberLoad(mix.id) { if (mix.cover.isNotEmpty()) mix.cover else Deezer.playlist(mix.id.removePrefix("pl:")).first.cover }
    CoverCard(mix.title, mix.subtitle.ifEmpty { if (karaoke) "Sing along" else "Playlist" }, l.value ?: "", tag, width = width) { Nav.go(Route.MixR(listOf(mix.copy(cover = l.value ?: "")), if (karaoke) "Karaoke" else "Playlist", karaoke)) }
}

private fun moodIcon(n: String) = when (n) { "moon" -> Lucide.Moon; "flame" -> Lucide.Flame; "heart" -> Lucide.Heart; "headphones" -> Lucide.Headphones; "zap" -> Lucide.Zap; else -> Lucide.Sun }

@Composable
fun HomeScreen() {
    val tv = LocalTv.current
    val chart = rememberLoad("hero") { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second }
    val releases = rememberLoad("releases") { Deezer.newReleases() }
    val artists = rememberLoad("artists") { Deezer.topArtists() }
    val fr = rememberEntryFocus(chart.value != null)
    val gap = if (tv) 16.dp else 12.dp
    LazyColumn(Modifier.fillMaxSize().testTag("home-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item { Loaded(chart) { tracks -> Hero(tracks.take(4), tracks, fr) } }
        chart.value?.let { tracks ->
            val albums = tracks.filter { it.albumId.isNotEmpty() }.distinctBy { it.albumId }.take(16)
            item { Shelf("Trending Now", "Trending") { itemsIndexed(albums, key = { _, t -> t.albumId }) { i, t -> CoverCard(t.album, t.artist, t.cover, "trending-$i") { Nav.go(Route.AlbumR(t.albumId)) } } } }
            item { Shelf("Top Charts", "Hot 100") { itemsIndexed(tracks.take(24), key = { i, t -> "$i${t.id}" }) { i, t -> CoverCard(t.title, t.artist, t.cover, "chart-$i", playing = Playback.current?.id == t.id, onLong = { Nav.menuFor = t }) { Playback.play(tracks, i) } } } }
        }
        item { ShelfTitle("Top Artists", "Artists"); Loaded(artists) { list -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(gap)) { itemsIndexed(list, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "artist-$i", round = true, width = if (tv) 160.dp else 124.dp) { Nav.go(Route.ArtistR(a.id)) } } } } }
        item { ShelfTitle("New Releases", "Fresh"); Loaded(releases) { list -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(gap)) { itemsIndexed(list, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, a.artist, a.cover, "release-$i") { Nav.go(Route.AlbumR(a.id)) } } } } }
        item {
            Shelf("Charts & Eras", "Top 100 & decades") { items(Catalogue.eras, key = { it.id }) { e -> PhotoTile(e.title, e.subtitle, e.image, "tunes-chart-${e.id}", Modifier.width(if (tv) 290.dp else 230.dp).height(if (tv) 150.dp else 124.dp), e.flag) { Nav.go(Route.MixR(e.mixes, "Chart", title = e.title)) } } }
        }
        item {
            Shelf("Moods", "How do you feel") { items(Catalogue.moods, key = { it.id }) { m ->
                val shape = RoundedCornerShape(12.dp)
                Press({ Nav.go(Route.MixR(listOf(m.mix), "Mood", title = m.title)) }, Modifier.size(if (tv) 150.dp else 128.dp), "tunes-mood-${m.id}", shape = shape, lift = 1.05f) { _ ->
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(m.a), Color(m.b)))))
                    Box(Modifier.align(Alignment.BottomEnd).offset(x = 8.dp, y = 10.dp).size(96.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) { Icon(moodIcon(m.icon), null, Modifier.size(34.dp), tint = Color.White.copy(alpha = 0.6f)) }
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xB3060112))))
                    Column(Modifier.align(Alignment.BottomStart).padding(13.dp)) { T(m.title, 13.sp, FontWeight.Bold); Mono(m.subtitle, 8.sp, Txt2, Modifier.padding(top = 5.dp), spacing = 1.6.sp) }
                }
            } }
        }
        item { ShelfTitle("Browse Genres") }
        val per = if (tv) 5 else 2
        items(Catalogue.genres.chunked(per)) { row ->
            Row(Modifier.padding(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { g -> PhotoTile(g.label, "", g.image, "tunes-genre-${g.id}", Modifier.weight(1f).height(if (tv) 146.dp else 96.dp)) { Nav.go(Route.MixR(g.mixes, "Genre", title = g.label)) } }
                repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Hero(slides: List<Track>, all: List<Track>, fr: FocusRequester) {
    val tv = LocalTv.current
    var i by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, slides.size) { while (!focused && slides.size > 1) { delay(8000); i = (i + 1) % slides.size } }
    val t = slides.getOrNull(i) ?: return
    Box(Modifier.fillMaxWidth().height(if (tv) 400.dp else 330.dp).onFocusChanged { focused = it.hasFocus }) {
        androidx.compose.animation.Crossfade(t.cover, animationSpec = androidx.compose.animation.core.tween(700), label = "hero") { c -> Cover(c, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 32) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg.copy(alpha = 0.96f), Bg.copy(alpha = 0.55f), Bg.copy(alpha = 0.35f)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.5f), 0.55f to Color.Transparent, 1f to Bg)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = pad, end = pad, bottom = if (tv) 40.dp else 22.dp).fillMaxWidth(if (tv) 0.62f else 1f)) {
            Mono("Trending  ·  Now playing", 9.5.sp, Brand, spacing = 3.sp)
            T(t.title, if (tv) 58.sp else 34.sp, FontWeight.ExtraBold, Brand, Modifier.padding(top = 10.dp), lines = 2, spacing = (-2).sp)
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                T(t.artist, 13.sp, FontWeight.SemiBold, Brand); T("   ·   ", 13.sp, FontWeight.Medium, Txt3)
                T(t.album, 13.sp, FontWeight.Medium, Txt2, Modifier.weight(1f, fill = false)); T("   ·   ", 13.sp, FontWeight.Medium, Txt3)
                T("${(t.duration + 30) / 60} min", 13.sp, FontWeight.Medium, Txt2)
            }
            T("From the album \"${t.album}\". Streaming now on ON NOW TV Tunes.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 14.dp), lines = 2)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Play", Lucide.Play, primary = true, tag = "hero-play-button", requester = fr) { Playback.play(all, all.indexOfFirst { it.id == t.id }.coerceAtLeast(0)) }
                if (t.albumId.isNotEmpty()) PillButton("More Info", Lucide.Info, tag = "hero-info-button") { Nav.go(Route.AlbumR(t.albumId)) }
                if (tv) PillButton(if (Store.liked(t)) "In Library" else "Add to Library", if (Store.liked(t)) Lucide.Check else Lucide.Plus, tag = "hero-like-button") { Store.toggleLike(t) }
            }
        }
        if (tv) {
            Cover(t.cover, Modifier.align(Alignment.CenterEnd).padding(end = 78.dp, top = 20.dp).size(238.dp).border(3.dp, Color.White, RoundedCornerShape(10.dp)), RoundedCornerShape(10.dp), 600)
            Row(Modifier.align(Alignment.BottomEnd).padding(end = 58.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                slides.indices.forEach { n -> Box(Modifier.width(if (n == i) 24.dp else 6.dp).height(3.dp).clip(CircleShape).background(if (n == i) Brand else Color.White.copy(alpha = 0.3f))) }
            }
        }
    }
}

// ───────────────────────── Lists of songs ─────────────────────────

@Composable
private fun EmptyNote(text: String) = T(text, 14.sp, FontWeight.Medium, Txt3, Modifier.padding(horizontal = pad, vertical = 26.dp), lines = 3)

private fun startAt(tracks: List<Track>, i: Int, karaoke: Boolean) {
    if (karaoke) { Playback.play(listOf(tracks[i].copy(kind = "karaoke"))); Nav.stageOpen = true } else Playback.play(tracks, i)
}

private fun LazyListScope.trackRows(tracks: List<Track>, showCover: Boolean = true, karaoke: Boolean = false, limit: Int = Int.MAX_VALUE) {
    itemsIndexed(tracks.take(limit), key = { i, t -> "$i-${t.id}" }) { i, t -> TrackRow(t, i + 1, "track-row-$i", showCover, onMore = { Nav.menuFor = t }) { startAt(tracks, i, karaoke) } }
}

private fun total(tracks: List<Track>): String = "${tracks.size} songs"

/**
 * The classic Tunes song page. TV: artwork, big title and Play All on the left, the song list on the right.
 * Phone: the same blocks stacked.
 */
@Composable
fun SongPage(tag: String, kicker: String, title: String, line: String, desc: String, cover: String, tracks: List<Track>?, load: Load<*>?, empty: String = "",
             karaoke: Boolean = false, round: Boolean = false, showCover: Boolean = true, chips: (@Composable () -> Unit)? = null,
             extra: (@Composable RowScope.() -> Unit)? = null, footer: (LazyListScope.() -> Unit)? = null) {
    val tv = LocalTv.current
    val fr = rememberEntryFocus(!tracks.isNullOrEmpty())
    val info: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Cover(cover, Modifier.size(if (tv) 280.dp else 170.dp), if (round) CircleShape else RoundedCornerShape(14.dp), 600)
            Mono(kicker, 9.sp, Brand, Modifier.padding(top = 18.dp), spacing = 3.sp)
            T(title.uppercase(), if (tv) (if (title.length > 16) 30.sp else 40.sp) else 26.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp), lines = 2, spacing = (-1.2).sp)
            if (line.isNotEmpty()) T(line.uppercase(), 13.5.sp, FontWeight.SemiBold, Brand, Modifier.padding(top = 8.dp))
            if (desc.isNotEmpty()) T(desc, 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 10.dp), lines = 2)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!tracks.isNullOrEmpty() && !karaoke) {
                    PillButton("Play All", Lucide.Play, true, "play-all-button", requester = fr) { Playback.play(tracks.toList()) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { Playback.shuffled(tracks.toList()) }
                }
                extra?.invoke(this)
            }
        }
    }
    val rows: LazyListScope.() -> Unit = {
        if (chips != null) item { chips() }
        if (tracks == null) { if (load != null) item { Loaded(load) {} } }
        else if (tracks.isEmpty()) item { EmptyNote(empty) }
        else trackRows(tracks.toList(), showCover, karaoke)
        footer?.invoke(this)
    }
    Box(Modifier.fillMaxSize().testTag(tag)) {
        Cover(cover, Modifier.fillMaxWidth().height(if (tv) 520.dp else 380.dp).graphicsLayer { alpha = 0.5f }, RoundedCornerShape(0.dp), 24)
        Box(Modifier.fillMaxWidth().height(if (tv) 521.dp else 381.dp).background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.35f), 1f to Bg)))
        if (tv) Row(Modifier.fillMaxSize().padding(start = pad, end = 26.dp)) {
            info(Modifier.width(330.dp).padding(top = 22.dp))
            Spacer(Modifier.width(26.dp))
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(top = 20.dp, bottom = bottomGap), content = rows)
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottomGap)) {
            item { info(Modifier.padding(start = pad, end = pad, top = 22.dp, bottom = 14.dp)) }
            rows()
        }
    }
}

@Composable
private fun MixChips(mixes: List<Mix>, sel: Int, onPick: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(start = if (LocalTv.current) 4.dp else pad, end = 12.dp, top = 6.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(mixes) { i, m ->
            Press({ onPick(i) }, tag = "mix-chip-$i", shape = CircleShape, lift = 1.05f) { f ->
                Box(Modifier.height(34.dp).background(if (i == sel) Brand else Color.White.copy(alpha = if (f) 0.18f else 0.08f)).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) { T(m.title, 12.5.sp, FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun MixScreen(mixes: List<Mix>, kicker: String, title: String, karaoke: Boolean) {
    var sel by remember { mutableIntStateOf(0) }
    val mix = mixes[sel]
    val l = rememberLoad(mix.id) { Deezer.playlist(mix.id.removePrefix("pl:")) }
    val v = l.value
    SongPage("mix-screen", kicker, title.ifEmpty { mix.title }, if (v != null) "${v.second.size} songs · updated daily" else "", if (karaoke) "Pick a song to sing." else "Original recordings only · ${mix.title}",
        v?.first?.cover ?: mix.cover, v?.second, l, karaoke = karaoke, chips = if (mixes.size > 1) ({ MixChips(mixes, sel) { sel = it } }) else null)
}

@Composable
fun AlbumScreen(id: String) {
    val l = rememberLoad("album$id") { Deezer.album(id) }
    val v = l.value
    SongPage("album-screen", "Album", v?.first?.title ?: "", v?.let { total(it.second) + (if (it.first.year.isNotEmpty()) " · ${it.first.year}" else "") } ?: "", v?.first?.artist ?: "", v?.first?.cover ?: "", v?.second, l, showCover = false,
        extra = { v?.second?.firstOrNull()?.artistId?.takeIf { it.isNotEmpty() }?.let { aid -> PillButton("Artist", Lucide.User, tag = "album-artist-button") { Nav.go(Route.ArtistR(aid)) } } })
}

/** Liked songs, recently played and the listener's own playlists. */
@Composable
fun ListScreen(title: String, sub: String, cover: String, tracks: List<Track>, empty: String) {
    SongPage("list-screen", if (title == "Liked Songs") "Library" else "Playlist", title, total(tracks), "Saved on this device", cover.ifEmpty { tracks.firstOrNull()?.cover ?: "" }, tracks, null, empty)
}

@Composable
fun ArtistScreen(id: String) {
    val tv = LocalTv.current
    val l = rememberLoad("artist$id") { coroutineScope {
        val a = async { Deezer.artist(id) }; val t = async { Deezer.artistTop(id) }
        val al = async { runCatching { Deezer.artistAlbums(id) }.getOrDefault(emptyList()) }; val r = async { runCatching { Deezer.related(id) }.getOrDefault(emptyList()) }
        listOf(a.await(), t.await(), al.await(), r.await())
    } }
    val v = l.value
    val artist = v?.get(0) as? Artist
    @Suppress("UNCHECKED_CAST") val top = v?.get(1) as? List<Track>
    @Suppress("UNCHECKED_CAST") val albums = (v?.get(2) as? List<Album>).orEmpty()
    @Suppress("UNCHECKED_CAST") val related = (v?.get(3) as? List<Artist>).orEmpty()
    SongPage("artist-screen", "Artist", artist?.name ?: "", top?.let { "${it.size} top songs" } ?: "", if (albums.isNotEmpty()) "${albums.size} albums & singles" else "", artist?.picture ?: "", top, l, round = true, footer = {
        if (albums.isNotEmpty()) item { ShelfTitle("Albums & Singles", "Discography"); LazyRow(contentPadding = PaddingValues(start = if (tv) 4.dp else pad, end = 16.dp, top = 6.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, listOf(a.year, a.artist).filter { it.isNotEmpty() }.joinToString(" · "), a.cover, "artist-album-$i", width = 150.dp) { Nav.go(Route.AlbumR(a.id)) } } } }
        if (related.isNotEmpty()) item { ShelfTitle("Fans Also Like", "Related"); LazyRow(contentPadding = PaddingValues(start = if (tv) 4.dp else pad, end = 16.dp, top = 6.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { itemsIndexed(related, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "related-$i", round = true, width = 130.dp) { Nav.go(Route.ArtistR(a.id)) } } } }
    })
}

// ───────────────────────── Search ─────────────────────────

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, tag: String, modifier: Modifier = Modifier, requester: FocusRequester? = null, icon: ImageVector = Lucide.Search, onDone: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val kb = LocalSoftwareKeyboardController.current
    val shape = RoundedCornerShape(14.dp)
    Row(modifier.height(if (LocalTv.current) 56.dp else 52.dp).clip(shape).background(Color(0xFF2B0A4A)).border(if (focused) 2.dp else 1.dp, Brand.copy(alpha = if (focused) 1f else 0.55f), shape).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (focused) Brand else Txt3)
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(hint, 15.sp, FontWeight.Medium, Color.White.copy(alpha = 0.42f))
            BasicTextField(value, onChange, (if (requester != null) Modifier.focusRequester(requester) else Modifier).fillMaxWidth().testTag(tag).onFocusChanged { focused = it.isFocused },
                singleLine = true, textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), cursorBrush = SolidColor(Brand),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { kb?.hide(); onDone() }))
        }
        if (value.isNotEmpty() && !LocalTv.current) IconBtn(Lucide.X, "$tag-clear", 34.dp, Txt2) { onChange("") }
    }
}

@Composable
fun SearchScreen() {
    val tv = LocalTv.current
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(450); shown = q.trim() } }
    val res = rememberLoad(shown) { if (shown.isEmpty()) null else coroutineScope {
        val t = async { Deezer.searchTracks(shown) }; val ar = async { runCatching { Deezer.searchArtists(shown) }.getOrDefault(emptyList()) }; val al = async { runCatching { Deezer.searchAlbums(shown) }.getOrDefault(emptyList()) }
        Triple(t.await(), ar.await(), al.await()).also { Store.searched(shown) }
    } }
    val fr = rememberEntryFocus()
    LazyColumn(Modifier.fillMaxSize().testTag("search-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item { PageTitle("Search", "Tracks, albums and artists — all at once.") }
        item { Field(q, { q = it }, "What do you want to listen to?", "search-input", Modifier.padding(horizontal = pad, vertical = 14.dp).fillMaxWidth(), fr) }
        val v = res.value
        if (shown.isEmpty()) {
            if (Store.searches.isNotEmpty()) item {
                ShelfTitle("Recent Searches", "History")
                LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(Store.searches.toList()) { i, s -> PillButton(s, Lucide.Clock, tag = "recent-search-$i") { q = s } } }
            }
            item { ShelfTitle("Browse Genres") }
            val per = if (tv) 5 else 2
            items(Catalogue.genres.chunked(per)) { row ->
                Row(Modifier.padding(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { g -> PhotoTile(g.label, "", g.image, "browse-${g.id}", Modifier.weight(1f).height(if (tv) 120.dp else 90.dp)) { Nav.go(Route.MixR(g.mixes, "Genre", title = g.label)) } }
                    repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else if (v == null) item { Loaded(res) {} } else {
            val (tracks, artists, albums) = v
            if (tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()) item { EmptyNote("Nothing found for \"$shown\". Check the spelling or try the artist's name.") }
            if (artists.isNotEmpty()) item { Shelf("Artists", "Results") { itemsIndexed(artists, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "result-artist-$i", round = true, width = if (tv) 124.dp else 104.dp) { Nav.go(Route.ArtistR(a.id)) } } } }
            if (tracks.isNotEmpty()) { item { ShelfTitle("Songs", "Results") }; trackRows(tracks, limit = 12) }
            if (albums.isNotEmpty()) item { Shelf("Albums", "Results") { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, a.artist, a.cover, "result-album-$i") { Nav.go(Route.AlbumR(a.id)) } } } }
        }
    }
}

// ───────────────────────── Library ─────────────────────────

@Composable
fun LibraryScreen() {
    val tv = LocalTv.current
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val fr = rememberEntryFocus()
    LazyColumn(Modifier.fillMaxSize().testTag("library-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item { PageTitle("Your Library", "Saved on this device") }
        item {
            Row(Modifier.padding(horizontal = pad, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                BigTile("Liked Songs", "${Store.likes.size} songs", Lucide.Heart, 0xFFFF2D7F, 0xFF7C2D92, "library-liked", Modifier.weight(1f), fr) { Nav.go(Route.Liked) }
                BigTile("Recently played", "${Store.recents.size} items", Lucide.Clock, 0xFF401A6A, 0xFF160329, "library-recents", Modifier.weight(1f)) { Nav.go(Route.Recents) }
                if (tv) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Your playlists", 20.sp, FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                if (!naming) PillButton("New playlist", Lucide.Plus, tag = "new-playlist-button") { naming = true; name = "" }
            }
        }
        if (naming) item {
            Row(Modifier.padding(horizontal = pad, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Field(name, { name = it }, "Playlist name", "new-playlist-input", Modifier.weight(1f), icon = Lucide.ListMusic) { Store.newList(name); naming = false }
                PillButton("Create", Lucide.Check, true, "new-playlist-create-button") { Store.newList(name); naming = false }
                PillButton("Cancel", tag = "new-playlist-cancel-button") { naming = false }
            }
        }
        if (Store.lists.isEmpty() && !naming) item { EmptyNote("No playlists yet. Make one, then add songs from the menu on any song.") }
        itemsIndexed(Store.lists, key = { _, l -> l.id }) { i, l ->
            Press({ Nav.go(Route.UserListR(l.id)) }, Modifier.fillMaxWidth().padding(horizontal = pad - 8.dp), "user-playlist-$i", shape = RoundedCornerShape(10.dp), lift = 1.015f) { f ->
                Row(Modifier.fillMaxWidth().background(if (f) Color.White.copy(alpha = 0.09f) else Color.Transparent).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(l.tracks.firstOrNull()?.cover ?: "", Modifier.size(54.dp), RoundedCornerShape(8.dp), 160)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { T(l.name, 15.sp, FontWeight.SemiBold); T("${l.tracks.size} songs", 12.5.sp, FontWeight.Normal, Txt2) }
                    Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = Txt3)
                }
            }
        }
    }
}

@Composable
fun BigTile(title: String, sub: String, icon: ImageVector, a: Long, b: Long, tag: String, modifier: Modifier = Modifier, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, modifier.height(if (LocalTv.current) 120.dp else 104.dp), tag, shape = RoundedCornerShape(18.dp), requester = requester) { _ ->
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(a), Color(b)))).padding(16.dp)) {
            Icon(icon, null, Modifier.size(24.dp).align(Alignment.TopStart), tint = Color.White)
            Column(Modifier.align(Alignment.BottomStart)) { T(title, 17.sp, FontWeight.ExtraBold); T(sub, 12.sp, FontWeight.Medium, Color.White.copy(alpha = 0.85f)) }
        }
    }
}
