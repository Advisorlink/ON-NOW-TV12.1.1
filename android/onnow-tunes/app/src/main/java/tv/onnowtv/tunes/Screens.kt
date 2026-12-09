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
import java.util.Calendar

/** Room under every scrolling page so the last row clears the mini player. */
val bottomGap: Dp @Composable get() = if (LocalTv.current) 40.dp else if (Playback.current != null) 96.dp else 28.dp

@Composable
fun PageTitle(title: String, sub: String = "") {
    Column(Modifier.padding(start = pad, end = pad, top = if (LocalTv.current) 34.dp else 20.dp, bottom = 4.dp)) {
        T(title, if (LocalTv.current) 34.sp else 28.sp, FontWeight.ExtraBold, spacing = (-0.8).sp)
        if (sub.isNotEmpty()) T(sub, 13.5.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 4.dp), lines = 2)
    }
}

/** A playlist card that fetches its own cover the first time it is shown. */
@Composable
fun MixCard(mix: Mix, tag: String, karaoke: Boolean = false, width: Dp = if (LocalTv.current) 150.dp else 136.dp) {
    val l = rememberLoad(mix.id) { if (mix.cover.isNotEmpty()) mix.cover else Deezer.playlist(mix.id.removePrefix("pl:")).first.cover }
    CoverCard(mix.title, mix.subtitle.ifEmpty { if (karaoke) "Sing along" else "Playlist" }, l.value ?: "", tag, width = width) { Nav.go(Route.MixR(mix.copy(cover = l.value ?: ""), karaoke)) }
}

@Composable
fun HomeScreen() {
    val tv = LocalTv.current
    val hero = rememberLoad("hero") { Deezer.playlist("1313616925") }
    val releases = rememberLoad("releases") { Deezer.newReleases() }
    val artists = rememberLoad("artists") { Deezer.topArtists() }
    val fr = rememberEntryFocus(hero.value != null)
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    LazyColumn(Modifier.fillMaxSize().testTag("home-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item { PageTitle(if (hour < 12) "Good morning" else if (hour < 18) "Good afternoon" else "Good evening", "Original recordings only. No covers, no sound-alikes.") }
        item { Loaded(hero) { (mix, tracks) -> Hero(mix, tracks, fr) } }
        if (Store.recents.isNotEmpty()) item {
            Shelf("Jump back in") { itemsIndexed(Store.recents.take(14), key = { _, t -> t.id }) { i, t -> CoverCard(t.title, t.artist, t.cover, "recent-$i", playing = Playback.current?.id == t.id, onLong = { Nav.menuFor = t }) { if (t.kind == "song") Playback.play(Store.recents.filter { it.kind == "song" }.toList(), Store.recents.filter { it.kind == "song" }.indexOfFirst { it.id == t.id }.coerceAtLeast(0)) else Playback.play(listOf(t)) } } }
        }
        item {
            Shelf("Pick a decade", "Every era, the real records") { items(Catalogue.decades, key = { it.id }) { d -> Tile(d.label, d.tag, d.a, d.b, "decade-${d.id}", if (tv) 176.dp else 148.dp, if (tv) 116.dp else 100.dp, big = true) { Nav.go(Route.DecadeR(d.id)) } } }
        }
        item { Shelf("Charts", "Updated daily") { itemsIndexed(Catalogue.charts) { i, m -> MixCard(m, "chart-$i") } } }
        item {
            Shelf("Genres") { items(Catalogue.genres, key = { it.id }) { g -> Tile(g.label, "", g.a, g.b, "genre-${g.id}", if (tv) 168.dp else 140.dp, if (tv) 88.dp else 78.dp) { Nav.go(Route.GenreR(g.id)) } } }
        }
        item { ShelfTitle("New releases"); Loaded(releases) { list -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp)) { itemsIndexed(list, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, a.artist, a.cover, "release-$i") { Nav.go(Route.AlbumR(a.id)) } } } } }
        item { Shelf("Moods") { itemsIndexed(Catalogue.moods) { i, m -> MixCard(m, "mood-$i") } } }
        item { ShelfTitle("Popular artists"); Loaded(artists) { list -> LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp)) { itemsIndexed(list, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "artist-$i", round = true, width = if (tv) 132.dp else 112.dp) { Nav.go(Route.ArtistR(a.id)) } } } } }
    }
}

