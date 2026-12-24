package tv.onnowtv.tunes

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Route(val key: String) {
    class Tab(val id: String) : Route("tab:$id")
    class MixR(val mixes: List<Mix>, val kicker: String, val title: String) : Route("mix:${mixes.first().id}:${mixes.size}")
    class AlbumR(val id: String) : Route("album:$id")
    class ArtistR(val id: String) : Route("artist:$id")
    object Liked : Route("liked")
    object Recents : Route("recents")
    class UserListR(val id: String) : Route("ulist:$id")
    class PodcastR(val pod: Podcast) : Route("pod:${pod.id}")
    object Connect : Route("connect")
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Tab("home"))
    var nowOpen by mutableStateOf(false)
    var forward by mutableStateOf(true)
    /** What is waiting to be put into a playlist (hold OK, or press and hold, on any song, album, artist, playlist, station or show). */
    var pickFor by mutableStateOf<Pick?>(null)
    /** True while the "name a new playlist" box is open on its own. */
    var newList by mutableStateOf(false)
    /** Not null while the "import from Spotify" box is open; holds a link that was shared to the app, if any. */
    var importLink by mutableStateOf<String?>(null)
    /** True while "Are you sure you want to exit?" is showing. */
    var exitAsk by mutableStateOf(false)
    var dj by mutableStateOf(false)
    var account by mutableStateOf(false)
    val top: Route get() = stack.last()
    val tab: String get() = (stack.first() as Route.Tab).id

    fun go(r: Route) { forward = true; nowOpen = false; if (top.key != r.key) stack.add(r) }
    fun tab(id: String) { forward = true; nowOpen = false; LastFocus.fr = null; stack.clear(); stack.add(Route.Tab(id)) }
    /** False when there is nothing left to close (the activity then leaves the app). */
    fun back(): Boolean {
        forward = false
        when {
            nowOpen -> nowOpen = false
            stack.size > 1 -> stack.removeAt(stack.size - 1)
            tab != "home" -> tab("home")
            else -> return false
        }
        return true
    }
}

class NavItem(val id: String, val label: String, val icon: ImageVector)
val TABS = listOf(
    NavItem("home", "Home", Lucide.House), NavItem("search", "Search", Lucide.Search), NavItem("charts", "Charts", Lucide.ListOrdered), NavItem("artists", "Artists", Lucide.User),
    NavItem("podcasts", "Podcasts", Lucide.Mic), NavItem("radio", "Radio", Lucide.Radio), NavItem("playlists", "Playlists", Lucide.ListMusic), NavItem("now", "Now Playing", Lucide.Disc3),
)

class MainActivity : ComponentActivity() {
    private var phone by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        phone = isPhone(this)
        requestedOrientation = if (phone) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (phone) androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false) else Phone.start(this)
        if (phone && android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        shared(intent)
        kotlinx.coroutines.MainScope().launch { Account.check() }
        setContent { if (phone) PhoneCanvas { LaunchedEffect(Account.signedIn) { Account.trial() }; if (!Account.signedIn) LoginScreen() else if (Account.trialEnded.isNotEmpty()) TrialEnded() else if (Account.trialWelcome > 0) TrialWelcome() else MobileApp() } else TvCanvas(true) { if (Account.signedIn) App() else LoginScreen() } }
    }

    override fun onResume() { super.onResume(); Updater.check(this); if (phone) kotlinx.coroutines.MainScope().launch { Account.trial() } }

    private fun shared(i: android.content.Intent?) { if (phone && i?.action == android.content.Intent.ACTION_SEND) i.getStringExtra(android.content.Intent.EXTRA_TEXT)?.takeIf { "spotify" in it }?.let { Nav.importLink = it } }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); shared(intent) }

    /** Safety net: a remote's arrow keys on something mistaken for a phone switch it to the TV layout for good. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (phone && e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER && e.device?.let { it.sources and android.view.InputDevice.SOURCE_DPAD == android.view.InputDevice.SOURCE_DPAD && !it.isVirtual } == true) {
            getSharedPreferences("tunes", MODE_PRIVATE).edit().putBoolean("tv", true).apply()
            recreate(); return true
        }
        return super.dispatchKeyEvent(e)
    }

    override fun onKeyDown(code: Int, e: KeyEvent?): Boolean {
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> Playback.toggle()
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> Playback.next()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> Playback.prev()
            else -> return super.onKeyDown(code, e)
        }
        return true
    }

    fun keepOn(on: Boolean) { if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
}

/** Shown once, the first time someone signs in on a phone. */
@Composable
private fun TrialWelcome() {
    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 30.dp).testTag("trial-welcome"), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Lucide.Gift, null, tint = Color(0xFF9FE3FA), modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(20.dp))
        T("Welcome to your one-month free trial", 25.sp, FontWeight.ExtraBold, lines = 3, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        T("Movies, Live TV and Music are yours on your phone and tablet, free for the next ${Account.trialWelcome} days. We hope you enjoy it.", 15.sp, color = Color(0xFFC3CAE0), lines = 8, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.testTag("trial-welcome-message"))
        Spacer(Modifier.height(28.dp))
        PillButton("Start listening", primary = true, tag = "trial-welcome-start") { Account.welcomed() }
    }
}

