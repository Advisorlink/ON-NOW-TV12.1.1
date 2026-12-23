/* Live TV in a phone or tablet browser: Catch Up, and the Sports Hub's standings, teams and replays. */
(function () {
  var OTG = window.OTG, esc = OTG.esc, API = '/api/ioslive', HUB = '/api/sportshub';
  function LS(k, v) { try { if (v === undefined) return localStorage.getItem('otg-' + k); localStorage.setItem('otg-' + k, v); } catch (e) { } return null; }
  function J(k, d) { try { return JSON.parse(LS(k)) || d; } catch (e) { return d; } }
  var hub = function (path) { return fetch(HUB + path).then(function (r) { if (!r.ok) throw new Error('http ' + r.status); return r.json(); }); };
  var P = function (d) { return '<svg viewBox="0 0 24 24" style="width:1em;height:1em;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round">' + d + '</svg>'; };
  var IC = { back: P('<path d="m15 6-6 6 6 6"/>'), play: P('<path d="m7 4 13 8-13 8z" fill="currentColor"/>'), pause: P('<path d="M7 4v16M17 4v16" stroke-width="3.2"/>'), star: P('<path d="m12 3 2.7 5.6 6.1.8-4.5 4.2 1.2 6.1L12 16.8 6.5 19.7l1.2-6.1L3.2 9.4l6.1-.8z"/>'),
    rw: P('<path d="M11 6 5 12l6 6M19 6l-6 6 6 6"/>'), ff: P('<path d="m13 6 6 6-6 6M5 6l6 6-6 6"/>'), vol: P('<path d="M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6"/>'), mute: P('<path d="M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6"/>'),
    full: P('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'), air: P('<path d="M5 17H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-1M12 15l5 6H7z"/>'), search: P('<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>'), clock: P('<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>') };

  var css = document.createElement('style');
  css.textContent =
    '.mo{position:fixed;inset:0;z-index:70;background:#060914;color:#fff;font-family:Geist,system-ui,sans-serif;display:flex;flex-direction:column;padding-top:env(safe-area-inset-top);background:linear-gradient(180deg,#2a1608 0,rgba(42,22,8,0) 240px),#060914}' +
    '.mo .m-mh{display:flex;align-items:center;gap:12px;padding:12px calc(16px + env(safe-area-inset-right)) 10px calc(16px + env(safe-area-inset-left))}.mo .m-mh h2{flex:1;min-width:0;font-size:22px;font-weight:800;letter-spacing:-.02em;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.mo .m-mh span{display:block;font:500 10px GeistMono,monospace;letter-spacing:.16em;text-transform:uppercase;color:rgba(255,255,255,.55)}' +
    '.mo .m-rb{width:42px;height:42px;flex:none;border-radius:50%;display:flex;align-items:center;justify-content:center;font-size:20px;background:rgba(255,255,255,.1);color:#fff;border:0}' +
    '.mo .m-mb{flex:1;overflow-y:auto;-webkit-overflow-scrolling:touch;padding:4px calc(16px + env(safe-area-inset-right)) calc(28px + env(safe-area-inset-bottom)) calc(16px + env(safe-area-inset-left))}.mo .m-mb>*{max-width:860px;margin-left:auto;margin-right:auto}' +
    '.mo .m-tabs,.mo .m-chips{display:flex;gap:8px;overflow-x:auto;scrollbar-width:none;padding:2px 0 12px}.mo .m-tabs::-webkit-scrollbar,.mo .m-chips::-webkit-scrollbar{display:none}' +
    '.mo .m-tabs{padding:0 calc(16px + env(safe-area-inset-right)) 10px calc(16px + env(safe-area-inset-left))}.mo .m-tabs button{flex:1;height:42px;border-radius:99px;font-weight:700;font-size:14px;color:rgba(255,255,255,.75);background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.1);white-space:nowrap;padding:0 14px}.mo .m-tabs button.on{color:#fff;background:linear-gradient(180deg,#ffb23e 0,#ff7a1a 52%,#f0530a 100%);border-color:transparent}' +
    '.mo .m-chips button{flex:none;height:36px;padding:0 14px;border-radius:99px;font-weight:600;font-size:13px;color:rgba(255,255,255,.8);background:rgba(255,255,255,.07);border:1px solid rgba(255,255,255,.1);white-space:nowrap}.mo .m-chips button.on{color:#07101C;background:#FFC350;border-color:transparent}' +
    '.mo .m-sec{display:flex;align-items:baseline;gap:10px;margin:14px auto 8px;font-size:17px;font-weight:800}.mo .m-sec span{font:500 10px GeistMono,monospace;letter-spacing:.14em;text-transform:uppercase;color:rgba(255,255,255,.5)}' +
    '.mo .m-rw{display:flex;align-items:center;gap:12px;padding:11px 12px;margin-bottom:8px;border-radius:16px;background:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.07);text-align:left;width:100%;color:#fff}.mo .m-rw:active{background:rgba(255,255,255,.1)}' +
    '.mo .m-rw .m-lg{width:46px;height:46px;flex:none;border-radius:12px;background:rgba(255,255,255,.08);display:flex;align-items:center;justify-content:center;overflow:hidden;font-size:20px;color:rgba(255,255,255,.6)}.mo .m-rw .m-lg img{width:100%;height:100%;object-fit:contain}' +
    '.mo .m-rw .m-tx{flex:1;min-width:0}.mo .m-rw b{display:block;font-size:15px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.mo .m-rw i{display:block;font-style:normal;font-size:12.5px;color:rgba(255,255,255,.6);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px}.mo .m-rw em{font-style:normal;flex:none;font-size:18px;color:#FFC350}' +
    '.mo .m-em{text-align:center;padding:38px 20px;font-size:14px;line-height:1.5;color:rgba(255,255,255,.6)}.mo .m-em b{display:block;font-size:17px;color:#fff;margin-bottom:4px}' +
    '.mo .m-sp{width:38px;height:38px;margin:40px auto;border-radius:50%;border:3px solid rgba(255,255,255,.18);border-top-color:#FF7A1A;animation:plsp .8s linear infinite}' +
    '.mo table{width:100%;border-collapse:collapse;font-size:13.5px;margin-bottom:18px}.mo th{font:500 10px GeistMono,monospace;letter-spacing:.1em;color:rgba(255,255,255,.5);text-align:right;padding:6px 6px}.mo td{padding:9px 6px;text-align:right;border-top:1px solid rgba(255,255,255,.07);white-space:nowrap}.mo td.m-tm,.mo th.m-tm{text-align:left;width:99%;max-width:0;overflow:hidden;text-overflow:ellipsis}.mo td.m-tm img{width:22px;height:22px;object-fit:contain;vertical-align:middle;margin-right:8px}.mo td.m-rk{color:rgba(255,255,255,.5);text-align:left;padding-right:2px}.mo td.m-pt{font-weight:800;color:#FFC350}.mo tr.m-me td{background:rgba(255,122,26,.14)}' +
    '.mo input{width:100%;height:48px;padding:0 16px;border-radius:14px;border:1px solid rgba(255,255,255,.16);background:rgba(255,255,255,.06);color:#fff;font:500 16px Geist,system-ui,sans-serif;outline:0;margin-bottom:12px;-webkit-user-select:text;user-select:text}.mo input:focus{border-color:#FF7A1A}' +
    '.mo .m-th{display:flex;align-items:center;gap:14px;margin:4px auto 14px}.mo .m-th img{width:72px;height:72px;object-fit:contain;flex:none}.mo .m-th div{flex:1;min-width:0}.mo .m-th b{display:block;font-size:24px;font-weight:800;letter-spacing:-.02em}.mo .m-th i{display:block;font-style:normal;font-size:13px;color:rgba(255,255,255,.65);margin-top:3px}' +
    '.mo .m-pill{height:42px;padding:0 18px;border-radius:99px;font-weight:700;font-size:14px;color:#fff;background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.16);display:inline-flex;align-items:center;gap:8px;flex:none}.mo .m-pill.on{color:#07101C;background:#FFC350;border-color:transparent}.mo .m-pill.m-go{background:linear-gradient(180deg,#ffb23e 0,#ff7a1a 52%,#f0530a 100%);border-color:transparent}' +
    '.mo .m-gm{display:flex;align-items:center;gap:10px}.mo .m-gm .m-sc{flex:none;font-size:17px;font-weight:800;min-width:20px;text-align:right}.mo .m-gm img{width:26px;height:26px;object-fit:contain;flex:none}.mo .m-gt{flex:1;min-width:0}.mo .m-gt div{display:flex;align-items:center;gap:8px;font-size:14.5px;font-weight:600;padding:2px 0}.mo .m-gt div span{flex:1;min-width:0;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.mo .m-gt div.w span{font-weight:800}.mo .m-gw{flex:none;width:86px;text-align:right;font-size:12px;line-height:1.35;color:rgba(255,255,255,.6)}.mo .m-gw b{display:block;font-size:12px;color:#fff}' +
    '.mo .m-st{display:grid;grid-template-columns:repeat(auto-fill,minmax(96px,1fr));gap:8px;margin-bottom:6px}.mo .m-st div{padding:10px 12px;border-radius:14px;background:rgba(255,255,255,.05)}.mo .m-st b{display:block;font-size:19px;font-weight:800}.mo .m-st span{font:500 9.5px GeistMono,monospace;letter-spacing:.1em;text-transform:uppercase;color:rgba(255,255,255,.5)}' +
    '.mo .m-tg{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:8px}.mo .m-tg .m-rw{margin:0}.mo .m-tg .m-rw .m-lg{width:34px;height:34px;background:none}' +
    '.mo .m-day{font:500 10.5px GeistMono,monospace;letter-spacing:.14em;text-transform:uppercase;color:#FFC350;margin:16px auto 8px}' +
    '.mo .m-bar{height:3px;border-radius:9px;background:rgba(255,255,255,.14);margin-top:7px;overflow:hidden}.mo .m-bar u{display:block;height:100%;background:#FF7A1A}' +
    '.mo.m-sub{z-index:72}.mo.m-sheet{z-index:74;background:rgba(4,6,14,.72);justify-content:flex-end;padding:0}.mo.m-sheet>div{max-height:86%;overflow-y:auto;padding:22px 20px calc(22px + env(safe-area-inset-bottom));border-radius:24px 24px 0 0;background:#0c1022;border-top:1px solid rgba(255,255,255,.1);width:100%;max-width:560px;margin:0 auto}.mo.m-sheet p{font-size:13.5px;line-height:1.55;color:rgba(255,255,255,.7);margin:10px 0 14px}.mo.m-sheet h3{font-size:21px;font-weight:800;letter-spacing:-.02em;margin-top:4px}.mo.m-sheet .m-pill{width:100%;justify-content:center;height:48px;margin-top:10px;font-size:15px}' +
    '#pp{position:fixed;inset:0;z-index:100;background:#000;color:#fff;font-family:Geist,system-ui,sans-serif;-webkit-user-select:none;user-select:none}#pp video{position:absolute;inset:0;width:100%;height:100%;object-fit:contain;background:#000}' +
    '#pp .p-c{position:absolute;inset:0;display:flex;flex-direction:column;justify-content:space-between;background:linear-gradient(180deg,rgba(0,0,0,.75),transparent 28%,transparent 58%,rgba(0,0,0,.88));transition:opacity .25s}#pp.hide .p-c{opacity:0;pointer-events:none}' +
    '#pp .p-t{display:flex;align-items:center;gap:12px;padding:calc(12px + env(safe-area-inset-top)) calc(14px + env(safe-area-inset-right)) 0 calc(14px + env(safe-area-inset-left))}#pp .p-t div{flex:1;min-width:0}#pp .p-t b{display:block;font-size:17px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#pp .p-t span{display:block;font-size:13px;color:rgba(255,255,255,.75);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px}' +
    '#pp button{width:46px;height:46px;border-radius:50%;display:flex;align-items:center;justify-content:center;font-size:21px;background:rgba(255,255,255,.14);flex:none;color:#fff;border:0}#pp .p-m{display:flex;align-items:center;justify-content:center;gap:30px}#pp .p-m button{width:58px;height:58px;font-size:25px;position:relative}#pp .p-m button small{position:absolute;bottom:-17px;left:0;right:0;font-size:10px;font-weight:600;color:rgba(255,255,255,.8)}#pp .p-m .p-pp{width:76px;height:76px;font-size:34px;background:rgba(255,255,255,.22)}' +
    '#pp .p-b{padding:0 calc(16px + env(safe-area-inset-right)) calc(14px + env(safe-area-inset-bottom)) calc(16px + env(safe-area-inset-left))}#pp .p-b .p-r{display:flex;align-items:center;gap:10px}#pp .p-b .p-r+.p-r{margin-top:8px}#pp .m-tm{font-size:12.5px;font-variant-numeric:tabular-nums;color:rgba(255,255,255,.85);min-width:50px}#pp .m-tm.p-e{text-align:right}#pp .m-tag{font:500 10px GeistMono,monospace;letter-spacing:.16em;padding:6px 11px;border-radius:99px;background:#FF7A1A;margin-right:auto}' +
    '#pp input[type=range]{flex:1;min-width:0;height:30px;margin:0;background:none;-webkit-appearance:none;appearance:none}#pp input[type=range]::-webkit-slider-runnable-track{height:5px;border-radius:9px;background:linear-gradient(90deg,#FF7A1A var(--f,0%),rgba(255,255,255,.25) var(--f,0%))}#pp input[type=range]::-webkit-slider-thumb{-webkit-appearance:none;width:18px;height:18px;border-radius:50%;background:#fff;margin-top:-6.5px}#pp input[type=range]::-moz-range-track{height:5px;border-radius:9px;background:rgba(255,255,255,.25)}#pp input[type=range]::-moz-range-progress{height:5px;border-radius:9px;background:#FF7A1A}#pp input[type=range]::-moz-range-thumb{width:18px;height:18px;border:0;border-radius:50%;background:#fff}' +
    '#pp .m-msg{position:absolute;left:0;right:0;top:50%;transform:translateY(-50%);text-align:center;font-size:15px;font-weight:600;pointer-events:none;padding:0 30px;text-shadow:0 1px 8px #000}#pp .m-msg .m-sp{width:44px;height:44px;margin:0 auto 12px;border-radius:50%;border:3px solid rgba(255,255,255,.2);border-top-color:#FF7A1A;animation:plsp .8s linear infinite}' +
    '#pp iframe{position:absolute;inset:0;width:100%;height:100%;border:0;background:#000}#pp .p-ix{position:absolute;left:calc(12px + env(safe-area-inset-left));top:calc(12px + env(safe-area-inset-top));z-index:2}';
  document.head.appendChild(css);

  /* ---------- pages that sit on top of the app, newest last ---------- */
  var stack = [];
  function push(el, onClose) { document.body.appendChild(el); stack.push({ el: el, onClose: onClose }); try { history.pushState({ mo: stack.length }, ''); } catch (e) { } return el; }
  function pop() { var x = stack.pop(); if (!x) return false; x.el.remove(); if (x.onClose) x.onClose(); return true; }
  function closeTop() { if (history.state && history.state.mo) history.back(); else pop(); }
  OTG.back = function () { if (pp) { closePast(); return true; } return pop(); };
  function page(title, kicker, cls) {
    var d = document.createElement('div'); d.className = 'mo ' + (cls ? 'm-' + cls : '');
    d.innerHTML = '<div class="m-mh"><button class="m-rb" data-x data-testid="more-back">' + IC.back + '</button><div style="flex:1;min-width:0"><span>' + esc(kicker || '') + '</span><h2 data-testid="more-title">' + esc(title) + '</h2></div><div class="m-ha"></div></div><div class="m-hx"></div><div class="m-mb"></div>';
    d.addEventListener('click', function (e) { if (e.target.closest('[data-x]')) closeTop(); });
    return d;
  }
  function sheet(html, tag) {
    var d = document.createElement('div'); d.className = 'mo m-sheet'; d.setAttribute('data-testid', tag); d.innerHTML = '<div>' + html + '</div>';
    d.addEventListener('click', function (e) { if (e.target === d || e.target.closest('[data-x]')) closeTop(); });
    return push(d);
  }
  var SPIN = '<div class="m-sp"></div>', empty = function (h, t) { return '<div class="m-em"><b>' + esc(h) + '</b>' + esc(t || '') + '</div>'; };
  var logo = function (c) { return '<span class="m-lg">' + (c.g || c.logo ? '<img src="' + esc(c.g || c.logo) + '" alt="" loading="lazy" onerror="this.remove()">' : IC.play) + '</span>'; };
  var clock = function (ms) { return new Date(ms).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); };
  function dayName(ms) {
    var d = new Date(ms), t = new Date(), y = new Date(Date.now() - 864e5);
    return d.toDateString() === t.toDateString() ? 'Today' : d.toDateString() === y.toDateString() ? 'Yesterday' : d.toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'short' });
  }
  var mins = function (a, b) { var m = Math.round((b - a) / 60000); return m >= 60 ? Math.floor(m / 60) + ' h' + (m % 60 ? ' ' + m % 60 + ' min' : '') : m + ' min'; };

  /* ---------- watching something back ---------- */
  var pp = null, APPLE = /iPhone|iPad|iPod/.test(navigator.userAgent) || (/Macintosh/.test(navigator.userAgent) && !/Chrome|Chromium|Firefox|Edg\//.test(navigator.userAgent)) || !(window.MediaSource || window.ManagedMediaSource);
  var hms = function (s) { s = Math.max(0, Math.floor(s || 0)); var h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), x = s % 60; return (h ? h + ':' + (m < 10 ? '0' : '') : '') + m + ':' + (x < 10 ? '0' : '') + x; };
  function savePos(key, t, len) { var m = J('cu-pos', {}); if (len && t > len - 45) delete m[key]; else if (t > 20) m[key] = [Math.floor(t), Math.floor(len || 0), Date.now()]; var ks = Object.keys(m); if (ks.length > 60) ks.sort(function (a, b) { return m[a][2] - m[b][2]; }).slice(0, ks.length - 60).forEach(function (k) { delete m[k]; }); LS('cu-pos', JSON.stringify(m)); }
  function closePast() {
    if (!pp) return; var p = pp; pp = null; clearInterval(p.tick); clearTimeout(p.hideT); clearTimeout(p.retryT);
    if (p.v) { if (p.v.currentTime) savePos(p.key, p.v.currentTime, p.len); if (p.hls) p.hls.destroy(); try { p.v.pause(); p.v.removeAttribute('src'); p.v.load(); } catch (e) { } }
    if (p.sid) fetch(API + '/stop/' + p.sid, { method: 'POST' }).catch(function () { });
    if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document);
    p.el.remove(); if (p.done) p.done();
  }
  function shell(tag) { OTG.close(); if (pp) closePast(); var el = document.createElement('div'); el.id = 'pp'; el.setAttribute('data-testid', tag); document.body.appendChild(el); try { history.pushState({ pp: 1 }, ''); } catch (e) { } return el; }
  function leave() { if (history.state && history.state.pp) history.back(); else closePast(); }
  /* ch: the channel. x: [title, startMs, stopMs, provider start text]. */
  function playPast(ch, x, done) {
    var el = shell('catchup-player'), total = Math.max(60, Math.round((x[2] - x[1]) / 1000)), key = ch.id + '|' + x[3];
    el.innerHTML = '<video playsinline webkit-playsinline autoplay x-webkit-airplay="allow" data-testid="catchup-video"></video><div class="m-msg" data-testid="catchup-message"></div><div class="p-c">' +
      '<div class="p-t"><button data-c="x" data-testid="catchup-close">' + IC.back + '</button><div><b data-testid="catchup-title">' + esc(x[0]) + '</b><span>' + esc(ch.n) + '   ·   ' + esc(dayName(x[1])) + ' ' + esc(clock(x[1])) + '</span></div></div>' +
      '<div class="p-m"><button data-c="rw" data-testid="catchup-back-30">' + IC.rw + '<small>30</small></button><button class="p-pp" data-c="pp" data-testid="catchup-play-pause">' + IC.pause + '</button><button data-c="ff" data-testid="catchup-forward-30">' + IC.ff + '<small>30</small></button></div>' +
      '<div class="p-b"><div class="p-r"><span class="m-tm" data-testid="catchup-time">0:00</span><input type="range" min="0" max="' + total + '" value="0" step="1" data-testid="catchup-seek"><span class="m-tm p-e" data-testid="catchup-length">' + hms(total) + '</span></div>' +
      '<div class="p-r"><span class="m-tag">CATCH UP</span><button data-c="m" data-testid="catchup-mute">' + IC.vol + '</button><button data-c="air" data-testid="catchup-airplay" style="display:none">' + IC.air + '</button><button data-c="fs" data-testid="catchup-fullscreen">' + IC.full + '</button></div></div></div>';
    var v = el.querySelector('video'), q = function (s) { return el.querySelector(s); }, rg = q('input'), drag = false;
    try { var u = v.play(); if (u && u.catch) u.catch(function () { }); } catch (e) { }
    var p = pp = { el: el, v: v, key: key, len: total, tries: 0, done: done, want: (J('cu-pos', {})[key] || [0])[0], at: -1, still: 0 };
    if (v.webkitShowPlaybackTargetPicker) q('[data-c=air]').style.display = '';
    function msg(t, spin) { q('.m-msg').innerHTML = t || spin ? (spin ? '<div class="m-sp"></div>' : '') + esc(t || '') : ''; }
    function wake() { el.classList.remove('hide'); clearTimeout(p.hideT); p.hideT = setTimeout(function () { if (!v.paused && !drag) el.classList.add('hide'); }, 4500); }
    function paint() { var len = isFinite(v.duration) && v.duration > 30 ? v.duration : total; p.len = len; rg.max = Math.floor(len); if (!drag) rg.value = Math.floor(v.currentTime); rg.style.setProperty('--f', (rg.value / Math.max(1, rg.max) * 100) + '%'); q('.m-tm').textContent = hms(drag ? +rg.value : v.currentTime); q('.m-tm.p-e').textContent = hms(len); }
    function seek(t) { t = Math.max(0, Math.min(p.len - 3, t)); try { v.currentTime = t; } catch (e) { } paint(); }
    function start() {
      clearTimeout(p.retryT); msg(p.tries ? 'Reconnecting' : 'Loading ' + x[0], 1);
      if (p.hls) { p.hls.destroy(); p.hls = null; }
      fetch(API + '/play', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + LS('tok') }, body: JSON.stringify({ id: ch.id, at: x[3], mins: Math.max(1, Math.round((x[2] - x[1]) / 60000)) }) }).then(function (r) { if (r.status === 401) { closePast(); OTG.signOut(); throw 0; } return r.json(); }).then(function (d) {
        if (pp !== p) return; if (d.need === 'line') { msg(''); OTG.askLine(function () { if (pp === p) start(); }, d.msg, leave); return; } if (!d.ok && d.msg) { p.tries = 99; msg(d.msg); return; } if (!d.ok) throw 0; p.sid = d.sid;
        var ready = function () { if (pp !== p) return; if (p.want > 5) { try { v.currentTime = p.want; } catch (e) { } } v.play().catch(function () { if (pp === p && v.paused) { msg('Tap play to start'); q('[data-c=pp]').innerHTML = IC.play; el.classList.remove('hide'); } }); };
        if (APPLE && v.canPlayType('application/vnd.apple.mpegurl')) { v.src = d.url; v.addEventListener('loadedmetadata', ready, { once: true }); }
        else {
          var mk = function () { if (pp !== p) return; p.hls = new window.Hls({ startPosition: p.want > 5 ? p.want : 0, maxBufferLength: 40 }); p.hls.loadSource(d.url); p.hls.attachMedia(v); p.hls.on(window.Hls.Events.MANIFEST_PARSED, function () { v.play().catch(function () { }); }); p.hls.on(window.Hls.Events.ERROR, function (e, y) { if (y.fatal) again(); }); };
          if (window.Hls) mk(); else { var s = document.createElement('script'); s.src = 'https://cdn.jsdelivr.net/npm/hls.js@1/dist/hls.min.js'; s.onload = mk; s.onerror = again; document.head.appendChild(s); }
        }
      }).catch(again);
    }
    function again() {
      if (pp !== p) return; p.tries++; if (v.currentTime > 5) p.want = v.currentTime;
      if (p.tries > 4) { msg('This programme is not playing back right now. It may have dropped out of the channel\'s catch-up.'); el.classList.remove('hide'); return; }
      msg('Reconnecting', 1); p.retryT = setTimeout(start, 1500 * p.tries);
    }
    v.addEventListener('playing', function () { p.tries = 0; msg(''); q('[data-c=pp]').innerHTML = IC.pause; wake(); });
    v.addEventListener('pause', function () { q('[data-c=pp]').innerHTML = IC.play; el.classList.remove('hide'); });
    v.addEventListener('waiting', function () { if (!v.paused) msg('', 1); });
    v.addEventListener('timeupdate', paint); v.addEventListener('durationchange', paint);
    v.addEventListener('ended', function () { savePos(key, p.len, p.len); msg('Finished'); el.classList.remove('hide'); });
    v.addEventListener('error', function () { if (v.getAttribute('src')) again(); });
    rg.addEventListener('input', function () { drag = true; paint(); wake(); });
    rg.addEventListener('change', function () { drag = false; seek(+rg.value); wake(); });
    p.tick = setInterval(function () {
      if (v.currentTime > 20) savePos(key, v.currentTime, p.len);
      if (v.paused || v.ended || p.tries > 4) { p.still = 0; return; }
      if (v.currentTime === p.at) { if (++p.still >= 8) { p.still = 0; again(); } } else { p.still = 0; p.at = v.currentTime; }
    }, 2500);
    el.addEventListener('click', function (e) {
      if (e.target === rg) return;
      var b = e.target.closest('[data-c]'); if (!b) { if (el.classList.contains('hide')) wake(); else if (!v.paused) el.classList.add('hide'); return; }
      wake(); var a = b.dataset.c;
      if (a === 'x') leave();
      else if (a === 'pp') { if (v.paused || v.ended) { if (v.ended) seek(0); v.play().catch(function () { }); } else v.pause(); }
      else if (a === 'rw') seek(v.currentTime - 30); else if (a === 'ff') seek(v.currentTime + 30);
      else if (a === 'm') { v.muted = !v.muted; b.innerHTML = v.muted ? IC.mute : IC.vol; }
      else if (a === 'air') v.webkitShowPlaybackTargetPicker();
      else if (a === 'fs') { var fe = document.fullscreenElement || document.webkitFullscreenElement, rq = el.requestFullscreen || el.webkitRequestFullscreen; if (fe) (document.exitFullscreen || document.webkitExitFullscreen).call(document); else if (rq) { try { var pr = rq.call(el); if (pr && pr.catch) pr.catch(function () { }); } catch (y) { } } else if (v.webkitEnterFullscreen) v.webkitEnterFullscreen(); }
    });
    start(); wake();
  }
  function playClip(id) {
    var el = shell('highlight-player'); el.innerHTML = '<iframe allow="autoplay; fullscreen; encrypted-media" allowfullscreen src="' + HUB + '/highlights/' + encodeURIComponent(id) + '/player" data-testid="highlight-frame"></iframe><button class="p-ix" data-testid="highlight-close">' + IC.back + '</button>';
    pp = { el: el }; el.querySelector('button').onclick = leave;
  }

  /* ---------- Catch Up ---------- */
  var cuList = null;
  function progRow(ch, x, withCh) {
    var pos = J('cu-pos', {})[ch.id + '|' + x[3]], f = pos && pos[1] ? Math.min(1, pos[0] / pos[1]) : 0;
    return '<button class="m-rw" data-prog data-testid="catchup-programme">' + (withCh ? logo(ch) : '<span class="m-lg" style="width:62px;font-size:11px;font-weight:700;color:#fff;white-space:nowrap">' + esc(clock(x[1])) + '</span>') +
      '<span class="m-tx"><b>' + esc(x[0]) + '</b><i>' + (withCh ? esc(ch.n) + '  ·  ' + esc(dayName(x[1])) + ' ' + esc(clock(x[1])) : esc(mins(x[1], x[2])) + (x[4] ? '  ·  ' + esc(x[4]) : '')) + '</i>' + (f ? '<span class="m-bar"><u style="width:' + f * 100 + '%"></u></span>' : '') + '</span><em>' + IC.play + '</em></button>';
  }
  function catchup() {
    var d = push(page('Catch Up', 'Watch it back')), b = d.querySelector('.m-mb'); d.setAttribute('data-testid', 'catchup-page'); b.innerHTML = SPIN;
    var show = function (l) {
      cuList = l; if (!l.length) { b.innerHTML = empty('No channels with catch-up', 'Your channel list has none that keep past programmes right now.'); return; }
      b.innerHTML = '<input placeholder="Find a channel" data-testid="catchup-filter" autocapitalize="none" autocorrect="off"><div data-list></div>';
      var paint = function (f) {
        var m = l.filter(function (c) { return !f || c.n.toLowerCase().indexOf(f) >= 0; });
        b.querySelector('[data-list]').innerHTML = m.length ? '<div class="m-sec">Channels<span>' + m.length + ' with catch-up</span></div>' + m.map(function (c) { return '<button class="m-rw" data-ch="' + esc(c.id) + '" data-testid="catchup-channel-' + esc(c.id) + '">' + logo(c) + '<span class="m-tx"><b>' + esc(c.n) + '</b><i>Last ' + c.d + (c.d === 1 ? ' day' : ' days') + '</i></span><em>' + IC.clock + '</em></button>'; }).join('') : empty('No channel by that name');
      };
      paint(''); b.querySelector('input').oninput = function (e) { paint(e.target.value.trim().toLowerCase()); };
    };
    if (cuList) show(cuList); else OTG.get('/catchup').then(show).catch(function () { b.innerHTML = empty('Catch Up is not loading', 'Check the internet, then open it again.'); });
    d.addEventListener('click', function (e) { var r = e.target.closest('[data-ch]'); if (r) channel(cuList.filter(function (c) { return c.id === r.dataset.ch; })[0]); });
  }
  function channel(ch) {
    if (!ch) return;
    var d = push(page(ch.n, 'Catch Up  /  last ' + ch.d + (ch.d === 1 ? ' day' : ' days'), 'sub')), b = d.querySelector('.m-mb'), rows = []; d.setAttribute('data-testid', 'catchup-channel-page'); b.innerHTML = SPIN;
    var paint = function () {
      if (!rows.length) { b.innerHTML = empty('Nothing to watch back yet', 'This channel has no finished programmes in its catch-up right now.'); return; }
      var last = '', h = '';
      rows.forEach(function (x, i) { var dn = dayName(x[1]); if (dn !== last) { h += '<div class="m-day">' + esc(dn) + '</div>'; last = dn; } h += progRow(ch, x).replace('data-prog', 'data-prog="' + i + '"'); });
      b.innerHTML = h;
    };
    OTG.get('/catchup/' + encodeURIComponent(ch.id)).then(function (l) { rows = l; paint(); }).catch(function () { b.innerHTML = empty('This channel is not loading', 'Check the internet, then try again.'); });
    d.addEventListener('click', function (e) { var r = e.target.closest('[data-prog]'); if (r) playPast(ch, rows[+r.dataset.prog], paint); });
  }

  /* ---------- Sports Hub ---------- */
  var S = { sports: null, sport: LS('hub-sport') || '', league: LS('hub-league') || '', replays: null }, follows = J('live-teams', []);
  var fkey = function (t) { return t.sport + ':' + t.league + ':' + t.id; }, isF = function (t) { return follows.some(function (f) { return fkey(f) === fkey(t); }); };
  function leagues() { return S.sports ? Promise.resolve(S.sports) : hub('/leagues').then(function (d) { S.sports = d.sports || []; if (!S.sports.some(function (s) { return s.espnSport === S.sport; })) { S.sport = (S.sports[0] || {}).espnSport || ''; S.league = ''; } return S.sports; }); }
  function curSport() { return (S.sports || []).filter(function (s) { return s.espnSport === S.sport; })[0] || { leagues: [] }; }
  function curLeague() { var s = curSport(), l = s.leagues.filter(function (x) { return x.league === S.league; })[0] || s.leagues[0]; if (l) S.league = l.league; return l; }
  function pickers() {
    var l = curLeague();
    return '<div class="m-chips" data-testid="hub-sports">' + S.sports.map(function (s) { return '<button class="' + (s.espnSport === S.sport ? 'on' : '') + '" data-sport="' + esc(s.espnSport) + '">' + esc(s.sport) + '</button>'; }).join('') + '</div>' +
      '<div class="m-chips" data-testid="hub-leagues">' + curSport().leagues.map(function (x) { return '<button class="' + (l && x.league === l.league ? 'on' : '') + '" data-league="' + esc(x.league) + '">' + esc(x.name) + '</button>'; }).join('') + '</div>';
  }
  function gameRow(g) {
    var t = function (x) { x = x || {}; return '<div class="' + (x.winner ? 'w' : '') + '">' + (x.logo ? '<img src="' + esc(x.logo) + '" alt="" loading="lazy">' : '<i style="width:26px"></i>') + '<span>' + esc(x.short || x.name || '') + '</span>' + (g.state === 'pre' ? '' : '<b class="m-sc">' + esc(x.score == null ? '' : x.score) + '</b>') + '</div>'; };
    var w = g.state === 'in' ? '<b style="color:#FF4D5E">LIVE</b>' + esc(g.statusDetail || '') : g.state === 'post' ? '<b>Final</b>' + esc(dayName(g.startMs)) : '<b>' + esc(clock(g.startMs)) + '</b>' + esc(dayName(g.startMs));
    return '<button class="m-rw m-gm" data-game="' + esc(g.id) + '" data-testid="hub-game-' + esc(g.id) + '"><span class="m-gt">' + t(g.away) + t(g.home) + '</span><span class="m-gw">' + w + '</span></button>';
  }
  var games = {};
  function keepGames(l) { (l || []).forEach(function (g) { games[g.id] = g; }); return l || []; }
  function loadReplays() {
    return OTG.get('/replays').then(function (d) { if (d.ready && (d.l.length || !d.more)) { S.replays = d.l; S.more = !!d.more; return d.l; } return new Promise(function (ok) { setTimeout(function () { ok(loadReplays()); }, 4000); }); });
  }
  var norm = function (s) { return (' ' + String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9]+/g, ' ') + ' ').replace(/ (fc|afc|cf|sc|the|club) /g, ' '); };
  function matchReplays(g, l) {
    var names = function (t) { t = t || {}; return [t.name, t.short].filter(Boolean).map(norm).map(function (s) { return s.trim(); }).filter(function (s) { return s.length > 2; }); };
    var a = names(g.away), h = names(g.home), lo = g.startMs - 3 * 3600e3, hi = g.startMs + 36 * 3600e3;
    var has = function (t, ns) { return ns.some(function (n) { return t.indexOf(' ' + n + ' ') >= 0; }); };
    return (l || []).filter(function (x) { var t = norm(x.t); return x.s >= lo && x.s <= hi && has(t, a) && has(t, h); }).slice(0, 4);
  }
  function gameSheet(g) {
    var t = function (x) { x = x || {}; return '<div style="display:flex;align-items:center;gap:12px;margin-top:12px">' + (x.logo ? '<img src="' + esc(x.logo) + '" alt="" style="width:42px;height:42px;object-fit:contain">' : '') + '<span style="flex:1;font-size:18px;font-weight:700">' + esc(x.name || x.short || '') + '</span>' + (g.state === 'pre' ? '' : '<b style="font-size:25px">' + esc(x.score == null ? '' : x.score) + '</b>') + '</div>'; };
    var when = dayName(g.startMs) + '  ·  ' + clock(g.startMs), bc = (g.broadcasts || []).map(function (b) { return b.name || b; }).filter(Boolean).slice(0, 4).join(', ');
    var d = sheet('<span style="font:500 10px GeistMono,monospace;letter-spacing:.16em;text-transform:uppercase;color:rgba(255,255,255,.55)">' + esc(g.leagueName || g.sportLabel || '') + '</span><p style="margin:6px 0 0;font-weight:600;color:#fff" data-testid="hub-game-status">' + (g.state === 'in' ? '<span style="color:#FF4D5E">LIVE  ·  ' + esc(g.statusDetail || '') + '</span>' : g.state === 'post' ? 'Final  ·  ' + esc(when) : esc(when)) + '</p>' + t(g.away) + t(g.home) +
      '<p>' + (bc ? 'On ' + esc(bc) + '<br>' : '') + esc((g.venue && g.venue.name) || '') + '</p><div data-more>' + (g.state === 'post' ? '<p data-testid="hub-game-looking">Looking for a replay on your channels…</p>' : '') + '</div><button class="m-pill" data-x data-testid="hub-game-close">Close</button>', 'hub-game-sheet');
    if (g.state !== 'post') return;
    var box = d.querySelector('[data-more]'), found = { r: null, v: null };
    var paint = function () {
      if (found.r === null || found.v === null) return;
      box.innerHTML = found.r.map(function (x, i) { return '<button class="m-pill m-go" data-rp="' + i + '" data-testid="hub-game-replay">' + IC.play + 'Watch the replay on ' + esc(x.ch.n) + '</button>'; }).join('') + found.v.map(function (v, i) { return '<button class="m-pill" data-hl="' + esc(v.videoId) + '" data-testid="hub-game-highlights">' + IC.play + (i ? 'More highlights' : 'Watch highlights') + '</button>'; }).join('') +
        (found.r.length || found.v.length ? '' : '<p data-testid="hub-game-no-replay">No replay of this game on your catch-up channels, and no highlights found yet.</p>');
    };
    loadReplays().then(function (l) { found.r = matchReplays(g, l); paint(); }).catch(function () { found.r = []; paint(); });
    hub('/highlights?home=' + encodeURIComponent((g.home || {}).name || '') + '&away=' + encodeURIComponent((g.away || {}).name || '') + '&startMs=' + g.startMs + '&league=' + encodeURIComponent(g.leagueName || '')).then(function (r) { found.v = r.videos || []; paint(); }).catch(function () { found.v = []; paint(); });
    box.addEventListener('click', function (e) { var a = e.target.closest('[data-rp]'), h = e.target.closest('[data-hl]'); if (a) { var x = found.r[+a.dataset.rp]; playPast(x.ch, [x.t, x.s, x.e, x.at]); } else if (h) playClip(h.dataset.hl); });
  }
  function table(g, mine) {
    var rows = g.rows || [], cols = [['played', 'P'], ['wins', 'W'], ['ties', 'D'], ['losses', 'L'], ['gd', '+/-'], ['pct', 'PCT'], ['gb', 'GB'], ['streak', 'STRK'], ['points', 'PTS']].filter(function (c) { return rows.some(function (r) { return r[c[0]] != null && r[c[0]] !== ''; }); });
    if (cols.length > 6) cols = cols.filter(function (c) { return c[0] !== 'gb' && c[0] !== 'streak'; });
    return (g.title ? '<div class="m-sec" style="font-size:15px">' + esc(g.title) + '</div>' : '') + '<table data-testid="hub-table"><tr><th></th><th class="m-tm">TEAM</th>' + cols.map(function (c) { return '<th>' + c[1] + '</th>'; }).join('') + '</tr>' +
      rows.map(function (r, i) { return '<tr data-team="' + esc(r.id || '') + '" class="' + (mine && r.id === mine ? 'm-me' : '') + '"><td class="m-rk">' + esc(r.rank || (g.start || 0) + i + 1) + '</td><td class="m-tm">' + (r.logo ? '<img src="' + esc(r.logo) + '" alt="" loading="lazy">' : '') + esc(r.team || '') + '</td>' + cols.map(function (c) { return '<td class="' + (c[0] === 'points' ? 'm-pt' : '') + '">' + esc(r[c[0]] == null ? '' : r[c[0]]) + '</td>'; }).join('') + '</tr>'; }).join('') + '</table>';
  }
  function team(sport, league, id) {
    var d = push(page('Team', 'Sports Hub', 'sub')), b = d.querySelector('.m-mb'), T = null; d.setAttribute('data-testid', 'hub-team-page'); b.innerHTML = SPIN;
    var paint = function () {
      var t = T.team, on = isF({ sport: sport, league: league, id: id });
      d.querySelector('h2').textContent = t.name; d.querySelector('.m-mh span').textContent = t.leagueName || 'Sports Hub';
      b.innerHTML = '<div class="m-th">' + (t.logo ? '<img src="' + esc(t.logo) + '" alt="">' : '') + '<div><b data-testid="hub-team-name">' + esc(t.name) + '</b><i>' + esc([t.record, t.standing].filter(Boolean).join('  ·  ')) + '</i></div><button class="m-pill' + (on ? ' on' : '') + '" data-follow data-testid="hub-team-follow">' + IC.star + (on ? 'Following' : 'Follow') + '</button></div>' +
        ((T.stats || []).length ? '<div class="m-st">' + T.stats.slice(0, 8).map(function (s) { return '<div><b>' + esc(s.value) + '</b><span>' + esc(s.label) + '</span></div>'; }).join('') + '</div>' : '') +
        (keepGames(T.live).length ? '<div class="m-sec">Live now</div>' + T.live.map(gameRow).join('') : '') +
        (keepGames(T.upcoming).length ? '<div class="m-sec">Coming up</div>' + T.upcoming.slice(0, 6).map(gameRow).join('') : '') +
        (keepGames(T.recent).length ? '<div class="m-sec">Results<span>tap for the replay</span></div>' + T.recent.slice(0, 8).map(gameRow).join('') : '') +
        (T.ladder && (T.ladder.rows || []).length ? '<div class="m-sec">Table</div>' + table(T.ladder, id) : '') +
        ((T.news || []).length ? '<div class="m-sec">News</div>' + T.news.slice(0, 6).map(function (n) { return '<div class="m-rw"><span class="m-lg" style="width:64px;border-radius:10px">' + (n.image ? '<img src="' + esc(n.image) + '" alt="" loading="lazy" style="object-fit:cover">' : '') + '</span><span class="m-tx"><b style="white-space:normal;font-size:14px;line-height:1.3">' + esc(n.headline) + '</b></span></div>'; }).join('') : '');
    };
    hub('/team?sport=' + encodeURIComponent(sport) + '&league=' + encodeURIComponent(league) + '&id=' + encodeURIComponent(id)).then(function (r) { T = r; paint(); }).catch(function () { b.innerHTML = empty('This team is not loading', 'Check the internet, then try again.'); });
    d.addEventListener('click', function (e) {
      var g = e.target.closest('[data-game]'), tr = e.target.closest('[data-team]');
      if (e.target.closest('[data-follow]') && T) { var me = { sport: sport, league: league, id: id, name: T.team.name, logo: T.team.logo || '' }; if (isF(me)) follows = follows.filter(function (f) { return fkey(f) !== fkey(me); }); else follows.unshift(me); LS('live-teams', JSON.stringify(follows)); paint(); OTG.say(isF(me) ? 'Following ' + me.name : 'Stopped following ' + me.name); }
      else if (g && games[g.dataset.game]) gameSheet(games[g.dataset.game]);
      else if (tr && tr.dataset.team && tr.dataset.team !== id) team(sport, league, tr.dataset.team);
    });
  }
  function hubPage(tab) {
    var d = push(page('Sports Hub', 'Standings, teams and replays'), function () { open = null; }), b = d.querySelector('.m-mb'), seq = 0, open = d; d.setAttribute('data-testid', 'hub-page');
    S.tab = tab || S.tab || 'standings';
    d.querySelector('.m-hx').innerHTML = '<div class="m-tabs" data-testid="hub-tabs">' + [['standings', 'Standings'], ['teams', 'Teams'], ['replays', 'Replays']].map(function (t) { return '<button data-tab="' + t[0] + '" data-testid="hub-tab-' + t[0] + '">' + t[1] + '</button>'; }).join('') + '</div>';
    var fail = function () { b.innerHTML = empty('The Sports Hub is not loading', 'Check the internet, then try again.'); };
    function standings() {
      var n = ++seq; b.innerHTML = SPIN;
      leagues().then(function () {
        if (n !== seq) return; var l = curLeague(); b.innerHTML = pickers() + '<div data-body>' + SPIN + '</div>'; if (!l) { b.querySelector('[data-body]').innerHTML = empty('No leagues for this sport'); return; }
        hub('/standings?sport=' + encodeURIComponent(S.sport) + '&league=' + encodeURIComponent(l.league)).then(function (r) { if (n !== seq) return; var g = (r.groups || []).filter(function (x) { return (x.rows || []).length; }); b.querySelector('[data-body]').innerHTML = g.length ? g.map(function (x) { return table(x); }).join('') : empty('No table for ' + l.name, 'This competition has no standings right now.'); })
          .catch(function () { if (n === seq) b.querySelector('[data-body]').innerHTML = empty('No table for ' + l.name, 'This competition has no standings right now.'); });
      }).catch(fail);
    }
    function teams() {
      var n = ++seq; b.innerHTML = SPIN;
      leagues().then(function () {
        if (n !== seq) return; var l = curLeague();
        b.innerHTML = '<input placeholder="Search any team" data-testid="hub-team-search" autocapitalize="none" autocorrect="off"><div data-found></div><div data-rest><div data-mine></div><div class="m-sec">Browse teams</div>' + pickers() + '<div data-body>' + SPIN + '</div></div>';
        var mine = b.querySelector('[data-mine]');
        if (follows.length) {
          mine.innerHTML = '<div class="m-sec">My teams<span>' + follows.length + ' followed</span></div><div class="m-tg" style="margin-bottom:6px">' + follows.map(function (f) { return '<button class="m-rw" data-t="' + esc(fkey(f)) + '" data-testid="hub-my-team">' + logo(f) + '<span class="m-tx"><b>' + esc(f.name) + '</b></span></button>'; }).join('') + '</div><div data-feed></div>';
          hub('/myteams?teams=' + encodeURIComponent(follows.map(fkey).join(','))).then(function (r) { var f = mine.querySelector('[data-feed]'); if (!f) return; f.innerHTML = (keepGames(r.live).length ? '<div class="m-sec">Live now</div>' + r.live.map(gameRow).join('') : '') + (keepGames(r.upcoming).length ? '<div class="m-sec">Coming up</div>' + r.upcoming.slice(0, 6).map(gameRow).join('') : '') + (keepGames(r.recent).length ? '<div class="m-sec">Latest results<span>tap for the replay</span></div>' + r.recent.slice(0, 6).map(gameRow).join('') : ''); }).catch(function () { });
        } else mine.innerHTML = '<div class="m-em" style="padding:14px 10px 4px" data-testid="hub-no-teams"><b>Follow your teams</b>Open a team and tap Follow to see its games and results here.</div>';
        if (l) hub('/teams?sport=' + encodeURIComponent(S.sport) + '&league=' + encodeURIComponent(l.league)).then(function (r) { if (n !== seq) return; b.querySelector('[data-body]').innerHTML = (r.teams || []).length ? '<div class="m-tg" data-testid="hub-team-grid">' + r.teams.map(function (t) { return '<button class="m-rw" data-t="' + esc(S.sport + ':' + l.league + ':' + t.id) + '">' + logo(t) + '<span class="m-tx"><b>' + esc(t.name) + '</b></span></button>'; }).join('') + '</div>' : empty('No teams listed for ' + l.name); }).catch(function () { if (n === seq) b.querySelector('[data-body]').innerHTML = empty('No teams listed for ' + l.name); });
        var timer = 0, inp = b.querySelector('input');
        inp.oninput = function () {
          clearTimeout(timer); var q = inp.value.trim(), f = b.querySelector('[data-found]'), rest = b.querySelector('[data-rest]'); rest.style.display = q.length > 1 ? 'none' : ''; if (q.length < 2) { f.innerHTML = ''; return; }
          f.innerHTML = SPIN; timer = setTimeout(function () { hub('/teams/search?q=' + encodeURIComponent(q)).then(function (r) { if (inp.value.trim() !== q) return; f.innerHTML = (r.results || []).length ? r.results.map(function (t) { return '<button class="m-rw" data-t="' + esc(t.sport + ':' + t.leagueKey + ':' + t.id) + '" data-testid="hub-search-result">' + logo(t) + '<span class="m-tx"><b>' + esc(t.name) + '</b><i>' + esc(t.league || '') + '</i></span></button>'; }).join('') : empty('No team by that name'); }).catch(function () { f.innerHTML = empty('Search is not loading'); }); }, 350);
        };
      }).catch(fail);
    }
    function replays(quiet) {
      var n = ++seq; if (!quiet) b.innerHTML = '<div class="m-sp"></div><div class="m-em" style="padding-top:0">Checking your catch-up channels for sport</div>';
      loadReplays().then(function (l) {
        if (n !== seq || !open) return; var kinds = []; l.forEach(function (x) { if (kinds.indexOf(x.sport) < 0) kinds.push(x.sport); });
        var f = S.rsport && kinds.indexOf(S.rsport) >= 0 ? S.rsport : '', m = l.filter(function (x) { return !f || x.sport === f; }), last = '', h = '';
        m.slice(0, 150).forEach(function (x) { var dn = dayName(x.s); if (dn !== last) { h += '<div class="m-day">' + esc(dn) + '</div>'; last = dn; } h += progRow(x.ch, [x.t, x.s, x.e, x.at], 1).replace('data-prog', 'data-rp="' + l.indexOf(x) + '"').replace('catchup-programme', 'hub-replay'); });
        b.innerHTML = '<button class="m-rw" data-cu data-testid="hub-open-catchup"><span class="m-lg">' + IC.clock + '</span><span class="m-tx"><b>Catch Up</b><i>Watch back any programme from the last few days</i></span></button>' +
          (l.length ? '<div class="m-chips" data-testid="hub-replay-filters"><button class="' + (f ? '' : 'on') + '" data-rs="">All sport</button>' + kinds.map(function (k) { return '<button class="' + (k === f ? 'on' : '') + '" data-rs="' + esc(k) + '">' + esc(k) + '</button>'; }).join('') + '</div>' + h : empty('No sport on catch-up right now', 'Sport shown on your catch-up channels appears here once it has finished.')) +
          (S.more ? '<div class="m-em" data-testid="hub-replay-more" style="padding:14px 0 0">Still checking the rest of your channels</div>' : '');
        if (S.more) setTimeout(function () { if (n === seq && open && S.tab === 'replays' && !document.getElementById('pp')) { var y = b.scrollTop; replays(1); setTimeout(function () { b.scrollTop = y; }, 0); } }, 10000);
      }).catch(function () { if (n === seq) b.innerHTML = empty('Replays are not loading', 'Check the internet, then try again.'); });
    }
    function show() { [].forEach.call(d.querySelectorAll('[data-tab]'), function (x) { x.classList.toggle('on', x.dataset.tab === S.tab); }); b.scrollTop = 0; (S.tab === 'teams' ? teams : S.tab === 'replays' ? replays : standings)(); }
    d.addEventListener('click', function (e) {
      var q = function (s) { return e.target.closest(s); }, x;
      if (x = q('[data-tab]')) { S.tab = x.dataset.tab; show(); }
      else if (x = q('[data-sport]')) { S.sport = x.dataset.sport; S.league = ''; LS('hub-sport', S.sport); show(); }
      else if (x = q('[data-league]')) { S.league = x.dataset.league; LS('hub-league', S.league); show(); }
      else if (x = q('[data-rs]')) { S.rsport = x.dataset.rs; replays(); }
      else if (q('[data-cu]')) catchup();
      else if (x = q('[data-rp]')) { var r = S.replays[+x.dataset.rp]; playPast(r.ch, [r.t, r.s, r.e, r.at], function () { if (S.tab === 'replays' && open) replays(); }); }
      else if (x = q('[data-t]')) { var k = x.dataset.t.split(':'); team(k[0], k[1], k[2]); }
      else if (x = q('[data-team]')) { if (x.dataset.team) team(S.sport, S.league, x.dataset.team); }
      else if ((x = q('[data-game]')) && games[x.dataset.game]) gameSheet(games[x.dataset.game]);
    });
    show();
  }
  OTG.catchup = catchup; OTG.hub = hubPage; OTG.replayGame = gameSheet;
})();