@Composable
private fun Hero(mix: Mix, tracks: List<Track>, fr: FocusRequester) {
    val tv = LocalTv.current
    val h = if (tv) 236.dp else 190.dp
    Box(Modifier.padding(horizontal = pad, vertical = 14.dp).fillMaxWidth().height(h).clip(RoundedCornerShape(22.dp)).background(Surface)) {
        Cover(tracks.firstOrNull()?.cover ?: mix.cover, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 900)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg.copy(alpha = 0.97f), Bg.copy(alpha = 0.78f), Color.Transparent))))
        Column(Modifier.align(Alignment.CenterStart).padding(start = if (tv) 34.dp else 20.dp, end = 20.dp).fillMaxWidth(if (tv) 0.6f else 0.9f)) {
            T("NUMBER ONE RIGHT NOW", 10.5.sp, FontWeight.Bold, Brand, spacing = 2.sp)
            Spacer(Modifier.height(8.dp))
            T(tracks.firstOrNull()?.title ?: mix.title, if (tv) 38.sp else 26.sp, FontWeight.ExtraBold, lines = 2, spacing = (-1).sp)
            T((tracks.firstOrNull()?.artist ?: "") + "  ·  " + mix.title, 14.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Play", Lucide.Play, primary = true, tag = "hero-play-button", requester = fr) { Playback.play(tracks) }
                PillButton("See the chart", Lucide.ListOrdered, tag = "hero-open-button") { Nav.go(Route.MixR(mix)) }
            }
        }
    }
}

// ───────────────────────── Lists of songs ─────────────────────────

@Composable
private fun ListHeader(title: String, sub: String, cover: String, kicker: String, round: Boolean = false, a: Long = 0, b: Long = 0, buttons: @Composable RowScope.() -> Unit) {
    val tv = LocalTv.current
    val art = if (tv) 190.dp else 132.dp
    Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(if (a != 0L) a else 0xFF1B2A3A).copy(alpha = 0.55f), Bg)))) {
        Row(Modifier.padding(start = pad, end = pad, top = if (tv) 40.dp else 24.dp, bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
            if (a != 0L && cover.isEmpty()) Box(Modifier.size(art).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(a), Color(b)))), contentAlignment = Alignment.Center) { Icon(if (kicker == "Liked") Lucide.Heart else Lucide.Music2, null, Modifier.size(art * 0.36f), tint = Color.White) }
            else Cover(cover, Modifier.size(art), if (round) CircleShape else RoundedCornerShape(16.dp), 500)
            Spacer(Modifier.width(if (tv) 28.dp else 16.dp))
            Column(Modifier.weight(1f)) {
                T(kicker.uppercase(), 10.5.sp, FontWeight.Bold, Txt2, spacing = 2.sp)
                T(title, if (tv) 40.sp else 24.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), lines = 2, spacing = (-1).sp)
                if (sub.isNotEmpty()) T(sub, 13.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 6.dp), lines = 2)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
            }
        }
    }
}

@Composable
private fun EmptyNote(text: String) = T(text, 14.sp, FontWeight.Medium, Txt3, Modifier.padding(horizontal = pad, vertical = 26.dp), lines = 3)

private fun startAt(tracks: List<Track>, i: Int, karaoke: Boolean) {
    if (karaoke) { Playback.play(listOf(tracks[i].copy(kind = "karaoke"))); Nav.stageOpen = true } else Playback.play(tracks, i)
}

private fun LazyListScope.trackRows(tracks: List<Track>, showCover: Boolean = true, karaoke: Boolean = false, limit: Int = Int.MAX_VALUE) {
    itemsIndexed(tracks.take(limit), key = { i, t -> "$i-${t.id}" }) { i, t -> TrackRow(t, i + 1, "track-row-$i", showCover, onMore = { Nav.menuFor = t }) { startAt(tracks, i, karaoke) } }
}

private fun total(tracks: List<Track>): String { val s = tracks.sumOf { it.duration }; return "${tracks.size} songs" + if (s > 0) " · " + (if (s >= 3600) "${s / 3600} hr ${s % 3600 / 60} min" else "${s / 60} min") else "" }

