#!/usr/bin/env node
// Release gate (2026-12-20, user: "I want to be able to see prof picture of person on shared list even if im not logged
// in"): the list owner's picture beside "A list by {owner}" on a secret share link, signed out.
//   - A throwaway account (made by the admin, deleted at the end with its list and picture) shares a private list.
//   - With no picture, a signed-out visitor sees the owner's initial; the link's picture URL is a 404.
//   - With one, the visitor sees it through the link's own URL `/s/{token}/avatar?v=...` (a 256 px nosniff JPEG, cached a
//     year, private), round at 28 px, in line with the text; a signed-in visitor (the admin) too.
//   - `/avatar/{id}` still needs a login; turning the link off stops its picture URL at once.
//   - A shared official list (signed out) still names no owner and shows no picture (decisions: official lists read as
//     the site's).
// Laptop (Chrome 1536x730 @1.25), iPhone 13 / 13 mini (375) / 14 Pro Max (430) in WebKit. No console or CSP errors,
// nothing wider than the screen.
//   node tools/uitest/gates/share-avatar.js --base http://localhost:PORT [--out dir]
const crypto = require('crypto');
const { runGate } = require('../lib/gate');

const ITEMS = [['movie', 129], ['movie', 13], ['tv', 1399]]; // Spirited Away, Forrest Gump, Game of Thrones

