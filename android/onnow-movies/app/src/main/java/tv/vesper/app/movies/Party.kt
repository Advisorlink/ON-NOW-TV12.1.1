package tv.vesper.app.movies

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import tv.vesper.app.VlcPlayerActivity
import java.util.concurrent.TimeUnit

class PartyMember(val id: String, val name: String, val avatar: String, val host: Boolean)

/** Watch Together: the same rooms, codes and messages ON NOW TV V2 uses, so a V2 box and this app can share a party. */
object Party {
    var code by mutableStateOf("")
    var role by mutableStateOf("")
    var memberId by mutableStateOf("")
    var live by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var note by mutableStateOf("")
    val members = mutableStateListOf<PartyMember>()
    /** What the host has chosen, as every member sees it: title, poster and year. */
    var movie by mutableStateOf<JSONObject?>(null)
    /** The host's own choice, with what is needed to find its file. */
    var chosen by mutableStateOf<Title?>(null)
    var chosenMeta: Meta? = null
    var chosenEp by mutableStateOf<Episode?>(null)
    private var ws: WebSocket? = null
    private var opened = ""
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val scope = kotlinx.coroutines.MainScope()
    private val client by lazy { Net.http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(20, TimeUnit.SECONDS).build() }
    private fun wsUrl() = BASE.replaceFirst("http", "ws") + "/api/watch-party/ws/$code"

