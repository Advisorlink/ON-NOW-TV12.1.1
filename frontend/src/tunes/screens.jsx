import React, { useState } from 'react';
import { Play, ListMusic } from 'lucide-react';
import { Deezer } from './api';
import { eras, genres, christmas, heroMix } from './catalogue';
import { nav, pickFor, Pick, useLoad, useT, toast, set } from './state';
import { playNow } from './player';
import { Kicker, Pill, Chip, OtgLogo, Press } from './ui';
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

export function Avatar({ size = 38 }) {
    const user = useT((s) => s.user);
    return (
        <Press onClick={() => set({ account: true })} testid="account-button" style={{ width: size, height: size, background: 'linear-gradient(135deg,#2A3260,#14123A)' }} className="rounded-full flex items-center justify-center border-[1.5px] border-[var(--violet)]">
            <span className="text-[15px] font-extrabold text-[var(--brand-hi)]">{(user[0] || '?').toUpperCase()}</span>
        </Press>
    );
}

function Hero({ xmas, tv }) {
    return (
        <div data-testid="home-hero" className="relative mx-4 rounded-[18px] overflow-hidden bg-[var(--surface)]" style={{ height: tv ? 300 : 214, marginTop: tv ? 8 : 0, border: '1.5px solid rgba(52,224,122,.8)' }}>
            <img src="/tunes-assets/tunes_christmas.jpg" alt="" className="absolute inset-0 w-full h-full object-cover object-right" />
            <div className="absolute inset-0" style={{ background: tv ? 'linear-gradient(90deg,rgba(11,10,42,.95),rgba(11,10,42,.5) 50%,transparent)' : 'linear-gradient(180deg,rgba(11,10,42,.4),rgba(11,10,42,.95))' }} />
            <div className="absolute" style={tv ? { left: 28, top: '50%', transform: 'translateY(-38%)', width: '62%' } : { left: 16, right: 16, bottom: 16 }}>
                <Kicker>Seasonal  /  Christmas</Kicker>
                <div data-testid="home-hero-title" className="font-extrabold" style={tv ? { fontSize: 48, letterSpacing: -1.6, marginTop: 10, lineHeight: 1.1 } : { fontSize: 27, letterSpacing: -0.9, marginTop: 6 }}>Christmas Favourites</div>
                <div className="font-normal text-[var(--txt2)]" style={tv ? { fontSize: 16, marginTop: 8 } : { fontSize: 13, marginTop: 4 }}>Play all your favourite Christmas songs here.</div>
                <div className="flex gap-[10px]" style={{ marginTop: tv ? 20 : 12 }}>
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
    const tv = useT((s) => s.tv);
    const w = tv ? 170 : 136;
    const curId = useT((s) => s.queue[s.index]?.id);
    const tracks = chart.value || [];
    const albums = tracks.filter((t, i, a) => t.albumId && a.findIndex((x) => x.albumId === t.albumId) === i).slice(0, 18);
    return (
        <div className="tn-scroll pb-6 tn-fade" data-testid="home-screen">
            {tv ? null : <div className="flex items-center px-4 pt-[14px] pb-3"><div className="flex-1"><OtgLogo width={88} /></div><DjButton /><div className="w-[10px]" /><Avatar /></div>}
            <Hero xmas={xmas} tv={tv} />
            <Shelf title="Trending Now" kicker="Albums" testid="shelf-trending">
                {albums.map((t, n) => <CoverCard key={t.albumId} title={t.album} sub={t.artist} cover={t.cover} width={w} testid={`trending-${n}`} onClick={() => nav.go({ t: 'album', id: t.albumId })} onLong={() => pickFor(Pick.album(t.albumId, t.album))} />)}
            </Shelf>
            <Shelf title="Top Charts" kicker="Songs right now" testid="shelf-charts">
                {tracks.slice(0, 30).map((t, n) => <CoverCard key={`${n}${t.id}`} title={t.title} sub={t.artist} cover={t.cover} width={w} badge={`#${n + 1}`} playing={curId === t.id} testid={`chart-${n}`} onClick={() => playNow(tracks, n)} onLong={() => pickFor(Pick.song(t))} />)}
            </Shelf>
            <Shelf title="Top Artists" kicker="Artist picks" testid="shelf-artists">
                {(artists.value || []).map((a, n) => <CoverCard key={a.id} title={a.name} sub="Artist" cover={a.picture} width={tv ? 170 : 112} round testid={`artist-${n}`} onClick={() => nav.go({ t: 'artist', id: a.id })} onLong={() => pickFor(Pick.artist(a.id, a.name))} />)}
            </Shelf>
            <Shelf title="New Releases" kicker="Fresh this week" testid="shelf-releases">
                {(releases.value || []).map((a, n) => <CoverCard key={a.id} title={a.title} sub={a.artist} cover={a.cover} width={w} testid={`release-${n}`} onClick={() => nav.go({ t: 'album', id: a.id })} onLong={() => pickFor(Pick.album(a.id, a.title))} />)}
            </Shelf>
            <Shelf title="Top 100" kicker="Countries & decades">{eras.map((e) => <EraTile key={e.id} e={e} width={tv ? 236 : undefined} />)}</Shelf>
            <Shelf title="Genres" kicker="Christmas & more">
                <ChristmasTile testid="tunes-genre-christmas" width={tv ? 236 : undefined} />
                {genres.map((g) => <GenreTile key={g.id} g={g} width={tv ? 236 : undefined} />)}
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
