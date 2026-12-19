package tv.onnowtv.tunes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.composables.icons.lucide.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Join the Mix: the room adds songs to the host's music. Added songs are slipped in right after the one playing and are never shown;
 * skipping, seeing or removing them, changing the music and ending the mix all need the host's PIN.
 */
object JoinMix {
    private const val HOST = "https://onnowhub.com"
    var on by mutableStateOf(false)
    var code by mutableStateOf("")
    /** Hidden songs lined up straight after the one playing. */
    var pending by mutableIntStateOf(0)
    /** "", setup, hub, add or panel: which Join the Mix screen is open. */
    var screen by mutableStateOf("")
    /** Not null while the PIN is being asked for; runs once the right PIN goes in. */
    var ask by mutableStateOf<(() -> Unit)?>(null)
    /** A PIN that is set and waiting for My DJ to start. */
    var armed by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    private var key = ""
    private var pin = ""
    private var pass = false
    private var job: Job? = null
    val url: String get() = "$HOST/mix.html?c=$code"
    val site: String get() = HOST.removePrefix("https://") + "/mix.html"

    /** True when the mix is on and this needs the host: the PIN is asked for and `retry` runs once it is right. */
    fun blocked(retry: () -> Unit): Boolean { if (!on || pass) return false; ask = retry; return true }
    fun unlock(p: String): Boolean {
        if (p != pin) return false
        val a = ask; ask = null; pass = true
        try { a?.invoke() } finally { pass = false }
        return true
    }
    private fun asHost(f: () -> Unit) { pass = true; try { f() } finally { pass = false } }

    private var armedOld: JSONObject? = null
    /** `old` = a party from before the app was shut down: its code is kept if the server still has it. */
    fun begin(p: String, fill: Boolean, old: JSONObject? = null) {
        if (busy) return
        busy = true
        MainScope().launch {
            var first = emptyList<Track>()
            val o = old?.let { runCatching { first = Track.list(Net.post("$HOST/api/mix/pull", JSONObject().put("code", it.optString("code")).put("key", it.optString("key"))).optJSONArray("songs")); it }.getOrNull() }
                ?: runCatching { Net.post("$HOST/api/mix/start") }.getOrNull()
            busy = false
            if (o == null || o.optString("code").isEmpty()) { Playback.message = "Couldn't start the mix. Check the internet and try again."; return@launch }
            if (!fill) Playback.stop()
            if (Playback.shuffle) Playback.toggleShuffle()
            while (Playback.repeat != 0) Playback.cycleRepeat()
            pin = p; code = o.optString("code"); key = o.optString("key"); pending = 0; armed = null; armedOld = null; on = true; screen = "hub"
            Store.mixSave(JSONObject().put("code", code).put("key", key).put("pin", pin).put("fill", fill).toString())
            if (old != null && old.optString("code") != code) Playback.message = "Your old code had run out. The new code is $code"
            first.forEach { add(it) }
            job = launch {
                while (on) {
                    runCatching {
                        val body = JSONObject().put("code", code).put("key", key)
                        Playback.current?.let { body.put("now", it.json()) }
                        Track.list(Net.post("$HOST/api/mix/pull", body).optJSONArray("songs")).forEach { add(it) }
                    }
                    delay(4000)
                }
            }
        }
    }

