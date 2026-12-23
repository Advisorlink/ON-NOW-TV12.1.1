package tv.vesper.app.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.composables.icons.lucide.*

/** The pictures V2 offers, in V2's rows and order. */
private val AVATAR_ROWS = listOf(
    "Funny" to "fn-popcorn-fg fn-monster fn-slime fn-soda fn-noodle fn-alien-neon fn-alien-badge fn-cactus-alien",
    "Anime" to "an-samurai an-magical-girl an-cyber-youth an-gothic an-icy an-boy-confident an-boy-neon an-pastel-girl an-dreamy-girl an-vibrant an-idol-cheer an-idol-concert an-pop-idol an-idol-pastel",
    "Gamer" to "gm-assassin gm-electric gm-green-gamer gm-ape gm-android gm-cyber-portrait gm-cyber-portrait2 gm-cyborg gm-pro-male gm-pro-female gm-cyborg-neon gm-cat-gamer gm-neon-cyber gm-neon-dynamic gm-gamer-neon gm-chibi-gamer gm-gamer-pro gm-robot-sleek gm-robot-cute gm-skull",
    "Sports" to "sp-cricket sp-basketball sp-soccer sp-baseball sp-boxing sp-football sp-golf sp-surf sp-tennis",
    "Animals" to "an-cat-black an-cat-orange an-cat-smug an-cat-tabby an-fox-clever an-fox-cosmic an-fox-fire an-fox-hero an-koala an-lion an-owl-geo an-owl-gold an-panda an-penguin an-pup an-racc-hero an-racc-super an-sloth-dream an-sloth-hood an-sloth-smug an-sloth-sunset an-tiger an-wolf-ice an-wolf-silver",
).map { it.first to it.second.split(' ') }
private val AVATAR_IDS = AVATAR_ROWS.flatMap { it.second }.toSet()