/** Covers the phone app once the free month is over. */
@Composable
private fun TrialEnded() {
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 30.dp).testTag("trial-ended"), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Lucide.Clock, null, tint = Color(0xFF9FE3FA), modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(20.dp))
        T("Your free trial has ended", 24.sp, FontWeight.ExtraBold, lines = 2, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        T(Account.trialEnded, 15.sp, color = Color(0xFFC3CAE0), lines = 8, align = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.testTag("trial-ended-message"))
        Spacer(Modifier.height(26.dp))
        PillButton("I have upgraded, check again", primary = true, tag = "trial-ended-retry") { scope.launch { Account.trial() } }
        Spacer(Modifier.height(12.dp))
        PillButton("Sign out", Lucide.LogOut, tag = "trial-ended-signout") { Account.signOut() }
    }
}

/** The chip top-right and the hint line along the bottom, for whatever is on screen. */
private fun hints(): Pair<String, String> = when {
    Nav.nowOpen -> "NOW PLAYING" to "BACK  CHOOSE ANOTHER SONG     ↑  MENU     OK  PLAY / PAUSE     ←  →  SEEK"
    else -> when (val r = Nav.top) {
        is Route.Tab -> when (r.id) {
            "home" -> "OK  SELECT" to "↑  ↓  CHANGE ROW     ←  →  BROWSE     OK  SELECT"
            "search" -> "TYPE TO SEARCH" to "←  →  ↑  ↓  MOVE     OK  TYPE OR PLAY     BACK  RETURN"
            else -> "MENU  ${r.id.uppercase()}" to "←  →  BROWSE     OK  SELECT     BACK  HOME"
        }
        else -> "↓  SCROLL SONGS" to "↑  ↓  SCROLL     OK  PLAY SONG     HOLD OK  ADD TO PLAYLIST     BACK  RETURN"
    }
}

@Composable
fun App() {
    val act = androidx.compose.ui.platform.LocalContext.current as? MainActivity
    BackHandler { if (!Nav.back()) Nav.exitAsk = true }
    LaunchedEffect(Playback.playing, Nav.nowOpen) { act?.keepOn(Playback.playing && Nav.nowOpen) }
    LaunchedEffect(Nav.nowOpen, Nav.pickFor, Nav.newList, Nav.importLink, Nav.exitAsk, Nav.dj, Nav.account, JoinMix.screen, JoinMix.ask) { if (JoinMix.screen.isEmpty() && JoinMix.ask == null && Nav.pickFor == null && !Nav.newList && Nav.importLink == null && !Nav.exitAsk && !Nav.dj && !Nav.account) { delay(140); runCatching { (if (Nav.nowOpen) Focus.play else LastFocus.fr)?.requestFocus() } } }
    val line = hints().second
    Box(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Color(0xFF0F2C50), 0.45f to Color.Transparent))) {
        Box(Modifier.fillMaxSize().padding(top = 96.dp, bottom = 30.dp)) {
            Screens()
            androidx.compose.animation.AnimatedVisibility(Playback.current != null && !Nav.nowOpen, Modifier.align(Alignment.BottomEnd).padding(end = pad, bottom = 12.dp), enter = fadeIn() + slideInVertically { it }, exit = fadeOut()) { MiniChip() }
        }
        androidx.compose.animation.AnimatedVisibility(Nav.nowOpen, enter = fadeIn(tween(220)) + slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it / 10 }, exit = fadeOut(tween(180))) { NowPlaying() }
        TopBar(big = Nav.top.key == "tab:home" && !Nav.nowOpen)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = pad).height(30.dp)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Hair))
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Mono(line, 8.sp, Txt2, Modifier.weight(1f), spacing = 1.6.sp, caps = false)
                Mono("ON NOW TUNES  v" + BuildConfig.VERSION_NAME, 8.sp, Brand, spacing = 1.6.sp, caps = false)
            }
        }
        Nav.pickFor?.let { PlaylistPicker(it) { Nav.pickFor = null } }
        if (Nav.newList) PlaylistPicker(null) { Nav.newList = false }
        Nav.importLink?.let { SpotifyImport(it) { Nav.importLink = null } }
        androidx.compose.animation.AnimatedVisibility(Nav.dj, enter = fadeIn(tween(250)), exit = fadeOut(tween(200))) { DjScreen() }
        MixLayer()
        if (Nav.account) AccountPanel()
        if (Nav.exitAsk) ExitAsk()
        Toast()
    }
}

