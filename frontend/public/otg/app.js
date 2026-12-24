/* On The Go Movies for iPhone / iPad: the phone screens of ON NOW Movies, drawn for Safari. */
(function () {
var NETWORKS = window.NETWORKS, STUDIOS = window.STUDIOS, BOX_SETS = window.BOX_SETS, LOOKS = window.LOOKS, AVATAR_IDS = window.AVATAR_IDS;
var LOGO = 'hub-assets/otg-logo.png';
var APPLE = function (css) { return '<div data-testid="apple-logo" style="display:flex;align-items:center;width:max-content;' + css + '"><svg viewBox="0 0 24 24" fill="#fff" style="display:block;width:32rem;height:32rem;flex:none"><path d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701"/></svg><span style="margin:5rem 0 0 7rem;font:600 29rem/1 -apple-system,BlinkMacSystemFont,\'SF Pro Display\',\'Helvetica Neue\',Helvetica,Arial,sans-serif;letter-spacing:-.4rem;color:#fff">Apple</span></div>'; };
var $ = function (s, r) { return (r || document).querySelector(s); };
var esc = function (x) { var d = document.createElement('i'); d.textContent = x == null ? '' : String(x); return d.innerHTML.replace(/"/g, '&quot;'); };
var LS = function (k, v) { if (v === undefined) { try { return JSON.parse(localStorage.getItem('otg-' + k)); } catch (e) { return null; } } localStorage.setItem('otg-' + k, JSON.stringify(v)); };
var jp = function (s, d) { try { var v = JSON.parse(s); return v == null ? d : v; } catch (e) { return d; } };
var sv = function (p) { return '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' + p + '</svg>'; };
var I = {
  home: sv('<path d="M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8"/><path d="M3 10a2 2 0 0 1 .7-1.5l7-6a2 2 0 0 1 2.6 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>'),
  search: sv('<circle cx="11" cy="11" r="8"/><path d="m21 21-4.3-4.3"/>'),
  movies: sv('<rect width="18" height="18" x="3" y="3" rx="2"/><path d="M7 3v18M3 7.5h4M3 12h18M3 16.5h4M17 3v18M17 7.5h4M17 16.5h4"/>'),
  series: sv('<rect width="20" height="15" x="2" y="7" rx="2"/><path d="m17 2-5 5-5-5"/>'),
  mylist: sv('<path d="m16 6 4 14M12 6v14M8 8v12M4 4v16"/>'),
  play: sv('<path d="m6 3 14 9-14 9z"/>'), info: sv('<circle cx="12" cy="12" r="10"/><path d="M12 16v-4M12 8h.01"/>'),
  plus: sv('<path d="M5 12h14M12 5v14"/>'), check: sv('<path d="M20 6 9 17l-5-5"/>'),
  star: sv('<path d="m12 2 3.1 6.3 6.9 1-5 4.8 1.2 6.9-6.2-3.2L5.8 21 7 14.1 2 9.3l6.9-1z"/>'),
  back: sv('<path d="m12 19-7-7 7-7M19 12H5"/>'), refresh: sv('<path d="M3 12a9 9 0 0 1 9-9 9.8 9.8 0 0 1 6.7 2.7L21 8"/><path d="M21 3v5h-5M21 12a9 9 0 0 1-9 9 9.8 9.8 0 0 1-6.7-2.7L3 16"/><path d="M8 16H3v5"/>'),
  user: sv('<path d="M19 21v-2a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4v2"/><circle cx="12" cy="7" r="4"/>'),
  out: sv('<path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9"/>'), login: sv('<path d="M15 3h4a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-4M10 17l5-5-5-5M15 12H3"/>'),
  vol: sv('<path d="M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M18.6 5.4a9 9 0 0 1 0 13.2"/>'), mute: sv('<path d="M11 5 6 9H2v6h4l5 4zM22 9l-6 6M16 9l6 6"/>'),
  swap: sv('<path d="m16 3 4 4-4 4M20 7H4M8 21l-4-4 4-4M4 17h16"/>'), cc: sv('<rect x="2" y="5" width="20" height="14" rx="2"/><path d="M10 10.5a2 2 0 1 0 0 3M17 10.5a2 2 0 1 0 0 3"/>'),
  note: sv('<path d="M9 18V5l12-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="18" cy="16" r="3"/>'), cog: sv('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-2.8 1.2V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-2.9-1.2l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0-1.2-2.8H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.2-2.9l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 2.8-1.2V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 2.9 1.2l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0 1.2 2.8h.1a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1.1z"/>'),
  x: sv('<path d="M18 6 6 18M6 6l12 12"/>'), pause: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M6 5h4v14H6zM14 5h4v14h-4z"/></svg>',
  playf: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M8 5v14l11-7z"/></svg>', next: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="m6 18 8.5-6L6 6zM16 6v12h2V6z"/></svg>',
  rew: sv('<path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/>'), fwd: sv('<path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/>'),
  full: sv('<path d="M8 3H5a2 2 0 0 0-2 2v3M21 8V5a2 2 0 0 0-2-2h-3M3 16v3a2 2 0 0 0 2 2h3M16 21h3a2 2 0 0 0 2-2v-3"/>'),
  share: sv('<path d="M12 15V3M8 7l4-4 4 4M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-7"/>'), add: sv('<rect x="4" y="4" width="16" height="16" rx="4"/><path d="M12 8v8M8 12h8"/>')
};
var tok = LS('tok') || '', user = LS('user') || '';
var stage = $('#stage'), tabsEl = $('#tabs');

/* ---------- network ---------- */
function api(p, o) {
  o = o || {}; o.headers = Object.assign({ 'Content-Type': 'application/json' }, tok ? { Authorization: 'Bearer ' + tok, 'X-OTG': '1' } : {}, o.headers || {});
  return fetch(p, o).then(function (r) { if (r.status === 401 && o.auth) { signOut(); throw new Error('401'); } if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); });
}
var memo = {};
function get(p) { if (!memo[p]) memo[p] = api(p).catch(function (e) { delete memo[p]; throw e; }); return memo[p]; }
function toast(m, ms) { var t = $('#toast'); t.innerHTML = '<span data-testid="toast">' + esc(m) + '</span>'; clearTimeout(toast.t); toast.t = setTimeout(function () { t.innerHTML = ''; }, ms || 3800); }
function wimg(u, w) { return (u || '').replace(/\/t\/p\/[^/]+\//, '/t/p/' + w + '/'); }
function r1(v) { var n = parseFloat(v); return n > 0 ? n.toFixed(1) : ''; }

/* ---------- titles ---------- */
var known = {};
function keep(t) { known[t.id] = t; return t; }
function catT(o) { var id = o.imdb_id || o.id || ''; if (id.indexOf('tt') !== 0) return null; return keep({ id: id, type: o.type || 'movie', name: o.name || '', poster: (o.poster || '').replace('/poster/small/', '/poster/medium/'), backdrop: o.background || '', year: o.releaseInfo || o.year || '', rating: r1(o.imdbRating), synopsis: o.description || '', tmdb: o.moviedb_id ? String(o.moviedb_id) : '' }); }
function trendT(o) { return keep({ id: 'tmdb:' + o.type + ':' + o.tmdb_id, type: o.type || 'movie', name: o.title || '', poster: o.poster || '', backdrop: o.backdrop || '', year: String(o.year || ''), rating: r1(o.rating), synopsis: o.synopsis || '', tmdb: String(o.tmdb_id) }); }
function tmdbT(o, key) { if (!(o.tmdb_id > 0) || !o.poster) return null; var k = o[key || 'type'], type = (k === 'tv' || k === 'series') ? 'series' : 'movie', imdb = o.imdb_id || ''; return keep({ id: imdb.indexOf('tt') === 0 ? imdb : 'tmdb:' + type + ':' + o.tmdb_id, type: type, name: o.title || '', poster: o.poster, backdrop: o.backdrop || '', year: String(o.year || ''), rating: r1(o.rating), synopsis: o.synopsis || o.overview || '', tmdb: String(o.tmdb_id) }); }
function uniq(l) { var s = {}; return l.filter(function (t) { return t && !s[t.id] && (s[t.id] = 1); }); }
function artFor(t) { return t.backdrop || (t.id.indexOf('tt') === 0 ? 'https://images.metahub.space/background/medium/' + t.id + '/img' : ''); }
var Cat = {
  catalog: function (type, id, genre) { return get('/api/addons/com.linvo.cinemeta/catalog/' + type + '/' + id + (genre ? '?genre=' + encodeURIComponent(genre) : '')).then(function (d) { return ((d.data || {}).metas || []).map(catT).filter(Boolean); }); },
  trending: function () { return get('/api/tmdb/trending').then(function (d) { return (d.data || []).map(trendT).filter(function (t) { return t.backdrop; }).slice(0, 10); }); },
  search: function (q) { return get('/api/tmdb/search?q=' + encodeURIComponent(q)).then(function (d) { return (d.data || []).map(trendT).filter(function (t) { return t.poster; }); }); },
  imdbFor: function (t) { if (t.id.indexOf('tt') === 0) return Promise.resolve(t.id); var k = t.type === 'series' ? 'tv' : 'movie'; return get('/api/tmdb/imdb/' + k + '/' + t.tmdb).then(function (d) { return d.imdb_id || ''; }); },
  meta: function (type, id) {
    return get('/api/meta/' + type + '/' + id).then(function (d) {
      var m = d.data && d.data.meta, t = m && catT(m); if (!t) throw new Error('no meta'); t.type = type;
      var eps = (m.videos || []).map(function (e) { var s = parseInt(e.season), n = parseInt(e.episode || e.number); if (!(s > 0) || !(n > 0)) return null; return { id: e.id || id + ':' + s + ':' + n, season: s, number: n, name: e.name || e.title || 'Episode ' + n, overview: e.overview || e.description || '', thumb: e.thumbnail || '' }; }).filter(Boolean).sort(function (a, b) { return a.season - b.season || a.number - b.number; });
      return { t: t, genres: m.genres || m.genre || [], runtime: m.runtime || '', episodes: eps };
    });
  },
  tmdbId: function (t) { if (t.tmdb) return Promise.resolve(t.tmdb); if (t.id.indexOf('tt') !== 0) return Promise.resolve(''); return get('/api/tmdb/find-by-imdb/' + t.id).then(function (d) { return d.tmdb_id > 0 ? String(d.tmdb_id) : ''; }); },
  brand: function (b, type, page) { return get('/api/' + b.kind + '/' + b.slug + '?type=' + type + '&page=' + page + '&region=' + (b.region || 'US')).then(function (d) { d = d.data || {}; return [(d.results || []).map(function (o) { return tmdbT(o); }).filter(Boolean), d.total_pages || 1]; }); }
};
var body = function (j) { return j.data || j; }, kind = function (t) { return t.type === 'series' ? 'tv' : 'movie'; };

/* ---------- account + cloud copy (same keys as ON NOW TV V2) ---------- */
var D = {}, dirty = {}, profiles = [], profile = null, cw = [], myList = [], watched = [];
var sfx = function () { return ':' + user.replace(/[^A-Za-z0-9_-]+/g, '_'); }, K = function (b) { return b + ':' + (profile ? profile.id : 'global'); };
function signOut() { tok = ''; user = ''; LS('tok', ''); LS('user', ''); LS('profile', ''); D = {}; profile = null; memo = {}; boot(); }
function loadStore() {
  return api('/api/vesper/sync/pull', { auth: true }).catch(function () { return {}; }).then(function (d) {
    D = (d && d.data) || {};
    var arr = jp(D['onnowtv-profiles-v1' + sfx()] || D['onnowtv-profiles-v1'] || '[]', []);
    profiles = arr.map(function (p) { return { id: p.id, name: p.name || 'Profile', kids: !!p.kids, avatarId: p.avatarId || '', pin: (p.pin || '').length === 4 ? p.pin : '' }; });
    if (!profiles.length) profiles = [{ id: 'global', name: user || 'Me', kids: false, avatarId: '', pin: '' }];
    var last = LS('profile'), was = profiles.filter(function (p) { return p.id === last; })[0];
    profile = profiles.length === 1 ? profiles[0] : (was && !was.pin ? was : null);
    if (profile) readProfile();
  });
}
function readProfile() {
  var th = D[K('onnowtv-theme')] || '', look = LOOKS.filter(function (l) { return l.id === th; })[0], st = document.documentElement.style;
  ['--lg1', '--lg2', '--brand', '--brandhi', '--violet', '--violethi', '--violetdeep', '--haze', '--tile'].forEach(function (v) { st.removeProperty(v); });
  if (look && look.id) { st.setProperty('--lg1', look.bright); st.setProperty('--lg2', look.accent); st.setProperty('--brand', look.accent); st.setProperty('--brandhi', look.bright); st.setProperty('--violet', look.accent); st.setProperty('--violethi', look.bright); st.setProperty('--violetdeep', 'color-mix(in srgb,' + look.accent + ',#000 22%)'); st.setProperty('--haze', 'color-mix(in srgb,' + look.accent + ',#060914 78%)'); st.setProperty('--tile', 'color-mix(in srgb,' + look.accent + ',#060914 84%)'); }
  watched = jp(D[K('onnowtv-watched-v1')] || '[]', []);
  var seen = {};
  cw = jp(D[K('onnowtv-continue-watching-v1')] || '[]', []).map(function (o) { return { id: o.id || '', type: o.type || 'movie', title: o.title || '', label: o.episodeLabel || '', backdrop: o.backdrop || '', poster: o.poster || '', pos: +o.positionMs || 0, dur: +o.durationMs || 0, at: +o.updatedAt || 0 }; })
    .sort(function (a, b) { return b.at - a.at; }).filter(function (e) { var i = e.id.split(':')[0]; return i && !seen[i] && (seen[i] = 1); }).slice(0, 30);
  var fav = (jp(D[K('vesper-library')] || '{}', {}).favorites) || {};
  myList = Object.keys(fav).map(function (id) { var o = fav[id] || {}, m = o.meta || {}; return [o.addedAt || '', keep({ id: id, type: o.type || 'movie', name: m.name || m.title || '', poster: m.poster || '', backdrop: m.background || m.backdrop || '', year: m.year || m.releaseInfo || '', rating: '', synopsis: '', tmdb: id.indexOf('tmdb:') === 0 ? id.split(':')[2] : '' })]; }).sort(function (a, b) { return a[0] < b[0] ? 1 : -1; }).map(function (x) { return x[1]; });
}
function choose(p) { profile = p; LS('profile', p.id); var k = 'onnowtv-active-profile-v1' + sfx(); D[k] = p.id; dirty[k] = 1; readProfile(); push(); }
function push() {
  clearTimeout(push.t);
  push.t = setTimeout(function () {
    var keys = Object.keys(dirty); if (!keys.length) return;
    api('/api/vesper/sync/pull', { auth: true }).then(function (d) {
      var fresh = (d && d.data) || {};
      keys.forEach(function (k) { fresh[k] = k.indexOf('onnowtv-watched-v1') === 0 ? JSON.stringify(jp(fresh[k] || '[]', []).concat(jp(D[k] || '[]', [])).filter(function (v, i, a) { return a.indexOf(v) === i; })) : D[k]; });
      return api('/api/vesper/sync/push', { method: 'POST', auth: true, body: JSON.stringify({ data: fresh, client_updated_at: Date.now() }) }).then(function () { keys.forEach(function (k) { delete dirty[k]; }); D = fresh; });
    }).catch(function () {});
  }, 2000);
}
var inList = function (id) { return myList.some(function (t) { return t.id === id; }); };
function toggleList(t) {
  var key = K('vesper-library'), lib = jp(D[key] || '{}', {}), was = inList(t.id); lib.favorites = lib.favorites || {};
  ['watchLater', 'actors', 'dismissed', 'notifyList'].forEach(function (f) { if (!(f in lib)) lib[f] = f === 'watchLater' ? [] : {}; });
  if (lib.favorites[t.id]) { delete lib.favorites[t.id]; myList = myList.filter(function (x) { return x.id !== t.id; }); }
  else { var now = new Date().toISOString(); lib.favorites[t.id] = { type: t.type, addedAt: now, lastSeenAt: now, meta: { id: t.id, type: t.type, name: t.name, poster: t.poster, background: t.backdrop, year: t.year } }; myList.unshift(t); }
  D[key] = JSON.stringify(lib); dirty[key] = 1; push(); toast(was ? 'Removed from My List' : 'Added to My List'); refresh();
}
var v2Id = function (id) { var m = /^(tt\d+):(\d+):(\d+)$/.exec(id); return m ? m[1] + ':s' + m[2] + 'e' + m[3] : id; }, isWatched = function (id) { return watched.indexOf(v2Id(id)) >= 0; };
var resumeFor = function (id) { return cw.filter(function (e) { return e.id === id || e.id.split(':')[0] === id; })[0] || null; };
function frac(id) { var p = (LS('prog') || {})[id]; return p && p[1] > 0 ? p[0] / p[1] : 0; }
function record(cwId, m, label, pos, dur) {
  var pr = LS('prog') || {}; pr[cwId] = [pos, dur]; LS('prog', pr);
  var key = K('onnowtv-continue-watching-v1'), arr = jp(D[key] || '[]', []).filter(function (o) { return o.id !== cwId; }), done = dur > 0 && pos > dur * 0.92;
  if (dur > 0 && (done || dur - pos <= 60000) && !isWatched(cwId)) { watched.push(v2Id(cwId)); D[K('onnowtv-watched-v1')] = JSON.stringify(watched); dirty[K('onnowtv-watched-v1')] = 1; }
  if (!done) arr.push({ id: cwId, type: m.t.type, title: m.t.name, episodeLabel: label, backdrop: m.t.backdrop || m.t.poster, poster: m.t.poster, synopsis: m.t.synopsis, year: m.t.year, rating: m.t.rating, runtime: m.runtime, genres: m.genres, positionMs: Math.round(pos), durationMs: Math.round(dur), updatedAt: Date.now(), route: '/title/' + m.t.type + '/' + m.t.id });
  D[key] = JSON.stringify(arr); dirty[key] = 1; readProfile(); push();
}
function forget(e) { var key = K('onnowtv-continue-watching-v1'); D[key] = JSON.stringify(jp(D[key] || '[]', []).filter(function (o) { return (o.id || '').split(':')[0] !== e.id.split(':')[0]; })); dirty[key] = 1; readProfile(); push(); toast('Removed ' + e.title + ' from Continue Watching'); refresh(); }
function upNext(m) { var r = resumeFor(m.t.id), hit = r && m.episodes.filter(function (e) { return e.id === r.id; })[0]; if (hit) return hit; var last = -1; m.episodes.forEach(function (e, i) { if (isWatched(e.id) || frac(e.id) >= 0.92) last = i; }); return m.episodes[last + 1] || m.episodes[0] || null; }

/* ---------- small pieces ---------- */
function el(html, cls) { var d = document.createElement('div'); if (cls) d.className = cls; d.innerHTML = html; return d; }
var bgi = function (u) { return u ? ' style="background-image:url(&quot;' + esc(u) + '&quot;)"' : ''; };
function poster(t, o) { o = o || {}; return '<button class="pc img press" data-t="' + esc(t.id) + '" data-testid="' + (o.tag || 'poster') + '"' + bgi(wimg(t.poster, 'w342')) + '>' + (o.rank ? '<em>' + o.rank + '</em>' : (o.tv && t.type === 'series' ? '<u class="mono">TV</u>' : '')) + '<div><b class="c2">' + esc(t.name) + '</b><span class="mono">' + esc([t.year, t.type === 'series' ? 'Series' : 'Movie'].filter(Boolean).join(' · ')) + '</span></div></button>'; }
function lane(items, gap) { return '<div class="lane" style="gap:' + (gap || 10) + 'rem">' + items.join('') + '</div>'; }
var shelfHead = function (t, k) { return '<div class="sh"><b>' + esc(t) + '</b><span class="mono">' + esc(k) + '</span></div>'; };
function cwCard(e, i) { var left = e.dur > 0 ? Math.max(1, Math.round((e.dur - e.pos) / 60000)) + ' min left' : ''; return '<button class="wc press" data-cw="' + i + '" data-testid="cw-' + i + '"><i class="img"' + bgi(wimg(e.backdrop, 'w780')) + '>' + I.play + (e.dur > 0 ? '<span class="bar"><s style="width:' + Math.min(100, Math.max(2, e.pos / e.dur * 100)) + '%"></s></span>' : '') + '</i><b class="one">' + esc(e.title) + '</b><small class="one">' + esc([e.label, left].filter(Boolean).join(' · ')) + '</small></button>'; }
function brandTile(b, art) {
  var k = b.kind + ':' + b.slug; hubs[k] = b;
  if (b.kind === 'networks') return '<button class="bt net press" data-b="' + k + '" data-testid="brand-tile-' + b.slug + '"><img class="bg" loading="lazy" src="/networks/' + b.slug + '.webp" alt="' + esc(b.name) + '"></button>';
  var a = art && art[b.slug] || {};
  return '<button class="bt col press" data-b="' + k + '" data-testid="studio-tile-' + b.slug + '">' + (a.backdrop ? '<img class="bg" loading="lazy" src="' + esc(wimg(a.backdrop, 'w780')) + '" alt="">' : '') + (a.logo ? '<span class="lg ' + esc(a.logo_treatment || '') + '"><img loading="lazy" src="' + esc(a.logo) + '" alt="' + esc(b.name) + '"></span>' : '<b>' + esc(b.name) + '</b>') + '<span class="mono">' + esc(b.name) + '</span></button>';
}
var hubs = {};
var pill = function (label, icon, cls, tag, attr) { return '<button class="pill press ' + (cls || '') + '" data-testid="' + tag + '" ' + (attr || '') + '>' + (icon || '') + esc(label) + '</button>'; };
var chip = function (label, on, attr, tag) { return '<button class="chip press' + (on ? ' on' : '') + '" ' + attr + ' data-testid="' + tag + '">' + esc(label) + '</button>'; };
var backChip = '<button class="backc press" data-back data-testid="back-button">' + I.back + 'Back</button>';
var spinner = '<div class="wait"><div class="spin"></div></div>';
/** Fills a box when its list arrives; "Try again" when it could not be fetched. */
function load(box, fn, draw) { box.innerHTML = spinner; fn().then(function (v) { draw(v); }).catch(function () { box.innerHTML = '<div class="fail">Couldn\'t load this right now' + pill('Try again', I.refresh, '', 'retry-button') + '</div>'; $('.pill', box).onclick = function () { load(box, fn, draw); }; }); }
function dialog(kicker, title, text, buttons, cb, tag) {
  var o = el('<div class="dlg" data-testid="' + (tag || 'dialog') + '"><span class="mono kick">' + esc(kicker) + '</span><h3>' + esc(title) + '</h3>' + (text ? '<p>' + esc(text) + '</p>' : '') + '<div class="bs">' + buttons.map(function (b) { return pill(b[1], b[2], b[3], b[4], 'data-a="' + b[0] + '"'); }).join('') + '</div></div>', 'ovl');
  mark(); document.body.appendChild(o); o.onclick = function (e) { var b = e.target.closest('[data-a]'); if (b || e.target === o) { o.remove(); if (b && cb) cb(b.dataset.a); } };
}

/* ---------- navigation ---------- */
var TABS = [['home', 'Home'], ['search', 'Search'], ['movies', 'Movies'], ['series', 'TV Shows'], ['mylist', 'My List']];
var tab = 'home', tabEls = {}, stack = [], builders = {};
function show() { Array.prototype.forEach.call(stage.children, function (c) { c.hidden = true; }); var top = stack[stack.length - 1] || tabEls[tab]; top.hidden = false; tabsEl.innerHTML = TABS.map(function (t) { return '<button data-tab="' + t[0] + '" class="' + (tab === t[0] ? 'on' : '') + '" data-testid="movies-nav-' + t[0] + '"><i>' + I[t[0]] + '</i>' + t[1] + '</button>'; }).join(''); }
function goTab(id) { stack.forEach(function (s) { s.remove(); }); stack = []; tab = id; if (!tabEls[id] || id === 'mylist' || id === 'home') { if (tabEls[id]) tabEls[id].remove(); tabEls[id] = builders[id](); stage.appendChild(tabEls[id]); } show(); }
function pushScr(s) { mark(); s.classList.add('full'); stack.push(s); stage.appendChild(s); show(); }
/* The phone's own Back button steps back through the app instead of leaving it. */
var depth = 0;
function mark() { try { history.pushState({ otg: 1 }, ''); depth++; } catch (e) {} }
function stepBack() {
  var x;
  if ((x = $('.trailer'))) { x.remove(); return true; }
  if ((x = $('.player .psheet'))) { x.remove(); return true; }
  if ((x = $('.player [data-c="x"]'))) { x.click(); return true; }
  if ((x = $('.launch .x'))) { x.click(); return true; }
  if ((x = $('.ovl'))) { x.remove(); return true; }
  if (stack.length) { back(); return true; }
  if (tab !== 'home' && !tabsEl.hidden) { goTab('home'); return true; }
  return false;
}
window.addEventListener('popstate', function () { depth = Math.max(0, depth - 1); if (!stepBack()) { var n = depth + 1; depth = 0; history.go(-n); } });
function back() { var s = stack.pop(); if (s) s.remove(); show(); }
/** Redraws the lists that change with My List / Continue Watching, wherever they are on screen. */
function refresh() { ['home', 'mylist'].forEach(function (id) { if (tabEls[id]) { var st = tabEls[id].scrollTop, n = builders[id](); n.hidden = tabEls[id].hidden; stage.replaceChild(n, tabEls[id]); tabEls[id] = n; n.scrollTop = st; } }); stack.forEach(function (s) { if (s.redraw) s.redraw(); }); }
tabsEl.onclick = function (e) { var b = e.target.closest('[data-tab]'); if (b) { if (b.dataset.tab !== 'home' && tab === 'home' && !stack.length) mark(); goTab(b.dataset.tab); } };
var holdT, held = false;
stage.addEventListener('touchstart', function (e) { held = false; var c = e.target.closest('[data-t],[data-cw]'); clearTimeout(holdT); if (!c) return; holdT = setTimeout(function () { held = true; if (c.dataset.t) toggleList(known[c.dataset.t]); else forget(cw[+c.dataset.cw]); }, 600); }, { passive: true });
['touchend', 'touchmove', 'touchcancel'].forEach(function (n) { stage.addEventListener(n, function () { clearTimeout(holdT); }, { passive: true }); });
stage.addEventListener('contextmenu', function (e) { e.preventDefault(); });
stage.addEventListener('click', function (e) {
  if (held) { held = false; return; }
  var c;
  if ((c = e.target.closest('[data-back]'))) return back();
  if ((c = e.target.closest('[data-t]'))) return pushScr(detail(known[c.dataset.t]));
  if ((c = e.target.closest('[data-cw]'))) return resumeCw(cw[+c.dataset.cw]);
  if ((c = e.target.closest('[data-b]'))) return pushScr(brandScr(hubs[c.dataset.b]));
  if ((c = e.target.closest('[data-go]'))) { var g = c.dataset.go; if (g === 'movies' || g === 'series') goTab(g); else pushScr(g === 'boxsets' ? boxSets() : rails('Anime', function () { return get('/api/tmdb/anime?limit=40').then(function (d) { return (d.rails || []).map(function (r) { return { title: r.title || '', kicker: (r.eyebrow || '').split('· ')[1] || 'Anime', items: uniq((r.data || []).map(function (o) { return tmdbT(o); })) }; }).filter(function (r) { return r.items.length; }); }); })); return; }
  if ((c = e.target.closest('[data-person]'))) return pushScr(person(c.dataset.person, c.dataset.name));
  if (e.target.closest('[data-wt]')) return wtScreen();
  if (e.target.closest('[data-account]')) return dialog('Account', 'Signed in as ' + user, 'Watching as ' + (profile ? profile.name : '') + '. Profiles, Continue Watching and My List are the same as ON NOW TV V2.', [['p', 'Profiles', I.user, 'pri', 'switch-profile'], ['o', 'Sign out', I.out, '', 'sign-out-button']].concat(installEv ? [['i', 'Install as an app', I.add, '', 'install-app-2']] : []).concat([ ['x', 'Close', '', '', 'account-close']]), function (a) { if (a === 'i') install(); else if (a === 'p') { profile = null; LS('profile', ''); boot(); } else if (a === 'o') signOut(); }, 'account-dialog');
});

/* ---------- home ---------- */
var art = null;
function getArt() { return art ? Promise.resolve(art) : get('/api/collections/logos').then(function (d) { art = d.data || {}; return art; }).catch(function () { return {}; }); }
var SHELVES = [['Popular Movies', 'Movies', 'movie', 'top'], ['Popular TV Shows', 'Series', 'series', 'top'], ['New Movies', 'Fresh this year', 'movie', 'year'], ['New TV Shows', 'Fresh this year', 'series', 'year'], ['Featured Movies', 'Highly rated', 'movie', 'imdbRating'], ['Featured TV Shows', 'Highly rated', 'series', 'imdbRating']];
builders.home = function () {
  var s = el('<div class="top"><span class="lg" data-testid="on-the-go-logo"><img src="' + LOGO + '" alt="On The Go"><i></i></span><span></span><button class="av press" data-wt data-testid="party-open" style="margin-right:10rem;color:#fff">' + WTI + '</button><button class="av press" data-account data-testid="account-button">' + esc((profile.name[0] || '?').toUpperCase()) + '</button></div><div id="hero" style="min-height:236rem"></div><div class="lane" style="gap:8rem;padding-top:14rem">' + chip('Box Sets', false, 'data-go="boxsets"', 'home-chip-boxsets') + chip('Anime', false, 'data-go="anime"', 'home-chip-anime') + chip('Movies', false, 'data-go="movies"', 'home-chip-movies') + chip('TV Shows', false, 'data-go="series"', 'home-chip-series') + '</div><div id="rows" style="display:flex;flex-direction:column"></div>', 'scr');
  s.setAttribute('data-testid', 'home-screen');
  var rows = $('#rows', s), n = 0;
  function shelf(title, kicker, fn, o) { var box = el(shelfHead(title, kicker) + '<div class="b" style="min-height:183rem">' + spinner + '</div>'); box.style.order = n++; rows.appendChild(box); fn().then(function (list) { if (!list.length) return box.remove(); $('.b', box).innerHTML = lane(list.slice(0, o && o.rank ? 10 : 30).map(function (t, i) { return poster(t, { rank: o && o.rank ? i + 1 : 0, tv: true, tag: (o && o.tag || 'row') + '-' + i }); })); }).catch(function () { box.remove(); }); }
  var hero = $('#hero', s);
  load(hero, Cat.trending, function (all) {
    var list = all.slice(0, 6);
    hero.innerHTML = '<div class="pager">' + list.map(function (t) { return '<div class="hero" data-testid="home-hero" style="background-image:url(&quot;' + esc(wimg(artFor(t), 'w1280')) + '&quot;)"><div><span class="mono kick">' + (t.type === 'series' ? 'Trending  /  TV show' : 'Trending  /  Movie') + '</span><h2 class="c2" data-testid="home-hero-title" style="font-size:' + (t.name.length > 20 ? 21 : 27) + 'rem">' + esc(t.name) + '</h2><div class="f">' + (t.rating ? I.star + '<b>' + t.rating + '</b>' : '') + '<span>' + esc(t.year) + '</span></div><div class="a">' + pill(t.type === 'series' ? 'Episodes' : 'Play', I.play, 'vio', 'hero-play-button', 'data-hp="' + esc(t.id) + '"') + pill('Details', I.info, '', 'hero-details-button', 'data-t="' + esc(t.id) + '"') + '<button class="rnd press" data-hl="' + esc(t.id) + '" data-testid="hero-mylist-button">' + (inList(t.id) ? I.check : I.plus) + '</button></div></div></div>'; }).join('') + '</div><div class="dots">' + list.map(function (_, i) { return '<i class="' + (i ? '' : 'on') + '"></i>'; }).join('') + '</div>';
    var pg = $('.pager', hero); pg.onscroll = function () { var i = Math.round(pg.scrollLeft / (pg.firstChild.offsetWidth + 10)); Array.prototype.forEach.call($('.dots', hero).children, function (d, n) { d.className = n === i ? 'on' : ''; }); };
    hero.onclick = function (e) { var b = e.target.closest('[data-hp]'), l = e.target.closest('[data-hl]'); if (b) { e.stopPropagation(); var t = known[b.dataset.hp]; if (t.type === 'series') pushScr(detail(t)); else openPlay(t); } else if (l) { e.stopPropagation(); toggleList(known[l.dataset.hl]); } };
  });
  shelf('Top 10 This Week', 'Movies + TV shows', Cat.trending, { rank: true, tag: 'top10' });
  if (cw.length) { var c = el(shelfHead('Continue Watching', profile.name) + lane(cw.map(cwCard), 12)); c.style.order = n++; rows.appendChild(c); }
  var taste = jp(D['onnowtv-viewing-style-v1:' + profile.id] || '{}', {}), mg = taste.movieGenres || [], tg = taste.tvGenres || [];
  if (mg.length || tg.length) shelf('For You', 'From your genres', function () { return get('/api/tmdb/for-you?movie_genres=' + mg.join(',') + '&tv_genres=' + tg.join(',') + '&limit=40').then(function (d) { return uniq((d.data || []).map(function (o) { return tmdbT(o); })); }); }, { tag: 'foryou' });
  var net = el(shelfHead('By Network', NETWORKS.length + ' networks') + lane(NETWORKS.map(function (b) { return brandTile(b); }), 12)); net.style.order = n++; rows.appendChild(net);
  SHELVES.forEach(function (x, i) { shelf(x[0], x[1], function () { return Cat.catalog(x[2], x[3]); }, { tag: 'row' + i }); });
  var stu = el(shelfHead('Studios', 'Browse') + '<div class="b"></div>'); stu.style.order = n++; rows.appendChild(stu); getArt().then(function (a) { $('.b', stu).innerHTML = lane(STUDIOS.map(function (b) { return brandTile(b, a); }), 12); });
  shelf('Upcoming Movies', 'Next 60 days', function () { return get('/api/tmdb/upcoming-movies?limit=18&days=60').then(function (d) { return (d.data || []).map(function (o) { var t = tmdbT(o); if (t && (o.release_date || '').length >= 10) t.year = 'In cinemas ' + o.release_date.substring(8, 10) + '/' + o.release_date.substring(5, 7); return t; }).filter(Boolean); }); }, { tag: 'upcoming' });
  return s;
};

/* ---------- search / browse / my list ---------- */
builders.search = function () {
  var s = el('<div class="mh"><span class="mono kick">Find something to watch</span><h1>Search</h1></div><div style="padding:0 16rem 12rem"><input class="field" type="search" maxlength="40" placeholder="Movies and TV shows" autocomplete="off" autocorrect="off" data-testid="search-input"></div><div id="res"><div class="note">Type a film or show name. Results appear as you type.</div></div>', 'scr');
  s.setAttribute('data-testid', 'search-screen'); var t, inp = $('input', s), res = $('#res', s);
  inp.oninput = function () { clearTimeout(t); t = setTimeout(function () { var q = inp.value.trim(); if (q.length < 2) { res.innerHTML = '<div class="note">Type a film or show name. Results appear as you type.</div>'; return; } load(res, function () { return Cat.search(q); }, function (l) { if (inp.value.trim() !== q) return; res.innerHTML = l.length ? '<div class="grid">' + l.map(function (x, i) { return poster(x, { tag: 'result-' + i }); }).join('') + '</div>' : '<div class="note">Nothing found for "' + esc(q) + '".</div>'; }); }, 450); };
  inp.onkeydown = function (e) { if (e.key === 'Enter') inp.blur(); };
  return s;
};
var GENRES = ['Action', 'Adventure', 'Animation', 'Comedy', 'Crime', 'Documentary', 'Drama', 'Family', 'Fantasy', 'Horror', 'Mystery', 'Romance', 'Sci-Fi', 'Thriller', 'War', 'Western'];
function browse(type) {
  var s = el('<div class="ph"><span class="mono kick">' + (type === 'series' ? 'Browse  /  Series' : 'Browse  /  Movies') + '</span><h1>' + (type === 'series' ? 'TV Shows' : 'Movies') + '</h1></div><div class="lane" id="chips" style="gap:8rem"></div><div id="g" style="margin-top:10rem"></div>', 'scr');
  s.setAttribute('data-testid', 'browse-' + type); var sort = 'top', genre = '';
  function draw() { $('#chips', s).innerHTML = chip('Popular', sort === 'top' && !genre, 'data-s="top"', 'sort-top') + chip('New', sort === 'year', 'data-s="year"', 'sort-new') + chip('Top rated', sort === 'imdbRating', 'data-s="imdbRating"', 'sort-rated') + GENRES.map(function (g, i) { return chip(g, genre === g, 'data-g="' + g + '"', 'genre-' + i); }).join(''); var g = $('#g', s); load(g, function () { return Cat.catalog(type, sort, genre); }, function (l) { g.innerHTML = '<div class="grid">' + l.map(function (x, i) { return poster(x, { tag: 'grid-' + i }); }).join('') + '</div>'; }); }
  $('#chips', s).onclick = function (e) { var b = e.target.closest('.chip'); if (!b) return; var sl = $('#chips', s).scrollLeft; if (b.dataset.s) { sort = b.dataset.s; genre = ''; } else { genre = b.dataset.g; sort = 'top'; } draw(); $('#chips', s).scrollLeft = sl; };
  draw(); return s;
}
builders.movies = function () { return browse('movie'); }; builders.series = function () { return browse('series'); };
builders.mylist = function () {
  var s = el('<div class="ph"><span class="mono kick">Your collection  /  ' + esc(profile.name) + '</span><h1>My List</h1></div>' + shelfHead('Continue Watching', 'Pick up where you left off') + (cw.length ? lane(cw.map(cwCard), 18) : '<div class="note" style="padding-top:0">Nothing in progress yet.</div>') + shelfHead('Saved', myList.length + ' titles · hold to remove') + (myList.length ? '<div class="grid">' + myList.map(function (t, i) { return poster(t, { tag: 'mylist-' + i }); }).join('') + '</div>' : '<div class="note" style="padding-top:0">Hold your finger on any film or show to save it here.</div>'), 'scr');
  s.setAttribute('data-testid', 'mylist-screen'); return s;
};

/* ---------- box sets, networks, studios, people ---------- */
function boxSets() {
  var s = el('<div class="wait"><div class="spin"></div></div>', 'scr'); s.setAttribute('data-testid', 'boxsets-screen');
  getArt().then(function (a) { var sets = BOX_SETS.filter(function (b) { var x = a[b.slug]; return !Object.keys(a).length || (x && (x.logo || x.backdrop)); }); s.innerHTML = '<div class="ph" style="padding-top:18rem">' + backChip + '<div style="height:12rem"></div><span class="mono kick">Browse  /  ' + sets.length + ' collections</span><h1>Box Sets</h1></div><div class="g2">' + sets.map(function (b) { return brandTile(b, a); }).join('') + '</div><div class="ph"><span class="mono kick">Browse  /  ' + STUDIOS.length + ' studios</span><h1 style="font-size:28rem">Studios</h1></div><div class="g2">' + STUDIOS.map(function (b) { return brandTile(b, a); }).join('') + '</div>'; });
  return s;
}
function rails(title, fn) {
  var s = el('<div class="mh">' + backChip + '<br><span class="mono kick">Browse</span><h1 class="c2' + (title.length > 18 ? ' s' : '') + '">' + esc(title) + '</h1></div><div id="r"></div>', 'scr'), r = $('#r', s);
  load(r, fn, function (list) { r.innerHTML = list.length ? list.map(function (x, i) { return shelfHead(x.title, x.kicker) + lane(x.items.slice(0, 40).map(function (t, n) { return poster(t, { tv: true, tag: 'rail' + i + '-' + n }); })); }).join('') : '<div class="note">Nothing here right now.</div>'; });
  return s;
}
function brandScr(b) {
  var net = b.kind === 'networks', isSet = BOX_SETS.indexOf(b) >= 0;
  if (isSet) return rails(b.name, function () {
    function all(type, max) { var out = []; function pg(p) { return Cat.brand(b, type, p).then(function (r) { out = out.concat(r[0]); return p < r[1] && p < max ? pg(p + 1) : uniq(out); }); } return pg(1); }
    return all('movie', 6).then(function (films) { return (b.moviesOnly ? Promise.resolve([]) : all('tv', 3).catch(function () { return []; })).then(function (shows) { return [films.length && { title: b.name + ' · Films in order', kicker: films.length + ' films', items: films }, shows.length && { title: b.name + ' · TV Shows', kicker: shows.length + ' shows', items: shows }].filter(Boolean); }); });
  });
  var s = el('<div class="ph">' + backChip + '<div style="height:12rem"></div><span class="mono kick">' + (net ? 'Browse  /  By network' : 'Browse  /  Studios & box sets') + '</span><h1>' + esc(b.name) + '</h1></div><div class="lane" id="tb" style="gap:8rem"></div><div class="grid" id="g" style="margin-top:10rem"></div><div id="m"></div>', 'scr');
  s.setAttribute('data-testid', 'brand-screen'); var type = net ? 'tv' : 'movie', page = 0, pages = 1, busy = false, have = {};
  function more() { if (busy || page >= pages) return; busy = true; $('#m', s).innerHTML = spinner; var ty = type; Cat.brand(b, ty, page + 1).then(function (r) { if (ty !== type) return; page++; pages = r[1]; var add = r[0].filter(function (t) { return !have[t.id] && (have[t.id] = 1); }); $('#g', s).insertAdjacentHTML('beforeend', add.map(function (t) { return poster(t, { tag: 'brand' }); }).join('')); $('#m', s).innerHTML = !$('#g', s).children.length ? '<div class="note">Nothing here right now.</div>' : ''; busy = false; if (s.scrollHeight <= s.clientHeight + 200) more(); }).catch(function () { busy = false; $('#m', s).innerHTML = '<div class="fail">Couldn\'t load this right now' + pill('Try again', I.refresh, '', 'retry-button') + '</div>'; $('#m .pill', s).onclick = more; }); }
  function tabs() { $('#tb', s).innerHTML = chip('TV Shows', type === 'tv', 'data-y="tv"', 'brand-tab-tv') + chip('Movies', type === 'movie', 'data-y="movie"', 'brand-tab-movie'); }
  $('#tb', s).onclick = function (e) { var c = e.target.closest('.chip'); if (!c || c.dataset.y === type) return; type = c.dataset.y; page = 0; pages = 1; busy = false; have = {}; $('#g', s).innerHTML = ''; tabs(); more(); };
  s.onscroll = function () { if (s.scrollTop + s.clientHeight > s.scrollHeight - 600) more(); };
  tabs(); more(); return s;
}
function person(id, name) {
  var s = el(spinner, 'scr'); s.setAttribute('data-testid', 'person-screen');
  load(s, function () { return get('/api/tmdb/person/' + id).then(function (j) { var d = body(j); if (!d.name) throw new Error('x'); return d; }); }, function (d) {
    var facts = [d.known_for_department, d.age && !d.deathday ? 'Age ' + d.age : '', d.place_of_birth].filter(Boolean).join('  ·  '), list = uniq((d.filmography || []).map(function (o) { return tmdbT(o, 'media_type'); }));
    s.innerHTML = '<div style="padding:14rem 16rem 0">' + backChip + '<div style="display:flex;margin-top:14rem"><i class="img" style="flex:none;width:112rem;height:150rem;border-radius:14rem;background-image:url(&quot;' + esc(d.profile || '') + '&quot;)"></i><div style="padding-left:14rem;min-width:0"><span class="mono kick">Cast</span><div class="c2" style="margin-top:4rem;font-size:22rem;font-weight:800;-webkit-line-clamp:2">' + esc(d.name || name) + '</div>' + (facts ? '<div class="c2" style="margin-top:6rem;font-size:11.5rem;font-weight:600;color:var(--t2);-webkit-line-clamp:2">' + esc(facts) + '</div>' : '') + '<div class="c2" style="margin-top:8rem;font-size:12rem;font-weight:400;line-height:1.4;color:var(--t3);-webkit-line-clamp:5">' + esc(d.biography || '') + '</div></div></div><div style="margin-top:20rem;font-size:18rem;font-weight:700">Films and shows</div></div><div class="grid" style="gap:16rem 12rem;padding-top:14rem">' + list.map(function (t, i) { return poster(t, { tag: 'person-title-' + i }); }).join('') + '</div>';
  });
  return s;
}

/* ---------- a title's page ---------- */
function detail(seed) {
  var s = el('', 'scr'); s.setAttribute('data-testid', 'detail-screen'); var m = null, season = 1, more = false;
  function draw() {
    var t = m ? Object.assign({}, m.t, { tmdb: m.t.tmdb || seed.tmdb }) : seed, series = t.type === 'series' && m && m.episodes.length, st = s.scrollTop;
    var facts = [t.year, m && m.runtime, t.rating ? '★ ' + t.rating : ''].filter(Boolean).join('   ·   '), gen = m ? m.genres.slice(0, 3).join(' · ') : '';
    var h = '<div class="dbd img"' + bgi(wimg(t.backdrop || seed.backdrop || artFor(t), 'w1280')) + '>' + backChip + '</div><div class="dt"><span class="mono kick">' + (t.type === 'series' ? 'TV show' : 'Movie') + '</span><h1 class="c2' + (t.name.length > 22 ? ' s' : '') + '" data-testid="detail-title">' + esc(t.name) + '</h1>' + (facts ? '<div class="facts">' + esc(facts) + '</div>' : '') + (gen ? '<div class="mono gen">' + esc(gen) + '</div>' : '') + '</div>';
    if (!m) h += '<div id="ld"></div>';
    else {
      var res = resumeFor(t.id), nx = series ? upNext(m) : null, code = nx ? 'S' + ('0' + nx.season).slice(-2) + 'E' + ('0' + nx.number).slice(-2) : '';
      var label = res && series && nx ? 'Resume ' + code : res && !series ? 'Resume' : series && nx ? 'Play ' + code : 'Play', saved = inList(t.id);
      h += '<div style="padding:16rem 16rem 0"><button class="play press" data-testid="detail-play-button">' + I.play + label + '</button>' + (res && !series && res.dur > 0 ? '<div class="mono" style="margin-top:8rem;font-size:9rem;letter-spacing:1.6rem;color:var(--brandhi)">' + Math.max(1, Math.round((res.dur - res.pos) / 60000)) + ' min left</div>' : '') + '<div class="acts"><button class="press" data-testid="detail-trailer">' + I.movies + 'Trailer</button><button class="press" data-testid="detail-party-button">' + WTI + 'Watch Together</button><button class="press' + (saved ? ' on' : '') + '" data-testid="detail-mylist-button">' + (saved ? I.check + 'In My List' : I.plus + 'My List') + '</button></div></div>';
      if (t.synopsis) h += '<div class="syn c2' + (more ? ' more' : '') + '" data-testid="detail-synopsis">' + esc(t.synopsis) + '</div>';
      if (series) {
        var seasons = m.episodes.map(function (e) { return e.season; }).filter(function (v, i, a) { return a.indexOf(v) === i; }), eps = m.episodes.filter(function (e) { return e.season === season; });
        h += '<div data-testid="detail-episodes">' + shelfHead('Episodes', eps.length + ' in this season') + '<div class="lane" style="gap:8rem;margin-bottom:8rem">' + seasons.map(function (n, i) { return chip('Season ' + n, n === season, 'data-se="' + n + '"', 'season-' + i); }).join('') + '</div></div>' + eps.map(function (e, i) { var c = cw.filter(function (x) { return x.id === e.id; })[0], f = isWatched(e.id) ? 1 : Math.max(frac(e.id), c && c.dur ? c.pos / c.dur : 0); return '<button class="ep press" data-ep="' + esc(e.id) + '" data-testid="episode-' + i + '"><i class="img"' + bgi(e.thumb || wimg(t.backdrop, 'w500')) + '>' + I.play + (f >= 0.92 ? '<u class="mono">Watched</u>' : f > 0.02 ? '<span class="bar"><s style="width:' + f * 100 + '%"></s></span>' : '') + '</i><div><b class="c2">' + e.number + '. ' + esc(e.name) + '</b>' + (e.overview ? '<span class="c2">' + esc(e.overview) + '</span>' : '') + '</div></button>'; }).join('');
      }
      h += '<div id="cast"></div><div id="sim"></div>';
    }
    s.innerHTML = h; s.scrollTop = st;
    if (!m) return;
    Cat.tmdbId(t).then(function (id) {
      if (!id) return;
      get('/api/tmdb/credits/' + kind(t) + '/' + id).then(function (j) { var c = (body(j).cast || []).filter(function (x) { return x.name; }); if (c.length && $('#cast', s)) $('#cast', s).innerHTML = '<div class="lh"><b>Cast</b><span class="mono">Tap to see their films and shows</span></div>' + lane(c.map(function (x, i) { return '<button class="cast press" data-person="' + x.id + '" data-name="' + esc(x.name) + '" data-testid="cast-' + i + '"><i class="img"' + bgi(x.profile) + '></i><b class="one">' + esc(x.name) + '</b><span class="one">' + esc(x.character || '') + '</span></button>'; }), 20); }).catch(function () {});
      get('/api/tmdb/recommendations/' + kind(t) + '/' + id).then(function (j) { var l = (body(j).results || []).map(function (o) { return tmdbT(o, 'media_type'); }).filter(Boolean); if (l.length && $('#sim', s)) $('#sim', s).innerHTML = '<div class="lh"><b>More Like This</b><span class="mono">Recommended</span></div>' + lane(l.map(function (x, i) { return poster(x, { tag: 'similar-' + i }).replace('class="pc', 'style="width:144rem" class="pc'); }), 18); }).catch(function () {});
    }).catch(function () {});
  }
  s.redraw = function () { if (m) draw(); };
  s.onclick = function (e) {
    if (!m) return; var c;
    if ((c = e.target.closest('[data-se]'))) { season = +c.dataset.se; draw(); }
    else if (e.target.closest('.syn')) { more = !more; draw(); }
    else if (e.target.closest('[data-testid="detail-mylist-button"]')) toggleList(Object.assign({}, m.t, { tmdb: m.t.tmdb || seed.tmdb }));
    else if (e.target.closest('[data-testid="detail-party-button"]')) wtHost(m, m.t.type === 'series' && m.episodes.length ? upNext(m) : null);
    else if (e.target.closest('[data-testid="detail-trailer"]')) trailer(Object.assign({}, m.t, { tmdb: m.t.tmdb || seed.tmdb }));
    else if ((c = e.target.closest('[data-ep]'))) { var ep = m.episodes.filter(function (x) { return x.id === c.dataset.ep; })[0]; startPlay(m, ep, false); }
    else if (e.target.closest('.play')) {
      var series = m.t.type === 'series' && m.episodes.length, nx = series ? upNext(m) : null, res = resumeFor(m.t.id), part = res && res.pos > 5000 && (!series || (nx && nx.id === res.id));
      if (!part) return startPlay(m, nx, false);
      dialog(series && nx ? 'S' + ('0' + nx.season).slice(-2) + 'E' + ('0' + nx.number).slice(-2) + '  /  part watched' : 'Part watched', 'Would you like to resume or start from the beginning?', res.dur > 0 ? 'You have ' + Math.max(1, Math.round((res.dur - res.pos) / 60000)) + ' minutes left.' : '', [['r', 'Resume', I.play, 'pri', 'resume-continue'], ['s', 'Start from the beginning', I.refresh, '', 'resume-restart'], ['x', 'Cancel', '', '', 'resume-cancel']], function (a) { if (a !== 'x') startPlay(m, nx, a === 's'); }, 'resume-popup');
    }
  };
  draw();
  var ld = $('#ld', s);
  load(ld, function () { return Cat.imdbFor(seed).then(function (id) { if (!id) throw new Error('x'); return Cat.meta(seed.type, id); }); }, function (v) { m = v; if (m.t.type === 'series' && m.episodes.length) { var n = upNext(m); season = n ? n.season : m.episodes[0].season; } draw(); });
  return s;
}
function trailer(t) {
  toast('Finding the trailer…');
  Cat.tmdbId(t).then(function (id) { if (!id) throw 0; return get('/api/tmdb/trailer/' + kind(t) + '/' + id); }).then(function (j) {
    var d = j.data || {}, key = d.key || ((d.candidates || [])[0] || {}).key; if (!key) throw 0;
    var o = el('<iframe allow="autoplay; fullscreen; encrypted-media" allowfullscreen src="https://www.youtube-nocookie.com/embed/' + encodeURIComponent(key) + '?autoplay=1&playsinline=1&rel=0"></iframe><button class="rnd press" data-testid="trailer-close">' + I.x + '</button>', 'trailer'); o.setAttribute('data-testid', 'trailer-screen'); mark(); document.body.appendChild(o); $('.rnd', o).onclick = function () { o.remove(); };
  }).catch(function () { toast('No trailer for ' + t.name + ' yet'); });
}

/* ---------- Watch Together: the same rooms, codes and messages the boxes use, so a phone and a box can share a party ---------- */
var WTI = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="width:19rem;height:19rem"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>';
var WT = { code: '', role: '', ws: null, id: '', off: 0, rtt: 1e9, st: null, onState: null, opened: '', scr: null, pick: null, err: '' };
function wtNow() { return Date.now() + WT.off; }
function wtSend(o) { try { if (WT.ws && WT.ws.readyState === 1) WT.ws.send(JSON.stringify(o)); } catch (e) {} }
/** Where the host is in the film right now, in ms: their last reported place plus the time since they reported it. */
function wtTarget(st) { return st.status === 'playing' && st.server_ms ? st.position_ms + Math.min(5000, Math.max(0, wtNow() - st.server_ms)) : st.position_ms; }
function wtSock() {
  var ws = WT.ws = new WebSocket(location.origin.replace(/^http/, 'ws') + '/api/watch-party/ws/' + WT.code), ping = function () { if (WT.ws === ws) wtSend({ type: 'ping', t1: Date.now() }); };
  ws.onopen = function () {
    var h = { type: 'hello', role: WT.role, name: profile.name, avatar: profile.avatarId || '' }; if (WT.id) h.member_id = WT.id; wtSend(h);
    if (WT.role === 'host' && WT.pick && !(WT.st && WT.st.stream)) wtSend({ type: 'pick', payload: wtPickInfo() });
    for (var i = 0; i < 5; i++) setTimeout(ping, i * 220); clearInterval(WT.pingT); WT.pingT = setInterval(ping, 30000);
  };
  ws.onmessage = function (e) {
    if (WT.ws !== ws) return; var m = jp(e.data, null); if (!m) return;
    if (m.type === 'pong') { var t3 = Date.now(), rtt = t3 - m.t1; if (rtt >= 0 && rtt < 5000 && rtt < WT.rtt) { WT.rtt = rtt; WT.off = Math.round(((m.server_ms - m.t1) + (m.server_ms - t3)) / 2); } }
    else if (m.type === 'joined') WT.id = m.member_id;
    else if (m.type === 'error') { toast('That party has ended'); wtLeave(); }
    else if (m.type === 'state') { WT.st = m; wtDraw(); if (WT.onState) WT.onState(m); else wtFollow(m); }
  };
  ws.onclose = function () { if (WT.ws !== ws) return; WT.ws = null; clearInterval(WT.pingT); wtDraw(); clearTimeout(WT.reT); if (WT.code) WT.reT = setTimeout(function () { if (WT.code && !WT.ws) wtSock(); }, 2000); };
}
function wtJoin(code, role) { wtLeave(); WT.code = code; WT.role = role; wtSock(); clearInterval(WT.tick); WT.tick = setInterval(function () { if (WT.code && WT.scr && !WT.scr.isConnected && !$('.player') && !launchEl) wtLeave(); }, 1000); }
function wtLeave() { var ws = WT.ws; WT.ws = null; WT.code = ''; WT.role = ''; WT.id = ''; WT.st = null; WT.opened = ''; WT.pick = null; WT.onState = null; WT.rtt = 1e9; WT.off = 0; clearInterval(WT.pingT); clearInterval(WT.tick); clearTimeout(WT.reT); if (ws) try { ws.close(); } catch (e) {} wtDraw(); }
function wtPickInfo() { var m = WT.pick.m, ep = WT.pick.ep, t = m.t; return { title: ep ? t.name + ' · S' + ('0' + ep.season).slice(-2) + 'E' + ('0' + ep.number).slice(-2) : t.name, poster: t.poster, year: t.year, media_type: t.type === 'series' ? 'tv' : 'movie', tmdb_id: t.tmdb || 0 }; }
/** Host: open a room for this film or episode. */
function wtHost(m, ep) {
  if (WT.code && WT.role === 'host') { WT.pick = { m: m, ep: ep }; wtSend({ type: 'pick', payload: wtPickInfo() }); return wtScreen(); }
  toast('Starting a party…');
  api('/api/watch-party/create', { method: 'POST', body: '{}' }).then(function (d) { if (!d.code) throw 0; wtJoin(d.code, 'host'); WT.pick = { m: m, ep: ep }; wtScreen(); }).catch(function () { toast('Couldn\'t start a party right now. Check the internet and try again'); });
}
function runMins(s) { var h = /(\d+)\s*h/i.exec(s || ''), n = /(\d+)\s*m/i.exec(s || ''); return (h ? +h[1] * 60 : 0) + (n ? +n[1] : 0); }
/** Host: tell everyone which film it is, then open the player. Each member plays their own copy of it, kept in step. */
function wtStart() {
  if (!WT.pick || !WT.ws || !WT.id || !WT.st) return; var m = WT.pick.m, ep = WT.pick.ep, t = m.t, sid = ep ? ep.id : t.id;
  var s = { url: 'onnow-own://' + sid, title: wtPickInfo().title, type: t.type, imdb_id: t.id, poster: t.poster || '', backdrop: (ep && ep.thumb) || t.backdrop || '', synopsis: (ep && ep.overview) || t.synopsis || '', year: t.year || '', rating: t.rating || '', runtime: m.runtime || '', cw_id: sid, position_ms: 0 };
  if (ep) { s.season = ep.season; s.episode = ep.number; s.episode_title = ep.name; }
  // The host's phone finds a working stream first (never ON NOW Direct, which only one screen can use). Everyone is called in once it has one, and is given that same stream.
  WT.opened = s.url; WT.announce = function (pickId) { WT.announce = null; if (pickId) s.url += '?pick=' + pickId; WT.opened = s.url; wtSend({ type: 'stream', payload: s }); }; startPlay(m, ep, true, true);
}
/** Guest: follow the host into the film as soon as they start it. */
function wtFollow(st) {
  var s = st.stream; if (WT.role !== 'guest' || !s || !s.url || st.status === 'lobby' || WT.opened === s.url || $('.player')) return;
  WT.opened = s.url; var id = (s.imdb_id || '').split(':')[0], cw = s.cw_id || s.imdb_id || '', pk = /^onnow-own:.*[?&]pick=(\d+)/.exec(s.url); WT.pickId = pk ? pk[1] : null; WT.hostUrl = /^https?:/.test(s.url) ? s.url : '';
  if (id.indexOf('tt') !== 0) return toast('The host\'s pick can\'t be opened on this phone');
  launchFor({ poster: s.poster, backdrop: s.backdrop }, s.title || 'Watch Together', 'Joining the party', s.backdrop, function () { wtLeave(); });
  Cat.meta(s.type === 'series' || cw.indexOf(':') > 0 ? 'series' : 'movie', id).then(function (m) { if (!WT.code) return closeLaunch(); startPlay(m, m.episodes.filter(function (x) { return x.id === cw; })[0] || null, true, true); }).catch(function () { closeLaunch(); toast('Couldn\'t open the host\'s pick right now'); });
}
function wtScreen() { if (!WT.scr || !WT.scr.isConnected) { WT.scr = el('', 'scr'); WT.scr.setAttribute('data-testid', 'party-screen'); WT.scr.onclick = wtClick; pushScr(WT.scr); } WT.err = ''; wtDraw(); }
function wtDraw() {
  var s = WT.scr; if (!s || !s.isConnected) return; var st = WT.st, h = '<div class="mh">' + backChip + '<br><span class="mono kick">Watch Together</span>';
  var btn = 'height:50rem;border-radius:99rem;width:100%;text-align:center;margin-top:12rem;font-size:15rem;font-weight:700;border:1px solid rgba(255,255,255,.2);background:rgba(255,255,255,.07)';
  if (!WT.code) {
    var typed = ($('#wtc', s) || {}).value || '';
    h += '<h1>Join a party</h1></div><div style="padding:6rem 16rem"><p style="color:var(--t2);font-size:14rem;line-height:1.45">Enter the 6-character code from the host\'s screen. You\'ll watch the same thing at the same moment, wherever you are.</p>' +
      '<input id="wtc" maxlength="6" autocapitalize="characters" autocomplete="off" autocorrect="off" spellcheck="false" placeholder="CODE" data-testid="party-code-input" style="width:100%;height:58rem;margin-top:16rem;border-radius:14rem;background:rgba(255,255,255,.06);border:1px solid rgba(255,255,255,.18);color:#fff;text-align:center;font-size:26rem;font-weight:800;letter-spacing:8rem;text-transform:uppercase">' +
      '<button class="play press" data-wtc="join" data-testid="party-join-submit" style="margin-top:14rem">Join</button><div data-testid="party-error" role="alert" style="min-height:20rem;margin-top:10rem;color:#FF8E6B;font-size:13rem">' + esc(WT.err) + '</div>' +
      '<p style="margin-top:22rem;color:var(--t3,#8b93ad);font-size:13rem;line-height:1.45">To host a party, open any film or show and tap Watch Together.</p></div>';
    s.innerHTML = h; $('#wtc', s).value = typed; return;
  }
  var host = WT.role === 'host', mv = host && WT.pick ? wtPickInfo() : st && st.movie, mem = (st && st.members) || [], ok = !!(WT.pick && WT.ws && WT.id && st);
  h += '<h1 data-testid="party-code" style="letter-spacing:6rem">' + esc(WT.code) + '</h1></div><div style="padding:6rem 16rem 30rem"><p style="color:var(--t2);font-size:14rem;line-height:1.45">' + (host ? 'Share this code. Friends open Watch Together on their phone or box and enter it.' : 'You\'re in. The film starts on this phone the moment the host presses start.') + '</p>' +
    '<div style="display:flex;gap:12rem;align-items:center;margin-top:16rem;padding:12rem;border-radius:14rem;background:rgba(255,255,255,.05);border:1px solid rgba(255,255,255,.1)">' + (mv && mv.poster ? '<i class="img" style="width:54rem;height:80rem;border-radius:8rem;flex:none;background-image:url(&quot;' + esc(wimg(mv.poster, 'w185')) + '&quot;)"></i>' : '') + '<div><span class="mono kick">' + (mv ? 'Watching' : 'Nothing chosen yet') + '</span><div data-testid="party-movie" style="font-size:16rem;font-weight:700;margin-top:4rem">' + esc(mv ? mv.title : host ? 'Open a film or show and tap Watch Together' : 'The host is choosing') + '</div></div></div>' +
    '<div class="mono kick" style="margin-top:18rem">' + (WT.ws ? mem.length + ' in the party' : 'Reconnecting') + '</div><div style="display:flex;flex-wrap:wrap;gap:8rem;margin-top:8rem">' + mem.map(function (x) { return '<span data-testid="party-member" style="padding:8rem 14rem;border-radius:99rem;background:rgba(255,255,255,.07);border:1px solid ' + (x.is_host ? 'var(--brandhi)' : 'rgba(255,255,255,.14)') + ';font-size:13rem;font-weight:600">' + esc(x.name) + (x.is_host ? ' · Host' : '') + '</span>'; }).join('') + '</div>' +
    (st && st.stream_error && !host ? '<div style="margin-top:12rem;color:#FF8E6B;font-size:13rem">The host couldn\'t find a working copy. Waiting for another pick.</div>' : '') +
    (host ? '<button class="play press" data-wtc="start" data-testid="party-start" style="margin-top:20rem' + (ok ? '' : ';opacity:.45') + '"' + (ok ? '' : ' disabled') + '>' + I.play + (WT.pick && !ok ? 'Connecting…' : 'Start for everyone') + '</button>' : '<div data-testid="party-waiting" style="margin-top:20rem;color:var(--t2);font-size:14rem">Waiting for the host to press start…</div>') +
    '<button class="press" data-wtc="leave" data-testid="party-leave" style="' + btn + '">Leave party</button></div>';
  s.innerHTML = h;
}
function wtClick(e) {
  var c = e.target.closest('[data-wtc]'); if (!c) return; var a = c.dataset.wtc;
  if (a === 'leave') { wtLeave(); toast('You left the party'); }
  else if (a === 'start') wtStart();
  else if (a === 'join') {
    var code = ($('#wtc', WT.scr).value || '').trim().toUpperCase(); if (code.length !== 6) { WT.err = 'A party code has 6 letters and numbers'; return wtDraw(); }
    WT.err = 'Joining'; wtDraw();
    api('/api/watch-party/state/' + encodeURIComponent(code)).then(function (d) { if (d.error) { WT.err = 'No party with the code ' + code + '. Check it with the host'; return wtDraw(); } wtJoin(code, 'guest'); wtDraw(); }).catch(function () { WT.err = 'Couldn\'t reach the party. Check the internet and try again'; wtDraw(); });
  }
}

/* ---------- playing ---------- */
function openPlay(t) { launchFor(t, t.name, '', t.backdrop, null); Cat.imdbFor(t).then(function (id) { if (!id) throw 0; return Cat.meta(t.type, id); }).then(function (m) { var r = resumeFor(m.t.id); startPlay(m, m.t.type === 'series' ? upNext(m) : null, false); }).catch(function () { closeLaunch(); toast('Couldn\'t open ' + t.name + ' right now'); }); }
function resumeCw(e) { launchFor({ poster: e.poster, backdrop: e.backdrop }, e.label ? e.title + ' · ' + e.label : e.title, '', e.backdrop, null); Cat.meta(e.type, e.id.split(':')[0]).then(function (m) { startPlay(m, m.episodes.filter(function (x) { return x.id === e.id; })[0] || null, false); }).catch(function () { closeLaunch(); toast('Couldn\'t open ' + e.title + ' right now'); }); }
var launchEl = null;
function isApple() { return ios || /^((?!chrome|android|crios).)*safari/i.test(navigator.userAgent); }
function closeLaunch() { if (launchEl) { launchEl.remove(); launchEl = null; } }
function launchFor(t, title, facts, bd, onClose) {
  if (!launchEl && !$('.player')) mark();
  closeLaunch();
  launchEl = el('<button class="rnd press x" data-testid="launch-close">' + I.x + '</button>' + (t.poster ? '<i class="po img" data-testid="launch-screen-poster"' + bgi(wimg(t.poster, 'w342')) + '></i>' : '') + '<span class="mono">Now playing · ON NOW Movies</span><h2 class="c2" data-testid="launch-screen-title">' + esc(title) + '</h2>' + (facts ? '<p>' + esc(facts) + '</p>' : '') + '<div class="spin"></div><small data-testid="launch-screen-status">Loading your program</small>', 'launch');
  launchEl.setAttribute('data-testid', 'launch-screen'); if (bd) launchEl.style.backgroundImage = 'url("' + wimg(bd, 'w780') + '")';
  document.body.appendChild(launchEl); $('.x', launchEl).onclick = function () { closeLaunch(); if (onClose) onClose(); };
}
var fmt = function (s) { s = Math.max(0, Math.floor(s)); var h = Math.floor(s / 3600), m = Math.floor(s % 3600 / 60), x = s % 60; return (h ? h + ':' + (m < 10 ? '0' : '') : '') + m + ':' + (x < 10 ? '0' : '') + x; };
/* One video element for every film. iPhones only let a film start by itself on an element the person has touched the screen for,
   and the film is ready seconds after their tap: every tap marks this element as allowed while it is idle. */
var VID = document.createElement('video'); VID.setAttribute('playsinline', ''); VID.setAttribute('webkit-playsinline', ''); VID.setAttribute('data-testid', 'player-video');
document.addEventListener('click', function () { if (!isApple() || VID.getAttribute('src') || VID.src || !VID.paused) return; try { var r = VID.play(); if (r && r.catch) r.catch(function () {}); VID.pause(); } catch (e) {} }, true);
function startPlay(m, ep, fresh, party) {
  var t = m.t, sid = ep ? ep.id : t.id, code = ep ? 'S' + ('0' + ep.season).slice(-2) + 'E' + ('0' + ep.number).slice(-2) : '';
  var c = cw.filter(function (x) { return x.id === sid; })[0], at = party ? (WT.st ? wtTarget(WT.st) / 1000 : 0) : fresh || !c ? 0 : c.pos / 1000, dead = false;
  launchFor(t, ep ? t.name + ' · ' + code : t.name, party ? (WT.role === 'host' ? 'Watch Together · finding the best stream for everyone' : 'Watch Together · joining the host\'s stream') : m.runtime, (ep && ep.thumb) || t.backdrop, function () { dead = true; if (party) wtLeave(); });
  var p = el('<video playsinline webkit-playsinline data-testid="player-video"></video><div class="pwait" hidden><div class="spin"></div></div><div class="dock"><button class="pb cl" data-c="x" data-testid="player-close">' + I.x + '</button><div class="info">' + (t.poster ? '<i class="cov img"' + bgi(wimg(t.poster, 'w342')) + '></i>' : '') + '<div><h2 class="one">' + esc(t.name) + '</h2>' + (ep ? '<div class="me" style="color:#5DC8FF;font-weight:700">S' + ep.season + ' E' + ep.number + '  ·  ' + esc(ep.name) + '</div>' : '') + '<div class="ab c2">' + esc((ep && ep.overview) || t.synopsis) + '</div><div class="me">' + esc([t.year, m.runtime ? 'Runtime ' + m.runtime : ''].filter(Boolean).join('  ·  ')) + '</div></div></div><div class="scrub"><span id="cur">0:00</span><div class="track" data-testid="player-seek"><i><s></s></i><b></b></div><span id="rem">-0:00</span></div><div class="ctl"><button class="pb" data-c="b" data-testid="player-back10">' + I.rew + '10s</button><button class="pb big" data-c="p" data-testid="player-playpause">' + I.pause + '</button><button class="pb" data-c="f" data-testid="player-fwd10">' + I.fwd + '10s</button><span class="vol"><button class="pb" data-c="m" data-testid="player-mute">' + I.vol + '</button><input type="range" min="0" max="1" step="0.05" value="1" data-testid="player-volume"></span><span class="sp"></span><button class="pp" data-c="n" data-testid="player-next" hidden>' + I.next + 'Next episode</button><button class="pp" data-c="sw" data-testid="player-swap">' + I.swap + 'Swap stream</button><button class="pp" data-c="cc" data-testid="player-subs">' + I.cc + 'Subs</button><button class="pp" data-c="au" data-testid="player-audio">' + I.note + '<span id="aul">Audio</span></button><button class="pb" data-c="i" data-testid="player-info">' + I.info + '</button><button class="pb" data-c="set" data-testid="player-settings">' + I.cog + '</button><button class="pb" data-c="fs" data-testid="player-fullscreen">' + I.full + '</button></div></div><div class="cue" data-testid="player-subtitle" hidden></div><div class="mono" data-testid="party-badge" hidden style="position:absolute;top:calc(var(--st, 0px) + 14 * var(--u));left:50%;transform:translateX(-50%);z-index:3;padding:calc(9 * var(--u)) calc(20 * var(--u));border-radius:99px;background:rgba(6,11,20,.66);border:1px solid rgba(255,255,255,.2);font-size:max(9px,calc(15 * var(--u)));letter-spacing:.14em;white-space:nowrap;pointer-events:none"></div>', 'player');
  p.setAttribute('data-testid', 'player');
  var v0 = $('video', p); v0.parentNode.replaceChild(VID, v0); VID.muted = false; VID.style.objectFit = '';
  var offs = [], von = function (e, f) { VID.addEventListener(e, f); offs.push([e, f]); }, purl = '', relost = 0;
  var v = VID, dock = $('.dock', p), wait = $('.pwait', p), track = $('.track', p), ses = '', start = 0, dur = 0, hls = null, drag = null, hideT, lastSave = 0, shown = false;
  var nextEp = ep && !party ? m.episodes[m.episodes.indexOf(ep) + 1] : null; if (nextEp) $('[data-c="n"]', p).hidden = false;
  var pos = function () { return start + (v.currentTime || 0); };
  function size() { var w = window.innerWidth, tall = window.innerHeight > w; p.classList.toggle('tall', tall); p.style.setProperty('--u', (w / (tall ? 900 : 1890)) + 'px'); }
  function wake() { dock.classList.remove('hide'); clearTimeout(hideT); hideT = setTimeout(function () { if (!v.paused && !drag) dock.classList.add('hide'); }, 4000); }
  function paint(x) { var f = dur ? Math.min(1, Math.max(0, x / dur)) : 0; $('s', track).style.width = f * 100 + '%'; $('b', track).style.left = f * 100 + '%'; $('#cur', p).textContent = fmt(x); $('#rem', p).textContent = '-' + fmt(dur - x); }
  var using = '', wd = 0, q = LS('q') || 'auto', stalls = 0, src = '', codec = '', kbps = 0, cap = q === 'best' ? 8000 : q === 'saver' ? 1200 : Math.min(2500, LS('cap') || 2000), frags = 0;
  var pick = null, audio = null, audios = [], dims = '', cues = [], subN = -1, subList = null, srcList = null, cueEl = $('.cue', p), range = $('.vol input', p);
  if (ios) range.hidden = true;   // an iPhone only lets its own buttons change the volume
  function sheet(title, rows, cb, tag) {
    var o = $('.psheet', p); if (o) o.remove();
    o = el('<div class="psh"><h4>' + esc(title) + '</h4><div class="ls">' + rows.map(function (r, i) { return '<button data-i="' + i + '" class="' + (r.on ? 'on' : '') + (cb ? '' : ' plain') + '"><b>' + (r.on && cb ? '<i data-testid="stream-playing-dot" style="display:inline-block;width:10px;height:10px;border-radius:50%;background:#34D36A;box-shadow:0 0 8px #34D36A;margin-right:8px"></i>' : '') + esc(r.label) + '</b>' + (r.sub ? '<small' + (r.rec ? ' style="color:var(--brand)"' : '') + '>' + esc(r.sub) + '</small>' : '') + '</button>'; }).join('') + '</div></div>', 'psheet');
    o.setAttribute('data-testid', tag); p.appendChild(o);
    o.onclick = function (e) { e.stopPropagation(); var b = e.target.closest('[data-i]'); if (b && cb) { o.remove(); cb(rows[b.dataset.i]); } else if (e.target === o) o.remove(); };
  }
  function cuesOf(txt) {
    var out = []; txt.replace(/\r/g, '').split(/\n\n+/).forEach(function (b) {
      var x = b.match(/(\d+):(\d+):(\d+)[,.](\d+)\s*-->\s*(\d+):(\d+):(\d+)[,.](\d+)[^\n]*\n([\s\S]*)/);
      if (x) out.push([+x[1] * 3600 + +x[2] * 60 + +x[3] + x[4] / 1000, +x[5] * 3600 + +x[6] * 60 + +x[7] + x[8] / 1000, x[9].replace(/<[^>]+>|\{[^}]+\}/g, '').trim()]);
    }); return out;
  }
  function showCue() { var x = pos(), c = ''; for (var i = 0; i < cues.length; i++) if (cues[i][0] <= x && x <= cues[i][1]) { c = cues[i][2]; break; } if (cueEl.textContent !== c) cueEl.textContent = c; cueEl.hidden = !c; }
  function subsSheet() {
    var go = function () {
      var en = function (r) { return /^en/.test(r.lang) ? 0 : 1; }, rows = [{ label: 'Off', n: -1, on: subN < 0 }].concat(subList.slice().sort(function (a, b) { return en(a) - en(b) || (a.lang < b.lang ? -1 : a.lang > b.lang ? 1 : 0); }).map(function (r) { return { label: (r.lang || 'Unknown').toUpperCase(), sub: r.name, n: r.n, on: r.n === subN }; }));
      sheet('Subtitles', rows, function (r) {
        subN = r.n; cues = []; cueEl.hidden = true; if (r.n < 0) return;
        fetch('/api/ios/subs/' + encodeURIComponent(sid) + '?n=' + r.n, { headers: { Authorization: 'Bearer ' + tok } }).then(function (x) { if (!x.ok) throw 0; return x.text(); }).then(function (x) { if (subN === r.n) { cues = cuesOf(x); if (!cues.length) toast('Those subtitles could not be read'); } }).catch(function () { subN = -1; toast('Those subtitles could not be loaded'); });
      }, 'subs-sheet');
    };
    if (subList) return go(); sheet('Subtitles', [{ label: 'Looking for subtitles…' }], null, 'subs-sheet');
    api('/api/ios/subs/' + encodeURIComponent(sid)).then(function (d) { subList = d.subs || []; if ($('.psheet', p)) go(); }).catch(function () { sheet('Subtitles', [{ label: 'Subtitles are not answering right now' }], null, 'subs-sheet'); });
  }
  function swapSheet() {
    var go = function () { srcList.sort(function (a, b) { return (b.pick === using && b.pick !== 'direct') - (a.pick === using && a.pick !== 'direct'); }); if (srcList[0] && srcList[0].pick !== 'direct') { var dr = srcList.filter(function (r) { return r.pick === 'direct'; })[0]; if (dr) { srcList.splice(srcList.indexOf(dr), 1); srcList.unshift(dr); } } sheet('Swap stream', srcList.map(function (r) { return { label: r.pick === 'direct' ? r.label : [r.label, r.kind].filter(Boolean).join(' ') + (r.by ? ' from ' + r.by : ''), sub: [r.pick === using ? 'Playing now' : '', r.rec ? 'Recommended' : '', r.pick === 'direct' ? 'Our own copy, tried first' : '', r.gb ? r.gb.toFixed(2) + ' GB' : ''].filter(Boolean).join('  \u00b7  '), rec: r.rec, pick: r.pick, on: r.pick === using }; }), function (r) { pick = r.pick; stalls = 0; open(pos()); }, 'swap-sheet'); };
    if (srcList) return go(); sheet('Swap stream', [{ label: 'Looking for streams…' }], null, 'swap-sheet');
    api('/api/ios/sources/' + encodeURIComponent(sid) + '?kbps=' + cap + '&secs=' + Math.round(dur || 0) + '&using=' + encodeURIComponent(using)).then(function (d) { srcList = d.sources || []; if ($('.psheet', p)) go(); }).catch(function () { sheet('Swap stream', [{ label: 'Streams are not answering right now' }], null, 'swap-sheet'); });
  }
  var chan = function (a) { return a.channels >= 8 ? '7.1' : a.channels >= 6 ? '5.1' : a.channels === 2 ? 'Stereo' : a.channels === 1 ? 'Mono' : ''; };
  function lockLand() { try { if (document.fullscreenElement && screen.orientation && screen.orientation.lock) screen.orientation.lock('landscape').catch(function () {}); } catch (e) {} }
  /** The film needs more than this connection carries: carry on from the same spot with a lighter copy. */
  function lighter(want) {
    want = Math.max(700, Math.round(want)); if (party || pick || q !== 'auto' || !kbps || want >= kbps * 0.9 || kbps <= 900) return;
    cap = want; LS('cap', cap); stalls = 0; tell('lighter'); toast('Switching to a lighter copy for your connection'); open(pos());
  }
  var speed = function () { return hls ? hls.bandwidthEstimate / 1000 : 0; };
  function tell(what) { api('/api/ios/note', { method: 'POST', body: JSON.stringify({ what: what || 'stalls', kbps: kbps, cap: cap, id: sid, title: t.name, stalls: stalls, at: Math.round(pos()), source: src, video: codec, speed: hls ? Math.round(hls.bandwidthEstimate / 1000) : 0, net: (navigator.connection || {}).effectiveType || '', ua: navigator.userAgent }) }).catch(function () {}); }
  /* Watch Together: the host's player sets the pace; everyone else is held to it to within a fraction of a second. */
  var prep = !!party, hbT = 0, cdT = 0, lastJump = 0, stuck = 0, held = false, ahead = false, fix = 0, lastPos = at, badge = $('[data-testid="party-badge"]', p), isHost = party && WT.role === 'host', lastState = 0;
  function say(x) { badge.hidden = false; badge.textContent = 'PARTY · ' + WT.code + ' · ' + x; }
  function sync(st) {
    if (dead || !party || !st) return; var n = (st.members || []).length; lastState = Date.now();
    if (prep || !ses) return say(st.status === 'playing' ? 'CATCHING UP' : 'GETTING READY');
    if (isHost && st.status === 'loading') return say('WAITING FOR ' + Math.max(0, n - 1) + ' TO LOAD');
    var tgt = wtTarget(st) / 1000, d = pos() - tgt;
    if (st.status === 'paused') { clearTimeout(cdT); v.playbackRate = 1; if (!v.paused && !(isHost && held)) v.pause(); if (!isHost && (d < -1.5 || d > 3)) to(tgt); say(isHost && held ? 'WAITING FOR YOUR CONNECTION' : 'PAUSED'); }
    else if (st.status === 'countdown') {
      clearTimeout(cdT); v.playbackRate = 1; if (Math.abs(pos() - st.position_ms / 1000) > 0.35) to(st.position_ms / 1000); say('STARTING');
      cdT = setTimeout(function () { if (!dead && v.paused) v.play().catch(function () {}); say(n + ' WATCHING'); }, Math.max(0, st.at_ms - wtNow()));
    } else if (st.status === 'playing') {
      say(n + ' WATCHING'); if (isHost) return;
      if (!(st.members || []).some(function (x) { return x.is_host; })) { v.playbackRate = 1; return say('THE HOST HAS LEFT'); }
      p.setAttribute('data-drift', Math.round(d * 1000));
      // A little ahead of the host: stand still until the host arrives. Going back would mean loading again.
      if (ahead && d <= 0.15) ahead = false; else if (d > 1.2 && d < 8 && v.readyState >= 3) ahead = true;
      if (ahead) { fix = 0; v.playbackRate = 1; if (!v.paused) v.pause(); return say('WAITING FOR THE HOST'); }
      if (v.paused) v.play().catch(function () {});
      if (v.seeking || v.readyState < 3) return;
      if (d < -2.5 || d >= 8) { fix = 0; v.playbackRate = 1; if (Date.now() - lastJump > 6000) { lastJump = Date.now(); to(tgt + 0.6); } }
      else { if (Math.abs(d) < 0.06) fix = 0; else if (Math.abs(d) > 0.3) fix = 1; var r = !fix ? 1 : (d > 0 ? 1 : -1) * (Math.abs(d) > 1 ? -0.12 : -0.06) + 1; if (v.playbackRate !== r) v.playbackRate = r; }
      p.setAttribute('data-drift', Math.round(d * 1000));
    } else say('GETTING READY');
  }
  if (party) {
    WT.onState = sync;
    hbT = setInterval(function () {
      if (!dead && !isHost && Date.now() - lastState > 1500) v.playbackRate = 1;
      if (dead || !isHost || prep) return; var st = WT.st || {};
      if (ses && !v.paused && !v.seeking && v.readyState >= 3) { stuck = 0; held = false; lastPos = pos(); wtSend({ type: 'playing_now', position_ms: Math.round(lastPos * 1000) }); }
      else if (st.status === 'playing' && (!ses || !v.paused) && (stuck += 500) >= 3000 && !held) { held = true; wtSend({ type: 'pause', position_ms: Math.round(lastPos * 1000) }); }
    }, 500);
  }
  function save() { if (ses && dur > 0 && pos() > 5) record(sid, m, code, pos() * 1000, dur * 1000); }
  function stop() { if (ses) fetch('/api/ios/stop/' + ses, { method: 'POST' }).catch(function () {}); ses = ''; if (hls) { hls.destroy(); hls = null; } else if (v.getAttribute('src')) { v.removeAttribute('src'); v.load(); } }
  function close(msg) { dead = true; window.OTG_NOW = null; clearTimeout(wd); offs.forEach(function (o) { v.removeEventListener(o[0], o[1]); }); try { if (screen.orientation && screen.orientation.unlock) screen.orientation.unlock(); } catch (e) {} if (stalls > 3) tell(); if (hls && frags > 6 && q === 'auto' && !pick) LS('cap', Math.max(700, Math.min(2500, Math.round(speed() * 0.7)))); save(); stop(); clearTimeout(hideT); if (party) { clearInterval(hbT); clearTimeout(cdT); v.playbackRate = 1; if (WT.onState === sync) { WT.onState = null; if (shown) { wtLeave(); if (!msg) msg = 'You left the party'; } else if (isHost) { WT.announce = null; wtSend({ type: 'stream_error', reason: 'no_streams' }); WT.opened = ''; } } } window.removeEventListener('resize', size); v.pause(); v.removeAttribute('src'); v.load(); p.remove(); closeLaunch(); if (msg) toast(msg); refresh(); }
  window.OTG_NOW = { title: ep ? t.name + ' · ' + code : t.name, kind: ep ? 'series' : 'movie' };
  var skipDirect = !!party, avoid = [];
  if (party && !isHost && WT.pickId) pick = WT.pickId;
  function open(at) {
    stop(); srcList = null; wait.hidden = !shown;
    api('/api/ios/play', { method: 'POST', auth: true, body: JSON.stringify({ id: sid, title: t.name, year: parseInt(t.year) || null, t: at || 0, max_kbps: cap, pick: pick, audio: audio, skip_direct: !!skipDirect, avoid: avoid, h264: !!party, mins: runMins(ep ? '' : m.runtime), url: party && !isHost && WT.hostUrl || null }) }).then(function (d) {
      if (dead) { if (d.sid) fetch('/api/ios/stop/' + d.sid, { method: 'POST' }); return; }
      if (!d.ok && d.reason === 'line busy' && !skipDirect) { skipDirect = true; toast('Finding you the next best stream because your Live TV direct link is already in use. Won\'t be long.', 9000); return open(at); }
      if (!d.ok && party && pick) { pick = null; return open(at); }
      if (!d.ok && ses === '' && shown && pick) { pick = null; toast('That stream could not be opened'); return open(at); }
      if (!d.ok) return close(d.reason === 'format' ? 'This one is in a format that can\'t be played on an iPhone yet' : d.reason === 'not found' || d.reason === 'not on the line' ? t.name + ' isn\'t on your ON NOW line yet' : 'This one could not be started. Please try again in a moment');
      ses = d.sid; start = d.start; dur = d.duration; src = d.source || ''; using = d.pick || (src === 'direct' ? 'direct' : ''); codec = d.video || ''; kbps = d.kbps || 0; frags = 0; paint(start); audios = d.audios || []; audio = d.audio; dims = d.width ? d.width + ' × ' + d.height : '';
      var cur = audios.filter(function (a) { return a.index === audio; })[0]; $('#aul', p).textContent = cur && chan(cur) ? 'Audio · ' + chan(cur) : 'Audio';
      if (!p.parentNode) lockLand();
      if (!p.parentNode) { document.body.appendChild(p); size(); }
      var go = function () { v.play().catch(function () { closeLaunch(); shown = true; wait.hidden = true; $('.big', p).innerHTML = I.playf; dock.classList.remove('hide'); }); };
      if (isApple() && v.canPlayType('application/vnd.apple.mpegurl')) { purl = d.url; v.src = d.url; go(); watch(d.url, d.sid); }
      else { var mk = function () { hls = new window.Hls({ startPosition: 0, backBufferLength: 30, maxBufferLength: 60, maxMaxBufferLength: 120 }); hls.loadSource(d.url); hls.attachMedia(v); hls.on(window.Hls.Events.MANIFEST_PARSED, go); hls.on(window.Hls.Events.FRAG_LOADED, function () { if (++frags === 4 && speed() < kbps * 1.15) lighter(speed() * 0.7); }); hls.on(window.Hls.Events.ERROR, function (_, x) { if (!x.fatal || dead) return; if (party && isHost && WT.announce && using && avoid.length < 3) { avoid.push(using); return open(at); } close('This one could not be played on this device'); }); }; if (window.Hls) mk(); else { var sc = document.createElement('script'); sc.src = 'https://cdn.jsdelivr.net/npm/hls.js@1.5.17/dist/hls.min.js'; sc.onload = mk; sc.onerror = function () { close('This browser can\'t play the film'); }; document.head.appendChild(sc); } }
    }).catch(function () { if (!dead) close('Can\'t reach ON NOW right now. Check the internet'); });
  }
  /** Nothing on screen 12 seconds after opening: find out why, say so, and try a lighter copy when the connection is the reason. */
  function watch(url, mine) {
    clearTimeout(wd); wd = setTimeout(function () {
      if (dead || ses !== mine || v.currentTime > 0 || v.paused) return;
      var t0 = Date.now(), why = function (code, msg) { tell('nostart ' + code + ' rs' + v.readyState + ' ns' + v.networkState + (v.error ? ' e' + v.error.code : '')); toast(msg + ' (' + code + ')'); };
      fetch(url, { cache: 'no-store' }).then(function (r) {
        if (!r.ok) { if (!relost++) { tell('nostart L' + r.status + ' reopened'); return open(pos()); } return why('L' + r.status, 'The film was lost on the way to this phone. Close it and press Play again'); }
        return fetch(url.replace('index.m3u8', 's00000.m4s'), { cache: 'no-store' }).then(function (r2) {
          if (!r2.ok || !r2.body) return why('P' + r2.status, 'The film could not be read on this connection');
          var rd = r2.body.getReader(), n = 0, t1 = Date.now(), end = function () { try { rd.cancel(); } catch (e) {} var sp = Math.round(n * 8 / Math.max(0.2, (Date.now() - t1) / 1000) / 1000); if (dead || ses !== mine || v.currentTime > 0) return; if (kbps && sp < kbps * 1.2 && kbps > 900 && q === 'auto' && !pick) { tell('nostart S' + sp); lighter(sp * 0.7); } else why('S' + sp + 'k' + kbps + 'w' + (t1 - t0), 'This phone is not starting the film'); };
          (function pump() { rd.read().then(function (x) { if (x.done || Date.now() - t1 > 3000) return end(); n += x.value.length; pump(); }).catch(end); })();
        });
      }).catch(function () { why('N0', 'This connection is blocking the film'); });
    }, 12000);
  }
  function to(x) { x = Math.max(0, Math.min(dur ? dur - 5 : x, x)); paint(x); var rel = x - start, end = v.seekable && v.seekable.length ? v.seekable.end(v.seekable.length - 1) : 0; if (ses && rel >= 0 && rel <= end - 1) v.currentTime = rel; else open(x); }
  von('playing', function () {
    closeLaunch(); shown = true; wait.hidden = true; $('.big', p).innerHTML = I.pause; wake();
    if (!prep) return; prep = false; var st = WT.st;
    // Loaded and showing a picture: hold here and say so. The room starts everyone together once all have loaded.
    if (isHost && WT.announce) { v.pause(); WT.announce(using && using !== 'direct' ? using : ''); wtSend({ type: 'ready' }); }
    else if (!st || st.status === 'loading' || st.status === 'lobby' || st.status === 'countdown' || st.status === 'paused') { v.pause(); wtSend({ type: 'ready' }); }
    sync(st);
  });
  von('waiting', function () { if (!shown) return; wait.hidden = false; if (!v.seeking && ++stalls === 3) { tell(); lighter(hls ? speed() * 0.7 : kbps * 0.5); } });
  von('play', function () { if (!hls && ses && purl && v.currentTime === 0) watch(purl, ses); });
  von('pause', function () { $('.big', p).innerHTML = I.playf; dock.classList.remove('hide'); save(); });
  von('timeupdate', function () { if (!ses) return; if (!drag) paint(pos()); if (cues.length) showCue(); if (Date.now() - lastSave > 15000) { lastSave = Date.now(); save(); } });
  von('error', function () { if (!dead && ses && !hls && v.error && v.error.code !== 1) close('This one could not be played on this device'); });
  von('ended', function () { if (nextEp) { var n = nextEp; close(); startPlay(m, n, true); } else close(); });
  function where(e) { var r = track.getBoundingClientRect(), x = (e.touches ? e.touches[0] || e.changedTouches[0] : e).clientX; return Math.min(1, Math.max(0, (x - r.left) / r.width)) * dur; }
  track.addEventListener('pointerdown', function (e) { if (!dur) return; if (party && !isHost) return toast('The host controls play, pause and skipping'); drag = where(e); paint(drag); track.setPointerCapture(e.pointerId); wake(); });
  track.addEventListener('pointermove', function (e) { if (drag != null) { drag = where(e); paint(drag); } });
  track.addEventListener('pointerup', function () { if (drag != null) { var x = drag; drag = null; to(x); if (isHost) { lastPos = x; wtSend({ type: 'seek', position_ms: Math.round(x * 1000) }); } wake(); } });
  p.onclick = function (e) {
    if (e.target.closest('.track') || e.target.closest('.vol input')) return; var b = e.target.closest('[data-c]');
    if (!b) { if (dock.classList.contains('hide')) wake(); else if (!v.paused) dock.classList.add('hide'); return; }
    wake(); var c = b.dataset.c;
    if (party && !isHost && (c === 'p' || c === 'b' || c === 'f')) { if (c === 'p' && v.paused && WT.st && WT.st.status === 'playing') v.play(); else toast('The host controls play, pause and skipping'); return; }
    if (party && c === 'p') { if (prep) return; if (v.paused) wtSend({ type: 'resume', position_ms: Math.round(pos() * 1000), lead_ms: 1200 }); else { v.pause(); wtSend({ type: 'pause', position_ms: Math.round(pos() * 1000) }); } return; }
    if (party && (c === 'b' || c === 'f')) { var nx = Math.max(0, pos() + (c === 'b' ? -10 : 10)); lastPos = nx; to(nx); wtSend({ type: 'seek', position_ms: Math.round(nx * 1000) }); return; }
    if (c === 'p') { if (v.paused) v.play(); else v.pause(); } else if (c === 'b') to(pos() - 10); else if (c === 'f') to(pos() + 10); else if (c === 'n') { var n = nextEp; close(); startPlay(m, n, true); } else if (c === 'm') { v.muted = !v.muted; b.innerHTML = v.muted ? I.mute : I.vol; }
    else if (c === 'sw') swapSheet(); else if (c === 'cc') subsSheet();
    else if (c === 'au') sheet('Audio', audios.length ? audios.map(function (a) { return { label: (a.lang || 'Unknown').toUpperCase() + (chan(a) ? ' · ' + chan(a) : ''), sub: [a.name, a.codec.toUpperCase()].filter(Boolean).join('  ·  '), index: a.index, on: a.index === audio }; }) : [{ label: 'No other sound tracks' }], audios.length ? function (r) { if (r.index !== audio) { audio = r.index; open(pos()); } } : null, 'audio-sheet');
    else if (c === 'i') sheet('Playing now', [{ label: 'Stream', sub: src === 'direct' ? 'ON NOW Direct' : 'Other source' }, { label: 'Picture', sub: [codec.toUpperCase(), dims].filter(Boolean).join('  ·  ') }, { label: 'Bitrate', sub: kbps ? (kbps / 1000).toFixed(1) + ' Mbps' : 'Unknown' }, { label: 'Your connection', sub: speed() ? (speed() / 1000).toFixed(1) + ' Mbps' : 'Not measured' }], null, 'info-sheet');
    else if (c === 'set') sheet('Picture quality', [{ label: 'Auto', sub: 'Suits your connection', q: 'auto', on: q === 'auto' }, { label: 'Data saver', sub: 'Lightest copy', q: 'saver', on: q === 'saver' }, { label: 'Sharpest', sub: 'Best 1080p copy, needs fast internet', q: 'best', on: q === 'best' }], function (r) { if (r.q === q) return; q = r.q; LS('q', q); pick = null; cap = q === 'best' ? 8000 : q === 'saver' ? 1200 : Math.min(2500, LS('cap') || 2000); open(pos()); }, 'settings-sheet');
    else if (c === 'fs') {
      if (!ios && !document.fullscreenElement && document.documentElement.requestFullscreen) { var fr = document.documentElement.requestFullscreen({ navigationUI: 'hide' }); if (fr && fr.then) fr.then(lockLand).catch(function () {}); }
      else { var fill = v.style.objectFit !== 'cover'; v.style.objectFit = fill ? 'cover' : 'contain'; toast(fill ? 'Fill screen' : 'Fit to screen'); lockLand(); }
    } else close();
  };
  range.oninput = function () { v.muted = false; v.volume = +range.value; $('[data-c="m"]', p).innerHTML = +range.value ? I.vol : I.mute; wake(); };
  window.addEventListener('resize', size);
  open(at);
}

/* ---------- sign in, profiles, start ---------- */
function clearPages() { Array.prototype.forEach.call(document.querySelectorAll('.page'), function (x) { x.remove(); }); }
function page(html, cls, tag) { clearPages(); var d = el(html, 'page ' + (cls || '')); d.setAttribute('data-testid', tag); document.body.appendChild(d); return d; }
function login() {
  var d = page('<form style="display:flex;flex-direction:column">' + APPLE('margin:0 0 4rem 8rem') + '<img src="' + LOGO + '" alt="On The Go" style="width:230rem;height:118rem;object-fit:contain;object-position:left" data-testid="on-the-go-logo"><h1 style="margin-top:18rem;font-size:30rem;letter-spacing:-.9rem">Sign in to watch</h1><p style="margin:8rem 0 26rem;font-size:14rem;font-weight:400;color:var(--t2)">Use the same username and password as ON NOW TV V2.</p><input class="field" name="u" placeholder="Username" autocapitalize="none" autocorrect="off" autocomplete="username" data-testid="login-username"><input class="field" style="margin-top:12rem" name="p" type="password" placeholder="Password" autocomplete="current-password" data-testid="login-password"><div data-testid="login-error" style="margin-top:12rem;min-height:18rem;font-size:13rem;font-weight:600;color:#FF8FA3"></div><div style="margin-top:8rem">' + pill('Sign in', I.login, 'pri', 'login-submit') + '</div></form><div style="margin-top:22rem"><button type="button" class="pill press" data-testid="install-app"' + (installEv ? '' : ' hidden') + '>' + I.add + 'Install as an app</button></div>', 'l', 'login-screen');
  if (window.A2HS) window.A2HS.offer(d.querySelector('form'));
  $('[data-testid="install-app"]', d).onclick = install;
  $('form', d).onsubmit = function (e) {
    e.preventDefault(); var f = e.target, err = $('[data-testid="login-error"]', d);
    if (!f.u.value.trim() || !f.p.value) { err.textContent = 'Enter your username and password'; return; }
    err.textContent = '';
    fetch('/api/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username: f.u.value.trim(), password: f.p.value, client_id: 'tv.onnow.movies', otg: true }) }).then(function (r) { return r.json().catch(function () { return {}; }).then(function (j) { return [r.status, j]; }); }).then(function (x) {
      if (x[0] !== 200) { err.textContent = typeof x[1].detail === 'string' && x[1].detail ? x[1].detail : x[0] === 429 ? 'Too many tries. Wait a minute and try again.' : 'Wrong username or password'; return; }
      tok = x[1].access_token; user = (x[1].account && x[1].account.username) || f.u.value.trim(); LS('tok', tok); LS('user', user); boot();
    }).catch(function () { err.textContent = 'Can\'t reach ON NOW right now. Check the internet'; });
  };
}
function avatar(p) { var custom = p.avatarId.indexOf('upload-') === 0 ? (jp(D['onnowtv-custom-avatars-v1'] || '[]', []).filter(function (a) { return a.id === p.avatarId; })[0] || {}).src : '', src = custom || (AVATAR_IDS.indexOf(p.avatarId) >= 0 ? '/avatars/' + p.avatarId + '.jpg' : ''); return src ? '<i style="background-image:url(&quot;' + esc(src) + '&quot;)"></i>' : '<i>' + esc((p.name[0] || '?').toUpperCase()) + '</i>'; }
function profilesPage() {
  var d = page(APPLE('margin:0 auto 4rem') + '<img src="' + LOGO + '" alt="On The Go" style="width:210rem;height:108rem;object-fit:contain" data-testid="on-the-go-logo"><h1 style="margin:18rem 0 48rem;font-size:38rem" data-testid="profiles-title">Who\'s watching?</h1><div class="profs">' + profiles.slice(0, 6).map(function (p, i) { return '<button class="prof press" data-i="' + i + '" data-testid="profile-' + i + '">' + avatar(p) + esc(p.name) + (p.kids ? '<span class="mono" style="color:var(--brand)">Kids</span>' : p.pin ? '<span class="mono">PIN</span>' : '') + '</button>'; }).join('') + '</div>', '', 'profiles-screen');
  d.onclick = function (e) { var b = e.target.closest('[data-i]'); if (!b) return; var p = profiles[+b.dataset.i]; if (p.pin) pinGate(p); else { choose(p); boot(); } };
}
function pinGate(p) {
  var pin = '', d = page('<div class="prof">' + avatar(p) + '</div><div style="font-size:18rem;font-weight:700" id="pt">Enter the PIN for ' + esc(p.name) + '</div><div class="pin"><i></i><i></i><i></i><i></i></div><div class="keys">' + [1, 2, 3, 4, 5, 6, 7, 8, 9, 'Back', 0, '⌫'].map(function (k) { return '<button class="press" data-k="' + k + '" style="' + (k === 'Back' ? 'font-size:13rem' : '') + '">' + k + '</button>'; }).join('') + '</div>', '', 'profile-pin-gate');
  d.onclick = function (e) { var b = e.target.closest('[data-k]'); if (!b) return; var k = b.dataset.k; if (k === 'Back') return profilesPage(); if (k === '⌫') pin = pin.slice(0, -1); else if (pin.length < 4) pin += k; Array.prototype.forEach.call(d.querySelectorAll('.pin i'), function (x, i) { x.className = i < pin.length ? 'on' : ''; }); if (pin.length === 4) { if (pin === p.pin) { choose(p); boot(); } else { pin = ''; $('#pt', d).textContent = 'Wrong PIN. Try again'; setTimeout(function () { Array.prototype.forEach.call(d.querySelectorAll('.pin i'), function (x) { x.className = ''; }); }, 250); } } };
}
var installEv = null;
window.addEventListener('beforeinstallprompt', function (e) { e.preventDefault(); installEv = e; var b = $('[data-testid="install-app"]'); if (b) b.hidden = false; });
function install() { if (!installEv) return; installEv.prompt(); installEv = null; var b = $('[data-testid="install-app"]'); if (b) b.hidden = true; }
var ios = /iPhone|iPad|iPod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1), alone = window.A2HS ? window.A2HS.alone : (window.navigator.standalone === true || matchMedia('(display-mode: standalone)').matches);
function guide() {
  var d = page(APPLE('margin:0 0 4rem 8rem') + '<img src="' + LOGO + '" alt="On The Go" style="width:230rem;height:118rem;object-fit:contain;object-position:left"><h1 style="margin-top:18rem;font-size:30rem;letter-spacing:-.9rem;line-height:1.15">Add it to your Home Screen</h1><p style="margin:10rem 0 20rem;font-size:14rem;font-weight:400;line-height:1.5;color:var(--t2)">On The Go Movies runs as an app on your iPhone or iPad. Apple needs you to add it yourself; it takes three taps in Safari.</p>' + [[I.share, 'Tap the Share button'], [I.add, 'Choose "Add to Home Screen"'], [I.play, 'Tap Add, then open On The Go']].map(function (x) { return '<div data-step style="display:flex;align-items:center;margin-bottom:12rem;font-size:15rem;font-weight:600"><span class="rnd" style="margin-right:12rem;flex:none;color:var(--brand)">' + x[0] + '</span><span data-a2hs>' + x[1] + '</span></div>'; }).join(''), 'l', 'ios-install-guide');
  if (window.A2HS) window.A2HS.enhance(d, [].slice.call(d.querySelectorAll('[data-step]')));
}
/* A link can't open full screen by itself; phones only allow it on a touch, so the first touch does it. */
if (!ios && !alone && navigator.maxTouchPoints > 0 && document.documentElement.requestFullscreen) document.addEventListener('click', function (e) {
  /* Not on the install page: going full screen uses up the touch that the Install button needs. */
  if (e.target.closest && e.target.closest('[data-testid="ios-install-guide"]')) return;
  if (!document.fullscreenElement) { var r = document.documentElement.requestFullscreen({ navigationUI: 'hide' }); if (r && r.catch) r.catch(function () {}); }
}, true);
function boot() {
  clearPages(); stage.innerHTML = ''; tabEls = {}; stack = []; tabsEl.hidden = true;
  if ((ios || /Android/i.test(navigator.userAgent)) && !alone && !sessionStorage.getItem('otg-skip') && !/[?&]noguide/.test(location.search)) return guide();
  if (!tok) return login();
  if (!profile) { stage.innerHTML = spinner; return (Object.keys(D).length ? Promise.resolve() : loadStore()).then(function () { if (!tok) return; if (profile) boot(); else { stage.innerHTML = ''; profilesPage(); } }); }
  tabsEl.hidden = false; goTab('home');
}
boot();
})();
