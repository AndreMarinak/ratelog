#!/usr/bin/env node
// WebKit tap check (2026-12-07): the iPhone-only tap problems the Chrome-based suite can't see, in Playwright's WebKit
// (iPhone 13, 13 mini 375, 14 Pro Max 430) plus Chrome on the user's laptop (1536x730 at 125%). See docs/testing.md
// "WebKit tap check".
//   - tapping the poster ☰ / eye / ★ opens the "⋯" chooser, with no navigation to the title page;
//   - a tap outside closes the chooser, the rate picker, the add-to-list sheet, the search Year menu, a Discover filter
//     menu, a Watchlist "What fits tonight" menu and a list's Sort menu; a tap inside keeps each open; a drag outside
//     (a scroll) closes nothing;
//   - after tapping a tab only one tab looks selected and none has a focus ring; the keyboard still gets one (laptop);
//   - a show rated as a whole offers no "Mark as not seen".
// It seeds its own data through the API (a token made with the account password, revoked in `finally`) and puts the titles
// it touched back as they were. The app must run with SESSION_COOKIE_SECURE=false (WebKit on Windows drops the Secure
// cookie over plain http).
//
//   PLAYWRIGHT_CORE=<path to playwright-core> node tools/uitest/webkit-taps.js --base http://localhost:8251 [--out dir]
//     [--devices ip13,ip375,ip430,laptop] [--user admin --password admin]
const fs = require('fs');
const path = require('path');

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => {
  if (a.startsWith('--')) acc.push([a.slice(2), all[i + 1] && !all[i + 1].startsWith('--') ? all[i + 1] : 'true']);
  return acc;
}, []));
const BASE = (args.base || '').replace(/\/$/, '');
if (!BASE) { console.error('usage: node tools/uitest/webkit-taps.js --base http://localhost:PORT'); process.exit(2); }
const USER = args.user || process.env.UITEST_USER || 'admin';
const PASSWORD = args.password || process.env.UITEST_PASSWORD || 'admin';
const STAMP = new Date().toISOString().replace(/\D/g, '').slice(0, 14);
const OUT = args.out || path.join(__dirname, 'screenshots', `webkit-taps-${STAMP}`);
const PREFIX = `webkittaps ${STAMP}`;
const pw = require(process.env.PLAYWRIGHT_CORE || 'playwright-core');
const { devices } = pw;

const DEVICES = {
  ip13: { label: 'webkit-iPhone13', engine: 'webkit', opts: devices['iPhone 13'] },
  ip375: { label: 'webkit-375', engine: 'webkit', opts: devices['iPhone 13 Mini'] },
  ip430: { label: 'webkit-430', engine: 'webkit', opts: devices['iPhone 14 Pro Max'] },
  laptop: { label: 'chrome-1536', engine: 'chromium', opts: { viewport: { width: 1536, height: 730 }, deviceScaleFactor: 1.25 } },
};
const chosen = (args.devices || 'ip13,ip375,ip430,laptop').split(',').map((d) => DEVICES[d.trim()]).filter(Boolean);

// Titles the check puts in a known state (and puts back afterwards).
const WHIPLASH = 244786; // on the watchlist only: ☰
const TOY_STORY = 862; // seen, not rated: the eye
const INCEPTION = 27205; // rated: ★ 8
const THE_OFFICE = 2316; // a show rated as a whole
const LIST_EXTRA = [14160, 354912]; // Up, Coco: unseen, in the list
const IGNORED = /favicon\.ico|maxresdefault/;

let failures = 0;
const results = [];
function report(device, name, ok, detail) {
  const line = `[${device}] ${ok ? 'OK  ' : 'FAIL'} ${name}${detail ? ` (${detail})` : ''}`;
  results.push(line);
  console.log(line);
  if (!ok) failures += 1;
}

// ---------- API ----------
function makeApi(token) {
  return async function call(method, p, body, ok = [200, 201, 204]) {
    for (let attempt = 0; attempt < 6; attempt++) {
      const r = await fetch(`${BASE}/api/v1${p}`, {
        method,
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
        body: body === undefined ? undefined : JSON.stringify(body),
      });
      if (r.status === 429) { await new Promise((res) => setTimeout(res, 5000)); continue; }
      const text = await r.text();
      const json = text ? (() => { try { return JSON.parse(text); } catch (e) { return text; } })() : null;
      if (!ok.includes(r.status)) throw new Error(`${method} ${p}: HTTP ${r.status}`);
      return { status: r.status, json };
    }
    throw new Error(`${method} ${p}: rate limited`);
  };
}

