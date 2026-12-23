package tv.vesper.app.movies

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class CalEp(val show: Title, val season: Int, val number: Int, val name: String, val date: String, val still: String, val network: String, val colour: Color = Color(0xFF5DC8FF)) {
    /** Wide art for the Coming Up card: the show's backdrop first, as Reborn Play does. */
    val art get() = show.backdrop.ifEmpty { still }
    val key get() = "${show.id}:$season:$number"
    val code get() = "S%02dE%02d".format(season, number)
}

/** Upcoming episodes of the shows a profile follows (and the series in its My List). */
object Calendar {
    var eps by mutableStateOf<List<CalEp>?>(null)
    var failed by mutableStateOf(false)
    /** Episodes out today that this box has not yet told the viewer about. */
    var due by mutableStateOf<List<CalEp>>(emptyList())
    private var loadedFor = ""
    private var busy = false
    private const val PREFS = "movies_calendar"
    private const val IMG = "https://image.tmdb.org/t/p"
    /** One colour per show, the same eight V2's calendar uses. */
    private val PALETTE = listOf(0xFF5DC8FF, 0xFFFF6BCB, 0xFFFFD43B, 0xFF7DF9A4, 0xFFFF8E6B, 0xFFA580FF, 0xFF5DE3D9, 0xFFFFC36B).map { Color(it) }
    /** New episodes from today to seven days on, for Home's Coming Up row. */
    fun week(): List<CalEp> { val a = LocalDate.now().toString(); val b = LocalDate.now().plusDays(7).toString(); return eps.orEmpty().filter { it.date in a..b }.take(24) }
    /** "Today" / "Tomorrow" / "In 4 days", as Reborn Play words it. */
    fun whenLabel(date: String): String {
        val n = runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(date)).toInt() }.getOrDefault(-1)
        return when { n <= 0 -> "Today"; n == 1 -> "Tomorrow"; n < 7 -> "In $n days"; n < 14 -> "Next week"; else -> "In ${n / 7} weeks" }
    }

    fun parse(shows: JSONArray, known: Map<String, Title>): List<CalEp> {
        val out = ArrayList<CalEp>()
        for (i in 0 until shows.length()) {
            val s = shows.optJSONObject(i) ?: continue
            val id = s.optString("imdb_id")
            fun img(k: String, size: String) = s.optString(k).takeIf { it.startsWith("/") }?.let { "$IMG/$size$it" }.orEmpty()
            val t = known[id]?.let { k -> k.copy(backdrop = k.backdrop.ifEmpty { img("backdrop_path", "w780") }, poster = k.poster.ifEmpty { img("poster_path", "w342") }) }
                ?: Title(id, "series", s.optString("name"), img("poster_path", "w342"), img("backdrop_path", "w780"))
            val list = s.optJSONArray("episodes") ?: continue
            for (j in 0 until list.length()) {
                val e = list.optJSONObject(j) ?: continue
                out += CalEp(t, e.optInt("season"), e.optInt("episode"), e.optString("name").takeIf { it != "null" }.orEmpty(), e.optString("air_date"),
                    e.optString("still_path").takeIf { it.startsWith("/") }?.let { "$IMG/w500$it" }.orEmpty(), s.optString("network").takeIf { it != "null" }.orEmpty(), PALETTE[i % PALETTE.size])
            }
        }
        return out.filter { it.date.length == 10 }.sortedWith(compareBy({ it.date }, { it.show.name }, { it.season }, { it.number }))
    }

    fun refresh(ctx: Context, force: Boolean = false) {
        val shows = Store.calendarShows()
        val sig = shows.joinToString(",") { it.id }
        if (busy || (!force && sig == loadedFor && eps != null)) return
        if (shows.isEmpty()) { eps = emptyList(); due = emptyList(); loadedFor = sig; return }
        busy = true; failed = false
        MainScopeHolder.scope.launch {
            val r = runCatching { Net.post("/api/tmdb/upcoming-episodes", JSONObject().put("imdb_ids", JSONArray(shows.map { it.id }))) }.getOrNull()
            busy = false
            if (r == null || r.first != 200) { failed = true; if (eps == null) eps = emptyList(); return@launch }
            val list = parse(r.second.optJSONArray("shows") ?: JSONArray(), shows.associateBy { it.id })
            eps = list; loadedFor = sig
            val told = told(ctx, "told_app"); val today = LocalDate.now().toString()
            due = list.filter { it.date == today && it.key !in told }
        }
    }

    fun told(ctx: Context, set: String): Set<String> = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(set, emptySet()) ?: emptySet()
    fun markTold(ctx: Context, set: String, keys: Collection<String>) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putStringSet(set, ((p.getStringSet(set, emptySet()) ?: emptySet()) + keys).toList().takeLast(400).toSet()).apply()
    }
    fun dismissDue(ctx: Context) { markTold(ctx, "told_app", due.map { it.key }); due = emptyList() }

    /** Kept on the box so the background check knows which shows to look up while the app is closed. */
    fun remember(ctx: Context, shows: List<Title>) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("shows", JSONArray(shows.map { JSONObject().put("id", it.id).put("name", it.name) }).toString()).apply()
    }
    fun remembered(ctx: Context): Map<String, Title> = runCatching { JSONArray(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("shows", "[]")) }.getOrDefault(JSONArray())
        .let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.associate { it.optString("id") to Title(it.optString("id"), "series", it.optString("name"), "") } }

    fun dayLabel(date: String): String {
        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: return date
        val today = LocalDate.now()
        return when (d) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> d.format(DateTimeFormatter.ofPattern(if (d.year == today.year) "EEEE d MMMM" else "EEEE d MMMM yyyy")) }
    }

    fun schedule(ctx: Context) {
        val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (js.getPendingJob(EpisodeJob.ID) != null) return
        runCatching {
            js.schedule(JobInfo.Builder(EpisodeJob.ID, ComponentName(ctx, EpisodeJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(4 * 60 * 60 * 1000L).setPersisted(true).build())
        }
    }

    fun askToNotify(ctx: Context) {
        val act = ctx as? android.app.Activity ?: return
        if (android.os.Build.VERSION.SDK_INT >= 33 && act.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED)
            runCatching { act.requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 71) }
    }
}