/** A profile's picture: one of the built-in ones, a photo the person added, or their initial. */
@Composable
fun Avatar(id: String, name: String, size: Dp, kids: Boolean = false) {
    val custom = if (id.startsWith("upload-")) Store.customAvatar(id) else ""
    val photo = remember(custom) { if (custom.isEmpty()) null else runCatching { val b = android.util.Base64.decode(custom.substringAfter(","), android.util.Base64.DEFAULT); android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }.getOrNull() }
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF2A3260), if (kids) Color(0xFF0E5A4A) else Color(0xFF14123A)))), contentAlignment = Alignment.Center) {
        T(name.take(1).uppercase().ifEmpty { "?" }, (size.value * 0.4f).sp, FontWeight.ExtraBold, BrandHi)
        if (photo != null) Image(photo, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (id in AVATAR_IDS) AsyncImage("file:///android_asset/web/avatars/$id.jpg", name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun MessageToast() {
    Box(Modifier.fillMaxSize()) { Nav.message?.let { T(it, 13.sp, FontWeight.SemiBold, Txt, Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp).background(Color(0xFF232A52), CircleShape).padding(horizontal = 18.dp, vertical = 9.dp).testTag("profile-message")) } }
    LaunchedEffect(Nav.message) { if (Nav.message != null) { kotlinx.coroutines.delay(3000); Nav.message = null } }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProfilesScreen() {
    var adding by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    var locked by remember { mutableStateOf<Profile?>(null) }
    var wrong by remember { mutableStateOf(false) }
    val page = Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent))
    if (adding) { ProfileSetup { adding = false }; return }
    editing?.let { id -> ProfileEditor(id) { editing = null }; return }
    locked?.let { p ->
        BackHandler { locked = null; wrong = false }
        Column(page.testTag("profile-pin-gate"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Avatar(p.avatarId, p.name, 96.dp, p.kids); Spacer(Modifier.height(16.dp))
            PinPad("Enter the PIN for ${p.name}", if (wrong) "Wrong PIN. Try again" else "") { if (it != p.pin) wrong = true else { locked = null; if (manage) editing = p.id else Store.choose(p) } }
        }
        return
    }
    val first = rememberEntryFocus()
    BackHandler { manage = false }
    val real = Store.profiles.any { it.id != "global" }
    Column(page.testTag("profiles-screen"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (Device.phone) OtgLogo(168.dp) else Logo(false, width = 210.dp); Spacer(Modifier.height(18.dp))
        T(if (manage) "Manage profiles" else "Who's watching?", 38.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("profiles-title"))
        T(if (manage) "Choose a profile to change or delete it" else "", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 6.dp).height(22.dp)); Spacer(Modifier.height(20.dp))
        val av = if (Device.phone) 92.dp else 118.dp
        androidx.compose.foundation.layout.FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(if (Device.phone) 22.dp else 30.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(18.dp), maxItemsInEachRow = if (Device.phone) 3 else 7) {
            Store.profiles.take(6).forEachIndexed { i, p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Press({
                        wrong = false
                        when {
                            manage && (p.kids || p.id == "global") -> Nav.message = "The ${p.name} profile can't be changed"
                            p.pin.length == 4 -> locked = p
                            manage -> editing = p.id
                            else -> Store.choose(p)
                        }
                    }, tag = "profile-$i", shape = CircleShape, lift = 1.1f, requester = if (i == 0) first else null) { _ ->
                        // The pencil sits over the picture only: left to fill "everything", it stretched across the page and pushed the pictures off it.
                        Box(Modifier.size(av), contentAlignment = Alignment.Center) {
                            Avatar(p.avatarId, p.name, av, p.kids)
                            if (manage && !p.kids && p.id != "global") Box(Modifier.matchParentSize().background(Color(0x8805070D), CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.Pencil, null, Modifier.size(34.dp), tint = Txt) }
                        }
                    }
                    T(p.name, 16.sp, FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                    if (p.kids) Mono("Kids", 8.sp, Brand, Modifier.padding(top = 3.dp)) else if (p.pin.length == 4) Mono("PIN", 8.sp, Txt2, Modifier.padding(top = 3.dp))
                }
            }
            if (!manage && Store.profiles.size < 6) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Press({ adding = true }, tag = "profile-add", shape = CircleShape, lift = 1.1f) { f ->
                    Box(Modifier.size(av).background(Color.White.copy(alpha = if (f) 0.16f else 0.06f)).border(2.dp, Color.White.copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) { Icon(Lucide.Plus, null, Modifier.size(40.dp), tint = Txt) }
                }
                T("Add profile", 16.sp, FontWeight.Bold, Txt2, Modifier.padding(top = 12.dp))
            }
        }
        Spacer(Modifier.height(34.dp))
        if (real) PillButton(if (manage) "Done" else "Manage profiles", if (manage) Lucide.Check else Lucide.Pencil, tag = "manage-profiles") { manage = !manage }
    }
    MessageToast()
}

/** Everything that can be changed about a profile, and deleting it. */
@Composable
fun ProfileEditor(id: String, close: () -> Unit) {
    val p = Store.profiles.firstOrNull { it.id == id }
    if (p == null) { LaunchedEffect(Unit) { close() }; return }
    var step by remember { mutableStateOf("menu") }
    var name by remember { mutableStateOf(p.name) }
    val movie = remember { mutableStateListOf<Int>().apply { addAll(Store.genresOf(id).first) } }
    val tv = remember { mutableStateListOf<Int>().apply { addAll(Store.genresOf(id).second) } }
    var autoplay by remember { mutableStateOf(Store.autoplayOf(id)) }
    val picks = remember { mutableStateListOf<org.json.JSONObject>().apply { addAll(Store.itemsOf(id)) } }
    val saved: (String) -> Unit = { Nav.message = it; step = "menu" }
    BackHandler { when (step) { "menu" -> close(); "photo" -> step = "avatar"; "shows" -> step = "movies"; else -> step = "menu" } }
    Column(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent)).padding(horizontal = pad, vertical = 34.dp).testTag("profile-edit")) {
        Kicker("Edit profile  /  ${p.name}")
        if (step != "delete") T(when (step) { "name" -> "Change name"; "avatar" -> "Change picture"; "theme" -> "Change colours"; "photo" -> "Add your own photo"; "movies" -> "Which movies do you like?"; "shows" -> "Which TV shows do you like?"; "pin" -> "Choose a new PIN"; "delete" -> "Delete ${p.name}?"; else -> p.name },
            if (Device.phone) 23.sp else 32.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp).testTag("profile-step-title"), spacing = (-1).sp)
        when (step) {
            "menu" -> Row {
                Column(Modifier.width(if (Device.phone) 104.dp else 220.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p.avatarId, p.name, if (Device.phone) 92.dp else 150.dp)
                    Mono(if (p.pin.length == 4) "PIN on" else "No PIN", 9.sp, Txt2, Modifier.padding(top = 14.dp), spacing = 1.6.sp)
                    Mono("Autoplay " + if (autoplay) "on" else "off", 9.sp, Txt2, Modifier.padding(top = 6.dp), spacing = 1.6.sp)
                }
                val fr = rememberEntryFocus()
                Column(Modifier.padding(start = if (Device.phone) 14.dp else 30.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Change name", Lucide.Pencil, tag = "edit-name", requester = fr) { name = p.name; step = "name" }
                    PillButton("Change picture", Lucide.Image, tag = "edit-picture") { step = "avatar" }
                    PillButton("Colour theme", Lucide.Palette, tag = "edit-theme") { step = "theme" }
                    PillButton("Movie and TV genres", Lucide.Film, tag = "edit-genres") { step = "movies" }
                    PillButton(if (autoplay) "Turn autoplay off" else "Turn autoplay on", Lucide.Play, tag = "edit-autoplay") { autoplay = !autoplay; Store.setAutoplay(id, autoplay); Nav.message = "Autoplay is " + if (autoplay) "on" else "off" }
                    PillButton(if (p.pin.length == 4) "Change PIN" else "Select a PIN", Lucide.Lock, tag = "edit-pin") { step = "pin" }
                    if (p.pin.length == 4) PillButton("Remove PIN", Lucide.LockOpen, tag = "edit-pin-remove") { Store.updateProfile(id, pin = ""); Nav.message = "PIN removed" }
                    PillButton("Delete profile", Lucide.Trash2, tag = "profile-delete") { step = "delete" }
                    PillButton("Done", Lucide.Check, primary = true, tag = "profile-edit-done", onClick = close)
                }
            }
            "name" -> {
                val fr = rememberEntryFocus()
                Column(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                    Field(name, { name = it.take(20) }, "Profile name", "profile-name", fr, onDone = { if (name.isNotBlank()) { Store.updateProfile(id, name = name.trim()); saved("Name saved") } })
                    Spacer(Modifier.height(16.dp))
                    PillButton("Save", Lucide.Check, primary = true, tag = "profile-name-save") { if (name.isBlank()) Nav.message = "Type a name first" else { Store.updateProfile(id, name = name.trim()); saved("Name saved") } }
                }
            }
            "avatar" -> AvatarStep(p.avatarId, p.name, { step = "photo" }) { Store.updateProfile(id, avatarId = it); saved("Picture saved") }
            "photo" -> PhotoStep({ step = "avatar" }) { Store.updateProfile(id, avatarId = it); saved("Photo saved") }
            "theme" -> ThemeStep(Store.themeOf(id)) { Store.setTheme(id, it); saved("Colours saved") }
            "movies", "shows" -> GenreStep(step == "movies", if (step == "movies") movie else tv, picks, { if (step == "movies") step = "shows" else { Store.setGenres(id, movie.toList(), tv.toList(), picks.toList()); saved("Genres saved") } }) { movie.clear(); tv.clear(); picks.clear(); Store.setGenres(id, emptyList(), emptyList(), emptyList()); saved("Genres cleared") }
            "pin" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { PinPad("Choose a 4-digit PIN") { Store.updateProfile(id, pin = it); saved("PIN saved") } }
            else -> Choice("Delete ${p.name}?", "This removes the profile from every box on this account. Its watch history and library go with it.", "Keep it", "profile-delete-cancel", "Delete profile", "profile-delete-confirm", { step = "menu" }) { Store.deleteProfile(id); Nav.message = "Profile deleted"; close() }
        }
    }
    MessageToast()
}

