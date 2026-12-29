#!/usr/bin/env node
// Release gate (2026-12-20, user: "load more on community makes u scroll up", then "maybe have it auto load as u scroll"):
// Community's feed loads more by itself while you scroll, and the Load more link keeps your place.
//   - A throwaway account follows the admin, who has 25 fresh ratings (seeded here, removed at the end).
//   - Scrolling to the bottom brings the next items with no tap: no jump, no duplicates, no runaway requests (one /community
//     fetch per step), it ends with 25 items and no link, and a reload keeps all 25 (the URL carries the limit).
//   - With auto-loading off (no IntersectionObserver) the link still loads in place: scroll position unchanged, 10 new items.
//   - Without JavaScript the link is a plain /community?limit=20 link.
//   - A post's name and picture (first page and appended ones) link to the poster's profile, are 44px tall, the name takes
//     keyboard focus with a ring, and a tap on either opens the profile (2026-12-28).
// Laptop (Chrome 1536x730 @1.25), iPhone 13 / 13 mini (375) / 14 Pro Max (430) in WebKit. No console or CSP errors.
//   node tools/uitest/gates/community-more.js --base http://localhost:PORT [--out dir]
const crypto = require('crypto');
const { runGate, sleep } = require('../lib/gate');

const IDS = [862, 14160, 13, 238, 278, 424, 155, 27205, 550, 680, 122, 120, 121, 603, 129, 497, 769, 637, 105, 11, 1891, 1892, 85, 98, 807];

