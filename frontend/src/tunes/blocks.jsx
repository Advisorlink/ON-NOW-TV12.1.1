import React from 'react';
import { ArrowLeft, Play, Shuffle } from 'lucide-react';
import { Press, Cover, Kicker, IconBtn, Pill, EqBars, Loaded, mmss } from './ui';
import { nav, pickFor, Pick, useT } from './state';
import { playNow } from './player';

export function Head({ title, kicker, back }) {
    return (
        <div className="flex items-center gap-2 pt-3 pb-2" style={{ paddingLeft: back ? 8 : 16, paddingRight: 16 }}>
            {back ? <IconBtn icon={ArrowLeft} size={40} onClick={nav.back} testid="back-button" /> : null}
            <div>
                {kicker ? <Kicker>{kicker}</Kicker> : null}
                <div className="text-[28px] font-extrabold tracking-[-1px] mt-1">{title}</div>
            </div>
        </div>
    );
}

export function Shelf({ title, kicker, children, testid }) {
    return (
        <section data-testid={testid}>
            <div className="flex items-center gap-[10px] px-4 pt-[22px] pb-[10px]">
                <div className="tn-shelf-title text-[20px] font-bold tracking-[-.4px]">{title}</div>
                <div className="tn-mono text-[8px] tracking-[1.8px] text-[var(--brand)]">{kicker}</div>
            </div>
            <div className="tn-row-scroll">{children}</div>
        </section>
    );
}

export function Row({ title, sub, cover, round, playing, trailing, number, onClick, onLong, testid }) {
    const isPlaying = useT((s) => s.playing);
    return (
        <Press onClick={onClick} onLong={onLong} testid={testid} className="flex items-center h-[62px] px-4 rounded-[10px]">
            {number ? <div className="tn-mono w-[30px] text-[11px] tracking-[.5px]" style={{ color: playing ? 'var(--brand)' : 'var(--txt3)' }}>{String(number).padStart(2, '0')}</div> : null}
            <Cover src={cover} size={46} round={round} radius={7} />
            <div className="flex-1 min-w-0 ml-3">
                <div className="tn-ell text-[14.5px] font-bold" style={{ color: playing ? 'var(--brand-hi)' : '#fff' }}>{title}</div>
                <div className="tn-ell text-[12px] font-normal text-[var(--txt2)] mt-[2px]">{sub}</div>
            </div>
            {playing ? <div className="ml-2"><EqBars playing={isPlaying} /></div> : trailing ? <div className="tn-mono ml-2 text-[10.5px] text-[var(--txt3)] normal-case">{trailing}</div> : null}
        </Press>
    );
}

export function CoverCard({ title, sub, cover, width = 136, round, badge, playing, onClick, onLong, testid }) {
    return (
        <div className="shrink-0" style={{ width }}>
            <Press onClick={onClick} onLong={onLong} testid={testid} className="relative" style={{ borderRadius: round ? '50%' : 10 }}>
                <Cover src={cover} size={width} round={round} style={typeof width === 'string' ? { height: 'auto', aspectRatio: '1' } : undefined} />
                {badge ? <div className="tn-mono absolute top-[9px] left-[9px] rounded-[5px] bg-[#060914b3] px-[7px] py-1 text-[8px] tracking-[1.4px]">{badge}</div> : null}
            </Press>
            <div className={`tn-ell text-[13.5px] font-bold mt-[10px] ${round ? 'text-center' : ''}`} style={{ color: playing ? 'var(--brand)' : '#fff' }}>{title}</div>
            {sub ? <div className={`tn-ell text-[11px] font-normal text-[var(--txt3)] mt-[3px] ${round ? 'text-center' : ''}`}>{sub}</div> : null}
        </div>
    );
}

