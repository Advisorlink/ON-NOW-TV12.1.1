package tv.onnowtv.tunes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

// ───────────────────────── Radio ─────────────────────────

@Composable
private fun Chips(items: List<Pair<String, String>>, sel: String, tagPrefix: String, onPick: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(items) { _, (id, label) ->
            val on = id == sel
            Press({ onPick(id) }, tag = "$tagPrefix-$id", shape = CircleShape, lift = 1.05f) { f ->
                Box(Modifier.height(38.dp).background(if (on) Brand else if (f) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f)).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) { T(label, 13.sp, FontWeight.Bold, if (on) Bg else Txt) }
            }
        }
    }
}

@Composable
fun RadioScreen() {
    val tv = LocalTv.current
    var sel by remember { mutableStateOf("AU") }
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(500); shown = q.trim() } }
    val l = rememberLoad(sel, shown) { if (shown.isNotEmpty()) Radio.search(shown) else if (sel.length == 2 && sel == sel.uppercase()) Radio.country(sel) else Radio.tag(sel) }
    val fr = rememberEntryFocus()
    val w = if (tv) 150.dp else ((LocalConfiguration.current.screenWidthDp - 12) / 3).dp.coerceAtMost(170.dp)
    LazyVerticalGrid(GridCells.Adaptive(w), Modifier.fillMaxSize().testTag("radio-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item(span = { GridItemSpan(maxLineSpan) }) { PageTitle("Radio", "Live stations from Australia and around the world") }
        item(span = { GridItemSpan(maxLineSpan) }) { Field(q, { q = it }, "Find a station", "radio-search-input", Modifier.padding(horizontal = pad, vertical = 12.dp).fillMaxWidth(if (tv) 0.5f else 1f), fr) }
        if (shown.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Chips(listOf("AU" to "Australia", "NZ" to "New Zealand", "GB" to "UK", "US" to "USA") + Catalogue.radioTags, sel, "radio-chip") { sel = it } }
        val v = l.value
        if (v == null) item(span = { GridItemSpan(maxLineSpan) }) { Loaded(l) {} }
        else if (v.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { T("No stations found", 14.sp, FontWeight.Medium, Txt3, Modifier.padding(pad)) }
        else items(v.size) { i ->
            val s = v[i]
            Box(Modifier.padding(start = if (tv) 44.dp else 12.dp, top = 10.dp, bottom = 12.dp)) {
                CoverCard(s.title, s.artist, s.cover, "station-$i", width = w - (if (tv) 26.dp else 12.dp), playing = Playback.current?.id == s.id, onLong = { Nav.menuFor = s }) { Playback.play(v, i) }
            }
        }
    }
}

// ───────────────────────── Podcasts ─────────────────────────

@Composable
fun PodcastsScreen() {
    val tv = LocalTv.current
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(500); shown = q.trim() } }
    val l = rememberLoad(shown) { if (shown.isNotEmpty()) Podcasts.search(shown) else Podcasts.top() }
    val fr = rememberEntryFocus()
    val w = if (tv) 150.dp else ((LocalConfiguration.current.screenWidthDp - 12) / 2).dp.coerceAtMost(190.dp)
    LazyVerticalGrid(GridCells.Adaptive(w), Modifier.fillMaxSize().testTag("podcasts-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item(span = { GridItemSpan(maxLineSpan) }) { PageTitle("Podcasts", if (shown.isEmpty()) "Most popular in Australia right now" else "Results for \"$shown\"") }
        item(span = { GridItemSpan(maxLineSpan) }) { Field(q, { q = it }, "Find a podcast", "podcast-search-input", Modifier.padding(horizontal = pad, vertical = 12.dp).fillMaxWidth(if (tv) 0.5f else 1f), fr) }
        val v = l.value
        if (v == null) item(span = { GridItemSpan(maxLineSpan) }) { Loaded(l) {} }
        else items(v.size) { i ->
            val p = v[i]
            Box(Modifier.padding(start = if (tv) 44.dp else 12.dp, top = 10.dp, bottom = 12.dp)) { CoverCard(p.title, p.author, p.cover, "podcast-$i", width = w - (if (tv) 26.dp else 12.dp)) { Nav.go(Route.PodcastR(p)) } }
        }
    }
}