/** Four digits from the on-screen pad or a remote's number keys. */
@Composable
fun PinPad(title: String, error: String = "", onDone: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val first = rememberEntryFocus()
    val add: (String) -> Unit = { d -> if (code.length < 4) { code += d; if (code.length == 4) { val c = code; code = ""; onDone(c) } } }
    Column(Modifier.testTag("pin-pad").onPreviewKeyEvent { e ->
        val ch = e.nativeKeyEvent.unicodeChar.toChar()
        if (e.type == KeyEventType.KeyDown && ch in '0'..'9') { add(ch.toString()); true } else false
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        T(title, 26.sp, FontWeight.ExtraBold)
        T(error.ifEmpty { "4 digits" }, 13.sp, FontWeight.SemiBold, if (error.isEmpty()) Txt2 else Color(0xFFFF8FA3), Modifier.padding(top = 6.dp).testTag("pin-status"))
        Row(Modifier.padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(4) { i -> Box(Modifier.size(18.dp).background(if (i < code.length) BrandHi else Color.White.copy(alpha = 0.14f), CircleShape).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)) }
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "Del")).forEachIndexed { r, line ->
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { k ->
                    if (k.isEmpty()) Spacer(Modifier.size(64.dp, 46.dp))
                    else Press({ if (k == "Del") code = code.dropLast(1) else add(k) }, tag = "pin-key-$k", shape = RoundedCornerShape(12.dp), lift = 1.08f, requester = if (r == 0 && k == "1") first else null) { f ->
                        Box(Modifier.size(64.dp, 46.dp).background(if (f) BrandHi else Color(0xFF1B2246)), contentAlignment = Alignment.Center) { T(k, 18.sp, FontWeight.Bold, if (f) Ink else Txt) }
                    }
                }
            }
        }
    }
}

