import React, { useRef } from 'react';
import { Music2 } from 'lucide-react';

/** Tap = onClick, hold (or long-press) = onLong. */
export function Press({ onClick, onLong, className = '', style, testid, children }) {
    const timer = useRef(null);
    const fired = useRef(false);
    const at = useRef(null);
    const clear = () => { clearTimeout(timer.current); timer.current = null; };
    return (
        <div
            role="button"
            data-testid={testid}
            className={`tn-press ${className}`}
            style={style}
            onPointerDown={(e) => {
                fired.current = false;
                at.current = [e.clientX, e.clientY];
                if (onLong) timer.current = setTimeout(() => { fired.current = true; navigator.vibrate?.(15); onLong(); }, 520);
            }}
            onPointerMove={(e) => { if (timer.current && at.current && Math.hypot(e.clientX - at.current[0], e.clientY - at.current[1]) > 10) clear(); }}
            onPointerUp={clear}
            onPointerCancel={clear}
            onPointerLeave={clear}
            onContextMenu={(e) => e.preventDefault()}
            onClick={() => { if (fired.current) { fired.current = false; return; } onClick?.(); }}
        >
            {children}
        </div>
    );
}

export function Cover({ src, size, round, radius = 10, className = '', style }) {
    return (
        <div className={`relative shrink-0 overflow-hidden flex items-center justify-center bg-[var(--elev)] ${className}`} style={{ width: size, height: size, borderRadius: round ? '50%' : radius, ...style }}>
            <Music2 className="absolute w-[30%] h-[30%] text-white/10" />
            {src ? <img src={src} alt="" loading="lazy" draggable={false} className="absolute inset-0 w-full h-full object-cover" /> : null}
        </div>
    );
}

export const Kicker = ({ children, className = '', color = 'var(--brand)' }) => (
    <div className={`tn-mono text-[9.5px] tracking-[2.4px] ${className}`} style={{ color }}>{children}</div>
);

export function IconBtn({ icon: Icon, onClick, size = 44, filled, tint, testid, className = '' }) {
    return (
        <Press onClick={onClick} testid={testid} className={`rounded-full flex items-center justify-center shrink-0 ${filled ? 'bg-[var(--brand-hi)]' : 'bg-white/[.07] border border-white/10'} ${className}`} style={{ width: size, height: size }}>
            <Icon style={{ width: size * 0.42, height: size * 0.42, color: filled ? 'var(--ink)' : tint || '#fff' }} strokeWidth={2.2} fill={filled ? 'var(--ink)' : 'none'} />
        </Press>
    );
}

export function Pill({ label, icon: Icon, primary, violet, onClick, testid }) {
    const bg = violet ? 'linear-gradient(90deg,#0F9D4F,#34E07A)' : primary ? 'linear-gradient(180deg,#fff,var(--brand-hi))' : 'rgba(21,26,46,.82)';
    return (
        <Press onClick={onClick} testid={testid} className={`h-[38px] px-[18px] rounded-full flex items-center gap-2 ${primary || violet ? '' : 'border border-white/20'}`} style={{ background: bg }}>
            {Icon ? <Icon className="w-4 h-4" style={{ color: primary ? 'var(--ink)' : '#fff' }} fill={primary ? 'var(--ink)' : 'none'} /> : null}
            <span className="text-[13px] font-bold" style={{ color: primary ? 'var(--ink)' : '#fff' }}>{label}</span>
        </Press>
    );
}

export function Chip({ label, on, icon: Icon, onClick, testid }) {
    return (
        <Press onClick={onClick} testid={testid} className={`h-9 px-[14px] rounded-full flex items-center gap-[7px] shrink-0 ${on ? 'bg-[var(--brand-hi)]' : 'bg-white/[.07] border border-white/[.14]'}`}>
            {Icon ? <Icon className="w-[14px] h-[14px]" style={{ color: on ? 'var(--ink)' : '#fff' }} /> : null}
            <span className="text-[12.5px] font-bold whitespace-nowrap" style={{ color: on ? 'var(--ink)' : '#fff' }}>{label}</span>
        </Press>
    );
}

export const EqBars = ({ playing, size = 14 }) => (
    <div className={`tn-eq flex items-end ${playing ? '' : 'paused'}`} style={{ height: size, width: size + 2 }}><span /><span /><span /></div>
);

export const Spinner = ({ size = 28 }) => (
    <div className="rounded-full border-2 border-white/15 border-t-[var(--brand)]" style={{ width: size, height: size, animation: 'tnSpin .8s linear infinite' }} />
);

/** The On The Go mark shown on phones and upright tablets. */
export const OtgLogo = ({ width }) => <img src="/tunes-assets/otg.png?v=g1" alt="On The Go. Powered by On Now TV" data-testid="on-the-go-logo" draggable={false} style={{ width, height: width * 0.69, objectFit: 'contain', objectPosition: 'left', display: 'block' }} />;
/** Sideways on a tablet: the ON NOW TV V2.1 mark with the app's name beside it, as on the box. */
export function TvLogo({ big }) {
    const w = big ? 146 : 96;
    return (
        <div className="flex items-center" data-testid="app-logo">
            <img src="/tunes-assets/v21.png?v=g1" alt="ON NOW TV V2.1" draggable={false} style={{ width: w, height: w / 2, objectFit: 'contain' }} />
            <span className="font-extrabold tracking-[-.6px]" style={{ fontSize: big ? 24 : 16, marginLeft: big ? 4 : 2 }}>Music</span>
        </div>
    );
}

export function Logo() {
    const bars = [0.42, 0.78, 1, 0.66, 0.36];
    return (
        <div className="flex items-center gap-[9px]" data-testid="tunes-logo">
            <div className="flex items-center gap-[2px] h-[22px]">
                {bars.map((f, i) => <div key={i} className="w-[2px] rounded-full" style={{ height: `${f * 100}%`, background: 'linear-gradient(180deg,var(--brand),var(--violet))' }} />)}
            </div>
            <div className="leading-none">
                <div className="tn-mono text-[8.5px] tracking-[2px]">ON NOW</div>
                <div className="text-[23px] font-extrabold tracking-[-1px]" style={{ background: 'linear-gradient(180deg,#fff,#B9B4FF)', WebkitBackgroundClip: 'text', color: 'transparent' }}>TUNES</div>
            </div>
        </div>
    );
}

export function Loaded({ load, children }) {
    if (load.error) return (
        <div className="px-6 py-10 text-center">
            <div className="text-[16px] font-semibold text-[var(--txt2)] mb-3">Couldn't load this right now</div>
            <Pill label="Try again" onClick={load.retry} testid="retry-button" />
        </div>
    );
    if (load.value === undefined) return <div className="flex justify-center py-12"><Spinner /></div>;
    return children;
}

export const mmss = (s) => { s = Math.max(0, Math.floor(s)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };
