#!/usr/bin/env node
// Release gate (2026-12-26, user: "when im on mobile and click a rating and try to scroll on rating the background behind
// instead scrolls ... check this in all places and fix"; "just stop back scrolling"). On iPhones, every overlay locks the
// page behind it (static/sheet-lock.js + components.css "an open sheet or modal locks the page"):
// - the poster ⋯ menu sheet, the ★ rating sheet, the add-to-list modal (the app's `.modal`) and the phone menu sheet:
//   while open the page can't scroll (html `overflow: hidden`), a swipe that starts on the sheet or the dimmed backdrop is
//   cancelled, and the page is where it was; closed, the page scrolls again;
// - the ★ sheet's last row ("Private · Only you see this rating") is fully on screen;
// - a title page's Rate modal keeps Private and Save together: Save never covers the Private box (2026-12-27);
// The laptop (Chrome 1536x730 @1.25) is unchanged: no lock with a mouse. iPhone 13, 13 mini, 14 Pro Max (WebKit).
// Seeds: a list of 12 movies (deleted at the end). No ratings change.
//   node tools/uitest/gates/sheet-lock.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

const MOVIES = [155, 550, 680, 603, 13, 278, 238, 424, 122, 120, 27205, 157336];
const RATE_MOVIE = 603; // The Matrix: its Rate modal (nothing is saved)