private class Genre(val id: Int, val name: String)

/** New profile, V2's steps without the avatar builder: name, picture (or your own photo), what you like, autoplay, PIN. */
@Composable
fun ProfileSetup(close: () -> Unit) {
    var step by remember { mutableStateOf("name") }
    var name by remember { mutableStateOf("") }
    var avatar by remember { mutableStateOf("fn-popcorn-fg") }
    val movie = remember { mutableStateListOf<Int>() }
    val tv = remember { mutableStateListOf<Int>() }
    var autoplay by remember { mutableStateOf(true) }
    var theme by remember { mutableStateOf("") }
    val picks = remember { mutableStateListOf<org.json.JSONObject>() }
    DisposableEffect(Unit) { onDispose { Store.applyTheme() } }
    val finish: (String) -> Unit = { pin -> Store.addProfile(name.trim(), avatar, pin, movie.toList(), tv.toList(), autoplay, theme, picks.toList()); close() }
    val order = listOf("name", "avatar", "theme", "movies", "shows", "autoplay", "pinask")
    BackHandler { when (step) { "name" -> close(); "photo" -> step = "avatar"; "pin" -> step = "pinask"; else -> step = order[order.indexOf(step) - 1] } }
    val n = when (step) { "name" -> 1; "avatar", "photo" -> 2; "theme" -> 3; "movies", "shows" -> 4; "autoplay" -> 5; else -> 6 }
    val popup = step == "autoplay" || step == "pinask"
    Column(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF1A1440), 0.6f to Color.Transparent)).padding(horizontal = pad, vertical = 34.dp).testTag("profile-setup")) {
        Kicker("New profile  /  Step $n of 6")
        if (!popup) T(when (step) { "name" -> "What's your name?"; "avatar" -> "Pick your picture"; "theme" -> "Pick your colours"; "photo" -> "Add your own photo"; "movies" -> "Which movies do you like?"; "shows" -> "Which TV shows do you like?"; "autoplay" -> "Autoplay"; "pinask" -> "Lock this profile?"; else -> "" },
            if (Device.phone) 23.sp else 32.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 18.dp).testTag("profile-step-title"), spacing = (-1).sp)
        when (step) {
            "name" -> {
                val fr = rememberEntryFocus()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(avatar, name, 110.dp); Spacer(Modifier.width(28.dp))
                    Column(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                        Field(name, { name = it.take(20) }, "Profile name", "profile-name", fr, onDone = { if (name.isNotBlank()) step = "avatar" })
                        Spacer(Modifier.height(16.dp))
                        PillButton("Next", Lucide.ArrowRight, primary = true, tag = "profile-name-next") { if (name.isBlank()) Nav.message = "Type a name first" else step = "avatar" }
                    }
                }
            }
            "avatar" -> AvatarStep(avatar, name, { step = "photo" }) { avatar = it; step = "theme" }
            "photo" -> PhotoStep({ step = "avatar" }) { avatar = it; step = "theme" }
            "theme" -> ThemeStep(theme) { theme = it; Theme.id = it; step = "movies" }
            "movies", "shows" -> GenreStep(step == "movies", if (step == "movies") movie else tv, picks, { if (step == "movies") step = "shows" else step = "autoplay" }) { movie.clear(); tv.clear(); picks.clear(); step = "autoplay" }
            "autoplay" -> Choice("Autoplay", "Press OK on a movie cover and it starts playing straight away. Turn it off to open the movie's page first.", "Turn on autoplay", "autoplay-yes", "No thanks", "autoplay-no", { autoplay = true; step = "pinask" }) { autoplay = false; step = "pinask" }
            "pinask" -> Choice("Lock this profile?", "A 4-digit PIN stops anyone else opening this profile. You can skip it.", "Select a PIN", "pin-yes", "No PIN", "pin-no", { step = "pin" }) { finish("") }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) { PinPad("Choose a 4-digit PIN") { finish(it) } }
        }
    }
    MessageToast()
}

