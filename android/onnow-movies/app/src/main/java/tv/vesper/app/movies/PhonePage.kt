package tv.vesper.app.movies

/** The phone controller page the TV serves. Plain HTML/JS, no dollar signs so it can live in a Kotlin string. */
const val PHONE_PAGE = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<meta name="theme-color" content="#05060D"><meta name="mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-status-bar-style" content="black-translucent"><meta name="apple-mobile-web-app-title" content="ON NOW Movies"><title>ON NOW Movies</title>
<style>
:root{--bg:#05060D;--card:#0E1120;--line:rgba(255,255,255,.08);--mute:rgba(255,255,255,.52);--ice:#9FE3FA;--vio:#8B7BFF;--grad:linear-gradient(135deg,#6C5CE7,#9FE3FA)}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent;margin:0}
html,body{background:var(--bg);color:#fff;font:500 14px/1.38 -apple-system,BlinkMacSystemFont,"SF Pro Text","Segoe UI",Roboto,sans-serif;overscroll-behavior:none}
body{min-height:100vh;padding-bottom:calc(150px + env(safe-area-inset-bottom))}
button{font:inherit;color:inherit;border:0;background:none;cursor:pointer;padding:0}
button:active{transform:scale(.96)}button{transition:transform .12s}
.top{position:sticky;top:0;z-index:5;background:rgba(5,6,13,.82);backdrop-filter:blur(22px) saturate(1.4);-webkit-backdrop-filter:blur(22px) saturate(1.4);padding:calc(12px + env(safe-area-inset-top)) 16px 10px}
.brand{display:flex;align-items:center;margin-bottom:11px}
.brand b{font-size:19px;font-weight:800;letter-spacing:-.6px}.brand b i{font-style:normal;background:var(--grad);-webkit-background-clip:text;background-clip:text;color:transparent}
.who{margin-left:auto;font:700 9.5px ui-monospace,Menlo,monospace;letter-spacing:1.5px;text-transform:uppercase;color:var(--mute);display:flex;align-items:center;gap:7px;height:26px;padding:0 10px;border-radius:13px;background:rgba(255,255,255,.06)}
.dot{width:7px;height:7px;border-radius:50%;background:#4ADE80;box-shadow:0 0 8px #4ADE80}.dot.off{background:#F87171;box-shadow:0 0 8px #F87171}
.search{display:flex;align-items:center;gap:9px;height:44px;border-radius:14px;background:var(--card);border:1px solid var(--line);padding:0 13px}
.search:focus-within{border-color:rgba(159,227,250,.55)}
.search svg{flex:none;opacity:.5}.search input{flex:1;min-width:0;background:none;border:0;outline:0;color:#fff;font:500 15.5px inherit}
.search button{font-size:19px;opacity:.6;display:none;padding:0 2px}
.chips{display:flex;gap:7px;overflow-x:auto;padding:10px 16px 0;margin:0 -16px;scrollbar-width:none}.chips::-webkit-scrollbar{display:none}
.chip{flex:none;height:32px;padding:0 14px;border-radius:16px;background:rgba(255,255,255,.06);border:1px solid var(--line);font-weight:600;font-size:12.5px;color:rgba(255,255,255,.72);white-space:nowrap}
.chip.on{background:#fff;color:#05060D;border-color:#fff}
h2{font-size:17px;font-weight:800;letter-spacing:-.4px;padding:22px 16px 10px;display:flex;align-items:baseline;gap:9px}
h2 small{font:700 9px ui-monospace,Menlo,monospace;letter-spacing:1.6px;text-transform:uppercase;color:var(--ice)}
.rail{display:flex;gap:10px;overflow-x:auto;padding:0 16px 2px;scroll-snap-type:x proximity;scroll-padding-left:16px;scrollbar-width:none}.rail::-webkit-scrollbar{display:none}
.c{flex:none;width:calc((100vw - 52px)/3);scroll-snap-align:start;text-align:left}
.c .p{width:100%;aspect-ratio:2/3;border-radius:12px;background:var(--card) center/cover no-repeat;display:block;box-shadow:0 8px 20px rgba(0,0,0,.45),inset 0 0 0 1px rgba(255,255,255,.06)}
.c .n{font-size:12px;font-weight:600;margin-top:7px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;color:rgba(255,255,255,.88)}
.c .y{font-size:10.5px;color:var(--mute)}
.w{flex:none;width:210px;text-align:left}.w .p{width:100%;aspect-ratio:16/9;border-radius:12px;background:var(--card) center/cover no-repeat;position:relative;overflow:hidden;box-shadow:inset 0 0 0 1px rgba(255,255,255,.06)}
.w .bar{position:absolute;left:8px;right:8px;bottom:8px;height:3px;border-radius:2px;background:rgba(255,255,255,.25)}.w .bar i{display:block;height:100%;border-radius:2px;background:var(--grad)}
.w .n{font-size:12.5px;font-weight:700;margin-top:7px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.w .s{font-size:10.5px;color:var(--mute)}
.grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px 10px;padding:14px 16px}.grid .c{width:auto;min-width:0}
.hero{margin:6px 16px 0;border-radius:22px;overflow:hidden;position:relative;aspect-ratio:4/5;max-height:62vh;width:calc(100% - 32px);background:var(--card) center/cover no-repeat;display:block;text-align:left;box-shadow:0 18px 40px rgba(0,0,0,.55)}
.hero:after{content:"";position:absolute;inset:0;background:linear-gradient(180deg,rgba(5,6,13,0) 35%,rgba(5,6,13,.95))}
.hero .in{position:absolute;left:18px;right:18px;bottom:18px;z-index:1}
.hero .k{font:700 9px ui-monospace,Menlo,monospace;letter-spacing:1.8px;text-transform:uppercase;color:var(--ice)}
.hero h1{font-size:30px;font-weight:800;letter-spacing:-1px;line-height:1.05;margin:6px 0 12px}
.hero .row{display:flex;gap:9px}
.btn{flex:1;height:46px;border-radius:23px;background:rgba(255,255,255,.1);border:1px solid var(--line);font-weight:700;font-size:13.5px;display:flex;align-items:center;justify-content:center;gap:8px;backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px)}
.btn.pri{background:#fff;color:#05060D;border-color:#fff;flex:1.4}
.hubs{display:flex;gap:10px;overflow-x:auto;padding:0 16px;scrollbar-width:none}.hubs::-webkit-scrollbar{display:none}
.hub{flex:none;width:118px;height:66px;border-radius:16px;background:linear-gradient(145deg,#171A33,#0B0D1A);border:1px solid var(--line);display:grid;place-items:center;font-weight:800;font-size:12.5px;letter-spacing:-.2px;padding:0 8px;text-align:center;position:relative;overflow:hidden}
.hub img{max-width:74%;max-height:52%;object-fit:contain}.hub img.fill{position:absolute;inset:0;width:100%;height:100%;max-width:none;max-height:none;object-fit:cover}
.pagehead{display:flex;align-items:center;gap:10px;padding:14px 16px 0}.pagehead b{font-size:22px;font-weight:800;letter-spacing:-.6px}
.back{width:36px;height:36px;border-radius:18px;background:rgba(255,255,255,.08);display:grid;place-items:center}
.seg{display:flex;margin:12px 16px 0;padding:3px;border-radius:14px;background:var(--card);border:1px solid var(--line)}.seg button{flex:1;height:34px;border-radius:11px;font-weight:700;font-size:12.5px;color:var(--mute)}.seg button.on{background:rgba(255,255,255,.12);color:#fff}
.more{margin:6px 16px 0;width:calc(100% - 32px);height:46px;border-radius:23px;background:rgba(255,255,255,.07);border:1px solid var(--line);font-weight:700}
.empty{padding:48px 28px;text-align:center;color:var(--mute);font-size:13px}
.sk{background:linear-gradient(90deg,#0E1120,#191D36,#0E1120);background-size:200% 100%;animation:sk 1.2s linear infinite}
@keyframes sk{to{background-position:-200% 0}}
.dock{position:fixed;left:10px;right:10px;bottom:calc(10px + env(safe-area-inset-bottom));z-index:6}
.mini{display:none;align-items:center;gap:11px;padding:8px 10px 8px 8px;margin-bottom:8px;border-radius:20px;background:rgba(20,23,44,.92);backdrop-filter:blur(20px);-webkit-backdrop-filter:blur(20px);border:1px solid rgba(159,227,250,.25);box-shadow:0 10px 30px rgba(0,0,0,.5)}
.mini.on{display:flex}.mini .a{flex:none;width:44px;height:44px;border-radius:12px;background:var(--card) center/cover no-repeat}
.mini .t{flex:1;min-width:0;text-align:left}.mini .t b{display:block;font-size:13px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.mini .t span{font:700 8.5px ui-monospace,Menlo,monospace;letter-spacing:1.4px;text-transform:uppercase;color:var(--ice)}
.mini .pp{width:40px;height:40px;border-radius:20px;background:#fff;color:#05060D;display:grid;place-items:center;flex:none}
.tabs{display:grid;grid-template-columns:repeat(5,1fr);border-radius:24px;background:rgba(14,17,32,.9);backdrop-filter:blur(22px) saturate(1.4);-webkit-backdrop-filter:blur(22px) saturate(1.4);border:1px solid var(--line);padding:5px;box-shadow:0 12px 34px rgba(0,0,0,.6)}
.tabs button{height:50px;border-radius:19px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:3px;font-size:9.5px;font-weight:700;color:rgba(255,255,255,.45)}
.tabs button.on{color:#fff;background:rgba(255,255,255,.1)}.tabs button.on svg{stroke:var(--ice)}
.sheet-bg{position:fixed;inset:0;z-index:8;background:rgba(0,0,0,.65);opacity:0;pointer-events:none;transition:opacity .2s}.sheet-bg.on{opacity:1;pointer-events:auto}
.sheet{position:fixed;left:0;right:0;bottom:0;z-index:9;max-height:90vh;overflow-y:auto;background:#0A0C18;border-radius:26px 26px 0 0;transform:translateY(102%);transition:transform .3s cubic-bezier(.2,.8,.2,1);padding-bottom:calc(22px + env(safe-area-inset-bottom));border-top:1px solid var(--line)}
.sheet.on{transform:none}
.sheet .art{height:210px;background:var(--card) center/cover no-repeat;position:relative;border-radius:26px 26px 0 0}
.sheet .art:after{content:"";position:absolute;inset:0;background:linear-gradient(180deg,rgba(10,12,24,0) 30%,#0A0C18);border-radius:inherit}
.x{position:absolute;right:12px;top:12px;z-index:2;width:34px;height:34px;border-radius:17px;background:rgba(0,0,0,.55);font-size:18px;backdrop-filter:blur(8px);-webkit-backdrop-filter:blur(8px)}
.sheet .in{padding:0 18px;margin-top:-44px;position:relative}
.sheet h3{font-size:26px;font-weight:800;letter-spacing:-.8px;line-height:1.08}
.f{font-size:12px;color:var(--mute);margin-top:7px}.d{font-size:13.5px;color:rgba(255,255,255,.74);margin-top:11px;display:-webkit-box;-webkit-line-clamp:4;-webkit-box-orient:vertical;overflow:hidden}
.acts{display:flex;gap:9px;margin-top:16px}
.eps{margin-top:8px}.ep{display:flex;gap:12px;align-items:center;width:100%;padding:9px 0;text-align:left;border-bottom:1px solid rgba(255,255,255,.05)}
.ep .p{flex:none;width:108px;aspect-ratio:16/9;border-radius:9px;background:var(--card) center/cover no-repeat}
.ep b{display:block;font-size:13px;font-weight:600}.ep span{font-size:11px;color:var(--mute)}.ep.cur b{color:var(--ice)}
.toast{position:fixed;left:50%;top:calc(14px + env(safe-area-inset-top));transform:translateX(-50%) translateY(-30px);z-index:40;background:#fff;color:#05060D;font-weight:700;font-size:12.5px;padding:10px 18px;border-radius:22px;opacity:0;transition:.22s;pointer-events:none;max-width:88vw;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;box-shadow:0 10px 30px rgba(0,0,0,.5)}
.toast.on{opacity:1;transform:translateX(-50%)}
#remote{display:none;padding:8px 20px 0;text-align:center}
.pad{width:min(76vw,300px);aspect-ratio:1;margin:14px auto 22px;border-radius:50%;background:radial-gradient(circle at 50% 35%,#1B1F3B,#0B0D1A);border:1px solid var(--line);position:relative;box-shadow:0 20px 50px rgba(0,0,0,.6),inset 0 1px 0 rgba(255,255,255,.08)}
.pad button{position:absolute;display:grid;place-items:center;color:rgba(255,255,255,.75)}
.pad .u{left:30%;right:30%;top:0;height:32%}.pad .dn{left:30%;right:30%;bottom:0;height:32%}.pad .l{top:30%;bottom:30%;left:0;width:32%}.pad .r{top:30%;bottom:30%;right:0;width:32%}
.pad .ok{left:31%;top:31%;width:38%;height:38%;border-radius:50%;background:var(--grad);font-weight:800;font-size:17px;color:#05060D;box-shadow:0 8px 24px rgba(108,92,231,.5)}
.keys{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;max-width:340px;margin:0 auto}
.keys button{height:54px;border-radius:18px;background:var(--card);border:1px solid var(--line);font-weight:700;font-size:12px;display:flex;align-items:center;justify-content:center;gap:6px}
.lbl{font:700 9px ui-monospace,Menlo,monospace;letter-spacing:1.8px;text-transform:uppercase;color:var(--mute);margin:24px 0 10px}
#np{position:fixed;inset:0;z-index:30;background:var(--bg);transform:translateY(102%);transition:transform .34s cubic-bezier(.2,.8,.2,1);overflow-y:auto;display:flex;flex-direction:column}
#np.on{transform:none}
#npbg{position:absolute;inset:-40px;background:center/cover no-repeat;filter:blur(40px) saturate(1.5);opacity:.5}
#np:before{content:"";position:absolute;inset:0;background:linear-gradient(180deg,rgba(5,6,13,.35),rgba(5,6,13,.92) 62%,#05060D);z-index:1}
.npin{position:relative;z-index:2;flex:1;display:flex;flex-direction:column;padding:calc(14px + env(safe-area-inset-top)) 22px calc(22px + env(safe-area-inset-bottom))}
.nptop{display:flex;align-items:center;justify-content:space-between}
.nptop span{font:700 9.5px ui-monospace,Menlo,monospace;letter-spacing:2px;text-transform:uppercase;color:var(--ice);display:flex;align-items:center;gap:8px}
.rnd{width:40px;height:40px;border-radius:20px;background:rgba(255,255,255,.1);display:grid;place-items:center;backdrop-filter:blur(10px);-webkit-backdrop-filter:blur(10px)}
#npart{width:min(62vw,270px);aspect-ratio:2/3;margin:22px auto 0;border-radius:22px;background:var(--card) center/cover no-repeat;box-shadow:0 30px 70px rgba(0,0,0,.7),inset 0 0 0 1px rgba(255,255,255,.1)}
#npt{font-size:27px;font-weight:800;letter-spacing:-.9px;line-height:1.1;margin-top:24px;text-align:center}
#npf{font-size:12px;color:var(--mute);margin-top:7px;text-align:center}
#npd{font-size:13.5px;color:rgba(255,255,255,.72);margin-top:12px;text-align:center;display:-webkit-box;-webkit-line-clamp:3;-webkit-box-orient:vertical;overflow:hidden}
.ctl{display:flex;align-items:center;justify-content:center;gap:22px;margin-top:auto;padding-top:26px}
.ctl button{width:58px;height:58px;border-radius:29px;background:rgba(255,255,255,.09);border:1px solid var(--line);display:grid;place-items:center;font:700 9px ui-monospace,Menlo,monospace}
.ctl .big{width:84px;height:84px;border-radius:42px;background:#fff;color:#05060D;border:0;box-shadow:0 14px 40px rgba(159,227,250,.3)}
.npx{display:grid;grid-template-columns:1fr 1fr 1fr;gap:10px;margin-top:22px}
.npx button{height:50px;border-radius:25px;background:rgba(255,255,255,.08);border:1px solid var(--line);font-weight:700;font-size:12.5px;display:flex;align-items:center;justify-content:center;gap:7px}
.npx .stop{color:#FCA5A5;border-color:rgba(248,113,113,.3)}
</style></head><body>
<div class="top">
 <div class="brand"><b>ON NOW <i>Movies</i></b><span class="who"><span id="who">TV</span><span class="dot" id="dot"></span></span></div>
 <div id="browsehead">
  <label class="search"><svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/></svg><input id="q" placeholder="Search movies and TV shows" enterkeyhint="search" autocomplete="off" autocorrect="off"><button id="qx">&times;</button></label>
  <div class="chips" id="genres" style="display:none"></div>
 </div>
</div>
<div id="view"></div>
<div id="remote">
 <div class="lbl" style="margin-top:6px">Move around the TV</div>
 <div class="pad"><button class="u" data-k="up"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 15l6-6 6 6"/></svg></button><button class="dn" data-k="down"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg></button><button class="l" data-k="left"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M15 6l-6 6 6 6"/></svg></button><button class="r" data-k="right"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M9 6l6 6-6 6"/></svg></button><button class="ok" data-k="ok">OK</button></div>
 <div class="keys"><button data-k="back">Back</button><button data-k="play">Play / Pause</button><button data-tab="home">Home</button><button data-k="rw">&laquo; Rewind</button><button data-k="ff">Forward &raquo;</button><button data-k="back">Stop</button></div>
 <div class="lbl">Jump to a page on the TV</div>
 <div class="keys"><button data-tab="search">Search</button><button data-tab="movies">Movies</button><button data-tab="series">TV Shows</button><button data-tab="mylist">My List</button><button data-tab="phone">QR Code</button><button id="npopen">Now Playing</button></div>
</div>
<div class="dock">
 <div class="mini" id="mini"><div class="a" id="minia"></div><div class="t"><span id="minik">On the TV</span><b id="minit"></b></div>
  <button class="pp" data-k="play"><svg width="18" height="18" viewBox="0 0 24 24" fill="currentColor"><path d="M5 4l9 8-9 8zM16 4h3v16h-3z"/></svg></button></div>
 <div class="tabs" id="tabs"></div>
</div>
<div id="np"><div id="npbg"></div><div class="npin">
 <div class="nptop"><button class="rnd" id="npmin"><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg></button><span><i class="dot"></i><span id="npk">Playing on the TV</span></span><button class="rnd" id="nprem"><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="7" y="2" width="10" height="20" rx="3"/><circle cx="12" cy="9" r="2.5"/></svg></button></div>
 <div id="npart"></div><div id="npt"></div><div id="npf"></div><div id="npd"></div>
 <div class="ctl"><button data-k="rw"><svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M11 6v12L3 12zM21 6v12l-8-6z"/></svg></button>
  <button class="big" data-k="play"><svg width="34" height="34" viewBox="0 0 24 24" fill="currentColor"><path d="M5 4l9 8-9 8zM16 4h3v16h-3z"/></svg></button>
  <button data-k="ff"><svg width="24" height="24" viewBox="0 0 24 24" fill="currentColor"><path d="M13 6v12l8-6zM3 6v12l8-6z"/></svg></button></div>
 <div class="npx"><button id="npbrowse">Browse</button><button id="nprem2">Remote</button><button class="stop" data-k="back" id="npstop">Stop</button></div>
</div></div>
<div class="sheet-bg" id="sbg"></div><div class="sheet" id="sheet"></div><div class="toast" id="toast"></div>
<script>
var E=function(id){return document.getElementById(id)},view=E('view'),q=E('q'),T={},tab='home',genre='',seq=0,tm,sheetT=null,hub=null,hubType='tv',hubPage=1,npTitle='',npHidden=false;
var GEN=['Action','Adventure','Animation','Comedy','Crime','Documentary','Drama','Family','Fantasy','Horror','Mystery','Romance','Sci-Fi','Thriller','War','Western'];
var IC={home:'<path d="M3 11l9-8 9 8v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',movies:'<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/>',series:'<rect x="2" y="5" width="20" height="13" rx="2"/><path d="M8 21h8"/>',mylist:'<path d="M6 3h12v18l-6-4-6 4z"/>',remote:'<rect x="7" y="2" width="10" height="20" rx="3"/><circle cx="12" cy="9" r="2.5"/><path d="M12 15v3"/>'};
var NAV=[['home','Home'],['movies','Movies'],['series','TV Shows'],['mylist','My List'],['remote','Remote']];
function qs(o){return Object.keys(o).map(function(k){return k+'='+encodeURIComponent(o[k]==null?'':o[k])}).join('&')}
function api(p,o){return fetch(p+(o?'?'+qs(o):''),{cache:'no-store'}).then(function(r){if(!r.ok)throw 0;E('dot').className='dot';return r.json()}).catch(function(e){E('dot').className='dot off';throw e})}
function tq(t){return{id:t.id,type:t.type,name:t.name,poster:t.poster,backdrop:t.backdrop,year:t.year,tmdb:t.tmdb}}
function el(tag,cls,txt){var d=document.createElement(tag);if(cls)d.className=cls;if(txt!=null)d.textContent=txt;return d}
function bg(d,u){d.style.backgroundImage=u?'url("'+u.replace(/"/g,'')+'")':''}
function toast(m){var t=E('toast');t.textContent=m;t.className='toast on';clearTimeout(t._t);t._t=setTimeout(function(){t.className='toast'},2200)}
function buzz(){navigator.vibrate&&navigator.vibrate(8)}
function cover(t){T[t.id]=t;var b=el('button','c'),p=el('span','p');bg(p,t.poster);b.appendChild(p);b.appendChild(el('div','n',t.name));if(t.year)b.appendChild(el('div','y',t.year));b.onclick=function(){openSheet(t)};return b}
function head(title,kick){var h=el('h2',null,title);if(kick)h.appendChild(el('small',null,kick));return h}
function rail(title,kick,items,wide){var s=el('section');s.appendChild(head(title,kick));var r=el('div','rail');
 items.forEach(function(t){if(!wide)return r.appendChild(cover(t));T[t.id]=t;var b=el('button','w'),p=el('div','p');bg(p,t.backdrop||t.poster);var bar=el('div','bar'),i=el('i');i.style.width=Math.round((t.progress||0)*100)+'%';bar.appendChild(i);p.appendChild(bar);b.appendChild(p);b.appendChild(el('div','n',t.name));b.appendChild(el('div','s',t.label||''));b.onclick=function(){openSheet(t)};r.appendChild(b)});
 s.appendChild(r);return s}
function skel(title){var s=el('section');s.appendChild(head(title));var r=el('div','rail');for(var i=0;i<5;i++){var c=el('div','c');c.appendChild(el('span','p sk'));r.appendChild(c)}s.appendChild(r);return s}
function grid(list,empty,into){var box=into||view;if(!into)view.innerHTML='';if(!list.length){box.appendChild(el('div','empty',empty));return null}var g=el('div','grid');list.forEach(function(t){g.appendChild(cover(t))});box.appendChild(g);return g}
function tabs(){var n=E('tabs');n.innerHTML='';NAV.forEach(function(x){var b=el('button',tab==x[0]&&!hub?'on':'');b.innerHTML='<svg width="21" height="21" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">'+IC[x[0]]+'</svg>';b.appendChild(el('span',null,x[1]));
  b.onclick=function(){buzz();q.value='';E('qx').style.display='none';tab=x[0];genre='';hub=null;load()};n.appendChild(b)});
 var rem=tab=='remote';E('remote').style.display=rem?'block':'none';view.style.display=rem?'none':'block';E('browsehead').style.display=rem?'none':'block';
 var g=E('genres'),show=(tab=='movies'||tab=='series')&&!q.value&&!hub;g.style.display=show?'flex':'none';if(!show)return;g.innerHTML='';
 ['Popular'].concat(GEN).forEach(function(x){var v=x=='Popular'?'':x,b=el('button','chip'+(genre==v?' on':''),x);b.onclick=function(){genre=v;load()};g.appendChild(b)})}
function load(){tabs();var my=++seq;window.scrollTo(0,0);if(tab=='remote')return;
 if(q.value.trim().length>1){hub=null;view.innerHTML='';view.appendChild(skel('Searching'));return api('/search',{q:q.value.trim()}).then(function(l){if(my==seq){view.innerHTML='';view.appendChild(head('Results',l.length+' found'));grid(l,'Nothing found for that. Try another name.',view)}}).catch(fail)}
 if(hub)return hubView(my);
 if(tab=='home')return home(my);
 if(tab=='mylist')return api('/home').then(function(h){if(my==seq){view.innerHTML='';view.appendChild(head('My List',h.mylist.length+' saved'));grid(h.mylist,'Nothing saved yet. Open a title and tap My List.',view)}}).catch(fail);
 view.innerHTML='';view.appendChild(skel(tab=='movies'?'Movies':'TV Shows'));
 api('/catalog',{type:tab=='movies'?'movie':'series',id:'top',genre:genre}).then(function(l){if(my==seq)grid(l,'Nothing here right now.')}).catch(fail)}
function fail(){view.innerHTML='';view.appendChild(el('div','empty','Can not reach the TV. Make sure the phone is on the same wi-fi and ON NOW Movies is open.'))}
function hero(t){T[t.id]=t;var b=el('div','hero');bg(b,t.poster);var i=el('div','in');i.appendChild(el('div','k','Trending now'));i.appendChild(el('h1',null,t.name));
 var r=el('div','row'),p=el('button','btn pri'),d=el('button','btn','Details');p.innerHTML='<svg width="14" height="14" viewBox="0 0 24 24" fill="currentColor"><path d="M6 4l14 8-14 8z"/></svg><span>Play on TV</span>';
 p.onclick=function(e){e.stopPropagation();play(t)};d.onclick=function(e){e.stopPropagation();openSheet(t)};r.appendChild(p);r.appendChild(d);i.appendChild(r);b.appendChild(i);b.onclick=function(){openSheet(t)};return b}
function hubRow(list){var s=el('section');s.appendChild(head('Streaming services','Pick one'));var r=el('div','hubs');
 list.forEach(function(h){var b=el('button','hub');if(h.logo){var im=new Image();im.alt=h.name;im.onerror=function(){b.textContent=h.name};if(h.fill)im.className='fill';im.src=h.logo;b.appendChild(im)}else b.textContent=h.name;
  b.onclick=function(){buzz();hub=h;hubType=h.moviesOnly?'movie':'tv';hubPage=1;load()};r.appendChild(b)});s.appendChild(r);return s}
function home(my){view.innerHTML='';view.appendChild(skel('Trending Now'));
 api('/home').then(function(h){if(my!=seq)return;E('who').textContent=h.profile||'TV';view.innerHTML='';
  var top=el('div'),hubsBox=el('div'),tr=el('div');view.appendChild(top);view.appendChild(hubsBox);
  if(h.cw.length)view.appendChild(rail('Continue Watching','Pick up',h.cw,true));
  view.appendChild(tr);
  api('/trending').then(function(l){if(my!=seq||!l.length)return;top.appendChild(hero(l[0]));tr.appendChild(rail('Trending Now','This week',l.slice(1)))});
  api('/hubs').then(function(l){if(my==seq){hubsBox.appendChild(hubRow(l.networks));var s=hubRow(l.studios.concat(l.sets));s.firstChild.firstChild.textContent='Studios and box sets';hubsBox.appendChild(s)}}).catch(function(){});
  if(h.mylist.length)view.appendChild(rail('My List','',h.mylist));
  h.shelves.forEach(function(s){var d=el('div');d.appendChild(skel(s.title));view.appendChild(d);
   api('/catalog',{type:s.type,id:s.id}).then(function(l){if(my!=seq)return;d.innerHTML='';if(l.length)d.appendChild(rail(s.title,s.kicker,l.slice(0,20)))}).catch(function(){d.innerHTML=''})})
 }).catch(fail)}
function hubView(my){view.innerHTML='';var ph=el('div','pagehead'),bk=el('button','back');bk.innerHTML='<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M15 6l-6 6 6 6"/></svg>';bk.onclick=function(){hub=null;load()};ph.appendChild(bk);ph.appendChild(el('b',null,hub.name));view.appendChild(ph);
 if(!hub.moviesOnly){var sg=el('div','seg');[['tv','TV Shows'],['movie','Movies']].forEach(function(x){var b=el('button',hubType==x[0]?'on':'',x[1]);b.onclick=function(){hubType=x[0];hubPage=1;load()};sg.appendChild(b)});view.appendChild(sg)}
 var box=el('div');view.appendChild(box);box.appendChild(skel(''));var g=null,more=el('button','more','Load more');
 function page(){api('/hub',{kind:hub.kind,slug:hub.slug,region:hub.region,type:hubType,page:hubPage}).then(function(r){if(my!=seq)return;if(hubPage==1){box.innerHTML='';g=grid(r.items,'Nothing here right now.',box)}else if(g)r.items.forEach(function(t){g.appendChild(cover(t))});
   more.remove();if(hubPage<r.pages&&g){more.textContent='Load more';view.appendChild(more)}}).catch(fail)}
 more.onclick=function(){hubPage++;more.textContent='Loading';page()};page()}
function closeSheet(){E('sheet').className='sheet';E('sbg').className='sheet-bg';sheetT=null}
function play(t,ep,label){buzz();api('/play',Object.assign(tq(t),ep?{ep:ep}:{})).then(function(){toast('Playing '+t.name+(label?' '+label:'')+' on the TV');closeSheet();npHidden=false;poll()}).catch(function(){toast('Could not reach the TV')})}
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
  var sc=el('div','chips'),list=el('div'),sel=cur.season;sc.style.padding='18px 18px 4px';sc.style.margin='0 -18px';eps.appendChild(sc);eps.appendChild(list);
  function draw(){sc.innerHTML='';seasons.forEach(function(n){var b=el('button','chip'+(n==sel?' on':''),'Season '+n);b.onclick=function(){sel=n;draw()};sc.appendChild(b)});
   list.innerHTML='';m.episodes.filter(function(e){return e.season==sel}).forEach(function(e){var b=el('button','ep'+(e.id==m.resume?' cur':'')),p=el('span','p');bg(p,e.thumb||m.backdrop);b.appendChild(p);var tx=el('div');tx.appendChild(el('b',null,e.number+'. '+e.name));tx.appendChild(el('span',null,'Tap to play on the TV'));b.appendChild(tx);
    b.onclick=function(){play(t,e.id,'S'+e.season+' E'+e.number)};list.appendChild(b)})}
  draw()}).catch(function(){})}
E('sbg').onclick=closeSheet;
q.oninput=function(){E('qx').style.display=q.value?'block':'none';clearTimeout(tm);tm=setTimeout(function(){if(tab=='remote')tab='home';load()},380)};
q.onkeydown=function(e){if(e.key=='Enter')q.blur()};
E('qx').onclick=function(){q.value='';E('qx').style.display='none';load()};
function np(show){E('np').className=show?'on':''}
E('npmin').onclick=E('npbrowse').onclick=function(){npHidden=true;np(false)};
E('nprem').onclick=E('nprem2').onclick=function(){npHidden=true;np(false);tab='remote';hub=null;load()};
E('npstop').addEventListener('click',function(){npHidden=true;np(false)});
E('mini').onclick=function(e){if(e.target.closest('[data-k]'))return;npHidden=false;np(true)};
E('npopen').onclick=function(){if(npTitle){npHidden=false;np(true)}else toast('Nothing is playing on the TV')};
document.addEventListener('click',function(e){var b=e.target.closest('[data-k],[data-tab]');if(!b)return;buzz();
 if(b.dataset.k)fetch('/key?k='+b.dataset.k).catch(function(){});else api('/tab',{id:b.dataset.tab}).catch(function(){})});
function poll(){api('/state').then(function(s){var on=!!s.title;
  if(on){if(s.title!=npTitle)npHidden=false;npTitle=s.title;var k=s.loading?'Starting on the TV':'Playing on the TV';
   E('minit').textContent=s.title;E('minik').textContent=k;bg(E('minia'),s.poster||s.backdrop);
   E('npt').textContent=s.title;E('npk').textContent=k;E('npf').textContent=s.facts||'';E('npd').textContent=s.synopsis||'';bg(E('npart'),s.poster||s.backdrop);bg(E('npbg'),s.backdrop||s.poster);
   if(!npHidden)np(true)}
  else{npTitle='';np(false)}
  E('mini').className='mini'+(on&&npHidden?' on':'')}).catch(function(){})}
document.addEventListener('click',function(){var d=document.documentElement,f=d.requestFullscreen||d.webkitRequestFullscreen;if(f&&!document.fullscreenElement&&!document.webkitFullscreenElement){try{var r=f.call(d,{navigationUI:'hide'});if(r&&r.catch)r.catch(function(){})}catch(e){}}},{once:true});
setInterval(poll,2000);poll();load();
</script></body></html>"""
