#!/usr/bin/env node
// Release gate (2026-12-07, from the b1correct release): list pages show localized (English) titles, signed in, signed out
// and on a private /s/ link; "← Official lists" opened from an official card stays through Mark seen, Done, a reload, Edit
// order and Edit list → Save, and leads back to the same tab; signed-out official cards are plain links; a control character
// before the user name never signs in. Laptop (Chrome 1536x730 @1.25) and iPhone 13 (WebKit).
// Seeds an official public list (category "best") and a private list with a share link; both are deleted at the end.
//   node tools/uitest/gates/official-back.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

const ITEMS = [['movie', 129], ['tv', 1429], ['movie', 13]]; // Spirited Away, Attack on Titan, Forrest Gump
const CJK = /[぀-ヿ一-鿿]/;

runGate('official-back', async (g) => {
  const { base, check } = g;
  const titlesOn = (page) => page.$$eval('.list-content h3 > span:first-child', (els) => els.map((e) => e.textContent.trim()));
  const backText = (page) => page.$eval('.list-back', (a) => a.textContent.trim()).catch(() => null);
  const localized = (titles) => titles.includes('Spirited Away') && titles.includes('Attack on Titan') && !titles.some((t) => CJK.test(t));

  const official = await g.api.list('anime', ITEMS);
  await g.api.call('PATCH', `/lists/${official.id}`, { isOfficial: true, isPublic: true, officialCategory: 'best' });
  const priv = await g.api.list('private', ITEMS, { isPublic: false });
  const link = await g.api.call('POST', `/lists/${priv.id}/share-link`);
  const sharePath = new URL(link.shareLink).pathname;

  async function officialFlow(page, label, touch) {
    const press = (loc) => (touch ? loc.tap() : loc.click());
    await page.goto(`${base}/lists/official?category=best`);
    const card = page.locator(`a.list-tile[href^="/list/${official.id}?"]`).first();
    const href = await card.getAttribute('href');
    check(label, 'official card carries the origin', /from=official/.test(href) && /cat=best/.test(href), href);
    await Promise.all([page.waitForURL(new RegExp(`/list/${official.id}`)), press(card)]);
    check(label, 'opened list says ← Official lists', (await backText(page)) === 'Official lists', await backText(page));
    const titles = await titlesOn(page);
    check(label, 'official list shows localized titles', localized(titles), titles.join(' | '));

    await press(page.locator('.list-tick-start:visible').first());
    await page.waitForURL(/mark=1/);
    check(label, 'Mark seen keeps it', (await backText(page)) === 'Official lists' && /from=official/.test(page.url()), page.url().replace(base, ''));
    await press(page.locator('.list-tick-done:visible').first());
    await page.waitForURL((u) => !/mark=1/.test(u.toString()));
    check(label, 'Done keeps it', (await backText(page)) === 'Official lists' && /from=official/.test(page.url()), page.url().replace(base, ''));
    await page.reload();
    check(label, 'a reload keeps it', (await backText(page)) === 'Official lists', page.url().replace(base, ''));

    // The owner's Edit order → Done (location.replace modes), then Edit list → Save (a form post and a redirect).
    const menu = page.locator('.list-actions summary, [data-list-actions] summary, .list-actions-toggle').first();
    if (await menu.count()) {
      await press(menu).catch(() => {});
      const reorder = page.locator('.list-order-start:visible').first();
      if (await reorder.count()) {
        await press(reorder);
        await page.waitForURL(/reorder=1/);
        await press(page.locator('.list-order-done:visible').first());
        await page.waitForURL((u) => !/reorder=1/.test(u.toString()));
        check(label, 'Edit order → Done keeps it', (await backText(page)) === 'Official lists', page.url().replace(base, ''));
      }
    }
    await page.evaluate(() => { const b = document.querySelector('[data-open-modal="editModal"]'); if (b) b.click(); });
    const save = page.locator('#editModal button[type="submit"]:visible');
    if (await save.count()) {
      await Promise.all([page.waitForLoadState('load'), save.click()]);
      await page.waitForTimeout(800);
      check(label, 'Edit list → Save keeps it', (await backText(page)) === 'Official lists', page.url().replace(base, ''));
    } else check(label, 'Edit list → Save keeps it', false, 'no edit modal');

    await Promise.all([page.waitForURL(/\/lists\/official/), press(page.locator('.list-back'))]);
    const landed = new URL(page.url());
    check(label, 'back goes to the same tab', landed.pathname === '/lists/official' && landed.searchParams.get('category') === 'best', landed.pathname + landed.search);
    await g.shot(page, `${label}-official.png`);
  }

  // ---- Laptop ----
  const page = await g.device('laptop');
  const errors = g.watch(page, []);
  check('laptop', 'sign in with the right password', (await g.login(page)) === '/');

  // The login form: a control character before the name never signs in (sent from a separate signed-out context).
  const dodge = await g.device('laptop');
  await dodge.goto(`${base}/login`);
  const csrf = await dodge.$eval('input[name="_csrf"]', (i) => i.value);
  const landedAt = await dodge.evaluate(async ({ csrf: c, user, password }) => {
    const r = await fetch('/login/process', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ username: `\u0001${user}`, password, _csrf: c }).toString() });
    return new URL(r.url).pathname + new URL(r.url).search;
  }, { csrf, user: g.user, password: g.password });
  check('laptop', 'a control character before the name does not sign in', landedAt.startsWith('/login?error'), landedAt);
  await dodge.context().close();

  await page.goto(`${base}/list/${priv.id}`);
  const mine = await titlesOn(page);
  check('laptop', 'list page shows localized titles', localized(mine), mine.join(' | '));
  await g.shot(page, 'laptop-list.png');
  await officialFlow(page, 'laptop', false);
  check('laptop', 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
  await page.context().close();

  // ---- Signed out (laptop) ----
  const anon = await g.device('laptop');
  const anonErrors = g.watch(anon, []);
  await anon.goto(`${base}/list/${official.id}`);
  const pub = await titlesOn(anon);
  check('signed-out', 'official list page localized', localized(pub), pub.join(' | '));
  await anon.goto(base + sharePath);
  const shared = await titlesOn(anon);
  check('signed-out', '/s/ link localized', localized(shared), shared.join(' | '));
  await g.shot(anon, 'signed-out-share.png');
  await anon.goto(`${base}/lists/official?category=best`);
  const anonHref = await anon.locator(`a.list-tile[href^="/list/${official.id}"]`).first().getAttribute('href');
  check('signed-out', 'official cards keep plain links', anonHref === `/list/${official.id}`, anonHref);
  check('signed-out', 'no console or CSP errors', anonErrors.length === 0, anonErrors.slice(0, 3).join(' | '));
  await anon.context().close();

  // ---- iPhone 13 (WebKit) ----
  const phone = await g.device('iphone13');
  const phoneErrors = g.watch(phone, []);
  check('iphone13', 'sign in with the right password', (await g.login(phone)) === '/');
  await phone.goto(`${base}/list/${priv.id}`);
  const ptitles = await titlesOn(phone);
  check('iphone13', 'list page localized', localized(ptitles), ptitles.join(' | '));
  await officialFlow(phone, 'iphone13', true);
  check('iphone13', 'no console or CSP errors', phoneErrors.length === 0, phoneErrors.slice(0, 3).join(' | '));
  await phone.context().close();

  const panon = await g.device('iphone13');
  const panonErrors = g.watch(panon, []);
  await panon.goto(base + sharePath);
  const pshared = await titlesOn(panon);
  check('iphone13-signed-out', '/s/ link localized', localized(pshared), pshared.join(' | '));
  await g.shot(panon, 'iphone13-share.png');
  check('iphone13-signed-out', 'no console or CSP errors', panonErrors.length === 0, panonErrors.slice(0, 3).join(' | '));
  await panon.context().close();
});
