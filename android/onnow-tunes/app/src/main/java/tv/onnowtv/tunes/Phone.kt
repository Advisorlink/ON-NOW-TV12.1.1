package tv.onnowtv.tunes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/** Phone controller: the TV serves a small web page on the home network; a phone that scans the code becomes the player and the song picker. */
object Phone {
    var url by mutableStateOf("")
    var connected by mutableStateOf(false)
    private var server: Srv? = null
    private var port = 0
    @Volatile private var lastSeen = 0L
    private val lists = ConcurrentHashMap<String, List<Track>>()
    @Volatile private var pods: List<Podcast> = emptyList()
    private fun folder(title: String, sub: String, cover: String, open: String) = JSONObject().put("title", title).put("artist", sub).put("cover", cover).put("open", open)
    private fun tracks(l: List<Track>): NanoHTTPD.Response { lists["cur"] = l; return json(brief(l)) }

    private fun ip(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    fun start(ctx: Context) {
        if (server != null) return
        for (p in 8765..8775) { try { server = Srv(p).also { it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }; port = p; break } catch (_: Exception) { server = null } }
        MainScope().launch { while (true) { url = if (server == null) "" else ip()?.let { "http://$it:$port/" } ?: ""; connected = System.currentTimeMillis() - lastSeen < 6000; delay(2500) } }
    }

    private fun json(o: Any) = NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.OK, "application/json", o.toString()).also { it.addHeader("Cache-Control", "no-store") }
    private fun brief(l: List<Track>) = JSONArray().apply { l.forEach { put(JSONObject().put("title", it.title).put("artist", it.artist).put("cover", it.cover)) } }

    private fun state(): JSONObject = runBlocking(Dispatchers.Main) {
        val t = Playback.current
        val o = JSONObject().put("on", t != null).put("playing", Playback.playing).put("buffering", Playback.buffering).put("shuffle", Playback.shuffle).put("repeat", Playback.repeat)
        if (t != null) {
            o.put("id", t.id).put("title", t.title).put("artist", t.artist).put("album", t.album).put("cover", t.cover).put("kind", t.kind).put("liked", Store.liked(t))
                .put("pos", Playback.player.currentPosition.coerceAtLeast(0)).put("dur", Playback.player.duration.coerceAtLeast(0))
            o.put("next", brief(if (JoinMix.on) emptyList() else Playback.queue.drop(Playback.index + 1).take(12))).put("index", Playback.index)
        }
        o
    }

