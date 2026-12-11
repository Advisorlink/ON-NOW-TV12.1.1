import React, { useState } from 'react';
import { LogIn, Eye, EyeOff, Share } from 'lucide-react';
import { login } from './api';
import { Logo, Spinner } from './ui';

export const isStandalone = () => window.navigator.standalone === true || window.matchMedia?.('(display-mode: standalone)').matches;
const isIos = () => /iphone|ipad|ipod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);

export function InstallHint() {
    if (isStandalone() || !isIos()) return null;
    return (
        <div data-testid="install-hint" className="mx-4 mt-4 rounded-[14px] px-4 py-3 bg-[#10162C] border border-[rgba(159,227,250,.35)] text-[13px] leading-snug">
            <div className="font-bold mb-1">Put Tunes on your Home Screen</div>
            <div className="text-[var(--txt2)]">Tap <Share className="inline w-4 h-4 -mt-1 text-[var(--brand)]" /> Share at the bottom of Safari, then <b className="text-white">Add to Home Screen</b>. It then opens full screen like an app.</div>
        </div>
    );
}

export function Login({ onDone }) {
    const [u, setU] = useState('');
    const [p, setP] = useState('');
    const [show, setShow] = useState(false);
    const [err, setErr] = useState('');
    const [busy, setBusy] = useState(false);
    const submit = async (e) => {
        e.preventDefault();
        if (!u.trim() || !p) { setErr('Enter your username and password'); return; }
        setBusy(true); setErr('');
        try { onDone(await login(u.trim(), p)); } catch (x) { setErr(x.message); setBusy(false); }
    };
    const field = 'w-full h-[52px] rounded-[14px] bg-[#10162C] border border-white/15 px-4 text-[16px] font-semibold text-white outline-none focus:border-[var(--brand)] placeholder:text-[var(--txt3)] placeholder:font-medium';
    return (
        <div className="tn-scroll" data-testid="login-screen">
            <div className="min-h-full flex flex-col justify-center px-6 py-10 max-w-[440px] mx-auto">
                <Logo />
                <div className="text-[30px] font-extrabold tracking-[-1px] mt-8 leading-tight">Sign in to listen</div>
                <div className="text-[14px] text-[var(--txt2)] mt-2">Use the same username and password as your ON NOW TV box.</div>
                <form onSubmit={submit} className="mt-7 flex flex-col gap-3">
                    <input data-testid="login-username" className={field} placeholder="Username" autoCapitalize="none" autoCorrect="off" autoComplete="username" value={u} onChange={(e) => setU(e.target.value)} />
                    <div className="relative">
                        <input data-testid="login-password" className={`${field} pr-12`} placeholder="Password" type={show ? 'text' : 'password'} autoComplete="current-password" value={p} onChange={(e) => setP(e.target.value)} />
                        <button type="button" data-testid="login-show-password" onClick={() => setShow(!show)} className="absolute right-3 top-1/2 -translate-y-1/2 p-1">{show ? <EyeOff className="w-5 h-5 text-[var(--txt2)]" /> : <Eye className="w-5 h-5 text-[var(--txt2)]" />}</button>
                    </div>
                    {err ? <div data-testid="login-error" className="text-[13px] font-semibold text-[#FF8FA3]">{err}</div> : null}
                    <button type="submit" data-testid="login-submit" disabled={busy} className="tn-press h-[52px] rounded-full mt-2 flex items-center justify-center gap-2 text-[15px] font-bold text-[var(--ink)]" style={{ background: 'linear-gradient(180deg,#fff,var(--brand-hi))' }}>
                        {busy ? <Spinner size={20} /> : <><LogIn className="w-5 h-5" /> Sign in</>}
                    </button>
                </form>
                <div className="-mx-4"><InstallHint /></div>
            </div>
        </div>
    );
}
