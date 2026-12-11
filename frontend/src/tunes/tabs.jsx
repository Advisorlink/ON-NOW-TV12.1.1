import React, { useEffect, useState } from 'react';
import { Search as SearchIcon, X, Heart, Clock, User, LogOut, Plus, ChevronRight, Trash2 } from 'lucide-react';
import { Deezer, radio, signOut } from './api';
import { eras, genres, moods } from './catalogue';
import { nav, pickFor, Pick, useLoad, useT, set, lib } from './state';
import { playNow } from './player';
import { Press, Kicker, Pill, Loaded } from './ui';
import { Head, Row, Shelf, CoverCard, SongPage } from './blocks';
import { EraTile, GenreTile, ChristmasTile } from './screens';

export function Charts() {
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="charts-screen">
            <Head title="Charts" kicker="Top 100" />
            <div className="grid grid-cols-2 gap-x-3 gap-y-[14px] px-4">
                <ChristmasTile testid="tunes-chart-christmas" width="100%" />
                {eras.map((e) => <EraTile key={e.id} e={e} width="100%" />)}
                <div className="col-span-2 text-[20px] font-bold pt-[10px]">Genres</div>
                {genres.map((g) => <GenreTile key={g.id} g={g} width="100%" />)}
            </div>
        </div>
    );
}

export function Radio() {
    const l = useLoad('radio-au', () => radio('countrycode=AU'));
    const curId = useT((s) => s.queue[s.index]?.id);
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="radio-screen">
            <Head title="Radio" kicker="Live stations" />
            <Loaded load={l}>
                {(l.value || []).map((s, i) => <Row key={s.id} testid={`station-${i}`} title={s.title} sub={s.artist} cover={s.cover} trailing="LIVE" playing={curId === s.id} onClick={() => playNow(l.value, i)} onLong={() => pickFor(Pick.song(s))} />)}
            </Loaded>
        </div>
    );
}

function Link({ title, sub, icon: Icon, onClick, testid }) {
    return (
        <Press onClick={onClick} testid={testid} className="flex items-center h-[62px] px-4 rounded-[10px]">
            <div className="w-[46px] h-[46px] rounded-[9px] flex items-center justify-center" style={{ background: 'linear-gradient(135deg,#2A2470,#123847)' }}><Icon className="w-[19px] h-[19px] text-[var(--brand-hi)]" /></div>
            <div className="flex-1 min-w-0 ml-3"><div className="text-[14.5px] font-bold">{title}</div><div className="text-[12px] font-normal text-[var(--txt2)] mt-[2px] tn-ell">{sub}</div></div>
            <ChevronRight className="w-4 h-4 text-[var(--txt3)]" />
        </Press>
    );
}

function MoodCard({ m, i }) {
    const c = useLoad(`cover:${m.mix.id}`, async () => (await Deezer.playlist(m.mix.id)).cover);
    return <CoverCard title={m.mix.title} sub={m.title} cover={c.value || ''} testid={`mix-${i}`} onClick={() => nav.go({ t: 'mix', mixes: [m.mix], kicker: `Mix  /  ${m.title}`, title: m.mix.title })} onLong={() => pickFor(Pick.mixes([m.mix], m.mix.title))} />;
}

export function Library() {
    const likes = useT((s) => s.likes);
    const recents = useT((s) => s.recents);
    const lists = useT((s) => s.lists);
    const user = useT((s) => s.user);
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="playlists-screen">
            <Head title="Library" kicker="Your collection" />
            <Link title="Liked Songs" sub={`${likes.length} songs`} icon={Heart} testid="playlist-liked" onClick={() => nav.go({ t: 'liked' })} />
            <Link title="Recently Played" sub={`${recents.length} songs`} icon={Clock} testid="playlist-recents" onClick={() => nav.go({ t: 'recents' })} />
            <Link title="Artists" sub="Popular right now" icon={User} testid="library-artists" onClick={() => nav.go({ t: 'artists' })} />
            <div className="flex items-center px-4 pt-5 pb-2">
                <div className="flex-1 text-[20px] font-bold tracking-[-.4px]">Your Playlists</div>
                <Pill label="New" icon={Plus} primary testid="new-playlist-button" onClick={() => set({ newList: true })} />
            </div>
            {!lists.length ? <div className="px-4 py-[10px] text-[13.5px] text-[var(--txt3)]">No playlists yet. Tap New, or hold any song, album or artist to add it to a playlist.</div> : null}
            {lists.map((x, i) => <Row key={x.id} testid={`user-playlist-${i}`} title={x.name} sub={`${x.tracks.length} songs`} cover={x.tracks[0]?.cover} onClick={() => nav.go({ t: 'list', id: x.id })} onLong={() => pickFor(Pick.songs(x.name, x.tracks))} />)}
            <Link title="Sign Out" sub={user ? `Signed in as ${user}` : 'Switch account'} icon={LogOut} testid="sign-out-button" onClick={signOut} />
            <Shelf title="Editor mixes" kicker="Moods">{moods.map((m, i) => <MoodCard key={m.id} m={m} i={i} />)}</Shelf>
        </div>
    );
}

