package tv.vesper.app

import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v2.7.40 — ExoPlayer + Jetpack Compose overlay.
 *
 * Now the **default** video backend (was LibVLC).  LibVLC stays around
 * as a fallback for titles ExoPlayer can't decode (rare AC3/DTS-HD on
 * the cheapest boxes).
 *
 * What's new in 2.7.40:
 *   • Compose-rendered overlay matching the approved Dune mockup
 *     pixel-by-pixel (logo + heading + cyan tagline + chip strip +
 *     synopsis + bottom scrubber + 9-button control dock).
 *   • Cinematic loading screen identical to LibVLC's "ON NOW TV V2
 *     is loading your program" + animated dots.
 *   • Buffer config beefed to "stream-everything-perfectly" tier:
 *       minBufferMs = 30 000  (30 s minimum before playback resumes)
 *       maxBufferMs = 90 000  (90 s ceiling — soaks any CDN blip)
 *       bufferForPlaybackMs = 2500          (start playing fast)
 *       bufferForPlaybackAfterRebufferMs = 5000 (recover gracefully)
 *     Plus 1 MB chunk fetch (was 64 KB), keep-alive HTTP connections,
 *     cross-protocol redirects, English audio/sub preference.
 *
 * Intent contract — same as VlcPlayerActivity so the bridge is one
 * line of code in WebAppInterface.  Reads all the LibVLC EXTRA_* keys.
 */
// Phone-remote bridge broadcast actions (shared with the ON NOW launcher).
private const val REMOTE_NOW_PLAYING_ACTION = "tv.onnow.remote.NOW_PLAYING"
private const val REMOTE_CMD_ACTION = "tv.onnow.remote.CMD"

