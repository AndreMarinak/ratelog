#!/usr/bin/env node
// Release gate (2026-12-19, private ratings: "Allow checkbox for rating to be private"). Two accounts: A (the gate's
// account, admin) rates privately, B (a user the gate creates and deletes) follows A and looks.
// - B never sees A's private ratings: not in Activity (/community), not on A's profile, not in A's People count, not
//   through the API (B's token); A's public rating shows everywhere. Flipping one (PATCH) shows / hides it at once.
// - A sees their own with a lock (Activity, the title page's "Your rating", the show's card), the rate modals open with
//   "Private" ticked, and unticking it in the modal (laptop) makes the rating visible to B at once.
// - The poster ★ picker: "Private" ticked before a score saves a private rating with a lock on the chip; on a rated
//   title the box flips it at once (laptop by click, iPhones through the "⋯" chooser).
// Laptop (Chrome 1536x730 @1.25), iPhone 13, 13 mini, 14 Pro Max (WebKit). No console / CSP errors.
// Seeds: A's ratings of Pulp Fiction (680), Fight Club (550), The Dark Knight (155) and Friends (1668), put back after;
// a list with The Dark Knight; account B (deleted at the end, its token with it).
//   node tools/uitest/gates/private-ratings.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

const PRIV = 680;   // Pulp Fiction: A rates it privately through the API
const PUB = 550;    // Fight Club: A rates it publicly
const TILE = 155;   // The Dark Knight: rated from the poster picker
const SHOW = 1668;  // Friends: season 1, private
const MOVIES = [PRIV, PUB, TILE];

