import React, { useEffect, useState } from 'react';
import { QRCodeSVG } from 'qrcode.react';
import { ChevronDown, Users, Headphones, ListMusic, Plus, Lock, Music, Search, SkipForward, X, Check, Trash2, Play, Delete } from 'lucide-react';
import { useT, set, get, toast, current } from './state';
import { Deezer } from './api';
import * as mix from './mix';
import { Press, Cover, IconBtn, Pill } from './ui';
import { Backdrop } from './Dj';

const BLUE = '#3BE477';

function Qr({ size }) {
    const code = useT((s) => s.mixCode);
    return <div className="rounded-[14px] bg-white p-[10px] shrink-0" data-testid="mix-qr" data-code={code}><QRCodeSVG value={mix.mixUrl()} size={size - 20} /></div>;
}

function Shell({ testid, onBack, children }) {
    const tv = useT((s) => s.tv);
    return (
        <div className="fixed inset-0 z-[46] bg-[#05060F] tn-fade" data-testid={testid}>
            <Backdrop />
            <div className="relative h-full flex flex-col" style={{ padding: tv ? '40px 80px 40px' : 'calc(env(safe-area-inset-top) + 10px) 20px calc(env(safe-area-inset-bottom) + 14px)' }}>
                <div className="-ml-2 mb-2"><IconBtn icon={ChevronDown} size={42} onClick={onBack} testid="mix-back" /></div>
                {children}
            </div>
        </div>
    );
}

function Title({ title, sub }) {
    const tv = useT((s) => s.tv);
    return (
        <>
            <div className="tn-mono text-[10px] tracking-[3px]" style={{ color: BLUE }}>Join the Mix</div>
            <div className="dj-text font-extrabold self-start" style={{ fontSize: tv ? 46 : 34, lineHeight: 1.1, letterSpacing: tv ? -2 : -1.4 }}>{title}</div>
            <div className="text-[13.5px] font-normal text-[var(--txt2)] mt-2 max-w-[560px]">{sub}</div>
        </>
    );
}

function PinEntry({ show, error, onFull }) {
    const [v, setV] = useState('');
    const tap = (d) => { if (v.length >= 4) return; const n = v + d; setV(n); if (n.length === 4) setTimeout(() => { onFull(n); setV(''); }, 180); };
    return (
        <div className="mt-6 w-[264px]" data-testid="mix-pin-entry">
            <div className="flex gap-3 justify-center">
                {[0, 1, 2, 3].map((i) => (
                    <div key={i} className="w-[52px] h-[60px] rounded-[12px] flex items-center justify-center text-[26px] font-extrabold" style={{ background: 'rgba(255,255,255,.06)', border: `1.5px solid ${i === v.length ? BLUE : 'rgba(255,255,255,.16)'}` }}>{i < v.length ? (show ? v[i] : '•') : ''}</div>
                ))}
            </div>
            <div className="h-[22px] mt-2 text-center text-[13px] font-semibold text-[#FF9B9B]" data-testid="mix-pin-error">{error}</div>
            <div className="grid grid-cols-3 gap-[10px] mt-1">
                {['1', '2', '3', '4', '5', '6', '7', '8', '9', '', '0', 'del'].map((k) => (k === '' ? <div key="gap" /> : (
                    <Press key={k} testid={`mix-pin-key-${k}`} onClick={() => (k === 'del' ? setV(v.slice(0, -1)) : tap(k))} className="h-[54px] rounded-[14px] flex items-center justify-center text-[22px] font-bold bg-white/[.07] border border-white/10">
                        {k === 'del' ? <Delete className="w-5 h-5" /> : k}
                    </Press>
                )))}
            </div>
        </div>
    );
}

function MixRow({ title, sub, icon: Icon, testid, onClick }) {
    return (
        <Press onClick={onClick} testid={testid} className="flex items-center min-h-[62px] px-[14px] py-2 my-[5px] rounded-[14px] bg-white/[.06] border border-white/10">
            <div className="dj-brush w-[38px] h-[38px] rounded-full flex items-center justify-center shrink-0"><Icon className="w-[17px] h-[17px] text-white" /></div>
            <div className="flex-1 min-w-0 ml-[14px]"><div className="text-[15.5px] font-bold">{title}</div><div className="text-[11.5px] font-normal text-[var(--txt2)] mt-[2px]">{sub}</div></div>
        </Press>
    );
}

/** The row on the My DJ screen. */
export function MixEntry() {
    const on = useT((s) => s.mixOn);
    const code = useT((s) => s.mixCode);
    const armed = useT((s) => s.mixArmed);
    if (on) return <MixRow title="Join the Mix is on" sub={`Code ${code}  ·  open it to add songs or show the code`} icon={Users} testid="join-the-mix-button" onClick={() => set({ dj: false, mixScreen: 'hub' })} />;
    if (armed) return <div data-testid="mix-armed-note" className="text-[13px] font-semibold pb-2" style={{ color: BLUE }}>Join the Mix is ready. Now pick what My DJ plays between the songs people add.</div>;
    return <MixRow title="Join the Mix" sub="Everyone adds songs from their phone. What's next stays a surprise" icon={Users} testid="join-the-mix-button" onClick={() => set({ mixScreen: 'setup' })} />;
}

