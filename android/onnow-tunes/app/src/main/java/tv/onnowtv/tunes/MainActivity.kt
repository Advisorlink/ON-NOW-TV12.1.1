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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay

sealed class Route(val key: String) {
    class Tab(val id: String) : Route("tab:$id")
    class MixR(val mixes: List<Mix>, val kicker: String = "Playlist", val karaoke: Boolean = false, val title: String = "") : Route("mix:${mixes.first().id}:${mixes.size}:$karaoke")
    class AlbumR(val id: String) : Route("album:$id")
    class ArtistR(val id: String) : Route("artist:$id")
    object Liked : Route("liked")
    object Recents : Route("recents")
    class UserListR(val id: String) : Route("ulist:$id")
    class PodcastR(val pod: Podcast) : Route("pod:${pod.id}")
    object Party : Route("party")
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Tab("home"))
    var nowOpen by mutableStateOf(false)
    var stageOpen by mutableStateOf(false)
    var menuFor by mutableStateOf<Track?>(null)
    var forward by mutableStateOf(true)
    val top: Route get() = stack.last()
    val tab: String get() = (stack.first() as Route.Tab).id

    fun go(r: Route) { forward = true; nowOpen = false; menuFor = null; if (top.key != r.key) stack.add(r) }
    fun tab(id: String) { forward = true; nowOpen = false; stack.clear(); stack.add(Route.Tab(id)) }
    /** False when there is nothing left to close (the activity should then leave the app). */
    fun back(): Boolean {
        forward = false
        when {
            menuFor != null -> menuFor = null
            stageOpen -> { stageOpen = false; if (Playback.current?.kind == "karaoke") Playback.stop() }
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
    NavItem("home", "Home", Lucide.House), NavItem("search", "Search", Lucide.Search),
    NavItem("radio", "Radio", Lucide.Radio), NavItem("podcasts", "Podcasts", Lucide.Compass), NavItem("karaoke", "Karaoke", Lucide.Mic), NavItem("library", "Library", Lucide.Library),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Anything that is not a phone gets the TV layout: boxes that pose as tablets, projectors, and real tablets (it works by touch too).
        tv = isTvDevice(this) || resources.configuration.smallestScreenWidthDp >= 520 || getSharedPreferences("tunes", MODE_PRIVATE).getBoolean("tv", false)
        setContent { TvCanvas(tv) { App() } }
    }

    private var tv by mutableStateOf(false)

    /** Safety net: the first press of a remote's arrow keys switches a box that was mistaken for a tablet to the TV layout, for good. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (!tv && e.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) {
            tv = true; getSharedPreferences("tunes", MODE_PRIVATE).edit().putBoolean("tv", true).apply()
            return true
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

@Composable
fun App() {
    val tv = LocalTv.current
    val act = androidx.compose.ui.platform.LocalContext.current as? MainActivity
    BackHandler(enabled = Nav.stack.size > 1 || Nav.tab != "home" || Nav.nowOpen || Nav.stageOpen || Nav.menuFor != null) { Nav.back() }
    LaunchedEffect(Playback.playing, Nav.nowOpen, Nav.stageOpen) { act?.keepOn(Playback.playing && (Nav.nowOpen || Nav.stageOpen)) }

    Box(Modifier.fillMaxSize().background(Bg).then(if (tv) Modifier else Modifier.systemBarsPadding())) {
        if (tv) Column(Modifier.fillMaxSize()) {
            Row(Modifier.weight(1f)) { Rail(); Box(Modifier.weight(1f).fillMaxHeight()) { Screens() } }
            AnimatedVisibility(Playback.current != null && !Nav.nowOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) { MiniPlayer() }
        } else Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                Screens()
                androidx.compose.animation.AnimatedVisibility(Playback.current != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) { MiniPlayer() }
            }
            BottomBar()
        }

        AnimatedVisibility(Nav.nowOpen, enter = slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(300)) { it } + fadeOut(tween(250))) { NowPlaying() }
        AnimatedVisibility(Nav.stageOpen, enter = fadeIn(tween(300)), exit = fadeOut(tween(250))) { KaraokeStage() }
        Nav.menuFor?.let { TrackMenu(it) }
        Toast()
    }
}

@Composable
private fun Screens() {
    val holder = rememberSaveableStateHolder()
    val dir = if (Nav.forward) 1 else -1
    AnimatedContent(
        Nav.top, label = "screens", contentKey = { it.key },
        transitionSpec = { (fadeIn(tween(260)) + slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { dir * it / 12 }) togetherWith (fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { -dir * it / 16 }) },
    ) { r ->
        holder.SaveableStateProvider(r.key) {
            when (r) {
                is Route.Tab -> when (r.id) {
                    "search" -> SearchScreen(); "library" -> LibraryScreen(); "radio" -> RadioScreen()
                    "podcasts" -> PodcastsScreen(); "karaoke" -> KaraokeScreen(); else -> HomeScreen()
                }
                is Route.MixR -> MixScreen(r.mixes, r.kicker, r.title, r.karaoke)
                is Route.AlbumR -> AlbumScreen(r.id)
                is Route.ArtistR -> ArtistScreen(r.id)
                Route.Liked -> ListScreen("Liked Songs", "${Store.likes.size} songs", "", Store.likes, "Songs you like will show up here. Hold OK or tap the dots on any song.")
                Route.Recents -> ListScreen("Recently played", "", "", Store.recents, "Nothing played yet.")
                is Route.UserListR -> Store.lists.firstOrNull { it.id == r.id }?.let { ListScreen(it.name, "${it.tracks.size} songs", "", it.tracks, "This playlist is empty. Add songs from the menu on any song.") }
                is Route.PodcastR -> PodcastScreen(r.pod)
                Route.Party -> PartyScreen()
            }
        }
    }
}

@Composable
private fun Rail() {
    Column(Modifier.width(62.dp).fillMaxHeight().background(Color(0xFF07010F)).padding(vertical = 22.dp).focusGroup(), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Lucide.Music2, null, Modifier.size(26.dp), tint = Brand)
        Spacer(Modifier.height(30.dp))
        TABS.forEach { item ->
            val on = Nav.tab == item.id
            Press({ Nav.tab(item.id) }, Modifier.padding(vertical = 3.dp), "tunes-nav-${item.id}", shape = RoundedCornerShape(12.dp), lift = 1.12f, ring = false) { f ->
                Row(Modifier.width(62.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.padding(start = 9.dp).width(3.dp).height(24.dp).clip(CircleShape).background(if (on) Brand else Color.Transparent))
                    Box(Modifier.padding(start = 5.dp).size(38.dp).clip(RoundedCornerShape(11.dp)).background(if (f) Brand.copy(alpha = 0.22f) else Color.Transparent), contentAlignment = Alignment.Center) {
                        Icon(item.icon, null, Modifier.size(19.dp), tint = if (on || f) Brand else Color.White.copy(alpha = 0.78f))
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Mono("v" + BuildConfig.VERSION_NAME, 8.sp, Txt3, Modifier.testTag("app-version"), spacing = 0.5.sp, caps = false)
    }
}


@Composable
private fun BottomBar() {
    Row(Modifier.fillMaxWidth().background(Color(0xFF07010F)).navigationBarsPadding().padding(top = 6.dp, bottom = 6.dp)) {
        TABS.forEach { item ->
            val on = Nav.tab == item.id
            Press({ Nav.tab(item.id) }, Modifier.weight(1f), "tunes-nav-${item.id}", shape = RoundedCornerShape(12.dp), lift = 1f, ring = false) { _ ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(item.icon, null, Modifier.size(22.dp), tint = if (on) Brand else Txt2)
                    Spacer(Modifier.height(4.dp))
                    T(item.label, 10.5.sp, if (on) FontWeight.Bold else FontWeight.Medium, if (on) Txt else Txt3)
                }
            }
        }
    }
}

@Composable
private fun BoxScope.Toast() {
    val msg = Playback.message
    LaunchedEffect(msg) { if (msg != null) { delay(3500); if (Playback.message == msg) Playback.message = null } }
    AnimatedVisibility(msg != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Box(Modifier.clip(CircleShape).background(Color(0xFF401A6A)).padding(horizontal = 20.dp, vertical = 11.dp)) { T(msg ?: "", 13.5.sp, FontWeight.SemiBold, modifier = Modifier.widthIn(max = 520.dp), lines = 2) }
    }
}

/** Puts remote focus on a screen's main control when the screen opens (TV only). */
@Composable
fun rememberEntryFocus(ready: Boolean = true): FocusRequester {
    val fr = remember { FocusRequester() }
    val tv = LocalTv.current
    LaunchedEffect(ready) { if (tv && ready) { delay(120); runCatching { fr.requestFocus() } } }
    return fr
}
