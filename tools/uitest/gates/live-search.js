#!/usr/bin/env node
// Release gate (2026-12-27, user: "I'd imagine we can't have a thing that shows search results as I type letters right?"
// ... "wouldn't we hit our limits?"): the header search's live dropdown (static/live-search.js, GET /search/suggest).
// On the laptop (Chrome 1536x730 @1.25) and iPhone 13, 13 mini, 14 Pro Max (WebKit):
// - typing shows the dropdown with titles (poster, title, type, year); fewer suggestion requests than keystrokes;
// - a slow answer for older text ("matr") never replaces the newer one ("matrix"); a "busy" answer keeps the rows shown;
// - laptop: arrows + Enter open the picked title page, Escape closes; phones: a tap on a row opens its title page, a tap
//   outside closes; Enter (nothing picked) still opens the full results page /?q=;
// - phones: the dropdown fits the screen's width, rows are at least 40px tall, the page behind is locked while it is open
//   (and scrolls again once closed), and with the keyboard up (a shorter window stands in) it stays on screen;
// - signed out: no header search, and /search/suggest answers no suggestions; no console or CSP errors.
// The stale, busy and short answers are canned (page.route); everything else is the real app and TMDB. Seeds nothing.
//   node tools/uitest/gates/live-search.js --base http://localhost:PORT [--out dir]
const { runGate, sleep } = require('../lib/gate');

const STALE = 'Stale Answer Zzq';
const canned = (title, n) => ({
  busy: false,
  items: Array.from({ length: n }, (_, i) => ({ type: 'movie', id: 603, title: `${title} ${i + 1}`, year: 1999, image: null, detail: null, href: '/movie/603' })),
});