/** Follow or unfollow a TV show; following puts its new episodes on the calendar and sends an alert the day one is out. */
fun toggleFollow(ctx: Context, t: Title) {
    MainScopeHolder.scope.launch {
        val id = runCatching { Catalog.imdbFor(t) }.getOrDefault("")
        if (id.isEmpty()) { Nav.message = "Couldn't follow ${t.name} right now"; return@launch }
        val was = Store.isFollowing(id)
        Store.toggleFollow(t.copy(id = id, type = "series"))
        Nav.message = if (was) "Stopped following ${t.name}" else "Following ${t.name}. New episodes show on your Calendar"
        if (!was) Calendar.askToNotify(ctx)
        Calendar.refresh(ctx, force = true)
    }
}

/** Checks a few times a day, with the app closed, and posts an alert for each followed show with an episode out today. */
class EpisodeJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { check(applicationContext) }
            jobFinished(params, false)
        }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = false

    companion object {
        const val ID = 7301
        private const val CHANNEL = "new_episodes"
        fun check(ctx: Context) {
            val shows = Calendar.remembered(ctx)
            if (shows.isEmpty()) return
            val c = (java.net.URL("$BASE/api/tmdb/upcoming-episodes").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 15_000; readTimeout = 60_000; setRequestProperty("Content-Type", "application/json")
            }
            val res = try {
                c.outputStream.use { it.write(JSONObject().put("imdb_ids", JSONArray(shows.keys.toList())).toString().toByteArray()) }
                JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("shows") ?: JSONArray()
            } finally { c.disconnect() }
            val today = LocalDate.now().toString(); val told = Calendar.told(ctx, "told_sys")
            val fresh = Calendar.parse(res, shows).filter { it.date == today && it.key !in told }
            if (fresh.isEmpty()) return
            notify(ctx, fresh)
            Calendar.markTold(ctx, "told_sys", fresh.map { it.key })
        }

        fun notify(ctx: Context, fresh: List<CalEp>) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "New episodes", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "An alert when a show you follow has a new episode out" })
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MoviesActivity::class.java).putExtra("open", "calendar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            fresh.groupBy { it.show.id }.values.forEach { list ->
                val e = list.first()
                val text = if (list.size == 1) "${e.code}${if (e.name.isNotEmpty()) " · ${e.name}" else ""} is out today" else "${list.size} new episodes are out today"
                val n = android.app.Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle(e.show.name).setContentText(text).setAutoCancel(true).setContentIntent(open).build()
                runCatching { nm.notify(e.show.id.hashCode(), n) }
            }
        }
    }
}