runGate('sheet-lock', async (g) => {
  const { base, check } = g;
  const list = await g.api.list('sheets', MOVIES.map((id) => ['movie', id]));

  const locked = (page) => page.evaluate(() => getComputedStyle(document.documentElement).overflowY === 'hidden');
  // A one-finger swipe up starting on `selector`: true when the page cancelled it (so the page can't scroll). Playwright's
  // WebKit can't construct Touch / TouchEvent ("Illegal constructor"), so these are plain cancelable events carrying a
  // one-finger `touches` list: what sheet-lock.js reads (type, target, touches.length, cancelable).
  const swipeCancelled = (page, selector) => page.evaluate((sel) => {
    const el = document.querySelector(sel);
    if (!el) return 'missing';
    const fire = (type, fingers) => {
      const event = new Event(type, { bubbles: true, cancelable: true });
      Object.defineProperty(event, 'touches', { value: Array.from({ length: fingers }, () => ({ target: el })) });
      el.dispatchEvent(event);
      return event;
    };
    fire('touchstart', 1);
    const move = fire('touchmove', 1);
    fire('touchend', 0);
    return move.defaultPrevented;
  }, selector);
  const scrollY = (page) => page.evaluate(() => Math.round(window.scrollY));

  async function phone(dev) {
    const page = await g.device(dev);
    const errors = g.watch(page, []);
    await g.login(page);
    await page.goto(`${base}/list/${list.id}`);
    await page.waitForSelector('[data-tile-actions] [data-tile-menu]');
    // Scroll a little so "the page is where it was" means something, and keep a tile on screen.
    await page.evaluate(() => window.scrollTo(0, 240));
    await page.waitForTimeout(200);
    const y0 = await scrollY(page);
    check(dev, 'the list page scrolls before anything opens', y0 > 0 && !(await locked(page)), `scrollY ${y0}`);
    check(dev, 'a swipe on the page is left alone', (await swipeCancelled(page, '.list-item')) === false);

    const stack = page.locator('[data-tile-actions]').nth(2);
    await stack.scrollIntoViewIfNeeded();
    const y1 = await scrollY(page);

    // 1. The ⋯ menu sheet.
    await stack.locator('[data-tile-menu]').tap();
    await page.locator('[data-menu-pop]:not([hidden])').waitFor();
    check(dev, '⋯ menu: the page is locked', await locked(page));
    check(dev, '⋯ menu: a swipe on the sheet is cancelled', (await swipeCancelled(page, '[data-menu-pop] .tile-menu-head')) === true);
    check(dev, '⋯ menu: a swipe on the backdrop is cancelled', (await swipeCancelled(page, '.tile-menu-backdrop:not([hidden])')) === true);

    // 2. The ★ rating sheet, from the menu.
    await page.locator('[data-menu-pop] [data-menu-act="rate"]').tap();
    await page.locator('[data-rate-pop]:not([hidden])').waitFor();
    await page.waitForTimeout(250);
    check(dev, '★ sheet: the page is locked', await locked(page));
    check(dev, '★ sheet: a swipe on the scores is cancelled', (await swipeCancelled(page, '[data-rate-pop] .tile-rate-head')) === true);
    check(dev, '★ sheet: a swipe on the Private row is cancelled', (await swipeCancelled(page, '[data-rate-pop] label.tile-rate-private')) === true);
    check(dev, '★ sheet: a swipe on the backdrop is cancelled', (await swipeCancelled(page, '.tile-rate-backdrop:not([hidden])')) === true);
    const row = await page.locator('[data-rate-pop] label.tile-rate-private').boundingBox();
    const vh = page.viewportSize().height;
    check(dev, '★ sheet: the Private row is fully on screen', row && row.y >= 0 && row.y + row.height <= vh - 4, row && `bottom ${Math.round(row.y + row.height)} of ${vh}`);
    check(dev, '★ sheet: the page stayed where it was', (await scrollY(page)) === y1, `${await scrollY(page)} vs ${y1}`);
    await g.shot(page, `${dev}-rate-sheet.png`);
    await page.locator('.tile-rate-backdrop:not([hidden])').tap({ position: { x: 20, y: 20 } });
    await page.locator('[data-rate-pop]').waitFor({ state: 'hidden' });
    check(dev, '★ sheet closed: the page scrolls again', !(await locked(page)));

    // 3. The add-to-list modal (the app's .modal), from the menu.
    await stack.locator('[data-tile-menu]').tap();
    await page.locator('[data-menu-pop]:not([hidden])').waitFor();
    await page.locator('[data-menu-pop] [data-menu-act="lists"]').tap();
    await page.locator('#addToListModal.visible').waitFor();
    await page.waitForTimeout(300);
    check(dev, 'add-to-list modal: the page is locked', await locked(page));
    check(dev, 'add-to-list modal: a swipe on the dimmed area is cancelled', (await swipeCancelled(page, '#addToListModal.visible')) === true);
    check(dev, 'add-to-list modal: the page stayed where it was', (await scrollY(page)) === y1, `${await scrollY(page)} vs ${y1}`);
    await page.keyboard.press('Escape').catch(() => {});
    await page.evaluate(() => { const m = document.querySelector('#addToListModal.visible'); if (m) m.querySelector('[data-close-modal], .modal-close, .close')?.click(); });
    await page.waitForFunction(() => !document.querySelector('.modal.visible'), null, { timeout: 5000 }).catch(() => {});
    check(dev, 'add-to-list modal closed: the page scrolls again', !(await locked(page)));

    // 4. The phone menu sheet.
    const menuBtn = page.locator('#btnNavSettings');
    if (await menuBtn.isVisible()) {
      await menuBtn.tap();
      await page.locator('#navSettingsSheet:not([hidden])').waitFor();
      await page.waitForTimeout(350);
      check(dev, 'menu sheet: the page is locked', await locked(page));
      check(dev, 'menu sheet: a swipe on the backdrop is cancelled', (await swipeCancelled(page, '#navSheetBackdrop')) === true);
      await page.locator('#btnNavSettingsClose').tap();
      await page.waitForTimeout(400);
      check(dev, 'menu sheet closed: the page scrolls again', !(await locked(page)));
    } else {
      check(dev, 'menu sheet: the menu button is on the phone header', false, 'no #btnNavSettings');
    }

    // 5. A title page's Rate modal (2026-12-27, user: "the save rate button is covering the private only still"): Private
    //    and Save are pinned together, so at the top of the form, and at its end, Save never sits on the Private box.
    await page.goto(`${base}/movie/${RATE_MOVIE}`);
    const rateBtn = page.locator('.title-panel [data-open-modal="rateMovieModal"]:visible').first();
    await rateBtn.tap();
    await page.locator('#rateMovieModal.visible').waitFor();
    await page.waitForTimeout(350);
    check(dev, 'rate modal: the page is locked', await locked(page));
    const overlap = () => page.evaluate(() => {
      const modal = document.querySelector('#rateMovieModal.visible');
      const panel = modal.querySelector(':scope > div');
      const row = modal.querySelector('.rating-private').getBoundingClientRect();
      const save = modal.querySelector('form button.primary[type="submit"]').getBoundingClientRect();
      const box = panel.getBoundingClientRect();
      const bottom = Math.min(box.bottom, window.innerHeight);
      return { rowTop: Math.round(row.top), rowBottom: Math.round(row.bottom), saveTop: Math.round(save.top), panelTop: Math.round(box.top), bottom: Math.round(bottom),
        ok: save.top >= row.bottom - 0.5 && row.top >= box.top && save.bottom <= bottom + 0.5 };
    });
    const atTop = await overlap();
    check(dev, 'rate modal: Private is above Save, not under it (form at the top)', atTop.ok, JSON.stringify(atTop));
    await page.evaluate(() => { const p = document.querySelector('#rateMovieModal.visible > div'); p.scrollTop = p.scrollHeight; });
    await page.waitForTimeout(200);
    const atEnd = await overlap();
    check(dev, 'rate modal: Private is above Save at the end of the form too', atEnd.ok, JSON.stringify(atEnd));
    await g.shot(page, `${dev}-rate-modal.png`);
    await page.keyboard.press('Escape').catch(() => {});

    check(dev, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await page.context().close();
  }

  for (const dev of ['iphone13', 'iphone375', 'iphone430']) await phone(dev);

  // Laptop: a mouse never locks the page (the ★ is a popover there, and modals keep the old behaviour).
  const laptop = await g.device('laptop');
  const lerrors = g.watch(laptop, []);
  await g.login(laptop);
  await laptop.goto(`${base}/list/${list.id}`);
  await laptop.waitForSelector('[data-tile-actions] a.tile-rate', { state: 'attached' });
  const lstack = laptop.locator('[data-tile-actions]').first();
  const tile = laptop.locator('.list-item').filter({ has: lstack }).first();
  await tile.scrollIntoViewIfNeeded();
  await tile.hover();
  await lstack.locator('a.tile-rate').click();
  await laptop.locator('[data-rate-pop]:not([hidden])').waitFor();
  check('laptop', '★ popover: the page is not locked', !(await locked(laptop)));
  await laptop.keyboard.press('Escape').catch(() => {});
  check('laptop', 'no console or CSP errors', lerrors.length === 0, lerrors.slice(0, 3).join(' | '));
  await laptop.context().close();
});
