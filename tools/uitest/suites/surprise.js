// Surprise me (2026-12-06): the button on a list page picks only from the current tab (All / Not seen / Seen, switched
// in place), Pick again never repeats, Open then Back keeps the tab, an empty tab says so; on the Watchlist it follows
// the Movies / TV switch. Seeds its own list (three seen, three unseen), a one-title list and three watchlist titles.
const { createList, setTitle } = require('../lib/api');

const SEEN = [238, 550, 769]; // The Godfather, Fight Club, Goodfellas: Watched
const UNSEEN = [129, 424, 389]; // Spirited Away, Schindler's List, 12 Angry Men: no status, no rating
const WATCH_MOVIES = [274, 597]; // The Silence of the Lambs, Titanic: on the watchlist
const WATCH_TV = 2316; // The Office: on the watchlist

module.exports = {
  name: 'surprise',
  description: 'Surprise me on a list (each tab, Pick again, Open + Back, empty tab) and on the Watchlist (Movies / TV)',

  async setup(env) {
    const list = await createList(env.api, `${env.prefix} surprise`, [...SEEN, ...UNSEEN].map((id) => ['movie', id]));
    const solo = await createList(env.api, `${env.prefix} surprise solo`, [['movie', UNSEEN[0]]]);
    return { list, solo };
  },

  async reset(env) {
    for (const id of SEEN) await setTitle(env.api, 'movie', id, { score: null, status: 'watched' });
    for (const id of UNSEEN) {
      await setTitle(env.api, 'movie', id, { score: null, status: null });
      await env.api.must('DELETE', `/watchlist/movie/${id}`, undefined, [200, 404]);
    }
    for (const id of WATCH_MOVIES) await setTitle(env.api, 'movie', id, { status: 'want_to_watch' });
    await setTitle(env.api, 'tv', WATCH_TV, { status: 'want_to_watch' });
  },

  async run(t) {
    const { page, assert } = t;
    const { list, solo } = t.data;
    const ids = (arr) => arr.map((id) => `/movie/${id}`);
    const sheetOpen = () => page.$eval('#surpriseModal', (m) => m.classList.contains('visible')).catch(() => false);
    const pickHref = () => page.$eval('#surpriseModal .surprise-pick', (a) => a.getAttribute('href')).catch(() => null);

    // Opens the sheet from the page's button and returns the first pick, then `again` more picks through Pick again.
    async function picks(again) {
      const token = await t.mark();
      await t.pressSel('[data-surprise]');
      await t.waitFor(() => document.querySelector('#surpriseModal.visible .surprise-pick, #surpriseModal.visible [data-surprise-empty]'));
      const got = [await pickHref()];
      for (let i = 0; i < again; i++) {
        const before = got[got.length - 1];
        await t.pressSel('#surpriseModal [data-surprise-again]');
        await t.waitFor((b) => {
          const a = document.querySelector('#surpriseModal .surprise-pick');
          return a && a.getAttribute('href') !== b && !document.querySelector('[data-surprise-body][aria-busy]');
        }, before);
        got.push(await pickHref());
      }
      await t.stillHere(token);
      return got;
    }

    async function close(how) {
      if (how === 'esc') await page.keyboard.press('Escape');
      else if (how === 'x') await t.pressSel('#surpriseModal [data-close-modal]');
      else {
        // The dimmed backdrop: left of the laptop card, above the phone sheet (the phone header stays above modals).
        const y = Math.round((await page.evaluate(() => innerHeight)) * 0.3);
        if (t.mobile) await page.touchscreen.tap(10, y); else await page.mouse.click(10, y);
      }
      await t.waitFor(() => !document.querySelector('#surpriseModal.visible'));
    }

    async function tab(label) {
      const link = await page.evaluateHandle((l) => [...document.querySelectorAll('.list-filter-tabs a.status-segment')]
        .find((a) => a.textContent.trim().startsWith(l)), label);
      await t.press(link);
      await t.waitFor((l) => document.querySelector('.list-filter-tabs .status-segment.active')?.textContent.trim().startsWith(l), label);
    }

    const noRepeat = (got) => got.every((h, i) => i === 0 || h !== got[i - 1]);

    await t.step('login', () => t.login());

    await t.step('list: each tab picks only its own titles, Pick again never repeats', async () => {
      await t.go(`/list/${list}`);
      assert(await page.$('.list-progress-tools [data-surprise]'), 'no Surprise me in the toolbar');
      await t.noOverflow();
      await tab('Not seen');
      const unseen = await picks(5);
      assert(unseen.every((h) => ids(UNSEEN).includes(h)), `Not seen picked ${unseen.join(' ')}`);
      assert(noRepeat(unseen), `repeat in ${unseen.join(' ')}`);
      await t.shot('sheet-unseen');
      await close('esc');
      await tab('Seen');
      const seen = await picks(4);
      assert(seen.every((h) => ids(SEEN).includes(h)), `Seen picked ${seen.join(' ')}`);
      await close('x');
      await tab('All');
      const all = await picks(4);
      assert(all.every((h) => ids([...SEEN, ...UNSEEN]).includes(h)) && noRepeat(all), `All picked ${all.join(' ')}`);
      await close('outside');
      return `unseen ${unseen.length}, seen ${seen.length}, all ${all.length} picks`;
    });

    await t.step('list: Open, then one Back returns to the same tab', async () => {
      await t.go(`/list/${list}`);
      await tab('Seen');
      const [href] = await picks(0);
      await t.navClick('#surpriseModal .surprise-open');
      assert(new URL(page.url()).pathname === href, `opened ${page.url()}, picked ${href}`);
      await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 90000 }), page.goBack()]);
      assert(new URL(page.url()).search.includes('show=seen'), `back at ${page.url()}`);
      const active = await page.$eval('.list-filter-tabs .status-segment.active', (a) => a.textContent.trim());
      assert(active.startsWith('Seen'), `active tab ${active}`);
      assert(!(await sheetOpen()), 'the sheet is still open after Back');
      return href;
    });

    await t.step('list: an empty tab says there is nothing to pick from', async () => {
      await t.go(`/list/${solo}?show=seen`);
      await picks(0);
      const text = await page.$eval('#surpriseModal [data-surprise-empty]', (e) => e.textContent.replace(/\s+/g, ' ').trim());
      assert(text.includes('Nothing to pick from'), text);
      await t.noOverflow();
      await close('esc');
      return text;
    });

    await t.step('watchlist: Surprise me follows Movies / TV', async () => {
      await t.go('/watchlist');
      const tiles = () => page.$$eval('.watchlist-grid a.list-card', (as) => as.map((a) => a.getAttribute('href')));
      const movieTiles = await tiles();
      assert(ids(WATCH_MOVIES).every((h) => movieTiles.includes(h)), `seeded movies missing from ${movieTiles.length} tiles`);
      const movies = await picks(2);
      assert(movies.every((h) => movieTiles.includes(h)), `Movies picked ${movies.join(' ')}`);
      await t.noOverflow();
      await close('x');
      const tv = await page.evaluateHandle(() => [...document.querySelectorAll('[data-view-links="type"] a')].find((a) => a.textContent.trim() === 'TV'));
      await t.press(tv);
      await t.waitFor(() => new URL(location.href).searchParams.get('type') === 'tv' && !document.querySelector('[aria-busy="true"]'));
      const tvTiles = await tiles();
      assert(tvTiles.includes(`/tv/${WATCH_TV}`), 'The Office is not on the TV tab');
      const [show] = await picks(0);
      assert(show && show.startsWith('/tv/') && tvTiles.includes(show), `TV picked ${show}`);
      await t.shot('sheet-tv');
      await close('esc');
      return `movies ${movies.join(' ')}; tv ${show}`;
    });
  },
};
