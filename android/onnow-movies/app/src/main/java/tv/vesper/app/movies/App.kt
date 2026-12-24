package tv.vesper.app.movies

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import tv.vesper.app.BuildConfig
import tv.vesper.app.ExoPlayerActivity
import tv.vesper.app.VlcPlayerActivity

sealed class Route(val key: String) {
    class Tab(val id: String) : Route("tab:$id")
    class DetailR(val t: Title) : Route("title:${t.id}")
    class BrandR(val b: Hub) : Route("brand:${b.kind}:${b.slug}")
    class PersonR(val id: String, val name: String) : Route("person:$id")
}

object Nav {
    val stack = mutableStateListOf<Route>(Route.Tab("home"))
    var forward by mutableStateOf(true)
    var exitAsk by mutableStateOf(false)
    var account by mutableStateOf(false)
    /** The profile being edited from Settings. */
    var editing by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    /** Not null from the moment something is picked to play until its player closes. */
    var launch by mutableStateOf<Launch?>(null)
    /** True while another screen (the player) is in front. */
    var paused by mutableStateOf(false)
    /** A trailer filling the screen. */
    var trailer by mutableStateOf<Trailer?>(null)
    /** True while a trailer is being found for the whole screen. */
    var trailerWait by mutableStateOf(false)
    val top: Route get() = stack.last()
    val tab: String get() = (stack.first() as Route.Tab).id
    fun go(r: Route) { forward = true; if (top.key != r.key) stack.add(r) }
    fun tab(id: String) { forward = true; LastFocus.fr = null; stack.clear(); stack.add(Route.Tab(id)) }
    fun open(t: Title) = go(Route.DetailR(t))
    fun back(): Boolean {
        forward = false
        when { stack.size > 1 -> stack.removeAt(stack.size - 1); tab != "home" -> tab("home"); else -> return false }
        return true
    }
}

class NavItem(val id: String, val label: String, val icon: ImageVector)
val TABS = listOf(
    NavItem("home", "Home", Lucide.House), NavItem("search", "Search", Lucide.Search), NavItem("movies", "Movies", Lucide.Film),
    NavItem("series", "TV Shows", Lucide.Tv), NavItem("boxsets", "Box Sets", Lucide.Boxes), NavItem("anime", "Anime", Lucide.Swords), NavItem("calendar", "Calendar", Lucide.CalendarDays), NavItem("mylist", "My List", Lucide.Library),
    NavItem("party", "Watch Together", Lucide.Users), NavItem("settings", "Settings", Lucide.Settings),
)

/** What's playing, so its position can go into Continue Watching when the player closes. */
private class Playing(val cwId: String, val meta: Meta, val label: String)

/** What the loading screen shows from the moment something is picked until the player takes over. */
class Launch(val title: String, val backdrop: String, val poster: String, val facts: String, val synopsis: String, val type: String = "movie") { val pressedAt = android.os.SystemClock.elapsedRealtime() }

object Player {
    private var last: Playing? = null
    /** True while a player screen is open. */
    val playing get() = last != null
    private fun launchOf(t: Title, name: String = t.name, runtime: String = "", backdrop: String = t.backdrop, synopsis: String = t.synopsis) =
        Launch(name, backdrop.ifEmpty { artFor(t) }, t.poster, listOf(t.year, runtime, t.rating).filter { it.isNotEmpty() }.joinToString("  ·  "), synopsis, t.type)

    /** Same as V2: a movie cover plays straight away, a show opens its episodes. */
    fun open(ctx: android.content.Context, t: Title) {
        if (t.type == "series") { Nav.open(t); return }
        if (Nav.launch != null) return
        val mine = launchOf(t); Nav.launch = mine
        MainScope().launch {
            val imdb = runCatching { Catalog.imdbFor(t) }.getOrDefault("")
            Sources.note(imdb, t.name, t.year)
            // Look for the file while the film's details load, not after.
            val found = async { runCatching { Sources.find("movie", imdb) }.getOrNull() }
            val m = if (imdb.isEmpty()) null else runCatching { Catalog.meta("movie", imdb) }.getOrNull()
            if (Nav.launch !== mine) { found.cancel(); return@launch }
            if (m == null) { found.cancel(); Nav.launch = null; Nav.message = "Couldn't open ${t.name} right now — try again"; return@launch }
            start(ctx, m, null, mine, found = found.await())
        }
    }

