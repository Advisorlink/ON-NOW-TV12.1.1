import React, { useState } from 'react';
import { Play, ListMusic } from 'lucide-react';
import { Deezer, Podcasts } from './api';
import { eras, genres, christmas, heroMix } from './catalogue';
import { nav, pickFor, Pick, useLoad, useT, toast, set } from './state';
import { playNow } from './player';
import { Kicker, Pill, Chip, Logo, Press } from './ui';
import { Shelf, CoverCard, PhotoTile, SongPage } from './blocks';
import { DjButton } from './Dj';

export const openChristmas = () => nav.go({ t: 'mix', mixes: christmas, kicker: 'Seasonal  /  Christmas', title: 'Christmas Favourites' });
export const eraTitle = (e) => e.title.replace('Top 100 ', '').replace(/^The /, '');
export const openEra = (e) => nav.go({ t: 'mix', mixes: e.mixes, kicker: e.flag ? `${eraTitle(e)}  /  Charts` : 'Decades  /  Charts', title: e.flag ? `${eraTitle(e)} Top 100` : e.title });
export const openGenre = (g) => nav.go({ t: 'mix', mixes: g.mixes, kicker: `Genre  /  ${g.label}`, title: g.label });

export const EraTile = ({ e, width }) => (
    <PhotoTile title={eraTitle(e)} badge="Top 100" image={e.image} width={width} testid={`tunes-chart-${e.id}`} onClick={() => openEra(e)} onLong={() => pickFor(Pick.mixes(e.mixes, e.title))} />
);
export const GenreTile = ({ g, width }) => (
    <PhotoTile title={g.label} badge="Genre" image={g.image} width={width} testid={`tunes-genre-${g.id}`} onClick={() => openGenre(g)} onLong={() => pickFor(Pick.mixes(g.mixes, g.label))} />
);
export const ChristmasTile = ({ width, testid }) => (
    <PhotoTile title="Christmas" badge="Seasonal" image="/tunes-assets/tunes_christmas.jpg" width={width} testid={testid} onClick={openChristmas} onLong={() => pickFor(Pick.mixes(christmas, 'Christmas'))} />
);

export function Avatar() {
    const user = useT((s) => s.user);
    return (
        <Press onClick={() => set({ account: true })} testid="account-button" className="w-[38px] h-[38px] rounded-full flex items-center justify-center border-[1.5px] border-[var(--violet)]" style={{ background: 'linear-gradient(135deg,#2A3260,#14123A)' }}>
            <span className="text-[15px] font-extrabold text-[var(--brand-hi)]">{(user[0] || '?').toUpperCase()}</span>
        </Press>
    );
}

function Hero({ xmas }) {
    return (
        <div data-testid="home-hero" className="relative mx-4 h-[214px] rounded-[18px] overflow-hidden bg-[var(--surface)]" style={{ border: '1.5px solid rgba(139,123,255,.7)' }}>
            <img src="/tunes-assets/tunes_christmas.jpg" alt="" className="absolute inset-0 w-full h-full object-cover object-right" />
            <div className="absolute inset-0" style={{ background: 'linear-gradient(180deg,rgba(11,10,42,.4),rgba(11,10,42,.95))' }} />
            <div className="absolute left-4 right-4 bottom-4">
                <Kicker>Seasonal  /  Christmas</Kicker>
                <div className="text-[27px] font-extrabold tracking-[-.9px] mt-[6px]">Christmas Favourites</div>
                <div className="text-[13px] font-normal text-[var(--txt2)] mt-1">Play all your favourite Christmas songs here.</div>
                <div className="flex gap-[10px] mt-3">
                    <Pill label="Play Christmas" icon={Play} violet testid="hero-play-button" onClick={() => (xmas.value?.length ? playNow(xmas.value) : toast('Still loading — try again in a moment'))} />
                    <Pill label="See Songs" icon={ListMusic} testid="hero-songs-button" onClick={openChristmas} />
                </div>
            </div>
        </div>
    );
}

