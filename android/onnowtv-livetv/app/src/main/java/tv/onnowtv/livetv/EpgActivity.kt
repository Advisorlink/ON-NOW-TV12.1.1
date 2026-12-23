package tv.onnowtv.livetv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnLayout
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.media3.ui.PlayerView
import coil.load
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.onnowtv.livetv.data.Category
import tv.onnowtv.livetv.data.Channel
import tv.onnowtv.livetv.data.FavouritesStore
import tv.onnowtv.livetv.data.Programme
import tv.onnowtv.livetv.data.RecentSearches
import tv.onnowtv.livetv.data.ReminderStore
import tv.onnowtv.livetv.data.XtreamBundle
import tv.onnowtv.livetv.data.XtreamRepository
import tv.onnowtv.livetv.ui.CategoryPillAdapter
import tv.onnowtv.livetv.ui.ChannelPillAdapter
import tv.onnowtv.livetv.ui.GuideRowAdapter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * V2 Live TV — Vesper-style EPG.  See `activity_epg.xml` for the
 * layout rationale.
 */
class EpgActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(tv.onnowtv.livetv.data.Settings.wrap(newBase))


    companion object {
        @JvmStatic var startedOnLastChannel = false
        /** Intent extra used by [LibraryActivity] to deep-link into a
         *  saved Collection — when present, that category becomes
         *  the initial selection instead of "All channels". */
        const val EXTRA_INITIAL_CATEGORY_ID = "extra_initial_category_id"
        /** Intent extra used by [LibraryActivity] to open the EPG in
         *  COLLECTION-MODE — the categories sidebar is hidden, the
         *  middle column is locked to the collection's channelIds. */
        const val EXTRA_INITIAL_COLLECTION_ID = "extra_initial_collection_id"
    }

    private lateinit var bundle: XtreamBundle
    private lateinit var fullBundle: XtreamBundle

    /** Non-null when launched in COLLECTION-MODE. */
    private var currentCollection: tv.onnowtv.livetv.data.LibraryCollection? = null

    // Rail refs
    private lateinit var railHome: ImageButton
    private lateinit var railSearch: ImageButton
    private lateinit var railRefresh: ImageButton
    private lateinit var railLibrary: ImageButton
    private lateinit var railFullscreen: ImageButton
    private lateinit var railPpv: android.widget.TextView
    private lateinit var railSignout: ImageButton

    // Hero refs
    private lateinit var hero: FrameLayout
    private lateinit var heroBackdrop: ImageView
    private lateinit var heroChannelName: TextView
    private lateinit var heroEyebrow: TextView
    private lateinit var heroNowTime: TextView
    private lateinit var heroNowTitle: TextView
    private lateinit var heroSynopsis: TextView
    private lateinit var heroProgress: View
    private lateinit var heroUpNext: TextView
    private lateinit var clock: TextView
    // v2.9.9 — Hero sign-out button removed; nullable so the legacy
    // listener wiring no-ops when the view isn't in the layout.
    private var btnLogout: ImageButton? = null

    // Preview-card refs (in-hero live mini player)
    private lateinit var previewPlayerView: PlayerView
    private val previewGrow by lazy {
        tv.onnowtv.livetv.ui.PreviewGrow(previewPlayerView, findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup)
    }
    private lateinit var previewBufferLoader: tv.onnowtv.livetv.ui.OrbitalLoaderView
    private lateinit var previewThumbnail: ImageView
    private lateinit var previewIdleHint: View
    private lateinit var previewThumbFade: View
    private lateinit var previewLiveBadge: View
    private lateinit var previewMiniBar: View

    // Body refs
    private lateinit var categoriesList: RecyclerView
    private lateinit var channelsList: RecyclerView
    private lateinit var searchInput: EditText
    private lateinit var channelCountChip: TextView
    private lateinit var guideList: RecyclerView
    private lateinit var guideClock: TextView
    private lateinit var guideToday: TextView
    private lateinit var guideChannelHeader: TextView

    // v2.14.16 — "WHAT'S ON LIVE" hub refs.  See wireViews().
    private lateinit var whatsOnPill: LinearLayout
    private lateinit var whatsOnPillDot: View
    private lateinit var whatsOnPillCount: TextView
    private lateinit var whatsOnPillSublabel: TextView
    private lateinit var whatsOnSportRow: RecyclerView
    private lateinit var whatsOnAdapter: tv.onnowtv.livetv.ui.WhatsOnSportAdapter
    /** True from the start of the boot-time disk-EPG prefetch until
     *  every channel has been loaded into `epgCache`.  Drives the
     *  "SCANNING GUIDE…" sub-label under the WhatsOn pill. */
    private var whatsOnPrefetchInFlight: Boolean = false
    /** Marks that the boot-time prefetch has already been kicked
     *  off (or completed) so we don't fire it twice. */
    private var whatsOnPrefetchStarted: Boolean = false
    /** v2.16.37 — Marks that the boot-time SPORTS-network prewarm
     *  has been kicked off, so we don't hammer the backend twice. */
    private var sportsNetworkPrewarmStarted: Boolean = false
    /** Currently-selected sport bucket inside the "What's On Live"
     *  hub.  `null` → the pinned "ALL" chip is active. */
    private var whatsOnActiveSport: String? = null
    private var sportsMetadataJob: Job? = null
    /** Live sport-bucket rows powering the sport-icon filter row.
     *  Recomputed inside `applyCategory("__whatson__")` and again
     *  from the 30-second clock ticker so counts stay honest. */
    private var whatsOnRows: List<tv.onnowtv.livetv.ui.WhatsOnSportAdapter.Row> = emptyList()
    /** Cached classification results for the LIVE bucket → channels
     *  mapping.  Rebuilt each time the hub is refreshed. */
    private var whatsOnChannelsByBucket: Map<String, List<Channel>> = emptyMap()

    // Search overlay refs
    private lateinit var searchOverlay: View
    private lateinit var searchOverlayInput: EditText
    private lateinit var searchOverlayResults: RecyclerView
    private lateinit var searchOverlayEmpty: TextView
    private lateinit var searchOverlayCount: TextView
    private lateinit var searchOverlayClose: ImageButton
    private lateinit var searchResultsAdapter: tv.onnowtv.livetv.ui.SearchResultsAdapter
    private val searchHandler = Handler(Looper.getMainLooper())

    private lateinit var categoryAdapter: CategoryPillAdapter
    private lateinit var channelAdapter: ChannelPillAdapter
    private lateinit var guideAdapter: GuideRowAdapter

    private var currentCategoryId: String? = null
    private var focusedChannel: Channel? = null
    private var allCategoriesWithCounts: List<Category> = emptyList()

    /**
     * v2.16.11 — PPV mode.
     *
     * When the user hits the "PPV" rail button we don't want to
     * lump every VIP category's channels into one giant list; the
     * user wants the sidebar itself to filter down to just the VIP
     * sub-categories (PPV 1-4, TRILLER TV EVENTS, DARTS EVENTS ONLY,
     * etc.) so they can pick which one they're after.
     *
     * `railFilter = "__ppv__"` swaps the sidebar to show only PPV
     * categories.  `null` = normal full sidebar.  Set/cleared by
     * the rail-button click handlers and reset by any hub-level
     * navigation that fundamentally changes context.
     */
    private var railFilter: String? = null
    /** v2.16.2 — ConcurrentHashMap: the WhatsOn prefetch writes from
     *  many IO threads while the main thread reads/iterates — the
     *  old HashMap raced and could corrupt or CME mid-scan. */
    private var epgCache = java.util.concurrent.ConcurrentHashMap<String, List<Programme>>()
    /** Channels whose lazy-fetch returned no EPG.  We remember
     *  these so the channel pill stops showing "Loading guide…"
     *  forever — it'll just show the channel name. */
    private val epgKnownEmpty = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    /** Channel IDs the user has favourited.  Mirrors [FavouritesStore]. */
    private val favouriteSet = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** What the middle column is currently showing.  Tracked so
     *  `launchPlayer` knows whether to look up a real channel or
     *  a synthetic Reminders-row entry. */
    private var currentChannelList: List<Channel> = emptyList()
    /** When the Reminders virtual category is active, this maps a
     *  synthetic row-channel id → the reminded Programme so the
     *  pill paints the programme title and so click handlers can
     *  tune into the underlying real channel. */
    private var currentReminderProgrammes: Map<String, ReminderStore.Reminder> = emptyMap()

    /** Programme IDs (channelId + ":" + startMs) the user has
     *  flagged with a reminder.  Toggles to yellow on click.
     *  Backed by [ReminderStore] so reminders survive process
     *  restarts and EPG re-fetches.  The mirrored in-memory map
     *  drives the GuideRow paint and is kept in sync with the
     *  on-disk SharedPreferences whenever we add/remove. */
    private val reminderSet = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private fun reminderKey(p: Programme): String {
        val sid = focusedChannel?.epgChannelId ?: ""
        return "$sid:${p.startMs}"
    }
    private val tmdbArtCache = java.util.concurrent.ConcurrentHashMap<String, String>()  // title → backdrop url
    private var artJob: Job? = null
    // Channels currently being lazy-fetched.  Prevents the same
    // channel from being requested twice when the RecyclerView
    // rebinds the same row multiple times during a scroll.
    private val pendingEpgFetch = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    private val clockHandler = Handler(Looper.getMainLooper())
    private val categoryFocusHandler = Handler(Looper.getMainLooper())
    private val channelFocusHandler = Handler(Looper.getMainLooper())
    private val clockFmt get() = tv.onnowtv.livetv.data.Settings.timeFmt(this)
    private val dateFmt = SimpleDateFormat("EEE dd MMM", Locale.UK)

    /** Reborn Play (embedded) — one-app top menu above the guide. */
    private fun installRebornTopNav() {
        if (!LiveTvRuntime.embedded) return
        val root = (findViewById<android.view.ViewGroup>(android.R.id.content)).getChildAt(0) as? android.widget.FrameLayout ?: return
        val content = root.getChildAt(0) ?: return
        RebornTopNav.install(this, root, content)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_epg)
        setTheme(R.style.Theme_OnNowLiveTV_NoActionBar)

        val held = BundleHolder.current
        if (held == null) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        // Phones never use the TV guide, whichever way this screen was reached.
        if (PhoneMode.isPhone(this)) { startActivity(Intent(this, PhoneActivity::class.java)); finish(); return }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        fullBundle = held
        bundle = tv.onnowtv.livetv.data.ParentalLock.visible(this, held).let { b ->
            val b2 = if (tv.onnowtv.livetv.data.Settings.nameCleanup) b.copy(channels = b.channels.map { it.copy(name = tv.onnowtv.livetv.data.Settings.cleanName(this, it.name)) }) else b
            if (tv.onnowtv.livetv.data.Settings.epgOffsetMinutes != 0) b2.copy(epg = b2.epg.mapValues { tv.onnowtv.livetv.data.EpgCache.shift(it.value) }) else b2
        }
        epgCache = tv.onnowtv.livetv.data.SharedSportsGuide.attach(bundle)
        rehydrateReminders()
        favouriteSet.clear()
        favouriteSet.addAll(FavouritesStore.load(this))

        wireViews()
        installRebornTopNav()
        buildCategories()
        installStripGroups()
        setupAdapters()
        setupWhatsOnHub()
        applyCategory()
        wireHeroIcons()
        wireRail()
        wireSearch()
        startClock()
        startWhatsOnPulse()

        // v2.18.0 — Companion deep-link: the phone asked for a specific
        // channel.  Tune it the moment the guide is wired up.
        // v2.18.8 — INSTANT FULL SCREEN (launchPlayer's first tap only
        // starts the small preview) + never dead-end on unknown ids.
        if (tv.onnowtv.livetv.data.Settings.openLastChannel && !startedOnLastChannel && intent?.getStringExtra("companion_stream_id") == null) {
            startedOnLastChannel = true
            bundle.channels.firstOrNull { it.id == tv.onnowtv.livetv.data.Settings.lastChannelId }?.let { ch ->
                window.decorView.post { companionTune(ch) }
            }
        }
        intent?.getStringExtra("companion_stream_id")?.let { sid ->
            val nm = intent.getStringExtra("companion_stream_name")
            intent.removeExtra("companion_stream_id")
            intent.removeExtra("companion_stream_name")
            companionChannelFor(sid, nm)?.let { ch ->
                window.decorView.post { companionTune(ch) }
            }
        }

        // Background refresh: if MainActivity took the fast disk-
        // cache path, ask for a fresh bundle now and persist it so
        // the NEXT launch reads the latest channel list on disk.
        //
        // v2.9.12 — Priority-EPG re-fetch DISABLED here.  User
        // explicitly asked: once the EPG is cached, never re-load
        // it automatically.  Only the bundle (channel list) is
        // background-refreshed.  Manual EPG refresh stays available
        // via the rail refresh button.
        if (BundleHolder.needsBackgroundRefresh) {
            BundleHolder.needsBackgroundRefresh = false
            val appCtx = applicationContext
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val text = XtreamRepository.fetchBundleJson()
                    tv.onnowtv.livetv.data.BundleCache.saveJson(appCtx, text)
                    Log.i("EpgActivity", "background channel-list refresh ok (${text.length} chars cached)")
                } catch (t: Throwable) {
                    Log.w("EpgActivity", "background refresh failed: ${t.message}")
                }
            }
        }

        // v2.12 — On boot, land D-pad focus on the "WHAT'S ON LIVE"
        // pill so the user immediately sees the currently-airing
        // live-sport hub as the highlighted call-to-action.
        //
        // EXCEPTION: when launched from LibraryActivity via the
        // deep-link extra, jump focus DIRECTLY into the channel
        // list so the user lands on the first channel of their
        // collection — not parked on the WhatsOn pill.
        val deepLinkCategoryId = intent.getStringExtra(EXTRA_INITIAL_CATEGORY_ID)
        val deepLinkCollectionId = intent.getStringExtra(EXTRA_INITIAL_COLLECTION_ID)
        if (!deepLinkCategoryId.isNullOrBlank() || !deepLinkCollectionId.isNullOrBlank()) {
            channelsList.post {
                channelsList.findViewHolderForAdapterPosition(0)
                    ?.itemView?.requestFocus()
            }
        } else {
            whatsOnPill.post {
                whatsOnPill.requestFocus()
            }
        }

        // Attach the persistent-reminder watcher so a saved
        // reminder pops a banner at the top-right of the EPG when
        // its programme is about to start.  OK on the banner →
        // tunes straight into the channel.
        val rootFrame = findViewById<android.widget.FrameLayout>(android.R.id.content)
        // Walk down to the actual FrameLayout at the top of the
        // activity_epg.xml tree (the root is the FrameLayout
        // wrapping the side rail + main + search overlay).
        val targetFrame = (rootFrame.getChildAt(0) as? android.widget.FrameLayout) ?: rootFrame
        ReminderWatcher.attach(this, targetFrame) { reminder ->
            ReminderWatcher.launchPlayerFor(this, reminder)
        }
    }

    private fun wireViews() {
        railHome     = findViewById(R.id.rail_home)
        railSearch   = findViewById(R.id.rail_search)
        railRefresh  = findViewById(R.id.rail_refresh)
        railLibrary  = findViewById(R.id.rail_library)
        railFullscreen = findViewById(R.id.rail_fullscreen)
        railPpv      = findViewById(R.id.rail_ppv)
        railSignout  = findViewById(R.id.rail_signout)
        findViewById<ImageButton?>(R.id.rail_settings)?.setOnClickListener { SettingsActivity.open(this) }

        hero               = findViewById(R.id.hero)
        heroBackdrop       = findViewById(R.id.hero_backdrop)
        heroChannelName    = findViewById(R.id.hero_channel_name)
        heroEyebrow        = findViewById(R.id.hero_eyebrow)
        heroNowTime        = findViewById(R.id.hero_now_time)
        heroNowTitle       = findViewById(R.id.hero_now_title)
        heroSynopsis       = findViewById(R.id.hero_synopsis)
        heroProgress       = findViewById(R.id.hero_progress)
        heroUpNext         = findViewById(R.id.hero_up_next)
        clock              = findViewById(R.id.clock)
        // v2.16.25 — btn_favourite + btn_refresh removed from the
        // hero at user request; no bindings needed here.
        // v2.9.9 — `btn_logout` was removed from the hero in
        // `activity_epg.xml`.  R.id.btn_logout no longer exists, so
        // we don't bind anything here.  All references to
        // `btnLogout` are null-safe (`.?setOnClickListener`).
        btnLogout = null

        previewPlayerView  = findViewById(R.id.preview_player_view)
        previewBufferLoader = findViewById(R.id.preview_buffer_loader)
        previewBufferLoader.labelled("Buffering", 120)
        previewThumbnail   = findViewById(R.id.preview_thumbnail)
        previewIdleHint    = findViewById(R.id.preview_idle_hint)
        previewThumbFade   = findViewById(R.id.preview_thumb_fade)
        previewLiveBadge   = findViewById(R.id.preview_live_badge)
        previewMiniBar     = findViewById(R.id.preview_mini_bar)

        categoriesList     = findViewById(R.id.categories_list)

        // v2.9.15 — `sidebar_signout_btn` removed from the layout.
        // Sign-out lives only on the icon rail's `rail_signout`.
        channelsList       = findViewById(R.id.channels_list)
        searchInput        = findViewById(R.id.search_input)
        channelCountChip   = findViewById(R.id.channel_count_chip)
        guideList          = findViewById(R.id.guide_list)
        guideClock         = findViewById(R.id.guide_clock)
        guideToday         = findViewById(R.id.guide_today)
        guideChannelHeader = findViewById(R.id.guide_channel_header)

        searchOverlay        = findViewById(R.id.search_overlay)
        searchOverlayInput   = findViewById(R.id.search_overlay_input)
        searchOverlayResults = findViewById(R.id.search_overlay_results)
        searchOverlayEmpty   = findViewById(R.id.search_overlay_empty)
        searchOverlayCount   = findViewById(R.id.search_overlay_count)
        searchOverlayClose   = findViewById(R.id.search_overlay_close)

        // v2.14.16 — "WHAT'S ON LIVE" hub views.
        whatsOnPill         = findViewById(R.id.whatson_pill)
        whatsOnPillDot      = findViewById(R.id.whatson_pill_dot)
        whatsOnPillCount    = findViewById(R.id.whatson_pill_count)
        whatsOnPillSublabel = findViewById(R.id.whatson_pill_sublabel)
        whatsOnSportRow     = findViewById(R.id.whatson_sport_row)
    }

    private fun buildCategories() {
        val countsByCat: Map<String, Int> = bundle.channels
            .groupingBy { it.categoryId ?: "" }
            .eachCount()
        val virtualAll = Category(id = "__all__", name = "All channels", channelCount = bundle.channels.size)
        val favourites = Category(id = "__favourites__", name = "Favourites", channelCount = favouriteSet.size)
        val recents = Category(id = "__recents__", name = "Recently Watched", channelCount = 0)
        val reminders = Category(id = "__reminders__", name = "Reminders", channelCount = reminderSet.size)

        // Real categories with counts (filter junk separator rows).
        val hiddenGroups = tv.onnowtv.livetv.data.Settings.hiddenGroups(this)
        val groupOrder = tv.onnowtv.livetv.data.Settings.groupOrder(this)
        val real = bundle.categories
            .map { it.copy(channelCount = countsByCat[it.id] ?: 0) }
            .filter { it.channelCount > 0 && !it.name.contains("#####") && it.id !in hiddenGroups }
            .sortedBy { c -> groupOrder.indexOf(c.id).let { if (it < 0) Int.MAX_VALUE else it } }

        allCategoriesWithCounts = listOf(favourites, recents, reminders, virtualAll) + real
        // Smart default: highest EPG coverage ratio in real categories.
        val epgCoverageByCat: Map<String, Double> = real.associate { cat ->
            val cs = bundle.channels.filter { it.categoryId == cat.id }
            val ratio = if (cs.isEmpty()) 0.0
            else cs.count { ch ->
                val eid = ch.epgChannelId
                !eid.isNullOrBlank() && (epgCache[eid]?.isNotEmpty() == true)
            }.toDouble() / cs.size
            cat.id to ratio
        }
        // Default category on boot is the "WHAT'S ON LIVE" hub —
        // the user asked the app to open STRAIGHT into the live-
        // sports view with the sport chip row already expanded
        // (v2.16.2).  Deep links below still override this.
        currentCategoryId = tv.onnowtv.livetv.data.Settings.defaultCategoryId.takeIf { d ->
            d.startsWith("__") || allCategoriesWithCounts.any { it.id == d }
        } ?: "__whatson__"

        // Deep-link override: LibraryActivity passes the saved
        // Collection's category id here so opening a tile lands the
        // user straight in that category's channel list.
        intent.getStringExtra(EXTRA_INITIAL_CATEGORY_ID)?.takeIf { it.isNotBlank() }
            ?.let { currentCategoryId = it }

        // COLLECTION-MODE: LibraryActivity passed a collection id.
        // Look it up, hide the categories sidebar, and synthesise a
        // dedicated category that contains just the collection's
        // channels.  See [applyCategory] for the filtering logic.
        intent.getStringExtra(EXTRA_INITIAL_COLLECTION_ID)?.takeIf { it.isNotBlank() }
            ?.let { id ->
                currentCollection = tv.onnowtv.livetv.data.CollectionsStore.load(this)
                    .firstOrNull { it.id == id }
                if (currentCollection != null) {
                    findViewById<View>(R.id.categories_sidebar)?.visibility = View.GONE
                    currentCategoryId = "__collection__"
                }
            }
    }

    /**
     * v2.16.11 — Compute the ordered list of PPV/VIP category ids
     * to expose in the sidebar when the rail's PPV button is active.
     *
     * Uses the same section-divider heuristic as before but returns
     * the ORDERED list of matching category IDs (preserving the
     * user's Xtream layout) so the sidebar reflects the natural
     * grouping of the "===VIP CHANNELS====" section.
     */
    private fun computePpvCategoryIds(): List<String> {
        val cats = BundleHolder.current?.categories ?: return emptyList()
        val dividerRe = Regex("^={3,}.*={3,}$")
        fun isDivider(n: String) = dividerRe.matches(n.trim())
        val out = LinkedHashSet<String>()
        // 1. Section-divider walk: everything between "===VIP===" (or "===PPV===")
        //    and the next divider.
        val vipStart = cats.indexOfFirst {
            val n = it.name.trim().lowercase()
            isDivider(it.name) && ("vip" in n || "ppv" in n)
        }
        if (vipStart >= 0) {
            for (i in (vipStart + 1) until cats.size) {
                val c = cats[i]
                if (isDivider(c.name)) break
                out.add(c.id)
            }
        }
        // 2. Belt-and-braces: also union any category whose bare
        //    name explicitly matches PPV / Pay-Per-View / \bVIP\b.
        val extraRe = Regex("(^|[^a-z])vip([^a-z]|$)")
        for (c in cats) {
            if (isDivider(c.name)) continue
            val n = c.name.lowercase()
            if ("ppv" in n || "pay per view" in n || "pay-per-view" in n ||
                extraRe.containsMatchIn(n)) {
                out.add(c.id)
            }
        }
        return out.toList()
    }

    /**
     * v2.16.11 — The category list currently visible in the sidebar,
     * which depends on the rail filter.  Called by every
     * `categoryAdapter.submit(...)` call site.
     */
    private fun visibleCategoriesForSidebar(): List<Category> {
        if (railFilter != "__ppv__") return allCategoriesWithCounts
        val order = computePpvCategoryIds()
        // Preserve user's Xtream ordering and drop everything else.
        val byId = allCategoriesWithCounts.associateBy { it.id }
        return order.mapNotNull { byId[it] }
    }

    private fun setupAdapters() {
        categoryAdapter = CategoryPillAdapter(
            onPick = { c ->
                categoryFocusHandler.removeCallbacksAndMessages(null)
                currentCategoryId = c.id
                applyCategory()
                channelsList.post {
                    channelsList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            },
            // Per user request (v2.8.139): scrolling through the
            // category rail must NOT auto-fire the EPG.  The middle
            // "PLAYING NOW" column + the right "COMING UP NEXT"
            // column only refresh when the user explicitly clicks
            // (OK) on a category.  Dwell-fire stays enabled on the
            // CHANNEL list below — that's the row the user wants
            // pre-populated when they pause for a second.
            onFocus = { /* no-op — apply on click only */ },
            // v2.9.1: category long-press now opens the brand
            // action-sheet with bulk channel-to-collection ops.
            onLongPick = { c -> showCategoryActionsMenu(c) },
        )
        // v2.17.0 — Phone portrait mode lays the category strip out
        // horizontally under the hero; TV / landscape keeps the
        // classic vertical sidebar.
        val portraitPhone = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_PORTRAIT
        categoriesList.layoutManager = if (portraitPhone) {
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        } else {
            LinearLayoutManager(this)
        }
        categoriesList.adapter = categoryAdapter
        categoriesList.itemAnimator = null
        categoryAdapter.submit(visibleCategoriesForSidebar(), currentCategoryId)

        channelAdapter = ChannelPillAdapter(
            nowResolver = { ch -> liveProgrammeOf(ch) },
            // Dwell-fire: only repaint the hero + load "Coming Up
            // Next" when the user has stopped on a channel for ~1
            // second.  Stops every D-pad step from triggering a
            // full EPG fetch for that channel — those fetches
            // pile up and starve the EPG already in flight, which
            // is why some channels were "still missing things".
            onFocus = { ch ->
                channelFocusHandler.removeCallbacksAndMessages(null)
                channelFocusHandler.postDelayed({
                    focusedChannel = ch
                    updateHero(ch)
                    loadGuideForChannel(ch)
                }, 1_000L)
            },
            onActivate = { ch -> if (tv.onnowtv.livetv.data.Settings.okAction == "menu") showChannelActionsMenu(ch) else launchPlayer(ch) },
            onLongPress = { ch -> if (tv.onnowtv.livetv.data.Settings.longOkAction == "favourite") toggleFavourite(ch) else showChannelActionsMenu(ch) },
            onBound = { ch -> lazyFetchForChannel(ch) },
            isKnownEmpty = { ch -> epgKnownEmpty.contains(ch.epgChannelId ?: "") },
            sportsMode = { currentCategoryId == "__whatson__" },
        )
        channelsList.layoutManager = LinearLayoutManager(this)
        channelsList.adapter = channelAdapter
        channelsList.itemAnimator = null
        // Focus that falls out of its column during UP/DOWN (a list refreshing under
        // the highlight) is sent straight back to the row you were on.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            columnGuard.onFocusChanged(newFocus)
        }

        guideAdapter = GuideRowAdapter(
            onActivate = { /* no-op: tap is handled via the reminder toggle */ },
            reminderResolver = { p -> reminderSet.contains(reminderKey(p)) },
            onReminderToggle = { p ->
                val key = reminderKey(p)
                val nowSet = if (reminderSet.contains(key)) {
                    reminderSet.remove(key)
                    persistRemoveReminder(key)
                    false
                } else {
                    reminderSet.add(key)
                    persistAddReminder(key, p)
                    true
                }
                nowSet
            },
        )
        guideList.layoutManager = LinearLayoutManager(this)
        guideList.adapter = guideAdapter
        guideList.itemAnimator = null

        // Each vertical list is its own container — D-pad UP/DOWN
        // must stay inside the list at its boundaries.  LEFT/RIGHT
        // is still allowed to cross to the next column (default
        // focus traversal handles that).  channelsList allows UP
        // to escape UPward when the WhatsOn sport chip row is
        // visible, so the user can hop from row 0 to the chips.
        //
        // v2.16.26 — categoriesList lets UP-at-pos-0 escape upward
        // unconditionally so the sidebar's top row can hop to the
        // WhatsOn pill (nextFocusUp="@id/whatson_pill" in XML).
        // Per user's strict rule: "the ONLY way to get to What's On
        // Live is by being in Channel Groups and pressing UP."
        containVerticalKeyNav(categoriesList, allowUpEscapeWhen = { true })
        containVerticalKeyNav(channelsList, allowUpEscapeWhen = {
            ::whatsOnSportRow.isInitialized &&
                whatsOnSportRow.visibility == View.VISIBLE
        })
        containVerticalKeyNav(guideList)
    }

    /** The four D-pad columns: rail, channel groups, channels, guide. */
    private val columnGuard = tv.onnowtv.livetv.ui.ColumnGuard {
        // Phone portrait stacks the sections vertically — no column rule there.
        if (resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) emptyList()
        else listOfNotNull(
            findViewById<View>(R.id.rail_home)?.parent as? View,
            findViewById(R.id.categories_sidebar),
            channelsList.parent as? View,
            guideList.parent as? View,
        )
    }

    /** Strict columns: UP/DOWN never leaves the focused column (top/bottom just stop);
     *  only LEFT/RIGHT crosses. What's On Live and the sport chips sit inside their columns. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Remote mic / search key → voice search.
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            (event.keyCode == android.view.KeyEvent.KEYCODE_SEARCH || event.keyCode == android.view.KeyEvent.KEYCODE_VOICE_ASSIST)) {
            if (searchOverlay.visibility != View.VISIBLE) openSearchOverlay()
            startVoiceSearch()
            return true
        }
        val up = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP
        val down = event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN
        if ((up || down) && event.action == android.view.KeyEvent.ACTION_DOWN) {
            val f = currentFocus
            if (f != null && columnGuard.blocks(f, if (up) View.FOCUS_UP else View.FOCUS_DOWN)) {
                columnGuard.onKeyDown(event.keyCode)
                return true
            }
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN) columnGuard.onKeyDown(event.keyCode)
        return super.dispatchKeyEvent(event)
    }

    /**
     * Block D-pad UP when the currently-focused row is the first
     * one in [list] and D-pad DOWN when it's the last.  Without
     * this, Android's default focus search jumps to whatever
     * neighbouring view it finds (often the rail at the top, the
     * sign-out button at the bottom, or the wrong column).
     *
     * LEFT and RIGHT are deliberately untouched so the user can
     * still hop categories ⇆ channels ⇆ guide horizontally.
     */
    private fun containVerticalKeyNav(
        list: RecyclerView,
        allowUpEscapeWhen: (() -> Boolean)? = null,
    ) {
        list.setOnKeyListener { _, keyCode, event ->
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val focused = list.focusedChild ?: return@setOnKeyListener false
            val pos = list.getChildAdapterPosition(focused)
            if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
            val itemCount = list.adapter?.itemCount ?: 0
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                    if (pos == 0) {
                        // Let UP escape upward when the caller
                        // opts in (e.g. hop from channel row 0 up
                        // into the WhatsOn sport chip row).
                        if (allowUpEscapeWhen?.invoke() == true) false else true
                    } else false
                }
                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> pos >= itemCount - 1
                else -> false
            }
        }
    }

    /** Same idea for the HORIZONTAL WhatsOn sport chip row: block
     *  D-pad RIGHT past the last chip so a fast horizontal scroll
     *  can't throw focus into an unrelated column.
     *  v2.16.25 — Also blocks UP unconditionally when
     *  [swallowUp]=true, keeping focus on the current sport chip
     *  until the user explicitly presses DOWN.
     *  v2.16.26 — Also blocks LEFT at position 0 when
     *  [swallowLeftAtStart]=true, so a chip row's LEFT edge is a
     *  HARD STOP (per user: "LEFT at All Sport should just stop,
     *  it doesn't go on to the What's On Live"). */
    private fun containHorizontalKeyNav(
        list: RecyclerView,
        swallowUp: Boolean = false,
        swallowDown: Boolean = false,
        swallowLeftAtStart: Boolean = false,
    ) {
        list.setOnKeyListener { _, keyCode, event ->
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            if (swallowUp && keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP) {
                return@setOnKeyListener true
            }
            if (swallowDown && keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                return@setOnKeyListener true
            }
            val focused = list.focusedChild ?: return@setOnKeyListener false
            val pos = list.getChildAdapterPosition(focused)
            if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
            val itemCount = list.adapter?.itemCount ?: 0
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> pos >= itemCount - 1
                android.view.KeyEvent.KEYCODE_DPAD_LEFT -> swallowLeftAtStart && pos == 0
                else -> false
            }
        }
    }


    /**
     * Add a reminder to persistent storage so it survives a
     * process restart and the watcher can pop a banner when the
     * programme is about to start.
     */
    private fun persistAddReminder(key: String, p: Programme, ch: Channel? = null) {
        val channel = ch ?: focusedChannel ?: return
        val map = ReminderStore.load(this)
        map[key] = ReminderStore.Reminder(
            key = key,
            channelId = channel.id,
            channelName = channel.name,
            channelLogo = channel.logoUrl,
            channelLcn = channel.lcn,
            title = p.title,
            startMs = p.startMs,
            stopMs = p.stopMs,
        )
        ReminderStore.save(this, map)
    }

    private fun persistRemoveReminder(key: String) {
        val map = ReminderStore.load(this)
        if (map.remove(key) != null) ReminderStore.save(this, map)
    }

    /** Restore reminders from SharedPreferences into the in-memory
     *  set so the guide rows paint with their yellow glow correctly
     *  on app boot.  Stale entries (stop < now) are pruned. */
    private fun rehydrateReminders() {
        val map = ReminderStore.load(this)
        ReminderStore.pruneExpired(this, map)
        reminderSet.clear()
        reminderSet.addAll(map.keys)
    }

    private fun wireHeroIcons() {
        // v2.16.25 — Hero refresh + favourite buttons removed.  Only
        // legacy `btnLogout` remains as an optional binding (already
        // null from onCreate) — keep the guarded click handler in
        // case a future layout brings the view back.
        btnLogout?.setOnClickListener {
            LivePreviewSession.release()
            exitLiveTv()
        }
    }

    private fun wireRail() {
        railHome.setOnClickListener { finish() }
        railSearch.setOnClickListener { openSearchOverlay() }
        railRefresh.setOnClickListener { RefreshActions.showMenu(this) }
        railLibrary.setOnClickListener {
            startActivity(android.content.Intent(this, LibraryActivity::class.java))
        }
        railFullscreen.setOnClickListener {
            // Rail fullscreen button — go full-screen on whatever is
            // currently in the preview (or, if nothing yet, on the
            // currently-focused channel pill).
            val ch = LivePreviewSession.currentChannel ?: focusedChannel
            if (ch != null) openFullscreen(ch)
        }
        // v2.16.11 — Pay-per-view / VIP.  Enter PPV MODE:
        //   1. Filter the left sidebar to the VIP sub-categories
        //      only (PPV 1-4, TRILLER TV EVENTS, DARTS, etc.).
        //   2. Auto-select the first PPV category so the middle
        //      column immediately shows its channels.
        //   3. Land D-pad focus in the categories column so the
        //      user can flip through them without extra key presses.
        railPpv.setOnClickListener {
            val ppvIds = computePpvCategoryIds()
            if (ppvIds.isEmpty()) return@setOnClickListener
            railFilter = "__ppv__"
            currentCategoryId = ppvIds.first()
            categoryAdapter.submit(visibleCategoriesForSidebar(), currentCategoryId)
            applyCategory()
            categoriesList.post {
                categoriesList.findViewHolderForAdapterPosition(0)
                    ?.itemView?.requestFocus()
            }
        }
        railSignout.setOnClickListener {
            // v2.9.15 — Confirm dialog before sign-out (user
            // explicitly asked it back).  Action-sheet style so it
            // matches the rest of the long-press menus.  On
            // confirm, signOut() wipes ALL stored creds + caches
            // and bounces to LoginActivity, killing any in-flight
            // playback session.
            tv.onnowtv.livetv.ui.ActionSheetDialog(this)
                .title("Sign out of ON NOW V2 Live TV?")
                .subtitle("YOU'LL NEED TO SIGN BACK IN TO WATCH AGAIN")
                .item("Sign out", icon = "↩") {
                    LivePreviewSession.release()
                    tv.onnowtv.livetv.data.AuthStore.signOut(this)
                    startActivity(
                        android.content.Intent(this, LoginActivity::class.java)
                            .addFlags(
                                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                    android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK,
                            ),
                    )
                    overridePendingTransition(0, 0)
                    exitLiveTv()
                }
                .item("Cancel", icon = "✕") { /* dismiss */ }
                .show()
        }
        // v2.16.13 — Long-press = force "Sync now": force-pushes the
        // current Favourites/Collections/Reminders snapshot to the
        // cloud bypassing the 30 s debounce.  Useful when the user
        // wants to switch boxes and see their library immediately
        // on the other side.  Toasts confirm the outcome.
        railSignout.setOnLongClickListener {
            if (!tv.onnowtv.livetv.data.AuthStore.isSignedIn(this)) {
                android.widget.Toast.makeText(
                    this, "Sign in first to sync",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
                return@setOnLongClickListener true
            }
            android.widget.Toast.makeText(
                this, "Syncing now…", android.widget.Toast.LENGTH_SHORT,
            ).show()
            tv.onnowtv.livetv.data.SyncManager.forcePush(this) { ok ->
                runOnUiThread {
                    android.widget.Toast.makeText(
                        this,
                        if (ok) "Synced ✓" else "Sync failed — check connection",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            true
        }
    }

    private fun wireSearch() {
        searchResultsAdapter = tv.onnowtv.livetv.ui.SearchResultsAdapter(
            onShow = { ch, p, live ->
                if (live) { closeSearchOverlay(); openFullscreen(ch) }
                else toggleSearchReminder(ch, p)
            },
            onShowLongPress = { ch -> closeSearchOverlay(); openFullscreen(ch) },
            onChannel = { ch -> closeSearchOverlay(); openFullscreen(ch) },
            hasReminder = { ch, p -> reminderSet.contains("${ch.epgChannelId ?: ""}:${p.startMs}") },
            loadArt = { title, into, fallback -> loadSearchArt(title, into, fallback) },
        )
        searchOverlayResults.layoutManager = LinearLayoutManager(this)
        searchOverlayResults.adapter = searchResultsAdapter
        searchOverlayResults.itemAnimator = null
        // v2.16.9 — Clamp D-pad UP/DOWN inside the results list so
        // scrolling past the last hit doesn't shove focus into the
        // dimmed EPG behind the overlay.
        containVerticalKeyNav(searchOverlayResults)

        searchOverlayInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString()?.trim().orEmpty()
                searchHandler.removeCallbacksAndMessages(null)
                searchHandler.postDelayed({ runSearch(q) }, 180L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        searchOverlayClose.setOnClickListener { closeSearchOverlay() }
        // Null-safe: the phone (layout-port) variant has no mic button.
        findViewById<View?>(R.id.search_overlay_mic)?.setOnClickListener { startVoiceSearch() }
    }

    private val voiceSearch = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        val said = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) {
            if (searchOverlay.visibility != View.VISIBLE) openSearchOverlay()
            searchOverlayInput.setText(said)
            searchOverlayInput.setSelection(said.length)
            RecentSearches.add(this, said)
        }
    }

    /** Google voice input; boxes without a speech service get a short message. */
    private fun startVoiceSearch() {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a show, film, team or channel")
        try { voiceSearch.launch(i) } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "Voice search isn't available on this box — install Google app / Google voice", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun renderRecentSearches() {
        val row = findViewById<LinearLayout?>(R.id.search_recent_row) ?: return
        val scroll = findViewById<View?>(R.id.search_recent_scroll) ?: return
        row.removeAllViews()
        val recent = RecentSearches.list(this)
        scroll.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        val dp = resources.displayMetrics.density
        for (q in recent) {
            row.addView(TextView(this).apply {
                text = q
                setTextColor(androidx.core.content.ContextCompat.getColor(this@EpgActivity, R.color.livetv_fg))
                textSize = 14f
                setPadding((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), (8 * dp).toInt())
                setBackgroundResource(R.drawable.channel_pill_bg)
                isFocusable = true
                isClickable = true
                setOnClickListener { searchOverlayInput.setText(q); searchOverlayInput.setSelection(q.length) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = (10 * dp).toInt() })
        }
    }

    /** The guide behind the search screen must never take the remote's highlight. */
    private fun guideFocusBlocked(blocked: Boolean) {
        val main = findViewById<View>(R.id.rail_home)?.parent?.parent as? ViewGroup ?: return
        main.descendantFocusability = if (blocked) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
    }

    private fun openSearchOverlay() {
        searchOverlay.visibility = View.VISIBLE
        guideFocusBlocked(true)
        renderRecentSearches()
        val last = RecentSearches.last(this)
        searchOverlayCount.text = ""
        searchOverlayEmpty.visibility = View.VISIBLE
        searchOverlayResults.visibility = View.GONE
        searchResultsAdapter.submit(emptyList())
        searchOverlayInput.setText(last)
        searchOverlayInput.setSelection(last.length)
        searchOverlayInput.requestFocus()
    }

    private fun closeSearchOverlay() {
        searchHandler.removeCallbacksAndMessages(null)
        searchJob?.cancel()
        searchOverlayInput.text?.toString()?.let { RecentSearches.add(this, it) }
        searchOverlay.visibility = View.GONE
        guideFocusBlocked(false)
        // Restore focus to the channels column.
        channelsList.post {
            channelsList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    /** Grouped search (On Now / Coming Up / Channels) over every channel and every
     *  cached programme — computed off the main thread so typing never stutters. */
    private var searchJob: Job? = null
    private val searchArtGate = kotlinx.coroutines.sync.Semaphore(4)

    private fun runSearch(query: String) {
        searchJob?.cancel()
        if (query.length < 2) {
            searchResultsAdapter.submit(emptyList())
            searchOverlayEmpty.text = "Start typing to search every channel and every programme."
            searchOverlayEmpty.visibility = View.VISIBLE
            searchOverlayResults.visibility = View.GONE
            searchOverlayCount.text = ""
            return
        }
        val channels = bundle.channels
        searchJob = lifecycleScope.launch(Dispatchers.Default) {
            val rows = tv.onnowtv.livetv.ui.SearchEngine.search(query, channels, epgCache)
            withContext(Dispatchers.Main) {
                if (searchOverlay.visibility != View.VISIBLE) return@withContext
                val hits = rows.count { it !is tv.onnowtv.livetv.ui.SearchRow.Header }
                if (hits == 0) {
                    searchResultsAdapter.submit(emptyList())
                    searchOverlayEmpty.text = "Nothing on the guide matches “$query”."
                    searchOverlayEmpty.visibility = View.VISIBLE
                    searchOverlayResults.visibility = View.GONE
                    searchOverlayCount.text = "0 RESULTS"
                } else {
                    searchResultsAdapter.submit(rows)
                    searchOverlayResults.scrollToPosition(0)
                    searchOverlayEmpty.visibility = View.GONE
                    searchOverlayResults.visibility = View.VISIBLE
                    searchOverlayCount.text = "${"%,d".format(hits)} RESULTS"
                }
            }
        }
    }

    private fun toggleSearchReminder(ch: Channel, p: Programme) {
        val key = "${ch.epgChannelId ?: ""}:${p.startMs}"
        val time = tv.onnowtv.livetv.data.Settings.timeFmt(this, withDay = true).format(java.util.Date(p.startMs))
        if (reminderSet.remove(key)) {
            persistRemoveReminder(key)
            android.widget.Toast.makeText(this, "Reminder removed: ${p.title}", android.widget.Toast.LENGTH_SHORT).show()
        } else {
            reminderSet.add(key)
            persistAddReminder(key, p, ch)
            android.widget.Toast.makeText(this, "Reminder set: ${p.title} · $time on ${ch.name}", android.widget.Toast.LENGTH_SHORT).show()
        }
        searchResultsAdapter.refresh(ch, p)
    }

    /** Cover art for a search card: TMDB art by title (cached), channel logo meanwhile. */
    private fun loadSearchArt(title: String, into: android.widget.ImageView, fallback: String?) {
        val key = title.trim().lowercase(Locale.UK)
        into.tag = key
        val cached = tmdbArtCache[key]
        if (!cached.isNullOrBlank()) { into.load(cached) { crossfade(true) }; return }
        if (!fallback.isNullOrBlank()) into.load(fallback) else into.setImageDrawable(null)
        if (cached != null) return
        lifecycleScope.launch(Dispatchers.IO) {
            val url = searchArtGate.withPermit {
                tmdbArtCache[key] ?: fetchTmdbBackdrop(title).also { tmdbArtCache[key] = it }
            }
            if (url.isNotBlank()) withContext(Dispatchers.Main) {
                if (into.tag == key) into.load(url) { crossfade(true); crossfade(200) }
            }
        }
    }

    override fun onBackPressed() {
        if (searchOverlay.visibility == View.VISIBLE) {
            closeSearchOverlay()
            return
        }
        // v2.16.11 — BACK inside PPV mode exits back to the normal
        // full-sidebar view instead of leaving the EPG entirely.
        // Users hit PPV to browse premium channels; BACK feels
        // like "return to the main channel picker".
        if (railFilter == "__ppv__") {
            railFilter = null
            currentCategoryId = "__whatson__"
            categoryAdapter.submit(visibleCategoriesForSidebar(), currentCategoryId)
            applyCategory()
            return
        }
        // v2.9.15 — In collection mode, just let `super.onBackPressed()`
        // pop this EpgActivity instance off the stack.  Since
        // EpgActivity is `singleTop`, the instance underneath
        // (LibraryActivity) is still alive and becomes the new top.
        //
        // Previously this branch did `startActivity(Library) +
        // finish()`, which combined with the old `singleTask`
        // launch mode meant the BOTTOM full-EPG instance got
        // cleared — so two presses of Back from collection dropped
        // the user out of the app entirely.  No special-case
        // needed any more.
        super.onBackPressed()
    }

    /* ───────── data helpers ─────────── */

    private fun applyCategory() {
        val sel = currentCategoryId
        // v2.14.16 — "WHAT'S ON LIVE" hub takes priority.  Show the
        // sport-icon filter row above the channel list and populate
        // channels from the sport classifier, not the raw bundle.
        if (sel == "__whatson__") {
            applyWhatsOnCategory()
            return
        } else {
            // Hide the sport filter row whenever we're NOT in the
            // hub so it doesn't leak into other categories.
            if (::whatsOnSportRow.isInitialized) {
                whatsOnSportRow.visibility = View.GONE
            }
            if (::whatsOnPill.isInitialized) whatsOnPill.isActivated = false
        }
        // For the Reminders virtual category we expand into a row
        // per reminded programme (NOT one per channel).  Each row
        // shows the programme title in the "NOW" slot and the
        // channel's actual name + start-time in the title slot, so
        // four different reminders on the same channel produce four
        // distinct rows.
        if (sel == "__reminders__") {
            val rows = buildReminderRows()
            currentChannelList = rows.map { it.first }
            currentReminderProgrammes = rows.associate { it.first.id to it.second }
            channelAdapter.submit(rows.map { it.first })
            if (rows.isNotEmpty()) {
                channelsList.post {
                    channelsList.scrollToPosition(0)
                    channelsList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            } else {
                guideAdapter.submit(emptyList())
                focusedChannel = null
            }
            return
        }
        // Coming out of Reminders → drop the synthetic overrides.
        currentReminderProgrammes = emptyMap()

        val channels: List<Channel> = when (sel) {
            "__all__", null -> bundle.channels
            "__favourites__" -> {
                val order = tv.onnowtv.livetv.data.Settings.favouritesOrder(this)
                bundle.channels.filter { favouriteSet.contains(it.id) }
                    .sortedBy { c -> order.indexOf(c.id).let { if (it < 0) Int.MAX_VALUE else it } }
            }
            "__recents__" -> emptyList()
            "__collection__" -> {
                // Preserve the user's add-order within the collection
                // by walking the collection's channelIds in order.
                val ids = currentCollection?.channelIds.orEmpty()
                val byId = bundle.channels.associateBy { it.id }
                ids.mapNotNull { byId[it] }
            }
            else -> bundle.channels.filter { it.categoryId == sel }.let { l ->
                if (tv.onnowtv.livetv.data.Settings.channelSort == "az") l.sortedBy { it.name.lowercase() } else l
            }
        }
        val visible = channels.take(500)
        currentChannelList = visible
        channelAdapter.submit(visible)
        // v2.16.11 — Show a "PPV" prefix on the count chip while
        // the sidebar is filtered to VIP categories.
        val chipLabel = if (railFilter == "__ppv__")
            "PPV · ${"%,d".format(visible.size)} CHANNELS"
        else
            "${"%,d".format(visible.size)} CHANNELS"
        channelCountChip.text = chipLabel
        categoryAdapter.setSelected(sel)

        // Pre-populate the hero + guide with the first channel so
        // the user doesn't have to manually highlight a row to see
        // anything — the screen feels alive from frame zero.
        val first = visible.firstOrNull()
        if (first != null) {
            focusedChannel = first
            updateHero(first)
            loadGuideForChannel(first)
        }
    }

    /* ═══════════ v2.14.16 — WHAT'S ON LIVE HUB ═══════════ */

    /** Wire the premium pill + sport-chip row.  Called once from
     *  onCreate after `setupAdapters` so the RecyclerView + shared
     *  focus behaviour is already in place. */
    private fun setupWhatsOnHub() {
        whatsOnAdapter = tv.onnowtv.livetv.ui.WhatsOnSportAdapter { key ->
            whatsOnActiveSport = if (key == "__all__") null else key
            whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
            paintWhatsOnChannels()
            // v2.16.25 — Do NOT steal focus away to channels on
            // chip select.  User: "if you click on a sport, the
            // focus should stay on that sport tile until you push
            // down".  channelsList still repaints; the user then
            // explicitly presses DOWN to hop into it.
        }
        whatsOnSportRow.layoutManager = LinearLayoutManager(
            this, LinearLayoutManager.HORIZONTAL, false,
        )
        whatsOnSportRow.adapter = whatsOnAdapter
        whatsOnSportRow.itemAnimator = null
        // v2.16.26 — STRICT horizontal isolation on the sport chip
        // row.  User rule: LEFT/RIGHT within row only, UP does
        // nothing, LEFT at the first chip STOPS (no jump to
        // sidebar / WhatsOn pill), RIGHT at the last chip STOPS
        // (no jump into channel list / guide column).
        containHorizontalKeyNav(
            whatsOnSportRow,
            swallowUp = true,
            swallowLeftAtStart = true,
        )

        // Initial count — silently populates the "0" pill before
        // the user has focussed anything.  Full recompute happens
        // inside [applyWhatsOnCategory] when the hub is opened.
        recomputeWhatsOnRows()
        whatsOnPillCount.text = (whatsOnRows.firstOrNull()?.count ?: 0).toString()

        findViewById<View>(R.id.sports_hub_btn)?.setOnClickListener {
            startActivity(Intent(this, SportsHubActivity::class.java))
        }
        findViewById<View>(R.id.sports_hub_btn)?.clipToOutline = true
        findViewById<View>(R.id.rail_catchup)?.setOnClickListener {
            startActivity(Intent(this, CatchUpActivity::class.java))
        }
        whatsOnPill.setOnClickListener {
            currentCategoryId = "__whatson__"
            whatsOnActiveSport = null
            applyCategory()
            // Land on the first sport category ("All Sport"); DOWN then enters the channels.
            whatsOnSportRow.scrollToPosition(0)
            whatsOnSportRow.post {
                whatsOnSportRow.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    ?: channelsList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }

        // v2.14.18 — Kick off eager disk-EPG prefetch so the WhatsOn
        // count doesn't trickle in as the user scrolls the middle
        // column.  Runs in parallel batches on Dispatchers.IO and
        // refreshes the pill/chip row after each batch.
        kickOffWhatsOnPrefetch()
    }

    /** Eager, boot-time disk-EPG prefetch feeding the WhatsOn hub.
     *
     *  Without this the hub was only counting channels whose EPG
     *  had already been lazy-loaded by scrolling the middle column
     *  — so it started at ~6 and crept toward 60 as the user
     *  scrolled.  Every channel that isn't already in `epgCache`
     *  gets its per-channel gz opened from disk in parallel
     *  batches, and the WhatsOn hub is refreshed with throttled,
     *  focus-preserving diffs while the scan runs. */
    private fun kickOffWhatsOnPrefetch() {
        if (whatsOnPrefetchStarted) return
        whatsOnPrefetchStarted = true

        val toLoad: List<String> = bundle.channels
            .mapNotNull { it.epgChannelId?.takeIf { s -> s.isNotBlank() } }
            .filter { !hasUpcoming(epgCache[it]) }
            .distinct()

        if (toLoad.isEmpty()) {
            // Bundle already had every channel's EPG — nothing to
            // load from disk.  Still kick off the sports network
            // prewarm so channels whose XMLTV data was under a
            // name that didn't match get filled from the backend
            // per-channel endpoint.
            whatsOnPillSublabel.text = "SPORTS · RIGHT NOW"
            kickOffSportsNetworkPrewarm()
            return
        }

        whatsOnPrefetchInFlight = true
        whatsOnPillSublabel.text = "SCANNING GUIDE…"

        // v2.16.2 — FLAWLESS-NAV loading.  The old loop ran the
        // full classifier scan + notifyDataSetChanged() on the MAIN
        // thread after every 40-channel batch (~350 batches!) which
        // dropped D-pad events and threw focus around until the
        // scan finished.  Now: bigger batches, the scan runs OFF
        // the main thread, UI pushes are throttled to one per
        // 1.2 s, and both adapters apply minimal diffs that never
        // disturb focus or scroll position.
        lifecycleScope.launch(Dispatchers.IO) {
            var lastUiPush = 0L
            val chunks = toLoad.chunked(150)
            chunks.forEachIndexed { idx, batch ->
                val jobs = batch.map { sid ->
                    async(Dispatchers.IO) {
                        val list = try {
                            tv.onnowtv.livetv.data.EpgCache
                                .loadChannel(applicationContext, sid)
                        } catch (_: Throwable) {
                            null
                        }
                        if (!list.isNullOrEmpty()) {
                            epgCache[sid] = list
                        }
                        // v2.16.34 — Do NOT flag `epgKnownEmpty` here.
                        // An empty disk cache means the XMLTV preload
                        // hasn't populated this channel yet (or never
                        // will) — it does NOT mean the provider has
                        // no EPG for it.  If we set the flag here,
                        // `lazyFetchForChannel` short-circuits the
                        // backend fallback and the channel gets stuck
                        // showing "NO GUIDE DATA" forever.  Let the
                        // network path be the sole authority on the
                        // "known empty" verdict.
                    }
                }
                jobs.awaitAll()
                val isLast = idx == chunks.lastIndex
                val nowMs = System.currentTimeMillis()
                if (!isLast && nowMs - lastUiPush < 1_200L) return@forEachIndexed
                lastUiPush = nowMs
                // Heavy classifier scan on the IO thread — main
                // thread only receives the finished result.
                val (rows, byBucket) = computeWhatsOnRows()
                withContext(Dispatchers.Main) {
                    whatsOnRows = rows
                    whatsOnChannelsByBucket = byBucket
                    val n = rows.firstOrNull()?.count ?: 0
                    whatsOnPillCount.text = n.toString()
                    whatsOnPillSublabel.text = "SCANNING GUIDE · $n LIVE"
                    if (currentCategoryId == "__whatson__") {
                        whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
                        paintWhatsOnChannelsIncremental()
                    }
                    // v2.16.36 — Refresh every visible channel row so
                    // the NOW-PLAYING pills that were painted BEFORE
                    // the disk prefetch finished (i.e. the rows on
                    // screen at activity-open) rebind against the
                    // now-populated `epgCache`.  Without this the
                    // user MUST scroll for the pills to redraw —
                    // exactly the "load-only-on-click" symptom the
                    // user was complaining about, just via bind-
                    // recycle instead of an explicit click.
                    channelAdapter.notifyDataSetChanged()
                }
            }
            withContext(Dispatchers.Main) {
                whatsOnPrefetchInFlight = false
                whatsOnPillSublabel.text = "SPORTS · RIGHT NOW"
                if (currentCategoryId == "__whatson__") {
                    paintWhatsOnChannelsIncremental()
                }
                // Final catch-all rebind once the entire disk-cache
                // pass has settled — safeguard for channels whose
                // pill state was still stale after the throttled
                // per-batch refreshes.
                channelAdapter.notifyDataSetChanged()
            }
            // Once the disk-EPG pass is done, chain the network
            // prewarm for sports channels missing EPG.  This is
            // what fills in the gaps for provider variants whose
            // name didn't match XMLTV (e.g. "SKY SPORTS RACING
            // FHD 50fps") — their disk file doesn't exist so
            // `epgCache` stays empty until a network fetch runs.
            kickOffSportsNetworkPrewarm()
        }
    }

    /** v2.16.37 — Bulk EPG hydrate for the WhatsOn hub.
     *
     *  Fetches an 8 h EPG window from the backend's dedicated
     *  `/instant-bundle/epg-only?window_hours=8` endpoint (~1-2 MB
     *  gzip, ~5 MB decompressed) and merges every returned bucket
     *  into `epgCache`.  This fills in the channels that the disk-
     *  cache hydrate missed — chiefly the quality-suffix variants
     *  ("SKY SPORTS RACING FHD 50fps", "SKY SPORTS ACTION HEVC HB
     *  1080p", etc.) whose normalised name didn't match any XMLTV
     *  display-name and therefore never got a per-channel gz
     *  written by the XMLTV parse.  ONE network round-trip
     *  populates hundreds of channels — vastly cheaper than the
     *  old per-channel prewarm which needed 500+ requests. */
    private fun kickOffSportsNetworkPrewarm() {
        if (sportsNetworkPrewarmStarted) return
        sportsNetworkPrewarmStarted = true

        // Any channel whose epgChannelId isn't already covered by
        // the in-memory cache is a candidate for the bulk fill.
        val wantedSids: Set<String> = bundle.channels
            .mapNotNull { it.epgChannelId?.takeIf { s -> s.isNotBlank() } }
            .filter { epgCache[it]?.isNotEmpty() != true }
            .toHashSet()
        if (wantedSids.isEmpty()) return

        android.util.Log.i(
            "EpgActivity",
            "sports network prewarm: ${wantedSids.size} channels missing EPG — pulling epg-only 8 h window",
        )

        lifecycleScope.launch(Dispatchers.IO) {
            val t0 = System.currentTimeMillis()
            // Disk first: the launch only pre-loads the first channels, the rest are on disk.
            val fromDisk = try {
                tv.onnowtv.livetv.data.EpgCache.loadAllChannels(applicationContext, wantedSids)
            } catch (_: Throwable) { emptyMap() }
            for ((sid, progs) in fromDisk) epgCache[sid] = progs
            val stillMissing = wantedSids - fromDisk.keys
            val fetched = if (stillMissing.isEmpty()) emptyMap() else try {
                XtreamRepository.fetchEpgOnlyMap(
                    windowHours = 8,
                    keepIds = stillMissing,
                )
            } catch (t: Throwable) {
                android.util.Log.w("EpgActivity", "epg-only prewarm failed: ${t.message}")
                emptyMap()
            }
            if (fetched.isEmpty() && fromDisk.isEmpty()) return@launch
            // Merge into the in-memory cache and persist each
            // channel's programmes to disk so subsequent boots
            // pick them up from the fast local hydrate.
            for ((sid, progs) in fetched) {
                epgCache[sid] = progs
                try {
                    tv.onnowtv.livetv.data.EpgCache
                        .mergeChannel(applicationContext, sid, progs)
                } catch (_: Throwable) { /* best-effort */ }
            }
            android.util.Log.i(
                "EpgActivity",
                "sports network prewarm: merged ${fetched.size} channels in ${System.currentTimeMillis() - t0} ms",
            )
            // One classifier scan + hub refresh at the end.
            val (rows, byBucket) = computeWhatsOnRows()
            withContext(Dispatchers.Main) {
                whatsOnRows = rows
                whatsOnChannelsByBucket = byBucket
                if (::whatsOnPillCount.isInitialized) {
                    whatsOnPillCount.text = (rows.firstOrNull()?.count ?: 0).toString()
                }
                if (currentCategoryId == "__whatson__") {
                    whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
                    paintWhatsOnChannelsIncremental()
                }
                channelAdapter.notifyDataSetChanged()
                android.util.Log.i(
                    "EpgActivity",
                    "sports network prewarm: DONE (${rows.firstOrNull()?.count ?: 0} live sports channels)",
                )
            }
        }
    }

    /** Infinite pulse on the LIVE dot — fades between 100% and 45%
     *  alpha with a 1 200 ms period.  Attached to the dot's own
     *  ViewPropertyAnimator so it survives config changes. */
    private fun startWhatsOnPulse() {
        val dot = whatsOnPillDot
        val step = object : Runnable {
            var fadeOut = true
            override fun run() {
                val target = if (fadeOut) 0.45f else 1f
                dot.animate().alpha(target).setDuration(600L).start()
                fadeOut = !fadeOut
                dot.postDelayed(this, 600L)
            }
        }
        dot.post(step)
    }

    /** Populate the hub view: build the sport-bucket rows, submit
     *  them into the horizontal chip row, and paint the channel
     *  list from whichever bucket is active. */
    private fun applyWhatsOnCategory() {
        recomputeWhatsOnRows()
        whatsOnSportRow.visibility = View.VISIBLE
        whatsOnPill.isActivated = true
        categoryAdapter.setSelected("__whatson__")
        currentReminderProgrammes = emptyMap()

        whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
        paintWhatsOnChannels()


        whatsOnPillCount.text = (whatsOnRows.firstOrNull()?.count ?: 0).toString()
    }

    /** The channel list for the currently-selected sport bucket
     *  (or the de-duped union across all buckets for "ALL"). */
    private fun whatsOnVisibleChannels(): List<Channel> =
        if (whatsOnActiveSport == null) {
            val seen = LinkedHashSet<String>()
            val merged = mutableListOf<Channel>()
            for ((_, list) in whatsOnChannelsByBucket) {
                for (ch in list) {
                    if (seen.add(ch.id)) merged.add(ch)
                }
            }
            merged
        } else {
            whatsOnChannelsByBucket[whatsOnActiveSport] ?: emptyList()
        }

    /** Filter + submit the channel list for the currently-selected
     *  sport bucket (or "ALL" when [whatsOnActiveSport] is null).
     *  FULL repaint — used on explicit user actions (opening the
     *  hub, picking a chip). */
    private fun paintWhatsOnChannels() {
        if (sportsMetadataJob?.isActive != true) sportsMetadataJob = lifecycleScope.launch {
            tv.onnowtv.livetv.data.SportsEventMetadata.refresh()
            if (currentCategoryId == "__whatson__") {
                val visible = currentChannelList.toList()
                withContext(Dispatchers.Default) { visible.forEach { ch -> liveProgrammeOf(ch)?.let { tv.onnowtv.livetv.data.SportsEventMetadata.match(it) } } }
                if (currentCategoryId == "__whatson__") visible.forEach { channelAdapter.refreshChannel(it.id) }
            }
        }
        val visible = whatsOnVisibleChannels()
        currentChannelList = visible
        channelAdapter.submit(visible)
        paintWhatsOnCountChip(visible.size)

        val first = visible.firstOrNull()
        if (first != null) {
            focusedChannel = first
            updateHero(first)
            loadGuideForChannel(first)
        } else {
            focusedChannel = null
            guideAdapter.submit(emptyList())
        }
    }

    /** v2.16.2 — BACKGROUND repaint used while the boot prefetch /
     *  30-s ticker streams new data in.  Applies a minimal diff so
     *  the user's focus + scroll position are never disturbed, and
     *  only seeds the hero when nothing was showing yet. */
    private fun paintWhatsOnChannelsIncremental() {
        val visible = whatsOnVisibleChannels()
        currentChannelList = visible
        channelAdapter.submitDiffed(visible)
        paintWhatsOnCountChip(visible.size)

        if (focusedChannel == null && visible.isNotEmpty()) {
            val first = visible.first()
            focusedChannel = first
            updateHero(first)
            loadGuideForChannel(first)
        }
    }

    private fun paintWhatsOnCountChip(count: Int) {
        channelCountChip.text = when {
            count == 0 && whatsOnPrefetchInFlight -> "SCANNING…"
            else -> "${"%,d".format(count)} LIVE"
        }
    }

    /** Scan the bundle for channels whose NOW programme classifies
     *  into a sport bucket.  Rebuilds both the chip rows and the
     *  bucket→channels map.  Cheap enough to run every 30 s from
     *  the clock ticker (~5k EPG hits, contains-only matches).
     *
     *  v2.14.19 — STRICT XMLTV `<live/>` gate.  A programme MUST
     *  carry the XMLTV live tag to be considered — keyword-only
     *  matching caught replays / highlights / previews and the
     *  hub blew up to 300+ channels.  Now we trust the provider's
     *  authoritative signal and only classify programmes that
     *  actually said "I am live". */
    private fun recomputeWhatsOnRows() {
        val (rows, byBucket) = computeWhatsOnRows()
        whatsOnRows = rows
        whatsOnChannelsByBucket = byBucket
    }

    /** Pure scan — SAFE TO CALL FROM ANY THREAD (bundle.channels is
     *  immutable, epgCache is a ConcurrentHashMap).  Returns the
     *  chip rows + bucket→channels map without touching fields so
     *  background refreshes can compute off-main and hand the
     *  finished result to the UI thread. */
    private fun computeWhatsOnRows(): Pair<List<tv.onnowtv.livetv.ui.WhatsOnSportAdapter.Row>, Map<String, List<Channel>>> {
        val now = System.currentTimeMillis()
        val byBucket = LinkedHashMap<String, MutableList<Channel>>()

        for (ch in bundle.channels) {
            val sid = ch.epgChannelId ?: continue
            val progs = epgCache[sid] ?: continue
            val current = progs.firstOrNull { it.isLiveAt(now) } ?: continue
            // v2.14.20 — The strict XMLTV `<live/>`-only gate made
            // the hub PERMANENTLY EMPTY: this provider's feed
            // carries zero <live/> tags (verified across the full
            // 416k-programme xmltv.php download).  Gate is now:
            // explicit XMLTV tag (kept for providers that do ship
            // it) OR the standalone word "Live" in the title —
            // which is how THIS provider marks live events
            // ("Live Tennis: ATP…", "Live NASCAR").  Keyword-only
            // sports matches with no live marker stay excluded, so
            // the hub doesn't balloon back to 300+ channels.
            // Now assign a bucket by title first, falling back to
            // channel name for cases like "Ireland vs Italy" on
            // Sky Sports Rugby where the title itself doesn't
            // mention rugby.  Channel-name fallback is safe once
            // the live gate above has cleared.
            val bucket = tv.onnowtv.livetv.data.LiveSportsClassifier
                .liveBucket(current, ch.name, now) ?: continue
            byBucket.getOrPut(bucket) { mutableListOf() }.add(ch)
        }

        // Build rows in the classifier's display order so the row
        // always reads Football → F1 → … even if buckets appear /
        // vanish between refreshes.
        val rows = mutableListOf<tv.onnowtv.livetv.ui.WhatsOnSportAdapter.Row>()
        rows.add(
            tv.onnowtv.livetv.ui.WhatsOnSportAdapter.Row(
                id = null,
                label = "All Sport",
                count = byBucket.values.sumOf { it.size },
            ),
        )
        for (id in tv.onnowtv.livetv.data.LiveSportsClassifier.DISPLAY_ORDER) {
            val list = byBucket[id] ?: continue
            if (list.isEmpty()) continue
            rows.add(
                tv.onnowtv.livetv.ui.WhatsOnSportAdapter.Row(
                    id = id,
                    label = tv.onnowtv.livetv.data.LiveSportsClassifier.labelOf(id),
                    count = list.size,
                ),
            )
        }
        return rows to byBucket
    }



    private fun liveProgrammeOf(ch: Channel): Programme? {
        // When the Reminders virtual category is showing, the
        // middle column holds SYNTHETIC channels — one per stored
        // reminder.  In that case "now playing" is the reminded
        // programme itself, regardless of wall-clock time.
        val reminder = currentReminderProgrammes[ch.id]
        if (reminder != null) {
            return Programme(
                title = reminder.title,
                description = null,
                startMs = reminder.startMs,
                stopMs = reminder.stopMs,
            )
        }
        val sid = ch.epgChannelId ?: return null
        val list = epgCache[sid] ?: return null
        val n = System.currentTimeMillis()
        return list.firstOrNull { it.isLiveAt(n) }
    }

    /**
     * Build the synthetic-channel list used by the Reminders
     * virtual category.  One row per stored reminder, sorted by
     * start time (soonest first).  Returns pairs of
     *  (synthetic Channel for the pill, original Reminder for routing).
     */
    private fun buildReminderRows(): List<Pair<Channel, ReminderStore.Reminder>> {
        val store = ReminderStore.load(this).values
            .sortedBy { it.startMs }
        return store.mapNotNull { r ->
            val realChannel = bundle.channels.firstOrNull { it.id == r.channelId }
                ?: return@mapNotNull null
            val synthId = "reminder:${r.key}"
            val timeLabel = formatTime(r.startMs)
            val syntheticName = "${realChannel.name}  ·  $timeLabel"
            val synthChannel = realChannel.copy(
                id = synthId,
                name = syntheticName,
                // streamUrl / logoUrl / lcn inherited from the real
                // channel so the player + pill render correctly.
            )
            synthChannel to r
        }
    }

    private fun updateHero(ch: Channel) {
        heroChannelName.text = ch.name
        heroEyebrow.text = ch.lcn?.let { "CH $it" } ?: "LIVE TV"
        val now = liveProgrammeOf(ch)
        if (now != null) {
            heroNowTime.text = formatTime(now.startMs)
            heroNowTitle.text = now.title
            heroSynopsis.text = now.description ?: ""
            val pct = computeProgress(now)
            heroProgress.post {
                val parent = heroProgress.parent as? View ?: return@post
                val lp = heroProgress.layoutParams
                lp.width = (parent.width * pct).toInt().coerceAtLeast(0)
                heroProgress.layoutParams = lp
            }
            val next = upcomingProgrammeOf(ch, now)
            heroUpNext.text = next?.let {
                "UP NEXT · ${formatTime(it.startMs)} · ${it.title}"
            } ?: ""
            loadHeroBackdrop(now.title, ch)
        } else {
            heroNowTime.text = ""
            heroNowTitle.text = "Loading guide…"
            heroSynopsis.text = ""
            heroProgress.post {
                val lp = heroProgress.layoutParams
                lp.width = 0
                heroProgress.layoutParams = lp
            }
            heroUpNext.text = ""
            // No programme → channel logo fallback only.
            if (!ch.logoUrl.isNullOrBlank()) {
                heroBackdrop.load(ch.logoUrl)
                // Mirror the same fallback art into the idle preview
                // thumbnail (only matters before the user has tapped
                // OK to start playback).
                if (previewThumbnail.visibility == View.VISIBLE) {
                    previewThumbnail.load(ch.logoUrl)
                }
            }
        }
        // GUIDE · channel sub-header
        guideChannelHeader.text = "GUIDE · ${ch.name.uppercase(Locale.UK)}"
    }

    private fun upcomingProgrammeOf(ch: Channel, now: Programme): Programme? {
        val sid = ch.epgChannelId ?: return null
        val list = epgCache[sid] ?: return null
        return list.firstOrNull { it.startMs > now.startMs }
    }

    /**
     * Fetch a TMDB backdrop for the currently-airing programme.
     * Cached client-side so repeated focus changes don't re-hit the
     * backend.  Falls back to the channel logo if TMDB has nothing
     * for the title.
     */
    private fun loadHeroBackdrop(title: String, ch: Channel) {
        val key = title.trim().lowercase(Locale.UK)
        val cached = tmdbArtCache[key]
        if (cached != null) {
            if (cached.isNotBlank()) {
                heroBackdrop.load(cached) { crossfade(true); crossfade(220) }
                paintPreviewThumb(cached)
            } else if (!ch.logoUrl.isNullOrBlank()) {
                heroBackdrop.load(ch.logoUrl)
                paintPreviewThumb(ch.logoUrl)
            }
            return
        }
        // Optimistically show channel logo while waiting.
        if (!ch.logoUrl.isNullOrBlank()) {
            heroBackdrop.load(ch.logoUrl)
            paintPreviewThumb(ch.logoUrl)
        }

        artJob?.cancel()
        artJob = lifecycleScope.launch(Dispatchers.IO) {
            val backdrop = fetchTmdbBackdrop(title)
            tmdbArtCache[key] = backdrop
            if (backdrop.isNotBlank() && focusedChannel?.id == ch.id) {
                withContext(Dispatchers.Main) {
                    heroBackdrop.load(backdrop) {
                        crossfade(true); crossfade(220)
                    }
                    paintPreviewThumb(backdrop)
                }
            }
        }
    }

    /** Update the idle-state preview thumbnail.  No-op once the user
     *  has tapped OK and the live PlayerView has taken over. */
    private fun paintPreviewThumb(url: String?) {
        if (url.isNullOrBlank()) return
        if (previewThumbnail.visibility != View.VISIBLE) return
        previewThumbnail.load(url) { crossfade(true); crossfade(220) }
    }

    private fun fetchTmdbBackdrop(title: String): String {
        return try {
            val url = URL(
                XtreamRepository.BACKEND_BASE.trimEnd('/') +
                "/api/epg/art?title=" + URLEncoder.encode(title, "UTF-8")
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return ""
                val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val obj = JSONObject(text)
                obj.optString("backdrop").ifBlank { obj.optString("poster") }
            } finally {
                conn.disconnect()
            }
        } catch (t: Throwable) {
            Log.w("EpgActivity", "tmdb art failed: ${t.message}")
            ""
        }
    }

    /**
     * Lazy-fetch EPG for a visible channel pill that has no
     * cached programme list yet.  Triggered from
     * `ChannelPillAdapter.onBound` so the channel pill's NOW
     * title + progress bar populate even when the user hasn't
     * highlighted that pill yet.  Idempotent via
     * `pendingEpgFetch` so identical rebinds don't double-fetch.
     *
     * v2.10.15 — DISK-FIRST: every channel's full 3-day EPG was
     * streamed to disk per-channel during MainActivity's XMLTV
     * preload, so the lazy path now opens the per-channel file
     * (~5 ms read) before considering the network fallback.  Only
     * channels that were genuinely absent from the XMLTV hit the
     * provider's `get_short_epg` endpoint.
     */
    private fun lazyFetchForChannel(ch: Channel) {
        val sid = ch.epgChannelId ?: return
        if (sid.isBlank()) return
        if (hasUpcoming(epgCache[sid])) return
        if (epgKnownEmpty.contains(sid)) return  // already tried, nothing there
        if (!pendingEpgFetch.add(sid)) return
        lifecycleScope.launch(Dispatchers.IO) {
            // 1) DISK CACHE — populated by the XMLTV preload.
            val fromDisk = try {
                tv.onnowtv.livetv.data.EpgCache
                    .loadChannel(applicationContext, sid)
            } catch (_: Throwable) {
                null
            }
            if (!fromDisk.isNullOrEmpty()) {
                epgCache[sid] = fromDisk
                pendingEpgFetch.remove(sid)
                channelsList.post { channelAdapter.refreshChannel(ch.id) }
                if (focusedChannel?.id == ch.id) {
                    guideList.post {
                        guideAdapter.submit(fromDisk)
                        focusedChannel?.let { updateHero(it) }
                    }
                }
                return@launch
            }

            // 2) NETWORK fallback — channels genuinely absent from
            //    the XMLTV (exotic regions, providers that don't
            //    publish those ids).  Saves to disk on success so
            //    the next cold boot hits the disk-first branch.
            val fetched = try {
                XtreamRepository.fetchEpgForChannel(sid, ctx = applicationContext)
            } catch (_: Throwable) {
                emptyList()
            }
            if (fetched.isNotEmpty()) {
                epgCache[sid] = fetched
                tv.onnowtv.livetv.data.EpgCache
                    .mergeChannel(applicationContext, sid, fetched)
            } else {
                epgKnownEmpty.add(sid)
            }
            pendingEpgFetch.remove(sid)
            channelsList.post { channelAdapter.refreshChannel(ch.id) }
            if (fetched.isNotEmpty() && focusedChannel?.id == ch.id) {
                guideList.post {
                    guideAdapter.submit(fetched)
                    focusedChannel?.let { updateHero(it) }
                }
            }
        }
    }

    private fun loadGuideForChannel(ch: Channel) {
        val sid = ch.epgChannelId ?: return
        val cached = epgCache[sid]
        if (hasUpcoming(cached)) {
            guideAdapter.submit(cached!!)
        } else {
            guideAdapter.submit(emptyList())
            lifecycleScope.launch(Dispatchers.IO) {
                // Disk first: the background refresh may already hold a newer guide than memory.
                val fetched = tv.onnowtv.livetv.data.EpgCache.loadChannel(applicationContext, sid)
                    ?.takeIf { hasUpcoming(it) }
                    ?: XtreamRepository.fetchEpgForChannel(sid, ctx = applicationContext)
                if (fetched.isNotEmpty()) {
                    epgCache[sid] = fetched
                    // v2.9.12 — Persist (see lazyFetchForChannel).
                    tv.onnowtv.livetv.data.EpgCache
                        .mergeChannel(applicationContext, sid, fetched)
                    guideList.post {
                        if (focusedChannel?.epgChannelId == sid) {
                            guideAdapter.submit(fetched)
                            focusedChannel?.let { updateHero(it) }
                            channelAdapter.notifyDataSetChanged()
                        }
                    }
                }
            }
        }
    }

    /**
     * Two-tap channel activation:
     *
     *   1st OK  →  start (or swap to) the channel in the in-hero
     *              preview window — full audio, no chrome.
     *   2nd OK  →  shrink it OUT of the hero and into the full
     *              ExoPlayer activity, **without re-buffering** —
     *              the surface just changes, the stream continues.
     *
     * Mirrors the React Vesper behaviour the user demoed in the
     * screenshot.  See [LivePreviewSession] for the shared-player
     * plumbing.
     */
    private fun launchPlayer(ch: Channel) {
        // Synthetic Reminders rows → real underlying channel.
        val effective = if (ch.id.startsWith("reminder:")) {
            val r = currentReminderProgrammes[ch.id]
            r?.let { bundle.channels.firstOrNull { it.id == r.channelId } } ?: return
        } else ch

        // v2.15.0 — WhatsOn hub: live sport programmes offer a
        // "Live Stats" split-screen mode before playing.
        if (currentCategoryId == "__whatson__" && maybeOfferLiveStats(effective)) return

        val alreadyPreviewing = LivePreviewSession.currentChannel?.id == effective.id
        if (!alreadyPreviewing) {
            // First tap on a new channel — start preview.
            startPreview(effective)
            return
        }
        // Second tap (same channel still in preview) — go full-screen,
        // re-using the very same ExoPlayer instance.
        openFullscreen(effective)
    }

    /** Sport buckets the Live Stats Match Centre can serve — must
     *  stay in sync with `SPORTS` in `backend/livestats.py`. */
    private val statsSports = setOf(
        "soccer", "afl", "nba", "nhl", "mlb", "rugby", "nrl", "nfl", "f1", "mma",
        "cricket", "tennis",
    )

    /**
     * v2.15.0 — When the WhatsOn hub is active and [ch]'s current
     * programme is a live sport we can pull stats for, offer the
     * choice of the split-screen Match Centre or plain fullscreen.
     * Returns `true` when the dialog was shown (caller must stop).
     */
    private fun maybeOfferLiveStats(ch: Channel): Boolean {
        val prog = liveProgrammeOf(ch) ?: return false
        if (!prog.live &&
            !tv.onnowtv.livetv.data.LiveSportsClassifier.hasLiveWord(prog.title)
        ) return false
        val bucket = tv.onnowtv.livetv.data.LiveSportsClassifier
            .classify(prog.title, ch.name) ?: return false
        if (bucket !in statsSports) return false
        val cleanTitle = prog.title.replace("\u1D38\u1DA6\u1D5B\u1D49", "").trim()
        tv.onnowtv.livetv.ui.ActionSheetDialog(this)
            .title(cleanTitle)
            .subtitle(
                "This match is live · " +
                    tv.onnowtv.livetv.data.LiveSportsClassifier.labelOf(bucket),
            )
            .item("Watch with Live Stats", icon = "▦") {
                openLiveStats(ch, cleanTitle, bucket)
            }
            .item("Watch Fullscreen", icon = "▶") {
                startPreview(ch)
                openFullscreen(ch)
            }
            .show()
        return true
    }

    /** Launch the split-screen Live Stats Match Centre for [ch]. */
    private fun openLiveStats(ch: Channel, programmeTitle: String, sport: String) {
        if (LivePreviewSession.currentChannel?.id != ch.id) {
            LivePreviewSession.setChannel(this, ch)
        }
        LivePreviewSession.detachWithoutRelease(previewPlayerView)
        // Queue mirrors the visible WhatsOn list so a later hop to
        // fullscreen zaps within the live-sports neighbourhood.
        PlaybackQueue.setQueue(
            currentChannelList.ifEmpty { bundle.channels },
            ch.id,
        )
        startActivity(
            Intent(this, StatsPlayerActivity::class.java).apply {
                putExtra(StatsPlayerActivity.EXTRA_CHANNEL_ID, ch.id)
                putExtra(StatsPlayerActivity.EXTRA_URL, ch.streamUrl)
                putExtra(StatsPlayerActivity.EXTRA_CHANNEL_NAME, ch.name)
                putExtra(StatsPlayerActivity.EXTRA_PROGRAMME_TITLE, programmeTitle)
                putExtra(StatsPlayerActivity.EXTRA_SPORT, sport)
            },
        )
    }

    /** Swap the in-hero preview to [ch] (no full-screen). */
    private var lastPreviewChannel: Channel? = null
    private fun startPreview(ch: Channel) {
        lastPreviewChannel = ch
        // Hide the idle TMDB-art placeholder and reveal the player.
        previewThumbnail.visibility = View.GONE
        previewThumbFade.visibility = View.GONE
        previewIdleHint.visibility = View.GONE
        previewPlayerView.visibility = View.VISIBLE
        previewLiveBadge.visibility = View.VISIBLE
        previewMiniBar.visibility = View.VISIBLE
        // Show the orbital loader immediately — first frame is at
        // least a couple of seconds away.  The Player.Listener
        // installed below hides it when STATE_READY fires.
        previewBufferLoader.visibility = View.VISIBLE
        LivePreviewSession.setChannel(this, ch)
        LivePreviewSession.attachTo(previewPlayerView)
        // The preview may have been GONE until a moment ago — its TextureView gets a live
        // SurfaceTexture only after the next layout pass, so bind again once it exists.
        if (!previewPlayerView.isLaidOut || previewPlayerView.width == 0) {
            previewPlayerView.doOnLayout { LivePreviewSession.attachTo(previewPlayerView) }
        }
        attachPreviewBufferListenerOnce()
        focusedChannel = ch
        updateHero(ch)
        loadGuideForChannel(ch)
    }

    /** Player state listener — toggles the preview orbital loader.
     *  Installed lazily the first time startPreview() runs and
     *  re-installed whenever the underlying ExoPlayer instance
     *  changes (e.g. after backgrounding + foregrounding). */
    private var previewListenerOwner: androidx.media3.common.Player? = null
    private val previewBufferListener = object : androidx.media3.common.Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                androidx.media3.common.Player.STATE_READY,
                androidx.media3.common.Player.STATE_ENDED,
                androidx.media3.common.Player.STATE_IDLE -> {
                    previewBufferLoader.visibility = View.GONE
                }
                androidx.media3.common.Player.STATE_BUFFERING -> {
                    previewBufferLoader.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun attachPreviewBufferListenerOnce() {
        val current = LivePreviewSession.getOrCreate(this)
        if (previewListenerOwner === current) return
        // Player instance rotated — clean up the old binding first.
        previewListenerOwner?.removeListener(previewBufferListener)
        current.addListener(previewBufferListener)
        previewListenerOwner = current
    }

    /** Push [ch] into [PlayerActivity] using the same shared player. */
    private fun openFullscreen(ch: Channel) {
        // Make sure the shared player is on the right channel before
        // launching — covers the case where the rail fullscreen
        // button was pressed before the user ever tapped a tile.
        if (LivePreviewSession.currentChannel?.id != ch.id) {
            LivePreviewSession.setChannel(this, ch)
        }
        // Don't detach the preview here: PlayerActivity switches the surface over in one step
        // (detaching first left the decoder with no surface → re-buffer on expand).

        // Hand the player the same channel list that's currently
        // showing in the middle column so D-pad UP/DOWN inside the
        // player zaps within the active category instead of the
        // raw full bundle.  If the launching channel isn't in the
        // visible list (e.g. opened via search), fall back to that
        // channel's own category siblings so the player's up/down
        // still wraps a sensible neighbourhood.
        val sel = currentCategoryId
        val byCategory: List<Channel> = when (sel) {
            "__all__", null -> bundle.channels
            "__favourites__" -> bundle.channels.filter { favouriteSet.contains(it.id) }
            "__recents__" -> emptyList()
            "__whatson__" -> currentChannelList  // filtered sport list
            "__reminders__" -> {
                // Player should zap through reminder-channels, not
                // synthetic rows.
                val sidsWithReminders = reminderSet
                    .mapNotNull { it.substringBefore(':', "").takeIf { s -> s.isNotBlank() } }
                    .toSet()
                bundle.channels.filter { (it.epgChannelId ?: "") in sidsWithReminders }
            }
            else -> bundle.channels.filter { it.categoryId == sel }
        }
        val visibleList: List<Channel> = when {
            byCategory.any { it.id == ch.id } -> byCategory
            ch.categoryId != null -> bundle.channels.filter { it.categoryId == ch.categoryId }
                .ifEmpty { bundle.channels }
            else -> bundle.channels
        }

        PlaybackQueue.setQueue(visibleList, ch.id)

        // The translucent grow-to-fullscreen overlay goes black on Fire TV / Shield (the EPG surface is torn down
        // under the overlay) — only the HK1 keeps it; every other box opens the opaque player directly.
        val grow = tv.onnowtv.livetv.data.PlayerPrefs.getBackend(this) == tv.onnowtv.livetv.data.PlayerPrefs.Backend.EXO
        if (grow) {
            // TiviMate-style: the preview window itself grows to full screen — same picture
            // surface, nothing re-buffers. The controls open as a see-through layer on top.
            if (previewPlayerView.visibility != View.VISIBLE) startPreview(ch)
            previewBufferLoader.visibility = View.GONE
            previewLiveBadge.visibility = View.GONE
            previewMiniBar.visibility = View.GONE
            previewGrow.grow()
            LivePreviewSession.setFullscreenHost(previewPlayerView)
        }
        val intent = Intent(this, if (grow) LiveOverlayActivity::class.java else PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_URL, ch.streamUrl)
            putExtra(PlayerActivity.EXTRA_TITLE, ch.name)
            putExtra(PlayerActivity.EXTRA_CHANNEL_ID, ch.id)
            putExtra(PlayerActivity.EXTRA_USE_SHARED_PLAYER, true)
            val live = liveProgrammeOf(ch)
            putExtra(PlayerActivity.EXTRA_SUBTITLE, live?.title ?: "")
        }
        startActivity(intent)
        @Suppress("DEPRECATION")
        if (grow) overridePendingTransition(0, 0)
    }

    private fun computeProgress(p: Programme): Float {
        val now = System.currentTimeMillis()
        if (now <= p.startMs) return 0f
        if (now >= p.stopMs) return 1f
        val span = (p.stopMs - p.startMs).coerceAtLeast(1L)
        return ((now - p.startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }

    private fun formatTime(ms: Long): String =
        clockFmt.format(Date(ms)).uppercase(Locale.UK)

    private fun startClock() {
        val tick = object : Runnable {
            override fun run() {
                val nowStr = clockFmt.format(Date()).uppercase(Locale.UK)
                clock.text = nowStr
                // Right-column heading is now:
                //   COMING UP NEXT
                //   TODAY · 12 FEB · 4:32 PM
                guideToday.text = "COMING UP NEXT"
                guideClock.text = "TODAY · ${dateFmt.format(Date()).uppercase(Locale.UK)} · $nowStr"
                focusedChannel?.let { updateHero(it) }
                // v2.16.2 — Keep the "WHAT'S ON LIVE" pill count +
                // chip row honest as programmes turn over.  The
                // classifier scan now runs OFF the main thread and
                // the result lands as a focus-preserving diff, so
                // the 30-s tick can never stutter D-pad navigation.
                // Skipped while the boot prefetch is running — that
                // path already refreshes the hub as batches land.
                if (::whatsOnPillCount.isInitialized && !whatsOnPrefetchInFlight) {
                    lifecycleScope.launch(Dispatchers.Default) {
                        val (rows, byBucket) = computeWhatsOnRows()
                        withContext(Dispatchers.Main) {
                            whatsOnRows = rows
                            whatsOnChannelsByBucket = byBucket
                            whatsOnPillCount.text = (rows.firstOrNull()?.count ?: 0).toString()
                            if (currentCategoryId == "__whatson__") {
                                // If the previously-selected sport just
                                // emptied out, silently fall back to ALL
                                // so the middle column doesn't go blank.
                                if (whatsOnActiveSport != null &&
                                    byBucket[whatsOnActiveSport].isNullOrEmpty()
                                ) {
                                    whatsOnActiveSport = null
                                }
                                whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
                                paintWhatsOnChannelsIncremental()
                            }
                        }
                    }
                }
                clockHandler.postDelayed(this, 30_000L)
            }
        }
        clockHandler.post(tick)
    }

    /**
     * Channel long-press menu — replaces the old "toggle favourite"
     * shortcut with the brand-styled [ActionSheetDialog] that
     * offers:
     *   • Add/Remove Favourite
     *   • Add to Collection… (sub-menu w/ inline "+ Add new
     *     collection" entry, then every existing collection)
     *   • Remove from this collection (only in collection-mode)
     */
    private fun showChannelActionsMenu(ch: Channel) {
        val ctx = this
        val isFav = favouriteSet.contains(ch.id)
        val inCollectionMode = currentCollection != null

        val sheet = tv.onnowtv.livetv.ui.ActionSheetDialog(ctx)
            .title(ch.name)
            .subtitle("CHANNEL ACTIONS")

        sheet.item(
            label = if (isFav) "Remove from Favourites" else "Add to Favourites",
            icon = "♥",
        ) { toggleFavourite(ch) }

        sheet.item(
            label = "Add to Collection…",
            icon = "+",
        ) { showAddToCollectionMenu(ch) }

        if (inCollectionMode && currentCollection?.channelIds?.contains(ch.id) == true) {
            sheet.item(
                label = "Remove from this collection",
                icon = "−",
            ) {
                currentCollection?.let { coll ->
                    tv.onnowtv.livetv.data.CollectionsStore.removeChannel(ctx, coll.id, ch.id)
                    currentCollection = tv.onnowtv.livetv.data.CollectionsStore
                        .load(ctx).firstOrNull { it.id == coll.id }
                    applyCategory()
                    android.widget.Toast.makeText(
                        ctx, "Removed ${ch.name} from \"${coll.name}\"",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        sheet.show()
    }

    private fun toggleFavourite(ch: Channel) {
        val nowFav = FavouritesStore.toggle(this, ch.id)
        if (nowFav) {
            favouriteSet.add(ch.id)
            android.widget.Toast.makeText(
                this, "Added ${ch.name} to favourites",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        } else {
            favouriteSet.remove(ch.id)
            android.widget.Toast.makeText(
                this, "Removed ${ch.name} from favourites",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
        buildCategories()
        categoryAdapter.submit(visibleCategoriesForSidebar(), currentCategoryId)
        if (currentCategoryId == "__favourites__") applyCategory()
    }

    /**
     * Add-to-Collection picker — every existing collection plus an
     * inline "+ Add new collection" entry pinned at the top so the
     * user can spawn a fresh collection directly from the channel
     * context instead of bouncing back to the Library screen.
     */
    private fun showAddToCollectionMenu(ch: Channel) {
        val ctx = this
        val collections = tv.onnowtv.livetv.data.CollectionsStore.load(ctx)
        val sheet = tv.onnowtv.livetv.ui.ActionSheetDialog(ctx)
            .title("Add \"${ch.name}\" to…")
            .subtitle("PICK A COLLECTION")

        sheet.item(
            label = "+ Add new collection",
            icon = "✦",
            trailing = "CREATE",
        ) { promptCreateCollectionForChannel(ch) }

        for (c in collections) {
            val alreadyIn = ch.id in c.channelIds
            sheet.item(
                label = c.name,
                icon = if (alreadyIn) "✓" else "•",
                trailing = "${c.channelIds.size}",
            ) {
                if (alreadyIn) {
                    android.widget.Toast.makeText(
                        ctx, "Already in \"${c.name}\"",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    tv.onnowtv.livetv.data.CollectionsStore.addChannel(ctx, c.id, ch.id)
                    android.widget.Toast.makeText(
                        ctx, "Added ${ch.name} to \"${c.name}\"",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }

        sheet.show()
    }

    /**
     * Inline "create new collection" flow launched from the channel
     * Add-to-Collection sub-menu.  Asks for a name in our styled
     * dialog, creates the collection, immediately adds the channel
     * to it, and kicks off an AI cover generation in the background.
     */
    private fun promptCreateCollectionForChannel(ch: Channel) {
        showNameInputDialog(
            title = "Name your new collection",
            subtitle = "ADD \"${ch.name}\" TO IT",
            initial = "",
            placeholder = "e.g. Saturday Sports",
        ) { typedName ->
            val name = typedName.trim().ifBlank { "My Collection" }
            val record = tv.onnowtv.livetv.data.LibraryCollection(
                id = java.util.UUID.randomUUID().toString(),
                name = name,
                coverHash = null,
                coverUrl = null,
                addedAt = System.currentTimeMillis(),
                channelIds = listOf(ch.id),
            )
            tv.onnowtv.livetv.data.CollectionsStore.add(this, record)
            android.widget.Toast.makeText(
                this, "Created \"$name\" with ${ch.name}",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            // Fire-and-forget AI cover in the background.
            lifecycleScope.launch {
                try {
                    val gen = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        tv.onnowtv.livetv.data.CoversApi.generate(name)
                    }
                    tv.onnowtv.livetv.data.CollectionsStore.update(
                        this@EpgActivity,
                        record.copy(coverHash = gen.hash, coverUrl = gen.url),
                    )
                } catch (_: Throwable) { /* user can re-trigger from Library */ }
            }
        }
    }

    /**
     * Category long-press menu — restored in v2.9.1 with a new
     * purpose: bulk-adding every channel in the category to a
     * collection (existing OR brand-new).  Synthetic virtual
     * categories (`__all__`, `__favourites__`, `__recents__`,
     * `__collection__`) are excluded.
     */
    private fun showCategoryActionsMenu(category: Category) {
        if (category.id.startsWith("__")) return
        val ctx = this
        val channelsInCategory = bundle.channels.filter { it.categoryId == category.id }
        if (channelsInCategory.isEmpty()) return

        val sheet = tv.onnowtv.livetv.ui.ActionSheetDialog(ctx)
            .title(category.name)
            .subtitle("CATEGORY ACTIONS · ${channelsInCategory.size} CHANNELS")

        sheet.item(
            label = "Add all channels to Collection…",
            icon = "⊕",
        ) { showAddCategoryToCollectionMenu(category, channelsInCategory) }

        val lock = tv.onnowtv.livetv.data.ParentalLock
        if (category.id in lock.lockedIds(ctx)) {
            sheet.item(label = "Unlock this category", icon = "□") {
                lock.unlock(ctx, category.id)
                toast("${category.name} unlocked")
                applyParentalLock()
            }
        } else {
            sheet.item(label = "Lock this category", icon = "▣", trailing = "PIN") {
                val doLock = {
                    lock.lock(ctx, category.id)
                    toast("${category.name} locked. Unlock it in Live TV Settings with your PIN")
                    applyParentalLock()
                }
                if (lock.hasPin(ctx)) doLock() else promptNewPin { doLock() }
            }
        }

        sheet.show()
    }

    // ---- Parental lock -------------------------------------------------
    private fun toast(msg: String) =
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()

    /** Re-filters the visible bundle after a lock change and redraws. */
    private fun applyParentalLock() {
        bundle = tv.onnowtv.livetv.data.ParentalLock.visible(this, fullBundle)
        val sel = currentCategoryId
        if (sel != null && !sel.startsWith("__") && bundle.categories.none { it.id == sel }) {
            currentCategoryId = "__all__"
        }
        buildCategories()
        categoryAdapter.submit(visibleCategoriesForSidebar(), currentCategoryId)
        applyCategory()
    }

    private fun promptNewPin(onSet: () -> Unit) {
        showNameInputDialog("Set a parental PIN", "4 digits · needed to unlock locked categories", "", "PIN", pin = true) { first ->
            if (!first.matches(Regex("\\d{4}"))) { toast("The PIN must be 4 digits"); return@showNameInputDialog }
            showNameInputDialog("Enter the PIN again", "CONFIRM YOUR PIN", "", "PIN", pin = true) { second ->
                if (second != first) { toast("The PINs didn't match. Try again"); return@showNameInputDialog }
                tv.onnowtv.livetv.data.ParentalLock.setPin(this, first)
                toast("Parental PIN saved")
                onSet()
            }
        }
    }

    /** Standalone: the categories offered by Left in the full-screen player (PIN-locked ones left out). */
    private fun installStripGroups() {
        if (LiveTvRuntime.embedded) return
        val b = bundle
        val appCtx = applicationContext
        tv.onnowtv.livetv.ui.StripGroups.provider = {
            val locked = tv.onnowtv.livetv.data.ParentalLock.lockedIds(appCtx)
            val favs = FavouritesStore.load(appCtx)
            val favGroup = if (favs.isEmpty()) null else tv.onnowtv.livetv.ui.StripGroup("__favourites__", "Favourites", b.channels.count { it.id in favs }) { b.channels.filter { it.id in favs } }
            listOfNotNull(favGroup) + allCategoriesWithCounts
                .filter { !it.id.startsWith("__") && it.id !in locked }
                .map { c -> tv.onnowtv.livetv.ui.StripGroup(c.id, c.name, c.channelCount) { b.channels.filter { it.categoryId == c.id } } }
        }
    }

    /** Standalone: quit the app.  Embedded in ON NOW: just close Live TV and return to the movies menu. */
    private fun exitLiveTv() {
        LivePreviewSession.release()
        if (LiveTvRuntime.embedded) finish() else finishAffinity()
    }

    fun askPinThen(onOk: () -> Unit) = askPin("SETTINGS ARE PIN-PROTECTED", onOk)

    private fun askPin(subtitle: String, onOk: () -> Unit) {
        showNameInputDialog("Enter your parental PIN", subtitle, "", "PIN", pin = true) { pin ->
            if (tv.onnowtv.livetv.data.ParentalLock.checkPin(this, pin)) onOk() else toast("Wrong PIN")
        }
    }


    private fun showUnlockList() {
        val ctx = this
        val lock = tv.onnowtv.livetv.data.ParentalLock
        val names = fullBundle.categories.associate { it.id to it.name }
        val sheet = tv.onnowtv.livetv.ui.ActionSheetDialog(ctx)
            .title("Unlock a category")
            .subtitle("PICK ONE TO UNLOCK FOR GOOD")
        for (id in lock.lockedIds(ctx)) {
            val name = names[id] ?: id
            sheet.item(label = name, icon = "▣", trailing = "UNLOCK") {
                lock.unlock(ctx, id)
                toast("$name unlocked")
                applyParentalLock()
            }
        }
        sheet.show()
    }

    private fun showAddCategoryToCollectionMenu(category: Category, channels: List<Channel>) {
        val ctx = this
        val collections = tv.onnowtv.livetv.data.CollectionsStore.load(ctx)
        val sheet = tv.onnowtv.livetv.ui.ActionSheetDialog(ctx)
            .title("Add ${channels.size} channels to…")
            .subtitle("PICK A COLLECTION")

        sheet.item(
            label = "+ Add new collection",
            icon = "✦",
            trailing = "CREATE",
        ) { promptCreateCollectionForCategory(category, channels) }

        for (c in collections) {
            val newCount = channels.count { it.id !in c.channelIds }
            sheet.item(
                label = c.name,
                icon = "•",
                trailing = if (newCount > 0) "+$newCount" else "ALL ✓",
            ) {
                channels.forEach { ch ->
                    tv.onnowtv.livetv.data.CollectionsStore.addChannel(ctx, c.id, ch.id)
                }
                android.widget.Toast.makeText(
                    ctx, "Added $newCount channels to \"${c.name}\"",
                    android.widget.Toast.LENGTH_SHORT,
                ).show()
            }
        }

        sheet.show()
    }

    private fun promptCreateCollectionForCategory(category: Category, channels: List<Channel>) {
        showNameInputDialog(
            title = "Name your new collection",
            subtitle = "ADD ${channels.size} CHANNELS FROM ${category.name.uppercase()}",
            initial = category.name,
            placeholder = "e.g. Saturday Sports",
        ) { typedName ->
            val name = typedName.trim().ifBlank { category.name }
            val record = tv.onnowtv.livetv.data.LibraryCollection(
                id = java.util.UUID.randomUUID().toString(),
                name = name,
                coverHash = null,
                coverUrl = null,
                addedAt = System.currentTimeMillis(),
                channelIds = channels.map { it.id },
            )
            tv.onnowtv.livetv.data.CollectionsStore.add(this, record)
            android.widget.Toast.makeText(
                this, "Created \"$name\" with ${channels.size} channels",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            lifecycleScope.launch {
                try {
                    val gen = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        tv.onnowtv.livetv.data.CoversApi.generate(name)
                    }
                    tv.onnowtv.livetv.data.CollectionsStore.update(
                        this@EpgActivity,
                        record.copy(coverHash = gen.hash, coverUrl = gen.url),
                    )
                } catch (_: Throwable) { /* user can re-trigger from Library */ }
            }
        }
    }

    /**
     * Reusable name-input dialog styled to match the action sheets.
     * Used by every "create new collection" entry-point.
     */
    private fun showNameInputDialog(
        title: String,
        subtitle: String?,
        initial: String,
        placeholder: String,
        pin: Boolean = false,
        onSubmit: (String) -> Unit,
    ) {
        val ctx = this
        val dialog = android.app.Dialog(ctx, R.style.Theme_OnNowLiveTV_ActionSheet)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val root = LayoutInflater.from(ctx).inflate(R.layout.dialog_name_input, null, false)
        val titleView = root.findViewById<android.widget.TextView>(R.id.input_dialog_title)
        val subtitleView = root.findViewById<android.widget.TextView>(R.id.input_dialog_subtitle)
        val input = root.findViewById<android.widget.EditText>(R.id.input_dialog_field)
        val cancelBtn = root.findViewById<android.widget.TextView>(R.id.input_dialog_cancel)
        val saveBtn = root.findViewById<android.widget.TextView>(R.id.input_dialog_save)
        titleView.text = title
        if (!subtitle.isNullOrBlank()) {
            subtitleView.text = subtitle.uppercase()
            subtitleView.visibility = android.view.View.VISIBLE
        }
        input.setText(initial)
        input.setSelection(initial.length)
        input.hint = placeholder
        if (pin) {
            input.inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            input.filters = arrayOf(android.text.InputFilter.LengthFilter(4))
            saveBtn.text = "OK"
        }

        cancelBtn.setOnClickListener { dialog.dismiss() }
        saveBtn.setOnClickListener {
            dialog.dismiss()
            onSubmit(input.text?.toString().orEmpty())
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.parseColor("#CC000308")))
            setLayout(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        dialog.show()
        input.requestFocus()
    }

    override fun onPause() {
        super.onPause()
        // Drop the surface from the shared player BEFORE another
        // activity (LibraryActivity / PlayerActivity) takes us off-
        // screen.  If we leave `previewPlayerView.player` pointing
        // at the shared instance, PlayerView's setPlayer() will
        // short-circuit ( `if (this.player == player) return;` )
        // when we come back — the surface stays unbound and the
        // preview shows nothing.  Setting it to null guarantees the
        // next attachTo() is a fresh assignment that triggers the
        // surface re-binding path inside PlayerView.
        // (Surface release moved to onStop: by then the next screen has already switched the
        //  player onto its own surface, so there is never a moment with no surface.)
    }

    /** An in-memory list whose every programme has ended is as good as no guide. */
    private fun hasUpcoming(list: List<Programme>?): Boolean {
        if (list.isNullOrEmpty()) return false
        val now = System.currentTimeMillis()
        return list.any { it.stopMs > now }
    }

    private var guideGuardStarted = false

    /** While this screen is open (a TV box can sit here for days): every 30 min, top the
     *  disk guide up from the server when it runs short, then swap in fresher disk lists
     *  for anything memory is about to run out of. No WorkManager dependency. */
    private fun startGuideGuard() {
        if (guideGuardStarted) return
        guideGuardStarted = true
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                while (true) {
                    runCatching { keepGuideFresh() }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                    // A background download may still be running: look again in a minute until the guide is fresh.
                    val stale = tv.onnowtv.livetv.data.GuideKeeper.needsRefresh(applicationContext)
                    kotlinx.coroutines.delay(if (stale) 60 * 1000L else 30 * 60 * 1000L)
                }
            }
        }
    }

    private suspend fun keepGuideFresh() = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val ids = bundle.channels.mapNotNull { it.epgChannelId?.takeIf { s -> s.isNotBlank() } }.toHashSet()
        if (ids.isEmpty()) return@withContext
        if (tv.onnowtv.livetv.data.AuthStore.isSignedIn(ctx) && tv.onnowtv.livetv.data.GuideKeeper.needsRefresh(ctx)) {
            val n = tv.onnowtv.livetv.data.GuideKeeper.mergeFromServer(ctx, tv.onnowtv.livetv.data.AuthStore.sessionId(ctx), tv.onnowtv.livetv.data.GuideKeeper.nameKeys(bundle.channels))
            Log.i("EpgActivity", "guide guard: server merge $n channels")
        }
        val soon = System.currentTimeMillis() + 12 * 60 * 60 * 1000L
        val short = ids.filter { sid -> (epgCache[sid]?.maxOfOrNull { it.stopMs } ?: 0L) < soon }
        if (short.isEmpty()) return@withContext
        val now = System.currentTimeMillis()
        var changed = 0
        for ((sid, list) in tv.onnowtv.livetv.data.EpgCache.loadAllChannels(ctx, short)) {
            val diskEnd = list.maxOfOrNull { it.stopMs } ?: 0L
            if (diskEnd > now && diskEnd > (epgCache[sid]?.maxOfOrNull { it.stopMs } ?: 0L)) { epgCache[sid] = list; changed++ }
        }
        epgKnownEmpty.clear()
        Log.i("EpgActivity", "guide guard: ${short.size} channels running short, $changed refreshed from disk")
        if (changed == 0) return@withContext
        val (rows, byBucket) = computeWhatsOnRows()
        withContext(Dispatchers.Main) {
            whatsOnRows = rows
            whatsOnChannelsByBucket = byBucket
            if (currentCategoryId == "__whatson__") {
                whatsOnAdapter.submit(whatsOnRows, whatsOnActiveSport)
                paintWhatsOnChannelsIncremental()
            }
            channelAdapter.notifyDataSetChanged()
            focusedChannel?.let { loadGuideForChannel(it); updateHero(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        startGuideGuard()
        // Back from the grown full screen: just shrink — the picture never left this view.
        val keptSurface = previewGrow.grown && LivePreviewSession.isAlive() &&
            previewPlayerView.player === LivePreviewSession.getOrCreate(this)
        if (previewGrow.grown) {
            previewGrow.shrink()
            previewPlayerView.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            LivePreviewSession.setFullscreenHost(null)
        }
        if (keptSurface) {
            previewLiveBadge.visibility = View.VISIBLE
            previewMiniBar.visibility = View.VISIBLE
            LivePreviewSession.getOrCreate(this).playWhenReady = true
            LivePreviewSession.currentChannel?.let { if (it.id != focusedChannel?.id) { focusedChannel = it; updateHero(it); loadGuideForChannel(it) } }
            return
        }
        // Back from a catch-up (which freed the line): bring the live preview back.
        if (!LivePreviewSession.isAlive() && previewPlayerView.visibility == View.VISIBLE) {
            (lastPreviewChannel ?: focusedChannel)?.let { startPreview(it) }
            return
        }
        // Returning from full-screen / Library / background — re-bind
        // the shared player to our preview surface so playback
        // continues seamlessly in the hero card (no buffer hit, no
        // restart).  We flip the surface VISIBLE *before* the attach
        // so the TextureView has a live SurfaceTexture by the time
        // PlayerView calls setVideoSurface() on the underlying player.
        if (LivePreviewSession.isAlive() && LivePreviewSession.currentChannel != null) {
            previewThumbnail.visibility = View.GONE
            previewThumbFade.visibility = View.GONE
            previewIdleHint.visibility = View.GONE
            previewPlayerView.visibility = View.VISIBLE
            previewLiveBadge.visibility = View.VISIBLE
            previewMiniBar.visibility = View.VISIBLE
            // v2.16.16 — Defer the attach until the PlayerView has
            // actually been laid out.  A bare `.post {}` runs before
            // the next layout pass on some devices — the TextureView
            // is still 0×0 with no SurfaceTexture, and the player
            // ends up bound to a dead surface (audio plays, video
            // stays black).  `doOnLayout` guarantees dimensions +
            // SurfaceTexture creation before we hand it to ExoPlayer.
            previewPlayerView.doOnLayout {
                LivePreviewSession.attachTo(previewPlayerView)
                LivePreviewSession.getOrCreate(this).playWhenReady = true
                schedulePreviewRenderWatchdog()
            }
        }
    }

    /** v2.16.16 — Belt-and-braces watchdog.  After a fullscreen
     *  round-trip the shared ExoPlayer can end up decoding frames
     *  into a null / dead surface (audio audible, video black) —
     *  usually because the TextureView's SurfaceTexture was recreated
     *  in a lifecycle window we can't observe from the outside.  We
     *  hook [Player.Listener.onRenderedFirstFrame] to know when
     *  video is actually blitting; if 900 ms elapses without that
     *  callback (and the player is READY + playWhenReady=true), we
     *  force another `attachTo` — which unbinds and rebinds the
     *  surface, invariably fixing it. */
    private var previewWatchdogListener: androidx.media3.common.Player.Listener? = null
    private val previewWatchdogHandler = Handler(Looper.getMainLooper())
    private val previewWatchdogRetry = Runnable {
        val p = LivePreviewSession.getOrCreate(this)
        if (p.playbackState == androidx.media3.common.Player.STATE_READY &&
            p.playWhenReady
        ) {
            Log.w("EpgActivity", "preview: no first frame — forcing re-attach")
            LivePreviewSession.attachTo(previewPlayerView)
        }
    }
    private fun schedulePreviewRenderWatchdog() {
        val p = LivePreviewSession.getOrCreate(this)
        previewWatchdogListener?.let { p.removeListener(it) }
        previewWatchdogHandler.removeCallbacks(previewWatchdogRetry)
        val listener = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() {
                previewWatchdogHandler.removeCallbacks(previewWatchdogRetry)
                p.removeListener(this)
                previewWatchdogListener = null
            }
        }
        previewWatchdogListener = listener
        p.addListener(listener)
        previewWatchdogHandler.postDelayed(previewWatchdogRetry, 900L)
    }

    /** v2.18.8 — Resolve a Companion-phone stream id to a playable
     *  channel.  The box's cached channel list can lag behind the
     *  backend list the phone browses, so when the id is missing we
     *  SYNTHESIZE a channel by re-using another channel's pre-built
     *  stream URL as a template (same host/user/pass — only the
     *  stream id path segment differs).  A phone tap must never
     *  silently dead-end on the guide. */
    private fun companionChannelFor(sid: String, name: String?): Channel? {
        bundle.channels.firstOrNull { it.id == sid }?.let { return it }
        val template = bundle.channels.firstOrNull() ?: return null
        val url = template.streamUrl.replace(
            Regex("/" + Regex.escape(template.id) + "(\\.[A-Za-z0-9]+)?$"),
            Regex.escapeReplacement("/$sid") + "$1",
        )
        if (!url.contains("/$sid")) return null
        return Channel(
            id = sid,
            name = name?.takeIf { it.isNotBlank() } ?: "Channel $sid",
            lcn = null,
            logoUrl = null,
            categoryId = null,
            streamUrl = url,
            epgChannelId = sid,
        )
    }

    /** v2.18.8 — Companion tap = INSTANT full screen.  The regular
     *  launchPlayer() intentionally previews on the first activation;
     *  the phone contract is play-immediately-full-screen. */
    private fun companionTune(ch: Channel) {
        startPreview(ch)
        openFullscreen(ch)
    }

    /**
     * Honour deep-link intents fired by LibraryActivity (or any
     * other future "open this category" entry point) when this
     * activity is reused under `singleTask` instead of being
     * recreated.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // v2.18.5 — Companion warm tune: the phone picked a channel
        // while the guide (or player) was already open.
        // v2.18.8 — full screen + synthesized-channel fallback.
        intent.getStringExtra("companion_stream_id")?.let { sid ->
            val nm = intent.getStringExtra("companion_stream_name")
            intent.removeExtra("companion_stream_id")
            intent.removeExtra("companion_stream_name")
            if (::bundle.isInitialized) {
                companionChannelFor(sid, nm)?.let { ch ->
                    window.decorView.post { companionTune(ch) }
                    return
                }
            }
        }
        intent.getStringExtra(EXTRA_INITIAL_COLLECTION_ID)?.takeIf { it.isNotBlank() }?.let { id ->
            val coll = tv.onnowtv.livetv.data.CollectionsStore.load(this)
                .firstOrNull { it.id == id }
            if (coll != null) {
                currentCollection = coll
                findViewById<View>(R.id.categories_sidebar)?.visibility = View.GONE
                currentCategoryId = "__collection__"
                applyCategory()
                channelsList.post {
                    channelsList.findViewHolderForAdapterPosition(0)
                        ?.itemView?.requestFocus()
                }
                return
            }
        }
        intent.getStringExtra(EXTRA_INITIAL_CATEGORY_ID)?.takeIf { it.isNotBlank() }?.let { id ->
            currentCategoryId = id
            categoryAdapter.setSelected(id)
            applyCategory()
            channelsList.post {
                channelsList.findViewHolderForAdapterPosition(0)
                    ?.itemView?.requestFocus()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // The next screen has already moved the shared player onto its own surface, so this
        // only drops our stale binding (a no-op for the player's current output).
        if (LivePreviewSession.isAlive()) LivePreviewSession.detachWithoutRelease(previewPlayerView)
    }

    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null)
        categoryFocusHandler.removeCallbacksAndMessages(null)
        channelFocusHandler.removeCallbacksAndMessages(null)
        searchHandler.removeCallbacksAndMessages(null)
        artJob?.cancel()
        ReminderWatcher.detach(this)
        if (isFinishing) tv.onnowtv.livetv.data.ParentalLock.sessionUnlocked = false
        super.onDestroy()
    }
}
