import { get, set, nav, watch } from './state';
import { cancelAsk } from './mix';

// The browser's Back button closes whatever is open in the app instead of leaving it.
function patch(s) {
    if (s.needTap) return { needTap: false };
    if (s.pick) return { pick: null };
    if (s.newList) return { newList: false };
    if (s.account) return { account: false };
    if (s.importOpen) return { importOpen: false };
    if (s.mixScreen) return { mixScreen: '' };
    if (s.dj) return { dj: false };
    if (s.nowOpen) return { nowOpen: false };
    return null;
}
const deep = (s) => s.mixAsk || !!patch(s) || s.stack.length > 1 || s.stack[0].id !== 'home';

function goBack() {
    const s = get();
    if (s.mixAsk) { cancelAsk(); return; }
    const p = patch(s);
    if (p) set(p);
    else if (s.stack.length > 1) nav.back();
    else nav.tab('home');
}

let armed = false;
const arm = () => { if (!armed && deep(get())) { try { window.history.pushState({ tunes: 1 }, ''); armed = true; } catch { /* not allowed */ } } };

export function watchBack() {
    const pop = () => { if (!armed) return; armed = false; if (deep(get())) goBack(); arm(); };
    window.addEventListener('popstate', pop);
    const off = watch(arm);
    return () => { window.removeEventListener('popstate', pop); off(); };
}
