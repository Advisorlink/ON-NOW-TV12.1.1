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
import androidx.compose.foundation.layout.*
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

class CalEp(val show: Title, val season: Int, val number: Int, val name: String, val date: String, val still: String, val network: String) {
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
                    e.optString("still_path").takeIf { it.startsWith("/") }?.let { "$IMG/w500$it" }.orEmpty(), s.optString("network").takeIf { it != "null" }.orEmpty())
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

@Composable
fun CalendarScreen() {
    val ctx = LocalContext.current
    val shows = Store.calendarShows()
    LaunchedEffect(shows.joinToString(",") { it.id }) { Calendar.refresh(ctx) }
    val eps = Calendar.eps
    val first = rememberEntryFocus(shows.isNotEmpty())
    val days = remember(eps) { eps.orEmpty().groupBy { it.date }.toList() }
    val cardW = if (Device.phone) 236.dp else 290.dp
    val posterW = if (Device.phone) 104.dp else 132.dp
    LazyColumn(Modifier.fillMaxSize().testTag("calendar-screen"), contentPadding = PaddingValues(bottom = 30.dp)) {
        item { PageHead("New episodes  /  ${Store.profile?.name ?: ""}", "Calendar") }
        if (shows.isEmpty()) item {
            T("You're not following any TV shows yet.", 18.sp, FontWeight.Bold, modifier = Modifier.padding(start = pad, end = pad, top = 14.dp).testTag("calendar-empty"))
            T("Open a TV show and press Follow. Its new episodes appear here with the day they're out, and you get an alert on that day. Shows in My List are followed too.", 14.sp, FontWeight.Normal, Txt2, Modifier.padding(start = pad, end = pad, top = 8.dp).widthIn(max = 640.dp), lines = 4)
        } else {
            item {
                RowHead("Following", "${shows.size} " + (if (shows.size == 1) "show" else "shows") + " · " + if (Device.phone) "hold to stop following" else "hold OK to stop following")
                LazyRow(contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
                    itemsIndexed(shows, key = { _, t -> t.id }) { i, t ->
                        PosterCard(t, "calendar-show-$i", width = posterW, requester = if (i == 0) first else null, onLong = {
                            if (Store.isFollowing(t.id)) toggleFollow(ctx, t) else Nav.message = "${t.name} is in My List. Take it out of My List to stop following it"
                        }) { Nav.open(t) }
                    }
                }
            }
            when {
                eps == null -> item { Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { Spinner() } }
                days.isEmpty() -> item {
                    T(if (Calendar.failed) "Couldn't load the calendar. Check the internet and open Calendar again." else "No new episodes have a date yet for the shows you follow.", 14.sp, FontWeight.Normal, Txt3, Modifier.padding(start = pad, end = pad, top = 26.dp).testTag("calendar-none"), lines = 2)
                }
                else -> days.forEachIndexed { d, (date, list) ->
                    item("day-$date") {
                        RowHead(Calendar.dayLabel(date), "${list.size} " + if (list.size == 1) "episode" else "episodes")
                        LazyRow(Modifier.testTag("calendar-day-$d"), contentPadding = PaddingValues(horizontal = pad, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap())) {
                            itemsIndexed(list, key = { _, e -> e.key }) { i, e ->
                                WideCard(e.show.name, e.code + (if (e.name.isNotEmpty()) " · ${e.name}" else "") + (if (e.network.isNotEmpty()) " · ${e.network}" else ""), e.still.ifEmpty { artFor(e.show).ifEmpty { e.show.poster } }, 0f, "calendar-ep-$d-$i", width = cardW,
                                    badge = if (d == 0 && date == LocalDate.now().toString()) "Out today" to Gold else null) { Nav.open(e.show) }
                            }
                        }
                    }
                }
            }
        }
    }
}
