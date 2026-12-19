/* The TV guide layout, shown on an iPad held sideways. Drawn 1280 across like the TV box app (activity_epg.xml). */
(function () {
  var O = window.OTG, esc = O.esc, qs = new URLSearchParams(location.search), vp = document.querySelector('meta[name=viewport]');
  var VP_TV = 'width=1280,user-scalable=no,viewport-fit=cover', land = window.matchMedia('(orientation: landscape)');
  var isTv = false, built = false, T = { cats: [], cat: '', list: [], sel: null, now: {}, shown: 0, rems: {} };
  var lo = Math.min(screen.width, screen.height), hi = Math.max(screen.width, screen.height), tablet = lo >= 600;
  function want() { if (O.guide) return false; if (qs.has('tv')) return qs.get('tv') === '1'; return land.matches && tablet; }
  /* The phone screens are drawn 390 across; on an iPad that would be hugely zoomed, so they get a wider canvas there. */
  function pw() { return tablet ? Math.round((land.matches ? hi : lo) / 1.45) : 390; }
  O.tv = function () { return isTv; };
  O.vp = function () { return isTv ? VP_TV : 'width=' + pw() + ',user-scalable=no,viewport-fit=cover'; };
  var P = function (d) { return '<svg viewBox="0 0 24 24">' + d + '</svg>'; };
  var IC = { home: P('<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>'), search: P('<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>'), refresh: P('<path d="M20 11a8 8 0 1 0-2.3 6.3M20 4v7h-7"/>'),
    lib: P('<path d="M6 3h12v18l-6-4-6 4z"/>'), back: P('<path d="M3 12a9 9 0 1 0 3-6.700L3 8M3 3v5h5M12 8v4l3 2"/>'), full: P('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
    gear: P('<circle cx="12" cy="12" r="3"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.900 4.900 7 7M17 17l2.100 2.100M4.900 19.100 7 17M17 7l2.100-2.100"/>'), out: P('<path d="M9 4H5a1 1 0 0 0-1 1v14a1 1 0 0 0 1 1h4M15 8l4 4-4 4M19 12H9"/>'),
    bell: P('<path d="M6 8a6 6 0 0 1 12 0c0 7 3 8 3 8H3s3-1 3-8M10 20a2 2 0 0 0 4 0"/>'), star: P('<path d="m12 3 2.7 5.6 6.1.8-4.5 4.2 1.2 6.1L12 16.8 6.500 19.700l1.200-6.100L3.200 9.400l6.100-.8z"/>'), x: P('<path d="M6 6l12 12M18 6 6 18"/>'), play: P('<path d="m7 4 13 8-13 8z" fill="currentColor"/>') };
  var tm = function (ms) { return new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }).replace(/\s?([ap])\.?m\.?/i, function (m, a) { return ' ' + a.toUpperCase() + 'M'; }); };
  var root = null, $ = function (s) { return root.querySelector('#tv ' + s); };

  var css = document.createElement('style');
  css.textContent = '#tvh{display:none}.tvmode #tvh{display:block}.tvmode #app{display:none}.tvsearch #pl.dock{display:none}' +
    '#tvtoast{position:fixed;left:50%;bottom:40px;transform:translate(-50%,20px);opacity:0;transition:all .25s;z-index:120;padding:12px 22px;border-radius:99px;background:rgba(21,27,51,.97);border:1px solid rgba(93,200,255,.5);color:#fff;font:600 15px Geist,system-ui,sans-serif;pointer-events:none;white-space:nowrap}#tvtoast.on{opacity:1;transform:translate(-50%,0)}';
  var CSS_TV = '*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}button{font:inherit;color:inherit;background:none;border:0}' +
    '#tv{display:flex;position:fixed;inset:0;z-index:50;background:#0A0F1A;color:#fff;font-family:Geist,system-ui,sans-serif;padding-left:env(safe-area-inset-left);-webkit-user-select:none;user-select:none;-webkit-font-smoothing:antialiased}' +
    '#tv svg{width:1em;height:1em;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round;flex:none}#tv .mo{font-family:GeistMono,monospace;font-weight:500;text-transform:uppercase}' +
    '#tv .rail{width:64px;flex:none;padding:20px 0;background:#0E1422;display:flex;flex-direction:column;align-items:center}#tv .rail .mk{color:#FF2535;font-weight:800;font-size:22px;letter-spacing:-.04em;text-shadow:0 0 14px rgba(255,37,53,.5);margin-bottom:38px}' +
    '#tv .rail button{width:44px;height:44px;border-radius:10px;font-size:22px;color:#E6EAF2;display:flex;align-items:center;justify-content:center;margin-bottom:14px;border:1px solid transparent}#tv .rail button:active{background:rgba(93,200,255,.1);border-color:#5DC8FF}' +
    '#tv .rail .ppv{font-size:13px;font-weight:800;letter-spacing:.06em;color:#fff;background:linear-gradient(180deg,#F32E4C,#CF1B36,#8A0E22);border-radius:10px}#tv .rail .gap{flex:1}' +
    '#tv main{flex:1;min-width:0;display:flex;flex-direction:column}' +
    '#tv .hero{height:280px;flex:none;position:relative;overflow:hidden}#tv .hero>i{position:absolute;inset:0;background:center/cover no-repeat}#tv .hero .a{background-color:rgba(10,15,26,.55)}#tv .hero .b{background:linear-gradient(90deg,#0A0F1A,rgba(10,15,26,.85),rgba(10,15,26,.2))}#tv .hero .c{top:auto;height:100px;background:linear-gradient(0deg,#0A0F1A,rgba(10,15,26,0))}' +
    '#tv .prev{position:absolute;left:32px;top:27.5px;width:400px;height:225px;padding:5px;border-radius:14px;background:#0A0F1A;border:1.5px solid #5C9CFF;box-shadow:0 0 0 2px rgba(58,182,255,.1)}#tv .prev>div{width:100%;height:100%;border-radius:9px;overflow:hidden;position:relative;background:#0A0F1A center/cover no-repeat;display:flex;align-items:center;justify-content:center}' +
    '#tv .prev img{max-width:46%;max-height:46%;object-fit:contain;filter:drop-shadow(0 6px 18px #000)}#tv .prev .hint{position:absolute;left:0;right:0;bottom:12px;text-align:center;font-size:11px;letter-spacing:.22em;color:#E6EAF2;text-shadow:0 1px 3px #000}#tv .prev .fd{position:absolute;left:0;right:0;bottom:0;height:80px;background:linear-gradient(0deg,#0A0F1A,rgba(10,15,26,0))}' +
    '#tv .clock{position:absolute;right:46px;top:20px;font-size:14px;color:#E6EAF2;text-transform:none}' +
    '#tv .ht{position:absolute;left:464px;right:280px;top:50%;transform:translateY(-50%)}#tv .ht .ey{font-size:13px;letter-spacing:.32em;color:#5DC8FF}#tv .ht h1{font-size:44px;font-weight:800;letter-spacing:-.03em;line-height:1.15;margin-top:4px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}' +
    '#tv .ht .nw{display:flex;align-items:center;margin-top:14px;font-size:12px;color:#5DC8FF;white-space:nowrap}#tv .ht .nw span{letter-spacing:.3em}#tv .ht .nw em{font-style:normal;letter-spacing:.18em;margin-left:12px}#tv .ht .nw b{font-family:Geist;text-transform:none;font-size:15px;font-weight:700;color:#E6EAF2;margin-left:14px;overflow:hidden;text-overflow:ellipsis}' +
    '#tv .ht p{margin-top:8px;font-size:13px;line-height:1.45;color:#9DA5B5;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden;min-height:0}#tv .ht .pg{width:460px;max-width:100%;height:3px;margin-top:14px;background:rgba(255,255,255,.1)}#tv .ht .pg i{display:block;height:100%;width:0;background:#5DC8FF}' +
    '#tv .ht .un{margin-top:12px;font-size:11px;letter-spacing:.24em;color:#7D8493;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}' +
    '#tv .cols{flex:1;min-height:0;display:flex;padding:4px 36px 14px}#tv .cols>div{display:flex;flex-direction:column;min-height:0}#tv .sc{flex:1;min-height:0;overflow-y:auto;-webkit-overflow-scrolling:touch}#tv .sc::-webkit-scrollbar{display:none}' +
    '#tv .side{width:220px;flex:none;margin-right:20px}#tv .won{height:54px;flex:none;margin-bottom:12px;padding:0 12px;border-radius:10px;display:flex;align-items:center;background:linear-gradient(90deg,#FF2535,#FF4A2C,#FF8C2A);border:1px solid #FFCFA1}' +
    '#tv .won i{width:14px;height:14px;border-radius:50%;background:#FF3B4A;box-shadow:0 0 0 3px rgba(255,255,255,.35);flex:none}#tv .won div{flex:1;margin-left:12px}#tv .won b{display:block;font-size:13px;font-weight:800;letter-spacing:.06em}#tv .won span{font-size:9px;letter-spacing:.22em;color:#F9E4D1}#tv .won em{font-style:normal;font-size:12px;letter-spacing:.14em}' +
    '#tv .shub{height:112px;flex:none;margin-bottom:18px;border-radius:14px;border:1px solid rgba(93,200,255,.33);background:#0A0F1A url(otg-live/sports.webp) center/cover;position:relative;overflow:hidden}#tv .shub:before{content:"";position:absolute;inset:0;background:linear-gradient(90deg,rgba(5,8,15,.94),rgba(5,8,15,.53),rgba(5,8,15,0))}' +
    '#tv .shub u{position:absolute;left:10px;top:10px;width:30px;height:22px;border-radius:7px;background:#FF2535;font-size:14px;font-weight:700;text-decoration:none;display:flex;align-items:center;justify-content:center}#tv .shub div{position:absolute;left:12px;bottom:10px}#tv .shub b{display:block;font-size:19px;font-weight:800;text-shadow:0 0 6px rgba(0,0,0,.8)}#tv .shub span{font-size:9px;letter-spacing:.14em;color:#5DC8FF}' +
    '#tv .lb{flex:none;padding-bottom:10px;font-size:10px;letter-spacing:.24em;color:#7D8493}#tv .cat{height:36px;margin-bottom:3px;padding:0 12px;border-radius:10px;background:rgba(255,255,255,.05);display:flex;align-items:center;font-size:12px;font-weight:500}#tv .cat span{flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tv .cat em{font-style:normal;font-size:10px;color:#9DA5B5;margin-left:6px}#tv .cat.on{background:#18253F;box-shadow:0 0 0 2px #5DC8FF inset}' +
    '#tv .mid{width:600px;flex:none;margin-right:20px}#tv .mh{display:flex;align-items:center;padding-bottom:10px;flex:none}#tv .mh span{flex:1;font-size:11px;letter-spacing:.28em;color:#5DC8FF}#tv .mh em{font-style:normal;font-size:10px;letter-spacing:.2em;color:#5DC8FF;padding:3px 8px;border-radius:6px;border:1px solid #5DC8FF;background:rgba(93,200,255,.1)}' +
    '#tv .ch{height:56px;margin-bottom:4px;padding:0 16px;border-radius:14px;background:#141C2A;border:1px solid rgba(255,255,255,.1);display:flex;align-items:center}#tv .ch.on{background:#1A2438;border:2px solid #5DC8FF;padding:0 15px}' +
    '#tv .ch .nm{width:44px;flex:none;text-align:center;font-size:17px;font-weight:700;letter-spacing:-.02em;color:#5DC8FF}#tv .ch .lg{width:40px;height:40px;flex:none;margin-left:8px;border-radius:10px;background:rgba(255,255,255,.1);display:flex;align-items:center;justify-content:center;overflow:hidden}#tv .ch .lg img{width:32px;height:32px;object-fit:contain}' +
    '#tv .ch .bd{flex:1;min-width:0;margin-left:12px}#tv .ch .bd b{display:block;font-size:14px;font-weight:800;letter-spacing:-.01em;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tv .ch .nt{display:flex;align-items:center;margin-top:2px;height:15px}#tv .ch .nt u{text-decoration:none;font-size:8px;font-weight:700;letter-spacing:.1em;padding:1px 5px;border-radius:3px;background:#FF2535;margin-right:6px}' +
    '#tv .ch .nt span{font-size:11px;font-weight:500;color:#9DA5B5;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tv .ch .pr{height:2px;margin-top:5px;background:rgba(255,255,255,.1)}#tv .ch .pr i{display:block;height:100%;width:0;background:#5DC8FF}' +
    '#tv .ch .fv{width:40px;height:40px;margin-left:8px;border-radius:50%;font-size:18px;color:#7D8493;display:none;align-items:center;justify-content:center;flex:none}#tv .ch.on .fv,#tv .ch .fv.on{display:flex}#tv .ch .fv.on{color:#FFC850}' +
    '#tv .gd{flex:1;min-width:0}#tv .gd .t1{flex:none;padding-bottom:3px;font-size:12px;letter-spacing:.3em;color:#5DC8FF}#tv .gd .t2{flex:none;padding-bottom:10px;font-size:10px;letter-spacing:.22em;color:#9DA5B5}' +
    '#tv .dh{display:inline-block;margin:10px 0 6px;padding:4px 10px;border-radius:4px;background:#0F1A30;border:1px solid #1E2A44;border-left:3px solid #5DC8FF;font-size:10px;letter-spacing:.22em;color:#5DC8FF}' +
    '#tv .gr{margin-bottom:3px;padding:5px 12px 6px;border-radius:14px;background:#141C2A;border:2px solid transparent}#tv .gr.set{background:#0E1A14;border-color:#5BD49A}#tv .gr div{display:flex;align-items:center}#tv .gr time{width:72px;flex:none;font-size:12px;letter-spacing:-.02em;color:#5DC8FF;text-transform:none}#tv .gr b{flex:1;margin-left:6px;font-size:12px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}' +
    '#tv .gr div+div{margin-top:2px;font-size:9px;letter-spacing:.2em;color:#7D8493}#tv .gr div+div svg{font-size:11px;margin-right:6px}#tv .gr.set div+div{color:#5BD49A}#tv .em{padding:26px 6px;font-size:13px;color:#7D8493;line-height:1.5}' +
    '#tv .so{position:absolute;left:64px;right:0;top:0;bottom:0;z-index:5;background:#0A0F1A;display:none;flex-direction:column;padding:28px 60px 14px}#tv .so.on{display:flex}#tv .so .sh{display:flex;align-items:center;font-size:12px;letter-spacing:.3em;color:#5DC8FF}#tv .so .sh span{flex:1}' +
    '#tv .so .in{height:56px;flex:none;margin:14px 0;padding:0 8px 0 18px;border-radius:14px;background:#141C2A;border:1px solid #5DC8FF;display:flex;align-items:center;font-size:20px;color:#9DA5B5}#tv .so input{flex:1;height:100%;margin:0 12px;background:none;border:0;outline:0;color:#fff;font:500 17px Geist,system-ui,sans-serif;-webkit-user-select:text;user-select:text}#tv .so .in button{width:44px;height:44px;font-size:20px;color:#fff;display:flex;align-items:center;justify-content:center}' +
    '#tv .sr{height:56px;margin-bottom:4px;padding:0 16px;border-radius:14px;background:#141C2A;border:1px solid rgba(255,255,255,.1);display:flex;align-items:center}#tv .sr .lg{width:40px;height:40px;flex:none;border-radius:10px;background:rgba(255,255,255,.1);display:flex;align-items:center;justify-content:center}#tv .sr .lg img{width:32px;height:32px;object-fit:contain}#tv .sr div+div{flex:1;min-width:0;margin-left:12px}#tv .sr b{display:block;font-size:14px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#tv .sr span{font-size:11px;color:#9DA5B5}#tv .sr em{font-style:normal;font-size:9px;letter-spacing:.14em;padding:2px 6px;border-radius:3px;background:#FF2535}';
  document.head.appendChild(css);
  var toastEl = document.createElement('div'); toastEl.id = 'tvtoast'; toastEl.setAttribute('data-testid', 'tv-toast'); document.body.appendChild(toastEl);
  O.tvSay = function (t) { toastEl.textContent = t; toastEl.classList.add('on'); clearTimeout(O.tvSay.t); O.tvSay.t = setTimeout(function () { toastEl.classList.remove('on'); }, 2400); };

  function build() {
    built = true;
    var host = document.createElement('div'); host.id = 'tvh'; root = host.attachShadow({ mode: 'open' }); root.innerHTML = '<style>' + CSS_TV + '</style>';
    var d = document.createElement('div'); d.id = 'tv'; d.setAttribute('data-testid', 'tv-guide');
    var rb = function (a, ic, cls) { return '<button data-r="' + a + '" class="' + (cls || '') + '" data-testid="rail-' + a + '">' + ic + '</button>'; };
    d.innerHTML = '<div class="rail"><div class="mk">V2</div>' + rb('home', IC.home) + rb('search', IC.search) + rb('refresh', IC.refresh) + rb('library', IC.lib) + rb('ppv', 'PPV', 'ppv') + rb('catchup', IC.back) + rb('fullscreen', IC.full) + '<div class="gap"></div>' + rb('settings', IC.gear) + rb('signout', IC.out) + '</div>' +
      '<main><div class="hero" data-testid="tv-hero"><i class="bg"></i><i class="a"></i><i class="b"></i><i class="c"></i><div class="prev" data-prev data-testid="tv-preview"><div><img alt=""><i class="fd"></i><span class="hint mo">Tap a channel to play</span></div></div><span class="clock mo" data-testid="tv-clock"></span>' +
      '<div class="ht"><span class="ey mo">Live TV</span><h1 data-testid="tv-hero-channel">Live TV</h1><div class="nw mo"><span>Now</span><em></em><b data-testid="tv-hero-title"></b></div><p></p><div class="pg"><i></i></div><div class="un mo"></div></div></div>' +
      '<div class="cols"><div class="side"><div class="won" data-r="whatson" data-testid="tv-whats-on"><i></i><div><b>WHAT\'S ON LIVE</b><span class="mo">Sports · right now</span></div><em class="mo">0</em></div>' +
      '<div class="shub" data-r="sports" data-testid="tv-sports-hub"><u>V2</u><div><b>Sports Hub</b><span class="mo">&amp; Replays · Scores · Catch up</span></div></div><div class="lb mo">Channel groups</div><div class="sc cats" data-testid="tv-categories"></div></div>' +
      '<div class="mid"><div class="mh"><span class="mo">Playing now</span><em class="mo" data-testid="tv-channel-count">0 channels</em></div><div class="sc chs" data-testid="tv-channels"></div></div>' +
      '<div class="gd"><div class="t1 mo">Coming up next</div><div class="t2 mo"></div><div class="sc gl" data-testid="tv-guide-list"></div></div></div></main>' +
      '<div class="so" data-testid="tv-search"><div class="sh mo"><span>Search</span><em style="font-style:normal"></em></div><div class="in">' + IC.search + '<input placeholder="Search every channel and every programme" autocomplete="off" enterkeyhint="search" data-testid="tv-search-input"><button data-r="search-close" data-testid="tv-search-close">' + IC.x + '</button></div><div class="sc res"></div></div>';
    root.appendChild(d); document.body.appendChild(host);
    d.addEventListener('click', click);
    $('.chs').addEventListener('scroll', function () { var e = $('.chs'); if (e.scrollTop + e.clientHeight > e.scrollHeight - 400) more(); }, { passive: true });
    var st = 0; $('.so input').addEventListener('input', function () { clearTimeout(st); st = setTimeout(search, 320); });
    setInterval(tick, 30000); tick();
    try { T.rems = JSON.parse(localStorage.getItem('otg-live-rem')) || {}; } catch (e) { }
    O.bootP.then(function (b) {
      T.boot = b; cats();
      var last = null; try { last = JSON.parse(localStorage.getItem('otg-live-last')); } catch (e) { }
      var start = last && T.cats.some(function (c) { return c.id === last.c; }) ? last.c : (T.cats.filter(function (c) { return c.n > 1 && c.id !== '__fav__'; })[0] || T.cats[0] || {}).id;
      pick(start, last && last.id);
    });
    fetch('/api/sportshub/live?tier=3').then(function (r) { return r.json(); }).then(function (s) { $('.won em').textContent = ((s && s.games) || []).filter(function (g) { return g.state === 'in'; }).length; }).catch(function () { });
  }
  function tick() {
    var n = new Date(); $('.clock').textContent = tm(n.getTime()); $('.gd .t2').textContent = n.toLocaleDateString([], { weekday: 'short', day: 'numeric', month: 'short' }) + '  ·  ' + tm(n.getTime());
    if (isTv && T.shown) nowFor(T.list.slice(0, T.shown), true);
  }
  function cats() {
    var f = O.favs().length; T.cats = (f ? [{ id: '__fav__', name: '★  Favourites', n: f }] : []).concat(T.boot.cats);
    $('.cats').innerHTML = T.cats.map(function (c) { return '<div class="cat' + (c.id === T.cat ? ' on' : '') + '" data-cat="' + esc(c.id) + '" data-testid="tv-cat-' + esc(c.id) + '"><span>' + esc(c.name) + '</span><em class="mo">' + c.n + '</em></div>'; }).join('');
  }
  function listFor(cat) {
    if (cat === '__fav__') { var f = O.favs(); return f.length ? O.get('/channels?ids=' + encodeURIComponent(f.join(','))).then(function (l) { l.forEach(function (c) { O.C[c.id] = c; }); return O.lists.__fav__ = l; }) : Promise.resolve([]); }
    if (O.lists[cat]) return Promise.resolve(O.lists[cat]);
    return O.get('/channels?cat=' + encodeURIComponent(cat)).then(function (l) { l.forEach(function (c) { O.C[c.id] = c; }); return O.lists[cat] = l; });
  }
  function pick(cat, selId, thenPlay) {
    T.cat = cat; Array.prototype.forEach.call(root.querySelectorAll('#tv .cat'), function (e) { e.classList.toggle('on', e.dataset.cat === cat); });
    $('.chs').innerHTML = '<div class="em">Loading channels</div>';
    return listFor(cat).then(function (l) {
      if (T.cat !== cat) return; T.list = l; T.shown = 0; $('.chs').innerHTML = ''; $('.chs').scrollTop = 0; $('[data-testid=tv-channel-count]').textContent = l.length + ' channels';
      if (!l.length) { $('.chs').innerHTML = '<div class="em">No channels in this group.</div>'; return; }
      var i = Math.max(0, l.findIndex(function (c) { return c.id === selId; })); while (T.shown <= i) more();
      select(l[i], thenPlay); var row = $('.ch.on'); if (row && i > 4) $('.chs').scrollTop = row.offsetTop - $('.chs').offsetTop - 120;
    }).catch(function () { $('.chs').innerHTML = '<div class="em">Channels are not loading. Check the internet.</div>'; });
  }
  function more() {
    var part = T.list.slice(T.shown, T.shown + 60); if (!part.length) return; var base = T.shown; T.shown += part.length;
    $('.chs').insertAdjacentHTML('beforeend', part.map(function (c, k) {
      return '<div class="ch" data-ch="' + esc(c.id) + '" data-testid="tv-channel-' + esc(c.id) + '"><span class="nm">' + esc(c.l || base + k + 1) + '</span><span class="lg">' + (c.g ? '<img src="' + esc(c.g) + '" loading="lazy" alt="" onerror="this.remove()">' : '') + '</span><div class="bd"><b>' + esc(c.n) + '</b><div class="nt"></div><div class="pr"><i></i></div></div><button class="fv' + (O.favs().indexOf(c.id) >= 0 ? ' on' : '') + '" data-fav="' + esc(c.id) + '" data-testid="tv-fav-' + esc(c.id) + '">' + IC.star + '</button></div>';
    }).join(''));
    nowFor(part);
  }
  function paintNow(id) {
    var e = root.querySelector('#tv .ch[data-ch="' + CSS.escape(id) + '"]'), v = T.now[id], cur = v && v[0]; if (!e) return;
    e.querySelector('.nt').innerHTML = cur ? '<u>NOW</u><span>' + esc(cur[0]) + '</span>' : '<span>' + (v && v[1] ? 'Next  ' + tm(v[1][1]) + '  ' + esc(v[1][0]) : '') + '</span>';
    e.querySelector('.pr i').style.width = cur ? Math.max(0, Math.min(1, (Date.now() - cur[1]) / Math.max(1, cur[2] - cur[1]))) * 100 + '%' : '0';
    if (T.sel && T.sel.id === id) hero();
  }
  function nowFor(list, quiet) {
    for (var i = 0; i < list.length; i += 100) (function (part) {
      O.get('/now?ids=' + encodeURIComponent(part.map(function (c) { return c.id; }).join(','))).then(function (d) { part.forEach(function (c) { T.now[c.id] = d[c.id] || [null]; paintNow(c.id); }); }).catch(function () { });
    })(list.slice(i, i + 100));
  }
  function hero() {
    var c = T.sel; if (!c) return; var v = T.now[c.id] || [], cur = v[0], nx = v[1], cat = (T.boot.cats.filter(function (x) { return x.id === c.c; })[0] || {}).name || 'Live TV';
    $('.ht .ey').textContent = cat; $('.ht h1').textContent = c.n;
    $('.ht .nw').style.visibility = cur ? '' : 'hidden'; $('.ht .nw em').textContent = cur ? tm(cur[1]) + ' – ' + tm(cur[2]) : ''; $('.ht .nw b').textContent = cur ? cur[0] : '';
    $('.ht p').textContent = cur ? cur[3] || '' : 'No guide information for this channel. You can still watch it live.';
    $('.ht .pg i').style.width = cur ? Math.max(0, Math.min(1, (Date.now() - cur[1]) / Math.max(1, cur[2] - cur[1]))) * 100 + '%' : '0';
    $('.ht .un').textContent = nx ? 'Up next  ·  ' + tm(nx[1]) + '  ·  ' + nx[0] : '';
    var img = $('.prev img'); if (c.g) { if (img.getAttribute('src') !== c.g) img.src = c.g; img.style.display = ''; } else img.style.display = 'none';
    var want = cur ? cur[0] : '';
    if (T.artFor !== c.id + want) {
      T.artFor = c.id + want; $('.hero .bg').style.backgroundImage = ''; $('.prev>div').style.backgroundImage = '';
      if (want) fetch('/api/epg/art?title=' + encodeURIComponent(want)).then(function (r) { return r.json(); }).then(function (o) { var u = o.backdrop || o.poster; if (u && T.artFor === c.id + want) { $('.hero .bg').style.backgroundImage = 'url("' + u + '")'; $('.prev>div').style.backgroundImage = 'linear-gradient(rgba(10,15,26,.45),rgba(10,15,26,.45)),url("' + u + '")'; } }).catch(function () { });
    }
  }
  var dayName = function (ms) { var d = new Date(ms), t = new Date(), x = Math.round((new Date(d.getFullYear(), d.getMonth(), d.getDate()) - new Date(t.getFullYear(), t.getMonth(), t.getDate())) / 86400000); return (x === 0 ? 'Today' : x === 1 ? 'Tomorrow' : d.toLocaleDateString([], { weekday: 'short' })) + '  ·  ' + d.toLocaleDateString([], { day: 'numeric', month: 'short' }); };
  function guide(c) {
    $('.gl').innerHTML = '<div class="em">Loading the guide</div>';
    O.get('/epg/' + encodeURIComponent(c.id)).then(function (l) {
      if (T.sel !== c) return; var now = Date.now(), up = l.filter(function (p) { return p[1] > now; }), day = dayName(now), h = '';
      if (!up.length) { $('.gl').innerHTML = '<div class="em">No guide information for this channel.</div>'; return; }
      up.forEach(function (p) { var dn = dayName(p[1]), key = c.id + ':' + p[1], on = !!T.rems[key]; if (dn !== day) { day = dn; h += '<div><span class="dh mo">' + esc(dn) + '</span></div>'; }
        h += '<div class="gr' + (on ? ' set' : '') + '" data-rem="' + esc(key) + '" data-t="' + esc(p[0]) + '" data-s="' + p[1] + '" data-e="' + p[2] + '" data-testid="tv-guide-row-' + p[1] + '"><div><time class="mo">' + tm(p[1]) + '</time><b>' + esc(p[0]) + '</b></div><div class="mo">' + IC.bell + '<span>' + (on ? 'Reminder set' : 'Tap to set reminder') + '</span></div></div>'; });
      $('.gl').innerHTML = h; $('.gl').scrollTop = 0;
    }).catch(function () { $('.gl').innerHTML = '<div class="em">The guide is not loading.</div>'; });
  }
  function select(c, thenPlay) {
    var same = T.sel && T.sel.id === c.id; T.sel = c;
    Array.prototype.forEach.call(root.querySelectorAll('#tv .ch'), function (e) { e.classList.toggle('on', e.dataset.ch === c.id); });
    hero(); if (!same) guide(c);
    if (thenPlay) { var p = O.playing(); if (p && p.ch.id === c.id) { if (p.dock) O.expand(); } else O.play(c.id, T.cat, true); }
  }
  O.onTune = function (c) { if (!built) return; var e = root.querySelector('#tv .ch[data-ch="' + CSS.escape(c.id) + '"]'); if (e && (!T.sel || T.sel.id !== c.id)) { select(c); if (e.scrollIntoView) e.scrollIntoView({ block: 'nearest' }); } $('.prev .hint').style.display = 'none'; };
  O.onDock = function (c) { if (built) $('.prev .hint').style.display = c ? 'none' : ''; };
  function search() {
    var q = $('.so input').value.trim(), e = $('.so .res');
    if (q.length < 2) { e.innerHTML = '<div class="em">Start typing to search every channel and every programme.</div>'; $('.so .sh em').textContent = ''; return; }
    O.get('/search?q=' + encodeURIComponent(q)).then(function (d) {
      if ($('.so input').value.trim() !== q) return; var now = Date.now(); d.ch.forEach(function (c) { O.C[c.id] = c; }); d.pr.forEach(function (x) { O.C[x.c.id] = x.c; });
      $('.so .sh em').textContent = (d.ch.length + d.pr.length) + ' results';
      var lg = function (c) { return '<div class="lg">' + (c.g ? '<img src="' + esc(c.g) + '" loading="lazy" alt="" onerror="this.remove()">' : '') + '</div>'; };
      e.innerHTML = d.pr.map(function (x) { var on = x.p[1] <= now; return '<div class="sr" data-go="' + esc(x.c.id) + '">' + lg(x.c) + '<div><b>' + esc(x.p[0]) + '</b><span>' + (on ? 'On now' : dayName(x.p[1]).split('  ')[0] + ' ' + tm(x.p[1])) + '  ·  ' + esc(x.c.n) + '</span></div>' + (on ? '<em class="mo">Live</em>' : '') + '</div>'; }).join('') +
        d.ch.map(function (c) { return '<div class="sr" data-go="' + esc(c.id) + '">' + lg(c) + '<div><b>' + esc(c.n) + '</b><span>Channel</span></div></div>'; }).join('') || '<div class="em">Nothing found for "' + esc(q) + '".</div>';
    }).catch(function () { });
  }
  function click(e) {
    var t = e.target, q = function (s) { return t.closest(s); }, x;
    if (x = q('[data-fav]')) { var on = window.Box.fav(x.dataset.fav); x.classList.toggle('on', on); O.tvSay(on ? 'Added to Favourites' : 'Removed from Favourites'); cats(); return; }
    if (x = q('[data-ch]')) { var c = O.C[x.dataset.ch]; if (c) select(c, true); return; }
    if (x = q('[data-cat]')) return pick(x.dataset.cat);
    if (x = q('[data-prev]')) { if (T.sel) select(T.sel, true); return; }
    if (x = q('[data-rem]')) { var id = x.dataset.rem.split(':')[0], set = window.Box.remind(id, x.dataset.t, x.dataset.s, x.dataset.e); if (set) T.rems[x.dataset.rem] = 1; else delete T.rems[x.dataset.rem]; x.classList.toggle('set', set); x.querySelector('span').textContent = set ? 'Reminder set' : 'Tap to set reminder'; return; }
    if (x = q('[data-go]')) { var g = O.C[x.dataset.go]; (document.documentElement.classList.remove('tvsearch'), $('.so').classList.remove('on')); if (g) pick(g.c, g.id, true); return; }
    if (x = q('[data-r]')) {
      var a = x.dataset.r;
      if (a === 'home') { (document.documentElement.classList.remove('tvsearch'), $('.so').classList.remove('on')); $('.chs').scrollTop = 0; $('.cats').scrollTop = 0; }
      else if (a === 'search') { document.documentElement.classList.add('tvsearch'); $('.so').classList.add('on'); search(); setTimeout(function () { $('.so input').focus(); }, 100); }
      else if (a === 'search-close') (document.documentElement.classList.remove('tvsearch'), $('.so').classList.remove('on'));
      else if (a === 'refresh') location.reload();
      else if (a === 'library') { if (O.favs().length) { cats(); pick('__fav__'); } else O.tvSay('No favourites yet. Tap a channel, then its star.'); }
      else if (a === 'ppv') { var p = T.boot.cats.filter(function (c) { return /ppv|pay.per.view|box office/i.test(c.name); })[0]; if (p) { pick(p.id); var el = root.querySelector('#tv .cat.on'); if (el) el.scrollIntoView({ block: 'center' }); } else O.tvSay('No pay-per-view group on the list right now'); }
      else if (a === 'fullscreen') { if (T.sel) { var pl = O.playing(); if (pl && pl.dock) O.expand(); else if (!pl) O.play(T.sel.id, T.cat); } }
      else if (a === 'settings') O.settings(); else if (a === 'signout') O.signOut();
      else if (a === 'catchup') window.Box.open('catchup'); else window.Box.open('sports');
    }
  }
  function mode() {
    var w = want(); if (w === isTv && (!w || built)) { O.fit(); return; }
    isTv = w; document.documentElement.classList.toggle('tvmode', w);
    if (w && !built) build(); else if (w && built) { cats(); }
    O.fit();
    if (!w && window.onResume) window.onResume();
  }
  land.addEventListener ? land.addEventListener('change', mode) : land.addListener(mode);
  window.addEventListener('orientationchange', function () { setTimeout(mode, 250); });
  mode();
})();
