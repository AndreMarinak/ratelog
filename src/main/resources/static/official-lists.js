// Fork (official list categories, 2026-12-06): /lists/official. The tabs switch in place (view-swap.js); this script
// runs the rows' arrows (on load and after every swap: home.js only sets up the rows it finds on load) and keeps the
// All view's "Saved" row in step after a Save / Saved toggle (saved-lists.js fires `list:saved`): the page is fetched
// again and the row is replaced, added at the top or removed. Without JS the tabs are links and the toggles plain posts.
(function () {
  if (window.__ratelogOfficialLists) return;
  window.__ratelogOfficialLists = true;

  function setupRow(row) {
    if (row.dataset.rowReady) return;
    const track = row.querySelector('.home-row-track');
    const prev = row.querySelector('[data-row-prev]');
    const next = row.querySelector('[data-row-next]');
    if (!track || !prev || !next) return;
    row.dataset.rowReady = '1';

    function update() {
      const max = track.scrollWidth - track.clientWidth;
      row.classList.toggle('is-scrollable', max > 4);
      prev.disabled = track.scrollLeft <= 4;
      next.disabled = track.scrollLeft >= max - 4;
    }

    function page(direction) {
      const smooth = !window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      track.scrollBy({ left: direction * Math.max(track.clientWidth * 0.85, 160), behavior: smooth ? 'smooth' : 'auto' });
    }

    prev.addEventListener('click', () => page(-1));
    next.addEventListener('click', () => page(1));
    track.addEventListener('scroll', update, { passive: true });
    window.addEventListener('resize', update);
    update();
  }

  function setupRows(root) {
    (root || document).querySelectorAll('.official-view .home-row').forEach(setupRow);
  }

  const icons = () => { if (window.lucide && window.lucide.createIcons) window.lucide.createIcons(); };

  let refreshing = null;
  async function refreshSaved() {
    const holder = document.querySelector('[data-saved-refresh]');
    if (!holder || !window.fetch || !window.DOMParser) return;
    const selector = holder.getAttribute('data-saved-refresh');
    if (refreshing) refreshing.abort();
    const controller = window.AbortController ? new AbortController() : null;
    refreshing = controller;
    try {
      const response = await fetch(window.location.href, {
        credentials: 'same-origin',
        headers: { Accept: 'text/html' },
        signal: controller ? controller.signal : undefined,
      });
      if (!response.ok) return;
      const page = new DOMParser().parseFromString(await response.text(), 'text/html');
      const fresh = page.querySelector(selector);
      const current = document.querySelector(selector);
      if (fresh && current) current.replaceWith(fresh);
      else if (fresh) holder.prepend(fresh);
      else if (current) current.remove();
      if (fresh) { setupRow(fresh); icons(); }
    } catch (err) {
      /* the toggles already flipped; the row catches up on the next visit */
    } finally {
      if (refreshing === controller) refreshing = null;
    }
  }

  function start() { setupRows(document); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start); else start();
  window.addEventListener('load', () => setupRows(document));
  document.addEventListener('view:swapped', () => setupRows(document));
  document.addEventListener('list:saved', refreshSaved);
})();