    /** Continue Watching, as in V2: straight back into the film or the exact episode, where it was left. */
    fun resume(ctx: android.content.Context, e: CwEntry) {
        if (Nav.launch != null) return
        val t = Title(e.imdb, e.type, e.title, e.poster, e.backdrop)
        val mine = launchOf(t, if (e.label.isNotEmpty()) "${e.title} · ${e.label}" else e.title); Nav.launch = mine
        Sources.note(e.imdb, e.title, "")
        MainScope().launch {
            val found = async { runCatching { Sources.find(e.type, e.id) }.getOrNull() }
            val m = runCatching { Catalog.meta(e.type, e.imdb) }.getOrNull()
            if (Nav.launch !== mine) { found.cancel(); return@launch }
            if (m == null) { found.cancel(); Nav.launch = null; Nav.message = "Couldn't open ${e.title} right now — try again"; return@launch }
            val ep = if (e.type == "series") m.episodes.firstOrNull { it.id == e.id } ?: run { found.cancel(); Nav.launch = null; Nav.open(m.t); return@launch } else null
            start(ctx, m, ep, mine, found = found.await())
        }
    }

    fun play(ctx: android.content.Context, m: Meta, ep: Episode? = null, replace: Boolean = false, fresh: Boolean = false) {
        if (Nav.launch != null && !replace) return
        if (replace) last?.let { old -> last = null; MoviesActivity.closePlayers?.invoke(); MainScope().launch { delay(700); Store.recordProgress(ctx, old.cwId, old.meta, old.label) } }
        val mine = launchFor(m, ep)
        Nav.launch = mine
        MainScope().launch { start(ctx, m, ep, mine, fresh = fresh) }
    }

    /** Choose Stream: play the source the viewer picked. */
    fun playFrom(ctx: android.content.Context, m: Meta, ep: Episode?, list: List<Stream>, index: Int) {
        if (Nav.launch != null) return
        val mine = launchFor(m, ep)
        Nav.launch = mine
        MainScope().launch { start(ctx, m, ep, mine, list, index) }
    }

    private fun launchFor(m: Meta, ep: Episode?): Launch {
        val label = ep?.let { "S%02dE%02d".format(it.season, it.number) } ?: ""
        return launchOf(m.t, if (ep != null) "${m.t.name} · $label" else m.t.name, m.runtime, ep?.thumb?.ifEmpty { null } ?: m.t.backdrop, ep?.overview?.ifEmpty { null } ?: m.t.synopsis)
    }