    private fun connect(ctx: Context) {
        val mine = client.newWebSocket(Request.Builder().url(wsUrl()).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val p = Store.profile
                webSocket.send(JSONObject().put("type", "hello").put("role", role).put("name", p?.name ?: Account.user).put("avatar", p?.avatarId.orEmpty()).apply { if (memberId.isNotEmpty()) put("member_id", memberId) }.toString())
                main.post { if (ws === webSocket) live = true }
            }
            override fun onMessage(webSocket: WebSocket, text: String) { main.post { if (ws === webSocket) onMessage(ctx, text) } }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { main.post { if (ws === webSocket) { ws = null; live = false; note = "Lost the connection to the party. Join again with code $code" } } }
            override fun onClosed(webSocket: WebSocket, c: Int, reason: String) { main.post { if (ws === webSocket) { ws = null; live = false } } }
        })
        ws = mine
    }

    private fun onMessage(ctx: Context, raw: String) {
        val m = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (m.optString("type")) {
            "joined" -> memberId = m.optString("member_id")
            "error" -> { note = "That party has ended"; leave() }
            "state" -> {
                members.clear()
                m.optJSONArray("members")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { members += PartyMember(it.optString("id"), it.optString("name", "Guest"), it.optString("avatar"), it.optBoolean("is_host")) } }
                movie = m.optJSONObject("movie")
                if (role == "host" && members.none { it.host } && members.isNotEmpty()) note = "Another TV is hosting this party now"
                m.optString("stream_error").takeIf { it.isNotEmpty() && it != "null" && role == "guest" }?.let { note = "The host couldn't find a working copy. Waiting for another pick" }
                val s = m.optJSONObject("stream"); val url = s?.optString("url").orEmpty()
                // A guest follows the host into the player as soon as the host has a file.
                if (role == "guest" && s != null && url.isNotEmpty() && m.optString("status") != "lobby" && opened != url) {
                    if (url.startsWith("onnow-own://")) ownCopy(ctx, s, url) else open(ctx, s)
                }
            }
        }
    }

    suspend fun host(ctx: Context) {
        busy = true; note = ""
        val c = runCatching { Net.post("/api/watch-party/create", JSONObject()).second.optString("code") }.getOrDefault("")
        busy = false
        if (c.isEmpty()) { note = "Couldn't start a party right now. Check the internet and try again"; return }
        reset(); code = c; role = "host"; connect(ctx)
    }

    suspend fun join(ctx: Context, typed: String, asRole: String = "guest") {
        val c = typed.trim().uppercase()
        if (c.length != 6) { note = "A party code has 6 letters and numbers"; return }
        busy = true; note = ""
        val st = runCatching { Net.get("/api/watch-party/state/$c") }.getOrNull()
        busy = false
        if (st == null) { note = "Couldn't reach the party. Check the internet and try again"; return }
        if (st.has("error")) { note = "No party with the code $c. Check it with the host"; return }
        reset()
        code = c; role = asRole; connect(ctx)
    }

    private fun reset() { ws?.close(1000, null); ws = null; live = false; members.clear(); movie = null; chosen = null; chosenMeta = null; chosenEp = null; memberId = ""; opened = "" }
    fun leave() { reset(); code = ""; role = "" }
    private fun send(o: JSONObject) { runCatching { ws?.send(o.toString()) } }

    /** The host's choice, shown to everyone in the room. */
    fun pick(t: Title, m: Meta?, ep: Episode?) {
        chosen = t; chosenMeta = m; chosenEp = ep; note = ""
        send(JSONObject().put("type", "pick").put("payload", JSONObject().put("title", if (ep != null) "${t.name} · S%02dE%02d".format(ep.season, ep.number) else t.name).put("poster", t.poster).put("year", t.year).put("media_type", if (t.type == "series") "tv" else "movie").put("tmdb_id", t.tmdb)))
    }

    /** Host only: find the file, tell everyone which one, then open the player. Every member plays that same file. */
    suspend fun start(ctx: Context) {
        val t = chosen ?: return
        busy = true; note = ""
        val m = chosenMeta ?: runCatching { val imdb = Catalog.imdbFor(t); if (imdb.isEmpty()) null else Catalog.meta(t.type, imdb) }.getOrNull()
        val ep = chosenEp
        val sid = ep?.id ?: m?.t?.id.orEmpty()
        // The copy every screen in the room can carry, phones included: a box left to choose takes the heaviest one, which a phone can't keep up with.
        val light = if (m == null) null else runCatching { Net.get("/api/ios/party-pick/$sid", auth = true, timeoutS = 90) }.getOrNull()?.takeIf { it.optBoolean("ok") && it.optString("url").startsWith("http") }
        val list = if (m == null || light != null) emptyList() else runCatching { Sources.find(m.t.type, sid).first }.getOrDefault(emptyList())
        val pick = if (light != null) Stream(light.optString("url"), "", "", "", true, true, "", 0) else shareable(list)
        busy = false
        if (m == null || pick == null) { send(JSONObject().put("type", "stream_error").put("reason", "no_streams")); note = "No working copy of ${t.name} was found. Pick something else"; return }
        val s = JSONObject().put("url", pick.url).put("title", if (ep != null) "${m.t.name} · S%02dE%02d ${ep.name}".format(ep.season, ep.number) else m.t.name).put("type", m.t.type).put("imdb_id", m.t.id)
            .put("poster", m.t.poster).put("backdrop", ep?.thumb?.ifEmpty { null } ?: m.t.backdrop).put("synopsis", ep?.overview?.ifEmpty { null } ?: m.t.synopsis).put("year", m.t.year).put("rating", m.t.rating).put("runtime", m.runtime)
            .put("cw_id", sid).put("position_ms", 0)
        if (ep != null) s.put("season", ep.season).put("episode", ep.number).put("episode_title", ep.name)
        // Named by its number so every guest opens this very file.
        val key = if (light != null) "onnow-own://$sid?pick=${light.optInt("pick")}" else pick.url
        send(JSONObject().put("type", "stream").put("payload", JSONObject(s.toString()).put("url", key)))
        open(ctx, s, key)
    }

    private val lineLink = Regex("/(movie|series)/[^/]+/[^/]+/\\d+\\.")
    /** The best stream a whole party can use. ON NOW Direct runs on one customer's line, which only one screen can use, so it is the last resort. */
    private fun shareable(list: List<Stream>): Stream? {
        val ok = list.filter { !it.url.startsWith("magnet:", true) }
        return ok.firstOrNull { !it.label.contains("Direct", true) && !it.source.contains("Direct", true) && !lineLink.containsMatchIn(it.url) } ?: ok.firstOrNull()
    }

    /** A phone is hosting: it names the film, and this box finds its own copy of it to play in step. */
    private fun ownCopy(ctx: Context, s: JSONObject, key: String) {
        opened = key; note = "Finding ${s.optString("title")} for the party"
        scope.launch {
            val sid = s.optString("cw_id").ifEmpty { s.optString("imdb_id") }
            // The very file the host's phone chose, so both screens show the same cut of the film.
            val n = Regex("[?&]pick=(\\d+)").find(key)?.groupValues?.get(1)
            val same = if (n == null) "" else runCatching { Net.get("/api/ios/source/$sid?pick=$n", auth = true).optString("url") }.getOrDefault("")
            if (same.startsWith("http")) { if (code.isNotEmpty() && opened == key) { note = ""; open(ctx, JSONObject(s.toString()).put("url", same), key) }; return@launch }
            val pick = runCatching { Sources.find(if (s.optString("type") == "series" || sid.contains(":")) "series" else "movie", sid).first }.getOrDefault(emptyList()).let { shareable(it) }
            if (code.isEmpty() || opened != key) return@launch
            if (pick == null) { note = "No working copy of ${s.optString("title")} was found on this box" ; return@launch }
            note = ""; open(ctx, JSONObject(s.toString()).put("url", pick.url), key)
        }
    }

    /** Hands this member over to the player, which keeps everyone in step from there. */
    private fun open(ctx: Context, s: JSONObject, key: String = s.optString("url")) {
        opened = key
        val c = code; val r = role; val id = memberId; val url = wsUrl(); val name = Store.profile?.name ?: Account.user
        // The lobby's line is dropped first: the room allows one line per member, and the player opens its own.
        ws?.close(1000, null); ws = null; live = false
        main.postDelayed({
            runCatching {
                ctx.startActivity(Intent(ctx, VlcPlayerActivity::class.java).apply {
                    if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(VlcPlayerActivity.EXTRA_URL, s.optString("url")); putExtra(VlcPlayerActivity.EXTRA_TITLE, s.optString("title")); putExtra(VlcPlayerActivity.EXTRA_SUB_URL, "")
                    putExtra(VlcPlayerActivity.EXTRA_POSTER, s.optString("poster")); putExtra(VlcPlayerActivity.EXTRA_BACKDROP, s.optString("backdrop")); putExtra(VlcPlayerActivity.EXTRA_SYNOPSIS, s.optString("synopsis"))
                    putExtra(VlcPlayerActivity.EXTRA_YEAR, s.optString("year")); putExtra(VlcPlayerActivity.EXTRA_RATING, s.optString("rating")); putExtra(VlcPlayerActivity.EXTRA_RUNTIME, s.optString("runtime"))
                    putExtra(VlcPlayerActivity.EXTRA_TYPE, s.optString("type", "movie")); putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, s.optLong("position_ms")); putExtra(VlcPlayerActivity.EXTRA_CW_ID, s.optString("cw_id"))
                    putExtra(VlcPlayerActivity.EXTRA_PARTY_CODE, c); putExtra(VlcPlayerActivity.EXTRA_PARTY_ROLE, r); putExtra(VlcPlayerActivity.EXTRA_PARTY_MEMBER_ID, id)
                    putExtra(VlcPlayerActivity.EXTRA_PARTY_WS_URL, url); putExtra(VlcPlayerActivity.EXTRA_PARTY_DISPLAY_NAME, name)
                })
            }.onFailure { note = "Couldn't start the player. Join again with code $c" }
        }, 600)
    }
}

