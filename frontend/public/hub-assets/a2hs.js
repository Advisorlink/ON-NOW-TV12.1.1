/* "Add to Home Screen" help for iPhone and iPad, shared by Movies, Live TV and Music.
   A web page cannot press the browser's Share button for anyone so the steps say exactly where it is on their device. */
(function () {
  var ua = navigator.userAgent;
  var pad = /iPad/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  var droid = /Android/i.test(ua) && !/iPhone|iPad/.test(ua), ask = null;
  window.addEventListener('beforeinstallprompt', function (e) { e.preventDefault(); ask = e; var b = document.querySelector('[data-testid="a2hs-install"]'); if (b) b.style.display = 'block'; });
  var chrome = /CriOS/.test(ua), other = /FxiOS|EdgiOS|OPiOS|DuckDuckGo/.test(ua);
  var inApp = /FBAN|FBAV|FB_IAB|Instagram|Messenger|Line\/|GSA\/|Snapchat|TikTok|musical_ly|LinkedInApp|Twitter|Pinterest|WhatsApp|MicroMessenger/i.test(ua) || (/iPhone|iPad|iPod/.test(ua) && !/Safari\//.test(ua));
  var ver = +((ua.match(/Version\/(\d+)/) || [])[1] || 0);
  var where = pad || chrome || other ? 'top' : ver >= 26 ? 'corner' : 'bottom';
  var name = droid || chrome ? 'Chrome' : other ? 'your browser' : 'Safari';

  function steps() {
    if (droid) return ['Tap the \u22EE menu at the top right of your browser', 'Choose "Add to Home screen" (or "Install app")', 'Tap Install, then open it from your Home screen'];
    var one = chrome ? 'Tap the Share button at the top right of Chrome, in the address bar'
      : other ? 'Tap the menu button, then Share'
        : pad ? 'Tap the Share button at the top right of Safari. If it is not there, tap \u2022\u2022\u2022 first'
          : ver >= 26 ? 'Tap \u2022\u2022\u2022 at the bottom right of Safari, then tap Share'
            : 'Tap the Share button in the bar at the bottom of Safari';
    return [one, 'Choose "Add to Home Screen". If you can\'t see it, scroll down the list, or tap "More" (or "Edit Actions") first'];
  }

  /* root: the guide page. rows: its step rows, each holding a [data-a2hs] span for the words. */
  function enhance(root, rows) {
    if (!rows.length || root.getAttribute('data-a2hs-done')) return;
    root.setAttribute('data-a2hs-done', '1');
    var px = parseFloat(getComputedStyle(rows[0]).fontSize) || 15, t = steps();
    rows.forEach(function (r, i) {
      var s = r.querySelector('[data-a2hs]'); if (s && t[i]) s.textContent = t[i];
    });
    if (droid) {
      [].forEach.call(root.querySelectorAll('[data-testid="apple-logo"],.ap,[data-apple]'), function (x) { x.style.display = 'none'; });
      [].forEach.call(root.querySelectorAll('p,div'), function (x) { if (!x.children.length && /iPhone or iPad/.test(x.textContent)) x.textContent = 'It runs as an app on your phone, with nothing to download. Add it to your Home screen once and it opens like any other app.'; });
      var last = rows[rows.length - 1], w = document.createElement('div');
      w.style.cssText = 'font-size:' + px + 'px;margin-top:1.2em;max-width:34em';
      w.innerHTML = '<button type="button" data-testid="a2hs-install" style="display:' + (ask ? 'block' : 'none') + ';width:100%;font:800 1.05em inherit;font-family:inherit;color:#07101C;background:#9FE3FA;border:0;border-radius:99em;padding:.95em 1.4em;margin-bottom:1em">Install app</button>'
        + '<a data-testid="a2hs-skip" href="' + location.pathname + '?noguide=1" style="display:inline-block;font-weight:600;font-size:.9em;color:inherit;opacity:.65;text-decoration:underline">Not now, use it in the browser</a>';
      var btn = w.querySelector('button'), st = document.createElement('div');
      st.setAttribute('data-testid', 'a2hs-progress'); st.style.cssText = 'display:none;margin-bottom:1em;padding:1em 1.1em;border-radius:1em;border:1.5px solid #9FE3FA;background:rgba(159,227,250,.08)';
      w.insertBefore(st, w.firstChild);
      if (!document.getElementById('a2hs-kf')) { var k = document.createElement('style'); k.id = 'a2hs-kf'; k.textContent = '@keyframes a2hsSpin{to{transform:rotate(360deg)}}@keyframes a2hsBar{0%{left:-40%}100%{left:100%}}'; document.head.appendChild(k); }
      var show = function (h) { st.style.display = 'block'; st.innerHTML = h; }, done = false;
      var busy = function () { show('<div style="display:flex;align-items:center;gap:.8em;font-weight:800;font-size:1.05em"><span style="width:1.3em;height:1.3em;flex:none;border-radius:50%;border:.2em solid rgba(159,227,250,.3);border-top-color:#9FE3FA;animation:a2hsSpin .8s linear infinite"></span>Installing\u2026</div><div style="font-weight:400;font-size:.9em;line-height:1.45;opacity:.8;margin:.5em 0 .8em">Stay on this page. It takes a few seconds, then the app appears on your Home screen.</div><div style="position:relative;height:.35em;border-radius:1em;overflow:hidden;background:rgba(255,255,255,.14)"><i style="position:absolute;top:0;bottom:0;width:40%;border-radius:1em;background:#9FE3FA;animation:a2hsBar 1.2s ease-in-out infinite"></i></div>'); };
      var finished = function (sure) { if (done) return; done = true; show('<div style="font-weight:800;font-size:1.1em" data-testid="a2hs-installed">' + (sure ? 'Installed' : 'Nearly there') + '</div><div style="font-weight:400;font-size:.9em;line-height:1.45;opacity:.8;margin:.4em 0 .9em">' + (sure ? 'It is on your Home screen with your other apps. You can close this page.' : 'Check your Home screen or app list for the new icon. If it is not there yet, give it a few more seconds.') + '</div><a data-testid="a2hs-open" target="_blank" rel="noopener" href="' + location.pathname + '" style="display:block;text-align:center;font-weight:800;font-size:1.05em;color:#07101C;background:#9FE3FA;border-radius:99em;padding:.9em 1.4em;text-decoration:none">Open app</a>'); };
      window.addEventListener('appinstalled', function () { finished(true); });
      btn.onclick = function () {
        if (!ask) return; var e = ask; ask = null; btn.style.display = 'none'; e.prompt();
        e.userChoice.then(function (c) {
          if (c && c.outcome === 'accepted') { busy(); setTimeout(function () { finished(false); }, 45000); }
          else { st.style.display = 'none'; ask = e; btn.style.display = 'block'; }
        }, function () { btn.style.display = 'block'; });
      };
      last.parentNode.insertBefore(w, last.nextSibling);
    }
    var box = document.createElement('div');
    box.style.cssText = 'font-size:' + px + 'px;margin-bottom:1em;max-width:34em';
    if (inApp) {
      box.setAttribute('data-testid', 'a2hs-open-safari');
      box.innerHTML = '<div style="border:1.5px solid #9FE3FA;border-radius:1em;padding:1em;background:rgba(159,227,250,.08)"><div style="font-weight:800;font-size:1.1em">Open this page in Safari first</div>'
        + '<div style="font-weight:400;font-size:.9em;line-height:1.5;opacity:.8;margin:.4em 0 .9em">It is open inside another app, which cannot add it to your Home Screen. Copy the link, open ' + name + ', and paste it into the address bar.</div>'
        + '<button type="button" data-testid="a2hs-copy-link" style="font:700 1em inherit;font-family:inherit;color:#07101C;background:#9FE3FA;border:0;border-radius:99em;padding:.7em 1.4em">Copy link</button></div>';
      var b = box.querySelector('button');
      b.onclick = function () {
        var url = location.href.split('#')[0], done = function () { b.textContent = 'Link copied. Now open ' + name; };
        if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(url).then(done, function () { window.prompt('Copy this link, then paste it in ' + name, url); });
        else window.prompt('Copy this link, then paste it in ' + name, url);
      };
      root.insertBefore(box, rows[0]);
    }
  }
  window.A2HS = { droid: droid, enhance: enhance, where: where, inApp: inApp };
})();
