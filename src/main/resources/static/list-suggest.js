// Fork: "Suggested for this list" under your own list (templates/fragments/list-suggest.html).
// - The page renders a skeleton; the row is fetched from its data-src (/list/{id}/suggestions) once it comes within
//   600px of the viewport, so the list page never waits on TMDB. Nothing to show, or any error: the skeleton goes.
// - The row's "More" opens the suggestions as a grid in place, like Discover's row "More" opening its grid (user
//   2026-12-07): Discover's tiles and "Load more", from /list/{id}/suggestions?view=grid. "Load more" appends the next
//   batch, sending every title the grid shows (and the ones you said "Not interested" to) in `skip`, so nothing
//   repeats. Opening it replaces the URL (?suggest=all; "One Back leaves the page"), so a reload, or Back from a title
//   page, opens the grid again, with the batches you had loaded and your scroll position, like Discover's grid.
//   "Start over" forgets what was shown and hidden.
// - "+ Add" posts in place (X-Requested-With: fetch, JSON answer): the tile turns "Added" and stays where it is, a
//   toast confirms, and the list above (#listRegion: grid, ranks, progress, tabs) is fetched again and swapped in,
//   with the new title's poster flashed. No JS or any error: the plain form post adds it and comes back to the list.
// - "Not interested" takes the tile out and keeps it out of this list's suggestions for the session (sessionStorage).
// - Seen / Watchlist on a suggestion are tile-actions.js's. Their `tile:changed` event is stopped here, so the list's
//   "You've seen 9 of 25" (list-tick.js) only counts titles that are in the list (an added one is).
(() => {
    const placeholder = document.querySelector('.list-suggest.is-pending[data-src]');
    if (!placeholder) return;
    if (!window.fetch || !window.DOMParser || !window.URLSearchParams) {
        placeholder.remove();
        return;
    }

    const src = placeholder.dataset.src;
    const HIDDEN_KEY = `ratelog.listSuggest.hidden.${placeholder.dataset.listId}`;
    const GRID_KEY = `ratelog.listSuggest.grid.${placeholder.dataset.listId}`;
    const GRID_PARAM = 'suggest';
    const GRID_VALUE = 'all';
    const MAX_SKIP = 200;
    /** The server's MAX_PAGE: ten batches, the most a return to the grid asks for at once. */
    const MAX_RESTORE = 200;
    const MAX_AGE_MS = 6 * 60 * 60 * 1000;
    const reducedMotion = () => window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    const refreshIcons = () => { if (window.lucide) window.lucide.createIcons(); };
    const toast = (text) => { if (text && window.ratelogToast) window.ratelogToast(text); };

    let section = placeholder;
    /** Keys (`m862`) shown during this visit, oldest first. */
    let shown = [];
    let listRefresh = Promise.resolve();

    // --- "Not interested", kept for the session (storage can be missing or full: then only this visit forgets) ---

    function readHidden() {
        try {
            const value = JSON.parse(sessionStorage.getItem(HIDDEN_KEY) || '[]');
            return Array.isArray(value) ? value.filter((key) => typeof key === 'string') : [];
        } catch (error) {
            return [];
        }
    }

    function writeHidden(keys) {
        try {
            if (keys.length) sessionStorage.setItem(HIDDEN_KEY, JSON.stringify(keys.slice(-MAX_SKIP)));
            else sessionStorage.removeItem(HIDDEN_KEY);
        } catch (error) { /* storage unavailable */ }
    }

    // --- Fetching the row or the grid ---

    const isGrid = () => section.hasAttribute('data-suggest-grid');

    /** The row, or with `grid` the grid's batch; `includeShown` skips what is on screen ("Load more"). */
    async function fetchRow(includeShown, grid, limit) {
        const url = new URL(src, window.location.href);
        const skip = [...new Set([...readHidden(), ...(includeShown ? shown : [])])].slice(-MAX_SKIP);
        if (skip.length) url.searchParams.set('skip', skip.join('.'));
        if (grid) url.searchParams.set('view', 'grid');
        if (grid && limit) url.searchParams.set('limit', String(limit));
        const response = await fetch(url, { credentials: 'same-origin', headers: { Accept: 'text/html' } });
        const landed = new URL(response.url, window.location.href);
        if (!response.ok || landed.pathname === '/login') throw new Error('row failed');
        // Nothing to show (or not your list): no [data-list-suggest] in the answer.
        return new DOMParser().parseFromString(await response.text(), 'text/html').querySelector('[data-list-suggest]');
    }

    function remember(root) {
        root.querySelectorAll('[data-suggest-key]').forEach((tile) => {
            const key = tile.dataset.suggestKey;
            if (key && !shown.includes(key)) shown.push(key);
        });
        if (shown.length > MAX_SKIP) shown = shown.slice(-MAX_SKIP);
    }

    function updateArrows() {
        const row = section.querySelector('.home-row');
        const track = section.querySelector('[data-suggest-track]');
        const prev = section.querySelector('[data-row-prev]');
        const next = section.querySelector('[data-row-next]');
        if (!row || !track || !prev || !next) return;
        const max = track.scrollWidth - track.clientWidth;
        row.classList.toggle('is-scrollable', max > 4);
        prev.disabled = track.scrollLeft <= 4;
        next.disabled = track.scrollLeft >= max - 4;
    }

    function setupRow() {
        const track = section.querySelector('[data-suggest-track]');
        if (!track) return;
        const page = (direction) => {
            track.scrollBy({ left: direction * Math.max(track.clientWidth * 0.85, 160), behavior: reducedMotion() ? 'auto' : 'smooth' });
        };
        section.querySelector('[data-row-prev]')?.addEventListener('click', () => page(-1));
        section.querySelector('[data-row-next]')?.addEventListener('click', () => page(1));
        track.addEventListener('scroll', updateArrows, { passive: true });
        updateArrows();
    }
    window.addEventListener('resize', updateArrows);

    function show(fresh) {
        const next = document.importNode(fresh, true);
        section.replaceWith(next);
        section = next;
        refreshIcons();
        setupRow();
        remember(section);
        saveGrid();
    }

    /** First load: the row, or the grid when the URL says it is open (with the batches you had, when you came back). */
    async function load() {
        const restore = gridRequested() ? returnRecord() : null;
        try {
            const fresh = await fetchRow(false, gridRequested(), restore ? Math.min(restore.count, MAX_RESTORE) : 0);
            if (!fresh) {
                placeholder.remove();
                return;
            }
            show(fresh);
            if (restore) restoreScroll(restore.y);
        } catch (error) {
            placeholder.remove();
        }
    }

    /**
     * Swaps the section for a fresh one: the row's "More" opening the grid (`grid`), "Start over" (row or grid), and a
     * row or grid emptied by "Not interested" (includeShown). The button that asked keeps the focus (its new copy).
     */
    async function reload(button, includeShown, grid) {
        if (section.classList.contains('is-loading')) return;
        section.classList.add('is-loading');
        section.setAttribute('aria-busy', 'true');
        if (button) button.setAttribute('aria-busy', 'true');
        const hadFocus = button && document.activeElement === button;
        const opening = grid && !isGrid();
        try {
            const fresh = await fetchRow(includeShown, grid);
            if (!fresh) {
                section.remove();
                return;
            }
            if (!includeShown) shown = [];
            show(fresh);
            if (opening) setGridUrl(true);
            if (hadFocus) {
                const again = opening ? null : section.querySelector('[data-suggest-restart]');
                (again || section.querySelector('.list-suggest-tile a, [data-suggest-track], [data-suggest-load-more]'))
                    ?.focus({ preventScroll: true });
            }
        } catch (error) {
            section.classList.remove('is-loading');
            section.removeAttribute('aria-busy');
            if (button) button.removeAttribute('aria-busy');
            toast(section.dataset.labelError);
        }
    }

    // --- The grid: "Load more", the URL, and coming back to it ---

    /** Appends the next batch's tiles (any already shown are skipped) and swaps in its "Load more" or end. */
    async function loadMore(button) {
        if (button.getAttribute('aria-busy') === 'true') return;
        const box = section.querySelector('[data-suggest-more-box]');
        const grid = section.querySelector('[data-suggest-tiles]');
        if (!box || !grid) return;
        button.setAttribute('aria-busy', 'true');
        const label = button.querySelector('span') || button;
        const original = label.textContent;
        label.textContent = box.dataset.loading || original;
        try {
            const fresh = await fetchRow(true, true);
            if (!fresh) throw new Error('nothing');
            const have = new Set([...grid.querySelectorAll('.list-suggest-tile')].map((tile) => tile.dataset.key));
            let firstNew = null;
            fresh.querySelectorAll('[data-suggest-tiles] > .list-suggest-tile').forEach((tile) => {
                if (have.has(tile.dataset.key)) return;
                const node = document.importNode(tile, true);
                grid.appendChild(node);
                firstNew = firstNew || node;
            });
            const nextBox = fresh.querySelector('[data-suggest-more-box]');
            box.replaceChildren(...(nextBox ? [...nextBox.childNodes].map((node) => document.importNode(node, true)) : []));
            refreshIcons();
            remember(section);
            saveGrid();
            if (firstNew) firstNew.querySelector('a')?.focus({ preventScroll: true });
        } catch (error) {
            showLoadError(box);
        } finally {
            button.removeAttribute('aria-busy');
            if (button.isConnected) label.textContent = original;
        }
    }

    /** Discover's failed "Load more": the message and a Try again button in its place. */
    function showLoadError(box) {
        const message = document.createElement('p');
        message.className = 'browse-message';
        message.setAttribute('role', 'alert');
        const text = document.createElement('span');
        text.textContent = section.dataset.labelError || 'Something went wrong.';
        const retry = document.createElement('button');
        retry.type = 'button';
        retry.className = 'secondary';
        retry.setAttribute('data-suggest-load-more', '');
        retry.textContent = box.dataset.retry || 'Try again';
        message.append(text, retry);
        box.replaceChildren(message);
    }

    function gridRequested() {
        return new URL(window.location.href).searchParams.get(GRID_PARAM) === GRID_VALUE;
    }

    /** ?suggest=all on this history entry (replaced, never pushed: Back still leaves the page in one step). */
    function setGridUrl(open) {
        if (!window.history || !history.replaceState) return;
        const url = new URL(window.location.href);
        if (open === (url.searchParams.get(GRID_PARAM) === GRID_VALUE)) return;
        if (open) url.searchParams.set(GRID_PARAM, GRID_VALUE); else url.searchParams.delete(GRID_PARAM);
        const state = history.state;
        history.replaceState(Object.assign({}, state && typeof state === 'object' ? state : {}), '', url);
    }

    function readGrid() {
        try { return JSON.parse(sessionStorage.getItem(GRID_KEY) || 'null'); } catch (error) { return null; }
    }

    let restoring = false;

    /** How many tiles the open grid shows and where the page is scrolled, for coming back (per tab, like Discover). */
    function saveGrid() {
        if (restoring || !section.isConnected || !isGrid()) return;
        try {
            sessionStorage.setItem(GRID_KEY, JSON.stringify({
                count: section.querySelectorAll('.list-suggest-tile').length,
                y: Math.round(window.scrollY),
                t: Date.now(),
            }));
        } catch (error) { /* storage unavailable: the first batch only */ }
    }

    const navigationType = () => {
        try {
            const entry = performance.getEntriesByType('navigation')[0];
            if (entry && entry.type) return entry.type;
        } catch (error) { /* old browser */ }
        return 'navigate';
    };

    /** The saved grid, when this load is a return to it (Back / Forward, a reload, the title page's back link). */
    function returnRecord() {
        const returned = navigationType() !== 'navigate' || !!(window.RatelogBackNav && window.RatelogBackNav.returned);
        const record = readGrid();
        if (!returned || !record || typeof record.count !== 'number' || Date.now() - (record.t || 0) > MAX_AGE_MS) return null;
        return record;
    }

    /** Back to where you were, unless you have scrolled yourself meanwhile; posters above may still settle. */
    function restoreScroll(y) {
        if (typeof y !== 'number') return;
        let touched = false;
        const stop = () => { touched = true; };
        ['wheel', 'touchstart', 'mousedown', 'keydown'].forEach((type) =>
            window.addEventListener(type, stop, { passive: true, once: true }));
        restoring = true;
        const scroll = () => {
            if (!touched && Math.abs(window.scrollY - y) > 2) window.scrollTo({ top: y, left: 0, behavior: 'instant' });
        };
        scroll();
        [300, 900].forEach((ms) => setTimeout(scroll, ms));
        setTimeout(() => { restoring = false; saveGrid(); }, 950);
    }

    // --- "Not interested" ---

    function dismiss(button) {
        const tile = button.closest('.list-suggest-tile');
        if (!tile) return;
        const key = tile.dataset.suggestKey;
        const hidden = readHidden();
        if (key && !hidden.includes(key)) {
            hidden.push(key);
            writeHidden(hidden);
        }
        // Keep the keyboard where it was: the next tile's link, else the previous one's.
        const neighbour = tile.nextElementSibling || tile.previousElementSibling;
        const hadFocus = tile.contains(document.activeElement);
        const done = () => {
            tile.remove();
            if (hadFocus && neighbour) neighbour.querySelector('a')?.focus({ preventScroll: true });
            if (!section.querySelector('.list-suggest-tile')) reload(null, true, isGrid());
            else {
                updateArrows();
                saveGrid();
            }
        };
        if (reducedMotion()) done();
        else {
            tile.classList.add('is-leaving');
            setTimeout(done, 180);
        }
    }

    // --- "+ Add" ---

    function markAdded(tile, button) {
        tile.classList.add('is-added');
        const name = tile.querySelector('.home-tile-title, .browse-tile-title')?.textContent.trim() || '';
        const text = section.dataset.labelAdded || 'Added';
        const icon = document.createElement('i');
        icon.setAttribute('data-lucide', 'check');
        icon.setAttribute('aria-hidden', 'true');
        const label = document.createElement('span');
        label.textContent = text;
        button.replaceChildren(icon, label);
        button.setAttribute('aria-disabled', 'true');
        button.setAttribute('aria-label', name ? `${text}: ${name}` : text);
        refreshIcons();
    }

    /** Swaps the list above (grid, ranks, progress, tabs) for a fresh copy of this same view, keeping the row in place. */
    async function refreshList(itemId) {
        const region = document.getElementById('listRegion');
        if (!region) return;
        const response = await fetch(window.location.href, { credentials: 'same-origin', headers: { Accept: 'text/html' } });
        const landed = new URL(response.url, window.location.href);
        if (!response.ok || landed.pathname === '/login') throw new Error('list failed');
        const fresh = new DOMParser().parseFromString(await response.text(), 'text/html').getElementById('listRegion');
        if (!fresh) throw new Error('no list');
        const before = section.getBoundingClientRect().top;
        document.getElementById('listRegion').replaceWith(document.importNode(fresh, true));
        refreshIcons();
        // The grid may have grown a row: keep the suggestions where they were on screen.
        const shift = section.getBoundingClientRect().top - before;
        if (Math.abs(shift) > 1) window.scrollBy(0, shift);
        const item = itemId != null ? document.getElementById(`list-item-${itemId}`) : null;
        if (item) {
            item.classList.add('is-just-added');
            setTimeout(() => item.classList.remove('is-just-added'), 2000);
        }
    }

    async function add(form) {
        const tile = form.closest('.list-suggest-tile');
        const button = form.querySelector('button');
        if (!tile || !button || tile.classList.contains('is-added') || button.getAttribute('aria-busy') === 'true') return;
        button.setAttribute('aria-busy', 'true');
        let state;
        try {
            const response = await fetch(form.action, {
                method: 'POST',
                body: new URLSearchParams(new FormData(form)),
                credentials: 'same-origin',
                headers: { 'X-Requested-With': 'fetch', Accept: 'application/json' },
            });
            // Logged out (the login page) or a server error page: let the browser post it the normal way.
            if (!(response.headers.get('content-type') || '').includes('application/json')) throw new Error('not json');
            state = await response.json();
        } catch (error) {
            button.removeAttribute('aria-busy');
            form.submit();
            return;
        }
        button.removeAttribute('aria-busy');
        if (!state.ok) {
            toast(state.message);
            return;
        }
        markAdded(tile, button);
        toast(state.message);
        // One refresh at a time, in the order the titles were added.
        listRefresh = listRefresh
            .then(() => refreshList(state.itemId))
            .catch(() => window.location.reload());
    }

    // --- Events (delegated: the row is swapped on every batch) ---

    document.addEventListener('submit', (event) => {
        const form = event.target.closest && event.target.closest('form[data-suggest-add]');
        if (!form || event.defaultPrevented) return;
        event.preventDefault();
        add(form);
    });

    document.addEventListener('click', (event) => {
        const target = event.target.closest
            && event.target.closest('[data-suggest-more], [data-suggest-load-more], [data-suggest-restart], [data-suggest-dismiss]');
        if (!target || !target.closest('[data-list-suggest]')) return;
        // "More" is a link: a new tab (modified click) opens the list with the grid open.
        if (target.matches('[data-suggest-more]') && (event.button > 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey)) return;
        event.preventDefault();
        if (target.matches('[data-suggest-dismiss]')) {
            dismiss(target);
        } else if (target.matches('[data-suggest-load-more]')) {
            loadMore(target);
        } else if (target.matches('[data-suggest-restart]')) {
            writeHidden([]);
            reload(target, false, isGrid());
        } else {
            reload(target, false, true);
        }
    });

    // The list's tabs and Sort (list-filter.js) replace the URL with their own: keep the open grid in it.
    document.addEventListener('view:swapped', () => { if (section.isConnected && isGrid()) setGridUrl(true); });

    // Keep the grid's record current: the scroll position, right before a link leaves, and when the page is hidden.
    let scrollTimer = 0;
    window.addEventListener('scroll', () => {
        clearTimeout(scrollTimer);
        scrollTimer = setTimeout(saveGrid, 150);
    }, { passive: true });
    document.addEventListener('click', (event) => { if (event.target.closest && event.target.closest('a[href]')) saveGrid(); }, true);
    window.addEventListener('pagehide', saveGrid);

    // A suggestion's Seen toggle isn't a list title's (until it is added): keep it out of the list's counts.
    document.addEventListener('tile:changed', (event) => {
        const tile = event.target.closest && event.target.closest('.list-suggest-tile');
        if (tile && !tile.classList.contains('is-added')) event.stopPropagation();
    }, true);

    if (gridRequested()) {
        // The grid was open (a reload, or Back from a title): load it now, so the page can scroll back to it.
        load();
    } else if ('IntersectionObserver' in window) {
        const observer = new IntersectionObserver((entries) => {
            if (!entries.some((entry) => entry.isIntersecting)) return;
            observer.disconnect();
            load();
        }, { rootMargin: '600px 0px' });
        observer.observe(placeholder);
    } else {
        load();
    }
})();
