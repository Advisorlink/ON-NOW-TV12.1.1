import { get, set, current, lib, toast, gate } from './state';
import { match } from './api';
import { djAdvanced } from './djEngine';

// Playback: songs play through YouTube's own embedded player (original recordings), radio through an <audio> tag.
let yt = null;
let ytReady = null;
let run = 0;
let watchdog = null;
const audio = typeof Audio !== 'undefined' ? new Audio() : null;
const ids = new Map();
// Radio and podcast episodes play straight from their own address.
const direct = (t) => !!t && t.kind !== 'song';
if (audio) {
    audio.addEventListener('ended', () => { if (direct(current())) skipOn(); });
    audio.addEventListener('waiting', () => direct(current()) && set({ buffering: true }));
    audio.addEventListener('playing', () => direct(current()) && set({ playing: true, buffering: false }));
    audio.addEventListener('pause', () => direct(current()) && set({ playing: false }));
}

function loadYT() {
    if (ytReady) return ytReady;
    ytReady = new Promise((resolve) => {
        const make = () => {
            yt = new window.YT.Player('tunes-yt', {
                width: '100%', height: '100%',
                playerVars: { playsinline: 1, controls: 1, disablekb: 1, rel: 0, fs: 0, modestbranding: 1, iv_load_policy: 3 },
                events: { onReady: () => resolve(yt), onStateChange: onState, onError: onYtError },
            });
        };
        if (window.YT?.Player) make();
        else {
            window.onYouTubeIframeAPIReady = make;
            const s = document.createElement('script');
            s.src = 'https://www.youtube.com/iframe_api';
            document.head.appendChild(s);
        }
    });
    return ytReady;
}
export const warmUp = () => { loadYT(); };

function onState(e) {
    const st = e.data;
    if (st === 1) { clearTimeout(watchdog); set({ playing: true, buffering: false, needTap: false }); }
    else if (st === 2) set({ playing: false, buffering: false });
    else if (st === 3) set({ buffering: true });
    else if (st === 0) ended();
}

let tryAt = 0;
function onYtError() {
    const t = current();
    const list = t && ids.get(t.id);
    if (list && tryAt + 1 < list.length) { tryAt += 1; yt.loadVideoById(list[tryAt]); return; }
    toast(`Couldn't play ${t?.title || 'that song'} — skipping`);
    skipOn();
}

function ended() {
    const s = get();
    if (s.repeat === 2) { yt.seekTo(0, true); yt.playVideo(); return; }
    skipOn();
}

function skipOn() {
    const s = get();
    if (s.index + 1 < s.queue.length) go(s.index + 1);
    else if (s.repeat === 1 && s.queue.length) go(0);
    else set({ playing: false, buffering: false, ended: true });
}

function mediaSession(t) {
    if (!('mediaSession' in navigator)) return;
    try {
        navigator.mediaSession.metadata = new window.MediaMetadata({ title: t.title, artist: t.artist, album: t.album || 'ON NOW Tunes', artwork: t.cover ? [{ src: t.cover, sizes: '500x500' }] : [] });
        navigator.mediaSession.setActionHandler('nexttrack', () => { if (!get().mixOn) next(); });
        navigator.mediaSession.setActionHandler('previoustrack', () => { if (!get().mixOn) prev(); });
    } catch { /* not supported */ }
}

async function start() {
    const t = current();
    if (!t) return;
    const my = ++run;
    clearTimeout(watchdog);
    lib.played(t);
    mediaSession(t);
    djAdvanced();
    set({ buffering: true, playing: false, ended: false });
    if (direct(t)) {
        yt?.stopVideo?.();
        audio.src = t.url;
        audio.play().then(() => my === run && set({ playing: true, buffering: false })).catch(() => { if (my !== run) return; toast(t.kind === 'radio' ? "That station won't play here" : "That episode won't play here"); set({ buffering: false }); });
        return;
    }
    audio.pause();
    const p = await loadYT();
    let list = ids.get(t.id);
    if (!list) {
        try { list = (await match(t)).ids; ids.set(t.id, list); } catch {
            if (my !== run) return;
            toast(`Original recording of ${t.title} not found — skipping`);
            skipOn();
            return;
        }
    }
    if (my !== run) return;
    tryAt = 0;
    p.loadVideoById(list[0]);
    // iPhone sometimes wants one tap on the video before sound is allowed.
    watchdog = setTimeout(() => { if (my === run && p.getPlayerState() !== 1) set({ needTap: true, buffering: false }); }, 3500);
}

