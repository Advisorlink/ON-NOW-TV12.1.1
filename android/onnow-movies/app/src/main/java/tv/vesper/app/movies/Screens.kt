package tv.vesper.app.movies

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class Shelf(val title: String, val kicker: String, val type: String, val id: String)
val SHELVES = listOf(
    Shelf("Popular Movies", "Movies", "movie", "top"), Shelf("Popular TV Shows", "Series", "series", "top"),
    Shelf("New Movies", "Fresh this year", "movie", "year"), Shelf("New TV Shows", "Fresh this year", "series", "year"),
    Shelf("Featured Movies", "Highly rated", "movie", "imdbRating"), Shelf("Featured TV Shows", "Highly rated", "series", "imdbRating"),
)
val GENRES = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy", "Horror", "Mystery", "Romance", "Sci-Fi", "Thriller", "War", "Western")

@Composable
private fun RowHead(title: String, kicker: String) {
    Row(Modifier.padding(start = pad, top = 22.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        T(title, 20.sp, FontWeight.Bold, spacing = (-0.4).sp); Spacer(Modifier.width(10.dp)); Mono(kicker, 8.sp, Brand, Modifier.padding(bottom = 4.dp), spacing = 1.8.sp)
    }
}

@Composable
private fun HeroArt(t: Title?) {
    Crossfade(t, label = "hero") { h ->
        Box(Modifier.fillMaxSize()) {
            if (h != null) Img(h.backdrop, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 1280)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg, 0.45f to Bg.copy(alpha = 0.75f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Bg)))
        }
    }
}

@Composable
fun HomeScreen() {
    val hero = rememberLoad("trending") { Catalog.trending() }
    var focused by remember { mutableStateOf<Title?>(null) }
    val show = focused ?: hero.value?.firstOrNull()
    val first = rememberEntryFocus(hero.value != null)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(430.dp).offset(y = (-96).dp)) { HeroArt(show) }
        LazyColumn(Modifier.fillMaxSize().testTag("home-screen"), contentPadding = PaddingValues(bottom = 30.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 70.dp), verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f).padding(end = 40.dp)) {
                        Kicker(if (show?.type == "series") "Trending  /  TV show" else "Trending  /  Movie")
                        T(show?.name ?: "", 40.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp).testTag("hero-title"), lines = 2, spacing = (-1.2).sp)
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (show?.rating?.isNotEmpty() == true) { Icon(Lucide.Star, null, Modifier.size(12.dp), tint = Gold); Spacer(Modifier.width(5.dp)); T(show.rating, 13.sp, FontWeight.Bold); Spacer(Modifier.width(14.dp)) }
                            T(show?.year ?: "", 13.sp, FontWeight.SemiBold, Txt2)
                        }
                        T(show?.synopsis ?: "", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 10.dp).widthIn(max = 560.dp), lines = 3)
                    }
                    PhoneCard()
                }
            }
            item {
                RowHead("Trending Now", "This week")
                Loaded(hero) { list ->
                    LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) {
                        itemsIndexed(list) { i, t -> PosterCard(t, "trending-$i", requester = if (i == 0) first else null, onFocus = { if (it) focused = t }, onLong = { toggleList(t) }) { Nav.open(t) } }
                    }
                }
            }
            if (Store.cw.isNotEmpty()) item {
                RowHead("Continue Watching", Store.profile?.name ?: "")
                LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) {
                    itemsIndexed(Store.cw.toList()) { i, e -> CwCard(e, i) }
                }
            }
            SHELVES.forEach { s -> item(s.title) { CatalogRow(s) { focused = it } } }
        }
    }
}

@Composable
fun CwCard(e: CwEntry, i: Int) {
    WideCard(e.title, listOf(e.label, if (e.durationMs > 0) "${((e.durationMs - e.positionMs) / 60000).coerceAtLeast(1)} min left" else "").filter { it.isNotEmpty() }.joinToString(" · "), e.backdrop, e.progress, "cw-$i",
        onLong = { Store.forget(e); Nav.message = "Removed ${e.title} from Continue Watching" }) { Nav.open(Title(e.imdb, e.type, e.title, e.poster, e.backdrop)) }
}

fun toggleList(t: Title) {
    MainScopeHolder.scope.launch {
        val id = runCatching { Catalog.imdbFor(t) }.getOrDefault("")
        if (id.isEmpty()) { Nav.message = "Couldn't add ${t.name} right now"; return@launch }
        val was = Store.inList(id)
        Store.toggleList(t.copy(id = id))
        Nav.message = if (was) "Removed ${t.name} from My List" else "Added ${t.name} to My List"
    }
}
object MainScopeHolder { val scope = kotlinx.coroutines.MainScope() }

@Composable
private fun CatalogRow(s: Shelf, onFocus: (Title) -> Unit) {
    val l = rememberLoad(s.type, s.id) { Catalog.catalog(s.type, s.id) }
    RowHead(s.title, s.kicker)
    Loaded(l) { list ->
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) {
            itemsIndexed(list.take(30)) { i, t -> PosterCard(t, "${s.type}-${s.id}-$i", onFocus = { if (it) onFocus(t) }, onLong = { toggleList(t) }) { Nav.open(t) } }
        }
    }
}

