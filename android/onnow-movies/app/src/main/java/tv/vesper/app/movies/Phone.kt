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
    private fun brief(l: List<Title>) = JSONArray().apply { l.take(40).forEach { put(JSONObject().put("id", it.id).put("type", it.type).put("name", it.name).put("poster", it.poster).put("backdrop", it.backdrop).put("year", it.year).put("tmdb", it.tmdb)) } }
    private fun titleOf(q: Map<String, String>) = Title(q["id"].orEmpty(), q["type"] ?: "movie", q["name"].orEmpty(), q["poster"].orEmpty(), q["backdrop"].orEmpty(), q["year"].orEmpty(), tmdb = q["tmdb"].orEmpty())

    private class Srv(p: Int) : NanoHTTPD(p) {
        override fun serve(s: IHTTPSession): Response {
            lastSeen = System.currentTimeMillis()
            val q = s.parms
            return try {
                when (s.uri) {
                    "/search" -> json(brief(runBlocking { Catalog.search(q["q"].orEmpty()) }))
                    "/popular" -> json(brief(runBlocking { Catalog.trending() + Catalog.catalog(q["type"] ?: "movie", "top").take(30) }))
                    "/open" -> { val t = titleOf(q); MainScope().launch { Nav.open(t) }; json(JSONObject().put("ok", true)) }
                    "/play" -> {
                        val t = titleOf(q)
                        MainScope().launch {
                            Nav.open(t)
                            val m = runCatching { Catalog.meta(t.type, Catalog.imdbFor(t)) }.getOrNull() ?: return@launch
                            val ep = if (m.t.type == "series") Store.resumeFor(m.t.id)?.let { r -> m.episodes.firstOrNull { it.id == r.id } } ?: m.episodes.firstOrNull() else null
                            Player.play(app, m, ep)
                        }
                        json(JSONObject().put("ok", true))
                    }
                    "/key" -> { keys[q["k"]]?.let { code -> Thread { runCatching { android.app.Instrumentation().sendKeyDownUpSync(code) } }.start() }; json(JSONObject().put("ok", true)) }
                    "/state" -> json(runBlocking(Dispatchers.Main) { JSONObject().put("screen", (Nav.top as? Route.DetailR)?.t?.name ?: Nav.tab).put("finding", Nav.finding ?: "") })
                    else -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PAGE)
                }
            } catch (e: Exception) { newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", JSONObject().put("error", e.message ?: "error").toString()) }
        }
    }

    private val PAGE = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,viewport-fit=cover"><title>ON NOW Movies remote</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}body{margin:0;background:linear-gradient(180deg,#1A1440,#060914 40%);color:#fff;font:500 15px -apple-system,system-ui,sans-serif;min-height:100vh;padding:max(16px,env(safe-area-inset-top)) 16px 120px}
.k{font:600 10px ui-monospace,monospace;letter-spacing:2.4px;color:#9FE3FA;text-transform:uppercase}h1{font-size:26px;font-weight:800;margin:4px 0 14px;letter-spacing:-.8px}
input{width:100%;height:50px;border-radius:14px;border:1.5px solid rgba(159,227,250,.7);background:#10162C;color:#fff;font:600 16px system-ui;padding:0 16px;outline:none}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:12px;margin-top:16px}.c img{width:100%;aspect-ratio:2/3;object-fit:cover;border-radius:10px;background:#151B33;display:block}.c .n{font-weight:700;font-size:12.5px;margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.c .y{font-size:11px;color:rgba(255,255,255,.4)}
.btns{display:flex;gap:6px;margin-top:6px}.btns button{flex:1;height:30px;border-radius:15px;border:0;font:700 11.5px system-ui}.p{background:#DFF6FF;color:#07101C}.o{background:rgba(255,255,255,.1);color:#fff}
.pad{position:fixed;left:0;right:0;bottom:0;background:rgba(8,11,24,.96);border-top:1px solid rgba(255,255,255,.08);padding:10px 16px max(12px,env(safe-area-inset-bottom));display:grid;grid-template-columns:repeat(5,1fr);gap:8px}
.pad button{height:46px;border-radius:12px;border:1px solid rgba(255,255,255,.12);background:#151B33;color:#fff;font:700 13px system-ui}.pad .ok{background:linear-gradient(90deg,#5B4BE0,#8B7BFF);border:0}
.st{font-size:12px;color:rgba(255,255,255,.55);margin:8px 0 0}
</style></head><body>
<div class="k">ON NOW Movies · phone remote</div><h1>What do you want to watch?</h1>
<input id="q" placeholder="Search films and TV shows" enterkeyhint="search" autocomplete="off">
<div class="st" id="st"></div>
<div class="grid" id="g"></div>
<div class="pad">
<button data-k="back">Back</button><button data-k="up">▲</button><button data-k="rw">«</button><button data-k="play">⏯</button><button data-k="ff">»</button>
<button data-k="left">◀</button><button class="ok" data-k="ok">OK</button><button data-k="right">▶</button><button data-k="down">▼</button><button onclick="home()">Popular</button>
</div>
<script>
const g=document.getElementById('g'),q=document.getElementById('q'),st=document.getElementById('st');let tm;
const qs=o=>Object.entries(o).map(([k,v])=>k+'='+encodeURIComponent(v||'')).join('&');
function show(list){g.innerHTML='';list.forEach(t=>{const d=document.createElement('div');d.className='c';d.innerHTML='<img loading="lazy"><div class="n"></div><div class="y"></div><div class="btns"><button class="p">Play</button><button class="o">Open</button></div>';
d.querySelector('img').src=t.poster;d.querySelector('.n').textContent=t.name;d.querySelector('.y').textContent=[t.year,t.type==='series'?'Series':'Movie'].filter(Boolean).join(' · ');
const b=d.querySelectorAll('button');b[0].onclick=()=>{fetch('/play?'+qs(t));st.textContent='Starting '+t.name+' on the TV…'};b[1].onclick=()=>{fetch('/open?'+qs(t));st.textContent='Opened '+t.name+' on the TV'};g.appendChild(d)})}
function home(){fetch('/popular').then(r=>r.json()).then(show)}
q.oninput=()=>{clearTimeout(tm);tm=setTimeout(()=>{const v=q.value.trim();if(v.length<2)return home();fetch('/search?q='+encodeURIComponent(v)).then(r=>r.json()).then(show)},400)};
q.onkeydown=e=>{if(e.key==='Enter')q.blur()};
document.querySelectorAll('[data-k]').forEach(b=>b.onclick=()=>{fetch('/key?k='+b.dataset.k);navigator.vibrate&&navigator.vibrate(10)});
setInterval(()=>fetch('/state').then(r=>r.json()).then(s=>{if(s.finding)st.textContent='Finding the best source for '+s.finding+'…'}),3000);
home();
</script></body></html>"""
}
