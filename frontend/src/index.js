// --- Polyfills for older Android WebViews (Chrome 49-55 era) ------
// `core-js/stable` brings Promise.allSettled, Object.fromEntries,
// Array.flat/flatMap, String.matchAll, Number.isFinite, Symbol etc.
// `regenerator-runtime` is required for any transpiled async/await
// generator code that the production bundle emits when targeting
// older Chrome.  `whatwg-fetch` is a polyfill for the Fetch API on
// the truly ancient Android 4.4 WebViews that lack it natively.
// Order matters: core-js first so its Promise/Symbol overrides are
// in place before any other code runs.
import 'core-js/stable';
import 'regenerator-runtime/runtime';
import 'whatwg-fetch';

import React from "react";
import ReactDOM from "react-dom/client";
import "@/index.css";
import "@/lib/host"; // sets html.vesper-host-android / html.vesper-low-end
import App from "@/App";

// ON NOW Tunes for iPhone: /tunes is its own full-screen web app (Add to Home Screen).
const IS_TUNES = typeof window !== "undefined" && /^\/tunes(\/|$)/.test(window.location.pathname);
const TunesApp = React.lazy(() => import("@/tunes/TunesApp"));
if (IS_TUNES) {
    document.title = "On The Go Music";
    const head = document.head;
    const tag = (name, attrs) => { const el = document.createElement(name); Object.entries(attrs).forEach(([k, v]) => el.setAttribute(k, v)); head.appendChild(el); };
    head.querySelectorAll('link[rel="manifest"], link[rel="apple-touch-icon"], meta[name="theme-color"], meta[name="viewport"]').forEach((el) => el.remove());
    tag("link", { rel: "manifest", href: "/tunes-assets/manifest.json?v=1797839159" });
    tag("link", { rel: "apple-touch-icon", href: "/tunes-assets/icon-180.png?v=1797764931" });
    tag("meta", { name: "viewport", content: "width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover" });
    tag("meta", { name: "theme-color", content: "#060914" });
    tag("meta", { name: "apple-mobile-web-app-capable", content: "yes" });
    tag("meta", { name: "mobile-web-app-capable", content: "yes" });
    tag("meta", { name: "apple-mobile-web-app-status-bar-style", content: "black-translucent" });
    tag("meta", { name: "apple-mobile-web-app-title", content: "MUSIC" });
}

// ── Phone-remote keyboard bridge ─────────────────────────────────
// When any text field gains focus (search bar etc.) tell the native
// shell so the paired phone remote can pop its keyboard instantly.
// No-op in plain browsers where the OnNowTV bridge doesn't exist.
(function keyboardBridge() {
    function notify(needed) {
        try {
            if (window.OnNowTV && typeof window.OnNowTV.onKeyboardNeeded === "function") {
                window.OnNowTV.onKeyboardNeeded(!!needed);
            }
        } catch (e) { /* bridge unavailable */ }
    }
    function isTextTarget(el) {
        if (!el || !el.tagName) return false;
        const tag = el.tagName.toUpperCase();
        if (tag === "TEXTAREA") return true;
        if (el.isContentEditable) return true;
        if (tag === "INPUT") {
            const t = (el.getAttribute("type") || "text").toLowerCase();
            return !["button", "checkbox", "radio", "range", "submit", "reset", "file", "color"].includes(t);
        }
        return false;
    }
    document.addEventListener("focusin", (e) => { if (isTextTarget(e.target)) notify(true); }, true);
    document.addEventListener("focusout", (e) => {
        if (!isTextTarget(e.target)) return;
        // Small delay: focus may be moving between two text fields.
        setTimeout(() => { if (!isTextTarget(document.activeElement)) notify(false); }, 120);
    }, true);
})();

// On older Android WebViews (Chrome 52-ish) a runtime error inside
// React.render is silently swallowed and shows up at the file://
// boundary as a CORS-masked "Script error." with no stack trace.
// Wrapping the mount call in our own try/catch lets us surface
// the real error string to the diagnostic splash so the user can
// read it off the TV.
function mount() {
    const root = ReactDOM.createRoot(document.getElementById("root"));
    root.render(
        <React.StrictMode>
            {IS_TUNES ? <React.Suspense fallback={null}><TunesApp /></React.Suspense> : <App />}
        </React.StrictMode>
    );
}

try {
    mount();
} catch (e) {
    // Re-throw so the bundle-level try/catch added by the APK
    // build workflow (.github/workflows/build-apk.yml) also fires
    // and the splash diagnostic panel shows the message.
    if (typeof window !== 'undefined') window.__bundleError = e;
    throw e;
}
