package tv.vesper.app.movies

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

/** Phone remote: the TV serves a small page on the home network; scan the QR code to search, open, play and steer. */
object Phone {
    var url by mutableStateOf("")
    var connected by mutableStateOf(false)
    /** Set while a profile is waiting for a photo from the phone; gets the picture as a data URL. */
    @Volatile var onPhoto: ((String) -> Unit)? = null
    private var server: Srv? = null
    private var port = 0
    @Volatile private var lastSeen = 0L
    private lateinit var app: Context
    private val keys = mapOf("up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN, "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "back" to KeyEvent.KEYCODE_BACK, "play" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "ff" to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, "rw" to KeyEvent.KEYCODE_MEDIA_REWIND)

    private fun ip(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    fun start(ctx: Context) {
        app = ctx.applicationContext
        if (server != null) return
        for (p in 8785..8795) { try { server = Srv(p).also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }; port = p; break } catch (_: Exception) { server = null } }
        MainScope().launch { while (true) { url = if (server == null) "" else ip()?.let { "http://$it:$port/" } ?: ""; connected = System.currentTimeMillis() - lastSeen < 8000; delay(2500) } }
    }

    private fun json(o: Any) = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json", o.toString()).also { it.addHeader("Cache-Control", "no-store") }
    private fun one(t: Title) = JSONObject().put("id", t.id).put("type", t.type).put("name", t.name).put("poster", t.poster).put("backdrop", t.backdrop).put("year", t.year).put("tmdb", t.tmdb)
    private fun brief(l: List<Title>) = JSONArray().apply { l.take(60).forEach { put(one(it)) } }
    private fun titleOf(q: Map<String, String>) = Title(q["id"].orEmpty(), q["type"] ?: "movie", q["name"].orEmpty(), q["poster"].orEmpty(), q["backdrop"].orEmpty(), q["year"].orEmpty(), tmdb = q["tmdb"].orEmpty())
    private fun <T> ui(block: () -> T): T = runBlocking(Dispatchers.Main) { block() }
    private fun vol(): Int = runCatching { val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager; val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC); if (max <= 0) 0 else am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / max }.getOrDefault(0)
    private val ok get() = json(JSONObject().put("ok", true))

    private class Srv(p: Int) : NanoHTTPD(p) {
        override fun serve(s: IHTTPSession): Response {
            lastSeen = System.currentTimeMillis()
            val q = s.parms
            return try {
                when (s.uri) {
                    "/photo" -> if (s.method == Method.POST) {
                        val files = HashMap<String, String>(); s.parseBody(files)
                        val body = files["postData"].orEmpty()
                        val take = onPhoto
                        if (take == null || !body.startsWith("data:image/jpeg;base64,") || body.length > 400_000) json(JSONObject().put("ok", false))
                        else { ui { take(body) }; ok }
                    } else newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PHOTO_PAGE).also { it.addHeader("Cache-Control", "no-store") }
                    "/search" -> json(brief(runBlocking { Catalog.search(q["q"].orEmpty()) }))
                    "/trending" -> json(brief(runBlocking { Catalog.trending() }))
                    "/catalog" -> json(brief(runBlocking { Catalog.catalog(q["type"] ?: "movie", q["id"] ?: "top", q["genre"].orEmpty()) }))
                    "/home" -> json(ui {
                        JSONObject().put("profile", Store.profile?.name ?: "")
                            .put("cw", JSONArray().apply { Store.cw.forEach { e -> put(one(Title(e.imdb, e.type, e.title, e.poster, e.backdrop)).put("label", e.label).put("progress", e.progress.toDouble())) } })
                            .put("mylist", brief(Store.myList.toList()))
                            .put("shelves", JSONArray().apply { SHELVES.forEach { put(JSONObject().put("title", it.title).put("kicker", it.kicker).put("type", it.type).put("id", it.id)) } })
                    })
                    "/meta" -> {
                        val t = titleOf(q)
                        val m = runBlocking { Catalog.meta(t.type, Catalog.imdbFor(t)) }
                        json(ui {
                            one(m.t).put("rating", m.t.rating).put("synopsis", m.t.synopsis).put("runtime", m.runtime).put("genres", m.genres.take(2).joinToString(", "))
                                .put("saved", Store.inList(m.t.id) || Store.inList(t.id)).put("resume", Store.resumeFor(m.t.id)?.id ?: "")
                                .put("episodes", JSONArray().apply { m.episodes.forEach { e -> put(JSONObject().put("id", e.id).put("season", e.season).put("number", e.number).put("name", e.name).put("thumb", e.thumb)) } })
                        })
                    }
                    "/list" -> { val t = titleOf(q); json(ui { Store.toggleList(t); JSONObject().put("saved", Store.inList(t.id)) }) }
                    "/tab" -> { val id = q["id"].orEmpty(); if (TABS.any { it.id == id }) { sendKeyIfPlaying(); ui { Nav.launch = null; Nav.tab(id) } }; ok }
                    "/open" -> { val t = titleOf(q); ui { Nav.open(t) }; ok }
                    "/play" -> {
                        val t = titleOf(q); val epId = q["ep"].orEmpty()
                        MainScope().launch {
                            val m = runCatching { Catalog.meta(t.type, Catalog.imdbFor(t)) }.getOrNull() ?: run { Nav.message = "Couldn't open ${t.name} right now"; return@launch }
                            val ep = if (m.t.type != "series") null else m.episodes.firstOrNull { it.id == epId } ?: Store.resumeFor(m.t.id)?.let { r -> m.episodes.firstOrNull { it.id == r.id } } ?: m.episodes.firstOrNull()
                            Player.play(app, m, ep, replace = true)
                        }
                        ok
                    }
                    "/key" -> { keys[q["k"]]?.let { code -> Thread { runCatching { android.app.Instrumentation().sendKeyDownUpSync(code) } }.start() }; ok }
                    "/state" -> json(ui {
                        val l = Nav.launch; val pl = tv.vesper.app.PlayerLink; val on = pl.active && Player.playing
                        JSONObject().put("title", l?.title ?: "").put("loading", !on || !pl.started).put("kind", l?.type ?: "movie").put("poster", l?.poster ?: "").put("backdrop", l?.backdrop ?: "").put("facts", l?.facts ?: "").put("synopsis", l?.synopsis ?: "")
                            .put("player", on).put("playing", on && pl.playing).put("pos", if (on) pl.positionMs else 0).put("dur", if (on) pl.durationMs else 0).put("ahead", if (on) pl.aheadMs / 1000 else 0)
                            .put("streams", if (on) pl.streams.size else 0).put("source", if (on) pl.streams.firstOrNull { it.selected }?.let { it.addonSource.ifEmpty { it.label.take(30) } } ?: "" else "")
                            .put("vol", vol())
                    })
                    "/streams" -> json(ui { JSONArray().apply { tv.vesper.app.PlayerLink.streams.forEach { o -> put(JSONObject().put("i", o.idx).put("label", o.label.lineSequence().firstOrNull().orEmpty().take(90)).put("source", o.addonSource).put("quality", o.quality).put("size", o.sizeChip).put("on", o.selected).put("eng", o.isEnglish).put("cached", o.pmCached)) } } })
                    "/stream" -> { val i = q["i"]?.toIntOrNull(); ui { if (i != null) tv.vesper.app.PlayerLink.pick?.invoke(i) }; ok }
                    "/seek" -> { ui { val pl = tv.vesper.app.PlayerLink; val to = q["ms"]?.toLongOrNull() ?: (pl.positionMs + (q["by"]?.toLongOrNull() ?: 0L)); pl.seekTo?.invoke(to.coerceIn(0L, (pl.durationMs - 2000).coerceAtLeast(0L))) }; ok }
                    "/toggle" -> { ui { tv.vesper.app.PlayerLink.playPause?.invoke() }; ok }
                    "/vol" -> {
                        val am = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                        runCatching { am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, when (q["d"]) { "1" -> android.media.AudioManager.ADJUST_RAISE; "-1" -> android.media.AudioManager.ADJUST_LOWER; else -> android.media.AudioManager.ADJUST_TOGGLE_MUTE }, android.media.AudioManager.FLAG_SHOW_UI) }
                        json(JSONObject().put("vol", vol()))
                    }
                    "/hubs" -> {
                        val art = runBlocking { runCatching { Tmdb.collectionArt() }.getOrDefault(emptyMap()) }
                        fun arr(l: List<Hub>) = JSONArray().apply { l.forEach { h -> put(JSONObject().put("kind", h.kind).put("slug", h.slug).put("name", h.name).put("region", h.region).put("moviesOnly", h.moviesOnly)
                            .put("fill", h.kind == "networks").put("logo", if (h.kind == "networks") "$BASE/networks/${h.slug}.webp" else art[h.slug]?.logo ?: "").put("invert", art[h.slug]?.treatment == "invert")) } }
                        json(JSONObject().put("networks", arr(NETWORKS)).put("studios", arr(STUDIOS)).put("sets", arr(BOX_SETS)))
                    }
                    "/hub" -> {
                        val h = Hub(q["kind"] ?: "networks", q["slug"].orEmpty(), "", q["region"] ?: "US")
                        val (items, pages) = runBlocking { Tmdb.brand(h, if (q["type"] == "movie") "movie" else "tv", q["page"]?.toIntOrNull() ?: 1) }
                        json(JSONObject().put("items", brief(items)).put("pages", pages))
                    }
                    else -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PHONE_PAGE).also { it.addHeader("Cache-Control", "no-store") }
                }
            } catch (e: Exception) { newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", JSONObject().put("error", e.message ?: "error").toString()) }
        }
    }

    /** Close the player first when the phone asks for another page. */
    private fun sendKeyIfPlaying() { if (Player.playing) runCatching { android.app.Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); Thread.sleep(350) } }
}
