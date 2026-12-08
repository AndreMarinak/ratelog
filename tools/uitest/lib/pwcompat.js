// A thin Puppeteer-shaped wrapper over Playwright (2026-12-07), so the suites written for Puppeteer + Chrome run unchanged in
// Playwright's WebKit (every iPhone browser is WebKit) with `run.js --engine webkit`. Only what the suites use is covered.
// Semantics follow Puppeteer, not Playwright:
//   - evaluate / $eval / $$eval / waitForFunction / evaluateHandle take any number of arguments (Playwright takes one);
//   - click / tap / hover go straight to the element's middle (`force`), like Puppeteer, with no actionability waits;
//   - page.$ / page.click / page.type on a missing selector fail at once instead of waiting;
//   - waitUntil 'networkidle0' / 'networkidle2' mean Playwright's 'networkidle';
//   - setViewport / setUserAgent are no-ops: the context already has the device's viewport, touch, scale and user agent;
//   - setJavaScriptEnabled(false) moves the page into a copy of its context with JavaScript off (Playwright can only switch
//     it per context), with the same cookies, and back again on setJavaScriptEnabled(true).
// playwright-core comes from PLAYWRIGHT_CORE (a path) or the module path (NODE_PATH); never `npm ci` it into a worktree.

function loadPlaywright() {
  return require(process.env.PLAYWRIGHT_CORE || 'playwright-core');
}

const WAIT = { networkidle0: 'networkidle', networkidle2: 'networkidle', load: 'load', domcontentloaded: 'domcontentloaded' };
const waitUntil = (w) => WAIT[Array.isArray(w) ? w[w.length - 1] : w] || 'load';
const navOpts = (o = {}) => ({ ...(o.timeout !== undefined ? { timeout: o.timeout } : {}), waitUntil: waitUntil(o.waitUntil) });

// Playwright passes one argument to a page function; these rebuild Puppeteer's (...args) in the page. The only source put
// into the wrapper is the suite's own page function (Puppeteer serializes it the same way); it is built here in Node, so
// nothing is eval'd inside the page and the app's Content-Security-Policy is not involved.
const spread = (fn) => (typeof fn === 'function' ? new Function('__a', `return (${fn.toString()})(...__a);`) : fn);
const spreadEl = (fn) => new Function('__el', '__a', `return (${fn.toString()})(__el, ...__a);`);
const raw = (a) => (a instanceof Handle ? a._h : a);
const raws = (args) => args.map(raw);

class Handle {
  constructor(h, page) { this._h = h; this._page = page; }
  asElement() { return this._h.asElement() ? this : null; }
  evaluate(fn, ...args) { return this._h.evaluate(spreadEl(fn), raws(args)); }
  async evaluateHandle(fn, ...args) { return wrapHandle(await this._h.evaluateHandle(spreadEl(fn), raws(args)), this._page); }
  jsonValue() { return this._h.jsonValue(); }
  async getProperty(name) { return wrapHandle(await this._h.getProperty(name), this._page); }
  dispose() { return this._h.dispose(); }
  // element methods
  async $(sel) { return wrapHandle(await this._h.$(sel), this._page); }
  async $$(sel) { return (await this._h.$$(sel)).map((h) => wrapHandle(h, this._page)); }
  $eval(sel, fn, ...args) { return this._h.$eval(sel, spreadEl(fn), raws(args)); }
  $$eval(sel, fn, ...args) { return this._h.$$eval(sel, spreadEl(fn), raws(args)); }
  click(o = {}) {
    return this._h.click({ force: true, ...(o.button ? { button: o.button } : {}), ...(o.clickCount ? { clickCount: o.clickCount } : {}),
      ...(o.delay ? { delay: o.delay } : {}), ...(o.offset ? { position: o.offset } : {}) });
  }
  tap() { return this._h.tap({ force: true }); }
  hover() { return this._h.hover({ force: true }); }
  focus() { return this._h.focus(); }
  type(text, o = {}) { return this._h.type(text, o.delay ? { delay: o.delay } : {}); }
  press(key, o = {}) { return this._h.press(key, o.delay ? { delay: o.delay } : {}); }
  select(...values) { return this._h.selectOption(values); }
  boundingBox() { return this._h.boundingBox(); }
  scrollIntoView() { return this._h.scrollIntoViewIfNeeded(); }
  screenshot(o = {}) { return this._h.screenshot(o); }
  isIntersectingViewport() {
    return this._h.evaluate((el) => { const r = el.getBoundingClientRect(); return r.bottom > 0 && r.right > 0 && r.top < innerHeight && r.left < innerWidth; });
  }
}
const wrapHandle = (h, page) => (h ? new Handle(h, page) : null);