@Composable
fun WatchTogetherScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf("home") }
    var typed by remember { mutableStateOf("") }
    val inRoom = Party.live
    LaunchedEffect(inRoom) { if (inRoom && step == "join") step = "home" }
    BackHandler(step != "home" || inRoom) { if (step == "pick") step = "home" else if (inRoom) Party.leave() else step = "home" }
    Column(Modifier.fillMaxSize().padding(horizontal = pad).padding(top = 24.dp).testTag("watch-together-screen")) {
        Kicker("Watch Together")
        when {
            step == "pick" && inRoom -> PartyPicker { step = "home" }
            inRoom -> Lobby({ step = "pick" }) { scope.launch { Party.start(ctx) } }
            step == "join" -> {
                T("Join a party", 32.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                T("Type the 6-character code shown on the host's TV.", 15.sp, FontWeight.Normal, Txt2)
                val fr = rememberEntryFocus()
                val go = { scope.launch { Party.join(ctx, typed) } }
                Row(Modifier.padding(top = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.width(300.dp)) { Field(typed, { typed = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "Party code", "party-code-input", fr, onDone = { go() }) }
                    if (Party.busy) Spinner(size = 30.dp) else PillButton("Join", Lucide.LogIn, primary = true, tag = "party-join-submit") { go() }
                    PillButton("Back", tag = "party-join-back") { step = "home" }
                }
                Note()
            }
            else -> {
                T("Watch the same thing, at the same time", 32.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                T("One TV hosts and picks what to watch. Everyone else joins with the code, and play, pause and skip stay in step on every screen. Works with ON NOW TV V2 as well.", 15.sp, FontWeight.Normal, Txt2, Modifier.widthIn(max = 760.dp), lines = 3)
                val fr = rememberEntryFocus()
                Row(Modifier.padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (Party.busy) Spinner(size = 30.dp) else PillButton("Host a party", Lucide.Users, primary = true, tag = "party-host", requester = fr) { scope.launch { Party.host(ctx) } }
                    PillButton("Join with a code", Lucide.LogIn, tag = "party-join") { Party.note = ""; step = "join" }
                    if (Party.code.isNotEmpty() && !Party.busy) PillButton("Rejoin ${Party.code}", Lucide.RotateCcw, tag = "party-rejoin") { scope.launch { Party.join(ctx, Party.code, Party.role.ifEmpty { "guest" }) } }
                }
                Note()
            }
        }
    }
}

@Composable
private fun Note() { if (Party.note.isNotEmpty()) T(Party.note, 14.sp, FontWeight.SemiBold, Color(0xFFFFC98F), Modifier.padding(top = 18.dp).testTag("party-note"), lines = 2) }

@Composable
private fun Lobby(choose: () -> Unit, start: () -> Unit) {
    val host = Party.role == "host"
    val fr = rememberEntryFocus()
    Row(Modifier.fillMaxSize().padding(top = 6.dp)) {
        Column(Modifier.weight(1f)) {
            T(if (host) "Your party is open" else "You're in the party", 30.sp, FontWeight.ExtraBold)
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Mono("Party code", 11.sp, Txt2, spacing = 2.sp); Spacer(Modifier.width(16.dp))
                Box(Modifier.background(Color(0xFF151B3A), RoundedCornerShape(14.dp)).border(1.5.dp, Brand, RoundedCornerShape(14.dp)).padding(horizontal = 22.dp, vertical = 8.dp)) { T(Party.code, 40.sp, FontWeight.ExtraBold, BrandHi, Modifier.testTag("party-code"), spacing = 8.sp) }
            }
            T(if (host) "Others join from Watch Together with this code." else "Waiting for the host to press Start. The film opens here by itself.", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 12.dp), lines = 2)
            val m = Party.movie
            Row(Modifier.padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                if (m != null && m.optString("poster").isNotEmpty()) { Img(m.optString("poster"), Modifier.size(80.dp, 120.dp)); Spacer(Modifier.width(18.dp)) }
                Column {
                    Mono(if (m == null) "Nothing chosen yet" else "Tonight's pick", 10.sp, Brand, spacing = 2.sp)
                    if (m != null) T(m.optString("title"), 22.sp, FontWeight.Bold, modifier = Modifier.padding(top = 4.dp).widthIn(max = 520.dp).testTag("party-pick-title"), lines = 2)
                    if (m != null && m.optString("year").isNotEmpty()) T(m.optString("year"), 13.sp, FontWeight.Normal, Txt2)
                }
            }
            Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (host) {
                    PillButton(if (Party.chosen == null) "Choose what to watch" else "Choose something else", Lucide.Search, primary = Party.chosen == null, tag = "party-choose", requester = fr, onClick = choose)
                    if (Party.busy) { Spinner(size = 30.dp); T("Finding the best copy…", 13.sp, FontWeight.SemiBold, Txt2) }
                    else if (Party.chosen != null) PillButton("Start for everyone", Lucide.Play, primary = true, tag = "party-start", onClick = start)
                }
                PillButton("Leave party", Lucide.LogOut, tag = "party-leave", requester = if (host) null else fr) { Party.leave() }
            }
            Note()
        }
        Column(Modifier.width(300.dp).padding(start = 24.dp).testTag("party-members")) {
            Mono("In the room · ${Party.members.size}", 10.sp, Txt2, spacing = 2.sp)
            Party.members.take(8).forEach { p ->
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.avatar, p.name, 44.dp); Spacer(Modifier.width(12.dp))
                    Column { T(p.name + if (p.id == Party.memberId) " (you)" else "", 15.sp, FontWeight.Bold); if (p.host) Mono("Host", 8.sp, Brand) }
                }
            }
        }
    }
}