/** Shown once on opening the app when a followed show has an episode out today. */
@Composable
fun NewEpisodes() {
    val ctx = LocalContext.current
    val due = Calendar.due
    if (due.isEmpty()) return
    BackHandler { Calendar.dismissDue(ctx) }
    val fr = rememberEntryFocus()
    val names = due.groupBy { it.show.name }.map { (n, l) -> if (l.size == 1) "$n ${l[0].code}" else "$n (${l.size} episodes)" }
    Box(Modifier.fillMaxSize().testTag("new-episodes")) {
        Dialog("Out today", if (due.size == 1) "A new episode is out" else "${due.size} new episodes are out", names.take(4).joinToString("  ·  ") + if (names.size > 4) "  ·  and ${names.size - 4} more" else "") {
            PillButton("Open Calendar", Lucide.CalendarDays, primary = true, tag = "new-episodes-open", requester = fr) { Calendar.dismissDue(ctx); Nav.tab("calendar") }
            PillButton("Not now", tag = "new-episodes-close") { Calendar.dismissDue(ctx) }
        }
    }
}

/** Home's Coming Up card, laid out as in Reborn Play: date block, show and episode, and a "Today / In 3 days" pill over the show's art. */
@Composable
fun ComingUpCard(e: CalEp, h: Dp, tag: String, requester: FocusRequester?) {
    val shape = RoundedCornerShape(12.dp)
    val d = remember(e.date) { runCatching { LocalDate.parse(e.date) }.getOrNull() }
    val label = remember(e.date) { Calendar.whenLabel(e.date) }
    val today = label == "Today"
    Press({ Nav.open(e.show) }, Modifier.size(h * 2.4f, h), tag, shape = shape, lift = 1.04f, requester = requester) { _ ->
        Box(Modifier.fillMaxSize().background(Surface).border(1.dp, Color.White.copy(alpha = 0.06f), shape)) {
            if (e.art.isNotEmpty()) Img(e.art, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 780)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Bg.copy(alpha = 0.96f), 0.34f to Bg.copy(alpha = 0.78f), 0.72f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Bg.copy(alpha = 0.85f))))
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(4.dp).fillMaxHeight().background(e.colour))
                Column(Modifier.fillMaxHeight().width(h * 0.62f).padding(start = 14.dp), verticalArrangement = Arrangement.Center) {
                    Mono(d?.format(DateTimeFormatter.ofPattern("EEE")).orEmpty(), 10.sp, e.colour)
                    T(d?.dayOfMonth?.toString() ?: "–", (h.value * 0.3f).sp, FontWeight.Bold, spacing = (-1.5).sp, lh = 1f)
                    Mono(d?.format(DateTimeFormatter.ofPattern("MMM")).orEmpty(), 10.sp, Txt2)
                }
                Box(Modifier.padding(vertical = 18.dp).width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.12f)))
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.Bottom) {
                    T(e.show.name, 15.5.sp, FontWeight.SemiBold)
                    T("Season ${e.season} · Episode ${e.number}" + if (e.name.isNotBlank()) "  —  ${e.name}" else "", 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 4.dp))
                    if (e.network.isNotEmpty()) Mono(e.network, 8.5.sp, Txt3, Modifier.padding(top = 6.dp), spacing = 1.4.sp)
                }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(10.dp).height(24.dp).clip(CircleShape).background(if (today) e.colour else Bg.copy(alpha = 0.82f)).border(1.dp, e.colour.copy(alpha = 0.7f), CircleShape).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.CalendarDays, null, Modifier.size(11.dp), tint = if (today) Bg else e.colour); Spacer(Modifier.width(6.dp))
                T(label, 10.sp, FontWeight.SemiBold, if (today) Bg else Txt)
            }
        }
    }
}

