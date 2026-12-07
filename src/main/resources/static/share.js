// Share links (fork, 2026-12-06): the Share button (templates/fragments/share.html :: button). Opens the phone's share
// sheet (navigator.share) where there is one; elsewhere copies the link and says "Link copied"; if even copying fails,
// shows the link to copy by hand. One delegated listener, so buttons re-rendered in place (inplace.js) keep working.
// No inline handlers (CSP). Works signed in and out.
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

  document.addEventListener('click', async (event) => {
    const button = event.target.closest && event.target.closest('[data-share]');
    if (!button) return;
    event.preventDefault();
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
    } else {
      toast((button.dataset.shareFailed || 'Copy this link:') + ' ' + url, true);
    }
  });
})();