    private suspend fun start(ctx: android.content.Context, m: Meta, ep: Episode?, mine: Launch, preset: List<Stream>? = null, index: Int = 0, found: Pair<List<Stream>, Boolean>? = null, fresh: Boolean = false) {
        val sid = ep?.id ?: m.t.id
        val label = ep?.let { "S%02dE%02d".format(it.season, it.number) } ?: ""
        val (list, pending) = preset?.let { it to false } ?: found ?: runCatching { Sources.find(m.t.type, sid) }.getOrDefault(emptyList<Stream>() to false)
        if (Nav.launch !== mine) return
        if (list.isEmpty()) { Nav.launch = null; Nav.message = "No working sources found for ${m.t.name} yet — try again later"; return }
        val resume = if (fresh) 0L else Store.positionFor(ctx, sid)   // fresh: "Start from the beginning" was chosen
        val pick = list[index.coerceIn(0, list.lastIndex)]
        val located = tv.vesper.app.VodWarm.relayFor(pick.url) != null
        tv.vesper.app.VodWarm.warm(pick.url)
        Diag.send(mapOf("kind" to "vod_launch", "wait_ms" to android.os.SystemClock.elapsedRealtime() - mine.pressedAt, "type" to m.t.type, "source" to pick.source.take(40), "located" to located, "choices" to list.size, "direct" to Sources.why(sid), "title_id" to sid))
        val cls = if (!pick.url.startsWith("magnet:", true) && ExoPlayerActivity.shouldUseExoPlayer(ctx)) ExoPlayerActivity::class.java else VlcPlayerActivity::class.java
        last = Playing(sid, m, label)
        EpisodeQueue.set(m, ep)
        runCatching {
            ctx.startActivity(Intent(ctx, cls).apply {
                if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(VlcPlayerActivity.EXTRA_URL, pick.url)
                putExtra(VlcPlayerActivity.EXTRA_TITLE, if (ep != null) "${m.t.name} · $label ${ep.name}" else m.t.name)
                putExtra(VlcPlayerActivity.EXTRA_SUB_URL, "")
                putExtra(VlcPlayerActivity.EXTRA_POSTER, m.t.poster)
                putExtra(VlcPlayerActivity.EXTRA_BACKDROP, mine.backdrop)
                putExtra(VlcPlayerActivity.EXTRA_SYNOPSIS, mine.synopsis)
                putExtra(VlcPlayerActivity.EXTRA_YEAR, m.t.year)
                putExtra(VlcPlayerActivity.EXTRA_RATING, m.t.rating)
                putExtra(VlcPlayerActivity.EXTRA_RUNTIME, m.runtime)
                putExtra(VlcPlayerActivity.EXTRA_GENRES, m.genres.joinToString(" · "))
                putExtra(VlcPlayerActivity.EXTRA_TYPE, m.t.type)
                putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, resume)
                putExtra(VlcPlayerActivity.EXTRA_CW_ID, sid)
                putExtra(VlcPlayerActivity.EXTRA_STREAMS_JSON, Sources.json(list, sid, pending))
                putExtra(VlcPlayerActivity.EXTRA_CURRENT_STREAM_IDX, list.indexOf(pick))
            })
        }.onFailure { last = null; Nav.launch = null; Nav.message = "Couldn't start the player — try again" }
    }

    /** The loading screen stays up behind the player and is cleared when the player closes. */
    fun returned(ctx: android.content.Context) {
        val was = last ?: return
        last = null
        Store.recordProgress(ctx, was.cwId, was.meta, was.label)
        Nav.launch = null
    }
}

class MoviesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getSharedPreferences("app_meta", MODE_PRIVATE).edit().putString("backend_base", BASE).apply()
        Account.init(this)
        tv.vesper.app.PlayerDockSkin.brand = "ON NOW MOVIES"
        EpisodeQueue.install(this)
        Diag.install()
        Device.phone = isPhone(this)
        Trial.init(this)
        requestedOrientation = if (Device.phone) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (Device.phone) {
            // A phone keeps its status bar and lets the keyboard push the page up; the TV stays full screen.
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        } else Phone.start(this)
        Calendar.schedule(this)
        if (intent?.getStringExtra("open") == "calendar") Nav.tab("calendar")
        setContent { if (Device.phone) PhoneCanvas { Root() } else TvCanvas { Root() } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (intent.getStringExtra("open") == "calendar") { Nav.launch = null; Nav.tab("calendar") } }

    override fun onResume() { super.onResume(); MainScope().launch { Trial.check() }; Nav.paused = false; closePlayers = { startActivity(Intent(this, MoviesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }; Player.returned(this) }
    override fun onPause() { super.onPause(); Nav.paused = true }
    override fun onDestroy() { super.onDestroy(); closePlayers = null }
    companion object { var closePlayers: (() -> Unit)? = null }
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    LaunchedEffect(Account.token) { if (Account.signedIn && !Store.ready) Store.load(ctx) }
    LaunchedEffect(Store.profile?.id) { if (Store.profile != null) Calendar.refresh(ctx, force = true) }
    LaunchedEffect(Account.token) { Trial.check() }
    when {
        !Account.signedIn -> LoginScreen()
        Device.phone && Trial.ended.isNotEmpty() -> TrialEnded()
        Device.phone && Trial.welcome > 0 -> TrialWelcome()
        !Store.ready -> Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) { Spinner() }
        Store.profile == null -> ProfilesScreen()
        else -> if (Device.phone) MobileApp() else App()
    }
}

