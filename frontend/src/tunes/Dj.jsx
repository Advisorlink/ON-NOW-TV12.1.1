import React, { useEffect, useMemo, useState } from 'react';
import { ChevronDown, Headphones, Heart, Library, ListMusic, Clock, Flame, Play } from 'lucide-react';
import { useT, set, get } from './state';
import { Deezer } from './api';
import { heroMix } from './catalogue';
import { buildSet, startDj } from './djEngine';
import { Press, Cover, EqBars, IconBtn } from './ui';
import { armedGo } from './mix';
import { MixEntry } from './Mix';

const PINK = '#FF4FD8';
const BLUE = '#39D5FF';
const STEPS = ['ON NOW DJ is learning your tracks', 'Reading your favourite artists', 'Finding new songs that fit', 'Building your set'];
const songs = (l) => (l || []).filter((t) => t.kind === 'song');
const covers = (l) => [...new Set(l.map((t) => t.cover).filter(Boolean))].slice(0, 2);

function sources() {
    const s = get();
    const out = [];
    const likes = songs(s.likes);
    if (likes.length) out.push({ title: 'Liked Songs', sub: `${likes.length} songs you favourited`, icon: Heart, covers: covers(likes), load: async () => likes });
    const lists = s.lists.map((l) => [l, songs(l.tracks)]).filter((x) => x[1].length);
    if (lists.length > 1) {
        const all = lists.flatMap((x) => x[1]).filter((t, i, a) => a.findIndex((y) => y.id === t.id) === i);
        out.push({ title: 'All My Playlists', sub: `${all.length} songs from ${lists.length} playlists`, icon: Library, covers: covers(all), load: async () => all });
    }
    lists.forEach(([l, ts]) => out.push({ title: l.name, sub: `Playlist · ${ts.length} songs`, icon: ListMusic, covers: covers(ts), load: async () => ts }));
    const recents = songs(s.recents);
    if (recents.length) out.push({ title: 'Recently Played', sub: `${recents.length} songs you played lately`, icon: Clock, covers: covers(recents), load: async () => recents });
    out.push({ title: "Today's Top Hits", sub: 'Nothing saved yet? Start from the chart', icon: Flame, covers: [], load: async () => (await Deezer.playlist(heroMix.id)).tracks });
    return out;
}

export function Backdrop() {
    return (
        <div className="absolute inset-0 overflow-hidden pointer-events-none">
            <div className="dj-blob" style={{ left: '-30vw', top: '2vh', background: `radial-gradient(circle, ${PINK}55, transparent 65%)` }} />
            <div className="dj-blob" style={{ right: '-34vw', bottom: '0', background: `radial-gradient(circle, ${BLUE}4d, transparent 65%)`, animationDelay: '-4s' }} />
            {[0, 1, 2, 3, 4, 5].map((i) => (
                <div key={i} className="dj-beam" style={{ left: `${12 + i * 15.2}%`, background: `linear-gradient(180deg, ${i % 2 ? BLUE : PINK}29, transparent)`, animationDuration: `${4 + i * 0.7}s`, animationDelay: `${-i * 1.3}s` }} />
            ))}
        </div>
    );
}

const Bars = ({ height, className = '' }) => (
    <div className={`dj-bars ${className}`} style={{ height }}>
        {Array.from({ length: 16 }, (_, i) => <span key={i} style={{ animationDuration: `${0.42 + ((i * 7) % 5) * 0.11}s`, animationDelay: `${-i * 0.13}s` }} />)}
    </div>
);

function Deck({ cover, tint, rev }) {
    return (
        <div className="relative w-[136px] h-[136px] flex items-center justify-center">
            <div className="dj-glow absolute inset-0 rounded-full" style={{ background: `radial-gradient(circle, ${tint}8c, transparent 68%)` }} />
            <div className={`dj-spin ${rev ? 'rev' : ''} relative rounded-full`} style={{ border: '5px solid #0B0D1C', boxShadow: '0 0 0 1px rgba(255,255,255,.18)' }}>
                <Cover src={cover} size={108} round />
                <div className="absolute left-1/2 top-1/2 w-[18px] h-[18px] -ml-[9px] -mt-[9px] rounded-full bg-[#05060F] border border-white/30" />
            </div>
        </div>
    );
}

function Learning({ src }) {
    const [step, setStep] = useState(0);
    useEffect(() => { const k = setInterval(() => setStep((x) => Math.min(x + 1, STEPS.length - 1)), 1300); return () => clearInterval(k); }, []);
    return (
        <div className="relative h-full flex flex-col items-center justify-center px-6" data-testid="dj-learning">
            <div className="tn-mono text-[10px] tracking-[3px] text-center" style={{ color: BLUE }}>My DJ  /  {src.title}</div>
            <div className="flex items-center gap-[10px] mt-[26px]">
                <Deck cover={src.covers[0]} tint={PINK} />
                <Deck cover={src.covers[1] || src.covers[0]} tint={BLUE} rev />
            </div>
            <Bars height={90} className="w-[250px] mt-[22px]" />
            <div className="relative w-[240px] h-[18px] mt-[22px]">
                <div className="absolute inset-x-0 top-[7px] h-[4px] rounded-full bg-white/[.14]" />
                <div className="dj-knob absolute top-0 w-[16px] h-[18px] rounded-[4px] bg-white" />
            </div>
            <div key={step} data-testid="dj-learning-text" className="dj-step mt-[30px] text-center text-[23px] leading-[28px] font-extrabold tracking-[-.8px]" style={{ background: `linear-gradient(90deg,#fff,#E9D5FF,${BLUE})`, WebkitBackgroundClip: 'text', backgroundClip: 'text', color: 'transparent' }}>{STEPS[step]}…</div>
            <div className="w-[250px] h-[5px] rounded-full bg-white/[.12] overflow-hidden mt-5"><div className="dj-prog dj-brush h-full" /></div>
            <div className="text-[13px] text-[var(--txt2)] mt-[14px]">Your songs, plus new ones picked to match.</div>
        </div>
    );
}