    private class Srv(p: Int) : NanoHTTPD(p) {
        override fun serve(s: IHTTPSession): Response {
            lastSeen = System.currentTimeMillis()
            val q = s.parms
            return try {
                when (s.uri) {
                    "/" -> newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PAGE)
                    "/state" -> json(state())
                    "/cmd" -> {
                        runBlocking(Dispatchers.Main) {
                            when (q["a"].takeIf { !JoinMix.on || it == "toggle" || it == "like" }) {
                                "toggle" -> Playback.toggle(); "next" -> Playback.next(); "prev" -> Playback.prev(); "back" -> Playback.back()
                                "shuffle" -> Playback.toggleShuffle(); "repeat" -> Playback.cycleRepeat()
                                "seek" -> Playback.player.seekTo(q["v"]?.toLongOrNull() ?: 0)
                                "like" -> Playback.current?.let { Store.toggleLike(it) }
                                "jump" -> Playback.jump(Playback.index + 1 + (q["v"]?.toIntOrNull() ?: 0))
                                else -> Unit
                            }
                        }
                        json(state())
                    }
                    "/top" -> tracks(runBlocking { Deezer.playlist(Catalogue.heroMix.id.removePrefix("pl:")).second })
                    "/search" -> tracks(runBlocking { Deezer.searchTracks(q["q"].orEmpty(), 30) })
                    "/mix" -> tracks(runBlocking { Deezer.playlists(q["id"].orEmpty().replace('_', '+')) })
                    "/radio" -> tracks(runBlocking { Radio.country("AU") })
                    "/lists" -> json(runBlocking(Dispatchers.Main) { JSONArray().apply {
                        put(folder("Christmas Favourites", "All the favourites", "", "/mix?id=" + Catalogue.christmas[0].id.removePrefix("pl:").replace('+', '_')))
                        put(folder("Liked Songs", "${Store.likes.size} songs", Store.likes.firstOrNull()?.cover ?: "", "/list?id=liked"))
                        put(folder("Recently Played", "${Store.recents.size} songs", Store.recents.firstOrNull()?.cover ?: "", "/list?id=recents"))
                        Store.lists.forEach { put(folder(it.name, "${it.tracks.size} songs", it.tracks.firstOrNull()?.cover ?: "", "/list?id=" + it.id)) }
                        Catalogue.eras.forEach { put(folder(it.title, "Top 100", it.image, "/mix?id=" + it.mixes[0].id.removePrefix("pl:"))) }
                    } })
                    "/list" -> tracks(runBlocking(Dispatchers.Main) { when (val id = q["id"]) { "liked" -> Store.likes.toList(); "recents" -> Store.recents.toList(); else -> Store.lists.firstOrNull { it.id == id }?.tracks?.toList().orEmpty() } })
                    "/import" -> json(runCatching { runBlocking { Spotify.import(q["u"].orEmpty()) } }.fold({ JSONObject().put("ok", true).put("id", it.id).put("name", it.name).put("count", it.tracks.size) }, { JSONObject().put("ok", false).put("error", it.message ?: "Import failed. Try again.") }))
                    "/pods" -> { pods = runBlocking { Podcasts.top() }; json(JSONArray().apply { pods.forEachIndexed { i, p -> put(folder(p.title, p.author, p.cover, "/pod?i=$i")) } }) }
                    "/pod" -> tracks(pods.getOrNull(q["i"]?.toIntOrNull() ?: -1)?.let { runBlocking { Podcasts.episodes(it) } }.orEmpty())
                    "/play" -> { val l = lists["cur"].orEmpty(); val i = q["i"]?.toIntOrNull() ?: 0; if (i in l.indices) runBlocking(Dispatchers.Main) { playNow(l, i) }; json(JSONObject().put("ok", i in l.indices)) }
                    "/lyrics" -> { val t = runBlocking(Dispatchers.Main) { Playback.current }; val l = if (t == null || t.kind != "song") emptyList() else runBlocking { Lyrics.get(t) }; json(JSONArray().apply { l.forEach { put(JSONObject().put("ms", it.ms).put("text", it.text)) } }) }
                    else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found")
                }
            } catch (e: Exception) { newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", JSONObject().put("error", e.message ?: "failed").toString()) }
        }
    }

