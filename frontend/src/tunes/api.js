const API = process.env.REACT_APP_BACKEND_URL;
// The same sign-in as On The Go Movies and Live TV on this device.
const TK = 'otg-tok';
const UK = 'otg-user';
if (!localStorage.getItem(TK) && localStorage.getItem('tunes-web-token')) { localStorage.setItem(TK, localStorage.getItem('tunes-web-token')); localStorage.setItem(UK, localStorage.getItem('tunes-web-user') || ''); }

export const auth = {
    token: () => localStorage.getItem(TK),
    user: () => localStorage.getItem(UK) || '',
};

export async function login(username, password) {
    const r = await fetch(`${API}/api/auth/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username, password, client_id: 'tv.onnow.tunes.web', otg: true }),
    });
    const d = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(typeof d.detail === 'string' ? d.detail : r.status === 429 ? 'Too many tries. Wait a minute and try again.' : 'Could not sign in');
    localStorage.setItem(TK, d.access_token);
    localStorage.setItem(UK, d.account?.username || username);
    return auth.user();
}

export function signOut() {
    localStorage.removeItem(TK);
    localStorage.removeItem(UK);
    window.dispatchEvent(new Event('tunes-signed-out'));
}

async function call(path) {
    const r = await fetch(API + path, { headers: { Authorization: `Bearer ${auth.token()}` } });
    if (r.status === 401) { signOut(); throw new Error('Signed out'); }
    if (!r.ok) { const d = await r.json().catch(() => ({})); const e = new Error(typeof d.detail === 'string' ? d.detail : r.status === 404 ? 'Not found' : 'Could not load'); e.status = r.status; throw e; }
    return r.json();
}

export const checkLogin = () => call('/api/auth/me');

// ── Catalogue (Deezer through our server) ──
const FAKE = /tribute|karaoke|cover band|hits unlimited|made famous|kidz bop|the hit crew|starlite|studio (band|musicians|allstars)|lullab|ameritz|party tyme/i;
const dz = (p) => call(`/api/tunes/dz/${p}`);
const enc = encodeURIComponent;
const cover = (o) => (o && (o.cover_xl || o.cover_big || o.picture_xl || o.picture_big)) || '';

export const norm = (s) => (s || '').toLowerCase().normalize('NFD').replace(/\p{M}+/gu, '').replace(/&/g, ' and ').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
export const core = (t) => norm((t || '').toLowerCase().replace(/[([][^)\]]*(feat|ft\.|with |remaster|version|edit|mix|mono|stereo|bonus|deluxe|from |single|explicit|album)[^)\]]*[)\]]/g, ' ').replace(/ - .*(remaster|version|edit|mix|mono|stereo|single|bonus|from ).*$/, ' ').replace(/\b(feat\.?|ft\.?|featuring)\b.*$/, ' '));

function track(t, alb) {
    const a = t.artist; const al = t.album || alb;
    if (!t.title || !a?.name || FAKE.test(a.name)) return null;
    return { id: String(t.id), title: t.title, artist: a.name, album: al?.title || '', cover: cover(al), duration: t.duration || 0, kind: 'song', artistId: String(a.id || ''), albumId: String(al?.id || '') };
}
const tracks = (arr, alb) => (arr || []).map((t) => track(t, alb)).filter(Boolean);
const album = (o) => ({ id: String(o.id), title: o.title, artist: o.artist?.name || '', cover: cover(o), year: (o.release_date || '').slice(0, 4) });
const artist = (o) => ({ id: String(o.id), name: o.name, picture: cover(o) });

export const Deezer = {
    async playlist(id) { const o = await dz(`playlist/${id}`); return { title: o.title, cover: cover(o), tracks: tracks(o.tracks?.data) }; },
    async playlists(ids) {
        const lists = await Promise.all(String(ids).split('+').map((i) => Deezer.playlist(i)));
        const seen = new Set();
        return lists.flatMap((l) => l.tracks).filter((t) => { const k = `${core(t.title)}|${norm(t.artist)}`; if (seen.has(k)) return false; seen.add(k); return true; });
    },
    newReleases: async () => ((await dz('editorial/0/releases?limit=30')).data || []).map(album),
    topArtists: async () => ((await dz('chart/0/artists?limit=30')).data || []).map(artist),
    async album(id) { const o = await dz(`album/${id}`); return { album: album(o), tracks: tracks(o.tracks?.data, o) }; },
    artist: async (id) => artist(await dz(`artist/${id}`)),
    radioFor: async (id) => tracks((await dz(`artist/${id}/radio?limit=40`)).data),
    artistTop: async (id) => tracks((await dz(`artist/${id}/top?limit=40`)).data),
    artistAlbums: async (id) => ((await dz(`artist/${id}/albums?limit=50`)).data || []).map((o) => ({ ...album(o), artist: (o.record_type || '').replace(/^./, (c) => c.toUpperCase()) })),
    searchTracks: async (q, n = 12) => tracks((await dz(`search?limit=${n}&q=${enc(q)}`)).data),
    searchAlbums: async (q) => ((await dz(`search/album?limit=20&q=${enc(q)}`)).data || []).map(album),
    searchArtists: async (q) => ((await dz(`search/artist?limit=12&q=${enc(q)}`)).data || []).map(artist).filter((a) => !FAKE.test(a.name)),
};

export const spotifyImport = (link) => call(`/api/tunes/spotify?link=${enc(link)}`);

export const Podcasts = {
    top: async () => (await call('/api/tunes/podcasts/top')).shows,
    search: async (q) => (await call(`/api/tunes/podcasts/search?q=${enc(q)}`)).shows,
    episodes: async (id) => (await call(`/api/tunes/podcasts/episodes?id=${id}`)).episodes,
};

export const match = (t) => call(`/api/tunes/match?artist=${enc(t.artist)}&title=${enc(t.title)}&seconds=${t.duration || 0}`);

export async function lyrics(t) {
    const o = await call(`/api/tunes/lyrics?artist=${enc(t.artist)}&title=${enc(t.title)}&duration=${t.duration || 0}`);
    const timed = (o.synced || '').split('\n').map((l) => {
        const m = l.trim().match(/^\[(\d+):(\d+)(?:[.:](\d+))?](.*)$/);
        return m ? { ms: +m[1] * 60000 + +m[2] * 1000 + +(m[3] || '0').padEnd(3, '0').slice(0, 3), text: m[4].trim() } : null;
    }).filter((x) => x && x.text);
    return timed.length ? timed : (o.plain || '').split('\n').filter((x) => x.trim()).map((text) => ({ ms: -1, text: text.trim() }));
}

// ── Radio (Radio Browser, secure streams only so they play on iPhone) ──
export async function radio(params) {
    const r = await fetch(`https://de1.api.radio-browser.info/json/stations/search?hidebroken=true&order=clickcount&reverse=true&limit=80&${params}`);
    const seen = new Set();
    return (await r.json()).map((o) => {
        const url = o.url_resolved || o.url;
        if (!url?.startsWith('https://') || !o.name?.trim()) return null;
        const sub = [o.tags?.split(',').filter(Boolean).slice(0, 2).join(' · '), o.country].filter(Boolean).join(' · ');
        return { id: `radio:${o.stationuuid}`, title: o.name.trim(), artist: sub || 'Live radio', album: 'Live radio', cover: o.favicon || '', duration: 0, kind: 'radio', url };
    }).filter((s) => s && !seen.has(s.title.toLowerCase()) && seen.add(s.title.toLowerCase()));
}