function SourceRow({ s, testid, onClick }) {
    const Icon = s.icon;
    return (
        <Press onClick={onClick} testid={testid} className="flex items-center h-[62px] px-[14px] my-[5px] rounded-[14px] bg-white/[.06] border border-white/10">
            <div className="dj-brush w-[38px] h-[38px] rounded-full flex items-center justify-center shrink-0"><Icon className="w-[17px] h-[17px] text-white" /></div>
            <div className="flex-1 min-w-0 ml-[14px]"><div className="tn-ell text-[15.5px] font-bold">{s.title}</div><div className="tn-ell text-[11.5px] font-normal text-[var(--txt2)] mt-[2px]">{s.sub}</div></div>
            <Play className="w-[15px] h-[15px] text-[var(--txt3)]" />
        </Press>
    );
}

/** Full-screen My DJ: choose what it learns from, watch it learn, then the music starts. */
function DjPanel() {
    const list = useMemo(sources, []);
    const [learning, setLearning] = useState(null);
    const [error, setError] = useState('');
    const pick = async (src) => {
        setLearning(src); setError('');
        const began = Date.now();
        let learned = []; let made = [];
        try { learned = await src.load(); made = await buildSet(learned); } catch { made = []; }
        await new Promise((r) => setTimeout(r, Math.max(0, 5400 - (Date.now() - began))));
        if (!get().dj) return;
        if (!made.length) { setError("Your DJ couldn't build a set just now. Check the internet and try again."); setLearning(null); return; }
        startDj(src.title, learned, made);
        armedGo();
    };
    return (
        <div className="fixed inset-0 z-[45] bg-[#05060F] tn-fade" data-testid="dj-screen">
            <Backdrop />
            {learning ? <Learning src={learning} /> : (
                <div className="relative h-full flex flex-col px-5" style={{ paddingTop: 'calc(env(safe-area-inset-top) + 10px)', paddingBottom: 'env(safe-area-inset-bottom)' }}>
                    <div className="-ml-2"><IconBtn icon={ChevronDown} size={42} onClick={() => set({ dj: false })} testid="dj-close-button" /></div>
                    <div className="tn-mono text-[10px] tracking-[3px] mt-2" style={{ color: BLUE }}>ON NOW DJ</div>
                    <div className="dj-text text-[46px] leading-[50px] font-extrabold tracking-[-2.5px] self-start">My DJ</div>
                    <div className="text-[13.5px] font-normal text-[var(--txt2)] mt-2">Pick what your DJ should learn from. It plays your songs and mixes in new ones that fit, and it never runs out.</div>
                    <Bars height={54} className="w-full mt-[18px]" />
                    <div className="tn-mono text-[9.5px] tracking-[2.4px] text-[var(--txt2)] mt-5 mb-[6px]">Learn from</div>
                    <div className="tn-scroll flex-1 min-h-0 pb-4" data-testid="dj-source-list">
                        <MixEntry />
                        {error ? <div data-testid="dj-error" className="text-[13px] font-semibold text-[#FF9B9B] pb-2">{error}</div> : null}
                        {list.map((s, i) => <SourceRow key={`${i}${s.title}`} s={s} testid={`dj-source-${i}`} onClick={() => pick(s)} />)}
                    </div>
                </div>
            )}
        </div>
    );
}

export function DjScreen() {
    const open = useT((s) => s.dj);
    return open ? <DjPanel /> : null;
}

/** The My DJ button on the home screen. */
export function DjButton({ height = 38 }) {
    const active = useT((s) => s.djActive);
    const playing = useT((s) => s.playing);
    return (
        <Press onClick={() => set({ dj: true })} testid="my-dj-button" style={{ height }} className="dj-brush px-[14px] rounded-full flex items-center gap-2 border border-white/35">
            <Headphones className="w-[14px] h-[14px] text-white" />
            <span className="text-[12.5px] font-extrabold tracking-[.2px] text-white whitespace-nowrap">My DJ</span>
            {active ? <EqBars playing={playing} size={12} /> : null}
        </Press>
    );
}

/** While My DJ is playing: a card drops in over the last seconds of a song with what is coming up. */
export function DjNextCard({ t, playing }) {
    if (!t) return null;
    return (
        <div className="absolute inset-x-4 z-10 flex justify-center pointer-events-none" style={{ top: 'calc(env(safe-area-inset-top) + 62px)' }}>
            <div className="dj-drop dj-brush rounded-[16px] p-[1.5px] max-w-[420px] min-w-0" data-testid="dj-next-card">
                <div className="flex items-center rounded-[14.5px] bg-[#140F2E] pl-2 pr-4 py-2">
                    <Cover src={t.cover} size={44} radius={9} />
                    <div className="min-w-0 ml-3">
                        <div className="tn-mono text-[8px] tracking-[1.8px]" style={{ color: BLUE }}>My DJ  ·  coming up next</div>
                        <div className="tn-ell text-[14.5px] font-bold mt-[3px]">{t.title}</div>
                        <div className="tn-ell text-[11.5px] font-normal text-[var(--txt2)] mt-[1px]">{t.artist}</div>
                    </div>
                    <div className="ml-[14px]"><EqBars playing={playing} size={16} /></div>
                </div>
            </div>
        </div>
    );
}