async function login(page) {
  await page.goto(`${BASE}/login`);
  await page.fill('input[name=username]', USER);
  await page.fill('input[name=password]', PASSWORD);
  await Promise.all([page.waitForURL((u) => !u.pathname.startsWith('/login')), page.click('button[type=submit], input[type=submit]')]);
}

async function createToken(page) {
  await page.goto(`${BASE}/settings/api`);
  await page.fill('form.api-create-form input[name=name]', PREFIX);
  const pass = page.locator('form.api-create-form input[name=password]');
  if (await pass.count()) await pass.fill(PASSWORD);
  await Promise.all([page.waitForLoadState('load'), page.click('form.api-create-form [type=submit]')]);
  await page.waitForSelector('#newTokenValue');
  const token = await page.inputValue('#newTokenValue');
  if (!/^rl_/.test(token || '')) throw new Error('no new token shown');
  return token;
}

async function revokeTokens(page) {
  for (let i = 0; i < 5; i++) {
    await page.goto(`${BASE}/settings/api`);
    const found = await page.evaluate((p) => {
      const row = [...document.querySelectorAll('.api-token-row')].find((r) => (r.querySelector('strong')?.textContent || '').startsWith(p));
      if (!row) return false;
      row.querySelector('form').id = 'webkittaps-revoke';
      return true;
    }, PREFIX);
    if (!found) return;
    page.once('dialog', (d) => d.accept());
    await Promise.all([page.waitForLoadState('load'), page.click('#webkittaps-revoke [type=submit]')]);
  }
}

/** What the check changes, read first so it can be put back: status (+ watchlist) and rating per title. */
async function readState(api) {
  const statuses = (await api('GET', '/statuses')).json.items || [];
  const st = (type, id) => statuses.find((s) => s.type === type && s.tmdbId === id) || null;
  const rating = async (type, id) => {
    const r = await api('GET', `/ratings/${type}/${id}`, undefined, [200, 404]);
    return r.status === 200 ? r.json : null;
  };
  const movies = {};
  for (const id of [WHIPLASH, TOY_STORY, INCEPTION, ...LIST_EXTRA]) movies[id] = { status: st('movie', id), rating: await rating('movie', id) };
  return { movies, office: { status: st('tv', THE_OFFICE), rating: await rating('tv', THE_OFFICE) } };
}