runGate('private-ratings', async (g) => {
  const { base, check, api } = g;
  const stamp = g.prefix.split(' ').pop();
  const bUser = `privgate${stamp.slice(-10)}`;
  const bPass = `Pg-${stamp}-pass`;

  // ---------- A's state, read first so it can be put back ----------
  const rating = async (type, id) => { try { return await api.call('GET', `/ratings/${type}/${id}`); } catch (e) { return null; } };
  const statuses = ((await api.call('GET', '/statuses')) || {}).items || [];
  const before = {};
  for (const id of MOVIES) before[`movie:${id}`] = { rating: await rating('movie', id), status: statuses.find((s) => s.type === 'movie' && s.tmdbId === id) || null };
  before[`tv:${SHOW}`] = { rating: await rating('tv', SHOW), status: statuses.find((s) => s.type === 'tv' && s.tmdbId === SHOW) || null };

  const admin = await g.device('laptop');
  const adminErrors = g.watch(admin, []);
  let bId = null;
  try {
    // ---------- Seed A ----------
    for (const id of MOVIES) await api.call('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]);
    await api.call('DELETE', `/ratings/tv/${SHOW}`, undefined, [204, 404]);
    for (const s of [1, 2]) await api.call('DELETE', `/ratings/tv/${SHOW}/seasons/${s}`, undefined, [204, 404]);
    const priv = await api.call('PUT', `/ratings/movie/${PRIV}`, { score: 8, isPrivate: true });
    check('api', 'PUT isPrivate:true saves a private rating', priv && priv.isPrivate === true, JSON.stringify(priv && { isPrivate: priv.isPrivate }));
    const pub = await api.call('PUT', `/ratings/movie/${PUB}`, { score: 7 });
    check('api', 'a rating without isPrivate is visible', pub && pub.isPrivate === false);
    const show = await api.call('PUT', `/ratings/tv/${SHOW}/seasons/1`, { score: 9, isPrivate: true });
    check('api', 'a season with isPrivate:true makes the show private', show && show.isPrivate === true);
    const kept = await api.call('PUT', `/ratings/movie/${PRIV}`, { score: 8.5 });
    check('api', 'a later PUT without isPrivate keeps it private', kept && kept.isPrivate === true && kept.score === 8.5);
    const me = await api.call('GET', '/me');
    const aId = me.id;
    const aName = me.username;
    const list = await api.list('picker', [['movie', TILE]]);

    // ---------- Account B: created by the admin, follows A ----------
    await g.login(admin);
    await admin.goto(`${base}/admin/configuration`);
    const created = await admin.evaluate(async ({ user, pass }) => {
      const csrf = document.querySelector('input[name="_csrf"]');
      const body = new URLSearchParams({ _csrf: csrf.value, username: user, email: `${user}@example.com`, password: pass, role: 'USER', lang: 'en' });
      const r = await fetch('/admin/users/create', { method: 'POST', body, credentials: 'same-origin' });
      return r.ok;
    }, { user: bUser, pass: bPass });
    check('setup', 'account B created', created);

    const loginAs = async (page, user, pass) => {
      await page.goto(base + '/login');
      await page.fill('input[name="username"]', user);
      await page.fill('input[name="password"]', pass);
      await Promise.all([page.waitForURL((u) => !u.pathname.startsWith('/login')), page.click('form[action="/login/process"] [type=submit]')]);
    };
    const bPage = await g.device('laptop');
    await loginAs(bPage, bUser, bPass);
    await bPage.goto(`${base}/profile`);
    bId = Number(new URL(bPage.url()).pathname.split('/').pop());
    check('setup', 'B signed in', bId > 0 && bId !== aId, `B ${bId}, A ${aId}`);
    await bPage.goto(`${base}/profile/${aId}`);
    await Promise.all([bPage.waitForResponse((r) => r.url().includes('/user/follow/set')), bPage.click(`#follow-${aId} button[type=submit]`)]);
    await bPage.waitForTimeout(500);
    await bPage.goto(`${base}/profile/${aId}`);
    check('setup', 'B follows A', await bPage.locator(`#follow-${aId} input[name="following"][value="false"]`).count() === 1);

    // B's own token, to read the API as B.
    await bPage.goto(base + '/settings/api');
    await bPage.fill('form.api-create-form input[name=name]', `${g.prefix} B`);
    const pass = bPage.locator('form.api-create-form input[name=password]');
    if (await pass.count()) await pass.fill(bPass);
    await Promise.all([bPage.waitForLoadState('load'), bPage.click('form.api-create-form [type=submit]')]);
    const bToken = await bPage.inputValue('#newTokenValue');
    const asB = async (p) => {
      const r = await fetch(`${base}/api/v1${p}`, { headers: { Authorization: `Bearer ${bToken}` } });
      return { status: r.status, json: r.status === 200 ? await r.json() : null };
    };
    const bMovie = await asB(`/ratings/movie/${PRIV}`);
    const bShow = await asB(`/ratings/tv/${SHOW}`);
    const bAll = await asB('/ratings');
    check('api', "B's token never reads A's private ratings", bMovie.status === 404 && bShow.status === 404 && bAll.status === 200
      && bAll.json.movies.length === 0 && bAll.json.tv.length === 0, `${bMovie.status} ${bShow.status} ${JSON.stringify(bAll.json).slice(0, 80)}`);
    await bPage.context().close();

    // ---------- What B sees, on every device ----------
    const feedLinks = (page, scope) => page.$$eval(`${scope} a[href^="/movie/"], ${scope} a[href^="/tv/"]`, (as) => as.map((a) => a.getAttribute('href')));
    const peopleCount = async (page) => {
      await page.goto(`${base}/community`);
      const row = page.locator('.person-row').filter({ has: page.locator(`a[href="/profile/${aId}"]`) });
      return Number(((await row.locator('.person-meta').textContent()) || '').replace(/\D/g, '') || 0);
    };
    async function asFollower(dev) {
      const page = await g.device(dev);
      const errors = g.watch(page, []);
      await loginAs(page, bUser, bPass);
      await page.goto(`${base}/community`);
      let links = await feedLinks(page, '#communityFeed');
      check(dev, "B's Activity: A's public rating, not the private ones", links.includes(`/movie/${PUB}`) && !links.includes(`/movie/${PRIV}`) && !links.includes(`/tv/${SHOW}`), links.join(' '));
      check(dev, 'no lock on anyone else\'s rows', await page.locator('#communityFeed .rating-private-lock').count() === 0);
      await g.shot(page, `${dev}-B-activity.png`);
      await page.goto(`${base}/profile/${aId}`);
      links = await feedLinks(page, 'body');
      check(dev, "A's profile as B sees it: no private ratings", links.includes(`/movie/${PUB}`) && !links.includes(`/movie/${PRIV}`) && !links.includes(`/tv/${SHOW}`), links.join(' '));
      const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      check(dev, 'profile fits the screen', overflow <= 0, `${overflow}px`);
      check(dev, 'no console or CSP errors (B)', errors.length === 0, errors.slice(0, 3).join(' | '));
      return page;
    }

    const bLaptop = await asFollower('laptop');
    const count = await peopleCount(bLaptop);
    // What others should count: A's movie ratings and rated seasons that are not private (the People rule).
    const own = await api.call('GET', '/ratings');
    const expected = own.movies.filter((m) => !m.isPrivate).length + own.tv.filter((t) => !t.isPrivate).reduce((n, t) => n + t.seasons.length, 0);
    const all = own.movies.length + own.tv.reduce((n, t) => n + t.seasons.length, 0);
    check('laptop', "People: A's count leaves out private ratings", count === expected && count < all, `${count} shown, ${expected} visible of ${all}`);

    // Live: flipping makes it appear / disappear for B on the next load.
    await api.call('PATCH', `/ratings/movie/${PRIV}`, { isPrivate: false });
    await bLaptop.goto(`${base}/community`);
    check('laptop', 'made visible (PATCH): B sees it at once', (await feedLinks(bLaptop, '#communityFeed')).includes(`/movie/${PRIV}`));
    check('laptop', "and A's People count goes up", await peopleCount(bLaptop) === count + 1);
    await api.call('PATCH', `/ratings/movie/${PRIV}`, { isPrivate: true });
    await bLaptop.goto(`${base}/community`);
    check('laptop', 'made private again: gone for B at once', !(await feedLinks(bLaptop, '#communityFeed')).includes(`/movie/${PRIV}`));
    check('laptop', 'People count back', await peopleCount(bLaptop) === count);

    for (const dev of ['iphone13', 'iphone375', 'iphone430']) await (await asFollower(dev)).context().close();

    // ---------- What A sees ----------
    async function asOwner(dev) {
      const page = await g.device(dev);
      const errors = g.watch(page, []);
      const touch = dev !== 'laptop';
      // Centered first: on a phone the fixed tab bar covers the bottom edge, where scrolling "into view" leaves it.
      const tap = async (loc) => {
        await loc.evaluate((el) => el.scrollIntoView({ block: 'center' }));
        return touch ? loc.tap() : loc.click();
      };
      await g.login(page);

      await page.goto(`${base}/community`);
      const ownRow = page.locator('#communityFeed > div > div').filter({ has: page.locator(`a[href="/movie/${PRIV}"]`) });
      check(dev, 'A sees their own private rating in Activity, with the lock', await ownRow.count() > 0 && await ownRow.first().locator('.rating-private-lock').count() === 1);

      await page.goto(`${base}/movie/${PRIV}`);
      check(dev, '"Your rating" shows the lock', await page.locator('#your-rating .rating-private-lock').isVisible());
      await tap(page.locator('.title-panel button.title-action.is-rated'));
      const box = page.locator('#ratePrivateMovie');
      await box.waitFor({ state: 'attached' });
      await page.waitForTimeout(300);
      check(dev, 'the rate modal opens with Private ticked', await box.isChecked());
      const label = page.locator('#rateMovieModal label.rating-private');
      await label.scrollIntoViewIfNeeded();
      const lb = await label.boundingBox();
      const vw = page.viewportSize().width;
      check(dev, 'the Private row fits and is big enough to tap', lb && lb.x >= 0 && lb.x + lb.width <= vw + 1 && lb.height >= 40, lb && `${Math.round(lb.x)}+${Math.round(lb.width)} of ${vw}, ${Math.round(lb.height)}px high`);
      await g.shot(page, `${dev}-A-modal.png`);
      if (dev === 'laptop') {
        // Untick and save: visible to B at once; tick again.
        await label.click();
        await Promise.all([page.waitForResponse((r) => r.url().includes('/movie/rate/update')), page.locator('#rateMovieModal button[type=submit].primary').click()]);
        await page.waitForTimeout(800);
        check(dev, 'unticked and saved in place: the lock is gone', await page.locator('#your-rating .rating-private-lock').count() === 0);
        check(dev, 'the API agrees', (await api.call('GET', `/ratings/movie/${PRIV}`)).isPrivate === false);
        await bLaptop.goto(`${base}/community`);
        check(dev, 'and B sees it right away', (await feedLinks(bLaptop, '#communityFeed')).includes(`/movie/${PRIV}`));
        await page.locator('.title-panel button.title-action.is-rated').click();
        await page.waitForTimeout(300);
        check(dev, 'the modal now opens unticked', !(await box.isChecked()));
        await label.click();
        await Promise.all([page.waitForResponse((r) => r.url().includes('/movie/rate/update')), page.locator('#rateMovieModal button[type=submit].primary').click()]);
        await page.waitForTimeout(800);
        check(dev, 'ticked and saved: private again, with the lock', await page.locator('#your-rating .rating-private-lock').isVisible()
          && (await api.call('GET', `/ratings/movie/${PRIV}`)).isPrivate === true);
      } else {
        await page.keyboard.press('Escape').catch(() => {});
      }

      await page.goto(`${base}/tv/${SHOW}`);
      check(dev, "the show's card shows the lock", await page.locator('#showRating .rating-private-lock').isVisible());
      // A rated season's card opens on a click on its header (tv-seasons.js, delegated on the document). Playwright's WebKit
      // only sends a tap's click to an element that listens itself, so it is clicked here, not tapped (real iPhones also
      // go by the header's cursor: pointer; see the report of 2026-12-19).
      const header = page.locator('#seasons .season-card.expandable .season-card-header').first();
      await header.evaluate((el) => el.scrollIntoView({ block: 'center' }));
      await header.click();
      await tap(page.locator('#seasons .season-card.expanded .edit-rating-btn').first());
      await page.waitForTimeout(300);
      check(dev, 'the season modal opens with Private ticked', await page.locator('#ratePrivateSeason').isChecked());
      await page.keyboard.press('Escape').catch(() => {});

      // The poster picker on A's list.
      await page.goto(`${base}/list/${list.id}`);
      const stack = page.locator(`[data-tile-actions][data-key="movie:${TILE}"]`).first();
      const openPicker = async () => {
        if (touch) {
          await tap(stack.locator('[data-tile-menu]'));
          await tap(page.locator('.tile-menu [data-menu-act="rate"]'));
        } else {
          // With a mouse the ★ shows on hover of the poster.
          await page.locator('.list-item').filter({ has: stack }).first().hover();
          await stack.locator('a.tile-rate').click();
        }
        await page.locator('[data-rate-pop]:not([hidden])').waitFor();
      };
      const pickerBox = page.locator('[data-rate-pop] [data-pop-private]');
      const lock = stack.locator('a.tile-rate .tile-rate-lock');
      if (dev === 'laptop') {
        await openPicker();
        check(dev, 'picker: Private starts unticked on an unrated title', !(await pickerBox.isChecked()));
        await pickerBox.check();
        await Promise.all([page.waitForResponse((r) => r.url().includes('/movie/rate/tile')), page.locator('[data-rate-pop] .tile-rate-score-btn[value="7"]').click()]);
        await page.waitForTimeout(500);
        const saved = await api.call('GET', `/ratings/movie/${TILE}`);
        check(dev, 'picker: ticked, then 7 saves a private rating', saved.isPrivate === true && saved.score === 7);
        check(dev, 'picker: the chip shows the lock', await lock.count() === 1);
        await g.shot(page, `${dev}-A-tile-lock.png`);
        await openPicker();
        check(dev, 'picker: reopened, Private is ticked', await pickerBox.isChecked());
        await Promise.all([page.waitForResponse((r) => r.url().includes('/rating/privacy')), pickerBox.uncheck()]);
        await page.waitForTimeout(400);
        check(dev, 'picker: unticking on a rated title saves at once', (await api.call('GET', `/ratings/movie/${TILE}`)).isPrivate === false && await lock.count() === 0);
        await page.keyboard.press('Escape').catch(() => {});
      } else {
        await openPicker();
        const was = await pickerBox.isChecked();
        const row = page.locator('[data-rate-pop] label.tile-rate-private');
        const rb = await row.boundingBox();
        const vw = page.viewportSize().width;
        const vh = page.viewportSize().height;
        check(dev, 'picker sheet: the Private row is on screen and tappable', rb && rb.x >= 0 && rb.x + rb.width <= vw + 1 && rb.y + rb.height <= vh && rb.height >= 30, rb && JSON.stringify({ x: Math.round(rb.x), w: Math.round(rb.width), y: Math.round(rb.y), h: Math.round(rb.height) }));
        await g.shot(page, `${dev}-A-picker.png`);
        await Promise.all([page.waitForResponse((r) => r.url().includes('/rating/privacy')), row.tap()]);
        await page.waitForTimeout(500);
        check(dev, 'picker: a tap on Private flips the rated title at once', (await api.call('GET', `/ratings/movie/${TILE}`)).isPrivate === !was && (await lock.count() === 1) === !was);
        await Promise.all([page.waitForResponse((r) => r.url().includes('/rating/privacy')), row.tap()]);
        await page.waitForTimeout(500);
        check(dev, 'picker: and back', (await api.call('GET', `/ratings/movie/${TILE}`)).isPrivate === was);
      }
      check(dev, 'no console or CSP errors (A)', errors.length === 0, errors.slice(0, 3).join(' | '));
      await page.context().close();
    }

    for (const dev of ['laptop', 'iphone13', 'iphone375', 'iphone430']) await asOwner(dev);
    await bLaptop.context().close();
    check('laptop', 'no console or CSP errors (admin page)', adminErrors.length === 0, adminErrors.slice(0, 3).join(' | '));
  } finally {
    // ---------- Put A's ratings back, delete B ----------
    try {
      for (const [key, b] of Object.entries(before)) {
        const [type, id] = key.split(':');
        if (type === 'movie') {
          if (b.rating) {
            const body = b.rating.mode === 'detailed' && b.rating.categories ? { ...b.rating.categories } : { score: b.rating.score };
            await api.call('PUT', `/ratings/movie/${id}`, { ...body, reviewTitle: b.rating.reviewTitle || '', reviewText: b.rating.reviewText || '', isPrivate: !!b.rating.isPrivate });
          } else await api.call('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]);
        } else {
          for (const s of [1, 2]) await api.call('DELETE', `/ratings/tv/${id}/seasons/${s}`, undefined, [204, 404]);
          await api.call('DELETE', `/ratings/tv/${id}`, undefined, [204, 404]);
          if (b.rating) {
            for (const s of b.rating.seasons || []) {
              const body = s.mode === 'detailed' && s.categories ? { ...s.categories } : { score: s.score };
              await api.call('PUT', `/ratings/tv/${id}/seasons/${s.season}`, { ...body, reviewTitle: s.reviewTitle || '', reviewText: s.reviewText || '' });
            }
            if (b.rating.showScore != null) await api.call('PUT', `/ratings/tv/${id}`, { score: b.rating.showScore });
            await api.call('PATCH', `/ratings/tv/${id}`, { isPrivate: !!b.rating.isPrivate }, [200, 404]);
          }
        }
        await api.call('DELETE', `/statuses/${type}/${id}`, undefined, [204, 404]);
        const s = b.status;
        if (s && s.status && s.status !== 'want_to_watch') await api.call('PUT', `/statuses/${type}/${id}`, { status: s.status });
        if (s && (s.onWatchlist || s.status === 'want_to_watch')) await api.call('PUT', `/watchlist/${type}/${id}`);
      }
    } catch (e) { check('cleanup', "put A's ratings back", false, e.message); }
    try {
      if (bId) {
        // B unfollows A first: deleting an account that follows someone fails (docs/bugs-and-issues.md, Open).
        const bAgain = await g.device('laptop');
        await bAgain.goto(base + '/login');
        await bAgain.fill('input[name="username"]', bUser);
        await bAgain.fill('input[name="password"]', bPass);
        await Promise.all([bAgain.waitForURL((u) => !u.pathname.startsWith('/login')), bAgain.click('form[action="/login/process"] [type=submit]')]);
        await bAgain.goto(`${base}/profile/${bId}`);
        await bAgain.evaluate(async (id) => {
          const csrf = document.querySelector('input[name="_csrf"]');
          await fetch('/user/follow/set', { method: 'POST', body: new URLSearchParams({ _csrf: csrf.value, id: String(id), following: 'false' }), credentials: 'same-origin' });
        }, (await api.call('GET', '/me')).id);
        await bAgain.context().close();
        await admin.goto(`${base}/admin/configuration`);
        const ok = await admin.evaluate(async (id) => {
          const csrf = document.querySelector('input[name="_csrf"]');
          const r = await fetch(`/admin/users/${id}/delete`, { method: 'POST', body: new URLSearchParams({ _csrf: csrf.value }), credentials: 'same-origin' });
          return r.ok;
        }, bId);
        check('cleanup', 'account B deleted', ok);
      }
    } catch (e) { check('cleanup', 'delete account B', false, e.message); }
    await admin.context().close().catch(() => {});
  }
});
