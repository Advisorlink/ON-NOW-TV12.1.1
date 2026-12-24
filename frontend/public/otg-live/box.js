/* Live TV in a phone browser: stands in for the Android app's "Box" bridge. Guide data comes from /api/ioslive, the picture plays in the page. */
(function () {
  var API = '/api/ioslive';
  function LS(k, v) { try { if (v === undefined) return localStorage.getItem('otg-' + k); if (v === null) localStorage.removeItem('otg-' + k); else localStorage.setItem('otg-' + k, v); } catch (e) { } return null; }
  function J(k, d) { try { return JSON.parse(LS(k)) || d; } catch (e) { return d; } }
  var tok = LS('tok'), user = LS('user') || '';
  var favs = J('live-favs', []), rems = J('live-rem', {}), C = {}, lists = {}, signedIn, whenIn = new Promise(function (ok) { signedIn = ok; });
  var esc = function (s) { return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); };
  function say(t) { if (OTG.tv() && OTG.tvSay) OTG.tvSay(t); else if (window.toast) window.toast(t); }
  function get(path) {
    return fetch(API + path, { headers: { Authorization: 'Bearer ' + tok } }).then(function (r) {
      if (r.status === 401) { signOut(); throw new Error('signed out'); }
      if (!r.ok) throw new Error('http ' + r.status);
      return r.json();
    });
  }
  var OTG = window.OTG = { get: get, C: C, lists: lists, esc: esc, favs: function () { return favs; }, say: say, tv: function () { return false; }, vp: function () { return VP0; }, onTune: null, onDock: null };
  function keep(l) { (l || []).forEach(function (c) { if (c && c.id) C[c.id] = c; }); return l; }

  var css = document.createElement('style');
  css.textContent =
    '#app{padding-top:env(safe-area-inset-top);padding-bottom:env(safe-area-inset-bottom)}' +
    '.ov{position:fixed;inset:0;z-index:90;background:#060914;color:#fff;font-family:Geist,system-ui,sans-serif;display:flex;flex-direction:column;justify-content:center;padding:0 26px;background:linear-gradient(180deg,#1A1440 0,rgba(26,20,64,0) 46%),#060914}' +
    '.ov h1{font-size:30px;font-weight:800;letter-spacing:-.03em;margin-top:18px}.ov p{font-size:14px;line-height:1.5;color:rgba(255,255,255,.72);margin:8px 0 22px}' +
    '.ov input{width:100%;height:52px;margin-bottom:12px;padding:0 16px;border-radius:14px;border:1px solid rgba(255,255,255,.16);background:rgba(255,255,255,.06);color:#fff;font:500 16px Geist,system-ui,sans-serif;outline:0;-webkit-user-select:text;user-select:text}.ov input:focus{border-color:#9FE3FA}' +
    '.ov .go{width:100%;height:52px;border-radius:99px;font-weight:700;font-size:16px;color:#fff;background:linear-gradient(180deg,#ffb23e 0,#ff7a1a 52%,#f0530a 100%);box-shadow:0 10px 30px -10px rgba(255,122,26,.9);margin-top:6px}.ov .er{min-height:20px;font-size:13px;color:#FFB4C0;margin-top:10px}' +
    '.ov .ap{display:flex;align-items:center;gap:6px;font-size:17px;font-weight:600;margin:0 0 6px 6px}.ov .ap svg{width:26px;height:26px;fill:#fff;stroke:none}' +
    '.sset{position:fixed;inset:0;z-index:80;background:rgba(4,6,14,.7);display:flex;align-items:flex-end}.sset>div{width:100%;padding:22px 20px calc(22px + env(safe-area-inset-bottom));border-radius:24px 24px 0 0;background:#0c1022;border-top:1px solid rgba(255,255,255,.1)}' +
    '.sset b{display:block;font-size:20px;font-weight:800;margin-top:4px}.sset button{display:block;width:100%;height:50px;margin-top:12px;border-radius:99px;font-weight:700;font-size:15px;background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.14)}.sset button.red{color:#FF8D99}' +
    '#rb{position:fixed;left:12px;right:12px;top:calc(10px + env(safe-area-inset-top));z-index:95;display:flex;align-items:center;gap:10px;padding:12px 14px;border-radius:18px;background:rgba(21,27,51,.97);border:1px solid rgba(255,195,80,.6);box-shadow:0 20px 50px -10px #000;font-size:13px}' +
    '#rb div{flex:1;min-width:0}#rb b{display:block;font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#rb button{height:38px;padding:0 16px;border-radius:99px;font-weight:700;background:#FFC350;color:#07101C}#rb button.x{background:rgba(255,255,255,.1);color:#fff;padding:0 12px}' +
    '#pl{position:fixed;inset:0;z-index:100;background:#000;color:#fff;font-family:Geist,system-ui,sans-serif;-webkit-user-select:none;user-select:none}' +
    '#pl.dock{left:calc(102.5px + env(safe-area-inset-left));top:34px;right:auto;bottom:auto;width:387px;height:212px;border-radius:8px;overflow:hidden;z-index:60}#pl.dock .xpc{display:none}#pl.dock .xmsg{font-size:12px}'+
    '.tvmode .sset{align-items:center;justify-content:center}.tvmode .sset>div{width:460px;border-radius:24px;padding-bottom:22px}'+
    '#pl video{position:absolute;inset:0;width:100%;height:100%;object-fit:contain;background:#000}' +
    '#pl .xsw{width:auto!important;flex:none;padding:0 11px!important;display:inline-flex;align-items:center;gap:5px;font-size:12px!important;font-weight:600;color:#fff;white-space:nowrap}#pl .xsw svg{width:16px;height:16px}#pl .xpb .xbar{min-width:12px}#pl .xpb>button{flex:none}' +
    '#pl .xdg{position:absolute;left:12px;right:12px;top:calc(64px + env(safe-area-inset-top));z-index:5;padding:10px 14px;border-radius:12px;background:rgba(6,9,20,.86);border:1px solid rgba(255,255,255,.18);color:#fff;font-size:13px;line-height:1.4;pointer-events:none}#pl .xdg b{display:block;font-size:15px;letter-spacing:.04em;margin-top:2px}#pl .xdg:empty,#pl.dock .xdg{display:none}' +
    '#pl .xpc{position:absolute;inset:0;display:flex;flex-direction:column;justify-content:space-between;background:linear-gradient(180deg,rgba(0,0,0,.75),transparent 28%,transparent 62%,rgba(0,0,0,.85));transition:opacity .25s}#pl.hide .xpc{opacity:0;pointer-events:none}' +
    '#pl .xpt{display:flex;align-items:center;gap:12px;padding:calc(12px + env(safe-area-inset-top)) calc(14px + env(safe-area-inset-right)) 0 calc(14px + env(safe-area-inset-left))}' +
    '#pl .xpb{display:flex;align-items:center;gap:10px;padding:0 calc(16px + env(safe-area-inset-right)) calc(16px + env(safe-area-inset-bottom)) calc(16px + env(safe-area-inset-left))}' +
    '#pl button{width:46px;height:46px;border-radius:50%;display:flex;align-items:center;justify-content:center;font-size:21px;background:rgba(255,255,255,.14);flex:none;color:#fff;border:0}#pl button.on{color:#FFC350}' +
    '#pl .xlg{width:46px;height:46px;border-radius:12px;background:rgba(255,255,255,.1) center/contain no-repeat;flex:none}' +
    '#pl .xti{flex:1;min-width:0}#pl .xti b{display:block;font-size:17px;font-weight:700;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}#pl .xti span{display:block;font-size:13px;color:rgba(255,255,255,.75);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;margin-top:2px}' +
    '#pl .xpm{display:flex;align-items:center;justify-content:center;gap:34px}#pl .xpm button{width:58px;height:58px;font-size:26px}#pl .xpm .xpp{width:76px;height:76px;font-size:34px;background:rgba(255,255,255,.22)}' +
    '#pl .xlv{display:flex;align-items:center;gap:7px;font:500 11px GeistMono,monospace;letter-spacing:.18em;padding:7px 12px;border-radius:99px;background:#FF4D5E}#pl .xlv i{width:6px;height:6px;border-radius:50%;background:#fff}' +
    '#pl .xbar{flex:1;height:4px;border-radius:9px;background:rgba(255,255,255,.22);overflow:hidden}#pl .xbar i{display:block;height:100%;background:#9FE3FA}#pl .xtl{font-size:12px;color:rgba(255,255,255,.75);white-space:nowrap}' +
    '#pl .xmsg{position:absolute;left:0;right:0;top:50%;transform:translateY(-50%);text-align:center;font-size:15px;font-weight:600;pointer-events:none;padding:0 30px;text-shadow:0 1px 8px #000}' +
    '#pl .xsp{width:44px;height:44px;margin:0 auto 12px;border-radius:50%;border:3px solid rgba(255,255,255,.2);border-top-color:#9FE3FA;animation:plsp .8s linear infinite}@keyframes plsp{to{transform:rotate(360deg)}}';
  document.head.appendChild(css);
  var P = function (d) { return '<svg viewBox="0 0 24 24" style="width:1em;height:1em;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round">' + d + '</svg>'; };
  var IC = { swap: P('<path d="M4 8h14l-3-3M20 16H6l3 3"/>'), down: P('<path d="m6 9 6 6 6-6"/>'), prev: P('<path d="m18 15-6-6-6 6"/>'), next: P('<path d="m6 9 6 6 6-6"/>'), play: P('<path d="m7 4 13 8-13 8z" fill="currentColor"/>'), pause: P('<path d="M7 4v16M17 4v16" stroke-width="3.2"/>'),
    vol: P('<path d="M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12"/>'), mute: P('<path d="M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6"/>'), full: P('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
    star: P('<path d="m12 3 2.7 5.6 6.1.8-4.5 4.2 1.2 6.1L12 16.8 6.5 19.7l1.2-6.1L3.2 9.4l6.1-.8z"/>'), air: P('<path d="M5 17H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-1M12 15l5 6H7z"/>'), back: P('<path d="m15 6-6 6 6 6"/>') };

  var APPLE_SVG = '<svg viewBox="0 0 24 24"><path d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"/></svg>';
  /* ---------- sign in ---------- */
  function signOut() { tok = ''; LS('tok', null); closePlayer(); login(); }
  // Two ways reach the ON NOW server: the site's own address, and the server's direct address. Whichever is quicker to this device carries the picture.
  var ALT = /(^|\.)onnowhub\.com$/.test(location.hostname) ? 'https://onnowtv.duckdns.org' : '', ROUTE = { at: 0, a: 0, b: 0, best: '' };
  function mbps(host, n) {
    var t = Date.now(), jobs = []; for (var i = 0; i < n; i++) jobs.push(fetch(host + API + '/speed?mb=1&r=' + t + i, { cache: 'no-store' }).then(function (r) { if (!r.ok) throw 0; return r.arrayBuffer(); }));
    return Promise.all(jobs).then(function (l) { var b = 0; l.forEach(function (x) { b += x.byteLength; }); return b * 8 / Math.max(.02, (Date.now() - t) / 1000) / 1e6; }).catch(function () { return 0; });
  }
  function pickRoute() {
    if (Date.now() - ROUTE.at < 600000) return; ROUTE.at = Date.now();
    mbps('', 1).then(function (a) { ROUTE.a = a; if (!ALT) return; return mbps(ALT, 1).then(function (b) { ROUTE.b = b; ROUTE.best = b > a * 1.3 ? ALT : ''; }); });
  }
  // Fetches each part of the picture as six slices at once. One download from a far-away server crawls; four side by side do not.
  function ParLoader() { this.stats = { aborted: false, loaded: 0, retry: 0, total: 0, chunkCount: 0, bwEstimate: 0, loading: { start: 0, first: 0, end: 0 }, parsing: { start: 0, end: 0 }, buffering: { start: 0, first: 0, end: 0 } }; this.context = null; this.ctrl = null; }
  ParLoader.prototype.destroy = function () { this.abort(); };
  ParLoader.prototype.abort = function () { this.stats.aborted = true; clearTimeout(this.timer); if (this.ctrl) this.ctrl.abort(); };
  ParLoader.prototype.load = function (context, config, cb) {
    var self = this, st = this.stats, url = ROUTE.best ? ROUTE.best + context.url.replace(/^https?:\/\/[^/]+/, '') : context.url, ctrl = this.ctrl = new AbortController(), sig = ctrl.signal, HEAD = 262144, N = 6; this.context = context; st.loading.start = performance.now();
    var get = function (a, b) { return fetch(url, { headers: { Range: 'bytes=' + a + '-' + b }, signal: sig, cache: 'no-store' }); };
    this.timer = setTimeout(function () { if (st.aborted) return; st.aborted = true; ctrl.abort(); cb.onTimeout(st, context, null); }, 20000);
    get(0, HEAD - 1).then(function (r) {
      if (r.status !== 206 && r.status !== 200) throw { code: r.status, text: 'http ' + r.status };
      st.loading.first = performance.now();
      // The size of the part could not be read (the direct route hides it): take the whole part in one go rather than a cut-off piece.
      if (r.status === 206 && !r.headers.get('Content-Range')) return fetch(url, { signal: sig, cache: 'no-store' }).then(function (x) { if (!x.ok) throw { code: x.status, text: 'http ' + x.status }; return x.arrayBuffer(); });
      return r.arrayBuffer().then(function (first) {
        var total = r.status === 206 ? parseInt((r.headers.get('Content-Range') || '').split('/')[1], 10) || first.byteLength : first.byteLength;
        if (total <= first.byteLength) return first;
        var size = Math.ceil((total - first.byteLength) / N), jobs = [];
        for (var i = 0; i < N; i++) { var a = first.byteLength + i * size, b = Math.min(total - 1, a + size - 1); if (a > b) break; jobs.push(get(a, b).then(function (x) { if (x.status !== 206) throw { code: x.status, text: 'range ' + x.status }; return x.arrayBuffer(); })); }
        return Promise.all(jobs).then(function (parts) { var out = new Uint8Array(total), o = 0; [first].concat(parts).forEach(function (q) { out.set(new Uint8Array(q), o); o += q.byteLength; }); return out.buffer; });
      });
    }).then(function (data) {
      if (st.aborted) return; clearTimeout(self.timer); st.loaded = st.total = data.byteLength; st.loading.end = performance.now(); cb.onSuccess({ url: url, data: data }, st, context, null);
    }).catch(function (e) { if (st.aborted) return; clearTimeout(self.timer); ctrl.abort(); cb.onError({ code: (e && e.code) || 0, text: String((e && e.text) || e) }, context, null, st); });
  };

  // Asked once, when no Live TV login is saved on the customer's account: every customer plays on their own line.
  function askLine(done, why, cancel) {
    if (document.querySelector('.ov')) return;
    var d = document.createElement('form'); d.className = 'ov'; d.style.zIndex = 9000; d.setAttribute('data-testid', 'line-page');
    d.innerHTML = '<h1 style="line-height:1.15">Enter your Live TV login</h1><p>' + esc(why || 'Use the same Live TV username and password as on your box. You only need to do this once.') + '</p>' +
      '<input name="u" placeholder="Live TV username" autocapitalize="none" autocorrect="off" autocomplete="off" data-testid="line-username"><input name="p" type="password" placeholder="Live TV password" autocomplete="off" data-testid="line-password">' +
      '<button class="go press" type="submit" data-testid="line-submit">Save and watch</button><button class="press" type="button" data-testid="line-cancel" style="margin-top:10px;background:none;border:0;color:#9aa3bd;font:inherit;font-size:14px;padding:12px">Not now</button><div class="er" data-testid="line-error" role="alert"></div>';
    document.body.appendChild(d);
    d.querySelector('[data-testid=line-cancel]').onclick = function () { d.remove(); if (cancel) cancel(); else if (pl) closePlayer(); };
    d.onsubmit = function (e) {
      e.preventDefault(); var err = d.querySelector('.er');
      if (!d.u.value.trim() || !d.p.value.trim()) { err.textContent = 'Enter your Live TV username and password'; return; }
      err.textContent = 'Checking';
      fetch(API + '/line', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + tok }, body: JSON.stringify({ username: d.u.value.trim(), password: d.p.value.trim() }) })
        .then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return [r.status, j]; }); }).then(function (x) {
          if (x[0] === 200) { d.remove(); done(); } else err.textContent = (x[1] && typeof x[1].detail === 'string' && x[1].detail) || 'Could not save that login. Try again.';
        }).catch(function () { err.textContent = 'No connection. Try again.'; });
    };
  }
  OTG.askLine = askLine;
  function login() {
    if (document.querySelector('.ov')) return;
    var d = document.createElement('form'); d.className = 'ov'; d.setAttribute('data-testid', 'login-page');
    d.innerHTML = '<div class="ap" data-testid="apple-logo">' + APPLE_SVG + 'Apple</div>' +
      '<img src="otg-live/otg.png?v=2" alt="On The Go" style="width:230px;height:118px;object-fit:contain;object-position:left" data-testid="on-the-go-logo"><h1>Sign in to watch Live TV</h1><p>Use the same username and password as ON NOW TV V2.</p>' +
      '<input name="u" placeholder="Username" autocapitalize="none" autocorrect="off" autocomplete="username" data-testid="login-username"><input name="p" type="password" placeholder="Password" autocomplete="current-password" data-testid="login-password">' +
      '<button class="go press" type="submit" data-testid="login-submit">Sign in</button><div class="er" data-testid="login-error" role="alert"></div>';
    document.body.appendChild(d);
    if (window.A2HS) window.A2HS.offer(d);
    d.onsubmit = function (e) {
      e.preventDefault(); var err = d.querySelector('.er');
      if (!d.u.value.trim() || !d.p.value) { err.textContent = 'Enter your username and password'; return; }
      err.textContent = '';
      fetch('/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: d.u.value.trim(), password: d.p.value, client_id: 'livetv', otg: true }) })
        .then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return [r.status, j]; }); }).then(function (x) {
          if (x[0] !== 200) { err.textContent = typeof x[1].detail === 'string' && x[1].detail ? x[1].detail : x[0] === 429 ? 'Too many tries. Wait a minute and try again.' : 'Wrong username or password'; return; }
          tok = x[1].access_token; user = (x[1].account && x[1].account.username) || d.u.value.trim(); LS('tok', tok); LS('user', user); location.reload();
        }).catch(function () { err.textContent = 'Can\'t reach ON NOW right now. Check the internet'; });
    };
  }
  function failed() {
    if (document.querySelector('.ov')) return;
    var d = document.createElement('div'); d.className = 'ov'; d.setAttribute('data-testid', 'load-error');
    d.innerHTML = '<h1>Live TV is not loading</h1><p>Check the internet, then try again.</p><button class="go press" data-testid="load-retry">Try again</button>';
    d.querySelector('button').onclick = function () { location.reload(); }; document.body.appendChild(d);
  }
  function settings() {
    var d = document.createElement('div'); d.className = 'sset'; d.setAttribute('data-testid', 'settings-sheet');
    d.innerHTML = '<div><span class="mono">Signed in as</span><b data-testid="settings-user">' + esc(user) + '</b>' + (navigator.standalone || window.matchMedia('(display-mode: standalone)').matches ? '' : '<p style="font-size:13px;line-height:1.5;color:rgba(255,255,255,.6);margin-top:10px" data-testid="settings-install-tip">To keep Live TV on your Home Screen, tap the Share button in Safari, then Add to Home Screen.</p>') + '<button class="press" data-a="reload" data-testid="settings-reload">Reload channels and guide</button><button class="press red" data-a="out" data-testid="settings-sign-out">Sign out</button><button class="press" data-a="x" data-testid="settings-close">Close</button></div>';
    d.onclick = function (e) { var a = (e.target.closest('[data-a]') || {}).dataset; if (e.target === d || (a && a.a === 'x')) return d.remove(); if (!a) return; d.remove(); if (a.a === 'reload') location.reload(); if (a.a === 'out') signOut(); };
    document.body.appendChild(d);
  }

  /* ---------- a game from the scores list ---------- */
  function game(g) {
    var d = document.createElement('div'); d.className = 'sset'; d.setAttribute('data-testid', 'game-sheet');
    var t = function (x) { return '<div style="display:flex;align-items:center;gap:12px;margin-top:14px">' + (x.logo ? '<img src="' + esc(x.logo) + '" alt="" style="width:44px;height:44px;object-fit:contain">' : '<i style="width:44px;height:44px;border-radius:50%;background:rgba(255,255,255,.1)"></i>') + '<span style="flex:1;font-size:19px;font-weight:700">' + esc(x.name || x.short || '') + '</span>' + (g.state === 'pre' ? '' : '<b style="margin:0;font-size:26px">' + esc(x.score == null ? '' : x.score) + '</b>') + '</div>'; };
    var when = new Date(g.startMs), bc = (g.broadcasts || []).map(function (b) { return b.name || b; }).filter(Boolean).slice(0, 4).join(', ');
    var st = g.state === 'in' ? '<span style="color:#FF4D5E">LIVE  ·  ' + esc(g.statusDetail || g.clock || '') + '</span>' : g.state === 'post' ? 'Final' : when.toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'short' }) + '  ·  ' + when.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
    d.innerHTML = '<div><span class="mono">' + esc(g.leagueName || g.sportLabel || '') + '</span><p style="font-size:14px;font-weight:600;margin-top:6px" data-testid="game-status">' + st + '</p>' + t(g.away || {}) + t(g.home || {}) +
      '<p style="font-size:13px;line-height:1.6;color:rgba(255,255,255,.65);margin-top:16px">' + (bc ? 'On ' + esc(bc) + '<br>' : '') + esc((g.venue && g.venue.name) || '') + '</p>' + (bc ? '<button class="press" data-a="find" data-testid="game-find-channel">Find the channel</button>' : '') + '<button class="press" data-a="x" data-testid="game-close">Close</button></div>';
    d.onclick = function (e) { var a = (e.target.closest('[data-a]') || {}).dataset; if (e.target !== d && !a) return; d.remove(); if (a && a.a === 'find') { var q = document.getElementById('q'), tb = document.querySelector('[data-testid="tab-search"]'); if (q && tb) { tb.click(); q.value = bc.split(', ')[0]; q.dispatchEvent(new Event('input')); } } };
    document.body.appendChild(d);
  }

  /* ---------- what the page asks for ---------- */
  function answer(kind, arg) {
    if (kind === 'boot') return (OTG.bootP = whenIn.then(function () { return get('/boot'); })).then(function (b) {
      user = b.user || user; var last = J('live-last', null); keep([b.first, last]);
      return { user: user, total: b.total, version: 'for iPhone, iPad and Android', cats: b.cats, favs: favs, hero: last || b.first, reminders: Object.keys(rems) };
    });
    if (kind === 'channels') {
      if (arg === '__fav__') return favs.length ? get('/channels?ids=' + encodeURIComponent(favs.join(','))).then(function (l) { return lists.__fav__ = keep(l); }) : Promise.resolve(lists.__fav__ = []);
      return get('/channels?cat=' + encodeURIComponent(arg)).then(function (l) { return lists[arg] = keep(l); });
    }
    if (kind === 'now' || kind === 'grid') return arg ? get('/' + kind + '?ids=' + encodeURIComponent(arg)) : Promise.resolve({});
    if (kind === 'epg') return get('/epg/' + encodeURIComponent(arg));
    if (kind === 'search') return get('/search?q=' + encodeURIComponent(arg)).then(function (d) { keep(d.ch); d.pr.forEach(function (x) { C[x.c.id] = x.c; }); return d; });
    if (kind === 'art') return fetch('/api/epg/art?title=' + encodeURIComponent(arg)).then(function (r) { return r.json(); }).then(function (o) { return o.backdrop || o.poster || ''; });
    if (kind === 'livenow') return get('/livenow').then(function (d) { d.l.forEach(function (x) { C[x.ch.id] = x.ch; }); return d; });
    if (kind === 'sports') return fetch('/api/sportshub/live?tier=3').then(function (r) { return r.json(); });
    return Promise.resolve(null);
  }

  /* ---------- player ---------- */
  var UAS = navigator.userAgent, APPLE = /iPhone|iPad|iPod/.test(UAS) || (/Macintosh/.test(UAS) && !/Chrome|Chromium|Firefox|Edg\//.test(UAS)) || !(window.MediaSource || window.ManagedMediaSource);
  var pl = null, vp = document.querySelector('meta[name=viewport]'), VP0 = vp.content;
  function closePlayer() {
    if (!pl) return; var p = pl; pl = null;
    clearInterval(p.tick); clearTimeout(p.hideT); clearTimeout(p.retryT);
    if (p.hls) p.hls.destroy(); try { p.v.pause(); p.v.removeAttribute('src'); p.v.load(); } catch (e) { }
    if (p.sid) fetch(API + '/stop/' + p.sid, { method: 'POST' }).catch(function () { });
    if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document);
    p.el.remove(); vp.content = OTG.vp(); if (OTG.onDock) OTG.onDock(null); if (window.onResume) window.onResume();
  }
  var VPP = 'width=device-width,initial-scale=1,user-scalable=no,viewport-fit=cover';
  function play(id, scope, dock) {
    var ch = C[id]; if (!ch) return;
    if (pl) closePlayer();
    if (!OTG.tv()) vp.content = VPP;
    var el = document.createElement('div'); el.id = 'pl'; el.setAttribute('data-testid', 'player');
    el.innerHTML = '<video playsinline webkit-playsinline autoplay x-webkit-airplay="allow" data-testid="player-video"></video><div class="xmsg" data-testid="player-message"></div><div class="xdg" data-testid="player-report"></div><div class="xpc">' +
      '<div class="xpt"><button data-c="x" data-testid="player-close">' + IC.back + '</button><i class="xlg"></i><div class="xti"><b data-testid="player-channel"></b><span data-testid="player-programme"></span></div><button data-c="fav" data-testid="player-fav">' + IC.star + '</button></div>' +
      '<div class="xpm"><button data-c="prev" data-testid="player-prev">' + IC.prev + '</button><button class="xpp" data-c="pp" data-testid="player-play-pause">' + IC.pause + '</button><button data-c="next" data-testid="player-next">' + IC.next + '</button></div>' +
      '<div class="xpb"><span class="xlv"><i></i>LIVE</span><div class="xbar"><i style="width:0"></i></div><span class="xtl"></span><button data-c="m" data-testid="player-mute">' + IC.vol + '</button><button data-c="air" data-testid="player-airplay" style="display:none">' + IC.air + '</button><button data-c="fs" data-testid="player-fullscreen">' + IC.full + '</button></div></div>';
    if (dock) el.classList.add('dock'); document.body.appendChild(el);
    var v = el.querySelector('video'), q = function (s) { return el.querySelector(s); };
    try { var unlock = v.play(); if (unlock && unlock.catch) unlock.catch(function () { }); } catch (e) { }   // inside the tap, so the phone lets sound start later
    var p = pl = { el: el, v: v, ch: ch, steady: true, base: '', queue: (lists[scope] || []).slice(), tries: 0, at: -1, still: 0, stalls: [], restarts: 0, waitAt: 0, probed: 0 };
    if (!p.queue.some(function (c) { return c.id === id; })) { p.queue = [ch]; if (ch.c) get('/channels?cat=' + encodeURIComponent(ch.c)).then(function (l) { if (pl === p && keep(l).some(function (c) { return c.id === p.ch.id; })) p.queue = l; }).catch(function () { }); }
    if (v.webkitShowPlaybackTargetPicker) q('[data-c=air]').style.display = '';
    function msg(t, spin) { q('.xmsg').innerHTML = t || spin ? (spin ? '<div class="xsp"></div>' : '') + esc(t || '') : ''; }
    function wake() { el.classList.remove('hide'); clearTimeout(p.hideT); p.hideT = setTimeout(function () { if (!v.paused) el.classList.add('hide'); }, 4500); }
    function info() {
      var c = p.ch; q('.xti b').textContent = c.n; q('.xlg').style.backgroundImage = c.g ? 'url("' + c.g.replace(/"/g, '%22') + '")' : ''; q('[data-c=fav]').classList.toggle('on', favs.indexOf(c.id) >= 0);
      get('/now?ids=' + encodeURIComponent(c.id)).then(function (d) {
        if (pl !== p || p.ch !== c) return; var cur = (d[c.id] || [])[0], nx = (d[c.id] || [])[1]; p.cur = cur;
        q('.xti span').textContent = cur ? cur[0] + (nx ? '   ·   Next: ' + nx[0] : '') : nx ? 'Next: ' + nx[0] : ''; bar();
      }).catch(function () { });
    }
    function bar() { var c = p.cur; q('.xbar i').style.width = c ? Math.max(0, Math.min(1, (Date.now() - c[1]) / Math.max(1, c[2] - c[1]))) * 100 + '%' : '0'; q('.xtl').textContent = c ? Math.max(1, Math.round((c[2] - Date.now()) / 60000)) + ' min left' : ''; }
    function start() {
      clearTimeout(p.retryT); q('.xmsg').style.top = ''; msg(p.tries ? 'Reconnecting' : 'Loading ' + p.ch.n, 1); var c = p.ch;
      if (p.hls) { p.hls.destroy(); p.hls = null; }
      if (p.sid) { fetch(API + '/stop/' + p.sid, { method: 'POST' }).catch(function () { }); p.sid = ''; }
      fetch(API + '/play', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + tok }, body: JSON.stringify({ id: c.id }) }).then(function (r) { if (r.status === 401) { signOut(); throw 0; } return r.json(); }).then(function (d) {
        if (pl !== p || p.ch !== c) return; if (d.need === 'line') { msg(''); askLine(function () { if (pl === p && p.ch === c) { p.tries = 0; start(); } }, d.msg); return; } if (!d.ok && d.msg) { halt(d.msg); return; } if (!d.ok) throw 0; p.sid = d.sid; p.url = d.url; p.base = d.url.replace('index.m3u8', '');
        pickRoute(); if (APPLE && v.canPlayType('application/vnd.apple.mpegurl')) { v.src = ROUTE.best + d.url; v.play().catch(function () { if (pl === p && v.paused) { msg('Tap play to start'); q('[data-c=pp]').innerHTML = IC.play; el.classList.remove('hide'); } }); }
        else {
          var mk = function () { if (pl !== p || p.ch !== c) return; p.hls = new window.Hls({ liveSyncDurationCount: 3, fLoader: ParLoader }); p.hls.loadSource(d.url); p.hls.attachMedia(v); p.hls.on(window.Hls.Events.MANIFEST_PARSED, function () { v.play().catch(function () { }); }); p.hls.on(window.Hls.Events.ERROR, function (e, x) { if (x.fatal && !soft(x.type === 'mediaError')) again(); }); };
          if (window.Hls) mk(); else { var s = document.createElement('script'); s.src = 'https://cdn.jsdelivr.net/npm/hls.js@1/dist/hls.min.js'; s.onload = mk; s.onerror = again; document.head.appendChild(s); }
        }
      }).catch(again);
    }
    // Works out why the picture keeps stopping and shows a short code the viewer can read out.
    function report(why) {
      if (pl !== p || !p.sid || Date.now() - p.probed < 30000) return; p.probed = Date.now();
      var c = p.ch, sid = p.sid, base = p.base, t0 = Date.now(), out = { why: why, ch: c.id, name: c.n, player: 'own' };
      var ahead = 0; try { for (var i = 0; i < v.buffered.length; i++) if (v.buffered.start(i) <= v.currentTime + .5 && v.buffered.end(i) > v.currentTime) ahead = v.buffered.end(i) - v.currentTime; } catch (e) { }
      var tail = ' B' + Math.round(ahead) + ' W' + p.stalls.length + ' R' + p.restarts;
      function done(code, line) {
        if (pl !== p || p.ch !== c) return; out.code = code + tail; out.line = line || '';
        q('.xdg').innerHTML = esc(line || 'This channel keeps stopping.') + (p.steady ? '' : ' Try Swap player below.') + '<b>Code ' + esc(out.code) + '</b>';
        out.ua = UAS.slice(0, 200); out.home = !!(navigator.standalone || (window.matchMedia && matchMedia('(display-mode: standalone)').matches)); out.net = (navigator.connection && navigator.connection.effectiveType) || '';
        fetch(API + '/note', { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + tok }, body: JSON.stringify(out) }).catch(function () { });
      }
      var lag = 0; fetch(base + 'state', { cache: 'no-store' }).then(function (r) { return r.json(); }).then(function (j) { lag = j.lag || 0; out.lag = lag; }).catch(function () { });
      fetch(base + 'index.m3u8', { cache: 'no-store' }).then(function (r) {
        if (r.status !== 200) { done('L' + r.status, r.status === 404 ? 'The server lost this channel session.' : 'The channel is not answering the server.'); return; }
        return r.text().then(function (t) {
          out.listMs = Date.now() - t0; var L = t.split('\n'), seg = '', dur = 2;
          for (var i = 0; i < L.length; i++) { if (L[i].indexOf('#EXTINF:') === 0) dur = parseFloat(L[i].slice(8)) || 2; else if (L[i] && L[i].charAt(0) !== '#') seg = L[i].trim(); }
          if (!seg) { done('L0', 'The channel sent an empty list.'); return; }
          var t1 = Date.now();
          return fetch(base + seg, { cache: 'no-store' }).then(function (g) {
            if (g.status !== 200) { done('P' + g.status, 'The server could not fetch the picture from the channel.'); return; }
            var first = Date.now() - t1;
            return g.arrayBuffer().then(function (b) {
              // The newest part is still being made by the channel, so how fast it arrives says nothing about this device. Time a plain download for that.
              var partSecs = Math.max(.05, (Date.now() - t1) / 1000), need = b.byteLength * 8 / dur / 1e6, late = lag > 9, slowPart = partSecs > dur * .9;
              out.needMbps = +need.toFixed(1); out.firstMs = first; out.bytes = b.byteLength; out.partMs = Math.round(partSecs * 1000);
              var mid = 'N' + Math.round(need * 10) + ' F' + Math.round(first / 100) + ' P' + Math.round(partSecs * 10) + ' G' + Math.round(lag);
              // One download, then six side by side, on the route in use: tells a slow link to this device apart from a late channel.
              return mbps(ROUTE.best, 1).then(function (got) {
                return mbps(ROUTE.best, 6).then(function (par) {
                  if (!got && !par) throw 0; var top = Math.max(got, par), show = top >= 50 ? 'over 50' : top.toFixed(1); out.gotMbps = +got.toFixed(1); out.parMbps = +par.toFixed(1); out.routeA = +ROUTE.a.toFixed(1); out.routeB = +ROUTE.b.toFixed(1); out.route = ROUTE.best ? 'direct' : 'site';
                  // Too slow for this channel: offer the same channel in a lighter picture, when the provider has one.
                  if (top < need * 1.25) fetch(API + '/lighter/' + encodeURIComponent(c.id), { headers: { Authorization: 'Bearer ' + tok } }).then(function (r) { return r.json(); }).then(function (j) {
                    if (pl !== p || p.ch !== c || !j.ch) return; keep([j.ch]); p.lite = j.ch;
                    q('.xdg').insertAdjacentHTML('beforeend', '<button data-c="lite" data-testid="player-lighter" style="pointer-events:auto;display:block;width:auto;height:auto;min-height:44px;margin-top:10px;padding:10px 18px;border-radius:99px;font-size:14px;line-height:1.2;border:0;background:#fff;color:#0b1020;font:inherit;font-weight:700">Switch to ' + esc(j.ch.n) + ' (lighter picture)</button>');
                  }).catch(function () { });
                  done('S' + Math.round(got * 10) + ' X' + Math.round(par * 10) + ' A' + Math.round(ROUTE.a * 10) + ' D' + Math.round(ROUTE.b * 10) + (ROUTE.best ? 'd ' : ' ') + mid, top < need * 1.25 ? 'This channel needs ' + need.toFixed(1) + ' Mbps. Our server is only reaching this device at ' + show + '.'
                    : late ? 'Your internet is fine (' + show + ' Mbps). The channel itself is arriving late from its source.'
                      : slowPart ? 'Your connection dropped for a moment. It tests fine again now (' + show + ' Mbps).'
                      : 'Your internet is fine (' + show + ' Mbps). The picture stopped for another reason.');
                });
              }).catch(function () { done('S0 ' + mid, late ? 'The channel itself is arriving late from its source.' : ''); });
            });
          });
        });
      }).catch(function () { done('N0', 'The request to the server was blocked or dropped.'); });
    }
    // Stops for good with a reason on screen (the line is in use on the box, or has run out). Play tries again.
    function halt(t) {
      clearTimeout(p.retryT); p.tries = 99; if (p.hls) { p.hls.destroy(); p.hls = null; }
      if (p.sid) { fetch(API + '/stop/' + p.sid, { method: 'POST' }).catch(function () { }); p.sid = ''; }
      v.removeAttribute('src'); try { v.load(); } catch (e) { }
      q('.xmsg').style.top = '27%'; q('.xmsg').innerHTML = '<span data-testid="player-stopped">' + esc(t) + '</span>'; q('.xdg').innerHTML = ''; q('[data-c=pp]').innerHTML = IC.play; el.classList.remove('hide'); clearTimeout(p.hideT);
    }
    // A stuck picture first picks the channel back up on the connection it already has, as a box does. A brand new connection is the last resort.
    function soft(media) {
      var n = Date.now(); p.softs = (p.softs || []).filter(function (t) { return n - t < 90000; });
      if (pl !== p || !p.sid || !p.played || p.softs.length >= 3) return false; p.softs.push(n); msg('', 1);
      if (p.hls) { if (media) p.hls.recoverMediaError(); else { p.hls.stopLoad(); p.hls.startLoad(-1); } }
      else { v.src = ROUTE.best + p.url; v.play().catch(function () { }); }
      report('soft'); return true;
    }
    function again() {
      if (pl !== p || p.tries > 6) return; var sid = p.sid;
      if (!sid) return again2();
      fetch(p.base + 'state', { cache: 'no-store' }).then(function (r) { return r.json(); }).then(function (d) { if (pl !== p || p.sid !== sid) return; if (d.ok) again2(); else halt(d.msg); }).catch(function () { if (pl === p && p.sid === sid) again2(); });
    }
    function again2() {
      if (pl !== p) return; p.tries++; p.restarts++; if (p.played) report('restart');
      if (p.tries > 6) { msg('This channel is not answering right now. Try another channel.'); el.classList.remove('hide'); return; }
      msg('Reconnecting', 1); clearTimeout(p.retryT); p.retryT = setTimeout(start, Math.min(6000, 1200 * p.tries));
    }
    function tune(c) { p.ch = c; p.stalls = []; p.restarts = 0; p.played = 0; p.waitAt = 0; p.probed = 0; p.softs = []; q('.xdg').innerHTML = ''; if (OTG.onTune) OTG.onTune(c); p.tries = 0; p.cur = null; q('.xti span').textContent = ''; LS('live-last', JSON.stringify(c)); info(); start(); wake(); }
    function step(n) { var i = p.queue.findIndex(function (c) { return c.id === p.ch.id; }); if (p.queue.length < 2 || i < 0) return; tune(p.queue[(i + n + p.queue.length) % p.queue.length]); }
    v.addEventListener('playing', function () { p.tries = 0; p.played = 1; p.waitAt = 0; msg(''); q('[data-c=pp]').innerHTML = IC.pause; wake(); });
    v.addEventListener('pause', function () { q('[data-c=pp]').innerHTML = IC.play; el.classList.remove('hide'); });
    v.addEventListener('waiting', function () {
      if (v.paused) return; msg('', 1); if (!p.played) return;
      var n = Date.now(); p.waitAt = n; p.stalls.push(n); p.stalls = p.stalls.filter(function (t) { return n - t < 90000; }); if (p.stalls.length >= 3) report('stalls');
    });
    v.addEventListener('error', function () { if (v.getAttribute('src') && !soft()) again(); });
    p.tick = setInterval(function () {   // a picture that stops moving is started again
      bar(); if (p.cur && Date.now() > p.cur[2]) info();
      if (v.paused || p.tries > 6) { p.still = 0; return; }
      if (p.waitAt && Date.now() - p.waitAt > 8000) report('long');
      if (v.currentTime === p.at) { if (++p.still >= 6) { p.still = 0; if (!soft()) again(); } } else { p.still = 0; p.at = v.currentTime; }
    }, 2000);
    el.addEventListener('click', function (e) {
      if (el.classList.contains('dock')) return expand();
      var b = e.target.closest('[data-c]'); if (!b) { if (el.classList.contains('hide')) wake(); else if (!v.paused) el.classList.add('hide'); return; }
      wake(); var a = b.dataset.c;
      if (a === 'x') { if (history.state && history.state.pl) history.back(); else shut(); }
      else if (a === 'pp') { if (v.paused || p.tries > 6) { p.tries = 0; v.play().catch(function () { }); start(); } else v.pause(); }   // live: play again joins the live picture, not where it was paused
      else if (a === 'prev') step(-1); else if (a === 'next') step(1);
      else if (a === 'm') { v.muted = !v.muted; b.innerHTML = v.muted ? IC.mute : IC.vol; }
      else if (a === 'lite') { if (p.lite) play(p.lite.id); }
      else if (a === 'air') v.webkitShowPlaybackTargetPicker();
      else if (a === 'fav') { var on = window.Box.fav(p.ch.id); b.classList.toggle('on', on); }
      else if (a === 'fs') { var fe = document.fullscreenElement || document.webkitFullscreenElement, rq = el.requestFullscreen || el.webkitRequestFullscreen; if (fe) (document.exitFullscreen || document.webkitExitFullscreen).call(document); else if (rq) { try { var pr = rq.call(el); if (pr && pr.catch) pr.catch(function () { }); } catch (x) { } } else if (v.webkitEnterFullscreen) v.webkitEnterFullscreen(); }
    });
    if (!dock) try { history.pushState({ pl: 1 }, ''); } catch (e) { }
    tune(ch);
  }
  function expand() { if (!pl || !pl.el.classList.contains('dock')) return; pl.el.classList.remove('dock'); try { history.pushState({ pl: 1 }, ''); } catch (e) { } }
  function shut() { if (!pl) return; if (OTG.tv()) { pl.el.classList.add('dock'); pl.el.classList.remove('hide'); if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document); if (OTG.onDock) OTG.onDock(pl.ch); } else closePlayer(); }
  OTG.play = play; OTG.expand = expand; OTG.close = closePlayer; OTG.playing = function () { return pl && { ch: pl.ch, dock: pl.el.classList.contains('dock') }; }; OTG.signOut = function () { signOut(); }; OTG.settings = function () { settings(); };
  OTG.fit = function () { if (pl && pl.el.classList.contains('dock') && !OTG.tv()) closePlayer(); vp.content = pl && !OTG.tv() ? VPP : OTG.vp(); };
  window.addEventListener('popstate', function () { if (pl && !pl.el.classList.contains('dock')) shut(); else if (OTG.back && OTG.back()) { } else if (window.onBack && window.onBack()) { try { history.pushState({}, ''); } catch (e) { } } });

  /* ---------- reminders: shown while the app is open ---------- */
  setInterval(function () {
    var now = Date.now(), changed = false;
    Object.keys(rems).forEach(function (k) {
      var r = rems[k]; if (now < r.start - 60000) return;
      delete rems[k]; changed = true; if (now > r.stop || document.getElementById('rb')) return;
      var d = document.createElement('div'); d.id = 'rb'; d.setAttribute('data-testid', 'reminder-banner');
      d.innerHTML = '<div><span class="mono">Starting now on ' + esc(r.name) + '</span><b>' + esc(r.title) + '</b></div><button data-w data-testid="reminder-watch">Watch</button><button class="x" data-testid="reminder-dismiss">✕</button>';
      d.onclick = function (e) { if (!e.target.closest('button')) return; d.remove(); if (e.target.closest('[data-w]')) play(r.id, ''); };
      document.body.appendChild(d); setTimeout(function () { d.remove(); }, 120000);
    });
    if (changed) LS('live-rem', JSON.stringify(rems));
  }, 15000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden && !pl && window.onResume) window.onResume(); });

  window.Box = {
    ask: function (id, kind, arg) { answer(kind, arg).then(function (d) { window.onBox(id, d); }).catch(function () { if (kind === 'boot') { if (tok) failed(); } else window.onBox(id, null); }); },
    play: function (id, scope) { play(id, scope); },
    fav: function (id) { var i = favs.indexOf(id), on = i < 0; if (on) favs.push(id); else favs.splice(i, 1); LS('live-favs', JSON.stringify(favs)); return on; },
    remind: function (id, title, s, e) { var k = id + ':' + s, on = !rems[k]; if (on) rems[k] = { id: id, name: (C[id] || {}).n || '', title: title, start: +s, stop: +e }; else delete rems[k]; LS('live-rem', JSON.stringify(rems)); return on; },
    open: function (what) { if (what === 'settings') settings(); else if (what === 'reload') location.reload(); else if (what === 'catchup') OTG.catchup(); else OTG.hub(); },
    game: function (json) { try { var g = JSON.parse(json); if (g.state === 'post' && OTG.replayGame) OTG.replayGame(g); else game(g); } catch (e) { } }
  };
  var ios = /iPhone|iPad|iPod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1), alone = window.A2HS ? window.A2HS.alone : (navigator.standalone === true || window.matchMedia('(display-mode: standalone)').matches);
  function guide() {
    var d = document.createElement('div'); d.className = 'ov'; d.setAttribute('data-testid', 'ios-install-guide');
    var sv = function (p) { return '<svg viewBox="0 0 24 24" style="width:22px;height:22px;fill:none;stroke:#9FE3FA;stroke-width:2;stroke-linecap:round;stroke-linejoin:round">' + p + '</svg>'; };
    d.innerHTML = '<div class="ap" data-testid="apple-logo">' + APPLE_SVG + 'Apple</div><img src="otg-live/otg.png?v=2" alt="On The Go" style="width:230px;height:118px;object-fit:contain;object-position:left" data-testid="on-the-go-logo"><h1 style="line-height:1.15">Add it to your Home Screen</h1><p>On The Go Live TV runs as an app on your iPhone or iPad. Apple needs you to add it yourself; it takes three taps in Safari.</p>' +
      [[sv('<path d="M12 15V3M8 7l4-4 4 4M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7"/>'), 'Tap the Share button'], [sv('<rect x="4" y="4" width="16" height="16" rx="4"/><path d="M12 8v8M8 12h8"/>'), 'Choose "Add to Home Screen"'], [sv('<path d="M8 5v14l11-7z"/>'), 'Tap Add, then open Live TV']].map(function (x, i) { return '<div style="display:flex;align-items:center;gap:12px;margin-bottom:12px;font-size:15px;font-weight:600" data-step data-testid="install-step-' + (i + 1) + '"><span style="width:44px;height:44px;flex:none;border-radius:50%;background:rgba(255,255,255,.08);display:flex;align-items:center;justify-content:center">' + x[0] + '</span><span data-a2hs>' + x[1] + '</span></div>'; }).join('');
    OTG.guide = true; document.body.appendChild(d);
    if (window.A2HS) window.A2HS.enhance(d, [].slice.call(d.querySelectorAll('[data-step]')));
  }
  if ((ios || /Android/i.test(navigator.userAgent)) && !alone && !/[?&]noguide/.test(location.search)) guide(); else if (tok) signedIn(); else login();
})();