export function playNow(list, i = 0, dj = false, force = false) {
    if (!list?.length) return;
    if (!force && gate.blocked(() => playNow(list, i, dj))) return;
    const mix = get().shuffle && !dj;
    const q = mix ? [list[i], ...shuffled(list.filter((_, k) => k !== i))] : list;
    set({ queue: q, index: mix ? 0 : i, djActive: dj });
    start();
}
// Moving on uses up the hidden Join the Mix songs that sat in between.
function go(i) { const s = get(); set({ index: i, mixPending: s.mixOn && i > s.index ? Math.max(0, s.mixPending - (i - s.index)) : s.mixPending }); start(); }
export function jump(i) { if (gate.blocked(() => jump(i))) return; go(i); }
export function next() { if (gate.blocked(next)) return; const s = get(); if (s.index + 1 < s.queue.length) go(s.index + 1); else if (s.queue.length && !s.mixOn) go(0); }
export function back() { if (gate.blocked(back)) return; const s = get(); if (s.index > 0) go(s.index - 1); else seek(0); }
export function prev() { if (gate.blocked(prev)) return; if (position().pos > 4) seek(0); else back(); }
export function slip(i, t) { set((s) => ({ queue: [...s.queue.slice(0, i), t, ...s.queue.slice(i)] })); }
export function drop(i) { set((s) => ({ queue: s.queue.filter((_, k) => k !== i) })); }
export function toggle() {
    const t = current();
    if (!t) return;
    if (direct(t)) { if (audio.paused) { audio.play(); set({ playing: true }); } else { audio.pause(); set({ playing: false }); } return; }
    if (!yt) return;
    if (yt.getPlayerState() === 1) yt.pauseVideo(); else yt.playVideo();
}
export function seek(sec) { if (gate.blocked(() => seek(sec))) return; const t = current(); if (t?.kind === 'episode') audio.currentTime = sec; else if (t?.kind === 'song') yt?.seekTo?.(sec, true); }
export function position() {
    const t = current();
    if (t?.kind === 'episode') return { pos: audio.currentTime || 0, dur: (Number.isFinite(audio.duration) && audio.duration) || t.duration || 0 };
    if (!yt || t?.kind === 'radio') return { pos: 0, dur: 0 };
    return { pos: yt.getCurrentTime?.() || 0, dur: yt.getDuration?.() || current()?.duration || 0 };
}
export function toggleShuffle() {
    if (gate.blocked(toggleShuffle)) return;
    const s = get();
    const on = !s.shuffle;
    if (on && s.queue.length > s.index + 1) set({ queue: [...s.queue.slice(0, s.index + 1), ...shuffled(s.queue.slice(s.index + 1))] });
    set({ shuffle: on });
}
export function cycleRepeat() { if (gate.blocked(cycleRepeat)) return; set((s) => ({ repeat: (s.repeat + 1) % 3 })); }
export function stop() { run += 1; clearTimeout(watchdog); audio?.pause(); yt?.stopVideo?.(); set({ queue: [], index: -1, playing: false, buffering: false, needTap: false, djActive: false }); }

export function shuffled(a) {
    const r = [...a];
    for (let i = r.length - 1; i > 0; i -= 1) { const j = Math.floor(Math.random() * (i + 1)); [r[i], r[j]] = [r[j], r[i]]; }
    return r;
}
