package tv.vesper.app.movies

/** The phone controller page the TV serves. Plain HTML/JS, no dollar signs so it can live in a Kotlin string. */
const val PHONE_PAGE = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#060914"><meta name="mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-status-bar-style" content="black-translucent"><meta name="apple-mobile-web-app-title" content="ON NOW Movies"><title>ON NOW Movies</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent;margin:0}
html,body{background:#060914;color:#fff;font:500 14px/1.35 -apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif;overscroll-behavior:none}
body{min-height:100vh;padding-bottom:calc(150px + env(safe-area-inset-bottom))}
button{font:inherit;color:inherit;border:0;background:none;cursor:pointer}
.top{position:sticky;top:0;z-index:5;background:rgba(6,9,20,.94);backdrop-filter:blur(14px);-webkit-backdrop-filter:blur(14px);padding:calc(10px + env(safe-area-inset-top)) 14px 8px;border-bottom:1px solid rgba(255,255,255,.06)}
.brand{display:flex;align-items:center;gap:8px;margin-bottom:9px}
.brand b{font-size:15px;font-weight:800;letter-spacing:-.3px}.brand b i{font-style:normal;color:#9FE3FA}
.brand .who{margin-left:auto;font:600 10px ui-monospace,Menlo,monospace;letter-spacing:1.4px;text-transform:uppercase;color:rgba(255,255,255,.5);display:flex;align-items:center;gap:6px}
.dot{width:7px;height:7px;border-radius:50%;background:#4ADE80}.dot.off{background:#F87171}
.search{display:flex;align-items:center;gap:8px;height:40px;border-radius:12px;background:#11172E;border:1px solid rgba(255,255,255,.1);padding:0 12px}
.search svg{flex:none;opacity:.55}.search input{flex:1;min-width:0;background:none;border:0;outline:0;color:#fff;font:500 15px inherit}
.search button{font-size:18px;opacity:.6;display:none;padding:0 2px}
.chips{display:flex;gap:7px;overflow-x:auto;padding:9px 0 1px;scrollbar-width:none}.chips::-webkit-scrollbar{display:none}
.chip{flex:none;height:30px;padding:0 13px;border-radius:15px;background:rgba(255,255,255,.07);font-weight:600;font-size:12.5px;color:rgba(255,255,255,.75);white-space:nowrap}
.chip.on{background:#DFF6FF;color:#07101C}
.sub .chip{height:26px;font-size:11.5px;padding:0 11px}.sub .chip.on{background:rgba(159,227,250,.2);color:#9FE3FA}
h2{font-size:15px;font-weight:700;letter-spacing:-.2px;padding:16px 14px 8px;display:flex;align-items:baseline;gap:8px}
h2 small{font:600 9px ui-monospace,Menlo,monospace;letter-spacing:1.6px;text-transform:uppercase;color:#9FE3FA}
.rail{display:flex;gap:9px;overflow-x:auto;padding:0 14px 2px;scroll-snap-type:x proximity;scrollbar-width:none}.rail::-webkit-scrollbar{display:none}
.c{flex:none;width:calc((100vw - 46px)/3);scroll-snap-align:start;text-align:left}
.c .p{width:100%;aspect-ratio:2/3;border-radius:8px;background:#151B33 center/cover no-repeat;display:block;overflow:hidden}
.c .n{font-size:12px;font-weight:600;margin-top:5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:rgba(255,255,255,.85)}
.w{flex:none;width:168px;text-align:left}.w .p{width:100%;aspect-ratio:16/9;border-radius:8px;background:#151B33 center/cover no-repeat;position:relative;overflow:hidden}
.w .bar{position:absolute;left:0;bottom:0;height:3px;background:#9FE3FA}
.w .n{font-size:11.5px;font-weight:600;margin-top:5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.w .s{font-size:10px;color:rgba(255,255,255,.45)}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:14px 9px;padding:12px 14px}
.grid .c{width:auto}
.empty{padding:40px 24px;text-align:center;color:rgba(255,255,255,.45);font-size:13px}
.sk{background:linear-gradient(90deg,#11172E,#1A2242,#11172E);background-size:200% 100%;animation:sk 1.2s linear infinite}
@keyframes sk{to{background-position:-200% 0}}
.dock{position:fixed;left:0;right:0;bottom:0;z-index:6;background:rgba(8,11,24,.97);border-top:1px solid rgba(255,255,255,.08);padding-bottom:env(safe-area-inset-bottom)}
.now{display:none;align-items:center;gap:10px;padding:9px 14px;border-bottom:1px solid rgba(255,255,255,.06)}
.now.on{display:flex}.now .t{flex:1;min-width:0}.now .t b{display:block;font-size:12.5px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.now .t span{font:600 9px ui-monospace,Menlo,monospace;letter-spacing:1.4px;text-transform:uppercase;color:#9FE3FA}
.now button{width:38px;height:38px;border-radius:19px;background:rgba(255,255,255,.08);display:grid;place-items:center}
.now button.big{background:#DFF6FF;color:#07101C}
.tabs{display:grid;grid-template-columns:1fr 1fr}
.tabs button{height:52px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:3px;font-size:10.5px;font-weight:600;color:rgba(255,255,255,.5)}
.tabs button.on{color:#9FE3FA}
.sheet-bg{position:fixed;inset:0;z-index:8;background:rgba(0,0,0,.6);opacity:0;pointer-events:none;transition:opacity .2s}
.sheet-bg.on{opacity:1;pointer-events:auto}
.sheet{position:fixed;left:0;right:0;bottom:0;z-index:9;max-height:88vh;overflow-y:auto;background:#0C1124;border-radius:18px 18px 0 0;transform:translateY(102%);transition:transform .26s cubic-bezier(.2,.8,.2,1);padding-bottom:calc(18px + env(safe-area-inset-bottom))}
.sheet.on{transform:none}
.sheet .art{height:170px;background:#151B33 center/cover no-repeat;position:relative;border-radius:18px 18px 0 0}
.sheet .art:after{content:"";position:absolute;inset:0;background:linear-gradient(180deg,rgba(12,17,36,0) 30%,#0C1124);border-radius:inherit}
.sheet .x{position:absolute;right:10px;top:10px;z-index:2;width:32px;height:32px;border-radius:16px;background:rgba(0,0,0,.55);font-size:17px}
.sheet .in{padding:0 16px;margin-top:-34px;position:relative}
.sheet h3{font-size:22px;font-weight:800;letter-spacing:-.6px;line-height:1.1}
.sheet .f{font-size:12px;color:rgba(255,255,255,.55);margin-top:6px}
.sheet .d{font-size:13px;color:rgba(255,255,255,.72);margin-top:10px;display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical;overflow:hidden}
.acts{display:flex;gap:8px;margin-top:14px}
.btn{flex:1;height:44px;border-radius:22px;background:rgba(255,255,255,.09);font-weight:700;font-size:13px;display:flex;align-items:center;justify-content:center;gap:7px}
.btn.pri{background:linear-gradient(90deg,#5B4BE0,#8B7BFF);flex:1.5}
.eps{margin-top:6px}.ep{display:flex;gap:10px;align-items:center;width:100%;padding:8px 0;text-align:left;border-bottom:1px solid rgba(255,255,255,.05)}
.ep .p{flex:none;width:98px;aspect-ratio:16/9;border-radius:6px;background:#151B33 center/cover no-repeat}
.ep b{display:block;font-size:12.5px;font-weight:600}.ep span{font-size:11px;color:rgba(255,255,255,.45)}
.ep.cur b{color:#9FE3FA}
.toast{position:fixed;left:50%;bottom:calc(150px + env(safe-area-inset-bottom));transform:translateX(-50%) translateY(20px);z-index:20;background:#DFF6FF;color:#07101C;font-weight:700;font-size:12.5px;padding:9px 16px;border-radius:20px;opacity:0;transition:.2s;pointer-events:none;max-width:86vw;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.toast.on{opacity:1;transform:translateX(-50%)}
#remote{display:none;padding:18px 18px 0;text-align:center}
.pad{width:min(72vw,280px);aspect-ratio:1;margin:8px auto 18px;border-radius:50%;background:#11172E;border:1px solid rgba(255,255,255,.08);position:relative}
.pad button{position:absolute;display:grid;place-items:center;color:rgba(255,255,255,.8)}
.pad .u{left:30%;right:30%;top:0;height:32%}.pad .dn{left:30%;right:30%;bottom:0;height:32%}.pad .l{top:30%;bottom:30%;left:0;width:32%}.pad .r{top:30%;bottom:30%;right:0;width:32%}
.pad .ok{left:31%;top:31%;width:38%;height:38%;border-radius:50%;background:linear-gradient(135deg,#5B4BE0,#8B7BFF);font-weight:800;font-size:16px;color:#fff}
.pad button:active,.keys button:active,.btn:active{filter:brightness(1.5)}
.keys{display:grid;grid-template-columns:repeat(3,1fr);gap:9px;max-width:330px;margin:0 auto}
.keys button{height:50px;border-radius:14px;background:#11172E;border:1px solid rgba(255,255,255,.08);font-weight:600;font-size:12px;display:flex;align-items:center;justify-content:center;gap:6px}
.lbl{font:600 9px ui-monospace,Menlo,monospace;letter-spacing:1.8px;text-transform:uppercase;color:rgba(255,255,255,.4);margin:20px 0 9px}
</style></head><body>
<div class="top">
 <div class="brand"><b>ON NOW <i>Movies</i></b><span class="who"><span id="who"></span><span class="dot" id="dot"></span></span></div>
 <div id="browsehead">
  <label class="search"><svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/></svg><input id="q" placeholder="Search movies and TV shows" enterkeyhint="search" autocomplete="off" autocorrect="off"><button id="qx">&times;</button></label>
  <div class="chips" id="nav"></div><div class="chips sub" id="genres" style="display:none"></div>
 </div>
</div>
<div id="view"></div>
<div id="remote">
 <div class="lbl" style="margin-top:0">Move around the TV</div>
 <div class="pad"><button class="u" data-k="up"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 15l6-6 6 6"/></svg></button><button class="dn" data-k="down"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg></button><button class="l" data-k="left"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M15 6l-6 6 6 6"/></svg></button><button class="r" data-k="right"><svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M9 6l6 6-6 6"/></svg></button><button class="ok" data-k="ok">OK</button></div>
 <div class="keys"><button data-k="back">Back</button><button data-k="play">Play / Pause</button><button data-tab="home">Home</button><button data-k="rw">&laquo; Rewind</button><button data-k="ff">Forward &raquo;</button><button data-k="back" id="stop">Stop</button></div>
 <div class="lbl">Jump to a page on the TV</div>
 <div class="keys"><button data-tab="search">Search</button><button data-tab="movies">Movies</button><button data-tab="series">TV Shows</button><button data-tab="mylist">My List</button><button data-tab="phone">QR Code</button></div>
</div>
<div class="dock">
 <div class="now" id="now"><div class="t"><span id="nowk">On the TV</span><b id="nowt"></b></div>
  <button data-k="rw"><svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><path d="M11 6v12L3 12zM21 6v12l-8-6z"/></svg></button>
  <button class="big" data-k="play"><svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><path d="M5 4l9 8-9 8zM16 4h3v16h-3z"/></svg></button>
  <button data-k="ff"><svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><path d="M13 6v12l8-6zM3 6v12l8-6z"/></svg></button>
  <button data-k="back"><svg width="16" height="16" viewBox="0 0 24 24" fill="currentColor"><rect x="5" y="5" width="14" height="14" rx="2"/></svg></button></div>
 <div class="tabs"><button id="tb" class="on"><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/></svg>Browse</button><button id="tr"><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="7" y="2" width="10" height="20" rx="3"/><circle cx="12" cy="9" r="2.5"/><path d="M12 15v3"/></svg>Remote</button></div>
</div>
<div class="sheet-bg" id="sbg"></div><div class="sheet" id="sheet"></div><div class="toast" id="toast"></div>
<script>
var E=function(id){return document.getElementById(id)},view=E('view'),q=E('q'),T={},tab='home',genre='',seq=0,tm,sheetT=null;
var GEN=['Action','Adventure','Animation','Comedy','Crime','Documentary','Drama','Family','Fantasy','Horror','Mystery','Romance','Sci-Fi','Thriller','War','Western'];
var NAV=[['home','Home'],['movies','Movies'],['series','TV Shows'],['mylist','My List']];
function qs(o){return Object.keys(o).map(function(k){return k+'='+encodeURIComponent(o[k]==null?'':o[k])}).join('&')}
function api(p,o){return fetch(p+(o?'?'+qs(o):''),{cache:'no-store'}).then(function(r){if(!r.ok)throw 0;E('dot').className='dot';return r.json()}).catch(function(e){E('dot').className='dot off';throw e})}
function tq(t){return{id:t.id,type:t.type,name:t.name,poster:t.poster,backdrop:t.backdrop,year:t.year,tmdb:t.tmdb}}
function el(tag,cls,txt){var d=document.createElement(tag);if(cls)d.className=cls;if(txt!=null)d.textContent=txt;return d}
function bg(d,u){if(u)d.style.backgroundImage='url("'+u.replace(/"/g,'')+'")'}
function toast(m){var t=E('toast');t.textContent=m;t.className='toast on';clearTimeout(t._t);t._t=setTimeout(function(){t.className='toast'},2200)}
function buzz(){navigator.vibrate&&navigator.vibrate(8)}
function cover(t){T[t.id]=t;var b=el('button','c'),p=el('span','p');bg(p,t.poster);b.appendChild(p);b.appendChild(el('div','n',t.name));b.onclick=function(){openSheet(t)};return b}
function rail(title,kick,items,wide){var s=el('section'),h=el('h2',null,title);if(kick)h.appendChild(el('small',null,kick));s.appendChild(h);var r=el('div','rail');
 items.forEach(function(t){if(!wide)return r.appendChild(cover(t));T[t.id]=t;var b=el('button','w'),p=el('div','p');bg(p,t.backdrop||t.poster);var bar=el('div','bar');bar.style.width=Math.round((t.progress||0)*100)+'%';p.appendChild(bar);b.appendChild(p);b.appendChild(el('div','n',t.name));b.appendChild(el('div','s',t.label||''));b.onclick=function(){openSheet(t)};r.appendChild(b)});
 s.appendChild(r);return s}
function skel(title){var s=el('section');s.appendChild(el('h2',null,title));var r=el('div','rail');for(var i=0;i<5;i++){var c=el('div','c');c.appendChild(el('span','p sk'));r.appendChild(c)}s.appendChild(r);return s}
function grid(list,empty){view.innerHTML='';if(!list.length)return view.appendChild(el('div','empty',empty));var g=el('div','grid');list.forEach(function(t){g.appendChild(cover(t))});view.appendChild(g)}
function chips(){var n=E('nav');n.innerHTML='';NAV.forEach(function(x){var b=el('button','chip'+(tab==x[0]&&!q.value?' on':''),x[1]);b.onclick=function(){q.value='';E('qx').style.display='none';tab=x[0];genre='';load()};n.appendChild(b)});
 var g=E('genres'),show=(tab=='movies'||tab=='series')&&!q.value;g.style.display=show?'flex':'none';if(!show)return;g.innerHTML='';
 ['Popular'].concat(GEN).forEach(function(x){var v=x=='Popular'?'':x,b=el('button','chip'+(genre==v?' on':''),x);b.onclick=function(){genre=v;load()};g.appendChild(b)})}
function load(){chips();var my=++seq;window.scrollTo(0,0);
 if(q.value.trim().length>1){view.innerHTML='';view.appendChild(skel('Searching'));return api('/search',{q:q.value.trim()}).then(function(l){if(my==seq)grid(l,'Nothing found for that. Try another name.')}).catch(fail)}
 if(tab=='home')return home(my);
 if(tab=='mylist')return api('/home').then(function(h){if(my==seq)grid(h.mylist,'Nothing saved yet. Open a title and tap My List.')}).catch(fail);
 view.innerHTML='';view.appendChild(skel(tab=='movies'?'Movies':'TV Shows'));
 api('/catalog',{type:tab=='movies'?'movie':'series',id:'top',genre:genre}).then(function(l){if(my==seq)grid(l,'Nothing here right now.')}).catch(fail)}
function fail(){view.innerHTML='';view.appendChild(el('div','empty','Can not reach the TV. Make sure the phone is on the same wi-fi and ON NOW Movies is open.'))}
function home(my){view.innerHTML='';view.appendChild(skel('Trending Now'));
 api('/home').then(function(h){if(my!=seq)return;E('who').textContent=h.profile||'';view.innerHTML='';
  if(h.cw.length)view.appendChild(rail('Continue Watching','',h.cw,true));
  var slots=[el('div')];view.appendChild(slots[0]);
  api('/trending').then(function(l){if(my==seq&&l.length)slots[0].appendChild(rail('Trending Now','This week',l))});
  if(h.mylist.length)view.appendChild(rail('My List','',h.mylist));
  h.shelves.forEach(function(s){var d=el('div');d.appendChild(skel(s.title));view.appendChild(d);
   api('/catalog',{type:s.type,id:s.id}).then(function(l){if(my!=seq)return;d.innerHTML='';if(l.length)d.appendChild(rail(s.title,s.kicker,l))}).catch(function(){d.innerHTML=''})})
 }).catch(fail)}
function closeSheet(){E('sheet').className='sheet';E('sbg').className='sheet-bg';sheetT=null}
function play(t,ep,label){buzz();api('/play',Object.assign(tq(t),ep?{ep:ep}:{})).then(function(){toast('Playing '+t.name+(label?' '+label:'')+' on the TV');closeSheet();poll()}).catch(function(){toast('Could not reach the TV')})}
function openSheet(t){sheetT=t;var s=E('sheet');s.innerHTML='';s.scrollTop=0;
 var x=el('button','x');x.innerHTML='&times;';x.onclick=closeSheet;s.appendChild(x);
 var art=el('div','art');bg(art,t.backdrop||t.poster);s.appendChild(art);
 var inn=el('div','in');inn.appendChild(el('h3',null,t.name));var f=el('div','f',[t.year,t.type=='series'?'TV show':'Movie'].filter(Boolean).join('  ·  '));inn.appendChild(f);
 var d=el('div','d','');inn.appendChild(d);
 var acts=el('div','acts'),pb=el('button','btn pri'),ob=el('button','btn','Show on TV'),lb=el('button','btn','+ My List');
 pb.innerHTML='<svg width="14" height="14" viewBox="0 0 24 24" fill="currentColor"><path d="M6 4l14 8-14 8z"/></svg><span>Play on TV</span>';
 pb.onclick=function(){play(t)};ob.onclick=function(){buzz();api('/open',tq(t)).then(function(){toast('Showing '+t.name+' on the TV')})};
 lb.onclick=function(){buzz();api('/list',tq(t)).then(function(r){lb.textContent=r.saved?'In My List':'+ My List';toast(r.saved?'Added to My List':'Removed from My List')})};
 acts.appendChild(pb);acts.appendChild(ob);acts.appendChild(lb);inn.appendChild(acts);
 var eps=el('div','eps');inn.appendChild(eps);s.appendChild(inn);
 s.className='sheet on';E('sbg').className='sheet-bg on';
 api('/meta',tq(t)).then(function(m){if(sheetT!==t)return;
  if(m.backdrop&&!t.backdrop)bg(art,m.backdrop);
  f.textContent=[m.year,m.rating?'★ '+m.rating:'',m.runtime,m.genres].filter(Boolean).join('  ·  ');d.textContent=m.synopsis||'';
  lb.textContent=m.saved?'In My List':'+ My List';
  if(!m.episodes.length)return;
  var cur=m.resume?m.episodes.filter(function(e){return e.id==m.resume})[0]:null;cur=cur||m.episodes[0];
  pb.lastChild.textContent=(m.resume?'Resume ':'Play ')+'S'+cur.season+' E'+cur.number;pb.onclick=function(){play(t,cur.id,'S'+cur.season+' E'+cur.number)};
  var seasons=[];m.episodes.forEach(function(e){if(seasons.indexOf(e.season)<0)seasons.push(e.season)});
  var sc=el('div','chips sub'),list=el('div'),sel=cur.season;sc.style.paddingTop='16px';eps.appendChild(sc);eps.appendChild(list);
  function draw(){sc.innerHTML='';seasons.forEach(function(n){var b=el('button','chip'+(n==sel?' on':''),'Season '+n);b.onclick=function(){sel=n;draw()};sc.appendChild(b)});
   list.innerHTML='';m.episodes.filter(function(e){return e.season==sel}).forEach(function(e){var b=el('button','ep'+(e.id==m.resume?' cur':'')),p=el('span','p');bg(p,e.thumb||m.backdrop);b.appendChild(p);var tx=el('div');tx.appendChild(el('b',null,e.number+'. '+e.name));tx.appendChild(el('span',null,'Tap to play on the TV'));b.appendChild(tx);
    b.onclick=function(){play(t,e.id,'S'+e.season+' E'+e.number)};list.appendChild(b)})}
  draw()}).catch(function(){})}
E('sbg').onclick=closeSheet;
q.oninput=function(){E('qx').style.display=q.value?'block':'none';clearTimeout(tm);tm=setTimeout(load,380)};
q.onkeydown=function(e){if(e.key=='Enter')q.blur()};
E('qx').onclick=function(){q.value='';E('qx').style.display='none';load()};
function mode(r){E('tb').className=r?'':'on';E('tr').className=r?'on':'';E('remote').style.display=r?'block':'none';view.style.display=r?'none':'block';E('browsehead').style.display=r?'none':'block';window.scrollTo(0,0)}
E('tb').onclick=function(){mode(false)};E('tr').onclick=function(){mode(true)};
document.addEventListener('click',function(e){var b=e.target.closest('[data-k],[data-tab]');if(!b)return;buzz();
 if(b.dataset.k)fetch('/key?k='+b.dataset.k).catch(function(){});else api('/tab',{id:b.dataset.tab}).catch(function(){})});
function poll(){api('/state').then(function(s){var on=!!s.title;E('now').className='now'+(on?' on':'');if(on){E('nowt').textContent=s.title;E('nowk').textContent=s.loading?'Starting on the TV':'Playing on the TV'}}).catch(function(){})}
document.addEventListener('click',function(){var d=document.documentElement,f=d.requestFullscreen||d.webkitRequestFullscreen;if(f&&!document.fullscreenElement&&!document.webkitFullscreenElement){try{var r=f.call(d,{navigationUI:'hide'});if(r&&r.catch)r.catch(function(){})}catch(e){}}},{once:true});
setInterval(poll,2500);poll();load();
</script></body></html>"""