@Composable
private fun Screens() {
    val holder = rememberSaveableStateHolder()
    val dir = if (Nav.forward) 1 else -1
    AnimatedContent(
        Nav.top, label = "screens", contentKey = { it.key },
        transitionSpec = { (fadeIn(tween(200)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { dir * it / 14 }) togetherWith (fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { -dir * it / 18 }) using androidx.compose.animation.SizeTransform(clip = false) },
    ) { r ->
        holder.SaveableStateProvider(r.key) {
            when (r) {
                is Route.Tab -> when (r.id) {
                    "search" -> SearchScreen(); "charts" -> ChartsScreen(); "artists" -> ArtistsScreen(); "radio" -> RadioScreen()
                    "podcasts" -> PodcastsScreen(); "playlists" -> PlaylistsScreen(); else -> HomeScreen()
                }
                is Route.MixR -> MixScreen(r.mixes, r.kicker, r.title)
                is Route.AlbumR -> AlbumScreen(r.id)
                is Route.ArtistR -> ArtistScreen(r.id)
                Route.Liked -> ListScreen("Liked Songs", Store.likes, "Songs you favourite in the player show up here.")
                Route.Recents -> ListScreen("Recently Played", Store.recents, "Nothing played yet.")
                is Route.UserListR -> Store.lists.firstOrNull { it.id == r.id }?.let { ListScreen(it.name, it.tracks, "This playlist is empty. Use + Playlist in the player to add the song that is playing.") }
                is Route.PodcastR -> PodcastScreen(r.pod)
                Route.Connect -> ConnectScreen()
            }
        }
    }
}

/** The ON NOW TUNES mark: sound bars, plus the framed badge on Home. */
@Composable
fun Logo(big: Boolean, modifier: Modifier = Modifier) {
    // On the box: the ON NOW TV V2.1 mark with the app's name beside it. Phones keep On The Go.
    if (!LocalTv.current) { OtgLogo(if (big) 150.dp else 100.dp, modifier); return }
    val w = if (big) 146.dp else 96.dp
    Row(modifier.testTag("app-logo"), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.v21_logo), "ON NOW TV V2.1", Modifier.size(w, w / 2), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
        T("Music", if (big) 24.sp else 16.sp, FontWeight.ExtraBold, Color.White, Modifier.padding(start = if (big) 4.dp else 2.dp), spacing = (-0.6).sp)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TopBar(big: Boolean) {
    var foc by remember { mutableIntStateOf(-1) }
    val sel = if (Nav.nowOpen) TABS.lastIndex else TABS.indexOfFirst { it.id == Nav.tab }
    val idx = if (foc >= 0) foc else sel
    val x by androidx.compose.animation.core.animateDpAsState(12.dp + 58.dp * idx.coerceAtLeast(0), androidx.compose.animation.core.spring(dampingRatio = 0.72f, stiffness = 420f), label = "slider")
    val lit by androidx.compose.animation.core.animateFloatAsState(if (foc >= 0) 1f else 0f, tween(160), label = "lit")
    // Frosted bar: lit from above, a soft coloured glow underneath, and a bright bead that slides to the focused icon.
    val glass = Brush.verticalGradient(listOf(Color(0xF22A3260), Color(0xF2121733), Color(0xF2080B1A)))
    val bevel = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.05f)))
    Box(Modifier.fillMaxWidth().height(150.dp)
        .focusProperties { exit = { d -> if (Nav.nowOpen && d == androidx.compose.ui.focus.FocusDirection.Down) Focus.play else FocusRequester.Default } }.focusGroup()) {
        Logo(big, Modifier.align(Alignment.TopStart).padding(start = if (big) 36.dp else pad - 8.dp, top = 14.dp))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 26.dp).height(46.dp)
            .drawBehind {
                drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x552190E3), Color.Transparent), -8.dp.toPx(), size.height + 26.dp.toPx()), androidx.compose.ui.geometry.Offset(-14.dp.toPx(), 4.dp.toPx()), androidx.compose.ui.geometry.Size(size.width + 28.dp.toPx(), size.height + 20.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(40.dp.toPx()))
            }
            .background(glass, CircleShape).border(1.dp, bevel, CircleShape)) {
            if (idx >= 0) Box(Modifier.align(Alignment.CenterStart).offset(x = x).size(36.dp)
                .drawBehind { drawCircle(Brush.radialGradient(listOf(Brand.copy(alpha = 0.55f * lit), Color.Transparent), radius = size.minDimension), size.minDimension) }
                .background(Brush.linearGradient(listOf(Brand.copy(alpha = 0.22f + 0.78f * lit), Color(0xFF48BBFA).copy(alpha = 0.22f + 0.78f * lit))), CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.35f + 0.5f * lit), CircleShape))
            // The name rides under the highlight, outside the row, so it can never push the icons sideways.
            if (idx >= 0) Box(Modifier.align(Alignment.CenterStart).offset(x = x - 42.dp, y = 40.dp).width(120.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.background(Color(0xF2121733), RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(TABS[idx].label, 10.5.sp, FontWeight.Bold, BrandHi) }
            }
            Row(Modifier.fillMaxHeight().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                TABS.forEachIndexed { i, item ->
                    Box(contentAlignment = Alignment.Center) {
                        Press({ if (item.id == "now") { if (Playback.current != null) Nav.nowOpen = true else Playback.message = "Nothing is playing yet — pick a song" } else Nav.tab(item.id) }, tag = "tunes-nav-${item.id}", shape = CircleShape, lift = 1.12f, ring = false,
                            requester = if (item.id == "now") Focus.navNow else null, onFocus = { if (it) foc = i else if (foc == i) foc = -1 }) { _ ->
                            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { Icon(item.icon, null, Modifier.size(17.dp), tint = if (i == idx) (if (foc >= 0) Ink else BrandHi) else Txt2) }
                        }
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.TopCenter).offset(x = 300.dp).padding(top = 26.dp)) { DjButton() }
        Box(Modifier.align(Alignment.TopEnd).padding(end = pad, top = 26.dp)) { AvatarButton() }
    }
}