    /** Once My DJ has started with a PIN waiting, the mix goes live. */
    fun armedGo() { armed?.let { begin(it, true, armedOld) } }
    private fun saved(): JSONObject? = Store.mixSaved().takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }?.takeIf { it.optString("pin").length == 4 }
    /** On opening the app: was a party running when it was last shut down? */
    fun check() { if (!on && saved() != null) screen = "resume" }
    fun resume() {
        val s = saved() ?: run { screen = ""; return }
        if (s.optBoolean("fill")) { armed = s.optString("pin"); armedOld = s; screen = ""; Nav.dj = true } else begin(s.optString("pin"), false, s)
    }
    fun reset() {
        val s = saved(); Store.mixSave(null); screen = ""
        if (s != null) MainScope().launch { runCatching { Net.post("$HOST/api/mix/end", JSONObject().put("code", s.optString("code")).put("key", s.optString("key"))) } }
    }

    fun add(t: Track) {
        if (!on) return
        val state = Playback.player.playbackState
        if (Playback.current == null || state == Player.STATE_ENDED) { Playback.play(listOf(t), force = true); return }
        Playback.slip(Playback.index + 1 + pending, t); pending++
    }
    /** Called on every song change. */
    fun advanced() { if (on && pending > 0) pending-- }
    fun upcoming(): List<Track> = Playback.queue.drop(Playback.index + 1).take(pending)
    fun remove(i: Int) { if (i in 0 until pending) { Playback.drop(Playback.index + 1 + i); pending-- } }
    fun skip() { if (Playback.player.hasNextMediaItem()) asHost { Playback.next() } else Playback.message = "Nothing is lined up after this song" }
    fun host() { ask = { screen = "panel" } }
    fun end() {
        if (!on) return
        on = false; job?.cancel(); job = null; pending = 0; screen = ""; ask = null; Store.mixSave(null)
        val c = code; val k = key; code = ""; key = ""; pin = ""
        MainScope().launch { runCatching { Net.post("$HOST/api/mix/end", JSONObject().put("code", c).put("key", k)) } }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun MixShell(tag: String, onBack: () -> Unit, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val tv = LocalTv.current
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color(0xFF05060F)).background(Brush.verticalGradient(listOf(DjPink.copy(alpha = 0.20f), Color.Transparent, DjBlue.copy(alpha = 0.18f))))
        .pointerInput(Unit) { detectTapGestures { } }.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup().testTag(tag), contentAlignment = Alignment.TopCenter) {
        if (tv) Column(Modifier.fillMaxSize().padding(horizontal = 70.dp, vertical = 40.dp)) { content(true) }
        else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) { Box(Modifier.offset(x = (-8).dp)) { IconBtn(Lucide.ChevronDown, "mix-close-button", 42.dp) { onBack() } } }
            content(false)
        }
    }
}

@Composable
private fun MixTitle(tv: Boolean, title: String, sub: String) {
    Mono("Join the Mix", 10.sp, DjBlue, spacing = 3.sp)
    androidx.compose.material3.Text(title, fontFamily = Pjs, fontWeight = FontWeight.ExtraBold, fontSize = if (tv) 46.sp else 34.sp, letterSpacing = (-1.5).sp, lineHeight = if (tv) 50.sp else 38.sp, style = TextStyle(brush = DjBrush), modifier = Modifier.padding(top = 6.dp))
    if (sub.isNotEmpty()) T(sub, if (tv) 15.sp else 13.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp), lines = 4)
}

