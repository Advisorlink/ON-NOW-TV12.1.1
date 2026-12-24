/* On The Go one-month free trial: asks the ON NOW server whether this sign-in may carry on, and covers the app when the month is over. */
(function () {
  var last = null, shown = null, base = window.OTG_API_BASE || '';
  function tok() { try { return localStorage.getItem('otg-tok') || ''; } catch (e) { return ''; } }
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
  function ask(reload) {
    var t = tok(); last = t; if (!t) return;
    fetch(base + '/api/otg/trial', { headers: { Authorization: 'Bearer ' + t }, cache: 'no-store' }).then(function (r) { return r.ok ? r.json() : null; }).then(function (d) {
      if (!d) return;
      window.OTG_TRIAL = d;
      if (!d.ok) block(d.message); else if (shown) { if (reload) location.reload(); else { shown.remove(); shown = null; } }
    }).catch(function () { });
  }
  ask();
  setInterval(function () { if (tok() !== last) ask(); }, 3000);
  setInterval(ask, 10 * 60 * 1000);
  document.addEventListener('visibilitychange', function () { if (!document.hidden) ask(); });
})();
