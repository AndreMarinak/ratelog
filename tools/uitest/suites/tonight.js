// What fits tonight (2026-12-06): the Watchlist's Length / Genre / Year / Sort bar. Each filter and sort applied in
// place (the URL is replaced, one Back leaves), reload and Back from a title keep them, Reset clears them, Surprise me
// picks only matching titles, TV gets episode lengths. Seeds its own watchlist (eight movies, two shows with known
// lengths, genres and years); lengths are looked up in the background on the first visit, so it waits for them first.
// Other titles already on the account's watchlist are allowed: checks look at the seeded ones and at every tile's
// shown length / year.
const { setTitle } = require('../lib/api');

// TMDB id: [runtime, year, comedy?]
const MOVIES = {
  104: [81, 1998, false], // Run Lola Run
  862: [81, 1995, true], // Toy Story
  116149: [95, 2014, true], // Paddington
  137: [101, 1993, true], // Groundhog Day
  76: [101, 1995, false], // Before Sunrise
  949: [170, 1995, false], // Heat
  398978: [209, 2019, false], // The Irishman
  947: [228, 1962, false], // Lawrence of Arabia
};
const SHOWS = [2316, 1396]; // The Office (~22 min episodes), Breaking Bad (~47 min)
const ids = Object.keys(MOVIES).map(Number);
const href = (id) => `/movie/${id}`;