/** The host's search: a film plays as it is; a show asks for the season and episode first. */
@Composable
private fun PartyPicker(done: () -> Unit) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Title>?>(null) }
    var show by remember { mutableStateOf<Meta?>(null) }
    var season by remember { mutableIntStateOf(1) }
    var wait by remember { mutableStateOf(false) }
    val trending = rememberLoad("trending") { Catalog.trending() }
    val fr = rememberEntryFocus()
    LaunchedEffect(q) { if (q.trim().length < 2) found = null else { delay(450); found = runCatching { Catalog.search(q.trim()) }.getOrDefault(emptyList()) } }
    val choose: (Title) -> Unit = { t ->
        if (t.type != "series") { Party.pick(t, null, null); done() }
        else if (!wait) { wait = true; scope.launch {
            val m = runCatching { val imdb = Catalog.imdbFor(t); if (imdb.isEmpty()) null else Catalog.meta("series", imdb) }.getOrNull(); wait = false
            if (m == null || m.episodes.isEmpty()) Nav.message = "Couldn't open ${t.name} right now" else { show = m; season = m.episodes.minOf { it.season }.coerceAtLeast(1) }
        } }
    }
    val s = show
    if (s != null) {
        BackHandler { show = null }
        T(s.t.name, 28.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        val seasons = remember(s) { s.episodes.map { it.season }.filter { it > 0 }.distinct().sorted() }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(seasons) { i, n -> Chip("Season $n", n == season, "party-season-$n", if (i == 0) fr else null) { season = n } } }
        Mono("Choose an episode", 10.sp, Txt2, Modifier.padding(top = 18.dp, bottom = 10.dp), spacing = 2.sp)
        val eps = s.episodes.filter { it.season == season }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(end = pad)) {
            itemsIndexed(eps) { _, e -> WideCard("${e.number}. ${e.name}", "S%02dE%02d".format(e.season, e.number), e.thumb.ifEmpty { s.t.backdrop }, 0f, "party-episode-${e.number}", width = 230.dp) { Party.pick(s.t, s, e); done() } }
        }
        return
    }
    T("Choose what to watch", 28.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.width(420.dp)) { Field(q, { q = it }, "Search films and shows", "party-search", fr) }
        if (wait) Spinner(size = 28.dp)
        PillButton("Back", tag = "party-pick-back", onClick = done)
    }
    val list = found ?: trending.value.orEmpty()
    Mono(if (found == null) "Trending now" else if (list.isEmpty()) "Nothing found" else "Results", 10.sp, Txt2, Modifier.padding(top = 18.dp, bottom = 10.dp), spacing = 2.sp)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp, end = pad)) {
        itemsIndexed(list.take(20)) { i, t -> PosterCard(t, "party-result-$i", width = 132.dp) { choose(t) } }
    }
}
