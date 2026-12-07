(function () {
  // Fork (2026-12-07, iPhone taps): WebKit (Safari, and every browser on an iPhone) turns a tap into a click only on
  // something clickable: a link, a form control, or an element with a click listener of its own. Listeners on `document`
  // don't count, so a tap on a dimmed backdrop or on plain page text sent no click, and the sheets and menus that close on
  // an outside click stayed open. Two shared fixes, both here:
  // - `Taps.tappable(el)`: the backdrop gets its own (empty) click listener, so WebKit sends it the tap and the usual
  //   document handlers close it. Done below for every .modal; tile-actions.js, tile-rate.js and title-actions.js call it
  //   for their own backdrops. The browser still decides what a tap is: scrolling a sheet sends no click, and a tap inside
  //   a sheet has the sheet's content as its target, never the backdrop.
  // - A `ratelog:tap` event on `document` for every tap or click: a pointer that went up within 10px of where it went
  //   down (a scroll cancels it), `detail.target` = where it went down. The <details> menus (browse-bar.js,
  //   list-order.js, list-header.js) close on it when that target is outside them.
  const tappables = new WeakSet();
  const ignoreClick = () => {};
  function tappable(el) {
    if (el && !tappables.has(el)) {
      el.addEventListener('click', ignoreClick);
      tappables.add(el);
    }
    return el;
  }
  document.querySelectorAll('.modal').forEach(tappable);

  const TAP_SLOP = 10;
  let down = null;
  document.addEventListener('pointerdown', function (e) {
    down = e.isPrimary && e.button === 0 ? { id: e.pointerId, x: e.clientX, y: e.clientY, target: e.target } : null;
  }, true);
  document.addEventListener('pointercancel', function () { down = null; }, true);
  document.addEventListener('pointerup', function (e) {
    const start = down;
    down = null;
    if (!start || e.pointerId !== start.id) return;
    if (Math.abs(e.clientX - start.x) > TAP_SLOP || Math.abs(e.clientY - start.y) > TAP_SLOP) return;
    document.dispatchEvent(new CustomEvent('ratelog:tap', { detail: { target: start.target } }));
  }, true);

  // Fork (2026-12-07, user: "when I click a filter, it kinda has two selected ... with orange rings"): after an in-place
  // swap, view-swap.js and list-filter.js put focus back on the tab that was tapped. Safari never focuses what you tap,
  // so it treated that script focus as keyboard focus and drew the focus ring beside the tab's active border.
  // `Taps.focus(el)` focuses without the ring when the last input was a tap or a click (`data-tap-focus`, generic.css,
  // dropped on blur or at the next key press); after a key press it is a plain focus, ring included.
  let keyboard = false;
  document.addEventListener('pointerdown', function () { keyboard = false; }, true);
  document.addEventListener('keydown', function () {
    keyboard = true;
    document.querySelectorAll('[data-tap-focus]').forEach(function (el) { el.removeAttribute('data-tap-focus'); });
  }, true);
  function focusQuietly(el) {
    if (!el) return;
    if (!keyboard) {
      el.setAttribute('data-tap-focus', '');
      el.addEventListener('blur', function () { el.removeAttribute('data-tap-focus'); }, { once: true });
    }
    el.focus({ preventScroll: true });
  }
  window.Taps = { tappable: tappable, focus: focusQuietly };

  function openModal(modal, trigger) {
    if (!modal) return;
    tappable(modal);
    modal.classList.add('visible');
    modal.dispatchEvent(new CustomEvent('modal:open', { bubbles: false, detail: { trigger } }));
  }

  function closeModal(modal) {
    if (!modal) return;
    modal.classList.remove('visible');
    modal.dispatchEvent(new CustomEvent('modal:close', { bubbles: false }));
  }

  function findModal(id) {
    return document.getElementById(id) || document.querySelector('[data-modal="' + id + '"]');
  }

  function closeAllModals() {
    document.querySelectorAll('.modal.visible').forEach(closeModal);
  }

  document.addEventListener('click', function (e) {
    const openTrigger = e.target.closest('[data-open-modal]');
    if (openTrigger) {
      e.preventDefault();
      const modal = findModal(openTrigger.dataset.openModal);
      if (modal) openModal(modal, openTrigger);
      return;
    }

    const closeTrigger = e.target.closest('[data-close-modal]');
    if (closeTrigger) {
      e.preventDefault();
      const modal = closeTrigger.closest('.modal');
      closeModal(modal);
      return;
    }

    const modal = e.target.closest('.modal');
    if (modal && e.target === modal) {
      closeModal(modal);
    }
  }, true);

  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') {
      closeAllModals();
    }
  });

  window.Modals = {
    open: function (id, trigger) { openModal(findModal(id), trigger); },
    close: function (id) { closeModal(findModal(id)); },
    closeAll: closeAllModals
  };
})();