@Composable
fun PodcastScreen(p: Podcast) {
    val tv = LocalTv.current
    val l = rememberLoad(p.id) { Podcasts.episodes(p) }
    val fr = rememberEntryFocus(l.value != null)
    LazyColumn(Modifier.fillMaxSize().testTag("podcast-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF2A1B3A).copy(alpha = 0.6f), Bg))).padding(start = pad, end = pad, top = if (tv) 40.dp else 24.dp, bottom = 18.dp), verticalAlignment = Alignment.Bottom) {
                Cover(p.cover, Modifier.size(if (tv) 190.dp else 124.dp), RoundedCornerShape(16.dp), 500)
                Spacer(Modifier.width(if (tv) 28.dp else 16.dp))
                Column {
                    T("PODCAST", 10.5.sp, FontWeight.Bold, Txt2, spacing = 2.sp)
                    T(p.title, if (tv) 36.sp else 22.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), lines = 2, spacing = (-0.8).sp)
                    T(p.author, 13.sp, FontWeight.Medium, Txt2, Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(16.dp))
                    l.value?.let { eps -> if (eps.isNotEmpty()) PillButton("Play latest", Lucide.Play, true, "podcast-play-latest-button", requester = fr) { Playback.play(eps, 0) } }
                }
            }
        }
        val v = l.value
        if (v == null) item { Loaded(l) {} }
        else if (v.isEmpty()) item { T("No episodes found for this show", 14.sp, FontWeight.Medium, Txt3, Modifier.padding(pad)) }
        else itemsIndexed(v, key = { i, e -> "$i${e.id}" }) { i, e ->
            val now = Playback.current?.id == e.id
            Press({ Playback.play(v, i) }, Modifier.fillMaxWidth().padding(horizontal = pad - 8.dp), "episode-row-$i", shape = RoundedCornerShape(10.dp), lift = 1.015f) { f ->
                Row(Modifier.fillMaxWidth().background(if (f) Color.White.copy(alpha = 0.09f) else Color.Transparent).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(if (now) Brand else Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) { if (now) EqBars(Playback.playing, color = Bg) else Icon(Lucide.Play, null, Modifier.size(15.dp), tint = Txt) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T(e.title, 14.5.sp, FontWeight.SemiBold, if (now) Brand else Txt, lines = 2)
                        T(listOf(e.album, if (e.duration > 0) "${(e.duration + 59) / 60} min" else "").filter { it.isNotEmpty() }.joinToString(" · "), 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}

// ───────────────────────── Karaoke ─────────────────────────

@Composable
fun KaraokeScreen() {
    val tv = LocalTv.current
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf("") }
    LaunchedEffect(q) { if (q.trim().length < 2) shown = "" else { delay(450); shown = q.trim() } }
    val res = rememberLoad(shown) { if (shown.isEmpty()) emptyList() else Deezer.searchTracks(shown, 20) }
    val fr = rememberEntryFocus()
    LazyColumn(Modifier.fillMaxSize().testTag("karaoke-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item {
            Box(Modifier.padding(horizontal = pad).padding(top = if (tv) 34.dp else 20.dp).fillMaxWidth().height(if (tv) 200.dp else 186.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color(0xFFFF385C), Color(0xFF7C3AED), Color(0xFF1D4ED8))))) {
                Icon(Lucide.MicVocal, null, Modifier.align(Alignment.CenterEnd).padding(end = 30.dp).size(if (tv) 130.dp else 96.dp), tint = Color.White.copy(alpha = 0.18f))
                Column(Modifier.align(Alignment.CenterStart).padding(horizontal = if (tv) 34.dp else 20.dp)) {
                    T("KARAOKE", 11.sp, FontWeight.Bold, Color.White.copy(alpha = 0.85f), spacing = 2.4.sp)
                    T("Grab the mic", if (tv) 40.sp else 30.sp, FontWeight.ExtraBold, spacing = (-1).sp)
                    T("Words on screen, music without the lead vocal.", 13.5.sp, FontWeight.Medium, Color.White.copy(alpha = 0.9f), Modifier.padding(top = 4.dp), lines = 2)
                    Spacer(Modifier.height(14.dp))
                    Press({ Nav.go(Route.Party) }, tag = "karaoke-party-button", shape = CircleShape, lift = 1.05f, requester = fr) { f ->
                        Row(Modifier.height(44.dp).background(if (f) Brand else Color.White).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.PartyPopper, null, Modifier.size(17.dp), tint = Bg); Spacer(Modifier.width(8.dp)); T("Start a party", 14.sp, FontWeight.Bold, Bg) }
                    }
                }
            }
        }
        item { Field(q, { q = it }, "Find a song to sing", "karaoke-search-input", Modifier.padding(horizontal = pad, vertical = 16.dp).fillMaxWidth(if (tv) 0.6f else 1f), icon = Lucide.MicVocal) }
        if (shown.isNotEmpty()) {
            val v = res.value
            if (v == null) item { Loaded(res) {} }
            else itemsIndexed(v, key = { i, t -> "$i${t.id}" }) { i, t -> TrackRow(t, i + 1, "karaoke-result-$i", onMore = { Nav.menuFor = t }) { Playback.play(listOf(t.copy(kind = "karaoke"))); Nav.stageOpen = true } }
        } else item { Shelf("Crowd favourites", "Pick a list, then pick your song") { itemsIndexed(Catalogue.karaokePicks) { i, m -> MixCard(m, "karaoke-pick-$i", karaoke = true) } } }
    }
}

