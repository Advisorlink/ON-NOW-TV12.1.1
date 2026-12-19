import React from 'react';
import { House, Search as SearchIcon, ListOrdered, User, Mic, Radio as RadioIcon, ListMusic, Disc3 } from 'lucide-react';
import { useT, nav, set, toast } from './state';
import { Press, TvLogo, EqBars, Cover } from './ui';
import { DjButton } from './Dj';
import { Avatar } from './screens';

// The iPad held sideways: the same top menu as the Music app on the TV box.
const TABS = [['home', 'Home', House], ['search', 'Search', SearchIcon], ['charts', 'Charts', ListOrdered], ['artists', 'Artists', User], ['podcasts', 'Podcasts', Mic], ['radio', 'Radio', RadioIcon], ['playlists', 'Playlists', ListMusic], ['now', 'Now Playing', Disc3]];

export function TopBar() {
    const tab = useT((s) => s.stack[0].id);
    const depth = useT((s) => s.stack.length);
    const nowOpen = useT((s) => s.nowOpen);
    const has = useT((s) => !!s.queue[s.index]);
    const big = tab === 'home' && depth === 1 && !nowOpen;
    const sel = nowOpen ? TABS.length - 1 : TABS.findIndex((t) => t[0] === tab);
    const open = (id) => {
        if (id === 'now') { if (has) set({ nowOpen: true }); else toast('Nothing is playing yet — pick a song'); return; }
        set({ nowOpen: false }); nav.tab(id);
    };
    return (
        <div className="absolute inset-x-0 top-0 h-[96px] z-[42] pointer-events-none" data-testid="tv-top-bar">
            <div className="absolute" style={{ left: big ? 36 : 40, top: 14 }}><TvLogo big={big} /></div>
            <div className="absolute left-1/2 -translate-x-1/2 top-[26px] h-[46px] rounded-full flex items-center gap-[22px] px-3 pointer-events-auto"
                style={{ background: 'linear-gradient(180deg,rgba(42,50,96,.95),rgba(18,23,51,.95),rgba(8,11,26,.95))', border: '1px solid rgba(255,255,255,.22)', boxShadow: '0 14px 30px -10px rgba(33,144,227,.55)' }}>
                {TABS.map(([id, label, Icon], i) => {
                    const on = i === sel;
                    return (
                        <Press key={id} testid={`tunes-nav-${id}`} onClick={() => open(id)} className="relative w-9 h-9 rounded-full flex items-center justify-center"
                            style={on ? { background: 'linear-gradient(135deg,rgba(159,227,250,.3),rgba(72,187,250,.3))', boxShadow: '0 0 0 1.5px rgba(255,255,255,.4) inset' } : undefined}>
                            <Icon className="w-[17px] h-[17px]" style={{ color: on ? 'var(--brand-hi)' : 'var(--txt2)' }} />
                            {on ? <div className="absolute top-[42px] left-1/2 -translate-x-1/2 whitespace-nowrap rounded-[8px] px-[10px] py-1 text-[10.5px] font-bold text-[var(--brand-hi)]" style={{ background: 'rgba(18,23,51,.95)', border: '1px solid rgba(255,255,255,.12)' }}>{label}</div> : null}
                        </Press>
                    );
                })}
            </div>
            <div className="absolute top-[26px] pointer-events-auto" style={{ left: 'calc(50% + 300px)' }}><DjButton height={46} /></div>
            <div className="absolute right-[48px] top-[26px] pointer-events-auto"><Avatar size={46} /></div>
        </div>
    );
}

/** Small "still playing" pill, bottom right, whenever the full-screen player is closed. */
export function MiniChip() {
    const t = useT((s) => s.queue[s.index]);
    const playing = useT((s) => s.playing);
    const buffering = useT((s) => s.buffering);
    const nowOpen = useT((s) => s.nowOpen);
    if (!t || nowOpen) return null;
    return (
        <Press onClick={() => set({ nowOpen: true })} testid="tunes-mini-player" className="absolute right-[48px] bottom-[18px] z-30 h-[46px] max-w-[380px] rounded-[12px] flex items-center pl-2 pr-4 tn-up" style={{ background: 'rgba(18,24,48,.95)', border: '1px solid rgba(255,255,255,.14)' }}>
            <Cover src={t.cover} size={32} radius={6} />
            <div className="min-w-0 ml-[10px] mr-[14px]">
                <div data-testid="mini-player-title" className="tn-ell text-[12.5px] font-bold">{t.title}</div>
                <div className="tn-mono text-[7.5px] tracking-[1.4px] text-[var(--brand)] mt-[3px]">{buffering ? 'Loading' : t.kind === 'radio' ? 'Live radio · now playing' : playing ? 'Still playing' : 'Paused'}</div>
            </div>
            <EqBars playing={playing} />
        </Press>
    );
}