/** V2's calendar: the month on the left with each show's colour on its days, the chosen day's episodes on the right, This week underneath. */
@Composable
fun CalendarScreen() {
    val ctx = LocalContext.current
    val shows = Store.calendarShows()
    LaunchedEffect(shows.joinToString(",") { it.id }) { Calendar.refresh(ctx) }
    val eps = Calendar.eps
    val phone = Device.phone
    val side = if (phone) 16.dp else pad
    val today = remember { LocalDate.now() }
    val byDate = remember(eps) { eps.orEmpty().groupBy { it.date } }
    val firstDay = remember(eps) { eps.orEmpty().firstOrNull { it.date >= today.toString() }?.date ?: today.toString() }
    var sel by remember(firstDay) { mutableStateOf(firstDay) }
    var month by remember(firstDay) { mutableStateOf(java.time.YearMonth.from(LocalDate.parse(firstDay))) }
    val week = Calendar.week().take(12)
    val entry = rememberEntryFocus(!eps.isNullOrEmpty())
    val head: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = side, end = side, top = if (phone) 6.dp else 4.dp, bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.CalendarDays, null, Modifier.size(13.dp), tint = BrandHi); Spacer(Modifier.width(8.dp)); Mono("Coming up" + if (!eps.isNullOrEmpty()) " · ${eps.size} episodes" else "", 10.sp, BrandHi, spacing = 3.sp) }
                T("Your calendar", if (phone) 26.sp else 34.sp, FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp), spacing = (-1).sp, lh = 1f)
            }
            if (!eps.isNullOrEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CalRound(Lucide.ChevronLeft, "cal-prev-month") { month = month.minusMonths(1) }
                T(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), if (phone) 16.sp else 20.sp, FontWeight.Bold, modifier = Modifier.width(if (phone) 128.dp else 190.dp).testTag("cal-month"), align = TextAlign.Center)
                CalRound(Lucide.ChevronRight, "cal-next-month") { month = month.plusMonths(1) }
            }
        }
    }
    val body: @Composable () -> Unit = {
        when {
            shows.isEmpty() -> CalEmpty("calendar-empty", "Follow a show to fill your calendar", "Open any TV show and press Follow. Its new episodes land on the calendar on the day they're out, and you get an alert that day. Shows in My List are followed too.")
            eps == null -> Box(Modifier.fillMaxWidth().padding(top = 80.dp).testTag("calendar-loading"), contentAlignment = Alignment.Center) { Spinner() }
            eps.isEmpty() -> CalEmpty("calendar-none", "No upcoming episodes", if (Calendar.failed) "Couldn't load the calendar. Check the internet and open Calendar again." else "We didn't find any scheduled episodes for the shows you follow. They're between seasons, finished their run, or the schedule isn't published yet.")
            else -> {}
        }
    }
    if (eps.isNullOrEmpty()) { Column(Modifier.fillMaxSize().testTag("calendar-screen")) { head(); body() }; return }
    if (phone) {
        LazyColumn(Modifier.fillMaxSize().testTag("calendar-screen"), contentPadding = PaddingValues(bottom = 30.dp)) {
            item { head() }
            item { CalMonth(month, byDate, sel, today, null, Modifier.padding(horizontal = side).height(330.dp), true) { sel = it } }
            item { CalDay(sel, byDate[sel].orEmpty(), Modifier.padding(start = side, end = side, top = 14.dp), false) }
            if (week.isNotEmpty()) item { CalWeek(week, side) }
        }
        return
    }
    Column(Modifier.fillMaxSize().testTag("calendar-screen")) {
        head()
        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            CalMonth(month, byDate, sel, today, entry, Modifier.weight(1.6f).fillMaxHeight(), false) { sel = it }
            CalDay(sel, byDate[sel].orEmpty(), Modifier.weight(1f).fillMaxHeight(), true)
        }
        if (week.isNotEmpty()) CalWeek(week, side)
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun CalRound(icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, onClick: () -> Unit) {
    Press(onClick, tag = tag, shape = CircleShape, lift = 1.08f) { f ->
        Box(Modifier.size(40.dp).background(if (f) BrandHi else Color.White.copy(alpha = 0.06f)).border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), tint = if (f) Ink else Txt) }
    }
}

