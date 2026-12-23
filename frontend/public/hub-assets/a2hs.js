/* Install help shared by Movies, Live TV and Music: "Add to Home Screen" steps on iPhone and iPad, an Install app button on Android.
   A web page cannot press the browser's Share button for anyone so the steps say exactly where it is on their device. */
(function () {
  var ua = navigator.userAgent;
  /* Music is green; Movies and Live TV keep the ice blue. */
  var TUNES = /^\/tunes/.test(location.pathname), ACC = TUNES ? '#1ED760' : '#9FE3FA', ACCN = TUNES ? '30,215,96' : '159,227,250';
  var pad = /iPad/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  var droid = /Android/i.test(ua) && !/iPhone|iPad/.test(ua), ask = null;
  /* Music loads this file late, after the browser has already made its install offer, so the page keeps that offer in window.__bip. */
  ask = window.__bip || null;
  window.addEventListener('beforeinstallprompt', function (e) { e.preventDefault(); ask = e; });
  /* On Android one installed app can end up showing another app's page inside its own window. That page looks installed
     to the browser but is not: it has no icon of its own. It only counts as installed when it was opened as itself. */
  var standalone = navigator.standalone === true || !!(window.matchMedia && matchMedia('(display-mode: standalone)').matches);
  var base = function (path) { return (path.split('/')[1] || '').replace(/\.html$/, ''); };
  var foreign = false, sure = !droid, ownKey = 'a2hs-own:' + base(location.pathname);
  if (droid && standalone) {
    var flag = ''; try { flag = sessionStorage.getItem(ownKey) || ''; } catch (x) { }
    if (/[?&]pwa=1/.test(location.search)) flag = 'm';
    if (!flag) {
      var ref = document.referrer || '', from = ref.indexOf(location.origin + '/') === 0 ? base(ref.slice(location.origin.length).split(/[?#]/)[0]) : null;
      if (from !== null && from !== base(location.pathname)) foreign = true; else flag = '1';
    }
    if (flag) try { sessionStorage.setItem(ownKey, flag); } catch (x) { }
    sure = flag === 'm';
  }
  var inChrome = function (extra) { return 'intent://' + location.host + location.pathname + (extra || '') + '#Intent;scheme=https;package=com.android.chrome;S.browser_fallback_url=' + encodeURIComponent(location.origin + location.pathname + '?noguide=1') + ';end'; };
  if (droid) { var hs = document.createElement('style'); hs.textContent = '[data-testid="apple-logo"]{display:none!important}'; document.head.appendChild(hs); }
  var chrome = /CriOS/.test(ua), other = /FxiOS|EdgiOS|OPiOS|DuckDuckGo/.test(ua);
  var inApp = /FBAN|FBAV|FB_IAB|Instagram|Messenger|Line\/|GSA\/|Snapchat|TikTok|musical_ly|LinkedInApp|Twitter|Pinterest|WhatsApp|MicroMessenger/i.test(ua) || (/iPhone|iPad|iPod/.test(ua) && !/Safari\//.test(ua));
  var ver = +((ua.match(/Version\/(\d+)/) || [])[1] || 0);
  var where = pad || chrome || other ? 'top' : ver >= 26 ? 'corner' : 'bottom';
  var name = droid || chrome ? 'Chrome' : other ? 'your browser' : 'Safari';

  function steps() {
    if (droid) return ['Tap the \u22EE menu at the top right of your browser', 'Choose "Install app" (or "Add to Home screen")', 'Tap Install, then open it from your Home screen'];
    var one = chrome ? 'Tap the Share button at the top right of Chrome, in the address bar'
      : other ? 'Tap the menu button, then Share'
        : pad ? 'Tap the Share button at the top right of Safari. If it is not there, tap \u2022\u2022\u2022 first'
          : ver >= 26 ? 'Tap \u2022\u2022\u2022 in Safari\'s bar at the bottom of the screen, then tap Share. If the Share button (a square with an arrow) is already in that bar, tap it instead'
            : 'Tap the Share button in the bar at the bottom of Safari';
    return [one, 'Choose "Add to Home Screen". If you can\'t see it, tap "View More" (or "More"), or scroll down the list'];
  }

  /* root: the guide page. rows: its step rows, each holding a [data-a2hs] span for the words. */
  function enhance(root, rows) {
    if (!rows.length || root.getAttribute('data-a2hs-done')) return;
    root.setAttribute('data-a2hs-done', '1');
    var px = parseFloat(getComputedStyle(rows[0]).fontSize) || 15, t = steps();
    /* The round pictures looked like buttons people could tap. They are numbered steps now. */
    rows.forEach(function (r, i) {
      var s = r.querySelector('[data-a2hs]'); if (s && t[i]) s.textContent = t[i];
      var ic = r.firstElementChild; if (ic && ic !== s) ic.innerHTML = '<b style="font-size:1.15em;font-weight:800;color:' + ACC + '">' + (i + 1) + '</b>';
    });
    var last = rows[rows.length - 1];
    if (!droid && !inApp) {
      var tip = document.createElement('div'); tip.setAttribute('data-testid', 'a2hs-where');
      tip.style.cssText = 'font-size:' + px * .87 + 'px;font-weight:400;line-height:1.45;opacity:.7;margin-top:.9em;max-width:34em';
      tip.textContent = 'You do these in ' + name + '\'s own bar at the edge of the screen. There is nothing to tap on this page.';
      last.parentNode.insertBefore(tip, last.nextSibling);
    }
    if (droid) {
      [].forEach.call(root.querySelectorAll('[data-testid="apple-logo"],.ap,[data-apple]'), function (x) { x.style.display = 'none'; });
      [].forEach.call(root.querySelectorAll('h1,p,div'), function (x) {
        if (x.children.length) return;
        if (/Add it to your Home Screen/.test(x.textContent)) x.textContent = 'Install the app';
        else if (/iPhone or iPad/.test(x.textContent)) x.textContent = 'It installs on your phone like any other app. Tap Install app, then tap Install when your phone asks.';
      });
      rows.forEach(function (r) { r.style.display = 'none'; });
      var w = document.createElement('div');
      w.style.cssText = 'font-size:' + px + 'px;margin-top:1.2em;max-width:34em';
      w.innerHTML = '<button type="button" data-testid="a2hs-install" style="display:block;width:100%;text-align:center;font:800 1.05em inherit;font-family:inherit;color:#07101C;background:' + ACC + ';border:0;border-radius:99em;padding:.95em 1.4em;margin-bottom:1em">Install app</button>'
        + '<a data-testid="a2hs-skip" href="' + location.pathname + '?noguide=1" style="display:inline-block;font-weight:600;font-size:.9em;color:inherit;opacity:.65;text-decoration:underline">Not now, use it in the browser</a>';
      var btn = w.querySelector('button'), st = document.createElement('div');
      st.setAttribute('data-testid', 'a2hs-progress'); st.style.cssText = 'display:none;margin-bottom:1em;padding:1em 1.1em;border-radius:1em;border:1.5px solid ' + ACC + ';background:rgba(' + ACCN + ',.08)';
      w.insertBefore(st, w.firstChild);
      if (!document.getElementById('a2hs-kf')) { var k = document.createElement('style'); k.id = 'a2hs-kf'; k.textContent = '@keyframes a2hsSpin{to{transform:rotate(360deg)}}@keyframes a2hsBar{0%{left:-40%}100%{left:100%}}'; document.head.appendChild(k); }
      var show = function (h) { st.style.display = 'block'; st.innerHTML = h; }, done = false, t0 = 0, how = null, key = 'a2hs-done:' + location.pathname;
      var mark = function (v) { try { if (v) localStorage.setItem(key, '1'); else localStorage.removeItem(key); } catch (x) { } };
      var body = function (head, sub, id) { return '<div style="font-weight:800;font-size:1.1em" data-testid="' + id + '">' + head + '</div><div style="font-weight:400;font-size:.9em;line-height:1.45;opacity:.8;margin:.4em 0 .9em">' + sub + '</div>'; };
      /* Opens the installed app itself. If the phone will not hand over to it, the app opens right here in the browser instead, never the install page again. */
      var open = '<a data-testid="a2hs-open" href="intent://' + location.host + location.pathname + '?noguide=1#Intent;scheme=https;S.browser_fallback_url=' + encodeURIComponent(location.origin + location.pathname + '?noguide=1') + ';end" style="display:block;text-align:center;font-weight:800;font-size:1.05em;color:#07101C;background:' + ACC + ';border-radius:99em;padding:.9em 1.4em;text-decoration:none">Open app</a>';
      /* This phone already has it, so the page says so rather than offering to install it again. */
      var already = function () {
        if (done) return; btn.style.display = 'none';
        show(body('Already installed', 'It is on this phone. Open it from your Home screen or your app list, where it sits with your other apps.', 'a2hs-already') + open + '<button type="button" data-testid="a2hs-again" style="display:block;margin:.9em auto 0;font:600 .9em inherit;font-family:inherit;color:inherit;opacity:.65;text-decoration:underline;background:none;border:0">I can\'t find it, install again</button>');
        st.querySelector('[data-testid="a2hs-again"]').onclick = function () { mark(false); st.style.display = 'none'; btn.style.display = 'block'; };
      };
      var spin = function (head, sub, bar) { show('<div style="display:flex;align-items:center;gap:.8em;font-weight:800;font-size:1.05em" data-testid="a2hs-state"><span style="width:1.3em;height:1.3em;flex:none;border-radius:50%;border:.2em solid rgba(' + ACCN + ',.3);border-top-color:' + ACC + ';animation:a2hsSpin .8s linear infinite"></span>' + head + '</div><div style="font-weight:400;font-size:.9em;line-height:1.45;opacity:.8;margin:.5em 0 ' + (bar ? '.8em' : '0') + '">' + sub + '</div>' + (bar ? '<div style="position:relative;height:.35em;border-radius:1em;overflow:hidden;background:rgba(255,255,255,.14)"><i style="position:absolute;top:0;bottom:0;width:40%;border-radius:1em;background:' + ACC + ';animation:a2hsBar 1.2s ease-in-out infinite"></i></div>' : '')); };
      var busy = function () { t0 = Date.now(); spin('Installing\u2026', 'Stay on this page. It takes a few seconds, then the app appears on your Home screen.', true); };
      var finished = function (sure) { if (done) return; done = true; mark(true); btn.style.display = 'none'; if (how) how.style.display = 'none'; rows.forEach(function (r) { r.style.display = 'none'; }); show(body(sure ? 'Installed' : 'Nearly there', sure ? 'It is on your Home screen or in your app list with your other apps. It can take a few more seconds to appear. You can close this page.' : 'Check your Home screen or app list for the new icon. If it is not there yet, give it a few more seconds.', 'a2hs-installed') + open); };
      /* The browser did not offer its install message, so the steps for its own menu are shown instead. */
      var manual = function () {
        if (done) return; st.style.display = 'none'; btn.style.display = 'none';
        if (!how) { how = document.createElement('div'); how.setAttribute('data-testid', 'a2hs-manual'); how.style.cssText = 'font-size:' + px * .93 + 'px;font-weight:400;line-height:1.5;opacity:.85;margin-bottom:1em;max-width:34em'; how.textContent = 'Your browser did not offer to install it from here. Install it from the browser menu instead. If it is already installed, open it from your Home screen.'; rows[0].parentNode.insertBefore(how, rows[0]); }
        how.style.display = 'block'; rows.forEach(function (r) { r.style.display = 'flex'; });
      };
      /* Chrome can report the install a moment before the icon is really there, so "Installing" always stays up for a few seconds. */
      window.addEventListener('appinstalled', function () { setTimeout(function () { finished(true); }, t0 ? Math.max(0, 6000 - (Date.now() - t0)) : 0); });
      var go = function () {
        var e = ask, bad = function () { manual(); }; ask = null; window.__bip = null; btn.style.display = 'none';
        spin('Tap Install', 'Your phone is asking if you want to install it. Tap Install to carry on.', false);
        try { var p = e.prompt(); if (p && p.catch) p.catch(bad); } catch (x) { return bad(); }
        e.userChoice.then(function (c) {
          if (c && c.outcome === 'accepted') { busy(); setTimeout(function () { finished(false); }, 45000); }
          else { st.style.display = 'none'; btn.style.display = 'block'; }
        }, bad);
      };
      btn.onclick = function () {
        ask = ask || window.__bip || null;
        if (ask) return go();
        btn.style.display = 'none'; spin('Getting ready\u2026', 'One moment.', false);
        var n = 0, t = setInterval(function () { ask = ask || window.__bip || null; if (ask) { clearInterval(t); go(); } else if (++n >= 8) { clearInterval(t); manual(); } }, 300);
      };
      last.parentNode.insertBefore(w, last.nextSibling);
      if (foreign) {
        /* Another app's window cannot install this one. Chrome can. */
        btn.textContent = 'Open in Chrome to install'; btn.setAttribute('data-testid', 'a2hs-open-chrome');
        btn.onclick = function () { location.href = inChrome(); };
        [].forEach.call(root.querySelectorAll('h1,p,div'), function (x) { if (!x.children.length && /installs on your phone like any other app/.test(x.textContent)) x.textContent = 'This page is open inside another ON NOW app, so it is not installed as its own app yet. Open it in Chrome, then tap Install app.'; });
        return;
      }
      /* The phone's own answer decides, when the browser can ask it. A remembered install alone is not proof: the app may have been removed since. */
      var had = false; try { had = !!localStorage.getItem(key); } catch (x) { }
      if (navigator.getInstalledRelatedApps) navigator.getInstalledRelatedApps().then(function (l) { if (l && l.length) already(); else mark(false); }, function () { });
      else if (had) {
        var o = document.createElement('a'); o.setAttribute('data-testid', 'a2hs-have-it'); o.href = location.pathname + '?noguide=1';
        o.style.cssText = 'display:block;margin:0 0 1em;font-weight:600;font-size:.9em;color:inherit;opacity:.65;text-decoration:underline';
        o.textContent = 'Already installed? Open it from your Home screen, or tap here';
        w.insertBefore(o, btn.nextSibling);
      }
    }
    var box = document.createElement('div');
    box.style.cssText = 'font-size:' + px + 'px;margin-bottom:1em;max-width:34em';
    if (inApp) {
      box.setAttribute('data-testid', 'a2hs-open-safari');
      box.innerHTML = '<div style="border:1.5px solid ' + ACC + ';border-radius:1em;padding:1em;background:rgba(' + ACCN + ',.08)"><div style="font-weight:800;font-size:1.1em">Open this page in Safari first</div>'
        + '<div style="font-weight:400;font-size:.9em;line-height:1.5;opacity:.8;margin:.4em 0 .9em">It is open inside another app, which cannot add it to your Home Screen. Copy the link, open ' + name + ', and paste it into the address bar.</div>'
        + '<button type="button" data-testid="a2hs-copy-link" style="font:700 1em inherit;font-family:inherit;color:#07101C;background:' + ACC + ';border:0;border-radius:99em;padding:.7em 1.4em">Copy link</button></div>';
      var b = box.querySelector('button');
      b.onclick = function () {
        var url = location.href.split('#')[0], done = function () { b.textContent = 'Link copied. Now open ' + name; };
        if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(url).then(done, function () { window.prompt('Copy this link, then paste it in ' + name, url); });
        else window.prompt('Copy this link, then paste it in ' + name, url);
      };
      root.insertBefore(box, rows[0]);
    }
  }
  /* Sign-in screens on Android: when the phone says this app is not installed, offer the way to install it. */
  function offer(el) {
    if (!droid || !standalone || foreign || sure || !el || !navigator.getInstalledRelatedApps || el.querySelector('[data-testid="a2hs-offer"]')) return;
    navigator.getInstalledRelatedApps().then(function (l) {
      if ((l && l.length) || el.querySelector('[data-testid="a2hs-offer"]')) return;
      var a = document.createElement('a'); a.setAttribute('data-testid', 'a2hs-offer'); a.href = inChrome();
      a.style.cssText = 'display:block;margin-top:18px;font-size:14px;font-weight:700;color:' + ACC + ';text-decoration:underline';
      a.textContent = 'Not on your Home screen yet? Install this app';
      el.appendChild(a);
    }, function () { });
  }
  window.A2HS = { droid: droid, enhance: enhance, where: where, inApp: inApp, alone: standalone && !foreign, foreign: foreign, offer: offer };
})();