/** Shown once, the first time someone signs in on a phone. */
@Composable
private fun TrialWelcome() {
    Column(Modifier.fillMaxSize().background(Bg).padding(horizontal = 30.dp).testTag("trial-welcome"), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Lucide.Gift, null, tint = Color(0xFF9FE3FA), modifier = Modifier.size(54.dp))
        Spacer(Modifier.height(20.dp))
        T("Welcome to your one-month free trial", 25.sp, FontWeight.ExtraBold, lines = 3, align = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        T("Movies, Live TV and Music are yours on your phone and tablet, free for the next ${Trial.welcome} days. We hope you enjoy it.", 15.sp, color = Color(0xFFC3CAE0), lines = 8, align = androidx.compose.ui.text.style.TextAlign.Center, lh = 1.5f, modifier = Modifier.testTag("trial-welcome-message"))
        Spacer(Modifier.height(28.dp))
        PillButton("Start watching", primary = true, tag = "trial-welcome-start") { Trial.welcomed() }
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
        T(Trial.ended, 15.sp, color = Color(0xFFC3CAE0), lines = 8, align = androidx.compose.ui.text.style.TextAlign.Center, lh = 1.5f, modifier = Modifier.testTag("trial-ended-message"))
        Spacer(Modifier.height(26.dp))
        PillButton("I have upgraded, check again", primary = true, tag = "trial-ended-retry") { scope.launch { Trial.check() } }
        Spacer(Modifier.height(12.dp))
        PillButton("Sign out", Lucide.LogOut, tag = "trial-ended-signout") { Account.signOut() }
    }
}

@Composable
fun App() {
    BackHandler { if (Nav.launch != null) Nav.launch = null else if (!Nav.back()) Nav.exitAsk = true }
    val asking = Calendar.due.isNotEmpty()
    LaunchedEffect(Nav.exitAsk, Nav.account, Nav.editing, Nav.top.key, Nav.trailer, Nav.trailerWait, SpeedTest.open, asking) { if (!Nav.exitAsk && !Nav.account && Nav.editing == null && Nav.trailer == null && !Nav.trailerWait && !SpeedTest.open && !asking) { delay(160); runCatching { LastFocus.fr?.requestFocus() } } }
    Box(Modifier.fillMaxSize().background(Bg).background(Brush.verticalGradient(0f to Haze, 0.45f to Color.Transparent))) {
        Box(Modifier.fillMaxSize().padding(top = if (Nav.top is Route.DetailR) 0.dp else 96.dp, bottom = if (Nav.top is Route.DetailR) 0.dp else 12.dp)) { Screens() }
        if (Nav.top !is Route.DetailR) TopBar(big = Nav.top.key == "tab:home")
        if (Nav.trailerWait) TrailerWait()
        Nav.trailer?.let { FullTrailer(it) }
        Nav.launch?.let { LaunchScreen(it) }
        if (Nav.account) AccountPanel()
        Nav.editing?.let { id -> ProfileEditor(id) { Nav.editing = null } }
        if (Nav.launch == null && !Nav.paused && !Nav.exitAsk && !Nav.account && Nav.editing == null && !SpeedTest.open) NewEpisodes()
        SpeedTestDialog()
        if (Nav.exitAsk) ExitAsk()
        Toast()
    }
}

@Composable
internal fun Screens() {
    val holder = rememberSaveableStateHolder()
    val dir = if (Nav.forward) 1 else -1
    AnimatedContent(
        Nav.top, label = "screens", contentKey = { it.key },
        transitionSpec = { (fadeIn(tween(200)) + slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { dir * it / 14 }) togetherWith (fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { -dir * it / 18 }) using androidx.compose.animation.SizeTransform(clip = false) },
    ) { r ->
        holder.SaveableStateProvider(r.key) {
            when (r) {
                is Route.Tab -> when (r.id) {
                    "search" -> SearchScreen(); "movies" -> BrowseScreen("movie"); "series" -> BrowseScreen("series")
                    "mylist" -> MyListScreen(); "calendar" -> CalendarScreen(); "phone" -> PhoneScreen(); "boxsets" -> BoxSetsScreen(); "anime" -> AnimeScreen(); "party" -> WatchTogetherScreen(); "settings" -> SettingsScreen(); else -> HomeScreen()
                }
                is Route.DetailR -> DetailScreen(r.t)
                is Route.BrandR -> if (r.b.kind == "collections") BoxSetScreen(r.b) else BrandScreen(r.b)
                is Route.PersonR -> PersonScreen(r.id, r.name)
            }
        }
    }
}

