import React, { useEffect, useRef, useState } from 'react';
import { ChevronDown, Heart, Shuffle, SkipBack, SkipForward, Play, Pause, Repeat, Repeat1, Info, ListMusic, Plus, Users, Lock } from 'lucide-react';
import { useT, set, lib, pickFor, Pick } from './state';
import { toggle, next, prev, back, jump, seek, position, toggleShuffle, cycleRepeat } from './player';
import { lyrics } from './api';
import { Press, Cover, IconBtn, Chip, Spinner, mmss } from './ui';
import { Row } from './blocks';
import { DjNextCard } from './Dj';
import { MixSide } from './Mix';
import { host } from './mix';

function usePos() {
    const [p, setP] = useState(position());
    useEffect(() => { const k = setInterval(() => setP(position()), 500); return () => clearInterval(k); }, []);
    return p;
}

export function Mini() {
    const t = useT((s) => s.queue[s.index]);
    const playing = useT((s) => s.playing);
    const buffering = useT((s) => s.buffering);
    if (!t) return null;
    return (
        <div data-testid="tunes-mini-player" className="mx-2 my-[6px] h-14 rounded-[14px] bg-[var(--elev)] flex items-center tn-up" style={{ border: '1px solid rgba(159,227,250,.35)' }}>
            <Press onClick={() => set({ nowOpen: true })} testid="tunes-mini-open" className="flex-1 min-w-0 h-full flex items-center pl-2">
                <Cover src={t.cover} size={40} radius={8} />
                <div className="min-w-0 ml-[10px]">
                    <div data-testid="mini-player-title" className="tn-ell text-[13.5px] font-bold">{t.title}</div>
                    <div className="tn-ell text-[11.5px] font-normal text-[var(--txt2)]">{buffering ? 'Loading…' : t.artist}</div>
                </div>
            </Press>
            <IconBtn icon={playing ? Pause : Play} size={40} filled onClick={toggle} testid="tunes-mini-toggle" />
            <IconBtn icon={SkipForward} size={40} onClick={next} testid="tunes-mini-next" className="ml-[6px] mr-2" />
        </div>
    );
}

function Lyrics({ t, pos }) {
    const [lines, setLines] = useState(null);
    const box = useRef(null);
    useEffect(() => { let live = true; setLines(null); lyrics(t).then((l) => live && setLines(l)).catch(() => live && setLines([])); return () => { live = false; }; }, [t]);
    const ms = pos * 1000;
    const timed = lines?.[0]?.ms >= 0;
    const at = timed ? lines.reduce((acc, l, i) => (l.ms <= ms ? i : acc), -1) : -1;
    useEffect(() => { box.current?.querySelector(`[data-l="${at}"]`)?.scrollIntoView({ block: 'center', behavior: 'smooth' }); }, [at]);
    if (lines === null) return <div className="flex justify-center items-center h-full"><Spinner /></div>;
    if (!lines.length) return <div className="text-[var(--txt3)] text-[15px] text-center pt-10">No lyrics for this song yet.</div>;
    return (
        <div ref={box} className="tn-scroll w-full" data-testid="lyrics-pane">
            {lines.map((l, i) => <div key={i} data-l={i} className="text-[22px] font-bold py-[6px] leading-tight transition-opacity" style={{ opacity: !timed || i === at ? 1 : 0.35 }}>{l.text}</div>)}
        </div>
    );
}