@Composable
private fun CalEmpty(tag: String, title: String, text: String) {
    val shape = RoundedCornerShape(22.dp)
    Column(Modifier.padding(horizontal = if (Device.phone) 16.dp else pad, vertical = 24.dp).widthIn(max = 720.dp).fillMaxWidth().background(Color.White.copy(alpha = 0.02f), shape).border(1.dp, Brand.copy(alpha = 0.3f), shape).padding(horizontal = 30.dp, vertical = 30.dp).testTag(tag)) {
        Mono("Nothing on the horizon", 10.sp, BrandHi, spacing = 2.8.sp)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Lucide.Tv, null, Modifier.size(22.dp), tint = Brand); Spacer(Modifier.width(10.dp)); T(title, 24.sp, FontWeight.Bold, spacing = (-0.5).sp) }
        T(text, 14.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 10.dp), lines = 5, lh = 1.5f)
    }
}

@Composable
private fun CalMonth(month: java.time.YearMonth, byDate: Map<String, List<CalEp>>, sel: String, today: LocalDate, entry: FocusRequester?, modifier: Modifier, compact: Boolean, pick: (String) -> Unit) {
    val shape = RoundedCornerShape(if (compact) 16.dp else 22.dp)
    val lead = month.atDay(1).dayOfWeek.value - 1
    Column(modifier.background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.01f))), shape).border(1.dp, Brand.copy(alpha = 0.18f), shape).padding(if (compact) 8.dp else 14.dp).testTag("cal-month-grid")) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Mono(it, if (compact) 8.sp else 9.5.sp, Txt3, spacing = 2.4.sp) } }
        }
        for (r in 0 until 6) Row(Modifier.weight(1f).fillMaxWidth().padding(bottom = if (r < 5) (if (compact) 4.dp else 6.dp) else 0.dp), horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp)) {
            for (c in 0 until 7) {
                val n = r * 7 + c - lead + 1
                if (n < 1 || n > month.lengthOfMonth()) { Spacer(Modifier.weight(1f)); continue }
                val date = month.atDay(n); val iso = date.toString()
                val list = byDate[iso].orEmpty(); val isToday = date == today; val on = iso == sel
                val cell = RoundedCornerShape(10.dp)
                Press({ pick(iso) }, Modifier.weight(1f).fillMaxHeight(), "cal-day-$iso", shape = cell, lift = 1.03f, requester = if (on) entry else null, onFocus = { if (it && !compact) pick(iso) }) { f ->
                    Column(Modifier.fillMaxSize().background(if (on) Brush.linearGradient(listOf(Brand.copy(alpha = 0.32f), Brand.copy(alpha = 0.10f))) else Brush.linearGradient(listOf(if (list.isNotEmpty()) Brand.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.025f), if (list.isNotEmpty()) Brand.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.025f))))
                        .border(1.dp, if (on || f) Brand.copy(alpha = 0.85f) else if (isToday) Brand.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.05f), cell).padding(horizontal = if (compact) 4.dp else 7.dp, vertical = if (compact) 4.dp else 5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T("$n", if (compact) 13.sp else 16.sp, if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold, if (isToday) BrandHi else Txt, lh = 1f)
                            if (isToday && !compact) Mono("Today", 7.sp, BrandHi, Modifier.padding(start = 6.dp), spacing = 1.6.sp)
                        }
                        if (compact) Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) { list.take(4).forEach { Box(Modifier.size(6.dp).background(it.colour, CircleShape)) } }
                        else {
                            list.take(if (list.size > 2) 1 else 2).forEach { ep ->
                                Row(Modifier.padding(top = 3.dp).fillMaxWidth().height(15.dp).clip(RoundedCornerShape(4.dp)).background(ep.colour.copy(alpha = 0.2f)), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.width(3.dp).fillMaxHeight().background(ep.colour)); T(ep.show.name, 9.5.sp, FontWeight.SemiBold, Color.White, Modifier.padding(horizontal = 5.dp), lh = 1.1f)
                                }
                            }
                            if (list.size > 2) Mono("+${list.size - 1} more", 7.5.sp, Txt3, Modifier.padding(start = 4.dp, top = 3.dp), spacing = 1.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalDay(date: String, list: List<CalEp>, modifier: Modifier, scroll: Boolean) {
    val shape = RoundedCornerShape(20.dp)
    val nice = remember(date) { runCatching { LocalDate.parse(date).format(DateTimeFormatter.ofPattern("EEEE, d MMMM")) }.getOrDefault(date) }
    Column(modifier.background(Color.White.copy(alpha = 0.02f), shape).border(1.dp, Color.White.copy(alpha = 0.08f), shape).padding(horizontal = 18.dp, vertical = 16.dp).testTag("cal-detail-panel")) {
        Mono(if (list.isEmpty()) "Nothing scheduled" else "${list.size} episode${if (list.size == 1) "" else "s"}", 9.5.sp, BrandHi, spacing = 3.sp)
        T(nice, 22.sp, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp), spacing = (-0.4).sp)
        if (list.isEmpty()) T("No episodes from the shows you follow on this day. Pick a highlighted day to see what's out.", 13.5.sp, FontWeight.Normal, Txt2, lines = 4, lh = 1.5f)
        else Column((if (scroll) Modifier.weight(1f).verticalScroll(rememberScrollState()) else Modifier).padding(end = 2.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            list.forEachIndexed { i, ep ->
                val card = RoundedCornerShape(14.dp)
                Press({ Nav.open(ep.show) }, Modifier.fillMaxWidth(), "cal-episode-$i", shape = card, lift = 1.02f) { f ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(Color(0x8C0B1322)).border(1.dp, if (f) ep.colour else ep.colour.copy(alpha = 0.33f), card)) {
                        Box(Modifier.width(4.dp).fillMaxHeight().background(ep.colour))
                        Row(Modifier.padding(11.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Img(ep.still.ifEmpty { ep.show.poster }, Modifier.size(104.dp, 58.dp), RoundedCornerShape(8.dp), 300, Lucide.Tv)
                            Column(Modifier.weight(1f)) {
                                Mono((if (ep.network.isNotEmpty()) ep.network + " · " else "") + "S${ep.season} · E${ep.number}", 8.5.sp, ep.colour, spacing = 2.4.sp)
                                T(ep.show.name, 14.5.sp, FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
                                T(ep.name.ifEmpty { " " }, 12.sp, FontWeight.Normal, Txt2, Modifier.padding(top = 2.dp), lines = 2, lh = 1.4f)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalWeek(week: List<CalEp>, side: Dp) {
    Mono("This week", 9.5.sp, BrandHi, Modifier.padding(start = side, top = 14.dp, bottom = 4.dp), spacing = 3.sp)
    LazyRow(Modifier.testTag("cal-week"), contentPadding = PaddingValues(horizontal = side, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(week, key = { _, e -> e.key }) { i, ep ->
            val shape = RoundedCornerShape(12.dp)
            Press({ Nav.open(ep.show) }, Modifier.size(196.dp, 110.dp), "cal-rail-$i", shape = shape, lift = 1.05f) { _ ->
                Box(Modifier.fillMaxSize().background(Color(0xFF0B1322)).border(1.dp, Color.White.copy(alpha = 0.06f), shape)) {
                    Img(ep.still.ifEmpty { ep.show.backdrop }, Modifier.fillMaxSize(), RoundedCornerShape(0.dp), 300, Lucide.Tv)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f))))
                    Box(Modifier.padding(start = 11.dp, top = 10.dp).size(10.dp).background(ep.colour, CircleShape))
                    Column(Modifier.align(Alignment.BottomStart).padding(start = 11.dp, end = 11.dp, bottom = 9.dp)) {
                        Mono(runCatching { LocalDate.parse(ep.date).format(DateTimeFormatter.ofPattern("d MMM")) }.getOrDefault(ep.date) + " · S${ep.season} · E${ep.number}", 8.5.sp, ep.colour, spacing = 2.sp)
                        T(ep.show.name, 14.sp, FontWeight.Bold, Color.White, Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }
}