/** Turns the teal logo into the theme's colour: its hue is swung round to the accent's and its strength follows the accent's (grey on a grey theme). */
internal fun logoTint(accent: Color, base: Float = 195f): androidx.compose.ui.graphics.ColorFilter {
    val hsv = FloatArray(3); android.graphics.Color.colorToHSV(android.graphics.Color.argb(255, (accent.red * 255).toInt(), (accent.green * 255).toInt(), (accent.blue * 255).toInt()), hsv)
    val r = Math.toRadians((hsv[0] - base).toDouble()); val c = kotlin.math.cos(r).toFloat(); val n = kotlin.math.sin(r).toFloat(); val k = (hsv[1] / 0.8f).coerceAtMost(1.15f)
    val lr = 0.213f; val lg = 0.715f; val lb = 0.072f
    val hue = androidx.compose.ui.graphics.ColorMatrix(floatArrayOf(
        lr + c * (1 - lr) - n * lr, lg - c * lg - n * lg, lb - c * lb + n * (1 - lb), 0f, 0f,
        lr - c * lr + n * 0.143f, lg + c * (1 - lg) + n * 0.140f, lb - c * lb - n * 0.283f, 0f, 0f,
        lr - c * lr - n * (1 - lr), lg - c * lg + n * lg, lb + c * (1 - lb) + n * lb, 0f, 0f,
        0f, 0f, 0f, 1f, 0f))
    val out = androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(k) }; out *= hue
    return androidx.compose.ui.graphics.ColorFilter.colorMatrix(out)
}
private const val LOGO_ART = "https://customer-assets-jt897jd0.emergentagent.net/job_rebrand-app-5/artifacts/30e9f1e59546cf72_1797495671182.png"

/** The ON NOW TV Movies badge, in the theme's colour. Until the picture is on the box (or with no internet) the plain drawn mark stands in. */
@Composable
fun Logo(big: Boolean, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = if (big) 146.dp else 96.dp) {
    Box(modifier) { androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(tv.vesper.app.R.drawable.v21_logo), "ON NOW TV V2.1", Modifier.size(width, width / 2).testTag("app-logo"), contentScale = androidx.compose.ui.layout.ContentScale.Fit, colorFilter = logoTint(Brand)) }
}

@Composable
private fun DrawnLogo(big: Boolean, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val s = if (big) 78.dp else 30.dp
        Box(Modifier.size(s).clip(RoundedCornerShape(if (big) 20.dp else 8.dp)).background(Tile).border(if (big) 2.dp else 1.dp, Brush.linearGradient(listOf(VioletHi, Brand)), RoundedCornerShape(if (big) 20.dp else 8.dp)), contentAlignment = Alignment.Center) {
            Icon(Lucide.Clapperboard, null, Modifier.size(s * 0.5f), tint = BrandHi)
        }
        Spacer(Modifier.width(if (big) 14.dp else 9.dp))
        Column {
            Mono("ON NOW", if (big) 15.sp else 8.5.sp, Txt, spacing = if (big) 3.sp else 2.sp)
            androidx.compose.material3.Text("MOVIES", fontFamily = Pjs, fontWeight = FontWeight.ExtraBold, fontSize = if (big) 50.sp else 23.sp, letterSpacing = (-1).sp, lineHeight = if (big) 50.sp else 24.sp,
                style = androidx.compose.ui.text.TextStyle(brush = Brush.verticalGradient(listOf(Color.White, androidx.compose.ui.graphics.lerp(VioletHi, Color.White, 0.4f)))))
        }
    }
}

