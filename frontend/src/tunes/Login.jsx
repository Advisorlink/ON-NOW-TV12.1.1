import React, { useEffect, useRef, useState } from 'react';
import { LogIn, Eye, EyeOff, Share, SquarePlus, Play } from 'lucide-react';
import { login } from './api';
import { OtgLogo, Spinner } from './ui';

const isIos = () => /iphone|ipad|ipod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
const isDroid = () => /android/i.test(navigator.userAgent) && !isIos();
const A2HS_SRC = '/hub-assets/a2hs.js?v=1798014311';
/** Runs fn once the shared install helper is loaded. */
const withA2hs = (fn) => {
    if (window.A2HS) { fn(); return; }
    const sc = document.createElement('script');
    sc.src = A2HS_SRC; sc.onload = fn;
    document.head.appendChild(sc);
};
/** On Android, Music shown inside another installed app's window (opened from that app's page) is not installed itself. */
const isStandalone = () => {
    const alone = window.navigator.standalone === true || !!window.matchMedia?.('(display-mode: standalone)').matches;
    if (!alone || !isDroid()) return alone;
    let flag = '';
    try { flag = sessionStorage.getItem('a2hs-own:tunes') || ''; } catch (e) { /* private mode */ }
    if (/[?&]pwa=1/.test(window.location.search)) flag = 'm';
    if (!flag) {
        const ref = document.referrer || '';
        if (ref.startsWith(`${window.location.origin}/`) && !ref.slice(window.location.origin.length).startsWith('/tunes')) return false;
        flag = '1';
    }
    try { sessionStorage.setItem('a2hs-own:tunes', flag); } catch (e) { /* private mode */ }
    return true;
};
/** iPhone and iPad run Music from the Home Screen, the same as Movies and Live TV. */
export const needsGuide = () => (isIos() || /android/i.test(navigator.userAgent)) && !isStandalone() && !/[?&]noguide/.test(window.location.search);

const Apple = () => (isDroid() ? null : (
    <div className="flex items-center gap-[6px] text-[17px] font-semibold ml-[6px] mb-[6px]" data-testid="apple-logo">
        <svg viewBox="0 0 24 24" className="w-[26px] h-[26px]" fill="#fff"><path d="M12.152 6.896c-.948 0-2.415-1.078-3.96-1.04-2.04.027-3.91 1.183-4.961 3.014-2.117 3.675-.546 9.103 1.519 12.09 1.013 1.454 2.208 3.09 3.792 3.039 1.52-.065 2.09-.987 3.935-.987 1.831 0 2.35.987 3.96.948 1.637-.026 2.676-1.48 3.676-2.948 1.156-1.688 1.636-3.325 1.662-3.415-.039-.013-3.182-1.221-3.22-4.857-.026-3.04 2.48-4.494 2.597-4.559-1.429-2.09-3.623-2.324-4.39-2.376-2-.156-3.675 1.09-4.61 1.09zM15.53 3.83c.843-1.012 1.4-2.427 1.245-3.83-1.207.052-2.662.805-3.532 1.818-.78.896-1.454 2.338-1.273 3.714 1.338.104 2.715-.688 3.559-1.701" /></svg>
        Apple
    </div>
));

export function Guide() {
    const steps = [[Share, 'Tap the Share button'], [SquarePlus, 'Choose "Add to Home Screen"'], [Play, 'Tap Add, then open Music']];
    const root = useRef(null);
    useEffect(() => {
        // The same "where is the Share button" help as Movies and Live TV.
        withA2hs(() => root.current && window.A2HS.enhance(root.current, [...root.current.querySelectorAll('[data-step]')]));
    }, []);
    return (
        <div ref={root} className="h-full flex flex-col justify-center px-[26px]" data-testid="ios-install-guide">
            <Apple />
            <OtgLogo width={230} />
            <div className="text-[30px] font-extrabold tracking-[-.9px] leading-[1.15] mt-[18px]">Add it to your Home Screen</div>
            <div className="text-[14px] font-normal leading-normal text-[var(--txt2)] mt-2 mb-[22px]">On The Go Music runs as an app on your iPhone or iPad. Apple needs you to add it yourself; it takes three taps in Safari.</div>
            {steps.map(([Icon, text], i) => (
                <div key={text} className="flex items-center gap-3 mb-3 text-[15px] font-semibold" data-step data-testid={`install-step-${i + 1}`}>
                    <span className="w-11 h-11 shrink-0 rounded-full bg-white/[.08] flex items-center justify-center"><Icon className="w-[22px] h-[22px] text-[var(--brand)]" /></span><span data-a2hs>{text}</span>
                </div>
            ))}
        </div>
    );
}

export function Login({ onDone }) {
    const [u, setU] = useState('');
    const [p, setP] = useState('');
    const [show, setShow] = useState(false);
    const [err, setErr] = useState('');
    const [busy, setBusy] = useState(false);
    const box = useRef(null);
    useEffect(() => { if (isDroid()) withA2hs(() => box.current && window.A2HS.offer(box.current)); }, []);
    const submit = async (e) => {
        e.preventDefault();
        if (!u.trim() || !p) { setErr('Enter your username and password'); return; }
        setBusy(true); setErr('');
        try { onDone(await login(u.trim(), p)); } catch (x) { setErr(x.message); setBusy(false); }
    };
    const field = 'w-full h-[52px] rounded-[14px] bg-white/[.06] border border-white/15 px-4 text-[16px] font-medium text-white outline-none focus:border-[var(--brand)] placeholder:text-[var(--txt3)]';
    return (
        <div className="tn-scroll" data-testid="login-screen">
            <div ref={box} className="min-h-full flex flex-col justify-center px-[26px] py-10 max-w-[520px]">
                <Apple />
                <OtgLogo width={230} />
                <div className="text-[30px] font-extrabold tracking-[-.9px] mt-[18px] leading-tight">Sign in to listen</div>
                <div className="text-[14px] font-normal text-[var(--txt2)] mt-2">Use the same username and password as ON NOW TV V2.</div>
                <form onSubmit={submit} className="mt-[22px] flex flex-col gap-3">
                    <input data-testid="login-username" className={field} placeholder="Username" autoCapitalize="none" autoCorrect="off" autoComplete="username" value={u} onChange={(e) => setU(e.target.value)} />
                    <div className="relative">
                        <input data-testid="login-password" className={`${field} pr-12`} placeholder="Password" type={show ? 'text' : 'password'} autoComplete="current-password" value={p} onChange={(e) => setP(e.target.value)} />
                        <button type="button" data-testid="login-show-password" onClick={() => setShow(!show)} className="absolute right-3 top-1/2 -translate-y-1/2 p-1">{show ? <EyeOff className="w-5 h-5 text-[var(--txt2)]" /> : <Eye className="w-5 h-5 text-[var(--txt2)]" />}</button>
                    </div>
                    <button type="submit" data-testid="login-submit" disabled={busy} className="tn-press h-[52px] rounded-full mt-[6px] flex items-center justify-center gap-2 text-[16px] font-bold text-white" style={{ background: 'linear-gradient(180deg,#48BBFA,#1B7FD0)' }}>
                        {busy ? <Spinner size={20} /> : <><LogIn className="w-5 h-5" /> Sign in</>}
                    </button>
                    <div data-testid="login-error" role="alert" className="min-h-[20px] text-[13px] font-semibold text-[#FFB4C0]">{err}</div>
                </form>
            </div>
        </div>
    );
}