function Art({ t }) {
    const [dx, setDx] = useState(0);
    const st = useRef(null);
    const end = () => {
        const w = window.innerWidth;
        if (dx < -w * 0.18) next(); else if (dx > w * 0.18) back();
        setDx(0); st.current = null;
    };
    return (
        <div data-testid="player-art-swipe" className="w-full h-full flex items-center justify-center" style={{ touchAction: 'pan-y' }}
            onTouchStart={(e) => { st.current = e.touches[0].clientX; }}
            onTouchMove={(e) => st.current != null && setDx(e.touches[0].clientX - st.current)}
            onTouchEnd={end}>
            <div style={{ transform: `translateX(${dx}px)`, opacity: 1 - Math.min(0.6, Math.abs(dx) / window.innerWidth), transition: dx === 0 ? 'transform .22s, opacity .22s' : 'none', width: 'min(100%, 46vh)', aspectRatio: '1' }}>
                <Cover src={t.cover} size="100%" radius={16} className="shadow-[0_30px_80px_rgba(0,0,0,.6)] border border-white/10" />
            </div>
        </div>
    );
}

export function NowPlaying() {
    const t = useT((s) => s.queue[s.index]);
    const queue = useT((s) => s.queue);
    const index = useT((s) => s.index);
    const playing = useT((s) => s.playing);
    const buffering = useT((s) => s.buffering);
    const shuffle = useT((s) => s.shuffle);
    const repeat = useT((s) => s.repeat);
    const dj = useT((s) => s.djActive);
    const tv = useT((s) => s.tv);
    const mixOn = useT((s) => s.mixOn);
    const mixCode = useT((s) => s.mixCode);
    useT((s) => s.likes);
    const { pos, dur } = usePos();
    const [pane, setPane] = useState('art');
    if (!t) return null;
    const song = t.kind === 'song';
    const live = t.kind === 'radio';
    const view = tv || (mixOn && pane === 'queue') ? 'art' : song ? pane : pane === 'queue' ? 'queue' : 'art';
    const side = !tv ? '' : mixOn ? 'mix' : song && pane === 'lyrics' ? 'lyrics' : 'queue';
    const upNext = (
        <div className="tn-scroll w-full" data-testid="queue-list">
            <div className="text-[22px] font-bold pb-2 px-4">Up Next</div>
            {queue.slice(index + 1).map((x, i) => <Row key={`${i}${x.id}`} testid={`queue-row-${i}`} title={x.title} sub={x.artist} cover={x.cover} number={index + i + 2} onClick={() => jump(index + 1 + i)} onLong={() => pickFor(Pick.song(x))} />)}
        </div>
    );
    return (
        <div data-testid="now-playing-screen" className="fixed inset-0 z-40 bg-[var(--bg)] overflow-hidden tn-up">
            {t.cover ? <img src={t.cover} alt="" className="absolute inset-0 w-full h-full object-cover opacity-50 blur-3xl scale-150" /> : null}
            <div className="absolute inset-0" style={{ background: 'linear-gradient(180deg,rgba(6,9,20,.6),rgba(6,9,20,.55),rgba(6,9,20,.94))' }} />
            {dj && !mixOn && !live && dur > 0 && dur - pos < 12 ? <DjNextCard t={queue[index + 1]} playing={playing} /> : null}
            <div className={tv ? 'relative h-full flex' : 'relative h-full'} style={tv ? { padding: '96px 64px 30px', gap: 48 } : undefined}>
            <div className={tv ? 'h-full flex flex-col flex-1 min-w-0' : 'h-full flex flex-col px-[22px]'} style={tv ? undefined : { paddingTop: 'calc(env(safe-area-inset-top) + 8px)', paddingBottom: 'calc(env(safe-area-inset-bottom) + 14px)' }}>
                <div className="flex items-center">
                    <IconBtn icon={ChevronDown} size={42} onClick={() => set({ nowOpen: false })} testid="player-close-button" />
                    <div className="flex-1 text-center tn-mono text-[10px] tracking-[2.6px]" data-testid="player-kicker" style={{ color: mixOn || (dj && !live) ? '#39D5FF' : 'var(--brand)' }}>{mixOn ? `Join the Mix  ·  ${mixCode}` : live ? 'Live radio' : t.kind === 'episode' ? 'Podcast' : dj ? 'My DJ' : 'Now playing'}</div>
                    <IconBtn icon={Heart} size={42} tint={lib.liked(t) ? 'var(--brand)' : '#fff'} onClick={() => lib.toggleLike(t)} testid="player-like-button" />
                </div>
                <div className="flex-1 min-h-0 py-[14px] flex items-center justify-center">
                    {view === 'lyrics' ? <Lyrics t={t} pos={pos} /> : view === 'queue' ? <div className="w-full h-full -mx-4">{upNext}</div> : <Art t={t} />}
                </div>
                <div data-testid="player-title" className="font-extrabold tracking-[-.8px] line-clamp-2" style={{ fontSize: t.title.length > 26 ? 21 : 26 }}>{t.title}</div>
                <div data-testid="player-artist" className="tn-ell text-[16px] text-[var(--txt2)] mt-1 mb-3">{buffering ? 'Loading…' : t.artist}</div>
                {live ? <div className="tn-mono text-[10px] tracking-[2px] text-[var(--brand)]">● Live</div> : (
                    <div>
                        <input type="range" className="tn-range" min={0} max={Math.max(1, dur)} step={1} value={Math.min(pos, dur || 0)} onChange={(e) => seek(+e.target.value)} data-testid="player-scrubber" />
                        <div className="flex justify-between tn-mono text-[10px] text-[var(--txt3)] mt-1 normal-case"><span>{mmss(pos)}</span><span>{mmss(dur)}</span></div>
                    </div>
                )}
                <div className="flex items-center justify-between pt-[10px]">
                    <IconBtn icon={Shuffle} size={44} tint={shuffle ? 'var(--brand)' : '#fff'} onClick={toggleShuffle} testid="player-shuffle-button" />
                    <IconBtn icon={SkipBack} size={54} onClick={prev} testid="player-prev-button" />
                    <div className="relative flex items-center justify-center">
                        <IconBtn icon={playing ? Pause : Play} size={72} filled onClick={toggle} testid="player-play-button" />
                        {buffering ? <div className="absolute pointer-events-none"><Spinner size={84} /></div> : null}
                    </div>
                    <IconBtn icon={SkipForward} size={54} onClick={next} testid="player-next-button" />
                    <IconBtn icon={repeat === 2 ? Repeat1 : Repeat} size={44} tint={repeat ? 'var(--brand)' : '#fff'} onClick={cycleRepeat} testid="player-repeat-button" />
                </div>
                <div className="flex justify-center gap-2 pt-4">
                    {song ? <Chip label="Lyrics" icon={Info} on={pane === 'lyrics'} testid="player-lyrics-button" onClick={() => setPane(pane === 'lyrics' ? 'art' : 'lyrics')} /> : null}
                    {mixOn ? <><Chip label="Add Song" icon={Plus} on testid="mix-add-button" onClick={() => set({ mixScreen: 'add' })} />{tv ? <Chip label="Host" icon={Lock} testid="mix-host-button" onClick={host} /> : <Chip label="Mix" icon={Users} testid="mix-hub-button" onClick={() => set({ mixScreen: 'hub' })} />}</>
                        : tv ? null : <Chip label="Up Next" icon={ListMusic} on={pane === 'queue'} testid="player-queue-button" onClick={() => setPane(pane === 'queue' ? 'art' : 'queue')} />}
                    {song && !mixOn ? <Chip label="Playlist" icon={Plus} testid="player-add-button" onClick={() => pickFor(Pick.song(t))} /> : null}
                </div>
            </div>
            {tv ? <div className="w-[440px] shrink-0 h-full rounded-[18px] p-5 overflow-hidden" data-testid="player-side" style={{ background: 'rgba(13,18,36,.72)', border: '1px solid rgba(255,255,255,.1)' }}>{side === 'mix' ? <MixSide /> : side === 'lyrics' ? <Lyrics t={t} pos={pos} /> : <div className="h-full -mx-4">{upNext}</div>}</div> : null}
            </div>
        </div>
    );
}