@UnstableApi
class ExoPlayerActivity : ComponentActivity(),
    VesperVlcEngine.Listener,
    VesperMpvEngine.Listener {

    private lateinit var player: ExoPlayer
    // v2.16.42 — Active playback engine (persisted via [PlayerEngine]).
    //   MPV      → VesperMpvEngine + SurfaceView (default)
    //   VLC      → VesperVlcEngine + VLCVideoLayout
    //   EXO      → ExoPlayer + PlayerView
    //   EXO_FFMPEG → same as EXO but built with NextRenderersFactory
    // Every playback touchpoint routes through pb*() helpers so the
    // Compose overlay never has to know which engine is running.
    private var engine: PlayerEngine = PlayerEngine.DEFAULT
    private val useVlc: Boolean get() = engine == PlayerEngine.VLC
    private val useMpv: Boolean get() = engine == PlayerEngine.MPV
    private val useExo: Boolean get() = engine == PlayerEngine.EXO || engine == PlayerEngine.EXO_FFMPEG
    private var vlcEngine: VesperVlcEngine? = null
    private var mpvEngine: VesperMpvEngine? = null
    // v2.16.48 — Current aspect-ratio token ("fit" | "fill" | "zoom"
    // | "stretch") picked by the top-right cog.  Applied per-engine
    // in onPickAspect(); reset to "fit" every activity launch (not
    // persisted — user request: "Applies to the current stream only").
    private var currentAspectToken: String = "fit"
    private var videoSurfaceRef: android.view.View? = null
    private var streamUrl: String = ""
    private var streamTitle: String = ""
    /** v2.12.1 — YouTube DASH audio-only slave for HD trailers.  See
     *  intent-reading block for details. */
    private var trailerAudioUrl: String = ""
    private var startAtMs: Long = 0L
    private var synopsis: String = ""
    private var year: String = ""
    private var runtime: String = ""
    private var rating: String = ""
    private var backdrop: String = ""
    private var poster: String = ""
    private var addonSource: String = "ON NOW"
    private var qualityLabel: String = "1080p"
    private var sizeGb: Float = 0f
    private var isEnglish: Boolean = true
    private var cwId: String = ""
    // v2.10.24 — Series awareness derived from cwId.  Frontend
    // writes cwIds in TWO formats — keep the parser permissive:
    //   • "tt0903747:s1e5"  (current SeriesEpisodes.jsx format)
    //   • "tt0903747:1:5"   (legacy / future-proof "imdb:season:episode")
    private val seasonEpisodeRegex =
        Regex("^[^:]+:(?:s(\\d+)e(\\d+)|(\\d+):(\\d+))$", RegexOption.IGNORE_CASE)
    private val isSeriesEpisode: Boolean
        get() = seasonEpisodeRegex.matches(cwId)
    private val hasNextEpisodeFlow = MutableStateFlow(false)

    // v2.10.30 — Background-primed "play next episode" support.
    // When the user is ≤60s from credits we fire `kickoffNextEpisodePrime`
    // which asynchronously:
    //   1) calls `${backendBase}/api/streams/series/{nextEpId}` to
    //      resolve playable URLs for the upcoming episode,
    //   2) picks the best candidate (English flag + 1080p preference
    //      + Premiumize-cached priority — same heuristic the React
    //      autoplay pick uses), and
    //   3) appends the candidate to ExoPlayer's media queue via
    //      `addMediaItem(MediaItem.fromUri(...))` so the network /
    //      demuxer / decoder are all warmed up by the time the user
    //      hits the pill.
    // Click of the pill then calls `player.seekToNextMediaItem()`
    // which is effectively instant — no activity teardown, no
    // return-to-episode-picker round trip.
    @Volatile private var nextEpisodePrimedUrl: String? = null
    @Volatile private var nextEpisodePrimedSubUrl: String = ""
    @Volatile private var nextEpisodePrimedTitle: String = ""
    @Volatile private var nextEpisodePrimedCwId: String = ""
    private var nextEpisodePrimeStartedFor: String = ""   // cwId we last started priming for
    private var nextEpisodePrimeJob: kotlinx.coroutines.Job? = null

    // v2.10.34 — Next-episode thumbnail URL for the pill.  Derived
    // deterministically from the metahub episode-image CDN the rest
    // of the React app already uses; pattern is:
    //   https://episodes.metahub.space/{imdb}/{season}/{episode}/w780.jpg
    // Populated synchronously when `hasNextEpisodeFlow` flips true,
    // so the thumbnail appears at the same instant the pill does
    // (no waiting on the network prime job to fetch a poster).
    private val nextEpThumbnailFlow = MutableStateFlow("")

    // v2.10.35 — TMDB title-logo URL.  Fetched off-thread the moment
    // the activity starts via `${backendBase}/api/tmdb/logo/{type}/{imdb}`
    // and rendered above the show / movie title in the bottom dock
    // so the user can see exactly what's playing at a glance.  Empty
    // string when no logo is available — `PlayerOverlay` falls back
    // to the plain title text in that case.
    private val logoUrlFlow = MutableStateFlow("")
    private var logoFetchJob: kotlinx.coroutines.Job? = null

    // v2.10.37 — Timestamp of the most recent in-activity next-episode
    // swap.  Used by `onPlayerError` to detect "this fatal error
    // happened DURING a swap" and route to an ExoPlayer-only restart
    // instead of falling back to LibVLC (user explicitly demanded
    // the player always stay in ExoPlayer).
    @Volatile private var lastInActivitySwapAt: Long = 0L

    // v2.7.74 — Live TV awareness.  Driven by EXTRA_TYPE = "live".
    private var isLive: Boolean = false
    private var liveStreamId: String = ""
    private var liveGuide: LiveGuideManager? = null

    // v2.7.54 — Bumped from outside via Activity.dispatchKeyEvent on
    // EVERY remote key press, including arrows.  This is more
    // reliable than waiting for Compose's focused child to catch
    // onKeyEvent — once the dock auto-hides, there's no focused
    // child to catch anything.
    private val userActivityFlow = MutableStateFlow(System.currentTimeMillis())

    // v1.1.0 — BACK dismisses the on-screen controls instantly (no
    // 5 s wait).  `controlsVisibleFlow` mirrors the overlay dock
    // visibility; bumping `hideControlsFlow` asks the overlay to hide
    // the dock right now.  BACK only exits the player once the dock
    // is already hidden.
    private val controlsVisibleFlow = MutableStateFlow(true)
    private val hideControlsFlow = MutableStateFlow(0L)

    // ── Phone-remote bridge ──────────────────────────────────────
    // The launcher's RemoteControlService listens for NOW_PLAYING
    // broadcasts (poster/progress for the phone's remote card) and
    // sends CMD broadcasts back (seek from the phone's drag bar).
    private var lastNpBroadcastAt = 0L
    private val remoteCmdReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(ctx: android.content.Context?, intent: Intent?) {
            when (intent?.getStringExtra("cmd")) {
                "seek" -> {
                    val pos = intent.getLongExtra("position_ms", -1L)
                    if (pos < 0L) return
                    runOnUiThread {
                        try {
                            pbSeekTo(pos)
                            lastNpBroadcastAt = 0L
                        } catch (_: Exception) {}
                    }
                }
                "next_episode" -> {
                    runOnUiThread {
                        try { jumpToPrimedNextEpisode() } catch (_: Exception) {}
                    }
                }
                // v2.18.3 — Companion phone: cycle to the next stream
                // source (same list the in-player picker shows).
                "swap_stream" -> {
                    runOnUiThread {
                        try {
                            if (altStreams.size > 1) {
                                val next = (currentStreamIdx + 1 + altStreams.size) % altStreams.size
                                switchStream(next)
                            }
                        } catch (_: Exception) {}
                    }
                }
                // v2.18.3 — Companion phone: turn subtitles off.
                "subtitles_off" -> {
                    runOnUiThread {
                        try { selectTrack(C.TRACK_TYPE_TEXT, "off") } catch (_: Exception) {}
                    }
                }
            }
        }
    }
    private var remoteCmdReceiverRegistered = false

    private fun maybeBroadcastNowPlaying(posMs: Long, durMs: Long) {
        val now = System.currentTimeMillis()
        if (now - lastNpBroadcastAt < 2_000L) return
        lastNpBroadcastAt = now
        try {
            sendBroadcast(Intent(REMOTE_NOW_PLAYING_ACTION).apply {
                putExtra("title", streamTitle)
                putExtra("synopsis", synopsis)
                putExtra("poster", poster)
                putExtra("backdrop", backdrop.ifBlank { poster })
                putExtra("year", year)
                putExtra("runtime", runtime)
                putExtra("rating", rating)
                putExtra("position_ms", posMs)
                putExtra("duration_ms", durMs)
                putExtra("playing", pbIsPlaying())
                putExtra("has_next", hasNextEpisodeFlow.value)
            })
        } catch (_: Exception) {}
    }

    private fun pingUserActivity() {
        userActivityFlow.value = System.currentTimeMillis()
    }

    /* ─── v2.16.40 — engine-agnostic playback helpers ───────────── */
    private fun pbIsPlaying(): Boolean = when (engine) {
        PlayerEngine.MPV -> mpvEngine?.isPlaying() == true
        PlayerEngine.VLC -> vlcEngine?.isPlaying() == true
        else -> ::player.isInitialized && player.isPlaying
    }
    private fun pbPlay() {
        when (engine) {
            PlayerEngine.MPV -> mpvEngine?.play()
            PlayerEngine.VLC -> vlcEngine?.play()
            else -> if (::player.isInitialized) player.play()
        }
    }
    private fun pbPause() {
        when (engine) {
            PlayerEngine.MPV -> mpvEngine?.pause()
            PlayerEngine.VLC -> vlcEngine?.pause()
            else -> if (::player.isInitialized) player.pause()
        }
    }
    private fun pbPositionMs(): Long = when (engine) {
        PlayerEngine.MPV -> mpvEngine?.positionMs() ?: 0L
        PlayerEngine.VLC -> vlcEngine?.positionMs() ?: 0L
        else -> if (::player.isInitialized) player.currentPosition else 0L
    }
    private fun pbDurationMs(): Long = when (engine) {
        PlayerEngine.MPV -> mpvEngine?.durationMs() ?: 0L
        PlayerEngine.VLC -> vlcEngine?.durationMs() ?: 0L
        else -> if (::player.isInitialized) player.duration else 0L
    }
    private fun pbSeekTo(ms: Long) {
        val target = ms.coerceAtLeast(0L)
        when (engine) {
            PlayerEngine.MPV -> mpvEngine?.seekTo(target)
            PlayerEngine.VLC -> vlcEngine?.seekTo(target)
            else -> if (::player.isInitialized) player.seekTo(target)
        }
    }
    private fun pbSetMedia(url: String, startAtMs: Long = 0L, live: Boolean = false) {
        when (engine) {
            PlayerEngine.MPV -> mpvEngine?.setMedia(url, startAtMs, live = live)
            PlayerEngine.VLC -> vlcEngine?.setMedia(url, startAtMs, live = live)
            else -> {
                if (!::player.isInitialized) return
                val item = MediaItem.Builder().setUri(url).setMediaId(url).build()
                player.setMediaItem(item, startAtMs.coerceAtLeast(0L))
                player.prepare()
                player.playWhenReady = true
            }
        }
    }

    /**
     * Catch EVERY key event before it reaches PlayerView / Compose so
     * we can bump the user-activity timer.  This is what makes the
     * dock re-appear when the user presses any D-pad key after
     * auto-hide.  Returning `false` lets the event continue to its
     * regular destination (Compose buttons / Activity onKeyDown).
     *
     * v2.7.67 also adds D-pad-hold emoji reactions for Watch Together
     * (parity with React's usePartyReactions hook).
     */
    // v2.7.68 — D-pad arrows in party mode = INSTANT emoji reactions
    // (no hold required).  Spatial focus is consumed so the avatar
    // stays focused while you fire.  800 ms cooldown prevents spam.
    private var lastReactionFireAt: Long = 0L

    // Reaction constants are stored as private vals on the instance
    // rather than a companion object — the activity already has one
    // companion for shouldUseExoPlayer() and Kotlin allows only one
    // per class.
    private val dpadEmoji: Map<Int, String> = mapOf(
        KeyEvent.KEYCODE_DPAD_UP    to "\u2764\ufe0f",                       // ❤️
        KeyEvent.KEYCODE_DPAD_DOWN  to String(Character.toChars(0x1F631)),   // 😱
        KeyEvent.KEYCODE_DPAD_LEFT  to String(Character.toChars(0x1F606)),   // 😂
        KeyEvent.KEYCODE_DPAD_RIGHT to String(Character.toChars(0x1F62D)),   // 😭
    )

    // v2.13.20 — Software volume fallback for fixed-volume HDMI
    // boxes (AudioManager.isVolumeFixed == true).  Scales the
    // decoded-PCM output of ExoPlayer itself in 15 steps.
    private var softVolumeStepIdx = 15
    private fun softVolumeStep(raise: Boolean): Int {
        softVolumeStepIdx = (softVolumeStepIdx + if (raise) 1 else -1).coerceIn(0, 15)
        val pct = softVolumeStepIdx * 100 / 15
        try {
            when (engine) {
                PlayerEngine.MPV -> mpvEngine?.setVolume(pct)
                PlayerEngine.VLC -> vlcEngine?.setVolume(pct)
                else -> if (this::player.isInitialized) player.volume = softVolumeStepIdx / 15f
            }
        } catch (_: Throwable) { /* never crash playback */ }
        return pct
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Volume keys FIRST — before party/guide logic can touch them.
        if (handleGlobalVolumeKey(this, event, ::softVolumeStep)) return true
        if (!uiReady) {
            val back = event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE
            if (back && event.action == KeyEvent.ACTION_UP) onBackFromPlayer()
            return true
        }
        val inParty = partyVoice != null
        // v2.7.68 — Party mode key dispatcher rebuilt from scratch.
        //
        // Goals:
        //   • OK on the avatar must NOT pop the player chrome.  In
        //     v2.7.67 the OK keypress still pinged userActivityFlow
        //     via the catch-all `else` branch, which re-showed the
        //     control deck.  Now no D-pad key pings in party mode.
        //   • Pushing RIGHT to send an emoji must NOT move focus
        //     into the ☰ button.  Compose's spatial focus shifts on
        //     any arrow; the only way to stop that is to consume the
        //     event here.  We do that AND immediately fire the
        //     corresponding emoji (tap-to-react, 1 s cooldown).
        //   • The player chrome is now opened by either:
        //       a) KEYCODE_MENU on the remote (dedicated button) or
        //          KEYCODE_INFO (some Android TV remotes use this)
        //       b) Pressing OK on the on-screen ☰ button (which the
        //          PlayerOverlay's onClick handler wires directly to
        //          openChromeFromUi() — see below).
        //
        // Non-party playback keeps the old behaviour: any non-back
        // key pings the activity timer so the dock auto-re-shows.
        if (event.action == KeyEvent.ACTION_DOWN) {
            // v2.7.74 — Live TV Guide key handling.  Must run BEFORE
            // the party logic so a live channel inside a party still
            // gets the channel rail (theoretically possible).
            if (isLive && liveGuide != null) {
                val mgr = liveGuide!!
                val gMode = mgr.mode.value
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (gMode == LiveGuideManager.MODE_CLOSED) {
                            mgr.open()
                            return true
                        }
                        // Otherwise fall through: the focused
                        // ChannelRow's onKeyEvent will catch LEFT
                        // and call mgr.openCategories().
                    }
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_GUIDE,
                    KeyEvent.KEYCODE_TV,
                    KeyEvent.KEYCODE_INFO -> {
                        mgr.toggle()
                        return true
                    }
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE -> {
                        if (gMode != LiveGuideManager.MODE_CLOSED) {
                            mgr.close()
                            return true
                        }
                    }
                }
            }
            if (inParty) {
                val drawerOpen = partyDrawerOpenFlow.value
                // v2.7.73 — BACK closes the drawer (instead of
                // killing the player) when the drawer is up.
                if (drawerOpen &&
                    (event.keyCode == KeyEvent.KEYCODE_BACK ||
                     event.keyCode == KeyEvent.KEYCODE_ESCAPE)) {
                    partyDrawerOpenFlow.value = false
                    return true
                }
                // v2.7.73 — MENU toggles the left-side drawer in
                // party mode (replaces the old "open chrome"
                // behaviour entirely, per user spec — they don't
                // want the bottom Play/Pause control deck during
                // a party at all).
                when (event.keyCode) {
                    KeyEvent.KEYCODE_MENU,
                    KeyEvent.KEYCODE_INFO,
                    KeyEvent.KEYCODE_GUIDE,
                    KeyEvent.KEYCODE_TV,
                    KeyEvent.KEYCODE_SETTINGS,
                    KeyEvent.KEYCODE_BUTTON_MODE -> {
                        partyDrawerOpenFlow.value = !drawerOpen
                        return true
                    }
                }
                // Tap-to-react: instantly fire emoji + consume the
                // event so spatial focus can't move the highlight.
                // SKIPPED while the drawer is open — arrows then
                // navigate the drawer buttons normally.
                val emoji = dpadEmoji[event.keyCode]
                if (emoji != null && !drawerOpen) {
                    if (event.repeatCount == 0) {
                        val now = System.currentTimeMillis()
                        if (now - lastReactionFireAt >= 400L) {
                            lastReactionFireAt = now
                            try { partyVoice?.sendReaction(emoji) } catch (t: Throwable) {
                                Log.w(TAG, "sendReaction failed", t)
                            }
                        }
                    }
                    return true   // CONSUME — never reaches Compose focus
                }
                // OK / ENTER / center on the avatar should ONLY
                // record voice.  We leave the event uncomsumed so
                // the focused avatar still gets it, but we DO NOT
                // ping the activity timer (so the chrome stays
                // hidden).
                // Anything else (volume keys, etc.) falls through.
            } else {
                // Non-party: original behaviour — ping on every
                // non-back key so the auto-hide dock can come back.
                when (event.keyCode) {
                    KeyEvent.KEYCODE_BACK,
                    KeyEvent.KEYCODE_ESCAPE -> { /* don't ping for back */ }
                    else -> pingUserActivity()
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // v2.7.60 — Native Watch Together voice manager.  Null when the
    // intent didn't supply party_code (solo playback).
    private var partyVoice: PartyVoiceManager? = null
    // v2.7.73 — Watch Together left-side drawer (Play/Pause/Catch Up/
    // Subs/Audio).  MENU on the remote toggles open; BACK closes.
    // When open, D-pad arrows navigate the drawer buttons; when
    // closed, D-pad arrows fire emoji reactions.
    private val partyDrawerOpenFlow = MutableStateFlow(false)
    private var partyRole: String = "guest"

    // Reactive player state for the Compose overlay
    private val isPlayingFlow = MutableStateFlow(false)
    private val positionMsFlow = MutableStateFlow(0L)
    private val durationMsFlow = MutableStateFlow(0L)
    private val bufferedPercentFlow = MutableStateFlow(0)
    private val bufferAheadMsFlow = MutableStateFlow(0L)
    private val bitrateKbpsFlow = MutableStateFlow(0L)
    // 2026-10-20 — mid-movie stall pop-up (check connection / swap stream / speed test).
    private val openStreamsFlow = MutableStateFlow(0L)
    // 2026-10-20 — ON NOW TV lines allow ONE connection.  The provider
    // counts a stream as "playing" while its socket is open, and OkHttp
    // kept idle sockets for 5 minutes after exit, so the next movie was
    // refused.  Every exit path now closes the stream immediately.
    private var okClient: okhttp3.OkHttpClient? = null
    /** True when okClient shares VodWarm's connection pool, which must outlive this screen. */
    private var okShared = false
    private var traceId = 0
    // How the session went after it started: stalls, frames the box could not keep up with, and which decoder it used.
    private var sessStalls = 0; private var sessStallMs = 0L; private var sessStallAt = 0L; private var sessDropped = 0; private var sessDecoder = ""; private var sessStarted = 0L; private var sessReady = false
    private var streamClosed = false
    private var launchingHelperApp = false
    private fun closeStreamNow(reason: String) {
        if (streamClosed) return
        streamClosed = true
        Log.i(TAG, "closeStreamNow: $reason")
        try { if (::player.isInitialized) { player.stop(); player.clearMediaItems() } } catch (_: Exception) {}
        try { vlcEngine?.release() } catch (_: Exception) {}
        vlcEngine = null
        try { mpvEngine?.release() } catch (_: Exception) {}
        mpvEngine = null
        try { if (!okShared) okClient?.dispatcher?.cancelAll() } catch (_: Exception) {}
        try { if (!okShared) okClient?.connectionPool?.evictAll() } catch (_: Exception) {}
    }
    private var midStallJob: Job? = null
    private var stallSnoozeUntil = 0L
    private val stallHelp by lazy {
        StallHelpDialog(this, lifecycleScope,
            neededMbps = {
                runCatching {
                    val v = player.videoFormat; val a = player.audioFormat
                    val bits = listOf(v?.bitrate, v?.peakBitrate, a?.bitrate).filterNotNull().filter { it > 0 }
                    val total = (v?.bitrate?.takeIf { it > 0 } ?: v?.peakBitrate?.takeIf { it > 0 } ?: 0) + (a?.bitrate?.takeIf { it > 0 } ?: 0)
                    if (bits.isEmpty() || total <= 0) null else total / 1e6
                }.getOrNull()
            },
            onSwap = { openStreamsFlow.value = System.currentTimeMillis() },
            canSwap = { altStreams.size > 1 },
            onWait = { stallSnoozeUntil = System.currentTimeMillis() + 60_000L },
            beforeExternalApp = { launchingHelperApp = true },
            onTestStart = { pauseForSpeedTest() },
            onClosedAfterTest = { afterSpeedTest() })
    }
    // Paused, and Exo's buffer filling is held (a paused player keeps
    // downloading) so the movie doesn't skew the reading.  The buffer
    // is kept, so pressing Play resumes instantly.
    @Volatile private var holdLoadingForSpeedTest = false
    private fun pauseForSpeedTest() {
        midStallJob?.cancel()
        pbPause()
        isPlayingFlow.value = false
        holdLoadingForSpeedTest = true
    }
    private fun afterSpeedTest() {
        holdLoadingForSpeedTest = false
        if (isFinishing || isDestroyed) return
        stallSnoozeUntil = System.currentTimeMillis() + 30_000L
        if (::player.isInitialized && player.playbackState == Player.STATE_BUFFERING && firstReadyReachedForCurrentStream) { stallBeganAt = 0L; watchStall() }
        pingUserActivity()
    }
    private fun showStallHelp(reason: String) {
        if (System.currentTimeMillis() < stallSnoozeUntil || isFinishing || stallHelp.isShowing) return
        Log.w(TAG, "Mid-playback stall pop-up: $reason")
        stallHelp.show(reason)
    }
    private val isLoadingFlow = MutableStateFlow(true)
    private val errorMessageFlow = MutableStateFlow<String?>(null)
    private val audioTracksFlow = MutableStateFlow<List<TrackOption>>(emptyList())
    private val subtitleTracksFlow = MutableStateFlow<List<TrackOption>>(emptyList())

    /* v2.13.9 — LAZY SUBTITLES.  Launches no longer carry a subtitle
     * URL (the web layer's blocking pre-fetch added 20-30 s before
     * playback).  Instead the subtitle picker offers a "Find
     * subtitles" row; picking it downloads the English sub from the
     * backend and attaches it in-place at the current position. */
    private val LAZY_SUBS_ID = "__find_subs__"
    private var lazySubsFetched = false
    private var lazySubsLoading = false
    private val streamsFlow = MutableStateFlow<List<StreamOption>>(emptyList())

    // v2.10.40 — PlayerInfo is now a reactive StateFlow so updates
    // mid-playback (e.g. when skip-next-episode swaps in the next
    // episode in-place) propagate to the Compose overlay's title,
    // synopsis, poster.  Previously the title was captured at
    // `setContent` time and stayed at S1E5 even after the activity
    // had swapped to S1E6, making the user think the "Skip Next
    // Episode" button had replayed the same episode.
    private val playerInfoFlow = MutableStateFlow(
        PlayerInfo(
            title = "", synopsis = "", year = "", runtime = "", rating = "",
            backdrop = "", addonSource = "", quality = "", isEnglish = false,
            sizeGb = 0f, poster = "",
        )
    )

    // v2.10.40 — Force-shows the full-screen LoadingScreen during a
    // mid-playback episode swap.  Without this the Compose overlay
    // gates the loader on `hasEverPlayed=false`, so a swap that
    // happens AFTER the user has been watching for a few seconds
    // only renders the tiny corner spinner — visually it looks like
    // nothing happened.  Set to true the moment `jumpToPrimedNextEpisode`
    // fires; reset to false in onPlaybackStateChanged when STATE_READY
    // fires for the new episode.
    private val isSwappingEpisodeFlow = MutableStateFlow(false)

    // Parsed list of alternate streams from EXTRA_STREAMS_JSON.  Each
    // entry has at minimum `url` + `label`.
    private data class StreamEntry(
        val url: String,
        val label: String,
        val addonSource: String,
        val quality: String,
        val pmCached: Boolean,
        val isEnglish: Boolean,
        // v2.13.8 — file size ("1.4 GB") + seeder count parsed on the
        // web side; rendered as chips in the in-player picker.
        val sizeChip: String = "",
        val seeds: Int = 0,
    )
    private var altStreams: List<StreamEntry> = emptyList()
    private var currentStreamIdx: Int = -1

    // Trailing `_meta` row of EXTRA_STREAMS_JSON (web host.js): login
    // token + Stremio id so the player can fetch the full list itself.
    private var streamsMetaToken: String = ""
    private var streamsMetaStremioId: String = ""
    private var streamsMetaPending: Boolean = false
    private var altStreamsRefreshJob: Job? = null
    private val UHD_RE = Regex("(^|[^0-9a-z])(2160p|4k|uhd)([^0-9a-z]|$)", RegexOption.IGNORE_CASE)
    private val SIZE_RE = Regex("(\\d+(?:[.,]\\d+)?)\\s*(GB|MB)\\b", RegexOption.IGNORE_CASE)

    private fun parseStreamsMeta(json: String?) {
        if (json.isNullOrBlank()) return
        try {
            val arr = org.json.JSONArray(json)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (!o.optBoolean("_meta", false)) continue
                streamsMetaToken = o.optString("token", "")
                streamsMetaStremioId = o.optString("stremioId", "")
                streamsMetaPending = o.optBoolean("pending", false)
            }
        } catch (_: Exception) {}
    }

    private fun stremioIdFromCwId(): String {
        val imdb = cwId.substringBefore(":")
        if (!imdb.startsWith("tt")) return ""
        val m = seasonEpisodeRegex.matchEntire(cwId) ?: return imdb
        val s = m.groupValues[1].ifBlank { m.groupValues[3] }
        val e = m.groupValues[2].ifBlank { m.groupValues[4] }
        return "$imdb:${s.toIntOrNull() ?: s}:${e.toIntOrNull() ?: e}"
    }

    private fun publishStreams() {
        streamsFlow.value = altStreams.mapIndexed { i, s ->
            StreamOption(
                idx = i, label = s.label, selected = i == currentStreamIdx,
                addonSource = s.addonSource, quality = s.quality, pmCached = s.pmCached,
                isEnglish = s.isEnglish, sizeChip = s.sizeChip, seeds = s.seeds,
            )
        }
    }

    /** Mirrors web streamOrder: ON NOW/GORILLA Direct → Torrentio →
     *  MediaFusion → EasyNews → rest; 1080p, cached, English first. */
    private fun backendStreamScore(s: org.json.JSONObject): Int {
        val addon = s.optString("_addon_id", "").lowercase()
        val hay = "$addon ${s.optString("_addon_name", "")} ${s.optString("_addon_source", "")} ${s.optString("name", "")}".lowercase()
        val src = when {
            s.optBoolean("_onnow_direct", false) || addon == "onnowtv-direct" -> 0
            hay.contains("torrentio") -> 1
            hay.contains("mediafusion") || hay.contains("media fusion") -> 2
            hay.contains("easynews") || hay.contains("easy news") -> 3
            else -> 4
        }
        val q = s.optString("_quality_label", "").lowercase()
        val ten = if (q.contains("1080") || q == "hd") 0 else 20
        val cached = if (s.optBoolean("_pm_cached", false)) 0 else 4
        val eng = if (s.optBoolean("_is_english", true)) 0 else 1
        val dl = if (s.optBoolean("_pm_uncached", false)) 1000 else 0
        return dl + src * 100 + ten + cached + eng
    }

    private fun backendStreamEntry(s: org.json.JSONObject): StreamEntry? {
        val url = s.optString("url", "").ifBlank { s.optString("externalUrl", "") }.trim()
        if (!url.startsWith("http", ignoreCase = true)) return null
        val title = s.optString("title", "").ifBlank { s.optString("name", "") }
        val desc = s.optString("description", "")
        if (UHD_RE.containsMatchIn("$title ${s.optString("name", "")} $desc ${s.optString("_quality_label", "")}")) return null
        val size = SIZE_RE.find("$title ${s.optString("name", "")} $desc")
            ?.let { "${it.groupValues[1].replace(',', '.')} ${it.groupValues[2].uppercase()}" } ?: ""
        val seeds = s.optInt("_seeders", s.optInt("seeders", 0)).coerceAtLeast(0)
        return StreamEntry(
            url = url,
            label = title.ifBlank { "Stream" }.take(200),
            addonSource = s.optString("_addon_source", ""),
            quality = s.optString("_quality_label", ""),
            pmCached = s.optBoolean("_pm_cached", false),
            isEnglish = s.optBoolean("_is_english", false),
            sizeChip = size,
            seeds = seeds,
        )
    }

    /** Fetch every stream the web app would list (addon aggregate +
     *  ON NOW Direct + test provider) and merge into the picker. */
    private fun refreshAltStreamsFromBackend() {
        if (isLive) return
        val typeSlug = if (intent.getStringExtra(VlcPlayerActivity.EXTRA_TYPE)?.lowercase() == "series" || isSeriesEpisode) "series" else "movie"
        val sid = streamsMetaStremioId.ifBlank { stremioIdFromCwId() }
        if (sid.isBlank()) return
        val base = readBackendBase()
        val token = streamsMetaToken
        val imdb = sid.substringBefore(":")
        altStreamsRefreshJob?.cancel()
        altStreamsRefreshJob = pollScope.launch {
            delay(1_500)
            val ranked = withContext(kotlinx.coroutines.Dispatchers.IO) {
                val fetched: List<org.json.JSONObject?> = kotlinx.coroutines.coroutineScope {
                    val addons = async { httpGetJson("$base/api/streams/$typeSlug/$sid") }
                    val direct = async {
                        if (token.isBlank()) null else if (typeSlug == "movie") httpGetJson("$base/api/vod/match?imdb_id=$imdb", token) else httpGetJson("$base/api/vod/match-episode?id=${android.net.Uri.encode(sid)}", token)
                    }
                    val test = async {
                        null as org.json.JSONObject?
                    }
                    listOf(direct.await(), test.await(), addons.await())
                }
                val rows = mutableListOf<Pair<Int, StreamEntry>>()
                for (json in fetched) {
                    val arr = json?.optJSONArray("streams") ?: continue
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val e = backendStreamEntry(o) ?: continue
                        rows.add(backendStreamScore(o) to e)
                    }
                }
                rows.sortedBy { it.first }.map { it.second }
            }
            if (ranked.isEmpty()) return@launch
            val merged = altStreams.toMutableList()
            for (e in ranked) {
                val at = merged.indexOfFirst { it.url == e.url }
                if (at >= 0) {
                    if (merged[at].addonSource.isBlank() && merged[at].quality.isBlank()) merged[at] = e
                } else merged.add(e)
            }
            if (merged.size == altStreams.size && merged == altStreams) return@launch
            altStreams = merged
            val cur = merged.indexOfFirst { it.url == streamUrl }
            if (cur >= 0) currentStreamIdx = cur
            publishStreams()
            Log.i(TAG, "alt streams refreshed: ${merged.size} (sid=$sid)")
            // Single-link launch whose link is dead or still not
            // showing a frame: walk the fresh list from the same spot.
            if (autoAdvanceLimit == Int.MAX_VALUE && !firstReadyReachedForCurrentStream && merged.size > 1) {
                if (errorBeforeReady) scheduleErrorAdvance()
                else if (bufferStallJob?.isActive != true) armBufferStallWatchdog(timeoutMs = 15_000L)
            }
        }
    }

    // v2.10.80 — Buffer-stall watchdog.  When we call prepare() on a
    // stream URL, arm a 10-second timer.  If STATE_READY never fires
    // within that window, auto-advance to the NEXT entry in
    // `altStreams` (cascade order on the React side =
    // EasyNews++ 1080p → Torrentio 1080p → … → everything else).
    // Cancelled the instant the first STATE_READY fires so that a
    // mid-playback network blip doesn't kick the user to another
    // stream.
    private var bufferStallJob: Job? = null
    private var firstReadyReachedForCurrentStream: Boolean = false
    // USER SPEC — "it's giving up too quickly … wait at least 20-30
    // seconds before playing a different link."  10 s was hopping away
    // from slow-but-working links that a manual pick (25 s window)
    // played fine, which made autoplay look dead while manual clicks
    // worked.  Autoplay now gets a full 30 s to first frame.
    private var vodResolver: VodRelayResolver? = null
    private var sessSeekStalls = 0; private var sessSeekAt = 0L; @Volatile private var sessReopens = 0; private var sessRecoveries = 0
    private var directRecoveries = 0; private var directRecoveryAt = 0L
    // Once the picture has started, a lost connection is never the end of the film: keep going back for it from the same spot.
    @Volatile private var netBytes = 0L
    private var stallBeganAt = 0L; private var stallKicks = 0; private var dropRetries = 0; private var dropRetryJob: Job? = null
    /** Throw the dead connection away and open the file again where the film stopped. */
    private fun reconnect(why: String) {
        if (isFinishing || isDestroyed || streamClosed || !::player.isInitialized) return
        Log.w(TAG, "Reconnecting to the stream at ${player.currentPosition / 1000}s: $why")
        sessRecoveries++
        vodResolver?.invalidate()
        runCatching { if (player.playbackState != Player.STATE_IDLE) player.stop(); player.prepare() }
    }
    /** Runs for as long as the film is stuck: reopens a connection that has gone silent, and only then tells the viewer. */
    private fun watchStall() {
        if (stallBeganAt == 0L) stallBeganAt = android.os.SystemClock.elapsedRealtime()
        if (midStallJob?.isActive == true) return
        midStallJob = lifecycleScope.launch {
            var lastBytes = netBytes; var lastData = android.os.SystemClock.elapsedRealtime(); var lastKick = lastData
            while (isActive && stallBeganAt != 0L) {
                delay(1_000L)
                val now = android.os.SystemClock.elapsedRealtime()
                if (!player.playWhenReady || holdLoadingForSpeedTest) { stallBeganAt = now; lastData = now; lastKick = now; continue }
                if (netBytes != lastBytes) { lastBytes = netBytes; lastData = now }
                // Nothing at all is arriving: the connection is dead but has not said so. Open a new one instead of waiting for it to time out.
                val patience = 12_000L + 6_000L * stallKicks.coerceAtMost(3)
                if (player.playbackState == Player.STATE_BUFFERING && now - maxOf(lastData, lastKick) >= patience) { stallKicks++; lastKick = now; reconnect("no data for ${patience / 1000}s") }
                if ((now - lastData >= 15_000L && now - stallBeganAt >= 20_000L) || now - stallBeganAt >= 45_000L) showStallHelp("Still trying to get the stream back. It will carry on by itself as soon as it answers.")
            }
        }
    }
    /** Times the file link was swapped for a fresh one without the viewer seeing anything. */
    @Volatile private var linkRefreshes = 0
    private val BUFFER_STALL_TIMEOUT_MS = 30_000L
    // v2.13.8 — Explicit user picks get a LONGER stall window: a deep
    // resume-position seek into a fresh HTTP stream (MKV cues at the
    // tail, slow debrid CDNs) can easily take >10 s to first frame.
    private val USER_PICK_STALL_TIMEOUT_MS = 25_000L

    // ─── v2.13.18 — SCOUT + STREAM-PREWARM REMOVED ─────────────────
    // v2.13.15 fired up to 6 extra ranged GETs (2 prewarm + 4 scout)
    // at the stream hosts right as ExoPlayer made its real request.
    // Torrentio rate-limits /resolve per IP (HTTP 429 + a 1-2 minute
    // penalty window), so the burst reliably killed the very stream
    // it was meant to speed up — and every watchdog hop re-tripped
    // the limit (movies: 30-40 s to first frame; episodes: never
    // started).  Stremio sends exactly ONE request per play — now we
    // do too.
    //
    // Dead links are handled by instant error-advance (see
    // onPlayerError) plus the 8 s silent-stall watchdog, with a
    // backoff between hops so a rate-limited host gets air.
    private var errorAdvanceCount = 0
    private var errorAdvanceJob: Job? = null
    private var autoAdvanceMode = true
    // Streams the web handed over at launch are the only auto-advance
    // candidates; links fetched later by refreshAltStreamsFromBackend
    // are picker-only — EXCEPT for a single-link launch (Continue
    // Watching), where hopping beats an infinite loading screen.
    private var autoAdvanceLimit = Int.MAX_VALUE
    private var errorBeforeReady = false

    private fun nextAdvanceIndexAfter(idx: Int): Int? {
        val next = idx + 1
        return if (next in altStreams.indices && next < autoAdvanceLimit) next else null
    }

    /** Dig the real HTTP status out of a PlaybackException cause
     *  chain.  403/404/410 etc. mean the link is genuinely DEAD
     *  (common with expired EasyNews++ / debrid URLs) — worth
     *  skipping fast rather than waiting on the 30 s stall watchdog. */
    private fun httpStatusOf(error: PlaybackException): Int {
        var c: Throwable? = error
        var depth = 0
        while (c != null && depth < 8) {
            if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return c.responseCode
            }
            c = c.cause
            depth += 1
        }
        return 0
    }

    /** Hop to the next stream the moment the current one throws a
     *  player error before its first READY — no 8 s watchdog wait.
     *  First hop is near-instant; later hops back off 2.5 s so a
     *  rate-limited host (Torrentio /resolve 429) isn't hammered. */
    private fun scheduleErrorAdvance() {
        if (!autoAdvanceMode) return
        if (firstReadyReachedForCurrentStream) return
        if (errorAdvanceJob?.isActive == true) return
        val next = nextAdvanceIndexAfter(currentStreamIdx) ?: return
        val delayMs = if (errorAdvanceCount == 0) 250L else 2_500L
        errorAdvanceCount += 1
        errorAdvanceJob = lifecycleScope.launch {
            delay(delayMs)
            if (firstReadyReachedForCurrentStream) return@launch
            Log.w(TAG, "Error-advance: stream $currentStreamIdx errored — advancing to $next")
            switchStream(next, userInitiated = false)
        }
    }

    private fun armBufferStallWatchdog(
        timeoutMs: Long = BUFFER_STALL_TIMEOUT_MS,
        autoAdvance: Boolean = true,
    ) {
        bufferStallJob?.cancel()
        firstReadyReachedForCurrentStream = false
        autoAdvanceMode = autoAdvance
        bufferStallJob = lifecycleScope.launch {
            delay(timeoutMs)
            if (!isActive) return@launch
            if (firstReadyReachedForCurrentStream) return@launch
            // Still not READY — advance, preferring candidates the
            // pre-flight scout hasn't ruled out.
            val nextIdx = nextAdvanceIndexAfter(currentStreamIdx)
            if (autoAdvance && nextIdx != null) {
                Log.w(
                    TAG,
                    "Buffer-stall watchdog: stream $currentStreamIdx never reached READY in ${timeoutMs}ms — auto-advancing to $nextIdx",
                )
                switchStream(nextIdx, userInitiated = false)
            } else {
                Log.w(
                    TAG,
                    "Buffer-stall watchdog: stream $currentStreamIdx stalled (autoAdvance=$autoAdvance).",
                )
                errorMessageFlow.value = if (autoAdvance) {
                    "Stream isn't loading — open the stream picker to try another."
                } else {
                    // v2.13.8 — the user EXPLICITLY picked this stream;
                    // never silently play a different one.  Tell them
                    // and let them re-pick.
                    "That stream is taking too long to start — press OK and pick another."
                }
            }
        }
    }

    private fun cancelBufferStallWatchdog() {
        bufferStallJob?.cancel()
        bufferStallJob = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // v2.10.95 — Route hardware volume keys to STREAM_MUSIC so
        // playback volume steps in 15 increments instead of the 3-7
        // of STREAM_RING.  Critical here because this is the actual
        // media playback activity.
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC

        // v2.7.82 SECURITY — FLAG_SECURE prevents screen recording /
        // mirroring / task-switcher screenshots of paid content.
        // v2.7.89 — Temporarily disabled so the user can capture
        // debug recordings of the player.  Re-enable alongside the
        // MainActivity flag once bugs are fixed.
        val secureFlagEnabled = false
        if (secureFlagEnabled) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
            )
        }

        // v2.7.64 — Mobile-safe boot.  ExoPlayer + Compose can crash
        // on certain older phones (HEVC decoder absent, no OpenGL ES 3
        // for ComposeView, etc.).  We wrap the entire activity init in
        // a try-catch.  If ANY step throws — Compose render, ExoPlayer
        // factory, OkHttp datasource, MediaItem build, anything — we
        // fall back to VlcPlayerActivity with all the same intent
        // extras forwarded.  The user never sees a crash dialog; their
        // movie just plays in LibVLC instead, AND Watch Together still
        // works since VlcPlayerActivity has its own party WS impl.
        try {
            initExoPlayerActivity(savedInstanceState)
        } catch (t: Throwable) {
            relaunchWithFallbackEngine(t)
        }
    }

    private fun relaunchWithFallbackEngine(t: Throwable) {
        run {
            // v2.16.44 — CRITICAL FIX: init failure (usually MPV JNI
            // load / init) MUST NOT fall through to the legacy
            // VlcPlayerActivity — that's the OLD XML overlay we
            // deliberately abandoned.  Instead, retry THIS activity
            // with the engine forced to VLC (proven, safe) so the
            // user still gets the modern Compose overlay.
            Log.e(TAG, "ExoPlayer init failed — relaunching with VLC engine", t)
            exitReason = "start-up error: ${t.javaClass.simpleName}: ${t.message}"
            try {
                val comingFrom = intent.getStringExtra(EXTRA_FORCE_ENGINE)
                val nextEngine = when (comingFrom) {
                    PlayerEngine.MPV.token -> PlayerEngine.VLC.token
                    PlayerEngine.VLC.token -> PlayerEngine.EXO.token
                    else -> PlayerEngine.VLC.token
                }
                val fallback = Intent(intent)
                fallback.setClass(this, ExoPlayerActivity::class.java)
                fallback.putExtra(EXTRA_FORCE_ENGINE, nextEngine)
                fallback.flags = (
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
                            or Intent.FLAG_ACTIVITY_NO_HISTORY
                )
                restartSelf(fallback)
            } catch (_: Throwable) { /* nothing more to try */ }
            finish()
        }
    }

    private fun initExoPlayerActivity(savedInstanceState: Bundle?) {
        // (formerly the body of onCreate)
        try { requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE } catch (t: Throwable) { Log.w(TAG, "requestedOrientation", t) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // hideSystemUi() runs after setContentView() — DecorView must exist first.

        // Phone-remote seek commands (drag on the phone's progress bar).
        try {
            val filter = android.content.IntentFilter(REMOTE_CMD_ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(
                    remoteCmdReceiver, filter, android.content.Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(remoteCmdReceiver, filter)
            }
            remoteCmdReceiverRegistered = true
        } catch (_: Exception) {}

        // ─── Read intent extras (same keys as VlcPlayerActivity) ───
        streamUrl   = intent.getStringExtra(VlcPlayerActivity.EXTRA_URL) ?: ""
        streamTitle = intent.getStringExtra(VlcPlayerActivity.EXTRA_TITLE) ?: ""
        startAtMs   = intent.getLongExtra(VlcPlayerActivity.EXTRA_START_AT_MS, 0L)
        synopsis    = intent.getStringExtra(VlcPlayerActivity.EXTRA_SYNOPSIS) ?: ""
        year        = intent.getStringExtra(VlcPlayerActivity.EXTRA_YEAR) ?: ""
        runtime     = intent.getStringExtra(VlcPlayerActivity.EXTRA_RUNTIME) ?: ""
        rating      = intent.getStringExtra(VlcPlayerActivity.EXTRA_RATING) ?: ""
        backdrop    = intent.getStringExtra(VlcPlayerActivity.EXTRA_BACKDROP) ?: ""
        poster      = intent.getStringExtra(VlcPlayerActivity.EXTRA_POSTER) ?: ""
        cwId        = intent.getStringExtra(VlcPlayerActivity.EXTRA_CW_ID) ?: ""
        // v2.16.31 — Announce this playback to the launcher-admin
        // Live tab.  Native player is the actual viewer on the box,
        // so THIS is the heartbeat that lands in production Mongo
        // (the React `Player.jsx` hook only fires in the browser
        // preview flow — never on a real TV).
        try {
            val kind = intent.getStringExtra(VlcPlayerActivity.EXTRA_TYPE)?.lowercase()
            val presenceKind = when (kind) {
                "series" -> "series"
                "channel" -> "fta_channel"
                else -> "movie"
            }
            tv.vesper.app.data.VesperPresenceReporter.start(
                this, streamTitle.ifBlank { "Watching" }, presenceKind, cwId,
            )
        } catch (_: Throwable) { /* best-effort */ }
        // v2.12.1 — Optional YouTube DASH audio-only slave URL.  Set
        // by `WebAppInterface.playTrailerFullscreen()` for HD YouTube
        // trailers where NewPipeExtractor returned a video-only 1080p+
        // stream (YouTube caps muxed at 720p — often 360p).  When
        // present, we build a MergingMediaSource(video, audio) below
        // so the trailer plays in true HD WITH sound.
        trailerAudioUrl = intent.getStringExtra("trailerAudioUrl") ?: ""

        // v2.10.40 — Seed the reactive PlayerInfo flow with the
        // initial extras so the Compose overlay reads the right
        // title / poster / backdrop on first composition.  Updated
        // in jumpToPrimedNextEpisode() when the next-episode swap
        // happens so the dock title flips immediately to "S1 · E6"
        // instead of staying stuck on "S1 · E5".
        publishPlayerInfo()

        // v2.10.35 (RESTORED) — Kick off the TMDB title-logo fetch as
        // soon as we know the cwId so the logo shows on the LOADING
        // SCREEN, not just after the first frame.  The v2.13.19
        // deferral suspected this GET of starving ExoPlayer's initial
        // buffer, but the real stall culprit was the 10 s autoplay
        // watchdog (now 30 s).  User asked for the logo back once
        // playback was confirmed perfect.  Runs off-thread; non-fatal.
        kickoffLogoFetch()

        // v2.7.74 — Live TV awareness.  When EXTRA_TYPE == "live" we
        // wire a LiveGuideManager so the user can slide in the
        // channel rail with the LEFT key and tune to a different
        // channel without restarting the activity.
        if (intent.getStringExtra(VlcPlayerActivity.EXTRA_TYPE)?.lowercase() == "live") {
            isLive = true
            liveStreamId = extractLiveStreamId(streamUrl)
            try {
                val backendBase = readBackendBase()
                liveGuide = LiveGuideManager(
                    ctx = applicationContext,
                    backendBase = backendBase,
                    initialChannelStreamId = liveStreamId,
                    initialChannelStreamUrl = streamUrl,
                ).also { it.loadFromPreferences() }
            } catch (t: Throwable) {
                Log.w(TAG, "LiveGuideManager init failed", t)
                liveGuide = null
            }
        }

        // v2.7.60 — Native Watch Together voice manager.  When the
        // intent carries a party_code, we connect a WebSocket to the
        // party hub and render the avatar dock + voice bubbles via
        // PlayerOverlay's PartyVoiceLayer composable.
        val partyCode = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_CODE)
            ?.takeIf { it.isNotBlank() }
        if (partyCode != null) {
            partyRole = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_ROLE) ?: "guest"
            // v2.7.64 — Voice manager init wrapped so a mic / WS / SDK
            // failure here can never crash the player.  Playback
            // continues without the voice dock if anything goes wrong.
            try {
                val wsUrl = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_WS_URL).orEmpty()
                val memberId = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_MEMBER_ID)
                    ?: "self-${System.currentTimeMillis()}"
                val displayName = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_DISPLAY_NAME)
                    ?: "You"
                val avatarEmoji = intent.getStringExtra(VlcPlayerActivity.EXTRA_PARTY_AVATAR_EMOJI)
                    ?: "\uD83C\uDFAC"
                // v2.7.62 — Robust ws/wss → http/https conversion.
                val backendBase = wsUrl
                    .substringBefore("/api/")
                    .let { base ->
                        when {
                            base.startsWith("wss://") -> "https://" + base.removePrefix("wss://")
                            base.startsWith("ws://")  -> "http://"  + base.removePrefix("ws://")
                            else                      -> base
                        }
                    }
                partyVoice = PartyVoiceManager(
                    ctx                = applicationContext,
                    partyCode          = partyCode,
                    partyWsUrl         = wsUrl,
                    backendBase        = backendBase,
                    initialMemberId    = memberId,
                    selfDisplayName    = displayName,
                    selfAvatarId       = "a1",
                    selfAvatarEmoji    = avatarEmoji,
                    initialMembersJson = null,
                ).also { it.connect() }
            } catch (t: Throwable) {
                Log.w(TAG, "PartyVoiceManager init failed — voice dock disabled", t)
                partyVoice = null
            }
            // v2.7.66 — request RECORD_AUDIO at runtime.  The manifest
            // declares it, but Android 6+ requires the user to grant it
            // explicitly the first time the app needs the mic.  Without
            // this, MediaRecorder.start() throws an opaque
            // IllegalStateException and the voice pill silently failed.
            try {
                val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    androidx.core.app.ActivityCompat.requestPermissions(
                        this,
                        arrayOf(android.Manifest.permission.RECORD_AUDIO),
                        REQ_RECORD_AUDIO,
                    )
                }
            } catch (t: Throwable) {
                Log.w(TAG, "RECORD_AUDIO permission request failed", t)
            }
        }

        // Parse alternate streams JSON for the in-player stream picker.
        val streamsJson = intent.getStringExtra(VlcPlayerActivity.EXTRA_STREAMS_JSON)
        currentStreamIdx = intent.getIntExtra(VlcPlayerActivity.EXTRA_CURRENT_STREAM_IDX, -1)
        if (!streamsJson.isNullOrBlank()) {
            try {
                val arr = org.json.JSONArray(streamsJson)
                val parsed = mutableListOf<StreamEntry>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url", "")
                    if (url.isBlank()) continue
                    val rawLabel = o.optString("label", "")
                    val label = if (rawLabel.isBlank()) "Stream ${i + 1}" else rawLabel
                    parsed.add(StreamEntry(
                        url        = url,
                        label      = label,
                        addonSource= o.optString("addonSource", ""),
                        quality    = o.optString("quality", ""),
                        pmCached   = o.optBoolean("pmCached", false),
                        isEnglish  = o.optBoolean("isEnglish", false),
                        sizeChip   = o.optString("size", ""),
                        seeds      = o.optInt("seeds", 0),
                    ))
                }
                altStreams = parsed
                streamsFlow.value = parsed.mapIndexed { i, s ->
                    StreamOption(
                        idx         = i,
                        label       = s.label,
                        selected    = i == currentStreamIdx,
                        addonSource = s.addonSource,
                        quality     = s.quality,
                        pmCached    = s.pmCached,
                        isEnglish   = s.isEnglish,
                        sizeChip    = s.sizeChip,
                        seeds       = s.seeds,
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to parse streams JSON", e)
            }
        }

        // v2.16.46 — Continue Watching resumes carry a single stream
        // URL (no EXTRA_STREAMS_JSON), so altStreams stays empty and
        // the Swap Stream chip never renders — operator needs to see
        // it even on CW so they can visit the picker.  Seed a single
        // entry pointing at the current stream URL when the intent
        // carries no alt-streams payload; the chip then always shows.
        if (streamsFlow.value.isEmpty() && streamUrl.isNotBlank()) {
            val singleLabel = "Stream 1"
            altStreams = mutableListOf(
                StreamEntry(
                    url         = streamUrl,
                    label       = singleLabel,
                    addonSource = "",
                    quality     = "",
                    pmCached    = false,
                    isEnglish   = false,
                    sizeChip    = "",
                    seeds       = 0,
                )
            )
            currentStreamIdx = 0
            streamsFlow.value = listOf(
                StreamOption(
                    idx         = 0,
                    label       = singleLabel,
                    selected    = true,
                    addonSource = "",
                    quality     = "",
                    pmCached    = false,
                    isEnglish   = false,
                    sizeChip    = "",
                    seeds       = 0,
                )
            )
        }

        if (streamUrl.isBlank()) { exitReason = "no stream link was received"; finish(); return }

        // Full-list refresh: Continue Watching resumes carry one URL and
        // Detail autoplay can fire while the web list is still partial.
        parseStreamsMeta(streamsJson)
        autoAdvanceLimit = if (altStreams.size <= 1) Int.MAX_VALUE else altStreams.size
        if (altStreams.size <= 1 || streamsMetaPending) refreshAltStreamsFromBackend()

        // ─── v2.16.42 — pick the playback engine ────────────────
        // 4-way selection: MPV (default) / VLC / ExoPlayer /
        // ExoPlayer+FFmpeg (extended audio codec support).  MPV is
        // rendered on a SurfaceView, VLC on a VLCVideoLayout, both
        // Exo variants on the standard Media3 PlayerView.  Overlay
        // is identical on all four.
        val forcedEngine = intent.getStringExtra(EXTRA_FORCE_ENGINE)
        engine = when {
            forcedEngine != null -> PlayerEngine.fromToken(forcedEngine)
            // Trailer path needs Exo's MergingMediaSource (HD-video +
            // separate audio).  MPV/VLC have no direct equivalent.
            trailerAudioUrl.isNotBlank() -> PlayerEngine.EXO
            else -> PlayerEngine.read(this)
        }
        Log.i(TAG, "playback engine: ${engine.label} (forced=$forcedEngine)")
        if (engine == PlayerEngine.EXO || engine == PlayerEngine.EXO_FFMPEG) {
            buildExoEngine()
        }
        buildUiAndStart()
        uiReady = true
    }

    private var exitReason: String? = null
    private var restarting = false
    // singleTop would hand a same-class startActivity to this instance
    // (silently dropped) and the following finish() closed the player.
    // Finishing first makes Android create a fresh instance.
    private fun restartSelf(next: Intent, countHop: Boolean = true) {
        val hops = intent.getIntExtra(EXTRA_RESTART_HOPS, 0)
        if (countHop && hops >= 3) return
        next.putExtra(EXTRA_RESTART_HOPS, if (countHop) hops + 1 else 0)
        restarting = true
        StartTrace.finish("restart → " + next.getStringExtra(EXTRA_FORCE_ENGINE) + ": " + exitReason, traceId)
        finish()
        startActivity(next)
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    private var uiReady = false

    /** v2.16.40 — original ExoPlayer construction block, verbatim
     *  (only extracted so the VLC path can skip it wholesale). */
    private fun buildExoEngine() {
        // ─── Beefed-up ExoPlayer ─────────────────────────────────
        val bandwidth = DefaultBandwidthMeter.Builder(this).setInitialBitrateEstimate(20_000_000L).build()
        // v2.7.52 — Tuning revisit per user feedback.  v2.7.43 set
        // bufferForPlaybackMs=20_000 to "pre-buffer hard", which made
        // autoplay feel slow (10-15 s before the first frame).
        // Compromise: pre-buffer 6 s before the first frame (~3 s
        // wall-clock on a normal connection), but keep the 50 s
        // refill target and 120 s ceiling so mid-playback stays
        // smooth even with CDN dips.
        // v2.10.27 — Faster resume after a seek.  Default
        // `bufferForPlaybackAfterRebufferMs` was 10s — ExoPlayer
        // treats every scrub as a "rebuffer" and waits the full
        // 10 s of buffer before playing again, which is why the
        // user reported seeks "take ages to start playing".  Drop
        // to 3 s so the new position resumes ~3x faster on a
        // healthy CDN.  Initial start drops 6→3s too.
        // v2.13.19 — Reverted v2.13.15's aggressive buffer trim.
        // Dropping bufferForPlaybackMs to 2 s and rebuffer to 3 s
        // caused ExoPlayer to abandon slow-start debrid URLs before
        // they'd served enough bytes to reach STATE_READY — the exact
        // same URLs that Kids (with 6 s / 10 s) plays instantly.
        // Match Kids exactly so a slow CDN handshake / TCP slow-start
        // gets the head-room it needs before we call the stream dead.
        // 2026-10-11 — "ON NOW TV Direct" (Xtream /movie/ VOD) is served
        // by the panel's *remote* proxy at barely above realtime.  With
        // the generic 10 s post-rebuffer wait every seek or dip meant a
        // long spinner.  Those URLs get a deeper forward buffer and a
        // 3-4 s resume; debrid/torrent streams keep the proven profile.
        // 2026-10-19 — Mid-movie buffering on HK1 boxes.  The old profile
        // (50 s minimum, 120 s ceiling, time-over-size, no byte cap) let a
        // remux pile hundreds of MB into the Java heap; the GC thrash and
        // low-memory kills stalled the decoder/network loop every few
        // minutes.  Now the buffer is capped in BYTES from the device's real
        // heap (Stremio-style), playback resumes after a short refill, and a
        // dip never forces a 10 s spinner.
        val directVod = isXtreamVodUrl(streamUrl)
        val heap = Runtime.getRuntime().maxMemory()
        val bufferBytes = (heap / 4).coerceIn(32L shl 20, 100L shl 20).toInt()
        Log.i(TAG, "load control: heap=${heap shr 20}MB bufferCap=${bufferBytes shr 20}MB directVod=$directVod")
        val loadControl = DefaultLoadControl.Builder()
            .setAllocator(androidx.media3.exoplayer.upstream.DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
            .setBufferDurationsMs(
                50_000,                               // minBufferMs — keep refilling toward this
                90_000,                               // maxBufferMs — bounded by bufferBytes below
                if (directVod) 1_000 else 2_500,      // bufferForPlaybackMs — direct VOD starts as soon as a second is in hand
                5_000,                                // bufferForPlaybackAfterRebufferMs (was 10 s)
            )
            .setTargetBufferBytes(bufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()

        // v2.7.43 — OkHttp datasource (HTTP/2, smart pooling, fewer
        // stalls on flaky Wi-Fi).  Same library Stremio uses.
        okShared = directVod
        okClient = (if (directVod) VodWarm.client.newBuilder() else okhttp3.OkHttpClient.Builder())
            // Direct: a connection that hasn't answered in 10 s won't; try again instead of sitting for 20-25 s.
            .connectTimeout(if (directVod) 10 else 20, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(if (directVod) 15 else 25, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            // Healthy pool — 8 concurrent connections / host, idle
            // sockets kept warm for 5 minutes so seeks don't
            // re-handshake.
            .apply { if (!directVod) connectionPool(okhttp3.ConnectionPool(8, 5, java.util.concurrent.TimeUnit.MINUTES)) }
            // ON NOW TV Direct: HTTP/1.1 so closing a stream closes its
            // socket — an idle HTTP/2 connection kept the 1-connection
            // line "busy" after the movie ended.
            .apply { if (directVod) protocols(listOf(okhttp3.Protocol.HTTP_1_1)) }
            .build()
        val httpFactory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(okClient!!)
            .setUserAgent("Vesper-ExoPlayer/2.7.43")
            .setTransferListener(object : androidx.media3.datasource.TransferListener {
                override fun onTransferInitializing(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) = StartTrace.asking()
                override fun onTransferStart(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) { StartTrace.opened(dataSpec.position); if (sessReady) sessReopens++; StartTrace.note("server", "h" + (kotlin.math.abs((dataSpec.uri.host ?: "").hashCode()) % 1000)); if (directVod) VodWarm.spare(dataSpec.uri.toString()) }
                override fun onBytesTransferred(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean, bytesTransferred: Int) { StartTrace.read(bytesTransferred); netBytes += bytesTransferred }
                override fun onTransferEnd(source: androidx.media3.datasource.DataSource, dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {}
            })
            .setDefaultRequestProperties(
                mapOf(
                    "Accept-Language" to "en,en-US;q=0.9",
                    "Connection"      to "keep-alive",
                ),
            )
        // ON NOW TV Direct: skip the London gateway hop on every open/seek (see VodRelayResolver).
        val upstream: androidx.media3.datasource.DataSource.Factory = if (directVod)
            VodRelayResolver(okClient!!, "Vesper-ExoPlayer/2.7.43").also { vodResolver = it }.let { res ->
                FreshLinkDataSource.Factory(androidx.media3.datasource.ResolvingDataSource.Factory(httpFactory, res), res) { linkRefreshes++; Log.w(TAG, "Direct link had expired - carried on with a fresh one") } }
        else httpFactory
        val mediaSourceFactory =
            DefaultMediaSourceFactory(this).setDataSourceFactory(upstream)
        // v2.13.21 — Reverted the v2.13.20 PCM-only audio-sink override.
        // Rationale (per operator, Feb 2026): silent playback on a
        // DTS / TrueHD / Atmos-only movie rip is worse UX than a
        // possibly-loud one.  The operator explicitly demanded the
        // player always stay in ExoPlayer (no libVLC hand-off), so
        // silence is not an option — Media3 was dropping every audio
        // track because DEFAULT_AUDIO_CAPABILITIES (PCM stereo only)
        // reports zero support for DTS/TrueHD and stock Android has
        // no software decoders for those codecs.
        //
        // Using the standard `DefaultRenderersFactory(context)` again
        // lets Media3 read the real HDMI EDID and bitstream every
        // codec the receiver advertises.  The (rare) "volume slider
        // does nothing" side-effect on some HK1 boxes is accepted as
        // a lesser evil — the `softVolumeStep` fallback on VOL keys
        // still lets us attenuate the ExoPlayer PCM path when audio
        // does NOT bitstream, and `setEnableDecoderFallback(true)`
        // still catches genuine decoder init failures via the
        // existing onPlayerError → VLC route.
        // v2.16.42 — When engine == EXO_FFMPEG, use Jellyfin's
        // NextRenderersFactory which adds the FFmpeg audio-decoder
        // extension so ExoPlayer can decode DTS, DTS-HD, TrueHD,
        // EAC3-JOC and Vorbis — codecs Android's stock decoder
        // stack refuses.  Same class name / API as
        // DefaultRenderersFactory; the swap is transparent to
        // everything downstream.
        val renderersFactory: androidx.media3.exoplayer.RenderersFactory =
            if (engine == PlayerEngine.EXO_FFMPEG) {
                VesperExoFfmpegRenderersFactory(this)
            } else {
                androidx.media3.exoplayer.DefaultRenderersFactory(this)
                    .setEnableDecoderFallback(true)
            }
        player = ExoPlayer.Builder(this, renderersFactory)
            .setBandwidthMeter(bandwidth)
            .setLoadControl(SpeedTestGatedLoadControl(loadControl) { holdLoadingForSpeedTest })
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                // 2026-10-11 — Subtitles: FORCED-only by default.  Remux
                // MKVs from the ON NOW TV Direct catalogue carry a
                // DEFAULT-flagged English sub track (PGS or SRT); the old
                // `preferredTextLanguages("eng")` auto-switched it on for
                // every movie.  Now only forced (foreign-dialogue) subs
                // appear; full subs stay one tap away in the CC sheet,
                // which sets an explicit preference/override.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredAudioLanguages("eng", "en", "english")
                    .setPreferredTextLanguages()
                    .setSelectUndeterminedTextLanguage(false)
                    .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subsOffPermanent())
                    .build()
                // v2.10.38 — Tried `setSeekParameters(CLOSEST_SYNC)`
                // as a scrub-speed optimisation but it's annotated
                // separately from the class-level @UnstableApi and
                // caused the GitHub Actions APK build to fail.  The
                // scrub-debounce (PlayerOverlay's `pendingScrubMs`
                // pattern that batches multiple key presses into a
                // single ~500 ms-delayed `onSeekTo` call) already
                // gives 90 %+ of the perceived-speed win, so we drop
                // back to ExoPlayer's default EXACT seek behaviour
                // to unblock the build.
            }

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "ExoPlayer error: ${error.errorCodeName}", error)
                if (error.errorCode in 2000..2999 && firstReadyReachedForCurrentStream && !isLive) {
                    // The film was already playing. It used to give up after three losses and sit there until the viewer left;
                    // now it goes back for the stream at the same spot: at once the first time, then every few seconds.
                    val wait = longArrayOf(0L, 1_000L, 2_000L, 4_000L, 8_000L)[dropRetries.coerceAtMost(4)]
                    dropRetries++
                    lastProgressSaveAt = 0L; maybePersistProgress(player.currentPosition, player.duration.coerceAtLeast(0L))
                    isLoadingFlow.value = true
                    watchStall()
                    dropRetryJob?.cancel()
                    dropRetryJob = lifecycleScope.launch { delay(wait); reconnect("${error.errorCodeName}, try $dropRetries") }
                    return
                }
                // Direct relay link expired / dropped: fetch a fresh one and carry on from the same spot.
                val resolver = vodResolver
                // Three in a row is a dead stream; three spread over a long film is not.
                if (android.os.SystemClock.elapsedRealtime() - directRecoveryAt > 180_000L) directRecoveries = 0
                if (resolver != null && error.errorCode in 2000..2999 && directRecoveries < 3) {
                    directRecoveries++; sessRecoveries++; directRecoveryAt = android.os.SystemClock.elapsedRealtime()
                    Log.w(TAG, "Direct stream dropped (${error.errorCodeName}) — re-resolving relay, attempt $directRecoveries")
                    resolver.invalidate()
                    player.prepare(); player.play()
                    return
                }
                errorMessageFlow.value = error.errorCodeName
                isLoadingFlow.value = false
                // v2.7.64 — On mobile, hardware codec failures
                // (HEVC not supported, source mime/container quirk
                // etc.) surface as PlaybackException.  Fall back to
                // LibVLC so the user can still watch the movie.
                // We only kick the fallback for source/codec errors
                // — not for transient network blips.
                val code = error.errorCode
                val isFatal = (
                    code == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    code == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
                    code == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    code == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    code == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                    code == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                )
                if (isFatal) {
                    // v2.10.37 — Disable VLC fallback for next-episode
                    // swaps.  User explicitly demanded the player
                    // "always stay in ExoPlayer" when clicking PLAY
                    // NEXT EPISODE.  If the swap stream genuinely
                    // fails inside ExoPlayer, we restart THIS
                    // activity (clean ExoPlayer attempt) rather than
                    // silently switching backends to LibVLC.  The
                    // 8-second window after a swap is generous —
                    // ExoPlayer's parse errors fire within the first
                    // 2-3 seconds of media prepare, and after 8 s
                    // we assume the new stream is healthy and any
                    // later error is a transient network problem.
                    val sinceSwap = System.currentTimeMillis() - lastInActivitySwapAt
                    if (lastInActivitySwapAt > 0L && sinceSwap < 8_000L) {
                        Log.w(TAG, "fatal error during next-ep swap; restarting ExoPlayer instead of VLC")
                        try {
                            val restart = Intent(intent)
                            restart.setClass(this@ExoPlayerActivity, ExoPlayerActivity::class.java)
                            // Intent extras were already updated to
                            // the new episode by jumpToPrimedNextEpisode
                            // so this re-launch picks up the right URL.
                            restartSelf(restart)
                        } catch (_: Throwable) { /* */ }
                        finish()
                        return
                    }
                    // v2.16.40 — Fatal Exo codec/container error →
                    // restart THIS activity with the embedded LibVLC
                    // engine forced (same overlay), instead of the
                    // legacy VlcPlayerActivity with its old UI.
                    // v2.16.42 — Prefer MPV first, which has the
                    // widest codec coverage of the three engines.
                    try {
                        val fallback = Intent(intent)
                        fallback.setClass(this@ExoPlayerActivity, ExoPlayerActivity::class.java)
                        fallback.putExtra(EXTRA_FORCE_ENGINE, PlayerEngine.MPV.token)
                        fallback.putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, pbPositionMs())
                        exitReason = "playback error: ${error.errorCodeName}"
                        restartSelf(fallback)
                    } catch (_: Throwable) { /* */ }
                    finish()
                } else if (altStreams.size > 1) {
                    // v2.13.19 — Removed instant error-advance.
                    // v2.13.18's 250 ms hop on the FIRST non-fatal
                    // error caused Vesper to abandon debrid URLs on
                    // a single transient blip (5xx, socket reset,
                    // slow-start) — the exact same URLs Kids (which
                    // has no error-advance) plays without issue.
                    // Let the 10 s buffer-stall watchdog handle it
                    // instead: it only hops if the stream genuinely
                    // never produced a frame in 10 s.
                    //
                    // v1.1.2 — EXCEPTION: a hard HTTP dead-link status
                    // (401/403/404/410/451) is NOT a transient blip —
                    // the URL is gone (expired EasyNews++/debrid link).
                    // These are exactly the "EasyNews++ links that just
                    // don't play anymore" the user reported.  Skip them
                    // fast via scheduleErrorAdvance() (which still
                    // respects user-picked streams + backoff) instead
                    // of stalling 30 s on the watchdog.
                    val http = httpStatusOf(error)
                    val deadLink = http == 401 || http == 403 ||
                        http == 404 || http == 410 || http == 451
                    if (deadLink) {
                        Log.w(TAG, "Dead link (HTTP $http) on stream $currentStreamIdx — fast-advancing")
                        scheduleErrorAdvance()
                    } else {
                        Log.w(TAG, "Non-fatal error: waiting for watchdog (${error.errorCodeName})")
                    }
                } else if (!firstReadyReachedForCurrentStream) {
                    // Single link (Continue Watching): remember so the
                    // refreshed list can hop as soon as it lands.
                    errorBeforeReady = true
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                isLoadingFlow.value = (state == Player.STATE_BUFFERING ||
                                       state == Player.STATE_IDLE)
                if (state == Player.STATE_BUFFERING && firstReadyReachedForCurrentStream) watchStall()
                // Picture is back: stop watching, and take the pop-up away by itself (unless a speed test is on it).
                if (state == Player.STATE_READY) { stallBeganAt = 0L; stallKicks = 0; dropRetries = 0; midStallJob?.cancel(); stallHelp.closeIfRecovered() }
                if (state == Player.STATE_ENDED) { stallBeganAt = 0L; midStallJob?.cancel() }
                if (state == Player.STATE_READY) {
                    durationMsFlow.value = player.duration.coerceAtLeast(0L)
                    // v2.10.80 — First successful READY for this
                    // stream URL.  Cancel the stall watchdog so a
                    // mid-playback network blip doesn't kick the
                    // user to a different stream.
                    firstReadyReachedForCurrentStream = true
                    cancelBufferStallWatchdog()
                    errorAdvanceJob?.cancel()
                    errorAdvanceCount = 0
                    // v2.10.40 — The next episode is buffered and
                    // playing.  Drop the swap-loading overlay so the
                    // user sees the new frame and dock.
                    if (isSwappingEpisodeFlow.value) {
                        isSwappingEpisodeFlow.value = false
                    }
                }
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                isPlayingFlow.value = isPlaying
                // Refresh the phone remote's play/pause icon promptly.
                lastNpBroadcastAt = 0L
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                // Keep subtitles off across episode/stream swaps when
                // the user chose "turn off permanently".
                if (subsOffPermanent()) {
                    try {
                        val p = player.trackSelectionParameters
                        if (!p.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
                            player.trackSelectionParameters = p.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                        }
                    } catch (_: Exception) {}
                }
                refreshTrackLists(tracks)
                preferLightAudio(tracks)
            }
        })

        val item = MediaItem.Builder().setUri(streamUrl).setMediaId(streamUrl).build()
        // v2.7.88 — Use the canonical Media3 setMediaItem(item, startPositionMs)
        // overload so the resume position is applied atomically before
        // prepare().  Previous code called setMediaItem(item) + seekTo()
        // separately in IDLE state, which Media3 could silently drop —
        // causing resume click to start from 0 even when startAtMs was
        // a valid timestamp.  The "> 5_000" threshold preserves the
        // existing UX (skip resume for the first 5 s of a stream).
        val startPos = if (startAtMs > 5_000L) startAtMs else 0L
        traceId = StartTrace.begin(engine.token, startPos, streamUrl); StartTrace.note("hops", intent.getIntExtra(EXTRA_RESTART_HOPS, 0))
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) { sessDropped += droppedFrames }
            override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) { sessDecoder = decoderName; StartTrace.note("decoder", decoderName) }
        })
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (state == Player.STATE_BUFFERING && sessReady && sessStallAt == 0L) sessStallAt = now
                if (state == Player.STATE_READY) { if (sessStallAt != 0L && now - sessStallAt > 700) { if (sessStallAt - sessSeekAt < 1500) sessSeekStalls++ else { sessStalls++; sessStallMs += now - sessStallAt } }; sessStallAt = 0L; sessReady = true }
                StartTrace.mark(if (state == Player.STATE_READY) "ready_ms" else if (state == Player.STATE_BUFFERING) "buffering_ms" else "state$state")
            }
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { StartTrace.mark("tracks_ms") }
            override fun onRenderedFirstFrame() { StartTrace.mark("frame_ms") }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) { sessSeekAt = android.os.SystemClock.elapsedRealtime(); StartTrace.mark("jump${reason}_ms") }
            override fun onPlayerError(error: PlaybackException) { StartTrace.note("error", error.errorCodeName) }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && sessStarted == 0L) sessStarted = android.os.SystemClock.elapsedRealtime()
                if (!isPlaying) return
                player.videoFormat?.let { StartTrace.note("video", "${it.sampleMimeType} ${it.width}x${it.height}") }; player.audioFormat?.let { StartTrace.note("audio", "${it.sampleMimeType}") }
                StartTrace.note("at_s", player.currentPosition / 1000); StartTrace.finish("playing")
            }
        })
        // v2.12.1 — YouTube HD trailer path: NewPipeExtractor returned a
        // video-only 1080p+ URL plus a separate audio-only URL.  Build a
        // MergingMediaSource so ExoPlayer plays them together.  Merged
        // sources CAN'T be created from a single MediaItem — we go
        // through the source factory manually for both streams.
        if (trailerAudioUrl.isNotBlank()) {
            val progressiveFactory = ProgressiveMediaSource.Factory(httpFactory)
            val videoSource = progressiveFactory.createMediaSource(
                MediaItem.fromUri(streamUrl),
            )
            val audioSource = progressiveFactory.createMediaSource(
                MediaItem.fromUri(trailerAudioUrl),
            )
            val merged = MergingMediaSource(videoSource, audioSource)
            player.setMediaSource(merged, startPos)
            Log.i(TAG, "trailer HD DASH pair: video=$streamUrl audio=$trailerAudioUrl")
        } else {
            player.setMediaItem(item, startPos)
        }
        player.prepare()
        player.playWhenReady = true
        // v2.10.80 — Arm the buffer-stall watchdog so a stream URL
        // that never produces a first frame gets auto-replaced after
        // 30 s with the next candidate from the cascade-ordered
        // streams list.  Only useful when altStreams.size > 1.
        if (altStreams.size > 1) {
            armBufferStallWatchdog()
        }
    }

    /** v2.16.40 — shared UI assembly: video surface (PlayerView or
     *  VLCVideoLayout depending on engine) + the SAME Compose
     *  overlay for both engines. */
    private fun buildUiAndStart() {
        // ─── UI: PlayerView (raw video surface, no native controls) + Compose overlay ───
        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF020610.toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }

        // Video surface — controls OFF; we render our own overlay.
        // v2.16.42 — Three engines, three surface types; overlay is
        // identical.
        val videoSurface: View = when (engine) {
            PlayerEngine.MPV -> {
                // MPV creates its own SurfaceView and drives attach/
                // detach through the SurfaceHolder callback — we hand
                // it a FrameLayout container so it can add its child.
                val container = FrameLayout(this).apply {
                    setBackgroundColor(0xFF000000.toInt())
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
                // v2.16.44 — Any MPV construction failure (JNI load,
                // create/init, config seed) MUST NOT propagate — the
                // outer initExoPlayerActivity catch would otherwise
                // dump us into the legacy VlcPlayerActivity.  Instead
                // silently fall back to VLC engine, in the same
                // activity, with the same Compose overlay.
                try {
                    mpvEngine = VesperMpvEngine(this, container, this)
                    container
                } catch (t: Throwable) {
                    Log.w(TAG, "MPV engine construction failed — falling back to VLC engine", t)
                    engine = PlayerEngine.VLC
                    org.videolan.libvlc.util.VLCVideoLayout(this).apply {
                        setBackgroundColor(0xFF000000.toInt())
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        )
                        isFocusable = false
                        isFocusableInTouchMode = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    }.also { vl ->
                        vlcEngine = VesperVlcEngine(this, vl, this)
                    }
                }
            }
            PlayerEngine.VLC -> {
                org.videolan.libvlc.util.VLCVideoLayout(this).apply {
                    setBackgroundColor(0xFF000000.toInt())
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }.also { vl ->
                    vlcEngine = VesperVlcEngine(this, vl, this)
                }
            }
            else -> {
                PlayerView(this).apply {
                    useController = false
                    this.player = this@ExoPlayerActivity.player
                    setBackgroundColor(0xFF000000.toInt())
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setKeepContentOnPlayerReset(true)
                    resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT,
                    )
                    // v2.7.52 — make PlayerView totally non-focusable so D-pad
                    // events never land here.  Compose overlay handles all
                    // remote input.
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            }
        }
        root.addView(videoSurface)
        videoSurfaceRef = videoSurface

        // Compose overlay on top
        val composeView = androidx.compose.ui.platform.ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
            // v2.7.51 — Make Compose the focused view so D-pad / OK
            // hits the overlay buttons.  Without this, the
            // PlayerView (added BEFORE the overlay) keeps focus and
            // swallows every D-pad event.
            isFocusable = true
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setContent {
                PlayerOverlay(
                    infoFlow = playerInfoFlow.asStateFlow(),
                    isSwappingEpisode = isSwappingEpisodeFlow.asStateFlow(),
                    isPlaying       = isPlayingFlow.asStateFlow(),
                    positionMs      = positionMsFlow.asStateFlow(),
                    durationMs      = durationMsFlow.asStateFlow(),
                    bufferedPercent = bufferedPercentFlow.asStateFlow(),
                    bufferAheadMs   = bufferAheadMsFlow.asStateFlow(),
                    bitrateKbps     = bitrateKbpsFlow.asStateFlow(),
                    isLoading       = isLoadingFlow.asStateFlow(),
                    errorMessage    = errorMessageFlow.asStateFlow(),
                    audioTracks     = audioTracksFlow.asStateFlow(),
                    subtitleTracks  = subtitleTracksFlow.asStateFlow(),
                    streams         = streamsFlow.asStateFlow(),
                    // v2.7.54 — pump activity from Activity.dispatchKeyEvent
                    userActivity    = userActivityFlow.asStateFlow(),
                    // v1.1.0 — BACK-to-hide-controls bridge.
                    hideControlsSignal = hideControlsFlow.asStateFlow(),
                    openStreamsSignal = openStreamsFlow.asStateFlow(),
                    onSpeedTest = { if (!stallHelp.isShowing) stallHelp.showSpeedTest() },
                    onControlsVisibilityChanged = { visible ->
                        controlsVisibleFlow.value = visible
                    },
                    // v2.7.60 — native Watch Together voice dock
                    partyVoice      = partyVoice,
                    // v2.7.73 — left-side drawer state + role.
                    partyDrawerOpen = partyDrawerOpenFlow.asStateFlow(),
                    partyRole       = partyRole,
                    onPlayPause = {
                        val was = pbIsPlaying()
                        if (was) pbPause() else pbPlay()
                        StartTrace.press(engine.token, was)
                        // VLC/MPV have no onIsPlayingChanged equivalent
                        // for the pause() call itself — sync the flow
                        // here so the icon glyph flips immediately.
                        if (useVlc || useMpv) isPlayingFlow.value = !was   // their pause is not instant: show what was asked for
                    },
                    onSeekBy = { deltaMs ->
                        pbSeekTo(pbPositionMs() + deltaMs)
                    },
                    onSeekTo = { posMs ->
                        pbSeekTo(posMs)
                    },
                    onPickAudio    = { id -> selectTrack(C.TRACK_TYPE_AUDIO, id) },
                    onPickSubtitle = { id -> selectTrack(C.TRACK_TYPE_TEXT, id) },
                    onPickStream   = { idx -> switchStream(idx) },
                    // v2.10.24 — Skip-Next dock button for TV shows.
                    // `isSeriesEpisode` is true when cwId looks like
                    // "tt0903747:1:5".  Live TV channels and movies
                    // hide the button.  saveNextEpisodeIntent persists
                    // {imdb, next_season, next_episode, autoplay=true}
                    // to SharedPreferences("onnowtv_next_intent"); on
                    // finish() MainActivity reads that and jumps the
                    // WebView to `#/title/series/<imdb>?episodeAutoplay=1`.
                    hasNextEpisode  = hasNextEpisodeFlow.asStateFlow(),
                    nextEpisodeThumbnailUrl = nextEpThumbnailFlow.asStateFlow(),
                    logoUrl         = logoUrlFlow.asStateFlow(),
                    onNextEpisode   = { jumpToPrimedNextEpisode() },
                    // v2.16.42 — in-player engine picker (settings cog).
                    currentEngineToken = engine.token,
                    onPickEngine    = { tok -> onSettingsCog(tok) },
                    // v2.16.48 — in-player aspect-ratio cog.
                    currentAspect   = currentAspectToken,
                    onPickAspect    = { tok -> onPickAspect(tok) },
                    onClose = { onBackFromPlayer() },
                )
                // v2.7.74 — Native Live TV Guide overlay.  Sits on
                // top of the PlayerOverlay (sibling Composable so
                // both render in the same ComposeView, the guide
                // visually on top because it's declared second).
                liveGuide?.let { mgr ->
                    LiveGuideOverlay(
                        manager = mgr,
                        onTuneChannel = { ch -> tuneToLiveChannel(ch) },
                    )
                }
            }
        }
        root.addView(composeView)
        setContentView(root)
        hideSystemUi()
        // Settings > Picture mode: the shape every film starts in on this box.
        getSharedPreferences(PlayerEngine.PREFS_NAME, MODE_PRIVATE).getString("default_aspect", "fit")?.takeIf { it != "fit" && trailerAudioUrl.isBlank() }?.let { t ->
            currentAspectToken = t
            root.postDelayed({ try { onPickAspect(t) } catch (_: Exception) {} }, 1500)
        }

        // v2.7.52 — Force focus on the Compose overlay so D-pad
        // navigation engages immediately.  Without this, the
        // framework picks PlayerView (or no view at all) and the
        // dock buttons sit there visually but can't be focused.
        composeView.post {
            try {
                composeView.requestFocus()
            } catch (_: Exception) {}
        }

        // v2.16.40 — VLC engine starts AFTER the surface is attached
        // to the window so the first frame lands on screen.
        // v2.16.42 — Same for MPV.
        if (useVlc || useMpv) {
            val subUrl = intent.getStringExtra(VlcPlayerActivity.EXTRA_SUB_URL) ?: ""
            val startPos = if (startAtMs > 5_000L) startAtMs else 0L
            traceId = StartTrace.begin(engine.token, startPos, streamUrl); StartTrace.note("hops", intent.getIntExtra(EXTRA_RESTART_HOPS, 0))
            composeView.post {
                if (useVlc) {
                    vlcEngine?.setMedia(streamUrl, startPos, subUrl, live = isLive)
                } else {
                    mpvEngine?.setMedia(streamUrl, startPos, subUrl, live = isLive)
                }
                if (altStreams.size > 1) armBufferStallWatchdog()
            }
        }

        // ─── Poll player position 4× per second so the scrubber stays smooth ───
        lifecycle.addObserver(androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> startPositionPolling()
                else -> Unit
            }
        })
    }

    private var pollJob: kotlinx.coroutines.Job? = null
    private val pollScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main
    )
    /** Last time we flushed (positionMs, durationMs) to
     *  SharedPreferences("onnowtv_progress").  Throttled to 5s so we
     *  don't burn IO writing every 250 ms tick. */
    @Volatile private var lastProgressSaveAt: Long = 0L

    private fun startPositionPolling() {
        pollJob?.cancel()
        pollJob = pollScope.launch {
            while (isActive) {
                when (engine) {
                    PlayerEngine.MPV -> {
                        val eng = mpvEngine
                        if (eng != null) {
                            val pos = eng.positionMs().coerceAtLeast(0L)
                            val dur = eng.durationMs().coerceAtLeast(0L)
                            positionMsFlow.value = pos
                            durationMsFlow.value = dur
                            maybeBroadcastNowPlaying(pos, dur)
                            if (eng.isPlaying() && pos > 0L) {
                                maybePersistProgress(pos, dur)
                            }
                        }
                    }
                    PlayerEngine.VLC -> {
                        val eng = vlcEngine
                        if (eng != null) {
                            val pos = eng.positionMs().coerceAtLeast(0L)
                            val dur = eng.durationMs().coerceAtLeast(0L)
                            positionMsFlow.value = pos
                            durationMsFlow.value = dur
                            maybeBroadcastNowPlaying(pos, dur)
                            if (eng.isPlaying() && pos > 0L) {
                                maybePersistProgress(pos, dur)
                            }
                        }
                    }
                    else -> if (::player.isInitialized) {
                        val pos = player.currentPosition.coerceAtLeast(0L)
                        val dur = player.duration.coerceAtLeast(0L)
                        positionMsFlow.value = pos
                        durationMsFlow.value = dur
                        bufferedPercentFlow.value = player.bufferedPercentage
                        bufferAheadMsFlow.value =
                            (player.bufferedPosition - player.currentPosition)
                                .coerceAtLeast(0L)
                        maybeBroadcastNowPlaying(pos, dur)
                        if (player.isPlaying && pos > 0L) {
                            maybePersistProgress(pos, dur)
                        }
                    }
                }
                delay(250)
            }
        }
    }

    /** Throttled save of (positionMs, durationMs) into
     *  SharedPreferences("onnowtv_progress") keyed by [cwId].  Mirror
     *  of [VlcPlayerActivity.maybePersistProgress] so the ExoPlayer
     *  path also keeps Continue Watching in sync — without this, the
     *  CW shelf only updates when the user closes the player, which
     *  means resume always jumps to a stale position. */
    private var autoNextFired = false
    private val autoNextOn by lazy { getSharedPreferences(PlayerEngine.PREFS_NAME, MODE_PRIVATE).getBoolean("auto_next", true) }
    private fun maybePersistProgress(timeMs: Long, lengthMs: Long) {
        val id = cwId
        if (id.isBlank() || timeMs <= 0L) return
        // The last 15 seconds count down on the Up Next card and then roll into the next episode; Back on the card cancels.
        val left = lengthMs - timeMs
        val upNext = if (lengthMs > 0L && left in 0..15_000 && !PlayerNextUp.dismissed && !autoNextFired && autoNextOn) PlayerNextUp.after?.invoke(id) else null
        PlayerNextUp.countdown = if (upNext != null) ((left + 999) / 1000).toInt().coerceAtLeast(1) else 0
        if (upNext != null && left <= 1_200) {
            PlayerNextUp.countdown = 0
            nextEpisodePrimedUrl = upNext.url; nextEpisodePrimedSubUrl = ""; nextEpisodePrimedTitle = upNext.label; nextEpisodePrimedCwId = upNext.cwId
            runOnUiThread { try { if (!autoNextFired) jumpToPrimedNextEpisode() } catch (_: Exception) {} }
        }
        val now = System.currentTimeMillis()
        if (now - lastProgressSaveAt < 5_000L) return
        lastProgressSaveAt = now
        try {
            val obj = org.json.JSONObject().apply {
                put("positionMs", timeMs)
                put("durationMs", lengthMs)
                put("updatedAt", now)
            }
            getSharedPreferences("onnowtv_progress", MODE_PRIVATE)
                .edit()
                .putString(id, obj.toString())
                .apply()
        } catch (_: Exception) { /* ignore — best effort */ }

        // v2.10.24 — Once the user is within 120 s of the credits we
        // surface the Skip Next Episode pill via the dock.  Same UX
        // as VlcPlayerActivity but rendered as a Compose DockButton
        // instead of a separate animated LinearLayout — fits the
        // ExoPlayer overlay's design language.
        //
        // v2.10.30 — Additionally, the first time we cross the
        // threshold for a given episode we kick off a background
        // fetch of the next episode's stream URL so it can be
        // pre-buffered via the ExoPlayer media queue.  Click of the
        // pill then triggers `seekToNextMediaItem()` — instant swap,
        // no return-to-picker round trip.
        //
        // v2.10.33 — Threshold bumped from 60 s → 120 s so the pill
        // surfaces earlier; gives the prime job almost twice as much
        // network slack to resolve+buffer the next episode before
        // the user actually hits the click.
        // v2.10.46-c — User wants 6 min preload, 5 min pill surface.
        // Final thresholds:
        //   • prime  kicks off at remaining ≤ 360_000 ms (6 min)
        //   • pill   surfaces  at remaining ≤ 300_000 ms (5 min)
        // The pill threshold also gates the next-episode thumbnail.
        val appNext = PlayerNextUp.after?.invoke(id)
        if (appNext != null && lengthMs > 0L) {
            // The app knows its own episode list: same 5-minute timing, nothing to look up.
            val show = (lengthMs - timeMs) in 0..300_000
            if (show != hasNextEpisodeFlow.value) {
                hasNextEpisodeFlow.value = show
                nextEpThumbnailFlow.value = if (show) appNext.thumb else ""
                if (show) { PlayerNextUp.label = appNext.label; PlayerNextUp.dismissed = false }
            }
            if (show) { nextEpisodePrimedUrl = appNext.url; nextEpisodePrimedSubUrl = ""; nextEpisodePrimedTitle = appNext.label; nextEpisodePrimedCwId = appNext.cwId }
        } else if (isSeriesEpisode && lengthMs > 0L) {
            val remaining = lengthMs - timeMs
            val nextSE = computeNextEpisode()
            val show = remaining in 0..300_000 && nextSE != null
            if (show != hasNextEpisodeFlow.value) {
                hasNextEpisodeFlow.value = show
                // v2.10.34 — Surface the next-episode thumbnail at
                // the exact same moment the pill becomes visible.
                // Metahub URLs are CDN-deterministic so we don't
                // need to wait for the streams prime to finish to
                // know what to show.
                if (show && nextSE != null) {
                    val imdb = cwId.substringBefore(":")
                    if (imdb.isNotBlank()) {
                        nextEpThumbnailFlow.value =
                            "https://episodes.metahub.space/$imdb/${nextSE.first}/${nextSE.second}/w780.jpg"
                    }
                } else if (!show) {
                    nextEpThumbnailFlow.value = ""
                }
            }
            // Prime job starts at the WIDER 6-minute window so the
            // background fetch + buffer has a full minute of head
            // start before the pill becomes clickable at 5 min.
            val shouldPrime = remaining in 0..360_000 && nextSE != null
            if (shouldPrime && nextEpisodePrimeStartedFor != cwId) {
                nextEpisodePrimeStartedFor = cwId
                kickoffNextEpisodePrime()
            }
        }
    }

    /** Parse the next (season, episode) pair from cwId.  Accepts
     *  BOTH "tt0903747:s1e5" (SeriesEpisodes.jsx format) and
     *  "tt0903747:1:5" (legacy / colon-separated). */
    private fun computeNextEpisode(): Pair<Int, Int>? {
        val m = seasonEpisodeRegex.matchEntire(cwId) ?: return null
        val groups = m.groupValues
        // Groups: 1,2 = s1e5 form; 3,4 = colon-separated form.
        val s = (groups[1].ifBlank { groups[3] }).toIntOrNull() ?: return null
        val e = (groups[2].ifBlank { groups[4] }).toIntOrNull() ?: return null
        return Pair(s, e + 1)
    }

    /**
     * v2.10.35 — Resolve the show / movie's official title logo from
     * the backend's TMDB endpoint and surface it via `logoUrlFlow`
     * so the bottom-dock title area can render it above the heading.
     *
     * Heuristics for type detection mirror the React side:
     *   • cwId of `imdb:s\d+e\d+` or `imdb:\d+:\d+` → TV series.
     *   • Otherwise → movie.
     *
     * Falls back to `EXTRA_TYPE` from the launching intent if the
     * cwId is missing.  Best-effort throughout — any network /
     * parse failure leaves `logoUrlFlow.value` empty and the
     * overlay shows the plain text title.
     *
     * Cached for 30 days backend-side, so a re-launch of the same
     * title returns near-instantly from `cache.get()`.
     */
    private fun kickoffLogoFetch() {
        logoFetchJob?.cancel()
        val imdb = cwId.substringBefore(":").takeIf { it.startsWith("tt") }
            ?: return
        // Detect type from the cwId shape — series episodes always
        // carry a season/episode suffix, movies don't.
        val typeSlug = if (isSeriesEpisode) "series" else "movie"
        val backendBase = readBackendBase()
        logoFetchJob = pollScope.launch {
            try {
                val json = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    httpGetJson("${backendBase}/api/tmdb/logo/${typeSlug}/${imdb}")
                } ?: return@launch
                val url = json.optString("logo_url", "")
                if (url.isNotBlank()) {
                    withContext(kotlinx.coroutines.Dispatchers.Main) {
                        logoUrlFlow.value = url
                        Log.i(TAG, "logo fetched: $url")
                    }
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                /* expected on activity finish */
            } catch (t: Throwable) {
                Log.w(TAG, "logo fetch failed (non-fatal)", t)
            }
        }
    }

    /**
     * v2.10.40 — Push the current activity-field values into the
     * reactive `playerInfoFlow` so the Compose overlay updates
     * title / poster / backdrop without needing setContent to re-run.
     * Called at activity init AND after each in-place episode swap.
     */
    private fun publishPlayerInfo() {
        playerInfoFlow.value = PlayerInfo(
            title       = streamTitle,
            synopsis    = synopsis,
            year        = year,
            runtime     = runtime,
            rating      = rating,
            backdrop    = backdrop.ifBlank { poster },
            addonSource = addonSource,
            quality     = qualityLabel,
            isEnglish   = isEnglish,
            sizeGb      = sizeGb,
            poster      = poster,
        )
    }

    /** Persist the next-episode intent to SharedPreferences so
     *  MainActivity can read it on resume and either auto-play
     *  the next episode or open the picker focused on it.
     *  Mirrors VlcPlayerActivity.saveNextEpisodeIntent. */
    private fun saveNextEpisodeIntent(autoplay: Boolean) {
        val m = seasonEpisodeRegex.matchEntire(cwId) ?: return
        val imdb = cwId.substringBefore(":")
        val next = computeNextEpisode() ?: return
        try {
            getSharedPreferences("onnowtv_next_intent", MODE_PRIVATE).edit()
                .putString("kind", "series")
                .putString("imdb_id", imdb)
                .putInt("season", next.first)
                .putInt("episode", next.second)
                .putBoolean("autoplay", autoplay)
                .putLong("ts", System.currentTimeMillis())
                .apply()
        } catch (_: Throwable) { /* best-effort */ }
    }

    /**
     * v2.10.30 — Background pre-prime of the upcoming episode.
     *
     * Fired once per current episode the first time the
     * "≤60 s from credits" threshold is crossed.  Runs entirely on
     * IO dispatcher so it never touches the UI thread while ExoPlayer
     * is rendering credits.  Resolves the next episode's stream URL
     * via the same backend the React WebView uses, picks the best
     * candidate (mirrors React `pickAutoplayCandidate`), then jumps
     * back to Main to call `player.addMediaItem(...)` so ExoPlayer
     * starts pre-buffering the stream.  Click of the "PLAY NEXT
     * EPISODE" pill then becomes `seekToNextMediaItem()` — instant.
     *
     * Best-effort throughout: any network / parse failure simply
     * leaves `nextEpisodePrimedUrl = null` and the pill click falls
     * back to the legacy `saveNextEpisodeIntent + finish` path so
     * the user still gets to the next episode, just via a re-launch.
     */
    private fun kickoffNextEpisodePrime() {
        // Cancel any prior in-flight prime — we may have crossed the
        // 60 s threshold for a different episode (e.g. user used the
        // alternate-stream picker mid-playback which changed cwId).
        nextEpisodePrimeJob?.cancel()
        val next = computeNextEpisode() ?: return
        val imdb = cwId.substringBefore(":").ifBlank { return }
        // v2.10.42 — Send the COLON format `tt0903747:1:6` to the
        // backend streams API, NOT the `tt0903747:s1e6` format the
        // frontend uses internally for CW ids.  Every Stremio addon
        // (Torrentio, Cinemeta, Easynews etc.) expects the colon
        // format on the `/stream/series/<imdb:season:episode>.json`
        // endpoint.  The old `s${s}e${e}` URL silently returned
        // empty streams from those addons, which made `primedUrl`
        // null on every prime — sending the user to the legacy
        // intent fallback path every time, which itself was buggy
        // (see Detail.jsx autoplayFiredRef reset fix in this same
        // commit).
        val apiCwId = "${imdb}:${next.first}:${next.second}"
        // The CW id we stash for the in-place swap keeps the
        // frontend's `s/e` format so the Continue Watching dedupe
        // logic continues to work after the swap.
        val cwCwId = "${imdb}:s${next.first}e${next.second}"
        val backendBase = readBackendBase()

        nextEpisodePrimeJob = pollScope.launch {
            try {
                // ── 1) Fetch streams for the next episode ───────────
                val streamsJson = withContext(kotlinx.coroutines.Dispatchers.IO) {
                    httpGetJson("${backendBase}/api/streams/series/${apiCwId}")
                } ?: return@launch
                val streams = streamsJson.optJSONArray("streams") ?: return@launch
                if (streams.length() == 0) return@launch

                // ── 2) Pick best candidate ──────────────────────────
                // Mirrors React `pickAutoplayCandidate`: prefer English
                // + Premiumize-cached, then highest resolution.
                val pickedUrl = pickBestStreamUrl(streams) ?: return@launch

                // ── 3) Fetch English subtitle (best-effort) ─────────
                val subUrl = try {
                    withContext(kotlinx.coroutines.Dispatchers.IO) {
                        httpGetJson("${backendBase}/api/subtitles/series/${apiCwId}")
                            ?.optJSONArray("subtitles")
                            ?.let { arr ->
                                var match: String? = null
                                for (i in 0 until arr.length()) {
                                    val s = arr.optJSONObject(i) ?: continue
                                    val lang = s.optString("lang", "")
                                    if (lang.startsWith("en", ignoreCase = true)) {
                                        match = s.optString("url", "").takeIf { it.isNotBlank() }
                                        if (match != null) break
                                    }
                                }
                                match
                            }
                    } ?: ""
                } catch (_: Throwable) { "" }

                // ── 4) Build a friendly title for the next ep ───────
                val nextTitle = "S${next.first} · E${next.second}"

                // ── 5) Stash on the main thread ─────────────────────
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    nextEpisodePrimedUrl = pickedUrl
                    nextEpisodePrimedSubUrl = subUrl
                    nextEpisodePrimedTitle = nextTitle
                    nextEpisodePrimedCwId = cwCwId
                    Log.i(TAG, "next-ep primed: $nextTitle → $pickedUrl  (api=$apiCwId, cw=$cwCwId)")
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // expected if the user backed out before we finished
            } catch (t: Throwable) {
                Log.w(TAG, "kickoffNextEpisodePrime failed", t)
            }
        }
    }

    /** Pick the best playable stream URL from a backend `streams`
     *  array.  Heuristic mirrors React `pickAutoplayCandidate`:
     *    • Prefer English-tagged + 1080p + Premiumize-cached
     *    • Then English-tagged
     *    • Then the first stream with a usable `url`. */
    private fun pickBestStreamUrl(arr: org.json.JSONArray): String? {
        var englishCachedHd: String? = null
        var englishAny: String? = null
        var firstUsable: String? = null
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val url = s.optString("url", "").trim()
            if (url.isBlank()) continue
            if (firstUsable == null) firstUsable = url
            val isEnglish = s.optBoolean("_is_english", false)
            val quality = s.optString("_quality_label", "").lowercase()
            val cached   = s.optBoolean("_pm_cached", false)
            if (isEnglish && englishAny == null) englishAny = url
            if (isEnglish && cached && quality.contains("1080") && englishCachedHd == null) {
                englishCachedHd = url
            }
        }
        return englishCachedHd ?: englishAny ?: firstUsable
    }

    /** Tiny blocking HTTP GET that parses JSON.  No OkHttp dep, no
     *  retries — fail silently and let the caller fall back to the
     *  legacy intent path.  Always runs on Dispatchers.IO. */
    private fun httpGetJson(urlStr: String, bearer: String = "", readTimeoutMs: Int = 12_000): org.json.JSONObject? {
        return try {
            val u = java.net.URL(urlStr)
            val c = u.openConnection() as java.net.HttpURLConnection
            try {
                c.connectTimeout = 8_000
                c.readTimeout = readTimeoutMs
                c.requestMethod = "GET"
                c.setRequestProperty("Accept", "application/json")
                if (bearer.isNotBlank()) c.setRequestProperty("Authorization", "Bearer $bearer")
                if (c.responseCode !in 200..299) return null
                val body = c.inputStream.bufferedReader().use { it.readText() }
                org.json.JSONObject(body)
            } finally {
                try { c.disconnect() } catch (_: Throwable) {}
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * v2.10.33 — Switch to the primed next episode in-place.
     *
     * Called from the "PLAY NEXT EPISODE" pill.  Re-prepares the
     * player with the primed stream via the canonical Media3
     * `setMediaItem + prepare` path — same path used at activity
     * launch, so any bookkeeping ExoPlayer does on a fresh media
     * source happens once again (codec selection, manifest parse,
     * buffer reset).  This is more reliable than `seekToNextMediaItem`
     * which silently no-ops when ExoPlayer decides the queued item
     * is incompatible with the current renderer pipeline.
     *
     * Critical bookkeeping that the previous queue-based approach
     * missed:
     *   1) `intent.putExtra(...)` is updated to mirror the new
     *      episode.  Without this, the parse-error fallback at
     *      ~line 588 (which does `fallback.putExtras(intent)` to
     *      hand the playback over to VlcPlayerActivity) ends up
     *      sending the OLD episode's URL + cwId to VLC.  That's
     *      exactly what the user reported: "Play Next Episode
     *      opens libVLC with the SAME episode."  Now the fallback
     *      sees the new URL.
     *   2) `streamUrl`, `cwId`, `streamTitle`, `startAtMs` are all
     *      updated BEFORE the prepare() call so the first save of
     *      Continue-Watching after prepare() persists under the
     *      new cwId, not the old one.
     *
     * Falls back to the legacy intent-via-SharedPreferences +
     * finish() path only when no primed URL exists — typically
     * because the prime job hadn't returned yet by the time the
     * user clicked the pill.
     */
    private fun jumpToPrimedNextEpisode() {
        autoNextFired = true; PlayerNextUp.countdown = 0
        val primedUrl = nextEpisodePrimedUrl
        val primedCw  = nextEpisodePrimedCwId
        val primedTitle = nextEpisodePrimedTitle
        val appNext = PlayerNextUp.after?.invoke(cwId)?.takeIf { it.cwId == primedCw }
        if (appNext != null && PlayerNextUp.handoff?.invoke(appNext) == true) {
            lastProgressSaveAt = 0L
            val d = pbDurationMs().coerceAtLeast(0L)
            if (cwId.isNotBlank() && d > 0L) maybePersistProgress(d, d)
            finish(); return
        }
        // v2.10.40 — Defensive: if the prime job somehow stashed the
        // URL of the CURRENT episode (addon returned a generic /
        // fallback pool, or the show's next episode ID resolved to
        // the same magnet), bail out of the in-place swap path and
        // fall through to the activity-restart route which will
        // route via Detail.jsx + fresh stream resolution.  Without
        // this guard the user sees "Skip Next Episode" click → the
        // exact same episode buffers again, which they perceive as
        // a hard bug.
        val sameUrl = primedUrl != null && primedUrl == streamUrl
        val sameCw  = primedCw.isNotBlank() && primedCw == cwId
        if (primedUrl != null && primedCw.isNotBlank() && !sameUrl && !sameCw) {
            try {
                // Persist final progress for the OLD episode before
                // the activity state advances and cwId changes —
                // otherwise Continue Watching would never see the
                // user finished the credits.
                lastProgressSaveAt = 0L
                val dur = pbDurationMs().coerceAtLeast(0L)
                if (cwId.isNotBlank() && dur > 0L) {
                    maybePersistProgress(dur, dur)
                }

                // ── 1) Mutate activity state ────────────────────────
                // Compose the new title from the existing show name
                // prefix + the next episode's SxxEyy label.  The
                // prime job stashes ONLY "S1 · E6" so we splice the
                // show name back in here to preserve the full
                // "Breaking Bad · S01E06" format the dock expects.
                val showNamePart = streamTitle
                    .substringBeforeLast(" · S", missingDelimiterValue = streamTitle)
                    .ifBlank { streamTitle }
                val newTitle = if (appNext != null) appNext.title else if (primedTitle.isNotBlank() && showNamePart.isNotBlank()) {
                    "$showNamePart · $primedTitle"
                } else {
                    primedTitle.ifBlank { streamTitle }
                }
                streamUrl = primedUrl
                cwId = primedCw
                streamTitle = newTitle
                startAtMs = 0L
                hasNextEpisodeFlow.value = false
                lastProgressSaveAt = 0L
                nextEpisodePrimeStartedFor = ""   // allow a new prime to fire for THIS new ep
                // Swap picker: the old episode's links are stale now.
                altStreams = listOf(StreamEntry(primedUrl, "Stream 1", "", "", false, false))
                currentStreamIdx = 0
                autoAdvanceLimit = Int.MAX_VALUE
                errorBeforeReady = false
                publishStreams()
                streamsMetaStremioId = ""
                refreshAltStreamsFromBackend()

                // v2.10.40 — Show the FULL-screen LoadingScreen
                // immediately so the user sees an unmissable visual
                // confirmation that "next episode" is being loaded.
                // The Compose `showFullLoader` derives from this OR
                // (isLoading && !hasEverPlayed), so this overrides
                // the `hasEverPlayed=true` state that would otherwise
                // gate the loader to the small corner spinner.
                isSwappingEpisodeFlow.value = true
                // Push the new title into the reactive PlayerInfo
                // flow so the LoadingScreen + dock title show the
                // NEW episode's label, not the OLD one.
                publishPlayerInfo()

                // ── 2) Mirror new state into the launching intent ───
                // The parse-error fallback (onPlayerError → VLC) and
                // any system-driven restart will read these extras
                // back, so they MUST reflect the new episode after
                // an in-activity swap.  Without this the user gets
                // S1E1's URL launched in VLC when ExoPlayer fails
                // on S1E2.
                try {
                    intent.putExtra(VlcPlayerActivity.EXTRA_URL, primedUrl)
                    intent.putExtra(VlcPlayerActivity.EXTRA_TITLE, streamTitle)
                    intent.putExtra(VlcPlayerActivity.EXTRA_CW_ID, primedCw)
                    intent.putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, 0L)
                    intent.putExtra(VlcPlayerActivity.EXTRA_SUB_URL, nextEpisodePrimedSubUrl)
                } catch (_: Throwable) { /* defensive */ }

                // ── 3) Stop, clear queue, set new item, prepare ─────
                // v2.16.40 — VLC engine: single setMedia call swaps
                // the stream in-place (same MediaPlayer instance).
                if (useVlc) {
                    isLoadingFlow.value = true
                    vlcEngine?.setMedia(primedUrl, 0L, nextEpisodePrimedSubUrl)
                } else {
                // Stop the player first so the OLD episode's frames
                // stop rendering immediately.  Without `stop()` the
                // user would see the last frame of the old episode
                // frozen on screen until the new buffer fills,
                // which feels like "the same episode is replaying".
                try { player.stop() } catch (_: Throwable) { /* */ }
                try {
                    while (player.mediaItemCount > 1) {
                        player.removeMediaItem(player.mediaItemCount - 1)
                    }
                } catch (_: Throwable) { /* */ }
                val newItem = MediaItem.Builder()
                    .setUri(primedUrl)
                    .setMediaId(primedUrl)
                    .build()
                player.setMediaItem(newItem, 0L)
                player.prepare()
                player.playWhenReady = true
                }
                // v2.10.37 — Mark this as an in-flight swap so
                // onPlayerError above knows to restart ExoPlayer
                // rather than fall back to VLC if the new stream
                // parse-errors.  User demand: "always go in
                // ExoPlayer, no question asked."
                lastInActivitySwapAt = System.currentTimeMillis()

                // ── 4) Clear primed cache so the next 180s-window
                //      detection can fire a fresh prime for the new
                //      current episode ────────────────────────────
                nextEpisodePrimedUrl = null
                nextEpisodePrimedSubUrl = ""
                nextEpisodePrimedTitle = ""
                nextEpisodePrimedCwId = ""
                nextEpThumbnailFlow.value = ""

                appNext?.let { n -> runCatching { PlayerNextUp.onSwitched?.invoke(n) } }
                Log.i(TAG, "swapped in-place to primed next episode: $cwId")
                return
            } catch (t: Throwable) {
                Log.w(TAG, "primed in-place swap failed; falling back to intent", t)
                // Clear the swap flag so the loader doesn't stay up
                // forever if we couldn't complete the swap.
                isSwappingEpisodeFlow.value = false
            }
        }
        if (sameUrl || sameCw) {
            Log.w(TAG, "primed swap REJECTED — same url/cwId as current; using fallback (primedCw=$primedCw, currentCw=$cwId)")
        }
        // Fallback path — same behaviour as before this change.
        if (isSeriesEpisode) {
            saveNextEpisodeIntent(autoplay = true)
            finish()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // v2.7.51 — Activity-level handler now ONLY consumes BACK,
        // ESCAPE and dedicated MEDIA_* hardware keys.  D-pad
        // center/left/right/up/down + Enter are forwarded to
        // Compose so the overlay buttons can be focused and
        // navigated with the HK1 remote.  Previously the activity
        // swallowed DPAD_CENTER → toggled pause, but Compose
        // buttons never received focus events so the dock looked
        // dead.
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                // v1.1.0 — first BACK just hides the controls (instant,
                // no 5 s auto-hide wait); a second BACK exits.
                if (controlsVisibleFlow.value) {
                    hideControlsFlow.value = System.currentTimeMillis()
                } else if (PlayerNextUp.cardShowing) {
                    PlayerNextUp.dismissed = true
                } else {
                    onBackFromPlayer()
                }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                if (pbIsPlaying()) pbPause() else pbPlay(); true
            }
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                pbSeekTo(pbPositionMs() - 10_000); true
            }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                pbSeekTo(pbPositionMs() + 10_000); true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onPause()   { super.onPause();   try { pbPause() } catch (_: Exception) {} }
    override fun onResume()  { super.onResume();  hideSystemUi(); try { pbPlay() } catch (_: Exception) {} }
    override fun onDestroy() {
        StartTrace.finish("closed", traceId)
        if (sessStarted != 0L && !isLive) StartTrace.post?.invoke(mapOf("kind" to "vod_session", "engine" to engine.token, "watched_s" to (android.os.SystemClock.elapsedRealtime() - sessStarted) / 1000,
            "stalls" to sessStalls, "stall_ms" to sessStallMs, "seek_waits" to sessSeekStalls, "reopens" to sessReopens, "fresh_links" to linkRefreshes, "restarts" to sessRecoveries, "dropped_frames" to sessDropped, "decoder" to sessDecoder, "streams" to altStreams.size, "stream_idx" to currentStreamIdx, "direct" to isXtreamVodUrl(streamUrl)))
        midStallJob?.cancel(); dropRetryJob?.cancel()
        altStreamsRefreshJob?.cancel()
        runCatching { stallHelp.dismiss() }
        super.onDestroy()
        // v2.16.31 — Drop the row from the launcher-admin Live tab.
        try { tv.vesper.app.data.VesperPresenceReporter.stop(this) } catch (_: Throwable) {}
        if (remoteCmdReceiverRegistered) {
            try { unregisterReceiver(remoteCmdReceiver) } catch (_: Exception) {}
            remoteCmdReceiverRegistered = false
        }
        try {
            sendBroadcast(Intent(REMOTE_NOW_PLAYING_ACTION).putExtra("cleared", true))
        } catch (_: Exception) {}
        try { pollJob?.cancel() } catch (_: Exception) {}
        try { pollScope.cancel() } catch (_: Exception) {}
        try { partyVoice?.release() } catch (_: Exception) {}
        try { liveGuide?.release() } catch (_: Exception) {}
        try { cancelBufferStallWatchdog() } catch (_: Exception) {}
        try { vlcEngine?.release() } catch (_: Exception) {}
        vlcEngine = null
        try { mpvEngine?.release() } catch (_: Exception) {}
        mpvEngine = null
        closeStreamNow("destroy")
        try { if (::player.isInitialized) player.release() } catch (_: Exception) {}
        try { if (!okShared) okClient?.connectionPool?.evictAll() } catch (_: Exception) {}
    }

    override fun finish() {
        try {
            val pos = pbPositionMs().coerceAtLeast(0L)
            val dur = pbDurationMs().coerceAtLeast(0L)
            // v2.8.125 — Force-persist the final position on exit
            // (bypass the 5 s throttle) so the Continue Watching
            // shelf always sees the latest position when the user
            // backs out, even if they exited within 5 s of the last
            // periodic save.
            lastProgressSaveAt = 0L
            maybePersistProgress(pos, dur)

            val data = Intent().apply {
                putExtra("position_ms", pos)
                putExtra("stream_url", streamUrl)
                putExtra(VlcPlayerActivity.EXTRA_CW_ID, cwId)
            }
            setResult(RESULT_OK, data)
        } catch (_: Exception) {}
        closeStreamNow("finish")
        if (!restarting) exitReason?.let {
            Log.w(TAG, "player closed: $it")
            android.widget.Toast.makeText(applicationContext, "Player closed: $it", android.widget.Toast.LENGTH_LONG).show()
            exitReason = null
        }
        super.finish()
    }

    override fun onStop() {
        super.onStop()
        // Leaving the player (Home, another app, screen off) ends the
        // movie and frees the line; Continue Watching keeps the spot.
        if (!isChangingConfigurations && !launchingHelperApp && !isFinishing) {
            if (!uiReady || pbPositionMs() < 5_000L) exitReason = "the player was sent to the background"
            finish()
        }
    }
    override fun onRestart() { super.onRestart(); launchingHelperApp = false }

    // ── v2.7.74 Live TV helpers ──────────────────────────────────────
    private fun extractLiveStreamId(url: String): String {
        val last = url.substringAfterLast('/').substringBeforeLast('.')
        return if (last.matches(Regex("^\\d+$"))) last else ""
    }
    private fun readBackendBase(): String {
        val prefs = getSharedPreferences("app_meta", android.content.Context.MODE_PRIVATE)
        return prefs.getString("backend_base", "")
            ?.trim()
            ?.trimEnd('/')
            ?.takeIf { it.isNotBlank() }
            ?: "https://onnowhub.com"  // v2.10.58 — Cloudflare-fronted default
    }
    /** Tune the running ExoPlayer to a different live channel in-place
     *  — no activity restart, no black flash.  Just swaps the media
     *  source and lets the existing buffer config absorb the gap. */
    private fun tuneToLiveChannel(ch: LiveGuideManager.LiveChannel) {
        try {
            streamUrl = ch.streamUrl
            liveStreamId = ch.streamId
            if (useVlc) {
                vlcEngine?.setMedia(ch.streamUrl, 0L, live = true)
            } else if (useMpv) {
                mpvEngine?.setMedia(ch.streamUrl, 0L, live = true)
            } else {
                val item = MediaItem.fromUri(ch.streamUrl)
                player.setMediaItem(item, /* resetPosition */ true)
                player.prepare()
                player.playWhenReady = true
            }
            liveGuide?.markPlaying(ch.streamId)
            Log.i(TAG, "tuned live channel ${ch.streamId} → ${ch.streamUrl}")
        } catch (t: Throwable) {
            Log.w(TAG, "tuneToLiveChannel failed", t)
        }
    }



    // Cosmetic only — must never abort playback. One UI / Android 16
    // (Fold 7, Samsung tablets) throws IllegalStateException from these
    // calls before the DecorView exists; MainActivity guards the same.
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemUi() }

    private fun hideSystemUi() {
        // Phones: draw under the camera cut-out too, otherwise a strip with the clock and battery stays on screen.
        if (Build.VERSION.SDK_INT >= 28) runCatching { window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES } }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try { window.setDecorFitsSystemWindows(false) } catch (t: Throwable) { Log.w(TAG, "setDecorFitsSystemWindows", t) }
            try {
                window.insetsController?.let { c ->
                    c.hide(WindowInsets.Type.systemBars())
                    c.systemBarsBehavior =
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } catch (t: Throwable) { Log.w(TAG, "insetsController", t) }
        } else {
            try {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
            } catch (t: Throwable) { Log.w(TAG, "systemUiVisibility", t) }
        }
    }

    // ─── Track + stream picker helpers ─────────────────────────────

    /* ─── v2.16.40 — VLC engine listener + track plumbing ────────── */

    override fun onVlcPlaying() {
        StartTrace.finish("playing")
        runOnUiThread {
            isLoadingFlow.value = false
            isPlayingFlow.value = true
            durationMsFlow.value = (vlcEngine?.durationMs() ?: 0L).coerceAtLeast(0L)
            firstReadyReachedForCurrentStream = true
            cancelBufferStallWatchdog()
            errorAdvanceJob?.cancel()
            errorAdvanceCount = 0
            errorMessageFlow.value = null
            if (isSwappingEpisodeFlow.value) isSwappingEpisodeFlow.value = false
            refreshVlcTracks()
        }
    }

    override fun onVlcPaused() {
        runOnUiThread { isPlayingFlow.value = false }
    }

    override fun onVlcBuffering(buffering: Boolean) {
        runOnUiThread { isLoadingFlow.value = buffering }
    }

    override fun onVlcEnded() {
        runOnUiThread {
            isPlayingFlow.value = false
            // Mirror VlcPlayerActivity's EndReached: series land on
            // the episode picker (autoplay=false — the user let the
            // credits play out), movies just close the player.
            if (isSeriesEpisode) saveNextEpisodeIntent(autoplay = false)
            finish()
        }
    }

    override fun onVlcError() {
        runOnUiThread {
            Log.e(TAG, "VLC engine error (firstReady=$firstReadyReachedForCurrentStream)")
            if (!firstReadyReachedForCurrentStream) {
                if (altStreams.size > 1 && nextAdvanceIndexAfter(currentStreamIdx) != null) {
                    scheduleErrorAdvance()
                } else {
                    fallbackToOtherEngine(from = PlayerEngine.VLC)
                }
            } else {
                isLoadingFlow.value = false
                errorMessageFlow.value = "Playback error — open the stream picker to try another."
            }
        }
    }

    /** v2.16.41 — Match the display refresh rate to the content's
     *  frame rate for pan-smoothness.  Android M+ exposes every
     *  supported display mode via `Display.getSupportedModes()`; we
     *  pick the mode with the SAME resolution as the current mode
     *  whose refresh rate is an integer multiple of the content fps
     *  (24→48/72/24, 25→50, 30→60, 60→60).  Apply via
     *  WindowManager.LayoutParams.preferredDisplayModeId — the
     *  compositor then drives every vsync at a rate that never needs
     *  frame duplication, killing the 3:2-pulldown-style beats that
     *  read as judder on slow pans.
     *
     *  No-op on API < 23 or when the display exposes only one mode
     *  (most cheap HK1 boxes; they're already 60 Hz which is fine
     *  for 30 fps and acceptable for 24 fps with mild judder). */
    override fun onVlcContentFps(fps: Float) {
        if (fps <= 0f) return
        runOnUiThread { applyPreferredDisplayModeForFps(fps) }
    }

    private fun applyPreferredDisplayModeForFps(fps: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            val display = window.decorView.display ?: return
            val current = display.mode
            val modes = display.supportedModes
            if (modes.size <= 1) {
                Log.i(TAG, "display supports a single mode — refresh-rate match skipped")
                return
            }
            // Prefer an EXACT multiple within 0.05 Hz; fall back to
            // the closest same-resolution mode.
            val sameRes = modes.filter {
                it.physicalWidth == current.physicalWidth &&
                it.physicalHeight == current.physicalHeight
            }
            val exact = sameRes.filter { mode ->
                val ratio = mode.refreshRate / fps
                val rounded = Math.round(ratio).toFloat()
                rounded >= 1f && Math.abs(mode.refreshRate - rounded * fps) < 0.05f
            }.maxByOrNull { it.refreshRate }
            val chosen = exact
                ?: sameRes.minByOrNull { Math.abs(it.refreshRate - fps) }
                ?: return
            if (chosen.modeId == current.modeId) {
                Log.i(TAG, "display already at ${current.refreshRate}Hz for ${fps}fps content — no switch needed")
                return
            }
            val lp = window.attributes
            lp.preferredDisplayModeId = chosen.modeId
            window.attributes = lp
            Log.i(TAG, "display mode → ${chosen.refreshRate}Hz for ${fps}fps content (was ${current.refreshRate}Hz)")
        } catch (t: Throwable) {
            Log.w(TAG, "preferredDisplayModeId failed", t)
        }
    }

    /** Engine failed before the first frame with nothing left to
     *  try — restart this activity with a different engine forced so
     *  the title still gets a second chance on the other decoder
     *  stack.  MPV → VLC → ExoPlayer cascade. */
    private fun fallbackToOtherEngine(from: PlayerEngine) {
        val next = when (from) {
            PlayerEngine.MPV -> PlayerEngine.VLC
            PlayerEngine.VLC -> PlayerEngine.EXO
            else -> PlayerEngine.VLC
        }
        Log.w(TAG, "${from.label} failed before first frame — restarting with ${next.label}")
        try {
            val restart = Intent(intent)
            restart.setClass(this, ExoPlayerActivity::class.java)
            restart.putExtra(EXTRA_FORCE_ENGINE, next.token)
            exitReason = "${from.label} could not start this stream"
            restartSelf(restart)
        } catch (_: Throwable) { /* nothing more to try */ }
        finish()
    }

    /** Engine-agnostic track-list refresh for the picker sheets. */
    private fun refreshTracksUi() {
        when (engine) {
            PlayerEngine.MPV -> refreshMpvTracks()
            PlayerEngine.VLC -> refreshVlcTracks()
            else -> if (::player.isInitialized) refreshTrackLists(player.currentTracks)
        }
    }

    /** Populate the audio/subtitle picker flows from VLC's track
     *  descriptions.  Ids are prefixed "vlc|<id>" so selectTrack can
     *  route them back to the engine. */
    private fun refreshVlcTracks() {
        val eng = vlcEngine ?: return
        val curAudio = eng.currentAudioTrack()
        val curSpu = eng.currentSpuTrack()
        val audio = eng.audioTrackList()
            .filter { it.first >= 0 }
            .map { (id, name) ->
                TrackOption(id = "vlc|$id", label = name, selected = id == curAudio)
            }
        val text = eng.spuTrackList()
            .filter { it.first >= 0 }
            .map { (id, name) ->
                TrackOption(id = "vlc|$id", label = name, selected = id == curSpu)
            }
            .toMutableList()
        if (!lazySubsFetched && canFetchLazySubs()) {
            text.add(
                TrackOption(
                    id = LAZY_SUBS_ID,
                    label = if (lazySubsLoading) "Finding subtitles…"
                            else "Find subtitles (English)",
                    selected = false,
                )
            )
        }
        audioTracksFlow.value = audio
        subtitleTracksFlow.value = text
    }

    /** Refresh audio/subtitle picker option lists from current Tracks. */
    private fun refreshTrackLists(tracks: androidx.media3.common.Tracks) {
        val audio = mutableListOf<TrackOption>()
        val text = mutableListOf<TrackOption>()
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val fmt = group.getTrackFormat(i)
                val lang = fmt.language ?: ""
                val codec = (fmt.codecs ?: fmt.sampleMimeType ?: "").lowercase()
                val ch = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                val labelParts = mutableListOf<String>()
                if (lang.isNotBlank()) labelParts.add(lang.uppercase())
                if (!fmt.label.isNullOrBlank()) labelParts.add(fmt.label!!)
                if (codec.isNotBlank()) labelParts.add(codec.substringAfterLast("/"))
                if (ch.isNotBlank()) labelParts.add(ch)
                val label = labelParts.joinToString(" · ").ifBlank { "Track ${i + 1}" }
                val opt = TrackOption(
                    id = "${group.type}|${group.mediaTrackGroup.id}|$i",
                    label = label,
                    selected = group.isTrackSelected(i),
                )
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audio.add(opt)
                    C.TRACK_TYPE_TEXT  -> text.add(opt)
                }
            }
        }
        audioTracksFlow.value = audio
        // v2.13.9 — Lazy-subtitles row.  Launches carry no sub URL any
        // more; offer an on-demand fetch until it has been used.
        if (!lazySubsFetched && canFetchLazySubs()) {
            text.add(
                TrackOption(
                    id = LAZY_SUBS_ID,
                    label = if (lazySubsLoading) "Finding subtitles…"
                            else "Find subtitles (English)",
                    selected = false,
                )
            )
        }
        subtitleTracksFlow.value = text
    }

    private fun canFetchLazySubs(): Boolean {
        val cw = intent.getStringExtra(VlcPlayerActivity.EXTRA_CW_ID)?.trim().orEmpty()
        return cw.isNotBlank() && readBackendBase().isNotBlank()
    }

    /** v2.13.9 — Download the English subtitle from the backend and
     *  attach it to the CURRENT media item at the current position.
     *  Runs only when the user picks "Find subtitles" in the picker —
     *  playback start is never blocked on subtitle lookups again. */
    private fun fetchAndAttachLazySubs() {
        if (lazySubsFetched || lazySubsLoading) return
        val cw = intent.getStringExtra(VlcPlayerActivity.EXTRA_CW_ID)?.trim().orEmpty()
        val backendBase = readBackendBase()
        if (cw.isBlank() || backendBase.isBlank()) return
        val typeSlug = if (cw.contains(":")) "series" else "movie"
        lazySubsLoading = true
        refreshTracksUi()
        lifecycleScope.launch {
            val subUrl = withContext(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val enc = java.net.URLEncoder.encode(cw, "UTF-8")
                    val arr = httpGetJson("$backendBase/api/subtitles/$typeSlug/$enc")
                        ?.optJSONArray("subtitles")
                    var found = ""
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            if (o.optString("lang", "").startsWith("en", ignoreCase = true)) {
                                found = o.optString("url", "")
                                if (found.isNotBlank()) break
                            }
                        }
                    }
                    found
                } catch (e: Exception) {
                    Log.w(TAG, "lazy subs fetch failed", e)
                    ""
                }
            }
            lazySubsLoading = false
            if (subUrl.isBlank()) {
                lazySubsFetched = true   // don't offer again
                refreshTracksUi()
                errorMessageFlow.value = "No English subtitles found for this title."
                return@launch
            }
            // v2.16.40 — VLC engine: attach as a slave track (native
            // SRT/VTT support), no media re-prepare needed.
            // v2.16.42 — MPV: same idea via `sub-add`.
            if (useVlc) {
                lazySubsFetched = true
                vlcEngine?.addSubtitleSlave(subUrl)
                lifecycleScope.launch {
                    delay(2_500)
                    refreshVlcTracks()
                }
                return@launch
            }
            if (useMpv) {
                lazySubsFetched = true
                mpvEngine?.addSubtitleSlave(subUrl)
                lifecycleScope.launch {
                    delay(2_500)
                    refreshMpvTracks()
                }
                return@launch
            }
            try {
                val pos = player.currentPosition.coerceAtLeast(0L)
                val current = player.currentMediaItem ?: return@launch
                val subCfg = MediaItem.SubtitleConfiguration
                    .Builder(android.net.Uri.parse(subUrl))
                    .setMimeType(guessSubMime(subUrl))
                    .setLanguage("en")
                    .setLabel("English (downloaded)")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                val newItem = current.buildUpon()
                    .setSubtitleConfigurations(listOf(subCfg))
                    .build()
                lazySubsFetched = true
                player.setMediaItem(newItem, pos)
                player.prepare()
                player.playWhenReady = true
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage("en")
                    .build()
            } catch (e: Exception) {
                Log.e(TAG, "lazy subs attach failed", e)
                errorMessageFlow.value = "Could not attach subtitles."
            }
        }
    }

    private fun guessSubMime(u: String): String = when {
        u.contains(".vtt", ignoreCase = true) ->
            androidx.media3.common.MimeTypes.TEXT_VTT
        u.contains(".ass", ignoreCase = true) ||
            u.contains(".ssa", ignoreCase = true) ->
            androidx.media3.common.MimeTypes.TEXT_SSA
        else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
    }

    /** Pick a track from the picker.  Pass "off" for subtitles to disable. */
    private fun selectTrack(trackType: Int, id: String) {
        // v2.13.9 — "Find subtitles" pseudo-row → lazy fetch+attach.
        if (trackType == C.TRACK_TYPE_TEXT && id == LAZY_SUBS_ID) {
            setSubsOffPermanent(false)  // turning subs ON clears the permanent-off
            fetchAndAttachLazySubs()
            return
        }
        // Subtitles OFF — "off" = just this once, "off_permanent" =
        // stay off on every stream/episode until the user turns them
        // back on (v1.1.0 user request).
        if (trackType == C.TRACK_TYPE_TEXT && (id == "off" || id == "off_permanent")) {
            if (id == "off_permanent") setSubsOffPermanent(true)
            if (useVlc) { vlcEngine?.disableSubtitles(); refreshVlcTracks(); return }
            if (useMpv) { mpvEngine?.disableSubtitles(); refreshMpvTracks(); return }
            try {
                player.trackSelectionParameters = player.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            } catch (e: Exception) { Log.w(TAG, "subtitle off failed", e) }
            return
        }
        // Any explicit subtitle pick turns subtitles ON → clear the
        // permanent-off flag so the choice sticks.
        if (trackType == C.TRACK_TYPE_TEXT) setSubsOffPermanent(false)
        // v2.16.40 — VLC engine track selection.
        // v2.16.42 — MPV routes via "mpv|<id>" prefix.
        if (useVlc) {
            val eng = vlcEngine ?: return
            val vid = id.removePrefix("vlc|").toIntOrNull() ?: return
            if (trackType == C.TRACK_TYPE_AUDIO) eng.selectAudioTrack(vid)
            else eng.selectSpuTrack(vid)
            refreshVlcTracks()
            return
        }
        if (useMpv) {
            val eng = mpvEngine ?: return
            val vid = id.removePrefix("mpv|").toIntOrNull() ?: return
            if (trackType == C.TRACK_TYPE_AUDIO) eng.selectAudioTrack(vid)
            else eng.selectSpuTrack(vid)
            refreshMpvTracks()
            return
        }
        try {
            val (_, groupId, indexStr) = id.split("|", limit = 3)
            val idx = indexStr.toInt()
            val targetGroup = player.currentTracks.groups
                .firstOrNull { it.type == trackType && it.mediaTrackGroup.id == groupId }
                ?: return
            val override = androidx.media3.common.TrackSelectionOverride(
                targetGroup.mediaTrackGroup,
                listOf(idx),
            )
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(trackType, false)
                .setOverrideForType(override)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "selectTrack failed for $id", e)
        }
    }

    /** TrueHD / DTS-HD as the main track → switch once per file to the same-language
     *  Dolby Digital Plus / Dolby Digital track (box hardware decodes it; starts like ON NOW Direct). */
    private var lightAudioCheckedFor: String? = null
    private fun preferLightAudio(tracks: androidx.media3.common.Tracks) {
        val mid = player.currentMediaItem?.mediaId ?: return
        if (lightAudioCheckedFor == mid) return
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val sel = audio.firstOrNull { it.isSelected } ?: return
        val selFmt = (0 until sel.length).firstOrNull { sel.isTrackSelected(it) }?.let { sel.getTrackFormat(it) } ?: return
        lightAudioCheckedFor = mid
        val heavy = setOf(androidx.media3.common.MimeTypes.AUDIO_TRUEHD, androidx.media3.common.MimeTypes.AUDIO_DTS_HD)
        if (selFmt.sampleMimeType !in heavy) return
        val order = listOf(
            androidx.media3.common.MimeTypes.AUDIO_E_AC3_JOC, androidx.media3.common.MimeTypes.AUDIO_E_AC3,
            androidx.media3.common.MimeTypes.AUDIO_AC3, androidx.media3.common.MimeTypes.AUDIO_DTS,
            androidx.media3.common.MimeTypes.AUDIO_AAC,
        )
        var best: Pair<androidx.media3.common.Tracks.Group, Int>? = null
        var bestRank = Int.MAX_VALUE
        for (g in audio) for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val r = order.indexOf(f.sampleMimeType)
            if (r < 0) continue
            val rank = r + if (selFmt.language == null || f.language == null || f.language == selFmt.language) 0 else 10
            if (rank < bestRank) { bestRank = rank; best = g to i }
        }
        val (g, i) = best ?: return
        Log.i(TAG, "audio: ${selFmt.sampleMimeType} → ${g.getTrackFormat(i).sampleMimeType} for a hardware-decoded start")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, listOf(i)))
            .build()
    }

    private fun subsOffPermanent(): Boolean =
        getSharedPreferences("onnowtv_prefs", MODE_PRIVATE)
            .getBoolean("subs_off_permanent", false)

    private fun setSubsOffPermanent(on: Boolean) {
        getSharedPreferences("onnowtv_prefs", MODE_PRIVATE)
            .edit().putBoolean("subs_off_permanent", on).apply()
    }

    /** Switch to one of the alternate streams parsed at startup. */
    private fun switchStream(idx: Int, userInitiated: Boolean = true) {
        if (idx !in altStreams.indices) return
        val entry = altStreams[idx]
        val resumePos = pbPositionMs().coerceAtLeast(0L)
        // Leaving ON NOW Direct on its own: the customer's one line is most likely busy with Live TV on another screen.
        if (!userInitiated) altStreams.getOrNull(currentStreamIdx)?.let { cur ->
            if (cur.label.contains("Direct", ignoreCase = true) || Regex("/(movie|series)/[^/]+/[^/]+/\\d+\\.").containsMatchIn(cur.url)) {
                android.widget.Toast.makeText(applicationContext, "Finding you the next best stream because your Live TV direct link is already in use. Won't be long.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        // v2.10.99 — If the picked stream is a magnet: URL (torrent),
        // ExoPlayer can't decode it (it has no bittorrent demuxer).
        // Hand the playback off to VlcPlayerActivity instead, with
        // the same metadata + the resume position so the user
        // doesn't lose their place.  We pass the FULL stream list +
        // updated idx so the in-player picker keeps working on the
        // VLC side.
        if (entry.url.startsWith("magnet:", ignoreCase = true)) {
            try {
                val streamsJson = intent.getStringExtra(VlcPlayerActivity.EXTRA_STREAMS_JSON)
                val handoff = android.content.Intent(this, VlcPlayerActivity::class.java).apply {
                    putExtra(VlcPlayerActivity.EXTRA_URL, entry.url)
                    putExtra(VlcPlayerActivity.EXTRA_TITLE, intent.getStringExtra(VlcPlayerActivity.EXTRA_TITLE))
                    putExtra(VlcPlayerActivity.EXTRA_SUB_URL, intent.getStringExtra(VlcPlayerActivity.EXTRA_SUB_URL))
                    putExtra(VlcPlayerActivity.EXTRA_POSTER, intent.getStringExtra(VlcPlayerActivity.EXTRA_POSTER))
                    putExtra(VlcPlayerActivity.EXTRA_BACKDROP, intent.getStringExtra(VlcPlayerActivity.EXTRA_BACKDROP))
                    putExtra(VlcPlayerActivity.EXTRA_SYNOPSIS, intent.getStringExtra(VlcPlayerActivity.EXTRA_SYNOPSIS))
                    putExtra(VlcPlayerActivity.EXTRA_YEAR, intent.getStringExtra(VlcPlayerActivity.EXTRA_YEAR))
                    putExtra(VlcPlayerActivity.EXTRA_RATING, intent.getStringExtra(VlcPlayerActivity.EXTRA_RATING))
                    putExtra(VlcPlayerActivity.EXTRA_RUNTIME, intent.getStringExtra(VlcPlayerActivity.EXTRA_RUNTIME))
                    putExtra(VlcPlayerActivity.EXTRA_GENRES, intent.getStringExtra(VlcPlayerActivity.EXTRA_GENRES))
                    putExtra(VlcPlayerActivity.EXTRA_TYPE, intent.getStringExtra(VlcPlayerActivity.EXTRA_TYPE))
                    putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, resumePos)
                    putExtra(VlcPlayerActivity.EXTRA_CW_ID, intent.getStringExtra(VlcPlayerActivity.EXTRA_CW_ID))
                    putExtra(VlcPlayerActivity.EXTRA_STREAMS_JSON, streamsJson)
                    putExtra(VlcPlayerActivity.EXTRA_CURRENT_STREAM_IDX, idx)
                }
                startActivity(handoff)
                finish()
                return
            } catch (e: Exception) {
                Log.e(TAG, "magnet handoff to VlcPlayer failed", e)
                errorMessageFlow.value = "Could not switch to torrent stream"
                return
            }
        }
        currentStreamIdx = idx
        streamUrl = entry.url
        errorBeforeReady = false
        streamsFlow.value = altStreams.mapIndexed { i, s ->
            StreamOption(
                idx         = i,
                label       = s.label,
                selected    = i == idx,
                addonSource = s.addonSource,
                quality     = s.quality,
                pmCached    = s.pmCached,
                isEnglish   = s.isEnglish,
                sizeChip    = s.sizeChip,
                seeds       = s.seeds,
            )
        }
        try {
            // v2.13.8 — clear any stale "stream isn't loading" banner
            // the moment a new pick starts loading.
            errorMessageFlow.value = null
            if (userInitiated) errorAdvanceCount = 0
            if (useVlc) {
                isLoadingFlow.value = true
                vlcEngine?.setMedia(entry.url, resumePos)
            } else if (useMpv) {
                isLoadingFlow.value = true
                mpvEngine?.setMedia(entry.url, resumePos)
            } else {
                val item = MediaItem.Builder()
                    .setUri(entry.url)
                    .setMediaId(entry.url)
                    .build()
                player.setMediaItem(item, resumePos)
                player.prepare()
                player.playWhenReady = true
            }
            // v2.13.8 — USER PICKS ARE SACRED.  The old watchdog gave
            // EVERY stream (including explicit user picks) 10 s to
            // reach READY, then silently auto-advanced to the NEXT
            // list entry — so a slow-but-working pick appeared to
            // "not load the link I chose" while a different stream
            // started playing.  Explicit picks now get 25 s and NEVER
            // auto-advance; only the automatic cascade (initial load /
            // watchdog fallback) keeps walking forward.
            if (userInitiated) {
                armBufferStallWatchdog(
                    timeoutMs = USER_PICK_STALL_TIMEOUT_MS,
                    autoAdvance = false,
                )
            } else if (altStreams.size > 1) {
                armBufferStallWatchdog()
            }
        } catch (e: Exception) {
            Log.e(TAG, "switchStream failed", e)
            errorMessageFlow.value = "Could not switch stream"
        }
    }

    companion object {
        private const val TAG = "VesperExo"
        // v2.7.66 — request code for the mic permission prompt that
        // pops the first time a Watch Together party opens the player.
        private const val REQ_RECORD_AUDIO = 7411
        const val PREF_KEY_USE_EXO = "use_exoplayer_backend"
        // v2.7.87 — Explicit-opt-out flag.  Set to true ONLY when the
        // user taps "LibVLC" in Settings AFTER v2.7.87 ships.  This
        // lets us ignore any stale `use_exoplayer_backend=false` value
        // left behind by older builds (which is why some users were
        // stuck on LibVLC even after the v2.7.86 migration ran).
        const val PREF_KEY_EXPLICIT_LIBVLC = "explicit_libvlc_v2_7_87"
        // v2.16.40 — Per-launch engine override ("exo" | "vlc") used
        // by the engine-fallback restarts and the trailer path.
        const val EXTRA_FORCE_ENGINE = "force_engine"
        const val EXTRA_RESTART_HOPS = "restart_hops"

        /** v2.16.40 — LibVLC is the MAIN engine again (user demand),
         *  rendered inside THIS activity with the identical Compose
         *  overlay.  Default is VLC; the Settings → Player Backend
         *  toggle writes PREF_KEY_USE_EXO=true to flip to ExoPlayer. */
        fun useVlcEngine(ctx: android.content.Context): Boolean {
            return !ctx.getSharedPreferences(
                "vesper_player", android.content.Context.MODE_PRIVATE
            ).getBoolean(PREF_KEY_USE_EXO, false)
        }

        @Suppress("unused")
        /** Xtream-style VOD link: `…/movie/<user>/<pass>/<id>.<ext>`. */
        fun isXtreamVodUrl(url: String): Boolean =
            Regex("""^https?://[^/]+/(movie|series)/[^/]+/[^/]+/\d+\.[A-Za-z0-9]+(\?.*)?$""").matches(url)

        fun shouldUseExoPlayer(ctx: android.content.Context): Boolean {
            // v2.7.88 — UNCONDITIONAL ExoPlayer.  User reports v2.7.87
            // still launches LibVLC on a clean install despite the
            // explicit-opt-out logic.  At this point we hard-code
            // ExoPlayer to prove the play path works.  When we
            // re-enable LibVLC as a user option in a future build,
            // we'll restore the pref check here.
            android.util.Log.i(
                "VesperExo",
                "shouldUseExoPlayer: returning true (v2.7.88 hard-coded)"
            )
            return true
        }
    }

    /* ─── v2.16.42 — MPV engine listener + track plumbing ────────── */

    override fun onMpvPlaying() {
        StartTrace.finish("playing")
        runOnUiThread {
            isLoadingFlow.value = false
            isPlayingFlow.value = true
            durationMsFlow.value = (mpvEngine?.durationMs() ?: 0L).coerceAtLeast(0L)
            firstReadyReachedForCurrentStream = true
            cancelBufferStallWatchdog()
            errorAdvanceJob?.cancel()
            errorAdvanceCount = 0
            errorMessageFlow.value = null
            if (isSwappingEpisodeFlow.value) isSwappingEpisodeFlow.value = false
            refreshMpvTracks()
        }
    }

    override fun onMpvPaused() {
        runOnUiThread { isPlayingFlow.value = false }
    }

    override fun onMpvBuffering(buffering: Boolean) {
        runOnUiThread { isLoadingFlow.value = buffering }
    }

    override fun onMpvEnded() {
        runOnUiThread {
            isPlayingFlow.value = false
            if (isSeriesEpisode) saveNextEpisodeIntent(autoplay = false)
            finish()
        }
    }

    override fun onMpvError() {
        runOnUiThread {
            Log.e(TAG, "MPV engine error (firstReady=$firstReadyReachedForCurrentStream)")
            if (!firstReadyReachedForCurrentStream) {
                if (altStreams.size > 1 && nextAdvanceIndexAfter(currentStreamIdx) != null) {
                    scheduleErrorAdvance()
                } else {
                    fallbackToOtherEngine(from = PlayerEngine.MPV)
                }
            } else {
                isLoadingFlow.value = false
                errorMessageFlow.value = "Playback error — open the stream picker to try another."
            }
        }
    }

    /** MPV also drives the display-refresh matcher. */
    override fun onMpvContentFps(fps: Float) {
        if (fps <= 0f) return
        runOnUiThread { applyPreferredDisplayModeForFps(fps) }
    }

    /** Populate the audio/subtitle picker flows from MPV's track list. */
    private fun refreshMpvTracks() {
        val eng = mpvEngine ?: return
        val curAudio = eng.currentAudioTrack()
        val curSpu = eng.currentSpuTrack()
        val audio = eng.audioTrackList().map { (id, name) ->
            TrackOption(id = "mpv|$id", label = name, selected = id == curAudio)
        }
        val text = eng.spuTrackList().map { (id, name) ->
            TrackOption(id = "mpv|$id", label = name, selected = id == curSpu)
        }.toMutableList()
        if (!lazySubsFetched && canFetchLazySubs()) {
            text.add(
                TrackOption(
                    id = LAZY_SUBS_ID,
                    label = if (lazySubsLoading) "Finding subtitles…"
                            else "Find subtitles (English)",
                    selected = false,
                )
            )
        }
        audioTracksFlow.value = audio
        subtitleTracksFlow.value = text
    }

    /** In-player settings-cog callback — pops the engine picker and
     *  switches the current playback to the chosen engine. */
    private fun onSettingsCog(engineToken: String) {
        val chosen = PlayerEngine.fromToken(engineToken)
        if (chosen == engine) return
        // Persist + relaunch — the surface + engine both need to be
        // recreated fresh, and Compose overlay state is preserved by
        // finish/startActivity(intent) with the same extras.
        PlayerEngine.write(this, chosen)
        val pos = pbPositionMs().coerceAtLeast(0L)
        val relaunch = Intent(intent)
        relaunch.setClass(this, ExoPlayerActivity::class.java)
        relaunch.putExtra(EXTRA_FORCE_ENGINE, chosen.token)
        relaunch.putExtra(VlcPlayerActivity.EXTRA_START_AT_MS, pos)
        Log.i(TAG, "onSettingsCog: switching engine ${engine.label} → ${chosen.label} @ ${pos}ms")
        restartSelf(relaunch, countHop = false)
        finish()
    }

    /** v2.16.45 — Route BACK press: if launch came from a Continue
     *  Watching row, save a nav intent so MainActivity re-enters the
     *  details page for this title (movie details for movies, series
     *  episode picker focused on the current episode for TV shows). */
    /** v2.16.48 — Apply the picked aspect ratio to the ACTIVE engine's
     *  video surface.  Idempotent; safe to call from the Aspect
     *  picker at any point during playback. */
    private fun onPickAspect(token: String) {
        currentAspectToken = token
        try {
            when (engine) {
                PlayerEngine.EXO, PlayerEngine.EXO_FFMPEG -> {
                    val pv = videoSurfaceRef as? androidx.media3.ui.PlayerView ?: return
                    pv.resizeMode = when (token) {
                        "fill"    -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        "zoom"    -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        "stretch" -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else      -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                }
                PlayerEngine.VLC -> {
                    // libVLC has no per-token API; drive the surface
                    // scale directly.  0f = auto-fit; positive = manual.
                    // Users of VesperVlcEngine can call the wrapper we
                    // expose here to route through mediaPlayer.
                    vlcEngine?.setSurfaceAspect(token)
                }
                PlayerEngine.MPV -> {
                    // MPV: video-unscaled=no (default), video-aspect-
                    // override / panscan for zoom.
                    val mp = mpvEngine ?: return
                    mp.setSurfaceAspect(token)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "onPickAspect failed", t)
        }
    }

    private fun onBackFromPlayer() {
        try {
            val cwId = intent.getStringExtra(VlcPlayerActivity.EXTRA_CW_ID)?.trim().orEmpty()
            val type = intent.getStringExtra(VlcPlayerActivity.EXTRA_TYPE)?.trim().orEmpty()
            if (cwId.isNotBlank()) {
                val sp = getSharedPreferences("onnowtv_back_to_details", MODE_PRIVATE)
                sp.edit()
                    .putString("cw_id", cwId)
                    .putString("type", type)
                    .putLong("ts", System.currentTimeMillis())
                    .apply()
                Log.i(TAG, "onBackFromPlayer: saved back-to-details ($type, $cwId)")
            }
        } catch (_: Throwable) {}
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }
}
