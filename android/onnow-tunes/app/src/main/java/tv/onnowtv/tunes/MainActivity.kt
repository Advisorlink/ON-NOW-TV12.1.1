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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay

sealed class Route(val key: String) {
    class Tab(val id: String) : Route("tab:$id")
    class MixR(val mix: Mix, val karaoke: Boolean = false) : Route("mix:${mix.id}:$karaoke")
    class AlbumR(val id: String) : Route("album:$id")
    class ArtistR(val id: String) : Route("artist:$id")
    class DecadeR(val id: String) : Route("decade:$id")
    class GenreR(val id: String) : Route("genre:$id")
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
    NavItem("home", "Home", Lucide.House), NavItem("search", "Search", Lucide.Search), NavItem("library", "Library", Lucide.Library),
    NavItem("radio", "Radio", Lucide.Radio), NavItem("podcasts", "Podcasts", Lucide.Podcast), NavItem("karaoke", "Karaoke", Lucide.MicVocal),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = isTvDevice(this)
        setContent { TvCanvas(tv) { App() } }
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
        if (tv) Row(Modifier.fillMaxSize()) {
            Rail()
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f)) { Screens() }
                AnimatedVisibility(Playback.current != null && !Nav.nowOpen, enter = slideInVertically { it }, exit = slideOutVertically { it }) { MiniPlayer() }
            }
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
                is Route.MixR -> MixScreen(r.mix, r.karaoke)
                is Route.AlbumR -> AlbumScreen(r.id)
                is Route.ArtistR -> ArtistScreen(r.id)
                is Route.DecadeR -> Catalogue.decades.first { it.id == r.id }.let { GroupScreen(it.label, it.tag, it.a, it.b, it.mixes) }
                is Route.GenreR -> Catalogue.genres.first { it.id == r.id }.let { GroupScreen(it.label, "Genre", it.a, it.b, it.mixes) }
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
    Column(Modifier.width(196.dp).fillMaxHeight().background(Color(0xFF07090C)).padding(horizontal = 14.dp, vertical = 26.dp).focusGroup()) {
        Row(Modifier.padding(start = 10.dp, bottom = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(Brush.linearGradient(listOf(Brand, Color(0xFF12B8A6)))), contentAlignment = Alignment.Center) { Icon(Lucide.AudioLines, null, Modifier.size(17.dp), tint = Bg) }
            Spacer(Modifier.width(10.dp))
            T("Tunes", 20.sp, FontWeight.ExtraBold, spacing = (-0.5).sp)
        }
        TABS.forEach { item ->
            val on = Nav.tab == item.id
            Press({ Nav.tab(item.id) }, Modifier.fillMaxWidth().padding(vertical = 3.dp), "nav-${item.id}", shape = RoundedCornerShape(12.dp), lift = 1.03f, ring = false) { f ->
                Row(Modifier.fillMaxWidth().height(46.dp).background(if (f) Color.White.copy(alpha = 0.14f) else if (on) Color.White.copy(alpha = 0.06f) else Color.Transparent).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(18.dp).clip(CircleShape).background(if (on) Brand else Color.Transparent))
                    Spacer(Modifier.width(10.dp))
                    Icon(item.icon, null, Modifier.size(19.dp), tint = if (on) Brand else if (f) Txt else Txt2)
                    Spacer(Modifier.width(13.dp))
                    T(item.label, 14.5.sp, if (on || f) FontWeight.Bold else FontWeight.Medium, if (on || f) Txt else Txt2)
                }
            }
        }
    }
}

@Composable
private fun BottomBar() {
    Row(Modifier.fillMaxWidth().background(Color(0xFF07090C)).navigationBarsPadding().padding(top = 6.dp, bottom = 6.dp)) {
        TABS.forEach { item ->
            val on = Nav.tab == item.id
            Press({ Nav.tab(item.id) }, Modifier.weight(1f), "nav-${item.id}", shape = RoundedCornerShape(12.dp), lift = 1f, ring = false) { _ ->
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
        Box(Modifier.clip(CircleShape).background(Color(0xFF262C3A)).padding(horizontal = 20.dp, vertical = 11.dp)) { T(msg ?: "", 13.5.sp, FontWeight.SemiBold, modifier = Modifier.widthIn(max = 520.dp), lines = 2) }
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
