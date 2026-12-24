/* On The Go one-month free trial: asks the ON NOW server whether this sign-in may carry on, and covers the app when the month is over. */
(function () {
  var last = null, shown = null, base = window.OTG_API_BASE || '';
  /* Movies keeps its sign-in wrapped in quotes, Live TV and Music keep it plain. */
  function ls(k) { try { var v = localStorage.getItem(k) || ''; return v.charAt(0) === '"' ? JSON.parse(v) : v; } catch (e) { return ''; } }
  function tok() { return ls('otg-tok'); }
  function block(msg) {
    if (shown) return;
    [].forEach.call(document.querySelectorAll('video,audio'), function (v) { try { v.pause(); v.removeAttribute('src'); v.load(); } catch (e) { } });
    shown = document.createElement('div'); shown.setAttribute('data-testid', 'trial-ended');
    shown.style.cssText = 'position:fixed;inset:0;z-index:2147483647;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:32px 28px;text-align:center;color:#fff;font-family:Geist,system-ui,sans-serif;background:linear-gradient(180deg,#0D2A4A,#060914 60%)';
    shown.innerHTML = '<div style="width:64px;height:64px;border-radius:20px;display:flex;align-items:center;justify-content:center;color:#9FE3FA;background:rgba(159,227,250,.1);box-shadow:0 0 0 1px rgba(159,227,250,.4) inset;margin-bottom:22px"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg></div>' +
      '<h1 data-testid="trial-ended-title" style="font-size:26px;font-weight:800;letter-spacing:-.03em;margin:0 0 12px">Your free trial has ended</h1>' +
      '<p data-testid="trial-ended-message" style="font-size:15.5px;line-height:1.55;color:#c3cae0;max-width:380px;margin:0 0 26px"></p>' +
      '<button type="button" data-testid="trial-ended-retry" style="padding:14px 30px;border:0;border-radius:99px;font:700 15.5px Geist,system-ui,sans-serif;color:#fff;background:linear-gradient(180deg,#48BBFA,#2190E3)">I have upgraded, check again</button>' +
      '<button type="button" data-testid="trial-ended-signout" style="margin-top:12px;padding:10px;border:0;background:none;font:500 14px Geist,system-ui,sans-serif;color:#8d96b3">Sign out</button>';
    shown.querySelector('p').textContent = msg;
    shown.querySelector('[data-testid=trial-ended-retry]').onclick = function () { ask(true); };
    shown.querySelector('[data-testid=trial-ended-signout]').onclick = function () { try { localStorage.removeItem('otg-tok'); localStorage.removeItem('otg-user'); } catch (e) { } location.reload(); };
    document.body.appendChild(shown);
  }
  function welcome(d) {
    var k = 'otg-trial-welcomed', u = ls('otg-user'); try { if (localStorage.getItem(k) === u) return; } catch (e) { return; }
    if (document.querySelector('[data-testid=trial-welcome]')) return;
    var w = document.createElement('div'); w.setAttribute('data-testid', 'trial-welcome');
    w.style.cssText = 'position:fixed;inset:0;z-index:2147483646;display:flex;flex-direction:column;align-items:center;justify-content:center;padding:32px 28px;text-align:center;color:#fff;font-family:Geist,system-ui,sans-serif;background:linear-gradient(180deg,#0D2A4A,#060914 60%);opacity:0;transition:opacity .35s ease';
    w.innerHTML = '<div style="width:64px;height:64px;border-radius:20px;display:flex;align-items:center;justify-content:center;color:#9FE3FA;background:rgba(159,227,250,.1);box-shadow:0 0 0 1px rgba(159,227,250,.4) inset;margin-bottom:22px"><svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M20 12v9H4v-9M2 7h20v5H2zM12 21V7M12 7H7.5a2.5 2.5 0 1 1 0-5C11 2 12 7 12 7zM12 7h4.5a2.5 2.5 0 1 0 0-5C13 2 12 7 12 7z"/></svg></div>' +
      '<div style="font-size:12px;font-weight:700;letter-spacing:.18em;color:#9FE3FA;margin-bottom:10px">ON NOW ON THE GO</div>' +
      '<h1 data-testid="trial-welcome-title" style="font-size:27px;font-weight:800;letter-spacing:-.03em;line-height:1.15;margin:0 0 14px;max-width:340px">Welcome to your one-month free trial</h1>' +
      '<p data-testid="trial-welcome-message" style="font-size:15.5px;line-height:1.55;color:#c3cae0;max-width:360px;margin:0 0 28px"></p>' +
      '<button type="button" data-testid="trial-welcome-start" style="padding:14px 34px;border:0;border-radius:99px;font:700 15.5px Geist,system-ui,sans-serif;color:#fff;background:linear-gradient(180deg,#48BBFA,#2190E3)">Start watching</button>';
    w.querySelector('p').textContent = 'Movies, Live TV and Music are yours on your phone and tablet, free for the next ' + d.days_left + ' days. We hope you enjoy it.';
    w.querySelector('button').onclick = function () { try { localStorage.setItem(k, u); } catch (e) { } w.style.opacity = '0'; setTimeout(function () { w.remove(); }, 350); };
    document.body.appendChild(w); requestAnimationFrame(function () { w.style.opacity = '1'; });
  }
  function ask(reload) {
    var t = tok(); last = t; if (!t) return;
    fetch(base + '/api/otg/trial', { headers: { Authorization: 'Bearer ' + t }, cache: 'no-store' }).then(function (r) { return r.ok ? r.json() : null; }).then(function (d) {
      if (!d) return;
      window.OTG_TRIAL = d;
      if (d.ok && !d.full && d.days_left) welcome(d);
      if (!d.ok) block(d.message); else if (shown) { if (reload) location.reload(); else { shown.remove(); shown = null; } }
    }).catch(function () { });
  }
  /* Tells the ON NOW panel this customer has the app open, and what is playing, so the owner can see who is really using it. */
  var pApp = /tunes/i.test(location.pathname) ? 'tunes' : /live/i.test(location.pathname) ? 'livetv' : 'movies', pSes = '', pTitle = '';
  function uid() { return 'w' + Date.now().toString(36) + Math.random().toString(36).slice(2, 12); }
  function playingNow() {
    var on = [].some.call(document.querySelectorAll('video,audio'), function (v) { return !v.paused && !v.ended && v.currentTime > 0; });
    if (!on) return null;
    if (window.OTG_NOW && window.OTG_NOW.title) return window.OTG_NOW;
    var c = document.querySelector('[data-testid="player-channel"]'); if (c && c.textContent.trim()) return { title: c.textContent.trim(), kind: 'live_channel' };
    var m = navigator.mediaSession && navigator.mediaSession.metadata;
    if (m && m.title) return { title: m.artist ? m.title + ' - ' + m.artist : m.title, kind: pApp === 'tunes' ? 'music_track' : pApp === 'livetv' ? 'live_channel' : 'movie' };
    return null;
  }
  function pPost(path, body) { var t = tok(); if (!t) return; try { fetch(base + path, { method: 'POST', keepalive: true, headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + t }, body: JSON.stringify(body) }).catch(function () { }); } catch (e) { } }
  function pEnd() { if (pSes) pPost('/api/presence/end', { session_id: pSes, app: pApp }); pSes = ''; pTitle = ''; }
  function beat() {
    if (!tok() || document.hidden || shown) return pEnd();
    var n = playingNow(), title = n ? String(n.title).slice(0, 120) : 'Browsing';
    if (title !== pTitle) { pEnd(); pSes = uid(); pTitle = title; }
    pPost('/api/presence/heartbeat', { session_id: pSes, app: pApp, content_kind: n ? n.kind || 'movie' : 'browsing', content_title: title, device_hint: 'Phone or tablet', device_model: /iPhone/.test(navigator.userAgent) ? 'iPhone' : /iPad/.test(navigator.userAgent) ? 'iPad' : /Android/.test(navigator.userAgent) ? 'Android phone' : 'Web browser' });
  }
  setTimeout(beat, 4000); setInterval(beat, 30000);
  document.addEventListener('visibilitychange', function () { if (document.hidden) pEnd(); else setTimeout(beat, 1500); });
  window.addEventListener('pagehide', pEnd);
  ask();
  setInterval(function () { if (tok() !== last) ask(); }, 3000);
  setInterval(ask, 10 * 60 * 1000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden) ask(); });
})();
