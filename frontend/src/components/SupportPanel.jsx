import React, { useEffect, useRef, useState } from 'react';
import { ArrowLeft, CalendarClock, ChevronRight, Headset, RefreshCw, Send, UserRound } from 'lucide-react';
import { QRCodeSVG } from 'qrcode.react';
import { useAuth } from '@/contexts/AuthContext';
import { getActiveProvider, getUserInfo } from '@/lib/xtream';
import { SUPPORT_URL, WARN_DAYS, daysLeft, fetchExpiry, formatDate } from '@/lib/subscription';
import './supportPanel.css';

/** Support & account panel: slides in from the right off the top menu's Support button. */
export default function SupportPanel({ onClose }) {
    const { account } = useAuth();
    const ref = useRef(null);
    const [info, setInfo] = useState(null);
    const [expiry, setExpiry] = useState(null);
    const [scan, setScan] = useState(null);
    const [closing, setClosing] = useState(false);
    useEffect(() => {
        let alive = true;
        fetchExpiry(account).then((d) => alive && setExpiry(d)).catch(() => {});
        const provider = getActiveProvider();
        if (provider) getUserInfo(provider).then((i) => alive && setInfo(i)).catch(() => {});
        return () => { alive = false; };
    }, [account]);
    const leave = () => { setClosing(true); setTimeout(onClose, 220); };
    const expiring = process.env.REACT_APP_NO_EXPIRY_NOTICE !== '1' && expiry && daysLeft(expiry) <= WARN_DAYS;
    useEffect(() => { ref.current?.querySelector('button')?.focus({ preventScroll: true }); }, [scan, expiring]);
    useEffect(() => {
        const onKey = (e) => {
            const buttons = Array.from(ref.current?.querySelectorAll('button') || []);
            const i = buttons.indexOf(document.activeElement);
            const move = (step) => { e.preventDefault(); e.stopPropagation(); buttons[Math.max(0, Math.min(buttons.length - 1, i + step))]?.focus({ preventScroll: true }); };
            if (e.key === 'Escape' || e.key === 'Backspace') { e.preventDefault(); e.stopPropagation(); if (scan) setScan(null); else leave(); }
            else if (e.key === 'ArrowRight' || e.key === 'ArrowDown') move(1);
            else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') move(-1);
            else if (e.key === 'Tab') { e.preventDefault(); move(e.shiftKey ? -1 : 1); }
        };
        window.addEventListener('keydown', onKey, true);
        return () => window.removeEventListener('keydown', onKey, true);
    });
    const days = expiry ? daysLeft(expiry) : 0;
    const status = info?.status || 'Active';
    return (
        <div className={`support-scrim${closing ? ' closing' : ''}`} data-focus-trap="true" data-testid="support-panel" role="dialog" aria-modal="true" aria-label="Support and account" onClick={(e) => e.target === e.currentTarget && leave()}>
            <aside className="support-drawer" ref={ref}>
                {scan ? <div className="support-card center" data-testid="support-scan">
                    <h3>{scan}</h3>
                    <p>Scan this code with your phone camera to open a ticket with us on Telegram.</p>
                    <div className="support-qr big"><QRCodeSVG value={SUPPORT_URL} size={240} marginSize={2} /></div>
                    <button type="button" className="expiry-btn" data-testid="support-scan-back" onClick={() => setScan(null)}><ArrowLeft size={18} /> Back</button>
                </div> : <>
                    <h2 className="support-title"><Headset size={22} /> Support &amp; account</h2>
                    <div className="support-card row" data-testid="support-account">
                        <span className="support-avatar"><UserRound size={28} /></span>
                        <div>
                            <h3>Account Status</h3>
                            <p className="support-line"><span>Status:</span><b className={`support-badge${status === 'Active' ? '' : ' bad'}`} data-testid="support-status">{status}</b></p>
                            <p className="support-line"><span>Expires:</span><b data-testid="support-expires">{expiry ? formatDate(expiry) : 'No end date'}</b></p>
                            {info?.max_connections ? <p className="support-line"><span>Connections:</span><b data-testid="support-connections">{info.max_connections}</b></p> : null}
                        </div>
                    </div>
                    {expiring && <div className="support-card warn" data-testid="support-expiring">
                        <div className="row">
                            <CalendarClock size={34} color="#FFC350" style={{ flexShrink: 0 }} />
                            <div>
                                <h3 className="amber">Your account expires {days === 0 ? 'today' : days === 1 ? 'in 1 day' : `in ${days} days`}</h3>
                                <p>Renew now to keep uninterrupted access to all your entertainment.</p>
                            </div>
                        </div>
                        <div className="support-actions">
                            <button type="button" className="expiry-btn primary" data-testid="support-renew" onClick={() => setScan('Renew your subscription')}><RefreshCw size={18} /> Renew Now</button>
                            <button type="button" className="expiry-btn" data-testid="support-contact" onClick={() => setScan('Contact us')}><Headset size={18} /> Contact Us</button>
                        </div>
                    </div>}
                    <div className="support-card">
                        <h3>Get Support / Contact Us</h3>
                        <p>Need help? Scan the code to start a ticket.</p>
                        <div className="row" style={{ alignItems: 'center', marginTop: 12 }}>
                            <button type="button" className="support-channel" data-testid="support-telegram" onClick={() => setScan('Message us on Telegram')}>
                                <span className="support-tg"><Send size={16} /></span><span style={{ flex: 1, textAlign: 'left' }}>Telegram</span><ChevronRight size={18} />
                            </button>
                            <div className="support-qr-wrap"><div className="support-qr" data-testid="support-qr"><QRCodeSVG value={SUPPORT_URL} size={118} marginSize={2} /></div><span>Scan for Support</span></div>
                        </div>
                    </div>
                </>}
            </aside>
        </div>
    );
}
