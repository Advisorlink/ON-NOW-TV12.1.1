import { set } from './state';

// Upright = the phone screens (on a wider canvas on tablets so they are not zoomed in). A tablet on its side = the TV box layout, drawn 1280 across.
const qs = new URLSearchParams(window.location.search);
const lo = Math.min(window.screen.width, window.screen.height);
const hi = Math.max(window.screen.width, window.screen.height);
const tablet = lo >= 600;
const land = window.matchMedia('(orientation: landscape)');

function apply(plain) {
    const tv = !plain && (qs.has('tv') ? qs.get('tv') === '1' : land.matches && tablet);
    const w = tv ? 1280 : tablet ? Math.round((land.matches ? hi : lo) / 1.45) : 0;
    const m = document.querySelector('meta[name="viewport"]');
    if (m) m.setAttribute('content', w ? `width=${w}, user-scalable=no, viewport-fit=cover` : 'width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover');
    set({ tv });
}

export function watchLayout(plain) {
    const f = () => apply(plain);
    f();
    if (land.addEventListener) land.addEventListener('change', f); else land.addListener(f);
    window.addEventListener('orientationchange', () => setTimeout(f, 250));
}
