package tv.onnowtv.livetv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.core.view.doOnLayout
import androidx.media3.ui.PlayerView
import androidx.appcompat.app.AlertDialog
import org.videolan.libvlc.util.VLCVideoLayout
import tv.onnowtv.livetv.data.PlayerPrefs
import tv.onnowtv.livetv.data.VlcPlayerController
import coil.load
import coil.transform.RoundedCornersTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.json.JSONObject
import tv.onnowtv.livetv.data.Channel
import tv.onnowtv.livetv.data.Programme
import tv.onnowtv.livetv.data.XtreamRepository
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Full-screen ExoPlayer for a single live channel.
 *
 * Features:
 *   - Built-in PlayerView transport controls (play / pause / seek).
 *   - Top-left INFO CARD shows the channel + current programme +
 *     UP NEXT, auto-fades after 4 seconds.  Reappears whenever the
 *     user zaps to a different channel or presses OK on the remote.
 *   - D-pad UP/DOWN tunes to the previous/next channel WITHOUT
 *     destroying ExoPlayer — we re-use the same instance and
 *     `setMediaItem` for instant zap (~600 ms typical).
 *   - Number keys (0-9) buffer a channel-number request and tune
 *     by LCN after a 1.5s pause.
 *
 * The Xtream stream URL is built server-side and passed in via
 * Intent extras OR resolved on the fly from [PlaybackQueue] when
 * we zap to an adjacent channel.
 */