/** A karaoke party: friends scan the code and queue songs from their phones; the TV plays them in turn. */
object Party {
    class Entry(val title: String, val artist: String, val cover: String, val by: String)
    var code by mutableStateOf<String?>(null)
    var joinUrl by mutableStateOf("")
    var members by mutableStateOf(listOf<String>())
    var queue by mutableStateOf(listOf<Entry>())
    var singer by mutableStateOf<String?>(null)
    var error by mutableStateOf(false)
    private val scope = MainScope()
    private var job: Job? = null
    private var lastEnded = 0
    private const val API = BuildConfig.API_BASE + "/api/karaoke/party"

    private fun entry(o: JSONObject) = Entry(o.optString("title"), o.optString("artist"), o.optString("cover"), o.optString("member_name"))
    private fun apply(p: JSONObject) {
        members = p.optJSONArray("members").objs().filter { !it.optBoolean("is_host") }.map { it.optString("name") }
        queue = p.optJSONArray("queue").objs().map { entry(it) }
    }

    fun start() {
        if (code != null || job?.isActive == true) return
        error = false
        job = scope.launch {
            runCatching {
                val p = Net.post(API, JSONObject().put("host_name", "TV")).getJSONObject("party")
                joinUrl = p.optString("join_url"); code = p.optString("code"); apply(p)
            }.onFailure { error = true; return@launch }
            lastEnded = Playback.ended
            while (code != null) {
                delay(2500)
                runCatching { apply(Net.json("$API/$code", 0).getJSONObject("party")) }
                if (Playback.ended != lastEnded) { lastEnded = Playback.ended; if (Nav.stageOpen) advance() }
            }
        }
    }

    fun advance() {
        val c = code ?: return
        scope.launch {
            runCatching {
                val p = Net.post("$API/$c/advance").getJSONObject("party")
                apply(p)
                val cur = p.optJSONObject("current")
                if (cur == null) { singer = null; Playback.stop(); Nav.stageOpen = false; Playback.message = "The queue is empty — add a song from your phone" }
                else { singer = cur.optString("member_name"); lastEnded = Playback.ended; Playback.play(listOf(Track("k" + cur.optString("id"), cur.optString("title"), cur.optString("artist"), cover = cur.optString("cover"), kind = "karaoke"))); lastEnded = Playback.ended; Nav.stageOpen = true }
            }.onFailure { Playback.message = "Couldn't reach the party — check the internet connection" }
        }
    }

