package tv.vesper.app.movies

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import tv.vesper.app.PlayerEngine

/** Player choices kept on this box, in the same place the player reads them. */
object PlayerPrefs {
    private fun p(ctx: Context) = ctx.getSharedPreferences(PlayerEngine.PREFS_NAME, Context.MODE_PRIVATE)
    fun autoNext(ctx: Context) = p(ctx).getBoolean("auto_next", true)
    fun setAutoNext(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean("auto_next", on).apply()
    fun aspect(ctx: Context) = p(ctx).getString("default_aspect", "fit") ?: "fit"
    fun setAspect(ctx: Context, t: String) = p(ctx).edit().putString("default_aspect", t).apply()
}

private class Section(val id: String, val label: String, val icon: ImageVector)
private val SECTIONS = listOf(Section("playback", "Playback", Lucide.Play), Section("profiles", "Profiles and PIN", Lucide.User), Section("backup", "Backup and restore", Lucide.CloudUpload), Section("rows", "Home rows", Lucide.ListOrdered))
private val ASPECTS = listOf("fit" to "Fit", "fill" to "Fill", "zoom" to "Zoom", "stretch" to "Stretch")
private val ASPECT_HELP = mapOf("fit" to "Shows the whole picture. Nothing is cut off.", "fill" to "Fills the screen and trims the edges to remove black bars.", "zoom" to "Zooms in on the middle of the picture.", "stretch" to "Stretches the picture to fill a widescreen TV.")
private val ENGINES = listOf(PlayerEngine.EXO_FFMPEG to "Standard", PlayerEngine.MPV to "MPV", PlayerEngine.VLC to "VLC", PlayerEngine.EXO to "Basic")
private val ENGINE_HELP = mapOf(PlayerEngine.EXO_FFMPEG to "Recommended. Plays the widest range of sound formats.", PlayerEngine.MPV to "Try this if a film stutters or has no picture.", PlayerEngine.VLC to "Try this if a film won't start on the other players.", PlayerEngine.EXO to "The lightest player, for boxes that struggle.")

@Composable
fun SettingsScreen() {
    var section by rememberSaveable { mutableStateOf("playback") }
    val fr = rememberEntryFocus()
    Row(Modifier.fillMaxSize().padding(horizontal = pad).padding(top = 24.dp).testTag("settings-screen")) {
        Column(Modifier.width(270.dp)) {
            Kicker("This box  /  ${Store.profile?.name ?: ""}")
            T("Settings", 32.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp), spacing = (-1).sp)
            SECTIONS.forEachIndexed { i, s ->
                Press({ section = s.id }, Modifier.fillMaxWidth().padding(bottom = 8.dp), "settings-tab-${s.id}", shape = RoundedCornerShape(14.dp), lift = 1.03f, requester = if (i == 0) fr else null) { f ->
                    val on = s.id == section
                    Row(Modifier.fillMaxWidth().height(50.dp).background(if (on) BrandHi else Color.White.copy(alpha = if (f) 0.16f else 0.06f)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(s.icon, null, Modifier.size(17.dp), tint = if (on) Ink else Txt2); Spacer(Modifier.width(12.dp)); T(s.label, 14.sp, FontWeight.Bold, if (on) Ink else Txt)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 34.dp, top = 6.dp)) {
            when (section) { "profiles" -> ProfilesPane(); "backup" -> BackupPane(); "rows" -> RowsPane(); else -> PlaybackPane() }
        }
    }
}

@Composable
private fun Block(title: String, body: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.padding(bottom = 26.dp)) {
        T(title, 19.sp, FontWeight.Bold)
        T(body, 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp, bottom = 12.dp).widthIn(max = 640.dp), lines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
private fun PlaybackPane() {
    val ctx = LocalContext.current
    var auto by remember { mutableStateOf(PlayerPrefs.autoNext(ctx)) }
    var aspect by remember { mutableStateOf(PlayerPrefs.aspect(ctx)) }
    var engine by remember { mutableStateOf(PlayerEngine.read(ctx)) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("settings-playback")) {
        Block("Auto-play the next episode", if (auto) "When an episode ends, the next one starts by itself after a short countdown." else "When an episode ends, nothing else starts until you choose it.") {
            Chip("On", auto, "settings-autonext-on") { auto = true; PlayerPrefs.setAutoNext(ctx, true) }
            Chip("Off", !auto, "settings-autonext-off") { auto = false; PlayerPrefs.setAutoNext(ctx, false) }
        }
        Block("Picture mode", ASPECT_HELP[aspect].orEmpty() + " Used each time something starts playing.") {
            ASPECTS.forEach { (id, label) -> Chip(label, aspect == id, "settings-aspect-$id") { aspect = id; PlayerPrefs.setAspect(ctx, id) } }
        }
        Block("Player", ENGINE_HELP[engine].orEmpty()) {
            ENGINES.filter { it.first != PlayerEngine.MPV || android.os.Build.VERSION.SDK_INT >= 26 }.forEach { (e, label) -> Chip(label, engine == e, "settings-engine-${e.token}") { engine = e; PlayerEngine.write(ctx, e) } }
        }
    }
}

@Composable
private fun ProfilesPane() {
    val p = Store.profile ?: return
    var step by remember { mutableStateOf("menu") }
    val real = p.id != "global" && !p.kids
    BackHandler(step != "menu") { step = "menu" }
    Column(Modifier.fillMaxSize().testTag("settings-profiles")) {
        when (step) {
            "pin" -> PinPad("Choose a 4-digit PIN for ${p.name}") { Store.updateProfile(p.id, pin = it); Nav.message = "PIN saved"; step = "menu" }
            "signout" -> {
                val fr = rememberEntryFocus()
                T("Sign out of this box?", 24.sp, FontWeight.ExtraBold)
                T("Profiles, Continue Watching and My List stay with the account. Sign in again to get them back.", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp, bottom = 20.dp).widthIn(max = 560.dp), lines = 3)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Stay signed in", primary = true, tag = "settings-signout-cancel", requester = fr) { step = "menu" }
                    PillButton("Sign out", Lucide.LogOut, tag = "settings-signout-confirm") { Nav.tab("home"); Account.signOut() }
                }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.avatarId, p.name, 84.dp, p.kids); Spacer(Modifier.width(18.dp))
                    Column {
                        T(p.name, 24.sp, FontWeight.ExtraBold)
                        Mono(if (p.pin.length == 4) "PIN on" else "No PIN", 9.sp, Txt2, Modifier.padding(top = 4.dp).testTag("settings-pin-state"), spacing = 1.6.sp)
                        T("Signed in as ${Account.user}", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp))
                    }
                }
                Column(Modifier.padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Switch profile", Lucide.Users, primary = true, tag = "settings-switch-profile") { Nav.tab("home"); Store.profile = null }
                    if (real) PillButton("Edit this profile", Lucide.Pencil, tag = "settings-edit-profile") { Nav.editing = p.id }
                    if (real) PillButton(if (p.pin.length == 4) "Change PIN" else "Set a PIN", Lucide.Lock, tag = "settings-pin") { step = "pin" }
                    if (real && p.pin.length == 4) PillButton("Remove PIN", Lucide.LockOpen, tag = "settings-pin-remove") { Store.updateProfile(p.id, pin = ""); Nav.message = "PIN removed" }
                    PillButton("Sign out", Lucide.LogOut, tag = "settings-signout") { step = "signout" }
                }
                if (!real) T("Add a profile from Switch profile to set a name, picture and PIN.", 13.sp, FontWeight.Normal, Txt3, Modifier.padding(top = 16.dp))
            }
        }
    }
}

