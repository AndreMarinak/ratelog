// Shared plumbing for the release-gate checks in tools/uitest/gates/ (2026-12-07): arguments, Playwright browsers and
// devices, sign-in, a throwaway API token (made with the account password, kept in memory, revoked in `finally`), API calls
// with 429 back-off, seeded lists named `<gate> <stamp> ...` (deleted at the end), OK / FAIL lines in the suite's format
// and the exit code. See docs/testing.md "Release-gate checks".
//
//   node tools/uitest/gates/<gate>.js --base http://localhost:PORT [--out dir] [--user admin] [--password admin]
const fs = require('fs');
const path = require('path');
const { loadPlaywright } = require('./pwcompat');

function parseArgs(argv) {
  const a = { base: null, out: null, user: process.env.UITEST_USER || 'admin', password: process.env.UITEST_PASSWORD || 'admin' };
  for (let i = 0; i < argv.length; i++) {
    const k = argv[i];
    const v = () => { const x = argv[++i]; if (x === undefined) throw new Error(`${k} needs a value`); return x; };
    if (k === '--base') a.base = v().replace(/\/+$/, '');
    else if (k === '--out') a.out = v();
    else if (k === '--user') a.user = v();
    else if (k === '--password') a.password = v();
    else throw new Error(`unknown argument ${k}`);
  }
  return a;
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/**
 * Runs gate `name`: `body(g)` gets { base, out, user, password, prefix, pw, api, device(name), check, shot, watch, login }.
 * Devices: laptop (Chrome 1536x730 @1.25, the user's Windows laptop), iphone13, iphone375 (13 mini), iphone430 (14 Pro Max).
 */
async function runGate(name, body) {
  let args;
  try { args = parseArgs(process.argv.slice(2)); } catch (e) { console.error(e.message); process.exit(2); }
  if (!args.base) { console.error(`usage: node tools/uitest/gates/${name}.js --base http://localhost:PORT [--out dir]`); process.exit(2); }
  const stamp = new Date().toISOString().replace(/\D/g, '').slice(0, 14);
  const prefix = `${name} ${stamp}`;
  const out = path.resolve(args.out || path.join(__dirname, '..', 'screenshots', `${name}-${stamp}`));
  fs.mkdirSync(out, { recursive: true });
  const pw = loadPlaywright();
  const DEVICES = {
    laptop: ['chromium', { viewport: { width: 1536, height: 730 }, deviceScaleFactor: 1.25 }],
    laptop1440: ['chromium', { viewport: { width: 1440, height: 900 } }], // the suites' desktop width (MacBook 14")
    iphone13: ['webkit', { ...pw.devices['iPhone 13'] }],
    iphone375: ['webkit', { ...pw.devices['iPhone 13 Mini'] }],
    iphone430: ['webkit', { ...pw.devices['iPhone 14 Pro Max'] }],
  };
  const browsers = {};
  const results = [];
  console.log(`gate ${name} against ${args.base}; screenshots ${out}`);

  const check = (label, step, ok, detail = '') => {
    const line = `[${name}/${label}] ${ok ? 'OK  ' : 'FAIL'} ${step}${detail ? (ok ? ` (${detail})` : `: ${detail}`) : ''}`;
    results.push({ ok: !!ok, line });
    console.log(line);
    return !!ok;
  };
  /** Collects console errors and page errors (known noise ignored) into `errors`; `errors.stop()` detaches it. */
  const watch = (page, errors) => {
    const noise = /favicon\.ico|maxresdefault/;
    const onConsole = (m) => { if (m.type() === 'error' && !noise.test(m.text() + (m.location()?.url || ''))) errors.push('console: ' + m.text().slice(0, 200)); };
    const onError = (e) => errors.push('pageerror: ' + String(e.message || e).slice(0, 200));
    const onDialog = (d) => d.accept().catch(() => {});
    page.on('console', onConsole);
    page.on('pageerror', onError);
    page.on('dialog', onDialog);
    errors.stop = () => { page.off('console', onConsole); page.off('pageerror', onError); page.off('dialog', onDialog); };
    return errors;
  };
  /** A new context + page for a device, signed out. Close it with `await page.context().close()`. */
  const device = async (dev) => {
    const [engine, opts] = DEVICES[dev];
    if (!browsers[engine]) browsers[engine] = await pw[engine].launch({ headless: true });
    const ctx = await browsers[engine].newContext(opts);
    const page = await ctx.newPage();
    page.setDefaultTimeout(30000);
    page.setDefaultNavigationTimeout(90000);
    return page;
  };
  const login = async (page) => {
    await page.goto(args.base + '/login');
    await page.fill('input[name="username"]', args.user);
    await page.fill('input[name="password"]', args.password);
    await Promise.all([page.waitForURL((u) => !u.pathname.startsWith('/login')), page.click('form[action="/login/process"] [type=submit]')]);
    return new URL(page.url()).pathname;
  };
  const shot = (page, file) => page.screenshot({ path: path.join(out, file.replace(/[^a-z0-9.-]+/gi, '-')) });

  let tokenPage = null;
  let token = null;
  const call = async (method, p, bodyJson, ok = [200, 201, 204]) => {
    for (let attempt = 0; attempt < 8; attempt++) {
      const r = await fetch(`${args.base}/api/v1${p}`, {
        method,
        headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
        body: bodyJson === undefined ? undefined : JSON.stringify(bodyJson),
      });
      if (r.status === 429) { await sleep(Math.min(Number(r.headers.get('retry-after')) || 5, 30) * 1000); continue; }
      const text = await r.text();
      let json = null;
      try { json = text ? JSON.parse(text) : null; } catch (e) { json = text; }
      if (!ok.includes(r.status)) throw new Error(`${method} ${p} -> ${r.status} ${String(text).slice(0, 200)}`);
      return json;
    }
    throw new Error(`${method} ${p}: still rate limited after 8 tries`);
  };
  const api = {
    call,
    /** A list named `<prefix> <suffix>` from [[type, tmdbId], ...]; `extra` goes into the POST body. Returns the list. */
    async list(suffix, items, extra = {}) {
      const r = await call('POST', '/lists', { name: `${prefix} ${suffix}`, items: items.map(([type, tmdbId]) => ({ type, tmdbId })), ...extra });
      const unresolved = (r.items && r.items.unresolved) || [];
      if (unresolved.length) throw new Error(`list ${suffix}: unresolved ${JSON.stringify(unresolved).slice(0, 200)}`);
      return r.list;
    },
  };

  try {
    // The token: made in a signed-in laptop page through the form that asks for the account password.
    tokenPage = await device('laptop');
    await login(tokenPage);
    await tokenPage.goto(args.base + '/settings/api');
    await tokenPage.fill('form.api-create-form input[name=name]', prefix);
    const pass = tokenPage.locator('form.api-create-form input[name=password]');
    if (await pass.count()) await pass.fill(args.password);
    await Promise.all([tokenPage.waitForLoadState('load'), tokenPage.click('form.api-create-form [type=submit]')]);
    await tokenPage.waitForSelector('#newTokenValue');
    token = await tokenPage.inputValue('#newTokenValue');
    if (!/^rl_/.test(token || '')) throw new Error('the token page showed no new token');
    await body({ ...args, out, prefix, pw, api, device, check, shot, watch, login });
  } catch (e) {
    check('setup', 'run', false, String(e && e.message || e).split('\n')[0]);
  } finally {
    const notes = [];
    try {
      if (token) {
        let n = 0;
        for (const l of (await call('GET', '/lists')) || []) {
          if ((l.name || '').startsWith(prefix)) { await call('DELETE', `/lists/${l.id}`, undefined, [204, 404]); n += 1; }
        }
        notes.push(`${n} lists deleted`);
      }
    } catch (e) { check('cleanup', 'delete seeded lists', false, e.message); }
    try {
      if (tokenPage) {
        let revoked = 0;
        for (let i = 0; i < 5; i++) {
          await tokenPage.goto(args.base + '/settings/api');
          const found = await tokenPage.evaluate((p) => {
            const row = [...document.querySelectorAll('.api-token-row')].find((r) => (r.querySelector('strong')?.textContent || '').startsWith(p));
            if (!row) return false;
            row.querySelector('form').id = 'gate-revoke';
            return true;
          }, prefix);
          if (!found) break;
          tokenPage.once('dialog', (d) => d.accept().catch(() => {}));
          await Promise.all([tokenPage.waitForLoadState('load'), tokenPage.click('#gate-revoke [type=submit]')]);
          revoked += 1;
        }
        notes.push(`${revoked} token revoked`);
        if (token && !revoked) check('cleanup', 'token revoked', false, 'no token row found');
      }
    } catch (e) { check('cleanup', 'revoke token', false, e.message); }
    for (const b of Object.values(browsers)) await b.close().catch(() => {});
    console.log(`cleanup: ${notes.join(', ')}`);
  }
  const passed = results.filter((r) => r.ok).length;
  console.log(`== ${name}: ${passed}/${results.length} passed`);
  fs.writeFileSync(path.join(out, 'results.txt'), results.map((r) => r.line).join('\n') + '\n');
  console.log(passed === results.length ? 'ALL PASSED' : `FAILED (${results.length - passed} failing steps)`);
  process.exit(passed === results.length ? 0 : 1);
}

module.exports = { runGate, sleep };
