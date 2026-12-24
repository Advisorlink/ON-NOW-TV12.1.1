import React, { useEffect, useState } from 'react';
import { House, Search as SearchIcon, ListOrdered, Radio as RadioIcon, Library as LibraryIcon, Mic } from 'lucide-react';
import './tunes.css';
import { auth, checkLogin } from './api';
import { useT, nav, loadLibrary, set } from './state';
import { stop, warmUp } from './player';
import { end as endMix } from './mix';
import { watchLayout } from './layout';
import { watchBack } from './back';
import { Press } from './ui';
import { Home, Mix, Album, Artist } from './screens';
import { Charts, Radio, Library, Search, Artists, SavedList, PodcastList, PodcastShow } from './tabs';
import { Mini, NowPlaying } from './NowPlaying';
import { PlaylistPicker, AccountPanel, Toast, TapToStart, SpotifyImport } from './Overlays';
import { DjScreen } from './Dj';
import { MixLayer } from './Mix';
import { TopBar, MiniChip } from './Tv';
import { Login, Guide, needsGuide } from './Login';

const TABS = [['home', 'Home', House], ['search', 'Search', SearchIcon], ['charts', 'Charts', ListOrdered], ['radio', 'Radio', RadioIcon], ['podcasts', 'Podcasts', Mic], ['playlists', 'Library', LibraryIcon]];

function Screen() {
    const r = useT((s) => s.stack[s.stack.length - 1]);
    const key = JSON.stringify(r);
    const view = r.t === 'tab' ? ({ search: <Search />, charts: <Charts />, radio: <Radio />, podcasts: <PodcastList tab />, playlists: <Library />, artists: <Artists tab /> }[r.id] || <Home />)
        : r.t === 'mix' ? <Mix r={r} /> : r.t === 'album' ? <Album id={r.id} /> : r.t === 'artist' ? <Artist id={r.id} />
            : r.t === 'artists' ? <Artists /> : r.t === 'podcasts' ? <PodcastList /> : r.t === 'podcast' ? <PodcastShow p={r.p} /> : <SavedList r={r} />;
    return <div key={key} className="h-full">{view}</div>;
}

function BottomBar() {
    const tab = useT((s) => s.stack[0].id);
    return (
        <nav className="bg-[#080B18] border-t border-[var(--hair)] flex" style={{ paddingBottom: 'env(safe-area-inset-bottom)' }}>
            {TABS.map(([id, label, Icon]) => {
                const on = tab === id;
                return (
                    <Press key={id} onClick={() => nav.tab(id)} testid={`tunes-nav-${id}`} className="flex-1 h-[58px] flex flex-col items-center justify-center">
                        <div className="w-[46px] h-[26px] rounded-full flex items-center justify-center" style={{ background: on ? 'rgba(30,215,96,.18)' : 'transparent' }}>
                            <Icon className="w-[18px] h-[18px]" style={{ color: on ? 'var(--brand-hi)' : 'var(--txt2)' }} />
                        </div>
                        <div className="text-[10px] mt-[3px]" style={{ color: on ? 'var(--brand-hi)' : 'var(--txt2)', fontWeight: on ? 700 : 500 }}>{label}</div>
                    </Press>
                );
            })}
        </nav>
    );
}

const GUIDE = needsGuide();

export default function TunesApp() {
    const [user, setUser] = useState(() => (auth.token() ? auth.user() : ''));
    const nowOpen = useT((s) => s.nowOpen);
    const tv = useT((s) => s.tv);
    useEffect(() => {
        document.documentElement.classList.add('tunes');
        if (!GUIDE) { window.OTG_API_BASE = process.env.REACT_APP_BACKEND_URL; const t = document.createElement('script'); t.src = '/hub-assets/trial.js?v=1'; document.body.appendChild(t); }
        watchLayout(GUIDE);
        const out = () => { endMix(true); stop(); set({ stack: [{ t: 'tab', id: 'home' }], nowOpen: false, dj: false, importOpen: false }); setUser(''); };
        window.addEventListener('tunes-signed-out', out);
        const offBack = watchBack();
        return () => { window.removeEventListener('tunes-signed-out', out); offBack(); };
    }, []);
    useEffect(() => {
        if (!user || GUIDE) return;
        loadLibrary(user);
        warmUp();
        checkLogin().catch(() => {});
    }, [user]);
    if (GUIDE) return <div className="tn" data-testid="tunes-app"><Guide /></div>;
    return (
        <div className={`tn ${tv && user ? 'tv' : ''}`} data-testid="tunes-app">
            {!user ? <Login onDone={setUser} /> : (
                <>
                    <div className="flex-1 min-h-0" style={tv ? { paddingTop: 96 } : undefined}><Screen /></div>
                    {tv ? <><TopBar /><MiniChip /></> : <><Mini /><BottomBar /></>}
                    {nowOpen ? <NowPlaying /> : null}
                    <DjScreen />
                    <MixLayer />
                    <PlaylistPicker />
                    <SpotifyImport />
                    <AccountPanel />
                    <TapToStart />
                    <Toast />
                </>
            )}
            <YtHost />
        </div>
    );
}

function YtHost() {
    const need = useT((s) => s.needTap);
    return <div id="tunes-yt-host" className={need ? 'tap' : ''}><div id="tunes-yt" /></div>;
}
