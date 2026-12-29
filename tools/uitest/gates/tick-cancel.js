#!/usr/bin/env node
// Release gate (2026-12-28, user: "when mass marking ones ive seen thers no cancel button"): Cancel in tick-off mode.
// Checks: the bar (All seen / Cancel / Done) is one row with 44px targets; Cancel with nothing changed just leaves;
// after taps it asks, and puts marks, unmarks and the watchlist back; after "All seen" (and a tab switch, and a reload)
// too; a failed undo says so and stays in the mode; Done keeps the changes.
// Laptop (1536x730 @1.25) and iPhones 375 / 390 / 430 (WebKit). Seeds its own list, clears its titles afterwards.
//   node tools/uitest/gates/tick-cancel.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

const PLAIN = 13;
const WANTED = 129; // starts on the watchlist: marking it seen takes it off
const SEEN = 862; // starts seen
const OTHER = 14160;
const ALL = [PLAIN, WANTED, SEEN, OTHER];

runGate('tick-cancel', async (g) => {
  const { base, check } = g;
  const list = await g.api.list('Tick off', ALL.map((id) => ['movie', id]));
  const url = `${base}/list/${list.id}`;

  const clear = async (id) => {
    await g.api.call('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]);
    await g.api.call('DELETE', `/statuses/movie/${id}`, undefined, [204, 404]);
    await g.api.call('DELETE', `/watchlist/movie/${id}`, undefined, [200, 204, 404]);
  };
  const seed = async () => {
    for (const id of ALL) await clear(id);
    await g.api.call('PUT', `/statuses/movie/${WANTED}`, { status: 'want_to_watch' });
    await g.api.call('PUT', `/statuses/movie/${SEEN}`, { status: 'watched' });
  };
  const START = `${PLAIN}:-- ${WANTED}:-w ${SEEN}:s- ${OTHER}:--`;

  async function run(dev, label) {
    const p = await g.device(dev);
    const touch = dev !== 'laptop';
    const tap = (loc) => (touch ? loc.tap() : loc.click());
    const errors = [];
    const dialogs = [];
    let answer = true;
    let expectFailure = false;
    p.on('console', (m) => { if (m.type() === 'error' && !expectFailure && !/favicon|maxresdefault|image\.tmdb|youtube/.test(m.text() + (m.location()?.url || ''))) errors.push(m.text().slice(0, 200)); });
    p.on('pageerror', (e) => errors.push(String(e.message || e).slice(0, 200)));
    p.on('dialog', (d) => { dialogs.push(d.message()); (answer ? d.accept() : d.dismiss()).catch(() => {}); });
    await g.login(p);
    await seed();

    const item = (id) => p.locator(`.list-item:has([data-tile-actions][data-key="movie:${id}"])`);
    /** "13:-- 129:-w ...": seen and on-the-watchlist per title, as the list page (all tabs) shows it. */
    const state = async () => {
      await p.goto(url);
      return p.evaluate((ids) => ids.map((id) => {
        const s = document.querySelector(`[data-tile-actions][data-key="movie:${id}"]`);
        const seen = s.querySelector('.tile-seen').classList.contains('is-on');
        const wanted = s.querySelector('.tile-watchlist').classList.contains('is-on');
        return `${id}:${seen ? 's' : '-'}${wanted ? 'w' : '-'}`;
      }).join(' '), ALL);
    };
    const bar = p.locator('.list-tick-bar');
    const cancel = bar.locator('.list-tick-cancel button');
    const enter = async () => {
      await p.goto(url);
      await tap(p.locator('a.list-tick-start'));
      await cancel.waitFor({ state: 'visible' });
    };
    const flip = async (id) => {
      const was = await item(id).evaluate((el) => el.classList.contains('is-seen'));
      // Mid-screen, as a thumb would scroll it: on narrow phones the second row starts behind the fixed bar.
      await item(id).evaluate((el) => el.scrollIntoView({ block: 'center' }));
      await tap(item(id).locator('a.list-card'));
      await p.waitForFunction(([key, before]) => {
        const s = document.querySelector(`[data-tile-actions][data-key="${key}"]`);
        return s.closest('.list-item').classList.contains('is-seen') !== before && !s.querySelector('[aria-busy]');
      }, [`movie:${id}`, was]);
      // Marking a movie seen offers "Rate it?" (a sheet over the posters on phones): Skip, as the user would.
      await p.waitForTimeout(300);
      const skip = p.locator('[data-rate-pop] [data-pop-skip]');
      if (await skip.isVisible()) {
        await tap(skip);
        await skip.waitFor({ state: 'hidden' });
      }
    };
    const left = () => p.waitForURL((u) => u.pathname === `/list/${list.id}` && !u.searchParams.has('mark'));
    const leave = async () => { await tap(cancel); await left(); };

    // ---- 1. the bar, and Cancel with nothing changed
    await enter();
    const boxes = await bar.evaluate((el) => [...el.querySelectorAll('.list-tick-all button, .list-tick-cancel button, .list-tick-done')]
      .map((b) => { const r = b.getBoundingClientRect(); return { x: r.x, r: r.right, y: r.y + r.height / 2, w: r.width, h: r.height, fits: b.scrollWidth <= b.clientWidth + 1 }; }));
    const vp = p.viewportSize();
    check(label, 'All seen, Cancel and Done sit on one row inside the screen',
      boxes.length === 3 && boxes.every((b) => Math.abs(b.y - boxes[0].y) < 3 && b.x >= 0 && b.r <= vp.width && b.fits),
      boxes.map((b) => `${Math.round(b.w)}x${Math.round(b.h)}@${Math.round(b.x)}`).join(' '));
    check(label, 'each is at least 44px', boxes.every((b) => b.w >= 44 && b.h >= 44));
    const barBox = await bar.boundingBox();
    check(label, 'the bar fits above the bottom', barBox.x >= 0 && barBox.x + barBox.width <= vp.width && barBox.y + barBox.height <= vp.height - (touch ? 64 : 0),
      `${Math.round(barBox.width)}x${Math.round(barBox.height)} at y=${Math.round(barBox.y)} of ${vp.height}`);
    await g.shot(p, `${label}-bar.png`);
    await leave();
    check(label, 'nothing changed: Cancel leaves without asking', dialogs.length === 0, dialogs.join(' | '));

    // ---- 2. taps: asks; "no" stays; "yes" puts them back
    await enter();
    await flip(PLAIN);
    await flip(WANTED);
    await flip(SEEN);
    answer = false;
    await tap(cancel);
    await p.waitForTimeout(500);
    check(label, 'it asks with the count', dialogs.at(-1) === 'Undo the 3 changes you made?', dialogs.at(-1));
    check(label, 'saying no stays in the mode', p.url().includes('mark=1') && await bar.isVisible());
    answer = true;
    await leave();
    let now = await state();
    check(label, 'Cancel puts back marks, the unmark and the watchlist', now === START, now);

    // ---- 3. All seen, a tab switch and a reload, then Cancel
    await enter();
    await tap(bar.locator('.list-tick-all button'));
    await p.locator('.list-tick-all').waitFor({ state: 'detached' });
    await cancel.waitFor({ state: 'visible' });
    await tap(p.locator('.list-filter-tabs a.status-segment[href*="show=seen"]'));
    await p.waitForURL(/show=seen/);
    await cancel.waitFor({ state: 'visible' });
    await p.reload();
    await cancel.waitFor({ state: 'visible' });
    await tap(cancel);
    await left();
    check(label, 'All seen is counted', dialogs.at(-1) === 'Undo the 3 changes you made?', dialogs.at(-1));
    check(label, 'Cancel goes back to the tab you were on', p.url().includes('show=seen'), p.url());
    now = await state();
    check(label, 'Cancel undoes All seen after a tab switch and reload', now === START, now);

    // ---- 4. a failed undo says so and stays
    await enter();
    await flip(PLAIN);
    expectFailure = true;
    await p.route('**/tick-undo', (r) => r.fulfill({ status: 500, body: 'no' }));
    await tap(cancel);
    const toast = p.locator('.inplace-toast.is-error.visible');
    await toast.waitFor({ state: 'visible' });
    check(label, 'a failed undo says so and stays in the mode', p.url().includes('mark=1') && await bar.isVisible(), (await toast.textContent()).trim());
    await g.shot(p, `${label}-failed.png`);
    await p.unroute('**/tick-undo');
    expectFailure = false;
    await leave();
    now = await state();
    check(label, 'trying again works', now === START, now);

    // ---- 5. Done keeps, and the next session starts from there
    await enter();
    await flip(PLAIN);
    await tap(bar.locator('.list-tick-done'));
    await left();
    const kept = START.replace(`${PLAIN}:--`, `${PLAIN}:s-`);
    now = await state();
    check(label, 'Done keeps the changes', now === kept, now);
    await enter();
    await flip(OTHER);
    await leave();
    now = await state();
    check(label, 'a later Cancel leaves what Done kept', now === kept, now);

    check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await p.context().close();
  }

  try {
    for (const dev of ['laptop', 'iphone13', 'iphone375', 'iphone430']) {
      try { await run(dev, dev); } catch (e) { check(dev, 'run', false, String(e.message || e).split('\n').filter((l) => /Timeout|intercepts|waiting for|not /.test(l)).slice(0, 8).join(' ~ ')); }
    }
  } finally {
    for (const id of ALL) await clear(id);
  }
});