@Composable
private fun PhoneCard() {
    Row(Modifier.width(330.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xE6121733)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(18.dp)).padding(14.dp).testTag("home-phone-card"), verticalAlignment = Alignment.CenterVertically) {
        QrCode(Phone.url, Modifier.size(104.dp))
        Spacer(Modifier.width(14.dp))
        Column {
            Kicker(if (Phone.connected) "Phone connected" else "Phone remote", color = if (Phone.connected) Gold else Brand)
            T("Search and control from your phone", 14.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp), lines = 2)
            T("Scan with the camera. Same Wi-Fi as the TV.", 11.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 4.dp), lines = 2)
        }
    }
}

@Composable
private fun PageHead(kicker: String, title: String) {
    Column(Modifier.padding(start = pad, top = 18.dp, bottom = 8.dp)) { Kicker(kicker); T(title, 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp) }
}

@Composable
private fun TitleGrid(list: List<Title>, tagp: String, first: FocusRequester? = null) {
    LazyVerticalGrid(GridCells.Fixed(7), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = pad, end = pad, top = 8.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(gap()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        itemsIndexed(list) { i, t -> PosterCard(t, "$tagp-$i", width = 146.dp, requester = if (i == 0) first else null, onLong = { toggleList(t) }) { Nav.open(t) } }
    }
}

@Composable
fun BrowseScreen(type: String) {
    var genre by rememberSaveable(type) { mutableStateOf("") }
    var sort by rememberSaveable(type) { mutableStateOf("top") }
    val l = rememberLoad(type, genre, sort) { Catalog.catalog(type, sort, genre) }
    val first = rememberEntryFocus()
    Column(Modifier.fillMaxSize().testTag("browse-$type")) {
        PageHead(if (type == "series") "Browse  /  Series" else "Browse  /  Movies", if (type == "series") "TV Shows" else "Movies")
        LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Chip("Popular", sort == "top" && genre.isEmpty(), "sort-top", first) { sort = "top"; genre = "" } }
            item { Chip("New", sort == "year", "sort-new") { sort = "year"; genre = "" } }
            item { Chip("Top rated", sort == "imdbRating", "sort-rated") { sort = "imdbRating"; genre = "" } }
            itemsIndexed(GENRES) { i, g -> Chip(g, genre == g, "genre-$i") { genre = g; sort = "top" } }
        }
        Spacer(Modifier.height(10.dp))
        Loaded(l) { TitleGrid(it, "grid") }
    }
}

@Composable
fun SearchScreen() {
    var q by rememberSaveable { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { delay(450); shown = q.trim() }
    val res = rememberLoad(shown) { if (shown.length < 2) emptyList() else Catalog.search(shown) }
    val box = rememberEntryFocus()
    var foc by remember { mutableStateOf(false) }
    val fm = LocalFocusManager.current
    Column(Modifier.fillMaxSize().testTag("search-screen")) {
        PageHead("Find something to watch", "Search")
        Row(Modifier.padding(horizontal = pad).width(620.dp).height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF10162C)).border(1.5.dp, if (foc) Brand else Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Search, null, Modifier.size(16.dp), tint = Txt2); Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (q.isEmpty()) T("Movies and TV shows", 16.sp, FontWeight.Medium, Txt3)
                BasicTextField(q, { q = it }, Modifier.fillMaxWidth().focusRequester(box).onFocusChanged { foc = it.isFocused }.testTag("search-input"), singleLine = true,
                    textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 16.sp), cursorBrush = SolidColor(Brand),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { shown = q.trim(); fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }))
            }
        }
        Spacer(Modifier.height(14.dp))
        when {
            shown.length < 2 -> T("Type a film or a show. You can also search from your phone — open Phone Remote in the menu.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
            else -> Loaded(res) { list -> if (list.isEmpty()) T("Nothing found for \"$shown\".", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad)) else TitleGrid(list, "result") }
        }
    }
}

