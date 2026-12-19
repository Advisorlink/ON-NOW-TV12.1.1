import React, { useState } from 'react';
import { Plus, X, Check, LogOut, Download } from 'lucide-react';
import { useT, set, lib, toast, nav } from './state';
import { signOut, spotifyImport } from './api';
import { Press, Pill, Spinner, Kicker, IconBtn } from './ui';

function Sheet({ children, onClose, testid }) {
    return (
        <div className="fixed inset-0 z-50 flex items-end tn-fade" data-testid={testid} onClick={onClose} style={{ background: 'rgba(3,5,12,.7)', backdropFilter: 'blur(14px)', WebkitBackdropFilter: 'blur(14px)' }}>
            <div className="w-full rounded-t-[22px] bg-[var(--surface)] border-t border-white/10 px-4 pt-4 tn-up max-h-[80vh] flex flex-col" style={{ paddingBottom: 'calc(env(safe-area-inset-bottom) + 18px)' }} onClick={(e) => e.stopPropagation()}>
                {children}
            </div>
        </div>
    );
}

/** Hold-to-add: pick a playlist (or make one) for a song, album, artist, chart or genre. */
export function PlaylistPicker() {
    const pick = useT((s) => s.pick);
    const newOnly = useT((s) => s.newList);
    const lists = useT((s) => s.lists);
    const [name, setName] = useState('');
    const [busy, setBusy] = useState(false);
    if (!pick && !newOnly) return null;
    const close = () => { setName(''); setBusy(false); set({ pick: null, newList: false }); };
    const items = async () => { setBusy(true); try { return await pick.load(); } catch { toast("Couldn't load those songs — try again"); setBusy(false); return null; } };
    const addTo = async (l) => { const ts = await items(); if (!ts) return; const n = lib.addAll(l.id, ts); toast(n ? `Added ${n} song${n > 1 ? 's' : ''} to ${l.name}` : `Already in ${l.name}`); close(); };
    const create = async () => {
        const n = name.trim();
        if (!n) return;
        if (!pick) { lib.create(n, []); toast(`Made ${n}`); close(); return; }
        const ts = await items(); if (!ts) return;
        lib.create(n, ts); toast(`Made ${n} with ${ts.length} song${ts.length === 1 ? '' : 's'}`); close();
    };
    return (
        <Sheet onClose={close} testid="playlist-picker">
            <div className="flex items-start">
                <div className="flex-1 min-w-0">
                    <Kicker>{pick ? 'Add to playlist' : 'New playlist'}</Kicker>
                    {pick ? <div className="tn-ell text-[20px] font-extrabold mt-1">{pick.title}</div> : null}
                    {pick ? <div className="text-[12.5px] text-[var(--txt2)] mt-[2px]">Adds {pick.what}</div> : null}
                </div>
                <IconBtn icon={X} size={38} onClick={close} testid="picker-close" />
            </div>
            <div className="flex gap-2 mt-4">
                <input data-testid="new-playlist-name" value={name} onChange={(e) => setName(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && create()} placeholder="New playlist name" maxLength={60}
                    className="flex-1 h-[46px] rounded-[12px] bg-[#10162C] border border-white/15 px-4 text-[16px] font-semibold text-white outline-none focus:border-[var(--brand)] placeholder:text-[var(--txt3)]" />
                <Pill label="Create" icon={Plus} primary testid="create-playlist-button" onClick={create} />
            </div>
            {pick ? (
                <div className="tn-scroll mt-3 min-h-0 flex-1">
                    {lists.map((l, i) => (
                        <Press key={l.id} testid={`picker-list-${i}`} onClick={() => !busy && addTo(l)} className="flex items-center h-[54px] px-2 rounded-[10px]">
                            <div className="flex-1 min-w-0"><div className="tn-ell text-[15px] font-bold">{l.name}</div><div className="text-[12px] text-[var(--txt3)]">{l.tracks.length} songs</div></div>
                            <Check className="w-4 h-4 text-[var(--txt3)]" />
                        </Press>
                    ))}
                    {!lists.length ? <div className="text-[13px] text-[var(--txt3)] px-2 py-3">No playlists yet — type a name above to make one.</div> : null}
                </div>
            ) : null}
            {busy ? <div className="flex justify-center pt-3"><Spinner /></div> : null}
        </Sheet>
    );
}

/** Paste a Spotify Share link: the playlist is copied into Your Playlists. */
export function SpotifyImport() {
    const open = useT((s) => s.importOpen);
    const [link, setLink] = useState('');
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');
    if (!open) return null;
    const close = () => { if (busy) return; setLink(''); setError(''); set({ importOpen: false }); };
    const run = async () => {
        if (busy || !link.trim()) return;
        setBusy(true); setError('');
        try {
            const p = await spotifyImport(link.trim());
            const l = lib.imported(p.id, p.name, p.tracks);
            toast(`Imported ${l.name} · ${l.tracks.length} songs`);
            setBusy(false); setLink(''); set({ importOpen: false });
            nav.tab('playlists'); nav.go({ t: 'list', id: l.id });
        } catch (e) {
            setBusy(false);
            setError(e.status === 400 || e.status === 404 ? e.message : "Couldn't import that just now. Check the internet and try again.");
        }
    };
    return (
        <Sheet onClose={close} testid="spotify-import">
            <div className="flex items-start">
                <div className="flex-1 min-w-0">
                    <Kicker>Import from Spotify</Kicker>
                    <div className="text-[20px] font-extrabold mt-1">Bring a playlist over</div>
                    <div className="text-[12.5px] text-[var(--txt2)] mt-[3px]">In Spotify open the playlist, tap Share, then Copy link, and paste it here. The playlist must be public. Up to the first 100 songs come across.</div>
                </div>
                <IconBtn icon={X} size={38} onClick={close} testid="spotify-import-close" />
            </div>
            <input data-testid="spotify-link-input" value={link} onChange={(e) => setLink(e.target.value)} onKeyDown={(e) => e.key === 'Enter' && run()} placeholder="https://open.spotify.com/playlist/…" autoCapitalize="off" autoCorrect="off" inputMode="url" disabled={busy}
                className="mt-4 h-[46px] rounded-[12px] bg-[#10162C] border border-white/15 px-4 text-[16px] font-semibold text-white outline-none focus:border-[var(--brand)] placeholder:text-[var(--txt3)] placeholder:font-medium" />
            {error ? <div data-testid="spotify-import-error" className="text-[13px] font-semibold text-[#FF9B9B] mt-3">{error}</div> : null}
            <div className="flex items-center gap-3 mt-4 min-h-[38px]">
                {busy ? <><Spinner size={22} /><div data-testid="spotify-import-busy" className="text-[13px] text-[var(--txt2)]">Reading the playlist and finding each song. This can take up to 20 seconds.</div></>
                    : <Pill label="Import playlist" icon={Download} violet testid="spotify-import-submit" onClick={run} />}
            </div>
        </Sheet>
    );
}

export function AccountPanel() {
    const open = useT((s) => s.account);
    const user = useT((s) => s.user);
    if (!open) return null;
    return (
        <Sheet onClose={() => set({ account: false })} testid="account-panel">
            <Kicker>Account</Kicker>
            <div className="text-[22px] font-extrabold mt-1">Signed in as {user}</div>
            <div className="text-[13px] text-[var(--txt2)] mt-1 mb-4">Your liked songs and playlists are saved on this phone.</div>
            <Pill label="Sign Out" icon={LogOut} testid="account-sign-out" onClick={() => { set({ account: false }); signOut(); }} />
        </Sheet>
    );
}

export function Toast() {
    const msg = useT((s) => s.toast);
    if (!msg) return null;
    return (
        <div className="fixed left-6 right-6 z-[60] flex justify-center pointer-events-none" style={{ bottom: 'calc(env(safe-area-inset-bottom) + 140px)' }}>
            <div data-testid="tunes-toast" className="rounded-full bg-[#232A52] px-[18px] py-[10px] text-[13px] font-semibold text-center tn-fade">{msg}</div>
        </div>
    );
}

/** Shown when iPhone wants one tap on the video before it allows sound. */
export function TapToStart() {
    const need = useT((s) => s.needTap);
    if (!need) return null;
    return (
        <div className="fixed inset-0 z-[80] tn-fade flex flex-col items-center justify-end pb-[16vh]" style={{ background: 'rgba(3,5,12,.85)' }} data-testid="tap-to-start">
            <div className="text-[18px] font-bold text-center px-8">Tap the video once to start the music</div>
            <div className="text-[13px] text-[var(--txt2)] mt-2 text-center px-8">Your iPhone or iPad asks for this the first time. After that, songs play on their own.</div>
            <Press onClick={() => set({ needTap: false })} testid="tap-to-start-close" className="mt-5 text-[13px] font-bold text-[var(--brand)]">Close</Press>
        </div>
    );
}
