#!/usr/bin/env node
// Release gate (2026-12-07, from the officialgrid release): Official lists' Sections | Grid switch on the All tab. Sections
// is the default; Grid shows every official list (as many cards as the All tab's count), no sideways overflow, a reload keeps
// it, Sections brings the rows back, category tabs have no switch; signed in, a card opens the list with "← Official lists"
// back to the grid (also after a reload); signed out, cards are plain links. Laptop (Chrome 1536x730 @1.25), iPhone 13 and
// 13 mini (WebKit), and the laptop signed out. Seeds two official public lists ("best" and "genres"), deleted at the end.
//   node tools/uitest/gates/official-grid.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

runGate('official-grid', async (g) => {
  const { base, check } = g;
  const best = await g.api.list('Best picks', [['movie', 13], ['movie', 129]]);
  await g.api.call('PATCH', `/lists/${best.id}`, { isOfficial: true, isPublic: true, officialCategory: 'best' });
  const genres = await g.api.list('Comedies', [['movie', 862], ['movie', 14160]]);
  await g.api.call('PATCH', `/lists/${genres.id}`, { isOfficial: true, isPublic: true, officialCategory: 'genres' });

  async function run(dev, label, loggedIn) {
    const p = await g.device(dev);
    const errors = g.watch(p, []);
    const touch = dev !== 'laptop';
    const tap = (loc) => (touch ? loc.tap() : loc.click());
    if (loggedIn) await g.login(p);
    await p.goto(`${base}/lists/official`);
    check(label, 'Sections is the default', await p.locator('.official-rows').isVisible() && await p.locator('[data-view-opt="sections"].active').count() === 1);
    const allCount = Number((await p.locator('.official-tab[data-tab="all"] .official-tab-count, .official-tab.active .official-tab-count').first().textContent()).trim());
    await tap(p.locator('[data-view-opt="grid"]'));
    await p.waitForURL(/view=grid/);
    await p.waitForSelector('.official-grid');
    const cards = p.locator('.official-grid a.list-tile');
    const n = await cards.count();
    check(label, 'Grid shows every official list', n === allCount && n >= 2, `${n} cards, All tab says ${allCount}`);
    check(label, 'Grid option active, rows gone', await p.locator('[data-view-opt="grid"].active').count() === 1 && await p.locator('.official-rows').count() === 0);
    const overflow = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    check(label, 'no sideways overflow', overflow <= 0, `${overflow}px`);
    await g.shot(p, `${label}-grid.png`);
    const href = await cards.first().getAttribute('href');
    if (loggedIn) {
      check(label, 'cards carry cat=grid', /from=official/.test(href) && /cat=grid/.test(href), href);
      await Promise.all([p.waitForURL(/\/list\/\d+/), tap(cards.first())]);
      const back = p.locator('.list-back').first();
      check(label, 'list says ← Official lists, back to the grid', (await back.textContent()).trim() === 'Official lists' && (await back.getAttribute('href')) === '/lists/official?view=grid', await back.getAttribute('href'));
      await p.reload();
      check(label, 'after a reload still back to the grid', (await p.locator('.list-back').first().getAttribute('href')) === '/lists/official?view=grid');
      await Promise.all([p.waitForURL(/\/lists\/official/), tap(p.locator('.list-back').first())]);
      check(label, 'the back link lands on the grid', /view=grid/.test(p.url()) && await p.locator('.official-grid').isVisible(), p.url().replace(base, ''));
    } else {
      check(label, 'signed-out cards are plain links', /^\/list\/\d+$/.test(href), href);
    }
    await p.reload();
    check(label, 'a reload keeps Grid', await p.locator('.official-grid').isVisible() && await p.locator('[data-view-opt="grid"].active').count() === 1);
    await tap(p.locator('[data-view-opt="sections"]'));
    await p.waitForURL((u) => !/view=grid/.test(u.toString()));
    await p.waitForSelector('.official-rows');
    check(label, 'Sections brings the rows back', await p.locator('.official-rows').isVisible());
    await tap(p.locator('.official-tab:not([data-tab="all"]):not([data-tab="saved"])').first());
    await p.waitForURL(/category=/);
    await p.waitForTimeout(300);
    check(label, 'no switch on a category tab', await p.locator('[data-view-opt]').count() === 0 || !(await p.locator('[data-view-opt="grid"]').isVisible()));
    check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await p.context().close();
  }

  await run('laptop', 'laptop', true);
  await run('iphone13', 'iphone13', true);
  await run('iphone375', 'iphone375', true);
  await run('laptop', 'laptop-signed-out', false);
});
