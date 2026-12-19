import { get, set, toast, current, gate } from './state';
import { playNow, next, slip, drop, stop, toggleShuffle } from './player';

// Join the Mix: the room adds songs from any phone; what is coming up stays hidden; only the host's PIN can skip, remove or change the music.
const API = process.env.REACT_APP_BACKEND_URL;
const LS = 'tunes-mix';
let key = '';
let pin = '';
let pass = false;
let retry = null;
let timer = null;
let armedOld = null;

async function post(path, body) {
    const r = await fetch(`${API}/api/mix/${path}`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body || {}) });
    if (!r.ok) throw new Error(String(r.status));
    return r.json();
}
const saved = () => { try { const o = JSON.parse(localStorage.getItem(LS) || 'null'); return o && String(o.pin || '').length === 4 ? o : null; } catch { return null; } };
const save = (o) => { if (o) localStorage.setItem(LS, JSON.stringify(o)); else localStorage.removeItem(LS); };

gate.blocked = (fn) => { if (!get().mixOn || pass) return false; retry = fn; set({ mixAsk: true }); return true; };
function asHost(f) { pass = true; try { f(); } finally { pass = false; } }

export const mixUrl = () => `${window.location.origin}/mix.html?c=${get().mixCode}`;
export const mixSite = () => `${window.location.host}/mix.html`;

export function unlock(p) {
    if (p !== pin) return false;
    const a = retry; retry = null; set({ mixAsk: false });
    asHost(() => a && a());
    return true;
}
export function cancelAsk() { retry = null; set({ mixAsk: false }); }
export function host() { retry = () => set({ mixScreen: 'panel' }); set({ mixAsk: true }); }

function add(t) {
    const s = get();
    if (!s.mixOn) return;
    if (!current() || s.ended) { playNow([t], 0, false, true); return; }
    slip(s.index + 1 + s.mixPending, t);
    set({ mixPending: s.mixPending + 1 });
}
export function addSong(t) { add(t); }

async function tick() {
    const s = get();
    if (!s.mixOn) return;
    try { (await post('pull', { code: s.mixCode, key, now: current() })).songs.forEach(add); } catch { /* try again on the next round */ }
}

/** `old` = a party from before the app was shut: its code is kept if the server still has it. */
export async function begin(p, fill, old) {
    if (get().mixBusy) return;
    set({ mixBusy: true });
    let first = [];
    let o = null;
    if (old) { try { first = (await post('pull', { code: old.code, key: old.key })).songs; o = old; } catch { o = null; } }
    if (!o) { try { o = await post('start'); } catch { o = null; } }
    set({ mixBusy: false });
    if (!o || !o.code) { toast("Couldn't start the mix. Check the internet and try again."); return; }
    if (!fill) stop();
    if (get().shuffle) toggleShuffle();
    pin = p; key = o.key; armedOld = null;
    set({ repeat: 0, mixOn: true, mixCode: o.code, mixPending: 0, mixArmed: null, mixScreen: 'hub', nowOpen: false });
    save({ code: o.code, key, pin, fill });
    if (old && old.code !== o.code) toast(`Your old code had run out. The new code is ${o.code}`);
    first.forEach(add);
    clearInterval(timer);
    timer = setInterval(tick, 4000);
}

/** Once My DJ has started with a PIN waiting, the mix goes live. */
export function armedGo() { const a = get().mixArmed; if (a) begin(a, true, armedOld); }
export function arm(p) { armedOld = null; set({ mixArmed: p, mixScreen: '', dj: true }); }
/** On opening the app: was a party running when it was last shut? */
export function check() { if (!get().mixOn && saved()) set({ mixScreen: 'resume' }); }
export function resume() {
    const s = saved();
    if (!s) { set({ mixScreen: '' }); return; }
    if (s.fill) { armedOld = s; set({ mixArmed: s.pin, mixScreen: '', dj: true }); } else begin(s.pin, false, s);
}
export function reset() {
    const s = saved(); save(null); set({ mixScreen: '' });
    if (s) post('end', { code: s.code, key: s.key }).catch(() => {});
}
export function remove(i) { const s = get(); if (i < 0 || i >= s.mixPending) return; drop(s.index + 1 + i); set({ mixPending: s.mixPending - 1 }); }
export function skip() { const s = get(); if (s.index + 1 < s.queue.length) asHost(next); else toast('Nothing is lined up after this song'); }
export function end(quiet) {
    const s = get();
    if (!s.mixOn) return;
    clearInterval(timer); timer = null; retry = null; save(null);
    post('end', { code: s.mixCode, key }).catch(() => {});
    key = ''; pin = '';
    set({ mixOn: false, mixCode: '', mixPending: 0, mixScreen: '', mixAsk: false });
    if (!quiet) toast('Join the Mix has ended');
}
