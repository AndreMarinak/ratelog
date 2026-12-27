// Fork (2026-12-27, user: "I'd imagine we can't have a thing that shows search results as I type letters right?" ...
// "wouldn't we hit our limits?"): the header search shows a small dropdown of live results while you type (top titles
// and people from GET /search/suggest, SearchSuggestionsController). Enter still opens the full results page (/?q=).
// Kept cheap (docs/decisions/home-and-discover.md "Live search while typing"):
//   - it asks only after 300 ms without typing, and from 2 characters;
//   - a newer question cancels the one still running (AbortController), and an answer is only shown while the box still
//     holds the text it was for, so a slow, stale answer never replaces a newer one;
//   - answers are remembered on the page (and cached by the server and the browser), so backspacing costs nothing;
//   - "busy" (TMDB's budget in use) or any failure keeps what the dropdown already shows.
// Combobox pattern: the box is role=combobox, the dropdown a listbox of links (role=option); arrows + Enter pick one,
// Escape or a tap outside (window.Taps' ratelog:tap, modal.js) closes it. On phones it spans the screen under the
// header, stops above the keyboard (visualViewport) and locks the page behind (sheet-lock.js lists it).
(function () {
  const input = document.getElementById('navSearchInput');
  const list = document.getElementById('navSearchList');
  if (!input || !list || !window.fetch || !window.AbortController) return;
  const form = input.form;

  const DELAY = 300;
  const MIN = 2;
  const MEMO_MAX = 40;
  const phone = window.matchMedia('(max-width: 900px)');
  const labels = {
    movie: list.dataset.labelMovie || 'Movie',
    tv: list.dataset.labelTv || 'TV',
    person: list.dataset.labelPerson || 'Person',
  };
  const icons = { movie: 'film', tv: 'tv', person: 'user' };

  const memo = new Map();
  let timer = 0;
  let pending = null;
  let active = -1;

  const current = () => input.value.trim().replace(/\s+/g, ' ');
  const keyOf = (q) => q.toLowerCase();
  const options = () => Array.from(list.querySelectorAll('[role="option"]'));
  const isOpen = () => !list.hidden;

  function remember(key, items) {
    memo.delete(key);
    memo.set(key, items);
    if (memo.size > MEMO_MAX) memo.delete(memo.keys().next().value);
  }

  function place() {
    const rect = form.getBoundingClientRect();
    const vv = window.visualViewport;
    let bottom = vv ? vv.offsetTop + vv.height : window.innerHeight;
    // Phones: stop above the bottom tabs too (with the keyboard up they sit behind it, and the keyboard wins).
    const tabs = phone.matches ? document.querySelector('.bottom-nav') : null;
    if (tabs) {
      const r = tabs.getBoundingClientRect();
      if (r.height && r.top > rect.bottom) bottom = Math.min(bottom, r.top);
    }
    const room = Math.max(140, Math.floor(bottom - rect.bottom - 16));
    list.style.setProperty('--ls-max', room + 'px');
    if (phone.matches) {
      const width = document.documentElement.clientWidth;
      list.style.setProperty('--ls-left', Math.round(8 - rect.left) + 'px');
      list.style.setProperty('--ls-width', Math.round(width - 16) + 'px');
    }
  }

  function open() {
    if (!isOpen()) {
      list.hidden = false;
      input.setAttribute('aria-expanded', 'true');
    }
    place();
  }

  function close() {
    clearTimeout(timer);
    if (pending) pending.abort();
    pending = null;
    setActive(-1);
    if (!isOpen()) return;
    list.hidden = true;
    input.setAttribute('aria-expanded', 'false');
  }

  function setActive(index) {
    const all = options();
    active = index >= 0 && index < all.length ? index : -1;
    all.forEach((el, i) => {
      const on = i === active;
      el.classList.toggle('is-active', on);
      el.setAttribute('aria-selected', on ? 'true' : 'false');
    });
    if (active >= 0) {
      input.setAttribute('aria-activedescendant', all[active].id);
      all[active].scrollIntoView({ block: 'nearest' });
    } else {
      input.removeAttribute('aria-activedescendant');
    }
  }

  function el(tag, cls, text) {
    const node = document.createElement(tag);
    if (cls) node.className = cls;
    if (text != null) node.textContent = text;
    return node;
  }

  function allResultsHref() {
    const params = new URLSearchParams();
    new FormData(form).forEach((value, name) => { if (typeof value === 'string' && value) params.append(name, value); });
    return '/?' + params.toString();
  }

  function render(items, q) {
    list.replaceChildren();
    items.forEach((item, i) => {
      const a = el('a', 'live-search-item');
      a.id = 'navSearchOpt' + i;
      a.href = item.href;
      a.setAttribute('role', 'option');
      a.setAttribute('aria-selected', 'false');
      a.dataset.type = item.type;
      const thumb = el('span', 'live-search-thumb' + (item.type === 'person' ? ' is-round' : ''));
      if (item.image) {
        const img = el('img');
        img.src = item.image;
        img.alt = '';
        img.loading = 'lazy';
        img.decoding = 'async';
        thumb.appendChild(img);
      } else {
        const icon = el('i');
        icon.setAttribute('data-lucide', icons[item.type] || 'film');
        icon.setAttribute('aria-hidden', 'true');
        thumb.appendChild(icon);
      }
      const text = el('span', 'live-search-text');
      text.appendChild(el('span', 'live-search-title', item.title));
      const meta = el('span', 'live-search-meta');
      meta.appendChild(el('span', 'live-search-type', labels[item.type] || ''));
      const extra = item.type === 'person' ? item.detail : item.year;
      if (extra) meta.appendChild(el('span', 'live-search-extra', String(extra)));
      text.appendChild(meta);
      a.append(thumb, text);
      list.appendChild(a);
    });
    if (!items.length) list.appendChild(el('p', 'live-search-empty', list.dataset.labelEmpty || 'No matches'));
    const all = el('a', 'live-search-item live-search-all');
    all.id = 'navSearchOptAll';
    all.href = allResultsHref();
    all.setAttribute('role', 'option');
    all.setAttribute('aria-selected', 'false');
    const icon = el('i');
    icon.setAttribute('data-lucide', 'search');
    icon.setAttribute('aria-hidden', 'true');
    all.append(el('span', 'live-search-thumb is-icon'), el('span', 'live-search-title',
      (list.dataset.labelAll || 'All results for “{0}”').replace('{0}', q)));
    all.firstChild.appendChild(icon);
    list.appendChild(all);
    if (window.lucide) window.lucide.createIcons();
    active = -1;
    input.removeAttribute('aria-activedescendant');
    open();
    list.scrollTop = 0;
  }

  function ask(q) {
    const key = keyOf(q);
    if (memo.has(key)) {
      render(memo.get(key), q);
      return;
    }
    if (pending) pending.abort();
    const ctrl = new AbortController();
    pending = ctrl;
    fetch('/search/suggest?q=' + encodeURIComponent(q), {
      signal: ctrl.signal,
      credentials: 'same-origin',
      headers: { Accept: 'application/json' },
    })
      .then((res) => {
        const json = (res.headers.get('Content-Type') || '').indexOf('application/json') >= 0;
        return res.ok && !res.redirected && json ? res.json() : null;
      })
      .then((data) => {
        if (pending === ctrl) pending = null;
        if (!data || data.busy || !Array.isArray(data.items)) return; // keep what is shown
        remember(key, data.items);
        // Only while the box still says what this answer is for: a stale answer never replaces a newer one.
        if (keyOf(current()) === key && (document.activeElement === input || isOpen())) render(data.items, q);
      })
      .catch(() => { if (pending === ctrl) pending = null; });
  }

  input.addEventListener('input', () => {
    clearTimeout(timer);
    const q = current();
    if (q.length < MIN) {
      close();
      return;
    }
    const key = keyOf(q);
    if (memo.has(key)) {
      if (pending) pending.abort();
      pending = null;
      render(memo.get(key), q);
      return;
    }
    timer = setTimeout(() => ask(q), DELAY);
  });

  input.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      if (!isOpen()) {
        const q = current();
        if (q.length >= MIN && memo.has(keyOf(q))) render(memo.get(keyOf(q)), q);
        else return;
      }
      e.preventDefault();
      const count = options().length;
      if (!count) return;
      const step = e.key === 'ArrowDown' ? 1 : -1;
      setActive(active < 0 ? (step > 0 ? 0 : count - 1) : (active + step + count) % count);
    } else if (e.key === 'Enter' && isOpen() && active >= 0) {
      const target = options()[active];
      if (target) {
        e.preventDefault();
        target.click();
      }
    } else if (e.key === 'Escape' && isOpen()) {
      e.stopPropagation();
      close();
    }
  });

  // Enter without a picked row: the form submits to the full results page as always; close so nothing lingers.
  form.addEventListener('submit', () => close());

  // A tap or click anywhere outside the box and its dropdown (iPhone included: modal.js turns taps into ratelog:tap).
  document.addEventListener('ratelog:tap', (e) => {
    const target = e.detail && e.detail.target;
    if (isOpen() && target instanceof Node && !form.contains(target)) close();
  });

  // Tabbing away closes it; a tap on a row (relatedTarget = the row, or null on an iPhone) does not.
  form.addEventListener('focusout', (e) => {
    if (e.relatedTarget && !form.contains(e.relatedTarget)) close();
  });

  const clear = form.querySelector('.nav-search-clear');
  if (clear) clear.addEventListener('click', () => close());

  const replace = () => { if (isOpen()) place(); };
  window.addEventListener('resize', replace);
  if (window.visualViewport) {
    window.visualViewport.addEventListener('resize', replace);
    window.visualViewport.addEventListener('scroll', replace);
  }
  // Leaving by the back button and coming back from the cache: start closed.
  window.addEventListener('pageshow', (e) => { if (e.persisted) close(); });
})();
