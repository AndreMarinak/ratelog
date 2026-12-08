# Product, conventions and deploy

## Product direction

- **Fork Ratelog instead of building from scratch or adopting Floppy/Scrob/Yamtrack.** The user preferred Ratelog's Letterboxd-like look and its five-category rating. Missing features (API, watchlist, tags...) are added in the fork; upstream updates are merged from `upstream/master`.
- **Movies and TV, streaming-first.** No Plex/Jellyfin integration and no media-server features; logging is manual, bulk lists come from Claude via the API.
- **No MCP connector.** The user only wants a JSON API that Claude can call; a connector was explicitly declined.
- **Upstream branding removed, credit kept.** The Buy Me a Coffee button and its third-party script were removed. AGPL-3.0 requires keeping the license and a link to the running code's source, so the profile footer links to this fork and the README credits golmenero/ratelog.

## Codebase conventions

- **Fork migrations are numbered `V1000+`** with `spring.flyway.out-of-order: true`. Upstream uses `V1..V21` and will keep adding `V22, V23...`; separate ranges mean no collisions, and out-of-order lets lower numbers apply after higher ones (verified when `V1010` applied after `V1030` on a copy of production).
- **Reserved migration ranges per feature** (see roadmap) so parallel work never collides.
- **Prefer new files over editing upstream files.** Model data for upstream pages is added with `@ControllerAdvice(assignableTypes = ...)` or interceptors instead of editing upstream controllers; templates get one `th:replace` include line per feature. Keeps upstream merges small.
- **Parallel development in git worktrees** (`../ratelog-worktrees/<feature>`), one agent per feature, append-only `messages.properties` sections per feature, merged and tested on `master` one at a time.
- **Browser tests live in the repo (`tools/uitest/`) and seed their own data** (user request 2026-11-23: "make sure this doesn't happen again with testing"). The walkthroughs used to live in a temp scratchpad (a reboot could wipe them) and leaned on leftover data (`/list/17`, titles that had to be rated or unrated, a token file), so they failed on a second run or another database. Now the runner makes its own API token (memory only), snapshots the account's ratings and statuses, seeds lists named `uitest <stamp> ...`, looks everything up by what it created, and at the end deletes those lists, puts every changed rating / status back and revokes the token. Trade-off: restored ratings get a new `createdAt`, so "Recently rated" order can shift after a run on a long-lived database. How to run it: [testing.md](../testing.md).
- **The full matrix runs on a Linux box, one command from the laptop** (user, 2026-12-07: "We can run full test suites with
  all things platforms on linux box"). `tools/boxmatrix/matrix.sh` ships the working tree over SSH (no push), builds there and
  runs every suite in Chrome at 1440 / 1728 / 1536 @1.25 and in WebKit as iPhone 13 mini / 13 / 14 Pro Max, the WebKit tap
  check and the release gates, in parallel (docs/testing.md "Full matrix on the Linux box"). Why this shape:
  - **WebKit through a Puppeteer-shaped wrapper** (`tools/uitest/lib/pwcompat.js`) rather than porting the suites to
    Playwright: about 3,000 lines of suites stay as they are and Chrome keeps running on Puppeteer exactly as before; the
    wrapper keeps Puppeteer's semantics (any number of page-function arguments, clicks without actionability waits).
  - **One app and one database per job**, because the suites share the account and its titles (a second suite run on the same
    account would change titles under the first).
  - **Started as memory allows**, not all at once: the box also runs other services that can hold most of its memory, and
    8 jobs need up to about 15 GB, so an out-of-memory kill could hit someone else's process. Browser containers are capped
    at 3 GB each.
  - **The release-gate scripts moved into the repo** (`tools/uitest/gates/`) and seed their own data, like the suite.

## Deployment (Railway)

- **Dockerfile build, `/api/health` healthcheck, `PORT=8080` pinned** to match the domain's target port; `server.forward-headers-strategy=framework` so the app knows it is on https behind the proxy (HSTS, Secure cookies). Since the security hardening below, only the headers Railway's edge sets are trusted and redirects are relative.
- **`ADMIN_PASSWORD`** replaces the seeded `admin`/`admin` password at startup, but only while the default is still active and only if 12+ characters; it never overwrites a password changed in the UI.
- **`TMDB_API_KEY` env var always wins** over the value stored in Admin > Configuration (upstream only read it on first start). Obvious placeholders (`<...>`, `REPLACE_ME`, whitespace) are refused with a warning. To manage the key in the UI instead, remove the variable.
- **Readable TMDB error page** instead of a raw JSON 500 when TMDB rejects the key or is down.
- **Runtime image pinned to an exact tag** (`eclipse-temurin:21.0.13.1_2-jre-alpine`, 2026-11-23) instead of the floating `21-jre-alpine`: a rebuild could reuse an old cached copy of a floating tag and miss Java security fixes. Bump the tag deliberately.
- **Compressed responses and cached static files** (approved 2026-12-07, after a private speed review: pages were 450-780 KB
  of HTML and every page re-downloaded 0.6-0.9 MB of JS/CSS, because Spring Security's default `no-store` also covered static
  files). Now:
  - `server.compression` gzips HTML, CSS, JS, JSON, SVG and the manifest over 1 KB (the 120-title Watchlist: 686 KB to 29 KB; a 150-title list 720 KB to 37 KB).
    The CSRF token is masked per request (Spring Security 6's default handler), so compressed pages don't leak it (BREACH).
  - Static files have **content-hashed URLs**: `assets/StaticResources` (the resource chain with a content
    `VersionResourceResolver`, set in upstream's own `/**` mapping in `RatelogApplication`, which Spring Boot's
    `spring.web.resources` settings never reach); templates keep
    plain `href="/x.css"` / `src="/x.js"` and `assets/AssetUrlDialect` (a Thymeleaf post-processor) rewrites them on the way
    out to `/x-<md5>.css`; CSS `@import` / `url()` are rewritten by Spring's `CssLinkResourceTransformer`.
    `assets/AssetCacheFilter` gives hashed URLs `Cache-Control: public, max-age=31536000, immutable` (a failed hashed URL is
    `no-store`). Plain static URLs (images, the manifest, files JS loads by name) get `no-cache` + `Last-Modified`, so they
    are revalidated (a 304) and never stale.
  - Pages, JSON and everything personal stay `no-store` (Security's default, untouched); share pages keep their own headers
    (`/list/{id}/preview.png` public for an hour, `/s/{token}` private no-cache).
  - Why hashes instead of a short `max-age`: a deploy changes a file's hash, so a returning visitor gets the new file at once
    and never re-downloads an unchanged one. JS that loads a file by its plain name (`tile-rate.js` `loadOnce`) matches either
    form, so nothing loads twice.
