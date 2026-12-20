// Official list categories and share links (2026-12-06): /lists/official's tabs in place, Discover's series row, the Share
// button (share sheet stubbed, then "Link copied"), and the logged-out views: a shareable list read-only with its link
// preview, other lists and title pages asking for a login, a tap -> login -> back on the list, /lists/official read-only.
// Seeds three lists of its own: an official public "... Movies in Order" list (Series), a hidden official list and an
// ordinary public list (deleted at the end with the run's other lists).
// Private share links (2026-12-07): a fourth, private list: its owner's Share makes a secret /s/{token} link, a visitor
// sees it read-only ("A list by ..."), New link kills the old link and Turn off the new one.
const { createList } = require('../lib/api');

const STAR_WARS = [11, 1891, 1892]; // A New Hope, The Empire Strikes Back, Return of the Jedi

module.exports = {
  name: 'sharelinks',
  description: 'Official tabs + Discover series row, Share button, logged-out list / official pages, login and back',

  async setup(env) {
    const nameA = `${env.prefix} share Star Wars Movies in Order`;
    const a = await createList(env.api, nameA, STAR_WARS.map((id) => ['movie', id]));
    await env.api.must('PATCH', `/lists/${a}`, { isOfficial: true, isPublic: true });
    const hidden = await createList(env.api, `${env.prefix} share hidden`, [['movie', 603]]);
    await env.api.must('PATCH', `/lists/${hidden}`, { isOfficial: true });
    const plain = await createList(env.api, `${env.prefix} share plain`, [['movie', 603]]);
    await env.api.must('PATCH', `/lists/${plain}`, { isPublic: true });
    const detail = await env.api.must('GET', `/lists/${a}`);
    if (detail.category !== 'series') throw new Error(`"${nameA}" is in ${detail.category}, not series`);
    const priv = await createList(env.api, `${env.prefix} share private`, [['movie', 603], ['movie', 11]]);
    return { a, hidden, plain, nameA, priv };
  },

  async reset(env, data) {
    await env.api.call('DELETE', `/lists/${data.a}/saved`);
    await env.api.call('DELETE', `/lists/${data.priv}/share-link`);
  },

  async run(t) {
    const { page, assert, base } = t;
    const { a, hidden, plain, nameA, priv } = t.data;
    const tileNames = (p, sel) => p.$$eval(`${sel} .list-tile-name`, (els) => els.map((e) => e.textContent.trim()));
    const stubShare = (p) => p.evaluate(() => {
      window.__shared = null;
      Object.defineProperty(navigator, 'share', { configurable: true, value: (d) => { window.__shared = d; return Promise.resolve(); } });
      Object.defineProperty(navigator, 'canShare', { configurable: true, value: () => true });
    });
    const pressOn = async (p, sel) => {
      const h = await p.$(sel);
      assert(h, `missing ${sel}`);
      await h.evaluate((el) => el.scrollIntoView({ block: 'center', behavior: 'instant' }));
      if (t.mobile) await h.tap(); else await h.click();
    };

    await t.step('login', () => t.login());

    await t.step('/lists/official: Series tab and All in place, the URL replaced', async () => {
      await t.go('/lists/official');
      const tabs = await page.$$eval('.official-tabs .official-tab', (els) => els.map((e) => e.dataset.tab));
      assert(tabs[0] === 'all' && tabs.includes('series'), `tabs ${tabs.join(',')}`);
      assert(await page.$('.official-page-title .share-button[data-share-current]'), 'no Share button beside the heading');
      const token = await t.mark();
      const depth = await page.evaluate(() => history.length);
      await t.pressSel('.official-tab[data-tab="series"]');
      await t.waitFor(() => document.querySelector('#officialView')?.dataset.activeTab === 'series' && location.search.includes('category=series'));
      await t.stillHere(token);
      const names = await tileNames(page, '.official-grid');
      assert(names.includes(nameA), `the series tab lacks the seeded list: ${names.slice(0, 4).join(' | ')}`);
      await t.shot('official-series-tab');
      await t.noOverflow();
      await t.pressSel('.official-tab[data-tab="all"]');
      await t.waitFor(() => document.querySelector('#officialView')?.dataset.activeTab === 'all' && !location.search.includes('category'));
      assert(await page.$('#officialView .official-rows #official-series'), 'All has no Series row');
      assert((await page.evaluate(() => history.length)) === depth, 'tabs pushed history entries');
      await t.stillHere(token);
      await t.noOverflow();
      return `${tabs.length} tabs`;
    });

    await t.step('Discover: the series list is in its own row, not in Official', async () => {
      await t.go('/discover');
      await t.waitFor(() => document.querySelector('#discover-series-lists'));
      const series = await tileNames(page, '#discover-series-lists');
      const official = await tileNames(page, '#discover-official-lists').catch(() => []);
      assert(series.includes(nameA), `series row: ${series.slice(0, 4).join(' | ')}`);
      assert(!official.includes(nameA), 'the series list is in the Official row too');
      await page.evaluate(() => document.querySelector('#discover-series-lists').scrollIntoView({ block: 'center', behavior: 'instant' }));
      await t.shot('discover-series-row');
      await t.noOverflow();
      return `${series.length} series lists`;
    });

    await t.step('list page: Share opens the share sheet with the list link', async () => {
      await t.go(`/list/${a}`);
      assert(await page.$('.list-head-row .share-button'), 'no Share button in the title row');
      await stubShare(page);
      const token = await t.mark();
      await t.pressSel('.list-head-row .share-button');
      await t.waitFor(() => window.__shared);
      const shared = await page.evaluate(() => window.__shared);
      await t.stillHere(token);
      assert(shared.url === `${base}/list/${a}`, `url ${shared.url}`);
      assert(shared.title === nameA, `title ${shared.title}`);
      assert(shared.text === '3 movies · Ratelog', `text ${shared.text}`);
      await t.shot('list-share-button');
      await t.noOverflow();
      return shared.text;
    });

    await t.step('list page: without a share sheet, Share copies the link', async () => {
      await page.browserContext().overridePermissions(base, ['clipboard-read', 'clipboard-write', 'clipboard-sanitized-write']);
      await page.evaluate(() => Object.defineProperty(navigator, 'share', { configurable: true, value: undefined }));
      await t.pressSel('.list-head-row .share-button');
      await t.waitFor(() => document.querySelector('.share-toast.visible'));
      const text = await page.$eval('.share-toast', (e) => e.textContent.trim());
      assert(text === 'Link copied', `toast "${text}"`);
      const copied = await page.evaluate(() => navigator.clipboard.readText()).catch(() => null);
      assert(copied === null || copied === `${base}/list/${a}`, `clipboard ${copied}`);
      await t.shot('list-link-copied');
      return copied ? `copied ${copied.replace(base, '')}` : text;
    });

    let preview = null;
    await t.step('logged out: the shared list is read-only, posters lazy, preview tags', async () => {
      const v = await t.newVisitor();
      try {
        await t.go(`/list/${a}`, v);
        assert(v.url() === `${base}/list/${a}`, `landed on ${v.url().replace(base, '')}`);
        assert(await v.$('.share-public-bar .share-login'), 'no Log in bar');
        assert(!(await v.$('.bottom-nav, .nav-search, .list-actions, .list-save, form')), 'signed-in controls on the visitor page');
        const cards = await v.$$eval('.shared-grid .list-card', (els) => els.map((e) => ({
          href: e.getAttribute('href'),
          rank: (e.querySelector('.list-rank') || {}).textContent,
          img: e.querySelector('img') && { src: e.querySelector('img').getAttribute('src'), lazy: e.querySelector('img').getAttribute('loading') },
        })));
        assert(cards.length === STAR_WARS.length, `${cards.length} cards`);
        assert(cards.map((c) => c.rank).join(',') === '1,2,3', `ranks ${cards.map((c) => c.rank).join(',')}`);
        assert(cards.every((c) => c.href === `/login?next=%2Flist%2F${a}`), `hrefs ${cards[0].href}`);
        assert(cards.every((c) => c.img && c.img.src.startsWith('https://image.tmdb.org/') && c.img.lazy === 'lazy'), 'posters not lazy CDN images');
        const og = await v.$$eval('meta[property^="og:"], meta[name^="twitter:"]', (els) => Object.fromEntries(els.map((e) => [e.getAttribute('property') || e.getAttribute('name'), e.content])));
        assert(og['og:title'] === nameA, `og:title ${og['og:title']}`);
        assert(og['og:url'] === `${base}/list/${a}`, `og:url ${og['og:url']}`);
        assert(og['og:image'].startsWith(`${base}/list/${a}/preview.png?v=`), `og:image ${og['og:image']}`);
        assert(og['twitter:card'] === 'summary_large_image', 'twitter card');
        preview = og['og:image'];
        await stubShare(v);
        await pressOn(v, '.shared-head .share-button');
        await v.waitForFunction(() => window.__shared, { timeout: 10000 });
        const shared = await v.evaluate(() => window.__shared);
        assert(shared.url === `${base}/list/${a}`, `visitor share url ${shared.url}`);
        await t.shot('visitor-list', false, v);
        await t.noOverflow(v);
        return `${cards.length} posters, ${og['og:description']}`;
      } finally {
        await v.browserContext().close();
      }
    });

    await t.step('logged out: the preview image renders (1200x630 PNG)', async () => {
      assert(preview, 'no og:image from the previous step');
      const v = await t.newVisitor();
      try {
        await t.go(`/list/${a}`, v);
        const info = await v.evaluate(async (url) => {
          const r = await fetch(url);
          const blob = await r.blob();
          const img = await createImageBitmap(blob);
          return { status: r.status, type: r.headers.get('content-type'), cache: r.headers.get('cache-control'), w: img.width, h: img.height };
        }, preview);
        assert(info.status === 200 && info.type === 'image/png', `${info.status} ${info.type}`);
        assert(info.w === 1200 && info.h === 630, `${info.w}x${info.h}`);
        assert(/public/.test(info.cache || ''), `cache ${info.cache}`);
        if (t.vpName === 'desktop') {
          await v.setViewport({ width: 1200, height: 630 });
          await v.goto(preview, { waitUntil: 'load' });
          await t.shot('preview-image', false, v);
        }
        return `${info.w}x${info.h}, ${info.cache}`;
      } finally {
        await v.browserContext().close();
      }
    });

    await t.step('logged out: hidden and ordinary lists, title pages and the Lists tab ask for a login', async () => {
      const v = await t.newVisitor();
      try {
        for (const path of [`/list/${hidden}`, `/list/${plain}`, `/list/${hidden}/preview.png`, '/movie/11', '/lists', '/discover']) {
          await t.go(path, v);
          assert(new URL(v.url()).pathname === '/login', `${path} -> ${v.url().replace(base, '')}`);
        }
        return 'all to /login';
      } finally {
        await v.browserContext().close();
      }
    });

    await t.step('logged out: tap a title -> log in -> back on the list', async () => {
      const v = await t.newVisitor();
      try {
        await t.go(`/list/${a}`, v);
        await t.navClick('.shared-grid .list-card', v);
        assert(v.url() === `${base}/login?next=%2Flist%2F${a}`, `tap went to ${v.url().replace(base, '')}`);
        assert((await v.$eval('input[name=next]', (i) => i.value)) === `/list/${a}`, 'the form lost the way back');
        await t.shot('visitor-login', false, v);
        await t.submitLogin(v);
        assert(v.url() === `${base}/list/${a}`, `after login: ${v.url().replace(base, '')}`);
        assert(await v.$('.list-head .list-save.is-page'), 'not the signed-in list page');
        assert(await v.$('.list-head-row .share-button'), 'no Share button signed in');
        return 'back on the list, signed in';
      } finally {
        await v.browserContext().close();
      }
    });

    await t.step('logged out: /lists/official read-only, tabs in place', async () => {
      const v = await t.newVisitor();
      try {
        await t.go('/lists/official', v);
        assert(await v.$('.share-public-bar'), 'no Log in bar');
        assert(!(await v.$('.list-save, .list-tile-seen, .list-back, .bottom-nav')), 'signed-in parts on the visitor page');
        assert(await v.$('.official-page-title .share-button[data-share-current]'), 'no Share button');
        await pressOn(v, '.official-tab[data-tab="series"]');
        await v.waitForFunction(() => document.querySelector('#officialView')?.dataset.activeTab === 'series', { timeout: 20000 });
        const names = await tileNames(v, '.official-grid');
        assert(names.includes(nameA), `series tab: ${names.slice(0, 3).join(' | ')}`);
        assert(!names.some((n) => n.includes('share hidden')), 'the hidden list is listed');
        await stubShare(v);
        await pressOn(v, '.official-page-title .share-button');
        await v.waitForFunction(() => window.__shared, { timeout: 10000 });
        const shared = await v.evaluate(() => window.__shared);
        assert(shared.url === `${base}/lists/official?category=series`, `shares ${shared.url}`);
        await t.shot('visitor-official-series', false, v);
        await t.noOverflow(v);
        return shared.url.replace(base, '');
      } finally {
        await v.browserContext().close();
      }
    });

    // --- Private share links (2026-12-07) ---
    let secret = null;
    await t.step('private list: Share makes a secret link, the menu shows "Link sharing: On"', async () => {
      await t.go(`/list/${priv}`);
      assert(await page.$('.list-head-row .share-create-form .share-button[data-share-create]'), 'no owner Share button');
      assert(await page.$eval('[data-share-link-items]', (e) => e.hidden), 'link items shown while off');
      await stubShare(page);
      const token = await t.mark();
      await t.pressSel('.list-head-row .share-create-form .share-button');
      await t.waitFor(() => window.__shared);
      const shared = await page.evaluate(() => window.__shared);
      await t.stillHere(token);
      assert(new RegExp(`^${base}/s/[A-Za-z0-9_-]{22}$`).test(shared.url), `url ${shared.url}`);
      assert(!(await page.$eval('[data-share-link-items]', (e) => e.hidden)), '"Link sharing: On" not shown');
      secret = shared.url.replace(base, '');
      await t.noOverflow();
      return '/s/…';
    });

    await t.step('logged out: the secret link is read-only, "A list by ...", taps ask for a login', async () => {
      assert(secret, 'no link from the previous step');
      const v = await t.newVisitor();
      try {
        await t.go(secret, v);
        // The text after the owner's picture or initial (2026-12-20).
        const by = await v.$eval('.shared-owner > span:last-child', (e) => e.textContent.trim());
        assert(/^A list by /.test(by), `owner line "${by}"`);
        assert(await v.$('.share-public-bar .share-login'), 'no Log in bar');
        assert(!(await v.$('.list-actions, .tile-seen, .tile-rate, form')), 'signed-in controls on the visitor page');
        const hrefs = await v.$$eval('.shared-grid .list-card', (els) => els.map((e) => e.getAttribute('href')));
        assert(hrefs.length === 2 && hrefs.every((h) => h === `/login?next=${encodeURIComponent(secret)}`), `hrefs ${hrefs[0]}`);
        await t.go(`/list/${priv}`, v);
        assert(new URL(v.url()).pathname === '/login', `/list/${priv} -> ${v.url().replace(base, '')}`);
        await t.go(secret, v);
        await t.shot('visitor-private-link', false, v);
        await t.noOverflow(v);
        return by;
      } finally {
        await v.browserContext().close();
      }
    });

    await t.step('New link kills the old link, Turn off kills the new one (in place)', async () => {
      assert(secret, 'no link from the first step');
      const ownerUrl = () => page.$eval('.share-create-form [data-share]', (b) => b.dataset.shareUrl || '');
      await t.pressSel('.list-actions-trigger');
      const token = await t.mark();
      await t.pressSel('[data-share-renew] button');
      await t.waitFor((old) => { const b = document.querySelector('.share-create-form [data-share]'); return b && b.dataset.shareUrl && !b.dataset.shareUrl.endsWith(old); }, secret);
      await t.stillHere(token);
      const fresh = (await ownerUrl()).replace(base, '');
      await t.pressSel('.list-actions-trigger');
      await t.pressSel('.share-link-items form[action$="/share-link/off"] button');
      await t.waitFor(() => document.querySelector('.share-create-form [data-share]')?.hasAttribute('data-share-create'));
      const v = await t.newVisitor();
      try {
        for (const link of [secret, fresh]) {
          await t.go(link, v);
          assert(await v.$('.share-gone'), `${link} still opens`);
        }
        await t.shot('visitor-link-gone', false, v);
        return 'old and new links: "turned off" page';
      } finally {
        await v.browserContext().close();
      }
    }, { allow: /(HTTP 404 |@ )\/s\// }); // the dead links' "turned off" page is a deliberate 404
  },
};