    private val PAGE = """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover"><meta name="theme-color" content="#060914"><title>ON NOW Tunes</title>
<style>
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}
html,body{height:100%;background:#060914;color:#fff;font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;overflow:hidden}
.v{position:fixed;inset:0;display:none;flex-direction:column}.v.on{display:flex}
#bg{position:fixed;inset:-60px;background:center/cover;filter:blur(50px) brightness(.45);transition:background-image .6s}
.top{display:flex;align-items:center;padding:14px 16px;gap:12px}.brand{flex:1;text-align:center;font-size:11px;letter-spacing:3px;color:#9FE3FA;font-weight:700}
.ib{width:42px;height:42px;border-radius:50%;border:1px solid rgba(255,255,255,.16);background:rgba(255,255,255,.07);color:#fff;display:grid;place-items:center}
.ib svg{width:20px;height:20px;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}
#pl{position:relative;padding:0 24px 24px}
#art{width:min(78vw,46vh);aspect-ratio:1;border-radius:16px;margin:8px auto 0;background:#151B33 center/cover;box-shadow:0 24px 60px rgba(0,0,0,.6);border:1px solid rgba(255,255,255,.16)}
#lyr{display:none;flex:1;overflow-y:auto;margin-top:8px;font-size:21px;font-weight:800;line-height:1.3}#lyr p{padding:8px 0;color:rgba(255,255,255,.4)}#lyr p.a{color:#DFF6FF}
.meta{margin-top:22px;display:flex;align-items:center;gap:12px}.meta div{flex:1;min-width:0}
h1{font-size:25px;font-weight:800;letter-spacing:-.6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}h2{font-size:16px;font-weight:500;color:rgba(255,255,255,.72);margin-top:4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
input[type=range]{-webkit-appearance:none;appearance:none;width:100%;height:5px;border-radius:9px;background:rgba(255,255,255,.2);margin-top:22px;outline:none}
input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:16px;height:16px;border-radius:50%;background:#fff}
.tm{display:flex;justify-content:space-between;font-size:11px;color:rgba(255,255,255,.6);margin-top:8px;font-variant-numeric:tabular-nums}
.ctl{display:flex;justify-content:center;align-items:center;gap:18px;margin-top:16px}.ctl .ib{width:54px;height:54px}.ctl .big{width:74px;height:74px;background:#DFF6FF;color:#07101C;border:0}.ctl .big svg{width:30px;height:30px;fill:currentColor;stroke:none}
.ctl .sm{width:42px;height:42px}.act{color:#9FE3FA!important;border-color:#9FE3FA!important}
.chips{display:flex;gap:10px;justify-content:center;margin-top:20px}.chip{padding:10px 18px;border-radius:99px;border:1px solid rgba(255,255,255,.16);background:rgba(255,255,255,.07);font-size:13px;font-weight:700;color:#fff}.chip.on{background:#DFF6FF;color:#07101C}
#br{background:#060914}.sb{margin:0 16px 10px;display:flex;align-items:center;gap:10px;height:48px;border-radius:14px;background:#10162C;border:1.5px solid rgba(159,227,250,.6);padding:0 16px}
.sb input{flex:1;background:none;border:0;outline:none;color:#fff;font-size:16px;font-weight:600}
.hd{padding:6px 18px 8px;font-size:11px;letter-spacing:2.4px;color:#9FE3FA;font-weight:700;text-transform:uppercase}
#list{flex:1;overflow-y:auto;padding:0 10px 90px}.row{display:flex;align-items:center;gap:12px;padding:8px;border-radius:12px}.row:active{background:rgba(255,255,255,.1)}
.row img:not([src]){opacity:0}.row img{width:50px;height:50px;border-radius:8px;background:#151B33;object-fit:cover}.row b{display:block;font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.row span{font-size:12.5px;color:rgba(255,255,255,.6)}.row div{flex:1;min-width:0}
#mini{position:fixed;left:10px;right:10px;bottom:12px;display:none;align-items:center;gap:12px;padding:8px 12px;border-radius:14px;background:#151B33;border:1px solid rgba(159,227,250,.5)}
#mini img{width:42px;height:42px;border-radius:8px;object-fit:cover}#mini div{flex:1;min-width:0}#mini b{display:block;font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#mini span{font-size:11px;color:#9FE3FA;letter-spacing:1.5px}
.tabs{display:flex;gap:8px;padding:2px 16px 10px;overflow-x:auto}.tabs .chip{white-space:nowrap;padding:8px 14px}
#imp{display:none;margin:0 16px 10px}#imp .sb{margin:0;border-color:rgba(255,255,255,.2)}#imp button{border:0;border-radius:10px;background:#DFF6FF;color:#07101C;font-weight:800;font-size:13px;padding:9px 14px;margin-right:-8px}#imp p{font-size:12.5px;color:rgba(255,255,255,.65);padding:8px 4px 0;line-height:1.4}#imp p.er{color:#FF9B9B}
.empty{padding:40px 24px;text-align:center;color:rgba(255,255,255,.55);font-size:15px;line-height:1.5}
</style></head><body>
<div id="bg"></div>
<div class="v" id="pl">
 <div class="top"><button class="ib" id="toBr"><svg viewBox="0 0 24 24"><path d="M15 18l-6-6 6-6"/></svg></button><div class="brand">ON NOW TUNES</div><button class="ib" id="like"><svg viewBox="0 0 24 24"><path d="M20.8 4.6a5.5 5.5 0 0 0-7.8 0L12 5.7l-1-1.1a5.5 5.5 0 0 0-7.8 7.8l1 1.1L12 21l7.8-7.5 1-1.1a5.5 5.5 0 0 0 0-7.8z"/></svg></button></div>
 <div id="art"></div><div id="lyr"></div>
 <div class="meta"><div><h1 id="ti">Nothing playing</h1><h2 id="ar">Pick a song to start</h2></div></div>
 <input type="range" id="seek" min="0" max="1000" value="0"><div class="tm"><span id="t0">0:00</span><span id="t1">0:00</span></div>
 <div class="ctl">
  <button class="ib sm" id="shuf"><svg viewBox="0 0 24 24"><path d="M16 3h5v5M4 20L21 3M21 16v5h-5M15 15l6 6M4 4l5 5"/></svg></button>
  <button class="ib" id="prev"><svg viewBox="0 0 24 24"><path d="M19 20L9 12l10-8zM5 19V5"/></svg></button>
  <button class="ib big" id="play"><svg viewBox="0 0 24 24"><path id="pp" d="M7 4l13 8-13 8z"/></svg></button>
  <button class="ib" id="next"><svg viewBox="0 0 24 24"><path d="M5 4l10 8-10 8zM19 5v14"/></svg></button>
  <button class="ib sm" id="rep"><svg viewBox="0 0 24 24"><path d="M17 1l4 4-4 4M3 11V9a4 4 0 0 1 4-4h14M7 23l-4-4 4-4M21 13v2a4 4 0 0 1-4 4H3"/></svg></button>
 </div>
 <div class="chips"><button class="chip" id="lyb">Lyrics</button><button class="chip" id="brb">Search songs</button></div>
</div>
<div class="v" id="br">
 <div class="top"><div class="brand" style="text-align:left">ON NOW TUNES</div></div>
 <div class="sb"><input id="q" placeholder="Search songs or artists" autocomplete="off" enterkeyhint="search"></div>
 <div class="tabs"><button class="chip on" data-u="/top">Top songs</button><button class="chip" data-u="/lists">Playlists</button><button class="chip" data-u="/pods">Podcasts</button><button class="chip" data-u="/radio">Radio</button></div>
 <div id="imp"><div class="sb"><input id="sl" placeholder="Paste a Spotify playlist link" autocomplete="off" enterkeyhint="go"><button id="sgo">Import</button></div><p id="sm">In Spotify: open the playlist, tap Share, then Copy link. It has to be public.</p></div>
 <div class="hd" id="hd">Top songs right now</div><div id="list"></div>
 <div id="mini"><img id="mi"><div><b id="mt"></b><span>NOW PLAYING · TAP TO OPEN</span></div></div>
</div>
<script>
var E=function(i){return document.getElementById(i)},st={},view='player',lyrics=[],lyOn=false,lyId='',dragging=false,timer=null,first=true;
function get(u,f){fetch(u).then(function(r){return r.json()}).then(f).catch(function(){})}
function mm(ms){var s=Math.floor(ms/1000);return Math.floor(s/60)+':'+('0'+s%60).slice(-2)}
function fs(){var d=document.documentElement;if(!document.fullscreenElement&&d.requestFullscreen){var p=d.requestFullscreen();if(p&&p.catch)p.catch(function(){})}}
function show(v){view=v;E('pl').className='v'+(v=='player'?' on':'');E('br').className='v'+(v=='browse'?' on':'');E('bg').style.display=v=='player'?'block':'none';if(v=='browse'&&document.fullscreenElement&&document.exitFullscreen)document.exitFullscreen()}
function toPlayer(){fs();history.pushState({v:'player'},'');show('player')}
function rows(l){var el=E('list');if(!l||!l.length){el.innerHTML='<div class="empty">Nothing here yet.</div>';return}var h='';for(var i=0;i<l.length;i++)h+='<div class="row" data-i="'+i+'"><img><div><b></b><span></span></div></div>';el.innerHTML=h;el.scrollTop=0;var r=el.querySelectorAll('.row');for(var j=0;j<r.length;j++){(function(it,n,i){if(it.cover)n.querySelector('img').src=it.cover;n.querySelector('b').textContent=it.title;n.querySelector('span').textContent=it.artist;n.onclick=function(){if(it.open)load(it.open,it.title);else get('/play?i='+i,function(){toPlayer();poll()})}})(l[j],r[j],j)}}
function load(u,title){E('hd').textContent=title;E('list').innerHTML='<div class="empty">Loading…</div>';get(u,rows)}
function draw(s){st=s;if(first){first=false;if(s.on){history.pushState({v:'player'},'');show('player')}}
 E('ti').textContent=s.on?s.title:'Nothing playing';E('ar').textContent=s.on?s.artist:'Pick a song to start';
 if(s.on){E('art').style.backgroundImage='url('+s.cover+')';E('bg').style.backgroundImage='url('+s.cover+')';E('mi').src=s.cover;E('mt').textContent=s.title}
 E('mini').style.display=s.on?'flex':'none';
 E('pp').setAttribute('d',s.playing?'M6 4h4v16H6zM14 4h4v16h-4z':'M7 4l13 8-13 8z');
 E('like').className='ib'+(s.liked?' act':'');E('shuf').className='ib sm'+(s.shuffle?' act':'');E('rep').className='ib sm'+(s.repeat?' act':'');
 if(!dragging){E('seek').value=s.dur>0?Math.round(s.pos/s.dur*1000):0;E('t0').textContent=s.kind=='radio'?'LIVE':mm(s.pos||0)}E('t1').textContent=s.dur>0?mm(s.dur):'';
 if(lyOn){if(s.id!=lyId){lyId=s.id;lyrics=[];E('lyr').innerHTML='<p>Loading lyrics…</p>';get('/lyrics',function(l){lyrics=l;var h='';for(var i=0;i<l.length;i++)h+='<p></p>';E('lyr').innerHTML=h||'<p>No lyrics on file for this song</p>';var p=E('lyr').querySelectorAll('p');for(var j=0;j<l.length;j++)p[j].textContent=l[j].text})}
  var a=-1;for(var k=0;k<lyrics.length;k++)if(lyrics[k].ms>=0&&lyrics[k].ms<=s.pos+300)a=k;var ps=E('lyr').querySelectorAll('p');for(var n=0;n<ps.length;n++){var on=n==a;if(on&&ps[n].className!='a')ps[n].scrollIntoView({block:'center',behavior:'smooth'});ps[n].className=on?'a':''}}
}
function poll(){get('/state',draw)}
function cmd(a,v){get('/cmd?a='+a+(v!=null?'&v='+v:''),draw)}
E('play').onclick=function(){cmd('toggle')};E('next').onclick=function(){cmd('next')};E('prev').onclick=function(){cmd('prev')};E('like').onclick=function(){cmd('like')};E('shuf').onclick=function(){cmd('shuffle')};E('rep').onclick=function(){cmd('repeat')};
E('seek').oninput=function(){dragging=true;E('t0').textContent=mm(this.value/1000*(st.dur||0))};E('seek').onchange=function(){dragging=false;cmd('seek',Math.round(this.value/1000*(st.dur||0)))};
E('lyb').onclick=function(){lyOn=!lyOn;lyId='';this.className='chip'+(lyOn?' on':'');E('lyr').style.display=lyOn?'block':'none';E('art').style.display=lyOn?'none':'block';poll()};
E('toBr').onclick=E('brb').onclick=function(){history.back()};E('mini').onclick=toPlayer;
var tabs=document.querySelectorAll('.tabs .chip');for(var ti=0;ti<tabs.length;ti++)tabs[ti].onclick=function(){for(var x=0;x<tabs.length;x++)tabs[x].className='chip';this.className='chip on';E('q').value='';E('imp').style.display=this.getAttribute('data-u')=='/lists'?'block':'none';load(this.getAttribute('data-u'),this.textContent)};
E('q').oninput=function(){var v=this.value.trim();clearTimeout(timer);if(v.length<2)return;timer=setTimeout(function(){load('/search?q='+encodeURIComponent(v),'Results')},400)};
var busy=false;function imp(){var u=E('sl').value.trim(),m=E('sm');if(busy)return;if(!u){m.className='er';m.textContent='Paste the playlist link first.';return}busy=true;m.className='';m.textContent='Importing… this can take up to half a minute.';
 fetch('/import?u='+encodeURIComponent(u)).then(function(r){return r.json()}).then(function(r){busy=false;if(r.ok){E('sl').value='';m.textContent='Imported '+r.count+' songs. It is now in Playlists on the TV too.';load('/list?id='+encodeURIComponent(r.id),r.name)}else{m.className='er';m.textContent=r.error}}).catch(function(){busy=false;m.className='er';m.textContent='Lost the connection to the TV. Try again.'})}
var sx=null;E('art').addEventListener('touchstart',function(e){sx=e.touches[0].clientX},{passive:true});E('art').addEventListener('touchend',function(e){if(sx==null)return;var d=e.changedTouches[0].clientX-sx;sx=null;if(d<-60)cmd('next');else if(d>60)cmd('back')},{passive:true});
E('sgo').onclick=imp;E('sl').onkeydown=function(e){if(e.key=='Enter'){this.blur();imp()}};
E('pl').addEventListener('click',function(e){if(!e.target.closest('#toBr,#brb'))fs()},true);
document.addEventListener('fullscreenchange',function(){if(!document.fullscreenElement&&view=='player')history.back()});
window.onpopstate=function(e){show(e.state&&e.state.v=='player'?'player':'browse')};
history.replaceState({v:'browse'},'');show('browse');load('/top','Top songs right now');poll();setInterval(poll,1000);
</script></body></html>"""
}
