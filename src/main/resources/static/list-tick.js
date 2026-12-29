// Fork: list pages (templates/list-detail.html, fragments/list-progress.html).
// - Seen toggles on posters (tile-actions.js) update "You've seen 9 of 25", the bar and the tab counts in place.
// - Tick-off mode (?mark=1, the grid has `is-ticking`): tapping a poster toggles Seen instead of opening the title.
//   Without JS the posters stay links and their Seen buttons are the per-poster form.
// - Cancel (tick-off bar): puts back everything changed since the mode was entered. Every render of the bar carries each
//   title's state (data-tick-snapshot); the first one is kept in sessionStorage, later ones only say what is seen now
//   (so "All seen" counts too). Titles tapped or whose Seen differs are posted to /list/{id}/tick-undo.
// Everything is delegated from `document` and looked up when used, so it keeps working after list-filter.js swaps
// the progress section and the grid in place. The mode lives in the URL (`mark=1`), which every tab link keeps.
(() => {
    function update(delta) {
        const progress = document.querySelector('[data-list-progress]');
        if (!progress || !delta) return;
        const total = Number(progress.dataset.total) || 0;
        const seen = Math.max(0, Math.min(total, (Number(progress.dataset.seen) || 0) + delta));
        progress.dataset.seen = String(seen);
        const text = (progress.dataset.text || '').replace('{seen}', seen).replace('{total}', total);
        document.querySelectorAll('[data-progress-text]').forEach((el) => { el.textContent = text; });
        // The bar sits on the header's meta line (fragments/list-header.html), outside the progress section.
        const bar = document.querySelector('[data-list-progress-bar]');
        if (bar) {
            bar.setAttribute('aria-valuenow', String(seen));
            bar.setAttribute('aria-label', text);
            const fill = bar.querySelector('span');
            if (fill) fill.style.width = `${total ? Math.floor((seen * 100) / total) : 0}%`;
        }
        const counts = {
            'list.progress.filter.seen': seen,
            'list.progress.filter.unseen': total - seen,
        };
        progress.querySelectorAll('[data-tab-count]').forEach((el) => {
            const value = counts[el.dataset.tabCount];
            if (value !== undefined) el.textContent = String(value);
        });
    }

    // ---------- Cancel ----------
    const KEY = 'ratelog.tick.';
    let session = null; // { id, before: {key: token}, was: {key: bool}, now: {key: bool}, tapped: {key: 1}, rated: {key: 1} }
    let cancelling = false;

    const bar = () => document.querySelector('.list-tick-bar');
    function save() {
        try { sessionStorage.setItem(KEY + session.id, JSON.stringify(session)); } catch (err) { /* kept in memory */ }
    }
    function forget(id) {
        session = null;
        try { sessionStorage.removeItem(KEY + id); } catch (err) { /* nothing stored */ }
    }
    // A reload, Back, or the redirect of a plain form post (a failed in-place save) stays in the same session.
    function samePlace() {
        const nav = performance.getEntriesByType('navigation')[0];
        if (nav && nav.type !== 'navigate') return true;
        if (!document.referrer) return false;
        const from = new URL(document.referrer);
        return from.pathname === location.pathname && from.searchParams.has('mark');
    }

    /** Reads the bar as last rendered: starts the session if there is none, else updates what is seen now. */
    function sync() {
        const el = bar();
        if (!el) return;
        const id = el.dataset.listId;
        if (!session || session.id !== id) {
            try { session = JSON.parse(sessionStorage.getItem(KEY + id)); } catch (err) { session = null; }
        }
        const fresh = !session;
        if (fresh) session = { id, before: {}, was: {}, now: {}, tapped: {}, rated: {} };
        (el.dataset.tickSnapshot || '').split(' ').filter(Boolean).forEach((token) => {
            const parts = token.split('|');
            const key = parts[0];
            const seen = parts[5] === '1';
            if (fresh) {
                session.before[key] = token;
                session.was[key] = seen;
            }
            session.now[key] = seen;
        });
        save();
        const cancel = el.querySelector('.list-tick-cancel');
        if (cancel) cancel.hidden = false;
    }

    // A title rated during the session (the "Rate it?" prompt) stays seen: Cancel never removes a rating.
    const changed = () => Object.keys(session.before)
        .filter((key) => session.now[key] !== session.was[key] && !session.rated[key]);

    // First load of the page. Leaving the mode (or entering it anew) starts from nothing.
    const listPath = location.pathname.match(/^\/list\/(\d+)$/);
    if (listPath && (!bar() || !samePlace())) forget(listPath[1]);
    sync();
    document.addEventListener('view:swapped', sync);
    document.addEventListener('inplace:swapped', sync);

    document.addEventListener('click', (event) => {
        const el = bar();
        if (el && event.target.closest && event.target.closest('.list-tick-done')) forget(el.dataset.listId);
    }, true);

    // A poster's forms posting (the Seen toggle): remember the title even if it ends up as it started.
    document.addEventListener('submit', (event) => {
        const stack = event.target.closest && event.target.closest('.list-grid.is-ticking [data-tile-actions]');
        if (!stack || !session) return;
        session.tapped[stack.dataset.key] = 1;
        save();
    }, true);

    const pause = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
    // A tap or "All seen" still saving would land after the undo.
    async function idle() {
        for (let i = 0; i < 150; i++) {
            if (!document.querySelector('.list-grid [aria-busy="true"], .list-tick-all[aria-busy="true"]')) return;
            await pause(100);
        }
        throw new Error('still saving');
    }

    // The question depends on the count, so it is set just before the form submits (confirm.js asks it).
    document.addEventListener('click', (event) => {
        const button = event.target.closest && event.target.closest('.list-tick-cancel button');
        if (!button || !session) return;
        const form = button.form;
        const n = changed().length;
        if (n === 0) delete form.dataset.confirm;
        else form.dataset.confirm = n === 1 ? form.dataset.confirmOne : form.dataset.confirmMany.replace('{n}', n);
    }, true);

    document.addEventListener('submit', async (event) => {
        const form = event.target.closest && event.target.closest('form.list-tick-cancel');
        // confirm.js (capture phase) cancels it when the user says no.
        if (!form || event.defaultPrevented) return;
        event.preventDefault();
        if (cancelling || !session) return;
        cancelling = true;
        const done = bar().querySelector('.list-tick-done').href;
        const id = session.id;
        try {
            await idle();
            const keys = new Set([...Object.keys(session.tapped), ...changed()]);
            const body = new URLSearchParams(new FormData(form));
            keys.forEach((key) => { if (session.before[key]) body.append('item', session.before[key]); });
            if (body.has('item')) {
                const response = await fetch(form.action, { method: 'POST', body, credentials: 'same-origin' });
                const type = response.headers.get('content-type') || '';
                if (!response.ok || !type.includes('application/json')) throw new Error('not undone');
            }
            forget(id);
            window.location.replace(done);
        } catch (err) {
            cancelling = false;
            if (window.RatelogToast) window.RatelogToast(form.dataset.failed, true);
        }
    });

    document.addEventListener('tile:changed', (event) => {
        const detail = event.detail || {};
        const stack = event.target.closest && event.target.closest('[data-tile-actions]');
        if (session && stack && detail.act === 'rate' && detail.state && detail.state.ok) {
            session.rated[stack.dataset.key] = 1;
            save();
        }
        if (session && stack && detail.act === 'seen' && detail.state && detail.state.ok && session.before[stack.dataset.key]) {
            session.now[stack.dataset.key] = detail.state.seen;
            save();
        }
        // Seen eye, or a rating from the ★ picker (rating a movie marks it seen).
        if ((detail.act === 'seen' || detail.act === 'rate') && detail.state && detail.state.ok) update(detail.state.seenDelta);
    });

    document.addEventListener('click', (event) => {
        const card = event.target.closest && event.target.closest('.list-grid.is-ticking a.list-card');
        // The owner's remove button (inside the card) keeps working; so do new-tab clicks.
        if (!card || event.target.closest('form, button')) return;
        if (event.metaKey || event.ctrlKey || event.shiftKey || event.button > 0) return;
        event.preventDefault();
        if (cancelling) return;
        const form = card.closest('.list-item')?.querySelector('form.tile-seen');
        // Upcoming titles have no Seen toggle: the Upcoming badge on the poster says why.
        if (!form) return;
        if (typeof form.requestSubmit === 'function') form.requestSubmit();
        else form.querySelector('button').click();
    });
})();