function Setup() {
    const [pin, setPin] = useState('');
    const busy = useT((s) => s.mixBusy);
    return (
        <Shell testid="mix-setup-screen" onBack={() => set({ mixScreen: '' })}>
            {!pin ? (
                <>
                    <Title title="Set a host PIN" sub="Only someone with this PIN can skip a song, see or remove what's been added, change the music or end the mix. Remember it." />
                    <PinEntry show error="" onFull={setPin} />
                </>
            ) : (
                <>
                    <Title title="When nobody has added a song" sub={`Your PIN is ${pin}. Choose what plays in between.`} />
                    <div className="mt-[14px] max-w-[520px]">
                        <MixRow title="My DJ keeps the music going" sub="Added songs jump in next, then My DJ carries on" icon={Headphones} testid="mix-fill-dj" onClick={() => (get().djActive && current() ? mix.begin(pin, true) : mix.arm(pin))} />
                        <MixRow title="Only the songs people add" sub="The music waits until someone adds a song" icon={ListMusic} testid="mix-fill-none" onClick={() => mix.begin(pin, false)} />
                        {busy ? <div className="text-[13px] font-semibold text-[var(--txt2)] pt-2">Starting the mix…</div> : null}
                    </div>
                </>
            )}
        </Shell>
    );
}

function Hub() {
    const tv = useT((s) => s.tv);
    const code = useT((s) => s.mixCode);
    const has = useT((s) => !!s.queue[s.index]);
    const close = () => set({ mixScreen: '', nowOpen: !!current() });
    const words = (
        <div className="min-w-0">
            <Title title="The mix is on" sub={`Scan the code with any phone camera to add songs. No app needed. Or go to ${mix.mixSite()} and type the code.`} />
            <div className="tn-mono text-[9.5px] tracking-[2.4px] text-[var(--txt2)] mt-4">Code</div>
            <div data-testid="mix-code" className="font-extrabold" style={{ fontSize: tv ? 60 : 46, letterSpacing: 6, lineHeight: 1.1 }}>{code}</div>
            <div className="flex flex-wrap gap-2 mt-4">
                <Pill label="Add Song" icon={Plus} violet testid="mix-add-button" onClick={() => set({ mixScreen: 'add' })} />
                <Pill label="Host" icon={Lock} testid="mix-host-button" onClick={mix.host} />
                {tv || has ? <Pill label={has ? 'Music' : 'Close'} icon={Music} testid="mix-back-button" onClick={close} /> : null}
            </div>
            <div className="text-[12px] font-normal text-[var(--txt3)] mt-[14px]">What's coming up stays hidden. Only the host's PIN can skip or remove a song.</div>
        </div>
    );
    return (
        <Shell testid="mix-hub-screen" onBack={close}>
            {tv ? <div className="flex-1 flex items-center gap-[50px]"><div className="flex-1">{words}</div><Qr size={280} /></div>
                : <>{words}<div className="flex justify-center pt-5"><Qr size={210} /></div></>}
        </Shell>
    );
}

function HitRow({ x, testid, icon: Icon, onClick }) {
    return (
        <Press onClick={onClick} testid={testid} className="flex items-center h-[58px] px-2 my-1 rounded-[12px] bg-white/[.06]">
            <Cover src={x.cover} size={42} radius={8} />
            <div className="flex-1 min-w-0 ml-3"><div className="tn-ell text-[14.5px] font-bold">{x.title}</div><div className="tn-ell text-[11.5px] font-normal text-[var(--txt2)] mt-[2px]">{x.artist}</div></div>
            <Icon className="w-4 h-4 text-[var(--txt3)] mr-1" />
        </Press>
    );
}

