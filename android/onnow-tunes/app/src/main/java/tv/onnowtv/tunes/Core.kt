package tv.onnowtv.tunes

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import org.json.JSONArray
import org.json.JSONObject

class TunesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Net.dir = cacheDir
        Store.init(this)
        Account.init(this)
        Playback.init(this)
        Usage.init(this)
    }
}

class UserList(val id: String, name: String, tracks: List<Track>) {
    var name by mutableStateOf(name)
    val tracks = mutableStateListOf<Track>().apply { addAll(tracks) }
}

/** Likes, the listener's own playlists and recently played. Kept on the device. */
object Store {
    private lateinit var ctx: Context
    val likes = mutableStateListOf<Track>()
    val recents = mutableStateListOf<Track>()
    val lists = mutableStateListOf<UserList>()
    val searches = mutableStateListOf<String>()
    private val prefs get() = ctx.getSharedPreferences("tunes", Context.MODE_PRIVATE)

    fun init(c: Context) {
        ctx = c.applicationContext
        skin = prefs.getInt("skin", 0)
        runCatching {
            likes.addAll(Track.list(JSONArray(prefs.getString("likes", "[]"))))
            recents.addAll(Track.list(JSONArray(prefs.getString("recents", "[]"))))
            JSONArray(prefs.getString("lists", "[]")).objs().forEach { lists += UserList(it.optString("id"), it.optString("name"), Track.list(it.optJSONArray("tracks"))) }
            JSONArray(prefs.getString("searches", "[]")).let { a -> (0 until a.length()).forEach { searches += a.getString(it) } }
        }
    }
    private fun arr(l: List<Track>) = JSONArray().apply { l.forEach { put(it.json()) } }
    fun save() {
        prefs.edit().putString("likes", arr(likes).toString()).putString("recents", arr(recents).toString())
            .putString("lists", JSONArray().apply { lists.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("tracks", arr(it.tracks))) } }.toString())
            .putString("searches", JSONArray(searches.toList()).toString()).apply()
    }
    /** Player look: 0 = CD under the cover, 1 = record player, 2 = cover only. */
    var skin by mutableIntStateOf(0)
    fun cycleSkin() { skin = (skin + 1) % 3; prefs.edit().putInt("skin", skin).apply(); Playback.message = "Player style: " + listOf("Spinning CD", "Record player", "Cover only")[skin] }
    /** A Join the Mix party that was running, kept so it can be picked up after the app was shut down. */
    fun mixSaved(): String = prefs.getString("mix", "").orEmpty()
    fun mixSave(s: String?) { prefs.edit().putString("mix", s.orEmpty()).apply() }
    fun liked(t: Track) = likes.any { it.id == t.id }
    fun toggleLike(t: Track) { if (!likes.removeAll { it.id == t.id }) likes.add(0, t); save() }
    fun played(t: Track) { recents.removeAll { it.id == t.id }; recents.add(0, t); while (recents.size > 40) recents.removeAt(recents.size - 1); save() }
    fun newList(name: String): UserList = UserList("u" + System.currentTimeMillis(), name.trim().ifEmpty { "My playlist" }, emptyList()).also { lists.add(0, it); save() }
    /** A playlist copied in from elsewhere. Importing the same one again refreshes it instead of making a second copy. */
    fun imported(id: String, name: String, tracks: List<Track>): UserList {
        val l = lists.firstOrNull { it.id == id }?.also { it.tracks.clear(); it.tracks.addAll(tracks) } ?: UserList(id, name, tracks).also { lists.add(0, it) }
        save(); return l
    }
    /** Adds the ones not already in the playlist; returns how many went in. */
    fun addAll(l: UserList, ts: List<Track>): Int { val have = l.tracks.map { it.id }.toHashSet(); val fresh = ts.filter { have.add(it.id) }; l.tracks.addAll(fresh); save(); return fresh.size }
    fun addTo(l: UserList, t: Track) { if (l.tracks.none { it.id == t.id }) l.tracks += t; save() }
    fun searched(q: String) { searches.remove(q); searches.add(0, q); while (searches.size > 8) searches.removeAt(searches.size - 1); save() }
}

/** The one player for the whole app. Songs are looked up (original recording) at the moment they start loading. */
object Playback {
    private lateinit var ctx: Context
    lateinit var player: ExoPlayer
    private lateinit var factory: DefaultMediaSourceFactory
    private lateinit var hlsFactory: androidx.media3.exoplayer.hls.HlsMediaSource.Factory