export function PhotoTile({ title, badge, image, width, onClick, onLong, testid }) {
    width = width || 200;
    return (
        <Press onClick={onClick} onLong={onLong} testid={testid} className="relative shrink-0 overflow-hidden rounded-[10px] bg-[var(--elev)] border border-white/10" style={{ width, height: 120 }}>
            <img src={image} alt="" loading="lazy" draggable={false} className="absolute inset-0 w-full h-full object-cover" />
            <div className="absolute inset-0" style={{ background: 'linear-gradient(180deg,transparent 30%,rgba(6,9,20,.9))' }} />
            <div className="tn-mono absolute top-[10px] left-[10px] rounded-[5px] bg-[#060914b3] px-[7px] py-1 text-[8px] tracking-[1.4px]">{badge}</div>
            <div className="absolute bottom-3 left-[14px] right-3 tn-ell text-[19px] font-bold tracking-[-.4px]">{title}</div>
        </Press>
    );
}

export function SongList({ tracks }) {
    const curId = useT((s) => s.queue[s.index]?.id);
    return tracks.map((t, i) => (
        <Row key={`${i}-${t.id}`} testid={`track-row-${i}`} title={t.title} sub={t.artist} cover={t.cover} number={i + 1} playing={curId === t.id}
            trailing={t.duration ? mmss(t.duration) : ''} onClick={() => playNow(tracks, i)} onLong={() => pickFor(Pick.song(t))} />
    ));
}

export function SongPage({ testid, kicker, title, sub, cover, tracks, load, empty, round, chips, footer, rowLong }) {
    const list = tracks || [];
    const tv = useT((s) => s.tv);
    return (
        <div className={tv ? 'h-full flex tn-fade' : 'tn-scroll pb-6 tn-fade'} data-testid={testid}>
            <div className={tv ? 'relative w-[400px] shrink-0' : 'relative'}>
                {cover ? <img src={cover} alt="" className="absolute inset-x-0 top-0 w-full h-[300px] object-cover opacity-40 blur-2xl scale-110" /> : null}
                <div className="absolute inset-x-0 top-0 h-[300px]" style={{ background: 'linear-gradient(180deg,rgba(6,9,20,.3),var(--bg))' }} />
                <div className="relative flex flex-col items-center px-4">
                    <div className="w-full pt-[10px] -ml-2"><IconBtn icon={ArrowLeft} size={40} onClick={nav.back} testid="back-button" /></div>
                    <Cover src={cover} size={184} round={round} radius={12} className="mt-1 border border-white/15" />
                    <Kicker className="mt-4">{kicker}</Kicker>
                    <div data-testid="page-title" className="mt-[6px] text-center font-extrabold tracking-[-.9px] line-clamp-2" style={{ fontSize: title.length > 24 ? 22 : 28 }}>{title}</div>
                    <div className="text-[13px] text-[var(--txt2)] mt-[5px]">{sub}</div>
                    {list.length ? (
                        <div className="flex gap-[10px] mt-[14px] mb-[10px]">
                            <Pill label="Play All" icon={Play} primary onClick={() => playNow(list)} testid="play-all-button" />
                            <Pill label="Shuffle" icon={Shuffle} onClick={() => playNow([...list].sort(() => Math.random() - 0.5))} testid="shuffle-all-button" />
                        </div>
                    ) : null}
                </div>
            </div>
            <div className={tv ? 'tn-scroll flex-1 min-w-0 pb-16' : 'contents'}>
            {chips}
            {tracks == null ? (load ? <Loaded load={load}>{null}</Loaded> : null)
                : !list.length ? <div className="px-6 py-6 text-[14px] text-[var(--txt3)]">{empty}</div>
                    : rowLong ? list.map((t, i) => <Row key={`${i}-${t.id}`} testid={`track-row-${i}`} title={t.title} sub={t.artist} cover={t.cover} number={i + 1} trailing={t.duration ? mmss(t.duration) : ''} onClick={() => playNow(list, i)} onLong={() => rowLong(t)} />)
                        : <SongList tracks={list} />}
            {footer}
            </div>
        </div>
    );
}
