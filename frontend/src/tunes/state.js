import { useSyncExternalStore, useEffect, useState } from 'react';
import { Deezer, Podcasts } from './api';

// Tiny global store: one object, components subscribe to single fields.
let S = {
    user: '', stack: [{ t: 'tab', id: 'home' }], nowOpen: false, pick: null, newList: false, account: false, toast: null, dj: false, djActive: false, djFrom: '', importOpen: false,
    queue: [], index: -1, playing: false, buffering: false, shuffle: false, repeat: 0, needTap: false,
    likes: [], recents: [], lists: [], tv: false, ended: false,
    mixOn: false, mixCode: '', mixPending: 0, mixScreen: '', mixAsk: false, mixArmed: null, mixBusy: false,
};
// Join the Mix fills this in: true when the host's PIN is needed before `retry` may run.
export const gate = { blocked: () => false };
const subs = new Set();
export const get = () => S;
export function set(patch) {
    S = { ...S, ...(typeof patch === 'function' ? patch(S) : patch) };
    subs.forEach((f) => f());
}
const subscribe = (f) => { subs.add(f); return () => subs.delete(f); };
export const watch = subscribe;
export const useT = (sel) => useSyncExternalStore(subscribe, () => sel(S));
export const current = () => S.queue[S.index] || null;

let toastTimer;
export function toast(msg) {
    set({ toast: msg });
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => set({ toast: null }), 3200);
}

// ── Navigation ──
export const nav = {
    tab: (id) => set({ stack: [{ t: 'tab', id }] }),
    go: (r) => set((s) => ({ stack: [...s.stack, r] })),
    back: () => set((s) => (s.stack.length > 1 ? { stack: s.stack.slice(0, -1) } : {})),
};

// ── Library (saved on this phone, per account) ──
const libKey = () => `tunes-web-lib:${S.user}`;
export function loadLibrary(user) {
    let d = {};
    try { d = JSON.parse(localStorage.getItem(`tunes-web-lib:${user}`) || '{}'); } catch { d = {}; }
    set({ user, likes: d.likes || [], recents: d.recents || [], lists: d.lists || [] });
}
function saveLib(patch) {
    set(patch);
    try { localStorage.setItem(libKey(), JSON.stringify({ likes: S.likes, recents: S.recents, lists: S.lists })); } catch { /* storage full */ }
}
export const lib = {
    liked: (t) => S.likes.some((x) => x.id === t.id),
    toggleLike(t) { saveLib({ likes: lib.liked(t) ? S.likes.filter((x) => x.id !== t.id) : [t, ...S.likes] }); },
    played(t) { saveLib({ recents: [t, ...S.recents.filter((x) => x.id !== t.id)].slice(0, 40) }); },
    create(name, tracks) { const l = { id: `l${Date.now()}`, name, tracks: dedupe(tracks) }; saveLib({ lists: [l, ...S.lists] }); return l; },
    imported(id, name, tracks) { const l = { id, name, tracks: dedupe(tracks) }; saveLib({ lists: [l, ...S.lists.filter((x) => x.id !== id)] }); return l; },
    addAll(id, tracks) {
        let added = 0;
        saveLib({ lists: S.lists.map((l) => { if (l.id !== id) return l; const have = new Set(l.tracks.map((t) => t.id)); const fresh = tracks.filter((t) => !have.has(t.id) && have.add(t.id)); added = fresh.length; return { ...l, tracks: [...l.tracks, ...fresh] }; }) });
        return added;
    },
    remove(id, trackId) { saveLib({ lists: S.lists.map((l) => (l.id === id ? { ...l, tracks: l.tracks.filter((t) => t.id !== trackId) } : l)) }); },
    deleteList(id) { saveLib({ lists: S.lists.filter((l) => l.id !== id) }); },
};
const dedupe = (ts) => { const seen = new Set(); return ts.filter((t) => !seen.has(t.id) && seen.add(t.id)); };

// ── What a long-press adds to a playlist ──
export const Pick = {
    song: (t) => ({ title: t.title, what: t.kind === 'radio' ? 'this station' : 'this song', load: async () => [t] }),
    album: (id, title) => ({ title, what: 'every song on this album', load: async () => (await Deezer.album(id)).tracks }),
    artist: (id, name) => ({ title: name, what: "this artist's top songs", load: () => Deezer.artistTop(id) }),
    mixes: (mixes, title) => ({ title, what: 'these songs', load: async () => (await Promise.all(mixes.slice(0, 4).map((x) => Deezer.playlists(x.id)))).flat().filter((t, i, a) => a.findIndex((y) => y.id === t.id) === i).slice(0, 300) }),
    podcast: (p) => ({ title: p.title, what: "this show's latest episodes", load: async () => (await Podcasts.episodes(p.id)).slice(0, 50) }),
    songs: (title, list) => ({ title, what: 'these songs', load: async () => list }),
};
export const pickFor = (p) => set({ pick: p });

// ── Load-once data hook (results kept for instant revisits) ──
const mem = new Map();
export function useLoad(key, fn) {
    const [st, setSt] = useState(() => (mem.has(key) ? { value: mem.get(key) } : { value: undefined }));
    const [tick, setTick] = useState(0);
    useEffect(() => {
        if (mem.has(key)) { setSt({ value: mem.get(key) }); return undefined; }
        let live = true;
        setSt({ value: undefined });
        fn().then((v) => { mem.set(key, v); if (live) setSt({ value: v }); }).catch((e) => live && setSt({ value: undefined, error: e }));
        return () => { live = false; };
        // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [key, tick]);
    return { ...st, retry: () => setTick((x) => x + 1) };
}