/** A small question in the middle of the screen, not a whole page. */
@Composable
private fun Choice(title: String, body: String, yes: String, yesTag: String, no: String, noTag: String, onYes: () -> Unit, onNo: () -> Unit) {
    val fr = rememberEntryFocus()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().background(Color(0xFF12172E), RoundedCornerShape(22.dp)).border(1.dp, Brand.copy(alpha = 0.45f), RoundedCornerShape(22.dp)).padding(horizontal = if (Device.phone) 20.dp else 30.dp, vertical = 26.dp).testTag("profile-popup")) {
            T(title, 24.sp, FontWeight.ExtraBold, spacing = (-0.6).sp)
            T(body, 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 10.dp), lines = 4, lh = 1.5f)
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(yes, primary = true, tag = yesTag, requester = fr, onClick = onYes)
                PillButton(no, tag = noTag, onClick = onNo)
            }
        }
    }
}

@Composable
private fun ThemeStep(current: String, pick: (String) -> Unit) {
    val first = rememberEntryFocus()
    LazyVerticalGrid(GridCells.Fixed(if (Device.phone) 2 else 5), Modifier.fillMaxSize().testTag("profile-step-theme"), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        itemsIndexed(LOOKS, key = { _, l -> l.id }) { i, l ->
            Press({ pick(l.id) }, tag = "theme-" + l.id.ifEmpty { "ice" }, shape = RoundedCornerShape(16.dp), lift = 1.06f, requester = if (i == 0) first else null) { _ ->
                Column(Modifier.fillMaxWidth().height(112.dp).background(Brush.linearGradient(listOf(l.accent.copy(alpha = 0.30f), Color(0xFF0B0F1E)))).border(if (l.id == current) 3.dp else 1.dp, if (l.id == current) l.bright else l.accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Box(Modifier.size(26.dp).background(l.accent, CircleShape)); Box(Modifier.size(26.dp).background(l.bright, CircleShape)) }
                    T(l.name, 14.sp, FontWeight.Bold, Txt, lines = 1)
                }
            }
        }
    }
}