open class PlayerActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: android.content.Context) = super.attachBaseContext(tv.onnowtv.livetv.data.Settings.wrap(newBase))


    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SUBTITLE = "extra_subtitle"
        const val EXTRA_CHANNEL_ID = "extra_channel_id"
        /** When `true`, attach the process-wide [LivePreviewSession]
         *  player instead of building a brand-new ExoPlayer.  This
         *  is what allows the preview→full-screen→preview round-trip
         *  to happen with zero buffer hit. */
        const val EXTRA_USE_SHARED_PLAYER = "extra_use_shared_player"
        const val EXTRA_STOP_ON_EXIT = "extra_stop_on_exit"
        /** Replays of a full live broadcast: how far into the recording the game really starts. */
        const val EXTRA_KICKOFF_OFFSET_MS = "extra_kickoff_offset_ms"
        /** Recordings: start this far in (continue where you left off). */
        const val EXTRA_RESUME_MS = "extra_resume_ms"
        const val EXTRA_CHANNEL_LOGO = "extra_channel_logo"
        const val EXTRA_LOADING_EYEBROW = "extra_loading_eyebrow"
        const val EXTRA_HOME_NAME = "extra_home_name"
        const val EXTRA_HOME_LOGO = "extra_home_logo"
        const val EXTRA_HOME_COLOR = "extra_home_color"
        const val EXTRA_AWAY_NAME = "extra_away_name"
        const val EXTRA_AWAY_LOGO = "extra_away_logo"
        const val EXTRA_AWAY_COLOR = "extra_away_color"
        /** Sports Hub: when the tuned channel fails, hop to the next channel
         *  in the PlaybackQueue (the other channels carrying the same game). */
        const val EXTRA_FAILOVER_QUEUE = "extra_failover_queue"

        private const val INFO_HOLD_MS = 2_500L
        private const val NUMBER_PILL_TIMEOUT_MS = 1_500L

        /** Buffer thresholds — verbatim copy of Vesper's
         *  ExoPlayerActivity (which has been playing these exact
         *  Xtream `.ts` feeds reliably for months). */

        /** User-Agent — exact string Vesper uses.  The provider is
         *  known to accept it. */
        private const val UA = "Vesper-ExoPlayer/2.7.43"
    }

    private var player: ExoPlayer? = null
    private var cachedHttpClient: OkHttpClient? = null
    private var usingSharedPlayer: Boolean = false
    private var sportsExitStopped = false
    private var sportsBackgrounded = false
    private val stopOnExit: Boolean get() = intent?.getBooleanExtra(EXTRA_STOP_ON_EXIT, false) == true
    private fun playbackBlocked() = sportsExitStopped || isFinishing || isDestroyed || (stopOnExit && sportsBackgrounded)
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var infoCard: View
    private lateinit var infoLogo: ImageView
    private lateinit var infoLcn: TextView
    private lateinit var infoChannel: TextView
    private lateinit var infoNowTitle: TextView
    private lateinit var infoProgress: View
    private lateinit var infoUpNext: TextView
    private lateinit var tunePill: TextView
    private lateinit var bufferLoader: tv.onnowtv.livetv.ui.OrbitalLoaderView

    // v2.16.38 — selectable playback backend (ExoPlayer / LibVLC).
    // Read once from PlayerPrefs in onCreate; switched at runtime
    // via the settings cog without leaving the activity.
    private var backend: PlayerPrefs.Backend = PlayerPrefs.Backend.EXO
    private var vlcController: VlcPlayerController? = null
    private lateinit var vlcVideoLayout: VLCVideoLayout
    private lateinit var settingsCog: ImageButton

    // v2.9.1: brand-styled bottom controls bar + dedicated info
    // card.  All views live in `activity_player.xml`; init in
    // `onCreate()`.  See `showControlsBar()` for the open / auto-
    // hide flow.
    private lateinit var controlsBar: LinearLayout
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnRewind: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnSubtitles: ImageButton
    private lateinit var btnAspect: ImageButton
    private lateinit var btnInfo: ImageButton
    private lateinit var playerInfoCard: LinearLayout
    private lateinit var playerInfoLogo: ImageView
    private lateinit var playerInfoChannel: TextView
    private lateinit var playerInfoProgramme: TextView
    private lateinit var playerInfoDescription: TextView

    // v2.10 — design-spec overlay views.  Live in `activity_player.xml`
    // and are bound in `onCreate`.  Together they form the bottom
    // info panel + the top-right clock block from the reference
    // image.
    private lateinit var playerOverlay: LinearLayout
    private lateinit var clockBlock: LinearLayout
    private lateinit var clockTime: TextView
    private lateinit var clockAmPm: TextView
    private lateinit var clockDate: TextView
    private lateinit var infoLcnView: TextView
    private lateinit var infoLogoView: ImageView
    private lateinit var infoLiveRed: TextView
    private lateinit var infoProgrammeView: TextView
    private lateinit var infoLiveChip: TextView
    private lateinit var infoSegment: TextView
    private lateinit var infoDescriptionView: TextView
    private lateinit var infoTimeRange: TextView
    private lateinit var infoProgressView: android.widget.ProgressBar
    private lateinit var infoNextTitle: TextView
    private lateinit var infoNextDescription: TextView
    private lateinit var infoNextTime: TextView
    // v2.11 — reference-banner views
    private lateinit var infoChannelName: TextView
    private lateinit var infoNextThumb: ImageView
    private lateinit var infoElapsed: TextView
    private lateinit var infoDuration: TextView
    private lateinit var btnChUp: ImageButton
    private lateinit var btnChDown: ImageButton
    private lateinit var btnSwap: View
    private lateinit var btnFavorite: ImageButton
    private lateinit var btnPlayPauseLabel: TextView
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockHourFmt get() = tv.onnowtv.livetv.data.Settings.hourFmt(this)
    private val clockAmPmFmt = SimpleDateFormat("a", Locale.UK)
    private val clockDateFmt = SimpleDateFormat("EEE, MMM d", Locale.UK)
    private val timeRangeFmt get() = tv.onnowtv.livetv.data.Settings.timeFmt(this)
    /** Id of the channel we were watching immediately before the
     *  current one.  `null` on first boot.  Powers a strict two-
     *  channel toggle for the SWAP BACK button — pressing it flips
     *  between "current" and "previous", and successive presses
     *  ping-pong those two entries regardless of any channels the
     *  user visited in-between via CH±. */
    private var previousChannelId: String? = null
    // v2.16.9 — kept for legacy references only; live SWAP BACK now
    // reads from PreviousChannelMemory (process-scoped) instead.
    private val controlsHideHandler = Handler(Looper.getMainLooper())
    private var subtitlesEnabled: Boolean = false
    private val aspectModes = intArrayOf(
        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL,
        androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH,
    )
    private val aspectLabels = arrayOf("Fit", "Zoom", "Fill", "16:9")
    private var aspectModeIndex = 0

    private val hideHandler = Handler(Looper.getMainLooper())
    private val numberHandler = Handler(Looper.getMainLooper())
    private val progressHandler = Handler(Looper.getMainLooper())
    private val retryHandler = Handler(Looper.getMainLooper())
    private var failoverHops = 0
    private val numberBuffer = StringBuilder()
    private var currentChannel: Channel? = null
    private var loadingOverlay: tv.onnowtv.livetv.ui.PlayerLoadingOverlay? = null
    /** Recordings are seekable files, unlike live channels. */
    private val catchUp by lazy { intent.getStringExtra(EXTRA_SUBTITLE)?.startsWith("CATCH UP") == true }
    private val seekHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val seekTick = object : Runnable {
        override fun run() { updateCatchUpProgress(); seekHandler.postDelayed(this, 1_000L) }
    }
    private val clockFmt get() = tv.onnowtv.livetv.data.Settings.timeFmt(this)
    /** Number of consecutive failed attempts on the CURRENT channel.
     *  Resets to 0 whenever the user tunes to a different channel.
     *  Used to back off if the upstream provider keeps returning
     *  503 (concurrent-stream limit, rate-limit, etc.). */
    private var consecutiveFailures = 0

    private val overlayMode: Boolean get() = this is LiveOverlayActivity

    /** The view actually showing the picture: the guide's grown window in overlay mode. */
    private fun videoView(): PlayerView =
        (if (overlayMode && usingSharedPlayer) LivePreviewSession.fullscreenHost() else null) ?: playerView

    private fun makeOpaque() {
        if (!overlayMode) return
        findViewById<ViewGroup>(android.R.id.content).getChildAt(0).setBackgroundColor(android.graphics.Color.BLACK)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        PhoneMode.fullScreen(this)
        if (overlayMode) {
            // The guide's own video window is already full screen underneath us.
            (findViewById<ViewGroup>(android.R.id.content).getChildAt(0)).background = null
            findViewById<View>(R.id.player_view).visibility = View.GONE
        }

        // v2.10.15 — Per-channel EPG warms lazily.  The previous
        // bulk `EpgCache.load` was a no-op against the new v3
        // per-channel cache anyway (load() returns an empty map);
        // we lazy-fill `diskEpg` from disk on first overlay paint
        // via `ensureEpgFor`.
        val appCtx = applicationContext

        playerView    = findViewById(R.id.player_view)
        status        = findViewById(R.id.player_status)
        infoCard      = findViewById(R.id.info_card)
        infoLogo      = findViewById(R.id.info_logo)
        infoLcn       = findViewById(R.id.info_lcn)
        infoChannel   = findViewById(R.id.info_channel)
        infoNowTitle  = findViewById(R.id.info_now_title)
        infoProgress  = findViewById(R.id.info_progress)
        infoUpNext    = findViewById(R.id.info_up_next)
        tunePill      = findViewById(R.id.tune_pill)
        bufferLoader  = findViewById(R.id.buffer_loader)
        bufferLoader.labelled("Buffering", 230)
        vlcVideoLayout = findViewById(R.id.vlc_video_layout)
        settingsCog   = findViewById(R.id.player_settings_cog)
        backend       = PlayerPrefs.getBackend(this)

        // v2.9.1 — bottom control bar + info card.
        controlsBar   = findViewById(R.id.player_controls_bar)
        btnPlayPause  = findViewById(R.id.btn_player_playpause)
        btnRewind     = findViewById(R.id.btn_player_rewind)
        btnForward    = findViewById(R.id.btn_player_forward)
        btnSubtitles  = findViewById(R.id.btn_player_subtitles)
        // Legacy aspect/info buttons are hidden 0×0 views kept in
        // the layout strictly to preserve back-compat for the
        // wirePlayerControls() listeners.  They never receive focus
        // and the user never sees them — the new design replaced
        // them with the dedicated Swap / CH±/Favourite buttons.
        btnAspect     = findViewById(R.id.btn_player_aspect)
        btnInfo       = findViewById(R.id.btn_player_info)
        playerInfoCard = findViewById(R.id.player_info_card)
        // Legacy hidden `player_info_logo_legacy` — kept so the old
        // showPlayerInfoCard()/renderPlayerInfoCard() code paths do
        // not NPE.  The new design uses `infoLogoView` instead.
        playerInfoLogo = findViewById(R.id.player_info_logo_legacy)
        playerInfoChannel = findViewById(R.id.player_info_channel)
        // v2.10 — bind legacy programme/description fields to hidden
        // 0×0 placeholders so the legacy code path can never modify
        // the visible new NOW/NEXT panel up top.
        playerInfoProgramme = findViewById(R.id.player_info_programme_legacy)
        playerInfoDescription = findViewById(R.id.player_info_description_legacy)

        // v2.10 — new design-spec overlay views.  These compose the
        // bottom NOW/NEXT info panel + the top-right CLOCK/DATE
        // column.  Together they slide in/out as a single overlay
        // whenever the user interacts with the remote.
        playerOverlay     = findViewById(R.id.player_overlay)
        clockBlock        = findViewById(R.id.player_clock_block)
        clockTime         = findViewById(R.id.player_clock_time)
        clockAmPm         = findViewById(R.id.player_clock_ampm)
        clockDate         = findViewById(R.id.player_clock_date)
        infoLcnView       = findViewById(R.id.player_info_lcn)
        infoLogoView      = findViewById(R.id.player_info_logo)
        infoLiveRed       = findViewById(R.id.player_info_live_red)
        infoProgrammeView = findViewById(R.id.player_info_programme)
        infoLiveChip      = findViewById(R.id.player_info_live_chip)
        infoSegment       = findViewById(R.id.player_info_segment)
        infoDescriptionView = findViewById(R.id.player_info_description)
        infoTimeRange     = findViewById(R.id.player_info_time_range)
        infoProgressView  = findViewById(R.id.player_info_progress)
        if (catchUp) setUpCatchUpScrubber()
        infoNextTitle     = findViewById(R.id.player_info_next_title)
        infoNextDescription = findViewById(R.id.player_info_next_description)
        infoNextTime      = findViewById(R.id.player_info_next_time)
        infoChannelName   = findViewById(R.id.player_info_channel_name)
        infoNextThumb     = findViewById(R.id.player_info_next_thumb)
        infoElapsed       = findViewById(R.id.player_info_elapsed)
        infoDuration      = findViewById(R.id.player_info_duration)
        btnChUp           = findViewById(R.id.btn_player_chup)
        btnChDown         = findViewById(R.id.btn_player_chdown)
        btnSwap           = findViewById(R.id.btn_player_swap)
        btnFavorite       = findViewById(R.id.btn_player_favorite)
        btnPlayPauseLabel = findViewById(R.id.btn_player_playpause_label)

        wirePlayerControls()

        val url = intent.getStringExtra(EXTRA_URL)?.let { u -> val r = intent.getLongExtra(EXTRA_RESUME_MS, 0L); if (r > 0 && shift != null) shiftUrlAt(r) else u }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val channelId = intent.getStringExtra(EXTRA_CHANNEL_ID)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        usingSharedPlayer = intent.getBooleanExtra(EXTRA_USE_SHARED_PLAYER, false)

        if (url.isNullOrBlank()) {
            finish(); return
        }

        // Locate the channel in PlaybackQueue so we can drive the
        // info overlay + zap navigation.  Falls back to a synthetic
        // channel when the player was launched without a queue
        // (e.g. via deep link).
        currentChannel = channelId
            ?.let { id -> PlaybackQueue.channels.firstOrNull { it.id == id } }
            ?: Channel(
                id = channelId ?: "",
                name = title,
                lcn = null,
                logoUrl = null,
                categoryId = null,
                streamUrl = url,
                epgChannelId = channelId,
            )

        if (!usingSharedPlayer || backend == PlayerPrefs.Backend.VLC) showLoadingOverlay(title)

        if (backend == PlayerPrefs.Backend.VLC) {
            // VLC never adopts the shared Exo preview session — release
            // it first so the single-stream Xtream slot is freed before
            // VLC opens its own connection.
            if (usingSharedPlayer) {
                LivePreviewSession.release()
                usingSharedPlayer = false
            }
            buildVlcPlayer()
            tuneTo(currentChannel!!, initial = true)
        } else if (usingSharedPlayer) {
            attachSharedPlayer(currentChannel!!)
        } else {
            buildPlayer()
            tuneTo(currentChannel!!, initial = true)
        }
        startProgressTicker()

        // v2.16.29 — Announce presence to the launcher-admin Live tab.
        currentChannel?.let { tv.onnowtv.livetv.data.PresenceReporter.start(this, it) }
        // v2.18.0 — Tell the phone Companion app what we're watching.
        currentChannel?.let { broadcastNowPlaying(it) }

        // Attach the reminder watcher so a programme that's about
        // to start can pop a banner at the top-right of the player.
        // OK on the banner switches channel via PlaybackQueue.
        val rootFrame = findViewById<android.widget.FrameLayout>(android.R.id.content)
        val playerRoot = (rootFrame.getChildAt(0) as? android.widget.FrameLayout) ?: rootFrame
        setUpKickoffButton(playerRoot)
        if (catchUp && shift != null) { addBigSkipButtons(); seekHandler.postDelayed(shiftSave, 5_000L) }
        ReminderWatcher.attach(this, playerRoot) { reminder ->
            val channel = ReminderWatcher.buildChannelFromBundle(reminder.channelId)
            if (channel != null) {
                // Re-seat PlaybackQueue to the reminder's category
                // so up/down inside the player works after the jump.
                val bundle = BundleHolder.current?.let { tv.onnowtv.livetv.data.ParentalLock.visible(this@PlayerActivity, it) }
                val siblings = bundle?.channels
                    ?.filter { it.categoryId == channel.categoryId && it.categoryId != null }
                    ?.ifEmpty { bundle.channels } ?: listOf(channel)
                PlaybackQueue.setQueue(siblings, channel.id)
                tuneTo(channel)
            }
        }
    }

    /**
     * Reuse the process-wide [LivePreviewSession] player so the
     * stream that was already running in the EPG's preview window
     * continues with no buffer hit — the [PlayerView] simply
     * adopts the live surface.  See [LivePreviewSession] for the
     * lifecycle contract.
     */
    private var sharedBufferOwner: Player? = null
    private val sharedBufferListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) { bufferLoader.visibility = if (state == Player.STATE_BUFFERING) View.VISIBLE else View.GONE }
    }
    private fun attachSharedPlayer(channel: Channel) {
        val p = LivePreviewSession.getOrCreate(this)
        player = p
        if (overlayMode) {
            LivePreviewSession.fullscreenHost()?.let { if (it.player !== p) LivePreviewSession.attachTo(it) }
        } else {
            // Full rebind + picture guard (a plain `playerView.player = p` could keep a stale surface).
            if (playerView.isLaidOut && playerView.width > 0) LivePreviewSession.attachTo(playerView)
            else { playerView.player = p; playerView.doOnLayout { LivePreviewSession.attachTo(playerView) } }
        }
        // Per user request: full-screen playback must stay full
        // colour — no controller overlay, no dimming.
        playerView.useController = false
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        // This path had no buffering sign at all: a stalled channel just sat on a still or black picture.
        sharedBufferOwner?.removeListener(sharedBufferListener); p.addListener(sharedBufferListener); sharedBufferOwner = p
        bufferLoader.visibility = if (p.playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE

        // If the shared player happens to be on a different channel
        // (e.g. the rail fullscreen button was pressed while the
        // preview was empty), bring it onto the requested channel
        // now.  Otherwise we just adopt the running playback.
        if (LivePreviewSession.currentChannel?.id != channel.id) {
            LivePreviewSession.setChannel(this, channel)
        }
        renderInfoCard(channel)
        // v2.11 — CRITICAL: this path previously never warmed the
        // per-channel EPG, so the banner's synopsis / times stayed
        // blank whenever playback started from the preview window.
        // Pre-paint the overlay and lazy-fetch EPG right away so
        // the banner is fully populated the first time it opens.
        populateOverlay(channel)
        updateFavoriteIcon()
        ensureEpgFor(channel)
        // Surface stays clean — no transient "Tuning…" because the
        // user already saw the stream in the preview.
        // Open with the banner up: channel, programme, timeline and description.
        playerOverlay.post { if (!isFinishing) showControlsBar() }
    }

    /* ─────────────────── ExoPlayer ─────────────────── */

    private fun buildPlayer() {
        val loadControl = TiviMateProfile.loadControl(this)

        // OkHttp data source — EXACT copy of Vesper's working
        // config.  Keep-alive ON (5-minute pool TTL) — Vesper has
        // been streaming the same Xtream `.ts` feeds successfully
        // with this setup for months.  Connection-close was wrong
        // for our provider — it caused ExoPlayer to report
        // ERROR_CODE_IO_NETWORK_CONNECTION_FAILED mid-segment.
        val okClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .build()
        val httpFactory = OkHttpDataSource.Factory(okClient)
            .setUserAgent(UA)
            .setDefaultRequestProperties(
                mapOf(
                    "Accept-Language" to "en,en-US;q=0.9",
                    "Connection" to "keep-alive",
                ),
            )
        // Cache the http client so we can evict its connection pool
        // on activity teardown — single-stream Xtream credentials
        // need the slot freed when the user exits the player.
        cachedHttpClient = okClient
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpFactory)

        val bandwidth = DefaultBandwidthMeter.Builder(this).build()

        val p = ExoPlayer.Builder(this, TiviMateProfile.renderersFactory(this))
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .setBandwidthMeter(bandwidth)
            .build()
            .apply {
                val aLang = tv.onnowtv.livetv.data.Settings.audioLanguage
                val sLang = tv.onnowtv.livetv.data.Settings.subtitleLanguage
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .apply { if (aLang != "any") setPreferredAudioLanguages(aLang, aLang.take(2)) }
                    .setPreferredTextLanguages(sLang, sLang.take(2))
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !tv.onnowtv.livetv.data.Settings.subtitlesOn)
                    .build()
                TiviMateProfile.apply(this)
            }

        playerView.player = p
        // Per user request, full-screen playback never shows a
        // controller overlay — keep the screen full-colour with no
        // dimming whatsoever.
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        playerView.useController = false
        player = p

        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (playbackBlocked()) return
                Log.w("PlayerActivity", "playback error: ${error.errorCodeName}", error)
                val httpCode = extractHttpStatus(error)
                if (httpCode == 503 && consecutiveFailures < 3) {
                    consecutiveFailures += 1
                    val delay = 800L * (1 shl (consecutiveFailures - 1))  // 0.8 / 1.6 / 3.2 s
                    status.text = "Provider busy (503) — retrying in ${delay / 1000.0}s…"
                    scheduleRetry(delay)
                } else if (intent.getBooleanExtra(EXTRA_FAILOVER_QUEUE, false) && failoverHops < 6) {
                    failoverHops += 1
                    val next = PlaybackQueue.next()
                    if (next != null) {
                        status.text = "Channel failed — trying ${next.name}…"
                        consecutiveFailures = 0
                        retryHandler.postDelayed({ tuneTo(next) }, 600L)
                    } else {
                        status.text = buildErrorMessage(error); loadingOverlay?.dismiss()
                    }
                } else if (consecutiveFailures < 8) {
                    // A dropped connection hours in used to leave a black picture until the app was reopened: reconnect instead.
                    consecutiveFailures += 1
                    status.text = "Connection lost — reconnecting…"
                    scheduleRetry(minOf(15_000L, 1_000L * (1 shl (consecutiveFailures - 1))))
                } else {
                    status.text = buildErrorMessage(error); loadingOverlay?.dismiss()
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> {
                        status.text = ""
                        loadingOverlay?.dismiss()
                        consecutiveFailures = 0
                        bufferLoader.visibility = View.GONE
                        // First frame is on screen — hide the
                        // transport controller AND the info card
                        // immediately so the picture fills the
                        // whole screen at full brightness.  The
                        // user can press OK / INFO / D-pad to
                        // bring them back.
                        playerView.hideController()
                        hideHandler.removeCallbacksAndMessages(null)
                        infoCard.animate().cancel()
                        infoCard.animate().alpha(0f).setDuration(180)
                            .withEndAction { infoCard.visibility = View.GONE }
                            .start()
                    }
                    Player.STATE_BUFFERING -> {
                        // Branded orbital spinner instead of the
                        // generic PlayerView one.  Centred over the
                        // black canvas while the stream warms up.
                        bufferLoader.visibility = View.VISIBLE
                    }
                    Player.STATE_ENDED -> {
                        // A live channel never really ends: the provider closed the connection, so open it again.
                        if (!catchUp && !playbackBlocked() && consecutiveFailures < 8) {
                            consecutiveFailures += 1
                            bufferLoader.visibility = View.VISIBLE
                            scheduleRetry(minOf(15_000L, 1_000L * (1 shl (consecutiveFailures - 1))))
                        } else {
                            bufferLoader.visibility = View.GONE
                            status.text = "Stream ended"
                        }
                    }
                    Player.STATE_IDLE -> {
                        bufferLoader.visibility = View.GONE
                    }
                    else -> Unit
                }
            }
        })
    }

    /* ─────────────────── v2.16.38 LibVLC backend ─────────────────── */

    /** Build (or rebuild) the LibVLC controller and flip the video
     *  surfaces so `vlc_video_layout` is the active layer. */
    /** Team crests for catch-up games, channel logo + name otherwise; gone on the first frame or an error. */
    private fun showLoadingOverlay(title: String) {
        val ch = currentChannel ?: return
        val overlay = tv.onnowtv.livetv.ui.PlayerLoadingOverlay(this)
        findViewById<android.widget.FrameLayout>(android.R.id.content).addView(overlay, android.widget.FrameLayout.LayoutParams(-1, -1))
        loadingOverlay = overlay
        fun team(prefix: String): tv.onnowtv.livetv.ui.PlayerLoadingOverlay.Team? {
            val name = intent.getStringExtra("extra_${prefix}_name")?.takeIf { it.isNotBlank() } ?: return null
            val color = intent.getStringExtra("extra_${prefix}_color")?.let { runCatching { android.graphics.Color.parseColor(if (it.startsWith("#")) it else "#$it") }.getOrNull() }
            return tv.onnowtv.livetv.ui.PlayerLoadingOverlay.Team(name, intent.getStringExtra("extra_${prefix}_logo"), color)
        }
        val home = team("home"); val away = team("away")
        val subtitle = intent.getStringExtra(EXTRA_SUBTITLE)
        val catchUp = subtitle?.startsWith("CATCH UP") == true
        overlay.show(
            eyebrow = intent.getStringExtra(EXTRA_LOADING_EYEBROW) ?: if (catchUp) "↺  CATCH UP" else "●  LIVE TV",
            title = title.ifBlank { ch.name },
            subtitle = if (catchUp) subtitle?.removePrefix("CATCH UP · ") else ch.name.takeIf { it != title },
            home = home, away = away, logo = ch.logoUrl,
            message = when { home != null && away != null -> "LOADING YOUR GAME…"; catchUp -> "LOADING YOUR PROGRAMME…"; else -> "TUNING IN…" },
        )
        overlay.postDelayed({ overlay.dismiss() }, 30_000L)
    }

    private fun buildVlcPlayer() {
        playerView.player = null
        playerView.visibility = View.GONE
        vlcVideoLayout.visibility = View.VISIBLE
        vlcController = VlcPlayerController(
            applicationContext,
            vlcVideoLayout,
            object : VlcPlayerController.Callbacks {
                override fun onReady() {
                    runOnUiThread {
                        status.text = ""
                        loadingOverlay?.dismiss()
                        consecutiveFailures = 0
                        bufferLoader.visibility = View.GONE
                        hideHandler.removeCallbacksAndMessages(null)
                        infoCard.animate().cancel()
                        infoCard.animate().alpha(0f).setDuration(180)
                            .withEndAction { infoCard.visibility = View.GONE }
                            .start()
                        syncPlayPauseGlyph()
                    }
                }
                override fun onBuffering(buffering: Boolean) {
                    runOnUiThread {
                        bufferLoader.visibility = if (buffering) View.VISIBLE else View.GONE
                    }
                }
                override fun onEnded() {
                    runOnUiThread {
                        bufferLoader.visibility = View.GONE
                        status.text = "Stream ended"
                    }
                }
                override fun onError(message: String) {
                    runOnUiThread {
                        bufferLoader.visibility = View.GONE
                        if (consecutiveFailures < 3) {
                            consecutiveFailures += 1
                            val delay = 800L * (1 shl (consecutiveFailures - 1))
                            status.text = "Stream error — retrying in ${delay / 1000.0}s…"
                            scheduleRetry(delay)
                        } else {
                            status.text = message
                        }
                    }
                }
            },
        )
    }

    /** Settings-cog dialog — pick ExoPlayer or LibVLC.  The choice
     *  persists via [PlayerPrefs] and applies immediately by
     *  re-tuning the current channel on the new backend. */
    private fun showBackendPicker() {
        val backends = PlayerPrefs.Backend.values()
        val labels = backends.map { it.label }.toTypedArray()
        val checked = backends.indexOf(backend)
        AlertDialog.Builder(this)
            .setTitle("Player engine")
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                dialog.dismiss()
                val chosen = backends[which]
                if (chosen != backend) {
                    PlayerPrefs.setBackend(this, chosen)
                    switchBackend(chosen)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** Tear down the active backend, build the other one, and
     *  re-tune the current channel — all without leaving the
     *  activity or dismissing the overlay. */
    // "Fix no audio": this channel only is played with LibVLC; the next channel (or leaving the player) goes back to the chosen engine.
    private var audioFixOn = false
    private var btnFixAudio: android.widget.TextView? = null
    private fun addFixAudioButton() {
        val row = btnSwap.parent as? android.view.ViewGroup ?: return
        val d = resources.displayMetrics.density
        fun face(focused: Boolean) = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF2F6BFF.toInt(), 0xFF7A3CFF.toInt())).apply {
            cornerRadius = 100f * d; if (focused) setStroke((2.5f * d).toInt(), android.graphics.Color.WHITE) }
        val b = android.widget.TextView(this).apply {
            text = "♪  FIX NO AUDIO"; setTextColor(android.graphics.Color.WHITE); textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD; letterSpacing = 0.08f
            setPadding((18 * d).toInt(), (11 * d).toInt(), (18 * d).toInt(), (11 * d).toInt())
            isFocusable = true; isClickable = true; tag = "player-fix-audio"
            background = face(false)
            setOnFocusChangeListener { v, f -> v.background = face(f); v.scaleX = if (f) 1.06f else 1f; v.scaleY = if (f) 1.06f else 1f; if (f) bumpControlsHide() }
            setOnClickListener {
                if (backend != PlayerPrefs.Backend.VLC) {
                    audioFixOn = true
                    switchBackend(PlayerPrefs.Backend.VLC)
                    android.widget.Toast.makeText(this@PlayerActivity, "Audio fix on for this channel", android.widget.Toast.LENGTH_SHORT).show()
                    refreshFixAudio(); btnPlayPause.requestFocus()
                }
                bumpControlsHide()
            }
        }
        row.addView(b, row.indexOfChild(btnSwap) + 1, android.widget.LinearLayout.LayoutParams(-2, -2).apply { marginEnd = (14 * d).toInt() })
        btnFixAudio = b
        refreshFixAudio()
    }
    private fun refreshFixAudio() { btnFixAudio?.visibility = if (catchUp || backend == PlayerPrefs.Backend.VLC) View.GONE else View.VISIBLE }

    private fun switchBackend(newBackend: PlayerPrefs.Backend, retune: Boolean = true) {
        if (playbackBlocked()) return
        if (newBackend == backend) return
        status.text = "Switching player…"
        retryHandler.removeCallbacksAndMessages(null)
        consecutiveFailures = 0
        if (newBackend == PlayerPrefs.Backend.VLC) {
            if (usingSharedPlayer) {
                // Free the shared Exo session's upstream slot before
                // VLC opens its own connection (single-stream account).
                makeOpaque()
                playerView.player = null
                LivePreviewSession.release()
                usingSharedPlayer = false
                player = null
            } else {
                releaseUpstream()
                player?.release()
                player = null
                try { cachedHttpClient?.connectionPool?.evictAll() } catch (_: Throwable) {}
                cachedHttpClient = null
                playerView.player = null
            }
            backend = newBackend
            buildVlcPlayer()
        } else {
            vlcController?.release()
            vlcController = null
            vlcVideoLayout.visibility = View.GONE
            backend = newBackend
            playerView.visibility = View.VISIBLE
            buildPlayer()
        }
        refreshFixAudio()
        if (!retune) return
        val ch = currentChannel ?: return
        status.text = "Tuning…"
        val url = tv.onnowtv.livetv.data.AuthStore.rewriteStreamUrl(this, ch.streamUrl)
        if (backend == PlayerPrefs.Backend.VLC) {
            bufferLoader.visibility = View.VISIBLE
            vlcController?.tune(url)
        } else {
            val p = player ?: return
            p.setMediaItem(MediaItem.fromUri(url))
            p.playWhenReady = true
            p.prepare()
        }
        syncPlayPauseGlyph()
    }

    /**
     * Pull the most useful diagnostic info out of a PlaybackException
     * — for `Bad HTTP status` we extract the actual HTTP code from
     * the cause chain so the user knows whether it's 403 (blocked)
     * vs 404 (missing) vs 500 (server failure).
     */
    private fun buildErrorMessage(error: PlaybackException): String {
        val name = error.errorCodeName
        val code = extractHttpStatus(error)
        return if (code != null) "Playback failed — HTTP $code" else "Playback failed — $name"
    }

    /** Walk the cause chain looking for the numeric HTTP status code
     *  carried by InvalidResponseCodeException so we can surface it
     *  to the user AND drive 503-retry logic. */
    private fun extractHttpStatus(error: PlaybackException): Int? {
        var c: Throwable? = error
        while (c != null) {
            val cls = c::class.java.simpleName
            // media3 uses `HttpDataSource.InvalidResponseCodeException`
            // which has a public `responseCode: Int` field.
            if (cls.contains("InvalidResponseCode")) {
                try {
                    val field = c::class.java.getField("responseCode")
                    val v = field.getInt(c)
                    if (v > 0) return v
                } catch (_: Throwable) { /* ignore reflection failures */ }
            }
            val msg = c.message ?: ""
            Regex("Response code: (\\d{3})").find(msg)?.groupValues?.get(1)
                ?.toIntOrNull()?.let { return it }
            c = c.cause
        }
        return null
    }

    /**
     * Fully kill any open upstream socket so the provider's
     * concurrent-stream tracker releases our slot immediately.
     * Called before every tune-in AND on activity teardown — the
     * user is allowed only ONE simultaneous stream on their
     * Xtream credentials so we cannot afford to leave a stale
     * connection sitting in the OkHttp pool.
     */
    private fun releaseUpstream() {
        try { vlcController?.stop() } catch (_: Throwable) {}
        val p = player
        if (p != null) {
            try { p.stop() } catch (_: Throwable) {}
            try { p.clearMediaItems() } catch (_: Throwable) {}
        }
        try { cachedHttpClient?.connectionPool?.evictAll() } catch (_: Throwable) {}
        try { cachedHttpClient?.dispatcher?.cancelAll() } catch (_: Throwable) {}
    }

    /**
     * Tune to a given channel by swapping the active MediaItem
     * on the SAME ExoPlayer instance.  This is the fast zap path
     * — Vesper does it this way and it's what the user wants
     * (instant channel changes).  The previous media source is
     * cancelled internally by ExoPlayer when we call
     * `setMediaItem`, so the upstream socket is freed before the
     * new one opens — no double-stream condition.
     */
    private fun tuneTo(channel: Channel, initial: Boolean = false) {
        if (playbackBlocked()) return
        if (audioFixOn && !initial) { audioFixOn = false; switchBackend(PlayerPrefs.getBackend(this), retune = false) }
        // v2.18.0 — Companion now-playing refresh on every zap.
        if (!initial) broadcastNowPlaying(channel)
        // v2.16.9 — SWAP BACK memory lives in a process-scoped
        // singleton (PreviousChannelMemory) so the ping-pong keeps
        // working across Activity restarts.  Every tune records the
        // channel that is now playing; the singleton internally
        // rolls the previous entry so we always know the last two.
        PreviousChannelMemory.rememberTunedChannel(channel.id)
        if (!catchUp) tv.onnowtv.livetv.data.Settings.lastChannelId = channel.id
        if (initial) {
            aspectModeIndex = tv.onnowtv.livetv.data.Settings.defaultAspect.coerceIn(0, aspectModes.size - 1)
            try { videoView().resizeMode = aspectModes[aspectModeIndex] } catch (_: Throwable) {}
        }
        if (currentChannel?.id != channel.id) {
            consecutiveFailures = 0
            retryHandler.removeCallbacksAndMessages(null)
        }
        currentChannel = channel
        // v2.16.29 — Bump the launcher-admin Live tab so it shows
        // the new channel name the moment the user zaps.
        tv.onnowtv.livetv.data.PresenceReporter.start(this, channel)
        if (!initial) status.text = "Tuning…"
        // Hide the transport controls AND the info card the
        // moment we start tuning.  We don't want any chrome on
        // screen during the loading / buffering phase — the user
        // wants the playback area to come up bright and clean.
        playerView.hideController()
        hideHandler.removeCallbacksAndMessages(null)
        infoCard.animate().cancel()
        infoCard.visibility = View.GONE
        infoCard.alpha = 0f
        // v2.9.5 — Substitute the saved user creds before tuning.
        val streamUrl = tv.onnowtv.livetv.data.AuthStore.rewriteStreamUrl(this, channel.streamUrl)
        if (backend == PlayerPrefs.Backend.VLC) {
            val vlc = vlcController ?: return
            bufferLoader.visibility = View.VISIBLE
            vlc.tune(streamUrl)
        } else {
            val p = player ?: return
            p.setMediaItem(MediaItem.fromUri(streamUrl))
            p.playWhenReady = true
            p.prepare()
            if (usingSharedPlayer) {
                // Keep the session in sync so when we shrink back to
                // the EPG the preview shows whatever channel the user
                // last zapped to in full-screen.
                LivePreviewSession.rememberChannel(channel)
            }
        }
        // Pre-populate the info card with the new channel so it's
        // ready to flash when the user presses OK / INFO later.
        renderInfoCard(channel)
        // v2.10 — refresh the bottom NOW/NEXT panel + favourite
        // icon so they're already correct if the overlay is open.
        populateOverlay(channel)
        updateFavoriteIcon()
        // v2.10.3 — if we don't have EPG for this channel yet,
        // kick off a background fetch so the description fills in
        // a moment later (same code path EpgActivity uses).
        ensureEpgFor(channel)
    }

    /**
     * Schedule a delayed retry of the current channel.  Used when
     * the upstream provider returns HTTP 503 (concurrent-stream
     * limit / rate-limit) — a short pause usually clears the
     * provider's session tracker so the next request succeeds.
     */
    private fun scheduleRetry(delayMs: Long) {
        if (playbackBlocked()) return
        val ch = currentChannel ?: return
        retryHandler.removeCallbacksAndMessages(null)
        retryHandler.postDelayed({
            if (playbackBlocked()) return@postDelayed
            val url = if (catchUp && shift != null) shiftUrlAt(shiftLastPos) else tv.onnowtv.livetv.data.AuthStore.rewriteStreamUrl(this, ch.streamUrl)
            if (backend == PlayerPrefs.Backend.VLC) {
                vlcController?.tune(url)
            } else {
                val p = player ?: return@postDelayed
                p.setMediaItem(MediaItem.fromUri(url))
                p.playWhenReady = true
                p.prepare()
            }
            status.text = "Reconnecting…"
        }, delayMs)
    }

    /* ─────────── v2.18.9 — Frozen-frame stall watchdog ───────────
     * Live TS/HLS sources occasionally stall WITHOUT raising a
     * player error: the picture freezes on one frame and sits there
     * for hours unless the user manually re-tunes.  Poll the
     * playback position every 5 s — if it hasn't advanced for ≥15 s
     * while playback is supposed to be running, kill the upstream
     * socket and force a full re-tune of the current channel (same
     * path as the 503 retry).  Covers BOTH backends. */
    private val stallHandler = Handler(Looper.getMainLooper())
    private var stallLastPos = Long.MIN_VALUE
    private var stallSinceMs = 0L
    private var lastStallRecoveryMs = 0L

    private fun startStallWatchdog() {
        if (playbackBlocked()) return
        stallHandler.removeCallbacksAndMessages(null)
        stallLastPos = Long.MIN_VALUE
        stallSinceMs = 0L
        stallHandler.postDelayed(object : Runnable {
            override fun run() {
                if (playbackBlocked()) return
                try { checkForStall() } catch (_: Throwable) {}
                if (!playbackBlocked()) stallHandler.postDelayed(this, 5_000L)
            }
        }, 5_000L)
    }

    private fun checkForStall() {
        if (playbackBlocked()) return
        // Only police playback while this activity is front-most —
        // backgrounded playback is torn down by onStop anyway.
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            stallLastPos = Long.MIN_VALUE
            stallSinceMs = 0L
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val pos: Long
        val shouldBePlaying: Boolean
        if (backend == PlayerPrefs.Backend.VLC) {
            val vlc = vlcController ?: return
            pos = vlc.positionMs()
            shouldBePlaying = vlc.isPlaying()
        } else {
            val p = player ?: return
            pos = p.currentPosition
            shouldBePlaying = p.playWhenReady &&
                (p.playbackState == Player.STATE_READY ||
                 p.playbackState == Player.STATE_BUFFERING)
        }
        if (!shouldBePlaying || pos < 0) {
            stallLastPos = Long.MIN_VALUE
            stallSinceMs = 0L
            return
        }
        if (pos != stallLastPos) {
            stallLastPos = pos
            stallSinceMs = now
            return
        }
        if (stallSinceMs == 0L) { stallSinceMs = now; return }
        if (now - stallSinceMs < 15_000L) return
        if (now - lastStallRecoveryMs < 20_000L) return  // never hammer
        lastStallRecoveryMs = now
        stallSinceMs = 0L
        stallLastPos = Long.MIN_VALUE
        Log.w("PlayerActivity", "stall watchdog: position frozen ≥15 s — re-tuning")
        status.text = "Stream stalled — reconnecting…"
        // Kill the dead upstream socket first so the provider frees
        // our single-stream slot, then re-tune fresh.
        releaseUpstream()
        scheduleRetry(400L)
    }

    /* ─────────────────── Channel info overlay ─────────────────── */

    private fun renderInfoCard(channel: Channel) {
        infoChannel.text = channel.name
        infoLcn.text = channel.lcn?.let { "CH $it" } ?: "LIVE"

        if (!channel.logoUrl.isNullOrBlank()) {
            infoLogo.load(channel.logoUrl) { crossfade(true); crossfade(160) }
        } else {
            infoLogo.setImageDrawable(null)
        }

        val (now, next) = currentProgramme(channel)
        if (now != null) {
            infoNowTitle.text = now.title
            infoUpNext.text = next?.let {
                "UP NEXT · ${clockFmt.format(Date(it.startMs)).uppercase(Locale.UK)} · ${it.title}"
            } ?: ""
            renderProgress(now)
        } else {
            infoNowTitle.text = ""
            infoUpNext.text = ""
            setProgressWidth(0f)
        }
    }

    /** v2.10.3 — Per-channel EPG merged from on-disk [EpgCache]
     *  (populated by EpgActivity's lazy fetcher).  Player reads
     *  from BundleHolder first (priority preload), then this map
     *  for everything else.  Lazy-filled by [ensureEpgFor]. */
    private var diskEpg: Map<String, List<Programme>> = emptyMap()
    private val epgInflight = mutableSetOf<String>()

    private fun currentProgramme(channel: Channel): Pair<Programme?, Programme?> {
        val sid = channel.epgChannelId?.takeIf { it.isNotBlank() }
            ?: return null to null
        // 1) Priority-channel data lives in BundleHolder.current.epg
        // 2) Lazy-fetched per-channel data lives in [diskEpg]
        val list = BundleHolder.current?.epg?.get(sid)?.takeIf { it.isNotEmpty() }
            ?: diskEpg[sid]
            ?: return null to null
        val now = System.currentTimeMillis()
        val current = list.firstOrNull { it.isLiveAt(now) }
        val next = if (current != null) {
            list.firstOrNull { it.startMs > current.startMs }
        } else {
            list.firstOrNull { it.startMs > now }
        }
        return current to next
    }

    /** Fire-and-forget: if we have no programme data for this
     *  channel, fetch it (disk → network) and re-populate the
     *  overlay when it arrives.  Idempotent via [epgInflight] so
     *  rapid d-pad zaps don't double-fetch.
     *
     *  v2.10.15 — Disk-first: every channel's full 3-day EPG was
     *  streamed to per-channel files during MainActivity's XMLTV
     *  preload, so the disk read (~5 ms) almost always wins and
     *  we never have to touch the network at all. */
    private fun ensureEpgFor(channel: Channel) {
        val sid = channel.epgChannelId?.takeIf { it.isNotBlank() } ?: return
        val haveBundle = BundleHolder.current?.epg?.get(sid)?.isNotEmpty() == true
        val haveDisk = diskEpg[sid]?.isNotEmpty() == true
        if (haveBundle || haveDisk) return
        if (!epgInflight.add(sid)) return
        val appCtx = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            // 1) Disk cache (per-channel file, populated by the
            //    XMLTV preload).
            val fromDisk = try {
                tv.onnowtv.livetv.data.EpgCache.loadChannel(appCtx, sid)
            } catch (_: Throwable) { null }
            if (!fromDisk.isNullOrEmpty()) {
                diskEpg = diskEpg.toMutableMap().also { it[sid] = fromDisk }
                lifecycleScope.launch(Dispatchers.Main) {
                    if (currentChannel?.id == channel.id) populateOverlay(channel)
                }
                epgInflight.remove(sid)
                return@launch
            }

            // 2) Network fallback for channels the XMLTV didn't
            //    cover.
            val fetched = try {
                tv.onnowtv.livetv.data.XtreamRepository
                    .fetchEpgForChannel(sid, ctx = appCtx)
            } catch (_: Throwable) { emptyList() }
            if (fetched.isNotEmpty()) {
                // Persist so the EPG page (and the next cold boot)
                // both see this immediately.
                tv.onnowtv.livetv.data.EpgCache
                    .mergeChannel(appCtx, sid, fetched)
                diskEpg = diskEpg.toMutableMap().also { it[sid] = fetched }
                lifecycleScope.launch(Dispatchers.Main) {
                    if (currentChannel?.id == channel.id) {
                        populateOverlay(channel)
                    }
                }
            }
            epgInflight.remove(sid)
        }
    }

    private fun showInfoCard() {
        // Permanently disabled per user request — full-screen
        // playback must remain free of any overlay dimming.  The
        // info card now lives only as an invisible placeholder
        // inside `activity_player.xml` so the legacy findViewById
        // wiring still resolves cleanly.
        // (No-op.)
    }

    /** Every 30 s, refresh the NOW/UP NEXT + progress bar so they
     *  track real time even on a long-running viewing session. */
    private fun startProgressTicker() {
        progressHandler.post(object : Runnable {
            override fun run() {
                currentChannel?.let { ch ->
                    val (now, next) = currentProgramme(ch)
                    if (now != null) {
                        renderProgress(now)
                        infoUpNext.text = next?.let {
                            "UP NEXT · ${clockFmt.format(Date(it.startMs)).uppercase(Locale.UK)} · ${it.title}"
                        } ?: ""
                    }
                    // v2.10 — keep the bottom info panel fresh too
                    // (only matters while the overlay is visible
                    // but the call is cheap so we always do it).
                    if (::playerOverlay.isInitialized &&
                        playerOverlay.visibility == View.VISIBLE
                    ) {
                        populateOverlay(ch)
                    }
                }
                progressHandler.postDelayed(this, 30_000L)
            }
        })
    }

    private fun renderProgress(p: Programme) {
        val now = System.currentTimeMillis()
        val pct = when {
            now <= p.startMs -> 0f
            now >= p.stopMs -> 1f
            else -> {
                val span = (p.stopMs - p.startMs).coerceAtLeast(1L)
                ((now - p.startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            }
        }
        setProgressWidth(pct)
    }

    private fun setProgressWidth(pct: Float) {
        val parent = infoProgress.parent as? FrameLayout ?: return
        parent.post {
            val full = parent.width
            val lp = infoProgress.layoutParams
            lp.width = (full * pct).toInt().coerceIn(0, full)
            infoProgress.layoutParams = lp
        }
    }

    /* ─────────────────── Number tuning ─────────────────── */

    private fun appendDigit(digit: Char) {
        numberBuffer.append(digit)
        tunePill.text = "→ ${numberBuffer}"
        tunePill.visibility = View.VISIBLE
        numberHandler.removeCallbacksAndMessages(null)
        numberHandler.postDelayed({ commitNumberBuffer() }, NUMBER_PILL_TIMEOUT_MS)
    }

    private fun commitNumberBuffer() {
        val lcn = numberBuffer.toString()
        numberBuffer.clear()
        tunePill.animate().alpha(0f).setDuration(260)
            .withEndAction {
                tunePill.alpha = 1f
                tunePill.visibility = View.GONE
            }
            .start()
        if (lcn.isBlank()) return
        val target = PlaybackQueue.byLcn(lcn)
        if (target != null) {
            tuneTo(target)
        } else {
            status.text = "No channel $lcn"
            hideHandler.postDelayed({ status.text = "" }, 1_500L)
        }
    }

    /* ─────────────────── Key handling ─────────────────── */

    private var softVolIdx = 15
    private var softVolToast: android.widget.Toast? = null
    /** Down while watching: channels of the current category down the left, with what's on. */
    private val channelStrip by lazy {
        tv.onnowtv.livetv.ui.ChannelStrip(this, nowNext = { currentProgramme(it) }, needEpg = { ch, done -> stripEpg(ch, done) },
            art = { title, done ->
                val key = title.lowercase(Locale.UK)
                val hit = upNextArtCache[key]
                if (hit != null) done(hit) else lifecycleScope.launch(Dispatchers.IO) {
                    val url = fetchUpNextBackdrop(title); upNextArtCache[key] = url
                    withContext(Dispatchers.Main) { if (!isFinishing && !isDestroyed) done(url) }
                }
            },
            onPick = { ch, from -> PlaybackQueue.setQueue(from, ch.id); if (ch.id != currentChannel?.id) tuneTo(ch) })
    }
    private val stripEpgTried = mutableSetOf<String>()
    /** Guide data for a channel in the list, from the on-box guide files only (no network while scrolling). */
    private fun stripEpg(ch: Channel, done: () -> Unit) {
        val sid = ch.epgChannelId?.takeIf { it.isNotBlank() } ?: return
        if (!stripEpgTried.add(sid)) return
        val appCtx = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val got = try { tv.onnowtv.livetv.data.EpgCache.loadChannel(appCtx, sid) } catch (_: Throwable) { null }
            if (!got.isNullOrEmpty()) withContext(Dispatchers.Main) { diskEpg = diskEpg.toMutableMap().also { it[sid] = got }; if (!isFinishing && !isDestroyed) done() }
        }
    }

    // While the channel list is showing it gets every key first; otherwise the focused picture view takes OK as a click and opens the controls.
    private var stripAte = -1
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && channelStrip.visible) {
            val code = event.keyCode
            val ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (ok && event.repeatCount > 0) return true
            if (channelStrip.key(code)) { stripAte = code; return true }
        } else if (event.action == KeyEvent.ACTION_UP && event.keyCode == stripAte) { stripAte = -1; return true }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            // Fixed-volume boxes (Fire TV, some HDMI boxes) ignore the system slider: scale the player's own sound instead.
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                val am = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                val p = player
                if (!am.isVolumeFixed || p == null) return super.onKeyDown(keyCode, event)
                softVolIdx = (softVolIdx + if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1).coerceIn(0, 15)
                p.volume = softVolIdx / 15f
                softVolToast?.cancel(); softVolToast = android.widget.Toast.makeText(this, "Volume ${softVolIdx * 100 / 15}%", android.widget.Toast.LENGTH_SHORT).also { it.show() }
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (playerOverlay.visibility == View.VISIBLE) {
                    hideControlsBar()
                    return true
                }
                finish(); return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_PAGE_UP -> {
                // Up from the controls moves onto "Jump to kick-off" when it is on screen.
                kickoffButton?.let { b -> if (keyCode == KeyEvent.KEYCODE_DPAD_UP && b.visibility == View.VISIBLE && !b.hasFocus()) { b.requestFocus(); bumpControlsHide(); return true } }
                if (kickoffButton?.hasFocus() == true) return true
                if (playerOverlay.visibility == View.VISIBLE) {
                    hideControlsBar(); return true
                }
                // Up on the bare picture opens the channel list too (the remote's CH+ still zaps).
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && !catchUp && PlaybackQueue.channels.size > 1 && tv.onnowtv.livetv.data.Settings.playerUpDown != "channels") {
                    channelStrip.show(PlaybackQueue.channels, currentChannel?.id)
                    return true
                }
                PlaybackQueue.prev()?.let { tuneTo(it) }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_PAGE_DOWN -> {
                if (kickoffButton?.hasFocus() == true && playerOverlay.visibility == View.VISIBLE) { btnPlayPause.requestFocus(); bumpControlsHide(); return true }
                // v2.9.1: DOWN now reveals the controls bar instead
                // of zapping channels.  Channel-down moves to the
                // remote's dedicated CHANNEL_DOWN button (handled
                // separately in the case label above when controls
                // are hidden).
                if (playerOverlay.visibility != View.VISIBLE) {
                    if (tv.onnowtv.livetv.data.Settings.playerUpDown == "channels" && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                        PlaybackQueue.next()?.let { tuneTo(it) }
                        return true
                    }
                    // Down on the bare picture: the channel list for this category (OK / Left / Right still bring up the controls).
                    if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !catchUp && PlaybackQueue.channels.size > 1) {
                        channelStrip.show(PlaybackQueue.channels, currentChannel?.id)
                        return true
                    }
                    showControlsBar()
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (!catchUp) return super.onKeyDown(keyCode, event)
                val step = if ((event?.repeatCount ?: 0) > 3) 120_000L else 30_000L
                seekRelative(if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND) -step else step)
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                // Catch-up: LEFT/RIGHT on the bare picture skips through the recording
                // (hold to scrub faster); the controls bar shows where you are.
                if (kickoffButton?.hasFocus() == true && playerOverlay.visibility == View.VISIBLE) return true
                if (catchUp && playerOverlay.visibility != View.VISIBLE) {
                    val held = event?.repeatCount ?: 0
                    val step = when { held > 12 -> 300_000L; held > 4 -> 60_000L; keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> 10_000L; else -> 30_000L }
                    seekRelative(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
                    return true
                }
                // Left on the bare picture: straight to the categories list (Right still brings up the controls).
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && playerOverlay.visibility != View.VISIBLE && PlaybackQueue.channels.isNotEmpty()) {
                    channelStrip.show(PlaybackQueue.channels, currentChannel?.id, categories = true)
                    return true
                }
                // Open controls on L/R from the bare player surface
                // so it's discoverable.  Once visible the standard
                // focus-search d-pad logic takes over.
                if (playerOverlay.visibility != View.VISIBLE) {
                    showControlsBar()
                    return true
                }
                return super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                togglePlayPause()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_INFO -> {
                if (playerOverlay.visibility == View.VISIBLE) {
                    return super.onKeyDown(keyCode, event)  // let the focused button handle it
                }
                showControlsBar()
                return true
            }
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8,
            KeyEvent.KEYCODE_9 -> {
                appendDigit(('0' + (keyCode - KeyEvent.KEYCODE_0)))
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    /* ─────────────────── v2.9.1 control bar ─────────────────── */

    private fun wirePlayerControls() {
        btnPlayPause.setOnClickListener { togglePlayPause(); bumpControlsHide() }
        btnRewind.setOnClickListener { seekRelative(-10_000L); bumpControlsHide() }
        btnForward.setOnClickListener { seekRelative(+10_000L); bumpControlsHide() }
        btnSubtitles.setOnClickListener { toggleSubtitles(); bumpControlsHide() }
        // v2.16.38 — settings cog opens the backend picker
        settingsCog.setOnClickListener { playerSettingsMenu().show(); bumpControlsHide() }
        // v2.10 — new design buttons
        btnChUp.setOnClickListener { channelStep(forward = true); bumpControlsHide() }
        btnChDown.setOnClickListener { channelStep(forward = false); bumpControlsHide() }
        btnSwap.setOnClickListener { if (catchUp) jumpToKickoff() else swapToPreviousChannel(); bumpControlsHide() }
        addFixAudioButton()
        btnFavorite.setOnClickListener { toggleFavorite(); bumpControlsHide() }
        // Legacy aspect/info buttons live as hidden 0×0 views so we
        // don't break old code paths, but they no longer receive
        // focus.  Wire them defensively in case anything still
        // dispatches click events to them.
        btnAspect.setOnClickListener { cycleAspectMode(); bumpControlsHide() }
        btnInfo.setOnClickListener {
            currentChannel?.let { renderPlayerInfoCard(it) }
            showPlayerInfoCard()
            bumpControlsHide()
        }
        // Hide the bar on any focus change to a child of the bar
        // after the inactivity timeout — the bumpControlsHide()
        // calls below restart the countdown on every interaction.
        listOf(
            btnRewind, btnPlayPause, btnForward,
            btnChUp, btnChDown, btnSwap,
            btnSubtitles, btnFavorite, settingsCog, btnAspect,
        ).forEach { b ->
            b.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) bumpControlsHide() }
        }

        // v2.17.0 — TOUCH: tapping the bare player surface toggles
        // the control overlay (phones have no D-pad).  Buttons keep
        // their own click handlers; this only fires for taps that
        // land on the content view itself.
        findViewById<View>(android.R.id.content).setOnClickListener {
            if (playerOverlay.visibility == View.VISIBLE) {
                hideControlsBar()
            } else {
                showControlsBar()
            }
        }
    }

    private fun showControlsBar() {
        // v2.10 — slide in the FULL overlay (NOW/NEXT info panel +
        // the 8-button control row) plus the top-right clock block
        // as one cohesive group.  Driven by D-pad input + by the
        // existing OK / INFO key paths.
        populateOverlay(currentChannel)
        updateFavoriteIcon()
        // v2.11 — safety net: if EPG for this channel still isn't in
        // memory (e.g. fetch raced or failed earlier), retry now so
        // the synopsis fills in a beat after the banner opens.
        currentChannel?.let { ensureEpgFor(it) }
        startClockTicker()
        if (playerOverlay.visibility != View.VISIBLE) {
            playerOverlay.alpha = 0f
            playerOverlay.visibility = View.VISIBLE
            playerOverlay.animate().alpha(1f).setDuration(180L).start()
        }
        if (clockBlock.visibility != View.VISIBLE) {
            clockBlock.alpha = 0f
            clockBlock.visibility = View.VISIBLE
            clockBlock.animate().alpha(1f).setDuration(180L).start()
        }
        controlsBar.alpha = 1f
        controlsBar.visibility = View.VISIBLE
        // Always sync the Play/Pause label to the current state.
        syncPlayPauseGlyph()
        btnPlayPause.requestFocus()
        bumpControlsHide()
    }

    private fun hideControlsBar() {
        controlsHideHandler.removeCallbacksAndMessages(null)
        stopClockTicker()
        // Fade the whole overlay out — info panel + control row +
        // clock block disappear together.
        playerOverlay.animate().alpha(0f).setDuration(180L).withEndAction {
            playerOverlay.visibility = View.GONE
        }.start()
        hideKickoffButton()
        clockBlock.animate().alpha(0f).setDuration(180L).withEndAction {
            clockBlock.visibility = View.GONE
        }.start()
    }

    private fun bumpControlsHide() {
        controlsHideHandler.removeCallbacksAndMessages(null)
        controlsHideHandler.postDelayed({ hideControlsBar() }, 6_000L)
    }

    private fun togglePlayPause() {
        if (backend == PlayerPrefs.Backend.VLC) {
            val vlc = vlcController ?: return
            if (vlc.isPlaying()) vlc.pause() else vlc.resume()
        } else {
            val p = player ?: return
            p.playWhenReady = !p.playWhenReady
        }
        syncPlayPauseGlyph()
    }

    private fun syncPlayPauseGlyph() {
        val playing = if (backend == PlayerPrefs.Backend.VLC) {
            vlcController?.isPlaying() == true
        } else {
            player?.playWhenReady == true
        }
        // v2.9.9 — Vector icons instead of unicode glyphs (the new
        // modern player control bar uses ImageButtons).
        btnPlayPause.setImageResource(
            if (playing) R.drawable.ic_player_pause else R.drawable.ic_player_play,
        )
        // v2.10 — keep the caption under the play button in sync.
        if (::btnPlayPauseLabel.isInitialized) {
            btnPlayPauseLabel.text = if (playing) "PAUSE" else "PLAY"
        }
    }

    /* ─────────────────── v2.10 control actions ─────────────────── */

    /** CH UP / CH DOWN — step through the queue EpgActivity gave us
     *  (which is normally the user's currently-viewed category in
     *  LCN order).  Wraps at both ends. */
    private fun channelStep(forward: Boolean) {
        val target = if (forward) PlaybackQueue.next() else PlaybackQueue.prev()
        if (target != null) tuneTo(target)
    }

    /** SWAP BACK — strict two-channel toggle.  Flips back to
     *  [previousChannelId] (the channel we were on immediately
     *  before the current tune).  `tuneTo` then overwrites the
     *  memory with what we just left, so a second press ping-pongs
     *  us straight back — regardless of any CH± zapping in between. */
    private fun swapToPreviousChannel() {
        // v2.16.9 — Read the previous channel from the process-
        // scoped PreviousChannelMemory (survives Activity restart).
        val prevId = PreviousChannelMemory.previousChannelId() ?: return
        val list = PlaybackQueue.channels
        val target = list.firstOrNull { it.id == prevId }
            ?: BundleHolder.current?.channels?.firstOrNull { it.id == prevId }
            ?: return
        // Re-seat the queue if the target lives in a different
        // category, so subsequent CH±/D-pad navigation feels right.
        if (list.none { it.id == target.id }) {
            val bundle = BundleHolder.current?.let { tv.onnowtv.livetv.data.ParentalLock.visible(this@PlayerActivity, it) }
            val siblings = bundle?.channels
                ?.filter { it.categoryId == target.categoryId && it.categoryId != null }
                ?.ifEmpty { bundle.channels } ?: listOf(target)
            PlaybackQueue.setQueue(siblings, target.id)
        } else {
            PlaybackQueue.setQueue(list, target.id)
        }
        tuneTo(target)
    }

    /** FAVORITE — toggle the current channel's favourite status and
     *  refresh the heart icon.  EpgActivity's Favourites virtual
     *  category re-reads [FavouritesStore] on its next render so the
     *  change shows up there automatically. */
    private fun toggleFavorite() {
        val id = currentChannel?.id ?: return
        tv.onnowtv.livetv.data.FavouritesStore.toggle(this, id)
        updateFavoriteIcon()
    }

    private fun updateFavoriteIcon() {
        if (!::btnFavorite.isInitialized) return
        val id = currentChannel?.id
        val isFav = id != null &&
            tv.onnowtv.livetv.data.FavouritesStore.load(this).contains(id)
        btnFavorite.setImageResource(
            if (isFav) R.drawable.ic_player_favorite_active else R.drawable.ic_player_favorite,
        )
        btnFavorite.alpha = if (isFav) 1f else 0.85f
    }

    /* ─────────────────── v2.10 overlay rendering ─────────────────── */

    /** v2.11 — Paint the reference-design banner from the current
     *  channel + EPG data:
     *  [LCN badge] [logo] [title / channel • times / synopsis]
     *  [UP NEXT card] then [elapsed][progress][duration]. */
    private fun populateOverlay(ch: Channel?) {
        if (ch == null) return
        if (::infoLcnView.isInitialized) {
            infoLcnView.text = ch.lcn ?: "•"
        }
        if (::infoLogoView.isInitialized) {
            if (!ch.logoUrl.isNullOrBlank()) {
                infoLogoView.load(ch.logoUrl) { crossfade(true); crossfade(160) }
            } else {
                infoLogoView.setImageDrawable(null)
            }
        }
        val (now, next) = currentProgramme(ch)
        if (::infoProgrammeView.isInitialized) {
            val nowTitle = now?.title?.takeIf { it.isNotBlank() }
            infoProgrammeView.text = nowTitle ?: ch.name
        }
        // Meta line: "Channel Name  •  8:00 PM – 10:00 PM"
        if (::infoChannelName.isInitialized) {
            infoChannelName.text = ch.name
        }
        if (::infoTimeRange.isInitialized) {
            infoTimeRange.text = if (now != null) {
                "  •  ${timeRangeFmt.format(Date(now.startMs))} – ${timeRangeFmt.format(Date(now.stopMs))}"
            } else ""
            infoTimeRange.visibility = if (now != null) View.VISIBLE else View.GONE
        }
        if (::infoDescriptionView.isInitialized) {
            val desc = now?.description?.takeIf { it.isNotBlank() }.orEmpty()
            infoDescriptionView.text = desc
            infoDescriptionView.visibility = if (desc.isBlank()) View.GONE else View.VISIBLE
        }
        // Progress bar + elapsed/duration captions
        if (catchUp) { updateCatchUpProgress() } else if (::infoProgressView.isInitialized) {
            val pct = if (now != null) progressPct(now) else 0f
            infoProgressView.progress = (pct * infoProgressView.max).toInt()
        }
        if (::infoElapsed.isInitialized && !catchUp) {
            infoElapsed.text = if (now != null) {
                fmtSpan((System.currentTimeMillis() - now.startMs).coerceAtLeast(0L))
            } else ""
        }
        if (::infoDuration.isInitialized && !catchUp) {
            infoDuration.text = if (now != null) fmtSpan(now.stopMs - now.startMs) else ""
        }
        // UP NEXT card
        if (::infoNextTitle.isInitialized) {
            infoNextTitle.text = next?.title?.takeIf { it.isNotBlank() } ?: "—"
        }
        if (::infoNextDescription.isInitialized) {
            val nextDesc = next?.description?.takeIf { it.isNotBlank() }.orEmpty()
            infoNextDescription.text = nextDesc
            infoNextDescription.visibility = if (nextDesc.isBlank()) View.GONE else View.VISIBLE
        }
        if (::infoNextTime.isInitialized) {
            infoNextTime.text = next?.let { timeRangeFmt.format(Date(it.startMs)) } ?: ""
        }
        if (::infoNextThumb.isInitialized) {
            paintUpNextThumb(ch, next)
        }
    }

    /** In-memory TMDB backdrop cache for the UP NEXT thumbnail —
     *  keyed by lowercased programme title, value = backdrop URL
     *  (or empty string if the lookup returned nothing so we don't
     *  hammer the endpoint on every overlay repaint). */
    private val upNextArtCache = mutableMapOf<String, String>()
    private var upNextArtJob: Job? = null

    /** Populate the small 16:9 UP NEXT thumbnail.  Prefers a TMDB
     *  backdrop for the next programme title (via the existing
     *  `/api/epg/art` endpoint), falls back to the channel logo,
     *  and finally hides the view when neither is available. */
    private fun paintUpNextThumb(ch: Channel, next: Programme?) {
        val loadLogoFallback = {
            val logo = ch.logoUrl
            if (!logo.isNullOrBlank()) {
                infoNextThumb.visibility = View.VISIBLE
                infoNextThumb.load(logo) {
                    crossfade(true)
                    transformations(RoundedCornersTransformation(10f))
                }
            } else {
                infoNextThumb.visibility = View.GONE
            }
        }
        val title = next?.title?.trim().orEmpty()
        if (title.isBlank()) {
            loadLogoFallback()
            return
        }
        val key = title.lowercase(Locale.UK)
        val cached = upNextArtCache[key]
        if (cached != null) {
            if (cached.isNotBlank()) {
                infoNextThumb.visibility = View.VISIBLE
                infoNextThumb.load(cached) {
                    crossfade(true)
                    transformations(RoundedCornersTransformation(10f))
                }
            } else {
                loadLogoFallback()
            }
            return
        }
        // Show the logo optimistically while the network lookup runs.
        loadLogoFallback()
        upNextArtJob?.cancel()
        upNextArtJob = lifecycleScope.launch(Dispatchers.IO) {
            val backdrop = fetchUpNextBackdrop(title)
            upNextArtCache[key] = backdrop
            if (backdrop.isBlank()) return@launch
            withContext(Dispatchers.Main) {
                // Only paint if the next programme is still the one
                // we launched the fetch for — otherwise the overlay
                // has moved on to a different channel/programme.
                val (_, currentNext) = currentChannel?.let { currentProgramme(it) } ?: (null to null)
                if (currentNext?.title?.trim()?.lowercase(Locale.UK) != key) return@withContext
                infoNextThumb.visibility = View.VISIBLE
                infoNextThumb.load(backdrop) {
                    crossfade(true)
                    crossfade(180)
                    transformations(RoundedCornersTransformation(10f))
                }
            }
        }
    }

    /** Blocking TMDB backdrop lookup via the app's own art proxy.
     *  Returns "" on any failure or when the endpoint has no art
     *  for the title.  Must be called off the main thread. */
    private fun fetchUpNextBackdrop(title: String): String {
        return try {
            val url = URL(
                XtreamRepository.BACKEND_BASE.trimEnd('/') +
                    "/api/epg/art?title=" + URLEncoder.encode(title, "UTF-8"),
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
            Log.w("PlayerActivity", "up next art failed: ${t.message}")
            ""
        }
    }

    /** "47:20" / "1:31:05" style span formatting for the progress
     *  captions — m:ss under an hour, h:mm:ss above. */
    private fun fmtSpan(ms: Long): String {
        val totalSec = ms / 1000L
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) {
            String.format(Locale.UK, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.UK, "%d:%02d", m, s)
        }
    }

    private fun progressPct(p: Programme): Float {
        val now = System.currentTimeMillis()
        return when {
            now <= p.startMs -> 0f
            now >= p.stopMs -> 1f
            else -> {
                val span = (p.stopMs - p.startMs).coerceAtLeast(1L)
                ((now - p.startMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            }
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            val nowDate = Date()
            if (::clockTime.isInitialized) clockTime.text = clockHourFmt.format(nowDate)
            if (::clockAmPm.isInitialized) clockAmPm.text = clockAmPmFmt.format(nowDate).uppercase(Locale.UK)
            if (::clockDate.isInitialized) clockDate.text = clockDateFmt.format(nowDate)
            clockHandler.postDelayed(this, 15_000L)
        }
    }

    private fun startClockTicker() {
        clockHandler.removeCallbacks(clockTick)
        clockHandler.post(clockTick)
        if (catchUp) { seekHandler.removeCallbacks(seekTick); seekHandler.post(seekTick) }
    }

    private fun stopClockTicker() {
        clockHandler.removeCallbacks(clockTick)
        seekHandler.removeCallbacks(seekTick)
    }

    /** Catch-up: the timeline is a focusable scrubber — it lights up and grows when
     *  highlighted, LEFT/RIGHT skip back/forward (hold to go faster). */
    private fun setUpCatchUpScrubber() {
        val bar = infoProgressView
        bar.isFocusable = true
        bar.isFocusableInTouchMode = false
        bar.setBackgroundResource(R.drawable.scrubber_focus_bg)
        bar.layoutParams = bar.layoutParams.apply { height = (18 * resources.displayMetrics.density).toInt() }
        bar.setPadding(0, (7 * resources.displayMetrics.density).toInt(), 0, (7 * resources.displayMetrics.density).toInt())
        // Moving across the bar does nothing: press OK on it to start skipping, OK again (or move away) to stop.
        var armed = false
        fun hint(t: String) { status.text = t; hideHandler.removeCallbacksAndMessages(null); hideHandler.postDelayed({ status.text = "" }, 2_600L) }
        fun show(v: View, has: Boolean) = v.animate().scaleY(if (armed) 2.6f else if (has) 1.6f else 1f).setDuration(140L).start()
        bar.setOnFocusChangeListener { v, has ->
            if (!has) armed = false
            show(v, has)
            if (has) hint("PRESS OK TO SKIP THROUGH THE RECORDING")
        }
        bar.setOnKeyListener { v, keyCode, e ->
            val ok = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (ok) {
                if (e.action == KeyEvent.ACTION_UP) { armed = !armed; show(v, true); hint(if (armed) "◀  ▶  SKIP  ·  HOLD TO GO FASTER  ·  OK WHEN DONE" else "PRESS OK TO SKIP THROUGH THE RECORDING") }
                bumpControlsHide(); return@setOnKeyListener true
            }
            if (!armed || (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT)) return@setOnKeyListener false
            if (e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener true
            val held = e.repeatCount
            val step = when { held > 12 -> 300_000L; held > 4 -> 60_000L; else -> 30_000L }
            seekRecording(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -step else step)
            bumpControlsHide()
            true
        }
    }

    private fun seekRelative(deltaMs: Long) {
        if (catchUp) { seekRecording(deltaMs); return }
        if (backend == PlayerPrefs.Backend.VLC) {
            // Live MPEG-TS — no timeshift buffer on the VLC path.
            status.text = if (deltaMs > 0) "Live · cannot fast-forward" else "Live · cannot rewind"
            hideHandler.removeCallbacksAndMessages(null)
            hideHandler.postDelayed({ status.text = "" }, 1_400L)
            return
        }
        val p = player ?: return
        val pos = p.currentPosition
        val dur = p.duration
        val target = (pos + deltaMs).coerceAtLeast(0L)
        if (dur > 0 && dur != androidx.media3.common.C.TIME_UNSET) {
            p.seekTo(target.coerceAtMost(dur))
        } else {
            // Live stream — ExoPlayer treats seekTo() as a buffer
            // jump when the source supports it.  Otherwise no-op +
            // status hint so the user isn't confused by silence.
            status.text = if (deltaMs > 0) "Live · cannot fast-forward" else "Live · cannot rewind"
            hideHandler.removeCallbacksAndMessages(null)
            hideHandler.postDelayed({ status.text = "" }, 1_400L)
        }
    }

    // Recordings are skipped by asking the service for the recording from the new time, so a skip can never fall back to the start.
    private class Shift(val prefix: String, val startMs: Long, val totalMs: Long, val tail: String)
    private val shiftFmt get() = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    private val shift: Shift? by lazy {
        val m = Regex("^(.*/timeshift/[^/]+/[^/]+/)(\\d+)/(\\d{4}-\\d{2}-\\d{2}:\\d{2}-\\d{2})/(.+)$").find(intent.getStringExtra(EXTRA_URL).orEmpty()) ?: return@lazy null
        val start = runCatching { shiftFmt.parse(m.groupValues[3])?.time }.getOrNull() ?: return@lazy null
        Shift(m.groupValues[1], start, m.groupValues[2].toLong() * 60_000L, m.groupValues[4])
    }
    private var shiftBaseMs = 0L
    private var shiftPending = -1L
    private var shiftLastPos = 0L
    /** Address of the same recording starting at [posMs]; also what a reconnect uses, so a retry never restarts the programme. */
    private fun shiftUrlAt(posMs: Long): String {
        val s = shift!!
        val base = (posMs.coerceIn(0L, (s.totalMs - 60_000L).coerceAtLeast(0L))) / 60_000L * 60_000L
        val mins = ((s.totalMs - base + 59_999L) / 60_000L).coerceAtLeast(1)
        shiftBaseMs = base; shiftLastPos = base
        return s.prefix + mins + "/" + shiftFmt.format(java.util.Date(s.startMs + base)) + "/" + s.tail
    }
    /** Every few seconds: remember the place for reconnects and for "continue where you left off". */
    private val shiftSave = object : Runnable {
        override fun run() {
            if (shift != null && shiftPending < 0) {
                val pos = recordingPosition().first
                if (pos > shiftBaseMs) shiftLastPos = pos
                tv.onnowtv.livetv.data.ReplayResume.save(this@PlayerActivity, intent, shiftLastPos)
            }
            seekHandler.postDelayed(this, 5_000L)
        }
    }
    private fun addBigSkipButtons() {
        val row = btnPlayPause.parent as? android.widget.LinearLayout ?: return
        val d = resources.displayMetrics.density
        fun make(label: String, tagName: String, delta: Long) = TextView(this).apply {
            text = label; tag = tagName
            textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = android.view.Gravity.CENTER; setTextColor(android.graphics.Color.WHITE)
            fun bg(f: Boolean) = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 26 * d; setColor(android.graphics.Color.parseColor(if (f) "#FFFFFF" else "#33FFFFFF")); setStroke((1.5f * d).toInt(), android.graphics.Color.parseColor(if (f) "#FFFFFF" else "#55FFFFFF")) }
            background = bg(false); isFocusable = true; isClickable = true
            setOnFocusChangeListener { v, has -> v.background = bg(has); (v as TextView).setTextColor(if (has) android.graphics.Color.parseColor("#0A1220") else android.graphics.Color.WHITE); if (has) bumpControlsHide() }
            setOnClickListener { seekRecording(delta); bumpControlsHide() }
            layoutParams = android.widget.LinearLayout.LayoutParams((84 * d).toInt(), (52 * d).toInt()).apply { marginEnd = (14 * d).toInt() }
        }
        val at = row.indexOfChild(btnPlayPause)
        row.addView(make("−10 MIN", "player-skip-back-10", -600_000L), at)
        row.addView(make("+10 MIN", "player-skip-forward-10", 600_000L), at + 2)
    }

    private val shiftLoad = Runnable {
        val s = shift ?: return@Runnable
        val target = shiftPending.takeIf { it >= 0 } ?: return@Runnable
        val url = shiftUrlAt(target); shiftPending = -1L
        if (backend == PlayerPrefs.Backend.VLC) { bufferLoader.visibility = View.VISIBLE; vlcController?.tune(url) }
        else player?.let { p -> p.setMediaItem(MediaItem.fromUri(url)); p.playWhenReady = true; p.prepare() }
        syncPlayPauseGlyph()
    }

    // ── Jump to kick-off ──
    private var kickoffButton: TextView? = null
    private var kickoffUsed = false
    private val kickoffOffset by lazy { intent.getLongExtra(EXTRA_KICKOFF_OFFSET_MS, -1L) }
    private val kickoffHide = Runnable { if (playerOverlay.visibility != View.VISIBLE) hideKickoffButton() }
    private fun kickoffAvailable() = !kickoffUsed && shift != null && kickoffOffset > 0 && recordingPosition().first < kickoffOffset - 60_000L

    /** Wording for the start of the action, by sport. */
    private val kickoffLabel by lazy {
        val t = intent.getStringExtra(EXTRA_TITLE).orEmpty(); val sub = intent.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        when (tv.onnowtv.livetv.data.LiveSportsClassifier.programmeBucket(t) ?: tv.onnowtv.livetv.data.LiveSportsClassifier.programmeBucket(sub)) {
            "soccer", "nfl", "afl", "rugby", "nrl" -> "SKIP TO KICK-OFF"
            "nba" -> "SKIP TO TIP-OFF"
            "nhl" -> "SKIP TO PUCK DROP"
            "mlb" -> "SKIP TO FIRST PITCH"
            "cricket" -> "SKIP TO FIRST BALL"
            "f1", "motorsport", "cycling" -> "SKIP TO RACE START"
            "tennis" -> "SKIP TO START OF MATCH"
            "mma", "wwe" -> "SKIP TO THE FIGHT"
            else -> "SKIP TO START"
        }
    }

    private fun setUpKickoffButton(root: android.widget.FrameLayout) {
        if (catchUp) {
            // Recordings have no "previous channel": that slot becomes the skip-to-start button when the start time is known.
            val group = btnSwap as? android.view.ViewGroup
            if (shift != null && kickoffOffset > 0 && group != null) {
                (0 until group.childCount).map { group.getChildAt(it) }.forEach { c -> if (c is TextView) c.text = "⏭  $kickoffLabel" else c.visibility = View.GONE }
                btnSwap.tag = "player-skip-to-start"; btnSwap.visibility = View.VISIBLE
            } else btnSwap.visibility = View.GONE
        }
        if (!catchUp || shift == null || kickoffOffset <= 0) return
        val d = resources.displayMetrics.density
        fun bg(focused: Boolean) = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 26 * d
            setColor(if (focused) android.graphics.Color.WHITE else android.graphics.Color.parseColor("#E6101826"))
            setStroke((2 * d).toInt(), android.graphics.Color.parseColor(if (focused) "#FFFFFF" else "#5DC8FF"))
        }
        val b = TextView(this).apply {
            text = "⏭   $kickoffLabel"
            tag = "player-jump-to-kickoff"
            textSize = 15f; typeface = android.graphics.Typeface.DEFAULT_BOLD; letterSpacing = .06f
            setTextColor(android.graphics.Color.WHITE)
            setPadding((22 * d).toInt(), (13 * d).toInt(), (24 * d).toInt(), (13 * d).toInt())
            background = bg(false)
            isFocusable = true; isClickable = true; visibility = View.GONE
            setOnFocusChangeListener { v, has ->
                v.background = bg(has); (v as TextView).setTextColor(if (has) android.graphics.Color.parseColor("#0A1220") else android.graphics.Color.WHITE)
                v.animate().scaleX(if (has) 1.06f else 1f).scaleY(if (has) 1.06f else 1f).setDuration(120L).start()
            }
            setOnClickListener { jumpToKickoff() }
        }
        root.addView(b, android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.TOP or android.view.Gravity.START).apply { topMargin = (40 * d).toInt(); leftMargin = (48 * d).toInt() })
        kickoffButton = b
        // Offered for the first 20 seconds, already selected so one press of OK jumps.
        seekHandler.postDelayed({ showKickoffButton(focus = true); seekHandler.postDelayed(kickoffHide, 20_000L) }, 2_500L)
    }

    private fun showKickoffButton(focus: Boolean) {
        val b = kickoffButton ?: return
        if (!kickoffAvailable()) { hideKickoffButton(); return }
        if (b.visibility != View.VISIBLE) { b.alpha = 0f; b.visibility = View.VISIBLE; b.bringToFront(); b.animate().alpha(1f).setDuration(180L).start() }
        if (focus) b.requestFocus()
    }

    private fun hideKickoffButton() {
        val b = kickoffButton ?: return
        if (b.visibility != View.VISIBLE) return
        val had = b.hasFocus()
        b.visibility = View.GONE
        if (had && playerOverlay.visibility == View.VISIBLE) btnPlayPause.requestFocus()
    }

    private fun jumpToKickoff() {
        if (shift == null) return
        kickoffUsed = true
        seekHandler.removeCallbacks(kickoffHide); hideKickoffButton()
        // Land a minute before the start so nothing is missed.
        shiftPending = (kickoffOffset - 60_000L).coerceAtLeast(0L)
        seekHandler.removeCallbacks(shiftLoad); shiftLoad.run()
        status.text = "⏭  " + kickoffLabel.removePrefix("SKIP TO ")
        hideHandler.removeCallbacksAndMessages(null)
        hideHandler.postDelayed({ status.text = "" }, 1_800L)
        updateCatchUpProgress()
    }

    private fun recordingPosition(): Pair<Long, Long> {
        val raw = if (backend == PlayerPrefs.Backend.VLC) (vlcController?.positionMs() ?: -1L) to (vlcController?.lengthMs() ?: -1L)
            else (player?.currentPosition ?: -1L) to (player?.duration?.takeIf { it != androidx.media3.common.C.TIME_UNSET } ?: -1L)
        val s = shift ?: return raw
        if (shiftPending >= 0) return shiftPending to s.totalMs
        return (shiftBaseMs + raw.first.coerceAtLeast(0L)) to s.totalMs
    }

    private fun seekRecording(deltaMs: Long) {
        val (pos, dur) = recordingPosition()
        if (pos < 0) return
        val target = (pos + deltaMs).coerceAtLeast(0L).let { if (dur > 0) it.coerceAtMost(dur - 2_000L) else it }
        if (shift != null) { shiftPending = target.coerceAtMost((dur - 60_000L).coerceAtLeast(0L)); seekHandler.removeCallbacks(shiftLoad); seekHandler.postDelayed(shiftLoad, 700L) }
        else if (backend == PlayerPrefs.Backend.VLC) vlcController?.seekTo(target) else player?.seekTo(target)
        val sign = if (deltaMs >= 0) "⏩  +" else "⏪  −"
        status.text = "$sign${fmtSpan(kotlin.math.abs(deltaMs))}   ${fmtSpan(target)}${if (dur > 0) " / " + fmtSpan(dur) else ""}"
        hideHandler.removeCallbacksAndMessages(null)
        hideHandler.postDelayed({ status.text = "" }, 1_600L)
        if (playerOverlay.visibility != View.VISIBLE) showControlsBar() else bumpControlsHide()
        updateCatchUpProgress(target)
    }

    /** For recordings the bar shows position in the file, not the live programme clock. */
    private fun updateCatchUpProgress(override: Long? = null) {
        if (!catchUp || !::infoProgressView.isInitialized) return
        val (pos0, dur) = recordingPosition()
        val pos = override ?: pos0
        if (pos < 0 || dur <= 0) return
        infoProgressView.progress = ((pos.toFloat() / dur) * infoProgressView.max).toInt().coerceIn(0, infoProgressView.max)
        if (::infoElapsed.isInitialized) infoElapsed.text = fmtSpan(pos)
        if (::infoDuration.isInitialized) infoDuration.text = fmtSpan(dur)
    }

    private fun toggleSubtitles() {
        subtitlesEnabled = !subtitlesEnabled
        if (backend == PlayerPrefs.Backend.VLC) {
            val ok = vlcController?.setSubtitlesEnabled(subtitlesEnabled) == true
            if (subtitlesEnabled && !ok) {
                subtitlesEnabled = false
                status.text = "No subtitles on this channel"
                hideHandler.removeCallbacksAndMessages(null)
                hideHandler.postDelayed({ status.text = "" }, 1_400L)
                return
            }
        } else {
            val p = player ?: return
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled)
                .setPreferredTextLanguage(if (subtitlesEnabled) "en" else null)
                .build()
        }
        btnSubtitles.alpha = if (subtitlesEnabled) 1f else 0.55f
        status.text = if (subtitlesEnabled) "Subtitles ON" else "Subtitles OFF"
        hideHandler.removeCallbacksAndMessages(null)
        hideHandler.postDelayed({ status.text = "" }, 1_400L)
    }

    private var sleepMinutes = 0
    private val sleepHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun setSleepTimer(minutes: Int) {
        sleepMinutes = minutes
        sleepHandler.removeCallbacksAndMessages(null)
        if (minutes > 0) sleepHandler.postDelayed({ Toast.makeText(this, "Sleep timer — goodnight", Toast.LENGTH_SHORT).show(); finish() }, minutes * 60_000L)
    }

    /** Tear down and rebuild the current engine so buffer / decoder changes apply now. */
    private fun rebuildCurrentEngine() {
        val b = backend
        val other = if (b == PlayerPrefs.Backend.VLC) PlayerPrefs.Backend.EXO else PlayerPrefs.Backend.VLC
        switchBackend(other)
        switchBackend(b)
    }

    private fun playerSettingsMenu() = PlayerSettingsMenu(
        activity = this,
        exo = { player },
        vlc = { vlcController },
        backend = { backend },
        aspectLabel = { aspectLabels[aspectModeIndex] },
        onAspect = { i -> aspectModeIndex = i; videoView().resizeMode = aspectModes[i]; status.text = "Aspect · ${aspectLabels[i]}"; hideHandler.postDelayed({ status.text = "" }, 1_400L) },
        onBackend = { nb -> PlayerPrefs.setBackend(this, nb); switchBackend(nb) },
        onRebuild = { rebuildCurrentEngine() },
        onSleep = { m -> setSleepTimer(m) },
        sleepMinutes = { sleepMinutes },
    )

    private fun cycleAspectMode() {
        aspectModeIndex = (aspectModeIndex + 1) % aspectModes.size
        videoView().resizeMode = aspectModes[aspectModeIndex]
        status.text = "Aspect · ${aspectLabels[aspectModeIndex]}"
        hideHandler.removeCallbacksAndMessages(null)
        hideHandler.postDelayed({ status.text = "" }, 1_400L)
    }

    /**
     * Paint the bottom-left info card with the channel logo +
     * current programme title + description.  Auto-fades 5s after
     * each call (see [showPlayerInfoCard]).
     */
    private fun renderPlayerInfoCard(ch: Channel) {
        playerInfoChannel.text = ch.name
        if (!ch.logoUrl.isNullOrBlank()) {
            playerInfoLogo.load(ch.logoUrl) { crossfade(true) }
        } else {
            playerInfoLogo.setImageDrawable(null)
        }
        val sid = ch.epgChannelId
        val bundle = BundleHolder.current
        val now = System.currentTimeMillis()
        val live: Programme? = sid?.let { bundle?.epg?.get(it) }
            ?.firstOrNull { it.isLiveAt(now) }
        playerInfoProgramme.text = live?.title.orEmpty()
        playerInfoDescription.text = live?.description.orEmpty()
        playerInfoProgramme.visibility = if (live?.title.isNullOrBlank()) View.GONE else View.VISIBLE
        playerInfoDescription.visibility = if (live?.description.isNullOrBlank()) View.GONE else View.VISIBLE
    }

    private fun showPlayerInfoCard() {
        playerInfoCard.alpha = 0f
        playerInfoCard.visibility = View.VISIBLE
        playerInfoCard.animate().alpha(1f).setDuration(180L).start()
        playerInfoCard.removeCallbacks(infoCardHide)
        playerInfoCard.postDelayed(infoCardHide, 5_000L)
    }

    private val infoCardHide = Runnable {
        playerInfoCard.animate().alpha(0f).setDuration(220L).withEndAction {
            playerInfoCard.visibility = View.GONE
        }.start()
    }

    /* ─────────────────── Lifecycle ─────────────────── */

    /** Release before exposing the sports page, not after the activity's delayed destruction. */
    private fun stopSportsPlayback() {
        if (!stopOnExit || sportsExitStopped) return
        sportsExitStopped = true
        retryHandler.removeCallbacksAndMessages(null); stallHandler.removeCallbacksAndMessages(null)
        numberHandler.removeCallbacksAndMessages(null); progressHandler.removeCallbacksAndMessages(null)
        hideHandler.removeCallbacksAndMessages(null); controlsHideHandler.removeCallbacksAndMessages(null)
        clockHandler.removeCallbacksAndMessages(null); upNextArtJob?.cancel()
        try { player?.playWhenReady = false; player?.volume = 0f } catch (_: Throwable) {}
        releaseUpstream()
        if (::playerView.isInitialized) playerView.player = null
        if (usingSharedPlayer) LivePreviewSession.release() else try { player?.release() } catch (_: Throwable) {}
        player = null; usingSharedPlayer = false
        try { vlcController?.release() } catch (_: Throwable) {}
        vlcController = null; cachedHttpClient = null
        PlaybackQueue.clear(); currentChannel = null
        tv.onnowtv.livetv.data.PresenceReporter.stop()
    }

    override fun finish() { stopSportsPlayback(); super.finish() }

    override fun onStop() {
        if (catchUp && shift != null) { val pos = recordingPosition().first; if (shiftPending < 0 && pos > shiftBaseMs) shiftLastPos = pos; tv.onnowtv.livetv.data.ReplayResume.save(this, intent, shiftLastPos); seekHandler.removeCallbacks(shiftSave) }
        if (stopOnExit) {
            sportsBackgrounded = true
            retryHandler.removeCallbacksAndMessages(null); stallHandler.removeCallbacksAndMessages(null)
            if (isFinishing) stopSportsPlayback() else releaseUpstream()
        }
        // App moved to background / HOME pressed.  Aggressively kill
        // the upstream socket so the provider's concurrent-stream
        // tracker frees our slot — the user's account allows only
        // ONE stream at a time, so we cannot afford to leak the
        // connection while the app is offscreen.
        //
        // EXCEPTION: when we're using the shared session player we
        // do NOT touch the upstream — the EPG preview behind us is
        // still alive and will keep streaming.  The session owner
        // (EpgActivity sign-out) is responsible for tearing it down.
        if (!usingSharedPlayer) {
            releaseUpstream()
        }
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) PhoneMode.fullScreen(this) }

    override fun onResume() {
        super.onResume()
        PhoneMode.fullScreen(this)
        if (sportsExitStopped) { finish(); return }
        sportsBackgrounded = false
        // v2.18.9 — (re)arm the frozen-frame watchdog every time we
        // come to the foreground.
        startStallWatchdog()
        // v2.9.11 — If the user signed out while this activity was
        // backgrounded, tear it down immediately.  Otherwise the
        // stream keeps playing under the LoginActivity.
        if (!tv.onnowtv.livetv.data.AuthStore.isSignedIn(this)) {
            LivePreviewSession.release()
            finishAffinity()
            return
        }
        if (backend == PlayerPrefs.Backend.VLC) {
            // onStop stopped the VLC stream to free the upstream slot
            // — re-open it now that we're back on screen.
            val ch = currentChannel
            val vlc = vlcController
            if (ch != null && vlc != null && !vlc.isPlaying()) {
                bufferLoader.visibility = View.VISIBLE
                vlc.tune(tv.onnowtv.livetv.data.AuthStore.rewriteStreamUrl(this, ch.streamUrl))
            }
            return
        }
        if (usingSharedPlayer) {
            // Re-bind the surface in case Android paused us.  If the
            // process was backgrounded the session may have been
            // fully released (see LiveTVApp.ProcessLifecycleOwner) —
            // in that case rebuild it now and re-tune to whichever
            // channel this activity was launched for.
            val sessionAlive = LivePreviewSession.isAlive()
            val p = LivePreviewSession.getOrCreate(this)
            val ch = currentChannel
            if (ch != null && (!sessionAlive || (stopOnExit && p.mediaItemCount == 0))) {
                // Session was released — restart this channel from
                // scratch.  Single restart per HOME→re-open cycle.
                LivePreviewSession.setChannel(this, ch)
            }
            val host = videoView()
            if (host !== playerView) { if (host.player !== p) LivePreviewSession.attachTo(host) }
            else if (playerView.player !== p) playerView.player = p
            p.playWhenReady = true
            return
        }
        // Restart playback after returning from background.
        val ch = currentChannel
        val p = player
        if (ch != null && p != null && p.currentMediaItem == null) {
            p.setMediaItem(MediaItem.fromUri(
                tv.onnowtv.livetv.data.AuthStore.rewriteStreamUrl(this, ch.streamUrl)
            ))
            p.playWhenReady = true
            p.prepare()
        } else {
            p?.playWhenReady = true
        }
    }

    /** v2.18.0 — Broadcast the live channel to the launcher's
     *  RemoteControlService so the paired phone Companion app shows a
     *  live now-playing card (channel name + logo, LIVE badge). */
    private fun broadcastNowPlaying(channel: Channel) {
        try {
            sendBroadcast(Intent("tv.onnow.remote.NOW_PLAYING").apply {
                putExtra("title", channel.name)
                putExtra("channel", channel.name)
                putExtra("poster", channel.logoUrl ?: "")
                putExtra("playing", true)
                putExtra("live", true)
                putExtra("source", "livetv")
            })
        } catch (_: Throwable) { /* best-effort */ }
    }

    override fun onDestroy() {
        sharedBufferOwner?.removeListener(sharedBufferListener); sharedBufferOwner = null
        sleepHandler.removeCallbacksAndMessages(null)
        stopSportsPlayback()
        // v2.18.0 — Clear the phone Companion now-playing card.
        try {
            sendBroadcast(Intent("tv.onnow.remote.NOW_PLAYING").apply {
                putExtra("cleared", true)
            })
        } catch (_: Throwable) { /* best-effort */ }
        hideHandler.removeCallbacksAndMessages(null)
        numberHandler.removeCallbacksAndMessages(null)
        progressHandler.removeCallbacksAndMessages(null)
        retryHandler.removeCallbacksAndMessages(null)
        stallHandler.removeCallbacksAndMessages(null)
        controlsHideHandler.removeCallbacksAndMessages(null)
        clockHandler.removeCallbacksAndMessages(null)
        ReminderWatcher.detach(this)
        // v2.16.29 — Drop the row from the launcher-admin Live tab
        // the moment the user leaves the player.
        tv.onnowtv.livetv.data.PresenceReporter.stop()
        if (usingSharedPlayer) {
            // Detach the surface — DO NOT release the underlying
            // player.  EpgActivity's onResume will re-adopt it.
            playerView.player = null
            player = null
        } else {
            releaseUpstream()
            player?.release()
            player = null
            // Force-evict the OkHttp pool one last time so no socket
            // can outlive the activity.
            try { cachedHttpClient?.connectionPool?.evictAll() } catch (_: Throwable) {}
            cachedHttpClient = null
        }
        // v2.16.38 — free VLC's JNI handles (idempotent).
        vlcController?.release()
        vlcController = null
        super.onDestroy()
    }
}