@Composable
fun MixScreen(mix: Mix, karaoke: Boolean) {
    val l = rememberLoad(mix.id) { Deezer.playlist(mix.id.removePrefix("pl:")) }
    val fr = rememberEntryFocus(l.value != null)
    LazyColumn(Modifier.fillMaxSize().testTag("mix-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        val v = l.value
        item {
            ListHeader(mix.title, if (v != null) (if (karaoke) "Pick a song to sing · " else "") + total(v.second) else "", v?.first?.cover ?: mix.cover, if (karaoke) "Karaoke" else "Playlist") {
                if (v != null && !karaoke) {
                    PillButton("Play", Lucide.Play, true, "play-all-button", requester = fr) { Playback.play(v.second) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { Playback.shuffled(v.second) }
                }
            }
        }
        if (v == null) item { Loaded(l) {} } else trackRows(v.second, karaoke = karaoke)
    }
}

@Composable
fun AlbumScreen(id: String) {
    val l = rememberLoad("album$id") { Deezer.album(id) }
    val fr = rememberEntryFocus(l.value != null)
    LazyColumn(Modifier.fillMaxSize().testTag("album-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        val v = l.value
        if (v == null) item { Loaded(l) {} } else {
            item {
                ListHeader(v.first.title, v.first.artist + (if (v.first.year.isNotEmpty()) " · ${v.first.year}" else "") + " · " + total(v.second), v.first.cover, "Album") {
                    PillButton("Play", Lucide.Play, true, "play-all-button", requester = fr) { Playback.play(v.second) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { Playback.shuffled(v.second) }
                    v.second.firstOrNull()?.artistId?.takeIf { it.isNotEmpty() }?.let { aid -> PillButton("Artist", Lucide.User, tag = "album-artist-button") { Nav.go(Route.ArtistR(aid)) } }
                }
            }
            trackRows(v.second, showCover = false)
        }
    }
}

/** Liked songs, recently played and the listener's own playlists. */
@Composable
fun ListScreen(title: String, sub: String, cover: String, tracks: List<Track>, empty: String) {
    val fr = rememberEntryFocus(tracks.isNotEmpty())
    LazyColumn(Modifier.fillMaxSize().testTag("list-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item {
            ListHeader(title, sub, cover.ifEmpty { if (title == "Liked Songs") "" else tracks.firstOrNull()?.cover ?: "" }, if (title == "Liked Songs") "Liked" else "Playlist", a = if (title == "Liked Songs") 0xFF1ED760 else 0, b = 0xFF0E7490) {
                if (tracks.isNotEmpty()) {
                    PillButton("Play", Lucide.Play, true, "play-all-button", requester = fr) { Playback.play(tracks.toList()) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { Playback.shuffled(tracks.toList()) }
                }
            }
        }
        if (tracks.isEmpty()) item { EmptyNote(empty) } else trackRows(tracks.toList())
    }
}

@Composable
fun ArtistScreen(id: String) {
    val tv = LocalTv.current
    val l = rememberLoad("artist$id") { coroutineScope {
        val a = async { Deezer.artist(id) }; val t = async { Deezer.artistTop(id) }
        val al = async { runCatching { Deezer.artistAlbums(id) }.getOrDefault(emptyList()) }; val r = async { runCatching { Deezer.related(id) }.getOrDefault(emptyList()) }
        listOf(a.await(), t.await(), al.await(), r.await())
    } }
    val fr = rememberEntryFocus(l.value != null)
    var all by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().testTag("artist-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        val v = l.value
        if (v == null) item { Loaded(l) {} } else {
            val artist = v[0] as Artist
            @Suppress("UNCHECKED_CAST") val top = v[1] as List<Track>
            @Suppress("UNCHECKED_CAST") val albums = v[2] as List<Album>
            @Suppress("UNCHECKED_CAST") val related = v[3] as List<Artist>
            item {
                ListHeader(artist.name, "${top.size} top songs · ${albums.size} releases", artist.picture, "Artist", round = true) {
                    PillButton("Play", Lucide.Play, true, "play-all-button", requester = fr) { Playback.play(top) }
                    PillButton("Shuffle", Lucide.Shuffle, tag = "shuffle-all-button") { Playback.shuffled(top) }
                }
            }
            item { ShelfTitle("Popular") }
            trackRows(top, limit = if (all) 40 else 6)
            if (top.size > 6) item { Box(Modifier.padding(horizontal = pad, vertical = 8.dp)) { PillButton(if (all) "Show less" else "Show more", tag = "artist-more-button") { all = !all } } }
            if (albums.isNotEmpty()) item { Shelf("Albums & singles") { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, listOf(a.year, a.artist).filter { it.isNotEmpty() }.joinToString(" · "), a.cover, "artist-album-$i") { Nav.go(Route.AlbumR(a.id)) } } } }
            if (related.isNotEmpty()) item { Shelf("Fans also like") { itemsIndexed(related, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "related-$i", round = true, width = if (tv) 132.dp else 112.dp) { Nav.go(Route.ArtistR(a.id)) } } } }
        }
    }
}

/** A decade or a genre: big coloured banner and its playlists. */
@Composable
fun GroupScreen(label: String, kicker: String, a: Long, b: Long, mixes: List<Mix>) {
    val tv = LocalTv.current
    val first = rememberLoad("group$label") { Deezer.playlist(mixes.first().id.removePrefix("pl:")).second }
    val fr = rememberEntryFocus()
    val w = if (tv) 150.dp else ((LocalConfiguration.current.screenWidthDp - 44) / 2).dp.coerceAtMost(190.dp)
    LazyVerticalGrid(GridCells.Adaptive(w), Modifier.fillMaxSize().testTag("group-screen"), contentPadding = PaddingValues(bottom = bottomGap), horizontalArrangement = Arrangement.spacedBy(0.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().height(if (tv) 230.dp else 190.dp).background(Brush.linearGradient(listOf(Color(a), Color(b))))) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg))))
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = pad, vertical = 20.dp)) {
                    T(kicker.uppercase(), 11.sp, FontWeight.Bold, Color.White.copy(alpha = 0.85f), spacing = 2.4.sp)
                    T(label, if (tv) 76.sp else 54.sp, FontWeight.ExtraBold, spacing = (-3).sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Shuffle the $label", Lucide.Shuffle, true, "group-shuffle-button", requester = fr) { first.value?.let { Playback.shuffled(it) } ?: run { Playback.message = "Still loading — try again in a moment" } }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { ShelfTitle("Playlists", "Hand-picked. Original artists only.") }
        items(mixes.size) { i -> Box(Modifier.padding(start = if (tv) 44.dp else 16.dp, bottom = 20.dp, top = 4.dp)) { MixCard(mixes[i], "group-mix-$i", width = w - (if (tv) 26.dp else 16.dp)) } }
    }
}