function Add() {
    const [q, setQ] = useState('');
    const [hits, setHits] = useState([]);
    const [state, setState] = useState('');
    useEffect(() => {
        const s = q.trim();
        if (s.length < 2) { setHits([]); setState(''); return undefined; }
        let live = true;
        const k = setTimeout(async () => {
            setState('Searching…');
            const r = await Deezer.searchTracks(s, 20).catch(() => []);
            if (!live) return;
            setHits(r); setState(r.length ? '' : "Nothing found. Try the artist's name too.");
        }, 450);
        return () => { live = false; clearTimeout(k); };
    }, [q]);
    const close = () => set({ mixScreen: current() ? '' : 'hub' });
    return (
        <Shell testid="mix-add-screen" onBack={close}>
            <Title title="Add Song" sub="It goes into the mix as a surprise." />
            <div className="mt-[14px] h-12 rounded-[12px] bg-[#0A0E1C] flex items-center px-[14px] gap-[10px] max-w-[620px]" style={{ border: `1.5px solid ${BLUE}b3` }}>
                <Search className="w-[17px] h-[17px] text-[var(--txt2)]" />
                <input data-testid="mix-search-input" value={q} onChange={(e) => setQ(e.target.value.slice(0, 60))} placeholder="Song or artist" enterKeyHint="search" autoCorrect="off"
                    className="flex-1 bg-transparent outline-none text-[16px] font-bold text-white placeholder:text-[var(--txt3)] placeholder:font-medium" />
            </div>
            <div className="tn-scroll flex-1 min-h-0 mt-2 max-w-[620px]" data-testid="mix-results">
                {state ? <div className="text-[13px] font-semibold text-[var(--txt2)] py-2">{state}</div> : null}
                {hits.map((x, i) => <HitRow key={`${i}${x.id}`} x={x} icon={Plus} testid={`mix-result-${i}`} onClick={() => { document.activeElement?.blur(); mix.addSong(x); toast(`"${x.title}" is in the mix`); close(); }} />)}
            </div>
        </Shell>
    );
}

function Panel() {
    const queue = useT((s) => s.queue);
    const index = useT((s) => s.index);
    const n = useT((s) => s.mixPending);
    const up = queue.slice(index + 1, index + 1 + n);
    const close = () => set({ mixScreen: current() ? '' : 'hub' });
    return (
        <Shell testid="mix-host-screen" onBack={close}>
            <Title title="Host controls" sub="Only you can see this. Tap a song to take it out of the mix." />
            <div className="flex flex-wrap gap-2 mt-[14px] mb-3">
                <Pill label="Skip song" icon={SkipForward} violet testid="mix-skip-button" onClick={mix.skip} />
                <Pill label="End the mix" icon={X} testid="mix-end-button" onClick={() => mix.end()} />
                <Pill label="Done" icon={Check} testid="mix-host-done" onClick={close} />
            </div>
            <div className="tn-mono text-[9.5px] tracking-[2.4px] text-[var(--txt2)] mb-[6px]" data-testid="mix-hidden-count">{n ? `${n} added, in order` : 'No added songs waiting'}</div>
            <div className="tn-scroll flex-1 min-h-0 max-w-[620px]" data-testid="mix-hidden-list">
                {up.map((x, i) => <HitRow key={`${i}${x.id}`} x={x} icon={Trash2} testid={`mix-hidden-${i}`} onClick={() => mix.remove(i)} />)}
            </div>
        </Shell>
    );
}

function Pin() {
    const [error, setError] = useState('');
    return (
        <div className="fixed inset-0 z-[47]">
            <Shell testid="mix-pin-screen" onBack={mix.cancelAsk}>
                <Title title="Host PIN" sub="Join the Mix is on. Only the host can skip, change the music or see what's been added." />
                <PinEntry error={error} onFull={(p) => { if (!mix.unlock(p)) setError("That's not the PIN"); }} />
                <div className="pt-4"><Pill label="Cancel" icon={X} testid="mix-pin-cancel" onClick={mix.cancelAsk} /></div>
            </Shell>
        </div>
    );
}

function Resume() {
    const busy = useT((s) => s.mixBusy);
    return (
        <Shell testid="mix-resume-screen" onBack={() => set({ mixScreen: '' })}>
            <Title title="Resume your party?" sub="Would you like to resume your Join the Mix party or reset? Resuming keeps the same code and PIN." />
            <div className="flex gap-2 mt-[18px]">
                <Pill label="Resume" icon={Play} violet testid="mix-resume-button" onClick={mix.resume} />
                <Pill label="Reset" icon={X} testid="mix-reset-button" onClick={mix.reset} />
            </div>
            {busy ? <div className="text-[13px] font-semibold text-[var(--txt2)] pt-3">Getting your party back…</div> : null}
        </Shell>
    );
}

/** Every Join the Mix screen; sits above the rest of the app. */
export function MixLayer() {
    const screen = useT((s) => s.mixScreen);
    const ask = useT((s) => s.mixAsk);
    useEffect(() => { mix.check(); }, []);
    return (
        <>
            {screen === 'resume' ? <Resume /> : screen === 'setup' ? <Setup /> : screen === 'hub' ? <Hub /> : screen === 'add' ? <Add /> : screen === 'panel' ? <Panel /> : null}
            {ask ? <Pin /> : null}
        </>
    );
}

/** What the sideways iPad shows in place of Up Next while a mix is on. */
export function MixSide() {
    const code = useT((s) => s.mixCode);
    return (
        <div className="h-full flex flex-col items-center justify-center text-center" data-testid="mix-side">
            <Qr size={190} />
            <div className="text-[34px] font-extrabold mt-[14px]" style={{ letterSpacing: 5 }}>{code}</div>
            <div className="text-[12.5px] font-normal text-[var(--txt2)] mt-2 max-w-[260px]">Scan to add a song from your phone. What's next is a surprise.</div>
        </div>
    );
}