runGate('live-search', async (g) => {
  const { base, check } = g;

  // Signed out: the page has no header search, and the endpoint gives no suggestions (the login redirect).
  const anon = await fetch(`${base}/search/suggest?q=heat`, { redirect: 'manual' });
  const anonBody = anon.status === 200 ? await anon.text() : '';
  check('signed-out', '/search/suggest gives no suggestions', anon.status !== 200 || !/"items":\[\{/.test(anonBody), `status ${anon.status}`);

  const locked = (page) => page.evaluate(() => getComputedStyle(document.documentElement).overflowY === 'hidden');
  const listOpen = (page) => page.evaluate(() => { const l = document.getElementById('navSearchList'); return !!l && !l.hidden; });
  const rowTitles = (page) => page.$$eval('#navSearchList .live-search-item[data-type] .live-search-title', (els) => els.map((e) => e.textContent));

  async function run(dev) {
    const touch = dev !== 'laptop';
    const page = await g.device(dev);
    const errors = g.watch(page, []);
    if (dev === 'laptop') {
      await page.goto(`${base}/login`);
      check(dev, 'signed out: no header search on the login page', (await page.locator('#navSearchList').count()) === 0);
    }
    await g.login(page);
    await page.goto(`${base}/`);
    const input = page.locator('#navSearchInput');
    await input.waitFor();
    const focus = () => (touch ? input.tap() : input.click());

    // Canned answers: a slow one for "matr" (the stale answer), "busy" for "inceptionx", three rows for "zzgate".
    await page.route('**/search/suggest?*', async (route) => {
      const q = new URL(route.request().url()).searchParams.get('q');
      if (q === 'matr') {
        await sleep(2500);
        await route.fulfill({ json: canned(STALE, 3) }).catch(() => {});
      } else if (q === 'inceptionx') {
        await route.fulfill({ json: { items: [], busy: true } });
      } else if (q === 'zzgate') {
        await route.fulfill({ json: canned('Gate row', 2) });
      } else {
        await route.continue();
      }
    });
    let asked = [];
    page.on('request', (r) => { if (r.url().includes('/search/suggest')) asked.push(new URL(r.url()).searchParams.get('q')); });

    // 1. Typing: the dropdown shows titles; fewer requests than keystrokes.
    await focus();
    await page.keyboard.type('inception', { delay: 70 });
    await page.locator('#navSearchList:not([hidden]) .live-search-item[data-type]').first().waitFor({ timeout: 20000 });
    await page.waitForTimeout(400);
    const titles = await rowTitles(page);
    check(dev, 'typing shows live results', titles.some((t) => /inception/i.test(t)), titles.slice(0, 4).join(' | '));
    check(dev, 'fewer suggestion requests than keystrokes', asked.length >= 1 && asked.length < 9, `${asked.length} requests for 9 keys: ${asked.join(',')}`);
    check(dev, 'the box says the list is open (aria-expanded)', (await input.getAttribute('aria-expanded')) === 'true');
    const posters = await page.$$eval('#navSearchList .live-search-thumb img', (imgs) => imgs.map((i) => i.src));
    check(dev, 'posters come from image.tmdb.org in a small size', posters.length > 0 && posters.every((s) => /^https:\/\/image\.tmdb\.org\/t\/p\/(w92|w154|w185)\//.test(s)), `${posters.length} posters`);

    // 2. "busy" keeps the rows shown.
    asked = [];
    await page.keyboard.type('x');
    await page.waitForTimeout(900);
    const afterBusy = await rowTitles(page);
    check(dev, 'a busy answer keeps the rows shown', asked.includes('inceptionx') && (await listOpen(page)) && afterBusy.join() === titles.join(), `asked ${asked.join(',')}; ${afterBusy.length} rows`);
    await page.keyboard.press('Backspace');
    await page.waitForTimeout(150);
    check(dev, 'backspacing to text already asked costs no request', !asked.includes('inception'), asked.join(','));

    // 3. Phones: fits the width, tall enough rows, the page behind is locked.
    if (touch) {
      const geo = await page.evaluate(() => {
        const r = document.getElementById('navSearchList').getBoundingClientRect();
        const rows = [...document.querySelectorAll('#navSearchList [role="option"]')].map((e) => e.getBoundingClientRect().height);
        return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, vw: document.documentElement.clientWidth, vh: window.innerHeight, minRow: Math.min(...rows) };
      });
      check(dev, 'the dropdown fits the screen width', geo.left >= 0 && geo.right <= geo.vw && geo.right - geo.left >= geo.vw - 24, JSON.stringify(geo));
      check(dev, 'the dropdown ends on screen', geo.bottom <= geo.vh, `bottom ${Math.round(geo.bottom)} of ${geo.vh}`);
      check(dev, 'rows are at least 40px tall', geo.minRow >= 40, `smallest ${geo.minRow}`);
      check(dev, 'the page behind is locked while it is open', await locked(page));
      await g.shot(page, `${dev}-dropdown.png`);
    } else {
      check(dev, 'a mouse never locks the page', !(await locked(page)));
      await g.shot(page, `${dev}-dropdown.png`);
    }

    // 4. Picking a result opens its title page.
    if (touch) {
      await Promise.all([page.waitForURL(/\/(movie|tv)\/\d+/), page.locator('#navSearchList .live-search-item[data-type]').first().tap()]);
    } else {
      await page.keyboard.press('ArrowDown');
      const activeId = await input.getAttribute('aria-activedescendant');
      check(dev, 'ArrowDown picks the first row (aria-activedescendant)', activeId === 'navSearchOpt0', activeId);
      await Promise.all([page.waitForURL(/\/(movie|tv)\/\d+/), page.keyboard.press('Enter')]);
    }
    check(dev, 'picking a result opens its title page', /\/(movie|tv)\/\d+/.test(new URL(page.url()).pathname), new URL(page.url()).pathname);

    // 5. A slow answer for older text never replaces the newer one.
    await page.goto(`${base}/`);
    await focus();
    await page.keyboard.type('matr', { delay: 40 });
    await page.waitForTimeout(500); // "matr" is asked (and hangs)
    await page.keyboard.type('ix', { delay: 40 });
    await page.locator('#navSearchList:not([hidden]) .live-search-item[data-type]').first().waitFor({ timeout: 20000 });
    await page.waitForTimeout(2800); // the stale answer would have landed by now
    const now = await rowTitles(page);
    check(dev, 'a stale answer never replaces the newer one', now.length > 0 && !now.some((t) => t.includes(STALE)) && now.some((t) => /matrix/i.test(t)), now.slice(0, 3).join(' | '));

    // 6. Closing: Escape (laptop) or a tap outside (phones); then the page scrolls again.
    await input.fill('');
    await page.keyboard.type('zzgate', { delay: 30 });
    await page.locator('#navSearchList:not([hidden]) .live-search-item[data-type]').first().waitFor();
    if (touch) {
      // With the keyboard up (a shorter window stands in for it): the dropdown stays on screen.
      const size = page.viewportSize();
      await page.setViewportSize({ width: size.width, height: 380 });
      await page.waitForTimeout(300);
      const short = await page.evaluate(() => {
        const r = document.getElementById('navSearchList').getBoundingClientRect();
        return { top: Math.round(r.top), bottom: Math.round(r.bottom), h: window.innerHeight };
      });
      check(dev, 'with the keyboard up the dropdown stays on screen', short.top >= 0 && short.bottom <= short.h, JSON.stringify(short));
      await page.setViewportSize(size);
      await page.waitForTimeout(300);
      const spot = await page.evaluate(() => {
        const list = document.getElementById('navSearchList').getBoundingClientRect();
        for (let y = Math.round(list.bottom) + 30; y < window.innerHeight - 100; y += 20) {
          for (const x of [12, Math.round(window.innerWidth / 2), window.innerWidth - 12]) {
            const el = document.elementFromPoint(x, y);
            if (el && !el.closest('a, button, input, select, textarea, label, summary, .site-header, .bottom-nav, [role="button"]')) return { x, y };
          }
        }
        return null;
      });
      if (spot) await page.touchscreen.tap(spot.x, spot.y);
      await page.waitForTimeout(300);
      check(dev, 'a tap outside closes it', spot && !(await listOpen(page)), JSON.stringify(spot));
      check(dev, 'closed: the page scrolls again', !(await locked(page)));
    } else {
      await page.keyboard.press('Escape');
      check(dev, 'Escape closes it', !(await listOpen(page)) && (await input.getAttribute('aria-expanded')) === 'false');
      await input.fill('zzgate'); // answered from the page's memory: it opens again at once
      await page.locator('#navSearchList:not([hidden]) .live-search-item[data-type]').first().waitFor();
      await page.mouse.click(20, 500); // the empty margin beside the page's content
      await page.waitForTimeout(200);
      check(dev, 'a click outside closes it', !(await listOpen(page)));
    }

    // 7. Enter with nothing picked still opens the full results page.
    await input.fill('');
    await focus();
    await page.keyboard.type('heat', { delay: 40 });
    await page.waitForTimeout(150);
    await Promise.all([page.waitForURL((u) => u.pathname === '/' && u.searchParams.get('q') === 'heat'), page.keyboard.press('Enter')]);
    check(dev, 'Enter still opens the full results page', new URL(page.url()).searchParams.get('q') === 'heat', page.url().replace(base, ''));
    check(dev, 'the results page starts with the dropdown closed', !(await listOpen(page)));

    check(dev, 'no console or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
    await page.context().close();
  }

  for (const dev of ['laptop', 'iphone13', 'iphone375', 'iphone430']) await run(dev);
});