// ───────────────────────── Search ─────────────────────────

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, tag: String, modifier: Modifier = Modifier, requester: FocusRequester? = null, icon: ImageVector = Lucide.Search, onDone: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    val kb = LocalSoftwareKeyboardController.current
    Row(modifier.height(50.dp).clip(CircleShape).background(if (focused) Color.White else Color.White.copy(alpha = 0.10f)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(19.dp), tint = if (focused) Bg else Txt2)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) T(hint, 15.sp, FontWeight.Medium, if (focused) Color(0xFF6B7280) else Txt3)
            BasicTextField(value, onChange, (if (requester != null) Modifier.focusRequester(requester) else Modifier).fillMaxWidth().testTag(tag).onFocusChanged { focused = it.isFocused },
                singleLine = true, textStyle = TextStyle(color = if (focused) Bg else Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 15.sp), cursorBrush = SolidColor(Brand),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { kb?.hide(); onDone() }))
        }
        if (value.isNotEmpty() && !LocalTv.current) IconBtn(Lucide.X, "$tag-clear", 34.dp, if (focused) Bg else Txt2) { onChange("") }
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
        item { PageTitle("Search") }
        item { Field(q, { q = it }, "Songs, artists or albums", "search-input", Modifier.padding(horizontal = pad, vertical = 14.dp).fillMaxWidth(if (tv) 0.6f else 1f), fr) }
        val v = res.value
        if (shown.isEmpty()) {
            if (Store.searches.isNotEmpty()) item {
                ShelfTitle("Recent searches")
                LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(Store.searches.toList()) { i, s -> PillButton(s, Lucide.Clock, tag = "recent-search-$i") { q = s } } }
            }
            item { ShelfTitle("Browse everything") }
            val per = if (tv) 5 else 2
            items((Catalogue.decades.map { Triple(it.label, Route.DecadeR(it.id) as Route, it.a to it.b) } + Catalogue.genres.map { Triple(it.label, Route.GenreR(it.id) as Route, it.a to it.b) }).chunked(per)) { row ->
                Row(Modifier.padding(horizontal = pad, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 16.dp else 12.dp)) {
                    row.forEach { (label, route, c) -> Box(Modifier.weight(1f)) { Tile(label, "", c.first, c.second, "browse-$label", 400.dp, if (tv) 84.dp else 76.dp) { Nav.go(route) } } }
                    repeat(per - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        } else if (v == null) item { Loaded(res) {} } else {
            val (tracks, artists, albums) = v
            if (tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()) item { EmptyNote("Nothing found for \"$shown\". Check the spelling or try the artist's name.") }
            if (artists.isNotEmpty()) item { Shelf("Artists") { itemsIndexed(artists, key = { _, a -> a.id }) { i, a -> CoverCard(a.name, "", a.picture, "result-artist-$i", round = true, width = if (tv) 124.dp else 104.dp) { Nav.go(Route.ArtistR(a.id)) } } } }
            if (tracks.isNotEmpty()) { item { ShelfTitle("Songs") }; trackRows(tracks, limit = 12) }
            if (albums.isNotEmpty()) item { Shelf("Albums") { itemsIndexed(albums, key = { _, a -> a.id }) { i, a -> CoverCard(a.title, a.artist, a.cover, "result-album-$i") { Nav.go(Route.AlbumR(a.id)) } } } }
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
                BigTile("Liked Songs", "${Store.likes.size} songs", Lucide.Heart, 0xFF1ED760, 0xFF0E7490, "library-liked", Modifier.weight(1f), fr) { Nav.go(Route.Liked) }
                BigTile("Recently played", "${Store.recents.size} items", Lucide.Clock, 0xFF7C3AED, 0xFFDB2777, "library-recents", Modifier.weight(1f)) { Nav.go(Route.Recents) }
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