/** The frosted menu from ON NOW Tunes: a glowing bead slides to the focused icon and its name rides underneath. */
@Composable
private fun TopBar(big: Boolean) {
    var foc by remember { mutableIntStateOf(-1) }
    val sel = TABS.indexOfFirst { it.id == Nav.tab }
    val idx = if (foc >= 0) foc else sel
    val x by animateDpAsState(12.dp + 58.dp * idx.coerceAtLeast(0), spring(dampingRatio = 0.72f, stiffness = 420f), label = "slider")
    val lit by animateFloatAsState(if (foc >= 0) 1f else 0f, tween(160), label = "lit")
    val glass = Brush.verticalGradient(listOf(Color(0xF22A3260), Color(0xF2121733), Color(0xF2080B1A)))
    val bevel = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.05f)))
    Box(Modifier.fillMaxWidth().height(150.dp).focusGroup()) {
        Logo(big, Modifier.align(Alignment.TopStart).padding(start = if (big) 36.dp else pad - 8.dp, top = 14.dp))
        Box(Modifier.align(Alignment.TopCenter).padding(top = 26.dp).height(46.dp)
            .drawBehind { drawRoundRect(Brush.verticalGradient(listOf(Color.Transparent, Violet.copy(alpha = 0.33f), Color.Transparent), -8.dp.toPx(), size.height + 26.dp.toPx()), androidx.compose.ui.geometry.Offset(-14.dp.toPx(), 4.dp.toPx()), androidx.compose.ui.geometry.Size(size.width + 28.dp.toPx(), size.height + 20.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(40.dp.toPx())) }
            .background(glass, CircleShape).border(1.dp, bevel, CircleShape)) {
            if (idx >= 0) Box(Modifier.align(Alignment.CenterStart).offset(x = x).size(36.dp)
                .drawBehind { drawCircle(Brush.radialGradient(listOf(Brand.copy(alpha = 0.55f * lit), Color.Transparent), radius = size.minDimension), size.minDimension) }
                .background(Brush.linearGradient(listOf(Brand.copy(alpha = 0.22f + 0.78f * lit), VioletHi.copy(alpha = 0.22f + 0.78f * lit))), CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.35f + 0.5f * lit), CircleShape))
            if (idx >= 0) Box(Modifier.align(Alignment.CenterStart).offset(x = x - 42.dp, y = 40.dp).width(120.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.background(Color(0xF2121733), RoundedCornerShape(8.dp)).border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(TABS[idx].label, 10.5.sp, FontWeight.Bold, BrandHi) }
            }
            Row(Modifier.fillMaxHeight().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                TABS.forEachIndexed { i, item ->
                    Press({ Nav.tab(item.id) }, tag = "movies-nav-${item.id}", shape = CircleShape, lift = 1.12f, ring = false, onFocus = { if (it) foc = i else if (foc == i) foc = -1 }) { _ ->
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { Icon(item.icon, null, Modifier.size(17.dp), tint = if (i == idx) (if (foc >= 0) Ink else BrandHi) else Txt2) }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(end = pad, top = 26.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(14.dp)) { Box(Modifier.padding(top = 4.dp)) { TopTools() }; AvatarButton() }
    }
}

@Composable
internal fun AvatarButton() {
    val p = Store.profile
    Press({ Nav.account = true }, tag = "account-button", shape = CircleShape, lift = 1.1f) { f ->
        Box(Modifier.size(44.dp).background(Brush.linearGradient(listOf(Color(0xFF2A3260), Tile)), CircleShape).border(1.5.dp, if (f) Brand else VioletHi, CircleShape), contentAlignment = Alignment.Center) {
            T((p?.name?.firstOrNull() ?: '?').uppercase(), 17.sp, FontWeight.ExtraBold, BrandHi)
        }
    }
}

@Composable
internal fun BoxScope.Toast() {
    val msg = Nav.message
    LaunchedEffect(msg) { if (msg != null) { delay(3800); if (Nav.message == msg) Nav.message = null } }
    AnimatedVisibility(msg != null, Modifier.align(Alignment.BottomCenter).padding(bottom = if (Device.phone) 92.dp else 46.dp, start = 20.dp, end = 20.dp), enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
        Box(Modifier.clip(CircleShape).background(Color(0xFF232A52)).padding(horizontal = 20.dp, vertical = 11.dp)) { T(msg ?: "", 13.5.sp, FontWeight.SemiBold, modifier = Modifier.widthIn(max = 620.dp), lines = 2) }
    }
}

/** The same loading screen V2 and the player show, so Play is one continuous screen until the picture starts. */
@Composable
private fun LaunchScreen(l: Launch) {
    val cyan = Color(0xFF5DC8FF); val night = Color(0xFF06080F)
    val pulse = rememberInfiniteTransition(label = "dots")
    Box(Modifier.fillMaxSize().background(night).testTag("launch-screen")) {
        if (l.backdrop.isNotEmpty()) AsyncImage(l.backdrop, null, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.radialGradient(0f to Color.Transparent, 0.8f to night, 1f to night, radius = kotlin.math.hypot(size.width, size.height) / 2f)) })
        Row(Modifier.fillMaxSize().padding(horizontal = 80.dp), verticalAlignment = Alignment.CenterVertically) {
            if (l.poster.isNotEmpty()) { AsyncImage(l.poster, null, Modifier.size(220.dp, 330.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF101723)).testTag("launch-screen-poster"), contentScale = ContentScale.Crop); Spacer(Modifier.width(48.dp)) }
            Column(Modifier.weight(1f)) {
                Mono("NOW PLAYING · ON NOW MOVIES", 12.sp, cyan, spacing = 2.6.sp)
                T(l.title, 44.sp, FontWeight.Bold, modifier = Modifier.padding(top = 14.dp).testTag("launch-screen-title"), lines = 2)
                if (l.facts.isNotEmpty()) T(l.facts, 15.sp, FontWeight.Normal, Color(0xFFA8B5C7), Modifier.padding(top = 14.dp))
                if (l.synopsis.isNotEmpty()) T(l.synopsis, 15.sp, FontWeight.Normal, Color(0xCCC7CFDB), Modifier.padding(top = 18.dp), lines = 3)
                Mono("ON NOW MOVIES is loading your program", 13.sp, cyan, Modifier.padding(top = 28.dp).testTag("launch-screen-status"), spacing = 1.6.sp, caps = false)
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { i ->
                        val a by pulse.animateFloat(0.25f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse, StartOffset(i * 260)), label = "dot$i")
                        Box(Modifier.size(8.dp).graphicsLayer { alpha = a }.background(cyan, CircleShape))
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(cyan))
    }
}

@Composable
fun Dialog(kicker: String, title: String, body: String, content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xD9030510)), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Surface).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(22.dp)).padding(if (Device.phone) 22.dp else 32.dp)) {
            Kicker(kicker); Spacer(Modifier.height(8.dp)); T(title, 26.sp, FontWeight.ExtraBold, lines = 2)
            if (body.isNotEmpty()) { Spacer(Modifier.height(8.dp)); T(body, 14.sp, FontWeight.Normal, Txt2, lines = 3) }
            Spacer(Modifier.height(24.dp)); Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(if (Device.phone) 8.dp else 12.dp), content = content)
        }
    }
}