@Composable
private fun AvatarStep(current: String, name: String, upload: () -> Unit, pick: (String) -> Unit) {
    val first = rememberEntryFocus()
    Row(Modifier.fillMaxSize()) {
        if (!Device.phone) Column(Modifier.width(200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(current, name, 150.dp); T(name, 18.sp, FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        }
        LazyVerticalGrid(GridCells.Fixed(if (Device.phone) 4 else 8), Modifier.weight(1f).fillMaxHeight().testTag("profile-step-avatar"), contentPadding = PaddingValues(start = if (Device.phone) 0.dp else 20.dp, end = 10.dp, top = 6.dp, bottom = 30.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) { Row { PillButton("Add your own photo", Lucide.Camera, tag = "avatar-upload-your-own", requester = first, onClick = upload) } }
            AVATAR_ROWS.forEach { (label, ids) ->
                item(span = { GridItemSpan(maxLineSpan) }) { Kicker(label, Modifier.padding(top = 8.dp)) }
                itemsIndexed(ids, key = { _, id -> id }) { _, id ->
                    BoxWithConstraints { val w = maxWidth; Press({ pick(id) }, tag = "avatar-$id", shape = CircleShape, lift = 1.12f) { _ -> Box(Modifier.border(if (id == current) 3.dp else 0.dp, if (id == current) BrandHi else Color.Transparent, CircleShape)) { Avatar(id, "", w) } } }
                }
            }
        }
    }
}

/** The TV has no camera roll, so the photo comes from a phone on the same Wi-Fi: scan, choose, send. */
@Composable
private fun PhotoStep(back: () -> Unit, done: (String) -> Unit) {
    val fr = rememberEntryFocus()
    if (Device.phone) { MPhotoPick(back, done); return }
    DisposableEffect(Unit) { Phone.onPhoto = { url -> done(Store.saveAvatar(url)) }; onDispose { Phone.onPhoto = null } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (Phone.url.isNotEmpty()) QrCode(Phone.url + "photo", Modifier.size(210.dp).testTag("photo-qr"))
        Spacer(Modifier.width(30.dp))
        Column(Modifier.widthIn(max = 520.dp)) {
            T(if (Phone.url.isEmpty()) "Connect this box to Wi-Fi to add a photo from your phone." else "Scan this code with your phone camera, choose a photo and press Send to TV.", 17.sp, FontWeight.SemiBold, Txt, lines = 3, lh = 1.45f)
            T("Your phone must be on the same Wi-Fi as this box.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp))
            Mono("Waiting for your photo…", 10.sp, BrandHi, Modifier.padding(top = 18.dp).testTag("photo-waiting"), spacing = 1.6.sp, caps = false)
            Spacer(Modifier.height(20.dp))
            PillButton("Back to pictures", Lucide.ArrowLeft, tag = "photo-back", requester = fr, onClick = back)
        }
    }
}

/** V2's layout: genres to choose on the left, and the covers they bring up on the right. OK on a cover ticks it as a favourite. */
@Composable
private fun GenreStep(movies: Boolean, picked: MutableList<Int>, picks: MutableList<org.json.JSONObject>, next: () -> Unit, skipAll: () -> Unit) {
    val kind = if (movies) "movie" else "tv"
    val type = if (movies) "movie" else "series"
    val l = rememberLoad("genres", kind) { Net.get("/api/tmdb/genres/$kind").optJSONArray("data").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.map { Genre(it.optInt("id"), it.optString("name")) }.filter { it.name.isNotEmpty() } } }
    val sel = picked.sorted().joinToString(",")
    val covers = rememberLoad("bygenres", kind, sel) { if (sel.isEmpty()) emptyList() else Net.get("/api/tmdb/by-genres/$kind?genre_ids=$sel&limit=30").optJSONArray("data").let { a -> (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.filter { it.optString("poster").isNotEmpty() } } }
    val fr = rememberEntryFocus()
    fun same(a: org.json.JSONObject, b: org.json.JSONObject) = a.optLong("tmdb_id") == b.optLong("tmdb_id") && a.optString("type") == b.optString("type")
    Panes {
        Column {
            T("Pick as many as you like. This shapes what this profile is shown first.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(bottom = 12.dp), lines = 2)
            Row(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (movies) "Next: TV shows" else "Save and continue", Lucide.ArrowRight, primary = true, tag = "viewing-style-next", requester = fr, onClick = next)
                PillButton("Skip all", tag = "viewing-style-skip", onClick = skipAll)
            }
            Loaded(l) { list ->
                LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize().testTag("viewing-style-genres"), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(list, key = { _, g -> "$kind-${g.id}" }) { _, g -> Chip(g.name, g.id in picked, "genre-$kind-${g.id}") { if (g.id in picked) picked.remove(g.id) else picked.add(g.id) } }
                }
            }
        }
        Column(Modifier.padding(start = if (Device.phone) 0.dp else 28.dp, top = if (Device.phone) 10.dp else 0.dp)) {
            val mine = picks.count { it.optString("type") == type }
            Row(Modifier.padding(bottom = 10.dp).height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                Kicker(if (sel.isEmpty()) "Covers show up here as you pick genres" else "Top ${if (movies) "movies" else "shows"} for your genres")
                Spacer(Modifier.weight(1f))
                Mono("${picked.size} genres  ·  $mine favourites", 9.sp, BrandHi, Modifier.testTag("viewing-style-count"), spacing = 1.4.sp, caps = false)
            }
            if (sel.isEmpty()) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                T("Choose a genre on the left", 16.sp, FontWeight.SemiBold, Txt3)
            } else Loaded(covers) { list ->
                LazyVerticalGrid(GridCells.Fixed(if (Device.phone) 4 else 5), Modifier.fillMaxSize().testTag("viewing-style-titles"), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(list, key = { _, o -> o.optLong("tmdb_id") }) { n, o ->
                        val on = picks.any { same(it, o) }
                        Press({ if (on) picks.removeAll { same(it, o) } else picks.add(org.json.JSONObject().put("tmdb_id", o.optLong("tmdb_id")).put("type", type).put("title", o.optString("title")).put("poster", o.optString("poster")).put("backdrop", o.optString("backdrop")).put("year", o.optString("year"))) }, tag = "viewing-style-title-$n", shape = RoundedCornerShape(10.dp), lift = 1.08f) { _ ->
                            Img(o.optString("poster"), Modifier.fillMaxWidth().aspectRatio(2f / 3f), RoundedCornerShape(10.dp), 240)
                            if (on) Box(Modifier.matchParentSize().background(Color(0x8806080F)).border(3.dp, BrandHi, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Icon(Lucide.Check, null, Modifier.size(34.dp).background(BrandHi, CircleShape).padding(6.dp), tint = Ink) }
                        }
                    }
                }
            }
        }
    }
}