export function Artists() {
    const l = useLoad('artists', Deezer.topArtists);
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="artists-screen">
            <Head title="Artists" kicker="Popular right now" back />
            <Loaded load={l}>
                <div className="grid grid-cols-3 gap-x-[13px] gap-y-[18px] px-4 pt-2">
                    {(l.value || []).map((a, i) => <CoverCard key={a.id} title={a.name} cover={a.picture} width="100%" round testid={`artist-${i}`} onClick={() => nav.go({ t: 'artist', id: a.id })} onLong={() => pickFor(Pick.artist(a.id, a.name))} />)}
                </div>
            </Loaded>
        </div>
    );
}

export function SavedList({ r }) {
    const likes = useT((s) => s.likes);
    const recents = useT((s) => s.recents);
    const lists = useT((s) => s.lists);
    if (r.t === 'liked') return <SongPage testid="list-screen" kicker="Playlist" title="Liked Songs" sub={`${likes.length} songs`} cover={likes[0]?.cover} tracks={likes} empty="Songs you heart in the player show up here." />;
    if (r.t === 'recents') return <SongPage testid="list-screen" kicker="Playlist" title="Recently Played" sub={`${recents.length} songs`} cover={recents[0]?.cover} tracks={recents} empty="Nothing played yet." />;
    const l = lists.find((x) => x.id === r.id);
    if (!l) return null;
    const footer = (
        <div className="px-4 pt-6"><Pill label="Delete playlist" icon={Trash2} testid="delete-playlist-button" onClick={() => { if (window.confirm(`Delete "${l.name}"?`)) { lib.deleteList(l.id); nav.back(); } }} /></div>
    );
    return <SongPage testid="list-screen" kicker="Playlist" title={l.name} sub={`${l.tracks.length} songs · hold a song to remove it`} cover={l.tracks[0]?.cover} tracks={l.tracks} empty="This playlist is empty. Hold any song, album or artist to add it here." footer={footer}
        rowLong={(t) => { if (window.confirm(`Remove "${t.title}" from ${l.name}?`)) lib.remove(l.id, t.id); }} />;
}

export function Search() {
    const [q, setQ] = useState('');
    const [shown, setShown] = useState('');
    useEffect(() => { const k = setTimeout(() => setShown(q.trim().length < 2 ? '' : q.trim()), 350); return () => clearTimeout(k); }, [q]);
    const res = useLoad(`search:${shown}`, async () => {
        if (!shown) return [];
        const safe = (p) => p.catch(() => []);
        const [tracks, albums, artists, stations] = await Promise.all([safe(Deezer.searchTracks(shown)), safe(Deezer.searchAlbums(shown)), safe(Deezer.searchArtists(shown)), safe(radio(`name=${encodeURIComponent(shown)}`))]);
        return [
            ['Songs', tracks.slice(0, 8).map((x, i) => ({ title: x.title, sub: `Song · ${x.artist}`, cover: x.cover, pick: Pick.song(x), go: () => playNow(tracks, i) }))],
            ['Artists', artists.slice(0, 4).map((a) => ({ title: a.name, sub: 'Artist', cover: a.picture, round: true, pick: Pick.artist(a.id, a.name), go: () => nav.go({ t: 'artist', id: a.id }) }))],
            ['Albums', albums.slice(0, 5).map((a) => ({ title: a.title, sub: `Album · ${a.artist}`, cover: a.cover, pick: Pick.album(a.id, a.title), go: () => nav.go({ t: 'album', id: a.id }) }))],
            ['Radio', stations.slice(0, 4).map((x, i) => ({ title: x.title, sub: `Radio · ${x.artist}`, cover: x.cover, pick: Pick.song(x), go: () => playNow(stations, i) }))],
        ].filter((s) => s[1].length);
    });
    return (
        <div className="h-full flex flex-col tn-fade" data-testid="search-screen">
            <Head title="Search" kicker="Find something to play" />
            <div className="mx-4 h-[50px] rounded-[14px] bg-[#10162C] flex items-center px-4 gap-3" style={{ border: '1.5px solid rgba(159,227,250,.7)' }}>
                <SearchIcon className="w-4 h-4 text-[var(--txt2)]" />
                <input data-testid="search-input" value={q} onChange={(e) => setQ(e.target.value)} enterKeyHint="search" placeholder="Songs, albums, artists, radio"
                    onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} className="flex-1 bg-transparent outline-none text-[16px] font-semibold text-white placeholder:text-[var(--txt3)] placeholder:font-medium" />
                {q ? <Press onClick={() => setQ('')} testid="search-clear"><X className="w-5 h-5 text-[var(--txt2)]" /></Press> : null}
            </div>
            <div className="flex-1 min-h-0">
                {!shown ? <div className="px-4 py-5 text-[14px] text-[var(--txt3)]">Type a song, an artist, an album or a radio station.</div> : (
                    <Loaded load={res}>
                        <div className="tn-scroll pt-2 pb-6">
                            {res.value?.length === 0 ? <div className="px-4 py-5 text-[14px] text-[var(--txt3)]">Nothing found for "{shown}".</div> : null}
                            {(res.value || []).map(([name, hits]) => (
                                <div key={name}>
                                    <Kicker className="px-4 pt-4 pb-[6px]">{name}</Kicker>
                                    {hits.map((h, i) => <Row key={`${name}${i}`} testid={`result-${name.toLowerCase()}-${i}`} title={h.title} sub={h.sub} cover={h.cover} round={h.round} onClick={() => { document.activeElement?.blur(); h.go(); }} onLong={() => pickFor(h.pick)} />)}
                                </div>
                            ))}
                        </div>
                    </Loaded>
                )}
            </div>
        </div>
    );
}

