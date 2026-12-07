// Share links (fork, 2026-12-06): the Share button (templates/fragments/share.html :: button). Opens the phone's share
// sheet (navigator.share) where there is one; elsewhere copies the link and says "Link copied"; if even copying fails,
// shows the link to copy by hand. One delegated listener, so buttons re-rendered in place (inplace.js) keep working.
// No inline handlers (CSP). Works signed in and out.
// Private share links (2026-12-07): on the owner's own list the button sits in a form (fragments/share :: ownerButton).
// While link sharing is off (data-share-create) the first tap posts it to make the secret /s/{token} link, shows the
// "Link sharing: On" items in the "⋯" menu, then shares or copies the link. "New link" (an in-place form) copies the
// fresh link once the page region is swapped in.
(() => {
  if (window.ratelogShareReady) return;
  window.ratelogShareReady = true;

  let toastTimer = null;

  function toast(text, manual) {
    let el = document.querySelector('.share-toast');
    if (!el) {
      el = document.createElement('div');
      el.className = 'share-toast';
      el.setAttribute('role', 'status');
      el.setAttribute('aria-live', 'polite');
      document.body.appendChild(el);
    }
    el.textContent = text;
    el.classList.toggle('is-manual', !!manual);
    el.classList.remove('visible');
    void el.offsetWidth; // restart the transition when it is already showing
    el.classList.add('visible');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => el.classList.remove('visible'), manual ? 8000 : 2400);
  }

  function copyWithSelection(text) {
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.className = 'visually-hidden';
    document.body.appendChild(area);
    area.select();
    area.setSelectionRange(0, text.length);
    let copied = false;
    try {
      copied = document.execCommand('copy');
    } catch (error) {
      copied = false;
    }
    area.remove();
    return copied;
  }

  async function copy(text) {
    if (navigator.clipboard && window.isSecureContext) {
      try {
        await navigator.clipboard.writeText(text);
        return true;
      } catch (error) {
        // Not allowed here: try the old way.
      }
    }
    return copyWithSelection(text);
  }

  // The button's own URL (absolute, from the server), or the address bar's (/lists/official shares the open tab).
  function urlOf(button) {
    if (button.hasAttribute('data-share-current')) {
      const here = new URL(window.location.href);
      here.hash = '';
      return here.href;
    }
    return button.dataset.shareUrl || window.location.href;
  }

  // The owner's first tap: turn link sharing on (POST, the form's CSRF token) and keep the link on the button.
  // Null when it failed (a toast says why); a signed-out session falls back to posting the form.
  async function createLink(button) {
    const form = button.closest('form');
    if (!form) return null;
    let data = null;
    try {
      const response = await fetch(form.action, {
        method: 'POST',
        body: new URLSearchParams(new FormData(form)),
        credentials: 'same-origin',
        headers: { 'X-Requested-With': 'fetch', Accept: 'application/json' },
      });
      data = await response.json().catch(() => null);
      if (!data) { form.submit(); return null; } // not JSON: the session ended, the login page takes over
      if (!response.ok || !data.ok || !data.url) { toast(data.message || 'Something went wrong', true); return null; }
    } catch (error) {
      toast(button.dataset.shareFailed || 'Something went wrong', true);
      return null;
    }
    button.dataset.shareUrl = data.url;
    button.removeAttribute('data-share-create');
    document.querySelectorAll('[data-share-link-items]').forEach((el) => { el.hidden = false; });
    return data.url;
  }

  document.addEventListener('click', async (event) => {
    const button = event.target.closest && event.target.closest('[data-share]');
    if (!button) return;
    event.preventDefault();
    let created = false;
    if (button.hasAttribute('data-share-create')) {
      if (button.getAttribute('aria-busy') === 'true') return;
      button.setAttribute('aria-busy', 'true');
      try {
        if (!(await createLink(button))) return;
      } finally {
        button.removeAttribute('aria-busy');
      }
      created = true;
    }
    const url = urlOf(button);
    const data = { title: button.dataset.shareTitle || document.title, text: button.dataset.shareText || '', url };

    if (typeof navigator.share === 'function' && (typeof navigator.canShare !== 'function' || navigator.canShare(data))) {
      try {
        await navigator.share(data);
        return;
      } catch (error) {
        if (error && error.name === 'AbortError') return; // the sheet was closed
        // Anything else (not allowed, no targets): copy instead.
      }
    }

    if (await copy(url)) {
      toast(button.dataset.shareCopied || 'Link copied');
    } else if (created && button.dataset.shareReady) {
      // Safari only shares or copies during the tap itself, and making the link took a round trip: the next tap works.
      toast(button.dataset.shareReady, true);
    } else {
      toast((button.dataset.shareFailed || 'Copy this link:') + ' ' + url, true);
    }
  });

  // "New link": once inplace.js has swapped the list header in, copy the fresh link from the owner's Share button.
  // Safari only copies during the tap, so it is handed the text as a promise (ClipboardItem) right away.
  const ownerUrl = () => {
    const button = document.querySelector('.share-create-form [data-share]');
    return button ? button.dataset.shareUrl || '' : '';
  };

  async function copyWhenReady(urlPromise) {
    if (window.ClipboardItem && navigator.clipboard && navigator.clipboard.write && window.isSecureContext) {
      try {
        const blob = urlPromise.then((url) => new Blob([url], { type: 'text/plain' }));
        await navigator.clipboard.write([new ClipboardItem({ 'text/plain': blob })]);
        return true;
      } catch (error) {
        // Not allowed or not supported: copy the plain way below.
      }
    }
    try {
      return await copy(await urlPromise);
    } catch (error) {
      return false;
    }
  }

  document.addEventListener('submit', (event) => {
    const form = event.target.closest && event.target.closest('form[data-share-renew]');
    if (!form || !window.fetch) return;
    const before = ownerUrl();
    const fresh = new Promise((resolve, reject) => {
      const done = () => {
        clearTimeout(timer);
        document.removeEventListener('inplace:swapped', done);
        const url = ownerUrl();
        if (url && url !== before) resolve(url); else reject(new Error('no new link'));
      };
      const timer = setTimeout(() => { document.removeEventListener('inplace:swapped', done); reject(new Error('timeout')); }, 15000);
      document.addEventListener('inplace:swapped', done);
    });
    fresh.catch(() => {}); // a failed swap reloads the page (inplace.js)
    const renewed = form.dataset.shareRenewed;
    const copied = form.dataset.shareRenewedCopied;
    copyWhenReady(fresh).then((ok) => {
      fresh.then(() => toast(ok ? copied : renewed, !ok), () => {});
    });
  }, true);
})();