@Composable
internal fun ExitAsk() {
    val act = LocalContext.current as? ComponentActivity
    BackHandler { Nav.exitAsk = false }
    val fr = rememberEntryFocus()
    Dialog("Leaving", "Are you sure you want to exit this app?", "") {
        PillButton("Stay", primary = true, tag = "exit-stay", requester = fr) { Nav.exitAsk = false }
        PillButton("Exit", tag = "exit-confirm") { act?.finish() }
    }
}

@Composable
internal fun AccountPanel() {
    BackHandler { Nav.account = false }
    val fr = rememberEntryFocus()
    Dialog("Account", "Signed in as ${Account.user}", "Watching as ${Store.profile?.name ?: ""}. Profiles, Continue Watching and My List are the same as ON NOW TV V2.") {
        PillButton("Profiles", Lucide.User, primary = true, tag = "switch-profile", requester = fr) { Nav.account = false; Store.profile = null }
        if (!Device.phone) PillButton("Settings", Lucide.Settings, tag = "account-settings") { Nav.account = false; Nav.tab("settings") }
        if (Device.phone) PillButton("Speed test", Lucide.Gauge, tag = "account-speedtest") { Nav.account = false; SpeedTest.open = true }
        PillButton("Sign out", Lucide.LogOut, tag = "sign-out-button") { Nav.account = false; Account.signOut() }
        PillButton("Close", tag = "account-close") { Nav.account = false }
    }
}

fun gap(): Dp = 18.dp
