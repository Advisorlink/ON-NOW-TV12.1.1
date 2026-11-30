import { getActiveProvider, getUserInfo } from '@/lib/xtream';

export const SUPPORT_URL = 'https://t.me/Rebornclientsupportbot';
export const WARN_DAYS = 30;
const KEY_SNOOZE = 'reborn-expiry-snooze-until';
const DAY = 86400e3;

function parse(value) {
    if (value === null || value === undefined || value === '' || value === '0' || value === 0) return null;
    const n = Number(value);
    const d = Number.isFinite(n) ? new Date(n < 1e11 ? n * 1000 : n) : new Date(value);
    return Number.isNaN(d.getTime()) ? null : d;
}

/** Earliest of the provider's expiry and the account's own expiry; null when neither is set. */
export async function fetchExpiry(account) {
    const preview = new URLSearchParams(window.location.search).get('expiryPreview');
    if (preview !== null) return new Date(Date.now() + Number(preview) * DAY + 3600e3);
    const provider = getActiveProvider();
    const info = provider ? await getUserInfo(provider) : null;
    const dates = [parse(info?.exp_date), parse(account?.expires_at)].filter(Boolean);
    return dates.length ? new Date(Math.min(...dates.map((d) => d.getTime()))) : null;
}

export function daysLeft(expiry) { return Math.max(0, Math.floor((expiry.getTime() - Date.now()) / DAY)); }

let dismissed = false;
/** Remind me later: gone until the app is next opened. */
export function dismissForNow() { dismissed = true; }
export function isSnoozed() { return dismissed || Date.now() < Number(localStorage.getItem(KEY_SNOOZE) || 0); }

/** Hide the notice for `days`, but never past the day before expiry. */
export function snooze(days, expiry) {
    const until = Math.min(Date.now() + days * DAY, Math.max(Date.now() + 3600e3, expiry.getTime() - DAY));
    localStorage.setItem(KEY_SNOOZE, String(until));
}

export function formatDate(d) {
    return d.toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' });
}