    fun end() { code = null; job?.cancel(); job = null; members = emptyList(); queue = emptyList(); singer = null }
}

@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val m = remember(text) { runCatching { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1)) }.getOrNull() }
    Canvas(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).padding(10.dp).testTag("party-qr-code")) {
        if (m == null) return@Canvas
        val cell = size.width / m.width
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
    }
}

@Composable
fun PartyScreen() {
    val tv = LocalTv.current
    LaunchedEffect(Unit) { Party.start() }
    val fr = rememberEntryFocus(Party.code != null)
    val left: @Composable (Modifier) -> Unit = { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally) {
            if (Party.code == null) { if (Party.error) { T("Couldn't start a party right now", 15.sp, FontWeight.SemiBold, Txt2); Spacer(Modifier.height(12.dp)); PillButton("Try again", Lucide.RefreshCw, tag = "party-retry-button") { Party.start() } } else Spinner(Modifier.padding(60.dp)) }
            else {
                QrCode(Party.joinUrl, Modifier.size(if (tv) 250.dp else 210.dp))
                Spacer(Modifier.height(14.dp))
                T("Scan with your phone camera", 14.sp, FontWeight.SemiBold, Txt2)
                T(Party.code ?: "", 26.sp, FontWeight.ExtraBold, Brand, Modifier.padding(top = 4.dp).testTag("party-code"), spacing = 1.sp)
            }
        }
    }
    val right: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(if (Party.queue.isEmpty()) "Waiting for songs" else "Start singing", Lucide.MicVocal, primary = Party.queue.isNotEmpty(), tag = "party-start-button", requester = fr) { if (Party.queue.isEmpty()) Playback.message = "Add a song from a phone first" else Party.advance() }
            PillButton("End party", Lucide.X, tag = "party-end-button") { Party.end(); Nav.back() }
        }
        Spacer(Modifier.height(22.dp))
        T("IN THE ROOM", 10.5.sp, FontWeight.Bold, Txt3, spacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        if (Party.members.isEmpty()) T("Nobody has joined yet", 14.sp, FontWeight.Medium, Txt2)
        else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { itemsIndexed(Party.members) { _, n -> Box(Modifier.clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 8.dp)) { T(n, 13.sp, FontWeight.Bold) } } }
        Spacer(Modifier.height(22.dp))
        T("UP NEXT", 10.5.sp, FontWeight.Bold, Txt3, spacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        if (Party.queue.isEmpty()) T("Songs your friends pick will line up here", 14.sp, FontWeight.Medium, Txt2)
        Party.queue.take(8).forEachIndexed { i, e ->
            Row(Modifier.padding(vertical = 6.dp).testTag("party-queue-$i"), verticalAlignment = Alignment.CenterVertically) {
                T("${i + 1}", 13.sp, FontWeight.Bold, Txt3, Modifier.width(24.dp)); Cover(e.cover, Modifier.size(42.dp), RoundedCornerShape(6.dp), 120); Spacer(Modifier.width(12.dp))
                Column { T(e.title, 14.sp, FontWeight.SemiBold); T("${e.artist} · ${e.by}", 12.sp, FontWeight.Normal, Txt2) }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("party-screen"), contentPadding = PaddingValues(bottom = bottomGap)) {
        item { PageTitle("Karaoke party", "Everyone scans the code, picks songs on their phone, and takes a turn.") }
        item {
            if (tv) Row(Modifier.padding(horizontal = pad, vertical = 26.dp)) { left(Modifier.width(320.dp)); Spacer(Modifier.width(50.dp)); Column(Modifier.weight(1f)) { right() } }
            else Column(Modifier.padding(horizontal = pad, vertical = 20.dp)) { left(Modifier.fillMaxWidth()); Spacer(Modifier.height(24.dp)); right() }
        }
    }
}
