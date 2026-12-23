#!/usr/bin/env node
// Release gate (2026-12-13, user: "add a searchbar for lists 2 dfifereent ways ... narrow down the offical lists ... one
// within a list too, apply to offical and non offical"): the two search boxes.
//   /lists/official  - narrows the official lists by name (Sections rows and the Grid), empty rows go, "No list matches."
//   /list/{id}       - narrows the titles in the list, on an official list and on an ordinary one
//   /s/{token} and a shared official list, signed out - the same box, over what the page already shows (2026-12-13)
// Checks: narrows as you type, says so plainly when nothing matches, the ✕ puts everything back, the text survives a
// tab swap, the box fits the screen (no sideways scroll) and is big enough to type in and to clear with a thumb.
// Laptop (Chrome 1440x900 and the user's 1536x730 @1.25) and iPhone 13 (WebKit). Seeds its own lists, deletes them after.
//   node tools/uitest/gates/list-search.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

const NOISE = 'zzqqxx';

runGate('list-search', async (g) => {
  const { base, check } = g;
  // Two official lists in different categories (so the All view has two rows), plus an ordinary one.
  const heist = await g.api.list('Heist nights', [['movie', 13], ['movie', 129]]);
  await g.api.call('PATCH', `/lists/${heist.id}`, { isOfficial: true, isPublic: true, officialCategory: 'best' });
  const comedy = await g.api.list('Comedy picks for a very long rainy afternoon with friends', [['movie', 862], ['movie', 14160]]);
  await g.api.call('PATCH', `/lists/${comedy.id}`, { isOfficial: true, isPublic: true, officialCategory: 'genres' });
  const mine = await g.api.list('My own shelf', [['movie', 13], ['movie', 862], ['movie', 14160]]);
  // The owner's secret link to that list: the public share view, signed out (user, 2026-12-13).
  const sharePath = new URL((await g.api.call('POST', `/lists/${mine.id}/share-link`)).shareLink).pathname;

  // The titles come from the API, never from whatever is in the database (CLAUDE.md: browser tests seed their own data).
  const titlesOf = async (id) => (await g.api.call('GET', `/lists/${id}`)).items.map((i) => i.title);
  const mineTitles = await titlesOf(mine.id);
  const officialTitles = await titlesOf(heist.id);
  /** A word of `titles[0]` that no other title in the list contains: typing it must leave exactly that one card. */
  const uniqueWord = (titles) => {
    const others = titles.slice(1).join(' ').toLowerCase();
    const word = titles[0].split(/[^A-Za-z0-9]+/).filter((w) => w.length > 3).find((w) => !others.includes(w.toLowerCase()));
    if (!word) throw new Error(`no distinctive word in ${JSON.stringify(titles)}`);
    return word;
  };
  const mineWord = uniqueWord(mineTitles);
  const officialWord = uniqueWord(officialTitles);

  async function run(dev, label) {
    const p = await g.device(dev);
    const errors = g.watch(p, []);
    const touch = dev !== 'laptop' && dev !== 'laptop1440';
    const tap = (loc) => (touch ? loc.tap() : loc.click());
    const overflow = () => p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    await g.login(p);

    // ---- 1. the box on /lists/official narrows which lists are shown
    await p.goto(`${base}/lists/official`);
    const box = p.locator('[data-list-search="lists"]');
    const input = box.locator('.list-search-input');
    await box.waitFor({ state: 'visible' });
    check(label, 'official lists have a search box', await input.getAttribute('placeholder') === 'Find a list');
    const bb = await input.boundingBox();
    const vp = p.viewportSize();
    check(label, 'the box fits the screen and is big enough to type in',
      bb.height >= 38 && bb.width >= 200 && bb.x >= 0 && bb.x + bb.width <= vp.width + 1,
      `${Math.round(bb.width)}x${Math.round(bb.height)} at x=${Math.round(bb.x)} of ${vp.width}`);
    const names = () => p.$$eval('.official-view .list-tile:not([hidden])',
      (els) => els.filter((e) => !(e.closest('.list-tile-wrap') || {}).hidden)
        .map((e) => e.querySelector('.list-tile-name').textContent.trim()));
    const all = await names();
    check(label, 'every official list is shown to start with', all.length >= 2, `${all.length} cards`);
    await g.shot(p, `${label}-official-all.png`);

    await input.fill('heist');
    await p.waitForTimeout(150);
    const shown = await names();
    check(label, 'typing narrows the lists to the ones that match', shown.length > 0 && shown.every((n) => /heist/i.test(n)),
      shown.join(' | ').slice(0, 120));
    check(label, 'a category row with no match is hidden',
      (await p.locator('.official-row:not([hidden])').count()) < (await p.locator('.official-row').count()) ||
        (await p.locator('.official-row').count()) === 0);
    check(label, 'no sideways scroll while filtering', (await overflow()) <= 0, `${await overflow()}px`);
    await g.shot(p, `${label}-official-filtered.png`);

    // A long list name must still fit its card while the filter is on.
    await input.fill('rainy');
    await p.waitForTimeout(150);
    check(label, 'a long list name is found and still fits', (await names()).length === 1 && (await overflow()) <= 0, `${await overflow()}px`);
    await g.shot(p, `${label}-official-long-name.png`);

    // ---- 2. nothing found says so
    await input.fill(NOISE);
    await p.waitForTimeout(150);
    const none = p.locator('[data-list-search-none="lists"]');
    check(label, 'nothing found says so plainly', await none.isVisible() && (await names()).length === 0,
      (await none.textContent() || '').trim());
    await g.shot(p, `${label}-official-nothing-found.png`);

    // ---- 3. the ✕ puts everything back, with a thumb-sized target
    const clear = box.locator('.list-search-clear');
    const cb = await clear.boundingBox();
    check(label, 'the ✕ is big enough to hit', cb.width >= 30 && cb.height >= 30, `${Math.round(cb.width)}x${Math.round(cb.height)}`);
    await tap(clear);
    await p.waitForTimeout(150);
    check(label, 'clearing the box puts every list back',
      (await input.inputValue()) === '' && (await names()).length === all.length && !(await none.isVisible()));

    // ---- 4. the Grid view filters too
    await tap(p.locator('[data-view-opt="grid"]'));
    await p.waitForURL(/view=grid/);
    await p.waitForSelector('.official-grid');
    await p.locator('[data-list-search="lists"] .list-search-input').fill('heist');
    await p.waitForTimeout(150);
    const inGrid = await names();
    check(label, 'the grid filters the same way', inGrid.length > 0 && inGrid.every((n) => /heist/i.test(n)), inGrid.join(' | ').slice(0, 80));

    // ---- 5. the box inside an official list narrows its titles
    for (const [which, id, word, count] of [['official list', heist.id, officialWord, officialTitles.length],
      ['own list', mine.id, mineWord, mineTitles.length]]) {
      await p.goto(`${base}/list/${id}`);
      const tbox = p.locator('[data-list-search="titles"]');
      const tinput = tbox.locator('.list-search-input');
      await tbox.waitFor({ state: 'visible' });
      check(label, `the ${which} has a search box`, await tinput.getAttribute('placeholder') === 'Find in this list');
      const items = () => p.$$eval('.list-grid > .list-item:not([hidden])', (els) => els.map((e) => e.querySelector('.list-card h3 > span').textContent.trim()));
      check(label, `the ${which} starts with every title`, (await items()).length === count, `${(await items()).length} of ${count}`);
      await tinput.fill(word);
      await p.waitForTimeout(150);
      const left = await items();
      check(label, `typing narrows the ${which} to the title you want`, left.length === 1 && left[0].toLowerCase().includes(word.toLowerCase()),
        `${word} -> ${left.join(' | ')}`);
      check(label, `no sideways scroll in the ${which}`, (await overflow()) <= 0, `${await overflow()}px`);
      await g.shot(p, `${label}-${which.replace(/ /g, '-')}-filtered.png`);
      await tinput.fill(NOISE);
      await p.waitForTimeout(150);
      const tnone = p.locator('[data-list-search-none="titles"]');
      check(label, `the ${which} says when nothing matches`, await tnone.isVisible() && (await items()).length === 0, (await tnone.textContent() || '').trim());
      await g.shot(p, `${label}-${which.replace(/ /g, '-')}-nothing-found.png`);
      await tap(tbox.locator('.list-search-clear'));
      await p.waitForTimeout(150);
      check(label, `clearing puts the ${which} back`, (await items()).length === count && !(await tnone.isVisible()));
    }

    // ---- 5b. iPhone: with the on-screen keyboard up (a shorter window stands in for it, Playwright has no keyboard),
    // the box and what it is filtering must both still be on screen.
    if (touch) {
      await p.goto(`${base}/list/${mine.id}`);
      await p.setViewportSize({ width: 390, height: 380 });
      const short = p.locator('[data-list-search="titles"] .list-search-input');
      await short.click();
      await short.fill(mineWord);
      await p.waitForTimeout(300);
      const seen = await p.evaluate(() => {
        const input = document.querySelector('[data-list-search="titles"] .list-search-input').getBoundingClientRect();
        const item = [...document.querySelectorAll('.list-grid > .list-item')].find((e) => !e.hidden);
        const card = item ? item.getBoundingClientRect() : null;
        return { input: Math.round(input.top), bottom: Math.round(input.bottom), card: card ? Math.round(card.top) : null, h: window.innerHeight };
      });
      check(label, 'with the keyboard up the box and a result are both on screen',
        seen.input >= 0 && seen.bottom <= seen.h && seen.card !== null && seen.card < seen.h,
        `box ${seen.input}-${seen.bottom}, first result at ${seen.card}, window ${seen.h}`);
      await g.shot(p, `${label}-own-list-short-window.png`);
      await p.setViewportSize({ width: 390, height: 664 });
    }

    // ---- 6. the text survives a tab switch (the page swaps that region in place)
    await p.goto(`${base}/list/${mine.id}`);
    const tinput = p.locator('[data-list-search="titles"] .list-search-input');
    await tinput.fill(mineWord);
    await p.waitForTimeout(150);
    const tab = p.locator('.list-filter-tabs a.status-segment[href*="show=unseen"]');
    if (await tab.count()) {
      await tap(tab.first());
      await p.waitForTimeout(800);
      const kept = await p.locator('[data-list-search="titles"] .list-search-input').inputValue();
      const stillFiltered = await p.$$eval('.list-grid > .list-item:not([hidden])', (els) => els.length);
      check(label, 'the text and the filter survive a tab switch', kept === mineWord && stillFiltered <= 1, `"${kept}", ${stillFiltered} items`);
    }

    // ---- 7. a tab that is empty by itself keeps its own empty state; the box says nothing while it is empty
    const seenTab = p.locator('.list-filter-tabs a.status-segment[href*="show=seen"]');
    if (await seenTab.count()) {
      await p.goto(`${base}/list/${mine.id}?show=seen`);
      const tnone = p.locator('[data-list-search-none="titles"]');
      check(label, 'an empty tab keeps its own empty state, not the search message', !(await tnone.isVisible()));
    }

    check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await p.context().close();
  }

  // The public share view: not signed in, the same box over what the page already shows.
  async function runShared(dev, label) {
    const p = await g.device(dev);
    const errors = g.watch(p, []);
    const touch = dev !== 'laptop' && dev !== 'laptop1440';
    const tap = (loc) => (touch ? loc.tap() : loc.click());
    const items = () => p.$$eval('.list-grid > .list-item:not([hidden])', (els) => els.map((e) => e.querySelector('.list-card h3 > span').textContent.trim()));

    for (const [which, path, word, count] of [['secret link', sharePath, mineWord, mineTitles.length],
      ['shared official list', `/list/${heist.id}`, officialWord, officialTitles.length]]) {
      await p.goto(base + path);
      check(label, `the ${which} opens signed out`, (await p.locator('.shared-head').count()) === 1 && (await p.locator('.share-public-bar').count()) === 1);
      const box = p.locator('[data-list-search="titles"]');
      const input = box.locator('.list-search-input');
      await box.waitFor({ state: 'visible' });
      check(label, `the ${which} has the same box`, await input.getAttribute('placeholder') === 'Find in this list');
      const bb = await input.boundingBox();
      const vp = p.viewportSize();
      check(label, `the box fits the ${which}`, bb.height >= 38 && bb.width >= 200 && bb.x >= 0 && bb.x + bb.width <= vp.width + 1,
        `${Math.round(bb.width)}x${Math.round(bb.height)} at x=${Math.round(bb.x)} of ${vp.width}`);
      check(label, `the ${which} starts with every title`, (await items()).length === count, `${(await items()).length} of ${count}`);
      await input.fill(word);
      await p.waitForTimeout(150);
      const left = await items();
      check(label, `typing narrows the ${which}`, left.length === 1 && left[0].toLowerCase().includes(word.toLowerCase()), `${word} -> ${left.join(' | ')}`);
      const overflow = await p.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
      check(label, `no sideways scroll on the ${which}`, overflow <= 0, `${overflow}px`);
      await g.shot(p, `${label}-${which.replace(/ /g, '-')}-filtered.png`);
      await input.fill(NOISE);
      await p.waitForTimeout(150);
      const none = p.locator('[data-list-search-none="titles"]');
      check(label, `the ${which} says when nothing matches`, await none.isVisible() && (await items()).length === 0, (await none.textContent() || '').trim());
      await g.shot(p, `${label}-${which.replace(/ /g, '-')}-nothing-found.png`);
      await tap(box.locator('.list-search-clear'));
      await p.waitForTimeout(150);
      check(label, `clearing puts the ${which} back`, (await items()).length === count && !(await none.isVisible()));
      // Nothing else changed on the page: no in-place saves, no Save toggle, no poster actions, no second box.
      check(label, `the ${which} is still read-only`,
        (await p.locator('[data-inplace], .list-save, .tile-actions, [data-list-search="lists"]').count()) === 0);
    }
    check(label, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await p.context().close();
  }

  await run('laptop1440', 'laptop1440');
  await run('laptop', 'laptop1536');
  await run('iphone13', 'iphone13');
  await runShared('laptop1440', 'laptop1440-shared');
  await runShared('iphone13', 'iphone13-shared');
});
