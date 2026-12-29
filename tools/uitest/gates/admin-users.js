#!/usr/bin/env node
// Release gate (2026-12-28, user: "have user settings be under its own button users, with search bar and pagination for
// users" and "user settings under admin should also allow changing users photo"): Admin > Users.
//   - Three tabs (Configuration, Users, Usage) on all three pages; Configuration no longer lists accounts.
//   - 22 throwaway accounts (made by the admin, deleted at the end) share a name prefix: searching it shows 20 on page 1
//     and 2 on page 2 (Next / Previous / page links, ?q=&page= in the URL); any capitals; the email matches too; a typed
//     `_` matches only itself; nothing matching shows the empty state.
//   - Edit and delete from page 2 come back to page 2 of the same search with the success message.
//   - The admin changes and removes an account's picture from its card (laptop and each iPhone), in place.
//   - Phones: the search box spans the width, cards stack, page links and buttons are at least 44px.
// Laptop (Chrome 1536x730 @1.25), iPhone 13 / 13 mini (375) / 14 Pro Max (430) in WebKit. No console or CSP errors,
// nothing wider than the screen.
//   node tools/uitest/gates/admin-users.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

runGate('admin-users', async (g) => {
  const { base, check, prefix } = g;
  const digits = prefix.replace(/\D/g, '').slice(-8);
  const stem = 'aug' + digits + 'x';
  const names = Array.from({ length: 22 }, (_, i) => stem + String(i + 1).padStart(2, '0'));
  const emailOf = (n) => `mail${digits}n${n.slice(-2)}@example.com`;
  const searchUrl = (q, page) => `${base}/admin/users?q=${encodeURIComponent(q)}${page ? `&page=${page}` : ''}`;

  const admin = await g.device('laptop');
  const adminErrors = g.watch(admin, []);
  await g.login(admin);
  const ids = {};

  /** id of the card showing `name` on the current page, or null. */
  const idOn = (page, name) => page.evaluate((n) => {
    const card = [...document.querySelectorAll('.admin-user-card')].find((c) => (c.querySelector('h4')?.textContent || '').trim() === n);
    const link = card && card.querySelector('a[href^="/profile/"]');
    return link ? Number(link.getAttribute('href').split('/').pop()) : null;
  }, name);

  /** The card showing exactly `name`. */
  const cardOf = (page, name) => page.locator('.admin-user-card').filter({ has: page.locator('h4', { hasText: new RegExp(`^${name}$`) }) });

  /** A small photo drawn in the page (half red, half blue). */
  const photoOf = async (page) => Buffer.from(await page.evaluate(async () => {
    const c = document.createElement('canvas');
    c.width = 900; c.height = 600;
    const x = c.getContext('2d');
    x.fillStyle = '#d02020'; x.fillRect(0, 0, 450, 600);
    x.fillStyle = '#2020d0'; x.fillRect(450, 0, 450, 600);
    const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.9));
    const bytes = new Uint8Array(await blob.arrayBuffer());
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  }), 'base64');

  try {
    // ---------- setup: 22 accounts through the create form's own endpoint
    await admin.goto(base + '/admin/users');
    const made = await admin.evaluate(async ({ names, digits }) => {
      const form = document.querySelector('form[action="/admin/users/create"]');
      let ok = 0;
      for (const n of names) {
        const body = new URLSearchParams(new FormData(form));
        body.set('username', n); body.set('email', `mail${digits}n${n.slice(-2)}@example.com`);
        body.set('password', 'gate-pass-' + digits); body.set('role', 'USER');
        // The account's write limit (60 a minute) may be spent by the gates before this one: wait as told and retry.
        let r = await fetch(form.action, { method: 'POST', body, credentials: 'same-origin' });
        for (let tries = 0; r.status === 429 && tries < 5; tries++) {
          const wait = Math.min(Number(r.headers.get('Retry-After')) || 5, 30);
          await new Promise((done) => setTimeout(done, wait * 1000));
          r = await fetch(form.action, { method: 'POST', body, credentials: 'same-origin' });
        }
        if (r.ok) ok += 1;
      }
      return ok;
    }, { names, digits });
    check('setup', '22 throwaway accounts', made === 22, `${made} made`);
    // Those 22 writes (and the gates before this one, as the same admin) empty the account's write bucket, which refills at
    // one a second: let it refill before the edits, deletes and picture changes below.
    await new Promise((done) => setTimeout(done, 45000));

    // ---------- laptop
    const label = 'laptop';
    const tabs = async (page) => page.evaluate(() => [...document.querySelectorAll('.admin-tabs a')].map((a) => a.textContent.trim() + (a.classList.contains('active') ? '*' : '')).join(','));
    check(label, 'Users tab active, three tabs', (await tabs(admin)) === 'Configuration,Users*,Usage', await tabs(admin));
    await admin.goto(base + '/admin/configuration');
    check(label, 'Configuration: three tabs, no account list', (await tabs(admin)) === 'Configuration*,Users,Usage' && (await admin.locator('.user-card').count()) === 0, await tabs(admin));
    await admin.goto(base + '/admin/usage');
    check(label, 'Usage: three tabs', (await tabs(admin)) === 'Configuration,Users,Usage*', await tabs(admin));
    await admin.click('.admin-tabs a[href="/admin/users"]');
    await admin.waitForURL((u) => u.pathname === '/admin/users');

    // Search by typing in the box (any capitals) and pressing Enter.
    await admin.fill('#adminUsersQuery', stem.toUpperCase());
    await Promise.all([admin.waitForURL((u) => u.searchParams.get('q') === stem.toUpperCase()), admin.press('#adminUsersQuery', 'Enter')]);
    const count = (await admin.locator('.admin-users-count').textContent()).replace(/\s+/g, ' ').trim();
    check(label, 'the search matches any capitals, with a count', /22 accounts match/.test(count), count);
    check(label, '20 on the first page', (await admin.locator('.admin-user-card').count()) === 20);
    check(label, 'newest first', (await admin.locator('.admin-user-card h4').first().textContent()).trim() === names[21]);
    for (const n of names.slice(2)) ids[n] = await idOn(admin, n);
    await g.shot(admin, `${label}-1-page1.png`);

    await Promise.all([admin.waitForURL((u) => u.searchParams.get('page') === '2'), admin.click('.admin-pager a[rel=next]')]);
    check(label, 'Next goes to page 2 with the same search', new URL(admin.url()).searchParams.get('q') === stem.toUpperCase());
    check(label, 'page 2 holds the other 2', (await admin.locator('.admin-user-card').count()) === 2);
    check(label, 'page 2 is marked current', (await admin.locator('.admin-pager [aria-current=page]').textContent()).trim() === '2');
    for (const n of names.slice(0, 2)) ids[n] = await idOn(admin, n);
    await admin.reload();
    check(label, 'a reload keeps the search and page', (await admin.locator('.admin-user-card').count()) === 2 && (await admin.inputValue('#adminUsersQuery')) === stem.toUpperCase());
    await g.shot(admin, `${label}-2-page2.png`);

    // Edit from page 2: comes back to page 2 of the same search.
    const editTarget = names[0];
    await cardOf(admin, editTarget).locator('.open-edit-user').click();
    await admin.locator('#editUserModal #editEmail').waitFor({ state: 'visible' });
    await admin.fill('#editUserModal #editEmail', `edited${digits}@example.com`);
    const pwd = admin.locator('#editUserModal #currentPassword');
    if (await pwd.evaluate((e) => e.required)) await pwd.fill(g.password);
    await Promise.all([admin.waitForLoadState('load'), admin.click('#editUserForm [type=submit]')]);
    let u = new URL(admin.url());
    check(label, 'edit returns to page 2 of the search', u.pathname === '/admin/users' && u.searchParams.get('page') === '2' && u.searchParams.get('q') === stem.toUpperCase(), admin.url());
    check(label, 'edit: success message', await admin.locator('.feedback.success').isVisible(), (await admin.locator('.feedback').first().textContent().catch(() => '')).trim());
    check(label, 'edit: the new email shows', (await cardOf(admin, editTarget).locator('.user-card-info .date').textContent()).trim() === `edited${digits}@example.com`);

    // Delete from page 2 (the dialog is accepted): back to page 2, one fewer.
    const delTarget = names[1];
    await Promise.all([admin.waitForLoadState('load'), cardOf(admin, delTarget).locator('form.delete-user-form:not(.revoke-api-tokens-form) button').click()]);
    u = new URL(admin.url());
    check(label, 'delete returns to page 2 of the search', u.searchParams.get('page') === '2' && u.searchParams.get('q') === stem.toUpperCase(), admin.url());
    check(label, 'delete: success message, one card left', await admin.locator('.feedback.success').isVisible() && (await admin.locator('.admin-user-card').count()) === 1);
    delete ids[delTarget];

    // The email matches too; a typed `_` matches only itself; nothing matching shows the empty state.
    await admin.goto(searchUrl(`MAIL${digits}N05`));
    check(label, 'the search matches the email', (await admin.locator('.admin-user-card').count()) === 1 && (await admin.locator('.admin-user-card h4').textContent()).trim() === names[4]);
    await admin.goto(searchUrl(stem.slice(0, -1) + '_05'));
    check(label, 'a typed _ matches only itself', (await admin.locator('.admin-user-card').count()) === 0);
    check(label, 'the empty state shows', /No users match/.test(await admin.locator('.admin-users-empty').textContent()));
    await g.shot(admin, `${label}-3-empty.png`);

    // Picture: change and remove from the card, in place.
    const photo = await photoOf(admin);
    const picChange = async (page, lbl, name, touch) => {
      const id = ids[name];
      await page.goto(searchUrl(stem, 1));
      const sel = `#avatarEditor-${id}`;
      check(lbl, `${name}: the card has a picture menu`, (await page.locator(sel).count()) === 1);
      const tap = (loc) => (touch ? loc.tap() : loc.click());
      await tap(page.locator(`${sel} summary`));
      const menu = page.locator(`${sel} .avatar-editor-menu`);
      await menu.waitFor({ state: 'visible' });
      const mb = await menu.boundingBox();
      const vp = page.viewportSize();
      check(lbl, 'the picture menu opens inside the screen', mb.x >= 0 && mb.x + mb.width <= vp.width + 1, `${Math.round(mb.x)}..${Math.round(mb.x + mb.width)} of ${vp.width}`);
      const top = await page.evaluate((s) => {
        const m = document.querySelector(s + ' .avatar-editor-choose, ' + s + ' .avatar-choose');
        const r = m.getBoundingClientRect();
        const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
        return !!(hit && m.contains(hit));
      }, sel);
      check(lbl, 'the menu sits above the next card', top);
      if (lbl === 'laptop' || lbl === 'iphone13') await g.shot(page, `${lbl}-4-picture-menu.png`);
      await page.setInputFiles(`${sel} .avatar-file`, { name: 'photo.jpg', mimeType: 'image/jpeg', buffer: photo });
      const img = page.locator(`${sel} img.avatar-photo`);
      await img.waitFor({ state: 'visible', timeout: 30000 });
      const src = await img.getAttribute('src');
      check(lbl, `${name}: picture changed in place`, new RegExp(`^/avatar/${id}\\?v=[0-9a-f]{16}$`).test(src || '') && new URL(page.url()).searchParams.get('q') === stem, src);
      const toast = await page.locator('.inplace-toast.visible').textContent().catch(() => '');
      check(lbl, 'a toast confirms the change', /Profile picture updated/.test(toast || ''), (toast || '').trim());
      const size = await page.evaluate(async (s) => {
        const r = await fetch(s, { credentials: 'same-origin' });
        const bmp = await createImageBitmap(await r.blob());
        return `${r.status} ${bmp.width}x${bmp.height}`;
      }, src);
      check(lbl, 'stored as the usual 256 px square', size === '200 256x256', size);
      if (lbl === 'laptop' || lbl === 'iphone13') await g.shot(page, `${lbl}-5-picture-set.png`);
      await tap(page.locator(`${sel} summary`));
      await page.locator(`${sel} .avatar-remove-form button`).waitFor({ state: 'visible' });
      await tap(page.locator(`${sel} .avatar-remove-form button`));
      await page.locator(`${sel} span.avatar`).waitFor({ state: 'visible', timeout: 30000 });
      check(lbl, `${name}: picture removed, the initial is back`, (await page.locator(`${sel} span.avatar`).textContent()).trim() === name[0].toUpperCase());
      // Asked outside the page (the browser keeps its year-long copy, and a 404 in the page logs a console error).
      const gone = (await page.request.get(base + src)).status();
      check(lbl, 'the removed picture is gone', gone === 404, String(gone));
    };
    await picChange(admin, label, names[21], false);
    check(label, 'nothing wider than the screen', (await admin.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
    // The setup's account creations may get 429 (write limit) and wait it out: the browser logs those, they aren't the page's.
    const realErrors = adminErrors.filter((e) => !/status of 429/.test(e));
    check(label, 'no console or CSP errors', realErrors.length === 0, realErrors.slice(0, 3).join(' | '));

    // ---------- iPhones
    const phoneTargets = { iphone13: names[20], iphone375: names[19], iphone430: names[18] };
    for (const dev of ['iphone13', 'iphone375', 'iphone430']) {
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      await g.login(p);
      await p.goto(searchUrl(stem));
      const vp = p.viewportSize();
      const box = await p.locator('#adminUsersQuery').boundingBox();
      const form = await p.locator('.admin-users-search').boundingBox();
      check(dev, 'the search box spans the width (beside a Search button)', form.width >= vp.width - 56 && box.width >= form.width - 100, `form ${Math.round(form.width)} / box ${Math.round(box.width)} of ${vp.width}`);
      const clear = await p.locator('.admin-users-clear').boundingBox();
      check(dev, 'one ✕ inside the box, 44px', clear && clear.width >= 44 && clear.height >= 44 && clear.x + clear.width <= box.x + box.width + 1);
      check(dev, 'the search box is 44px tall and 16px text (no zoom)', box.height >= 44 && (await p.locator('#adminUsersQuery').evaluate((e) => getComputedStyle(e).fontSize)) === '16px');
      const cards = await p.locator('.admin-user-card').evaluateAll((els) => els.slice(0, 2).map((e) => { const r = e.getBoundingClientRect(); return [r.left, r.top, r.width]; }));
      check(dev, 'cards stack, one per row', cards.length === 2 && cards[1][1] > cards[0][1] && Math.abs(cards[0][0] - cards[1][0]) < 2 && cards[0][2] >= vp.width - 48, JSON.stringify(cards.map((c) => c.map(Math.round))));
      const small = await p.evaluate(() => [...document.querySelectorAll('.admin-pager .btn, .admin-user-actions button, .admin-user-actions a.btn, .admin-users-search button, .admin-users-create, .admin-user-card summary')]
        .filter((e) => e.offsetParent).map((e) => e.getBoundingClientRect()).filter((r) => r.height < 44 || r.width < 44).length);
      check(dev, 'page links and buttons are at least 44px', small === 0, `${small} smaller`);
      const pager = await p.locator('.admin-pager').boundingBox();
      check(dev, 'the page row fits on one line', pager && pager.height < 60, pager && `${Math.round(pager.height)}px`);
      await p.locator('.admin-pager').scrollIntoViewIfNeeded();
      if (dev !== 'iphone430') await g.shot(p, `${dev}-1-list.png`);
      await Promise.all([p.waitForURL((x) => x.searchParams.get('page') === '2'), p.locator('.admin-pager a[rel=next]').tap()]);
      check(dev, 'tapping Next shows page 2', (await p.locator('.admin-user-card').count()) === 1);
      await Promise.all([p.waitForURL((x) => !x.searchParams.get('page')), p.locator('.admin-pager a[rel=prev]').tap()]);
      check(dev, 'tapping Previous is back on page 1', (await p.locator('.admin-user-card').count()) === 20);
      check(dev, 'nothing wider than the screen', (await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)) <= 1);
      await picChange(p, dev, phoneTargets[dev], true);
      check(dev, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();
    }
  } finally {
    // Delete every throwaway account (searching the prefix, page 1 until none are left).
    let deleted = 0;
    for (let round = 0; round < 5; round++) {
      await admin.goto(searchUrl(stem));
      const n = await admin.evaluate(async () => {
        let k = 0;
        for (const form of document.querySelectorAll('.admin-user-card form.delete-user-form:not(.revoke-api-tokens-form)')) {
          const r = await fetch(form.action, { method: 'POST', body: new URLSearchParams(new FormData(form)), credentials: 'same-origin' });
          if (r.ok) k += 1;
        }
        return k;
      });
      deleted += n;
      if (!n) break;
    }
    await admin.goto(searchUrl(stem));
    const left = await admin.locator('.admin-user-card').count();
    check('cleanup', 'the throwaway accounts are deleted', left === 0, `${deleted} deleted, ${left} left`);
  }
});
