import { get, set } from './state';
import { Deezer, norm, core } from './api';
import { playNow, shuffled } from './player';

// My DJ: learns from a playlist or the liked songs, then plays those mixed with new songs by the same and related artists, and keeps going.
let seed = [];
let growing = false;
const key = (t) => `${core(t.title)}|${norm(t.artist)}`;

/** One of the listener's songs, then one new song, and so on. `skip` = songs already lined up. */
export async function buildSet(learned, skip = new Set(), size = 60) {
    const songs = learned.filter((t) => t.kind === 'song');
    const unplayed = songs.filter((t) => !skip.has(key(t)));
    const own = shuffled(unplayed.length ? unplayed : songs);
    const counts = new Map();
    songs.forEach((t) => t.artistId && counts.set(t.artistId, (counts.get(t.artistId) || 0) + 1));
    const artists = shuffled([...counts.entries()].sort((a, b) => b[1] - a[1]).slice(0, 10)).slice(0, 6).map((e) => e[0]);
    const have = new Set([...songs.map(key), ...skip]);
    const radios = await Promise.all(artists.map((id) => Deezer.radioFor(id).catch(() => [])));
    const fresh = shuffled(radios.flatMap((l) => shuffled(l).slice(0, 10)).filter((t) => !have.has(key(t)) && have.add(key(t))));
    const out = [];
    while (out.length < size && (own.length || fresh.length)) {
        if (own.length) out.push(own.shift());
        if (fresh.length) out.push(fresh.shift());
    }
    return out;
}

export function startDj(name, learned, list) {
    seed = learned;
    set({ djFrom: name, dj: false, nowOpen: true });
    playNow(list, 0, true);
}

/** Called on every song change: tops the set up before it runs out. */
export function djAdvanced() {
    const s = get();
    if (!s.djActive || growing || s.queue.length - s.index > 6) return;
    growing = true;
    buildSet(seed, new Set(s.queue.map(key)), 30)
        .then((more) => { if (get().djActive && more.length) set((x) => ({ queue: [...x.queue, ...more] })); })
        .catch(() => {})
        .finally(() => { growing = false; });
}