/** One browser context: the device options it was made with, so new pages and visitors get the same device. */
class Context {
  constructor(ctx, browser, opts) { this._c = ctx; this._browser = browser; this._opts = opts; }
  async newPage() { return new Page(await this._c.newPage(), this); }
  browser() { return this._browser; }
  /** Puppeteer's overridePermissions: each permission granted on its own; ones this engine doesn't offer are skipped. */
  async overridePermissions(origin, permissions) {
    for (const p of permissions) await this._c.grantPermissions([p], { origin }).catch(() => {});
  }
  clearPermissionOverrides() { return this._c.clearPermissions(); }
  close() { return this._c.close(); }
}

class Page {
  constructor(p, ctx) {
    this._p = p;
    this._ctx = ctx;
    this._listeners = []; // [event, handler], re-attached when the page moves for setJavaScriptEnabled
    this._inflight = 0;
    this._lastNet = Date.now();
    this._noJs = null; // { page, ctx } while JavaScript is off
    this._timeouts = {};
    this._track(p);
  }
  _track(p) {
    const up = () => { this._inflight += 1; this._lastNet = Date.now(); };
    const down = () => { this._inflight = Math.max(0, this._inflight - 1); this._lastNet = Date.now(); };
    p.on('request', up);
    p.on('requestfinished', down);
    p.on('requestfailed', down);
  }
  // events
  on(ev, fn) { this._listeners.push([ev, fn]); this._p.on(ev, fn); return this; }
  once(ev, fn) { this._p.once(ev, fn); return this; }
  off(ev, fn) { this._listeners = this._listeners.filter(([e, f]) => !(e === ev && f === fn)); this._p.off(ev, fn); return this; }
  // context
  browserContext() { return this._ctx; }
  browser() { return this._ctx.browser(); }
  close() { return this._noJs ? this._noJs.ctx.close().then(() => this._p.close()) : this._p.close(); }
  isClosed() { return this._p.isClosed(); }
  setDefaultTimeout(ms) { this._timeouts.d = ms; this._p.setDefaultTimeout(ms); }
  setDefaultNavigationTimeout(ms) { this._timeouts.n = ms; this._p.setDefaultNavigationTimeout(ms); }
  async setViewport() { /* the context has the device viewport */ }
  async setUserAgent() { /* the context has the device user agent */ }
  async setJavaScriptEnabled(on) {
    if (!on && !this._noJs) {
      const state = await this._ctx._c.storageState();
      const ctx = await this._ctx._browser._b.newContext({ ...this._ctx._opts, storageState: state, javaScriptEnabled: false });
      const p = await ctx.newPage();
      this._noJs = { ctx, page: this._p };
      this._swap(p);
    } else if (on && this._noJs) {
      const { ctx, page } = this._noJs;
      this._noJs = null;
      this._swap(page);
      await ctx.close();
    }
  }
  _swap(p) {
    for (const [ev, fn] of this._listeners) { this._p.off(ev, fn); p.on(ev, fn); }
    if (this._timeouts.d !== undefined) p.setDefaultTimeout(this._timeouts.d);
    if (this._timeouts.n !== undefined) p.setDefaultNavigationTimeout(this._timeouts.n);
    this._track(p);
    this._inflight = 0;
    this._p = p;
  }
  // input devices
  get keyboard() { return this._p.keyboard; }
  get mouse() { return this._p.mouse; }
  get touchscreen() { return this._p.touchscreen; }
  // navigation
  url() { return this._p.url(); }
  content() { return this._p.content(); }
  title() { return this._p.title(); }
  goto(url, o) { return this._p.goto(url, navOpts(o)); }
  reload(o) { return this._p.reload(navOpts(o)); }
  goBack(o) { return this._p.goBack(navOpts(o)); }
  goForward(o) { return this._p.goForward(navOpts(o)); }
  waitForNavigation(o) { return this._p.waitForNavigation(navOpts(o)); }
  /** Puppeteer's waitForNetworkIdle: no request in flight for `idleTime` ms (default 500). */
  async waitForNetworkIdle(o = {}) {
    const idle = o.idleTime ?? 500;
    const deadline = Date.now() + (o.timeout ?? 30000);
    const since = Date.now();
    while (Date.now() < deadline) {
      if (this._inflight === 0 && Date.now() - Math.max(this._lastNet, since) >= idle) return;
      await new Promise((r) => setTimeout(r, 50));
    }
    const e = new Error(`Timed out after waiting ${o.timeout ?? 30000}ms for the network to be idle`);
    e.name = 'TimeoutError';
    throw e;
  }
  // evaluation
  evaluate(fn, ...args) { return this._p.evaluate(spread(fn), raws(args)); }
  async evaluateHandle(fn, ...args) { return wrapHandle(await this._p.evaluateHandle(spread(fn), raws(args)), this); }
  async waitForFunction(fn, o = {}, ...args) {
    const polling = typeof o.polling === 'number' ? o.polling : o.polling === 'raf' ? 'raf' : 100;
    return wrapHandle(await this._p.waitForFunction(spread(fn), raws(args), { polling, ...(o.timeout !== undefined ? { timeout: o.timeout } : {}) }), this);
  }
  // queries
  async $(sel) { return wrapHandle(await this._p.$(sel), this); }
  async $$(sel) { return (await this._p.$$(sel)).map((h) => wrapHandle(h, this)); }
  $eval(sel, fn, ...args) { return this._p.$eval(sel, spreadEl(fn), raws(args)); }
  $$eval(sel, fn, ...args) { return this._p.$$eval(sel, spreadEl(fn), raws(args)); }
  async waitForSelector(sel, o = {}) {
    const state = o.hidden ? 'hidden' : o.visible ? 'visible' : 'attached';
    return wrapHandle(await this._p.waitForSelector(sel, { state, ...(o.timeout !== undefined ? { timeout: o.timeout } : {}) }), this);
  }
  async _must(sel) {
    const h = await this.$(sel);
    if (!h) throw new Error(`No element found for selector: ${sel}`);
    return h;
  }
  async click(sel, o) { return (await this._must(sel)).click(o); }
  async tap(sel) { return (await this._must(sel)).tap(); }
  async hover(sel) { return (await this._must(sel)).hover(); }
  async focus(sel) { return (await this._must(sel)).focus(); }
  async type(sel, text, o) { return (await this._must(sel)).type(text, o); }
  async select(sel, ...values) { return (await this._must(sel)).select(...values); }
  screenshot(o = {}) { return this._p.screenshot(o); }
}

class Browser {
  constructor(b, devices) { this._b = b; this._devices = devices; }
  /** A context for viewport `vpName` (device options from lib/browser.js); a visitor's context reuses its page's options. */
  async createBrowserContext(opts) {
    const o = opts || {};
    return new Context(await this._b.newContext(o), this, o);
  }
  get connected() { return this._b.isConnected(); }
  close() { return this._b.close(); }
}

/** Launches Playwright's `engine` ('webkit' or 'chromium') wrapped to look like a Puppeteer Browser. */
async function launchPlaywright(engine) {
  const pw = loadPlaywright();
  const b = await pw[engine].launch({ headless: true });
  return new Browser(b, pw.devices);
}

module.exports = { launchPlaywright, loadPlaywright };