export function Home() {
    const chart = useLoad('hero', async () => (await Deezer.playlist(heroMix.id)).tracks);
    const releases = useLoad('releases', Deezer.newReleases);
    const artists = useLoad('artists', Deezer.topArtists);
    const xmas = useLoad(`mix:${christmas[0].id}`, () => Deezer.playlists(christmas[0].id));
    const pods = useLoad('pods', Podcasts.top);
    const curId = useT((s) => s.queue[s.index]?.id);
    const tracks = chart.value || [];
    const albums = tracks.filter((t, i, a) => t.albumId && a.findIndex((x) => x.albumId === t.albumId) === i).slice(0, 18);
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="home-screen">
            <div className="flex items-center px-4 pt-[14px] pb-3"><div className="flex-1"><Logo /></div><DjButton /><div className="w-[10px]" /><Avatar /></div>
            <Hero xmas={xmas} />
            <Shelf title="Trending Now" kicker="Albums" testid="shelf-trending">
                {albums.map((t, n) => <CoverCard key={t.albumId} title={t.album} sub={t.artist} cover={t.cover} testid={`trending-${n}`} onClick={() => nav.go({ t: 'album', id: t.albumId })} onLong={() => pickFor(Pick.album(t.albumId, t.album))} />)}
            </Shelf>
            <Shelf title="Top Charts" kicker="Songs right now" testid="shelf-charts">
                {tracks.slice(0, 30).map((t, n) => <CoverCard key={`${n}${t.id}`} title={t.title} sub={t.artist} cover={t.cover} badge={`#${n + 1}`} playing={curId === t.id} testid={`chart-${n}`} onClick={() => playNow(tracks, n)} onLong={() => pickFor(Pick.song(t))} />)}
            </Shelf>
            <Shelf title="Podcasts" kicker="Popular shows" testid="shelf-podcasts">
                {(pods.value || []).slice(0, 20).map((p, n) => <CoverCard key={p.id} title={p.title} sub={p.author} cover={p.cover} testid={`home-podcast-${n}`} onClick={() => nav.go({ t: 'podcast', p })} onLong={() => pickFor(Pick.podcast(p))} />)}
            </Shelf>
            <Shelf title="Top Artists" kicker="Artist picks" testid="shelf-artists">
                {(artists.value || []).map((a, n) => <CoverCard key={a.id} title={a.name} sub="Artist" cover={a.picture} width={112} round testid={`artist-${n}`} onClick={() => nav.go({ t: 'artist', id: a.id })} onLong={() => pickFor(Pick.artist(a.id, a.name))} />)}
            </Shelf>
            <Shelf title="New Releases" kicker="Fresh this week" testid="shelf-releases">
                {(releases.value || []).map((a, n) => <CoverCard key={a.id} title={a.title} sub={a.artist} cover={a.cover} testid={`release-${n}`} onClick={() => nav.go({ t: 'album', id: a.id })} onLong={() => pickFor(Pick.album(a.id, a.title))} />)}
            </Shelf>
            <Shelf title="Top 100" kicker="Countries & decades">{eras.map((e) => <EraTile key={e.id} e={e} />)}</Shelf>
            <Shelf title="Genres" kicker="Christmas & more">
                <ChristmasTile testid="tunes-genre-christmas" />
                {genres.map((g) => <GenreTile key={g.id} g={g} />)}
            </Shelf>
        </div>
    );
}

export function Mix({ r }) {
    const [sel, setSel] = useState(0);
    const mix = r.mixes[sel];
    const l = useLoad(`mix:${mix.id}`, () => Deezer.playlists(mix.id));
    const tracks = l.value;
    const chips = r.mixes.length > 1 ? (
        <div className="tn-row-scroll py-2" style={{ gap: 8 }}>{r.mixes.map((m, i) => <Chip key={m.id} label={m.title} on={i === sel} testid={`mix-chip-${i}`} onClick={() => setSel(i)} />)}</div>
    ) : null;
    return <SongPage testid="mix-screen" kicker={r.kicker} title={r.title || mix.title} sub={tracks ? `${tracks.length} songs · original recordings` : 'Loading…'} cover={tracks?.[0]?.cover} tracks={tracks} load={l} chips={chips} />;
}

export function Album({ id }) {
    const l = useLoad(`album:${id}`, () => Deezer.album(id));
    const v = l.value;
    return <SongPage testid="album-screen" kicker="Album" title={v?.album.title || ''} sub={v ? `${v.album.artist} · ${v.tracks.length} songs` : ''} cover={v?.album.cover} tracks={v?.tracks} load={l} />;
}

export function Artist({ id }) {
    const l = useLoad(`artist:${id}`, async () => {
        const [a, top, albums] = await Promise.all([Deezer.artist(id), Deezer.artistTop(id), Deezer.artistAlbums(id).catch(() => [])]);
        return { a, top, albums };
    });
    const v = l.value;
    const footer = v?.albums.length ? (
        <Shelf title="Albums & singles" kicker="Discography">
            {v.albums.map((a, i) => <CoverCard key={a.id} title={a.title} sub={[a.year, a.artist].filter(Boolean).join(' · ')} cover={a.cover} testid={`artist-album-${i}`} onClick={() => nav.go({ t: 'album', id: a.id })} onLong={() => pickFor(Pick.album(a.id, a.title))} />)}
        </Shelf>
    ) : null;
    return <SongPage testid="artist-screen" kicker="Artist" title={v?.a.name || ''} sub={v ? `${v.top.length} top songs · ${v.albums.length} albums` : ''} cover={v?.a.picture} tracks={v?.top} load={l} round footer={footer} />;
}
