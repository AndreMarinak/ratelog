#!/usr/bin/env node
// Release gate (2026-12-19, user: "I want to be able to upload profile pictures, limit photo size or we auto size it down
// is better"): profile pictures, end to end.
//   - A throwaway account (made by the admin, deleted at the end) uploads a real-sized photo (4032 x 3024 JPEG, several
//     MB, sideways by its EXIF orientation, with a GPS tag) from its profile, on the laptop and three iPhones.
//   - The browser shrinks it before upload (only a few dozen KB leave the phone), the server stores a 256 px square JPEG
//     turned upright, without EXIF, served with year-long private caching and nosniff.
//   - It shows on the profile header and in the header menu (laptop link, iPhone sheet); the admin (another account) sees
//     it in Community > People, the people search, Admin > Users and on the profile, on the laptop and an iPhone.
//   - Remove brings the initial back; signed out, the picture's URL goes to the login page.
//   - Without JavaScript the plain form still uploads (the server shrinks it) and strips EXIF.
// Laptop (Chrome 1536x730 @1.25), iPhone 13 / 13 mini (375) / 14 Pro Max (430) in WebKit. No console or CSP errors,
// nothing wider than the screen.
//   node tools/uitest/gates/avatars.js --base http://localhost:PORT [--out dir]
const crypto = require('crypto');
const { runGate } = require('../lib/gate');

/** JPEG bytes with an EXIF APP1 (orientation + a GPS-looking description) spliced in after SOI. */
function withExif(jpeg, orientation) {
  const secret = Buffer.from('GPS 51.5007N 0.1246W\0', 'latin1');
  const tiff = Buffer.alloc(38 + secret.length);
  tiff.write('MM', 0, 'latin1'); tiff.writeUInt16BE(42, 2); tiff.writeUInt32BE(8, 4);
  tiff.writeUInt16BE(2, 8);
  tiff.writeUInt16BE(0x0112, 10); tiff.writeUInt16BE(3, 12); tiff.writeUInt32BE(1, 14); tiff.writeUInt16BE(orientation, 18);
  tiff.writeUInt16BE(0x010e, 22); tiff.writeUInt16BE(2, 24); tiff.writeUInt32BE(secret.length, 26); tiff.writeUInt32BE(38, 30);
  tiff.writeUInt32BE(0, 34);
  secret.copy(tiff, 38);
  const payload = Buffer.concat([Buffer.from('Exif\0\0', 'latin1'), tiff]);
  const head = Buffer.from([0xff, 0xe1, (payload.length + 2) >> 8, (payload.length + 2) & 0xff]);
  return Buffer.concat([jpeg.subarray(0, 2), head, payload, jpeg.subarray(2)]);
}

/** Width x height from a JPEG's SOF marker. */
function jpegSize(buf) {
  let i = 2;
  while (i + 9 < buf.length) {
    if (buf[i] !== 0xff) return null;
    const m = buf[i + 1];
    if (m >= 0xc0 && m <= 0xcf && m !== 0xc4 && m !== 0xc8 && m !== 0xcc) return [buf.readUInt16BE(i + 7), buf.readUInt16BE(i + 5)];
    i += 2 + buf.readUInt16BE(i + 2);
  }
  return null;
}

runGate('avatars', async (g) => {
  const { base, check, prefix } = g;
  const name = 'avgate' + prefix.replace(/\D/g, '').slice(-8);
  const password = 'gate-' + crypto.randomBytes(9).toString('base64url');
  let userId = null;

  const admin = await g.device('laptop');
  const adminErrors = g.watch(admin, []);
  await g.login(admin);

  // A real-sized phone photo, drawn in Chrome: 4032 x 3024, top half red, bottom half blue, grainy like a photo.
  await admin.goto(base + '/profile');
  const b64 = await admin.evaluate(async () => {
    const c = document.createElement('canvas');
    c.width = 4032; c.height = 3024;
    const x = c.getContext('2d');
    const img = x.createImageData(c.width, c.height);
    const d = img.data;
    let seed = 7;
    for (let p = 0, i = 0; p < c.width * c.height; p++, i += 4) {
      seed = (seed * 1103515245 + 12345) & 0x7fffffff;
      const n = (seed % 64) - 32;
      const top = p < (c.width * c.height) / 2;
      d[i] = (top ? 208 : 32) + n; d[i + 1] = 32 + n; d[i + 2] = (top ? 32 : 208) + n; d[i + 3] = 255;
    }
    x.putImageData(img, 0, 0);
    const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.95));
    const bytes = new Uint8Array(await blob.arrayBuffer());
    let s = '';
    for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
    return btoa(s);
  });
  // Orientation 6: stored landscape, shown turned clockwise, so upright it is portrait with the red half on the right.
  const photo = withExif(Buffer.from(b64, 'base64'), 6);
  check('setup', 'a big photo with EXIF orientation and GPS', photo.length > 2 * 1024 * 1024, `${(photo.length / 1048576).toFixed(1)} MB, over the 2 MB upload limit`);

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

  const loginAs = async (page) => {
    await page.goto(base + '/login');
    await page.fill('input[name="username"]', name);
    await page.fill('input[name="password"]', password);
    await Promise.all([page.waitForURL((u) => !u.pathname.startsWith('/login')), page.click('form[action="/login/process"] [type=submit]')]);
  };

  try {
    for (const [dev, label] of [['laptop', 'laptop'], ['iphone13', 'iphone13'], ['iphone375', 'iphone375'], ['iphone430', 'iphone430']]) {
      const p = await g.device(dev);
      const errors = g.watch(p, []);
      const touch = dev !== 'laptop';
      const tap = (loc) => (touch ? loc.tap() : loc.click());
      const overflow = () => p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      await loginAs(p);
      await p.goto(base + '/profile');
      check(label, 'your profile', new URL(p.url()).pathname === `/profile/${userId}`, p.url());

      // ---- before: the initial, and the camera badge
      const toggle = p.locator('#avatarEditor summary');
      check(label, 'no picture yet: the initial', (await p.locator('#avatarEditor span.avatar').textContent()).trim() === name[0].toUpperCase());
      check(label, 'the camera badge shows', await p.locator('#avatarEditor .avatar-editor-badge svg').isVisible());
      if (label === 'laptop' || label === 'iphone13') await g.shot(p, `${label}-1-before.png`);

      // ---- the menu
      await tap(toggle);
      const menu = p.locator('#avatarEditor .avatar-editor-menu');
      await menu.waitFor({ state: 'visible' });
      const mb = await menu.boundingBox();
      const vp = p.viewportSize();
      check(label, 'the menu opens inside the screen', mb.x >= 0 && mb.x + mb.width <= vp.width + 1, `${Math.round(mb.x)}..${Math.round(mb.x + mb.width)} of ${vp.width}`);
      const chooseBox = await p.locator('#avatarEditor .avatar-choose').boundingBox();
      check(label, '"Choose a photo" is big enough to tap', chooseBox.height >= 44, `${Math.round(chooseBox.height)}px`);
      if (label === 'laptop' || label === 'iphone13') await g.shot(p, `${label}-2-menu.png`);

      // ---- upload the big photo
      await p.setInputFiles('#avatarEditor .avatar-file', { name: 'IMG_4032.JPG', mimeType: 'image/jpeg', buffer: photo });
      const img = p.locator('#avatarEditor img.avatar-photo');
      await img.waitFor({ state: 'visible', timeout: 30000 });
      await p.waitForFunction(() => { const i = document.querySelector('#avatarEditor img.avatar-photo'); return i && i.complete && i.naturalWidth > 0; });
      const sent = Number(await p.evaluate(() => document.documentElement.dataset.avatarSentBytes || 0));
      check(label, 'the browser shrank the photo before upload', sent > 0 && sent < 200 * 1024, `${(photo.length / 1048576).toFixed(1)} MB -> ${(sent / 1024).toFixed(0)} KB sent`);
      const toast = await p.locator('.inplace-toast.visible').textContent().catch(() => '');
      check(label, 'a toast confirms', /Profile picture updated/.test(toast || ''), (toast || '').trim());
      check(label, 'saved in place (no reload, menu closed)', !(await p.locator('#avatarEditor').getAttribute('open')));

      const src = await img.getAttribute('src');
      check(label, 'a versioned URL', new RegExp(`^/avatar/${userId}\\?v=[0-9a-f]{16}$`).test(src), src);
      const served = await p.evaluate(async (src) => {
        const r = await fetch(src, { credentials: 'same-origin' });
        const bytes = new Uint8Array(await r.arrayBuffer());
        let s = '';
        for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
        return { status: r.status, type: r.headers.get('content-type'), cache: r.headers.get('cache-control'), nosniff: r.headers.get('x-content-type-options'), size: bytes.length, b64: btoa(s) };
      }, src);
      const stored = Buffer.from(served.b64, 'base64');
      const dims = jpegSize(stored);
      check(label, 'stored: a 256 px JPEG of a few KB', served.status === 200 && served.type === 'image/jpeg' && dims && dims[0] === 256 && dims[1] === 256 && served.size < 40000,
        `${served.status} ${served.type} ${dims && dims.join('x')} ${(served.size / 1024).toFixed(1)} KB`);
      check(label, 'cached a year (private, immutable), nosniff', /max-age=31536000/.test(served.cache) && /private/.test(served.cache) && /immutable/.test(served.cache) && served.nosniff === 'nosniff', `${served.cache}; ${served.nosniff}`);
      check(label, 'no EXIF and no GPS in what is stored', !stored.includes(Buffer.from('Exif')) && !stored.includes(Buffer.from('GPS')));
      const colours = await p.evaluate(() => {
        const i = document.querySelector('#avatarEditor img.avatar-photo');
        const c = document.createElement('canvas');
        c.width = 256; c.height = 256;
        const x = c.getContext('2d');
        x.drawImage(i, 0, 0, 256, 256);
        const at = (px, py) => Array.from(x.getImageData(px, py, 1, 1).data.slice(0, 3));
        return { left: at(25, 128), right: at(230, 128) };
      });
      check(label, 'turned upright by its EXIF (red on the right, blue on the left)',
        colours.right[0] > 150 && colours.right[2] < 100 && colours.left[2] > 150 && colours.left[0] < 100, JSON.stringify(colours));
      const ib = await img.boundingBox();
      check(label, 'shown round at 80 px on the profile', Math.round(ib.width) === 80 && Math.round(ib.height) === 80 &&
        (await img.evaluate((e) => getComputedStyle(e).borderRadius)) === '50%', `${Math.round(ib.width)}x${Math.round(ib.height)}`);
      await g.shot(p, `${label}-3-after.png`);

      // ---- the header menu
      if (!touch) {
        const nav = p.locator('.nav-auth .nav-profile-link img.nav-avatar');
        check(label, 'the header shows your picture', await nav.isVisible() && (await nav.getAttribute('src')) === src);
      } else {
        await tap(p.locator('#btnNavSettings'));
        const item = p.locator('#navSettingsSheet .nav-sheet-item img.nav-avatar');
        await item.waitFor({ state: 'visible' });
        check(label, 'the phone menu shows your picture', (await item.getAttribute('src')) === src);
        await p.waitForTimeout(500); // the sheet slides up
        if (label === 'iphone13') await g.shot(p, `${label}-4-menu-sheet.png`);
        await tap(p.locator('#btnNavSettingsClose'));
        await p.locator('#navSettingsSheet').waitFor({ state: 'hidden' });
      }
      // The picture stays after a reload, and on another page's header.
      await p.goto(base + '/lists');
      const navAgain = touch ? '#navSettingsSheet .nav-sheet-item img.nav-avatar' : '.nav-auth img.nav-avatar';
      check(label, 'still there on another page', (await p.locator(navAgain).getAttribute('src')) === src);
      check(label, 'nothing wider than the screen', (await overflow()) <= 1, `${await overflow()}px`);

      // ---- another account sees it (the admin), laptop and iPhone 13
      if (label === 'laptop' || label === 'iphone13') {
        const other = label === 'laptop' ? admin : await g.device('iphone13');
        const otherErrors = label === 'laptop' ? adminErrors : g.watch(other, []);
        if (label !== 'laptop') await g.login(other);
        await other.goto(base + '/community');
        const row = other.locator(`.people-list a.person-link[href="/profile/${userId}"] img.avatar-photo`);
        check(label, 'another account: Community > People shows the picture', (await row.count()) === 1 && (await row.getAttribute('src')) === src);
        await row.scrollIntoViewIfNeeded();
        await g.shot(other, `${label}-5-community-people.png`);
        await other.goto(`${base}/profile/${userId}`);
        const head = other.locator('.profile-head img.avatar-photo');
        check(label, 'another account: the profile header shows it (no edit menu)', (await head.getAttribute('src')) === src && (await other.locator('#avatarEditor').count()) === 0);
        await g.shot(other, `${label}-6-their-profile.png`);
        if (label === 'laptop') {
          await other.goto(base + '/community');
          await other.fill('#user-search-input', name);
          const hit = other.locator(`#user-search-dropdown a[href="/profile/${userId}"] img`);
          await hit.waitFor({ state: 'visible', timeout: 10000 }).catch(() => {});
          check(label, 'another account: the people search shows it', (await hit.count()) === 1 && (await hit.getAttribute('src')) === src);
          await other.goto(base + '/admin/users?q=' + encodeURIComponent(name));
          const card = other.locator(`.user-card:has(a[href="/profile/${userId}"]) img.avatar-photo`);
          check(label, 'Admin > Users shows it', (await card.count()) === 1);
        }
        check(label, 'another account: no console or CSP errors', otherErrors.length === 0, otherErrors.slice(0, 3).join(' | '));
        if (label !== 'laptop') await other.context().close();
      }

      // ---- remove: the initial comes back, here and in the header
      await p.goto(base + '/profile');
      await tap(p.locator('#avatarEditor summary'));
      await p.locator('#avatarEditor .avatar-remove-form button').waitFor({ state: 'visible' });
      if (label === 'laptop' || label === 'iphone13') await g.shot(p, `${label}-7-menu-with-remove.png`);
      await tap(p.locator('#avatarEditor .avatar-remove-form button'));
      await p.locator('#avatarEditor span.avatar').waitFor({ state: 'visible' });
      check(label, 'remove: the initial is back', (await p.locator('#avatarEditor img').count()) === 0);
      const navIcon = touch ? '#navSettingsSheet a.nav-sheet-item[href="/profile"] svg' : '.nav-auth .nav-profile-link svg';
      check(label, 'remove: the header shows the person icon again', (await p.locator(navIcon).count()) === 1 && (await p.locator('img.nav-avatar').count()) === 0);
      // Asked outside the page: the browser itself may keep the old picture (cached a year, by design: its URL is never reused).
      check(label, 'remove: the picture is gone (404)', (await p.request.get(base + src, { maxRedirects: 0 })).status() === 404);
      check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await p.context().close();
    }

    // ---- without JavaScript: the plain form, shrunk by the server
    {
      const label = 'laptop-nojs';
      const browser = await g.pw.chromium.launch({ headless: true });
      try {
        const nojs = await browser.newContext({ viewport: { width: 1536, height: 730 }, deviceScaleFactor: 1.25, javaScriptEnabled: false });
        const p = await nojs.newPage();
        await loginAs(p);
        await p.goto(base + '/profile');
        await p.click('#avatarEditor summary');
        const small = withExif(Buffer.from(await admin.evaluate(async () => {
          const c = document.createElement('canvas');
          c.width = 1600; c.height = 1200;
          const x = c.getContext('2d');
          x.fillStyle = '#d02020'; x.fillRect(0, 0, 1600, 600);
          x.fillStyle = '#2020d0'; x.fillRect(0, 600, 1600, 600);
          const blob = await new Promise((r) => c.toBlob(r, 'image/jpeg', 0.9));
          const bytes = new Uint8Array(await blob.arrayBuffer());
          let s = '';
          for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
          return btoa(s);
        }), 'base64'), 6);
        await p.setInputFiles('#avatarEditor .avatar-file', { name: 'plain.jpg', mimeType: 'image/jpeg', buffer: small });
        await Promise.all([p.waitForLoadState('load'), p.click('#avatarEditor .avatar-upload-submit')]);
        check(label, 'the Upload button posts the form and comes back', new URL(p.url()).pathname === `/profile/${userId}` &&
          /Profile picture updated/.test(await p.locator('.feedback.success').textContent().catch(() => '')));
        const src = await p.locator('#avatarEditor img.avatar-photo').getAttribute('src');
        const r = await p.request.get(base + src);
        const bytes = Buffer.from(await r.body());
        const dims = jpegSize(bytes);
        check(label, 'the server shrank it to 256 px and stripped EXIF', r.status() === 200 && dims && dims[0] === 256 &&
          !bytes.includes(Buffer.from('Exif')) && !bytes.includes(Buffer.from('GPS')), `${(small.length / 1024).toFixed(0)} KB sent -> ${(bytes.length / 1024).toFixed(1)} KB stored`);
        await g.shot(p, `${label}-after.png`);
        await p.click('#avatarEditor summary');
        await Promise.all([p.waitForLoadState('load'), p.click('#avatarEditor .avatar-remove-form button')]);
        check(label, 'Remove posts the form; the initial is back', (await p.locator('#avatarEditor span.avatar').count()) === 1);

        // Signed out: the picture's URL goes to the login page, it never serves the image.
        await p.click('#avatarEditor summary');
        await p.setInputFiles('#avatarEditor .avatar-file', { name: 'plain.jpg', mimeType: 'image/jpeg', buffer: small });
        await Promise.all([p.waitForLoadState('load'), p.click('#avatarEditor .avatar-upload-submit')]);
        const again = await p.locator('#avatarEditor img.avatar-photo').getAttribute('src');
        const anon = await browser.newContext();
        const out = await anon.request.get(base + again, { maxRedirects: 0 });
        check('signed-out', 'the picture URL redirects to the login page', out.status() === 302 && /\/login$/.test(out.headers().location || ''), `${out.status()} ${out.headers().location}`);
        await anon.close();
        await nojs.close();
      } finally {
        await browser.close();
      }
    }
    check('admin', 'no console or CSP errors (admin laptop)', adminErrors.length === 0, adminErrors.slice(0, 3).join(' | '));
  } finally {
    // Delete the throwaway account (its picture goes with it, ON DELETE CASCADE).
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