/** Four digits on a keypad that works with a remote or a finger. `show` = the digits are shown (setting it) rather than dotted (proving it). */
@Composable
private fun PinEntry(show: Boolean, error: String, onFull: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(4) { i ->
            Box(Modifier.size(46.dp, 54.dp).background(Color(0xFF0A0E1C), RoundedCornerShape(12.dp)).border(1.5.dp, if (i == v.length) DjBlue else Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                if (i < v.length) T(if (show) v[i].toString() else "\u2022", 24.sp, FontWeight.ExtraBold)
            }
        }
    }
    if (error.isNotEmpty()) T(error, 13.sp, FontWeight.SemiBold, Color(0xFFFF9B9B), Modifier.padding(top = 10.dp).testTag("mix-pin-error"))
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", "<0").forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.length == 2) Spacer(Modifier.width(0.dp))
                row.forEach { c ->
                    val del = c == '<'
                    Press({ if (del) v = v.dropLast(1) else if (v.length < 4) { v += c; if (v.length == 4) { val p = v; v = ""; onFull(p) } } }, Modifier.size(64.dp, 48.dp), if (del) "mix-pin-delete" else "mix-pin-$c", shape = RoundedCornerShape(12.dp), lift = 1.08f, requester = if (c == '1') fr else null) { f ->
                        Box(Modifier.fillMaxSize().background(if (f) BrandHi else Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
                            if (del) Icon(Lucide.Delete, "Delete", Modifier.size(20.dp), tint = if (f) Ink else Txt) else T(c.toString(), 20.sp, FontWeight.Bold, if (f) Ink else Txt)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MixRow(title: String, sub: String, icon: ImageVector, tag: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Press(onClick, Modifier.fillMaxWidth().padding(vertical = 5.dp), tag, shape = shape, lift = 1.02f, requester = requester) { f ->
        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).background(if (f) Color(0xFF12305A) else Color.White.copy(alpha = 0.06f)).then(if (f) Modifier else Modifier.border(1.dp, Color.White.copy(alpha = 0.10f), shape)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(DjBrush, CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(17.dp), tint = Color.White) }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) { T(title, 15.5.sp, FontWeight.Bold); if (sub.isNotEmpty()) T(sub, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp), lines = 2) }
        }
    }
}

/** The Join the Mix entry on the My DJ screen. */
@Composable
fun MixEntry() {
    if (JoinMix.on) MixRow("Join the Mix is on", "Code ${JoinMix.code}  ·  open it to add songs or show the code", Lucide.Users, "join-the-mix-button") { Nav.dj = false; JoinMix.screen = "hub" }
    else if (JoinMix.armed != null) T("Join the Mix is ready. Now pick what My DJ plays between the songs people add.", 13.sp, FontWeight.SemiBold, DjBlue, Modifier.padding(bottom = 8.dp).testTag("mix-armed-note"), lines = 3)
    else MixRow("Join the Mix", "Everyone adds songs from their phone. What's next stays a surprise", Lucide.Users, "join-the-mix-button") { JoinMix.screen = "setup" }
}

@Composable
private fun MixSetup() {
    var pin by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    MixShell("mix-setup-screen", { JoinMix.screen = "" }) { tv ->
        if (pin.isEmpty()) {
            MixTitle(tv, "Set a host PIN", "Only someone with this PIN can skip a song, see or remove what's been added, change the music or end the mix. Remember it.")
            PinEntry(true, "") { pin = it }
        } else {
            LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
            MixTitle(tv, "When nobody has added a song", "Your PIN is $pin. Choose what plays in between.")
            Spacer(Modifier.height(14.dp))
            Column(Modifier.widthIn(max = 520.dp)) {
                MixRow("My DJ keeps the music going", "Added songs jump in next, then My DJ carries on", Lucide.Headphones, "mix-fill-dj", fr) {
                    if (Dj.active && Playback.current != null) JoinMix.begin(pin, true) else { JoinMix.armed = pin; JoinMix.screen = ""; Nav.dj = true }
                }
                MixRow("Only the songs people add", "The music waits until someone adds a song", Lucide.ListMusic, "mix-fill-none") { JoinMix.begin(pin, false) }
                if (JoinMix.busy) T("Starting the mix…", 13.sp, FontWeight.SemiBold, Txt2, Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
private fun MixHub() {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
    val close = { JoinMix.screen = ""; if (Playback.current != null) Nav.nowOpen = true }
    MixShell("mix-hub-screen", close) { tv ->
        val words: @Composable () -> Unit = {
            MixTitle(tv, "The mix is on", "Scan the code with any phone camera to add songs. No app needed. Or go to ${JoinMix.site} and type the code.")
            Mono("Code", 9.5.sp, Txt2, Modifier.padding(top = 16.dp), spacing = 2.4.sp)
            T(JoinMix.code, if (tv) 60.sp else 46.sp, FontWeight.ExtraBold, modifier = Modifier.testTag("mix-code"), spacing = 6.sp)
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Add Song", Lucide.Plus, tag = "mix-add-button", requester = fr, violet = true) { JoinMix.screen = "add" }
                PillButton("Host", Lucide.Lock, tag = "mix-host-button") { JoinMix.host() }
                if (tv || Playback.current != null) PillButton(if (Playback.current != null) "Music" else "Close", Lucide.Music, tag = "mix-back-button") { close() }
            }
            T("What's coming up stays hidden. Only the host's PIN can skip or remove a song.", 12.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 14.dp), lines = 3)
        }
        if (tv) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { words() }
            Spacer(Modifier.width(50.dp))
            QrCode(JoinMix.url, Modifier.size(280.dp))
        } else {
            words()
            Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) { QrCode(JoinMix.url, Modifier.size(210.dp)) }
        }
    }
}

@Composable
private fun MixAdd() {
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<Track>>(emptyList()) }
    var state by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { hits = emptyList(); state = ""; return@LaunchedEffect }
        delay(450); state = "Searching…"
        hits = runCatching { Deezer.searchTracks(q.trim(), 20) }.getOrDefault(emptyList())
        state = if (hits.isEmpty()) "Nothing found. Try the artist's name too." else ""
    }
    val close = { JoinMix.screen = if (Playback.current != null) "" else "hub" }
    MixShell("mix-add-screen", close) { tv ->
        val field: @Composable () -> Unit = {
            Row(Modifier.fillMaxWidth().height(48.dp).background(Color(0xFF0A0E1C), RoundedCornerShape(12.dp)).border(1.5.dp, DjBlue.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Search, null, Modifier.size(17.dp), tint = Txt2); Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (tv) T(if (q.isEmpty()) "Song or artist" else "$q|", 16.sp, FontWeight.Bold, if (q.isEmpty()) Txt3 else Txt, Modifier.testTag("mix-search-input"))
                    else {
                        if (q.isEmpty()) T("Song or artist", 16.sp, FontWeight.Medium, Txt3)
                        BasicTextField(q, { q = it.take(60) }, Modifier.fillMaxWidth().focusRequester(fr).testTag("mix-search-input"), singleLine = true,
                            textStyle = TextStyle(color = Txt, fontFamily = Pjs, fontWeight = FontWeight.Bold, fontSize = 16.sp), cursorBrush = SolidColor(DjBlue), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
                    }
                }
            }
        }
        val list: @Composable (Modifier) -> Unit = { m ->
            LazyColumn(m.testTag("mix-results")) {
                if (state.isNotEmpty()) item { T(state, 13.sp, FontWeight.SemiBold, Txt2, Modifier.padding(vertical = 8.dp)) }
                itemsIndexed(hits, key = { i, x -> "$i${x.id}" }) { i, x ->
                    val shape = RoundedCornerShape(12.dp)
                    Press({ JoinMix.add(x); Playback.message = "\"${x.title}\" is in the mix"; close() }, Modifier.fillMaxWidth().padding(vertical = 4.dp), "mix-result-$i", shape = shape, lift = 1.01f) { f ->
                        Row(Modifier.fillMaxWidth().height(58.dp).background(Color.White.copy(alpha = if (f) 0.18f else 0.06f)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(x.cover, Modifier.size(42.dp), RoundedCornerShape(8.dp), 140); Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) { T(x.title, 14.5.sp, FontWeight.Bold); T(x.artist, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
                            Icon(Lucide.Plus, null, Modifier.size(16.dp), tint = if (f) Color.White else Txt3)
                        }
                    }
                }
            }
        }
        if (tv) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(420.dp)) {
                MixTitle(true, "Add Song", "It goes into the mix as a surprise.")
                Spacer(Modifier.height(14.dp)); field(); Spacer(Modifier.height(12.dp))
                val key: @Composable (String, Modifier, FocusRequester?, () -> Unit) -> Unit = { label, m, r, act ->
                    Press(act, m.height(36.dp), "mix-key-$label", shape = RoundedCornerShape(8.dp), lift = 1.08f, requester = r) { f ->
                        Box(Modifier.fillMaxSize().background(if (f) BrandHi else Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) { T(label, 13.sp, FontWeight.Bold, if (f) Ink else Txt) }
                    }
                }
                "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".chunked(9).forEachIndexed { ri, row ->
                    Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEachIndexed { ci, c -> key(c.toString(), Modifier.width(38.dp), if (ri == 0 && ci == 0) fr else null) { if (q.length < 60) q += c.lowercase() } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    key("Space", Modifier.width(126.dp), null) { if (q.isNotEmpty() && !q.endsWith(" ")) q += " " }
                    key("Delete", Modifier.width(126.dp), null) { q = q.dropLast(1) }
                    key("Clear", Modifier.width(126.dp), null) { q = "" }
                }
            }
            Spacer(Modifier.width(40.dp))
            list(Modifier.weight(1f).fillMaxHeight())
        } else {
            MixTitle(false, "Add Song", "It goes into the mix as a surprise.")
            Spacer(Modifier.height(14.dp)); field(); Spacer(Modifier.height(8.dp))
            list(Modifier.weight(1f))
        }
    }
}

@Composable
private fun MixPanel() {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
    val close = { JoinMix.screen = if (Playback.current != null) "" else "hub" }
    MixShell("mix-host-screen", close) { tv ->
        MixTitle(tv, "Host controls", "Only you can see this. Tap a song to take it out of the mix.")
        Row(Modifier.padding(top = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Skip song", Lucide.SkipForward, tag = "mix-skip-button", requester = fr, violet = true) { JoinMix.skip() }
            PillButton("End the mix", Lucide.X, tag = "mix-end-button") { JoinMix.end(); Playback.message = "Join the Mix has ended" }
            PillButton("Done", Lucide.Check, tag = "mix-host-done") { close() }
        }
        val up = JoinMix.upcoming()
        Mono(if (up.isEmpty()) "No added songs waiting" else "${up.size} added, in order", 9.5.sp, Txt2, Modifier.padding(bottom = 6.dp), spacing = 2.4.sp)
        LazyColumn(Modifier.weight(1f).widthIn(max = 620.dp).testTag("mix-hidden-list")) {
            itemsIndexed(up, key = { i, x -> "$i${x.id}" }) { i, x ->
                val shape = RoundedCornerShape(12.dp)
                Press({ JoinMix.remove(i) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), "mix-hidden-$i", shape = shape, lift = 1.01f) { f ->
                    Row(Modifier.fillMaxWidth().height(58.dp).background(Color.White.copy(alpha = if (f) 0.18f else 0.06f)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(x.cover, Modifier.size(42.dp), RoundedCornerShape(8.dp), 140); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) { T(x.title, 14.5.sp, FontWeight.Bold); T(x.artist, 11.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp)) }
                        Icon(Lucide.Trash2, "Remove", Modifier.size(16.dp), tint = if (f) Color.White else Txt3)
                    }
                }
            }
        }
    }
}

@Composable
private fun MixPin() {
    var error by remember { mutableStateOf("") }
    MixShell("mix-pin-screen", { JoinMix.ask = null }) { tv ->
        MixTitle(tv, "Host PIN", "Join the Mix is on. Only the host can skip, change the music or see what's been added.")
        PinEntry(false, error) { if (!JoinMix.unlock(it)) error = "That's not the PIN" }
        if (tv) Box(Modifier.padding(top = 14.dp)) { PillButton("Cancel", Lucide.X, tag = "mix-pin-cancel") { JoinMix.ask = null } }
    }
}

@Composable
private fun MixResume() {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
    MixShell("mix-resume-screen", { JoinMix.screen = "" }) { tv ->
        MixTitle(tv, "Resume your party?", "Would you like to resume your Join the Mix party or reset? Resuming keeps the same code and PIN.")
        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Resume", Lucide.Play, tag = "mix-resume-button", requester = fr, violet = true) { JoinMix.resume() }
            PillButton("Reset", Lucide.X, tag = "mix-reset-button") { JoinMix.reset() }
        }
        if (JoinMix.busy) T("Getting your party back…", 13.sp, FontWeight.SemiBold, Txt2, Modifier.padding(top = 12.dp))
    }
}

/** Every Join the Mix screen; sits above the rest of the app. */
@Composable
fun MixLayer() {
    LaunchedEffect(Unit) { JoinMix.check() }
    when (JoinMix.screen) { "resume" -> MixResume(); "setup" -> MixSetup(); "hub" -> MixHub(); "add" -> MixAdd(); "panel" -> MixPanel() }
    if (JoinMix.ask != null) MixPin()
}

/** What the TV shows in place of Up Next while a mix is on. */
@Composable
fun MixSide(modifier: Modifier = Modifier) {
    Column(modifier.testTag("mix-side"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        QrCode(JoinMix.url, Modifier.size(170.dp))
        T(JoinMix.code, 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 14.dp), spacing = 5.sp)
        T("Scan to add a song from your phone. What's next is a surprise.", 12.5.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp), lines = 3, align = TextAlign.Center)
    }
}
