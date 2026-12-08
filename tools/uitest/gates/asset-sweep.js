#!/usr/bin/env node
// Release gate (2026-12-07, from the b1speed release): static files. The login page is gzipped and links content-hashed
// files; a hashed file is cached for a year and its plain URL is still served (revalidated); then 11 main pages, signed in,
// on the laptop (Chrome 1536x730 @1.25) and iPhone 13 (WebKit): every same-origin JS / CSS URL is hashed, no static file
// fails, no console or CSP errors. Seeds one list (for /list/{id}), deleted at the end.
//   node tools/uitest/gates/asset-sweep.js --base http://localhost:PORT [--out dir]
const { runGate } = require('../lib/gate');

runGate('asset-sweep', async (g) => {
  const { base, check } = g;
  const list = await g.api.list('assets', [['movie', 550], ['tv', 1399], ['movie', 13]]);
  const PAGES = ['/', '/discover', '/watchlist', '/lists', '/lists/official', `/list/${list.id}`, '/movie/550', '/tv/1399', '/stats', '/community', '/?q=star'];

  // Headers: gzip on a page, a year on a hashed file, revalidation on a plain one.
  const html = await fetch(`${base}/login`, { headers: { 'Accept-Encoding': 'gzip' } });
  check('headers', 'login page gzip', html.headers.get('content-encoding') === 'gzip', html.headers.get('content-encoding'));
  const body = await html.text();
  const hashed = (body.match(/\/[a-z-]+-[0-9a-f]{32}\.(css|js)/) || [])[0];
  check('headers', 'login page links a hashed file', !!hashed, hashed);
  if (hashed) {
    const r = await fetch(base + hashed);
    check('headers', 'hashed file cached a year', /max-age=31536000/.test(r.headers.get('cache-control') || '') && r.status === 200, `${r.status} ${r.headers.get('cache-control')}`);
    const plain = await fetch(base + hashed.replace(/-[0-9a-f]{32}/, ''));
    check('headers', 'plain URL still served, revalidated', plain.status === 200 && /no-cache/.test(plain.headers.get('cache-control') || ''), `${plain.status} ${plain.headers.get('cache-control')}`);
  }

  for (const [dev, label] of [['laptop', 'laptop'], ['iphone13', 'iphone13']]) {
    const p = await g.device(dev);
    await g.login(p);
    let clean = 0;
    for (const path of PAGES) {
      const errors = g.watch(p, []);
      const bad = [];
      const onR = (r) => {
        const u = new URL(r.url());
        if (u.origin === new URL(base).origin && /\.(js|css|svg|png|webp|woff2?)$/.test(u.pathname) && r.status() >= 400) bad.push(`${r.status()} ${u.pathname}`);
      };
      p.on('response', onR);
      await p.goto(base + path, { waitUntil: 'load' });
      await p.waitForTimeout(800);
      const plain = await p.$$eval('script[src], link[rel="stylesheet"][href]', (els) => els.map((e) => e.getAttribute('src') || e.getAttribute('href'))
        .filter((u) => u.startsWith('/') && !u.startsWith('//') && !/-[0-9a-f]{32}\.(js|css)$/.test(u)));
      const ok = plain.length === 0 && bad.length === 0 && errors.length === 0;
      if (ok) clean += 1;
      else {
        check(label, `${path}: all JS/CSS hashed`, plain.length === 0, plain.join(', '));
        check(label, `${path}: no static file failed`, bad.length === 0, bad.join(', '));
        check(label, `${path}: no console/CSP errors`, errors.length === 0, errors.slice(0, 3).join(' | '));
      }
      errors.stop();
      p.off('response', onR);
    }
    check(label, `${clean}/${PAGES.length} pages: hashed JS/CSS, no failed static file, no console/CSP errors`, clean === PAGES.length);
    await p.context().close();
  }
});