module.exports = {
  name: 'tonight',
  description: 'Watchlist filters and sort: each filter / sort in place, reload + Back keep them, Reset, Surprise follows them, TV lengths',

  async reset(env) {
    for (const id of ids) await setTitle(env.api, 'movie', id, { score: null, status: 'want_to_watch' });
    for (const id of SHOWS) await setTitle(env.api, 'tv', id, { status: 'want_to_watch' });
  },

  async run(t) {
    const { page, assert } = t;
    const tiles = () => page.$$eval('.watchlist-grid .watchlist-item:not([hidden]) a.list-card', (as) => as.map((a) => ({
      href: a.getAttribute('href'),
      title: a.querySelector('h3 span').textContent.trim(),
      year: Number(a.querySelector('h3 .year').textContent.trim()) || null,
      meta: (a.querySelector('.watchlist-meta') || {}).textContent || null,
    })));
    const minutes = (meta) => {
      const m = /(?:(\d+)h)?\s*(?:(\d+)m)?/.exec((meta || '').replace('/ep', '').trim());
      return m && (m[1] || m[2]) ? Number(m[1] || 0) * 60 + Number(m[2] || 0) : null;
    };
    const seeded = (list) => list.map((x) => Number(x.href.replace('/movie/', ''))).filter((id) => MOVIES[id]);
    const param = (name) => new URL(page.url()).searchParams.get(name);

    // Picks an option from a bar menu in place; returns once the URL has name=value and the swap is done.
    async function choose(menu, label, name, value) {
      await t.pressSel(`.tonight-bar details[data-menu="${menu}"] > summary`);
      await t.waitFor((m) => document.querySelector(`.tonight-bar details[data-menu="${m}"]`)?.open, menu);
      const option = await page.evaluateHandle((m, l) => [...document.querySelectorAll(`.tonight-bar details[data-menu="${m}"] a.bb-option`)]
        .find((a) => a.querySelector('.bb-option-label').textContent.trim() === l), menu, label);
      assert(option.asElement(), `no "${label}" in ${menu}`);
      await t.press(option);
      await t.waitFor(([n, v]) => new URL(location.href).searchParams.get(n) === v && !document.querySelector('[aria-busy="true"]'), [name, value]);
    }

    await t.step('login', () => t.login());

    await t.step('lengths are stored for the seeded titles (looked up in the background on the first visit)', async () => {
      const deadline = Date.now() + 60000;
      let missing = null;
      while (Date.now() < deadline) {
        await t.go('/watchlist?status=want_to_watch&type=movie&sort=shortest');
        const list = await tiles();
        missing = ids.filter((id) => !list.some((x) => x.href === href(id) && x.meta));
        if (!missing.length) break;
        await new Promise((r) => setTimeout(r, 3000));
      }
      assert(!missing.length, `no length yet for ${missing.join(', ')}`);
      return 'all 8 have a length';
    });

    await t.step('Length: each option keeps only titles of that length, in place, with one history entry', async () => {
      await t.go('/watchlist');
      const entries = await page.evaluate(() => history.length);
      const token = await t.mark();
      assert(await page.$('.tonight-bar details[data-menu="length"]'), 'no Length menu');
      await t.noOverflow();
      await choose('length', 'Under 90 min', 'len', 'under90');
      let list = await tiles();
      assert(JSON.stringify(seeded(list).sort()) === JSON.stringify([104, 862].sort()), `under 90: ${seeded(list)}`);
      assert(list.every((x) => minutes(x.meta) !== null && minutes(x.meta) <= 90), `a tile over 90: ${list.map((x) => x.meta)}`);
      const count = await page.$eval('[data-tonight-count]', (e) => e.textContent.trim());
      assert(count === `${list.length} titles` || (list.length === 1 && count === '1 title'), `count "${count}" for ${list.length}`);
      await choose('length', 'Under 2 hours', 'len', 'under2h');
      list = await tiles();
      assert([104, 862, 116149, 137, 76].every((id) => seeded(list).includes(id)) && !seeded(list).includes(949), `under 2h: ${seeded(list)}`);
      await choose('length', '2 hours+', 'len', '2h');
      list = await tiles();
      assert(JSON.stringify(seeded(list).sort()) === JSON.stringify([949, 398978, 947].sort()), `2h+: ${seeded(list)}`);
      assert(list.every((x) => minutes(x.meta) > 120), `a tile under 2h: ${list.map((x) => x.meta)}`);
      await t.stillHere(token);
      assert((await page.evaluate(() => history.length)) === entries, 'filters added history entries');
      await t.shot('length-2h');
      return `${list.length} titles over 2 hours`;
    });

    await t.step('Genre and Year (decade, then an exact year) combine; Reset clears everything', async () => {
      await t.go('/watchlist?status=want_to_watch&type=movie');
      await choose('genre', 'Comedy', 'genre', 'comedy');
      let list = await tiles();
      assert([862, 116149, 137].every((id) => seeded(list).includes(id)) && ![104, 949, 76].some((id) => seeded(list).includes(id)), `comedy: ${seeded(list)}`);
      await choose('year', '1990s', 'decade', '1990s');
      assert(await page.$eval('.tonight-bar details[data-menu="year"]', (d) => d.open), 'the Year menu stays open on the decade');
      list = await tiles();
      assert(JSON.stringify(seeded(list).sort()) === JSON.stringify([862, 137].sort()), `comedy 1990s: ${seeded(list)}`);
      assert(list.every((x) => x.year >= 1990 && x.year <= 1999), `years ${list.map((x) => x.year)}`);
      const year = await page.evaluateHandle(() => [...document.querySelectorAll('.tonight-bar details[data-menu="year"] a.bb-option')]
        .find((a) => a.textContent.trim() === '1995'));
      await t.press(year);
      await t.waitFor(() => new URL(location.href).searchParams.get('year') === '1995' && !document.querySelector('[aria-busy="true"]'));
      list = await tiles();
      assert(JSON.stringify(seeded(list)) === JSON.stringify([862]), `comedy 1995: ${seeded(list)}`);
      await t.pressSel('.tonight-reset');
      await t.waitFor(() => !new URL(location.href).searchParams.has('genre') && !document.querySelector('[aria-busy="true"]'));
      assert(!(await page.$('.tonight-reset')), 'Reset still shown');
      list = await tiles();
      assert(ids.every((id) => list.some((x) => x.href === href(id))), 'Reset did not bring every seeded title back');
      return 'comedy → 1990s → 1995 → reset';
    });

    await t.step('each sort orders the tab', async () => {
      await t.go('/watchlist?status=want_to_watch&type=movie');
      await choose('sort', 'Shortest first', 'sort', 'shortest');
      let list = await tiles();
      const lengths = list.map((x) => minutes(x.meta)).filter((m) => m !== null);
      assert(lengths.every((m, i) => i === 0 || m >= lengths[i - 1]), `not shortest first: ${lengths}`);
      assert(seeded(list).indexOf(116149) < seeded(list).indexOf(949) && seeded(list).indexOf(949) < seeded(list).indexOf(947), `seeded order ${seeded(list)}`);
      await choose('sort', 'Highest rated', 'sort', 'rating');
      list = await tiles();
      const scores = list.map((x) => Number((x.meta || '').replace('TMDB', '').trim())).filter((s) => s > 0);
      assert(scores.length >= ids.length && scores.every((s, i) => i === 0 || s <= scores[i - 1]), `not highest rated first: ${scores}`);
      await choose('sort', 'Newest release', 'sort', 'newest');
      let years = (await tiles()).map((x) => x.year).filter(Boolean);
      assert(years.every((y, i) => i === 0 || y <= years[i - 1]), `not newest first: ${years}`);
      await choose('sort', 'Oldest release', 'sort', 'oldest');
      years = (await tiles()).map((x) => x.year).filter(Boolean);
      assert(years.every((y, i) => i === 0 || y >= years[i - 1]), `not oldest first: ${years}`);
      await choose('sort', 'Title A-Z', 'sort', 'title');
      const names = (await tiles()).map((x) => x.title);
      const sorted = [...names].sort((a, b) => a.localeCompare(b, 'en', { sensitivity: 'accent' }));
      assert(JSON.stringify(names) === JSON.stringify(sorted), `not A-Z: ${names.join(' | ')}`);
      await t.noOverflow();
      return `${names.length} titles, five sorts`;
    });

    await t.step('reload and Back from a title keep the filters; other tabs keep them too', async () => {
      await t.go('/watchlist?status=want_to_watch&type=movie&genre=comedy&sort=shortest');
      const before = await tiles();
      await page.reload({ waitUntil: 'networkidle2' });
      assert(param('genre') === 'comedy' && param('sort') === 'shortest', `reload lost the filters: ${page.url()}`);
      assert(JSON.stringify(await tiles()) === JSON.stringify(before), 'reload changed the tiles');
      await t.navClick(`.watchlist-grid a.list-card[href="${before[0].href}"]`);
      await Promise.all([page.waitForNavigation({ waitUntil: 'networkidle2', timeout: 90000 }), page.goBack()]);
      assert(param('genre') === 'comedy' && param('sort') === 'shortest', `Back lost the filters: ${page.url()}`);
      assert(await page.$eval('.tonight-bar details[data-menu="genre"]', (d) => d.classList.contains('is-set')), 'Genre not shown as set after Back');
      const seen = await page.$eval('.watchlist-tabs a[data-status="watched"]', (a) => a.getAttribute('href'));
      assert(seen.includes('genre=comedy') && seen.includes('sort=shortest'), `Seen tab link ${seen}`);
      return before.map((x) => x.title).slice(0, 3).join(', ');
    });

    await t.step('Surprise me picks only matching titles (10 picks)', async () => {
      await t.go('/watchlist?status=want_to_watch&type=movie&len=under2h&genre=comedy');
      const allowed = (await tiles()).map((x) => x.href);
      assert(allowed.length >= 3, `only ${allowed.length} matching`);
      await t.pressSel('[data-surprise]');
      await t.waitFor(() => document.querySelector('#surpriseModal.visible .surprise-pick'));
      const got = [await page.$eval('#surpriseModal .surprise-pick', (a) => a.getAttribute('href'))];
      for (let i = 0; i < 9; i++) {
        const prev = got[got.length - 1];
        await t.pressSel('#surpriseModal [data-surprise-again]');
        await t.waitFor((b) => {
          const a = document.querySelector('#surpriseModal .surprise-pick');
          return a && a.getAttribute('href') !== b && !document.querySelector('[data-surprise-body][aria-busy]');
        }, prev);
        got.push(await page.$eval('#surpriseModal .surprise-pick', (a) => a.getAttribute('href')));
      }
      assert(got.every((h) => allowed.includes(h)), `picked outside the filter: ${got.filter((h) => !allowed.includes(h))}`);
      await page.keyboard.press('Escape');
      await t.waitFor(() => !document.querySelector('#surpriseModal.visible'));
      return `${new Set(got).size} distinct of ${allowed.length}`;
    });

    await t.step('TV: episode lengths (Under 1 hour), and switching keeps the genre but drops the length', async () => {
      await t.go('/watchlist?status=want_to_watch&type=movie&len=under90&genre=comedy');
      const tv = await page.evaluateHandle(() => [...document.querySelectorAll('[data-view-links="type"] a')].find((a) => a.textContent.trim() === 'TV'));
      await t.press(tv);
      await t.waitFor(() => new URL(location.href).searchParams.get('type') === 'tv' && !document.querySelector('[aria-busy="true"]'));
      assert(param('genre') === 'comedy' && !param('len'), `TV switch: ${page.url()}`);
      await t.go('/watchlist?status=want_to_watch&type=tv&sort=shortest');
      const deadline = Date.now() + 45000;
      let list = await tiles();
      while (Date.now() < deadline && !SHOWS.every((id) => list.some((x) => x.href === `/tv/${id}` && x.meta))) {
        await new Promise((r) => setTimeout(r, 3000));
        await page.reload({ waitUntil: 'networkidle2' });
        list = await tiles();
      }
      assert(SHOWS.every((id) => list.some((x) => x.href === `/tv/${id}` && (x.meta || '').endsWith('/ep'))), `episode lengths ${list.map((x) => x.meta)}`);
      // TMDB's episode length for a show can be its last episode's (a long finale), so the check follows what is shown.
      const want = list.filter((x) => minutes(x.meta) !== null && minutes(x.meta) <= 60).map((x) => x.href);
      await choose('length', 'Under 1 hour', 'len', 'under1h');
      list = await tiles();
      assert(list.length > 0 && JSON.stringify(list.map((x) => x.href).sort()) === JSON.stringify(want.sort()), `under 1 hour: ${list.map((x) => x.href)} want ${want}`);
      assert(list.every((x) => (x.meta || '').endsWith('/ep') && minutes(x.meta) <= 60), `episode lengths ${list.map((x) => x.meta)}`);
      await t.noOverflow();
      await t.shot('tv-under1h');
      return list.map((x) => `${x.title} ${x.meta}`).join(', ');
    });
  },
};
