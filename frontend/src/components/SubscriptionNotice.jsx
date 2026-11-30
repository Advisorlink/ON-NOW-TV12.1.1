import React, { useEffect, useRef, useState } from 'react';
import { useLocation } from 'react-router-dom';
import { QRCodeSVG } from 'qrcode.react';
import { ArrowLeft, Bell, CalendarClock, CalendarDays, Check, Headset, RefreshCw, X } from 'lucide-react';
import { useAuth } from '@/contexts/AuthContext';
import { isKidsApp } from '@/lib/profiles';
import { SUPPORT_URL, WARN_DAYS, daysLeft, dismissForNow, fetchExpiry, formatDate, isSnoozed, snooze } from '@/lib/subscription';
import './subscriptionNotice.css';

/** "Subscription expiring soon" pop-up, shown on Home once the account is within WARN_DAYS of expiry. */
export default function SubscriptionNotice() {
    const { pathname } = useLocation();
    const { status, sessionVerified, account } = useAuth();
    const [expiry, setExpiry] = useState(null);
    const [open, setOpen] = useState(false);
    const [view, setView] = useState('main');
    const [hideWeek, setHideWeek] = useState(false);
    const boxRef = useRef(null);
    const returnFocus = useRef(null);
    const ready = status === 'authenticated' && sessionVerified && !isKidsApp() && pathname === '/';

    useEffect(() => {
        if (!ready || expiry) return undefined;
        let alive = true;
        fetchExpiry(account).then((d) => { if (alive && d) setExpiry(d); });
        return () => { alive = false; };
    }, [ready, account, expiry]);

    useEffect(() => {
        if (!ready || !expiry || open || isSnoozed() || daysLeft(expiry) > WARN_DAYS) return undefined;
        let timer;
        const attempt = () => {
            // Wait for the splash and any other dialog (release notes, PIN) to clear first.
            if (document.querySelector('[data-testid="boot-splash"], [data-focus-trap="true"]')) { timer = setTimeout(attempt, 400); return; }
            returnFocus.current = document.activeElement;
            setOpen(true);
        };
        timer = setTimeout(attempt, 1200);
        return () => clearTimeout(timer);
    }, [ready, expiry, open]);

    const close = (days) => {
        if (days) snooze(days, expiry); else dismissForNow();
        setOpen(false);
        setView('main');
        requestAnimationFrame(() => {
            const previous = returnFocus.current;
            const target = previous?.isConnected && previous.matches('[data-focusable="true"]') ? previous : document.querySelector('[data-focusable="true"]');
            target?.focus({ preventScroll: true });
        });
    };
    const dismiss = () => close(hideWeek ? 7 : 0);

    useEffect(() => {
        if (!open) return undefined;
        boxRef.current?.querySelector(view === 'main' ? '[data-testid="expiry-renew-button"]' : '[data-testid="expiry-back-button"]')?.focus({ preventScroll: true });
        const onKey = (e) => {
            const buttons = Array.from(boxRef.current?.querySelectorAll('button') || []);
            const i = buttons.indexOf(document.activeElement);
            const move = (step) => { e.preventDefault(); e.stopPropagation(); buttons[Math.max(0, Math.min(buttons.length - 1, i + step))]?.focus({ preventScroll: true }); };
            if (e.key === 'Escape' || e.key === 'Backspace') { e.preventDefault(); e.stopPropagation(); if (view === 'main') dismiss(); else setView('main'); }
            else if (e.key === 'ArrowRight' || e.key === 'ArrowDown') move(1);
            else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') move(-1);
            else if (e.key === 'Tab') { e.preventDefault(); move(e.shiftKey ? -1 : 1); }
        };
        window.addEventListener('keydown', onKey, true);
        return () => window.removeEventListener('keydown', onKey, true);
    });

    if (!open || !ready || !expiry) return null;
    const days = daysLeft(expiry);
    const when = days === 0 ? 'today' : days === 1 ? 'in 1 day' : `in ${days} days`;

    return (
        <div className="expiry-scrim" role="dialog" aria-modal="true" aria-label="Subscription expiring soon" data-focus-trap="true" data-testid="expiry-notice">
            <div className="expiry-box" ref={boxRef}>
                <button type="button" className="expiry-close" data-testid="expiry-close-button" aria-label="Close" onClick={dismiss}><X size={18} /></button>
                {view === 'main' ? <>
                    <div className="expiry-icon"><CalendarClock size={58} strokeWidth={1.6} /></div>
                    <h2 className="expiry-title" data-testid="expiry-title">Subscription expiring soon</h2>
                    <p className="expiry-lead" data-testid="expiry-days">Your access expires <b>{when}.</b></p>
                    <p className="expiry-sub">Renew before expiry to avoid interruption.</p>
                    <div className="expiry-date" data-testid="expiry-date"><CalendarDays size={16} /> Expires on <b>{formatDate(expiry)}</b></div>
                    <div className="expiry-actions">
                        <button type="button" className="expiry-btn primary" data-testid="expiry-renew-button" onClick={() => setView('renew')}><RefreshCw size={18} /> Renew Now</button>
                        <button type="button" className="expiry-btn" data-testid="expiry-later-button" onClick={dismiss}><Bell size={18} /> Remind Me Later</button>
                        <button type="button" className="expiry-btn" data-testid="expiry-contact-button" onClick={() => setView('contact')}><Headset size={18} /> Contact Us</button>
                    </div>
                    <button type="button" className="expiry-check" data-testid="expiry-hide-week" aria-pressed={hideWeek} onClick={() => setHideWeek((v) => !v)}>
                        <span className="expiry-tick">{hideWeek && <Check size={14} strokeWidth={3} />}</span> Hide for 7 days
                    </button>
                </> : <>
                    <h2 className="expiry-title" data-testid="expiry-qr-title">{view === 'renew' ? 'Renew your subscription' : 'Contact us'}</h2>
                    <p className="expiry-sub">Scan this code with your phone camera to message us on Telegram{view === 'renew' ? ' and renew' : ''}.</p>
                    <div className="expiry-qr" data-testid="expiry-qr"><QRCodeSVG value={SUPPORT_URL} size={220} marginSize={2} /></div>
                    <div className="expiry-date"><CalendarDays size={16} /> Expires on <b>{formatDate(expiry)}</b></div>
                    <div className="expiry-actions">
                        <button type="button" className="expiry-btn" data-testid="expiry-back-button" onClick={() => setView('main')}><ArrowLeft size={18} /> Back</button>
                    </div>
                </>}
            </div>
        </div>
    );
}