runGate('share-avatar', async (g) => {
  const { base, check, prefix } = g;
  const name = 'shav' + prefix.replace(/\D/g, '').slice(-8);
  const password = 'gate-' + crypto.randomBytes(9).toString('base64url');
  let userId = null;

  // A shared official list (the admin's), to check its signed-out page still shows no owner.
  const official = await g.api.list('official', ITEMS);
  await g.api.call('PATCH', `/lists/${official.id}`, { isOfficial: true, isPublic: true, officialCategory: 'best' });

  const admin = await g.device('laptop');
  const adminErrors = g.watch(admin, []);
  await g.login(admin);

  // The throwaway account, made through Admin > Users.
  await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
  const created = await admin.evaluate(async ({ name, password }) => {
    const form = document.querySelector('form[action="/admin/users/create"]');
    const body = new URLSearchParams(new FormData(form));
    body.set('username', name); body.set('email', `${name}@example.com`); body.set('password', password); body.set('role', 'USER');
    const r = await fetch(form.action, { method: 'POST', body, credentials: 'same-origin' });
    return r.ok;
  }, { name, password });
  await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
  userId = await admin.evaluate((name) => {
    const card = [...document.querySelectorAll('.user-card')].find((c) => (c.querySelector('h4')?.textContent || '').trim() === name);
    const link = card && card.querySelector('a[href^="/profile/"]');
    return link ? Number(link.getAttribute('href').split('/').pop()) : null;
  }, name);
  check('setup', 'a throwaway account', created && userId, `${name} #${userId}`);
  if (!userId) return;

  try {
    // Signed in as the throwaway account: an API token (kept in memory; deleted with the account).
    const owner = await g.device('laptop');
    await owner.goto(base + '/login');
    await owner.fill('input[name="username"]', name);
    await owner.fill('input[name="password"]', password);
    await Promise.all([owner.waitForURL((u) => !u.pathname.startsWith('/login')), owner.click('form[action="/login/process"] [type=submit]')]);
    await owner.goto(base + '/settings/api');
    await owner.fill('form.api-create-form input[name=name]', prefix);
    const pass = owner.locator('form.api-create-form input[name=password]');
    if (await pass.count()) await pass.fill(password);
    await Promise.all([owner.waitForLoadState('load'), owner.click('form.api-create-form [type=submit]')]);
    const token = await owner.inputValue('#newTokenValue');
    check('setup', 'an API token for the account', /^rl_/.test(token || ''));
    const call = async (method, path, body, type = 'application/json') => {
      const r = await fetch(`${base}/api/v1${path}`, {
        method,
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': type },
        body: body === undefined ? undefined : (Buffer.isBuffer(body) ? body : JSON.stringify(body)),
      });
      const text = await r.text();
      if (r.status >= 300) throw new Error(`${method} ${path} -> ${r.status} ${text.slice(0, 200)}`);
      return text ? JSON.parse(text) : null;
    };
    const list = (await call('POST', '/lists', { name: `${prefix} private`, isPublic: false, items: ITEMS.map(([type, tmdbId]) => ({ type, tmdbId })) })).list;
    const sharePath = new URL((await call('POST', `/lists/${list.id}/share-link`)).shareLink).pathname;
    check('setup', 'a private list with a share link', /^\/s\/[A-Za-z0-9_-]{22}$/.test(sharePath), `list ${list.id}`);
    // A signed-out request (no cookies), redirects not followed.
    const anonGet = async (path) => {
      const ctx = await g.pw.request.newContext();
      try {
        const r = await ctx.get(base + path, { maxRedirects: 0 });
        return { status: r.status(), headers: r.headers(), location: r.headers().location || '', type: r.headers()['content-type'] || '', body: await r.body() };
      } finally { await ctx.dispose(); }
    };

    // ---- no picture yet: the initial (laptop, iPhone 13)
    for (const dev of ['laptop', 'iphone13']) {
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      await p.goto(base + sharePath);
      const owner = p.locator('.list-head .shared-owner');
      check(dev, 'no picture: the initial beside "A list by"', (await owner.locator('span.avatar').textContent()).trim() === name[0].toUpperCase() &&
        (await owner.locator('img').count()) === 0 && (await owner.textContent()).includes(`A list by ${name}`));
      await g.shot(p, `${dev}-1-initial.png`);
      check(dev, 'no picture: no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();
    }
    const noPicture = await anonGet(sharePath + '/avatar');
    check('signed-out', "no picture: the link's picture URL is a 404", noPicture.status === 404 && noPicture.body.length === 0, String(noPicture.status));

    // ---- give the account a picture (through the API): left half red, right half blue
    const b64 = await admin.evaluate(async () => {
      const c = document.createElement('canvas');
      c.width = 600; c.height = 600;
      const x = c.getContext('2d');
      x.fillStyle = '#d02020'; x.fillRect(0, 0, 300, 600);
      x.fillStyle = '#2020d0'; x.fillRect(300, 0, 300, 600);
      const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.9));
      const bytes = new Uint8Array(await blob.arrayBuffer());
      let s = '';
      for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
      return btoa(s);
    });
    const saved = await call('PUT', '/me/avatar', Buffer.from(b64, 'base64'), 'image/jpeg');
    check('setup', 'the account has a picture', saved && saved.version, saved && saved.avatarUrl);

    // ---- signed out: the picture, on the laptop and three iPhones
    let src = null;
    for (const dev of ['laptop', 'iphone13', 'iphone375', 'iphone430']) {
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      await p.goto(base + sharePath);
      const img = p.locator('.list-head .shared-owner img.avatar-photo');
      src = await img.getAttribute('src');
      check(dev, "the link's own picture URL", src === `${sharePath}/avatar?v=${saved.version}`, src);
      await p.waitForFunction(() => { const i = document.querySelector('.shared-owner img.avatar-photo'); return i && i.complete && i.naturalWidth > 0; }, null, { timeout: 15000 }).catch(() => {});
      const shown = await img.evaluate((i) => ({ w: i.naturalWidth, h: i.naturalHeight, radius: getComputedStyle(i).borderRadius }));
      check(dev, 'the picture loads (256 px)', shown.w === 256 && shown.h === 256, `${shown.w}x${shown.h}`);
      const ib = await img.boundingBox();
      const tb = await p.locator('.list-head .shared-owner > span').last().boundingBox();
      check(dev, 'round at 28 px, in line with "A list by"', Math.round(ib.width) === 28 && Math.round(ib.height) === 28 && shown.radius === '50%' &&
        Math.abs((ib.y + ib.height / 2) - (tb.y + tb.height / 2)) <= 3 && tb.x > ib.x + ib.width, `${Math.round(ib.width)}x${Math.round(ib.height)} at ${Math.round(ib.x)},${Math.round(ib.y)}; text at ${Math.round(tb.x)}`);
      const colours = await img.evaluate((i) => {
        const c = document.createElement('canvas');
        c.width = 256; c.height = 256;
        const x = c.getContext('2d');
        x.drawImage(i, 0, 0, 256, 256);
        const at = (px, py) => Array.from(x.getImageData(px, py, 1, 1).data.slice(0, 3));
        return { left: at(40, 128), right: at(215, 128) };
      });
      check(dev, "it is the owner's picture (red left, blue right)", colours.left[0] > 150 && colours.left[2] < 100 && colours.right[2] > 150 && colours.right[0] < 100, JSON.stringify(colours));
      const overflow = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      check(dev, 'nothing wider than the screen', overflow <= 1, `${overflow}px`);
      await g.shot(p, `${dev}-2-picture.png`);
      check(dev, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();
    }

    const served = await anonGet(src);
    check('signed-out', 'served as a JPEG', served.status === 200 && served.type === 'image/jpeg', `${served.status} ${served.type}`);
    const headers = served.headers;
    check('signed-out', 'cached a year (private, immutable), nosniff', /max-age=31536000/.test(headers['cache-control']) && /private/.test(headers['cache-control']) &&
      /immutable/.test(headers['cache-control']) && headers['x-content-type-options'] === 'nosniff', `${headers['cache-control']}; ${headers['x-content-type-options']}`);
    const direct = await anonGet(`/avatar/${userId}?v=${saved.version}`);
    check('signed-out', '/avatar/{id} still needs a login', direct.status === 302 && /\/login$/.test(direct.location) && direct.body.length === 0, `${direct.status} ${direct.location}`);

    // ---- signed in, someone else (the admin) sees it through the link too
    await admin.goto(base + sharePath);
    const adminImg = admin.locator('.list-head .shared-owner img.avatar-photo');
    check('admin', 'signed in: the same picture beside "A list by"', (await adminImg.getAttribute('src')) === src &&
      (await admin.locator('.site-header').count()) === 1);
    await g.shot(admin, 'laptop-3-signed-in.png');

    // ---- a shared official list, signed out: still no owner and no picture
    for (const dev of ['laptop', 'iphone13']) {
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      const requests = [];
      p.on('request', (r) => { if (/\/avatar(\/|\?|$)/.test(new URL(r.url()).pathname + new URL(r.url()).search)) requests.push(r.url()); });
      await p.goto(`${base}/list/${official.id}`);
      check(dev, 'official list signed out: the read-only page', (await p.locator('.share-public-bar').count()) === 1 && (await p.locator('.list-official-badge').count()) === 1);
      check(dev, 'official list signed out: no owner, no picture', (await p.locator('.shared-owner').count()) === 0 &&
        (await p.locator('.list-head .avatar').count()) === 0 && requests.length === 0, requests.join(' '));
      check(dev, 'official list: no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();
    }

    // ---- link off: its picture URL stops at once
    await call('DELETE', `/lists/${list.id}/share-link`);
    const off = await anonGet(src);
    check('signed-out', 'link turned off: its picture URL is a 404', off.status === 404 && off.body.length === 0, String(off.status));
    check('admin', 'no console or CSP errors (admin laptop)', adminErrors.length === 0, adminErrors.slice(0, 3).join(' | '));
    await owner.context().close();
  } finally {
    // Delete the throwaway account (its list, token and picture go with it, ON DELETE CASCADE).
    await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
    const deleted = await admin.evaluate(async (id) => {
      const form = document.querySelector(`form[action^="/admin/users/${id}/delete"]`);
      if (!form) return false;
      const r = await fetch(form.action, { method: 'POST', body: new URLSearchParams(new FormData(form)), credentials: 'same-origin' });
      return r.ok;
    }, userId);
    await admin.goto(base + '/admin/users?q=' + encodeURIComponent(name));
    const left = await admin.locator(`.user-card a[href="/profile/${userId}"]`).count();
    check('cleanup', 'the throwaway account is deleted', deleted && left === 0);
  }
});