    val queue = mutableStateListOf<Track>()
    var index by mutableIntStateOf(-1)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(false)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(0)           // 0 off, 1 all, 2 one
    var hasVideo by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)  // shown as a toast by the shell
    var ended by mutableIntStateOf(0)             // bumps every time the queue finishes (karaoke party listens)
    private var fails = 0
    /** YouTube serves each song two ways. Whichever one this device can play is remembered; `alt` = songs being retried the other way. */
    private var hlsPref = false
    private val alt = HashSet<String>()
    private fun useHls(t: Track) = hlsPref != (t.id in alt)
    private val prefs get() = ctx.getSharedPreferences("tunes", Context.MODE_PRIVATE)
    private fun videoOnlyFor(t: Track?) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, t?.kind != "karaoke").build() }
    val current: Track? get() = queue.getOrNull(index)

    private fun uri(t: Track, part: String = "a"): Uri = Uri.Builder().scheme("tunes").authority(t.kind)
        .appendQueryParameter("a", t.artist).appendQueryParameter("t", t.title).appendQueryParameter("d", t.duration.toString()).appendQueryParameter("p", part).build()

    private fun resolve(spec: DataSpec): DataSpec {
        val u = spec.uri
        if (u.scheme != "tunes") return spec
        val karaoke = u.authority == "karaoke"
        val f = Resolver.resolve(u.getQueryParameter("a") ?: "", u.getQueryParameter("t") ?: "", u.getQueryParameter("d")?.toIntOrNull() ?: 0, karaoke)
        val url = when (u.getQueryParameter("p")) {
            "v" -> f.videoUrl ?: throw java.io.IOException("No karaoke video")
            "h" -> f.hls ?: throw java.io.IOException("No stream list")
            else -> f.url ?: throw java.io.IOException("No audio address")
        }
        return spec.withUri(Uri.parse(url))
    }

    fun init(c: Context) {
        ctx = c.applicationContext
        hlsPref = prefs.getBoolean("hls", false)
        val http = OkHttpDataSource.Factory(Net.http).setUserAgent(Net.UA)
        val resolving = ResolvingDataSource.Factory(DefaultDataSource.Factory(ctx, http)) { resolve(it) }
        factory = DefaultMediaSourceFactory(ctx).setDataSourceFactory(resolving)
        hlsFactory = androidx.media3.exoplayer.hls.HlsMediaSource.Factory(resolving)
        player = ExoPlayer.Builder(ctx).setMediaSourceFactory(factory)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
                if (!isPlaying) return
                fails = 0
                val t = current ?: return
                if (t.id in alt) {   // the other way worked: use it from now on, including for the songs already lined up
                    hlsPref = !hlsPref; alt.clear(); prefs.edit().putBoolean("hls", hlsPref).apply()
                    val rest = queue.drop(index + 1)
                    if (rest.isNotEmpty()) { player.removeMediaItems(index + 1, queue.size); player.addMediaSources(rest.map { source(it) }) }
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) ended++
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                index = player.currentMediaItemIndex
                hasVideo = false
                videoOnlyFor(current)
                current?.let { if (it.kind != "karaoke") Store.played(it) }
                JoinMix.advanced()
                Dj.advanced()
            }
            override fun onVideoSizeChanged(v: VideoSize) { hasVideo = v.width > 0 }
            override fun onPlayerError(e: PlaybackException) {
                val t = current ?: return
                val why = generateSequence<Throwable>(e) { it.cause }.last().let { (it as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.let { h -> "error ${h.responseCode}" } ?: it.message } ?: "can't play"
                if ((t.kind == "song" || t.kind == "karaoke") && t.id !in alt) { alt += t.id; swap(index, t); return }
                fails++
                Resolver.forget(t.artist, t.title)
                if (t.kind == "karaoke") { message = "No karaoke version for \"${t.title}\" — playing the original with lyrics"; swap(index, t.copy(kind = "song")); return }
                message = when (t.kind) { "radio" -> "${t.title} is off air right now"; "episode" -> "This episode can't be played"; else -> "Couldn't play \"${t.title}\" ($why)" }
                if (fails < 3 && player.hasNextMediaItem()) { player.seekToNextMediaItem(); player.prepare(); player.play() } else if (fails == 1 && t.kind == "song") { player.prepare(); player.play() }
            }
        })
    }

    private fun source(t: Track): MediaSource {
        val meta = MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album).setArtworkUri(t.cover.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }).build()
        val direct = t.kind == "radio" || t.kind == "episode"
        val item = MediaItem.Builder().setMediaId(t.id).setUri(if (direct) Uri.parse(t.url) else uri(t)).setMediaMetadata(meta).build()
        if (!direct && useHls(t)) return hlsFactory.createMediaSource(MediaItem.Builder().setMediaId(t.id).setUri(uri(t, "h")).setMediaMetadata(meta).build())
        if (t.kind != "karaoke") return factory.createMediaSource(item)
        val video = factory.createMediaSource(MediaItem.Builder().setMediaId(t.id + "v").setUri(uri(t, "v")).setMediaMetadata(meta).build())
        return MergingMediaSource(true, factory.createMediaSource(item), video)
    }

    private fun swap(i: Int, t: Track) {
        queue[i] = t
        player.removeMediaItem(i); player.addMediaSource(i, source(t))
        player.seekTo(i, 0); player.prepare(); player.play()
    }

    fun play(list: List<Track>, start: Int = 0, dj: Boolean = false, force: Boolean = false) {
        if (list.isEmpty()) return
        if (!force && JoinMix.blocked { play(list, start, dj) }) return
        JoinMix.pending = 0
        Dj.active = dj
        fails = 0; alt.clear()
        queue.clear(); queue.addAll(list)
        index = start.coerceIn(0, list.size - 1)
        player.shuffleModeEnabled = shuffle
        player.setMediaSources(list.map { source(it) }, index, 0)
        videoOnlyFor(current)
        player.prepare(); player.play()
        current?.let { if (it.kind != "karaoke") Store.played(it) }
        runCatching { ctx.startService(Intent(ctx, PlaybackService::class.java)) }
    }
    fun shuffled(list: List<Track>) { if (list.isNotEmpty()) play(list.shuffled()) }
    fun toggle() { if (player.playbackState == Player.STATE_IDLE) player.prepare(); if (player.isPlaying) player.pause() else player.play() }
    fun next() { if (JoinMix.blocked { next() }) return; if (player.hasNextMediaItem()) player.seekToNextMediaItem() }
    fun prev() { if (JoinMix.blocked { prev() }) return; if (player.currentPosition > 4000 || !player.hasPreviousMediaItem()) player.seekTo(0) else player.seekToPreviousMediaItem() }
    /** Straight to the song before this one (a swipe), without first restarting the current song. */
    fun back() { if (JoinMix.blocked { back() }) return; if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekTo(0) }
    fun jump(i: Int) { if (JoinMix.blocked { jump(i) }) return; if (i in queue.indices) { player.seekTo(i, 0); player.play() } }
    fun playNext(t: Track) {
        if (JoinMix.blocked { playNext(t) }) return
        if (queue.isEmpty()) { play(listOf(t)); return }
        queue.add(index + 1, t); player.addMediaSource(index + 1, source(t)); message = "Playing next: ${t.title}"
    }
    fun toggleShuffle() { if (JoinMix.blocked { toggleShuffle() }) return; shuffle = !shuffle; player.shuffleModeEnabled = shuffle }
    fun cycleRepeat() { if (JoinMix.blocked { cycleRepeat() }) return; repeat = (repeat + 1) % 3; player.repeatMode = when (repeat) { 1 -> Player.REPEAT_MODE_ALL; 2 -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
    fun add(list: List<Track>) { queue.addAll(list); player.addMediaSources(list.map { source(it) }) }
    /** Moving about inside a song; while a mix is on that is the host's call (dragging to the end is a skip). */
    fun seek(ms: Long) { if (JoinMix.blocked { seek(ms) }) return; player.seekTo(ms) }
    /** Puts a song into the line at `i` without saying so. */
    fun slip(i: Int, t: Track) { val at = i.coerceIn(0, queue.size); queue.add(at, t); player.addMediaSource(at, source(t)) }
    fun drop(i: Int) { if (i in queue.indices && i != index) { queue.removeAt(i); player.removeMediaItem(i) } }
    fun stop() { JoinMix.end(); Dj.active = false; player.stop(); player.clearMediaItems(); queue.clear(); index = -1 }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        // Headset and notification buttons can't skip or scrub while a mix is on.
        val guarded = object : androidx.media3.common.ForwardingPlayer(Playback.player) {
            override fun seekToNext() { if (!JoinMix.on) super.seekToNext() }
            override fun seekToNextMediaItem() { if (!JoinMix.on) super.seekToNextMediaItem() }
            override fun seekToPrevious() { if (!JoinMix.on) super.seekToPrevious() }
            override fun seekToPreviousMediaItem() { if (!JoinMix.on) super.seekToPreviousMediaItem() }
            override fun seekTo(positionMs: Long) { if (!JoinMix.on) super.seekTo(positionMs) }
            override fun seekTo(mediaItemIndex: Int, positionMs: Long) { if (!JoinMix.on) super.seekTo(mediaItemIndex, positionMs) }
        }
        session = MediaSession.Builder(this, guarded).build().also { addSession(it) }
    }
    override fun onGetSession(info: MediaSession.ControllerInfo) = session
    override fun onTaskRemoved(rootIntent: Intent?) { if (!Playback.player.isPlaying) stopSelf() }
    override fun onDestroy() { session?.release(); session = null; super.onDestroy() }
}
