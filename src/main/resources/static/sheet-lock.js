// Fork (user, 2026-12-26: "when im on mobile and click a rating and try to scroll on rating the background behind instead
// scrolls ... check this in all places and fix"; "just stop back scrolling"): while a sheet or modal is open, the page
// behind it stays put. Loaded on every page (fragments/head.html), so it covers every overlay at once:
//   - the app's modals (`.modal.visible`: rate, add to list, Surprise me, trailers, confirmations, the avatar editor...),
//   - the ★ rating sheet on posters (`.tile-rate-backdrop`; the backdrop-less "Rate it?" prompt is left alone on purpose,
//     so the next poster can still be reached),
//   - the poster ⋯ menu sheet (`.tile-menu-backdrop`) and the phone menu sheet (`.nav-sheet-backdrop`).
// Two parts:
//   1. CSS (components.css, "Sheets lock the page"): `html:has(<open overlay>) { overflow: hidden }` on touch screens.
//   2. Here: iPhone Safari still scrolls the page when a swipe starts on something that can't scroll itself (the
//      backdrop, a sheet that fits), so a swipe there is cancelled. A swipe inside something that really scrolls (a long
//      list of lists, a tall modal, a sideways row) still scrolls it; `overscroll-behavior: contain` stops it at the ends.
//      Sliders and text boxes are never touched.
// Also `--sheet-lift`: how much of the layout viewport's bottom the browser's own toolbar covers (Safari's floating bar),
// so bottom sheets sit above it instead of under it ("the private only u see this rating is at bottom and partially
// covered"). 0 everywhere else; a keyboard-sized gap is ignored (the browser already handles focused fields).
(() => {
    const OPEN = '.modal.visible, .tile-rate-backdrop:not([hidden]), .tile-menu-backdrop:not([hidden]), .nav-sheet-backdrop:not([hidden]), .live-search:not([hidden])';
    const LIFT_MAX = 150;

    const scrollable = (el) => {
        const style = getComputedStyle(el);
        const y = /(auto|scroll)/.test(style.overflowY) && el.scrollHeight > el.clientHeight + 1;
        const x = /(auto|scroll)/.test(style.overflowX) && el.scrollWidth > el.clientWidth + 1;
        return y || x;
    };

    document.addEventListener('touchmove', (event) => {
        if (event.touches.length > 1 || !document.querySelector(OPEN)) return;
        const target = event.target instanceof Element ? event.target : null;
        if (!target || target.closest('input, textarea, select, [contenteditable="true"]')) return;
        for (let node = target; node && node !== document.body && node !== document.documentElement; node = node.parentElement) {
            if (scrollable(node)) return;
        }
        if (event.cancelable) event.preventDefault();
    }, { passive: false });

    const vv = window.visualViewport;
    if (!vv) return;
    const root = document.documentElement;
    let last = -1;
    const lift = () => {
        const gap = Math.round(window.innerHeight - vv.height - vv.offsetTop);
        const value = gap > 0 && gap <= LIFT_MAX ? gap : 0;
        if (value === last) return;
        last = value;
        root.style.setProperty('--sheet-lift', `${value}px`);
    };
    vv.addEventListener('resize', lift);
    vv.addEventListener('scroll', lift);
    lift();
})();
