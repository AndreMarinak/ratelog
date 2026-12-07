// Suggested for this list (2026-12-07: "like it is on the Discover page"): under your own list the row's "More" opens
// the suggestions as Discover's grid in place (URL replaced with ?suggest=all), "Load more" appends the next batch with
// no repeats and no list titles, "+ Add" turns a tile "Added" and the list grows in place, a reload and Back from a
// title reopen the grid with its batches, and one Back leaves the list. Seeds a fresh six-film Pixar list per viewport
// (an add changes it, and "Not interested" is remembered per list).
const { createList } = require('../lib/api');

// Toy Story, Finding Nemo, Monsters, Inc., The Incredibles, Up, Inside Out: many recommendations, so several batches.
const PIXAR = [862, 12, 585, 9806, 14160, 150540];

module.exports = {
  name: 'listsuggest',
  description: 'Suggested for this list: More opens the grid in place, Load more, + Add, reload / Back keep the grid',

  async setup() {
    return {};
  },

  async reset(env, data) {
    data.list = await createList(env.api, `${env.prefix} suggest ${Date.now()}`, PIXAR.map((id) => ['movie', id]));
  },

  async run(t) {
    const { page, assert } = t;
    const { list } = t.data;
    const keys = () => page.$$eval('[data-suggest-tiles] > .list-suggest-tile', (tiles) => tiles.map((li) => li.dataset.key));
    const listHrefs = () => page.$$eval('#listRegion .list-item > a', (as) => as.map((a) => a.getAttribute('href')));
    const hrefOf = (key) => `/${key.startsWith('movie:') ? 'movie' : 'tv'}/${key.split(':')[1]}`;
    const suggestParam = () => new URL(page.url()).searchParams.get('suggest');

    async function rowLoaded() {
      await page.$eval('.list-suggest', (s) => s.scrollIntoView({ block: 'start', behavior: 'instant' }));
      await t.waitFor(() => document.querySelector('[data-list-suggest] [data-suggest-track] .list-suggest-tile'), null, 60000);
    }

    async function gridLoaded(min = 1) {
      await t.waitFor((n) => document.querySelectorAll('[data-suggest-grid] [data-suggest-tiles] > .list-suggest-tile').length >= n
        && !document.querySelector('[data-list-suggest].is-loading'), min, 60000);
    }

    await t.step('login', () => t.login());

    await t.step('row: More (Discover\'s link, no circular arrow) opens the grid in place, URL replaced', async () => {
      await t.go('/lists');
      await t.go(`/list/${list}`);
      await rowLoaded();
      const more = await page.$eval('[data-suggest-more]', (a) => ({
        tag: a.tagName, cls: a.className, text: a.textContent.trim(), spin: !!a.querySelector('.lucide-refresh-cw, [data-lucide="refresh-cw"]'),
      }));
      assert(more.tag === 'A' && more.cls.includes('home-row-more') && more.text === 'More' && !more.spin, JSON.stringify(more));
      const historyBefore = await page.evaluate(() => history.length);
      const token = await t.mark();
      await t.pressSel('[data-suggest-more]');
      await gridLoaded();
      await t.stillHere(token);
      assert(suggestParam() === 'all', `URL ${page.url()}`);
      assert((await page.evaluate(() => history.length)) === historyBefore, 'opening the grid added a history entry');
      const first = await keys();
      assert(first.length === 20, `${first.length} tiles in the first batch`);
      assert(!(await page.$('[data-suggest-track]')), 'the row is still there');
      assert(await page.$('[data-suggest-load-more].browse-load-more'), 'no Load more');
      const cols = await page.$eval('[data-suggest-tiles]', (g) => getComputedStyle(g).gridTemplateColumns.split(' ').length);
      if (t.mobile) assert(cols === 3, `${cols} columns on a phone`);
      await t.noOverflow();
      await t.shot('grid-open');
      return `${first.length} tiles, ${cols} columns`;
    });

    await t.step('grid: Load more appends the next batch, no duplicates, nothing already in the list', async () => {
      const before = (await keys()).length;
      const token = await t.mark();
      await t.pressSel('[data-suggest-load-more]');
      await gridLoaded(before + 1);
      await t.stillHere(token);
      const after = await keys();
      assert(new Set(after).size === after.length, 'a title appears twice');
      const inList = await listHrefs();
      assert(after.every((k) => !inList.includes(hrefOf(k))), 'a list title is suggested');
      await t.noOverflow();
      await t.shot('grid-load-more', true);
      return `${before} -> ${after.length} tiles`;
    });

    let added = null;
    await t.step('grid: + Add shows Added and the title joins the list in place', async () => {
      const tile = await page.$('[data-suggest-tiles] > .list-suggest-tile:not(.is-added)');
      added = await tile.evaluate((li) => li.dataset.key);
      const name = await tile.$eval('.browse-tile-title', (s) => s.textContent.trim());
      const token = await t.mark();
      await t.press(await tile.$('[data-suggest-add] button'));
      await t.waitFor((k) => document.querySelector(`[data-suggest-tiles] > .list-suggest-tile.is-added[data-key="${k}"]`), added);
      const label = await tile.$eval('[data-suggest-add] button', (b) => b.textContent.trim());
      assert(label === 'Added', `button says ${label}`);
      const toast = await t.toast('Added');
      await t.waitFor((h) => [...document.querySelectorAll('#listRegion .list-item > a')].some((a) => a.getAttribute('href') === h), hrefOf(added));
      await t.stillHere(token);
      assert(suggestParam() === 'all', 'the add dropped ?suggest=all');
      return `${name}: ${toast}`;
    });

    await t.step('reload keeps the open grid with its batches; Back from a title reopens it', async () => {
      const shown = (await keys()).length;
      await page.reload({ waitUntil: 'networkidle2' });
      await gridLoaded(21);
      const again = await keys();
      assert(again.length >= Math.min(shown - 1, 21), `${again.length} tiles after reload (had ${shown})`);
      assert(!again.includes(added), 'the added title is still suggested');
      assert(new Set(again).size === again.length, 'duplicates after reload');
      const link = await page.$('[data-suggest-tiles] > .list-suggest-tile:nth-child(22) a.browse-tile-link');
      const href = await link.evaluate((a) => a.getAttribute('href'));
      await t.navClick(link);
      assert(new URL(page.url()).pathname === href, `opened ${page.url()}`);
      await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 90000 }), page.goBack()]);
      await gridLoaded(21);
      assert(suggestParam() === 'all', `back at ${page.url()}`);
      const y = await page.evaluate(() => window.scrollY);
      assert(y > 300, `scrolled to ${y}, not back at the grid`);
      return `${again.length} tiles after reload, back at y=${Math.round(y)}`;
    });

    await t.step('one Back leaves the list', async () => {
      await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 90000 }), page.goBack()]);
      const path = new URL(page.url()).pathname;
      assert(path === '/lists', `Back went to ${page.url()}`);
      return path;
    });
  },
};