private fun detail(o: JSONObject, fallback: String): String = o.optString("detail").takeIf { it.isNotEmpty() && !it.startsWith("[") } ?: fallback

/** The same backup codes ON NOW TV V2 makes and reads: a 6-character code and a 4-digit PIN. */
@Composable
private fun BackupPane() {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf("menu") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<JSONObject?>(null) }
    BackHandler(step != "menu" && !busy) { step = "menu"; err = "" }
    Column(Modifier.fillMaxSize().testTag("settings-backup")) {
        when {
            busy -> Row(verticalAlignment = Alignment.CenterVertically) { Spinner(size = 30.dp); Spacer(Modifier.width(14.dp)); T("One moment…", 15.sp, FontWeight.SemiBold, Txt2) }
            step == "save-pin" -> PinPad("Choose a 4-digit PIN for this backup", err) { pin ->
                busy = true; err = ""
                scope.launch {
                    val (c, o) = runCatching { Net.post("/api/backup/save", JSONObject().put("payload", Store.backupPayload()).put("pin", pin)) }.getOrDefault(0 to JSONObject())
                    busy = false
                    if (c == 200 && o.optString("code").isNotEmpty()) { code = o.optString("code"); step = "saved" } else err = detail(o, "Couldn't save the backup. Check the internet and try again")
                }
            }
            step == "saved" -> {
                val fr = rememberEntryFocus()
                T("Backup saved", 24.sp, FontWeight.ExtraBold)
                T("Write this code down with your PIN. Type both on any ON NOW box to bring these profiles back.", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp).widthIn(max = 560.dp), lines = 3)
                Box(Modifier.padding(vertical = 20.dp).background(Color(0xFF151B3A), RoundedCornerShape(14.dp)).border(1.5.dp, Brand, RoundedCornerShape(14.dp)).padding(horizontal = 24.dp, vertical = 10.dp)) { T(code, 44.sp, FontWeight.ExtraBold, BrandHi, Modifier.testTag("backup-code"), spacing = 8.sp) }
                PillButton("Done", Lucide.Check, primary = true, tag = "backup-done", requester = fr) { step = "menu" }
            }
            step == "code" -> {
                val fr = rememberEntryFocus()
                val next = { if (code.length == 6) { err = ""; step = "restore-pin" } else err = "A backup code has 6 letters and numbers" }
                T("Type the backup code", 24.sp, FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 16.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(280.dp)) { Field(code, { code = it.uppercase().filter { c -> c.isLetterOrDigit() }.take(6) }, "Backup code", "backup-code-input", fr, onDone = { next() }) }
                    PillButton("Next", Lucide.ArrowRight, primary = true, tag = "backup-code-next") { next() }
                    PillButton("Back", tag = "backup-code-back") { step = "menu"; err = "" }
                }
                if (err.isNotEmpty()) T(err, 13.sp, FontWeight.SemiBold, Color(0xFFFF8FA3), Modifier.padding(top = 12.dp).testTag("backup-error"))
            }
            step == "restore-pin" -> PinPad("Enter the PIN for backup $code", err) { pin ->
                busy = true; err = ""
                scope.launch {
                    val (c, o) = runCatching { Net.post("/api/backup/restore", JSONObject().put("code", code).put("pin", pin)) }.getOrDefault(0 to JSONObject())
                    busy = false
                    val p = o.optJSONObject("payload")
                    if (c == 200 && p != null) { found = p; step = "confirm" } else err = detail(o, "Couldn't load that backup. Check the internet and try again")
                }
            }
            step == "confirm" -> {
                val fr = rememberEntryFocus()
                val n = found?.let { Store.profilesIn(it) } ?: 0
                T("Restore this backup?", 24.sp, FontWeight.ExtraBold)
                T("It holds $n profile${if (n == 1) "" else "s"}. They replace the profiles on this account, on every box that uses it.", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 8.dp, bottom = 20.dp).widthIn(max = 560.dp).testTag("backup-summary"), lines = 3)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton("Keep what I have", primary = true, tag = "backup-restore-cancel", requester = fr) { found = null; step = "menu" }
                    PillButton("Restore", Lucide.CloudDownload, tag = "backup-restore-confirm") { found?.let { Nav.tab("home"); Store.restore(it); Nav.message = "Backup restored. Choose a profile" } }
                }
            }
            else -> {
                Block("Back up profiles", "Saves every profile on this account with its My List, Continue Watching and choices, and gives you a code.") {
                    PillButton("Back up now", Lucide.CloudUpload, primary = true, tag = "backup-save") { err = ""; step = "save-pin" }
                }
                Block("Restore from a backup", "Brings profiles back from a code made here or on ON NOW TV V2.") {
                    PillButton("Restore from a code", Lucide.CloudDownload, tag = "backup-restore") { err = ""; code = ""; step = "code" }
                }
            }
        }
    }
}

