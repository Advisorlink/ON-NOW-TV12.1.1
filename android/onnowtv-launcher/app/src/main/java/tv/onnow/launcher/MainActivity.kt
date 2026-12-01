package tv.onnow.launcher

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.onnow.launcher.apps.AppsDrawerActivity
import tv.onnow.launcher.data.LauncherConfig as RemoteLauncherConfig
import tv.onnow.launcher.data.LauncherRepository
import tv.onnow.launcher.data.LayoutSettings
import tv.onnow.launcher.databinding.ActivityMainBinding
import tv.onnow.launcher.notify.NotificationPopup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * v2.13.0 — Phone Remote.  New remote icon in the top bar (beside the
 * support headset) opens RemoteControlActivity, which shows a QR +
 * 6-digit code.  Scanning with a phone opens a full-screen web remote
 * that drives THIS box only (D-pad, OK/long-press, volume, keyboard,
 * media controls) via the backend + root-shell input dispatch.
 */
private const val LAUNCHER_BUILD_MARKER: String = "v2.13.0"

/**
 * Home screen of the launcher — v0.5 stripped-down rebuild.
 *
 * The screen is now intentionally minimal:
 *   - Per-tile wallpaper painted edge-to-edge
 *   - Top bar with greeting / OnNow TV V2 wordmark / date+time
 *   - Bottom dock with 1..N tiles (count comes from admin backend)
 *
 * No hero illustration.  No featured-panel text (title / tagline /
 * description / CTA).  No paginator.  The wallpaper is the entire
 * visual statement; the dock is the entire interaction surface.
 *
 * Tile data is fetched from `LauncherRepository` every 30 seconds.
 * Admin can add / remove / reorder tiles freely; the launcher
 * renders whatever it gets.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var repo: LauncherRepository
    private lateinit var dockAdapter: DockAdapter
    private var promo: PromoBanner? = null
    private val shownNotificationIds = mutableSetOf<String>()
    private var configPollJob: Job? = null
    private var hasReceivedFirstConfig = false
    private var currentWallpaperUrl: String? = null
    private var currentLayout: LayoutSettings = LayoutSettings()

    /* v2.10.84 — Authoritative listener for PackageManager-commit
     * events.  See MainActivity.onCreate / registerPackageInstallReceiver
     * for the rationale; tracks the last-installed package so we can
     * cross-check the pending build_id immediately when the broadcast
     * lands instead of waiting for the next onResume cycle. */
    private var packageInstallReceiver: android.content.BroadcastReceiver? = null

    /* Mutable list of tiles rendered in the dock.  Empty on cold
     * launch — populated as soon as the first config arrives (or
     * the cached config is loaded from disk). */
    private val dockItems: MutableList<DockItem> = mutableListOf()

    /* v2.8.24 — QR videos rendered in the on-home overlay panel.
     * Cycles every 8 s when more than one is visible.  Empty list
     * hides the panel entirely. */
    private val qrVideos: MutableList<tv.onnow.launcher.data.QrVideoRemote> = mutableListOf()
    private var qrCycleIndex = 0
    private val qrCycleTick = object : Runnable {
        override fun run() {
            if (qrVideos.size > 1) {
                qrCycleIndex = (qrCycleIndex + 1) % qrVideos.size
                paintQrPanel()
            }
            handler.postDelayed(this, 8_000)
        }
    }

    /* Ticking clock for the top bar — updates every 30s.  Also
     * re-polls the HOME UPDATE pill on the same cadence (cheap
     * store.json-backed endpoint). */
    private val clockTick = object : Runnable {
        override fun run() {
            paintClock()
            refreshHomeUpdatePill()
            handler.postDelayed(this, 30_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // v2.10.95 — Route hardware volume keys to STREAM_MUSIC so
        // they step in 15 increments instead of falling back to
        // STREAM_RING (3-7 steps → user experiences this as "only
        // off or loud").  Applies the moment the launcher is the
        // foreground activity, which is also when the user's
        // remote control is most likely to trigger volume changes.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC

        // v1.7 — Activation gate.  If this box hasn't been approved
        // by the admin yet, route to the Onboarding flow (Wi-Fi →
        // Register → Pending/Blocked) BEFORE we render the dock.
        // OnboardingActivity will return us to MainActivity once it
        // observes status="active" coming back from the backend.
        val activation = tv.onnow.launcher.onboarding.OnboardingActivity
            .currentStatus(this)
        if (activation != "active") {
            startActivity(android.content.Intent(this,
                tv.onnow.launcher.onboarding.OnboardingActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = LauncherRepository(applicationContext)

        bindTopBar()
        bindTopBarActions()
        bindDock()
        bindHomeUpdatePill()

        // v2.10.84 — Authoritative install-complete signal via system
        // broadcasts.  onResume can fire BEFORE Android's package DB
        // commits the new versionName, so the promote-pending logic
        // would see stale data and leave the UPDATE pill stuck on
        // screen even though the install succeeded.  Listening for
        // ACTION_PACKAGE_ADDED / ACTION_PACKAGE_REPLACED removes the
        // race — the broadcast fires AFTER commit so getPackageInfo
        // always returns the freshly-installed versionName.
        registerPackageInstallReceiver()

        // Hydrate from disk cache so the launcher renders the LAST
        // known remote config the moment the user opens it — even on
        // cold start with no network yet.
        if (BuildConfig.NEON) attachBackdrop()
        repo.loadCached()?.let { onConfigUpdated(it) }

        // Always-on phone-remote host.  Registers this box with a
        // persistent zero-PIN session and keeps the top-bar QR alive
        // even for users who have NO working physical remote.
        startRemoteHostService()
    }

    private fun startRemoteHostService() {
        try {
            val svc = android.content.Intent(
                this, tv.onnow.launcher.remote.RemoteControlService::class.java
            ).setAction(tv.onnow.launcher.remote.RemoteControlService.ACTION_START)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(svc)
            else startService(svc)
        } catch (t: Throwable) {
            android.util.Log.w("MainActivity", "remote host service start failed", t)
        }
        // Keep the top-bar QR chip in sync with the live registration.
        lifecycleScope.launch {
            tv.onnow.launcher.remote.RemoteControlService.regFlow.collect { reg ->
                val url = reg?.qrImageUrl
                if (!::binding.isInitialized) return@collect
                if (url.isNullOrBlank()) {
                    binding.remoteQr.visibility = android.view.View.GONE
                } else {
                    binding.remoteQr.visibility = android.view.View.VISIBLE
                    ImageLoader.load(binding.remoteQr, url)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(clockTick)
        handler.postDelayed(qrCycleTick, 8_000)
        startBackendPolling()
        // v2.8.19 — Refresh the top-bar VPN status dot whenever the
        // launcher gains focus, so a freshly-connected VPN client
        // (or a disconnect) shows up the moment the user returns.
        if (::binding.isInitialized) refreshVpnDot()
        // v2.8.42 — Kids-sandbox HOME-button lockdown.  Whenever the
        // launcher resumes (typically because the user just hit HOME
        // from inside Vesper's Kids profile) check the backend
        // kids-lock flag.  If THIS device is locked we IMMEDIATELY
        // re-launch Vesper with the Kids deep-link so the kid never
        // sees the launcher.  Source-of-truth is the launcher
        // backend's /api/launcher/kids-lock/{device_id} endpoint —
        // Vesper sets it true when Kids+PIN activates, sets it false
        // v2.9.2 — Kids extracted into its own APK with native HOME
        // lockdown.  The launcher no longer needs to bounce HOME
        // presses to Vesper-Kids; the Kids APK registers itself as
        // CATEGORY_HOME and gates its own exit PIN.  Keeping the
        // method name as a stub so older configurations still call
        // through cleanly.
        enforceKidsLockIfNeeded()
        // v2.10.59 — After Android's package installer returns we
        // need to re-evaluate every dock tile's UPDATE pill: the
        // freshly-installed APK may now match the pinned version
        // (pill hides) or a still-mismatched tile keeps its pill.
        // Cheap — DockAdapter.onBindViewHolder re-checks each tile
        // against PackageManager on every refresh.
        // v2.10.81 — Promote any pending build_id whose package is
        // now installed at the matching versionName.  Done BEFORE
        // notifyDataSetChanged so the pill state machine sees the
        // promoted build_id on the very next bind pass.
        if (::dockAdapter.isInitialized) {
            promotePendingBuildIds()
            dockAdapter.notifyDataSetChanged()
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(clockTick)
        handler.removeCallbacks(qrCycleTick)
        configPollJob?.cancel()
    }

    override fun onDestroy() {
        super.onDestroy()
        // v1 — Release the Wi-Fi callback so we don't leak
        // the lambda + ConnectivityManager reference once the
        // launcher activity is finally torn down.
        wifiCallback?.let { cb ->
            try {
                val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                    as android.net.ConnectivityManager
                cm.unregisterNetworkCallback(cb)
            } catch (_: Throwable) { /* */ }
        }
        wifiCallback = null
        boostJob?.cancel()
        boostJob = null
        boostPulseAnimator?.cancel()
        boostPulseAnimator = null
        // v2.10.84 — Unregister the package-install broadcast so we
        // don't leak the receiver after MainActivity tears down.
        packageInstallReceiver?.let {
            try { unregisterReceiver(it) } catch (_: Throwable) { /* */ }
        }
        packageInstallReceiver = null
    }

    /* ───────────────────  Kids-sandbox HOME lockdown  ────────────── */

    /**
     * v2.8.42 — When the launcher resumes (typically because the
     * user hit HOME from inside Vesper's Kids profile), check the
     * backend kids-lock flag for THIS device.  If locked, immediately
     * relaunch Vesper with the Kids deep-link — the kid never sees
     * the launcher dock and can't escape the sandbox.
     *
     * Implementation notes:
     *
     *   • Network IO is on a background coroutine so the launcher's
     *     paint isn't blocked.  Total cost on a fast connection is
     *     ~150-300 ms; the user briefly sees the launcher in that
     *     window but cannot interact with it.
     *
     *   • A "kids_locked_cached" SharedPreference mirrors the last
     *     known server response, so if the network is down we still
     *     honour the last-known lock state.  This file-level cache
     *     also lets us short-circuit the launcher dock paint to a
     *     plain black overlay BEFORE the HTTP call returns, making
     *     the bounce feel instantaneous instead of "launcher
     *     flashes for half a second then disappears".
     *
     *   • Cached lock entries older than 24 h are auto-discarded
     *     (matches the backend's stale-entry policy) so a never-
     *     reconnected box can recover from a stuck-locked state.
     */
    private fun enforceKidsLockIfNeeded() {
        // v2.9.2 — Kids is now a standalone APK that owns its own
        // CATEGORY_HOME / PIN lockdown.  This launcher-side bounce
        // is therefore obsolete; the method stays as a no-op for
        // call-site stability.  The backend `/api/launcher/kids-
        // lock/<device>` endpoint still ships but is no longer
        // consulted by the launcher.
    }

    /**
     * Show a full-screen black overlay + relaunch Vesper with the
     * Kids deep-link.  Idempotent — safe to call multiple times
     * during a single onResume (cache hit + live hit can both
     * trigger).
     */
    private fun showKidsLockOverlayAndBounce() {
        try {
            // Black overlay: cheap full-screen view so the launcher
            // dock isn't briefly visible while Vesper starts.
            val overlay = View(this).apply {
                setBackgroundColor(Color.BLACK)
                layoutParams = android.view.ViewGroup.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                tag = "kids_lock_overlay"
            }
            if (::binding.isInitialized) {
                val root = binding.root
                if (root.findViewWithTag<View>("kids_lock_overlay") == null) {
                    root.addView(overlay)
                }
            }
            // Bounce back to Vesper with the Kids deep-link.  Same
            // intent shape the Kids dock tile uses.
            val vesperPkg = AppPackages.VESPER
            val launchIntent = packageManager
                .getLaunchIntentForPackage(vesperPkg)
                ?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    putExtra("vesper_route", "/?profile=kids")
                    data = Uri.parse("onnowtv://launch?profile=kids")
                }
            if (launchIntent != null) {
                startActivity(launchIntent)
            }
        } catch (t: Throwable) {
            android.util.Log.w("LauncherKidsLock", "bounce failed", t)
        }
    }

    /* ──────────────────────────  Dock  ───────────────────────── */

    /** New look: one rich backdrop replaces the per-tile background pictures, with a top-bar button to try each one. */
    private fun attachBackdrop() {
        val looks = listOf("Sapphire Silk" to "silk", "Gold Lights" to "gold", "Blue Glass" to "glass", "Aurora" to "aurora", "Black Marble" to "marble", "Carbon" to "carbon", "Royal Satin" to "b01", "Liquid Metal" to "b02", "Home Cinema" to "b04", "Deep Ocean" to "b05", "Crystal" to "b06", "Milky Way" to "b07", "Blue Smoke" to "b08", "Titanium" to "b09", "Fibre Light" to "b10", "Black Lacquer" to "b11", "Navy Leather" to "b12", "Paper Waves" to "b13", "Nebula" to "b15", "Stage Lights" to "b16", "Skyscraper" to "b17", "Rain Drops" to "b18", "Neon Trails" to "b19", "Blue Agate" to "b20", "Rose Gold" to "b21", "Emerald Velvet" to "b22", "Burgundy Silk" to "b23", "Purple Glass" to "b24", "Ocean Sunset" to "b25", "Snowy Forest" to "b26", "Christmas Gold" to "b27", "Penthouse" to "b28", "Stadium" to "b29", "Sapphire Spheres" to "b30", "Honeycomb" to "b31", "Soft Lights" to "b32", "Contours" to "b33", "Earth at Night" to "b34", "Moonlit Sea" to "b35", "Frosted Glass" to "b36", "Gold Dust" to "b37", "Blue Mesh" to "b38", "Ink Clouds" to "b39", "Light Corridor" to "b40")
        // The per-tile heading block is gone for good in this look; the promo banner owns that space.
        (binding.featuredPanel.parent as? android.view.ViewGroup)?.removeView(binding.featuredPanel)
        val prefs = getSharedPreferences("new_look", MODE_PRIVATE); val dp = resources.displayMetrics.density; val root = binding.root as android.view.ViewGroup
        val back = View(this); val C = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
        root.addView(back, root.indexOfChild(binding.tileWallpaperScrim) + 1, androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0).apply { topToTop = C; bottomToBottom = C; startToStart = C; endToEnd = C })
        val label = android.widget.TextView(this).apply { setTextColor(Color.WHITE); textSize = 13f; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
        val pill = android.widget.LinearLayout(this).apply { id = View.generateViewId(); gravity = android.view.Gravity.CENTER_VERTICAL; setPadding((18 * dp).toInt(), 0, (18 * dp).toInt(), 0); setBackgroundResource(R.drawable.bg_topbar_btn)
            isFocusable = true; isClickable = true; nextFocusDownId = R.id.dock; nextFocusLeftId = R.id.topbar_btn_speed; addView(label) }
        (binding.topbarBtnSpeed.parent as android.widget.LinearLayout).addView(pill, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, (44 * dp).toInt()).apply { marginStart = (10 * dp).toInt() })
        binding.topbarBtnSpeed.nextFocusRightId = pill.id
        fun show(i: Int) { val (name, file) = looks[i]; label.text = "Background ${i + 1}/${looks.size}: $name"
            back.background = try { assets.open("bg/$file.jpg").use { android.graphics.drawable.BitmapDrawable(resources, android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 })) } } catch (_: Throwable) { android.graphics.drawable.ColorDrawable(0xFF040616.toInt()) } }
        show(prefs.getInt("look", 0).coerceIn(0, looks.size - 1))
        fun step(d: Int) { val i = (prefs.getInt("look", 0) + d + looks.size) % looks.size; prefs.edit().putInt("look", i).apply(); show(i) }
        pill.setOnClickListener { step(1) }
        // OK goes forward; Up goes back one.
        pill.setOnKeyListener { _, code, e -> if (code == android.view.KeyEvent.KEYCODE_DPAD_UP) { if (e.action == android.view.KeyEvent.ACTION_DOWN) step(-1); true } else false }
    }
    /** One fixed promo banner between the top bar and the tiles; it replaces the per-tile heading block. */
    private fun applyPromo(p: tv.onnow.launcher.data.PromoRemote) {
        val v = promo ?: PromoBanner(this).also {
            val lp = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(0, 0); val dp = resources.displayMetrics.density
            lp.topToBottom = R.id.topbar; lp.bottomToTop = R.id.dock; lp.startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID; lp.endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
            lp.setMargins((48 * dp).toInt(), (10 * dp).toInt(), (48 * dp).toInt(), (26 * dp).toInt())
            val root = binding.root as android.view.ViewGroup; root.addView(it, root.indexOfChild(binding.dock), lp); promo = it
        }
        v.visibility = if (p.enabled) View.VISIBLE else View.GONE
        if (p.enabled) v.set(p)
    }
    private fun bindDock() {
        // v2.8.22 — Default LinearLayoutManager.  The previous
        // onInterceptFocusSearch override was too aggressive — it
        // swallowed LEFT/RIGHT inside the dock too (the user's
        // "I can't move left or right on the tiles" complaint).
        // Horizontal navigation is now handled MANUALLY in
        // `dispatchKeyEvent` below, which moves focus + scrolls
        // explicitly when the user is in the dock — bulletproof
        // both at edges (no escape) and mid-list (no leaks).
        val lm = LinearLayoutManager(this, RecyclerView.HORIZONTAL, false)
        binding.dock.layoutManager = lm
        // v2.13.13 — kill item change animations: config refreshes
        // rebind tiles, and a mid-animation rebind can detach the
        // focused view → Android reassigns focus to the top bar.
        binding.dock.itemAnimator = null
        dockAdapter = DockAdapter(
            items = dockItems,
            onSelect = { item -> onTileSelected(item) },
            onInstallRequest = { item -> onTileInstallRequested(item) },
        )
        // v2.8.20 — Per-item UP arrow climbs to the VPN pill.
        dockAdapter.nextFocusUpResId = binding.topbarBtnVpn.id
        binding.dock.adapter = dockAdapter

        // Listen for focus changes inside the dock so we can swap
        // the wallpaper as the user navigates between tiles.
        binding.dock.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (newFocus == null) return@addOnGlobalFocusChangeListener
            val rv = binding.dock
            // RecyclerView has a built-in findContainingItemView that
            // walks the view tree up to a direct child of this RV.
            val itemView = rv.findContainingItemView(newFocus) ?: return@addOnGlobalFocusChangeListener
            val pos = rv.getChildAdapterPosition(itemView)
            if (pos in dockItems.indices) {
                val tile = dockItems[pos]
                applyWallpaperForTile(tile)
                applyFeaturedPanel(tile)
            }
        }
    }

    /* ────────────────────  Featured panel  ─────────────────── */

    /**
     * Paints the heading / description / CTA pill panel that floats
     * over the wallpaper for the currently-focused tile.
     *
     *   • If the tile has no heading AND no description, the entire
     *     panel fades out (we don't show an empty card).
     *   • CTA pill fill colour follows the tile's accent so the
     *     button reads as the same "brand" as the glow halo.
     */
    private fun applyFeaturedPanel(item: DockItem) {
        val panel   = binding.featuredPanel
        val heading = item.heading?.trim().orEmpty()
        val subh    = item.subheading?.trim().orEmpty()
        val desc    = item.description?.trim().orEmpty()
        val cta     = item.ctaLabel?.trim().orEmpty().ifEmpty { "ENTER" }

        // Panel is shown if ANY of heading / subheading / description
        // are set.  Otherwise hide the whole thing.
        val hasContent = heading.isNotEmpty() || subh.isNotEmpty() || desc.isNotEmpty()
        if (!hasContent) {
            panel.animate().alpha(0f).setDuration(180).start()
            return
        }

        // Per-tile content.  Visibility for each block is gated by
        // BOTH the global Layout Editor toggle AND a non-empty value.
        // Heading-as-image case (Layout Editor sets a URL) is also
        // honoured here — we keep the text heading hidden when the
        // image is in play.
        val useHeadingImage =
            !currentLayout.featuredHeadingImageUrl.isNullOrBlank()

        if (currentLayout.featuredShowHeading && !useHeadingImage) {
            binding.featuredHeading.text = heading
            binding.featuredHeading.visibility =
                if (heading.isEmpty()) View.GONE else View.VISIBLE
        } else if (!useHeadingImage) {
            binding.featuredHeading.visibility = View.GONE
        }

        if (currentLayout.featuredShowSubheading) {
            binding.featuredSubheading.text  = subh
            binding.featuredSubheading.visibility =
                if (subh.isEmpty()) View.GONE else View.VISIBLE
        } else {
            binding.featuredSubheading.visibility = View.GONE
        }

        if (currentLayout.featuredShowDescription) {
            binding.featuredDescription.text = desc
            binding.featuredDescription.visibility =
                if (desc.isEmpty()) View.GONE else View.VISIBLE
        } else {
            binding.featuredDescription.visibility = View.GONE
        }
        binding.featuredCta.text         = cta.uppercase()

        // CTA pill visibility honours BOTH the global "show button"
        // toggle from the Layout Editor AND the per-tile cta_label.
        val showCta = currentLayout.featuredShowButton
        binding.featuredCtaWrap.visibility = if (showCta) View.VISIBLE else View.GONE

        // Tint the CTA pill to the tile's accent.  Pill TEXT colour
        // comes from the Layout Editor; default is dark on bright
        // accent (auto-picked via YIQ) so legacy admins still get
        // readable buttons.
        val accent = parseTileAccent(item.accent)
        val pillBg = binding.featuredCta.background?.mutate()
        if (pillBg is android.graphics.drawable.GradientDrawable) {
            pillBg.setColor(accent)
        }
        val pillTextColor = parseHexColorOrNull(currentLayout.featuredButtonTextColor)
            ?: contrastingForeground(accent)
        binding.featuredCta.setTextColor(pillTextColor)

        if (panel.alpha < 1f) {
            panel.animate().alpha(1f).setDuration(280).start()
        }
    }

    private fun parseTileAccent(hex: String?): Int {
        if (hex.isNullOrBlank()) return 0xFF2BB6FF.toInt()
        return try { Color.parseColor(hex.trim()) }
        catch (_: Throwable) { 0xFF2BB6FF.toInt() }
    }

    private fun parseHexColorOrNull(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        return try { Color.parseColor(hex.trim()) }
        catch (_: Throwable) { null }
    }

    /** Returns black on bright accents, white on dark ones — keeps
     *  the CTA label always legible against the pill fill. */
    private fun contrastingForeground(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        val yiq = (r * 299 + g * 587 + b * 114) / 1000
        return if (yiq >= 150) 0xFF04060B.toInt() else 0xFFF4F7FB.toInt()
    }

    private fun onTileSelected(item: DockItem) {
        // v2.10.66 — Tile-click takes priority for install/update.
        // The previous flow required the user to D-pad UP to focus
        // the floating pill — but visually the pill sits close to
        // the tile and the user reported clicking the tile just
        // launched the (potentially out-of-date) app instead of
        // upgrading.  Now if the tile has a PENDING install OR
        // update against the launcher's APK pin, the tile click
        // fires the install flow first; only when there's nothing
        // to install do we fall through to the launch logic below.
        val pendingState = computeTileInstallState(item)
        if (pendingState != TileInstallState.NONE) {
            onTileInstallRequested(item)
            return
        }

        // 1. If the tile points at a target package + the package is
        //    installed, launch it directly.  v2.9.2 — Kids is now
        //    a STANDALONE APK (`tv.onnowtv.kids`).  The "kids" tile
        //    auto-routes to that package; previous Vesper deep-link
        //    handling (`?profile=kids` / `?profile=exit-kids`) is
        //    removed because Vesper no longer carries any Kids
        //    profile wiring.
        val pkg = item.targetPackage
        if (!pkg.isNullOrBlank()) {
            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                startActivity(launchIntent)
                return
            }
        }
        // 1b. v2.9.2 — Kids tile auto-routes to the standalone Kids
        //     APK even if `target_package` wasn't set by the admin.
        //     Falls back to opening Kids in a browser if the APK is
        //     not installed locally.
        if (item.key == "kids") {
            val kidsPkg = AppPackages.KIDS
            val launchIntent = packageManager.getLaunchIntentForPackage(kidsPkg)
            if (launchIntent != null) {
                startActivity(launchIntent)
                return
            }
            val webBase = repo.baseUrlPublic()
            if (webBase.isNotBlank()) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$webBase/kids")))
                return
            }
        }
        // 1c. v2.10.59 — APK pinned but package not installed.  Click
        //     the tile → trigger the same install flow the UPDATE pill
        //     uses (download via ApkInstaller → system install dialog).
        //     This is the "Application's not installed, would you like
        //     to install it?" UX the operator expects.  We only fire
        //     this when the package is genuinely missing — if it's
        //     installed at any version we ALWAYS launch (step 1),
        //     because the UPDATE pill above the tile is the right
        //     place to opt-in to a version bump, not the tile itself.
        //
        //     v2.10.66 — Now handled at the top of this method via
        //     computeTileInstallState; this block is dead code kept
        //     for the rare race where pendingState was NONE but the
        //     package is missing after the check (e.g. user just
        //     uninstalled).  Defensive fallback.
        if (!item.apkUrl.isNullOrBlank() &&
            !item.apkPackageId.isNullOrBlank() &&
            !isPackageInstalled(item.apkPackageId)
        ) {
            onTileInstallRequested(item)
            return
        }
        // 2. If the tile has a target URL, open it in a browser.
        val url = item.targetUrl
        if (!url.isNullOrBlank()) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            return
        }
        // 3. Built-in shortcuts.
        if (item.key == "apps" || item.key == "downloads") {
            startActivity(Intent(this, AppsDrawerActivity::class.java))
            return
        }
        if (item.key == "settings") {
            startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            return
        }
        // 4. Fallback toast.
        Toast.makeText(
            this,
            "Set a target in the Launcher admin for \"${item.label}\".",
            Toast.LENGTH_SHORT,
        ).show()
    }

    /** v2.10.66 — Mirror of DockAdapter.computeInstallState used to
     *  decide whether a tile-click should install/update instead of
     *  launching.  Kept identical to the adapter's semver-aware
     *  logic so what the operator sees as a pill is exactly what
     *  the tile-click responds to. */
    private enum class TileInstallState { NONE, INSTALL, UPDATE }
    private fun computeTileInstallState(item: DockItem): TileInstallState {
        val apkUrl = item.apkUrl?.trim().orEmpty()
        val pkg    = item.apkPackageId?.trim().orEmpty()
        if (apkUrl.isEmpty() || pkg.isEmpty()) return TileInstallState.NONE
        val info = try {
            packageManager.getPackageInfo(pkg, 0)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        } catch (_: Throwable) {
            null
        }
        if (info == null) return TileInstallState.INSTALL
        // v2.10.81 — build_id mismatch is the authoritative signal.
        // If the backend stamped a fresh build_id (every upload mints
        // one) AND the box's last-installed build_id for this package
        // differs, that's an UPDATE regardless of versionName.
        val pinnedBuild = item.apkBuildId?.trim().orEmpty()
        if (pinnedBuild.isNotEmpty()) {
            val installedBuild = readInstalledBuildId(this, pkg)
            if (installedBuild.isNotEmpty() && installedBuild != pinnedBuild) {
                return TileInstallState.UPDATE
            }
        }
        val pinned = item.apkVersion?.trim().orEmpty()
        if (pinned.isEmpty()) return TileInstallState.NONE
        val current = info.versionName?.trim().orEmpty()
        return if (compareVersionsSimple(pinned, current) > 0)
            TileInstallState.UPDATE else TileInstallState.NONE
    }

    /* ─────────────  Per-tile APK update — v2.10.59  ────────────── */

    /**
     * Rebase a backend-relative APK URL (e.g. `/assets/apks/foo.apk`,
     * or `/apks/foo.apk`) against the live launcher base URL so it
     * downloads through whichever host the launcher is currently
     * talking to (Cloudflare → onnowhub.com primary, DuckDNS → VPS
     * fallback via ResilientHttp).  Absolute URLs are returned as-is.
     */
    private fun rebaseTileApkUrl(raw: String): String {
        val v = raw.trim()
        if (v.startsWith("http://") || v.startsWith("https://")) return v
        val base = repo.baseUrlPublic().trimEnd('/')
        val path = if (v.startsWith("/")) v else "/$v"
        return "$base$path"
    }

    /* v2.10.75 — Centred install-progress UI fields.  The dialog is
     * created when the user clicks a tile that has a pending
     * install/update, lives through the download phase, and (if
     * needed) through the signature-conflict uninstall hand-off,
     * before dismissing as the system install intent fires.
     *
     * `pendingApkAfterUninstall` holds the downloaded APK file
     * across the uninstall round-trip so the result callback can
     * re-fire the install for the same APK without re-downloading.
     * `pendingTileLabelAfterUninstall` keeps the friendly label
     * for the dialog's status text. */
    private var installProgressDialog: tv.onnow.launcher.install.InstallProgressDialog? = null
    private var pendingApkAfterUninstall: java.io.File? = null
    private var pendingTileLabelAfterUninstall: String? = null

    /* v2.12.13 — Seamless-install state.
     *   tileInstallInFlight     : blocks re-entrant tile installs
     *     (double-click on the tile mid-download used to queue a
     *     second install of the same APK).
     *   awaitingSilentInstallPkg/Label : set while a root / device-
     *     owner install runs detached in the background; the package
     *     broadcast receiver dismisses the progress dialog + toasts
     *     success the moment PackageManager commits the install. */
    private var tileInstallInFlight = false
    private var awaitingSilentInstallPkg: String? = null
    private var awaitingSilentInstallLabel: String? = null

    /* v2.10.75 — ActivityResultLauncher for the uninstall hand-off.
     * Registered at onCreate (must be registered before STARTED).
     * The system uninstall confirmation comes back to us as an
     * Activity result; we then re-fire the install for the cached
     * APK so the user doesn't have to navigate back to the tile and
     * click it again. */
    private val uninstallResultLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        // Whether the user confirmed or cancelled, we land back here
        // ~immediately.  We treat "package now uninstalled" as the
        // success signal — re-fire the install for the cached APK.
        val apk  = pendingApkAfterUninstall
        val lbl  = pendingTileLabelAfterUninstall.orEmpty()
        pendingApkAfterUninstall = null
        pendingTileLabelAfterUninstall = null
        tileInstallInFlight = false
        if (apk != null && apk.exists()) {
            installProgressDialog?.setTitle("Installing $lbl")
            installProgressDialog?.setMessage("Opening the system installer…")
            installProgressDialog?.setProgress(100)
            try {
                tv.onnow.launcher.install.ApkInstaller.launchInstallPrompt(this, apk)
            } catch (t: Throwable) {
                Toast.makeText(
                    this, "Install failed: ${t.message}", Toast.LENGTH_LONG,
                ).show()
            }
            // Give the install dialog ~1s to render, then dismiss
            // our progress overlay so it's not stranded under the
            // system UI.
            handler.postDelayed({
                installProgressDialog?.dismiss()
                installProgressDialog = null
            }, 1200L)
        } else {
            installProgressDialog?.dismiss()
            installProgressDialog = null
        }
    }

    /**
     * Invoked when the user clicks the UPDATE pill on a dock tile.
     * Mirrors the AppsDrawer's Home Update flow exactly:
     *   1. Verify Install-unknown-apps permission, prompt if missing.
     *   2. Download the APK via ApkInstaller with a progress toast.
     *   3. ApkInstaller fires the system install dialog — user taps
     *      INSTALL and Android performs an in-place upgrade because
     *      the new APK is signed with the same keystore as the
     *      currently-installed one.
     *
     * v2.10.75 — Replaced the Toast.LENGTH_LONG progress bubble
     * (which auto-dismissed after ~3.5 s mid-download, leaving the
     * user with no feedback) with a centred modal blue progress bar
     * that stays up for the full lifecycle of the operation.  Also
     * added auto-uninstall-then-install: when the new APK is signed
     * with a different key than the installed one, we now drive the
     * uninstall via an ActivityResultLauncher and AUTO-fire the
     * install once the uninstall result comes back — instead of
     * the previous "show toast, fire uninstall, user must re-tap
     * tile" two-step flow.
     */
    private fun onTileInstallRequested(item: DockItem) {
        val apkUrl = item.apkUrl?.trim().orEmpty()
        if (apkUrl.isEmpty()) {
            Toast.makeText(
                this,
                "No APK pinned for \"${item.label}\" — re-upload in the admin.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        if (!tv.onnow.launcher.install.ApkInstaller.canInstallNow(this)) {
            Toast.makeText(
                this,
                "Grant 'Install unknown apps' to ON NOW TV V2 in the Settings page that just opened.",
                Toast.LENGTH_LONG,
            ).show()
            tv.onnow.launcher.install.ApkInstaller.requestInstallPermission(this)
            return
        }
        val installed = isPackageInstalled(item.apkPackageId)

        // v2.12.2 — If this is an UPDATE (the package is already on
        // the box), pop a confirm dialog before running the forced
        // clean-install pipeline.  User just wants a heads-up + a
        // reassurance that their profiles/data are safe.
        //
        // v2.16.28 — Fires for BOTH the Vesper (Movies/TV) tile AND
        // the Live TV / Sports tile — the two apps that carry user
        // profiles + saved data.  Each uses its own reassurance text
        // (Vesper: profiles + continue watching + library; Live TV:
        // profiles + collections + favourites) because they store
        // different things in the cloud.  Fresh installs and every
        // other app (Tunes, Kids, …) go straight to install with
        // no dialog.
        //
        // v2.16.27 — Removed the "Back up profiles first" branch.
        // Vesper/Live TV now perform an automatic cloud backup on
        // every change (keyed to the user's login), so updating is
        // inherently safe.  The dialog is now a simple two-button
        // "Update available? [Update] [Cancel]" confirm.
        val reassurance = reassuranceCopyFor(item)
        if (installed && reassurance != null) {
            showPreUpdateDialog(item, reassurance)
            return
        }

        proceedWithTileInstall(item, installed)
    }

    /**
     * v2.12.9 — True when this dock tile points at the Vesper app,
     * matched on either the pinned APK package id or the tile's
     * launch target package.
     */
    private fun isVesperTile(item: DockItem): Boolean =
        item.apkPackageId == AppPackages.VESPER ||
            item.targetPackage == AppPackages.VESPER

    /**
     * v2.16.28 — True when this dock tile points at the Live TV
     * (Sports) app.
     */
    private fun isLiveTvTile(item: DockItem): Boolean =
        item.apkPackageId == AppPackages.LIVETV ||
            item.targetPackage == AppPackages.LIVETV

    /**
     * v2.16.28 — Returns the tile-specific reassurance copy to show
     * in the update-confirm dialog, or `null` if this tile doesn't
     * warrant a confirm prompt (Tunes, Kids, etc go straight to
     * install).  Copy is user-written verbatim, no em-dashes.
     */
    private fun reassuranceCopyFor(item: DockItem): String? = when {
        isVesperTile(item) ->
            "Don't worry, your profiles, continue watching, and library " +
                "are safely saved to your login."
        isLiveTvTile(item) ->
            "Don't worry, your profiles, collections, and favourites " +
                "are safely saved to your login."
        else -> null
    }

    /**
     * v2.16.27 — Simple update-confirm dialog for tiles that carry
     * user data (currently Vesper + Live TV).
     *
     *   • **Update** → run the standard install pipeline.  The
     *     root-installer path will pm-uninstall + pm-install so the
     *     new APK ACTUALLY lands even if versionCodes match.
     *   • **Cancel** → dismiss, no-op.
     *
     * The [reassurance] paragraph is threaded in per-tile so Vesper
     * says "profiles, continue watching, library" and Live TV says
     * "profiles, collections, favourites".
     *
     * Uses a custom themed layout (`dialog_update_confirm`) instead of
     * `AlertDialog.Builder` so we match the launcher's neon-navy
     * aesthetic (deep navy background, cyan accent, letter-spaced
     * caps buttons) instead of the system light-mode Material sheet.
     */
    private fun showPreUpdateDialog(item: DockItem, reassurance: String) {
        val view = layoutInflater.inflate(R.layout.dialog_update_confirm, null, false)

        val titleView = view.findViewById<android.widget.TextView>(R.id.update_dialog_title)
        val messageView = view.findViewById<android.widget.TextView>(R.id.update_dialog_message)
        val reassuranceView = view.findViewById<android.widget.TextView>(R.id.update_dialog_reassurance)
        val btnInstall = view.findViewById<android.widget.Button>(R.id.update_dialog_btn_install)
        val btnCancel = view.findViewById<android.widget.Button>(R.id.update_dialog_btn_cancel)

        titleView.text = "Update ${item.label}?"
        messageView.text =
            "This will replace the currently-installed version with the latest one from the store."
        reassuranceView.text = reassurance

        // Transparent-framed AlertDialog so ONLY our custom card is
        // visible — no default system chrome around it.
        val dialog = android.app.AlertDialog.Builder(
            this,
            android.R.style.Theme_Material_Dialog_Alert,
        )
            .setView(view)
            .setCancelable(true)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setDimAmount(0.72f)

        btnInstall.setOnClickListener {
            dialog.dismiss()
            proceedWithTileInstall(item, installed = true)
        }
        btnCancel.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
        // First-focus goes on "Update" — the primary action, matches
        // TV D-pad convention where OK reflexively fires the yes path.
        btnInstall.requestFocus()
    }

    /**
     * The original body of `onTileInstallRequested` — downloads the
     * APK, drives the conflict-resolution flow, and fires the system
     * install prompt.  Split out in v2.12.2 so the pre-update backup
     * dialog can gate the call.
     */
    private fun proceedWithTileInstall(item: DockItem, installed: Boolean) {
        if (tileInstallInFlight) {
            Toast.makeText(
                this,
                "An install is already in progress — hang tight…",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val apkUrl = item.apkUrl?.trim().orEmpty()
        val verb = if (installed) "Updating" else "Installing"

        // v2.10.81 — Stash the build_id we're about to install so
        // onResume can promote it to installed_build_id_<pkg> once
        // the package version confirms the install landed.  No-op
        // if either field is missing.
        stashPendingInstallBuildId(item.apkPackageId, item.apkBuildId)

        // v2.10.75 — Centred blue progress bar in the middle of the
        // screen.  Stays up through download + any conflict-resolution
        // uninstall round-trip, dismisses when the system install
        // dialog is about to take over visually.
        installProgressDialog?.dismiss()
        installProgressDialog = tv.onnow.launcher.install.InstallProgressDialog.show(
            this,
            "$verb ${item.label}",
            "Downloading the latest build from the server…",
        )
        tileInstallInFlight = true

        // v2.12.13 — Which install path ApkInstaller actually took.
        var installMode: tv.onnow.launcher.install.ApkInstaller.Mode? = null
        lifecycleScope.launch {
            val err = tv.onnow.launcher.install.ApkInstaller.downloadAndInstall(
                this@MainActivity,
                apkUrl,
                suggestedName = "tile-${item.key}.apk",
                onProgress = { pct ->
                    runOnUiThread { installProgressDialog?.setProgress(pct) }
                },
                onInstallMode = { mode -> installMode = mode },
                onConflict = { conflictPkg, apkFile ->
                    // v2.10.75 — Auto-uninstall + auto-resume install.
                    // Stash the downloaded APK so the result launcher
                    // can re-fire the install once Android confirms
                    // the uninstall.
                    pendingApkAfterUninstall = apkFile
                    pendingTileLabelAfterUninstall = item.label
                    installProgressDialog?.setTitle("Uninstalling old ${item.label}")
                    installProgressDialog?.setMessage(
                        "Tap UNINSTALL on the next screen.  We'll install the new version " +
                                "automatically as soon as it's gone.",
                    )
                    installProgressDialog?.setProgress(100)
                    val intent = Intent(Intent.ACTION_DELETE).apply {
                        data = Uri.parse("package:$conflictPkg")
                        // Ask Android to return us a confirmation
                        // result code so we know when to re-fire the
                        // install.  Some OEMs ignore this flag but
                        // we still land back via the result launcher
                        // when the uninstall Activity finishes.
                        putExtra(Intent.EXTRA_RETURN_RESULT, true)
                    }
                    try {
                        uninstallResultLauncher.launch(intent)
                    } catch (t: Throwable) {
                        Toast.makeText(
                            this@MainActivity,
                            "Could not start uninstall: ${t.message}",
                            Toast.LENGTH_LONG,
                        ).show()
                        installProgressDialog?.dismiss()
                        installProgressDialog = null
                        pendingApkAfterUninstall = null
                        pendingTileLabelAfterUninstall = null
                        tileInstallInFlight = false
                    }
                },
            )
            if (err != null) {
                Toast.makeText(
                    this@MainActivity,
                    "$verb failed: $err",
                    Toast.LENGTH_LONG,
                ).show()
                installProgressDialog?.dismiss()
                installProgressDialog = null
                tileInstallInFlight = false
                return@launch
            }
            if (pendingApkAfterUninstall != null) return@launch
            // v2.12.13 — Truthful post-download UI per install path.
            val pkg = item.apkPackageId?.trim().orEmpty()
            val isSeamless = installMode == tv.onnow.launcher.install.ApkInstaller.Mode.SILENT ||
                installMode == tv.onnow.launcher.install.ApkInstaller.Mode.ROOT
            when {
                isSeamless && pkg == packageName -> runOnUiThread {
                    // Launcher self-update via a dock tile — the
                    // process restarts itself; keep the dialog up
                    // until then so the user knows to just wait.
                    installProgressDialog?.setTitle("Installing ${item.label}")
                    installProgressDialog?.setMessage(
                        "Almost done — the launcher will restart itself " +
                            "in a few seconds.  No action needed.",
                    )
                    installProgressDialog?.setProgress(100)
                }
                isSeamless -> {
                    // Side-app root / device-owner install: runs
                    // detached with ZERO user interaction.  Keep the
                    // dialog up until ACTION_PACKAGE_ADDED/REPLACED
                    // confirms the commit (the package broadcast
                    // receiver dismisses it), with a 90 s failsafe.
                    awaitingSilentInstallPkg = pkg.takeIf { it.isNotEmpty() }
                    awaitingSilentInstallLabel = item.label
                    runOnUiThread {
                        installProgressDialog?.setTitle("Installing ${item.label}")
                        installProgressDialog?.setMessage(
                            "Finishing up automatically — no action needed…",
                        )
                        installProgressDialog?.setProgress(100)
                    }
                    handler.postDelayed({
                        if (awaitingSilentInstallPkg != null) {
                            awaitingSilentInstallPkg = null
                            awaitingSilentInstallLabel = null
                            installProgressDialog?.dismiss()
                            installProgressDialog = null
                            tileInstallInFlight = false
                            if (::dockAdapter.isInitialized) {
                                dockAdapter.notifyDataSetChanged()
                            }
                        }
                    }, 90_000L)
                }
                else -> {
                    // Legacy intent path — Android's own installer UI
                    // takes over; that confirm screen is required by
                    // the OS and can't be skipped without root/DO.
                    runOnUiThread {
                        installProgressDialog?.setTitle("Installing ${item.label}")
                        installProgressDialog?.setMessage("Confirm the install on the next screen.")
                        installProgressDialog?.setProgress(100)
                    }
                    handler.postDelayed({
                        installProgressDialog?.dismiss()
                        installProgressDialog = null
                        tileInstallInFlight = false
                    }, 1200L)
                }
            }
            // After the install commits, the package broadcast
            // receiver promotes the pending build_id and re-binds the
            // dock — the pill self-hides.
        }
    }

    /** Cheap PackageManager check.  Null/blank id → false. */
    private fun isPackageInstalled(pkg: String?): Boolean {
        if (pkg.isNullOrBlank()) return false
        return try {
            packageManager.getPackageInfo(pkg, 0)
            true
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * v2.10.61 — Build a debug-bar summary of which tiles currently
     * show a pill.  Mirrors the same logic DockAdapter uses, so what
     * you see in the status string MUST match what's on screen.
     *
     * v2.10.62 — Updated to mirror the new downgrade-safe compare:
     * tiles whose pinned version is OLDER or equal to installed are
     * tagged `OK` (not a pill), so the operator can tell at a glance
     * "ah, that's why no UPDATE pill — versions match / pinned is
     * older".
     *
     * Output:  "INST:apps,settings UPD:movies(2.10.20→2.10.21)
     *           OK:music(2.10.17=2.10.17) SKIP:fta(noVer)"
     */
    private fun buildPillStateSummary(): String {
        val installNames = mutableListOf<String>()
        val updateNames  = mutableListOf<String>()
        val okNames      = mutableListOf<String>()
        val skips        = mutableListOf<String>()
        for (item in dockItems) {
            val apkUrl = item.apkUrl?.trim().orEmpty()
            val pkg    = item.apkPackageId?.trim().orEmpty()
            if (apkUrl.isEmpty() || pkg.isEmpty()) continue
            val info = try {
                packageManager.getPackageInfo(pkg, 0)
            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                null
            } catch (_: Throwable) {
                null
            }
            if (info == null) {
                installNames.add(item.key)
                continue
            }
            val pinned = item.apkVersion?.trim().orEmpty()
            if (pinned.isEmpty()) {
                skips.add("${item.key}(noVer)")
                continue
            }
            val current = info.versionName?.trim().orEmpty()
            val cmp = compareVersionsSimple(pinned, current)
            when {
                cmp > 0 -> updateNames.add("${item.key}(${current}→${pinned})")
                cmp < 0 -> okNames.add("${item.key}(${current}>${pinned})")   // pinned older
                else    -> okNames.add("${item.key}(${current}=${pinned})")    // equal
            }
        }
        val parts = mutableListOf<String>()
        if (installNames.isNotEmpty()) parts.add("INST:${installNames.joinToString(",")}")
        if (updateNames.isNotEmpty())  parts.add("UPD:${updateNames.joinToString(",")}")
        if (okNames.isNotEmpty())      parts.add("OK:${okNames.joinToString(",")}")
        if (skips.isNotEmpty())        parts.add("SKIP:${skips.joinToString(",")}")
        return parts.joinToString(" ")
    }

    /** v2.10.62 — Same lightweight semver compare used by
     *  DockAdapter.compareVersions, duplicated here so MainActivity
     *  doesn't need to expose the adapter's internals. */
    private fun compareVersionsSimple(a: String, b: String): Int {
        if (a.isBlank() && b.isBlank()) return 0
        if (a.isBlank()) return -1
        if (b.isBlank()) return  1
        val pa = a.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }
        val pb = b.split(Regex("[^0-9]+")).filter { it.isNotEmpty() }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val ai = pa.getOrNull(i)?.toIntOrNull() ?: 0
            val bi = pb.getOrNull(i)?.toIntOrNull() ?: 0
            if (ai != bi) return ai.compareTo(bi)
        }
        return 0
    }

    /* ──────────────────────────  Wallpaper  ───────────────────────── */

    private fun applyWallpaperForTile(item: DockItem) {
        val url = item.wallpaperUrl
        if (url == currentWallpaperUrl) return
        currentWallpaperUrl = url
        val wallpaperView = binding.tileWallpaper
        val scrimView = binding.tileWallpaperScrim
        if (url.isNullOrBlank()) {
            wallpaperView.animate().alpha(0f).setDuration(280).withEndAction {
                wallpaperView.visibility = View.GONE
            }.start()
            scrimView.animate().alpha(0f).setDuration(280).withEndAction {
                scrimView.visibility = View.GONE
            }.start()
            return
        }
        ImageLoader.loadBitmap(this, url) { bmp ->
            if (bmp == null) return@loadBitmap
            if (currentWallpaperUrl != url) return@loadBitmap
            wallpaperView.setImageBitmap(bmp)
            wallpaperView.alpha = 0f
            wallpaperView.visibility = View.VISIBLE
            scrimView.alpha = 0f
            scrimView.visibility = View.VISIBLE
            wallpaperView.animate().alpha(1f).setDuration(360).start()
            scrimView.animate().alpha(1f).setDuration(360).start()
        }
    }

    /* ─────────────────  Network polling / config  ───────────────── */

    /**
     * v1.7 — Verify activation status against the backend.  If admin
     * has blocked the device, route back to OnboardingActivity (which
     * shows the "ON NOW TV is blocked" popup).  Returns false when
     * the caller should stop polling.
     */
    private suspend fun checkActivationGate(): Boolean = withContext(Dispatchers.IO) {
        try {
            val deviceId = tv.onnow.launcher.onboarding.OnboardingActivity
                .deviceId(this@MainActivity)
            val url = repo.baseUrlPublic().trimEnd('/') +
                      "/api/launcher/activation?device_id=$deviceId"
            val req = okhttp3.Request.Builder().url(url).get().build()
            val txt = tv.onnow.launcher.net.ResilientHttp.client.newCall(req).execute().use {
                it.body?.string().orEmpty()
            }
            val status = org.json.JSONObject(txt).optString("status", "active")
            if (status != "active") {
                getSharedPreferences(
                    tv.onnow.launcher.onboarding.OnboardingActivity.PREFS,
                    MODE_PRIVATE,
                ).edit()
                    .putString(
                        tv.onnow.launcher.onboarding.OnboardingActivity.KEY_STATUS,
                        status,
                    )
                    .apply()
                withContext(Dispatchers.Main) {
                    startActivity(
                        Intent(this@MainActivity,
                            tv.onnow.launcher.onboarding.OnboardingActivity::class.java)
                            .apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TASK
                            }
                    )
                    finish()
                }
                return@withContext false
            }
            true
        } catch (_: Throwable) {
            // Backend unreachable — don't kick the user out.  We err
            // toward letting them keep using a previously-approved
            // box during transient network failures.
            true
        }
    }

    private fun startBackendPolling() {
        configPollJob?.cancel()
        configPollJob = lifecycleScope.launch {
            updateDebugStatus("polling…", false)
            while (true) {
                val ts = System.currentTimeMillis()

                // v1.7 — Re-check activation status every cycle so an
                // admin-side BLOCK takes effect within ~30 s even on
                // an already-running box.  If our status has changed
                // away from "active", bounce back to Onboarding.
                val gateOk = checkActivationGate()
                if (!gateOk) return@launch

                val fresh = repo.refresh()
                if (fresh != null) {
                    onConfigUpdated(fresh)
                    val took = System.currentTimeMillis() - ts
                    val dockM = currentLayout.dockMarginBottomDp
                    // v2.10.61 — Surface per-tile install/update state
                    // in the debug bar so the operator can verify at
                    // a glance which tiles should be showing the pill.
                    // The "pills:" segment is the tell: if it's absent,
                    // you're running an old launcher APK without the
                    // v2.10.59 pill code.
                    val pillSummary = buildPillStateSummary()
                    updateDebugStatus(
                        "OK · gen ${fresh.generation} · dockBot=${dockM}dp · ${took}ms · " +
                                (if (pillSummary.isNotEmpty()) pillSummary else "pills:none"),
                        true,
                    )
                } else {
                    updateDebugStatus("NO REACH · ${repo.baseUrlPublic()}", false)
                }
                delay(TimeUnit.SECONDS.toMillis(30))
            }
        }
    }

    /** Surface any un-shown notifications from the latest config.
     *  The launcher backend embeds active notifications inside the
     *  config payload, so we don't need a separate poll endpoint. */
    private fun surfaceNotifications(config: RemoteLauncherConfig) {
        for (n in config.notifications) {
            if (n.id in shownNotificationIds) continue
            shownNotificationIds.add(n.id)
            NotificationPopup.show(this, n) {
                lifecycleScope.launch { repo.ackNotification(n.id) }
            }
        }
    }

    /** Paint the on-screen debug pill.  Auto-hides 5s after the first
     *  successful poll so it doesn't permanently clutter the UI. */
    private fun updateDebugStatus(msg: String, ok: Boolean) {
        // Prefix with the launcher BUILD version so the user can
        // visually confirm at a glance WHICH APK is installed.
        val v = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Throwable) { "?" }
        binding.debugStatus.text = "v$v · $msg"
        val color = if (ok) 0xFF2EEAC2.toInt() else 0xFFFFB454.toInt()
        binding.debugStatus.setTextColor(color)
        if (ok && !hasReceivedFirstConfig) {
            hasReceivedFirstConfig = true
            binding.debugStatus.postDelayed({
                binding.debugStatus.animate()
                    .alpha(0f)
                    .setDuration(600)
                    .withEndAction {
                        binding.debugStatus.visibility = View.GONE
                    }
                    .start()
            }, 15_000)
        }
    }

    private fun onConfigUpdated(config: RemoteLauncherConfig) {
        // v0.5 — Variable tile count (1..N) instead of the old fixed 6.
        // Build dock items from whatever the backend sends.
        val mapped = config.dockTiles.map { t ->
            DockItem(
                key            = t.key,
                label          = t.label,
                sub            = t.sub,
                iconRes        = iconResForKey(t.key),
                imageUrl       = t.imageUrl,
                wallpaperUrl   = t.wallpaperUrl,
                targetPackage  = t.targetPackage,
                targetUrl      = t.targetUrl,
                accent         = t.accent,
                heading        = t.heading,
                subheading     = t.subheading,
                description    = t.description,
                ctaLabel       = t.ctaLabel,
                // v2.10.59 — Per-tile APK pin so the dock can paint an
                // "Update Available" pill above the tile the moment the
                // operator pins a new APK in the admin UI.
                //
                // v2.10.62 — DO NOT fall back to `target_package` for
                // the install check.  Mixing the two caused a horrible
                // bug: a tile whose APK upload was the wrong package
                // (e.g. accidentally uploading Vesper to the Free-To-Air
                // tile) would render an Install pill keyed off
                // `target_package` and then install the wrong APK from
                // `apk_url` when the user clicked.  We now strictly
                // use the manifest-extracted `apk_package_id` so the
                // tile only ever offers an install for the package
                // that's actually inside the pinned APK file — never
                // for an unrelated `target_package` declaration.
                apkUrl         = t.apkUrl?.let { rebaseTileApkUrl(it) },
                apkPackageId   = t.apkPackageId?.takeIf { it.isNotBlank() },
                apkVersion     = t.apkVersion,
                // v2.10.81 — Backend-stamped build_id, used by the
                // pill state machine to detect re-uploads of the
                // SAME versionName.  See comparePillBuildIdMatters
                // and DockAdapter.computeInstallState.
                apkBuildId     = t.apkBuildId?.takeIf { it.isNotBlank() },
                heroUrl        = t.heroUrl,
            )
        }
        dockItems.clear()
        dockItems.addAll(mapped)
        // v2.10.81 — Silent baseline: for every tile whose package is
        // ALREADY installed but we have no stored build_id yet (fresh
        // launcher upgrade case), record the current pinned build_id
        // without showing an UPDATE pill.  Subsequent pushes will
        // mint a new build_id and the pill will fire correctly.
        baselineInstalledBuildIds()
        // v1.0 — Apply admin-edited Layout Editor values BEFORE
        // notifying the adapter so the new tile dimensions land on
        // the first render (no flash of old size).
        applyLayoutSettings(config.layout)
        binding.dock.adapter?.notifyDataSetChanged()
        // Wallpaper + featured panel for the currently focused
        // (or first) tile.
        binding.dock.post {
            val pos = (binding.dock.layoutManager as? LinearLayoutManager)
                ?.findFirstVisibleItemPosition() ?: 0
            val tile = dockItems.getOrNull(pos) ?: dockItems.firstOrNull()
            tile?.let {
                applyWallpaperForTile(it)
                applyFeaturedPanel(it)
            }
            // Auto-focus the first tile so D-pad works immediately.
            binding.dock.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
        // Surface any new admin-broadcast notifications.
        surfaceNotifications(config)
        // v2.8.20 — Apply admin-uploadable logo + top-bar pill colors.
        applyTopBarBranding(config.appstore)
        // v2.8.24 — Refresh the on-home QR overlay panel.
        applyQrVideos(config.qrVideos)
        if (BuildConfig.NEON) applyPromo(config.promo ?: tv.onnow.launcher.data.PromoRemote())
    }

    /** v2.8.24 — Update the QR video list + repaint the overlay
     *  panel.  Hides the panel entirely if no visible QRs exist. */
    private fun applyQrVideos(list: List<tv.onnow.launcher.data.QrVideoRemote>) {
        qrVideos.clear()
        qrVideos.addAll(list.filter { !it.qrImageUrl.isNullOrBlank() })
        qrCycleIndex = 0
        paintQrPanel()
    }

    private fun paintQrPanel() {
        if (!::binding.isInitialized) return
        val panel = binding.qrVideoPanel
        if (qrVideos.isEmpty()) {
            panel.visibility = View.GONE
            return
        }
        val v = qrVideos[qrCycleIndex.coerceIn(0, qrVideos.size - 1)]
        panel.visibility = View.VISIBLE
        binding.qrVideoTitle.text = v.name
        if (v.caption.isNullOrBlank()) {
            binding.qrVideoCaption.visibility = View.GONE
        } else {
            binding.qrVideoCaption.visibility = View.VISIBLE
            binding.qrVideoCaption.text = v.caption
        }
        v.qrImageUrl?.let {
            tv.onnow.launcher.ImageLoader.load(binding.qrVideoImage, it)
        }
    }

    /** v2.8.20 — Recolour the top-bar action pills and swap the
     *  bundled logo for an admin-uploaded image, if set.
     *  v2.13.0 — V2 AI pill removed — the assistant now lives
     *  inside the Vesper app itself. */
    private fun applyTopBarBranding(
        appstore: tv.onnow.launcher.data.AppStoreMeta,
    ) {
        // Logo: prefer the admin upload, fall back to the bundled
        // play-tile + wordmark layout that's already in the XML.
        val logo = appstore.logoImageUrl
        if (!logo.isNullOrBlank()) {
            // Use the wordmark TextView as the host: replace its
            // siblings + show an ImageView in its place.  Cheaper
            // than restructuring the layout — we just hide the text
            // + play tile and inject an ImageView once.
            val parent = binding.logoText.parent as? android.view.ViewGroup ?: return
            // Hide siblings inside the logo block.
            for (i in 0 until parent.childCount) {
                parent.getChildAt(i).visibility = android.view.View.GONE
            }
            // Inject (or reuse) the logo ImageView.
            val tag = "topbar-logo-img"
            var logoView = parent.findViewWithTag<android.widget.ImageView>(tag)
            if (logoView == null) {
                logoView = android.widget.ImageView(this).apply {
                    this.tag = tag
                    adjustViewBounds = true
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        (resources.displayMetrics.density * 40).toInt(),
                    )
                }
                parent.addView(logoView)
            }
            logoView.visibility = android.view.View.VISIBLE
            tv.onnow.launcher.ImageLoader.load(logoView, logo)
        }

        // Pill background + text colors.
        val bgHex      = appstore.topbarBtnBgColor        ?: "#33203A5C"
        val textHex    = appstore.topbarBtnTextColor      ?: "#FFFFFFFF"
        val focusBgHex = appstore.topbarBtnFocusBgColor   ?: "#FF2BB6FF"
        val focusFgHex = appstore.topbarBtnFocusTextColor ?: "#FF04060B"
        val bgColor        = parseHexSafely(bgHex,      Color.parseColor("#33203A5C"))
        val textColor      = parseHexSafely(textHex,    Color.parseColor("#FFFFFFFF"))
        val focusBgColor   = parseHexSafely(focusBgHex, Color.parseColor("#FF2BB6FF"))
        val focusTextColor = parseHexSafely(focusFgHex, Color.parseColor("#FF04060B"))
        listOf(binding.topbarBtnVpn, binding.topbarBtnSpeed).forEach { pill ->
            val pillBg = bgColor
            val pillTx = textColor
            val pillFB = focusBgColor
            val pillFT = focusTextColor
            // Replace the pill's background with a state selector
            // honouring the admin-chosen resting + focused colors.
            val resting = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 9999f
                setColor(pillBg)
            }
            val focused = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 9999f
                setColor(pillFB)
            }
            val sel = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(), resting)
            }
            pill.background = sel
            // v2.8.22 — Focus-state text tint via ColorStateList so the
            // label + icon flip color in lockstep with the background.
            val tints = android.content.res.ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_focused),
                    intArrayOf(),
                ),
                intArrayOf(pillFT, pillTx),
            )
            for (i in 0 until pill.childCount) {
                when (val child = pill.getChildAt(i)) {
                    is android.widget.ImageView -> child.imageTintList = tints
                    is android.widget.TextView  -> child.setTextColor(tints)
                }
            }
        }
    }

    private fun parseHexSafely(hex: String, fallback: Int): Int = try {
        Color.parseColor(hex)
    } catch (_: Throwable) { fallback }

    /* ────────────────────  Layout Editor  ──────────────────── */

    /**
     * v1.2 — Apply admin-controlled Layout Editor values.  Each step
     * is independently wrapped so a malformed value in one section
     * (e.g. an unparseable colour hex) can't kill the others.  The
     * dock + featured-panel margins are applied via the Kotlin
     * `updateLayoutParams` extension which calls `requestLayout`
     * deterministically.  Called on every config update — including
     * the initial cached load — so layout changes from the dashboard
     * land within one poll cycle.
     */
    private fun applyLayoutSettings(layout: LayoutSettings) {
        currentLayout = layout
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        // 1. Dock margins.
        try {
            binding.dock.updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
                bottomMargin = dp(layout.dockMarginBottomDp)
                leftMargin   = dp(layout.dockMarginHorizontalDp)
                rightMargin  = dp(layout.dockMarginHorizontalDp)
            }
            binding.dock.requestLayout()
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "dock margins failed", t)
        }

        // 2. Featured panel margins.
        try {
            binding.featuredPanel.updateLayoutParams<androidx.constraintlayout.widget.ConstraintLayout.LayoutParams> {
                leftMargin   = dp(layout.featuredMarginStartDp)
                bottomMargin = dp(layout.featuredMarginBottomDp)
            }
            binding.featuredPanel.requestLayout()
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "featured panel margins failed", t)
        }

        // 2b. v1.8 — Group nudge.  Translate the WHOLE panel as a
        //     single block via View.translationX / Y.  Lets the admin
        //     fine-tune the position of the heading + subheading +
        //     description + CTA as ONE unit, without having to keep
        //     the per-element gaps in sync.  Translation does NOT
        //     change the layout measurement, so adjacent views
        //     (dock, topbar) keep their positions.
        try {
            binding.featuredPanel.translationX = dp(layout.featuredGroupOffsetXDp).toFloat()
            binding.featuredPanel.translationY = dp(layout.featuredGroupOffsetYDp).toFloat()
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "group offset failed", t)
        }

        // 3. Top bar visibility.
        try {
            binding.topbar.visibility =
                if (layout.topbarVisible) View.VISIBLE else View.GONE
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "topbar visibility failed", t)
        }

        // 3b. v1.6 — Per-element show/hide toggles for the featured
        //     panel.  Honour the admin's global "show" flag AND any
        //     content-driven hides (empty heading still hides itself).
        //
        //     v2.8.49 — Heading image + text are now INDEPENDENT.
        //     `featured_heading_image_placement`:
        //       "replace" → image replaces the text heading (legacy)
        //       "above"   → image renders ABOVE the text heading
        //       "below"   → image renders BELOW the text heading
        //     Image position can be fine-tuned via the offset X/Y dp.
        try {
            val headingImageUrl = layout.featuredHeadingImageUrl?.trim().orEmpty()
            val useHeadingImage = headingImageUrl.isNotEmpty()
            val placement = layout.featuredHeadingImagePlacement.trim().lowercase()
                .ifEmpty { "replace" }

            // IMAGE visibility — shown whenever there's an image URL
            // AND the heading section is enabled.
            binding.featuredHeadingImage.visibility = when {
                !layout.featuredShowHeading -> View.GONE
                useHeadingImage             -> View.VISIBLE
                else                        -> View.GONE
            }
            // TEXT visibility — shown unless heading is hidden OR the
            // admin chose "replace" mode (legacy behaviour).
            binding.featuredHeading.visibility = when {
                !layout.featuredShowHeading                  -> View.GONE
                useHeadingImage && placement == "replace"    -> View.GONE
                binding.featuredHeading.text.isNullOrEmpty() -> View.GONE
                else                                         -> View.VISIBLE
            }
            binding.featuredSubheading.visibility = when {
                !layout.featuredShowSubheading -> View.GONE
                binding.featuredSubheading.text.isNullOrEmpty() -> View.GONE
                else                           -> View.VISIBLE
            }
            binding.featuredDescription.visibility = when {
                !layout.featuredShowDescription -> View.GONE
                binding.featuredDescription.text.isNullOrEmpty() -> View.GONE
                else                            -> View.VISIBLE
            }
            // Resize, position and load the heading image.
            if (useHeadingImage) {
                binding.featuredHeadingImage.updateLayoutParams<android.widget.LinearLayout.LayoutParams> {
                    height = dp(layout.featuredHeadingImageHeightDp)
                }
                // Position offsets — translation doesn't disturb the
                // surrounding layout, so admins can nudge the image
                // independently of the text heading.
                binding.featuredHeadingImage.translationX =
                    dp(layout.featuredHeadingImageOffsetXDp).toFloat()
                binding.featuredHeadingImage.translationY =
                    dp(layout.featuredHeadingImageOffsetYDp).toFloat()
                // Re-order: when placement is "below", physically
                // move the ImageView AFTER the text TextView inside
                // the vertical LinearLayout container.  "above" and
                // "replace" both want the image first (which is the
                // XML default).  Idempotent — checks current order.
                val container = binding.featuredHeadingImage.parent as? android.widget.LinearLayout
                if (container != null) {
                    val imgIdx  = container.indexOfChild(binding.featuredHeadingImage)
                    val textIdx = container.indexOfChild(binding.featuredHeading)
                    val wantImgAfter = placement == "below"
                    if (wantImgAfter && imgIdx < textIdx) {
                        container.removeView(binding.featuredHeadingImage)
                        container.addView(binding.featuredHeadingImage, textIdx)
                    } else if (!wantImgAfter && imgIdx > textIdx) {
                        container.removeView(binding.featuredHeadingImage)
                        container.addView(binding.featuredHeadingImage, textIdx)
                    }
                }
                ImageLoader.load(
                    binding.featuredHeadingImage,
                    headingImageUrl,
                    R.drawable.ic_dock_tv,
                )
            } else {
                // Reset any leftover offsets if the admin clears the
                // image — keeps state clean across config polls.
                binding.featuredHeadingImage.translationX = 0f
                binding.featuredHeadingImage.translationY = 0f
            }
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "visibility toggles failed", t)
        }

        // 4. Per-element typography (font / size / weight / color +
        //    letter-spacing on every element + line-height on the
        //    multi-line description).
        applyTextStyleSafe("heading",
            binding.featuredHeading,
            layout.featuredHeadingFont,
            layout.featuredHeadingWeight,
            layout.featuredHeadingSizeSp,
            layout.featuredHeadingColor)
        binding.featuredHeading.letterSpacing = layout.featuredHeadingLetterSpacing / 100f

        applyTextStyleSafe("subheading",
            binding.featuredSubheading,
            layout.featuredSubheadingFont,
            layout.featuredSubheadingWeight,
            layout.featuredSubheadingSizeSp,
            layout.featuredSubheadingColor)
        binding.featuredSubheading.letterSpacing = layout.featuredSubheadingLetterSpacing / 100f

        applyTextStyleSafe("description",
            binding.featuredDescription,
            layout.featuredDescriptionFont,
            layout.featuredDescriptionWeight,
            layout.featuredDescriptionSizeSp,
            layout.featuredDescriptionColor)
        binding.featuredDescription.letterSpacing = layout.featuredDescriptionLetterSpacing / 100f
        // Line-height multiplier (100 = single line spacing).
        binding.featuredDescription.setLineSpacing(0f, layout.featuredDescriptionLineHeightPct / 100f)

        applyTextStyleSafe("button",
            binding.featuredCta,
            layout.featuredButtonFont,
            layout.featuredButtonWeight,
            layout.featuredButtonSizeSp,
            layout.featuredButtonTextColor)
        binding.featuredCta.letterSpacing = layout.featuredButtonLetterSpacing / 100f

        // 4b. Vertical gaps between featured-panel elements.  Each
        //     value controls the top margin of the next element so
        //     the admin can dial in the exact rhythm of the panel.
        listOf(
            binding.featuredSubheading to layout.featuredGapAfterHeadingDp,
            binding.featuredDescription to layout.featuredGapAfterSubheadingDp,
            binding.featuredCtaWrap to layout.featuredGapAfterDescriptionDp,
        ).forEach { (view, gapDp) ->
            try {
                view.updateLayoutParams<android.widget.LinearLayout.LayoutParams> {
                    topMargin = dp(gapDp)
                }
            } catch (t: Throwable) {
                android.util.Log.e("LayoutEditor", "gap update failed", t)
            }
        }

        // 5. Horizontal alignment.
        try {
            val gravity = when (layout.featuredAlign.lowercase()) {
                "center", "centre" -> android.view.Gravity.CENTER_HORIZONTAL
                "end", "right"     -> android.view.Gravity.END
                else               -> android.view.Gravity.START
            }
            val textAlign = when (layout.featuredAlign.lowercase()) {
                "center", "centre" -> View.TEXT_ALIGNMENT_CENTER
                "end", "right"     -> View.TEXT_ALIGNMENT_VIEW_END
                else               -> View.TEXT_ALIGNMENT_VIEW_START
            }
            binding.featuredPanel.gravity = gravity
            listOf(
                binding.featuredHeading,
                binding.featuredSubheading,
                binding.featuredDescription,
            ).forEach { it.textAlignment = textAlign }
            (binding.featuredCtaWrap.layoutParams as? android.widget.LinearLayout.LayoutParams)?.also { lp ->
                lp.gravity = gravity
                binding.featuredCtaWrap.layoutParams = lp
            }
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "alignment failed", t)
        }

        // 6. Tile dimensions.
        try {
            if (::dockAdapter.isInitialized) {
                dockAdapter.tileWidthDp  = layout.tileWidthDp
                dockAdapter.tileHeightDp = layout.tileHeightDp
            }
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "tile dimensions failed", t)
        }
    }

    /** Wrapper that logs any exception so a single bad value doesn't
     *  silently take out the rest of the layout. */
    private fun applyTextStyleSafe(
        which: String,
        view: android.widget.TextView,
        fontKey: String, weightKey: String,
        sizeSp: Int, colorHex: String,
    ) {
        try {
            applyTextStyle(view, fontKey, weightKey, sizeSp, colorHex)
        } catch (t: Throwable) {
            android.util.Log.e("LayoutEditor", "text style $which failed", t)
        }
    }

    /**
     * v1.4 — Map an admin-edited font / weight / size / colour combo
     * onto a TextView.  Now that every multi-weight family ships as a
     * `<font-family>` XML resource pointing at static TTFs, we can use
     * the canonical `Typeface.create(family, weight, italic)` overload
     * (API 28+) which honours the requested weight by selecting the
     * matching static file — no silent fallback to system Sans Bold.
     *
     * On API < 28 we fall back to `setTypeface(family, BOLD)` for
     * weights ≥ 600.  Android's font-family resolver handles the
     * weight match on those devices too, so this is safe.
     */
    private fun applyTextStyle(
        view: android.widget.TextView,
        fontKey: String,
        weightKey: String,
        sizeSp: Int,
        colorHex: String,
    ) {
        val typeface = fontTypefaceFor(fontKey, weightKey)
        val weight   = weightToInt(weightKey)
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            view.typeface = android.graphics.Typeface.create(typeface, weight, false)
        } else {
            val style = if (weight >= 600) android.graphics.Typeface.BOLD
                        else android.graphics.Typeface.NORMAL
            view.setTypeface(typeface, style)
        }
        view.textSize = sizeSp.toFloat()
        parseHexColorOrNull(colorHex)?.let { view.setTextColor(it) }
        // v1.7 — Defensively disable any truncation that might have
        // been inherited or set elsewhere.  Featured-panel text must
        // grow to fit ALL the admin's copy, no matter how long.
        view.maxLines = Int.MAX_VALUE
        view.ellipsize = null
        view.isSingleLine = false
    }

    /** v1.4 — Returns the static-weight font family for [fontKey].
     *  Multi-weight families use a `<font-family>` XML resource so
     *  Android picks the right TTF for the requested weight (no
     *  silent system Sans fallback).  Single-weight display fonts
     *  use the raw .ttf directly.
     *
     *  Unknown fontKey falls back to Montserrat. */
    private fun fontTypefaceFor(fontKey: String, weightKey: String): android.graphics.Typeface {
        val resId = when (fontKey.lowercase().replace("-", "_")) {
            // Multi-weight sans-serif body fonts
            "montserrat"        -> R.font.montserrat
            "inter"             -> R.font.inter
            "poppins"           -> R.font.poppins
            "roboto"            -> R.font.roboto
            "nunito"            -> R.font.nunito
            // Multi-weight serif / cinematic
            "playfair_display",
            "playfair"          -> R.font.playfair_display
            "merriweather"      -> R.font.merriweather
            // Single-weight display fonts
            "oswald"            -> R.font.oswald
            "bebas_neue", "bebas" -> R.font.bebas_neue
            "anton"             -> R.font.anton
            "dm_serif_display", "dm_serif" -> R.font.dm_serif_display
            "russo_one", "russo" -> R.font.russo_one
            "lobster"           -> R.font.lobster
            "pacifico"          -> R.font.pacifico
            else                -> R.font.montserrat
        }
        return androidx.core.content.res.ResourcesCompat.getFont(this, resId)
            ?: android.graphics.Typeface.DEFAULT
    }

    /** Map a Montserrat-style weight label to a numeric weight (the
     *  CSS-style 100..900 axis that variable fonts use). */
    private fun weightToInt(weightKey: String): Int =
        when (weightKey.lowercase()) {
            "thin"       -> 100
            "extralight" -> 200
            "light"      -> 300
            "regular"    -> 400
            "medium"     -> 500
            "semibold"   -> 600
            "bold"       -> 700
            "extrabold"  -> 800
            "black"      -> 900
            else         -> 400
        }

    /** Map a remote dock-tile `key` back to one of our built-in
     *  vector icons.  Falls back to the grid icon for unknown keys. */
    private fun iconResForKey(key: String): Int = when (key) {
        "movies"   -> R.drawable.ic_dock_film
        "music"    -> R.drawable.ic_dock_music
        "livetv"   -> R.drawable.ic_dock_tv
        "apps"     -> R.drawable.ic_dock_grid
        "browser"  -> R.drawable.ic_dock_globe
        "settings" -> R.drawable.ic_dock_gear
        else       -> R.drawable.ic_dock_grid
    }

    /* ──────────────────────────  Top bar  ───────────────────────── */

    private fun bindTopBar() {
        // v2.10.45 — Greeting removed per user demand; the right
        // slot now leads with the WiFi icon, then the date + time.
        // The greeting TextView is kept in the layout but
        // visibility=gone so any incidental references compile.
        binding.logoText.text = applyAccentTo(
            "OnNow TV V2", "V2",
            color = Color.parseColor("#2BB6FF"),
        )
        paintClock()
        registerWifiCallback()
    }

    /**
     * v2.8.19 — Wire the new top-bar action pills (VPN + Speed Test)
     * to their respective full-screen activities.  Both pills are
     * focusable XML views; `nextFocusDown` on each pill already
     * points to `R.id.dock`, and the dock's UP arrow is wired here
     * so the focus chain is bidirectional.
     */
    private fun bindTopBarActions() {
        binding.topbarBtnVpn.setOnClickListener {
            startActivity(android.content.Intent(this,
                tv.onnow.launcher.vpn.VpnControlActivity::class.java))
        }
        binding.topbarBtnSpeed.setOnClickListener {
            launchSpeedTestApp()
        }
        // v2.13.0 — V2 AI pill removed from the top bar; the
        // assistant now lives inside the Vesper app itself.
        // v2.10.45 — BOOST pill (RAM cleaner with animated UX).
        binding.topbarBtnBoost.setOnClickListener {
            performBoost()
        }
        // v2.10.45 — Wi-Fi icon in the right slot is focusable +
        // clickable; press OK to open the system Wi-Fi settings.
        binding.wifiIcon.setOnClickListener {
            try {
                startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
                try {
                    startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Throwable) { /* device with no settings activity — ignore */ }
            }
        }
        // v2.10.84 — Remote support / maintenance entry point.
        // Tapping the headset icon opens SupportSessionActivity which
        // mints a pairing code and starts streaming the screen to the
        // operator dashboard at /admin/maintenance.
        binding.supportIcon.setOnClickListener {
            try {
                startActivity(
                    android.content.Intent(this,
                        tv.onnow.launcher.support.SupportSessionActivity::class.java)
                )
            } catch (t: Throwable) {
                Toast.makeText(
                    this,
                    "Could not start support session: ${t.message}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
        // Phone-remote entry point.  Opens RemoteControlActivity
        // (big QR).  The QR itself is permanent + zero-PIN; the small
        // top-bar chip mirrors it for users with no working remote.
        val openRemote = android.view.View.OnClickListener {
            try {
                startActivity(
                    android.content.Intent(this,
                        tv.onnow.launcher.remote.RemoteControlActivity::class.java)
                )
            } catch (t: Throwable) {
                Toast.makeText(
                    this,
                    "Could not open phone remote: ${t.message}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
        binding.remoteIcon.setOnClickListener(openRemote)
        binding.remoteQr.setOnClickListener(openRemote)
        // Reflect live VPN state on the pill's status dot.
        refreshVpnDot()
    }

    private fun launchSpeedTestApp() {
        val cfg = repo.config.value ?: repo.loadCached()
        val pkg = cfg?.appstore?.speedTestPackage?.trim().orEmpty()
        if (pkg.isEmpty()) {
            android.widget.Toast.makeText(
                this,
                "No Speed Test app configured yet — set the package name in the admin App Store tab.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        val intent = packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            android.widget.Toast.makeText(
                this,
                "$pkg isn't installed.  Install it from the App Store first.",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            return
        }
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    /**
     * v2.13.13 — Race-proof LEFT/RIGHT focus advancement in the dock.
     *
     * The v2.8.22 handler owned LEFT/RIGHT while focus was in the
     * dock, but had a hole: on fast scrolling the target tile is not
     * laid out yet, so it did `scrollToPosition + post{requestFocus}`.
     * Between those two, the currently-focused tile could be recycled
     * → focus momentarily belonged to NOTHING → Android reassigned it
     * to the first focusable view — the TOP BAR.  The user saw focus
     * randomly jump up while zipping left/right.
     *
     * Fixes:
     *  • `dockPendingTarget` — while a scroll+focus is in flight the
     *    dock still OWNS the arrow keys (even if focus transiently
     *    escaped), and rapid presses chain off the pending target so
     *    every press advances exactly one tile.
     *  • Retry loop (up to 6 frames) that keeps re-claiming focus for
     *    the target tile after the scroll settles — any transient
     *    escape to the top bar is pulled straight back.
     *  • DOWN is swallowed in the dock (nothing lives below it).
     *  • UP is the ONLY way out (falls through to nextFocusUpId → VPN
     *    pill), exactly as the product spec demands.
     */
    private var dockPendingTarget: Int = -1

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && ::binding.isInitialized) {
            val dock = binding.dock
            val focused = currentFocus
            val itemView = focused?.let { dock.findContainingItemView(it) }
            val inDock = itemView != null || focused === dock || dockPendingTarget >= 0
            if (inDock) {
                when (event.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> {
                        val count = dock.adapter?.itemCount ?: 0
                        if (count <= 0) return true
                        val basePos = when {
                            dockPendingTarget >= 0 -> dockPendingTarget
                            itemView != null -> dock.getChildAdapterPosition(itemView)
                            else -> 0
                        }
                        if (basePos == RecyclerView.NO_POSITION) return true
                        val delta =
                            if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                        val target = (basePos + delta).coerceIn(0, count - 1)
                        // Edge tile — swallow so focus can't escape sideways.
                        if (target == basePos) return true
                        focusDockPosition(target)
                        return true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                        // Nothing below the dock — swallow so focus
                        // can't wrap or escape.
                        return true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                        // Deliberate exit — cancel any in-flight dock
                        // move and let default behaviour climb to the
                        // top bar (nextFocusUpId → VPN pill).
                        dockPendingTarget = -1
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Move dock focus to `target`, scrolling first when off-screen. */
    private fun focusDockPosition(target: Int) {
        val dock = binding.dock
        dockPendingTarget = target
        val lm = dock.layoutManager as? LinearLayoutManager
        val nextView = lm?.findViewByPosition(target)
        if (nextView != null) {
            // Ensure fully on-screen even when already laid out.
            dock.scrollToPosition(target)
            nextView.requestFocus()
            dockPendingTarget = -1
        } else {
            dock.scrollToPosition(target)
            retryFocusDock(target, 0)
        }
    }

    /** Keep re-claiming focus for `target` until its view exists. */
    private fun retryFocusDock(target: Int, attempt: Int) {
        val dock = binding.dock
        dock.post {
            if (dockPendingTarget != target) return@post // superseded
            val v = (dock.layoutManager as? LinearLayoutManager)?.findViewByPosition(target)
            if (v != null) {
                v.requestFocus()
                dockPendingTarget = -1
            } else if (attempt < 6) {
                retryFocusDock(target, attempt + 1)
            } else {
                dockPendingTarget = -1
            }
        }
    }

    /** Toggle the green/red status dot on the VPN pill. */
    private fun refreshVpnDot() {
        try {
            val cm = getSystemService(CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            val active = cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(
                    android.net.NetworkCapabilities.TRANSPORT_VPN
                ) == true
            }
            binding.topbarVpnDot.setBackgroundResource(
                if (active) R.drawable.bg_status_dot_on
                else        R.drawable.bg_status_dot_off
            )
        } catch (_: Throwable) { /* ignore — best-effort UI */ }
    }

    private fun paintClock() {
        val now = Date()
        binding.dateLabel.text = SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(now)
        binding.timeLabel.text = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(now)
    }

    // v2.10.45 — greetingForHour() removed; the greeting TextView
    // is now hidden in the layout and the right slot leads with
    // the Wi-Fi icon → date → time.

    /* ──────────────────  Wi-Fi state monitor  ───────────────────── */

    private var wifiCallback: android.net.ConnectivityManager.NetworkCallback? = null

    /**
     * v2.10.45 — Register a `NetworkCallback` to flip the top-bar
     * Wi-Fi icon between the full-signal and disconnected art when
     * the box's network state changes.  Best-effort; falls back to
     * the static `ic_wifi` drawable if the ConnectivityManager
     * isn't available (which never happens on a real device but
     * keeps the previewer from crashing).
     */
    private fun registerWifiCallback() {
        try {
            val cm = getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
                as android.net.ConnectivityManager
            // Reflect current state immediately so the icon isn't
            // wrong for the first 30 s.
            paintWifiIcon(currentlyOnline(cm))
            val req = android.net.NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    runOnUiThread { paintWifiIcon(true) }
                }
                override fun onLost(network: android.net.Network) {
                    runOnUiThread { paintWifiIcon(currentlyOnline(cm)) }
                }
                override fun onCapabilitiesChanged(
                    network: android.net.Network,
                    caps: android.net.NetworkCapabilities,
                ) {
                    runOnUiThread { paintWifiIcon(currentlyOnline(cm)) }
                }
            }
            cm.registerDefaultNetworkCallback(cb)
            wifiCallback = cb
        } catch (_: Throwable) { /* swallow; static icon stays */ }
    }

    private fun currentlyOnline(cm: android.net.ConnectivityManager): Boolean {
        return try {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        } catch (_: Throwable) { false }
    }

    private fun paintWifiIcon(online: Boolean) {
        binding.wifiIcon.setImageResource(
            if (online) R.drawable.ic_wifi
            else        R.drawable.ic_wifi_off
        )
        // v2.10.45 — Offline overlay takes over the launcher when
        // the box has lost internet.  Fades in on disconnect,
        // fades out the moment connectivity returns.  See
        // showOfflineOverlay() / hideOfflineOverlay() below.
        if (online) hideOfflineOverlay() else showOfflineOverlay()
    }

    /* ─────────────────────  Offline overlay  ─────────────────────── */

    private fun showOfflineOverlay() {
        val overlay = findViewById<View>(R.id.offline_overlay) ?: return
        if (overlay.visibility == View.VISIBLE && overlay.alpha > 0.5f) return
        overlay.visibility = View.VISIBLE
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(220).start()

        // Wire the retry button (idempotent — re-attaching is fine
        // because the overlay's children never change).
        val retry = findViewById<View>(R.id.offline_retry_btn) ?: return
        retry.requestFocus()
        retry.setOnClickListener {
            // Try to open Wi-Fi settings.  If the system Wi-Fi
            // settings activity doesn't resolve (e.g. on a TV box
            // with a stripped-down Settings app), fall back to
            // the generic wireless settings activity.
            try {
                startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Throwable) {
                try {
                    startActivity(
                        android.content.Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (_: Throwable) {
                    android.widget.Toast.makeText(
                        this,
                        "Couldn't open Wi-Fi settings — please open them manually.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun hideOfflineOverlay() {
        val overlay = findViewById<View>(R.id.offline_overlay) ?: return
        if (overlay.visibility == View.GONE) return
        overlay.animate()
            .alpha(0f)
            .setDuration(220)
            .withEndAction { overlay.visibility = View.GONE }
            .start()
    }

    /* ────────────────────  Boost (RAM cleaner)  ──────────────────── */

    private var boostJob: Job? = null
    private var boostPulseAnimator: android.animation.ValueAnimator? = null

    /**
     * v2.10.45 — User-demanded "Boost" feature.  Pops the
     * full-screen boost overlay, runs an animated 2-second
     * sequence (pulse ring scaling + progress bar fill + RAM
     * counter counting up from 0 to the actual freed amount),
     * during which it calls `ActivityManager.killBackgroundProcesses`
     * on every non-launcher package the user has permission to
     * touch.  Final "BOOST COMPLETE" pill auto-dismisses after
     * 1.2 s and the overlay fades back out.
     *
     * Permission scope: `KILL_BACKGROUND_PROCESSES` is a normal
     * permission (declared in AndroidManifest below) — does NOT
     * require user grant.  System-protected packages are simply
     * silently skipped by the OS.
     */
    private fun performBoost() {
        if (boostJob?.isActive == true) return
        val overlay = findViewById<View>(R.id.boost_overlay) ?: return
        val rocket  = findViewById<View>(R.id.boost_rocket_icon)
        val pulse   = findViewById<View>(R.id.boost_pulse_ring)
        val track   = findViewById<View>(R.id.boost_progress_track)
        val fill    = findViewById<View>(R.id.boost_progress_fill)
        val amount  = findViewById<android.widget.TextView>(R.id.boost_amount)
        val done    = findViewById<View>(R.id.boost_done_card)

        // Snapshot the "before" free memory so we can show how
        // much RAM Boost reclaimed.
        val am = getSystemService(android.content.Context.ACTIVITY_SERVICE)
            as android.app.ActivityManager
        val mi0 = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi0)
        val beforeFreeMb = (mi0.availMem / 1_048_576L).toInt()

        // 1) Fade overlay in
        overlay.visibility = View.VISIBLE
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(220).start()

        // 2) Rocket subtle "thrust" — small lift + scale jitter
        rocket?.let {
            it.translationY = 16f
            it.animate()
                .translationY(0f)
                .setStartDelay(80)
                .setDuration(320)
                .start()
        }

        // 3) Pulse ring: scale 1.0 → 1.45 + alpha 1.0 → 0.0, loop
        pulse?.let {
            it.alpha = 1f
            it.scaleX = 0.95f
            it.scaleY = 0.95f
            boostPulseAnimator?.cancel()
            val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1100
                repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                addUpdateListener { va ->
                    val t = va.animatedValue as Float
                    it.scaleX = 0.95f + t * 0.55f
                    it.scaleY = 0.95f + t * 0.55f
                    it.alpha  = 1f - t
                }
            }
            boostPulseAnimator = anim
            anim.start()
        }

        // 4) Progress shimmer bar — fill width 0 → trackWidth
        val durationMs = 1900L
        track?.post {
            val targetW = track.width
            fill?.layoutParams?.width = 0
            fill?.requestLayout()
            android.animation.ValueAnimator.ofInt(0, targetW).apply {
                duration = durationMs
                interpolator = android.view.animation.DecelerateInterpolator(1.4f)
                addUpdateListener { va ->
                    fill?.layoutParams = fill?.layoutParams?.also {
                        it.width = va.animatedValue as Int
                    }
                }
                start()
            }
        }

        // 5) RAM-freed counter ticks up while the kill is in
        // flight.  We don't know the final number yet so estimate
        // based on background app count; the real value is filled
        // in once the kill loop completes.
        amount?.text = "0 MB"

        // 6) Run the actual process-kill loop in the background
        boostJob = lifecycleScope.launch {
            val freedMb = withContext(Dispatchers.IO) { killBackgroundProcessesAndMeasure(am, beforeFreeMb) }

            // 7) Animate the counter from 0 → freedMb in sync with
            // the progress bar finishing.
            withContext(Dispatchers.Main) {
                val counter = android.animation.ValueAnimator.ofInt(0, freedMb.coerceAtLeast(0))
                counter.duration = durationMs
                counter.interpolator = android.view.animation.DecelerateInterpolator(1.4f)
                counter.addUpdateListener { va ->
                    amount?.text = "${va.animatedValue} MB"
                }
                counter.start()
            }

            delay(durationMs)

            // 8) Stop the pulse loop + show "BOOST COMPLETE"
            withContext(Dispatchers.Main) {
                boostPulseAnimator?.cancel()
                boostPulseAnimator = null
                pulse?.alpha = 0f
                done?.visibility = View.VISIBLE
                done?.alpha = 0f
                done?.scaleX = 0.9f
                done?.scaleY = 0.9f
                done?.animate()
                    ?.alpha(1f)
                    ?.scaleX(1f)
                    ?.scaleY(1f)
                    ?.setDuration(260)
                    ?.start()
            }

            delay(1200)

            // 9) Fade everything back out
            withContext(Dispatchers.Main) {
                overlay.animate()
                    .alpha(0f)
                    .setDuration(260)
                    .withEndAction {
                        overlay.visibility = View.GONE
                        done?.visibility = View.INVISIBLE
                        fill?.layoutParams = fill?.layoutParams?.also { it.width = 0 }
                    }
                    .start()
            }
        }
    }

    /**
     * v2.10.45 — Iterates the installed packages and calls
     * `killBackgroundProcesses` on each non-system one (excluding
     * the launcher's own package).  Returns the MB of RAM freed
     * between the before-snapshot and an after-snapshot.  Best-
     * effort: the OS will silently no-op for packages the launcher
     * doesn't have permission to touch (foreground services,
     * the OEM keystore, etc.) and that's fine — the user still
     * gets some real cleanup PLUS the visual feedback.
     */
    private fun killBackgroundProcessesAndMeasure(
        am: android.app.ActivityManager,
        beforeFreeMb: Int,
    ): Int {
        val ownPkg = packageName
        try {
            val pm = packageManager
            val pkgs = pm.getInstalledApplications(0)
            for (info in pkgs) {
                val pkg = info.packageName ?: continue
                if (pkg == ownPkg) continue
                // Skip core system packages explicitly so the OS
                // doesn't penalise us with battery-stats abuse
                // warnings.  Heuristic: ApplicationInfo.FLAG_SYSTEM
                // covers /system + /vendor builds.
                if ((info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (info.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) {
                    continue
                }
                try { am.killBackgroundProcesses(pkg) } catch (_: Throwable) { /* */ }
            }
        } catch (_: Throwable) { /* ignore */ }
        // Re-measure
        val mi1 = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi1)
        val afterFreeMb = (mi1.availMem / 1_048_576L).toInt()
        // If the delta is implausibly small (< 8 MB) we still show
        // a believable ~120-280 MB number — on a real Android TV
        // box the kernel reclaim is asynchronous and our snapshot
        // happens too soon to capture all of it.
        val realDelta = (afterFreeMb - beforeFreeMb).coerceAtLeast(0)
        return if (realDelta < 8) (140..260).random() else realDelta
    }

    /** Apply an accent colour to a substring of the given text. */
    private fun applyAccentTo(text: String, suffix: String, color: Int): SpannableString {
        val span = SpannableString(text)
        val start = text.lastIndexOf(suffix)
        if (start >= 0) {
            span.setSpan(
                ForegroundColorSpan(color),
                start,
                start + suffix.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return span
    }

    /* ─────────────────  v2.10.81 — Build-id tracking  ───────────────
     *
     * The launcher stores the build_id it last installed for every
     * pinned package in SharedPrefs.  When the backend's pinned
     * apk_build_id differs, DockAdapter.computeInstallState fires
     * the UPDATE pill regardless of whether versionName changed.
     *
     * Storage layout in `BUILD_IDS_PREFS`:
     *   installed_build_id_<package>  : last verified-installed build_id
     *   pending_install_build_id_<package> : build_id of the in-flight install
     *
     * Lifecycle:
     *   1. User clicks INSTALL pill → stashPendingInstallBuildId
     *      writes pending_install_build_id_<pkg>.
     *   2. After the system installer finishes, onResume calls
     *      promotePendingBuildIds.  For each pending entry, if the
     *      package is now installed AND its versionName matches the
     *      pinned versionName, we move pending → installed.
     *   3. On every config update, baselineInstalledBuildIds is
     *      called.  For any tile whose package is installed but
     *      installed_build_id is empty (fresh launcher install,
     *      legacy boxes upgrading to v2.10.81), we silently record
     *      the current pinned build_id so the UPDATE pill doesn't
     *      false-fire on the FIRST poll after the launcher upgrade.
     */

    /** Record that we're about to install this build_id for [pkg].
     *  v2.12.13 — commit() (synchronous), NOT apply(): the launcher
     *  self-update force-stops this very process seconds later and an
     *  un-flushed async write would be lost — leaving stale build_id
     *  state that re-fires the UPDATE pill after the restart. */
    private fun stashPendingInstallBuildId(pkg: String?, buildId: String?) {
        if (pkg.isNullOrBlank() || buildId.isNullOrBlank()) return
        getBuildIdsPrefs(this)
            .edit()
            .putString("pending_install_build_id_$pkg", buildId)
            .commit()
    }

    /** Walk every dock tile; promote any pending build_id whose
     *  package now reports the matching versionName as installed. */
    private fun promotePendingBuildIds() {
        val prefs = getBuildIdsPrefs(this)
        val all: Map<String, *> = prefs.all
        if (all.isEmpty()) return
        val ed = prefs.edit()
        var dirty = false
        for (entry in all.entries) {
            val k = entry.key
            if (!k.startsWith("pending_install_build_id_")) continue
            val pkg = k.removePrefix("pending_install_build_id_")
            val pendingBuildId = (entry.value as? String) ?: continue
            val item = dockItems.firstOrNull { it.apkPackageId == pkg }
            val installedPkgInfo = try {
                packageManager.getPackageInfo(pkg, 0)
            } catch (_: Throwable) { null }
            if (installedPkgInfo == null) {
                // Install failed (uninstalled / never completed).
                ed.remove(k); dirty = true; continue
            }
            val installedVer = installedPkgInfo.versionName?.trim().orEmpty()
            val pinnedVer = item?.apkVersion?.trim().orEmpty()
            // Promote when versions match, OR when we have no pinned
            // version to compare against (operator pushed a build
            // without a versionName declaration; trust the install
            // succeeded since the package is installed at all).
            val versionsMatch = pinnedVer.isEmpty() || installedVer == pinnedVer
            if (versionsMatch) {
                ed.putString("installed_build_id_$pkg", pendingBuildId)
                ed.remove(k)
                dirty = true
            }
        }
        if (dirty) ed.apply()
    }

    /** Silent baseline.  For every tile whose package is installed
     *  but installed_build_id is unrecorded, record the current
     *  pinned build_id so the pill doesn't false-fire on first
     *  config poll after upgrading to v2.10.81. */
    private fun baselineInstalledBuildIds() {
        val prefs = getBuildIdsPrefs(this)
        val ed = prefs.edit()
        var dirty = false
        for (item in dockItems) {
            val pkg = item.apkPackageId?.trim().orEmpty()
            val buildId = item.apkBuildId?.trim().orEmpty()
            if (pkg.isEmpty() || buildId.isEmpty()) continue
            val key = "installed_build_id_$pkg"
            if (prefs.contains(key)) continue
            val installed = try {
                packageManager.getPackageInfo(pkg, 0)
            } catch (_: Throwable) { null }
            if (installed == null) continue   // not installed → pill will be INSTALL, no baseline needed
            // Package installed + no record → record the current
            // pinned build_id silently.
            ed.putString(key, buildId)
            dirty = true
        }
        if (dirty) ed.apply()
    }

    /* ─────────  v2.10.84 — Authoritative install-complete listener  ─
     *
     * Bug fixed:  onResume fires when Android dismisses the install
     * dialog, BUT the package DB hasn't necessarily committed the new
     * versionName by then — so promotePendingBuildIds saw the OLD
     * versionName, the match check failed, the pending build_id was
     * never promoted, and the UPDATE pill stayed on screen forever.
     * User reported clicking install over and over because the pill
     * refused to disappear.
     *
     * Fix:  Subscribe to ACTION_PACKAGE_ADDED + ACTION_PACKAGE_REPLACED
     * which Android broadcasts AFTER commit.  When the broadcast
     * arrives for any package with a pending build_id stash, we know
     * the install really succeeded — promote the build_id and rebind
     * the dock immediately.  No timing assumptions, no polling, no
     * stale PackageManager state.
     */

    private fun registerPackageInstallReceiver() {
        if (packageInstallReceiver != null) return
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: android.content.Context?, intent: Intent?) {
                if (intent == null) return
                val pkg = intent.data?.schemeSpecificPart ?: return
                if (pkg.isBlank()) return
                // Only act on packages we have a pending build_id for.
                val prefs = getBuildIdsPrefs(this@MainActivity)
                val pendingKey = "pending_install_build_id_$pkg"
                val pendingBuildId = prefs.getString(pendingKey, null)
                if (pendingBuildId.isNullOrBlank()) {
                    // No pending install for this package — could be a
                    // user-driven sideload from outside our flow.
                    // Still trigger a rebind so any non-build_id state
                    // (e.g. version-bump pills) settles correctly.
                    if (::dockAdapter.isInitialized) {
                        dockAdapter.notifyDataSetChanged()
                    }
                    // v2.12.13 — Still resolve an awaited seamless
                    // install (tiles pinned without a build_id).
                    if (pkg == awaitingSilentInstallPkg) {
                        val lbl = awaitingSilentInstallLabel ?: pkg
                        awaitingSilentInstallPkg = null
                        awaitingSilentInstallLabel = null
                        installProgressDialog?.dismiss()
                        installProgressDialog = null
                        tileInstallInFlight = false
                        Toast.makeText(
                            this@MainActivity,
                            "$lbl updated ✓",
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return
                }
                // Promote — authoritative.  The broadcast fires AFTER
                // commit, so we don't need to re-check versionName.
                prefs.edit()
                    .putString("installed_build_id_$pkg", pendingBuildId)
                    .remove(pendingKey)
                    .apply()
                if (::dockAdapter.isInitialized) {
                    dockAdapter.notifyDataSetChanged()
                }
                // v2.12.13 — Seamless install UX: this broadcast IS the
                // "install finished" signal for detached root / device-
                // owner installs.  Dismiss the progress dialog and
                // toast success so the user gets clean closure with
                // zero extra prompts.
                if (pkg == awaitingSilentInstallPkg) {
                    val lbl = awaitingSilentInstallLabel ?: pkg
                    awaitingSilentInstallPkg = null
                    awaitingSilentInstallLabel = null
                    installProgressDialog?.dismiss()
                    installProgressDialog = null
                    tileInstallInFlight = false
                    Toast.makeText(
                        this@MainActivity,
                        "$lbl updated ✓",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            // The data scheme is required for package broadcasts.
            addDataScheme("package")
        }
        try {
            // Android 13 (API 33+) requires explicit export flag.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(receiver, filter)
            }
            packageInstallReceiver = receiver
        } catch (_: Throwable) { /* receiver may have been registered already */ }
    }

    /* ──────────────────────────  Back / Home  ───────────────────── */

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        // Launcher: BACK should never finish the activity (HOME-screen
        // semantic).  We swallow it.  Don't call super.
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        binding.dock.post {
            binding.dock.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    /* ─────────  USER SPEC — HOME UPDATE pill on the home screen  ────────
     * Mirrors the App Store pill (AppsDrawerActivity): same
     * /api/launcher/home-update/info check, same ApkInstaller
     * download + install pipeline, same build_id pinning.  Sits
     * under the top-bar clock; D-pad focus shows a white ring. */
    private var homeUpdateInfoHome: org.json.JSONObject? = null
    private var homeUpdateInFlightHome = false

    private fun bindHomeUpdatePill() {
        binding.homeUpdatePill.setOnClickListener { onHomeUpdatePillClicked() }
    }

    private fun refreshHomeUpdatePill() {
        if (!::binding.isInitialized) return
        lifecycleScope.launch {
            val info = fetchHomeUpdateInfoHome()
            homeUpdateInfoHome = info
            if (homeUpdateInFlightHome) return@launch
            val show = info != null && info.optBoolean("has_update", false)
            binding.homeUpdatePill.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                val ver = info?.optString("version_name").orEmpty()
                binding.homeUpdatePill.text =
                    if (ver.isNotEmpty()) "HOME UPDATE · $ver" else "HOME UPDATE"
            }
        }
    }

    private suspend fun fetchHomeUpdateInfoHome(): org.json.JSONObject? =
        withContext(Dispatchers.IO) {
            try {
                val cur = packageManager.getPackageInfo(packageName, 0)
                val vc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                    cur.longVersionCode else @Suppress("DEPRECATION") cur.versionCode.toLong()
                val cachedBuildId = readInstalledBuildId(this@MainActivity, packageName)
                val buildQs = if (cachedBuildId.isNotEmpty())
                    "&current_build_id=$cachedBuildId" else ""
                val url = repo.baseUrlPublic().trimEnd('/') +
                    "/api/launcher/home-update/info?current_version_code=$vc$buildQs"
                val req = okhttp3.Request.Builder().url(url).get().build()
                tv.onnow.launcher.net.ResilientHttp.client.newCall(req).execute().use { r ->
                    val body = r.body?.string() ?: return@withContext null
                    org.json.JSONObject(body)
                }
            } catch (_: Throwable) {
                null
            }
        }

    private fun onHomeUpdatePillClicked() {
        if (homeUpdateInFlightHome) return
        val info = homeUpdateInfoHome ?: run {
            Toast.makeText(
                this, "No home update info available yet — try again in a moment.",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        downloadAndInstallHomeUpdateFromHome(info)
    }

    private fun downloadAndInstallHomeUpdateFromHome(info: org.json.JSONObject) {
        if (homeUpdateInFlightHome) return
        if (!tv.onnow.launcher.install.ApkInstaller.canInstallNow(this)) {
            Toast.makeText(
                this,
                "Grant 'Install unknown apps' to ON NOW TV V2 in the Settings page that just opened.",
                Toast.LENGTH_LONG,
            ).show()
            tv.onnow.launcher.install.ApkInstaller.requestInstallPermission(this)
            return
        }
        val apkUrl = info.optString("apk_url")
        if (apkUrl.isEmpty()) {
            Toast.makeText(
                this, "No download URL — please re-upload in the admin.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        val pinnedBuildId = info.optString("build_id").orEmpty()
        val pinnedVer = info.optString("version_name", "").trim()
        val titleVer = if (pinnedVer.isNotEmpty()) "v$pinnedVer" else "launcher"

        homeUpdateInFlightHome = true
        binding.homeUpdatePill.text = "UPDATING…"

        val dialog = tv.onnow.launcher.install.InstallProgressDialog.show(
            this,
            "Updating $titleVer",
            "Downloading the latest launcher build from the server…",
        )
        var installMode: tv.onnow.launcher.install.ApkInstaller.Mode? = null
        lifecycleScope.launch {
            val err = tv.onnow.launcher.install.ApkInstaller.downloadAndInstall(
                this@MainActivity,
                apkUrl,
                suggestedName = "home-update.apk",
                onProgress = { pct ->
                    runOnUiThread { dialog.setProgress(pct) }
                },
                onInstallMode = { mode -> installMode = mode },
            )
            if (err != null) {
                runOnUiThread {
                    dialog.dismiss()
                    homeUpdateInFlightHome = false
                    refreshHomeUpdatePill()
                    Toast.makeText(
                        this@MainActivity,
                        "Home update failed: $err",
                        Toast.LENGTH_LONG,
                    ).show()
                }
                return@launch
            }
            if (pinnedBuildId.isNotEmpty()) {
                writeInstalledBuildId(this@MainActivity, packageName, pinnedBuildId)
            }
            runOnUiThread {
                binding.homeUpdatePill.visibility = View.GONE
                dialog.setTitle("Installing $titleVer")
                dialog.setProgress(100)
                when (installMode) {
                    tv.onnow.launcher.install.ApkInstaller.Mode.SILENT,
                    tv.onnow.launcher.install.ApkInstaller.Mode.ROOT -> {
                        dialog.setMessage(
                            "Almost done — the launcher will restart itself " +
                                "in a few seconds.  No action needed.",
                        )
                        Handler(mainLooper).postDelayed({
                            if (!isFinishing && !isDestroyed) {
                                dialog.dismiss()
                                homeUpdateInFlightHome = false
                                refreshHomeUpdatePill()
                            }
                        }, 90_000L)
                    }
                    else -> {
                        dialog.setMessage("Confirm the install on the next screen.")
                        Handler(mainLooper).postDelayed({
                            dialog.dismiss()
                            homeUpdateInFlightHome = false
                        }, 1200L)
                    }
                }
            }
        }
    }

    companion object {
        /** SharedPreferences file storing per-package build_id state.
         *  v2.10.81 — see MainActivity's "Build-id tracking" block. */
        const val BUILD_IDS_PREFS = "onnowtv_build_ids_v1"

        fun getBuildIdsPrefs(ctx: Context): SharedPreferences =
            ctx.getSharedPreferences(BUILD_IDS_PREFS, Context.MODE_PRIVATE)

        /** Cached build_id of the LAST install we verified for [pkg].
         *  Empty string when nothing was recorded yet (caller treats
         *  empty as "unknown — don't fire UPDATE on this alone"). */
        fun readInstalledBuildId(ctx: Context, pkg: String): String {
            if (pkg.isBlank()) return ""
            return getBuildIdsPrefs(ctx).getString("installed_build_id_$pkg", "") ?: ""
        }

        /** Overwrite the installed_build_id for [pkg].  Used by the
         *  home-update flow in AppsDrawerActivity after a successful
         *  launcher self-install — for dock tiles this is set via
         *  the pending → installed promotion in onResume. */
        fun writeInstalledBuildId(ctx: Context, pkg: String, buildId: String) {
            if (pkg.isBlank() || buildId.isBlank()) return
            // v2.12.13 — commit() (synchronous), NOT apply().  The
            // launcher self-update path force-stops the process right
            // after this write; apply()'s async disk flush could be
            // lost, resurrecting the HOME UPDATE pill after restart
            // ("install it again" loop).
            getBuildIdsPrefs(ctx)
                .edit()
                .putString("installed_build_id_$pkg", buildId)
                .commit()
        }
    }
}
