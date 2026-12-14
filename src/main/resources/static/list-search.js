// Fork (user, 2026-12-13: "add a searchbar for lists 2 dfifereent ways ... If im looking through all offical lists, I
// want serach bar to narrow down the offical lists. I also want one within a list too, apply to offical and non
// offical"). Two boxes that narrow what is already on the page, as you type, with no button and no request:
//   data-list-search="lists"  -> /lists/official: the list cards, by list name (a category row with no match goes too)
//   data-list-search="titles" -> /list/{id}: the films and shows in the list, by title
// Both are hidden without JS (there would be nothing to filter with), like the browse bar's "Find a service" box,
// whose filtering this follows (static/browse-bar.js `applySearch`). The text is kept per box while the page swaps a
// region in place: a tab, Sort or the Sections | Grid switch (`view:swapped`) and an in-place save (`inplace:swapped`).
(function () {
  if (window.__ratelogListSearch) return;
  window.__ratelogListSearch = true;

  const SCOPES = {
    // `wrap`: a saveable official card sits in .list-tile-wrap (the Save toggle beside the link) - hide the wrapper.
    // `group`: the All view's category rows; a row whose cards are all hidden is hidden too.
    lists: { root: '.official-view', item: '.list-tile', name: '.list-tile-name', wrap: '.list-tile-wrap', group: '.official-row' },
    // `root` on a list page is its swapped region; the public share view (/s/{token}, a shared official list) has no
    // such region and only the one grid, so the whole page stands in for it there.
    titles: { root: '#listRegion', item: '.list-grid > .list-item', name: '.list-card h3 > span:not(.year)' },
  };

  // Same folding as browse-bar.js: case, accents and punctuation ignored.
  const fold = (text) => (text || '').toLowerCase().normalize('NFD').replace(/[̀-ͯ]/g, '')
    .replace(/[^a-z0-9]+/g, ' ').trim();

  const queries = {}; // the text per scope, kept across in-place swaps

  function boxes() {
    return document.querySelectorAll('[data-list-search]');
  }

  function apply(box) {
    const scope = box.getAttribute('data-list-search');
    const spec = SCOPES[scope];
    const input = box.querySelector('.list-search-input');
    if (!spec || !input) return;
    const root = document.querySelector(spec.root) || document;
    const query = fold(input.value);
    let shown = 0;
    const groups = new Map();
    root.querySelectorAll(spec.item).forEach((item) => {
      const label = item.querySelector(spec.name);
      const match = !query || fold(label && label.textContent).includes(query);
      const target = (spec.wrap && item.closest(spec.wrap)) || item;
      target.hidden = !match;
      if (match) shown += 1;
      const group = spec.group ? item.closest(spec.group) : null;
      if (group) groups.set(group, (groups.get(group) || 0) + (match ? 1 : 0));
    });
    groups.forEach((count, group) => { group.hidden = !!query && count === 0; });
    // Only with something typed: a tab that is empty on its own (Seen: 0) has its own empty state to say so.
    const none = document.querySelector('[data-list-search-none="' + scope + '"]');
    if (none) none.hidden = !query || shown > 0;
    const clear = box.querySelector('.list-search-clear');
    if (clear) clear.hidden = input.value.length === 0;
    box.classList.toggle('has-text', input.value.length > 0);
    // The rows' arrows read the track's width on scroll (official-lists.js): tell them it changed.
    if (spec.group) root.querySelectorAll('.home-row-track').forEach((track) => track.dispatchEvent(new Event('scroll')));
  }

  // Show the boxes (JS is there) and put back the text after a region swap.
  function enable() {
    boxes().forEach((box) => {
      box.hidden = false;
      const scope = box.getAttribute('data-list-search');
      const input = box.querySelector('.list-search-input');
      if (!input) return;
      if (queries[scope] && !input.value) input.value = queries[scope];
      if (input.value) apply(box);
    });
  }

  enable();
  // Tabs and Sort swap the region (list-filter.js, view-swap.js); an in-place save re-renders it (inplace.js).
  document.addEventListener('view:swapped', enable);
  document.addEventListener('inplace:swapped', enable);

  document.addEventListener('input', (event) => {
    const input = event.target;
    if (!(input instanceof HTMLInputElement) || !input.classList.contains('list-search-input')) return;
    const box = input.closest('[data-list-search]');
    if (!box) return;
    queries[box.getAttribute('data-list-search')] = input.value;
    apply(box);
  });

  // The ✕ inside the box (nav.js does the same for the header search): empties it and keeps the focus there.
  document.addEventListener('click', (event) => {
    const clear = event.target.closest && event.target.closest('.list-search-clear');
    if (!clear) return;
    const box = clear.closest('[data-list-search]');
    const input = box && box.querySelector('.list-search-input');
    if (!input) return;
    input.value = '';
    queries[box.getAttribute('data-list-search')] = '';
    apply(box);
    input.focus();
  });

  // Escape empties the box too, like a filter menu closing.
  document.addEventListener('keydown', (event) => {
    if (event.key !== 'Escape') return;
    const input = event.target;
    if (!(input instanceof HTMLInputElement) || !input.classList.contains('list-search-input') || !input.value) return;
    const box = input.closest('[data-list-search]');
    input.value = '';
    queries[box.getAttribute('data-list-search')] = '';
    apply(box);
  });
})();