@Composable
private fun RowButton(icon: ImageVector, tag: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = RoundedCornerShape(10.dp), lift = 1.1f, requester = requester) { f ->
        Box(Modifier.size(44.dp, 36.dp).background(if (f) BrandHi else Color.White.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(17.dp), tint = if (f) Ink else Txt) }
    }
}

@Composable
private fun RowsPane() {
    var gen by remember { mutableIntStateOf(0) }
    key(gen) { RowsList { gen++ } }
}

@Composable
private fun RowsList(changed: () -> Unit) {
    var mine by remember { mutableStateOf("") }
    val add = {
        val row = Store.addCustomRow(mine)
        Nav.message = if (row != null) "\u201C${row.label}\u201D added to Home" else if (mine.trim().length < 2) "Type what you want the row to show" else if (Store.customRows().size >= 12) "You can make up to 12 rows of your own" else "You already have that row"
        if (row != null) changed()
    }
    val all = remember { homeRowCatalog() }
    val names = remember { all.toMap() }
    val order = remember { mutableStateListOf<String>().apply { val (o, _) = Store.homeRowPrefs(); addAll(o.filter { it in names }); addAll(all.map { it.first }.filter { it !in this }) } }
    val hidden = remember { mutableStateListOf<String>().apply { addAll(Store.homeRowPrefs().second.filter { it in names }) } }
    val save = { Store.setHomeRowPrefs(order.toList(), hidden.toSet()) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("settings-rows")) {
        T("Arrange the Home page", 19.sp, FontWeight.Bold)
        T("Move a row up or down, or hide it. Continue Watching and For You only show when they have something in them.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp, bottom = 12.dp).widthIn(max = 640.dp), lines = 2)
        PillButton("Put back the usual order", Lucide.RotateCcw, tag = "rows-reset") { order.clear(); order.addAll(all.map { it.first }); hidden.clear(); Store.resetHomeRows(); Nav.message = "Home rows put back" }
        T("Make your own row", 16.sp, FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        T("Type anything, like zombie movies, 90s comedies or Tom Hanks. Home finds the titles and keeps the row up to date.", 13.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp, bottom = 10.dp).widthIn(max = 640.dp), lines = 2)
        Row(Modifier.widthIn(max = 640.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { Field(mine, { mine = it.take(60) }, "What should this row show?", "rows-custom-input", onDone = add) }
            PillButton("Add row", Lucide.Plus, primary = true, tag = "rows-custom-add", onClick = add)
        }
        Spacer(Modifier.height(16.dp))
        order.forEachIndexed { i, id ->
            key(id) {
                val off = id in hidden
                Row(Modifier.padding(bottom = 8.dp).widthIn(max = 640.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp)).padding(start = 16.dp, end = 10.dp, top = 7.dp, bottom = 7.dp).testTag("rows-item-$id"), verticalAlignment = Alignment.CenterVertically) {
                    Mono("${i + 1}", 10.sp, Txt3, Modifier.width(26.dp))
                    T(names[id].orEmpty(), 15.sp, FontWeight.SemiBold, if (off) Txt3 else Txt, Modifier.weight(1f))
                    if (off) Mono("Hidden", 8.sp, Txt3, Modifier.padding(end = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (id.startsWith("custom:")) RowButton(Lucide.Trash2, "rows-remove-$id") { Store.removeCustomRow(id); Nav.message = "Row removed"; changed() }
                        RowButton(Lucide.ArrowUp, "rows-up-$id") { if (i > 0) { order.removeAt(i); order.add(i - 1, id); save() } }
                        RowButton(Lucide.ArrowDown, "rows-down-$id") { if (i < order.lastIndex) { order.removeAt(i); order.add(i + 1, id); save() } }
                        RowButton(if (off) Lucide.EyeOff else Lucide.Eye, "rows-hide-$id") {
                            if (off) hidden.remove(id) else if (order.count { it !in hidden } > 1) hidden.add(id) else Nav.message = "Home needs at least one row"
                            save()
                        }
                    }
                }
            }
        }
    }
}