async function putBack(api, before) {
  for (const [id, b] of Object.entries(before.movies)) {
    if (b.rating) {
      const body = b.rating.mode === 'detailed' && b.rating.categories ? { ...b.rating.categories } : { score: b.rating.score };
      await api('PUT', `/ratings/movie/${id}`, { ...body, reviewTitle: b.rating.reviewTitle || '', reviewText: b.rating.reviewText || '' });
    } else await api('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]);
    await restoreStatus(api, 'movie', id, b.status);
  }
  const o = before.office;
  if (o.rating && o.rating.showScore != null) await api('PUT', `/ratings/tv/${THE_OFFICE}`, { score: o.rating.showScore });
  else await api('DELETE', `/ratings/tv/${THE_OFFICE}`, undefined, [204, 404]);
  await restoreStatus(api, 'tv', THE_OFFICE, o.status);
}

async function restoreStatus(api, type, id, s) {
  await api('DELETE', `/statuses/${type}/${id}`, undefined, [204, 404]);
  if (!s) return;
  if (s.status && s.status !== 'want_to_watch') await api('PUT', `/statuses/${type}/${id}`, { status: s.status });
  if (s.onWatchlist || s.status === 'want_to_watch') await api('PUT', `/watchlist/${type}/${id}`);
}

async function seed(api) {
  for (const id of [WHIPLASH, TOY_STORY, INCEPTION, ...LIST_EXTRA]) {
    await api('DELETE', `/ratings/movie/${id}`, undefined, [204, 404]);
    await api('DELETE', `/statuses/movie/${id}`, undefined, [204, 404]);
  }
  await api('PUT', `/watchlist/movie/${WHIPLASH}`);
  await api('PUT', `/statuses/movie/${TOY_STORY}`, { status: 'watched' });
  await api('PUT', `/ratings/movie/${INCEPTION}`, { score: 8 });
  await api('DELETE', `/statuses/tv/${THE_OFFICE}`, undefined, [204, 404]);
  await api('PUT', `/ratings/tv/${THE_OFFICE}`, { score: 8 });
  const items = [TOY_STORY, INCEPTION, ...LIST_EXTRA].map((tmdbId) => ({ tmdbId, type: 'movie' }));
  const list = (await api('POST', '/lists', { name: `${PREFIX} list`, items })).json.list;
  // An official public list, so /lists/official has tabs (All + its category).
  const official = (await api('POST', '/lists', { name: `${PREFIX} Toy Story Movies in Order`, items: items.slice(0, 2) })).json.list;
  await api('PATCH', `/lists/${official.id}`, { isOfficial: true, isPublic: true });
  return { listId: list.id };
}

async function deleteLists(api) {
  const lists = (await api('GET', '/lists')).json || [];
  for (const l of lists) if ((l.name || '').startsWith(PREFIX)) await api('DELETE', `/lists/${l.id}`, undefined, [204, 404]);
}

// ---------- page helpers ----------
const visible = (page, sel) => page.evaluate((s) => [...document.querySelectorAll(s)].some((el) => el.getClientRects().length > 0 && getComputedStyle(el).visibility !== 'hidden'), sel);
const chooserOpen = (page) => visible(page, '.tile-menu:not([hidden])');

async function tapAt(page, x, y) {
  await page.touchscreen.tap(x, y);
  await page.waitForTimeout(400);
}

/** A tap (touch) or a click (mouse) on the middle of the first visible element matching `sel`. */
async function press(page, sel, touch) {
  // The page scrolls smoothly (generic.css), so scroll instantly, then measure.
  const found = await page.evaluate((s) => {
    const el = [...document.querySelectorAll(s)].find((e) => e.getClientRects().length > 0);
    if (!el) return false;
    el.scrollIntoView({ block: 'center', behavior: 'instant' });
    return true;
  }, sel);
  if (!found) throw new Error(`nothing visible for ${sel}`);
  await page.waitForTimeout(200);
  const box = await page.evaluate((s) => {
    const el = [...document.querySelectorAll(s)].find((e) => e.getClientRects().length > 0);
    const r = el.getBoundingClientRect();
    return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
  }, sel);
  if (touch) await tapAt(page, box.x, box.y);
  else { await page.mouse.click(box.x, box.y); await page.waitForTimeout(400); }
  return box;
}

/** A point outside every element in `sels`, on plain page content (not a link or a control) when possible. */
async function plainPointOutside(page, sels) {
  return page.evaluate((list) => {
    const avoid = list.flatMap((s) => [...document.querySelectorAll(s)]).filter((el) => el.getClientRects().length);
    const w = window.innerWidth;
    const h = window.innerHeight;
    for (let y = 70; y < h - 90; y += 12) {
      for (let x = 12; x < w - 12; x += 24) {
        const el = document.elementFromPoint(x, y);
        if (!el || avoid.some((a) => a.contains(el) || el.contains(a))) continue;
        if (el.closest('a, button, summary, input, select, textarea, label, details, [role=button], .site-header, .bottom-nav, [data-tile-actions]')) continue;
        return { x, y, tag: el.tagName.toLowerCase() + (el.className && typeof el.className === 'string' ? '.' + el.className.split(' ')[0] : '') };
      }
    }
    return null;
  }, sels);
}

/**
 * A point inside `sel` on something that isn't a control (a heading or padding), as far from every control as possible:
 * WebKit moves a tap on plain content to a clickable element within a finger's reach (touch adjustment, as on an iPhone),
 * so a point next to ✕ or a menu link would test that control instead. `gap` is its distance to the nearest control.
 */
async function plainPointInside(page, sel) {
  return page.evaluate((s) => {
    const box = [...document.querySelectorAll(s)].find((e) => e.getClientRects().length);
    if (!box) return null;
    const CONTROLS = 'a, button, summary, input, select, textarea, label, [role=button], [role=menuitem], [role=menuitemradio]';
    const controls = [...document.querySelectorAll(CONTROLS)].filter((c) => c.getClientRects().length).map((c) => c.getBoundingClientRect());
    const r = box.getBoundingClientRect();
    const top = Math.max(r.top, 0);
    const bottom = Math.min(r.bottom, window.innerHeight);
    let best = null;
    for (let y = top + 4; y < bottom - 4; y += 4) {
      for (let x = r.left + 4; x < r.right - 4; x += 6) {
        const el = document.elementFromPoint(x, y);
        if (!el || !box.contains(el) || el.closest(CONTROLS)) continue;
        const gap = Math.min(...controls.map((c) => Math.hypot(Math.max(c.left - x, 0, x - c.right), Math.max(c.top - y, 0, y - c.bottom))));
        if (!best || gap > best.gap) best = { x, y, gap: Math.round(gap) };
      }
    }
    return best;
  }, sel);
}

/**
 * A tap inside `sel` on plain content. A real tap when a spot is at least 22px from every control; closer than that WebKit
 * may move the tap onto the control (touch adjustment), so the tap's events are sent to that spot by script instead, which
 * still checks that our outside-tap handlers count it as inside.
 */
async function tapInside(page, sel) {
  const pt = await plainPointInside(page, sel);
  if (!pt) throw new Error(`no plain spot inside ${sel}`);
  if (pt.gap >= 22) {
    await tapAt(page, pt.x, pt.y);
    return `real tap ${pt.gap}px clear`;
  }
  await page.evaluate(({ x, y }) => {
    const el = document.elementFromPoint(x, y);
    const opts = { bubbles: true, cancelable: true, composed: true, pointerId: 78, pointerType: 'touch', isPrimary: true, button: 0, clientX: x, clientY: y };
    el.dispatchEvent(new PointerEvent('pointerdown', opts));
    el.dispatchEvent(new PointerEvent('pointerup', opts));
    el.dispatchEvent(new MouseEvent('click', opts));
  }, pt);
  await page.waitForTimeout(300);
  return `scripted tap (${pt.gap}px from a control)`;
}

/** A drag that starts outside (pointer events only: a scroll, not a tap): nothing may close. */
async function dragOutside(page, pt) {
  await page.evaluate(({ x, y }) => {
    const el = document.elementFromPoint(x, y) || document.body;
    const opts = (dy) => ({ bubbles: true, cancelable: true, composed: true, pointerId: 77, pointerType: 'touch', isPrimary: true, button: 0, clientX: x, clientY: y + dy });
    el.dispatchEvent(new PointerEvent('pointerdown', opts(0)));
    el.dispatchEvent(new PointerEvent('pointermove', opts(30)));
    el.dispatchEvent(new PointerEvent('pointerup', opts(60)));
  }, pt);
  await page.waitForTimeout(250);
}

async function go(page, url) {
  try {
    await page.goto(BASE + url, { waitUntil: 'load' });
  } catch (e) {
    if (!/interrupted by another navigation/.test(e.message)) throw e;
    await page.waitForLoadState('load');
  }
  await page.waitForTimeout(500);
}

async function step(device, name, fn) {
  try {
    const detail = await fn();
    report(device, name, true, detail);
  } catch (e) {
    report(device, name, false, e.message.split('\n')[0]);
  }
}

function assert(cond, msg) { if (!cond) throw new Error(msg); }

// ---------- checks ----------
async function touchChecks(page, label, data, shot) {
  const D = label;
  const sameUrl = async (fn) => {
    const before = page.url();
    await fn();
    await page.waitForTimeout(300);
    return page.url() === before;
  };

  // 1. The poster marks open the chooser.
  await step(D, 'tap ☰ opens the chooser, no navigation', async () => {
    await go(page, '/?q=whiplash');
    const sel = `[data-tile-actions][data-key="movie:${WHIPLASH}"] .tile-saved`;
    assert(await visible(page, sel), 'no visible ☰ on Whiplash');
    const tag = await page.$eval(sel, (el) => el.tagName);
    const stayed = await sameUrl(() => press(page, sel, true));
    assert(stayed, `navigated to ${page.url()}`);
    assert(await chooserOpen(page), 'chooser not open');
    await press(page, '.tile-menu [data-menu-close]', true);
    assert(!(await chooserOpen(page)), '✕ did not close it');
    return `<${tag.toLowerCase()}>`;
  });

  for (const [name, sel] of [
    ['eye', `[data-key="movie:${TOY_STORY}"] .tile-seen button`],
    ['★', `[data-key="movie:${INCEPTION}"] a.tile-rate`],
  ]) {
    await step(D, `tap the ${name} opens the chooser, no navigation`, async () => {
      await go(page, `/list/${data.listId}`);
      const stayed = await sameUrl(() => press(page, sel, true));
      assert(stayed, `navigated to ${page.url()}`);
      assert(await chooserOpen(page), 'chooser not open');
      await press(page, '.tile-menu [data-menu-close]', true);
    });
  }

  // 2. Outside taps.
  const openChooser = async () => {
    await press(page, `[data-key="movie:${LIST_EXTRA[0]}"] [data-tile-menu]`, true);
    assert(await chooserOpen(page), 'chooser did not open');
  };
  await step(D, 'chooser: tap inside stays, tap outside closes (no navigation)', async () => {
    await go(page, `/list/${data.listId}`);
    await openChooser();
    const inside = await tapInside(page, '.tile-menu');
    assert(await chooserOpen(page), `a tap inside closed it (${inside})`);
    const stayed = await sameUrl(() => tapAt(page, 30, 90));
    assert(stayed, `navigated to ${page.url()}`);
    assert(!(await chooserOpen(page)), 'still open after a tap on the backdrop');
    return `inside: ${inside}`;
  });

  await step(D, 'rate picker: tap inside stays, tap outside closes', async () => {
    await go(page, `/list/${data.listId}`);
    await openChooser();
    await press(page, '.tile-menu [data-menu-act="rate"]', true);
    assert(await visible(page, '.tile-rate-pop:not([hidden])'), 'picker not open');
    const inside = await tapInside(page, '.tile-rate-pop');
    assert(await visible(page, '.tile-rate-pop:not([hidden])'), `a tap inside closed it (${inside})`);
    const stayed = await sameUrl(() => tapAt(page, 30, 90));
    assert(stayed, `navigated to ${page.url()}`);
    assert(!(await visible(page, '.tile-rate-pop:not([hidden])')), 'still open after a tap outside');
    return `inside: ${inside}`;
  });

  await step(D, 'add-to-list sheet: tap inside stays, tap outside closes', async () => {
    await go(page, `/list/${data.listId}`);
    await openChooser();
    await press(page, '.tile-menu [data-menu-act="lists"]', true);
    await page.waitForSelector('#addToListModal.visible', { timeout: 8000 });
    await page.waitForTimeout(400);
    const inside = await tapInside(page, '#addToListModal > div');
    assert(await visible(page, '#addToListModal.visible'), `a tap inside closed it (${inside})`);
    // Tap the dimmed strip above the sheet. Its height depends on how many lists the account has (65 lists put the
    // sheet's top at 53px on an iPhone 13), so measure it instead of tapping a fixed point.
    const top = await page.$eval('#addToListModal > div', (d) => d.getBoundingClientRect().top);
    assert(top >= 20, `no backdrop left above the sheet (top ${Math.round(top)}px)`);
    const y = Math.round(top / 2);
    const stayed = await sameUrl(() => tapAt(page, 30, y));
    assert(stayed, `navigated to ${page.url()}`);
    await page.waitForTimeout(300);
    assert(!(await page.$('#addToListModal.visible')), `still open after a tap on the backdrop (30, ${y})`);
    return `inside: ${inside}; backdrop tap at y=${y}`;
  });

  const menuCheck = async (name, url, summarySel, openSel, extra) => {
    await step(D, `${name}: tap inside stays, drag outside stays, tap outside closes`, async () => {
      await go(page, url);
      if (extra) await extra();
      await press(page, summarySel, true);
      const isOpen = () => page.evaluate((s) => !!document.querySelector(s), openSel);
      assert(await isOpen(), 'menu did not open');
      const inside = await tapInside(page, `${openSel} > :not(summary)`);
      assert(await isOpen(), `a tap inside closed it (${inside})`);
      const out = await plainPointOutside(page, [openSel]);
      assert(out, 'no plain point outside the menu');
      await dragOutside(page, out);
      assert(await isOpen(), 'a drag (scroll) outside closed it');
      await tapAt(page, out.x, out.y);
      assert(!(await isOpen()), `still open after a tap on ${out.tag}`);
      return `inside: ${inside}; outside: ${out.tag}`;
    });
  };
  await menuCheck('search Year menu', '/?q=star', 'details.bb-menu[data-menu="year"] > summary, details.bb-menu > summary', 'details.bb-menu[open]');
  await menuCheck('Discover filter menu', '/discover?view=grid', '.browse-bar details.bb-menu > summary', 'details.bb-menu[open]');
  await menuCheck('Watchlist tonight menu', '/watchlist?type=movie', '.tonight-menus details.bb-menu > summary, details.bb-menu > summary', 'details.bb-menu[open]');
  await menuCheck('list Sort menu', `/list/${data.listId}`, 'details[data-list-sort] > summary', 'details[data-list-sort][open]');

  // 3. One selected tab, no ring.
  await step(D, 'list tabs: after a tap one tab looks selected, no focus ring', async () => {
    await go(page, `/list/${data.listId}`);
    await press(page, '.list-filter-tabs .status-segment:not(.active)', true);
    await page.waitForTimeout(800);
    const st = await tabState(page, '.list-filter-tabs .status-segment');
    await page.screenshot({ path: shot('list-tabs') });
    assert(st.selected === 1, `${st.selected} tabs look selected`);
    assert(!st.ring, `focus ring on ${st.ring}`);
    return `active "${st.activeText}"`;
  });
  await step(D, 'official list tabs: after a tap one tab looks selected, no focus ring', async () => {
    await go(page, '/lists/official');
    await press(page, '.official-tab:not(.active)', true);
    await page.waitForTimeout(900);
    const st = await tabState(page, '.official-tab');
    await page.screenshot({ path: shot('official-tabs') });
    assert(st.selected === 1, `${st.selected} tabs look selected`);
    assert(!st.ring, `focus ring on ${st.ring}`);
    return `active "${st.activeText}"`;
  });

  // 4. Whole-rated show.
  await step(D, 'whole-rated show: chooser has no "Mark as not seen"', async () => {
    await go(page, '/?q=the%20office');
    await press(page, `[data-key="tv:${THE_OFFICE}"] [data-tile-menu]`, true);
    assert(await chooserOpen(page), 'chooser not open');
    const seen = await page.$eval('.tile-menu [data-menu-act="seen"]', (el) => ({ hidden: el.hidden, text: el.textContent.replace(/\s+/g, ' ').trim() }));
    const menuText = await page.$eval('.tile-menu', (el) => el.innerText);
    assert(!/Mark as not seen/i.test(menuText), `menu offers: ${seen.text}`);
    assert(/stays seen/i.test(seen.text), `seen row: ${seen.text}`);
    await press(page, '.tile-menu [data-menu-close]', true);
    return seen.text;
  });
}

/** How many tabs look selected (accent border or a filled background) and whether the focused one draws a ring. */
async function tabState(page, sel) {
  return page.evaluate((s) => {
    const tabs = [...document.querySelectorAll(s)].filter((t) => t.getClientRects().length);
    const active = tabs.find((t) => t.classList.contains('active'));
    const look = (t) => { const cs = getComputedStyle(t); return `${cs.borderColor}|${cs.backgroundColor}|${cs.color}`; };
    const activeLook = active ? look(active) : '';
    const selected = tabs.filter((t) => look(t) === activeLook).length;
    const plain = tabs.filter((t) => t !== active).map(look);
    const odd = plain.filter((l, i, all) => all.indexOf(l) === i).length > 1;
    const f = document.activeElement;
    const cs = f ? getComputedStyle(f) : null;
    const ring = f && f !== document.body && cs.outlineStyle !== 'none' && parseFloat(cs.outlineWidth) > 0 ? (f.className || f.tagName) : '';
    return { selected: selected + (odd ? 1 : 0), ring, activeText: active ? active.textContent.replace(/\s+/g, ' ').trim() : '' };
  }, sel);
}

async function laptopChecks(page, label, data, shot) {
  const D = label;
  await step(D, 'keyboard Tab shows a focus ring on a tab, and keeps it after Enter', async () => {
    await go(page, `/list/${data.listId}`);
    await page.mouse.click(5, 300);
    let ring = null;
    for (let i = 0; i < 60; i++) {
      await page.keyboard.press('Tab');
      ring = await page.evaluate(() => {
        const f = document.activeElement;
        if (!f || !f.matches('.list-filter-tabs .status-segment:not(.active)')) return null;
        const cs = getComputedStyle(f);
        return { style: cs.outlineStyle, width: cs.outlineWidth, text: f.textContent.trim() };
      });
      if (ring) break;
    }
    assert(ring, 'Tab never reached an inactive list tab');
    assert(ring.style !== 'none' && parseFloat(ring.width) >= 2, `no ring: ${ring.style} ${ring.width}`);
    await page.keyboard.press('Enter');
    await page.waitForTimeout(900);
    const after = await page.evaluate(() => {
      const f = document.activeElement;
      const cs = getComputedStyle(f);
      return { cls: f.className, style: cs.outlineStyle, width: cs.outlineWidth };
    });
    await page.screenshot({ path: shot('keyboard-ring') });
    assert(/status-segment/.test(after.cls) && after.style !== 'none', `after Enter: ${after.cls} ${after.style}`);
    return `${ring.text}: ${ring.style} ${ring.width}`;
  });

  await step(D, 'mouse click on a tab: one selected, no ring', async () => {
    await go(page, `/list/${data.listId}`);
    await press(page, '.list-filter-tabs .status-segment:not(.active)', false);
    await page.waitForTimeout(800);
    const st = await tabState(page, '.list-filter-tabs .status-segment');
    await page.screenshot({ path: shot('mouse-tabs') });
    assert(st.selected === 1, `${st.selected} tabs look selected`);
    assert(!st.ring, `focus ring on ${st.ring}`);
  });

  await step(D, 'whole-rated show: the eye says "you rated it"', async () => {
    await go(page, '/?q=the%20office');
    const label = await page.$eval(`[data-key="tv:${THE_OFFICE}"] .tile-seen button`, (el) => el.getAttribute('aria-label'));
    assert(/you rated it/i.test(label), label);
    return label;
  });

  await step(D, 'Year menu still closes on an outside click', async () => {
    await go(page, '/?q=star');
    await press(page, 'details.bb-menu > summary', false);
    assert(await page.$('details.bb-menu[open]'), 'did not open');
    const out = await plainPointOutside(page, ['details.bb-menu[open]']);
    await page.mouse.click(out.x, out.y);
    await page.waitForTimeout(300);
    assert(!(await page.$('details.bb-menu[open]')), 'still open');
  });
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  const chromium = await pw.chromium.launch({ headless: true });
  const setupCtx = await chromium.newContext();
  const setupPage = await setupCtx.newPage();
  let api = null;
  let before = null;
  const browsers = [chromium];
  try {
    await login(setupPage);
    const token = await createToken(setupPage);
    api = makeApi(token);
    before = await readState(api);
    const data = await seed(api);
    for (const d of chosen) {
      const browser = d.engine === 'webkit' ? (browsers.webkit || (browsers.webkit = await pw.webkit.launch({ headless: true }))) : chromium;
      if (d.engine === 'webkit' && !browsers.includes(browser)) browsers.push(browser);
      const ctx = await browser.newContext({ ...d.opts });
      const page = await ctx.newPage();
      const errors = [];
      page.on('console', (m) => { if (m.type() === 'error' && !IGNORED.test(m.text() + (m.location()?.url || ''))) errors.push(m.text().slice(0, 160)); });
      page.on('pageerror', (e) => errors.push(e.message.slice(0, 160)));
      const shot = (name) => path.join(OUT, `${d.label}-${name}.png`);
      await login(page);
      if (d.engine === 'webkit') await touchChecks(page, d.label, data, shot);
      else await laptopChecks(page, d.label, data, shot);
      report(d.label, 'no console, page or CSP errors', errors.length === 0, errors.slice(0, 3).join(' | '));
      await ctx.close();
    }
  } catch (e) {
    report('setup', 'run', false, e.message);
  } finally {
    try {
      if (api) {
        await deleteLists(api);
        if (before) await putBack(api, before);
      }
      await revokeTokens(setupPage);
    } catch (e) {
      report('cleanup', 'restore + revoke', false, e.message);
    }
    for (const b of browsers) await b.close().catch(() => {});
    if (browsers.webkit) await browsers.webkit.close().catch(() => {});
  }
  fs.writeFileSync(path.join(OUT, 'results.txt'), results.join('\n') + '\n');
  console.log(failures ? `FAILED (${failures})` : 'ALL PASSED', `- screenshots in ${OUT}`);
  process.exit(failures ? 1 : 0);
})();
