// Fork: "Surprise me" (user, 2026-12-06; fragments/surprise.html, surprise.css). The button and the card's
// Pick again are plain links to the pick endpoint (GET /list/{id}/surprise, /watchlist/surprise), which without JS go
// straight to a random title page. Here they open the sheet and load the card into it instead (X-Requested-With:
// fetch). The server draws from the whole filtered set, never from the posters on screen.
// - A button with data-surprise-follow="status type" copies those parameters from the page URL at click time: the
//   Watchlist's tabs switch in place and replace the URL (view-swap.js), while its button sits above them.
// - Pick again sends the title shown (exclude=...), so the next pick is a different one while there is another.
// - Open is a normal link, so Back returns to the page with its URL (and so its tab) as it was. The sheet is closed
//   when the page is left, so a page restored by Back never shows a stale sheet.
(function () {
  if (!window.fetch || !window.URL) return;

  const MODAL_ID = 'surpriseModal';
  let seq = 0;
  let inFlight = null;
  let opener = null;

  const modal = () => document.getElementById(MODAL_ID);
  const body = () => document.querySelector('[data-surprise-body]');

  function requestUrl(link) {
    const url = new URL(link.getAttribute('href'), window.location.href);
    const follow = (link.getAttribute('data-surprise-follow') || '').split(/\s+/).filter(Boolean);
    if (follow.length) {
      const page = new URLSearchParams(window.location.search);
      follow.forEach((name) => {
        if (page.has(name)) url.searchParams.set(name, page.get(name));
        else url.searchParams.delete(name);
      });
    }
    return url.href;
  }

  function message(text, className) {
    const p = document.createElement('p');
    p.className = className;
    p.textContent = text;
    return p;
  }

  async function errorText(response) {
    // The rate limit answers fetches with {ok:false, message} (RateLimitFilter); anything else gets the generic line.
    if (response && response.status === 429) {
      try { const data = await response.json(); if (data && data.message) return data.message; } catch (err) { /* fall through */ }
    }
    const el = modal();
    return (el && el.dataset.error) || 'Something went wrong.';
  }

  async function load(url) {
    const target = body();
    if (!target) { window.location.href = url; return; }
    const mine = ++seq;
    if (inFlight) inFlight.abort();
    const controller = window.AbortController ? new AbortController() : null;
    inFlight = controller;
    target.setAttribute('aria-busy', 'true');
    if (!target.querySelector('.surprise-card')) {
      target.replaceChildren(message((modal() && modal().dataset.loading) || '', 'surprise-loading'));
    }
    try {
      const response = await fetch(url, {
        credentials: 'same-origin',
        headers: { 'X-Requested-With': 'fetch', Accept: 'text/html' },
        signal: controller ? controller.signal : undefined,
      });
      if (!response.ok) {
        const text = await errorText(response);
        if (mine === seq) target.replaceChildren(message(text, 'surprise-error'));
        return;
      }
      const html = await response.text();
      if (mine !== seq) return;
      const doc = new DOMParser().parseFromString(html, 'text/html');
      const card = doc.querySelector('.surprise-card');
      if (!card) throw new Error('unexpected answer');
      target.replaceChildren(document.importNode(card, true));
      if (window.lucide && window.lucide.createIcons) window.lucide.createIcons();
      const focus = target.querySelector('[data-surprise-again]') || target.querySelector('.surprise-open') ||
        modal().querySelector('[data-close-modal]');
      if (focus) focus.focus({ preventScroll: true });
    } catch (err) {
      if (err && err.name === 'AbortError') return;
      if (mine === seq) target.replaceChildren(message(await errorText(null), 'surprise-error'));
    } finally {
      if (mine === seq) {
        inFlight = null;
        target.removeAttribute('aria-busy');
      }
    }
  }

  function open(link) {
    const el = modal();
    if (!el || !window.Modals) { window.location.href = link.href; return; }
    opener = link;
    const target = body();
    if (target) target.replaceChildren();
    window.Modals.open(MODAL_ID, link);
    load(requestUrl(link));
  }

  const plainClick = (event) =>
    !event.defaultPrevented && event.button === 0 && !event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey;

  document.addEventListener('click', (event) => {
    if (!event.target.closest || !plainClick(event)) return;
    const again = event.target.closest('[data-surprise-again]');
    if (again) {
      event.preventDefault();
      load(again.href);
      return;
    }
    const button = event.target.closest('[data-surprise]');
    if (button) {
      event.preventDefault();
      open(button);
    }
  });

  document.addEventListener('DOMContentLoaded', () => {
    const el = modal();
    if (!el) return;
    el.addEventListener('modal:close', () => {
      seq++;
      if (inFlight) { inFlight.abort(); inFlight = null; }
      // Back on the button (it may have been re-rendered by an in-place tab switch: then the list's own button).
      const back = opener && opener.isConnected ? opener : document.querySelector('[data-surprise]');
      if (back && document.visibilityState === 'visible') back.focus({ preventScroll: true });
      opener = null;
    });
  });

  window.addEventListener('pagehide', () => {
    const el = modal();
    if (el && el.classList.contains('visible') && window.Modals) window.Modals.close(MODAL_ID);
  });
})();