/** Small "still playing" pill shown bottom-right whenever the full-screen player is closed. OK opens the player again. */
@Composable
private fun MiniChip() {
    val t = Playback.current ?: return
    Press({ Nav.nowOpen = true }, tag = "tunes-mini-player", shape = RoundedCornerShape(12.dp), lift = 1.04f) { f ->
        Row(Modifier.height(46.dp).widthIn(max = 380.dp).background(if (f) Color(0xFF123847) else Color(0xF2121830)).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))).padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(t.cover, Modifier.size(32.dp), RoundedCornerShape(6.dp), 100)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f, fill = false)) {
                T(t.title, 12.5.sp, FontWeight.Bold, modifier = Modifier.testTag("mini-player-title"))
                Mono(if (Playback.buffering) "Loading" else if (t.kind == "radio") "Live radio · now playing" else if (Playback.playing) "Still playing" else "Paused", 7.5.sp, Brand, Modifier.padding(top = 3.dp), spacing = 1.4.sp)
            }
            Spacer(Modifier.width(14.dp))
            EqBars(Playback.playing, Modifier.size(14.dp))
        }
    }
}

@Composable
private fun BoxScope.Toast() {
    val msg = Playback.message
    LaunchedEffect(msg) { if (msg != null) { delay(3500); if (Playback.message == msg) Playback.message = null } }
    AnimatedVisibility(msg != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 46.dp), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Box(Modifier.clip(CircleShape).background(Color(0xFF232A52)).padding(horizontal = 20.dp, vertical = 11.dp)) { T(msg ?: "", 13.5.sp, FontWeight.SemiBold, modifier = Modifier.widthIn(max = 620.dp), lines = 2) }
    }
}

/** Puts remote focus on a screen's main control when the screen opens. */
@Composable
fun rememberEntryFocus(ready: Boolean = true): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(ready) { if (ready) { delay(120); runCatching { fr.requestFocus() } } }
    return fr
}
