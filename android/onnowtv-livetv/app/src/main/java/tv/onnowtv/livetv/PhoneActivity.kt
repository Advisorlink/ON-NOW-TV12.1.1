package tv.onnowtv.livetv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import tv.onnowtv.livetv.data.AuthStore
import tv.onnowtv.livetv.data.Channel
import tv.onnowtv.livetv.data.EpgCache
import tv.onnowtv.livetv.data.FavouritesStore
import tv.onnowtv.livetv.data.ParentalLock
import tv.onnowtv.livetv.data.Programme
import tv.onnowtv.livetv.data.ReminderStore
import tv.onnowtv.livetv.data.Settings
import tv.onnowtv.livetv.data.SportsHubApi
import tv.onnowtv.livetv.data.XtreamBundle
import tv.onnowtv.livetv.data.XtreamRepository
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Which home screen this device gets: handsets get the upright touch guide, everything else the TV guide. */
object PhoneMode {
    @Volatile private var known: Boolean? = null
    fun isPhone(ctx: Context): Boolean = known ?: runCatching { detect(ctx) }.onSuccess { known = it }.onFailure { android.util.Log.w("PhoneMode", "detect failed", it) }.getOrDefault(false)

    /** Phone screens are drawn on a canvas 390 across the short side, like the Movies phone app, whatever the handset's own size or font setting. */
    fun canvas(base: Context): Context {
        if (!isPhone(base)) return Settings.wrap(base)
        val cfg = android.content.res.Configuration(base.resources.configuration)
        val shortPx = cfg.smallestScreenWidthDp * base.resources.displayMetrics.density
        cfg.fontScale = 1f; cfg.densityDpi = Math.round(160f * shortPx / 390f)
        return base.createConfigurationContext(cfg)
    }

    /** Screens built for the TV (settings, catch up) are shown on their side on a phone, where they fit. */
    fun sideways(a: android.app.Activity) { if (isPhone(a)) a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }

    /** Phones: the picture fills the whole screen, with the clock, battery and navigation bars hidden (swipe from an edge to peek at them). */
    fun fullScreen(a: android.app.Activity) {
        if (!isPhone(a)) return
        runCatching {
            val w = a.window
            if (android.os.Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false)
            androidx.core.view.WindowInsetsControllerCompat(w, w.decorView).apply {
                systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    fun upright(a: android.app.Activity) { if (isPhone(a)) a.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }

    private fun detect(ctx: Context): Boolean {
        val pm = ctx.packageManager
        val cfg = ctx.resources.configuration
        val tvUi = (cfg.uiMode and android.content.res.Configuration.UI_MODE_TYPE_MASK) == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        if (tvUi || pm.hasSystemFeature("android.software.leanback") || pm.hasSystemFeature("amazon.hardware.fire_tv") || pm.hasSystemFeature("android.hardware.type.television")) return false
        if (!pm.hasSystemFeature("android.hardware.touchscreen")) return false
        // A TV box is 540dp or more across its short side; a phone is well under that.
        if (cfg.smallestScreenWidthDp >= 600) return false
        // Cheap boxes that claim a touchscreen have no battery. Any doubt here counts as a phone.
        val noBattery = runCatching { ctx.applicationContext.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getBooleanExtra(android.os.BatteryManager.EXTRA_PRESENT, true) == false }.getOrDefault(false)
        return !noBattery
    }

    /** The guide to open once the channels are loaded. */
    fun home(ctx: Context): Class<*> = if (isPhone(ctx)) PhoneActivity::class.java else EpgActivity::class.java
}

/** Live TV on a phone. The screens are one page (assets/phone/index.html); this class hands it the channels and guide and opens the native player. */
class PhoneActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private lateinit var bundle: XtreamBundle
    private val byId = ConcurrentHashMap<String, Channel>()
    private val epg = ConcurrentHashMap<String, List<Programme>>()
    private val io = Executors.newFixedThreadPool(3)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val held = BundleHolder.current
        if (held == null) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        load(held)
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN)
        window.statusBarColor = Color.parseColor("#060914")
        window.navigationBarColor = Color.parseColor("#080B18")
        web = WebView(this).apply {
            setBackgroundColor(Color.parseColor("#060914"))
            overScrollMode = WebView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.textZoom = 100
            settings.useWideViewPort = true; settings.loadWithOverviewMode = true   // the page is drawn 390 wide and scaled to the phone
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW   // many channel logos are plain http
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webViewClient = WebViewClient()
            addJavascriptInterface(Bridge(), "Box")
        }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.parseColor("#060914")); addView(web, ViewGroup.LayoutParams(-1, -1)) }
        setContentView(root)
        ReminderWatcher.attach(this, root) { r -> ReminderWatcher.launchPlayerFor(this, r) }
        web.loadUrl("file:///android_asset/phone/index.html")
        // The channel list on disk may be a launch old: fetch the latest for next time.
        if (BundleHolder.needsBackgroundRefresh) {
            BundleHolder.needsBackgroundRefresh = false
            val app = applicationContext
            io.execute { runCatching { tv.onnowtv.livetv.data.BundleCache.saveJson(app, runBlocking { XtreamRepository.fetchBundleJson() }) } }
        }
    }

    private fun load(full: XtreamBundle) {
        bundle = ParentalLock.visible(this, full).let { b -> if (Settings.nameCleanup) b.copy(channels = b.channels.map { it.copy(name = Settings.cleanName(this, it.name)) }) else b }
        byId.clear(); bundle.channels.forEach { byId[it.id] = it }
        epg.clear(); bundle.epg.forEach { (k, v) -> epg[k] = if (Settings.epgOffsetMinutes != 0) EpgCache.shift(v) else v }
    }

    override fun onResume() {
        super.onResume()
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (!AuthStore.isSignedIn(this)) { startActivity(Intent(this, LoginActivity::class.java)); finish(); return }
        // Settings may have locked a group or cleaned the names while we were away.
        BundleHolder.current?.let { load(it) }
        if (::web.isInitialized) web.evaluateJavascript("window.onResume&&window.onResume()", null)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.onBack&&window.onBack())?1:0") { handled -> if (handled != "1") moveTaskToBack(true) }
    }

    override fun onDestroy() { io.shutdownNow(); if (::web.isInitialized) web.destroy(); super.onDestroy() }

    // ---- what the page can ask for -----------------------------------------------------------------------------------

    private fun chJson(c: Channel) = JSONObject().put("id", c.id).put("n", c.name).put("l", c.lcn ?: "").put("g", c.logoUrl ?: "").put("c", c.categoryId ?: "").put("e", c.epgChannelId ?: "").put("a", c.archiveEnabled)

    private fun pJson(p: Programme, desc: Boolean) = JSONArray().put(p.title).put(p.startMs).put(p.stopMs).also { if (desc) it.put(p.description ?: "") }

    /** The guide for one channel: memory, then the copy on disk. */
    private fun rows(c: Channel): List<Programme> {
        val sid = c.epgChannelId ?: return emptyList()
        epg[sid]?.let { if (it.isNotEmpty()) return it }
        val disk = runCatching { EpgCache.loadChannel(applicationContext, sid) }.getOrNull().orEmpty().let { if (Settings.epgOffsetMinutes != 0) EpgCache.shift(it) else it }
        epg[sid] = disk
        return disk
    }

    @Volatile private var hydratedAt = 0L
    @Volatile private var netAt = 0L
    private val hydrateLock = Any()
    /** Live sport has to look at every channel. Same three steps as the TV guide's What's On: what is in memory, then the guide on disk, then the server for channels still without a guide. */
    private fun hydrate(now: Long): IntArray = synchronized(hydrateLock) {
        val sids = bundle.channels.mapNotNull { it.epgChannelId?.takeIf { s -> s.isNotBlank() } }.distinct()
        fun stale(sid: String) = epg[sid]?.any { it.stopMs > now } != true
        var disk = 0; var net = 0
        if (now - hydratedAt > 10 * 60_000L) {
            val need = sids.filter { stale(it) }
            val got = runCatching { EpgCache.loadAllChannels(applicationContext, need) }.getOrDefault(emptyMap())
            got.forEach { (sid, l) -> if (l.any { it.stopMs > now }) { epg[sid] = if (Settings.epgOffsetMinutes != 0) EpgCache.shift(l) else l; disk++ } }
            hydratedAt = now
        }
        val missing = sids.filter { stale(it) }.toHashSet()
        if (missing.isNotEmpty() && now - netAt > 10 * 60_000L) {
            netAt = now
            val got = runCatching { runBlocking { XtreamRepository.fetchEpgOnlyMap(windowHours = 8, keepIds = missing) } }.getOrDefault(emptyMap())
            got.forEach { (sid, l) -> if (l.isNotEmpty()) { epg[sid] = if (Settings.epgOffsetMinutes != 0) EpgCache.shift(l) else l; net++; runCatching { EpgCache.mergeChannel(applicationContext, sid, l) } } }
        }
        intArrayOf(sids.size, sids.count { !stale(it) }, disk, net)
    }

    /** Sport that is on a channel right now, one entry per game (the first channel showing it). Same rule as the TV guide's What's On. */
    private fun liveNow(now: Long): JSONObject {
        val out = JSONObject(); val a = JSONArray()
        try {
            val h = hydrate(now)
            out.put("ch", h[0]).put("g", h[1]).put("disk", h[2]).put("net", h[3])
            val entries = bundle.channels.mapNotNull { ch ->
                val p = epg[ch.epgChannelId ?: return@mapNotNull null]?.firstOrNull { it.isLiveAt(now) } ?: return@mapNotNull null
                val b = tv.onnowtv.livetv.data.LiveSportsClassifier.liveBucket(p, ch.name, now) ?: return@mapNotNull null
                tv.onnowtv.livetv.data.SportsLiveGuide.Entry(ch, p, b)
            }.sortedWith(compareBy<tv.onnowtv.livetv.data.SportsLiveGuide.Entry> { tv.onnowtv.livetv.data.LiveSportsClassifier.DISPLAY_ORDER.indexOf(it.bucket) }.thenBy { it.channel.lcn?.toIntOrNull() ?: Int.MAX_VALUE }.thenBy { it.channel.name })
            out.put("n", entries.size)
            tv.onnowtv.livetv.data.SportsLiveEvents.group(entries).take(60).forEach { ev ->
                val r = ev.representative
                a.put(JSONObject().put("ch", chJson(r.channel)).put("t", ev.title.replace("\u1D38\u1DA6\u1D5B\u1D49", "").trim()).put("sport", tv.onnowtv.livetv.data.LiveSportsClassifier.labelOf(ev.bucket))
                    .put("col", String.format("#%06X", 0xFFFFFF and tv.onnowtv.livetv.data.LiveSportsClassifier.colorOf(ev.bucket))).put("s", r.programme.startMs).put("e", r.programme.stopMs).put("n", ev.sources.size))
            }
        } catch (t: Throwable) { android.util.Log.w("PhoneActivity", "live now failed", t); out.put("err", (t.javaClass.simpleName + " " + (t.message ?: "")).take(120)) }
        return out.put("l", a)
    }

    private fun ids(arg: String) = arg.split(',').mapNotNull { byId[it] }

    private fun answer(kind: String, arg: String): String {
        val now = System.currentTimeMillis()
        return when (kind) {
            "boot" -> {
                val counts = HashMap<String, Int>(); bundle.channels.forEach { c -> c.categoryId?.let { counts[it] = (counts[it] ?: 0) + 1 } }
                JSONObject().put("user", AuthStore.username(this)).put("total", bundle.channels.size)
                    .put("version", runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "")
                    .put("cats", JSONArray().also { a -> bundle.categories.forEach { c -> val n = counts[c.id] ?: 0; if (n > 0) a.put(JSONObject().put("id", c.id).put("name", c.name).put("n", n)) } })
                    .put("favs", JSONArray(FavouritesStore.load(this).filter { byId.containsKey(it) }))
                    .put("hero", (byId[Settings.lastChannelId] ?: FavouritesStore.load(this).firstNotNullOfOrNull { byId[it] } ?: bundle.channels.firstOrNull())?.let { chJson(it) } ?: JSONObject.NULL)
                    .put("reminders", JSONArray(ReminderStore.load(this).keys.toList())).toString()
            }
            "channels" -> JSONArray().also { a ->
                val list = if (arg == "__fav__") FavouritesStore.load(this).let { f -> bundle.channels.filter { it.id in f } } else bundle.channels.filter { it.categoryId == arg }
                list.forEach { a.put(chJson(it)) }
            }.toString()
            "now" -> JSONObject().also { o ->
                ids(arg).forEach { c ->
                    val r = rows(c); val i = r.indexOfFirst { it.stopMs > now }
                    if (i >= 0) o.put(c.id, JSONArray().also { a -> if (r[i].startMs <= now) { a.put(pJson(r[i], true)); r.getOrNull(i + 1)?.let { a.put(pJson(it, false)) } } else { a.put(JSONObject.NULL); a.put(pJson(r[i], false)) } })
                }
            }.toString()
            "grid" -> JSONObject().also { o ->
                val from = now - 3_600_000L; val to = now + 24 * 3_600_000L
                ids(arg).forEach { c -> o.put(c.id, JSONArray().also { a -> rows(c).forEach { if (it.stopMs > from && it.startMs < to) a.put(pJson(it, false)) } }) }
            }.toString()
            "epg" -> {
                val c = byId[arg] ?: return "[]"
                var r = rows(c)
                if (r.none { it.stopMs > now } && c.epgChannelId != null) {
                    // nothing held for this channel: ask the server once
                    r = runCatching { runBlocking { XtreamRepository.fetchEpgForChannel(c.epgChannelId, ctx = applicationContext) } }.getOrNull().orEmpty()
                    if (r.isNotEmpty()) { epg[c.epgChannelId] = r; runCatching { EpgCache.mergeChannel(applicationContext, c.epgChannelId, r) } }
                }
                JSONArray().also { a -> r.forEach { if (it.stopMs > now - 6 * 3_600_000L) a.put(pJson(it, true)) } }.toString()
            }
            "search" -> {
                val q = arg.trim().lowercase()
                val out = JSONObject(); val chs = JSONArray(); val prs = JSONArray()
                if (q.length >= 2) {
                    bundle.channels.asSequence().filter { it.name.lowercase().contains(q) }.take(40).forEach { chs.put(chJson(it)) }
                    val soon = now + 36 * 3_600_000L
                    val hits = ArrayList<Pair<Channel, Programme>>()
                    for (c in bundle.channels) {
                        val r = epg[c.epgChannelId ?: continue] ?: continue
                        for (p in r) if (p.stopMs > now && p.startMs < soon && p.title.lowercase().contains(q)) { hits.add(c to p); if (hits.size >= 400) break }
                        if (hits.size >= 400) break
                    }
                    hits.sortedBy { it.second.startMs }.take(60).forEach { (c, p) -> prs.put(JSONObject().put("c", chJson(c)).put("p", pJson(p, false))) }
                }
                out.put("ch", chs).put("pr", prs).toString()
            }
            "art" -> JSONObject.quote(runCatching {
                val c = java.net.URL(XtreamRepository.BACKEND_BASE.trimEnd('/') + "/api/epg/art?title=" + java.net.URLEncoder.encode(arg, "UTF-8")).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 5000; c.readTimeout = 10000
                try { if (c.responseCode in 200..299) JSONObject(c.inputStream.bufferedReader().use { it.readText() }).let { o -> o.optString("backdrop").ifBlank { o.optString("poster") } } else "" } finally { c.disconnect() }
            }.getOrDefault(""))
            "livenow" -> liveNow(now).toString()
            "sports" -> runCatching { runBlocking { SportsHubApi.live() } }.getOrNull()?.toString() ?: "null"
            else -> "null"
        }
    }

    private fun queue(scope: String): List<Channel> = when {
        scope == "__fav__" -> FavouritesStore.load(this).let { f -> bundle.channels.filter { it.id in f } }
        scope.isNotEmpty() -> bundle.channels.filter { it.categoryId == scope }
        else -> emptyList()
    }

    inner class Bridge {
        /** Asked off the page's thread; the answer comes back through window.onBox(id, data). */
        @JavascriptInterface fun ask(id: Int, kind: String, arg: String) {
            runCatching {
                io.execute {
                    val json = runCatching { answer(kind, arg) }.getOrDefault("null")
                    runOnUiThread { if (!isFinishing && !isDestroyed) web.evaluateJavascript("window.onBox($id,$json)", null) }
                }
            }
        }

        /** Watch a channel full screen. `scope` is the list it was picked from, so channel up/down in the player walks that list. */
        @JavascriptInterface fun play(id: String, scope: String) = runOnUiThread {
            val ch = byId[id] ?: return@runOnUiThread
            val list = queue(scope).let { q -> if (q.any { it.id == id }) q else bundle.channels.filter { it.categoryId == ch.categoryId }.ifEmpty { listOf(ch) } }
            if (LivePreviewSession.isAlive()) LivePreviewSession.release()
            PlaybackQueue.setQueue(list, ch.id)
            val live = System.currentTimeMillis().let { now -> rows(ch).firstOrNull { it.startMs <= now && it.stopMs > now } }
            startActivity(Intent(this@PhoneActivity, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_URL, ch.streamUrl)
                putExtra(PlayerActivity.EXTRA_TITLE, ch.name)
                putExtra(PlayerActivity.EXTRA_CHANNEL_ID, ch.id)
                putExtra(PlayerActivity.EXTRA_CHANNEL_LOGO, ch.logoUrl ?: "")
                putExtra(PlayerActivity.EXTRA_SUBTITLE, live?.title ?: "")
            })
        }

        @JavascriptInterface fun fav(id: String): Boolean = FavouritesStore.toggle(this@PhoneActivity, id)

        /** Set or clear a reminder for a programme that has not started. Returns whether it is now set. */
        @JavascriptInterface fun remind(id: String, title: String, startMs: String, stopMs: String): Boolean {
            val ch = byId[id] ?: return false
            val key = "${ch.epgChannelId ?: ""}:$startMs"
            val map = ReminderStore.load(this@PhoneActivity)
            val on = if (map.remove(key) != null) false else {
                map[key] = ReminderStore.Reminder(key, ch.id, ch.name, ch.logoUrl, ch.lcn, title, startMs.toLongOrNull() ?: 0L, stopMs.toLongOrNull() ?: 0L); true
            }
            ReminderStore.save(this@PhoneActivity, map)
            return on
        }

        @JavascriptInterface fun open(what: String) = runOnUiThread {
            when (what) {
                "sports" -> startActivity(Intent(this@PhoneActivity, SportsHubActivity::class.java))
                "catchup" -> startActivity(Intent(this@PhoneActivity, CatchUpActivity::class.java))
                "settings" -> startActivity(Intent(this@PhoneActivity, SettingsActivity::class.java))
                "reload" -> { startActivity(Intent(this@PhoneActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_FULL_RELOAD, true)); finish() }
            }
        }

        /** A game from the scores list opens its full match page. */
        @JavascriptInterface fun game(json: String) = runOnUiThread {
            val g = runCatching { JSONObject(json) }.getOrNull() ?: return@runOnUiThread
            startActivity(Intent(this@PhoneActivity, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_SPORT, g.optString("sport")); putExtra(GameActivity.EXTRA_LEAGUE, g.optString("league"))
                putExtra(GameActivity.EXTRA_ID, g.optString("id")); putExtra(GameActivity.EXTRA_SEED, g.toString())
            })
        }
    }
}