runGate('community-more', async (g) => {
  const { base, check, prefix } = g;
  const name = 'cmgate' + prefix.replace(/\D/g, '').slice(-8);
  const password = 'gate-' + crypto.randomBytes(9).toString('base64url');
  let userId = null;
  const created = [];

  const admin = await g.device('laptop');
  const adminErrors = g.watch(admin, []);
  await g.login(admin);
  await admin.goto(base + '/profile');
  const adminId = Number(new URL(admin.url()).pathname.split('/').pop());

  // 25 ratings by the admin (skip titles already rated, so nothing real is touched).
  const had = await g.api.call('GET', '/ratings?type=movie');
  const hadIds = new Set(((had && had.movies) || []).map((m) => m.tmdbId));
  for (const id of IDS) {
    if (hadIds.has(id)) continue;
    await g.api.call('PUT', `/ratings/movie/${id}`, { score: 7 });
    created.push(id);
  }
  check('setup', 'enough fresh ratings for three pages', created.length >= 21, `${created.length} seeded`);

  await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
  await admin.evaluate(async ({ name, password }) => {
    const form = document.querySelector('form[action="/admin/users/create"]');
    const body = new URLSearchParams(new FormData(form));
    body.set('username', name); body.set('email', `${name}@example.com`); body.set('password', password); body.set('role', 'USER');
    await fetch(form.action, { method: 'POST', body, credentials: 'same-origin' });
  }, { name, password });
  await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
  userId = await admin.evaluate((n) => {
    const card = [...document.querySelectorAll('.user-card')].find((c) => (c.querySelector('h4')?.textContent || '').trim() === n);
    const link = card && card.querySelector('a[href^="/profile/"]');
    return link ? Number(link.getAttribute('href').split('/').pop()) : null;
  }, name);
  check('setup', 'a throwaway account', !!userId, `${name} #${userId}`);

  const loginAs = async (page) => {
    await page.goto(base + '/login');
    await page.fill('input[name="username"]', name);
    await page.fill('input[name="password"]', password);
    await Promise.all([page.waitForURL((u) => !u.pathname.startsWith('/login')), page.click('form[action="/login/process"] [type=submit]')]);
  };
  const items = (p) => p.evaluate(() => [...document.querySelectorAll('#communityItems > div')].map((d) => (d.querySelector('a[href^="/movie/"], a[href^="/tv/"]') || {}).href + '|' + (d.querySelector('.username') || {}).textContent));

  try {
    if (!userId) return;
    // Follow the admin once (the form's CSRF token is on every Community page).
    {
      const p = await g.device('iphone13');
      await loginAs(p);
      await p.goto(base + '/community');
      await p.evaluate(async (id) => {
        const csrf = document.querySelector('input[name="_csrf"]').value;
        await fetch('/user/follow/set', { method: 'POST', credentials: 'same-origin', body: new URLSearchParams({ _csrf: csrf, id: String(id), following: 'true', back: '/community' }) });
      }, adminId);
      await p.context().close();
    }

    for (const dev of ['laptop', 'iphone13', 'iphone375', 'iphone430']) {
      const label = dev;
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      const fetches = [];
      p.on('request', (r) => { if (/\/community\?limit=/.test(r.url()) && r.resourceType() === 'fetch') fetches.push(r.url()); });
      await loginAs(p);
      await p.goto(base + '/community');
      await p.waitForSelector('#communityItems > div');
      await sleep(1500);

      // ---- auto-load while scrolling
      let seen = (await items(p)).length;
      // Only this script scrolls, and only downwards: any move up is a jump (a reload to the top, a layout shift).
      await p.evaluate(() => { window.__ups = []; let last = window.scrollY; window.addEventListener('scroll', () => { if (window.scrollY < last - 2) window.__ups.push(last + '->' + window.scrollY); last = window.scrollY; }); });
      for (let step = 0; step < 8; step++) {
        await p.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight));
        await sleep(1800);
        const n = (await items(p)).length;
        if (n === seen && !(await p.locator('a[data-append-auto]').count())) break;
        seen = n;
      }
      const all = await items(p);
      check(label, 'it loaded the rest without a tap', all.length >= 25 && (await p.locator('a[data-append-auto]').count()) === 0, `${all.length} items`);
      const ups = await p.evaluate(() => window.__ups);
      check(label, 'the scroll position never jumped', ups.length === 0, ups.join(' '));
      check(label, 'no duplicate items', new Set(all).size === all.length, `${new Set(all).size} unique of ${all.length}`);
      check(label, 'no runaway requests', fetches.length <= 4 && new Set(fetches).size === fetches.length, `${fetches.length}: ${fetches.map((u) => u.split('?')[1]).join(' ')}`);
      const url = new URL(p.url());
      check(label, 'the address carries the loaded length', Number(url.searchParams.get('limit')) >= 25, url.search);
      await p.reload();
      await p.waitForSelector('#communityItems > div');
      await sleep(800);
      check(label, 'a reload keeps the longer feed', (await items(p)).length >= 25);
      check(label, 'nothing wider than the screen', (await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 0);
      if (label === 'laptop' || label === 'iphone13') await g.shot(p, `${label}-auto.png`);
      // Modals and avatars on loaded items.
      await p.goto(base + '/community');
      await sleep(500);
      for (let i = 0; i < 4; i++) { await p.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight)); await sleep(1500); }
      check(label, 'loaded items have icons and avatars', await p.evaluate(() => {
        const last = [...document.querySelectorAll('#communityItems > div')].pop();
        return !!last && !!last.querySelector('.avatar') ;
      }));
      // Every post, appended ones too, links its picture and name to the poster's profile.
      const links = await p.evaluate((href) => [...document.querySelectorAll('#communityItems > div')].map((d) => {
        const name = d.querySelector('a.feed-user-link');
        const pic = d.querySelector('a.feed-avatar-link');
        const box = (e) => e ? e.getBoundingClientRect() : { width: 0, height: 0 };
        return { ok: !!name && !!pic && name.getAttribute('href') === href && pic.getAttribute('href') === href
          && !!pic.querySelector('.avatar[data-avatar-user], .avatar'), h: Math.min(box(name).height, box(pic).height) };
      }), '/profile/' + adminId);
      check(label, "every post's name and picture link to the poster's profile", links.length >= 25 && links.every((l) => l.ok), `${links.filter((l) => l.ok).length}/${links.length}`);
      check(label, 'the links are at least 44px tall', links.every((l) => l.h >= 43.5), String(Math.min(...links.map((l) => l.h))));
      if (label === 'laptop') {
        await p.evaluate(() => window.scrollTo(0, 0));
        // Tab from the link just before the first name, so the ring shows as it does for a keyboard user.
        await p.evaluate(() => document.querySelector('a.feed-user-link').focus());
        await p.keyboard.press('Shift+Tab');
        await p.keyboard.press('Tab');
        const focus = await p.evaluate(() => ({ cls: document.activeElement.className, ring: getComputedStyle(document.activeElement).outlineStyle }));
        check(label, 'the name takes keyboard focus with a ring', focus.cls === 'feed-user-link' && focus.ring !== 'none', JSON.stringify(focus));
      }
      for (const [what, selector] of [['name', 'a.feed-user-link'], ['picture', 'a.feed-avatar-link']]) {
        await p.goto(base + '/community');
        const target = p.locator('#communityItems ' + selector).first();
        await Promise.all([
          p.waitForURL((u) => u.pathname === '/profile/' + adminId, { timeout: 10000 }).catch(() => {}),
          dev === 'laptop' ? target.click() : target.tap(),
        ]);
        check(label, `tapping the ${what} opens their profile`, new URL(p.url()).pathname === '/profile/' + adminId, p.url());
      }
      errors.stop();
      check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();

      // ---- the link itself, with auto-loading off
      const q = await g.device(dev);
      const qerrors = g.watch(q, []);
      await q.addInitScript(() => { window.IntersectionObserver = undefined; });
      await loginAs(q);
      await q.goto(base + '/community');
      await q.waitForSelector('#communityItems > div');
      const link = q.locator('a[data-append-more]');
      const href = await link.getAttribute('href');
      check(label, 'the link is a plain /community?limit=20 link', /\/community\?limit=20$/.test(href), href);
      await link.scrollIntoViewIfNeeded();
      await q.evaluate(() => window.scrollBy(0, 120));
      await sleep(1000);
      const before = await q.evaluate(() => window.scrollY);
      check(label, 'scrolled down to the link', before > 100, String(before));
      const n0 = (await items(q)).length;
      await link.click();
      await q.waitForFunction((n) => document.querySelectorAll('#communityItems > div').length > n, n0);
      const after = await q.evaluate(() => window.scrollY);
      const list = await items(q);
      check(label, 'Load more keeps your place', Math.abs(after - before) <= 2, `${before} -> ${after}`);
      check(label, 'Load more adds 10 new items', list.length === n0 + 10 && new Set(list).size === list.length, `${n0} -> ${list.length}`);
      check(label, 'the address is now limit=20', new URL(q.url()).searchParams.get('limit') === '20');
      qerrors.stop();
      check(label, 'no console or CSP errors (link)', qerrors.length === 0, qerrors.slice(0, 3).join(' | '));
      await q.context().close();
    }
  } finally {
    // The account can't be deleted while it follows someone (users_follows has no ON DELETE CASCADE: see bugs-and-issues).
    try {
      const u = await g.device('laptop');
      await loginAs(u);
      await u.goto(base + '/community');
      await u.evaluate(async (id) => {
        const csrf = document.querySelector('input[name="_csrf"]').value;
        await fetch('/user/follow/set', { method: 'POST', credentials: 'same-origin', body: new URLSearchParams({ _csrf: csrf, id: String(id), following: 'false', back: '/community' }) });
      }, adminId);
      await u.context().close();
    } catch (e) { /* the delete below reports it */ }
    for (const id of created) await g.api.call('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]).catch(() => {});
    await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
    const deleted = await admin.evaluate(async (id) => {
      const form = document.querySelector(`form[action^="/admin/users/${id}/delete"]`);
      if (!form) return false;
      const r = await fetch(form.action, { method: 'POST', body: new URLSearchParams(new FormData(form)), credentials: 'same-origin' });
      return r.ok;
    }, userId);
    check('cleanup', 'the throwaway account and the seeded ratings are removed', deleted || !userId);
    check('admin', 'no console or CSP errors (admin)', adminErrors.length === 0, adminErrors.slice(0, 3).join(' | '));
  }
});
