/* "Add to Home Screen" help for iPhone and iPad, shared by Movies, Live TV and Music.
   A web page cannot press the browser's Share button for anyone, so this says exactly where it is on their device and points at it. */
(function () {
  var ua = navigator.userAgent;
  var pad = /iPad/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
  var chrome = /CriOS/.test(ua), other = /FxiOS|EdgiOS|OPiOS|DuckDuckGo/.test(ua);
  var inApp = /FBAN|FBAV|FB_IAB|Instagram|Messenger|Line\/|GSA\/|Snapchat|TikTok|musical_ly|LinkedInApp|Twitter|Pinterest|WhatsApp|MicroMessenger/i.test(ua) || (/iPhone|iPad|iPod/.test(ua) && !/Safari\//.test(ua));
  var ver = +((ua.match(/Version\/(\d+)/) || [])[1] || 0);
  var where = pad || chrome || other ? 'top' : ver >= 26 ? 'corner' : 'bottom';
  var name = chrome ? 'Chrome' : other ? 'your browser' : 'Safari';

  function steps() {
    var one = chrome ? 'Tap the Share button at the top right of Chrome, in the address bar'
      : other ? 'Tap the menu button, then Share'
        : pad ? 'Tap the Share button at the top right of Safari. If it is not there, tap \u2022\u2022\u2022 first'
          : ver >= 26 ? 'Tap \u2022\u2022\u2022 at the bottom right of Safari, then tap Share'
            : 'Tap the Share button in the bar at the bottom of Safari';
    return [one, 'Scroll down the list and choose "Add to Home Screen"'];
  }

  var tip = null, timer = 0;
  function point(px) {
    if (inApp) return;
    if (tip) tip.remove();
    tip = document.createElement('div');
    tip.setAttribute('data-testid', 'a2hs-pointer');
    var up = where === 'top', arrow = '<div style="font-size:1.7em;line-height:1;animation:a2hsB .7s ease-in-out infinite alternate">' + (up ? '\u2191' : '\u2193') + '</div>';
    tip.style.cssText = 'position:fixed;z-index:2147483000;font:700 ' + px + 'px/1.35 -apple-system,system-ui,sans-serif;color:#07101C;background:#9FE3FA;border-radius:1em;padding:.5em 1em;white-space:nowrap;text-align:center;box-shadow:0 .6em 2em rgba(0,0,0,.6);'
      + (up ? 'top:calc(env(safe-area-inset-top) + .6em);right:.8em' : where === 'corner' ? 'bottom:calc(env(safe-area-inset-bottom) + .6em);right:.8em' : 'bottom:calc(env(safe-area-inset-bottom) + .6em);left:50%;transform:translateX(-50%)');
    tip.innerHTML = (up ? arrow : '') + '<div>' + name + '\u2019s Share button is ' + (up ? 'up here' : 'down here') + '</div>' + (up ? '' : arrow);
    document.body.appendChild(tip);
    clearTimeout(timer); timer = setTimeout(function () { if (tip) { tip.remove(); tip = null; } }, 7000);
  }

  /* root: the guide page. rows: its step rows, each holding a [data-a2hs] span for the words. */
  function enhance(root, rows) {
    if (!rows.length || root.getAttribute('data-a2hs-done')) return;
    root.setAttribute('data-a2hs-done', '1');
    var px = parseFloat(getComputedStyle(rows[0]).fontSize) || 15, t = steps();
    if (!document.getElementById('a2hs-css')) { var c = document.createElement('style'); c.id = 'a2hs-css'; c.textContent = '@keyframes a2hsB{to{transform:translateY(.25em)}}'; document.head.appendChild(c); }
    rows.forEach(function (r, i) {
      var s = r.querySelector('[data-a2hs]'); if (s && t[i]) s.textContent = t[i];
      r.style.cursor = 'pointer'; r.onclick = function () { point(px); };
    });
    var box = document.createElement('div');
    box.style.cssText = 'font-size:' + px + 'px;margin-bottom:1em;max-width:34em';
    if (inApp) {
      box.setAttribute('data-testid', 'a2hs-open-safari');
      box.innerHTML = '<div style="border:1.5px solid #9FE3FA;border-radius:1em;padding:1em;background:rgba(159,227,250,.08)"><div style="font-weight:800;font-size:1.1em">Open this page in Safari first</div>'
        + '<div style="font-weight:400;font-size:.9em;line-height:1.5;opacity:.8;margin:.4em 0 .9em">It is open inside another app, which cannot add it to your Home Screen. Copy the link, open Safari, and paste it into the address bar.</div>'
        + '<button type="button" data-testid="a2hs-copy-link" style="font:700 1em inherit;font-family:inherit;color:#07101C;background:#9FE3FA;border:0;border-radius:99em;padding:.7em 1.4em">Copy link</button></div>';
      var b = box.querySelector('button');
      b.onclick = function () {
        var url = location.href.split('#')[0], done = function () { b.textContent = 'Link copied. Now open Safari'; };
        if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(url).then(done, function () { window.prompt('Copy this link, then paste it in Safari', url); });
        else window.prompt('Copy this link, then paste it in Safari', url);
      };
      root.insertBefore(box, rows[0]);
    } else {
      box.setAttribute('data-testid', 'a2hs-note');
      box.innerHTML = '<div style="font-weight:600;font-size:.87em;line-height:1.5;color:#9FE3FA">The pictures below are only a guide, they are not buttons. The real Share button is in ' + name + '\u2019s own bar. Tap a step and an arrow shows you where.</div>';
      root.insertBefore(box, rows[0]);
      setTimeout(function () { point(px); }, 900);
    }
  }
  window.A2HS = { enhance: enhance, where: where, inApp: inApp };
})();