@Composable
fun MyListScreen() {
    val first = rememberEntryFocus()
    LazyColumn(Modifier.fillMaxSize().testTag("mylist-screen"), contentPadding = PaddingValues(bottom = 30.dp)) {
        item { PageHead("Your collection  /  ${Store.profile?.name ?: ""}", "My List") }
        item {
            RowHead("Continue Watching", "Pick up where you left off")
            if (Store.cw.isEmpty()) T("Nothing in progress yet.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
            else LazyRow(contentPadding = PaddingValues(horizontal = pad), horizontalArrangement = Arrangement.spacedBy(gap())) { itemsIndexed(Store.cw.toList()) { i, e -> CwCard(e, i) } }
        }
        item {
            RowHead("Saved", "${Store.myList.size} titles · hold OK to remove")
            if (Store.myList.isEmpty()) T("Hold OK on any film or show to save it here.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(horizontal = pad))
        }
        Store.myList.toList().chunked(7).forEachIndexed { r, row ->
            item("ml$r") {
                Row(Modifier.padding(start = pad, end = pad, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
                    row.forEachIndexed { i, t -> PosterCard(t, "mylist-${r * 7 + i}", width = 146.dp, requester = if (r == 0 && i == 0) first else null, onLong = { Store.toggleList(t); Nav.message = "Removed ${t.name} from My List" }) { Nav.open(t) } }
                }
            }
        }
    }
}

@Composable
fun PhoneScreen() {
    Row(Modifier.fillMaxSize().padding(horizontal = pad).testTag("phone-screen"), verticalAlignment = Alignment.CenterVertically) {
        QrCode(Phone.url, Modifier.size(300.dp))
        Spacer(Modifier.width(48.dp))
        Column(Modifier.weight(1f)) {
            Kicker(if (Phone.connected) "Phone connected" else "Phone remote", color = if (Phone.connected) Gold else Brand)
            T("Use your phone as the remote", 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 8.dp), lines = 2)
            T("Point your phone camera at the code. Search for films and shows, open them on the TV, press play, pause, skip and move around — all from your phone.", 15.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 4)
            T(if (Phone.url.isEmpty()) "Connect the TV to Wi-Fi to use the phone remote." else "Phone and TV need to be on the same Wi-Fi.  ${Phone.url}", 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
fun LoginScreen() {
    var u by remember { mutableStateOf("") }
    var p by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fr = rememberEntryFocus()
    val go = { if (!busy) { if (u.isBlank() || p.isEmpty()) err = "Enter your username and password" else { busy = true; err = ""; scope.launch { err = Account.login(u.trim(), p) ?: ""; busy = false } } } }
    Row(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent)).padding(horizontal = 90.dp).testTag("login-screen"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Logo(true); Spacer(Modifier.height(34.dp))
            T("Sign in to watch", 34.sp, FontWeight.ExtraBold); Spacer(Modifier.height(8.dp))
            T("Use the same username and password as ON NOW TV V2.", 15.sp, FontWeight.Normal, Txt2)
        }
        Column(Modifier.width(420.dp)) {
            Field(u, { u = it }, "Username", "login-username", fr)
            Spacer(Modifier.height(12.dp))
            Field(p, { p = it }, "Password", "login-password", password = true, onDone = go)
            if (err.isNotEmpty()) T(err, 13.sp, FontWeight.SemiBold, Color(0xFFFF8FA3), Modifier.padding(top = 12.dp).testTag("login-error"), lines = 2)
            Spacer(Modifier.height(18.dp))
            if (busy) Spinner(size = 30.dp) else PillButton("Sign in", Lucide.LogIn, primary = true, tag = "login-submit") { go() }
        }
    }
}

@Composable
private fun Field(v: String, set: (String) -> Unit, hint: String, tag: String, fr: FocusRequester? = null, password: Boolean = false, onDone: (() -> Unit)? = null) {
    var foc by remember { mutableStateOf(false) }
    val fm = LocalFocusManager.current
    Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF10162C)).border(1.5.dp, if (foc) Brand else Color.White.copy(alpha = 0.15f), RoundedCornerShape(14.dp)).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
        if (v.isEmpty()) T(hint, 16.sp, FontWeight.Medium, Txt3)
        BasicTextField(v, set, Modifier.fillMaxWidth().then(if (fr != null) Modifier.focusRequester(fr) else Modifier).onFocusChanged { foc = it.isFocused }.testTag(tag), singleLine = true,
            textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.SemiBold, fontSize = 16.sp), cursorBrush = SolidColor(Brand),
            visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }, onDone = { onDone?.invoke() }))
    }
}

@Composable
fun ProfilesScreen() {
    val first = rememberEntryFocus()
    BackHandler { }
    Column(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent)).testTag("profiles-screen"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Logo(false); Spacer(Modifier.height(30.dp))
        T("Who's watching?", 38.sp, FontWeight.ExtraBold); Spacer(Modifier.height(36.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(34.dp)) {
            Store.profiles.forEachIndexed { i, p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Press({ Store.choose(p) }, tag = "profile-$i", shape = CircleShape, lift = 1.1f, requester = if (i == 0) first else null) { _ ->
                        Box(Modifier.size(118.dp).background(Brush.linearGradient(listOf(Color(0xFF2A3260), if (p.kids) Color(0xFF0E5A4A) else Color(0xFF14123A))), CircleShape), contentAlignment = Alignment.Center) { T(p.name.take(1).uppercase(), 46.sp, FontWeight.ExtraBold, BrandHi) }
                    }
                    T(p.name, 16.sp, FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                    if (p.kids) Mono("Kids", 8.sp, Brand, Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
fun <T : Any> rememberSaveable(vararg keys: Any?, init: () -> MutableState<T>): MutableState<T> = androidx.compose.runtime.saveable.rememberSaveable(*keys, init = init)
